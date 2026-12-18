package com.alyoushw.watchhub.data

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import java.io.File
import java.util.concurrent.ConcurrentHashMap

@Serializable
data class ReleaseDatesDto(val results: List<ReleaseCountry> = emptyList())

@Serializable
data class ReleaseCountry(
    @SerialName("iso_3166_1") val country: String = "",
    @SerialName("release_dates") val dates: List<ReleaseCert> = emptyList(),
)

@Serializable
data class ReleaseCert(val certification: String? = null)

@Serializable
data class ContentRatingsDto(val results: List<ContentRating> = emptyList())

@Serializable
data class ContentRating(@SerialName("iso_3166_1") val country: String = "", val rating: String? = null)

/**
 * «عائلي» / «+13» / «+18» from TMDB's certifications (country → certificate). The Gulf's own ratings first,
 * then the US, then the UK and the rest; null when nothing is known.
 */
fun ageLabel(certs: List<Pair<String, String>>): String? {
    val order = listOf("SA", "AE", "KW", "QA", "BH", "OM", "US", "GB", "DE", "FR", "CA", "AU")
    val clean = certs.map { it.first.uppercase() to it.second.trim().uppercase() }.filter { it.second.isNotEmpty() }
    val sorted = clean.sortedBy { order.indexOf(it.first).let { i -> if (i < 0) order.size else i } }
    for ((_, c) in sorted) {
        val label = when {
            // Turkey: «Genel İzleyici Kitlesi» (everyone).
            c.startsWith("GENEL") -> "عائلي"
            c in setOf("G", "PG", "TV-Y", "TV-Y7", "TV-G", "TV-PG", "U", "UC", "0", "6", "7", "8", "10", "AL", "TP", "E", "C", "C8") -> "عائلي"
            c in setOf("PG-13", "TV-14", "12", "12A", "13", "14", "15", "16", "PG12", "M", "PG-15", "PG15", "PG13", "PG-12", "14A") -> "+13"
            c in setOf("R", "NC-17", "TV-MA", "18", "R18", "R-18", "18+", "R21", "21", "X", "17", "MA15+", "R18+", "NC16") -> "+18"
            c.endsWith("+") -> c.dropLast(1).toIntOrNull()?.let { if (it >= 17) "+18" else if (it >= 12) "+13" else "عائلي" }
            else -> c.toIntOrNull()?.let { if (it >= 17) "+18" else if (it >= 12) "+13" else "عائلي" }
        }
        if (label != null) return label
    }
    return null
}

/** No certificate anywhere: a family, kids or cartoon work (TMDB genres 10751, 10762, 16) is «عائلي»; anything else stays unknown. */
fun ageOrFamily(label: String?, genreIds: Collection<Int>): String? =
    label ?: if (genreIds.any { it == 10751 || it == 10762 || it == 16 }) "عائلي" else null

@Serializable
private data class AgeEntry(val label: String, val at: Long)

/**
 * The age badge of each poster: one small TMDB request per title the first time it shows, kept on disk
 * (an unknown one is asked again after a month), at most 4 at once.
 */
class AgeCache(context: Context, private val api: TmdbApi) {
    private val file = File(context.filesDir, "age-ratings.json")
    private val json = Json { ignoreUnknownKeys = true }
    private val serializer = MapSerializer(String.serializer(), AgeEntry.serializer())
    private val entries = ConcurrentHashMap<String, AgeEntry>()
    private val inFlight = ConcurrentHashMap<String, Deferred<String?>>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val limiter = Semaphore(4)
    private var saveJob: Job? = null

    init {
        scope.launch { runCatching { entries.putAll(json.decodeFromString(serializer, file.readText())) } }
    }

    private fun key(type: MediaType, id: Int) = "${type.path}:$id"

    /** The saved label ("" = none known), or null when it was never asked. */
    fun cached(type: MediaType, id: Int): String? = entries[key(type, id)]?.takeIf {
        it.label.isNotEmpty() || System.currentTimeMillis() - it.at < 30L * 24 * 3_600_000
    }?.label

    suspend fun label(type: MediaType, id: Int): String? {
        if (type == MediaType.ANIME || id <= 0) return null
        cached(type, id)?.let { return it.ifEmpty { null } }
        val k = key(type, id)
        val job = inFlight.getOrPut(k) {
            scope.async {
                val found = limiter.withPermit {
                    try { api.ageRating(type, id) ?: "" } catch (c: kotlinx.coroutines.CancellationException) { throw c } catch (_: Exception) { null }
                }
                if (found != null) {
                    entries[k] = AgeEntry(found, System.currentTimeMillis())
                    scheduleSave()
                }
                inFlight.remove(k)
                found
            }
        }
        return job.await()?.ifEmpty { null }
    }

    fun remember(type: MediaType, id: Int, label: String?) {
        if (type == MediaType.ANIME || id <= 0) return
        entries[key(type, id)] = AgeEntry(label.orEmpty(), System.currentTimeMillis())
        scheduleSave()
    }

    private fun scheduleSave() {
        saveJob?.cancel()
        saveJob = scope.launch {
            delay(3000)
            runCatching { file.writeText(json.encodeToString(serializer, HashMap(entries))) }
        }
    }
}
