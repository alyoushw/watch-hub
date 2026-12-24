package com.alyoushw.watchhub.data

import java.text.Normalizer

/**
 * A player's (or coach's) clubs, made consistent. The sources list each club once with its seasons («Leverkusen 2019-2023,
 * 2026-CURRENT»), give a planned end year for a contract or loan («Al Ittihad 2024-2027»), or leave an end date out. Shown as
 * they come, a player appears at two clubs at once and at a club he already left. Here:
 *  - a club listed with several spans becomes one stint per span;
 *  - a stint ends when the next club's begins (never overlapping, never a planned end in the future);
 *  - only the last club can be «now», and it must be the club the source says he is at today (when it says otherwise,
 *    the last stint is over and the current club is added);
 *  - national teams are kept apart (a player is with his country and his club at the same time).
 * Pure logic, tested without a phone (CareerLogicTest) and checked on 286 real players.
 */
object CareerLogic {
    const val NOW = Int.MAX_VALUE

    /** [club]: the name shown; [key]: the English name used to compare clubs between sources. Years: arrival and departure. */
    class Stint(val club: String, val key: String, val logo: String?, var start: Int?, var end: Int?, val national: Boolean = false, val loan: Boolean = false) {
        var ongoing = false
        override fun toString() = "$key[$start-${if (ongoing) "now" else end}]${if (national) "N" else ""}${if (loan) "L" else ""}"
    }

    /** «2019-2023, 2026-CURRENT» -> (2019, 2023), (2026, NOW). */
    fun parseSeasons(s: String): List<Pair<Int, Int>> = s.split(',').mapNotNull { part ->
        Regex("(\\d{4})\\s*-\\s*(\\d{4}|CURRENT)").find(part)?.let { it.groupValues[1].toInt() to (if (it.groupValues[2] == "CURRENT") NOW else it.groupValues[2].toInt()) }
            ?: Regex("(\\d{4})").find(part)?.let { it.groupValues[1].toInt().let { y -> y to y } }
    }

    /** A country's name (a national team), whatever the player's own nationality is (Laporte plays for France, Spanish-born). */
    private val NATIONS: Set<String> by lazy {
        java.util.Locale.getISOCountries().map { plain(java.util.Locale("", it).getDisplayCountry(java.util.Locale.ENGLISH)) }.toSet() + setOf(
            "england", "scotland", "wales", "northernireland", "republicofireland", "ireland", "ivorycoast", "cotedivoire", "congodr", "drcongo", "usa", "unitedstates",
            "korearepublic", "southkorea", "northkorea", "chinesetaipei", "hongkong", "macau", "kosovo", "kyrgyzrepublic", "myanmar", "palestine", "tahiti", "bonaire",
            "saotomeandprincipe", "stkittsandnevis", "stvincentandthegrenadines", "trinidadandtobago", "czechia", "czechrepublic", "turkey", "turkiye",
            "bosniaherzegovina", "northmacedonia", "macedonia", "capeverde", "curacao", "uae", "unitedarabemirates",
        )
    }

    fun isNational(name: String, citizenship: String?): Boolean =
        Regex("\\bU-?\\d{2}\\b").containsMatchIn(name) || plain(name) in NATIONS || (!citizenship.isNullOrBlank() && plain(name) == plain(citizenship))

    private fun plain(s: String) = Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").lowercase().replace(Regex("[^a-z0-9]"), "")
    private val FILLER = setOf("club", "football", "futbol", "calcio", "association", "sporting")
    private fun tokens(s: String) = Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").lowercase()
        .split(Regex("[^a-z0-9]+")).filter { it.length >= 3 && it !in FILLER && !it.all(Char::isDigit) }.toSet()

    /** The same club under two spellings («Bayer Leverkusen» / «Bayer 04 Leverkusen»). */
    fun sameClub(a: String, b: String): Boolean {
        val x = tokens(a); val y = tokens(b)
        if (x.isEmpty() || y.isEmpty()) return false
        return x.containsAll(y) || y.containsAll(x)
    }

    /**
     * Returns the club stints (oldest first, consistent) and the national-team stints. [currentKey]: the club the source
     * says he is at now (English), with how to show it ([currentName], [currentLogo]).
     */
    fun normalize(stints: List<Stint>, thisYear: Int, currentKey: String?, currentName: String?, currentLogo: String?): Pair<List<Stint>, List<Stint>> {
        val clubs = stints.filter { !it.national }.sortedBy { it.start ?: 9999 }.toMutableList()
        val nat = stints.filter { it.national }
        for ((i, a) in clubs.withIndex()) {
            val sa = a.start ?: continue
            // The next club he really joined (a loan does not end the parent club's stint).
            val next = clubs.drop(i + 1).firstOrNull { b -> b.start != null && b.start!! >= sa && b.start!! <= thisYear && !b.loan }
            if (next != null && (a.end == null || a.end == NOW || a.end!! > next.start!!)) a.end = next.start
        }
        if (clubs.isNotEmpty()) {
            val last = clubs.last()
            if (last.end == null || last.end == NOW || last.end!! > thisYear) { last.ongoing = true; last.end = null }
            if (!currentKey.isNullOrBlank()) {
                if (!sameClub(last.key, currentKey)) {
                    // The source puts him at another club now: this stint is over (when is unknown) and the current club is added.
                    last.ongoing = false; last.end = last.end
                    clubs.add(Stint(currentName ?: currentKey, currentKey, currentLogo, null, null).also { it.ongoing = true })
                } else { last.ongoing = true; last.end = null }
            }
        }
        for (n in nat) if (n.end == NOW || (n.end != null && n.end!! > thisYear)) { n.end = null; n.ongoing = true }
        return clubs to nat
    }

    /** «من 2024 إلى 2026» / «من 2026 حتى الآن» / «منذ 2019» (departure not known). */
    fun span(s: Stint): String = when {
        s.start == null && s.ongoing -> "حتى الآن"
        s.start == null -> if (s.end != null) "حتى ${s.end}" else "—"
        s.ongoing -> "من ${s.start} حتى الآن"
        s.end == null -> "منذ ${s.start}"
        s.end == s.start -> "${s.start}"
        else -> "من ${s.start} إلى ${s.end}"
    }

    /** The transfers: each step from one club stint to the next (in order), with the year he joined. */
    fun transfers(clubs: List<Stint>): List<Triple<Stint, Stint, Int?>> = (1 until clubs.size).map { i -> Triple(clubs[i - 1], clubs[i], clubs[i].start) }
}
