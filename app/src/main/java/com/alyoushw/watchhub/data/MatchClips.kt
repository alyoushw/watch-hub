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
    internal class Item(val id: String, val platform: String, val kind: String, val title: String, val thumb: String?, val slug: String, val home: String, val away: String, val at: Long?, val date: String?, val team: String, val commentator: String?, val video: List<String>, val nth: Int, val source: String,
                        /** ESPN's match id and the goal's minute, when the server tied the clip to them. */
                        val matchId: String = "", val goalMinute: String = "")
    @Volatile private var cache: Pair<Long, List<Item>>? = null
    /** Whether the last read of the server's list worked (false: «المصدر غير متاح مؤقتاً», never «لم يُنشر»). */
    @Volatile var healthy: Boolean = true
    /** The ⟳ on a match page: read the list again now. */
    fun forget() { cache = null }

    private suspend fun items(): List<Item> {
        cache?.let { (at, list) -> if (System.currentTimeMillis() - at < 60_000) return list }
        val fresh = withContext(Dispatchers.IO) {
            runCatching {
                http.newCall(Request.Builder().url("$SERVER/clips").build()).execute().use { r ->
                    if (!r.isSuccessful) return@use null
                    val a = JSONObject(r.body?.string().orEmpty()).optJSONArray("items") ?: return@use null
                    parse(a)
                }
            }.getOrNull()
        }
        healthy = fresh != null
        if (fresh != null) cache = System.currentTimeMillis() to fresh
        return fresh ?: cache?.second.orEmpty()
    }

    private fun parse(a: org.json.JSONArray): List<Item> = (0 until a.length()).mapNotNull { i ->
                        val o = a.optJSONObject(i) ?: return@mapNotNull null
                        Item(o.optString("id"), o.optString("platform"), o.optString("kind"), o.optString("title"),
                            o.optString("thumb").takeIf { it.isNotBlank() && it != "null" }, o.optString("slug"), o.optString("home"), o.optString("away"),
                            if (o.isNull("at")) null else o.optLong("at"), if (o.isNull("date")) null else o.optString("date"),
                            o.optString("team"), if (o.isNull("commentator")) null else o.optString("commentator").takeIf { it.isNotBlank() },
                            o.optJSONArray("video")?.let { v -> (0 until v.length()).map { v.optString(it) }.filter { it.startsWith("https://") } }.orEmpty(),
                            o.optInt("nth", 0), o.optString("source"), o.optString("matchId"), o.optString("goalMinute"))
                    }

    /**
     * Clips already matched to a match stay on the device (three days), so a post that later drops off the sources'
     * short lists (or a server restart) does not take its goal's button away.
     */
    private fun kept(context: android.content.Context, matchId: String, now: List<Item>): List<Item> = runCatching {
        val f = java.io.File(context.filesDir, "match-clips.json")
        val all = runCatching { JSONObject(f.readText()) }.getOrElse { JSONObject() }
        val old = all.optJSONObject(matchId)?.optJSONArray("items")?.let(::parse).orEmpty()
        val merged = (now + old).distinctBy { it.platform + it.id }
        if (merged.size != old.size) {
            val arr = org.json.JSONArray()
            merged.forEach { c ->
                arr.put(JSONObject().put("id", c.id).put("platform", c.platform).put("kind", c.kind).put("title", c.title).put("thumb", c.thumb ?: "")
                    .put("slug", c.slug).put("home", c.home).put("away", c.away).put("at", c.at ?: JSONObject.NULL).put("date", c.date ?: JSONObject.NULL)
                    .put("team", c.team).put("commentator", c.commentator ?: JSONObject.NULL).put("video", org.json.JSONArray(c.video)).put("nth", c.nth).put("source", c.source).put("matchId", c.matchId).put("goalMinute", c.goalMinute))
            }
            all.put(matchId, JSONObject().put("t", System.currentTimeMillis()).put("items", arr))
            all.keys().asSequence().toList().forEach { k -> if (System.currentTimeMillis() - (all.optJSONObject(k)?.optLong("t") ?: 0L) > 60 * 86400_000L) all.remove(k) }
            f.writeText(all.toString())
        }
        merged
    }.getOrDefault(now)

    private fun ar(s: String): String = s.replace("ـ", "").replace(Regex("[\\u064B-\\u0652]"), "")
        .replace(Regex("[أإآ]"), "ا").replace('ى', 'ي').replace('ة', 'ه').replace(Regex("[^\\u0621-\\u064a]"), "").removePrefix("ال")
    private fun en(s: String): String = s.lowercase().replace(Regex("[^a-z]"), "")
    private fun same(a: String, b: String, f: (String) -> String): Boolean {
        val x = f(a); val y = f(b)
        return x.length >= 3 && y.length >= 3 && (x == y || x.contains(y) || y.contains(x))
    }

    /** True when this server item is about this match (its clubs, by Arabic or English names, and the right day). */
    internal fun isFor(c: Item, m: LiveMatch): Boolean {
        // Tied by the server to ESPN's own match id: that settles it (never another meeting of the same clubs).
        if (c.matchId.isNotBlank()) return c.matchId == m.id
        val byAr = same(c.home, m.home, ::ar) && same(c.away, m.away, ::ar)
        val parts = c.slug.split("-vs-")
        val byEn = parts.size == 2 && same(parts[0], m.homeEn, ::en) && same(parts[1], m.awayEn, ::en)
        // A summary found on YouTube is named «ملخص مباراة A وB | …»: both clubs must be in that title.
        val byTitle = c.kind.startsWith("summary") && c.source.startsWith("youtube") && ar(c.title).let { t -> ar(m.home).length >= 3 && ar(m.away).length >= 3 && t.contains(ar(m.home)) && t.contains(ar(m.away)) }
        val day = java.time.Instant.ofEpochMilli(m.startMs).atZone(java.time.ZoneId.of("Asia/Riyadh")).toLocalDate()
        val sameDay = when {
            // A summary comes after the whistle: from an hour into the match to a day and a half later.
            c.kind.startsWith("summary") && c.at != null -> c.at in (m.startMs + 60 * 60_000L)..(m.startMs + 36 * 3600_000L)
            // a goal clip by its posting time (a post can come late, up to a day after the match)
            c.at != null -> c.at in (m.startMs - 30 * 60_000L)..(m.startMs + 28 * 3600_000L)
            c.date != null -> runCatching { java.time.LocalDate.parse(c.date) }.getOrNull()?.let { it == day || it == day.plusDays(1) } ?: false
            else -> false
        }
        // A goal post that names one club only («… يدرك التعادل للغرافة»), posted while this match was on: that club's goal here.
        val byOneClub = c.kind == "goal" && c.home.isBlank() && c.away.isBlank() && c.at != null &&
            c.at in (m.startMs - 5 * 60_000L)..(m.startMs + 150 * 60_000L) &&
            ar(c.title).let { t -> listOf(m.home, m.away).any { n -> ar(n).length >= 3 && t.contains(ar(n)) } }
        return (byAr || byEn || byTitle || byOneClub) && sameDay
    }

    /** This match's clips: its goals (newest last) and its summaries. */
    suspend fun forMatch(m: LiveMatch, context: android.content.Context): List<MatchVideo> = items().filter { isFor(it, m) }
        .let { withContext(Dispatchers.IO) { kept(context, m.id, it) } }.sortedBy { it.at ?: Long.MAX_VALUE }
        // beIN sometimes posts the same goal twice («…الرابع القادسية» / «…الرابع للقادسية»): keep the first. Only for
        // its own long titles: two short posts that say only «هدف! ⚽️» are two different goals.
        .distinctBy { c -> if (c.kind == "goal" && c.team.isBlank() && ar(c.title).length >= 12) "g:" + ar(c.title).replace("ل", "").take(14) else c.platform + c.id }
        // The post's own video file plays in the app's player (as ESPN's clips do); the official embed stays as the fallback.
        .map { c -> MatchVideo(c.title, c.thumb, c.video, 0, embed = c.platform + ":" + c.id, at = c.at, kind = c.kind, team = c.team, commentator = c.commentator, nth = c.nth, goalMinute = c.goalMinute) }
}
