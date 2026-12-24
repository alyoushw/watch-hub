package com.alyoushw.watchhub.ui

import android.os.Build
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.alyoushw.watchhub.data.WatchEntry
import com.alyoushw.watchhub.data.XtreamAccount
import com.alyoushw.watchhub.data.XtreamApi
import com.alyoushw.watchhub.data.XtreamItem
import com.alyoushw.watchhub.data.XtreamKind
import com.alyoushw.watchhub.data.XtreamSeries
import com.alyoushw.watchhub.data.XtreamVodInfo
import com.alyoushw.watchhub.player.PlayerActivity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.async
import kotlinx.coroutines.launch

/*
 * «المسرح» — the IPTV app's own look. Everything comes from the accounts: their films and series in one library (a title
 * that is on two accounts shows once and plays from the other if the first fails), the filters read from the category names,
 * «لأنك شاهدت» and «اخترنا لك» from the watch history. No TMDB and no extra calls, except one small page per title opened.
 */

/** A film or series of the library: the item, its account, its category, and what the filters read from them. */
internal class LitePick(
    val item: XtreamItem, val acc: XtreamAccount, val accIndex: Int, val cat: String,
    val f: LiteFacets.Facets, val name: String, val rating: Double, val order: Long,
) {
    /** The same title on the other accounts (played if this one fails). */
    val alts = java.util.concurrent.CopyOnWriteArrayList<Pair<XtreamItem, XtreamAccount>>()
    val key: String get() = "${acc.id}:${item.id}"
}

internal object LiteLibrary {
    private val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.Default)
    private val flows = HashMap<String, kotlinx.coroutines.flow.MutableStateFlow<List<LitePick>?>>()

    /**
     * Every film (or series) of [accounts], one entry per title, newest added first. Loaded once and shared by the home and
     * the tabs (switching tabs never starts it again); the accounts download together, and the list shows as soon as the
     * first one is ready, then grows as the others arrive.
     */
    fun flow(api: XtreamApi, kind: XtreamKind, accounts: List<XtreamAccount>): kotlinx.coroutines.flow.StateFlow<List<LitePick>?> {
        val key = kind.name + "|" + accounts.joinToString(",") { it.id + "@" + it.host + "/" + it.username }
        synchronized(flows) {
            flows[key]?.let { return it }
            flows.keys.filter { it.startsWith(kind.name + "|") }.forEach { flows.remove(it) }
            val f = kotlinx.coroutines.flow.MutableStateFlow<List<LitePick>?>(null)
            flows[key] = f
            scope.launch {
                val out = try { build(api, kind, accounts) { f.value = it } } catch (c: CancellationException) { throw c } catch (_: Exception) { emptyList() }
                f.value = out
                // Nothing came (no internet?): the next visit tries again.
                if (out.isEmpty()) synchronized(flows) { if (flows[key] === f) flows.remove(key) }
            }
            return f
        }
    }

    private suspend fun build(api: XtreamApi, kind: XtreamKind, accounts: List<XtreamAccount>, partial: (List<LitePick>) -> Unit): List<LitePick> =
        kotlinx.coroutines.coroutineScope {
            val loads = accounts.map { acc ->
                async {
                    val items = try { api.all(kind, acc) } catch (c: CancellationException) { throw c } catch (_: Exception) { emptyList() }
                    val cats = try { api.categoryNames(kind, acc) } catch (c: CancellationException) { throw c } catch (_: Exception) { emptyMap() }
                    items to cats
                }
            }
            val seen = HashMap<String, LitePick>()
            val list = ArrayList<LitePick>()
            loads.forEachIndexed { ai, load ->
                val acc = accounts[ai]
                val (items, cats) = load.await()
                for (it in items) {
                    val cat = it.categoryId?.let { c -> cats[c] }.orEmpty()
                    val f = LiteFacets.of(cat, it.name, it.year)
                    val same = LiteFacets.sameKey(it.name) + "|" + f.year
                    val prev = seen[same]
                    if (prev != null) { prev.alts += it to acc; continue }
                    val r = LiteFacets.realRating(it.rating?.toDoubleOrNull())
                    val p = LitePick(it, acc, ai, cat, f, LiteFacets.cleanName(it.name), r, it.id.toLongOrNull() ?: 0L)
                    seen[same] = p
                    list += p
                }
                if (ai < accounts.lastIndex && list.isNotEmpty()) partial(list.sortedByDescending { it.order })
            }
            list.sortByDescending { it.order }
            list
        }
}

/** Kids genres: what «وضع الأطفال» keeps. */
private val kidsGenres: Set<Int> = LiteFacets.genres.indices.filter { LiteFacets.genres[it].label in setOf("أطفال وعائلي", "كرتون", "أنمي") }.toSet()
internal fun List<LitePick>.forKids(on: Boolean) = if (!on) this else filter { p -> p.f.genres.any { it in kidsGenres } }

/** The app's own small state that outlives a tab switch: the filters of each tab, the kids mode. */
internal object LiteState {
    val filters = mutableStateMapOf<String, Set<Int>>()
    val query = mutableStateMapOf<String, String>()
    var kids by mutableStateOf(false)
    /** The accounts shown (their ids), or every account (null). Chosen from the «الحسابات» button next to the title. */
    var accSel by mutableStateOf<Set<String>?>(null)
    /** Where the search looks: one account (its id), or every account (null). */
    var searchAcc by mutableStateOf<String?>(null)
}

/** A value worked out in the background whenever [keys] change (the last one stays shown meanwhile). */
@Composable
private fun <T> loadState(initial: T, vararg keys: Any?, block: suspend () -> T): T {
    var v by remember { mutableStateOf(initial) }
    LaunchedEffect(*keys) { v = block() }
    return v
}

@Composable
internal fun liteAccounts(): List<XtreamAccount> {
    val all = liteAllAccounts()
    val sel = LiteState.accSel
    return remember(all, sel) { all.filter { sel == null || it.id in sel }.ifEmpty { all } }
}

@Composable
internal fun liteAllAccounts(): List<XtreamAccount> {
    val container = appContainer()
    val all by container.settings.xtreamAccounts.collectAsStateWithLifecycle()
    return remember(all) { all.filter { it.isComplete } }
}

@Composable
internal fun rememberLibrary(kind: XtreamKind, accounts: List<XtreamAccount>): List<LitePick>? {
    val container = appContainer()
    if (accounts.isEmpty()) return emptyList()
    val flow = remember(kind, accounts) { LiteLibrary.flow(container.xtream, kind, accounts) }
    val list by flow.collectAsStateWithLifecycle()
    return list
}

/** A row of the home or of a tab: its title and its titles. */
internal class LiteRowData(val id: String, val title: String, val picks: List<LitePick>, val listKey: String = id)

/** «لأنك شاهدت», «اخترنا لك», «الأعلى تقييماً», «أُضيف حديثاً» for one kind, from the library and the history. */
internal fun liteRows(kind: XtreamKind, all: List<LitePick>, history: List<WatchEntry>, label: String): List<LiteRowData> {
    if (all.isEmpty()) return emptyList()
    val watchedIds = HashSet<String>()
    val watched = ArrayList<LitePick>()
    val byId = HashMap<String, LitePick>(all.size * 2)
    for (p in all) { byId[p.item.id + "@" + p.acc.id] = p; byId.putIfAbsent(p.item.id, p) }
    for (e in history.sortedByDescending { it.updatedAt }) {
        val id = when (kind) {
            XtreamKind.MOVIE -> e.itemId.takeIf { e.kind == WatchEntry.MOVIE }
            else -> e.seriesId.takeIf { e.kind == WatchEntry.EPISODE }
        } ?: continue
        val p = byId["$id@${e.accountId}"] ?: byId[id] ?: continue
        if (watchedIds.add(p.key)) watched += p
    }
    val rows = ArrayList<LiteRowData>()
    rows += LiteRowData("new", "أُضيف حديثاً · $label", all.take(24))
    watched.firstOrNull()?.let { last ->
        val like = all.asSequence().filter { it.key !in watchedIds && it.key != last.key }
            .map { it to (if (it.cat == last.cat) 3 else 0) + it.f.genres.count { g -> g in last.f.genres } * 2 + (if (it.f.country == last.f.country && it.f.country >= 0) 1 else 0) }
            .filter { it.second >= 2 }
            .sortedWith(compareByDescending<Pair<LitePick, Int>> { it.second }.thenByDescending { it.first.rating })
            .take(20).map { it.first }.toList()
        if (like.size >= 4) rows += LiteRowData("because", "لأنك شاهدت ${last.name}", like)
    }
    // «اخترنا لك»: the genres and categories you watch the most, well rated, a new mix every day.
    val favCats = watched.groupingBy { it.cat }.eachCount().entries.sortedByDescending { it.value }.take(3).map { it.key }.toSet()
    val favGenres = watched.flatMap { it.f.genres }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.take(3).map { it.key }.toSet()
    val day = java.time.LocalDate.now().toEpochDay()
    val picked = all.asSequence().filter { it.key !in watchedIds && it.rating >= 6.0 &&
        (favCats.isEmpty() || it.cat in favCats || it.f.genres.any { g -> g in favGenres }) }
        .take(400).toList().shuffled(java.util.Random(day)).take(20)
    if (picked.size >= 4) rows += LiteRowData("picked", "اخترنا لك", picked)
    val top = all.asSequence().filter { it.rating >= 7.0 }.take(600).sortedByDescending { it.rating }.take(20).toList()
    if (top.size >= 4) rows += LiteRowData("top", "الأعلى تقييماً · $label", top)
    return rows
}

private val Ink = Color(0xFF0B0A09)

/** The poster-shaped card: the image, its rating and quality, the name and year under it. */
@Composable
internal fun LitePoster(p: LitePick, width: Dp, onFocus: ((LitePick) -> Unit)? = null, onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Column(Modifier.width(width)) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(2f / 3f)
                .onFocusChanged { if (it.isFocused) onFocus?.invoke(p) }
                .focusHighlight(shape).clip(shape).background(MaterialTheme.colorScheme.surfaceContainer)
                .clickable(onClick = onClick),
        ) {
            if (p.item.image.isNullOrBlank()) {
                Text(p.name, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 4, color = Color.White,
                    modifier = Modifier.align(Alignment.Center).padding(10.dp))
            } else {
                AsyncImage(model = p.item.image, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            }
            if (p.rating > 0) Row(
                Modifier.align(Alignment.TopStart).padding(6.dp).clip(RoundedCornerShape(8.dp)).background(Color.Black.copy(alpha = 0.65f))
                    .padding(horizontal = 6.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Filled.Star, contentDescription = null, tint = Gold, modifier = Modifier.size(11.dp))
                Text(String.format(java.util.Locale.US, "%.1f", p.rating), fontSize = 10.sp, color = Color.White, modifier = Modifier.padding(start = 2.dp))
            }
            if (p.f.quality == 0) Text("4K", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = Color(0xFF1C1206),
                modifier = Modifier.align(Alignment.TopEnd).padding(6.dp).clip(RoundedCornerShape(6.dp)).background(Gold).padding(horizontal = 5.dp, vertical = 1.dp))
        }
        Text(p.name, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis,
            color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.padding(top = 6.dp))
        val sub = listOfNotNull(p.f.year.takeIf { it > 0 }?.toString(), LiteFacets.countries.getOrNull(p.f.country)?.label).joinToString(" · ")
        if (sub.isNotEmpty()) Text(sub, fontSize = 11.sp, maxLines = 1, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
internal fun LiteRow(row: LiteRowData, onFocus: ((LitePick) -> Unit)?, onOpen: (LitePick) -> Unit) {
    val tv = isTv()
    Column(Modifier.padding(top = 14.dp)) {
        Text(row.title, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 16.dp))
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(row.picks, key = { it.key }) { p -> LitePoster(p, if (tv) 124.dp else 108.dp, onFocus) { onOpen(p) } }
        }
    }
}

/** The blurred poster behind the stage (a real blur from Android 12, a dimmed copy before it). */
@Composable
private fun StageBackdrop(image: String?, modifier: Modifier = Modifier) {
    Box(modifier.background(Ink)) {
        if (!image.isNullOrBlank()) AsyncImage(
            model = image, contentDescription = null, contentScale = ContentScale.Crop, alpha = 0.55f,
            modifier = Modifier.fillMaxSize().then(if (Build.VERSION.SDK_INT >= 31) Modifier.blur(28.dp) else Modifier),
        )
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color.Transparent, 0.55f to Ink.copy(alpha = 0.35f), 1f to MaterialTheme.colorScheme.background)))
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to Ink.copy(alpha = 0.85f), 0.6f to Color.Transparent)))
    }
}

/** The big stage at the top of the home: the title the remote is on (or the next one every few seconds on a phone). */
@Composable
private fun StageHero(p: LitePick, height: Dp, showButtons: Boolean, onPlay: (LitePick) -> Unit, onOpen: (LitePick) -> Unit) {
    Crossfade(p, animationSpec = tween(450), label = "stage") { s ->
        Box(Modifier.fillMaxWidth().height(height)) {
            StageBackdrop(s.item.image, Modifier.fillMaxSize())
            Row(Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(if (s.item.kind == XtreamKind.SERIES) "مسلسل رائج في حساباتك" else "فيلم رائج في حساباتك",
                        fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Gold)
                    Text(s.name, fontSize = if (height > 260.dp) 30.sp else 24.sp, fontWeight = FontWeight.ExtraBold, color = Color.White,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    StageMeta(s)
                    if (showButtons) Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 6.dp)) {
                        StageButton(if (s.item.kind == XtreamKind.SERIES) "الحلقات" else "شغّل", Icons.Filled.PlayArrow, primary = true) { onPlay(s) }
                        StageButton("التفاصيل", Icons.AutoMirrored.Filled.List, primary = false) { onOpen(s) }
                    }
                }
                if (!s.item.image.isNullOrBlank()) AsyncImage(
                    model = s.item.image, contentDescription = null, contentScale = ContentScale.Crop,
                    modifier = Modifier.padding(start = 16.dp).fillMaxHeight(0.92f).aspectRatio(2f / 3f).clip(RoundedCornerShape(14.dp))
                        .border(1.dp, Color.White.copy(alpha = 0.15f), RoundedCornerShape(14.dp)),
                )
            }
        }
    }
}

@Composable
private fun StageMeta(p: LitePick, extra: List<String> = emptyList(), rating: Double = p.rating) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (rating > 0) Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Star, contentDescription = null, tint = Gold, modifier = Modifier.size(15.dp))
            Text(String.format(java.util.Locale.US, "%.1f", rating), fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color.White,
                modifier = Modifier.padding(start = 3.dp))
        }
        val bits = listOfNotNull(
            p.f.year.takeIf { it > 0 }?.toString(),
            LiteFacets.qualities.getOrNull(p.f.quality)?.label,
            LiteFacets.countries.getOrNull(p.f.country)?.label,
            p.f.genres.take(2).joinToString("، ") { LiteFacets.genres[it].label }.ifEmpty { null },
        ) + extra
        Text(bits.joinToString("  ·  "), fontSize = 13.sp, color = Color.White.copy(alpha = 0.8f), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun StageButton(text: String, icon: androidx.compose.ui.graphics.vector.ImageVector?, primary: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(24.dp)
    Row(
        modifier.focusFrame(shape).clip(shape)
            .background(if (primary) Gold else Color.White.copy(alpha = 0.14f))
            .clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (icon != null) Icon(icon, contentDescription = null, tint = if (primary) Color(0xFF1C1206) else Color.White, modifier = Modifier.size(18.dp))
        Text(text, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = if (primary) Color(0xFF1C1206) else Color.White)
    }
}

/** Plays a film from its account, then from the other accounts that have it if that one fails. */
internal fun playPick(context: android.content.Context, api: XtreamApi, p: LitePick) {
    val urls = buildList {
        addAll(api.playUrls(p.item, p.acc))
        p.alts.filter { it.first.kind == XtreamKind.MOVIE }.forEach { (i, a) -> addAll(api.playUrls(i, a)) }
    }.distinct()
    if (urls.isNotEmpty()) PlayerActivity.start(context, urls, WatchEntry.movie(p.item, p.acc))
}

/**
 * The stage of one title: its blurred poster behind, the story and details from the account (one small call), and
 * «شغّل» (films) or «الحلقات» (series). The remote starts on the main button; Back or a tap outside closes it.
 */
@Composable
internal fun StageSheet(p: LitePick, onDismiss: () -> Unit, onOpenSeries: (LitePick) -> Unit) {
    val container = appContainer()
    val context = LocalContext.current
    val movie = p.item.kind == XtreamKind.MOVIE
    val info = loadState<XtreamVodInfo?>(null, p) { if (movie) container.xtream.vodInfo(p.item.id, p.acc) else null }
    val series = loadState<XtreamSeries?>(null, p) {
        if (movie) null else try { container.xtream.series(p.item.id, p.acc) } catch (c: CancellationException) { throw c } catch (_: Exception) { null }
    }
    val plot = info?.plot ?: series?.plot
    val back = info?.backdrop ?: series?.backdrop ?: p.item.image
    val first = remember { FocusRequester() }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        BoxWithConstraints(Modifier.fillMaxSize().background(Ink).pointerInput(Unit) { detectTapGestures { } }) {
            StageBackdrop(back, Modifier.fillMaxSize())
            val wide = maxWidth > 640.dp
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = if (wide) 40.dp else 18.dp, vertical = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(verticalAlignment = Alignment.Top) {
                    if (!p.item.image.isNullOrBlank()) AsyncImage(
                        model = p.item.image, contentDescription = null, contentScale = ContentScale.Crop,
                        modifier = Modifier.width(if (wide) 170.dp else 110.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(14.dp)),
                    )
                    Column(Modifier.weight(1f).padding(start = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(p.name, fontSize = if (wide) 30.sp else 22.sp, fontWeight = FontWeight.ExtraBold, color = Color.White, maxLines = 3)
                        val extra = listOfNotNull(
                            info?.duration?.let { d -> d.split(":").takeIf { it.size >= 2 }?.let { "${it[0].toIntOrNull() ?: 0} س ${it[1].toIntOrNull() ?: 0} د" } ?: d },
                            series?.episodes?.takeIf { it.isNotEmpty() }?.let { e -> "${e.map { it.season }.distinct().size} مواسم · ${e.size} حلقة" },
                        )
                        // The rating of the title's own page on the account when it has one (often truer than the list's).
                        StageMeta(p, extra, LiteFacets.realRating(info?.rating).takeIf { it > 0 } ?: LiteFacets.realRating(series?.rating).takeIf { it > 0 } ?: p.rating)
                        val genre = info?.genre ?: series?.genre
                        if (!genre.isNullOrBlank()) Text(genre, fontSize = 13.sp, color = Gold, maxLines = 1)
                        Text(
                            if (p.alts.isEmpty()) p.acc.label else "متوفر في ${p.alts.map { it.second.id }.distinct().size + 1} حسابات",
                            fontSize = 12.sp, color = Color.White.copy(alpha = 0.6f),
                        )
                        if (wide) StageActions(p, movie, first, context, container.xtream, onDismiss, onOpenSeries)
                    }
                }
                if (!wide) StageActions(p, movie, first, context, container.xtream, onDismiss, onOpenSeries)
                if (!plot.isNullOrBlank()) Text(plot, fontSize = 15.sp, lineHeight = 23.sp, color = Color.White.copy(alpha = 0.88f),
                    modifier = Modifier.padding(top = 4.dp).heightIn(max = 400.dp))
                val cast = info?.cast ?: series?.cast
                if (!cast.isNullOrBlank()) Text("البطولة: $cast", fontSize = 13.sp, color = Color.White.copy(alpha = 0.65f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                val director = info?.director ?: series?.director
                if (!director.isNullOrBlank()) Text("الإخراج: $director", fontSize = 13.sp, color = Color.White.copy(alpha = 0.65f), maxLines = 1)
            }
        }
    }
    LaunchedEffect(Unit) {
        repeat(6) { androidx.compose.runtime.withFrameNanos { }; if (runCatching { first.requestFocus() }.isSuccess) return@LaunchedEffect }
    }
}

@Composable
private fun StageActions(
    p: LitePick, movie: Boolean, first: FocusRequester, context: android.content.Context, api: XtreamApi,
    onDismiss: () -> Unit, onOpenSeries: (LitePick) -> Unit,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 8.dp)) {
        StageButton(if (movie) "شغّل" else "الحلقات", Icons.Filled.PlayArrow, primary = true, modifier = Modifier.focusRequester(first)) {
            if (movie) playPick(context, api, p) else { onDismiss(); onOpenSeries(p) }
        }
        StageButton("رجوع", Icons.Filled.Close, primary = false, onClick = onDismiss)
    }
}

/** The home: the stage on top, «تابع المشاهدة», then the rows of new, «لأنك شاهدت», «اخترنا لك» and the best rated. */
@Composable
internal fun LiteStageHome(
    onOpenSeries: (LitePick) -> Unit, onOpenSeriesId: (String) -> Unit, onOpenLive: () -> Unit, onSettings: () -> Unit,
    onOpenSeriesAt: (String, String?) -> Unit = { id, _ -> onOpenSeriesId(id) }, onOpenAnime: (AnimeLookup) -> Unit = {},
) {
    var continueEntry by remember { mutableStateOf<WatchEntry?>(null) }
    continueEntry?.let { e -> LiteContinueSheet(e, onClose = { continueEntry = null }, onOpenSeries = onOpenSeriesAt) }
    val container = appContainer()
    val context = LocalContext.current
    val accounts = liteAccounts()
    val tv = isTv()
    val kids = LiteState.kids
    // The home's rows come from a small saved file (made from the lists the search keeps): they show at once.
    val allAccounts = liteAllAccounts()
    LaunchedEffect(allAccounts) { LiteHomeRows.load(context, allAccounts) }
    val saved by LiteHomeRows.rows.collectAsStateWithLifecycle()
    val rows = remember(saved, kids, accounts) {
        val ids = accounts.map { it.id }.toSet()
        saved?.map { r -> LiteRowData(r.id, r.title, r.picks.filter { p -> p.acc.id in ids || p.alts.any { it.second.id in ids } }.forKids(kids)) }
            ?.filter { it.picks.isNotEmpty() }
    }
    var open by remember { mutableStateOf<LitePick?>(null) }
    var focused by remember { mutableStateOf<LitePick?>(null) }
    val heroPool = remember(rows) { rows.orEmpty().firstOrNull()?.picks.orEmpty().filter { !it.item.image.isNullOrBlank() }.take(8) }
    var heroIndex by remember { mutableIntStateOf(0) }
    if (!tv && heroPool.size > 1) LaunchedEffect(heroPool) { while (true) { delay(7000); heroIndex = (heroIndex + 1) % heroPool.size } }
    val hero = (if (tv) focused else null) ?: heroPool.getOrNull(heroIndex % heroPool.size.coerceAtLeast(1))
    val screenH = LocalConfiguration.current.screenHeightDp.dp
    val heroH = if (tv) (screenH * 0.42f).coerceIn(220.dp, 380.dp) else 270.dp
    val onPlay: (LitePick) -> Unit = { p -> if (p.item.kind == XtreamKind.MOVIE) playPick(context, container.xtream, p) else onOpenSeries(p) }

    val list: @Composable (Boolean) -> Unit = { withHero ->
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 28.dp)) {
            if (withHero && hero != null) item(key = "hero") { StageHero(hero, heroH, showButtons = true, onPlay = onPlay, onOpen = { open = it }) }
            if (accounts.isEmpty()) item(key = "none") {
                MessageBox("سجّل دخولك بحساب جوجل وتنزل حسابات IPTV حقتك، أو أضف حساب من الإعدادات", actionLabel = "افتح الإعدادات", onAction = onSettings)
            }
            item(key = "continue") {
                ContinueWatchingRow(
                    onOpenSeries = onOpenSeriesId,
                    // Films and episodes only (no channels); a tap asks: continue here, or from another account.
                    kinds = setOf(WatchEntry.EPISODE, WatchEntry.MOVIE, WatchEntry.ANIME),
                    onOpenLive = onOpenLive,
                    onOpenAnime = { onOpenAnime(it.animeLookup()) },
                    onOpenEpisode = { e -> if (e.kind == WatchEntry.ANIME) onOpenAnime(e.animeLookup()) else continueEntry = e },
                )
            }
            val r = rows
            if (r == null && accounts.isNotEmpty()) item(key = "wait") {
                Text("نجهّز الرائج وأفضل الأفلام والمسلسلات من حساباتك… أول مرة بس", fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp))
            }
            r?.forEach { row -> item(key = "row:" + row.listKey) { LiteRow(row, onFocus = if (tv) { p -> focused = p } else null) { open = it } } }
        }
    }
    if (tv) Column(Modifier.fillMaxSize()) {
        if (hero != null) StageHero(hero, heroH, showButtons = false, onPlay = onPlay, onOpen = { open = it })
        Box(Modifier.weight(1f)) { list(false) }
    } else list(true)
    open?.let { p -> StageSheet(p, onDismiss = { open = null }, onOpenSeries = { open = null; onOpenSeries(it) }) }
}

/** A filter of the films and series tabs: its name and its choices (only those the library has). */
private class LiteFilterDef(val key: String, val label: String, val options: List<String>, val single: Boolean = false)

private val ratingSteps = listOf(8.0, 7.0, 6.0, 5.0)
private val sortNames = listOf("الأحدث إضافة", "الأعلى تقييماً", "الأحدث سنة", "أبجدي")

/** The films or series tab: the filter pills (always on top, they never scroll away), the rows, then every title. */
@Composable
internal fun LiteCatalog(kind: XtreamKind, onOpenSeries: (LitePick) -> Unit) {
    val container = appContainer()
    val tv = isTv()
    val accounts = liteAccounts()
    val kids = LiteState.kids
    // The full list is fetched only for a search (asked by the viewer); browsing uses the account's own sections.
    val searchAcc = LiteState.searchAcc
    val searchIn = remember(accounts, searchAcc) { accounts.filter { searchAcc == null || it.id == searchAcc }.ifEmpty { accounts } }
    val library = if (LiteState.query[kind.name].isNullOrBlank()) null else rememberLibrary(kind, searchIn)
    val all = remember(library, kids) { library?.forKids(kids) }
    val history by container.history.entries.collectAsStateWithLifecycle()
    val label = if (kind == XtreamKind.MOVIE) "أفلام" else "مسلسلات"
    val tag = kind.name
    fun sel(k: String): Set<Int> = LiteState.filters["$tag:$k"].orEmpty()
    // Filters that need the whole list (genre, country, year…) are left out: they would mean downloading everything first.
    val defs = remember { emptyList<LiteFilterDef>() }
    val query = LiteState.query[tag].orEmpty()
    val snapshot = defs.associate { it.key to sel(it.key) }
    val active = snapshot.any { it.key != "sort" && it.value.isNotEmpty() } || query.isNotBlank()
    val results = loadState<List<LitePick>?>(null, all, snapshot, query) {
        val a = all ?: return@loadState null
        withContext(Dispatchers.Default) {
            val g = snapshot["genre"].orEmpty(); val c = snapshot["country"].orEmpty(); val pl = snapshot["platform"].orEmpty()
            val y = snapshot["year"].orEmpty(); val q = snapshot["quality"].orEmpty(); val ac = snapshot["account"].orEmpty()
            val minRate = snapshot["rating"].orEmpty().minOfOrNull { ratingSteps[it] }
            val words = LiteFacets.words(query)
            var out = a.filter { p ->
                (g.isEmpty() || p.f.genres.any { it in g }) && (c.isEmpty() || p.f.country in c) && (pl.isEmpty() || p.f.platform in pl) &&
                    (y.isEmpty() || p.f.yearBucket in y) && (q.isEmpty() || p.f.quality in q) && (minRate == null || p.rating >= minRate) &&
                    (ac.isEmpty() || p.accIndex in ac || p.alts.any { (_, acc) -> accounts.indexOf(acc) in ac }) &&
                    (words.isEmpty() || p.name.lowercase().let { n -> words.all { w -> n.contains(w) } })
            }
            out = when (snapshot["sort"].orEmpty().firstOrNull()) {
                1 -> out.sortedByDescending { it.rating }
                2 -> out.sortedByDescending { it.f.year }
                3 -> out.sortedBy { it.name.lowercase() }
                else -> out
            }
            out
        }
    }
    val rows = emptyList<LiteRowData>()
    val cats = rememberCategories(kind, accounts)
    var openCat by remember { mutableStateOf<Pair<String, List<LitePick>>?>(null) }
    androidx.activity.compose.BackHandler(openCat != null) { openCat = null }
    var openFilter by remember { mutableStateOf<LiteFilterDef?>(null) }
    var searching by remember { mutableStateOf(false) }
    var open by remember { mutableStateOf<LitePick?>(null) }
    val grid = rememberLazyGridState()
    LaunchedEffect(snapshot, query, openCat) { if (grid.firstVisibleItemIndex > 0) grid.scrollToItem(0) }

    Column(Modifier.fillMaxSize()) {
        // The pills stay here above the list: choosing never makes the page jump.
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            item(key = "search") { LitePill(if (query.isBlank()) "بحث" else query, query.isNotBlank(), Icons.Filled.Search) { searching = true } }
            items(defs, key = { it.key }) { d ->
                val chosen = sel(d.key)
                val value = when {
                    chosen.isEmpty() -> null
                    chosen.size == 1 -> d.options.getOrNull(chosen.first())
                    else -> "${d.label} (${chosen.size})"
                }
                LitePill(value ?: d.label, value != null && d.key != "sort" || (d.key == "sort" && chosen.isNotEmpty())) { openFilter = d }
            }
            if (active) item(key = "clear") {
                LitePill("مسح الفلاتر", false, Icons.Filled.Close) {
                    defs.forEach { LiteState.filters.remove("$tag:${it.key}") }; LiteState.query.remove(tag)
                }
            }
        }
        val res = results
        val cell = if (tv) 128.dp else 104.dp
        val oc = openCat
        when {
            accounts.isEmpty() -> MessageBox("أضف حساب IPTV من الإعدادات")
            oc != null -> LiteGrid(grid, cell, oc.second.forKids(kids), "${oc.first} (${oc.second.size})", back = { openCat = null }) { open = it }
            active && res == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("نبحث في كل ال$label…", fontSize = 15.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("أول بحث بس ياخذ وقت، بعده يصير على طول", fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f))
                }
            }
            active && res != null -> LiteGrid(grid, cell, res, "${res.size} نتيجة", back = null) { open = it }
            else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 28.dp)) {
                items(rows, key = { "row:" + it.listKey }) { row -> LiteRow(row, null) { open = it } }
                if (cats == null) item(key = "wait") { Column(Modifier.padding(16.dp)) { PosterRowSkeleton(); Spacer(Modifier.height(16.dp)); PosterRowSkeleton() } }
                else if (cats.isEmpty() && all != null && all.isEmpty()) item(key = "none") {
                    Text("ما وصلنا شي من السيرفر، تأكد من النت وارجع للصفحة", fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp))
                }
                else items(cats, key = { "cat:" + it.acc.id + ":" + it.id }) { c ->
                    LiteCategoryRow(kind, c, accounts.size > 1, all, kids, null, onOpen = { open = it }, onAll = { name, list -> openCat = name to list })
                }
            }
        }
    }
    openFilter?.let { d ->
        LiteFilterPanel(d.label, d.options, LiteState.filters["$tag:${d.key}"].orEmpty(), d.single,
            onChange = { LiteState.filters["$tag:${d.key}"] = it }, onClose = { openFilter = null })
    }
    if (searching) LiteSearchPanel(query, accounts, onDone = { LiteState.query[tag] = it.trim(); searching = false }, onClose = { searching = false })
    open?.let { p -> StageSheet(p, onDismiss = { open = null }, onOpenSeries = { open = null; onOpenSeries(it) }) }
}

@Composable
private fun LitePill(text: String, on: Boolean, icon: androidx.compose.ui.graphics.vector.ImageVector? = null, onClick: () -> Unit) {
    val shape = RoundedCornerShape(22.dp)
    Row(
        Modifier.height(40.dp).focusFrame(shape).clip(shape).background(MaterialTheme.colorScheme.surfaceContainer)
            .border(1.5.dp, if (on) Gold else MaterialTheme.colorScheme.outlineVariant, shape)
            .clickable(onClick = onClick).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (icon != null) Icon(icon, contentDescription = null, tint = if (on) Gold else MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
        Text(text, fontSize = 13.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis,
            color = if (on) Gold else MaterialTheme.colorScheme.onSurface, modifier = Modifier.widthIn(max = 180.dp))
    }
}

/**
 * A filter's choices in a panel at the side (TV, tablet, car) or the bottom (phone). Several can be chosen at once; nothing
 * changes behind it until «تم». The dim area closes it on a tap (pointerInput, so the remote never lands on it).
 */
@Composable
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
private fun LiteFilterPanel(title: String, options: List<String>, chosen: Set<Int>, single: Boolean, onChange: (Set<Int>) -> Unit, onClose: () -> Unit) {
    var now by remember { mutableStateOf(chosen) }
    val first = remember { FocusRequester() }
    val firstIndex = remember { chosen.minOrNull() ?: 0 }
    Dialog(onDismissRequest = { onChange(now); onClose() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.5f)).pointerInput(Unit) { detectTapGestures { onChange(now); onClose() } }) {
            val side = maxWidth > 640.dp
            val panel = if (side) Modifier.align(Alignment.CenterEnd).fillMaxHeight().width((maxWidth * 0.38f).coerceIn(320.dp, 480.dp))
                .clip(RoundedCornerShape(topStart = 24.dp, bottomStart = 24.dp))
            else Modifier.align(Alignment.BottomCenter).fillMaxWidth().heightIn(max = maxHeight * 0.75f).clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
            Column(
                panel.background(Color(0xFF1D1A17)).pointerInput(Unit) { detectTapGestures { } }.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(title, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Color.White)
                FlowRow(
                    Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    options.forEachIndexed { i, o ->
                        val on = i in now
                        val shape = RoundedCornerShape(18.dp)
                        Row(
                            (if (i == firstIndex) Modifier.focusRequester(first) else Modifier).focusFrame(shape).clip(shape).background(Color(0xFF221F1B))
                                .border(1.dp, if (on) Gold else Color(0xFF2C2823), shape)
                                .clickable { now = if (single) (if (on) emptySet() else setOf(i)) else if (on) now - i else now + i }
                                .padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            if (on) Icon(Icons.Filled.Check, contentDescription = null, tint = Gold, modifier = Modifier.size(15.dp))
                            Text(o, fontSize = 13.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal, maxLines = 1,
                                color = if (on) Gold else Color.White)
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StageButton("تم", Icons.Filled.Check, primary = true) { onChange(now); onClose() }
                    if (now.isNotEmpty()) StageButton("مسح", Icons.Filled.Close, primary = false) { now = emptySet() }
                }
            }
        }
    }
    LaunchedEffect(Unit) {
        repeat(6) { androidx.compose.runtime.withFrameNanos { }; if (runCatching { first.requestFocus() }.isSuccess) return@LaunchedEffect }
    }
}

@Composable
private fun LiteSearchPanel(start: String, accounts: List<XtreamAccount>, onDone: (String) -> Unit, onClose: () -> Unit) {
    var text by remember { mutableStateOf(start) }
    val first = remember { FocusRequester() }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.5f)).pointerInput(Unit) { detectTapGestures { onClose() } }, contentAlignment = Alignment.TopCenter) {
            Column(
                Modifier.padding(top = 40.dp, start = 16.dp, end = 16.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Color(0xFF1D1A17))
                    .pointerInput(Unit) { detectTapGestures { } }.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedTextField(
                    text, { text = it }, singleLine = true, placeholder = { Text("اسم الفيلم أو المسلسل") },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, tint = Gold) },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { onDone(text) }),
                    modifier = Modifier.fillMaxWidth().focusRequester(first),
                )
                if (accounts.size > 1) {
                    Text("وين تدوّر؟", fontSize = 13.sp, color = Color.White.copy(alpha = 0.7f))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        item(key = "all") { WhChip("كل الحسابات", LiteState.searchAcc == null) { LiteState.searchAcc = null } }
                        items(accounts, key = { it.id }) { a -> WhChip(a.label, LiteState.searchAcc == a.id) { LiteState.searchAcc = a.id } }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StageButton("ابحث", Icons.Filled.Search, primary = true) { onDone(text) }
                    if (text.isNotEmpty()) StageButton("مسح", Icons.Filled.Close, primary = false) { text = ""; onDone("") }
                }
            }
        }
    }
    LaunchedEffect(Unit) {
        repeat(6) { androidx.compose.runtime.withFrameNanos { }; if (runCatching { first.requestFocus() }.isSuccess) return@LaunchedEffect }
    }
}

/** A section of an account, as the account lists it (shown before the full lists are down). */
internal class LiteCat(val acc: XtreamAccount, val accIndex: Int, val id: String, val name: String)

/** The sections of every account: one small call each, so the tabs show something at once. */
@Composable
internal fun rememberCategories(kind: XtreamKind, accounts: List<XtreamAccount>): List<LiteCat>? {
    val api = appContainer().xtream
    val dir = LocalContext.current.applicationContext.filesDir
    var v by remember(kind, accounts) { mutableStateOf<List<LiteCat>?>(null) }
    LaunchedEffect(kind, accounts) {
        // The saved sections show at once; the account is asked again quietly and the list changes only if it changed.
        fun file(a: XtreamAccount) = java.io.File(dir, "lite-cats-" + Integer.toHexString("${a.host}|${a.username}|$kind".hashCode()) + ".txt")
        val saved = withContext(Dispatchers.IO) {
            accounts.map { a ->
                try { file(a).takeIf { it.exists() }?.readLines()?.mapNotNull { l -> l.split('\t', limit = 2).takeIf { it.size == 2 }?.let { it[0] to it[1] } } }
                catch (_: Exception) { null }
            }
        }
        if (saved.all { it != null }) v = saved.flatMapIndexed { i, l -> l.orEmpty().map { (id, name) -> LiteCat(accounts[i], i, id, name) } }
        val fresh = kotlinx.coroutines.coroutineScope {
            accounts.mapIndexed { i, a ->
                async {
                    try { api.categories(kind, a).map { it.id to it.name.replace('\n', ' ').replace('\t', ' ') } }
                    catch (c: CancellationException) { throw c } catch (_: Exception) { saved[i].orEmpty() }
                }
            }.map { it.await() }
        }
        withContext(Dispatchers.IO) {
            accounts.forEachIndexed { i, a ->
                if (fresh[i].isNotEmpty() && fresh[i] != saved[i]) try { file(a).writeText(fresh[i].joinToString("\n") { "${it.first}\t${it.second}" }) } catch (_: Exception) { }
            }
        }
        if (fresh != saved || v == null) v = fresh.flatMapIndexed { i, l -> l.map { (id, name) -> LiteCat(accounts[i], i, id, name) } }
    }
    return v
}

private val groupMemo = object : LinkedHashMap<String, Map<String, List<XtreamItem>>>(8, 0.75f, true) {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Map<String, List<XtreamItem>>>?) = size > 4
}

/** An account's saved list split by section once (no call to the server: the list is already on the device). */
private suspend fun grouped(api: XtreamApi, kind: XtreamKind, acc: XtreamAccount): Map<String, List<XtreamItem>> {
    val k = "${acc.host}|${acc.username}|$kind"
    synchronized(groupMemo) { groupMemo[k] }?.let { return it }
    val list = try { api.all(kind, acc) } catch (c: CancellationException) { throw c } catch (_: Exception) { emptyList() }
    val g = withContext(Dispatchers.Default) { list.groupBy { it.categoryId.orEmpty() } }
    if (g.isNotEmpty()) synchronized(groupMemo) { groupMemo[k] = g }
    return g
}

private val sectionMemo = object : LinkedHashMap<String, List<LitePick>>(64, 0.75f, true) {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<LitePick>>?) = size > 60
}

/** One section's titles: from the full list when it is already down, else straight from the account (a small call). */
private suspend fun sectionPicks(api: XtreamApi, kind: XtreamKind, c: LiteCat, library: List<LitePick>?): List<LitePick> {
    if (library != null) return withContext(Dispatchers.Default) {
        library.filter { p -> (p.acc.id == c.acc.id && p.item.categoryId == c.id) || p.alts.any { (i, a) -> a.id == c.acc.id && i.categoryId == c.id } }
    }
    val k = "${c.acc.id}|$kind|${c.id}"
    synchronized(sectionMemo) { sectionMemo[k] }?.let { return it }
    // From the list kept on the device; the server is asked only if that list has nothing for this section.
    val items = grouped(api, kind, c.acc)[c.id]
        ?: try { api.items(kind, c.id, c.acc) } catch (e: CancellationException) { throw e } catch (_: Exception) { return emptyList() }
    val out = withContext(Dispatchers.Default) {
        items.map { i ->
            val f = LiteFacets.of(c.name, i.name, i.year)
            LitePick(i, c.acc, c.accIndex, c.name, f, LiteFacets.cleanName(i.name), LiteFacets.realRating(i.rating?.toDoubleOrNull()), i.id.toLongOrNull() ?: 0L)
        }.sortedByDescending { it.order }
    }
    if (out.isNotEmpty()) synchronized(sectionMemo) { sectionMemo[k] = out }
    return out
}

/** A section as a row: loads only when it scrolls into view; «الكل» opens every title of it. */
@Composable
internal fun LiteCategoryRow(
    kind: XtreamKind, c: LiteCat, showAccount: Boolean, library: List<LitePick>?, kids: Boolean,
    onFocus: ((LitePick) -> Unit)?, onOpen: (LitePick) -> Unit, onAll: ((String, List<LitePick>) -> Unit)?,
) {
    val api = appContainer().xtream
    val tv = isTv()
    val picks = loadState<List<LitePick>?>(null, c.acc.id, c.id, library != null, kids) { sectionPicks(api, kind, c, library).forKids(kids) }
    val title = LiteFacets.cleanName(c.name) + if (showAccount) " · ${c.acc.label}" else ""
    if (picks != null && picks.isEmpty()) return
    Column(Modifier.padding(top = 14.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            if (onAll != null && picks != null && picks.size > 6) {
                val shape = RoundedCornerShape(16.dp)
                Text("الكل (${picks.size})", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Gold,
                    modifier = Modifier.focusFrame(shape).clip(shape).clickable { onAll(title, picks) }.padding(horizontal = 12.dp, vertical = 6.dp))
            }
        }
        if (picks == null) Box(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) { PosterRowSkeleton() }
        else LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(picks.take(30), key = { it.key }) { p -> LitePoster(p, if (tv) 124.dp else 108.dp, onFocus) { onOpen(p) } }
        }
    }
}

/** Every title of a list in a grid (a section's «الكل», or what the filters found). */
@Composable
private fun LiteGrid(
    grid: androidx.compose.foundation.lazy.grid.LazyGridState, cell: Dp, list: List<LitePick>, header: String,
    back: (() -> Unit)?, onOpen: (LitePick) -> Unit,
) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(cell), state = grid, modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 28.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item(key = "head", span = { GridItemSpan(maxLineSpan) }) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 10.dp)) {
                Text(header, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                if (back != null) StageButton("رجوع", Icons.Filled.Close, primary = false, onClick = back)
            }
        }
        if (list.isEmpty()) item(key = "empty", span = { GridItemSpan(maxLineSpan) }) {
            Text("ما فيه شي هني، جرّب تخفف الاختيارات", fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        items(list.size, key = { list[it].key }) { i -> val p = list[i]; LitePoster(p, cell) { onOpen(p) } }
    }
}

/**
 * Xtream servers have no search of their own, so a search reads the account's full list. Like the other IPTV apps,
 * the lists come down once, quietly, a little after the app opens (one at a time, nothing waits for them) and are kept
 * on the device and refreshed every few hours — so a search finds titles at once.
 */
internal suspend fun warmSearchLists(context: android.content.Context, api: XtreamApi, accounts: List<XtreamAccount>) {
    delay(8_000)
    for (a in accounts) for (k in listOf(XtreamKind.MOVIE, XtreamKind.SERIES)) {
        try { api.all(k, a) } catch (c: CancellationException) { throw c } catch (_: Exception) { }
    }
    LiteHomeRows.refresh(context, api, accounts)
}

@kotlinx.serialization.Serializable
private class SavedPick(val acc: String, val cat: String = "", val item: XtreamItem)

@kotlinx.serialization.Serializable
private class SavedRow(val id: String, val items: List<SavedPick>)

/**
 * The home's rows (الرائج, أفضل الأفلام, أفضل المسلسلات, أُضيف حديثاً) from every account together. Worked out from the lists
 * the search already keeps (no download of its own), saved in a small file so the next opening shows them at once.
 */
internal object LiteHomeRows {
    val rows = kotlinx.coroutines.flow.MutableStateFlow<List<LiteRowData>?>(null)
    private val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
    private val titles = mapOf("trending" to "الرائج", "movies" to "أفضل الأفلام", "series" to "أفضل المسلسلات", "new" to "أُضيف حديثاً")
    private fun file(context: android.content.Context) = java.io.File(context.filesDir, "lite-home.json")

    private fun toRows(saved: List<SavedRow>, accounts: List<XtreamAccount>): List<LiteRowData> {
        val byId = accounts.withIndex().associate { (i, a) -> a.id to (i to a) }
        return saved.mapNotNull { r ->
            val picks = r.items.mapNotNull { sp ->
                val (ai, acc) = byId[sp.acc] ?: return@mapNotNull null
                val f = LiteFacets.of(sp.cat, sp.item.name, sp.item.year)
                LitePick(sp.item, acc, ai, sp.cat, f, LiteFacets.cleanName(sp.item.name),
                    LiteFacets.realRating(sp.item.rating?.toDoubleOrNull()), sp.item.id.toLongOrNull() ?: 0L)
            }
            titles[r.id]?.takeIf { picks.isNotEmpty() }?.let { LiteRowData(r.id, it, picks) }
        }
    }

    suspend fun load(context: android.content.Context, accounts: List<XtreamAccount>) {
        if (rows.value != null) return
        val list = withContext(Dispatchers.IO) {
            try {
                val f = file(context).takeIf { it.exists() } ?: return@withContext null
                toRows(json.decodeFromString(kotlinx.serialization.builtins.ListSerializer(SavedRow.serializer()), f.readText()), accounts)
            } catch (c: CancellationException) { throw c } catch (_: Exception) { null }
        }
        if (list != null && rows.value == null) rows.value = list
    }

    suspend fun refresh(context: android.content.Context, api: XtreamApi, accounts: List<XtreamAccount>) {
        val saved = withContext(Dispatchers.Default) {
            val thisYear = java.time.LocalDate.now().year
            val cands = ArrayList<LiteFacets.Cand>()
            val src = ArrayList<SavedPick>()
            accounts.forEachIndexed { ai, a ->
                for (k in listOf(XtreamKind.MOVIE, XtreamKind.SERIES)) {
                    val items = try { api.all(k, a) } catch (c: CancellationException) { throw c } catch (_: Exception) { continue }
                    val cats = try { api.categoryNames(k, a) } catch (c: CancellationException) { throw c } catch (_: Exception) { emptyMap() }
                    fun rate(i: XtreamItem) = LiteFacets.realRating(i.rating?.toDoubleOrNull())
                    fun yearOf(i: XtreamItem) = LiteFacets.of("", i.name, i.year).year
                    // A few hundred per account is all the rows need: the best rated, this year's best, the newest.
                    val pick = LinkedHashSet<XtreamItem>()
                    pick += items.filter { rate(it) >= 7.0 }.sortedByDescending { rate(it) }.take(150)
                    pick += items.filter { rate(it) >= 6.5 && (it.year?.take(4)?.toIntOrNull() ?: 0) >= thisYear - 1 }.sortedByDescending { rate(it) }.take(150)
                    pick += items.sortedByDescending { it.id.toLongOrNull() ?: 0L }.take(12)
                    for (i in pick) {
                        cands += LiteFacets.Cand(ai, k == XtreamKind.MOVIE, i.name, yearOf(i), rate(i), i.id.toLongOrNull() ?: 0L)
                        src += SavedPick(a.id, i.categoryId?.let { cats[it] }.orEmpty(), i)
                    }
                }
            }
            if (cands.isEmpty()) null
            else LiteFacets.homeRows(cands, thisYear).map { (id, idx) ->
                // The row shows the title's lowest rating across accounts, worked out in homeRows.
                SavedRow(id, idx.map { i -> src[i].let { sp -> SavedPick(sp.acc, sp.cat, sp.item.copy(rating = cands[i].rating.takeIf { it > 0 }?.let { String.format(java.util.Locale.US, "%.1f", it) })) } })
            }
        } ?: return
        rows.value = toRows(saved, accounts)
        withContext(Dispatchers.IO) {
            try { file(context).writeText(json.encodeToString(kotlinx.serialization.builtins.ListSerializer(SavedRow.serializer()), saved)) }
            catch (_: Exception) { }
        }
    }
}

private const val PREFS = "lite"

/** The saved choice of accounts (null = all). */
internal fun loadAccountChoice(context: android.content.Context) {
    LiteState.accSel = context.getSharedPreferences(PREFS, 0).getStringSet("accounts", null)?.toSet()?.takeIf { it.isNotEmpty() }
    LiteState.kids = context.getSharedPreferences(PREFS, 0).getBoolean("kids", false)
}

private fun saveAccountChoice(context: android.content.Context) {
    context.getSharedPreferences(PREFS, 0).edit().apply {
        val s = LiteState.accSel
        if (s == null) remove("accounts") else putStringSet("accounts", s)
        putBoolean("kids", LiteState.kids)
    }.apply()
}

/** The «الحسابات» button next to the title: what it shows says which accounts are on. */
@Composable
internal fun LiteAccountsButton() {
    val all = liteAllAccounts()
    if (all.size < 2) return
    val sel = LiteState.accSel
    var open by remember { mutableStateOf(false) }
    val on = all.filter { sel == null || it.id in sel }
    val label = when {
        sel == null || on.size == all.size -> "كل الحسابات"
        on.size == 1 -> on.first().label
        else -> "${on.size} حسابات"
    }
    WhChip(if (LiteState.kids) "$label · أطفال" else label, sel != null, icon = Icons.Filled.Person) { open = true }
    if (open) LiteAccountsPanel(all, onClose = { open = false })
}

/** Choose «الكل» or tick the accounts to show; plus the kids mode. Nothing else changes until «تم». */
@Composable
private fun LiteAccountsPanel(all: List<XtreamAccount>, onClose: () -> Unit) {
    val context = LocalContext.current
    var sel by remember { mutableStateOf(LiteState.accSel) }
    var kids by remember { mutableStateOf(LiteState.kids) }
    val first = remember { FocusRequester() }
    val done = {
        LiteState.accSel = sel?.takeIf { it.isNotEmpty() && it.size < all.size }
        LiteState.kids = kids
        saveAccountChoice(context)
        onClose()
    }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.5f)).pointerInput(Unit) { detectTapGestures { onClose() } }) {
            val side = maxWidth > 640.dp
            val panel = if (side) Modifier.align(Alignment.CenterEnd).fillMaxHeight().width((maxWidth * 0.36f).coerceIn(300.dp, 440.dp))
                .clip(RoundedCornerShape(topStart = 24.dp, bottomStart = 24.dp))
            else Modifier.align(Alignment.BottomCenter).fillMaxWidth().heightIn(max = maxHeight * 0.8f).clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
            Column(
                panel.background(Color(0xFF1D1A17)).pointerInput(Unit) { detectTapGestures { } }.verticalScroll(rememberScrollState()).padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("الحسابات", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Color.White)
                LiteCheckRow("كل الحسابات", sel == null, Modifier.focusRequester(first)) { sel = null }
                all.forEach { a ->
                    val on = sel == null || a.id in sel.orEmpty()
                    LiteCheckRow(a.label, sel != null && on) {
                        val cur = sel
                        sel = when {
                            cur == null -> setOf(a.id)
                            a.id in cur -> (cur - a.id).ifEmpty { null }
                            else -> (cur + a.id).takeIf { it.size < all.size }
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))
                LiteCheckRow("وضع الأطفال (كرتون وأنمي وأطفال بس)", kids) { kids = !kids }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
                    StageButton("تم", Icons.Filled.Check, primary = true) { done() }
                }
            }
        }
    }
    LaunchedEffect(Unit) {
        repeat(6) { androidx.compose.runtime.withFrameNanos { }; if (runCatching { first.requestFocus() }.isSuccess) return@LaunchedEffect }
    }
}

@Composable
private fun LiteCheckRow(text: String, on: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier.fillMaxWidth().focusFrame(shape).clip(shape).background(if (on) Gold.copy(alpha = 0.14f) else Color(0xFF221F1B))
            .border(1.dp, if (on) Gold else Color(0xFF2C2823), shape).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(Modifier.size(22.dp).clip(RoundedCornerShape(6.dp)).background(if (on) Gold else Color.Transparent)
            .border(1.5.dp, if (on) Gold else Color(0xFF6B635A), RoundedCornerShape(6.dp)), contentAlignment = Alignment.Center) {
            if (on) Icon(Icons.Filled.Check, contentDescription = null, tint = Color(0xFF1C1206), modifier = Modifier.size(16.dp))
        }
        Text(text, fontSize = 15.sp, color = if (on) Gold else Color.White, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal)
    }
}

/** Whether every account's lists were brought down once already (the first-run screen is then skipped). */
internal fun litePrepared(context: android.content.Context, accounts: List<XtreamAccount>): Boolean {
    if (accounts.isEmpty()) return true
    val done = context.getSharedPreferences(PREFS, 0).getStringSet("prepared", null).orEmpty()
    return accounts.all { it.id in done }
}

/**
 * The first opening after adding accounts, like the other IPTV apps: every account's channels, films and series come down
 * once with a bar that moves till the end, then the app opens. After that it opens at once (the lists refresh quietly).
 */
@Composable
internal fun LitePrepScreen(accounts: List<XtreamAccount>, onDone: () -> Unit) {
    val container = appContainer()
    val context = LocalContext.current
    val kinds = listOf(XtreamKind.LIVE to "القنوات", XtreamKind.MOVIE to "الأفلام", XtreamKind.SERIES to "المسلسلات")
    val total = accounts.size * kinds.size
    var finished by remember { mutableIntStateOf(0) }
    val status = remember { mutableStateMapOf<String, String>() }
    var canSkip by remember { mutableStateOf(false) }
    val finish = {
        val prefs = context.getSharedPreferences(PREFS, 0)
        prefs.edit().putStringSet("prepared", prefs.getStringSet("prepared", null).orEmpty() + accounts.map { it.id }).apply()
        onDone()
    }
    LaunchedEffect(accounts) {
        for (a in accounts) {
            var failed = 0
            for ((k, label) in kinds) {
                status[a.id] = "$label…"
                val n = try { container.xtream.all(k, a).size } catch (c: CancellationException) { throw c } catch (_: Exception) { -1 }
                if (n <= 0) failed++
                finished++
            }
            status[a.id] = if (failed == 0) "تم" else if (failed == kinds.size) "ما وصلنا للسيرفر" else "تم (بعض القوائم ما وصلت)"
        }
        status["home"] = "نرتّب الرئيسية…"
        try { LiteHomeRows.refresh(context, container.xtream, accounts) } catch (c: CancellationException) { throw c } catch (_: Exception) { }
        finish()
    }
    LaunchedEffect(Unit) { delay(20_000); canSkip = true }
    val progress = if (total == 0) 1f else finished.toFloat() / total
    val animated by androidx.compose.animation.core.animateFloatAsState(progress, tween(600), label = "prep")
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background), contentAlignment = Alignment.Center) {
        Column(
            Modifier.widthIn(max = 520.dp).fillMaxWidth().padding(28.dp).verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(androidx.compose.ui.text.buildAnnotatedString {
                append("Watch Hub ")
                pushStyle(androidx.compose.ui.text.SpanStyle(color = Gold)); append("IPTV"); pop()
            }, fontSize = 28.sp, fontWeight = FontWeight.ExtraBold, color = Color.White)
            Text("نجهّز حساباتك… مرة وحدة بس", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Color.White)
            Row(Modifier.fillMaxWidth()) {
                Text("الإجمالي", fontSize = 13.sp, color = Color.White.copy(alpha = 0.7f), modifier = Modifier.weight(1f))
                Text("${(animated * 100).toInt()}%", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Gold)
            }
            Box(Modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(6.dp)).background(Color(0xFF2A2520))) {
                Box(Modifier.fillMaxWidth(animated.coerceIn(0f, 1f)).fillMaxHeight().clip(RoundedCornerShape(6.dp)).background(Gold))
            }
            accounts.forEach { a ->
                val st = status[a.id] ?: "ينتظر"
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(a.label, fontSize = 14.sp, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    Text(st, fontSize = 13.sp, color = if (st.startsWith("تم")) Gold else Color.White.copy(alpha = 0.7f))
                }
            }
            status["home"]?.let { Text(it, fontSize = 13.sp, color = Color.White.copy(alpha = 0.7f)) }
            Text("بعدها التطبيق يفتح على طول، والقوائم تتحدث بهدوء ورا كل كم ساعة", fontSize = 12.sp,
                color = Color.White.copy(alpha = 0.5f))
            if (canSkip) StageButton("كمّل بدون انتظار", null, primary = false) { finish() }
        }
    }
}
