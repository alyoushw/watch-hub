package com.alyoushw.watchhub.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.wrapContentWidth
import com.alyoushw.watchhub.data.MatchTv
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.alyoushw.watchhub.data.LiveMatch
import com.alyoushw.watchhub.data.ScoresApi
import com.alyoushw.watchhub.data.TifoApi
import com.alyoushw.watchhub.data.StandingRow
import com.alyoushw.watchhub.data.TeamInfo
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Date
import java.util.Locale

/** The crest from the feed; a plain circle with the first letter when the feed has none. */
@Composable
internal fun TeamLogo(url: String?, name: String, size: Dp) {
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        if (!url.isNullOrBlank()) {
            AsyncImage(model = url, contentDescription = name, contentScale = ContentScale.Fit, modifier = Modifier.size(size))
        } else {
            Box(Modifier.size(size).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
                Text(name.take(1), fontWeight = FontWeight.Bold, fontSize = (size.value / 2.4f).sp)
            }
        }
    }
}

private fun localDay(ms: Long): LocalDate = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDate()
/** 12-hour clock: «3:15 م». */
internal fun clock(ms: Long): String = SimpleDateFormat("h:mm", Locale.ENGLISH).format(Date(ms)) + (if (java.util.Calendar.getInstance().apply { timeInMillis = ms }.get(java.util.Calendar.AM_PM) == java.util.Calendar.AM) " ص" else " م")

/** "اليوم ٢٠:٠٠", "غداً ٢٠:٠٠", or the Gregorian date in words ("الأحد ٣٠ نوفمبر · ٢٠:٠٠"). */
internal fun matchWhen(ms: Long): String {
    val zone = ZoneId.systemDefault()
    val d = Instant.ofEpochMilli(ms).atZone(zone)
    val today = LocalDate.now(zone)
    val time = clock(ms)
    return when (d.toLocalDate()) {
        today -> "اليوم $time"
        today.plusDays(1) -> "غداً $time"
        today.minusDays(1) -> "أمس $time"
        else -> java.time.format.DateTimeFormatter.ofPattern("EEEE d MMMM", Locale("ar")).format(d) + " · $time"
    }
}

private fun dateText(ms: Long): String = java.time.format.DateTimeFormatter.ofPattern("d MMMM", Locale("ar")).format(Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()))

private fun upcoming(m: LiveMatch) = m.state != "post" && m.startMs > System.currentTimeMillis() - 4 * 3600_000L

/** What opens a club page. */
/** The matches list, kept while the app runs (the tab opens with it, then refreshes). */
internal object MatchesMemo {
    /** A Compose state: the pages on top (club, league) read it too. */
    var list by androidx.compose.runtime.mutableStateOf<List<LiveMatch>?>(null)
    /** The league whose table the «الترتيب» tab opens (Saudi first; then the last one chosen), kept across launches. */
    fun lastLeague(c: android.content.Context): String = c.getSharedPreferences("matches_ui", android.content.Context.MODE_PRIVATE).getString("table_league", "ksa.1") ?: "ksa.1"
    fun setLastLeague(c: android.content.Context, slug: String) { c.getSharedPreferences("matches_ui", android.content.Context.MODE_PRIVATE).edit().putString("table_league", slug).apply() }
}

internal data class ClubRef(val slug: String, val id: String, val name: String, val logo: String?)

/**
 * The «مباريات» tab: your leagues' and clubs' matches by day (a calendar strip), the league tables, and your
 * clubs. Tap a match to choose which of your sources plays it; tap a club for its page.
 */
@Composable
fun MatchesScreen(onOpenMatchSettings: () -> Unit, initialSub: Int = 0, showStrip: Boolean = true) {
    val container = appContainer()
    val favLeagues by container.settings.matchLeagues.collectAsStateWithLifecycle()
    val favTeams by container.settings.matchTeams.collectAsStateWithLifecycle()
    val favIds = remember(favTeams) { favTeams.map { it.substringAfter(':') }.toSet() }
    // The last list shows at once when you come back to the tab; it is refreshed underneath.
    var all by remember { mutableStateOf(MatchesMemo.list) }
    LaunchedEffect(all) { all?.let { MatchesMemo.list = it } }
    var failed by remember { mutableStateOf(false) }
    var sub by remember { mutableIntStateOf(initialSub) }
    var dayOffset by remember { mutableIntStateOf(0) }
    var statusFilter by remember { mutableIntStateOf(0) }
    // The pages on top (a match, a club, a league) live in the app-wide state and are drawn by MatchOverlaysHost.
    val ov = container.matchOverlays
    var openMatch by ov::openMatch
    var detailMatch by ov::detailMatch
    var club by ov::club
    var leaguePage by ov::leaguePage
    // The «الترتيب» tab IS the league page (one interface for every league's table, matches, players and transfers):
    // one tap opens it on the last league used, Saudi on the first launch. Closing it returns to the matches.
    var fromTable by ov::fromTable
    val uiContext = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(sub) {
        if (sub == 1 && leaguePage == null) { fromTable = true; leaguePage = MatchesMemo.lastLeague(uiContext) }
    }
    LaunchedEffect(leaguePage) { if (leaguePage == null && fromTable) { fromTable = false; sub = 0 } }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    // A club tapped anywhere opens its page; a club met in a cup is shown under its own league (table, squad).
    val openClub: (String, String, String, String?) -> Unit = { slug, id, name, logo ->
        scope.launch { club = ClubRef(runCatching { ScoresApi.homeSlug(id, slug) }.getOrDefault(slug), id, name, logo) }
    }

    // One board per competition per month (the feed refuses date ranges but gives a month at once), only for the
    // competitions that matter to you; each club's own page adds its coming match. A live match refreshes every minute.
    LaunchedEffect(favLeagues, favTeams) {
        val leagueList = ScoresApi.relevant(favLeagues, favTeams)
        val store = java.util.concurrent.ConcurrentHashMap<String, LiveMatch>()
        var round = 0
        while (true) {
            com.alyoushw.watchhub.AppVisible.waitShown()
            // The leagues' boards and your clubs' own fixtures at the same time; the list shows as soon as the boards come.
            coroutineScope {
                if (round % 5 == 0) launch {
                    val own = favTeams.map { k -> async { runCatching { ScoresApi.teamMatches(k.substringBefore(':'), k.substringAfter(':')) }.getOrDefault(emptyList()) } }
                        .map { it.await() }.flatten()
                    own.forEach { store.putIfAbsent(it.id, it) }
                    if (store.isNotEmpty()) all = store.values.sortedBy { it.startMs }
                }
                launch {
                    runCatching { ScoresApi.fetchMonths(7, leagueList) }
                        .onSuccess { list -> list.forEach { store[it.id] = it }; failed = false }
                        .onFailure { if (store.isEmpty() && all.isNullOrEmpty()) failed = true }
                    if (store.isNotEmpty()) all = store.values.sortedBy { it.startMs }
                }
            }
            // Your clubs' matches the main feed does not have (any competition: the Saudi Super Cup, friendlies…).
            if (favTeams.isNotEmpty()) runCatching {
                com.alyoushw.watchhub.data.ExtraMatches.init(uiContext)
                val known = store.values.filter { it.leagueSlug != com.alyoushw.watchhub.data.ExtraMatches.SLUG }
                val favs = favTeams.mapNotNull { k ->
                    val id = k.substringAfter(':')
                    val seen = known.firstOrNull { it.homeId == id }?.let { Triple(it.home, it.homeEn, it.homeLogo) }
                        ?: known.firstOrNull { it.awayId == id }?.let { Triple(it.away, it.awayEn, it.awayLogo) }
                    val ar = com.alyoushw.watchhub.data.KulliqNames.teams[id] ?: seen?.first ?: return@mapNotNull null
                    com.alyoushw.watchhub.data.ExtraMatches.Fav(id, ar, seen?.second.orEmpty(), seen?.third)
                }
                val extra = com.alyoushw.watchhub.data.ExtraMatches.find(favs, known).associateBy { it.id }
                store.keys.filter { it.startsWith("yk") && it !in extra }.forEach { store.remove(it) }
                store.putAll(extra)
                if (store.isNotEmpty()) all = store.values.sortedBy { it.startMs }
            }
            round++
            // Weak devices: refresh the boards less often so re-sorting hundreds of matches doesn't keep
            // the device busy. Capable devices refresh every minute for near-live scores.
            delay(if (container.weakDevice) 150_000 else 60_000)
        }
    }

    fun mine(m: LiveMatch) = m.leagueSlug in favLeagues || m.homeId in favIds || m.awayId in favIds
    val hasFavs = favLeagues.isNotEmpty() || favTeams.isNotEmpty()

    val tabListState = androidx.compose.foundation.lazy.rememberLazyListState()
    LazyColumn(Modifier.fillMaxSize().tvScrollAssist(tabListState), state = tabListState, contentPadding = PaddingValues(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        if (showStrip) item(key = "sub") {
            Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                listOf("المباريات", "الترتيب", "فريقي").forEachIndexed { i, t ->
                    Text(
                        t, fontWeight = if (sub == i) FontWeight.Bold else FontWeight.Medium, fontSize = 15.sp,
                        color = if (sub == i) Color(0xFF1C1206) else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.focusFrame(CircleShape).clip(CircleShape)
                            .background(if (sub == i) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainer)
                            .clickable { sub = i }.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
                androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))
                TextButton(modifier = Modifier.focusFrame(), onClick = onOpenMatchSettings) { Text("⚙ مبارياتي") }
            }
        }
        if (!hasFavs) {
            item(key = "nofav") {
                Column(Modifier.padding(16.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceContainer).padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("اختر دورياتك وأنديتك المفضلة", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    Text("وهنا تطلع لك مبارياتهم فقط، مع الترتيب وصفحة كل نادي. تتزامن مع حسابك.", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Button(modifier = Modifier.focusFrame(), onClick = onOpenMatchSettings) { Text("اختر الآن") }
                }
            }
            return@LazyColumn
        }
        when (sub) {
            0 -> {
                item(key = "days") {
                    val today = LocalDate.now()
                    val matchDays = all.orEmpty().filter { mine(it) }.map { localDay(it.startMs) }.toSet()
                    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items((-1..6).toList()) { off ->
                            val d = today.plusDays(off.toLong())
                            val on = off == dayOffset
                            Column(
                                Modifier.width(58.dp).focusFrame(RoundedCornerShape(16.dp)).clip(RoundedCornerShape(16.dp))
                                    .background(if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainer)
                                    .clickable { dayOffset = off }.padding(vertical = 9.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                val label = when (off) { -1 -> "أمس"; 0 -> "اليوم"; 1 -> "غداً"; else -> d.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale("ar")) }
                                Text(label, fontSize = 12.sp, color = if (on) Color(0xFF3D2A00) else MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                                Text("${d.dayOfMonth}", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = if (on) Color(0xFF1C1206) else MaterialTheme.colorScheme.onSurface)
                                Box(Modifier.padding(top = 4.dp).size(6.dp).clip(CircleShape).background(if (d in matchDays) (if (on) Color(0xFF1C1206) else MaterialTheme.colorScheme.primary) else Color.Transparent))
                            }
                        }
                    }
                }
                item(key = "filters") {
                    Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("الكل", "مباشر", "قادمة", "منتهية").forEachIndexed { i, t ->
                            Text(
                                t, fontSize = 13.sp, fontWeight = if (statusFilter == i) FontWeight.Bold else FontWeight.Medium,
                                color = if (statusFilter == i) Color(0xFF1C1206) else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.focusFrame(CircleShape).clip(CircleShape)
                                    .background(if (statusFilter == i) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainer)
                                    .clickable { statusFilter = i }.padding(horizontal = 14.dp, vertical = 6.dp),
                            )
                        }
                    }
                }
                val list = all
                when {
                    list == null -> item(key = "wait") { Text(if (failed) "تعذّر جلب المباريات (تأكد من الإنترنت)." else "نجلب المباريات…", Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    else -> {
                        val day = LocalDate.now().plusDays(dayOffset.toLong())
                        val today = list.filter { mine(it) && localDay(it.startMs) == day && when (statusFilter) { 1 -> it.state == "in"; 2 -> it.state == "pre"; 3 -> it.state == "post"; else -> true } }
                            .sortedWith(compareBy<LiveMatch> { if (it.state == "in") 0 else 1 }.thenBy { it.startMs })
                        if (today.isEmpty()) item(key = "none") { Text("ما فيه مباريات لدورياتك وأنديتك في هذا اليوم.", Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        // The Saudi league and the Champions League first, then the big European leagues.
                        val order = listOf("ksa.1", "ksa.kings.cup", "uefa.champions", "eng.1", "esp.1", "ita.1", "ger.1", "fra.1", "uefa.europa")
                        val favRows = today.filter { it.homeId in favIds || it.awayId in favIds }
                        if (favRows.isNotEmpty()) item(key = "favs") {
                            Column(Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.surfaceContainer)) {
                                Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)).padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Text("★", color = MaterialTheme.colorScheme.primary)
                                    Text("أتابع", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                                }
                                favRows.forEach { m -> MatchRow(m, favIds, onDetails = { detailMatch = m }, onSources = { openMatch = m }, onClub = openClub) }
                            }
                        }
                        today.filter { it !in favRows }.groupBy { it.leagueSlug }.toList().sortedBy { (s, _) -> order.indexOf(s).let { if (it < 0) 99 else it } }.forEach { (slug, rows) ->
                            item(key = "lg-$slug") {
                                Column(Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.surfaceContainer)) {
                                    Row(Modifier.fillMaxWidth().focusFrame(RoundedCornerShape(12.dp)).clickable { leaguePage = slug }.background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)).padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        TeamLogo(ScoresApi.leagueLogos[slug], rows.first().league, 26.dp)
                                        Text(rows.first().league, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(1f))
                                        Text("‹", color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    rows.forEach { m -> MatchRow(m, favIds, onDetails = { detailMatch = m }, onSources = { openMatch = m }, onClub = openClub) }
                                }
                            }
                        }
                    }
                }
            }
            // (the old table is never drawn here, not even while the league page loads)
            1 -> item(key = "standings") { Box(Modifier.fillMaxWidth().height(160.dp), contentAlignment = Alignment.Center) { androidx.compose.material3.CircularProgressIndicator() } }
            else -> item(key = "mine") { MyClubsPane(favTeams, all.orEmpty()) { club = it } }
        }
    }
}

/** The match clock of a live match, run by the second between the feed's minute updates (the feed itself moves by the minute). */
@Composable
internal fun LiveClock(m: LiveMatch, color: androidx.compose.ui.graphics.Color, fontSize: androidx.compose.ui.unit.TextUnit, bold: Boolean = true) {
    val name = m.statusName
    val ticking = name.contains("FIRST_HALF") || name.contains("SECOND_HALF") || name.contains("EXTRA") || name.contains("OVERTIME")
    if (!ticking) {
        Text(if (name.contains("HALFTIME")) "استراحة" else m.clock, color = color, fontSize = fontSize, fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal)
        return
    }
    var seenAt by remember(m.id, m.clockSec) { mutableStateOf(System.currentTimeMillis()) }
    var now by remember(m.id, m.clockSec) { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(m.id, m.clockSec) { seenAt = System.currentTimeMillis(); while (true) { now = System.currentTimeMillis(); kotlinx.coroutines.delay(1000) } }
    // The feed's clock only says the minute; the seconds run from the moment this value arrived (never past the next minute).
    val total = m.clockSec.toLong() + ((now - seenAt) / 1000).coerceIn(0, 59)
    Text("%02d:%02d".format(total / 60, total % 60), color = color, fontSize = fontSize, fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal)
}

@Composable
private fun MatchRow(m: LiveMatch, favIds: Set<String>, onDetails: () -> Unit, onSources: () -> Unit, onClub: (String, String, String, String?) -> Unit) {
    // One layout for every state, close together like Tifo: [home name][crest]  centre  [crest][away name]. A tap anywhere opens
    // the match page (both clubs are there; a club's own page opens from inside it).
    Row(
        Modifier.fillMaxWidth().focusFrame(RoundedCornerShape(12.dp)).clickable(onClick = onDetails).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
            Text(m.home, fontSize = 14.sp, fontWeight = if (m.homeId in favIds) FontWeight.Bold else FontWeight.Normal, color = if (m.homeId in favIds) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.End, modifier = Modifier.weight(1f, fill = false))
            TeamLogo(m.homeLogo, m.home, 30.dp)
        }
        Column(Modifier.width(92.dp).padding(horizontal = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            when (m.state) {
                "pre" -> Text(clock(m.startMs), fontSize = 18.sp, fontWeight = FontWeight.Bold)
                "in" -> {
                    Text("${m.homeScore} - ${m.awayScore}", fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("●", color = MaterialTheme.colorScheme.error, fontSize = 9.sp)
                        LiveClock(m, MaterialTheme.colorScheme.error, 12.sp)
                    }
                }
                else -> {
                    Text("${m.homeScore} - ${m.awayScore}", fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    Text("انتهت", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.Start)) {
            TeamLogo(m.awayLogo, m.away, 30.dp)
            Text(m.away, fontSize = 14.sp, fontWeight = if (m.awayId in favIds) FontWeight.Bold else FontWeight.Normal, color = if (m.awayId in favIds) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
        }
    }
    if (m.state != "post") {
        var line by remember(m.id) { mutableStateOf<String?>(null) }
        LaunchedEffect(m.id) {
            // Refreshed every 15 minutes; the last good value stays if a refresh fails.
            while (true) {
                com.alyoushw.watchhub.AppVisible.waitShown()
                val fresh = MatchTv.line(m)
                if (fresh != null) line = fresh
                kotlinx.coroutines.delay(15 * 60_000L)
            }
        }
        line?.let { Text("📺 $it", Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, bottom = 6.dp), fontSize = 12.sp, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
    if (m.state == "in") {
        Text(
            "▶ شاهد", Modifier.fillMaxWidth().padding(bottom = 8.dp).wrapContentWidth(Alignment.CenterHorizontally).focusFrame(CircleShape).clip(CircleShape).background(MaterialTheme.colorScheme.primary).clickable(onClick = onSources).padding(horizontal = 16.dp, vertical = 6.dp),
            fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color(0xFF1C1206),
        )
    }
    GoalsLine(m)
}

/** Who scored and when, under a started match: «Mitrovic 23', 41' · Jota 58'». */
@Composable
private fun GoalsLine(m: LiveMatch) {
    if (m.state == "pre" || m.goals.isEmpty()) return
    fun side(id: String) = m.goals.filter { it.teamId == id }.groupBy { it.player }
        .map { (p, g) -> p + " " + g.joinToString("، ") { x -> x.minute + (if (x.penalty) " (ج)" else "") + (if (x.own) " (عكسي)" else "") } }
    val h = side(m.homeId); val a = side(m.awayId)
    Column(Modifier.fillMaxWidth().padding(start = 78.dp, end = 14.dp, bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        if (h.isNotEmpty()) Text("⚽ " + m.home + ": " + h.joinToString(" · "), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (a.isNotEmpty()) Text("⚽ " + m.away + ": " + a.joinToString(" · "), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun TeamLine(logo: String?, name: String, score: String, mine: Boolean, onClub: () -> Unit) {
    Row(Modifier.focusFrame(RoundedCornerShape(10.dp)).clickable(onClick = onClub), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        TeamLogo(logo, name, 28.dp)
        Text(name, fontSize = 15.sp, fontWeight = if (mine) FontWeight.Bold else FontWeight.Normal, color = if (mine) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        if (score.isNotEmpty()) Text(score, fontSize = 17.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun StandingsPane(favLeagues: Set<String>, favTeams: Set<String>, favIds: Set<String>, fixed: String? = null, onLeague: (String) -> Unit = {}, onClub: (ClubRef) -> Unit) {
    val slugs = remember(favLeagues, favTeams, fixed) {
        if (fixed != null) listOf(fixed)
        else (favLeagues + favTeams.map { it.substringBefore(':') }).filter { ScoresApi.league(it) != null }.distinct().ifEmpty { listOf("ksa.1") }
    }
    var slug by remember(slugs) { mutableStateOf(slugs.first()) }
    var rows by remember { mutableStateOf<List<StandingRow>?>(null) }
    LaunchedEffect(slug) { rows = null; rows = runCatching { ScoresApi.standings(slug) }.getOrDefault(emptyList()) }
    var scorers by remember { mutableStateOf<List<com.alyoushw.watchhub.data.Leader>>(emptyList()) }
    var assists by remember { mutableStateOf<List<com.alyoushw.watchhub.data.Leader>>(emptyList()) }
    LaunchedEffect(slug) {
        scorers = emptyList(); assists = emptyList()
        scorers = runCatching { ScoresApi.leaders(slug, "goalsLeaders", 10) }.getOrDefault(emptyList())
        assists = runCatching { ScoresApi.leaders(slug, "assistsLeaders", 8) }.getOrDefault(emptyList())
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (fixed == null) LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(slugs) { s ->
                val on = s == slug
                Row(
                    Modifier.focusFrame(CircleShape).clip(CircleShape).background(if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainer)
                        // A league chip opens the league's full page (and its table stays chosen here for when you come back).
                        .clickable { slug = s; onLeague(s) }.padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ScoresApi.leagueLogos[s]?.let { TeamLogo(it, "", 20.dp) }
                    Text(ScoresApi.league(s)?.name.orEmpty(), fontSize = 14.sp, fontWeight = FontWeight.Medium, color = if (on) Color(0xFF1C1206) else MaterialTheme.colorScheme.onSurface)
                }
            }
        }
        val r = rows
        when {
            r == null -> Text("نجلب الترتيب…", Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            r.isEmpty() -> Text("ما قدرنا نجيب ترتيب هذا الدوري من المصدر.", Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            else -> Column(Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.surfaceContainer)) {
                Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)).padding(horizontal = 12.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("#", Modifier.width(24.dp), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("الفريق", Modifier.weight(1f), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    listOf("لعب", "ف", "ت", "خ", "فارق", "نقاط").forEachIndexed { i, h -> Text(h, Modifier.width(if (i >= 4) 40.dp else 30.dp), fontSize = 12.sp, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
                r.forEach { row ->
                    val mine = row.teamId in favIds
                    Row(
                        Modifier.fillMaxWidth().background(if (mine) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f) else Color.Transparent)
                            .focusFrame(RoundedCornerShape(10.dp)).clickable { onClub(ClubRef(slug, row.teamId, row.team, row.logo)) }.padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("${row.pos}", Modifier.width(24.dp), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TeamLogo(row.logo, row.team, 24.dp)
                            Text(row.team, fontSize = 14.sp, fontWeight = if (mine) FontWeight.Bold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        listOf(row.played, row.won, row.drawn, row.lost).forEach { Text("$it", Modifier.width(30.dp), fontSize = 13.sp, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        Text("${row.diff}", Modifier.width(40.dp), fontSize = 13.sp, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("${row.points}", Modifier.width(40.dp), fontSize = 15.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                    }
                }
            }
        }
        if (scorers.isNotEmpty()) LeadersCard("الهدّافون", scorers, rows.orEmpty(), slug, onClub)
        if (assists.isNotEmpty()) LeadersCard("صنّاع الأهداف", assists, rows.orEmpty(), slug, onClub)
    }
}

@Composable
private fun LeadersCard(title: String, list: List<com.alyoushw.watchhub.data.Leader>, rows: List<StandingRow>, slug: String, onClub: (ClubRef) -> Unit) {
    Column(Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.surfaceContainer)) {
        Text(title, Modifier.padding(14.dp), fontWeight = FontWeight.Bold, fontSize = 17.sp)
        list.forEachIndexed { i, l ->
            val team = rows.firstOrNull { it.teamId == l.teamId }
            Row(Modifier.fillMaxWidth().focusFrame(RoundedCornerShape(10.dp)).clickable(enabled = team != null) { team?.let { onClub(ClubRef(slug, it.teamId, it.team, it.logo)) } }.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("${i + 1}", Modifier.width(22.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                // The player's photo (opens his page), his club's crest on it.
                Box(contentAlignment = Alignment.BottomStart) {
                    PlayerAvatar(l.player, null, 40.dp, slug)
                    TeamLogo(team?.logo, team?.team.orEmpty(), 16.dp)
                }
                Column(Modifier.weight(1f)) {
                    Text(playerName(l.player), fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(team?.team ?: com.alyoushw.watchhub.data.KulliqNames.teams[l.teamId].orEmpty(), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text("${l.value}", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

@Composable
private fun MyClubsPane(favTeams: Set<String>, matches: List<LiveMatch>, onClub: (ClubRef) -> Unit) {
    var teams by remember { mutableStateOf<List<TeamInfo>>(emptyList()) }
    LaunchedEffect(favTeams) {
        val out = mutableListOf<TeamInfo>()
        for (key in favTeams) {
            val slug = key.substringBefore(':'); val id = key.substringAfter(':')
            runCatching { ScoresApi.teams(slug) }.getOrNull()?.firstOrNull { it.id == id }?.let { out += it }
        }
        teams = out
    }
    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (favTeams.isEmpty()) Text("ما اخترت أي نادي بعد. من «⚙ مبارياتي» اختر أنديتك.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        teams.forEach { t ->
            val next = matches.filter { (it.homeId == t.id || it.awayId == t.id) && upcoming(it) }.minByOrNull { it.startMs }
            Row(
                Modifier.fillMaxWidth().focusFrame(RoundedCornerShape(16.dp)).clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceContainer)
                    .clickable { onClub(ClubRef(t.leagueSlug, t.id, t.name, t.logo)) }.padding(14.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                TeamLogo(t.logo, t.name, 46.dp)
                Column(Modifier.weight(1f)) {
                    Text(t.name, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                    Text(
                        next?.let { m -> val opp = if (m.homeId == t.id) m.away else m.home; "التالية: $opp · " + (if (m.state == "in") "جارية الآن" else matchWhen(m.startMs)) } ?: "ما فيه مباراة قريبة",
                        fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text("›", fontSize = 22.sp, color = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

/** A club's page: its crest big and faint over its colour, numbers, next match, last results and its place in the table. */
@Composable
private fun ClubDialog(ref: ClubRef, favTeams: Set<String>, matches: List<LiveMatch>, onOpenMatch: (LiveMatch) -> Unit, onOpenDetails: (LiveMatch) -> Unit, onOpenClub: (String, String, String, String?) -> Unit, onLeague: (String) -> Unit = {}, onClose: () -> Unit) {
    var color by remember { mutableStateOf(Color(0xFF3A3028)) }
    var games by remember { mutableStateOf<List<LiveMatch>>(emptyList()) }
    var table by remember { mutableStateOf<List<StandingRow>>(emptyList()) }
    var squad by remember { mutableStateOf<List<com.alyoushw.watchhub.data.Player>>(emptyList()) }
    val container = appContainer()
    val isFav = "${ref.slug}:${ref.id}" in favTeams
    // The coach: from the club's latest line-up in the open feed (ESPN's list of coaches is historical).
    var coach by remember(ref) { mutableStateOf<String?>(null) }
    var coachId by remember(ref) { mutableStateOf<Long?>(null) }
    // Everything at once (not one after the other), so the page fills quickly.
    LaunchedEffect(ref) {
        coroutineScope {
            launch { runCatching { ScoresApi.teams(ref.slug) }.getOrNull()?.firstOrNull { it.id == ref.id }?.colorHex?.let { c -> runCatching { color = Color(android.graphics.Color.parseColor(c)) } } }
            launch {
                games = runCatching { ScoresApi.teamMatches(ref.slug, ref.id) }.getOrDefault(emptyList())
                val lastGame = games.filter { it.state == "post" }.maxByOrNull { it.startMs } ?: return@launch
                val tid = runCatching { com.alyoushw.watchhub.data.TifoApi.find(lastGame) }.getOrNull() ?: return@launch
                val t = runCatching { com.alyoushw.watchhub.data.TifoApi.match(tid, false) }.getOrNull() ?: return@launch
                val l = if (lastGame.homeId == ref.id) t.home else t.away
                coach = l?.coach?.takeIf { it.isNotBlank() }; coachId = l?.coachId
            }
            launch { table = runCatching { ScoresApi.standings(ref.slug) }.getOrDefault(emptyList()) }
            launch { squad = runCatching { ScoresApi.roster(ref.slug, ref.id) }.getOrDefault(emptyList()) }
        }
    }
    val row = table.firstOrNull { it.teamId == ref.id }
    val all = (games + matches.filter { it.homeId == ref.id || it.awayId == ref.id }).distinctBy { it.leagueSlug + it.id }
    val next = all.filter { upcoming(it) }.minByOrNull { it.startMs }
    val last = all.filter { it.state == "post" }.sortedByDescending { it.startMs }.take(5)

    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize().steeringKeys(), color = MaterialTheme.colorScheme.background) {
            val clubListState = androidx.compose.foundation.lazy.rememberLazyListState()
            LazyColumn(Modifier.fillMaxSize().tvScrollAssist(clubListState), state = clubListState, contentPadding = PaddingValues(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                item {
                    // (as tall as before on a phone; on a short window it never takes more than about a third of it)
                    Box(Modifier.fillMaxWidth().height(minOf(280, (rememberWindowInfo().heightDp * 0.42f).toInt().coerceAtLeast(200)).dp).background(Brush.verticalGradient(listOf(color, MaterialTheme.colorScheme.background)))) {
                        // The crest again, huge and faint, as the background.
                        Box(Modifier.align(Alignment.CenterStart).padding(start = 0.dp).alpha(0.13f)) { TeamLogo(ref.logo, ref.name, 300.dp) }
                        Row(Modifier.fillMaxWidth().statusBarsPaddingCompat().padding(16.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                            TextButton(modifier = Modifier.focusFrame(), onClick = onClose) { Text("‹ رجوع", color = Color.White) }
                            TextButton(modifier = Modifier.focusFrame(), onClick = {
                                val key = "${ref.slug}:${ref.id}"
                                val s = container.settings
                                s.setMatchPrefs(s.matchLeagues.value, if (isFav) s.matchTeams.value - key else s.matchTeams.value + key)
                            }) { Text(if (isFav) "★ في مفضلتي" else "☆ أضف لمفضلتي", color = Color(0xFFE8A53A)) }
                        }
                        Row(Modifier.align(Alignment.BottomStart).padding(20.dp), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            TeamLogo(ref.logo, ref.name, 96.dp)
                            Column {
                                Text(ref.name, fontSize = 30.sp, fontWeight = FontWeight.Bold, color = Color.White)
                                Row(Modifier.focusFrame(RoundedCornerShape(10.dp)).clickable { onLeague(ref.slug) }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    ScoresApi.leagueLogos[ref.slug]?.let { TeamLogo(it, "", 22.dp) }
                                    Text(ScoresApi.league(ref.slug)?.name.orEmpty() + (row?.let { " · المركز ${it.pos}" } ?: ""), fontSize = 14.sp, color = Color(0xFFE6DFD3))
                                }
                            }
                        }
                    }
                }
                row?.let { r ->
                    item {
                        Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            listOf("نقطة" to r.points, "فوز" to r.won, "تعادل" to r.drawn, "خسارة" to r.lost).forEach { (t, v) ->
                                Column(Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surfaceContainer).padding(vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text("$v", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = if (t == "نقطة") MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                                    Text(t, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
                next?.let { m ->
                    item {
                        Column(Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(MaterialTheme.colorScheme.surfaceContainer).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text("المباراة القادمة", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                            Text(m.league + " · " + (if (m.state == "in") "جارية الآن" else matchWhen(m.startMs)), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceEvenly) {
                                Column(Modifier.focusFrame(RoundedCornerShape(14.dp)).clickable { onOpenClub(m.leagueSlug, m.homeId, m.home, m.homeLogo) }, horizontalAlignment = Alignment.CenterHorizontally) { TeamLogo(m.homeLogo, m.home, 52.dp); Text(m.home, fontSize = 14.sp) }
                                Text(if (m.state == "pre") "VS" else "${m.homeScore} - ${m.awayScore}", fontSize = 22.sp, fontWeight = FontWeight.Bold)
                                Column(Modifier.focusFrame(RoundedCornerShape(14.dp)).clickable { onOpenClub(m.leagueSlug, m.awayId, m.away, m.awayLogo) }, horizontalAlignment = Alignment.CenterHorizontally) { TeamLogo(m.awayLogo, m.away, 52.dp); Text(m.away, fontSize = 14.sp) }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Button(modifier = Modifier.weight(1f).focusFrame(), onClick = { onOpenMatch(m) }) { Text("المصادر") }
                                androidx.compose.material3.OutlinedButton(modifier = Modifier.weight(1f).focusFrame(), onClick = { onOpenDetails(m) }) { Text("تفاصيل المباراة") }
                            }
                        }
                    }
                }
                if (last.isNotEmpty()) {
                    item {
                        Column(Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.surfaceContainer)) {
                            Text("آخر النتائج", Modifier.padding(14.dp), fontWeight = FontWeight.Bold, fontSize = 17.sp)
                            last.forEach { m ->
                                val mineHome = m.homeId == ref.id
                                val a = m.homeScore.toIntOrNull() ?: 0; val b = m.awayScore.toIntOrNull() ?: 0
                                val my = if (mineHome) a else b; val their = if (mineHome) b else a
                                val (tag, c) = when { my > their -> "ف" to Color(0xFF2F9E6B); my < their -> "خ" to Color(0xFFD04A4F); else -> "ت" to Color(0xFF7B7368) }
                                Row(Modifier.fillMaxWidth().focusFrame(RoundedCornerShape(10.dp)).clickable { onOpenDetails(m) }.padding(horizontal = 14.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Box(Modifier.size(28.dp).clip(RoundedCornerShape(8.dp)).background(c), contentAlignment = Alignment.Center) { Text(tag, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp) }
                                    TeamLogo(if (mineHome) m.awayLogo else m.homeLogo, "", 24.dp)
                                    Text(if (mineHome) m.away else m.home, Modifier.weight(1f).focusFrame(RoundedCornerShape(8.dp)).clickable { if (mineHome) onOpenClub(m.leagueSlug, m.awayId, m.away, m.awayLogo) else onOpenClub(m.leagueSlug, m.homeId, m.home, m.homeLogo) }, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text("${m.homeScore} - ${m.awayScore}", fontWeight = FontWeight.Bold)
                                    Text(dateText(m.startMs), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
                if (row != null) {
                    item {
                        val i = table.indexOfFirst { it.teamId == ref.id }
                        val near = table.subList((i - 1).coerceAtLeast(0), (i + 2).coerceAtMost(table.size))
                        Column(Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.surfaceContainer)) {
                            Text("موقعه في الدوري", Modifier.padding(14.dp), fontWeight = FontWeight.Bold, fontSize = 17.sp)
                            near.forEach { r ->
                                Row(Modifier.fillMaxWidth().background(if (r.teamId == ref.id) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f) else Color.Transparent).clickable { onOpenClub(ref.slug, r.teamId, r.team, r.logo) }.padding(horizontal = 14.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Text("${r.pos}", Modifier.width(22.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    TeamLogo(r.logo, r.team, 24.dp)
                                    Text(r.team, Modifier.weight(1f), fontWeight = if (r.teamId == ref.id) FontWeight.Bold else FontWeight.Normal)
                                    Text("${r.points}", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                                }
                            }
                        }
                    }
                }
                coach?.let { c ->
                    item {
                        // The coach opens his own page (photo, career, every club he coached).
                        Row(
                            Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.surfaceContainer)
                                .focusFrame(RoundedCornerShape(18.dp)).clickable { com.alyoushw.watchhub.data.PlayerInfo.show(com.alyoushw.watchhub.data.PlayerInfo.Ref(c, coachId, null, ref.slug, coach = true)) }.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            PlayerAvatar(c, coachId, 44.dp, clickable = false)
                            Column(Modifier.weight(1f)) {
                                Text("المدرب", fontSize = 13.sp, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                                Text(playerName(c), fontSize = 16.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
                if (squad.isNotEmpty()) {
                    val groups = listOf("Goalkeeper" to "حراس المرمى", "Defender" to "المدافعون", "Midfielder" to "لاعبو الوسط", "Forward" to "المهاجمون")
                    groups.forEach { (en, ar) ->
                        val list = squad.filter { it.position == en }.sortedBy { it.number.toIntOrNull() ?: 99 }
                        if (list.isNotEmpty()) item {
                            Column(Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.surfaceContainer)) {
                                Text("$ar (${list.size})", Modifier.padding(14.dp), fontWeight = FontWeight.Bold, fontSize = 16.sp, color = MaterialTheme.colorScheme.primary)
                                list.forEach { p ->
                                    Row(
                                        Modifier.fillMaxWidth().focusFrame(RoundedCornerShape(10.dp)).clickable { com.alyoushw.watchhub.data.PlayerInfo.show(com.alyoushw.watchhub.data.PlayerInfo.Ref(p.name, null, p.id, ref.slug)) }
                                            .padding(horizontal = 14.dp, vertical = 7.dp),
                                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        Text(p.number, Modifier.width(28.dp), fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                                        PlayerAvatar(p.name, null, 36.dp, ref.slug, clickable = false)
                                        Text(playerName(p.name), Modifier.weight(1f), fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(listOf(com.alyoushw.watchhub.data.PlayerInfo.countryArabic(p.country), p.age.takeIf { it.isNotBlank() }?.let { "$it سنة" }).filterNotNull().filter { it.isNotBlank() }.joinToString(" · "), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Modifier.statusBarsPaddingCompat(): Modifier = this.padding(top = 8.dp)


/** A competition's page: its matches around today (live first), its table and its top scorers; every club and match opens. */
@Composable
private fun LeagueDialog(
    slug: String, favLeagues: Set<String>, favTeams: Set<String>, favIds: Set<String>, matches: List<LiveMatch>,
    onClub: (ClubRef) -> Unit, onOpenDetails: (LiveMatch) -> Unit, onSources: (LiveMatch) -> Unit, marks: Set<String> = emptySet(),
    onSwitch: ((String) -> Unit)? = null, onClose: () -> Unit,
) {
    // The league's own page (table, matches, players, transfers, team of the round) where the open feed covers it.
    TifoApi.compOf[slug]?.let { comp ->
        val st = appContainer().settings
        LeaguePage(slug, comp, slug in favLeagues, onFollow = {
            st.setMatchPrefs(if (slug in st.matchLeagues.value) st.matchLeagues.value - slug else st.matchLeagues.value + slug, st.matchTeams.value)
        }, matches, onClub, onOpenDetails, onClose, marks, onSwitch)
        return
    }
    var board by remember(slug) { mutableStateOf(matches.filter { it.leagueSlug == slug }) }
    LaunchedEffect(slug) {
        val l = ScoresApi.league(slug)
        if (l != null) runCatching { ScoresApi.fetchMonths(7, listOf(l)) }.getOrNull()?.let { list -> board = list.filter { it.leagueSlug == slug } }
    }
    val now = System.currentTimeMillis()
    val live = board.filter { it.state == "in" }
    val next = board.filter { it.state == "pre" && it.startMs >= now - 3 * 3600_000L }.sortedBy { it.startMs }.take(8)
    val last = board.filter { it.state == "post" }.sortedByDescending { it.startMs }.take(8)
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize().steeringKeys(), color = MaterialTheme.colorScheme.background) {
            val oldLeagueState = androidx.compose.foundation.lazy.rememberLazyListState()
            LazyColumn(Modifier.fillMaxSize().tvScrollAssist(oldLeagueState), state = oldLeagueState, contentPadding = PaddingValues(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item {
                    val st = appContainer().settings
                    LeagueBanner(slug, ScoresApi.league(slug)?.name ?: board.firstOrNull()?.league.orEmpty(), "", slug in favLeagues, {
                        st.setMatchPrefs(if (slug in st.matchLeagues.value) st.matchLeagues.value - slug else st.matchLeagues.value + slug, st.matchTeams.value)
                    }, onClose)
                }
                listOf("مباشر الآن" to live, "المباريات القادمة" to next, "آخر النتائج" to last).forEach { (title, rows) ->
                    if (rows.isNotEmpty()) item(key = "lp-$title") {
                        Column(Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.surfaceContainer)) {
                            Text(title, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp))
                            rows.forEach { m ->
                                Text(matchWhen(m.startMs), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 14.dp))
                                MatchRow(m, favIds, onDetails = { onOpenDetails(m) }, onSources = { onSources(m) }, onClub = { s, id, name, logo -> onClub(ClubRef(s, id, name, logo)) })
                            }
                        }
                    }
                }
                item(key = "lp-table") { StandingsPane(favLeagues, favTeams, favIds, fixed = slug, onClub = onClub) }
            }
        }
    }
}

/**
 * Draws the match, club, league and sources pages on top of whatever screen the app is on, and opens the match a widget or a
 * reminder asked for: the request is resolved here (the loaded list, then the match's own league, then the match itself),
 * so it never depends on the matches tab being open, and the page appears directly. A match that cannot be found says so.
 */
@Composable
internal fun MatchOverlaysHost() {
    val container = appContainer()
    val ov = container.matchOverlays
    val favLeagues by container.settings.matchLeagues.collectAsStateWithLifecycle()
    val favTeams by container.settings.matchTeams.collectAsStateWithLifecycle()
    val favIds = remember(favTeams) { favTeams.map { it.substringAfter(':') }.toSet() }
    val uiContext = androidx.compose.ui.platform.LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val all = MatchesMemo.list.orEmpty()
    // A club tapped anywhere opens its page; a club met in a cup is shown under its own league (table, squad).
    val openClub: (String, String, String, String?) -> Unit = { slug, id, name, logo ->
        scope.launch { ov.club = ClubRef(runCatching { ScoresApi.homeSlug(id, slug) }.getOrDefault(slug), id, name, logo) }
    }
    // A club / national team tapped on a player's page opens its page here.
    val clubReq by com.alyoushw.watchhub.data.PlayerInfo.openClub.collectAsStateWithLifecycle()
    LaunchedEffect(clubReq) {
        val c = clubReq ?: return@LaunchedEffect
        // Closed first, so the page opens anew on top (even when that club's page was open underneath).
        ov.club = null
        delay(60)
        ov.club = ClubRef(c.slug, c.id, c.name, c.logo)
        com.alyoushw.watchhub.data.PlayerInfo.openClub.value = null
    }
    // A match asked for from outside (the widget, a reminder).
    val request by container.openMatch.collectAsStateWithLifecycle()
    LaunchedEffect(request) {
        val req = request ?: return@LaunchedEffect
        container.openMatch.value = null
        // «L:slug» (the widget's league table): open that league's page.
        if (req.startsWith("L:")) { ov.leaguePage = req.removePrefix("L:"); return@LaunchedEffect }
        val (slug, id) = com.alyoushw.watchhub.data.MatchLinks.split(req) ?: return@LaunchedEffect
        android.util.Log.d("WatchHubLink", "open match $slug/$id")
        var hit = MatchesMemo.list?.firstOrNull { it.id == id }
        if (hit == null) hit = ScoresApi.league(slug)?.let { l -> runCatching { ScoresApi.fetchMonths(3, listOf(l)) }.getOrNull() }?.firstOrNull { it.id == id }
        if (hit == null) hit = runCatching { ScoresApi.matchById(slug, id) }.getOrNull()
        // Never ignored silently: say so when it cannot be found.
        if (hit == null) android.widget.Toast.makeText(uiContext, "ما قدرنا نفتح هذي المباراة، جرّب من القائمة", android.widget.Toast.LENGTH_LONG).show()
        else { ov.club = null; ov.leaguePage = null; ov.detailMatch = hit }
    }
    ov.openMatch?.let { MatchSourcesDialog(it) { ov.openMatch = null } }
    ov.detailMatch?.let { m -> MatchDetailsDialog(m, onSources = { ov.openMatch = m }, onClub = openClub, onLeague = { ov.leaguePage = it; ov.leagueMarks = setOf(m.homeEn, m.awayEn) }) { ov.detailMatch = null } }
    ov.club?.let { ClubDialog(it, favTeams, all, onOpenMatch = { m -> ov.openMatch = m }, onOpenDetails = { m -> ov.detailMatch = m }, onOpenClub = openClub, onLeague = { s -> ov.leaguePage = s }) {
        ov.club = null
        // Opened from a player's page: Back returns to that player.
        com.alyoushw.watchhub.data.PlayerInfo.back?.let { com.alyoushw.watchhub.data.PlayerInfo.back = null; com.alyoushw.watchhub.data.PlayerInfo.show(it) }
    } }
    ov.leaguePage?.let { s -> LeagueDialog(s, favLeagues, favTeams, favIds, all, onClub = { ov.club = it }, onOpenDetails = { m -> ov.detailMatch = m }, onSources = { m -> ov.openMatch = m }, marks = ov.leagueMarks,
        onSwitch = { ns -> MatchesMemo.setLastLeague(uiContext, ns); ov.leaguePage = ns }) {
        ov.leaguePage = null; ov.leagueMarks = emptySet()
    } }
}
