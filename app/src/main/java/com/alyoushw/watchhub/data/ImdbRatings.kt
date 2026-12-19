package com.alyoushw.watchhub.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

/**
 * IMDb's rating of a title (by its tt id), kept for the session. Tried in turn: IMDb's own public data service, the free
 * imdbapi.dev mirror, then the rating written in IMDb's title page. Null when none answers.
 */
object ImdbRatings {
    /** IMDb's score out of 10 with its votes, and Metacritic's critics score out of 100 when known. */
    data class Rating(val value: Double, val votes: Int, val metacritic: Int? = null, val critics: Int = 0)

    private val cache = ConcurrentHashMap<String, Rating>()
    private const val UA = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Mobile Safari/537.36"

    suspend fun of(imdbId: String): Rating? {
        if (!imdbId.matches(Regex("tt\\d{5,10}"))) return null
        cache[imdbId]?.let { return it }
        return withContext(Dispatchers.IO) {
            (runCatching { viaServer(imdbId) }.getOrNull()
                ?: runCatching { graphql(imdbId) }.getOrNull()
                ?: runCatching { mirror(imdbId) }.getOrNull()
                ?: runCatching { page(imdbId) }.getOrNull())
                ?.also { cache[imdbId] = it }
        }
    }

    private fun text(req: Request): String? = Net.streams.newCall(req).execute().use { r ->
        if (!r.isSuccessful) null else r.body?.string()?.takeIf { it.length < 3_000_000 }
    }

    const val SERVER = "https://watch-hub-ddfg.onrender.com"

    /** Our server asks IMDb (it answers a server reliably); the phone asks it directly only when that fails. */
    private fun viaServer(id: String): Rating? {
        val j = JSONObject(text(Request.Builder().url("$SERVER/meta/title?imdb=$id").build()) ?: return null).optJSONObject("imdb") ?: return null
        val v = j.optDouble("value", 0.0).takeIf { !it.isNaN() && it > 0 } ?: return null
        return Rating(v, j.optInt("votes", 0), j.optInt("metacritic", 0).takeIf { it in 1..100 }, j.optInt("critics", 0))
    }

    /** The anime's MyAnimeList id and romaji title (how Animeify knows it), found by our server from its other names. */
    suspend fun malOf(names: List<String>, movie: Boolean, year: String?): Pair<Int, String>? = withContext(Dispatchers.IO) {
        runCatching {
            val q = java.net.URLEncoder.encode(names.filter { it.isNotBlank() }.distinct().take(4).joinToString("|"), "UTF-8")
            val j = JSONObject(text(Request.Builder().url("$SERVER/meta/title?anime=1&movie=${if (movie) 1 else 0}&year=${year.orEmpty()}&q=$q").build())
                ?: return@runCatching null).optJSONObject("mal") ?: return@runCatching null
            j.optInt("malId", 0).takeIf { it > 0 }?.let { it to j.optString("title") }
        }.getOrNull()
    }

    private fun graphql(id: String): Rating? {
        val q = JSONObject()
            .put("query", "query(\$id: ID!) { title(id: \$id) { ratingsSummary { aggregateRating voteCount } metacritic { metascore { score reviewCount } } } }")
            .put("variables", JSONObject().put("id", id))
        val body = text(Request.Builder().url("https://caching.graphql.imdb.com/")
            .header("User-Agent", UA).header("x-imdb-user-country", "US")
            .post(q.toString().toRequestBody("application/json".toMediaType())).build()) ?: return null
        val t = JSONObject(body).optJSONObject("data")?.optJSONObject("title") ?: return null
        val r = t.optJSONObject("ratingsSummary") ?: return null
        val v = r.optDouble("aggregateRating", 0.0).takeIf { !it.isNaN() && it > 0 } ?: return null
        val meta = t.optJSONObject("metacritic")?.optJSONObject("metascore")
        return Rating(v, r.optInt("voteCount", 0), meta?.optInt("score", 0)?.takeIf { it in 1..100 }, meta?.optInt("reviewCount", 0) ?: 0)
    }

    private fun mirror(id: String): Rating? {
        val j = JSONObject(text(Request.Builder().url("https://api.imdbapi.dev/titles/$id").build()) ?: return null)
        val rating = j.optJSONObject("rating") ?: return null
        val v = rating.optDouble("aggregateRating", 0.0).takeIf { it > 0 } ?: return null
        val meta = j.optJSONObject("metacritic")
        return Rating(v, rating.optInt("voteCount", 0), meta?.optInt("score", 0)?.takeIf { it in 1..100 }, meta?.optInt("reviewCount", 0) ?: 0)
    }

    /** The title page's own description for search engines carries the rating and its votes. */
    private fun page(id: String): Rating? {
        val html = text(Request.Builder().url("https://www.imdb.com/title/$id/").header("User-Agent", UA)
            .header("Accept-Language", "en-US").build()) ?: return null
        val agg = Regex("\"aggregateRating\"\\s*:\\s*\\{[^}]*\\}").find(html)?.value ?: return null
        val v = Regex("\"ratingValue\"\\s*:\\s*\"?([0-9.]+)").find(agg)?.groupValues?.get(1)?.toDoubleOrNull()?.takeIf { it > 0 } ?: return null
        val n = Regex("\"ratingCount\"\\s*:\\s*\"?([0-9]+)").find(agg)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        return Rating(v, n)
    }
}
