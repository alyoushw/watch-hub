package com.alyoushw.watchhub.mirror

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaCodec
import android.media.MediaFormat
import android.os.Build
import android.os.Bundle
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.alyoushw.watchhub.ui.Gold
import com.alyoushw.watchhub.ui.WatchHubTheme
import com.alyoushw.watchhub.ui.focusFrame
import kotlinx.coroutines.delay
import java.io.EOFException
import java.nio.ByteBuffer
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit

/** The TV / car screen showing a phone's screen: the picture in its own shape, a bar with the phone's name and «إيقاف». */
class MirrorViewActivity : ComponentActivity() {
    private var session: MirrorReceiver.Session? = null
    @Volatile private var surface: Surface? = null
    @Volatile private var closed = false
    private var reader: Thread? = null
    private val shape = mutableStateOf(9 to 16)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val s = MirrorReceiver.take()
        if (s == null) { finish(); return }
        session = s
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContent {
            WatchHubTheme(forceDark = true) {
                MirrorPage(s.sender)
            }
        }
    }

    @androidx.compose.runtime.Composable
    private fun MirrorPage(sender: String) {
        var bar by remember { mutableStateOf(true) }
        var poke by remember { mutableStateOf(0) }
        val stopFocus = remember { FocusRequester() }
        LaunchedEffect(poke) { bar = true; delay(4_000); bar = false }
        LaunchedEffect(Unit) { runCatching { stopFocus.requestFocus() } }
        BackHandler { finish() }
        val (w, h) = shape.value
        Box(
            Modifier.fillMaxSize().background(Color.Black)
                // Any key while the bar is hidden only shows it (so a stray press never stops the show).
                .onPreviewKeyEvent { e ->
                    if (e.type == KeyEventType.KeyDown && !bar && e.key != Key.Back) { poke++; true } else { if (e.type == KeyEventType.KeyDown) poke++; false }
                }
                .pointerInput(Unit) { detectTapGestures { poke++ } },
            contentAlignment = Alignment.Center,
        ) {
            AndroidView(
                factory = { ctx ->
                    SurfaceView(ctx).apply {
                        holder.addCallback(object : SurfaceHolder.Callback {
                            override fun surfaceCreated(holder: SurfaceHolder) { surface = holder.surface; startReading(); renew() }
                            override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {}
                            override fun surfaceDestroyed(holder: SurfaceHolder) {
                                surface = null
                                // A video from the phone opened over this page: wait behind it, then show the phone again.
                                if (CastBridge.active) renew() else finish()
                            }
                        })
                    }
                },
                modifier = Modifier.aspectRatio(w.toFloat() / h.coerceAtLeast(1), matchHeightConstraintsFirst = w < h),
            )
            AnimatedVisibility(bar, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.TopCenter)) {
                Row(
                    Modifier.fillMaxWidth().padding(14.dp).clip(RoundedCornerShape(24.dp)).background(Color(0xCC000000))
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(Modifier.size(9.dp).clip(CircleShape).background(Color(0xFFE0453A)))
                    Text("$sender يعرض شاشته", color = Color.White, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f))
                    Text(
                        "إيقاف", color = Gold, fontWeight = FontWeight.Bold, fontSize = 15.sp,
                        modifier = Modifier.focusRequester(stopFocus).focusFrame().clip(RoundedCornerShape(50))
                            .clickable { finish() }.padding(horizontal = 16.dp, vertical = 6.dp),
                    )
                }
            }
        }
    }

    @Volatile private var pictures: ArrayBlockingQueue<Piece>? = null

    /** The picture's surface went or came back: the decoder starts again on it from the last shape. */
    private fun renew() {
        val q = pictures ?: return
        q.clear()
        q.offer(Piece(RENEW, 0, ByteArray(0)))
    }

    private fun startReading() {
        if (reader != null) return
        val s = session ?: return
        reader = Thread({ read(s) }, "mirror-read").apply { isDaemon = true; start() }
    }

    private class Decoder(val codec: MediaCodec) {
        @Volatile var alive = true
        val thread = Thread({
            val info = MediaCodec.BufferInfo()
            while (alive) {
                val i = try { codec.dequeueOutputBuffer(info, 20_000) } catch (_: Exception) { break }
                if (i >= 0) runCatching { codec.releaseOutputBuffer(i, true) }
            }
        }, "mirror-dec").apply { isDaemon = true; start() }

        fun release() {
            alive = false
            runCatching { thread.join(300) }
            runCatching { codec.stop() }
            runCatching { codec.release() }
        }
    }

    /** One piece from the phone, in order: a new picture shape (config) or a picture. */
    private class Piece(val type: Int, val pts: Long, val data: ByteArray, val w: Int = 0, val h: Int = 0)

    /**
     * Reads the phone's stream and hands each part to its own worker: pictures to [feed], sound to [play]. Reading
     * never waits for the decoder, so the sound stays with the picture and nothing piles up behind a slow moment.
     */
    private fun read(s: MirrorReceiver.Session) {
        val pictures = ArrayBlockingQueue<Piece>(45).also { this.pictures = it }
        val sound = ArrayBlockingQueue<ByteArray>(6)
        var player: Thread? = null
        val feeder = Thread({ feed(pictures) }, "mirror-feed").apply { isDaemon = true; start() }
        val input = s.input
        var message = "انتهى العرض"
        var waitKey = false
        try {
            while (!closed) {
                val type = input.readByte().toInt()
                val len = input.readInt()
                val pts = input.readLong()
                if (len < 0 || len > Wire.MAX_PACKET) break
                when (type) {
                    Wire.VIDEO_CONFIG -> {
                        val w = input.readInt()
                        val h = input.readInt()
                        val csd = ByteArray((len - 8).coerceAtLeast(0)).also { input.readFully(it) }
                        if (w !in 16..4096 || h !in 16..4096) continue
                        pictures.clear()
                        pictures.put(Piece(type, 0, csd, w, h))
                        waitKey = false
                    }
                    Wire.VIDEO, Wire.VIDEO_KEY -> {
                        val data = ByteArray(len).also { input.readFully(it) }
                        if (type == Wire.VIDEO_KEY) waitKey = false
                        if (waitKey) continue
                        // The decoder fell behind: drop what waits and start again from the next whole picture.
                        if (!pictures.offer(Piece(type, pts, data))) {
                            val cfg = pictures.firstOrNull { it.type == Wire.VIDEO_CONFIG }
                            pictures.clear()
                            if (cfg != null) pictures.offer(cfg)
                            waitKey = type != Wire.VIDEO_KEY
                            if (!waitKey) pictures.offer(Piece(type, pts, data))
                        }
                    }
                    Wire.AUDIO -> {
                        val data = ByteArray(len).also { input.readFully(it) }
                        if (player == null) player = Thread({ play(sound) }, "mirror-sound").apply { isDaemon = true; start() }
                        // At most about a tenth of a second waits: the oldest piece goes rather than fall behind.
                        if (!sound.offer(data)) { sound.poll(); sound.offer(data) }
                    }
                    Wire.BYE -> break
                    else -> input.skipBytes(len)
                }
            }
        } catch (_: EOFException) {
        } catch (_: java.net.SocketTimeoutException) {
            message = "انقطع العرض"
        } catch (_: Exception) {
            if (!closed) message = "انقطع العرض"
        } finally {
            closed = true
            feeder.interrupt()
            player?.interrupt()
            runCatching { s.socket.close() }
            runOnUiThread {
                if (!isFinishing) { Toast.makeText(this, message, Toast.LENGTH_SHORT).show(); finish() }
            }
        }
    }

    private fun feed(pictures: ArrayBlockingQueue<Piece>) {
        var decoder: Decoder? = null
        var lastConfig: Piece? = null
        var waitKey = false
        try {
            while (!closed) {
                var p = pictures.poll(500, TimeUnit.MILLISECONDS) ?: continue
                if (p.type == RENEW) {
                    decoder?.release()
                    decoder = null
                    p = lastConfig ?: continue
                    waitKey = true
                }
                if (p.type == Wire.VIDEO_CONFIG) {
                    lastConfig = p
                    decoder?.release()
                    decoder = null
                    val target = surface ?: continue
                    val f = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, p.w, p.h)
                    val (sps, pps) = splitConfig(p.data)
                    f.setByteBuffer("csd-0", ByteBuffer.wrap(sps))
                    if (pps != null) f.setByteBuffer("csd-1", ByteBuffer.wrap(pps))
                    if (Build.VERSION.SDK_INT >= 30) f.setInteger(MediaFormat.KEY_LOW_LATENCY, 1)
                    val codec = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
                    try {
                        codec.configure(f, target, null, 0)
                        codec.start()
                    } catch (e: Exception) {
                        runCatching { codec.release() }
                        throw e
                    }
                    decoder = Decoder(codec)
                    runOnUiThread { shape.value = p.w to p.h }
                    continue
                }
                val d = decoder ?: continue
                if (p.type == Wire.VIDEO_KEY) waitKey = false
                if (waitKey) continue
                val i = d.codec.dequeueInputBuffer(100_000)
                if (i < 0) continue
                val buf = d.codec.getInputBuffer(i)
                if (buf != null && buf.capacity() >= p.data.size) {
                    buf.clear(); buf.put(p.data)
                    d.codec.queueInputBuffer(i, 0, p.data.size, p.pts, 0)
                } else {
                    d.codec.queueInputBuffer(i, 0, 0, p.pts, 0)
                }
            }
        } catch (_: InterruptedException) {
        } catch (_: Exception) {
            if (!closed) runCatching { session?.socket?.close() }
        } finally {
            decoder?.release()
        }
    }

    private fun play(queue: ArrayBlockingQueue<ByteArray>) {
        var track: AudioTrack? = null
        try {
            val min = AudioTrack.getMinBufferSize(Wire.RATE, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT)
            track = AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build())
                .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(Wire.RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build())
                .setBufferSizeInBytes(maxOf(min, 3840 * 2))
                .setTransferMode(AudioTrack.MODE_STREAM)
                .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
                .build()
            track.play()
            while (!closed) {
                val piece = queue.poll(500, TimeUnit.MILLISECONDS) ?: continue
                track.write(piece, 0, piece.size)
            }
        } catch (_: InterruptedException) {
        } catch (_: Exception) {
        } finally {
            runCatching { track?.stop() }
            runCatching { track?.release() }
        }
    }

    override fun onStop() {
        super.onStop()
        // The TV went to its home screen or another app: the show ends (the phone is told by the closed connection).
        // Not while a video from the phone plays over it: the show comes back when that video ends.
        if (!isChangingConfigurations && !CastBridge.active) finish()
    }

    override fun onDestroy() {
        closed = true
        session?.let { runCatching { it.socket.close() } }
        if (session != null) MirrorReceiver.done()
        session = null
        super.onDestroy()
    }

    companion object {
        private const val RENEW = -1
        /** The encoder's config buffer holds SPS and PPS one after the other (each after 00 00 00 01). */
        internal fun splitConfig(csd: ByteArray): Pair<ByteArray, ByteArray?> {
            val starts = mutableListOf<Int>()
            var i = 0
            while (i + 3 < csd.size) {
                if (csd[i].toInt() == 0 && csd[i + 1].toInt() == 0 && csd[i + 2].toInt() == 0 && csd[i + 3].toInt() == 1) { starts += i; i += 4 } else i++
            }
            if (starts.size < 2) return csd to null
            val second = starts[1]
            return csd.copyOfRange(0, second) to csd.copyOfRange(second, csd.size)
        }
    }
}
