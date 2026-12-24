package com.alyoushw.watchhub.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.focusable
import androidx.compose.ui.focus.focusProperties
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.material.icons.filled.PlayArrow
import com.alyoushw.watchhub.data.LiveMatch
import com.alyoushw.watchhub.data.MatchDetails
import com.alyoushw.watchhub.data.ScoresApi
import com.alyoushw.watchhub.data.StandingRow
import com.alyoushw.watchhub.data.TChannel
import com.alyoushw.watchhub.data.TLineup
import com.alyoushw.watchhub.data.TifoApi
import com.alyoushw.watchhub.data.MatchTv
import com.alyoushw.watchhub.data.TifoMatch
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.Canvas
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.unit.IntOffset
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * A match's page: score and venue, a button for the sources, and tabs for the statistics, the timeline, the line-ups,
 * and the form of both teams with their head-to-head. Everything but the score comes from the feed's match summary.
 */
@Composable
internal fun MatchDetailsDialog(m0: LiveMatch, onSources: () -> Unit, onClub: (String, String, String, String?) -> Unit, onLeague: (String) -> Unit = {}, onClose: () -> Unit) {
    run {
        // «اختر المصدر» opens at once: the saved live folders are read now, while the page is being looked at.
        val c = appContainer()
        LaunchedEffect(Unit) { prewarmLiveFolders(c.xtream, c.settings.xtreamAccounts.value.filter { it.isComplete }, c.liveFolderCache) }
    }
    // The match itself is read again (every 30 s while on or about to start), so kick-off, the score and the minute move by
    // themselves: a page opened before the start does not stay at «VS 00:00:00».
    var m by remember(m0.id) { mutableStateOf(m0) }
    var clockAt by remember(m0.id) { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(m0.id) {
        var first = true
        while (true) {
            com.alyoushw.watchhub.AppVisible.waitShown()
            val now0 = System.currentTimeMillis()
            val soon = m.state == "in" || (m.state == "pre" && m.startMs - now0 < 10 * 60_000L)
            // Asked at once on opening (the list that opened it may be minutes old), then every 30 s while on.
            if (!first && !soon && m.state == "post") break
            if (!first) kotlinx.coroutines.delay(if (soon) 30_000L else 60_000L)
            first = false
            runCatching { ScoresApi.matchById(m.leagueSlug, m.id) }.getOrNull()?.let { f0 ->
                // The clock never runs back within the same half (the list's answer can be ahead of the match summary's).
                // A match clock only goes forward: a smaller one (or a missing status) from the summary keeps what is known.
                // It runs on from what is known by the time passed (not during the break), so it neither restarts nor stands still.
                val ran = if ("HALFTIME" in m.statusName) 0.0 else ((System.currentTimeMillis() - clockAt) / 1000).toDouble()
                val fresh = if (f0.state == "in" && m.state == "in" && f0.clockSec < m.clockSec + ran)
                    f0.copy(clockSec = m.clockSec + ran, clock = m.clock, statusName = f0.statusName.ifBlank { m.statusName }) else f0
                clockAt = System.currentTimeMillis()
                m = fresh.copy(home = m.home, away = m.away, homeLogo = fresh.homeLogo ?: m.homeLogo, awayLogo = fresh.awayLogo ?: m.awayLogo) }
        }
    }
    var d by remember { mutableStateOf<MatchDetails?>(null) }
    var loaded by remember { mutableStateOf(false) }
    val overlays = appContainer().matchOverlays
    var tab by remember { mutableIntStateOf(overlays.detailTab ?: 0) }
    androidx.compose.runtime.LaunchedEffect(Unit) { overlays.detailTab = null }
    // ⟳: fetches the events, the goal clips and the line-ups again right away (instead of waiting for the next check).
    var reload by remember { mutableIntStateOf(0) }
    var homeRow by remember { mutableStateOf<StandingRow?>(null) }
    var awayRow by remember { mutableStateOf<StandingRow?>(null) }
    var homeLast by remember { mutableStateOf<LiveMatch?>(null) }
    var awayLast by remember { mutableStateOf<LiveMatch?>(null) }
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    // Both teams' place in their league tables and their last finished match (a cup match: their own league's).
    LaunchedEffect(m.id) {
        for ((id, isHome) in listOf(m.homeId to true, m.awayId to false)) {
            val slug = runCatching { ScoresApi.homeSlug(id, m.leagueSlug) }.getOrDefault(m.leagueSlug)
            val row = runCatching { ScoresApi.standings(slug) }.getOrDefault(emptyList()).firstOrNull { it.teamId == id }
            val last = runCatching { ScoresApi.teamMatches(slug, id) }.getOrDefault(emptyList()).filter { it.state == "post" && it.id != m.id }.maxByOrNull { it.startMs }
            if (isHome) { homeRow = row; homeLast = last } else { awayRow = row; awayLast = last }
        }
    }
    if (m.state == "pre") LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); delay(1000) } }
    // The league's player index is fetched now, so photos and player pages open without waiting for it.
    LaunchedEffect(m.leagueSlug) { com.alyoushw.watchhub.data.PlayerInfo.prefetch(m.leagueSlug) }
    LaunchedEffect(m.id, reload) {
        if (reload > 0) ScoresApi.forgetDetails(m.leagueSlug, m.id)
        while (true) {
            com.alyoushw.watchhub.AppVisible.waitShown()
            d = runCatching { ScoresApi.details(m.leagueSlug, m.id, m.homeId, m.state == "post") }.getOrNull() ?: d
            loaded = true
            if (m.state == "post") break
            delay(45_000)
        }
    }
    // Tifo: the same match in the open feed (line-ups with pitch positions, events, statistics, channel and commentator).
    var tifo by remember { mutableStateOf<TifoMatch?>(null) }
    var chans by remember { mutableStateOf<List<TChannel>>(MatchTv.known(m)) }
    var tifoChecked by remember { mutableStateOf(false) }
    // beIN's goal clips (X) and the official summaries (YouTube), checked every minute while the match is on.
    var webClips by remember { mutableStateOf<List<com.alyoushw.watchhub.data.MatchVideo>>(emptyList()) }
    val context = androidx.compose.ui.platform.LocalContext.current
    var clipsLoaded by remember { mutableStateOf(false) }
    var clipsSourceOk by remember { mutableStateOf(true) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    // Tapping a clip: its link is checked first; an expired one is renewed from its source, and only a clip that really
    // cannot play (its source no longer gives it and the link is dead) says so.
    val play: (com.alyoushw.watchhub.data.MatchVideo) -> Unit = { v ->
        if (v.urls.isEmpty()) playClip(context, v) else scope.launch {
            val r = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                com.alyoushw.watchhub.data.MatchVideoStore.resolve(v, onRestoring = {
                    scope.launch { android.widget.Toast.makeText(context, "جاري تحديث رابط الفيديو…", android.widget.Toast.LENGTH_SHORT).show() }
                }) {
                    ScoresApi.forgetDetails(m.leagueSlug, m.id)
                    ScoresApi.details(m.leagueSlug, m.id, m.homeId, m.state == "post")?.videos.orEmpty()
                }
            }
            when (r) {
                is com.alyoushw.watchhub.data.MatchVideoStore.Resolved.Ok -> playClip(context, r.video)
                else -> android.widget.Toast.makeText(context, "الفيديو غير متاح حالياً", android.widget.Toast.LENGTH_LONG).show()
            }
        }
    }
    LaunchedEffect(m.id, reload) {
        com.alyoushw.watchhub.data.MatchVideoStore.init(context.applicationContext)
        if (reload > 0) com.alyoushw.watchhub.data.MatchClips.forget()
        while (true) {
            com.alyoushw.watchhub.AppVisible.waitShown()
            webClips = runCatching { com.alyoushw.watchhub.data.MatchClips.forMatch(m, context.applicationContext) }.getOrDefault(webClips)
            clipsLoaded = true; clipsSourceOk = com.alyoushw.watchhub.data.MatchClips.healthy
            if (m.state == "pre" && m.startMs - System.currentTimeMillis() > 3600_000L) break
            // A finished match keeps being looked at for 36 hours (clips and summaries come after the final whistle), then once is enough.
            val sinceStart = System.currentTimeMillis() - m.startMs
            if (m.state == "post" && sinceStart > 36 * 3600_000L && webClips.isNotEmpty()) break
            // Every minute while it is on and for the first hours after it (that is when the clips come), then every 2 minutes.
            delay(if (m.state == "post" && sinceStart > 5 * 3600_000L) 2 * 60_000L else 60_000L)
        }
    }
    LaunchedEffect(m.id, reload) {
        val tid = runCatching { TifoApi.find(m) }.getOrNull()
        if (tid == null) { tifoChecked = true; return@LaunchedEffect }
        while (true) {
            com.alyoushw.watchhub.AppVisible.waitShown()
            tifo = runCatching { TifoApi.match(tid, m.state == "in") }.getOrNull() ?: tifo
            tifoChecked = true
            if (m.state == "post") break
            delay(if (m.state == "in") 30_000 else 120_000)
        }
    }
    // Channels and commentators: merged from two sources and refreshed every 15 minutes (the last good value stays on an error).
    LaunchedEffect(m.id) {
        while (true) {
            com.alyoushw.watchhub.AppVisible.waitShown()
            chans = runCatching { MatchTv.channels(m) }.getOrDefault(chans)
            tifoChecked = true
            if (m.state == "post") break
            delay(15 * 60_000L)
        }
    }
    // The cover takes the two clubs' colours.
    var homeColor by remember { mutableStateOf(Color(0xFF3A3028)) }
    var awayColor by remember { mutableStateOf(Color(0xFF28303A)) }
    LaunchedEffect(m.id) {
        suspend fun colorOf(id: String): Color? {
            val slug = runCatching { ScoresApi.homeSlug(id, m.leagueSlug) }.getOrDefault(m.leagueSlug)
            val hex = runCatching { ScoresApi.teams(slug) }.getOrDefault(emptyList()).firstOrNull { it.id == id }?.colorHex ?: return null
            return runCatching { Color(android.graphics.Color.parseColor(hex)) }.getOrNull()
        }
        colorOf(m.homeId)?.let { homeColor = it }
        colorOf(m.awayId)?.let { awayColor = it }
    }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize().steeringKeys(), color = MaterialTheme.colorScheme.background) {
            val listState = androidx.compose.foundation.lazy.rememberLazyListState()
            LazyColumn(Modifier.fillMaxSize().tvScrollAssist(listState), state = listState, contentPadding = PaddingValues(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                item {
                  // A cover made for each match: both clubs' colours, their crests big and faint, the competition and the time.
                  Box(Modifier.fillMaxWidth().defaultMinSize(minHeight = 232.dp).background(Brush.horizontalGradient(listOf(homeColor.copy(alpha = 0.9f), Color(0xFF0D0C0B), awayColor.copy(alpha = 0.9f))))) {
                    Box(Modifier.align(Alignment.CenterStart).alpha(0.14f)) { TeamLogo(m.homeLogo, m.home, 180.dp) }
                    Box(Modifier.align(Alignment.CenterEnd).alpha(0.14f)) { TeamLogo(m.awayLogo, m.away, 180.dp) }
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            TextButton(modifier = Modifier.focusFrame(), onClick = onClose) { Text("‹ رجوع") }
                            // The competition opens its own page.
                            Row(Modifier.weight(1f).focusFrame(RoundedCornerShape(10.dp)).clickable { onLeague(m.leagueSlug) }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                ScoresApi.leagueLogos[m.leagueSlug]?.let { TeamLogo(it, "", 22.dp) }
                                Text(m.league, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceEvenly) {
                            Column(Modifier.width(110.dp).focusFrame(RoundedCornerShape(14.dp)).clickable { onClub(m.leagueSlug, m.homeId, m.home, m.homeLogo) }, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) { TeamLogo(m.homeLogo, m.home, 64.dp); Text(m.home, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center) }
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                when (m.state) {
                                    "in" -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text("●", color = MaterialTheme.colorScheme.error, fontSize = 10.sp)
                                        LiveClock(m, MaterialTheme.colorScheme.error, 15.sp)
                                    }
                                    "pre" -> {
                                        Text(matchWhen(m.startMs), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
                                        val left = (m.startMs - now).coerceAtLeast(0) / 1000
                                        Text(if (left >= 86400) "بعد ${left / 86400} يوم و ${(left % 86400) / 3600} ساعة" else "%02d:%02d:%02d".format(left / 3600, (left % 3600) / 60, left % 60), color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                    }
                                    else -> Text("انتهت", color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Text(if (m.state == "pre") "VS" else "${m.homeScore} - ${m.awayScore}", fontSize = 38.sp, fontWeight = FontWeight.Bold)
                            }
                            Column(Modifier.width(110.dp).focusFrame(RoundedCornerShape(14.dp)).clickable { onClub(m.leagueSlug, m.awayId, m.away, m.awayLogo) }, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) { TeamLogo(m.awayLogo, m.away, 64.dp); Text(m.away, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center) }
                        }
                        d?.let { x ->
                            val info = listOfNotNull(x.venue, x.attendance?.let { "الحضور $it" }).joinToString(" · ")
                            if (info.isNotBlank()) Text(info, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
                        }
                    }
                  }
                }
                item {
                    Button(modifier = Modifier.padding(horizontal = 16.dp).fillMaxWidth().focusFrame(), onClick = onSources) { Text("▶ شاهد · اختر المصدر") }
                }
                // A finished match: its summary on YouTube (searched in the app's own YouTube).
                if (m.state == "post") item {
                    androidx.compose.material3.OutlinedButton(
                        modifier = Modifier.padding(horizontal = 16.dp).fillMaxWidth().focusFrame(),
                        onClick = {
                            val q = java.net.URLEncoder.encode("ملخص مباراة ${m.home} و${m.away}", "UTF-8").replace("+", "%20")
                            com.alyoushw.watchhub.player.YouTubeTvActivity.openHere(context, "https://www.youtube.com/results?search_query=$q")
                        },
                    ) {
                        androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.Filled.PlayArrow, null, tint = MaterialTheme.colorScheme.primary)
                        Text("  ملخص المباراة في يوتيوب")
                    }
                }
                item {
                    // Scrolls sideways on a narrow phone instead of squeezing the last tab.
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            "⟳ تحديث", fontSize = 14.sp, maxLines = 1, softWrap = false, fontWeight = FontWeight.Medium,
                            modifier = Modifier.focusFrame(CircleShape).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainer)
                                .clickable { reload++; android.widget.Toast.makeText(context, "جاري التحديث…", android.widget.Toast.LENGTH_SHORT).show() }
                                .padding(horizontal = 14.dp, vertical = 8.dp),
                        )
                        listOf("التفاصيل", "الفريقان", "الإحصائيات", "الأحداث", "التشكيلة").forEachIndexed { i, t ->
                            Text(
                                t, fontSize = 14.sp, maxLines = 1, softWrap = false, fontWeight = if (tab == i) FontWeight.Bold else FontWeight.Medium,
                                color = if (tab == i) Color(0xFF1C1206) else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.focusFrame(CircleShape).clip(CircleShape)
                                    .background(if (tab == i) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainer)
                                    .clickable { tab = i }.padding(horizontal = 14.dp, vertical = 8.dp),
                            )
                        }
                    }
                }
                val x = d
                if (tab == 0) item {
                    // The commentator Thmanyah names in its own goal posts, when the other sources have none for it.
                    val fromPost = webClips.firstNotNullOfOrNull { it.commentator }
                    val all = if (fromPost != null && chans.none { it.commentator.contains(fromPost) || fromPost.contains(it.commentator.ifBlank { "\u0000" }) }) chans + TChannel("ثمانية", fromPost, "من منشور ثمانية") else chans
                    InfoPane(m, x, tifo, all, tifoChecked) { onLeague(m.leagueSlug) }
                }
                else if (tab == 1) item { TeamsPane(m, x, homeRow, awayRow, homeLast, awayLast, onClub, tifo) }
                else if (tab == 2) item {
                    if (tifo?.stats?.isNotEmpty() == true) TifoStatsPane(tifo!!) else if (x != null) StatsPane(m, x)
                    else Text(if (loaded) "ما قدرنا نجيب الإحصائيات من المصدر." else "نجلب التفاصيل…", Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                else if (tab == 3) item {
                    val stored = remember(x, webClips) { x?.videos ?: com.alyoushw.watchhub.data.MatchVideoStore.known("${m.leagueSlug}|${m.id}") }
                    val env = ClipEnv(play, clipsLoaded && (loaded || stored.isNotEmpty()), clipsSourceOk && (d != null || !loaded))
                    if (tifo?.events?.isNotEmpty() == true) TifoEventsPane(m, tifo!!, stored + webClips, env) else if (x != null) EventsPane(m, x, x.videos + webClips, env)
                    else Text(if (loaded) "ما فيه أحداث بعد." else "نجلب التفاصيل…", Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                else item { LineupsTab(m, tifo, x) }
                item {
                    // Tifo's terms: a visible link to the source next to its numbers.
                    val ctx = androidx.compose.ui.platform.LocalContext.current
                    Text(
                        "بيانات إضافية من " + TifoApi.SITE, fontSize = 11.sp, color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.fillMaxWidth().focusFrame(RoundedCornerShape(8.dp)).clickable { runCatching { ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("https://" + TifoApi.SITE)).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) } }.padding(8.dp),
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}

@Composable
private fun Card2(content: @Composable () -> Unit) = Column(
    Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.surfaceContainer).padding(14.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
) { content() }

@Composable
private fun StatsPane(m: LiveMatch, d: MatchDetails) {
    if (d.stats.isEmpty()) { Text("الإحصائيات تظهر بعد بداية المباراة.", Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant); return }
    Card2 {
        d.stats.forEach { s ->
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(s.home, fontWeight = FontWeight.Bold)
                    Text(s.label, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(s.away, fontWeight = FontWeight.Bold)
                }
                Row(Modifier.fillMaxWidth().height(7.dp).clip(RoundedCornerShape(4.dp)).background(MaterialTheme.colorScheme.surfaceVariant)) {
                    val a = s.homeShare.coerceIn(0.02f, 0.98f)
                    Box(Modifier.weight(a).fillMaxSize().background(MaterialTheme.colorScheme.primary))
                    Box(Modifier.weight(1f - a).fillMaxSize().background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)))
                }
            }
        }
    }
}

@Composable
private fun EventsPane(m: LiveMatch, d: MatchDetails, videos: List<com.alyoushw.watchhub.data.MatchVideo>, env: ClipEnv) {
    if (d.events.isEmpty()) { Text("ما فيه أحداث بعد.", Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant); return }
    val context = androidx.compose.ui.platform.LocalContext.current
    SummaryButton(videos, env, m)
    val refs = remember(d.events) { d.events.map { e -> GoalRef(e.kind.startsWith("هدف") || e.kind.startsWith("ركلة جزاء (هدف"), e.player, e.minute, if (e.teamId == m.homeId) "home" else if (e.teamId == m.awayId) "away" else "") } }
    val clips = remember(refs, videos) { assignClips(refs, videos, m.startMs) }
    val notes = remember(refs, clips) { refs.map { g -> if (g.isGoal) clipNote(g, videos, clips, m.startMs, env) else null } }
    androidx.compose.runtime.LaunchedEffect(clips, env.loaded, env.sourcesOk) {
        // For diagnosis: how many goals, how many clips are stored, how many tied, and why a goal has none.
        val goals = refs.count { it.isGoal }
        val reasons = refs.indices.filter { refs[it].isGoal && clips[it] == null }.joinToString("; ") { "${refs[it].minute} ${refs[it].player.take(18)}: ${notes[it] ?: "-"}" }
        com.alyoushw.watchhub.data.MatchVideoStore.diag("${m.leagueSlug}|${m.id}: goals=$goals stored=${videos.count { it.kind == "goal" }} tied=${clips.count { it != null }} summaries=${videos.count { it.kind == "summary" || it.kind == "summary2" }} sourcesOk=${env.sourcesOk}" + if (reasons.isNotEmpty()) " | no clip: $reasons" else "")
    }
    Card2 {
        d.events.forEachIndexed { index, e ->
            val icon = when {
                e.kind.startsWith("هدف") || e.kind.startsWith("ركلة جزاء (هدف") -> "⚽"
                e.kind == "بطاقة صفراء" -> "🟨"
                e.kind == "بطاقة حمراء" -> "🟥"
                e.kind == "تبديل" -> "🔁"
                else -> "•"
            }
            val team = if (e.teamId == m.homeId) m.home else if (e.teamId == m.awayId) m.away else ""
            val clip = clips.getOrNull(index)
            // The row is tapped on a phone, but never takes the remote's focus: a focused row hid its own play and X buttons from the D-pad.
            Row(Modifier.fillMaxWidth().then(if (clip != null) Modifier.focusProperties { canFocus = false }.clickable { env.play(clip) } else Modifier), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(e.minute, Modifier.width(44.dp), fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                Text(icon, fontSize = 18.sp)
                if (e.player.isNotBlank()) PlayerAvatar(e.player, null, 34.dp, m.leagueSlug)
                val shown = e.player.ifBlank { e.kind }.let { if (e.player.isBlank()) it else playerName(it) }
                Column(Modifier.weight(1f)) {
                    Text(shown + (e.other?.let { " ⇄ " + playerName(it) } ?: ""), fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(e.kind + if (team.isNotBlank()) " · $team" else "", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (clip == null) notes.getOrNull(index)?.let { Text(it, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                }
                if (refs.getOrNull(index)?.isGoal == true) Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (clip != null) GoalPlayMark { env.play(clip) }
                    if (e.player.isNotBlank()) GoalXButton(e.player, e.minute, m.startMs)
                }
            }
        }
    }
}

@Composable
private fun LineupsPane(d: MatchDetails) {
    if (d.lineups.isEmpty()) { Text("التشكيلة تظهر قبل المباراة بقليل.", Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant); return }
    d.lineups.forEach { l ->
        Card2 {
            Text(l.team + if (l.formation.isNotBlank()) " · ${l.formation}" else "", fontWeight = FontWeight.Bold, fontSize = 16.sp, color = MaterialTheme.colorScheme.primary)
            l.players.filter { it.starter }.forEach { PlayerLine(it.number, it.name, it.position) }
            val bench = l.players.filter { !it.starter }
            if (bench.isNotEmpty()) {
                Text("الاحتياط", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
                bench.forEach { PlayerLine(it.number, it.name, it.position) }
            }
        }
    }
}

@Composable
private fun PlayerLine(number: String, name: String, pos: String) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(number, Modifier.width(28.dp), fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        Text(name, Modifier.weight(1f), fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(pos, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun InfoPane(m: LiveMatch, d: MatchDetails?, t: TifoMatch?, chans: List<TChannel>, checked: Boolean, onLeague: () -> Unit) {
    val date = java.time.format.DateTimeFormatter.ofPattern("EEEE d MMMM yyyy", java.util.Locale("ar")).format(java.time.Instant.ofEpochMilli(m.startMs).atZone(java.time.ZoneId.systemDefault()))
    Card2 {
        listOfNotNull(
            "البطولة" to m.league, t?.roundAr?.let { "الجولة" to it }, "الفريق المضيف" to m.home, "الفريق الضيف" to m.away, "التاريخ" to date,
            "الساعة" to clock(m.startMs), "الملعب" to (t?.venue ?: t?.id?.let { TifoApi.venues[it] } ?: d?.venue ?: "—"),
            t?.referee?.let { "الحكم" to it }, (t?.attendance ?: d?.attendance?.toIntOrNull())?.let { "الحضور" to it.toString() },
        ).forEach { (k, v) ->
            // «البطولة» opens the league's page, like the league name anywhere else.
            val isLeague = k == "البطولة"
            Row(Modifier.fillMaxWidth().then(if (isLeague) Modifier.focusFrame(RoundedCornerShape(8.dp)).clickable(onClick = onLeague) else Modifier), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(k, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(if (isLeague) "$v ‹" else v, fontWeight = FontWeight.Bold, fontSize = 14.sp, textAlign = TextAlign.End, color = if (isLeague) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f).padding(start = 12.dp))
            }
        }
    }
    // The channels and commentators come from Tifo's TV table. Nothing is guessed: until they are announced it says so.
    Card2 {
        Text("القنوات الناقلة والمعلّقون", fontWeight = FontWeight.Bold, fontSize = 16.sp)
        if (chans.isNotEmpty()) chans.distinct().forEach {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(it.channel, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                if (it.commentator.isNotBlank()) Text("🎙 " + it.commentator + (if (it.note.isNotBlank()) " (${it.note})" else ""), fontSize = 14.sp)
            }
        } else Text(if (checked) "لم تُعلن القناة الناقلة والمعلّق بعد (تظهر هنا فور إعلانها)." else "نجلب…", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Win / draw / loss chances (a rough statistical estimate from the tables and the last five matches, not an official forecast). */
private fun predict(h: StandingRow?, a: StandingRow?, hForm: List<String>, aForm: List<String>): Triple<Int, Int, Int>? {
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
    val away = 1 - draw - home
    val ph = Math.round(home * 100).toInt(); val pd = Math.round(draw * 100).toInt()
    return Triple(ph, pd, 100 - ph - pd)
}

@Composable
private fun TeamsPane(m: LiveMatch, d: MatchDetails?, hr: StandingRow?, ar: StandingRow?, hLast: LiveMatch?, aLast: LiveMatch?, onClub: (String, String, String, String?) -> Unit, t: TifoMatch?) {
    fun pill(res: String): Pair<String, Color> = when (res) { "W" -> "ف" to Color(0xFF2F9E6B); "L" -> "خ" to Color(0xFFD04A4F); else -> "ت" to Color(0xFF7B7368) }
    val hForm = d?.form?.get(m.homeId).orEmpty(); val aForm = d?.form?.get(m.awayId).orEmpty()
    (t?.probs ?: predict(hr, ar, hForm, aForm))?.let { (ph, pd, pa) ->
        Card2 {
            Text(if (t?.probs != null) "احتمالات المباراة (نموذج تيفو)" else "احتمالات المباراة (تقدير)", fontWeight = FontWeight.Bold, fontSize = 16.sp)
            t?.expectedGoals?.let { Text("الأهداف المتوقعة: ${m.home} %.1f · ${m.away} %.1f".format(it.first, it.second), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            Row(Modifier.fillMaxWidth().height(12.dp).clip(RoundedCornerShape(6.dp))) {
                Box(Modifier.weight(ph.coerceAtLeast(1).toFloat()).fillMaxSize().background(MaterialTheme.colorScheme.primary))
                Box(Modifier.weight(pd.coerceAtLeast(1).toFloat()).fillMaxSize().background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)))
                Box(Modifier.weight(pa.coerceAtLeast(1).toFloat()).fillMaxSize().background(Color(0xFF4A8CD0)))
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("${m.home} $ph%", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                Text("تعادل $pd%", color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("${m.away} $pa%", fontWeight = FontWeight.Bold, color = Color(0xFF4A8CD0))
            }
            Text(if (t?.probs != null) "نموذج إحصائي من تيفو، مب توقع مضمون." else "تقدير إحصائي من ترتيب الفريقين وآخر ٥ مباريات، مب توقع رسمي.", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    if (hr != null || ar != null) Card2 {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(m.home, Modifier.focusFrame(RoundedCornerShape(8.dp)).clickable { onClub(m.leagueSlug, m.homeId, m.home, m.homeLogo) }, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
            Text("إحصائيات الفريقين", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(m.away, Modifier.focusFrame(RoundedCornerShape(8.dp)).clickable { onClub(m.leagueSlug, m.awayId, m.away, m.awayLogo) }, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
        }
        fun pct(r: StandingRow?) = r?.let { if (it.played > 0) "${it.won * 100 / it.played}%" else "—" } ?: "—"
        listOf(
            "الترتيب" to (hr?.pos?.toString() ?: "—") to (ar?.pos?.toString() ?: "—"),
            "لعب" to (hr?.played?.toString() ?: "—") to (ar?.played?.toString() ?: "—"),
            "فاز" to (hr?.won?.toString() ?: "—") to (ar?.won?.toString() ?: "—"),
            "نسبة الفوز" to pct(hr) to pct(ar),
            "تعادل" to (hr?.drawn?.toString() ?: "—") to (ar?.drawn?.toString() ?: "—"),
            "خسر" to (hr?.lost?.toString() ?: "—") to (ar?.lost?.toString() ?: "—"),
            "الأهداف له" to (hr?.goalsFor?.toString() ?: "—") to (ar?.goalsFor?.toString() ?: "—"),
            "الأهداف عليه" to (hr?.goalsAgainst?.toString() ?: "—") to (ar?.goalsAgainst?.toString() ?: "—"),
            "الفارق" to (hr?.diff?.toString() ?: "—") to (ar?.diff?.toString() ?: "—"),
            "النقاط" to (hr?.points?.toString() ?: "—") to (ar?.points?.toString() ?: "—"),
        ).forEach { (kv, av) ->
            val (k, hv) = kv
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(hv, fontWeight = FontWeight.Bold, modifier = Modifier.width(60.dp))
                Text(k, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(av, fontWeight = FontWeight.Bold, textAlign = TextAlign.End, modifier = Modifier.width(60.dp))
            }
        }
        fun lastText(g: LiveMatch?, id: String): String = g?.let {
            val mineHome = it.homeId == id
            val opp = if (mineHome) it.away else it.home
            val a = it.homeScore.toIntOrNull() ?: 0; val b = it.awayScore.toIntOrNull() ?: 0
            val res = if (a == b) "تعادل" else if ((a > b) == mineHome) "فاز" else "خسر"
            "$res على $opp ${it.homeScore}-${it.awayScore} (${java.time.format.DateTimeFormatter.ofPattern("d MMMM", java.util.Locale("ar")).format(java.time.Instant.ofEpochMilli(it.startMs).atZone(java.time.ZoneId.systemDefault()))})"
        } ?: "—"
        Text("آخر مباراة", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
        Text("${m.home}: ${lastText(hLast, m.homeId)}", fontSize = 13.sp)
        Text("${m.away}: ${lastText(aLast, m.awayId)}", fontSize = 13.sp)
    }
    listOf(m.homeId to m.home, m.awayId to m.away).forEach { (id, name) ->
        val games = d?.form?.get(id).orEmpty()
        if (games.isNotEmpty()) Card2 {
            Text("آخر مباريات $name", fontWeight = FontWeight.Bold, fontSize = 16.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                games.forEach { g -> val (t, c) = pill(g.substringBefore(' ')); Box(Modifier.size(30.dp).clip(RoundedCornerShape(8.dp)).background(c), contentAlignment = Alignment.Center) { Text(t, color = Color.White, fontWeight = FontWeight.Bold) } }
            }
            games.forEach { g -> Text(g.substringAfter(' '), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
    if (t != null && t.h2h.isNotEmpty() && (d == null || d.h2h.isEmpty())) Card2 {
        Text("المواجهات المباشرة", fontWeight = FontWeight.Bold, fontSize = 16.sp)
        t.h2hSummary?.let { Text(it, fontSize = 13.sp, color = MaterialTheme.colorScheme.primary) }
        t.h2h.take(8).forEach { Text(it, fontSize = 13.sp) }
    }
    if (d != null && d.h2h.isNotEmpty()) Card2 {
        Text("المواجهات المباشرة", fontWeight = FontWeight.Bold, fontSize = 16.sp)
        d.h2hSummary?.let { Text(it, fontSize = 13.sp, color = MaterialTheme.colorScheme.primary) }
        d.h2h.forEach { Text(it, fontSize = 13.sp) }
    }
    if (hr == null && ar == null && (d == null || (d.form.isEmpty() && d.h2h.isEmpty()))) Text("نجلب بيانات الفريقين…", Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun TifoStatsPane(t: TifoMatch) {
    Card2 {
        t.stats.forEach { s ->
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(s.home, fontWeight = FontWeight.Bold)
                    Text(s.label, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(s.away, fontWeight = FontWeight.Bold)
                }
                Row(Modifier.fillMaxWidth().height(7.dp).clip(RoundedCornerShape(4.dp)).background(MaterialTheme.colorScheme.surfaceVariant)) {
                    val a = s.homeShare.coerceIn(0.02f, 0.98f)
                    Box(Modifier.weight(a).fillMaxSize().background(MaterialTheme.colorScheme.primary))
                    Box(Modifier.weight(1f - a).fillMaxSize().background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)))
                }
            }
        }
    }
}

@Composable
private fun TifoEventsPane(m: LiveMatch, t: TifoMatch, videos: List<com.alyoushw.watchhub.data.MatchVideo>, env: ClipEnv) {
    val context = androidx.compose.ui.platform.LocalContext.current
    SummaryButton(videos, env, m)
    val refs = remember(t.events) { t.events.map { e -> GoalRef(e.type.startsWith("هدف"), e.player, e.minute, e.side) } }
    // The players' FotMob ids from the line-ups (for their photos next to the events).
    val lineupIds = remember(t) { listOfNotNull(t.home, t.away).flatMap { it.starters + it.subs }.associate { it.name to it.id } }
    val clips = remember(refs, videos) { assignClips(refs, videos, m.startMs) }
    val notes = remember(refs, clips) { refs.map { g -> if (g.isGoal) clipNote(g, videos, clips, m.startMs, env) else null } }
    androidx.compose.runtime.LaunchedEffect(clips, env.loaded, env.sourcesOk) {
        // For diagnosis: how many goals, how many clips are stored, how many tied, and why a goal has none.
        val goals = refs.count { it.isGoal }
        val reasons = refs.indices.filter { refs[it].isGoal && clips[it] == null }.joinToString("; ") { "${refs[it].minute} ${refs[it].player.take(18)}: ${notes[it] ?: "-"}" }
        com.alyoushw.watchhub.data.MatchVideoStore.diag("${m.leagueSlug}|${m.id}: goals=$goals stored=${videos.count { it.kind == "goal" }} tied=${clips.count { it != null }} summaries=${videos.count { it.kind == "summary" || it.kind == "summary2" }} sourcesOk=${env.sourcesOk}" + if (reasons.isNotEmpty()) " | no clip: $reasons" else "")
    }
    Card2 {
        t.events.forEachIndexed { index, e ->
            val icon = when {
                e.type.startsWith("هدف") -> "⚽"; e.type == "بطاقة صفراء" -> "🟨"; e.type == "بطاقة حمراء" -> "🟥"; e.type == "تبديل" -> "🔁"; else -> "•"
            }
            val clip = clips.getOrNull(index)
            // The row is tapped on a phone, but never takes the remote's focus: a focused row hid its own play and X buttons from the D-pad.
            Row(Modifier.fillMaxWidth().then(if (clip != null) Modifier.focusProperties { canFocus = false }.clickable { env.play(clip) } else Modifier), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(e.minute, Modifier.width(48.dp), fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                Text(icon, fontSize = 18.sp)
                if (e.player.isNotBlank()) PlayerAvatar(e.player, lineupIds[e.player], 34.dp, m.leagueSlug)
                val shown = playerName(e.player)
                val team = if (e.side == "home") m.home else if (e.side == "away") m.away else ""
                Column(Modifier.weight(1f)) {
                    Text(shown + (e.out?.let { " ⇄ " + playerName(it) } ?: ""), fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        e.type + (e.assist?.let { " · صناعة: " + playerName(it) } ?: "") + (e.how?.let { " · $it" } ?: "") + (if (team.isNotBlank()) " · $team" else "") + (e.score?.let { " · $it" } ?: ""),
                        fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (clip == null) notes.getOrNull(index)?.let { Text(it, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                }
                if (refs.getOrNull(index)?.isGoal == true) Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (clip != null) GoalPlayMark { env.play(clip) }
                    if (e.player.isNotBlank()) GoalXButton(e.player, e.minute, m.startMs)
                }
            }
        }
    }
}

/** The line-ups: the official ones on a pitch drawn at the feed's positions; ESPN's list when Tifo has none; else the message. */
@Composable
private fun LineupsTab(m: LiveMatch, t: TifoMatch?, d: MatchDetails?) {
    val h = t?.home; val a = t?.away
    if (h != null && a != null) {
        PitchCard(m, h, a)
        listOf(m.home to h, m.away to a).forEach { (name, l) ->
            Card2 {
                Text("$name", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                l.coach?.let { cn ->
                    Row(
                        Modifier.fillMaxWidth().focusFrame(RoundedCornerShape(8.dp)).clickable { com.alyoushw.watchhub.data.PlayerInfo.show(com.alyoushw.watchhub.data.PlayerInfo.Ref(cn, l.coachId, null, m.leagueSlug, coach = true)) },
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        PlayerAvatar(cn, l.coachId, 34.dp, clickable = false)
                        Text("المدرب: " + playerName(cn), fontSize = 14.sp)
                    }
                }
                Text("الاحتياط", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                l.subs.forEach { p ->
                    // Each name takes the remote's focus, so the list scrolls a line at a time on TV.
                    Row(Modifier.fillMaxWidth().focusFrame(RoundedCornerShape(8.dp)).clickable { com.alyoushw.watchhub.data.PlayerInfo.show(com.alyoushw.watchhub.data.PlayerInfo.Ref(p.name, p.id, null, m.leagueSlug)) }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(p.number, Modifier.width(28.dp), fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                        PlayerAvatar(p.name, p.id, 34.dp, m.leagueSlug, clickable = false)
                        Text(playerName(p.name), Modifier.weight(1f), fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(com.alyoushw.watchhub.data.PlayerInfo.positionAr(p.role) ?: p.role, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                if (l.unavailable.isNotEmpty()) Text("غائبون: " + l.unavailable.joinToString("، "), fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
            }
        }
    } else if (d != null && d.lineups.isNotEmpty()) {
        // No official positions from the open feed: ESPN's line-ups placed on the pitch by each player's position.
        val eh = d.lineups.firstOrNull { it.teamId == m.homeId }?.let(::espnOnPitch)
        val ea = d.lineups.firstOrNull { it.teamId == m.awayId }?.let(::espnOnPitch)
        if (eh != null && ea != null) PitchCard(m, eh, ea)
        LineupsPane(d)
    }
    else Card2 { Text("لم تصدر التشكيلة الرسمية بعد", fontWeight = FontWeight.Bold) ; Text("تظهر هنا تلقائياً فور صدورها، بدون ما تعيد فتح التطبيق.", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
}

/** ESPN position codes → a place on one half of the pitch (x across, y from the own goal to the halfway line). */
private fun espnSpot(pos: String): Pair<Float, Float>? = when (pos.uppercase().trim()) {
    "G", "GK" -> 0.5f to 0.07f
    "CD", "CB" -> 0.5f to 0.26f; "CD-L", "CB-L" -> 0.36f to 0.26f; "CD-R", "CB-R" -> 0.64f to 0.26f
    "LB" -> 0.12f to 0.32f; "RB" -> 0.88f to 0.32f; "LWB" -> 0.1f to 0.46f; "RWB" -> 0.9f to 0.46f
    "DM", "CDM" -> 0.5f to 0.44f; "DM-L" -> 0.37f to 0.44f; "DM-R" -> 0.63f to 0.44f
    "CM" -> 0.5f to 0.56f; "CM-L" -> 0.34f to 0.56f; "CM-R" -> 0.66f to 0.56f
    "LM" -> 0.12f to 0.6f; "RM" -> 0.88f to 0.6f
    "AM" -> 0.5f to 0.72f; "AM-L" -> 0.22f to 0.78f; "AM-R" -> 0.78f to 0.78f
    "F", "CF", "ST" -> 0.5f to 0.9f; "CF-L", "F-L" -> 0.36f to 0.9f; "CF-R", "F-R" -> 0.64f to 0.9f
    "LF", "LW" -> 0.18f to 0.86f; "RF", "RW" -> 0.82f to 0.86f
    else -> null
}

private fun espnOnPitch(l: com.alyoushw.watchhub.data.Lineup): TLineup? {
    val starters = l.players.filter { it.starter }
    if (starters.size < 9) return null
    val used = HashMap<String, Int>()
    val placed = starters.map { p: com.alyoushw.watchhub.data.LineupPlayer ->
        val spot = espnSpot(p.position) ?: (0.5f to 0.5f)
        val n = used.merge("${spot.first}:${spot.second}", 1, Int::plus)!! - 1
        com.alyoushw.watchhub.data.TPlayer(0, p.name, p.number, p.position, (spot.first + n * 0.14f).coerceIn(0.06f, 0.94f), spot.second, false, null, "", null)
    }
    return TLineup(l.formation, null, placed, emptyList(), emptyList())
}

@Composable
private fun PitchCard(m: LiveMatch, h: TLineup, a: TLineup) {
    Column(Modifier.padding(horizontal = 16.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("${m.away} · ${a.formation}", fontWeight = FontWeight.Bold, fontSize = 13.sp)
            Text("${m.home} · ${h.formation}", fontWeight = FontWeight.Bold, fontSize = 13.sp)
        }
        // On a wide screen (TV, car) the pitch fits the screen's height instead of its width, so it is seen whole; it can
        // take the remote's focus, so the remote stops on it instead of jumping past it to the lists below.
        // The pitch is as wide as the window allows but never taller than the window (a phone in portrait: full width as
        // always; a TV, a tablet or an unfolded foldable: sized by the window's height so it is seen whole).
        val win = rememberWindowInfo()
        val maxPitchHeight = (win.heightDp - 90).coerceAtLeast(280)
        val pitchMod = Modifier.fillMaxWidth().widthIn(max = (maxPitchHeight * 0.68f).dp).aspectRatio(0.68f)
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        BoxWithConstraints(pitchMod.clip(RoundedCornerShape(16.dp)).background(Color(0xFF1E6B3A))) {
            val w = maxWidth; val hh = maxHeight
            Canvas(Modifier.fillMaxSize()) {
                val line = Color.White.copy(alpha = 0.55f); val st = Stroke(width = 2f)
                drawRect(line, style = st)
                drawLine(line, Offset(0f, size.height / 2), Offset(size.width, size.height / 2), strokeWidth = 2f)
                drawCircle(line, radius = size.width * 0.14f, center = Offset(size.width / 2, size.height / 2), style = st)
                val bw = size.width * 0.5f; val bh = size.height * 0.14f
                drawRect(line, topLeft = Offset((size.width - bw) / 2, 0f), size = androidx.compose.ui.geometry.Size(bw, bh), style = st)
                drawRect(line, topLeft = Offset((size.width - bw) / 2, size.height - bh), size = androidx.compose.ui.geometry.Size(bw, bh), style = st)
            }
            // home: bottom half, own goal at the bottom; away: top half, mirrored
            @Composable fun place(l: TLineup, home: Boolean) = l.starters.forEach { p ->
                if (p.x < 0f || p.y < 0f) return@forEach
                val px = if (home) p.x else 1f - p.x
                val py = if (home) 1f - p.y / 2f else p.y / 2f
                val size = 40.dp
                Column(
                    Modifier.offset(x = w * px - size / 2 - 0.dp, y = hh * py - size / 2).width(size + 24.dp).offset(x = (-12).dp)
                        .focusFrame(RoundedCornerShape(12.dp))
                        .clickable { com.alyoushw.watchhub.data.PlayerInfo.show(com.alyoushw.watchhub.data.PlayerInfo.Ref(p.name, p.id, null, m.leagueSlug)) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(Modifier.size(size).clip(CircleShape).background(if (home) Color(0xFFE8A53A) else Color(0xFF4A8CD0)), contentAlignment = Alignment.Center) {
                        Text(p.number, fontWeight = FontWeight.Bold, color = Color(0xFF1C1206), fontSize = 14.sp)
                        if (p.id > 0) AsyncImage(model = "https://images.fotmob.com/image_resources/playerimages/${p.id}.png", contentDescription = p.name, contentScale = ContentScale.Crop, modifier = Modifier.size(size))
                        else PlayerAvatar(p.name, null, size, m.leagueSlug, clickable = false)
                    }
                    Text(playerName(p.name).substringAfterLast(' '), color = Color.White, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                }
            }
            place(h, true); place(a, false)
        }
        }
    }
}



/**
 * Each goal's own clip from the feed, one clip per goal: the headline names the scorer («Iván Romero scores in the 42'»);
 * a scorer with two goals gets the clip whose minute matches, then the next unused one. Null where there is none
 * (the feed publishes goal clips for the Spanish league; the others get studio talk, which never matches).
 */
internal class GoalRef(val isGoal: Boolean, val player: String, val minute: String, val side: String)

/** A goal's rough time on the clock (kick-off + minute, plus the half-time break). */
private fun goalTime(minute: String, startMs: Long): Long? {
    val nums = Regex("\\d+").findAll(minute).map { it.value.toInt() }.toList()
    val base = nums.firstOrNull() ?: return null
    return startMs + ((base + (if (base > 45) 15 else 0) + (nums.getOrNull(1) ?: 0)) * 60_000L)
}

/** The consonants of a name, so «Watkins» and «واتكينز» both read «tkns». */
private fun nameSkeleton(s: String, arabic: Boolean): String {
    val t = java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").lowercase()
    val sb = StringBuilder()
    for ((i, ch) in t.withIndex()) {
        val c = if (arabic) when (ch) {
            'ب', 'پ' -> 'b'; 'ت', 'ط' -> 't'; 'د', 'ض', 'ذ' -> 'd'; 'ك', 'ق', 'غ', 'گ', 'خ' -> 'k'; 'ج' -> 'j'
            'س', 'ص', 'ز', 'ث', 'ش' -> 's'; 'ف', 'ڤ' -> 'f'; 'ل' -> 'l'; 'م' -> 'm'; 'ن' -> 'n'; 'ر' -> 'r'; else -> null
        } else when (ch) {
            'b', 'p' -> 'b'; 't' -> 't'; 'd' -> 'd'; 'k', 'q', 'g' -> 'k'; 'c' -> if (t.getOrNull(i + 1) in setOf('e', 'i', 'y')) 's' else 'k'
            'j' -> 'j'; 's', 'z', 'x' -> 's'; 'f', 'v' -> 'f'; 'l' -> 'l'; 'm' -> 'm'; 'n' -> 'n'; 'r' -> 'r'; else -> null
        }
        if (c != null && (sb.isEmpty() || sb.last() != c)) sb.append(c)
    }
    return sb.toString()
}

/** The post names this scorer (one of his names, in Arabic letters). */
private fun namesScorer(post: String, player: String): Boolean {
    val keys = player.split(Regex("[\\s-]+")).filter { it.length >= 4 }.map { nameSkeleton(it, false) }.filter { it.length >= 3 }
    if (keys.isEmpty()) return false
    val words = post.split(Regex("[\\s،,.:!؟\"«»]+")).map { nameSkeleton(it.removePrefix("لل").removePrefix("ل"), true) }.filter { it.length >= 3 }
    return keys.any { k -> words.any { w -> w == k || (w.length >= 4 && k.length >= 4 && (w.startsWith(k) || k.startsWith(w))) } }
}

internal fun assignClips(events: List<GoalRef>, videos: List<com.alyoushw.watchhub.data.MatchVideo>, startMs: Long): List<com.alyoushw.watchhub.data.MatchVideo?> {
    fun plain(x: String) = java.text.Normalizer.normalize(x, java.text.Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").lowercase()
    // ESPN's own clips that are not goals (a miss, a goal ruled out by VAR, an interview) are never tied to a goal.
    val clips = videos.filter { it.embed?.startsWith("x:") != true && it.embed?.startsWith("yt:") != true && it.kind != "summary" && it.kind != "other" && !plain(it.title).contains("highlights") }
    // A clip names the scorer in Arabic (beIN, Thmanyah) or in Latin letters (ESPN): either one counts.
    fun named(v: com.alyoushw.watchhub.data.MatchVideo, player: String): Boolean =
        namesScorer(v.title, player) || plain(player).split(Regex("[^a-z]+")).filter { it.length >= 4 }.any { plain(v.title).contains(it) }
    // Posts that carry their time (beIN, Thmanyah on X). A Thmanyah post says which club scored, and sometimes which of
    // its goals it is («ثالث أهداف الهلال») or who scored: it only goes to a goal of that club, never before the goal.
    // A goal ruled out by VAR has no event, so its post is never used.
    val timed = videos.filter { it.kind == "goal" && it.at != null }.sortedBy { it.at }
    val used = HashSet<com.alyoushw.watchhub.data.MatchVideo>()
    val pre = HashMap<Int, com.alyoushw.watchhub.data.MatchVideo>()
    // 0) tied by the server to the goal itself (same minute, same club): first, and never moved to another goal.
    videos.filter { it.kind == "goal" && it.goalMinute.isNotBlank() }.forEach { c ->
        val i = events.indices.firstOrNull { it !in pre && events[it].isGoal && events[it].minute == c.goalMinute && (c.team.isBlank() || events[it].side == c.team) } ?: return@forEach
        pre[i] = c; used += c
    }
    // 1) «the club's n-th goal»: the n-th goal event of that side.
    val count = HashMap<String, Int>()
    val nthOf = events.map { g -> if (g.isGoal && g.side.isNotBlank()) count.merge(g.side, 1, Int::plus)!! else 0 }
    timed.filter { it.nth > 0 && it.team.isNotBlank() }.forEach { c ->
        val i = events.indices.firstOrNull { events[it].side == c.team && nthOf[it] == c.nth } ?: return@forEach
        val t = goalTime(events[i].minute, startMs) ?: return@forEach
        if (i !in pre && c.at!! in (t - 5 * 60_000L)..(t + 6 * 3600_000L)) { pre[i] = c; used += c }
    }
    return events.mapIndexed { i, g ->
        if (!g.isGoal) return@mapIndexed null
        pre[i]?.let { return@mapIndexed it }
        val player = g.player; val minute = g.minute
        val approx = goalTime(minute, startMs)
        if (approx != null) {
            // A post that names another of the match's scorers (and not this one) belongs to that goal, not this one.
            val others = events.filter { it.isGoal && it.player.isNotBlank() && it.player != player }.map { it.player }
            fun fits(c: com.alyoushw.watchhub.data.MatchVideo) = named(c, player) || others.none { o -> named(c, o) }
            val free = timed.filter { (it !in used && it.nth == 0 || it !in used && it.team.isBlank()) && fits(it) }
            // 2) same club, in the half hour after the goal: the one naming the scorer first, else the earliest.
            val bySide = if (g.side.isNotBlank()) free.filter { it.team == g.side && it.at!! in (approx - 5 * 60_000L)..(approx + 30 * 60_000L) } else emptyList()
            val pick = bySide.firstOrNull { named(it, player) } ?: bySide.firstOrNull()
                // 3) beIN's posts (no club given): the first one just before/after the goal's time.
                ?: free.filter { it.team.isBlank() && it.at!! in (approx - 5 * 60_000L)..(approx + 30 * 60_000L) }.let { l -> l.firstOrNull { named(it, player) } ?: l.firstOrNull() }
            pick?.let { used += it; return@mapIndexed it }
        }
        val surname = plain(player).split(Regex("[^a-z]+")).filter { it.length >= 3 }.lastOrNull()
        val min = Regex("\\d+").find(minute)?.value
        fun atMinute(v: com.alyoushw.watchhub.data.MatchVideo) = min != null && Regex("(?<!\\d)$min'").containsMatchIn(v.title)
        val free = clips.filter { it !in used }
        val byName = free.filter { surname != null && plain(it.title).contains(surname) }
        val pick = byName.firstOrNull(::atMinute) ?: byName.firstOrNull { v -> !Regex("\\d+'").containsMatchIn(v.title) } ?: byName.firstOrNull() ?: free.firstOrNull(::atMinute)
        pick?.also { used += it }
    }
}

private fun playClip(context: android.content.Context, v: com.alyoushw.watchhub.data.MatchVideo) {
    // YouTube (the official summaries): in the YouTube app itself, TV app first.
    v.embed?.takeIf { it.startsWith("yt:") && v.urls.isEmpty() }?.let { openYouTube(context, it.substringAfter(':')); return }
    // No playable file (an X post whose video could not be read): an X page is never opened in its place.
    if (v.urls.isEmpty()) { android.widget.Toast.makeText(context, "الفيديو غير متاح حالياً", android.widget.Toast.LENGTH_LONG).show(); return }
    val item = com.alyoushw.watchhub.player.QueueItem(
        v.urls,
        com.alyoushw.watchhub.data.WatchEntry(key = "clip:" + v.urls.first().hashCode(), kind = com.alyoushw.watchhub.data.WatchEntry.MOVIE, itemId = "clip", title = v.title),
        recordHistory = false,
    )
    com.alyoushw.watchhub.player.PlayerActivity.start(context, listOf(item), 0)
}

private fun openYouTube(context: android.content.Context, id: String) {
    val web = android.net.Uri.parse("https://www.youtube.com/watch?v=$id")
    // The TV app (Android TV / Google TV) opens the video from the normal watch link (with «vnd.youtube:» it only opens
    // its home screen); the phone app takes either. Then any app that opens YouTube links, as the last resort.
    val tries = listOf(
        android.content.Intent(android.content.Intent.ACTION_VIEW, web).setPackage("com.google.android.youtube.tv"),
        android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("vnd.youtube:$id")).setPackage("com.google.android.youtube"),
        android.content.Intent(android.content.Intent.ACTION_VIEW, web).setPackage("com.google.android.youtube"),
        android.content.Intent(android.content.Intent.ACTION_VIEW, web),
    )
    for (i in tries) {
        i.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("force_fullscreen", true)
        if (runCatching { context.startActivity(i) }.isSuccess) return
    }
    android.widget.Toast.makeText(context, "ما لقيت تطبيق يفتح يوتيوب", android.widget.Toast.LENGTH_SHORT).show()
}

/** What the events pane needs to play clips and to say, truthfully, why a goal has none. */
private class ClipEnv(val play: (com.alyoushw.watchhub.data.MatchVideo) -> Unit, val loaded: Boolean, val sourcesOk: Boolean)

/**
 * Under a goal with no clip. Not finding a clip does not mean it was not published, so this never says that: it says it is
 * still being looked for, that the source is down for now, or that it was not found YET.
 */
private fun clipNote(g: GoalRef, videos: List<com.alyoushw.watchhub.data.MatchVideo>, assigned: List<com.alyoushw.watchhub.data.MatchVideo?>, startMs: Long, env: ClipEnv): String? {
    val t = goalTime(g.minute, startMs) ?: return null
    // The server keeps looking for a day and a half after the goal (every minute while the match is on or just over).
    return if (!env.loaded || System.currentTimeMillis() < t + 36 * 3600_000L) "جاري البحث عن الفيديو"
    else "لم يتم العثور على فيديو في المصادر المتاحة"
}

/**
 * The match summaries, found on their own (never tied to the goal clips): ESPN's recap plays in the app's player; beIN's and
 * Thmanyah's YouTube summaries open in the YouTube app. Every one found gets its button, as soon as it is found.
 */
@Composable
private fun SummaryButton(videos: List<com.alyoushw.watchhub.data.MatchVideo>, env: ClipEnv, m: LiveMatch) {
    val found = videos.filter { it.kind == "summary" || it.kind == "summary2" || (it.embed == null && it.title.contains("highlights", ignoreCase = true) && it.kind != "goal") }
        .distinctBy { it.embed ?: it.urls.firstOrNull() ?: it.title }
        .sortedBy { if (it.embed == null) 0 else 1 }   // the app's own player first
    if (found.isEmpty()) {
        // Finished a while ago and none found yet: say it is being looked for (for 24 hours), not that there is none.
        if (m.state == "post") {
            Text(if (System.currentTimeMillis() - m.startMs < 40 * 3600_000L) "جاري البحث عن ملخص المباراة…" else "لم يتم العثور على ملخص في المصادر المتاحة",
                fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 18.dp))
        }
        return
    }
    found.take(3).forEach { v ->
        val label = when {
            v.embed == null -> "▶ ملخص المباراة"
            v.kind == "summary2" -> "▶ ملخص المباراة · ثمانية"
            v.title.startsWith("أهداف") -> "▶ أهداف المباراة · ثمانية"
            else -> "▶ ملخص المباراة · يوتيوب"
        }
        androidx.compose.material3.OutlinedButton(onClick = { env.play(v) }, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).focusFrame()) {
            Text(label, fontWeight = FontWeight.Bold)
        }
    }
}
