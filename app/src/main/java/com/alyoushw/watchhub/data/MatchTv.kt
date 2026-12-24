package com.alyoushw.watchhub.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * The channel(s) and commentator(s) of one match, merged from two live sources — nothing is typed in by hand and nothing is
 * assumed from a competition's rights:
 *  - Tifo's TV table (channel + commentator, matched by Tifo match id);
 *  - Yallakora's public match centre, read through the Watch Hub server (one shared cache, refreshed every 15 minutes), which
 *    gives the channel of each match (also Thmanyah for the Saudi league) and is matched by kick-off time and team names.
 * The last good answer is kept when a refresh fails.
 */
object MatchTv {
    /** One match of Yallakora's day page: also its competition, state ("pre"/"in"/"post"), score, status text and page. */
    class YRow(
        val home: String, val away: String, val kickoff: Long, val channels: List<String>,
        val id: String = "", val tour: String = "", val state: String = "", val hs: String = "", val aws: String = "", val status: String = "", val path: String = "",
    )
    private class KRow(val home: String, val away: String, val kickoff: Long, val items: List<TChannel>)
    private class Day(val at: Long, val rows: List<YRow>, val kooora: List<KRow>)
    private val days = ConcurrentHashMap<String, Day>()
    private val client = OkHttpClient.Builder().callTimeout(30, TimeUnit.SECONDS).build()
    private const val SERVER = "https://watch-hub-ddfg.onrender.com"
    private const val REFRESH = 15 * 60_000L

    private suspend fun day(d: LocalDate): Day? {
        val key = d.toString()
        // A day with a match on is asked again every minute (its scores), any other every 15 minutes.
        days[key]?.let { if (System.currentTimeMillis() - it.at < (if (it.rows.any { r -> r.state == "in" }) 60_000L else REFRESH)) return it }
        val fresh = withContext(Dispatchers.IO) {
            runCatching {
                client.newCall(Request.Builder().url("$SERVER/tv/day?date=$key").build()).execute().use { r ->
                    if (!r.isSuccessful) return@use null
                    val root = JSONObject(r.body?.string().orEmpty())
                    val arr = root.optJSONArray("rows") ?: return@use null
                    val rows = (0 until arr.length()).mapNotNull { i ->
                        val o = arr.optJSONObject(i) ?: return@mapNotNull null
                        val ch = o.optJSONArray("channels")?.let { a -> (0 until a.length()).map { a.optString(it) } }.orEmpty()
                        YRow(
                            o.optString("home"), o.optString("away"), o.optLong("kickoff"), ch,
                            o.optString("id"), o.optString("tour"), o.optString("state"), o.optString("hs"), o.optString("as"), o.optString("status"), o.optString("path"),
                        )
                    }
                    val ka = root.optJSONArray("kooora")
                    val koo = if (ka == null) emptyList() else (0 until ka.length()).mapNotNull { i ->
                        val o = ka.optJSONObject(i) ?: return@mapNotNull null
                        val it = o.optJSONArray("items")
                        val items = if (it == null) emptyList() else (0 until it.length()).mapNotNull { k -> it.optJSONObject(k)?.let { x -> TChannel(x.optString("channel"), x.optString("commentator")) } }
                        KRow(o.optString("home"), o.optString("away"), o.optLong("kickoff"), items)
                    }
                    Day(System.currentTimeMillis(), rows, koo)
                }
            }.getOrNull()
        }
        if (fresh != null) days[key] = fresh
        return fresh ?: days[key]
    }

    private val ReHarakat = Regex("[\\u064B-\\u0652]")
    private val ReAlef = Regex("[أإآ]")
    private val ReNotArSp = Regex("[^a-z0-9\\u0621-\\u064a ]")
    private val ReSpaces = Regex("\\s+")
    private val ReHd = Regex("\\bhd\\b")
    private val ReNotAr = Regex("[^a-z0-9\\u0621-\\u064a]")

    internal fun ar(s: String): String = s.replace("ـ", "").replace(ReHarakat, "")
        .replace(ReAlef, "ا").replace('ى', 'ي').replace('ة', 'ه').lowercase().replace(ReNotArSp, " ")
        .trim().replace(ReSpaces, " ").removePrefix("ال").trim()

    internal fun sameTeam(a: String, b: String): Boolean {
        // Spellings differ between sources (هامبورغ/هامبورج, ميونخ/ميونيخ): compare with غ=ج and without ي.
        val x = ar(a).replace('غ', 'ج').replace("ي", ""); val y = ar(b).replace('غ', 'ج').replace("ي", "")
        if (x.length < 3 || y.length < 3) return false
        return x == y || x.contains(y) || y.contains(x)
    }

    /** Yallakora's matches of one day (Riyadh date), from the shared server cache. */
    suspend fun dayRows(d: LocalDate): List<YRow> = day(d)?.rows.orEmpty()

    private class Found(val channels: List<String>, val items: List<TChannel>)

    /** Yallakora's channel(s) and Kooora's channel+commentator pairs for the match, matched by kick-off (±30 min) and teams. */
    private suspend fun fromServer(m: LiveMatch): Found {
        val zone = ZoneId.of("Asia/Riyadh")
        val d = Instant.ofEpochMilli(m.startMs).atZone(zone).toLocalDate()
        val ds = kotlinx.coroutines.coroutineScope { listOf(d, d.minusDays(1), d.plusDays(1)).map { async { day(it) } }.mapNotNull { it.await() } }
        fun score(h: String, a: String) = (if (sameTeam(h, m.home)) 1 else 0) + (if (sameTeam(a, m.away)) 1 else 0)
        val y = ds.flatMap { it.rows }.filter { kotlin.math.abs(it.kickoff - m.startMs) <= 30 * 60_000L }
            .map { it to score(it.home, it.away) }.filter { it.second >= 1 }.maxByOrNull { it.second }?.first
        val k = ds.flatMap { it.kooora }.filter { kotlin.math.abs(it.kickoff - m.startMs) <= 30 * 60_000L }
            .map { it to score(it.home, it.away) }.filter { it.second >= 1 }.maxByOrNull { it.second }?.first
        return Found(y?.channels.orEmpty(), k?.items.orEmpty())
    }

    private fun chanKey(s: String): String = s.lowercase()
        .replace("بى ان سبورت", "bein sports").replace("بي ان سبورت", "bein sports").replace("اكسترا", "xtra")
        .replace(ReHd, "").replace(ReNotAr, "")

    private val memo = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, List<TChannel>>>()
    private val side = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.IO)

    /** The last answer for a match, if any (shown at once while a fresh one is asked). */
    fun known(m: LiveMatch): List<TChannel> = memo["${m.leagueSlug}|${m.id}"]?.second.orEmpty()

    /** Asked ahead (the matches list warms it), so a match page opens with its channels and commentators already there. */
    suspend fun channels(m: LiveMatch): List<TChannel> {
        val key = "${m.leagueSlug}|${m.id}"
        memo[key]?.let { (at, v) -> if (System.currentTimeMillis() - at < 10 * 60_000L && v.isNotEmpty()) return v }
        return fetchChannels(m).also { if (it.isNotEmpty()) memo[key] = System.currentTimeMillis() to it }
    }

    private suspend fun fetchChannels(m: LiveMatch): List<TChannel> {
        // Tifo and our server at the same time (they used to wait for each other, and a sleeping server took up to 90 s).
        val (fromTifo, f) = kotlinx.coroutines.coroutineScope {
            val tifo = async {
                val tifoId = runCatching { TifoApi.find(m) }.getOrNull()
                tifoId?.let { runCatching { TifoApi.channels(it) }.getOrDefault(emptyList()) }.orEmpty().distinct()
            }
            // Its own scope: a server reply still on its way is not waited for here (it fills the day cache for next time).
            val server = side.async { runCatching { fromServer(m) }.getOrDefault(Found(emptyList(), emptyList())) }
            val t = tifo.await()
            // With Tifo's answer in hand, the server gets a few more seconds, not its full wait.
            t to (if (t.isEmpty()) server.await() else kotlinx.coroutines.withTimeoutOrNull(6_000) { server.await() } ?: Found(emptyList(), emptyList()))
        }
        val out = ArrayList<TChannel>(fromTifo)
        fun add(c: TChannel) {
            val i = out.indexOfFirst { chanKey(it.channel) == chanKey(c.channel) && (it.commentator == c.commentator || it.commentator.isBlank() || c.commentator.isBlank()) }
            if (i < 0) out += c else if (out[i].commentator.isBlank() && c.commentator.isNotBlank()) out[i] = c
        }
        f.items.filter { it.channel.isNotBlank() }.forEach(::add)
        f.channels.forEach { add(TChannel(it, "")) }
        return mergeSame(out)
    }

    /**
     * The same commentator on a channel and on the same broadcaster's app is one line, not two:
     * «ثمانية 1 · عبدالله الحربي» + «تطبيق ثمانية · عبدالله الحربي» → «ثمانية 1 · عبدالله الحربي (وعلى التطبيق)».
     */
    private fun mergeSame(list: List<TChannel>): List<TChannel> {
        fun isApp(c: TChannel) = c.channel.trim().startsWith("تطبيق") || c.channel.contains("app", true)
        fun family(c: TChannel) = chanKey(c.channel.replace("تطبيق", "").replace(Regex("(?i)\\bapp\\b"), "")).trimEnd { it.isDigit() }
        val out = ArrayList<TChannel>()
        for (c in list) {
            val i = if (c.commentator.isBlank()) -1 else out.indexOfFirst { it.commentator == c.commentator && family(it) == family(c) }
            if (i < 0) { out += c; continue }
            val old = out[i]
            // Keep the numbered channel as the main line (it is what the sources search by); the app is a note.
            val main = listOf(old, c).firstOrNull { !isApp(it) && it.channel.any { ch -> ch.isDigit() } } ?: listOf(old, c).firstOrNull { !isApp(it) } ?: old
            val app = isApp(old) || isApp(c)
            out[i] = main.copy(note = if (app && !isApp(main)) "وعلى التطبيق" else main.note)
        }
        return out
    }

    /** One line for the match list: «beIN SPORTS 1 · عبدالله الغامدي». */
    suspend fun line(m: LiveMatch): String? {
        val list = channels(m)
        if (list.isEmpty()) return null
        return list.joinToString("\n") { it.channel + (if (it.commentator.isNotBlank()) " · " + it.commentator else "") + (if (it.note.isNotBlank()) " (${it.note})" else "") }
    }
}
