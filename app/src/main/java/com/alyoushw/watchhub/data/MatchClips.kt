package com.alyoushw.watchhub.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Goal clips and match summaries from the video list the Watch Hub server reads (korascore.net): beIN's own goal clips on X,
 * posted 3–6 minutes after each goal, and the official YouTube summaries after the match. They play in X's or YouTube's own
 * player. Matched to a match by the two clubs' Arabic names (or the English names in the link).
 */
object MatchClips {
    private const val SERVER = "https://watch-hub-ddfg.onrender.com"
    private val http = OkHttpClient.Builder().callTimeout(25, TimeUnit.SECONDS).build()
    private class Item(val id: String, val platform: String, val kind: String, val title: String, val thumb: String?, val slug: String, val home: String, val away: String, val at: Long?, val date: String?, val team: String, val commentator: String?)
    @Volatile private var cache: Pair<Long, List<Item>>? = null

    private suspend fun items(): List<Item> {
        cache?.let { (at, list) -> if (System.currentTimeMillis() - at < 60_000) return list }
        val fresh = withContext(Dispatchers.IO) {
            runCatching {
                http.newCall(Request.Builder().url("$SERVER/clips").build()).execute().use { r ->
                    if (!r.isSuccessful) return@use null
                    val a = JSONObject(r.body?.string().orEmpty()).optJSONArray("items") ?: return@use null
                    (0 until a.length()).mapNotNull { i ->
                        val o = a.optJSONObject(i) ?: return@mapNotNull null
                        Item(o.optString("id"), o.optString("platform"), o.optString("kind"), o.optString("title"),
                            o.optString("thumb").takeIf { it.isNotBlank() && it != "null" }, o.optString("slug"), o.optString("home"), o.optString("away"),
                            if (o.isNull("at")) null else o.optLong("at"), if (o.isNull("date")) null else o.optString("date"),
                            o.optString("team"), if (o.isNull("commentator")) null else o.optString("commentator").takeIf { it.isNotBlank() })
                    }
                }
            }.getOrNull()
        }
        if (fresh != null) cache = System.currentTimeMillis() to fresh
        return fresh ?: cache?.second.orEmpty()
    }

    private fun ar(s: String): String = s.replace("ـ", "").replace(Regex("[\\u064B-\\u0652]"), "")
        .replace(Regex("[أإآ]"), "ا").replace('ى', 'ي').replace('ة', 'ه').replace(Regex("[^\\u0621-\\u064a]"), "").removePrefix("ال")
    private fun en(s: String): String = s.lowercase().replace(Regex("[^a-z]"), "")
    private fun same(a: String, b: String, f: (String) -> String): Boolean {
        val x = f(a); val y = f(b)
        return x.length >= 3 && y.length >= 3 && (x == y || x.contains(y) || y.contains(x))
    }

    /** This match's clips: its goals (newest last) and its summary. */
    suspend fun forMatch(m: LiveMatch): List<MatchVideo> = items().filter { c ->
        val byAr = same(c.home, m.home, ::ar) && same(c.away, m.away, ::ar)
        val parts = c.slug.split("-vs-")
        val byEn = parts.size == 2 && same(parts[0], m.homeEn, ::en) && same(parts[1], m.awayEn, ::en)
        // It must also be from this match's day (the same clubs meet more than once): a goal clip by its posting time,
        // a summary by the list's date (the match day or the day after).
        val day = java.time.Instant.ofEpochMilli(m.startMs).atZone(java.time.ZoneId.of("Asia/Riyadh")).toLocalDate()
        val sameDay = when {
            c.at != null -> c.at in (m.startMs - 30 * 60_000L)..(m.startMs + 4 * 3600_000L)
            c.date != null -> runCatching { java.time.LocalDate.parse(c.date) }.getOrNull()?.let { it == day || it == day.plusDays(1) } ?: false
            else -> false
        }
        (byAr || byEn) && sameDay
    }.sortedBy { it.at ?: Long.MAX_VALUE }
        // beIN sometimes posts the same goal twice («…الرابع القادسية» / «…الرابع للقادسية»): keep the first.
        .distinctBy { c -> if (c.kind == "goal") "g:" + ar(c.title).replace("ل", "").take(14) else c.platform + c.id }
        .map { c -> MatchVideo(c.title, c.thumb, emptyList(), 0, embed = c.platform + ":" + c.id, at = c.at, kind = c.kind, team = c.team, commentator = c.commentator) }
}
