package com.alyoushw.watchhub.data

/**
 * English → Arabic translation of stories and reviews: switched off in the slim build (the on-device ML Kit translator
 * added about 60 MB). Texts are shown in their original language. The working version is in
 * archive/removed-features/ArabicTranslator.kt.txt.
 */
object ArabicTranslator {
    fun cached(text: String): String? = null

    suspend fun translate(text: String): String? = null
}
