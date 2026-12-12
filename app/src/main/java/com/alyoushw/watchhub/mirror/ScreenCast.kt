package com.alyoushw.watchhub.mirror

import android.app.Activity
import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.media3.common.C
import androidx.media3.exoplayer.ExoPlayer
import com.alyoushw.watchhub.player.PlayerActivity
import com.alyoushw.watchhub.player.QueueItem
import com.alyoushw.watchhub.player.YouTubeTvActivity
import com.alyoushw.watchhub.player.casting.DlnaDevice
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.Executors

/**
 * «اعرض على الشاشة»: the phone hands what it plays to a TV / car screen that has Watch Hub. The screen plays the same
 * links itself, in full quality, from the same spot; the phone becomes its remote. Same port as «عرض الشاشة».
 */
internal object CastWire {
    const val CAST = 3
    /** «Still here» while the phone's screen is not sent (a video plays on the screen meanwhile). */
    const val PING = 5
    // Phone → screen.
    const val TOGGLE = 1
    const val SEEK = 2
    const val NEXT = 3
    const val STOP = 4
    // Screen → phone.
    const val STATUS = 1
    const val END = 9
    const val MAX_REQUEST = 4 * 1024 * 1024
}

@Serializable
internal data class CastRequest(
    val items: List<QueueItem> = emptyList(),
    val index: Int = 0,
    val positionMs: Long = -1,
    /** A YouTube link: the screen opens it in its YouTube page instead. */
    val youtube: String? = null,
)

internal val castJson = Json { ignoreUnknownKeys = true }

/** The screen side: plays what a phone sent and answers its remote. */
internal object CastBridge {
    /** A phone's video plays here now (the «عرض الشاشة» page waits behind it instead of closing). */
    @Volatile var active = false
        private set
    /** Where the player starts the first item (the phone's spot), taken once by [PlayerActivity]. */
    @Volatile var startAt: Long? = null

    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor { r -> Thread(r, "cast-status").apply { isDaemon = true } }

    private class Link(val socket: Socket, val out: DataOutputStream) {
        @Volatile var closed = false
        var activity: Activity? = null
        var player: ExoPlayer? = null
        var title: () -> String = { "" }
        var hasNext: () -> Boolean = { false }
        var next: () -> Unit = {}
    }

    /** Main thread only. */
    private var link: Link? = null
    private var castActivity: Activity? = null

    /** Runs on the connection's own thread: starts the player, then reads the phone's remote until it lets go. */
    fun serve(app: Context, socket: Socket, input: DataInputStream, out: DataOutputStream, req: CastRequest) {
        val yt = req.youtube
        if (yt != null) {
            main.post { runCatching { YouTubeTvActivity.openHere(app, yt) } }
            runCatching { socket.close() }
            return
        }
        if (req.items.isEmpty()) { runCatching { socket.close() }; return }
        val l = Link(socket, out)
        main.post {
            link?.let { old -> drop(old, finish = true) }
            castActivity?.let { runCatching { it.finish() } }
            link = l
            active = true
            startAt = req.positionMs.takeIf { it >= 0 }
            try {
                PlayerActivity.startCast(app, req.items, req.index.coerceIn(0, req.items.lastIndex))
            } catch (_: Exception) {
                drop(l, finish = false)
                active = false
            }
            // Android may not let the player open (the app was in the background): free things again.
            main.postDelayed({ if (link === l && l.activity == null) { drop(l, finish = false); active = castActivity != null } }, 12_000)
        }
        try {
            socket.soTimeout = 0
            while (!l.closed) {
                val cmd = input.readByte().toInt()
                val arg = input.readLong()
                main.post { command(l, cmd, arg) }
            }
        } catch (_: Exception) {
        } finally {
            // The phone left (or stopped): what plays here goes on with this screen's own remote.
            l.closed = true
            runCatching { socket.close() }
            main.post { if (link === l) link = null }
        }
    }

    private fun command(l: Link, cmd: Int, arg: Long) {
        if (link !== l) return
        val p = l.player ?: return
        try {
            when (cmd) {
                CastWire.TOGGLE -> p.playWhenReady = !p.playWhenReady
                CastWire.SEEK -> p.seekTo(arg.coerceAtLeast(0))
                CastWire.NEXT -> l.next()
                CastWire.STOP -> { l.closed = true; l.activity?.finish() }
            }
        } catch (_: Exception) { }
        tick()
    }

    /** Called by the player opened for a phone. */
    fun attach(activity: Activity, player: ExoPlayer, title: () -> String, hasNext: () -> Boolean, next: () -> Unit) {
        castActivity = activity
        active = true
        val l = link ?: return
        l.activity = activity; l.player = player; l.title = title; l.hasNext = hasNext; l.next = next
        main.removeCallbacks(ticker)
        main.postDelayed(ticker, 1_000)
    }

    fun detach(activity: Activity) {
        if (castActivity === activity) { castActivity = null; active = false }
        val l = link ?: return
        if (l.activity === activity) drop(l, finish = false)
    }

    private val ticker = object : Runnable {
        override fun run() {
            if (link?.player == null) return
            tick()
            main.postDelayed(this, 1_000)
        }
    }

    private fun tick() {
        val l = link ?: return
        val p = l.player ?: return
        if (l.closed) return
        val playing = p.playWhenReady
        val pos = p.currentPosition.coerceAtLeast(0)
        val dur = p.duration.takeIf { it > 0 && it != C.TIME_UNSET } ?: 0L
        val title = runCatching { l.title() }.getOrDefault("").take(80)
        val next = runCatching { l.hasNext() }.getOrDefault(false)
        io.execute {
            try {
                synchronized(l.out) {
                    l.out.writeByte(CastWire.STATUS); l.out.writeBoolean(playing); l.out.writeLong(pos); l.out.writeLong(dur)
                    l.out.writeBoolean(next); l.out.writeUTF(title); l.out.flush()
                }
            } catch (_: Exception) { l.closed = true; runCatching { l.socket.close() } }
        }
    }

    private fun drop(l: Link, finish: Boolean) {
        if (link === l) link = null
        main.removeCallbacks(ticker)
        val a = l.activity
        l.activity = null; l.player = null
        if (finish) a?.let { runCatching { it.finish() } }
        if (!l.closed) {
            l.closed = true
            io.execute {
                runCatching { synchronized(l.out) { l.out.writeByte(CastWire.END); l.out.writeBoolean(false); l.out.writeLong(0); l.out.writeLong(0); l.out.writeBoolean(false); l.out.writeUTF(""); l.out.flush() } }
                runCatching { l.socket.close() }
            }
        }
    }
}

/** The phone side of one «اعرض على الشاشة». */
internal class WhCastLink(val device: MirrorDiscovery.Device) {
    data class Status(val playing: Boolean, val positionMs: Long, val durationMs: Long, val hasNext: Boolean, val title: String)

    @Volatile private var socket: Socket? = null
    private var out: DataOutputStream? = null
    private var input: DataInputStream? = null
    @Volatile var onStatus: ((Status) -> Unit)? = null
    /** The screen stopped (or the connection went). */
    @Volatile var onEnd: (() -> Unit)? = null
    @Volatile var closed = false
        private set

    /** Off the main thread. Returns [Wire.OK], [Wire.BAD_CODE], [Wire.BUSY], or 0 when the screen could not be reached. */
    fun open(context: Context, code: String, req: CastRequest): Int {
        val s = Socket()
        try {
            s.connect(InetSocketAddress(device.host, device.port), 5_000)
            s.tcpNoDelay = true
            s.soTimeout = 8_000
            val o = DataOutputStream(BufferedOutputStream(s.getOutputStream(), 1 shl 14))
            o.writeInt(Wire.MAGIC); o.writeUTF(MirrorPrefs.senderName(context).take(40)); o.writeUTF(code); o.writeByte(CastWire.CAST)
            o.flush()
            val i = DataInputStream(BufferedInputStream(s.getInputStream(), 1 shl 14))
            val reply = i.readByte().toInt()
            if (reply != Wire.OK) { runCatching { s.close() }; return reply }
            val bytes = castJson.encodeToString(CastRequest.serializer(), req).toByteArray()
            o.writeInt(bytes.size); o.write(bytes); o.flush()
            s.soTimeout = 0
            socket = s; out = o; input = i
            return Wire.OK
        } catch (_: Exception) {
            runCatching { s.close() }
            return 0
        }
    }

    /** Reads the screen's news until it ends; runs on its own thread. */
    fun listen() {
        val i = input ?: return
        Thread({
            try {
                while (!closed) {
                    val type = i.readByte().toInt()
                    val st = Status(i.readBoolean(), i.readLong(), i.readLong(), i.readBoolean(), i.readUTF())
                    if (type == CastWire.END) break
                    onStatus?.invoke(st)
                }
            } catch (_: Exception) {
            } finally {
                val wasOpen = !closed
                close(sendStop = false)
                if (wasOpen) onEnd?.invoke()
            }
        }, "cast-listen").apply { isDaemon = true; start() }
    }

    /** Off the main thread is not needed: a few bytes, written on a worker. */
    fun send(cmd: Int, arg: Long = 0) {
        val o = out ?: return
        Thread({ runCatching { synchronized(o) { o.writeByte(cmd); o.writeLong(arg); o.flush() } } }, "cast-cmd").apply { isDaemon = true; start() }
    }

    fun close(sendStop: Boolean) {
        if (closed) return
        closed = true
        val o = out
        val s = socket
        Thread({
            if (sendStop && o != null) runCatching { synchronized(o) { o.writeByte(CastWire.STOP); o.writeLong(0); o.flush() } }
            runCatching { Thread.sleep(150); s?.close() }
        }, "cast-close").apply { isDaemon = true; start() }
    }

    companion object {
        /** The cast the phone left playing on a screen (the player page was closed): its end resumes the mirror. */
        @Volatile var background: WhCastLink? = null

        /** A YouTube video to the screen's YouTube page. Off the main thread. */
        fun sendYouTube(context: Context, device: MirrorDiscovery.Device, url: String): Int {
            val l = WhCastLink(device)
            val r = l.open(context, MirrorPrefs.savedCode(context, device.name), CastRequest(youtube = url))
            if (r == Wire.OK) l.close(sendStop = false)
            return r
        }
    }
}

/** The phone's chosen screen for videos: a Watch Hub screen it mirrors to, a Google Cast device, or a DLNA TV. */
object ScreenTarget {
    @Volatile internal var dlna: DlnaDevice? = null
        private set
    @Volatile var googleName: String? = null
        internal set
    /** Changes whenever the choice changes (for the pages that show it). */
    val changed = MutableStateFlow(0)

    internal fun watchHub(): MirrorDiscovery.Device? = MirrorSendService.activeDevice
    internal fun setDlna(d: DlnaDevice?) { dlna = d; if (d != null) googleName = null; changed.value++ }
    internal fun setGoogle(name: String?) { googleName = name; if (name != null) dlna = null; changed.value++ }

    /** The screen's name, or null when none is chosen. */
    fun name(): String? = watchHub()?.name ?: googleName ?: dlna?.name
}
