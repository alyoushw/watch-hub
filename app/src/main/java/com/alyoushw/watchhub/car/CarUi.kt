package com.alyoushw.watchhub.car

import android.annotation.SuppressLint
import android.graphics.Rect
import android.view.KeyEvent
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.annotation.OptIn
import androidx.car.app.CarContext
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.ui.focus.focusRequester
import com.alyoushw.watchhub.ui.focusFrame
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.alyoushw.watchhub.AppContainer
import com.alyoushw.watchhub.data.Net
import com.alyoushw.watchhub.data.WatchEntry
import com.alyoushw.watchhub.data.XtreamAccount
import com.alyoushw.watchhub.data.XtreamApi
import com.alyoushw.watchhub.data.XtreamCategory
import com.alyoushw.watchhub.data.XtreamItem
import com.alyoushw.watchhub.data.XtreamKind
import com.alyoushw.watchhub.data.XtreamSeries
import com.alyoushw.watchhub.data.playerRenderers
import com.alyoushw.watchhub.player.PlayerIcons
import com.alyoushw.watchhub.ui.accentColor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// ---------------------------------------------------------------------------------------------
// State
// ---------------------------------------------------------------------------------------------

enum class CarTab(val label: String) { HOME("الرئيسية"), CHANNELS("القنوات"), SEARCH("بحث"), YOUTUBE("يوتيوب"), PHONE("الجوال"), APP("التطبيق") }

/** A page opened over a tab. */
sealed interface CarPage
class CarSeriesPage(val account: XtreamAccount, val seriesId: String, val name: String, val cover: String?) : CarPage
object CarPlayerPage : CarPage
/** All the films or all the series of my subscriptions, by category; the chosen account and category stay when coming back. */
class CarBrowsePage(val kind: XtreamKind) : CarPage {
    val accountId = mutableStateOf<String?>(null)
    val categoryId = mutableStateOf<String?>(null)
}

/** Everything the car's screen shows, kept while the car app runs (the drawing comes and goes with the screen). */
@OptIn(UnstableApi::class)
class CarUiState(
    private val ctx: CarContext,
    private val scope: CoroutineScope,
    private val containerOf: () -> AppContainer,
    /** The car's keyboard together with the phone's (a reply box in a notification): start text, hint, where the text goes. */
    private val openKeyboard: (String, String, (String) -> Unit) -> Unit,
) {
    val container get() = containerOf()
    /** The full car version (side build): the phone's whole interface is the car screen's home. */
    val full = com.alyoushw.watchhub.BuildConfig.AUTO_FULL
    val homeTab = if (full) CarTab.APP else CarTab.HOME
    val tab = mutableStateOf(homeTab)
    /** The phone's interface is what the car's touches reach now (no car page or video over it). */
    fun phoneOn(): Boolean = tab.value == CarTab.APP && stack.isEmpty()
    val stack = mutableStateListOf<CarPage>()
    val visible = mutableStateOf<Rect?>(null)
    var lastTouch = 0f to 0f

    fun accounts(): List<XtreamAccount> = container.settings.xtreamAccounts.value.filter { it.isComplete }

    fun open(page: CarPage) { stack.add(page) }
    fun select(t: CarTab) { if (stack.lastOrNull() == CarPlayerPage) stopPlayer(); stack.clear(); tab.value = t }
    fun goHome() = select(homeTab)

    /** One step back; false when there is nowhere to go back to (the car app closes). */
    fun back(): Boolean {
        keys.value?.let { it.onCancel(); return true }
        if (toolSettings.value) { toolSettings.value = false; return true }
        // A dialog or menu of the phone's interface closes first; then its own pages go back, as on the phone.
        if (stack.isEmpty() && backToTopWindow()) return true
        if (tab.value == CarTab.APP && stack.isEmpty() && phoneMade && phone.onBackPressedDispatcher.hasEnabledCallbacks()) {
            phone.onBackPressedDispatcher.onBackPressed(); return true
        }
        val top = stack.lastOrNull()
        if (top == CarPlayerPage) { if (fitPanel.value) { fitPanel.value = false; return true }; if (panel.value != null) { panel.value = null; return true }; stopPlayer(); stack.removeAt(stack.lastIndex); return true }
        if (top != null) { stack.removeAt(stack.lastIndex); return true }
        if (tab.value == CarTab.YOUTUBE && fitPanel.value) { fitPanel.value = false; return true }
        if (tab.value == CarTab.YOUTUBE) { youtubeBack?.invoke()?.let { if (it) return true } }
        if (tab.value == CarTab.PHONE && mirrorFull.value) { mirrorFull.value = false; return true }
        if (tab.value != homeTab) { tab.value = homeTab; return true }
        return false
    }

    var youtubeBack: (() -> Boolean)? = null
    /** What the phone's interface needs from an activity, made when «التطبيق» first opens. */
    private var phoneMade = false
    internal val phone: CarPhoneOwner by lazy { phoneMade = true; CarPhoneOwner() }
    fun releasePhone() { if (phoneMade) phone.release() }
    /** YouTube's home page (from the buttons over a full-screen video). */
    var youtubeHome: (() -> Unit)? = null

    /** A text box tapped in a web page (YouTube, Google's sign-in): the car's / phone's keyboard types into it. */
    fun typeInPage(start: String, hint: String, onText: (String) -> Unit) = openKeyboard(start, hint, onText)
    /** Watch Hub's keyboard on the car screen, while it is open. */
    internal val keys = mutableStateOf<CarKeysRequest?>(null)
    /** The car's keyboard was closed without typing (set by the page that opened it). */
    var keyboardClosed: (() -> Unit)? = null
    /** The phone's screen over the whole car screen (no side rail). */
    val mirrorFull = mutableStateOf(false)
    /** YouTube's own full-screen video, drawn over everything while it is on. */
    val ytFull = mutableStateOf<android.view.View?>(null)
    var ytFullDone: WebChromeClient.CustomViewCallback? = null
    /** The floating tools and their settings (on every page), with YouTube's full screen and the seeking choices. */
    val tools = CarTools(ctx.getSharedPreferences("youtube", android.content.Context.MODE_PRIVATE))
    val toolSettings = mutableStateOf(false)
    /** YouTube's TV look shows its buttons in a band beside the picture: the tools lie across its free middle. */
    val ytBand = mutableStateOf(false)
    /** The last touch anywhere on the screen: it brings hidden tools back. */
    val touchAt = mutableLongStateOf(0L)
    /** The tools' bar on the screen (a swipe never starts on it) and its move handle (a swipe from it moves the bar). */
    var toolArea: android.graphics.RectF? = null
    /** The tools' own window, above the phone interface's windows, is shown on the car screen. */
    @Volatile var toolsOver = false

    /** A touch at ([x], [y]) belongs to the tools drawn above the phone's windows (or their settings open there). */
    fun onToolsOver(x: Float, y: Float): Boolean = toolsOver && CarWindows.open.intValue > 0 &&
        (toolSettings.value || toolArea?.contains(x, y) == true)
    var grab: android.graphics.RectF? = null
    /** An open panel that takes the car's swipes, while it is shown. */
    var modal: Pair<android.graphics.RectF, (Float) -> Unit>? = null
    var modalKey: Any? = null
    /** The tools' and panels' buttons a car tap presses straight away (see carHit). */
    internal val pressAreas = HashMap<Any, CarPress>()
    /** What a car tap at (x, y) does without going through the screen: null when nothing takes it there. */
    /** A video is on the screen: the player, or YouTube (its page or its full screen). */
    fun onVideo(): Boolean = stack.lastOrNull() == CarPlayerPage || (stack.isEmpty() && tab.value == CarTab.YOUTUBE)
    internal fun hitAt(x: Float, y: Float): CarPress? = hitPick(pressAreas.values, x, y)
    /** YouTube's picture shape and zoom (one choice for every video), here so its panel can show over a full-screen video. */
    private val ytPrefs get() = ctx.getSharedPreferences("youtube", android.content.Context.MODE_PRIVATE)
    val ytFit = mutableStateOf(VideoFit.decode(runCatching { ytPrefs.getString("car_fit", null) }.getOrNull()))
    fun setYtFit(f: VideoFit) { ytFit.value = f; runCatching { ytPrefs.edit().putString("car_fit", f.encode()).apply() } }
    /** The last touch on the YouTube page or its full-screen video: it brings hidden buttons back. */
    val ytTouch = mutableLongStateOf(0L)

    // --- Search (the home search and YouTube's, each with its last searches) ---
    private val searchPrefs get() = ctx.getSharedPreferences("car_search", android.content.Context.MODE_PRIVATE)
    val recentHome = mutableStateOf(readRecent("home"))
    val recentYt = mutableStateOf(readRecent("yt"))
    private fun readRecent(k: String): List<String> =
        runCatching { searchPrefs.getString(k, null)?.split('\n')?.filter { it.isNotBlank() } }.getOrNull().orEmpty()
    private fun addRecent(k: String, text: String, into: androidx.compose.runtime.MutableState<List<String>>) {
        val list = recentList(into.value, text)
        into.value = list
        runCatching { searchPrefs.edit().putString(k, list.joinToString("\n")).apply() }
    }

    /** A YouTube search waiting for the YouTube page to open it. */
    val ytSearch = mutableStateOf<String?>(null)
    val ytQuery = mutableStateOf("")
    /** The YouTube page's area on the screen: a drag starts there (the car reports drags without a place). */
    var dragArea: android.graphics.RectF? = null
    /** A quick swipe from the car, for the YouTube page. */
    var fling: ((Float, Float) -> Unit)? = null
    /** Side lists (categories) a swipe can move too, when the last touch was on them; each with its quick-swipe scroll. */
    val dragSides = mutableMapOf<Any, Pair<android.graphics.RectF, (Float) -> Unit>>()
    /** The side list the swipes move now (the one last touched); null: the page's main list. */
    val activeSide = mutableStateOf<Any?>(null)
    /** Where the last swipe started. */
    var dragFrom: Pair<Float, Float>? = null

    /** A tap from the car at [x], [y]: the list it lands on takes the swipes from now on (even when it picks a category). */
    fun touched(x: Float, y: Float) {
        lastTouch = x to y
        if (modal != null || toolArea?.contains(x, y) == true) return
        val side = dragSides.entries.firstOrNull { it.value.first.contains(x, y) }?.key
        if (side != null) activeSide.value = side
        else if (dragArea?.contains(x, y) == true) activeSide.value = null
    }

    /** Where a swipe starts: an open panel; the tools' move handle; else the list that takes the swipes (where the finger was on it, or its middle). */
    fun dragStart(): Pair<Float, Float> {
        val t = lastTouch
        modal?.first?.let { m -> return if (m.contains(t.first, t.second)) t else m.centerX() to m.centerY() }
        if (grab?.contains(t.first, t.second) == true) return t
        val area = activeSide.value?.let { dragSides[it]?.first } ?: dragArea ?: return t
        val onTools = toolArea?.contains(t.first, t.second) == true
        return if (!onTools && area.contains(t.first, t.second)) t else area.centerX() to area.centerY()
    }

    /** A quick swipe keeps moving the same list (none for the tools' bar). */
    fun flingNow(vx: Float, vy: Float) {
        modal?.let { it.second(-vy * 0.35f); return }
        val p = dragFrom
        if (p != null && grab?.contains(p.first, p.second) == true) return
        val side = activeSide.value?.let { dragSides[it] }
        if (side != null) side.second(-vy * 0.35f) else fling?.invoke(vx, vy)
    }

    fun searchHome() = openKeyboard(query.value, "مسلسل، فيلم أو قناة") { search(it) }
    fun searchYouTube() = openKeyboard(ytQuery.value, "ابحث في يوتيوب") { youTubeSearch(it) }
    /** The car's search button: YouTube's search on the YouTube page, else the home search. */
    fun openSearch() = if (tab.value == CarTab.YOUTUBE && stack.isEmpty()) searchYouTube() else searchHome()

    fun youTubeSearch(text: String) {
        val t = text.trim()
        if (t.isEmpty()) return
        addRecent("yt", t, recentYt)
        ytQuery.value = t
        if (stack.lastOrNull() == CarPlayerPage) stopPlayer()
        stack.clear()
        tab.value = CarTab.YOUTUBE
        ytSearch.value = t
    }

    val query = mutableStateOf("")
    val hits = mutableStateOf<List<CarHit>?>(emptyList())
    /** Animeify's anime and anime films for the same search. */
    val animeHits = mutableStateOf<List<com.alyoushw.watchhub.data.AnimeifyTitle>>(emptyList())
    private var searchJob: Job? = null
    private var animeSearchJob: Job? = null

    fun search(text: String) {
        query.value = text
        tab.value = CarTab.SEARCH
        stack.clear()
        searchJob?.cancel()
        animeSearchJob?.cancel()
        animeHits.value = emptyList()
        if (text.isBlank()) { hits.value = emptyList(); return }
        addRecent("home", text.trim(), recentHome)
        hits.value = null
        animeSearchJob = scope.launch {
            val t = text.trim()
            val series = try { container.animeify.search(t, false) } catch (c: CancellationException) { throw c } catch (_: Exception) { emptyList() }
            val films = try { container.animeify.search(t, true) } catch (c: CancellationException) { throw c } catch (_: Exception) { emptyList() }
            animeHits.value = (series + films).distinctBy { it.id }.take(30)
        }
        searchJob = scope.launch {
            val q = XtreamApi.normalizeTitle(text)
            hits.value = try {
                withContext(Dispatchers.Default) {
                    val out = ArrayList<CarHit>()
                    for (kind in listOf(XtreamKind.SERIES, XtreamKind.MOVIE, XtreamKind.LIVE)) for (a in accounts()) {
                        if (out.size >= 60) break
                        val all = try { container.xtream.all(kind, a) } catch (c: CancellationException) { throw c } catch (_: Exception) { continue }
                        searchIndexes(CarSearchScreen.normalized(a, kind, all), q, 60 - out.size).forEach { out += CarHit(all[it], a) }
                    }
                    out
                }
            } catch (c: CancellationException) { throw c } catch (_: Exception) { emptyList() }
        }
    }

    // --- Player ---
    private var player: ExoPlayer? = null
    val queue = mutableStateListOf<CarItem>()
    val index = mutableIntStateOf(0)
    private var urlIndex = 0
    val message = mutableStateOf<String?>(null)
    val playing = mutableStateOf(false)
    val buffering = mutableStateOf(false)
    val position = mutableLongStateOf(0L)
    val duration = mutableLongStateOf(0L)
    /** How the picture fills the screen, kept for each channel, film and series. */
    val fit = mutableStateOf(VideoFit())
    val fitPanel = mutableStateOf(false)
    private val fitPrefs get() = ctx.getSharedPreferences("car_fit", android.content.Context.MODE_PRIVATE)
    private fun fitKey(): String? = current()?.entry?.let { e -> e.seriesId?.let { "s:${e.accountId}:$it" } ?: e.key }
    fun setFit(f: VideoFit) {
        fit.value = f
        fitKey()?.let { k -> runCatching { fitPrefs.edit().putString(k, f.encode()).apply() } }
    }
    val panel = mutableStateOf<Int?>(null)
    val tracksVersion = mutableIntStateOf(0)
    private var ticker: Job? = null

    // --- A dropped connection (driving: the phone's network changes often) comes back, as on the phone's player ---
    private val RetryDelays = longArrayOf(1_500, 3_000, 6_000, 10_000)
    private var retries = 0
    private var earlyEnds = 0
    private var reResolved = false
    private var retryJob: Job? = null
    private var netJob: Job? = null

    private fun playerFailed(p: ExoPlayer, error: PlaybackException) {
        if (nextAnimeServer()) return
        val item = current() ?: return
        val at = if (item.entry.isLive) 0L else p.currentPosition.coerceAtLeast(0)
        // The same link again a few times, waiting a little longer each time.
        if (retries < RetryDelays.size) {
            val wait = RetryDelays[retries]
            retries++
            message.value = "انقطع الاتصال، نعيد المحاولة…"
            retryLater(wait, at)
            return
        }
        retries = 0
        // The next link of this channel / video.
        if (urlIndex + 1 < item.urls.size) { urlIndex++; restartAt(at); return }
        // From a source: its link may have expired; found again once.
        if ((item.entry.sourceRef != null || item.entry.fourURef != null) && !reResolved) {
            reResolved = true
            save()
            val i = index.intValue
            if (queue.getOrNull(i)?.entry?.key == item.entry.key) queue[i] = CarItem(emptyList(), item.entry)
            urlIndex = 0
            start(resume = true)
            return
        }
        // The real reason (the server's answer, a timeout), so it can be reported.
        val code = (error.cause as? androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException)?.responseCode
        val detail = code?.let { "رد السيرفر $it" } ?: error.errorCodeName
        message.value = "تعذّر التشغيل ($detail)، جرّب بعد شوي"
        buffering.value = false
    }

    // --- A picture that stops while the sound goes on (a heavy live match): the video is started again, then the next link ---
    private var lastFrames = -1
    private var stillSince = 0L
    private var pictureFixes = 0

    /** Once a second while playing: no new picture for 4 s while the sound plays means the picture is stuck. */
    private fun checkPicture(p: ExoPlayer) {
        // (read through its lock: the counts are kept on the player's own thread)
        val frames = p.videoDecoderCounters?.let { it.ensureUpdated(); it.renderedOutputBufferCount }
        if (!p.isPlaying || p.videoFormat == null || frames == null) { lastFrames = -1; stillSince = 0L; return }
        val now = System.currentTimeMillis()
        if (frames != lastFrames) { lastFrames = frames; stillSince = 0L; return }
        if (stillSince == 0L) { stillSince = now; return }
        if (now - stillSince < 4_000) return
        stillSince = 0L; lastFrames = -1
        val item = current() ?: return
        val at = if (item.entry.isLive) 0L else p.currentPosition.coerceAtLeast(0)
        pictureFixes++
        message.value = "الصورة علقت، نعيد تشغيلها…"
        // First the same link again (a fresh start of the picture), then the channel's other link (the lighter one).
        if (pictureFixes >= 2 && urlIndex + 1 < item.urls.size) { urlIndex++; pictureFixes = 0 }
        restartAt(at)
    }

    private fun retryLater(wait: Long, at: Long) {
        val key = current()?.entry?.key
        retryJob?.cancel()
        retryJob = scope.launch {
            delay(wait)
            if (current()?.entry?.key == key && stack.lastOrNull() == CarPlayerPage) restartAt(at)
        }
    }

    /** The playing item again from [at] (its anime server or source link found again when it has none). */
    private fun restartAt(at: Long) {
        val item = current() ?: return
        if (item.entry.animeRef != null) { animeAt = at; start(resume = false); return }
        val url = item.urls.getOrNull(urlIndex) ?: run { start(resume = true); return }
        val p = player()
        // A channel starts where it is live now (as on the phone), a film from its spot.
        if (at > 0) p.setMediaItem(mediaOf(item, url), at) else p.setMediaItem(mediaOf(item, url))
        p.prepare()
        p.playWhenReady = true
    }

    fun player(): ExoPlayer = player ?: ExoPlayer.Builder(ctx, playerRenderers(ctx))
        .setMediaSourceFactory(DefaultMediaSourceFactory(DefaultDataSource.Factory(ctx, http)))
        .setSeekBackIncrementMs(10_000).setSeekForwardIncrementMs(10_000)
        .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
        .build().also { p ->
            p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().setPreferredAudioLanguages("ar").setPreferredTextLanguages("ar").build()
            applyQuality(p)
            p.setPlaybackSpeed(speed.floatValue)
            p.addListener(object : Player.Listener {
                override fun onPlaybackStateChanged(state: Int) {
                    buffering.value = state == Player.STATE_BUFFERING
                    if (state == Player.STATE_READY) { message.value = null; retries = 0; duration.longValue = p.duration.coerceAtLeast(0) }
                    if (state == Player.STATE_ENDED && current()?.entry?.isLive != true) {
                        // A server that closes the stream in the middle of a film is a drop, not the end: on from the same spot.
                        val dur = p.duration; val pos = p.currentPosition
                        if (dur > 0 && pos in 1 until (dur - 90_000) && earlyEnds < 4) {
                            earlyEnds++
                            message.value = "انقطع السيرفر في نص الفيلم، نكمل من نفس المكان…"
                            retryLater(1500L * earlyEnds, pos)
                            return
                        }
                        save()
                        // The sleep timer «at the end of this episode»: stop here.
                        if (sleepEnd.value) { cancelSleep(); return }
                        if (index.intValue < queue.lastIndex) openAt(index.intValue + 1)
                    }
                }
                override fun onIsPlayingChanged(isPlaying: Boolean) { playing.value = isPlaying; if (!isPlaying) save() }
                override fun onTracksChanged(tracks: androidx.media3.common.Tracks) { tracksVersion.intValue++ }
                override fun onVideoSizeChanged(videoSize: androidx.media3.common.VideoSize) { tracksVersion.intValue++ }
                override fun onPlayerError(error: PlaybackException) = playerFailed(p, error)
            })
            player = p
        }

    fun current(): CarItem? = queue.getOrNull(index.intValue)

    /** The player's web reader: it sends the headers the playing source's site asks for. */
    private val http = OkHttpDataSource.Factory(Net.streams)

    private fun mediaOf(item: CarItem, url: String): MediaItem {
        runCatching { http.setDefaultRequestProperties(item.headers) }
        return MediaItem.Builder().setUri(url).setMimeType(item.mime)
            .setSubtitleConfigurations(item.subs.mapIndexed { i, sub ->
                MediaItem.SubtitleConfiguration.Builder(android.net.Uri.parse(sub.url))
                    .setId(sub.id).setLabel(sub.label).setLanguage(sub.language)
                    .setSelectionFlags(if (sub.language == "ar" || i == 0 && item.subs.none { it.language == "ar" }) C.SELECTION_FLAG_DEFAULT else 0)
                    .setMimeType(if (sub.format == "srt") androidx.media3.common.MimeTypes.APPLICATION_SUBRIP else androidx.media3.common.MimeTypes.TEXT_VTT)
                    .build()
            }).build()
    }

    // --- Films and episodes from the sources (sites, 4U, TukTuk): the video's link is found when it starts, as on the phone ---
    private var sourceJob: Job? = null
    private var sourceUri: String? = null

    private fun startSource(item: CarItem, resume: Boolean) {
        val e = item.entry
        sourceJob?.cancel()
        player().stop()
        buffering.value = true
        message.value = null
        sourceJob = scope.launch {
            try {
                val got = resolveSource(item)
                if (current()?.entry?.key != e.key) return@launch
                if (got == null) { buffering.value = false; message.value = "ما لقينا هذا في المصدر، جرّب مصدراً ثانياً"; return@launch }
                val i = index.intValue
                if (queue.getOrNull(i)?.entry?.key == e.key) queue[i] = got
                urlIndex = 0
                start(resume)
            } catch (c: CancellationException) { throw c } catch (ex: Exception) {
                if (current()?.entry?.key == e.key) { buffering.value = false; message.value = ex.message ?: "تعذّر تشغيل المصدر، اختر مصدراً آخر" }
            }
        }
    }

    private suspend fun resolveSource(item: CarItem): CarItem? {
        val e = item.entry
        val ref = e.sourceRef
        if (ref == null) {
            val f = e.fourURef ?: return null
            val (url, headers) = com.alyoushw.watchhub.data.FourU.resolve(f)
            return CarItem(listOf(url), e, headers = headers)
        }
        when (ref.providerId) {
            // TukTuk: straight from the site (its in-page reader needs the phone's screen).
            "tuktuk" -> {
                val f = com.alyoushw.watchhub.data.TukTukHttp.find(ctx, ref.query) ?: return null
                return CarItem(listOf(f.variant.url), e, mimeOf(f.variant.transport) ?: androidx.media3.common.MimeTypes.VIDEO_MP4, f.variant.httpHeaders)
            }
            "fasel" -> throw IllegalStateException("فاصل يشتغل من الجوال فقط، اختر مصدراً آخر")
        }
        val repository = when (ref.providerId) {
            "moviz-time" -> container.movizTimeSources
            "topcinema" -> container.topCinemaSources
            "egybest" -> container.egyBestSources
            "lodynet" -> container.lodyNetSources
            else -> container.watchSources
        }
        val resolved = repository.resolve(ref, container.playbackEngines)
        sourceUri?.takeIf { it != resolved.uri }?.let { runCatching { container.playbackEngines.release(it) } }
        sourceUri = resolved.uri
        val subs = coroutineScope {
            resolved.source.subtitles.take(8).map { sub -> async {
                try { com.alyoushw.watchhub.data.SubtitleFiles.fetch(ctx, sub.url, sub.language, sub.label).copy(id = sub.id) }
                catch (c: CancellationException) { throw c } catch (_: Exception) { null }
            } }.awaitAll().filterNotNull()
        }
        return CarItem(listOf(resolved.uri), e, mimeOf(resolved.variant.transport), resolved.variant.httpHeaders, subs)
    }

    private fun mimeOf(t: com.alyoushw.watchhub.data.SourceTransport?): String? = when (t) {
        com.alyoushw.watchhub.data.SourceTransport.HLS -> androidx.media3.common.MimeTypes.APPLICATION_M3U8
        com.alyoushw.watchhub.data.SourceTransport.MP4 -> androidx.media3.common.MimeTypes.VIDEO_MP4
        com.alyoushw.watchhub.data.SourceTransport.MKV -> androidx.media3.common.MimeTypes.VIDEO_MATROSKA
        else -> null
    }

    fun play(items: List<CarItem>, at: Int) {
        if (items.isEmpty()) return
        queue.clear(); queue.addAll(items)
        if (stack.lastOrNull() != CarPlayerPage) stack.add(CarPlayerPage)
        openAt(at.coerceIn(0, items.lastIndex), force = true)
        fillQueue()
        watchMarks()
        // The phone's network changed (another tower, Wi-Fi gone): the video reconnects from the same spot.
        netJob?.cancel()
        netJob = scope.launch {
            var seen = Net.changes.value
            Net.changes.collect { n ->
                if (n == seen) return@collect
                seen = n
                delay(1_000)
                val pl = player ?: return@collect
                val item = current() ?: return@collect
                if (stack.lastOrNull() != CarPlayerPage) return@collect
                retries = 0
                restartAt(if (item.entry.isLive) 0L else pl.currentPosition.coerceAtLeast(0))
            }
        }
        ticker?.cancel()
        ticker = scope.launch {
            var n = 0
            while (true) {
                delay(1000)
                player?.let { position.longValue = it.currentPosition.coerceAtLeast(0); if (it.duration > 0) duration.longValue = it.duration; checkPicture(it) }
                if (++n % 15 == 0) save()
            }
        }
    }

    private var fillJob: Job? = null

    // --- «تخطي المقدمة», as on the phone's player: where each series' intro is, learned from the skips (shared with the phone) ---
    /** The button's words while it is offered, else null. */
    val skipLabel = mutableStateOf<String?>(null)
    private var marksJob: Job? = null
    private class IntroLearn(val series: String, val start: Long, var end: Long, val at: Long, val show: String?)
    private var introPending: IntroLearn? = null
    private val marks get() = container.marks
    private fun seriesKey(e: WatchEntry) = "${e.accountId}:${e.seriesId}"
    private fun showKey(e: WatchEntry) = e.tmdbId?.let { "tmdb:$it" }
    private fun introOf(e: WatchEntry) = marks.intro(seriesKey(e)) ?: showKey(e)?.let(marks::intro)

    /** Twice a second: offers or hides the button, and keeps what a skip taught. */
    private fun watchMarks() {
        marksJob?.cancel()
        marksJob = scope.launch {
            var lastPos = -1L
            while (true) {
                delay(500)
                val p = player
                val e = current()?.entry
                if (p == null || e == null || !e.isEpisode || e.seriesId == null || stack.lastOrNull() != CarPlayerPage) {
                    skipLabel.value = null; lastPos = -1L; continue
                }
                val pos = p.currentPosition
                val dur = p.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: continue
                val key = seriesKey(e)
                val seeked = lastPos >= 0 && kotlin.math.abs(pos - lastPos) > 3_000
                val prev = lastPos
                lastPos = pos
                val learned = introOf(e)
                // Skipped by hand in the opening minutes away from the learned intro: this show's intro moves.
                if (seeked && introPending == null && learned != null && skipLabel.value == null && prev in 0..420_000 &&
                    pos - prev in 20_000..180_000 && prev !in (learned.first - 3_000)..learned.last) {
                    marks.setIntroVaries(key, true)
                    marks.setIntro(key, prev, pos)
                }
                val varies = learned != null && marks.introVaries(key)
                skipLabel.value = when {
                    introPending != null -> null
                    learned != null && pos in (learned.first - 3_000)..(learned.last - 5_000) -> "تخطي المقدمة"
                    learned != null && varies && pos in 5_000..360_000 && pos !in learned.first..learned.last && dur > 600_000 -> "تخطي المقدمة"
                    learned == null && pos in 5_000..240_000 && dur > 600_000 -> "تخطي المقدمة +٨٥ث"
                    else -> null
                }
                // After a skip, a seek within 30 s corrects where the intro ends; then it is kept.
                introPending?.let { ip ->
                    if (seeked && pos > ip.start && pos - ip.start < 600_000) ip.end = pos
                    if (System.currentTimeMillis() - ip.at > 30_000) {
                        marks.setIntro(ip.series, ip.start, ip.end)
                        ip.show?.let { marks.setIntro(it, ip.start, ip.end) }
                        introPending = null
                    }
                }
            }
        }
    }

    fun skipIntro() {
        val p = player ?: return
        val e = current()?.entry ?: return
        val key = seriesKey(e)
        val learned = introOf(e)
        val from = p.currentPosition
        val inPattern = learned != null && from in (learned.first - 3_000)..learned.last
        if (inPattern) marks.setIntroVaries(key, false)
        val to = if (learned != null && inPattern) learned.last else from + (learned?.let { it.last - it.first }?.coerceIn(20_000, 180_000) ?: 85_000)
        p.seekTo(to)
        position.longValue = to
        skipLabel.value = null
        introPending = IntroLearn(key, if (learned != null && inPattern) learned.first else from, to, System.currentTimeMillis(), showKey(e))
    }

    /**
     * One episode was given (from the phone's interface): its season's other episodes join the queue, as on the phone's
     * player, so «الحلقة التالية» and «السابقة» work. From a site (each found when it is its turn), Animeify, or IPTV.
     */
    private fun fillQueue() {
        fillJob?.cancel()
        if (queue.size != 1) return
        val cur = queue[0]
        val e = cur.entry
        fillJob = scope.launch {
            val items: List<CarItem> = try {
                val ref = e.sourceRef
                val anime = e.animeRef
                when {
                    ref != null -> {
                        val q = ref.query
                        if (q.type != com.alyoushw.watchhub.data.MediaType.TV || q.season == null || q.episode == null) return@launch
                        val numbers = container.api.seasonEpisodes(q.tmdbId, q.season).map { it.episodeNumber }.filter { it > 0 }.distinct().sorted()
                        numbers.map { n ->
                            if (n == q.episode) cur else {
                                val nq = q.copy(episode = n)
                                CarItem(emptyList(), e.copy(
                                    key = "source:${nq.type.path}:${nq.tmdbId}:${nq.season ?: 0}:$n", itemId = "$n",
                                    subtitle = "الموسم ${nq.season} · الحلقة $n", sourceRef = ref.copy(query = nq),
                                    positionMs = 0, durationMs = 0,
                                ))
                            }
                        }
                    }
                    anime != null -> container.animeify.episodes(anime.animeId).map { ep ->
                        if (ep.number == anime.episode) cur else CarItem(emptyList(), e.copy(
                            key = "animeify:${anime.animeId}:${ep.number}", itemId = ep.number,
                            subtitle = if (anime.type == "MOVIE") "فيلم" else "الموسم ${anime.season} · الحلقة ${ep.number}",
                            animeRef = anime.copy(episode = ep.number), positionMs = 0, durationMs = 0,
                        ))
                    }
                    e.kind == WatchEntry.EPISODE -> {
                        val seriesId = e.seriesId ?: return@launch
                        val account = container.settings.xtreamAccount(e.accountId) ?: return@launch
                        val series = container.xtream.series(seriesId, account)
                        series.episodes.map { ep ->
                            CarItem(container.xtream.playUrls(ep, account), WatchEntry.episode(account, seriesId, series.name.ifBlank { e.title }, series.cover, ep))
                        }
                    }
                    else -> return@launch
                }
            } catch (c: CancellationException) { throw c } catch (_: Exception) { return@launch }
            val at = items.indexOfFirst { it.entry.key == e.key }
            // Still the same video, alone in the queue: the season around it.
            if (at < 0 || items.size < 2 || queue.size != 1 || queue[0].entry.key != e.key) return@launch
            val list = items.toMutableList().also { it[at] = queue[0] }
            queue.clear(); queue.addAll(list)
            index.intValue = at
        }
    }

    fun openAt(i: Int, force: Boolean = false) {
        if (i !in queue.indices) return
        if (!force && i == index.intValue) return
        if (!force) save()
        index.intValue = i; urlIndex = 0; message.value = null; position.longValue = 0; duration.longValue = 0
        if (force) animeFor = null
        retries = 0; earlyEnds = 0; reResolved = false; retryJob?.cancel()
        introPending = null; skipLabel.value = null
        pictureFixes = 0; lastFrames = -1; stillSince = 0L
        fit.value = VideoFit.decode(fitKey()?.let { k -> runCatching { fitPrefs.getString(k, null) }.getOrNull() })
        start(resume = true)
    }

    private fun start(resume: Boolean) {
        val item = current() ?: return
        if (item.entry.animeRef != null) { startAnime(item, resume); return }
        if (item.urls.isEmpty() && (item.entry.sourceRef != null || item.entry.fourURef != null)) { startSource(item, resume); return }
        val url = item.urls.getOrNull(urlIndex) ?: run { message.value = "ما فيه رابط لهذا"; return }
        val e = item.entry
        val saved = container.history.get(e.key)
        val from = if (resume && !e.isLive && saved != null && !saved.finished && saved.positionMs > 10_000) saved.positionMs else 0L
        val p = player()
        if (from > 0) p.setMediaItem(mediaOf(item, url), from) else p.setMediaItem(mediaOf(item, url))
        p.prepare()
        p.playWhenReady = true
    }

    // --- Animeify: the episode's link is fetched when it starts (links expire), trying its servers in turn ---
    private var animeJob: Job? = null
    private var animeServers: List<com.alyoushw.watchhub.data.AnimeifyServer>? = null
    private var animeFor: String? = null
    private var animeIndex = 0
    private var animeAt = 0L

    private fun startAnime(item: CarItem, resume: Boolean) {
        val e = item.entry
        val ref = e.animeRef ?: return
        val saved = container.history.get(e.key)
        val from = when {
            !resume -> animeAt
            saved != null && !saved.finished && saved.positionMs > 10_000 -> saved.positionMs
            else -> 0L
        }
        if (animeFor != e.key) { animeFor = e.key; animeServers = null; animeIndex = 0 }
        animeJob?.cancel()
        // Downloaded on the phone: played from there.
        container.downloads.localUrl(e.key)?.let { local ->
            val p = player(); p.setMediaItem(MediaItem.fromUri(local), from); p.prepare(); p.playWhenReady = true
            return
        }
        player().stop()
        buffering.value = true
        message.value = null
        animeJob = scope.launch {
            try {
                val list = animeServers ?: animeServerOrder(container.animeify.servers(ref.copy(server = ""))).also { animeServers = it }
                while (animeIndex < list.size) {
                    val url = try { container.animeify.resolveServer(list[animeIndex]) }
                        catch (c: CancellationException) { throw c } catch (_: Exception) { null }
                    if (current()?.entry?.key != e.key) return@launch
                    if (url != null) {
                        val p = player(); p.setMediaItem(MediaItem.fromUri(url), from); p.prepare(); p.playWhenReady = true
                        return@launch
                    }
                    animeIndex++
                }
                buffering.value = false
                message.value = if (list.isEmpty()) "ما فيه سيرفرات لهذي الحلقة للحين" else "ما اشتغل أي سيرفر لهذي الحلقة، جرّب بعد شوي"
            } catch (c: CancellationException) { throw c } catch (_: Exception) {
                if (current()?.entry?.key == e.key) { buffering.value = false; message.value = "تعذّر جلب الحلقة، تأكد من النت" }
            }
        }
    }

    /** The anime server playing failed: the next one, from the same spot. */
    private fun nextAnimeServer(): Boolean {
        val list = animeServers ?: return false
        if (current()?.entry?.animeRef == null || animeIndex >= list.lastIndex) return false
        animeIndex++
        animeAt = player?.currentPosition?.coerceAtLeast(0) ?: 0L
        start(resume = false)
        return true
    }

    fun toggle() { player?.let { if (it.playbackState == Player.STATE_ENDED || it.playbackState == Player.STATE_IDLE) start(false) else it.playWhenReady = !it.playWhenReady } }
    fun seekBy(ms: Long) { player?.let { it.seekTo((it.currentPosition + ms).coerceAtLeast(0)); position.longValue = it.currentPosition } }
    fun seekTo(ms: Long) { player?.seekTo(ms); position.longValue = ms }
    /** Where the video is now and how long it is (0 when not known yet). */
    fun positionNow(): Long = player?.currentPosition?.coerceAtLeast(0) ?: position.longValue
    fun durationNow(): Long = player?.duration?.takeIf { it != C.TIME_UNSET && it > 0 } ?: duration.longValue

    fun save() {
        val p = player ?: return
        val e = current()?.entry ?: return
        if (e.isLive) { container.history.save(e); return }
        val dur = p.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: return
        container.history.save(e.copy(positionMs = p.currentPosition.coerceAtLeast(0), durationMs = dur))
    }

    fun stopPlayer() {
        save()
        ticker?.cancel()
        retryJob?.cancel()
        netJob?.cancel()
        marksJob?.cancel(); skipLabel.value = null
        animeJob?.cancel()
        sourceJob?.cancel()
        sourceUri?.let { runCatching { container.playbackEngines.release(it) } }
        sourceUri = null
        panel.value = null
        fitPanel.value = false
        locked.value = false
        cancelSleep()
        player?.stop()
        player?.clearMediaItems()
    }

    fun tracks(type: Int): List<CarTrack> = player?.let { carTracks(it, type) } ?: emptyList()

    fun pickTrack(type: Int, t: CarTrack?) {
        val p = player ?: return
        p.trackSelectionParameters = if (t == null) p.trackSelectionParameters.buildUpon().setTrackTypeDisabled(type, true).build()
        else p.trackSelectionParameters.buildUpon().setTrackTypeDisabled(type, false)
            .setOverrideForType(TrackSelectionOverride(t.group.mediaTrackGroup, t.index)).build()
        panel.value = null
    }

    /** The chosen quality as the highest picture the player takes (automatic: no limit). */
    fun applyQuality(p: ExoPlayer? = player) {
        p ?: return
        val q = tools.quality.intValue
        runCatching {
            p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().apply {
                if (q > 0) setMaxVideoSize(Int.MAX_VALUE, q) else clearVideoSizeConstraints()
            }.build()
        }
    }

    // --- The player's lists, as on the phone: quality, speed, sleep timer, details, lock ---

    /** The qualities of this video, highest first (one per height). */
    fun videoTracks(): List<CarTrack> {
        val p = player ?: return emptyList()
        val out = ArrayList<CarTrack>()
        for (g in p.currentTracks.groups) {
            if (g.type != C.TRACK_TYPE_VIDEO) continue
            for (i in 0 until g.length) {
                if (!g.isTrackSupported(i)) continue
                val f = g.getTrackFormat(i)
                if (f.height <= 0) continue
                out += CarTrack(heightLabel(f.width, f.height), g.isTrackSelected(i), g, i)
            }
        }
        return out.sortedByDescending { it.group.getTrackFormat(it.index).height }.distinctBy { it.label }
    }

    /** No quality chosen for this video: the player picks (within the settings' quality). */
    fun videoAuto(): Boolean = player?.trackSelectionParameters?.overrides?.keys?.none { it.type == C.TRACK_TYPE_VIDEO } ?: true

    fun pickVideo(t: CarTrack?) {
        val p = player ?: return
        runCatching {
            p.trackSelectionParameters = if (t == null) p.trackSelectionParameters.buildUpon().clearOverridesOfType(C.TRACK_TYPE_VIDEO).build()
            else p.trackSelectionParameters.buildUpon().setOverrideForType(TrackSelectionOverride(t.group.mediaTrackGroup, t.index)).build()
        }
        panel.value = null
    }

    val speed = mutableFloatStateOf(1f)
    fun setSpeed(v: Float) { speed.floatValue = v; runCatching { player?.setPlaybackSpeed(v) }; panel.value = null }

    /** The sleep timer: when it stops (0: off), or at the end of this episode. */
    val sleepAt = mutableLongStateOf(0L)
    val sleepEnd = mutableStateOf(false)
    private var sleepJob: Job? = null
    fun setSleep(minutes: Int) {
        cancelSleep()
        if (minutes < 0) sleepEnd.value = true
        else if (minutes > 0) {
            sleepAt.longValue = System.currentTimeMillis() + minutes * 60_000L
            sleepJob = scope.launch {
                delay(minutes * 60_000L)
                player?.playWhenReady = false
                save()
                sleepAt.longValue = 0L
            }
        }
        panel.value = null
    }
    fun cancelSleep() { sleepJob?.cancel(); sleepJob = null; sleepAt.longValue = 0L; sleepEnd.value = false }

    /** The screen is locked against touches (the car's buttons and the steering wheel still work). */
    val locked = mutableStateOf(false)

    /** What is playing now: its picture and sound, for the details and the badges under the timeline. */
    fun videoFormat(): androidx.media3.common.Format? = player?.videoFormat
    fun audioFormat(): androidx.media3.common.Format? = player?.audioFormat

    fun textOff(): Boolean = player?.trackSelectionParameters?.disabledTrackTypes?.contains(C.TRACK_TYPE_TEXT) == true

    fun release() {
        save()
        ticker?.cancel()
        retryJob?.cancel()
        netJob?.cancel()
        marksJob?.cancel()
        player?.release()
        player = null
    }

    /** Plays a history entry: a series as a queue from that episode (the next one if it was finished). */
    fun playEntry(e: WatchEntry) {
        // An anime episode: its anime's episodes as a queue, from that one (the next one if it was finished).
        e.animeRef?.let { ref ->
            scope.launch {
                val t = com.alyoushw.watchhub.data.AnimeifyTitle(ref.animeId, ref.malId.takeIf { it > 0 }, e.title, ref.type, ref.season, "", e.image)
                val q = try { container.animeify.episodes(ref.animeId).map { CarItem(emptyList(), animeEntry(t, it)) } }
                    catch (c: CancellationException) { throw c } catch (_: Exception) { emptyList() }
                val at = q.indexOfFirst { it.entry.key == e.key }
                if (at < 0) play(listOf(CarItem(emptyList(), e)), 0)
                else play(q, if (e.finished && at < q.lastIndex) at + 1 else at)
            }
            return
        }
        val account = container.settings.xtreamAccount(e.accountId)
        val seriesId = e.seriesId
        if (e.kind == WatchEntry.EPISODE && seriesId != null && account != null) {
            scope.launch {
                val q = try {
                    val s = container.xtream.series(seriesId, account)
                    s.episodes.map { ep -> CarItem(container.xtream.playUrls(ep, account), WatchEntry.episode(account, seriesId, s.name, s.cover, ep).copy(tmdbId = e.tmdbId)) }
                } catch (c: CancellationException) { throw c } catch (_: Exception) { emptyList() }
                val at = q.indexOfFirst { it.entry.itemId == e.itemId }
                if (at < 0) play(listOf(CarItem(container.xtream.playUrls(e), e)), 0)
                else play(q, if (e.finished && at < q.lastIndex) at + 1 else at)
            }
        } else play(listOf(CarItem(container.xtream.playUrls(e), e)), 0)
    }

    fun openHit(h: CarHit) {
        val it0 = h.item
        when (it0.kind) {
            XtreamKind.SERIES -> open(CarSeriesPage(h.account, it0.id, it0.name, it0.image))
            XtreamKind.MOVIE -> play(listOf(CarItem(container.xtream.playUrls(it0, h.account), WatchEntry.movie(it0, h.account))), 0)
            XtreamKind.LIVE -> play(listOf(CarItem(container.xtream.playUrls(it0, h.account), WatchEntry.live(it0, h.account))), 0)
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Look
// ---------------------------------------------------------------------------------------------

private val Bg = Color(0xFF0E0D0B)
private val CardBg = Color(0xFF1A1815)
private val Line = Color(0xFF2C2924)
private val TextMain = Color(0xFFF1EEE9)
private val TextDim = Color(0xFFB5AFA6)

internal object CarIcons {
    private fun icon(name: String, path: String) = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f)
        .addPath(addPathNodes(path), fill = SolidColor(Color.White)).build()
    val Live = icon("Live", "M21 6h-7.59l3.29-3.29L16 2l-4 4-4-4-.71.71L10.59 6H3c-1.1 0-2 .89-2 2v12c0 1.1.9 2 2 2h18c1.1 0 2-.9 2-2V8c0-1.11-.9-2-2-2zm0 14H3V8h18v12zM9 10v8l7-4z")
    val Phone = icon("Phone", "M17 1.01L7 1c-1.1 0-2 .9-2 2v18c0 1.1.9 2 2 2h10c1.1 0 2-.9 2-2V3c0-1.1-.9-1.99-2-1.99zM17 19H7V5h10v14z")
    val Expand = icon("Expand", "M7 14H5v5h5v-2H7v-3zm-2-4h2V7h3V5H5v5zm12 7h-3v2h5v-5h-2v3zM14 5v2h3v3h2V5h-5z")
    val Shrink = icon("Shrink", "M5 16h3v3h2v-5H5v2zm3-8H5v2h5V5H8v3zm6 11h2v-3h3v-2h-5v5zm2-11V5h-2v5h5V8h-3z")
    val YouTube = icon("YouTube", "M21.58 7.19c-.23-.86-.91-1.54-1.77-1.77C18.25 5 12 5 12 5s-6.25 0-7.81.42c-.86.23-1.54.91-1.77 1.77C2 8.75 2 12 2 12s0 3.25.42 4.81c.23.86.91 1.54 1.77 1.77C5.75 19 12 19 12 19s6.25 0 7.81-.42c.86-.23 1.54-.91 1.77-1.77C22 15.25 22 12 22 12s0-3.25-.42-4.81zM10 15V9l5.2 3L10 15z")
    val Minus = icon("Minus", "M19 13H5v-2h14v2z")
    val Movie = icon("Movie", "M18 4l2 4h-3l-2-4h-2l2 4h-3l-2-4H8l2 4H7L5 4H4c-1.1 0-1.99.9-1.99 2L2 18c0 1.1.9 2 2 2h16c1.1 0 2-.9 2-2V4h-4z")
    val Series = icon("Series", "M21 3H3c-1.1 0-2 .9-2 2v12c0 1.1.9 2 2 2h5v2h8v-2h5c1.1 0 1.99-.9 1.99-2L23 5c0-1.1-.9-2-2-2zm0 14H3V5h18v12zM9 8v6l5.5-3L9 8z")
    val History = icon("History", "M13 3a9 9 0 0 0-9 9H1l3.89 3.89.07.14L9 12H6c0-3.87 3.13-7 7-7s7 3.13 7 7-3.13 7-7 7c-1.93 0-3.68-.79-4.94-2.06l-1.42 1.42A8.954 8.954 0 0 0 13 21a9 9 0 0 0 0-18zm-1 5v5l4.28 2.54.72-1.21-3.5-2.08V8H12z")
    val Subscriptions = icon("Subscriptions", "M20 8H4V6h16v2zm-2-6H6v2h12V2zm4 10v8c0 1.1-.9 2-2 2H4c-1.1 0-2-.9-2-2v-8c0-1.1.9-2 2-2h16c1.1 0 2 .9 2 2zm-6 4-6-3.27v6.53L16 16z")
    val Library = icon("Library", "M4 6H2v14c0 1.1.9 2 2 2h14v-2H4V6zm16-4H8c-1.1 0-2 .9-2 2v12c0 1.1.9 2 2 2h12c1.1 0 2-.9 2-2V4c0-1.1-.9-2-2-2zm-8 12.5v-9l6 4.5-6 4.5z")
    val Remote = icon("Remote", "M12 2a10 10 0 1 0 0 20 10 10 0 0 0 0-20zm0 4 3 3H9l3-3zm-6 6 3-3v6l-3-3zm6 6-3-3h6l-3 3zm6-6-3 3V9l3 3z")
    val Anime = icon("Anime", "M15 2c-2.71 0-5.05 1.54-6.22 3.78-1.28.67-2.34 1.72-3 3C3.54 9.95 2 12.29 2 15c0 3.87 3.13 7 7 7 2.71 0 5.05-1.54 6.22-3.78 1.28-.67 2.34-1.72 3-3C20.46 14.05 22 11.71 22 9c0-3.87-3.13-7-7-7zM9 20c-2.76 0-5-2.24-5-5 0-1.12.37-2.16 1-3 0 3.87 3.13 7 7 7-.84.63-1.88 1-3 1zm3-3c-2.76 0-5-2.24-5-5 0-1.12.37-2.16 1-3 0 3.86 3.13 6.99 7 7-.84.63-1.88 1-3 1zm4.7-3.3c-.53.19-1.1.3-1.7.3-2.76 0-5-2.24-5-5 0-.6.11-1.17.3-1.7.53-.19 1.1-.3 1.7-.3 2.76 0 5 2.24 5 5 0 .6-.11 1.17-.3 1.7zM19 12c0-3.86-3.13-6.99-7-7 .84-.63 1.88-1 3-1 2.76 0 5 2.24 5 5 0 1.12-.37 2.16-1 3z")
    val Apps = icon("Apps", "M4 8h4V4H4v4zm6 12h4v-4h-4v4zm-6 0h4v-4H4v4zm0-6h4v-4H4v4zm6 0h4v-4h-4v4zm6-10v4h4V4h-4zm-6 4h4V4h-4v4zm6 6h4v-4h-4v4zm0 6h4v-4h-4v4z")
    val Ok = icon("Ok", "M12 2C6.48 2 2 6.48 2 12s4.48 10 10 10 10-4.48 10-10S17.52 2 12 2zm0 18c-4.41 0-8-3.59-8-8s3.59-8 8-8 8 3.59 8 8-3.59 8-8 8zm0-13c-2.76 0-5 2.24-5 5s2.24 5 5 5 5-2.24 5-5-2.24-5-5-5z")
}

@Composable
private fun Gold(): Color {
    val key by appAccent().collectAsState()
    return accentColor(key)
}

@Composable
private fun appAccent() = (LocalContext.current.applicationContext as com.alyoushw.watchhub.WatchHubApp).container.settings.accent

/** The whole car screen: a side rail and the page, laid out right to left at a size made for the car. */
@Composable
fun CarApp(s: CarUiState, heightPx: Int) {
    val base = LocalDensity.current
    // The car's screen is wide and low: size everything for about 400 dp of height, so text and buttons are big.
    val density = Density((heightPx / 400f).coerceAtLeast(base.density), 1f)
    LocalDensityValue.value = density.density
    CompositionLocalProvider(LocalDensity provides density, LocalLayoutDirection provides LayoutDirection.Rtl, LocalCarUi provides s) {
        val gold = Gold()
        val top = s.stack.lastOrNull()
        // A link shared from the phone («شغّل في السيارة») opens in the YouTube / web page.
        val shared = CarLink.shared.value
        LaunchedEffect(shared) { if (shared != null) s.select(CarTab.YOUTUBE) }
        // Any touch brings hidden tools back.
        // The phone's interface keeps its page and lists while another tab or a video is open.
        val phoneState = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
        Box(Modifier.fillMaxSize().background(Bg).anyTouch { s.touchAt.longValue = System.currentTimeMillis() }) {
            // «التطبيق»: the phone's whole interface, kept while a video plays over it (so coming back keeps its page).
            if (s.tab.value == CarTab.APP && s.stack.all { it == CarPlayerPage }) {
                val visTop = with(density) { (s.visible.value?.top ?: 0).toDp() }
                phoneState.SaveableStateProvider("phone") { PhoneAppPage(s, Modifier.fillMaxSize().padding(top = visTop, start = if (s.full) 0.dp else 88.dp)) }
            }
            if (top == CarPlayerPage) CarPlayer(s, gold)
            else if (top == null && s.tab.value == CarTab.PHONE && s.mirrorFull.value) PhonePage(s, gold)
            else if (!(s.full && top == null && s.tab.value == CarTab.APP)) {
                val vis = s.visible.value
                val pad = with(density) {
                    if (vis == null) PaddingValues(0.dp)
                    else PaddingValues(top = vis.top.toDp(), bottom = 0.dp)
                }
                Row(Modifier.fillMaxSize().padding(pad)) {
                    // The full version has no car menu: the phone interface's own menu leads to YouTube and the phone's mirror.
                    if (!s.full) Rail(s, gold)
                    Box(Modifier.weight(1f).fillMaxHeight()) {
                        when (top) {
                            is CarSeriesPage -> SeriesPage(s, top, gold)
                            is CarBrowsePage -> ChannelsPage(s, gold, top.kind, top)
                            is CarAnimePage -> AnimePage(s, top, gold)
                            is CarAnimeTitlePage -> AnimeTitlePage(s, top, gold)
                            is CarMatchPage -> MatchPage(s, top, gold)
                            is CarMatchSourcesPage -> MatchSourcesPage(s, top, gold)
                            CarMatchesPage -> MatchesPage(s, gold)
                            else -> when (s.tab.value) {
                                CarTab.HOME -> HomePage(s, gold)
                                CarTab.CHANNELS -> ChannelsPage(s, gold)
                                CarTab.SEARCH -> SearchPage(s, gold)
                                CarTab.YOUTUBE -> YouTubePage(s, gold)
                                CarTab.PHONE -> PhonePage(s, gold)
                                CarTab.APP -> Unit
                            }
                        }
                    }
                }
            }
            // YouTube's own full-screen video, drawn over everything.
            val full = s.ytFull.value
            if (full != null && top == null && s.tab.value == CarTab.YOUTUBE) {
                Box(Modifier.fillMaxSize().background(Color.Black).anyTouch { s.ytTouch.longValue = System.currentTimeMillis() }) {
                    androidx.compose.runtime.key(full) {
                        AndroidView(factory = { (full.parent as? ViewGroup)?.removeView(full); full }, modifier = Modifier.fillMaxSize())
                    }
                }
            }
            // YouTube's picture panel, over the page and over its full-screen video.
            if (s.fitPanel.value && top == null && s.tab.value == CarTab.YOUTUBE) FitPanel(s.ytFit.value, gold, onChange = s::setYtFit) { s.fitPanel.value = false }
            // The floating tools, on every page (not over an open panel).
            val panelOpen = s.keys.value != null || s.fitPanel.value || s.panel.value != null || s.toolSettings.value || (top == CarPlayerPage && s.locked.value)
            // A window of the phone's interface is open (a match's page, a dialog): the tools are drawn above it instead.
            val over = CarWindows.open.intValue > 0 && s.toolsOver
            if (!panelOpen && !over) {
                val ytOn = top == null && s.tab.value == CarTab.YOUTUBE
                val fullScreen = top == CarPlayerPage || (ytOn && full != null) || (top == null && s.tab.value == CarTab.PHONE && s.mirrorFull.value)
                CarToolBar(
                    s, gold,
                    railRight = if (fullScreen || s.full) 0.dp else 88.dp,
                    carTop = with(density) { (s.visible.value?.top ?: 0).toDp() },
                    hasPicture = top == CarPlayerPage || ytOn,
                    across = ytOn && full == null && s.ytBand.value,
                    onHome = { s.goHome() },
                )
            }
            if (s.toolSettings.value && !over) CarToolSettings(s, gold) { s.toolSettings.value = false }
            s.keys.value?.let { CarKeyboard(s, it, gold) }
        }
    }
}

@Composable
private fun Rail(s: CarUiState, gold: Color) {
    Column(
        Modifier.width(88.dp).fillMaxHeight().background(Color(0xFF14120F)).verticalScroll(androidx.compose.foundation.rememberScrollState()).padding(vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp), horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val items = listOf(CarTab.HOME to Icons.Filled.Home, CarTab.CHANNELS to CarIcons.Live, CarTab.SEARCH to Icons.Filled.Search,
            CarTab.YOUTUBE to CarIcons.YouTube, CarTab.PHONE to CarIcons.Phone, CarTab.APP to CarIcons.Apps)
            // The full version: the phone's interface first (its home).
            .let { l -> if (s.full) l.sortedBy { it.first != CarTab.APP } else l }
        for ((t, ic) in items) {
            val on = s.tab.value == t && s.stack.isEmpty()
            Column(
                Modifier.width(76.dp).clip(RoundedCornerShape(14.dp)).background(if (on) gold.copy(alpha = 0.16f) else Color.Transparent)
                    .clickable { if (t == CarTab.SEARCH && s.tab.value == CarTab.SEARCH && s.stack.isEmpty()) s.searchHome() else s.select(t) }
                    .padding(vertical = 7.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(ic, null, tint = if (on) gold else TextDim, modifier = Modifier.size(27.dp))
                Text(t.label, color = if (on) gold else TextDim, fontSize = 13.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium)
            }
        }
    }
}

@Composable
private fun Header(title: String, gold: Color, onBack: (() -> Unit)? = null, trailing: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 12.dp, top = 10.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) {
            RoundButton(Icons.Filled.ArrowBack, gold, size = 44, mirror = true, onClick = onBack)
            Spacer(Modifier.width(10.dp))
        }
        Text(title, color = TextMain, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        trailing()
    }
}

@Composable
internal fun RoundButton(icon: ImageVector, gold: Color, size: Int = 48, filled: Boolean = false, mirror: Boolean = false, onClick: () -> Unit) {
    Box(
        Modifier.size(size.dp).clip(CircleShape).background(if (filled) gold else Color(0xCC26231F)).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, null, tint = if (filled) Color(0xFF1C1206) else TextMain,
            modifier = Modifier.size((size * 0.55f).dp).then(if (mirror) Modifier.mirrored() else Modifier))
    }
}

/** Arrows point the reading way in Arabic. */
private fun Modifier.mirrored() = this.scale(scaleX = -1f, scaleY = 1f)

/**
 * The page's main list for the car's swipes: the car reports a swipe as distances, without where it started, so a
 * swipe starts on this list (not on the side list last tapped), and a quick swipe keeps it going ([fling]: how far to
 * scroll, in pixels).
 */
@Composable
internal fun Modifier.carDrag(s: CarUiState, fling: (Float) -> Unit): Modifier {
    val mine = remember { arrayOfNulls<android.graphics.RectF>(1) }
    val go = androidx.compose.runtime.rememberUpdatedState(fling)
    DisposableEffect(Unit) {
        // A finger moving down (positive speed) goes back up the list; about a third of a second of movement.
        val h: (Float, Float) -> Unit = { _, vy -> go.value(-vy * 0.35f) }
        s.fling = h
        onDispose {
            if (s.fling === h) s.fling = null
            if (s.dragArea === mine[0]) s.dragArea = null
        }
    }
    return onGloballyPositioned { c ->
        val b = c.boundsInWindow()
        val r = android.graphics.RectF(b.left, b.top, b.right, b.bottom)
        mine[0] = r
        s.dragArea = r
    }
}

/** A side list (categories) that a swipe moves when the last touch was on it. */
@Composable
private fun Modifier.carSideDrag(s: CarUiState, key: Any, fling: (Float) -> Unit): Modifier {
    val go = androidx.compose.runtime.rememberUpdatedState(fling)
    DisposableEffect(Unit) { onDispose { s.dragSides.remove(key) } }
    return onGloballyPositioned { c ->
        val b = c.boundsInWindow()
        s.dragSides[key] = android.graphics.RectF(b.left, b.top, b.right, b.bottom) to { d: Float -> go.value(d) }
    }
}

/** Sees every finger put down here (before the page or the video gets it) without taking it. */
private fun Modifier.anyTouch(onDown: () -> Unit) = pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) {
            val e = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
            if (e.changes.any { it.pressed && !it.previousPressed }) onDown()
        }
    }
}

@Composable
private fun Poster(url: String?, modifier: Modifier, fallback: ImageVector = CarIcons.Live, fit: Boolean = false) {
    Box(modifier.clip(RoundedCornerShape(12.dp)).background(CardBg), contentAlignment = Alignment.Center) {
        Icon(fallback, null, tint = Line, modifier = Modifier.size(36.dp))
        if (!url.isNullOrBlank()) AsyncImage(
            model = ImageRequest.Builder(LocalContext.current).data(url).size(360).crossfade(true).build(),
            contentDescription = null,
            contentScale = if (fit) ContentScale.Fit else ContentScale.Crop,
            modifier = Modifier.fillMaxSize().then(if (fit) Modifier.padding(10.dp) else Modifier),
        )
    }
}

@Composable
internal fun Centered(text: String) {
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Text(text, color = TextDim, fontSize = 17.sp, textAlign = TextAlign.Center)
    }
}

@Composable
internal fun Loading(gold: Color) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = gold) }
}


// ---------------------------------------------------------------------------------------------
// Home: continue watching, my series, my channels
// ---------------------------------------------------------------------------------------------

@Composable
private fun HomePage(s: CarUiState, gold: Color) {
    val entries by s.container.history.entries.collectAsState()
    val ids = remember(entries) { s.accounts().map { it.id }.toSet() }
    val now = remember(entries) { System.currentTimeMillis() }
    val cont = remember(entries) { continueNow(s.container.history.continueList(), ids, now, anime = true) }
    val hist = remember(entries) { iptvHistory(entries, ids) }
    val series = remember(hist) { hist.filter { it.kind == WatchEntry.EPISODE && it.seriesId != null }.take(30) }
    val live = remember(hist) { hist.filter { it.isLive }.take(30) }
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.carDrag(s) { scope.launch { list.animateScrollBy(it) } }, state = list,
            contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp, start = 26.dp, end = 60.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            // All the films and all the series of my subscriptions.
            item {
                Row(Modifier.padding(start = 16.dp, end = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    BrowseCard("الأفلام", CarIcons.Movie, gold, Modifier.weight(1f)) { s.open(CarBrowsePage(XtreamKind.MOVIE)) }
                    BrowseCard("المسلسلات", CarIcons.Series, gold, Modifier.weight(1f)) { s.open(CarBrowsePage(XtreamKind.SERIES)) }
                    BrowseCard("الأنمي", CarIcons.Anime, gold, Modifier.weight(1f)) { s.open(CarAnimePage()) }
                }
            }
            // Today's matches, as on the phone.
            item { HomeMatches(s, gold) }
            if (cont.isEmpty() && series.isEmpty() && live.isEmpty()) item {
                Text("ما فيه شي تكمّله من اشتراكاتك للحين.\nاختر فيلم أو مسلسل من فوق، أو دوّر عليه من «بحث».", color = TextDim, fontSize = 16.sp,
                    textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 30.dp))
            }
            if (cont.isNotEmpty()) item {
                Shelf("كمّل المشاهدة", gold, cont) { e ->
                    Column(Modifier.width(210.dp).clickable { s.playEntry(e) }) {
                        Box {
                            Poster(e.image, Modifier.fillMaxWidth().aspectRatio(16f / 9f), fallback = Icons.Filled.PlayArrow)
                            if (e.progress > 0f) LinearProgressIndicator(
                                progress = { e.progress }, color = gold, trackColor = Color(0x66000000),
                                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(4.dp),
                            )
                        }
                        Text(e.title, color = TextMain, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 5.dp))
                        e.subtitle?.substringBefore(" · ")?.let { Text(it, color = TextDim, fontSize = 13.sp, maxLines = 1) }
                    }
                }
            }
            if (series.isNotEmpty()) item {
                Shelf("مسلسلاتي", gold, series) { e ->
                    Column(Modifier.width(118.dp).clickable {
                        val a = s.container.settings.xtreamAccount(e.accountId) ?: return@clickable
                        s.open(CarSeriesPage(a, e.seriesId.orEmpty(), e.title, e.image))
                    }) {
                        Poster(e.image, Modifier.fillMaxWidth().aspectRatio(2f / 3f), fallback = Icons.Filled.PlayArrow)
                        Text(e.title, color = TextMain, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 5.dp))
                    }
                }
            }
            if (live.isNotEmpty()) item {
                Shelf("آخر القنوات", gold, live) { e ->
                    Column(Modifier.width(132.dp).clickable {
                        s.play(live.map { CarItem(s.container.xtream.playUrls(it), it) }, live.indexOf(e))
                    }) {
                        Poster(e.image, Modifier.fillMaxWidth().aspectRatio(16f / 10f), fit = true)
                        Text(e.title, color = TextMain, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 5.dp))
                    }
                }
            }
        }
        ListTrack(list, gold)
    }
}

/** A big button on the home page: an icon and a name, in the app's colours. */
@Composable
private fun BrowseCard(label: String, icon: ImageVector, gold: Color, modifier: Modifier, onClick: () -> Unit) {
    Row(
        modifier.height(64.dp).clip(RoundedCornerShape(16.dp)).background(CardBg).border(1.dp, Line, RoundedCornerShape(16.dp))
            .clickable(onClick = onClick).padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = gold, modifier = Modifier.size(28.dp))
        Spacer(Modifier.width(12.dp))
        Text(label, color = TextMain, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        Icon(Icons.Filled.KeyboardArrowLeft, null, tint = TextDim, modifier = Modifier.size(24.dp))
    }
}

/** The density in use, for scrolling by dp outside composition. */
private object LocalDensityValue { var value = 1f }

/** A titled row of cards with arrows to move along it. */
@Composable
private fun <T> Shelf(title: String, gold: Color, items: List<T>, card: @Composable (T) -> Unit) {
    val row = rememberLazyListState()
    val scope = rememberCoroutineScope()
    Column {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, color = TextMain, fontSize = 19.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.weight(1f))
            if (items.size > 3) {
                RoundButton(Icons.Filled.KeyboardArrowRight, gold, size = 38) { scope.launch { row.animateScrollBy(-420f * LocalDensityValue.value) } }
                Spacer(Modifier.width(8.dp))
                RoundButton(Icons.Filled.KeyboardArrowLeft, gold, size = 38) { scope.launch { row.animateScrollBy(420f * LocalDensityValue.value) } }
            }
        }
        LazyRow(state = row, contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(items) { card(it) }
        }
    }
}


// ---------------------------------------------------------------------------------------------
// Channels: account, category, logos
// ---------------------------------------------------------------------------------------------

@Composable
private fun ChannelsPage(s: CarUiState, gold: Color, kind: XtreamKind = XtreamKind.LIVE, page: CarBrowsePage? = null) {
    val accounts = remember { s.accounts() }
    if (accounts.isEmpty()) return Centered("أضف حساب IPTV من التطبيق في الجوال")
    var account by remember { mutableStateOf(accounts.firstOrNull { it.id == page?.accountId?.value } ?: accounts.first()) }
    var cats by remember(account) { mutableStateOf<List<XtreamCategory>?>(null) }
    var all by remember(account) { mutableStateOf<List<XtreamItem>?>(null) }
    var cat by remember(account) { mutableStateOf<XtreamCategory?>(null) }
    var error by remember(account) { mutableStateOf<String?>(null) }
    LaunchedEffect(account) {
        page?.accountId?.value = account.id
        try {
            cats = s.container.xtream.categories(kind, account)
            all = s.container.xtream.all(kind, account)
            if (cat == null) cat = cats?.firstOrNull { it.id == page?.categoryId?.value } ?: cats?.firstOrNull()
        } catch (c: CancellationException) { throw c } catch (e: Exception) { error = e.message ?: "تعذّر التحميل" }
    }
    LaunchedEffect(cat) { cat?.let { page?.categoryId?.value = it.id } }
    Row(Modifier.fillMaxSize()) {
        // Categories down the side.
        val catList = rememberLazyListState()
        val scope = rememberCoroutineScope()
        // The categories take the swipes once touched (even when one is picked); the posters once they are touched.
        val catKey = remember { Any() }
        val catsOn = s.activeSide.value === catKey
        Box(Modifier.width(220.dp).fillMaxHeight().background(Color(0xFF12100E))) {
          Column(Modifier.fillMaxSize()) {
            // Back, and the page's name: always in view, above the categories.
            Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                RoundButton(Icons.Filled.ArrowBack, gold, size = 40, mirror = true) { s.back() }
                Spacer(Modifier.width(10.dp))
                Text(if (kind == XtreamKind.LIVE) "القنوات" else kind.label, color = TextMain, fontSize = 19.sp, fontWeight = FontWeight.ExtraBold)
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
            LazyColumn(Modifier.fillMaxSize().carSideDrag(s, catKey) { scope.launch { catList.animateScrollBy(it) } }, state = catList,
                contentPadding = PaddingValues(top = 4.dp, bottom = 16.dp, start = 34.dp, end = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (accounts.size > 1) item {
                    Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        accounts.forEach { a ->
                            val on = a.id == account.id
                            Text(a.label, color = if (on) Color(0xFF1C1206) else TextMain, fontSize = 13.sp, maxLines = 1,
                                modifier = Modifier.clip(RoundedCornerShape(50)).background(if (on) gold else CardBg).clickable { account = a }.padding(horizontal = 10.dp, vertical = 6.dp))
                        }
                    }
                }
                items(cats.orEmpty()) { c ->
                    val on = c.id == cat?.id
                    Text(c.name, color = if (on) gold else TextMain, fontSize = 15.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(if (on) gold.copy(alpha = 0.14f) else Color.Transparent)
                            .clickable { if (c.id != cat?.id) cat = c }.padding(horizontal = 12.dp, vertical = 11.dp))
                }
            }
            ListTrack(catList, gold)
            }
          }
            SwipeMark(catsOn, gold)
        }
        Box(Modifier.weight(1f).fillMaxHeight()) {
            val channels = remember(all, cat) { all?.filter { it.categoryId == cat?.id } }
            when {
                error != null -> Centered(error.orEmpty())
                channels == null -> Loading(gold)
                channels.isEmpty() -> Centered(when (kind) { XtreamKind.MOVIE -> "ما فيه أفلام هنا"; XtreamKind.SERIES -> "ما فيه مسلسلات هنا"; else -> "ما فيه قنوات هنا" })
                kind == XtreamKind.LIVE -> LogoGrid(s, channels, gold) { i -> s.play(channels.map { CarItem(s.container.xtream.playUrls(it, account), WatchEntry.live(it, account)) }, i) }
                // A film plays on its own; a series opens its seasons and episodes.
                else -> PosterGrid(s, channels, gold) { i -> s.openHit(CarHit(channels[i], account)) }
            }
            SwipeMark(!catsOn, gold)
        }
    }
}

/** Film and series posters (tall), with arrows to move down the page. */
@Composable
private fun PosterGrid(s: CarUiState, items: List<XtreamItem>, gold: Color, onPick: (Int) -> Unit) {
    val grid = rememberLazyGridState()
    val scope = rememberCoroutineScope()
    Box(Modifier.fillMaxSize()) {
        LazyVerticalGrid(GridCells.Adaptive(112.dp), Modifier.carDrag(s) { scope.launch { grid.animateScrollBy(it) } }, state = grid, contentPadding = PaddingValues(start = 38.dp, end = 64.dp, top = 12.dp, bottom = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            itemsIndexed(items) { i, it ->
                Column(Modifier.clickable { onPick(i) }) {
                    Poster(it.image, Modifier.fillMaxWidth().aspectRatio(2f / 3f), fallback = Icons.Filled.PlayArrow)
                    Text(it.name, color = TextMain, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
                }
            }
        }
        GridTrack(grid, gold)
    }
}

@Composable
private fun LogoGrid(s: CarUiState, items: List<XtreamItem>, gold: Color, onPick: (Int) -> Unit) {
    val grid = rememberLazyGridState()
    val scope = rememberCoroutineScope()
    Box(Modifier.fillMaxSize()) {
        LazyVerticalGrid(GridCells.Adaptive(132.dp), Modifier.carDrag(s) { scope.launch { grid.animateScrollBy(it) } }, state = grid, contentPadding = PaddingValues(start = 38.dp, end = 64.dp, top = 12.dp, bottom = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            itemsIndexed(items) { i, it ->
                Column(Modifier.clickable { onPick(i) }) {
                    Poster(it.image, Modifier.fillMaxWidth().aspectRatio(16f / 10f), fit = true)
                    Text(it.name, color = TextMain, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
                }
            }
        }
        GridTrack(grid, gold)
    }
}

// ---------------------------------------------------------------------------------------------
// A series: seasons and episodes
// ---------------------------------------------------------------------------------------------

@Composable
private fun SeriesPage(s: CarUiState, page: CarSeriesPage, gold: Color) {
    var series by remember(page) { mutableStateOf<XtreamSeries?>(null) }
    var error by remember(page) { mutableStateOf<String?>(null) }
    LaunchedEffect(page) {
        try { series = s.container.xtream.series(page.seriesId, page.account) }
        catch (c: CancellationException) { throw c } catch (e: Exception) { error = e.message ?: "تعذّر التحميل" }
    }
    val entries by s.container.history.entries.collectAsState()
    Row(Modifier.fillMaxSize()) {
        Column(Modifier.width(200.dp).fillMaxHeight().padding(12.dp)) {
            RoundButton(Icons.Filled.ArrowBack, gold, size = 44, mirror = true) { s.back() }
            Spacer(Modifier.height(10.dp))
            Poster(series?.cover ?: page.cover, Modifier.fillMaxWidth().aspectRatio(2f / 3f), fallback = Icons.Filled.PlayArrow)
        }
        val sr = series
        when {
            error != null -> Centered(error.orEmpty())
            sr == null -> Loading(gold)
            sr.episodes.isEmpty() -> Centered("ما فيه حلقات")
            else -> Column(Modifier.weight(1f).fillMaxHeight()) {
                val seasons = remember(sr) { sr.episodes.map { it.season }.distinct().sorted() }
                // Open on the season of the last episode I watched.
                val lastSeen = remember(sr) {
                    sr.episodes.mapNotNull { ep -> s.container.history.get(WatchEntry.keyOf(page.account, WatchEntry.EPISODE, ep.id))?.let { ep to it } }
                        .maxByOrNull { it.second.updatedAt }?.first
                }
                var season by remember(sr) { mutableIntStateOf(lastSeen?.season ?: seasons.first()) }
                Text(sr.name.ifBlank { page.name }, color = TextMain, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = 6.dp, top = 14.dp, end = 12.dp))
                if (seasons.size > 1) LazyRow(contentPadding = PaddingValues(vertical = 8.dp, horizontal = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(seasons) { n ->
                        val on = n == season
                        Text("الموسم $n", color = if (on) Color(0xFF1C1206) else TextMain, fontSize = 15.sp, fontWeight = FontWeight.Bold,
                            modifier = Modifier.clip(RoundedCornerShape(50)).background(if (on) gold else CardBg).clickable { season = n }.padding(horizontal = 16.dp, vertical = 9.dp))
                    }
                }
                val eps = remember(sr, season) { sr.episodes.filter { it.season == season } }
                val list = rememberLazyListState(initialFirstVisibleItemIndex = eps.indexOfFirst { it.id == lastSeen?.id }.coerceAtLeast(0))
                val scope = rememberCoroutineScope()
                            Box(Modifier.weight(1f)) {
                    LazyColumn(Modifier.carDrag(s) { scope.launch { list.animateScrollBy(it) } }, state = list,
                        contentPadding = PaddingValues(start = 34.dp, end = 64.dp, bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(eps, key = { it.id }) { ep ->
                            val seen = remember(entries) { s.container.history.get(WatchEntry.keyOf(page.account, WatchEntry.EPISODE, ep.id)) }
                            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(CardBg)
                                .border(1.dp, if (ep.id == lastSeen?.id) gold.copy(alpha = 0.6f) else Color.Transparent, RoundedCornerShape(12.dp))
                                .clickable {
                                    val q = sr.episodes.map { CarItem(s.container.xtream.playUrls(it, page.account), WatchEntry.episode(page.account, page.seriesId, sr.name, sr.cover, it)) }
                                    s.play(q, sr.episodes.indexOfFirst { it.id == ep.id }.coerceAtLeast(0))
                                }.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.size(40.dp).clip(CircleShape).background(if (seen?.finished == true) gold.copy(alpha = 0.2f) else Color(0xFF26231F)), contentAlignment = Alignment.Center) {
                                    if (seen?.finished == true) Icon(Icons.Filled.Check, null, tint = gold, modifier = Modifier.size(22.dp))
                                    else Text("${ep.number}", color = TextMain, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                                }
                                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                                    Text("الحلقة ${ep.number}", color = TextMain, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                                    val sub = listOfNotNull(ep.title.takeIf { !it.startsWith("الحلقة") && it.isNotBlank() },
                                        seen?.takeIf { !it.finished && it.positionMs > 0 }?.let { "وقفت عند ${(it.progress * 100).toInt()}٪" }).joinToString(" · ")
                                    if (sub.isNotBlank()) Text(sub, color = TextDim, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                Icon(Icons.Filled.PlayArrow, null, tint = gold, modifier = Modifier.size(28.dp))
                            }
                        }
                    }
                    ListTrack(list, gold)
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Anime (Animeify, as in the phone app)
// ---------------------------------------------------------------------------------------------

@Composable
private fun AnimePage(s: CarUiState, page: CarAnimePage, gold: Color) {
    val tab = page.tab.intValue
    val api = s.container.animeify
    /** The anime, each with a line under it (the new episode's number on «آخر الحلقات»). */
    var items by remember(tab) { mutableStateOf<List<Pair<com.alyoushw.watchhub.data.AnimeifyTitle, String?>>?>(null) }
    var error by remember(tab) { mutableStateOf<String?>(null) }
    val paging = remember(tab) { object { var next = 0; var more = false; var busy = false } }
    suspend fun load() {
        if (paging.busy) return
        paging.busy = true
        try {
            when (tab) {
                0 -> { val pg = api.latestEpisodes(paging.next); items = items.orEmpty() + pg.items.map { it.title to "الحلقة ${it.episode.number}" }; paging.next = pg.nextFrom; paging.more = pg.hasMore }
                1 -> { val pg = api.currentSeason(paging.next); items = (items.orEmpty() + pg.items.map { it to null }).distinctBy { it.first.id }; paging.next = pg.nextFrom; paging.more = pg.hasMore }
                2 -> { items = api.mostWatched(false).map { it to null }; paging.more = false }
                else -> { items = api.mostWatched(true).map { it to null }; paging.more = false }
            }
        } catch (c: CancellationException) { throw c } catch (e: Exception) {
            paging.more = false
            if (items == null) error = e.message ?: "تعذّر التحميل، تأكد من النت"
        } finally { paging.busy = false }
    }
    val grid = rememberLazyGridState()
    LaunchedEffect(tab) {
        load()
        // A short first page (this season keeps only what is airing): a little more, so the page is not empty.
        var n = 0
        while (paging.more && (items?.size ?: 0) < 18 && n++ < 3) load()
        // Near the end of the list: the next page.
        androidx.compose.runtime.snapshotFlow { grid.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 }.collect { last ->
            if (paging.more && last >= (items?.size ?: 0) - 6) load()
        }
    }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            RoundButton(Icons.Filled.ArrowBack, gold, size = 44, mirror = true) { s.back() }
            Spacer(Modifier.width(10.dp))
            Text("الأنمي", color = TextMain, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
            Spacer(Modifier.width(14.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                itemsIndexed(AnimeTabs) { i, name ->
                    val on = i == tab
                    Text(name, color = if (on) Color(0xFF1C1206) else TextMain, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1,
                        modifier = Modifier.clip(RoundedCornerShape(50)).background(if (on) gold else CardBg).clickable { page.tab.intValue = i }
                            .padding(horizontal = 16.dp, vertical = 9.dp))
                }
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            val list = items
            val scope = rememberCoroutineScope()
            when {
                error != null -> Centered(error.orEmpty())
                list == null -> Loading(gold)
                list.isEmpty() -> Centered("ما فيه شي هنا للحين")
                else -> {
                    LazyVerticalGrid(GridCells.Adaptive(112.dp), Modifier.carDrag(s) { scope.launch { grid.animateScrollBy(it) } }, state = grid,
                        contentPadding = PaddingValues(start = 38.dp, end = 64.dp, top = 10.dp, bottom = 24.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        itemsIndexed(list) { _, (t, line) ->
                            Column(Modifier.clickable { s.open(CarAnimeTitlePage(t)) }) {
                                Poster(t.poster, Modifier.fillMaxWidth().aspectRatio(2f / 3f), fallback = CarIcons.Anime)
                                Text(t.carName(), color = TextMain, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
                                if (line != null) Text(line, color = gold, fontSize = 12.sp, maxLines = 1)
                            }
                        }
                    }
                    GridTrack(grid, gold)
                }
            }
        }
    }
}

/** One anime: its seasons and films (Animeify's related works) and the chosen one's episodes. */
@Composable
private fun AnimeTitlePage(s: CarUiState, page: CarAnimeTitlePage, gold: Color) {
    val api = s.container.animeify
    var related by remember(page) { mutableStateOf(listOf(page.title)) }
    var chosen by remember(page) { mutableStateOf(page.title) }
    var eps by remember(page, chosen) { mutableStateOf<List<com.alyoushw.watchhub.data.AnimeifyEpisode>?>(null) }
    var error by remember(page, chosen) { mutableStateOf<String?>(null) }
    LaunchedEffect(page) {
        try { related = api.related(page.title).filter { it.type == "SERIES" || it.type == "MOVIE" }.ifEmpty { listOf(page.title) } }
        catch (c: CancellationException) { throw c } catch (_: Exception) { }
    }
    LaunchedEffect(page, chosen) {
        try { eps = api.episodes(chosen.id) }
        catch (c: CancellationException) { throw c } catch (e: Exception) { error = e.message ?: "تعذّر التحميل، تأكد من النت" }
    }
    val entries by s.container.history.entries.collectAsState()
    Row(Modifier.fillMaxSize()) {
        Column(Modifier.width(200.dp).fillMaxHeight().padding(12.dp)) {
            RoundButton(Icons.Filled.ArrowBack, gold, size = 44, mirror = true) { s.back() }
            Spacer(Modifier.height(10.dp))
            Poster(chosen.poster ?: page.title.poster, Modifier.fillMaxWidth().aspectRatio(2f / 3f), fallback = CarIcons.Anime)
        }
        Column(Modifier.weight(1f).fillMaxHeight()) {
            Text(chosen.carName(), color = TextMain, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 6.dp, top = 14.dp, end = 12.dp))
            if (related.size > 1) LazyRow(contentPadding = PaddingValues(vertical = 8.dp, horizontal = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(related) { t ->
                    val on = t.id == chosen.id
                    Text(if (t.type == "MOVIE") "فيلم: " + t.carName() else "الموسم ${t.season}", color = if (on) Color(0xFF1C1206) else TextMain,
                        fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 260.dp).clip(RoundedCornerShape(50)).background(if (on) gold else CardBg).clickable { chosen = t }
                            .padding(horizontal = 16.dp, vertical = 9.dp))
                }
            }
            val list = eps
            when {
                error != null -> Centered(error.orEmpty())
                list == null -> Loading(gold)
                list.isEmpty() -> Centered("ما فيه حلقات للحين")
                else -> Box(Modifier.weight(1f)) {
                    val t = chosen
                    // Open on the last episode I watched of this one.
                    val lastSeen = remember(list, t) {
                        list.mapNotNull { ep -> s.container.history.get(animeEntry(t, ep).key)?.let { ep to it } }.maxByOrNull { it.second.updatedAt }?.first
                    }
                    val state = rememberLazyListState(initialFirstVisibleItemIndex = lastSeen?.let { list.indexOf(it) }?.coerceAtLeast(0) ?: 0)
                    val scope = rememberCoroutineScope()
                    LazyColumn(Modifier.carDrag(s) { scope.launch { state.animateScrollBy(it) } }, state = state,
                        contentPadding = PaddingValues(start = 34.dp, end = 64.dp, bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        itemsIndexed(list) { i, ep ->
                            val key = remember(t, ep) { animeEntry(t, ep).key }
                            val seen = remember(entries, key) { s.container.history.get(key) }
                            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(CardBg)
                                .border(1.dp, if (ep == lastSeen) gold.copy(alpha = 0.6f) else Color.Transparent, RoundedCornerShape(12.dp))
                                .clickable { s.play(list.map { CarItem(emptyList(), animeEntry(t, it)) }, i) }
                                .padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.size(40.dp).clip(CircleShape).background(if (seen?.finished == true) gold.copy(alpha = 0.2f) else Color(0xFF26231F)), contentAlignment = Alignment.Center) {
                                    if (seen?.finished == true) Icon(Icons.Filled.Check, null, tint = gold, modifier = Modifier.size(22.dp))
                                    else Text(ep.number, color = TextMain, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                                }
                                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                                    Text(if (t.type == "MOVIE") "الفيلم" else "الحلقة ${ep.number}", color = TextMain, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                                    val sub = listOfNotNull(ep.extra.takeIf { it.isNotBlank() },
                                        seen?.takeIf { !it.finished && it.positionMs > 0 }?.let { "وقفت عند ${(it.progress * 100).toInt()}٪" }).joinToString(" · ")
                                    if (sub.isNotBlank()) Text(sub, color = TextDim, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                Icon(Icons.Filled.PlayArrow, null, tint = gold, modifier = Modifier.size(28.dp))
                            }
                        }
                    }
                    ListTrack(state, gold)
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Search
// ---------------------------------------------------------------------------------------------

@Composable
private fun SearchPage(s: CarUiState, gold: Color) {
    Column(Modifier.fillMaxSize()) {
      Row(Modifier.fillMaxWidth().padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        RoundButton(Icons.Filled.ArrowBack, gold, size = 44, mirror = true) { s.back() }
        Row(Modifier.weight(1f).padding(16.dp).clip(RoundedCornerShape(16.dp)).background(CardBg).border(1.dp, Line, RoundedCornerShape(16.dp))
            .clickable { s.searchHome() }.padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Search, null, tint = gold, modifier = Modifier.size(26.dp))
            Spacer(Modifier.width(10.dp))
            Text(s.query.value.ifBlank { "اضغط هنا واكتب اسم مسلسل أو فيلم أو قناة" }, color = if (s.query.value.isBlank()) TextDim else TextMain, fontSize = 17.sp, maxLines = 1)
        }
      }
        // The last searches: one tap searches again (no typing while driving).
        RecentChips(s.recentHome.value, gold) { s.search(it) }
        val hits = s.hits.value
        val anime = s.animeHits.value
        Box(Modifier.weight(1f)) {
            when {
                hits == null -> Loading(gold)
                hits.isEmpty() && anime.isEmpty() && s.query.value.isNotBlank() -> Centered("ما لقيت «${s.query.value}» في اشتراكاتك")
                hits.isEmpty() && anime.isEmpty() -> Centered("النتائج تطلع هنا")
                else -> {
                    val grid = rememberLazyGridState()
                    val scope = rememberCoroutineScope()
                                    LazyVerticalGrid(GridCells.Adaptive(118.dp), Modifier.carDrag(s) { scope.launch { grid.animateScrollBy(it) } }, state = grid, contentPadding = PaddingValues(start = 38.dp, end = 64.dp, bottom = 20.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        itemsIndexed(hits) { _, h ->
                            val live = h.item.kind == XtreamKind.LIVE
                            Column(Modifier.clickable { s.openHit(h) }) {
                                Poster(h.item.image, Modifier.fillMaxWidth().aspectRatio(if (live) 16f / 10f else 2f / 3f), fit = live,
                                    fallback = if (live) CarIcons.Live else Icons.Filled.PlayArrow)
                                Text(h.item.name, color = TextMain, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
                                Text(when (h.item.kind) { XtreamKind.SERIES -> "مسلسل"; XtreamKind.MOVIE -> "فيلم"; XtreamKind.LIVE -> "قناة" }, color = gold, fontSize = 12.sp)
                            }
                        }
                        // Animeify's anime after my subscriptions' results.
                        itemsIndexed(anime) { _, t ->
                            Column(Modifier.clickable { s.open(CarAnimeTitlePage(t)) }) {
                                Poster(t.poster, Modifier.fillMaxWidth().aspectRatio(2f / 3f), fallback = CarIcons.Anime)
                                Text(t.carName(), color = TextMain, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
                                Text(if (t.type == "MOVIE") "فيلم أنمي" else "أنمي", color = gold, fontSize = 12.sp)
                            }
                        }
                    }
                    GridTrack(grid, gold)
                }
            }
        }
    }
}

/** [text] first, then the older searches without it (any letter case), at most [max]. */
internal fun recentList(old: List<String>, text: String, max: Int = 8): List<String> =
    (listOf(text) + old.filterNot { it.equals(text, ignoreCase = true) }).take(max)

/** The last searches, newest first, as chips. */
@Composable
private fun RecentChips(list: List<String>, gold: Color, onPick: (String) -> Unit) {
    if (list.isEmpty()) return
    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 8.dp)) {
        items(list) { q ->
            Row(Modifier.clip(RoundedCornerShape(50)).border(1.dp, Line, RoundedCornerShape(50)).clickable { onPick(q) }
                .padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(CarIcons.History, null, tint = TextDim, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(q, color = TextMain, fontSize = 14.sp, maxLines = 1)
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// The player
// ---------------------------------------------------------------------------------------------

private fun clock(ms: Long): String {
    val t = (ms / 1000).coerceAtLeast(0)
    val h = t / 3600; val m = (t % 3600) / 60; val sec = t % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%02d:%02d".format(m, sec)
}

@OptIn(UnstableApi::class)
@Composable
private fun CarPlayer(s: CarUiState, gold: Color) {
    var controls by remember { mutableStateOf(true) }
    var touched by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(touched, controls, s.playing.value, s.panel.value) {
        if (controls && s.playing.value && s.panel.value == null && !s.fitPanel.value) { delay(5000); controls = false }
    }
    val item = s.current()
    val live = item?.entry?.isLive == true
    // Seeking as in the phone app: two taps on the right third go forward, on the left third back (each more tap one
    // more step); a sideways swipe moves along the video (the screen's width is up to 3 minutes). On a channel, a
    // swipe of a fifth of the screen changes channel (to the left: the next one).
    var seekLabel by remember { mutableStateOf<String?>(null) }
    var labelAt by remember { mutableLongStateOf(0L) }
    LaunchedEffect(labelAt) { if (labelAt > 0L) { delay(1_000); seekLabel = null } }
    fun label(t: String) { seekLabel = t; labelAt = System.currentTimeMillis() }
    // The lock: a touch shows it for a few seconds.
    var lockHint by remember { mutableLongStateOf(0L) }
    var showLock by remember { mutableStateOf(false) }
    LaunchedEffect(lockHint) { if (lockHint > 0L) { showLock = true; delay(3_000); showLock = false } }
    val tapScope = rememberCoroutineScope()
    val taps = remember { object { var side = 0; var at = 0L; var count = 0; var wait: Job? = null } }
    fun onTap(x: Float, width: Float) {
        if (s.locked.value) { lockHint = System.currentTimeMillis(); return }
        val side = tapSide(x, width)
        val now = android.os.SystemClock.uptimeMillis()
        val canSeek = s.tools.seekTap.value && !live && side != 0
        // The car's taps come slower than a finger's: two taps up to 0.7 seconds apart count as two.
        if (canSeek && side == taps.side && now - taps.at < 700) {
            taps.wait?.cancel(); taps.wait = null
            taps.count++; taps.at = now
            val step = s.tools.seekStep.intValue * 1000L
            s.seekBy(side * step)
            label(seekText(side * step * taps.count))
            return
        }
        taps.side = side; taps.at = now; taps.count = 0
        taps.wait?.cancel()
        if (canSeek) {
            // Wait to see whether a second tap comes before showing or hiding the buttons.
            taps.wait = tapScope.launch { delay(700); controls = !controls; touched = System.currentTimeMillis() }
        } else { controls = !controls; touched = System.currentTimeMillis() }
    }
    Box(Modifier.fillMaxSize().background(Color.Black)
        // The car's swipes start on the player itself.
        .carDrag(s) { }
        .pointerInput(live) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                if (s.locked.value || s.fitPanel.value || s.panel.value != null || s.toolSettings.value || !s.tools.seekSwipe.value) return@awaitEachGesture
                val slop = viewConfiguration.touchSlop
                var swiping = false
                val start = s.positionNow()
                val total = s.durationNow()
                var target = start
                var dx = 0f
                while (true) {
                    val ev = awaitPointerEvent()
                    val c = ev.changes.firstOrNull { it.id == down.id } ?: break
                    if (!c.pressed) break
                    // A slider (the timeline, the zoom) took it first.
                    if (!swiping && c.isConsumed) break
                    dx = c.position.x - down.position.x
                    val dy = c.position.y - down.position.y
                    if (!swiping && Math.abs(dx) > slop && Math.abs(dx) > Math.abs(dy) * 1.5f) swiping = true
                    if (swiping) {
                        c.consume()
                        if (!live) {
                            target = swipeTarget(start, dx, size.width.toFloat(), total)
                            label(seekText(target - start) + "  ·  " + clock(target))
                        }
                    }
                }
                if (swiping) {
                    if (!live) s.seekTo(target)
                    else if (Math.abs(dx) > size.width / 5f) {
                        val i = s.index.intValue + if (dx < 0) 1 else -1
                        if (i in s.queue.indices) s.openAt(i)
                    }
                    touched = System.currentTimeMillis()
                }
            }
        }) {
        // The picture's box: the whole screen, or the chosen shape (16:9, 4:3, 21:9) fitted in it, made bigger by the zoom.
        val fit = s.fit.value
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize().clipToBounds(), contentAlignment = Alignment.Center) {
            val (bw, bh) = fitBox(fit, maxWidth.value, maxHeight.value)
            AndroidView(
                factory = { c ->
                    // A TextureView picture (from the layout): a SurfaceView's own layer may stay still on the car's screen
                    // while the sound plays on.
                    (android.view.LayoutInflater.from(c).inflate(com.alyoushw.watchhub.R.layout.car_player_view, null) as PlayerView).apply {
                        player = s.player()
                        layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                    }
                },
                update = {
                    it.resizeMode = when (fit.mode) {
                        FIT_FILL -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                        FIT_FIT -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                        else -> AspectRatioFrameLayout.RESIZE_MODE_FILL
                    }
                },
                onRelease = { it.player = null },
                modifier = Modifier.requiredSize(bw.dp, bh.dp),
            )
        }
        // A tap shows or hides the buttons; two on a side seek.
        Box(Modifier.fillMaxSize().pointerInput(live) { detectTapGestures { p -> onTap(p.x, size.width.toFloat()) } })
        if (s.buffering.value && s.message.value == null) CircularProgressIndicator(color = gold, modifier = Modifier.align(Alignment.Center).size(56.dp))
        s.message.value?.let {
            Text(it, color = TextMain, fontSize = 18.sp, modifier = Modifier.align(Alignment.Center).clip(RoundedCornerShape(14.dp)).background(Color(0xCC000000)).padding(18.dp))
        }
        // The car's own buttons (search, menu) sit over the top corner: the top buttons go below them, as on the pages.
        val carTop = with(LocalDensity.current) { (s.visible.value?.top ?: 0).toDp() }
        if (controls) {
            fun touch() { touched = System.currentTimeMillis() }
            Box(Modifier.fillMaxSize().background(Color(0x66000000)))
            // Top: close, title.
            Row(Modifier.fillMaxWidth().align(Alignment.TopCenter).padding(start = 14.dp, end = 14.dp, bottom = 14.dp, top = 14.dp + carTop),
                verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(item?.entry?.title.orEmpty(), color = TextMain, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    item?.entry?.subtitle?.let { Text(it, color = TextDim, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                }
                val audio = remember(s.tracksVersion.intValue) { s.tracks(C.TRACK_TYPE_AUDIO) }
                val text = remember(s.tracksVersion.intValue) { s.tracks(C.TRACK_TYPE_TEXT) }
                val video = remember(s.tracksVersion.intValue) { s.videoTracks() }
                val b = 48
                val gap = 8.dp
                if (text.isNotEmpty()) { RoundButton(PlayerIcons.Subtitles, gold, size = b) { touch(); s.panel.value = C.TRACK_TYPE_TEXT }; Spacer(Modifier.width(gap)) }
                if (video.size > 1) { RoundButton(PlayerIcons.Quality, gold, size = b, filled = !s.videoAuto()) { touch(); s.panel.value = C.TRACK_TYPE_VIDEO }; Spacer(Modifier.width(gap)) }
                if (audio.size > 1) { RoundButton(PlayerIcons.Audio, gold, size = b) { touch(); s.panel.value = C.TRACK_TYPE_AUDIO }; Spacer(Modifier.width(gap)) }
                RoundButton(PlayerIcons.Aspect, gold, size = b, filled = s.fit.value != VideoFit()) { touch(); s.fitPanel.value = true }
                Spacer(Modifier.width(gap))
                if (!live) { RoundButton(PlayerIcons.Speed, gold, size = b, filled = s.speed.floatValue != 1f) { touch(); s.panel.value = PANEL_SPEED }; Spacer(Modifier.width(gap)) }
                RoundButton(PlayerIcons.Sleep, gold, size = b, filled = s.sleepAt.longValue > 0L || s.sleepEnd.value) { touch(); s.panel.value = PANEL_SLEEP }
                Spacer(Modifier.width(gap))
                RoundButton(PlayerIcons.Info, gold, size = b) { touch(); s.panel.value = PANEL_INFO }
                Spacer(Modifier.width(gap))
                RoundButton(PlayerIcons.Lock, gold, size = b) { s.locked.value = true; controls = false; lockHint = System.currentTimeMillis() }
                // Back on the left end, where nothing of the car's covers it.
                Spacer(Modifier.width(gap))
                RoundButton(Icons.Filled.ArrowBack, gold, size = b, mirror = true) { s.back() }
            }
            // Middle: previous, back 10, play / pause, forward 10, next.
            Row(Modifier.align(Alignment.Center), horizontalArrangement = Arrangement.spacedBy(22.dp), verticalAlignment = Alignment.CenterVertically) {
                val hasPrev = s.index.intValue > 0
                val hasNext = s.index.intValue < s.queue.lastIndex
                // Right to left: «السابق» sits on the right.
                if (hasPrev) RoundButton(PlayerIcons.Previous, gold, size = 56, mirror = true) { touch(); s.openAt(s.index.intValue - 1) }
                if (!live) RoundButton(PlayerIcons.Replay, gold, size = 62) { touch(); s.seekBy(-10_000) }
                RoundButton(if (s.playing.value) PlayerIcons.Pause else Icons.Filled.PlayArrow, gold, size = 84, filled = true) { touch(); s.toggle() }
                if (!live) RoundButton(PlayerIcons.Forward, gold, size = 62) { touch(); s.seekBy(10_000) }
                if (hasNext) RoundButton(PlayerIcons.Next, gold, size = 56, mirror = true) { touch(); s.openAt(s.index.intValue + 1) }
            }
            // Bottom: the timeline (a tap on it jumps there).
            // Under it, as on the phone: where it is, the picture's quality, frames and coding, and the time left.
            val vod = !live && s.duration.longValue > 0
            Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp)) {
                var dragging by remember { mutableStateOf<Float?>(null) }
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    if (vod) Slider(
                        value = dragging ?: (s.position.longValue.toFloat() / s.duration.longValue).coerceIn(0f, 1f),
                        onValueChange = { touch(); dragging = it },
                        onValueChangeFinished = { dragging?.let { s.seekTo((it * s.duration.longValue).toLong()) }; dragging = null },
                        colors = SliderDefaults.colors(thumbColor = gold, activeTrackColor = gold, inactiveTrackColor = Color(0x55FFFFFF)),
                    )
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (vod) Text(clock(s.position.longValue), color = TextMain, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        val vf = s.videoFormat()
                        listOfNotNull(
                            vf?.let { heightLabel(it.width, it.height) }?.takeIf { it.isNotEmpty() },
                            vf?.let { fpsLabel(it.frameRate) },
                            codecName(vf?.sampleMimeType),
                        ).forEach { Badge(it) }
                        Spacer(Modifier.weight(1f))
                        if (vod) Text("-" + clock((s.duration.longValue - s.position.longValue).coerceAtLeast(0)), color = TextMain, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
        // How far a seek goes, in the app's gold.
        seekLabel?.let {
            Text(it, color = gold, fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.Center).padding(bottom = 140.dp)
                .clip(RoundedCornerShape(24.dp)).background(Color(0xB8000000)).padding(horizontal = 20.dp, vertical = 10.dp))
        }
        // «تخطي المقدمة»: on the left end above the timeline, shown with or without the other buttons.
        val skip = s.skipLabel.value
        if (skip != null && !s.locked.value && s.panel.value == null && !s.fitPanel.value) {
            Row(
                Modifier.align(Alignment.BottomEnd).padding(end = 20.dp, bottom = 96.dp)
                    .clip(RoundedCornerShape(26.dp)).background(Color(0xE6000000)).border(1.5.dp, gold, RoundedCornerShape(26.dp))
                    .carHit { touched = System.currentTimeMillis(); s.skipIntro() }
                    .clickable { touched = System.currentTimeMillis(); s.skipIntro() }
                    .padding(horizontal = 18.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(skip, color = TextMain, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.width(8.dp))
                Icon(PlayerIcons.Next, null, tint = gold, modifier = Modifier.size(22.dp).mirrored())
            }
        }
        s.panel.value?.let { type -> TrackPanel(s, type, gold) }
        if (s.fitPanel.value) FitPanel(s.fit.value, gold, onChange = s::setFit) { s.fitPanel.value = false }
        // Locked: touches only show the lock, and a tap on it opens.
        if (s.locked.value) {
            fun unlock() { s.locked.value = false; controls = true; touched = System.currentTimeMillis() }
            Box(Modifier.fillMaxSize().carHit { lockHint = System.currentTimeMillis() }
                .pointerInput(Unit) { detectTapGestures { lockHint = System.currentTimeMillis() } }) {
                if (showLock) Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.carHit { unlock() }) { RoundButton(PlayerIcons.Lock, gold, size = 72, filled = true) { unlock() } }
                    Spacer(Modifier.height(10.dp))
                    Text("الشاشة مقفلة، اضغط القفل لفتحها", color = TextMain, fontSize = 16.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.clip(RoundedCornerShape(16.dp)).background(Color(0xB8000000)).padding(horizontal = 16.dp, vertical = 8.dp))
                }
            }
        }
    }
}

/** A small label under the timeline (720p, 24fps, H.264). */
@Composable
private fun Badge(text: String) {
    Text(text, color = TextMain, fontSize = 14.sp, fontWeight = FontWeight.Bold,
        modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(Color(0x40FFFFFF)).padding(horizontal = 9.dp, vertical = 4.dp))
}

internal const val PANEL_SPEED = 100
internal const val PANEL_SLEEP = 101
internal const val PANEL_INFO = 102

// ---------------------------------------------------------------------------------------------
// The picture's shape and size (the subscriptions' player and YouTube)
// ---------------------------------------------------------------------------------------------

internal const val FIT_FIT = 0
internal const val FIT_FILL = 1
internal const val FIT_STRETCH = 2
/** The fixed shapes: 16:9, 4:3, 21:9. */
internal val FitRatios = mapOf(3 to 16f / 9f, 4 to 4f / 3f, 5 to 21f / 9f)
internal val FitNames = listOf("ملائمة", "ملء الشاشة", "تمديد", "16:9", "4:3", "21:9")

/** How a video fills the screen: [mode] 0 fit, 1 fill (cut the edges), 2 stretch, 3 16:9, 4 4:3, 5 21:9; [zoom] 100–150 %. */
data class VideoFit(val mode: Int = FIT_FIT, val zoom: Int = 100) {
    fun encode() = "$mode,$zoom"
    companion object {
        fun decode(s: String?): VideoFit {
            val p = s?.split(',') ?: return VideoFit()
            return VideoFit(p.getOrNull(0)?.toIntOrNull()?.takeIf { it in 0..5 } ?: FIT_FIT, p.getOrNull(1)?.toIntOrNull()?.coerceIn(100, 150) ?: 100)
        }
    }
}

/** The picture's box on a [w]×[h] screen: the whole screen, or the fixed shape fitted in it; times the zoom. */
internal fun fitBox(f: VideoFit, w: Float, h: Float): Pair<Float, Float> {
    val z = f.zoom / 100f
    val r = FitRatios[f.mode] ?: return w * z to h * z
    if (w <= 0f || h <= 0f) return w to h
    val (bw, bh) = if (w / h > r) h * r to h else w to w / r
    return bw * z to bh * z
}

/**
 * The same for YouTube's video in the page, as in the phone app: one style rule (!important) sizes and places only the
 * playing video inside YouTube's player (not a scale over it, which YouTube kept undoing and which stopped its swipe up
 * for suggested videos). Kept on while YouTube changes videos.
 */
internal fun ytFitJs(f: VideoFit): String {
    val mode = when (f.mode) { FIT_FIT -> "orig"; FIT_FILL -> "cover"; FIT_STRETCH -> "stretch"; else -> "ratio" }
    val r = FitRatios[f.mode] ?: 0f
    return CarPictureJs + "\nwindow.__wh.set({mode:'$mode',ratio:$r,zoom:${f.zoom / 100f}});"
}

internal const val CarPictureJs = """(function(){
  if (window.__wh) { window.__wh.apply(); return; }
  var s = {mode:'orig', ratio:0, zoom:1};
  function apply(){
    var vs = document.querySelectorAll('video'), v = null, best = 0;
    for (var i = 0; i < vs.length; i++) {
      var a = vs[i].clientWidth * vs[i].clientHeight;
      if (a > best) { best = a; v = vs[i]; }
    }
    for (var j = 0; j < vs.length; j++) if (vs[j] !== v && vs[j].hasAttribute('data-whfit')) vs[j].removeAttribute('data-whfit');
    var css = '';
    if (v && v.videoWidth && v.videoHeight) {
      var box = v.closest('.html5-video-player') || v.parentElement || document.body;
      var W = box.clientWidth || innerWidth, H = box.clientHeight || innerHeight;
      var vw = v.videoWidth, vh = v.videoHeight;
      var f = Math.min(W / vw, H / vh), pw = vw * f, ph = vh * f, sx = 1, sy = 1;
      if (s.mode === 'cover') { sx = sy = Math.max(W / pw, H / ph); }
      else if (s.mode === 'stretch') { sx = W / pw; sy = H / ph; }
      else if (s.mode === 'ratio' && s.ratio > 0) { var h = Math.min(H, W / s.ratio); sx = h * s.ratio / pw; sy = h / ph; }
      sx *= s.zoom; sy *= s.zoom;
      if (isFinite(sx) && isFinite(sy) && (Math.abs(sx - 1) > 0.002 || Math.abs(sy - 1) > 0.002)) {
        var tw = pw * sx, th = ph * sy;
        var par = v.offsetParent || box, br = box.getBoundingClientRect(), pr = par.getBoundingClientRect();
        var r1 = function(x){ return Math.round(x * 10) / 10; };
        var left = r1(br.left - pr.left + (W - tw) / 2), top = r1(br.top - pr.top + (H - th) / 2);
        if (!v.hasAttribute('data-whfit')) v.setAttribute('data-whfit', '');
        css = 'video[data-whfit]{position:absolute !important;object-fit:fill !important;transform:none !important;' +
          'width:' + r1(tw) + 'px !important;height:' + r1(th) + 'px !important;left:' + left + 'px !important;top:' + top + 'px !important}';
      }
    }
    var st = document.getElementById('__whfit');
    if (!st) {
      if (!css) return;
      st = document.createElement('style');
      st.id = '__whfit';
      (document.head || document.documentElement).appendChild(st);
    }
    if (st.textContent !== css) st.textContent = css;
  }
  window.__wh = { set: function(o){ for (var k in o) s[k] = o[k]; apply(); }, apply: apply };
  setInterval(function(){ try { apply(); } catch (x) {} }, 700);
})();"""

/**
 * Full screen on play (once per video, when `window.__whAuto` is on). YouTube allows full screen only right after a
 * tap, so the page asks the app for one tap (`WHFull.tap`); that tap, held back from YouTube, asks for full screen.
 */
internal const val CarAutoFullJs = """(function(){
  if (window.__whFs) return; window.__whFs = 1;
  var done = '', want = null;
  function full(){
    var p = want; want = null;
    if (!p || document.fullscreenElement || document.webkitFullscreenElement) return;
    try {
      var r = p.requestFullscreen ? p.requestFullscreen() : (p.webkitRequestFullscreen && p.webkitRequestFullscreen());
      if (r && r.catch) r.catch(function(){});
    } catch (x) {}
  }
  function hold(e){ if (want) { e.preventDefault(); e.stopImmediatePropagation(); } }
  document.addEventListener('touchstart', hold, {capture: true, passive: false});
  document.addEventListener('touchend', function(e){ if (want) { hold(e); full(); } }, {capture: true, passive: false});
  document.addEventListener('click', function(e){ if (want) { hold(e); full(); } }, true);
  document.addEventListener('playing', function(e){
    try {
      var v = e.target;
      if (!window.__whAuto || !v || v.tagName !== 'VIDEO') return;
      if (location.pathname.indexOf('/watch') !== 0) return;
      if (document.fullscreenElement || document.webkitFullscreenElement) return;
      var id = location.search;
      if (id === done) return;
      done = id;
      want = v.closest('.html5-video-player') || v.closest('#player-container-id') || v.parentElement || v;
      setTimeout(function(){ want = null; }, 3000);
      if (window.WHFull) WHFull.tap(); else full();
    } catch (x) {}
  }, true);
})();"""

/**
 * Seeking on the video: two taps on its right side go forward `__whSeek.step` seconds, on its left side back (each
 * more tap one more step); a sideways swipe seeks (the whole width = 90 seconds). A gold label shows how far.
 * The car's taps come slower than a finger's, so two taps may be up to 0.7 seconds apart.
 */
internal const val CarSeekJs = """(function(){
  if (window.__whSk) return; window.__whSk = 1;
  var lastT = 0, lastSide = 0, count = 0, sx = 0, sy = 0, start = 0, swiping = false, sv = null, label = null, hideT = 0;
  function cfg(){ return window.__whSeek || {tap: true, swipe: true, step: 10}; }
  function playerOf(t){ return t && t.closest ? t.closest('.html5-video-player, #player-container-id, ytm-player') : null; }
  function videoAt(t){
    var p = playerOf(t);
    var v = p ? p.querySelector('video') : (t && t.tagName === 'VIDEO' ? t : null);
    return v && v.duration ? v : null;
  }
  function show(text){
    var host = document.fullscreenElement || document.webkitFullscreenElement || document.body;
    if (!label) {
      label = document.createElement('div');
      label.style.cssText = 'position:fixed;left:50%;top:42%;transform:translate(-50%,-50%);z-index:2147483647;' +
        'background:rgba(0,0,0,.72);color:#E8A93E;font:bold 22px sans-serif;padding:10px 20px;border-radius:24px;pointer-events:none';
    }
    if (label.parentNode !== host) host.appendChild(label);
    label.textContent = text;
    label.style.display = 'block';
    clearTimeout(hideT);
    hideT = setTimeout(function(){ label.style.display = 'none'; }, 900);
  }
  function fmt(s){ s = Math.round(s); return (s >= 0 ? '+' : '-') + Math.abs(s) + ' ث'; }
  window.__whSeekFmt = fmt;
  // The chosen picture quality (0 = YouTube decides), set on the player as each video starts and when it is changed.
  var QN = {144:'tiny',240:'small',360:'medium',480:'large',720:'hd720',1080:'hd1080',1440:'hd1440',2160:'hd2160'}, qSet = false;
  function applyQ(t){
    var name = QN[cfg().q || 0];
    var p = document.getElementById('movie_player') || (t && t.closest ? t.closest('.html5-video-player') : null);
    if (!p) return;
    try {
      if (name) { if (p.setPlaybackQualityRange) p.setPlaybackQualityRange(name, name); if (p.setPlaybackQuality) p.setPlaybackQuality(name); qSet = true; }
      else if (qSet) { if (p.setPlaybackQualityRange) p.setPlaybackQualityRange('auto', 'auto'); qSet = false; }
    } catch (x) {}
  }
  window.__whQ = function(){ applyQ(document.querySelector('video')); };
  document.addEventListener('playing', function(e){ applyQ(e.target); }, true);
  document.addEventListener('touchstart', function(e){
    if (e.touches.length !== 1) { sv = null; return; }
    var t = e.touches[0];
    sv = videoAt(e.target);
    sx = t.clientX; sy = t.clientY; swiping = false;
    if (sv) start = sv.currentTime;
  }, {capture: true, passive: true});
  document.addEventListener('touchmove', function(e){
    if (!sv || !cfg().swipe || e.touches.length !== 1) return;
    var t = e.touches[0], dx = t.clientX - sx, dy = t.clientY - sy;
    if (!swiping && Math.abs(dx) > 30 && Math.abs(dx) > Math.abs(dy) * 1.5) swiping = true;
    if (swiping) {
      e.preventDefault(); e.stopImmediatePropagation();
      show(fmt(dx / innerWidth * 90));
    }
  }, {capture: true, passive: false});
  document.addEventListener('touchend', function(e){
    var v = sv; sv = null;
    if (!v) return;
    var t = e.changedTouches[0];
    if (swiping) {
      e.preventDefault(); e.stopImmediatePropagation();
      v.currentTime = Math.max(0, Math.min(v.duration - 1, start + (t.clientX - sx) / innerWidth * 90));
      swiping = false;
      return;
    }
    if (!cfg().tap || Math.abs(t.clientX - sx) > 20 || Math.abs(t.clientY - sy) > 20) return;
    var r = (playerOf(e.target) || v).getBoundingClientRect();
    var x = t.clientX - r.left, side = x > r.width * 0.6 ? 1 : (x < r.width * 0.4 ? -1 : 0);
    var now = Date.now();
    if (side !== 0 && side === lastSide && now - lastT < 700) {
      e.preventDefault(); e.stopImmediatePropagation();
      count++;
      var step = cfg().step || 10;
      v.currentTime = Math.max(0, Math.min(v.duration - 1, v.currentTime + side * step));
      show(fmt(side * step * count));
    } else {
      count = 0;
    }
    lastT = now; lastSide = side;
  }, {capture: true, passive: false});
})();"""

/**
 * `(ratio) => …`: the TV look sizes its picture from the page's height, which the car's page reported wrong (the picture
 * filled only part of it). The page's height is given from its width and its real shape, and the picture is redrawn.
 */
internal const val CarTvViewportJs = """function(r){
  window.__whR = r;
  if (!window.__whVH) {
    window.__whVH = 1;
    var d = Object.getOwnPropertyDescriptor(window, 'innerWidth') || Object.getOwnPropertyDescriptor(Window.prototype, 'innerWidth');
    var dh = Object.getOwnPropertyDescriptor(window, 'innerHeight') || Object.getOwnPropertyDescriptor(Window.prototype, 'innerHeight');
    if (!d || !d.get || !dh || !dh.get) return;
    Object.defineProperty(window, 'innerHeight', {configurable: true, get: function(){
      var w = d.get.call(window), h = dh.get.call(window);
      return window.__whR > 0 && w > 0 ? Math.round(w / window.__whR) : h;
    }});
  }
  dispatchEvent(new Event('resize'));
}"""

/** `(next) => …`: the next / previous video (previous restarts the video first when it has played over 5 seconds). */
internal const val CarStepJs = """function(next){
  function tap(sel){ var b = document.querySelector(sel); if (b && b.getClientRects().length) { b.click(); return true; } return false; }
  var v = document.querySelector('video');
  if (next) {
    if (tap('.ytp-next-button:not([aria-disabled="true"])')) return;
    if (tap('button[aria-label*="Next" i], button[aria-label*="التالي"]')) return;
    if (location.pathname.indexOf('/watch') !== 0) return;
    var a = document.querySelector('ytm-video-with-context-renderer a[href*="/watch"], ytm-compact-video-renderer a[href*="/watch"], ytd-compact-video-renderer a[href*="/watch"], #related a[href*="/watch"]');
    if (a) a.click();
  } else {
    if (v && v.currentTime > 5) { v.currentTime = 0; return; }
    if (tap('.ytp-prev-button:not([aria-disabled="true"])')) return;
    if (tap('button[aria-label*="Previous" i], button[aria-label*="السابق"]')) return;
    history.back();
  }
}"""

/** «أبعاد الصورة»: the six shapes and a zoom bar, over the bottom of the picture. */
@Composable
private fun FitPanel(f: VideoFit, gold: Color, onChange: (VideoFit) -> Unit, onClose: () -> Unit) {
    // The dim background closes on a tap (a tap, not a clickable: it must not take the focus).
    Box(Modifier.fillMaxSize().background(Color(0x55000000)).carHit(onClose).pointerInput(Unit) { detectTapGestures { onClose() } }) {
        Column(
            Modifier.align(Alignment.BottomCenter).padding(bottom = 16.dp).width(600.dp).clip(RoundedCornerShape(20.dp))
                .background(Color(0xF01A1815)).border(1.dp, Line, RoundedCornerShape(20.dp))
                .carHit(null).pointerInput(Unit) { detectTapGestures { } }.padding(16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("أبعاد الصورة", color = TextMain, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.weight(1f))
                Text("رجوع للأصل", color = gold, fontSize = 14.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.clip(RoundedCornerShape(50)).border(1.dp, gold, RoundedCornerShape(50)).carHit { onChange(VideoFit()) }.clickable { onChange(VideoFit()) }
                        .padding(horizontal = 14.dp, vertical = 6.dp))
            }
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FitNames.forEachIndexed { i, name ->
                    val on = f.mode == i
                    Column(
                        Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(if (on) gold.copy(alpha = 0.16f) else CardBg)
                            .border(if (on) 2.dp else 1.dp, if (on) gold else Line, RoundedCornerShape(14.dp))
                            .carHit { onChange(f.copy(mode = i)) }.clickable { onChange(f.copy(mode = i)) }.padding(vertical = 10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        // The shape, drawn: a frame of that shape (dashed for «stretch»).
                        val (w, h) = when (i) { FIT_FIT -> 30 to 17; FIT_FILL -> 36 to 24; FIT_STRETCH -> 38 to 20; 3 -> 34 to 19; 4 -> 26 to 20; else -> 38 to 16 }
                        val c = if (on) gold else TextMain
                        Box(Modifier.size(40.dp, 26.dp), contentAlignment = Alignment.Center) {
                            Box(Modifier.size(w.dp, h.dp).border(if (i == FIT_FILL) 3.dp else 2.dp, c, RoundedCornerShape(3.dp)))
                            if (i == FIT_STRETCH) Icon(CarIcons.Expand, null, tint = c, modifier = Modifier.size(14.dp))
                        }
                        Text(name, color = c, fontSize = 13.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium, maxLines = 1)
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("تكبير", color = TextDim, fontSize = 14.sp)
                Spacer(Modifier.width(10.dp))
                Slider(
                    value = f.zoom.toFloat(), onValueChange = { onChange(f.copy(zoom = (Math.round(it / 5f) * 5).coerceIn(100, 150))) },
                    valueRange = 100f..150f, steps = 9, modifier = Modifier.weight(1f),
                    colors = SliderDefaults.colors(thumbColor = gold, activeTrackColor = gold, inactiveTrackColor = Line),
                )
                Spacer(Modifier.width(10.dp))
                Text("${f.zoom}%", color = gold, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun TrackPanel(s: CarUiState, type: Int, gold: Color) {
    val tracks = remember(s.tracksVersion.intValue, type) { if (type == C.TRACK_TYPE_AUDIO || type == C.TRACK_TYPE_TEXT) s.tracks(type) else emptyList() }
    val video = remember(s.tracksVersion.intValue, type) { if (type == C.TRACK_TYPE_VIDEO) s.videoTracks() else emptyList() }
    val off = type == C.TRACK_TYPE_TEXT && s.textOff()
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    // The dim background closes on a tap (a tap, not a clickable: it must not take the focus).
    Box(Modifier.fillMaxSize().background(Color(0x99000000)).carHit { s.panel.value = null }.pointerInput(Unit) { detectTapGestures { s.panel.value = null } }) {
        Column(Modifier.align(Alignment.CenterStart).width(340.dp).fillMaxHeight().background(Color(0xF01A1815))
            .carHit(null).pointerInput(Unit) { detectTapGestures { } }.padding(14.dp)) {
            val title = when (type) {
                C.TRACK_TYPE_AUDIO -> "الصوت"; C.TRACK_TYPE_TEXT -> "الترجمة"; C.TRACK_TYPE_VIDEO -> "الجودة"
                PANEL_SPEED -> "سرعة التشغيل"; PANEL_SLEEP -> "مؤقت النوم"; else -> "معلومات الفيديو"
            }
            Text(title, color = TextMain, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.padding(bottom = 8.dp))
            // The car's swipes scroll this list while it is open.
            LazyColumn(Modifier.carModalDrag(s) { scope.launch { list.animateScrollBy(it) } }, state = list, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                when (type) {
                    C.TRACK_TYPE_VIDEO -> {
                        val auto = s.videoAuto()
                        val now = s.videoFormat()?.let { heightLabel(it.width, it.height) }.orEmpty()
                        item { TrackRow(if (auto && now.isNotEmpty()) "تلقائي ($now)" else "تلقائي", auto, gold) { s.pickVideo(null) } }
                        items(video) { t -> TrackRow(t.label, !auto && t.selected, gold) { s.pickVideo(t) } }
                    }
                    PANEL_SPEED -> items(Speeds) { v -> TrackRow(speedLabel(v), s.speed.floatValue == v, gold) { s.setSpeed(v) } }
                    PANEL_SLEEP -> {
                        val at = s.sleepAt.longValue
                        val left = if (at > 0L) ((at - System.currentTimeMillis()) / 60_000L + 1).coerceAtLeast(1) else 0L
                        if (left > 0L) item { Text("يوقف بعد $left دقيقة", color = gold, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(4.dp)) }
                        if (s.sleepEnd.value) item { Text("يوقف في نهاية هذه الحلقة", color = gold, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(4.dp)) }
                        items(SleepChoices) { m ->
                            val on = when (m) { 0 -> at == 0L && !s.sleepEnd.value; -1 -> s.sleepEnd.value; else -> false }
                            TrackRow(sleepLabel(m), on, gold) { s.setSleep(m) }
                        }
                    }
                    PANEL_INFO -> items(videoInfo(s)) { (k, v) ->
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(CardBg).padding(horizontal = 14.dp, vertical = 10.dp)) {
                            Text(k, color = TextDim, fontSize = 14.sp, modifier = Modifier.width(110.dp))
                            Text(v, color = TextMain, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        }
                    }
                    else -> {
                        if (type == C.TRACK_TYPE_TEXT) item { TrackRow("بدون ترجمة", off, gold) { s.pickTrack(type, null) } }
                        items(tracks) { t -> TrackRow(t.label, t.selected && !off, gold) { s.pickTrack(type, t) } }
                    }
                }
            }
        }
    }
}

/** The details of what is playing, as label and value. */
@OptIn(UnstableApi::class)
private fun videoInfo(s: CarUiState): List<Pair<String, String>> {
    val e = s.current()?.entry
    val v = s.videoFormat()
    val a = s.audioFormat()
    val out = ArrayList<Pair<String, String>>()
    e?.title?.takeIf { it.isNotBlank() }?.let { out += "الاسم" to it }
    e?.subtitle?.takeIf { it.isNotBlank() }?.let { out += "الحلقة" to it }
    if (v != null && v.height > 0) out += "الدقة" to "${heightLabel(v.width, v.height)} (${v.width}×${v.height})"
    v?.let { fpsLabel(it.frameRate) }?.let { out += "الإطارات" to it }
    codecName(v?.sampleMimeType)?.let { out += "ترميز الصورة" to it }
    v?.bitrate?.takeIf { it > 0 }?.let { out += "جودة البث" to "%.1f ميغابت".format(it / 1_000_000f) }
    if (a != null) {
        val ch = when { a.channelCount >= 8 -> "7.1"; a.channelCount >= 6 -> "5.1"; a.channelCount == 2 -> "ستيريو"; a.channelCount == 1 -> "أحادي"; else -> null }
        listOfNotNull(codecName(a.sampleMimeType), ch).joinToString(" · ").takeIf { it.isNotBlank() }?.let { out += "الصوت" to it }
    }
    if (e?.isLive != true && s.duration.longValue > 0) out += "المدة" to clock(s.duration.longValue)
    if (s.speed.floatValue != 1f) out += "السرعة" to speedLabel(s.speed.floatValue)
    if (out.isEmpty()) out += "الحالة" to "لم يبدأ التشغيل بعد"
    return out
}

@Composable
private fun TrackRow(label: String, on: Boolean, gold: Color, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(if (on) gold.copy(alpha = 0.16f) else CardBg).carHit(onClick).clickable(onClick = onClick)
        .padding(horizontal = 14.dp, vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = if (on) gold else TextMain, fontSize = 16.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal, modifier = Modifier.weight(1f))
        if (on) Icon(Icons.Filled.Check, null, tint = gold, modifier = Modifier.size(22.dp))
    }
}

// ---------------------------------------------------------------------------------------------
// YouTube: the same interface as the app's YouTube tab on the phone (so the same sign-in, history and resume)
// ---------------------------------------------------------------------------------------------

/** YouTube's three looks, as on the phone: name, browser, address. */
internal val YtInterfaces = listOf(
    Triple("العادية", "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36", "https://www.youtube.com"),
    Triple("التلفاز", "Mozilla/5.0 (Linux; Tizen 6.5) AppleWebKit/537.36 (KHTML, like Gecko) 85.0.4183.93/6.5 TV Safari/537.36 SMART-TV", "https://www.youtube.com/tv"),
    Triple("الجوال", "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36", "https://m.youtube.com"),
)

/** The look the car opens: its own choice once made, else the phone's (where the user signed in), else the phone look. */
internal fun ytStartInterface(carChoice: Int?, phoneChoice: Int?): Int =
    (carChoice ?: phoneChoice ?: 2).let { if (it in YtInterfaces.indices) it else 2 }

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun YouTubePage(s: CarUiState, gold: Color) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("youtube", android.content.Context.MODE_PRIVATE) }
    var ui by remember {
        mutableIntStateOf(ytStartInterface(prefs.getInt("car_ui", -1).takeIf { it >= 0 }, prefs.getInt("ui3", -1).takeIf { it >= 0 }))
    }
    // The same page size as the app's YouTube on the phone.
    var zoom by remember { mutableFloatStateOf(prefs.getFloat("car_page", 0.75f)) }
    // Google refuses e-mail sign-in inside apps: as in the phone app, sign in with a code through the TV look.
    var signIn by remember { mutableStateOf(false) }
    /** Google's sign-in page is open: a spare «سجّل بالرمز» shows under it. */
    var onGoogle by remember { mutableStateOf(false) }
    val tv = YtInterfaces[ui].third.endsWith("/tv")
    val web = remember { mutableStateOf<WebView?>(null) }
    fun key(code: Int) {
        val w = web.value ?: return
        w.requestFocus()
        w.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
        w.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
    }
    // The TV look draws a 16:9 picture sized from the page's height: the page is given exactly that shape, 540 points
    // high (as a TV's own screen), scaled to the car screen's full height.
    var tvHeightPx by remember { mutableIntStateOf(0) }
    /** The TV page's real width ÷ height, told to the page (it measured its height wrong in the car). */
    var tvRatio by remember { mutableFloatStateOf(0f) }
    /** A video plays in the TV look: it takes the whole page and the buttons hide until a touch. */
    var tvWatch by remember { mutableStateOf(false) }
    fun scale(w: WebView) {
        if (tv) {
            w.settings.useWideViewPort = false; w.settings.loadWithOverviewMode = false
            w.setInitialScale(if (tvHeightPx > 0) Math.round(tvHeightPx * 100f / 540f).coerceAtLeast(1) else 0)
        }
        else {
            w.settings.useWideViewPort = false; w.settings.loadWithOverviewMode = false
            w.setInitialScale(Math.round(w.resources.displayMetrics.density * 100 * zoom))
        }
    }
    DisposableEffect(ui) {
        var last = 0L
        s.youtubeBack = {
            val w = web.value
            when {
                s.ytFull.value != null -> { w?.evaluateJavascript("document.exitFullscreen && document.exitFullscreen()", null); s.ytFull.value = null; s.ytFullDone?.onCustomViewHidden(); true }
                tv -> { val now = System.currentTimeMillis(); if (now - last < 1500) false else { last = now; key(KeyEvent.KEYCODE_ESCAPE); true } }
                w?.canGoBack() == true -> { w.goBack(); true }
                else -> false
            }
        }
        s.youtubeHome = {
            val w = web.value
            if (s.ytFull.value != null) { w?.evaluateJavascript("document.exitFullscreen && document.exitFullscreen()", null); s.ytFull.value = null; s.ytFullDone?.onCustomViewHidden() }
            w?.loadUrl(ytPageUrl(ui, "home"))
        }
        onDispose { s.youtubeBack = null; s.youtubeHome = null; s.ytFull.value = null; web.value?.destroy(); web.value = null }
    }
    val shared = CarLink.shared.value
    LaunchedEffect(shared, web.value) {
        val w = web.value
        if (shared != null && w != null) { CarLink.shared.value = null; s.ytFull.value = null; w.loadUrl(carWebUrl(shared, ui)) }
    }
    // A search typed on the car's or the phone's keyboard opens YouTube's results.
    val pending = s.ytSearch.value
    LaunchedEffect(pending, web.value) {
        val w = web.value
        if (pending != null && w != null) { s.ytSearch.value = null; s.ytFull.value = null; w.loadUrl(ytPageUrl(ui, "search", pending)) }
    }
    // The video's shape and zoom (one choice for YouTube, kept for every video and every visit).
    val ytFit by s.ytFit
    LaunchedEffect(ytFit, web.value) { web.value?.evaluateJavascript(ytFitJs(ytFit), null) }
    // Full screen on play and seeking on the video (phone and regular looks): the tools' settings.
    val autoFull = s.tools.autoFull
    val seekTap = s.tools.seekTap
    val seekSwipe = s.tools.seekSwipe
    val seekStep = s.tools.seekStep
    fun install(w: WebView) {
        w.evaluateJavascript(ytFitJs(ytFit), null)
        if (tv) { if (tvRatio > 0f) w.evaluateJavascript("($CarTvViewportJs)($tvRatio)", null); return }
        w.evaluateJavascript(CarAutoFullJs, null)
        w.evaluateJavascript("window.__whAuto=${autoFull.value}", null)
        w.evaluateJavascript(CarSeekJs, null)
        w.evaluateJavascript(ytSeekJs(seekTap.value, seekSwipe.value, seekStep.intValue, s.tools.quality.intValue), null)
    }
    // The buttons over the page show on a touch and hide by themselves.
    var chrome by remember { mutableStateOf(true) }
    var touched by remember { mutableLongStateOf(0L) }
    LaunchedEffect(touched, chrome, s.fitPanel.value, s.toolSettings.value) {
        if (chrome && !s.fitPanel.value && !s.toolSettings.value) { delay(4500); chrome = false }
    }
    // A changed setting reaches the page at once.
    LaunchedEffect(autoFull.value, seekTap.value, seekSwipe.value, seekStep.intValue, s.tools.quality.intValue) { web.value?.let { install(it) } }
    fun poke() { touched = System.currentTimeMillis(); chrome = true }
    // Any touch, on the page or on the full-screen video, brings the buttons back.
    LaunchedEffect(s.ytTouch.longValue) { if (s.ytTouch.longValue != 0L) poke() }
    // The steering wheel: next / previous video and play / pause go to the video on the page.
    fun videoStep(next: Boolean) {
        val w = web.value ?: return
        if (tv) { key(if (next) KeyEvent.KEYCODE_MEDIA_NEXT else KeyEvent.KEYCODE_MEDIA_PREVIOUS); return }
        w.evaluateJavascript("($CarStepJs)($next)", null)
    }
    fun playPause(play: Boolean?) {
        val w = web.value ?: return
        if (tv) {
            key(when (play) { true -> KeyEvent.KEYCODE_MEDIA_PLAY; false -> KeyEvent.KEYCODE_MEDIA_PAUSE; null -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE })
            return
        }
        val js = when (play) { true -> "v.play()"; false -> "v.pause()"; null -> "v.paused ? v.play() : v.pause()" }
        w.evaluateJavascript("(function(){var v=document.querySelector('video');if(v){$js}})()", null)
    }
    DisposableEffect(tv) {
        // The car sends the wheel's buttons to the app holding a media session: this page holds one while it is open.
        val session = runCatching {
            android.media.session.MediaSession(context.applicationContext, "WatchHubCarYouTube").apply {
                setCallback(object : android.media.session.MediaSession.Callback() {
                    override fun onSkipToNext() = videoStep(true)
                    override fun onSkipToPrevious() = videoStep(false)
                    override fun onPlay() = playPause(true)
                    override fun onPause() = playPause(false)
                    override fun onStop() = playPause(false)
                    override fun onMediaButtonEvent(intent: android.content.Intent): Boolean {
                        @Suppress("DEPRECATION")
                        val e = intent.getParcelableExtra<KeyEvent>(android.content.Intent.EXTRA_KEY_EVENT)
                        if (e == null || e.action != KeyEvent.ACTION_DOWN || e.repeatCount != 0) return super.onMediaButtonEvent(intent)
                        when (e.keyCode) {
                            KeyEvent.KEYCODE_MEDIA_NEXT -> videoStep(true)
                            KeyEvent.KEYCODE_MEDIA_PREVIOUS -> videoStep(false)
                            KeyEvent.KEYCODE_MEDIA_PLAY -> playPause(true)
                            KeyEvent.KEYCODE_MEDIA_PAUSE -> playPause(false)
                            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_HEADSETHOOK -> playPause(null)
                            else -> return super.onMediaButtonEvent(intent)
                        }
                        return true
                    }
                })
                val p = android.media.session.PlaybackState.ACTION_PLAY or android.media.session.PlaybackState.ACTION_PAUSE or
                    android.media.session.PlaybackState.ACTION_PLAY_PAUSE or android.media.session.PlaybackState.ACTION_SKIP_TO_NEXT or
                    android.media.session.PlaybackState.ACTION_SKIP_TO_PREVIOUS or android.media.session.PlaybackState.ACTION_STOP
                setPlaybackState(android.media.session.PlaybackState.Builder().setActions(p)
                    .setState(android.media.session.PlaybackState.STATE_PLAYING, 0L, 1f).build())
                isActive = true
            }
        }.getOrNull()
        onDispose { runCatching { session?.release() } }
    }
    // A quick swipe from the car scrolls the phone and regular looks smoothly.
    DisposableEffect(tv) {
        s.fling = { vx, vy -> web.value?.let { w -> if (!tv) w.post { w.flingScroll(-vx.toInt(), -vy.toInt()) } }; poke() }
        onDispose { s.fling = null; s.dragArea = null }
    }
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize().anyTouch { poke() }) {
        // The TV look: its 16:9 picture over the whole height, beside the side rail; its buttons in the space left over.
        val stageW = if (tv) minOf(maxWidth, maxHeight * 16f / 9f) else maxWidth
        val stageH = if (tv) minOf(maxHeight, maxWidth * 9f / 16f) else maxHeight
        val tvBand = tv && !tvWatch && maxWidth - stageW >= 250.dp
        LaunchedEffect(tvBand) { s.ytBand.value = tvBand }
        DisposableEffect(Unit) { onDispose { s.ytBand.value = false } }
        val fill = !tv || tvWatch || !tvBand
        val ratio = (if (tv && !fill) stageW / stageH else maxWidth / maxHeight).takeIf { it.isFinite() && it > 0f } ?: 0f
        if (tv && tvRatio == 0f) tvRatio = ratio
        LaunchedEffect(ratio, tv) {
            if (tv && ratio > 0f && ratio != tvRatio) { tvRatio = ratio; web.value?.evaluateJavascript("($CarTvViewportJs)($ratio)", null) }
        }
        val stagePx = with(LocalDensity.current) { stageH.roundToPx() }
        if (tv && tvHeightPx == 0) tvHeightPx = stagePx
        // The car's visible area changed size: the TV page is laid out again for it.
        LaunchedEffect(stagePx, tv) {
            if (tv && Math.abs(stagePx - tvHeightPx) > 4) { tvHeightPx = stagePx; web.value?.let { scale(it); it.reload() } }
        }
        androidx.compose.runtime.key(ui) {
            AndroidView(
                factory = { c ->
                    WebView(c).apply {
                        setBackgroundColor(android.graphics.Color.BLACK)
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.mediaPlaybackRequiresUserGesture = false
                        settings.setSupportZoom(false)
                        settings.userAgentString = YtInterfaces[ui].second
                        CookieManager.getInstance().setAcceptCookie(true)
                        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                        webChromeClient = object : WebChromeClient() {
                            // YouTube's full-screen button: the video over the whole car screen.
                            override fun onShowCustomView(view: android.view.View, callback: CustomViewCallback) {
                                s.ytFullDone = callback; s.ytFull.value = view
                            }
                            override fun onHideCustomView() { s.ytFull.value = null; s.ytFullDone = null }
                        }
                        webViewClient = object : WebViewClient() {
                            override fun onPageStarted(view: WebView, url: String?, favicon: android.graphics.Bitmap?) {
                                tvWatch = tv && url?.contains("#/watch") == true
                                onGoogle = url?.let { android.net.Uri.parse(it).host } == "accounts.google.com"
                            }
                            override fun onPageFinished(view: WebView, url: String?) {
                                onGoogle = url?.let { android.net.Uri.parse(it).host } == "accounts.google.com"
                                install(view)
                                view.evaluateJavascript(CarTypeJs, null)
                            }
                            // YouTube moves between videos without loading a page.
                            override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
                                tvWatch = tv && url?.contains("#/watch") == true
                                install(view)
                                view.evaluateJavascript(CarTypeJs, null)
                            }
                        }
                        // The page asks for one tap (YouTube goes full screen only after a tap): tapped here, held back from YouTube.
                        var lastFull = 0L
                        addJavascriptInterface(object {
                            @android.webkit.JavascriptInterface
                            fun tap() {
                                post {
                                    val now = android.os.SystemClock.uptimeMillis()
                                    if (!autoFull.value || tv || now - lastFull < 3_000 || width == 0) return@post
                                    lastFull = now
                                    val x = width / 2f
                                    val y = height / 3f
                                    val down = android.view.MotionEvent.obtain(now, now, android.view.MotionEvent.ACTION_DOWN, x, y, 0)
                                    dispatchTouchEvent(down)
                                    down.recycle()
                                    postDelayed({
                                        val up = android.view.MotionEvent.obtain(now, android.os.SystemClock.uptimeMillis(), android.view.MotionEvent.ACTION_UP, x, y, 0)
                                        dispatchTouchEvent(up)
                                        up.recycle()
                                    }, 40)
                                }
                            }
                        }, "WHFull")
                        // The car screen has no keyboard of its own for a web page: a tapped text box opens the car's / phone's.
                        var lastAsk = 0L
                        addJavascriptInterface(object {
                            @android.webkit.JavascriptInterface
                            fun type(kind: String, value: String, label: String) {
                                post {
                                    val now = System.currentTimeMillis()
                                    if (now - lastAsk < 1200) return@post
                                    lastAsk = now
                                    val hint = when {
                                        kind.equals("password", true) -> "كلمة المرور"
                                        kind.equals("email", true) || label.contains("mail", true) || label.contains("بريد") -> "البريد الإلكتروني أو الهاتف"
                                        label.isNotBlank() -> label.take(40)
                                        else -> "اكتب هنا"
                                    }
                                    s.typeInPage(if (kind.equals("password", true)) "" else value, hint) { text ->
                                        post {
                                            lastAsk = System.currentTimeMillis()
                                            evaluateJavascript("window.__whPut && __whPut(" + org.json.JSONObject.quote(text) + ")", null)
                                        }
                                    }
                                }
                            }
                        }, "WHCar")
                        isFocusable = true
                        isFocusableInTouchMode = true
                        // The TV interface follows only a remote: swipes on the car screen move like the arrows (a short
                        // swipe is one step). Any touch shows the buttons.
                        val swipe = com.alyoushw.watchhub.player.TvSwipe(resources.displayMetrics.density * 46f, { tv }) { key(it) }
                        setOnTouchListener { v, e -> poke(); swipe.onTouch(v, e) }
                        scale(this)
                        loadUrl(YtInterfaces[ui].third)
                        web.value = this
                    }
                },
                modifier = (if (fill) Modifier.fillMaxSize()
                    else Modifier.align(androidx.compose.ui.AbsoluteAlignment.CenterRight).size(stageW, stageH))
                    .onGloballyPositioned { c ->
                        // A drag from the car starts on the page itself.
                        val b = c.boundsInWindow()
                        s.dragArea = android.graphics.RectF(b.left, b.top, b.right, b.bottom)
                    },
            )
        }
        if (tvBand) {
            // Beside the TV picture, never over it: YouTube's places, then the remote and back.
            Column(
                Modifier.align(androidx.compose.ui.AbsoluteAlignment.CenterLeft).width(maxWidth - stageW).fillMaxHeight().padding(12.dp),
                verticalArrangement = Arrangement.SpaceBetween, horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        YtChip("الرئيسية", Icons.Filled.Home, gold, band = true) { web.value?.loadUrl(ytPageUrl(ui, "home")) }
                        YtChip("بحث", Icons.Filled.Search, gold, on = true, band = true) { s.searchYouTube() }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        YtChip("الاشتراكات", CarIcons.Subscriptions, gold, band = true) { web.value?.loadUrl(ytPageUrl(ui, "subs")) }
                        YtChip("المكتبة", CarIcons.Library, gold, band = true) { web.value?.loadUrl(ytPageUrl(ui, "library")) }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        YtChip("الأبعاد", PlayerIcons.Aspect, gold, band = true) { s.fitPanel.value = true }
                        YtChip("الواجهة: " + YtInterfaces[ui].first, CarIcons.YouTube, gold, band = true) {
                            ui = (ui + 1) % YtInterfaces.size; prefs.edit().putInt("car_ui", ui).apply()
                        }
                    }
                }
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        RoundButton(Icons.Filled.ArrowBack, gold, size = 52) { key(KeyEvent.KEYCODE_ESCAPE) }
                        // The remote, round like a real one; holding an arrow keeps moving.
                        Box(Modifier.size(168.dp).clip(CircleShape).background(Color(0xE014120F)).border(1.dp, Line, CircleShape)) {
                            RepeatButton(Icons.Filled.KeyboardArrowUp, Modifier.align(Alignment.TopCenter).padding(top = 4.dp), { poke() }) { key(KeyEvent.KEYCODE_DPAD_UP) }
                            RepeatButton(Icons.Filled.KeyboardArrowDown, Modifier.align(Alignment.BottomCenter).padding(bottom = 4.dp), { poke() }) { key(KeyEvent.KEYCODE_DPAD_DOWN) }
                            RepeatButton(Icons.Filled.KeyboardArrowLeft, Modifier.align(Alignment.CenterStart).padding(start = 4.dp), { poke() }) { key(KeyEvent.KEYCODE_DPAD_LEFT) }
                            RepeatButton(Icons.Filled.KeyboardArrowRight, Modifier.align(Alignment.CenterEnd).padding(end = 4.dp), { poke() }) { key(KeyEvent.KEYCODE_DPAD_RIGHT) }
                            Box(Modifier.align(Alignment.Center)) { RoundButton(CarIcons.Ok, gold, size = 58, filled = true) { key(KeyEvent.KEYCODE_DPAD_CENTER) } }
                        }
                    }
                }
            }
        } else if (chrome) {
            // Top: YouTube's own places, the search, the picture's shape and the look.
            Column(Modifier.align(Alignment.TopCenter).padding(top = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Row(
                    Modifier.clip(RoundedCornerShape(50)).background(Color(0xE614120F)).border(1.dp, Line, RoundedCornerShape(50)).padding(5.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically,
                ) {
                    YtChip("الرئيسية", Icons.Filled.Home, gold) { poke(); web.value?.loadUrl(ytPageUrl(ui, "home")) }
                    YtChip("بحث", Icons.Filled.Search, gold, on = true) { poke(); s.searchYouTube() }
                    YtChip("الاشتراكات", CarIcons.Subscriptions, gold) { poke(); web.value?.loadUrl(ytPageUrl(ui, "subs")) }
                    YtChip("المكتبة", CarIcons.Library, gold) { poke(); web.value?.loadUrl(ytPageUrl(ui, "library")) }
                    YtChip("الأبعاد", PlayerIcons.Aspect, gold) { poke(); s.fitPanel.value = true }
                    YtChip("الواجهة: " + YtInterfaces[ui].first, CarIcons.YouTube, gold) {
                        poke(); ui = (ui + 1) % YtInterfaces.size; prefs.edit().putInt("car_ui", ui).apply()
                    }
                    YtChip("الإعدادات", Icons.Filled.Settings, gold) { poke(); s.toolSettings.value = true }
                }
                // The last YouTube searches: one tap, no typing.
                if (s.recentYt.value.isNotEmpty()) Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    s.recentYt.value.take(4).forEach { q ->
                        Text(q, color = TextMain, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.widthIn(max = 180.dp).clip(RoundedCornerShape(50)).background(Color(0xD914120F))
                                .border(1.dp, Line, RoundedCornerShape(50)).clickable { poke(); s.youTubeSearch(q) }.padding(horizontal = 12.dp, vertical = 6.dp))
                    }
                }
            }
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                // Bottom right: the left side is the floating tools' place.
                Row(Modifier.align(androidx.compose.ui.AbsoluteAlignment.BottomRight).padding(12.dp), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (tv) {
                        // The remote for the TV look, round like a real one; holding an arrow keeps moving.
                        Box(Modifier.size(168.dp).clip(CircleShape).background(Color(0xE014120F)).border(1.dp, Line, CircleShape)) {
                            RepeatButton(Icons.Filled.KeyboardArrowUp, Modifier.align(Alignment.TopCenter).padding(top = 4.dp), { poke() }) { key(KeyEvent.KEYCODE_DPAD_UP) }
                            RepeatButton(Icons.Filled.KeyboardArrowDown, Modifier.align(Alignment.BottomCenter).padding(bottom = 4.dp), { poke() }) { key(KeyEvent.KEYCODE_DPAD_DOWN) }
                            RepeatButton(Icons.Filled.KeyboardArrowLeft, Modifier.align(Alignment.CenterStart).padding(start = 4.dp), { poke() }) { key(KeyEvent.KEYCODE_DPAD_LEFT) }
                            RepeatButton(Icons.Filled.KeyboardArrowRight, Modifier.align(Alignment.CenterEnd).padding(end = 4.dp), { poke() }) { key(KeyEvent.KEYCODE_DPAD_RIGHT) }
                            Box(Modifier.align(Alignment.Center)) { RoundButton(CarIcons.Ok, gold, size = 58, filled = true) { poke(); key(KeyEvent.KEYCODE_DPAD_CENTER) } }
                        }
                        RoundButton(Icons.Filled.ArrowBack, gold, size = 52) { poke(); key(KeyEvent.KEYCODE_ESCAPE) }
                    } else {
                        RoundButton(Icons.Filled.ArrowBack, gold, size = 52) { poke(); web.value?.let { if (it.canGoBack()) it.goBack() } }
                        // Page size: bigger or smaller text and thumbnails.
                        RoundButton(Icons.Filled.Add, gold, size = 46) {
                            poke(); zoom = (zoom + 0.15f).coerceAtMost(2f); prefs.edit().putFloat("car_page", zoom).apply(); web.value?.let { scale(it); it.reload() }
                        }
                        RoundButton(CarIcons.Minus, gold, size = 46) {
                            poke(); zoom = (zoom - 0.15f).coerceAtLeast(0.5f); prefs.edit().putFloat("car_page", zoom).apply(); web.value?.let { scale(it); it.reload() }
                        }
                    }
                }
            }
        } else {
            // Hidden: one small button brings them back (a touch on the page does too); none over a TV video.
            if (!tvWatch) Box(Modifier.align(androidx.compose.ui.AbsoluteAlignment.BottomRight).padding(12.dp)) { RoundButton(CarIcons.Remote, gold, size = 46) { poke() } }
        }
        if (onGoogle && !tv && !signIn) {
            Text("ما ضبط؟ سجّل بالرمز (واجهة التلفاز)", color = Color(0xFF1C1206), fontSize = 16.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 18.dp).clip(RoundedCornerShape(50)).background(gold)
                    .clickable { signIn = true }.padding(horizontal = 18.dp, vertical = 11.dp))
        }
        if (signIn) {
            val tvIndex = YtInterfaces.indexOfFirst { it.third.endsWith("/tv") }.coerceAtLeast(0)
            Box(Modifier.fillMaxSize().background(Color(0xB3000000)).pointerInput(Unit) { detectTapGestures { signIn = false } },
                contentAlignment = Alignment.Center) {
                Column(
                    Modifier.widthIn(max = 520.dp).padding(24.dp).clip(RoundedCornerShape(20.dp)).background(CardBg)
                        .border(1.dp, Line, RoundedCornerShape(20.dp)).pointerInput(Unit) { detectTapGestures { } }.padding(22.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text("تسجيل الدخول بالرمز", color = TextMain, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    Text("إذا قوقل رفضت الدخول بالإيميل هنا: افتح واجهة التلفاز، واختار «تسجيل الدخول» من القائمة، بيطلع لك رمز تكتبه في الجوال على yt.be/activate. بعدها تكون مسجّل في كل الواجهات.",
                        color = TextDim, fontSize = 15.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("افتح واجهة التلفاز", color = Color(0xFF1C1206), fontSize = 16.sp, fontWeight = FontWeight.Bold,
                            modifier = Modifier.clip(RoundedCornerShape(50)).background(gold).clickable {
                                signIn = false; ui = tvIndex; prefs.edit().putInt("car_ui", ui).apply()
                            }.padding(horizontal = 18.dp, vertical = 11.dp))
                        Text("إلغاء", color = TextMain, fontSize = 16.sp,
                            modifier = Modifier.clip(RoundedCornerShape(50)).border(1.dp, Line, RoundedCornerShape(50))
                                .clickable { signIn = false }.padding(horizontal = 18.dp, vertical = 11.dp))
                    }
                }
            }
        }
    }
}

/**
 * A tapped text box in the page (YouTube's or Google's sign-in) asks the app for the car's / phone's keyboard; the text
 * comes back into that box as if typed (the page's own listeners see it).
 */
private const val CarTypeJs = """(function(){
if(window.__whKb)return;window.__whKb=1;
function ok(t){if(!t)return false;var g=(t.tagName||'').toLowerCase();
if(g=='textarea')return true;if(t.isContentEditable)return true;
return g=='input'&&!/^(button|submit|checkbox|radio|range|color|file|hidden|image|reset)$/i.test(t.type||'');}
function ask(e){var t=e.target;if(!ok(t))return;window.__whEl=t;
try{WHCar.type(t.type||'text',t.value||'',t.getAttribute('aria-label')||t.placeholder||t.name||'');}catch(x){}}
document.addEventListener('focusin',ask,true);document.addEventListener('click',ask,true);
window.__whPut=function(v){var t=window.__whEl||document.activeElement;if(!t)return;try{t.focus();}catch(x){}
if(t.isContentEditable){t.textContent=v;}else{var p=t.tagName=='TEXTAREA'?HTMLTextAreaElement.prototype:HTMLInputElement.prototype;
var d=Object.getOwnPropertyDescriptor(p,'value');if(d&&d.set)d.set.call(t,v);else t.value=v;}
t.dispatchEvent(new Event('input',{bubbles:true}));t.dispatchEvent(new Event('change',{bubbles:true}));};
})();"""

/** YouTube's pages for each look: home, search results, subscriptions, library. */
internal fun ytPageUrl(look: Int, page: String, q: String = ""): String {
    val base = (YtInterfaces.getOrNull(look) ?: YtInterfaces[2]).third
    val e = java.net.URLEncoder.encode(q, "UTF-8")
    return if (base.endsWith("/tv")) when (page) {
        "search" -> "$base#/search?q=$e"
        "subs" -> "$base#/browse?c=FEsubscriptions"
        "library" -> "$base#/browse?c=FElibrary"
        else -> base
    } else when (page) {
        "search" -> "$base/results?search_query=$e"
        "subs" -> "$base/feed/subscriptions"
        "library" -> "$base/feed/library"
        else -> "$base/"
    }
}

@Composable
private fun YtChip(label: String, icon: ImageVector, gold: Color, on: Boolean = false, band: Boolean = false, onClick: () -> Unit) {
    // [band]: on its own beside the TV picture, framed like a button.
    Row(Modifier.clip(RoundedCornerShape(50)).background(if (on) gold else if (band) Color(0xE014120F) else Color.Transparent)
        .then(if (band && !on) Modifier.border(1.dp, Line, RoundedCornerShape(50)) else Modifier).carHit(onClick).clickable(onClick = onClick)
        .padding(horizontal = 12.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = if (on) Color(0xFF1C1206) else TextMain, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(5.dp))
        Text(label, color = if (on) Color(0xFF1C1206) else TextMain, fontSize = 13.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium, maxLines = 1)
    }
}

/** An arrow of the round remote: one step on a tap; held down (where the car passes a held finger), it keeps moving. */
@Composable
private fun RepeatButton(icon: ImageVector, modifier: Modifier, onTouch: () -> Unit, onStep: () -> Unit) {
    val scope = rememberCoroutineScope()
    Box(
        modifier.size(46.dp).clip(CircleShape).pointerInput(Unit) {
            detectTapGestures(onPress = {
                onTouch(); onStep()
                val job = scope.launch { delay(420); while (true) { onStep(); delay(110) } }
                tryAwaitRelease()
                job.cancel()
            })
        },
        contentAlignment = Alignment.Center,
    ) { Icon(icon, null, tint = TextMain, modifier = Modifier.size(30.dp)) }
}

/** The phone's screen on the car screen. Touch works on the phone only (Android lets no app press another app's buttons). */
@Composable
private fun PhonePage(s: CarUiState, gold: Color) {
    val context = LocalContext.current
    val p = CarMirror.projection.value
    if (p == null) {
        if (s.mirrorFull.value) s.mirrorFull.value = false
        Box(Modifier.fillMaxSize()) {
        Box(Modifier.align(Alignment.TopStart).padding(14.dp)) { RoundButton(Icons.Filled.ArrowBack, gold, size = 44, mirror = true) { s.back() } }
        Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Icon(CarIcons.Phone, null, tint = gold, modifier = Modifier.size(56.dp))
            Spacer(Modifier.height(10.dp))
            Text("اعرض شاشة الجوال هنا", color = TextMain, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold)
            Spacer(Modifier.height(8.dp))
            Text("اضغط «ابدأ» ووافق في الجوال على عرض الشاشة.\nبعدها أي شي تشغّله في الجوال يطلع هنا، والتحكم من الجوال.",
                color = TextDim, fontSize = 15.sp, textAlign = TextAlign.Center, lineHeight = 22.sp)
            Spacer(Modifier.height(16.dp))
            Text("ابدأ", color = Color(0xFF1C1206), fontSize = 18.sp, fontWeight = FontWeight.ExtraBold,
                modifier = Modifier.clip(RoundedCornerShape(14.dp)).background(gold).clickable { CarMirror.ask(context) }
                    .padding(horizontal = 40.dp, vertical = 12.dp))
            Spacer(Modifier.height(10.dp))
            Text("إذا ما طلع شي في الجوال، افتح إشعار Watch Hub.", color = TextDim, fontSize = 13.sp)
        }
        }
        return
    }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            factory = { c ->
                android.view.TextureView(c).apply {
                    surfaceTextureListener = object : android.view.TextureView.SurfaceTextureListener {
                        var surface: android.view.Surface? = null
                        fun use(st: android.graphics.SurfaceTexture, w: Int, h: Int) {
                            st.setDefaultBufferSize(w, h)
                            val sf = surface ?: android.view.Surface(st).also { surface = it }
                            CarMirror.show(sf, w, h, c.resources.displayMetrics.densityDpi)
                        }
                        override fun onSurfaceTextureAvailable(st: android.graphics.SurfaceTexture, w: Int, h: Int) { use(st, w, h) }
                        override fun onSurfaceTextureSizeChanged(st: android.graphics.SurfaceTexture, w: Int, h: Int) { use(st, w, h) }
                        override fun onSurfaceTextureDestroyed(st: android.graphics.SurfaceTexture): Boolean {
                            surface?.let { CarMirror.hide(it); it.release() }; surface = null; return true
                        }
                        override fun onSurfaceTextureUpdated(st: android.graphics.SurfaceTexture) {}
                    }
                }
            },
            modifier = Modifier.fillMaxSize(),
        )
        Column(Modifier.align(Alignment.TopStart).padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            RoundButton(if (s.mirrorFull.value) CarIcons.Shrink else CarIcons.Expand, gold, size = 46) { s.mirrorFull.value = !s.mirrorFull.value }
            RoundButton(Icons.Filled.Close, gold, size = 46) { s.mirrorFull.value = false; CarMirror.stop(context) }
            RoundButton(Icons.Filled.ArrowBack, gold, size = 46, mirror = true) { s.back() }
        }
    }
}


/**
 * The floating tools in a window of their own, above the windows the phone's interface opens (a match's page, a dialog),
 * which would otherwise cover them. Shown only while such a window is open; the tools on the screen itself hide then.
 */
@Composable
internal fun CarToolsOver(s: CarUiState, heightPx: Int) {
    val base = LocalDensity.current
    val density = Density((heightPx / 400f).coerceAtLeast(base.density), 1f)
    if (CarWindows.open.intValue == 0) return
    CompositionLocalProvider(LocalDensity provides density, LocalLayoutDirection provides LayoutDirection.Rtl, LocalCarUi provides s) {
        val gold = Gold()
        val panelOpen = s.keys.value != null || s.panel.value != null
        Box(Modifier.fillMaxSize()) {
            if (!panelOpen && !s.toolSettings.value) CarToolBar(
                s, gold,
                railRight = if (s.full) 0.dp else 88.dp,
                carTop = with(density) { (s.visible.value?.top ?: 0).toDp() },
                hasPicture = false,
                onHome = { s.goHome() },
            )
            if (s.toolSettings.value) CarToolSettings(s, gold) { s.toolSettings.value = false }
        }
    }
}
