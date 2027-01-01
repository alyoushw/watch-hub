package com.alyoushw.watchhub.ui

/**
 * What the IPTV app can tell about a film or series from its category's name and its own name only (no TMDB, no extra calls):
 * the genres, the country, the platform, the quality and the year. Plain code, no Android, so it runs in the scratchpad harness.
 */
internal object LiteFacets {
    class Opt(val label: String, val words: List<String>)

    val genres = listOf(
        Opt("أكشن", listOf("action", "اكشن", "أكشن", "حركة")),
        Opt("كوميدي", listOf("comedy", "comedie", "كوميدي", "كوميديا", "كوميدى")),
        Opt("دراما", listOf("drama", "دراما")),
        Opt("رومانسي", listOf("romance", "romantic", "رومانس", "رومانسي", "رومنسي")),
        Opt("رعب", listOf("horror", "رعب")),
        Opt("إثارة", listOf("thriller", "suspense", "اثارة", "إثارة", "تشويق")),
        Opt("جريمة", listOf("crime", "جريمة", "جريمه", "بوليسي")),
        Opt("خيال علمي", listOf("sci-fi", "scifi", "science fiction", "sci fi", "خيال علمي", "خيال")),
        Opt("مغامرة", listOf("adventure", "مغامرة", "مغامرات")),
        Opt("فانتازيا", listOf("fantasy", "فانتازيا")),
        Opt("أنمي", listOf("anime", "انمي", "أنمي")),
        Opt("كرتون", listOf("cartoon", "animation", "animated", "كرتون", "رسوم متحركة", "انيميشن")),
        Opt("أطفال وعائلي", listOf("kids", "family", "children", "أطفال", "اطفال", "عائلي", "عائلة")),
        Opt("وثائقي", listOf("documentary", "documentaries", "docu", "وثائقي", "وثائقية")),
        Opt("حروب وتاريخ", listOf("war", "history", "historical", "حرب", "حروب", "تاريخي", "تاريخ")),
        Opt("ديني", listOf("islamic", "religious", "ديني", "دينية", "اسلامي", "إسلامي")),
        Opt("رياضة", listOf("sport", "sports", "رياضة", "رياضي")),
        Opt("مسرحيات", listOf("theater", "theatre", "مسرح", "مسرحيات", "مسرحية")),
        Opt("مدبلج", listOf("dubbed", "dub", "مدبلج", "مدبلجة")),
    )

    val countries = listOf(
        Opt("خليجي", listOf("khaleeji", "gulf", "خليجي", "خليجية", "كويتي", "سعودي", "اماراتي", "إماراتي", "قطري", "بحريني", "عماني", "ksa", "kuwait", "saudi", "uae")),
        Opt("مصري", listOf("egypt", "egyptian", "مصري", "مصرية", "مصر")),
        Opt("سوري ولبناني", listOf("syria", "syrian", "lebanon", "lebanese", "سوري", "سورية", "شامي", "لبناني", "لبنانية")),
        Opt("عراقي", listOf("iraq", "iraqi", "عراقي", "عراقية")),
        Opt("مغربي", listOf("morocco", "moroccan", "maghreb", "tunisia", "algeria", "مغربي", "مغاربي", "تونسي", "جزائري")),
        Opt("عربي", listOf("arabic", "arab", "عربي", "عربية", "ar")),
        Opt("تركي", listOf("turkish", "turkey", "تركي", "تركية", "tr")),
        Opt("هندي", listOf("indian", "india", "bollywood", "hindi", "هندي", "هندية", "بوليوود")),
        Opt("كوري", listOf("korean", "korea", "k-drama", "kdrama", "كوري", "كورية", "kr")),
        Opt("ياباني", listOf("japanese", "japan", "ياباني", "يابانية", "jp")),
        Opt("صيني وآسيوي", listOf("chinese", "china", "asian", "asia", "thai", "صيني", "صينية", "آسيوي", "اسيوي", "تايلندي")),
        Opt("إيراني", listOf("iran", "iranian", "persian", "farsi", "ايراني", "إيراني", "فارسي")),
        Opt("فرنسي", listOf("french", "france", "فرنسي", "فرنسية", "fr")),
        Opt("إسباني ولاتيني", listOf("spanish", "spain", "latino", "latin", "mexican", "اسباني", "إسباني", "مكسيكي", "لاتيني", "es")),
        Opt("ألماني", listOf("german", "germany", "الماني", "ألماني", "de")),
        Opt("إيطالي", listOf("italian", "italy", "ايطالي", "إيطالي", "it")),
        Opt("أجنبي", listOf("english", "foreign", "hollywood", "american", "british", "usa", "us", "uk", "en", "أجنبي", "اجنبي", "أجنبية", "اجنبية", "امريكي", "أمريكي", "هوليوود", "انجليزي")),
    )

    val platforms = listOf(
        Opt("نتفليكس", listOf("netflix", "نتفليكس", "نتفلكس")),
        Opt("شاهد", listOf("shahid", "شاهد")),
        Opt("OSN", listOf("osn")),
        Opt("ديزني", listOf("disney", "ديزني")),
        Opt("أمازون برايم", listOf("amazon", "prime", "امازون", "أمازون")),
        Opt("أبل", listOf("apple tv", "apple+", "appletv", "apple")),
        Opt("HBO", listOf("hbo", "max")),
        Opt("ستارز بلاي", listOf("starz", "starzplay")),
        Opt("TOD", listOf("tod", "beinconnect")),
        Opt("واتش إت", listOf("watchit", "watch it", "واتش ات", "واتش إت")),
        Opt("يانقو", listOf("yango", "يانجو", "يانقو")),
        Opt("هولو", listOf("hulu")),
        Opt("باراماونت", listOf("paramount")),
    )

    val qualities = listOf(
        Opt("4K", listOf("4k", "uhd", "2160")),
        Opt("FHD", listOf("fhd", "1080", "full hd")),
        Opt("HD", listOf("hd", "720")),
    )

    val years = listOf("2026", "2025", "2024", "2023", "2022", "2020–2021", "2010–2019", "2000–2009", "أقدم")

    private val tagRe = Regex("^\\s*([a-z]{2,3})\\s*[|:\\-]")
    private val yearParenRe = Regex("\\((19|20)\\d{2}\\)")
    private val yearAnyRe = Regex("(?<![0-9])(19[3-9]\\d|20[0-3]\\d)(?![0-9])")
    private val keyTagRe = Regex("^\\s*[a-z0-9]{2,4}\\s*[|:\\-]\\s*")
    private val keyYearRe = Regex("\\((19|20)\\d{2}\\)|\\[[^\\]]*\\]|\\([a-z]{2,3}\\)")
    private val multiTagRe = Regex("^\\s*(?:[A-Z0-9]{2,3}(?:-[A-Z0-9]{1,4})+|(?i:imdb(?:\\s+to[pb])?))\\s*[|:]\\s*")
    private val partRe = Regex("\\bpart\\b")

    /** A rating worth showing: on these servers 9 and above is mostly a placeholder, not a real rating. */
    fun realRating(r: Double?): Double = if (r != null && r > 0.0 && r < 9.0) r else 0.0
    private val keyQualRe = Regex("\\b(4k|uhd|fhd|hd|sd|1080p?|720p?|hevc|multi[- ]?sub|مترجم|مدبلج)\\b")
    private val cleanTagRe = Regex("^\\s*[A-Za-z0-9]{2,4}\\s*[|:]\\s*")
    private val cleanTag2Re = Regex("^\\s*[A-Z]{2,3}\\s+-\\s+")
    private val cleanYearRe = Regex("\\s*\\((19|20)\\d{2}\\)\\s*")
    private val splitter = Regex("[^\\p{L}\\p{N}+\\-]+")

    /** The words of a name, lower case: "AR| NETFLIX - Action" → [ar, netflix, -, action]. */
    fun words(text: String): List<String> = text.lowercase().split(splitter).filter { it.isNotEmpty() }

    /**
     * Whether [text] has [w]: a several-word key is looked for as it is; a one-word key must be a whole word (so «ar» is not
     * found in «star»), and Arabic words may carry «ال» in front («الرعب»).
     */
    private fun has(text: String, ws: List<String>, w: String): Boolean {
        if (' ' in w || '+' in w || '-' in w) return text.contains(w)
        return ws.any { v ->
            val x = if (v.startsWith("ال") && v.length > 3) v.substring(2) else v
            v == w || x == w || x == w + "ة" || x == w + "ه" || x == w + "ية"
        }
    }

    private fun matches(opts: List<Opt>, text: String, ws: List<String>): List<Int> =
        opts.indices.filter { i -> opts[i].words.any { has(text, ws, it) } }

    class Facets(val genres: Set<Int>, val country: Int, val platform: Int, val quality: Int, val year: Int, val yearBucket: Int)

    /** Two-letter country codes count only as a prefix tag («AR |», «EN -», «TR:»), never inside a name. */
    private val shortCodes = setOf("ar", "tr", "kr", "jp", "fr", "es", "de", "it", "us", "uk", "en")

    fun of(category: String, name: String, year: String?): Facets {
        val cat = category.lowercase()
        val cw = words(cat)
        val tag = tagRe.find(cat)?.groupValues?.get(1)
            ?: tagRe.find(name.lowercase())?.groupValues?.get(1)
        val country = countries.indices.firstOrNull { i ->
            countries[i].words.any { w -> if (w in shortCodes) w == tag else has(cat, cw, w) }
        } ?: -1
        val nameLow = name.lowercase()
        val nw = words(nameLow)
        val quality = qualities.indices.firstOrNull { i -> qualities[i].words.any { has(nameLow, nw, it) } }
            ?: qualities.indices.firstOrNull { i -> qualities[i].words.any { has(cat, cw, it) } } ?: -1
        val y = year?.trim()?.take(4)?.toIntOrNull()?.takeIf { it in 1900..2100 }
            ?: yearParenRe.find(name)?.value?.trim('(', ')')?.toIntOrNull()
            ?: yearAnyRe.findAll(name).lastOrNull()?.value?.toIntOrNull()
            ?: 0
        return Facets(matches(genres, cat, cw).toSet(), country, matches(platforms, cat, cw).firstOrNull() ?: -1, quality, y, bucket(y))
    }

    fun bucket(y: Int): Int = when {
        y == 0 -> -1
        y >= 2026 -> 0
        y == 2025 -> 1
        y == 2024 -> 2
        y == 2023 -> 3
        y == 2022 -> 4
        y >= 2020 -> 5
        y >= 2010 -> 6
        y >= 2000 -> 7
        else -> 8
    }

    /** «Spider-Man: No Way Home (2021) 4K» and «AR| Spider Man No Way Home» → the same key, to show a title once across accounts. */
    fun sameKey(name: String): String {
        val s = name.replace(multiTagRe, "").lowercase()
            .replace(keyTagRe, "")
            .replace(partRe, " ")
            .replace(keyYearRe, " ")
            .replace(keyQualRe, " ")
        return words(s.replace('-', ' ')).joinToString(" ")
    }

    /** Clean name for showing: without the «AR| » tag and the year in brackets. */
    fun cleanName(name: String): String =
        name.replace(multiTagRe, "").replace(cleanTagRe, "").replace(cleanTag2Re, "")
            .replace(cleanYearRe, " ").trim().ifEmpty { name }

    /** A title offered to the home rows (already narrowed to a few hundred per account). */
    class Cand(val acc: Int, val movie: Boolean, val name: String, val year: Int, var rating: Double, val order: Long)

    /**
     * The home's rows, as positions in [c]: «الرائج» (this year or last, well rated), the best films, the best series, and the
     * newest added of every account in turn. One title once in the whole home (the same film on two accounts counts once).
     * Ratings of 9 and above are left out: on these servers they are mostly a placeholder 10, not a real rating.
     */
    fun homeRows(c: List<Cand>, thisYear: Int, n: Int = 24): Map<String, List<Int>> {
        // The same title on several accounts (or in another language «Avatar Aang: Le …» / «Avatar Aang: The …») counts once,
        // with the lowest of its ratings (one server's inflated number does not lift it).
        val firstOf = HashMap<String, Int>()
        val keep = ArrayList<Int>()
        for (i in c.indices) {
            c[i].rating = realRating(c[i].rating)
            val key = sameKey(c[i].name)
            val tail = "|" + c[i].year + "|" + c[i].movie
            val head = cleanName(c[i].name).substringBefore(':', "").lowercase().trim()
            val keys = listOfNotNull(key + tail, head.takeIf { it.split(' ').size >= 2 && c[i].year > 0 }?.let { "h:" + it + tail })
            val first = keys.firstNotNullOfOrNull { firstOf[it] }
            if (first == null) { keys.forEach { firstOf[it] = i }; keep += i; continue }
            keys.forEach { firstOf.putIfAbsent(it, first) }
            val a = c[first].rating; val b = c[i].rating
            c[first].rating = if (a == 0.0) b else if (b == 0.0) a else minOf(a, b)
        }
        val used = HashSet<Int>()
        fun real(i: Int) = c[i].rating > 0.0
        fun take(list: List<Int>): List<Int> = list.filter { it !in used }.take(n).also { used += it }
        val trending = take(keep.filter { real(it) && c[it].rating >= 6.5 && c[it].year >= thisYear - 1 }
            .sortedWith(compareByDescending<Int> { c[it].rating }.thenByDescending { c[it].year }))
        val best = { movie: Boolean ->
            take(keep.filter { c[it].movie == movie && real(it) && c[it].rating >= 7.0 }
                .sortedWith(compareByDescending<Int> { c[it].rating }.thenByDescending { c[it].year }))
        }
        val bestMovies = best(true)
        val bestSeries = best(false)
        // Newest: each account's own newest (its numbers only mean something inside one account), taken in turn.
        val perAcc = keep.filter { it !in used }.groupBy { c[it].acc }.toSortedMap().values
            .map { l -> (l.filter { c[it].movie }.sortedByDescending { c[it].order }.take(8) + l.filter { !c[it].movie }.sortedByDescending { c[it].order }.take(4)).toMutableList() }
        val newest = ArrayList<Int>()
        while (newest.size < n && perAcc.any { it.isNotEmpty() }) for (l in perAcc) if (l.isNotEmpty() && newest.size < n) newest += l.removeAt(0)
        return linkedMapOf("trending" to trending, "movies" to bestMovies, "series" to bestSeries, "new" to newest)
    }
}
