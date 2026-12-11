package com.alyoushw.watchhub.ui

/** Arabic letters in the name. */
internal fun hasArabic(s: String): Boolean = s.any { it in '؀'..'ۿ' }

/** A name in Latin letters (English, Spanish, romaji…), not Arabic, Japanese, Chinese or Korean. */
internal fun isLatinName(s: String): Boolean =
    s.any { it in 'A'..'Z' || it in 'a'..'z' } && !hasArabic(s) &&
        s.none { it.code in 0x3040..0x30FF || it.code in 0x4E00..0x9FFF || it.code in 0xAC00..0xD7AF }

/**
 * The name to show under a work's name in the other language: English under an Arabic name, Arabic under an English
 * one. The first of [candidates] that fits; null when none does or it is the same name.
 */
internal fun secondName(main: String?, vararg candidates: String?): String? {
    val m = main?.trim().orEmpty()
    if (m.isEmpty()) return null
    val wantArabic = !hasArabic(m)
    val mk = nameKey(m)
    return candidates.asSequence().filterNotNull().map { it.trim() }.filter { it.isNotEmpty() }
        .firstOrNull { c -> (if (wantArabic) hasArabic(c) else isLatinName(c)) && nameKey(c) != mk }
}

private fun nameKey(s: String) = s.lowercase().filter { it.isLetterOrDigit() }
