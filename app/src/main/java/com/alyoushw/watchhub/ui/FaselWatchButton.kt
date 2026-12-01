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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

private object FaselApi {
    private const val base = "https://faselhd-api-xdl2.onrender.com"
    private val http = OkHttpClient.Builder().callTimeout(90, TimeUnit.SECONDS).readTimeout(75, TimeUnit.SECONDS).build()
    fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")
    suspend fun read(path: String, isPost: Boolean = false): String = withContext(Dispatchers.IO) {
        val request = Request.Builder().url(base + path).apply { if (isPost) post(ByteArray(0).toRequestBody()) }.build()
        http.newCall(request).execute().use { r ->
            if (!r.isSuccessful) throw IllegalStateException("تعذر الوصول للمصدر (${r.code})")
            r.body?.string() ?: throw IllegalStateException("رد المصدر فارغ")
        }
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
    val red = Color(0xFFE32835)
    val yellow = Color(0xFFEAC829)
    val dark = Color(0xFF191919)
    fun request(action: suspend () -> Unit) {
        scope.launch {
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
        choices = FaselApi.list(data.optJSONArray("sources") ?: JSONArray())
        page = "sources"
        if (choices.isEmpty()) error = "ما فيه سيرفرات منشورة لهذا الفيلم أو الحلقة حالياً"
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
        val headers = stream.optString("referer").takeIf { it.isNotBlank() && it != "null" }
            ?.let { mapOf("Referer" to it) }.orEmpty()
        val entry = WatchEntry(key = "fasel:$activeItem", kind = if (info.type == MediaType.TV) WatchEntry.EPISODE else WatchEntry.MOVIE,
            itemId = activeItem, title = info.title, tmdbId = info.id,
            image = info.posterPath?.let { "https://image.tmdb.org/t/p/w500$it" })
        val mime = stream.optString("mime_type").takeIf { it.isNotBlank() && it != "null" }
        PlayerActivity.start(context, listOf(QueueItem(listOf(url), entry, mimeType = mime, httpHeaders = headers, recordHistory = false)), 0)
        open = false
    }
    Button(onClick = {
        open = true
        request {
            val kind = if (info.type == MediaType.TV) "series" else "movie"
            val terms = listOf(info.originalTitle, info.searchTitle, info.title).filter { it.isNotBlank() }.distinct()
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
    if (open) ModalBottomSheet(onDismissRequest = { open = false }, containerColor = dark,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(when (page) { "episodes" -> "اختر الموسم والحلقة"; "titles" -> "اختر العمل المطابق"; else -> "سيرفرات المشاهدة" },
                    color = Color.White, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                TextButton(onClick = { open = false }) { Text("إغلاق", color = Color.White) }
            }
            if (loading) LinearProgressIndicator(Modifier.fillMaxWidth(), color = red)
            error?.let { Text(it, color = Color(0xFFFFB4AB), modifier = Modifier.padding(vertical = 12.dp)) }
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 580.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
                contentPadding = PaddingValues(bottom = 30.dp, top = 16.dp)) {
                items(choices, key = { it.optString("id", it.toString()) }) { item ->
                    val label = when(page) {
                        "titles" -> item.optString("title")
                        "episodes" -> "الموسم ${item.optInt("season")} · الحلقة ${item.optInt("episode") }"
                        "qualities" -> item.optString("provider", "سيرفر مباشر")
                        else -> "${item.optString("label", "سيرفر")} · ${item.optString("provider")}"
                    }
                    val quality = when(page) {
                        "qualities" -> item.optString("quality").takeIf { it.isNotBlank() && it != "null" } ?: "المصدر"
                        "sources" -> "فحص"
                        else -> "اختيار"
                    }
                    OutlinedCard(Modifier.fillMaxWidth().focusFrame().clickable(enabled = !loading) {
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
                                Text(if (page == "sources") "يُجهّز للمشغّل الداخلي عند الاختيار" else if (page == "qualities") "مباشر" else "فاصل HD", color = Color.Gray)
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
