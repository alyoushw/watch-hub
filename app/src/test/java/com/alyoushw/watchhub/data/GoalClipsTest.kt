package com.alyoushw.watchhub.data

import com.alyoushw.watchhub.ui.GoalRef
import com.alyoushw.watchhub.ui.assignClips
import org.junit.Assert.*
import org.junit.Test

/** Regression tests for the goal clips: what a headline is, what is kept, and which clip goes with which goal. Real ESPN headlines. */
class GoalClipsTest {
    private val clubs = listOf("Arsenal", "Manchester City", "Man City")

    @Test fun realHeadlinesAreToldApart() {
        assertEquals("goal", ClipKind.classify("Gol do Arsenal! Kai Havertz recebe de Merino, cabeceia e deixa tudo igual contra o Manchester City", 51, true, clubs))
        assertEquals("goal", ClipKind.classify("¡Gran definición de Enzo Fernández para el 2-1 de Manchester City!", 112, true, clubs))
        assertEquals("goal", ClipKind.classify("¡Sufre Poch! Doblete de Wilson para el 2-0 del Brentford", 87, true))
        assertEquals("goal", ClipKind.classify("¡Era para el otro lado! Frimpong marcó en contra y puso el 1-1 de Everton", 73, true))
        // a goal ruled out by VAR, a penalty debate, a miss, a save, an interview, studio talk: never a goal clip
        assertEquals("other", ClipKind.classify("Gol anulado do Arsenal! Kai Havertz abre o placar contra o City, mas arbitragem aponta impedimento", 45, true, clubs))
        assertEquals("other", ClipKind.classify("Pênalti? Bola toca na mão de Gyokeres, mas VAR manda seguir: veja o lance polêmico", 30, true, clubs))
        assertEquals("other", ClipKind.classify("¡A punto! Kylian Mbappé se pierde el empate", 15, true))
        assertEquals("other", ClipKind.classify("Burley slams 'ridiculous' handball decision in Arsenal-Man City draw", 143, false, clubs))
        assertEquals("other", ClipKind.classify("\"Ya se han pasado y han agotado las remontadas\": el aviso de Rodri tras el triunfo", 139, true, clubs))
    }

    @Test fun summariesAreFoundWhetherOrNotTheGoalsAre() {
        assertEquals("summary", ClipKind.classify("En un partido con mucha polémica, Arsenal igualó 2-2 contra el City", 380, true, clubs))
        assertEquals("summary", ClipKind.classify("Everton y Liverpool quedaron a mano en el Derbi de Merseyside", 131, true, listOf("Liverpool", "Everton")))
    }

    private fun clip(title: String, at: Long, kind: String = "goal") = MatchVideo(title, null, listOf("https://v/${title.hashCode()}.mp4"), 50, at = at, kind = kind)
    private val kickoff = 1795969800000L  // 2026-11-29T16:30Z
    private fun t(hh: Int, mm: Int) = kickoff + ((hh - 16) * 60L + (mm - 30)) * 60_000L

    @Test fun arsenalCityEachGoalGetsItsOwnClipAndTheVarOneIsNeverUsed() {
        val goals = listOf(GoalRef(true, "Erling Haaland", "34'", "away"), GoalRef(true, "Kai Havertz", "40'", "home"), GoalRef(true, "Enzo Fernández", "48'", "away"), GoalRef(true, "Jurriën Timber", "83'", "home"))
        val vids = listOf(
            clip("Gol anulado do Arsenal! Kai Havertz abre o placar contra o City, mas arbitragem aponta impedimento", t(16, 43), "other"),
            clip("Gol do Manchester City! Gvardiol faz jogadaça, dá caneta, cruza para o Haaland marcar e abrir o placar contra o Arsenal", t(17, 8)),
            clip("Gol do Arsenal! Kai Havertz recebe de Merino, cabeceia e deixa tudo igual contra o Manchester City", t(17, 13)),
            clip("Gol do Manchester City! Bouaddi faz jogadaça, toca para Enzo Fernández, que marca na saída do goleiro e amplia contra o Arsenal", t(17, 39)),
            clip("Gol do Arsenal! Após escanteio, Timber aproveita sobra e deixa tudo igual contra o City", t(18, 15)),
            clip("En un partido con mucha polémica, Arsenal igualó 2-2 contra el City", t(18, 41), "summary"),
        )
        val out = assignClips(goals, vids, kickoff)
        assertTrue(out[0]!!.title.contains("Haaland")); assertTrue(out[1]!!.title.contains("Havertz") && !out[1]!!.title.contains("anulado"))
        assertTrue(out[2]!!.title.contains("Enzo")); assertTrue(out[3]!!.title.contains("Timber"))
        assertEquals(4, out.filterNotNull().distinct().size)
    }

    @Test fun anEmptyOrPartialFeedNeverRemovesAStoredClip() {
        val a = clip("Gol do Arsenal! Havertz", t(17, 13)); val b = clip("Gol do City! Haaland", t(17, 8))
        val stored = MatchVideoStore.merge("k", emptyList(), listOf(a, b))
        assertEquals(2, MatchVideoStore.merge("k", stored, emptyList()).size)                 // the feed answered nothing
        assertEquals(2, MatchVideoStore.merge("k", stored, listOf(a)).size)                   // the feed answered part
    }

    @Test fun anExpiredLinkIsRenewedButNeverBlanked() {
        val old = clip("Gol do Arsenal! Havertz", t(17, 13))
        val stored = MatchVideoStore.merge("k", emptyList(), listOf(old))
        val renewed = MatchVideoStore.merge("k", stored, listOf(old.copy(urls = listOf("https://v/new.mp4"))))
        assertEquals(listOf("https://v/new.mp4"), renewed[0].urls)
        val blank = MatchVideoStore.merge("k", renewed, listOf(old.copy(urls = emptyList(), team = "")))
        assertEquals(listOf("https://v/new.mp4"), blank[0].urls)
    }
}
