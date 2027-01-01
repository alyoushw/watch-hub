package com.alyoushw.watchhub.mirror

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.DisplayMetrics
import android.view.Display
import android.widget.Toast
import com.alyoushw.watchhub.R
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.Inet4Address
import kotlinx.coroutines.async
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.security.SecureRandom
import java.util.concurrent.atomic.AtomicBoolean

/**
 * «عرض الشاشة»: a phone with Watch Hub shows its screen (and sound) on a TV or a car screen that has Watch Hub,
 * over the same Wi-Fi. The receiver announces itself on the network; the phone sends H.264 video and PCM sound.
 */
internal object Wire {
    const val MAGIC = 0x57484D31 // "WHM1"
    const val TYPE = "_whmirror._tcp"
    const val PORT = 47830
    const val OK = 1
    const val BAD_CODE = 2
    const val BUSY = 3
    const val CHECK = 0
    const val STREAM = 1
    const val VIDEO_CONFIG = 1
    const val VIDEO = 2
    const val AUDIO = 3
    /** A whole picture (the decoder can start again from it after pictures were dropped). */
    const val VIDEO_KEY = 4
    /** «Who are you»: the screen answers its name and kind (for finding it where the network hides devices). */
    const val INFO = 2
    const val BYE = 9
    const val RATE = 48_000
    const val MAX_PACKET = 8 * 1024 * 1024
}

object MirrorPrefs {
    private fun p(c: Context) = c.applicationContext.getSharedPreferences("mirror", Context.MODE_PRIVATE)
    val receivingFlow = MutableStateFlow<Boolean?>(null)

    fun receiving(c: Context): Boolean = p(c).getBoolean("receive", false)
    fun setReceiving(c: Context, on: Boolean) {
        p(c).edit().putBoolean("receive", on).apply()
        receivingFlow.value = on
        if (on) MirrorReceiver.start(c) else MirrorReceiver.stop()
    }

    fun isTvDevice(c: Context): Boolean = c.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK) ||
        !c.packageManager.hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN)

    fun name(c: Context): String = p(c).getString("name", null)?.takeIf { it.isNotBlank() }
        ?: ((if (isTvDevice(c)) "تلفزيون " else "شاشة ") + Build.MODEL.orEmpty().take(20)).trim()
    fun setName(c: Context, name: String) {
        p(c).edit().putString("name", name.trim().take(28)).apply()
        if (receiving(c)) { MirrorReceiver.stop(); MirrorReceiver.start(c) }
    }

    fun code(c: Context): String = p(c).getString("code", null) ?: newCode(c)
    fun newCode(c: Context): String = (1000 + SecureRandom().nextInt(9000)).toString().also { p(c).edit().putString("code", it).apply() }
    fun askCode(c: Context): Boolean = p(c).getBoolean("ask_code", true)
    fun setAskCode(c: Context, on: Boolean) = p(c).edit().putBoolean("ask_code", on).apply()

    /** «وين تبي تشغّله؟» answered for good: "screen", "phone", or "ask". */
    fun playChoice(c: Context): String = p(c).getString("play_choice", null) ?: "ask"
    fun setPlayChoice(c: Context, v: String) = p(c).edit().putString("play_choice", v).apply()

    fun sound(c: Context): Boolean = p(c).getBoolean("sound", true)
    fun setSound(c: Context, on: Boolean) = p(c).edit().putBoolean("sound", on).apply()

    fun savedCode(c: Context, device: String): String = p(c).getString("c_$device", null).orEmpty()
    fun saveCode(c: Context, device: String, code: String) = p(c).edit().putString("c_$device", code).apply()

    /** Screens this phone showed on before, so they are listed at once next time (one per line: name|host|port|tv). */
    fun known(c: Context): List<MirrorDiscovery.Device> = p(c).getString("known", null).orEmpty().lines().mapNotNull { l ->
        val f = l.split('|')
        if (f.size < 4) null else MirrorDiscovery.Device(f[0], f[1], f[2].toIntOrNull() ?: Wire.PORT, f[3] == "1")
    }
    fun remember(c: Context, d: MirrorDiscovery.Device) {
        val list = (listOf(d) + known(c).filter { it.host != d.host && it.name != d.name }).take(6)
        p(c).edit().putString("known", list.joinToString("\n") { "${it.name.replace("|", " ")}|${it.host}|${it.port}|${if (it.tv) 1 else 0}" }).apply()
    }

    fun lastHost(c: Context): String = p(c).getString("last_host", null).orEmpty()
    fun setLastHost(c: Context, host: String) = p(c).edit().putString("last_host", host).apply()

    /** What this device is called on the other phones (its own name in Android's settings when it has one). */
    fun senderName(c: Context): String = runCatching { android.provider.Settings.Global.getString(c.contentResolver, "device_name") }
        .getOrNull()?.takeIf { it.isNotBlank() } ?: Build.MODEL.orEmpty()

    /** This device's address on the Wi-Fi, for typing it on the phone when the network hides devices from each other. */
    fun localAddress(): String? = runCatching {
        NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
            .filter { it.isUp && !it.isLoopback }
            .flatMap { it.inetAddresses.toList() }
            .firstOrNull { it is Inet4Address && it.isSiteLocalAddress }?.hostAddress
    }.getOrNull()
}

/** The TV / car side: waits for a phone, then opens [MirrorViewActivity] with its stream. */
object MirrorReceiver {
    class Session(val socket: Socket, val input: DataInputStream, val sender: String)

    private val started = AtomicBoolean(false)
    @Volatile private var server: ServerSocket? = null
    @Volatile private var nsd: NsdManager? = null
    @Volatile private var registration: NsdManager.RegistrationListener? = null
    private val busy = AtomicBoolean(false)
    @Volatile private var pending: Session? = null
    private val main = Handler(Looper.getMainLooper())

    fun startIfEnabled(context: Context) { if (MirrorPrefs.receiving(context)) start(context) }

    fun start(context: Context) {
        if (!started.compareAndSet(false, true)) return
        val app = context.applicationContext
        // Also in every phone's cast list (DLNA): a video from any phone plays here.
        DlnaRenderer.start(app)
        Thread {
            val s = try {
                ServerSocket().apply { reuseAddress = true; bind(InetSocketAddress(Wire.PORT)) }
            } catch (_: Exception) {
                try { ServerSocket(0) } catch (_: Exception) { started.set(false); return@Thread }
            }
            server = s
            register(app, s.localPort)
            while (!s.isClosed) {
                val c = try { s.accept() } catch (_: Exception) { break }
                Thread({ handle(app, c) }, "mirror-hello").apply { isDaemon = true }.start()
            }
        }.apply { isDaemon = true; name = "mirror-server" }.start()
    }

    fun stop() {
        DlnaRenderer.stop()
        val l = registration
        registration = null
        if (l != null) runCatching { nsd?.unregisterService(l) }
        runCatching { server?.close() }
        server = null
        started.set(false)
    }

    private fun register(app: Context, listenPort: Int) {
        try {
            val m = app.getSystemService(NsdManager::class.java) ?: return
            nsd = m
            val info = NsdServiceInfo().apply {
                serviceName = MirrorPrefs.name(app).take(28)
                serviceType = Wire.TYPE
                setPort(listenPort)
                setAttribute("t", if (MirrorPrefs.isTvDevice(app)) "tv" else "screen")
            }
            val l = object : NsdManager.RegistrationListener {
                override fun onServiceRegistered(info: NsdServiceInfo) {}
                override fun onRegistrationFailed(info: NsdServiceInfo, code: Int) {}
                override fun onServiceUnregistered(info: NsdServiceInfo) {}
                override fun onUnregistrationFailed(info: NsdServiceInfo, code: Int) {}
            }
            m.registerService(info, NsdManager.PROTOCOL_DNS_SD, l)
            registration = l
        } catch (_: Exception) { }
    }

    private fun handle(app: Context, c: Socket) {
        try {
            c.tcpNoDelay = true
            c.soTimeout = 8_000
            val input = DataInputStream(BufferedInputStream(c.getInputStream(), 1 shl 16))
            val out = DataOutputStream(c.getOutputStream())
            if (input.readInt() != Wire.MAGIC) { c.close(); return }
            val sender = input.readUTF().take(40)
            val code = input.readUTF()
            val mode = input.readByte().toInt()
            if (mode == Wire.INFO) {
                if (MirrorPrefs.receiving(app)) {
                    out.writeByte(Wire.OK); out.writeUTF(MirrorPrefs.name(app)); out.writeBoolean(MirrorPrefs.isTvDevice(app))
                } else out.writeByte(Wire.BUSY)
                out.flush(); c.close(); return
            }
            val reply = when {
                !MirrorPrefs.receiving(app) -> Wire.BUSY
                MirrorPrefs.askCode(app) && code != MirrorPrefs.code(app) -> Wire.BAD_CODE
                mode == Wire.STREAM && !busy.compareAndSet(false, true) -> Wire.BUSY
                else -> Wire.OK
            }
            out.writeByte(reply)
            out.flush()
            if (reply == Wire.OK && mode == CastWire.CAST) {
                c.soTimeout = 8_000
                val len = input.readInt()
                if (len <= 0 || len > CastWire.MAX_REQUEST) { c.close(); return }
                val bytes = ByteArray(len).also { input.readFully(it) }
                val req = try { castJson.decodeFromString(CastRequest.serializer(), bytes.decodeToString()) } catch (_: Exception) { c.close(); return }
                CastBridge.serve(app, c, input, out, req)
                return
            }
            if (reply != Wire.OK || mode != Wire.STREAM) { c.close(); return }
            // Frames come at least every tenth of a second (the phone repeats a still picture): a long silence means it is gone.
            c.soTimeout = 15_000
            val session = Session(c, input, sender)
            pending = session
            main.post {
                try {
                    app.startActivity(Intent(app, MirrorViewActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                } catch (_: Exception) { }
            }
            // Android may not let the page open (the app was in the background): free the receiver again.
            main.postDelayed({ if (pending === session) { pending = null; runCatching { c.close() }; busy.set(false) } }, 10_000)
        } catch (_: Exception) {
            runCatching { c.close() }
        }
    }

    internal fun take(): Session? = pending.also { pending = null }
    internal fun done() { busy.set(false) }
}

/** The phone side: finds the screens on the Wi-Fi that wait for a phone. */
class MirrorDiscovery(context: Context) {
    data class Device(val name: String, val host: String, val port: Int, val tv: Boolean)

    private val app = context.applicationContext
    val devices = MutableStateFlow<List<Device>>(emptyList())
    private val nsd = app.getSystemService(NsdManager::class.java)
    private var lock: WifiManager.MulticastLock? = null
    private var listener: NsdManager.DiscoveryListener? = null
    private val queue = ArrayDeque<NsdServiceInfo>()
    private var resolving = false
    private val main = Handler(Looper.getMainLooper())

    fun start() {
        if (listener != null || nsd == null) return
        runCatching {
            lock = (app.getSystemService(Context.WIFI_SERVICE) as? WifiManager)?.createMulticastLock("watchhub-mirror")?.apply { setReferenceCounted(false); acquire() }
        }
        val l = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(type: String) {}
            override fun onDiscoveryStopped(type: String) {}
            override fun onStartDiscoveryFailed(type: String, code: Int) {}
            override fun onStopDiscoveryFailed(type: String, code: Int) {}
            override fun onServiceFound(info: NsdServiceInfo) { main.post { queue.addLast(info); next() } }
            override fun onServiceLost(info: NsdServiceInfo) { main.post { devices.value = devices.value.filter { it.name != info.serviceName } } }
        }
        try {
            nsd.discoverServices(Wire.TYPE, NsdManager.PROTOCOL_DNS_SD, l)
            listener = l
        } catch (_: Exception) { }
    }

    /** Android resolves one service at a time. */
    @Suppress("DEPRECATION")
    private fun next() {
        if (resolving || nsd == null) return
        val info = queue.removeFirstOrNull() ?: return
        resolving = true
        try {
            nsd.resolveService(info, object : NsdManager.ResolveListener {
                override fun onResolveFailed(i: NsdServiceInfo, code: Int) { main.post { resolving = false; next() } }
                override fun onServiceResolved(i: NsdServiceInfo) {
                    val host = i.host?.hostAddress
                    val tv = runCatching { i.attributes["t"]?.decodeToString() }.getOrNull() != "screen"
                    main.post {
                        resolving = false
                        if (host != null) {
                            val d = Device(i.serviceName, host, i.port, tv)
                            devices.value = devices.value.filter { it.name != d.name } + d
                        }
                        next()
                    }
                }
            })
        } catch (_: Exception) { resolving = false }
    }

    fun stop() {
        listener?.let { l -> runCatching { nsd?.stopServiceDiscovery(l) } }
        listener = null
        runCatching { lock?.release() }
        lock = null
        queue.clear()
    }

    companion object {
        /** «Who are you» at [host]: its name and kind, or null when no Watch Hub screen waits there. */
        fun info(host: String, port: Int = Wire.PORT, timeoutMs: Int = 600): Device? = try {
            Socket().use { s ->
                s.connect(InetSocketAddress(host, port), timeoutMs)
                s.soTimeout = 2_000
                val out = DataOutputStream(s.getOutputStream())
                out.writeInt(Wire.MAGIC); out.writeUTF(""); out.writeUTF(""); out.writeByte(Wire.INFO)
                out.flush()
                val input = DataInputStream(s.getInputStream())
                if (input.readByte().toInt() != Wire.OK) null else Device(input.readUTF().take(40), host, port, input.readBoolean())
            }
        } catch (_: Exception) { null }

        /**
         * Where the network hides devices from each other (car screens, a phone's hotspot): knock on every address of
         * this phone's own networks (Wi-Fi and hotspot), many at once. About two seconds.
         */
        suspend fun scan(): List<Device> = kotlinx.coroutines.coroutineScope {
            val own = runCatching {
                NetworkInterface.getNetworkInterfaces()?.toList().orEmpty().filter { it.isUp && !it.isLoopback }
                    .flatMap { it.inetAddresses.toList() }.filterIsInstance<Inet4Address>().filter { it.isSiteLocalAddress }
                    .mapNotNull { it.hostAddress }
            }.getOrDefault(emptyList())
            val hosts = own.map { it.substringBeforeLast('.') }.distinct().take(3)
                .flatMap { prefix -> (1..254).map { "$prefix.$it" } }.filter { it !in own }
            val io = kotlinx.coroutines.Dispatchers.IO.limitedParallelism(48)
            hosts.map { h -> async(io) { info(h, Wire.PORT, 500) } }.mapNotNull { it.await() }
        }

        /** Asks the screen whether it takes this phone (and whether the code is right). Off the main thread. */
        fun check(context: Context, host: String, port: Int, code: String): Int = try {
            Socket().use { s ->
                s.connect(InetSocketAddress(host, port), 4_000)
                s.soTimeout = 5_000
                val out = DataOutputStream(s.getOutputStream())
                out.writeInt(Wire.MAGIC); out.writeUTF(MirrorPrefs.senderName(context).take(40)); out.writeUTF(code); out.writeByte(Wire.CHECK)
                out.flush()
                DataInputStream(s.getInputStream()).readByte().toInt()
            }
        } catch (_: Exception) { 0 }
    }
}

/** Sends the phone's screen and sound while it is shown (Android needs a service with a notification for that). */
class MirrorSendService : Service() {
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var socket: Socket? = null
    private var out: DataOutputStream? = null
    private var projection: MediaProjection? = null
    private var display: VirtualDisplay? = null
    @Volatile private var video: Encoder? = null
    @Volatile private var running = false
    private var audioThread: Thread? = null
    private var size = 0 to 0
    private var dpi = 320

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == STOP) { shutdown(null); return START_NOT_STICKY }
        if (running) return START_NOT_STICKY
        val device = intent?.getStringExtra("name").orEmpty()
        channel(this)
        val stopPi = PendingIntent.getService(this, 2, Intent(this, MirrorSendService::class.java).setAction(STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = builder(this).setContentTitle("شاشتك معروضة على $device").setContentText("اضغط لإيقاف العرض")
            .setContentIntent(stopPi).setOngoing(true).build()
        try {
            if (Build.VERSION.SDK_INT >= 29) startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION) else startForeground(ID, n)
        } catch (_: Exception) { stopSelf(); return START_NOT_STICKY }
        val resultCode = intent?.getIntExtra("code", 0) ?: 0
        @Suppress("DEPRECATION")
        val data = intent?.getParcelableExtra<Intent>("data")
        val mpm = getSystemService(MediaProjectionManager::class.java)
        val p = try { if (data != null && mpm != null) mpm.getMediaProjection(resultCode, data) else null } catch (_: Exception) { null }
        if (p == null) { stopSelf(); return START_NOT_STICKY }
        p.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() { shutdown(null) }
        }, main)
        projection = p
        running = true
        active.value = device
        val host = intent?.getStringExtra("host").orEmpty()
        val port = intent?.getIntExtra("port", Wire.PORT) ?: Wire.PORT
        activeDevice = MirrorDiscovery.Device(device, host, port, true)
        instance = this
        paused = false
        val code = intent?.getStringExtra("pin").orEmpty()
        val sound = intent?.getBooleanExtra("sound", false) == true
        Thread({ connect(host, port, code, sound) }, "mirror-send").apply { isDaemon = true }.start()
        return START_NOT_STICKY
    }

    private fun connect(host: String, port: Int, code: String, sound: Boolean) {
        try {
            val s = Socket()
            s.connect(InetSocketAddress(host, port), 5_000)
            s.tcpNoDelay = true
            s.soTimeout = 8_000
            socket = s
            val o = DataOutputStream(BufferedOutputStream(s.getOutputStream(), 1 shl 16))
            o.writeInt(Wire.MAGIC); o.writeUTF(MirrorPrefs.senderName(this).take(40)); o.writeUTF(code); o.writeByte(Wire.STREAM)
            o.flush()
            val reply = DataInputStream(s.getInputStream()).readByte().toInt()
            if (reply != Wire.OK) {
                shutdown(if (reply == Wire.BAD_CODE) "رمز التأكيد غلط" else "الجهاز مشغول أو الاستقبال مطفي فيه")
                return
            }
            s.soTimeout = 0
            out = o
            Thread({ writeLoop(o) }, "mirror-write").apply { isDaemon = true; start() }
            main.post { startVideo() }
            if (sound && Build.VERSION.SDK_INT >= 29 &&
                checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
            ) {
                audioThread = Thread({ sendAudio() }, "mirror-audio").apply { isDaemon = true; start() }
            }
        } catch (_: Exception) {
            shutdown("ما قدرنا نوصل للجهاز. تأكد إنكم على نفس الواي فاي")
        }
    }

    /** The screen size to send: the phone's shape, its long side at most 1280 (light on any network), in steps of 16. */
    private fun measure(): Pair<Int, Int> {
        val m = DisplayMetrics()
        @Suppress("DEPRECATION")
        getSystemService(DisplayManager::class.java)?.getDisplay(Display.DEFAULT_DISPLAY)?.getRealMetrics(m)
        if (m.widthPixels <= 0) { m.widthPixels = 720; m.heightPixels = 1280; m.densityDpi = DisplayMetrics.DENSITY_XHIGH }
        dpi = m.densityDpi
        val scale = minOf(1f, 1280f / maxOf(m.widthPixels, m.heightPixels))
        fun even(v: Float) = (v.toInt() / 16 * 16).coerceAtLeast(16)
        return even(m.widthPixels * scale) to even(m.heightPixels * scale)
    }

    private fun startVideo() {
        val p = projection ?: return
        if (!running) return
        try {
            size = measure()
            val e = Encoder(size.first, size.second)
            video = e
            display = p.createVirtualDisplay("WatchHubMirror", size.first, size.second, dpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, e.surface, null, null)
        } catch (_: Exception) {
            shutdown("ما قدرنا نبدأ عرض الشاشة في هذا الجوال")
        }
    }

    /** The phone turned: a new picture shape for the same screen. */
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        main.postDelayed({
            val d = display ?: return@postDelayed
            if (!running) return@postDelayed
            val now = measure()
            if (now == size) return@postDelayed
            try {
                val old = video
                val e = Encoder(now.first, now.second)
                size = now
                video = e
                d.resize(now.first, now.second, dpi)
                d.surface = e.surface
                old?.stop()
            } catch (_: Exception) { shutdown("انقطع العرض") }
        }, 300)
    }

    private class Packet(val type: Int, val pts: Long, val bytes: ByteArray, val w: Int = 0, val h: Int = 0)
    private val queue = java.util.concurrent.LinkedBlockingDeque<Packet>()
    private val queued = java.util.concurrent.atomic.AtomicLong(0)
    @Volatile private var needKey = false

    /**
     * Into a small queue that never grows: when the Wi-Fi falls behind, old sound and pictures are dropped (and a whole
     * picture asked for) instead of piling up. Piling up made the sound seconds late and filled the phone's memory.
     */
    private fun send(type: Int, pts: Long, bytes: ByteArray, w: Int = 0, h: Int = 0) {
        if (out == null || !running) return
        // A video of this phone plays on the screen itself now: only the picture's shape goes, so it can start again at once.
        if (paused && type != Wire.VIDEO_CONFIG) return
        val backlog = queued.get()
        when (type) {
            Wire.AUDIO -> if (backlog > 192 * 1024) return
            Wire.VIDEO -> {
                if (needKey) return
                if (backlog > 384 * 1024) { needKey = true; askKeyFrame(); return }
            }
            Wire.VIDEO_KEY -> {
                needKey = false
                if (backlog > 1024 * 1024) dropBacklog()
            }
        }
        queued.addAndGet(bytes.size.toLong())
        queue.offer(Packet(type, pts, bytes, w, h))
    }

    private fun dropBacklog() {
        val keep = ArrayList<Packet>()
        while (true) {
            val p = queue.poll() ?: break
            queued.addAndGet(-p.bytes.size.toLong())
            if (p.type == Wire.VIDEO_CONFIG) keep += p
        }
        keep.forEach { queued.addAndGet(it.bytes.size.toLong()); queue.offer(it) }
    }

    private fun askKeyFrame() {
        runCatching { video?.codec?.setParameters(android.os.Bundle().apply { putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0) }) }
    }

    private fun writeLoop(o: DataOutputStream) {
        var lastWrite = System.currentTimeMillis()
        try {
            while (running) {
                val p = queue.poll(500, java.util.concurrent.TimeUnit.MILLISECONDS)
                if (p == null) {
                    // Nothing to send (paused): a tiny «still here» so the screen keeps the connection.
                    if (System.currentTimeMillis() - lastWrite > 2_000) {
                        o.writeByte(CastWire.PING); o.writeInt(0); o.writeLong(0); o.flush()
                        lastWrite = System.currentTimeMillis()
                    }
                    continue
                }
                lastWrite = System.currentTimeMillis()
                queued.addAndGet(-p.bytes.size.toLong())
                o.writeByte(p.type)
                o.writeInt(p.bytes.size + if (p.type == Wire.VIDEO_CONFIG) 8 else 0)
                o.writeLong(p.pts)
                if (p.type == Wire.VIDEO_CONFIG) { o.writeInt(p.w); o.writeInt(p.h) }
                o.write(p.bytes)
                if (queue.isEmpty()) o.flush()
            }
        } catch (_: InterruptedException) {
        } catch (_: Exception) {
            main.post { shutdown("انقطع الاتصال بالجهاز") }
        } finally {
            queue.clear()
            queued.set(0)
        }
    }

    private inner class Encoder(val w: Int, val h: Int) {
        val codec: MediaCodec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        val surface: android.view.Surface
        @Volatile var alive = true

        init {
            val f = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, w, h).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, 3_500_000)
                setInteger(MediaFormat.KEY_FRAME_RATE, 30)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
                // A still screen still sends a frame every tenth of a second, so the TV never waits on an old picture.
                setLong(MediaFormat.KEY_REPEAT_PREVIOUS_FRAME_AFTER, 100_000L)
                setInteger(MediaFormat.KEY_PRIORITY, 0)
            }
            surface = try {
                codec.configure(f, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                codec.createInputSurface().also { codec.start() }
            } catch (e: Exception) {
                runCatching { codec.release() }
                throw e
            }
            Thread({ drain() }, "mirror-enc").apply { isDaemon = true; start() }
        }

        private fun drain() {
            val info = MediaCodec.BufferInfo()
            while (alive && running) {
                val i = try { codec.dequeueOutputBuffer(info, 20_000) } catch (_: Exception) { break }
                if (i < 0) continue
                try {
                    val buf = codec.getOutputBuffer(i)
                    if (buf != null && info.size > 0 && alive) {
                        val bytes = ByteArray(info.size)
                        buf.position(info.offset)
                        buf.get(bytes, 0, info.size)
                        if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) {
                            send(Wire.VIDEO_CONFIG, 0, bytes, w, h)
                        } else {
                            val key = info.flags and MediaCodec.BUFFER_FLAG_KEY_FRAME != 0
                            send(if (key) Wire.VIDEO_KEY else Wire.VIDEO, info.presentationTimeUs, bytes)
                        }
                    }
                    codec.releaseOutputBuffer(i, false)
                } catch (_: Exception) { break }
            }
        }

        fun stop() {
            alive = false
            runCatching { codec.signalEndOfInputStream() }
            main.postDelayed({ runCatching { codec.stop() }; runCatching { codec.release() }; runCatching { surface.release() } }, 200)
        }
    }

    @Suppress("MissingPermission")
    private fun sendAudio() {
        if (Build.VERSION.SDK_INT < 29) return
        val p = projection ?: return
        var rec: AudioRecord? = null
        try {
            val cfg = AudioPlaybackCaptureConfiguration.Builder(p)
                .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                .addMatchingUsage(AudioAttributes.USAGE_GAME)
                .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
                .build()
            val fmt = AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(Wire.RATE)
                .setChannelMask(AudioFormat.CHANNEL_IN_STEREO).build()
            val min = AudioRecord.getMinBufferSize(Wire.RATE, AudioFormat.CHANNEL_IN_STEREO, AudioFormat.ENCODING_PCM_16BIT)
            rec = AudioRecord.Builder().setAudioFormat(fmt).setBufferSizeInBytes(maxOf(min, 3840 * 4))
                .setAudioPlaybackCaptureConfig(cfg).build()
            rec.startRecording()
            val buf = ByteArray(3840) // 20 ms of stereo sound
            while (running) {
                val n = rec.read(buf, 0, buf.size)
                if (n > 0) send(Wire.AUDIO, System.nanoTime() / 1000, buf.copyOf(n)) else if (n < 0) break
            }
        } catch (_: Exception) {
        } finally {
            runCatching { rec?.stop() }
            runCatching { rec?.release() }
        }
    }

    private fun shutdown(message: String?) {
        if (Looper.myLooper() != Looper.getMainLooper()) { main.post { shutdown(message) }; return }
        val wasRunning = running || socket != null
        running = false
        queue.clear(); queued.set(0)
        video?.stop(); video = null
        runCatching { display?.release() }; display = null
        val p = projection; projection = null
        runCatching { p?.stop() }
        val s = socket; socket = null; out = null
        main.postDelayed({ runCatching { s?.close() } }, 300)
        active.value = null
        activeDevice = null
        if (instance === this) instance = null
        paused = false
        if (message != null && wasRunning) Toast.makeText(this, message, Toast.LENGTH_LONG).show()
        runCatching { stopForeground(true) }
        stopSelf()
    }

    override fun onDestroy() {
        if (running) shutdown(null)
        super.onDestroy()
    }

    companion object {
        private const val ID = 7402
        private const val STOP = "stop"
        private const val CHANNEL = "screen_mirror"
        /** The screen this phone is shown on now (its name), or null. */
        val active = MutableStateFlow<String?>(null)
        /** The same screen with its address (for sending it a video), or null. */
        @Volatile internal var activeDevice: MirrorDiscovery.Device? = null
        @Volatile private var instance: MirrorSendService? = null
        @Volatile private var paused = false

        /** While a video of this phone plays on the screen, the phone's own picture is not sent; afterwards it starts again. */
        internal fun setPaused(on: Boolean) {
            if (paused == on) return
            paused = on
            val s = instance ?: return
            if (!on) { s.needKey = true; s.askKeyFrame() } else { s.queue.clear(); s.queued.set(0) }
        }

        fun stop(context: Context) {
            runCatching { context.startService(Intent(context, MirrorSendService::class.java).setAction(STOP)) }
        }

        internal fun channel(context: Context) {
            if (Build.VERSION.SDK_INT >= 26) context.getSystemService(NotificationManager::class.java)
                ?.createNotificationChannel(NotificationChannel(CHANNEL, "عرض الشاشة", NotificationManager.IMPORTANCE_LOW))
        }

        @Suppress("DEPRECATION")
        internal fun builder(context: Context): Notification.Builder =
            (if (Build.VERSION.SDK_INT >= 26) Notification.Builder(context, CHANNEL) else Notification.Builder(context))
                .setSmallIcon(R.drawable.ic_mirror)
    }
}
