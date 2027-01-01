package com.alyoushw.watchhub

import kotlinx.coroutines.flow.first

import android.app.Application
import android.content.Context
import com.alyoushw.watchhub.data.ClaudeAssistant
import com.alyoushw.watchhub.data.DirectLinks
import com.alyoushw.watchhub.data.JikanApi
import com.alyoushw.watchhub.data.LocalStore
import com.alyoushw.watchhub.data.RowSource
import com.alyoushw.watchhub.data.SettingsStore
import com.alyoushw.watchhub.data.StatusCache
import com.alyoushw.watchhub.data.TmdbApi
import com.alyoushw.watchhub.data.XtreamApi
import com.alyoushw.watchhub.data.WatchHistory
import com.alyoushw.watchhub.data.CloudSync
import com.alyoushw.watchhub.data.MediaType
import kotlinx.coroutines.launch
import com.alyoushw.watchhub.data.WatchEntry
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

/** Simple manual dependency container shared by the whole app. */
class AppContainer(context: Context) {
    /** For small saved notes (e.g. which Animeify title a page found last time). */
    val appContext: Context = context.applicationContext
    // One pending request from a Watch Next card; consumed after navigation.
    // A tap on the owner's «بلاغ جديد» notification: open the admin page.
    val openAdmin = kotlinx.coroutines.flow.MutableStateFlow(false)
    // «⚙ مبارياتي» in the matches tab: open that settings page.
    val openMatchSettings = kotlinx.coroutines.flow.MutableStateFlow(false)
    // A tap on a match reminder: open that match's page ("<league slug>|<match id>").
    val openMatch = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)
    // The pages that open on top of any screen (a match, a club, a league): held here so a tap from the widget or a
    // notification opens its page whatever screen the app is on.
    internal val matchOverlays = com.alyoushw.watchhub.ui.MatchOverlayState()
    val watchNextRequest = kotlinx.coroutines.flow.MutableStateFlow<Pair<MediaType, Int>?>(null)
    /** An episode page asked for from anywhere (the downloads page): the key of its watch entry. */
    val openEpisode = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)
    /** A Continue Watching card of a series: its page opens with this entry's episode sheet (the entry's key). */
    val pendingSheet = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)
    /** A genre tapped on an anime page: the anime tab opens filtered by it (a Genres key). */
    val animeGenreRequest = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)
    // Saudi Arabia always: the region choice was removed from Settings.
    val settings = SettingsStore(context).also { if (it.region.value != "SA") it.setRegion("SA") }
    val store = LocalStore(File(context.filesDir, "watchhub.json"))
    // The built «المباشر» folder tree, kept on disk so it opens instantly even days later.
    val liveFolderCache = File(context.filesDir, "live_folders.json")
    val api = TmdbApi(settings)
    val links = DirectLinks()
    val jikan = JikanApi()
    val animeify = com.alyoushw.watchhub.data.AnimeifyApi()
    private val torrentIndex = com.alyoushw.watchhub.data.TpbTorrentIndex()
    val movizTimeSources = com.alyoushw.watchhub.data.WatchSources({ listOf(com.alyoushw.watchhub.data.MovizTimeSourceProvider()) })
    val topCinemaSources = com.alyoushw.watchhub.data.WatchSources({ listOf(com.alyoushw.watchhub.data.TopCinemaSourceProvider()) })
    val egyBestSources = com.alyoushw.watchhub.data.WatchSources({ listOf(com.alyoushw.watchhub.data.EgyBestSourceProvider()) })
    val lodyNetSources = com.alyoushw.watchhub.data.WatchSources({ if (settings.lodynetEnabled.value) listOf(com.alyoushw.watchhub.data.LodyNetSourceProvider()) else emptyList() })
    val watchSources = com.alyoushw.watchhub.data.WatchSources({
        listOf(com.alyoushw.watchhub.data.OpenFilmSourceProvider(), com.alyoushw.watchhub.data.ArchiveSourceProvider()) +
            // Torrent sources are off in the slim build (no torrent engine inside); see archive/removed-features/README.md.
            settings.sourceCatalogue.value.takeIf { it.isNotBlank() }?.let {
                listOf(com.alyoushw.watchhub.data.ManifestSourceProvider(it))
            }.orEmpty()
    })
    val playbackEngines = com.alyoushw.watchhub.data.PlaybackEngines(listOf(
        com.alyoushw.watchhub.data.DirectPlaybackEngine(), com.alyoushw.watchhub.data.TorrentPlaybackEngine(context)))
    val assistant = ClaudeAssistant(settings)
    /** True on old/small-heap devices (see [isWeakDevice]); the one place the rest of the app reads it. */
    val weakDevice: Boolean = isWeakDevice(context)
    val xtream = XtreamApi(settings).also {
        it.diskDir = File(context.filesDir, "xtream-lists")
        // Weak TV boxes have a tiny app heap; cap their in-memory caching so huge lists don't crash them.
        // Phones and fast TVs have plenty of heap, so they stay uncapped and keep full speed.
        it.lowRam = weakDevice
    }
    val history = WatchHistory(context).also { it.remapAccounts(settings.accountIdChanges) }
    val cloud = CloudSync(context, settings, history, store)
    val statusCache = StatusCache(context, api)
    val ageCache = com.alyoushw.watchhub.data.AgeCache(context, api)
    val updater = com.alyoushw.watchhub.data.Updater(context)
    val recommender = com.alyoushw.watchhub.data.Recommender(context, api, history, store).also { cloud.recommender = it }
    val marks = com.alyoushw.watchhub.player.SeriesMarks(context).also { cloud.marks = it }
    val stats = com.alyoushw.watchhub.data.WatchStats(context).also { cloud.stats = it }
    val downloads = com.alyoushw.watchhub.data.Downloads(context)

    /** «نبّهني» bells: kept in the app's files; new items are found when an account's list is downloaded again. */
    val titleAlerts = com.alyoushw.watchhub.data.TitleAlerts(File(context.filesDir, "title_alerts.json")).also { alerts ->
        val app = context.applicationContext
        alerts.onChange = { com.alyoushw.watchhub.data.TitleAlertsWorker.sync(app, alerts.all().isNotEmpty()) }
        cloud.alerts = alerts
        xtream.onListChanged = { account, kind, added ->
            alerts.onNewItems(account.id, account.label, kind, added).forEach { com.alyoushw.watchhub.data.TitleAlertsWorker.notify(app, it) }
        }
    }


    /**
     * My IPTV accounts made ready in the background a little after the app is opened (not when Android wakes it for a
     * widget, a reminder or start-up): lists, matching, and the episodes of the series I am watching, so pages and play
     * open without waiting. At most once every three hours.
     */
    fun warmUp(context: Context) {
        val prefs = context.getSharedPreferences("warm", Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        if (now - prefs.getLong("at", 0L) in 0 until 3 * 3600_000L) return
        prefs.edit().putLong("at", now).apply()
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO).launch {
            try {
                kotlinx.coroutines.delay(8_000)
                val accounts = settings.xtreamAccounts.value.filter { it.isComplete }
                if (accounts.isNotEmpty()) {
                    val since = System.currentTimeMillis() - 45L * 24 * 60 * 60_000
                    val watching = history.entries.value.asSequence()
                        .filter { it.kind == WatchEntry.EPISODE && it.seriesId != null && it.updatedAt > since }
                        .sortedByDescending { it.updatedAt }
                        .mapNotNull { e -> settings.xtreamAccount(e.accountId)?.let { it to e.seriesId!! } }
                        .distinct().take(if (weakDevice) 6 else 20).toList()
                    // Live channels first (match sources), then films and series.
                    // The light IPTV copy has no matches page: no match sources gathered.
                    if (!BuildConfig.IS_LITE) com.alyoushw.watchhub.ui.warmMatchSources(xtream, accounts)
                    xtream.warm(accounts, watching)
                }
            } catch (c: kotlinx.coroutines.CancellationException) { throw c } catch (_: Exception) {}
        }
    }

    init {
        // Weak devices fetch the matches boards a few at a time instead of all at once.
        com.alyoushw.watchhub.data.ScoresApi.lowRam = weakDevice
        // A new person on the device: the YouTube sign-in (kept by the in-app browser) goes too.
        cloud.onProfileChange = {
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                runCatching {
                    android.webkit.CookieManager.getInstance().removeAllCookies(null)
                    android.webkit.WebStorage.getInstance().deleteAllData()
                }
            }
        }
    }

    private val navPrefs = context.getSharedPreferences("navigation", Context.MODE_PRIVATE)
    // RowSource has its own "type" field, so the subtype marker needs another name ("kind").
    private val navJson = Json {
        ignoreUnknownKeys = true
        classDiscriminator = "kind"
    }

    /**
     * The list a "عرض الكل" button asked to open. Saved on disk so the page is still there
     * if Android closes the app in the background (e.g. while a film plays in Netflix).
     */
    private var memoryBrowse: BrowseRequest? = null

    var browse: BrowseRequest?
        get() = memoryBrowse ?: runCatching {
            navPrefs.getString("browse", null)?.let { navJson.decodeFromString(BrowseRequest.serializer(), it) }
        }.getOrNull()
        set(value) {
            // Saving is only a convenience; it must never take the app down.
            val encoded = runCatching { value?.let { navJson.encodeToString(BrowseRequest.serializer(), it) } }.getOrNull()
            navPrefs.edit().putString("browse", encoded).apply()
            memoryBrowse = value
        }

    /** Last Home tab (series / movies / anime), restored on the next start. */
    var homeType: MediaType
        get() = MediaType.fromPath(navPrefs.getString("home_type", null)) ?: MediaType.TV
        set(value) = navPrefs.edit().putString("home_type", value.path).apply()
}

@Serializable
/** A «عرض الكل» list: a TMDB list, or [pager] for lists checked title by title (each call makes a fresh one that reads page after page). */
data class BrowseRequest(val title: String, val source: RowSource, val ranked: Boolean,
    val pager: (() -> (suspend (Int) -> com.alyoushw.watchhub.data.SearchResponse))? = null)

const val CRASH_FILE = "last_crash.txt"

/**
 * A device with a small app heap (old TV boxes like the Sony BRAVIA 4K / Xiaomi box). On these the
 * app caches less and loads lighter images so it never runs out of memory; phones and fast TVs are
 * not weak, so they keep full caching and full-quality images.
 *
 * Android 9 and older counts as weak outright: those are the old TV boxes that crash, and some (the
 * Sony BRAVIA 4K) report a heap larger than 128 MB yet still run out while rendering 4K, so the heap
 * number alone missed them. Newer devices are judged by their app heap.
 */
internal fun isWeakDevice(context: Context): Boolean {
    if (android.os.Build.VERSION.SDK_INT <= android.os.Build.VERSION_CODES.P) return true
    // TV boxes and TV sets have weak CPUs/GPUs even when they report plenty of RAM, so the RAM
    // check alone kept classing cheap boxes (e.g. the Xiaomi box) as fast and giving them the heavy
    // path. Any television gets the light path; phones have a touchscreen, so they are untouched.
    val pm = context.packageManager
    val ui = context.getSystemService(Context.UI_MODE_SERVICE) as? android.app.UiModeManager
    val isTv = ui?.currentModeType == android.content.res.Configuration.UI_MODE_TYPE_TELEVISION ||
        pm.hasSystemFeature(android.content.pm.PackageManager.FEATURE_LEANBACK) ||
        !pm.hasSystemFeature(android.content.pm.PackageManager.FEATURE_TOUCHSCREEN)
    if (isTv) return true
    val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? android.app.ActivityManager ?: return false
    return am.isLowRamDevice || am.memoryClass <= 192
}

class WatchHubApp : Application(), coil.ImageLoaderFactory {
    /**
     * One shared image loader for the whole app, sized to the device. Weak TV boxes crashed when fast
     * scrolling loaded many full-quality posters at once: there we use a small memory cache and RGB_565
     * (half the memory per image). Phones and fast TVs get a large cache and full-quality images, so
     * scrolling stays fast and sharp — the speed you liked stays, the crash on weak devices goes.
     */
    override fun newImageLoader(): coil.ImageLoader {
        val weak = isWeakDevice(this)
        return coil.ImageLoader.Builder(this)
            .crossfade(!weak)
            .allowRgb565(weak)
            // Posters seen once stay on the phone and show at once next time, never asked again (TMDB images never change).
            .respectCacheHeaders(false)
            .diskCache {
                coil.disk.DiskCache.Builder().directory(cacheDir.resolve("image_cache"))
                    .maxSizeBytes(if (weak) 150L * 1024 * 1024 else 300L * 1024 * 1024).build()
            }
            .memoryCache {
                coil.memory.MemoryCache.Builder(this)
                    .maxSizePercent(if (weak) 0.12 else 0.25)
                    .build()
            }
            .build()
    }

    lateinit var container: AppContainer
        private set

    /**
     * Frees the big in-memory caches only when the device is genuinely short on memory (weak TV boxes):
     * foreground pressure (RUNNING_LOW/CRITICAL), or, while backgrounded, when the system is about to
     * start killing apps (MODERATE/COMPLETE). We deliberately ignore the plain "went to background"
     * levels (UI_HIDDEN/BACKGROUND) so a phone keeps its caches and resumes instantly — that is the
     * whole point: fast devices stay fast, weak devices stay alive.
     */
    private val memoryCallbacks = object : android.content.ComponentCallbacks2 {
        override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {}
        override fun onLowMemory() { com.alyoushw.watchhub.data.MemoryTrim.release() }
        override fun onTrimMemory(level: Int) {
            val pressure = level == android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW ||
                level == android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL ||
                level == android.content.ComponentCallbacks2.TRIM_MEMORY_MODERATE ||
                level == android.content.ComponentCallbacks2.TRIM_MEMORY_COMPLETE
            if (pressure) com.alyoushw.watchhub.data.MemoryTrim.release()
        }
    }

    /**
     * Android gives the app a fixed amount of memory, and it crashes when that is full (it does not warn the app first).
     * Every few seconds: past 70% used, the big caches (IPTV lists, posters in memory) are emptied; they reload from disk.
     */
    private fun startHeapGuard() {
        Thread({
            val rt = Runtime.getRuntime()
            while (true) {
                try { Thread.sleep(5_000) } catch (_: InterruptedException) { return@Thread }
                runCatching { noteThreads() }
                val used = rt.totalMemory() - rt.freeMemory()
                if (used > rt.maxMemory() * 0.7) {
                    com.alyoushw.watchhub.data.MemoryTrim.release()
                    runCatching { coil.Coil.imageLoader(this).memoryCache?.clear() }
                    System.gc()
                }
            }
        }, "heap-guard").apply { isDaemon = true; priority = Thread.MIN_PRIORITY }.start()
    }

    // The crash handler is installed as early as possible — before any init below — so a crash at
    // startup is still written and sent. (A crash before this point can't be caught by the app.)
    override fun attachBaseContext(base: android.content.Context) {
        super.attachBaseContext(base)
        runCatching { installCrashReporter() }
    }

    override fun onCreate() {
        super.onCreate()
        // Woken by the early start-up message (car box), before the device is unlocked: the app's files cannot be read
        // yet, so everything waits for the unlock (a moment later on a box with no lock screen).
        val um = getSystemService(android.os.UserManager::class.java)
        if (um != null && !um.isUserUnlocked) {
            runCatching {
                registerReceiver(object : android.content.BroadcastReceiver() {
                    override fun onReceive(c: android.content.Context, i: android.content.Intent) {
                        runCatching { unregisterReceiver(this) }
                        startUnlocked()
                    }
                }, android.content.IntentFilter(android.content.Intent.ACTION_USER_UNLOCKED))
            }
            return
        }
        startUnlocked()
    }

    private var unlockedStarted = false

    /** The app's real start, once the device is unlocked (at once, normally). */
    fun startUnlocked() {
        if (unlockedStarted) return
        unlockedStarted = true
        // Last run's crash goes to the site (once), so it can be fixed without asking for a screenshot.
        // Any link is removed first in case it carried an Xtream user/password.
        Thread { runCatching { uploadLastCrash() } }.start()
        com.alyoushw.watchhub.data.Net.initOfflineCache(this)
        // The clips and summaries found for matches are kept on the device from the start (before any match page opens).
        com.alyoushw.watchhub.data.MatchVideoStore.init(this)
        com.alyoushw.watchhub.data.ArabicTranslator.init(this)
        // The slim build has no torrents or translation: free what they left on the phone (torrent pieces, language packs,
        // the trial goal recordings), once and quietly.
        Thread {
            runCatching {
                File(filesDir, "source-torrents").deleteRecursively()
                File(filesDir, "goal-clips").deleteRecursively()
                cacheDir.listFiles { f -> f.name.startsWith("rec-") }?.forEach { it.deleteRecursively() }
                listOf(filesDir, noBackupFilesDir).forEach { dir ->
                    dir.listFiles { f -> f.isDirectory && (f.name.contains("mlkit", true) || f.name.contains("translate", true)) }?.forEach { it.deleteRecursively() }
                }
            }
        }.start()
        Thread { runCatching { java.io.File(cacheDir, "fouru-v1").deleteRecursively() } }.start()
        container = AppContainer(this)
        registerComponentCallbacks(memoryCallbacks)
        startHeapGuard()
        // Heavy getting-ready (big lists, the screen receiver) only once the app is really opened.
        registerActivityLifecycleCallbacks(AppVisible.Callbacks(
            onFirst = {
                container.cloud.start()
                container.warmUp(this)
                // «عرض الشاشة»: a TV or car screen that takes a phone's screen waits for it while the app runs.
                com.alyoushw.watchhub.mirror.MirrorReceiver.startIfEnabled(this)
            },
            onAway = {
                com.alyoushw.watchhub.data.MemoryTrim.release()
                runCatching { coil.Coil.imageLoader(this).memoryCache?.clear() }
                // The account's live link sleeps too (no open connection while the app is unused).
                container.cloud.sleep()
            },
            onBack = { container.cloud.wake() },
        ))
        com.alyoushw.watchhub.player.YouTubeAutoStart.syncReceiver(this)
        com.alyoushw.watchhub.tv.WatchNextPublisher(this, container).start()
        com.alyoushw.watchhub.data.Net.watch(this)
        runCatching { container.updater.scheduleBackgroundChecks() }
        runCatching { com.alyoushw.watchhub.data.NewEpisodesWorker.schedule(this) }
        runCatching { com.alyoushw.watchhub.data.NightDownloadsWorker.schedule(this) }
        if (!BuildConfig.IS_LITE) runCatching { com.alyoushw.watchhub.data.MatchReminders.schedule(this) }
    }

    /** Writes every uncaught crash to a file and sends it to the site right away (startup crashes included). */
    private fun installCrashReporter() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            val stamp = System.currentTimeMillis()
            val text = "${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL} · Android ${android.os.Build.VERSION.RELEASE}\n" +
                (if (error is OutOfMemoryError) runCatching { threadSummary() }.getOrNull()?.let { it + "\n" } ?: "" else "") +
                error.stackTraceToString().take(6000)
            runCatching { File(filesDir, CRASH_FILE).writeText(text) }
            runCatching { postCrash(text, stamp, 8_000) }
            previous?.uncaughtException(thread, error)
        }
    }

    /**
     * Too many threads («pthread_create failed»): how many are open and which kinds hold the most, so the report shows
     * what keeps opening them. Reads the existing threads only (makes none).
     */
    private fun threadSummary(): String = threadGroups(Thread.getAllStackTraces().keys.map { it.name })

    private var lastNote = 0L

    /**
     * Too many threads or too much memory outside Java (they end in a crash with no clue in it): what holds them is kept,
     * at most once a minute, and goes with the next report of the system closing the app.
     */
    private fun noteThreads() {
        val status = runCatching { File("/proc/self/status").readText() }.getOrNull() ?: return
        val threads = Regex("Threads:\\s+(\\d+)").find(status)?.groupValues?.get(1)?.toIntOrNull() ?: return
        val native = android.os.Debug.getNativeHeapAllocatedSize() / (1024 * 1024)
        val now = System.currentTimeMillis()
        if ((threads < 250 && native < 600) || now - lastNote < 60_000) return
        lastNote = now
        val line = "قبل الإغلاق: خيوط $threads · native $native MB · " + threadSummary()
        getSharedPreferences("exits", MODE_PRIVATE).edit().putString("last_threads", line.take(600)).putLong("last_threads_at", now).apply()
    }

    /** On the next start, sends last_crash.txt to the site if it wasn't sent yet. */
    private fun uploadLastCrash() {
        // Freezes and forced closes (Android 11+) go to the site too, so they are seen without an account.
        com.alyoushw.watchhub.data.ExitReports.read(this, "site").forEach { e ->
            runCatching { sendReport(com.alyoushw.watchhub.data.CrashInfo.tagged(e.kind, e.text), e.at, 15_000) }
        }
        val f = File(filesDir, CRASH_FILE)
        if (!f.exists()) return
        if (getSharedPreferences("settings", MODE_PRIVATE).getLong("crashSentAt", 0L) == f.lastModified()) return
        postCrash(f.readText(), f.lastModified(), 15_000)
    }

    /** Posts a crash report to the site once per [stamp]; strips any link (it may carry an Xtream user/password). */
    private fun postCrash(text: String, stamp: Long, timeoutMs: Int) {
        val sp = getSharedPreferences("settings", MODE_PRIVATE)
        if (sp.getLong("crashSentAt", 0L) == stamp) return
        if (sendReport(text, stamp, timeoutMs)) sp.edit().putLong("crashSentAt", stamp).apply()
    }

    /** Posts one report to the site; true when it arrived. */
    private fun sendReport(text: String, stamp: Long, timeoutMs: Int): Boolean {
        val sp = getSharedPreferences("settings", MODE_PRIVATE)
        val safe = text.replace(Regex("https?://\\S+", RegexOption.IGNORE_CASE), "[link]").take(8000)
        val base = (sp.getString("web_url", null)?.takeIf { it.isNotBlank() }
            ?: "https://watch-hub-ddfg.onrender.com").trimEnd('/')
        val body = org.json.JSONObject()
            .put("device", "${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL} · Android ${android.os.Build.VERSION.RELEASE}")
            .put("version", com.alyoushw.watchhub.BuildConfig.VERSION_NAME)
            .put("at", stamp)
            .put("text", safe)
            .toString()
        val conn = (java.net.URL("$base/crash").openConnection() as java.net.HttpURLConnection).apply {
            requestMethod = "POST"; doOutput = true; connectTimeout = timeoutMs; readTimeout = timeoutMs
            setRequestProperty("content-type", "application/json")
        }
        try {
            conn.outputStream.use { it.write(body.toByteArray()) }
            return conn.responseCode in 200..299
        } finally {
            conn.disconnect()
        }
    }
}

/** Whether one of the app's screens is on view now (background wake-ups skip the heavy work). */
object AppVisible {
    @Volatile var started = 0
        private set

    val visible get() = started > 0

    /** Whether a screen of the app is showing; repeating network reads wait on it, so nothing polls in the background. */
    private val shown = kotlinx.coroutines.flow.MutableStateFlow(false)
    suspend fun waitShown() { if (!visible) shown.first { it } }

    /** Counts started screens; [onFirst] runs once, when the first screen shows. */
    class Callbacks(private val onFirst: () -> Unit, private val onAway: () -> Unit, private val onBack: () -> Unit = {}) : Application.ActivityLifecycleCallbacks {
        private var wentAway = false
        private var ran = false
        private val main = android.os.Handler(android.os.Looper.getMainLooper())

        /** Ten minutes in the background: the big caches go, so the rest of the phone stays light. */
        private val away = Runnable { if (!AppVisible.visible) { wentAway = true; runCatching(onAway) } }
        override fun onActivityStarted(activity: android.app.Activity) {
            AppVisible.started++
            shown.value = true
            main.removeCallbacks(away)
            if (!ran) {
                ran = true
                runCatching(onFirst)
            } else if (wentAway) {
                wentAway = false
                runCatching(onBack)
            }
        }
        override fun onActivityStopped(activity: android.app.Activity) {
            AppVisible.started = (AppVisible.started - 1).coerceAtLeast(0)
            if (AppVisible.started == 0) {
                shown.value = false
                main.removeCallbacks(away)
                main.postDelayed(away, 10 * 60_000L)
            }
        }
        override fun onActivityCreated(activity: android.app.Activity, savedInstanceState: android.os.Bundle?) {}
        override fun onActivityResumed(activity: android.app.Activity) {}
        override fun onActivityPaused(activity: android.app.Activity) {}
        override fun onActivitySaveInstanceState(activity: android.app.Activity, outState: android.os.Bundle) {}
        override fun onActivityDestroyed(activity: android.app.Activity) {}
    }
}

/** «خيوط: 412 · OkHttp 180 · ExoPlayer 60 …»: thread names without their numbers, the biggest groups first. */
internal fun threadGroups(names: List<String>): String {
    val groups = names.map { n -> n.replace(Regex("[-_ #:]*\\d+"), "").trim().ifEmpty { "?" }.take(40) }
        .groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.take(8)
    return "خيوط: ${names.size} · " + groups.joinToString(" · ") { "${it.key} ${it.value}" }
}
