package com.alyoushw.watchhub.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

/** IMDb's rating of a title (by its tt id) from the free imdbapi.dev service; kept for the session. Null when unknown. */
object ImdbRatings {
    data class Rating(val value: Double, val votes: Int)

    private val cache = ConcurrentHashMap<String, Rating>()

    suspend fun of(imdbId: String): Rating? {
        if (!imdbId.matches(Regex("tt\\d{5,10}"))) return null
        cache[imdbId]?.let { return it }
        return withContext(Dispatchers.IO) {
            runCatching {
                Net.streams.newCall(Request.Builder().url("https://api.imdbapi.dev/titles/$imdbId").build()).execute().use { r ->
                    if (!r.isSuccessful) return@use null
                    val body = r.body?.string()?.takeIf { it.length < 500_000 } ?: return@use null
                    val rating = JSONObject(body).optJSONObject("rating") ?: return@use null
                    val v = rating.optDouble("aggregateRating", 0.0)
                    if (v <= 0) null else Rating(v, rating.optInt("voteCount", 0))
                }
            }.getOrNull()?.also { cache[imdbId] = it }
        }
    }
}
