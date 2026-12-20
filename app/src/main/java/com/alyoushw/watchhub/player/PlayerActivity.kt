package com.alyoushw.watchhub.player

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.foundation.layout.Box
import androidx.annotation.OptIn
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.alyoushw.watchhub.WatchHubApp
import com.alyoushw.watchhub.player.casting.CastSource
import com.alyoushw.watchhub.player.casting.PhoneCastController
import com.alyoushw.watchhub.player.casting.PhoneCastButton
import com.alyoushw.watchhub.player.casting.PhoneCastPanel
import com.alyoushw.watchhub.data.WatchEntry
import com.alyoushw.watchhub.data.XtreamException
import com.alyoushw.watchhub.data.XtreamKind
import com.alyoushw.watchhub.data.isTvDevice
import com.alyoushw.watchhub.ui.WatchHubTheme
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.isActive

/**
 * Full-screen player for the user's Xtream Codes streams: our own controls and gestures
 * (see [PlayerScreen]), resumes where the user stopped, and tries each link in turn.
 *
 * It plays a queue ([PlayerQueue]): the channels of the list it was opened from (left/right
 * switch channel) or a series' episodes ("الحلقة الجاية" near the end, then on by itself).
 */
@OptIn(UnstableApi::class)
class PlayerActivity : ComponentActivity() {
    private lateinit var player: ExoPlayer
    private var previewHttp: androidx.media3.datasource.okhttp.OkHttpDataSource.Factory? = null
    private val container get() = (application as WatchHubApp).container
    private val history get() = container.history
    private val cloud get() = container.cloud
    private val marks by lazy { container.marks }
    private val handler = Handler(Looper.getMainLooper())
    private val session = PlayerSession()
    private var phoneCast: PhoneCastController? = null
    /** Opened by a phone («اعرض على الشاشة»): its remote drives this player. */
    private var forPhone = false
    /** Opened by any phone's cast button (DLNA). */
    private var forDlna = false
    /** Where the phone was, for the first item (taken once). */
    private var castAt: Long? = null
    /** «وين تبي تشغّله؟» is open: nothing plays on the phone until it is answered. */
    private var holdForChoice = false
    private val screenAsk = androidx.compose.runtime.mutableStateOf<String?>(null)

    private var queue: List<QueueItem> = emptyList()
    private var position = 0
    private var urlIndex = 0
    private val reportCtx = androidx.compose.runtime.mutableStateOf<com.alyoushw.watchhub.ui.ReportContext?>(null)
    private var resolveJob: Job? = null
    private var activeSourceUri: String? = null
    @Volatile private var sourceHttpHeaders: Pair<String, Map<String, String>>? = null
    private var stoppedSourcePosition: Long? = null
    private val loadControl = FlexibleLoadControl()
    private val bandwidth by lazy { androidx.media3.exoplayer.upstream.DefaultBandwidthMeter.Builder(this).build() }

    // ---------- slow connection: notice, load ahead ----------

    private var preloadJob: Job? = null
    // Animeify «تلقائي»: concrete servers best→worst, the one in use, and recent stalls.
    private var autoServers: List<Pair<String, String>> = emptyList()
    private var autoServer: String? = null
    private var autoIndex = 0
    private var autoStalls = 0
    /** Where this item was meant to resume; a broken source never plays, so its position stays 0 and a switch would restart the episode. */
    private var resumeFloor = 0L
    private fun resumePoint(): Long = player.currentPosition.takeIf { it > 0 }?.also { resumeFloor = it } ?: resumeFloor
    private var autoStallSince = 0L
    private fun qualityRank(label: String): Int = label.uppercase(java.util.Locale.ROOT).let {
        when { "FHD" in it || "1080" in it -> 4; "HD" in it || "720" in it -> 3; "SD" in it || "480" in it -> 2; else -> 1 }
    }

    /** Extra loading is opt-in; ordinary buffering never opens a prompt or pauses playback. */
    private fun autoDowngrade(state: Int) {
        if (entry?.animeRef?.server != "auto" || autoServers.isEmpty() || autoIndex >= autoServers.lastIndex || !started) return
        if (state != Player.STATE_BUFFERING || !player.playWhenReady || player.currentPosition < 3_000) return
        val now = System.currentTimeMillis()
        if (now - autoStallSince > 25_000) { autoStalls = 0; autoStallSince = now }
        if (++autoStalls < 2) return
        autoStalls = 0
        autoIndex++
        autoServer = autoServers.getOrNull(autoIndex)?.first ?: return
        Toast.makeText(this, "النت ضعيف، نزّلنا الجودة إلى ${autoServers[autoIndex].second}", Toast.LENGTH_SHORT).show()
        val at = resumePoint()
        queue = queue.toMutableList().also { it[position] = it[position].copy(urls = emptyList()) }
        setMedia(at)
    }

    private fun watchStalls(state: Int) {
        autoDowngrade(state)
        val e = entry ?: return
        if (!session.autoPreload || e.isLive || !started || session.preloading != null) return
        if (state == Player.STATE_BUFFERING && player.playWhenReady && player.currentPosition > 3_000) preload(2)
    }

    private fun slowNotice() {
        if (session.slowNet != null) return
        val have = bandwidth.bitrateEstimate.takeIf { it > 0 }
        val need = player.videoFormat?.let { f -> listOf(f.averageBitrate, f.bitrate, f.peakBitrate).firstOrNull { it > 0 } }
        fun mbps(b: Long) = String.format(java.util.Locale.US, "%.1f Mbps", b / 1_000_000f)
        session.slowNet = listOfNotNull(
            have?.let { "سرعة نتك تقريباً ${mbps(it)}" },
            need?.let { "والفيديو يحتاج ${mbps(it.toLong())}" },
        ).joinToString("، ").ifBlank { "الفيديو يوقف يحمّل كل شوي" }
    }

    /** Pauses, loads [minutes] ahead (or to the end), then plays on and keeps that much ready. */
    private fun preload(minutes: Int) {
        session.slowNet = null
        val wanted = minutes * 60_000L
        loadControl.aheadMs = wanted + 15_000
        player.playWhenReady = false
        preloadJob?.cancel()
        preloadJob = lifecycleScope.launch {
            session.preloading = 0L to wanted
            while (true) {
                val ready = player.totalBufferedDuration
                session.preloading = ready to wanted
                val toEnd = player.duration.takeIf { it > 0 }?.let { it - player.currentPosition } ?: Long.MAX_VALUE
                if (ready >= wanted || ready >= toEnd - 1_000) break
                delay(500)
            }
            playNowAfterPreload()
        }
    }

    private fun playNowAfterPreload() {
        preloadJob?.cancel()
        session.preloading = null
        player.playWhenReady = true
    }

    private fun setAutoPreload(on: Boolean) {
        session.autoPreload = on
        // A new explicit opt-in; an old saved autoPreload flag must not enable this feature.
        getSharedPreferences("player", MODE_PRIVATE).edit().putBoolean("stallPreloadOptIn", on).apply()
        session.slowNet = null
        if (!on) {
            val wasPreloading = session.preloading != null
            preloadJob?.cancel()
            session.preloading = null
            loadControl.aheadMs = FlexibleLoadControl.NORMAL_MS
            if (wasPreloading) player.playWhenReady = lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)
        }
    }
    private var retries = 0
    /** Picture-decoder breaks on this channel: another decoder is tried, and past a few the player stops and says so. */
    private var decodeFails = 0
    private var decodeFailAt = 0L
    private var earlyEnds = 0
    private var tracksNoticeFor: String? = null
    private var started = false
    private var loadJob: Job? = null

    private val current: QueueItem? get() = queue.getOrNull(position)
    private val entry: WatchEntry? get() = current?.entry

    private val saver = object : Runnable {
        override fun run() {
            // Time watched, for "ملخص مشاهداتك".
            entry?.let { e -> if (::player.isInitialized && player.isPlaying) container.stats.record(e.kind, e.title, 5_000) }
            saveProgress()
            handler.postDelayed(this, 5_000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        startMediaSession()
        queue = PlayerQueue.items
        position = PlayerQueue.index.coerceIn(0, (queue.size - 1).coerceAtLeast(0))
        if (queue.isEmpty()) {
            finish()
            return
        }

        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }

        // Providers often redirect a stream to another server, sometimes from https to http
        // (OkHttp follows both). Its pool is dropped when the network changes (see Net).
        val streamHttp = com.alyoushw.watchhub.data.Net.streams.newBuilder().addNetworkInterceptor { chain ->
            val request = chain.request()
            val sessionHeaders = sourceHttpHeaders
            chain.proceed(if (sessionHeaders != null) request.newBuilder().apply {
                sessionHeaders.second.forEach { (name, value) ->
                    if (request.url.host == sessionHeaders.first || name.equals("User-Agent", true)) header(name, value)
                }
            }.build() else request)
        }.build()
        tapHttp = streamHttp
        val http = androidx.media3.datasource.okhttp.OkHttpDataSource.Factory(streamHttp)
        session.autoPreload = getSharedPreferences("player", MODE_PRIVATE).getBoolean("stallPreloadOptIn", false)
        val livePreview = LivePreviewLease.take(intent.getStringExtra("live_preview"), entry?.key)
        previewHttp = livePreview?.http
        player = livePreview?.player ?: ExoPlayer.Builder(this, com.alyoushw.watchhub.data.playerRenderers(this))
            .setBandwidthMeter(bandwidth)
            .setMediaSourceFactory(DefaultMediaSourceFactory(DefaultDataSource.Factory(this, http)))
            .setSeekBackIncrementMs(10_000)
            .setSeekForwardIncrementMs(10_000)
            // About a minute ahead normally; more when the user asks (see the "النت بطيء" card).
            .setLoadControl(loadControl)
            .build()
        // Arabic audio and subtitles first when a file has them.
        if (livePreview == null) player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setPreferredAudioLanguages("ar")
            .setPreferredTextLanguages("ar")
            .build()
        player.addListener(object : Player.Listener {
            /** A live channel with several audio tracks or with subtitles says so once when it starts. */
            override fun onTracksChanged(tracks: androidx.media3.common.Tracks) {
                if (entry?.isLive != true) return
                val key = "${entry?.key}|$urlIndex"
                if (tracksNoticeFor == key) return
                val audio = tracks.groups.filter { it.type == androidx.media3.common.C.TRACK_TYPE_AUDIO }.sumOf { g -> (0 until g.length).count { g.isTrackSupported(it) } }
                val text = tracks.groups.filter { it.type == androidx.media3.common.C.TRACK_TYPE_TEXT }.sumOf { g -> (0 until g.length).count { g.isTrackSupported(it) } }
                if (audio == 0) return
                tracksNoticeFor = key
                val parts = listOfNotNull(if (audio > 1) "$audio أصوات" else null, if (text > 0) "$text ترجمات" else null)
                if (parts.isNotEmpty()) Toast.makeText(this@PlayerActivity, "هذي القناة فيها ${parts.joinToString(" و ")} — تختارها من زر الصوت والترجمة", Toast.LENGTH_LONG).show()
            }

            override fun onPlayerError(error: PlaybackException) {
                if (phoneCast?.relaying == true) return
                // The provider has no archive for this channel (or for that far back): back to live.
                if (shiftMin > 0 && liveTap == null) {
                    shiftMin = 0
                    session.rewindMin = 0
                    // Remembered: this channel shows no «رجوع» again (unless the last 30 minutes are saved on the device).
                    entry?.key?.let { k -> getSharedPreferences("player", MODE_PRIVATE).edit().putStringSet("noArchive", noArchive() + k).apply() }
                    if (!liveBufferOn()) session.rewind = null
                    Toast.makeText(this@PlayerActivity, "مزودك ما يحفظ أرشيف لهالقناة، رجعنا للمباشر. تقدر تشغّل «احفظ آخر 30 دقيقة من البث» من الإعدادات", Toast.LENGTH_LONG).show()
                    setMedia(0)
                    return
                }
                if (session.preparingSource || stoppedSourcePosition != null || isFinishing) return
                val urls = current?.urls.orEmpty()
                val at = if (entry?.isLive == true) 0L else resumePoint()
                // Animeify «تلقائي»: a server that does not play is skipped at once, the next one is tried from the same spot.
                val animeAuto = entry?.animeRef?.let { it.server == "auto" || it.server.isBlank() } == true
                if (animeAuto && autoServers.isNotEmpty() && autoIndex < autoServers.lastIndex) {
                    autoIndex++
                    autoServer = autoServers[autoIndex].first
                    retries = 0
                    Toast.makeText(this@PlayerActivity, "هذا السيرفر ما اشتغل، نجرّب ${autoServers[autoIndex].second}", Toast.LENGTH_SHORT).show()
                    queue = queue.toMutableList().also { it[position] = it[position].copy(urls = emptyList()) }
                    setMedia(at)
                    return
                }
                // The device cannot decode this picture (a 4K/HEVC feed on a screen without that decoder): not a dropped
                // connection, so no retries and no «انقطع الاتصال»; say what it is.
                val decoder = error.errorCode in listOf(
                    PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
                    PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED,
                    PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
                    PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
                )
                // The decoder started and then broke (heavy 4K / HDR): next time this channel goes to the device's other
                // decoder (or Android's software one), with the big lists let go first so the picture has the memory.
                if (error.errorCode == PlaybackException.ERROR_CODE_DECODING_FAILED) {
                    val codec = (error.cause as? androidx.media3.exoplayer.mediacodec.MediaCodecDecoderException)?.codecInfo?.name
                    // A break now and then in a long match starts the count again (only breaks close together stop it).
                    if (System.currentTimeMillis() - decodeFailAt > 120_000) decodeFails = 0
                    decodeFailAt = System.currentTimeMillis()
                    decodeFails++
                    if (decodeFails <= 4) {
                        val other = codec != null && com.alyoushw.watchhub.data.BadDecoders.names.add(codec)
                        com.alyoushw.watchhub.data.MemoryTrim.release()
                        Toast.makeText(this@PlayerActivity, if (other) "الصورة تعثّرت، نجرب طريقة فك ثانية…" else "تعثّرت الصورة، نعيد تشغيلها…", Toast.LENGTH_SHORT).show()
                        handler.postDelayed({ if (!isFinishing) setMedia(at) }, 800)
                        return
                    }
                    runCatching { (application as com.alyoushw.watchhub.WatchHubApp).container.cloud.noteProblem("الصورة ما اشتغلت «${entry?.title.orEmpty()}» · ${com.alyoushw.watchhub.data.BadDecoders.names.joinToString()}") }
                    Toast.makeText(this@PlayerActivity, "جربنا كل طرق الفك في جهازك وما ثبتت الصورة لهالقناة — جرّب FHD أو 4K ثاني", Toast.LENGTH_LONG).show()
                    return
                }
                if (decoder && urlIndex < urls.lastIndex) { retries = 0; urlIndex++; setMedia(at); return }
                if (decoder) {
                    retries = 0
                    runCatching { (application as com.alyoushw.watchhub.WatchHubApp).container.cloud.noteProblem("الجهاز ما شغّل «${entry?.title.orEmpty()}» · ${error.errorCodeName}") }
                    Toast.makeText(this@PlayerActivity, "جهازك ما يقدر يشغّل هالجودة (${error.errorCodeName}) — جرّب نفس القناة بجودة أقل", Toast.LENGTH_LONG).show()
                    return
                }
                // A dropped connection (network change, a busy server) often comes back: try the
                // same link again a few times, waiting a little longer each time.
                if (retries < RetryDelays.size) {
                    val wait = RetryDelays[retries]
                    retries++
                    // A decoder that started and then stumbled (a damaged frame in a heavy 4K feed) plays again when restarted.
                    val stumbled = error.errorCode == PlaybackException.ERROR_CODE_DECODING_FAILED
                    if (retries == 1) Toast.makeText(this@PlayerActivity, if (stumbled) "تعثّرت الصورة، نعيد تشغيلها…" else "انقطع الاتصال، نعيد المحاولة…", Toast.LENGTH_SHORT).show()
                    handler.postDelayed({ if (!isFinishing) setMedia(at) }, wait)
                    return
                }
                // Just after Wi-Fi ↔ mobile data an IPTV server may still hold the old connection
                // (one allowed at a time): keep trying for up to two more minutes instead of giving up.
                if (System.currentTimeMillis() - com.alyoushw.watchhub.data.Net.changedAt < 180_000 && retries < RetryDelays.size + 12) {
                    retries++
                    if (retries == RetryDelays.size + 1) {
                        Toast.makeText(this@PlayerActivity, "تغيّرت الشبكة: ننتظر السيرفر يفك الاتصال القديم ويرجع يشتغل…", Toast.LENGTH_LONG).show()
                    }
                    handler.postDelayed({ if (!isFinishing) setMedia(at) }, 10_000)
                    return
                }
                retries = 0
                if (urlIndex < urls.lastIndex) {
                    val at = resumePoint()
                    urlIndex++
                    setMedia(at)
                } else if (urlIndex > 0 && !tsWrapped && entry?.isLive == true) {
                    // Started on the direct .ts link (all audio tracks) and it failed: the first link instead.
                    tsWrapped = true
                    urlIndex = 0
                    setMedia(0)
                } else {
                    // The real reason (HTTP code, codec, timeout) so a device-specific failure can be reported.
                    val http = (error.cause as? androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException)?.responseCode
                    val detail = http?.let { "رد السيرفر $it" } ?: error.errorCodeName
                    runCatching { (application as com.alyoushw.watchhub.WatchHubApp).container.cloud.noteProblem("ما اشتغل «${entry?.title.orEmpty()}» ${entry?.subtitle.orEmpty()} · $detail") }
                    Toast.makeText(this@PlayerActivity, "ما قدرنا نشغّل «${entry?.title.orEmpty()}» ($detail) — من الإعدادات تقدر ترسل المشكلة للمدير", Toast.LENGTH_LONG).show()
                }
            }

            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_READY) retries = 0
                watchStalls(state)
                if (state == Player.STATE_ENDED) {
                    // A server that closes the stream in the middle of a film is a drop, not the end: carry on from the same spot.
                    val dur = player.duration; val pos = player.currentPosition
                    if (entry?.isLive != true && dur > 0 && pos in 1 until (dur - 90_000) && earlyEnds < 4) {
                        earlyEnds++
                        runCatching { (application as com.alyoushw.watchhub.WatchHubApp).container.cloud.noteProblem("السيرفر قطع «${entry?.title.orEmpty()}» في نص الفيلم عند ${pos / 60_000} د من ${dur / 60_000} د (محاولة $earlyEnds)") }
                        saveProgress(important = true)
                        Toast.makeText(this@PlayerActivity, "انقطع السيرفر في نص الفيلم، نكمل من نفس المكان…", Toast.LENGTH_SHORT).show()
                        handler.postDelayed({ if (!isFinishing) setMedia(pos) }, 1500L * earlyEnds)
                        return
                    }
                    saveProgress(important = true)
                    // A series goes on to the next episode; anything else closes.
                    if (session.hasNext && entry?.isEpisode == true) playAt(position + 1) else finish()
                }
            }

            // A pause is a natural "I stopped here": other devices get the exact spot at once.
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPlaying && holdForChoice) { player.pause(); return }
                if (!isPlaying && started && player.playbackState == Player.STATE_READY) saveProgress(important = true)
            }
        })

        val mode = resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_TYPE_MASK
        if (!isTvDevice && mode != android.content.res.Configuration.UI_MODE_TYPE_CAR &&
            !packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_AUTOMOTIVE)) {
            phoneCast = PhoneCastController(this, player, ::castSource) { queue to position }
        }
        forPhone = intent.getBooleanExtra("cast", false)
        forDlna = intent.getBooleanExtra("dlna", false)
        if (forDlna) {
            castAt = com.alyoushw.watchhub.mirror.CastBridge.startAt.also { com.alyoushw.watchhub.mirror.CastBridge.startAt = null }
            com.alyoushw.watchhub.mirror.DlnaRenderer.attach(this, player)
        }
        if (forPhone) {
            castAt = com.alyoushw.watchhub.mirror.CastBridge.startAt.also { com.alyoushw.watchhub.mirror.CastBridge.startAt = null }
            com.alyoushw.watchhub.mirror.CastBridge.attach(this, player, title = { entry?.title.orEmpty() },
                hasNext = { position < queue.lastIndex }, next = ::nextPressed)
        }
        // Showing the phone on a screen (or a Google Cast / DLNA screen chosen): the video can play there in full quality.
        phoneCast?.let { controller ->
            val target = com.alyoushw.watchhub.mirror.ScreenTarget.name()
            if (target != null && controller.screenReady()) when (com.alyoushw.watchhub.mirror.MirrorPrefs.playChoice(this)) {
                "screen" -> castToScreen()
                "phone" -> {}
                else -> { holdForChoice = true; screenAsk.value = target }
            }
        }
        playAt(position, continueLive = livePreview != null)
        loadSeriesQueue()
        // Wi-Fi ↔ mobile data: the old connection is dead; reconnect at once on the new network.
        lifecycleScope.launch {
            var seen = com.alyoushw.watchhub.data.Net.changes.value
            com.alyoushw.watchhub.data.Net.changes.collect { n ->
                if (n == seen) return@collect
                seen = n
                if (!started) return@collect
                delay(1_000)
                if (phoneCast?.direct == true) return@collect // The TV streams on its own.
                phoneCast?.disconnect()
                retries = 0
                setMedia(if (entry?.isLive == true) 0L else resumePoint())
            }
        }
        lifecycleScope.launch { watchMarkers() }

        // Back while going through one channel's sources: return to the list it came from.
        onBackPressedDispatcher.addCallback(this, filterBack)

        setContent {
            // TV: the keyboard opens only after OK on a text box (the subtitle link box).
            com.alyoushw.watchhub.ui.TvKeyboardGate {
            WatchHubTheme(forceDark = true) {
                Box {
                PlayerScreen(
                    player = player,
                    session = session,
                    onBack = { if (beforeFilter != null) clearFilter() else finish() },
                    onPrevious = { if (position > 0) playAt(position - 1) },
                    onNext = { nextPressed() },
                    onSkipIntro = ::skipIntro,
                    onCancelUpNext = { upNextDismissedFor = entry?.key; session.upNext = null },
                    loadSources = ::otherSources,
                    onPickSource = ::playSource,
                    onPlayList = ::playFolderPick,
                    onPreload = ::preload,
                    onAutoPreload = { setAutoPreload(!session.autoPreload) },
                    onManualPreload = ::slowNotice,
                    onSourceQuality = ::selectSourceQuality,
                    onAttachSubtitle = ::attachSubtitle,
                    onAttachSubtitleFile = ::attachSubtitleFile,
                    onDismissSlow = { session.slowNet = null },
                    onPlayNow = ::playNowAfterPreload,
                    onReport = { info ->
                        val e = entry
                        if (e != null) {
                            val sec = player.currentPosition / 1000
                            val base = com.alyoushw.watchhub.ui.reportContextFor(e, "المشغّل")
                            val details = info?.rows?.joinToString("، ") { (k, v) -> "$k $v" }.orEmpty()
                            reportCtx.value = base.copy(place = base.place + " · عند %d:%02d".format(sec / 60, sec % 60) +
                                (if (details.isNotBlank()) " · $details" else "") +
                                (current?.urls?.getOrNull(urlIndex)?.let { u -> " · " + (runCatching { android.net.Uri.parse(u).host }.getOrNull() ?: "") }.orEmpty()))
                        }
                    },
                    onDownload = {
                        val e = entry
                        val url = current?.urls?.getOrNull(urlIndex)
                        val msg = when {
                            e == null -> "ما أقدر أحمّل هذا الفيديو"
                            container.downloads.localUrl(e.key) != null || container.downloads.has(e.key) -> "موجود في التحميلات"
                            e.animeRef != null -> { container.downloads.startAnime(listOf(e)); "بدأ التحميل، تلقاه في التحميلات" }
                            url != null && url.startsWith("http") && "127.0.0.1" !in url && ".m3u8" !in url -> { container.downloads.start(e, url); "بدأ التحميل، تلقاه في التحميلات" }
                            else -> "هذا المصدر ما يدعم التحميل، جرّب مصدر ثاني"
                        }
                        android.widget.Toast.makeText(this@PlayerActivity, msg, android.widget.Toast.LENGTH_SHORT).show()
                    },
                    castButton = phoneCast?.let { controller ->
                        val button: @Composable () -> Unit = { PhoneCastButton(controller) }
                        button
                    },
                    onRestart = {
                        // Same item, same spot, with the other sound decoder.
                        saveProgress(important = true)
                        PlayerQueue.items = queue
                        PlayerQueue.index = position
                        recreate()
                    },
                )
                phoneCast?.let { PhoneCastPanel(it) }
                screenAsk.value?.let { name ->
                    com.alyoushw.watchhub.player.casting.ScreenChoiceDialog(name,
                        onScreen = { remember ->
                            if (remember) com.alyoushw.watchhub.mirror.MirrorPrefs.setPlayChoice(this@PlayerActivity, "screen")
                            screenAsk.value = null
                            castToScreen()
                        },
                        onPhone = { remember ->
                            if (remember) com.alyoushw.watchhub.mirror.MirrorPrefs.setPlayChoice(this@PlayerActivity, "phone")
                            screenAsk.value = null
                            holdForChoice = false
                            player.play()
                        })
                }
                reportCtx.value?.let { c -> com.alyoushw.watchhub.ui.ReportDialog(c) { reportCtx.value = null } }
                com.alyoushw.watchhub.ui.GoalAlertHost()
                }
            }
            }
        }
    }

    /** Once the video is ready here, hand it to the chosen screen (the phone plays nothing meanwhile). */
    private fun castToScreen() {
        val controller = phoneCast ?: return
        holdForChoice = true
        lifecycleScope.launch {
            val until = android.os.SystemClock.elapsedRealtime() + 45_000
            while (android.os.SystemClock.elapsedRealtime() < until &&
                (session.preparingSource || player.currentMediaItem?.localConfiguration == null)) delay(300)
            holdForChoice = false
            controller.toScreen()
        }
    }

    private fun castSource(): CastSource {
        check(!session.preparingSource) { "انتظر اكتمال تجهيز الفيديو ثم اختر جهاز البث." }
        val config = player.currentMediaItem?.localConfiguration ?: error("شغّل الفيديو أولاً ثم اختر جهاز البث.")
        check(config.drmConfiguration == null) { "هذا الفيديو المحمي لا يدعم البث باستخدام هذا المستقبِل." }
        val uri = config.uri
        check(uri.scheme in listOf("http", "https", "file")) { "صيغة هذا المصدر لا تدعم البث إلى جهاز آخر." }
        val path = uri.path.orEmpty().lowercase(java.util.Locale.ROOT)
        val mime = when {
            player.currentManifest is androidx.media3.exoplayer.hls.HlsManifest || path.endsWith(".m3u8") -> "application/vnd.apple.mpegurl"
            current?.mimeType != null -> current!!.mimeType!!
            path.endsWith(".mkv") -> "video/x-matroska"
            path.endsWith(".webm") -> "video/webm"
            path.endsWith(".ts") -> "video/mp2t"
            else -> player.videoFormat?.containerMimeType ?: "video/mp4"
        }
        return CastSource(uri.toString(), mime, entry?.title ?: "Watch Hub", entry?.isLive == true,
            player.currentPosition.coerceAtLeast(0), player.duration.takeIf { it > 0 && it != C.TIME_UNSET } ?: 0L,
            current?.httpHeaders.orEmpty())
    }

    // ---------- moving through the queue ----------

    /** Starts queue item [i]: saves where the current one stopped, then resumes the new one. */
    private fun playAt(i: Int, continueLive: Boolean = false) {
        com.alyoushw.watchhub.data.BadDecoders.names.clear()
        decodeFails = 0
        earlyEnds = 0
        if (i !in queue.indices) return
        resolveJob?.cancel()
        activeSourceUri?.let(container.playbackEngines::release)
        activeSourceUri = null
        retries = 0
        // A new item starts with normal loading ahead and no slow-connection notice.
        preloadJob?.cancel()
        session.preloading = null
        session.slowNet = null
        loadControl.aheadMs = FlexibleLoadControl.NORMAL_MS
        // Saved on the device: play the file (no internet needed), the link stays as a fallback.
        container.downloads.localUrl(queue[i].entry.key)?.let { local ->
            if (queue[i].urls.firstOrNull() != local) queue = queue.toMutableList().also { it[i] = it[i].copy(urls = listOf(local) + it[i].urls) }
        }
        if (started) saveProgress(important = true)
        if (queue[i].entry.animeRef != null || entry?.animeRef != null || queue[i].entry.sourceRef != null || entry?.sourceRef != null) {
            started = false
            player.stop()
            player.clearMediaItems()
        }
        position = i
        urlIndex = 0
        resumeFloor = 0L
        started = false
        session.upNext = null
        session.skipIntroLabel = null
        upNextDismissedFor = null
        introPending = null
        val item = queue[i]
        val e = item.entry
        session.sourceQualities = emptyList()
        session.sourceQuality = null
        session.sourceMessage = null
        session.title = e.title
        session.subtitle = e.subtitle
        session.live = e.isLive
        // An entry saved before an account's id changed still finds its account (else the account name was missing).
        val accId = e.accountId?.let { id -> if (container.settings.xtreamAccount(id) != null) id else container.settings.accountIdChanges[id] ?: id }
        session.source = container.settings.xtreamAccount(accId)?.label?.takeIf { it.isNotBlank() }
        session.sourceIndex = container.settings.xtreamAccounts.value.filter { it.isComplete }.indexOfFirst { it.id == accId }.coerceAtLeast(0)
        session.moreAudio = if (e.isLive) ::showAllLiveAudio else null
        shiftMin = 0
        session.rewindMin = 0
        session.rewind = if (e.isLive && e.accountId != null && container.settings.xtreamAccount(e.accountId) != null &&
            (liveBufferOn() || e.key !in noArchive())) ::rewindLive else null
        session.secondChoices = if (!e.isLive) emptyList() else queue.filter { it.entry.isLive && it.entry.key != e.key && it.urls.isNotEmpty() }.take(400)
            .map { q -> q.entry.title to (q.urls.firstOrNull { u -> u.substringBefore('?').endsWith(".ts") } ?: q.urls.first()) }
        session.number = item.number
        session.hasPrevious = i > 0
        session.hasNext = i < queue.lastIndex
        if (e.isLive && item.recordHistory) preloadIndexes()
        loadJob?.cancel()
        // Once «اعرض أصوات القناة كلها» was used on this device, every channel opens on its direct .ts link (all its
        // audio tracks show at once); if that link fails here, the lighter .m3u8 is tried after it.
        tsWrapped = false
        if (e.isLive && !continueLive) item.urls.indexOfFirst { it.substringBefore('?').endsWith(".ts") }
            .takeIf { it > 0 && (allLiveTs() || e.key in liveTsKeys() || liveBufferOn()) }?.let { urlIndex = it }
        if (continueLive && e.isLive) {
            val uri = player.currentMediaItem?.localConfiguration?.uri?.toString()
            urlIndex = item.urls.indexOf(uri).coerceAtLeast(0)
            if (item.recordHistory) history.save(e, important = true)
            started = true
            return
        }
        loadJob = lifecycleScope.launch {
            // Another device may have moved on a moment ago: take the newest spot from the account
            // first (at most ~2 s; offline or signed out, this device's own copy is used).
            if (item.recordHistory) cloud.refreshEntry(e.key)
            val saved = if (item.recordHistory) history.get(e.key) else null
            val ownAt = saved?.takeIf { !it.isLive && !it.finished && it.positionMs > 10_000 }?.positionMs ?: 0L
            // Also pick up where the same film/episode was left from a different source or account.
            val crossAt = if (item.recordHistory) history.crossResumePosition(e) else 0L
            val passedAt = e.takeIf { !it.isLive && !it.finished && it.positionMs > 10_000 }?.positionMs ?: 0L
            val fromPhone = castAt?.takeIf { !e.isLive }.also { castAt = null }
            val resumeAt = fromPhone ?: maxOf(ownAt, crossAt, if (ownAt == 0L) passedAt else 0L)
            resumeFloor = resumeAt
            if (item.recordHistory) history.save(e, important = true)
            setMedia(resumeAt)
            started = true
            if (resumeAt > 0) Toast.makeText(this@PlayerActivity, "نكمل من ${formatTime(resumeAt)}", Toast.LENGTH_SHORT).show()
        }
    }

    private var tsWrapped = false
    // Used on any channel before (older versions kept it per channel) counts too.
    private fun allLiveTs(): Boolean = getSharedPreferences("player", MODE_PRIVATE).getBoolean("liveTsAll", false) || liveTsKeys().isNotEmpty()
    private fun liveTsKeys(): Set<String> = getSharedPreferences("player", MODE_PRIVATE).getStringSet("liveTs", emptySet()).orEmpty()

    /** «اعرض أصوات القناة كلها»: the same channel from its .ts link, where every audio track it carries shows; remembered for this channel. */
    private fun showAllLiveAudio() {
        val urls = current?.urls.orEmpty()
        val ts = urls.indexOfFirst { it.substringBefore('?').endsWith(".ts") }
        if (ts < 0 || ts == urlIndex) {
            Toast.makeText(this, "هذي القناة تشتغل بالرابط المباشر، والأصوات اللي فوق هي كل اللي فيها", Toast.LENGTH_LONG).show()
            return
        }
        entry?.key?.let { k -> getSharedPreferences("player", MODE_PRIVATE).edit().putStringSet("liveTs", liveTsKeys() + k).putBoolean("liveTsAll", true).apply() }
        urlIndex = ts
        retries = 0
        Toast.makeText(this, "نعيد تشغيل القناة بالرابط المباشر عشان تظهر كل الأصوات…", Toast.LENGTH_SHORT).show()
        setMedia(0)
    }

    /** Minutes behind live that the channel plays now (from the provider's archive). */
    private var shiftMin = 0
    private var shiftJob: kotlinx.coroutines.Job? = null

    /** Plays the live channel [minutes] ago from the provider's archive (catch-up); 0 = back to live. */
    private fun rewindLive(minutes: Int) {
        val e = entry ?: return
        shiftJob?.cancel()
        if (minutes <= 0) {
            if (shiftMin == 0) return
            shiftMin = 0
            session.rewindMin = 0
            retries = 0
            setMedia(0)
            return
        }
        // The last minutes saved on this device: any channel, no archive needed.
        liveTap?.takeIf { it.alive }?.let { tap ->
            val saved = tap.minutesSaved()
            if (saved < 1) { Toast.makeText(this, "لسا ما انحفظ شي، بعد دقيقة تقدر ترجع", Toast.LENGTH_SHORT).show(); return }
            val m = minOf(minutes, saved)
            shiftMin = m
            session.rewindMin = m
            retries = 0
            playFromTap(tap, System.currentTimeMillis() - m * 60_000L)
            Toast.makeText(this, if (m < minutes) "انحفظ $saved دقيقة بس من وقت ما فتحت القناة، رجعناك لأولها" else "رجعنا $m دقيقة للخلف", Toast.LENGTH_SHORT).show()
            return
        }
        val account = container.settings.xtreamAccount(e.accountId) ?: return
        shiftJob = lifecycleScope.launch {
            val zone = container.xtream.serverZone(account)
            val url = container.xtream.timeshiftUrl(e, minutes, zone) ?: return@launch
            if (entry?.key != e.key) return@launch
            shiftMin = minutes
            session.rewindMin = minutes
            retries = 0
            player.setMediaItem(MediaItem.Builder().setUri(url).setMediaMetadata(MediaMetadata.Builder().setTitle(e.title).build()).build())
            player.prepare()
            player.playWhenReady = true
            Toast.makeText(this@PlayerActivity, "رجعنا $minutes دقيقة للخلف", Toast.LENGTH_SHORT).show()
        }
    }

    private fun setMedia(startAt: Long) {
        // Any reload of a channel plays it live again.
        if (entry?.isLive == true && shiftMin > 0) { shiftJob?.cancel(); shiftMin = 0; session.rewindMin = 0 }
        // TukTuk plays a link already found in the page; another episode of it (next / previous) is found here.
        val tuk = entry?.sourceRef?.takeIf { it.providerId == "tuktuk" }
        if (tuk != null && queue.getOrNull(position)?.urls.isNullOrEmpty()) {
            resolveJob?.cancel()
            session.preparingSource = true
            session.sourceProgress = null
            val key = entry?.key
            resolveJob = lifecycleScope.launch {
                try {
                    // Directly when the site allows it, else a tiny hidden browser here opens the episode's page.
                    val f = com.alyoushw.watchhub.data.TukTukHttp.find(this@PlayerActivity, tuk.query,
                        browser = { url -> TukTukWebReader.read(this@PlayerActivity, url) })
                    if (entry?.key != key) return@launch
                    if (f == null) {
                        session.sourceMessage = "ما لقينا هالحلقة في توك توك."
                        Toast.makeText(this@PlayerActivity, session.sourceMessage, Toast.LENGTH_LONG).show()
                        return@launch
                    }
                    val mime = when (f.variant.transport) {
                        com.alyoushw.watchhub.data.SourceTransport.HLS -> androidx.media3.common.MimeTypes.APPLICATION_M3U8
                        com.alyoushw.watchhub.data.SourceTransport.MKV -> androidx.media3.common.MimeTypes.VIDEO_MATROSKA
                        else -> androidx.media3.common.MimeTypes.VIDEO_MP4
                    }
                    queue = queue.toMutableList().also { it[position] = it[position].copy(urls = listOf(f.variant.url), mimeType = mime, httpHeaders = f.variant.httpHeaders) }
                    urlIndex = 0
                    setResolvedMedia(startAt)
                } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                catch (e: Exception) {
                    session.sourceMessage = "تعذّر تشغيل الحلقة من توك توك"
                    Toast.makeText(this@PlayerActivity, session.sourceMessage, Toast.LENGTH_LONG).show()
                } finally { if (isActive) session.preparingSource = false }
            }
            return
        }
        // FaselHD: a tiny hidden browser here finds the film / episode on the site and takes its player's video link.
        val fasel = entry?.sourceRef?.takeIf { it.providerId == "fasel" }
        if (fasel != null && queue.getOrNull(position)?.urls.isNullOrEmpty()) {
            resolveJob?.cancel()
            session.preparingSource = true
            session.sourceProgress = null
            val key = entry?.key
            resolveJob = lifecycleScope.launch {
                try {
                    val f = FaselResolver.find(this@PlayerActivity, fasel.query) { s -> if (entry?.key == key) session.sourceStatus = s }
                    if (entry?.key != key) return@launch
                    if (f == null) {
                        session.sourceMessage = session.sourceStatus ?: "ما لقيناها في فاصل."
                        Toast.makeText(this@PlayerActivity, session.sourceMessage, Toast.LENGTH_LONG).show()
                        return@launch
                    }
                    val mime = if (f.transport == com.alyoushw.watchhub.data.SourceTransport.HLS) androidx.media3.common.MimeTypes.APPLICATION_M3U8
                        else androidx.media3.common.MimeTypes.VIDEO_MP4
                    queue = queue.toMutableList().also { it[position] = it[position].copy(urls = listOf(f.url), mimeType = mime, httpHeaders = f.headers) }
                    urlIndex = 0
                    setResolvedMedia(startAt)
                } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                catch (e: Exception) {
                    session.sourceMessage = "تعذّر التشغيل من فاصل"
                    Toast.makeText(this@PlayerActivity, session.sourceMessage, Toast.LENGTH_LONG).show()
                } finally { if (isActive) { session.preparingSource = false; session.sourceStatus = null } }
            }
            return
        }
        val sourceRef = entry?.sourceRef?.takeIf { it.providerId != "tuktuk" && it.providerId != "fasel" }
        if (sourceRef != null) {
            resolveJob?.cancel()
            session.preparingSource = true
            session.sourceProgress = null
            val key = entry?.key
            resolveJob = lifecycleScope.launch {
                try {
                    val repository = when (sourceRef.providerId) {
                        "moviz-time" -> container.movizTimeSources
                        "topcinema" -> container.topCinemaSources
                        "egybest" -> container.egyBestSources
                        "lodynet" -> container.lodyNetSources
                        else -> container.watchSources
                    }
                    val resolved = repository.resolve(sourceRef, container.playbackEngines) { progress ->
                        runOnUiThread { if (entry?.key == key) session.sourceProgress = progress }
                    }
                    activeSourceUri?.takeIf { it != resolved.uri }?.let(container.playbackEngines::release)
                    activeSourceUri = resolved.uri
                    val subtitles = coroutineScope {
                        resolved.source.subtitles.take(8).map { subtitle -> async {
                            try { com.alyoushw.watchhub.data.SubtitleFiles.fetch(this@PlayerActivity, subtitle.url, subtitle.language, subtitle.label).copy(id = subtitle.id) }
                            catch (e: kotlinx.coroutines.CancellationException) { throw e }
                            catch (_: Exception) { null }
                        } }.awaitAll().filterNotNull()
                    }
                    if (entry?.key != key || entry?.sourceRef != sourceRef) {
                        container.playbackEngines.release(resolved.uri)
                        return@launch
                    }
                    val mime = when (resolved.variant.transport) {
                        com.alyoushw.watchhub.data.SourceTransport.HLS -> androidx.media3.common.MimeTypes.APPLICATION_M3U8
                        com.alyoushw.watchhub.data.SourceTransport.MP4 -> androidx.media3.common.MimeTypes.VIDEO_MP4
                        com.alyoushw.watchhub.data.SourceTransport.MKV -> androidx.media3.common.MimeTypes.VIDEO_MATROSKA
                        else -> null
                    }
                    queue = queue.toMutableList().also { it[position] = it[position].copy(urls = listOf(resolved.uri), subtitles = subtitles,
                        mimeType = mime, httpHeaders = resolved.variant.httpHeaders) }
                    session.sourceQualities = resolved.source.variants.map { it.id to it.label }
                    session.sourceQuality = resolved.variant.id
                    // A resolution entry of an adaptive stream (id ends «-h720») plays that resolution; every other entry is unconstrained («تلقائي»).
                    val cap = Regex("-h(\\d{3,4})$").find(resolved.variant.id)?.groupValues?.get(1)?.toIntOrNull()
                    player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().apply {
                        if (cap != null) setMaxVideoSize(Int.MAX_VALUE, cap).setMinVideoSize(0, cap) else clearVideoSizeConstraints()
                    }.build()
                    urlIndex = 0
                    setResolvedMedia(startAt)
                } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                catch (e: Exception) {
                    session.sourceMessage = e.message ?: "تعذّر تشغيل المصدر؛ اختر مصدراً آخر"
                    Toast.makeText(this@PlayerActivity, session.sourceMessage, Toast.LENGTH_LONG).show()
                } finally { if (isActive) session.preparingSource = false }
            }
            return
        }
        if (entry?.fourURef != null) {
            Toast.makeText(this, "مصدر 4U أُزيل من التطبيق", Toast.LENGTH_LONG).show()
            return
        }
        val ref = entry?.animeRef
        if (ref != null) {
            resolveJob?.cancel()
            val local = entry?.key?.let(container.downloads::localUrl)
            if (local != null) {
                queue = queue.toMutableList().also { it[position] = it[position].copy(urls = listOf(local)) }
                urlIndex = 0
                setResolvedMedia(startAt)
                return
            }
            val key = entry?.key
            resolveJob = lifecycleScope.launch {
                val servers = runCatching { container.animeify.servers(ref.copy(server = "")) }.getOrNull().orEmpty()
                if (entry?.key != key) return@launch
                if (servers.size > 1) {
                    // «تلقائي» first, then every quality.
                    session.sourceQualities = listOf("auto" to "تلقائي (حسب النت)") + servers.map { it.key to it.label }
                    session.sourceQuality = ref.server.ifBlank { "auto" }
                }
                // In auto, pick the server by the measured speed (or the one already chosen after a downgrade).
                val effective = if (ref.server == "auto" || ref.server.isBlank()) {
                    if (autoServers.isEmpty() || autoServer == null) {
                        // OK never in auto (it stalls); only when it is the episode's only server.
                        autoServers = (servers.filter { it.key != "OKLink" }.ifEmpty { servers })
                            .sortedByDescending { qualityRank(it.label) }.map { it.key to it.label }
                        val mbps = bandwidth.bitrateEstimate / 1_000_000.0
                        val hd = autoServers.indexOfFirst { qualityRank(it.second) == 3 }
                        val sd = autoServers.indexOfFirst { qualityRank(it.second) == 2 }
                        // HD by default; FHD only on a clearly fast line, SD only on a clearly slow one.
                        autoIndex = when {
                            autoServers.isEmpty() -> 0
                            mbps >= 8.0 -> 0
                            mbps in 0.01..1.5 && sd >= 0 -> sd
                            hd >= 0 -> hd
                            else -> 0
                        }
                        autoServer = autoServers.getOrNull(autoIndex)?.first
                    }
                    autoServer ?: ref.server
                } else ref.server
                try {
                    val url = container.animeify.resolve(ref.copy(server = effective))
                    if (entry?.key != key) return@launch
                    queue = queue.toMutableList().also { it[position] = it[position].copy(urls = listOf(url)) }
                    urlIndex = 0
                    setResolvedMedia(startAt)
                } catch (e: com.alyoushw.watchhub.data.AnimeifyException) {
                    Toast.makeText(this@PlayerActivity, e.message, Toast.LENGTH_LONG).show()
                }
            }
            return
        }
        setResolvedMedia(startAt)
    }

    private fun selectSourceQuality(id: String) {
        entry?.animeRef?.let { anime ->
            if (id == anime.server || session.sourceQualities.none { it.first == id }) return
            val at = resumePoint()
            player.pause()
            // Picking «تلقائي» or a fixed quality both start fresh; auto re-measures the speed.
            autoServers = emptyList(); autoServer = null; autoIndex = 0; autoStalls = 0
            queue = queue.mapIndexed { i, q ->
                val r = q.entry.animeRef
                if (i >= position && r != null) q.copy(urls = emptyList(), entry = q.entry.copy(animeRef = r.copy(server = id))) else q
            }
            session.sourceQuality = id
            setMedia(at)
            return
        }
        val ref = entry?.sourceRef ?: return
        if (id == ref.variantId || session.sourceQualities.none { it.first == id }) return
        val at = resumePoint()
        player.pause()
        queue = queue.toMutableList().also { it[position] = it[position].copy(entry = it[position].entry.copy(sourceRef = ref.copy(variantId = id))) }
        setMedia(at)
    }

    private fun attachSubtitle(url: String, language: String) {
        lifecycleScope.launch {
            try {
                val key = entry?.key
                val subtitle = com.alyoushw.watchhub.data.SubtitleFiles.fetch(this@PlayerActivity, url, language, "ترجمة مضافة")
                if (entry?.key != key) return@launch
                applySubtitle(subtitle)
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) { Toast.makeText(this@PlayerActivity, e.message ?: "تعذّر تحميل الترجمة", Toast.LENGTH_LONG).show() }
        }
    }

    private fun attachSubtitleFile(uri: android.net.Uri, language: String) {
        lifecycleScope.launch {
            try {
                val key = entry?.key
                val subtitle = com.alyoushw.watchhub.data.SubtitleFiles.fromUri(this@PlayerActivity, uri, language)
                if (entry?.key == key) applySubtitle(subtitle)
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) { Toast.makeText(this@PlayerActivity, e.message ?: "تعذّر قراءة الترجمة", Toast.LENGTH_LONG).show() }
        }
    }

    private fun applySubtitle(subtitle: com.alyoushw.watchhub.data.SourceSubtitle) {
        val at = player.currentPosition
        queue = queue.toMutableList().also { it[position] = it[position].copy(subtitles = it[position].subtitles + subtitle) }
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false).setPreferredTextLanguage(subtitle.language).build()
        setResolvedMedia(at)
        Toast.makeText(this, "أُضيف ملف الترجمة", Toast.LENGTH_SHORT).show()
    }

    private fun setResolvedMedia(startAt: Long) {
        val urls = current?.urls ?: return
        if (urls.isEmpty()) return
        val uri = urls[urlIndex.coerceIn(0, urls.lastIndex)]
        sourceHttpHeaders = current?.httpHeaders?.takeIf { it.isNotEmpty() }?.let { headers ->
            android.net.Uri.parse(uri).host?.let { host -> host to headers }
        }
        previewHttp?.setDefaultRequestProperties(current?.httpHeaders.orEmpty())
        // «احفظ آخر 30 دقيقة من البث»: a channel's direct .ts link is read and saved here, and played from what is saved.
        val old = liveTap
        if (entry?.isLive == true && liveBufferOn() && uri.startsWith("http") && "127.0.0.1" !in uri && uri.substringBefore('?').endsWith(".ts")) {
            val tap = old?.takeIf { it.alive && it.url == uri } ?: run {
                val dir = java.io.File(cacheDir, "livebuf")
                val free = runCatching { cacheDir.usableSpace }.getOrDefault(0L)
                if (free < 700L shl 20) null else LiveTap(dir, uri, tapHttp ?: com.alyoushw.watchhub.data.Net.streams, minOf(3L shl 30, free - (400L shl 20))).also { it.start() }
            }
            if (tap != null) {
                liveTap = tap
                playFromTap(tap, -1)
                if (old != null && old !== tap) old.stop()
                return
            }
            if (!lowSpaceSaid) { lowSpaceSaid = true; Toast.makeText(this, "المساحة ما تكفي لحفظ آخر 30 دقيقة، نشغّل القناة بدونه", Toast.LENGTH_LONG).show() }
        }
        val item = MediaItem.Builder()
            .setUri(urls[urlIndex.coerceIn(0, urls.lastIndex)])
            .setMimeType(current?.mimeType)
            .setMediaMetadata(MediaMetadata.Builder().setTitle(entry?.title).build())
            .setSubtitleConfigurations(current?.subtitles.orEmpty().mapIndexed { index, subtitle ->
                MediaItem.SubtitleConfiguration.Builder(android.net.Uri.parse(subtitle.url))
                    .setId(subtitle.id).setLabel(subtitle.label).setLanguage(subtitle.language)
                    .setSelectionFlags(if (subtitle.language == "ar" || index == 0 && current?.subtitles.orEmpty().none { it.language == "ar" }) C.SELECTION_FLAG_DEFAULT else 0)
                    .setMimeType(if (subtitle.format == "srt") androidx.media3.common.MimeTypes.APPLICATION_SUBRIP else androidx.media3.common.MimeTypes.TEXT_VTT)
                    .build()
            })
            .build()
        if (startAt > 0) player.setMediaItem(item, startAt) else player.setMediaItem(item)
        player.prepare()
        player.playWhenReady = lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)
        if (old != null) { old.stop(); liveTap = null }
    }

    private var liveTap: LiveTap? = null
    private var tapHttp: okhttp3.OkHttpClient? = null
    private var tapResume = false
    private var lowSpaceSaid = false
    private fun liveBufferOn() = getSharedPreferences("player", MODE_PRIVATE).getBoolean("liveBuffer", false)
    private fun noArchive(): Set<String> = getSharedPreferences("player", MODE_PRIVATE).getStringSet("noArchive", emptySet()).orEmpty()

    /** Plays the saved stream from [fromMs] (-1: its newest end, i.e. live). */
    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    private fun playFromTap(tap: LiveTap, fromMs: Long) {
        val item = MediaItem.Builder().setUri("whbuf://live/$fromMs.ts")
            .setMediaMetadata(MediaMetadata.Builder().setTitle(entry?.title).build()).build()
        val source = androidx.media3.exoplayer.source.ProgressiveMediaSource.Factory(
            { tap.Reader(fromMs) }, androidx.media3.extractor.DefaultExtractorsFactory(),
        ).createMediaSource(item)
        player.setMediaSource(source)
        player.prepare()
        player.playWhenReady = lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)
    }

    /**
     * Opened from "تابع المشاهدة" (one episode only): fetch the series so "الحلقة الجاية" works.
     */
    /**
     * An episode from a site (TukTuk, EgyBest…): the season's other episodes join the queue, each found on the same
     * site when it is its turn, so «الحلقة الجاية» and «السابقة» work.
     */
    private fun loadSourceQueue(e: WatchEntry) {
        val ref = e.sourceRef ?: return
        val q = ref.query
        if (q.type != com.alyoushw.watchhub.data.MediaType.TV || q.season == null || q.episode == null || queue.size > 1) return
        lifecycleScope.launch {
            val numbers = try { container.api.seasonEpisodes(q.tmdbId, q.season).map { it.episodeNumber }.filter { it > 0 }.distinct().sorted() }
                catch (c: kotlinx.coroutines.CancellationException) { throw c } catch (_: Exception) { emptyList() }
            if (numbers.size < 2 || entry?.key != e.key) return@launch
            val current = queue.getOrNull(position) ?: return@launch
            val items = numbers.map { n ->
                if (n == q.episode) current else {
                    val nq = q.copy(episode = n)
                    QueueItem(emptyList(), e.copy(
                        key = "source:${nq.type.path}:${nq.tmdbId}:${nq.season ?: 0}:$n", itemId = "$n",
                        subtitle = "الموسم ${nq.season} · الحلقة $n", sourceRef = ref.copy(query = nq),
                        positionMs = 0, durationMs = 0,
                    ))
                }
            }
            val at = numbers.indexOf(q.episode)
            if (at >= 0 && entry?.key == e.key) {
                queue = items
                position = at
                session.hasPrevious = at > 0
                session.hasNext = at < items.lastIndex
            }
        }
    }

    private fun loadSeriesQueue() {
        val e = entry ?: return
        if (e.sourceRef != null) { loadSourceQueue(e); return }
        e.animeRef?.let { ref ->
            if (queue.size > 1) return
            lifecycleScope.launch {
                try {
                    val episodes = container.animeify.episodes(ref.animeId)
                    val items = episodes.map { ep ->
                        val next = ref.copy(episode = ep.number)
                        QueueItem(emptyList(), e.copy(
                            key = "animeify:${ref.animeId}:${ep.number}", itemId = ep.number,
                            subtitle = if (ref.type == "MOVIE") "فيلم" else "الموسم ${ref.season} · الحلقة ${ep.number}", animeRef = next,
                            positionMs = 0, durationMs = 0,
                        ))
                    }
                    val at = items.indexOfFirst { it.entry.key == e.key }
                    if (at >= 0 && entry?.key == e.key) {
                        queue = items
                        position = at
                        session.hasPrevious = at > 0
                        session.hasNext = at < items.lastIndex
                    }
                } catch (_: com.alyoushw.watchhub.data.AnimeifyException) { }
            }
            return
        }
        if (e.kind != WatchEntry.EPISODE || queue.size > 1) return
        val seriesId = e.seriesId ?: return
        val account = container.settings.xtreamAccount(e.accountId) ?: return
        lifecycleScope.launch {
            val series = try {
                container.xtream.series(seriesId, account)
            } catch (x: XtreamException) {
                return@launch
            }
            val items = series.episodes.map { ep ->
                QueueItem(container.xtream.playUrls(ep, account), WatchEntry.episode(account, seriesId, series.name.ifBlank { e.title }, series.cover, ep))
            }
            val at = items.indexOfFirst { it.entry.key == e.key }
            if (at < 0 || entry?.key != e.key) return@launch
            queue = items
            position = at
            session.hasPrevious = at > 0
            session.hasNext = at < items.lastIndex
        }
    }

    private fun nextPressed() {
        val e = entry
        // Pressed in the last minutes: that is where this series' end credits start.
        if (e?.isEpisode == true && e.seriesId != null && player.duration > 0) {
            val remaining = player.duration - player.currentPosition
            // Only a press before the card showed teaches (one on the card would shrink the window every time).
            if (remaining < 240_000 && session.upNext == null) { marks.setCredits(seriesKey(e), remaining); showKey(e)?.let { marks.setCredits(it, remaining) } }
        }
        if (position < queue.lastIndex) playAt(position + 1)
    }

    // ---------- "الحلقة الجاية" and "تخطي المقدمة" ----------

    private var upNextDismissedFor: String? = null

    /** Intro skip waiting to be learned: (series, pressed at, landed at, when). */
    private var introPending: IntroLearn? = null

    private data class IntroLearn(val series: String, val start: Long, var end: Long, val at: Long, val show: String? = null)

    private fun seriesKey(e: WatchEntry) = "${e.accountId}:${e.seriesId}"
    /** The same show from any source (IPTV, Animeify…): what was learned on one is used on the others when they have nothing of their own. */
    private fun showKey(e: WatchEntry) = e.tmdbId?.let { "tmdb:$it" }
    private fun introsOf(e: WatchEntry) = marks.intros(seriesKey(e)).ifEmpty { showKey(e)?.let(marks::intros).orEmpty() }
    private fun creditsOf(e: WatchEntry) = marks.credits(seriesKey(e)) ?: showKey(e)?.let(marks::credits)

    /** Twice a second: shows / hides the intro and next-episode buttons, counts down. */
    private suspend fun watchMarkers() {
        var countdownTicks = 0
        var lastPos = -1L
        while (true) {
            delay(500)
            val e = entry
            if (!started || e == null || !e.isEpisode || e.seriesId == null) {
                session.skipIntroLabel = null
                session.upNext = null
                lastPos = -1L
                continue
            }
            val pos = player.currentPosition
            val dur = player.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: continue
            val key = seriesKey(e)
            // A jump of more than a few seconds in half a second is a seek by the user.
            val seeked = lastPos >= 0 && kotlin.math.abs(pos - lastPos) > 3_000
            val prev = lastPos
            lastPos = pos

            // Intro: the places this show's intro was learned (it can have several), else the first four minutes.
            val intros = introsOf(e)
            // Skipped by hand in the opening minutes where no learned intro is: this show's intro moves, so the button
            // stays offered (and the new place is added beside the others) until a skip lands on a known place again.
            if (seeked && introPending == null && intros.isNotEmpty() && session.skipIntroLabel == null && prev in 0..420_000 &&
                pos - prev in 20_000..180_000 && intros.none { prev in (it.start - 3_000)..it.end }) {
                marks.setIntroVaries(key, true)
                marks.learnIntro(key, prev, pos)
            }
            val varies = intros.isNotEmpty() && marks.introVaries(key)
            session.skipIntroLabel = when {
                introPending != null -> null
                intros.any { it.offersAt(pos) } -> "تخطي المقدمة"
                varies && pos in 5_000..360_000 && intros.none { pos in it.start..it.end } && dur > 600_000 -> "تخطي المقدمة"
                intros.isEmpty() && pos in 5_000..240_000 && dur > 600_000 -> "تخطي المقدمة +٨٥ث"
                else -> null
            }
            // Learning: after a skip, a seek within 30 s corrects where the intro ends; then it is kept.
            introPending?.let { p ->
                if (seeked && pos > p.start && pos - p.start < 600_000) p.end = pos
                if (System.currentTimeMillis() - p.at > 30_000) {
                    marks.learnIntro(p.series, p.start, p.end)
                    p.show?.let { marks.learnIntro(it, p.start, p.end) }
                    introPending = null
                }
            }

            // End credits: learned, else the last ~3.5 % (between 30 s and 2 min).
            // A learned place gets 20 s to spare (credits are not the same length every episode).
            val credits = creditsOf(e)?.plus(20_000) ?: (dur * 0.07).toLong().coerceIn(40_000, 150_000)
            val remaining = dur - pos
            val next = queue.getOrNull(position + 1)
            if (next != null && dur > 300_000 && remaining in 1..credits && upNextDismissedFor != e.key) {
                if (session.upNext == null) countdownTicks = 0
                session.upNext = next.entry.subtitle ?: next.entry.title
                // Counts only while playing: a pause holds the countdown.
                if (player.isPlaying) countdownTicks++
                val left = 10 - countdownTicks / 2
                session.upNextSeconds = left.coerceAtLeast(0)
                if (left <= 0) playAt(position + 1)
            } else {
                session.upNext = null
            }
        }
    }

    private fun skipIntro() {
        val e = entry ?: return
        val key = seriesKey(e)
        val intros = introsOf(e)
        val from = player.currentPosition
        val hit = intros.firstOrNull { from in (it.start - 3_000)..it.end }
        // On a known place again: the intro is where it usually is. Elsewhere (it moved): skip its usual length from here.
        if (hit != null) marks.setIntroVaries(key, false)
        val usual = intros.firstOrNull()
        val to = hit?.end ?: (from + (usual?.let { it.end - it.start }?.coerceIn(20_000, 180_000) ?: 85_000))
        player.seekTo(to)
        session.skipIntroLabel = null
        // Watched for 30 s: a seek right after corrects where this series' intro ends.
        // Where it was pressed is where the intro starts (after any opening scene), so the button waits for it next time.
        introPending = IntroLearn(key, hit?.start ?: from, to, System.currentTimeMillis(), showKey(e))
    }

    // ---------- the same channel in other accounts ----------

    /**
     * The channel playing now, from every account: same name and the same quality tags
     * ("MBC 1 4K" finds the 4K ones, "RAW" the RAW ones).
     */
    private suspend fun otherSources(): List<ChannelSource> {
        // While filtered, the sources are the list itself: offer the same ones again.
        val base = beforeFilter?.let { (q, p) -> q[p] } ?: current ?: return emptyList()
        val name = base.channel?.name ?: base.entry.title
        val key = matchKey(name)
        val accounts = container.settings.xtreamAccounts.value.filter { it.isComplete }
        // Every source of this channel in every account (several per account too, any quality), best picture first.
        return coroutineScope {
            accounts.map { acc ->
                async {
                    val channels = try {
                        ChannelIndex.channels(container.xtream, acc)
                    } catch (x: XtreamException) {
                        emptyList()
                    }
                    channels.filter { matchKey(it.name) == key }.map { ch ->
                        ChannelSource(
                            ch.name,
                            acc.label,
                            QueueItem(container.xtream.playUrls(ch, acc), WatchEntry.live(ch, acc), ch.num, ch),
                        )
                    }
                }
            }.awaitAll().flatten().filter { it.item.entry.key != base.entry.key }.sortedBy { channelQualityOrder(it.label) }
        }
    }

    private var preloaded = false

    /** Builds every account's channel index in the background, once, when live TV starts. */
    private fun preloadIndexes() {
        if (preloaded) return
        preloaded = true
        container.settings.xtreamAccounts.value.filter { it.isComplete }.forEach { acc ->
            lifecycleScope.launch { runCatching { ChannelIndex.of(container.xtream, acc) } }
        }
    }

    /** The list and place before choosing a source; set while left/right go through the sources. */
    private var beforeFilter: Pair<List<QueueItem>, Int>? = null
        set(value) {
            field = value
            filterBack.isEnabled = value != null
        }

    private val filterBack = object : androidx.activity.OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = clearFilter()
    }

    /**
     * Plays [source]; from now on left/right go through the same channel's sources ([all], with
     * the original first) until Back brings the original list back.
     */
    private fun playSource(source: ChannelSource, all: List<ChannelSource>) {
        val base = beforeFilter ?: (queue to position).also { beforeFilter = it }
        val original = base.first[base.second]
        queue = listOf(original) + all.map { it.item }
        session.filter = "نفس القناة: ${queue.size} مصادر · رجوع للقائمة"
        playAt(queue.indexOfFirst { it.entry.key == source.item.entry.key }.coerceAtLeast(0))
    }

    /** A server picked in «الجودات والسيرفرات»: left/right go through that quality's servers until Back brings the list back. */
    private fun playFolderPick(items: List<QueueItem>, index: Int) {
        if (items.isEmpty()) return
        if (beforeFilter == null) beforeFilter = queue to position
        queue = items
        session.filter = "${items.size} سيرفرات · رجوع للقائمة"
        playAt(index.coerceIn(0, items.lastIndex))
    }

    private fun clearFilter() {
        val (list, at) = beforeFilter ?: return
        beforeFilter = null
        val playing = current
        // The source playing now takes the channel's place in the list.
        queue = list.toMutableList().also { if (playing != null) it[at] = playing }
        position = at
        session.filter = null
        session.number = queue[at].number
        session.hasPrevious = at > 0
        session.hasNext = at < queue.lastIndex
        Toast.makeText(this, "رجعنا لقائمة القنوات", Toast.LENGTH_SHORT).show()
    }

    // ---------- saving ----------

    private fun saveProgress(important: Boolean = false) {
        val e = entry ?: return
        if (current?.recordHistory == false || e.isLive || !started) return
        val duration = player.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: return
        val at = phoneCast?.takeIf { it.connected }?.remotePosition ?: player.currentPosition
        val saved = e.copy(positionMs = at.coerceAtLeast(0), durationMs = duration)
        if (saved.finished) container.stats.recordFinished(e.key)
        history.save(saved, important)
    }

    // Media keys (steering wheel, headset) reach the player here even when no control on the screen has focus.
    private var mediaKeyDown = false
    @android.annotation.SuppressLint("RestrictedApi")
    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        val code = event.keyCode
        val media = code == android.view.KeyEvent.KEYCODE_MEDIA_NEXT || code == android.view.KeyEvent.KEYCODE_MEDIA_PREVIOUS ||
            code == android.view.KeyEvent.KEYCODE_CHANNEL_UP || code == android.view.KeyEvent.KEYCODE_CHANNEL_DOWN ||
            code == android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE || code == android.view.KeyEvent.KEYCODE_MEDIA_PLAY ||
            code == android.view.KeyEvent.KEYCODE_MEDIA_PAUSE || code == android.view.KeyEvent.KEYCODE_MEDIA_FAST_FORWARD ||
            code == android.view.KeyEvent.KEYCODE_MEDIA_REWIND
        if (media) {
            if (event.action == android.view.KeyEvent.ACTION_DOWN) {
                if (event.repeatCount == 0 && PlayerKeyBridge.handler?.invoke(code) == true) { mediaKeyDown = true; return true }
            } else if (mediaKeyDown) { mediaKeyDown = false; return true }
        }
        return super.dispatchKeyEvent(event)
    }

    // A media session, so the system sends the car's next/previous/play buttons here (the player is what is playing).
    private var mediaSession: android.media.session.MediaSession? = null
    private fun startMediaSession() {
        runCatching {
            val s = android.media.session.MediaSession(this, "WatchHubPlayer")
            s.setCallback(object : android.media.session.MediaSession.Callback() {
                override fun onSkipToNext() { PlayerKeyBridge.handler?.invoke(android.view.KeyEvent.KEYCODE_MEDIA_NEXT) }
                override fun onSkipToPrevious() { PlayerKeyBridge.handler?.invoke(android.view.KeyEvent.KEYCODE_MEDIA_PREVIOUS) }
                override fun onPlay() { PlayerKeyBridge.handler?.invoke(android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) }
                override fun onPause() { PlayerKeyBridge.handler?.invoke(android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) }
                override fun onFastForward() { PlayerKeyBridge.handler?.invoke(android.view.KeyEvent.KEYCODE_MEDIA_FAST_FORWARD) }
                override fun onRewind() { PlayerKeyBridge.handler?.invoke(android.view.KeyEvent.KEYCODE_MEDIA_REWIND) }
            })
            val actions = android.media.session.PlaybackState.ACTION_PLAY or android.media.session.PlaybackState.ACTION_PAUSE or
                android.media.session.PlaybackState.ACTION_PLAY_PAUSE or android.media.session.PlaybackState.ACTION_SKIP_TO_NEXT or
                android.media.session.PlaybackState.ACTION_SKIP_TO_PREVIOUS or android.media.session.PlaybackState.ACTION_FAST_FORWARD or
                android.media.session.PlaybackState.ACTION_REWIND
            s.setPlaybackState(android.media.session.PlaybackState.Builder().setActions(actions).setState(android.media.session.PlaybackState.STATE_PLAYING, 0, 1f).build())
            s.isActive = true
            mediaSession = s
        }
    }

    override fun onStart() {
        super.onStart()
        stoppedSourcePosition?.let { position -> stoppedSourcePosition = null; setMedia(position) }
        if (tapResume) { tapResume = false; setMedia(0) }
        if (::player.isInitialized) {
            player.playWhenReady = phoneCast?.connected != true && !holdForChoice
            handler.postDelayed(saver, 5_000)
        }
    }

    override fun onStop() {
        super.onStop()
        handler.removeCallbacks(saver)
        if (::player.isInitialized) {
            saveProgress(important = true)
            player.pause()
            // Saving the channel stops while the app is away (no internet or space used in the background).
            liveTap?.let { tap -> player.stop(); tap.stop(); liveTap = null; tapResume = true }
            if (entry?.sourceRef != null && phoneCast?.relaying != true) {
                stoppedSourcePosition = player.currentPosition
                resolveJob?.cancel()
                activeSourceUri?.let(container.playbackEngines::release)
                activeSourceUri = null
            }
        }
    }

    override fun onDestroy() {
        if (forPhone) com.alyoushw.watchhub.mirror.CastBridge.detach(this)
        if (forDlna) com.alyoushw.watchhub.mirror.DlnaRenderer.detach(this)
        phoneCast?.close()
        runCatching { mediaSession?.release() }
        resolveJob?.cancel()
        if (::player.isInitialized) player.release()
        liveTap?.stop()
        activeSourceUri?.let(container.playbackEngines::release)
        super.onDestroy()
    }

    companion object {
        private val RetryDelays = longArrayOf(1_500, 3_000, 6_000, 10_000)

        /** On a TV / car screen: what a phone sent, its remote in the phone's hand. */
        internal fun startCast(context: Context, items: List<QueueItem>, index: Int) {
            PlayerQueue.items = items
            PlayerQueue.index = index
            context.startActivity(Intent(context, PlayerActivity::class.java).putExtra("cast", true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }

        /** On a TV / car screen: a video any phone cast here (DLNA); that phone is the remote. */
        internal fun startDlna(context: Context, item: QueueItem) {
            PlayerQueue.items = listOf(item)
            PlayerQueue.index = 0
            context.startActivity(Intent(context, PlayerActivity::class.java).putExtra("dlna", true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }

        /** Plays [urls] (tried in order); [entry] names it and keeps its place in the watch history. */
        fun start(context: Context, urls: List<String>, entry: WatchEntry) =
            start(context, listOf(QueueItem(urls, entry)), 0)

        /** Plays [items] starting at [index]: left/right (channels) or next episode move through them. */
        fun start(context: Context, items: List<QueueItem>, index: Int, preview: LivePreviewLease? = null) {
            val selected = items.getOrNull(index) ?: return
            if (selected.urls.isEmpty() && selected.entry.animeRef == null && selected.entry.sourceRef == null && selected.entry.fourURef == null) return
            PlayerQueue.items = items
            PlayerQueue.index = index
            val token = preview?.takeIf { selected.entry.isLive && it.readyFor(selected.entry.key) }?.let(LivePreviewLease::offer)
            try { context.startActivity(Intent(context, PlayerActivity::class.java).apply { token?.let { putExtra("live_preview", it) } }) }
            catch (e: Exception) { token?.let(LivePreviewLease::cancel); throw e }
        }
    }
}
