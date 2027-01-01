package com.alyoushw.watchhub.ui

import com.alyoushw.watchhub.data.openYouTubeVideo
import com.alyoushw.watchhub.data.MediaType
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.material3.TextButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.AlertDialog
import com.alyoushw.watchhub.data.XtreamAccount
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.async
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.border
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Spacer
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.alyoushw.watchhub.data.XtreamApi
import com.alyoushw.watchhub.data.XtreamCategory
import com.alyoushw.watchhub.data.XtreamException
import com.alyoushw.watchhub.data.XtreamItem
import com.alyoushw.watchhub.data.XtreamKind
import com.alyoushw.watchhub.data.XtreamSeries
import com.alyoushw.watchhub.data.XtreamEpisode
import com.alyoushw.watchhub.data.WatchEntry
import com.alyoushw.watchhub.player.PlayerActivity
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first

/** Channels, films and series of the user's Xtream Codes account, one category at a time. */
class XtreamViewModel(private val api: XtreamApi, start: XtreamKind = XtreamKind.LIVE) : ViewModel() {
    companion object { const val ALL = "__all__" }
    var kind by mutableStateOf(start)
        private set
    var categories by mutableStateOf<List<XtreamCategory>>(emptyList())
        private set
    var selected by mutableStateOf<String?>(null)
        private set
    var items by mutableStateOf<List<XtreamItem>>(emptyList())
        private set
    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    private var job: Job? = null

    init {
        selectKind(start)
    }

    fun selectKind(value: XtreamKind) {
        kind = value
        load(categoryId = null, reloadCategories = true)
    }

    fun selectCategory(id: String) {
        if (id == selected && items.isNotEmpty()) return
        load(categoryId = id, reloadCategories = false)
    }

    fun retry() = load(selected, reloadCategories = categories.isEmpty())

    private fun load(categoryId: String?, reloadCategories: Boolean) {
        job?.cancel()
        val k = kind
        job = viewModelScope.launch {
            loading = true
            error = null
            items = emptyList()
            if (reloadCategories) {
                categories = emptyList()
                selected = null
            }
            // Live channels have their own screen (LiveChannels).
            if (k == XtreamKind.LIVE) {
                loading = false
                return@launch
            }
            try {
                // «الكل» sits on top: one tap lists every film (or series) of the account, to search across them all.
                if (reloadCategories) categories = listOf(XtreamCategory(ALL, "🔍 الكل")) + api.categories(k)
                val id = categoryId ?: categories.firstOrNull { it.id != ALL }?.id ?: ALL
                selected = id
                items = if (id == ALL) api.all(k) else api.items(k, id)
            } catch (e: XtreamException) {
                error = e.message
            }
            loading = false
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun XtreamScreen(onOpenSeries: (String) -> Unit, onOpenSettings: () -> Unit) {
    val container = appContainer()
    var showDownloads by remember { mutableStateOf(false) }
    val account by container.settings.xtream.collectAsStateWithLifecycle()

    Scaffold(
        contentWindowInsets = WindowInsets(0),
        topBar = {
            // Phones: a slim bar; held sideways there is none at all (the tabs row carries downloads).
            val slim = !isTv()
            if (!isWideShort()) TopAppBar(
                title = { Text("IPTV", style = if (slim) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge) },
                expandedHeight = if (slim) 44.dp else androidx.compose.material3.TopAppBarDefaults.TopAppBarExpandedHeight,
                actions = {
                    IptvReloadButton()
                    androidx.compose.material3.TextButton(modifier = Modifier.focusFrame(), onClick = { showDownloads = true }) { Text("📥 التنزيلات") }
                },
            )
        },
    ) { padding ->
        if (showDownloads) DownloadsPage(onClose = { showDownloads = false })
        Box(Modifier.fillMaxSize().padding(padding)) {
            if (!account.isComplete) {
                MessageBox(
                    "أضف حساب Xtream Codes من الإعدادات عشان يطلع لك محتواه هنا",
                    actionLabel = "افتح الإعدادات",
                    onAction = onOpenSettings,
                )
            } else {
                XtreamContent(onOpenSeries, onDownloads = if (isWideShort()) ({ showDownloads = true }) else null)
            }
        }
    }
}

/** Live channels only, for the "مباشر" tab on the Home screen. */
@Composable
fun XtreamLiveChannels(onOpenSettings: () -> Unit) {
    val folderUi by appContainer().settings.liveFolderUi.collectAsStateWithLifecycle()
    if (folderUi) FolderLiveScreen() else AccountLiveChannels()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun XtreamContent(onOpenSeries: (String) -> Unit, kinds: List<XtreamKind> = XtreamKind.entries, onDownloads: (() -> Unit)? = null) {
    val container = appContainer()
    val context = LocalContext.current
    val account by container.settings.xtream.collectAsStateWithLifecycle()
    // A new login starts a fresh list.
    val reloaded by IptvReload.done.collectAsStateWithLifecycle()
    // A refresh opens the lists again on the same tab.
    val keptKind = remember { mutableStateOf(kinds.first()) }
    val vm: XtreamViewModel = viewModel(key = "xtream:${kinds.joinToString()}:${account.host}:${account.username}:$reloaded") {
        XtreamViewModel(container.xtream, if (reloaded > 0L && keptKind.value in kinds) keptKind.value else kinds.first())
    }
    LaunchedEffect(vm.kind) { keptKind.value = vm.kind }
    var filter by remember(vm.kind, vm.selected) { mutableStateOf("") }
    var itemMenu by remember { mutableStateOf<XtreamItem?>(null) }
    var downloadChoice by remember { mutableStateOf<Pair<WatchEntry, String>?>(null) }
    downloadChoice?.let { (e, u) -> DownloadChoiceDialog(e, u) { downloadChoice = null } }
    var streamShare by remember { mutableStateOf<Pair<String, String>?>(null) }
    streamShare?.let { (t, u) -> StreamShareDialog(t, u) { streamShare = null } }
    val scope = rememberCoroutineScope()

    // Long press on a film or series: share it; films can also be saved for watching offline.
    itemMenu?.let { item ->
        AlertDialog(
            onDismissRequest = { itemMenu = null },
            title = { Text(item.name, maxLines = 2, overflow = TextOverflow.Ellipsis) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(modifier = Modifier.fillMaxWidth().focusFrame(), onClick = {
                        itemMenu = null
                        scope.launch {
                            context.shareByName(container.api, item.name, if (item.kind == XtreamKind.SERIES) MediaType.TV else MediaType.MOVIE, item.tmdb?.toIntOrNull())
                        }
                    }) { Text("↗ مشاركة") }
                    if (item.kind == XtreamKind.MOVIE) {
                        OutlinedButton(modifier = Modifier.fillMaxWidth().focusFrame(), onClick = {
                            itemMenu = null
                            streamShare = item.name to container.xtream.playUrls(item, account).first()
                        }) { Text("▶ مشاركة رابط التشغيل") }
                        val e = WatchEntry.movie(item, account)
                        val saved = container.downloads.has(e.key)
                        OutlinedButton(modifier = Modifier.fillMaxWidth().focusFrame(), onClick = {
                            itemMenu = null
                            if (saved) {
                                container.downloads.remove(e.key)
                                android.widget.Toast.makeText(context, "انحذف التنزيل", android.widget.Toast.LENGTH_SHORT).show()
                            } else {
                                downloadChoice = e to container.xtream.playUrls(item, account).first()
                            }
                        }) { Text(if (saved) "🗑 احذف التنزيل" else "📥 تنزيل") }
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(modifier = Modifier.focusFrame(), onClick = { itemMenu = null }) { Text("إلغاء") } },
        )
    }

    Column(Modifier.fillMaxSize()) {
        val tabs: @Composable (Modifier) -> Unit = { mod ->
            ScrollableTabRow(selectedTabIndex = kinds.indexOf(vm.kind).coerceAtLeast(0), modifier = mod) {
                kinds.forEach { k ->
                    Tab(
                        modifier = Modifier.focusFrame(RoundedCornerShape(8.dp)),
                        selected = vm.kind == k,
                        onClick = { if (vm.kind != k) vm.selectKind(k) },
                        text = { Text(k.label) },
                    )
                }
            }
        }
        if (onDownloads != null) {
            // Held sideways: tabs, accounts and downloads share one line so the lists keep the height.
            Row(Modifier.fillMaxWidth().padding(end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                if (kinds.size > 1) tabs(Modifier.weight(1f)) else Spacer(Modifier.weight(1f))
                AccountSwitcher(Modifier.widthIn(max = 280.dp))
                IptvReloadButton()
                androidx.compose.material3.TextButton(modifier = Modifier.focusFrame(), onClick = onDownloads) { Text("📥") }
            }
        } else {
            AccountSwitcher(Modifier.padding(vertical = 6.dp))
            if (kinds.size > 1) tabs(Modifier)
        }
        if (vm.kind == XtreamKind.LIVE) {
            LiveChannels(showAccounts = false)
        } else {
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                val folderWidth = if (isTv()) (maxWidth * 0.3f).coerceIn(160.dp, 260.dp) else (maxWidth * 0.28f).coerceIn(108.dp, 190.dp)
                // Right-to-left layout: the first child sits on the right, so the folders end up on the left.
                Row(Modifier.fillMaxSize()) {
                    Column(Modifier.weight(1f).fillMaxHeight()) {
                        if (vm.items.isNotEmpty()) {
                            OutlinedTextField(
                                value = filter,
                                onValueChange = { filter = it },
                                placeholder = { Text("ابحث في هذا القسم") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp).tvTextField(), keyboardOptions = tvKeyboard(),
                            )
                        }
                        Box(Modifier.weight(1f).fillMaxWidth()) {
                        val shown = remember(vm.items, filter) {
                            val q = filter.trim()
                            if (q.isEmpty()) vm.items else vm.items.filter { it.name.contains(q, ignoreCase = true) }
                        }
                        when {
                            vm.loading -> CenteredLoading()
                            vm.error != null -> MessageBox(vm.error.orEmpty(), actionLabel = "حاول مرة ثانية", onAction = vm::retry)
                            vm.items.isEmpty() -> MessageBox("ما فيه شي في هذا القسم")
                            else -> {
                            val xtreamGridState = androidx.compose.foundation.lazy.grid.rememberLazyGridState()
                            LazyVerticalGrid(
                                columns = GridCells.Adaptive(if (isTv()) 112.dp else 88.dp),
                                modifier = Modifier.tvScrollAssist(xtreamGridState),
                                state = xtreamGridState,
                                contentPadding = PaddingValues(12.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalArrangement = Arrangement.spacedBy(14.dp),
                            ) {
                                item(span = { GridItemSpan(maxLineSpan) }) {
                                    Text(
                                        "${shown.size} ${if (vm.kind == XtreamKind.LIVE) "قناة" else "عمل"}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                items(shown, key = { "${it.kind}:${it.id}" }) { item ->
                                    XtreamCard(item, onLongClick = { if (item.kind != XtreamKind.LIVE) itemMenu = item }) {
                                        if (item.kind == XtreamKind.SERIES) {
                                            onOpenSeries(item.id)
                                        } else {
                                            PlayerActivity.start(context, container.xtream.playUrls(item, account), WatchEntry.movie(item, account))
                                        }
                                    }
                                }
                            }
                            }
                        }
                    }
                    }
                    if (vm.categories.isNotEmpty()) {
                        LazyColumn(
                            Modifier.width(folderWidth).fillMaxHeight()
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)),
                            contentPadding = PaddingValues(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            items(vm.categories, key = { it.id }) { c ->
                                val on = vm.selected == c.id
                                Text(
                                    c.name,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    fontSize = 13.sp,
                                    fontWeight = if (on) FontWeight.Bold else FontWeight.Normal,
                                    color = if (on) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.fillMaxWidth()
                                        .focusFrame(RoundedCornerShape(8.dp))
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(if (on) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
                                        .clickable { vm.selectCategory(c.id) }
                                        .padding(horizontal = 8.dp, vertical = 8.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
@OptIn(ExperimentalFoundationApi::class)
private fun XtreamCard(item: XtreamItem, onLongClick: () -> Unit = {}, onClick: () -> Unit) {
    val shape = RoundedCornerShape(8.dp)
    Column(
        Modifier
            .focusHighlight(shape)
            .clip(shape)
            .remoteLongPress(onLongClick, onClick)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(if (item.kind == XtreamKind.LIVE) 1.4f else 2f / 3f)
                .clip(shape)
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            if (item.image != null) {
                AsyncImage(
                    model = item.image,
                    contentDescription = null,
                    contentScale = if (item.kind == XtreamKind.LIVE) ContentScale.Fit else ContentScale.Crop,
                    modifier = Modifier.fillMaxSize().padding(if (item.kind == XtreamKind.LIVE) 10.dp else 0.dp),
                )
            } else {
                Text(if (item.kind == XtreamKind.LIVE) "📺" else "🎬", style = MaterialTheme.typography.titleLarge)
            }
        }
        Text(
            item.name,
            style = MaterialTheme.typography.bodySmall,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** Seasons and episodes of one series from the account. */
class XtreamSeriesViewModel(
    private val api: XtreamApi, private val seriesId: String, private val account: XtreamAccount? = null,
    private val home: XtreamAccount? = account, private val others: List<XtreamAccount> = emptyList(),
) : ViewModel() {
    var series by mutableStateOf<XtreamSeries?>(null)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    /** The account and id the episodes came from: another of my accounts when this one has none yet. */
    var usedAccount by mutableStateOf<XtreamAccount?>(null)
        private set
    var usedId by mutableStateOf(seriesId)
        private set

    init {
        load()
    }

    fun load() {
        error = null
        viewModelScope.launch {
            try {
                val first = if (account != null) api.series(seriesId, account) else api.series(seriesId)
                if (first.episodes.isNotEmpty()) { series = first; return@launch }
                val name = first.name.ifBlank { null } ?: home?.let { h ->
                    try { api.all(XtreamKind.SERIES, h).firstOrNull { it.id == seriesId }?.name }
                    catch (c: kotlinx.coroutines.CancellationException) { throw c } catch (_: Exception) { null }
                }
                val alt = name?.let { findIn(api, others, it, home?.id to seriesId) }
                if (alt != null) {
                    usedAccount = alt.first
                    usedId = alt.second
                    series = alt.third
                } else {
                    series = if (first.name.isBlank() && name != null) first.copy(name = name) else first
                }
            } catch (e: XtreamException) {
                error = e.message
            }
        }
    }
}

/** The same work in my other accounts (same name), the first one that has episodes. */
private suspend fun findIn(
    api: XtreamApi, accounts: List<XtreamAccount>, name: String, skip: Pair<String?, String>,
): Triple<XtreamAccount, String, XtreamSeries>? {
    val keys = exactKeys(name).toSet()
    val q = keys.firstOrNull() ?: return null
    for (acc in accounts) {
        try {
            for (x in api.searchLocal(XtreamKind.SERIES, q, acc)) {
                if (acc.id == skip.first && x.id == skip.second) continue
                if (exactKeys(x.name).none { it in keys }) continue
                val s = api.series(x.id, acc)
                if (s.episodes.isNotEmpty()) return Triple(acc, x.id, s)
            }
        } catch (c: kotlinx.coroutines.CancellationException) { throw c } catch (_: Exception) { }
    }
    return null
}

/**
 * An IPTV series opens on the new title page (found on TMDB by the list's own id, else by its name); the old IPTV page
 * only when it cannot be found there, or when [raw] (asked for from the new page itself).
 */
@Composable
fun XtreamSeriesEntry(seriesId: String, raw: Boolean, onBack: () -> Unit, onOpenDetail: (Int) -> Unit, accountId: String? = null) {
    val container = appContainer()
    var fallback by remember(seriesId) { mutableStateOf(raw) }
    if (!raw) LaunchedEffect(seriesId) {
        val id = try {
            val account = container.settings.xtreamAccount(accountId) ?: container.settings.xtream.value
            val item = container.xtream.all(XtreamKind.SERIES, account).firstOrNull { it.id == seriesId }
            item?.tmdb?.trim()?.toIntOrNull()?.takeIf { it > 0 }
                ?: item?.let { tmdbByName(container, it.name, com.alyoushw.watchhub.data.MediaType.TV) }
        } catch (c: kotlinx.coroutines.CancellationException) { throw c } catch (_: Exception) { null }
        if (id != null) onOpenDetail(id) else fallback = true
    }
    if (fallback) XtreamSeriesScreen(seriesId, onBack, accountId) else CenteredLoading()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun XtreamSeriesScreen(seriesId: String, onBack: () -> Unit, accountId: String? = null) {
    val container = appContainer()
    val context = LocalContext.current
    // Opened from the search's «من اشتراكاتي»: the account it was found in, else the one in use.
    val chosen = remember(accountId) { container.settings.xtreamAccount(accountId) }
    val vm: XtreamSeriesViewModel = viewModel(key = "xtream-series:$seriesId:${chosen?.id.orEmpty()}") {
        XtreamSeriesViewModel(container.xtream, seriesId, chosen, chosen ?: container.settings.xtream.value,
            container.settings.xtreamAccounts.value.filter { it.isComplete })
    }
    val series = vm.series
    val history by container.history.entries.collectAsStateWithLifecycle()
    val active by container.settings.xtream.collectAsStateWithLifecycle()
    // Played from where the episodes were found (another account when this one has none yet).
    val account = vm.usedAccount ?: chosen ?: active
    @Suppress("NAME_SHADOWING") val seriesId = vm.usedId
    val playEpisode: (XtreamEpisode) -> Unit = { ep ->
        series?.let { sr ->
            // The whole series as a queue: "الحلقة الجاية" goes on through the episodes.
            val items = sr.episodes.map { e ->
                com.alyoushw.watchhub.player.QueueItem(container.xtream.playUrls(e, account), WatchEntry.episode(account, seriesId, sr.name, sr.cover, e))
            }
            PlayerActivity.start(context, items, sr.episodes.indexOfFirst { it.id == ep.id }.coerceAtLeast(0))
        }
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0),
        topBar = {
            TopAppBar(
                title = { Text(series?.name ?: "", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(modifier = Modifier.focusFrame(), onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع")
                    }
                },
            )
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when {
                vm.error != null -> MessageBox(vm.error.orEmpty(), actionLabel = "حاول مرة ثانية", onAction = vm::load)
                series == null -> CenteredLoading()
                series.episodes.isEmpty() -> NoEpisodesPage(series)
                else -> {
                    val seasons = remember(series) { series.episodes.map { it.season }.distinct() }
                    // Where the user is in this series: the last episode played, or the next one if it was finished.
                    val resume = remember(series, history) {
                        val last = history.firstOrNull { it.kind == WatchEntry.EPISODE && it.seriesId == seriesId && it.accountId == account.id }
                        val i = series.episodes.indexOfFirst { it.id == last?.itemId }
                        when {
                            i < 0 -> null
                            last?.finished == true -> series.episodes.getOrNull(i + 1)
                            else -> series.episodes[i]
                        }
                    }
                    var season by remember(series) { mutableStateOf(resume?.season ?: seasons.first()) }
                    var markFor by remember { mutableStateOf<XtreamEpisode?>(null) }
                    val shareScope = rememberCoroutineScope()
                    var epShare by remember { mutableStateOf<Pair<String, String>?>(null) }
                    var epDownload by remember { mutableStateOf<Pair<WatchEntry, String>?>(null) }
                    var downloadAll by remember { mutableStateOf(false) }
                    // "📥 تنزيل الحلقات": this season or the whole series, into the download queue.
                    if (downloadAll) {
                        fun queue(eps: List<XtreamEpisode>) {
                            val list = eps.map { e -> WatchEntry.episode(account, seriesId, series.name, series.cover, e) to container.xtream.playUrls(e, account).first() }
                            val fresh = list.count { !container.downloads.has(it.first.key) }
                            container.downloads.startAll(list)
                            downloadAll = false
                            android.widget.Toast.makeText(
                                context,
                                if (fresh == 0) "كلها موجودة في التنزيلات" else "📥 أضفنا $fresh حلقة. تتنزّل وحدة ورا الثانية، تابعها من السهم ⬇ في الرئيسية",
                                android.widget.Toast.LENGTH_LONG,
                            ).show()
                        }
                        val thisSeason = series.episodes.filter { it.season == season }
                        AlertDialog(
                            onDismissRequest = { downloadAll = false },
                            title = { Text("تنزيل حلقات «${series.name}»") },
                            text = {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    if (seasons.size > 1) {
                                        OutlinedButton(modifier = Modifier.fillMaxWidth().focusFrame(), onClick = { queue(thisSeason) }) {
                                            Text("الموسم $season (${thisSeason.size} حلقة)")
                                        }
                                    }
                                    OutlinedButton(modifier = Modifier.fillMaxWidth().focusFrame(), onClick = { queue(series.episodes) }) {
                                        Text("كل المسلسل (${series.episodes.size} حلقة)")
                                    }
                                    Text(
                                        "تتنزّل داخل التطبيق وحدة ورا الثانية (أغلب الحسابات تسمح باتصال واحد). تقدر توقفها أو تحذفها من صفحة التنزيلات.",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            },
                            confirmButton = {},
                            dismissButton = { TextButton(modifier = Modifier.focusFrame(), onClick = { downloadAll = false }) { Text("إلغاء") } },
                        )
                    }
                    epDownload?.let { (e, u) -> DownloadChoiceDialog(e, u) { epDownload = null } }
                    epShare?.let { (t, u) -> StreamShareDialog(t, u) { epShare = null } }

                    // Long press on an episode: watched / not watched (synced like any progress).
                    markFor?.let { ep ->
                        val key = WatchEntry.keyOf(account, WatchEntry.EPISODE, ep.id)
                        val entry = history.firstOrNull { it.key == key }
                        fun markWatched(e: XtreamEpisode) {
                            val d = entry?.durationMs?.takeIf { it > 0 } ?: 1L
                            val base = entry ?: WatchEntry.episode(account, seriesId, series.name, series.cover, e)
                            container.history.save(base.copy(positionMs = d, durationMs = d, updatedAt = System.currentTimeMillis()), important = true)
                        }
                        AlertDialog(
                            onDismissRequest = { markFor = null },
                            title = { Text("الموسم ${ep.season} · الحلقة ${ep.number}") },
                            text = {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    val state = when {
                                        entry?.finished == true -> "حالتها: تم المشاهدة"
                                        entry != null && entry.durationMs > 0 -> "حالتها: جاري المشاهدة"
                                        else -> "حالتها: ما شفتها"
                                    }
                                    Text(state, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    OutlinedButton(
                                        modifier = Modifier.fillMaxWidth().focusFrame(),
                                        onClick = {
                                            markWatched(ep)
                                            markFor = null
                                        },
                                    ) { Text("✓ تم المشاهدة") }
                                    OutlinedButton(
                                        modifier = Modifier.fillMaxWidth().focusFrame(),
                                        onClick = {
                                            container.history.remove(key)
                                            markFor = null
                                        },
                                    ) { Text("لم أشاهدها") }
                                    OutlinedButton(
                                        modifier = Modifier.fillMaxWidth().focusFrame(),
                                        onClick = {
                                            markFor = null
                                            shareScope.launch { context.shareByName(container.api, series.name, MediaType.TV) }
                                        },
                                    ) { Text("↗ مشاركة المسلسل") }
                                    OutlinedButton(
                                        modifier = Modifier.fillMaxWidth().focusFrame(),
                                        onClick = {
                                            markFor = null
                                            epShare = "${series.name} · الموسم ${ep.season} · الحلقة ${ep.number}" to container.xtream.playUrls(ep, account).first()
                                        },
                                    ) { Text("▶ مشاركة رابط الحلقة") }
                                    val epEntry = WatchEntry.episode(account, seriesId, series.name, series.cover, ep)
                                    val saved = container.downloads.has(epEntry.key)
                                    OutlinedButton(
                                        modifier = Modifier.fillMaxWidth().focusFrame(),
                                        onClick = {
                                            markFor = null
                                            if (saved) {
                                                container.downloads.remove(epEntry.key)
                                                android.widget.Toast.makeText(context, "انحذف التنزيل", android.widget.Toast.LENGTH_SHORT).show()
                                            } else {
                                                epDownload = epEntry to container.xtream.playUrls(ep, account).first()
                                            }
                                        },
                                    ) { Text(if (saved) "🗑 احذف التنزيل" else "📥 تنزيل الحلقة") }
                                }
                            },
                            confirmButton = {},
                            dismissButton = { TextButton(modifier = Modifier.focusFrame(), onClick = { markFor = null }) { Text("إلغاء") } },
                        )
                    }
                    val seriesListState = androidx.compose.foundation.lazy.rememberLazyListState()
                    val d = rememberSeriesDims()
                    LazyColumn(
                        Modifier.tvScrollAssist(seriesListState),
                        state = seriesListState,
                        contentPadding = PaddingValues(bottom = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        // The same top as a title page: the picture across the width with the name on it.
                        item(key = "hero") {
                            val bg = MaterialTheme.colorScheme.background
                            Box(Modifier.fillMaxWidth().height(d.heroH)) {
                                AsyncImage(
                                    model = series.backdrop ?: series.cover, contentDescription = null,
                                    contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize(),
                                )
                                Box(Modifier.matchParentSize().background(androidx.compose.ui.graphics.Brush.verticalGradient(
                                    0f to Color.Transparent, 0.45f to bg.copy(alpha = 0.25f), 1f to bg)))
                                Text(series.name, fontSize = d.title, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
                                    lineHeight = d.title * 1.25f, maxLines = 2, overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = d.side).padding(bottom = 10.dp))
                            }
                        }
                        item(key = "actions") {
                            SeriesColumn(d) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                    val first = resume ?: series.episodes.first()
                                    Button(
                                        onClick = { playEpisode(first) },
                                        colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Color(0xFF1C1206)),
                                        modifier = Modifier.weight(1f).heightIn(min = if (d.tv) 56.dp else 52.dp).focusFrame(),
                                    ) {
                                        Icon(Icons.Filled.PlayArrow, contentDescription = null)
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            if (resume != null) "كمّل · الموسم ${first.season} الحلقة ${first.number}" else "تشغيل · الموسم ${first.season} الحلقة ${first.number}",
                                            fontWeight = FontWeight.Bold, fontSize = d.body, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    androidx.compose.material3.OutlinedIconButton(
                                        onClick = { downloadAll = true },
                                        modifier = Modifier.size(if (d.tv) 56.dp else 52.dp).focusFrame(CircleShape),
                                    ) { Icon(WhIcons.Download, contentDescription = "تنزيل الحلقات") }
                                }
                                Spacer(Modifier.height(12.dp))
                                val count = if (seasons.size == 1) "موسم واحد" else "${seasons.size} مواسم"
                                Text(listOfNotNull("مسلسل", series.year, count, "من اشتراكاتي").joinToString("  ·  "),
                                    fontSize = d.small, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                series.genre?.let {
                                    Text(it.split(',', '/', '،').map { g -> g.trim() }.filter { g -> g.isNotEmpty() }.take(4).joinToString("  ·  "),
                                        fontSize = d.small, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
                                }
                                series.rating?.let {
                                    Spacer(Modifier.height(10.dp))
                                    RatingChip("التقييم", Gold, String.format(java.util.Locale.US, "%.1f", it), d)
                                }
                            }
                        }
                        // The story (translated when the account wrote it in English), the cast, the trailer.
                        item(key = "story") {
                            SeriesColumn(d) {
                                SeriesSection("القصة", d)
                                val plot = series.plot?.takeIf { it.isNotBlank() }
                                if (plot == null) Text("ما فيه وصف لهذا العمل في الاشتراك.", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = d.body)
                                else TranslatedText(plot, isEnglish = !hasArabic(plot), style = MaterialTheme.typography.bodyLarge)
                                series.cast?.let { Text("بطولة: $it", fontSize = d.small, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 10.dp)) }
                                series.director?.let { Text("إخراج: $it", fontSize = d.small, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp)) }
                                series.trailer?.let { v ->
                                    OutlinedButton(
                                        onClick = {
                                            context.openYouTubeVideo(v)
                                        },
                                        modifier = Modifier.padding(top = 10.dp).focusFrame(),
                                    ) {
                                        Icon(WhIcons.Trailer, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("الإعلان")
                                    }
                                }
                                SeriesSection("الحلقات", d)
                            }
                        }
                        if (seasons.size > 1) {
                            item {
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(horizontal = d.side)) {
                                    items(seasons) { s ->
                                        FilterChip(
                                            modifier = Modifier.focusFrame(),
                                            selected = season == s,
                                            onClick = { season = s },
                                            label = { Text("الموسم $s") },
                                        )
                                    }
                                }
                            }
                        }
                        items(series.episodes.filter { it.season == season }, key = { it.id }) { ep ->
                            val watched = history.firstOrNull { it.key == WatchEntry.keyOf(account, WatchEntry.EPISODE, ep.id) }
                            SeriesColumn(d) {
                                EpisodeRow(
                                    ep,
                                    watched,
                                    current = ep.id == resume?.id && watched?.finished != true,
                                    onLongClick = { markFor = ep },
                                ) { playEpisode(ep) }
                            }
                        }
                    }
                }
            }
        }
    }
}

private data class XtreamWatchChoice(val account: XtreamAccount, val item: XtreamItem, val category: String?)
@kotlinx.serialization.Serializable
private data class FoundMemo(val account: String, val item: XtreamItem, val category: String? = null)
private val foundListSerializer = kotlinx.serialization.builtins.ListSerializer(FoundMemo.serializer())

/** What each title page found in my accounts, while the app runs: scrolling away and back (or reopening) needs no new search. */
private object FoundNow {
    val map = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, List<XtreamWatchChoice>>>()
    /** busy: still searching; unsure: an account could not be checked (its server or the internet failed). */
    data class State(val busy: Boolean, val list: List<XtreamWatchChoice>, val unsure: Boolean = false)
    val live = java.util.concurrent.ConcurrentHashMap<String, kotlinx.coroutines.flow.MutableStateFlow<State>>()
    val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Default)
    init { com.alyoushw.watchhub.data.MemoryTrim.register { map.clear() } }
}
/** The versions the title page found in my accounts (for the bell: what is there already is not «new»). */
internal fun foundVersionsFor(isSeries: Boolean, tmdbId: Int): List<String> {
    val prefix = "${if (isSeries) "s" else "m"}:$tmdbId:"
    return FoundNow.map.entries.filter { it.key.startsWith(prefix) }.flatMap { e ->
        e.value.second.map { com.alyoushw.watchhub.data.TitleAlerts.version(it.account.id, it.item) }
    }.distinct()
}

/** A search is done again only after this long (new versions added to an account). */
private const val FOUND_FRESH_MS = 6 * 3600_000L

/** A title page opens every matching account version for selection before playback. */
@Composable
fun XtreamWatchButton(
    isSeries: Boolean,
    tmdbId: Int,
    titles: List<String>,
    year: String?,
    onOpenSeries: (String) -> Unit,
    /** Raised by the page's top «مشاهدة»: one copy plays (a series opens), several are offered, none calls [onNotFound]. */
    watchNow: Int = 0,
    onWatchDone: () -> Unit = {},
    onNotFound: () -> Unit = {},
    /** false: only the search and the copies' window, no button of its own (the page's top «مشاهدة» drives it). */
    showButton: Boolean = true,
    /** The copies' window: its title, the play button's words, and the account picked first (marked «آخر مرة»). */
    chooseTitle: String = "اختر المصدر",
    playText: String = "تشغيل من",
    preferAccount: String? = null,
    /** «كمّل»: given the single copy's account id (null for none), true when the page played it itself. */
    resumeOne: ((String?) -> Boolean)? = null,
) {
    val container = appContainer()
    val context = LocalContext.current
    val accounts by container.settings.xtreamAccounts.collectAsStateWithLifecycle()
    val usable = accounts.filter { it.isComplete }
    if (usable.isEmpty()) {
        LaunchedEffect(watchNow) { if (watchNow > 0) { if (resumeOne?.invoke(null) != true) onNotFound(); onWatchDone() } }
        return
    }

    val memoKey0 = "${if (isSeries) "s" else "m"}:$tmdbId:${usable.joinToString(",") { it.id }}"
    val now0 = FoundNow.map[memoKey0]?.takeIf { System.currentTimeMillis() - it.first < FOUND_FRESH_MS }?.second
    var searching by remember(isSeries, tmdbId, titles, year, usable) { mutableStateOf(now0 == null) }
    var matches by remember(isSeries, tmdbId, titles, year, usable) { mutableStateOf(now0.orEmpty()) }
    var chooseVersion by remember(isSeries, tmdbId, titles, year, usable) { mutableStateOf(false) }
    // An account that could not be checked is not «not there»: the page says so and offers to try again.
    var unsure by remember(isSeries, tmdbId, titles, year, usable) { mutableStateOf(false) }
    var retry by remember { mutableIntStateOf(0) }
    // What was found last time is shown at once (kept on the phone), then checked again quietly.
    val memo = remember { context.getSharedPreferences("xtream_found", android.content.Context.MODE_PRIVATE) }
    val memoKey = "${if (isSeries) "s" else "m"}:$tmdbId:${usable.joinToString(",") { it.id }}"
    LaunchedEffect(isSeries, tmdbId, titles, year, usable, retry) {
        if (retry > 0) { FoundNow.map.remove(memoKey); memo.edit().remove("$memoKey@at").apply(); unsure = false; searching = true }
        // Found a moment ago (this page, scrolled away and back): nothing to search.
        if (FoundNow.map[memoKey]?.let { System.currentTimeMillis() - it.first < FOUND_FRESH_MS } == true) { searching = false; return@LaunchedEffect }
        // Searched on this device in the last hours: shown at once and not searched again.
        val savedAt = memo.getLong("$memoKey@at", 0L)
        val saved = runCatching {
            memo.getString(memoKey, null)?.let { kotlinx.serialization.json.Json.decodeFromString(foundListSerializer, it) }
                ?.mapNotNull { f -> usable.firstOrNull { it.id == f.account }?.let { XtreamWatchChoice(it, f.item, f.category) } }
        }.getOrNull()
        if (saved != null && System.currentTimeMillis() - savedAt in 0 until FOUND_FRESH_MS) {
            matches = saved; searching = false
            FoundNow.map[memoKey] = savedAt to saved
            return@LaunchedEffect
        }
        if (!saved.isNullOrEmpty()) { matches = saved; searching = false }
        // The search itself runs apart from the page: scrolling it out of sight no longer stops it and starts it over.
        val flow = FoundNow.live.getOrPut(memoKey) {
            kotlinx.coroutines.flow.MutableStateFlow(FoundNow.State(true, saved.orEmpty())).also { f ->
                FoundNow.scope.launch {
                    val kind = if (isSeries) XtreamKind.SERIES else XtreamKind.MOVIE
                    // Each account shows its result as soon as it has it (a slow account no longer holds up the others).
                    val parts = arrayOfNulls<List<XtreamWatchChoice>>(usable.size)
                    val failed = BooleanArray(usable.size)
                    try {
                        coroutineScope {
                            usable.forEachIndexed { i, acc ->
                                launch {
                                    parts[i] = try {
                                        val found = container.xtream.findMatches(kind, tmdbId, titles, year, acc)
                                        val categories = if (found.size > 1) try {
                                            container.xtream.categoryNames(kind, acc)
                                        } catch (_: XtreamException) { emptyMap() } else emptyMap()
                                        found.map { XtreamWatchChoice(acc, it, categories[it.categoryId]) }
                                    } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { failed[i] = true; emptyList() }
                                    // While checking, the kept result stays on screen until every account has answered.
                                    if (parts.all { it != null } || saved.isNullOrEmpty()) f.value = FoundNow.State(true, parts.filterNotNull().flatten())
                                }
                            }
                        }
                        val all = parts.filterNotNull().flatten()
                        val doubt = failed.any { it }
                        // Kept only when every account really answered: a failed check is never saved as «not there».
                        if (!doubt) {
                            FoundNow.map[memoKey] = System.currentTimeMillis() to all
                            // A bell on this title learns what is already there (no notice for it).
                            container.titleAlerts.addKnown(if (isSeries) "tv" else "movie", tmdbId,
                                all.map { com.alyoushw.watchhub.data.TitleAlerts.version(it.account.id, it.item) })
                            runCatching {
                                memo.edit().putString(memoKey, kotlinx.serialization.json.Json.encodeToString(foundListSerializer,
                                    all.map { FoundMemo(it.account.id, it.item, it.category) })).putLong("$memoKey@at", System.currentTimeMillis()).apply()
                            }
                        }
                        f.value = FoundNow.State(false, all.ifEmpty { if (doubt) saved.orEmpty() else all }, doubt)
                    } finally {
                        if (f.value.busy) f.value = FoundNow.State(false, parts.filterNotNull().flatten().ifEmpty { saved.orEmpty() }, true)
                        FoundNow.live.remove(memoKey)
                    }
                }
            }
        }
        flow.collect { st ->
            if (st.list.isNotEmpty() || !st.busy) matches = st.list
            searching = st.busy && matches.isEmpty()
            unsure = !st.busy && st.unsure
        }
    }

    fun play(choice: XtreamWatchChoice) {
        chooseVersion = false
        val (acc, found) = choice
        if (found.kind == XtreamKind.SERIES) {
            container.settings.setActiveXtream(acc.id)
            onOpenSeries(found.id)
        } else {
            PlayerActivity.start(context, container.xtream.playUrls(found, acc), WatchEntry.movie(found, acc, tmdbId))
        }
    }

    // The top «مشاهدة»: waits for the accounts' answer if it is still coming, then plays or offers the copies.
    LaunchedEffect(watchNow) {
        if (watchNow <= 0) return@LaunchedEffect
        if (searching) {
            android.widget.Toast.makeText(context, if (usable.size > 1) "نبحث في حساباتك…" else "نبحث في حسابك…", android.widget.Toast.LENGTH_SHORT).show()
            androidx.compose.runtime.snapshotFlow { searching }.first { !it }
        }
        when {
            matches.size <= 1 && resumeOne?.invoke(matches.firstOrNull()?.account?.id) == true -> Unit
            matches.isEmpty() -> onNotFound()
            matches.size == 1 -> play(matches.first())
            else -> chooseVersion = true
        }
        onWatchDone()
    }

    if (chooseVersion) {
        // Source first: the accounts as tiles, then only that account's versions, then one play button.
        val byAccount = remember(matches) { matches.groupBy { it.account.id } }
        var pickedAccount by remember(matches) { mutableStateOf(preferAccount?.takeIf { it in byAccount } ?: matches.firstOrNull()?.account?.id) }
        val versions = byAccount[pickedAccount].orEmpty()
        var pickedKey by remember(pickedAccount, matches) { mutableStateOf(versions.firstOrNull()?.let { "${it.account.id}:${it.item.id}" }) }
        val chosen = versions.firstOrNull { "${it.account.id}:${it.item.id}" == pickedKey } ?: versions.firstOrNull()
        val firstFocus = remember { FocusRequester() }
        LaunchedEffect(Unit) { withFrameNanos { }; runCatching { firstFocus.requestFocus() } }
        AlertDialog(
            onDismissRequest = { chooseVersion = false },
            title = { Text(chooseTitle) },
            text = {
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 460.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            itemsIndexed(byAccount.entries.toList(), key = { _, e -> e.key }) { i, (id, list) ->
                                val on = id == pickedAccount
                                val shape = RoundedCornerShape(14.dp)
                                Column(
                                    Modifier.width(104.dp).then(if (i == 0) Modifier.focusRequester(firstFocus) else Modifier).focusFrame(shape).clip(shape)
                                        .background(if (on) Gold else MaterialTheme.colorScheme.surfaceVariant)
                                        .clickable { pickedAccount = id }.padding(horizontal = 6.dp, vertical = 12.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                ) {
                                    Text(list.first().account.label, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                        color = if (on) Color(0xFF1C1206) else MaterialTheme.colorScheme.onSurface)
                                    Text((if (list.size == 1) "نسخة" else "${list.size} نسخ") + if (id == preferAccount) " · آخر مرة" else "", fontSize = 11.sp,
                                        color = if (on) Color(0xFF1C1206) else MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                    item { Text("النسخ", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    items(versions, key = { "${it.account.id}:${it.item.id}" }) { choice ->
                        val key = "${choice.account.id}:${choice.item.id}"
                        val on = key == pickedKey
                        val shape = RoundedCornerShape(14.dp)
                        Column(
                            Modifier.fillMaxWidth().focusFrame(shape).clip(shape).background(MaterialTheme.colorScheme.surfaceVariant)
                                .then(if (on) Modifier.border(2.dp, Gold, shape) else Modifier)
                                .clickable { pickedKey = key }.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(choice.item.name, fontWeight = FontWeight.Bold, color = if (on) Gold else MaterialTheme.colorScheme.onSurface)
                            val meta = listOfNotNull(choice.category, choice.item.year).joinToString(" · ")
                            if (meta.isNotBlank()) Text(meta, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    item {
                        Button(
                            onClick = { chosen?.let { play(it) } }, enabled = chosen != null,
                            colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Color(0xFF1C1206)),
                            modifier = Modifier.fillMaxWidth().height(48.dp).focusFrame(),
                        ) {
                            Icon(Icons.Filled.PlayArrow, contentDescription = null)
                            Text("  $playText ${chosen?.account?.label ?: ""}", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { chooseVersion = false }, modifier = Modifier.focusFrame()) { Text("إغلاق") } },
        )
    }

    if (!showButton) return
    val colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Color(0xFF1C1206))
    when {
        searching && matches.isEmpty() -> Button(onClick = {}, enabled = false, colors = colors, modifier = Modifier.height(44.dp)) {
            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(8.dp))
            Text(if (usable.size > 1) "نبحث في حساباتك…" else "نبحث في حسابك…")
        }
        matches.isEmpty() && unsure -> OutlinedButton(onClick = { retry++ }, modifier = Modifier.height(44.dp).focusFrame()) {
            Icon(Icons.Filled.Refresh, contentDescription = null)
            Spacer(Modifier.width(6.dp))
            Text("تعذّر التحقق من حساباتك · أعد المحاولة")
        }
        matches.isEmpty() -> Button(onClick = {}, enabled = false, colors = colors, modifier = Modifier.height(44.dp)) {
            Text(if (usable.size > 1) "مو موجود في حساباتك" else "مو موجود في حسابك")
        }
        else -> Button(
            onClick = { if (matches.size > 1) chooseVersion = true else play(matches.single()) },
            colors = colors, modifier = Modifier.height(44.dp).focusFrame(),
        ) {
            Icon(Icons.Filled.PlayArrow, contentDescription = null)
            Spacer(Modifier.width(6.dp))
            Text((if (usable.size > 1) "مشاهدة في حساباتي" else "مشاهدة في حسابي") +
                if (matches.size > 1) " · ${matches.size} نسخ" else "", fontWeight = FontWeight.Bold)
        }
    }
}

/** An episode in the list: gold frame and "تشاهدها" while in progress, faded with ✓ once finished. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun EpisodeRow(ep: XtreamEpisode, watched: WatchEntry?, current: Boolean, onLongClick: () -> Unit, onClick: () -> Unit) =
    EpisodePlaybackRow("الحلقة ${ep.number}", ep.title, ep.image, watched, current, onLongClick, onClick)

/** Shared episode card for IPTV and Animeify, with identical styling and focus behavior. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun EpisodePlaybackRow(
    label: String, title: String, image: String?, watched: WatchEntry?, current: Boolean,
    onLongClick: () -> Unit, onClick: () -> Unit,
) {
    val finished = watched?.finished == true
    val shape = RoundedCornerShape(12.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .focusHighlight(shape)
            .clip(shape)
            .background(if (current) Gold.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surfaceVariant)
            .border(if (current) 2.dp else 0.dp, if (current) Gold else Color.Transparent, shape)
            .remoteLongPress(onLongClick, onClick)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .graphicsLayer { alpha = if (finished) 0.55f else 1f }
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            Modifier.size(width = 112.dp, height = 63.dp).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surface),
            contentAlignment = Alignment.Center,
        ) {
            if (image != null) {
                AsyncImage(model = image, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            }
            Box(
                Modifier.size(30.dp).clip(CircleShape).background(if (finished) Color(0xFF2E7D4F) else Color.Black.copy(alpha = 0.55f)),
                contentAlignment = Alignment.Center,
            ) {
                if (finished) Text("✓", color = Color.White, fontWeight = FontWeight.Bold) else Icon(Icons.Filled.PlayArrow, null, tint = Color.White, modifier = Modifier.size(18.dp))
            }
            if (watched != null && !finished) ProgressStrip(watched, Modifier.align(Alignment.BottomCenter))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.secondary)
                when {
                    finished -> Tag("✓ خلصتها", Color(0xFF2E7D4F))
                    current || (watched != null && watched.durationMs > 0) -> Tag("▶ تشاهدها", Gold, dark = true)
                }
            }
            Text(title, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (watched != null && !finished && watched.durationMs > 0) {
                Text(
                    "وصلت ${com.alyoushw.watchhub.player.formatTime(watched.positionMs)} من ${com.alyoushw.watchhub.player.formatTime(watched.durationMs)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun Tag(text: String, color: Color, dark: Boolean = false) {
    Text(
        text,
        fontSize = 11.sp,
        fontWeight = FontWeight.Bold,
        color = if (dark) Color(0xFF1C1206) else Color.White,
        modifier = Modifier.clip(RoundedCornerShape(5.dp)).background(color).padding(horizontal = 6.dp, vertical = 1.dp),
    )
}

/** Chips to pick which Xtream account the channels / films / series screens show (only with 2+). */
@Composable
fun AccountSwitcher(modifier: Modifier = Modifier) {
    val container = appContainer()
    val accounts by container.settings.xtreamAccounts.collectAsStateWithLifecycle()
    val active by container.settings.xtream.collectAsStateWithLifecycle()
    if (accounts.size < 2) return
    LazyRow(modifier, contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(accounts, key = { it.id }) { acc ->
            FilterChip(
                modifier = Modifier.focusFrame(),
                selected = acc.id == active.id,
                onClick = { container.settings.setActiveXtream(acc.id) },
                label = { Text(acc.label, maxLines = 1) },
            )
        }
    }
}

/** Thin gold bar along the bottom of a thumbnail: how much of it was watched. */
@Composable
fun ProgressStrip(entry: WatchEntry, modifier: Modifier = Modifier) {
    if (entry.isLive || entry.durationMs <= 0) return
    Box(modifier.fillMaxWidth().height(4.dp).background(Color.Black.copy(alpha = 0.55f))) {
        Box(Modifier.fillMaxWidth(entry.progress).height(4.dp).background(Gold))
    }
}

/** "تابع المشاهدة": channels, films and episodes played lately, resuming where the user stopped. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ContinueWatchingRow(
    onOpenSeries: (String) -> Unit,
    /** Which kinds this row shows: episodes on the series tab, films on the films tab. */
    kinds: Set<String> = setOf(WatchEntry.EPISODE, WatchEntry.MOVIE),
    onOpenTitle: (MediaType, Int) -> Unit = { _, _ -> },
    onOpenLive: () -> Unit = {},
    onOpenAnime: ((WatchEntry) -> Unit)? = null,
    animeMovies: Boolean? = null,
    /** When set, a tap opens the episode (or film) page instead of playing at once. */
    onOpenEpisode: ((WatchEntry) -> Unit)? = null,
) {
    val container = appContainer()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val accounts by container.settings.xtreamAccounts.collectAsStateWithLifecycle()
    val entries by container.history.entries.collectAsStateWithLifecycle()
    val hidden by container.history.continueHidden.collectAsStateWithLifecycle()
    var menuFor by remember { mutableStateOf<WatchEntry?>(null) }
    var reportFor by remember { mutableStateOf<WatchEntry?>(null) }
    reportFor?.let { ReportDialog(reportContextFor(it)) { reportFor = null } }
    var streamShare by remember { mutableStateOf<Pair<String, String>?>(null) }
    streamShare?.let { (t, u) -> StreamShareDialog(t, u) { streamShare = null } }
    val list = remember(entries, hidden, accounts, kinds, animeMovies) {
        val ids = accounts.map { it.id }.toSet()
        container.history.continueList().filter { e ->
            e.kind in kinds && if (e.animeRef != null) {
                animeMovies == null || (e.animeRef.type == "MOVIE") == animeMovies
            } else if (e.fourURef != null) false else if (e.sourceRef != null) true else e.accountId in ids
        }.take(20)
    }
    if (list.isEmpty()) return

    /** An anime's page on TMDB (never MyAnimeList), found by its name. */
    fun openAnimeOnTmdb(e: WatchEntry) {
        val ref = e.animeRef ?: return
        scope.launch {
            val hit = findAnimeOnTmdb(container.api, e.title, movie = ref.type == "MOVIE")
            if (hit != null) onOpenTitle(if (ref.type == "MOVIE") MediaType.MOVIE else MediaType.TV, hit.id)
            else android.widget.Toast.makeText(context, "ما لقينا صفحة «${e.title}» في المنصة", android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    fun openAnime(e: WatchEntry) {
        if (onOpenAnime != null) onOpenAnime(e)
        else e.animeRef?.let { ref ->
            val known = MediaType.fromPath(ref.detailType)
            if (known != null && known != MediaType.ANIME) onOpenTitle(known, ref.detailId) else openAnimeOnTmdb(e)
        }
    }

    fun openSeries(e: WatchEntry) {
        e.fourURef?.let { ref ->
            if (ref.detailId != null) { onOpenTitle(MediaType.fromPath(ref.detailType.orEmpty()) ?: MediaType.TV, ref.detailId); return }
        }
        e.sourceRef?.let { onOpenTitle(it.query.type, it.query.tmdbId); return }
        if (e.animeRef != null) { openAnime(e); return }
        e.accountId?.let { container.settings.setActiveXtream(it) }
        e.seriesId?.let(onOpenSeries)
    }

    /** The title's page on the platform side (TMDB): its known id, else found by its name. */
    fun openPlatformPage(e: WatchEntry) {
        e.fourURef?.let { ref ->
            if (ref.detailId != null) { onOpenTitle(MediaType.fromPath(ref.detailType.orEmpty()) ?: MediaType.TV, ref.detailId); return }
        }
        e.sourceRef?.let { onOpenTitle(it.query.type, it.query.tmdbId); return }
        e.animeRef?.let { ref ->
            val known = MediaType.fromPath(ref.detailType)
            if (known != null && known != MediaType.ANIME) { onOpenTitle(known, ref.detailId); return }
            openAnimeOnTmdb(e)
            return
        }
        val type = if (e.kind == WatchEntry.EPISODE) MediaType.TV else MediaType.MOVIE
        val known = e.tmdbId
        if (known != null && type == MediaType.MOVIE) {
            onOpenTitle(type, known)
            return
        }
        scope.launch {
            val name = XtreamApi.normalizeTitle(e.title)
            val hit = runCatching { container.api.search(name).firstOrNull { it.type == type } }.getOrNull()
            if (hit != null) {
                onOpenTitle(type, hit.id)
            } else {
                android.widget.Toast.makeText(context, "ما لقينا صفحة «$name» في المنصة", android.widget.Toast.LENGTH_SHORT).show()
            }
        }
    }

    // Long press: open the title's own page, or drop it from the row.
    menuFor?.let { e ->
        val openLabel = if (e.fourURef != null && e.kind != WatchEntry.LIVE) "معلومات العمل · 4U" else if (e.sourceRef != null) "الحلقات ومعلومات العمل" else when (e.kind) {
            WatchEntry.ANIME -> "المواسم والحلقات · أنمي فاي"
            WatchEntry.EPISODE -> "حلقات المسلسل في الحساب"
            WatchEntry.MOVIE -> "معلومات الفيلم (المنصة)"
            else -> "افتح القنوات المباشرة"
        }
        AlertDialog(
            onDismissRequest = { menuFor = null },
            title = { Text(e.title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!(com.alyoushw.watchhub.BuildConfig.IS_LITE && e.kind == WatchEntry.MOVIE && e.sourceRef == null && e.fourURef == null)) OutlinedButton(
                        modifier = Modifier.fillMaxWidth().focusFrame(),
                        onClick = {
                            menuFor = null
                            when (e.kind) {
                                WatchEntry.ANIME -> openAnime(e)
                                WatchEntry.EPISODE -> openSeries(e)
                                WatchEntry.LIVE -> {
                                    e.accountId?.let { container.settings.setActiveXtream(it) }
                                    onOpenLive()
                                }
                                else -> openPlatformPage(e)
                            }
                        },
                    ) { Text(openLabel) }
                    if ((e.kind == WatchEntry.EPISODE || e.kind == WatchEntry.ANIME) && e.sourceRef == null && !com.alyoushw.watchhub.BuildConfig.IS_LITE) {
                        OutlinedButton(
                            modifier = Modifier.fillMaxWidth().focusFrame(),
                            onClick = {
                                menuFor = null
                                openPlatformPage(e)
                            },
                        ) { Text("صفحة المسلسل (المنصة)") }
                    }
                    if (e.sourceRef == null && e.fourURef == null) {
                        OutlinedButton(
                            modifier = Modifier.fillMaxWidth().focusFrame(),
                            onClick = {
                                menuFor = null
                                if (e.animeRef != null) scope.launch {
                                    try { streamShare = e.title to container.animeify.resolve(e.animeRef) }
                                    catch (x: com.alyoushw.watchhub.data.AnimeifyException) {
                                        android.widget.Toast.makeText(context, x.message, android.widget.Toast.LENGTH_LONG).show()
                                    }
                                } else container.xtream.playUrls(e).firstOrNull()?.let { streamShare = e.title to it }
                            },
                        ) { Text("▶ مشاركة رابط التشغيل") }
                    }
                    if (e.kind != WatchEntry.LIVE && e.sourceRef == null && e.fourURef == null) {
                        OutlinedButton(
                            modifier = Modifier.fillMaxWidth().focusFrame(),
                            onClick = {
                                menuFor = null
                                val url = if (e.animeRef == null) container.xtream.playUrls(e).firstOrNull() else null
                                val msg = when {
                                    container.downloads.has(e.key) -> "موجود في التحميلات"
                                    e.animeRef != null -> { container.downloads.startAnime(listOf(e)); "بدأ التحميل، تلقاه في التحميلات" }
                                    url != null && ".m3u8" !in url -> { container.downloads.start(e, url); "بدأ التحميل، تلقاه في التحميلات" }
                                    else -> "هذا المصدر ما يدعم التحميل"
                                }
                                android.widget.Toast.makeText(context, msg, android.widget.Toast.LENGTH_SHORT).show()
                            },
                        ) { Text("⬇ تحميل") }
                    }
                    if (e.kind != WatchEntry.LIVE && e.animeRef == null) {
                        OutlinedButton(
                            modifier = Modifier.fillMaxWidth().focusFrame(),
                            onClick = {
                                menuFor = null
                                scope.launch {
                                    context.shareByName(container.api, e.title, if (e.kind == WatchEntry.EPISODE) MediaType.TV else MediaType.MOVIE, e.tmdbId)
                                }
                            },
                        ) { Text("↗ مشاركة") }
                    }
                    OutlinedButton(
                        modifier = Modifier.fillMaxWidth().focusFrame(),
                        onClick = { menuFor = null; reportFor = e },
                    ) { Text("📨 أرسل مشكلة عن هذا العمل") }
                    OutlinedButton(
                        modifier = Modifier.fillMaxWidth().focusFrame(),
                        onClick = {
                            container.history.hideFromContinue(e)
                            menuFor = null
                            android.widget.Toast.makeText(context, "انشال من «تابع المشاهدة»", android.widget.Toast.LENGTH_SHORT).show()
                        },
                    ) { Text("احذف من تابع المشاهدة", color = MaterialTheme.colorScheme.error) }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(modifier = Modifier.focusFrame(), onClick = { menuFor = null }) { Text("إلغاء") } },
        )
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionTitle("تابع المشاهدة", Modifier.padding(horizontal = 16.dp))
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(list, key = { it.key }) { e ->
                val shape = RoundedCornerShape(12.dp)
                val resume = {
                    if (onOpenEpisode != null && !e.isLive) {
                        onOpenEpisode(e)
                    } else if (e.sourceRef?.providerId == "tuktuk") {
                        // A TukTuk link cannot be reopened later: open the title's page to pick the server again (the position resumes).
                        openPlatformPage(e)
                    } else if (e.sourceRef != null || e.fourURef != null) {
                        if (e.finished) openPlatformPage(e)
                        else PlayerActivity.start(context, listOf(com.alyoushw.watchhub.player.QueueItem(emptyList(), e)), 0)
                    } else if (e.animeRef != null) {
                        if (e.finished) openAnime(e)
                        else PlayerActivity.start(context, listOf(com.alyoushw.watchhub.player.QueueItem(emptyList(), e)), 0)
                    } else if (e.kind == WatchEntry.EPISODE && e.finished && e.seriesId != null) {
                        openSeries(e)
                    } else {
                        PlayerActivity.start(context, container.xtream.playUrls(e), e)
                    }
                }
                Column(
                    Modifier
                        .width(220.dp)
                        .focusHighlight(shape)
                        .clip(shape)
                        .remoteLongPress({ menuFor = e }, resume)
                        .combinedClickable(
                            onClick = resume,
                            onLongClick = { menuFor = e },
                        ),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(
                        Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(shape).background(MaterialTheme.colorScheme.surfaceVariant),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (e.image != null) {
                            AsyncImage(
                                model = e.image,
                                contentDescription = null,
                                contentScale = if (e.isLive) ContentScale.Fit else ContentScale.Crop,
                                modifier = Modifier.fillMaxSize().padding(if (e.isLive) 18.dp else 0.dp),
                            )
                        }
                        Box(Modifier.size(42.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.55f)), contentAlignment = Alignment.Center) {
                            Icon(Icons.Filled.PlayArrow, contentDescription = null, tint = Color.White)
                        }
                        if (e.isLive) {
                            Text(
                                "● مباشر",
                                color = Color.White,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.align(Alignment.TopStart).padding(8.dp).clip(RoundedCornerShape(5.dp))
                                    .background(Color(0xFFE5484D)).padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                        ProgressStrip(e, Modifier.align(Alignment.BottomCenter))
                    }
                    Text(e.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
                    val sub = e.subtitle ?: when {
                        e.isLive -> "قناة مباشرة"
                        e.durationMs > 0 -> "باقي ${com.alyoushw.watchhub.player.formatTime(e.durationMs - e.positionMs)}"
                        else -> null
                    }
                    // Same height for every card (empty line when there is nothing to say).
                    Text(sub ?: " ", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (e.sourceRef != null) {
                        Text(e.sourceRef.providerName ?: "مصادر المشاهدة", style = MaterialTheme.typography.labelSmall, color = Gold, maxLines = 1)
                    } else if (e.animeRef != null) {
                        Text("أنمي فاي", style = MaterialTheme.typography.labelSmall, color = Gold, maxLines = 1)
                    } else if (accounts.size > 1 || list.any { it.animeRef != null || it.sourceRef != null }) {
                        accounts.firstOrNull { it.id == e.accountId }?.let {
                            Text(it.label, style = MaterialTheme.typography.labelSmall, color = Gold, maxLines = 1)
                        }
                    }
                }
            }
        }
    }
}

/** A series my accounts list without episodes yet: still the title page (picture, name, story), with a clear note. */
@Composable
private fun NoEpisodesPage(series: XtreamSeries) {
    val d = rememberSeriesDims()
    val state = androidx.compose.foundation.lazy.rememberLazyListState()
    val bg = MaterialTheme.colorScheme.background
    LazyColumn(Modifier.tvScrollAssist(state), state = state, contentPadding = PaddingValues(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item(key = "hero") {
            Box(Modifier.fillMaxWidth().height(d.heroH)) {
                AsyncImage(model = series.backdrop ?: series.cover, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize())
                Box(Modifier.matchParentSize().background(androidx.compose.ui.graphics.Brush.verticalGradient(
                    0f to Color.Transparent, 0.45f to bg.copy(alpha = 0.25f), 1f to bg)))
                Text(series.name, fontSize = d.title, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
                    lineHeight = d.title * 1.25f, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = d.side).padding(bottom = 10.dp))
            }
        }
        item(key = "note") {
            SeriesColumn(d) {
                Text(listOfNotNull("مسلسل", series.year, "من اشتراكاتي").joinToString("  ·  "), fontSize = d.small, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(12.dp))
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Gold.copy(alpha = 0.12f)).padding(14.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(WhIcons.LiveTv, contentDescription = null, tint = Gold, modifier = Modifier.size(22.dp))
                    Text("الحلقات ما نزلت بعد في اشتراكاتك. ارجع لها بعدين.", fontSize = d.body)
                }
            }
        }
        item(key = "story") {
            SeriesColumn(d) {
                SeriesSection("القصة", d)
                val plot = series.plot?.takeIf { it.isNotBlank() }
                if (plot == null) Text("ما فيه وصف لهذا العمل في الاشتراك.", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = d.body)
                else TranslatedText(plot, isEnglish = !hasArabic(plot), style = MaterialTheme.typography.bodyLarge)
                series.cast?.let { Text("بطولة: $it", fontSize = d.small, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 10.dp)) }
            }
        }
    }
}
