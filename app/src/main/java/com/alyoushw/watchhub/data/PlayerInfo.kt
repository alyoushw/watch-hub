package com.alyoushw.watchhub.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Players: their photo (FotMob's picture, by the FotMob id the open feed uses), their Arabic name (Wikidata's Arabic label
 * of the footballer with that name), and their page (ESPN: age, nationality, position, career, transfers; Tifo: this
 * season's numbers). Any player name in the app can open the page: [show].
 */
object PlayerInfo {
    data class Ref(val name: String, val fotmob: Long? = null, val espn: String? = null, val slug: String? = null)

    /** The player page to show (one page for the whole app, drawn on top of everything). */
    val open = MutableStateFlow<Ref?>(null)
    fun show(r: Ref) { open.value = r }

    /** A club's (or a national team's) page to open from the player page: league slug, ESPN id, name, crest. */
    data class ClubTarget(val slug: String, val id: String, val name: String, val logo: String?)
    val openClub = MutableStateFlow<ClubTarget?>(null)
    /** The player page a club page was opened from (Back on the club returns to it). */
    @Volatile var back: Ref? = null

    /** The national team's page target, from the country's English name (ESPN's international teams). */
    suspend fun nationalTeam(countryEn: String, arabic: String?): ClubTarget? {
        for (lg in listOf("fifa.world", "fifa.friendly")) {
            val t = json("https://site.api.espn.com/apis/site/v2/sports/soccer/$lg/teams?limit=300")
                ?.optJSONArray("sports")?.optJSONObject(0)?.optJSONArray("leagues")?.optJSONObject(0)?.optJSONArray("teams") ?: continue
            for (i in 0 until t.length()) {
                val x = t.optJSONObject(i)?.optJSONObject("team") ?: continue
                if (x.optString("displayName").equals(countryEn, true) || x.optString("location").equals(countryEn, true))
                    return ClubTarget(lg, x.optString("id"), arabic ?: x.optString("displayName"), x.optJSONArray("logos")?.optJSONObject(0)?.optString("href"))
            }
        }
        return null
    }

    fun photo(fotmob: Long?): String? = fotmob?.takeIf { it > 0 }?.let { "https://images.fotmob.com/image_resources/playerimages/$it.png" }

    private val http = OkHttpClient.Builder().callTimeout(20, TimeUnit.SECONDS).build()
    private suspend fun json(url: String): JSONObject? = withContext(Dispatchers.IO) {
        runCatching {
            http.newCall(Request.Builder().url(url).header("User-Agent", "WatchHub/1.0 (personal app)").build()).execute().use { r ->
                if (!r.isSuccessful) null else r.body?.string()?.let { JSONObject(it) }
            }
        }.getOrNull()
    }

    fun key(name: String): String = java.text.Normalizer.normalize(name, java.text.Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "")
        .lowercase().replace(Regex("[^a-z ]"), " ").replace(Regex("\\s+"), " ").trim()

    // ---- FotMob ids by name, from the league's player list in the open feed (one file per league, kept for the session).
    private val byLeague = ConcurrentHashMap<String, Map<String, Long>>()
    suspend fun fotmobId(name: String, slug: String?): Long? {
        val comp = slug?.let { TifoApi.compOf[it] } ?: return null
        val idx = byLeague[slug] ?: run {
            val j = TifoApi.file("comp/$comp/players.json", 6 * 3600_000L)?.optJSONObject("players") ?: return null
            val m = HashMap<String, Long>()
            j.keys().forEach { id -> j.optJSONObject(id)?.optString("name")?.let { n -> id.toLongOrNull()?.let { m[key(n)] = it } } }
            m.also { byLeague[slug] = it }
        }
        val k = key(name)
        idx[k]?.let { return it }
        // «E. Haaland» / «Haaland»: the same surname and first letter.
        val parts = k.split(' '); val last = parts.lastOrNull() ?: return null
        return idx.entries.firstOrNull { (n, _) -> n.split(' ').let { p -> p.last() == last && (parts.size == 1 || p.first().firstOrNull() == parts.first().firstOrNull()) } }?.value
    }

    // ---- Arabic names (Wikidata), remembered on the device.
    private val arabic = ConcurrentHashMap<String, String>()   // key -> Arabic ("" = none found)
    private val gate = Semaphore(2)
    private var prefs: android.content.SharedPreferences? = null
    fun init(c: Context) { if (prefs == null) prefs = c.getSharedPreferences("player_ar", Context.MODE_PRIVATE) }
    private val images = ConcurrentHashMap<String, String>()
    /** The player's wide photo (Wikimedia Commons, through Wikidata), once his name was looked up. */
    fun wideImage(name: String): String? {
        val k = key(name)
        val f = images[k] ?: prefs?.getString("$k#img", null)?.also { images[k] = it } ?: return null
        return "https://commons.wikimedia.org/wiki/Special:FilePath/" + URLEncoder.encode(f.replace(' ', '_'), "UTF-8").replace("+", "_") + "?width=900"
    }
    fun arabicCached(name: String): String? = arabic[key(name)] ?: prefs?.getString(key(name), null)?.also { arabic[key(name)] = it }

    suspend fun arabicName(name: String, needImage: Boolean = false): String? {
        val k = key(name); if (k.length < 3) return null
        arabicCached(name)?.let {
            // Found before (with its photo, or no photo asked): use it. Not found before: look once more when his page
            // opens (an earlier lookup may have failed on the network).
            val again = needImage && prefs?.contains("$k#tried") != true && (it.isBlank() || wideImage(name) == null)
            if (!again) return it.ifBlank { null }
            arabic.remove(k); prefs?.edit()?.putBoolean("$k#tried", true)?.apply()
        }
        val found = gate.withPermit {
            arabic[k]?.let { return@withPermit it }
            suspend fun search(q: String) = json("https://www.wikidata.org/w/api.php?action=wbsearchentities&format=json&language=en&type=item&limit=5&search=" + URLEncoder.encode(q, "UTF-8"))
            fun idsOf(j: JSONObject?) = j?.optJSONArray("search")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it)?.optString("id") } }.orEmpty()
            // As written («Rúben Neves»), then without accents («Ruben Neves»).
            var s = search(name)
            var ids = idsOf(s)
            if (ids.isEmpty() && k != name.lowercase()) { s = search(k); ids = idsOf(s) }
            if (ids.isEmpty()) return@withPermit if (s != null) "" else null
            val e = json("https://www.wikidata.org/w/api.php?action=wbgetentities&format=json&props=labels%7Cclaims&languages=ar&ids=" + ids.joinToString("%7C"))?.optJSONObject("entities")
                ?: return@withPermit null
            // The first of them that is a footballer (occupation: association football player).
            ids.firstNotNullOfOrNull { id ->
                val ent = e.optJSONObject(id) ?: return@firstNotNullOfOrNull null
                val jobs = ent.optJSONObject("claims")?.optJSONArray("P106")
                val footballer = jobs != null && (0 until jobs.length()).any { i ->
                    jobs.optJSONObject(i)?.optJSONObject("mainsnak")?.optJSONObject("datavalue")?.optJSONObject("value")?.optString("id") == "Q937857"
                }
                if (!footballer) return@firstNotNullOfOrNull null
                // His picture on Wikimedia Commons (P18), often from a match: the wide photo on his page.
                ent.optJSONObject("claims")?.optJSONArray("P18")?.optJSONObject(0)?.optJSONObject("mainsnak")?.optJSONObject("datavalue")?.optString("value")
                    ?.takeIf { it.isNotBlank() }?.let { f -> images[k] = f; prefs?.edit()?.putString("$k#img", f)?.apply() }
                ent.optJSONObject("labels")?.optJSONObject("ar")?.optString("value")?.takeIf { it.isNotBlank() } ?: ""
            } ?: ""
        } ?: return null
        arabic[k] = found; prefs?.edit()?.putString(k, found)?.apply()
        return found.ifBlank { null }
    }

    // ---- The page.
    data class Club(val name: String, val logo: String?, val seasons: String)
    data class Move(val date: String, val from: String, val fromLogo: String?, val to: String, val toLogo: String?, val fee: String)
    data class Profile(
        val name: String, val arabic: String?, val photo: String?, val wide: String?, val age: String?, val born: String?, val country: String?, val flag: String?,
        val position: String?, val number: String?, val height: String?, val weight: String?, val team: String?, val teamLogo: String?,
        val club: ClubTarget?, val countryEn: String?,
        val career: List<Club>, val moves: List<Move>, val season: List<Pair<String, String>>,
    )

    private val espnIds = ConcurrentHashMap<String, String>()
    suspend fun espnId(name: String): String? {
        espnIds[key(name)]?.let { return it.ifBlank { null } }
        val s = json("https://site.web.api.espn.com/apis/search/v2?limit=5&type=player&query=" + URLEncoder.encode(name, "UTF-8")) ?: return null
        var id = ""
        s.optJSONArray("results")?.let { r ->
            for (i in 0 until r.length()) {
                val cs = r.optJSONObject(i)?.optJSONArray("contents") ?: continue
                for (k in 0 until cs.length()) {
                    val c = cs.optJSONObject(k) ?: continue
                    if (c.optString("sport") == "soccer" && id.isBlank()) id = c.optString("uid").substringAfter("~a:", "")
                }
            }
        }
        espnIds[key(name)] = id
        return id.ifBlank { null }
    }

    private val ar = Locale.forLanguageTag("ar")
    /** «Norway» / «nor» -> «النرويج». */
    private fun countryAr(english: String?, iso3: String?): String? {
        if (iso3 != null) Locale.getISOCountries().firstOrNull { runCatching { Locale("", it).getISO3Country().equals(iso3, true) }.getOrDefault(false) }
            ?.let { return Locale("", it).getDisplayCountry(ar) }
        val e = english?.trim().orEmpty(); if (e.isBlank()) return null
        when (e.lowercase()) { "england" -> return "إنجلترا"; "scotland" -> return "اسكتلندا"; "wales" -> return "ويلز"; "northern ireland" -> return "أيرلندا الشمالية" }
        return Locale.getISOCountries().firstOrNull { Locale("", it).getDisplayCountry(Locale.ENGLISH).equals(e, true) }?.let { Locale("", it).getDisplayCountry(ar) } ?: e
    }
    fun positionAr(p: String?): String? = when (p?.lowercase()?.trim()) {
        null, "" -> null
        "goalkeeper", "g", "gk" -> "حارس مرمى"; "defender", "d", "df", "cb", "lb", "rb" -> "مدافع"
        "midfielder", "m", "mf", "cm", "dm", "am", "lm", "rm" -> "لاعب وسط"; "forward", "f", "fw", "st", "lw", "rw", "cf" -> "مهاجم"
        else -> p
    }
    private fun feeAr(s: String): String = when {
        s.isBlank() -> ""
        s.contains("undisclosed", true) -> "قيمة غير معلنة"
        s.contains("free", true) -> "انتقال حر"
        s.contains("loan", true) -> "إعارة"
        else -> s
    }
    private fun teamAr(name: String, id: String?): String = runCatching { ArabicNames.of(name, id) }.getOrDefault(name)

    suspend fun profile(r: Ref): Profile {
        val id = r.espn ?: espnId(r.name)
        val fm = r.fotmob ?: fotmobId(r.name, r.slug)
        val athleteDoc = id?.let { json("https://site.web.api.espn.com/apis/common/v3/sports/soccer/athletes/$it") }
        val a = athleteDoc?.optJSONObject("athlete")
        val bio = id?.let { json("https://site.web.api.espn.com/apis/common/v3/sports/soccer/athletes/$it/bio") }
        val tx = id?.let { json("https://sports.core.api.espn.com/v2/sports/soccer/athletes/$it/transactions") }
        val name = a?.optString("displayName")?.ifBlank { null } ?: r.name
        val team = a?.optJSONObject("team")
        val leagueSlug = athleteDoc?.optJSONObject("league")?.optString("slug")?.ifBlank { null }
        val flag = a?.optJSONObject("flag")?.optString("href")?.ifBlank { null }
        val iso3 = flag?.substringAfterLast('/')?.substringBefore('.')
        val inches = a?.optDouble("height")?.takeIf { !it.isNaN() && it > 0 }
        val lbs = a?.optDouble("weight")?.takeIf { !it.isNaN() && it > 0 }
        val dob = a?.optString("dateOfBirth")?.takeIf { it.length >= 10 }?.let { d ->
            runCatching { java.time.LocalDate.parse(d.take(10)).format(java.time.format.DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.forLanguageTag("ar-u-nu-latn"))) }.getOrNull()
        }
        val career = bio?.optJSONArray("teamHistory")?.let { h ->
            (0 until h.length()).mapNotNull { h.optJSONObject(it) }.map { t ->
                Club(teamAr(t.optString("displayName"), t.optString("id")), t.optString("logo").ifBlank { null }, t.optString("seasons").replace("CURRENT", "الآن").replace("-", " - "))
            }
        }.orEmpty()
        // Each transfer names its clubs by reference: read them (a handful of small files).
        val teamRefs = HashMap<String, Pair<String, String?>>()
        suspend fun club(ref: String?): Pair<String, String?> {
            if (ref.isNullOrBlank()) return "—" to null
            teamRefs[ref]?.let { return it }
            val t = json(ref.replace("http://", "https://"))
            val out = if (t == null) "—" to null else teamAr(t.optString("displayName"), t.optString("id")) to t.optJSONArray("logos")?.optJSONObject(0)?.optString("href")
            teamRefs[ref] = out
            return out
        }
        val moves = tx?.optJSONArray("items")?.let { items ->
            (0 until items.length()).mapNotNull { items.optJSONObject(it) }.take(15).map { m ->
                val (f, fl) = club(m.optJSONObject("from")?.optString("\$ref"))
                val (t, tl) = club(m.optJSONObject("to")?.optString("\$ref"))
                val date = runCatching { java.time.LocalDate.parse(m.optString("date").take(10)).format(java.time.format.DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.forLanguageTag("ar-u-nu-latn"))) }.getOrDefault("")
                Move(date, f, fl, t, tl, feeAr(m.optString("displayAmount").ifBlank { m.optString("type") }))
            }.reversed()
        }.orEmpty()
        // This season in the league (the open feed): games' minutes, goals, assists, rating.
        val season = ArrayList<Pair<String, String>>()
        if (fm != null) TifoApi.file("player/$fm.json", 60 * 60_000L)?.let { p ->
            if (p.has("goals")) season += "الأهداف" to p.optInt("goals").toString()
            if (p.has("assists")) season += "الصناعة" to p.optInt("assists").toString()
            if (p.has("minutes")) season += "الدقائق" to p.optInt("minutes").toString()
            if (p.has("rating") && !p.isNull("rating")) season += "التقييم" to String.format(Locale.ENGLISH, "%.2f", p.optDouble("rating"))
        }
        return Profile(
            name = name, arabic = arabicName(name, needImage = true), photo = photo(fm), wide = wideImage(name), age = a?.optString("age")?.ifBlank { null }, born = dob,
            country = countryAr(a?.optString("citizenship"), iso3), flag = flag,
            position = positionAr(a?.optJSONObject("position")?.optString("displayName")), number = a?.optString("jersey")?.ifBlank { null },
            height = inches?.let { "${(it * 2.54).toInt()} سم" }, weight = lbs?.let { "${(it * 0.4536).toInt()} كغ" },
            team = team?.let { teamAr(it.optString("displayName"), it.optString("id")) }, teamLogo = team?.optJSONArray("logos")?.optJSONObject(0)?.optString("href"),
            club = team?.let { t ->
                val lg = leagueSlug ?: r.slug ?: return@let null
                ClubTarget(lg, t.optString("id"), teamAr(t.optString("displayName"), t.optString("id")), t.optJSONArray("logos")?.optJSONObject(0)?.optString("href"))
            },
            countryEn = a?.optString("citizenship")?.ifBlank { null },
            career = career, moves = moves, season = season,
        )
    }
}
