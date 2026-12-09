package com.alyoushw.watchhub.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
    resume: WatchEntry?,
    onToggleSaved: () -> Unit,
    onResume: (WatchEntry) -> Unit,
    onEpisodes: () -> Unit,
) {
    val d = rememberSeriesDims()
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
            if (info.searchTitle.isNotBlank() && info.searchTitle != info.title) {
                Text(info.title.takeIf { logo != null } ?: info.searchTitle, fontSize = d.small, color = Color.White.copy(alpha = 0.8f),
                    modifier = Modifier.padding(top = 4.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
    SeriesColumn(d) {
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            val label = resume?.seasonEpisode()?.let { (s, e) -> "▶  كمّل · الموسم $s الحلقة $e" } ?: "▶  الحلقات"
            Button(
                onClick = { if (resume != null) onResume(resume) else onEpisodes() },
                modifier = Modifier.weight(1f).heightIn(min = if (d.tv) 56.dp else 52.dp).focusFrame(),
                colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Color(0xFF1C1206)),
            ) { Text(label, fontWeight = FontWeight.Bold, fontSize = d.body, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            OutlinedIconButton(
                onClick = onToggleSaved, modifier = Modifier.size(if (d.tv) 56.dp else 52.dp).focusFrame(CircleShape),
            ) {
                Icon(if (saved) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder, contentDescription = if (saved) "شيله من المفضلة" else "أضفه للمفضلة",
                    tint = if (saved) Gold else MaterialTheme.colorScheme.onSurface)
            }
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
    if (info.genres.any { "رسوم" in it || "Animation" in it }) {
        Box(Modifier.padding(top = 8.dp)) { AnimeifyRating(listOf(info.searchTitle, info.title, info.originalTitle), info.type == MediaType.MOVIE) }
    }
}

@Composable
private fun RatingChip(name: String, color: Color, value: String, d: SeriesDims) {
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

/** The history entries of one episode of this show (any source). */
private fun episodeEntries(entries: List<WatchEntry>, tmdb: Int, title: String, s: Int, n: Int) = entries.filter { e ->
    val se = e.seasonEpisode() ?: return@filter false
    se == (s to n) && (e.tmdbId == tmdb || e.sourceRef?.query?.tmdbId == tmdb || e.animeRef?.detailId == tmdb || e.title == title)
}

/** Plays a history entry again from where it stopped (IPTV through its links, the other sources by themselves). */
internal fun playEntry(context: android.content.Context, container: com.alyoushw.watchhub.AppContainer, e: WatchEntry) {
    val sourced = e.animeRef != null || e.sourceRef != null || e.fourURef != null
    if (sourced) PlayerActivity.start(context, listOf(QueueItem(emptyList(), e)), 0)
    else PlayerActivity.start(context, container.xtream.playUrls(e), e)
}

/** The show's newest unfinished episode in the history (the «كمّل» button), or null. */
internal fun resumeOf(entries: List<WatchEntry>, info: DetailInfo): WatchEntry? = entries
    .filter { e -> !e.finished && e.positionMs > 0 && e.seasonEpisode() != null &&
        (e.tmdbId == info.id || e.sourceRef?.query?.tmdbId == info.id || e.animeRef?.detailId == info.id) }
    .maxByOrNull { it.updatedAt }

/**
 * Seasons as chips and every episode of the chosen season: picture, name, date, a ✓ when watched and a bar where I stopped.
 * A tap opens the episode's sheet. Long seasons show 30 episodes at a time (a 1000-episode anime stays light).
 */
@Composable
internal fun SeriesEpisodes(info: DetailInfo, isAnime: Boolean, onTukTuk: (SourceQuery) -> Unit) {
    val d = rememberSeriesDims()
    val container = appContainer()
    val entries by container.history.entries.collectAsStateWithLifecycle()
    val seasons = info.seasonDetails
    if (seasons.isEmpty()) return
    val resume = remember(entries) { resumeOf(entries, info) }
    var season by rememberSaveableInt(info.id, resume?.seasonEpisode()?.first?.takeIf { s -> seasons.any { it.number == s } } ?: seasons.first().number)
    var episodes by remember(info.id, season) { mutableStateOf<List<AiredEpisodeDto>?>(null) }
    var shown by remember(info.id, season) { mutableIntStateOf(30) }
    var open by remember { mutableStateOf<AiredEpisodeDto?>(null) }
    LaunchedEffect(info.id, season) { episodes = runCatching { container.api.seasonEpisodes(info.id, season) }.getOrDefault(emptyList()) }
    val watched = remember(entries, season, info.id) {
        entries.filter { it.finished }.mapNotNull { e ->
            val se = e.seasonEpisode() ?: return@mapNotNull null
            if (se.first == season && (e.tmdbId == info.id || e.sourceRef?.query?.tmdbId == info.id || e.animeRef?.detailId == info.id || e.title == info.title)) se.second else null
        }.toSet()
    }

    SeriesColumn(d) {
        val list = episodes
        SeriesSection("الحلقات", d, list?.let { l -> "شاهدت ${l.count { it.episodeNumber in watched }} من ${l.size}" })
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            seasons.forEach { s ->
                val on = s.number == season
                Text(
                    s.name.ifBlank { "الموسم ${s.number}" },
                    fontSize = d.small, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal,
                    color = if (on) Color(0xFF1C1206) else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.focusFrame().clip(RoundedCornerShape(50))
                        .background(if (on) Gold else MaterialTheme.colorScheme.surfaceContainer)
                        .clickable { season = s.number }.padding(horizontal = 16.dp, vertical = 9.dp),
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        when {
            list == null -> Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(28.dp)) }
            list.isEmpty() -> Text("ما فيه حلقات لهذا الموسم لين الحين.", fontSize = d.body, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 16.dp))
            else -> {
                list.take(shown).forEach { ep ->
                    val mine = episodeEntries(entries, info.id, info.title, season, ep.episodeNumber)
                    val part = mine.filter { !it.finished && it.durationMs > 0 }.maxByOrNull { it.updatedAt }
                    EpisodeRow(ep, ep.episodeNumber in watched, part?.let { it.positionMs.toFloat() / it.durationMs }, d) { open = ep }
                }
                if (list.size > shown) {
                    TextButton(onClick = { shown += 30 }, modifier = Modifier.fillMaxWidth().focusFrame()) {
                        Text("عرض ${minOf(30, list.size - shown)} حلقات أكثر", fontSize = d.body)
                    }
                }
            }
        }
    }
    open?.let { ep -> EpisodeSheet(info, isAnime, season, ep, entries, d, onTukTuk) { open = null } }
}

@Composable
private fun rememberSaveableInt(key: Any, initial: Int): MutableState<Int> =
    androidx.compose.runtime.saveable.rememberSaveable(key) { mutableStateOf(initial) }

@Composable
private fun EpisodeRow(ep: AiredEpisodeDto, seen: Boolean, progress: Float?, d: SeriesDims, onClick: () -> Unit) {
    val date = remember(ep.airDate) { ep.airDate?.let { runCatching { java.time.LocalDate.parse(it) }.getOrNull() } }
    val upcoming = date != null && date.isAfter(java.time.LocalDate.now())
    Row(
        Modifier.fillMaxWidth().focusFrame(RoundedCornerShape(12.dp)).clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick)
            .padding(vertical = 10.dp),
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
        Box(
            Modifier.size(30.dp).clip(CircleShape).then(
                if (seen) Modifier.background(Gold) else Modifier.border(1.5.dp, MaterialTheme.colorScheme.outline, CircleShape),
            ),
            contentAlignment = Alignment.Center,
        ) { Text("✓", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = if (seen) Color(0xFF1C1206) else MaterialTheme.colorScheme.outline) }
    }
}

private val MONTHS = listOf("يناير", "فبراير", "مارس", "أبريل", "مايو", "يونيو", "يوليو", "أغسطس", "سبتمبر", "أكتوبر", "نوفمبر", "ديسمبر")
private fun arabicShortDate(d: java.time.LocalDate) = "${d.dayOfMonth} ${MONTHS[d.monthValue - 1]} ${d.year}"

/**
 * One episode: its picture, story, watched or not, «كمّل» from where I stopped, then every source to play it from or download it:
 * «اشتراكاتي» (my IPTV accounts) first, the «مصادر إضافية» (Animeify, TukTuk, EgyBest…) grouped apart.
 */
@Composable
private fun EpisodeSheet(
    info: DetailInfo, isAnime: Boolean, season: Int, ep: AiredEpisodeDto, entries: List<WatchEntry>, d: SeriesDims,
    onTukTuk: (SourceQuery) -> Unit, onDismiss: () -> Unit,
) {
    val container = appContainer()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val accounts by container.settings.xtreamAccounts.collectAsStateWithLifecycle()
    val lodynetOn by container.settings.lodynetEnabled.collectAsStateWithLifecycle()
    val mine = episodeEntries(entries, info.id, info.title, season, ep.episodeNumber)
    val seen = mine.any { it.finished }
    val part = mine.filter { !it.finished && it.positionMs > 0 }.maxByOrNull { it.updatedAt }
    var busy by remember { mutableStateOf<String?>(null) }
    val work = remember(info) {
        EpisodeWork(info.id, info.title, info.originalTitle.ifBlank { null }, info.title, info.year, info.imdbId,
            info.countries.firstOrNull(), info.originalLanguage, info.searchTitle, TmdbApi.image(info.backdropPath, "w500"))
    }
    val subs = accounts.filter { it.isComplete }.map { "xt:${it.id}" to it.label }
    val extras = buildList {
        if (isAnime) add("anime:animeify" to "أنمي فاي")
        if (!isAnime) {
            add("prov:tuktuk" to "TukTuk"); add("prov:egybest" to "EgyBest"); add("prov:topcinema" to "TopCinema"); add("prov:moviz-time" to "Moviz Time")
            if (lodynetOn) add("prov:lodynet" to "لودي نت")
        }
    }
    fun go(src: String, label: String, download: Boolean) {
        if (src == "prov:tuktuk") {
            onDismiss()
            onTukTuk(SourceQuery(MediaType.TV, info.id, info.originalTitle.ifBlank { info.title }, info.year?.toIntOrNull() ?: 0, season, ep.episodeNumber,
                info.imdbId, info.searchTitle, country = info.countries.firstOrNull(), language = info.originalLanguage))
            return
        }
        scope.launch {
            busy = src
            val r = try { resolveEpisodeSource(container, src, accounts, work, season, ep) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { null }
            busy = null
            if (r == null) { android.widget.Toast.makeText(context, "ما لقينا الحلقة ${ep.episodeNumber} في «$label». جرّب مصدر ثاني.", android.widget.Toast.LENGTH_LONG).show(); return@launch }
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
    fun markWatched(on: Boolean) {
        if (on) {
            if (mine.isEmpty()) container.history.save(WatchEntry(
                key = "mark:${info.id}:$season:${ep.episodeNumber}", kind = WatchEntry.EPISODE, itemId = "${ep.episodeNumber}",
                title = info.title, subtitle = "الموسم $season · الحلقة ${ep.episodeNumber}", image = TmdbApi.image(ep.stillPath, "w500") ?: work.image,
                tmdbId = info.id, positionMs = 1, durationMs = 1,
            ))
            else mine.forEach { e -> val dd = e.durationMs.coerceAtLeast(1); container.history.save(e.copy(durationMs = dd, positionMs = dd)) }
        } else mine.forEach { e ->
            if (e.key.startsWith("mark:")) container.history.remove(e.key) else container.history.save(e.copy(positionMs = 0, durationMs = e.durationMs.coerceAtLeast(1)))
        }
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().clickable(onClick = onDismiss), contentAlignment = if (d.tv || d.wide) Alignment.Center else Alignment.BottomCenter) {
            Column(
                Modifier.widthIn(max = 640.dp).fillMaxWidth().heightIn(max = (d.screenH * 0.92f).dp)
                    .clip(if (d.tv || d.wide) RoundedCornerShape(24.dp) else RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerLow).clickable(enabled = false) {}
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
                    Modifier.focusFrame().clip(RoundedCornerShape(50)).clickable { markWatched(!seen) }.padding(vertical = 6.dp, horizontal = 4.dp),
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
                        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).focusFrame(),
                        colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Color(0xFF1C1206)),
                    ) { Text("▶  كمّل من ${epClock(part.positionMs)}", fontWeight = FontWeight.Bold, fontSize = d.body) }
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
            else Text("▶  $label", fontSize = d.body, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Start, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (canDownload) OutlinedButton(onClick = onDownload, enabled = !busy, modifier = Modifier.size(50.dp).focusFrame(RoundedCornerShape(14.dp)),
            shape = RoundedCornerShape(14.dp), contentPadding = PaddingValues(0.dp)) { Text("⬇", fontSize = 18.sp, color = Gold) }
    }
}

private fun epClock(ms: Long): String {
    val s = ms / 1000
    return if (s >= 3600) String.format(Locale.US, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60) else String.format(Locale.US, "%d:%02d", s / 60, s % 60)
}
