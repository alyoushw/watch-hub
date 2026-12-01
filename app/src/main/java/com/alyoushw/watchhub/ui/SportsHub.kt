package com.alyoushw.watchhub.ui

import androidx.compose.foundation.background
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
import java.time.ZoneId

/**
 * The reorganised sports section: one hub with clear tabs — المباريات (the tested matches board
 * with its own standings and «فريقي»), البطولات (every league & cup, each opening the full
 * tournament page: table, fixtures, scorers, transfers, videos), and الفيديوهات (recent matches,
 * each opening its goals and summary). Every tournament, team, player and match stays clickable,
 * because each tab routes into the existing, tested match/league/club/player pages.
 */
@Composable
fun SportsHub(onOpenMatchSettings: () -> Unit) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val tabs = listOf(
        Triple("اليوم", WhIcons.Sports, 0),
        Triple("التقويم", WhIcons.Sports, 3),
        Triple("البطولات", WhIcons.Trophy, 1),
        Triple("الأهداف والملخصات", WhIcons.Movie, 2),
    )
    Column(Modifier.fillMaxSize()) {
        LazyRow(contentPadding = PaddingValues(horizontal = WhDimens.gutter, vertical = WhDimens.xs), horizontalArrangement = Arrangement.spacedBy(WhDimens.sm)) {
            items(tabs) { (label, icon, i) -> WhChip(label, tab == i, icon = icon) { tab = i } }
        }
        when (tab) {
            0 -> MatchesScreen(onOpenMatchSettings = onOpenMatchSettings)
            1 -> TournamentsTab()
            2 -> SportsVideosTab()
            3 -> CalendarTab()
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
    val recent = (month + prev).dedupeMatches().filter { m ->
        m.state == "in" || (m.state == "post" && m.startMs > now - 30L * 24 * 3600_000)
    }.sortedWith(compareByDescending<LiveMatch> { m -> m.leagueSlug in favLeagues || m.homeId in favIds || m.awayId in favIds }.thenByDescending { it.startMs })
    if (recent.isEmpty()) {
        StateBox("جاري تحميل المباريات… أو ما فيه مباريات منتهية بآخر ٣٠ يوم. اضغط أي مباراة لمشاهدة أهدافها وملخّصها.")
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
        runCatching { ScoresApi.fetchMonthAll(ym.format(java.time.format.DateTimeFormatter.ofPattern("yyyyMM"))) { st.value = it } }
    }
    return st
}

/** A real month calendar: days with matches are ringed with a dot, today is gold; tap a day to see its matches by tournament. */
@Composable
private fun CalendarTab() {
    val ov = appContainer().matchOverlays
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
        dayMatches.groupBy { it.league }.forEach { (league, ms) ->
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
