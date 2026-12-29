package com.alyoushw.watchhub.data

import android.content.Context
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** A suggestion with the reason it fits the user. */
data class Pick(val item: SearchResult, val reason: String, val score: Double)

/** "خلصت X؟": a title the user just finished, and what to watch next because of it. */
data class FinishedNext(val title: String, val key: String, val picks: List<Pick>)

/**
 * Learns the user's taste from what they watch (the watch history: finished films, series watched
 * episode after episode, things left half way) and their list, then suggests titles with a reason:
 * "لأنك خلصت «X» · دراما، غموض · كوري". Built on TMDB (each watched title's genres, country,
 * creators and TMDB's own "if you liked this" lists). "مو لي" teaches it what to show less.
 */
class Recommender(
    context: Context,
    private val api: TmdbApi,
    private val history: WatchHistory,
    private val store: LocalStore,
) {
    private val prefs = context.getSharedPreferences("recommender", Context.MODE_PRIVATE)
    private val lock = Mutex()

    private val _picks = MutableStateFlow<List<Pick>?>(null)
    val picks: StateFlow<List<Pick>?> = _picks.asStateFlow()

    private val _finished = MutableStateFlow<FinishedNext?>(null)
    val finished: StateFlow<FinishedNext?> = _finished.asStateFlow()

    private var builtFor = ""

    /** The user's favourite genres, strongest first (for "ملخص مشاهداتك"). */
    var topGenres: List<String> = emptyList()
        private set

    /** One title the user watched, with how much it tells about their taste. */
    private class Seed(val type: MediaType, val id: Int, var title: String, val weight: Double, val finishedAt: Long?)

    /** Builds (or reuses) the suggestions; [force] rebuilds even if nothing changed. */
    suspend fun refresh(force: Boolean = false) = lock.withLock {
        val entries = history.entries.value
        val list = store.data.value.watchlist
        val signature = entries.joinToString { "${it.key}:${it.finished}" }.hashCode().toString() + ":" + list.size + ":" + dismissed().size
        if (!force && signature == builtFor && _picks.value != null) return@withLock
        runCatching { build(entries, list) }
        builtFor = signature
    }

    private suspend fun build(entries: List<WatchEntry>, watchlist: List<WatchItem>) {
        // ---- seeds: what the user watched, and how much ----
        val seeds = mutableListOf<Seed>()
        // Every series and anime watched (IPTV accounts, Animeify, the sites), the latest first: one show by its TMDB id
        // when the history knows it, else by its name.
        val bySeries = entries.filter { it.isEpisode }.groupBy { e ->
            e.tmdbId?.let { "tmdb:$it" } ?: e.seriesId?.let { "${e.accountId}:$it" } ?: "name:${XtreamApi.normalizeTitle(e.title)}"
        }.values.sortedByDescending { eps -> eps.maxOf { it.updatedAt } }
        for (eps in bySeries.take(12)) {
            val first = eps.maxBy { it.updatedAt }
            val done = eps.count { it.finished }
            val anime = eps.any { it.kind == WatchEntry.ANIME }
            val id = eps.firstNotNullOfOrNull { it.tmdbId } ?: resolve(MediaType.TV, first.title, if (anime) "ja" else null) ?: continue
            // More episodes watched counts more, but never so much that one show fills all the suggestions.
            val weight = when {
                done >= 5 -> 2.0
                done >= 2 -> 1.6
                done == 1 -> 1.2
                else -> 0.8
            }
            seeds += Seed(MediaType.TV, id, XtreamApi.normalizeTitle(first.title).ifBlank { first.title }, weight, eps.filter { it.finished }.maxOfOrNull { it.updatedAt })
        }
        for (m in entries.filter { it.kind == WatchEntry.MOVIE }.sortedByDescending { it.updatedAt }.take(8)) {
            val id = m.tmdbId ?: resolve(MediaType.MOVIE, m.title) ?: continue
            val weight = if (m.finished) 1.6 else if (m.progress > 0.5) 1.0 else 0.5
            seeds += Seed(MediaType.MOVIE, id, m.title, weight, m.updatedAt.takeIf { m.finished })
        }
        for (w in watchlist.filter { it.type != MediaType.ANIME }.sortedByDescending { it.addedAt }.take(8)) {
            val weight = when (w.status) {
                WatchStatus.DONE -> 2.0
                WatchStatus.WATCHING -> 1.5
                WatchStatus.PLANNED -> 0.7
            }
            seeds += Seed(w.type, w.id, w.title, weight, null)
        }
        val unique = seeds.groupBy { "${it.type.path}:${it.id}" }.map { (_, s) -> s.maxBy { it.weight } }.sortedByDescending { it.weight }.take(14)
        if (unique.isEmpty()) {
            _picks.value = emptyList()
            _finished.value = null
            return
        }

        // ---- taste: genres, countries and their weight; each seed's "if you liked this" ----
        val details = coroutineScope {
            unique.map { s -> async { runCatching { s to api.details(s.type, s.id) }.getOrNull() } }.awaitAll().filterNotNull()
        }
        val genreW = mutableMapOf<Int, Double>()
        val countryW = mutableMapOf<String, Double>()
        val langW = mutableMapOf<String, Double>()
        val disliked = dislikedGenres()
        for ((s, d) in details) {
            // Its proper name ("Dear X"), not the account's ("AR-AS-S: Dear X (2025) (KR)").
            d.displayTitle.takeIf { it.isNotBlank() }?.let { s.title = it }
            d.genres.forEach { g -> genreW[g.id] = (genreW[g.id] ?: 0.0) + s.weight }
            d.originalLanguage?.let { l -> langW[l] = (langW[l] ?: 0.0) + s.weight }
            (d.originCountry.firstOrNull() ?: d.productionCountries.firstOrNull()?.code)?.let { c -> countryW[c] = (countryW[c] ?: 0.0) + s.weight }
        }
        val genreTotal = genreW.values.sum().coerceAtLeast(1.0)
        topGenres = genreW.entries.sortedByDescending { it.value }.mapNotNull { GenreNames[it.key] }.distinct().take(4)
        val countryTotal = countryW.values.sum().coerceAtLeast(1.0)

        val seen = (unique.map { "${it.type.path}:${it.id}" } + watchlist.map { "${it.type.path}:${it.id}" }).toSet()
        val skip = dismissed()

        // Candidates: each seed's recommendations, credited to the seed.
        val cands = mutableMapOf<String, Triple<SearchResult, MutableList<Seed>, Double>>()
        for ((s, d) in details) {
            d.recommendations?.results.orEmpty().take(20).forEach { r0 ->
                val r = if (r0.mediaType == null) r0.copy(mediaType = s.type.path) else r0
                val key = "${r.mediaType}:${r.id}"
                if (key in seen || key in skip || r.type == null || r.posterPath == null) return@forEach
                val old = cands[key]
                if (old == null) cands[key] = Triple(r, mutableListOf(s), s.weight) else {
                    old.second += s
                    cands[key] = Triple(old.first, old.second, old.third + s.weight)
                }
            }
        }
        // Plus well-rated titles of the favourite genre and country.
        val topGenre = genreW.entries.filter { it.key !in disliked }.maxByOrNull { it.value }?.key
        val topCountry = countryW.maxByOrNull { it.value }?.key
        val topType = unique.groupBy { it.type }.maxByOrNull { (_, v) -> v.sumOf { it.weight } }?.key ?: MediaType.TV
        if (topGenre != null) {
            runCatching {
                val params = mutableMapOf("with_genres" to "$topGenre", "sort_by" to "vote_average.desc", "vote_count.gte" to "150")
                topCountry?.let { params["with_origin_country"] = it }
                api.discover(topType, params, streamableOnly = false)
            }.getOrNull().orEmpty().forEach { r ->
                val key = "${r.mediaType}:${r.id}"
                if (key in seen || key in skip || key in cands || r.posterPath == null) return@forEach
                cands[key] = Triple(r, mutableListOf(), 0.0)
            }
        }

        // ---- score and explain ----
        val scored = cands.values.map { (r, from, seedScore) ->
            val gMatch = r.genreIds.sumOf { (genreW[it] ?: 0.0) / genreTotal }
            val cMatch = r.country?.let { (countryW[it] ?: 0.0) / countryTotal } ?: 0.0
            val bad = r.genreIds.count { it in disliked } * 0.8
            val rating = ((r.voteAverage ?: 6.0) - 6.0) / 4.0
            // A language the user never watches (an American show for someone on Gulf series) sinks.
            val lMatch = r.originalLanguage?.let { langW[it] }?.let { it / langW.values.sum().coerceAtLeast(1.0) }
            val langScore = if (lMatch == null) -2.5 else lMatch * 2
            val score = seedScore * 1.2 + gMatch * 3 + cMatch * 2 + langScore + rating - bad
            Pick(r, reason(r, from, genreW.keys), score)
        }.sortedByDescending { it.score }
        // A mix: in turn from each title watched (its best ones first), at most 3 from any one, so a single show
        // never fills the row.
        _picks.value = mixed(scored) { p -> cands["${p.item.mediaType}:${p.item.id}"]?.second?.maxByOrNull { it.weight }?.let { "${it.type.path}:${it.id}" } ?: "taste" }

        // ---- "خلصت X؟": the latest title finished in the last 3 days ----
        val recent = unique.filter { it.finishedAt != null && System.currentTimeMillis() - it.finishedAt < 3 * 86_400_000L }
            .maxByOrNull { it.finishedAt ?: 0 }
        val ack = prefs.getString(KEY_ACK, null)
        val doneSeed = recent?.takeIf { s ->
            val key = "${s.type.path}:${s.id}"
            if (key == ack) return@takeIf false
            if (s.type == MediaType.MOVIE) return@takeIf true
            // A series counts as finished once its last episode out is watched.
            val d = details.firstOrNull { it.first.id == s.id }?.second ?: return@takeIf false
            val last = d.latestAired() ?: return@takeIf false
            entries.any { e ->
                e.finished && e.kind == WatchEntry.EPISODE &&
                    EpisodeNumber.find(e.subtitle.orEmpty())?.let { m -> m.groupValues[1].toInt() == last.season && m.groupValues[2].toInt() == last.episode } == true
            }
        }
        _finished.value = doneSeed?.let { s ->
            // Close to that title: same language (and its genre first), never unrelated ones.
            val d = details.firstOrNull { it.first.id == s.id && it.first.type == s.type }?.second
            val lang = d?.originalLanguage
            val genre = d?.genres?.firstOrNull()?.id
            val fromSeed = scored.filter { p -> cands["${p.item.mediaType}:${p.item.id}"]?.second?.any { it.id == s.id } == true }
            val sameLang = (fromSeed + scored).filter { lang == null || it.item.originalLanguage == lang }
                .sortedByDescending { p -> if (genre != null && genre in p.item.genreIds) 1 else 0 }
            val found = runCatching {
                if (sameLang.size >= 3 || lang == null) emptyList() else api.discover(
                    s.type,
                    buildMap {
                        put("sort_by", "popularity.desc")
                        put("vote_count.gte", "5")
                        put("with_original_language", lang)
                        d?.originCountry?.firstOrNull()?.let { put("with_origin_country", it) }
                        genre?.let { put("with_genres", "$it") }
                    },
                    streamableOnly = false,
                ).filter { r -> "${r.mediaType ?: s.type.path}:${r.id}" !in seen && r.posterPath != null }
                    .map { r -> Pick(if (r.mediaType == null) r.copy(mediaType = s.type.path) else r, "يشبه «${s.title}»", 0.0) }
            }.getOrDefault(emptyList())
            val next = (sameLang + found).distinctBy { "${it.item.mediaType}:${it.item.id}" }.take(3)
            FinishedNext(s.title, "${s.type.path}:${s.id}", next)
        }
    }

    private fun reason(r: SearchResult, from: List<Seed>, liked: Set<Int>): String {
        val parts = mutableListOf<String>()
        from.maxByOrNull { it.weight }?.let { s ->
            parts += if (s.finishedAt != null || s.weight >= 2) "لأنك شفت «${s.title}»" else "يشبه «${s.title}»"
        }
        val genres = r.genreIds.filter { it in liked }.mapNotNull { GenreNames[it] }.distinct().take(2)
        if (genres.isNotEmpty()) parts += genres.joinToString("، ")
        countryLabel(r.country)?.let { parts += it }
        r.voteAverage?.takeIf { it >= 7.5 }?.let { parts += "تقييم ${"%.1f".format(java.util.Locale.US, it)}" }
        if (parts.isEmpty()) parts += "يناسب ذوقك"
        return parts.joinToString(" · ")
    }

    /** TMDB id for a title from the account (by its cleaned-up name); remembered. */
    suspend fun tmdbIdFor(type: MediaType, title: String): Int? = resolve(type, title)

    /**
     * The TMDB title for an account's name. Not just the first result: the one of the country the name carries
     * («AR-KR: …» is Korean) and of its year, so a Korean show is not taken for a British one of the same name.
     */
    private suspend fun resolve(type: MediaType, title: String, langDefault: String? = null): Int? {
        val name = XtreamApi.normalizeTitle(title)
        if (name.isBlank()) return null
        val key = "id2:${type.path}:$name"
        prefs.getInt(key, -1).takeIf { it != -1 }?.let { return it.takeIf { id -> id > 0 } }
        val hits = runCatching { api.search(name).filter { it.type == type } }.getOrElse { return null }
        val hit = bestMatch(hits.map { Triple(it.id, it.originalLanguage, it.releaseDate ?: it.firstAirDate) }, title, langDefault)
        prefs.edit().putInt(key, hit ?: 0).apply()
        return hit
    }

    // ---- "مو لي" ----

    private fun dismissed(): Set<String> = prefs.getStringSet(KEY_DISMISSED, emptySet()).orEmpty()

    private fun dislikedGenres(): Set<Int> {
        // A genre the user turned down three times or more is shown less.
        return prefs.all.filterKeys { it.startsWith("nope:") }.filter { (it.value as? Int ?: 0) >= 3 }.keys.mapNotNull { it.removePrefix("nope:").toIntOrNull() }.toSet()
    }

    fun notForMe(pick: Pick) {
        val key = "${pick.item.mediaType}:${pick.item.id}"
        val e = prefs.edit().putStringSet(KEY_DISMISSED, dismissed() + key)
        pick.item.genreIds.forEach { g -> e.putInt("nope:$g", prefs.getInt("nope:$g", 0) + 1) }
        e.apply()
        _picks.value = _picks.value?.filter { it != pick }
        _finished.value = _finished.value?.let { f -> f.copy(picks = f.picks.filter { it != pick }) }
        onDismiss?.invoke(key)
    }

    fun acknowledgeFinished() {
        _finished.value?.let { prefs.edit().putString(KEY_ACK, it.key).apply(); onDismiss?.invoke("ack:" + it.key) }
        _finished.value = null
    }

    /** Set by the account sync: «مو لي» (and a closed «خلصت؟» card) apply on every device. */
    var onDismiss: ((String) -> Unit)? = null

    /** Every «مو لي» on this device, for the account sync. */
    fun dismissedKeys(): Set<String> = dismissed() + listOfNotNull(prefs.getString(KEY_ACK, null)?.let { "ack:$it" })

    /** «مو لي» from another device. */
    fun mergeDismissed(remote: Set<String>) {
        val ack = remote.filter { it.startsWith("ack:") }.map { it.removePrefix("ack:") }
        val titles = remote.filterNot { it.startsWith("ack:") }.toSet()
        val fresh = titles - dismissed()
        if (fresh.isNotEmpty()) prefs.edit().putStringSet(KEY_DISMISSED, dismissed() + fresh).apply()
        val finishedKey = _finished.value?.key
        if (finishedKey != null && finishedKey in ack) { prefs.edit().putString(KEY_ACK, finishedKey).apply(); _finished.value = null }
        if (fresh.isNotEmpty()) {
            _picks.value = _picks.value?.filter { "${it.item.mediaType}:${it.item.id}" !in fresh }
            _finished.value = _finished.value?.let { f -> f.copy(picks = f.picks.filter { "${it.item.mediaType}:${it.item.id}" !in fresh }) }
        }
    }

    companion object {
        private const val KEY_DISMISSED = "dismissed"
        private const val KEY_ACK = "ack_finished"
        private val EpisodeNumber = Regex("الموسم (\\d+) · الحلقة (\\d+)")

        /** TMDB genre names (films and series). */
        val GenreNames = mapOf(
            28 to "أكشن", 12 to "مغامرة", 16 to "رسوم متحركة", 35 to "كوميدي", 80 to "جريمة", 99 to "وثائقي",
            18 to "دراما", 10751 to "عائلي", 14 to "فانتازيا", 36 to "تاريخي", 27 to "رعب", 10402 to "موسيقي",
            9648 to "غموض", 10749 to "رومانسي", 878 to "خيال علمي", 53 to "إثارة", 10752 to "حربي", 37 to "غربي",
            10759 to "أكشن ومغامرة", 10762 to "أطفال", 10763 to "أخبار", 10764 to "واقعي", 10765 to "خيال وفانتازيا",
            10766 to "مسلسل طويل", 10767 to "حواري", 10768 to "حرب وسياسة",
        )
    }
}

/** «KR» / «كوري» in an account's name: the language of the show. («AR» is the subtitles, not the language.) */
internal fun languageHint(raw: String): String? {
    val codes = mapOf("KR" to "ko", "KOR" to "ko", "JP" to "ja", "JPN" to "ja", "CN" to "zh", "CHN" to "zh", "TR" to "tr", "TUR" to "tr",
        "TH" to "th", "IN" to "hi", "HI" to "hi", "ES" to "es", "FR" to "fr", "DE" to "de", "IT" to "it", "US" to "en", "UK" to "en", "GB" to "en")
    // Only where accounts put them: the tag before the name («AR-KR: …», «KR | …») or in brackets («… (KR)»), never a
    // word of the title itself («IT», «US»).
    val prefix = Regex("""^\s*([A-Z0-9]{1,6}(?:-[A-Z0-9]{1,6}){0,4})\s*[|:]""").find(raw)?.groupValues?.get(1).orEmpty().split('-')
    val bracketed = Regex("""[(\[]([A-Z]{2,3})[)\]]""").findAll(raw).map { it.groupValues[1] }.toList()
    (bracketed + prefix).forEach { t -> codes[t]?.let { return it } }
    val words = mapOf("كوري" to "ko", "ياباني" to "ja", "انمي" to "ja", "أنمي" to "ja", "تركي" to "tr", "صيني" to "zh", "هندي" to "hi", "تايلندي" to "th")
    return words.entries.firstOrNull { it.key in raw }?.value
}

/** Of the search results (id, language, date), the one of the name's language and year; else the first. */
internal fun bestMatch(hits: List<Triple<Int, String?, String?>>, raw: String, langDefault: String? = null): Int? {
    val lang = languageHint(raw) ?: langDefault
    val year = Regex("""\b(19|20)\d{2}\b""").find(raw)?.value
    fun langOk(l: String?) = lang == null || l == lang
    return (hits.firstOrNull { langOk(it.second) && (year == null || it.third.orEmpty().startsWith(year)) }
        ?: hits.firstOrNull { langOk(it.second) } ?: hits.firstOrNull())?.first
}

/** Up to [size] items taken in turn from each group (best first in each), at most [perGroup] from one group first. */
internal fun <T> mixed(sorted: List<T>, size: Int = 20, perGroup: Int = 3, group: (T) -> String): List<T> {
    val groups = sorted.groupBy(group).values.map { it.take(perGroup).toMutableList() }
    val out = mutableListOf<T>()
    var round = 0
    while (out.size < size && groups.any { round < it.size }) {
        groups.forEach { g -> if (round < g.size && out.size < size) out += g[round] }
        round++
    }
    // Few titles watched: the row is filled with the rest, after the mix.
    if (out.size < size) out += sorted.filter { it !in out }.take(size - out.size)
    return out
}
