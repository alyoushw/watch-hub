package com.alyoushw.watchhub.data

import java.text.Normalizer

/**
 * What a video from a feed is, judged from its headline, its length and the two clubs: a goal, the match summary, or
 * something else (a near miss, a goal ruled out by VAR, studio talk, an interview, a preview). Pure logic, so it is
 * tested without a phone.
 */
object ClipKind {
    private fun plain(s: String) = Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").lowercase()

    // A goal ruled out, a miss, a save, a debate: never the clip of a real goal (checked first for short clips).
    private val NOT_A_GOAL = Regex(
        "anulad|anulou|invalid|impedimento|offside|fuera de juego|posicion adelantada|no cuenta|no valid|pen[a]?lti\\?|penal\\?|\\bvar\\b|polemic|mao de|na mao|mano de|" +
            "perdeu|perdio|perdona|se pierde|pierde |erra\\b|desperdic|desperdici|fallo|falla|salva|ataja|defende|defesa|trave|poste|larguero|travesano|chance|casi |quase|" +
            "a punto|prueba a porteria|cai na area|pede penal|reclama|rola a bola|previa|pre-partido|antes del|prevision|palpite|escalac|alineacion|entrevista|conferencia|" +
            "expulsad|expulso|sees red|sent off|tarjeta|cartao|amarela|amarilla",
    )
    private val GOAL = Regex(
        "\\bgol\\b|gol do|gol de|golazo|golaco|goal|gran definicion|abre el marcador|abre o placar|puso el|puso a|marco |marcou|marcar|marca |anoto|anota|" +
            "descuenta|amplia|estufa|decreta|sella|firma el|empata el|iguala el|hizo el|converte|converteu|doblete|dobradinha|a la red|define con|para el \\d-\\d|" +
            "\\blead\\b|equali[sz]|\\bscores?\\b|\\bnets?\\b|\\bbrace\\b|hat-?trick|slots?\\b|ve puerta",
    )

    /** True when the headline names one of the clubs (any word of a name that is 4+ letters long). */
    fun namesClub(headline: String, clubs: List<String>): Boolean {
        val t = plain(headline)
        return clubs.any { c -> plain(c).split(Regex("[^a-z0-9]+")).any { it.length >= 4 && it !in COMMON && t.contains(it) } }
    }
    private val COMMON = setOf("club", "city", "town", "real", "athletic", "sporting", "deportivo", "union")

    /**
     * "goal", "summary" or "other". [latin]: a Spanish / Portuguese ESPN headline (the English feed has studio talk,
     * and for some leagues real clips). [clubs]: names of the two clubs, so an interview or a news item is not a summary.
     */
    fun classify(headline: String, seconds: Int, latin: Boolean, clubs: List<String> = emptyList()): String {
        val t = plain(headline)
        val vetoed = NOT_A_GOAL.containsMatchIn(t)
        // A long video that names a club and is no single goal is the match recap (goal clips never run this long).
        if (latin && seconds >= 250 && (clubs.isEmpty() || namesClub(headline, clubs))) return "summary"
        if (!vetoed && seconds in 1..170 && GOAL.containsMatchIn(t)) return "goal"
        if (latin && seconds >= 100 && !vetoed && (clubs.isEmpty() || namesClub(headline, clubs)) && !GOAL.containsMatchIn(t)) return "summary"
        return "other"
    }
}
