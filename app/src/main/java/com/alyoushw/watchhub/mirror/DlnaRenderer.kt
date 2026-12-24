package com.alyoushw.watchhub.mirror

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.net.wifi.WifiManager
import android.os.Handler
import android.os.Looper
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.alyoushw.watchhub.data.WatchEntry
import com.alyoushw.watchhub.player.PlayerActivity
import com.alyoushw.watchhub.player.QueueItem
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.BufferedInputStream
import java.io.InputStream
import java.net.DatagramPacket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.MulticastSocket
import java.net.ServerSocket
import java.net.Socket
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean

/**
 * With «استقبال عرض الشاشة» on, this screen also shows up in every phone's cast list (DLNA / UPnP «MediaRenderer»):
 * the video apps' cast button, Samsung Smart View's media cast, Huawei / Honor / Xiaomi projection of a video, BubbleUPnP,
 * Web Video Caster… The phone sends the video's link; Watch Hub plays it here in full quality; the phone stays the remote.
 */
internal object DlnaRenderer {
    private const val PORT = 49494
    private const val SSDP_PORT = 1900
    private const val SSDP_ADDR = "239.255.255.250"
    private const val AVT = "urn:schemas-upnp-org:service:AVTransport:1"
    private const val RC = "urn:schemas-upnp-org:service:RenderingControl:1"
    private const val CM = "urn:schemas-upnp-org:service:ConnectionManager:1"
    private const val DEVICE = "urn:schemas-upnp-org:device:MediaRenderer:1"

    private val running = AtomicBoolean(false)
    @Volatile private var http: ServerSocket? = null
    @Volatile private var ssdp: MulticastSocket? = null
    @Volatile private var lock: WifiManager.MulticastLock? = null
    @Volatile private var app: Context? = null
    private val main by lazy { Handler(Looper.getMainLooper()) }
    private lateinit var uuid: String
    @Volatile private var name = "Watch Hub"
    @Volatile private var port = PORT

    // What the phone asked for.
    @Volatile private var uri: String? = null
    @Volatile private var meta: String = ""
    @Volatile private var title: String = "Watch Hub"
    @Volatile private var mime: String? = null
    // What plays (a snapshot taken on the main thread; the network threads only read it).
    @Volatile private var state = "NO_MEDIA_PRESENT"
    @Volatile private var positionMs = 0L
    @Volatile private var durationMs = 0L
    @Volatile private var pendingSeek: Long? = null
    @Volatile private var launching = false
    private var activity: Activity? = null
    private var player: ExoPlayer? = null
    private var playingUri: String? = null

    fun start(context: Context) {
        if (!running.compareAndSet(false, true)) return
        val c = context.applicationContext
        app = c
        val prefs = c.getSharedPreferences("mirror", Context.MODE_PRIVATE)
        uuid = prefs.getString("dlna_uuid", null) ?: UUID.randomUUID().toString().also { prefs.edit().putString("dlna_uuid", it).apply() }
        name = MirrorPrefs.name(c)
        runCatching {
            lock = (c.getSystemService(Context.WIFI_SERVICE) as? WifiManager)?.createMulticastLock("watchhub-dlna")?.apply { setReferenceCounted(false); acquire() }
        }
        Thread({ serveHttp() }, "dlna-http").apply { isDaemon = true; start() }
        Thread({ serveSsdp() }, "dlna-ssdp").apply { isDaemon = true; start() }
        Thread({ announceLoop() }, "dlna-alive").apply { isDaemon = true; start() }
    }

    fun stop() {
        if (!running.compareAndSet(true, false)) return
        Thread({ runCatching { announce("ssdp:byebye") } }, "dlna-bye").apply { isDaemon = true; start() }
        runCatching { http?.close() }; http = null
        runCatching { ssdp?.close() }; ssdp = null
        runCatching { lock?.release() }; lock = null
        subs.clear()
    }

    // ---------------- discovery (SSDP) ----------------

    private fun types() = listOf("upnp:rootdevice", "uuid:$uuid", DEVICE, AVT, RC, CM)
    private fun usn(st: String) = if (st == "uuid:$uuid") st else "uuid:$uuid::$st"
    private fun location(): String? = MirrorPrefs.localAddress()?.let { "http://$it:$port/description.xml" }

    private fun serveSsdp() {
        val s = try {
            MulticastSocket(null).apply { reuseAddress = true; bind(InetSocketAddress(SSDP_PORT)); joinGroup(InetAddress.getByName(SSDP_ADDR)) }
        } catch (_: Exception) { return }
        ssdp = s
        val buf = ByteArray(2048)
        while (running.get() && !s.isClosed) {
            val p = DatagramPacket(buf, buf.size)
            try { s.receive(p) } catch (_: Exception) { break }
            val text = String(p.data, 0, p.length, Charsets.UTF_8)
            if (!text.startsWith("M-SEARCH", ignoreCase = true)) continue
            val st = header(text, "ST") ?: continue
            val loc = location() ?: continue
            val wanted = when (st) {
                "ssdp:all" -> types()
                in types() -> listOf(st)
                else -> emptyList()
            }
            for (t in wanted) {
                val reply = "HTTP/1.1 200 OK\r\nCACHE-CONTROL: max-age=1800\r\nEXT:\r\nLOCATION: $loc\r\n" +
                    "SERVER: Android/1.0 UPnP/1.0 WatchHub/1.0\r\nST: $t\r\nUSN: ${usn(t)}\r\nContent-Length: 0\r\n\r\n"
                runCatching {
                    java.net.DatagramSocket().use { o -> val b = reply.toByteArray(); o.send(DatagramPacket(b, b.size, p.address, p.port)) }
                }
            }
        }
    }

    private fun announceLoop() {
        while (running.get()) {
            runCatching { announce("ssdp:alive") }
            try { Thread.sleep(30_000) } catch (_: InterruptedException) { break }
        }
    }

    private fun announce(nts: String) {
        val loc = location() ?: return
        MulticastSocket().use { s ->
            for (t in types()) {
                val msg = "NOTIFY * HTTP/1.1\r\nHOST: $SSDP_ADDR:$SSDP_PORT\r\nCACHE-CONTROL: max-age=1800\r\nLOCATION: $loc\r\n" +
                    "NT: $t\r\nNTS: $nts\r\nSERVER: Android/1.0 UPnP/1.0 WatchHub/1.0\r\nUSN: ${usn(t)}\r\n\r\n"
                val b = msg.toByteArray()
                runCatching { s.send(DatagramPacket(b, b.size, InetAddress.getByName(SSDP_ADDR), SSDP_PORT)) }
            }
        }
    }

    internal fun header(text: String, name: String): String? = text.lineSequence()
        .firstOrNull { it.substringBefore(':').trim().equals(name, ignoreCase = true) && it.contains(':') }
        ?.substringAfter(':')?.trim()

    // ---------------- control (HTTP + SOAP) ----------------

    private fun serveHttp() {
        val s = try { ServerSocket().apply { reuseAddress = true; bind(InetSocketAddress(PORT)) } }
            catch (_: Exception) { try { ServerSocket(0) } catch (_: Exception) { running.set(false); return } }
        http = s
        port = s.localPort
        while (running.get() && !s.isClosed) {
            val c = try { s.accept() } catch (_: Exception) { break }
            Thread({ handle(c) }, "dlna-req").apply { isDaemon = true; start() }
        }
    }

    internal class Request(val method: String, val path: String, val headers: Map<String, String>, val body: String)

    /** One HTTP request (any method: SUBSCRIBE too). */
    internal fun readRequest(input: InputStream): Request? {
        val head = StringBuilder()
        var last4 = 0
        while (true) {
            val b = input.read()
            if (b < 0) return null
            head.append(b.toChar())
            last4 = (last4 shl 8) or b
            if (last4 == 0x0D0A0D0A) break
            if (head.length > 16_384) return null
        }
        val lines = head.toString().split("\r\n")
        val first = lines.firstOrNull()?.split(' ') ?: return null
        if (first.size < 2) return null
        val headers = lines.drop(1).filter { it.contains(':') }
            .associate { it.substringBefore(':').trim().lowercase() to it.substringAfter(':').trim() }
        val len = headers["content-length"]?.toIntOrNull()?.coerceIn(0, 1 shl 20) ?: 0
        val body = ByteArray(len)
        var read = 0
        while (read < len) { val n = input.read(body, read, len - read); if (n < 0) break; read += n }
        return Request(first[0].uppercase(), first[1].substringBefore('?'), headers, String(body, 0, read, Charsets.UTF_8))
    }

    private fun handle(c: Socket) {
        try {
            c.soTimeout = 10_000
            val req = readRequest(BufferedInputStream(c.getInputStream())) ?: return
            val (code, type, body, extra) = respond(req, c.inetAddress?.hostAddress)
            val bytes = body.toByteArray(Charsets.UTF_8)
            val out = c.getOutputStream()
            val head = "HTTP/1.1 $code\r\nContent-Type: $type\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n" +
                "Server: Android/1.0 UPnP/1.0 WatchHub/1.0\r\n" + extra.joinToString("") { "$it\r\n" } + "\r\n"
            out.write(head.toByteArray(Charsets.UTF_8))
            if (req.method != "HEAD") out.write(bytes)
            out.flush()
        } catch (_: Exception) {
        } finally { runCatching { c.close() } }
    }

    private data class Reply(val code: String, val type: String, val body: String, val extra: List<String> = emptyList())
    private const val XML = "text/xml; charset=\"utf-8\""

    private fun respond(req: Request, from: String?): Reply = when {
        req.method == "GET" || req.method == "HEAD" -> when (req.path) {
            "/description.xml" -> Reply("200 OK", XML, description())
            "/AVTransport.xml" -> Reply("200 OK", XML, AVT_SCPD)
            "/RenderingControl.xml" -> Reply("200 OK", XML, RC_SCPD)
            "/ConnectionManager.xml" -> Reply("200 OK", XML, CM_SCPD)
            else -> Reply("404 Not Found", "text/plain", "")
        }
        req.method == "SUBSCRIBE" -> subscribe(req)
        req.method == "UNSUBSCRIBE" -> { req.headers["sid"]?.let { sid -> subs.removeAll { it.sid == sid } }; Reply("200 OK", "text/plain", "") }
        req.method == "POST" && req.path.startsWith("/ctl/") -> soap(req)
        else -> Reply("405 Method Not Allowed", "text/plain", "")
    }

    private fun description() = """<?xml version="1.0" encoding="utf-8"?>
<root xmlns="urn:schemas-upnp-org:device-1-0" xmlns:dlna="urn:schemas-dlna-org:device-1-0">
<specVersion><major>1</major><minor>0</minor></specVersion>
<device>
<deviceType>$DEVICE</deviceType>
<friendlyName>${esc(name)}</friendlyName>
<manufacturer>Watch Hub</manufacturer>
<manufacturerURL>https://github.com/</manufacturerURL>
<modelDescription>Watch Hub</modelDescription>
<modelName>Watch Hub</modelName>
<modelNumber>1</modelNumber>
<UDN>uuid:$uuid</UDN>
<dlna:X_DLNADOC>DMR-1.50</dlna:X_DLNADOC>
<serviceList>
<service><serviceType>$AVT</serviceType><serviceId>urn:upnp-org:serviceId:AVTransport</serviceId><SCPDURL>/AVTransport.xml</SCPDURL><controlURL>/ctl/AVTransport</controlURL><eventSubURL>/evt/AVTransport</eventSubURL></service>
<service><serviceType>$RC</serviceType><serviceId>urn:upnp-org:serviceId:RenderingControl</serviceId><SCPDURL>/RenderingControl.xml</SCPDURL><controlURL>/ctl/RenderingControl</controlURL><eventSubURL>/evt/RenderingControl</eventSubURL></service>
<service><serviceType>$CM</serviceType><serviceId>urn:upnp-org:serviceId:ConnectionManager</serviceId><SCPDURL>/ConnectionManager.xml</SCPDURL><controlURL>/ctl/ConnectionManager</controlURL><eventSubURL>/evt/ConnectionManager</eventSubURL></service>
</serviceList>
</device>
</root>"""

    internal fun soapAction(req: Request): String = req.headers["soapaction"].orEmpty().trim('"', ' ').substringAfter('#')
        .ifBlank { Regex("""<(?:\w+:)?Body>\s*<(?:\w+:)?(\w+)""").find(req.body)?.groupValues?.get(1).orEmpty() }

    /** An argument of a SOAP call, its XML entities undone. */
    internal fun arg(body: String, name: String): String? =
        Regex("""<(?:\w+:)?$name(?:\s[^>]*)?>(.*?)</(?:\w+:)?$name>""", RegexOption.DOT_MATCHES_ALL).find(body)?.groupValues?.get(1)?.let(::unesc)
            ?: if (Regex("""<(?:\w+:)?$name\s*/>""").containsMatchIn(body)) "" else null

    private fun soap(req: Request): Reply {
        val service = when (req.path) { "/ctl/AVTransport" -> AVT; "/ctl/RenderingControl" -> RC; else -> CM }
        val action = soapAction(req)
        val b = req.body
        val out: List<Pair<String, String>> = try {
            when (action) {
                "SetAVTransportURI" -> { setUri(arg(b, "CurrentURI").orEmpty().trim(), arg(b, "CurrentURIMetaData").orEmpty()); emptyList() }
                "SetNextAVTransportURI" -> emptyList()
                "Play" -> { play(); emptyList() }
                "Pause" -> { onMain { player?.pause() }; state = "PAUSED_PLAYBACK"; notifyState(); emptyList() }
                "Stop" -> { stopPlayback(); emptyList() }
                "Seek" -> { seek(arg(b, "Unit").orEmpty(), arg(b, "Target").orEmpty()); emptyList() }
                "Next", "Previous" -> emptyList()
                "GetTransportInfo" -> listOf("CurrentTransportState" to state, "CurrentTransportStatus" to "OK", "CurrentSpeed" to "1")
                "GetPositionInfo" -> listOf("Track" to (if (uri != null) "1" else "0"), "TrackDuration" to time(durationMs),
                    "TrackMetaData" to meta, "TrackURI" to uri.orEmpty(), "RelTime" to time(positionMs), "AbsTime" to time(positionMs),
                    "RelCount" to "2147483647", "AbsCount" to "2147483647")
                "GetMediaInfo" -> listOf("NrTracks" to (if (uri != null) "1" else "0"), "MediaDuration" to time(durationMs),
                    "CurrentURI" to uri.orEmpty(), "CurrentURIMetaData" to meta, "NextURI" to "", "NextURIMetaData" to "",
                    "PlayMedium" to "NETWORK", "RecordMedium" to "NOT_IMPLEMENTED", "WriteStatus" to "NOT_IMPLEMENTED")
                "GetTransportSettings" -> listOf("PlayMode" to "NORMAL", "RecQualityMode" to "NOT_IMPLEMENTED")
                "GetCurrentTransportActions" -> listOf("Actions" to "Play,Pause,Stop,Seek")
                "GetDeviceCapabilities" -> listOf("PlayMedia" to "NETWORK", "RecMedia" to "NOT_IMPLEMENTED", "RecQualityModes" to "NOT_IMPLEMENTED")
                "GetVolume" -> listOf("CurrentVolume" to volume().toString())
                "SetVolume" -> { setVolume(arg(b, "DesiredVolume")?.toIntOrNull() ?: volume()); emptyList() }
                "GetMute" -> listOf("CurrentMute" to if (muted()) "1" else "0")
                "SetMute" -> { setMute(arg(b, "DesiredMute").let { it == "1" || it.equals("true", true) }); emptyList() }
                "ListPresets" -> listOf("CurrentPresetNameList" to "FactoryDefaults")
                "SelectPreset" -> emptyList()
                "GetProtocolInfo" -> listOf("Source" to "", "Sink" to SINK)
                "GetCurrentConnectionIDs" -> listOf("ConnectionIDs" to "0")
                "GetCurrentConnectionInfo" -> listOf("RcsID" to "0", "AVTransportID" to "0", "ProtocolInfo" to "",
                    "PeerConnectionManager" to "", "PeerConnectionID" to "-1", "Direction" to "Input", "Status" to "OK")
                else -> return fault(401, "Invalid Action")
            }
        } catch (_: Exception) { return fault(501, "Action Failed") }
        val args = out.joinToString("") { (k, v) -> "<$k>${esc(v)}</$k>" }
        return Reply("200 OK", XML, """<?xml version="1.0" encoding="utf-8"?><s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/"><s:Body><u:${action}Response xmlns:u="$service">$args</u:${action}Response></s:Body></s:Envelope>""")
    }

    private fun fault(code: Int, text: String) = Reply("500 Internal Server Error", XML,
        """<?xml version="1.0" encoding="utf-8"?><s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/"><s:Body><s:Fault><faultcode>s:Client</faultcode><faultstring>UPnPError</faultstring><detail><UPnPError xmlns="urn:schemas-upnp-org:control-1-0"><errorCode>$code</errorCode><errorDescription>$text</errorDescription></UPnPError></detail></s:Fault></s:Body></s:Envelope>""")

    // ---------------- playing ----------------

    private fun setUri(link: String, metadata: String) {
        if (link.isBlank()) return
        uri = link
        meta = metadata
        title = Regex("""<dc:title>(.*?)</dc:title>""", RegexOption.DOT_MATCHES_ALL).find(metadata)?.groupValues?.get(1)?.let(::unesc)
            ?.trim()?.takeIf { it.isNotBlank() } ?: link.substringAfterLast('/').substringBefore('?').take(60).ifBlank { "Watch Hub" }
        mime = Regex("""protocolInfo="[^:"]*:[^:"]*:([^:"]+):""").find(metadata)?.groupValues?.get(1)?.lowercase()
            ?.takeIf { it.contains("mpegurl") || it.startsWith("video/") || it.startsWith("audio/") }
        pendingSeek = null
        positionMs = 0; durationMs = 0
        state = "STOPPED"
        // A new video while another plays: it replaces it at once (most phones send «Play» right after anyway).
        onMain { if (activity != null && playingUri != link) startPlayer() }
        notifyState()
    }

    private fun play() {
        if (uri == null) return
        onMain {
            val p = player
            if (p != null && playingUri == uri) { p.play(); state = "PLAYING" } else startPlayer()
        }
        notifyState()
    }

    /** Main thread: opens Watch Hub's player on the phone's link. */
    private fun startPlayer() {
        val link = uri ?: return
        val c = app ?: return
        val old = activity
        if (old != null) { activity = null; player = null; runCatching { old.finish() } }
        playingUri = link
        launching = true
        state = "TRANSITIONING"
        val entry = WatchEntry("dlna:${link.hashCode()}", WatchEntry.MOVIE, link.hashCode().toString(), title)
        CastBridge.startAt = pendingSeek?.also { pendingSeek = null }
        try {
            PlayerActivity.startDlna(c, QueueItem(listOf(link), entry, mimeType = mime, recordHistory = false))
        } catch (_: Exception) { launching = false; state = "STOPPED" }
        // Android may not let the player open (Watch Hub was in the background).
        main.postDelayed({ if (launching && activity == null) { launching = false; state = "STOPPED"; notifyState() } }, 12_000)
    }

    private fun stopPlayback() {
        onMain {
            val a = activity
            activity = null; player = null; playingUri = null; launching = false
            a?.let { runCatching { it.finish() } }
        }
        state = "STOPPED"
        positionMs = 0
        notifyState()
    }

    private fun seek(unit: String, target: String) {
        val ms = when {
            unit.equals("REL_TIME", true) || unit.equals("ABS_TIME", true) || target.contains(':') -> parseTime(target)
            unit.equals("ABS_COUNT", true) || unit.equals("REL_COUNT", true) -> null
            else -> parseTime(target)
        } ?: return
        pendingSeek = ms
        positionMs = ms
        onMain { applySeek() }
    }

    private fun applySeek() {
        val p = player ?: return
        val at = pendingSeek ?: return
        if (p.playbackState != Player.STATE_READY && p.playbackState != Player.STATE_BUFFERING) return
        pendingSeek = null
        p.seekTo(at)
    }

    /** Called by the player opened here for a phone. */
    fun attach(a: Activity, p: ExoPlayer) {
        activity = a
        player = p
        launching = false
        main.removeCallbacks(ticker)
        main.post(ticker)
    }

    fun detach(a: Activity) {
        if (activity !== a) return
        activity = null; player = null; playingUri = null
        main.removeCallbacks(ticker)
        state = "STOPPED"
        notifyState()
    }

    private val ticker = object : Runnable {
        override fun run() {
            val p = player ?: return
            applySeek()
            positionMs = p.currentPosition.coerceAtLeast(0)
            durationMs = p.duration.takeIf { it > 0 && it != C.TIME_UNSET } ?: 0L
            val now = when {
                p.playbackState == Player.STATE_ENDED -> "STOPPED"
                p.isPlaying -> "PLAYING"
                p.playWhenReady && (p.playbackState == Player.STATE_BUFFERING || p.playbackState == Player.STATE_IDLE) -> "TRANSITIONING"
                else -> "PAUSED_PLAYBACK"
            }
            if (now != state) { state = now; notifyState() }
            main.postDelayed(this, 500)
        }
    }

    private fun onMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block() else main.post { try { block() } catch (_: Exception) { } }
    }

    // ---------------- volume ----------------

    private fun audio() = app?.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private fun volume(): Int = audio()?.let { a ->
        val max = a.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        a.getStreamVolume(AudioManager.STREAM_MUSIC) * 100 / max
    } ?: 50
    private fun setVolume(v: Int) { audio()?.let { a ->
        val max = a.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        runCatching { a.setStreamVolume(AudioManager.STREAM_MUSIC, (v.coerceIn(0, 100) * max + 50) / 100, 0) }
    } }
    private fun muted(): Boolean = audio()?.let { a ->
        if (android.os.Build.VERSION.SDK_INT >= 23) a.isStreamMute(AudioManager.STREAM_MUSIC) else false
    } ?: false
    private fun setMute(on: Boolean) { audio()?.let { a ->
        runCatching { a.adjustStreamVolume(AudioManager.STREAM_MUSIC, if (on) AudioManager.ADJUST_MUTE else AudioManager.ADJUST_UNMUTE, 0) }
    } }

    // ---------------- events (some phones only follow these) ----------------

    private class Sub(val sid: String, val callback: String, val service: String) { var seq = 0 }
    private val subs = CopyOnWriteArrayList<Sub>()
    private val events by lazy { okhttp3.OkHttpClient.Builder().callTimeout(4, java.util.concurrent.TimeUnit.SECONDS).build() }

    private fun subscribe(req: Request): Reply {
        val sid = req.headers["sid"]
        if (sid != null) return Reply("200 OK", "text/plain", "", listOf("SID: $sid", "TIMEOUT: Second-1800"))
        val cb = Regex("<([^>]+)>").find(req.headers["callback"].orEmpty())?.groupValues?.get(1) ?: return Reply("412 Precondition Failed", "text/plain", "")
        val service = when { req.path.contains("AVTransport") -> AVT; req.path.contains("Rendering") -> RC; else -> CM }
        val s = Sub("uuid:" + UUID.randomUUID(), cb, service)
        subs.removeAll { it.callback == cb && it.service == service }
        subs += s
        // The first event goes right after the answer.
        main.postDelayed({ Thread({ send(s) }, "dlna-event").apply { isDaemon = true; start() } }, 300)
        return Reply("200 OK", "text/plain", "", listOf("SID: ${s.sid}", "TIMEOUT: Second-1800"))
    }

    private fun notifyState() {
        val list = subs.filter { it.service == AVT }
        if (list.isEmpty()) return
        Thread({ list.forEach(::send) }, "dlna-event").apply { isDaemon = true; start() }
    }

    private fun send(s: Sub) {
        val last = when (s.service) {
            AVT -> """<Event xmlns="urn:schemas-upnp-org:metadata-1-0/AVT/"><InstanceID val="0"><TransportState val="$state"/><TransportStatus val="OK"/><CurrentTransportActions val="Play,Pause,Stop,Seek"/><CurrentTrackDuration val="${time(durationMs)}"/><AVTransportURI val="${esc(uri.orEmpty())}"/></InstanceID></Event>"""
            RC -> """<Event xmlns="urn:schemas-upnp-org:metadata-1-0/RCS/"><InstanceID val="0"><Volume channel="Master" val="${volume()}"/><Mute channel="Master" val="${if (muted()) 1 else 0}"/></InstanceID></Event>"""
            else -> null
        }
        val body = if (last != null) """<?xml version="1.0" encoding="utf-8"?><e:propertyset xmlns:e="urn:schemas-upnp-org:event-1-0"><e:property><LastChange>${esc(last)}</LastChange></e:property></e:propertyset>"""
            else """<?xml version="1.0" encoding="utf-8"?><e:propertyset xmlns:e="urn:schemas-upnp-org:event-1-0"><e:property><SinkProtocolInfo>${esc(SINK)}</SinkProtocolInfo></e:property></e:propertyset>"""
        try {
            val r = okhttp3.Request.Builder().url(s.callback)
                .method("NOTIFY", body.toRequestBody("text/xml; charset=\"utf-8\"".toMediaType()))
                .header("NT", "upnp:event").header("NTS", "upnp:propchange").header("SID", s.sid).header("SEQ", (s.seq++).toString()).build()
            events.newCall(r).execute().close()
        } catch (_: Exception) { }
    }

    // ---------------- helpers ----------------

    internal fun time(ms: Long): String {
        val s = (ms / 1000).coerceAtLeast(0)
        return String.format(java.util.Locale.US, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60)
    }

    internal fun parseTime(t: String): Long? {
        val p = t.trim().split(':')
        if (p.size !in 2..3) return t.trim().toDoubleOrNull()?.let { (it * 1000).toLong() }
        val nums = p.map { it.toDoubleOrNull() ?: return null }
        val sec = if (nums.size == 3) nums[0] * 3600 + nums[1] * 60 + nums[2] else nums[0] * 60 + nums[1]
        return (sec * 1000).toLong().takeIf { it >= 0 }
    }

    internal fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&apos;")
    internal fun unesc(s: String) = s.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'")
        .replace("&#39;", "'").replace("&amp;", "&")

    private const val SINK = "http-get:*:video/mp4:*,http-get:*:video/x-matroska:*,http-get:*:video/mpeg:*,http-get:*:video/mp2t:*," +
        "http-get:*:video/MP2T:*,http-get:*:video/webm:*,http-get:*:video/quicktime:*,http-get:*:video/x-msvideo:*,http-get:*:video/avi:*," +
        "http-get:*:video/x-flv:*,http-get:*:video/3gpp:*,http-get:*:application/vnd.apple.mpegurl:*,http-get:*:application/x-mpegURL:*," +
        "http-get:*:audio/mpeg:*,http-get:*:audio/mp4:*,http-get:*:audio/aac:*,http-get:*:audio/x-flac:*,http-get:*:audio/wav:*," +
        "http-get:*:video/*:*,http-get:*:audio/*:*,http-get:*:*:*"

    // ---------------- service descriptions ----------------

    private fun scpd(actions: String, vars: String) = """<?xml version="1.0" encoding="utf-8"?>
<scpd xmlns="urn:schemas-upnp-org:service-1-0"><specVersion><major>1</major><minor>0</minor></specVersion>
<actionList>$actions</actionList><serviceStateTable>$vars</serviceStateTable></scpd>"""

    /** name(in arg:var, out arg:var …) */
    private fun action(name: String, vararg args: String) = "<action><name>$name</name><argumentList>" + args.joinToString("") { a ->
        val (dir, rest) = a.split(' ', limit = 2)
        val (arg, v) = rest.split(':')
        "<argument><name>$arg</name><direction>$dir</direction><relatedStateVariable>$v</relatedStateVariable></argument>"
    } + "</argumentList></action>"

    private fun vars(vararg v: String) = v.joinToString("") { d ->
        val (n, t) = d.split(':')
        val events = if (n == "LastChange") "yes" else "no"
        "<stateVariable sendEvents=\"$events\"><name>$n</name><dataType>$t</dataType></stateVariable>"
    }

    private val ID = "in InstanceID:A_ARG_TYPE_InstanceID"
    internal val AVT_SCPD by lazy { scpd(
        action("SetAVTransportURI", ID, "in CurrentURI:AVTransportURI", "in CurrentURIMetaData:AVTransportURIMetaData") +
        action("SetNextAVTransportURI", ID, "in NextURI:NextAVTransportURI", "in NextURIMetaData:NextAVTransportURIMetaData") +
        action("Play", ID, "in Speed:TransportPlaySpeed") + action("Pause", ID) + action("Stop", ID) +
        action("Seek", ID, "in Unit:A_ARG_TYPE_SeekMode", "in Target:A_ARG_TYPE_SeekTarget") +
        action("GetTransportInfo", ID, "out CurrentTransportState:TransportState", "out CurrentTransportStatus:TransportStatus", "out CurrentSpeed:TransportPlaySpeed") +
        action("GetPositionInfo", ID, "out Track:CurrentTrack", "out TrackDuration:CurrentTrackDuration", "out TrackMetaData:CurrentTrackMetaData",
            "out TrackURI:CurrentTrackURI", "out RelTime:RelativeTimePosition", "out AbsTime:AbsoluteTimePosition",
            "out RelCount:RelativeCounterPosition", "out AbsCount:AbsoluteCounterPosition") +
        action("GetMediaInfo", ID, "out NrTracks:NumberOfTracks", "out MediaDuration:CurrentMediaDuration", "out CurrentURI:AVTransportURI",
            "out CurrentURIMetaData:AVTransportURIMetaData", "out NextURI:NextAVTransportURI", "out NextURIMetaData:NextAVTransportURIMetaData",
            "out PlayMedium:PlaybackStorageMedium", "out RecordMedium:RecordStorageMedium", "out WriteStatus:RecordMediumWriteStatus") +
        action("GetTransportSettings", ID, "out PlayMode:CurrentPlayMode", "out RecQualityMode:CurrentRecordQualityMode") +
        action("GetCurrentTransportActions", ID, "out Actions:CurrentTransportActions") +
        action("GetDeviceCapabilities", ID, "out PlayMedia:PossiblePlaybackStorageMedia", "out RecMedia:PossibleRecordStorageMedia",
            "out RecQualityModes:PossibleRecordQualityModes") +
        action("Next", ID) + action("Previous", ID),
        vars("A_ARG_TYPE_InstanceID:ui4", "AVTransportURI:string", "AVTransportURIMetaData:string", "NextAVTransportURI:string",
            "NextAVTransportURIMetaData:string", "TransportPlaySpeed:string", "A_ARG_TYPE_SeekMode:string", "A_ARG_TYPE_SeekTarget:string",
            "TransportState:string", "TransportStatus:string", "CurrentTrack:ui4", "CurrentTrackDuration:string", "CurrentTrackMetaData:string",
            "CurrentTrackURI:string", "RelativeTimePosition:string", "AbsoluteTimePosition:string", "RelativeCounterPosition:i4",
            "AbsoluteCounterPosition:i4", "NumberOfTracks:ui4", "CurrentMediaDuration:string", "PlaybackStorageMedium:string",
            "RecordStorageMedium:string", "RecordMediumWriteStatus:string", "CurrentPlayMode:string", "CurrentRecordQualityMode:string",
            "CurrentTransportActions:string", "PossiblePlaybackStorageMedia:string", "PossibleRecordStorageMedia:string",
            "PossibleRecordQualityModes:string", "LastChange:string")) }

    internal val RC_SCPD by lazy { scpd(
        action("GetVolume", ID, "in Channel:A_ARG_TYPE_Channel", "out CurrentVolume:Volume") +
        action("SetVolume", ID, "in Channel:A_ARG_TYPE_Channel", "in DesiredVolume:Volume") +
        action("GetMute", ID, "in Channel:A_ARG_TYPE_Channel", "out CurrentMute:Mute") +
        action("SetMute", ID, "in Channel:A_ARG_TYPE_Channel", "in DesiredMute:Mute") +
        action("ListPresets", ID, "out CurrentPresetNameList:PresetNameList") +
        action("SelectPreset", ID, "in PresetName:A_ARG_TYPE_PresetName"),
        vars("A_ARG_TYPE_InstanceID:ui4", "A_ARG_TYPE_Channel:string", "Volume:ui2", "Mute:boolean", "PresetNameList:string",
            "A_ARG_TYPE_PresetName:string", "LastChange:string")) }

    internal val CM_SCPD by lazy { scpd(
        action("GetProtocolInfo", "out Source:SourceProtocolInfo", "out Sink:SinkProtocolInfo") +
        action("GetCurrentConnectionIDs", "out ConnectionIDs:CurrentConnectionIDs") +
        action("GetCurrentConnectionInfo", "in ConnectionID:A_ARG_TYPE_ConnectionID", "out RcsID:A_ARG_TYPE_RcsID",
            "out AVTransportID:A_ARG_TYPE_AVTransportID", "out ProtocolInfo:A_ARG_TYPE_ProtocolInfo",
            "out PeerConnectionManager:A_ARG_TYPE_ConnectionManager", "out PeerConnectionID:A_ARG_TYPE_ConnectionID",
            "out Direction:A_ARG_TYPE_Direction", "out Status:A_ARG_TYPE_ConnectionStatus"),
        vars("SourceProtocolInfo:string", "SinkProtocolInfo:string", "CurrentConnectionIDs:string", "A_ARG_TYPE_ConnectionID:i4",
            "A_ARG_TYPE_RcsID:i4", "A_ARG_TYPE_AVTransportID:i4", "A_ARG_TYPE_ProtocolInfo:string", "A_ARG_TYPE_ConnectionManager:string",
            "A_ARG_TYPE_Direction:string", "A_ARG_TYPE_ConnectionStatus:string")) }
}
