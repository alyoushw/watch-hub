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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.layout.ContentScale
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// ---------------------------------------------------------------------------------------------
// State
// ---------------------------------------------------------------------------------------------

enum class CarTab(val label: String) { HOME("الرئيسية"), CHANNELS("القنوات"), SEARCH("بحث"), YOUTUBE("يوتيوب"), PHONE("الجوال") }

/** A page opened over a tab. */
sealed interface CarPage
class CarSeriesPage(val account: XtreamAccount, val seriesId: String, val name: String, val cover: String?) : CarPage
object CarPlayerPage : CarPage

/** Everything the car's screen shows, kept while the car app runs (the drawing comes and goes with the screen). */
@OptIn(UnstableApi::class)
class CarUiState(
    private val ctx: CarContext,
    private val scope: CoroutineScope,
    private val containerOf: () -> AppContainer,
    val openKeyboard: () -> Unit,
) {
    val container get() = containerOf()
    val tab = mutableStateOf(CarTab.HOME)
    val stack = mutableStateListOf<CarPage>()
    val visible = mutableStateOf<Rect?>(null)
    var lastTouch = 0f to 0f

    fun accounts(): List<XtreamAccount> = container.settings.xtreamAccounts.value.filter { it.isComplete }

    fun open(page: CarPage) { stack.add(page) }
    fun select(t: CarTab) { if (stack.lastOrNull() == CarPlayerPage) stopPlayer(); stack.clear(); tab.value = t }

    /** One step back; false when there is nowhere to go back to (the car app closes). */
    fun back(): Boolean {
        val top = stack.lastOrNull()
        if (top == CarPlayerPage) { if (panel.value != null) { panel.value = null; return true }; stopPlayer(); stack.removeAt(stack.lastIndex); return true }
        if (top != null) { stack.removeAt(stack.lastIndex); return true }
        if (tab.value == CarTab.YOUTUBE) { youtubeBack?.invoke()?.let { if (it) return true } }
        if (tab.value == CarTab.PHONE && mirrorFull.value) { mirrorFull.value = false; return true }
        if (tab.value != CarTab.HOME) { tab.value = CarTab.HOME; return true }
        return false
    }

    var youtubeBack: (() -> Boolean)? = null
    /** The phone's screen over the whole car screen (no side rail). */
    val mirrorFull = mutableStateOf(false)
    /** YouTube's own full-screen video, drawn over everything while it is on. */
    val ytFull = mutableStateOf<android.view.View?>(null)
    var ytFullDone: WebChromeClient.CustomViewCallback? = null

    // --- Search ---
    val query = mutableStateOf("")
    val hits = mutableStateOf<List<CarHit>?>(emptyList())
    private var searchJob: Job? = null

    fun search(text: String) {
        query.value = text
        tab.value = CarTab.SEARCH
        stack.clear()
        searchJob?.cancel()
        if (text.isBlank()) { hits.value = emptyList(); return }
        hits.value = null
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
    val zoom = mutableStateOf(false)
    val panel = mutableStateOf<Int?>(null)
    val tracksVersion = mutableIntStateOf(0)
    private var ticker: Job? = null

    fun player(): ExoPlayer = player ?: ExoPlayer.Builder(ctx, playerRenderers(ctx))
        .setMediaSourceFactory(DefaultMediaSourceFactory(DefaultDataSource.Factory(ctx, OkHttpDataSource.Factory(Net.streams))))
        .setSeekBackIncrementMs(10_000).setSeekForwardIncrementMs(10_000)
        .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
        .build().also { p ->
            p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().setPreferredAudioLanguages("ar").setPreferredTextLanguages("ar").build()
            p.addListener(object : Player.Listener {
                override fun onPlaybackStateChanged(state: Int) {
                    buffering.value = state == Player.STATE_BUFFERING
                    if (state == Player.STATE_READY) { message.value = null; duration.longValue = p.duration.coerceAtLeast(0) }
                    if (state == Player.STATE_ENDED && current()?.entry?.isLive != true) { save(); if (index.intValue < queue.lastIndex) openAt(index.intValue + 1) }
                }
                override fun onIsPlayingChanged(isPlaying: Boolean) { playing.value = isPlaying; if (!isPlaying) save() }
                override fun onTracksChanged(tracks: androidx.media3.common.Tracks) { tracksVersion.intValue++ }
                override fun onPlayerError(error: PlaybackException) {
                    val urls = current()?.urls.orEmpty()
                    if (urlIndex + 1 < urls.size) { urlIndex++; start(resume = false) } else message.value = "تعذّر التشغيل، جرّب بعد شوي"
                }
            })
            player = p
        }

    fun current(): CarItem? = queue.getOrNull(index.intValue)

    fun play(items: List<CarItem>, at: Int) {
        if (items.isEmpty()) return
        queue.clear(); queue.addAll(items)
        if (stack.lastOrNull() != CarPlayerPage) stack.add(CarPlayerPage)
        openAt(at.coerceIn(0, items.lastIndex), force = true)
        ticker?.cancel()
        ticker = scope.launch {
            var n = 0
            while (true) {
                delay(1000)
                player?.let { position.longValue = it.currentPosition.coerceAtLeast(0); if (it.duration > 0) duration.longValue = it.duration }
                if (++n % 15 == 0) save()
            }
        }
    }

    fun openAt(i: Int, force: Boolean = false) {
        if (i !in queue.indices) return
        if (!force && i == index.intValue) return
        if (!force) save()
        index.intValue = i; urlIndex = 0; message.value = null; position.longValue = 0; duration.longValue = 0
        start(resume = true)
    }

    private fun start(resume: Boolean) {
        val item = current() ?: return
        val url = item.urls.getOrNull(urlIndex) ?: run { message.value = "ما فيه رابط لهذا"; return }
        val e = item.entry
        val saved = container.history.get(e.key)
        val from = if (resume && !e.isLive && saved != null && !saved.finished && saved.positionMs > 10_000) saved.positionMs else 0L
        val p = player()
        p.setMediaItem(MediaItem.fromUri(url), from)
        p.prepare()
        p.playWhenReady = true
    }

    fun toggle() { player?.let { if (it.playbackState == Player.STATE_ENDED || it.playbackState == Player.STATE_IDLE) start(false) else it.playWhenReady = !it.playWhenReady } }
    fun seekBy(ms: Long) { player?.let { it.seekTo((it.currentPosition + ms).coerceAtLeast(0)); position.longValue = it.currentPosition } }
    fun seekTo(ms: Long) { player?.seekTo(ms); position.longValue = ms }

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
        panel.value = null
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

    fun textOff(): Boolean = player?.trackSelectionParameters?.disabledTrackTypes?.contains(C.TRACK_TYPE_TEXT) == true

    fun release() {
        save()
        ticker?.cancel()
        player?.release()
        player = null
    }

    /** Plays a history entry: a series as a queue from that episode (the next one if it was finished). */
    fun playEntry(e: WatchEntry) {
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

private object CarIcons {
    private fun icon(name: String, path: String) = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f)
        .addPath(addPathNodes(path), fill = SolidColor(Color.White)).build()
    val Live = icon("Live", "M21 6h-7.59l3.29-3.29L16 2l-4 4-4-4-.71.71L10.59 6H3c-1.1 0-2 .89-2 2v12c0 1.1.9 2 2 2h18c1.1 0 2-.9 2-2V8c0-1.11-.9-2-2-2zm0 14H3V8h18v12zM9 10v8l7-4z")
    val Phone = icon("Phone", "M17 1.01L7 1c-1.1 0-2 .9-2 2v18c0 1.1.9 2 2 2h10c1.1 0 2-.9 2-2V3c0-1.1-.9-1.99-2-1.99zM17 19H7V5h10v14z")
    val Expand = icon("Expand", "M7 14H5v5h5v-2H7v-3zm-2-4h2V7h3V5H5v5zm12 7h-3v2h5v-5h-2v3zM14 5v2h3v3h2V5h-5z")
    val Shrink = icon("Shrink", "M5 16h3v3h2v-5H5v2zm3-8H5v2h5V5H8v3zm6 11h2v-3h3v-2h-5v5zm2-11V5h-2v5h5V8h-3z")
    val YouTube = icon("YouTube", "M21.58 7.19c-.23-.86-.91-1.54-1.77-1.77C18.25 5 12 5 12 5s-6.25 0-7.81.42c-.86.23-1.54.91-1.77 1.77C2 8.75 2 12 2 12s0 3.25.42 4.81c.23.86.91 1.54 1.77 1.77C5.75 19 12 19 12 19s6.25 0 7.81-.42c.86-.23 1.54-.91 1.77-1.77C22 15.25 22 12 22 12s0-3.25-.42-4.81zM10 15V9l5.2 3L10 15z")
    val Minus = icon("Minus", "M19 13H5v-2h14v2z")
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
    CompositionLocalProvider(LocalDensity provides density, LocalLayoutDirection provides LayoutDirection.Rtl) {
        val gold = Gold()
        val top = s.stack.lastOrNull()
        // A link shared from the phone («شغّل في السيارة») opens in the YouTube / web page.
        val shared = CarLink.shared.value
        LaunchedEffect(shared) { if (shared != null) s.select(CarTab.YOUTUBE) }
        Box(Modifier.fillMaxSize().background(Bg)) {
            if (top == CarPlayerPage) CarPlayer(s, gold)
            else if (top == null && s.tab.value == CarTab.PHONE && s.mirrorFull.value) PhonePage(s, gold)
            else {
                val vis = s.visible.value
                val pad = with(density) {
                    if (vis == null) PaddingValues(0.dp)
                    else PaddingValues(top = vis.top.toDp(), bottom = 0.dp)
                }
                Row(Modifier.fillMaxSize().padding(pad)) {
                    Rail(s, gold)
                    Box(Modifier.weight(1f).fillMaxHeight()) {
                        when (top) {
                            is CarSeriesPage -> SeriesPage(s, top, gold)
                            else -> when (s.tab.value) {
                                CarTab.HOME -> HomePage(s, gold)
                                CarTab.CHANNELS -> ChannelsPage(s, gold)
                                CarTab.SEARCH -> SearchPage(s, gold)
                                CarTab.YOUTUBE -> YouTubePage(s, gold)
                                CarTab.PHONE -> PhonePage(s, gold)
                            }
                        }
                    }
                }
            }
            // YouTube's own full-screen video, drawn over everything.
            val full = s.ytFull.value
            if (full != null && top == null && s.tab.value == CarTab.YOUTUBE) {
                Box(Modifier.fillMaxSize().background(Color.Black)) {
                    androidx.compose.runtime.key(full) {
                        AndroidView(factory = { (full.parent as? ViewGroup)?.removeView(full); full }, modifier = Modifier.fillMaxSize())
                    }
                }
            }
        }
    }
}

@Composable
private fun Rail(s: CarUiState, gold: Color) {
    Column(
        Modifier.width(88.dp).fillMaxHeight().background(Color(0xFF14120F)).padding(vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp), horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val items = listOf(CarTab.HOME to Icons.Filled.Home, CarTab.CHANNELS to CarIcons.Live, CarTab.SEARCH to Icons.Filled.Search,
            CarTab.YOUTUBE to CarIcons.YouTube, CarTab.PHONE to CarIcons.Phone)
        for ((t, ic) in items) {
            val on = s.tab.value == t && s.stack.isEmpty()
            Column(
                Modifier.width(76.dp).clip(RoundedCornerShape(14.dp)).background(if (on) gold.copy(alpha = 0.16f) else Color.Transparent)
                    .clickable { if (t == CarTab.SEARCH && s.tab.value == CarTab.SEARCH && s.stack.isEmpty()) s.openKeyboard() else s.select(t) }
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
private fun RoundButton(icon: ImageVector, gold: Color, size: Int = 48, filled: Boolean = false, mirror: Boolean = false, onClick: () -> Unit) {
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
private fun Centered(text: String) {
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Text(text, color = TextDim, fontSize = 17.sp, textAlign = TextAlign.Center)
    }
}

@Composable
private fun Loading(gold: Color) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = gold) }
}

/** Up / down buttons over a long page: the car's screen is tapped, not always swiped. */
@Composable
private fun BoxScope.PageArrows(gold: Color, up: () -> Unit, down: () -> Unit) {
    Column(Modifier.align(Alignment.CenterEnd).padding(end = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        RoundButton(Icons.Filled.KeyboardArrowUp, gold, size = 46, onClick = up)
        RoundButton(Icons.Filled.KeyboardArrowDown, gold, size = 46, onClick = down)
    }
}

// ---------------------------------------------------------------------------------------------
// Home: continue watching, my series, my channels
// ---------------------------------------------------------------------------------------------

@Composable
private fun HomePage(s: CarUiState, gold: Color) {
    val entries by s.container.history.entries.collectAsState()
    val ids = remember(entries) { s.accounts().map { it.id }.toSet() }
    val now = remember(entries) { System.currentTimeMillis() }
    val cont = remember(entries) { continueNow(s.container.history.continueList(), ids, now) }
    val hist = remember(entries) { iptvHistory(entries, ids) }
    val series = remember(hist) { hist.filter { it.kind == WatchEntry.EPISODE && it.seriesId != null }.take(30) }
    val live = remember(hist) { hist.filter { it.isLive }.take(30) }
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    if (cont.isEmpty() && series.isEmpty() && live.isEmpty()) return Centered("ما فيه شي من اشتراكاتك للحين.\nشغّل مسلسل أو قناة من التطبيق في الجوال، أو دوّر عليه من «بحث».")
    Box(Modifier.fillMaxSize()) {
        LazyColumn(state = list, contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp, end = 60.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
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
        PageArrows(gold, up = { scope.launch { list.animateScrollBy(-260f * LocalDensityValue.value) } }, down = { scope.launch { list.animateScrollBy(260f * LocalDensityValue.value) } })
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
private fun ChannelsPage(s: CarUiState, gold: Color) {
    val accounts = remember { s.accounts() }
    if (accounts.isEmpty()) return Centered("أضف حساب IPTV من التطبيق في الجوال")
    var account by remember { mutableStateOf(accounts.first()) }
    var cats by remember(account) { mutableStateOf<List<XtreamCategory>?>(null) }
    var all by remember(account) { mutableStateOf<List<XtreamItem>?>(null) }
    var cat by remember(account) { mutableStateOf<XtreamCategory?>(null) }
    var error by remember(account) { mutableStateOf<String?>(null) }
    LaunchedEffect(account) {
        try {
            cats = s.container.xtream.categories(XtreamKind.LIVE, account)
            all = s.container.xtream.all(XtreamKind.LIVE, account)
            if (cat == null) cat = cats?.firstOrNull()
        } catch (c: CancellationException) { throw c } catch (e: Exception) { error = e.message ?: "تعذّر التحميل" }
    }
    Row(Modifier.fillMaxSize()) {
        // Categories down the side.
        val catList = rememberLazyListState()
        val scope = rememberCoroutineScope()
        Box(Modifier.width(220.dp).fillMaxHeight().background(Color(0xFF12100E))) {
            LazyColumn(state = catList, contentPadding = PaddingValues(top = 8.dp, bottom = 70.dp, start = 8.dp, end = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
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
                            .clickable { cat = c }.padding(horizontal = 12.dp, vertical = 11.dp))
                }
            }
            Row(Modifier.align(Alignment.BottomCenter).padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                RoundButton(Icons.Filled.KeyboardArrowUp, gold, size = 42) { scope.launch { catList.animateScrollBy(-300f * LocalDensityValue.value) } }
                RoundButton(Icons.Filled.KeyboardArrowDown, gold, size = 42) { scope.launch { catList.animateScrollBy(300f * LocalDensityValue.value) } }
            }
        }
        Box(Modifier.weight(1f).fillMaxHeight()) {
            val channels = remember(all, cat) { all?.filter { it.categoryId == cat?.id } }
            when {
                error != null -> Centered(error.orEmpty())
                channels == null -> Loading(gold)
                channels.isEmpty() -> Centered("ما فيه قنوات هنا")
                else -> LogoGrid(channels, gold) { i -> s.play(channels.map { CarItem(s.container.xtream.playUrls(it, account), WatchEntry.live(it, account)) }, i) }
            }
        }
    }
}

@Composable
private fun LogoGrid(items: List<XtreamItem>, gold: Color, onPick: (Int) -> Unit) {
    val grid = rememberLazyGridState()
    val scope = rememberCoroutineScope()
    Box(Modifier.fillMaxSize()) {
        LazyVerticalGrid(GridCells.Adaptive(132.dp), state = grid, contentPadding = PaddingValues(start = 12.dp, end = 64.dp, top = 12.dp, bottom = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            itemsIndexed(items) { i, it ->
                Column(Modifier.clickable { onPick(i) }) {
                    Poster(it.image, Modifier.fillMaxWidth().aspectRatio(16f / 10f), fit = true)
                    Text(it.name, color = TextMain, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
                }
            }
        }
        PageArrows(gold, up = { scope.launch { grid.animateScrollBy(-300f * LocalDensityValue.value) } }, down = { scope.launch { grid.animateScrollBy(300f * LocalDensityValue.value) } })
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
                    LazyColumn(state = list, contentPadding = PaddingValues(start = 4.dp, end = 64.dp, bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
                    PageArrows(gold, up = { scope.launch { list.animateScrollBy(-260f * LocalDensityValue.value) } }, down = { scope.launch { list.animateScrollBy(260f * LocalDensityValue.value) } })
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
        Row(Modifier.fillMaxWidth().padding(16.dp).clip(RoundedCornerShape(16.dp)).background(CardBg).border(1.dp, Line, RoundedCornerShape(16.dp))
            .clickable { s.openKeyboard() }.padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Search, null, tint = gold, modifier = Modifier.size(26.dp))
            Spacer(Modifier.width(10.dp))
            Text(s.query.value.ifBlank { "اضغط هنا واكتب اسم مسلسل أو فيلم أو قناة" }, color = if (s.query.value.isBlank()) TextDim else TextMain, fontSize = 17.sp, maxLines = 1)
        }
        val hits = s.hits.value
        Box(Modifier.weight(1f)) {
            when {
                hits == null -> Loading(gold)
                hits.isEmpty() && s.query.value.isNotBlank() -> Centered("ما لقيت «${s.query.value}» في اشتراكاتك")
                hits.isEmpty() -> Centered("النتائج تطلع هنا")
                else -> {
                    val grid = rememberLazyGridState()
                    val scope = rememberCoroutineScope()
                                    LazyVerticalGrid(GridCells.Adaptive(118.dp), state = grid, contentPadding = PaddingValues(start = 16.dp, end = 64.dp, bottom = 20.dp),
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
                    }
                    PageArrows(gold, up = { scope.launch { grid.animateScrollBy(-300f * LocalDensityValue.value) } }, down = { scope.launch { grid.animateScrollBy(300f * LocalDensityValue.value) } })
                }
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
        if (controls && s.playing.value && s.panel.value == null) { delay(5000); controls = false }
    }
    val item = s.current()
    val live = item?.entry?.isLive == true
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            factory = { c ->
                PlayerView(c).apply {
                    useController = false
                    setShutterBackgroundColor(android.graphics.Color.BLACK)
                    setKeepContentOnPlayerReset(true)
                    player = s.player()
                    layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                }
            },
            update = { it.resizeMode = if (s.zoom.value) AspectRatioFrameLayout.RESIZE_MODE_ZOOM else AspectRatioFrameLayout.RESIZE_MODE_FIT },
            onRelease = { it.player = null },
            modifier = Modifier.fillMaxSize(),
        )
        // A tap anywhere shows or hides the buttons.
        Box(Modifier.fillMaxSize().clickable(indication = null, interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }) {
            controls = !controls; touched = System.currentTimeMillis()
        })
        if (s.buffering.value && s.message.value == null) CircularProgressIndicator(color = gold, modifier = Modifier.align(Alignment.Center).size(56.dp))
        s.message.value?.let {
            Text(it, color = TextMain, fontSize = 18.sp, modifier = Modifier.align(Alignment.Center).clip(RoundedCornerShape(14.dp)).background(Color(0xCC000000)).padding(18.dp))
        }
        if (controls) {
            fun touch() { touched = System.currentTimeMillis() }
            Box(Modifier.fillMaxSize().background(Color(0x66000000)))
            // Top: close, title.
            Row(Modifier.fillMaxWidth().align(Alignment.TopCenter).padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                RoundButton(Icons.Filled.Close, gold, size = 50) { s.back() }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(item?.entry?.title.orEmpty(), color = TextMain, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    item?.entry?.subtitle?.let { Text(it, color = TextDim, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                }
                val audio = remember(s.tracksVersion.intValue) { s.tracks(C.TRACK_TYPE_AUDIO) }
                val text = remember(s.tracksVersion.intValue) { s.tracks(C.TRACK_TYPE_TEXT) }
                if (audio.size > 1) { RoundButton(PlayerIcons.Audio, gold, size = 50) { touch(); s.panel.value = C.TRACK_TYPE_AUDIO }; Spacer(Modifier.width(10.dp)) }
                if (text.isNotEmpty()) { RoundButton(PlayerIcons.Subtitles, gold, size = 50) { touch(); s.panel.value = C.TRACK_TYPE_TEXT }; Spacer(Modifier.width(10.dp)) }
                RoundButton(PlayerIcons.Aspect, gold, size = 50, filled = s.zoom.value) { touch(); s.zoom.value = !s.zoom.value }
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
            if (!live && s.duration.longValue > 0) Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp)) {
                var dragging by remember { mutableStateOf<Float?>(null) }
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Slider(
                        value = dragging ?: (s.position.longValue.toFloat() / s.duration.longValue).coerceIn(0f, 1f),
                        onValueChange = { touch(); dragging = it },
                        onValueChangeFinished = { dragging?.let { s.seekTo((it * s.duration.longValue).toLong()) }; dragging = null },
                        colors = SliderDefaults.colors(thumbColor = gold, activeTrackColor = gold, inactiveTrackColor = Color(0x55FFFFFF)),
                    )
                    Row(Modifier.fillMaxWidth()) {
                        Text(clock(s.position.longValue), color = TextMain, fontSize = 14.sp)
                        Spacer(Modifier.weight(1f))
                        Text(clock(s.duration.longValue), color = TextMain, fontSize = 14.sp)
                    }
                }
            }
        }
        s.panel.value?.let { type -> TrackPanel(s, type, gold) }
    }
}

@Composable
private fun TrackPanel(s: CarUiState, type: Int, gold: Color) {
    val tracks = remember(s.tracksVersion.intValue, type) { s.tracks(type) }
    val off = type == C.TRACK_TYPE_TEXT && s.textOff()
    Box(Modifier.fillMaxSize().background(Color(0x99000000)).clickable(indication = null, interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }) { s.panel.value = null }) {
        Column(Modifier.align(Alignment.CenterStart).width(320.dp).fillMaxHeight().background(Color(0xF01A1815)).padding(14.dp)) {
            Text(if (type == C.TRACK_TYPE_AUDIO) "الصوت" else "الترجمة", color = TextMain, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.padding(bottom = 8.dp))
            LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (type == C.TRACK_TYPE_TEXT) item { TrackRow("بدون ترجمة", off, gold) { s.pickTrack(type, null) } }
                items(tracks) { t -> TrackRow(t.label, t.selected && !off, gold) { s.pickTrack(type, t) } }
            }
        }
    }
}

@Composable
private fun TrackRow(label: String, on: Boolean, gold: Color, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(if (on) gold.copy(alpha = 0.16f) else CardBg).clickable(onClick = onClick)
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
    var zoom by remember { mutableFloatStateOf(prefs.getFloat("car_page", 1f)) }
    val tv = YtInterfaces[ui].third.endsWith("/tv")
    val web = remember { mutableStateOf<WebView?>(null) }
    fun key(code: Int) {
        val w = web.value ?: return
        w.requestFocus()
        w.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
        w.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
    }
    fun scale(w: WebView) {
        if (tv) { w.settings.useWideViewPort = true; w.settings.loadWithOverviewMode = true; w.setInitialScale(0) }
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
        onDispose { s.youtubeBack = null; s.ytFull.value = null; web.value?.destroy(); web.value = null }
    }
    val shared = CarLink.shared.value
    LaunchedEffect(shared, web.value) {
        val w = web.value
        if (shared != null && w != null) { CarLink.shared.value = null; s.ytFull.value = null; w.loadUrl(carWebUrl(shared, ui)) }
    }
    Row(Modifier.fillMaxSize()) {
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
                        webViewClient = WebViewClient()
                        isFocusable = true
                        isFocusableInTouchMode = true
                        // The TV interface follows only a remote: swipes on the car screen move like the arrows.
                        setOnTouchListener(com.alyoushw.watchhub.player.TvSwipe(resources.displayMetrics.density * 70f, { tv }) { key(it) })
                        scale(this)
                        loadUrl(YtInterfaces[ui].third)
                        web.value = this
                    }
                },
                modifier = Modifier.weight(1f).fillMaxHeight(),
            )
        }
        Column(Modifier.width(if (tv) 150.dp else 84.dp).fillMaxHeight().background(Color(0xFF14120F)).padding(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically)) {
            if (tv) {
                // The remote for the TV look: arrows, OK and back.
                RoundButton(Icons.Filled.KeyboardArrowUp, gold, size = 52) { key(KeyEvent.KEYCODE_DPAD_UP) }
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        RoundButton(Icons.Filled.KeyboardArrowLeft, gold, size = 46) { key(KeyEvent.KEYCODE_DPAD_LEFT) }
                        RoundButton(CarIcons.Ok, gold, size = 50, filled = true) { key(KeyEvent.KEYCODE_DPAD_CENTER) }
                        RoundButton(Icons.Filled.KeyboardArrowRight, gold, size = 46) { key(KeyEvent.KEYCODE_DPAD_RIGHT) }
                    }
                }
                RoundButton(Icons.Filled.KeyboardArrowDown, gold, size = 52) { key(KeyEvent.KEYCODE_DPAD_DOWN) }
                RoundButton(Icons.Filled.ArrowBack, gold, size = 46, mirror = true) { key(KeyEvent.KEYCODE_ESCAPE) }
            } else {
                RoundButton(Icons.Filled.ArrowBack, gold, size = 50, mirror = true) { web.value?.let { if (it.canGoBack()) it.goBack() } }
                // Page size: bigger or smaller text and thumbnails.
                RoundButton(Icons.Filled.Add, gold, size = 46) {
                    zoom = (zoom + 0.15f).coerceAtMost(2f); prefs.edit().putFloat("car_page", zoom).apply(); web.value?.let { scale(it); it.reload() }
                }
                RoundButton(CarIcons.Minus, gold, size = 46) {
                    zoom = (zoom - 0.15f).coerceAtLeast(0.5f); prefs.edit().putFloat("car_page", zoom).apply(); web.value?.let { scale(it); it.reload() }
                }
            }
            // Switch the look (the phone and regular looks share the phone's sign-in).
            Text("الواجهة\n" + YtInterfaces[ui].first, color = gold, fontSize = 12.sp, textAlign = TextAlign.Center, lineHeight = 15.sp,
                modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(CardBg).clickable {
                    ui = (ui + 1) % YtInterfaces.size; prefs.edit().putInt("car_ui", ui).apply()
                }.padding(horizontal = 8.dp, vertical = 8.dp))
        }
    }
}

/** The phone's screen on the car screen. Touch works on the phone only (Android lets no app press another app's buttons). */
@Composable
private fun PhonePage(s: CarUiState, gold: Color) {
    val context = LocalContext.current
    val p = CarMirror.projection.value
    if (p == null) {
        if (s.mirrorFull.value) s.mirrorFull.value = false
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
        }
    }
}
