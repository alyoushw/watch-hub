package com.alyoushw.watchhub.data

import org.junit.Assert.*
import org.junit.Test

/** The widget / notification link: a request for a match is never mistaken for another, and asking twice opens twice. */
class MatchLinksTest {
    @Test fun requestCarriesLeagueAndMatchAndIsSplitBack() {
        val r = MatchLinks.request("esp.1", "740123")
        assertEquals("esp.1" to "740123", MatchLinks.split(r))
    }

    @Test fun theSameMatchAskedTwiceIsTwoRequests() {
        val a = MatchLinks.request("esp.1", "740123"); Thread.sleep(1)
        val b = MatchLinks.request("esp.1", "740123")
        assertNotEquals(a, b)
    }

    @Test fun twoMatchesGiveTwoDifferentRequests() {
        assertNotEquals(MatchLinks.split(MatchLinks.request("esp.1", "1")), MatchLinks.split(MatchLinks.request("esp.1", "2")))
    }

    @Test fun aBrokenRequestIsRefusedNotGuessed() {
        assertNull(MatchLinks.split("esp.1"))
        assertNull(MatchLinks.split("esp.1||5"))
    }
}
