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
    fun accepts(query: SourceQuery, imdbIds: List<String>, text: String, url: String, head: String = ""): Boolean = reject(query, imdbIds, text, url, head) == null

    /**
     * Why the page is not this work (null when it is). Only the page's own part is read: the text from its title on (the site's menus
     * and «أضيف حديثاً» lists come before it and name other countries and years, which wrongly turned the right page down).
     */
    fun reject(query: SourceQuery, imdbIds: List<String>, text: String, url: String, head: String = ""): String? {
        if (!query.imdbId.isNullOrBlank() && imdbIds.isNotEmpty()) return if (query.imdbId in imdbIds) null else "IMDb ${imdbIds.take(3)} ≠ ${query.imdbId}"
        val whole = norm(text)
        val h1 = norm(head).trim().split(' ').filter { it.length > 1 }.take(4).joinToString(" ")
        val from = if (h1.length >= 4) whole.indexOf(h1).takeIf { it >= 0 } ?: 0 else 0
        val body = whole.substring(from).take(4000)
        val yearRe = Regex("\\b(?:18|19|20|21)\\d{2}\\b")
        val labelled = Regex("(?:سنه الانتاج|سنه العرض|سنه الاصدار|تاريخ الاصدار|موعد الصدور|السنه|release year)\\s*[:：]?\\s*((?:18|19|20|21)\\d{2})").find(body)?.groupValues?.get(1)
        val years = (yearRe.findAll(norm(url) + " " + norm(head)).map { it.value } + listOfNotNull(labelled)).mapNotNull { it.toIntOrNull() }.toSet()
        // A series' page can name any of its seasons' years: from its first year (less one) to this season's (plus one).
        val first = query.year
        val last = maxOf(query.seasonYear ?: first, first)
        if (first > 0 && years.isNotEmpty() && years.none { it in (first - 1)..(last + 1) }) return "year $years ∉ ${first - 1}..${last + 1}"
        // Country: only from a labelled line of the work's own part.
        val expected = query.country?.uppercase()?.let { COUNTRY_WORDS[it] }
        if (expected != null) {
            val label = Regex("(?:البلد|الدوله|دوله الانتاج|بلد الانتاج|country)\\s*[:：]?\\s*([^\\n|·]{2,30})").find(body)?.groupValues?.get(1)?.trim()
            if (label != null && expected.none { label.contains(it) }) {
                val others = COUNTRY_WORDS.filterKeys { it != query.country.uppercase() }.values.flatten()
                val first2 = label.split(' ').take(2).joinToString(" ")
                if (others.any { first2.contains(it) }) return "country «$first2» ≠ ${query.country}"
            }
        }
        return null
    }
}
