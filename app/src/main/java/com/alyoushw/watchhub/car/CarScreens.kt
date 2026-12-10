package com.alyoushw.watchhub.car

import androidx.car.app.CarContext
import androidx.car.app.Screen
import androidx.car.app.constraints.ConstraintManager
import androidx.car.app.model.Action
import androidx.car.app.model.ItemList
import androidx.car.app.model.ListTemplate
import androidx.car.app.model.Row
import androidx.car.app.model.Template
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.alyoushw.watchhub.WatchHubApp
import com.alyoushw.watchhub.data.WatchEntry
import com.alyoushw.watchhub.data.XtreamAccount
import com.alyoushw.watchhub.data.XtreamCategory
import com.alyoushw.watchhub.data.XtreamKind
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** What every car screen shares: the app's container, a scope that ends with the screen, and the host's list size. */
abstract class CarScreen(context: CarContext) : Screen(context) {
    protected val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    protected val container get() = (carContext.applicationContext as WatchHubApp).container

    /** How many rows the car shows in one list (fewer while driving on some cars); at least 6. */
    protected val limit: Int by lazy {
        runCatching { carContext.getCarService(ConstraintManager::class.java).getContentLimit(ConstraintManager.CONTENT_LIMIT_TYPE_LIST) }
            .getOrDefault(6).coerceIn(6, 100)
    }

    init {
        lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onDestroy(owner: LifecycleOwner) { scope.cancel(); released() }
        })
    }

    protected open fun released() {}

    protected fun accounts(): List<XtreamAccount> = container.settings.xtreamAccounts.value.filter { it.isComplete }

    protected fun row(title: String, text: String? = null, browsable: Boolean = false, onClick: () -> Unit): Row =
        Row.Builder().setTitle(title.ifBlank { " " }).apply { if (!text.isNullOrBlank()) addText(text) }
            .setOnClickListener(onClick).setBrowsable(browsable).build()

    /**
     * A list page: loading while [rows] is null, a message when empty. A long list is shown a page at a time, the last
     * row opening the next page ([more]).
     */
    protected fun list(title: String, rows: List<Row>?, empty: String = "ما فيه شي هنا", home: Boolean = false, more: (() -> Unit)? = null): Template {
        val b = ListTemplate.Builder().setTitle(title).setHeaderAction(if (home) Action.APP_ICON else Action.BACK)
        if (rows == null) return b.setLoading(true).build()
        val items = ItemList.Builder()
        if (rows.isEmpty()) items.setNoItemsMessage(empty)
        else {
            val room = if (more != null) limit - 1 else limit
            rows.take(room).forEach(items::addItem)
            if (more != null) items.addItem(row("المزيد…", browsable = true, onClick = more))
        }
        return b.setSingleList(items.build()).build()
    }

    /** Loads in the background, then redraws; a failure shows [onError]'s message instead of crashing. */
    protected fun <T> load(block: suspend () -> T, onError: (String) -> Unit, done: (T) -> Unit) {
        scope.launch {
            try { done(block()) }
            catch (c: kotlinx.coroutines.CancellationException) { throw c }
            catch (e: Exception) { onError(e.message ?: "تعذّر التحميل") }
            invalidate()
        }
    }

    /** Plays a history entry: a whole series as a queue (next / previous episode), a film or a channel on its own. */
    protected fun play(e: WatchEntry) {
        val account = container.settings.xtreamAccount(e.accountId)
        if (e.kind == WatchEntry.EPISODE && e.seriesId != null && account != null) {
            scope.launch {
                val queue = try {
                    val s = container.xtream.series(e.seriesId, account)
                    s.episodes.map { ep -> CarItem(container.xtream.playUrls(ep, account), WatchEntry.episode(account, e.seriesId, s.name, s.cover, ep).copy(tmdbId = e.tmdbId)) }
                } catch (c: kotlinx.coroutines.CancellationException) { throw c } catch (_: Exception) { emptyList() }
                val at = queue.indexOfFirst { it.entry.itemId == e.itemId }
                if (at < 0) screenManager.push(CarPlayerScreen(carContext, listOf(CarItem(container.xtream.playUrls(e), e)), 0))
                else screenManager.push(CarPlayerScreen(carContext, queue, if (e.finished && at < queue.lastIndex) at + 1 else at))
            }
        } else screenManager.push(CarPlayerScreen(carContext, listOf(CarItem(container.xtream.playUrls(e), e)), 0))
    }
}

/** One thing to play: its links (tried in order) and its history entry. */
class CarItem(val urls: List<String>, val entry: WatchEntry)

/** The first page: what I was watching, my channels, my series. */
class CarHomeScreen(context: CarContext) : CarScreen(context) {
    override fun onGetTemplate(): Template = list("Watch Hub", listOf(
        row("تابع المشاهدة", "آخر اللي شفته من اشتراكاتي", browsable = true) { screenManager.push(CarContinueScreen(carContext)) },
        row("القنوات", "قنوات اشتراكاتي", browsable = true) {
            val a = accounts()
            screenManager.push(if (a.size == 1) CarCategoriesScreen(carContext, a[0]) else CarAccountsScreen(carContext))
        },
        row("مسلسلاتي", "المسلسلات اللي أتابعها", browsable = true) { screenManager.push(CarMySeriesScreen(carContext)) },
    ), home = true)
}

/** The IPTV entries of my history, newest first; a series once (its latest episode). */
internal fun iptvHistory(entries: List<WatchEntry>, accountIds: Set<String>): List<WatchEntry> =
    entries.filter { it.accountId in accountIds && it.sourceRef == null && it.animeRef == null && it.fourURef == null }
        .sortedByDescending { it.updatedAt }
        .distinctBy { if (it.kind == WatchEntry.EPISODE && it.seriesId != null) "s:${it.accountId}:${it.seriesId}" else it.key }

class CarContinueScreen(context: CarContext, private val offset: Int = 0) : CarScreen(context) {
    override fun onGetTemplate(): Template {
        val all = iptvHistory(container.history.entries.value, accounts().map { it.id }.toSet())
        val page = all.drop(offset)
        val rows = page.map { e ->
            val where = when {
                e.isLive -> "قناة"
                e.durationMs > 0 && !e.finished -> listOfNotNull(e.subtitle, "${(e.progress * 100).toInt()}٪").joinToString(" · ")
                else -> e.subtitle
            }
            row(e.title, where) { play(e) }
        }
        val more = if (page.size > limit) ({ screenManager.push(CarContinueScreen(carContext, offset + limit - 1)) }) else null
        return list("تابع المشاهدة", rows, "ما فيه شي تتابعه من اشتراكاتك", more = more)
    }
}

class CarAccountsScreen(context: CarContext) : CarScreen(context) {
    override fun onGetTemplate(): Template =
        list("اشتراكاتي", accounts().map { a -> row(a.label, browsable = true) { screenManager.push(CarCategoriesScreen(carContext, a)) } },
            "أضف حساب IPTV من التطبيق في الجوال")
}

class CarCategoriesScreen(context: CarContext, private val account: XtreamAccount, private val offset: Int = 0,
    private val known: List<XtreamCategory>? = null) : CarScreen(context) {
    private var cats: List<XtreamCategory>? = known
    private var error: String? = null

    init { if (cats == null) load({ container.xtream.categories(XtreamKind.LIVE, account) }, { error = it }) { cats = it } }

    override fun onGetTemplate(): Template {
        val c = cats ?: return list(account.label, if (error != null) emptyList() else null, error ?: "")
        val page = c.drop(offset)
        val more = if (page.size > limit) ({ screenManager.push(CarCategoriesScreen(carContext, account, offset + limit - 1, c)) }) else null
        return list(account.label, page.map { cat -> row(cat.name, browsable = true) { screenManager.push(CarChannelsScreen(carContext, account, cat)) } },
            "ما فيه أقسام", more = more)
    }
}

/** A category's channels; the whole category is the queue, so «التالية» moves to the next channel. */
class CarChannelsScreen(context: CarContext, private val account: XtreamAccount, private val category: XtreamCategory,
    private val offset: Int = 0, private val known: List<com.alyoushw.watchhub.data.XtreamItem>? = null) : CarScreen(context) {
    private var channels = known
    private var error: String? = null

    init {
        if (channels == null) load({ container.xtream.all(XtreamKind.LIVE, account).filter { it.categoryId == category.id } }, { error = it }) { channels = it }
    }

    override fun onGetTemplate(): Template {
        val c = channels ?: return list(category.name, if (error != null) emptyList() else null, error ?: "")
        val page = c.drop(offset)
        val more = if (page.size > limit) ({ screenManager.push(CarChannelsScreen(carContext, account, category, offset + limit - 1, c)) }) else null
        return list(category.name, page.mapIndexed { i, item ->
            row(item.name) {
                val queue = c.map { CarItem(container.xtream.playUrls(it, account), WatchEntry.live(it, account)) }
                screenManager.push(CarPlayerScreen(carContext, queue, offset + i))
            }
        }, "ما فيه قنوات", more = more)
    }
}

/** The series I watch from my subscriptions, newest first. */
class CarMySeriesScreen(context: CarContext, private val offset: Int = 0) : CarScreen(context) {
    override fun onGetTemplate(): Template {
        val all = iptvHistory(container.history.entries.value, accounts().map { it.id }.toSet())
            .filter { it.kind == WatchEntry.EPISODE && it.seriesId != null }
        val page = all.drop(offset)
        val more = if (page.size > limit) ({ screenManager.push(CarMySeriesScreen(carContext, offset + limit - 1)) }) else null
        return list("مسلسلاتي", page.map { e ->
            row(e.title, "آخر حلقة: " + e.subtitle.orEmpty(), browsable = true) {
                val account = container.settings.xtreamAccount(e.accountId) ?: return@row
                screenManager.push(CarSeasonsScreen(carContext, account, e.seriesId.orEmpty(), e.title))
            }
        }, "ما فيه مسلسلات تتابعها من اشتراكاتك", more = more)
    }
}

class CarSeasonsScreen(context: CarContext, private val account: XtreamAccount, private val seriesId: String, private val name: String) : CarScreen(context) {
    private var series: com.alyoushw.watchhub.data.XtreamSeries? = null
    private var error: String? = null

    init { load({ container.xtream.series(seriesId, account) }, { error = it }) { series = it } }

    override fun onGetTemplate(): Template {
        val s = series ?: return list(name, if (error != null) emptyList() else null, error ?: "")
        val seasons = s.episodes.groupBy { it.season }.toSortedMap()
        return list(name, seasons.map { (n, eps) ->
            row("الموسم $n", "${eps.size} حلقة", browsable = true) { screenManager.push(CarEpisodesScreen(carContext, account, seriesId, s, n)) }
        }, "ما فيه حلقات")
    }
}

class CarEpisodesScreen(context: CarContext, private val account: XtreamAccount, private val seriesId: String,
    private val series: com.alyoushw.watchhub.data.XtreamSeries, private val season: Int, private val offset: Int = 0) : CarScreen(context) {
    override fun onGetTemplate(): Template {
        val history = container.history
        val eps = series.episodes.filter { it.season == season }
        val page = eps.drop(offset)
        val more = if (page.size > limit) ({ screenManager.push(CarEpisodesScreen(carContext, account, seriesId, series, season, offset + limit - 1)) }) else null
        return list("${series.name.ifBlank { "الحلقات" }} · الموسم $season", page.map { ep ->
            val seen = history.get(WatchEntry.keyOf(account, WatchEntry.EPISODE, ep.id))
            val state = when {
                seen == null -> null
                seen.finished -> "تمت المشاهدة"
                seen.positionMs > 0 -> "وقفت عند ${(seen.progress * 100).toInt()}٪"
                else -> null
            }
            row("الحلقة ${ep.number}", listOfNotNull(ep.title.takeIf { !it.startsWith("الحلقة") }, state).joinToString(" · ")) {
                val queue = series.episodes.map { CarItem(container.xtream.playUrls(it, account), WatchEntry.episode(account, seriesId, series.name, series.cover, it)) }
                screenManager.push(CarPlayerScreen(carContext, queue, series.episodes.indexOfFirst { it.id == ep.id }.coerceAtLeast(0)))
            }
        }, "ما فيه حلقات", more = more)
    }
}

/** The player's «المزيد»: next / previous and closing the player. */
class CarPlayerMenu(context: CarContext, private val hasNext: Boolean, private val hasPrevious: Boolean, private val live: Boolean,
    private val onNext: () -> Unit, private val onPrevious: () -> Unit, private val onClose: () -> Unit) : CarScreen(context) {
    override fun onGetTemplate(): Template {
        val what = if (live) "القناة" else "الحلقة"
        return list("المشغّل", listOfNotNull(
            row("$what التالية") { screenManager.pop(); onNext() }.takeIf { hasNext },
            row("$what السابقة") { screenManager.pop(); onPrevious() }.takeIf { hasPrevious },
            row("إغلاق المشغّل") { screenManager.pop(); onClose() },
        ))
    }
}
