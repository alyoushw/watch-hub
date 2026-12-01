package com.alyoushw.watchhub.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * English → Arabic translation of stories, reviews and biographies. The on-device ML Kit translator was removed from the
 * slim build (about 60 MB), so this asks Google's public translate endpoint (no key, no app size) and keeps every result on
 * the phone, so each text is translated once. Needs the internet the first time; a failure just shows the original.
 */
object ArabicTranslator {
    private val client = OkHttpClient.Builder().callTimeout(20, TimeUnit.SECONDS).build()
    private val memory = ConcurrentHashMap<String, String>()
    @Volatile private var prefs: android.content.SharedPreferences? = null

    fun init(c: Context) { if (prefs == null) prefs = c.getSharedPreferences("translations_ar", Context.MODE_PRIVATE) }

    private fun key(text: String): String =
        MessageDigest.getInstance("SHA-1").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }

    /** Drops wiki headings such as "== Early life ==" and tidies blank lines. */
    fun clean(text: String): String =
        text.replace(Regex("(?m)^\\s*=+\\s*[^=\\n]+?\\s*=+\\s*$"), "").replace(Regex("\\n{3,}"), "\n\n").trim()

    /** True for a name written in Korean / Japanese / Chinese / Cyrillic etc. (not Arabic, not Latin). */
    fun isForeignScript(s: String): Boolean =
        s.any { it.isLetter() && it.code > 0x24F && it !in '\u0600'..'\u06FF' } && s.none { it in '\u0600'..'\u06FF' }

    fun cached(text: String): String? {
        val k = key(clean(text))
        return memory[k] ?: prefs?.getString(k, null)?.also { memory[k] = it }
    }

    suspend fun translate(text: String): String? {
        val src = clean(text)
        if (src.isBlank()) return null
        cached(text)?.let { return it }
        val out = withContext(Dispatchers.IO) {
            runCatching {
                // Long texts go in pieces cut at paragraph / sentence ends.
                val parts = chunks(src).map { piece -> oneCall(piece) ?: return@runCatching null }
                parts.joinToString("")
            }.getOrNull()
        }?.takeIf { it.isNotBlank() } ?: return null
        val k = key(src)
        memory[k] = out
        prefs?.edit()?.putString(k, out)?.apply()
        return out
    }

    private fun chunks(text: String, max: Int = 1500): List<String> {
        val out = ArrayList<String>()
        val sb = StringBuilder()
        // Keep the separators so paragraphs stay as they were.
        for (piece in Regex("(?<=[.!?\\n])").split(text)) {
            if (sb.length + piece.length > max && sb.isNotEmpty()) { out += sb.toString(); sb.clear() }
            sb.append(piece)
            while (sb.length > max) { out += sb.substring(0, max); sb.delete(0, max) }
        }
        if (sb.isNotEmpty()) out += sb.toString()
        return out
    }

    private fun oneCall(q: String): String? {
        val url = "https://translate.googleapis.com/translate_a/single".toHttpUrl().newBuilder()
            .addQueryParameter("client", "gtx").addQueryParameter("sl", "auto").addQueryParameter("tl", "ar")
            .addQueryParameter("dt", "t").build()
        val body = okhttp3.FormBody.Builder().add("q", q).build()
        client.newCall(Request.Builder().url(url).post(body).build()).execute().use { r ->
            if (!r.isSuccessful) return null
            val arr = JSONArray(r.body?.string() ?: return null).optJSONArray(0) ?: return null
            val sb = StringBuilder()
            for (i in 0 until arr.length()) sb.append(arr.optJSONArray(i)?.optString(0).orEmpty())
            return sb.toString().takeIf { it.isNotBlank() }
        }
    }
}
