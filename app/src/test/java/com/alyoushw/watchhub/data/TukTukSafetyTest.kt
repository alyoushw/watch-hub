package com.alyoushw.watchhub.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TukTukSafetyTest {
    @Test fun bigwarpIsBlockedEverywhere() {
        assertTrue(BlockedSources.blockedName("640p (source) · bigwarp"))
        assertTrue(BlockedSources.blockedName("BigWarp"))
        assertTrue(BlockedSources.blockedUrl("https://bigwarp.io/e/abc123"))
        assertTrue(BlockedSources.blocked("سيرفر", "https://www.bigwarp.pro/x"))
        assertFalse(BlockedSources.blocked("mixdrop", "https://mixdrop.top/e/abc"))
        assertFalse(BlockedSources.blocked("TukTukVIP", "https://megatuktuk.top/iframe/1"))
    }

    private fun q(country: String?, year: Int = 2019, imdb: String? = null) =
        SourceQuery(MediaType.TV, 1, "The Good Doctor", year, 1, 1, imdb, "The Good Doctor", seasonYear = year, country = country)

    @Test fun imdbDecidesWhenBothHaveOne() {
        assertTrue(TukTukPageCheck.accepts(q("KR", imdb = "tt6470478"), listOf("tt6470478"), "x", "u"))
        assertFalse(TukTukPageCheck.accepts(q("KR", imdb = "tt6470478"), listOf("tt0000001"), "x", "u"))
    }

    @Test fun sameNameDifferentCountryIsRejected() {
        val american = "مسلسل The Good Doctor الموسم الاول البلد: امريكا السنة: 2017"
        val korean = "مسلسل Good Doctor الموسم الاول البلد: كوريا الجنوبية السنة: 2013"
        // the Korean version asked for (2013): the American page is not it
        assertFalse(TukTukPageCheck.accepts(q("KR", 2013), emptyList(), american, "https://t/series-the-good-doctor-s01-e01/"))
        assertTrue(TukTukPageCheck.accepts(q("KR", 2013), emptyList(), korean, "https://t/series-good-doctor/"))
        assertTrue(TukTukPageCheck.accepts(q("US", 2017), emptyList(), american, "https://t/series-the-good-doctor-s01-e01/"))
    }

    @Test fun wrongYearIsRejectedAndUnlabelledCountryIsNotJudged() {
        assertFalse(TukTukPageCheck.accepts(q("KR", 2013), emptyList(), "فيلم 1999", "https://t/x-1999/"))
        assertTrue(TukTukPageCheck.accepts(q("KR", 2013), emptyList(), "مسلسل كوري وامريكي مشابه 2013", "https://t/x/"))
    }
}
