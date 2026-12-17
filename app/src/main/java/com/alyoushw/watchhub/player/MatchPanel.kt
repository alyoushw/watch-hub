package com.alyoushw.watchhub.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.alyoushw.watchhub.data.LiveMatch
import com.alyoushw.watchhub.data.MatchDetails
import com.alyoushw.watchhub.data.ScoresApi
import com.alyoushw.watchhub.ui.Gold
import com.alyoushw.watchhub.ui.appContainer
import com.alyoushw.watchhub.ui.focusFrame
import kotlinx.coroutines.delay

/** The match chosen on each channel, so the panel opens on it again. */
private object MatchPanelMemo {
    val byChannel = HashMap<String, String>()
}

private val Panel = Color(0xF2121110)
private val Line = Color(0x22FFFFFF)

/**
 * Beside a live channel: today's matches to pick from, then the chosen match's score, events, statistics and line-ups,
 * read again while it is open. Light: one match, no clips or pictures beyond the two club logos.
 */
@Composable
internal fun MatchPanel(channel: String, onClose: () -> Unit, onGoal: ((Int) -> Unit)? = null) {
    val settings = appContainer().settings
    val portrait = LocalConfiguration.current.let { it.screenHeightDp > it.screenWidthDp }
    var list by remember { mutableStateOf<List<LiveMatch>?>(null) }
    var chosen by remember { mutableStateOf<LiveMatch?>(null) }
    LaunchedEffect(Unit) {
        val favLeagues = settings.matchLeagues.value
        val favTeams = settings.matchTeams.value
        val favIds = favTeams.map { it.substringAfter(':') }.toSet()
        val all = try {
            ScoresApi.fetchMonths(1, (ScoresApi.leagues + ScoresApi.cups).distinctBy { it.slug })
        } catch (c: kotlinx.coroutines.CancellationException) { throw c } catch (_: Exception) { emptyList() }
        val now = System.currentTimeMillis()
        val today = all.filter { m -> m.state == "in" || (m.state == "pre" && m.startMs - now < 3 * 3600_000L) || (m.state == "post" && now - m.startMs < 3 * 3600_000L) }
            .sortedWith(compareBy({ if (it.homeId in favIds || it.awayId in favIds || it.leagueSlug in favLeagues) 0 else 1 }, { if (it.state == "in") 0 else 1 }, { it.startMs }))
        list = today
        chosen = MatchPanelMemo.byChannel[channel]?.let { id -> today.firstOrNull { it.id == id } }
            ?: today.singleOrNull { it.state == "in" }
    }
    val closeTap = Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { onClose() } }
    // The player is laid out left to right; the panel reads right to left and sits on the right.
    androidx.compose.runtime.CompositionLocalProvider(
        androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Rtl,
    ) { Box(closeTap) {
        Column(
            (if (portrait) Modifier.align(Alignment.BottomCenter).fillMaxWidth().fillMaxHeight(0.6f)
            else Modifier.align(Alignment.CenterStart).width(380.dp).fillMaxHeight())
                .background(Panel)
                .pointerInput(Unit) { detectTapGestures { } }
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            val m = chosen
            val l = list
            when {
                l == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Gold) }
                m != null -> MatchView(m, onGoal = onGoal?.let { g -> { back: Int -> g(back); onClose() } }, onBack = { chosen = null; MatchPanelMemo.byChannel.remove(channel) })
                l.isEmpty() -> Text("ما فيه مباريات الحين", color = Color.White, modifier = Modifier.padding(8.dp))
                else -> Pick(l) { picked -> chosen = picked; MatchPanelMemo.byChannel[channel] = picked.id }
            }
        }
    } }
}

@Composable
private fun Pick(list: List<LiveMatch>, onPick: (LiveMatch) -> Unit) {
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
    Text("اختر المباراة", color = Gold, fontWeight = FontWeight.Bold, fontSize = 17.sp)
    LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        items(list, key = { it.id }) { m ->
            Row(
                Modifier.fillMaxWidth().then(if (m == list.first()) Modifier.focusRequester(first) else Modifier)
                    .focusFrame(RoundedCornerShape(12.dp)).clip(RoundedCornerShape(12.dp)).background(Color(0x14FFFFFF))
                    .clickable { onPick(m) }.padding(10.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Logo(m.homeLogo, 26)
                Text(m.home, color = Color.White, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Text(
                    if (m.state == "pre") clockOf(m.startMs) else "${m.homeScore} - ${m.awayScore}",
                    color = if (m.state == "in") Gold else Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp,
                )
                Text(m.away, color = Color.White, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Logo(m.awayLogo, 26)
            }
        }
    }
}

@Composable
private fun MatchView(m0: LiveMatch, onGoal: ((Int) -> Unit)?, onBack: () -> Unit) {
    var m by remember(m0.id) { mutableStateOf(m0) }
    var d by remember(m0.id) { mutableStateOf<MatchDetails?>(null) }
    LaunchedEffect(m0.id) {
        while (true) {
            try {
                ScoresApi.matchById(m.leagueSlug, m.id)?.let { f -> m = f.copy(home = m.home, away = m.away, homeLogo = f.homeLogo ?: m.homeLogo, awayLogo = f.awayLogo ?: m.awayLogo) }
                d = ScoresApi.details(m.leagueSlug, m.id, m.homeId, m.state == "post") ?: d
            } catch (c: kotlinx.coroutines.CancellationException) { throw c } catch (_: Exception) {}
            if (m.state == "post") break
            delay(45_000)
        }
    }
    var tab by remember { mutableIntStateOf(0) }
    val firstTab = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { firstTab.requestFocus() } }

    // Score
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
            Logo(m.homeLogo, 40); Text(m.home, color = Color.White, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(if (m.state == "pre") clockOf(m.startMs) else "${m.homeScore} - ${m.awayScore}", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
            Text(
                when (m.state) { "in" -> m.clock.ifBlank { "مباشر" }; "post" -> "انتهت"; else -> "لم تبدأ" },
                color = if (m.state == "in") Color(0xFFE5484D) else Gold, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
            )
        }
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
            Logo(m.awayLogo, 40); Text(m.away, color = Color.White, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
    // Tabs
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        listOf("الأحداث", "الإحصائيات", "التشكيلة").forEachIndexed { i, t ->
            Text(
                t, color = if (tab == i) Color.Black else Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.then(if (i == 0) Modifier.focusRequester(firstTab) else Modifier).focusFrame(RoundedCornerShape(10.dp))
                    .clip(RoundedCornerShape(10.dp)).background(if (tab == i) Gold else Color(0x1AFFFFFF))
                    .clickable { tab = i }.padding(horizontal = 12.dp, vertical = 6.dp),
            )
        }
        Box(Modifier.weight(1f))
        Text(
            "مباراة ثانية", color = Color.White.copy(alpha = 0.7f), fontSize = 12.sp,
            modifier = Modifier.focusFrame(RoundedCornerShape(10.dp)).clip(RoundedCornerShape(10.dp)).clickable(onClick = onBack).padding(6.dp),
        )
    }
    val det = d
    if (det == null) { Box(Modifier.fillMaxWidth().padding(20.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Gold) }; return }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        when (tab) {
            0 -> if (det.events.isEmpty()) item { Note("ما فيه أحداث بعد") } else items(det.events.reversed()) { e ->
                val home = e.teamId == m.homeId
                val goal = e.kind.startsWith("هدف") || e.kind.startsWith("ركلة جزاء (هدف")
                val sub = e.kind == "تبديل"
                val team = if (home) m.home else m.away
                // A goal goes back to its moment on the channel (when the channel can go back); any other row only shows.
                Row(Modifier.fillMaxWidth().focusFrame(RoundedCornerShape(8.dp)).clickable {
                    if (goal && onGoal != null) goalMinutesBack(e.minute, m.startMs, System.currentTimeMillis())?.let(onGoal)
                }.padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(e.minute, color = Gold, fontWeight = FontWeight.Bold, fontSize = 13.sp, modifier = Modifier.width(40.dp))
                    EventMark(e.kind)
                    Column(Modifier.weight(1f)) {
                        Text(e.player.ifBlank { e.kind } + (if (sub) e.other?.let { " بدل $it" } ?: "" else ""), color = Color.White, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(e.kind + (if (goal) e.other?.let { " · صناعة: $it" } ?: "" else "") + " · " + team, color = Color.White.copy(alpha = 0.55f), fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (goal && onGoal != null) Text("اضغط وترجع للهدف", color = Gold.copy(alpha = 0.8f), fontSize = 10.sp)
                    }
                    if (goal && e.player.isNotBlank()) com.alyoushw.watchhub.ui.GoalXButton(e.player, team, e.minute, m.startMs)
                }
            }
            1 -> if (det.stats.isEmpty()) item { Note("الإحصائيات تظهر بعد بداية المباراة") } else items(det.stats) { s ->
                Column(Modifier.fillMaxWidth().focusFrame(RoundedCornerShape(8.dp)).clickable { }.padding(vertical = 3.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(Modifier.fillMaxWidth()) {
                        Text(s.home, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        Text(s.label, color = Color.White.copy(alpha = 0.6f), fontSize = 12.sp, modifier = Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                        Text(s.away, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    }
                    Row(Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)).background(Line)) {
                        val a = s.homeShare.coerceIn(0.02f, 0.98f)
                        Box(Modifier.weight(a).fillMaxHeight().background(Gold))
                        Box(Modifier.weight(1f - a).fillMaxHeight())
                    }
                }
            }
            else -> if (det.lineups.isEmpty()) item { Note("التشكيلة تظهر قبل المباراة بقليل") } else det.lineups.forEach { lu ->
                item(key = "t" + lu.teamId) {
                    Text(lu.team + if (lu.formation.isNotBlank()) " · ${lu.formation}" else "", color = Gold, fontWeight = FontWeight.Bold, fontSize = 14.sp,
                        modifier = Modifier.focusFrame(RoundedCornerShape(8.dp)).clickable { }.padding(vertical = 4.dp))
                }
                items(lu.players.filter { it.starter }, key = { lu.teamId + it.number + it.name }) { p ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(p.number, color = Gold, fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(24.dp))
                        Text(p.name, color = Color.White, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        Text(p.position, color = Color.White.copy(alpha = 0.5f), fontSize = 11.sp)
                    }
                }
            }
        }
    }
}

/** Goal: the football icon; cards: a small card in their colour; anything else (substitution…): a thin swap mark. */
@Composable
private fun EventMark(kind: String) {
    when {
        kind.startsWith("هدف") || kind.startsWith("ركلة جزاء (هدف") ->
            Icon(PlayerIcons.Football, contentDescription = null, tint = Gold, modifier = Modifier.size(18.dp))
        kind == "بطاقة صفراء" -> Box(Modifier.size(width = 12.dp, height = 16.dp).clip(RoundedCornerShape(2.dp)).background(Color(0xFFF5C518)))
        kind == "بطاقة حمراء" -> Box(Modifier.size(width = 12.dp, height = 16.dp).clip(RoundedCornerShape(2.dp)).background(Color(0xFFE5484D)))
        else -> Box(Modifier.size(14.dp).border(1.5.dp, Color.White.copy(alpha = 0.6f), CircleShape))
    }
}

@Composable
private fun Logo(url: String?, size: Int) {
    Box(Modifier.size(size.dp)) {
        if (!url.isNullOrBlank()) AsyncImage(model = url, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
    }
}

@Composable
private fun Note(text: String) = Text(text, color = Color.White.copy(alpha = 0.6f), fontSize = 13.sp, modifier = Modifier.padding(8.dp))

private fun clockOf(ms: Long): String {
    val c = java.util.Calendar.getInstance().apply { timeInMillis = ms }
    val h = c.get(java.util.Calendar.HOUR_OF_DAY)
    return "%d:%02d %s".format(java.util.Locale.ENGLISH, if (h % 12 == 0) 12 else h % 12, c.get(java.util.Calendar.MINUTE), if (h < 12) "ص" else "م")
}
