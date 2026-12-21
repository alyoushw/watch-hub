package com.alyoushw.watchhub.ui

import com.alyoushw.watchhub.data.ageOrFamily
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AssistChip
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.alyoushw.watchhub.AppContainer
import com.alyoushw.watchhub.data.WatchEntry
import com.alyoushw.watchhub.data.Details
import com.alyoushw.watchhub.data.EpisodeMark
import com.alyoushw.watchhub.data.MediaType
import com.alyoushw.watchhub.data.ProviderDto
import com.alyoushw.watchhub.data.RegionProviders
import com.alyoushw.watchhub.data.SearchResult
import com.alyoushw.watchhub.data.SeasonInfo
import com.alyoushw.watchhub.data.StreamingService
import com.alyoushw.watchhub.data.TmdbApi
import com.alyoushw.watchhub.data.ApiException
import com.alyoushw.watchhub.data.ArabicTranslator
import com.alyoushw.watchhub.data.countryFlag
import com.alyoushw.watchhub.data.countryLabel
import com.alyoushw.watchhub.data.WatchItem
import com.alyoushw.watchhub.data.WatchStatus
import com.alyoushw.watchhub.data.appLabel
import com.alyoushw.watchhub.data.openCustomApp
import com.alyoushw.watchhub.data.openProviderApp
import com.alyoushw.watchhub.data.openUrl
import com.alyoushw.watchhub.data.watchOn
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import java.util.Locale

data class Trailer(val key: String, val name: String) {
    val url: String get() = "https://www.youtube.com/watch?v=$key"
    val thumbnail: String get() = "https://img.youtube.com/vi/$key/hqdefault.jpg"
}

data class SeasonDetail(
    val number: Int,
    val name: String,
    val episodes: Int,
    val year: String?,
    val overview: String,
    val posterPath: String?,
)

data class CastMember(val id: Int, val name: String, val character: String?, val profilePath: String?)

data class ReviewInfo(val author: String, val rating: Double?, val content: String, val date: String?)

data class DetailInfo(
    val type: MediaType,
    val id: Int,
    val title: String,
    val searchTitle: String,
    val year: String?,
    val tagline: String?,
    val overview: String,
    /** English story when it adds something the Arabic one does not have. */
    val englishOverview: String?,
    val posterPath: String?,
    val backdropPath: String?,
    val rating: Double?,
    val voteCount: Int?,
    val genres: List<String>,
    val facts: List<Pair<String, String>>,
    val region: String,
    val providers: RegionProviders?,
    val seasons: List<SeasonInfo>,
    val seasonDetails: List<SeasonDetail>,
    val latestAired: EpisodeMark?,
    val cast: List<CastMember>,
    val trailers: List<Trailer>,
    val reviews: List<ReviewInfo>,
    val recommendations: List<SearchResult>,
    val imdbId: String?,
    /** True when TMDB has no Arabic story, so [overview] is English and gets translated. */
    val overviewIsEnglish: Boolean = false,
    val originalLanguage: String? = null,
    val genreIds: List<Int> = emptyList(),
    /** Production countries as ISO codes, e.g. ["SA"]. */
    val countries: List<String> = emptyList(),
    val originalTitle: String = "",
    /** Genres with their TMDB ids, so each opens its own page. */
    val genrePairs: List<com.alyoushw.watchhub.data.TmdbGenre> = emptyList(),
    /** «Everything related» links: network, studio, country, year, film series. */
    val related: List<Pair<String, ContentLink>> = emptyList(),
    /** Every other name TMDB knows (Arabic forms first): shown under the title and used to find it in the accounts. */
    val altTitles: List<String> = emptyList(),
) {
    /** The name in the other script under the main one: English under Arabic, Arabic under English. */
    val subtitle: String?
        get() = secondName(title, searchTitle, originalTitle, *altTitles.toTypedArray())

    /** All names to look for in the IPTV accounts. */
    val matchTitles: List<String>
        get() = (listOf(title, searchTitle, originalTitle) + altTitles).filter { it.isNotBlank() }.distinct().take(20)

    /** "🇸🇦 سعودي" style label(s) for the header. */
    val countryText: String?
        get() = countries.mapNotNull { c -> countryLabel(c)?.let { "${countryFlag(c).orEmpty()} $it".trim() } }
            .take(2).joinToString("، ").ifBlank { null }

    /** Services from our three that TMDB says carry this title in the region. */
    val availableServices: List<StreamingService>
        get() = providers?.streaming.orEmpty().mapNotNull { StreamingService.forProvider(it) }.distinct()

    fun toWatchItem(existing: WatchItem?, links: Map<StreamingService, String>?): WatchItem {
        val base = existing ?: WatchItem(id = id, type = type, title = title)
        return base.copy(
            title = title,
            searchTitle = searchTitle,
            posterPath = posterPath,
            providerIds = providers?.streaming?.map { it.id } ?: base.providerIds,
            seasons = seasons.ifEmpty { base.seasons },
            latestAired = latestAired ?: base.latestAired,
            directLinks = links?.mapKeys { it.key.key } ?: base.directLinks,
            anime = base.anime || com.alyoushw.watchhub.data.isAnimeTitle(genreIds, originalLanguage, countries),
        )
    }

    companion object {
        fun from(type: MediaType, ar: Details, en: Details?, region: String): DetailInfo {
            val arOverview = ar.overview?.trim().orEmpty()
            val enOverview = en?.overview?.trim().orEmpty()
            val overview = arOverview.ifBlank { enOverview }
            val englishOverview = enOverview.takeIf { it.isNotBlank() && arOverview.isNotBlank() && it != arOverview }

            val trailers = (ar.videos?.results.orEmpty() + en?.videos?.results.orEmpty())
                .filter { it.site == "YouTube" && it.key.isNotBlank() && it.type in setOf("Trailer", "Teaser") }
                .distinctBy { it.key }
                .sortedWith(compareByDescending<com.alyoushw.watchhub.data.Video> { it.type == "Trailer" }.thenByDescending { it.official })
                .take(6)
                .map { Trailer(it.key, it.name) }

            val reviews = en?.reviews?.results.orEmpty()
                .filter { it.content.isNotBlank() }
                .take(5)
                .map { ReviewInfo(it.author, it.authorDetails?.rating, it.content.trim(), it.createdAt?.take(10)) }

            return DetailInfo(
                type = type,
                id = ar.id,
                title = ar.displayTitle.ifBlank { en?.displayTitle.orEmpty() },
                searchTitle = en?.displayTitle?.ifBlank { null } ?: ar.displayTitle,
                originalTitle = ar.originalTitle ?: ar.originalName ?: en?.originalTitle ?: en?.originalName ?: en?.displayTitle.orEmpty(),
                year = ar.year,
                tagline = (ar.tagline?.ifBlank { null } ?: en?.tagline?.ifBlank { null }),
                overview = overview,
                englishOverview = englishOverview,
                posterPath = ar.posterPath ?: en?.posterPath,
                backdropPath = ar.backdropPath ?: en?.backdropPath,
                rating = ar.voteAverage?.takeIf { it > 0 },
                voteCount = ar.voteCount,
                genres = ar.genres.map { it.name }.filter { it.isNotBlank() },
                facts = facts(type, ar),
                region = region,
                providers = ar.providersFor(region),
                seasons = ar.seasonInfo(),
                seasonDetails = ar.seasons
                    .filter { it.seasonNumber > 0 }
                    .map {
                        SeasonDetail(
                            number = it.seasonNumber,
                            name = it.name?.ifBlank { null } ?: "الموسم ${it.seasonNumber}",
                            episodes = it.episodeCount,
                            year = it.airDate?.take(4),
                            overview = it.overview.orEmpty(),
                            posterPath = it.posterPath,
                        )
                    },
                latestAired = ar.latestAired(),
                imdbId = (ar.imdbId ?: ar.externalIds?.imdbId)?.takeIf { it.startsWith("tt") },
                overviewIsEnglish = arOverview.isBlank() && enOverview.isNotBlank(),
                originalLanguage = ar.originalLanguage,
                genreIds = ar.genres.map { it.id }.filter { it > 0 },
                genrePairs = ar.genres.filter { it.id > 0 && it.name.isNotBlank() },
                related = buildList {
                    ar.collection?.takeIf { it.id > 0 }?.let { add("سلسلة: ${it.name}" to ContentLink(ContentLink.COLLECTION, "${it.id}", it.name)) }
                    ar.networks.filter { it.id > 0 && it.name.isNotBlank() }.take(2).forEach { add("شبكة: ${it.name}" to ContentLink(ContentLink.NETWORK, "${it.id}", it.name)) }
                    ar.productionCompanies.filter { it.id > 0 && it.name.isNotBlank() }.take(3).forEach { add("إنتاج: ${it.name}" to ContentLink(ContentLink.COMPANY, "${it.id}", it.name)) }
                    ar.originCountry.ifEmpty { ar.productionCountries.map { it.code } }.filter { it.isNotBlank() }.distinct().take(2).forEach { c ->
                        val label = countryLabel(c) ?: c
                        add("بلد: $label" to ContentLink(ContentLink.COUNTRY, c, label))
                    }
                    ar.year?.let { add("سنة $it" to ContentLink(ContentLink.YEAR, it, "إنتاج $it")) }
                },
                cast = ar.aggregateCredits?.cast.orEmpty().sortedBy { it.order }.take(25)
                    .map { CastMember(it.id, it.name, it.roles.firstOrNull { r -> !r.character.isNullOrBlank() }?.character, it.profilePath) }
                    .ifEmpty { ar.credits?.cast.orEmpty().take(25).map { CastMember(it.id, it.name, it.character, it.profilePath) } },
                countries = ar.originCountry.ifEmpty { ar.productionCountries.map { it.code } }.filter { it.isNotBlank() }.distinct(),
                trailers = trailers,
                reviews = reviews,
                recommendations = ar.recommendations?.results.orEmpty()
                    .map { if (it.mediaType == null) it.copy(mediaType = type.path) else it }
                    .filter { it.posterPath != null && it.type != null }
                    .distinctBy { "${it.mediaType}:${it.id}" }
                    .take(15),
            )
        }

        private fun facts(type: MediaType, d: Details): List<Pair<String, String>> = buildList {
            statusLabel(d.status)?.let { add("الحالة" to it) }
            ageOrFamily(d.ageText, d.genres.map { it.id })?.let { add("العمر" to it) }
            (d.releaseDate ?: d.firstAirDate)?.takeIf { it.isNotBlank() }?.let {
                add((if (type == MediaType.TV) "أول عرض" else "تاريخ الصدور") to it)
            }
            if (type == MediaType.MOVIE) {
                d.runtime?.takeIf { it > 0 }?.let { add("المدة" to durationLabel(it)) }
                d.credits?.crew.orEmpty().filter { it.job == "Director" }.map { it.name }
                    .takeIf { it.isNotEmpty() }?.let { add("الإخراج" to it.joinToString("، ")) }
            } else {
                val seasons = d.numberOfSeasons
                val episodes = d.numberOfEpisodes
                if (seasons != null && episodes != null) add("المواسم" to "$seasons مواسم · $episodes حلقة")
                d.episodeRunTime.firstOrNull()?.takeIf { it > 0 }?.let { add("مدة الحلقة" to "~${durationLabel(it)}") }
                d.createdBy.map { it.name }.takeIf { it.isNotEmpty() }?.let { add("من تأليف" to it.joinToString("، ")) }
                d.networks.map { it.name }.takeIf { it.isNotEmpty() }?.let { add("القناة" to it.joinToString("، ")) }
                nextEpisodeLabel(d.nextEpisodeToAir, java.time.LocalDate.now())?.let { add("الحلقة الجاية" to it) }
            }
            d.originalLanguage?.let { add("اللغة الأصلية" to languageLabel(it)) }
            d.productionCountries.map { c -> countryLabel(c.code) ?: c.name }.distinct().takeIf { it.isNotEmpty() }
                ?.let { add("البلد" to it.joinToString("، ")) }
        }

        private fun statusLabel(status: String?): String? = when (status) {
            null, "" -> null
            "Returning Series" -> "مستمر، فيه مواسم جاية"
            "Ended" -> "انتهى"
            "Canceled" -> "انلغى"
            "In Production" -> "قيد الإنتاج"
            "Released" -> "صدر"
            "Planned", "Post Production", "Rumored" -> "قريباً"
            else -> status
        }

        private fun durationLabel(minutes: Int): String {
            val h = minutes / 60
            val m = minutes % 60
            return when {
                h == 0 -> "$m دقيقة"
                m == 0 -> "$h ساعة"
                else -> "$h س $m د"
            }
        }

        fun languageLabel(code: String): String = when (code) {
            "en" -> "الإنجليزية"
            "ar" -> "العربية"
            "ja" -> "اليابانية"
            "ko" -> "الكورية"
            "es" -> "الإسبانية"
            "fr" -> "الفرنسية"
            "hi" -> "الهندية"
            "tr" -> "التركية"
            "de" -> "الألمانية"
            "it" -> "الإيطالية"
            "zh", "cn" -> "الصينية"
            "id" -> "الإندونيسية"
            "th" -> "التايلندية"
            "tl" -> "الفلبينية"
            else -> code.uppercase(Locale.US)
        }
    }
}

sealed interface DetailState {
    data object Loading : DetailState
    data class Loaded(val info: DetailInfo) : DetailState
    data class Failed(val message: String) : DetailState
}

class DetailViewModel(
    private val container: AppContainer,
    private val type: MediaType,
    private val id: Int,
) : ViewModel() {
    var state by mutableStateOf<DetailState>(DetailState.Loading)
        private set

    /** Direct pages on each service; null while still looking them up. */
    var links by mutableStateOf<Map<StreamingService, String>?>(null)
        private set

    private val key = WatchItem.keyOf(type, id)

    /** "If you liked this": same language and genres first; null until computed. */
    var similar by mutableStateOf<List<SearchResult>?>(null)
        private set

    init {
        load()
        viewModelScope.launch {
            val found = container.links.resolve(type, id)
            links = found
            if (found.isNotEmpty()) container.store.updateWatch(key) { it.copy(directLinks = found.mapKeys { e -> e.key.key }) }
        }
    }

    fun load() {
        viewModelScope.launch {
            state = DetailState.Loading
            state = try {
                coroutineScope {
                    val ar = async { container.api.details(type, id) }
                    val en = async { runCatching { container.api.englishDetails(type, id) }.getOrNull() }
                    val alt = async { try { container.api.alternativeTitles(type, id) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { emptyList() } }
                    // The English details only fill in gaps: a slow answer no longer holds the page.
                    var info = DetailInfo.from(type, ar.await(), kotlinx.coroutines.withTimeoutOrNull(3000) { en.await() }, container.settings.region.value)
                    info = info.copy(altTitles = kotlinx.coroutines.withTimeoutOrNull(4000) { alt.await() }.orEmpty())
                    // A title only in Korean / Japanese / Chinese: show its Arabic form first (the original stays under it).
                    if (com.alyoushw.watchhub.data.ArabicTranslator.isForeignScript(info.title) && info.searchTitle.isNotBlank() && info.searchTitle != info.title) {
                        kotlinx.coroutines.withTimeoutOrNull(3000) { com.alyoushw.watchhub.data.ArabicTranslator.translate(info.searchTitle) }
                            ?.takeIf { it.isNotBlank() }?.let { info = info.copy(title = it) }
                    }
                    // Keep the saved copy fresh (new episodes, providers) whenever it is opened.
                    val saved = container.store.data.value.watchlist.firstOrNull { it.key == key }
                    if (saved != null) container.store.upsertWatch(info.toWatchItem(saved, links))
                    viewModelScope.launch { similar = preciseSimilar(info) }
                    DetailState.Loaded(info)
                }
            } catch (e: ApiException) {
                DetailState.Failed(e.message ?: "صار خطأ")
            }
        }
    }

    /**
     * Ranks look-alikes so the closest come first: an Indonesian horror film leads with other
     * Indonesian horror, then the same language in the main genre, then TMDB's broader picks.
     */
    private suspend fun preciseSimilar(info: DetailInfo): List<SearchResult> {
        val lang = info.originalLanguage
        val genres = info.genreIds
        val base = buildMap {
            put("sort_by", "popularity.desc")
            put("vote_count.gte", "5")
            if (lang != null) put("with_original_language", lang)
            // Saudi stays Saudi (not all Arabic), Korean stays Korean, …
            if (info.countries.isNotEmpty()) put("with_origin_country", info.countries.joinToString("|"))
        }
        suspend fun discover(withGenres: String?): List<SearchResult> = try {
            container.api.discover(
                type,
                if (withGenres != null) base + ("with_genres" to withGenres) else base,
                streamableOnly = false,
            )
        } catch (_: ApiException) {
            emptyList()
        }

        val recs = info.recommendations
        val sameLangSameGenre = recs.filter { r -> r.originalLanguage == lang && r.genreIds.any { it in genres } }
        val strict = if (genres.isNotEmpty()) discover(genres.take(2).joinToString(",")) else emptyList()
        val loose = if (strict.size < 12 && genres.isNotEmpty()) discover(genres.first().toString()) else emptyList()
        val sameLang = recs.filter { it.originalLanguage == lang }
        val close = (sameLangSameGenre + strict + loose + sameLang).distinctBy { it.id }
        // Few from the same country: widen to the same language anywhere (Saudi → Gulf/Arabic),
        // never straight to foreign titles.
        val wider = if (close.size < 15 && lang != null) {
            suspend fun langOnly(g: String?) = try {
                container.api.discover(
                    type,
                    buildMap {
                        put("sort_by", "popularity.desc")
                        put("vote_count.gte", "5")
                        put("with_original_language", lang)
                        g?.let { put("with_genres", it) }
                    },
                    streamableOnly = false,
                )
            } catch (_: ApiException) {
                emptyList()
            }
            langOnly(genres.firstOrNull()?.toString()) + (if (genres.isNotEmpty()) langOnly(null) else emptyList())
        } else {
            emptyList()
        }
        val sameKind = close + wider
        // Other languages only when the language itself has almost nothing.
        val foreign = if (sameKind.distinctBy { it.id }.size < 6) recs.filter { r -> r.genreIds.any { it in genres } } + recs else emptyList()

        return (sameKind + foreign)
            .filter { it.id != info.id && it.posterPath != null }
            .map { if (it.mediaType == null) it.copy(mediaType = type.path) else it }
            .distinctBy { it.id }
            .take(30)
    }

    fun addToWatchlist(info: DetailInfo) {
        viewModelScope.launch { container.store.upsertWatch(info.toWatchItem(null, links)) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DetailScreen(
    type: MediaType,
    id: Int,
    onBack: () -> Unit,
    onOpen: (MediaType, Int) -> Unit,
    onOpenPerson: (Int) -> Unit = {},
    onOpenXtreamSeries: (String) -> Unit = {},
    onOpenAnime: (AnimeLookup) -> Unit = {},
    onOpenSources: (SourceLookup) -> Unit = {},
    /** The new interface: genres, studio, network, country and year open their own pages. */
    onOpenLink: ((ContentLink) -> Unit)? = null,
) {
    val container = appContainer()
    val vm: DetailViewModel = viewModel { DetailViewModel(container, type, id) }
    val title = (vm.state as? DetailState.Loaded)?.info?.title.orEmpty()
    val listState = rememberLazyListState()
    val tv = isTv()
    var backFocused by remember { mutableStateOf(false) }
    var reporting by remember { mutableStateOf(false) }
    if (reporting) ReportDialog(ReportContext("صفحة ${type.label}: «$title»", type.path, id)) { reporting = false }
    LaunchedEffect(backFocused, tv) {
        // The fixed back button sits outside the list; TV focus alone cannot reveal its header.
        if (tv && backFocused) listState.scrollToItem(0)
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0),
        topBar = {
            TopAppBar(
                title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                actions = {
                    TextButton(modifier = Modifier.focusFrame(), onClick = { reporting = true }) { Text("📨 مشكلة") }
                },
                navigationIcon = {
                    IconButton(modifier = Modifier.onFocusChanged { backFocused = it.hasFocus }.focusFrame(), onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع")
                    }
                },
            )
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when (val s = vm.state) {
                DetailState.Loading -> CenteredLoading()
                is DetailState.Failed -> MessageBox(s.message, actionLabel = "حاول مرة ثانية", onAction = vm::load)
                is DetailState.Loaded -> DetailContent(s.info, vm.links, vm.similar, onAdd = { vm.addToWatchlist(s.info) }, onOpen = onOpen, onOpenPerson = onOpenPerson, onOpenXtreamSeries = onOpenXtreamSeries, onOpenAnime = onOpenAnime, onOpenSources = onOpenSources, listState = listState, onOpenLink = onOpenLink)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DetailContent(
    info: DetailInfo,
    links: Map<StreamingService, String>?,
    similar: List<SearchResult>?,
    onAdd: () -> Unit,
    onOpen: (MediaType, Int) -> Unit,
    onOpenPerson: (Int) -> Unit,
    onOpenXtreamSeries: (String) -> Unit,
    onOpenAnime: (AnimeLookup) -> Unit,
    onOpenSources: (SourceLookup) -> Unit,
    listState: LazyListState,
    onOpenLink: ((ContentLink) -> Unit)? = null,
) {
    val container = appContainer()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val data by container.store.data.collectAsStateWithLifecycle()
    val saved = data.watchlist.firstOrNull { it.key == WatchItem.keyOf(info.type, info.id) }
    val subscribedKeys = data.subscriptions.mapNotNull { it.serviceKey }.toSet()
    val onWatch: (StreamingService) -> Unit = { service -> context.watchOn(service, links?.get(service), info.searchTitle) }
    val isAnime = 16 in info.genreIds && (info.originalLanguage == "ja" || "JP" in info.countries)
    // Every title gets the new page (big picture, «وين تشاهده», sources); a series adds its episodes and their sheet.
    val series = info.type == MediaType.TV
    val newPage = true
    val dims = rememberSeriesDims()
    val entries by container.history.entries.collectAsStateWithLifecycle()
    val filmResume = remember(entries, info.id) {
        if (series) null else entries.filter { it.kind == WatchEntry.MOVIE && it.tmdbId == info.id && !it.finished && it.positionMs > 60_000 }
            .maxByOrNull { it.updatedAt }
    }
    var tukFor by remember(info.id) { mutableStateOf<com.alyoushw.watchhub.data.SourceQuery?>(null) }
    val showNames = rememberShowNames(info, isAnime)
    val lastEp = remember(entries, showNames) { if (series) lastOf(entries, info, showNames) else null }
    var sheetFor by remember(info.id) { mutableStateOf<EpisodeReq?>(null) }
    val seasonMap = rememberSeasonMap(info)
    // Every episode of this show from any source joins one Continue Watching card.
    LaunchedEffect(entries, showNames) {
        if (!series) return@LaunchedEffect
        val keys = entries.filter { it.tmdbId == null && belongsTo(it, info, showNames) }.map { it.key }.toSet()
        if (keys.isNotEmpty()) container.history.link(keys, info.id)
    }
    // Opened from a Continue Watching card: that episode's sheet at once (once the seasons are counted).
    val pending by container.pendingSheet.collectAsStateWithLifecycle()
    LaunchedEffect(pending, seasonMap.ready, entries.isNotEmpty()) {
        val k = pending ?: return@LaunchedEffect
        if (!series || !seasonMap.ready) return@LaunchedEffect
        container.pendingSheet.value = null
        entries.firstOrNull { it.key == k }?.let { e -> nextReq(e, seasonMap)?.let { sheetFor = it } }
    }
    tukFor?.let { q ->
        androidx.activity.compose.BackHandler { tukFor = null }
        // A small card over the page: the episode plays as soon as a server works (like EgyBest).
        TukTukFinderScreen(SourceLookup(q, info.title, poster = TmdbApi.image(info.backdropPath, "w500"), providerId = "tuktuk"), TUKTUK_HOME,
            autoPlay = true, compact = true) { tukFor = null }
    }

    val extraSources by container.settings.extraSources.collectAsStateWithLifecycle()
    // «مشاهدة» at the top: asks the accounts' button below to play (one copy) or to offer the copies (several).
    var watchNow by remember(info.id) { mutableIntStateOf(0) }
    // What the top button asked for: 0 «مشاهدة», 1 «كمّل», 2 «من البداية».
    var filmMode by remember(info.id) { mutableIntStateOf(0) }
    // «من البداية» of a film not in my accounts (another source): that source again, from 0.
    var restartFrom by remember(info.id) { mutableStateOf<WatchEntry?>(null) }
    sheetFor?.let { r -> SeriesEpisodeSheet(info, isAnime, showNames, lastEp, seasonMap, r, { q -> tukFor = q }) { sheetFor = null } }
    LazyColumn(
        modifier = Modifier.tvScrollAssist(listState),
        state = listState,
        contentPadding = PaddingValues(bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        if (newPage) {
            item(key = "hero") {
                SeriesHero(info, saved != null, lastEp, seasonMap,
                    onToggleSaved = { if (saved == null) onAdd() else scope.launch { container.store.removeWatch(saved.key) } },
                    onResume = { sheetFor = it },
                    // No place to resume: the main button plays from my accounts at once (or offers the copies).
                    onEpisodes = { filmMode = 0; watchNow++ },
                    // «كمّل»: in several accounts it asks where (the player picks up the same minute); else as before.
                    filmResume = filmResume, onPlayFilm = { filmMode = 1; watchNow++ },
                    // «من البداية»: the saved place is forgotten everywhere, then the accounts are offered like «مشاهدة».
                    onRestartFilm = { filmResume?.let { restartFrom = it.copy(positionMs = 0); container.history.forgetContent(it) }; filmMode = 2; watchNow++ })
                // The accounts' search behind the top «مشاهدة» (no button of its own): one copy plays, several are offered.
                XtreamWatchButton(
                    isSeries = series, tmdbId = info.id,
                    titles = info.matchTitles,
                    year = info.year, onOpenSeries = onOpenXtreamSeries,
                    watchNow = watchNow, onWatchDone = { watchNow = 0 },
                    showButton = false,
                    chooseTitle = when (filmMode) { 1 -> "وين تكمّل؟"; 2 -> "من البداية"; else -> "اختر المصدر" },
                    playText = when (filmMode) { 1 -> "كمّل من"; 2 -> "من البداية من"; else -> "تشغيل من" },
                    preferAccount = if (filmMode == 1) filmResume?.accountId else null,
                    // «كمّل» with a single copy (or one from another source): played exactly as before.
                    resumeOne = if (filmMode == 1) resumeOne@{ one ->
                        val r = filmResume ?: return@resumeOne false
                        if (one == null || one == r.accountId) { playEntry(context, container, r); true } else false
                    } else null,
                    // Not in my accounts: a series goes to its episodes; a film says so.
                    onNotFound = {
                        if (series) {
                            val episodesAt = 2 + (if (!isAnime && extraSources) 1 else 0) + (if (isAnime || extraSources) 1 else 0)
                            scope.launch { listState.animateScrollToItem(episodesAt) }
                        } else if (filmMode == 2 && restartFrom != null) restartFrom?.let { playEntry(context, container, it) }
                        else android.widget.Toast.makeText(context, "مو موجود في حساباتك", android.widget.Toast.LENGTH_SHORT).show()
                    },
                )
            }
            item(key = "story") { SeriesColumn(dims) { Story(info, pad = 0.dp) } }
            if (!isAnime && extraSources) item(key = "services") { WatchButtons(info, links, subscribedKeys, onWatch) }
            if (isAnime || extraSources) item(key = "extras") {
                SeriesColumn(dims) {
                    Text("مصادر إضافية", fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 8.dp))
                    if (isAnime) {
                        AnimeifyWatchButton(AnimeLookup(info.title, info.searchTitle, !series,
                            info.posterPath?.let { "https://image.tmdb.org/t/p/w500$it" }, info.type, info.id,
                            overview = info.overview, overviewIsEnglish = info.overviewIsEnglish,
                            backdrop = info.backdropPath?.let { "https://image.tmdb.org/t/p/w1280$it" }, altNames = info.matchTitles), onOpenAnime, Modifier.fillMaxWidth())
                        Spacer(Modifier.height(8.dp))
                    }
                    if (extraSources) ExtraSourcesButton(info, isAnime, onOpenSources, filled = false)
                }
            }
            if (series) item(key = "episodes") { SeriesEpisodes(info, isAnime, showNames, lastEp, seasonMap) { sheetFor = it } }
        }
        if (!newPage) item {
            Header(info) {
                // Same «watch in my accounts» check for every title, anime included.
                XtreamWatchButton(
                    isSeries = info.type == MediaType.TV,
                    tmdbId = info.id,
                    titles = info.matchTitles,
                    year = info.year,
                    onOpenSeries = onOpenXtreamSeries,
                )
            }
        }

        // One clean «مشاهدة» button: the sources (4U, TukTuk, Moviz, TopCinema, EgyBest, LodyNet) live in its picker, not on the page.
        if (!isAnime && !newPage) {
            item { WatchButtons(info, links, subscribedKeys, onWatch) }
        }
        if (!newPage) item { Column(Modifier.padding(horizontal = 16.dp)) { ExtraSourcesButton(info, isAnime, onOpenSources) } }

        if (isAnime && !newPage) {
            item {
                Column(Modifier.padding(horizontal = 16.dp)) {
                    AnimeifyWatchButton(AnimeLookup(info.title, info.searchTitle, info.type == MediaType.MOVIE,
                        info.posterPath?.let { "https://image.tmdb.org/t/p/w500$it" }, info.type, info.id,
                        overview = info.overview, overviewIsEnglish = info.overviewIsEnglish,
                        backdrop = info.backdropPath?.let { "https://image.tmdb.org/t/p/w1280$it" }, altNames = info.matchTitles), onOpenAnime, Modifier.fillMaxWidth())
                }
            }
        }

        item {
            Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (saved == null && newPage) Unit
                else if (saved == null) {
                    OutlinedButton(onClick = onAdd, modifier = Modifier.fillMaxWidth().focusFrame()) {
                        Icon(Icons.Filled.FavoriteBorder, contentDescription = null)
                        Text("  أضفه للمفضلة")
                    }
                } else {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        WatchStatus.entries.forEach { status ->
                            FilterChip(
                    modifier = Modifier.focusFrame(),
                                selected = saved.status == status,
                                onClick = { scope.launch { container.store.updateWatch(saved.key) { it.copy(status = status) } } },
                                label = { Text(status.label) },
                                leadingIcon = if (saved.status == status) {
                                    { Icon(Icons.Filled.Check, contentDescription = null, Modifier.size(16.dp)) }
                                } else null,
                            )
                        }
                    }
                    if (info.type == MediaType.TV) EpisodeTracker(saved)
                    TextButton(modifier = Modifier.focusFrame(), onClick = { scope.launch { container.store.removeWatch(saved.key) } }) {
                        Text("شيله من المفضلة", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }

        if (info.trailers.isNotEmpty()) {
            item { Trailers(info.trailers) { com.alyoushw.watchhub.player.YouTubeTvActivity.open(context, it.url) } }
        }
        run {
            // Always: TMDB's trailer can be removed from YouTube, so a search for it is offered too.
            item {
                OutlinedButton(
                    modifier = Modifier.padding(horizontal = 16.dp).focusFrame(),
                    onClick = {
                        // Arabic shows are found on YouTube by their Arabic name ("اعلان"/promo), others in English.
                        val text = if (info.originalLanguage == "ar") {
                            "${info.title} ${info.year.orEmpty()} اعلان"
                        } else {
                            "${info.searchTitle} ${info.year.orEmpty()} trailer"
                        }
                        val q = java.net.URLEncoder.encode(text.replace("  ", " ").trim(), "UTF-8").replace("+", "%20")
                        com.alyoushw.watchhub.player.YouTubeTvActivity.openHere(context, "https://www.youtube.com/results?search_query=$q")
                    },
                ) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = null, tint = Color(0xFFFF0000))
                    Text("  ابحث عن الإعلان في يوتيوب")
                }
            }
        }

        if (!newPage) item { Story(info) }

        if (info.facts.isNotEmpty() || info.genres.isNotEmpty()) {
            item { Facts(info, onOpenLink) }
        }

        if (!series && info.type == MediaType.TV && info.seasonDetails.isNotEmpty()) {
            item { SectionTitle("المواسم", Modifier.padding(horizontal = 16.dp)) }
            item(key = "seasons") { SeasonsList(info.id, info.seasonDetails) }
        }

        if (info.cast.isNotEmpty()) {
            item { CastRow(info.cast, onOpenPerson) }
        }

        item { RatingAndReviews(info) }
        if (isAnime) item { AnimeifyComments(listOf(info.searchTitle, info.title, info.originalTitle), info.type == MediaType.MOVIE) }

        item { OtherProviders(info) }

        val lookAlikes = similar ?: info.recommendations
        if (lookAlikes.isNotEmpty()) {
            item {
                val closest = listOfNotNull(
                    info.genres.firstOrNull(),
                    info.originalLanguage?.let { DetailInfo.languageLabel(it) },
                ).joinToString(" · ")
                TitleRow(
                    title = "إذا عجبك، بيعجبك",
                    subtitle = if (similar != null && closest.isNotBlank()) "الأقرب أول: $closest" else null,
                    items = lookAlikes,
                    onOpen = { r -> r.type?.let { onOpen(it, r.id) } },
                )
            }
        }

        item {
            Text(
                "البيانات من TMDB، وبيانات التوفر من JustWatch، والروابط المباشرة من Wikidata.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
        }
    }
}

@Composable
private fun Header(info: DetailInfo, extra: @Composable () -> Unit = {}) {
    Box(Modifier.fillMaxWidth()) {
        // The wide image stays as a faint background; the poster is the face of the page.
        if (info.backdropPath != null) {
            AsyncImage(
                model = TmdbApi.image(info.backdropPath, "w780"),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                alpha = 0.22f,
                modifier = Modifier.matchParentSize(),
            )
        }
        Column {
            Row(
                Modifier.padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Poster(info.posterPath, width = 140.dp)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(info.title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    info.subtitle?.let {
                        Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    val kind = if (info.type == MediaType.TV) "مسلسل" else "فيلم"
                    Text(
                        listOfNotNull(kind, info.countryText, info.year, info.genres.take(2).joinToString("، ").ifBlank { null })
                            .joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    // Every source side by side: IMDb, TMDB (only when enough people rated: one vote of 10 is not a 10/10 show), Metacritic.
                    var imdb by remember(info.imdbId) { mutableStateOf<com.alyoushw.watchhub.data.ImdbRatings.Rating?>(null) }
                    LaunchedEffect(info.imdbId) { imdb = info.imdbId?.let { com.alyoushw.watchhub.data.ImdbRatings.of(it) } }
                    fun n(x: Int) = if (x >= 1000) String.format(Locale.US, "%.1fK", x / 1000.0).replace(".0K", "K") else x.toString()
                    val parts = listOfNotNull(
                        imdb?.let { "IMDb " + String.format(Locale.US, "%.1f", it.value) + (if (it.votes > 0) " (${n(it.votes)})" else "") },
                        info.rating?.takeIf { (info.voteCount ?: 0) >= MIN_VOTES }?.let { "TMDB " + String.format(Locale.US, "%.1f", it) + " (${n(info.voteCount ?: 0)})" },
                        imdb?.metacritic?.let { "Metacritic $it/100" },
                    )
                    if (parts.isNotEmpty()) Text(
                        "★ " + parts.joinToString("  ·  "),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.secondary,
                        fontWeight = FontWeight.Bold,
                    )
                    if (info.genres.any { "رسوم" in it || "Animation" in it }) AnimeifyRating(listOf(info.searchTitle, info.title, info.originalTitle), info.type == MediaType.MOVIE)
                    if (info.type == MediaType.TV) StatusBadge(info.id)
                    BadgeRow(info.availableServices)
                    extra()
                }
            }
            info.tagline?.let {
                TranslatedText(
                    it,
                    isEnglish = it.none { c -> c in '\u0600'..'\u06FF' },
                    style = MaterialTheme.typography.bodyMedium.copy(fontStyle = FontStyle.Italic),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 8.dp),
                    quote = true,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WatchButtons(
    info: DetailInfo,
    links: Map<StreamingService, String>?,
    subscribedKeys: Set<String>,
    onWatch: (StreamingService) -> Unit,
) {
    // Services TMDB lists for the region, plus any we have a direct page for.
    val services = (info.availableServices + links?.keys.orEmpty()).distinct()

    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        services.forEach { service ->
            val direct = links?.get(service)
            Button(
                onClick = { onWatch(service) },
                colors = ButtonDefaults.buttonColors(containerColor = Color(service.color), contentColor = Color.White),
                modifier = Modifier.fillMaxWidth().height(52.dp).focusFrame(),
            ) {
                when {
                    direct != null -> Icon(Icons.Filled.PlayArrow, contentDescription = null)
                    links == null -> CircularProgressIndicator(Modifier.size(18.dp), color = Color.White, strokeWidth = 2.dp)
                    else -> Icon(Icons.Filled.Search, contentDescription = null)
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    "شاهد على ${service.label}",
                    fontWeight = FontWeight.Bold,
                )
                if (service.key in subscribedKeys) {
                    Text("  ✓ مشترك", style = MaterialTheme.typography.labelSmall)
                }
            }
        }

        CustomAppButtons(info.searchTitle)
    }
}

/** The user's own extra apps, picked once in Settings. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CustomAppButtons(title: String) {
    val container = appContainer()
    val context = LocalContext.current
    val apps by container.settings.customApps.collectAsStateWithLifecycle()
    if (apps.isEmpty()) return
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        apps.forEach { pkg ->
            val label = remember(pkg) { context.appLabel(pkg) }
            if (label != null) {
                OutlinedButton(modifier = Modifier.focusFrame(), onClick = { context.openCustomApp(pkg, title) }) {
                    AppIcon(pkg, size = 20.dp)
                    Spacer(Modifier.width(6.dp))
                    Text(label)
                }
            }
        }
    }
}

@Composable
fun Trailers(trailers: List<Trailer>, onPlay: (Trailer) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionTitle("الإعلانات", Modifier.padding(horizontal = 16.dp))
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(trailers, key = { it.key }) { trailer ->
                Column(Modifier.width(240.dp).clickable { onPlay(trailer) }, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(10.dp))) {
                        AsyncImage(
                            model = trailer.thumbnail,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                        Box(
                            Modifier.align(Alignment.Center).size(44.dp).clip(CircleShape).background(Color(0xFFFF0000)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Filled.PlayArrow, contentDescription = null, tint = Color.White)
                        }
                    }
                    Text(trailer.name, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun Story(info: DetailInfo, pad: androidx.compose.ui.unit.Dp = 16.dp) {
    Column(Modifier.padding(horizontal = pad), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionTitle("القصة")
        if (info.overview.isBlank()) {
            Text("ما فيه وصف لهذا العمل للحين.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            TranslatedText(info.overview, isEnglish = info.overviewIsEnglish, style = MaterialTheme.typography.bodyLarge)
        }
        info.englishOverview?.let { english ->
            var open by remember { mutableStateOf(false) }
            TextButton(modifier = Modifier.focusFrame(), onClick = { open = !open }) {
                Text(if (open) "إخفاء القصة المفصلة" else "القصة بالتفصيل")
            }
            if (open) {
                TranslatedText(
                    english,
                    isEnglish = true,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/**
 * Shows [text] in Arabic: English text is translated on the device automatically, with a
 * button to see the original. Arabic text is shown as is.
 */
@Composable
fun TranslatedText(
    text: String,
    isEnglish: Boolean,
    style: androidx.compose.ui.text.TextStyle,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    maxLines: Int = Int.MAX_VALUE,
    quote: Boolean = false,
) {
    var translated by remember(text) { mutableStateOf(if (isEnglish) ArabicTranslator.cached(text) else null) }
    var failed by remember(text) { mutableStateOf(false) }
    var showOriginal by remember(text) { mutableStateOf(false) }
    if (isEnglish) {
        LaunchedEffect(text) {
            if (translated == null) {
                translated = ArabicTranslator.translate(text)
                failed = translated == null
            }
        }
    }
    val arabic = translated
    val showArabic = isEnglish && arabic != null && !showOriginal
    val shown = when {
        !isEnglish -> text
        showArabic -> arabic.orEmpty()
        else -> text
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            if (quote) "«$shown»" else shown,
            style = if (isEnglish && !showArabic) style.copy(textDirection = TextDirection.Ltr) else style,
            textAlign = if (isEnglish && !showArabic) TextAlign.Left else TextAlign.Start,
            color = color,
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth(),
        )
        if (isEnglish) {
            when {
                arabic != null -> TextButton(
                    modifier = Modifier.focusFrame(),
                    onClick = { showOriginal = !showOriginal },
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                ) {
                    Text(
                        if (showOriginal) "اعرضه بالعربي" else "مترجم آلياً · اعرض الأصل",
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
                failed -> Text(
                    "ما قدرنا نترجمه الحين (الترجمة تحتاج إنترنت أول مرة)",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                else -> Text("جاري الترجمة…", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Facts(info: DetailInfo, onOpenLink: ((ContentLink) -> Unit)? = null) {
    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SectionTitle("معلومات")
        info.facts.forEach { (label, value) ->
            Row {
                Text(
                    label,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.width(110.dp),
                )
                Text(value, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            }
        }
        if (onOpenLink != null && info.genrePairs.isNotEmpty()) {
            // Each genre opens every film, series and anime of that genre.
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                info.genrePairs.forEach { g ->
                    AssistChip(modifier = Modifier.focusFrame(), onClick = { onOpenLink(ContentLink.genre(info.type, g.id, g.name).let { l -> if (16 in info.genreIds && (info.originalLanguage == "ja" || "JP" in info.countries)) l.copy(preferAnime = true) else l }) },
                        label = { Text(g.name, color = Gold) })
                }
            }
        } else if (info.genres.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                info.genres.forEach { AssistChip(modifier = Modifier.focusFrame(), onClick = {}, label = { Text(it) }) }
            }
        }
        if (onOpenLink != null && info.related.isNotEmpty()) {
            SectionTitle("مرتبط به")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                info.related.forEach { (label, link) ->
                    AssistChip(modifier = Modifier.focusFrame(), onClick = { onOpenLink(link) }, label = { Text(label, color = Gold) })
                }
            }
        }
    }
}

/**
 * The seasons, each on its own: a season TMDB keeps as one but that aired as separate runs (a long series' second run listed
 * as episodes 26–37 of «season 1») is shown as its own season, with its own episodes.
 */
@Composable
private fun SeasonsList(seriesId: Int, seasons: List<SeasonDetail>) {
    val api = appContainer().api
    var shown by remember(seriesId) { mutableStateOf(seasons.map { it to (null as List<com.alyoushw.watchhub.data.AiredEpisodeDto>?) }) }
    LaunchedEffect(seriesId) {
        if (seasons.none { it.episodes >= 14 }) return@LaunchedEffect
        val parts = seasons.flatMap { s ->
            if (s.episodes < 14) listOf(s to null)
            else {
                val eps = api.seasonEpisodes(seriesId, s.number)
                val runs = api.splitRuns(eps)
                if (runs.size <= 1) listOf(s to eps.takeIf { it.isNotEmpty() })
                else runs.map { run -> s.copy(episodes = run.size, year = run.firstOrNull()?.airDate?.take(4) ?: s.year) to run }
            }
        }
        // Numbered one after another, as people count them.
        shown = parts.mapIndexed { i, (s, eps) -> s.copy(name = if (parts.size != seasons.size) "الموسم ${i + 1}" else s.name) to eps }
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        shown.forEach { (s, eps) -> SeasonCard(seriesId, s, eps) }
    }
}

@Composable
private fun SeasonCard(seriesId: Int, season: SeasonDetail, preloaded: List<com.alyoushw.watchhub.data.AiredEpisodeDto>? = null) {
    val api = appContainer().api
    var open by remember { mutableStateOf(false) }
    // Episodes with their air dates, loaded the first time the season is opened.
    var episodes by remember(seriesId, season.number, season.name, preloaded) { mutableStateOf(preloaded) }
    var loadingEpisodes by remember(seriesId, season.number) { mutableStateOf(false) }
    LaunchedEffect(open) {
        if (open && episodes == null && !loadingEpisodes) {
            loadingEpisodes = true
            episodes = api.seasonEpisodes(seriesId, season.number)
            loadingEpisodes = false
        }
    }
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .focusFrame(RoundedCornerShape(12.dp))
            .clickable { open = !open }
            .animateContentSize(),
    ) {
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Poster(season.posterPath, width = 50.dp)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(season.name, fontWeight = FontWeight.Bold)
                    Text(
                        listOfNotNull("${season.episodes} حلقة", season.year).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (season.overview.isNotBlank()) {
                        Text(
                            season.overview,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = if (open) Int.MAX_VALUE else 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Text(if (open) "▾" else "‹", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (open) {
                when {
                    loadingEpisodes && episodes == null ->
                        Text("جارٍ تحميل مواعيد الحلقات…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    episodes.isNullOrEmpty() ->
                        Text("لا تتوفر مواعيد الحلقات لهذا الموسم.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    else -> Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        episodes!!.forEach { ep -> EpisodeAirRow(ep) }
                    }
                }
            }
        }
    }
}

/** One episode line: its number, name, and when it airs (upcoming dates stand out). */
@Composable
private fun EpisodeAirRow(ep: com.alyoushw.watchhub.data.AiredEpisodeDto) {
    val date = remember(ep.airDate) { ep.airDate?.takeIf { it.isNotBlank() }?.let { runCatching { java.time.LocalDate.parse(it) }.getOrNull() } }
    val today = remember { java.time.LocalDate.now() }
    val upcoming = date != null && date.isAfter(today)
    val accent = MaterialTheme.colorScheme.primary
    Row(
        Modifier.fillMaxWidth().padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            Modifier.clip(RoundedCornerShape(6.dp))
                .background((if (upcoming) accent else MaterialTheme.colorScheme.surfaceVariant).copy(alpha = if (upcoming) 0.9f else 0.6f))
                .padding(horizontal = 7.dp, vertical = 2.dp),
        ) {
            Text("${ep.episodeNumber}", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold,
                color = if (upcoming) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface)
        }
        Text(
            ep.name?.takeIf { it.isNotBlank() } ?: "الحلقة ${ep.episodeNumber}",
            style = MaterialTheme.typography.bodySmall,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Text(
            when {
                date == null -> "غير معروف"
                upcoming -> "تُعرض ${arabicDate(date)}"
                else -> arabicDate(date)
            },
            style = MaterialTheme.typography.labelSmall,
            fontWeight = if (upcoming) FontWeight.Bold else FontWeight.Normal,
            color = if (upcoming) accent else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private val ARABIC_MONTHS = listOf(
    "يناير", "فبراير", "مارس", "أبريل", "مايو", "يونيو",
    "يوليو", "أغسطس", "سبتمبر", "أكتوبر", "نوفمبر", "ديسمبر",
)

private fun arabicDate(d: java.time.LocalDate): String = "${d.dayOfMonth} ${ARABIC_MONTHS[d.monthValue - 1]} ${d.year}"

private val ARABIC_DAYS = listOf("الاثنين", "الثلاثاء", "الأربعاء", "الخميس", "الجمعة", "السبت", "الأحد")

/** «الحلقة 31 من الموسم 2 · الخميس 20 ديسمبر»: TMDB's next episode of a running series, only when its date is today or later. */
internal fun nextEpisodeLabel(ref: com.alyoushw.watchhub.data.EpisodeRef?, today: java.time.LocalDate): String? {
    if (ref == null || ref.episodeNumber <= 0) return null
    val date = ref.airDate?.let { runCatching { java.time.LocalDate.parse(it.take(10)) }.getOrNull() } ?: return null
    if (date.isBefore(today)) return null
    val ep = "الحلقة ${ref.episodeNumber}" + if (ref.seasonNumber > 1) " من الموسم ${ref.seasonNumber}" else ""
    val day = when (val gap = date.toEpochDay() - today.toEpochDay()) {
        0L -> "اليوم"
        1L -> "بكرة"
        else -> ARABIC_DAYS[date.dayOfWeek.value - 1] + " ${date.dayOfMonth} ${ARABIC_MONTHS[date.monthValue - 1]}" +
            (if (date.year != today.year) " ${date.year}" else "")
    }
    return "$ep · $day"
}

@Composable
private fun CastRow(cast: List<CastMember>, onOpenPerson: (Int) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionTitle("الممثلين", Modifier.padding(horizontal = 16.dp))
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(cast) { member ->
                Column(
                    Modifier
                        .width(84.dp)
                        .focusHighlight(RoundedCornerShape(12.dp))
                        .clickable(enabled = member.id > 0) { onOpenPerson(member.id) }
                        .padding(2.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(
                        Modifier.size(72.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (member.profilePath != null) {
                            AsyncImage(
                                model = TmdbApi.image(member.profilePath, "w185"),
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                        } else {
                            Text(member.name.take(1), fontWeight = FontWeight.Bold)
                        }
                    }
                    Text(member.name, style = MaterialTheme.typography.labelMedium, maxLines = 2, textAlign = TextAlign.Center, overflow = TextOverflow.Ellipsis)
                    member.character?.takeIf { it.isNotBlank() }?.let {
                        Text(
                            it,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            textAlign = TextAlign.Center,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RatingAndReviews(info: DetailInfo) {
    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionTitle("تقييم المشاهدين")
        var imdb by remember(info.imdbId) { mutableStateOf<com.alyoushw.watchhub.data.ImdbRatings.Rating?>(null) }
        LaunchedEffect(info.imdbId) { imdb = info.imdbId?.let { com.alyoushw.watchhub.data.ImdbRatings.of(it) } }
        val rating = imdb?.value ?: info.rating?.takeIf { (info.voteCount ?: 0) >= MIN_VOTES }
        val by = imdb?.let { it.votes to "IMDb" } ?: info.voteCount?.let { it to "TMDB" }
        if (rating == null) {
            Text("ما فيه تقييمات كافية للحين.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    String.format(Locale.US, "%.1f", rating),
                    style = MaterialTheme.typography.displaySmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.secondary,
                )
                Column {
                    Text("من 10", style = MaterialTheme.typography.bodyMedium)
                    by?.let { (n, from) ->
                        Text(
                            (if (n > 0) "حسب " + String.format(Locale.US, "%,d", n) + " مشاهد على " else "على ") + from,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        if (info.reviews.isNotEmpty()) {
            Text("آراء المشاهدين (بالإنجليزي)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            info.reviews.forEach { ReviewCard(it) }
        }
    }
}

@Composable
private fun ReviewCard(review: ReviewInfo) {
    var open by remember { mutableStateOf(false) }
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        modifier = Modifier.fillMaxWidth().focusHighlight(RoundedCornerShape(12.dp)).clickable { open = !open }.animateContentSize(),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(review.author, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                review.rating?.let { RatingChip(it) }
            }
            TranslatedText(
                review.content,
                isEnglish = true,
                style = MaterialTheme.typography.bodySmall,
                maxLines = if (open) Int.MAX_VALUE else 5,
            )
            Text(
                if (open) "أقل" else "اقرأ الرأي كامل",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

@Composable
private fun OtherProviders(info: DetailInfo) {
    val context = LocalContext.current
    val others = info.providers?.streaming.orEmpty().filter { StreamingService.forProvider(it) == null }
    val paid = info.providers?.paid.orEmpty()
    if (others.isEmpty() && paid.isEmpty() && info.providers?.link == null && info.imdbId == null) return

    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionTitle("منصات ثانية (${info.region})")
        others.forEach { provider ->
            ProviderLine(provider) {
                if (!context.openProviderApp(provider.name, info.searchTitle)) {
                    info.providers?.link?.let { context.openUrl(it) }
                }
            }
        }
        if (paid.isNotEmpty()) {
            Text(
                "للإيجار أو الشراء: " + paid.joinToString("، ") { it.name },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        info.providers?.link?.let { link ->
            TextButton(modifier = Modifier.focusFrame(), onClick = { context.openUrl(link) }) { Text("كل خيارات المشاهدة على TMDB") }
        }
        info.imdbId?.let { imdb ->
            TextButton(modifier = Modifier.focusFrame(), onClick = { context.openUrl("https://www.imdb.com/title/$imdb/") }) { Text("افتحه في IMDb") }
        }
    }
}

@Composable
private fun ProviderLine(provider: ProviderDto, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().focusHighlight(RoundedCornerShape(8.dp)).clickable(onClick = onClick).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        AsyncImage(
            model = TmdbApi.image(provider.logoPath, "w92"),
            contentDescription = null,
            modifier = Modifier.size(32.dp).clip(RoundedCornerShape(6.dp)),
        )
        Text(provider.name, modifier = Modifier.weight(1f))
        Icon(Icons.Filled.PlayArrow, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
    }
}


/** «تشغيل لودي نت»: only for Indian / Asian / Turkish works; shown when the site really has this title, and says why when it does not. */
@Composable
private fun LodyNetWatchButton(info: DetailInfo, onOpenSources: (SourceLookup) -> Unit) {
    val settings = appContainer().settings
    val enabled by settings.lodynetEnabled.collectAsStateWithLifecycle()
    if (!com.alyoushw.watchhub.data.LodyNetSourceProvider.covers(info.originalLanguage, info.countries)) return
    if (!enabled) {
        Text("لودي نت مطفي: فعّله من الإعدادات ← «لودي نت (تجريبي)»", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }
    val lookup = remember(info.id, info.type) { info.sourceLookup().copy(providerId = "lodynet") }
    var reason by remember(info.id, info.type) { mutableStateOf<String?>("جاري البحث في لودي نت…") }
    var done by remember(info.id, info.type) { mutableStateOf(false) }
    LaunchedEffect(info.id, info.type) {
        reason = com.alyoushw.watchhub.data.LodyNetSourceProvider().unavailableReason(lookup.query)
        done = true
    }
    if (done && reason == null) SourceWatchButton(lookup, onOpenSources, Modifier.fillMaxWidth(), label = "تشغيل لودي نت")
    else reason?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
}


/**
 * The same anime on Animeify: its MyAnimeList id (known, or looked up by name), then Animeify's title with that id.
 * Animeify's search knows the romaji name, not the English one. Kept for the session.
 */
private val animeifyFound = java.util.concurrent.ConcurrentHashMap<String, com.alyoushw.watchhub.data.AnimeifyTitle>()

internal suspend fun findAnimeify(container: com.alyoushw.watchhub.AppContainer, names: List<String>, movie: Boolean, malId: Int? = null): com.alyoushw.watchhub.data.AnimeifyTitle? {
    val key = "$malId|$movie|" + names.joinToString("|")
    animeifyFound[key]?.let { return it }
    val clean = names.filter { it.isNotBlank() }.distinct()
    fun norm(x: String) = x.lowercase().filter { it.isLetterOrDigit() }
    // Animeify's own search first: it knows the English name too, though it keeps the romaji one as the title.
    fun pick(hits: List<com.alyoushw.watchhub.data.AnimeifyTitle>, n: String, mal: Int?) =
        hits.firstOrNull { mal != null && it.malId == mal }
            ?: hits.firstOrNull { h -> (listOf(h.title) + h.alternativeTitles).any { t -> norm(t) == norm(n) || norm(t).startsWith(norm(n)) && norm(n).length >= 12 } }
                .takeIf { mal == null }
            ?: hits.singleOrNull().takeIf { mal == null }
    clean.firstNotNullOfOrNull { n ->
        runCatching { container.animeify.search(n, movie) }.getOrNull()?.let { pick(it, n, malId) }
    }?.let { animeifyFound[key] = it; return it }
    val viaServer = if (malId == null) com.alyoushw.watchhub.data.ImdbRatings.malOf(clean, movie, null) else null
    val mal = malId ?: viaServer?.first ?: clean.firstNotNullOfOrNull { n ->
        runCatching { container.jikan.search(n, movie) }.getOrNull()?.firstOrNull { a ->
            listOfNotNull(a.title, a.titleEnglish, a.titleJapanese).any { norm(it) == norm(n) }
        }
    }?.malId
    val romaji = viaServer?.second?.takeIf { it.isNotBlank() }
        ?: if (mal != null && malId == null) runCatching { container.jikan.anime(mal).title }.getOrNull() else null
    val found = listOfNotNull(romaji).firstNotNullOfOrNull { n ->
        runCatching { container.animeify.search(n, movie) }.getOrNull()?.let { pick(it, n, mal) }
    }
    return found?.also { animeifyFound[key] = it }
}

/** Animeify's own rating of the same anime, under the general one; nothing when Animeify does not have it. */
@Composable
internal fun AnimeifyRating(names: List<String>, movie: Boolean, malId: Int? = null) {
    val container = appContainer()
    var found by remember(names, malId) { mutableStateOf<com.alyoushw.watchhub.data.AnimeifyTitle?>(null) }
    LaunchedEffect(names, malId) { found = findAnimeify(container, names, movie, malId) }
    val t = found ?: return
    val r = t.rating ?: return
    Text(
        "★ " + String.format(Locale.US, "%.1f", r) + " / ${t.ratingOutOf}" + (t.ratingCount?.let { " (" + String.format(Locale.US, "%,d", it) + " شخص)" } ?: "") + " · تقييم أنمي فاي",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.secondary,
    )
}

/** «تعليقات أنمي فاي»: the most liked comments there on the same anime (name, text, likes; a spoiler is hidden until tapped). */
@Composable
internal fun AnimeifyComments(names: List<String>, movie: Boolean, malId: Int? = null) {
    val container = appContainer()
    var list by remember(names, malId) { mutableStateOf<List<com.alyoushw.watchhub.data.AnimeifyComment>?>(null) }
    var more by remember(names, malId) { mutableStateOf(false) }
    LaunchedEffect(names, malId) {
        val t = findAnimeify(container, names, movie, malId) ?: return@LaunchedEffect
        list = runCatching { container.animeify.comments(t.id) }.getOrNull()
    }
    val all = list?.takeIf { it.isNotEmpty() } ?: return
    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionTitle("تعليقات أنمي فاي")
        Text("من تطبيق أنمي فاي، الأكثر إعجاباً أولاً", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        (if (more) all else all.take(5)).forEach { c ->
            var open by remember(c) { mutableStateOf(!c.spoiler) }
            Column(
                Modifier.fillMaxWidth().clip(androidx.compose.foundation.shape.RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f))
                    .focusFrame(androidx.compose.foundation.shape.RoundedCornerShape(12.dp)).clickable { open = true }.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(c.name, fontWeight = FontWeight.Bold, maxLines = 1, modifier = Modifier.weight(1f, fill = false))
                    if (c.pinned) Text("📌", style = MaterialTheme.typography.bodySmall)
                    Text(arabicAgo(c.time), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (open) Text(c.body, style = MaterialTheme.typography.bodyMedium)
                else Text("⚠️ فيه حرق للأحداث — اضغط للعرض", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                Text(listOfNotNull("👍 ${c.likes}", c.replies.takeIf { it > 0 }?.let { "$it رد" }).joinToString("  ·  "),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (!more && all.size > 5) androidx.compose.material3.TextButton(onClick = { more = true }, modifier = Modifier.focusFrame()) { Text("عرض كل التعليقات (${all.size})") }
    }
}

/** "6 years ago" → «قبل 6 سنوات» (Animeify sends the time in English). */
private fun arabicAgo(en: String): String {
    val m = Regex("(\\d+)\\s+(second|minute|hour|day|week|month|year)s?", RegexOption.IGNORE_CASE).find(en) ?: return en.trim()
    val n = m.groupValues[1].toInt()
    val unit = when (m.groupValues[2].lowercase()) {
        "second" -> "ثانية"; "minute" -> "دقيقة"; "hour" -> "ساعة"; "day" -> "يوم"; "week" -> "أسبوع"; "month" -> "شهر"; else -> "سنة"
    }
    return "قبل $n $unit"
}

/** «مصادر إضافية»: the sites (4U, TukTuk, Moviz, TopCinema, EgyBest, LodyNet) in one picker, apart from my subscriptions. */
@Composable
private fun ExtraSourcesButton(info: DetailInfo, isAnime: Boolean, onOpenSources: (SourceLookup) -> Unit, filled: Boolean = true) {
    Column {
            var picker by rememberSaveable(info.id) { mutableStateOf(false) }
            if (filled) Button(
                onClick = { picker = true }, modifier = Modifier.fillMaxWidth().height(48.dp).focusFrame(),
                colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Color(0xFF1C1206)),
            ) { Icon(Icons.Filled.PlayArrow, contentDescription = null); Text("  مصادر إضافية", fontWeight = FontWeight.Bold) }
            else OutlinedButton(onClick = { picker = true }, modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp).focusFrame()) {
                Text("▶  TukTuk · EgyBest والمزيد", fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (picker) androidx.compose.material3.AlertDialog(
                onDismissRequest = { picker = false },
                title = { Text("اختر المصدر") },
                text = {
                    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (!isAnime) listOf("fasel" to "فاصل HD", "tuktuk" to "TukTuk", "moviz-time" to "Moviz Time", "topcinema" to "TopCinema", "egybest" to "EgyBest").forEach { (id, label) ->
                            SourceWatchButton(info.sourceLookup().copy(providerId = id), { picker = false; onOpenSources(it) }, Modifier.fillMaxWidth(), label = label)
                        }
                        LodyNetWatchButton(info) { picker = false; onOpenSources(it) }
                    }
                },
                confirmButton = { androidx.compose.material3.TextButton(modifier = Modifier.focusFrame(), onClick = { picker = false }) { Text("إغلاق") } },
            )
    }
}
