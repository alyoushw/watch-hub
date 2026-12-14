package com.alyoushw.watchhub.data

import com.alyoushw.watchhub.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import java.util.Base64
import java.time.LocalDate
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext

class AnimeifyException(message: String) : ApiException(message)

/** Stable identifiers only. Resolved CDN URLs are deliberately never persisted. */
@Serializable
data class AnimeEpisodeRef(
    val animeId: String,
    val malId: Int,
    val type: String,
    val season: Int,
    val episode: String,
    val server: String,
    val detailType: String = "anime",
    val detailId: Int = malId,
)

@Serializable
data class AnimeifyTitle(
    val id: String,
    val malId: Int?,
    val title: String,
    val type: String,
    val season: Int,
    val relation: String,
    val poster: String? = null,
    val status: String = "",
    val alternativeTitles: List<String> = emptyList(),
    /** Animeify's own rating of the title, when its answer carries one (out of [ratingOutOf]). */
    val rating: Double? = null,
    val ratingOutOf: Int = 10,
    val ratingCount: Int? = null,
)

/** A name people can read: the Arabic one, else the English one (Animeify's main title is usually the Japanese romaji). */
val AnimeifyTitle.displayName: String
    get() = alternativeTitles.firstOrNull { n -> n.any { it in '\u0600'..'\u06FF' } }
        ?: alternativeTitles.firstOrNull { n -> n != title && n.all { it.code < 0x2E80 } && n.count { it == ' ' } >= 1 && Regex("(?i)\\b(the|of|is|a|to|and|in|my|season|part)\\b").containsMatchIn(n) }
        ?: title

data class AnimeifyComment(val name: String, val body: String, val time: String, val likes: Int, val spoiler: Boolean, val replies: Int, val pinned: Boolean)
data class AnimeifyEpisode(val number: String, val extra: String = "")
data class AnimeifyServer(val key: String, val label: String, val value: String)
data class AnimeifyUpdate(val title: AnimeifyTitle, val episode: AnimeifyEpisode)
data class AnimeifyPage<T>(val items: List<T>, val nextFrom: Int, val hasMore: Boolean)

/** The owner's Animeify v3.2 API. Only catalogue/episode reads are used; no user account is needed. */
class AnimeifyApi(
    private val token: String = BuildConfig.ANIMEIFY_TOKEN,
    private val base: String = "https://animeify.net/animeify/apis_v4/",
    private val http: OkHttpClient = Net.streams.newBuilder().callTimeout(30, TimeUnit.SECONDS).build(),
) {
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun latestEpisodes(from: Int = 0): AnimeifyPage<AnimeifyUpdate> {
        val rows = post("episodes/load_latest_episodes.php", mapOf(
            "UserId" to "0", "Language" to "ar", "From" to from.coerceAtLeast(0).toString(),
        )) as JsonArray
        val updates = rows.mapNotNull { row ->
            val value = row as? JsonObject ?: return@mapNotNull null
            val anime = value["Anime"] as? JsonObject ?: return@mapNotNull null
            val episode = value["Episode"] as? JsonObject ?: return@mapNotNull null
            val title = titles(JsonArray(listOf(anime))).singleOrNull() ?: return@mapNotNull null
            if (title.type in setOf("MOVIE", "CARTOON")) return@mapNotNull null
            if (episode.text("AnimeID").let { it.isNotBlank() && it != title.id }) return@mapNotNull null
            val published = parseEpisodes(JsonArray(listOf(episode))).singleOrNull() ?: return@mapNotNull null
            AnimeifyUpdate(title, published)
        }.distinctBy { it.title.id to it.episode.number }
        return AnimeifyPage(updates, from + rows.size, rows.isNotEmpty())
    }

    suspend fun currentSeason(from: Int = 0): AnimeifyPage<AnimeifyTitle> {
        val today = LocalDate.now()
        val season = listOf("Winter", "Spring", "Summer", "Fall")[(today.monthValue - 1) / 3]
        val rows = post("anime/load_anime_list_v2.php", mapOf(
            "UserId" to "0", "Language" to "ar", "FilterType" to "PREMIERED",
            "FilterData" to "$season ${today.year}", "Type" to "SERIES", "From" to from.coerceAtLeast(0).toString(),
        )) as JsonArray
        return AnimeifyPage(titles(rows).filter { it.status == "AIRING" }, from + rows.size, rows.isNotEmpty())
    }

    suspend fun search(title: String, movie: Boolean): List<AnimeifyTitle> = titles(post(
        "anime/load_anime_list_v2.php", mapOf(
            "UserId" to "0", "Language" to "ar", "FilterType" to "SEARCH", "FilterData" to title,
            "Type" to if (movie) "MOVIE" else "SERIES", "From" to "0",
        ),
    ))

    suspend fun related(title: AnimeifyTitle): List<AnimeifyTitle> {
        if (title.relation.isBlank()) return listOf(title)
        return (listOf(title) + titles(post("anime/load_related_anime.php", mapOf(
            "UserId" to "0", "Language" to "ar", "RelationId" to title.relation, "RelatedId" to title.id,
        )))).distinctBy { it.id }.sortedWith(compareBy({ it.type != "SERIES" }, { it.season }, { it.title }))
    }

    /**
     * Animeify's own «الأكثر مشاهدة» (its explore page, the same lists its app shows: top watched anime / movies / episodes). The answer's
     * exact shape is not documented, so every anime object in it is read, keeping the list whose name says movies or series.
     */
    suspend fun mostWatched(movies: Boolean): List<AnimeifyTitle> {
        val found = LinkedHashMap<String, MutableList<AnimeifyTitle>>()
        fun walk(name: String, e: JsonElement?) {
            when (e) {
                is JsonArray -> {
                    val direct = titles(e)
                    val nested = titles(JsonArray(e.mapNotNull { (it as? JsonObject)?.get("Anime") }))
                    (direct + nested).takeIf { it.isNotEmpty() }?.let { found.getOrPut(name) { mutableListOf() }.addAll(it) }
                    if (direct.isEmpty() && nested.isEmpty()) e.forEach { walk(name, it) }
                }
                is JsonObject -> e.forEach { (k, v) -> walk(k, v) }
                else -> Unit
            }
        }
        val common = mapOf("UserId" to "0", "Language" to "ar", "From" to "0")
        runCatching { walk("explore", postAny("explore/loade_explore.php", common)) }
        if (!movies) runCatching { walk("episodes", postAny("explore/load_mw_episodes.php", common)) }
        val byName = found.entries.firstOrNull { (k, v) -> v.isNotEmpty() && (if (movies) k.contains("movie", true) else (k.contains("anime", true) || k.contains("series", true) || k == "episodes")) }?.value
        val all = byName ?: found.values.flatten()
        return all.filter { if (movies) it.type == "MOVIE" else it.type != "MOVIE" }.distinctBy { it.id }
    }

    /** Like [post], for answers whose shape is not fixed (an object or an array). */
    private suspend fun postAny(path: String, fields: Map<String, String>): JsonElement {
        if (token.isBlank()) throw AnimeifyException("مصدر Animeify غير مهيأ في هذه النسخة")
        val form = FormBody.Builder().apply { fields.forEach { (k, v) -> add(k, v) }; add("Token", token) }.build()
        val text = request(Request.Builder().url(base + path).post(form).build())
        return try { json.parseToJsonElement(text.trimStart('\uFEFF', ' ', '\r', '\n')) }
        catch (_: IllegalArgumentException) { throw AnimeifyException("ردّ مصدر Animeify ببيانات غير صالحة") }
    }

    /** Animeify's comments on a title, most liked first (name, text, when, likes; nothing else about the people). */
    suspend fun comments(animeId: String, from: Int = 0): List<AnimeifyComment> = (post(
        "comments/comments_loader.php", mapOf(
            "AnimeID" to animeId, "CommType" to "ANIME", "UserID" to "0", "Episode" to "0", "Language" to "ar",
            "From" to from.toString(), "OrderBy" to "Most_Popular", "ExcludedComments" to "",
        ),
    ) as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.mapNotNull { o ->
        fun t(k: String) = (o[k] as? JsonPrimitive)?.contentOrNull.orEmpty().trim()
        val body = t("CommBody").takeIf { it.isNotBlank() } ?: return@mapNotNull null
        val name = ((o["User"] as? JsonObject)?.get("FullName") as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
        AnimeifyComment(name.ifBlank { "مستخدم" }, body, t("CommTime"), t("LikesCount").toIntOrNull() ?: 0,
            t("Spoiler") == "1", t("RepliesCount").toIntOrNull() ?: 0, t("Pinned") == "1")
    }

    suspend fun episodes(id: String): List<AnimeifyEpisode> = parseEpisodes(post(
        "episodes/load_episodes.php", mapOf("AnimeID" to id),
    ))

    suspend fun servers(ref: AnimeEpisodeRef): List<AnimeifyServer> {
        val result = post("anime/load_servers.php", mapOf(
            "UserId" to "0", "AnimeId" to ref.animeId, "Episode" to ref.episode, "AnimeType" to ref.type,
        )) as? JsonObject ?: throw AnimeifyException("تعذّر قراءة سيرفرات الحلقة")
        return parseServers(result["CurrentEpisode"] as? JsonObject ?: return emptyList())
    }

    /** Refresh the server entry each time, including retries and resume after leaving the app. */
    suspend fun resolve(ref: AnimeEpisodeRef): String {
        val server = servers(ref).firstOrNull { it.key == ref.server }
            ?: throw AnimeifyException("السيرفر المختار غير متاح لهذه الحلقة؛ اختر سيرفراً آخر من صفحة الأنمي")
        return resolveServer(server)
    }

    /** One server already read from [servers]: its playable HTTPS link. */
    suspend fun resolveServer(server: AnimeifyServer): String {
        val value = server.value
        val url = when {
            value.toHttpUrlOrNull()?.encodedPath?.endsWith(".mp4", true) == true -> value
            server.key.startsWith("FR") -> {
                val page = fetch("https://www.mediafire.com/file/${safeId(value)}")
                mediaFireUrl(page) ?: throw AnimeifyException("تعذّر جلب رابط MediaFire؛ اختر سيرفراً آخر")
            }
            server.key.startsWith("SV") -> {
                val doc = Jsoup.parse(fetch("https://sendvid.com/embed/${safeId(value)}"))
                doc.selectFirst("source[src], video[src]")?.attr("src")
                    ?: throw AnimeifyException("تعذّر جلب رابط Sendvid؛ اختر سيرفراً آخر")
            }
            server.key == "OKLink" -> okVideoUrl(fetch("https://ok.ru/videoembed/${safeId(value)}"))
                ?: throw AnimeifyException("تعذّر جلب رابط OK؛ اختر سيرفراً آخر")
            else -> throw AnimeifyException("صيغة السيرفر غير مدعومة")
        }
        return url.toHttpUrlOrNull()?.takeIf { it.isHttps }?.toString()
            ?: throw AnimeifyException("لم يُرجع السيرفر رابط تشغيل HTTPS صالحاً")
    }

    private fun safeId(value: String): String {
        if (!value.matches(Regex("[A-Za-z0-9_-]{3,160}"))) throw AnimeifyException("معرّف السيرفر غير صالح")
        return value
    }

    private suspend fun post(path: String, fields: Map<String, String>): JsonElement {
        if (token.isBlank()) throw AnimeifyException("مصدر Animeify غير مهيأ في هذه النسخة")
        val form = FormBody.Builder().apply {
            fields.forEach { (k, v) -> add(k, v) }
            add("Token", token)
        }.build()
        val text = request(Request.Builder().url(base + path).post(form).build())
        val result = try { json.parseToJsonElement(text.trimStart('\uFEFF', ' ', '\r', '\n')) }
        catch (_: IllegalArgumentException) { throw AnimeifyException("ردّ مصدر Animeify ببيانات غير صالحة") }
        if (path == "anime/load_servers.php") {
            if (result !is JsonObject) throw AnimeifyException("تعذّر قراءة سيرفرات الحلقة")
        } else if (result !is JsonArray) {
            throw AnimeifyException("ردّ مصدر Animeify ببيانات غير صالحة")
        }
        return result
    }

    private suspend fun fetch(url: String): String = request(Request.Builder().url(url)
        // MediaFire serves an indirect mobile landing page to Android user agents. Use the
        // browser request contract used by Animeify's downloader to obtain the actual MP4 link.
        .header("User-Agent", BROWSER_AGENT).build())

    private suspend fun request(request: Request): String = withContext(Dispatchers.IO) {
        coroutineContext.ensureActive()
        try {
            http.newCall(request).execute().use { response ->
                if (!response.isSuccessful) throw AnimeifyException("مصدر الأنمي غير متاح (${response.code})")
                val body = response.body ?: throw AnimeifyException("لم تصل بيانات المصدر")
                // A malformed server must not allocate an unbounded response on the device.
                val source = body.source()
                if (source.request(4L * 1024 * 1024 + 1)) throw AnimeifyException("بيانات المصدر أكبر من الحد المسموح")
                val bytes = source.readByteArray()
                coroutineContext.ensureActive()
                bytes.toString(Charsets.UTF_8)
            }
        } catch (_: java.io.IOException) {
            throw AnimeifyException("تعذّر الاتصال بمصدر الأنمي، تحقق من الإنترنت وحاول مجدداً")
        }
    }

    companion object {
        private const val BROWSER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/83.0.4103.97 Safari/537.36"
        private fun JsonObject.text(key: String) = (get(key) as? JsonPrimitive)?.contentOrNull.orEmpty().trim()

        internal fun titles(element: JsonElement): List<AnimeifyTitle> = (element as? JsonArray).orEmpty()
            .mapNotNull { it as? JsonObject }.mapNotNull { o ->
                val id = o.text("AnimeId").ifBlank { o.text("anime_id") }
                if (id.isBlank()) return@mapNotNull null
                AnimeifyTitle(id, o.text("MalId_org").toIntOrNull() ?: o.text("MalId").toIntOrNull(),
                    o.text("EN_Title").ifBlank { o.text("AR_Title") }, o.text("Type").ifBlank { "SERIES" },
                    o.text("Season").toIntOrNull()?.coerceAtLeast(1) ?: 1, o.text("RelationId"),
                    o.text("Thumbnail").takeIf { it.isNotBlank() }?.let { name ->
                        "https://animeify.net/animeify/files/thumbnails/".toHttpUrlOrNull()!!.newBuilder().addPathSegment(name).build().toString()
                    }, o.text("Status"),
                    (listOf(o.text("JP_Title"), o.text("AR_Title"), o.text("Synonyms")) +
                        o.text("Synonyms").split(';', '|', '\n')).map { it.trim() }.filter { it.isNotBlank() }.distinct())
                    .let { t -> ownRating(o)?.let { (r, of) -> t.copy(rating = r, ratingOutOf = of, ratingCount = raters(o)) } ?: t }
            }.distinctBy { it.id }

        /** How many people gave each score 1..10 (rates_1..rates_10). */
        private fun votes(o: JsonObject): List<Int> = (1..10).map { o.text("rates_$it").toIntOrNull()?.coerceAtLeast(0) ?: 0 }

        private fun raters(o: JsonObject): Int? = votes(o).sum().takeIf { it > 0 }

        /** Animeify's own rating: the average of its users' scores out of 10 (its app works it out the same way). */
        private fun ownRating(o: JsonObject): Pair<Double, Int>? {
            val v = votes(o); val n = v.sum()
            if (n <= 0) return null
            // Shown with one decimal cut (not rounded), as Animeify shows it.
            return kotlin.math.floor(v.withIndex().sumOf { (i, c) -> (i + 1) * c.toDouble() } / n * 10) / 10 to 10
        }

        internal fun parseEpisodes(element: JsonElement): List<AnimeifyEpisode> = (element as? JsonArray).orEmpty()
            .mapNotNull { it as? JsonObject }.mapNotNull { o ->
                val number = o.text("Episode")
                if (number.toDoubleOrNull()?.let { it.isFinite() && it >= 0 } != true) return@mapNotNull null
                AnimeifyEpisode(number, o.text("ExtraEpisodes"))
            }.distinctBy { it.number }.sortedBy { it.number.toDouble() }

        internal fun parseServers(o: JsonObject): List<AnimeifyServer> = listOf(
            "FRFhdQ" to "MediaFire · FHD · MP4", "FRLink" to "MediaFire · HD · MP4",
            "FRLowQ" to "MediaFire · SD · MP4", "SVLink" to "Sendvid · HD",
            "SVLowQ" to "Sendvid · SD", "OKLink" to "OK · الجودة المتاحة",
        ).mapNotNull { (key, label) -> o.text(key).takeIf { it.isNotBlank() && it != "0" && it != "1" }
            ?.let { AnimeifyServer(key, label, it) } }

        internal fun mediaFireUrl(html: String): String? {
            val doc = Jsoup.parse(html)
            doc.selectFirst("a#downloadButton[href]")?.attr("href")?.takeIf { validMediaFireDownload(it) }?.let { return it }
            val encoded = doc.selectFirst("[data-scrambled-url]")?.attr("data-scrambled-url") ?: return null
            val decoded = runCatching { String(Base64.getDecoder().decode(encoded), Charsets.UTF_8) }.getOrNull()
            return decoded?.takeIf { validMediaFireDownload(it) }
        }

        private fun validMediaFireDownload(value: String): Boolean = value.toHttpUrlOrNull()?.let {
            it.isHttps && it.host.endsWith(".mediafire.com") && it.host.startsWith("download")
        } == true

        internal fun okVideoUrl(html: String): String? {
            val json = Json { ignoreUnknownKeys = true }
            for (element in Jsoup.parse(html).select("[data-options]")) {
                val url = runCatching {
                    val options = json.parseToJsonElement(element.attr("data-options")).jsonObject
                    val raw = options["flashvars"]?.jsonObject?.get("metadata")?.jsonPrimitive?.content ?: return@runCatching null
                    val videos = json.parseToJsonElement(raw).jsonObject["videos"]?.jsonArray.orEmpty()
                    videos.map { it.jsonObject }.lastOrNull()?.get("url")?.jsonPrimitive?.content
                }.getOrNull()
                if (url != null) return url
            }
            return null
        }
    }
}
