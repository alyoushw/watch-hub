package com.alyoushw.watchhub.car

import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.util.LruCache
import androidx.car.app.CarContext
import androidx.car.app.Screen
import androidx.car.app.constraints.ConstraintManager
import androidx.car.app.model.Action
import androidx.car.app.model.CarIcon
import androidx.car.app.model.GridItem
import androidx.car.app.model.GridTemplate
import androidx.car.app.model.ItemList
import androidx.car.app.model.ListTemplate
import androidx.car.app.model.Row
import androidx.car.app.model.SearchTemplate
import androidx.car.app.model.Template
import androidx.core.graphics.drawable.IconCompat
import androidx.media3.common.C
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.alyoushw.watchhub.R
import com.alyoushw.watchhub.WatchHubApp
import com.alyoushw.watchhub.data.WatchEntry
import com.alyoushw.watchhub.data.XtreamAccount
import com.alyoushw.watchhub.data.XtreamApi
import com.alyoushw.watchhub.data.XtreamCategory
import com.alyoushw.watchhub.data.XtreamItem
import com.alyoushw.watchhub.data.XtreamKind
import com.alyoushw.watchhub.data.XtreamSeries
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What every car screen shares: the app's container, a scope that ends with the screen, the host's sizes and posters. */
abstract class CarScreen(context: CarContext) : Screen(context) {
    protected val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    protected val container get() = (carContext.applicationContext as WatchHubApp).container

    private fun hostLimit(type: Int) = runCatching { carContext.getCarService(ConstraintManager::class.java).getContentLimit(type) }
        .getOrDefault(6).coerceIn(6, 60)

    /** How many rows / tiles the car shows on one page. */
    protected val listLimit: Int by lazy { hostLimit(ConstraintManager.CONTENT_LIMIT_TYPE_LIST) }
    protected val gridLimit: Int by lazy { hostLimit(ConstraintManager.CONTENT_LIMIT_TYPE_GRID) }

    init {
        lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onDestroy(owner: LifecycleOwner) { scope.cancel(); released() }
        })
    }

    protected open fun released() {}

    protected fun accounts(): List<XtreamAccount> = container.settings.xtreamAccounts.value.filter { it.isComplete }

    protected fun icon(res: Int) = CarIcon.Builder(IconCompat.createWithResource(carContext, res)).build()

    // --- Posters and logos: small copies (240 px), loaded once and kept for every screen. ---
    private val asked = HashSet<String>()
    private var imageJob: Job? = null

    /** The poster for [url] when it is loaded, else [fallback] while it loads (the page redraws once they are in). */
    protected fun poster(url: String?, fallback: Int): CarIcon {
        if (url.isNullOrBlank()) return icon(fallback)
        images.get(url)?.let { return CarIcon.Builder(IconCompat.createWithBitmap(it)).build() }
        if (asked.add(url)) {
            imageJob?.cancel()
            val wanted = asked.filter { images.get(it) == null }
            imageJob = scope.launch {
                delay(50)
                val got = wanted.map { u -> async { u to loadBitmap(u) } }.awaitAll()
                got.forEach { (u, b) -> if (b != null) images.put(u, b) }
                if (got.any { it.second != null }) invalidate()
            }
        }
        return icon(fallback)
    }

    private suspend fun loadBitmap(url: String): Bitmap? = try {
        val r = carContext.imageLoader.execute(ImageRequest.Builder(carContext).data(url).size(240).allowHardware(false).build())
        val d = (r as? SuccessResult)?.drawable
        (d as? BitmapDrawable)?.bitmap ?: d?.let {
            Bitmap.createBitmap(240, 240, Bitmap.Config.ARGB_8888).also { b -> it.setBounds(0, 0, 240, 240); it.draw(android.graphics.Canvas(b)) }
        }
    } catch (c: CancellationException) { throw c } catch (_: Exception) { null }

    protected fun row(title: String, text: String? = null, browsable: Boolean = false, image: CarIcon? = null, onClick: () -> Unit): Row =
        Row.Builder().setTitle(title.ifBlank { " " }).apply {
            if (!text.isNullOrBlank()) addText(text)
            if (image != null) setImage(image, Row.IMAGE_TYPE_LARGE)
        }.setOnClickListener(onClick).setBrowsable(browsable).build()

    protected fun tile(title: String, text: String? = null, image: CarIcon, onClick: () -> Unit): GridItem =
        GridItem.Builder().setTitle(title.ifBlank { " " }).apply { if (!text.isNullOrBlank()) setText(text) }
            .setImage(image, GridItem.IMAGE_TYPE_LARGE).setOnClickListener(onClick).build()

    /** A list page: loading while [rows] is null; a long list a page at a time, the last row opening the next page. */
    protected fun list(title: String, rows: List<Row>?, empty: String = "ما فيه شي هنا", more: (() -> Unit)? = null): Template {
        val b = ListTemplate.Builder().setTitle(title).setHeaderAction(Action.BACK)
        if (rows == null) return b.setLoading(true).build()
        val items = ItemList.Builder()
        if (rows.isEmpty()) items.setNoItemsMessage(empty)
        else {
            rows.take(if (more != null) listLimit - 1 else listLimit).forEach(items::addItem)
            if (more != null) items.addItem(row("المزيد…", browsable = true, onClick = more))
        }
        return b.setSingleList(items.build()).build()
    }

    /** A page of big tiles (posters, logos), paged the same way. */
    protected fun grid(title: String, tiles: List<GridItem>?, empty: String = "ما فيه شي هنا", home: Boolean = false, more: (() -> Unit)? = null): Template {
        val b = GridTemplate.Builder().setTitle(title).setHeaderAction(if (home) Action.APP_ICON else Action.BACK)
        if (tiles == null) return b.setLoading(true).build()
        val items = ItemList.Builder()
        if (tiles.isEmpty()) items.setNoItemsMessage(empty)
        else {
            tiles.take(if (more != null) gridLimit - 1 else gridLimit).forEach(items::addItem)
            if (more != null) items.addItem(tile("المزيد", image = icon(R.drawable.ic_car_more), onClick = more))
        }
        return b.setSingleList(items.build()).build()
    }

    /** Loads in the background, then redraws; a failure shows a message instead of crashing. */
    protected fun <T> load(block: suspend () -> T, onError: (String) -> Unit, done: (T) -> Unit) {
        scope.launch {
            try { done(block()) }
            catch (c: CancellationException) { throw c }
            catch (e: Exception) { onError(e.message ?: "تعذّر التحميل") }
            invalidate()
        }
    }

    /** Plays a history entry: a whole series as a queue (next / previous episode), a film or a channel on its own. */
    protected fun play(e: WatchEntry) {
        val account = container.settings.xtreamAccount(e.accountId)
        val seriesId = e.seriesId
        if (e.kind == WatchEntry.EPISODE && seriesId != null && account != null) {
            scope.launch {
                val queue = try {
                    val s = container.xtream.series(seriesId, account)
                    s.episodes.map { ep -> CarItem(container.xtream.playUrls(ep, account), WatchEntry.episode(account, seriesId, s.name, s.cover, ep).copy(tmdbId = e.tmdbId)) }
                } catch (c: CancellationException) { throw c } catch (_: Exception) { emptyList() }
                val at = queue.indexOfFirst { it.entry.itemId == e.itemId }
                if (at < 0) screenManager.push(CarPlayerScreen(carContext, listOf(CarItem(container.xtream.playUrls(e), e)), 0))
                else screenManager.push(CarPlayerScreen(carContext, queue, if (e.finished && at < queue.lastIndex) at + 1 else at))
            }
        } else screenManager.push(CarPlayerScreen(carContext, listOf(CarItem(container.xtream.playUrls(e), e)), 0))
    }

    protected fun history(): List<WatchEntry> = iptvHistory(container.history.entries.value, accounts().map { it.id }.toSet())

    companion object {
        private val images = LruCache<String, Bitmap>(120)
    }
}

/** One thing to play: its links (tried in order) and its history entry. */
class CarItem(
    val urls: List<String>,
    val entry: WatchEntry,
    /** From a source: the video's kind, the headers its site asks for, and its subtitles. */
    val mime: String? = null,
    val headers: Map<String, String> = emptyMap(),
    val subs: List<com.alyoushw.watchhub.data.SourceSubtitle> = emptyList(),
)

/** The first page: big tiles for what I watch, my channels and search. */
/** [onHome]: back on the app's own screen, at its home page. */
class CarHomeScreen(context: CarContext, private val onHome: () -> Unit = {}) : CarScreen(context) {
    override fun onGetTemplate(): Template = grid("Watch Hub", listOf(
        tile("كمّل المشاهدة", image = icon(R.drawable.ic_car_continue)) { screenManager.push(CarContinueScreen(carContext)) },
        tile("مسلسلاتي", image = icon(R.drawable.ic_car_series)) { screenManager.push(CarMySeriesScreen(carContext)) },
        tile("آخر القنوات", image = icon(R.drawable.ic_car_tv)) { screenManager.push(CarRecentChannelsScreen(carContext)) },
        tile("كل القنوات", image = icon(R.drawable.ic_car_live)) {
            val a = accounts()
            screenManager.push(if (a.size == 1) CarCategoriesScreen(carContext, a[0]) else CarAccountsScreen(carContext))
        },
        tile("بحث", image = icon(R.drawable.ic_car_search)) { screenManager.push(CarSearchScreen(carContext)) },
        // Back to the app's own main screen (the one drawn on the car's screen).
        tile("الواجهة الرئيسية", image = icon(R.drawable.ic_car_home)) { onHome(); screenManager.popToRoot() },
    ))
}

/** The IPTV entries of my history, newest first; a series once (its latest episode). */
internal fun iptvHistory(entries: List<WatchEntry>, accountIds: Set<String>): List<WatchEntry> =
    entries.filter { it.accountId in accountIds && it.sourceRef == null && it.animeRef == null && it.fourURef == null }
        .sortedByDescending { it.updatedAt }
        .distinctBy { if (it.kind == WatchEntry.EPISODE && it.seriesId != null) "s:${it.accountId}:${it.seriesId}" else it.key }

/**
 * «كمّل المشاهدة» like the app's row (one card a show, what I removed stays out), only what the car can play from my
 * accounts, and only what I am still watching: touched in the last [days] days.
 */
internal fun continueNow(list: List<WatchEntry>, accountIds: Set<String>, now: Long, days: Int = 30, anime: Boolean = false): List<WatchEntry> =
    list.filter {
        val iptv = it.accountId in accountIds && it.sourceRef == null && it.animeRef == null && it.fourURef == null &&
            (it.kind == WatchEntry.EPISODE || (it.kind == WatchEntry.MOVIE && !it.finished))
        // Anime from Animeify (the car's own page plays it), where the page asks for it.
        val fromAnime = anime && it.kind == WatchEntry.ANIME && it.animeRef != null && !(it.animeRef?.type == "MOVIE" && it.finished)
        (iptv || fromAnime) && now - it.updatedAt < days * 86_400_000L
    }.take(20)

/** Series and films I stopped in (channels have their own page). */
class CarContinueScreen(context: CarContext, private val offset: Int = 0) : CarScreen(context) {
    override fun onGetTemplate(): Template {
        val ids = accounts().map { it.id }.toSet()
        val page = continueNow(container.history.continueList(), ids, System.currentTimeMillis()).drop(offset)
        val more = if (page.size > gridLimit) ({ screenManager.push(CarContinueScreen(carContext, offset + gridLimit - 1)) }) else null
        return grid("كمّل المشاهدة", page.map { e ->
            val text = when {
                e.durationMs > 0 && !e.finished -> listOfNotNull(e.subtitle?.substringBefore(" · ", e.subtitle)?.takeIf { e.isEpisode }, "${(e.progress * 100).toInt()}٪").joinToString(" · ")
                else -> e.subtitle?.substringBefore(" · ")
            }
            tile(e.title, text, poster(e.image, R.drawable.ic_car_series)) { play(e) }
        }, "ما فيه مسلسل ولا فيلم تكمّله من اشتراكاتك", more = more)
    }
}

/** The channels I watched last; the list is the queue, so «التالية» moves between them. */
class CarRecentChannelsScreen(context: CarContext) : CarScreen(context) {
    override fun onGetTemplate(): Template {
        val live = history().filter { it.isLive }.take(gridLimit)
        return grid("آخر القنوات", live.mapIndexed { i, e ->
            tile(e.title, image = poster(e.image, R.drawable.ic_car_tv)) {
                screenManager.push(CarPlayerScreen(carContext, live.map { CarItem(container.xtream.playUrls(it), it) }, i))
            }
        }, "ما شفت قنوات من اشتراكاتك للحين")
    }
}

class CarAccountsScreen(context: CarContext) : CarScreen(context) {
    override fun onGetTemplate(): Template =
        list("اشتراكاتي", accounts().map { a -> row(a.label, browsable = true) { screenManager.push(CarCategoriesScreen(carContext, a)) } },
            "أضف حساب IPTV من التطبيق في الجوال")
}

class CarCategoriesScreen(context: CarContext, private val account: XtreamAccount, private val offset: Int = 0,
    known: List<XtreamCategory>? = null) : CarScreen(context) {
    private var cats: List<XtreamCategory>? = known
    private var error: String? = null

    init { if (cats == null) load({ container.xtream.categories(XtreamKind.LIVE, account) }, { error = it }) { cats = it } }

    override fun onGetTemplate(): Template {
        val c = cats ?: return list(account.label, if (error != null) emptyList() else null, error ?: "")
        val page = c.drop(offset)
        val more = if (page.size > listLimit) ({ screenManager.push(CarCategoriesScreen(carContext, account, offset + listLimit - 1, c)) }) else null
        return list(account.label, page.map { cat -> row(cat.name, browsable = true) { screenManager.push(CarChannelsScreen(carContext, account, cat)) } },
            "ما فيه أقسام", more = more)
    }
}

/** A category's channels as logo tiles; the whole category is the queue. */
class CarChannelsScreen(context: CarContext, private val account: XtreamAccount, private val category: XtreamCategory,
    private val offset: Int = 0, known: List<XtreamItem>? = null) : CarScreen(context) {
    private var channels = known
    private var error: String? = null

    init {
        if (channels == null) load({ container.xtream.all(XtreamKind.LIVE, account).filter { it.categoryId == category.id } }, { error = it }) { channels = it }
    }

    override fun onGetTemplate(): Template {
        val c = channels ?: return grid(category.name, if (error != null) emptyList() else null, error ?: "")
        val page = c.drop(offset)
        val more = if (page.size > gridLimit) ({ screenManager.push(CarChannelsScreen(carContext, account, category, offset + gridLimit - 1, c)) }) else null
        return grid(category.name, page.take(gridLimit).mapIndexed { i, item ->
            tile(item.name, image = poster(item.image, R.drawable.ic_car_tv)) {
                val queue = c.map { CarItem(container.xtream.playUrls(it, account), WatchEntry.live(it, account)) }
                screenManager.push(CarPlayerScreen(carContext, queue, offset + i))
            }
        }, "ما فيه قنوات", more = more)
    }
}

/** The series I watch from my subscriptions, as posters, newest first. */
class CarMySeriesScreen(context: CarContext, private val offset: Int = 0) : CarScreen(context) {
    override fun onGetTemplate(): Template {
        val page = history().filter { it.kind == WatchEntry.EPISODE && it.seriesId != null }.drop(offset)
        val more = if (page.size > gridLimit) ({ screenManager.push(CarMySeriesScreen(carContext, offset + gridLimit - 1)) }) else null
        return grid("مسلسلاتي", page.take(gridLimit).map { e ->
            tile(e.title, e.subtitle?.substringBefore(" · ", e.subtitle.orEmpty()), poster(e.image, R.drawable.ic_car_series)) {
                val account = container.settings.xtreamAccount(e.accountId) ?: return@tile
                screenManager.push(CarSeasonsScreen(carContext, account, e.seriesId.orEmpty(), e.title))
            }
        }, "ما فيه مسلسلات تتابعها من اشتراكاتك. دوّر عليها من «بحث»", more = more)
    }
}

class CarSeasonsScreen(context: CarContext, private val account: XtreamAccount, private val seriesId: String, private val name: String) : CarScreen(context) {
    private var series: XtreamSeries? = null
    private var error: String? = null

    init { load({ container.xtream.series(seriesId, account) }, { error = it }) { series = it } }

    override fun onGetTemplate(): Template {
        val s = series ?: return list(name, if (error != null) emptyList() else null, error ?: "")
        val seasons = s.episodes.groupBy { it.season }.toSortedMap()
        if (seasons.size == 1) {
            // One season: straight to its episodes.
            val (n, _) = seasons.entries.first()
            return CarEpisodesScreen.template(carContext, container, account, seriesId, s, n, 0, listLimit) { off ->
                screenManager.push(CarEpisodesScreen(carContext, account, seriesId, s, n, off))
            }
        }
        val cover = poster(s.cover, R.drawable.ic_car_series)
        return list(name, seasons.map { (n, eps) ->
            row("الموسم $n", "${eps.size} حلقة", browsable = true, image = cover) { screenManager.push(CarEpisodesScreen(carContext, account, seriesId, s, n)) }
        }, "ما فيه حلقات")
    }
}

class CarEpisodesScreen(context: CarContext, private val account: XtreamAccount, private val seriesId: String,
    private val series: XtreamSeries, private val season: Int, private val offset: Int = 0) : CarScreen(context) {
    override fun onGetTemplate(): Template = template(carContext, container, account, seriesId, series, season, offset, listLimit) { off ->
        screenManager.push(CarEpisodesScreen(carContext, account, seriesId, series, season, off))
    }

    companion object {
        /** A season's episodes with what I watched; choosing one plays the whole series from there. */
        fun template(ctx: CarContext, container: com.alyoushw.watchhub.AppContainer, account: XtreamAccount,
            seriesId: String, series: XtreamSeries, season: Int, offset: Int, limit: Int, more: (Int) -> Unit): Template {
            val eps = series.episodes.filter { it.season == season }
            val page = eps.drop(offset)
            val hasMore = page.size > limit
            val items = ItemList.Builder()
            if (page.isEmpty()) items.setNoItemsMessage("ما فيه حلقات")
            page.take(if (hasMore) limit - 1 else limit).forEach { ep ->
                val seen = container.history.get(WatchEntry.keyOf(account, WatchEntry.EPISODE, ep.id))
                val state = when {
                    seen == null -> null
                    seen.finished -> "تمت المشاهدة"
                    seen.positionMs > 0 -> "وقفت عند ${(seen.progress * 100).toInt()}٪"
                    else -> null
                }
                items.addItem(Row.Builder().setTitle("الحلقة ${ep.number}").apply {
                    listOfNotNull(ep.title.takeIf { !it.startsWith("الحلقة") }, state).joinToString(" · ").takeIf { it.isNotBlank() }?.let(::addText)
                }.setOnClickListener {
                    val queue = series.episodes.map { CarItem(container.xtream.playUrls(it, account), WatchEntry.episode(account, seriesId, series.name, series.cover, it)) }
                    ctx.getCarService(androidx.car.app.ScreenManager::class.java)
                        .push(CarPlayerScreen(ctx, queue, series.episodes.indexOfFirst { it.id == ep.id }.coerceAtLeast(0)))
                }.build())
            }
            if (hasMore) items.addItem(Row.Builder().setTitle("المزيد…").setBrowsable(true).setOnClickListener { more(offset + limit - 1) }.build())
            return ListTemplate.Builder().setTitle("${series.name.ifBlank { "الحلقات" }} · الموسم $season").setHeaderAction(Action.BACK)
                .setSingleList(items.build()).build()
        }
    }
}

/** One search hit: a series, a film or a channel in one of my accounts. */
class CarHit(val item: XtreamItem, val account: XtreamAccount)

/**
 * The best matches for [query] among [names] (already normalized): names that start with it first, then names that
 * contain it, each in their order. Every word of the query must be in the name.
 */
internal fun searchIndexes(names: List<String>, query: String, max: Int): List<Int> {
    val q = query.trim()
    if (q.isEmpty()) return emptyList()
    val words = q.split(' ').filter { it.isNotBlank() }
    val starts = ArrayList<Int>(); val contains = ArrayList<Int>()
    for (i in names.indices) {
        val n = names[i]
        if (!words.all { n.contains(it) }) continue
        if (n.startsWith(q)) { starts += i; if (starts.size >= max) break } else if (contains.size < max) contains += i
    }
    return (starts + contains).take(max)
}

/** Search in my subscriptions: series first, then films, then channels. */
class CarSearchScreen(context: CarContext) : CarScreen(context) {
    private var query = ""
    private var hits: List<CarHit>? = emptyList()
    private var job: Job? = null

    private fun search(text: String, wait: Long) {
        query = text
        job?.cancel()
        if (text.isBlank()) { hits = emptyList(); invalidate(); return }
        job = scope.launch {
            delay(wait)
            hits = null; invalidate()
            val q = XtreamApi.normalizeTitle(text)
            val found = try {
                withContext(Dispatchers.Default) {
                    val out = ArrayList<CarHit>()
                    for (kind in listOf(XtreamKind.SERIES, XtreamKind.MOVIE, XtreamKind.LIVE)) for (a in accounts()) {
                        if (out.size >= listLimit) break
                        val all = try { container.xtream.all(kind, a) } catch (c: CancellationException) { throw c } catch (_: Exception) { continue }
                        val names = normalized(a, kind, all)
                        searchIndexes(names, q, listLimit - out.size).forEach { out += CarHit(all[it], a) }
                    }
                    out
                }
            } catch (c: CancellationException) { throw c } catch (_: Exception) { emptyList() }
            hits = found; invalidate()
        }
    }

    override fun onGetTemplate(): Template {
        val b = SearchTemplate.Builder(object : SearchTemplate.SearchCallback {
            // Only remember the text while typing: redrawing the page would close the car's keyboard.
            override fun onSearchTextChanged(searchText: String) { query = searchText }
            override fun onSearchSubmitted(searchText: String) { search(searchText, 0) }
        }).setHeaderAction(Action.BACK).setSearchHint("مسلسل، فيلم أو قناة").setShowKeyboardByDefault(true)
        if (query.isNotEmpty()) b.setInitialSearchText(query)
        val h = hits ?: return b.setLoading(true).build()
        val items = ItemList.Builder()
        if (h.isEmpty()) items.setNoItemsMessage(if (query.isBlank()) "اكتب اسم مسلسل أو فيلم أو قناة" else "ما لقيت «$query» في اشتراكاتك")
        h.forEach { hit ->
            val it0 = hit.item
            val what = when (it0.kind) { XtreamKind.SERIES -> "مسلسل"; XtreamKind.MOVIE -> "فيلم"; XtreamKind.LIVE -> "قناة" }
            val fallback = if (it0.kind == XtreamKind.LIVE) R.drawable.ic_car_tv else R.drawable.ic_car_series
            items.addItem(row(it0.name, what, browsable = it0.kind == XtreamKind.SERIES, image = poster(it0.image, fallback)) {
                when (it0.kind) {
                    XtreamKind.SERIES -> screenManager.push(CarSeasonsScreen(carContext, hit.account, it0.id, it0.name))
                    XtreamKind.MOVIE -> screenManager.push(CarPlayerScreen(carContext, listOf(CarItem(container.xtream.playUrls(it0, hit.account), WatchEntry.movie(it0, hit.account))), 0))
                    XtreamKind.LIVE -> screenManager.push(CarPlayerScreen(carContext, listOf(CarItem(container.xtream.playUrls(it0, hit.account), WatchEntry.live(it0, hit.account))), 0))
                }
            })
        }
        return b.setItemList(items.build()).build()
    }

    companion object {
        /** Normalized names per account and kind, kept while the list itself is the same. */
        private val names = HashMap<String, Pair<List<XtreamItem>, List<String>>>()

        @Synchronized fun normalized(a: XtreamAccount, kind: XtreamKind, all: List<XtreamItem>): List<String> {
            val key = "${a.id}|$kind"
            names[key]?.let { (list, n) -> if (list === all) return n }
            val n = all.map { XtreamApi.normalizeTitle(it.name) }
            names[key] = all to n
            return n
        }
    }
}

/** The player's «المزيد»: next / previous, sound, subtitles, picture size and closing the player. */
class CarPlayerMenu(context: CarContext, private val player: androidx.media3.common.Player, private val hasNext: Boolean,
    private val hasPrevious: Boolean, private val live: Boolean, private var zoom: Boolean,
    private val onNext: () -> Unit, private val onPrevious: () -> Unit, private val onZoom: () -> Unit, private val onClose: () -> Unit) : CarScreen(context) {
    override fun onGetTemplate(): Template {
        val what = if (live) "القناة" else "الحلقة"
        val audio = carTracks(player, C.TRACK_TYPE_AUDIO)
        val text = carTracks(player, C.TRACK_TYPE_TEXT)
        return list("المشغّل", listOfNotNull(
            row("$what التالية") { screenManager.pop(); onNext() }.takeIf { hasNext },
            row("$what السابقة") { screenManager.pop(); onPrevious() }.takeIf { hasPrevious },
            row("الصوت", audio.firstOrNull { it.selected }?.label ?: "تلقائي", browsable = true) {
                screenManager.push(CarTracksScreen(carContext, player, C.TRACK_TYPE_AUDIO))
            }.takeIf { audio.size > 1 },
            row("الترجمة", text.firstOrNull { it.selected }?.label ?: "بدون", browsable = true) {
                screenManager.push(CarTracksScreen(carContext, player, C.TRACK_TYPE_TEXT))
            }.takeIf { text.isNotEmpty() },
            row("حجم الصورة", if (zoom) "ملء الشاشة" else "الصورة كاملة") { zoom = !zoom; onZoom(); invalidate() },
            row("إغلاق المشغّل") { screenManager.pop(); onClose() },
        ))
    }
}

/** One sound or subtitle track of what is playing. */
class CarTrack(val label: String, val selected: Boolean, val group: androidx.media3.common.Tracks.Group, val index: Int)

/** The playable tracks of [type] in what is playing, named by language (in Arabic) and channels. */
internal fun carTracks(player: androidx.media3.common.Player, type: Int): List<CarTrack> {
    val out = ArrayList<CarTrack>()
    for (g in player.currentTracks.groups) {
        if (g.type != type) continue
        for (i in 0 until g.length) {
            if (!g.isTrackSupported(i)) continue
            val f = g.getTrackFormat(i)
            val lang = f.language?.takeIf { it.isNotBlank() && it != "und" }
                ?.let { java.util.Locale(it).getDisplayLanguage(java.util.Locale("ar")).ifBlank { it } }
            val extra = when {
                type == C.TRACK_TYPE_AUDIO && f.channelCount >= 6 -> "محيطي"
                type == C.TRACK_TYPE_AUDIO && f.channelCount == 2 -> "ستيريو"
                else -> null
            }
            val name = listOfNotNull(f.label?.takeIf { it.isNotBlank() } ?: lang, extra).joinToString(" · ")
                .ifBlank { (if (type == C.TRACK_TYPE_AUDIO) "صوت " else "ترجمة ") + (out.size + 1) }
            out += CarTrack(name, g.isTrackSelected(i), g, i)
        }
    }
    return out
}

class CarTracksScreen(context: CarContext, private val player: androidx.media3.common.Player, private val type: Int) : CarScreen(context) {
    override fun onGetTemplate(): Template {
        val tracks = carTracks(player, type)
        val off = type == C.TRACK_TYPE_TEXT && player.trackSelectionParameters.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT)
        val rows = tracks.map { t ->
            row(t.label, if (t.selected && !off) "مختار" else null, image = if (t.selected && !off) icon(R.drawable.ic_car_check) else null) {
                player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                    .setTrackTypeDisabled(type, false)
                    .setOverrideForType(androidx.media3.common.TrackSelectionOverride(t.group.mediaTrackGroup, t.index)).build()
                screenManager.pop()
            }
        }
        val none = if (type == C.TRACK_TYPE_TEXT) listOf(row("بدون ترجمة", if (off) "مختار" else null, image = if (off) icon(R.drawable.ic_car_check) else null) {
            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build()
            screenManager.pop()
        }) else emptyList()
        return list(if (type == C.TRACK_TYPE_AUDIO) "الصوت" else "الترجمة", none + rows, "ما فيه اختيارات")
    }
}
