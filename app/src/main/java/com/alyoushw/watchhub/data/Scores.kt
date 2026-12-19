package com.alyoushw.watchhub.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/** One football match. [state] is "in" (playing), "pre" (not started) or "post" (finished). */
data class LiveMatch(
    val id: String,
    val league: String,
    val leagueSlug: String,
    val homeId: String,
    val awayId: String,
    /** Arabic when known, else the feed's name. */
    val home: String,
    val away: String,
    val homeLogo: String?,
    val awayLogo: String?,
    val homeScore: String,
    val awayScore: String,
    val state: String,
    val clock: String,
    val startMs: Long,
    /** The channels the feed says carry it, when it says (often empty or not the ones in this region). */
    val broadcasts: List<String>,
    val goals: List<GoalEvent> = emptyList(),
    /** The feed's own (English) names, to find the same match in other sources. */
    val homeEn: String = "",
    val awayEn: String = "",
    /** The feed's match clock in seconds and its status name (STATUS_FIRST_HALF, STATUS_HALFTIME…), to run the clock by the second. */
    val clockSec: Double = 0.0,
    val statusName: String = "",
)

/** One goal of a match, from the feed's match details ("scoringPlay"). */
data class GoalEvent(val teamId: String, val player: String, val minute: String, val penalty: Boolean, val own: Boolean)

/** One row of the match statistics: [label] (Arabic), both sides' values as shown, and the share of the first side. */
data class MatchStat(val label: String, val home: String, val away: String, val homeShare: Float)

/** One event of the match timeline (goal, card, substitution). */
data class TimelineEvent(val minute: String, val kind: String, val teamId: String, val player: String, val other: String?)

data class LineupPlayer(val number: String, val name: String, val position: String, val starter: Boolean)
data class Lineup(val teamId: String, val team: String, val formation: String, val players: List<LineupPlayer>)

/** Everything the match page shows besides the score. */
data class MatchDetails(
    val venue: String?, val attendance: String?,
    val stats: List<MatchStat>, val events: List<TimelineEvent>, val lineups: List<Lineup>,
    /** team id → its last matches as "W/D/L opponent score". */
    val form: Map<String, List<String>>, val h2hSummary: String?, val h2h: List<String>,
    /** Goal clips and highlights the feed publishes (mostly the European leagues), playable links. */
    val videos: List<MatchVideo> = emptyList(),
)

data class MatchVideo(
    val title: String, val thumbnail: String?, val urls: List<String>, val seconds: Int,
    /** Played in the publisher's own player: "x:<post id>" (beIN on X) or "yt:<video id>" (YouTube). */
    val embed: String? = null,
    /** When it was published (X posts carry their own time); used to tie a goal clip to its goal. */
    val at: Long? = null,
    /** "goal", "summary" or "full" for clips from the video list. */
    val kind: String = "",
    /** For a goal post: the side that scored ("home" / "away"), when the post says it. */
    val team: String = "",
    /** The commentator named in the post («بصوت معلّق ثمانية …»). */
    val commentator: String? = null,
    /** «ثالث أهداف الهلال»: which of its club's goals the post shows (0 when it does not say). */
    val nth: Int = 0,
    /** The goal the server tied it to (its minute as ESPN writes it, «40'»), when it is sure. */
    val goalMinute: String = "",
)

data class Leader(val player: String, val teamId: String, val value: Int)
data class Player(val id: String, val name: String, val number: String, val position: String, val age: String, val country: String)

/** League → name shown, and the channel names usually carrying it here (only a starting point). */
data class LeagueInfo(val slug: String, val name: String, val keywords: List<String>)

data class TeamInfo(val id: String, val name: String, val logo: String?, val colorHex: String?, val leagueSlug: String)

data class StandingRow(
    val pos: Int, val teamId: String, val team: String, val logo: String?,
    val played: Int, val won: Int, val drawn: Int, val lost: Int, val diff: Int, val points: Int,
    val goalsFor: Int = 0, val goalsAgainst: Int = 0,
)

/** Matches, tables and teams from ESPN's public football feed (unofficial, no key). */
object ScoresApi {
    /** Set once at startup. On weak devices the matches boards are fetched a few at a time, not all at once. */
    @Volatile var lowRam: Boolean = false

    val leagues = listOf(
        LeagueInfo("ksa.1", "الدوري السعودي", listOf("ثمانية")),
        LeagueInfo("uefa.champions", "دوري أبطال أوروبا", listOf("bein")),
        LeagueInfo("eng.1", "الدوري الإنجليزي", listOf("bein")),
        LeagueInfo("esp.1", "الدوري الإسباني", listOf("bein")),
        LeagueInfo("ita.1", "الدوري الإيطالي", listOf("bein")),
        LeagueInfo("ger.1", "الدوري الألماني", listOf("bein")),
        LeagueInfo("fra.1", "الدوري الفرنسي", listOf("bein")),
        LeagueInfo("uefa.europa", "الدوري الأوروبي", listOf("bein")),
        LeagueInfo("afc.champions", "دوري أبطال آسيا", listOf("ثمانية", "bein")),
    )

    /** The cups played next to the leagues (shown only for the clubs you chose). */
    val cups = listOf(
        LeagueInfo("ksa.kings.cup", "كأس خادم الحرمين الشريفين", listOf("ثمانية")),
        LeagueInfo("afc.cup", "دوري أبطال آسيا 2", listOf("ثمانية", "bein")),
        LeagueInfo("fifa.intercontinental_cup", "كأس الإنتركونتيننتال", listOf("bein")),
        LeagueInfo("uefa.europa.conf", "دوري المؤتمر الأوروبي", listOf("bein")),
        LeagueInfo("eng.fa", "كأس الاتحاد الإنجليزي", listOf("bein")),
        LeagueInfo("eng.league_cup", "كأس الرابطة الإنجليزية", listOf("bein")),
        LeagueInfo("ita.coppa_italia", "كأس إيطاليا", listOf("bein")),
        LeagueInfo("esp.copa_del_rey", "كأس ملك إسبانيا", listOf("bein")),
        LeagueInfo("ger.dfb_pokal", "كأس ألمانيا", listOf("bein")),
        LeagueInfo("fra.coupe_de_france", "كأس فرنسا", listOf("bein")),
    )

    fun league(slug: String): LeagueInfo? = leagues.firstOrNull { it.slug == slug } ?: cups.firstOrNull { it.slug == slug }
        ?: catalog.firstOrNull { it.slug == slug }?.let { LeagueInfo(it.slug, it.name, emptyList()) }

    enum class Group(val label: String) {
        LEAGUES("الدوريات"), CLUBS("بطولات الأندية القارية"), NATIONAL("المنتخبات"), CUPS("الكؤوس")
    }

    /** A competition worth showing in the sports section (ESPN's own slug, an Arabic name, its group and a card colour). */
    data class Tournament(val slug: String, val name: String, val group: Group, val color: Long)

    /**
     * Every major competition, not only the leagues the app started with: the big leagues, the continental club cups, the national-team
     * tournaments (World Cup, Euro, Asian Cup, Copa América, Africa Cup, Gold Cup, Gulf Cup, Nations League and the qualifiers) and the main
     * cups. A competition with no match in the asked month simply gives an empty board.
     */
    val catalog: List<Tournament> = listOf(
        Tournament("ksa.1", "الدوري السعودي", Group.LEAGUES, 0xFF0D5B2E), Tournament("eng.1", "الدوري الإنجليزي", Group.LEAGUES, 0xFF6A1B9A),
        Tournament("esp.1", "الدوري الإسباني", Group.LEAGUES, 0xFFB3123A), Tournament("ita.1", "الدوري الإيطالي", Group.LEAGUES, 0xFF1565C0),
        Tournament("ger.1", "الدوري الألماني", Group.LEAGUES, 0xFFB7791F), Tournament("fra.1", "الدوري الفرنسي", Group.LEAGUES, 0xFF1D3557),
        Tournament("por.1", "الدوري البرتغالي", Group.LEAGUES, 0xFF11823B), Tournament("ned.1", "الدوري الهولندي", Group.LEAGUES, 0xFFE65100),
        Tournament("tur.1", "الدوري التركي", Group.LEAGUES, 0xFFB71C1C), Tournament("sco.1", "الدوري الاسكتلندي", Group.LEAGUES, 0xFF0D47A1),
        Tournament("eng.2", "تشامبيونشيب الإنجليزي", Group.LEAGUES, 0xFF4A148C), Tournament("bra.1", "الدوري البرازيلي", Group.LEAGUES, 0xFF2E7D32),
        Tournament("usa.1", "الدوري الأمريكي", Group.LEAGUES, 0xFF1A237E), Tournament("mex.1", "الدوري المكسيكي", Group.LEAGUES, 0xFF1B5E20),
        Tournament("uefa.champions", "دوري أبطال أوروبا", Group.CLUBS, 0xFF0B1C33), Tournament("uefa.europa", "الدوري الأوروبي", Group.CLUBS, 0xFFE65100),
        Tournament("uefa.europa.conf", "دوري المؤتمر الأوروبي", Group.CLUBS, 0xFF1B5E20), Tournament("uefa.super_cup", "كأس السوبر الأوروبي", Group.CLUBS, 0xFF37474F),
        Tournament("afc.champions", "دوري أبطال آسيا", Group.CLUBS, 0xFF0D5B2E), Tournament("afc.cup", "دوري أبطال آسيا 2", Group.CLUBS, 0xFF2E7D32),
        Tournament("caf.champions", "دوري أبطال أفريقيا", Group.CLUBS, 0xFFB7791F), Tournament("conmebol.libertadores", "كوبا ليبرتادوريس", Group.CLUBS, 0xFF1A237E),
        Tournament("conmebol.sudamericana", "كوبا سودأمريكانا", Group.CLUBS, 0xFF00695C), Tournament("concacaf.champions", "دوري أبطال كونكاكاف", Group.CLUBS, 0xFF283593),
        Tournament("fifa.cwc", "كأس العالم للأندية", Group.CLUBS, 0xFF880E4F), Tournament("fifa.intercontinental_cup", "كأس الإنتركونتيننتال", Group.CLUBS, 0xFF4E342E),
        Tournament("fifa.world", "كأس العالم", Group.NATIONAL, 0xFF8E0038), Tournament("fifa.worldq.afc", "تصفيات كأس العالم - آسيا", Group.NATIONAL, 0xFF6A1B3A),
        Tournament("fifa.worldq.uefa", "تصفيات كأس العالم - أوروبا", Group.NATIONAL, 0xFF6A1B3A), Tournament("fifa.worldq.caf", "تصفيات كأس العالم - أفريقيا", Group.NATIONAL, 0xFF6A1B3A),
        Tournament("fifa.worldq.conmebol", "تصفيات كأس العالم - أمريكا الجنوبية", Group.NATIONAL, 0xFF6A1B3A), Tournament("fifa.worldq.concacaf", "تصفيات كأس العالم - كونكاكاف", Group.NATIONAL, 0xFF6A1B3A),
        Tournament("uefa.euro", "كأس أمم أوروبا", Group.NATIONAL, 0xFF0D47A1), Tournament("uefa.euroq", "تصفيات أمم أوروبا", Group.NATIONAL, 0xFF1A3A6B),
        Tournament("uefa.nations", "دوري الأمم الأوروبية", Group.NATIONAL, 0xFF01579B), Tournament("conmebol.america", "كوبا أمريكا", Group.NATIONAL, 0xFF00695C),
        Tournament("afc.asian.cup", "كأس آسيا", Group.NATIONAL, 0xFF0D5B2E), Tournament("afc.cupq", "تصفيات كأس آسيا", Group.NATIONAL, 0xFF1B6B3A),
        Tournament("caf.nations", "كأس الأمم الأفريقية", Group.NATIONAL, 0xFFB7791F), Tournament("caf.nations_qual", "تصفيات أمم أفريقيا", Group.NATIONAL, 0xFF8A5A14),
        Tournament("concacaf.gold", "الكأس الذهبية", Group.NATIONAL, 0xFFB38600), Tournament("concacaf.nations.league", "دوري أمم كونكاكاف", Group.NATIONAL, 0xFF283593),
        Tournament("global.gulf_cup", "كأس الخليج", Group.NATIONAL, 0xFF1B5E20), Tournament("fifa.olympics", "كرة القدم الأولمبية", Group.NATIONAL, 0xFF37474F),
        Tournament("fifa.world.u20", "كأس العالم تحت 20", Group.NATIONAL, 0xFF4A148C), Tournament("fifa.friendly", "ودّيات المنتخبات", Group.NATIONAL, 0xFF455A64),
        Tournament("ksa.kings.cup", "كأس خادم الحرمين الشريفين", Group.CUPS, 0xFF0D5B2E), Tournament("eng.fa", "كأس الاتحاد الإنجليزي", Group.CUPS, 0xFF374151),
        Tournament("eng.league_cup", "كأس الرابطة الإنجليزية", Group.CUPS, 0xFF374151), Tournament("esp.copa_del_rey", "كأس ملك إسبانيا", Group.CUPS, 0xFF374151),
        Tournament("esp.super_cup", "كأس السوبر الإسباني", Group.CUPS, 0xFF374151), Tournament("ita.coppa_italia", "كأس إيطاليا", Group.CUPS, 0xFF374151),
        Tournament("ita.super_cup", "كأس السوبر الإيطالي", Group.CUPS, 0xFF374151), Tournament("ger.dfb_pokal", "كأس ألمانيا", Group.CUPS, 0xFF374151),
        Tournament("fra.coupe_de_france", "كأس فرنسا", Group.CUPS, 0xFF374151), Tournament("por.taca.portugal", "كأس البرتغال", Group.CUPS, 0xFF374151),
    )

    /** League crests the feed gave us (filled while loading matches). */
    val leagueLogos = ConcurrentHashMap<String, String>()

    private const val BASE = "https://site.api.espn.com/apis/site/v2/sports/soccer"
    private val client = OkHttpClient.Builder().callTimeout(20, TimeUnit.SECONDS).offlineFallback().build()
    private val ymd = DateTimeFormatter.ofPattern("yyyyMMdd")
    private val ym = DateTimeFormatter.ofPattern("yyyyMM")

    private suspend fun get(url: String): JSONObject? = withContext(Dispatchers.IO) {
        client.newCall(Request.Builder().url(url).build()).execute().use { r ->
            if (!r.isSuccessful) null else r.body?.string()?.let { JSONObject(it) }
        }
    }

    /**
     * Which competitions are worth asking: the chosen leagues, the leagues of the chosen clubs, and — when clubs are
     * chosen — the cups and continental games those clubs play (Saudi clubs: the King's Cup and Asia; the others: Europe
     * and their own cups).
     */
    fun relevant(favLeagues: Set<String>, favTeams: Set<String>): List<LeagueInfo> {
        val slugs = HashSet<String>(favLeagues)
        favTeams.forEach { slugs += it.substringBefore(':') }
        val countries = slugs.map { it.substringBefore('.') }.toSet()
        val out = leagues.filter { it.slug in slugs }.toMutableList()
        if (favTeams.isNotEmpty()) {
            out += leagues.filter { it.slug !in slugs && !isDomestic(it.slug) && (if ("ksa" in countries) it.slug.startsWith("afc.") else it.slug.startsWith("uefa.")) }
            out += cups.filter { it.slug.substringBefore('.') in countries || (it.slug.startsWith("uefa.") && countries.any { c -> c != "ksa" }) || (it.slug.startsWith("fifa.") && "ksa" in countries) }
        }
        return out.distinctBy { it.slug }
    }

    private class Board(val at: Long, val ttl: Long, val list: List<LiveMatch>)
    private val boards = ConcurrentHashMap<String, Board>()

    /**
     * One competition's board for a whole month (the feed refuses date ranges but gives a month in one answer). A board with
     * a match on now is asked again every minute (scores); the others are kept for a quarter of an hour.
     */
    private suspend fun board(l: LeagueInfo, month: String): List<LiveMatch> {
        val key = l.slug + "|" + month
        boards[key]?.let { b -> if (System.currentTimeMillis() - b.at < b.ttl) return b.list }
        val j = get("$BASE/${l.slug}/scoreboard?dates=$month&limit=500") ?: return boards[key]?.list.orEmpty()
        j.optJSONArray("leagues")?.optJSONObject(0)?.optJSONArray("logos")?.optJSONObject(0)?.optString("href")
            ?.takeIf { it.isNotBlank() }?.let { leagueLogos[l.slug] = it }
        val list = parseEvents(j.optJSONArray("events"), l)
        val now = System.currentTimeMillis()
        val live = list.any { it.state == "in" || kotlin.math.abs(it.startMs - now) < 3 * 3600_000L }
        // A month that is already over never changes again: keep it for hours.
        val over = month < LocalDate.now().format(ym)
        boards[key] = Board(now, if (live) 25_000L else if (over) 12 * 3600_000L else 15 * 60_000L, list)
        return list
    }

    /**
     * One month of every competition in the [catalog], as it arrives: [onPart] gets the matches found so far after each competition
     * answers (a few at a time, so the page fills up quickly and a slow competition never blocks the others). A month that is over
     * is kept for hours, the current one for a minute while a match is on.
     */
    suspend fun fetchMonthAll(month: String, onPart: (List<LiveMatch>) -> Unit) = coroutineScope {
        val gate = kotlinx.coroutines.sync.Semaphore(6)
        val found = java.util.concurrent.CopyOnWriteArrayList<LiveMatch>()
        catalog.map { t -> async {
            gate.withPermit {
                val l = league(t.slug) ?: return@withPermit
                val part = runCatching { board(l, month) }.getOrDefault(emptyList())
                if (part.isNotEmpty()) { found.addAll(part); onPart(found.distinctBy { it.id }.sortedBy { it.startMs }) }
            }
        } }.forEach { it.await() }
    }

    /** Every match of the months that hold the next [days] days, for [leagueList]. */
    suspend fun fetchMonths(days: Int, leagueList: List<LeagueInfo>): List<LiveMatch> = coroutineScope {
        val today = LocalDate.now()
        val months = listOf(today.minusDays(1), today.plusDays(days.toLong())).map { it.format(ym) }.distinct()
        // Weak TV boxes choke if every league's board is fetched and parsed at once; let only a couple run
        // together. Capable devices fetch them all in parallel, so they stay fast.
        val gate = kotlinx.coroutines.sync.Semaphore(if (lowRam) 2 else 32)
        val tasks = leagueList.flatMap { l -> months.map { m -> async { gate.withPermit { runCatching { board(l, m) } } } } }
        val results = tasks.map { it.await() }
        // Every request failing means the feed itself is unreachable: say so instead of showing "no matches".
        if (results.isNotEmpty() && results.all { it.isFailure }) throw (results.first().exceptionOrNull() ?: java.io.IOException("scores"))
        results.mapNotNull { it.getOrNull() }.flatten().distinctBy { it.id }.sortedBy { it.startMs }
    }

    private fun parseEvents(events: JSONArray?, l: LeagueInfo): List<LiveMatch> {
        if (events == null) return emptyList()
        return buildList {
            for (i in 0 until events.length()) {
                val e = events.optJSONObject(i) ?: continue
                val c = e.optJSONArray("competitions")?.optJSONObject(0) ?: continue
                val teams = c.optJSONArray("competitors") ?: continue
                var home: JSONObject? = null
                var away: JSONObject? = null
                for (t in 0 until teams.length()) {
                    val team = teams.getJSONObject(t)
                    if (team.optString("homeAway") == "home") home = team else away = team
                }
                if (home == null || away == null) continue
                val ht = home.optJSONObject("team")
                val at = away.optJSONObject("team")
                // A team's schedule keeps the status and the scores in other places than the scoreboard does.
                val st = e.optJSONObject("status") ?: c.optJSONObject("status")
                val names = mutableListOf<String>()
                c.optJSONArray("broadcasts")?.let { b -> for (j in 0 until b.length()) b.getJSONObject(j).optJSONArray("names")?.let { n -> for (k in 0 until n.length()) names += n.getString(k) } }
                val goals = mutableListOf<GoalEvent>()
                c.optJSONArray("details")?.let { d ->
                    for (g in 0 until d.length()) {
                        val x = d.optJSONObject(g) ?: continue
                        if (!x.optBoolean("scoringPlay") || x.optBoolean("shootout")) continue
                        val who = x.optJSONArray("athletesInvolved")?.optJSONObject(0)
                        goals += GoalEvent(
                            x.optJSONObject("team")?.optString("id").orEmpty(),
                            who?.optString("shortName")?.ifBlank { null } ?: who?.optString("displayName").orEmpty(),
                            x.optJSONObject("clock")?.optString("displayValue").orEmpty(), x.optBoolean("penaltyKick"), x.optBoolean("ownGoal"),
                        )
                    }
                }
                add(LiveMatch(
                    id = e.optString("id"), league = KulliqNames.competitions[l.slug]?.first ?: l.name, leagueSlug = l.slug,
                    homeId = ht?.optString("id").orEmpty(), awayId = at?.optString("id").orEmpty(),
                    home = ArabicNames.of(ht?.optString("shortDisplayName").orEmpty().ifBlank { ht?.optString("displayName").orEmpty() }, ht?.optString("id")),
                    away = ArabicNames.of(at?.optString("shortDisplayName").orEmpty().ifBlank { at?.optString("displayName").orEmpty() }, at?.optString("id")),
                    homeLogo = logoOf(ht), awayLogo = logoOf(at),
                    homeScore = scoreOf(home), awayScore = scoreOf(away),
                    state = st?.optJSONObject("type")?.optString("state").orEmpty().ifBlank { "pre" },
                    clock = st?.optString("displayClock").orEmpty(),
                    startMs = runCatching { Instant.parse(e.optString("date").let { if (it.length == 17) it.dropLast(1) + ":00Z" else it }).toEpochMilli() }.getOrDefault(0L),
                    broadcasts = names.distinct(), goals = goals,
                    homeEn = ht?.optString("displayName").orEmpty(), awayEn = at?.optString("displayName").orEmpty(),
                    // The match summary often gives only the shown minute ("57'", "45'+2'"): read the clock from it then.
                    clockSec = (st?.optDouble("clock", 0.0) ?: 0.0).takeIf { it > 0 }
                        ?: Regex("\\d+").findAll(st?.optString("displayClock").orEmpty()).map { it.value.toInt() }.toList()
                            .takeIf { it.isNotEmpty() }?.let { n -> (n.sum() * 60).toDouble() } ?: 0.0,
                    statusName = st?.optJSONObject("type")?.optString("name").orEmpty(),
                ))
            }
        }
    }

    private fun logoOf(t: JSONObject?): String? =
        t?.optString("logo")?.ifBlank { null } ?: t?.optJSONArray("logos")?.optJSONObject(0)?.optString("href")?.ifBlank { null }

    /** The score is text on the scoreboard and an object ({"value", "displayValue"}) in a team's schedule. */
    private fun scoreOf(o: JSONObject): String = when (val v = o.opt("score")) {
        null -> "0"
        is JSONObject -> v.optString("displayValue", v.optString("value", "0"))
        else -> v.toString()
    }

    /** The domestic leagues: their clubs are the ones to choose from (a club also plays in the continental cups). */
    fun isDomestic(slug: String) = !slug.startsWith("uefa.") && !slug.startsWith("afc.")

    private val teamCache = ConcurrentHashMap<String, List<TeamInfo>>()

    /** Every team of a league (for choosing favourites and for club colours). */
    suspend fun teams(slug: String): List<TeamInfo> {
        teamCache[slug]?.let { return it }
        val arr = get("$BASE/$slug/teams?limit=100")?.optJSONArray("sports")?.optJSONObject(0)?.optJSONArray("leagues")?.optJSONObject(0)?.optJSONArray("teams")
            ?: return emptyList()
        val out = buildList {
            for (i in 0 until arr.length()) {
                val t = arr.optJSONObject(i)?.optJSONObject("team") ?: continue
                add(TeamInfo(
                    id = t.optString("id"),
                    name = ArabicNames.of(t.optString("shortDisplayName").ifBlank { t.optString("displayName") }, t.optString("id")),
                    logo = t.optJSONArray("logos")?.optJSONObject(0)?.optString("href")?.ifBlank { null } ?: t.optString("logo").ifBlank { null },
                    colorHex = t.optString("color").ifBlank { null }?.let { "#$it" },
                    leagueSlug = slug,
                ))
            }
        }
        if (out.isNotEmpty()) teamCache[slug] = out
        return out
    }

    /** The domestic league of a club (a cup's page lists the club under the cup, but its table and squad are in its league). */
    suspend fun homeSlug(teamId: String, hint: String): String {
        if (isDomestic(hint)) return hint
        for (l in leagues.filter { isDomestic(it.slug) }) if (runCatching { teams(l.slug) }.getOrDefault(emptyList()).any { it.id == teamId }) return l.slug
        return hint
    }

    /** The league table. */
    suspend fun standings(slug: String): List<StandingRow> {
        val entries = get("https://site.api.espn.com/apis/v2/sports/soccer/$slug/standings")
            ?.optJSONArray("children")?.optJSONObject(0)?.optJSONObject("standings")?.optJSONArray("entries") ?: return emptyList()
        return buildList {
            for (i in 0 until entries.length()) {
                val e = entries.optJSONObject(i) ?: continue
                val team = e.optJSONObject("team") ?: continue
                val stats = HashMap<String, Double>()
                e.optJSONArray("stats")?.let { s -> for (k in 0 until s.length()) s.optJSONObject(k)?.let { stats[it.optString("name")] = it.optDouble("value", 0.0) } }
                add(StandingRow(
                    pos = (stats["rank"] ?: (i + 1).toDouble()).toInt(), teamId = team.optString("id"),
                    team = ArabicNames.of(team.optString("shortDisplayName").ifBlank { team.optString("displayName") }, team.optString("id")),
                    logo = team.optJSONArray("logos")?.optJSONObject(0)?.optString("href")?.ifBlank { null },
                    played = (stats["gamesPlayed"] ?: 0.0).toInt(), won = (stats["wins"] ?: 0.0).toInt(),
                    drawn = (stats["ties"] ?: 0.0).toInt(), lost = (stats["losses"] ?: 0.0).toInt(),
                    diff = (stats["pointDifferential"] ?: 0.0).toInt(), points = (stats["points"] ?: 0.0).toInt(),
                    goalsFor = (stats["pointsFor"] ?: 0.0).toInt(), goalsAgainst = (stats["pointsAgainst"] ?: 0.0).toInt(),
                ))
            }
        }.sortedBy { it.pos }
    }

    /** A team's matches: the finished ones from its schedule, and the coming one(s) from its page ("nextEvent"). */
    suspend fun teamMatches(slug: String, teamId: String): List<LiveMatch> {
        val l = league(slug) ?: return emptyList()
        // "all": the club's matches in every competition (the cups, Asia, Europe), each under its own competition.
        val pastAll = runCatching { get("$BASE/all/teams/$teamId/schedule")?.optJSONArray("events") }.getOrNull()
        val nextAll = runCatching { get("$BASE/all/teams/$teamId")?.optJSONObject("team")?.optJSONArray("nextEvent") }.getOrNull()
        val past = pastAll?.takeIf { it.length() > 0 } ?: runCatching { get("$BASE/$slug/teams/$teamId/schedule")?.optJSONArray("events") }.getOrNull()
        val next = nextAll?.takeIf { it.length() > 0 } ?: runCatching { get("$BASE/$slug/teams/$teamId")?.optJSONObject("team")?.optJSONArray("nextEvent") }.getOrNull()
        fun each(a: JSONArray?): List<LiveMatch> = if (a == null) emptyList() else (0 until a.length()).flatMap { i ->
            val e = a.optJSONObject(i) ?: return@flatMap emptyList<LiveMatch>()
            val ls = e.optJSONObject("league")?.optString("slug").orEmpty()
            val el = if (ls.isBlank() || ls == l.slug) l else league(ls) ?: LeagueInfo(ls, e.optJSONObject("league")?.optString("name").orEmpty().ifBlank { ls }, emptyList())
            parseEvents(JSONArray().put(e), el)
        }
        return (each(past) + each(next)).distinctBy { it.id }.sortedBy { it.startMs }
    }

    private val STAT_LABELS = listOf(
        "possessionPct" to "الاستحواذ %", "totalShots" to "التسديدات", "shotsOnTarget" to "على المرمى", "blockedShots" to "تسديدات محجوبة",
        "wonCorners" to "الركنيات", "foulsCommitted" to "الأخطاء", "offsides" to "التسلل", "yellowCards" to "البطاقات الصفراء",
        "redCards" to "البطاقات الحمراء", "saves" to "التصديات", "accuratePasses" to "التمريرات الدقيقة", "totalPasses" to "التمريرات",
        "totalTackles" to "الالتحامات", "effectiveTackles" to "التحامات ناجحة", "totalClearance" to "إبعادات",
    )
    private val EVENT_KINDS = mapOf(
        "Goal" to "هدف", "Own Goal" to "هدف عكسي", "Penalty - Scored" to "ركلة جزاء (هدف)", "Penalty - Missed" to "ركلة جزاء ضائعة", "Penalty - Saved" to "ركلة جزاء مصدّة",
        "Yellow Card" to "بطاقة صفراء", "Red Card" to "بطاقة حمراء", "Substitution" to "تبديل", "Goal - Header" to "هدف برأسية", "Goal - Free-kick" to "هدف من ركلة حرة",
    )
    private val detailCache = ConcurrentHashMap<String, Pair<Long, MatchDetails>>()

    /** One match by its ESPN id (when it is not in a loaded list): read from the match's own summary. */
    suspend fun matchById(slug: String, id: String): LiveMatch? {
        if (slug == ExtraMatches.SLUG) return ExtraMatches.current(id)
        val l = league(slug) ?: return null
        val h = get("$BASE/$slug/summary?event=$id")?.optJSONObject("header") ?: return null
        val comp = h.optJSONArray("competitions")?.optJSONObject(0) ?: return null
        val ev = JSONObject().put("id", id).put("date", comp.optString("date")).put("status", comp.optJSONObject("status") ?: JSONObject())
            .put("competitions", h.optJSONArray("competitions"))
        return parseEvents(JSONArray().put(ev), l).firstOrNull()
    }

    fun forgetDetails(slug: String, eventId: String) { detailCache.remove("$slug|$eventId") }

    /** The match page's data: statistics, timeline, line-ups, form and head-to-head (ESPN's "summary"). */
    suspend fun details(slug: String, eventId: String, homeId: String, finished: Boolean): MatchDetails? {
        val key = "$slug|$eventId"
        detailCache[key]?.let { (at, d) -> if (System.currentTimeMillis() - at < (if (finished) 30 * 60_000L else 45_000L)) return d }
        // A match the main feed does not have (another source, through the Watch Hub server).
        if (slug == ExtraMatches.SLUG) return ExtraMatches.details(eventId)?.also { detailCache[key] = System.currentTimeMillis() to it }
        val j = get("$BASE/$slug/summary?event=$eventId") ?: return null
        val stats = ArrayList<MatchStat>()
        val teams = j.optJSONObject("boxscore")?.optJSONArray("teams")
        if (teams != null && teams.length() >= 2) {
            fun byTeam(id: String): Map<String, String> {
                val out = HashMap<String, String>()
                for (i in 0 until teams.length()) {
                    val t = teams.getJSONObject(i)
                    if (t.optJSONObject("team")?.optString("id") != id) continue
                    t.optJSONArray("statistics")?.let { a -> for (k in 0 until a.length()) a.getJSONObject(k).let { out[it.optString("name")] = it.optString("displayValue") } }
                }
                return out
            }
            val ids = (0 until teams.length()).map { teams.getJSONObject(it).optJSONObject("team")?.optString("id").orEmpty() }
            val hid = ids.firstOrNull { it == homeId } ?: ids[0]
            val aid = ids.firstOrNull { it != hid } ?: ids[1]
            val h = byTeam(hid); val a = byTeam(aid)
            for ((k, label) in STAT_LABELS) {
                val hv = h[k]; val av = a[k]
                if (hv == null && av == null) continue
                val hn = hv?.toFloatOrNull() ?: 0f; val an = av?.toFloatOrNull() ?: 0f
                val share = if (hn + an <= 0f) 0.5f else hn / (hn + an)
                val suffix = if (k == "possessionPct") "%" else ""
                stats += MatchStat(label, (hv ?: "0") + suffix, (av ?: "0") + suffix, share)
            }
        }
        val events = ArrayList<TimelineEvent>()
        j.optJSONArray("keyEvents")?.let { a ->
            for (i in 0 until a.length()) {
                val e = a.getJSONObject(i)
                val kind = EVENT_KINDS[e.optJSONObject("type")?.optString("text").orEmpty()] ?: continue
                val ps = e.optJSONArray("participants")
                fun nm(n: Int) = ps?.optJSONObject(n)?.optJSONObject("athlete")?.optString("displayName")?.ifBlank { null }
                events += TimelineEvent(e.optJSONObject("clock")?.optString("displayValue").orEmpty(), kind, e.optJSONObject("team")?.optString("id").orEmpty(), nm(0).orEmpty(), nm(1))
            }
        }
        val lineups = ArrayList<Lineup>()
        j.optJSONArray("rosters")?.let { a ->
            for (i in 0 until a.length()) {
                val r = a.getJSONObject(i)
                val players = ArrayList<LineupPlayer>()
                r.optJSONArray("roster")?.let { ps -> for (k in 0 until ps.length()) {
                    val p = ps.getJSONObject(k)
                    players += LineupPlayer(p.optString("jersey"), p.optJSONObject("athlete")?.optString("shortName")?.ifBlank { null } ?: p.optJSONObject("athlete")?.optString("displayName").orEmpty(),
                        p.optJSONObject("position")?.optString("abbreviation").orEmpty(), p.optBoolean("starter"))
                } }
                val t = r.optJSONObject("team")
                lineups += Lineup(t?.optString("id").orEmpty(), ArabicNames.of(t?.optString("shortDisplayName").orEmpty().ifBlank { t?.optString("displayName").orEmpty() }, t?.optString("id")), r.optString("formation"), players)
            }
        }
        val form = HashMap<String, List<String>>()
        j.optJSONArray("lastFiveGames")?.let { a ->
            for (i in 0 until a.length()) {
                val t = a.getJSONObject(i)
                val id = t.optJSONObject("team")?.optString("id").orEmpty()
                val ev = t.optJSONArray("events") ?: continue
                form[id] = (0 until ev.length()).map { k ->
                    val g = ev.getJSONObject(k)
                    val opp = g.optJSONObject("opponent")
                    g.optString("gameResult") + " " + ArabicNames.of(opp?.optString("shortDisplayName").orEmpty().ifBlank { opp?.optString("displayName").orEmpty() }, opp?.optString("id")) + " " + g.optString("score")
                }
            }
        }
        var h2hSummary: String? = null
        val h2h = ArrayList<String>()
        j.optJSONArray("seasonseries")?.optJSONObject(0)?.let { ss ->
            h2hSummary = ss.optString("summary").ifBlank { null }
            ss.optJSONArray("events")?.let { ev ->
                for (i in 0 until ev.length()) {
                    val g = ev.getJSONObject(i)
                    val cs = g.optJSONArray("competitors") ?: continue
                    val line = (0 until cs.length()).map { k -> cs.getJSONObject(k) }.sortedBy { if (it.optString("homeAway") == "home") 0 else 1 }
                        .joinToString(" - ") { c -> ArabicNames.of(c.optJSONObject("team")?.optString("shortDisplayName").orEmpty().ifBlank { c.optJSONObject("team")?.optString("displayName").orEmpty() }, c.optJSONObject("team")?.optString("id")) + " " + c.optString("score") }
                    h2h += g.optString("date").take(10) + " · " + line
                }
            }
        }
        val gi = j.optJSONObject("gameInfo")
        val videos = ArrayList<MatchVideo>()
        // The two clubs' names, so a summary headline is told from an interview or news.
        val clubNames = (0 until (teams?.length() ?: 0)).flatMap { i ->
            val t = teams?.optJSONObject(i)?.optJSONObject("team") ?: return@flatMap emptyList<String>()
            listOf(t.optString("displayName"), t.optString("shortDisplayName"), t.optString("name"), t.optString("location")).filter { it.isNotBlank() }
        }
        fun readVideos(src0: JSONObject, latin: Boolean) {
            src0.optJSONArray("videos")?.let { a ->
                for (i in 0 until a.length()) {
                    val v = a.optJSONObject(i) ?: continue
                    val src = v.optJSONObject("links")?.optJSONObject("source")
                    val mp4 = src?.optJSONObject("HD")?.optString("href")?.ifBlank { null } ?: src?.optString("href")?.ifBlank { null }
                    val hls = src?.optJSONObject("HLS")?.optString("href")?.ifBlank { null }
                    val urls = listOfNotNull(mp4, hls).filter { !it.contains("/auth/") }
                    if (urls.isEmpty()) continue
                    val title = v.optString("headline")
                    val at = runCatching { java.time.Instant.parse(v.optString("originalPublishDate")).toEpochMilli() }.getOrNull()
                    // The same clip can come in two languages' feeds with the same file: keep one.
                    if (videos.any { it.urls.first() == urls.first() || (at != null && it.at == at && it.title == title) }) continue
                    videos += MatchVideo(title, v.optString("thumbnail").ifBlank { null }, urls, v.optInt("duration"), at = at, kind = ClipKind.classify(title, v.optInt("duration"), latin, clubNames))
                }
            }
        }
        readVideos(j, false)
        // ESPN's English feed has no goal clips for some leagues (the Premier League: only studio talk), because of where it
        // holds the rights; ESPN Latin America (Spanish) and Brazil (Portuguese) do. BOTH are read and merged: each feed
        // carries a different set of the match's clips (stopping at the first that had any left goals out).
        val goals = events.count { it.kind.startsWith("هدف") || it.kind.startsWith("ركلة جزاء (هدف") }
        if (goals > 0) {
            for (region in listOf("lang=es&region=mx", "lang=pt&region=br")) {
                get("$BASE/$slug/summary?event=$eventId&$region")?.let { readVideos(it, true) }
            }
        }
        // Last known good: what an earlier look found stays even when this one found less (or nothing).
        val storedVideos = MatchVideoStore.update("$slug|$eventId", videos)
        videos.clear(); videos.addAll(storedVideos)
        val d = MatchDetails(gi?.optJSONObject("venue")?.optString("fullName")?.ifBlank { null }, gi?.optInt("attendance", 0)?.takeIf { it > 0 }?.toString(), stats, events, lineups, form, h2hSummary, h2h, videos)
        detailCache[key] = System.currentTimeMillis() to d
        return d
    }

    private fun seasonYear(): Int = LocalDate.now().let { if (it.monthValue >= 7) it.year else it.year - 1 }
    private val leaderCache = ConcurrentHashMap<String, Pair<Long, List<Leader>>>()
    private val nameCache = ConcurrentHashMap<String, String>()

    /** The league's top scorers ("goalsLeaders") or top assist makers ("assistsLeaders"): player, club and number. */
    suspend fun leaders(slug: String, category: String, limit: Int = 10): List<Leader> = coroutineScope {
        val ck = "$slug|$category"
        leaderCache[ck]?.let { (at, l) -> if (System.currentTimeMillis() - at < 60 * 60_000L) return@coroutineScope l }
        val year = seasonYear()
        val base = "https://sports.core.api.espn.com/v2/sports/soccer/leagues/$slug/seasons/$year"
        val cat = get("$base/types/1/leaders")?.optJSONArray("categories")?.let { a -> (0 until a.length()).map { a.getJSONObject(it) }.firstOrNull { it.optString("name") == category } }
        val arr = cat?.optJSONArray("leaders") ?: return@coroutineScope emptyList()
        val idOf = Regex("/(?:athletes|teams)/(\\d+)")
        val picked = (0 until minOf(limit, arr.length())).map { arr.getJSONObject(it) }
        val out = picked.map { l ->
            async {
                val aid = idOf.find(l.optJSONObject("athlete")?.optString("\$ref").orEmpty())?.groupValues?.get(1).orEmpty()
                val tid = idOf.find(l.optJSONObject("team")?.optString("\$ref").orEmpty())?.groupValues?.get(1).orEmpty()
                val name = nameCache[aid] ?: runCatching { get("$base/athletes/$aid")?.let { it.optString("displayName").ifBlank { it.optString("fullName") } } }.getOrNull().orEmpty().also { if (it.isNotBlank()) nameCache[aid] = it }
                Leader(name, tid, l.optDouble("value", 0.0).toInt())
            }
        }.map { it.await() }.filter { it.player.isNotBlank() }
        if (out.isNotEmpty()) leaderCache[ck] = System.currentTimeMillis() to out
        out
    }

    private val rosterCache = ConcurrentHashMap<String, List<Player>>()

    /** A club's players (ESPN's roster), for the squad by position. */
    suspend fun roster(slug: String, teamId: String): List<Player> {
        rosterCache["$slug|$teamId"]?.let { return it }
        val arr = get("$BASE/$slug/teams/$teamId/roster")?.optJSONArray("athletes") ?: return emptyList()
        val out = buildList {
            for (i in 0 until arr.length()) {
                val a = arr.optJSONObject(i) ?: continue
                add(Player(a.optString("id"), a.optString("displayName").ifBlank { a.optString("fullName") }, a.optString("jersey"),
                    a.optJSONObject("position")?.optString("displayName").orEmpty(), a.optString("age"), a.optString("citizenship")))
            }
        }
        if (out.isNotEmpty()) rosterCache["$slug|$teamId"] = out
        return out
    }
}

/** Arabic names for the clubs people look for most; the rest show the feed's name. */
object ArabicNames {
    private val map = mapOf(
        "alhilal" to "الهلال", "alnassr" to "النصر", "alittihad" to "الاتحاد", "alahli" to "الأهلي", "alahlisaudi" to "الأهلي",
        "alshabab" to "الشباب", "alfateh" to "الفتح", "altaawoun" to "التعاون", "alraed" to "الرائد", "alkhaleej" to "الخليج",
        "alhazem" to "الحزم", "damac" to "ضمك", "alqadsiah" to "القادسية", "alfayha" to "الفيحاء", "alokhdood" to "الأخدود",
        "alriyadh" to "الرياض", "abha" to "أبها", "aldiriyah" to "الدرعية", "alfaisaly" to "الفيصلي", "neomsc" to "نيوم", "alkholood" to "الخلود", "alettifaq" to "الاتفاق", "alettifaqfc" to "الاتفاق", "neom" to "نيوم",
        "realmadrid" to "ريال مدريد", "barcelona" to "برشلونة", "atleticomadrid" to "أتلتيكو مدريد", "sevilla" to "إشبيلية",
        "valencia" to "فالنسيا", "villarreal" to "فياريال", "athleticclub" to "أتلتيك بلباو", "realsociedad" to "ريال سوسيداد",
        "realbetis" to "ريال بيتيس", "alaves" to "ألافيس", "girona" to "جيرونا",
        "manchestercity" to "مانشستر سيتي", "manchesterunited" to "مانشستر يونايتد", "liverpool" to "ليفربول", "arsenal" to "أرسنال",
        "chelsea" to "تشيلسي", "tottenhamhotspur" to "توتنهام", "tottenham" to "توتنهام", "newcastleunited" to "نيوكاسل",
        "astonvilla" to "أستون فيلا", "brighton" to "برايتون", "westhamunited" to "وست هام", "brentford" to "برينتفورد",
        "everton" to "إيفرتون", "fulham" to "فولهام", "crystalpalace" to "كريستال بالاس", "wolverhamptonwanderers" to "وولفرهامبتون",
        "bayernmunich" to "بايرن ميونخ", "bayernmünchen" to "بايرن ميونخ", "borussiadortmund" to "دورتموند", "bayerleverkusen" to "ليفركوزن",
        "rbleipzig" to "لايبزيغ", "hamburgsv" to "هامبورغ", "hamburger" to "هامبورغ",
        "parissaintgermain" to "باريس سان جيرمان", "psg" to "باريس سان جيرمان", "marseille" to "مارسيليا", "lyon" to "ليون",
        "monaco" to "موناكو", "lille" to "ليل", "lorient" to "لوريان",
        "juventus" to "يوفنتوس", "intermilan" to "إنتر ميلان", "internazionale" to "إنتر ميلان", "inter" to "إنتر ميلان",
        "acmilan" to "ميلان", "milan" to "ميلان", "napoli" to "نابولي", "roma" to "روما", "lazio" to "لاتسيو", "atalanta" to "أتالانتا",
        "benfica" to "بنفيكا", "porto" to "بورتو", "ajax" to "أياكس", "celtic" to "سلتيك",
        // national teams
        "saudiarabia" to "السعودية", "qatar" to "قطر", "unitedarabemirates" to "الإمارات", "uae" to "الإمارات", "kuwait" to "الكويت",
        "bahrain" to "البحرين", "oman" to "عُمان", "iraq" to "العراق", "jordan" to "الأردن", "egypt" to "مصر", "morocco" to "المغرب",
        "algeria" to "الجزائر", "tunisia" to "تونس", "syria" to "سوريا", "lebanon" to "لبنان", "palestine" to "فلسطين", "yemen" to "اليمن",
        "libya" to "ليبيا", "sudan" to "السودان", "mauritania" to "موريتانيا", "comoros" to "جزر القمر", "djibouti" to "جيبوتي", "somalia" to "الصومال",
        "japan" to "اليابان", "southkorea" to "كوريا الجنوبية", "korearepublic" to "كوريا الجنوبية", "northkorea" to "كوريا الشمالية", "iran" to "إيران",
        "australia" to "أستراليا", "china" to "الصين", "chinapr" to "الصين", "uzbekistan" to "أوزبكستان", "india" to "الهند", "thailand" to "تايلاند",
        "argentina" to "الأرجنتين", "brazil" to "البرازيل", "france" to "فرنسا", "germany" to "ألمانيا", "spain" to "إسبانيا", "england" to "إنجلترا",
        "italy" to "إيطاليا", "portugal" to "البرتغال", "netherlands" to "هولندا", "belgium" to "بلجيكا", "croatia" to "كرواتيا", "switzerland" to "سويسرا",
        "denmark" to "الدنمارك", "poland" to "بولندا", "turkey" to "تركيا", "türkiye" to "تركيا", "turkiye" to "تركيا", "scotland" to "اسكتلندا", "wales" to "ويلز",
        "unitedstates" to "أمريكا", "usa" to "أمريكا", "mexico" to "المكسيك", "canada" to "كندا", "uruguay" to "الأوروغواي", "colombia" to "كولومبيا",
        "chile" to "تشيلي", "ecuador" to "الإكوادور", "peru" to "بيرو", "paraguay" to "باراغواي", "senegal" to "السنغال", "nigeria" to "نيجيريا",
        "cameroon" to "الكاميرون", "ghana" to "غانا", "ivorycoast" to "كوت ديفوار", "cotedivoire" to "كوت ديفوار", "southafrica" to "جنوب أفريقيا", "mali" to "مالي",
    )

    fun of(name: String, id: String? = null): String {
        if (name.isBlank()) return name
        if (!id.isNullOrBlank()) KulliqNames.teams[id]?.let { return it }
        val key = name.lowercase().replace(Regex("[^\\p{L}\\p{Nd}]+"), "").removeSuffix("fc").removeSuffix("cf")
        return map[key] ?: map[name.lowercase().replace(Regex("[^\\p{L}\\p{Nd}]+"), "")] ?: name
    }
}
