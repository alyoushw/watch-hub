package com.alyoushw.watchhub.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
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
    data class Ref(val name: String, val fotmob: Long? = null, val espn: String? = null, val slug: String? = null, val coach: Boolean = false)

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
    private val indexLock = kotlinx.coroutines.sync.Mutex()
    private fun loadIndex(slug: String): Map<String, Long>? = runCatching {
        val o = JSONObject(prefs?.getString("fm#$slug", null) ?: return null)
        if (System.currentTimeMillis() - o.optLong("t") > 24 * 3600_000L) return null
        val m = o.getJSONObject("m"); m.keys().asSequence().associateWith { m.getLong(it) }
    }.getOrNull()
    private fun saveIndex(slug: String, m: Map<String, Long>) {
        runCatching { prefs?.edit()?.putString("fm#$slug", JSONObject().put("t", System.currentTimeMillis()).put("m", JSONObject(m as Map<*, *>)).toString())?.apply() }
    }
    /** Warms the league's player index (so photos and pages open without waiting for it). */
    suspend fun prefetch(slug: String?) { runCatching { fotmobId("", slug) } }

    suspend fun fotmobId(name: String, slug: String?): Long? {
        val comp = slug?.let { TifoApi.compOf[it] } ?: return null
        // One build per league at a time (many photos asking together share it), kept on the device for a day.
        val idx = byLeague[slug] ?: indexLock.withLock {
            byLeague[slug] ?: run {
                loadIndex(slug)?.let { byLeague[slug] = it; return@run it }
                val j = TifoApi.file("comp/$comp/players.json", 6 * 3600_000L)?.optJSONObject("players") ?: return null
                val m = HashMap<String, Long>()
                j.keys().forEach { id -> j.optJSONObject(id)?.optString("name")?.let { n -> id.toLongOrNull()?.let { m[key(n)] = it } } }
                saveIndex(slug, m)
                m.also { byLeague[slug] = it }
            }
        }
        if (name.isBlank()) return null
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
            // (also once for players looked up before their career was read, to find their Wikidata item)
            val again = needImage && ((prefs?.contains("$k#tried") != true && (it.isBlank() || wideImage(name) == null)) ||
                (prefs?.contains("$k#q") != true && prefs?.contains("$k#tried2") != true))
            if (!again) return it.ifBlank { null }
            arabic.remove(k); prefs?.edit()?.putBoolean("$k#tried", true)?.putBoolean("$k#tried2", true)?.apply()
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
                    jobs.optJSONObject(i)?.optJSONObject("mainsnak")?.optJSONObject("datavalue")?.optJSONObject("value")?.optString("id").let { it == "Q937857" || it == "Q628099" }  // footballer or football manager
                }
                if (!footballer) return@firstNotNullOfOrNull null
                prefs?.edit()?.putString("$k#q", id)?.apply()
                // His picture on Wikimedia Commons (P18), often from a match: the wide photo on his page.
                ent.optJSONObject("claims")?.optJSONArray("P18")?.optJSONObject(0)?.optJSONObject("mainsnak")?.optJSONObject("datavalue")?.optString("value")
                    ?.takeIf { it.isNotBlank() }?.let { f -> images[k] = f; prefs?.edit()?.putString("$k#img", f)?.apply() }
                ent.optJSONObject("labels")?.optJSONObject("ar")?.optString("value")?.takeIf { it.isNotBlank() } ?: ""
            } ?: ""
        } ?: return null
        arabic[k] = found; prefs?.edit()?.putString(k, found)?.apply()
        return found.ifBlank { null }
    }

    /** His clubs and national teams with their dates (Wikidata «member of sports team»), oldest first. */
    class Spell(val club: String, val logo: String?, val start: java.time.LocalDate?, val end: java.time.LocalDate?, val national: Boolean, val loan: Boolean, val en: String = "")
    private fun wdDate(q: JSONObject?, prop: String): java.time.LocalDate? {
        val t = q?.optJSONArray(prop)?.optJSONObject(0)?.optJSONObject("datavalue")?.optJSONObject("value")?.optString("time") ?: return null
        val m = Regex("([+-]\\d{4})-(\\d{2})-(\\d{2})").find(t) ?: return null
        val y = m.groupValues[1].toInt(); val mo = m.groupValues[2].toInt().coerceAtLeast(1); val d = m.groupValues[3].toInt().coerceAtLeast(1)
        return runCatching { java.time.LocalDate.of(y, mo, d) }.getOrNull()
    }
    private fun commons(file: String, width: Int) = "https://commons.wikimedia.org/wiki/Special:FilePath/" + URLEncoder.encode(file.replace(' ', '_'), "UTF-8").replace("+", "_") + "?width=$width"
    /** A coach's birth date and nationality (Wikidata): date, Arabic country, English country. */
    suspend fun coachFacts(name: String): Triple<java.time.LocalDate?, String?, String?> {
        val q = prefs?.getString("${key(name)}#q", null) ?: return Triple(null, null, null)
        val c = json("https://www.wikidata.org/w/api.php?action=wbgetentities&format=json&props=claims&ids=$q")?.optJSONObject("entities")?.optJSONObject(q)?.optJSONObject("claims")
        val born = c?.optJSONArray("P569")?.optJSONObject(0)?.optJSONObject("mainsnak")?.let { wdDate(JSONObject().put("x", JSONArray().put(it)), "x") }
        val cid = c?.optJSONArray("P27")?.optJSONObject(0)?.optJSONObject("mainsnak")?.optJSONObject("datavalue")?.optJSONObject("value")?.optString("id")
        val l = cid?.let { json("https://www.wikidata.org/w/api.php?action=wbgetentities&format=json&props=labels&languages=ar%7Cen&ids=$it") }?.optJSONObject("entities")?.optJSONObject(cid)?.optJSONObject("labels")
        return Triple(born, l?.optJSONObject("ar")?.optString("value"), l?.optJSONObject("en")?.optString("value"))
    }

    suspend fun spells(name: String, prop: String = "P54"): List<Spell> {
        val q = prefs?.getString("${key(name)}#q", null) ?: return emptyList()
        val ent = json("https://www.wikidata.org/w/api.php?action=wbgetclaims&format=json&property=$prop&entity=$q")?.optJSONObject("claims")?.optJSONArray(prop) ?: return emptyList()
        class Raw(val team: String, val start: java.time.LocalDate?, val end: java.time.LocalDate?, val how: String?)
        val raw = (0 until ent.length()).mapNotNull { ent.optJSONObject(it) }.mapNotNull { c ->
            val team = c.optJSONObject("mainsnak")?.optJSONObject("datavalue")?.optJSONObject("value")?.optString("id") ?: return@mapNotNull null
            val qs = c.optJSONObject("qualifiers")
            Raw(team, wdDate(qs, "P580"), wdDate(qs, "P582"), qs?.optJSONArray("P1642")?.optJSONObject(0)?.optJSONObject("datavalue")?.optJSONObject("value")?.optString("id"))
        }
        if (raw.isEmpty()) return emptyList()
        // The clubs' names (Arabic, else English) and what each move was (a loan or not).
        val ids = (raw.map { it.team } + raw.mapNotNull { it.how }).distinct()
        val labels = HashMap<String, Pair<String?, String?>>()
        ids.chunked(45).forEach { part ->
            json("https://www.wikidata.org/w/api.php?action=wbgetentities&format=json&props=labels&languages=ar%7Cen&ids=" + part.joinToString("%7C"))?.optJSONObject("entities")?.let { e ->
                part.forEach { id -> e.optJSONObject(id)?.optJSONObject("labels")?.let { l -> labels[id] = l.optJSONObject("ar")?.optString("value") to l.optJSONObject("en")?.optString("value") } }
            }
        }
        // Each club's crest (its logo on Commons), a small request per club.
        val logos = java.util.concurrent.ConcurrentHashMap<String, String>()
        kotlinx.coroutines.coroutineScope { for (t in raw.map { it.team }.distinct().take(20)) launch {
            json("https://www.wikidata.org/w/api.php?action=wbgetclaims&format=json&property=P154&entity=$t")?.optJSONObject("claims")?.optJSONArray("P154")
                ?.optJSONObject(0)?.optJSONObject("mainsnak")?.optJSONObject("datavalue")?.optString("value")?.takeIf { it.isNotBlank() }?.let { logos[t] = commons(it, 96) }
        } }
        return raw.map { r ->
            val (ar, en) = labels[r.team] ?: (null to null)
            val national = (en ?: "").contains("national", true) || (ar ?: "").startsWith("منتخب")
            val loan = r.how?.let { labels[it]?.second?.contains("loan", true) } == true
            Spell((ar ?: en ?: "—").trim(), logos[r.team], r.start, r.end, national, loan, (en ?: "").trim())
        }.sortedBy { it.start ?: java.time.LocalDate.MAX }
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
    /** «Brazil» -> «البرازيل» (as given when it isn't a country name). */
    private val countryMemo = ConcurrentHashMap<String, String>()
    fun countryArabic(english: String): String = countryMemo.getOrPut(english) { countryAr(english, null) ?: english }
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
        s.replace(",", "").toDoubleOrNull() != null -> s.replace(",", "").toDouble().let { v -> if (v >= 1_000_000) String.format(Locale.ENGLISH, "%.1f", v / 1_000_000).removeSuffix(".0") + " مليون" else "%,.0f".format(Locale.ENGLISH, v) }
        else -> s
    }
    private fun teamAr(name: String, id: String?): String = runCatching { ArabicNames.of(name, id) }.getOrDefault(name)

    /** Pages already built this session (opened again: at once). */
    private val profiles = ConcurrentHashMap<String, Pair<Long, Profile>>()
    fun cachedProfile(r: Ref): Profile? = profiles[key(r.name)]?.takeIf { System.currentTimeMillis() - it.first < 30 * 60_000L }?.second

    /**
     * The player's page, built from several sources at once. [onPartial] gets the page as it fills (facts first, then the
     * season, the Arabic name and photo, and last the career and transfers), so it opens at once instead of waiting for the
     * slowest source.
     */
    suspend fun profile(r: Ref, onPartial: (Profile) -> Unit = {}): Profile {
        cachedProfile(r)?.let { onPartial(it); return it }
        return build(r, onPartial).also { profiles[key(r.name)] = System.currentTimeMillis() to it; onPartial(it) }
    }

    // Every source asked at the same time (ESPN, Wikidata, the open feed), not one after the other.
    private suspend fun build(r: Ref, onPartial: (Profile) -> Unit): Profile = kotlinx.coroutines.coroutineScope {
        // A coach: no ESPN player page; his coaching career (Wikidata «coach of sports team») and his facts instead.
        val idD = async { if (r.coach) null else r.espn ?: espnId(r.name) }
        val fmD = async { r.fotmob ?: fotmobId(r.name, r.slug) }
        val arD = async { arabicName(r.name, needImage = true) }
        val spD = async { arD.await(); runCatching { spells(r.name) }.getOrDefault(emptyList()) }
        val coachD = async { if (!r.coach) null else { arD.await(); runCatching { spells(r.name, "P6087") }.getOrDefault(emptyList()) to runCatching { coachFacts(r.name) }.getOrNull() } }
        val seasonD = async {
            val out = ArrayList<Pair<String, String>>()
            fmD.await()?.let { fm -> TifoApi.file("player/$fm.json", 60 * 60_000L) }?.let { p ->
                if (p.has("goals")) out += "الأهداف" to p.optInt("goals").toString()
                if (p.has("assists")) out += "الصناعة" to p.optInt("assists").toString()
                if (p.has("minutes")) out += "الدقائق" to p.optInt("minutes").toString()
                if (p.has("rating") && !p.isNull("rating")) out += "التقييم" to String.format(Locale.ENGLISH, "%.2f", p.optDouble("rating"))
            }
            out
        }
        val id = idD.await()
        val docD = async { id?.let { json("https://site.web.api.espn.com/apis/common/v3/sports/soccer/athletes/$it") } }
        val bioD = async { id?.let { json("https://site.web.api.espn.com/apis/common/v3/sports/soccer/athletes/$it/bio") } }
        val txD = async { id?.let { json("https://sports.core.api.espn.com/v2/sports/soccer/athletes/$it/transactions") } }
        val fm = fmD.await()
        val athleteDoc = docD.await()
        val a = athleteDoc?.optJSONObject("athlete")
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
        // The page's first fill: the facts (age, nationality, position, club…) as soon as ESPN's player file is here.
        val club0 = team?.let { t ->
            val lg = leagueSlug ?: r.slug ?: return@let null
            ClubTarget(lg, t.optString("id"), teamAr(t.optString("displayName"), t.optString("id")), t.optJSONArray("logos")?.optJSONObject(0)?.optString("href"))
        }
        if (!r.coach) onPartial(Profile(
            name = name, arabic = arabicCached(r.name)?.ifBlank { null }, photo = photo(fm), wide = wideImage(r.name), age = a?.optString("age")?.ifBlank { null }, born = dob,
            country = countryAr(a?.optString("citizenship"), iso3), flag = flag,
            position = positionAr(a?.optJSONObject("position")?.optString("displayName")), number = a?.optString("jersey")?.ifBlank { null },
            height = inches?.let { "${(it * 2.54).toInt()} سم" }, weight = lbs?.let { "${(it * 0.4536).toInt()} كغ" },
            team = team?.let { teamAr(it.optString("displayName"), it.optString("id")) }, teamLogo = team?.optJSONArray("logos")?.optJSONObject(0)?.optString("href"),
            club = club0, countryEn = a?.optString("citizenship")?.ifBlank { null }, career = emptyList(), moves = emptyList(), season = emptyList(),
        ))
        val bio = bioD.await()
        val tx = txD.await()
        val thisYear = java.time.LocalDate.now().year
        val citizenship = a?.optString("citizenship")?.ifBlank { null }
        // 1) ESPN's own club history (a club with several spans becomes one stint per span).
        val espnStints = bio?.optJSONArray("teamHistory")?.let { h ->
            (0 until h.length()).mapNotNull { h.optJSONObject(it) }.flatMap { t ->
                val en = t.optString("displayName"); val ar = teamAr(en, t.optString("id")).ifBlank { en }; val logo = t.optString("logo").ifBlank { null }
                CareerLogic.parseSeasons(t.optString("seasons")).map { (st, e) -> CareerLogic.Stint(ar, en, logo, st, e, national = CareerLogic.isNational(en, citizenship)) }
            }
        }.orEmpty()
        // 2) ESPN's transfers (exact dates and fees), the clubs read by reference (a handful of small files, together).
        class Tx(val date: java.time.LocalDate?, val fromAr: String, val fromLogo: String?, val fromEn: String, val toAr: String, val toLogo: String?, val toEn: String, val fee: String)
        val teamRefs = java.util.concurrent.ConcurrentHashMap<String, Triple<String, String?, String>>()
        suspend fun club(ref: String?): Triple<String, String?, String> {
            if (ref.isNullOrBlank()) return Triple("—", null, "")
            teamRefs[ref]?.let { return it }
            val t = json(ref.replace("http://", "https://"))
            val out = if (t == null) Triple("—", null, "") else Triple(teamAr(t.optString("displayName"), t.optString("id")), t.optJSONArray("logos")?.optJSONObject(0)?.optString("href"), t.optString("displayName"))
            teamRefs[ref] = out
            return out
        }
        val txItems = tx?.optJSONArray("items")?.let { items -> (0 until items.length()).mapNotNull { items.optJSONObject(it) }.take(25) }.orEmpty()
        txItems.flatMap { m -> listOfNotNull(m.optJSONObject("from")?.optString("\$ref"), m.optJSONObject("to")?.optString("\$ref")) }.distinct().map { ref -> async { club(ref) } }.forEach { it.await() }
        val txRows = txItems.map { m ->
            val f = club(m.optJSONObject("from")?.optString("\$ref")); val t = club(m.optJSONObject("to")?.optString("\$ref"))
            Tx(runCatching { java.time.LocalDate.parse(m.optString("date").take(10)) }.getOrNull(), f.first, f.second, f.third, t.first, t.second, t.third, feeAr(m.optString("displayAmount").ifBlank { m.optString("type") }))
        }
        val fmt = java.time.format.DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.forLanguageTag("ar-u-nu-latn"))
        // 3) The full career from Wikidata (every club, loans, youth) when it has him, else ESPN's. Either way it is made
        // consistent (CareerLogic): spans split, no overlaps, no planned end dates, the last club = the club ESPN says now.
        val arName = arD.await()
        val sp = spD.await()
        val raw = if (sp.isNotEmpty()) sp.map { x -> CareerLogic.Stint(x.club, x.en.ifBlank { x.club }, x.logo, x.start?.year, x.end?.year, x.national, x.loan) } else espnStints
        val (clubStints, natStints) = CareerLogic.normalize(
            raw, thisYear, team?.optString("displayName")?.ifBlank { null },
            team?.let { teamAr(it.optString("displayName"), it.optString("id")) }, team?.optJSONArray("logos")?.optJSONObject(0)?.optString("href"),
        )
        fun row(x: CareerLogic.Stint) = Club(x.club + (if (x.national) " (منتخب)" else "") + (if (x.loan) " · إعارة" else ""), x.logo, CareerLogic.span(x))
        val careerOut = clubStints.reversed().map(::row) + natStints.sortedByDescending { it.start ?: 0 }.map(::row)
        // The transfers follow the stints: each step to the next club, with ESPN's exact date and fee when it has that move.
        val builtMoves = CareerLogic.transfers(clubStints).reversed().map { (from, to, year) ->
            val tx1 = txRows.firstOrNull { t -> t.date != null && (year == null || kotlin.math.abs(t.date.year - year) <= 1) && CareerLogic.sameClub(t.toEn, to.key) }
            Move(tx1?.date?.format(fmt) ?: (year?.toString() ?: ""), from.club, from.logo, to.club, to.logo, if (to.loan) "إعارة" else tx1?.fee ?: "")
        }
        // (a player with one club and no steps still shows ESPN's own transfer list)
        val movesOut = builtMoves.ifEmpty { txRows.reversed().map { Move(it.date?.format(fmt) ?: "", it.fromAr, it.fromLogo, it.toAr, it.toLogo, it.fee) } }
        val season = seasonD.await()
        val coachInfo = coachD.await()
        if (coachInfo != null) {
            // The coach's page: the clubs he coached (with each move between them), then his playing days.
            val (coached, facts) = coachInfo
            fun stints(l: List<Spell>) = CareerLogic.normalize(l.map { x -> CareerLogic.Stint(x.club, x.en.ifBlank { x.club }, x.logo, x.start?.year, x.end?.year, x.national, x.loan) }, thisYear, null, null, null)
            val (coachClubs, coachNat) = stints(coached)
            val (playClubs, playNat) = stints(sp)
            fun rowC(x: CareerLogic.Stint, role: String) = Club(x.club + (if (x.national) " (منتخب)" else "") + " · $role", x.logo, CareerLogic.span(x))
            val careerC = (coachClubs + coachNat).sortedByDescending { it.start ?: 0 }.map { rowC(it, "مدرب") } + (playClubs + playNat).sortedByDescending { it.start ?: 0 }.map { rowC(it, "لاعب") }
            val movesC = CareerLogic.transfers(coachClubs).reversed().map { (f, t, y) -> Move(y?.toString() ?: "", f.club, f.logo, t.club, t.logo, "") }
            val now = coachClubs.lastOrNull { it.ongoing } ?: coachClubs.lastOrNull()
            val nowName = now?.club; val nowLogo = now?.logo
            val born = facts?.first
            val iso2 = facts?.third?.let { en -> Locale.getISOCountries().firstOrNull { Locale("", it).getDisplayCountry(Locale.ENGLISH).equals(en, true) } }
            return@coroutineScope Profile(
                name = r.name, arabic = arName, photo = photo(fm), wide = wideImage(r.name), age = born?.let { java.time.Period.between(it, java.time.LocalDate.now()).years.toString() },
                born = born?.format(fmt), country = facts?.second, flag = iso2?.let { "https://flagcdn.com/w80/${it.lowercase()}.png" },
                position = "مدرب", number = null, height = null, weight = null, team = nowName, teamLogo = nowLogo, club = null, countryEn = facts?.third,
                career = careerC, moves = movesC, season = emptyList(),
            )
        }
        Profile(
            name = name, arabic = arName, photo = photo(fm), wide = wideImage(r.name) ?: wideImage(name), age = a?.optString("age")?.ifBlank { null }, born = dob,
            country = countryAr(a?.optString("citizenship"), iso3), flag = flag,
            position = positionAr(a?.optJSONObject("position")?.optString("displayName")), number = a?.optString("jersey")?.ifBlank { null },
            height = inches?.let { "${(it * 2.54).toInt()} سم" }, weight = lbs?.let { "${(it * 0.4536).toInt()} كغ" },
            team = team?.let { teamAr(it.optString("displayName"), it.optString("id")) }, teamLogo = team?.optJSONArray("logos")?.optJSONObject(0)?.optString("href"),
            club = team?.let { t ->
                val lg = leagueSlug ?: r.slug ?: return@let null
                ClubTarget(lg, t.optString("id"), teamAr(t.optString("displayName"), t.optString("id")), t.optJSONArray("logos")?.optJSONObject(0)?.optString("href"))
            },
            countryEn = a?.optString("citizenship")?.ifBlank { null },
            career = careerOut, moves = movesOut, season = season,
        )
    }
}
