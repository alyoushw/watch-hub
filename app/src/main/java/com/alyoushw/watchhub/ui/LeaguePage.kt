package com.alyoushw.watchhub.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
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
import com.alyoushw.watchhub.data.LiveMatch
import com.alyoushw.watchhub.data.ScoresApi
import com.alyoushw.watchhub.data.TifoApi
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * The league's own page (Tifo's open data: table, matches, players, transfers, team of the round), opened from a league
 * name anywhere in the matches tab or from a match page.
 */
private class LTeam(val id: Int, val name: String, val nameAr: String, val logo: String?)

private fun JSONObject.team(): LTeam = LTeam(optInt("id"), optString("name"), optString("name_ar").ifBlank { optString("name") }, optString("logo").ifBlank { null })
private fun JSONArray?.objs(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }
private fun en(s: String) = java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").lowercase()
    .replace(Regex("\\b(fc|cf|sc|afc|club)\\b"), "").replace(Regex("[^a-z0-9]"), "")
private fun sameTeam(a: String, b: String): Boolean { val x = en(a); val y = en(b); return x.length >= 3 && y.length >= 3 && (x == y || x.contains(y) || y.contains(x)) }

@Composable
internal fun LeaguePage(
    slug: String, comp: Int, followed: Boolean, onFollow: () -> Unit, matches: List<LiveMatch>,
    onClub: (ClubRef) -> Unit, onOpenDetails: (LiveMatch) -> Unit, onClose: () -> Unit, marks: Set<String> = emptySet(),
    onSwitch: ((String) -> Unit)? = null,
) {
    var standings by remember(comp) { mutableStateOf<JSONObject?>(null) }
    var fixtures by remember(comp) { mutableStateOf<JSONObject?>(null) }
    var players by remember(comp) { mutableStateOf<JSONObject?>(null) }
    var transfers by remember(comp) { mutableStateOf<JSONObject?>(null) }
    var tor by remember(comp) { mutableStateOf<JSONObject?>(null) }
    var board by remember(slug) { mutableStateOf(matches.filter { it.leagueSlug == slug }) }
    // The events of the matches on now (goals and their assists), so the scorers' lists move with the games.
    var liveEvents by remember(slug) { mutableStateOf<List<com.alyoushw.watchhub.data.TimelineEvent>>(emptyList()) }
    var tab by remember { mutableIntStateOf(0) }
    LaunchedEffect(comp) {
        standings = TifoApi.file("comp/$comp/standings.json")
        fixtures = TifoApi.file("comp/$comp/fixtures.json", 2 * 60_000L)
    }
    // The league's matches, read again every minute while one is on (live scores move the table below in real time), and the
    // table itself every few minutes (the final standings after a match).
    LaunchedEffect(slug) {
        val l = ScoresApi.league(slug)
        while (true) {
            com.alyoushw.watchhub.AppVisible.waitShown()
            if (l != null) runCatching { ScoresApi.fetchMonths(7, listOf(l)) }.getOrNull()?.let { list -> board = list.filter { it.leagueSlug == slug } }
            liveEvents = board.filter(::countsLive).flatMap { m ->
                runCatching { ScoresApi.details(m.leagueSlug, m.id, m.homeId, m.state == "post")?.events.orEmpty() }.getOrDefault(emptyList())
            }
            val now = System.currentTimeMillis()
            val busy = board.any { countsLive(it) || (it.state == "pre" && it.startMs - now < 15 * 60_000L && it.startMs > now - 3 * 3600_000L) }
            kotlinx.coroutines.delay(if (busy) 45_000L else 5 * 60_000L)
            // The official table is read again as soon as nothing is being played (a finished match stays counted until it is in it).
            if (board.none { it.state == "in" }) standings = TifoApi.file("comp/$comp/standings.json", 5 * 60_000L) ?: standings
            if (!busy && players != null) players = TifoApi.file("comp/$comp/players.json", 10 * 60_000L) ?: players
        }
    }
    LaunchedEffect(comp, tab) {
        when (tab) {
            2 -> if (players == null) players = TifoApi.file("comp/$comp/players.json", 60 * 60_000L)
            3 -> if (transfers == null) transfers = TifoApi.file("comp/$comp/transfers.json", 60 * 60_000L)
            4 -> if (tor == null) tor = TifoApi.file("comp/$comp/team-of-round.json", 60 * 60_000L)
        }
    }
    // Clubs of the league by Tifo id (names, crests), for every tab.
    val teams = remember(standings, fixtures) {
        val m = HashMap<Int, LTeam>()
        standings?.optJSONArray("groups").objs().forEach { g -> g.optJSONArray("rows").objs().forEach { r -> r.optJSONObject("team")?.team()?.let { m[it.id] = it } } }
        fixtures?.optJSONArray("matches").objs().forEach { x -> listOf("home", "away").forEach { k -> x.optJSONObject(k)?.team()?.let { t -> m.putIfAbsent(t.id, t) } } }
        m
    }
    // A Tifo club -> the same club in the app (ESPN ids), through the matches already loaded.
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    fun openClub(t: LTeam) {
        val hit = board.firstNotNullOfOrNull { b ->
            when {
                sameTeam(b.homeEn, t.name) -> ClubRef(slug, b.homeId, b.home, b.homeLogo)
                sameTeam(b.awayEn, t.name) -> ClubRef(slug, b.awayId, b.away, b.awayLogo)
                else -> null
            }
        }
        if (hit != null) { onClub(hit); return }
        // Not in the loaded matches: the league's club list (Arabic names), then the club's page.
        scope.launch {
            fun ar(s: String) = s.replace(Regex("[\\u064B-\\u0652ـ]"), "").replace(Regex("[أإآ]"), "ا").replace('ى', 'ي').replace('ة', 'ه').replace(" ", "").removePrefix("ال")
            val list = runCatching { ScoresApi.teams(slug) }.getOrDefault(emptyList())
            val ti = list.firstOrNull { ar(it.name) == ar(t.nameAr) } ?: list.firstOrNull { ar(it.name).length >= 3 && (ar(it.name).contains(ar(t.nameAr)) || ar(t.nameAr).contains(ar(it.name))) }
            if (ti != null) onClub(ClubRef(slug, ti.id, ti.name, ti.logo))
        }
    }
    fun openMatch(x: JSONObject) {
        val ko = runCatching { Instant.parse(x.optString("kickoff_utc")).toEpochMilli() }.getOrNull() ?: return
        val h = x.optJSONObject("home")?.optString("name").orEmpty(); val a = x.optJSONObject("away")?.optString("name").orEmpty()
        board.firstOrNull { b -> kotlin.math.abs(b.startMs - ko) < 45 * 60_000L && (sameTeam(b.homeEn, h) || sameTeam(b.awayEn, a)) }?.let(onOpenDetails)
    }
    val info = ScoresApi.league(slug)
    val season = fixtures?.optString("season")?.ifBlank { null } ?: standings?.optString("season")?.ifBlank { null }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize().steeringKeys(), color = MaterialTheme.colorScheme.background) {
            val listState = androidx.compose.foundation.lazy.rememberLazyListState()
            LazyColumn(Modifier.fillMaxSize().tvScrollAssist(listState), state = listState, contentPadding = PaddingValues(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item(key = "head") {
                    val sub = listOfNotNull(
                        fixtures?.optJSONArray("matches").objs().firstOrNull()?.optString("comp_name_ar")?.takeIf { it.isNotBlank() && it != info?.name },
                        season,
                    ).joinToString(" · ")
                    LeagueBanner(slug, info?.name ?: board.firstOrNull()?.league.orEmpty(), sub, followed, onFollow, onClose)
                }
                // The leagues, to switch between them without leaving this page.
                if (onSwitch != null) item(key = "leagues") {
                    LazyRow(contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(ScoresApi.leagues.filter { TifoApi.compOf.containsKey(it.slug) }) { l ->
                            val on = l.slug == slug
                            Row(
                                Modifier.focusFrame().clip(RoundedCornerShape(50)).background(if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainer)
                                    .clickable { if (!on) onSwitch(l.slug) }.padding(horizontal = 12.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                ScoresApi.leagueLogos[l.slug]?.let { TeamLogo(it, "", 18.dp) }
                                Text(l.name, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = if (on) Color(0xFF1C1206) else MaterialTheme.colorScheme.onSurface)
                            }
                        }
                    }
                }
                item(key = "tabs") {
                    FramedTabs(listOf("جدول الترتيب", "المباريات", "إحصائيات اللاعبين", "الانتقالات", "فريق الجولة", "إحصائيات الفرق"), tab) { tab = it }
                }
                when (tab) {
                    0 -> item(key = "table") { TablePane(standings, teams, marks, board.filter(::inLiveTable)) { openClub(it) } }
                    1 -> item(key = "fixtures") { FixturesPane(fixtures, teams, { openMatch(it) }) }
                    2 -> item(key = "players") { PlayersPane(players, teams, slug, liveEvents) }
                    3 -> item(key = "transfers") { TransfersPane(transfers) }
                    4 -> item(key = "tor") { TeamOfRoundPane(tor, teams, slug) }
                    else -> item(key = "teamstats") { TeamStatsPane(standings, teams) { openClub(it) } }
                }
            }
        }
    }
}

@Composable
private fun Box2(readOnly: Boolean = false, content: @Composable () -> Unit) {
    // A card with nothing to press (a transfer) still takes the remote's focus on TV, so the remote steps through the list.
    val tvStop = if (readOnly && isTv()) Modifier.focusFrame(RoundedCornerShape(20.dp)).focusable() else Modifier
    Column(
        Modifier.padding(horizontal = 12.dp).fillMaxWidth().then(tvStop).clip(RoundedCornerShape(20.dp)).background(MaterialTheme.colorScheme.surfaceContainer).padding(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) { content() }
}

@Composable
private fun Chips(options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    Row(Modifier.padding(horizontal = 12.dp).clip(RoundedCornerShape(50)).background(MaterialTheme.colorScheme.surfaceContainer)) {
        options.forEachIndexed { i, o ->
            Text(
                o, fontWeight = if (i == selected) FontWeight.Bold else FontWeight.Normal,
                modifier = Modifier.focusFrame().clip(RoundedCornerShape(50)).background(if (i == selected) MaterialTheme.colorScheme.surfaceVariant else Color.Transparent)
                    .clickable { onSelect(i) }.padding(horizontal = 16.dp, vertical = 9.dp),
            )
        }
    }
}

@Composable
private fun Loading(data: Any?) {
    Text(if (data == null) "جاري التحميل…" else "ما فيه بيانات لهذي البطولة.", Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
}

private fun colorOf(hex: String?): Color? = runCatching { Color(android.graphics.Color.parseColor(hex)) }.getOrNull()

@Composable
private fun TablePane(standings: JSONObject?, teams: Map<Int, LTeam>, marks: Set<String>, live: List<LiveMatch> = emptyList(), onClub: (LTeam) -> Unit) {
    val groups = standings?.optJSONArray("groups").objs()
    if (groups.isEmpty()) { Loading(standings); return }
    // Opened from a match: its two clubs are marked, with a short pulse to catch the eye.
    val pulse = remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(marks) {
        if (marks.isEmpty()) return@LaunchedEffect
        repeat(3) {
            pulse.animateTo(1f, androidx.compose.animation.core.tween(450))
            pulse.animateTo(0.35f, androidx.compose.animation.core.tween(450))
        }
        pulse.animateTo(0.55f, androidx.compose.animation.core.tween(300))
    }
    val markColor = MaterialTheme.colorScheme.primary
    // مختصر / كامل / النتائج — a narrow phone starts on the short table (the full one is too wide for it).
    val narrow = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp < 600
    var mode by remember { mutableIntStateOf(if (narrow) 0 else 1) }
    var where by remember { mutableIntStateOf(0) }    // الإجمالي / أرضه / خارج أرضه
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Chips(listOf("مختصر", "كامل", "النتائج"), mode) { mode = it }
        Chips(listOf("الإجمالي", "على أرضه", "خارج أرضه"), where) { where = it }
        groups.forEach { g ->
            val rawRows = g.optJSONArray(listOf("rows", "home_rows", "away_rows")[where]).objs().ifEmpty { g.optJSONArray("rows").objs() }
            // Live table: a club playing now counts its match as it stands (points, goals, played), and the table is ordered again.
            val rows = rawRows.mapNotNull { r ->
                val t = r.optJSONObject("team")?.team() ?: return@mapNotNull null
                var played = r.optInt("played"); var won = r.optInt("won"); var drawn = r.optInt("drawn"); var lost = r.optInt("lost")
                var gf = r.optInt("gf"); var ga = r.optInt("ga"); var pts = r.optInt("pts")
                val m = live.firstOrNull { sameTeam(it.homeEn, t.name) || sameTeam(it.awayEn, t.name) }
                val home = m != null && sameTeam(m.homeEn, t.name)
                // A finished match counts until the official table has it (the club's played count moves), however long that takes.
                val baseKey = m?.let { "${it.id}|${t.name}" }
                if (m != null && m.state == "in") LiveTableBase.played.putIfAbsent(baseKey!!, played)
                val official = m != null && m.state == "post" &&
                    (LiveTableBase.played[baseKey]?.let { played > it } ?: (System.currentTimeMillis() - m.startMs > 3 * 3600_000L))
                val counts = m != null && !official && (where == 0 || (where == 1 && home) || (where == 2 && !home))
                if (m != null && counts) {
                    val mine = (if (home) m.homeScore else m.awayScore).toIntOrNull() ?: 0
                    val theirs = (if (home) m.awayScore else m.homeScore).toIntOrNull() ?: 0
                    played++; gf += mine; ga += theirs
                    when { mine > theirs -> { won++; pts += 3 }; mine == theirs -> { drawn++; pts += 1 }; else -> lost++ }
                }
                TableRow(r, t, played, won, drawn, lost, gf, ga, pts, if (counts) m else null)
            }.let { list -> if (live.isEmpty()) list else list.sortedWith(compareByDescending<TableRow> { it.pts }.thenByDescending { it.gf - it.ga }.thenByDescending { it.gf }) }
            Box2 {
                g.optString("name").takeIf { it.isNotBlank() && it != "null" }?.let { Text(it, Modifier.padding(horizontal = 14.dp, vertical = 6.dp), fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary) }
                if (rows.any { it.live != null }) Text("● الترتيب مباشر: يتغيّر مع نتائج المباريات الجارية", Modifier.padding(horizontal = 14.dp), fontSize = 11.sp, color = Color(0xFFFF5252))
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("#", Modifier.width(28.dp), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("فريق", Modifier.weight(1f), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    val cols = when (mode) { 0 -> listOf("م", "فارق", "ن"); 1 -> listOf("م", "ف", "ت", "خ", "+/-", "فارق", "ن"); else -> listOf("آخر 5") }
                    cols.forEach { Text(it, Modifier.width(if (mode == 2) 130.dp else if (it == "+/-") 48.dp else 30.dp), fontSize = 12.sp, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
                rows.forEachIndexed { index, row ->
                    val r = row.r; val t = row.t
                    val zone = colorOf(r.optJSONObject("zone")?.optString("color"))
                    val marked = marks.any { sameTeam(it, t.name) }
                    val liveColor = Color(0xFFFF5252)
                    Row(
                        Modifier.fillMaxWidth().focusFrame(RoundedCornerShape(10.dp)).clip(RoundedCornerShape(10.dp))
                            .background(if (marked) markColor.copy(alpha = 0.12f + 0.25f * pulse.value) else if (row.live != null) liveColor.copy(alpha = 0.08f) else Color.Transparent)
                            .clickable { onClub(teams[t.id] ?: t) }.padding(horizontal = 8.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.width(4.dp).height(28.dp).clip(RoundedCornerShape(2.dp)).background(if (where == 0 && zone != null) zone else Color.Transparent))
                        Text((if (live.isEmpty()) r.optInt("rank") else index + 1).toString(), Modifier.width(28.dp), textAlign = TextAlign.Center, fontWeight = FontWeight.Bold)
                        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TeamLogo(t.logo, t.nameAr, 24.dp)
                            Text(t.nameAr, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 15.sp, fontWeight = if (marked || row.live != null) FontWeight.Bold else FontWeight.Normal, modifier = Modifier.weight(1f, fill = false))
                            row.live?.let { m -> Text((if (m.state == "post") "انتهت " else "● ") + "${m.homeScore} - ${m.awayScore}", fontSize = 11.sp, color = liveColor, fontWeight = FontWeight.Bold, maxLines = 1) }
                            if (marked && row.live == null) Text("● المباراة", fontSize = 10.sp, color = markColor)
                        }
                        val gdv = row.gf - row.ga
                        val gd = if (r.has("gd") && row.live == null) r.optInt("gd").let { if (it > 0) "+$it" else "$it" } else if (gdv > 0) "+$gdv" else "$gdv"
                        val vals = when (mode) {
                            0 -> listOf("${row.played}", gd, "${row.pts}")
                            1 -> listOf("${row.played}", "${row.won}", "${row.drawn}", "${row.lost}", "${row.gf}-${row.ga}", gd, "${row.pts}")
                            else -> emptyList()
                        }
                        if (mode == 2) Row(Modifier.width(130.dp), horizontalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterHorizontally)) {
                            r.optJSONArray("form")?.let { f -> (0 until f.length()).map { f.optString(it) } }.orEmpty().forEach { x ->
                                Text(
                                    when (x) { "W" -> "ف"; "D" -> "ت"; "L" -> "خ"; else -> x }, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color.White, textAlign = TextAlign.Center,
                                    modifier = Modifier.size(22.dp).clip(RoundedCornerShape(6.dp)).background(when (x) { "W" -> Color(0xFF2AD572); "L" -> Color(0xFFFF4646); else -> Color(0xFF8A8A8E) }).padding(top = 3.dp),
                                )
                            }
                        }
                        vals.forEachIndexed { i, v ->
                            Text(v, Modifier.width(if (mode == 1 && i == 4) 48.dp else 30.dp), textAlign = TextAlign.Center, fontSize = 14.sp,
                                fontWeight = if (i == vals.lastIndex) FontWeight.Bold else FontWeight.Normal,
                                color = if (row.live != null && i == vals.lastIndex) liveColor else Color.Unspecified)
                        }
                    }
                }
            }
        }
        // What the colours mean.
        standings?.optJSONArray("legend").objs().takeIf { it.isNotEmpty() }?.let { legend ->
            Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                legend.forEach { l ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(Modifier.size(10.dp).clip(RoundedCornerShape(5.dp)).background(colorOf(l.optString("color")) ?: Color.Gray))
                        Text(zoneAr(l.optString("label")), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

private fun zoneAr(s: String): String = when {
    s.contains("Champions League", true) && s.contains("qual", true) -> "تصفيات دوري الأبطال"
    s.contains("Champions League", true) -> "دوري الأبطال"
    s.contains("Europa League", true) -> "الدوري الأوروبي"
    s.contains("Conference", true) -> "دوري المؤتمر"
    s.contains("Relegation", true) && s.contains("play", true) -> "ملحق الهبوط"
    s.contains("Relegation", true) -> "الهبوط"
    s.contains("Playoff", true) || s.contains("Play-off", true) -> "الملحق"
    s.contains("Elite", true) -> "دوري أبطال آسيا للنخبة"
    s.contains("AFC", true) -> "البطولات الآسيوية"
    else -> s
}

private val dayFmt = DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.forLanguageTag("ar-u-nu-latn"))

@Composable
private fun FixturesPane(fixtures: JSONObject?, teams: Map<Int, LTeam>, onMatch: (JSONObject) -> Unit) {
    val all = fixtures?.optJSONArray("matches").objs()
    if (all.isEmpty()) { Loading(fixtures); return }
    var by by remember { mutableIntStateOf(0) }    // التاريخ / جولة / فريق
    val zone = ZoneId.systemDefault()
    val rounds = remember(all) { all.map { it.optString("round_ar").ifBlank { it.optString("round") } }.distinct() }
    val nextRound = fixtures?.optString("next_round")?.takeIf { it.isNotBlank() && it != "null" }
    var round by remember(all) {
        mutableIntStateOf(rounds.indexOfFirst { r -> all.any { (it.optString("round_ar").ifBlank { it.optString("round") }) == r && it.optString("status") != "finished" } }.takeIf { it >= 0 }
            ?: nextRound?.let { n -> rounds.indexOfFirst { it.endsWith(" $n") || it == n } }?.takeIf { it >= 0 } ?: (rounds.size - 1).coerceAtLeast(0))
    }
    val teamList = remember(teams) { teams.values.sortedBy { it.nameAr } }
    var team by remember { mutableStateOf<LTeam?>(null) }
    var dayOffset by remember { mutableIntStateOf(0) }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Chips(listOf("التاريخ", "جولة", "فريق"), by) { by = it }
        val shown: List<JSONObject> = when (by) {
            0 -> {
                // Days that have matches, from the nearest one; arrows move a day at a time.
                val days = all.mapNotNull { x -> runCatching { Instant.parse(x.optString("kickoff_utc")).atZone(zone).toLocalDate() }.getOrNull() }.distinct().sorted()
                val today = java.time.LocalDate.now(zone)
                val start = days.indexOfFirst { !it.isBefore(today) }.takeIf { it >= 0 } ?: (days.size - 1)
                val idx = (start + dayOffset).coerceIn(0, (days.size - 1).coerceAtLeast(0))
                val d = days.getOrNull(idx)
                Stepper(when (d) { null -> "—"; today -> "اليوم"; today.plusDays(1) -> "بكرة"; today.minusDays(1) -> "أمس"; else -> d.format(dayFmt) },
                    onPrev = { if (idx > 0) dayOffset-- }, onNext = { if (idx < days.size - 1) dayOffset++ })
                all.filter { x -> runCatching { Instant.parse(x.optString("kickoff_utc")).atZone(zone).toLocalDate() }.getOrNull() == d }
            }
            1 -> {
                Stepper(rounds.getOrNull(round).orEmpty(), onPrev = { if (round > 0) round-- }, onNext = { if (round < rounds.size - 1) round++ })
                all.filter { (it.optString("round_ar").ifBlank { it.optString("round") }) == rounds.getOrNull(round) }
            }
            else -> {
                LazyRow(contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(teamList) { t ->
                        Row(
                            Modifier.focusFrame().clip(RoundedCornerShape(50)).background(if (team?.id == t.id) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.surfaceContainer)
                                .clickable { team = t }.padding(horizontal = 12.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) { TeamLogo(t.logo, t.nameAr, 20.dp); Text(t.nameAr, fontSize = 13.sp) }
                    }
                }
                val t = team
                if (t == null) emptyList() else all.filter { it.optJSONObject("home")?.optInt("id") == t.id || it.optJSONObject("away")?.optInt("id") == t.id }
            }
        }
        if (shown.isEmpty()) Text(if (by == 2 && team == null) "اختر فريق." else "ما فيه مباريات.", Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        else Box2 {
            var lastDay: java.time.LocalDate? = null
            shown.sortedBy { it.optString("kickoff_utc") }.forEach { x ->
                val ko = runCatching { Instant.parse(x.optString("kickoff_utc")).atZone(zone) }.getOrNull()
                if (by != 0 && ko != null && ko.toLocalDate() != lastDay) {
                    lastDay = ko.toLocalDate()
                    Text(ko.toLocalDate().format(dayFmt), Modifier.padding(horizontal = 14.dp, vertical = 6.dp), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                FixtureRow(x, ko?.toInstant()?.toEpochMilli()) { onMatch(x) }
            }
        }
    }
}

@Composable
private fun Stepper(label: String, onPrev: () -> Unit, onNext: () -> Unit) {
    Row(Modifier.padding(horizontal = 12.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        TextButton(modifier = Modifier.focusFrame(), onClick = onPrev) { Text("›", fontSize = 22.sp) }
        Text(label, Modifier.weight(1f), textAlign = TextAlign.Center, fontWeight = FontWeight.Bold)
        TextButton(modifier = Modifier.focusFrame(), onClick = onNext) { Text("‹", fontSize = 22.sp) }
    }
}

@Composable
private fun FixtureRow(x: JSONObject, ko: Long?, onClick: () -> Unit) {
    val h = x.optJSONObject("home")?.team(); val a = x.optJSONObject("away")?.team()
    val status = x.optString("status")
    val sc = x.optJSONObject("score")
    val played = sc != null && !sc.isNull("home") && status != "scheduled" && status != "notstarted"
    val live = status == "live" || status == "inprogress" || (!x.isNull("minute") && status != "finished")
    Row(
        Modifier.fillMaxWidth().focusFrame(RoundedCornerShape(10.dp)).clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
            Text(h?.nameAr.orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.End, modifier = Modifier.weight(1f, fill = false))
            TeamLogo(h?.logo, h?.nameAr.orEmpty(), 26.dp)
        }
        Column(Modifier.width(86.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                if (played) "${sc!!.optInt("home")} - ${sc.optInt("away")}" else if (x.optBoolean("time_tbd")) "—" else ko?.let { clock(it) } ?: "—",
                fontWeight = FontWeight.Bold, fontSize = 16.sp, color = if (live) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            )
            if (live) Text(x.optString("minute").takeIf { it.isNotBlank() && it != "null" }?.let { "$it'" } ?: "مباشر", fontSize = 11.sp, color = MaterialTheme.colorScheme.primary)
            else if (!x.isNull("penalties")) x.optJSONObject("penalties")?.let { Text("ترجيح ${it.optInt("home")}-${it.optInt("away")}", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TeamLogo(a?.logo, a?.nameAr.orEmpty(), 26.dp)
            Text(a?.nameAr.orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun PlayersPane(players: JSONObject?, teams: Map<Int, LTeam>, slug: String, liveEvents: List<com.alyoushw.watchhub.data.TimelineEvent> = emptyList()) {
    val list = players?.optJSONObject("players")
    if (list == null || list.length() == 0) { Loading(players); return }
    val all = remember(list) { list.keys().asSequence().mapNotNull { k -> list.optJSONObject(k)?.also { o -> k.toLongOrNull()?.let { o.put("_id", it) } } }.toList() }
    // Goals and assists in the matches on now, added to the season's numbers (an own goal counts for nobody).
    fun pkey(n: String) = java.text.Normalizer.normalize(n, java.text.Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").lowercase().replace(Regex("[^a-z ]"), "").trim()
    fun samePlayer(a: String, b: String): Boolean {
        val x = pkey(a); val y = pkey(b)
        if (x.isEmpty() || y.isEmpty()) return false
        if (x == y) return true
        val xl = x.substringAfterLast(' '); val yl = y.substringAfterLast(' ')
        return xl.length >= 3 && xl == yl && x.first() == y.first()
    }
    val goalKinds = setOf("هدف", "ركلة جزاء (هدف)", "هدف برأسية", "هدف من ركلة حرة")
    val liveGoals = liveEvents.filter { it.kind in goalKinds }.map { it.player }
    val liveAssists = liveEvents.filter { it.kind in goalKinds && it.kind != "ركلة جزاء (هدف)" }.mapNotNull { it.other }
    fun extra(p: JSONObject, key: String): Int {
        val n = p.optString("name")
        val g = liveGoals.count { samePlayer(it, n) }; val a = liveAssists.count { samePlayer(it, n) }
        return when (key) { "goals" -> g; "goal_assist" -> a; "_goals_and_goal_assist" -> g + a; else -> 0 }
    }
    var open by remember { mutableStateOf<String?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        listOf(
            "goals" to "الأهداف", "goal_assist" to "صناعة الأهداف", "_goals_and_goal_assist" to "المساهمات التهديفية",
            "rating" to "أعلى تقييم", "expected_goals" to "الأهداف المتوقعة (xG)",
        ).forEach { (key, title) ->
            fun value(p: JSONObject) = (p.optJSONObject("stats")?.optJSONObject(key)?.optDouble("value") ?: 0.0) + extra(p, key)
            val ranked = all.filter { it.optJSONObject("stats")?.optJSONObject(key)?.has("value") == true || extra(it, key) > 0 }
                .sortedByDescending { value(it) }
            if (ranked.isEmpty()) return@forEach
            val expanded = open == key
            Box2 {
                Row(
                    Modifier.fillMaxWidth().focusFrame(RoundedCornerShape(10.dp)).clickable { open = if (expanded) null else key }.padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(title, Modifier.weight(1f), fontWeight = FontWeight.Bold, fontSize = 17.sp)
                    Text(if (expanded) "⌃" else "‹", fontSize = 20.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                ranked.take(if (expanded) 20 else 3).forEachIndexed { i, p ->
                    val t = teams[p.optInt("team")]
                    val v = value(p)
                    val liveAdd = extra(p, key)
                    val pid = p.optLong("_id").takeIf { it > 0 }
                    Row(
                        Modifier.fillMaxWidth().focusFrame(RoundedCornerShape(10.dp)).clickable { com.alyoushw.watchhub.data.PlayerInfo.show(com.alyoushw.watchhub.data.PlayerInfo.Ref(p.optString("name"), pid, null, slug)) }
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text("${i + 1}", Modifier.width(22.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Box(contentAlignment = Alignment.BottomStart) {
                            PlayerAvatar(p.optString("name"), pid, 40.dp, slug, clickable = false)
                            TeamLogo(t?.logo, t?.nameAr.orEmpty(), 16.dp)
                        }
                        Column(Modifier.weight(1f)) {
                            Text(playerName(p.optString("name")), maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 15.sp)
                            t?.let { Text(it.nameAr, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                            if (liveAdd > 0) Text("● +$liveAdd في مباراة اليوم", fontSize = 11.sp, color = Color(0xFFFF5252), fontWeight = FontWeight.Bold)
                        }
                        Text(
                            if (v % 1.0 == 0.0) v.toInt().toString() else String.format(Locale.ENGLISH, "%.1f", v), fontWeight = FontWeight.Bold,
                            color = if (i == 0) Color.White else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.clip(RoundedCornerShape(50)).background(if (i == 0) MaterialTheme.colorScheme.primary else Color.Transparent).padding(horizontal = 10.dp, vertical = 3.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TransfersPane(transfers: JSONObject?) {
    val byTeam = transfers?.optJSONObject("teams")
    if (byTeam == null || byTeam.length() == 0) { Loading(transfers); return }
    var dir by remember { mutableIntStateOf(0) }   // القادمون / المغادرون
    val rows = remember(byTeam, dir) {
        byTeam.keys().asSequence().flatMap { k -> byTeam.optJSONObject(k)?.optJSONArray(if (dir == 0) "in" else "out").objs().asSequence() }
            .distinctBy { it.optJSONObject("player")?.optInt("id").toString() + it.optString("date") }
            .sortedByDescending { it.optString("date") }.take(80).toList()
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Chips(listOf("اللاعبون القادمون", "اللاعبون المغادرون"), dir) { dir = it }
        if (rows.isEmpty()) Text("ما فيه انتقالات.", Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        rows.forEach { r ->
            val from = r.optJSONObject("from")?.team(); val to = r.optJSONObject("to")?.team()
            val date = runCatching { Instant.parse(r.optString("date")).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.forLanguageTag("ar-u-nu-latn"))) }.getOrNull().orEmpty()
            val fee = when {
                r.optBoolean("loan") -> "إعارة"
                r.optBoolean("free_agent") -> "انتقال حر"
                !r.isNull("fee_eur") && r.optDouble("fee_eur") > 0 -> "€" + String.format(Locale.ENGLISH, "%.1f", r.optDouble("fee_eur") / 1_000_000).removeSuffix(".0") + " مليون"
                r.optBoolean("extension") -> "تمديد عقد"
                else -> null
            }
            Box2(readOnly = true) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(r.optJSONObject("player")?.optString("name").orEmpty(), fontWeight = FontWeight.Bold, fontSize = 16.sp)
                        Text(listOfNotNull(r.optString("position").takeIf { it.isNotBlank() && it != "null" }, fee).joinToString(" · "), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text(date, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ClubChip(from, Modifier.weight(1f))
                    Text("←", fontSize = 18.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    ClubChip(to, Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun ClubChip(t: LTeam?, modifier: Modifier) {
    Row(
        modifier.clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)).padding(horizontal = 10.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        TeamLogo(t?.logo, t?.nameAr.orEmpty(), 24.dp)
        Text(t?.nameAr ?: "—", maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 14.sp)
    }
}

@Composable
private fun TeamOfRoundPane(tor: JSONObject?, teams: Map<Int, LTeam>, slug: String) {
    val rounds = tor?.optJSONObject("rounds")
    if (rounds == null || rounds.length() == 0) { Loading(tor); return }
    val keys = remember(rounds) { rounds.keys().asSequence().toList().sortedBy { it.toIntOrNull() ?: Int.MAX_VALUE } }
    var idx by remember(keys) { mutableIntStateOf(keys.size - 1) }
    val r = rounds.optJSONObject(keys[idx.coerceIn(0, keys.size - 1)]) ?: return
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Stepper("الجولة ${keys[idx]}" + (r.optString("formation").takeIf { it.isNotBlank() }?.let { " · $it" } ?: ""), onPrev = { if (idx > 0) idx-- }, onNext = { if (idx < keys.size - 1) idx++ })
        val ps = r.optJSONArray("players").objs()
        // On a pitch, forwards at the top.
        Column(
            Modifier.padding(horizontal = 12.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Color(0xFF1E5E34)).padding(vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            listOf("FW", "MF", "DF", "GK").forEach { role ->
                val line = ps.filter { it.optString("role") == role }
                if (line.isNotEmpty()) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    line.forEach { p ->
                        val t = teams[p.optInt("team")]
                        Column(
                            Modifier.width(84.dp).focusFrame(RoundedCornerShape(12.dp)).clickable { com.alyoushw.watchhub.data.PlayerInfo.show(com.alyoushw.watchhub.data.PlayerInfo.Ref(p.optString("name"), p.optLong("id"), null, slug)) },
                            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Box(contentAlignment = Alignment.BottomStart) {
                                PlayerAvatar(p.optString("name"), p.optLong("id"), 48.dp, slug, clickable = false)
                                TeamLogo(t?.logo, t?.nameAr.orEmpty(), 18.dp)
                            }
                            Text(
                                String.format(Locale.ENGLISH, "%.1f", p.optDouble("rating")), fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color.White,
                                modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(Color(0xFF2AD572)).padding(horizontal = 5.dp, vertical = 1.dp),
                            )
                            Text(playerName(p.optString("name")).split(" ").last(), fontSize = 12.sp, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TeamStatsPane(standings: JSONObject?, teams: Map<Int, LTeam>, onClub: (LTeam) -> Unit) {
    val rows = standings?.optJSONArray("groups").objs().flatMap { it.optJSONArray("rows").objs() }
    if (rows.isEmpty()) { Loading(standings); return }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        listOf<Triple<String, (JSONObject) -> Double, Boolean>>(
            Triple("أقوى هجوم (الأهداف)", { r: JSONObject -> r.optInt("gf").toDouble() }, true),
            Triple("أقوى دفاع (أقل استقبال)", { r: JSONObject -> r.optInt("ga").toDouble() }, false),
            Triple("أكثر انتصارات", { r: JSONObject -> r.optInt("won").toDouble() }, true),
            Triple("أكثر تعادلات", { r: JSONObject -> r.optInt("drawn").toDouble() }, true),
            Triple("معدل الأهداف في المباراة", { r: JSONObject -> if (r.optInt("played") == 0) 0.0 else r.optInt("gf").toDouble() / r.optInt("played") }, true),
        ).forEach { (title, f, desc) ->
            val ranked = if (desc) rows.sortedByDescending(f) else rows.sortedBy(f)
            Box2 {
                Text(title, Modifier.padding(horizontal = 14.dp, vertical = 6.dp), fontWeight = FontWeight.Bold, fontSize = 17.sp)
                ranked.take(3).forEachIndexed { i, r ->
                    val t = r.optJSONObject("team")?.team() ?: return@forEachIndexed
                    val v = f(r)
                    Row(
                        Modifier.fillMaxWidth().focusFrame(RoundedCornerShape(10.dp)).clickable { onClub(teams[t.id] ?: t) }.padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        TeamLogo(t.logo, t.nameAr, 28.dp)
                        Text(t.nameAr, Modifier.weight(1f))
                        Text(if (v % 1.0 == 0.0) v.toInt().toString() else String.format(Locale.ENGLISH, "%.2f", v), fontWeight = FontWeight.Bold,
                            color = if (i == 0) Color.White else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.clip(RoundedCornerShape(50)).background(if (i == 0) MaterialTheme.colorScheme.primary else Color.Transparent).padding(horizontal = 10.dp, vertical = 3.dp))
                    }
                }
            }
        }
    }
}

/** A competition's banner: its colour and crest in the background, then crest, name, season and «أتابع». */
@Composable
internal fun LeagueBanner(slug: String, name: String, sub: String, followed: Boolean, onFollow: (() -> Unit)?, onClose: () -> Unit) {
    val tint = Color(ScoresApi.catalog.firstOrNull { it.slug == slug }?.color ?: 0xFF2A0F45)
    val logo = ScoresApi.leagueLogos[slug]
    val shape = RoundedCornerShape(20.dp)
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(modifier = Modifier.focusFrame(), onClick = onClose) { Text("‹ رجوع") }
        Box(Modifier.fillMaxWidth().height(132.dp).clip(shape)
            .background(androidx.compose.ui.graphics.Brush.linearGradient(listOf(tint, tint.copy(alpha = 0.55f), Color(0xFF101010))))) {
            if (logo != null) coil.compose.AsyncImage(model = logo, contentDescription = null, alpha = 0.16f,
                modifier = Modifier.align(Alignment.CenterEnd).padding(end = 8.dp).size(150.dp))
            Row(Modifier.fillMaxSize().padding(horizontal = 18.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Box(Modifier.size(64.dp).clip(RoundedCornerShape(18.dp)).background(Color.White.copy(alpha = 0.92f)).padding(8.dp), contentAlignment = Alignment.Center) {
                    TeamLogo(logo, name, 48.dp)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(name, fontSize = 21.sp, fontWeight = FontWeight.ExtraBold, color = Color.White, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    if (sub.isNotBlank()) Text(sub, fontSize = 13.sp, color = Color.White.copy(alpha = 0.85f), maxLines = 1)
                }
                if (onFollow != null) Text(
                    if (followed) "✓ أتابع" else "أتابع", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = Color.White,
                    modifier = Modifier.focusFrame().clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = 0.35f))
                        .clickable(onClick = onFollow).padding(horizontal = 14.dp, vertical = 7.dp),
                )
            }
        }
    }
}

/** One table line, with a club's match in progress counted in (when it is playing now). */
private data class TableRow(val r: JSONObject, val t: LTeam, val played: Int, val won: Int, val drawn: Int, val lost: Int,
    val gf: Int, val ga: Int, val pts: Int, val live: LiveMatch?)

/**
 * A match counted into the table and the scorers as it stands: while it is played, and for an hour after it ends (about three hours
 * after kick-off), so the numbers do not jump back before the official table catches up.
 */
/** The clubs' played count when their match was on: once the official table moves past it, the match is in it. */
private object LiveTableBase { val played = java.util.concurrent.ConcurrentHashMap<String, Int>() }

/** In the live table: on now, or finished today (kept until the official table catches up). */
private fun inLiveTable(m: LiveMatch): Boolean = m.state == "in" || (m.state == "post" && System.currentTimeMillis() - m.startMs < 12 * 3600_000L)

private fun countsLive(m: LiveMatch): Boolean = m.state == "in" || (m.state == "post" && System.currentTimeMillis() - m.startMs < 3 * 3600_000L)
