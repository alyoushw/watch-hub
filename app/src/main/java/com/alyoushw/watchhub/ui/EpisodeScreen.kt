package com.alyoushw.watchhub.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.verticalScroll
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
import com.alyoushw.watchhub.data.openYouTubeVideo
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
    // An IPTV series: the account's own list often carries its TMDB id (Arabic shows included).
    if (type == MediaType.TV && e.seriesId != null) {
        val account = container.settings.xtreamAccount(e.accountId)
        if (account != null) try {
            container.xtream.all(com.alyoushw.watchhub.data.XtreamKind.SERIES, account).firstOrNull { it.id == e.seriesId }
                ?.tmdb?.trim()?.toIntOrNull()?.takeIf { it > 0 }?.let { return type to it }
        } catch (c: kotlinx.coroutines.CancellationException) { throw c } catch (_: Exception) {}
    }
    return tmdbByName(container, e.title, type)?.let { type to it }
}

/** TMDB id of a title known only by its IPTV name: TMDB's search, keeping only a result that is this title by name (and year). */
internal suspend fun tmdbByName(container: com.alyoushw.watchhub.AppContainer, title: String, type: MediaType): Int? {
    // Else TMDB's search: the name as written (Arabic letters kept: «لعبة», not «لعبه»), then the cleaned one.
    val plain = title.replace(Regex("^\\s*[|\\[]?[A-Za-z0-9-]{2,6}[|\\]:]\\s*"), "").replace(Regex("\\(.*?\\)|\\[.*?]"), " ")
        .replace(Regex("\\b(19|20)\\d{2}\\b"), " ").replace(Regex("\\s+"), " ").trim()
    val name = com.alyoushw.watchhub.data.XtreamApi.normalizeTitle(title)
    // Only a result that is this show by name (and year when the IPTV name has one): never the first hit whatever it is
    // («شلة منتجة» must not open «شلة بطة»).
    val X = com.alyoushw.watchhub.data.XtreamApi
    // The other name some lists put in brackets («Drishyam: The Conclusion (Drishyam 3)»), matched as written.
    val alts = Regex("\\(([^()]{3,60})\\)").findAll(title).map { X.normalizeTitle(it.groupValues[1]) }
        .filter { it.length >= 3 && it.any { c -> c.isLetter() } }.toList()
    val wanted = setOf(name, X.arabicTitle(title)).filter { it.length >= 2 }.flatMap { listOf(it, X.coreTitle(it)) }.filter { it.length >= 2 }.toSet() + alts
    val year = Regex("\\b(19|20)\\d{2}\\b").find(title)?.value?.toIntOrNull()
    for (q in (listOf(plain, name) + alts).filter { it.length >= 2 }.distinct().take(4)) {
        val hits = try { container.api.search(q).filter { it.type == type } } catch (c: kotlinx.coroutines.CancellationException) { throw c } catch (_: Exception) { emptyList() }
        val hit = hits.firstOrNull { r ->
            // Its Arabic name or its original one (an English IPTV name is matched to «Breaking Bad», not «بريكنج باد»).
            val ns = listOfNotNull(r.name, r.title, r.originalName, r.originalTitle).map { X.normalizeTitle(it) }
            val y = (r.firstAirDate ?: r.releaseDate)?.take(4)?.toIntOrNull()
            ns.any { n -> n in wanted || X.coreTitle(n) in wanted } && (year == null || y == null || kotlin.math.abs(y - year) <= 1)
        }
        if (hit != null) return hit.id
    }
    return null
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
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
    var englishName by remember(entry.key) { mutableStateOf<String?>(null) }
    var season by remember(entry.key) { mutableStateOf(target?.first ?: 1) }
    var episodes by remember(entry.key) { mutableStateOf<List<AiredEpisodeDto>>(emptyList()) }
    var loading by remember(entry.key) { mutableStateOf(true) }
    LaunchedEffect(entry.key) {
        work = resolveWork(container, entry)
        work?.let { (type, id) ->
            details = runCatching { container.api.details(type, id) }.getOrNull()
            // Sites are searched by the English name (as the work page does), not the Arabic or Korean / Japanese one.
            englishName = container.api.englishTitle(type, id)
        }
        loading = false
    }
    // Seasons as people count them: a TMDB season that aired as separate runs (a long break between them) becomes separate seasons.
    var runs by remember(entry.key) { mutableStateOf<List<Pair<Int, List<AiredEpisodeDto>>>>(emptyList()) }
    var runSel by remember(entry.key) { mutableStateOf<Int?>(null) }
    LaunchedEffect(work, details) {
        val (type, id) = work ?: return@LaunchedEffect
        if (type != MediaType.TV) return@LaunchedEffect
        val ss = details?.seasons?.filter { it.seasonNumber > 0 }.orEmpty().take(12)
        if (ss.none { it.episodeCount >= 14 }) return@LaunchedEffect
        val all = ss.flatMap { sd ->
            val eps = container.api.seasonEpisodes(id, sd.seasonNumber)
            container.api.splitRuns(eps).filter { it.isNotEmpty() }.map { sd.seasonNumber to it }
        }
        if (all.size > ss.size) {
            runs = all
            runSel = all.indexOfFirst { (sn, eps) -> sn == target?.first && eps.any { it.episodeNumber == target.second } }.takeIf { it >= 0 } ?: 0
        }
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

    // Source: the one this episode came from, or another chosen here. Every episode of the list then plays (or downloads) from the
    // chosen source at once; it never sends you to the work's search page. An anime's sources are Animeify and the IPTV accounts only.
    val accounts by container.settings.xtreamAccounts.collectAsStateWithLifecycle()
    val lodynetOn by container.settings.lodynetEnabled.collectAsStateWithLifecycle()
    val isAnime = entry.animeRef != null || entry.kind == WatchEntry.ANIME ||
        (details?.genres.orEmpty().any { it.id == 16 } && details?.originalLanguage == "ja")
    val options = remember(accounts, lodynetOn, isAnime, isSeries) {
        buildList {
            if (isAnime && isSeries) add("anime:animeify" to "أنمي فاي")
            accounts.filter { it.isComplete }.forEach { add("xt:${it.id}" to it.label) }
            if (!isAnime) {
                add("prov:tuktuk" to "TukTuk")
                add("prov:egybest" to "EgyBest"); add("prov:topcinema" to "TopCinema"); add("prov:moviz-time" to "Moviz Time")
                if (lodynetOn) add("prov:lodynet" to "لودي نت")
            }
        }
    }
    var chosen by remember(entry.key, options) {
        mutableStateOf(
            (if (entry.animeRef != null) "anime:animeify" else null)?.takeIf { id -> options.any { it.first == id } }
                ?: entry.sourceRef?.providerId?.let { "prov:$it" }?.takeIf { id -> options.any { it.first == id } }
                ?: entry.accountId?.let { "xt:$it" }?.takeIf { id -> options.any { it.first == id } }
                ?: if (isAnime) "anime:animeify" else null,
        )
    }
    var picking by remember { mutableStateOf(false) }
    // TukTuk sits behind Cloudflare: its hidden in-app browser finds the episode's servers and plays the first one at once.
    var tukFor by remember { mutableStateOf<com.alyoushw.watchhub.data.SourceQuery?>(null) }
    var busyEpisode by remember { mutableStateOf<Int?>(null) }
    var menuFor by remember { mutableStateOf<AiredEpisodeDto?>(null) }
    val chosenLabel = options.firstOrNull { it.first == chosen }?.second

    /** One episode from the chosen source: its watch entry, and its links when the source gives them directly (IPTV). */
    suspend fun resolve(ep: AiredEpisodeDto, season: Int): Pair<WatchEntry, List<String>?>? {
        val tmdb = work?.second ?: return null
        val src = chosen ?: return null
        val d = details
        val w = EpisodeWork(tmdb, d?.name, d?.originalName, entry.title, d?.year, d?.imdbId ?: d?.externalIds?.imdbId,
            d?.originCountry?.firstOrNull(), d?.originalLanguage, englishName, entry.image)
        return resolveEpisodeSource(container, src, accounts, w, season, ep, runs)
    }

    fun withEpisode(ep: AiredEpisodeDto, download: Boolean, inSeason: Int = season) {
        if (chosen == null) { picking = true; return }
        if (chosen == "prov:tuktuk") {
            if (download) { android.widget.Toast.makeText(context, "توك توك ما يدعم التحميل داخل التطبيق. اختر أحد حساباتك.", android.widget.Toast.LENGTH_LONG).show(); return }
            val tmdb = work?.second ?: return
            val d = details
            tukFor = com.alyoushw.watchhub.data.SourceQuery(MediaType.TV, tmdb, d?.originalName ?: entry.title, d?.year?.toIntOrNull() ?: 0,
                inSeason, ep.episodeNumber, d?.imdbId ?: d?.externalIds?.imdbId, englishName ?: d?.name,
                seasonYear = d?.seasons?.firstOrNull { it.seasonNumber == inSeason }?.airDate?.take(4)?.toIntOrNull(),
                country = d?.originCountry?.firstOrNull(), language = d?.originalLanguage)
            return
        }
        scope.launch {
            busyEpisode = ep.episodeNumber
            val r = try { resolve(ep, inSeason) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { null }
            busyEpisode = null
            if (r == null) {
                android.widget.Toast.makeText(context, "ما لقينا الحلقة ${ep.episodeNumber} في «$chosenLabel». غيّر المصدر وجرّب.", android.widget.Toast.LENGTH_LONG).show()
                return@launch
            }
            // The same episode as this page: it keeps its place (continues where you stopped) on the new source.
            val isThis = inSeason == target?.first && ep.episodeNumber == target.second
            val (e0, urls) = r
            val e = if (isThis && e0.positionMs == 0L) e0.copy(positionMs = entry.positionMs, durationMs = entry.durationMs) else e0
            when {
                !download && urls != null -> PlayerActivity.start(context, urls, e)
                !download -> PlayerActivity.start(context, listOf(QueueItem(emptyList(), e)), 0)
                urls != null && urls.isNotEmpty() -> { container.downloads.start(e, urls.first()); android.widget.Toast.makeText(context, "بدأ تحميل الحلقة ${ep.episodeNumber}", android.widget.Toast.LENGTH_SHORT).show() }
                e.animeRef != null -> { container.downloads.startAnime(listOf(e)); android.widget.Toast.makeText(context, "بدأ تحميل الحلقة ${ep.episodeNumber}", android.widget.Toast.LENGTH_SHORT).show() }
                else -> android.widget.Toast.makeText(context, "هذا المصدر ما يدعم التحميل. اختر أنمي فاي أو أحد حساباتك.", android.widget.Toast.LENGTH_LONG).show()
            }
        }
    }
    fun playEpisode(ep: AiredEpisodeDto) = withEpisode(ep, false)

    /** A film from the chosen source (an IPTV account, or one of the sites); it continues from where this one stopped. */
    fun playMovie() {
        val src = chosen ?: run { picking = true; return }
        val tmdb = work?.second ?: return
        val d = details
        val query = com.alyoushw.watchhub.data.SourceQuery(MediaType.MOVIE, tmdb, d?.originalTitle ?: d?.title ?: entry.title, d?.year?.toIntOrNull() ?: 0,
            imdbId = d?.imdbId ?: d?.externalIds?.imdbId, searchTitle = englishName ?: d?.title,
            country = d?.originCountry?.firstOrNull(), language = d?.originalLanguage)
        if (src == "prov:tuktuk") { tukFor = query; return }
        scope.launch {
            busyEpisode = 0
            val r: Pair<WatchEntry, List<String>?>? = try {
                when {
                    src.startsWith("xt:") -> {
                        val account = accounts.firstOrNull { it.id == src.removePrefix("xt:") }
                        val item = account?.let { a ->
                            container.xtream.findMatches(com.alyoushw.watchhub.data.XtreamKind.MOVIE, tmdb,
                                (listOfNotNull(d?.title, d?.originalTitle, entry.title) + container.api.alternativeTitles(MediaType.MOVIE, tmdb)).distinct(), d?.year, a).firstOrNull()?.let { m -> a to m }
                        }
                        item?.let { (acc, xi) -> WatchEntry.movie(xi, acc, tmdb) to container.xtream.playUrls(xi, acc) }
                    }
                    else -> {
                        val repo = when (src.removePrefix("prov:")) {
                            "egybest" -> container.egyBestSources; "topcinema" -> container.topCinemaSources
                            "moviz-time" -> container.movizTimeSources; "lodynet" -> container.lodyNetSources; else -> null
                        }
                        val found = repo?.search(query)?.sources?.firstOrNull { it.variants.isNotEmpty() }
                        found?.let {
                            val ref = com.alyoushw.watchhub.data.WatchSourceRef(it.providerId, it.id, query, it.variants.first().id, it.providerName)
                            sourceEntry(SourceLookup(query, entry.title, poster = stillUrl), ref) to null
                        }
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { null }
            busyEpisode = null
            if (r == null) {
                android.widget.Toast.makeText(context, "ما لقينا الفيلم في «$chosenLabel». غيّر المصدر وجرّب.", android.widget.Toast.LENGTH_LONG).show()
                return@launch
            }
            val (e0, urls) = r
            val e = if (e0.positionMs == 0L) e0.copy(positionMs = entry.positionMs, durationMs = entry.durationMs) else e0
            if (urls != null) PlayerActivity.start(context, urls, e) else PlayerActivity.start(context, listOf(QueueItem(emptyList(), e)), 0)
        }
    }

    // Watched / not watched, by hand (long press on an episode): stored in the history like a real view.
    val workId = work?.second
    fun sameEpisode(e: WatchEntry, s: Int, n: Int): Boolean {
        val se = e.seasonEpisode() ?: return false
        val sameWork = (workId != null && (e.tmdbId == workId || e.sourceRef?.query?.tmdbId == workId)) || e.title == entry.title
        return sameWork && se == (s to n)
    }
    fun markWatched(ep: AiredEpisodeDto, watched: Boolean) {
        val mine = entries.filter { sameEpisode(it, season, ep.episodeNumber) }
        if (watched) {
            if (mine.isEmpty()) container.history.save(WatchEntry(
                key = "mark:${workId ?: entry.title}:$season:${ep.episodeNumber}", kind = WatchEntry.EPISODE, itemId = "${ep.episodeNumber}",
                title = entry.title, subtitle = "الموسم $season · الحلقة ${ep.episodeNumber}", image = TmdbApi.image(ep.stillPath, "w500") ?: entry.image,
                tmdbId = workId, positionMs = 1, durationMs = 1,
            ))
            else mine.forEach { e -> val d = e.durationMs.coerceAtLeast(1); container.history.save(e.copy(durationMs = d, positionMs = d)) }
        } else mine.forEach { e ->
            if (e.key.startsWith("mark:")) container.history.remove(e.key) else container.history.save(e.copy(positionMs = 0, durationMs = e.durationMs.coerceAtLeast(1)))
        }
    }

    if (picking) FilterSheetLike("اختر المصدر", options.map { it.second }, options.indexOfFirst { it.first == chosen }) { i -> chosen = options[i].first; picking = false }

    // The source this episode was watched on. Choosing another one makes «مشاهدة» (and this episode's card) play from the new one.
    val originalSource = when {
        entry.animeRef != null -> "anime:animeify"
        entry.sourceRef != null -> "prov:${entry.sourceRef.providerId}"
        entry.accountId != null -> "xt:${entry.accountId}"
        else -> null
    }
    val switched = chosen != null && chosen != originalSource
    fun play() {
        if (switched && !isSeries) { playMovie(); return }
        if (switched && target != null) { withEpisode(current ?: AiredEpisodeDto(episodeNumber = target.second), false, target.first); return }
        when {
            // A TukTuk link expires: its servers are looked up again and the first one plays.
            entry.sourceRef?.providerId == "tuktuk" -> tukFor = entry.sourceRef.query
            entry.sourceRef != null || entry.fourURef != null || entry.animeRef != null ->
                PlayerActivity.start(context, listOf(QueueItem(emptyList(), entry)), 0)
            else -> PlayerActivity.start(context, container.xtream.playUrls(entry), entry)
        }
    }
    val downloadable = entry.sourceRef == null && entry.fourURef == null && !entry.isLive
    val saved by container.downloads.items.collectAsStateWithLifecycle()
    val live by container.downloads.live.collectAsStateWithLifecycle()
    val dl = saved.firstOrNull { it.key == entry.key }
    val dlState = dl?.let { live[it.key] ?: container.downloads.state(it) }
    val downloaded = dlState?.done == true
    val downloading = dl != null && !downloaded
    var showDownloads by remember { mutableStateOf(false) }
    if (showDownloads) DownloadsPage(onClose = { showDownloads = false })
    val watchedSet = remember(entries, workId) {
        entries.filter { it.finished }.mapNotNull { e ->
            val se = e.seasonEpisode() ?: return@mapNotNull null
            val sameWork = (workId != null && (e.tmdbId == workId || e.sourceRef?.query?.tmdbId == workId)) || e.title == entry.title
            if (sameWork) se else null
        }.toSet()
    }
    tukFor?.let { q ->
        androidx.activity.compose.BackHandler { tukFor = null }
        TukTukFinderScreen(SourceLookup(q, details?.name ?: entry.title, poster = stillUrl, providerId = "tuktuk"), TUKTUK_HOME, autoPlay = true) { tukFor = null }
        return
    }
    val tv = isTv()
    val list = rememberLazyListState()
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
    LazyColumn(Modifier.fillMaxSize().readableWidth(980.dp).tvScrollAssist(list), state = list, contentPadding = PaddingValues(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        // 1 · the episode's picture (about a third of the screen), fading into the page, with the title on it.
        item(key = "hero") {
            val screenH = androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp.dp
            Box(Modifier.fillMaxWidth().statusBarsPadding().height(if (tv) (screenH * 0.42f).coerceIn(220.dp, 340.dp) else (screenH * 0.34f).coerceIn(230.dp, 320.dp)).clickable { play() }) {
                if (stillUrl != null) AsyncImage(model = stillUrl, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.35f), Color.Transparent, MaterialTheme.colorScheme.background.copy(alpha = 0.85f), MaterialTheme.colorScheme.background))))
                Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(40.dp).focusFrame(CircleShape).clip(CircleShape).background(Color.Black.copy(alpha = 0.45f)).clickable(onClick = onBack), contentAlignment = Alignment.Center) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع", tint = Color.White)
                    }
                    Spacer(Modifier.weight(1f))
                    if (saved.isNotEmpty()) {
                        val running = saved.count { !container.downloads.state(it).done }
                        Row(Modifier.focusFrame(RoundedCornerShape(50)).clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = 0.45f))
                            .border(1.dp, Gold.copy(alpha = 0.6f), RoundedCornerShape(50)).clickable { showDownloads = true }.padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(WhIcons.Download, contentDescription = null, tint = Gold, modifier = Modifier.size(16.dp))
                            Text(if (running > 0) "التنزيلات ($running)" else "التنزيلات", color = Gold, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                        }
                    }
                }
                Column(Modifier.align(Alignment.BottomStart).padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (isSeries && target != null) Text("الموسم ${target.first} · الحلقة ${target.second}", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1,
                        modifier = Modifier.clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = 0.5f)).border(1.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 3.dp))
                    val shownName = details?.name?.takeIf { it.isNotBlank() } ?: entry.title
                    Text(shownName, fontSize = 20.sp, lineHeight = 25.sp, fontWeight = FontWeight.ExtraBold, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    secondName(shownName, englishName, details?.originalName, entry.title)?.let {
                        Text(it, fontSize = 13.sp, color = Color.White.copy(alpha = 0.75f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    val meta = listOfNotNull(
                        if (isAnime) "أنمي" else if (isSeries) "مسلسل" else "فيلم", details?.year,
                        current?.name?.takeIf { it.isNotBlank() && !it.startsWith("الحلقة") && !it.startsWith("Episode") },
                    ).joinToString(" · ")
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(meta, fontSize = 12.sp, color = Color.White.copy(alpha = 0.8f), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                        when {
                            entry.finished -> Text("  ✓ تمت مشاهدتها", fontSize = 12.sp, color = Color(0xFF3FC47A), fontWeight = FontWeight.Bold, maxLines = 1)
                            entry.durationMs > 0 && entry.positionMs > 5_000 -> Text("  توقفت عند ${com.alyoushw.watchhub.player.formatTime(entry.positionMs)}", fontSize = 12.sp, color = Gold, maxLines = 1)
                        }
                    }
                }
                ProgressStrip(entry, Modifier.align(Alignment.BottomCenter))
            }
        }
        // 2 · watch, and download beside it.
        item(key = "actions") {
            Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Button(
                    onClick = { play() }, modifier = Modifier.weight(1f).height(50.dp).focusFrame(),
                    colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Color(0xFF1C1206)),
                ) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = null)
                    Text(
                        when { entry.positionMs > 5_000 && !entry.finished -> " تكملة"; isSeries && target != null -> " مشاهدة الحلقة ${target.second}"; else -> " مشاهدة" },
                        fontWeight = FontWeight.ExtraBold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                if (downloadable) OutlinedButton(
                    onClick = {
                        when {
                            downloaded || downloading -> showDownloads = true
                            switched && target != null -> withEpisode(current ?: AiredEpisodeDto(episodeNumber = target.second), true, target.first)
                            entry.animeRef != null -> { container.downloads.startAnime(listOf(entry)); android.widget.Toast.makeText(context, "بدأ التحميل", android.widget.Toast.LENGTH_SHORT).show() }
                            else -> container.xtream.playUrls(entry).firstOrNull()?.let {
                                container.downloads.start(entry, it)
                                android.widget.Toast.makeText(context, "بدأ التحميل", android.widget.Toast.LENGTH_SHORT).show()
                            }
                        }
                    },
                    modifier = Modifier.height(50.dp).widthIn(min = 112.dp).focusFrame(),
                    border = androidx.compose.foundation.BorderStroke(1.5.dp, Gold.copy(alpha = 0.7f)),
                ) {
                    when {
                        downloaded -> { Icon(Icons.Filled.Check, contentDescription = null, tint = Gold, modifier = Modifier.size(18.dp)); Text(" محمّلة", color = Gold, fontWeight = FontWeight.Bold, maxLines = 1) }
                        downloading -> { androidx.compose.material3.CircularProgressIndicator(progress = { (dlState?.progress ?: 0f).coerceIn(0f, 1f) }, modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = Gold)
                            Text(" ${((dlState?.progress ?: 0f) * 100).toInt()}٪", color = Gold, fontWeight = FontWeight.Bold, maxLines = 1) }
                        else -> { Icon(WhIcons.Download, contentDescription = null, tint = Gold, modifier = Modifier.size(18.dp)); Text(" تحميل", color = Gold, fontWeight = FontWeight.Bold, maxLines = 1) }
                    }
                }
            }
        }
        // 3 · the source, the work's page, the trailer: round icons with a short label each.
        item(key = "icons") {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                RoundAction(WhIcons.Layers, "المصدر", chosenLabel ?: "اختر", highlight = true) { picking = true }
                // The platform (TMDB) page, when the work is known.
                work?.let { (t, i) -> RoundAction(WhIcons.Article, if (isSeries) "صفحة المنصة" else "صفحة الفيلم", null) { onOpenTitle(t, i) } }
                // The IPTV series page, shown whenever the episode came from an account — beside the platform page, not instead of it.
                if (isSeries && entry.seriesId != null && entry.accountId != null) RoundAction(WhIcons.LiveTv, "صفحة المسلسل", "IPTV") {
                    entry.accountId.let { container.settings.setActiveXtream(it) }; entry.seriesId.let(onOpenXtreamSeries)
                }
                trailer?.let { RoundAction(WhIcons.Trailer, "الإعلان", null) { context.openYouTubeVideo(it.key) } }
            }
        }
        current?.overview?.takeIf { it.isNotBlank() }?.let { o ->
            item(key = "overview") { Text(o, fontSize = 13.sp, lineHeight = 20.sp, maxLines = 3, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp)) }
        }
        if (loading) item(key = "loading") { CenteredLoading() }
        if (isSeries && (episodes.isNotEmpty() || (details?.seasons?.count { it.seasonNumber > 0 } ?: 0) > 1)) {
            val next = episodes.firstOrNull { season == target?.first && it.episodeNumber == (target?.second ?: 0) + 1 }
            item(key = "ep-head") {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    SectionTitle("الحلقات", Modifier.weight(1f))
                    if (next != null) Text(if (busyEpisode == next.episodeNumber) "نجهّز…" else "الحلقة التالية ${next.episodeNumber} ›", color = Gold, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1,
                        modifier = Modifier.focusFrame(RoundedCornerShape(8.dp)).clip(RoundedCornerShape(8.dp)).clickable { playEpisode(next) }.padding(horizontal = 6.dp, vertical = 4.dp))
                }
            }
            // Seasons: three or fewer as equal tabs in one frame; more as a strip that scrolls (the current one chosen).
            data class SeasonTab(val label: String, val on: Boolean, val pick: () -> Unit)
            val tmdbSeasons = details?.seasons?.filter { it.seasonNumber > 0 }.orEmpty()
            val tabs = if (runs.isNotEmpty()) runs.mapIndexed { i, (sn, _) -> SeasonTab("الموسم ${i + 1}", i == runSel) { runSel = i; season = sn } }
            else tmdbSeasons.map { sd -> SeasonTab(sd.name?.takeIf { it.isNotBlank() && !it.startsWith("Season") && !it.startsWith("الموسم") } ?: "الموسم ${sd.seasonNumber}", sd.seasonNumber == season) { season = sd.seasonNumber } }
            if (tabs.size in 2..3) item(key = "seasons") {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp).clip(RoundedCornerShape(22.dp)).background(MaterialTheme.colorScheme.surfaceContainer)
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(22.dp)).padding(4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    tabs.forEach { t ->
                        val bg by androidx.compose.animation.animateColorAsState(if (t.on) Gold else Color.Transparent, label = "season")
                        Box(Modifier.weight(1f).height(38.dp).focusFrame(RoundedCornerShape(18.dp)).clip(RoundedCornerShape(18.dp)).background(bg).clickable { t.pick() },
                            contentAlignment = Alignment.Center) {
                            Text(t.label, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, color = if (t.on) Color(0xFF1C1206) else MaterialTheme.colorScheme.onSurface)
                        }
                    }
                }
            } else if (tabs.size > 3) item(key = "seasons") {
                val strip = rememberLazyListState(initialFirstVisibleItemIndex = tabs.indexOfFirst { it.on }.coerceAtLeast(0))
                LazyRow(state = strip, contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(tabs.size) { i ->
                        val t = tabs[i]
                        Text(t.label, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1,
                            color = if (t.on) Color(0xFF1C1206) else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.focusFrame(RoundedCornerShape(18.dp)).clip(RoundedCornerShape(18.dp))
                                .background(if (t.on) Gold else MaterialTheme.colorScheme.surfaceContainer).clickable { t.pick() }.padding(horizontal = 14.dp, vertical = 8.dp))
                    }
                }
            }
            item(key = "episodes") {
                val shownEps = runs.getOrNull(runSel ?: -1)?.second ?: episodes
                val strip = rememberLazyListState(initialFirstVisibleItemIndex = (if (season == target?.first) shownEps.indexOfFirst { it.episodeNumber == target.second } else 0).coerceAtLeast(0))
                LazyRow(state = strip, contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(shownEps, key = { it.episodeNumber }) { ep ->
                        val isCurrent = season == target?.first && ep.episodeNumber == target.second
                        val seen = (season to ep.episodeNumber) in watchedSet
                        val shape = RoundedCornerShape(12.dp)
                        Column(Modifier.width(if (tv) 210.dp else 146.dp).focusHighlight(shape).clip(shape)
                            .remoteLongPress(onLongPress = { menuFor = ep }, onClick = { if (isCurrent) play() else playEpisode(ep) })
                            .combinedClickable(onClick = { if (isCurrent) play() else playEpisode(ep) }, onLongClick = { menuFor = ep }),
                            verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(shape).background(MaterialTheme.colorScheme.surfaceVariant)
                                .then(if (isCurrent) Modifier.border(2.dp, Gold, shape) else Modifier)) {
                                TmdbApi.image(ep.stillPath, "w300")?.let { AsyncImage(model = it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
                                Text("${ep.episodeNumber}", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold,
                                    modifier = Modifier.align(Alignment.BottomEnd).padding(5.dp).clip(RoundedCornerShape(6.dp)).background(Color.Black.copy(alpha = 0.7f)).padding(horizontal = 7.dp, vertical = 1.dp))
                                if (seen) Box(Modifier.align(Alignment.TopStart).padding(5.dp).size(20.dp).clip(CircleShape).background(Color(0xFF2E9E62)), contentAlignment = Alignment.Center) {
                                    Icon(Icons.Filled.Check, contentDescription = "شوهدت", tint = Color.White, modifier = Modifier.size(13.dp))
                                }
                                if (busyEpisode == ep.episodeNumber) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.5f)), contentAlignment = Alignment.Center) {
                                    androidx.compose.material3.CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp, color = Gold)
                                }
                                if (isCurrent) ProgressStrip(entry, Modifier.align(Alignment.BottomCenter))
                            }
                            Text(ep.name?.takeIf { it.isNotBlank() } ?: "الحلقة ${ep.episodeNumber}", maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 12.sp,
                                color = if (isCurrent) Gold else MaterialTheme.colorScheme.onSurface, fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal)
                            Text(if (isCurrent) "الحالية" else listOfNotNull(ep.runtime?.let { "$it د" }, ep.airDate).joinToString(" · "),
                                fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
    }
    // Long press on an episode: watched / not watched / from the start / download / play.
    menuFor?.let { ep ->
        val seen = (season to ep.episodeNumber) in watchedSet
        EpisodeMenu("الحلقة ${ep.episodeNumber}", ep.name, seen, onDismiss = { menuFor = null },
            onWatched = { markWatched(ep, true) }, onUnwatched = { markWatched(ep, false) },
            onRestart = {
                entries.filter { sameEpisode(it, season, ep.episodeNumber) }.forEach { e -> container.history.save(e.copy(positionMs = 0, durationMs = e.durationMs.coerceAtLeast(1))) }
                if (season == target?.first && ep.episodeNumber == target.second) {
                    val fresh = entry.copy(positionMs = 0)
                    if (entry.animeRef != null || entry.sourceRef != null || entry.fourURef != null) PlayerActivity.start(context, listOf(QueueItem(emptyList(), fresh)), 0)
                    else PlayerActivity.start(context, container.xtream.playUrls(entry), fresh)
                }
                else playEpisode(ep)
            },
            onDownload = { withEpisode(ep, true) }, onPlay = { playEpisode(ep) })
    }
}

/** A round icon with a short label (and a second line, e.g. the source's name). */
@Composable
private fun RoundAction(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, sub: String?, highlight: Boolean = false, onClick: () -> Unit) {
    Column(Modifier.widthIn(min = 72.dp, max = 110.dp).focusFrame(RoundedCornerShape(14.dp)).clip(RoundedCornerShape(14.dp)).clickable(onClick = onClick).padding(vertical = 6.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(Modifier.size(46.dp).clip(CircleShape).background(if (highlight) Gold.copy(alpha = 0.12f) else MaterialTheme.colorScheme.surfaceContainer)
            .border(1.dp, if (highlight) Gold.copy(alpha = 0.75f) else MaterialTheme.colorScheme.outlineVariant, CircleShape), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, tint = if (highlight) Gold else MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(21.dp))
        }
        Text(label, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        if (sub != null) Text(sub, fontSize = 11.sp, color = if (highlight) Gold else MaterialTheme.colorScheme.onSurfaceVariant, fontWeight = FontWeight.Bold,
            maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}

/** A list of choices from the bottom of the screen (the remote walks through them). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FilterSheetLike(title: String, options: List<String>, selected: Int, onPick: (Int) -> Unit) {
    androidx.compose.material3.ModalBottomSheet(onDismissRequest = { onPick(selected.coerceAtLeast(0)) }) {
        // Scrolls: on a wide TV the sheet is short and the last options were cut off.
        Column(Modifier.fillMaxWidth().verticalScroll(androidx.compose.foundation.rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            options.forEachIndexed { i, o ->
                val on = i == selected
                Row(Modifier.fillMaxWidth().focusFrame(RoundedCornerShape(14.dp)).clip(RoundedCornerShape(14.dp))
                    .background(if (on) Gold.copy(alpha = 0.1f) else Color.Transparent).border(1.dp, if (on) Gold else Color.Transparent, RoundedCornerShape(14.dp))
                    .clickable { onPick(i) }.padding(horizontal = 14.dp, vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(o, fontSize = 15.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium, color = if (on) Gold else MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (on) Icon(Icons.Filled.Check, contentDescription = null, tint = Gold)
                }
            }
        }
    }
}

/** Long press on an episode. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EpisodeMenu(title: String, name: String?, seen: Boolean, onDismiss: () -> Unit, onWatched: () -> Unit, onUnwatched: () -> Unit,
    onRestart: () -> Unit, onDownload: () -> Unit, onPlay: () -> Unit) {
    androidx.compose.material3.ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().verticalScroll(androidx.compose.foundation.rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            name?.takeIf { it.isNotBlank() && !it.startsWith("الحلقة") }?.let { Text(it, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            Spacer(Modifier.height(6.dp))
            listOf(
                Triple("✓", "تمت المشاهدة", onWatched), Triple("✗", "لم تُشاهد", onUnwatched), Triple("↺", "ابدأ من البداية", onRestart),
                Triple("⬇", "تحميل", onDownload), Triple("▶", "تشغيل", onPlay),
            ).forEachIndexed { i, (sym, label, action) ->
                val on = (i == 0 && seen) || (i == 1 && !seen)
                Row(Modifier.fillMaxWidth().focusFrame(RoundedCornerShape(14.dp)).clip(RoundedCornerShape(14.dp))
                    .background(if (on) Gold.copy(alpha = 0.1f) else Color.Transparent).clickable { action(); onDismiss() }.padding(horizontal = 14.dp, vertical = 13.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Text(sym, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = when (i) { 0 -> Color(0xFF3FC47A); 3 -> Gold; else -> MaterialTheme.colorScheme.onSurface })
                    Text(label, fontSize = 15.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium, modifier = Modifier.weight(1f))
                    if (on) Icon(Icons.Filled.Check, contentDescription = null, tint = Gold, modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}

@Composable
private fun BackButton(onBack: () -> Unit) {
    IconButton(modifier = Modifier.focusFrame(), onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع") }
}

private val ARABIC_ORDINALS = listOf("الاول", "الثاني", "الثالث", "الرابع", "الخامس", "السادس", "السابع", "الثامن", "التاسع", "العاشر")

/** The season an IPTV entry's own name gives («بطن وظهر 3», «S03», «الموسم الثالث», «الجزء 2»), or null. */
internal fun seasonInName(raw: String): Int? {
    // Without the provider's tag («AR-S:»), brackets, years and quality words; Arabic letters folded.
    val t = com.alyoushw.watchhub.data.XtreamApi.normalizeTitle(raw)
    Regex("(?:الموسم|موسم|الجزء|جزء|season|s)\\s*0?(\\d{1,2})\\b").find(t)?.let { return it.groupValues[1].toIntOrNull() }
    Regex("(?:الموسم|موسم|الجزء|جزء)\\s+(\\S+)").find(t)?.groupValues?.get(1)?.let { w ->
        ARABIC_ORDINALS.indexOfFirst { it == w }.takeIf { it >= 0 }?.let { return it + 1 }
    }
    // A number at the end of the name: «بطن وظهر 3».
    return Regex("\\s(\\d{1,2})\\s*$").find(t.trim().let { " $it" })?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it in 2..30 }
}

/** What a source needs to find one episode of a series. */
internal class EpisodeWork(
    val tmdb: Int, val name: String?, val originalName: String?, val title: String, val year: String?, val imdbId: String?,
    val country: String?, val language: String?, val englishName: String?, val image: String?,
)

/**
 * One episode from a source: «xt:<account>» (my IPTV subscriptions), «anime:animeify», or «prov:<site>».
 * Its watch entry, and its links when the source gives them directly (IPTV).
 */
internal suspend fun resolveEpisodeSource(
    container: com.alyoushw.watchhub.AppContainer, src: String, accounts: List<com.alyoushw.watchhub.data.XtreamAccount>,
    w: EpisodeWork, season: Int, ep: AiredEpisodeDto, runs: List<Pair<Int, List<AiredEpisodeDto>>> = emptyList(),
): Pair<WatchEntry, List<String>?>? {
        val tmdb = w.tmdb
        // Seasons split into runs: the run's own season number and episode number (how IPTV folders and Animeify count them).
        val runIndex = runs.indexOfFirst { (sn, eps) -> sn == season && eps.any { it.episodeNumber == ep.episodeNumber } }
        val inRun = runs.getOrNull(runIndex)?.second?.indexOfFirst { it.episodeNumber == ep.episodeNumber }?.plus(1)
        return when {
            src.startsWith("xt:") -> {
                val account = accounts.firstOrNull { it.id == src.removePrefix("xt:") } ?: return null
                // Every version the account has (one with all seasons, or one entry per season): the one that has this episode.
                val items = container.xtream.findMatches(com.alyoushw.watchhub.data.XtreamKind.SERIES, tmdb,
                    (listOfNotNull(w.name, w.originalName, w.title, w.englishName) + container.api.alternativeTitles(MediaType.TV, tmdb)).distinct(), w.year, account)
                // An entry named for this season («بطن وظهر 3», «… الجزء الثالث») is tried first.
                val ordered = items.sortedByDescending { seasonInName(it.name) == season }.take(8)
                for (item in ordered) {
                    val series = try { container.xtream.series(item.id, account) }
                        catch (c: kotlinx.coroutines.CancellationException) { throw c } catch (_: Exception) { continue }
                    val named = seasonInName(item.name)
                    val seasons = series.episodes.map { it.season }.toSet()
                    val xe = series.episodes.firstOrNull { it.season == season && it.number == ep.episodeNumber && (named == null || named == season || seasons.size > 1) }
                        ?: (if (runIndex >= 0 && inRun != null) series.episodes.firstOrNull { it.season == runIndex + 1 && it.number == inRun } else null)
                        // The season's own entry: its episodes are numbered as season 1.
                        ?: (if (named == season && seasons.size == 1) series.episodes.firstOrNull { it.number == ep.episodeNumber } else null)
                        ?: continue
                    return WatchEntry.episode(account, item.id, series.name, series.cover, xe).copy(tmdbId = tmdb) to container.xtream.playUrls(xe, account)
                }
                return null
            }
            src == "anime:animeify" -> {
                // Every name the show goes by: the English one first (Animeify knows it), then the original, the Arabic one, the romaji.
                val names = listOfNotNull(w.englishName, w.originalName, w.name, w.title).filter { it.isNotBlank() }.distinct()
                fun norm(x: String) = x.lowercase().filter { it.isLetterOrDigit() }
                val wanted = names.map(::norm).toSet()
                // The same title the page found (English, romaji, the MAL id); else the search's hit whose name is the same.
                val base = runCatching { findAnimeify(container, names, false) }.getOrNull() ?: names.firstNotNullOfOrNull { n ->
                    runCatching { container.animeify.search(n, false) }.getOrNull()?.let { hits ->
                        hits.firstOrNull { h -> (listOf(h.title) + h.alternativeTitles).any { norm(it) in wanted } } ?: hits.firstOrNull()
                    }
                } ?: return null
                // Its other seasons: the linked ones, and those Animeify keeps unlinked («… 2nd Season», «… Season 3»).
                val root = norm(base.title)
                val family = if (root.length < 4) emptyList() else runCatching { container.animeify.search(base.title, false) }.getOrDefault(emptyList())
                    .filter { h -> norm(h.title).startsWith(root) || h.alternativeTitles.any { t -> base.alternativeTitles.any { b -> norm(b).length >= 6 && norm(t).startsWith(norm(b)) } } }
                val seasons = (runCatching { container.animeify.related(base) }.getOrDefault(listOf(base)) + family)
                    .distinctBy { it.id }.filter { it.type == "SERIES" }
                val (aSeason, aEp) = if (runIndex >= 0 && inRun != null) (runIndex + 1) to inRun else season to ep.episodeNumber
                // Episode number as counted from the show's first episode (some catalogues number every season on).
                val absolute = if (runIndex >= 0 && inRun != null) runs.take(runIndex).sumOf { it.second.size } + inRun
                    else ep.episodeNumber
                fun num(e: com.alyoushw.watchhub.data.AnimeifyEpisode) = e.number.toDoubleOrNull()?.takeIf { it == kotlin.math.floor(it) }?.toInt()
                // Several entries can carry the same season number (parts): the one that has this episode, never a guess from another season.
                var pick: Pair<com.alyoushw.watchhub.data.AnimeifyTitle, com.alyoushw.watchhub.data.AnimeifyEpisode>? = null
                for (t in seasons.filter { it.season == aSeason }.ifEmpty { listOfNotNull(base.takeIf { aSeason <= 1 }) }) {
                    val epsA = runCatching { container.animeify.episodes(t.id) }.getOrNull().orEmpty()
                    val first = epsA.firstNotNullOfOrNull(::num) ?: continue
                    val ae = epsA.firstOrNull { num(it) == aEp }
                        ?: epsA.firstOrNull { num(it) == absolute }
                        ?: epsA.firstOrNull { num(it) == first + aEp - 1 }.takeIf { first > 1 }
                    if (ae != null) { pick = t to ae; break }
                }
                if (pick == null) for (t in seasons) {
                    // No entry for that season: a show whose seasons continue the numbering in one entry.
                    val ae = runCatching { container.animeify.episodes(t.id) }.getOrNull().orEmpty().firstOrNull { num(it) == absolute && absolute > aEp }
                    if (ae != null) { pick = t to ae; break }
                }
                val (t, ae) = pick ?: return null
                val ref = com.alyoushw.watchhub.data.AnimeEpisodeRef(t.id, t.malId ?: 0, t.type, t.season, ae.number, "auto",
                    detailType = MediaType.TV.path, detailId = tmdb)
                WatchEntry(key = "animeify:${t.id}:${ae.number}", kind = WatchEntry.ANIME, itemId = ae.number, title = t.title,
                    subtitle = "الموسم ${t.season} · الحلقة ${ae.number}", image = TmdbApi.image(ep.stillPath, "w500") ?: w.image,
                    seriesId = t.id, accountId = "animeify", tmdbId = tmdb, animeRef = ref) to null
            }
            else -> {
                val repo = when (src.removePrefix("prov:")) {
                    "egybest" -> container.egyBestSources; "topcinema" -> container.topCinemaSources
                    "moviz-time" -> container.movizTimeSources; "lodynet" -> container.lodyNetSources; else -> null
                } ?: return null
                val query = com.alyoushw.watchhub.data.SourceQuery(MediaType.TV, tmdb, w.originalName ?: w.title, w.year?.toIntOrNull() ?: 0,
                    season, ep.episodeNumber, w.imdbId, w.englishName ?: w.name, country = w.country, language = w.language,
                    arabicTitle = listOfNotNull(w.title, w.name).firstOrNull { t -> t.any { it in '\u0600'..'\u06FF' } })
                val result = repo.search(query)
                val found = result.sources.firstOrNull { it.variants.isNotEmpty() }
                    ?: result.errors.firstOrNull()?.let { throw com.alyoushw.watchhub.data.SourceException(it) } ?: return null
                val variant = found.variants.first()
                val ref = com.alyoushw.watchhub.data.WatchSourceRef(found.providerId, found.id, query, variant.id, found.providerName)
                sourceEntry(SourceLookup(query, w.title, poster = TmdbApi.image(ep.stillPath, "w500")), ref) to null
            }
        }
    }
