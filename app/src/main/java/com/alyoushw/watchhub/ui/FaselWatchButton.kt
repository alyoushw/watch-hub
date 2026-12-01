package com.alyoushw.watchhub.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.alyoushw.watchhub.data.MediaType
import com.alyoushw.watchhub.data.WatchEntry
import com.alyoushw.watchhub.player.PlayerActivity
import com.alyoushw.watchhub.player.QueueItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

private object FaselApi {
    private const val base = "https://faselhd-api-xdl2.onrender.com"
    private val cookies = java.util.concurrent.ConcurrentHashMap<String, okhttp3.Cookie>()
    private val cookieJar = object : okhttp3.CookieJar {
        override fun saveFromResponse(url: okhttp3.HttpUrl, received: List<okhttp3.Cookie>) {
            for (cookie in received) {
                cookies["${cookie.domain}:${cookie.path}:${cookie.name}"] = cookie
            }
        }
        override fun loadForRequest(url: okhttp3.HttpUrl): List<okhttp3.Cookie> = cookies.values.filter { it.expiresAt > System.currentTimeMillis() && it.matches(url) }
    }
    private val http = OkHttpClient.Builder().cookieJar(cookieJar).followSslRedirects(false)
        .callTimeout(60, TimeUnit.SECONDS).readTimeout(45, TimeUnit.SECONDS).build()
    fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")
    suspend fun read(path: String, isPost: Boolean = false): String = withContext(Dispatchers.IO) {
        val request = Request.Builder().url(base + path).apply { if (isPost) post(ByteArray(0).toRequestBody()) }.build()
        http.newCall(request).execute().use { r ->
            if (!r.isSuccessful) throw IllegalStateException("تعذر الوصول للمصدر (${r.code})")
            r.body?.string() ?: throw IllegalStateException("رد المصدر فارغ")
        }
    }
    suspend fun nativeStreams(itemId: String, candidate: JSONObject): List<JSONObject> = withContext(Dispatchers.IO) {
        val remote = try {
            val response = JSONObject(read("/api/v1/watch/$itemId/resolve?source_id=${encode(candidate.getString("id"))}", isPost = true))
            list(response.optJSONArray("sources") ?: JSONArray())
        } catch (e: CancellationException) { throw e } catch (_: Exception) { emptyList() }
        suspend fun usable(stream: JSONObject): Boolean {
            val type = if (stream.optString("transport") == "hls") com.alyoushw.watchhub.data.SourceTransport.HLS else com.alyoushw.watchhub.data.SourceTransport.MP4
            val headers = stream.optString("referer").takeIf { it.startsWith("https://") }?.let { mapOf("Referer" to it) }.orEmpty()
            return com.alyoushw.watchhub.data.StreamProbe(http).compatible(
                com.alyoushw.watchhub.data.SourceVariant("native", "مباشر", stream.optString("url"), type, headers))
        }
        val verified = remote.filter { it.optString("transport") in setOf("video", "hls") && usable(it) }
        if (verified.isNotEmpty()) return@withContext verified
        // Generate device-bound provider sessions on the device, using normal published pages.
        // No external player, hidden browser, script execution or challenge bypass is used.
        val embed = candidate.optString("embed_url")
        if (!embed.startsWith("https://")) return@withContext emptyList()
        val request = Request.Builder().url(embed).header("Referer", "https://faselhd.courses/").build()
        val html = http.newCall(request).execute().use { r ->
            if (!r.isSuccessful) return@withContext emptyList()
            val source = r.body?.source() ?: return@withContext emptyList()
            if (source.request(1_000_001)) return@withContext emptyList()
            source.readUtf8()
        }.replace("\\/", "/")
        val document = org.jsoup.Jsoup.parse(html, embed)
        val urls = document.select("video[src], video source[src]").map { it.absUrl("src") }.toMutableList()
        val pattern = Regex("""["']?(?:file|src)["']?\s*:\s*["'](https://[^"'\s<>]+\.(?:mp4|m3u8)(?:\?[^"'\s<>]*)?)["']""", RegexOption.IGNORE_CASE)
        urls.addAll(pattern.findAll(html).map { it.groupValues[1] }.toList())
        val result = mutableListOf<JSONObject>()
        for (url in urls.distinct().take(6)) {
            if (!url.startsWith("https://")) continue
            val hls = url.substringBefore('?').endsWith(".m3u8", true)
            val stream = JSONObject().put("url", url).put("referer", embed).put("provider", candidate.optString("provider"))
                .put("transport", if (hls) "hls" else "video").put("mime_type", if (hls) "application/x-mpegURL" else "video/mp4")
            if (!usable(stream)) continue
            val mediaUrl = url.toHttpUrlOrNull()
            val cookie = mediaUrl?.let { cookieJar.loadForRequest(it).joinToString("; ") { c -> "${c.name}=${c.value}" } }.orEmpty()
            if (cookie.isNotEmpty()) stream.put("http_headers", JSONObject().put("Cookie", cookie))
            var renditions = emptyList<JSONObject>()
            if (hls) {
                val playlist = http.newCall(Request.Builder().url(url).header("Referer", embed).header("Range", "bytes=0-65535").build()).execute().use { r ->
                    if (!r.isSuccessful) "" else r.body?.source()?.let { body -> body.request(65536); body.readUtf8(minOf(65536L, body.buffer.size)) }.orEmpty()
                }
                val lines = playlist.lines()
                val master = lines.filter { it.startsWith("#EXT-X-STREAM-INF:") }
                if (master.isNotEmpty() && master.none { it.contains("AUDIO=") }) {
                    val variants = mutableListOf<JSONObject>()
                    lines.forEachIndexed { index, line ->
                        if (line.startsWith("#EXT-X-STREAM-INF:")) {
                            val next = lines.drop(index + 1).firstOrNull { it.isNotBlank() && !it.startsWith('#') }
                            val child = next?.let { mediaUrl?.resolve(it.trim()) }?.takeIf { it.isHttps }
                            val height = Regex("RESOLUTION=\\d+x(\\d+)").find(line)?.groupValues?.get(1)
                            if (child != null) variants.add(JSONObject(stream.toString()).put("url", child.toString()).apply { height?.let { put("quality", "${it}p") } })
                        }
                    }
                    renditions = variants.filter { usable(it) }
                } else if (master.isNotEmpty()) stream.put("quality", "متعدد")
            }
            if (renditions.isEmpty()) result.add(stream) else result.addAll(renditions)
        }
        result
    }
    fun list(array: JSONArray): List<JSONObject> = (0 until array.length()).mapNotNull { array.optJSONObject(it) }
}

/** Private build only: current native streams, never external pages or embedded web players. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FaselWatchButton(info: DetailInfo, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var open by remember(info.id, info.type) { mutableStateOf(false) }
    var loading by remember(info.id, info.type) { mutableStateOf(false) }
    var error by remember(info.id, info.type) { mutableStateOf<String?>(null) }
    var page by remember(info.id, info.type) { mutableStateOf("titles") }
    var choices by remember(info.id, info.type) { mutableStateOf<List<JSONObject>>(emptyList()) }
    var activeItem by remember(info.id, info.type) { mutableStateOf("") }
    var task by remember(info.id, info.type) { mutableStateOf<Job?>(null) }
    val red = Color(0xFFE32835)
    val yellow = Color(0xFFEAC829)
    val dark = Color(0xFF191919)
    fun request(action: suspend () -> Unit) {
        task?.cancel()
        task = scope.launch {
            loading = true; error = null
            try { action() }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { error = e.message ?: "تعذر تجهيز التشغيل، جرّب سيرفر آخر" }
            finally { loading = false }
        }
    }
    suspend fun sources(itemId: String) {
        activeItem = itemId
        val data = JSONObject(FaselApi.read("/api/v1/watch/$itemId"))
        val candidates = FaselApi.list(data.optJSONArray("sources") ?: JSONArray())
            .sortedBy { if (it.optString("provider").contains("mp4upload")) 0 else 1 }
        choices = emptyList(); page = "qualities"
        val gate = Semaphore(2)
        coroutineScope {
            candidates.map { candidate -> async {
                gate.withPermit {
                    try {
                        val streams = FaselApi.nativeStreams(itemId, candidate)
                            .filter { it.optString("transport") in setOf("video", "hls") }
                            .mapIndexed { index, stream -> stream.put("id", "${candidate.getString("id")}-$index")
                                .put("label", candidate.optString("label", "سيرفر مباشر")) }
                        choices = choices + streams
                    } catch (e: CancellationException) { throw e }
                    catch (_: Exception) { /* Failed providers never appear as ready playback choices. */ }
                }
            } }.awaitAll()
        }
        if (choices.isEmpty()) error = "ما توفر سيرفر مباشر صالح للمشغّل الداخلي لهذا الفيلم أو الحلقة حالياً"
    }
    suspend fun selectTitle(title: JSONObject) {
        if (info.type == MediaType.TV) {
            choices = FaselApi.list(JSONArray(FaselApi.read("/api/v1/series/${title.getString("id")}/episodes")))
            page = "episodes"
            if (choices.isEmpty()) error = "ما فيه حلقات متاحة في المصدر حالياً"
        } else sources(title.getString("id"))
    }
    fun play(stream: JSONObject) {
        val url = stream.optString("url")
        if (!url.startsWith("https://") || stream.optString("transport") !in setOf("video", "hls")) {
            error = "هذا السيرفر ما وفر رابط فيديو مباشر صالح"; return
        }
        val headers = mutableMapOf<String, String>()
        stream.optString("referer").takeIf { it.startsWith("https://") }?.let { headers["Referer"] = it }
        stream.optJSONObject("http_headers")?.let { values ->
            for (name in listOf("Cookie", "User-Agent")) values.optString(name).takeIf { it.isNotBlank() }?.let { headers[name] = it }
        }
        val entry = WatchEntry(key = "fasel:$activeItem", kind = if (info.type == MediaType.TV) WatchEntry.EPISODE else WatchEntry.MOVIE,
            itemId = activeItem, title = info.title, tmdbId = info.id,
            image = info.posterPath?.let { "https://image.tmdb.org/t/p/w500$it" })
        val mime = stream.optString("mime_type").takeIf { it.isNotBlank() && it != "null" }
        PlayerActivity.start(context, listOf(QueueItem(listOf(url), entry, mimeType = mime, httpHeaders = headers, recordHistory = true)), 0)
        task?.cancel()
        open = false
    }
    Button(enabled = !loading, onClick = {
        open = true
        // Start fresh each time so a previous run never blocks replaying.
        page = "titles"; choices = emptyList(); error = null; activeItem = ""
        request {
            val kind = if (info.type == MediaType.TV) "series" else "movie"
            fun clean(t: String) = t.replace(Regex("\\b(مترجم|مدبلج|اون لاين|كامل|الموسم|الحلقة|مسلسل|فيلم|season|episode)\\b", RegexOption.IGNORE_CASE), " ")
                .replace(Regex("[\\[\\]()\\-_:|]"), " ").replace(Regex("\\s+"), " ").trim()
            val terms = listOf(info.originalTitle, info.searchTitle, info.title)
                .flatMap { listOf(it, clean(it)) }.filter { it.isNotBlank() && it.length >= 2 }.distinct()
            var found: List<JSONObject> = emptyList()
            for (term in terms) {
                found = FaselApi.list(JSONArray(FaselApi.read("/api/v1/titles?kind=$kind&limit=100&q=${FaselApi.encode(term)}")))
                if (found.isNotEmpty()) break
            }
            val linked = found.firstOrNull { it.optInt("tmdb_id") == info.id }
            if (linked != null) selectTitle(linked)
            else {
                // Source names can differ: let the viewer confirm instead of playing a guessed match.
                choices = found; page = "titles"
                if (found.isEmpty()) error = "ما لقينا هذا العمل في فهرس فاصل الحالي"
            }
        }
    }, modifier = modifier.height(50.dp).focusFrame(), colors = ButtonDefaults.buttonColors(containerColor = red)) {
        Icon(Icons.Filled.PlayArrow, null); Spacer(Modifier.width(8.dp))
        Text(if (info.type == MediaType.TV) "تشغيل · اختر الحلقة" else "تشغيل الفيلم", fontWeight = FontWeight.Bold)
    }
    if (open) ModalBottomSheet(onDismissRequest = { task?.cancel(); open = false }, containerColor = dark,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(when (page) { "episodes" -> "اختر الموسم والحلقة"; "titles" -> "اختر العمل المطابق"; else -> "سيرفرات المشاهدة" },
                    color = Color.White, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                TextButton(onClick = { task?.cancel(); open = false }) { Text("إغلاق", color = Color.White) }
            }
            if (loading) {
                LinearProgressIndicator(Modifier.fillMaxWidth(), color = red)
                if (page == "qualities") Text("جاري تجهيز السيرفرات والجودات المتاحة…", color = Color.Gray, modifier = Modifier.padding(top = 8.dp))
            }
            error?.let { Text(it, color = Color(0xFFFFB4AB), modifier = Modifier.padding(vertical = 12.dp)) }
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 580.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
                contentPadding = PaddingValues(bottom = 30.dp, top = 16.dp)) {
                items(choices, key = { it.optString("id", it.toString()) }) { item ->
                    val label = when(page) {
                        "titles" -> item.optString("title")
                        "episodes" -> "الموسم ${item.optInt("season")} · الحلقة ${item.optInt("episode") }"
                        "qualities" -> "${item.optString("label", "سيرفر مباشر")} · ${item.optString("provider")}"
                        else -> "${item.optString("label", "سيرفر")} · ${item.optString("provider")}"
                    }
                    val quality = when(page) {
                        "qualities" -> item.optString("quality").takeIf { it.isNotBlank() && it != "null" } ?: "تلقائي"
                        "sources" -> "فحص"
                        else -> "اختيار"
                    }
                    OutlinedCard(Modifier.fillMaxWidth().focusFrame().clickable(enabled = !loading || page == "qualities") {
                        when(page) {
                            "titles" -> request { selectTitle(item) }
                            "episodes" -> request { sources(item.getString("id")) }
                            "qualities" -> play(item)
                            else -> request {
                                val response = JSONObject(FaselApi.read("/api/v1/watch/$activeItem/resolve?source_id=${FaselApi.encode(item.getString("id"))}", isPost = true))
                                val streams = FaselApi.list(response.optJSONArray("sources") ?: JSONArray())
                                if (streams.isEmpty()) error = "هذا السيرفر ما توفر منه فيديو للمشغّل الداخلي؛ جرّب غيره"
                                else if (streams.size == 1) play(streams.first())
                                else { choices = streams.mapIndexed { index, value -> value.put("id", "quality-$index") }; page = "qualities" }
                            }
                        }
                    }, shape = RoundedCornerShape(22.dp), border = BorderStroke(1.dp, Color(0xFF363636)),
                        colors = CardDefaults.outlinedCardColors(containerColor = dark)) {
                        Row(Modifier.fillMaxWidth().padding(18.dp), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            OutlinedCard(shape = RoundedCornerShape(12.dp), border = BorderStroke(1.dp, yellow),
                                colors = CardDefaults.outlinedCardColors(containerColor = dark)) {
                                Text(quality, color = yellow, fontWeight = FontWeight.Bold, modifier = Modifier.padding(10.dp))
                            }
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(label, color = Color.White, fontWeight = FontWeight.Bold)
                                Text(if (page == "sources") "يُجهّز للمشغّل الداخلي عند الاختيار" else if (page == "qualities") "جودة من المصدر" else "من فهرس فاصل", color = Color.Gray)
                            }
                            Surface(shape = CircleShape, border = BorderStroke(2.dp, red), color = dark) {
                                Icon(Icons.Filled.PlayArrow, null, tint = red, modifier = Modifier.padding(10.dp).size(25.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}
