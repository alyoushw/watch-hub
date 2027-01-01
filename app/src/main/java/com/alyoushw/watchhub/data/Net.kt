package com.alyoushw.watchhub.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/**
 * One connection pool for the Xtream account (its lists and its streams), dropped whenever the
 * phone moves to another network (Wi-Fi ↔ mobile data). Old connections made on the network
 * that is gone would otherwise hang until they time out, and the stream would not come back.
 */
object Net {
    val streams: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .dns(CurrentDns)
        .socketFactory(CurrentSockets)
        .build()

    /** The connection manager, once [watch] ran: new connections go over its current network. */
    @Volatile private var cm: ConnectivityManager? = null

    /** When the network last changed (0 = not since the app started). */
    @Volatile var changedAt = 0L
        private set

    private fun network(): Network? = runCatching { cm?.activeNetwork }.getOrNull()

    /**
     * Every new connection is made on the network in use now. After Wi-Fi ↔ mobile data a socket
     * could otherwise still be opened on the network that is going away, and fail until a restart.
     */
    private object CurrentSockets : javax.net.SocketFactory() {
        private fun f(): javax.net.SocketFactory = network()?.socketFactory ?: getDefault()
        override fun createSocket(): java.net.Socket = f().createSocket()
        override fun createSocket(host: String?, port: Int) = f().createSocket(host, port)
        override fun createSocket(host: String?, port: Int, localHost: java.net.InetAddress?, localPort: Int) =
            f().createSocket(host, port, localHost, localPort)
        override fun createSocket(host: java.net.InetAddress?, port: Int) = f().createSocket(host, port)
        override fun createSocket(address: java.net.InetAddress?, port: Int, localAddress: java.net.InetAddress?, localPort: Int) =
            f().createSocket(address, port, localAddress, localPort)
    }

    /** Addresses asked of the network in use now (the hidden film sites still over encrypted DNS). */
    private object CurrentDns : okhttp3.Dns {
        override fun lookup(hostname: String): List<java.net.InetAddress> {
            if (!SafeDns.handles(hostname)) {
                val n = network()
                if (n != null) {
                    runCatching { n.getAllByName(hostname).toList() }.getOrNull()?.takeIf { it.isNotEmpty() }?.let { return it }
                }
            }
            return SafeDns.lookup(hostname)
        }
    }

    private val _changes = MutableStateFlow(0)

    /** Goes up by one each time the network changes (the player reconnects on it). */
    val changes: StateFlow<Int> = _changes.asStateFlow()

    private var current: Network? = null
    private var lost = false

    fun watch(context: Context) {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return
        this.cm = cm
        runCatching {
            cm.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    val before = current
                    current = network
                    // Another network, or back after none (the player reconnects on it at once).
                    if ((before != null && before != network) || lost) changed()
                    lost = false
                }

                override fun onLost(network: Network) {
                    if (network == current) {
                        current = null
                        lost = true
                        changed()
                    }
                }
            })
        }
    }

    /** Disk copy of the lists the app showed (films, series, anime, matches), set once at start. */
    @Volatile var offlineCache: okhttp3.Cache? = null

    fun initOfflineCache(context: Context) {
        if (offlineCache == null) offlineCache = runCatching { okhttp3.Cache(java.io.File(context.cacheDir, "offline_http"), 150L * 1024 * 1024) }.getOrNull()
    }

    /**
     * The network changed: the running downloads are stopped now (while the old network may still
     * carry the goodbye, so an IPTV server frees that connection) and nothing old is reused.
     */
    private fun changed() {
        changedAt = System.currentTimeMillis()
        runCatching { streams.dispatcher.cancelAll() }
        streams.connectionPool.evictAll()
        _changes.value++
    }
}

/**
 * The player's decoders: the device's own first, and FFmpeg's (built into the app) for sound the
 * device cannot decode — Dolby AC3 / E-AC3, DTS, MP2 — common on channels and missing on many car
 * screens. With [forceSoftwareAudio] FFmpeg goes first (for devices that claim a format but play
 * it silent).
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
fun playerRenderers(context: android.content.Context): androidx.media3.exoplayer.DefaultRenderersFactory {
    val force = context.getSharedPreferences("player", android.content.Context.MODE_PRIVATE).getBoolean("softwareAudio", false)
    val factory = androidx.media3.exoplayer.DefaultRenderersFactory(context)
        .setExtensionRendererMode(
            if (force) androidx.media3.exoplayer.DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER
            else androidx.media3.exoplayer.DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON,
        )
        .setEnableDecoderFallback(true)
        // A picture decoder that broke on this channel is skipped, so the next one (another of the device's, or Android's
        // own software decoder) gets it: a 4K that stumbled on the screen's first decoder can still play, if slower.
        .setMediaCodecSelector { mime, secure, tunneling ->
            val all = androidx.media3.exoplayer.mediacodec.MediaCodecUtil.getDecoderInfos(mime, secure, tunneling)
            val ok = all.filter { it.name !in BadDecoders.names }
            ok.ifEmpty { all }
        }
    return factory
}

/** The picture decoders that broke on the channel playing now (cleared when the channel changes). */
object BadDecoders {
    val names: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()
}

/**
 * Without internet the screens show the last copy they loaded instead of an error: every answer is kept on disk,
 * online it is always asked again (never shown stale), and only when the network fails is the kept copy used.
 */
fun OkHttpClient.Builder.offlineFallback(freshFor: (okhttp3.HttpUrl) -> Int = { 0 }): OkHttpClient.Builder {
    val cache = Net.offlineCache ?: return this
    return cache(cache)
        .addNetworkInterceptor { chain ->
            val r = chain.proceed(chain.request())
            // [freshFor] seconds: a page opened again within that time comes straight from the phone, no waiting.
            val fresh = freshFor(chain.request().url)
            if (r.isSuccessful) r.newBuilder().header("Cache-Control", if (fresh > 0) "max-age=$fresh" else "no-cache")
                .removeHeader("Pragma").removeHeader("Expires").build() else r
        }
        .addInterceptor { chain ->
            val req = chain.request()
            try {
                chain.proceed(req)
            } catch (e: java.io.IOException) {
                if (req.method != "GET") throw e
                val kept = chain.proceed(req.newBuilder().cacheControl(okhttp3.CacheControl.FORCE_CACHE).build())
                if (kept.code == 504) { kept.close(); throw e }
                kept
            }
        }
}
