package com.alyoushw.watchhub.ui

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.alyoushw.watchhub.AppContainer
import com.alyoushw.watchhub.BrowseRequest
import com.alyoushw.watchhub.data.ApiException
import com.alyoushw.watchhub.data.LiveMatch
import com.alyoushw.watchhub.data.MediaType
import com.alyoushw.watchhub.data.RowSource
import com.alyoushw.watchhub.data.ScoresApi
import com.alyoushw.watchhub.data.SearchResponse
import com.alyoushw.watchhub.data.SearchResult
import com.alyoushw.watchhub.data.TmdbApi
import com.alyoushw.watchhub.data.WatchEntry
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.LocalDate
import java.util.Locale

/*
 * The new interface (trial build): Home · Series · Films · Episodes · More, in the spirit of the big streaming apps,
 * where everything links to everything: a genre, a studio, a network, a country or a year opens all its films,
 * series and anime; a match opens its page and the channels carrying it. Title pages, players, sources, IPTV,
 * settings and the match pages are the existing, tested screens.
 */

private enum class NextTab(val route: String, val label: String, val icon: ImageVector) {
    HOME("n-home", "الرئيسية", Icons.Filled.Home),
    SEARCH("search", "بحث", Icons.Filled.Search),
    LIVE("live", "القنوات", WhIcons.LiveTv),
    FAVS("watchlist", "المفضلة", Icons.Filled.Favorite),
    MORE("n-more", "المزيد", Icons.Filled.Menu),
    // not in the bottom bar: reached from the top tabs
    SERIES("n-series", "مسلسلات", WhIcons.Tv),
    MOVIES("n-movies", "أفلام", WhIcons.Movie),
    EPISODES("n-episodes", "الحلقات", WhIcons.CalendarMonth),
}

/** The top tabs of the home area: لك · مسلسلات · أفلام · أنمي · مباريات. */
private val TOP_TABS = listOf("n-home" to "لك", "n-series" to "مسلسلات", "n-movies" to "أفلام", "anime" to "أنمي", "matches" to "مباريات")
private val BOTTOM_TABS get() = NextTab.entries.take(5)

private fun NavHostController.goTab(route: String) = navigate(route) {
    popUpTo(graph.findStartDestination().id)
    launchSingleTop = true
}

private fun NavHostController.openLink(link: ContentLink) = navigate(link.route())

private fun NavHostController.openTitle(item: SearchResult) {
    item.type?.let { openDetail(it, item.id) }
}

@Composable
fun NextRoot(nav: NavHostController = rememberNavController()) {
    val container = appContainer()
    val watchNextRequest by container.watchNextRequest.collectAsStateWithLifecycle()
    LaunchedEffect(watchNextRequest) {
        watchNextRequest?.let { (type, id) -> nav.openDetail(type, id); container.watchNextRequest.value = null }
    }
    val openAdmin by container.openAdmin.collectAsStateWithLifecycle()
    LaunchedEffect(openAdmin) { if (openAdmin) nav.navigate("settings") }
    val openMatchSettings by container.openMatchSettings.collectAsStateWithLifecycle()
    val openEpisode by container.openEpisode.collectAsStateWithLifecycle()
    LaunchedEffect(openEpisode) { openEpisode?.let { k -> container.openEpisode.value = null; nav.navigate("episode/" + Uri.encode(k)) } }
    LaunchedEffect(openMatchSettings) { if (openMatchSettings) nav.navigate("settings") { launchSingleTop = true } }
    PlayerPageHost()
    MatchOverlaysHost()
    PairApprovalDialog()
    CrashNotice()
    UpdateNotice()
    val savedXtream by container.settings.xtreamAccounts.collectAsStateWithLifecycle()
    LaunchedEffect(savedXtream) {
        warmFolderCache(container.xtream, savedXtream.filter { it.isComplete } + com.alyoushw.watchhub.data.FourU.account, this, container.liveFolderCache)
    }
    val backStack by nav.currentBackStackEntryAsState()
    val current = backStack?.destination?.route
    val tv = isTv()
    val rail = tv || isWideShort()
    // Live channels take the whole screen on phones.
    val full = !tv && current == "live"
    Scaffold(
        contentWindowInsets = WindowInsets(0),
        bottomBar = {
            if (!rail && !full) {
                NavigationBar {
                    BOTTOM_TABS.forEach { tab ->
                        NavigationBarItem(
                            selected = current == tab.route,
                            onClick = { nav.goTab(tab.route) },
                            icon = { Icon(tab.icon, contentDescription = null) },
                            label = { Text(tab.label, maxLines = 1, fontSize = 11.sp, fontWeight = if (current == tab.route) FontWeight.Bold else FontWeight.Normal) },
                            alwaysShowLabel = true,
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = Gold, selectedTextColor = Gold, indicatorColor = Gold.copy(alpha = 0.18f),
                                unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant, unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            ),
                        )
                    }
                }
            }
        },
    ) { padding ->
        Row(
            Modifier.fillMaxSize().padding(padding)
                .windowInsetsPadding(WindowInsets.safeDrawing.only(androidx.compose.foundation.layout.WindowInsetsSides.Horizontal)),
        ) {
            if (rail) {
                // TV / car: the tabs in a side rail, plus search, always one press away.
                NavigationRail(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    BOTTOM_TABS.map { Triple(it.route, it.label, it.icon) }.forEach { (route, label, icon) ->
                        NavigationRailItem(
                            modifier = Modifier.focusFrame(),
                            selected = current == route,
                            onClick = { nav.goTab(route) },
                            icon = { Icon(icon, contentDescription = null) },
                            label = { Text(label, maxLines = 1) },
                            colors = NavigationRailItemDefaults.colors(selectedIconColor = Gold, selectedTextColor = Gold, indicatorColor = Gold.copy(alpha = 0.18f)),
                        )
                    }
                }
            }
            Column(Modifier.weight(1f).fillMaxSize()) {
            if (current != null && TOP_TABS.any { it.first == current }) {
                Row(Modifier.fillMaxWidth().then(if (tv) Modifier else Modifier.statusBarsPadding()).padding(start = 16.dp, end = 6.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Watch ", fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
                    Text("Hub", fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, color = Gold)
                }
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(TOP_TABS, key = { it.first }) { (route, label) -> WhChip(label, current == route) { nav.goTab(route) } }
                }
            }
            NavHost(navController = nav, startDestination = NextTab.HOME.route, modifier = Modifier.weight(1f).fillMaxSize()) {
                composable(NextTab.HOME.route) { NextHome(nav) }
                composable(NextTab.SERIES.route) { CatalogScreen(MediaType.TV, nav) }
                composable(NextTab.MOVIES.route) { CatalogScreen(MediaType.MOVIE, nav) }
                composable(NextTab.EPISODES.route) { EpisodesScreen(nav) }
                composable(NextTab.MORE.route) { MoreScreen(nav) }
                composable("anime") { AnimeHub(nav) }
                composable("schedule") { ScheduleScreen(nav) }
                composable("matches") { SportsHub(onOpenMatchSettings = { container.openMatchSettings.value = true }) }
                composable("live") {
                    androidx.activity.compose.BackHandler { nav.popBackStack() }
                    Column(Modifier.fillMaxSize().then(if (tv) Modifier else Modifier.statusBarsPadding())) {
                        XtreamLiveChannels(onOpenSettings = { nav.navigate("settings") })
                    }
                }
                composable("link/{l}", arguments = listOf(navArgument("l") { type = NavType.StringType })) { e ->
                    val link = ContentLink.decode(e.arguments?.getString("l").orEmpty())
                    if (link != null) LinkScreen(link, nav) else MessageBox("تعذّر فتح الصفحة", actionLabel = "رجوع", onAction = { nav.popBackStack() })
                }
                composable("search") {
                    SearchScreen(
                        onOpen = { t, i -> nav.openDetail(t, i) },
                        onOpenSettings = { nav.navigate("settings") },
                        onOpenXtreamSeries = { sid -> nav.navigate("xtream/series/${Uri.encode(sid)}") },
                    )
                }
                composable("watchlist") { WatchlistScreen(onOpen = { t, i -> nav.openDetail(t, i) }) }
                composable("subscriptions") { SubscriptionsScreen() }
                composable("settings") { SettingsScreen(onOpenXtream = { nav.navigate("xtream") }, onOpenHistory = { nav.navigate("watch-history") }, onOpenTitle = { t, i -> nav.openDetail(t, i) }) }
                composable("watch-history") { WatchHistoryScreen(onBack = { nav.popBackStack() }) }
                composable("xtream") {
                    XtreamScreen(onOpenSeries = { id -> nav.navigate("xtream/series/${Uri.encode(id)}") }, onOpenSettings = { nav.navigate("settings") })
                }
                composable("xtream/series/{id}", arguments = listOf(navArgument("id") { type = NavType.StringType })) { e ->
                    XtreamSeriesScreen(seriesId = e.arguments?.getString("id").orEmpty(), onBack = { nav.popBackStack() })
                }
                composable("episode/{key}", arguments = listOf(navArgument("key") { type = NavType.StringType })) { e ->
                    EpisodeScreen(
                        entryKey = e.arguments?.getString("key").orEmpty(),
                        onBack = { nav.popBackStack() },
                        onOpenTitle = { t, i -> nav.openDetail(t, i) },
                        onOpenXtreamSeries = { sid -> nav.navigate("xtream/series/${Uri.encode(sid)}") },
                    )
                }
                composable("browse") { BrowseScreen(onBack = { nav.popBackStack() }, onOpen = { t, i -> nav.openDetail(t, i) }) }
                composable("person/{id}", arguments = listOf(navArgument("id") { type = NavType.IntType })) { e ->
                    PersonScreen(id = e.arguments?.getInt("id") ?: 0, onBack = { nav.popBackStack() }, onOpen = { t, i -> nav.openDetail(t, i) })
                }
                composable("watch-sources/{lookup}", arguments = listOf(navArgument("lookup") { type = NavType.StringType })) { e ->
                    val lookup = runCatching { decodeSourceLookup(e.arguments?.getString("lookup").orEmpty()) }.getOrNull()
                    if (lookup != null) SourceWatchScreen(lookup, onBack = { nav.popBackStack() })
                    else MessageBox("تعذّر فتح مصادر المشاهدة", actionLabel = "رجوع", onAction = { nav.popBackStack() })
                }
                composable("animeify/{lookup}", arguments = listOf(navArgument("lookup") { type = NavType.StringType })) { e ->
                    val lookup = runCatching { decodeAnimeLookup(e.arguments?.getString("lookup").orEmpty()) }.getOrNull()
                    if (lookup != null) AnimeSourcesScreen(lookup, onBack = { nav.popBackStack() })
                    else MessageBox("تعذّر فتح صفحة الأنمي", actionLabel = "رجوع", onAction = { nav.popBackStack() })
                }
                composable(
                    "detail/{type}/{id}",
                    arguments = listOf(navArgument("type") { type = NavType.StringType }, navArgument("id") { type = NavType.IntType }),
                ) { e ->
                    val type = MediaType.fromPath(e.arguments?.getString("type")) ?: MediaType.MOVIE
                    val id = e.arguments?.getInt("id") ?: 0
                    var animeFallback by remember(id) { mutableStateOf(false) }
                    val animeContainer = appContainer()
                    if (type == MediaType.ANIME) LaunchedEffect(id) {
                        val anime = runCatching { animeContainer.jikan.anime(id) }.getOrNull()
                        val hit = anime?.let { a ->
                            findAnimeOnTmdb(animeContainer.api, a.titleEnglish ?: a.title, movie = a.type == "Movie")
                                ?: findAnimeOnTmdb(animeContainer.api, a.title, movie = a.type == "Movie")
                        }
                        if (hit != null) nav.navigate("detail/${(if (anime.type == "Movie") MediaType.MOVIE else MediaType.TV).path}/${hit.id}") {
                            popUpTo("detail/{type}/{id}") { inclusive = true }
                        } else animeFallback = true
                    }
                    if (type == MediaType.ANIME && !animeFallback) {
                        CenteredLoading()
                    } else if (type == MediaType.ANIME) {
                        AnimeDetailScreen(
                            onOpenSources = { l -> nav.navigate(l.route()) },
                            onOpenAnime = { l -> nav.navigate(l.route()) },
                            id = id,
                            onBack = { nav.popBackStack() },
                            onOpen = { t, i -> nav.openDetail(t, i) },
                            onOpenXtreamSeries = { sid -> nav.navigate("xtream/series/${Uri.encode(sid)}") },
                        )
                    } else {
                        DetailScreen(
                            onOpenSources = { l -> nav.navigate(l.route()) },
                            type = type,
                            id = id,
                            onBack = { nav.popBackStack() },
                            onOpen = { t, i -> nav.openDetail(t, i) },
                            onOpenPerson = { p -> nav.navigate("person/$p") },
                            onOpenXtreamSeries = { sid -> nav.navigate("xtream/series/${Uri.encode(sid)}") },
                            onOpenAnime = { l -> nav.navigate(l.route()) },
                            onOpenLink = { nav.openLink(it) },
                        )
                    }
                }
            }
            }
        }
    }
}

// ───────────────────────────── shared pieces ─────────────────────────────

/** Lets a grid's header run edge to edge, past the grid's side padding. */
private fun Modifier.bleed(x: androidx.compose.ui.unit.Dp) = this.layout { m, c ->
    val px = x.roundToPx()
    val w = (c.maxWidth + 2 * px).coerceAtLeast(0)
    val p = m.measure(c.copy(minWidth = w, maxWidth = w))
    layout(c.maxWidth, p.height) { p.place(-px, 0) }
}

@Composable
private fun BackTitle(title: String, onBack: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(modifier = Modifier.focusFrame(), onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع") }
        Text(title, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun PageTitle(title: String, nav: NavHostController) {
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 6.dp, top = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.weight(1f))
        IconButton(modifier = Modifier.focusFrame(), onClick = { nav.navigate("search") }) { Icon(Icons.Filled.Search, contentDescription = "بحث") }
    }
}

/** A round tab / filter button: gold when chosen, framed when the remote is on it. */
@Composable
private fun Pill(text: String, selected: Boolean, onClick: () -> Unit) {
    Text(
        text,
        fontSize = 14.sp,
        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
        color = if (selected) Color(0xFF1C1206) else MaterialTheme.colorScheme.onSurface,
        maxLines = 1,
        modifier = Modifier.focusFrame(CircleShape).clip(CircleShape)
            .background(if (selected) Gold else MaterialTheme.colorScheme.surfaceContainer)
            .clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp),
    )
}

@Composable
private fun PillRow(labels: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        itemsIndexed(labels) { i, label -> Pill(label, i == selected) { onSelect(i) } }
    }
}

/** A list to pick one value from (genre, year, sort): a dialog the remote can walk through. */
@Composable
private fun ChoiceDialog(title: String, options: List<String>, selected: Int, onPick: (Int) -> Unit, onClose: () -> Unit) {
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(title) },
        text = {
            val state = rememberLazyListState(initialFirstVisibleItemIndex = selected.coerceAtLeast(0))
            LazyColumn(Modifier.height(380.dp).tvScrollAssist(state), state = state, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                itemsIndexed(options) { i, o ->
                    Text(
                        (if (i == selected) "✓  " else "") + o,
                        fontWeight = if (i == selected) FontWeight.Bold else FontWeight.Normal,
                        color = if (i == selected) Gold else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.fillMaxWidth().focusFrame(RoundedCornerShape(10.dp)).clip(RoundedCornerShape(10.dp))
                            .clickable { onPick(i); onClose() }.padding(horizontal = 12.dp, vertical = 12.dp),
                    )
                }
            }
        },
        confirmButton = { TextButton(modifier = Modifier.focusFrame(), onClick = onClose) { Text("إغلاق") } },
    )
}

/** One endless list of titles (page after page), kept by the screen's view model so Back returns to the same spot. */
class PagedList(private val scope: kotlinx.coroutines.CoroutineScope, private val fetch: suspend (Int) -> SearchResponse) {
    var items by mutableStateOf<List<SearchResult>>(emptyList())
        private set
    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var total by mutableIntStateOf(0)
        private set
    private var page = 0
    private var pages = 1
    val done: Boolean get() = page >= pages

    fun more() {
        if (loading || done) return
        // Dispatched (not run inline) so starting a list while a screen is drawn never changes state mid-draw.
        scope.launch(kotlinx.coroutines.Dispatchers.Main) {
            loading = true
            error = null
            try {
                val r = fetch(page + 1)
                page = r.page.coerceAtLeast(page + 1)
                pages = r.totalPages.coerceIn(1, 500)
                total = r.totalResults
                items = (items + r.results.filter { it.posterPath != null }).distinctBy { "${it.mediaType}:${it.id}" }
            } catch (e: ApiException) {
                error = e.message
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                error = "تأكد من الإنترنت"
            }
            loading = false
        }
    }
}

class PagedListsViewModel(private val container: AppContainer) : ViewModel() {
    private val lists = HashMap<String, PagedList>()
    fun discover(source: RowSource): PagedList = lists.getOrPut(source.toString()) {
        PagedList(viewModelScope) { p -> container.api.page(source, p) }.also { it.more() }
    }
    fun custom(key: String, fetch: suspend (Int) -> SearchResponse): PagedList = lists.getOrPut(key) {
        PagedList(viewModelScope, fetch).also { it.more() }
    }
}

@Composable
private fun pagedLists(): PagedListsViewModel {
    val container = appContainer()
    return viewModel { PagedListsViewModel(container) }
}

/** A grid of posters that loads more as it nears the end; [header] goes above it (tabs, filters). */
@Composable
private fun PosterGrid(list: PagedList?, onOpen: (SearchResult) -> Unit, empty: String = "ما فيه أعمال هنا", small: Boolean = false, header: LazyGridScope.() -> Unit) {
    val grid = rememberLazyGridState()
    val tv = isTv()
    LaunchedEffect(grid, list) {
        snapshotFlow { grid.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }.distinctUntilChanged()
            .collect { last -> if (list != null && last >= list.items.size - 12) list.more() }
    }
    LazyVerticalGrid(
        columns = GridCells.Adaptive(if (small) (if (tv) 112.dp else 86.dp) else if (tv) 132.dp else 108.dp),
        modifier = Modifier.fillMaxSize().tvScrollAssist(grid),
        state = grid,
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        header()
        if (list != null) {
            if (list.items.isEmpty() && list.loading) items(12) { Skeleton(Modifier.aspectRatio(WhDimens.posterAspect)) }
            if (list.total > 0) item(span = { GridItemSpan(maxLineSpan) }) {
                Text(String.format(Locale.US, "%,d", list.total) + " عمل", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 4.dp))
            }
            itemsIndexed(list.items, key = { _, it -> "${it.mediaType}:${it.id}" }) { _, item ->
                PosterCard(item, width = if (small) (if (tv) 108.dp else 82.dp) else if (tv) 128.dp else 104.dp) { onOpen(item) }
            }
            item(span = { GridItemSpan(maxLineSpan) }) {
                Box(Modifier.fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) {
                    when {
                        list.loading -> CircularProgressIndicator()
                        list.error != null -> TextButton(modifier = Modifier.focusFrame(), onClick = list::more) { Text("${list.error}، اضغط للمحاولة") }
                        list.items.isEmpty() && list.done -> Text(empty, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        list.done -> Text("هذا كل شي ✓", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        else -> TextButton(modifier = Modifier.focusFrame(), onClick = list::more) { Text("حمّل أكثر") }
                    }
                }
            }
        }
    }
}

// ───────────────────────────── home ─────────────────────────────

private data class QuickTile(val label: String, val icon: androidx.compose.ui.graphics.vector.ImageVector, val color: Color, val route: String, val image: String? = null)

private data class HomeRowDef(val title: String, val type: MediaType, val params: Map<String, String>)

private fun homeRows(): List<HomeRowDef> {
    val today = LinkSources.today()
    fun airing(extra: Map<String, String>) = mapOf("air_date.gte" to LinkSources.daysAgo(10), "air_date.lte" to today, "sort_by" to "popularity.desc") + extra
    fun recent(days: Long, extra: Map<String, String>) = mapOf("primary_release_date.gte" to LinkSources.daysAgo(days), "primary_release_date.lte" to today, "sort_by" to "popularity.desc") + extra
    return listOf(
        HomeRowDef("مسلسلات عربية تُعرض الآن", MediaType.TV, airing(mapOf("with_original_language" to "ar"))),
        HomeRowDef("أحدث الأفلام العربية", MediaType.MOVIE, recent(540, mapOf("with_original_language" to "ar"))),
        HomeRowDef("مسلسلات خليجية", MediaType.TV, mapOf("with_origin_country" to "SA|KW|AE|QA|BH|OM", "first_air_date.gte" to LinkSources.daysAgo(730), "first_air_date.lte" to today, "sort_by" to "popularity.desc")),
        HomeRowDef("مسلسلات تركية تُعرض الآن", MediaType.TV, airing(mapOf("with_original_language" to "tr"))),
        HomeRowDef("مسلسلات كورية تُعرض الآن", MediaType.TV, airing(mapOf("with_original_language" to "ko"))),
        HomeRowDef("أحدث الأفلام الأجنبية", MediaType.MOVIE, recent(240, mapOf("with_original_language" to "en"))),
        HomeRowDef("مسلسلات أجنبية تُعرض الآن", MediaType.TV, airing(mapOf("with_original_language" to "en"))),
        HomeRowDef("أنمي يُعرض الآن", MediaType.TV, airing(mapOf("with_original_language" to "ja", "with_genres" to "16"))),
        HomeRowDef("أفلام هندية جديدة", MediaType.MOVIE, recent(365, mapOf("with_original_language" to "hi"))),
    )
}

class NextHomeViewModel(private val container: AppContainer) : ViewModel() {
    var trending by mutableStateOf<List<SearchResult>>(emptyList())
        private set
    var rows by mutableStateOf<List<Pair<String, Pair<RowSource, List<SearchResult>>>>>(emptyList())
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var loading by mutableStateOf(false)
        private set
    private var loadedAt = 0L

    fun load(force: Boolean = false) {
        if (loading || (!force && System.currentTimeMillis() - loadedAt < 30 * 60_000L && rows.isNotEmpty())) return
        viewModelScope.launch {
            loading = true
            error = null
            try {
                coroutineScope {
                    launch {
                        val m = async { runCatching { container.api.trending(MediaType.MOVIE) }.getOrDefault(emptyList()) }
                        val t = async { runCatching { container.api.trending(MediaType.TV) }.getOrDefault(emptyList()) }
                        // Films and series together, the most watched first.
                        trending = (m.await() + t.await()).filter { it.posterPath != null }.sortedByDescending { it.popularity ?: 0.0 }.take(10)
                    }
                    val defs = homeRows()
                    val loaded = defs.map { d ->
                        async {
                            val src = RowSource.Discover(d.type, d.params, streamableOnly = false)
                            val items = runCatching { container.api.page(src, 1).results.filter { it.posterPath != null } }.getOrDefault(emptyList())
                            d.title to (src as RowSource to items)
                        }
                    }.awaitAll()
                    rows = loaded.filter { it.second.second.size >= 3 }
                }
                if (rows.isEmpty() && trending.isEmpty()) error = "تعذّر تحميل المحتوى، تأكد من الإنترنت"
                else loadedAt = System.currentTimeMillis()
            } finally {
                loading = false
            }
        }
    }
}

@Composable
private fun NextHome(nav: NavHostController) {
    val container = appContainer()
    val vm: NextHomeViewModel = viewModel { NextHomeViewModel(container) }
    LaunchedEffect(Unit) { vm.load() }
    val list = rememberLazyListState()
    val xtream by container.settings.xtreamAccounts.collectAsStateWithLifecycle()
    LazyColumn(
        Modifier.fillMaxSize().tvScrollAssist(list),
        state = list,
        contentPadding = PaddingValues(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(22.dp),
    ) {
        item(key = "hero") {
            val header: @Composable () -> Unit = {}
            if (vm.trending.isNotEmpty()) HeroCarousel(items = vm.trending, header = header, onOpen = { nav.openTitle(it) })
            else Column { header(); if (vm.loading) Skeleton(Modifier.fillMaxWidth().height(210.dp).padding(horizontal = WhDimens.gutter)) }
        }
        item(key = "continue") {
            ContinueWatchingRow(
                onOpenSeries = { sid -> nav.navigate("xtream/series/${Uri.encode(sid)}") },
                kinds = setOf(WatchEntry.EPISODE, WatchEntry.MOVIE, WatchEntry.ANIME),
                onOpenTitle = { t, i -> nav.openDetail(t, i) },
                onOpenLive = { nav.navigate("live") },
                onOpenAnime = { nav.navigate(it.animeLookup().route()) },
                onOpenEpisode = { e -> nav.navigate("episode/" + Uri.encode(e.key)) },
            )
        }
        item(key = "matches") { MatchesStrip(nav) }
        item(key = "tiles") {
            var animeBackdrop by remember { mutableStateOf<String?>(null) }
            LaunchedEffect(Unit) {
                animeBackdrop = runCatching {
                    container.api.page(RowSource.Discover(MediaType.TV, mapOf("with_original_language" to "ja", "with_genres" to "16", "sort_by" to "popularity.desc"), false), 1)
                        .results.firstOrNull { it.backdropPath != null }?.backdropPath
                }.getOrNull()?.let { TmdbApi.image(it, "w300") }
            }
            val matchImage = MatchesMemo.list?.firstOrNull { it.homeLogo != null }?.homeLogo
            val tiles = buildList {
                add(QuickTile("الأنمي", WhIcons.Anime, Color.Unspecified, "anime", animeBackdrop))
                add(QuickTile("المباريات", WhIcons.Sports, Color.Unspecified, "matches", matchImage))
                add(QuickTile("القنوات", WhIcons.LiveTv, Color.Unspecified, "live", null))
                if (xtream.any { it.isComplete }) add(QuickTile("حساباتي", WhIcons.Account, Color.Unspecified, "xtream", null))
            }
            LazyRow(contentPadding = PaddingValues(horizontal = WhDimens.gutter), horizontalArrangement = Arrangement.spacedBy(WhDimens.sm)) {
                items(tiles) { t ->
                    val shape = RoundedCornerShape(WhDimens.rTile)
                    Box(Modifier.width(150.dp).height(64.dp).focusFrame(shape).clip(shape).background(MaterialTheme.colorScheme.surfaceContainer).clickable { nav.navigate(t.route) }) {
                        if (t.image != null) coil.compose.AsyncImage(model = t.image, contentDescription = null, contentScale = ContentScale.Crop, alpha = 0.55f, modifier = Modifier.fillMaxSize())
                        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(listOf(Color.Black.copy(alpha = 0.15f), Color.Black.copy(alpha = 0.7f)))))
                        Row(Modifier.fillMaxSize().padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(WhDimens.sm)) {
                            Icon(t.icon, contentDescription = null, tint = Gold, modifier = Modifier.size(WhDimens.iconLg))
                            Text(t.label, fontWeight = FontWeight.Bold, fontSize = 16.sp, color = Color.White)
                        }
                    }
                }
            }
        }
        if (vm.trending.isNotEmpty()) item(key = "top10") {
            TitleRow(title = "الأكثر مشاهدة هذا الأسبوع", items = vm.trending, ranked = true, onOpen = { nav.openTitle(it) })
        }
        item(key = "genres") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionHeader("تصفّح حسب النوع")
                LazyRow(contentPadding = PaddingValues(horizontal = WhDimens.gutter), horizontalArrangement = Arrangement.spacedBy(WhDimens.sm)) {
                    items(Genres.featured) { g -> WhChip(g.label, false) { nav.openLink(ContentLink(ContentLink.GENRE, g.key, g.label)) } }
                }
            }
        }
        items(vm.rows, key = { it.first }) { (title, data) ->
            val (source, items) = data
            TitleRow(
                title = title,
                items = items,
                onSeeAll = { container.browse = BrowseRequest(title, source, false); nav.navigate("browse") },
                onOpen = { nav.openTitle(it) },
            )
        }
        if (vm.loading && vm.rows.isEmpty() && vm.error == null) items(4) { i ->
            Column(verticalArrangement = Arrangement.spacedBy(WhDimens.sm)) {
                Skeleton(Modifier.padding(start = WhDimens.gutter).width(160.dp).height(16.dp), RoundedCornerShape(4.dp))
                PosterRowSkeleton()
            }
        }
        if (vm.error != null && vm.rows.isEmpty()) item(key = "err") {
            StateBox(vm.error.orEmpty(), actionLabel = "حاول مرة ثانية", onAction = { vm.load(true) })
        }
    }
}

/** Today's matches of your leagues and clubs: a tap opens the match page, 📺 the channels carrying it. */
@Composable
private fun MatchesStrip(nav: NavHostController) {
    val container = appContainer()
    val favLeagues by container.settings.matchLeagues.collectAsStateWithLifecycle()
    val favTeams by container.settings.matchTeams.collectAsStateWithLifecycle()
    LaunchedEffect(favLeagues, favTeams) {
        if (favLeagues.isEmpty() && favTeams.isEmpty()) return@LaunchedEffect
        if (MatchesMemo.list.isNullOrEmpty()) {
            runCatching { ScoresApi.fetchMonths(2, ScoresApi.relevant(favLeagues, favTeams)) }.getOrNull()
                ?.takeIf { it.isNotEmpty() }?.let { list -> if (MatchesMemo.list.isNullOrEmpty()) MatchesMemo.list = list.sortedBy { it.startMs } }
        }
    }
    val favIds = remember(favTeams) { favTeams.map { it.substringAfter(':') }.toSet() }
    val today = LocalDate.now()
    val now = System.currentTimeMillis()
    val shown = MatchesMemo.list.orEmpty().filter { m ->
        val mine = m.leagueSlug in favLeagues || m.homeId in favIds || m.awayId in favIds
        val day = java.time.Instant.ofEpochMilli(m.startMs).atZone(java.time.ZoneId.systemDefault()).toLocalDate()
        mine && (m.state == "in" || (day == today && m.startMs > now - 3 * 3600_000L))
    }.sortedWith(compareBy({ if (it.state == "in") 0 else 1 }, { it.startMs })).take(12)
    if (favLeagues.isEmpty() && favTeams.isEmpty()) {
        Row(
            Modifier.padding(horizontal = 16.dp).fillMaxWidth().focusFrame(RoundedCornerShape(14.dp)).clip(RoundedCornerShape(14.dp))
                .background(MaterialTheme.colorScheme.surfaceContainer).clickable { nav.navigate("matches") }.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(WhIcons.Sports, contentDescription = null, tint = Gold, modifier = Modifier.size(WhDimens.iconMd))
            Spacer(Modifier.width(WhDimens.sm))
            Text("اختر دورياتك وفرقك لتظهر مبارياتها هنا", fontSize = 14.sp, modifier = Modifier.weight(1f))
            Icon(WhIcons.ChevronEnd, contentDescription = null, tint = Gold, modifier = Modifier.size(WhDimens.iconMd))
        }
        return
    }
    if (shown.isEmpty()) return
    val ov = container.matchOverlays
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            SectionTitle("مباريات اليوم", Modifier.weight(1f))
            TextButton(modifier = Modifier.focusFrame(), onClick = { nav.navigate("matches") }) { Text("الكل ‹", color = Gold) }
        }
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(shown, key = { it.id }) { m -> MatchCard(m, onOpen = { ov.detailMatch = m }, onChannels = { ov.openMatch = m }) }
        }
    }
}

@Composable
private fun MatchCard(m: LiveMatch, onOpen: () -> Unit, onChannels: () -> Unit) {
    val live = m.state == "in"
    // The whole card opens the match (only the «القنوات» button inside opens the channels).
    Column(
        Modifier.width(214.dp).focusFrame(RoundedCornerShape(16.dp)).clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceContainer)
            .clickable(onClick = onOpen).padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                TeamLogo(m.homeLogo, m.home, 30.dp)
                Text(m.home, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(horizontal = 4.dp)) {
                if (m.state == "pre") Text(clock(m.startMs), fontSize = 13.sp, fontWeight = FontWeight.Bold)
                else Text("${m.homeScore} - ${m.awayScore}", fontSize = 17.sp, fontWeight = FontWeight.ExtraBold)
                if (live) LiveClock(m, Color(0xFFFF5252), 11.sp) else if (m.state == "post") Text("انتهت", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                TeamLogo(m.awayLogo, m.away, 30.dp)
                Text(m.away, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(m.league, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Row(Modifier.focusFrame(CircleShape).clip(CircleShape).clickable(onClick = onChannels).padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                Icon(WhIcons.LiveTv, contentDescription = null, tint = Gold, modifier = Modifier.size(14.dp))
                Text("القنوات", fontSize = 11.sp, color = Gold, fontWeight = FontWeight.Bold)
            }
        }
    }
}

// ───────────────────────────── films / series ─────────────────────────────

private data class Region(val label: String, val params: Map<String, String>)

private fun regions(type: MediaType): List<Region> = buildList {
    add(Region("الكل", emptyMap()))
    add(Region("عربي", mapOf("with_original_language" to "ar")))
    add(Region("خليجي", mapOf("with_origin_country" to "SA|KW|AE|QA|BH|OM")))
    add(Region("مصري", mapOf("with_origin_country" to "EG")))
    add(Region("تركي", mapOf("with_original_language" to "tr")))
    add(Region("كوري", mapOf("with_original_language" to "ko")))
    add(Region(if (type == MediaType.MOVIE) "هوليود" else "أجنبي", mapOf("with_original_language" to "en")))
    add(Region("هندي", mapOf("with_original_language" to "hi")))
    add(Region("ياباني", mapOf("with_original_language" to "ja", "without_genres" to "16")))
    add(Region("صيني", mapOf("with_original_language" to "zh")))
    add(Region("إسباني", mapOf("with_original_language" to "es")))
    add(Region(if (type == MediaType.MOVIE) "أفلام أنمي" else "أنمي", mapOf("with_original_language" to "ja", "with_genres" to "16")))
}

private val SORTS = listOf("الأشهر", "الأحدث", "الأعلى تقييماً")

@Composable
private fun CatalogScreen(type: MediaType, nav: NavHostController) {
    val lists = pagedLists()
    val regionList = remember(type) { regions(type) }
    var region by rememberSaveable { mutableIntStateOf(0) }
    var sort by rememberSaveable { mutableIntStateOf(0) }
    var genre by rememberSaveable { mutableIntStateOf(-1) }
    var year by rememberSaveable { mutableIntStateOf(-1) }
    var dialog by remember { mutableStateOf<String?>(null) }
    val genres = remember(type) { Genres.forType(type) }
    val thisYear = LocalDate.now().year
    val years = remember { (thisYear downTo 1970).toList() }
    val source = remember(region, sort, genre, year) {
        val p = HashMap(regionList[region].params)
        genres.getOrNull(genre)?.let { g ->
            val id = if (type == MediaType.TV) g.tv else g.movie
            p["with_genres"] = listOfNotNull(p["with_genres"], id?.toString()).joinToString(",")
        }
        years.getOrNull(year)?.let { y -> if (type == MediaType.MOVIE) p["primary_release_year"] = "$y" else p["first_air_date_year"] = "$y" }
        RowSource.Discover(type, p + LinkSources.sortParams(type, sort), streamableOnly = false)
    }
    val list = lists.discover(source)
    when (dialog) {
        "sort" -> ChoiceDialog("الترتيب", SORTS, sort, { sort = it }) { dialog = null }
        "genre" -> ChoiceDialog("النوع", listOf("كل الأنواع") + genres.map { it.label }, genre + 1, { genre = it - 1 }) { dialog = null }
        "year" -> ChoiceDialog("السنة", listOf("كل السنوات") + years.map { "$it" }, year + 1, { year = it - 1 }) { dialog = null }
    }
    PosterGrid(list, onOpen = { nav.openTitle(it) }) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.bleed(12.dp)) {
                PillRow(regionList.map { it.label }, region) { region = it }
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item { WhChip(SORTS[sort], sort != 0, icon = WhIcons.Sort) { dialog = "sort" } }
                    item { WhChip(genres.getOrNull(genre)?.label ?: "النوع", genre >= 0, icon = WhIcons.Tune) { dialog = "genre" } }
                    item { WhChip(years.getOrNull(year)?.toString() ?: "السنة", year >= 0, icon = WhIcons.CalendarMonth) { dialog = "year" } }
                    if (genre >= 0 || year >= 0 || sort != 0) item { WhChip("مسح الفلاتر", false, icon = Icons.Filled.Clear) { genre = -1; year = -1; sort = 0 } }
                }
            }
        }
    }
}

// ───────────────────────────── episodes ─────────────────────────────

@Composable
private fun EpisodesScreen(nav: NavHostController) {
    val container = appContainer()
    val lists = pagedLists()
    val tabs = remember {
        listOf(
            "عربية" to mapOf("with_original_language" to "ar"),
            "خليجية" to mapOf("with_origin_country" to "SA|KW|AE|QA|BH|OM"),
            "تركية" to mapOf("with_original_language" to "tr"),
            "كورية" to mapOf("with_original_language" to "ko"),
            "أجنبية" to mapOf("with_original_language" to "en"),
            "أنمي" to mapOf("with_original_language" to "ja", "with_genres" to "16"),
            "الكل" to emptyMap(),
        )
    }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val anime = tabs[tab].first == "أنمي"
    val today = LinkSources.today()
    val source = remember(tab) {
        RowSource.Discover(MediaType.TV, tabs[tab].second + mapOf("air_date.gte" to LinkSources.daysAgo(1), "air_date.lte" to today, "sort_by" to "popularity.desc"), streamableOnly = false)
    }
    val animeUpdates: AnimeUpdatesViewModel = viewModel { AnimeUpdatesViewModel(container.animeify, container.api) }
    LaunchedEffect(anime) { if (anime) animeUpdates.refresh() }
    PosterGrid(lists.discover(source), onOpen = { nav.openTitle(it) }, empty = "ما نزلت حلقات اليوم في هذا القسم") {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.bleed(12.dp)) {
                PageTitle("الحلقات", nav)
                Text("مسلسلات نزلت لها حلقة اليوم أو أمس", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp))
                PillRow(tabs.map { it.first }, tab) { tab = it }
                if (anime) {
                    AnimeUpdatesRow(animeUpdates, false, onOpen = { nav.navigate(it.route()) }, onOpenDetails = { t, i -> nav.openDetail(t, i) })
                    WhChip("جدول الأنمي الأسبوعي", false, icon = WhIcons.CalendarMonth) { nav.navigate("schedule") }
                }
            }
        }
    }
}

// ───────────────────────────── linked page ─────────────────────────────

@Composable
private fun LinkScreen(link: ContentLink, nav: NavHostController) {
    val container = appContainer()
    val lists = pagedLists()
    var tabs by remember(link) { mutableStateOf<List<LinkTab>?>(null) }
    LaunchedEffect(link) { if (link.kind != ContentLink.COLLECTION) tabs = LinkSources.tabs(container.api, link) }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var sort by rememberSaveable { mutableIntStateOf(0) }
    val list: PagedList? = if (link.kind == ContentLink.COLLECTION) {
        lists.custom("collection:${link.id}") { _ ->
            val c = container.api.collection(link.id.toInt())
            SearchResponse(results = c.parts, page = 1, totalPages = 1, totalResults = c.parts.size)
        }
    } else tabs?.getOrNull(tab)?.let { lists.discover(LinkSources.source(it, sort)) }
    val title = when (link.kind) {
        else -> link.title
    }
    Column(Modifier.fillMaxSize()) {
        BackTitle(title) { nav.popBackStack() }
        when {
            link.kind != ContentLink.COLLECTION && tabs == null -> CenteredLoading()
            link.kind != ContentLink.COLLECTION && tabs.isNullOrEmpty() -> MessageBox("ما فيه أعمال مرتبطة")
            else -> PosterGrid(list, onOpen = { nav.openTitle(it) }) {
                if (link.kind != ContentLink.COLLECTION) item(span = { GridItemSpan(maxLineSpan) }) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.bleed(12.dp)) {
                        val t = tabs.orEmpty()
                        if (t.size > 1) PillRow(t.map { it.label }, tab.coerceIn(0, t.lastIndex)) { tab = it }
                        PillRow(SORTS, sort) { sort = it }
                    }
                }
            }
        }
    }
}

// ───────────────────────────── anime ─────────────────────────────

private val ANIME_STUDIOS = listOf(
    "Toei Animation", "MAPPA", "Madhouse", "Bones", "Wit Studio", "ufotable", "Kyoto Animation",
    "A-1 Pictures", "Sunrise", "Production I.G", "CloverWorks", "Studio Ghibli", "Studio Pierrot", "TMS Entertainment",
)

class AnimeHubViewModel(private val container: AppContainer) : ViewModel() {
    var studios by mutableStateOf<List<com.alyoushw.watchhub.data.CompanyDto>>(emptyList())
        private set
    var rows by mutableStateOf<List<Pair<String, Pair<RowSource?, List<SearchResult>>>>>(emptyList())
        private set
    private var started = false

    private val parts = java.util.concurrent.ConcurrentHashMap<Int, Pair<String, Pair<RowSource?, List<SearchResult>>>>()
    private val studioParts = java.util.concurrent.ConcurrentHashMap<Int, com.alyoushw.watchhub.data.CompanyDto>()

    /** Everything is asked at the same time and each row / studio appears the moment it arrives (nothing waits for the slowest one). */
    fun load() {
        if (started) return
        started = true
        val anime = mapOf("with_original_language" to "ja", "with_genres" to "16")
        val defs = listOf(
            "أنمي رائج" to RowSource.Discover(MediaType.TV, anime + ("sort_by" to "popularity.desc"), false),
            "أفلام أنمي" to RowSource.Discover(MediaType.MOVIE, anime + ("sort_by" to "popularity.desc"), false),
            "الأعلى تقييماً" to RowSource.Discover(MediaType.TV, anime + mapOf("sort_by" to "vote_average.desc", "vote_count.gte" to "300"), false),
        )
        fun publish() { rows = parts.entries.sortedBy { it.key }.map { it.value }.filter { it.second.second.isNotEmpty() } }
        viewModelScope.launch {
            launch {
                val r = runCatching { container.jikan.seasonNow().map { it.toSearchResult() } }.getOrDefault(emptyList())
                parts[0] = "موسم الأنمي الحالي" to (null as RowSource? to r); publish()
            }
            defs.forEachIndexed { i, (t, src) ->
                launch {
                    val r = runCatching { container.api.page(src, 1).results.filter { it.posterPath != null } }.getOrDefault(emptyList())
                    parts[i + 1] = t to (src as RowSource? to r); publish()
                }
            }
            ANIME_STUDIOS.forEachIndexed { i, n ->
                launch {
                    runCatching { container.api.findCompany(n) }.getOrNull()?.let { studioParts[i] = it; studios = studioParts.entries.sortedBy { e -> e.key }.map { e -> e.value } }
                }
            }
        }
    }
}

private val ANIME_SORTS = listOf("الأشهر", "يُعرض الآن", "الأحدث", "الأعلى تقييماً")
private val ANIME_STATUS = listOf("الكل", "مستمر", "منتهي")
private val ANIME_SEASONS = listOf("كل المواسم", "شتاء", "ربيع", "صيف", "خريف")
private val ANIME_GENRE_KEYS = listOf("action", "adventure", "comedy", "drama", "romance", "fantasy", "scifi", "mystery", "horror", "crime")

/**
 * The anime tab as designed: a banner with a well-known anime and «مسلسلات | أفلام» in it, then filter pills
 * («مختار لك» first, then sort, status, genre, year, season). A pill filters this same grid in place; nothing opens a new page.
 */
@Composable
private fun AnimeHub(nav: NavHostController) {
    val container = appContainer()
    val lists = pagedLists()
    var movies by rememberSaveable { mutableStateOf(false) }
    var sort by rememberSaveable { mutableIntStateOf(0) }
    var status by rememberSaveable { mutableIntStateOf(0) }
    var genre by rememberSaveable { mutableStateOf<String?>(null) }
    var year by rememberSaveable { mutableStateOf<Int?>(null) }
    var season by rememberSaveable { mutableIntStateOf(0) }
    var forYou by rememberSaveable { mutableStateOf(true) }
    var dialog by remember { mutableStateOf<String?>(null) }
    var hero by remember { mutableStateOf<SearchResult?>(null) }
    val type = if (movies) MediaType.MOVIE else MediaType.TV
    LaunchedEffect(Unit) {
        hero = runCatching {
            container.api.page(RowSource.Discover(MediaType.TV, mapOf("with_original_language" to "ja", "with_genres" to "16", "sort_by" to "popularity.desc", "vote_count.gte" to "500"), false), 1)
                .results.firstOrNull { it.backdropPath != null }
        }.getOrNull()
    }
    val filtered = sort != 0 || status != 0 || genre != null || year != null || season != 0
    val showForYou = forYou && !filtered
    val today = LocalDate.now()
    val params = buildMap {
        put("with_original_language", "ja")
        val g = genre?.let { Genres.byKey(it) }?.let { if (movies) it.movie else it.tv }
        put("with_genres", listOfNotNull("16", g?.toString()).joinToString(","))
        put("sort_by", when (sort) {
            2 -> if (movies) "primary_release_date.desc" else "first_air_date.desc"
            3 -> "vote_average.desc"
            else -> "popularity.desc"
        })
        if (sort == 3) put("vote_count.gte", "200")
        if (sort == 2) put(if (movies) "primary_release_date.lte" else "first_air_date.lte", today.toString())
        if (sort == 1) {
            if (movies) { put("primary_release_date.gte", today.minusDays(45).toString()); put("primary_release_date.lte", today.toString()) }
            else { put("air_date.gte", today.minusDays(10).toString()); put("air_date.lte", today.toString()) }
        }
        if (!movies && status != 0) put("with_status", if (status == 1) "0" else "3")
        val y = year ?: if (season != 0) today.year else null
        if (season != 0 && y != null) {
            val from = java.time.LocalDate.of(y, (season - 1) * 3 + 1, 1)
            val to = from.plusMonths(3).minusDays(1)
            put(if (movies) "primary_release_date.gte" else "first_air_date.gte", from.toString())
            put(if (movies) "primary_release_date.lte" else "first_air_date.lte", to.toString())
        } else if (y != null) put(if (movies) "primary_release_year" else "first_air_date_year", y.toString())
    }
    val list = if (showForYou) lists.custom("anime-foryou-$movies") { page ->
        // «مختار لك»: the anime your taste suggests (from what you watched), then more anime in your favourite anime genre.
        if (container.recommender.picks.value == null) runCatching { container.recommender.refresh() }
        val picks = container.recommender.picks.value.orEmpty().map { it.item }.filter { r ->
            16 in r.genreIds && r.originalLanguage == "ja" && (if (movies) r.title != null || r.mediaType == "movie" else r.name != null || r.mediaType == "tv")
        }
        val top = picks.flatMap { it.genreIds }.filter { it != 16 }.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key
        val more = container.api.page(RowSource.Discover(type, mapOf("with_original_language" to "ja", "with_genres" to listOfNotNull("16", top?.toString()).joinToString(","), "sort_by" to "popularity.desc"), false), page)
        SearchResponse(results = (if (page == 1) picks else emptyList()) + more.results, page = page, totalPages = more.totalPages, totalResults = more.totalResults + if (page == 1) picks.size else 0)
    } else lists.discover(RowSource.Discover(type, params, false))

    fun clearFilters() { sort = 0; status = 0; genre = null; year = null; season = 0 }
    val genreDefs = ANIME_GENRE_KEYS.mapNotNull { Genres.byKey(it) }.filter { (if (movies) it.movie else it.tv) != null }
    val years = (today.year downTo 1980).toList()
    // As in the approved design: the pill opens a small sheet from the bottom with the options as chips.
    when (dialog) {
        "sort" -> FilterSheet("الترتيب", ANIME_SORTS, sort, { sort = it; forYou = false }) { dialog = null }
        "status" -> FilterSheet("الحالة", ANIME_STATUS, status, { status = it; forYou = false }) { dialog = null }
        "genre" -> FilterSheet("النوع", listOf("الكل") + genreDefs.map { it.label }, genreDefs.indexOfFirst { it.key == genre } + 1,
            { i -> genre = if (i == 0) null else genreDefs[i - 1].key; forYou = false }) { dialog = null }
        "year" -> FilterSheet("السنة", listOf("كل السنوات") + years.map { "$it" }, year?.let { years.indexOf(it) + 1 } ?: 0,
            { i -> year = if (i == 0) null else years[i - 1]; forYou = false }) { dialog = null }
        "season" -> FilterSheet("الموسم", ANIME_SEASONS, season, { season = it; forYou = false }) { dialog = null }
    }
    PosterGrid(list, onOpen = { nav.openTitle(it) }, empty = "ما فيه أنمي بهذي الفلاتر", small = true) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column(Modifier.bleed(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                AnimeBanner(hero, movies) { movies = it }
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item { FilterPill("مختار لك", null, showForYou, accent = true) { forYou = true; clearFilters() } }
                    item { FilterPill("الترتيب", ANIME_SORTS[sort].takeIf { sort != 0 }, false) { dialog = "sort" } }
                    if (!movies) item { FilterPill("الحالة", ANIME_STATUS[status].takeIf { status != 0 }, false) { dialog = "status" } }
                    item { FilterPill("النوع", genre?.let { Genres.byKey(it)?.label }, false) { dialog = "genre" } }
                    item { FilterPill("السنة", year?.toString(), false) { dialog = "year" } }
                    item { FilterPill("الموسم", ANIME_SEASONS[season].takeIf { season != 0 }, false) { dialog = "season" } }
                    item { FilterPill("الجدول الأسبوعي", null, false, arrow = false) { nav.navigate("schedule") } }
                }
                Text(
                    if (showForYou) "مختار لك حسب ذوقك" else listOfNotNull(
                        ANIME_SORTS[sort], genre?.let { Genres.byKey(it)?.label }, ANIME_STATUS[status].takeIf { status != 0 },
                        ANIME_SEASONS[season].takeIf { season != 0 }, year?.toString(),
                    ).joinToString(" · "),
                    fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp),
                )
            }
        }
    }
}

/** The anime banner: a well-known anime's picture, the section's name, and «مسلسلات | أفلام» at its bottom centre. */
@Composable
private fun AnimeBanner(hero: SearchResult?, movies: Boolean, onMovies: (Boolean) -> Unit) {
    val shape = RoundedCornerShape(20.dp)
    Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(if (isTv()) 210.dp else 180.dp).clip(shape).background(MaterialTheme.colorScheme.surfaceContainer)) {
        TmdbApi.image(hero?.backdropPath, "w780")?.let { coil.compose.AsyncImage(model = it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.15f), Color.Black.copy(alpha = 0.55f), Color(0xF00E0D0B)))))
        Column(Modifier.align(Alignment.TopStart).padding(16.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("الأنمي", fontSize = 21.sp, fontWeight = FontWeight.ExtraBold, color = Color.White)
            hero?.let { Text("${it.displayTitle} · الأكثر مشاهدة", fontSize = 12.sp, color = Color.White.copy(alpha = 0.85f), maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
        Row(
            Modifier.align(Alignment.BottomCenter).padding(bottom = 14.dp).clip(RoundedCornerShape(22.dp))
                .background(Color(0xCC14120F)).border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(22.dp)).padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            listOf(false to "مسلسلات", true to "أفلام").forEach { (m, label) ->
                val on = m == movies
                val bg by androidx.compose.animation.animateColorAsState(if (on) Gold else Color.Transparent, label = "segBg")
                Box(
                    Modifier.height(38.dp).focusFrame(RoundedCornerShape(18.dp)).clip(RoundedCornerShape(18.dp)).background(bg)
                        .clickable { onMovies(m) }.padding(horizontal = 26.dp),
                    contentAlignment = Alignment.Center,
                ) { Text(label, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = if (on) Color(0xFF1C1206) else Color.White) }
            }
        }
    }
}

/** The options of one filter, as chips in a sheet from the bottom (the remote walks through them); picking one closes it. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun FilterSheet(title: String, options: List<String>, selected: Int, onPick: (Int) -> Unit, onClose: () -> Unit) {
    androidx.compose.material3.ModalBottomSheet(onDismissRequest = onClose, containerColor = Color(0xFF1D1A17)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(title, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            androidx.compose.foundation.layout.FlowRow(
                Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                options.forEachIndexed { i, o ->
                    val on = i == selected
                    val shape = RoundedCornerShape(18.dp)
                    Text(o, fontSize = 13.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal, color = if (on) Gold else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.focusFrame(shape).clip(shape).background(Color(0xFF221F1B))
                            .border(1.dp, if (on) Gold else Color(0xFF2C2823), shape).clickable { onPick(i); onClose() }
                            .padding(horizontal = 14.dp, vertical = 8.dp))
                }
            }
        }
    }
}

/** A filter pill: «النوع ▾», or its chosen value in gold («أكشن ▾»); [accent] marks «مختار لك» when it is on. */
@Composable
private fun FilterPill(label: String, value: String?, selected: Boolean, accent: Boolean = false, arrow: Boolean = true, onClick: () -> Unit) {
    val shape = RoundedCornerShape(22.dp)
    val on = selected || value != null
    Row(
        Modifier.height(40.dp).focusFrame(shape).clip(shape)
            .background(if (selected && accent) Gold else MaterialTheme.colorScheme.surfaceContainer)
            .border(1.5.dp, if (value != null) Gold else if (selected && accent) Gold else MaterialTheme.colorScheme.outlineVariant, shape)
            .clickable(onClick = onClick).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(value ?: label, fontSize = 13.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium,
            color = when { selected && accent -> Color(0xFF1C1206); value != null -> Gold; else -> MaterialTheme.colorScheme.onSurface })
        if (arrow) Text("▾", fontSize = 11.sp, color = if (selected && accent) Color(0xFF1C1206) else MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private val DAYS = listOf(
    DayOfWeek.SATURDAY to "السبت", DayOfWeek.SUNDAY to "الأحد", DayOfWeek.MONDAY to "الاثنين", DayOfWeek.TUESDAY to "الثلاثاء",
    DayOfWeek.WEDNESDAY to "الأربعاء", DayOfWeek.THURSDAY to "الخميس", DayOfWeek.FRIDAY to "الجمعة",
)

@Composable
private fun ScheduleScreen(nav: NavHostController) {
    val container = appContainer()
    val lists = pagedLists()
    val todayIndex = DAYS.indexOfFirst { it.first == LocalDate.now().dayOfWeek }.coerceAtLeast(0)
    var day by rememberSaveable { mutableIntStateOf(todayIndex) }
    val dayName = DAYS[day].first.name.lowercase(Locale.US)
    val list = lists.custom("schedule:$dayName") { _ ->
        val r = container.jikan.schedule(dayName).map { it.toSearchResult() }
        SearchResponse(results = r, page = 1, totalPages = 1, totalResults = r.size)
    }
    Column(Modifier.fillMaxSize()) {
        BackTitle("جدول الأنمي الأسبوعي") { nav.popBackStack() }
        PosterGrid(list, onOpen = { nav.openTitle(it) }, empty = "ما فيه أنمي معروض في هذا اليوم") {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.bleed(12.dp)) {
                    PillRow(DAYS.map { it.second }, day) { day = it }
                    Text("حسب أيام العرض في اليابان", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp))
                }
            }
        }
    }
}

// ───────────────────────────── more ─────────────────────────────

private data class MoreTile(val icon: androidx.compose.ui.graphics.vector.ImageVector, val label: String, val route: String)

@Composable
private fun MoreScreen(nav: NavHostController) {
    val container = appContainer()
    val xtream by container.settings.xtreamAccounts.collectAsStateWithLifecycle()
    val subscriptions by container.settings.subscriptionsTab.collectAsStateWithLifecycle()
    val tiles = buildList {
        add(MoreTile(WhIcons.Sports, "المباريات", "matches"))
        add(MoreTile(WhIcons.LiveTv, "القنوات المباشرة", "live"))
        add(MoreTile(WhIcons.Anime, "الأنمي", "anime"))
        add(MoreTile(WhIcons.CalendarMonth, "جدول الأنمي", "schedule"))
        if (xtream.any { it.isComplete }) add(MoreTile(WhIcons.Account, "حسابات IPTV", "xtream"))
        add(MoreTile(Icons.Filled.Search, "البحث", "search"))
        add(MoreTile(Icons.Filled.Favorite, "المفضلة", "watchlist"))
        add(MoreTile(WhIcons.Schedule, "سجل المشاهدة", "watch-history"))
        if (subscriptions) add(MoreTile(WhIcons.Account, "اشتراكاتي", "subscriptions"))
        add(MoreTile(Icons.Filled.Settings, "الإعدادات", "settings"))
    }
    val grid = rememberLazyGridState()
    LazyVerticalGrid(
        columns = GridCells.Adaptive(if (isTv()) 170.dp else 104.dp),
        modifier = Modifier.fillMaxSize().tvScrollAssist(grid),
        state = grid,
        contentPadding = PaddingValues(16.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) { Text("المزيد", fontSize = 24.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.padding(bottom = 6.dp)) }
        items(tiles.size) { i ->
            val t = tiles[i]
            Column(
                Modifier.height(96.dp).focusFrame(RoundedCornerShape(WhDimens.rTile)).clip(RoundedCornerShape(WhDimens.rTile))
                    .background(MaterialTheme.colorScheme.surfaceContainer).clickable { nav.navigate(t.route) }.padding(WhDimens.sm),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Icon(t.icon, contentDescription = null, tint = Gold, modifier = Modifier.size(WhDimens.iconLg))
                Text(t.label, fontSize = 13.sp, textAlign = TextAlign.Center, maxLines = 2, modifier = Modifier.padding(top = WhDimens.sm))
            }
        }
    }
}
