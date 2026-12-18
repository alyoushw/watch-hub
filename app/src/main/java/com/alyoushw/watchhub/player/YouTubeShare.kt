package com.alyoushw.watchhub.player

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.widget.Toast

/** Share → «افتح في Watch Hub»: a YouTube video from any app opens in the app's YouTube page. */
class YouTubeShareActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val url = firstUrl(intent?.getStringExtra(Intent.EXTRA_TEXT) ?: intent?.dataString)
        if (url != null && youTubeVideo(url) != null) {
            runCatching { YouTubeTvActivity.open(this, url) }
        } else {
            runCatching { Toast.makeText(this, "هذا مو رابط مقطع يوتيوب", Toast.LENGTH_LONG).show() }
        }
        finish()
    }
}

/** The first web link in shared text (apps often share «title + link»). */
internal fun firstUrl(text: String?): String? {
    if (text.isNullOrBlank()) return null
    val m = Regex("""https?://[^\s<>"']+""").find(text) ?: return null
    return m.value.trimEnd('.', ',', ')', '،')
}

/** A YouTube video id and start second from any YouTube link (watch, youtu.be, shorts, live, embed), or null. */
internal fun youTubeVideo(url: String): Pair<String, Int>? {
    val u = try { android.net.Uri.parse(url) } catch (_: Exception) { return null }
    return youTubeVideo(u.host.orEmpty(), u.path.orEmpty(), u.getQueryParameter("v"), u.getQueryParameter("t") ?: u.getQueryParameter("start"))
}

internal fun youTubeVideo(host: String, path: String, v: String?, t: String?): Pair<String, Int>? {
    val h = host.lowercase().removePrefix("www.").removePrefix("m.").removePrefix("music.")
    val segs = path.split('/').filter { it.isNotEmpty() }
    val id = when {
        h == "youtu.be" -> segs.firstOrNull()
        h == "youtube.com" || h == "youtube-nocookie.com" -> when {
            !v.isNullOrBlank() -> v
            segs.size >= 2 && segs[0] in setOf("shorts", "live", "embed", "v") -> segs[1]
            else -> null
        }
        else -> null
    } ?: return null
    if (!Regex("[A-Za-z0-9_-]{6,20}").matches(id)) return null
    return id to startSeconds(t)
}

/** «90», «90s», «1m30s», «1h2m3s» → seconds. */
internal fun startSeconds(t: String?): Int {
    if (t.isNullOrBlank()) return 0
    t.toIntOrNull()?.let { return it.coerceAtLeast(0) }
    var total = 0; var any = false
    for (m in Regex("""(\d+)([hms])""").findAll(t.lowercase())) {
        val n = m.groupValues[1].toIntOrNull() ?: continue
        total += when (m.groupValues[2]) { "h" -> n * 3600; "m" -> n * 60; else -> n }; any = true
    }
    return if (any) total else 0
}

/** The video's address in YouTube's look [look] (0 regular, 1 TV, 2 phone); other links stay as they are. */
internal fun youTubeWatchUrl(url: String, look: Int): String {
    // A search («ابحث عن الإعلان في يوتيوب») opens in the look in use.
    Regex("""[?&]search_query=([^&#]+)""").find(url)?.let { m ->
        val q = m.groupValues[1]
        return when (look) {
            1 -> "https://www.youtube.com/tv#/search?q=$q"
            0 -> "https://www.youtube.com/results?search_query=$q"
            else -> "https://m.youtube.com/results?search_query=$q"
        }
    }
    val (id, t) = youTubeVideo(url) ?: return url
    val start = if (t > 0) "&t=${t}s" else ""
    return when (look) {
        1 -> "https://www.youtube.com/tv#/watch?v=$id" + (if (t > 0) "&t=$t" else "")
        0 -> "https://www.youtube.com/watch?v=$id$start"
        else -> "https://m.youtube.com/watch?v=$id$start"
    }
}

/**
 * Where the car resumes YouTube when it starts: the last video at the second it reached, while it is recent
 * (a day) and not already finished; null opens YouTube's home as before.
 */
internal fun youTubeResumeUrl(id: String?, seconds: Double, duration: Double, savedAt: Long, now: Long): String? {
    if (id.isNullOrBlank() || !Regex("[A-Za-z0-9_-]{6,20}").matches(id)) return null
    if (savedAt <= 0 || now - savedAt > 24 * 3_600_000L || now < savedAt) return null
    // Over (or within its last 20 s): nothing to resume.
    if (duration > 0 && seconds >= duration - 20) return null
    val t = if (duration > 0 && seconds >= 10) seconds.toInt() - 3 else 0
    return "https://www.youtube.com/watch?v=$id" + if (t > 0) "&t=${t}s" else ""
}
