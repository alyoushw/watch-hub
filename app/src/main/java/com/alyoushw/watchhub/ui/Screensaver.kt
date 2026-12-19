package com.alyoushw.watchhub.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.alyoushw.watchhub.data.WatchEntry
import kotlinx.coroutines.delay
import java.util.Calendar

/**
 * TV: when nobody presses the remote for a while, a calm waiting screen (clock, what to carry on watching, the next
 * match). Keys are taken in MainActivity, so the focus underneath stays where it was: any key closes it, OK plays.
 */
object TvIdle {
    @Volatile var last = System.currentTimeMillis()
    var showing by mutableStateOf(false)
    /** What OK does while it shows (plays the entry on it). */
    var onOk: (() -> Unit)? = null

    fun touch() { last = System.currentTimeMillis() }

    /** From MainActivity: true when the key belonged to the waiting screen. */
    fun key(event: android.view.KeyEvent): Boolean {
        touch()
        if (!showing) return false
        if (event.action == android.view.KeyEvent.ACTION_UP) {
            val ok = event.keyCode == android.view.KeyEvent.KEYCODE_DPAD_CENTER || event.keyCode == android.view.KeyEvent.KEYCODE_ENTER ||
                event.keyCode == android.view.KeyEvent.KEYCODE_NUMPAD_ENTER
            showing = false
            if (ok) runCatching { onOk?.invoke() }
        }
        return true
    }
}

private val ArDays = listOf("الأحد", "الاثنين", "الثلاثاء", "الأربعاء", "الخميس", "الجمعة", "السبت")
private val ArMonths = listOf("يناير", "فبراير", "مارس", "أبريل", "مايو", "يونيو", "يوليو", "أغسطس", "سبتمبر", "أكتوبر", "نوفمبر", "ديسمبر")

/** «9:05» and «م» / «ص». */
internal fun saverClock(c: Calendar): Pair<String, String> {
    val h = c.get(Calendar.HOUR_OF_DAY)
    val h12 = if (h % 12 == 0) 12 else h % 12
    return "%d:%02d".format(java.util.Locale.ENGLISH, h12, c.get(Calendar.MINUTE)) to if (h < 12) "ص" else "م"
}

/** «الخميس 17 ديسمبر». */
internal fun saverDate(c: Calendar): String =
    "${ArDays[c.get(Calendar.DAY_OF_WEEK) - 1]} ${c.get(Calendar.DAY_OF_MONTH)} ${ArMonths[c.get(Calendar.MONTH)]}"

/** «بعد 45 دقيقة», «بعد 3 ساعات», «الساعة 9:30 م» (tomorrow or later). */
internal fun saverKickoff(startMs: Long, now: Long): String {
    val min = ((startMs - now) / 60_000L).toInt()
    return when {
        min <= 0 -> "تبدأ الحين"
        min == 1 -> "بعد دقيقة"
        min < 60 -> "بعد $min دقيقة"
        min < 120 && min % 60 >= 10 -> "بعد ساعة و${min % 60} دقيقة"
        min < 6 * 60 -> (min / 60).let { h -> if (h == 1) "بعد ساعة" else if (h == 2) "بعد ساعتين" else "بعد $h ساعات" }
        else -> {
            val c = Calendar.getInstance().apply { timeInMillis = startMs }
            val (t, p) = saverClock(c)
            val today = Calendar.getInstance().apply { timeInMillis = now }
            val day = if (c.get(Calendar.DAY_OF_YEAR) == today.get(Calendar.DAY_OF_YEAR) && c.get(Calendar.YEAR) == today.get(Calendar.YEAR)) "اليوم" else "بكرة"
            "$day $t $p"
        }
    }
}

/** Shown over the main TV pages only ([active]); never over a player or a site that plays video. */
@Composable
fun TvScreensaver(active: Boolean) {
    if (!isTv()) return
    val container = appContainer()
    val context = LocalContext.current
    val minutes by container.settings.screensaverMinutes.collectAsStateWithLifecycle()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(active, minutes) {
        TvIdle.touch()
        if (!active || minutes <= 0) { TvIdle.showing = false; return@LaunchedEffect }
        while (true) {
            delay(15_000)
            if (!TvIdle.showing && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) &&
                System.currentTimeMillis() - TvIdle.last > minutes * 60_000L) TvIdle.showing = true
        }
    }
    AnimatedVisibility(TvIdle.showing, enter = fadeIn(tween(900)), exit = fadeOut(tween(250))) {
        val entry = remember { container.history.continueList().firstOrNull { !it.finished && !it.isLive } }
        LaunchedEffect(entry) {
            TvIdle.onOk = entry?.let { e -> { playEntry(context, container, e) } }
        }
        SaverBody(entry)
    }
}

@Composable
internal fun SaverBody(entry: WatchEntry?, loadMatches: Boolean = false) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    // The clock moves once a minute, and the whole block drifts a little so nothing stays burnt on the screen.
    var spot by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(60_000L - System.currentTimeMillis() % 60_000L)
            now = System.currentTimeMillis()
            spot = (spot + 1) % Drift.size
        }
    }
    val dx by animateDpAsState(Drift[spot].first.dp, tween(4000), label = "dx")
    val dy by animateDpAsState(Drift[spot].second.dp, tween(4000), label = "dy")
    val cal = Calendar.getInstance().apply { timeInMillis = now }
    val (time, ampm) = saverClock(cal)
    val settings = appContainer().settings
    val favLeagues by settings.matchLeagues.collectAsStateWithLifecycle()
    val favTeams by settings.matchTeams.collectAsStateWithLifecycle()
    // As the TV's own screen saver the app may have just started: the matches are read once here.
    if (loadMatches) LaunchedEffect(favLeagues, favTeams) {
        if (MatchesMemo.list.isNullOrEmpty() && (favLeagues.isNotEmpty() || favTeams.isNotEmpty())) {
            try {
                com.alyoushw.watchhub.data.ScoresApi.fetchMonths(2, com.alyoushw.watchhub.data.ScoresApi.relevant(favLeagues, favTeams))
                    .takeIf { it.isNotEmpty() }?.let { MatchesMemo.list = it.sortedBy { m -> m.startMs } }
            } catch (c: kotlinx.coroutines.CancellationException) { throw c } catch (_: Exception) {}
        }
    }
    val match = remember(now, favLeagues, favTeams, MatchesMemo.list) { nextMatch(now, favLeagues, favTeams.map { it.substringAfter(':') }.toSet()) }

    // «فحم مذهّب»: the app icon's own charcoal with its warm gold glow, the logo over the clock.
    val glow = androidx.compose.ui.graphics.Brush.radialGradient(
        0f to Color(0xFF3A2710), 0.45f to Color(0xFF1A140C), 1f to Color(0xFF0B0A08),
        center = androidx.compose.ui.geometry.Offset.Unspecified, radius = 1400f,
    )
    val goldText = androidx.compose.ui.graphics.Brush.linearGradient(listOf(Color(0xFFFFD58A), Color(0xFFE8A33D)))
    Box(Modifier.fillMaxSize().background(Color(0xFF0B0A08)).background(glow)) {
        Column(
            Modifier.align(Alignment.Center).offset(dx, dy).padding(horizontal = 48.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(22.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                androidx.compose.foundation.Image(
                    androidx.compose.ui.res.painterResource(com.alyoushw.watchhub.R.drawable.ic_launcher_foreground),
                    contentDescription = null, modifier = Modifier.size(64.dp),
                )
                Text(
                    "WATCH HUB", fontSize = 22.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 4.sp,
                    style = androidx.compose.ui.text.TextStyle(brush = goldText),
                )
            }
            androidx.compose.runtime.CompositionLocalProvider(
                androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Ltr,
            ) {
                Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(time, color = Color.White, fontSize = 120.sp, fontWeight = FontWeight.ExtraLight, lineHeight = 124.sp)
                    Text(ampm, color = Color.White.copy(alpha = 0.6f), fontSize = 28.sp, modifier = Modifier.padding(bottom = 20.dp))
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Box(Modifier.width(60.dp).height(1.dp).background(androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(Color.Transparent, Gold))))
                Text(saverDate(cal), color = Gold, fontSize = 22.sp, fontWeight = FontWeight.Medium)
                Box(Modifier.width(60.dp).height(1.dp).background(androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(Gold, Color.Transparent))))
            }
            Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.CenterVertically) {
                entry?.let { ContinueCard(it) }
                match?.let { MatchCard(it, now) }
            }
            Text("أي زر يرجّعك" + if (entry != null) " · OK يكمّل المشاهدة" else "", color = Color.White.copy(alpha = 0.45f), fontSize = 14.sp)
        }
    }
}

/** The cards' frosted glass on the charcoal. */
private fun Modifier.glass(): Modifier = this.clip(RoundedCornerShape(20.dp)).background(Color.White.copy(alpha = 0.06f))
    .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(20.dp))

private val Drift = listOf(0 to 0, 24 to -16, -20 to 18, 16 to 22, -26 to -12)

private fun smallImage(url: String?): String? = url?.replace("/original/", "/w500/")

@Composable
private fun ContinueCard(e: WatchEntry) {
    Row(
        Modifier.width(440.dp).glass().padding(14.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(Modifier.size(width = 84.dp, height = 120.dp).clip(RoundedCornerShape(10.dp)).background(Color.White.copy(alpha = 0.08f))) {
            if (!e.image.isNullOrBlank()) AsyncImage(model = smallImage(e.image), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(androidx.compose.material.icons.Icons.Filled.PlayArrow, contentDescription = null, tint = Gold, modifier = Modifier.size(16.dp))
                Text("كمّل المشاهدة", color = Gold, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
            Text(e.title, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            e.subtitle?.takeIf { it.isNotBlank() }?.let { Text(it, color = Color.White.copy(alpha = 0.65f), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            if (e.durationMs > 0) {
                Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).background(Color.White.copy(alpha = 0.15f))) {
                    Box(Modifier.fillMaxWidth(e.progress.coerceAtLeast(0.02f)).fillMaxHeight().background(Gold))
                }
                Text("باقي ${((e.durationMs - e.positionMs).coerceAtLeast(0) / 60_000L)} دقيقة", color = Color.White.copy(alpha = 0.5f), fontSize = 12.sp)
            }
        }
    }
}

/** My teams' / leagues' match that is on now, else the next one within a day (from what the home page already read). */
private fun nextMatch(now: Long, leagues: Collection<String>, teams: Set<String>): com.alyoushw.watchhub.data.LiveMatch? {
    val list = MatchesMemo.list.orEmpty().filter { it.leagueSlug in leagues || it.homeId in teams || it.awayId in teams }
    return list.firstOrNull { it.state == "in" }
        ?: list.filter { it.state == "pre" && it.startMs > now - 10 * 60_000L && it.startMs - now < 24 * 3_600_000L }.minByOrNull { it.startMs }
}

@Composable
private fun MatchCard(m: com.alyoushw.watchhub.data.LiveMatch, now: Long) {
    Column(
        Modifier.width(320.dp).glass().padding(14.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(m.league, color = Color.White.copy(alpha = 0.6f), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Team(m.home, m.homeLogo)
            Text(
                if (m.state == "in") "${m.homeScore} - ${m.awayScore}" else "VS",
                color = if (m.state == "in") Color.White else Gold, fontSize = if (m.state == "in") 24.sp else 16.sp, fontWeight = FontWeight.Bold,
            )
            Team(m.away, m.awayLogo)
        }
        Text(
            if (m.state == "in") "مباشر " + m.clock else saverKickoff(m.startMs, now),
            color = if (m.state == "in") Color(0xFFE5484D) else Gold, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
private fun Team(name: String, logo: String?) {
    Column(Modifier.width(90.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(Modifier.size(40.dp)) {
            if (!logo.isNullOrBlank()) AsyncImage(model = logo, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
        }
        Text(name, color = Color.White, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
