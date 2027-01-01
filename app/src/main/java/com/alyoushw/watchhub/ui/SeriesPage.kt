package com.alyoushw.watchhub.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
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
import com.alyoushw.watchhub.data.AiredEpisodeDto
import com.alyoushw.watchhub.data.MediaType
import com.alyoushw.watchhub.data.SourceQuery
import com.alyoushw.watchhub.data.TmdbApi
import com.alyoushw.watchhub.data.WatchEntry
import com.alyoushw.watchhub.player.PlayerActivity
import com.alyoushw.watchhub.player.QueueItem
import kotlinx.coroutines.launch
import java.util.Locale

/*
 * The series page (model «bingers»): a big picture with the show's logo, the ratings side by side, where to watch it
 * (my subscriptions first, the extra sites grouped apart), and every episode: watched or not, where I stopped, and a
 * sheet to play or download it from any source.
 *
 * Sizes follow the screen: a phone gets 20dp margins and 15sp text; a tablet, a car screen or a TV gets a centred
 * column (never wider than 760dp) and bigger pictures. Episode pictures are small (w300) and load only when shown.
 */

/** Sizes for this screen: phone, tablet / car, TV. */
internal class SeriesDims(val tv: Boolean, val wide: Boolean, val screenW: Int, val screenH: Int) {
    val side: Dp get() = if (tv) 32.dp else 20.dp
    val maxContent: Dp get() = 760.dp
    val heroH: Dp get() = when {
        tv || wide -> (screenH * 0.55f).coerceIn(260f, 460f).dp
        else -> (screenW * 0.62f).coerceIn(220f, 340f).dp
    }
    val thumbW: Dp get() = if (tv) 176.dp else if (wide) 156.dp else 128.dp
    val body get() = if (tv) 17.sp else 15.sp
    val small get() = if (tv) 15.sp else 13.sp
    val title get() = if (tv) 30.sp else 26.sp
}

@Composable
internal fun rememberSeriesDims(): SeriesDims {
    val c = LocalConfiguration.current
    val tv = isTv()
    return remember(c.screenWidthDp, c.screenHeightDp, tv) { SeriesDims(tv, c.screenWidthDp >= 600 || isWideShortOf(c.screenWidthDp, c.screenHeightDp), c.screenWidthDp, c.screenHeightDp) }
}
private fun isWideShortOf(w: Int, h: Int) = h < 560 && w >= h * 1.9f

/** A centred column no wider than [SeriesDims.maxContent] (phones use the full width). */
@Composable
internal fun SeriesColumn(d: SeriesDims, content: @Composable ColumnScope.() -> Unit) {
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = d.maxContent).fillMaxWidth().padding(horizontal = d.side), content = content)
    }
}

/** The top: the show's picture across the width, its logo (or its name) on it, and the main actions under it. */
@Composable
internal fun SeriesHero(
    info: DetailInfo,
    saved: Boolean,
    last: WatchEntry?,
    map: SeasonMap,
    onToggleSaved: () -> Unit,
    onResume: (EpisodeReq) -> Unit,
    onEpisodes: () -> Unit,
    /** A film: where I stopped in it (any source), played by «كمّل»; else the main button goes to «وين تشاهده». */
    filmResume: WatchEntry? = null,
    onPlayFilm: ((WatchEntry) -> Unit)? = null,
    /** A film with a place to resume: the round «من البداية» button beside «كمّل». */
    onRestartFilm: (() -> Unit)? = null,
) {
    val d = rememberSeriesDims()
    val film = info.type != MediaType.TV
    val api = appContainer().api
    var logo by remember(info.id) { mutableStateOf<String?>(null) }
    LaunchedEffect(info.id) { logo = api.logo(info.type, info.id) }
    val bg = MaterialTheme.colorScheme.background
    Box(Modifier.fillMaxWidth().height(d.heroH)) {
        AsyncImage(
            model = TmdbApi.image(info.backdropPath ?: info.posterPath, if (d.tv || d.wide) "w1280" else "w780"),
            contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize(),
        )
        Box(Modifier.matchParentSize().background(Brush.verticalGradient(0f to Color.Transparent, 0.45f to bg.copy(alpha = 0.25f), 1f to bg)))
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = d.side).padding(bottom = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (logo != null) {
                AsyncImage(
                    model = TmdbApi.image(logo, "w500"), contentDescription = info.title, contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxWidth(if (d.tv || d.wide) 0.45f else 0.72f).heightIn(max = if (d.tv) 120.dp else 92.dp),
                )
            } else {
                Text(info.title, fontSize = d.title, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, lineHeight = d.title * 1.25f,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            // Under the name: the other language (English under Arabic, Arabic under English); with a logo the Arabic name too.
            val under = if (logo != null) listOfNotNull(info.title, info.subtitle?.takeIf { hasArabic(it) && !hasArabic(info.title) })
                else listOfNotNull(info.subtitle)
            under.forEach {
                Text(it, fontSize = d.small, color = Color.White.copy(alpha = 0.8f),
                    modifier = Modifier.padding(top = 4.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
    SeriesColumn(d) {
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            // «كمّل» from the last episode I played (any source); after a finished one, the next episode.
            val req = if (film) null else last?.let { nextReq(it, map) }
            val label = when {
                film && filmResume != null -> "كمّل · ${formatClock(filmResume.positionMs)}"
                film -> "مشاهدة"
                req == null -> "مشاهدة"
                last?.finished == true -> "الحلقة التالية · الموسم ${req.season} الحلقة ${req.ep.episodeNumber}"
                else -> "كمّل · الموسم ${req.season} الحلقة ${req.ep.episodeNumber}"
            }
            Button(
                onClick = { if (film && filmResume != null && onPlayFilm != null) onPlayFilm(filmResume) else if (req != null) onResume(req) else onEpisodes() },
                modifier = Modifier.weight(1f).heightIn(min = if (d.tv) 56.dp else 52.dp).focusFrame(),
                colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Color(0xFF1C1206)),
            ) { PlayLabel(label, d.body) }
            if (film && filmResume != null && onRestartFilm != null) OutlinedIconButton(
                onClick = onRestartFilm, modifier = Modifier.size(if (d.tv) 56.dp else 52.dp).focusFrame(CircleShape),
            ) { Icon(Icons.Filled.Refresh, contentDescription = "من البداية", tint = Gold) }
            OutlinedIconButton(
                onClick = onToggleSaved, modifier = Modifier.size(if (d.tv) 56.dp else 52.dp).focusFrame(CircleShape),
            ) {
                Icon(if (saved) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder, contentDescription = if (saved) "شيله من المفضلة" else "أضفه للمفضلة",
                    tint = if (saved) Gold else MaterialTheme.colorScheme.onSurface)
            }
            TitleBell(info, if (d.tv) 56.dp else 52.dp)
            val ctx = LocalContext.current
            OutlinedIconButton(
                onClick = { ctx.shareTitle(info.title, info.type, info.id) }, modifier = Modifier.size(if (d.tv) 56.dp else 52.dp).focusFrame(CircleShape),
            ) { Icon(Icons.Filled.Share, contentDescription = if (film) "مشاركة الفيلم" else "مشاركة المسلسل") }
        }
        Spacer(Modifier.height(14.dp))
        val kind = if (info.type == MediaType.TV) "مسلسل" else "فيلم"
        val seasons = info.seasonDetails.size.takeIf { it > 0 }?.let { if (it == 1) "موسم واحد" else "$it مواسم" }
        Text(
            listOfNotNull(kind, info.year, info.countryText, seasons).joinToString("  ·  "),
            fontSize = d.small, color = MaterialTheme.colorScheme.onSurfaceVariant, lineHeight = d.small * 1.5f,
        )
        if (info.genres.isNotEmpty()) {
            Text(info.genres.take(4).joinToString("  ·  "), fontSize = d.small, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp))
        }
        Spacer(Modifier.height(12.dp))
        RatingChips(info, d)
    }
}

/** A gold button's words with the play icon before them (a drawn icon, never a text symbol). */
@Composable
private fun PlayLabel(text: String, size: androidx.compose.ui.unit.TextUnit) {
    Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(22.dp))
    Spacer(Modifier.width(8.dp))
    Text(text, fontWeight = FontWeight.Bold, fontSize = size, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

/** «1:23:05» / «23:05»: where a film was left. */
private fun formatClock(ms: Long): String {
    val t = ms / 1000
    val h = t / 3600; val m = (t % 3600) / 60; val sec = t % 60
    return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, sec) else String.format(Locale.US, "%d:%02d", m, sec)
}

/** IMDb, TMDB (50+ votes only), Metacritic, and Animeify's own for an anime: each in its own chip. */
@Composable
private fun RatingChips(info: DetailInfo, d: SeriesDims) {
    var imdb by remember(info.imdbId) { mutableStateOf<com.alyoushw.watchhub.data.ImdbRatings.Rating?>(null) }
    LaunchedEffect(info.imdbId) { imdb = info.imdbId?.let { com.alyoushw.watchhub.data.ImdbRatings.of(it) } }
    fun n(x: Int) = if (x >= 1000) String.format(Locale.US, "%.1fK", x / 1000.0).replace(".0K", "K") else x.toString()
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        imdb?.let { RatingChip("IMDb", Color(0xFFF5C518), String.format(Locale.US, "%.1f", it.value) + if (it.votes > 0) "  (${n(it.votes)})" else "", d) }
        info.rating?.takeIf { (info.voteCount ?: 0) >= MIN_VOTES }?.let { RatingChip("TMDB", Color(0xFF01B4E4), String.format(Locale.US, "%.1f", it), d) }
        imdb?.metacritic?.let { RatingChip("MC", Color(0xFF66CC33), "$it", d) }
    }
    if (info.genres.any { "رسوم" in it || "Animation" in it }) AnimeifyChip(info, d)
}

/** Animeify's own rating with its logo and how many rated it (only when Animeify has the show). */
@Composable
private fun AnimeifyChip(info: DetailInfo, d: SeriesDims) {
    val container = appContainer()
    var t by remember(info.id) { mutableStateOf<com.alyoushw.watchhub.data.AnimeifyTitle?>(null) }
    LaunchedEffect(info.id) { t = findAnimeify(container, listOf(info.searchTitle, info.title, info.originalTitle), info.type == MediaType.MOVIE) }
    val r = t?.rating ?: return
    Row(
        Modifier.padding(top = 8.dp).clip(RoundedCornerShape(50)).background(MaterialTheme.colorScheme.surfaceContainer)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(50)).padding(start = 6.dp, end = 12.dp, top = 5.dp, bottom = 5.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(com.alyoushw.watchhub.R.drawable.animeify_logo), contentDescription = "أنمي فاي",
            modifier = Modifier.size(24.dp).clip(CircleShape))
        Text("أنمي فاي", fontSize = d.small, fontWeight = FontWeight.Bold)
        Text(String.format(Locale.US, "%.1f", r) + " / ${t!!.ratingOutOf}", fontSize = d.small, fontWeight = FontWeight.SemiBold)
        t!!.ratingCount?.let { Text("(" + String.format(Locale.US, "%,d", it) + ")", fontSize = d.small, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

@Composable
internal fun RatingChip(name: String, color: Color, value: String, d: SeriesDims) {
    Row(
        Modifier.clip(RoundedCornerShape(50)).background(MaterialTheme.colorScheme.surfaceContainer)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(50)).padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Text(name, color = Color.Black, fontWeight = FontWeight.Black, fontSize = 12.sp,
            modifier = Modifier.clip(RoundedCornerShape(4.dp)).background(color).padding(horizontal = 5.dp, vertical = 1.dp))
        Text(value, fontSize = d.small, fontWeight = FontWeight.SemiBold)
    }
}

/** A section heading with room around it. */
@Composable
internal fun SeriesSection(text: String, d: SeriesDims, sub: String? = null) {
    Column(Modifier.padding(top = 8.dp, bottom = 10.dp)) {
        Text(text, fontSize = if (d.tv) 22.sp else 19.sp, fontWeight = FontWeight.Bold)
        sub?.let { Text(it, fontSize = d.small, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp)) }
    }
}

// ---------------- episodes ----------------

/** An episode to open in the sheet. A bare episode (no picture yet) gets its TMDB details there. */
internal data class EpisodeReq(
    val season: Int, val ep: AiredEpisodeDto,
    /** The same episode as TMDB counts it (its season and its own entry). */
    val tmdbSeason: Int = season, val tmdbEp: AiredEpisodeDto = ep,
    /** Opened from «تحميل»: start the download from the usual source at once. */
    val download: Boolean = false,
)

/** A season as people count it: TMDB's own, or one run of a TMDB season that aired in parts (its episodes then numbered from 1). */
internal data class ShowSeason(val number: Int, val name: String, val tmdb: Int, val eps: List<AiredEpisodeDto>?, val count: Int)

/**
 * The show's seasons as people count them. When TMDB keeps two runs as one season (Kusuriya's 48 episodes as «season 1»),
 * each run is its own season, numbered 1, 2, 3…, and every history entry (Animeify's «season 3 episode 10», an IPTV
 * folder, TMDB's own numbers) lands on the same episode.
 */
internal class SeasonMap(val seasons: List<ShowSeason>, val split: Boolean, val ready: Boolean) {
    /** For the source search: each run with its TMDB season (empty when nothing is split). */
    val runs: List<Pair<Int, List<AiredEpisodeDto>>> get() = if (split) seasons.map { it.tmdb to it.eps.orEmpty() } else emptyList()

    private fun fromTmdb(s: Int, n: Int): Pair<Int, Int>? {
        val run = seasons.firstOrNull { it.tmdb == s && it.eps?.any { e -> e.episodeNumber == n } == true } ?: return null
        return run.number to run.eps!!.indexOfFirst { it.episodeNumber == n } + 1
    }

    /** The season and episode of a history entry, as shown here. */
    fun of(e: WatchEntry): Pair<Int, Int>? {
        val (s, n) = e.seasonEpisode() ?: return null
        if (!split) return s to n
        // TMDB's numbers (the extra sites) map onto the runs; Animeify and IPTV folders already count them as seasons.
        if (e.sourceRef == null) seasons.firstOrNull { it.number == s }?.let { d -> if (n <= d.count) return s to n }
        return fromTmdb(s, n) ?: (s to n)
    }

    /** Episode [n] of shown season [s] (null past the season's end). */
    fun req(s: Int, n: Int): EpisodeReq? {
        val d = seasons.firstOrNull { it.number == s } ?: return null
        if (d.count > 0 && n > d.count) return null
        val t = (if (split) d.eps?.getOrNull(n - 1) else d.eps?.firstOrNull { it.episodeNumber == n }) ?: AiredEpisodeDto(episodeNumber = n)
        return EpisodeReq(s, t.copy(episodeNumber = n), d.tmdb, t)
    }

    /** The episode after [s]/[n]: the next one, or the next season's first. */
    fun next(s: Int, n: Int): EpisodeReq? = req(s, n + 1) ?: seasons.firstOrNull { it.number > s }?.let { req(it.number, 1) }
}

@Composable
internal fun rememberSeasonMap(info: DetailInfo): SeasonMap {
    val api = appContainer().api
    val long = remember(info.id) { info.seasonDetails.any { it.episodes >= 14 } }
    var map by remember(info.id) {
        mutableStateOf(SeasonMap(info.seasonDetails.map { ShowSeason(it.number, it.name.ifBlank { "الموسم ${it.number}" }, it.number, null, it.episodes) }, false, !long))
    }
    LaunchedEffect(info.id) {
        if (!long) return@LaunchedEffect
        val ss = info.seasonDetails.take(15)
        val all = ss.flatMap { s ->
            val eps = runCatching { api.seasonEpisodes(info.id, s.number) }.getOrDefault(emptyList())
            if (eps.isEmpty()) listOf(s.number to emptyList<AiredEpisodeDto>()) else api.splitRuns(eps).filter { it.isNotEmpty() }.map { s.number to it }
        }
        map = if (all.size > ss.size) SeasonMap(all.mapIndexed { i, (t, eps) -> ShowSeason(i + 1, "الموسم ${i + 1}", t, eps, eps.size) }, true, true)
        else SeasonMap(map.seasons, false, true)
    }
    return map
}

private fun norm(x: String) = com.alyoushw.watchhub.data.XtreamApi.normalizeTitle(x).lowercase().filter { it.isLetterOrDigit() }

/** The show's names as the history may have them: TMDB's, and for an anime Animeify's (romaji) ones. */
@Composable
internal fun rememberShowNames(info: DetailInfo, isAnime: Boolean): Set<String> {
    val container = appContainer()
    val base = remember(info.id) { listOf(info.title, info.searchTitle, info.originalTitle).map(::norm).filter { it.length >= 4 }.toSet() }
    var names by remember(info.id) { mutableStateOf(base) }
    LaunchedEffect(info.id, isAnime) {
        if (!isAnime) return@LaunchedEffect
        val t = runCatching { findAnimeify(container, listOf(info.searchTitle, info.title, info.originalTitle), false) }.getOrNull() ?: return@LaunchedEffect
        names = base + (listOf(t.title) + t.alternativeTitles).map(::norm).filter { it.length >= 4 }
    }
    return names
}

/** True when a history entry is an episode of this show (by its TMDB id, or by name: «Kusuriya no Hitorigoto 3rd Season» too). */
internal fun belongsTo(e: WatchEntry, info: DetailInfo, names: Set<String>): Boolean {
    if (!e.isEpisode) return false
    if (e.tmdbId == info.id || e.sourceRef?.query?.tmdbId == info.id || (e.animeRef?.detailType == MediaType.TV.path && e.animeRef.detailId == info.id)) return true
    val t = norm(e.title)
    // One name inside the other: «nia liston» (an IPTV folder) is «kyouran reijou nia liston» (TMDB / Animeify).
    return t.isNotEmpty() && names.any { n ->
        t == n || (n.length >= 6 && t.startsWith(n)) || (minOf(n.length, t.length) >= 8 && (t.contains(n) || n.contains(t)))
    }
}

/** The last episode of this show I played, from any source (the «كمّل» button), or null. */
internal fun lastOf(entries: List<WatchEntry>, info: DetailInfo, names: Set<String>): WatchEntry? =
    entries.filter { it.positionMs > 0 && it.seasonEpisode() != null && belongsTo(it, info, names) }.maxByOrNull { it.updatedAt }

/** Where «كمّل» goes: the same episode while unfinished, the next one once finished. */
internal fun nextReq(last: WatchEntry, map: SeasonMap): EpisodeReq? {
    val (s, e) = map.of(last) ?: return null
    return if (last.finished) map.next(s, e) ?: map.req(s, e + 1) ?: EpisodeReq(s, AiredEpisodeDto(episodeNumber = e + 1))
    else map.req(s, e) ?: EpisodeReq(s, AiredEpisodeDto(episodeNumber = e))
}

/** The source an entry was played from, as the sheet names sources. */
private fun sourceOf(e: WatchEntry): String? = when {
    e.animeRef != null -> "anime:animeify"
    e.sourceRef != null -> "prov:" + e.sourceRef.providerId
    e.accountId != null -> "xt:" + e.accountId
    else -> null
}

/** The history entries of one episode of this show (any source). */
private fun episodeEntries(entries: List<WatchEntry>, info: DetailInfo, names: Set<String>, map: SeasonMap, s: Int, n: Int) = entries.filter { e ->
    e.isEpisode && map.of(e) == (s to n) && belongsTo(e, info, names)
}

/** The furthest episode I reached (any source): every episode before it counts as watched. */
private fun furthestOf(entries: List<WatchEntry>, info: DetailInfo, names: Set<String>, map: SeasonMap): Pair<Int, Int>? =
    entries.filter { it.positionMs > 0 && belongsTo(it, info, names) }.mapNotNull { map.of(it) }
        .maxWithOrNull(compareBy<Pair<Int, Int>> { it.first }.thenBy { it.second })

/** Marks an episode watched (or not): stored in the history like a real view, so every device sees it. */
private fun markEpisode(container: com.alyoushw.watchhub.AppContainer, info: DetailInfo, mine: List<WatchEntry>, s: Int, ep: AiredEpisodeDto, on: Boolean) {
    if (on) {
        if (mine.isEmpty()) container.history.save(WatchEntry(
            key = "mark:${info.id}:$s:${ep.episodeNumber}", kind = WatchEntry.EPISODE, itemId = "${ep.episodeNumber}",
            title = info.title, subtitle = "الموسم $s · الحلقة ${ep.episodeNumber}",
            image = TmdbApi.image(ep.stillPath, "w500") ?: TmdbApi.image(info.backdropPath, "w500"),
            tmdbId = info.id, positionMs = 1, durationMs = 1,
        ))
        else mine.forEach { e -> val dd = e.durationMs.coerceAtLeast(1); container.history.save(e.copy(durationMs = dd, positionMs = dd)) }
    } else mine.forEach { e ->
        if (e.key.startsWith("mark:")) container.history.remove(e.key) else container.history.save(e.copy(positionMs = 0, durationMs = e.durationMs.coerceAtLeast(1)))
    }
}

/** Shares one episode: the show's page and which episode. */
private fun android.content.Context.shareEpisode(info: DetailInfo, s: Int, n: Int) {
    if (packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_LEANBACK)) {
        android.widget.Toast.makeText(this, "المشاركة متوفرة من الجوال", android.widget.Toast.LENGTH_SHORT).show(); return
    }
    val site = (applicationContext as com.alyoushw.watchhub.WatchHubApp).container.settings.webUrl.value.trimEnd('/')
    val text = "🎬 شاهد «${info.title}» · الموسم $s الحلقة $n\n$site/t/${info.type.path}/${info.id}"
    val send = android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT, text)
    runCatching { startActivity(android.content.Intent.createChooser(send, "مشاركة الحلقة").addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

/** The Continue Watching card: a series opens its page with this episode's sheet; a film opens its TMDB page; the old page only when TMDB doesn't know it. */
internal fun openContinue(scope: kotlinx.coroutines.CoroutineScope, container: com.alyoushw.watchhub.AppContainer, nav: androidx.navigation.NavHostController, e: WatchEntry) {
    val old = { nav.navigate("episode/" + android.net.Uri.encode(e.key)) }
    if (e.isLive) { old(); return }
    scope.launch {
        val w = try { resolveWork(container, e) } catch (c: kotlinx.coroutines.CancellationException) { throw c } catch (_: Exception) { null }
        when {
            w == null -> old()
            e.isEpisode && w.first == MediaType.TV -> { container.pendingSheet.value = e.key; nav.openDetail(w.first, w.second) }
            // A film on TMDB: its page (with «تكملة» from where it stopped), never the old IPTV page.
            !e.isEpisode && w.first == MediaType.MOVIE -> { container.history.link(setOf(e.key), w.second); nav.openDetail(w.first, w.second) }
            else -> old()
        }
    }
}

/** Plays a history entry again from where it stopped (IPTV through its links, the other sources by themselves). */
internal fun playEntry(context: android.content.Context, container: com.alyoushw.watchhub.AppContainer, e: WatchEntry) {
    val sourced = e.animeRef != null || e.sourceRef != null || e.fourURef != null
    if (sourced) PlayerActivity.start(context, listOf(QueueItem(emptyList(), e)), 0)
    else PlayerActivity.start(context, container.xtream.playUrls(e), e)
}


/**
 * Seasons as chips and every episode of the chosen season: picture, name, date, a ✓ when watched and a bar where I stopped.
 * A tap opens the episode's sheet. Long seasons show 30 episodes at a time (a 1000-episode anime stays light).
 */
@Composable
internal fun SeriesEpisodes(
    info: DetailInfo, isAnime: Boolean, names: Set<String>, last: WatchEntry?, map: SeasonMap,
    onOpen: (EpisodeReq?) -> Unit,
) {
    val d = rememberSeriesDims()
    val container = appContainer()
    val context = LocalContext.current
    val entries by container.history.entries.collectAsStateWithLifecycle()
    val seasons = map.seasons
    if (seasons.isEmpty()) return
    val lastShown = remember(last, map) { last?.let { map.of(it) }?.first }
    var picked by rememberSaveableInt(info.id, -1)
    val season = picked.takeIf { p -> seasons.any { it.number == p } } ?: lastShown?.takeIf { s -> seasons.any { it.number == s } } ?: seasons.first().number
    val cur = seasons.first { it.number == season }
    var loaded by remember(info.id, cur.tmdb) { mutableStateOf<List<AiredEpisodeDto>?>(null) }
    var shown by remember(info.id, season) { mutableIntStateOf(30) }
    LaunchedEffect(info.id, cur.tmdb, cur.eps) { if (cur.eps == null) loaded = runCatching { container.api.seasonEpisodes(info.id, cur.tmdb) }.getOrDefault(emptyList()) }
    // Shown with this season's own numbers (a run of a TMDB season counts from 1).
    val episodes = (cur.eps ?: loaded)?.let { l -> if (map.split) l.mapIndexed { i, e -> e.copy(episodeNumber = i + 1) to e } else l.map { it to it } }
    val furthest = remember(entries, map, names) { furthestOf(entries, info, names, map) }
    val watched = remember(entries, season, map, names, furthest) {
        val done = entries.filter { it.finished && belongsTo(it, info, names) }.mapNotNull { e -> map.of(e)?.takeIf { it.first == season }?.second }.toSet()
        // Episodes before the furthest one I reached are watched too (season 3 episode 10: all before it).
        val before: (Int) -> Boolean = { n -> furthest != null && (season < furthest.first || (season == furthest.first && n < furthest.second)) }
        done to before
    }
    fun isSeen(n: Int) = n in watched.first || watched.second(n)
    var menuFor by remember { mutableStateOf<EpisodeReq?>(null) }

    SeriesColumn(d) {
        SeriesSection("الحلقات", d, episodes?.let { l -> "شاهدت ${l.count { isSeen(it.first.episodeNumber) }} من ${l.size}" })
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            seasons.forEach { s ->
                val on = s.number == season
                Text(
                    s.name,
                    fontSize = d.small, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal,
                    color = if (on) Color(0xFF1C1206) else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.focusFrame().clip(RoundedCornerShape(50))
                        .background(if (on) Gold else MaterialTheme.colorScheme.surfaceContainer)
                        .clickable { picked = s.number }.padding(horizontal = 16.dp, vertical = 9.dp),
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        when {
            episodes == null -> Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(28.dp)) }
            episodes.isEmpty() -> Text("ما فيه حلقات لهذا الموسم لين الحين.", fontSize = d.body, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 16.dp))
            else -> {
                episodes.take(shown).forEach { (ep, tmdbEp) ->
                    val n = ep.episodeNumber
                    val mine = episodeEntries(entries, info, names, map, season, n)
                    val part = mine.filter { !it.finished && it.durationMs > 0 }.maxByOrNull { it.updatedAt }
                    val seen = isSeen(n)
                    val req = EpisodeReq(season, ep, cur.tmdb, tmdbEp)
                    EpisodeRow(ep, seen, part?.let { it.positionMs.toFloat() / it.durationMs }, d,
                        onClick = { onOpen(req) },
                        onToggle = { markEpisode(container, info, mine, season, ep, !seen) },
                        onLong = { menuFor = req })
                }
                if (episodes.size > shown) {
                    TextButton(onClick = { shown += 30 }, modifier = Modifier.fillMaxWidth().focusFrame()) {
                        Text("عرض ${minOf(30, episodes.size - shown)} حلقات أكثر", fontSize = d.body)
                    }
                }
            }
        }
    }
    menuFor?.let { r ->
        val n = r.ep.episodeNumber
        val mine = episodeEntries(entries, info, names, map, r.season, n)
        val seen = isSeen(n)
        EpisodeMenu(
            title = "الموسم ${r.season} · الحلقة $n", seen = seen, d = d,
            onDismiss = { menuFor = null },
            onDownload = { menuFor = null; onOpen(r.copy(download = true)) },
            onToggle = { menuFor = null; markEpisode(container, info, mine, r.season, r.ep, !seen) },
            onShareEpisode = { menuFor = null; context.shareEpisode(info, r.season, n) },
            onShareSeries = { menuFor = null; context.shareTitle(info.title, info.type, info.id) },
        )
    }
}

/** Long press on an episode: the usual choices. */
@Composable
private fun EpisodeMenu(
    title: String, seen: Boolean, d: SeriesDims, onDismiss: () -> Unit,
    onDownload: () -> Unit, onToggle: () -> Unit, onShareEpisode: () -> Unit, onShareSeries: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, fontSize = if (d.tv) 22.sp else 19.sp, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(
                    "⬇  تحميل" to onDownload,
                    (if (seen) "✕  ما شاهدتها" else "✓  تمت المشاهدة") to onToggle,
                    "↗  مشاركة الحلقة" to onShareEpisode,
                    "↗  مشاركة المسلسل" to onShareSeries,
                ).forEach { (label, go) ->
                    Text(label, fontSize = d.body, modifier = Modifier.fillMaxWidth().focusFrame(RoundedCornerShape(12.dp)).clip(RoundedCornerShape(12.dp))
                        .clickable(onClick = go).padding(horizontal = 8.dp, vertical = 14.dp))
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss, modifier = Modifier.focusFrame()) { Text("إغلاق", fontSize = d.body) } },
    )
}

@Composable
private fun rememberSaveableInt(key: Any, initial: Int): MutableState<Int> =
    androidx.compose.runtime.saveable.rememberSaveable(key) { mutableStateOf(initial) }

@Composable
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
private fun EpisodeRow(ep: AiredEpisodeDto, seen: Boolean, progress: Float?, d: SeriesDims, onClick: () -> Unit, onToggle: () -> Unit, onLong: () -> Unit) {
    val date = remember(ep.airDate) { ep.airDate?.let { runCatching { java.time.LocalDate.parse(it) }.getOrNull() } }
    val upcoming = date != null && date.isAfter(java.time.LocalDate.now())
    Row(
        Modifier.fillMaxWidth().focusFrame(RoundedCornerShape(12.dp)).clip(RoundedCornerShape(12.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLong).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(Modifier.width(d.thumbW).aspectRatio(16f / 9f).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
            if (ep.stillPath != null) AsyncImage(TmdbApi.image(ep.stillPath, "w300"), null, contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize())
            if (progress != null || seen) Box(Modifier.align(Alignment.BottomStart).fillMaxWidth(if (seen) 1f else progress!!.coerceIn(0.03f, 1f)).height(3.dp).background(Gold))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text("${ep.episodeNumber}. " + (ep.name?.takeIf { it.isNotBlank() } ?: "الحلقة ${ep.episodeNumber}"),
                fontSize = d.body, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = d.body * 1.35f)
            Text(
                listOfNotNull(date?.let { (if (upcoming) "تُعرض " else "") + arabicShortDate(it) }, ep.runtime?.takeIf { it > 0 }?.let { "$it د" }).joinToString("  ·  "),
                fontSize = d.small, color = if (upcoming) Gold else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        // The ✓: one tap marks it watched (or not); a 44dp target, easy for a thumb.
        Box(
            Modifier.size(44.dp).focusFrame(CircleShape).clip(CircleShape).clickable(onClick = onToggle), contentAlignment = Alignment.Center,
        ) { Box(
            Modifier.size(30.dp).clip(CircleShape).then(
                if (seen) Modifier.background(Gold) else Modifier.border(1.5.dp, MaterialTheme.colorScheme.outline, CircleShape),
            ),
            contentAlignment = Alignment.Center,
        ) { Text("✓", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = if (seen) Color(0xFF1C1206) else MaterialTheme.colorScheme.outline) } }
    }
}

private val MONTHS = listOf("يناير", "فبراير", "مارس", "أبريل", "مايو", "يونيو", "يوليو", "أغسطس", "سبتمبر", "أكتوبر", "نوفمبر", "ديسمبر")
private fun arabicShortDate(d: java.time.LocalDate) = "${d.dayOfMonth} ${MONTHS[d.monthValue - 1]} ${d.year}"

/**
 * One episode: its picture, story, watched or not, «كمّل» from where I stopped, then every source to play it from or download it:
 * «اشتراكاتي» (my IPTV accounts) first, the «مصادر إضافية» (Animeify, TukTuk, EgyBest…) grouped apart.
 */
/** The episode sheet, drawn by the page itself (it opens from «كمّل» before the episode list is on screen). */
@Composable
internal fun SeriesEpisodeSheet(info: DetailInfo, isAnime: Boolean, names: Set<String>, last: WatchEntry?, map: SeasonMap, req: EpisodeReq, onTukTuk: (SourceQuery) -> Unit, onDismiss: () -> Unit) {
    val entries by appContainer().history.entries.collectAsStateWithLifecycle()
    EpisodeSheet(info, isAnime, names, map, req, entries, last?.let(::sourceOf), rememberSeriesDims(), onTukTuk, onDismiss)
}

@Composable
private fun EpisodeSheet(
    info: DetailInfo, isAnime: Boolean, names: Set<String>, map: SeasonMap, req: EpisodeReq, entries: List<WatchEntry>, lastSource: String?,
    d: SeriesDims, onTukTuk: (SourceQuery) -> Unit, onDismiss: () -> Unit,
) {
    val container = appContainer()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val accounts by container.settings.xtreamAccounts.collectAsStateWithLifecycle()
    val lodynetOn by container.settings.lodynetEnabled.collectAsStateWithLifecycle()
    // The extra sites (Fasel, TukTuk…) only when «المصادر الإضافية» is on in the settings, as on the title page.
    val extraOn by container.settings.extraSources.collectAsStateWithLifecycle()
    // Opened from «كمّل»: the episode's picture, name and story come from TMDB here (none when TMDB counts it otherwise).
    val season = req.season
    var ep by remember(req) { mutableStateOf(req.ep) }
    var tmdbEp by remember(req) { mutableStateOf(req.tmdbEp) }
    LaunchedEffect(req) {
        if (req.tmdbEp.name == null && req.tmdbEp.stillPath == null) runCatching { container.api.seasonEpisodes(info.id, req.tmdbSeason) }.getOrNull()
            ?.firstOrNull { it.episodeNumber == req.tmdbEp.episodeNumber }?.let { tmdbEp = it; ep = it.copy(episodeNumber = req.ep.episodeNumber) }
    }
    val mine = episodeEntries(entries, info, names, map, season, ep.episodeNumber)
    val furthest = remember(entries, map, names) { furthestOf(entries, info, names, map) }
    val seen = mine.any { it.finished } || (furthest != null && (season < furthest.first || (season == furthest.first && ep.episodeNumber < furthest.second)))
    val part = mine.filter { !it.finished && it.positionMs > 0 }.maxByOrNull { it.updatedAt }
    var busy by remember { mutableStateOf<String?>(null) }
    val work = remember(info) {
        EpisodeWork(info.id, info.title, info.originalTitle.ifBlank { null }, info.title, info.year, info.imdbId,
            info.countries.firstOrNull(), info.originalLanguage, info.searchTitle, TmdbApi.image(info.backdropPath, "w500"))
    }
    val subs = accounts.filter { it.isComplete }.map { "xt:${it.id}" to it.label }
    val extras = buildList {
        if (isAnime) add("anime:animeify" to "أنمي فاي")
        if (!isAnime && extraOn) {
            add("prov:fasel" to "فاصل HD"); add("prov:tuktuk" to "TukTuk"); add("prov:egybest" to "EgyBest"); add("prov:topcinema" to "TopCinema"); add("prov:moviz-time" to "Moviz Time")
            if (lodynetOn) add("prov:lodynet" to "لودي نت")
        }
    }
    fun go(src: String, label: String, download: Boolean) {
        if (src == "prov:fasel" && !download) {
            // FaselHD: the player finds this episode on the site and plays it; next / previous work the same way.
            val q = SourceQuery(MediaType.TV, info.id, info.originalTitle.ifBlank { info.title }, info.year?.toIntOrNull() ?: 0, req.tmdbSeason, tmdbEp.episodeNumber,
                info.imdbId, info.searchTitle, country = info.countries.firstOrNull(), language = info.originalLanguage,
                arabicTitle = info.title.takeIf { t -> t.any { it in '\u0600'..'\u06FF' } })
            val ref = com.alyoushw.watchhub.data.WatchSourceRef("fasel", info.id.toString(), q, "fasel", "فاصل HD")
            val e0 = sourceEntry(SourceLookup(q, info.title, poster = TmdbApi.image(info.posterPath, "w300"), backdrop = TmdbApi.image(info.backdropPath, "w500"), providerId = "fasel"), ref)
            val e = if (part != null) e0.copy(positionMs = part.positionMs, durationMs = part.durationMs) else e0
            PlayerActivity.start(context, listOf(QueueItem(emptyList(), e)), 0)
            onDismiss()
            return
        }
        if (src == "prov:tuktuk") {
            onDismiss()
            onTukTuk(SourceQuery(MediaType.TV, info.id, info.originalTitle.ifBlank { info.title }, info.year?.toIntOrNull() ?: 0, req.tmdbSeason, tmdbEp.episodeNumber,
                info.imdbId, info.searchTitle, country = info.countries.firstOrNull(), language = info.originalLanguage,
                arabicTitle = info.title.takeIf { t -> t.any { it in '\u0600'..'\u06FF' } }))
            return
        }
        scope.launch {
            busy = src
            var why: String? = null
            val r = try { resolveEpisodeSource(container, src, accounts, work, req.tmdbSeason, tmdbEp, map.runs) }
                catch (e: kotlinx.coroutines.CancellationException) { throw e }
                catch (e: com.alyoushw.watchhub.data.SourceException) { why = e.message; null } catch (_: Exception) { null }
            busy = null
            if (r == null) {
                android.widget.Toast.makeText(context, why ?: "«$label» ما عنده الحلقة ${ep.episodeNumber}. جرّب مصدر ثاني.", android.widget.Toast.LENGTH_LONG).show()
                return@launch
            }
            val (e0, urls) = r
            // Same episode, other source: it continues from where I stopped.
            val e = if (part != null && e0.positionMs == 0L) e0.copy(positionMs = part.positionMs, durationMs = part.durationMs) else e0
            when {
                !download && urls != null -> PlayerActivity.start(context, urls, e)
                !download -> PlayerActivity.start(context, listOf(QueueItem(emptyList(), e)), 0)
                container.downloads.has(e.key) -> android.widget.Toast.makeText(context, "موجودة في التحميلات", android.widget.Toast.LENGTH_SHORT).show()
                urls != null && urls.isNotEmpty() -> { container.downloads.start(e, urls.first()); android.widget.Toast.makeText(context, "بدأ تحميل الحلقة ${ep.episodeNumber}", android.widget.Toast.LENGTH_SHORT).show() }
                e.animeRef != null -> { container.downloads.startAnime(listOf(e)); android.widget.Toast.makeText(context, "بدأ تحميل الحلقة ${ep.episodeNumber}", android.widget.Toast.LENGTH_SHORT).show() }
                else -> android.widget.Toast.makeText(context, "هذا المصدر ما يدعم التحميل، اختر أحد اشتراكاتك.", android.widget.Toast.LENGTH_LONG).show()
            }
            if (!download) onDismiss()
        }
    }
    fun markWatched(on: Boolean) = markEpisode(container, info, mine, season, ep, on)
    // The source I watch this show from comes first; «تحميل» from the long press starts there at once.
    val pref = lastSource?.let { id -> (subs + extras).firstOrNull { it.first == id } }
    LaunchedEffect(req) {
        if (!req.download) return@LaunchedEffect
        if (pref != null && (pref.first.startsWith("xt:") || pref.first == "anime:animeify")) go(pref.first, pref.second, true)
        else android.widget.Toast.makeText(context, "اختر المصدر واضغط ⬇", android.widget.Toast.LENGTH_SHORT).show()
    }

    // TV: the remote starts on the main button (the dim background must never hold the focus).
    val firstFocus = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(Unit) { kotlinx.coroutines.delay(120); runCatching { firstFocus.requestFocus() } }
    fun Modifier.first(on: Boolean) = if (on) this.focusRequester(firstFocus) else this
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        // A tap outside closes it (a touch only: nothing here a remote can land on).
        Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { onDismiss() } }, contentAlignment = if (d.tv || d.wide) Alignment.Center else Alignment.BottomCenter) {
            Column(
                Modifier.widthIn(max = 640.dp).fillMaxWidth().heightIn(max = (d.screenH * 0.92f).dp)
                    .clip(if (d.tv || d.wide) RoundedCornerShape(24.dp) else RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerLow).pointerInput(Unit) { detectTapGestures { } }
                    .verticalScroll(rememberScrollState()).padding(horizontal = d.side, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
                    AsyncImage(TmdbApi.image(ep.stillPath ?: info.backdropPath, "w780"), null, contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize())
                    part?.takeIf { it.durationMs > 0 }?.let { p ->
                        Box(Modifier.align(Alignment.BottomStart).fillMaxWidth((p.positionMs.toFloat() / p.durationMs).coerceIn(0.03f, 1f)).height(4.dp).background(Gold))
                    }
                }
                Text("${ep.episodeNumber}. " + (ep.name?.takeIf { it.isNotBlank() } ?: "الحلقة ${ep.episodeNumber}"),
                    fontSize = if (d.tv) 24.sp else 20.sp, fontWeight = FontWeight.Bold, lineHeight = 28.sp)
                val date = ep.airDate?.let { runCatching { java.time.LocalDate.parse(it) }.getOrNull() }
                Text(listOfNotNull("الموسم $season", date?.let(::arabicShortDate), ep.runtime?.takeIf { it > 0 }?.let { "$it دقيقة" }).joinToString("  ·  "),
                    fontSize = d.small, color = MaterialTheme.colorScheme.onSurfaceVariant)
                ep.overview?.takeIf { it.isNotBlank() }?.let { Text(it, fontSize = d.body, lineHeight = d.body * 1.6f) }
                Row(
                    Modifier.first(part == null && pref == null).focusFrame().clip(RoundedCornerShape(50)).clickable { markWatched(!seen) }.padding(vertical = 6.dp, horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(Modifier.size(26.dp).clip(CircleShape).then(if (seen) Modifier.background(Gold) else Modifier.border(1.5.dp, MaterialTheme.colorScheme.outline, CircleShape)),
                        contentAlignment = Alignment.Center) { Text("✓", fontSize = 13.sp, color = if (seen) Color(0xFF1C1206) else MaterialTheme.colorScheme.outline) }
                    Text(
                        when {
                            seen -> "شاهدتها (اضغط للإلغاء)"
                            part != null -> "وقفت عند ${epClock(part.positionMs)} · اضغط إذا شاهدتها"
                            else -> "ما شاهدتها · اضغط إذا شاهدتها"
                        },
                        fontSize = d.small, color = if (seen) Gold else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (part != null) {
                    Button(
                        onClick = { onDismiss(); playEntry(context, container, part) },
                        modifier = Modifier.first(true).fillMaxWidth().heightIn(min = 52.dp).focusFrame(),
                        colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Color(0xFF1C1206)),
                    ) { PlayLabel("كمّل من ${epClock(part.positionMs)}", d.body) }
                }
                // The source I watched this show from: one press for the next episode.
                if (part == null && pref != null) {
                    Button(
                        onClick = { go(pref.first, pref.second, false) }, enabled = busy == null,
                        modifier = Modifier.first(true).fillMaxWidth().heightIn(min = 52.dp).focusFrame(),
                        colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Color(0xFF1C1206)),
                    ) {
                        if (busy == pref.first) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = Color(0xFF1C1206))
                        else PlayLabel("شاهد من ${pref.second}", d.body)
                    }
                }
                if (subs.isNotEmpty()) {
                    Text("اشتراكاتي", fontSize = d.body, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 4.dp))
                    subs.forEach { (id, label) -> SourceLine(label, busy == id, canDownload = true, d, { go(id, label, false) }, { go(id, label, true) }) }
                }
                if (extras.isNotEmpty()) {
                    Text("مصادر إضافية", fontSize = d.body, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 4.dp))
                    extras.forEach { (id, label) -> SourceLine(label, busy == id, canDownload = id == "anime:animeify", d, { go(id, label, false) }, { go(id, label, true) }) }
                }
                TextButton(onClick = onDismiss, modifier = Modifier.align(Alignment.CenterHorizontally).focusFrame()) { Text("إغلاق", fontSize = d.body) }
            }
        }
    }
}

@Composable
private fun SourceLine(label: String, busy: Boolean, canDownload: Boolean, d: SeriesDims, onPlay: () -> Unit, onDownload: () -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedButton(onClick = onPlay, enabled = !busy, modifier = Modifier.weight(1f).heightIn(min = 50.dp).focusFrame(RoundedCornerShape(14.dp)),
            shape = RoundedCornerShape(14.dp)) {
            if (busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            else Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.PlayArrow, contentDescription = null, tint = Gold, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(label, fontSize = d.body, textAlign = TextAlign.Start, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (canDownload) OutlinedButton(onClick = onDownload, enabled = !busy, modifier = Modifier.size(50.dp).focusFrame(RoundedCornerShape(14.dp)),
            shape = RoundedCornerShape(14.dp), contentPadding = PaddingValues(0.dp)) { Icon(WhIcons.Download, contentDescription = "تحميل", tint = Gold, modifier = Modifier.size(20.dp)) }
    }
}

private fun epClock(ms: Long): String {
    val s = ms / 1000
    return if (s >= 3600) String.format(Locale.US, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60) else String.format(Locale.US, "%d:%02d", s / 60, s % 60)
}

/**
 * «نبّهني»: a bell beside the heart. On, the app tells me when the title shows up in one of my accounts, when a new
 * version of it appears, or (a series) when new episodes are added. Independent of the favourites.
 */
@Composable
private fun TitleBell(info: DetailInfo, size: androidx.compose.ui.unit.Dp) {
    if (info.type != MediaType.MOVIE && info.type != MediaType.TV) return
    val container = appContainer()
    val ctx = LocalContext.current
    val type = info.type.path
    var on by remember(info.id) { mutableStateOf(container.titleAlerts.isOn(type, info.id)) }
    // A bell switched on/off on another device (through the Google account) shows here too.
    val changed by container.titleAlerts.changes.collectAsState()
    LaunchedEffect(changed, info.id) { on = container.titleAlerts.isOn(type, info.id) }
    val ask = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { }
    OutlinedIconButton(
        onClick = {
            if (on) {
                container.titleAlerts.turnOff(type, info.id)
                on = false
                android.widget.Toast.makeText(ctx, "أوقفنا التنبيه", android.widget.Toast.LENGTH_SHORT).show()
            } else {
                if (android.os.Build.VERSION.SDK_INT >= 33 && androidx.core.content.ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED)
                    runCatching { ask.launch(android.Manifest.permission.POST_NOTIFICATIONS) }
                container.titleAlerts.turnOn(com.alyoushw.watchhub.data.TitleAlerts.Alert(
                    type = type, tmdbId = info.id, title = info.title, titles = info.matchTitles, year = info.year,
                    at = System.currentTimeMillis(), known = foundVersionsFor(info.type == MediaType.TV, info.id).toSet(),
                ))
                on = true
                android.widget.Toast.makeText(ctx, if (info.type == MediaType.TV) "بنبهك إذا صار متوفر في حساباتك أو نزلت حلقات أو نسخ جديدة"
                    else "بنبهك إذا صار متوفر في حساباتك أو نزلت نسخة جديدة", android.widget.Toast.LENGTH_LONG).show()
            }
        },
        modifier = Modifier.size(size).focusFrame(CircleShape),
    ) {
        Icon(if (on) Icons.Filled.Notifications else Icons.Outlined.Notifications,
            contentDescription = if (on) "إيقاف التنبيه" else "نبّهني إذا صار متوفر",
            tint = if (on) Gold else MaterialTheme.colorScheme.onSurface)
    }
}
