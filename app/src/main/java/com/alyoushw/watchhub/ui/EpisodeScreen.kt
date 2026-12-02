package com.alyoushw.watchhub.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.alyoushw.watchhub.data.AiredEpisodeDto
import com.alyoushw.watchhub.data.Details
import com.alyoushw.watchhub.data.MediaType
import com.alyoushw.watchhub.data.TmdbApi
import com.alyoushw.watchhub.data.WatchEntry
import com.alyoushw.watchhub.data.openUrl
import com.alyoushw.watchhub.player.PlayerActivity
import com.alyoushw.watchhub.player.QueueItem
import kotlinx.coroutines.launch

/**
 * The page a «تابع المشاهدة» card opens instead of playing at once: the episode (or film) with its picture, watch / download,
 * links to the work and its seasons, and every episode of the season. Playing goes through the same paths as before.
 */
internal data class EpisodeTarget(val type: MediaType, val tmdbId: Int, val season: Int?, val episode: Int?)

/** The season and episode a history entry stands for, from whatever the source stored. */
internal fun WatchEntry.seasonEpisode(): Pair<Int, Int>? {
    sourceRef?.query?.let { q -> if (q.season != null && q.episode != null) return q.season to q.episode }
    animeRef?.let { r -> r.episode.toIntOrNull()?.let { return r.season.coerceAtLeast(1) to it } }
    val m = Regex("الموسم\\s*(\\d+)\\s*[·\\-]\\s*الحلقة\\s*(\\d+)").find(subtitle.orEmpty()) ?: return null
    return m.groupValues[1].toInt() to m.groupValues[2].toInt()
}

/** The work's TMDB page for an entry: the id it carries, else found by name (an anime only among animation). */
internal suspend fun resolveWork(container: com.alyoushw.watchhub.AppContainer, e: WatchEntry): Pair<MediaType, Int>? {
    e.fourURef?.let { r -> if (r.detailId != null) return (MediaType.fromPath(r.detailType.orEmpty()) ?: MediaType.TV) to r.detailId }
    e.sourceRef?.let { return it.query.type to it.query.tmdbId }
    e.animeRef?.let { r ->
        val known = MediaType.fromPath(r.detailType)
        if (known != null && known != MediaType.ANIME) return known to r.detailId
        val hit = findAnimeOnTmdb(container.api, e.title, movie = r.type == "MOVIE") ?: return null
        return (if (r.type == "MOVIE") MediaType.MOVIE else MediaType.TV) to hit.id
    }
    val type = if (e.kind == WatchEntry.EPISODE) MediaType.TV else MediaType.MOVIE
    e.tmdbId?.let { return type to it }
    val name = com.alyoushw.watchhub.data.XtreamApi.normalizeTitle(e.title)
    val hit = runCatching { container.api.search(name).firstOrNull { it.type == type } }.getOrNull() ?: return null
    return type to hit.id
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EpisodeScreen(
    entryKey: String,
    onBack: () -> Unit,
    onOpenTitle: (MediaType, Int) -> Unit,
    onOpenXtreamSeries: (String) -> Unit,
) {
    val container = appContainer()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val entries by container.history.entries.collectAsStateWithLifecycle()
    val savedDownloads by container.downloads.items.collectAsStateWithLifecycle()
    // From «تابع المشاهدة» (history), or a downloaded episode opened from the downloads page.
    val entry = entries.firstOrNull { it.key == entryKey }
        ?: remember(entryKey, savedDownloads) { container.downloads.find(entryKey)?.let { container.downloads.entryOf(it) } }
    if (entry == null) {
        Scaffold(topBar = { TopAppBar(title = { Text("") }, navigationIcon = { BackButton(onBack) }) }) { pad ->
            Box(Modifier.fillMaxSize().padding(pad)) { MessageBox("ما لقينا هذه الحلقة في سجلّك", actionLabel = "رجوع", onAction = onBack) }
        }
        return
    }
    val target = remember(entry.key) { entry.seasonEpisode() }
    var work by remember(entry.key) { mutableStateOf<Pair<MediaType, Int>?>(null) }
    var details by remember(entry.key) { mutableStateOf<Details?>(null) }
    var season by remember(entry.key) { mutableStateOf(target?.first ?: 1) }
    var episodes by remember(entry.key) { mutableStateOf<List<AiredEpisodeDto>>(emptyList()) }
    var loading by remember(entry.key) { mutableStateOf(true) }
    LaunchedEffect(entry.key) {
        work = resolveWork(container, entry)
        work?.let { (type, id) -> details = runCatching { container.api.details(type, id) }.getOrNull() }
        loading = false
    }
    LaunchedEffect(work, season) {
        val (type, id) = work ?: return@LaunchedEffect
        if (type == MediaType.TV) episodes = container.api.seasonEpisodes(id, season)
    }
    val isSeries = entry.kind == WatchEntry.EPISODE || entry.kind == WatchEntry.ANIME
    val trailer = remember(details) {
        details?.videos?.results.orEmpty().filter { it.site == "YouTube" && it.key.isNotBlank() && it.type in setOf("Trailer", "Teaser") }
            .sortedWith(compareByDescending<com.alyoushw.watchhub.data.Video> { it.type == "Trailer" }.thenByDescending { it.official }).firstOrNull()
    }
    val current = episodes.firstOrNull { season == target?.first && it.episodeNumber == target.second }
    val stillUrl = TmdbApi.image(current?.stillPath, "w780") ?: TmdbApi.image(details?.backdropPath, "w780") ?: entry.image
    val seasonsCount = details?.seasons?.count { it.seasonNumber > 0 } ?: 0

    // Source: the one this episode came from, or another chosen here (an IPTV folder, EgyBest…). Every episode of the list then plays
    // from the chosen source at once; it never sends you to the work's search page.
    val accounts by container.settings.xtreamAccounts.collectAsStateWithLifecycle()
    val lodynetOn by container.settings.lodynetEnabled.collectAsStateWithLifecycle()
    val options = remember(accounts, lodynetOn) {
        buildList {
            accounts.filter { it.isComplete }.forEach { add("xt:${it.id}" to it.label) }
            add("prov:egybest" to "EgyBest"); add("prov:topcinema" to "TopCinema"); add("prov:moviz-time" to "Moviz Time")
            if (lodynetOn) add("prov:lodynet" to "لودي نت")
        }
    }
    var chosen by remember(entry.key, options) {
        mutableStateOf(
            entry.sourceRef?.providerId?.let { "prov:$it" }?.takeIf { id -> options.any { it.first == id } }
                ?: entry.accountId?.let { "xt:$it" }?.takeIf { id -> options.any { it.first == id } },
        )
    }
    var picking by remember { mutableStateOf(false) }
    var busyEpisode by remember { mutableStateOf<Int?>(null) }
    val chosenLabel = options.firstOrNull { it.first == chosen }?.second

    fun playEpisode(ep: AiredEpisodeDto) {
        val tmdb = work?.second ?: return
        val src = chosen
        if (src == null) { picking = true; return }
        scope.launch {
            busyEpisode = ep.episodeNumber
            val ok = try {
                if (src.startsWith("xt:")) {
                    val account = accounts.firstOrNull { it.id == src.removePrefix("xt:") }
                    val item = account?.let {
                        container.xtream.findMatches(com.alyoushw.watchhub.data.XtreamKind.SERIES, tmdb,
                            listOfNotNull(details?.name, details?.originalName, entry.title), details?.year, it).firstOrNull()
                    }
                    val series = item?.let { container.xtream.series(it.id, account) }
                    val xe = series?.episodes?.firstOrNull { it.season == season && it.number == ep.episodeNumber }
                    if (account != null && item != null && series != null && xe != null) {
                        PlayerActivity.start(context, container.xtream.playUrls(xe, account),
                            WatchEntry.episode(account, item.id, series.name, series.cover, xe))
                        true
                    } else false
                } else {
                    val repo = when (src.removePrefix("prov:")) {
                        "egybest" -> container.egyBestSources; "topcinema" -> container.topCinemaSources
                        "moviz-time" -> container.movizTimeSources; "lodynet" -> container.lodyNetSources; else -> null
                    }
                    val d = details
                    val query = com.alyoushw.watchhub.data.SourceQuery(MediaType.TV, tmdb, d?.originalName ?: entry.title, d?.year?.toIntOrNull() ?: 0,
                        season, ep.episodeNumber, d?.imdbId ?: d?.externalIds?.imdbId, d?.name,
                        country = d?.originCountry?.firstOrNull(), language = d?.originalLanguage)
                    val found = repo?.search(query)?.sources?.firstOrNull { it.variants.isNotEmpty() }
                    val variant = found?.variants?.firstOrNull()
                    if (found != null && variant != null) {
                        val ref = com.alyoushw.watchhub.data.WatchSourceRef(found.providerId, found.id, query, variant.id, found.providerName)
                        val lookup = SourceLookup(query, entry.title, poster = TmdbApi.image(ep.stillPath, "w500"))
                        PlayerActivity.start(context, listOf(QueueItem(emptyList(), sourceEntry(lookup, ref))), 0)
                        true
                    } else false
                }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { false }
            busyEpisode = null
            if (!ok) android.widget.Toast.makeText(context, "ما لقينا الحلقة ${ep.episodeNumber} في «$chosenLabel». غيّر المصدر وجرّب.", android.widget.Toast.LENGTH_LONG).show()
        }
    }
    if (picking) androidx.compose.material3.AlertDialog(
        onDismissRequest = { picking = false },
        title = { Text("اختر المصدر") },
        text = {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items(options, key = { it.first }) { (id, label) ->
                    Text((if (id == chosen) "✓  " else "") + label, fontWeight = if (id == chosen) FontWeight.Bold else FontWeight.Normal,
                        color = if (id == chosen) Gold else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.fillMaxWidth().focusFrame(RoundedCornerShape(10.dp)).clip(RoundedCornerShape(10.dp))
                            .clickable { chosen = id; picking = false }.padding(horizontal = 12.dp, vertical = 12.dp))
                }
            }
        },
        confirmButton = { androidx.compose.material3.TextButton(modifier = Modifier.focusFrame(), onClick = { picking = false }) { Text("إغلاق") } },
    )

    fun play() {
        when {
            entry.sourceRef?.providerId == "tuktuk" -> work?.let { (t, i) -> onOpenTitle(t, i) } // a TukTuk link cannot be reopened: pick the server again
            entry.sourceRef != null || entry.fourURef != null || entry.animeRef != null ->
                PlayerActivity.start(context, listOf(QueueItem(emptyList(), entry)), 0)
            else -> PlayerActivity.start(context, container.xtream.playUrls(entry), entry)
        }
    }
    val downloadable = entry.sourceRef == null && entry.fourURef == null && entry.animeRef == null && !entry.isLive
    // Download state, live: «جاري التحميل» with its percentage, and a button on top (left) to follow or continue the downloads.
    val saved by container.downloads.items.collectAsStateWithLifecycle()
    val live by container.downloads.live.collectAsStateWithLifecycle()
    val dl = saved.firstOrNull { it.key == entry.key }
    val dlState = dl?.let { live[it.key] ?: container.downloads.state(it) }
    val downloaded = dlState?.done == true
    val downloading = dl != null && !downloaded
    var showDownloads by remember { mutableStateOf(false) }
    if (showDownloads) DownloadsPage(onClose = { showDownloads = false })

    Scaffold(
        contentWindowInsets = androidx.compose.foundation.layout.WindowInsets(0),
        topBar = {
            TopAppBar(
                title = { Text(if (isSeries) "الحلقة ${target?.second ?: ""}".trim() else entry.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { BackButton(onBack) },
                actions = {
                    if (saved.isNotEmpty()) androidx.compose.material3.TextButton(modifier = Modifier.focusFrame(), onClick = { showDownloads = true }) {
                        val running = saved.count { container.downloads.state(it).done.not() }
                        if (running > 0) androidx.compose.material3.CircularProgressIndicator(
                            progress = { (dlState?.progress ?: 0f).coerceIn(0f, 1f).takeIf { downloading } ?: 0f },
                            modifier = Modifier.size(16.dp), strokeWidth = 2.dp,
                        )
                        Text(if (running > 0) "  التنزيلات ($running)" else "  التنزيلات", color = Gold)
                    }
                },
            )
        },
    ) { pad ->
        val list = rememberLazyListState()
        val wideLayout = isTv() || isWideShort()
        LazyColumn(Modifier.fillMaxSize().padding(pad).tvScrollAssist(list), state = list, contentPadding = PaddingValues(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            val previewC: @Composable () -> Unit = {
                val shape = RoundedCornerShape(16.dp)
                Box(Modifier.padding(horizontal = 16.dp).fillMaxWidth().aspectRatio(16f / 9f).clip(shape).background(MaterialTheme.colorScheme.surfaceVariant)
                    .focusFrame(shape).clickable { play() }, contentAlignment = Alignment.Center) {
                    if (stillUrl != null) AsyncImage(model = stillUrl, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.7f)))))
                    Box(Modifier.size(58.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.55f)), contentAlignment = Alignment.Center) {
                        Icon(Icons.Filled.PlayArrow, contentDescription = "مشاهدة", tint = Color.White, modifier = Modifier.size(32.dp))
                    }
                    ProgressStrip(entry, Modifier.align(Alignment.BottomCenter))
                }
            }
            val titleC: @Composable () -> Unit = {
                Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(entry.title, fontSize = 17.sp, lineHeight = 22.sp, maxLines = 3, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.ExtraBold)
                    val line = buildString {
                        if (isSeries && target != null) append("الموسم ${target.first} · الحلقة ${target.second}")
                        current?.name?.takeIf { it.isNotBlank() && !it.startsWith("الحلقة") }?.let { append(" · $it") }
                    }.ifBlank { entry.subtitle.orEmpty() }
                    if (line.isNotBlank()) Text(line, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
                    if (entry.finished) Text("✓ تمت مشاهدتها", color = Color(0xFF3FC47A), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    else if (entry.durationMs > 0 && entry.positionMs > 5_000) Text(
                        "توقفت عند ${com.alyoushw.watchhub.player.formatTime(entry.positionMs)} من ${com.alyoushw.watchhub.player.formatTime(entry.durationMs)}",
                        color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp,
                    )
                    current?.overview?.takeIf { it.isNotBlank() }?.let { Text(it, fontSize = 13.sp, maxLines = 4, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp)) }
                }
            }
            val actionsC: @Composable () -> Unit = {
                Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = { play() }, modifier = Modifier.weight(1f).height(48.dp).focusFrame(),
                        colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Color(0xFF1C1206)),
                    ) {
                        Icon(Icons.Filled.PlayArrow, contentDescription = null)
                        Text(if (entry.positionMs > 5_000 && !entry.finished) "  مشاهدة · تكملة" else "  مشاهدة", fontWeight = FontWeight.Bold)
                    }
                    if (downloadable) OutlinedButton(
                        onClick = {
                            when {
                                downloaded -> container.downloads.remove(entry.key)
                                downloading -> showDownloads = true
                                else -> container.xtream.playUrls(entry).firstOrNull()?.let {
                                    container.downloads.start(entry, it)
                                    android.widget.Toast.makeText(context, "بدأ التحميل", android.widget.Toast.LENGTH_SHORT).show()
                                }
                            }
                        },
                        modifier = Modifier.weight(1f).height(48.dp).focusFrame(),
                    ) {
                        if (downloaded) Icon(Icons.Filled.Check, contentDescription = null)
                        if (downloading) androidx.compose.material3.CircularProgressIndicator(
                            progress = { (dlState?.progress ?: 0f).coerceIn(0f, 1f) }, modifier = Modifier.size(18.dp), strokeWidth = 2.dp,
                        )
                        Text(
                            when {
                                downloaded -> "  محمّلة · احذفها"
                                downloading -> "  جاري التحميل ${((dlState?.progress ?: 0f) * 100).toInt()}٪"
                                else -> "تحميل"
                            },
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
            val linksC: @Composable () -> Unit = {
                Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    work?.let { (t, i) ->
                        OutlinedButton(onClick = { onOpenTitle(t, i) }, modifier = Modifier.weight(1f).focusFrame()) { Text(if (isSeries) "صفحة العمل" else "صفحة الفيلم") }
                        if (isSeries && seasonsCount > 1) OutlinedButton(onClick = { onOpenTitle(t, i) }, modifier = Modifier.weight(1f).focusFrame()) { Text("المواسم") }
                    }
                    if (isSeries && work == null && entry.seriesId != null) OutlinedButton(
                        onClick = { entry.accountId?.let { container.settings.setActiveXtream(it) }; entry.seriesId?.let(onOpenXtreamSeries) },
                        modifier = Modifier.weight(1f).focusFrame(),
                    ) { Text("صفحة المسلسل (IPTV)") }
                    trailer?.let {
                        OutlinedButton(onClick = { context.openUrl("https://www.youtube.com/watch?v=${it.key}") }, modifier = Modifier.weight(1f).focusFrame()) { Text("الإعلان") }
                    }
                }
            }
            val sourceC: @Composable () -> Unit = {
                OutlinedButton(onClick = { picking = true }, modifier = Modifier.padding(horizontal = 16.dp).fillMaxWidth().focusFrame()) {
                    Text("المصدر: ${chosenLabel ?: "اختر المصدر"}  ▾", fontWeight = FontWeight.Bold)
                }
            }
            if (wideLayout) {
                // TV / wide screen: a small preview on the left, the info and buttons beside it on the right.
                item(key = "wide") {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
                        Column(Modifier.weight(1.3f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            titleC(); actionsC(); linksC(); if (isSeries) sourceC()
                        }
                        Box(Modifier.weight(1f)) { previewC() }
                    }
                }
            } else {
                // Phone: a small preview with the title beside it, then the buttons (the preview no longer fills the page).
                item(key = "head") {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(0.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(0.46f)) { previewC() }
                        Box(Modifier.weight(0.54f).padding(end = 0.dp)) { titleC() }
                    }
                }
                item(key = "actions") { actionsC() }
                item(key = "links") { linksC() }
                if (isSeries) item(key = "source") { sourceC() }
            }
            if (loading) item(key = "loading") { CenteredLoading() }
            if (isSeries && episodes.isNotEmpty()) {
                item(key = "season-head") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        SectionTitle("حلقات الموسم $season", Modifier.padding(horizontal = 16.dp))
                        val seasons = details?.seasons?.filter { it.seasonNumber > 0 }.orEmpty()
                        if (seasons.size > 1) LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(seasons, key = { it.seasonNumber }) { s ->
                                val on = s.seasonNumber == season
                                Text("الموسم ${s.seasonNumber}", fontSize = 13.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium,
                                    color = if (on) Color(0xFF1C1206) else MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.focusFrame(CircleShape).clip(CircleShape)
                                        .background(if (on) Gold else MaterialTheme.colorScheme.surfaceContainer)
                                        .clickable { season = s.seasonNumber }.padding(horizontal = 14.dp, vertical = 7.dp))
                            }
                        }
                    }
                }
                item(key = "episodes") {
                    val watched = entries.mapNotNull { e ->
                        val se = e.seasonEpisode() ?: return@mapNotNull null
                        val sameWork = e.tmdbId == work?.second || e.sourceRef?.query?.tmdbId == work?.second || e.title == entry.title
                        if (sameWork && e.finished) se else null
                    }.toSet()
                    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(episodes, key = { it.episodeNumber }) { ep ->
                            val isCurrent = season == target?.first && ep.episodeNumber == target.second
                            val shape = RoundedCornerShape(12.dp)
                            Column(Modifier.width(if (isTv()) 240.dp else 168.dp).focusHighlight(shape).clip(shape)
                                .clickable {
                                    // The current episode plays as it was; any other plays from the chosen source straight away.
                                    if (isCurrent) play() else playEpisode(ep)
                                }, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(shape).background(MaterialTheme.colorScheme.surfaceVariant)) {
                                    TmdbApi.image(ep.stillPath, "w300")?.let { AsyncImage(model = it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
                                    Text("الحلقة ${ep.episodeNumber}", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold,
                                        modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp).clip(RoundedCornerShape(6.dp)).background(Color.Black.copy(alpha = 0.7f)).padding(horizontal = 6.dp, vertical = 1.dp))
                                    if ((season to ep.episodeNumber) in watched) Text("✓ تمت مشاهدتها", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold,
                                        modifier = Modifier.align(Alignment.TopStart).padding(6.dp).clip(RoundedCornerShape(6.dp)).background(Color(0xFF2E9E62)).padding(horizontal = 6.dp, vertical = 2.dp))
                                    if (isCurrent) ProgressStrip(entry, Modifier.align(Alignment.BottomCenter))
                                }
                                Text(if (busyEpisode == ep.episodeNumber) "نجهّز الحلقة…" else ep.name?.takeIf { it.isNotBlank() } ?: "الحلقة ${ep.episodeNumber}", maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 12.sp,
                                    color = if (isCurrent) Gold else MaterialTheme.colorScheme.onSurface, fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal)
                                Text(if (isCurrent) "الحالية" else listOfNotNull(ep.runtime?.let { "$it د" }, ep.airDate).joinToString(" · "),
                                    fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                            }
                        }
                    }
                }
                val next = episodes.firstOrNull { season == target?.first && it.episodeNumber == (target?.second ?: 0) + 1 }
                if (next != null) item(key = "next") {
                    OutlinedButton(onClick = { playEpisode(next) }, modifier = Modifier.padding(horizontal = 16.dp).fillMaxWidth().focusFrame()) {
                        Text(if (busyEpisode == next.episodeNumber) "نجهّز الحلقة…" else "الحلقة التالية — الحلقة ${next.episodeNumber}")
                    }
                }
            }
        }
    }
}

@Composable
private fun BackButton(onBack: () -> Unit) {
    IconButton(modifier = Modifier.focusFrame(), onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع") }
}
