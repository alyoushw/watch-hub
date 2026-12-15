package com.alyoushw.watchhub.car

import android.content.SharedPreferences
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.alyoushw.watchhub.player.PlayerIcons
import com.alyoushw.watchhub.ui.focusFrame
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

// ---------------------------------------------------------------------------------------------
// The floating tools (as in the phone app's YouTube): back, home, picture size and settings, on every page of the car
// ---------------------------------------------------------------------------------------------

/** The tools' settings, kept between drives (in YouTube's settings file, where the seeking choices already were). */
class CarTools(private val p: SharedPreferences) {
    /** 0 left middle, 1 top left, 2 top right, 3 bottom left, 4 bottom right, 5 free (dragged). */
    val place = mutableIntStateOf(p.getInt("car_tbPlace", 0).coerceIn(0, 5))
    /** 0 always shown, 1 see-through after a few seconds, 2 hidden until the screen is touched. */
    val show = mutableIntStateOf(p.getInt("car_tbShow", 1).coerceIn(0, 2))
    /** 0 small, 1 normal, 2 big. */
    val size = mutableIntStateOf(p.getInt("car_tbSize", 1).coerceIn(0, 2))
    val home = mutableStateOf(p.getBoolean("car_tbHome", true))
    val aspect = mutableStateOf(p.getBoolean("car_tbAspect", true))
    val freeX = mutableFloatStateOf(p.getFloat("car_tbX", 0.03f).coerceIn(0f, 1f))
    val freeY = mutableFloatStateOf(p.getFloat("car_tbY", 0.4f).coerceIn(0f, 1f))
    /** YouTube: full screen as soon as a video plays. */
    val autoFull = mutableStateOf(p.getBoolean("car_autoFull", false))
    /** Seeking in YouTube and in the subscriptions' player: two taps on a side, a sideways swipe, seconds per two taps. */
    val seekTap = mutableStateOf(p.getBoolean("car_seekTap", true))
    val seekSwipe = mutableStateOf(p.getBoolean("car_seekSwipe", true))
    val seekStep = mutableIntStateOf(p.getInt("car_seekStep", 10).takeIf { it in SeekSteps } ?: 10)
    /** Picture quality for YouTube and the player: 0 = automatic, else the height (144 … 2160). */
    val quality = mutableIntStateOf(p.getInt("car_quality", 0).takeIf { it in Qualities } ?: 0)

    fun save() {
        runCatching {
            p.edit().putInt("car_tbPlace", place.intValue).putInt("car_tbShow", show.intValue).putInt("car_tbSize", size.intValue)
                .putBoolean("car_tbHome", home.value).putBoolean("car_tbAspect", aspect.value)
                .putFloat("car_tbX", freeX.floatValue).putFloat("car_tbY", freeY.floatValue)
                .putBoolean("car_autoFull", autoFull.value).putBoolean("car_seekTap", seekTap.value)
                .putBoolean("car_seekSwipe", seekSwipe.value).putInt("car_seekStep", seekStep.intValue)
                .putInt("car_quality", quality.intValue).apply()
        }
    }
}

internal val SeekSteps = listOf(5, 10, 15, 30)

/** The qualities to choose from, as YouTube offers them (0 = automatic). */
internal val Qualities = listOf(0, 144, 240, 360, 480, 720, 1080, 1440, 2160)

internal fun qualityName(q: Int): String = when (q) { 0 -> "تلقائي"; 2160 -> "2160p (4K)"; else -> "${q}p" }

/** The page's seeking and quality settings, for CarSeekJs; a chosen quality is also kept as YouTube's own choice. */
internal fun ytSeekJs(tap: Boolean, swipe: Boolean, step: Int, q: Int): String {
    val keep = if (q > 0) ";try{var n=Date.now();localStorage.setItem('yt-player-quality',JSON.stringify({data:JSON.stringify({quality:$q,previousQuality:$q}),expiration:n+31536000000,creation:n}))}catch(e){}"
        else ";try{localStorage.removeItem('yt-player-quality')}catch(e){}"
    return "window.__whSeek={tap:$tap,swipe:$swipe,step:$step,q:$q}$keep;window.__whQ&&__whQ()"
}
private val PlaceNames = listOf("يسار وسط", "يسار فوق", "يمين فوق", "يسار تحت", "يمين تحت", "حر (اسحبه)")

private val PanelBg = Color(0xF01A1815)
private val PanelLine = Color(0xFF2C2924)
private val PanelCard = Color(0xFF221F1A)
private val PanelText = Color(0xFFF1EEE9)
private val PanelDim = Color(0xFFB5AFA6)
private val OnGold = Color(0xFF1C1206)

private fun vec(name: String, path: String) = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f)
    .addPath(addPathNodes(path), fill = SolidColor(Color.White)).build()

private val DragIcon = vec(
    "Drag",
    "M10 9h4V6h3l-5-5-5 5h3v3zm-1 1H6V7l-5 5 5 5v-3h3v-4zm14 2-5-5v3h-3v4h3v3l5-5zm-9 3h-4v3H7l5 5 5-5h-3v-3z",
)

/**
 * The tools over the whole car screen: back first (nearest the corner), then home, the picture's size where a video is
 * shown, and the settings. Where the viewer chose, shown always, see-through, or only for a few seconds after a touch.
 */
@Composable
internal fun BoxScope.CarToolBar(
    s: CarUiState,
    gold: Color,
    /** Room the side rail takes on the right, so a bar on the right sits beside it. */
    railRight: Dp,
    /** Room the car's own buttons take at the top. */
    carTop: Dp,
    hasPicture: Boolean,
    /** Lie across instead of standing (in a band whose middle is low). */
    across: Boolean = false,
    onHome: () -> Unit,
) {
    val t = s.tools
    val mode = t.show.intValue
    var recent by remember { mutableStateOf(true) }
    LaunchedEffect(s.touchAt.longValue, mode) {
        recent = true
        delay(4_000)
        recent = false
    }
    val visible = mode != 2 || recent
    val place = t.place.intValue
    val vertical = place == 0 && !across
    val right = place == 2 || place == 4
    LaunchedEffect(place) { if (place != 5) s.grab = null }
    var screen by remember { mutableStateOf(IntSize.Zero) }
    var bar by remember { mutableStateOf(IntSize.Zero) }
    val btn = when (t.size.intValue) { 0 -> 38.dp; 2 -> 56.dp; else -> 46.dp }
    Box(Modifier.matchParentSize().onSizeChanged { screen = it })
    val align = when (place) {
        0 -> AbsoluteAlignment.CenterLeft
        1 -> AbsoluteAlignment.TopLeft
        2 -> AbsoluteAlignment.TopRight
        3 -> AbsoluteAlignment.BottomLeft
        4 -> AbsoluteAlignment.BottomRight
        else -> AbsoluteAlignment.TopLeft
    }
    val position = if (place == 5) {
        Modifier.offset {
            val x = (t.freeX.floatValue * (screen.width - bar.width)).roundToInt().coerceAtLeast(0)
            val y = (t.freeY.floatValue * (screen.height - bar.height)).roundToInt().coerceAtLeast(0)
            IntOffset(x, y)
        }
    } else Modifier.padding(
        start = 10.dp, end = 10.dp + if (right) railRight else 0.dp,
        top = 10.dp + if (place == 1 || place == 2) carTop else 0.dp, bottom = 10.dp,
    )
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        AnimatedVisibility(visible, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(align).then(position)) {
            DisposableEffect(Unit) { onDispose { s.toolArea = null; s.grab = null } }
            val buttons = buildList<@Composable () -> Unit> {
                add { ToolButton(Icons.Filled.ArrowBack, "رجوع", btn, gold, mirror = true) { s.touchAt.longValue = System.currentTimeMillis(); s.back() } }
                if (t.home.value) add { ToolButton(Icons.Filled.Home, "الرئيسية", btn, gold) { onHome() } }
                if (t.aspect.value && hasPicture) add { ToolButton(PlayerIcons.Aspect, "أبعاد الصورة", btn, gold) { s.fitPanel.value = true } }
                add { ToolButton(Icons.Filled.Settings, "إعدادات الأدوات", btn, gold) { s.toolSettings.value = true } }
                if (place == 5) add {
                    // Tap it, then swipe: the bar follows (the car passes a swipe from where the finger last was).
                    Box(
                        Modifier.size(btn).clip(CircleShape).background(gold.copy(alpha = 0.16f))
                            .onGloballyPositioned { c -> val b = c.boundsInWindow(); s.grab = android.graphics.RectF(b.left, b.top, b.right, b.bottom) }
                            .pointerInput(screen, bar) {
                                detectDragGestures(onDragEnd = { t.save() }, onDragCancel = { t.save() }) { change, d ->
                                    change.consume()
                                    val rw = (screen.width - bar.width).coerceAtLeast(1)
                                    val rh = (screen.height - bar.height).coerceAtLeast(1)
                                    t.freeX.floatValue = (t.freeX.floatValue + d.x / rw).coerceIn(0f, 1f)
                                    t.freeY.floatValue = (t.freeY.floatValue + d.y / rh).coerceIn(0f, 1f)
                                    s.touchAt.longValue = System.currentTimeMillis()
                                }
                            },
                        contentAlignment = Alignment.Center,
                    ) { Icon(DragIcon, "اسحب لتحريك الأدوات", tint = gold, modifier = Modifier.size(btn * 0.55f)) }
                }
            }
            // Back is the first button from the corner: on the right side, the row is read from the right.
            val ordered = if (right && !vertical) buttons.reversed() else buttons
            val shell = Modifier
                .onSizeChanged { bar = it }
                .onGloballyPositioned { c -> val b = c.boundsInWindow(); s.toolArea = android.graphics.RectF(b.left, b.top, b.right, b.bottom) }
                .alpha(if (mode == 1 && !recent) 0.4f else 1f)
                .clip(RoundedCornerShape(50))
                .background(Color(0xB314120F))
                .border(1.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(50))
                .padding(5.dp)
            if (vertical) Column(shell, verticalArrangement = Arrangement.spacedBy(6.dp), horizontalAlignment = Alignment.CenterHorizontally) { ordered.forEach { it() } }
            else Row(shell, horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) { ordered.forEach { it() } }
        }
    }
}

@Composable
private fun ToolButton(icon: ImageVector, description: String, size: Dp, gold: Color, mirror: Boolean = false, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Box(
        Modifier.size(size).onFocusChanged { focused = it.isFocused }.focusFrame(CircleShape).clip(CircleShape)
            .background(if (focused) gold else Color.Transparent)
            .carHit(onClick).clickable(onClickLabel = description, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, description, tint = if (focused) OnGold else PanelText,
            modifier = Modifier.size(size * 0.55f).then(if (mirror) Modifier.scale(scaleX = -1f, scaleY = 1f) else Modifier))
    }
}

/** The tools' settings: YouTube's full screen, seeking, where the tools sit, how they show, which buttons, their size. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CarToolSettings(s: CarUiState, gold: Color, onClose: () -> Unit) {
    val t = s.tools
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
    fun changed() = t.save()
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    // The dim background closes on a tap (a tap, not a clickable: it must not take the remote's focus).
    Box(Modifier.fillMaxSize().background(Color(0x99000000)).carHit(onClose).pointerInput(Unit) { detectTapGestures { onClose() } }, contentAlignment = Alignment.Center) {
        Column(
            Modifier.padding(12.dp).widthIn(max = 720.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(PanelBg)
                .border(1.dp, PanelLine, RoundedCornerShape(20.dp)).carHit(null).pointerInput(Unit) { detectTapGestures { } }
                // The car's swipes scroll this panel while it is open.
                .carModalDrag(s) { d -> scope.launch { scroll.animateScrollBy(d) } }
                .verticalScroll(scroll).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("إعدادات الأدوات", color = gold, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
            SwitchRow("التشغيل بالشاشة الكاملة تلقائياً (يوتيوب)", "أول ما يشتغل الفيديو يملأ الشاشة", t.autoFull.value, gold, Modifier.focusRequester(first)) {
                t.autoFull.value = !t.autoFull.value; changed()
            }
            Section("التقديم والترجيع (يوتيوب والأفلام والمسلسلات)") {
                Chip("لمستين: يمين يقدّم ويسار يرجّع", t.seekTap.value, gold) { t.seekTap.value = !t.seekTap.value; changed() }
                Chip("سحب يمين ويسار", t.seekSwipe.value, gold) { t.seekSwipe.value = !t.seekSwipe.value; changed() }
            }
            Section("جودة الفيديو (يوتيوب والأفلام والمسلسلات)") {
                Qualities.forEach { q -> Chip(qualityName(q), t.quality.intValue == q, gold) { t.quality.intValue = q; changed(); s.applyQuality() } }
            }
            Section("كل لمستين") {
                SeekSteps.forEach { n -> Chip("$n ثواني", t.seekStep.intValue == n, gold) { t.seekStep.intValue = n; changed() } }
            }
            Section("مكان الأزرار") {
                PlaceNames.forEachIndexed { i, name -> Chip(name, t.place.intValue == i, gold) { t.place.intValue = i; changed() } }
            }
            if (t.place.intValue == 5) Text("اضغط زر التحريك في الشريط ثم اسحب، ويتذكّر مكانه.", color = PanelDim, fontSize = 13.sp)
            Section("ظهور الأزرار") {
                listOf("ظاهرة دائماً", "شفافة", "تختفي وتطلع بلمسة").forEachIndexed { i, name ->
                    Chip(name, t.show.intValue == i, gold) { t.show.intValue = i; changed() }
                }
            }
            Section("الأزرار الظاهرة (الرجوع والإعدادات دائماً)") {
                Chip("الرئيسية", t.home.value, gold) { t.home.value = !t.home.value; changed() }
                Chip("أبعاد الصورة", t.aspect.value, gold) { t.aspect.value = !t.aspect.value; changed() }
            }
            Section("حجم الأزرار") {
                listOf("صغير", "عادي", "كبير").forEachIndexed { i, name -> Chip(name, t.size.intValue == i, gold) { t.size.intValue = i; changed() } }
            }
            Text(
                "تم", color = OnGold, fontSize = 16.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.align(Alignment.CenterHorizontally).focusFrame().clip(RoundedCornerShape(50)).background(gold)
                    .carHit(onClose).clickable(onClick = onClose).padding(horizontal = 40.dp, vertical = 10.dp),
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Section(title: String, chips: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, color = PanelText, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { chips() }
    }
}

@Composable
private fun Chip(text: String, on: Boolean, gold: Color, onClick: () -> Unit) {
    Text(
        text, color = if (on) gold else PanelText.copy(alpha = 0.85f), fontSize = 14.sp,
        fontWeight = if (on) FontWeight.Bold else FontWeight.Medium,
        modifier = Modifier.focusFrame().clip(RoundedCornerShape(50))
            .background(if (on) gold.copy(alpha = 0.14f) else PanelCard)
            .border(1.dp, if (on) gold else PanelLine, RoundedCornerShape(50))
            .carHit(onClick).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp),
    )
}

@Composable
private fun SwitchRow(title: String, sub: String, on: Boolean, gold: Color, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Row(
        modifier.fillMaxWidth().focusFrame(RoundedCornerShape(14.dp)).clip(RoundedCornerShape(14.dp)).background(PanelCard)
            .carHit(onClick).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = PanelText, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            Text(sub, color = PanelDim, fontSize = 13.sp)
        }
        // A switch drawn in the app's colours.
        Box(Modifier.size(46.dp, 26.dp).clip(RoundedCornerShape(50)).background(if (on) gold else PanelLine).padding(3.dp),
            contentAlignment = if (on) Alignment.CenterStart else Alignment.CenterEnd) {
            Box(Modifier.size(20.dp).clip(CircleShape).background(if (on) OnGold else PanelDim))
        }
    }
}

/** A button for the car's tap: where it is on the screen, and what it does now (null: the tap goes on to the screen). */
internal class CarPress(val rect: android.graphics.RectF, val action: () -> (() -> Unit)?)

/** The button under a car tap: the smallest one there (a panel's button before the panel, the panel before its dim). */
internal fun hitPick(hits: Collection<CarPress>, x: Float, y: Float): CarPress? =
    hits.filter { it.rect.contains(x, y) }.minByOrNull { it.rect.width() * it.rect.height() }

/** The car screen's state, for [carHit]. */
internal val LocalCarUi = staticCompositionLocalOf<CarUiState?> { null }

/**
 * A button the car's tap presses straight away, by where it is on the screen: over a playing video or a web page the
 * tap passed on to the screen may never reach it. [onClick] null: a panel's own area, where the tap goes on as usual
 * (its sliders), and not to what lies under the panel. The smallest one under the finger wins.
 */
internal fun Modifier.carHit(onClick: (() -> Unit)?): Modifier = composed {
    val s = LocalCarUi.current ?: return@composed Modifier
    val key = remember { Any() }
    val act = rememberUpdatedState(onClick)
    DisposableEffect(key) { onDispose { s.pressAreas.remove(key) } }
    Modifier.onGloballyPositioned { c ->
        val b = c.boundsInWindow()
        if (b.width > 1f && b.height > 1f) s.pressAreas[key] = CarPress(android.graphics.RectF(b.left, b.top, b.right, b.bottom)) { act.value }
        else s.pressAreas.remove(key)
    }
}

/** An open panel the car's swipes scroll (and nothing behind it), while it is shown. */
@Composable
internal fun Modifier.carModalDrag(s: CarUiState, scroll: (Float) -> Unit): Modifier {
    val go = androidx.compose.runtime.rememberUpdatedState(scroll)
    val key = remember { Any() }
    DisposableEffect(Unit) { onDispose { if (s.modalKey === key) { s.modal = null; s.modalKey = null } } }
    return onGloballyPositioned { c ->
        val b = c.boundsInWindow()
        s.modalKey = key
        s.modal = android.graphics.RectF(b.left, b.top, b.right, b.bottom) to { d: Float -> go.value(d) }
    }
}

// ---------------------------------------------------------------------------------------------
// The scroll track beside each list: a tap anywhere on it jumps the list there (sure on every car), a drag follows
// ---------------------------------------------------------------------------------------------

/** The thumb's height, as a part of the track: the part of the list in view (never too small to see or tap). */
internal fun thumbPart(total: Int, visible: Int): Float =
    if (total <= 0) 1f else (visible.toFloat() / total).coerceIn(0.12f, 1f)

/** Where the thumb's top sits, as a part of the track, for the first item in view. */
internal fun thumbTop(first: Int, total: Int, visible: Int): Float {
    val span = total - visible
    if (span <= 0) return 0f
    return (first.toFloat() / span).coerceIn(0f, 1f) * (1f - thumbPart(total, visible))
}

/** The first item to show when the track is touched at [at] (0 top … 1 bottom): the thumb's middle goes there. */
internal fun trackFirst(at: Float, total: Int, visible: Int): Int {
    val span = total - visible
    if (span <= 0) return 0
    val th = thumbPart(total, visible)
    val p = if (th >= 1f) 0f else ((at - th / 2f) / (1f - th)).coerceIn(0f, 1f)
    return (p * span).roundToInt().coerceIn(0, span)
}

private class TrackInfo(val first: Int, val visible: Int, val total: Int, val can: Boolean)

@Composable
internal fun BoxScope.ListTrack(state: LazyListState, gold: Color, modifier: Modifier = Modifier) {
    val info by remember(state) {
        derivedStateOf {
            val li = state.layoutInfo
            TrackInfo(state.firstVisibleItemIndex, li.visibleItemsInfo.size, li.totalItemsCount, state.canScrollForward || state.canScrollBackward)
        }
    }
    val scope = rememberCoroutineScope()
    ScrollTrack(info, gold, modifier) { i -> scope.launch { runCatching { state.scrollToItem(i) } } }
}

@Composable
internal fun BoxScope.GridTrack(state: LazyGridState, gold: Color, modifier: Modifier = Modifier) {
    val info by remember(state) {
        derivedStateOf {
            val li = state.layoutInfo
            TrackInfo(state.firstVisibleItemIndex, li.visibleItemsInfo.size, li.totalItemsCount, state.canScrollForward || state.canScrollBackward)
        }
    }
    val scope = rememberCoroutineScope()
    ScrollTrack(info, gold, modifier) { i -> scope.launch { runCatching { state.scrollToItem(i) } } }
}

@Composable
private fun BoxScope.ScrollTrack(info: TrackInfo, gold: Color, modifier: Modifier, jump: (Int) -> Unit) {
    if (!info.can || info.total <= 0) return
    val latest = androidx.compose.runtime.rememberUpdatedState(info)
    val go = androidx.compose.runtime.rememberUpdatedState(jump)
    // On the start side (right, beside the rail or the categories), the whole height of the list.
    BoxWithConstraints(
        modifier.align(Alignment.CenterStart).width(34.dp).fillMaxHeight().padding(vertical = 8.dp)
            .pointerInput(Unit) {
                detectTapGestures { p -> val i = latest.value; go.value(trackFirst(p.y / size.height, i.total, i.visible)) }
            }
            .pointerInput(Unit) {
                detectVerticalDragGestures { change, _ ->
                    change.consume()
                    val i = latest.value
                    go.value(trackFirst(change.position.y / size.height, i.total, i.visible))
                }
            },
        contentAlignment = Alignment.TopCenter,
    ) {
        val h = maxHeight
        Box(Modifier.width(10.dp).fillMaxHeight().clip(RoundedCornerShape(50)).background(Color(0xFF2C2924)))
        val part = thumbPart(info.total, info.visible)
        val top = thumbTop(info.first, info.total, info.visible)
        Box(Modifier.offset(y = h * top).width(10.dp).height(h * part).clip(RoundedCornerShape(50)).background(gold))
    }
}

// ---------------------------------------------------------------------------------------------
// Which list the car's swipes move: the one last touched, framed in gold with «السحب هنا» for a moment
// ---------------------------------------------------------------------------------------------

@Composable
internal fun BoxScope.SwipeMark(on: Boolean, gold: Color) {
    if (!on) return
    Box(Modifier.matchParentSize().border(2.dp, gold.copy(alpha = 0.85f), RoundedCornerShape(14.dp)))
    var tag by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) { delay(3_000); tag = false }
    AnimatedVisibility(tag, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 10.dp)) {
        Row(Modifier.clip(RoundedCornerShape(50)).background(gold).padding(horizontal = 12.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(SwipeIcon, null, tint = OnGold, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(5.dp))
            Text("السحب هنا", color = OnGold, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        }
    }
}

private val SwipeIcon = vec("Swipe", "M12 2 7 7h3v10H7l5 5 5-5h-3V7h3z")

// ---------------------------------------------------------------------------------------------
// Seeking in the subscriptions' player, as in the phone app
// ---------------------------------------------------------------------------------------------

/** Which side a tap is on: -1 the left third (back), 1 the right third (forward), 0 the middle. */
internal fun tapSide(x: Float, width: Float): Int = when {
    width <= 0f -> 0
    x < width / 3f -> -1
    x > width * 2f / 3f -> 1
    else -> 0
}

/** Where a sideways swipe of [dx] over a [width] wide screen lands: the whole width is 3 minutes (less on a short video). */
internal fun swipeTarget(startMs: Long, dx: Float, width: Float, totalMs: Long): Long {
    if (width <= 0f) return startMs
    val span = if (totalMs > 0) minOf(totalMs, 180_000L) else 120_000L
    val t = startMs + (dx / width * span).toLong()
    return t.coerceIn(0L, if (totalMs > 0) totalMs else Long.MAX_VALUE)
}

/** «+0:45» / «-1:10». */
internal fun seekText(deltaMs: Long): String {
    val s = kotlin.math.abs(deltaMs) / 1000
    return (if (deltaMs < 0) "-" else "+") + if (s >= 60) "%d:%02d".format(s / 60, s % 60) else "$s ث"
}

// ---------------------------------------------------------------------------------------------
// The player's details, as on the phone
// ---------------------------------------------------------------------------------------------

private val Heights = listOf(144, 240, 360, 480, 576, 720, 1080, 1440, 2160, 4320)

/** A picture's quality name: by its height, or by its width for a wide film (1920×800 is 1080p). */
internal fun heightLabel(width: Int, height: Int): String {
    if (height <= 0) return ""
    val tall = maxOf(height, if (width > 0) width * 9 / 16 else 0)
    val h = Heights.firstOrNull { it >= tall * 0.9f } ?: tall
    return "${h}p"
}

/** The picture's coding, as people know it (H.264, H.265, AV1 …). */
internal fun codecName(mime: String?): String? = when (mime?.lowercase()) {
    null, "" -> null
    "video/avc" -> "H.264"
    "video/hevc" -> "H.265"
    "video/av01" -> "AV1"
    "video/x-vnd.on2.vp9" -> "VP9"
    "video/x-vnd.on2.vp8" -> "VP8"
    "video/mpeg2" -> "MPEG-2"
    "video/mp4v-es" -> "MPEG-4"
    "video/dolby-vision" -> "Dolby Vision"
    "audio/mp4a-latm" -> "AAC"
    "audio/ac3" -> "AC3"
    "audio/eac3" -> "E-AC3"
    "audio/mpeg" -> "MP3"
    "audio/opus" -> "Opus"
    else -> mime.substringAfter('/').uppercase().takeIf { it.isNotBlank() }
}

/** Frames a second, rounded (23.976 is 24fps); null when not known. */
internal fun fpsLabel(rate: Float): String? = if (rate > 0f && rate < 1000f) "${Math.round(rate)}fps" else null

/** The speeds to choose from. */
internal val Speeds = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)

internal fun speedLabel(v: Float): String = if (v == 1f) "عادي" else (if (v % 1f == 0f) v.toInt().toString() else v.toString()) + "×"

/** The sleep timer's choices in minutes: 0 off, -1 the end of this episode. */
internal val SleepChoices = listOf(0, 15, 30, 45, 60, 90, 120, -1)

internal fun sleepLabel(m: Int): String = when (m) { 0 -> "إيقاف المؤقت"; -1 -> "نهاية الحلقة"; 60 -> "ساعة"; 90 -> "ساعة ونص"; 120 -> "ساعتين"; else -> "$m دقيقة" }
