package com.alyoushw.watchhub.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.unit.sp
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.runtime.saveable.rememberSaveable
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.speech.RecognizerIntent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.alyoushw.watchhub.AppContainer
import com.alyoushw.watchhub.R
import com.alyoushw.watchhub.data.ApiException
import com.alyoushw.watchhub.data.AssistantResult
import com.alyoushw.watchhub.data.DiscoverFilter
import com.alyoushw.watchhub.data.Genre
import com.alyoushw.watchhub.data.MediaType
import com.alyoushw.watchhub.data.Origin
import com.alyoushw.watchhub.data.SavedFilter
import com.alyoushw.watchhub.data.SearchResult
import com.alyoushw.watchhub.data.SmartQuery
import com.alyoushw.watchhub.data.SmartSearch
import com.alyoushw.watchhub.data.SortMode
import com.alyoushw.watchhub.data.StreamingService
import com.alyoushw.watchhub.data.Topic
import com.alyoushw.watchhub.data.WatchItem
import com.alyoushw.watchhub.data.countryFlag
import com.alyoushw.watchhub.data.countryLabel
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDate

sealed interface SearchState {
    data object Idle : SearchState
    data object Loading : SearchState
    data class Results(
        val items: List<SearchResult>,
        /** Explains what we understood, e.g. "فهمت إنك تبي:". Null for a plain title search. */
        val heading: String? = null,
        val chips: List<String> = emptyList(),
        /** The filter behind these results, if any, for editing, saving and paging. */
        val filter: DiscoverFilter? = null,
        val canLoadMore: Boolean = false,
        val titleQuery: String? = null,
        /** "ضيّق البحث": ready narrower filters picked from what these results have in common. */
        val narrow: List<Pair<String, DiscoverFilter>> = emptyList(),
    ) : SearchState

    data class Failed(val message: String) : SearchState
}

class SearchViewModel(private val container: AppContainer) : ViewModel() {
    var query by mutableStateOf("")
        private set
    var state by mutableStateOf<SearchState>(SearchState.Idle)
        private set
    var loadingMore by mutableStateOf(false)
        private set

    /** Why Claude was not used for the last request (shown under the results), if it wasn't. */
    var notice by mutableStateOf<String?>(null)
        private set

    private var job: Job? = null
    private var page = 1

    fun onQueryChange(value: String) {
        query = value
        job?.cancel()
        if (value.isBlank()) {
            state = SearchState.Idle
            return
        }
        job = viewModelScope.launch {
            delay(600) // wait for the user to stop typing
            // Live results use the offline parser; Claude runs on search / voice to save credit.
            runSmart(value, useClaude = false)
            // Kept in «عمليات البحث الأخيرة» once the user has stopped on it for a moment.
            delay(2500)
            container.settings.addRecentSearch(value)
        }
    }

    fun submit() {
        job?.cancel()
        if (query.isNotBlank()) {
            container.settings.addRecentSearch(query)
            job = viewModelScope.launch { runSmart(query, useClaude = true) }
        }
    }

    /** Spoken or tapped request: show it in the box and run it right away. */
    fun ask(text: String) {
        query = text
        submit()
    }

    fun applyFilter(filter: DiscoverFilter, heading: String = "النتائج حسب الفلتر:") {
        job?.cancel()
        job = viewModelScope.launch {
            state = SearchState.Loading
            state = guard { filterResults(filter, heading) }
        }
    }

    fun recommendFromWatchlist() {
        job?.cancel()
        job = viewModelScope.launch {
            state = SearchState.Loading
            state = guard { fromWatchlist() }
        }
    }

    fun loadMore() {
        val current = state as? SearchState.Results ?: return
        val filter = current.filter
        if (filter == null && current.titleQuery == null) return
        if (loadingMore) return
        loadingMore = true
        job = viewModelScope.launch {
            try {
                val more = if (filter != null) strictPages(filter, wanted = 12) else {
                    val response = container.api.searchPage(current.titleQuery!!, page + 1)
                    page = response.page.coerceAtLeast(page + 1)
                    totalPages = response.totalPages.coerceIn(1, 500)
                    response.results
                }
                if (state === current) state = current.copy(
                    items = (current.items + more).distinctBy { "${it.mediaType}:${it.id}" },
                    canLoadMore = page < totalPages,
                )
            } catch (_: ApiException) {
                if (state === current) notice = "تعذر تحميل المزيد. اضغط «اعرض أكثر» للمحاولة مرة ثانية."
            } finally {
                loadingMore = false
            }
        }
    }

    private var totalPages = 1

    /**
     * Reads discover pages after [page] until [wanted] results pass [DiscoverFilter.matches]
     * (or 6 pages / the end), so filters like "سعودي + كوميدي" show only Saudi comedies.
     */
    private suspend fun strictPages(filter: DiscoverFilter, wanted: Int): List<SearchResult> {
        val out = mutableListOf<SearchResult>()
        var read = 0
        while (out.size < wanted && page < totalPages && read < 6) {
            val response = container.api.discoverPage(filter.type, filter.toParams() + extraParams, page + 1, streamableOnly = false)
            page = response.page.coerceAtLeast(page + 1)
            totalPages = response.totalPages.coerceIn(1, 500)
            out += response.results.filter(filter::matches)
            read++
        }
        return out
    }

    private suspend fun guard(block: suspend () -> SearchState): SearchState = try {
        block()
    } catch (e: ApiException) {
        SearchState.Failed(e.message ?: "صار خطأ")
    }

    private suspend fun runSmart(text: String, useClaude: Boolean) {
        state = SearchState.Loading
        notice = null
        var query = SmartSearch.parse(text)
        // «حرب الجزر» is a series, not «war films»: a title with exactly this name wins over the filter.
        if ((query !is SmartQuery.Plain || (useClaude && container.assistant.isEnabled)) && text.trim().split(Regex("\\s+")).size >= 2) {
            titleFirst(text.trim())?.let { state = it; return }
        }
        var heading = "فهمت إنك تبي:"
        if (useClaude && container.assistant.isEnabled) {
            when (val ai = container.assistant.interpret(text)) {
                is AssistantResult.Understood -> {
                    query = ai.query
                    heading = "✨ ${ai.explanation}"
                }
                // Limit reached, no credit, offline…: keep the offline parser's answer.
                is AssistantResult.Unavailable -> notice = ai.reason
            }
        }
        state = guard {
            when (val q = query) {
                is SmartQuery.Plain -> {
                    val response = container.api.searchPage(q.text)
                    page = response.page.coerceAtLeast(1)
                    totalPages = response.totalPages.coerceIn(1, 500)
                    SearchState.Results(response.results, canLoadMore = page < totalPages, titleQuery = q.text)
                }
                is SmartQuery.Filter -> filterResults(q.filter, heading)
                is SmartQuery.Similar -> similar(q)
                SmartQuery.FromWatchlist -> fromWatchlist()
            }
        }
    }

    /** Title results when TMDB or one of my accounts has a work with exactly this name, else null. */
    private suspend fun titleFirst(text: String): SearchState.Results? {
        val keys = exactKeys(text).toSet()
        if (keys.isEmpty()) return null
        return try {
            val response = container.api.searchPage(text)
            val hit = response.results.any { isExact(it, keys) } ||
                container.settings.xtreamAccounts.value.filter { it.isComplete }.any { acc ->
                    try {
                        container.xtream.searchLocal(com.alyoushw.watchhub.data.XtreamKind.SERIES, text, acc)
                            .any { x -> exactKeys(x.name).any { it in keys } }
                    } catch (c: kotlinx.coroutines.CancellationException) { throw c } catch (_: Exception) { false }
                }
            if (!hit) return null
            extraParams = emptyMap()
            page = response.page.coerceAtLeast(1)
            totalPages = response.totalPages.coerceIn(1, 500)
            SearchState.Results(response.results, canLoadMore = page < totalPages, titleQuery = text)
        } catch (c: kotlinx.coroutines.CancellationException) { throw c } catch (_: Exception) { null }
    }

    /** TMDB ids for the filter's topics and people, looked up once per search. */
    private var extraParams: Map<String, String> = emptyMap()

    private suspend fun filterResults(requested: DiscoverFilter, heading: String): SearchState {
        page = 0
        totalPages = 1
        var filter = requested
        val extra = mutableMapOf<String, String>()
        if (filter.topics.isNotEmpty()) {
            val groups = filter.topics.map { t -> t.terms.flatMap { runCatching { container.api.keywordIds(it) }.getOrDefault(emptyList()) }.distinct() }
                .filter { it.isNotEmpty() }
            if (groups.isNotEmpty()) extra["with_keywords"] = groups.joinToString(",") { it.joinToString("|") }
        }
        if (filter.people.isNotEmpty()) {
            val found = filter.people.mapNotNull { name -> runCatching { container.api.findPerson(name) }.getOrNull() }
            if (found.isEmpty()) {
                // Not a person after all ("فيلم the dark knight"): search those words as a title.
                filter = filter.copy(people = emptyList())
                if (filter.isEmpty) {
                    extraParams = emptyMap()
                    val response = container.api.searchPage(requested.people.joinToString(" "))
                    page = response.page.coerceAtLeast(1)
                    totalPages = response.totalPages.coerceIn(1, 500)
                    return SearchState.Results(response.results, canLoadMore = page < totalPages, titleQuery = requested.people.joinToString(" "))
                }
                notice = "ما لقينا ممثل أو مخرج باسم «${requested.people.joinToString("، ")}»."
            } else {
                extra["with_people"] = found.joinToString(",") { it.id.toString() }
            }
        }
        extraParams = extra
        val items = strictPages(filter, wanted = 15).distinctBy { "${it.mediaType}:${it.id}" }
        return SearchState.Results(items, heading, filter.summary(), filter, canLoadMore = page < totalPages, narrow = narrowing(filter, items))
    }

    /**
     * Smart narrowing: what most of these results share that the filter does not ask for yet
     * (a genre, a country, recent years, a rating bar), offered as one-tap refinements.
     */
    private fun narrowing(filter: DiscoverFilter, items: List<SearchResult>): List<Pair<String, DiscoverFilter>> {
        if (items.size < 6) return emptyList()
        fun narrows(count: Int) = count >= 3 && count <= items.size * 0.8
        val out = mutableListOf<Pair<String, DiscoverFilter>>()
        val genreCounts = items.flatMap { it.genreIds.distinct() }.groupingBy { it }.eachCount()
        Genre.entries.filter { it !in filter.genres }
            .map { g -> g to (genreCounts[g.idFor(filter.type)] ?: 0) }
            .filter { narrows(it.second) }.sortedByDescending { it.second }.take(3)
            .forEach { (g, _) -> out += g.label to filter.copy(genres = filter.genres + g) }
        if (filter.origin == null) {
            val top = items.groupingBy { (it.originalLanguage ?: "") to (it.originCountry.firstOrNull() ?: "") }.eachCount()
                .maxByOrNull { it.value }
            if (top != null && narrows(top.value)) {
                val (lang, country) = top.key
                val origin = Origin.entries.firstOrNull { o -> o.language == lang && o.countries?.split("|")?.contains(country) == true }
                    ?: Origin.entries.firstOrNull { o -> o.language == lang && o.countries == null }
                origin?.let { out += it.label to filter.copy(origin = it) }
            }
        }
        if (filter.yearFrom == null && filter.yearTo == null) {
            val from = LocalDate.now().year - 3
            val recent = items.count { r -> (r.releaseDate ?: r.firstAirDate)?.take(4)?.toIntOrNull()?.let { it >= from } == true }
            if (narrows(recent)) out += "من $from وأحدث" to filter.copy(yearFrom = from)
        }
        if (filter.minRating == null && narrows(items.count { (it.voteAverage ?: 0.0) >= 7.0 })) {
            out += "تقييم 7+" to filter.copy(minRating = 7)
        }
        return out
    }

    private suspend fun similar(q: SmartQuery.Similar): SearchState {
        // Spoken titles often run on ("شباب البومب سكه سفر"): try the whole thing, then shorter.
        val words = q.title.split(" ").filter { it.isNotBlank() }
        val attempts = listOf(q.title) + (words.size - 1 downTo 1).map { words.take(it).joinToString(" ") }
        var found: SearchResult? = null
        for (attempt in attempts.distinct()) {
            val hits = container.api.search(attempt)
            found = hits.firstOrNull { q.type == null || it.type == q.type } ?: hits.firstOrNull()
            if (found != null) break
        }
        val seed: SearchResult = found
            ?: return SearchState.Results(emptyList(), "ما لقينا «${q.title}». جرّب تكتب اسمه بالإنجليزي.")
        val seedType = seed.type
        if (seedType == null) {
            return SearchState.Results(emptyList(), "ما لقينا «${q.title}». جرّب تكتب اسمه بالإنجليزي.")
        }

        // Closest first: same country (as asked, or the seed's) AND all of the seed's main genres
        // (e.g. Saudi + comedy), then same country + its main genre, then TMDB's own picks.
        val countries = q.origin?.countries ?: seed.originCountry.takeIf { it.isNotEmpty() }?.joinToString("|")
        val language = q.origin?.language ?: seed.originalLanguage
        val mainGenres = seed.genreIds.take(2)
        suspend fun discoverWith(genres: String?): List<SearchResult> = try {
            container.api.discover(
                seedType,
                buildMap {
                    put("sort_by", "popularity.desc")
                    language?.let { put("with_original_language", it) }
                    countries?.let { put("with_origin_country", it) }
                    genres?.let { put("with_genres", it) }
                },
                streamableOnly = false,
            )
        } catch (_: ApiException) {
            emptyList()
        }
        val countrySet = countries?.split("|")?.toSet()
        fun sameCountry(r: SearchResult) =
            countrySet == null || r.originCountry.any { it in countrySet } || (r.originCountry.isEmpty() && r.originalLanguage == language)

        val strict = if (mainGenres.isNotEmpty()) {
            discoverWith(mainGenres.joinToString(",")).filter { r -> sameCountry(r) && r.genreIds.containsAll(mainGenres) }
        } else {
            emptyList()
        }
        val recs = container.api.recommendations(seedType, seed.id)
        val recsClose = recs.filter { r -> sameCountry(r) && mainGenres.firstOrNull()?.let { it in r.genreIds } != false }
        val loose = mainGenres.firstOrNull()?.let { g -> discoverWith("$g").filter(::sameCountry) }.orEmpty()
        val recsSameCountry = recs.filter(::sameCountry)
        val items = (strict + recsClose + loose + recsSameCountry + recs)
            .filter { it.id != seed.id }
            .distinctBy { "${it.mediaType}:${it.id}" }
        val where = q.origin?.label?.let { " ($it)" }.orEmpty()
        return SearchState.Results(items, "مشابه لـ «${seed.displayTitle}»$where:")
    }

    private suspend fun fromWatchlist(): SearchState {
        val watchlist = container.store.data.value.watchlist
        if (watchlist.isEmpty()) return SearchState.Failed("المفضلة فاضية. أضف كم عمل يعجبك وبنرشّح لك على ذوقك.")
        val saved = watchlist.map { it.key }.toSet()
        val recent = watchlist.sortedByDescending { it.addedAt }
        val tmdbSeeds = recent.filter { it.type != MediaType.ANIME }.take(5)
        val animeSeeds = recent.filter { it.type == MediaType.ANIME }.take(2)

        val lists = coroutineScope {
            val tmdb = tmdbSeeds.map { seed -> async { runCatchingApi { container.api.recommendations(seed.type, seed.id) } } }
            val anime = animeSeeds.map { seed ->
                async { runCatchingApi { container.jikan.recommendations(seed.id).take(10).map { it.toSearchResult() } } }
            }
            (tmdb + anime).awaitAll()
        }
        // Interleave so every seed contributes near the top.
        val merged = mutableListOf<SearchResult>()
        for (i in 0 until (lists.maxOfOrNull { it.size } ?: 0)) lists.forEach { list -> list.getOrNull(i)?.let(merged::add) }
        val items = merged
            .filter { r ->
                val type = r.type
                type == null || WatchItem.keyOf(type, r.id) !in saved
            }
            .distinctBy { "${it.mediaType}:${it.id}" }
        val names = (tmdbSeeds + animeSeeds).joinToString("، ") { it.title }
        return SearchState.Results(items, "مرشّح لك لأنك أضفت: $names")
    }

    private suspend fun runCatchingApi(block: suspend () -> List<SearchResult>): List<SearchResult> = try {
        block()
    } catch (_: ApiException) {
        emptyList()
    }
}

private val Examples = listOf(
    "فيلم سيارات أكشن",
    "آخر فيلم لمحمد سعد",
    "مسلسل كوري درامي",
    "فيلم رعب إندونيسي",
    "أفضل أفلام أكشن على نتفلكس",
    "شي مشابه لـ Interstellar",
    "أنمي فانتازيا",
    "كوميدي عائلي جديد",
    "رشّح لي من المفضلة",
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SearchScreen(
    onOpen: (MediaType, Int) -> Unit, onOpenSettings: () -> Unit, onOpenXtreamSeries: (String) -> Unit = {},
    onOpenAccountSeries: (String, String) -> Unit = { sid, _ -> onOpenXtreamSeries(sid) },
) {
    val container = appContainer()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val vm: SearchViewModel = viewModel { SearchViewModel(container) }
    val apiKey by container.settings.apiKey.collectAsStateWithLifecycle()
    val data by container.store.data.collectAsStateWithLifecycle()

    var editing by remember { mutableStateOf<DiscoverFilter?>(null) }
    // «من اشتراكاتي»: series in my IPTV accounts with this name that TMDB's results do not have.
    val allAccounts by container.settings.xtreamAccounts.collectAsStateWithLifecycle()
    var mine by remember { mutableStateOf<List<AccountHit>>(emptyList()) }
    val results = vm.state as? SearchState.Results
    // A plain title search: the same name first, the rest folded under «نتائج مشابهة».
    val split = remember(results) {
        val r = results ?: return@remember null
        if (r.heading != null) return@remember null
        val qk = exactKeys((r.titleQuery ?: vm.query).trim()).toSet()
        if (qk.isEmpty()) return@remember null
        SearchSplit(qk, r.items.distinctBy { "${it.mediaType}:${it.id}" }.partition { isExact(it, qk) })
    }
    var showSimilar by remember { mutableStateOf(false) }
    LaunchedEffect(split?.keys) { showSimilar = false }
    LaunchedEffect(results, allAccounts) {
        mine = emptyList()
        val res = results ?: return@LaunchedEffect
        val q = (res.titleQuery ?: if (res.heading == null) vm.query else null)?.trim()?.takeIf { it.length >= 2 }
        val hits = if (q == null) emptyList()
            else accountHits(container, allAccounts.filter { it.isComplete }, q, split?.parts?.first ?: res.items, split?.keys)
        mine = hits
        // Nothing with that exact name anywhere: open the similar results by themselves.
        if (split != null && split.parts.first.isEmpty() && hits.isEmpty()) showSimilar = true
    }
    var savingFilter by remember { mutableStateOf<DiscoverFilter?>(null) }

    val voice = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val spoken = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
            if (!spoken.isNullOrBlank()) vm.ask(spoken)
        }
    }
    val startVoice = {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ar-SA")
            .putExtra(RecognizerIntent.EXTRA_PROMPT, "قول وش تبي تشوف… مثلاً: مسلسل كوري درامي")
        try {
            voice.launch(intent)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(context, "جوالك ما فيه خدمة التعرف على الصوت", Toast.LENGTH_SHORT).show()
        }
    }

    var phoneTyping by remember { mutableStateOf(false) }
    if (phoneTyping) PhoneTypeDialog(vm.query, onText = vm::onQueryChange, onDone = { vm.submit() }, onClose = { phoneTyping = false })

    Scaffold(
        contentWindowInsets = WindowInsets(0),
        topBar = { TopAppBar(title = { Text("وش تبي تشوف؟") }) },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            OutlinedTextField(
                value = vm.query,
                onValueChange = vm::onQueryChange,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).tvTextField(),
                placeholder = { Text("اكتب أو تكلّم: «فيلم رعب إندونيسي»") },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                trailingIcon = {
                    Row {
                        if (vm.query.isNotEmpty()) {
                            IconButton(modifier = Modifier.focusFrame(), onClick = { vm.onQueryChange("") }) {
                                Icon(Icons.Filled.Clear, contentDescription = "مسح")
                            }
                        }
                        if (isTv()) IconButton(modifier = Modifier.focusFrame(), onClick = { phoneTyping = true }) {
                            Icon(WhIcons.Phone, contentDescription = "اكتب من الجوال", tint = MaterialTheme.colorScheme.primary)
                        }
                        IconButton(modifier = Modifier.focusFrame(), onClick = startVoice) {
                            Icon(
                                painterResource(R.drawable.ic_mic),
                                contentDescription = "بحث بالصوت",
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                },
                singleLine = true,
                keyboardOptions = tvKeyboard(KeyboardOptions(imeAction = ImeAction.Search)),
                keyboardActions = KeyboardActions(onSearch = { vm.submit() }),
            )

            // Filters, saved tastes and "from my list" in one scrollable row.
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item {
                    AssistChip(
                    modifier = Modifier.focusFrame(),
                        onClick = { editing = (vm.state as? SearchState.Results)?.filter ?: DiscoverFilter() },
                        label = { Text("الفلاتر") },
                        leadingIcon = { Icon(painterResource(R.drawable.ic_tune), contentDescription = null, Modifier.size(18.dp)) },
                    )
                }
                item {
                    AssistChip(modifier = Modifier.focusFrame(), onClick = vm::recommendFromWatchlist, label = { Text("✨ من المفضلة") })
                }
                items(data.savedFilters.distinctBy { it.name }, key = { "saved-" + it.name }) { saved ->
                    AssistChip(modifier = Modifier.focusFrame(), onClick = { vm.applyFilter(saved.filter, "نمطك «${saved.name}»:") }, label = { Text("★ ${saved.name}") })
                }
            }

            when {
                apiKey.isBlank() -> MessageBox(
                    title = "خدمة المحتوى غير متاحة",
                    body = "تعذر تهيئة بيانات المحتوى في هذه النسخة. ثبّت آخر تحديث للتطبيق.",
                )

                else -> when (val s = vm.state) {
                    SearchState.Idle -> Column(Modifier.fillMaxSize()) {
                        RecentSearches(onAsk = vm::ask)
                        Box(Modifier.weight(1f)) { IdleHints(onAsk = vm::ask, onVoice = startVoice, onCatalogue = vm::applyFilter) }
                    }
                    SearchState.Loading -> CenteredLoading()
                    is SearchState.Failed -> MessageBox(s.message, actionLabel = "حاول مرة ثانية", onAction = vm::submit)
                    is SearchState.Results -> LazyColumn(contentPadding = PaddingValues(bottom = 16.dp)) {
                        vm.notice?.let { notice ->
                            item {
                                Text(
                                    "ℹ️ $notice",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                                )
                            }
                        }
                        if (s.heading != null) {
                            item {
                                Understood(
                                    s,
                                    onEdit = { editing = s.filter },
                                    onSave = { savingFilter = s.filter },
                                    onNarrow = { vm.applyFilter(it, s.heading ?: "النتائج حسب الفلتر:") },
                                )
                            }
                        }
                        if (s.items.isEmpty()) {
                            item {
                                Text(
                                    if (mine.isNotEmpty()) "ما لقينا شيء في TMDB." else "ما لقينا نتائج. جرّب تخفف الفلاتر أو تكتب بطريقة ثانية.",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(16.dp),
                                )
                            }
                        }
                        val sp = split
                        val main = if (sp == null) s.items.distinctBy { "${it.mediaType}:${it.id}" } else sp.parts.first
                        if (sp != null && main.isNotEmpty()) {
                            item(key = "exact-head") {
                                Text(
                                    "النتيجة", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 16.dp).padding(top = 10.dp, bottom = 4.dp),
                                )
                            }
                        }
                        items(main, key = { "${it.mediaType}:${it.id}" }) { item ->
                            SearchRow(item) { item.type?.let { onOpen(it, item.id) } }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        }
                        if (mine.isNotEmpty()) {
                            item(key = "mine-head") {
                                Row(
                                    Modifier.padding(horizontal = 16.dp).padding(top = 14.dp, bottom = 4.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(WhIcons.LiveTv, contentDescription = null, tint = Gold, modifier = Modifier.size(20.dp))
                                    Text("من اشتراكاتي", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                    Text("موجود في حساباتك", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            items(mine, key = { "mine-" + it.accounts.first().id + ":" + it.item.id }) { h ->
                                AccountHitRow(h, allAccounts) { onOpenAccountSeries(h.item.id, h.accounts.first().id) }
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            }
                        }
                        if (sp != null && sp.parts.second.isNotEmpty()) {
                            item(key = "similar-toggle") {
                                SimilarToggle(sp.parts.second.size, showSimilar) { showSimilar = !showSimilar }
                            }
                            if (showSimilar) {
                                items(sp.parts.second, key = { "${it.mediaType}:${it.id}" }) { item ->
                                    SearchRow(item) { item.type?.let { onOpen(it, item.id) } }
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                }
                            }
                        }
                        if (s.canLoadMore && (sp == null || showSimilar || sp.parts.second.isEmpty())) {
                            item {
                                TextButton(
                                    onClick = vm::loadMore,
                                    enabled = !vm.loadingMore,
                                    modifier = Modifier.fillMaxWidth().padding(8.dp).focusFrame(),
                                ) { Text(if (vm.loadingMore) "جاري التحميل…" else "اعرض أكثر") }
                            }
                        }
                    }
                }
            }
        }
    }

    editing?.let { initial ->
        FilterSheet(
            initial = initial,
            saved = data.savedFilters,
            onDismiss = { editing = null },
            onApply = {
                editing = null
                vm.applyFilter(it)
            },
            onSave = {
                editing = null
                savingFilter = it
            },
            onDeleteSaved = { name -> scope.launch { container.store.removeFilter(name) } },
        )
    }

    savingFilter?.let { filter ->
        SaveFilterDialog(
            suggestedName = filter.summary().drop(1).take(3).joinToString(" ").ifBlank { filter.summary().first() },
            onDismiss = { savingFilter = null },
            onSave = { name ->
                scope.launch { container.store.saveFilter(SavedFilter(name, filter)) }
                savingFilter = null
                Toast.makeText(context, "حفظنا النمط «$name»", Toast.LENGTH_SHORT).show()
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun IdleHints(onAsk: (String) -> Unit, onVoice: () -> Unit, onCatalogue: (DiscoverFilter, String) -> Unit) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("تصفّح كتالوج TMDB", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Text(
            "تصفّح حسب الفئة أو ابحث باسم أي عمل. استخدم الفلاتر لتحديد السنة والنوع والبلد. توفر المشاهدة والترجمة يعتمد على المصدر.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(
                "الأفلام" to DiscoverFilter(type = MediaType.MOVIE),
                "المسلسلات" to DiscoverFilter(type = MediaType.TV),
                "أفلام الأنمي" to DiscoverFilter(type = MediaType.MOVIE, genres = setOf(Genre.ANIMATION), origin = Origin.JAPANESE),
                "مسلسلات الأنمي" to DiscoverFilter(type = MediaType.TV, genres = setOf(Genre.ANIMATION), origin = Origin.JAPANESE),
            ).forEach { (label, filter) ->
                AssistChip(
                    modifier = Modifier.focusFrame(),
                    onClick = { onCatalogue(filter, "كتالوج TMDB · $label") },
                    label = { Text(label) },
                )
            }
        }
        Text("اطلب بكلامك العادي", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Text(
            "اكتب أو اضغط المايك وقول وش مزاجك اليوم: النوع، البلد، المنصة، أو شي مشابه لعمل عجبك. " +
                "وتقدر تستخدم «الفلاتر» وتحفظ النمط اللي يعجبك.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Button(modifier = Modifier.focusFrame(), onClick = onVoice) {
            Icon(painterResource(R.drawable.ic_mic), contentDescription = null, Modifier.size(18.dp))
            Text("  تكلّم")
        }
        Text("جرّب:", style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Examples.forEach { example ->
                SuggestionChip(modifier = Modifier.focusFrame(), onClick = { onAsk(example) }, label = { Text(example) })
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Understood(s: SearchState.Results, onEdit: () -> Unit, onSave: () -> Unit, onNarrow: (DiscoverFilter) -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(s.heading.orEmpty(), fontWeight = FontWeight.Bold)
            if (s.chips.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    s.chips.forEach { AssistChip(modifier = Modifier.focusFrame(), onClick = onEdit, label = { Text(it) }) }
                }
            }
            if (s.narrow.isNotEmpty()) {
                Text("ضيّق البحث:", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    s.narrow.forEach { (label, narrower) ->
                        SuggestionChip(modifier = Modifier.focusFrame(), onClick = { onNarrow(narrower) }, label = { Text("+ $label") })
                    }
                }
            }
            if (s.filter != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(modifier = Modifier.focusFrame(), onClick = onEdit) { Text("عدّل") }
                    TextButton(modifier = Modifier.focusFrame(), onClick = onSave) { Text("★ احفظه كنمط") }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun FilterSheet(
    initial: DiscoverFilter,
    saved: List<SavedFilter>,
    onDismiss: () -> Unit,
    onApply: (DiscoverFilter) -> Unit,
    onSave: (DiscoverFilter) -> Unit,
    onDeleteSaved: (String) -> Unit,
) {
    var f by remember { mutableStateOf(initial.copy(type = if (initial.type == MediaType.ANIME) MediaType.TV else initial.type)) }
    val thisYear = LocalDate.now().year
    val eras = listOf(
        "الكل" to (null to null),
        "آخر سنتين" to ((thisYear - 1) to null),
        "2020+" to (2020 to null),
        "2010–2019" to (2010 to 2019),
        "2000–2009" to (2000 to 2009),
        "التسعينات" to (1990 to 1999),
        "أقدم" to (null to 1989),
    )

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SectionTitle("الفلاتر")

            FilterGroup("النوع") {
                FilterChip(modifier = Modifier.focusFrame(), selected = f.type == MediaType.TV, onClick = { f = f.copy(type = MediaType.TV) }, label = { Text("مسلسلات") })
                FilterChip(modifier = Modifier.focusFrame(), selected = f.type == MediaType.MOVIE, onClick = { f = f.copy(type = MediaType.MOVIE) }, label = { Text("أفلام") })
            }

            FilterGroup("التصنيف (تقدر تختار أكثر من واحد)") {
                Genre.entries.forEach { g ->
                    FilterChip(
                    modifier = Modifier.focusFrame(),
                        selected = g in f.genres,
                        onClick = { f = f.copy(genres = if (g in f.genres) f.genres - g else f.genres + g) },
                        label = { Text(g.label) },
                    )
                }
            }

            FilterGroup("الموضوع (سيارات، سرقة، زومبي…)") {
                Topic.entries.forEach { t ->
                    FilterChip(
                        modifier = Modifier.focusFrame(),
                        selected = t in f.topics,
                        onClick = { f = f.copy(topics = if (t in f.topics) f.topics - t else f.topics + t) },
                        label = { Text(t.label) },
                    )
                }
            }

            if (f.people.isNotEmpty()) {
                FilterGroup("الممثل / المخرج (اضغط للإزالة)") {
                    f.people.forEach { name ->
                        FilterChip(modifier = Modifier.focusFrame(), selected = true, onClick = { f = f.copy(people = f.people - name) }, label = { Text("🎭 $name ✕") })
                    }
                }
            }

            FilterGroup("البلد / اللغة") {
                FilterChip(modifier = Modifier.focusFrame(), selected = f.origin == null, onClick = { f = f.copy(origin = null) }, label = { Text("الكل") })
                Origin.entries.forEach { o ->
                    FilterChip(modifier = Modifier.focusFrame(), selected = f.origin == o, onClick = { f = f.copy(origin = o) }, label = { Text(o.label) })
                }
            }

            FilterGroup("المنصة") {
                FilterChip(modifier = Modifier.focusFrame(), selected = f.services.isEmpty(), onClick = { f = f.copy(services = emptySet()) }, label = { Text("أي منصة") })
                StreamingService.entries.forEach { s ->
                    FilterChip(
                    modifier = Modifier.focusFrame(),
                        selected = s.key in f.services,
                        onClick = { f = f.copy(services = if (s.key in f.services) f.services - s.key else f.services + s.key) },
                        label = { Text(s.label) },
                    )
                }
            }

            FilterGroup("الترتيب") {
                SortMode.entries.forEach { mode ->
                    FilterChip(modifier = Modifier.focusFrame(), selected = f.sort == mode, onClick = { f = f.copy(sort = mode) }, label = { Text(mode.label) })
                }
            }

            FilterGroup("الفترة") {
                eras.forEach { (label, range) ->
                    FilterChip(
                    modifier = Modifier.focusFrame(),
                        selected = f.yearFrom == range.first && f.yearTo == range.second,
                        onClick = { f = f.copy(yearFrom = range.first, yearTo = range.second) },
                        label = { Text(label) },
                    )
                }
            }

            FilterGroup("أقل تقييم") {
                listOf(null, 6, 7, 8).forEach { r ->
                    FilterChip(
                    modifier = Modifier.focusFrame(),
                        selected = f.minRating == r,
                        onClick = { f = f.copy(minRating = r) },
                        label = { Text(r?.let { "$it+" } ?: "الكل") },
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Button(onClick = { onApply(f) }, modifier = Modifier.weight(1f).focusFrame()) { Text("اعرض النتائج") }
                OutlinedButton(modifier = Modifier.focusFrame(), onClick = { onSave(f) }) { Text("★ احفظ") }
                TextButton(modifier = Modifier.focusFrame(), onClick = { f = DiscoverFilter(type = f.type) }) { Text("مسح") }
            }

            if (saved.isNotEmpty()) {
                HorizontalDivider()
                Text("أنماطي المحفوظة", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                saved.forEach { item ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(
                            Modifier.weight(1f).clickable { onApply(item.filter) }.padding(vertical = 6.dp),
                        ) {
                            Text("★ ${item.name}", fontWeight = FontWeight.SemiBold)
                            Text(
                                item.filter.summary().joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        TextButton(modifier = Modifier.focusFrame(), onClick = { onDeleteSaved(item.name) }) {
                            Text("حذف", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FilterGroup(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { content() }
    }
}

@Composable
private fun SaveFilterDialog(suggestedName: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var name by remember { mutableStateOf(suggestedName) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("احفظ النمط") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("بيطلع لك كزر في البحث، تضغطه وتشوف هذا النوع على طول.", style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("اسم النمط") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().tvTextField(), keyboardOptions = tvKeyboard(),
                )
            }
        },
        confirmButton = { TextButton(modifier = Modifier.focusFrame(), enabled = name.isNotBlank(), onClick = { onSave(name.trim()) }) { Text("حفظ") } },
        dismissButton = { TextButton(modifier = Modifier.focusFrame(), onClick = onDismiss) { Text("إلغاء") } },
    )
}

/** A series found in my accounts, with the accounts that have it. */
private data class AccountHit(val item: com.alyoushw.watchhub.data.XtreamItem, val accounts: List<com.alyoushw.watchhub.data.XtreamAccount>)

/** My accounts' series named like [query], minus the ones TMDB's [tmdb] results already show (by id or by name). */
private data class SearchSplit(val keys: Set<String>, val parts: Pair<List<SearchResult>, List<SearchResult>>)

/** A name's comparable forms: Latin and Arabic, without words like «مسلسل» or a part number. */
internal fun exactKeys(name: String): List<String> {
    val X = com.alyoushw.watchhub.data.XtreamApi
    val n = X.normalizeTitle(name)
    val k = listOf(X.coreTitle(n), X.coreTitle(X.arabicTitle(name))).filter { it.length >= 2 }.distinct()
    return k.ifEmpty { listOf(n).filter { it.length >= 2 } }
}

private fun isExact(r: SearchResult, keys: Set<String>) =
    listOfNotNull(r.title, r.name, r.originalTitle, r.originalName).any { n -> exactKeys(n).any { it in keys } }

@Composable
private fun SimilarToggle(count: Int, open: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 8.dp)
            .focusHighlight()
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("نتائج مشابهة", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Box(Modifier.clip(RoundedCornerShape(50)).background(Gold.copy(alpha = 0.18f)).padding(horizontal = 9.dp, vertical = 2.dp)) {
            Text("$count", color = Gold, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
        }
        Box(Modifier.weight(1f))
        Icon(
            if (open) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
            contentDescription = if (open) "إخفاء" else "عرض", tint = Gold, modifier = Modifier.size(26.dp),
        )
    }
}

private suspend fun accountHits(
    container: com.alyoushw.watchhub.AppContainer, accounts: List<com.alyoushw.watchhub.data.XtreamAccount>,
    query: String, tmdb: List<SearchResult>, exact: Set<String>? = null,
): List<AccountHit> {
    val X = com.alyoushw.watchhub.data.XtreamApi
    fun keys(name: String) = exactKeys(name)
    val tmdbIds = tmdb.map { it.id.toString() }.toSet()
    val tmdbWords = tmdb.flatMap { listOfNotNull(it.title, it.name, it.originalTitle, it.originalName) }.flatMap(::keys).map { X.titleWords(it) }
    val found = LinkedHashMap<String, AccountHit>()
    for (acc in accounts) {
        val items = try { container.xtream.searchLocal(com.alyoushw.watchhub.data.XtreamKind.SERIES, query, acc) }
            catch (c: kotlinx.coroutines.CancellationException) { throw c } catch (_: Exception) { continue }
        for (x in items) {
            if (x.tmdb?.trim() in tmdbIds) continue
            val ks = keys(x.name)
            // Exact-name search: only series with the same name («حرب الجزر 2» counts).
            if (exact != null && ks.none { it in exact }) continue
            // One row per work («برنامج حرب الجزر (2026)» = «حرب الجزر»), part 2 keeps its own row; several accounts share one.
            val part = Regex("(^| )(\\d{1,2})(?= |$)").find(X.normalizeTitle(x.name))?.groupValues?.get(2).orEmpty()
            val key = (ks.firstOrNull() ?: X.normalizeTitle(x.name).ifBlank { null } ?: continue) + "#" + part
            // Already in TMDB's results under its own name («انمي الصيدلانية» = «يوميات الصيدلانية»).
            if (ks.any { k -> val w = X.titleWords(k); w.isNotEmpty() && tmdbWords.any { t -> t.containsAll(w) } }) continue
            val old = found[key]
            found[key] = if (old == null) AccountHit(x, listOf(acc)) else if (old.accounts.any { a -> a.id == acc.id }) old else old.copy(accounts = old.accounts + acc)
        }
    }
    return found.values.take(20)
}

@Composable
private fun AccountHitRow(h: AccountHit, all: List<com.alyoushw.watchhub.data.XtreamAccount>, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .focusHighlight(RoundedCornerShape(0.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        coil.compose.AsyncImage(
            model = h.item.image, contentDescription = null, contentScale = androidx.compose.ui.layout.ContentScale.Crop,
            modifier = Modifier.width(56.dp).height(84.dp).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceContainer),
        )
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(h.item.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(listOfNotNull("مسلسل", h.item.year?.takeIf { it.isNotBlank() }).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                h.accounts.take(3).forEach { a ->
                    val label = a.name.ifBlank { "اشتراك ${all.indexOfFirst { it.id == a.id } + 1}" }
                    Text(label, fontSize = 11.sp, color = Gold, maxLines = 1,
                        modifier = Modifier.border(1.dp, Gold.copy(alpha = 0.45f), RoundedCornerShape(50)).padding(horizontal = 8.dp, vertical = 1.dp))
                }
            }
        }
    }
}

@Composable
private fun SearchRow(item: SearchResult, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .focusHighlight(RoundedCornerShape(0.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Poster(item.posterPath, width = 56.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            if (item.type == MediaType.TV) StatusBadge(item.id)
            Text(
                item.displayTitle,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                listOfNotNull(
                    item.type?.label,
                    item.country?.let { c -> countryLabel(c)?.let { "${countryFlag(c).orEmpty()} $it".trim() } },
                    item.year,
                    ratingLabel(item.shownRating),
                ).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (!item.overview.isNullOrBlank()) {
                Text(
                    item.overview,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** «عمليات البحث الأخيرة»: tap one to search it again; long press removes it. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun RecentSearches(onAsk: (String) -> Unit) {
    val settings = appContainer().settings
    val recent by settings.recentSearches.collectAsStateWithLifecycle()
    if (recent.isEmpty()) return
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("عمليات البحث الأخيرة", fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            TextButton(modifier = Modifier.focusFrame(), onClick = settings::clearRecentSearches) { Text("مسح") }
        }
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(recent, key = { it }) { q ->
                AssistChip(
                    modifier = Modifier.focusFrame(),
                    onClick = { onAsk(q) },
                    label = { Text("🕘 $q", maxLines = 1) },
                    trailingIcon = {
                        Text("✕", modifier = Modifier.clickable { settings.removeRecentSearch(q) }.padding(2.dp))
                    },
                )
            }
        }
    }
}
