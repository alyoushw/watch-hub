package com.alyoushw.watchhub.ui

import androidx.compose.foundation.background
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.alyoushw.watchhub.data.LeagueInfo
import com.alyoushw.watchhub.data.LiveMatch
import com.alyoushw.watchhub.data.ScoresApi
import java.time.Instant
import androidx.compose.runtime.mutableStateOf
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.launch
import java.time.ZoneId

/**
 * The «football day»: it ends at 6 in the morning, not at midnight, so a match that started in the evening (and one still being played
 * after midnight) stays in «اليوم» until the night is over. A match being played now is always today's.
 */
internal fun footballDay(ms: Long): java.time.LocalDate = Instant.ofEpochMilli(ms - 6 * 3600_000L).atZone(ZoneId.systemDefault()).toLocalDate()
internal fun isToday(m: LiveMatch): Boolean = m.state == "in" || footballDay(m.startMs) == footballDay(System.currentTimeMillis())

private val HUB_TABS = listOf("اليوم", "التقويم", "فريقي", "الترتيب", "البطولات", "الأهداف")

/**
 * The sports section as designed: a sports banner (so it is clear you are in المباريات), the tabs in one framed bar whose
 * gold marker slides to the chosen tab, then the tab's page. Every tournament, team, player and match stays clickable.
 */
@Composable
fun SportsHub(onOpenMatchSettings: () -> Unit) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val dayNow = footballDay(System.currentTimeMillis())
    val monthNow by monthMatches(java.time.YearMonth.from(dayNow))
    // Just after midnight on the 1st, the football day is still last month's last day: its matches are read too.
    val monthToday by monthMatches(java.time.YearMonth.now())
    val month = (monthNow + if (java.time.YearMonth.now() != java.time.YearMonth.from(dayNow)) monthToday else emptyList()).distinctBy { "${it.leagueSlug}|${it.id}" }
    val zone = ZoneId.systemDefault()
    val todays = month.dedupeMatches().filter(::isToday)
    val live = todays.count { it.state == "in" }
    // Today's matches (your clubs and competitions first) are read ahead in the background: events and goals, channels
    // and commentators, the open feed's match file. Opening a match then shows them at once instead of fetching them then.
    val warmContainer = appContainer()
    val warmIds = todays.joinToString(",") { it.id }
    androidx.compose.runtime.LaunchedEffect(warmIds) {
        if (todays.isEmpty()) return@LaunchedEffect
        val favT = warmContainer.settings.matchTeams.value.map { it.substringAfter(':') }.toSet()
        val favL = warmContainer.settings.matchLeagues.value
        val order = todays.sortedWith(compareByDescending<LiveMatch> { it.homeId in favT || it.awayId in favT }
            .thenByDescending { it.leagueSlug in favL }.thenByDescending { it.state == "in" }).take(20)
        val gate = kotlinx.coroutines.sync.Semaphore(3)
        kotlinx.coroutines.coroutineScope {
            order.forEach { m ->
                launch {
                    gate.withPermit {
                        runCatching { ScoresApi.details(m.leagueSlug, m.id, m.homeId, m.state == "post") }
                        runCatching { com.alyoushw.watchhub.data.MatchTv.channels(m) }
                        runCatching { com.alyoushw.watchhub.data.TifoApi.find(m)?.let { com.alyoushw.watchhub.data.TifoApi.match(it, m.state == "in") } }
                    }
                }
            }
        }
    }
    Column(Modifier.fillMaxSize()) {
        SportsBanner(tab, todays.size, live, onOpenMatchSettings)
        FramedTabs(HUB_TABS, tab) { tab = it }
        Spacer(Modifier.height(WhDimens.sm))
        when (tab) {
            0 -> TodayTab(month)
            1 -> CalendarTab()
            2 -> MatchesScreen(onOpenMatchSettings = onOpenMatchSettings, initialSub = 2, showStrip = false)
            3 -> StandingsPickTab()
            4 -> TournamentsTab()
            5 -> SportsVideosTab()
        }
    }
}

/** A pitch-green banner: the section's name and what is on now. */
@Composable
private fun SportsBanner(tab: Int, matchesToday: Int, live: Int, onEdit: () -> Unit) {
    val shape = RoundedCornerShape(20.dp)
    val sub = when (tab) {
        0 -> if (matchesToday > 0) "$matchesToday مباراة اليوم" else "لا مباريات اليوم في بطولاتك"
        1 -> "التقويم · كل أيام الشهر"
        2 -> "فرقك المفضلة"
        3 -> "ترتيب بطولاتك المفضلة"
        4 -> "كل البطولات"
        else -> "أهداف وملخصات آخر ٣٠ يوم"
    }
    Box(
        Modifier.fillMaxWidth().padding(horizontal = WhDimens.gutter).height(120.dp).clip(shape)
            .background(androidx.compose.ui.graphics.Brush.linearGradient(listOf(Color(0xFF0B3D20), Color(0xFF0F6A35), Color(0xFF0B4A27)))),
    ) {
        // pitch markings: centre line and circle
        androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
            val line = Color.White.copy(alpha = 0.14f)
            drawLine(line, androidx.compose.ui.geometry.Offset(size.width / 2, 0f), androidx.compose.ui.geometry.Offset(size.width / 2, size.height), strokeWidth = 3f)
            drawCircle(line, radius = size.height * 0.28f, center = androidx.compose.ui.geometry.Offset(size.width / 2, size.height / 2), style = androidx.compose.ui.graphics.drawscope.Stroke(3f))
        }
        Column(Modifier.align(Alignment.CenterStart).padding(start = 20.dp, end = 96.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("المباريات", fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, color = Color.White)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(sub, fontSize = 13.sp, color = Color.White.copy(alpha = 0.85f))
            if (tab == 0 && live > 0) Row(
                Modifier.clip(RoundedCornerShape(12.dp)).background(Color.Black.copy(alpha = 0.35f)).padding(horizontal = 10.dp, vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(Modifier.size(7.dp).clip(CircleShape).background(Color(0xFFFF4D4D)))
                Text("$live مباشر الآن", fontSize = 12.sp, color = Color.White)
            }
            }
        }
        Icon(WhIcons.Sports, contentDescription = null, tint = Color.White.copy(alpha = 0.22f), modifier = Modifier.align(Alignment.BottomEnd).padding(end = 18.dp, bottom = 10.dp).size(44.dp))
        // ⚙ تعديل المفضلة: the clubs, competitions, reminders and widget settings («مبارياتي»).
        Row(
            Modifier.align(Alignment.TopEnd).padding(10.dp).focusFrame(RoundedCornerShape(50)).clip(RoundedCornerShape(50))
                .background(Color.Black.copy(alpha = 0.35f)).clickable(onClick = onEdit).padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text("⚙", fontSize = 13.sp, color = Color.White)
            Text("تعديل المفضلة", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color.White)
        }
    }
}

/** Tabs in one rounded frame; the chosen tab fills gold with a short animation. Scrolls when there are many. */
@Composable
internal fun FramedTabs(labels: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    val frame = RoundedCornerShape(22.dp)
    val scroll = androidx.compose.foundation.rememberScrollState()
    Row(
        Modifier.fillMaxWidth().padding(horizontal = WhDimens.gutter, vertical = WhDimens.sm).clip(frame)
            .background(MaterialTheme.colorScheme.surfaceContainer).border(1.dp, MaterialTheme.colorScheme.outlineVariant, frame)
            .horizontalScroll(scroll).padding(5.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        labels.forEachIndexed { i, label ->
            val on = i == selected
            val bg by androidx.compose.animation.animateColorAsState(if (on) Gold else Color.Transparent, androidx.compose.animation.core.tween(250), label = "tabBg")
            val fg by androidx.compose.animation.animateColorAsState(if (on) Color(0xFF1C1206) else MaterialTheme.colorScheme.onSurface, androidx.compose.animation.core.tween(250), label = "tabFg")
            Box(
                Modifier.height(40.dp).focusFrame(RoundedCornerShape(17.dp)).clip(RoundedCornerShape(17.dp)).background(bg)
                    .clickable { onSelect(i) }.padding(horizontal = 18.dp),
                contentAlignment = Alignment.Center,
            ) { Text(label, fontSize = 14.sp, fontWeight = if (on) FontWeight.ExtraBold else FontWeight.Medium, color = fg, maxLines = 1) }
        }
    }
}

/** Finished matches that really have goal clips or a summary (asked from the match feed, newest first, a few at a time). */
@Composable
private fun matchesWithClips(candidates: List<LiveMatch>, limit: Int): List<LiveMatch> {
    val bad = setOf("POSTPONED", "CANCELED", "CANCELLED", "ABANDONED", "SUSPENDED")
    val pool = remember(candidates) {
        candidates.filter { it.state == "post" && bad.none { b -> it.statusName.contains(b) } }.sortedByDescending { it.startMs }.take(limit * 4)
    }
    var found by remember(pool) { mutableStateOf<List<LiveMatch>>(emptyList()) }
    androidx.compose.runtime.LaunchedEffect(pool) {
        val gate = kotlinx.coroutines.sync.Semaphore(4)
        val ok = java.util.concurrent.ConcurrentHashMap<String, LiveMatch>()
        kotlinx.coroutines.coroutineScope {
            pool.forEach { m ->
                launch {
                    gate.withPermit {
                        if (ok.size >= limit) return@withPermit
                        val key = "${m.leagueSlug}|${m.id}"
                        val has = com.alyoushw.watchhub.data.MatchVideoStore.known(key).isNotEmpty() ||
                            runCatching { ScoresApi.details(m.leagueSlug, m.id, m.homeId, true)?.videos.orEmpty().isNotEmpty() }.getOrDefault(false)
                        if (has) { ok[key] = m; found = ok.values.sortedByDescending { it.startMs }.take(limit) }
                    }
                }
            }
        }
    }
    return found
}

/** اليوم: live now, then today's matches by competition, then the newest goals and summaries. */
@Composable
private fun TodayTab(month: List<LiveMatch>) {
    val container = appContainer()
    val ov = container.matchOverlays
    val favLeagues by container.settings.matchLeagues.collectAsStateWithLifecycle()
    val favTeams by container.settings.matchTeams.collectAsStateWithLifecycle()
    val favIds = remember(favTeams) { favTeams.map { it.substringAfter(':') }.toSet() }
    val zone = ZoneId.systemDefault()
    val all = month.dedupeMatches()
    val todays = all.filter(::isToday)
        .sortedWith(compareByDescending<LiveMatch> { it.leagueSlug in favLeagues || it.homeId in favIds || it.awayId in favIds }.thenBy { it.startMs })
    val live = todays.filter { it.state == "in" }
    val recent = matchesWithClips(all.filter { it.startMs > System.currentTimeMillis() - 30L * 24 * 3600_000 }, 8)
    val list = rememberLazyListState()
    LazyColumn(Modifier.fillMaxSize().tvScrollAssist(list), state = list, contentPadding = PaddingValues(bottom = WhDimens.xl), verticalArrangement = Arrangement.spacedBy(WhDimens.md)) {
        if (live.isNotEmpty()) {
            item(key = "h-live") { SectionHeader("مباشر الآن") }
            item(key = "live") {
                LazyRow(contentPadding = PaddingValues(horizontal = WhDimens.gutter), horizontalArrangement = Arrangement.spacedBy(WhDimens.md)) {
                    items(live, key = { "${it.leagueSlug}|${it.id}" }) { m ->
                        Column(
                            Modifier.width(260.dp).focusFrame(RoundedCornerShape(16.dp)).clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceContainer)
                                .clickable { ov.detailMatch = m }.padding(WhDimens.md),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(m.league, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                LiveClock(m, Color(0xFFFF5252), 12.sp)
                            }
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    TeamLogo(m.homeLogo, m.home, 32.dp); Text(m.home, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                Text("${m.homeScore} - ${m.awayScore}", fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
                                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    TeamLogo(m.awayLogo, m.away, 32.dp); Text(m.away, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            }
        }
        item(key = "h-today") { SectionHeader("اليوم") }
        if (todays.isEmpty()) item(key = "none") { StateBox("جاري تحميل مباريات اليوم… أو ما فيه مباريات اليوم") }
        val mineToday = todays.filter { it.homeId in favIds || it.awayId in favIds }
        if (mineToday.isNotEmpty()) {
            item(key = "l-mine") { Text("أنديتي المفضلة", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = Gold, modifier = Modifier.padding(horizontal = WhDimens.gutter)) }
            items(mineToday, key = { "mine|${it.leagueSlug}|${it.id}" }) { m -> ScoreRow(m) { ov.detailMatch = m } }
        }
        (todays - mineToday.toSet()).sortedWith(compareByDescending<LiveMatch> { it.leagueSlug in favLeagues }.thenBy { it.startMs }).groupBy { it.league }.forEach { (league, ms) ->
            item(key = "l-$league") { Text(league, fontWeight = FontWeight.Bold, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = WhDimens.gutter)) }
            items(ms, key = { "${it.leagueSlug}|${it.id}" }) { m -> ScoreRow(m) { ov.detailMatch = m } }
        }
        if (recent.isNotEmpty()) {
            item(key = "h-vid") { SectionHeader("أحدث الأهداف والملخصات") }
            item(key = "vid") {
                LazyRow(contentPadding = PaddingValues(horizontal = WhDimens.gutter), horizontalArrangement = Arrangement.spacedBy(WhDimens.md)) {
                    items(recent, key = { "${it.leagueSlug}|${it.id}" }) { m ->
                        Column(Modifier.width(220.dp).focusFrame(RoundedCornerShape(14.dp)).clip(RoundedCornerShape(14.dp)).clickable { ov.detailTab = 3; ov.detailMatch = m }, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Box(Modifier.fillMaxWidth().height(118.dp).clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surfaceContainer), contentAlignment = Alignment.Center) {
                                Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                                    TeamLogo(m.homeLogo, m.home, 44.dp)
                                    Text("${m.homeScore} - ${m.awayScore}", fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
                                    TeamLogo(m.awayLogo, m.away, 44.dp)
                                }
                                Box(Modifier.align(Alignment.BottomStart).padding(8.dp).size(30.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.55f)), contentAlignment = Alignment.Center) {
                                    Icon(WhIcons.Movie, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                                }
                            }
                            Text("${m.home} × ${m.away}", fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(m.league, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                        }
                    }
                }
            }
        }
    }
}

/** الترتيب: pick a competition; its page opens on the table (then matches, scorers, transfers). */
@Composable
private fun StandingsPickTab() {
    val container = appContainer()
    val ov = container.matchOverlays
    val favLeagues by container.settings.matchLeagues.collectAsStateWithLifecycle()
    val favTeams by container.settings.matchTeams.collectAsStateWithLifecycle()
    // Only your competitions (chosen ones and your clubs' leagues); every competition stays in «البطولات».
    val mine = remember(favLeagues, favTeams) { favLeagues + favTeams.map { it.substringBefore(':') } }
    val shown = ScoresApi.catalog.filter { it.slug in mine }
    val list = rememberLazyListState()
    LazyColumn(Modifier.fillMaxSize().tvScrollAssist(list), state = list, contentPadding = PaddingValues(bottom = WhDimens.xl), verticalArrangement = Arrangement.spacedBy(WhDimens.sm)) {
        item { SectionHeader("بطولاتك المفضلة") }
        if (shown.isEmpty()) item { StateBox("ما اخترت بطولات مفضلة بعد. اضغط «تعديل المفضلة» فوق، أو شوف كل البطولات في تبويب «البطولات».") }
        items(shown, key = { it.slug }) { t ->
            val logo = ScoresApi.leagueLogos[t.slug]
            Row(
                Modifier.fillMaxWidth().padding(horizontal = WhDimens.gutter).focusFrame(RoundedCornerShape(WhDimens.rCard)).clip(RoundedCornerShape(WhDimens.rCard))
                    .background(MaterialTheme.colorScheme.surfaceContainer).clickable { ov.leaguePage = t.slug }.padding(horizontal = WhDimens.md, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(WhDimens.md),
            ) {
                Box(Modifier.size(32.dp), contentAlignment = Alignment.Center) {
                    if (logo != null) coil.compose.AsyncImage(model = logo, contentDescription = null, modifier = Modifier.fillMaxSize())
                    else Icon(WhIcons.Trophy, contentDescription = null, tint = Gold, modifier = Modifier.size(24.dp))
                }
                Text(t.name, fontSize = 15.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                Icon(WhIcons.ChevronEnd, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(WhDimens.iconSm))
            }
        }
    }
}

/** Every league and cup; each opens the existing full tournament page (table, scorers, transfers, videos). */
@Composable
private fun TournamentsTab() {
    val container = appContainer()
    val ov = container.matchOverlays
    val favLeagues by container.settings.matchLeagues.collectAsStateWithLifecycle()
    val grid = rememberLazyGridState()
    LazyVerticalGrid(
        columns = GridCells.Adaptive(if (isTv()) 220.dp else 160.dp),
        modifier = Modifier.fillMaxSize().tvScrollAssist(grid),
        state = grid,
        contentPadding = PaddingValues(WhDimens.gutter),
        horizontalArrangement = Arrangement.spacedBy(WhDimens.sm),
        verticalArrangement = Arrangement.spacedBy(WhDimens.sm),
    ) {
        ScoresApi.Group.values().forEach { g ->
            item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }, key = "h-${g.name}") { SectionHeader(g.label) }
            items(ScoresApi.catalog.filter { it.group == g }, key = { it.slug }) { t ->
                TournamentRow(t, favLeagues.contains(t.slug)) { ov.leaguePage = t.slug }
            }
        }
    }
}

@Composable
private fun TournamentRow(l: ScoresApi.Tournament, fav: Boolean, onClick: () -> Unit) {
    val logo = ScoresApi.leagueLogos[l.slug]
    val shape = RoundedCornerShape(WhDimens.rCard)
    // One neutral card for every tournament: logo on top, name centred below (2 lines), same height everywhere.
    Column(
        Modifier.fillMaxWidth().height(112.dp).focusFrame(shape).clip(shape).background(MaterialTheme.colorScheme.surfaceContainer)
            .clickable(onClick = onClick).padding(horizontal = WhDimens.sm, vertical = WhDimens.md),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
            if (logo != null) coil.compose.AsyncImage(model = logo, contentDescription = null, modifier = Modifier.fillMaxSize())
            else Icon(WhIcons.Trophy, contentDescription = null, tint = Gold, modifier = Modifier.size(32.dp))
        }
        Spacer(Modifier.height(8.dp))
        Text(l.name, fontSize = 13.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center, minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * Recent and live matches of your competitions; each opens the match page, where its individual goals
 * and full summary already play (internal player for direct links, YouTube app for YouTube summaries).
 */
@Composable
private fun SportsVideosTab() {
    val container = appContainer()
    val ov = container.matchOverlays
    val favLeagues by container.settings.matchLeagues.collectAsStateWithLifecycle()
    val favTeams by container.settings.matchTeams.collectAsStateWithLifecycle()
    val favIds = remember(favTeams) { favTeams.map { it.substringAfter(':') }.toSet() }
    val now = System.currentTimeMillis()
    val month by monthMatches(java.time.YearMonth.now())
    val prev by monthMatches(java.time.YearMonth.now().minusMonths(1))
    val recent = matchesWithClips((month + prev).dedupeMatches().filter { m -> m.startMs > now - 30L * 24 * 3600_000 }
        .sortedWith(compareByDescending<LiveMatch> { m -> m.leagueSlug in favLeagues || m.homeId in favIds || m.awayId in favIds }.thenByDescending { it.startMs }), 40)
    if (recent.isEmpty()) {
        StateBox("نبحث عن المباريات اللي لها أهداف أو ملخص في آخر ٣٠ يوم…")
        return
    }
    val list = rememberLazyListState()
    LazyColumn(
        Modifier.fillMaxSize().tvScrollAssist(list),
        state = list,
        contentPadding = PaddingValues(bottom = WhDimens.xl),
        verticalArrangement = Arrangement.spacedBy(WhDimens.sm),
    ) {
        item { SectionHeader("آخر ٣٠ يوم — اضغط المباراة لأهدافها وملخّصها") }
        items(recent, key = { "${it.leagueSlug}|${it.id}" }) { m -> VideoMatchRow(m) { ov.detailTab = 3; ov.detailMatch = m } }
    }
}

@Composable
private fun VideoMatchRow(m: LiveMatch, onOpen: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = WhDimens.gutter).focusFrame(RoundedCornerShape(WhDimens.rCard))
            .clip(RoundedCornerShape(WhDimens.rCard)).background(MaterialTheme.colorScheme.surfaceContainer).clickable(onClick = onOpen).padding(WhDimens.md),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(WhDimens.md),
    ) {
        Box(Modifier.size(40.dp).clip(CircleShape).background(Gold.copy(alpha = 0.15f)), contentAlignment = Alignment.Center) {
            Icon(WhIcons.Movie, contentDescription = null, tint = Gold, modifier = Modifier.size(WhDimens.iconMd))
        }
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(WhDimens.sm)) {
                TeamLogo(m.homeLogo, m.home, 22.dp)
                Text("${m.home} ${m.homeScore} - ${m.awayScore} ${m.away}", fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                TeamLogo(m.awayLogo, m.away, 22.dp)
            }
            Text(m.league + (if (m.state == "in") " • مباشر" else ""), fontSize = 11.sp, color = if (m.state == "in") Color(0xFFFF5252) else MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
        Icon(WhIcons.ChevronEnd, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(WhDimens.iconSm))
    }
}

/** One normalised key per real match (competition + day + both teams), so the same match from two feeds shows once. */
private fun List<LiveMatch>.dedupeMatches(): List<LiveMatch> {
    fun n(x: String) = x.lowercase().filter { it.isLetterOrDigit() }
    return distinctBy { m ->
        val day = Instant.ofEpochMilli(m.startMs).atZone(ZoneId.systemDefault()).toLocalDate()
        "${m.leagueSlug}|$day|${n(m.homeEn.ifBlank { m.home })}|${n(m.awayEn.ifBlank { m.away })}"
    }
}

/** A month of every competition, filling as each answers. */
@Composable
private fun monthMatches(ym: java.time.YearMonth): androidx.compose.runtime.State<List<LiveMatch>> {
    val st = remember(ym) { androidx.compose.runtime.mutableStateOf<List<LiveMatch>>(emptyList()) }
    androidx.compose.runtime.LaunchedEffect(ym) {
        // Read again every minute while a match is on or about to start (scores, minutes, kick-offs), else every ten minutes.
        while (true) {
            com.alyoushw.watchhub.AppVisible.waitShown()
            runCatching { ScoresApi.fetchMonthAll(ym.format(java.time.format.DateTimeFormatter.ofPattern("yyyyMM"))) { st.value = it } }
            val now = System.currentTimeMillis()
            val busy = st.value.any { it.state == "in" || (it.state == "pre" && it.startMs - now in -3_600_000L..15 * 60_000L) }
            kotlinx.coroutines.delay(if (busy) 60_000L else 10 * 60_000L)
        }
    }
    return st
}

/** A real month calendar: days with matches are ringed with a dot, today is gold; tap a day to see its matches by tournament. */
@Composable
private fun CalendarTab() {
    val ov = appContainer().matchOverlays
    val calFav = appContainer().settings
    val cTeamKeys by calFav.matchTeams.collectAsStateWithLifecycle()
    val cLeagues by calFav.matchLeagues.collectAsStateWithLifecycle()
    val cTeams = remember(cTeamKeys) { cTeamKeys.map { it.substringAfter(':') }.toSet() }
    val now = java.time.LocalDate.now()
    var ym by rememberSaveable { mutableIntStateOf(now.year * 12 + now.monthValue - 1) }
    val cur = java.time.YearMonth.of(ym / 12, ym % 12 + 1)
    var picked by rememberSaveable { mutableIntStateOf(now.dayOfMonth) }
    val matches by monthMatches(cur)
    val zone = ZoneId.systemDefault()
    val byDay = matches.dedupeMatches().groupBy { Instant.ofEpochMilli(it.startMs).atZone(zone).toLocalDate().dayOfMonth }
    val list = rememberLazyListState()
    val offset = (cur.atDay(1).dayOfWeek.value + 1) % 7 // week starts Saturday
    val weekdays = listOf("س", "ح", "ن", "ث", "ر", "خ", "ج")
    LazyColumn(Modifier.fillMaxSize().tvScrollAssist(list), state = list, contentPadding = PaddingValues(bottom = WhDimens.xl), verticalArrangement = Arrangement.spacedBy(WhDimens.sm)) {
        item(key = "nav") {
            Row(Modifier.fillMaxWidth().padding(horizontal = WhDimens.gutter), horizontalArrangement = Arrangement.spacedBy(WhDimens.sm), verticalAlignment = Alignment.CenterVertically) {
                WhChip("›", false) { ym -= 1; picked = 1 }
                Text(cur.format(java.time.format.DateTimeFormatter.ofPattern("MMMM yyyy", java.util.Locale("ar"))), fontWeight = FontWeight.Bold, fontSize = 16.sp, modifier = Modifier.weight(1f), textAlign = TextAlign.Center)
                WhChip("‹", false) { ym += 1; picked = 1 }
            }
        }
        item(key = "weekdays") {
            Row(Modifier.fillMaxWidth().padding(horizontal = WhDimens.gutter)) {
                weekdays.forEach { Text(it, Modifier.weight(1f), textAlign = TextAlign.Center, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }
        val cells = offset + cur.lengthOfMonth()
        val weeks = (cells + 6) / 7
        items(weeks, key = { "w$it" }) { w ->
            Row(Modifier.fillMaxWidth().padding(horizontal = WhDimens.gutter), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (c in 0 until 7) {
                    val day = w * 7 + c - offset + 1
                    if (day < 1 || day > cur.lengthOfMonth()) { Spacer(Modifier.weight(1f)); continue }
                    val has = byDay.containsKey(day)
                    val isToday = cur.atDay(day) == now
                    val sel = day == picked
                    val shape = RoundedCornerShape(12.dp)
                    Column(
                        Modifier.weight(1f).height(46.dp).focusFrame(shape).clip(shape)
                            .background(if (isToday || sel) Gold else MaterialTheme.colorScheme.surfaceContainer)
                            .then(if (has && !isToday && !sel) Modifier.border(1.dp, Gold.copy(alpha = 0.7f), shape) else Modifier)
                            .clickable { picked = day },
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
                    ) {
                        Text("$day", fontSize = 14.sp, fontWeight = if (has || isToday) FontWeight.Bold else FontWeight.Normal,
                            color = if (isToday || sel) Color(0xFF1C1206) else MaterialTheme.colorScheme.onSurface)
                        if (has) Box(Modifier.padding(top = 2.dp).size(5.dp).clip(CircleShape).background(if (isToday || sel) Color(0xFF1C1206) else Gold))
                    }
                }
            }
        }
        val dayMatches = byDay[picked].orEmpty().sortedBy { it.startMs }
        item(key = "dayTitle") { SectionHeader(cur.atDay(picked.coerceIn(1, cur.lengthOfMonth())).format(java.time.format.DateTimeFormatter.ofPattern("EEEE d MMMM", java.util.Locale("ar")))) }
        if (dayMatches.isEmpty()) item(key = "none") { StateBox(if (matches.isEmpty()) "جاري تحميل مباريات الشهر…" else "ما فيه مباريات في هذا اليوم") }
        val mineDay = dayMatches.filter { it.homeId in cTeams || it.awayId in cTeams }
        if (mineDay.isNotEmpty()) {
            item(key = "l-mine") { Text("أنديتي المفضلة", fontWeight = FontWeight.Bold, fontSize = 15.sp, color = Gold, modifier = Modifier.padding(horizontal = WhDimens.gutter)) }
            items(mineDay, key = { "mine|${it.leagueSlug}|${it.id}" }) { m -> ScoreRow(m) { ov.detailMatch = m } }
        }
        (dayMatches - mineDay.toSet()).sortedWith(compareByDescending<LiveMatch> { it.leagueSlug in cLeagues }.thenBy { it.startMs }).groupBy { it.league }.forEach { (league, ms) ->
            item(key = "l-$league") { Text(league, fontWeight = FontWeight.Bold, fontSize = 15.sp, modifier = Modifier.padding(horizontal = WhDimens.gutter)) }
            items(ms, key = { "${it.leagueSlug}|${it.id}" }) { m -> ScoreRow(m) { ov.detailMatch = m } }
        }
    }
}

/** Mockup row: home (right) · score or kick-off time (centre) · away (left). */
@Composable
private fun ScoreRow(m: LiveMatch, onOpen: () -> Unit) {
    val mid = if (m.state == "pre") java.time.format.DateTimeFormatter.ofPattern("h:mm a", java.util.Locale("ar")).format(Instant.ofEpochMilli(m.startMs).atZone(ZoneId.systemDefault()))
    else "${m.homeScore} - ${m.awayScore}"
    Row(
        Modifier.fillMaxWidth().padding(horizontal = WhDimens.gutter).focusFrame(RoundedCornerShape(WhDimens.rCard)).clip(RoundedCornerShape(WhDimens.rCard))
            .background(MaterialTheme.colorScheme.surfaceContainer).clickable(onClick = onOpen).padding(horizontal = WhDimens.md, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TeamLogo(m.homeLogo, m.home, 26.dp); Text(m.home, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(mid, fontWeight = FontWeight.ExtraBold, fontSize = 15.sp, color = if (m.state == "in") Color(0xFFFF5252) else MaterialTheme.colorScheme.onSurface)
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
            Text(m.away, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis); TeamLogo(m.awayLogo, m.away, 26.dp)
        }
    }
}
