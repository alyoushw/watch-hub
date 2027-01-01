package com.alyoushw.watchhub.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request

/**
 * Netflix's own public «Top 10 in Saudi Arabia» page (this week's most watched series and films there): the only real
 * Saudi viewing chart found. Returns the shows' names, most watched first; the caller keeps the anime among them.
 */
object NetflixTop10 {
    @Volatile private var cache: Map<Boolean, Pair<Long, List<String>>> = emptyMap()

    suspend fun saudi(films: Boolean): List<String> = withContext(Dispatchers.IO) {
        cache[films]?.let { (at, v) -> if (System.currentTimeMillis() - at < 6 * 3600_000L) return@withContext v }
        val url = "https://www.netflix.com/tudum/top10/saudi-arabia" + if (films) "" else "/tv"
        val html = Net.streams.newCall(Request.Builder().url(url).header("User-Agent", "Mozilla/5.0").build()).execute().use { r ->
            if (!r.isSuccessful) return@withContext emptyList<String>()
            r.body?.string().orEmpty()
        }
        val names = Regex("<td[^>]*class=\"[^\"]*title[^\"]*\"[^>]*>(.*?)</td>", RegexOption.DOT_MATCHES_ALL).findAll(html)
            .map { it.groupValues[1].replace(Regex("<[^>]+>"), "").trim() }
            .map { it.replace(Regex("^\\d{1,2}"), "").substringBefore(": Season").substringBefore(": Limited Series").substringBefore(": Part").trim() }
            .filter { it.isNotBlank() }.distinct().take(10).toList()
        cache = cache + (films to (System.currentTimeMillis() to names))
        names
    }
}
