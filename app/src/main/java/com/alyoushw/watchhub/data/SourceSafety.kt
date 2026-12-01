package com.alyoushw.watchhub.data

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * Servers that lead to adult-advert pages instead of a video (reported on TukTuk: «bigwarp»). They are removed from every list and
 * link, whatever the provider: by the server's name, and by the address of the page or the video.
 */
object BlockedSources {
    private val BAD = Regex("big\\s*-?warp|bgwp|bigwarp", RegexOption.IGNORE_CASE)

    fun blockedName(name: String): Boolean = BAD.containsMatchIn(name)

    fun blockedUrl(url: String): Boolean = url.toHttpUrlOrNull()?.host?.let { BAD.containsMatchIn(it) } ?: BAD.containsMatchIn(url)

    fun blocked(name: String, url: String): Boolean = blockedName(name) || blockedUrl(url)
}

/**
 * Is a page found on TukTuk really the work asked for? A series or film name is often shared (the same title exists as a Korean and an
 * American series, or as a remake), so the page must agree with what TMDB says: its IMDb number when both have one, the year, and the
 * country the page names (only read from a labelled line like «البلد: كوريا»; a page that names none is not judged by country).
 */
object TukTukPageCheck {
    private fun norm(v: String) = v.lowercase().map { c -> when (c) {
        'أ', 'إ', 'آ' -> 'ا'; 'ة' -> 'ه'; 'ى' -> 'ي'; in '٠'..'٩' -> '0' + (c - '٠'); else -> c
    } }.joinToString("")

    private val COUNTRY_WORDS: Map<String, List<String>> = mapOf(
        "KR" to listOf("كوري", "كوريا", "korea"), "US" to listOf("امريك", "الولايات المتحده", "usa", "united states", "american"),
        "GB" to listOf("بريطان", "انجليز", "united kingdom", "british", "england"), "JP" to listOf("ياباني", "اليابان", "japan"),
        "CN" to listOf("صيني", "الصين", "china", "chinese"), "TR" to listOf("تركي", "تركيا", "turk"), "IN" to listOf("هندي", "الهند", "india"),
        "TH" to listOf("تايلاند", "تايلندي", "thai"), "FR" to listOf("فرنسي", "فرنسا", "france", "french"), "DE" to listOf("المان", "germany", "german"),
        "ES" to listOf("اسباني", "اسبانيا", "spain", "spanish"), "IT" to listOf("ايطالي", "ايطاليا", "italy", "italian"),
        "EG" to listOf("مصري", "مصر", "egypt"), "SA" to listOf("سعودي", "السعوديه"), "KW" to listOf("كويتي", "الكويت"),
        "SY" to listOf("سوري", "سوريا"), "LB" to listOf("لبناني", "لبنان"), "TW" to listOf("تايواني", "تايوان", "taiwan"),
        "PH" to listOf("فلبيني", "الفلبين"), "RU" to listOf("روسي", "روسيا", "russia"), "CA" to listOf("كندي", "كندا", "canada"),
    )

    /** `imdbIds`: the IMDb numbers linked from the page; `text`: its title and visible text. */
    fun accepts(query: SourceQuery, imdbIds: List<String>, text: String, url: String): Boolean {
        if (!query.imdbId.isNullOrBlank() && imdbIds.isNotEmpty()) return query.imdbId in imdbIds
        val body = norm(text).take(6000)
        // Year: when the page names years, one of them must be this work's (or its season's), give or take a year.
        val years = Regex("\\b(?:18|19|20|21)\\d{2}\\b").findAll(norm(url) + " " + body.take(1500)).mapNotNull { it.value.toIntOrNull() }.toSet()
        val allowed = setOfNotNull(query.year, query.seasonYear).flatMap { listOf(it - 1, it, it + 1) }.toSet()
        if (years.isNotEmpty() && years.none { it in allowed }) return false
        // Country: only from a labelled line.
        val expected = query.country?.uppercase()?.let { COUNTRY_WORDS[it] }
        if (expected != null) {
            val label = Regex("(?:البلد|الدوله|دوله الانتاج|بلد الانتاج|country)\\s*[:：]?\\s*([^\\n|·]{2,40})").find(body)?.groupValues?.get(1)?.trim()
            if (label != null) {
                if (expected.any { label.contains(it) }) return true
                val others = COUNTRY_WORDS.filterKeys { it != query.country.uppercase() }.values.flatten()
                if (others.any { label.contains(it) }) return false
            }
        }
        return true
    }
}
