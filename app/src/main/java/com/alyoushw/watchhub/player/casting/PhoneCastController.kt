package com.alyoushw.watchhub.player.casting

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import androidx.activity.ComponentActivity
import androidx.appcompat.view.ContextThemeWrapper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.media3.exoplayer.ExoPlayer
import androidx.mediarouter.app.MediaRouteChooserDialog
import androidx.mediarouter.media.MediaRouteSelector
import com.google.android.gms.cast.CastMediaControlIntent
import com.google.android.gms.cast.MediaInfo
import com.google.android.gms.cast.MediaLoadRequestData
import com.google.android.gms.cast.MediaMetadata
import com.google.android.gms.cast.MediaStatus
import com.google.android.gms.cast.framework.CastContext
import com.google.android.gms.cast.framework.CastSession
import com.google.android.gms.cast.framework.SessionManagerListener
import com.google.android.gms.cast.framework.media.RemoteMediaClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal class PhoneCastController(private val activity: ComponentActivity, private val player: ExoPlayer,
    private val source: () -> CastSource,
    /** What the player goes through and where it is (sent whole to a Watch Hub screen). */
    private val queue: () -> Pair<List<com.alyoushw.watchhub.player.QueueItem>, Int> = { emptyList<com.alyoushw.watchhub.player.QueueItem>() to 0 }) {
    var dialog by mutableStateOf(false)
    var dlnaPicker by mutableStateOf(false)
    var busy by mutableStateOf(false); private set
    var error by mutableStateOf<String?>(null); private set
    var devices by mutableStateOf<List<DlnaDevice>>(emptyList()); private set
    var deviceName by mutableStateOf<String?>(null); private set
    var protocol by mutableStateOf(""); private set
    var remotePlaying by mutableStateOf(false); private set
    var remotePosition by mutableStateOf(0L); private set
    var duration by mutableStateOf(0L); private set
    var live by mutableStateOf(false); private set
    /** True when the TV fetches the video itself, so the phone may be locked, turned off or leave. */
    var direct by mutableStateOf(false); private set
    /** A Watch Hub screen plays it: the phone is its remote (and «التالي» works). */
    var canNext by mutableStateOf(false); private set
    var whPicker by mutableStateOf(false)
    var whDevices by mutableStateOf<List<com.alyoushw.watchhub.mirror.MirrorDiscovery.Device>>(emptyList()); private set
    /** The screen asks for its code: shown with a box to type it. */
    var whNeedCode by mutableStateOf<com.alyoushw.watchhub.mirror.MirrorDiscovery.Device?>(null)
    private var wh: com.alyoushw.watchhub.mirror.WhCastLink? = null
    private var whFinder: com.alyoushw.watchhub.mirror.MirrorDiscovery? = null
    /** The Google Cast session was opened before (from «عرض الشاشة»): stopping the video keeps it for the next one. */
    private var sharedSession = false
    val connected get() = deviceName != null
    val relaying get() = connected || relay != null && busy
    private val scope = activity.lifecycleScope
    private val dlna = Dlna(activity.applicationContext)
    private var device: DlnaDevice? = null
    private var cast: CastContext? = null
    private var ownedSession: CastSession? = null
    private var pendingGoogle = false
    private var chooser: MediaRouteChooserDialog? = null
    private var job: Job? = null
    private var polling: Job? = null
    private var binding: ServiceConnection? = null
    private var relay: CastRelayService? = null
    private var wasPlaying = false
    private var closed = false
    private var epoch = 0
    private var offset = 0L
    private var dlnaStart = 0L

    private val mediaCallback = object : RemoteMediaClient.Callback() {
        override fun onStatusUpdated() {
            val client = ownedSession?.remoteMediaClient ?: return
            remotePosition = client.approximateStreamPosition.coerceAtLeast(0)
            remotePlaying = client.mediaStatus?.playerState == MediaStatus.PLAYER_STATE_PLAYING
            if (client.mediaStatus?.idleReason == MediaStatus.IDLE_REASON_ERROR) {
                val session = ownedSession
                if (direct && session != null) {
                    // The source refused the TV mid-way (headers/CORS): continue through the phone.
                    client.unregisterCallback(this)
                    loadGoogle(session, forceRelay = true, startAt = remotePosition)
                    return
                }
                error = "رفض جهاز Google Cast تشغيل الفيديو. قد لا يدعم صيغته أو ترميزه."
                dialog = true
                disconnect()
            }
        }
    }
    private val listener = object : SessionManagerListener<CastSession> {
        override fun onSessionStarted(session: CastSession, id: String) { if (pendingGoogle) loadGoogle(session) }
        override fun onSessionResumed(session: CastSession, suspended: Boolean) { if (pendingGoogle) loadGoogle(session) }
        override fun onSessionStartFailed(session: CastSession, code: Int) {
            if (pendingGoogle) { pendingGoogle = false; busy = false; error = "تعذّر الاتصال بجهاز Google Cast ($code)."; dialog = true }
        }
        override fun onSessionEnded(session: CastSession, code: Int) { if (ownedSession == session) disconnect() }
        override fun onSessionResumeFailed(session: CastSession, code: Int) { if (ownedSession == session) disconnect() }
        override fun onSessionStarting(session: CastSession) { if (pendingGoogle) busy = true }
        override fun onSessionResuming(session: CastSession, id: String) {}
        override fun onSessionEnding(session: CastSession) {}
        override fun onSessionSuspended(session: CastSession, code: Int) { remotePlaying = false }
    }

    fun google() {
        if (busy || connected) return
        error = null
        try {
            CastLan.find(activity)
            source() // Check readiness before opening discovery.
        } catch (e: Exception) {
            error = e.message ?: "تعذّر تجهيز البث."
            return
        }
        cast?.let { openGoogle(it); return }
        busy = true
        try {
            // The asynchronous form loads the Cast module safely; the synchronous one fails on some phones.
            CastContext.getSharedInstance(activity, ContextCompat.getMainExecutor(activity))
                .addOnSuccessListener(activity) { context ->
                    busy = false
                    if (closed) return@addOnSuccessListener
                    cast = context
                    context.sessionManager.addSessionManagerListener(listener, CastSession::class.java)
                    openGoogle(context)
                }
                .addOnFailureListener(activity) { e ->
                    busy = false
                    error = "تعذّر تشغيل Google Cast على الجوال. حدّث خدمات Google Play ثم أعد المحاولة. (${e.javaClass.simpleName})"
                }
        } catch (e: Exception) {
            busy = false
            error = "تعذّر تشغيل Google Cast على الجوال. حدّث خدمات Google Play ثم أعد المحاولة. (${e.javaClass.simpleName})"
        }
    }

    private fun openGoogle(context: CastContext) {
        pendingGoogle = true
        val session = context.sessionManager.currentCastSession
        if (session?.isConnected == true) { sharedSession = true; loadGoogle(session); return }
        sharedSession = false
        try {
            val themed = ContextThemeWrapper(activity, androidx.appcompat.R.style.Theme_AppCompat_Dialog)
            chooser = MediaRouteChooserDialog(themed).apply {
                routeSelector = MediaRouteSelector.Builder().addControlCategory(
                    CastMediaControlIntent.categoryForCast(CastMediaControlIntent.DEFAULT_MEDIA_RECEIVER_APPLICATION_ID)).build()
                setOnDismissListener { if (!closed) dialog = true }
                show()
                setTitle("Google Cast · اختر جهازاً") // The title view exists only after show().
            }
            dialog = false
        } catch (e: Exception) {
            pendingGoogle = false
            error = "تعذّر فتح قائمة أجهزة Google Cast. (${e.javaClass.simpleName})"
        }
    }

    private fun loadGoogle(session: CastSession, forceRelay: Boolean = false, startAt: Long? = null) {
        pendingGoogle = false
        ownedSession = session
        job?.cancel()
        val ticket = ++epoch
        job = scope.launch {
            busy = true
            dialog = true
            try {
                val media = source().let { if (startAt != null) it.copy(positionMs = startAt) else it }
                if (!forceRelay) wasPlaying = player.playWhenReady
                releaseLocal()
                val client = session.remoteMediaClient ?: error("مشغّل Google Cast غير جاهز.")
                // Direct first: the TV downloads the original link itself and keeps playing without the phone.
                val viaTv = !forceRelay && directable(media) && castLoad(client, media, media.url, 20_000)
                if (!viaTv) {
                    val url = prepare(media)
                    if (!castLoad(client, media, url, 30_000)) error("رفض Google Cast تشغيل هذا الفيديو؛ تحقق من دعم الجهاز لصيغته.")
                } else stopRelay()
                direct = viaTv
                client.registerCallback(mediaCallback)
                transferred(media, session.castDevice?.friendlyName ?: "Google Cast", if (viaTv) "Google Cast · بث مباشر" else "Google Cast · عبر الجوال")
                if (!media.live && media.positionMs > 15_000) resumeAt(media.positionMs)
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { error = e.message?.takeIf { !it.contains("http", true) } ?: "تعذّر إرسال الفيديو إلى Google Cast."; disconnect(resume = false) }
            finally { if (ticket == epoch) { busy = false; if (!connected || direct) stopRelay(); if (!connected) restoreLocal() } }
        }
    }

    /** Links that need no provider headers and are reachable from the TV itself. */
    private fun directable(media: CastSource): Boolean {
        val uri = android.net.Uri.parse(media.url)
        if (uri.scheme != "http" && uri.scheme != "https") return false
        val host = uri.host?.lowercase() ?: return false
        if (host == "localhost" || host.startsWith("127.") || host.startsWith("10.") || host.startsWith("192.168.") ||
            Regex("""^172\.(1[6-9]|2\d|3[01])\.""").containsMatchIn(host)) return false
        return media.headers.keys.all { it.equals("User-Agent", true) }
    }

    private suspend fun castLoad(client: RemoteMediaClient, media: CastSource, url: String, timeoutMs: Long): Boolean {
        val metadata = MediaMetadata(MediaMetadata.MEDIA_TYPE_MOVIE).apply { putString(MediaMetadata.KEY_TITLE, media.title) }
        val info = MediaInfo.Builder(url).setContentType(media.mime).setMetadata(metadata)
            .setStreamType(if (media.live) MediaInfo.STREAM_TYPE_LIVE else MediaInfo.STREAM_TYPE_BUFFERED)
            .apply { if (!media.live && media.durationMs > 0) setStreamDuration(media.durationMs) }.build()
        val accepted = CompletableDeferred<Boolean>()
        client.load(MediaLoadRequestData.Builder().setMediaInfo(info).setAutoplay(true)
            .setCurrentTime(if (media.live) 0 else media.positionMs).build()).setResultCallback { accepted.complete(it.status.isSuccess) }
        return withTimeoutOrNull(timeoutMs) { accepted.await() } ?: false
    }

    /** A screen was chosen in «عرض الشاشة» (Watch Hub, Google Cast or DLNA). */
    fun screenReady(): Boolean = com.alyoushw.watchhub.mirror.ScreenTarget.watchHub() != null ||
        com.alyoushw.watchhub.mirror.ScreenTarget.dlna != null || com.alyoushw.watchhub.mirror.ScreenTarget.googleName != null

    /** Plays on the chosen screen. */
    fun toScreen() {
        val t = com.alyoushw.watchhub.mirror.ScreenTarget
        val d = t.watchHub()
        val dl = t.dlna
        when {
            d != null -> watchHub(d)
            t.googleName != null -> google()
            dl != null -> select(dl)
        }
    }

    /** The Watch Hub screens on the Wi-Fi (the one shown on now, the ones used before, the ones found). */
    fun discoverWatchHub() {
        if (connected || busy) return
        error = null
        whPicker = true
        dialog = true
        val known = listOfNotNull(com.alyoushw.watchhub.mirror.ScreenTarget.watchHub()) + com.alyoushw.watchhub.mirror.MirrorPrefs.known(activity)
        whDevices = known.distinctBy { it.host }
        if (whFinder == null) whFinder = com.alyoushw.watchhub.mirror.MirrorDiscovery(activity).also { f ->
            f.start()
            scope.launch { f.devices.collect { found -> whDevices = (whDevices + found).distinctBy { it.host } } }
        }
        scope.launch {
            val scanned = try { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { com.alyoushw.watchhub.mirror.MirrorDiscovery.scan() } }
                catch (e: CancellationException) { throw e } catch (_: Exception) { emptyList() }
            whDevices = (whDevices + scanned).distinctBy { it.host }
        }
    }

    /**
     * Sends the player's list and spot to a Watch Hub screen: it plays the links itself, in full quality. Links that only
     * work here (a download, a source opened on this phone) go through the phone, as with Google Cast.
     */
    fun watchHub(device: com.alyoushw.watchhub.mirror.MirrorDiscovery.Device, code: String? = null) {
        if (busy || connected) return
        whFinder?.stop(); whFinder = null
        pendingGoogle = false
        job?.cancel()
        val ticket = ++epoch
        error = null
        whNeedCode = null
        val mirror = com.alyoushw.watchhub.mirror.MirrorPrefs
        if (code != null) mirror.saveCode(activity, device.name, code)
        job = scope.launch {
            busy = true
            dialog = true
            try {
                val media = source()
                val (all, at) = queue()
                val current = all.getOrNull(at) ?: error("شغّل الفيديو أولاً ثم اختر الشاشة.")
                val uri = android.net.Uri.parse(media.url)
                val host = uri.host.orEmpty()
                val local = uri.scheme == "file" || host == "localhost" || host.startsWith("127.")
                val e = current.entry
                val sourced = e.animeRef != null || e.sourceRef != null || e.fourURef != null
                // Through the phone: one item, the phone fetching it; else the whole list (the screen goes on to the next).
                val (items, index) = if (local || (sourced && !directable(media))) {
                    val url = prepare(media)
                    listOf(current.copy(urls = listOf(url), httpHeaders = emptyMap(), mimeType = media.mime, recordHistory = false,
                        entry = e.copy(animeRef = null, sourceRef = null, fourURef = null))) to 0
                } else if (sourced) {
                    listOf(current.copy(urls = listOf(media.url), httpHeaders = media.headers, mimeType = media.mime, recordHistory = false,
                        entry = e.copy(animeRef = null, sourceRef = null, fourURef = null))) to 0
                } else {
                    val from = (at - 30).coerceAtLeast(0)
                    all.subList(from, (at + 31).coerceAtMost(all.size)).map { it.copy(subtitles = it.subtitles.take(20)) } to at - from
                }
                wasPlaying = player.playWhenReady
                // IPTV accounts often allow one connection: the phone lets go before the screen asks.
                releaseLocal()
                val link = com.alyoushw.watchhub.mirror.WhCastLink(device)
                val req = com.alyoushw.watchhub.mirror.CastRequest(items, index, if (media.live) -1 else player.currentPosition.coerceAtLeast(0))
                val reply = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    link.open(activity, code ?: mirror.savedCode(activity, device.name), req)
                }
                when (reply) {
                    com.alyoushw.watchhub.mirror.Wire.OK -> {}
                    com.alyoushw.watchhub.mirror.Wire.BAD_CODE -> { whNeedCode = device; error("اكتب رمز التأكيد اللي يطلع في الشاشة.") }
                    com.alyoushw.watchhub.mirror.Wire.BUSY -> error("الاستقبال مطفي في الشاشة. شغّله من «عرض الشاشة» فيها.")
                    else -> error("ما قدرنا نوصل للشاشة. تأكد إنكم على نفس الواي فاي.")
                }
                mirror.remember(activity, device)
                wh = link
                link.onStatus = { st -> activity.runOnUiThread {
                    if (wh !== link) return@runOnUiThread
                    remotePlaying = st.playing; remotePosition = st.positionMs
                    if (st.durationMs > 0) duration = st.durationMs
                    canNext = st.hasNext
                } }
                link.onEnd = { activity.runOnUiThread { if (wh === link) disconnect(resume = false) } }
                link.listen()
                if (local || sourced) { if (!local && directable(media)) stopRelay() } else stopRelay()
                direct = !(local || (sourced && !directable(media)))
                com.alyoushw.watchhub.mirror.MirrorSendService.setPaused(true)
                transferred(media, device.name, "Watch Hub · جودة كاملة")
                canNext = index < items.lastIndex
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { error = e.message?.takeIf { !it.contains("http", true) } ?: "تعذّر إرسال الفيديو إلى الشاشة."; if (wh == null) stopRelay() }
            finally { if (ticket == epoch) { busy = false; if (!connected) restoreLocal() } }
        }
    }

    fun discoverDlna() {
        if (connected || busy) return
        pendingGoogle = false
        job?.cancel()
        val ticket = ++epoch
        dlnaPicker = true
        devices = emptyList()
        error = null
        job = scope.launch {
            busy = true
            try { devices = dlna.discover() }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { error = "تعذّر اكتشاف أجهزة DLNA. تأكد من Wi-Fi والسماح باتصال الأجهزة داخل الشبكة." }
            finally { if (ticket == epoch) busy = false }
        }
    }

    fun select(device: DlnaDevice, forceRelay: Boolean = false, startAt: Long? = null) {
        if (busy || connected) return
        val ticket = ++epoch
        if (!forceRelay) error = null
        job = scope.launch {
            busy = true
            try {
                val media = source().let { if (startAt != null) it.copy(positionMs = startAt) else it }
                if (!forceRelay) wasPlaying = player.playWhenReady
                releaseLocal()
                val start = if (media.live) 0 else media.positionMs
                // A flattened HLS stream already starts at the watch position, so the renderer must not seek.
                suspend fun send(url: String, flat: Boolean) = dlna.load(device, url, media.title, if (flat) "video/mp2t" else media.mime,
                    if (flat) 0L else start, media.durationMs.takeIf { !flat && !media.live } ?: 0L)
                // Direct first, as with Google Cast: the TV fetches the original link and needs no phone.
                var viaTv = !forceRelay && !media.mime.contains("mpegurl", true) && directable(media)
                var flat = false
                var resumed: Boolean? = null
                if (viaTv) resumed = try { send(media.url, false) }
                    catch (e: CancellationException) { throw e }
                    catch (_: Exception) { viaTv = false; null }
                if (resumed == null) {
                    flat = media.mime.contains("mpegurl", true)
                    resumed = send(prepare(media, flat), flat)
                }
                direct = viaTv
                dlnaStart = start
                this@PhoneCastController.device = device
                offset = if (flat) start else 0
                transferred(media, device.name, if (viaTv) "DLNA · بث مباشر" else "DLNA · عبر الجوال")
                if (flat) duration = 0 // No remote seeking inside a flattened stream.
                if (resumed != true) error = "بدأ البث من البداية؛ الجهاز لم يقبل الانتقال إلى موضع المشاهدة السابق." + diag()
            } catch (_: TimeoutCancellationException) { error = "انتهت مهلة تجهيز البث إلى جهاز DLNA." }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { error = e.message?.takeIf { !it.contains("http", true) } ?: "تعذّر إرسال الفيديو إلى جهاز DLNA."; stopRelay() }
            finally { if (ticket == epoch) { busy = false; if (!connected) { stopRelay(); restoreLocal() } } }
        }
    }

    private suspend fun prepare(media: CastSource, flatHls: Boolean = false): String {
        val lan = CastLan.find(activity)
        if (relay == null) {
            val ready = CompletableDeferred<CastRelayService>()
            val intent = Intent(activity, CastRelayService::class.java)
            val connection = object : ServiceConnection {
                override fun onServiceConnected(name: ComponentName, binder: IBinder) { ready.complete((binder as CastRelayService.LocalBinder).service) }
                override fun onServiceDisconnected(name: ComponentName) { relay = null; if (connected) disconnect() }
            }
            ContextCompat.startForegroundService(activity, intent)
            binding = connection
            if (!activity.bindService(intent, connection, Context.BIND_AUTO_CREATE)) error("تعذّر بدء خدمة البث.")
            relay = withTimeout(10_000) { ready.await() }
            relay?.onStopCasting = { disconnect() }
        }
        return checkNotNull(relay).open(lan, media, flatHls)
    }

    private fun transferred(media: CastSource, name: String, method: String) {
        deviceName = name
        protocol = method
        live = media.live
        duration = media.durationMs
        remotePosition = media.positionMs
        remotePlaying = true
        player.pause() // Only after the receiver accepts playback.
        activity.window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        dialog = false
        polling?.cancel()
        polling = scope.launch {
            val acceptedAt = android.os.SystemClock.elapsedRealtime()
            var confirmed = false
            while (connected) {
                delay(2000)
                val client = ownedSession?.remoteMediaClient
                if (client != null) {
                    remotePosition = client.approximateStreamPosition.coerceAtLeast(0)
                    remotePlaying = client.mediaStatus?.playerState == MediaStatus.PLAYER_STATE_PLAYING
                } else device?.let { target ->
                    try {
                        val status = dlna.status(target)
                        remotePlaying = status.playing
                        if (status.playing) confirmed = true
                        status.positionMs?.let { remotePosition = it + offset }
                        if (!confirmed && android.os.SystemClock.elapsedRealtime() - acceptedAt > 15_000 && status.state in setOf("STOPPED", "NO_MEDIA_PRESENT")) {
                            if (direct) {
                                // The TV could not use the original link: retry through the phone.
                                disconnect(resume = false)
                                select(target, forceRelay = true, startAt = dlnaStart)
                                return@launch
                            }
                            error = "جهاز DLNA لم يبدأ تشغيل الفيديو؛ قد لا يدعم صيغته أو تعذّر وصوله إلى الجوال." + diag(status.state)
                            dialog = true
                            disconnect()
                        }
                    }
                    catch (e: CancellationException) { throw e }
                    catch (_: Exception) { /* Some renderers omit status actions; transport commands still work. */ }
                }
            }
        }
    }

    /**
     * IPTV (Xtream) accounts often allow a single connection: the phone's own player lets go of the
     * stream before the TV asks for it, and takes it again when casting ends or fails.
     */
    private var localStopped = false
    private fun releaseLocal() { if (!localStopped) { localStopped = true; player.stop() } }
    private fun restoreLocal() { if (localStopped) { localStopped = false; player.prepare() } }

    /** Some receivers ignore the start time (servers without byte ranges): seek once playback runs. */
    private fun resumeAt(positionMs: Long) {
        scope.launch {
            repeat(15) {
                delay(1000)
                val client = ownedSession?.remoteMediaClient ?: return@launch
                if (client.mediaStatus?.playerState == MediaStatus.PLAYER_STATE_PLAYING) {
                    if (client.approximateStreamPosition < positionMs - 15_000) client.seek(positionMs)
                    return@launch
                }
            }
        }
    }

    private fun diag(state: String? = null) = relay?.stats()?.let {
        "\n(" + listOfNotNull(state, "طلبات التلفاز: ${it.first}", "رد المصدر: ${it.second}").joinToString(" · ") + ")"
    } ?: ""

    fun togglePlay() {
        error = null
        wh?.let { it.send(com.alyoushw.watchhub.mirror.CastWire.TOGGLE); remotePlaying = !remotePlaying; return }
        val client = ownedSession?.remoteMediaClient
        if (client != null) {
            val result = if (remotePlaying) client.pause() else client.play()
            result.setResultCallback { if (!it.status.isSuccess) { error = "الجهاز لم يقبل أمر التشغيل أو الإيقاف."; dialog = true } }
        } else device?.let { target -> scope.launch {
            try { if (remotePlaying) dlna.pause(target) else dlna.play(target); remotePlaying = !remotePlaying }
            catch (_: Exception) { error = "الجهاز لم يقبل أمر التشغيل أو الإيقاف."; dialog = true }
        } }
    }
    fun seekBy(delta: Long) {
        if (live) return
        val at = (remotePosition + delta).coerceIn(0, (duration - 1000).coerceAtLeast(0))
        wh?.let { it.send(com.alyoushw.watchhub.mirror.CastWire.SEEK, at); remotePosition = at; return }
        val client = ownedSession?.remoteMediaClient
        if (client != null) client.seek(at).setResultCallback {
            if (it.status.isSuccess) remotePosition = at else { error = "هذا الجهاز لم يقبل التقديم لهذا الفيديو."; dialog = true }
        } else device?.let { target -> scope.launch {
            try { dlna.seek(target, at); remotePosition = at }
            catch (_: Exception) { error = "هذا الجهاز لم يقبل التقديم لهذا الفيديو."; dialog = true }
        } }
    }

    fun next() { wh?.send(com.alyoushw.watchhub.mirror.CastWire.NEXT) }

    fun disconnect(resume: Boolean = true) {
        wh?.let { link -> wh = null; link.onStatus = null; link.onEnd = null; link.close(sendStop = true) }
        canNext = false
        com.alyoushw.watchhub.mirror.MirrorSendService.setPaused(false)
        epoch++
        job?.cancel(); job = null
        polling?.cancel(); polling = null
        pendingGoogle = false
        val session = ownedSession
        ownedSession = null
        session?.remoteMediaClient?.unregisterCallback(mediaCallback)
        if (session != null) {
            if (sharedSession) runCatching { session.remoteMediaClient?.stop() } else cast?.sessionManager?.endCurrentSession(true)
        }
        val target = device
        device = null
        if (target != null) scope.launch(NonCancellable) { runCatching { dlna.stop(target) } }
        val wasConnected = connected
        deviceName = null
        direct = false
        if (wasConnected) activity.window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        remotePlaying = false
        busy = false
        stopRelay()
        restoreLocal()
        if (wasConnected && !live && remotePosition > 0) player.seekTo(remotePosition)
        if (wasConnected && resume && wasPlaying && activity.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) player.play()
    }
    private fun stopRelay() {
        relay?.onStopCasting = null
        relay = null
        binding?.let { runCatching { activity.unbindService(it) } }
        binding = null
        activity.stopService(Intent(activity, CastRelayService::class.java))
    }
    fun close() {
        closed = true
        chooser?.dismiss(); chooser = null
        whFinder?.stop(); whFinder = null
        wh?.takeIf { direct }?.let { link ->
            // Leave the screen playing; its end (or its own remote) brings the phone's picture back.
            wh = null
            link.onStatus = null
            link.onEnd = { com.alyoushw.watchhub.mirror.MirrorSendService.setPaused(false) }
            if (link.closed) com.alyoushw.watchhub.mirror.MirrorSendService.setPaused(false)
            com.alyoushw.watchhub.mirror.WhCastLink.background = link
            epoch++; job?.cancel(); polling?.cancel()
            deviceName = null
            stopRelay()
            return
        }
        cast?.sessionManager?.removeSessionManagerListener(listener, CastSession::class.java)
        if (direct && connected) {
            // Leave the TV playing: it no longer needs the phone.
            ownedSession?.remoteMediaClient?.unregisterCallback(mediaCallback)
            ownedSession = null
            device = null
            epoch++; job?.cancel(); polling?.cancel()
            deviceName = null
            stopRelay()
            return
        }
        disconnect(resume = false)
    }
    fun dismissDialog() {
        dialog = false
        whPicker = false
        whNeedCode = null
        whFinder?.stop(); whFinder = null
        if (busy && !connected) disconnect(resume = false)
    }
}
