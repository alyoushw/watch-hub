package com.alyoushw.watchhub.player

import android.annotation.SuppressLint
import android.content.SharedPreferences
import android.view.MotionEvent
import android.view.View
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableLongState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.alyoushw.watchhub.ui.Gold
import com.alyoushw.watchhub.ui.focusFrame
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/** The YouTube page's tool settings, kept between visits. */
internal class ToolPrefs(private val p: SharedPreferences) {
    /** 0 left middle, 1 top left, 2 top right, 3 bottom left, 4 bottom right, 5 free (dragged). */
    val place = mutableIntStateOf(p.getInt("tbPlace", 0).coerceIn(0, 5))

    /** 0 always shown, 1 see-through, 2 hidden until the screen is touched. */
    val show = mutableIntStateOf(p.getInt("tbShow", 0).coerceIn(0, 2))
    val big = mutableStateOf(p.getBoolean("tbBig", false))
    val home = mutableStateOf(p.getBoolean("tbHome", true))
    val size = mutableStateOf(p.getBoolean("tbSize", true))
    val remote = mutableStateOf(p.getBoolean("tbRemote", true))
    val voice = mutableStateOf(p.getBoolean("tbVoice", true))
    val autoFull = mutableStateOf(p.getBoolean("autoFull", false))
    val freeX = mutableFloatStateOf(p.getFloat("tbX", 0.03f))
    val freeY = mutableFloatStateOf(p.getFloat("tbY", 0.05f))

    /** The picture choice (index in the panel) and zoom, kept for every video. */
    val fit = mutableIntStateOf(p.getInt("fit", 0).coerceIn(0, 5))
    val zoom = mutableFloatStateOf(p.getFloat("zoom", 1f).coerceIn(1f, 1.5f))

    /** Seeking with two taps (right side forward, left back) and / or a sideways swipe. */
    val seekTap = mutableStateOf(p.getBoolean("seekTap", true))
    val seekSwipe = mutableStateOf(p.getBoolean("seekSwipe", true))
    val seekStep = mutableIntStateOf(p.getInt("seekStep", 10))

    /** Picture quality: 0 = YouTube decides, else the highest height (480, 720, 1080). */
    val quality = mutableIntStateOf(p.getInt("quality", 0))

    fun save() = p.edit()
        .putInt("tbPlace", place.intValue).putInt("tbShow", show.intValue).putBoolean("tbBig", big.value)
        .putBoolean("tbHome", home.value).putBoolean("tbSize", size.value).putBoolean("tbRemote", remote.value).putBoolean("tbVoice", voice.value)
        .putBoolean("autoFull", autoFull.value).putFloat("tbX", freeX.floatValue).putFloat("tbY", freeY.floatValue)
        .putInt("fit", fit.intValue).putFloat("zoom", zoom.floatValue)
        .putBoolean("seekTap", seekTap.value).putBoolean("seekSwipe", seekSwipe.value).putInt("seekStep", seekStep.intValue).putInt("quality", quality.intValue)
        .apply()

    /** The page's seeking settings, for [SeekScript]. */
    fun seekJs(): String {
        val q = quality.intValue
        // YouTube's own remembered quality, read when a video starts.
        val keep = if (q > 0) {
            ";try{var n=Date.now();localStorage.setItem('yt-player-quality',JSON.stringify({data:JSON.stringify({quality:$q,previousQuality:$q})," +
                "expiration:n+31536000000,creation:n}))}catch(e){}"
        } else ""
        return "window.__whSeek={tap:${seekTap.value},swipe:${seekSwipe.value},step:${seekStep.intValue},q:$q}$keep"
    }
}

private fun vec(name: String, path: String) = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f)
    .addPath(addPathNodes(path), fill = SolidColor(Color.White)).build()

private val RemoteIcon = vec(
    "Remote",
    "M15 9H9c-.55 0-1 .45-1 1v12c0 .55.45 1 1 1h6c.55 0 1-.45 1-1V10c0-.55-.45-1-1-1zm-3 6c-1.1 0-2-.9-2-2s.9-2 2-2 2 .9 2 2-.9 2-2 2zM7.05 6.05l1.41 1.41C9.37 6.56 10.62 6 12 6s2.63.56 3.54 1.46l1.41-1.41C15.68 4.78 13.93 4 12 4s-3.68.78-4.95 2.05zM12 0C8.96 0 6.21 1.23 4.22 3.22l1.41 1.41C7.26 3.01 9.51 2 12 2s4.74 1.01 6.36 2.64l1.41-1.41C17.79 1.23 15.04 0 12 0z",
)
private val DragIcon = vec(
    "Drag",
    "M11 18c0 1.1-.9 2-2 2s-2-.9-2-2 .9-2 2-2 2 .9 2 2zm-2-8c-1.1 0-2 .9-2 2s.9 2 2 2 2-.9 2-2-.9-2-2-2zm0-6c-1.1 0-2 .9-2 2s.9 2 2 2 2-.9 2-2-.9-2-2-2zm6 4c1.1 0 2-.9 2-2s-.9-2-2-2-2 .9-2 2 .9 2 2 2zm0 2c-1.1 0-2 .9-2 2s.9 2 2 2 2-.9 2-2-.9-2-2-2zm0 6c-1.1 0-2 .9-2 2s.9 2 2 2 2-.9 2-2-.9-2-2-2z",
)
private val MinusIcon = vec("Minus", "M19 13H5v-2h14v2z")
private val HistoryIcon = vec(
    "History",
    "M13 3c-4.97 0-9 4.03-9 9H1l3.89 3.89.07.14L9 12H6c0-3.87 3.13-7 7-7s7 3.13 7 7-3.13 7-7 7c-1.93 0-3.68-.79-4.94-2.06l-1.42 1.42C8.27 19.99 10.51 21 13 21c4.97 0 9-4.03 9-9s-4.03-9-9-9zm-1 5v5l4.28 2.54.72-1.21-3.5-2.08V8H12z",
)
private val YouTubeHomeIcon = vec(
    "YouTubeHome",
    "M18 5H6a4 4 0 0 0-4 4v6a4 4 0 0 0 4 4h12a4 4 0 0 0 4-4V9a4 4 0 0 0-4-4zm2 10a2 2 0 0 1-2 2H6a2 2 0 0 1-2-2V9a2 2 0 0 1 2-2h12a2 2 0 0 1 2 2zM10 9v6l5-3z",
)
private val MicIcon = vec(
    "Mic",
    "M12 14c1.66 0 2.99-1.34 2.99-3L15 5c0-1.66-1.34-3-3-3S9 3.34 9 5v6c0 1.66 1.34 3 3 3zm5.3-3c0 3-2.54 5.1-5.3 5.1S6.7 14 6.7 11H5c0 3.41 2.72 6.23 6 6.72V21h2v-3.28c3.28-.48 6-3.3 6-6.72h-1.7z",
)

private val Dark = Color(0xF01A1815)
private val Line = Color(0xFF3A342A)
private val Card = Color(0xFF221F1A)
private val Dim = Color(0xFFB5AD9E)

/**
 * The floating tools: back, home, picture size, on-screen remote and settings, placed where the
 * viewer chose, shown always, see-through, or only for a few seconds after a touch.
 */
@Composable
internal fun BoxScope.ToolBar(
    tools: ToolPrefs,
    touches: MutableLongState,
    screen: IntSize,
    tvInterface: Boolean,
    sizeChanged: Boolean,
    remoteOn: Boolean,
    backFocus: FocusRequester,
    onBack: () -> Unit,
    onHome: () -> Unit,
    onSize: () -> Unit,
    onRemote: () -> Unit,
    onSettings: () -> Unit,
    onVoice: () -> Unit,
    onHistory: () -> Unit,
    onTypeSearch: () -> Unit = {},
    onYouTubeHome: () -> Unit = {},
) {
    val mode = tools.show.intValue
    var recent by remember { mutableStateOf(true) }
    var focused by remember { mutableStateOf(false) }
    LaunchedEffect(touches.longValue, mode) {
        recent = true
        delay(4_000)
        recent = false
    }
    val visible = mode != 2 || recent || focused
    val place = tools.place.intValue
    val vertical = place == 0
    var barSize by remember { mutableStateOf(IntSize.Zero) }
    val align = when (place) {
        0 -> Alignment.CenterStart
        1 -> Alignment.TopStart
        2 -> Alignment.TopEnd
        3 -> Alignment.BottomStart
        4 -> Alignment.BottomEnd
        else -> Alignment.TopStart
    }
    val btn = if (tools.big.value) 56.dp else 44.dp
    val position = if (place == 5) {
        Modifier.offset {
            val x = (tools.freeX.floatValue * (screen.width - barSize.width)).roundToInt().coerceAtLeast(0)
            val y = (tools.freeY.floatValue * (screen.height - barSize.height)).roundToInt().coerceAtLeast(0)
            IntOffset(x, y)
        }
    } else Modifier.padding(8.dp)

    AnimatedVisibility(visible, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(align).then(position)) {
        val content: @Composable () -> Unit = {
            ToolButton(Icons.AutoMirrored.Filled.ArrowBack, "رجوع", btn, modifier = Modifier.focusRequester(backFocus), onClick = onBack)
            if (tools.home.value) ToolButton(Icons.Filled.Home, "رئيسية التطبيق", btn, onClick = onHome)
            ToolButton(YouTubeHomeIcon, "رئيسية يوتيوب", btn, gold = true, onClick = onYouTubeHome)
            if (tools.size.value) ToolButton(PlayerIcons.Aspect, "أبعاد الصورة", btn, highlight = sizeChanged, onClick = onSize)
            if (tvInterface && tools.remote.value) ToolButton(RemoteIcon, "ريموت على الشاشة", btn, highlight = remoteOn, onClick = onRemote)
            ToolButton(Icons.Filled.Search, "بحث بالكتابة", btn, onClick = onTypeSearch)
            if (tools.voice.value) ToolButton(MicIcon, "بحث بالصوت", btn, onClick = onVoice)
            if (!tvInterface) ToolButton(HistoryIcon, "أكمل المشاهدة", btn, onClick = onHistory)
            ToolButton(Icons.Filled.Settings, "إعدادات الأدوات", btn, onClick = onSettings)
            if (place == 5) {
                Box(
                    Modifier.size(btn * 0.8f).pointerInput(screen, barSize) {
                        detectDragGestures(onDragEnd = { tools.save() }) { change, d ->
                            change.consume()
                            val rw = (screen.width - barSize.width).coerceAtLeast(1)
                            val rh = (screen.height - barSize.height).coerceAtLeast(1)
                            tools.freeX.floatValue = (tools.freeX.floatValue + d.x / rw).coerceIn(0f, 1f)
                            tools.freeY.floatValue = (tools.freeY.floatValue + d.y / rh).coerceIn(0f, 1f)
                            touches.longValue = System.currentTimeMillis()
                        }
                    },
                    contentAlignment = Alignment.Center,
                ) { Icon(DragIcon, "اسحب لتحريك الأدوات", tint = Gold, modifier = Modifier.size(btn * 0.5f)) }
            }
        }
        val shell = Modifier
            .onSizeChanged { barSize = it }
            .onFocusChanged { focused = it.hasFocus }
            .alpha(if (mode == 1 && !recent && !focused) 0.35f else 1f)
            .clip(RoundedCornerShape(50))
            .background(Color.Black.copy(alpha = 0.55f))
            .border(1.dp, Color.White.copy(alpha = 0.2f), RoundedCornerShape(50))
            .padding(5.dp)
        if (vertical) {
            Column(shell, verticalArrangement = Arrangement.spacedBy(6.dp), horizontalAlignment = Alignment.CenterHorizontally) { content() }
        } else {
            Row(shell, horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) { content() }
        }
    }
}

@Composable
private fun ToolButton(
    icon: ImageVector,
    description: String,
    size: androidx.compose.ui.unit.Dp,
    highlight: Boolean = false,
    modifier: Modifier = Modifier,
    gold: Boolean = false,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    Box(
        modifier
            .size(size)
            .onFocusChanged { focused = it.isFocused }
            .focusFrame(CircleShape)
            .clip(CircleShape)
            .background(if (focused) Gold else if (highlight) Gold.copy(alpha = 0.18f) else Color.Transparent)
            .clickable(onClickLabel = description, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, description, tint = if (focused) Color.Black else if (highlight || gold) Gold else Color.White, modifier = Modifier.size(size * 0.55f))
    }
}

/** «أبعاد الصورة»: the six shapes and a zoom bar over the bottom of the picture, as in the car version. */
@Composable
internal fun FitPanel(
    fits: List<Pair<String, Int>>,
    selected: Int,
    zoom: Float,
    onPick: (Int) -> Unit,
    onZoom: (Float) -> Unit,
    onReset: () -> Unit,
    onClose: () -> Unit,
) {
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
    // The dim background closes on a tap (a tap, not a clickable: it must not take the remote's focus).
    Box(Modifier.fillMaxSize().background(Color(0x55000000)).pointerInput(Unit) { detectTapGestures { onClose() } }) {
        Column(
            Modifier.align(Alignment.BottomCenter).padding(12.dp).widthIn(max = 640.dp).fillMaxWidth()
                .clip(RoundedCornerShape(20.dp)).background(Dark).border(1.dp, Line, RoundedCornerShape(20.dp))
                .pointerInput(Unit) { detectTapGestures { } }.padding(14.dp),
        ) {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("أبعاد الصورة", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.weight(1f))
                    Text(
                        "رجوع للأصل", color = Gold, fontSize = 14.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.focusFrame().clip(RoundedCornerShape(50)).border(1.dp, Gold, RoundedCornerShape(50))
                            .clickable(onClick = onReset).padding(horizontal = 14.dp, vertical = 6.dp),
                    )
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    fits.forEachIndexed { i, (name, kind) ->
                        val on = i == selected
                        val c = if (on) Gold else Color.White
                        Column(
                            Modifier.weight(1f).then(if (on) Modifier.focusRequester(first) else Modifier)
                                .focusFrame(RoundedCornerShape(14.dp)).clip(RoundedCornerShape(14.dp))
                                .background(if (on) Gold.copy(alpha = 0.16f) else Card)
                                .border(if (on) 2.dp else 1.dp, if (on) Gold else Line, RoundedCornerShape(14.dp))
                                .clickable { onPick(i) }.padding(vertical = 9.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            // The shape, drawn: a frame of that shape (dashed look for «stretch»: thinner, wider).
                            val (w, h) = when (kind) { 0 -> 28 to 16; 1 -> 32 to 22; 2 -> 36 to 18; 3 -> 32 to 18; 4 -> 24 to 18; else -> 36 to 15 }
                            Box(Modifier.size(38.dp, 24.dp), contentAlignment = Alignment.Center) {
                                Box(Modifier.size(w.dp, h.dp).border(if (kind == 1) 3.dp else 2.dp, c, RoundedCornerShape(3.dp)))
                            }
                            Text(name, color = c, fontSize = 12.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium, maxLines = 1)
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("تكبير", color = Dim, fontSize = 14.sp)
                    Spacer(Modifier.width(6.dp))
                    SmallRound(Icons.Filled.Add, "تكبير") { onZoom((zoom + 0.05f).coerceAtMost(1.5f)) }
                    Slider(
                        value = (zoom * 100f).coerceIn(100f, 150f),
                        onValueChange = { onZoom((Math.round(it / 5f) * 5).coerceIn(100, 150) / 100f) },
                        valueRange = 100f..150f, steps = 9, modifier = Modifier.weight(1f).padding(horizontal = 4.dp),
                        colors = SliderDefaults.colors(thumbColor = Gold, activeTrackColor = Gold, inactiveTrackColor = Line),
                    )
                    SmallRound(MinusIcon, "تصغير") { onZoom((zoom - 0.05f).coerceAtLeast(1f)) }
                    Spacer(Modifier.width(6.dp))
                    Text("${Math.round(zoom * 100)}%", color = Gold, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun SmallRound(icon: ImageVector, description: String, onClick: () -> Unit) {
    Box(
        Modifier.size(34.dp).focusFrame(CircleShape).clip(CircleShape).background(Card).border(1.dp, Line, CircleShape)
            .clickable(onClickLabel = description, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, description, tint = Color.White, modifier = Modifier.size(18.dp)) }
}

/** The tools' settings: full screen on play, where the tools sit, how they show, which buttons. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ToolSettings(
    tools: ToolPrefs,
    tvInterface: Boolean,
    pageSize: Float,
    interfaceName: String,
    onPageSize: (Float) -> Unit,
    onAutoFull: (Boolean) -> Unit,
    onSeek: () -> Unit,
    onInterface: () -> Unit,
    onClose: () -> Unit,
    onTitleStyle: () -> Unit = {},
) {
    val first = remember { FocusRequester() }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
    fun changed() = tools.save()
    Box(Modifier.fillMaxSize().background(Color(0x88000000)).pointerInput(Unit) { detectTapGestures { onClose() } }) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            Column(
                Modifier.align(Alignment.Center).padding(16.dp).widthIn(max = 560.dp).fillMaxWidth().heightIn(max = 620.dp)
                    .clip(RoundedCornerShape(20.dp)).background(Dark).border(1.dp, Line, RoundedCornerShape(20.dp))
                    .pointerInput(Unit) { detectTapGestures { } }.verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Text("إعدادات أدوات اليوتيوب", color = Gold, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
                if (!tvInterface) {
                    SwitchRow(
                        "التشغيل بالشاشة الكاملة تلقائياً", "أول ما يشتغل الفيديو يملأ الشاشة",
                        tools.autoFull.value, Modifier.focusRequester(first),
                    ) {
                        tools.autoFull.value = !tools.autoFull.value
                        changed()
                        onAutoFull(tools.autoFull.value)
                    }
                }
                if (!tvInterface) {
                    Section("التقديم والترجيع") {
                        Chip("لمستين: يمين يقدّم ويسار يرجّع", tools.seekTap.value) { tools.seekTap.value = !tools.seekTap.value; changed(); onSeek() }
                        Chip("سحب يمين ويسار", tools.seekSwipe.value) { tools.seekSwipe.value = !tools.seekSwipe.value; changed(); onSeek() }
                    }
                    Section("جودة الفيديو (أقل = تقطيع أقل)") {
                        listOf(0 to "تلقائي", 480 to "480", 720 to "720", 1080 to "1080").forEach { (n, label) ->
                            Chip(label, tools.quality.intValue == n) { tools.quality.intValue = n; changed(); onSeek() }
                        }
                    }
                    Section("كل لمستين") {
                        listOf(5, 10, 15, 30).forEach { n ->
                            Chip("$n ثواني", tools.seekStep.intValue == n) { tools.seekStep.intValue = n; changed(); onSeek() }
                        }
                    }
                }
                Section("مكان الأزرار") {
                    listOf("يسار وسط", "يسار فوق", "يمين فوق", "يسار تحت", "يمين تحت", "حر (اسحبها)").forEachIndexed { i, s ->
                        Chip(s, tools.place.intValue == i, if (tvInterface && i == 0) Modifier.focusRequester(first) else Modifier) {
                            tools.place.intValue = i
                            changed()
                        }
                    }
                }
                Section("ظهور الأزرار") {
                    listOf("ظاهرة دائماً", "شفافة", "تختفي وتطلع بلمسة").forEachIndexed { i, s ->
                        Chip(s, tools.show.intValue == i) {
                            tools.show.intValue = i
                            changed()
                        }
                    }
                }
                if (!tvInterface) {
                    // The video's name and date on top in full screen.
                    var tMode by remember { mutableStateOf(YtTitle.mode(ctx)) }
                    var tAlpha by remember { mutableStateOf(YtTitle.alpha(ctx)) }
                    Section("اسم المقطع وتاريخه فوق") {
                        listOf(YtTitle.WITH_BUTTONS to "مع الأزرار ثم يختفي", YtTitle.ALWAYS to "ثابت دائماً", YtTitle.NEVER to "مخفي").forEach { (m, s) ->
                            Chip(s, tMode == m) { tMode = m; YtTitle.setMode(ctx, m); onTitleStyle() }
                        }
                    }
                    if (tMode != YtTitle.NEVER) {
                        fun setA(a: Float) { tAlpha = a.coerceIn(0.2f, 1f); YtTitle.setAlpha(ctx, tAlpha); onTitleStyle() }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("الوضوح", color = Dim, fontSize = 14.sp)
                            Spacer(Modifier.width(6.dp))
                            SmallRound(MinusIcon, "أشف") { setA(tAlpha - 0.1f) }
                            Slider(
                                value = tAlpha, onValueChange = { setA(it) }, valueRange = 0.2f..1f,
                                modifier = Modifier.weight(1f).padding(horizontal = 4.dp),
                                colors = SliderDefaults.colors(thumbColor = Gold, activeTrackColor = Gold, inactiveTrackColor = Line),
                            )
                            SmallRound(Icons.Filled.Add, "أوضح") { setA(tAlpha + 0.1f) }
                        }
                        Text("ولما يتغير المقطع يطلع اسمه كم ثانية.", color = Dim, fontSize = 12.sp)
                    }
                }
                Section("الأزرار الظاهرة") {
                    Chip("الرئيسية", tools.home.value) { tools.home.value = !tools.home.value; changed() }
                    Chip("أبعاد الصورة", tools.size.value) { tools.size.value = !tools.size.value; changed() }
                    Chip("بحث بالصوت", tools.voice.value) { tools.voice.value = !tools.voice.value; changed() }
                    if (tvInterface) Chip("الريموت", tools.remote.value) { tools.remote.value = !tools.remote.value; changed() }
                }
                Section("حجم الأزرار") {
                    Chip("عادي", !tools.big.value) { tools.big.value = false; changed() }
                    Chip("كبير (للسيارة)", tools.big.value) { tools.big.value = true; changed() }
                }
                if (!tvInterface) {
                    Section("حجم الصفحة ${Math.round(pageSize * 100)}%") {
                        Chip("أصغر", false) { onPageSize(-0.05f) }
                        Chip("أكبر", false) { onPageSize(0.05f) }
                    }
                }
                Section("الواجهة: $interfaceName") {
                    Chip("واجهة ثانية", false, onClick = onInterface)
                }
                Text(
                    "تم", color = Color.Black, fontSize = 15.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.align(Alignment.CenterHorizontally).focusFrame().clip(RoundedCornerShape(50)).background(Gold)
                        .clickable(onClick = onClose).padding(horizontal = 36.dp, vertical = 10.dp),
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Section(title: String, chips: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { chips() }
    }
}

@Composable
private fun Chip(text: String, on: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Text(
        text, color = if (on) Gold else Color.White.copy(alpha = 0.85f), fontSize = 14.sp,
        fontWeight = if (on) FontWeight.Bold else FontWeight.Medium,
        modifier = modifier.focusFrame().clip(RoundedCornerShape(50))
            .background(if (on) Gold.copy(alpha = 0.14f) else Card)
            .border(1.dp, if (on) Gold else Line, RoundedCornerShape(50))
            .clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 7.dp),
    )
}

@Composable
private fun SwitchRow(title: String, sub: String, on: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Row(
        modifier.fillMaxWidth().focusFrame(RoundedCornerShape(14.dp)).clip(RoundedCornerShape(14.dp)).background(Card)
            .clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            Text(sub, color = Dim, fontSize = 12.sp)
        }
        Switch(
            checked = on, onCheckedChange = null,
            colors = SwitchDefaults.colors(checkedTrackColor = Gold, checkedThumbColor = Color.Black, uncheckedTrackColor = Line, uncheckedThumbColor = Dim),
        )
    }
}

/**
 * Installed in the page: when a video starts on a watch page and `window.__whAuto` is on, its
 * player goes full screen once per video (leaving full screen keeps it out for that video).
 * YouTube allows full screen only right after a tap, so the app taps the page once (`WHFull.tap`)
 * and the tap, held back from YouTube, asks for full screen.
 */
internal val AutoFullScript = """
    (function(){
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
    })();
""".trimIndent()

/**
 * Installed in the page: two taps on the video's right side go forward `__whSeek.step` seconds,
 * on its left side back (more taps, more steps); a sideways swipe on the video seeks (the whole
 * width = 90 seconds). A small label shows how far.
 */
internal val SeekScript = """
    (function(){
      if (window.__whSk) return; window.__whSk = 1;
      var lastT = 0, lastSide = 0, count = 0, sx = 0, sy = 0, start = 0, swiping = false, sv = null, label = null, hideT = 0;
      function cfg(){ return window.__whSeek || {tap: true, swipe: true, step: 10}; }
      function videoAt(t){
        var p = t && t.closest ? t.closest('.html5-video-player, #player-container-id, ytm-player') : null;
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
      // A press that lasts a little (a slow car screen) is not the computer's right-click: YouTube's own menu never opens.
      // Held at the window, before any of the page's own listeners; a car screen may send its presses as a mouse.
      window.addEventListener('contextmenu', function(e){ e.preventDefault(); e.stopImmediatePropagation(); }, true);
      ['mousedown', 'mouseup', 'auxclick'].forEach(function(t){
        window.addEventListener(t, function(e){ if (e.button === 2) { e.preventDefault(); e.stopImmediatePropagation(); } }, true);
      });
      // The regular (computer) look, not full screen: a press on a playing video (a finger or a car screen's mouse) shows
      // YouTube's buttons instead of pausing it, and the buttons go after 3 s, as on a phone. A press on the buttons, or on a
      // paused video, stays YouTube's.
      function desk(){ return location.hostname === 'www.youtube.com' && !(document.fullscreenElement || document.webkitFullscreenElement); }
      function onVideo(t){
        if (!t || !t.closest || !t.closest('#movie_player, .html5-video-player')) return null;
        if (t.closest('.ytp-chrome-bottom, .ytp-chrome-top, .ytp-popup, .ytp-ce-element, .ytp-ad-module, .ytp-paid-content-overlay, button, a')) return null;
        var p = t.closest('#movie_player, .html5-video-player'), v = p.querySelector('video');
        return v && !v.paused && v.duration ? p : null;
      }
      // YouTube's own menu is never drawn; in full screen its own bar is not either (the app shows its own buttons and bar).
      (function(){
        var st = document.createElement('style');
        // Full screen asked by the app on the player itself may not carry YouTube's .ytp-fullscreen: matched by :fullscreen too.
        var parts = ['.ytp-chrome-bottom', '.ytp-chrome-top', '.ytp-gradient-bottom', '.ytp-gradient-top', '.ytp-fullerscreen-edu-button',
          '.ytp-fullscreen-grid', '.ytp-fullscreen-quick-actions', '.ytp-speedmaster-overlay', '.ytp-overlay-bottom-right', '.ytp-overlay-top-right'];
        var sel = [];
        ['.ytp-fullscreen ', ':fullscreen ', ':-webkit-full-screen '].forEach(function(f){ parts.forEach(function(x){ sel.push(f + x); }); });
        // YouTube's own buttons are never drawn, in any look: a press on the video brings the app's own (one layer only).
        sel = sel.concat(['.ytp-chrome-bottom', '.ytp-chrome-top', '.ytp-gradient-bottom', '.ytp-gradient-top', '#player-control-overlay']);
        st.textContent = '.ytp-contextmenu{display:none!important}' + sel.join(',') + '{display:none!important}';
        (document.head || document.documentElement).appendChild(st);
      })();
      var MONTHS = ['يناير','فبراير','مارس','أبريل','مايو','يونيو','يوليو','أغسطس','سبتمبر','أكتوبر','نوفمبر','ديسمبر'];
      // «نُشر 14 ديسمبر 2026 (قبل 3 أيام)» from a date such as 2026-12-14 or 2026-12-14T03:00:00-08:00 ('' when unknown).
      function published(d, now){
        var m = /^(\d{4})-(\d{2})-(\d{2})/.exec(d || '');
        if (!m) return '';
        var y = +m[1], mo = +m[2], da = +m[3];
        if (mo < 1 || mo > 12) return '';
        var n = new Date(now || Date.now());
        var days = Math.floor((Date.UTC(n.getFullYear(), n.getMonth(), n.getDate()) - Date.UTC(y, mo - 1, da)) / 86400000);
        var ago = days <= 0 ? 'اليوم' : days === 1 ? 'أمس' : days === 2 ? 'قبل يومين' : days <= 10 ? 'قبل ' + days + ' أيام' :
          days < 30 ? 'قبل ' + days + ' يوم' : days < 60 ? 'قبل شهر' : days < 365 ? 'قبل ' + Math.floor(days / 30) + ' شهور' :
          days < 730 ? 'قبل سنة' : 'قبل ' + Math.floor(days / 365) + ' سنوات';
        return 'نُشر ' + da + ' ' + MONTHS[mo - 1] + ' ' + y + ' (' + ago + ')';
      }
      // The playing video's name, and its channel with the publish date, for the app's own buttons.
      window.__whMeta = function(){ if (fs()) sendMeta(); };
      function sendMeta(){
        if (!window.WHTap || !WHTap.info) return;
        try {
          var md = navigator.mediaSession && navigator.mediaSession.metadata;
          var tt = (md && md.title) || ((document.querySelector('#movie_player .ytp-title-link, h1.ytd-watch-metadata, .slim-video-information-title') || {}).textContent || '');
          if (!tt) tt = document.title.replace(/^\(\d+\)\s*/, '').replace(/\s*-\s*YouTube$/, '');
          var ch = (md && md.artist) || ((document.querySelector('#owner #channel-name a, ytd-channel-name a, .slim-owner-channel-name') || {}).textContent || '');
          var pd = '';
          try {
            var pl = document.getElementById('movie_player');
            var r = pl && pl.getPlayerResponse && pl.getPlayerResponse();
            var mf = r && r.microformat && r.microformat.playerMicroformatRenderer;
            pd = published(mf && (mf.publishDate || mf.uploadDate));
          } catch (z) {}
          // Not in the player's answer (a video opened from another): the page's own date, only if it is this video's.
          if (!pd) try {
            var vid = new URLSearchParams(location.search).get('v') || '';
            var idm = document.querySelector('meta[itemprop="identifier"]');
            var dm = document.querySelector('meta[itemprop="datePublished"], meta[itemprop="uploadDate"]');
            if (dm && (!idm || idm.content === vid)) pd = published(dm.content);
          } catch (z) {}
          // Else the date as the page writes it under the video («15 hours ago», «19 Dec 2026»).
          if (!pd) try {
            var spans = document.querySelectorAll('ytd-watch-info-text #info span, #info-strings yt-formatted-string, ytm-slim-video-information-renderer .secondary-text span');
            for (var i = 0; i < spans.length && !pd; i++) {
              var tx = (spans[i].textContent || '').trim();
              if (/(\d{4}|ago|منذ|قبل|أمس|اليوم)/i.test(tx) && !/(view|مشاهد)/i.test(tx) && tx.length < 40) pd = 'نُشر ' + tx;
            }
          } catch (z) {}
          ch = String(ch).trim();
          WHTap.info(String(tt).trim(), pd ? (ch ? ch + ' · ' + pd : pd) : ch);
        } catch (x) {}
      }
      function adHit(t){ return !!(t && t.closest && t.closest('.ytp-ad-module, .ytp-ad-overlay-container, [class*="skip"]')); }
      // Full screen: a press on the video (a finger or a car screen's mouse) shows the app's own buttons, never YouTube's
      // pause, and a quick double press does not leave full screen.
      // YouTube's own buttons still left in full screen (its «unmute» one) are pressed as usual.
      function ytButton(t){ return !!(t && t.closest && t.closest('.ytp-unmute, .ytp-button, button, a, [role="button"]')); }
      // Only on a video page in full screen: a page left thinking it is in full screen (home, search…) never swallows the
      // presses on its buttons and lists.
      function inFs(t){ return !!fs() && /^\/(watch|shorts\/)/.test(location.pathname); }
      window.addEventListener('click', function(e){
        if (!inFs(e.target) || !window.WHTap || e.button !== 0 || adHit(e.target) || ytButton(e.target)) return;
        var v = document.querySelector('#movie_player video') || document.querySelector('video');
        if (!v) return;
        e.preventDefault(); e.stopImmediatePropagation();
        sendMeta();
        WHTap.tap(!!v.paused);
      }, true);
      window.addEventListener('dblclick', function(e){
        if (inFs(e.target) && !adHit(e.target)) { e.preventDefault(); e.stopImmediatePropagation(); }
      }, true);
      var hideTimer = 0;
      function wake(p, x, y){
        try { if (p.wakeUpControls) p.wakeUpControls(); else p.dispatchEvent(new MouseEvent('mousemove', {bubbles: true, clientX: x, clientY: y, view: window})); } catch (z) {}
        clearTimeout(hideTimer);
        hideTimer = setTimeout(function(){
          var v = p.querySelector('video');
          if (!v || v.paused) return;
          try { p.dispatchEvent(new MouseEvent('mouseleave', {bubbles: false, view: window})); } catch (z) {}
          try { p.dispatchEvent(new MouseEvent('mouseout', {bubbles: true, view: window, relatedTarget: document.body})); } catch (z) {}
        }, 3000);
      }
      // Not full screen (the regular page, the small player while browsing): a press on the video takes it to full screen,
      // where the app's own buttons show at once.
      function playerAt(t){
        if (!t || !t.closest || adHit(t) || ytButton(t)) return null;
        var p = t.closest('#movie_player, .html5-video-player, #player-container-id, ytm-player');
        return p && p.querySelector('video') ? p : null;
      }
      function goFull(p){
        try {
          var r = p.requestFullscreen ? p.requestFullscreen() : (p.webkitRequestFullscreen && p.webkitRequestFullscreen());
          if (r && r.catch) r.catch(function(){});
        } catch (x) {}
        setTimeout(function(){
          if (!fs() || !window.WHTap) return;
          var v = fsVideo();
          sendMeta();
          WHTap.tap(!!(v && v.paused));
        }, 600);
      }
      window.addEventListener('click', function(e){
        if (fs() || e.button !== 0) return;
        var p = playerAt(e.target);
        if (!p) return;
        e.preventDefault(); e.stopImmediatePropagation();
        goFull(p);
      }, true);
      // A mouse resting on the player after a press keeps YouTube's buttons up: they still go 3 s after the last move.
      window.addEventListener('mousemove', function(e){
        if (!desk()) return;
        var p = e.target && e.target.closest ? e.target.closest('#movie_player, .html5-video-player') : null;
        if (p && !e.target.closest('.ytp-chrome-bottom, .ytp-popup')) wake(p, e.clientX, e.clientY);
      }, true);
      var mode = null, ey = 0;
      function fs(){ return document.fullscreenElement || document.webkitFullscreenElement; }
      function boxOf(v){ return (v.closest && v.closest('.html5-video-player')) || v; }
      // Swiping up in full screen: out of full screen, to the suggested videos under the player.
      function suggestions(){
        var ex = document.exitFullscreen || document.webkitExitFullscreen;
        try { if (ex) ex.call(document); } catch (x) {}
        setTimeout(function(){
          var r = document.querySelector('ytm-item-section-renderer[section-identifier="related-items"], ytm-watch-next-secondary-results-renderer, #related, ytd-watch-next-secondary-results-renderer');
          if (r && r.scrollIntoView) r.scrollIntoView({behavior: 'smooth', block: 'start'}); else window.scrollBy(0, innerHeight * 0.6);
        }, 500);
      }
      document.addEventListener('touchstart', function(e){
        if (e.touches.length !== 1) { sv = null; return; }
        var t = e.touches[0];
        sv = videoAt(e.target);
        sx = t.clientX; sy = t.clientY; mode = null;
        if (sv) start = sv.currentTime;
      }, {capture: true, passive: true});
      document.addEventListener('touchmove', function(e){
        if (!sv || e.touches.length !== 1) return;
        var t = e.touches[0], dx = t.clientX - sx, dy = t.clientY - sy;
        ey = dy;
        if (!mode) {
          if (cfg().swipe && Math.abs(dx) > 30 && Math.abs(dx) > Math.abs(dy) * 1.5) mode = 'h';
          else if (fs() && Math.abs(dy) > 30 && Math.abs(dy) > Math.abs(dx) * 1.5) mode = 'v';
        }
        if (mode) { e.preventDefault(); e.stopImmediatePropagation(); }
        if (mode === 'h') show(fmt(dx / innerWidth * 90));
      }, {capture: true, passive: false});
      document.addEventListener('touchend', function(e){
        var v = sv; sv = null;
        if (!v) return;
        var t = e.changedTouches[0];
        if (mode === 'h') {
          e.preventDefault(); e.stopImmediatePropagation();
          v.currentTime = Math.max(0, Math.min(v.duration - 1, start + (t.clientX - sx) / innerWidth * 90));
          mode = null;
          return;
        }
        if (mode === 'v') {
          e.preventDefault(); e.stopImmediatePropagation();
          mode = null;
          if (t.clientY - sy < -60) suggestions();
          return;
        }
        if (Math.abs(t.clientX - sx) > 20 || Math.abs(t.clientY - sy) > 20) return;
        var r = boxOf(v).getBoundingClientRect();
        var x = t.clientX - r.left, side = x > r.width * 0.6 ? 1 : (x < r.width * 0.4 ? -1 : 0);
        var now = Date.now();
        if (cfg().tap && side !== 0 && side === lastSide && now - lastT < 350) {
          e.preventDefault(); e.stopImmediatePropagation();
          count++;
          var step = cfg().step || 10;
          v.currentTime = Math.max(0, Math.min(v.duration - 1, v.currentTime + side * step));
          show(fmt(side * step * count));
          lastT = now;
          return;
        }
        count = 0; lastT = now; lastSide = side;
        // One tap in full screen: the app's own buttons (play / pause, next, previous), not YouTube's pause.
        if (inFs(e.target) && window.WHTap && !ytButton(e.target)) {
          e.preventDefault(); e.stopImmediatePropagation();
          sendMeta();
          WHTap.tap(!!v.paused);
          return;
        }
        // Not full screen, any look: a tap on the video takes it to full screen with the app's own buttons (YouTube's are
        // never drawn). A tap on an ad or a button is YouTube's.
        if (!fs() && playerAt(e.target)) {
          e.preventDefault(); e.stopImmediatePropagation();
          goFull(boxOf(v));
        }
      }, {capture: true, passive: false});
      // Full screen: a press held a little (a slow swipe) is not YouTube's «hold for 2x»: the speed it had stays.
      var pressing = false, keepRate = 1;
      function fsVideo(){ return document.querySelector('#movie_player video') || document.querySelector('video'); }
      ['touchstart', 'mousedown'].forEach(function(t){
        document.addEventListener(t, function(){
          if (!fs()) return;
          var v = fsVideo();
          pressing = true;
          if (v) keepRate = v.playbackRate;
        }, {capture: true, passive: true});
      });
      ['touchend', 'touchcancel', 'mouseup'].forEach(function(t){
        document.addEventListener(t, function(){ setTimeout(function(){ pressing = false; }, 400); }, {capture: true, passive: true});
      });
      document.addEventListener('ratechange', function(e){
        var v = e.target;
        if (!pressing || !fs() || !v || v.tagName !== 'VIDEO' || v.playbackRate === keepRate) return;
        v.playbackRate = keepRate;
        try { var p = document.getElementById('movie_player'); if (p && p.setPlaybackRate) p.setPlaybackRate(keepRate); } catch (x) {}
      }, true);
      // The first video of a page that YouTube started muted by itself (the car's start resumes the last video): the
      // sound is turned on, once. Muting by hand afterwards stays.
      var soundDone = false;
      function sound(v){
        if (soundDone || !v || v.tagName !== 'VIDEO') return;
        soundDone = true;
        if (!v.muted) return;
        try { var p = document.getElementById('movie_player'); if (p && p.unMute) p.unMute(); if (p && p.setVolume) p.setVolume(100); } catch (x) {}
        v.muted = false;
      }
      document.addEventListener('playing', function(e){ sound(e.target); }, true);
      // Already playing when this was put in the page.
      (function(){ var v = fsVideo(); if (v && !v.paused) sound(v); })();
      // The chosen picture quality (0 = YouTube decides).
      document.addEventListener('playing', function(e){
        var q = cfg().q, name = {480: 'large', 720: 'hd720', 1080: 'hd1080'}[q];
        if (!name) return;
        var p = document.getElementById('movie_player') || (e.target && e.target.closest && e.target.closest('.html5-video-player'));
        try {
          // A ceiling, not a fixed quality: on a slow line YouTube can still step down instead of stopping to load.
          if (p && p.setPlaybackQualityRange) p.setPlaybackQualityRange('tiny', name);
        } catch (x) {}
      }, true);
    })();
""".trimIndent()

/**
 * Installed in the page: YouTube's own microphone button cannot listen inside the app, so a tap
 * on it asks the app (`WHVoice.listen`), which uses Android's voice typing and searches.
 */
internal val VoiceScript = """
    (function(){
      if (window.__whVo) return; window.__whVo = 1;
      var sel = '#voice-search-button, ytm-voice-search-button, .voice-search-button, ' +
        'button[aria-label*="voice" i], button[aria-label*="صوت"], button[aria-label*="بالصوت"], button[aria-label*="microphone" i], button[aria-label*="الميكروفون"]';
      function hit(e){
        if (!window.WHVoice || !e.target || !e.target.closest) return false;
        return !!e.target.closest(sel);
      }
      ['touchend', 'click'].forEach(function(t){
        document.addEventListener(t, function(e){
          if (!hit(e)) return;
          e.preventDefault(); e.stopImmediatePropagation();
          WHVoice.listen();
        }, {capture: true, passive: false});
      });
    })();
""".trimIndent()

/** How the video's name shows on top in full screen (Settings ▸ YouTube). */
object YtTitle {
    const val WITH_BUTTONS = 0
    const val ALWAYS = 1
    const val NEVER = 2
    data class Style(val mode: Int = WITH_BUTTONS, val alpha: Float = 1f, val fullscreen: Boolean = false)
    private fun prefs(c: android.content.Context) = c.getSharedPreferences("youtube_title", android.content.Context.MODE_PRIVATE)
    fun mode(c: android.content.Context) = prefs(c).getInt("mode", WITH_BUTTONS)
    fun alpha(c: android.content.Context) = prefs(c).getFloat("alpha", 1f).coerceIn(0.2f, 1f)
    fun setMode(c: android.content.Context, m: Int) = prefs(c).edit().putInt("mode", m).apply()
    fun setAlpha(c: android.content.Context, a: Float) = prefs(c).edit().putFloat("alpha", a).apply()
    fun style(c: android.content.Context, fullscreen: Boolean) = Style(mode(c), alpha(c), fullscreen)
}

/** One tap on the video in full screen: previous, play / pause and next, in the middle, for a few seconds. */
@Composable
internal fun BoxScope.CenterControls(
    shownAt: Long,
    paused: Boolean,
    onPrevious: () -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onUsed: () -> Unit,
    title: String = "",
    channel: String = "",
    titleStyle: YtTitle.Style = YtTitle.Style(),
    progress: (suspend () -> Pair<Double, Double>?)? = null,
    onSeek: (Double) -> Unit = {},
) {
    var visible by remember { mutableStateOf(false) }
    // Gone 3 s after the last touch while playing; a paused video keeps them (to play it again).
    LaunchedEffect(shownAt, paused) {
        // Reset (a new page or video, or full screen left): the buttons go at once, never left on the page.
        if (shownAt <= 0L) { visible = false; return@LaunchedEffect }
        visible = true
        if (paused) return@LaunchedEffect
        delay(3_000)
        visible = false
    }
    // Where the video is and how long it is, read from the page while the buttons show.
    var pos by remember { mutableStateOf<Pair<Double, Double>?>(null) }
    LaunchedEffect(visible) {
        while (visible && progress != null) {
            progress()?.let { pos = it }
            delay(500)
        }
    }
    val p = pos
    if (p != null && p.second > 0) {
        AnimatedVisibility(visible, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
            SeekBar(p.first, p.second, onSeek = { f -> pos = f * p.second to p.second; onSeek(f); onUsed() })
        }
    }
    AnimatedVisibility(visible, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.Center)) {
        Row(horizontalArrangement = Arrangement.spacedBy(28.dp), verticalAlignment = Alignment.CenterVertically) {
            RoundControl(PlayerIcons.Previous, "الفيديو السابق", 60.dp) { onPrevious(); onUsed() }
            RoundControl(if (paused) Icons.Filled.PlayArrow else PlayerIcons.Pause, if (paused) "تشغيل" else "إيقاف", 78.dp) { onPlayPause(); onUsed() }
            RoundControl(PlayerIcons.Next, "الفيديو التالي", 60.dp) { onNext(); onUsed() }
        }
    }
    // The video's name and channel on top, as in YouTube's own player: with the buttons (and for a few seconds when a new
    // video starts), always in full screen, or never, as chosen in the settings.
    var newVideo by remember { mutableStateOf(false) }
    LaunchedEffect(title) {
        if (title.isBlank()) return@LaunchedEffect
        newVideo = true
        delay(5_000)
        newVideo = false
    }
    val titleShown = when (titleStyle.mode) {
        YtTitle.ALWAYS -> titleStyle.fullscreen || visible
        YtTitle.NEVER -> false
        else -> visible || (newVideo && titleStyle.fullscreen)
    }
    if (title.isNotBlank()) {
        AnimatedVisibility(titleShown, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.TopCenter).fillMaxWidth()) {
            Column(
                Modifier.fillMaxWidth().alpha(titleStyle.alpha)
                    .background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.75f), Color.Transparent)))
                    .padding(start = 84.dp, end = 24.dp, top = 14.dp, bottom = 28.dp),
            ) {
                Text(
                    title, color = Color.White, fontSize = 17.sp, maxLines = 2,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    style = androidx.compose.ui.text.TextStyle(textDirection = androidx.compose.ui.text.style.TextDirection.Content),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (channel.isNotBlank()) {
                    Text(
                        channel, color = Color.White.copy(alpha = 0.7f), fontSize = 13.sp, maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        style = androidx.compose.ui.text.TextStyle(textDirection = androidx.compose.ui.text.style.TextDirection.Content),
                        modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                    )
                }
            }
        }
    }
}

/** «1:32», «1:02:05». */
internal fun clock(seconds: Double): String {
    val s = if (seconds.isFinite() && seconds > 0) seconds.toLong() else 0L
    val h = s / 3600
    val m = (s % 3600) / 60
    val sec = s % 60
    return if (h > 0) "%d:%02d:%02d".format(java.util.Locale.ENGLISH, h, m, sec) else "%d:%02d".format(java.util.Locale.ENGLISH, m, sec)
}

/** The page's answer to [ProgressJs], `[time, duration]`, as numbers (null if there is no video). */
internal fun parseProgress(r: String?): Pair<Double, Double>? {
    val parts = r?.trim()?.removePrefix("[")?.removeSuffix("]")?.split(',') ?: return null
    if (parts.size != 2) return null
    val t = parts[0].trim().toDoubleOrNull() ?: return null
    val d = parts[1].trim().toDoubleOrNull() ?: return null
    return if (d.isFinite() && d > 0 && t.isFinite()) t.coerceIn(0.0, d) to d else null
}

/** Asks the page for the video's time and length. */
internal const val ProgressJs = "(function(){var v=document.querySelector('#movie_player video')||document.querySelector('video');" +
    "return v&&isFinite(v.duration)&&v.duration>0?[v.currentTime,v.duration]:null})()"

/** The video on screen and the second it reached, `["id", time, duration]` (duration -1 when live); null off a video or during an ad. */
internal const val PlaceJs = "(function(){var h=location.href;var m=h.match(/[?&]v=([\\w-]{6,20})/)||h.match(/\\/shorts\\/([\\w-]{6,20})/);" +
    "if(!m||document.querySelector('.ad-showing'))return null;var v=document.querySelector('#movie_player video')||document.querySelector('video');" +
    "if(!v||!(v.currentTime>0))return null;return [m[1],v.currentTime||0,isFinite(v.duration)&&v.duration>0?v.duration:-1]})()"

/** The page's answer to [PlaceJs] as (id, time, duration), or null. */
internal fun parsePlace(r: String?): Triple<String, Double, Double>? {
    val m = Regex("""^\[\s*"([A-Za-z0-9_-]{6,20})"\s*,\s*([-0-9.eE+]+)\s*,\s*([-0-9.eE+]+)\s*]$""").find(r?.trim().orEmpty()) ?: return null
    val t = m.groupValues[2].toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0 } ?: return null
    val d = m.groupValues[3].toDoubleOrNull()?.takeIf { it.isFinite() } ?: return null
    return Triple(m.groupValues[1], t, d)
}

/** Moves the page's video to [fraction] of its length. */
internal fun seekToJs(fraction: Double): String = "(function(){var v=document.querySelector('#movie_player video')||document.querySelector('video');" +
    "if(v&&isFinite(v.duration)&&v.duration>0)v.currentTime=Math.max(0,Math.min(v.duration-1,v.duration*${fraction.coerceIn(0.0, 1.0)}))})()"

/**
 * The bar at the bottom: how far the video is (gold), the time gone on the left and what is left on the right, as in
 * YouTube's own bar. A press anywhere on it moves the video there; with a remote, left / right move 10 s.
 */
@Composable
private fun SeekBar(time: Double, length: Double, onSeek: (Double) -> Unit) {
    val f = (time / length).coerceIn(0.0, 1.0).toFloat()
    var focused by remember { mutableStateOf(false) }
    androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Ltr) {
        Column(
            Modifier.fillMaxWidth()
                .background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.8f))))
                .padding(start = 24.dp, end = 24.dp, top = 28.dp, bottom = 14.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(clock(time), color = Color.White, fontSize = 15.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
                Spacer(Modifier.weight(1f))
                Text("باقي ${clock(length - time)} · المدة ${clock(length)}", color = Color.White.copy(alpha = 0.8f), fontSize = 14.sp)
            }
            Box(
                Modifier.fillMaxWidth().height(30.dp)
                    .onFocusChanged { focused = it.isFocused }
                    .focusFrame(RoundedCornerShape(8.dp))
                    .focusable()
                    .onKeyEvent { e ->
                        if (e.type != androidx.compose.ui.input.key.KeyEventType.KeyDown) return@onKeyEvent false
                        when (e.key) {
                            androidx.compose.ui.input.key.Key.DirectionLeft -> { onSeek(((time - 10) / length).coerceIn(0.0, 1.0)); true }
                            androidx.compose.ui.input.key.Key.DirectionRight -> { onSeek(((time + 10) / length).coerceIn(0.0, 1.0)); true }
                            else -> false
                        }
                    }
                    .pointerInput(length) {
                        detectTapGestures { o -> if (size.width > 0) onSeek((o.x / size.width).toDouble().coerceIn(0.0, 1.0)) }
                    },
                contentAlignment = Alignment.CenterStart,
            ) {
                Box(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(Color.White.copy(alpha = 0.25f)))
                Box(Modifier.fillMaxWidth(f).height(6.dp).clip(RoundedCornerShape(3.dp)).background(Gold))
                Box(Modifier.fillMaxWidth(f).height(20.dp), contentAlignment = Alignment.CenterEnd) {
                    Box(Modifier.size(if (focused) 20.dp else 16.dp).clip(CircleShape).background(Gold))
                }
            }
        }
    }
}

@Composable
private fun RoundControl(icon: ImageVector, description: String, size: androidx.compose.ui.unit.Dp, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Box(
        Modifier.size(size).onFocusChanged { focused = it.isFocused }.focusFrame(CircleShape).clip(CircleShape)
            .background(if (focused) Gold else Color.Black.copy(alpha = 0.55f))
            .border(1.dp, Color.White.copy(alpha = 0.25f), CircleShape)
            .clickable(onClickLabel = description, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, description, tint = if (focused) Color.Black else Color.White, modifier = Modifier.size(size * 0.5f)) }
}

/** «بحث بالكتابة»: a box with the keyboard open at once; «ابحث» (or the keyboard's search key) searches YouTube. */
@Composable
internal fun TypeSearchDialog(onSearch: (String) -> Unit, onClose: () -> Unit) {
    var text by remember { mutableStateOf("") }
    val field = remember { FocusRequester() }
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    fun go() { val t = text.trim(); if (t.isNotEmpty()) { keyboard?.hide(); onSearch(t) } }
    androidx.compose.ui.window.Dialog(onDismissRequest = onClose) {
        androidx.compose.runtime.CompositionLocalProvider(
            androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Rtl,
        ) {
            Column(
                Modifier.widthIn(max = 520.dp).fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Dark)
                    .border(1.dp, Line, RoundedCornerShape(18.dp)).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("بحث في يوتيوب", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                androidx.compose.material3.OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    singleLine = true,
                    placeholder = { Text("اكتب اسم المقطع أو القناة", color = Dim) },
                    leadingIcon = { Icon(Icons.Filled.Search, null, tint = Gold) },
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Search),
                    keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSearch = { go() }),
                    colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Color.White, unfocusedTextColor = Color.White, cursorColor = Gold,
                        focusedBorderColor = Gold, unfocusedBorderColor = Line,
                    ),
                    modifier = Modifier.fillMaxWidth().focusRequester(field),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    androidx.compose.material3.Button(
                        onClick = { go() },
                        colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Color(0xFF111111)),
                        modifier = Modifier.focusFrame(),
                    ) { Text("ابحث", fontWeight = FontWeight.Bold) }
                    androidx.compose.material3.TextButton(onClick = onClose, modifier = Modifier.focusFrame()) { Text("إلغاء", color = Dim) }
                }
            }
        }
    }
    LaunchedEffect(Unit) {
        delay(150)
        runCatching { field.requestFocus() }
        keyboard?.show()
    }
}
