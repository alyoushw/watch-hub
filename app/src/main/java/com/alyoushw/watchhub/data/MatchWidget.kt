package com.alyoushw.watchhub.data

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.view.View
import android.widget.RemoteViews
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.alyoushw.watchhub.MainActivity
import com.alyoushw.watchhub.R
import com.alyoushw.watchhub.WatchHubApp
import com.alyoushw.watchhub.ui.clock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.TimeUnit

/**
 * The matches widget on the home screen: your next matches (or today's, or a league table), in a glass / clear / dark /
 * light / coloured card. Tapping a match opens its match page in the app. Refreshed every 15 minutes and on demand.
 */
object MatchWidget {
    private const val PREFS = "match_widget"
    const val ACTION_REFRESH = "com.alyoushw.watchhub.WIDGET_REFRESH"
    const val ACTION_SETTINGS = "com.alyoushw.watchhub.WIDGET_SETTINGS"
    /** Set when the widget's ⚙ was tapped: the matches settings open on the widget's page. */
    val openSettings = kotlinx.coroutines.flow.MutableStateFlow(false)

    /** Styles: key, Arabic name, background, text colour. */
    val themes = listOf(
        Triple("glass", "زجاجي", R.drawable.widget_bg_glass),
        Triple("clear", "شفاف", R.drawable.widget_bg_clear),
        Triple("smoke", "زجاجي داكن", R.drawable.widget_bg_smoke),
        Triple("dark", "داكن", R.drawable.widget_bg_dark),
        Triple("light", "فاتح", R.drawable.widget_bg_light),
        Triple("blue", "أزرق", R.drawable.widget_bg_blue),
        Triple("green", "أخضر", R.drawable.widget_bg_green),
        Triple("maroon", "عنابي", R.drawable.widget_bg_maroon),
    )
    /** What it shows. */
    val contents = listOf("next" to "مبارياتي القادمة", "teams" to "مباريات أنديتي المفضلة", "today" to "مباريات اليوم", "live" to "المباشر والقادمة اليوم", "table" to "جدول الدوري")

    private fun prefs(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    fun theme(c: Context) = prefs(c).getString("theme", "glass").orEmpty()
    fun content(c: Context) = prefs(c).getString("content", "next").orEmpty()
    fun league(c: Context) = prefs(c).getString("league", "ksa.1").orEmpty()

    fun configure(c: Context, theme: String = theme(c), content: String = content(c), league: String = league(c)) {
        prefs(c).edit().putString("theme", theme).putString("content", content).putString("league", league).apply()
        refresh(c)
    }

    /** The sizes offered in the launcher's widget list (each can still be resized): provider, Arabic name, rows shown. */
    class Size(val key: String, val label: String, val provider: Class<out AppWidgetProvider>, val rows: Int)
    val sizes = listOf(
        Size("s", "صغير 2×2", MatchWidgetSmall::class.java, 2),
        Size("m", "متوسط 4×2", MatchWidgetProvider::class.java, 3),
        Size("l", "كبير 4×3", MatchWidgetLarge::class.java, 5),
        Size("xl", "كبير جداً 4×4", MatchWidgetXL::class.java, 8),
    )
    private fun idsOf(c: Context, s: Size): IntArray = AppWidgetManager.getInstance(c).getAppWidgetIds(ComponentName(c, s.provider))
    fun ids(c: Context): IntArray = sizes.flatMap { idsOf(c, it).toList() }.toIntArray()

    /** Asks the launcher to add the widget (Android 8+ launchers that support it); false when it can't. */
    fun requestPin(c: Context, size: String = "m"): Boolean {
        val m = AppWidgetManager.getInstance(c)
        if (!m.isRequestPinAppWidgetSupported) return false
        val p = (sizes.firstOrNull { it.key == size } ?: sizes[1]).provider
        return runCatching { m.requestPinAppWidget(ComponentName(c, p), null, null) }.getOrDefault(false)
    }

    fun refresh(c: Context) {
        val wm = WorkManager.getInstance(c)
        if (ids(c).isEmpty()) { wm.cancelUniqueWork("match-widget"); return }
        val net = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
        wm.enqueueUniquePeriodicWork("match-widget", ExistingPeriodicWorkPolicy.KEEP, PeriodicWorkRequestBuilder<MatchWidgetWorker>(15, TimeUnit.MINUTES).setConstraints(net).build())
        wm.enqueueUniqueWork("match-widget-now", ExistingWorkPolicy.REPLACE, OneTimeWorkRequestBuilder<MatchWidgetWorker>().setConstraints(net).build())
    }

    private val http = OkHttpClient.Builder().callTimeout(15, TimeUnit.SECONDS).build()
    private val logos = HashMap<String, Bitmap>()
    private suspend fun logo(url: String?): Bitmap? = withContext(Dispatchers.IO) {
        if (url.isNullOrBlank()) return@withContext null
        synchronized(logos) { logos[url] }?.let { return@withContext it }
        runCatching {
            http.newCall(Request.Builder().url(url).build()).execute().use { r ->
                r.body?.bytes()?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }?.let { Bitmap.createScaledBitmap(it, 64, 64 * it.height / it.width.coerceAtLeast(1), true) }
            }
        }.getOrNull()?.also { b -> synchronized(logos) { if (logos.size > 80) logos.clear(); logos[url] = b } }
    }

    /** One row of the list: right side, middle, left side, and where a tap goes (a match, or a league's page). */
    class WRow(val right: String, val rightLogo: String?, val mid: CharSequence, val left: String, val leftLogo: String?, val midAccent: Boolean, val match: Pair<String, String>?, val leagueSlug: String?)
    /** What the list shows now (the list service reads it) and the colours of the chosen style. */
    @Volatile var snapshot: List<WRow> = emptyList()
    @Volatile var colors: Triple<Int, Int, Int> = Triple(Color.WHITE, Color.parseColor("#B3FFFFFF"), Color.parseColor("#4CE38A"))
    fun cachedLogo(url: String?): Bitmap? = url?.let { synchronized(logos) { logos[it] } }

    private fun dayLabel(ms: Long): String? {
        val z = ZoneId.systemDefault()
        val d = Instant.ofEpochMilli(ms).atZone(z).toLocalDate(); val today = LocalDate.now(z)
        return when (d) {
            today -> null
            today.plusDays(1) -> "بكرة"
            today.minusDays(1) -> "أمس"
            else -> d.format(java.time.format.DateTimeFormatter.ofPattern("EEEE d/M", java.util.Locale.forLanguageTag("ar-u-nu-latn")))
        }
    }

    /** Builds and shows the widget's content. */
    @android.annotation.SuppressLint("InlinedApi")
    suspend fun update(c: Context) {
        val ids = ids(c); if (ids.isEmpty()) return
        val settings = (c.applicationContext as? WatchHubApp)?.container?.settings
        val favL = settings?.matchLeagues?.value.orEmpty(); val favT = settings?.matchTeams?.value.orEmpty()
        val favIds = favT.map { it.substringAfter(':') }.toSet()
        val content = content(c)
        val theme = themes.firstOrNull { it.first == theme(c) } ?: themes[0]
        val dark = theme.first == "light"
        val fg = if (dark) Color.parseColor("#141414") else Color.WHITE
        val fg2 = if (dark) Color.parseColor("#99141414") else Color.parseColor("#B3FFFFFF")
        val accent = Color.parseColor(if (dark) "#0A7A46" else "#4CE38A")
        val rows = ArrayList<WRow>()
        var title: String
        var leagueOpen: Intent? = null
        var empty = "ما فيه مباريات."
        if (content == "table") {
            val slug = league(c)
            val info = ScoresApi.league(slug)
            title = "جدول " + (info?.name ?: "الدوري")
            // The table opens the league's page in the app.
            leagueOpen = Intent(c, MainActivity::class.java).setAction(MatchReminders.ACTION_OPEN_MATCH).putExtra("slug", slug).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            val table = runCatching { ScoresApi.standings(slug) }.getOrDefault(emptyList())
            // Your club stays in view: the top rows, and yours if it is lower down.
            val mine = table.filter { it.teamId in favIds }
            val shown = (table.take(20) + mine).distinct()
            shown.forEach { r ->
                rows += WRow("${r.pos}   ${r.team}", r.logo, "${r.points}", "${r.played} م · ${if (r.diff > 0) "+" else ""}${r.diff}", null, r.teamId in favIds, null, slug)
            }
            empty = "ما قدرنا نجيب الجدول."
        } else {
            val leagues = if ((content == "next" || content == "teams") && (favL.isNotEmpty() || favT.isNotEmpty())) ScoresApi.relevant(if (content == "teams") emptySet() else favL, favT) else ScoresApi.leagues
            val all = runCatching { ScoresApi.fetchMonths(if (content == "next" || content == "teams") 7 else 1, leagues) }.getOrDefault(emptyList())
            val now = System.currentTimeMillis()
            val today = LocalDate.now(ZoneId.systemDefault())
            fun day(m: LiveMatch) = Instant.ofEpochMilli(m.startMs).atZone(ZoneId.systemDefault()).toLocalDate()
            fun mine(m: LiveMatch) = m.leagueSlug in favL || m.homeId in favIds || m.awayId in favIds || (favL.isEmpty() && favT.isEmpty())
            val picked = when (content) {
                "today" -> all.filter { day(it) == today }.sortedWith(compareBy<LiveMatch> { if (mine(it)) 0 else 1 }.thenBy { it.startMs })
                "teams" -> all.filter { (it.homeId in favIds || it.awayId in favIds) && (it.state == "in" || (it.state == "pre" && it.startMs > now - 3 * 3600_000L)) }.sortedWith(compareBy<LiveMatch> { if (it.state == "in") 0 else 1 }.thenBy { it.startMs })
                "live" -> all.filter { it.state == "in" || (it.state == "pre" && day(it) == today) }.sortedWith(compareBy<LiveMatch> { if (it.state == "in") 0 else 1 }.thenBy { it.startMs })
                else -> all.filter { mine(it) && (it.state == "in" || (it.state == "pre" && it.startMs > now - 3 * 3600_000L)) }.sortedWith(compareBy<LiveMatch> { if (it.state == "in") 0 else 1 }.thenBy { it.startMs })
            }.distinctBy { it.id }.take(30)
            title = contents.firstOrNull { it.first == content }?.second ?: "المباريات"
            if (content == "next" && favL.isEmpty() && favT.isEmpty()) empty = "اختر دورياتك وأنديتك من إعدادات المباريات."
            if (content == "teams" && favT.isEmpty()) empty = "اختر أنديتك المفضلة من إعدادات المباريات."
            picked.forEach { m ->
                val mid = when (m.state) {
                    "in" -> "${m.homeScore} - ${m.awayScore}\n${m.clock.ifBlank { "مباشر" }}"
                    "post" -> "${m.homeScore} - ${m.awayScore}\nانتهت"
                    else -> clock(m.startMs) + (dayLabel(m.startMs)?.let { "\n$it" } ?: "")
                }
                // The second line (day, minute, «انتهت») smaller than the time / score.
                val midText = android.text.SpannableString(mid).also { sp -> mid.indexOf('\n').takeIf { it > 0 }?.let { n -> sp.setSpan(android.text.style.RelativeSizeSpan(0.72f), n, mid.length, 0) } }
                rows += WRow(m.home, m.homeLogo, midText, m.away, m.awayLogo, m.state == "in", m.leagueSlug to m.id, null)
            }
        }
        // Every row goes to a scrolling list (all the matches, whatever the widget's size: a taller widget just shows more of
        // them at once). Logos are fetched first, together, so the list shows them at once.
        coroutineScope { rows.flatMap { listOf(it.rightLogo, it.leftLogo) }.filterNotNull().distinct().map { u -> async { logo(u) } }.forEach { it.await() } }
        colors = Triple(fg, fg2, accent)
        snapshot = rows.toList()
        val awm = AppWidgetManager.getInstance(c)
        for (size in sizes) for (wid in idsOf(c, size)) {
            val v = RemoteViews(c.packageName, R.layout.widget_matches)
            v.setInt(R.id.w_root, "setBackgroundResource", theme.third)
            v.setTextColor(R.id.w_title, fg); v.setTextColor(R.id.w_updated, fg2); v.setTextColor(R.id.w_empty, fg2)
            v.setTextViewText(R.id.w_updated, "⟳ " + clock(System.currentTimeMillis()))
            // ⚙ opens this widget's settings in the app (what it shows, size, colours).
            v.setTextColor(R.id.w_settings, fg2)
            v.setOnClickPendingIntent(R.id.w_settings, PendingIntent.getActivity(c, 7004, Intent(c, MainActivity::class.java).setAction(ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            v.setOnClickPendingIntent(R.id.w_updated, PendingIntent.getBroadcast(c, 7001, Intent(c, MatchWidgetProvider::class.java).setAction(ACTION_REFRESH), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            v.setOnClickPendingIntent(R.id.w_title, PendingIntent.getActivity(c, 7002, Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            v.setTextViewText(R.id.w_title, title)
            leagueOpen?.let { v.setOnClickPendingIntent(R.id.w_title, PendingIntent.getActivity(c, 7003, it, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)) }
            v.setTextViewText(R.id.w_empty, empty)
            v.setViewVisibility(R.id.w_empty, if (rows.isEmpty()) View.VISIBLE else View.GONE)
            // The list (its own service per widget), and one template for taps: each row adds its own match link to it.
            v.setRemoteAdapter(R.id.w_list, Intent(c, MatchWidgetService::class.java).setData(android.net.Uri.parse("watchhub://widget/$wid")))
            val template = PendingIntent.getActivity(
                c, 7500 + wid, Intent(c, MainActivity::class.java).setAction(MatchReminders.ACTION_OPEN_MATCH).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                // (mutable: each row fills in its own match link; on Android 11 and older the flag is simply ignored)
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
            )
            v.setPendingIntentTemplate(R.id.w_list, template)
            awm.updateAppWidget(wid, v)
            awm.notifyAppWidgetViewDataChanged(wid, R.id.w_list)
        }
    }
}

/** The list's rows for a widget: built from [MatchWidget.snapshot]; each row's tap carries its own match link. */
class MatchWidgetService : android.widget.RemoteViewsService() {
    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory = MatchWidgetFactory(applicationContext)
}

class MatchWidgetFactory(private val c: Context) : android.widget.RemoteViewsService.RemoteViewsFactory {
    private var rows: List<MatchWidget.WRow> = emptyList()
    override fun onCreate() { rows = MatchWidget.snapshot }
    override fun onDataSetChanged() { rows = MatchWidget.snapshot }
    override fun onDestroy() {}
    override fun getCount(): Int = rows.size
    override fun getViewAt(position: Int): RemoteViews {
        val v = RemoteViews(c.packageName, R.layout.widget_match_row)
        val r = rows.getOrNull(position) ?: return v
        val (fg, fg2, accent) = MatchWidget.colors
        v.setTextViewText(R.id.w_home, r.right); v.setTextColor(R.id.w_home, fg)
        v.setTextViewText(R.id.w_time, r.mid); v.setTextColor(R.id.w_time, if (r.midAccent) accent else fg)
        v.setTextViewText(R.id.w_away, r.left); v.setTextColor(R.id.w_away, if (r.leftLogo == null) fg2 else fg)
        val hb = MatchWidget.cachedLogo(r.rightLogo); val ab = MatchWidget.cachedLogo(r.leftLogo)
        if (hb != null) { v.setImageViewBitmap(R.id.w_hlogo, hb); v.setViewVisibility(R.id.w_hlogo, View.VISIBLE) } else v.setViewVisibility(R.id.w_hlogo, if (r.rightLogo == null) View.GONE else View.INVISIBLE)
        if (ab != null) { v.setImageViewBitmap(R.id.w_alogo, ab); v.setViewVisibility(R.id.w_alogo, View.VISIBLE) } else v.setViewVisibility(R.id.w_alogo, if (r.leftLogo == null) View.GONE else View.INVISIBLE)
        // THIS row's tap: its own link (league and match id), added to the list's template.
        val fill = Intent()
        r.match?.let { (slug, id) -> fill.setData(MatchLinks.uri(slug, id)).putExtra("slug", slug).putExtra("id", id) }
            ?: r.leagueSlug?.let { slug -> fill.putExtra("slug", slug) }
        v.setOnClickFillInIntent(R.id.w_row, fill)
        return v
    }
    override fun getLoadingView(): RemoteViews? = null
    override fun getViewTypeCount(): Int = 1
    override fun getItemId(position: Int): Long = position.toLong()
    override fun hasStableIds(): Boolean = false
}

open class MatchWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) = MatchWidget.refresh(context)
    override fun onEnabled(context: Context) = MatchWidget.refresh(context)
    // Resized: fit the rows to the new height.
    override fun onAppWidgetOptionsChanged(context: Context, appWidgetManager: AppWidgetManager, appWidgetId: Int, newOptions: android.os.Bundle) = MatchWidget.refresh(context)
    override fun onDisabled(context: Context) { WorkManager.getInstance(context).cancelUniqueWork("match-widget") }
    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == MatchWidget.ACTION_REFRESH) MatchWidget.refresh(context)
    }
}

/** The other sizes: the same widget, a different starting size in the launcher's list. */
class MatchWidgetSmall : MatchWidgetProvider()
class MatchWidgetLarge : MatchWidgetProvider()
class MatchWidgetXL : MatchWidgetProvider()

class MatchWidgetWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        runCatching { MatchWidget.update(applicationContext) }.onFailure { return Result.retry() }
        return Result.success()
    }
}
