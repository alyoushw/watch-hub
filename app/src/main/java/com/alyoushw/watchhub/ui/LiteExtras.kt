package com.alyoushw.watchhub.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.alyoushw.watchhub.data.AnimeifyTitle
import com.alyoushw.watchhub.data.LiveMatch
import com.alyoushw.watchhub.data.MediaType
import com.alyoushw.watchhub.data.ScoresApi
import com.alyoushw.watchhub.data.TeamInfo
import com.alyoushw.watchhub.data.WatchEntry
import com.alyoushw.watchhub.data.XtreamAccount
import com.alyoushw.watchhub.data.XtreamItem
import com.alyoushw.watchhub.data.XtreamKind
import com.alyoushw.watchhub.data.displayName
import com.alyoushw.watchhub.player.PlayerActivity
import com.alyoushw.watchhub.player.QueueItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/* The IPTV app's extras: «تابع المشاهدة» from any account, the Animeify tab, and the light matches tab (your clubs only). */

private val PanelBg = Color(0xFF1D1A17)

/** A centred panel over a dim background (the background closes it on a tap; it never takes the remote's focus). */
@Composable
private fun LitePanel(onClose: () -> Unit, focus: FocusRequester, content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f)).pointerInput(Unit) { detectTapGestures { onClose() } }) {
            val side = maxWidth > 640.dp
            val panel = if (side) Modifier.align(Alignment.CenterEnd).fillMaxHeight().width((maxWidth * 0.4f).coerceIn(320.dp, 520.dp))
                .clip(RoundedCornerShape(topStart = 24.dp, bottomStart = 24.dp))
            else Modifier.align(Alignment.BottomCenter).fillMaxWidth().heightIn(max = maxHeight * 0.85f).clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
            Column(
                panel.background(PanelBg).pointerInput(Unit) { detectTapGestures { } }.verticalScroll(rememberScrollState()).padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp), content = content,
            )
        }
    }
    LaunchedEffect(Unit) {
        repeat(6) { androidx.compose.runtime.withFrameNanos { }; if (runCatching { focus.requestFocus() }.isSuccess) return@LaunchedEffect }
    }
}

@Composable
private fun PanelButton(text: String, primary: Boolean, modifier: Modifier = Modifier, sub: String? = null, onClick: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier.fillMaxWidth().focusFrame(shape).clip(shape).background(if (primary) Gold else Color(0xFF221F1B))
            .border(1.dp, if (primary) Gold else Color(0xFF2C2823), shape).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(Icons.Filled.PlayArrow, contentDescription = null, tint = if (primary) Color(0xFF1C1206) else Gold, modifier = Modifier.size(20.dp))
        Column(Modifier.weight(1f)) {
            Text(text, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = if (primary) Color(0xFF1C1206) else Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (sub != null) Text(sub, fontSize = 12.sp, color = if (primary) Color(0xFF1C1206).copy(alpha = 0.7f) else Color.White.copy(alpha = 0.6f), maxLines = 1)
        }
    }
}

private val epRe = Regex("الموسم\\s*(\\d+)\\s*·\\s*الحلقة\\s*(\\d+)")

/** Another account that has the same film or series: the item there. */
private class OtherSource(val acc: XtreamAccount, val item: XtreamItem)

/**
 * «تابع المشاهدة» tapped: «كمّل» from where it stopped on the same account, or the same film / the same episode from
 * another account. The other accounts are looked up in the lists kept on the device (no server call); for an episode,
 * the chosen account's episodes are asked once (a small call).
 */
@Composable
internal fun LiteContinueSheet(e: WatchEntry, onClose: () -> Unit, onOpenSeries: (String, String?) -> Unit) {
    val container = appContainer()
    val context = LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val accounts = liteAllAccounts()
    val movie = e.kind == WatchEntry.MOVIE
    val first = remember { FocusRequester() }
    var busy by remember { mutableStateOf<String?>(null) }
    val others = loadStateExtra<List<OtherSource>?>(null, e.key, accounts) {
        withContext(Dispatchers.Default) {
            val key = LiteFacets.sameKey(e.title)
            accounts.filter { it.id != e.accountId }.mapNotNull { a ->
                val list = try { container.xtream.all(if (movie) XtreamKind.MOVIE else XtreamKind.SERIES, a) } catch (c: CancellationException) { throw c } catch (_: Exception) { emptyList() }
                list.firstOrNull { LiteFacets.sameKey(it.name) == key }?.let { OtherSource(a, it) }
            }
        }
    }
    val sameAcc = accounts.firstOrNull { it.id == e.accountId }
    fun playOther(o: OtherSource) {
        if (movie) {
            PlayerActivity.start(context, container.xtream.playUrls(o.item, o.acc), WatchEntry.movie(o.item, o.acc).copy(positionMs = e.positionMs, durationMs = e.durationMs))
            onClose(); return
        }
        val m = epRe.find(e.subtitle.orEmpty())
        val season = m?.groupValues?.get(1)?.toIntOrNull()
        val number = m?.groupValues?.get(2)?.toIntOrNull()
        busy = o.acc.id
        scope.launch {
            val s = try { container.xtream.series(o.item.id, o.acc) } catch (c: CancellationException) { throw c } catch (_: Exception) { null }
            busy = null
            val eps = s?.episodes.orEmpty().sortedWith(compareBy({ it.season }, { it.number }))
            val at = eps.indexOfFirst { it.season == season && it.number == number }
            if (s == null || at < 0) {
                android.widget.Toast.makeText(context, "ما لقينا نفس الحلقة في «${o.acc.label}»، نفتح لك صفحة المسلسل", android.widget.Toast.LENGTH_LONG).show()
                onClose(); onOpenSeries(o.item.id, o.acc.id); return@launch
            }
            val items = eps.map { ep ->
                QueueItem(container.xtream.playUrls(ep, o.acc), WatchEntry.episode(o.acc, o.item.id, s.name.ifBlank { o.item.name }, s.cover ?: o.item.image, ep))
            }
            PlayerActivity.start(context, items, at)
            onClose()
        }
    }
    LitePanel(onClose, first) {
        Text(e.title, fontSize = 19.sp, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
        e.subtitle?.let { Text(it, fontSize = 13.sp, color = Color.White.copy(alpha = 0.7f), maxLines = 1) }
        PanelButton("كمّل", primary = true, modifier = Modifier.focusRequester(first), sub = sameAcc?.label) { playEntry(context, container, e); onClose() }
        if (!movie && e.seriesId != null) PanelButton("صفحة المسلسل", primary = false, sub = "الحلقات والمواسم") { onClose(); onOpenSeries(e.seriesId, e.accountId) }
        Text("شغّل من حساب ثاني", fontSize = 13.sp, color = Gold, modifier = Modifier.padding(top = 6.dp))
        when {
            others == null -> Text("ندوّر في حساباتك…", fontSize = 13.sp, color = Color.White.copy(alpha = 0.6f))
            others.isEmpty() -> Text("ما لقيناه في حساباتك الثانية", fontSize = 13.sp, color = Color.White.copy(alpha = 0.6f))
            else -> others.forEach { o ->
                PanelButton(o.acc.label, primary = false, sub = if (busy == o.acc.id) "نجيب الحلقة…" else LiteFacets.cleanName(o.item.name)) { if (busy == null) playOther(o) }
            }
        }
    }
}

/** A value worked out in the background whenever [keys] change. */
@Composable
private fun <T> loadStateExtra(initial: T, vararg keys: Any?, block: suspend () -> T): T {
    var v by remember { mutableStateOf(initial) }
    LaunchedEffect(*keys) { v = block() }
    return v
}

// ————————————————————————— Animeify tab —————————————————————————

private fun AnimeifyTitle.lookup(episode: String? = null) = AnimeLookup(
    title, title, type == "MOVIE", poster, MediaType.ANIME, malId ?: 0, malId, sourceTitle = this, initialEpisode = episode,
)

private class AnimeRow(val id: String, val title: String, val items: List<Pair<AnimeifyTitle, String?>>)

/** The anime tab: only Animeify — the latest episodes, this season, the most watched; each row is one small call, loaded when seen. */
@Composable
internal fun LiteAnime(onOpen: (AnimeLookup) -> Unit) {
    val container = appContainer()
    val api = container.animeify
    var searching by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    val tv = isTv()
    val specs: List<Pair<String, suspend () -> List<Pair<AnimeifyTitle, String?>>>> = remember {
        listOf(
            "آخر الحلقات" to suspend { api.latestEpisodes().items.map { it.title to it.episode.number } },
            "أنمي هالموسم" to suspend { api.currentSeason().items.map { it to null } },
            "الأكثر مشاهدة" to suspend { api.mostWatched(false).map { it to null } },
            "أفلام أنمي" to suspend { api.mostWatched(true).map { it to null } },
        )
    }
    val results = loadStateExtra<List<AnimeifyTitle>?>(null, query) {
        if (query.isBlank()) null else try {
            (api.search(query, false) + api.search(query, true)).distinctBy { it.id }
        } catch (c: CancellationException) { throw c } catch (_: Exception) { emptyList() }
    }
    Column(Modifier.fillMaxSize()) {
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            item { WhChip(if (query.isBlank()) "بحث في أنمي فاي" else query, query.isNotBlank(), icon = Icons.Filled.Search) { searching = true } }
            if (query.isNotBlank()) item { WhChip("رجوع", false, icon = Icons.Filled.Close) { query = "" } }
        }
        if (query.isNotBlank()) {
            val r = results
            if (r == null) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("نبحث…", color = MaterialTheme.colorScheme.onSurfaceVariant) }
            else if (r.isEmpty()) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("ما لقينا شي بهالاسم", color = MaterialTheme.colorScheme.onSurfaceVariant) }
            else LazyVerticalGrid(GridCells.Adaptive(if (tv) 128.dp else 104.dp), Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                items(r, key = { it.id }) { t -> AnimePoster(t, null, if (tv) 128.dp else 104.dp) { onOpen(t.lookup()) } }
            }
        } else LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 28.dp)) {
            items(specs, key = { it.first }) { (title, load) -> AnimeRowView(title, load, onOpen) }
        }
    }
    if (searching) {
        var text by remember { mutableStateOf(query) }
        val first = remember { FocusRequester() }
        LitePanel({ searching = false }, first) {
            OutlinedTextField(
                text, { text = it }, singleLine = true, placeholder = { Text("اسم الأنمي") },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, tint = Gold) },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { query = text.trim(); searching = false }),
                modifier = Modifier.fillMaxWidth().focusRequester(first),
            )
            PanelButton("ابحث", primary = true) { query = text.trim(); searching = false }
        }
    }
}

@Composable
private fun AnimeRowView(title: String, load: suspend () -> List<Pair<AnimeifyTitle, String?>>, onOpen: (AnimeLookup) -> Unit) {
    val tv = isTv()
    val items = loadStateExtra<List<Pair<AnimeifyTitle, String?>>?>(null, title) {
        try { load() } catch (c: CancellationException) { throw c } catch (_: Exception) { emptyList() }
    }
    if (items != null && items.isEmpty()) return
    Column(Modifier.padding(top = 14.dp)) {
        Text(title, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground, modifier = Modifier.padding(horizontal = 16.dp))
        if (items == null) Box(Modifier.padding(16.dp)) { PosterRowSkeleton() }
        else LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(items, key = { it.first.id + ":" + it.second.orEmpty() }) { (t, ep) ->
                AnimePoster(t, ep, if (tv) 124.dp else 108.dp) { onOpen(t.lookup(ep)) }
            }
        }
    }
}

@Composable
private fun AnimePoster(t: AnimeifyTitle, episode: String?, width: Dp, onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Column(Modifier.width(width)) {
        Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f).focusHighlight(shape).clip(shape).background(MaterialTheme.colorScheme.surfaceContainer).clickable(onClick = onClick)) {
            if (!t.poster.isNullOrBlank()) AsyncImage(model = t.poster, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            else Text(t.displayName, fontSize = 12.sp, color = Color.White, modifier = Modifier.align(Alignment.Center).padding(8.dp))
            if (episode != null) Text("الحلقة $episode", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = Color(0xFF1C1206),
                modifier = Modifier.align(Alignment.BottomStart).padding(6.dp).clip(RoundedCornerShape(6.dp)).background(Gold).padding(horizontal = 6.dp, vertical = 2.dp))
            t.rating?.takeIf { it > 0 }?.let { r ->
                Row(Modifier.align(Alignment.TopStart).padding(6.dp).clip(RoundedCornerShape(8.dp)).background(Color.Black.copy(alpha = 0.65f)).padding(horizontal = 6.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Star, contentDescription = null, tint = Gold, modifier = Modifier.size(11.dp))
                    Text(String.format(java.util.Locale.US, "%.1f", r * 10.0 / t.ratingOutOf.coerceAtLeast(1)), fontSize = 10.sp, color = Color.White, modifier = Modifier.padding(start = 2.dp))
                }
            }
        }
        Text(t.displayName, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.padding(top = 6.dp))
    }
}

// ————————————————————————— Matches (your clubs only) —————————————————————————

private const val LITE_PREFS = "lite"

internal fun liteMatchesOn(context: android.content.Context) = context.getSharedPreferences(LITE_PREFS, 0).getBoolean("matches", false)
internal fun setLiteMatchesOn(context: android.content.Context, on: Boolean) = context.getSharedPreferences(LITE_PREFS, 0).edit().putBoolean("matches", on).apply()

/** The setting that shows the matches tab (off at first): your clubs' matches only, nothing runs in the background. */
@Composable
internal fun LiteMatchesSetting(on: Boolean, onChange: (Boolean) -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).focusFrame(shape).clip(shape).background(MaterialTheme.colorScheme.surfaceContainer)
            .clickable { onChange(!on) }.padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text("تبويب المباريات", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
            Text("مباريات أنديتك بس، وتختار السيرفر والجودة. ما يشتغل شي ورا.", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Box(Modifier.size(24.dp).clip(RoundedCornerShape(6.dp)).background(if (on) Gold else Color.Transparent)
            .border(1.5.dp, if (on) Gold else Color(0xFF6B635A), RoundedCornerShape(6.dp)), contentAlignment = Alignment.Center) {
            if (on) Icon(Icons.Filled.Check, contentDescription = null, tint = Color(0xFF1C1206), modifier = Modifier.size(17.dp))
        }
    }
}

/** The matches tab: the chosen clubs' live, coming and last matches; a tap opens the sources (quality ▸ server). */
@Composable
internal fun LiteMatches() {
    val container = appContainer()
    val teams by container.settings.matchTeams.collectAsStateWithLifecycle()
    var picking by remember { mutableStateOf(false) }
    var open by remember { mutableStateOf<LiveMatch?>(null) }
    var reload by remember { mutableStateOf(0) }
    val matches = loadStateExtra<List<LiveMatch>?>(null, teams, reload) {
        if (teams.isEmpty()) emptyList() else kotlinx.coroutines.coroutineScope {
            teams.map { key ->
                async {
                    val slug = key.substringBefore(':'); val id = key.substringAfter(':')
                    try { ScoresApi.teamMatches(slug, id) } catch (c: CancellationException) { throw c } catch (_: Exception) { emptyList() }
                }
            }.flatMap { it.await() }.distinctBy { it.id }
        }
    }
    val now = System.currentTimeMillis()
    val live = matches.orEmpty().filter { it.state == "in" }.sortedBy { it.startMs }
    val next = matches.orEmpty().filter { it.state == "pre" && it.startMs > now - 3 * 3600_000L }.sortedBy { it.startMs }.take(10)
    val past = matches.orEmpty().filter { it.state == "post" }.sortedByDescending { it.startMs }.take(6)
    val first = remember { FocusRequester() }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item(key = "clubs") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                WhChip(if (teams.isEmpty()) "اختر أنديتك" else "أنديتي (${teams.size})", teams.isEmpty(), modifier = Modifier.focusRequester(first)) { picking = true }
                WhChip("تحديث", false) { reload++ }
            }
        }
        if (teams.isEmpty()) item(key = "empty") {
            Text("اختر الأندية اللي تتابعها، وتطلع لك مبارياتهم هني بس.", fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else if (matches == null) item(key = "wait") {
            Text("نجيب مباريات أنديتك…", fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        fun section(title: String, list: List<LiveMatch>) {
            if (list.isEmpty()) return
            item(key = "t:$title") { Text(title, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Gold, modifier = Modifier.padding(top = 8.dp)) }
            items(list, key = { "$title:${it.id}" }) { m -> LiteMatchRow(m) { open = m } }
        }
        section("الحين", live)
        section("الجاية", next)
        section("آخر المباريات", past)
    }
    open?.let { m -> MatchSourcesDialog(m) { open = null } }
    if (picking) LiteClubsPicker(teams, onClose = { picking = false })
}

@Composable
private fun LiteMatchRow(m: LiveMatch, onClick: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    val zone = java.time.ZoneId.systemDefault()
    val time = java.time.Instant.ofEpochMilli(m.startMs).atZone(zone)
    val fmt = java.time.format.DateTimeFormatter.ofPattern("EEE d/M · h:mm a", java.util.Locale("ar"))
    Row(
        Modifier.fillMaxWidth().focusFrame(shape).clip(shape).background(MaterialTheme.colorScheme.surfaceContainer)
            .clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        TeamLogo(m.homeLogo, m.home, 34.dp)
        Text(m.home, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
            color = MaterialTheme.colorScheme.onSurface, textAlign = TextAlign.Start)
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(if (m.state == "pre") time.format(java.time.format.DateTimeFormatter.ofPattern("h:mm a", java.util.Locale("ar"))) else "${m.homeScore} - ${m.awayScore}",
                fontSize = 16.sp, fontWeight = FontWeight.ExtraBold, color = if (m.state == "in") Gold else MaterialTheme.colorScheme.onSurface)
            Text(if (m.state == "in") m.clock.ifBlank { "مباشر" } else time.format(fmt), fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            Text(m.league, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
        Text(m.away, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
            color = MaterialTheme.colorScheme.onSurface, textAlign = TextAlign.End)
        TeamLogo(m.awayLogo, m.away, 34.dp)
    }
}

/** Choose your clubs: a league, then tick its clubs (one small call per league opened). Synced with the account like the main app. */
@Composable
private fun LiteClubsPicker(teams: Set<String>, onClose: () -> Unit) {
    val container = appContainer()
    val settings = container.settings
    val leagues = remember { ScoresApi.leagues.filter { ScoresApi.isDomestic(it.slug) } }
    var league by remember { mutableStateOf(leagues.first().slug) }
    val clubs = loadStateExtra<List<TeamInfo>?>(null, league) {
        try { ScoresApi.teams(league).sortedBy { it.name } } catch (c: CancellationException) { throw c } catch (_: Exception) { emptyList() }
    }
    val first = remember { FocusRequester() }
    LitePanel(onClose, first) {
        Text("أنديتي", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Color.White)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(leagues, key = { it.slug }) { l ->
                val picked = teams.count { it.startsWith(l.slug + ":") }
                WhChip(l.name + if (picked > 0) " ($picked)" else "", l.slug == league,
                    modifier = if (l.slug == leagues.first().slug) Modifier.focusRequester(first) else Modifier) { league = l.slug }
            }
        }
        when {
            clubs == null -> Text("نجيب الأندية…", fontSize = 13.sp, color = Color.White.copy(alpha = 0.6f))
            clubs.isEmpty() -> Text("ما وصلنا للأندية، جرّب بعد شوي", fontSize = 13.sp, color = Color.White.copy(alpha = 0.6f))
            else -> clubs.forEach { t ->
                val key = "${t.leagueSlug}:${t.id}"
                val on = key in teams
                val shape = RoundedCornerShape(12.dp)
                Row(
                    Modifier.fillMaxWidth().focusFrame(shape).clip(shape).background(if (on) Gold.copy(alpha = 0.14f) else Color(0xFF221F1B))
                        .clickable { settings.setMatchPrefs(settings.matchLeagues.value, if (on) teams - key else teams + key) }
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    TeamLogo(t.logo, t.name, 30.dp)
                    Text(t.name, fontSize = 15.sp, color = if (on) Gold else Color.White, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal, modifier = Modifier.weight(1f))
                    if (on) Icon(Icons.Filled.Check, contentDescription = null, tint = Gold, modifier = Modifier.size(20.dp))
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        PanelButton("تم", primary = true, onClick = onClose)
    }
}
