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

    /**
     * `imdbIds`: the IMDb numbers linked from the page; `head`: its own title (h1 and the tab title); `text`: its visible text.
     * Years are read only from the work's own title, its address and a labelled «السنة» line — never from the rest of the page
     * (menus and «أضيف حديثاً» lists name other years, which wrongly turned the right page down).
     */
    fun accepts(query: SourceQuery, imdbIds: List<String>, text: String, url: String, head: String = ""): Boolean {
        if (!query.imdbId.isNullOrBlank() && imdbIds.isNotEmpty()) return query.imdbId in imdbIds
        val body = norm(text).take(6000)
        val yearRe = Regex("\\b(?:18|19|20|21)\\d{2}\\b")
        val labelled = Regex("(?:سنه الانتاج|سنه العرض|سنه الاصدار|تاريخ الاصدار|موعد الصدور|السنه|release year|year)\\s*[:：]?\\s*((?:18|19|20|21)\\d{2})").find(body)?.groupValues?.get(1)
        val years = (yearRe.findAll(norm(url) + " " + norm(head)).map { it.value } + listOfNotNull(labelled)).mapNotNull { it.toIntOrNull() }.toSet()
        // A series' page can name any of its seasons' years: from its first year (less one) to this season's (plus one).
        val first = query.year
        val last = maxOf(query.seasonYear ?: first, first)
        if (years.isNotEmpty() && years.none { it in (first - 1)..(last + 1) }) return false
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
