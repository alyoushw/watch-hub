package com.alyoushw.watchhub.data

import com.alyoushw.watchhub.data.CareerLogic.NOW
import com.alyoushw.watchhub.data.CareerLogic.Stint
import org.junit.Assert.*
import org.junit.Test

/** Moussa Diaby's real ESPN history: Al Ittihad «2024-2027» (a planned end) and Leverkusen «2019-2023, 2026-CURRENT». */
class CareerLogicTest {
    private fun espn(): List<Stint> {
        val rows = listOf("Al Ittihad" to "2024-2027", "Bayer Leverkusen" to "2019-2023, 2026-CURRENT", "Aston Villa" to "2023-2024",
            "Paris Saint-Germain" to "2018-2019", "Crotone" to "2017-2018")
        return rows.flatMap { (club, seasons) -> CareerLogic.parseSeasons(seasons).map { (s, e) -> Stint(club, club, null, s, e) } } +
            listOf(Stint("France", "France", null, 2019, 2022, national = true), Stint("France", "France", null, 2023, 2024, national = true))
    }

    @Test fun seasonsAreSplitIntoSeparateStints() {
        assertEquals(listOf(2019 to 2023, 2026 to NOW), CareerLogic.parseSeasons("2019-2023, 2026-CURRENT"))
    }

    @Test fun diabyIsAtLeverkusenNowAndLeftIttihadWhenHeJoinedThem() {
        val (clubs, nat) = CareerLogic.normalize(espn(), 2026, "Bayer Leverkusen", "باير ليفركوزن", null)
        val s = clubs.map { "${it.key} ${it.start}-${if (it.ongoing) "now" else it.end}" }
        assertEquals(listOf("Crotone 2017-2018", "Paris Saint-Germain 2018-2019", "Bayer Leverkusen 2019-2023", "Aston Villa 2023-2024", "Al Ittihad 2024-2026", "Bayer Leverkusen 2026-now"), s)
        assertEquals(1, clubs.count { it.ongoing })
        assertEquals(2, nat.size)
    }

    @Test fun aPlannedEndInTheFutureIsNeverShown() {
        val (clubs, _) = CareerLogic.normalize(listOf(Stint("Al Hilal", "Al Hilal", null, 2023, 2029)), 2026, "Al Hilal", "الهلال", null)
        assertTrue(clubs[0].ongoing); assertNull(clubs[0].end)
    }

    @Test fun whenTheSourceSaysAnotherClubNowItIsAddedAndTheOldStintIsNotNow() {
        val (clubs, _) = CareerLogic.normalize(listOf(Stint("Al Ittihad", "Al Ittihad", null, 2024, 2027)), 2026, "Bayer Leverkusen", "باير ليفركوزن", null)
        assertFalse(clubs[0].ongoing); assertTrue(clubs[1].ongoing); assertEquals("Bayer Leverkusen", clubs[1].key)
    }

    @Test fun twoSpellingsOfTheSameClubAreTheSameClub() {
        assertTrue(CareerLogic.sameClub("Bayer 04 Leverkusen", "Bayer Leverkusen"))
        assertFalse(CareerLogic.sameClub("Manchester City", "Manchester United"))
    }

    @Test fun nationalTeamsAreRecognised() {
        assertTrue(CareerLogic.isNational("France U21", "France")); assertTrue(CareerLogic.isNational("France", "France")); assertFalse(CareerLogic.isNational("Aston Villa", "France"))
    }

    @Test fun aNationalTeamIsRecognisedWhateverThePlayersNationality() {
        // Laporte (Spanish) played for France; Slonina's country is «USA» in one source and «United States» in the other
        assertTrue(CareerLogic.isNational("France", "Spain")); assertTrue(CareerLogic.isNational("United States", "USA")); assertTrue(CareerLogic.isNational("Congo DR", null))
        assertTrue(CareerLogic.isNational("Ivory Coast", "France")); assertTrue(CareerLogic.isNational("Republic of Ireland", null))
        assertFalse(CareerLogic.isNational("Athletic Club", "Spain")); assertFalse(CareerLogic.isNational("AS Monaco", "France"))
    }

    @Test fun anAloanDoesNotEndTheParentClubStint() {
        val (clubs, _) = CareerLogic.normalize(listOf(Stint("A", "A", null, 2020, null), Stint("B", "B", null, 2022, 2023, loan = true)), 2026, "A", "A", null)
        assertNull(clubs.first { it.key == "A" }.end)
    }
}
