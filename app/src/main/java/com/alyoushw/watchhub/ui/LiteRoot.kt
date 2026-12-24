package com.alyoushw.watchhub.ui

import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import androidx.navigation.NavGraph.Companion.findStartDestination
import com.alyoushw.watchhub.data.XtreamKind
import androidx.compose.foundation.layout.width

/**
 * «Watch Hub IPTV»: the light copy (its own app id) with only what the IPTV accounts have — channels in their folders,
 * the accounts' films and series, «تابع المشاهدة», the Google account and its sync. No TMDB pages, matches or YouTube.
 * The same player, channel folders, sign-in and settings as the main app (shared code), so a fix there reaches both.
 */
private fun liteTabs(matches: Boolean) = listOfNotNull(
    "home" to "الرئيسية",
    "live" to "القنوات",
    "movies" to "أفلام",
    "series" to "مسلسلات",
    "anime" to "أنمي",
    ("matches" to "المباريات").takeIf { matches },
    "settings" to "الإعدادات",
)

private fun NavHostController.liteTab(route: String) = navigate(route) {
    popUpTo(graph.findStartDestination().id)
    launchSingleTop = true
}

@Composable
fun LiteRoot(nav: NavHostController = rememberNavController()) {
    val container = appContainer()
    PairApprovalDialog()
    ReloginApprovalDialog()
    CrashNotice()
    UpdateNotice()
    val savedXtream by container.settings.xtreamAccounts.collectAsStateWithLifecycle()
    LaunchedEffect(savedXtream) {
        warmFolderCache(container.xtream, savedXtream.filter { it.isComplete }, this, container.liveFolderCache)
    }
    val appContext = androidx.compose.ui.platform.LocalContext.current.applicationContext
    remember { loadAccountChoice(appContext); true }
    val complete = remember(savedXtream) { savedXtream.filter { it.isComplete } }
    var matchesOn by remember { androidx.compose.runtime.mutableStateOf(liteMatchesOn(appContext)) }
    val LiteTabs = liteTabs(matchesOn)
    var prepared by remember(complete) { androidx.compose.runtime.mutableStateOf(litePrepared(appContext, complete)) }
    LaunchedEffect(savedXtream) { warmSearchLists(appContext, container.xtream, savedXtream.filter { it.isComplete }) }
    val backStack by nav.currentBackStackEntryAsState()
    val current = backStack?.destination?.route
    val tv = isTv()
    // On the app's own background and text colours (without it «Watch Hub» was drawn black on black).
    androidx.compose.material3.Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
    if (!prepared) { LitePrepScreen(complete) { prepared = true }; return@Surface }
    Column(Modifier.fillMaxSize()) {
        if (current != null && LiteTabs.any { it.first == current }) {
            Row(
                Modifier.fillMaxWidth().then(if (tv) Modifier else Modifier.statusBarsPadding()).padding(start = 16.dp, end = 6.dp, top = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(androidx.compose.ui.text.buildAnnotatedString {
                    append("Watch Hub ")
                    pushStyle(androidx.compose.ui.text.SpanStyle(color = Gold)); append("IPTV"); pop()
                }, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1)
                Spacer(Modifier.width(10.dp))
                // Which accounts are shown (all, or the ticked ones) and the kids mode, in one button.
                LiteAccountsButton()
                Spacer(Modifier.weight(1f))
                AccountBubble(container.cloud, onSettings = { nav.liteTab("settings") })
            }
            val first = remember { FocusRequester() }
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(LiteTabs, key = { it.first }) { (route, label) ->
                    WhChip(label, current == route, modifier = if (route == "home") Modifier.focusRequester(first) else Modifier) { nav.liteTab(route) }
                }
            }
            if (tv && current == "home") LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
        }
        NavHost(navController = nav, startDestination = "home", modifier = Modifier.weight(1f).fillMaxSize()) {
            composable("home") {
                LiteStageHome(
                    onOpenSeries = { p -> nav.navigate("xtream/series/${Uri.encode(p.item.id)}?acc=${Uri.encode(p.acc.id)}") },
                    onOpenSeriesId = { sid -> nav.navigate("xtream/series/${Uri.encode(sid)}") },
                    onOpenLive = { nav.liteTab("live") },
                    onSettings = { nav.liteTab("settings") },
                    onOpenSeriesAt = { id, acc -> nav.navigate("xtream/series/${Uri.encode(id)}" + (acc?.let { "?acc=${Uri.encode(it)}" } ?: "")) },
                    onOpenAnime = { nav.navigate(it.route()) },
                )
            }
            composable("anime") { LiteAnime(onOpen = { nav.navigate(it.route()) }) }
            composable("matches") { LiteMatches() }
            composable("animeify/{lookup}", arguments = listOf(navArgument("lookup") { type = NavType.StringType })) { e ->
                val lookup = runCatching { decodeAnimeLookup(e.arguments?.getString("lookup").orEmpty()) }.getOrNull()
                if (lookup != null) AnimeSourcesScreen(lookup, onBack = { nav.popBackStack() })
                else MessageBox("تعذّر فتح صفحة الأنمي", actionLabel = "رجوع", onAction = { nav.popBackStack() })
            }
            composable("live") { XtreamLiveChannels(onOpenSettings = { nav.liteTab("settings") }) }
            composable("movies") {
                LiteCatalog(XtreamKind.MOVIE, onOpenSeries = {})
            }
            composable("series") {
                LiteCatalog(XtreamKind.SERIES, onOpenSeries = { p -> nav.navigate("xtream/series/${Uri.encode(p.item.id)}?acc=${Uri.encode(p.acc.id)}") })
            }
            composable("settings") {
                Column(Modifier.fillMaxSize()) {
                    LiteMatchesSetting(matchesOn) { matchesOn = it; setLiteMatchesOn(appContext, it) }
                    Box(Modifier.weight(1f)) {
                SettingsScreen(onOpenXtream = { nav.liteTab("movies") }, onOpenHistory = { nav.navigate("watch-history") }, onOpenTitle = { _, _ -> })
                    }
                }
            }
            composable("watch-history") { WatchHistoryScreen(onBack = { nav.popBackStack() }) }
            composable(
                "xtream/series/{id}?acc={acc}",
                arguments = listOf(
                    navArgument("id") { type = NavType.StringType },
                    navArgument("acc") { type = NavType.StringType; nullable = true; defaultValue = null },
                ),
            ) { e ->
                // Always the IPTV page itself (no TMDB page in this copy).
                XtreamSeriesEntry(
                    seriesId = e.arguments?.getString("id").orEmpty(), raw = true,
                    onBack = { nav.popBackStack() }, onOpenDetail = {}, accountId = e.arguments?.getString("acc"),
                )
            }
        }
    }
    }
}
