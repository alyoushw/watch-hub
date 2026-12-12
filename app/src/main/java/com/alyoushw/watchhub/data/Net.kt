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
        .dns(SafeDns)
        .build()

    private val _changes = MutableStateFlow(0)

    /** Goes up by one each time the network changes (the player reconnects on it). */
    val changes: StateFlow<Int> = _changes.asStateFlow()

    private var current: Network? = null

    fun watch(context: Context) {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return
        runCatching {
            cm.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    val before = current
                    current = network
                    if (before != null && before != network) changed()
                }

                override fun onLost(network: Network) {
                    if (network == current) streams.connectionPool.evictAll()
                }
            })
        }
    }

    /** Disk copy of the lists the app showed (films, series, anime, matches), set once at start. */
    @Volatile var offlineCache: okhttp3.Cache? = null

    fun initOfflineCache(context: Context) {
        if (offlineCache == null) offlineCache = runCatching { okhttp3.Cache(java.io.File(context.cacheDir, "offline_http"), 150L * 1024 * 1024) }.getOrNull()
    }

    private fun changed() {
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
    return factory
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
