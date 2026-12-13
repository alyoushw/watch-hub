package com.alyoushw.watchhub.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

/**
 * «نبّهني» (the bell on a title page): tells me when a film or series shows up in one of my IPTV accounts, when a new
 * version of it appears (another quality, another account), and for a series when new episodes are added.
 *
 * Nothing is searched per title. New items are found only where the app already compares lists: when an account's
 * list is downloaded again and differs from the saved one, the items that were not there before are checked against
 * the bells (a few names, not tens of thousands). A failed download changes nothing, so a doubtful check never gives
 * a notice. Each version told about is remembered, so the same one is never told twice.
 *
 * Saved in the app's own files (kept through updates and restarts), written to a side file first and then swapped in.
 */
class TitleAlerts(private val file: File) {
    @Serializable
    data class Alert(
        val type: String,            // "movie" or "tv"
        val tmdbId: Int,
        val title: String,
        val titles: List<String>,
        val year: String? = null,
        val at: Long = 0L,
        /** Versions already known (or told about): account + cleaned name + extension. */
        val known: Set<String> = emptySet(),
        /** Series: the episodes already known per account series («acc|seriesId» → episode ids). */
        val episodes: Map<String, Set<String>> = emptyMap(),
    ) {
        val series get() = type == MediaType.TV.path
        val key get() = "$type:$tmdbId"
    }

    @Serializable
    private data class Saved(val version: Int = 1, val alerts: List<Alert> = emptyList())

    /** What to tell: the title, what changed, and where. */
    data class Notice(val alert: Alert, val text: String)

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val lock = Any()
    @Volatile private var cache: Map<String, Alert>? = null
    /** Called after every change (the page's bell and the background check follow it). */
    @Volatile var onChange: (() -> Unit)? = null

    fun all(): List<Alert> = load().values.toList()
    fun get(type: String, tmdbId: Int): Alert? = load()["$type:$tmdbId"]
    fun isOn(type: String, tmdbId: Int) = get(type, tmdbId) != null

    private fun load(): Map<String, Alert> {
        cache?.let { return it }
        synchronized(lock) {
            cache?.let { return it }
            val read = runCatching { json.decodeFromString(Saved.serializer(), file.readText()).alerts.associateBy { it.key } }.getOrNull()
                // A cut-off or damaged file: the side copy of the last good save, if any.
                ?: runCatching { json.decodeFromString(Saved.serializer(), File(file.parentFile, file.name + ".bak").readText()).alerts.associateBy { it.key } }.getOrNull()
                ?: emptyMap()
            cache = read
            return read
        }
    }

    private fun save(map: Map<String, Alert>) {
        synchronized(lock) {
            cache = map
            runCatching {
                file.parentFile?.mkdirs()
                val tmp = File(file.parentFile, file.name + ".tmp")
                tmp.writeText(json.encodeToString(Saved.serializer(), Saved(alerts = map.values.toList())))
                if (file.exists()) runCatching { file.copyTo(File(file.parentFile, file.name + ".bak"), overwrite = true) }
                if (!tmp.renameTo(file)) { file.delete(); if (!tmp.renameTo(file)) tmp.delete() }
            }
        }
        runCatching { onChange?.invoke() }
    }

    private fun update(block: (MutableMap<String, Alert>) -> Unit) {
        synchronized(lock) {
            val m = load().toMutableMap()
            block(m)
            save(m)
        }
    }

    /** Turns the bell on, with the versions the page already found (so they are not «new»). */
    fun turnOn(alert: Alert) = update { it[alert.key] = alert }
    fun turnOff(type: String, tmdbId: Int) = update { it.remove("$type:$tmdbId") }

    /** Adds versions found later (e.g. the page's search answered after the bell was turned on), without telling. */
    fun addKnown(type: String, tmdbId: Int, versions: Collection<String>, episodes: Map<String, Set<String>> = emptyMap()) = update { m ->
        val a = m["$type:$tmdbId"] ?: return@update
        m[a.key] = a.copy(known = a.known + versions, episodes = a.episodes + episodes.filterKeys { it !in a.episodes })
    }

    /**
     * An account's list was downloaded again and differs from the saved one: the items that were not there before
     * are checked against the bells. Returns what to tell; each version is told once.
     */
    fun onNewItems(accountId: String, accountLabel: String, kind: XtreamKind, added: List<XtreamItem>): List<Notice> {
        if (added.isEmpty()) return emptyList()
        val type = if (kind == XtreamKind.SERIES) MediaType.TV.path else if (kind == XtreamKind.MOVIE) MediaType.MOVIE.path else return emptyList()
        val bells = load().values.filter { it.type == type }
        if (bells.isEmpty()) return emptyList()
        val out = ArrayList<Notice>()
        update { m ->
            for (bell in bells) {
                val keys = Keys.of(bell)
                val hits = added.filter { keys.matches(it, bell.series) }
                if (hits.isEmpty()) continue
                var a = m[bell.key] ?: continue
                val knownBase = a.known.map(::sameVersion).toSet()
                val fresh = hits.filter { sameVersion(version(accountId, it)) !in knownBase }.distinctBy { sameVersion(version(accountId, it)) }
                if (fresh.isEmpty()) continue
                val first = a.known.isEmpty()
                a = a.copy(known = a.known + fresh.map { version(accountId, it) })
                m[a.key] = a
                val what = if (first) "صار متوفر في $accountLabel" else "نسخة جديدة في $accountLabel"
                val names = fresh.take(2).joinToString("، ") { it.name.trim() }
                out += Notice(a, "$what: $names")
            }
        }
        return out
    }

    /** A followed series' episodes in one account, read again: new episode ids are told (once). */
    fun onEpisodes(type: String, tmdbId: Int, accountLabel: String, seriesKey: String, episodes: List<XtreamEpisode>): Notice? {
        if (episodes.isEmpty()) return null
        var notice: Notice? = null
        update { m ->
            val a = m["$type:$tmdbId"] ?: return@update
            val before = a.episodes[seriesKey]
            val ids = episodes.map { it.id }.toSet()
            m[a.key] = a.copy(episodes = a.episodes + (seriesKey to ((before ?: emptySet()) + ids)))
            // The first reading only learns what is there.
            if (before == null) return@update
            val new = episodes.filter { it.id !in before }
            if (new.isEmpty()) return@update
            val last = new.maxWithOrNull(compareBy({ it.season }, { it.number })) ?: return@update
            notice = Notice(m.getValue(a.key), if (new.size == 1) "حلقة جديدة في $accountLabel: الموسم ${last.season} الحلقة ${last.number}"
                else "${new.size} حلقات جديدة في $accountLabel، آخرها الموسم ${last.season} الحلقة ${last.number}")
        }
        return notice
    }

    /** The account's series that a bell follows (from the versions it knows): «acc|seriesId». */
    fun followedSeries(): List<Pair<Alert, Pair<String, String>>> = load().values.filter { it.series }.flatMap { a ->
        a.known.mapNotNull { v -> v.split('\u0001').takeIf { it.size >= 4 }?.let { a to (it[0] to it[3]) } }
    }

    /** The words to compare a new item's name with, made once per bell. */
    private class Keys(val tmdb: String, val names: Set<String>, val arabic: Set<String>, val core: Set<String>, val year: String?) {
        fun matches(item: XtreamItem, series: Boolean): Boolean {
            val t = item.tmdb?.takeIf { it.isNotBlank() }
            if (t != null) return t == tmdb
            val n = XtreamApi.normalizeTitle(item.name)
            val ar = XtreamApi.arabicTitle(item.name)
            val hit = n in names || (ar.length >= 3 && ar in arabic) ||
                listOf(XtreamApi.coreTitle(n), XtreamApi.coreTitle(ar)).any { it.length >= 3 && it in core }
            if (!hit) return false
            // A film of the same name from another year is another film.
            if (series || year == null) return true
            // The year from the list, else the one written in the name («Trinity Project (1999)»).
            val y = item.year?.take(4)?.toIntOrNull() ?: YearInName.findAll(item.name).lastOrNull()?.value?.toIntOrNull() ?: return true
            return year.toIntOrNull()?.let { kotlin.math.abs(it - y) <= 1 } ?: true
        }
        companion object {
            private val YearInName = Regex("(?<!\\d)(19|20)\\d{2}(?!\\d)")
            private val memo = java.util.concurrent.ConcurrentHashMap<String, Keys>()
            fun of(a: Alert): Keys = memo.getOrPut(a.key + "|" + a.titles.hashCode()) {
                val names = a.titles.map { XtreamApi.normalizeTitle(it) }.filter { it.length >= 2 }.toSet()
                val arabic = a.titles.map { XtreamApi.arabicTitle(it) }.filter { it.length >= 3 }.toSet()
                val core = (names + arabic).map { XtreamApi.coreTitle(it) }.filter { it.length >= 3 }.toSet()
                Keys(a.tmdbId.toString(), names, arabic, core, a.year)
            }
        }
    }

    companion object {
        /**
         * One version of a title in an account: the account, the name cleaned (so the same file listed again with a new
         * id is not «new»), the extension, and the item id (kept last, for series episodes).
         */
        fun version(accountId: String, item: XtreamItem): String =
            listOf(accountId, item.name.trim().lowercase(), item.extension.orEmpty(), item.id).joinToString("\u0001")

        /** Known versions are compared without the item id (a re-listed copy gets a new id). */
        internal fun sameVersion(v: String) = v.substringBeforeLast('\u0001')
    }
}
