package com.alyoushw.watchhub.data

import org.jsoup.Jsoup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Parsing and matching of LodyNet pages, with text taken from the real site (December 2026). */
class LodyNetSourceProviderTest {
    // A real page declares its servers like this; «Lody Plus 1» is the paid, encrypted one.
    private val page = """<script>const EncryptionStatus = false;
        const PostData = {
        ServersWatch: [{"Name":"Lody Plus 1","Embed":"","Id":73,"Encrypted":true},{"Name":"Uqload","Embed":"aHR0cHM6Ly91cWxvYWQudmMvZW1iZWQtOWd3NHcxdWJudGs4Lmh0bWw=","Id":302,"Encrypted":false},{"Name":"old","Embed":"aHR0cDovL3ZpZHRvLm1lL2VtYmVkLXU1YWpoMXp2Y2xkdi5odG1s","Id":5,"Encrypted":false}],
        ID: 39044,
        Type: 2,
        FirstServerWatch: { ID: 35164 }
        };</script><script>var SeoData = {}; SeoData.Id = 39044;</script>"""

    @Test fun serversSkipPaidAndPlainHttp() {
        val servers = LodyNetSourceProvider.parseServers(page)
        assertEquals(3, servers.size)
        assertTrue(servers[0].encrypted); assertNull(servers[0].embedUrl)
        assertEquals("https://uqload.vc/embed-9gw4w1ubntk8.html", servers[1].embedUrl)
        // an old http-only host is never offered
        assertNull(servers[2].embedUrl)
    }

    @Test fun postIdFromPage() = assertEquals("39044", LodyNetSourceProvider.postId(Jsoup.parse(page)))

    @Test fun hlsResolutionsListedHighestFirst() {
        val master = "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1,RESOLUTION=1280x720\na.m3u8\n#EXT-X-STREAM-INF:BANDWIDTH=2,RESOLUTION=1920x1080\nb.m3u8\n#EXT-X-STREAM-INF:BANDWIDTH=3,RESOLUTION=640x360\nc.m3u8"
        assertEquals(listOf(1080, 720, 360), LodyNetSourceProvider.hlsHeights(master))
        assertTrue(LodyNetSourceProvider.hlsHeights("#EXTM3U\n#EXTINF:6,\nseg.ts").isEmpty())
    }

    private fun movie(title: String, year: Int, alt: String? = null) = SourceQuery(MediaType.MOVIE, 1, title, year, searchTitle = alt)
    private fun tv(title: String, season: Int?, ep: Int) = SourceQuery(MediaType.TV, 1, title, 2024, season ?: 1, ep, searchTitle = null)

    @Test fun movieNeedsSameNameAndYear() {
        val q = movie("Spark", 2026)
        assertTrue(LodyNetSourceProvider.movieMatches("فيلم Spark 2026 مترجم", q, listOf("Spark")))
        assertFalse(LodyNetSourceProvider.movieMatches("فيلم Spark 2025 مترجم", q, listOf("Spark")))
        assertFalse(LodyNetSourceProvider.movieMatches("فيلم Spark Plug 2026 مترجم", q, listOf("Spark")))
        assertFalse(LodyNetSourceProvider.movieMatches("مسلسل Spark 2026 مترجم", q, listOf("Spark")))
        // a different film with the same first word (a sequel) is not accepted
        assertFalse(LodyNetSourceProvider.movieMatches("فيلم Raaz: The Mystery Continues 2009 مترجم", movie("Raaz", 2009), listOf("Raaz")))
    }

    @Test fun seasonPagesMatchBySeries() {
        val aliases = listOf("أمنية حب")
        assertTrue(LodyNetSourceProvider.seasonMatches("مسلسل أمنية حب الموسم الثاني مترجم", tv("أمنية حب", 2, 34), aliases))
        assertFalse(LodyNetSourceProvider.seasonMatches("مسلسل أمنية حب الموسم الثاني مترجم", tv("أمنية حب", 1, 1), aliases))
        assertTrue(LodyNetSourceProvider.seasonMatches("مسلسل أمنية حب مترجم", tv("أمنية حب", 1, 1), aliases))
        assertTrue(LodyNetSourceProvider.seasonMatches("الموسم الأول لمسلسل Akka 2026 مترجم", tv("Akka", 1, 1), listOf("Akka")))
        assertFalse(LodyNetSourceProvider.seasonMatches("مسلسل حب وأمنية Love & Wish مترجم", tv("أمنية حب", 1, 1), aliases))
    }

    @Test fun siteNamesWithArabicAndEnglishMatchTheEnglishTitle() {
        // real title on the site for the Korean series «Days of Deception» (TMDB English: "Days of Deception 100")
        val raw = "مسلسل 100 يوم من الخداع 100Days of Deception مترجم"
        assertTrue(LodyNetSourceProvider.seasonMatches(raw, tv("100일의 거짓말", 1, 1), listOf("Days of Deception 100", "100일의 거짓말")))
        assertFalse(LodyNetSourceProvider.seasonMatches("مسلسل أميري لـ 100 يوم 100Days My Prince مترجم", tv("x", 1, 1), listOf("Days of Deception 100")))
        assertTrue(LodyNetSourceProvider.movieMatches("فيلم 100Days of Love 2015 مترجم عربي", movie("100 Days of Love", 2015), listOf("100 Days of Love")))
    }

    @Test fun titlesStartingWithWatchWordStillMatch() {
        // real site title: «مشاهدة فيلم الجريمة والدراما الكوري Hopeless 2023 مترجم»
        assertTrue(LodyNetSourceProvider.movieMatches("مشاهدة فيلم الجريمة والدراما الكوري Hopeless 2023 مترجم", movie("Hopeless", 2023), listOf("Hopeless")))
        assertFalse(LodyNetSourceProvider.movieMatches("مشاهدة فيلم الجريمة والدراما الكوري Hopeless 2023 مترجم", movie("Hope", 2023), listOf("Hope")))
    }

    private fun hls(id: String) = SourceVariant(id, "x", "https://h/$id.m3u8", SourceTransport.HLS)
    private fun mp4(id: String) = SourceVariant(id, "x", "https://h/$id.mp4", SourceTransport.MP4)

    @Test fun adaptiveStreamGivesAutoAndEachResolution() {
        val list = LodyNetSourceProvider.qualityVariants(hls("lody-1-0"), listOf(1080, 720))
        assertEquals(listOf("تلقائي", "1080p", "720p"), list.map { it.label })
        assertEquals(listOf("lody-1-0-a", "lody-1-0-h1080", "lody-1-0-h720"), list.map { it.id })
        // one declared resolution is shown alone; a stream with none says so
        assertEquals(listOf("800p"), LodyNetSourceProvider.qualityVariants(hls("a"), listOf(800)).map { it.label })
        assertEquals(listOf("جودة واحدة"), LodyNetSourceProvider.qualityVariants(mp4("b"), emptyList()).map { it.label })
        assertEquals(listOf("جودة واحدة"), LodyNetSourceProvider.qualityVariants(hls("c"), emptyList()).map { it.label })
    }

    @Test fun listIsNamedByQualityAndOrderedAutoFirst() {
        val s1 = LodyNetSourceProvider.qualityVariants(hls("lody-1-0"), listOf(1080, 720, 360))
        val s2 = LodyNetSourceProvider.qualityVariants(mp4("lody-2-0"), emptyList())
        val s3 = LodyNetSourceProvider.qualityVariants(hls("lody-3-0"), listOf(1080, 720))
        val out = LodyNetSourceProvider.arrange(listOf(s1, emptyList(), s2, s3))
        assertEquals("تلقائي", out.first().label)
        assertEquals("جودة واحدة", out.last().label)
        // never a host / player name; the same quality from another working server is a fallback, numbered by working order
        assertEquals(listOf("تلقائي", "تلقائي · سيرفر 3", "1080p", "1080p · سيرفر 3", "720p", "720p · سيرفر 3", "360p", "جودة واحدة"), out.map { it.label })
    }

    @Test fun episodeNumberFromTitle() {
        assertEquals(35, LodyNetSourceProvider.episodeNumber("مسلسل أمنية حب الموسم الثاني مترجم الحلقة 35"))
        assertNull(LodyNetSourceProvider.episodeNumber("مسلسل أمنية حب مترجم"))
    }

    @Test fun onlyIndianAsianTurkishWorksAskTheSite() {
        assertTrue(LodyNetSourceProvider.covers("hi", emptyList()))
        assertTrue(LodyNetSourceProvider.covers("en", listOf("IN")))
        assertTrue(LodyNetSourceProvider.covers("tr", emptyList()))
        assertFalse(LodyNetSourceProvider.covers("en", listOf("US")))
    }
}
