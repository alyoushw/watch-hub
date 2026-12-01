package com.alyoushw.watchhub.ui

import androidx.compose.foundation.background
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
        Triple("المباريات", WhIcons.Sports, 0),
        Triple("البطولات", WhIcons.Trophy, 1),
        Triple("الفيديوهات", WhIcons.Movie, 2),
    )
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(start = WhDimens.gutter, end = WhDimens.xs, top = WhDimens.sm, bottom = WhDimens.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.width(4.dp).height(20.dp).clip(RoundedCornerShape(2.dp)).background(Gold))
            Spacer(Modifier.width(WhDimens.sm))
            Text("الرياضة", fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
        }
        LazyRow(contentPadding = PaddingValues(horizontal = WhDimens.gutter, vertical = WhDimens.xs), horizontalArrangement = Arrangement.spacedBy(WhDimens.sm)) {
            items(tabs) { (label, icon, i) -> WhChip(label, tab == i, icon = icon) { tab = i } }
        }
        when (tab) {
            0 -> MatchesScreen(onOpenMatchSettings = onOpenMatchSettings)
            1 -> TournamentsTab()
            2 -> SportsVideosTab()
        }
    }
}

/** Every league and cup; each opens the existing full tournament page (table, scorers, transfers, videos). */
@Composable
private fun TournamentsTab() {
    val container = appContainer()
    val ov = container.matchOverlays
    val favLeagues by container.settings.matchLeagues.collectAsStateWithLifecycle()
    val leagues = ScoresApi.leagues
    val cups = ScoresApi.cups
    val grid = rememberLazyGridState()
    LazyVerticalGrid(
        columns = GridCells.Adaptive(if (isTv()) 220.dp else 170.dp),
        modifier = Modifier.fillMaxSize().tvScrollAssist(grid),
        state = grid,
        contentPadding = PaddingValues(WhDimens.gutter),
        horizontalArrangement = Arrangement.spacedBy(WhDimens.sm),
        verticalArrangement = Arrangement.spacedBy(WhDimens.sm),
    ) {
        item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) { SectionHeader("الدوريات") }
        items(leagues) { l -> TournamentRow(l, favLeagues.contains(l.slug)) { ov.leaguePage = l.slug } }
        item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) { SectionHeader("الكؤوس") }
        items(cups) { l -> TournamentRow(l, favLeagues.contains(l.slug)) { ov.leaguePage = l.slug } }
    }
}

@Composable
private fun TournamentRow(l: LeagueInfo, fav: Boolean, onClick: () -> Unit) {
    val logo = ScoresApi.leagueLogos[l.slug]
    Row(
        Modifier.fillMaxWidth().focusFrame(RoundedCornerShape(WhDimens.rCard)).clip(RoundedCornerShape(WhDimens.rCard))
            .background(MaterialTheme.colorScheme.surfaceContainer).clickable(onClick = onClick).padding(WhDimens.md),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(WhDimens.md),
    ) {
        if (logo != null) coil.compose.AsyncImage(model = logo, contentDescription = null, modifier = Modifier.size(34.dp))
        else Icon(WhIcons.Trophy, contentDescription = null, tint = Gold, modifier = Modifier.size(28.dp))
        Text(l.name, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        if (fav) Box(Modifier.size(8.dp).clip(CircleShape).background(Gold))
        Icon(WhIcons.ChevronEnd, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(WhDimens.iconSm))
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
    val recent = MatchesMemo.list.orEmpty().filter { m ->
        val mine = m.leagueSlug in favLeagues || m.homeId in favIds || m.awayId in favIds
        mine && (m.state == "in" || (m.state == "post" && m.startMs > now - 7L * 24 * 3600_000))
    }.sortedByDescending { it.startMs }
    if (recent.isEmpty()) {
        StateBox("تظهر هنا مباريات دورياتك وفرقك الأخيرة، واضغط أي مباراة لمشاهدة أهدافها وملخّصها. اختر فرقك من «مبارياتي».")
        return
    }
    val list = rememberLazyListState()
    LazyColumn(
        Modifier.fillMaxSize().tvScrollAssist(list),
        state = list,
        contentPadding = PaddingValues(bottom = WhDimens.xl),
        verticalArrangement = Arrangement.spacedBy(WhDimens.sm),
    ) {
        item { SectionHeader("أحدث المباريات — الأهداف والملخّصات") }
        items(recent, key = { it.id }) { m -> VideoMatchRow(m) { ov.detailMatch = m } }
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
