package com.alyoushw.watchhub.data

/**
 * Subtitle translation: switched off in the slim build (the on-device ML Kit translator and language detector added about
 * 65 MB). The working version is in archive/removed-features/CaptionTranslator.kt.txt.
 */
class CaptionTranslator : AutoCloseable {
    suspend fun translate(text: String, hint: String? = null, onPreparing: () -> Unit = {}): String =
        throw SourceException("ترجمة الترجمات غير متوفرة في هذه النسخة الخفيفة")

    override fun close() {}
}
