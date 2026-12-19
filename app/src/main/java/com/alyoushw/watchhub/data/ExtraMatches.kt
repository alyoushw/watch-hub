package com.alyoushw.watchhub.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * The matches of your clubs that the main feed (ESPN) does not have — any competition (the Saudi Super Cup, friendlies…):
 * taken from Yallakora's day pages through the Watch Hub server, and their page (events, statistics, line-ups) from the
 * server's /extra/match (Yallakora + API-Football). They are kept on the device, so the history goes back further than the
 * 8 days the server reads.
 */
object ExtraMatches {
    /** One of your clubs: its ESPN id, Arabic name, ESPN English name and logo. */
    data class Fav(val id: String, val ar: String, val en: String, val logo: String?)

    const val SLUG = "yk"
    private const val SERVER = "https://watch-hub-ddfg.onrender.com"
    private const val KEEP_DAYS = 120L
    private val zone: ZoneId = ZoneId.of("Asia/Riyadh")
    private val client = OkHttpClient.Builder().callTimeout(30, TimeUnit.SECONDS).build()
    private var prefs: android.content.SharedPreferences? = null

    /** match id → what the page needs to ask the server (Yallakora page, date, kick-off, the club's English name). */
    private class Ref(val ykId: String, val path: String, val date: String, val kickoff: Long, val teamEn: String)
    private val refs = ConcurrentHashMap<String, Ref>()
    private val matches = ConcurrentHashMap<String, LiveMatch>()

    fun init(context: android.content.Context) {
        if (prefs != null) return
        val p = context.applicationContext.getSharedPreferences("extra_matches", android.content.Context.MODE_PRIVATE)
        prefs = p
        // The matches seen before (older than the 8 days the server reads stay in the history).
        runCatching {
            val arr = JSONArray(p.getString("seen", "[]") ?: "[]")
            val oldest = System.currentTimeMillis() - KEEP_DAYS * 86_400_000L
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val m = LiveMatch(
                    id = o.optString("id"), league = o.optString("league"), leagueSlug = SLUG,
                    homeId = o.optString("homeId"), awayId = o.optString("awayId"), home = o.optString("home"), away = o.optString("away"),
                    homeLogo = o.optString("homeLogo").ifBlank { null }, awayLogo = o.optString("awayLogo").ifBlank { null },
                    homeScore = o.optString("hs"), awayScore = o.optString("as"), state = o.optString("state").ifBlank { "post" },
                    clock = o.optString("clock"), startMs = o.optLong("start"), broadcasts = emptyList(),
                )
                if (m.id.isBlank() || m.startMs < oldest) continue
                matches[m.id] = m
                refs[m.id] = Ref(o.optString("ykId"), o.optString("path"), o.optString("date"), m.startMs, o.optString("teamEn"))
            }
        }
    }

    private fun save() {
        val p = prefs ?: return
        val arr = JSONArray()
        for (m in matches.values.sortedBy { it.startMs }) {
            val r = refs[m.id] ?: continue
            arr.put(JSONObject().put("id", m.id).put("league", m.league).put("homeId", m.homeId).put("awayId", m.awayId)
                .put("home", m.home).put("away", m.away).put("homeLogo", m.homeLogo ?: "").put("awayLogo", m.awayLogo ?: "")
                .put("hs", m.homeScore).put("as", m.awayScore).put("state", m.state).put("clock", m.clock).put("start", m.startMs)
                .put("ykId", r.ykId).put("path", r.path).put("date", r.date).put("teamEn", r.teamEn))
        }
        p.edit().putString("seen", arr.toString()).apply()
    }

    /** Only football: the day pages also list volleyball, basketball and handball (a volleyball «الأهلي» is not your club). */
    private fun football(path: String) = path.isNotBlank() && listOf("volleyball", "basket", "handball", "futsal", "tennis").none { path.contains(it, true) }

    private fun learned(id: String): String? = prefs?.getString("name:$id", null)

    /**
     * Your clubs' matches that [known] (the main feed's matches) does not have, from Yallakora's last 8 days and the next one,
     * plus the ones kept from before. A club's Yallakora name is learnt from its matches in the main feed (so «الأهلي» of
     * Jeddah is not taken for Egypt's); until it is learnt, nothing is taken for that club.
     */
    suspend fun find(favs: List<Fav>, known: Collection<LiveMatch>): List<LiveMatch> {
        if (favs.isEmpty()) return matches.values.toList()
        val today = LocalDate.now(zone)
        val days = (-7..1).map { today.plusDays(it.toLong()) }
        val rows = try {
            coroutineScope { days.map { d -> async { d to MatchTv.dayRows(d) } }.map { it.await() } }
        } catch (e: CancellationException) { throw e } catch (_: Exception) { return matches.values.toList() }
        val all = rows.flatMap { (d, list) -> list.filter { football(it.path) && it.id.isNotBlank() }.map { d to it } }
        // Learn each club's Yallakora name from a match the main feed has (same kick-off, both teams alike).
        for (f in favs) {
            val mine = known.filter { it.homeId == f.id || it.awayId == f.id }
            for (m in mine) {
                val y = all.firstOrNull { (_, r) -> kotlin.math.abs(r.kickoff - m.startMs) <= 30 * 60_000L && MatchTv.sameTeam(r.home, m.home) && MatchTv.sameTeam(r.away, m.away) }?.second ?: continue
                val name = if (m.homeId == f.id) y.home else y.away
                if (learned(f.id) != name) prefs?.edit()?.putString("name:${f.id}", name)?.apply()
                break
            }
        }
        var changed = false
        for ((d, r) in all) {
            val homeFav = favs.firstOrNull { isClub(it, r.home) }
            val awayFav = favs.firstOrNull { it != homeFav && isClub(it, r.away) }
            val f = homeFav ?: awayFav ?: continue
            // The main feed has it already (a club plays one match within a few hours).
            if (known.any { (it.homeId == f.id || it.awayId == f.id) && it.leagueSlug != SLUG && kotlin.math.abs(it.startMs - r.kickoff) <= 3 * 3600_000L }) continue
            val id = "yk${r.id}"
            val m = LiveMatch(
                id = id, league = r.tour.ifBlank { "مباراة" }, leagueSlug = SLUG,
                homeId = homeFav?.id ?: "yk:${r.home}", awayId = awayFav?.id ?: "yk:${r.away}",
                home = homeFav?.ar ?: r.home, away = awayFav?.ar ?: r.away,
                homeLogo = homeFav?.logo, awayLogo = awayFav?.logo,
                homeScore = r.hs.takeIf { it != "-" }.orEmpty(), awayScore = r.aws.takeIf { it != "-" }.orEmpty(),
                state = r.state.ifBlank { "pre" }, clock = r.status, startMs = r.kickoff, broadcasts = r.channels,
                statusName = if (r.status.contains("استراحة") || r.status.contains("بين الشوطين")) "STATUS_HALFTIME" else "",
            )
            if (matches[id] != m) { matches[id] = m; changed = true }
            refs[id] = Ref(r.id, r.path, d.toString(), r.kickoff, f.en)
        }
        // A kept match the main feed has since added is dropped.
        matches.values.filter { m -> known.any { k -> k.leagueSlug != SLUG && kotlin.math.abs(k.startMs - m.startMs) <= 3 * 3600_000L && (k.homeId == m.homeId || k.awayId == m.awayId || k.homeId == m.awayId || k.awayId == m.homeId) } }
            .forEach { matches.remove(it.id); refs.remove(it.id); changed = true }
        if (changed) save()
        return matches.values.toList()
    }

    /** Only by the name learnt for the club (Yallakora's «الأهلي» is Egypt's; Jeddah's is «أهلي جدة»). */
    private fun isClub(f: Fav, name: String): Boolean {
        val n = learned(f.id) ?: return false
        return MatchTv.ar(n) == MatchTv.ar(name)
    }

    /** The match as it is now (score, state), asked again from the day page. */
    suspend fun current(id: String): LiveMatch? {
        val r = refs[id] ?: return matches[id]
        val row = runCatching { MatchTv.dayRows(LocalDate.parse(r.date)) }.getOrDefault(emptyList()).firstOrNull { it.id == r.ykId } ?: return matches[id]
        val old = matches[id] ?: return null
        val m = old.copy(
            homeScore = row.hs.takeIf { it != "-" }.orEmpty(), awayScore = row.aws.takeIf { it != "-" }.orEmpty(),
            state = row.state.ifBlank { old.state }, clock = row.status,
        )
        if (m != old) { matches[id] = m; save() }
        return m
    }

    private val KINDS = mapOf(
        "goal" to "هدف", "ownGoal" to "هدف عكسي", "penalty" to "ركلة جزاء (هدف)", "missedPenalty" to "ركلة جزاء ضائعة",
        "yellowCard" to "بطاقة صفراء", "redCard" to "بطاقة حمراء", "sub" to "تبديل",
    )

    /** The match page: events, statistics and line-ups from the server (Yallakora + API-Football). */
    suspend fun details(id: String): MatchDetails? {
        val r = refs[id] ?: return null
        val m = matches[id] ?: return null
        val url = "$SERVER/extra/match?id=${r.ykId}&path=${URLEncoder.encode(r.path, "UTF-8")}&date=${r.date}&kickoff=${r.kickoff}&team=${URLEncoder.encode(r.teamEn, "UTF-8")}"
        val j = withContext(Dispatchers.IO) {
            try {
                client.newCall(Request.Builder().url(url).build()).execute().use { res -> if (res.isSuccessful) JSONObject(res.body?.string().orEmpty()) else null }
            } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
        } ?: return null
        fun teamOf(side: String) = if (side == "home") m.homeId else m.awayId
        val stats = ArrayList<MatchStat>()
        j.optJSONArray("stats")?.let { a ->
            for (i in 0 until a.length()) {
                val o = a.optJSONObject(i) ?: continue
                val h = o.optString("home"); val w = o.optString("away")
                val hn = h.filter { it.isDigit() || it == '.' }.toFloatOrNull() ?: 0f; val an = w.filter { it.isDigit() || it == '.' }.toFloatOrNull() ?: 0f
                stats += MatchStat(o.optString("label"), h, w, if (hn + an <= 0f) 0.5f else hn / (hn + an))
            }
        }
        val events = ArrayList<TimelineEvent>()
        j.optJSONArray("events")?.let { a ->
            for (i in 0 until a.length()) {
                val o = a.optJSONObject(i) ?: continue
                val kind = KINDS[o.optString("kind")] ?: continue
                val min = o.optString("min")
                events += TimelineEvent(if (min.isBlank()) "" else "$min'", kind, teamOf(o.optString("side")), o.optString("player"), o.optString("other").ifBlank { null })
            }
        }
        val lineups = ArrayList<Lineup>()
        j.optJSONArray("lineups")?.let { a ->
            for (i in 0 until a.length()) {
                val o = a.optJSONObject(i) ?: continue
                val side = o.optString("side")
                val ps = o.optJSONArray("players") ?: continue
                val players = (0 until ps.length()).mapNotNull { k -> ps.optJSONObject(k)?.let { p -> LineupPlayer(p.optString("n"), p.optString("name"), "", p.optBoolean("starter")) } }
                lineups += Lineup(teamOf(side), if (side == "home") m.home else m.away, o.optString("formation"), players)
            }
        }
        return MatchDetails(null, null, stats, events, lineups, emptyMap(), null, emptyList())
    }
}
