package com.alyoushw.watchhub.data

import android.content.Context
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * The goal clips and summaries found for each match, kept on the device (Last-Known-Good): a later feed that is empty,
 * partial, down or rate-limited NEVER removes a clip already found. A clip leaves only when it is proven gone (a
 * refresh from its source says it no longer exists AND its link no longer plays). A link that expired is renewed from
 * the source, the clip itself stays.
 */
object MatchVideoStore {
    private val mem = ConcurrentHashMap<String, List<MatchVideo>>()
    private val verified = ConcurrentHashMap<String, Long>()    // clip identity -> last time its link was seen working
    private var file: File? = null
    private var loaded = false
    private const val KEEP_MS = 60L * 86400_000L
    /** Plain-text log lines of what was kept, added or replaced (shown in diagnostics; never secrets). */
    val log = java.util.concurrent.ConcurrentLinkedDeque<String>()
    private fun note(s: String) { diag(s) }
    /** One diagnostic line (also in Logcat under «WatchHubClips»). Never holds a key or any secret: only counts, titles and reasons. */
    fun diag(s: String) {
        log.addFirst(java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.ENGLISH).format(java.util.Date()) + " " + s)
        while (log.size > 200) log.removeLast()
        runCatching { android.util.Log.d("WatchHubClips", s) }
    }

    /** The same clip, whatever link it has now: its embed id, or its publisher's time and headline. */
    fun identity(v: MatchVideo): String = v.embed ?: ((v.at?.toString() ?: "") + "|" + v.title.trim().lowercase().take(60))

    /**
     * Merges what a source returned now ([fresh]) into what was known ([old]). Pure function (tested).
     * - every old clip stays, even when [fresh] is empty;
     * - a clip in both takes the fresh link (that is how an expired link is renewed) but never an empty one;
     * - new clips are added.
     */
    fun merge(key: String, old: List<MatchVideo>, fresh: List<MatchVideo>, now: Long = System.currentTimeMillis()): List<MatchVideo> {
        val out = LinkedHashMap<String, MatchVideo>()
        old.forEach { out[identity(it)] = it }
        var added = 0; var renewed = 0
        for (f in fresh) {
            val id = identity(f)
            val o = out[id]
            if (o == null) { out[id] = f; added++ }
            else {
                val urls = if (f.urls.isNotEmpty()) f.urls else o.urls
                if (urls != o.urls) renewed++
                out[id] = f.copy(urls = urls, thumbnail = f.thumbnail ?: o.thumbnail, kind = f.kind.ifBlank { o.kind }, team = f.team.ifBlank { o.team },
                    commentator = f.commentator ?: o.commentator, nth = if (f.nth > 0) f.nth else o.nth, at = f.at ?: o.at)
            }
            verified[id] = now
        }
        if (fresh.isEmpty() && old.isNotEmpty()) note("$key: source returned no videos; kept ${old.size} stored")
        else if (added > 0 || renewed > 0) note("$key: +$added new, $renewed links renewed, ${out.size} stored")
        return out.values.toList()
    }

    fun init(c: Context) {
        if (file != null) return
        file = File(c.filesDir, "match-videos.json")
        load()
    }

    private fun load() {
        if (loaded) return
        loaded = true
        val f = file ?: return
        val root = runCatching { JSONObject(f.readText()) }.getOrNull() ?: return
        val now = System.currentTimeMillis()
        root.keys().forEach { k ->
            val o = root.optJSONObject(k) ?: return@forEach
            if (now - o.optLong("t") > KEEP_MS) return@forEach
            val a = o.optJSONArray("v") ?: return@forEach
            val fromDisk = (0 until a.length()).mapNotNull { i -> a.optJSONObject(i)?.let(::fromJson) }
            // (merged, not assigned: a clip read from a feed before this finished loading must stay)
            mem[k] = merge(k, fromDisk, mem[k].orEmpty())
        }
    }

    private fun toJson(v: MatchVideo) = JSONObject().put("title", v.title).put("thumb", v.thumbnail ?: "").put("urls", JSONArray(v.urls)).put("sec", v.seconds)
        .put("embed", v.embed ?: "").put("at", v.at ?: JSONObject.NULL).put("kind", v.kind).put("team", v.team).put("com", v.commentator ?: "").put("nth", v.nth)
    private fun fromJson(o: JSONObject) = MatchVideo(
        o.optString("title"), o.optString("thumb").ifBlank { null },
        o.optJSONArray("urls")?.let { a -> (0 until a.length()).map { a.optString(it) } }.orEmpty(), o.optInt("sec"),
        embed = o.optString("embed").ifBlank { null }, at = if (o.isNull("at")) null else o.optLong("at"), kind = o.optString("kind"),
        team = o.optString("team"), commentator = o.optString("com").ifBlank { null }, nth = o.optInt("nth"),
    )

    @Synchronized private fun persist() {
        val f = file ?: return
        runCatching {
            val root = JSONObject()
            mem.forEach { (k, list) -> root.put(k, JSONObject().put("t", System.currentTimeMillis()).put("v", JSONArray(list.map(::toJson)))) }
            f.writeText(root.toString())
        }
    }

    /** What is known now for a match (slug|id) merged with what the sources just returned; stored for next time. */
    @Synchronized fun update(key: String, fresh: List<MatchVideo>): List<MatchVideo> {
        val merged = merge(key, mem[key].orEmpty(), fresh)
        if (merged != mem[key]) { mem[key] = merged; persist() }
        return merged
    }
    fun known(key: String): List<MatchVideo> = mem[key].orEmpty()

    private val http = OkHttpClient.Builder().callTimeout(8, TimeUnit.SECONDS).followRedirects(true).build()
    /** Does this link still answer? (A range request for a file, a plain request for a playlist.) */
    fun playable(url: String): Boolean = runCatching {
        http.newCall(Request.Builder().url(url).header("Range", "bytes=0-1").build()).execute().use { it.isSuccessful }
    }.getOrDefault(false)

    sealed interface Resolved { data class Ok(val video: MatchVideo, val renewed: Boolean) : Resolved; data object Gone : Resolved }

    /**
     * Before a clip plays: its link is checked; when it no longer answers, the clip is looked up again at its source
     * ([refresh] returns the match's current clips) and the new link used. «Gone» only when the source does not give
     * it back either and the old link is dead.
     */
    suspend fun resolve(v: MatchVideo, onRestoring: () -> Unit = {}, refresh: suspend () -> List<MatchVideo>): Resolved {
        if (v.urls.isEmpty()) return Resolved.Ok(v, false)
        val first = v.urls.first()
        if (playable(first)) { verified[identity(v)] = System.currentTimeMillis(); return Resolved.Ok(v, false) }
        onRestoring()
        val again = runCatching { refresh() }.getOrDefault(emptyList()).firstOrNull { identity(it) == identity(v) && it.urls.isNotEmpty() }
        if (again != null && playable(again.urls.first())) { note("link renewed: ${v.title.take(40)}"); return Resolved.Ok(again, true) }
        if (v.urls.drop(1).any(::playable)) return Resolved.Ok(v, false)
        note("link dead and not given back by its source: ${v.title.take(40)}")
        return Resolved.Gone
    }
}
