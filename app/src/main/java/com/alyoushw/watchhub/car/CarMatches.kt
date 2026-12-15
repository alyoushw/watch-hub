package com.alyoushw.watchhub.car

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.alyoushw.watchhub.data.LiveMatch
import com.alyoushw.watchhub.data.MatchDetails
import com.alyoushw.watchhub.data.MatchTv
import com.alyoushw.watchhub.data.ScoresApi
import com.alyoushw.watchhub.data.StandingRow
import com.alyoushw.watchhub.data.TChannel
import com.alyoushw.watchhub.data.TifoApi
import com.alyoushw.watchhub.data.TifoMatch
import com.alyoushw.watchhub.data.WatchEntry
import com.alyoushw.watchhub.data.XtreamAccount
import com.alyoushw.watchhub.data.XtreamItem
import com.alyoushw.watchhub.player.ChannelIndex
import com.alyoushw.watchhub.player.PlayerIcons
import com.alyoushw.watchhub.player.channelQualityOrder
import com.alyoushw.watchhub.player.matchKey
import com.alyoushw.watchhub.ui.LiveClock
import com.alyoushw.watchhub.ui.MatchesMemo
import com.alyoushw.watchhub.ui.TeamLogo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

// ---------------------------------------------------------------------------------------------
// Today's matches in the car, as on the phone: the home section, a match's page (details, teams, statistics,
// events, line-ups) and its channels from my subscriptions.
// ---------------------------------------------------------------------------------------------

class CarMatchPage(val match: LiveMatch) : CarPage { val tab = mutableIntStateOf(0) }
class CarMatchSourcesPage(val match: LiveMatch) : CarPage
object CarMatchesPage : CarPage

private val MBg = Color(0xFF0E0D0B)
private val MCard = Color(0xFF1A1815)
private val MLine = Color(0xFF2C2924)
private val MText = Color(0xFFF1EEE9)
private val MDim = Color(0xFFB5AFA6)
private val LiveRed = Color(0xFFFF5252)
private val OnGoldText = Color(0xFF1C1206)

private fun mIcon(name: String, path: String) = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f)
    .addPath(addPathNodes(path), fill = SolidColor(Color.White)).build()
private val TvIcon = mIcon("Tv", "M21 6h-7.59l3.29-3.29L16 2l-4 4-4-4-.71.71L10.59 6H3c-1.1 0-2 .89-2 2v12c0 1.1.9 2 2 2h18c1.1 0 2-.9 2-2V8c0-1.11-.9-2-2-2zm0 14H3V8h18v12zM9 10v8l7-4z")
private val MicIcon = mIcon("Mic", "M12 14c1.66 0 2.99-1.34 2.99-3L15 5c0-1.66-1.34-3-3-3S9 3.34 9 5v6c0 1.66 1.34 3 3 3zm5.3-3c0 3-2.54 5.1-5.3 5.1S6.7 14 6.7 11H5c0 3.41 2.72 6.23 6 6.72V21h2v-3.28c3.28-.48 6-3.3 6-6.72h-1.7z")
private val SwapIcon = mIcon("Swap", "M6.99 11L3 15l3.99 4v-3H14v-2H6.99v-3zM21 9l-3.99-4v3H10v2h7.01v3L21 9z")

/** A network or parsing call: null on an error, never a crash (a cancelled page stops it as usual). */
private suspend fun <T> safe(block: suspend () -> T): T? = try { block() } catch (c: CancellationException) { throw c } catch (_: Exception) { null }

private fun dayOf(ms: Long): LocalDate = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDate()

/**
 * The home section's matches, as on the phone: my leagues' and my clubs' matches playing now or today (not those over
 * for 3 hours), my clubs first, then live, then by time; at most 12.
 */
internal fun todayMatches(all: List<LiveMatch>, favLeagues: Set<String>, favIds: Set<String>, now: Long, today: LocalDate): List<LiveMatch> =
    all.filter { m ->
        val mine = m.leagueSlug in favLeagues || m.homeId in favIds || m.awayId in favIds
        mine && (m.state == "in" || (dayOf(m.startMs) == today && m.startMs > now - 3 * 3600_000L))
    }.sortedWith(compareBy({ if (it.homeId in favIds || it.awayId in favIds) 0 else 1 }, { if (it.state == "in") 0 else 1 }, { it.startMs })).take(12)

/** Keeps the matches list fresh while the home page is open: every 30 s around a live match, else every 5 minutes. */
@Composable
private fun KeepMatches(s: CarUiState) {
    val favLeagues by s.container.settings.matchLeagues.collectAsState()
    val favTeams by s.container.settings.matchTeams.collectAsState()
    LaunchedEffect(favLeagues, favTeams) {
        if (favLeagues.isEmpty() && favTeams.isEmpty()) return@LaunchedEffect
        while (true) {
            safe { ScoresApi.fetchMonths(2, ScoresApi.relevant(favLeagues, favTeams)) }?.takeIf { it.isNotEmpty() }?.let { list ->
                val byId = MatchesMemo.list.orEmpty().associateBy { it.id }.toMutableMap()
                list.forEach { byId[it.id] = it }
                MatchesMemo.list = byId.values.sortedBy { it.startMs }
            }
            val t = System.currentTimeMillis()
            val hot = MatchesMemo.list.orEmpty().any { it.state == "in" || (it.state == "pre" && it.startMs - t < 15 * 60_000L && t - it.startMs < 3 * 3600_000L) }
            delay(if (hot) 30_000L else 5 * 60_000L)
        }
    }
}

/** «مباريات اليوم» on the home page: a card per match (it opens the match), «القنوات» on each, «الكل» for every match today. */
@Composable
internal fun HomeMatches(s: CarUiState, gold: Color) {
    KeepMatches(s)
    val favLeagues by s.container.settings.matchLeagues.collectAsState()
    val favTeams by s.container.settings.matchTeams.collectAsState()
    val favIds = remember(favTeams) { favTeams.map { it.substringAfter(':') }.toSet() }
    val all = MatchesMemo.list.orEmpty()
    val shown = remember(all, favLeagues, favIds) { todayMatches(all, favLeagues, favIds, System.currentTimeMillis(), LocalDate.now()) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("مباريات اليوم", color = MText, fontSize = 19.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.weight(1f))
            Text("الكل", color = gold, fontSize = 16.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.clip(RoundedCornerShape(50)).carHit { s.open(CarMatchesPage) }.clickable { s.open(CarMatchesPage) }
                    .padding(horizontal = 14.dp, vertical = 6.dp))
        }
        when {
            favLeagues.isEmpty() && favTeams.isEmpty() -> Row(
                Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(MCard).padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(PlayerIcons.Football, null, tint = gold, modifier = Modifier.size(26.dp))
                Spacer(Modifier.width(10.dp))
                Text("اختر دورياتك وفرقك من صفحة المباريات في الجوال لتظهر مبارياتها هنا، أو اضغط «الكل».", color = MDim, fontSize = 15.sp)
            }
            shown.isEmpty() -> Text(if (MatchesMemo.list == null) "نجلب مباريات اليوم…" else "ما فيه مباريات لدورياتك وفرقك اليوم. اضغط «الكل» لكل مباريات اليوم.",
                color = MDim, fontSize = 15.sp, modifier = Modifier.padding(horizontal = 16.dp))
            else -> LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                items(shown, key = { it.id }) { m -> MatchCard(m, gold, onOpen = { s.open(CarMatchPage(m)) }, onChannels = { s.open(CarMatchSourcesPage(m)) }) }
            }
        }
    }
}

@Composable
private fun MatchCard(m: LiveMatch, gold: Color, onOpen: () -> Unit, onChannels: () -> Unit) {
    Column(
        Modifier.width(260.dp).clip(RoundedCornerShape(16.dp)).background(MCard).border(1.dp, MLine, RoundedCornerShape(16.dp))
            .clickable(onClick = onOpen).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TeamCell(m.homeLogo, m.home, Modifier.weight(1f), 38)
            Score(m, Modifier.padding(horizontal = 4.dp), 20)
            TeamCell(m.awayLogo, m.away, Modifier.weight(1f), 38)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(m.league, color = MDim, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Row(Modifier.clip(CircleShape).carHit(onChannels).clickable(onClick = onChannels).padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Icon(TvIcon, null, tint = gold, modifier = Modifier.size(17.dp))
                Text("القنوات", color = gold, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun TeamCell(logo: String?, name: String, modifier: Modifier, size: Int) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        TeamLogo(logo, name, size.dp)
        Text(name, color = MText, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
    }
}

/** The score (or the kick-off time) with the live clock or «انتهت» under it. */
@Composable
private fun Score(m: LiveMatch, modifier: Modifier, size: Int) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        if (m.state == "pre") Text(com.alyoushw.watchhub.ui.clock(m.startMs), color = MText, fontSize = (size - 4).sp, fontWeight = FontWeight.Bold)
        else Text("${m.homeScore} - ${m.awayScore}", color = MText, fontSize = size.sp, fontWeight = FontWeight.ExtraBold)
        when (m.state) {
            "in" -> LiveClock(m, LiveRed, 13.sp)
            "post" -> Text("انتهت", color = MDim, fontSize = 13.sp)
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Every match today
// ---------------------------------------------------------------------------------------------

@Composable
internal fun MatchesPage(s: CarUiState, gold: Color) {
    val favLeagues by s.container.settings.matchLeagues.collectAsState()
    val favTeams by s.container.settings.matchTeams.collectAsState()
    var list by remember { mutableStateOf<List<LiveMatch>?>(null) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(favLeagues, favTeams) {
        val leagues = (ScoresApi.leagues + ScoresApi.relevant(favLeagues, favTeams)).distinctBy { it.slug }
        while (true) {
            val got = safe { ScoresApi.fetchMonths(2, leagues) }
            if (got != null) { list = got; failed = false } else if (list == null) failed = true
            val t = System.currentTimeMillis()
            delay(if (list.orEmpty().any { it.state == "in" || (it.state == "pre" && it.startMs - t < 15 * 60_000L) }) 30_000L else 5 * 60_000L)
        }
    }
    val today = LocalDate.now()
    val groups = remember(list) {
        list.orEmpty().filter { it.state == "in" || dayOf(it.startMs) == today }
            .sortedWith(compareBy({ if (it.state == "in") 0 else 1 }, { it.startMs }))
            .groupBy { it.league }.toList()
    }
    val state = rememberLazyListState()
    val scope = rememberCoroutineScope()
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            RoundButton(Icons.Filled.ArrowBack, gold, size = 44, mirror = true) { s.back() }
            Spacer(Modifier.width(12.dp))
            Text("مباريات اليوم", color = MText, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
        }
        when {
            failed -> Centered("تعذّر جلب المباريات، تأكد من النت")
            list == null -> Loading(gold)
            groups.isEmpty() -> Centered("ما فيه مباريات اليوم")
            else -> Box(Modifier.weight(1f)) {
                LazyColumn(Modifier.carDrag(s) { scope.launch { state.animateScrollBy(it) } }, state = state,
                    contentPadding = PaddingValues(start = 38.dp, end = 16.dp, bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    groups.forEach { (league, ms) ->
                        item(key = "h:$league") { Text(league, color = gold, fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 8.dp)) }
                        items(ms, key = { it.id }) { m -> MatchRow(m, gold, onOpen = { s.open(CarMatchPage(m)) }, onChannels = { s.open(CarMatchSourcesPage(m)) }) }
                    }
                }
                ListTrack(state, gold)
            }
        }
    }
}

@Composable
private fun MatchRow(m: LiveMatch, gold: Color, onOpen: () -> Unit, onChannels: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(MCard).clickable(onClick = onOpen).padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
            Text(m.home, color = MText, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.End, modifier = Modifier.weight(1f, fill = false))
            TeamLogo(m.homeLogo, m.home, 32.dp)
        }
        Score(m, Modifier.widthIn(min = 96.dp).padding(horizontal = 10.dp), 19)
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TeamLogo(m.awayLogo, m.away, 32.dp)
            Text(m.away, color = MText, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
        }
        Spacer(Modifier.width(10.dp))
        Box(Modifier.clip(CircleShape).carHit(onChannels).clickable(onClick = onChannels).padding(8.dp)) {
            Icon(TvIcon, "القنوات", tint = gold, modifier = Modifier.size(24.dp))
        }
    }
}

// ---------------------------------------------------------------------------------------------
// One match
// ---------------------------------------------------------------------------------------------

internal val MatchTabs = listOf("التفاصيل", "الفريقان", "الإحصائيات", "الأحداث", "التشكيلة")

@Composable
internal fun MatchPage(s: CarUiState, page: CarMatchPage, gold: Color) {
    val m0 = page.match
    // The match is read again (every 30 s while on or about to start), so the score and the minute move by themselves.
    var m by remember(m0.id) { mutableStateOf(m0) }
    var reload by remember { mutableIntStateOf(0) }
    LaunchedEffect(m0.id, reload) {
        var first = true
        while (true) {
            val t = System.currentTimeMillis()
            val soon = m.state == "in" || (m.state == "pre" && m.startMs - t < 10 * 60_000L)
            if (!first && !soon && m.state == "post") break
            if (!first) delay(if (soon) 30_000L else 60_000L)
            first = false
            safe { ScoresApi.matchById(m.leagueSlug, m.id) }?.let { f ->
                // The clock never runs back (the list's answer can be ahead of the match summary's).
                val fresh = if (f.state == "in" && m.state == "in" && f.clockSec < m.clockSec) f.copy(clockSec = m.clockSec, clock = m.clock) else f
                m = fresh.copy(home = m.home, away = m.away, homeLogo = fresh.homeLogo ?: m.homeLogo, awayLogo = fresh.awayLogo ?: m.awayLogo)
            }
        }
    }
    var d by remember { mutableStateOf<MatchDetails?>(null) }
    var loaded by remember { mutableStateOf(false) }
    LaunchedEffect(m0.id, reload) {
        if (reload > 0) ScoresApi.forgetDetails(m.leagueSlug, m.id)
        while (true) {
            d = safe { ScoresApi.details(m.leagueSlug, m.id, m.homeId, m.state == "post") } ?: d
            loaded = true
            if (m.state == "post") break
            delay(45_000)
        }
    }
    var tifo by remember { mutableStateOf<TifoMatch?>(null) }
    var tifoChecked by remember { mutableStateOf(false) }
    LaunchedEffect(m0.id, reload) {
        val tid = safe { TifoApi.find(m) }
        if (tid == null) { tifoChecked = true; return@LaunchedEffect }
        while (true) {
            tifo = safe { TifoApi.match(tid, m.state == "in") } ?: tifo
            tifoChecked = true
            if (m.state == "post") break
            delay(if (m.state == "in") 30_000 else 120_000)
        }
    }
    var chans by remember { mutableStateOf<List<TChannel>>(MatchTv.known(m0)) }
    var chansChecked by remember { mutableStateOf(false) }
    LaunchedEffect(m0.id, reload) {
        while (true) {
            chans = safe { MatchTv.channels(m) } ?: chans
            chansChecked = true
            if (m.state == "post") break
            delay(15 * 60_000L)
        }
    }
    var homeRow by remember { mutableStateOf<StandingRow?>(null) }
    var awayRow by remember { mutableStateOf<StandingRow?>(null) }
    var homeLast by remember { mutableStateOf<LiveMatch?>(null) }
    var awayLast by remember { mutableStateOf<LiveMatch?>(null) }
    var homeColor by remember { mutableStateOf(Color(0xFF3A3028)) }
    var awayColor by remember { mutableStateOf(Color(0xFF28303A)) }
    LaunchedEffect(m0.id) {
        for ((id, isHome) in listOf(m.homeId to true, m.awayId to false)) {
            val slug = safe { ScoresApi.homeSlug(id, m.leagueSlug) } ?: m.leagueSlug
            val row = safe { ScoresApi.standings(slug) }.orEmpty().firstOrNull { it.teamId == id }
            val last = safe { ScoresApi.teamMatches(slug, id) }.orEmpty().filter { it.state == "post" && it.id != m.id }.maxByOrNull { it.startMs }
            val hex = safe { ScoresApi.teams(slug) }.orEmpty().firstOrNull { it.id == id }?.colorHex
            val color = hex?.let { h -> runCatching { Color(android.graphics.Color.parseColor(if (h.startsWith("#")) h else "#$h")) }.getOrNull() }
            if (isHome) { homeRow = row; homeLast = last; color?.let { homeColor = it } } else { awayRow = row; awayLast = last; color?.let { awayColor = it } }
        }
    }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    if (m.state == "pre") LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); delay(1000) } }

    val state = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val tab = page.tab.intValue
    Box(Modifier.fillMaxSize().background(MBg)) {
        LazyColumn(Modifier.carDrag(s) { scope.launch { state.animateScrollBy(it) } }, state = state,
            contentPadding = PaddingValues(start = 38.dp, end = 14.dp, top = 10.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                // The cover: both clubs' colours, their crests big and faint, the competition, the score and the time.
                Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))
                    .background(Brush.horizontalGradient(listOf(homeColor.copy(alpha = 0.9f), Color(0xFF0D0C0B), awayColor.copy(alpha = 0.9f))))) {
                    Box(Modifier.align(Alignment.CenterStart).alpha(0.14f)) { TeamLogo(m.homeLogo, m.home, 150.dp) }
                    Box(Modifier.align(Alignment.CenterEnd).alpha(0.14f)) { TeamLogo(m.awayLogo, m.away, 150.dp) }
                    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            RoundButton(Icons.Filled.ArrowBack, gold, size = 42, mirror = true) { s.back() }
                            Spacer(Modifier.width(10.dp))
                            ScoresApi.leagueLogos[m.leagueSlug]?.let { TeamLogo(it, "", 22.dp); Spacer(Modifier.width(8.dp)) }
                            Text(m.league, color = gold, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        }
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceEvenly) {
                            Column(Modifier.width(150.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                TeamLogo(m.homeLogo, m.home, 58.dp)
                                Text(m.home, color = MText, fontSize = 17.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, maxLines = 2)
                            }
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                when (m.state) {
                                    "in" -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                        Box(Modifier.size(8.dp).clip(CircleShape).background(LiveRed))
                                        LiveClock(m, LiveRed, 15.sp)
                                    }
                                    "pre" -> {
                                        Text(com.alyoushw.watchhub.ui.matchWhen(m.startMs), color = MDim, fontSize = 13.sp)
                                        Text(countdown(m.startMs - now), color = LiveRed, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                    }
                                    else -> Text("انتهت", color = MDim, fontSize = 14.sp)
                                }
                                Text(if (m.state == "pre") "VS" else "${m.homeScore} - ${m.awayScore}", color = MText, fontSize = 36.sp, fontWeight = FontWeight.Bold)
                            }
                            Column(Modifier.width(150.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                TeamLogo(m.awayLogo, m.away, 58.dp)
                                Text(m.away, color = MText, fontSize = 17.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, maxLines = 2)
                            }
                        }
                        val venue = tifo?.venue ?: tifo?.id?.let { TifoApi.venues[it] } ?: d?.venue
                        if (!venue.isNullOrBlank()) Text(venue, color = MDim, fontSize = 13.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                    }
                }
            }
            item {
                // Watch, then the page's parts (a row the car scrolls sideways).
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    item {
                        Row(Modifier.clip(RoundedCornerShape(50)).background(gold).carHit { s.open(CarMatchSourcesPage(m)) }.clickable { s.open(CarMatchSourcesPage(m)) }
                            .padding(horizontal = 18.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.PlayArrow, null, tint = OnGoldText, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("شاهد · اختر المصدر", color = OnGoldText, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    item {
                        Row(Modifier.clip(RoundedCornerShape(50)).background(MCard).carHit { reload++ }.clickable { reload++ }.padding(horizontal = 14.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.Refresh, null, tint = MText, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(5.dp))
                            Text("تحديث", color = MText, fontSize = 15.sp)
                        }
                    }
                    items(MatchTabs.size) { i ->
                        val on = tab == i
                        Text(MatchTabs[i], color = if (on) OnGoldText else MText, fontSize = 15.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium,
                            modifier = Modifier.clip(RoundedCornerShape(50)).background(if (on) gold else MCard).carHit { page.tab.intValue = i }
                                .clickable { page.tab.intValue = i }.padding(horizontal = 16.dp, vertical = 9.dp))
                    }
                }
            }
            when (tab) {
                0 -> {
                    item { InfoCard(m, d, tifo) }
                    item { ChannelsCard(chans, chansChecked, gold) }
                }
                1 -> item { TeamsCard(m, d, homeRow, awayRow, homeLast, awayLast, tifo, gold) }
                2 -> item {
                    val t = tifo
                    val rows = if (t != null && t.stats.isNotEmpty()) t.stats.map { Triple(it.label, it.home to it.away, it.homeShare) }
                        else d?.stats.orEmpty().map { Triple(it.label, it.home to it.away, it.homeShare) }
                    if (rows.isNotEmpty()) StatsCard(rows, gold)
                    else Note(if (loaded || tifoChecked) "الإحصائيات تظهر بعد بداية المباراة." else "نجلب التفاصيل…")
                }
                3 -> item { EventsCard(m, d, tifo, loaded || tifoChecked, gold) }
                else -> item { LineupsCard(m, d, tifo) }
            }
            item {
                // Tifo's terms: its name next to its numbers.
                Text("بيانات إضافية من " + TifoApi.SITE, color = gold, fontSize = 12.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
            }
        }
        ListTrack(state, gold)
    }
}

/** «بعد يوم و 3 ساعة» or «02:14:05» until kick-off. */
internal fun countdown(ms: Long): String {
    val left = ms.coerceAtLeast(0) / 1000
    return if (left >= 86400) "بعد ${left / 86400} يوم و ${(left % 86400) / 3600} ساعة" else "%02d:%02d:%02d".format(left / 3600, (left % 3600) / 60, left % 60)
}

@Composable
private fun Card(content: @Composable () -> Unit) = Column(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(MCard).padding(14.dp),
    verticalArrangement = Arrangement.spacedBy(10.dp),
) { content() }

@Composable
private fun Note(text: String) = Text(text, color = MDim, fontSize = 15.sp, modifier = Modifier.padding(8.dp))

@Composable
private fun KeyValue(k: String, v: String, color: Color = MText) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text(k, color = MDim, fontSize = 14.sp)
        Text(v, color = color, fontSize = 16.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.End, modifier = Modifier.weight(1f).padding(start = 12.dp))
    }
}

@Composable
private fun InfoCard(m: LiveMatch, d: MatchDetails?, t: TifoMatch?) {
    val date = java.time.format.DateTimeFormatter.ofPattern("EEEE d MMMM yyyy", java.util.Locale("ar")).format(Instant.ofEpochMilli(m.startMs).atZone(ZoneId.systemDefault()))
    Card {
        listOfNotNull(
            "البطولة" to m.league, t?.roundAr?.let { "الجولة" to it }, "الفريق المضيف" to m.home, "الفريق الضيف" to m.away, "التاريخ" to date,
            "الساعة" to com.alyoushw.watchhub.ui.clock(m.startMs), "الملعب" to (t?.venue ?: t?.id?.let { TifoApi.venues[it] } ?: d?.venue ?: "—"),
            t?.referee?.let { "الحكم" to it }, (t?.attendance ?: d?.attendance?.toIntOrNull())?.let { "الحضور" to it.toString() },
        ).forEach { (k, v) -> KeyValue(k, v) }
    }
}

@Composable
private fun ChannelsCard(chans: List<TChannel>, checked: Boolean, gold: Color) {
    Card {
        Text("القنوات الناقلة والمعلّقون", color = MText, fontSize = 17.sp, fontWeight = FontWeight.Bold)
        if (chans.isNotEmpty()) chans.distinct().forEach { c ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(c.channel, color = gold, fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                if (c.commentator.isNotBlank()) {
                    Icon(MicIcon, null, tint = MDim, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(c.commentator + (if (c.note.isNotBlank()) " (${c.note})" else ""), color = MText, fontSize = 15.sp)
                }
            }
        } else Text(if (checked) "لم تُعلن القناة الناقلة والمعلّق بعد (تظهر هنا فور إعلانها)." else "نجلب…", color = MDim, fontSize = 14.sp)
    }
}

/** Win / draw / loss chances (a rough estimate from the tables and the last five matches), as on the phone. */
internal fun predict(h: StandingRow?, a: StandingRow?, hForm: List<String>, aForm: List<String>): Triple<Int, Int, Int>? {
    if (h == null || a == null || h.played == 0 || a.played == 0) return null
    fun strength(r: StandingRow, form: List<String>): Double {
        val ppg = r.points.toDouble() / r.played
        val gd = r.diff.toDouble() / r.played
        val f = if (form.isEmpty()) ppg else form.sumOf { g -> when (g.substringBefore(' ')) { "W" -> 3; "D" -> 1; else -> 0 }.toInt() }.toDouble() / form.size
        return 0.5 * ppg + 0.3 * f + 0.4 * gd
    }
    val diff = strength(h, hForm) + 0.25 - strength(a, aForm)
    val draw = (0.30 - 0.10 * kotlin.math.min(1.0, kotlin.math.abs(diff))).coerceIn(0.15, 0.32)
    val home = (1 - draw) / (1 + kotlin.math.exp(-1.6 * diff))
    val ph = Math.round(home * 100).toInt(); val pd = Math.round(draw * 100).toInt()
    return Triple(ph, pd, 100 - ph - pd)
}

@Composable
private fun TeamsCard(m: LiveMatch, d: MatchDetails?, hr: StandingRow?, ar: StandingRow?, hLast: LiveMatch?, aLast: LiveMatch?, t: TifoMatch?, gold: Color) {
    val away = Color(0xFF4A8CD0)
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        val hForm = d?.form?.get(m.homeId).orEmpty(); val aForm = d?.form?.get(m.awayId).orEmpty()
        (t?.probs ?: predict(hr, ar, hForm, aForm))?.let { (ph, pd, pa) ->
            Card {
                Text(if (t?.probs != null) "احتمالات المباراة (نموذج تيفو)" else "احتمالات المباراة (تقدير)", color = MText, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                t?.expectedGoals?.let { Text("الأهداف المتوقعة: ${m.home} %.1f · ${m.away} %.1f".format(it.first, it.second), color = MDim, fontSize = 13.sp) }
                Row(Modifier.fillMaxWidth().height(12.dp).clip(RoundedCornerShape(6.dp))) {
                    Box(Modifier.weight(ph.coerceAtLeast(1).toFloat()).fillMaxHeight().background(gold))
                    Box(Modifier.weight(pd.coerceAtLeast(1).toFloat()).fillMaxHeight().background(MDim.copy(alpha = 0.5f)))
                    Box(Modifier.weight(pa.coerceAtLeast(1).toFloat()).fillMaxHeight().background(away))
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("${m.home} $ph%", color = gold, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                    Text("تعادل $pd%", color = MDim, fontSize = 15.sp)
                    Text("${m.away} $pa%", color = away, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                }
            }
        }
        if (hr != null || ar != null) Card {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(m.home, color = gold, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                Text("إحصائيات الفريقين", color = MDim, fontSize = 14.sp)
                Text(m.away, color = gold, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            }
            fun pct(r: StandingRow?) = r?.let { if (it.played > 0) "${it.won * 100 / it.played}%" else "—" } ?: "—"
            fun v(r: StandingRow?, f: (StandingRow) -> Int) = r?.let { f(it).toString() } ?: "—"
            listOf(
                Triple("الترتيب", v(hr) { it.pos }, v(ar) { it.pos }), Triple("لعب", v(hr) { it.played }, v(ar) { it.played }),
                Triple("فاز", v(hr) { it.won }, v(ar) { it.won }), Triple("نسبة الفوز", pct(hr), pct(ar)),
                Triple("تعادل", v(hr) { it.drawn }, v(ar) { it.drawn }), Triple("خسر", v(hr) { it.lost }, v(ar) { it.lost }),
                Triple("الأهداف له", v(hr) { it.goalsFor }, v(ar) { it.goalsFor }), Triple("الأهداف عليه", v(hr) { it.goalsAgainst }, v(ar) { it.goalsAgainst }),
                Triple("الفارق", v(hr) { it.diff }, v(ar) { it.diff }), Triple("النقاط", v(hr) { it.points }, v(ar) { it.points }),
            ).forEach { (k, hv, av) ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(hv, color = MText, fontWeight = FontWeight.Bold, fontSize = 16.sp, modifier = Modifier.width(70.dp))
                    Text(k, color = MDim, fontSize = 14.sp)
                    Text(av, color = MText, fontWeight = FontWeight.Bold, fontSize = 16.sp, textAlign = TextAlign.End, modifier = Modifier.width(70.dp))
                }
            }
            Text("آخر مباراة", color = MDim, fontSize = 14.sp, modifier = Modifier.padding(top = 6.dp))
            Text("${m.home}: ${lastText(hLast, m.homeId)}", color = MText, fontSize = 15.sp)
            Text("${m.away}: ${lastText(aLast, m.awayId)}", color = MText, fontSize = 15.sp)
        }
        listOf(m.homeId to m.home, m.awayId to m.away).forEach { (id, name) ->
            val games = d?.form?.get(id).orEmpty()
            if (games.isNotEmpty()) Card {
                Text("آخر مباريات $name", color = MText, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    games.forEach { g ->
                        val (txt, c) = formPill(g.substringBefore(' '))
                        Box(Modifier.size(32.dp).clip(RoundedCornerShape(8.dp)).background(c), contentAlignment = Alignment.Center) { Text(txt, color = Color.White, fontWeight = FontWeight.Bold) }
                    }
                }
                games.forEach { g -> Text(g.substringAfter(' '), color = MDim, fontSize = 14.sp) }
            }
        }
        val h2h = d?.h2h?.takeIf { it.isNotEmpty() } ?: t?.h2h.orEmpty().take(8)
        val h2hSum = if (d?.h2h?.isNotEmpty() == true) d?.h2hSummary else t?.h2hSummary
        if (h2h.isNotEmpty()) Card {
            Text("المواجهات المباشرة", color = MText, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            h2hSum?.let { Text(it, color = gold, fontSize = 14.sp) }
            h2h.forEach { Text(it, color = MText, fontSize = 14.sp) }
        }
        if (hr == null && ar == null && (d == null || (d.form.isEmpty() && d.h2h.isEmpty()))) Note("نجلب بيانات الفريقين…")
    }
}

private fun formPill(res: String): Pair<String, Color> = when (res) { "W" -> "ف" to Color(0xFF2F9E6B); "L" -> "خ" to Color(0xFFD04A4F); else -> "ت" to Color(0xFF7B7368) }

/** «فاز على الهلال 2-1 (12 ديسمبر)» for a club's last match. */
internal fun lastText(g: LiveMatch?, id: String): String = g?.let {
    val mineHome = it.homeId == id
    val opp = if (mineHome) it.away else it.home
    val a = it.homeScore.toIntOrNull() ?: 0; val b = it.awayScore.toIntOrNull() ?: 0
    val res = if (a == b) "تعادل" else if ((a > b) == mineHome) "فاز" else "خسر"
    "$res ${if (res == "تعادل") "مع" else "على"} $opp ${it.homeScore}-${it.awayScore} (${java.time.format.DateTimeFormatter.ofPattern("d MMMM", java.util.Locale("ar")).format(Instant.ofEpochMilli(it.startMs).atZone(ZoneId.systemDefault()))})"
} ?: "—"

@Composable
private fun StatsCard(rows: List<Triple<String, Pair<String, String>, Float>>, gold: Color) {
    Card {
        rows.forEach { (label, hv, share) ->
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(hv.first, color = MText, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    Text(label, color = MDim, fontSize = 14.sp)
                    Text(hv.second, color = MText, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                }
                Row(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)).background(MLine)) {
                    val a = share.coerceIn(0.02f, 0.98f)
                    Box(Modifier.weight(a).fillMaxHeight().background(gold))
                    Box(Modifier.weight(1f - a).fillMaxHeight().background(MDim.copy(alpha = 0.45f)))
                }
            }
        }
    }
}

/** One event as shown: minute, what happened, who, the club. */
private class Ev(val minute: String, val kind: String, val player: String, val other: String?, val extra: String)

@Composable
private fun EventsCard(m: LiveMatch, d: MatchDetails?, t: TifoMatch?, checked: Boolean, gold: Color) {
    val list = when {
        t != null && t.events.isNotEmpty() -> t.events.map { e ->
            Ev(e.minute, e.type, e.player, e.out,
                listOfNotNull(e.assist?.let { "صناعة: " + com.alyoushw.watchhub.ui.playerName(it) }, e.how,
                    if (e.side == "home") m.home else if (e.side == "away") m.away else null, e.score).joinToString(" · "))
        }
        d != null && d.events.isNotEmpty() -> d.events.map { e ->
            Ev(e.minute, e.kind, e.player, e.other, if (e.teamId == m.homeId) m.home else if (e.teamId == m.awayId) m.away else "")
        }
        else -> emptyList()
    }
    if (list.isEmpty()) { Note(if (checked) "ما فيه أحداث بعد." else "نجلب التفاصيل…"); return }
    Card {
        list.forEach { e ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(e.minute, color = gold, fontWeight = FontWeight.Bold, fontSize = 15.sp, modifier = Modifier.width(52.dp))
                EventMark(e.kind, gold)
                Column(Modifier.weight(1f)) {
                    val who = if (e.player.isBlank()) e.kind else com.alyoushw.watchhub.ui.playerName(e.player)
                    Text(who + (e.other?.let { " ⇄ " + com.alyoushw.watchhub.ui.playerName(it) } ?: ""), color = MText, fontSize = 16.sp)
                    Text(listOf(e.kind, e.extra).filter { it.isNotBlank() }.joinToString(" · "), color = MDim, fontSize = 13.sp)
                }
            }
        }
    }
}

/** The event's mark, drawn: a ball for a goal, a yellow or red card, two arrows for a change. */
@Composable
private fun EventMark(kind: String, gold: Color) {
    Box(Modifier.size(26.dp), contentAlignment = Alignment.Center) {
        when {
            kind.startsWith("هدف") || kind.startsWith("ركلة جزاء (هدف") -> Icon(PlayerIcons.Football, null, tint = gold, modifier = Modifier.size(22.dp))
            kind == "بطاقة صفراء" -> Box(Modifier.size(14.dp, 19.dp).clip(RoundedCornerShape(3.dp)).background(Color(0xFFF2C230)))
            kind == "بطاقة حمراء" -> Box(Modifier.size(14.dp, 19.dp).clip(RoundedCornerShape(3.dp)).background(Color(0xFFE0453F)))
            kind == "تبديل" -> Icon(SwapIcon, null, tint = MDim, modifier = Modifier.size(22.dp))
            else -> Box(Modifier.size(7.dp).clip(CircleShape).background(MDim))
        }
    }
}

@Composable
private fun LineupsCard(m: LiveMatch, d: MatchDetails?, t: TifoMatch?) {
    val h = t?.home; val a = t?.away
    if (h != null && a != null) {
        // The two line-ups side by side, the way the car's wide screen fits them.
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            listOf(m.home to h, m.away to a).forEach { (name, l) ->
                Box(Modifier.weight(1f)) {
                    Card {
                        Text(name + if (l.formation.isNotBlank()) " · ${l.formation}" else "", color = MText, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                        l.coach?.let { Text("المدرب: " + com.alyoushw.watchhub.ui.playerName(it), color = MDim, fontSize = 14.sp) }
                        l.starters.forEach { p -> PlayerLine(p.number, p.name, com.alyoushw.watchhub.data.PlayerInfo.positionAr(p.role) ?: p.role, p.captain) }
                        if (l.subs.isNotEmpty()) {
                            Text("الاحتياط", color = MDim, fontSize = 14.sp, modifier = Modifier.padding(top = 4.dp))
                            l.subs.forEach { p -> PlayerLine(p.number, p.name, com.alyoushw.watchhub.data.PlayerInfo.positionAr(p.role) ?: p.role, false) }
                        }
                        if (l.unavailable.isNotEmpty()) Text("غائبون: " + l.unavailable.joinToString("، "), color = Color(0xFFE0453F), fontSize = 13.sp)
                    }
                }
            }
        }
    } else if (d != null && d.lineups.isNotEmpty()) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            d.lineups.take(2).forEach { l ->
                Box(Modifier.weight(1f)) {
                    Card {
                        Text(l.team + if (l.formation.isNotBlank()) " · ${l.formation}" else "", color = MText, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                        l.players.filter { it.starter }.forEach { PlayerLine(it.number, it.name, it.position, false) }
                        val bench = l.players.filter { !it.starter }
                        if (bench.isNotEmpty()) {
                            Text("الاحتياط", color = MDim, fontSize = 14.sp, modifier = Modifier.padding(top = 4.dp))
                            bench.forEach { PlayerLine(it.number, it.name, it.position, false) }
                        }
                    }
                }
            }
        }
    } else Card {
        Text("لم تصدر التشكيلة الرسمية بعد", color = MText, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        Text("تظهر هنا تلقائياً فور صدورها.", color = MDim, fontSize = 14.sp)
    }
}

@Composable
private fun PlayerLine(number: String, name: String, pos: String, captain: Boolean) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(number, color = MDim, fontWeight = FontWeight.Bold, fontSize = 14.sp, textAlign = TextAlign.Center, modifier = Modifier.width(28.dp))
        Text(com.alyoushw.watchhub.ui.playerName(name) + if (captain) " (ك)" else "", color = MText, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Text(pos, color = MDim, fontSize = 13.sp, maxLines = 1)
    }
}

// ---------------------------------------------------------------------------------------------
// A match's channels from my subscriptions («شاهد · اختر المصدر» / «القنوات»)
// ---------------------------------------------------------------------------------------------

/** The broadcaster families: what to look for in channel names (names are written many ways). */
internal val ChannelFamilies = mapOf(
    "ثمانية" to listOf("thmanyah", "thamanya", "thamaniya", "thmania", "tmanyah", "ثمانية", "ثمانيه"),
    "bein" to listOf("bein", "بي ان", "بي إن", "بين سبورت"),
)

/**
 * The channels said to carry the match, as the phone keeps them: no apps or web TV (beIN's own names stay), one per
 * channel, and «beIN SPORTS» dropped when «beIN SPORTS 1» is there too.
 */
internal fun carrierNames(names: List<String>, key: (String) -> String): List<String> =
    names.map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("تطبيق") && !it.contains("app", true) && !it.contains("tv", true) || it.contains("beIN", true) }
        .distinctBy { key(it) }
        .let { l -> l.filter { c -> l.none { o -> o !== c && key(o).length > key(c).length && key(o).startsWith(key(c)) } } }

/** A channel is the carrying one: the same key, or the key and then not a digit («bein5» is not «bein50»). */
internal fun sameChannel(channelKey: String, carrier: String): Boolean =
    channelKey == carrier || (channelKey.startsWith(carrier) && carrier.isNotEmpty() && !channelKey[carrier.length].isDigit())

internal fun sourceQualityName(order: Int): String = when (order) { 0 -> "4K"; 1 -> "FHD"; 2 -> "HD"; 4 -> "SD"; else -> "جودة عادية" }

private class Src(val account: XtreamAccount, val channel: XtreamItem) {
    val lname = channel.name.lowercase()
    val key = matchKey(channel.name)
    val order = channelQualityOrder(channel.name)
}

private class SrcGroup(val key: String, val title: String, val sources: List<Src>)

private fun groupSources(list: List<Src>): List<SrcGroup> = list.groupBy { it.key }
    .map { (k, v) -> val sorted = v.sortedBy { it.order }; SrcGroup(k, sorted.first().channel.name, sorted) }

@Composable
internal fun MatchSourcesPage(s: CarUiState, page: CarMatchSourcesPage, gold: Color) {
    val m = page.match
    val keywords = remember { ScoresApi.league(m.leagueSlug)?.keywords.orEmpty() }
    var carriers by remember { mutableStateOf<List<String>>(emptyList()) }
    var pick by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(m.id) {
        val list = carrierNames(safe { MatchTv.channels(m) }.orEmpty().map { it.channel }) { matchKey(it) }
        carriers = list
        if (pick == null) pick = list.firstOrNull()?.let { "c:$it" } ?: keywords.firstOrNull()?.let { "k:$it" }
    }
    LaunchedEffect(Unit) { delay(4000); if (pick == null) pick = keywords.firstOrNull()?.let { "k:$it" } }
    var all by remember { mutableStateOf<List<Src>?>(null) }
    LaunchedEffect(Unit) {
        // Tens of thousands of channels: gathered and keyed off the main thread.
        all = withContext(Dispatchers.Default) {
            val out = ArrayList<Src>()
            for (acc in s.accounts()) safe { ChannelIndex.channels(s.container.xtream, acc) }?.forEach { out += Src(acc, it) }
            out
        }
    }
    var groups by remember { mutableStateOf<List<SrcGroup>>(emptyList()) }
    var open by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(all, pick) {
        val src = all ?: return@LaunchedEffect
        val p = pick ?: return@LaunchedEffect
        groups = withContext(Dispatchers.Default) {
            if (p.startsWith("c:")) {
                val k = matchKey(p.removePrefix("c:"))
                groupSources(src.filter { sameChannel(it.key, k) })
            } else {
                val q = p.removePrefix("k:").lowercase()
                val tokens = ChannelFamilies[q] ?: listOf(q)
                val keys = tokens.map { matchKey(it) }.filter { it.isNotEmpty() }
                groupSources(src.filter { x -> tokens.any { x.lname.contains(it) } || keys.any { x.key.startsWith(it) } }).sortedBy { it.key }.take(60)
            }
        }
        open = groups.singleOrNull()?.key
    }
    val state = rememberLazyListState()
    val scope = rememberCoroutineScope()
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            RoundButton(Icons.Filled.ArrowBack, gold, size = 44, mirror = true) { s.back() }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("${m.home} - ${m.away}", color = MText, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("اختر القناة ثم الجودة", color = MDim, fontSize = 14.sp)
            }
        }
        // The carrying channels first, then the league's usual broadcasters.
        val chips = carriers.map { "c:$it" to it } + keywords.map { "k:$it" to (if (it == "bein") "beIN" else it) }
        if (chips.isNotEmpty()) LazyRow(contentPadding = PaddingValues(start = 38.dp, end = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(chips) { (k, label) ->
                val on = pick == k
                Text(label, color = if (on) OnGoldText else MText, fontSize = 15.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.clip(RoundedCornerShape(50)).background(if (on) gold else MCard).carHit { pick = k }.clickable { pick = k }
                        .padding(horizontal = 16.dp, vertical = 9.dp))
            }
        }
        Spacer(Modifier.height(8.dp))
        when {
            s.accounts().isEmpty() -> Centered("أضف حساب IPTV من الجوال أول.")
            all == null || pick == null -> Loading(gold)
            groups.isEmpty() -> Centered(if (pick?.startsWith("c:") == true) "ما لقينا ${pick?.removePrefix("c:")} في حساباتك. اختر قناة ثانية من فوق." else "ما لقينا قناة بهذا الاسم في حساباتك.")
            else -> Box(Modifier.weight(1f)) {
                LazyColumn(Modifier.carDrag(s) { scope.launch { state.animateScrollBy(it) } }, state = state,
                    contentPadding = PaddingValues(start = 38.dp, end = 14.dp, bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(groups, key = { it.key }) { g ->
                        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(MCard)) {
                            Row(Modifier.fillMaxWidth().clickable { open = if (open == g.key) null else g.key }.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(TvIcon, null, tint = gold, modifier = Modifier.size(22.dp))
                                Spacer(Modifier.width(10.dp))
                                Text(g.title, color = MText, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                Text("${g.sources.size} مصدر", color = MDim, fontSize = 14.sp)
                                Icon(Icons.Filled.KeyboardArrowLeft, null, tint = MDim, modifier = Modifier.size(22.dp))
                            }
                            if (open == g.key) g.sources.forEachIndexed { i, x ->
                                if (i == 0 || x.order != g.sources[i - 1].order)
                                    Text("${sourceQualityName(x.order)}  (${g.sources.count { it.order == x.order }})", color = gold, fontSize = 14.sp, fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(start = 18.dp, top = 6.dp))
                                Text("${x.account.label} · ${x.channel.name}", color = MText, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.fillMaxWidth().clickable {
                                        // All the qualities as the queue: a swipe in the player moves to the next source.
                                        s.play(g.sources.map { y -> CarItem(s.container.xtream.playUrls(y.channel, y.account), WatchEntry.live(y.channel, y.account)) }, i)
                                    }.padding(horizontal = 18.dp, vertical = 10.dp))
                            }
                        }
                    }
                }
                ListTrack(state, gold)
            }
        }
    }
}
