package com.alyoushw.watchhub.ui

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.ui.focus.focusRequester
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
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
import com.alyoushw.watchhub.data.displayName
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.sync.withLock
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.runtime.rememberCoroutineScope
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

/** The pages the TV waiting screen may cover (they play nothing). */
private val SaverPages = setOf("n-home", "n-series", "n-movies", "n-episodes", "n-more", "watchlist", "anime", "schedule", "matches", "watch-history")

private enum class NextTab(val route: String, val label: String, val icon: ImageVector) {
    HOME("n-home", "الرئيسية", Icons.Filled.Home),
    SEARCH("search", "بحث", Icons.Filled.Search),
    LIVE("live", "القنوات", WhIcons.LiveTv),
    // in the bottom bar only when switched on (Settings › IPTV › «قنواتي»)
    MYCH("my-channels", "قنواتي", Icons.Filled.Star),
    FAVS("watchlist", "المفضلة", Icons.Filled.Favorite),
    MORE("n-more", "المزيد", Icons.Filled.Menu),
    // not in the bottom bar: reached from the top tabs (Kora: a tab of its own only when switched on in settings)
    KORA("kora", "كوره", com.alyoushw.watchhub.player.PlayerIcons.Football),
    SERIES("n-series", "مسلسلات", WhIcons.Tv),
    MOVIES("n-movies", "أفلام", WhIcons.Movie),
    EPISODES("n-episodes", "الحلقات", WhIcons.CalendarMonth),
    // in the bottom bar only when switched on (Settings › يوتيوب واشتراكاتي)
    YOUTUBE("youtube", "يوتيوب", com.alyoushw.watchhub.player.PlayerIcons.YouTube),
}

/** The top tabs of the home area: لك · مسلسلات · أفلام · أنمي · مباريات. */
private val TOP_TABS = listOf("n-home" to "لك", "n-series" to "مسلسلات", "n-movies" to "أفلام", "anime" to "أنمي", "matches" to "مباريات")
private fun bottomTabs(kora: Boolean, youtube: Boolean, mine: Boolean = false): List<NextTab> =
    listOf(NextTab.HOME, NextTab.SEARCH, NextTab.LIVE, NextTab.FAVS, NextTab.MORE).toMutableList().also {
        if (mine) it.add(it.indexOf(NextTab.LIVE) + 1, NextTab.MYCH)
        if (kora) it.add(it.indexOf(NextTab.FAVS), NextTab.KORA)
        if (youtube) it.add(it.indexOf(NextTab.MORE), NextTab.YOUTUBE)
    }

private fun NavHostController.goTab(route: String) = navigate(route) {
    popUpTo(graph.findStartDestination().id)
    launchSingleTop = true
}

private fun NavHostController.openLink(link: ContentLink) = navigate(link.route())

/** A genre from an anime's page filters the anime tab; any other link opens its own page. */
private fun NavHostController.openLinkFrom(container: AppContainer, link: ContentLink) {
    if (link.kind == ContentLink.GENRE && link.preferAnime) { container.animeGenreRequest.value = link.id; goTab("anime") } else openLink(link)
}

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
    DownloadsBadge()
    PairApprovalDialog()
    ReloginApprovalDialog()
    CrashNotice()
    UpdateNotice()
    val savedXtream by container.settings.xtreamAccounts.collectAsStateWithLifecycle()
    LaunchedEffect(savedXtream) {
        warmFolderCache(container.xtream, savedXtream.filter { it.isComplete }, this, container.liveFolderCache)
    }
    val backStack by nav.currentBackStackEntryAsState()
    val current = backStack?.destination?.route
    val koraTab by container.settings.koraTab.collectAsStateWithLifecycle()
    val youtubeTab by container.settings.youtubeEnabled.collectAsStateWithLifecycle()
    val myTab by container.settings.myChannelsTab.collectAsStateWithLifecycle()
    val tabsList = remember(koraTab, youtubeTab, myTab) { bottomTabs(koraTab, youtubeTab, myTab) }
    val tv = isTv()
    val rail = tv || isWideShort()
    // TV waiting screen: only over the browsing pages, never over a channel, a match site or a player.
    val pageInfo by com.alyoushw.watchhub.data.PlayerInfo.open.collectAsStateWithLifecycle()
    // Live channels take the whole screen on phones.
    val full = !tv && current == "live"
    Scaffold(
        contentWindowInsets = WindowInsets(0),
        bottomBar = {
            if (!rail && !full) {
                NavigationBar {
                    tabsList.forEach { tab ->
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
                    tabsList.map { Triple(it.route, it.label, it.icon) }.forEach { (route, label, icon) ->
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
            val pinHash by container.cloud.pinHash.collectAsStateWithLifecycle()
            val pinOk by container.cloud.pinVerified.collectAsStateWithLifecycle()
            val scope0 = androidx.compose.runtime.rememberCoroutineScope()
            val ctx0 = androidx.compose.ui.platform.LocalContext.current
            if (pinHash != null && !pinOk) {
                // This account has a PIN and it was not typed on this device yet: wrong or cancel goes back to the guest account.
                PinDialog(title = "هذا الحساب محمي بالرقم السري", check = { container.cloud.checkPin(it) },
                    onForgot = { scope0.launch { val r = runCatching { container.cloud.forgotPin() }; android.widget.Toast.makeText(ctx0, if (r.isSuccess) "أرسلنا طلبك للمدير، بيوصلك الرقم" else "ما وصل الطلب، جرّب بعدين", android.widget.Toast.LENGTH_LONG).show() } },
                    onDone = { ok -> if (ok) container.cloud.markPinVerified() else scope0.launch { container.cloud.cancelPinEntry() } })
            }
            Column(Modifier.weight(1f).fillMaxSize()) {
            if (current != null && TOP_TABS.any { it.first == current }) {
                Row(Modifier.fillMaxWidth().then(if (tv) Modifier else Modifier.statusBarsPadding()).padding(start = 16.dp, end = 6.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    // One line of text: in the Arabic (right-to-left) layout two separate words were laid out as «Hub Watch».
                    Text(androidx.compose.ui.text.buildAnnotatedString {
                        append("Watch ")
                        pushStyle(androidx.compose.ui.text.SpanStyle(color = Gold)); append("Hub"); pop()
                    }, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1)
                    androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))
                    AccountBubble(container.cloud, onSettings = { nav.navigate("settings") })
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
                composable(NextTab.KORA.route) {
                    val st = container.settings
                    val koraUrl by st.koraUrl.collectAsStateWithLifecycle()
                    val vipUser by st.koraVipUser.collectAsStateWithLifecycle()
                    val vipPass by st.koraVipPass.collectAsStateWithLifecycle()
                    val resolved = koraUrl.ifBlank { KORA_HOME }
                    val autoLogin = if (resolved == KORA_VIP && vipUser.isNotBlank()) vipUser to vipPass else null
                    KoraScreen(homeUrl = resolved, kora = true, autoLogin = autoLogin, onBack = { nav.goTab(NextTab.HOME.route) })
                }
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
                        onOpenAccountSeries = { sid, acc -> nav.navigate("xtream/series/${Uri.encode(sid)}?acc=${Uri.encode(acc)}") },
                    )
                }
                composable("watchlist") { WatchlistScreen(onOpen = { t, i -> nav.openDetail(t, i) }) }
                composable("subscriptions") { SubscriptionsScreen() }
                composable(NextTab.YOUTUBE.route) { YouTubeLauncher() }
                composable(NextTab.MYCH.route) {
                    Column(Modifier.fillMaxSize().then(if (tv) Modifier else Modifier.statusBarsPadding())) { MyChannelsScreen() }
                }
                composable("devices") { DevicesScreen() }
                composable("mirror") { MirrorScreen() }
                composable("settings") { SettingsScreen(onOpenXtream = { nav.navigate("xtream") }, onOpenHistory = { nav.navigate("watch-history") }, onOpenTitle = { t, i -> nav.openDetail(t, i) }) }
                composable("watch-history") { WatchHistoryScreen(onBack = { nav.popBackStack() }) }
                composable("xtream") {
                    XtreamScreen(onOpenSeries = { id -> nav.navigate("xtream/series/${Uri.encode(id)}") }, onOpenSettings = { nav.navigate("settings") })
                }
                composable("xtream/series/{id}?raw={raw}&acc={acc}", arguments = listOf(navArgument("id") { type = NavType.StringType },
                    navArgument("raw") { type = NavType.BoolType; defaultValue = false },
                    navArgument("acc") { type = NavType.StringType; nullable = true; defaultValue = null })) { e ->
                    // The new title page; the old IPTV page only as a fallback (or from the new page's own account button).
                    XtreamSeriesEntry(seriesId = e.arguments?.getString("id").orEmpty(), raw = e.arguments?.getBoolean("raw") == true,
                        onBack = { nav.popBackStack() },
                        onOpenDetail = { tmdb -> nav.navigate("detail/${MediaType.TV.path}/$tmdb") { popUpTo("xtream/series/{id}?raw={raw}&acc={acc}") { inclusive = true } } },
                        accountId = e.arguments?.getString("acc"))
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
                            onOpenXtreamSeries = { sid -> nav.navigate("xtream/series/${Uri.encode(sid)}?raw=true") },
                        )
                    } else {
                        DetailScreen(
                            onOpenSources = { l -> nav.navigate(l.route()) },
                            type = type,
                            id = id,
                            onBack = { nav.popBackStack() },
                            onOpen = { t, i -> nav.openDetail(t, i) },
                            onOpenPerson = { p -> nav.navigate("person/$p") },
                            onOpenXtreamSeries = { sid -> nav.navigate("xtream/series/${Uri.encode(sid)}?raw=true") },
                            onOpenAnime = { l -> nav.navigate(l.route()) },
                            onOpenLink = { nav.openLinkFrom(container, it) },
                        )
                    }
                }
            }
            }
        }
    }
    // Drawn last, so it covers the whole screen.
    TvScreensaver(active = pageInfo == null && current in SaverPages)
    // A car screen opens on its big buttons (once per app start; «واجهة السيارة» in the settings).
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val wideShort = isWideShort()
    var carHome by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(!tv && wideShort && carHomeOn(ctx)) }
    if (carHome) {
        androidx.activity.compose.BackHandler { carHome = false }
        CarHome(youtube = youtubeTab, onPick = { r -> carHome = false; nav.goTab(r) }, onClose = { carHome = false })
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
                        // This week's order as TMDB ranks it (not its all-time «popularity», which kept the same old
                        // titles on top for weeks): a film, a series, a film… and only titles already out.
                        val today = java.time.LocalDate.now().toString()
                        fun out(r: SearchResult) = r.posterPath != null && (r.releaseDate ?: r.firstAirDate)?.takeIf { it.length >= 10 }?.let { it <= today } != false
                        val films = m.await().filter(::out); val shows = t.await().filter(::out)
                        trending = (0 until maxOf(films.size, shows.size)).flatMap { i -> listOfNotNull(films.getOrNull(i), shows.getOrNull(i)) }.take(10)
                    }
                    // Weak TV boxes: fewer rows, loaded one at a time, so their posters don't all decode
                    // at once and run the device out of memory. Capable devices load every row in parallel.
                    val weak = container.weakDevice
                    val defs = if (weak) homeRows().take(5) else homeRows()
                    suspend fun loadDef(d: HomeRowDef): Pair<String, Pair<RowSource, List<SearchResult>>> {
                        val src = RowSource.Discover(d.type, d.params, streamableOnly = false)
                        val items = runCatching { container.api.page(src, 1).results.filter { it.posterPath != null } }.getOrDefault(emptyList())
                        return d.title to (src as RowSource to items)
                    }
                    val loaded = if (weak) defs.map { loadDef(it) } else defs.map { async { loadDef(it) } }.awaitAll()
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
    val continueScope = androidx.compose.runtime.rememberCoroutineScope()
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
                onOpenEpisode = { e -> openContinue(continueScope, container, nav, e) },
            )
        }
        // «مختار لك» (and «خلصت كذا؟ أنصحك الحين بـ…»), as on the old home.
        item(key = "foryou") { ForYouRow(null) { t, i -> nav.openDetail(t, i) } }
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
        // Read again while the home page is open: every 30 s while a match is on or about to start (score, minute,
        // kick-off), otherwise every 5 minutes. Before, it was read once and kept showing an old score.
        while (true) {
            com.alyoushw.watchhub.AppVisible.waitShown()
            runCatching { ScoresApi.fetchMonths(2, ScoresApi.relevant(favLeagues, favTeams)) }.getOrNull()
                ?.takeIf { it.isNotEmpty() }?.let { list ->
                    val byId = MatchesMemo.list.orEmpty().associateBy { it.id }.toMutableMap()
                    list.forEach { byId[it.id] = it }
                    MatchesMemo.list = byId.values.sortedBy { it.startMs }
                }
            val t = System.currentTimeMillis()
            val hot = MatchesMemo.list.orEmpty().any { it.state == "in" || (it.state == "pre" && it.startMs - t < 15 * 60_000L && t - it.startMs < 3 * 3600_000L) }
            kotlinx.coroutines.delay(if (hot) 30_000L else 5 * 60_000L)
        }
    }
    val favIds = remember(favTeams) { favTeams.map { it.substringAfter(':') }.toSet() }
    val today = LocalDate.now()
    val now = System.currentTimeMillis()
    val shown = MatchesMemo.list.orEmpty().filter { m ->
        val mine = m.leagueSlug in favLeagues || m.homeId in favIds || m.awayId in favIds
        val day = java.time.Instant.ofEpochMilli(m.startMs).atZone(java.time.ZoneId.systemDefault()).toLocalDate()
        mine && (m.state == "in" || (day == today && m.startMs > now - 3 * 3600_000L))
    // My teams' matches first, then the rest (each group: live first, then by time).
    }.sortedWith(compareBy({ if (it.homeId in favIds || it.awayId in favIds) 0 else 1 }, { if (it.state == "in") 0 else 1 }, { it.startMs })).take(12)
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

// ───────────────────────────── films & series ─────────────────────────────

/** One choice of a filter: its name and the TMDB conditions it adds (keywords and services are looked up by name; [seasons] is checked title by title). */
private data class FOpt(val label: String, val p: Map<String, String> = emptyMap(), val kw: List<String> = emptyList(),
    val providers: List<String> = emptyList(), val seasons: IntRange? = null)

/** A filter of the films / series page; option 0 is always «الكل». */
private data class CatFilter(val key: String, val label: String, val options: List<FOpt>)

private const val GULF = "SA|KW|AE|QA|BH|OM"

private fun countryOptions(): List<FOpt> = listOf(
    FOpt("الكل"), FOpt("سعودي", mapOf("with_origin_country" to "SA", "with_original_language" to "ar")), FOpt("خليجي", mapOf("with_origin_country" to GULF, "with_original_language" to "ar")),
    FOpt("مصري", mapOf("with_origin_country" to "EG", "with_original_language" to "ar")), FOpt("شامي", mapOf("with_origin_country" to "SY|LB|JO|PS", "with_original_language" to "ar")),
    FOpt("مغاربي", mapOf("with_origin_country" to "MA|DZ|TN", "with_original_language" to "ar")), FOpt("كل العربي", mapOf("with_original_language" to "ar")),
    FOpt("تركي", mapOf("with_original_language" to "tr")), FOpt("كوري", mapOf("with_original_language" to "ko")),
    FOpt("أجنبي (إنجليزي)", mapOf("with_original_language" to "en")), FOpt("أمريكي", mapOf("with_origin_country" to "US")),
    FOpt("بريطاني", mapOf("with_origin_country" to "GB")), FOpt("هندي", mapOf("with_original_language" to "hi")),
    FOpt("ياباني", mapOf("with_original_language" to "ja", "without_genres" to "16")), FOpt("إسباني", mapOf("with_original_language" to "es")),
    FOpt("فرنسي", mapOf("with_original_language" to "fr")), FOpt("صيني", mapOf("with_original_language" to "zh")),
)

private fun providerOptions(): List<FOpt> = listOf(
    FOpt("الكل"), FOpt("نتفليكس", providers = listOf("Netflix")), FOpt("شاهد", providers = listOf("Shahid")),
    FOpt("Apple TV+", providers = listOf("Apple TV Plus", "Apple TV+")), FOpt("أمازون برايم", providers = listOf("Amazon Prime Video")),
    FOpt("ديزني+", providers = listOf("Disney Plus")), FOpt("OSN+", providers = listOf("OSN")), FOpt("HBO Max", providers = listOf("HBO Max", "Max")),
    FOpt("StarzPlay", providers = listOf("Starz")), FOpt("TOD", providers = listOf("TOD")), FOpt("يانغو بلاي", providers = listOf("Yango")),
    FOpt("كرانشي رول", providers = listOf("Crunchyroll")), FOpt("يوتيوب", providers = listOf("YouTube")),
)

private fun catFilters(type: MediaType): List<CatFilter> {
    val tv = type == MediaType.TV
    val today = LocalDate.now()
    val d = if (tv) "first_air_date" else "primary_release_date"
    fun range(from: String?, to: String?) = buildMap { from?.let { put("$d.gte", it) }; to?.let { put("$d.lte", it) } }
    fun since(days: Long) = range(today.minusDays(days).toString(), today.toString())
    val y = today.year
    return buildList {
        if (tv) add(CatFilter("status", "الحالة", listOf(FOpt("الكل"),
            FOpt("مستمر", mapOf("with_status" to "0|2")), FOpt("مكتمل", mapOf("with_status" to "3")),
            FOpt("قريباً", mapOf("first_air_date.gte" to today.plusDays(1).toString())), FOpt("ملغي", mapOf("with_status" to "4")))))
        else add(CatFilter("where", "وين ينعرض", listOf(FOpt("الكل"),
            FOpt("في السينما الحين", mapOf("region" to "SA", "with_release_type" to "3|2", "release_date.gte" to today.minusDays(45).toString(), "release_date.lte" to today.toString())),
            FOpt("على المنصات", mapOf("watch_region" to "SA", "with_watch_monetization_types" to "flatrate|free|ads")),
            FOpt("قريباً", mapOf("primary_release_date.gte" to today.plusDays(1).toString())))))
        add(CatFilter("new", "نزل حديثاً", buildList {
            add(FOpt("الكل"))
            if (tv) add(FOpt("نزلت له حلقة هالأسبوع", mapOf("air_date.gte" to today.minusDays(7).toString(), "air_date.lte" to today.toString())))
            add(FOpt("آخر أسبوع", since(7))); add(FOpt("آخر شهر", since(30))); add(FOpt("آخر 3 شهور", since(91)))
            add(FOpt("آخر 6 شهور", since(182))); add(FOpt("هالسنة", range("$y-01-01", today.toString())))
        }))
        add(CatFilter("sort", "الترتيب", listOf(
            FOpt("الأشهر", mapOf("sort_by" to "popularity.desc")),
            FOpt("الأحدث", mapOf("sort_by" to "$d.desc", "$d.lte" to today.toString())),
            FOpt("الأعلى تقييماً", mapOf("sort_by" to "vote_average.desc", "vote_count.gte" to if (tv) "60" else "150")),
            FOpt("الأكثر تصويتاً", mapOf("sort_by" to "vote_count.desc")),
            FOpt("أبجدي", mapOf("sort_by" to if (tv) "name.asc" else "title.asc", "vote_count.gte" to "10")),
        )))
        add(CatFilter("country", "البلد", countryOptions()))
        add(CatFilter("provider", "المنصة", providerOptions()))
        add(CatFilter("mood", "المزاج", listOf(FOpt("الكل"),
            FOpt("يضحّك", mapOf("with_genres" to "35")),
            FOpt("يحبس الأنفاس", mapOf("with_genres" to if (tv) "80|9648" else "53")),
            FOpt("يخوّف", if (tv) emptyMap() else mapOf("with_genres" to "27"), kw = if (tv) listOf("horror") else emptyList()),
            FOpt("رومانسي", if (tv) emptyMap() else mapOf("with_genres" to "10749"), kw = if (tv) listOf("romance") else emptyList()),
            FOpt("يحمّس", mapOf("with_genres" to if (tv) "10759" else "28")),
            FOpt("مؤثّر", mapOf("with_genres" to "18", "vote_average.gte" to "7.5", "vote_count.gte" to "100")),
            FOpt("ألغاز تفكّر فيها", mapOf("with_genres" to "9648")),
            FOpt("قصة حقيقية", kw = listOf("based on true story")),
            FOpt("مقتبس من رواية", kw = listOf("based on novel or book")),
            FOpt("خفيف للعائلة", mapOf("with_genres" to "10751")),
        )))
        add(CatFilter("rating", "التقييم", listOf(FOpt("الكل")) + listOf(6, 7, 8, 9).map { FOpt("فوق $it", mapOf("vote_average.gte" to "$it", "vote_count.gte" to "50")) }))
        add(CatFilter("year", "السنة", listOf(FOpt("الكل"),
            FOpt("هالسنة", range("$y-01-01", today.toString())), FOpt("السنة اللي فاتت", range("${y - 1}-01-01", "${y - 1}-12-31")),
            FOpt("آخر 5 سنين", range("${y - 4}-01-01", today.toString())), FOpt("العشرينات (2020+)", range("2020-01-01", today.toString())),
            FOpt("العشر الأولى (2010–2019)", range("2010-01-01", "2019-12-31")), FOpt("الألفينات (2000–2009)", range("2000-01-01", "2009-12-31")),
            FOpt("التسعينات", range("1990-01-01", "1999-12-31")), FOpt("الثمانينات", range("1980-01-01", "1989-12-31")), FOpt("أقدم", range(null, "1979-12-31")),
        ) + (y downTo 1970).map { FOpt("$it", range("$it-01-01", "$it-12-31")) }))
        if (tv) {
            add(CatFilter("kind", "نوع المسلسل", listOf(FOpt("الكل"), FOpt("مسلسل", mapOf("with_type" to "4")), FOpt("قصير (ميني)", mapOf("with_type" to "2")),
                FOpt("وثائقي", mapOf("with_type" to "0")), FOpt("واقع", mapOf("with_type" to "3")), FOpt("حواري", mapOf("with_type" to "5")))))
            add(CatFilter("length", "مدة الحلقة", listOf(FOpt("الكل"), FOpt("قصيرة (أقل من 30 د)", mapOf("with_runtime.lte" to "30")),
                FOpt("عادية (30–60 د)", mapOf("with_runtime.gte" to "30", "with_runtime.lte" to "60")), FOpt("طويلة (أكثر من ساعة)", mapOf("with_runtime.gte" to "60")))))
            add(CatFilter("seasons", "عدد المواسم", listOf(FOpt("الكل"), FOpt("موسم واحد", seasons = 1..1), FOpt("2–3 مواسم", seasons = 2..3), FOpt("أكثر من 3", seasons = 4..999))))
        } else {
            add(CatFilter("length", "المدة", listOf(FOpt("الكل"), FOpt("أقل من 90 دقيقة", mapOf("with_runtime.lte" to "90")),
                FOpt("90 دقيقة إلى ساعتين", mapOf("with_runtime.gte" to "90", "with_runtime.lte" to "120")), FOpt("أكثر من ساعتين", mapOf("with_runtime.gte" to "120")))))
            add(CatFilter("age", "العمر", listOf(FOpt("الكل"), FOpt("لكل العائلة", mapOf("certification_country" to "US", "certification" to "G|PG")),
                FOpt("فوق 13", mapOf("certification_country" to "US", "certification" to "PG-13")), FOpt("فوق 18", mapOf("certification_country" to "US", "certification" to "R|NC-17")))))
            add(CatFilter("saga", "السلاسل", listOf(FOpt("الكل"), FOpt("أفلام لها أجزاء", kw = listOf("sequel")))))
        }
    }
}

private val providerMemo = java.util.concurrent.ConcurrentHashMap<String, List<com.alyoushw.watchhub.data.ProviderDto>>()

/** The ids of the streaming services in Saudi Arabia whose name starts with one of [names] («0» when none: no titles, never a wrong service). */
private suspend fun providerIds(api: com.alyoushw.watchhub.data.TmdbApi, type: MediaType, names: List<String>): String {
    val all = providerMemo[type.path] ?: runCatching { api.regionProviders(type) }.getOrDefault(emptyList()).also { if (it.isNotEmpty()) providerMemo[type.path] = it }
    val keys = names.map(::providerKey).filter { it.length >= 3 }
    val byName = all.filter { p -> providerKey(p.name).let { k -> keys.any { n -> k == n || k.startsWith(n) } } }.map { it.id }
    // TMDB renames services (Apple TV+ → Apple TV, OSN → OSN+): their fixed ids still find them.
    val known = names.flatMap { n -> KNOWN_PROVIDERS.filter { (k, _) -> providerKey(n).startsWith(k) }.map { it.second } }
    val ids = (byName + known).distinct()
    return ids.joinToString("|").ifEmpty { "0" }
}

/** «OSN+» → «osnplus», «Apple TV Plus» → «appletvplus»: names compared without spaces or signs. */
internal fun providerKey(name: String): String = name.lowercase().replace("+", "plus").filter { it.isLetterOrDigit() }

/** TMDB's fixed ids of the main services (name key → id). */
internal val KNOWN_PROVIDERS = listOf(
    "netflix" to 8, "amazonprime" to 119, "disneyplus" to 337, "appletvplus" to 350, "crunchyroll" to 283,
    "osn" to 629, "shahid" to 1715, "hbomax" to 1899,
)

private val AND_KEYS = setOf("with_genres", "with_keywords")

private fun MutableMap<String, String>.addAll(p: Map<String, String>) {
    p.forEach { (k, v) -> this[k] = if (k in AND_KEYS && this[k] != null) this[k] + "," + v else v }
}

/** The genre filter's choices for films or series (several can be picked: all of them must match). */
private fun catGenres(type: MediaType) = Genres.all.filter { (if (type == MediaType.TV) it.tv else it.movie) != null || it.keyword != null }

/** «k=v;k=v» ⇄ map: the chosen filters, kept across screens and rotation. */
private fun parseSel(s: String): Map<String, String> = s.split(';').mapNotNull { it.split('=', limit = 2).takeIf { p -> p.size == 2 && p[1].isNotEmpty() }?.let { p -> p[0] to p[1] } }.toMap()
private fun encodeSel(m: Map<String, String>) = m.entries.sortedBy { it.key }.joinToString(";") { "${it.key}=${it.value}" }

/** The TMDB conditions of the chosen filters, and the season count to check title by title. */
private suspend fun catQuery(api: com.alyoushw.watchhub.data.TmdbApi, type: MediaType, sel: Map<String, String>): Pair<Map<String, String>, IntRange?> {
    val p = HashMap<String, String>()
    // Series hide animation unless a country is chosen or «رسوم متحركة» itself is picked.
    val pickedAnimation = sel["genre"]?.split(',')?.mapNotNull { it.toIntOrNull() }?.mapNotNull { catGenres(type).getOrNull(it) }
        ?.any { (if (type == MediaType.TV) it.tv else it.movie) == 16 } == true
    if (type == MediaType.TV && sel["country"] == null && !pickedAnimation) p["without_genres"] = "16"
    var seasons: IntRange? = null
    val hasYearRange = sel["yf"] != null || sel["yt"] != null
    for (f in catFilters(type)) {
        val o = sel[f.key]?.toIntOrNull()?.let { f.options.getOrNull(it) } ?: continue
        if (f.key == "sort") continue
        if (f.key == "year" && hasYearRange) continue // the custom من–إلى range wins
        p.addAll(o.p)
        o.kw.forEach { term -> runCatching { api.keywordIds(term) }.getOrDefault(emptyList()).takeIf { it.isNotEmpty() }?.let { p.addAll(mapOf("with_keywords" to it.joinToString("|"))) } }
        if (o.providers.isNotEmpty()) { p["with_watch_providers"] = providerIds(api, type, o.providers); p["watch_region"] = "SA" }
        o.seasons?.let { seasons = it }
    }
    sel["genre"]?.split(',')?.mapNotNull { it.toIntOrNull() }?.mapNotNull { catGenres(type).getOrNull(it) }?.forEach { g ->
        val id = if (type == MediaType.TV) g.tv else g.movie
        if (id != null) p.addAll(mapOf("with_genres" to "$id"))
        else g.keyword?.let { term -> runCatching { api.keywordIds(term) }.getOrDefault(emptyList()).takeIf { it.isNotEmpty() }?.let { p.addAll(mapOf("with_keywords" to it.joinToString("|"))) } }
    }
    // «رسوم متحركة» picked: nothing else may hide animation (e.g. the Japanese choice).
    if (pickedAnimation) p.remove("without_genres")
    // A service that only carries anime (Crunchyroll): keep its anime.
    if (sel.isNotEmpty() && p["with_watch_providers"]?.split('|')?.all { it == "283" } == true) p.remove("without_genres")
    // Custom year range («سنة من–إلى»): wins over the preset year buckets.
    if (hasYearRange) {
        val a = (sel["yf"] ?: sel["yt"])!!.toIntOrNull()
        val b = (sel["yt"] ?: sel["yf"])!!.toIntOrNull()
        if (a != null && b != null) {
            val dcol = if (type == MediaType.TV) "first_air_date" else "primary_release_date"
            p["$dcol.gte"] = "${minOf(a, b)}-01-01"
            p["$dcol.lte"] = "${maxOf(a, b)}-12-31"
        }
    }
    // The order: the one chosen; «نزل حديثاً» alone means newest first.
    val sortF = catFilters(type).first { it.key == "sort" }
    val sort = sel["sort"]?.toIntOrNull() ?: if (sel["new"] != null) 1 else 0
    sortF.options.getOrNull(sort)?.p?.forEach { (k, v) ->
        if (k == "vote_count.gte" || k.endsWith(".lte")) { if (k !in p) p[k] = v } else { p[k] = v }
    }
    return p to seasons
}

/** The films / series page: a banner, many filters, and (with no filter) its curated rows. */
@Composable
private fun CatalogScreen(type: MediaType, nav: NavHostController) {
    val container = appContainer()
    val lists = pagedLists()
    val tv = type == MediaType.TV
    val rowsVm: CatalogRowsViewModel = viewModel(key = "catalog-${type.path}") { CatalogRowsViewModel(container, type) }
    LaunchedEffect(Unit) { rowsVm.load() }
    val filters = remember(type) { catFilters(type) }
    val genres = remember(type) { catGenres(type) }
    val yearList = remember { (java.time.LocalDate.now().year downTo 1950).map { it.toString() } }
    var selText by rememberSaveable(type) { mutableStateOf("") }
    val sel = remember(selText) { parseSel(selText) }
    fun put(k: String, v: String?) { selText = encodeSel(if (v == null) sel - k else sel + (k to v)) }
    var dialog by remember { mutableStateOf<String?>(null) }
    val filtered = sel.isNotEmpty()
    val list = if (filtered) lists.custom("catalog:${type.path}:$selText") { page ->
        val (params, seasons) = catQuery(container.api, type, sel)
        val r = container.api.page(RowSource.Discover(type, params, false), page)
        if (seasons == null) r else {
            val gate = kotlinx.coroutines.sync.Semaphore(6)
            r.copy(results = kotlinx.coroutines.coroutineScope {
                r.results.map { x -> async { gate.withPermit { x.takeIf { runCatching { container.api.brief(type, x.id).numberOfSeasons }.getOrNull()?.let { it in seasons } == true } } } }.awaitAll().filterNotNull()
            })
        }
    } else null
    dialog?.let { key ->
        if (key == "genre") {
            val chosen = sel["genre"]?.split(',')?.mapNotNull { it.toIntOrNull() }?.toSet().orEmpty()
            MultiFilterSheet("النوع (تقدر تختار أكثر من نوع)", genres.map { it.label }, chosen, { put("genre", it.sorted().joinToString(",").ifEmpty { null }) }) { dialog = null }
        } else if (key == "yearFrom") {
            ChoiceDialog("من سنة", yearList, yearList.indexOf(sel["yf"]).coerceAtLeast(0), { i -> put("yf", yearList[i]); dialog = "yearTo" }) { dialog = null }
        } else if (key == "yearTo") {
            ChoiceDialog("إلى سنة", yearList, yearList.indexOf(sel["yt"]).coerceAtLeast(0), { i -> put("yt", yearList[i]); dialog = null }) { dialog = null }
        } else filters.firstOrNull { it.key == key }?.let { f ->
            FilterSheet(f.label, f.options.map { it.label }, sel[f.key]?.toIntOrNull() ?: if (f.key == "sort") 0 else 0, { i ->
                put(f.key, if (i == 0 && f.key != "sort") null else if (f.key == "sort" && i == 0) null else "$i")
            }) { dialog = null }
        }
    }
    val header: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val order = filters.map { it.key }.toMutableList().apply { add(3, "genre"); val yi = indexOf("year"); if (yi >= 0) add(yi + 1, "yearrange") }
                items(order, key = { it }) { key ->
                    if (key == "genre") {
                        val chosen = sel["genre"]?.split(',')?.mapNotNull { it.toIntOrNull()?.let { i -> genres.getOrNull(i)?.label } }.orEmpty()
                        FilterPill("النوع", chosen.takeIf { it.isNotEmpty() }?.joinToString(" + ")) { dialog = "genre" }
                    } else if (key == "yearrange") {
                        val yf = sel["yf"]; val yt = sel["yt"]
                        val label = if (yf != null || yt != null) "${yf ?: "…"} – ${yt ?: "…"}" else null
                        FilterPill("سنة من–إلى", label) { dialog = "yearFrom" }
                    } else {
                        val f = filters.first { it.key == key }
                        FilterPill(f.label, sel[key]?.toIntOrNull()?.let { f.options.getOrNull(it)?.label }) { dialog = key }
                    }
                }
                if (filtered) item(key = "clear") { FilterPill("✕ مسح الفلاتر", null, arrow = false) { selText = "" } }
            }
        }
    }
    val banner: @Composable () -> Unit = {
        if (rowsVm.banner.isNotEmpty()) HeroCarousel(items = rowsVm.banner, header = {}, onOpen = { nav.openTitle(it) })
        else Skeleton(Modifier.fillMaxWidth().height(200.dp).padding(horizontal = WhDimens.gutter))
    }
    // With a filter the page stays the same (banner and filters on top); only the rows give way to the filtered titles.
    if (filtered) {
        PosterGrid(list, onOpen = { nav.openTitle(it) }, empty = if (tv) "ما فيه مسلسلات بهذي الفلاتر" else "ما فيه أفلام بهذي الفلاتر") {
            item(span = { GridItemSpan(maxLineSpan) }) { Box(Modifier.bleed(12.dp)) { Column(verticalArrangement = Arrangement.spacedBy(18.dp)) { banner(); header() } } }
        }
        return
    }
    val state = rememberLazyListState()
    val cardW = if (isTv()) 112.dp else 96.dp
    LazyColumn(Modifier.fillMaxSize().tvScrollAssist(state), state = state, contentPadding = PaddingValues(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        item(key = "banner") { banner() }
        item(key = "head") { header() }
        // A row is read when it comes on screen; a row with fewer than 3 titles takes no room.
        rowsVm.order.forEach { id ->
            item(key = "row-$id") {
                LaunchedEffect(id) { rowsVm.ensure(id) }
                val r = rowsVm.loaded[id]
                when {
                    r == null -> Column(verticalArrangement = Arrangement.spacedBy(WhDimens.sm)) {
                        Skeleton(Modifier.padding(start = WhDimens.gutter).width(160.dp).height(16.dp), RoundedCornerShape(4.dp))
                        PosterRowSkeleton()
                    }
                    r.items.size >= 3 -> TitleRow(title = r.title, items = r.items, subtitle = r.sub.ifBlank { null }, ranked = r.ranked, cardWidth = cardW, icon = r.icon,
                        onSeeAll = r.seeAll(container, nav),
                        onOpen = { nav.openTitle(it) })
                }
            }
        }
    }
}

/** Several choices at once (the genres): tap to add or remove, «تم» closes. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun MultiFilterSheet(title: String, options: List<String>, chosen: Set<Int>, onChange: (Set<Int>) -> Unit, onClose: () -> Unit) {
    var now by remember { mutableStateOf(chosen) }
    val first = remember { androidx.compose.ui.focus.FocusRequester() }
    val firstIndex = remember { chosen.minOrNull() ?: 0 }
    FilterPanel(onClose = { onChange(now); onClose() }, focus = first) {
            Text(title, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            androidx.compose.foundation.layout.FlowRow(
                Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                options.forEachIndexed { i, o ->
                    val on = i in now
                    val shape = RoundedCornerShape(18.dp)
                    Text(if (on) "✓ $o" else o, fontSize = 13.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal, maxLines = 1, color = if (on) Gold else MaterialTheme.colorScheme.onSurface,
                        modifier = (if (i == firstIndex) Modifier.focusRequester(first) else Modifier).focusFrame(shape).clip(shape).background(Color(0xFF221F1B))
                            .border(1.dp, if (on) Gold else Color(0xFF2C2823), shape).clickable { now = if (on) now - i else now + i }
                            .padding(horizontal = 14.dp, vertical = 8.dp))
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val shape = RoundedCornerShape(20.dp)
                Text("تم", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Color(0xFF1C1206),
                    modifier = Modifier.focusFrame(shape).clip(shape).background(Gold).clickable { onChange(now); onClose() }.padding(horizontal = 28.dp, vertical = 9.dp))
                if (now.isNotEmpty()) Text("مسح", fontSize = 14.sp, modifier = Modifier.focusFrame(shape).clip(shape).clickable { now = emptySet() }.padding(horizontal = 18.dp, vertical = 9.dp))
            }
    }
}

/**
 * A filter's options in a fixed panel at the bottom of the screen. Not a ModalBottomSheet: on a TV the remote moving to the
 * next line of chips scrolls the list, and the sheet took what was left of that scroll as a drag down — it slid off the screen.
 * This panel can't be dragged; the dim area around it closes it on a tap (pointerInput, so it never takes the remote's focus),
 * Back closes it, and the remote starts on [focus] (the chosen option).
 */
@Composable
private fun FilterPanel(onClose: () -> Unit, focus: androidx.compose.ui.focus.FocusRequester, content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    androidx.compose.ui.window.Dialog(onDismissRequest = onClose, properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f))
            .pointerInput(Unit) { detectTapGestures { onClose() } },
            contentAlignment = Alignment.BottomCenter) {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)).background(Color(0xFF1D1A17))
                .pointerInput(Unit) { detectTapGestures { } }
                .windowInsetsPadding(WindowInsets.safeDrawing.only(androidx.compose.foundation.layout.WindowInsetsSides.Bottom + androidx.compose.foundation.layout.WindowInsetsSides.Horizontal))
                .padding(horizontal = 16.dp).padding(top = 18.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
        }
    }
    LaunchedEffect(Unit) {
        // The dialog's window needs a frame before anything in it can take focus.
        repeat(5) { androidx.compose.runtime.withFrameNanos { }; if (runCatching { focus.requestFocus() }.isSuccess) return@LaunchedEffect }
    }
}

/** A row title, what it gathers, its icon, whether it is a ranking, and how its titles are found. */
private class RowSpec(val id: String, val title: String, val sub: String, val icon: androidx.compose.ui.graphics.vector.ImageVector?, val ranked: Boolean = false,
    val source: RowSource? = null, val fetch: (suspend () -> List<SearchResult>)? = null,
    /** A TMDB list that needs a lookup first (a service's id, a keyword's id). */
    val resolve: (suspend () -> RowSource?)? = null, val pager: (() -> (suspend (Int) -> SearchResponse))? = null)

/**
 * A list checked title by title, read page after page of [src]: each call gives the next titles that pass (it reads up to 5 pages
 * of [src] to find 10), so «الكل» goes through the whole list, not only the first titles.
 */
internal fun checkedPager(api: com.alyoushw.watchhub.data.TmdbApi, src: RowSource, keep: suspend (SearchResult) -> SearchResult?): suspend (Int) -> SearchResponse {
    var cursor = 0
    var last = 500
    val lock = kotlinx.coroutines.sync.Mutex()
    return { n ->
        lock.withLock {
            val out = ArrayList<SearchResult>()
            var scanned = 0
            while (out.size < 10 && scanned < 5 && cursor < last) {
                cursor++; scanned++
                val r = api.page(src, cursor)
                last = r.totalPages.coerceIn(1, 500)
                val gate = kotlinx.coroutines.sync.Semaphore(6)
                out += kotlinx.coroutines.coroutineScope {
                    r.results.filter { it.posterPath != null }.map { x -> async { gate.withPermit { runCatching { keep(x) }.getOrNull() } } }.awaitAll().filterNotNull()
                }
            }
            SearchResponse(results = out, page = n, totalPages = if (cursor < last) n + 1 else n, totalResults = out.size)
        }
    }
}

/** The first titles of a checked list (for its row): one call, about 10 titles. */
internal suspend fun firstChecked(factory: () -> (suspend (Int) -> SearchResponse)): List<SearchResult> {
    val p = factory()
    return runCatching { p(1).results }.getOrDefault(emptyList()).distinctBy { it.id }
}

/**
 * Series that came back with a new season: aired lately and first aired over a year ago, then checked title by title — the season now airing
 * is the second or later and started within about four months (long runners that never stopped are left out). The name says which season.
 */
internal fun returningSeason(api: com.alyoushw.watchhub.data.TmdbApi, base: Map<String, String>): () -> (suspend (Int) -> SearchResponse) = {
    val today = LocalDate.now()
    // Every series with an episode in the last two months, however old the series is (a first season 4–5 years ago counts too).
    val src = RowSource.Discover(MediaType.TV, base + mapOf("air_date.gte" to today.minusDays(60).toString(), "air_date.lte" to today.plusDays(3).toString(),
        "sort_by" to "popularity.desc"), false)
    checkedPager(api, src) { r ->
        val d = api.brief(MediaType.TV, r.id)
        val sn = d.lastEpisodeToAir?.seasonNumber ?: 0
        val start = d.seasons.firstOrNull { it.seasonNumber == sn }?.airDate?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
        if (sn < 2 || start == null || start.isBefore(today.minusDays(120)) || start.isAfter(today.plusDays(3))) null
        else r.copy(name = "${r.displayTitle} · الموسم $sn")
    }
}

/** Titles of [src] whose details pass [ok] (episode count, …), page after page. */
internal fun checked(api: com.alyoushw.watchhub.data.TmdbApi, src: RowSource, ok: (com.alyoushw.watchhub.data.Details) -> Boolean): () -> (suspend (Int) -> SearchResponse) = {
    val type = (src as? RowSource.Discover)?.type ?: MediaType.TV
    checkedPager(api, src) { r -> r.takeIf { ok(api.brief(type, r.id)) } }
}

/** This week's Netflix Top 10 in Saudi Arabia, each found on TMDB by its name (most watched first). */
internal suspend fun saudiTop(api: com.alyoushw.watchhub.data.TmdbApi, type: MediaType): List<SearchResult> = kotlinx.coroutines.coroutineScope {
    val names = runCatching { com.alyoushw.watchhub.data.NetflixTop10.saudi(films = type == MediaType.MOVIE) }.getOrDefault(emptyList())
    names.map { n -> async { runCatching { api.searchPage(n).results.firstOrNull { it.type == type && it.posterPath != null } }.getOrNull() } }.awaitAll().filterNotNull().distinctBy { it.id }
}

/** The curated rows of the films or series page, all asked at once; each shows as it arrives, in the agreed order, if it has 3 titles or more. */
class CatalogRowsViewModel(private val container: AppContainer, private val type: MediaType) : ViewModel() {
    /** The rows in their order; each is read only when it comes on screen (a weak TV is not asked for 23 lists at once). */
    var order by mutableStateOf<List<String>>(emptyList())
        private set
    val loaded = androidx.compose.runtime.mutableStateMapOf<String, AnimeRow>()
    var banner by mutableStateOf<List<SearchResult>>(emptyList())
        private set
    private var started = false
    private var specs: Map<String, RowSpec> = emptyMap()
    private val asked = HashSet<String>()
    private val gate = kotlinx.coroutines.sync.Semaphore(3)
    private val bannerRow get() = if (type == MediaType.TV) "airing" else "streaming"

    /** Reads one row (once), at most three at a time. */
    fun ensure(id: String) {
        val s = specs[id] ?: return
        if (!asked.add(id)) return
        viewModelScope.launch {
            gate.withPermit {
                val api = container.api
                val source = s.source ?: s.resolve?.let { r -> runCatching { r() }.getOrNull() }
                // One page in the row; «الكل» opens the whole list.
                val items = (s.fetch?.invoke() ?: s.pager?.let { f -> runCatching { f()(1).results }.getOrDefault(emptyList()) }
                    ?: source?.let { src -> runCatching { api.page(src, 1).results }.getOrDefault(emptyList()) }.orEmpty())
                    .filter { it.posterPath != null }.map { if (it.mediaType == null) it.copy(mediaType = type.path) else it }.distinctBy { it.id }
                loaded[id] = AnimeRow(s.id, s.title, s.sub, items, source, s.ranked, s.icon, s.pager)
                if (id == bannerRow) banner = items.filter { it.backdropPath != null }.take(8)
            }
        }
    }

    fun load() {
        if (started) return
        started = true
        val api = container.api
        val tv = type == MediaType.TV
        val today = LocalDate.now()
        fun day(x: Long) = today.plusDays(x).toString()
        val d = if (tv) "first_air_date" else "primary_release_date"
        val base = if (tv) mapOf("without_genres" to "16") else emptyMap()
        fun src(p: Map<String, String>) = RowSource.Discover(type, base + p, false)
        suspend fun kw(vararg terms: String): String? = terms.map { runCatching { api.keywordIds(it) }.getOrDefault(emptyList()) }
            .takeIf { l -> l.all { it.isNotEmpty() } }?.joinToString(",") { it.joinToString("|") }
        suspend fun prov(vararg names: String) = providerIds(api, type, names.toList())
        fun platform(id: String, title: String, vararg names: String) = RowSpec(id, title, "الأعلى تقييماً والأشهر", WhIcons.Trophy, resolve = {
            src(mapOf("with_watch_providers" to prov(*names), "watch_region" to "SA", "vote_average.gte" to "7", "vote_count.gte" to if (tv) "100" else "200", "sort_by" to "popularity.desc"))
        })
        val specs: List<RowSpec> = if (tv) listOf(
            RowSpec("foryou", "اخترنا لك", "حسب اللي تشاهده", WhIcons.Sparkle, fetch = { forYou() }),
            RowSpec("airing", "يُعرض الآن", "نزلت لها حلقة هالأسبوع", WhIcons.LiveTv, source = src(mapOf("air_date.gte" to day(-7), "air_date.lte" to day(0), "sort_by" to "popularity.desc"))),
            RowSpec("saudi", "الأكثر مشاهدة في السعودية", "توب 10 نتفليكس السعودية هالأسبوع", WhIcons.Whatshot, ranked = true, fetch = { saudiTop(api, type) }),
            RowSpec("today", "حلقات تنزل اليوم", "حسب جدول العرض", WhIcons.CalendarMonth, source = src(mapOf("air_date.gte" to day(0), "air_date.lte" to day(0), "sort_by" to "popularity.desc"))),
            RowSpec("shahid", "جديد على شاهد", "نزلت لها حلقات خلال آخر شهر", WhIcons.Sparkle, resolve = {
                src(mapOf("with_watch_providers" to prov("Shahid"), "watch_region" to "SA", "air_date.gte" to day(-30), "air_date.lte" to day(0), "sort_by" to "popularity.desc"))
            }),
            platform("netflix", "أفضل مسلسلات نتفليكس", "Netflix"),
            platform("apple", "أفضل مسلسلات Apple TV+", "Apple TV Plus", "Apple TV+"),
            platform("amazon", "أفضل مسلسلات أمازون برايم", "Amazon Prime Video"),
            platform("osn", "أفضل مسلسلات OSN+ و HBO", "OSN", "HBO Max", "Max"),
            RowSpec("back", "رجع بموسم جديد", "موسمه الجديد بدأ خلال آخر ٣ شهور", WhIcons.Replay, pager = returningSeason(api, base)),
            RowSpec("weekend", "مكتمل وتخلصه بويكند", "منتهي، ١٠ حلقات أو أقل، وتقييمه ٧ أو أكثر", WhIcons.CheckCircle,
                pager = checked(api, src(mapOf("with_status" to "3", "vote_average.gte" to "7", "vote_count.gte" to "50", "sort_by" to "vote_count.desc"))) { (it.numberOfEpisodes ?: 0) in 1..10 }),
            RowSpec("mini", "مسلسلات قصيرة (ميني)", "قصة كاملة بموسم واحد", WhIcons.Layers, source = src(mapOf("with_type" to "2", "vote_count.gte" to "50", "sort_by" to "popularity.desc"))),
            RowSpec("gulf", "خليجي جديد", "من السعودية والكويت والإمارات وقطر والبحرين وعمان", WhIcons.Tv,
                source = src(mapOf("with_origin_country" to GULF, "with_original_language" to "ar", "$d.gte" to day(-730), "$d.lte" to day(0), "sort_by" to "popularity.desc"))),
            RowSpec("egypt", "دراما مصرية", "الأكثر مشاهدة", WhIcons.Tv, source = src(mapOf("with_origin_country" to "EG", "with_original_language" to "ar", "with_genres" to "18", "sort_by" to "popularity.desc"))),
            RowSpec("turkish", "تركي يُعرض الآن", "", WhIcons.Tv, source = src(mapOf("with_original_language" to "tr", "air_date.gte" to day(-10), "air_date.lte" to day(0), "sort_by" to "popularity.desc"))),
            RowSpec("korean", "كوري الأعلى تقييماً", "كيدراما", WhIcons.Trophy, source = src(mapOf("with_original_language" to "ko", "vote_count.gte" to "100", "sort_by" to "vote_average.desc"))),
            RowSpec("crime", "جريمة وغموض", "تحقيقات وألغاز", WhIcons.Bolt, source = src(mapOf("with_genres" to "80|9648", "vote_count.gte" to "100", "sort_by" to "popularity.desc"))),
            RowSpec("comedy", "كوميديا خفيفة", "حلقات ٣٥ دقيقة أو أقل", WhIcons.Heart, source = src(mapOf("with_genres" to "35", "with_runtime.lte" to "35", "vote_count.gte" to "50", "sort_by" to "popularity.desc"))),
            RowSpec("horror", "رعب وإثارة", "", WhIcons.Bolt, resolve = {
                kw("horror")?.let { k -> src(mapOf("with_keywords" to k, "vote_count.gte" to "50", "sort_by" to "popularity.desc")) }
            }),
            RowSpec("docs", "وثائقيات تستاهل", "تقييم ٧٫٥ أو أكثر", WhIcons.Public, source = src(mapOf("with_genres" to "99", "vote_average.gte" to "7.5", "vote_count.gte" to "30", "sort_by" to "popularity.desc"))),
            RowSpec("gems", "جواهر ما يعرفها أحد", "تقييم عالي من عدد قليل من المشاهدين", WhIcons.Diamond,
                source = src(mapOf("vote_average.gte" to "8.2", "vote_count.gte" to "80", "vote_count.lte" to "700", "sort_by" to "vote_average.desc"))),
            RowSpec("legends", "أساطير لازم تشوفها", "الأعلى تقييماً في التاريخ", WhIcons.Trophy, ranked = true, source = src(mapOf("vote_count.gte" to "2000", "sort_by" to "vote_average.desc"))),
            RowSpec("soon", "قريباً", "مسلسلات يبدأ عرضها خلال الشهر والنص الجاي", WhIcons.CalendarMonth, source = src(mapOf("$d.gte" to day(1), "$d.lte" to day(45), "sort_by" to "popularity.desc"))),
        ) else listOf(
            RowSpec("foryou", "اخترنا لك", "حسب اللي تشاهده", WhIcons.Sparkle, fetch = { forYou() }),
            RowSpec("cinema", "يُعرض الآن في السينما", "في صالات السعودية", WhIcons.Movie,
                source = src(mapOf("region" to "SA", "with_release_type" to "3|2", "release_date.gte" to day(-45), "release_date.lte" to day(0), "sort_by" to "popularity.desc"))),
            RowSpec("streaming", "وصل للمنصات حديثاً", "أفلام آخر ٤ شهور متوفرة على المنصات في السعودية", WhIcons.Sparkle,
                source = src(mapOf("watch_region" to "SA", "with_watch_monetization_types" to "flatrate|free|ads", "$d.gte" to day(-120), "$d.lte" to day(0), "sort_by" to "popularity.desc"))),
            RowSpec("saudi", "الأكثر مشاهدة في السعودية", "توب 10 نتفليكس السعودية هالأسبوع", WhIcons.Whatshot, ranked = true, fetch = { saudiTop(api, type) }),
            RowSpec("soon", "قريباً في السينما", "", WhIcons.CalendarMonth,
                source = src(mapOf("region" to "SA", "with_release_type" to "3|2", "release_date.gte" to day(1), "release_date.lte" to day(60), "sort_by" to "popularity.desc"))),
            RowSpec("night", "فيلم لليلة", "أقل من ساعتين وتقييمه ٧٫٥ أو أكثر", WhIcons.Movie,
                source = src(mapOf("with_runtime.gte" to "80", "with_runtime.lte" to "120", "vote_average.gte" to "7.5", "vote_count.gte" to "500", "sort_by" to "popularity.desc"))),
            platform("netflix", "أفضل أفلام نتفليكس", "Netflix"),
            platform("apple", "أفضل أفلام Apple TV+", "Apple TV Plus", "Apple TV+"),
            platform("amazon", "أفضل أفلام أمازون برايم", "Amazon Prime Video"),
            RowSpec("shahid", "أفلام على شاهد", "", WhIcons.Movie, resolve = {
                src(mapOf("with_watch_providers" to prov("Shahid"), "watch_region" to "SA", "sort_by" to "popularity.desc"))
            }),
            RowSpec("saudifilms", "أفلام سعودية", "", WhIcons.Movie, source = src(mapOf("with_origin_country" to "SA", "with_original_language" to "ar", "sort_by" to "popularity.desc"))),
            RowSpec("egycomedy", "كوميديا مصرية", "", WhIcons.Heart, source = src(mapOf("with_origin_country" to "EG", "with_original_language" to "ar", "with_genres" to "35", "sort_by" to "popularity.desc"))),
            RowSpec("arabic", "أفلام عربية جديدة", "آخر سنة ونص", WhIcons.Sparkle, source = src(mapOf("with_original_language" to "ar", "$d.gte" to day(-540), "$d.lte" to day(0), "sort_by" to "popularity.desc"))),
            RowSpec("action", "أكشن يحبس الأنفاس", "", WhIcons.Bolt, source = src(mapOf("with_genres" to "28", "vote_average.gte" to "7", "vote_count.gte" to "1000", "sort_by" to "popularity.desc"))),
            RowSpec("horror", "رعب لليل", "", WhIcons.Bolt, source = src(mapOf("with_genres" to "27", "vote_count.gte" to "300", "sort_by" to "popularity.desc"))),
            RowSpec("family", "عائلي تشوفه مع الأهل", "", WhIcons.Group, source = src(mapOf("with_genres" to "10751", "vote_average.gte" to "7", "vote_count.gte" to "300", "sort_by" to "popularity.desc"))),
            RowSpec("animation", "أنميشن", "بيكسار وديزني ودريم ووركس وغيرهم", WhIcons.Sparkle, source = src(mapOf("with_genres" to "16", "without_keywords" to "210024", "vote_count.gte" to "300", "sort_by" to "popularity.desc"))),
            RowSpec("true", "مبني على قصة حقيقية", "", WhIcons.Article, resolve = {
                kw("based on true story")?.let { k -> src(mapOf("with_keywords" to k, "vote_count.gte" to "300", "sort_by" to "popularity.desc")) }
            }),
            RowSpec("short", "قصير وممتع", "أقل من ٩٠ دقيقة وتقييمه ٧ أو أكثر", WhIcons.Schedule,
                source = src(mapOf("with_runtime.lte" to "90", "with_runtime.gte" to "60", "vote_average.gte" to "7", "vote_count.gte" to "300", "sort_by" to "popularity.desc"))),
            RowSpec("saga", "أفلام لها أجزاء", "سلاسل تكملها جزء ورا جزء", WhIcons.Collection, resolve = {
                kw("sequel")?.let { k -> src(mapOf("with_keywords" to k, "vote_count.gte" to "1000", "sort_by" to "popularity.desc")) }
            }),
            RowSpec("indian", "أفلام هندية", "", WhIcons.Movie, source = src(mapOf("with_original_language" to "hi", "vote_count.gte" to "50", "sort_by" to "popularity.desc"))),
            RowSpec("gems", "جواهر مخفية", "تقييم عالي من عدد قليل من المشاهدين", WhIcons.Diamond,
                source = src(mapOf("vote_average.gte" to "7.8", "vote_count.gte" to "150", "vote_count.lte" to "1200", "sort_by" to "vote_average.desc"))),
            RowSpec("legends", "أساطير السينما", "الأعلى تقييماً في التاريخ", WhIcons.Trophy, ranked = true, source = src(mapOf("vote_count.gte" to "5000", "sort_by" to "vote_average.desc"))),
        )
        this.specs = specs.associateBy { it.id }
        order = specs.map { it.id }
        ensure(bannerRow)
        specs.take(3).forEach { ensure(it.id) }
    }

    private suspend fun forYou(): List<SearchResult> {
        val rec = container.recommender
        if (rec.picks.value == null) runCatching { rec.refresh() }
        return rec.picks.value.orEmpty().map { it.item }.filter { it.type == type && !(16 in it.genreIds && it.originalLanguage == "ja") }.take(30)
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

/** An anime genre for the «النوع» filter: TMDB genre ids (series / films) and keyword concepts (each concept must match). */
private data class AnimeGenre(val key: String, val label: String, val tv: List<Int> = emptyList(), val movie: List<Int> = emptyList(), val kw: List<String> = emptyList())

private val ANIME_GENRES: List<AnimeGenre> = run {
    val action = AnimeGenre("action", "أكشن", listOf(10759), listOf(28))
    val adventure = AnimeGenre("adventure", "مغامرة", listOf(10759), listOf(12))
    val comedy = AnimeGenre("comedy", "كوميدي", listOf(35), listOf(35))
    val romance = AnimeGenre("romance", "رومانسي", movie = listOf(10749), kw = listOf("romance"))
    val drama = AnimeGenre("drama", "دراما", listOf(18), listOf(18))
    val fantasy = AnimeGenre("fantasy", "فانتازيا", listOf(10765), listOf(14))
    val scifi = AnimeGenre("scifi", "خيال علمي", kw = listOf("science fiction"), movie = listOf(878))
    val mystery = AnimeGenre("mystery", "غموض", listOf(9648), listOf(9648))
    val thriller = AnimeGenre("thriller", "إثارة", movie = listOf(53), kw = listOf("thriller"))
    val horror = AnimeGenre("horror", "رعب", movie = listOf(27), kw = listOf("horror"))
    val psycho = AnimeGenre("psychological", "نفسي", kw = listOf("psychological"))
    val supernatural = AnimeGenre("supernatural", "خارق للطبيعة", kw = listOf("supernatural"))
    val isekai = AnimeGenre("isekai", "إيسيكاي", kw = listOf("isekai"))
    val sports = AnimeGenre("sports", "رياضي", kw = listOf("sports"))
    val school = AnimeGenre("school", "مدرسي", kw = listOf("school"))
    val mecha = AnimeGenre("mecha", "ميكا", kw = listOf("mecha"))
    val history = AnimeGenre("history", "تاريخي", movie = listOf(36), kw = listOf("historical"))
    val samurai = AnimeGenre("samurai", "ساموراي", kw = listOf("samurai"))
    val music = AnimeGenre("music", "موسيقي", movie = listOf(10402), kw = listOf("music"))
    val slice = AnimeGenre("slice", "شريحة من الحياة", kw = listOf("slice of life"))
    val shounen = AnimeGenre("shounen", "شونين", kw = listOf("shounen"))
    val seinen = AnimeGenre("seinen", "سينين", kw = listOf("seinen"))
    val shoujo = AnimeGenre("shoujo", "شوجو", kw = listOf("shoujo"))
    val crime = AnimeGenre("crime", "جريمة", listOf(80), listOf(80))
    val war = AnimeGenre("war", "عسكري", listOf(10768), listOf(10752))
    val cooking = AnimeGenre("cooking", "طبخ", kw = listOf("cooking"))
    fun mix(a: AnimeGenre, b: AnimeGenre) = AnimeGenre("${a.key}+${b.key}", "${a.label} + ${b.label}", (a.tv + b.tv).distinct(), (a.movie + b.movie).distinct(), (a.kw + b.kw).distinct())
    listOf(action, adventure, comedy, romance, drama, fantasy, scifi, mystery, thriller, horror, psycho, supernatural, isekai, sports, school,
        mecha, history, samurai, music, slice, shounen, seinen, shoujo, crime, war, cooking,
        mix(action, fantasy), mix(action, scifi), mix(isekai, fantasy), mix(romance, school), mix(romance, comedy), mix(mystery, psycho),
        mix(horror, supernatural), mix(scifi, mecha), mix(sports, school), mix(history, samurai), mix(comedy, slice), mix(crime, thriller))
}

private val ANIME_SORTS = listOf("الأشهر", "يُعرض الآن", "الأحدث", "الأعلى تقييماً")
private val ANIME_STATUS = listOf("الكل", "مستمر", "منتهي")
private val ANIME_SEASONS = listOf("كل المواسم", "شتاء", "ربيع", "صيف", "خريف")
private val ANIME_BASE = mapOf("with_original_language" to "ja", "with_genres" to "16")

/** One curated row of the anime page: its title and icon, a short line saying what it gathers, its titles, and its «الكل» list when it has one. */
data class AnimeRow(val id: String, val title: String, val sub: String, val items: List<SearchResult>, val source: RowSource? = null,
    val ranked: Boolean = false, val icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    val pager: (() -> (suspend (Int) -> SearchResponse))? = null)

/** «الكل» of a row: its whole TMDB list, or its checked list read page after page. */
private fun AnimeRow.seeAll(container: AppContainer, nav: NavHostController): (() -> Unit)? = when {
    source != null -> { { container.browse = BrowseRequest(title, source, ranked); nav.navigate("browse") } }
    pager != null -> { { container.browse = BrowseRequest(title, RowSource.Trending(MediaType.TV), ranked, pager); nav.navigate("browse") } }
    else -> null
}

// Plain character ranges (Japanese kana, CJK ideographs, Korean): script names like p{IsHiragana} crash on Android 9 (Sony TV).
private val ForeignScript = Regex("[\u3040-\u30FF\u3400-\u4DBF\u4E00-\u9FFF\uAC00-\uD7AF\u1100-\u11FF\u3130-\u318F]")

/** Titles TMDB has no Arabic name for come in Japanese / Korean script: those take their English name instead. */
internal suspend fun readableNames(api: com.alyoushw.watchhub.data.TmdbApi, items: List<SearchResult>, fallback: MediaType): List<SearchResult> = kotlinx.coroutines.coroutineScope {
    val gate = kotlinx.coroutines.sync.Semaphore(6)
    items.map { r ->
        async {
            if (!ForeignScript.containsMatchIn(r.displayTitle)) r
            else gate.withPermit {
                val en = api.englishTitle(r.type ?: fallback, r.id)
                if (en == null || ForeignScript.containsMatchIn(en)) r else r.copy(name = if (r.name != null) en else null, title = if (r.title != null || r.name == null) en else r.title)
            }
        }
    }.awaitAll()
}

/**
 * The anime page's rows, for series or films, all asked at the same time; each appears as it arrives, in the agreed order.
 * Every row says where it comes from: TMDB (trending, air dates, ratings, vote counts) or Animeify (the episodes just added).
 */
class AnimeRowsViewModel(private val container: AppContainer) : ViewModel() {
    var rows by mutableStateOf<Map<Boolean, List<AnimeRow>>>(emptyMap())
        private set
    /** «اخترنا لك»: each title with the reason it is suggested («لأنك شاهدت …»). */
    var picks by mutableStateOf<Map<Boolean, List<com.alyoushw.watchhub.data.Pick>>>(emptyMap())
        private set
    private val started = HashSet<Boolean>()
    private val parts = java.util.concurrent.ConcurrentHashMap<String, AnimeRow>()

    /** Animeify's anime of this season that are a 2nd (or later) season, each as its TMDB series (else its MyAnimeList page), named with the season. */
    private suspend fun animeifySequels(): List<SearchResult> {
        val seasonWord = Regex("""(?i)(season\s*([2-9]|1[0-9])|([2-9])(nd|rd|th)\s+season|part\s*[2-9]|\bII+\b)""")
        val titles = buildList {
            var from = 0
            for (i in 0 until 4) { val pg = runCatching { container.animeify.currentSeason(from) }.getOrNull() ?: break; addAll(pg.items); if (!pg.hasMore) break; from = pg.nextFrom }
        }.filter { it.season >= 2 || (listOf(it.title) + it.alternativeTitles).any { n -> seasonWord.containsMatchIn(n) } }.distinctBy { it.id }
        val gate = kotlinx.coroutines.sync.Semaphore(4)
        return kotlinx.coroutines.coroutineScope {
            titles.map { t -> async { gate.withPermit {
                val label = if (t.season >= 2) " · الموسم ${t.season}" else ""
                val tm = runCatching { container.api.animeDetailsMatches(t).firstOrNull() }.getOrNull()
                when {
                    tm != null -> runCatching { container.api.brief(MediaType.TV, tm.id) }.getOrNull()?.let { d ->
                        tm.copy(name = (d.name ?: tm.displayTitle) + label, posterPath = d.posterPath ?: tm.posterPath, mediaType = MediaType.TV.path)
                    } ?: tm
                    t.malId != null -> runCatching { container.jikan.anime(t.malId!!) }.getOrNull()?.toSearchResult()?.let { it.copy(title = t.displayName + label) }
                    else -> null
                }
            } } }.awaitAll().filterNotNull().filter { it.posterPath != null }
        }
    }

    fun notForMe(movies: Boolean, p: com.alyoushw.watchhub.data.Pick) {
        container.recommender.notForMe(p)
        picks = picks + (movies to picks[movies].orEmpty().filter { it.item.id != p.item.id })
    }

    fun load(movies: Boolean) {
        if (!started.add(movies)) return
        val type = if (movies) MediaType.MOVIE else MediaType.TV
        val today = LocalDate.now()
        val order = if (movies) listOf("animeify", "trending", "new", "night", "ghibli", "shinkai", "companion", "cry", "fights", "gems", "legends", "world")
        else listOf("animeify", "trending", "start", "back", "today", "topseason", "soon", "done", "long", "g-isekai", "fights", "g-romance+school", "g-comedy",
            "g-mystery+psychological", "g-horror+supernatural", "g-sports", "g-slice", "g-scifi+mecha", "cry", "gems", "legends", "world", "night")
        fun publish() { rows = rows + (movies to order.mapNotNull { parts["$movies:$it"] }.filter { it.items.size >= 3 }) }
        suspend fun put(row: AnimeRow) { parts["$movies:${row.id}"] = row.copy(items = readableNames(container.api, row.items, type)); publish() }
        fun discover(extra: Map<String, String>, t: MediaType = type) = RowSource.Discover(t, ANIME_BASE + extra, false)
        suspend fun page(src: RowSource, n: Int = 1): List<SearchResult> = runCatching { container.api.page(src, n).results.filter { it.posterPath != null } }.getOrDefault(emptyList())
        suspend fun row(id: String, title: String, sub: String, icon: androidx.compose.ui.graphics.vector.ImageVector, src: RowSource, ranked: Boolean = false) =
            put(AnimeRow(id, title, sub, page(src), src, ranked, icon))
        fun isAnime(r: SearchResult) = 16 in r.genreIds && r.originalLanguage == "ja"
        // At most three rows are read at a time: a weak TV is not asked for every list at once.
        val gate = kotlinx.coroutines.sync.Semaphore(3)
        fun kotlinx.coroutines.CoroutineScope.gated(block: suspend () -> Unit) = launch { gate.withPermit { block() } }
        viewModelScope.launch {
            // «اخترنا لك»: anime like the ones you watched (TMDB's own «if you liked this» for each), with the reason; then the
            // general suggestions that are anime. Already watched and «مو لي» titles are left out.
            gated {
                val history = container.history.entries.value
                val watched = history.mapNotNull { it.tmdbId }.toSet()
                val seeds = history.filter { it.tmdbId != null && (if (movies) it.kind == WatchEntry.MOVIE else it.kind != WatchEntry.MOVIE && it.kind != WatchEntry.LIVE) }
                    .distinctBy { it.tmdbId }.take(8)
                val dismissed = runCatching { container.recommender.dismissedKeys() }.getOrDefault(emptySet())
                val found = LinkedHashMap<Int, com.alyoushw.watchhub.data.Pick>()
                kotlinx.coroutines.coroutineScope {
                    seeds.map { s -> async {
                        val id = s.tmdbId ?: return@async emptyList<com.alyoushw.watchhub.data.Pick>()
                        val name = runCatching { container.api.details(type, id) }.getOrNull()?.takeIf { d -> d.genres.any { it.id == 16 } }?.let { it.name ?: it.title }
                            ?: return@async emptyList()
                        runCatching { container.api.recommendations(type, id) }.getOrDefault(emptyList()).filter(::isAnime)
                            .map { com.alyoushw.watchhub.data.Pick(it.copy(mediaType = type.path), "لأنك شاهدت «$name»", 1.0) }
                    } }.awaitAll().flatten().forEach { p -> if (p.item.id !in found) found[p.item.id] = p }
                }
                if (container.recommender.picks.value == null) runCatching { container.recommender.refresh() }
                container.recommender.picks.value.orEmpty().filter { isAnime(it.item) && (if (movies) it.item.title != null else it.item.name != null) }
                    .forEach { p -> if (p.item.id !in found) found[p.item.id] = p }
                val list = found.values.filter { it.item.id !in watched && "${it.item.mediaType}:${it.item.id}" !in dismissed && it.item.posterPath != null }.take(30)
                val named = readableNames(container.api, list.map { it.item }, type)
                picks = picks + (movies to list.mapIndexed { i, p -> p.copy(item = named[i]) })
            }
            if (!movies) gated {
                // The anime of this season that Animeify has, ordered by their MyAnimeList score (each read from MyAnimeList).
                val titles = buildList {
                    var from = 0
                    for (i in 0 until 3) { val pg = runCatching { container.animeify.currentSeason(from) }.getOrNull() ?: break; addAll(pg.items); if (!pg.hasMore) break; from = pg.nextFrom }
                }.filter { it.malId != null }.distinctBy { it.malId }.take(30)
                val scored = titles.mapNotNull { t -> runCatching { container.jikan.anime(t.malId!!) }.getOrNull()?.takeIf { (it.score ?: 0.0) > 0 } }
                    .sortedByDescending { it.score }.map { it.toSearchResult().let { r -> r.copy(title = titles.firstOrNull { t -> t.malId == r.id }?.displayName ?: r.title) } }
                parts["$movies:animeify"] = AnimeRow("animeify", "الأفضل على أنمي فاي هذا الموسم", "أنميات الموسم الموجودة في أنمي فاي، مرتبة بتقييم MyAnimeList", scored, icon = WhIcons.Trophy)
                publish()
            }
            gated {
                // This week's trending titles on TMDB that are anime (three pages, so the row is not short).
                val r = (1..3).flatMap { n -> page(RowSource.Trending(type), n) }.filter(::isAnime).distinctBy { it.id }
                put(AnimeRow("trending", "الأكثر رواجاً هذا الأسبوع", "حسب TMDB", r, ranked = true, icon = WhIcons.Whatshot))
            }
            if (!movies) {
                gated { row("start", "ابدأ فيه الحين", "أنميات جديدة هذا الموسم ولسه بأول حلقاتها", WhIcons.Sparkle,
                    discover(mapOf("first_air_date.gte" to today.minusDays(60).toString(), "first_air_date.lte" to today.toString(), "sort_by" to "popularity.desc"))) }
                // Checked title by title: the season airing now is the 2nd or later and started within about three months.
                gated {
                    // Two sources: TMDB (the season airing now is the 2nd or later) and Animeify's anime of this season whose season is the 2nd or
                    // later (anime that TMDB lists as a new series of their own). Each Animeify one is found on TMDB by its name.
                    val tmdb = returningSeason(container.api, ANIME_BASE)
                    val sequels = animeifySequels()
                    val f: () -> (suspend (Int) -> SearchResponse) = {
                        val t = tmdb()
                        val first: suspend (Int) -> SearchResponse = { n ->
                            val r = t(n)
                            if (n != 1) r else r.copy(results = (r.results + sequels.filter { s -> r.results.none { it.id == s.id && it.type == s.type } }).distinctBy { "${it.type}:${it.id}" })
                        }
                        first
                    }
                    put(AnimeRow("back", "رجع بموسم جديد", "أي أنمي نزل له موسم ثاني أو أكثر خلال آخر ٤ شهور", firstChecked(f), icon = WhIcons.Replay, pager = f))
                }
                gated { row("topseason", "الأعلى تقييماً هذا الموسم", "أنميات تُعرض الحين بأعلى تقييم", WhIcons.Trophy,
                    discover(mapOf("air_date.gte" to today.minusDays(30).toString(), "air_date.lte" to today.toString(), "vote_count.gte" to "20", "sort_by" to "vote_average.desc"))) }
                gated { row("soon", "قريباً", "يبدأ عرضه خلال الثلاث شهور الجاية", WhIcons.CalendarMonth,
                    discover(mapOf("first_air_date.gte" to today.plusDays(1).toString(), "first_air_date.lte" to today.plusDays(90).toString(), "sort_by" to "popularity.desc"))) }
                gated {
                    // More than 100 episodes: the episode count is read from each title.
                    val f = checked(container.api, discover(mapOf("vote_count.gte" to "100", "sort_by" to "vote_count.desc"))) { (it.numberOfEpisodes ?: 0) >= 100 }
                    put(AnimeRow("long", "طويل تعيش معه", "أكثر من ١٠٠ حلقة", firstChecked(f), icon = WhIcons.Layers, pager = f))
                }
                // Genre rows, with the same genres and keywords as the «النوع» filter.
                listOf("isekai" to "إيسيكاي (عالم آخر)", "romance+school" to "رومانسي ومدرسي", "comedy" to "كوميدي يضحكك", "mystery+psychological" to "غموض ونفسي",
                    "horror+supernatural" to "رعب وخوارق", "sports" to "رياضي", "slice" to "هادئ وشريحة من الحياة", "scifi+mecha" to "خيال علمي وميكا").forEach { (key, title) ->
                    gated {
                        val g = ANIME_GENRES.firstOrNull { it.key == key } ?: return@gated
                        val params = HashMap<String, String>()
                        params["with_genres"] = (listOf(16) + g.tv).distinct().joinToString(",")
                        if (g.kw.isNotEmpty()) {
                            val ids = g.kw.map { c -> runCatching { container.api.keywordIds(c) }.getOrDefault(emptyList()) }
                            if (ids.any { it.isEmpty() }) return@gated
                            params["with_keywords"] = ids.joinToString(",") { it.joinToString("|") }
                        }
                        params["vote_count.gte"] = "50"; params["sort_by"] = "popularity.desc"
                        row("g-$key", title, "", WhIcons.Anime, discover(params))
                    }
                }
                gated { row("today", "حلقات اليوم", "الأنمي اللي تنزل له حلقة اليوم", WhIcons.CalendarMonth,
                    discover(mapOf("air_date.gte" to today.toString(), "air_date.lte" to today.toString(), "sort_by" to "popularity.desc"))) }
                gated {
                    // Finished, short (26 episodes or fewer) and well rated: the episode count is read from each title.
                    val f = checked(container.api, discover(mapOf("with_status" to "3", "vote_average.gte" to "7.5", "vote_count.gte" to "50", "sort_by" to "vote_count.desc"))) { (it.numberOfEpisodes ?: 0) in 1..26 }
                    put(AnimeRow("done", "مكتمل وتخلصه بأسبوع", "منتهي، ٢٦ حلقة أو أقل، وتقييمه ٧٫٥ أو أكثر", firstChecked(f), icon = WhIcons.CheckCircle, pager = f))
                }
            } else {
                gated { row("new", "أحدث أفلام الأنمي", "نزلت خلال السنة", WhIcons.Sparkle,
                    discover(mapOf("primary_release_date.gte" to today.minusDays(365).toString(), "primary_release_date.lte" to today.toString(), "sort_by" to "popularity.desc"))) }
                gated {
                    val ghibli = runCatching { container.api.findCompany("Studio Ghibli") }.getOrNull() ?: return@gated
                    row("ghibli", "عالم جيبلي", "أفلام استوديو جيبلي", WhIcons.Studio, discover(mapOf("with_companies" to "${ghibli.id}", "sort_by" to "popularity.desc")))
                }
                gated {
                    val shinkai = runCatching { container.api.findPerson("Makoto Shinkai") }.getOrNull() ?: return@gated
                    row("shinkai", "ماكوتو شينكاي", "مخرج «اسمك» و«سوزومي»", WhIcons.Person, discover(mapOf("with_crew" to "${shinkai.id}", "sort_by" to "popularity.desc")))
                }
                gated {
                    // Films of the most popular anime series: found by the series' name, kept only when the film's name contains it.
                    val series = page(RowSource.Discover(MediaType.TV, ANIME_BASE + mapOf("sort_by" to "popularity.desc", "vote_count.gte" to "300"), false)).take(14)
                    val gate = kotlinx.coroutines.sync.Semaphore(4)
                    val films = kotlinx.coroutines.coroutineScope {
                        series.map { s -> async { gate.withPermit {
                            val name = s.displayTitle.substringBefore(":").trim()
                            if (name.length < 3) emptyList() else runCatching { container.api.searchPage(name).results }.getOrDefault(emptyList())
                                .filter { it.type == MediaType.MOVIE && isAnime(it) && it.posterPath != null && it.displayTitle.contains(name, ignoreCase = true) }
                        } } }.awaitAll().flatten().distinctBy { it.id }
                    }
                    put(AnimeRow("companion", "أفلام تكمل مسلسلك", "أفلام أنميات مشهورة", films, icon = WhIcons.Collection))
                }
            }
            gated { row("gems", "جواهر ما يعرفها أحد", "تقييم ٨ أو أكثر من عدد قليل من المشاهدين", WhIcons.Diamond,
                discover(mapOf("vote_average.gte" to "8", "vote_count.gte" to "60", "vote_count.lte" to "600", "sort_by" to "vote_average.desc"))) }
            gated { row("legends", "أساطير لازم تشوفها", "الأعلى تقييماً في التاريخ", WhIcons.Trophy,
                discover(mapOf("vote_count.gte" to if (movies) "800" else "1500", "sort_by" to "vote_average.desc")), ranked = true) }
            gated { row("world", "الأكثر متابعة في العالم", "الأكثر تقييماً من الجمهور", WhIcons.Public, discover(mapOf("sort_by" to "vote_count.desc"))) }
            gated { row("night", "فيلم أنمي لليلة", "ساعة إلى ساعتين وتقييمه عالي", WhIcons.Movie,
                discover(mapOf("with_runtime.lte" to "120", "with_runtime.gte" to "60", "vote_average.gte" to "7.5", "vote_count.gte" to "200", "sort_by" to "popularity.desc"), MediaType.MOVIE)) }
            gated { row("cry", "قصص تبكيك", "دراما بتقييم عالي", WhIcons.Heart,
                discover(mapOf("with_genres" to "16,18", "vote_average.gte" to "7.8", "vote_count.gte" to "200", "sort_by" to "popularity.desc"))) }
            gated { row("fights", "قتالات أسطورية", "أكشن بتقييم عالي وشعبية كبيرة", WhIcons.Bolt,
                discover(mapOf("with_genres" to if (movies) "16,28" else "16,10759", "vote_average.gte" to "7.6", "vote_count.gte" to "400", "sort_by" to "popularity.desc"))) }
        }
    }
}

/**
 * The anime tab as approved: a banner of the episodes just added to Animeify (tap → its page) with «مسلسلات | أفلام» inside it,
 * then the filter pills (sort, status, genre — single and combined —, year, season, studio). With no filter: the curated rows;
 * with a filter: the filtered titles in the same page. Nothing here opens a page of other kinds of titles.
 */
@Composable
private fun AnimeHub(nav: NavHostController) {
    val container = appContainer()
    val lists = pagedLists()
    val rowsVm: AnimeRowsViewModel = viewModel { AnimeRowsViewModel(container) }
    val updates: AnimeUpdatesViewModel = viewModel { AnimeUpdatesViewModel(container.animeify, container.api) }
    LaunchedEffect(Unit) { updates.refresh() }
    var movies by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(movies) { rowsVm.load(movies) }
    var sort by rememberSaveable { mutableIntStateOf(0) }
    var status by rememberSaveable { mutableIntStateOf(0) }
    var genre by rememberSaveable { mutableStateOf<String?>(null) }
    var year by rememberSaveable { mutableStateOf<Int?>(null) }
    var season by rememberSaveable { mutableIntStateOf(0) }
    var studio by rememberSaveable { mutableStateOf<String?>(null) }
    var dialog by remember { mutableStateOf<String?>(null) }
    // A genre tapped on an anime's page arrives here as a filter.
    val asked by container.animeGenreRequest.collectAsStateWithLifecycle()
    LaunchedEffect(asked) {
        asked?.let { k ->
            container.animeGenreRequest.value = null
            val key = when (k) { "tv:10759" -> "action"; "tv:10765" -> "fantasy"; else -> k }
            ANIME_GENRES.firstOrNull { it.key == key }?.let { genre = it.key }
        }
    }
    val type = if (movies) MediaType.MOVIE else MediaType.TV
    val filtered = sort != 0 || status != 0 || genre != null || year != null || season != 0 || studio != null
    val today = LocalDate.now()
    val g = ANIME_GENRES.firstOrNull { it.key == genre }
    val filterKey = listOf(movies, sort, status, genre, year, season, studio).joinToString("|")
    val list = if (filtered) lists.custom("anime-filter:$filterKey") { page ->
        val params = buildMap {
            putAll(ANIME_BASE)
            put("with_genres", (listOf(16) + (g?.let { if (movies) it.movie else it.tv }.orEmpty())).distinct().joinToString(","))
            g?.kw?.takeIf { it.isNotEmpty() }?.let { concepts ->
                val ids = concepts.map { c -> runCatching { container.api.keywordIds(c) }.getOrDefault(emptyList()) }.filter { it.isNotEmpty() }
                if (ids.isNotEmpty()) put("with_keywords", ids.joinToString(",") { it.joinToString("|") })
            }
            put("sort_by", when (sort) { 2 -> if (movies) "primary_release_date.desc" else "first_air_date.desc"; 3 -> "vote_average.desc"; else -> "popularity.desc" })
            if (sort == 3) put("vote_count.gte", "200")
            if (sort == 2) put(if (movies) "primary_release_date.lte" else "first_air_date.lte", today.toString())
            if (sort == 1) {
                if (movies) { put("primary_release_date.gte", today.minusDays(45).toString()); put("primary_release_date.lte", today.toString()) }
                else { put("air_date.gte", today.minusDays(10).toString()); put("air_date.lte", today.toString()) }
            }
            if (!movies && status != 0) put("with_status", if (status == 1) "0" else "3")
            val y = year ?: if (season != 0) today.year else null
            if (season != 0 && y != null) {
                val from = LocalDate.of(y, (season - 1) * 3 + 1, 1)
                put(if (movies) "primary_release_date.gte" else "first_air_date.gte", from.toString())
                put(if (movies) "primary_release_date.lte" else "first_air_date.lte", from.plusMonths(3).minusDays(1).toString())
            } else if (y != null) put(if (movies) "primary_release_year" else "first_air_date_year", y.toString())
            studio?.let { n -> runCatching { container.api.findCompany(n) }.getOrNull()?.let { put("with_companies", it.id.toString()) } }
        }
        container.api.page(RowSource.Discover(type, params, false), page).let { r -> r.copy(results = readableNames(container.api, r.results, type)) }
    } else null

    fun clearFilters() { sort = 0; status = 0; genre = null; year = null; season = 0; studio = null }
    val genres = ANIME_GENRES.filter { it.kw.isNotEmpty() || (if (movies) it.movie else it.tv).isNotEmpty() }
    val years = (today.year downTo 1980).toList()
    when (dialog) {
        "sort" -> FilterSheet("الترتيب", ANIME_SORTS, sort, { sort = it }) { dialog = null }
        "status" -> FilterSheet("الحالة", ANIME_STATUS, status, { status = it }) { dialog = null }
        "genre" -> FilterSheet("النوع", listOf("الكل") + genres.map { it.label }, genres.indexOfFirst { it.key == genre } + 1,
            { i -> genre = if (i == 0) null else genres[i - 1].key }) { dialog = null }
        "year" -> FilterSheet("السنة", listOf("كل السنوات") + years.map { "$it" }, year?.let { years.indexOf(it) + 1 } ?: 0,
            { i -> year = if (i == 0) null else years[i - 1] }) { dialog = null }
        "season" -> FilterSheet("الموسم", ANIME_SEASONS, season, { season = it }) { dialog = null }
        "studio" -> FilterSheet("الاستوديو", listOf("كل الاستوديوهات") + ANIME_STUDIOS, ANIME_STUDIOS.indexOf(studio) + 1,
            { i -> studio = if (i == 0) null else ANIME_STUDIOS[i - 1] }) { dialog = null }
    }
    val header: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            AnimeEpisodesBanner(updates.latest.take(8), movies, onMovies = { movies = it; clearFilters() }) { u ->
                // Its page: the TMDB one when the match is sure, else its Animeify page.
                nav.navigate(AnimeLookup(u.title.title, u.title.title, u.title.type == "MOVIE", u.title.poster, MediaType.ANIME, u.title.malId ?: 0, u.title.malId,
                    sourceTitle = u.title).route())
            }
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item { FilterPill("الترتيب", ANIME_SORTS[sort].takeIf { sort != 0 }) { dialog = "sort" } }
                if (!movies) item { FilterPill("الحالة", ANIME_STATUS[status].takeIf { status != 0 }) { dialog = "status" } }
                item { FilterPill("النوع", g?.label) { dialog = "genre" } }
                item { FilterPill("السنة", year?.toString()) { dialog = "year" } }
                item { FilterPill("الموسم", ANIME_SEASONS[season].takeIf { season != 0 }) { dialog = "season" } }
                item { FilterPill("الاستوديو", studio) { dialog = "studio" } }
                if (filtered) item { FilterPill("✕ مسح الفلاتر", null, arrow = false) { clearFilters() } }
            }
        }
    }
    if (filtered) {
        PosterGrid(list, onOpen = { nav.openTitle(it) }, empty = "ما فيه أنمي بهذي الفلاتر", small = true) {
            item(span = { GridItemSpan(maxLineSpan) }) { Box(Modifier.bleed(12.dp)) { header() } }
        }
        return
    }
    val rows = rowsVm.rows[movies].orEmpty()
    val state = rememberLazyListState()
    val cardW = if (isTv()) 112.dp else 92.dp
    LazyColumn(Modifier.fillMaxSize().tvScrollAssist(state), state = state, contentPadding = PaddingValues(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        item(key = "head") { header() }
        // 1 · «اخترنا لك»: each card says why («لأنك شاهدت …»); long press → «مو لي».
        rowsVm.picks[movies]?.takeIf { it.isNotEmpty() }?.let { ps ->
            item(key = "foryou") { AnimePicksRow(ps, cardW, onOpen = { nav.openTitle(it) }, onNope = { rowsVm.notForMe(movies, it) }) }
        }
        // 2 · the episodes just added to Animeify (series).
        if (!movies) item(key = "latest") {
            AnimeUpdatesRow(updates, false, onOpen = { nav.navigate(it.route()) }, onOpenDetails = { t, id -> nav.openDetail(t, id) }, compact = true, heading = "آخر الحلقات المضافة")
        }
        rows.forEach { r ->
            item(key = "row-${r.id}") {
                TitleRow(title = r.title, items = r.items, subtitle = r.sub, ranked = r.ranked, cardWidth = cardW, icon = r.icon,
                    onSeeAll = r.seeAll(container, nav),
                    onOpen = { nav.openTitle(it) })
            }
        }
        if (rows.isEmpty()) items(4) {
            Column(verticalArrangement = Arrangement.spacedBy(WhDimens.sm)) {
                Skeleton(Modifier.padding(start = WhDimens.gutter).width(160.dp).height(16.dp), RoundedCornerShape(4.dp))
                PosterRowSkeleton()
            }
        }
    }
}

/** «اخترنا لك»: poster, name, and why it is suggested; long press (or held OK) → open / «مو لي». */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun AnimePicksRow(picks: List<com.alyoushw.watchhub.data.Pick>, cardW: androidx.compose.ui.unit.Dp, onOpen: (SearchResult) -> Unit, onNope: (com.alyoushw.watchhub.data.Pick) -> Unit) {
    var menu by remember { mutableStateOf<com.alyoushw.watchhub.data.Pick?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(WhIcons.Anime, contentDescription = null, tint = Gold, modifier = Modifier.size(20.dp))
            Column(Modifier.weight(1f)) {
                SectionTitle("اخترنا لك")
                Text("حسب اللي شاهدته · اضغط مطولاً على أي واحد واختر «مو لي»", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        LazyRow(contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(picks, key = { "${it.item.mediaType}:${it.item.id}" }) { p ->
                Column(Modifier.width(cardW).focusHighlight().remoteLongPress({ menu = p }, { onOpen(p.item) })
                    .then(Modifier.combinedClickable(onClick = { onOpen(p.item) }, onLongClick = { menu = p })), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Poster(p.item.posterPath, width = cardW)
                    Text(p.item.displayTitle, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(p.reason, fontSize = 10.sp, lineHeight = 13.sp, color = Gold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
    menu?.let { p ->
        AlertDialog(
            onDismissRequest = { menu = null },
            title = { Text(p.item.displayTitle, maxLines = 2, overflow = TextOverflow.Ellipsis) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    androidx.compose.material3.OutlinedButton(modifier = Modifier.fillMaxWidth().focusFrame(), onClick = { menu = null; onOpen(p.item) }) { Text("افتح") }
                    androidx.compose.material3.OutlinedButton(modifier = Modifier.fillMaxWidth().focusFrame(), onClick = { menu = null; onNope(p) }) { Text("مو لي — ما أبي مثله") }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(modifier = Modifier.focusFrame(), onClick = { menu = null }) { Text("إلغاء") } },
        )
    }
}

/** The banner: the episodes just added to Animeify, one after another (swipe, or ◀ ▶ on the remote); a tap opens its page. «مسلسلات | أفلام» sits inside it. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun AnimeEpisodesBanner(items: List<com.alyoushw.watchhub.data.AnimeifyUpdate>, movies: Boolean, onMovies: (Boolean) -> Unit, onOpen: (com.alyoushw.watchhub.data.AnimeifyUpdate) -> Unit) {
    val shape = RoundedCornerShape(20.dp)
    val pager = androidx.compose.foundation.pager.rememberPagerState { items.size.coerceAtLeast(1) }
    val scope = rememberCoroutineScope()
    Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(if (isTv()) 230.dp else 196.dp).clip(shape).background(MaterialTheme.colorScheme.surfaceContainer)) {
        if (items.isNotEmpty()) androidx.compose.foundation.pager.HorizontalPager(pager, Modifier.fillMaxSize()) { i ->
            val u = items[i]
            Box(Modifier.fillMaxSize().focusFrame(shape).clickable { onOpen(u) }
                .onPreviewKeyEvent { e ->
                    if (e.type != androidx.compose.ui.input.key.KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    when (e.key) {
                        androidx.compose.ui.input.key.Key.DirectionLeft -> { if (i < items.lastIndex) { scope.launch { pager.animateScrollToPage(i + 1) }; true } else false }
                        androidx.compose.ui.input.key.Key.DirectionRight -> { if (i > 0) { scope.launch { pager.animateScrollToPage(i - 1) }; true } else false }
                        else -> false
                    }
                }) {
                coil.compose.AsyncImage(model = u.title.poster, contentDescription = null, contentScale = ContentScale.Crop, alignment = Alignment.TopCenter, modifier = Modifier.fillMaxSize())
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.1f), Color.Black.copy(alpha = 0.55f), Color(0xF00E0D0B)))))
                Text("حلقة جديدة · أنمي فاي", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color.White,
                    modifier = Modifier.align(Alignment.TopStart).padding(12.dp).clip(RoundedCornerShape(9.dp)).background(Color(0xFF2E9E62)).padding(horizontal = 10.dp, vertical = 3.dp))
                Column(Modifier.align(Alignment.BottomStart).padding(start = 16.dp, end = 16.dp, bottom = 62.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(u.title.displayName, fontSize = 19.sp, lineHeight = 23.sp, fontWeight = FontWeight.ExtraBold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("الحلقة ${u.episode.number} · اضغط لفتح صفحته", fontSize = 12.sp, color = Color.White.copy(alpha = 0.85f), maxLines = 1)
                }
            }
        }
        if (items.size > 1) Row(Modifier.align(Alignment.BottomEnd).padding(end = 18.dp, bottom = 70.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            items.indices.forEach { i -> Box(Modifier.height(5.dp).width(if (i == pager.currentPage) 16.dp else 5.dp).clip(CircleShape).background(if (i == pager.currentPage) Gold else Color.White.copy(alpha = 0.45f))) }
        }
        Row(
            Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp).clip(RoundedCornerShape(22.dp))
                .background(Color(0xCC14120F)).border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(22.dp)).padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            listOf(false to "مسلسلات", true to "أفلام").forEach { (m, label) ->
                val on = m == movies
                val bg by androidx.compose.animation.animateColorAsState(if (on) Gold else Color.Transparent, label = "segBg")
                Box(Modifier.height(38.dp).focusFrame(RoundedCornerShape(18.dp)).clip(RoundedCornerShape(18.dp)).background(bg).clickable { onMovies(m) }.padding(horizontal = 26.dp),
                    contentAlignment = Alignment.Center) { Text(label, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, color = if (on) Color(0xFF1C1206) else Color.White) }
            }
        }
    }
}

/** The options of one filter, as chips in a sheet from the bottom (the remote walks through them); picking one closes it. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun FilterSheet(title: String, options: List<String>, selected: Int, onPick: (Int) -> Unit, onClose: () -> Unit) {
    val chosen = remember { androidx.compose.ui.focus.FocusRequester() }
    val focusAt = selected.coerceIn(0, (options.size - 1).coerceAtLeast(0))
    FilterPanel(onClose = onClose, focus = chosen) {
            Text(title, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            androidx.compose.foundation.layout.FlowRow(
                Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                options.forEachIndexed { i, o ->
                    val on = i == selected
                    val shape = RoundedCornerShape(18.dp)
                    Text(o, fontSize = 13.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal, maxLines = 1, color = if (on) Gold else MaterialTheme.colorScheme.onSurface,
                        modifier = (if (i == focusAt) Modifier.focusRequester(chosen) else Modifier).focusFrame(shape).clip(shape).background(Color(0xFF221F1B))
                            .border(1.dp, if (on) Gold else Color(0xFF2C2823), shape).clickable { onPick(i); onClose() }
                            .padding(horizontal = 14.dp, vertical = 8.dp))
                }
            }
    }
}

/** A filter pill: «النوع ▾», or its chosen value in gold («أكشن ▾»). */
@Composable
private fun FilterPill(label: String, value: String?, arrow: Boolean = true, onClick: () -> Unit) {
    val shape = RoundedCornerShape(22.dp)
    Row(
        Modifier.height(40.dp).focusFrame(shape).clip(shape).background(MaterialTheme.colorScheme.surfaceContainer)
            .border(1.5.dp, if (value != null) Gold else MaterialTheme.colorScheme.outlineVariant, shape)
            .clickable(onClick = onClick).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(value ?: label, fontSize = 13.sp, fontWeight = if (value != null) FontWeight.Bold else FontWeight.Medium, maxLines = 1,
            color = if (value != null) Gold else MaterialTheme.colorScheme.onSurface)
        if (arrow) Text("▾", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
    // The anime with an episode on that day of this week (Saturday → Friday), from TMDB's air dates: quick and always there.
    val weekStart = LocalDate.now().with(java.time.temporal.TemporalAdjusters.previousOrSame(DayOfWeek.SATURDAY))
    val date = weekStart.plusDays(day.toLong())
    val list = lists.custom("schedule:$date") { p ->
        val r = container.api.page(RowSource.Discover(MediaType.TV, ANIME_BASE + mapOf("air_date.gte" to date.toString(), "air_date.lte" to date.toString(), "sort_by" to "popularity.desc"), false), p)
        r.copy(results = readableNames(container.api, r.results, MediaType.TV))
    }
    Column(Modifier.fillMaxSize()) {
        BackTitle("جدول الأنمي الأسبوعي") { nav.popBackStack() }
        PosterGrid(list, onOpen = { nav.openTitle(it) }, empty = "ما فيه أنمي له حلقة في هذا اليوم", small = true) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.bleed(12.dp)) {
                    PillRow(DAYS.map { it.second }, day) { day = it }
                    Text("الأنمي اللي تنزل له حلقة يوم ${DAYS[day].second} ${date.dayOfMonth}/${date.monthValue}", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp))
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
    val youtube by container.settings.youtubeEnabled.collectAsStateWithLifecycle()
    val cloudState by container.cloud.state.collectAsStateWithLifecycle()
    val signedIn = cloudState is com.alyoushw.watchhub.data.CloudSync.State.SignedIn
    val tiles = buildList {
        add(MoreTile(WhIcons.Sports, "المباريات", "matches"))
        add(MoreTile(WhIcons.LiveTv, "القنوات المباشرة", "live"))
        add(MoreTile(WhIcons.Anime, "الأنمي", "anime"))
        add(MoreTile(WhIcons.CalendarMonth, "جدول الأنمي", "schedule"))
        if (xtream.any { it.isComplete }) add(MoreTile(WhIcons.Account, "حسابات IPTV", "xtream"))
        add(MoreTile(Icons.Filled.Search, "البحث", "search"))
        add(MoreTile(Icons.Filled.Favorite, "المفضلة", "watchlist"))
        add(MoreTile(WhIcons.Download, "التنزيلات", "downloads"))
        add(MoreTile(WhIcons.Schedule, "سجل المشاهدة", "watch-history"))
        if (subscriptions) add(MoreTile(WhIcons.Account, "اشتراكاتي", "subscriptions"))
        if (youtube) add(MoreTile(com.alyoushw.watchhub.player.PlayerIcons.YouTube, "يوتيوب", NextTab.YOUTUBE.route))
        if (signedIn) add(MoreTile(WhIcons.Tv, "أجهزتي", "devices"))
        add(MoreTile(WhIcons.Cast, "عرض الشاشة", "mirror"))
        add(MoreTile(Icons.Filled.Settings, "الإعدادات", "settings"))
    }
    var showDownloads by remember { mutableStateOf(false) }
    if (showDownloads) DownloadsPage(onClose = { showDownloads = false })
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
                    .background(MaterialTheme.colorScheme.surfaceContainer).clickable { if (t.route == "downloads") showDownloads = true else nav.navigate(t.route) }.padding(WhDimens.sm),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Icon(t.icon, contentDescription = null, tint = Gold, modifier = Modifier.size(WhDimens.iconLg))
                Text(t.label, fontSize = 13.sp, textAlign = TextAlign.Center, maxLines = 2, modifier = Modifier.padding(top = WhDimens.sm))
            }
        }
    }
}


/** Small circle in the header: the signed-in account's initial; tap for switch / sign out. Text only, no image loading. */
@Composable
internal fun AccountBubble(cloud: com.alyoushw.watchhub.data.CloudSync, onSettings: () -> Unit) {
    val st by cloud.state.collectAsStateWithLifecycle()
    val me = st as? com.alyoushw.watchhub.data.CloudSync.State.SignedIn
    var open by remember { mutableStateOf(false) }
    var switching by remember { mutableStateOf(false) }
    var qr by remember { mutableStateOf(false) }
    if (qr) PairingDialog(onDone = { qr = false }, onUseGoogleCode = { qr = false; onSettings() })
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    // A known account with a key switches at once; otherwise the Google sheet picks it (its PIN, if any, is asked right after).
    fun switchTo(uid: String? = null) {
        switching = false
        scope.launch {
            val done = uid != null && runCatching { cloud.switchToKnown(uid) }.getOrDefault(false)
            if (!done) runCatching { cloud.signInWithGoogle(ctx as android.app.Activity) }
                .onFailure { android.widget.Toast.makeText(ctx, it.message ?: "ما ضبط الدخول", android.widget.Toast.LENGTH_LONG).show() }
        }
    }
    if (switching) {
        val others = remember(me?.email) { cloud.knownAccounts().filter { it.email != me?.email } }
        AlertDialog(
            onDismissRequest = { switching = false },
            title = { Text("تبديل الحساب") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    others.forEach { k ->
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).focusFrame().clickable { switchTo(k.uid) }.padding(8.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Box(Modifier.size(40.dp).clip(CircleShape).background(Gold), contentAlignment = Alignment.Center) {
                                if (k.photo != null) coil.compose.AsyncImage(model = k.photo, contentDescription = null, modifier = Modifier.fillMaxSize())
                                else Text((k.name ?: k.email ?: "؟").take(1).uppercase(), fontWeight = FontWeight.Bold, color = Color.Black)
                            }
                            Column {
                                Text(k.name ?: k.email.orEmpty(), fontWeight = FontWeight.Bold)
                                if (k.name != null && k.email != null) Text(k.email, fontSize = 12.sp)
                            }
                        }
                    }
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).focusFrame().clickable { switchTo() }.padding(8.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(Modifier.size(40.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) { Text("+", fontSize = 22.sp) }
                        Text("إضافة حساب بـ Google")
                    }
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).focusFrame().clickable { switching = false; qr = true }.padding(8.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(Modifier.size(40.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) { Text("▦", fontSize = 20.sp) }
                        Text("إضافة حساب بالباركود")
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { switching = false }) { Text("إلغاء") } },
        )
    }
    val label = (me?.name?.takeIf { it.isNotBlank() } ?: me?.email).orEmpty()
    Box {
        Box(
            Modifier.padding(end = 6.dp).size(36.dp).clip(CircleShape)
                .background(if (me != null) Gold else Color.White.copy(alpha = 0.14f))
                .focusFrame()
                .clickable { if (me != null) open = true else onSettings() },
            contentAlignment = Alignment.Center,
        ) {
            if (me?.photo != null) {
                coil.compose.AsyncImage(model = me.photo, contentDescription = null, modifier = Modifier.fillMaxSize())
            } else {
                Text(
                    if (me != null) label.take(1).uppercase().ifBlank { "؟" } else "؟",
                    fontWeight = FontWeight.Bold, color = if (me != null) Color.Black else Color.White,
                )
            }
        }
        androidx.compose.material3.DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            androidx.compose.material3.DropdownMenuItem(modifier = Modifier.focusFrame(), text = { Text("تبديل الحساب") }, onClick = { open = false; switching = true })
            androidx.compose.material3.DropdownMenuItem(modifier = Modifier.focusFrame(), text = { Text("تسجيل خروج") }, onClick = { open = false; cloud.signOut() })
        }
    }
}


/** Four-box numeric PIN entry. [check] decides if the code is right; [onDone] gets true on success, false on cancel. */
@Composable
fun PinDialog(title: String, check: (String) -> Boolean, onForgot: (() -> Unit)? = null, onDone: (Boolean) -> Unit) {
    var code by remember { mutableStateOf("") }
    var wrong by remember { mutableStateOf(false) }
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    val tv = isTv()
    fun enter(v: String) {
        val d = v.filter { it.isDigit() }.take(4)
        code = d; wrong = false
        if (d.length == 4) { if (check(d)) onDone(true) else { wrong = true; code = "" } }
    }
    AlertDialog(
        onDismissRequest = { onDone(false) },
        title = { Text(title) },
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                androidx.compose.foundation.text.BasicTextField(
                    value = code,
                    onValueChange = { v -> enter(v) },
                    modifier = if (tv) Modifier else Modifier.focusRequester(focus),
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.NumberPassword),
                    decorationBox = {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            repeat(4) { i ->
                                Box(
                                    Modifier.size(46.dp).clip(RoundedCornerShape(10.dp))
                                        .background(Color.White.copy(alpha = 0.1f)),
                                    contentAlignment = Alignment.Center,
                                ) { if (i < code.length) Text("•", fontSize = 26.sp, fontWeight = FontWeight.Bold) }
                            }
                        }
                    },
                )
                if (wrong) Text("الرقم غلط", color = Color(0xFFFF6B6B), modifier = Modifier.padding(top = 8.dp))
                // TV: no keyboard pops up for the remote, so a number pad to move over and press.
                if (tv) Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(listOf("1", "2", "3"), listOf("4", "5", "6"), listOf("7", "8", "9"), listOf("⌫", "0", "")).forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            row.forEach { k ->
                                if (k.isEmpty()) Spacer(Modifier.size(56.dp, 44.dp))
                                else TextButton(
                                    onClick = { if (k == "⌫") { code = code.dropLast(1); wrong = false } else enter(code + k) },
                                    modifier = Modifier.size(56.dp, 44.dp).focusFrame().let { if (k == "1") it.focusRequester(focus) else it },
                                ) { Text(k, fontSize = 20.sp, fontWeight = FontWeight.Bold) }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            Row {
                if (onForgot != null) TextButton(onClick = onForgot) { Text("نسيت الرقم") }
                TextButton(onClick = { onDone(false) }) { Text("إلغاء") }
            }
        },
    )
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
}
