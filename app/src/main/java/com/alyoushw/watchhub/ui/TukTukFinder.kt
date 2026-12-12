package com.alyoushw.watchhub.ui

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.net.Uri
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.alyoushw.watchhub.data.MediaType
import com.alyoushw.watchhub.data.SourceTransport
import com.alyoushw.watchhub.data.StreamProbe
import com.alyoushw.watchhub.data.TukTukMirrors
import com.alyoushw.watchhub.data.WatchEntry
import com.alyoushw.watchhub.player.PlayerActivity
import com.alyoushw.watchhub.player.QueueItem
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

private data class FoundVideo(val server: String, val stream: KoraNativeStream)

/**
 * TukTuk sits behind Cloudflare, so it is read by a hidden in-app browser (it passes the site like a
 * normal browser). In the background it searches the title, opens the matching film/episode, reads
 * the watch and download servers from every frame (the player's server list lives in an iframe),
 * opens each server and keeps the videos that really play, then lists them like EgyBest.
 */
@OptIn(ExperimentalMaterial3Api::class)
@SuppressLint("SetJavaScriptEnabled")
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
fun TukTukFinderScreen(lookup: SourceLookup, home: String, autoPlay: Boolean = false, compact: Boolean = false, onBack: () -> Unit) {
    val context = LocalContext.current
    val probe = remember { StreamProbe() }
    val query = lookup.query
    val series = query.type == MediaType.TV
    val title = query.searchTitle?.takeIf { it.isNotBlank() } ?: query.originalTitle
    val searchUrl = home + "?s=" + Uri.encode(title)
    var status by remember { mutableStateOf("نبحث في توك توك…") }
    var done by remember { mutableStateOf(false) }
    var manual by remember { mutableStateOf<String?>(null) }
    var retry by remember { mutableIntStateOf(0) }
    val videos = remember { mutableStateListOf<FoundVideo>() }
    val downloads = remember { mutableStateListOf<WebLinkItem>() }
    /** Mirrors the app could not play itself; they open in the in-app browser. */
    val others = remember { mutableStateListOf<WebLinkItem>() }
    val log = remember { mutableListOf<String>() }
    var web by remember { mutableStateOf<WebView?>(null) }

    // Shared between the browser callbacks and the search below.
    val frameLinks = remember { linkedMapOf<String, WebLinkItem>() }
    val media = remember { java.util.concurrent.ConcurrentHashMap<String, KoraNativeStream>() }
    var pageStarted by remember { mutableStateOf<CompletableDeferred<Unit>?>(null) }
    /** While pressing buttons, top-level pages must stay on this host (advert redirects are blocked). */
    var lockHost by remember { mutableStateOf<String?>(null) }
    var titlePageRef by remember { mutableStateOf<String?>(null) }

    // Compact (from an episode's sheet): a small card over the page while the episode is found, then it plays by itself.
    // «التفاصيل» opens the full list of servers when nothing played.
    var details by remember { mutableStateOf(false) }
    @Composable
    fun Frame(content: @Composable () -> Unit) {
        if (!compact) content()
        else androidx.compose.ui.window.Dialog(
            onDismissRequest = { if (manual != null) manual = null else if (details) details = false else onBack() },
            properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
        ) { content() }
    }
    manual?.let { url ->
        Frame {
            BackHandler { manual = null }
            KoraScreen(onBack = { manual = null }, homeUrl = url, pageTitle = "TukTuk · ${lookup.title}", detectVideos = true, siteKeyword = "tuktuk")
        }
        return
    }

    suspend fun js(view: WebView, script: String): String? = suspendCancellableCoroutine { c ->
        view.evaluateJavascript(script) { encoded ->
            if (c.isActive) c.resume(runCatching { org.json.JSONTokener(encoded).nextValue() as? String }.getOrNull())
        }
    }
    /**
     * Opens [url] and returns as soon as [ready] (a JS condition) holds on the new page, instead of
     * waiting for every advert and image to finish loading.
     */
    suspend fun load(view: WebView, url: String, settleMs: Long = 300, referer: String? = null,
        ready: String = "document.readyState!=='loading'", timeoutMs: Long = 25_000): Boolean {
        val started = CompletableDeferred<Unit>()
        pageStarted = started
        // Embedded players often check that they were opened from the site's page.
        if (referer != null) view.loadUrl(url, mapOf("Referer" to referer)) else view.loadUrl(url)
        val ok = withTimeoutOrNull(timeoutMs) {
            started.await()
            while (js(view, "(function(){try{return String(!!($ready))}catch(e){return 'false'}})()") != "true") delay(250)
        } != null
        delay(settleMs)
        return ok
    }
    fun note(line: String) { log += line; if (log.size > 200) log.removeAt(0) }

    // From an episode page: the first working server plays at once (no server list to pick from), then the page goes back.
    var autoStarted by remember { mutableStateOf(false) }
    LaunchedEffect(videos.size) {
        if (autoPlay && !autoStarted && videos.isNotEmpty()) {
            autoStarted = true
            val v = videos.first()
            // Kept for this session: «كمّل» on it later plays at once.
            com.alyoushw.watchhub.data.TukTukHttp.keep(context, query, com.alyoushw.watchhub.data.SourceVariant("tuktuk", v.server, v.stream.url, v.stream.transport,
                httpHeaders = v.stream.headers), titlePageRef ?: home)
            val ref = com.alyoushw.watchhub.data.WatchSourceRef("tuktuk", query.tmdbId.toString(), query, "tuktuk", "TukTuk")
            PlayerActivity.start(context, listOf(QueueItem(listOf(v.stream.url), sourceEntry(lookup, ref), mimeType = v.stream.mimeType, httpHeaders = v.stream.headers)), 0)
            onBack()
        }
    }
    LaunchedEffect(web, retry) {
        val view = web ?: return@LaunchedEffect
        val cacheKey = "${query.type}:${query.tmdbId}:${query.season}:${query.episode}"
        if (retry == 0) TukTukCache.results[cacheKey]?.let { c ->
            videos.clear(); videos += c.videos; others.clear(); others += c.others; downloads.clear(); downloads += c.downloads
            log.clear(); log += c.log; status = "جاهز: ${videos.size} سيرفر يشتغل"; done = true
            return@LaunchedEffect
        }
        videos.clear(); downloads.clear(); others.clear(); done = false; log.clear()
        // Quick way first: the site's page read directly with this device's pass (no page drawing). Seconds, not 15.
        if (retry == 0) try {
            status = "نجهّز الحلقة من توك توك…"
            com.alyoushw.watchhub.data.TukTukHttp.find(context, query, onProgress = { status = it })?.let { f ->
                val v = f.variant
                val mime = when (v.transport) {
                    SourceTransport.HLS -> androidx.media3.common.MimeTypes.APPLICATION_M3U8
                    SourceTransport.MKV -> androidx.media3.common.MimeTypes.VIDEO_MATROSKA
                    else -> androidx.media3.common.MimeTypes.VIDEO_MP4
                }
                note("direct read ${f.page}")
                videos += FoundVideo(v.label, KoraNativeStream(v.url, v.transport, mime, v.httpHeaders))
                status = "جاهز"; done = true
                return@LaunchedEffect
            }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { note("direct read error $e") }
        try {
            // 1. Search and pick the matching film / series page.
            status = "نبحث عن «$title» في توك توك…"
            lockHost = null
            val wanted = SearchKey(title, query.year, if (series) query.season else null, if (series) query.episode else null)
            val hasServers = "!!document.querySelector('[data-link]')||document.readyState==='complete'"
            // Films live at /<title-slug>-<year>/: open it straight away and skip the search page.
            val slug = title.lowercase().replace(Regex("[^a-z0-9\\s-]"), "").trim().replace(Regex("[\\s-]+"), "-")
            var page = if (series) home + "series-$slug-s%02d-e%02d/".format(query.season ?: 1, query.episode ?: 1)
                else home + "$slug-${query.year}/"
            suspend fun pageOk(): Boolean {
                val facts = runCatching { org.json.JSONObject(js(view, FACTS_SCRIPT) ?: "{}") }.getOrNull() ?: return true
                val imdb = facts.optJSONArray("i")?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty()
                val why = com.alyoushw.watchhub.data.TukTukPageCheck.reject(query, imdb, facts.optString("t"), view.url.orEmpty(), facts.optString("h"))
                val ok = why == null
                note("check ${view.url} imdb=$imdb head=${facts.optString("h").take(80)} -> ${if (ok) "ok" else "no: $why"}")
                return ok
            }
            var alts: List<String> = emptyList()
            var direct = slug.length >= 2 && load(view, page, ready = hasServers, timeoutMs = 12_000) &&
                js(view, "String(!!document.querySelector('[data-link]'))") == "true"
            // Series episodes live at /<slug>-s01-e01/ or /series-<slug>-s01-e01/: try the other form too.
            if (!direct && series && slug.length >= 2) {
                val other = home + "$slug-s%02d-e%02d/".format(query.season ?: 1, query.episode ?: 1)
                if (load(view, other, ready = hasServers, timeoutMs = 12_000) && js(view, "String(!!document.querySelector('[data-link]'))") == "true") { page = other; direct = true }
            }
            // A guessed address can be a different work with the same name (a Korean and an American series): check it.
            if (direct && !pageOk()) direct = false
            note("direct $page -> $direct")
            if (!direct) {
                load(view, searchUrl, ready = "document.querySelectorAll('a[href]').length>30||document.readyState==='complete'")
                note("search ${view.url}")
                val first = pickLinks(js(view, LINKS_SCRIPT), wanted, view.url, note = ::note)
                var picked = first.firstOrNull()
                alts = first.drop(1)
                // Search results show the latest season first: look at the next result pages too.
                if (picked == null && series) for (n in 2..3) {
                    load(view, home + "page/$n/?s=" + Uri.encode(title), ready = "document.querySelectorAll('a[href]').length>30||document.readyState==='complete'")
                    note("search page $n ${view.url}")
                    picked = pickLink(js(view, LINKS_SCRIPT), wanted, view.url, note = ::note)
                    if (picked != null) break
                }
                // Still nothing: open any page of the series, then walk to the season, then the episode.
                if (picked == null && series) {
                    load(view, searchUrl, ready = "document.querySelectorAll('a[href]').length>30||document.readyState==='complete'")
                    val any = pickLink(js(view, LINKS_SCRIPT), wanted.copy(season = null, episode = null), view.url, note = ::note)
                    if (any != null) {
                        status = "نفتح صفحة المسلسل…"
                        load(view, any, ready = "document.readyState==='complete'")
                        note("series ${view.url}")
                        picked = pickLink(js(view, LINKS_SCRIPT), wanted, view.url, episodeOnly = true, note = ::note)
                            ?: pickLink(js(view, LINKS_SCRIPT), wanted, view.url, seasonOnly = true, note = ::note)
                    }
                }
                page = picked ?: run { status = "«$title» مو موجود في توك توك."; done = true; return@LaunchedEffect }
                status = "فتحنا صفحة العمل…"
                frameLinks.clear(); media.clear() // nothing from the search page counts
                load(view, page, ready = hasServers)
            }
            note("title ${view.url}")
            // The page must be this work, not another with the same name: try the other candidates when it is not.
            var verified = pageOk()
            var tried = 0
            while (!verified && tried < alts.size) {
                val next = alts[tried++]
                status = "نتأكد من النسخة الصحيحة…"
                frameLinks.clear(); media.clear(); load(view, next, ready = hasServers); page = next
                verified = pageOk()
            }
            if (!verified) { status = "«$title» (النسخة المطلوبة) مو موجودة في توك توك."; done = true; return@LaunchedEffect }
            // A series page lists episodes: go to the episode itself.
            if (series) {
                // A season page first when the episode is not listed here, then the episode itself.
                if (pickLink(js(view, LINKS_SCRIPT), wanted, view.url, episodeOnly = true, note = ::note) == null) {
                    pickLink(js(view, LINKS_SCRIPT), wanted, view.url, seasonOnly = true, note = ::note)?.let {
                        load(view, it, ready = "document.readyState==='complete'"); note("season ${view.url}")
                    }
                }
                pickLink(js(view, LINKS_SCRIPT), wanted, view.url, episodeOnly = true, note = ::note)?.let {
                    page = it; frameLinks.clear(); media.clear(); load(view, it, ready = hasServers); note("episode ${view.url}")
                }
            }
            // A separate "watch" page, when the title page links to one.
            if (js(view, "String(!!document.querySelector('[data-link]'))") != "true") js(view, WATCH_LINK_SCRIPT)?.takeIf { it.startsWith("http") && it != view.url }?.let {
                status = "فتحنا صفحة المشاهدة…"; frameLinks.clear(); media.clear(); load(view, it, ready = hasServers); note("watch ${view.url}")
            }
            // 2. The page only loads its player after a press: press the watch buttons ourselves.
            status = "وصلنا: ${view.title ?: view.url}"
            lockHost = Uri.parse(view.url).host
            com.alyoushw.watchhub.data.TukTukHttp.remember(context, view.url)
            note("dump " + (js(view, DUMP_SCRIPT) ?: "").take(2500))
            downloads += frameLinks.values.filter { it.download }.distinctBy { it.url }.take(12)

            media.clear()
            val titlePage = view.url ?: page
            titlePageRef = titlePage
            // Fast path: the server buttons carry the Megamax mirror page, whose server list is read directly.
            val info = runCatching { org.json.JSONObject(js(view, SERVER_LINKS_SCRIPT) ?: "{}") }.getOrNull()
            val mirrorPages = buildList {
                info?.optJSONArray("l")?.let { arr -> for (i in 0 until arr.length()) TukTukMirrors.decodeLink(arr.getString(i))?.let(::add) }
                info?.optJSONArray("f")?.let { arr -> for (i in 0 until arr.length()) arr.getString(i).takeIf { "/iframe/" in it }?.let(::add) }
            }.distinct()
            info?.optJSONArray("dl")?.let { arr ->
                val list = (0 until arr.length()).map { arr.getJSONObject(it) }
                    .map { WebLinkItem(it.optString("t").ifBlank { "تحميل" }, TukTukMirrors.decodeGo(it.optString("u")), true) }
                    .filter { it.url.startsWith("http") && !com.alyoushw.watchhub.data.BlockedSources.blocked(it.label, it.url) }
                if (list.isNotEmpty()) { downloads.clear(); downloads += list.distinctBy { it.url } }
            }
            note("mirror pages ${mirrorPages.joinToString()}")
            for (mp in mirrorPages.take(3)) {
                status = "نجيب قائمة السيرفرات…"
                fun mimeOf(t: SourceTransport) = when (t) {
                    SourceTransport.HLS -> androidx.media3.common.MimeTypes.APPLICATION_M3U8
                    SourceTransport.MKV -> androidx.media3.common.MimeTypes.VIDEO_MATROSKA
                    else -> androidx.media3.common.MimeTypes.VIDEO_MP4
                }
                val r = try {
                    TukTukMirrors.resolve(mp, titlePage, onProgress = { status = it }, onVariant = { v ->
                        if (videos.none { it.stream.url == v.url }) videos += FoundVideo(v.label, KoraNativeStream(v.url, v.transport, mimeOf(v.transport), v.httpHeaders))
                        status = "لقينا ${videos.size} سيرفر شغال، نكمل…"
                    })
                }
                    catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { note("mirrors error $e"); null }
                note("mirrors $mp -> ${r?.variants?.size} ok, ${r?.others?.size} other")
                r?.variants?.forEach { v ->
                    if (videos.none { it.stream.url == v.url }) videos += FoundVideo(v.label, KoraNativeStream(v.url, v.transport, mimeOf(v.transport), v.httpHeaders))
                }
                r?.others?.forEach { o -> if (others.none { it.url == o.url } && !com.alyoushw.watchhub.data.BlockedSources.blocked(o.label, o.url)) others += WebLinkItem(o.label, o.url, false) }
            }
            if (mirrorPages.isEmpty()) {
                status = "ما لقينا سيرفرات لهذا العمل في توك توك."
                return@LaunchedEffect
            }
            status = if (videos.isEmpty()) "ما لقينا فيديو يشتغل تلقائياً. جرّب «تصفح الموقع» تحت." else "جاهز: ${videos.size} سيرفر يشتغل"
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (e: Exception) { status = "صار خطأ أثناء البحث: ${e.javaClass.simpleName}"; note("error $e") }
        finally {
            done = true; view.stopLoading(); view.loadUrl("about:blank")
            if (videos.isNotEmpty() || others.isNotEmpty())
                TukTukCache.results["${query.type}:${query.tmdbId}:${query.season}:${query.episode}"] =
                    TukTukCache.Entry(videos.toList(), others.toList(), downloads.toList(), log.toList())
        }
    }

    DisposableEffect(Unit) { onDispose { web?.apply { stopLoading(); destroy() } } }

    val topBar: @Composable () -> Unit = {
        TopAppBar(title = { Text("TukTuk · ${lookup.title}", maxLines = 1) }, navigationIcon = {
            IconButton(onClick = onBack, modifier = Modifier.focusFrame()) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع") }
        }, actions = { if (done) TextButton(onClick = { retry++ }, modifier = Modifier.focusFrame()) { Text("إعادة البحث") } })
    }
    Frame {
        androidx.compose.foundation.layout.Box(Modifier.fillMaxSize()) {
                    // The hidden browser that does the work (it must be attached to run).
                    androidx.compose.foundation.layout.Box(Modifier.size(1.dp)) {
                    AndroidView(modifier = Modifier.wrapContentSize(Alignment.TopStart, unbounded = true).requiredSize(400.dp, 760.dp).alpha(0f), factory = { host ->
                        WebView(host).apply {
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.mediaPlaybackRequiresUserGesture = true
                            settings.javaScriptCanOpenWindowsAutomatically = false
                            settings.setSupportMultipleWindows(false)
                            settings.blockNetworkImage = true
                            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                            if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER) &&
                                WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
                                WebViewCompat.addWebMessageListener(this, "watchHubScan", setOf("*")) { _, message, _, _, _ ->
                                    val data = runCatching { org.json.JSONObject(message.data?.take(65_536) ?: return@addWebMessageListener) }.getOrNull()
                                        ?: return@addWebMessageListener
                                    val pageUrl = data.optString("page")
                                    data.optJSONArray("links")?.let { arr ->
                                        for (i in 0 until arr.length()) {
                                            val o = arr.getJSONObject(i)
                                            val u = o.optString("u")
                                            if (u.startsWith("http") && u !in frameLinks && frameLinks.size < 80 &&
                                                !com.alyoushw.watchhub.data.BlockedSources.blocked(o.optString("l"), u))
                                                frameLinks[u] = WebLinkItem(o.optString("l").ifBlank { Uri.parse(u).host ?: "سيرفر" }, u, o.optString("k") == "download")
                                        }
                                    }
                                    data.optJSONArray("media")?.let { arr ->
                                        for (i in 0 until arr.length()) KoraNativeStream.fromPage(arr.getString(i), pageUrl)?.let { media.putIfAbsent(it.url, it) }
                                    }
                                }
                                WebViewCompat.addDocumentStartJavaScript(this, FRAME_SCAN, setOf("*"))
                            }
                            webViewClient = object : WebViewClient() {
                                override fun onPageStarted(view: WebView, url: String?, favicon: android.graphics.Bitmap?) {
                                    if (url != null && url != "about:blank") pageStarted?.complete(Unit)
                                }
                                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                                    val scheme = request.url.scheme
                                    if (scheme != "http" && scheme != "https") return true // no app links / intents
                                    val host = request.url.host.orEmpty()
                                    val locked = lockHost
                                    return request.isForMainFrame && locked != null && host != locked && !host.contains("tuktuk", true)
                                }
                                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                                    KoraNativeStream.anySite(request)?.let { media.putIfAbsent(it.url, it) }
                                    // Adverts, trackers, images and fonts only slow the hidden browser down.
                                    val u = request.url
                                    val path = u.path.orEmpty().lowercase()
                                    if (!request.isForMainFrame && (BLOCK_HOSTS.containsMatchIn(u.host.orEmpty()) ||
                                            Regex("\\.(png|jpe?g|gif|webp|svg|ico|woff2?|ttf|otf)$").containsMatchIn(path)))
                                        return WebResourceResponse("text/plain", "utf-8", java.io.ByteArrayInputStream(ByteArray(0)))
                                    return null
                                }
                            }
                            web = this
                        }
                    })
                    }
        if (compact && !details) TukTukCard(lookup.title, status, done, videos.isNotEmpty(), onDetails = { details = true }, onRetry = { retry++ }, onClose = onBack)
        else Scaffold(topBar = topBar) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(status, color = Gold)
                    if (!done) LinearProgressIndicator(Modifier.fillMaxWidth())
                }
            }
            if (videos.isNotEmpty()) item { Text("سيرفرات المشاهدة الشغالة", style = MaterialTheme.typography.titleMedium) }
            items(videos, key = { it.stream.url }) { v ->
                Button(onClick = {
                    // Saved in «تابع المشاهدة» under the episode's own stable key (not the temporary link), so it shows there with its
                    // progress; tapping it opens the title's page to pick TukTuk again, and the position resumes by that key.
                    val ref = com.alyoushw.watchhub.data.WatchSourceRef("tuktuk", query.tmdbId.toString(), query, "tuktuk", "TukTuk")
                    val item = QueueItem(listOf(v.stream.url), sourceEntry(lookup, ref),
                        mimeType = v.stream.mimeType, httpHeaders = v.stream.headers)
                    PlayerActivity.start(context, listOf(item), 0)
                }, modifier = Modifier.fillMaxWidth().focusFrame()) {
                    Text("TukTuk · ${v.server} · ${v.stream.transport.name}")
                }
            }
            if (others.isNotEmpty()) item { Text("سيرفرات تفتح في المتصفح (قد تحتاج تضغط تشغيل)", style = MaterialTheme.typography.titleMedium) }
            items(others, key = { "o-" + it.url }) { o ->
                OutlinedButton(onClick = { manual = o.url }, modifier = Modifier.fillMaxWidth().focusFrame()) {
                    Text("▶ ${o.label}", maxLines = 2)
                }
            }
            if (downloads.isNotEmpty()) item { Text("روابط التحميل", style = MaterialTheme.typography.titleMedium) }
            items(downloads, key = { "dl-" + it.url }) { d ->
                OutlinedButton(onClick = { manual = d.url }, modifier = Modifier.fillMaxWidth().focusFrame()) {
                    Text("⬇ ${d.label} · ${Uri.parse(d.url).host ?: ""}", maxLines = 2)
                }
            }
            // Always visible: the report helps even while the search is still running or stuck.
            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(onClick = { manual = searchUrl }, modifier = Modifier.fillMaxWidth().focusFrame()) { Text("تصفح الموقع بنفسك") }
                    TextButton(onClick = {
                        val report = "TukTuk ${lookup.title} (${query.year}) S${query.season} E${query.episode}\n" + log.joinToString("\n")
                        context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("TukTuk", report))
                        Toast.makeText(context, "نسخنا التقرير؛ ألصقه للمطوّر", Toast.LENGTH_SHORT).show()
                    }, modifier = Modifier.focusFrame()) { Text("انسخ تقرير البحث (للمطوّر)") }
                }
            }
        }
        }
        }
    }
}

/** The compact card: what is happening now, one bar, and the way out (the remote starts on it). */
@Composable
private fun TukTukCard(title: String, status: String, done: Boolean, found: Boolean, onDetails: () -> Unit, onRetry: () -> Unit, onClose: () -> Unit) {
    val first = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(done) { runCatching { first.requestFocus() } }
    androidx.compose.foundation.layout.Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            Modifier.padding(24.dp).widthIn(max = 460.dp).fillMaxWidth()
                .clip(androidx.compose.foundation.shape.RoundedCornerShape(20.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("TukTuk · $title", style = MaterialTheme.typography.titleMedium, maxLines = 1)
            Text(status, color = Gold, style = MaterialTheme.typography.bodyMedium)
            if (!done) LinearProgressIndicator(Modifier.fillMaxWidth(), color = Gold)
            androidx.compose.foundation.layout.Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (done && !found) {
                    OutlinedButton(onClick = onRetry, modifier = Modifier.focusFrame()) { Text("إعادة البحث") }
                    OutlinedButton(onClick = onDetails, modifier = Modifier.focusFrame()) { Text("التفاصيل") }
                }
                Button(onClick = onClose, modifier = Modifier.focusRequester(first).focusFrame()) { Text(if (done) "إغلاق" else "إلغاء") }
            }
        }
    }
}

/** Results per title for this app session: back from the player or a link shows them at once. */
private object TukTukCache {
    data class Entry(val videos: List<FoundVideo>, val others: List<WebLinkItem>, val downloads: List<WebLinkItem>, val log: List<String>)
    val results = java.util.concurrent.ConcurrentHashMap<String, Entry>()
}

private val BLOCK_HOSTS = Regex("agl\\d|xbeat|histats|cvt-s\\d|adangle|popads|propeller|adsterra|exoclick|doubleclick|googlesyndication|googletagmanager|google-analytics|clarity\\.ms|ser-\\d+-host|\\.store$")

private data class SearchKey(val title: String, val year: Int, val season: Int?, val episode: Int?)

private val ORDINALS_AR = listOf("الاول", "الثاني", "الثالث", "الرابع", "الخامس", "السادس", "السابع", "الثامن", "التاسع", "العاشر",
    "الحادي", "الثاني عشر", "الثالث عشر", "الرابع عشر", "الخامس عشر")
private fun norm(s: String) = s.lowercase().replace('أ', 'ا').replace('إ', 'ا').replace('آ', 'ا').replace('ة', 'ه').replace('ى', 'ي')
private fun key(s: String) = norm(s).filter { it.isLetterOrDigit() }

/** The best same-site link for the title (and season/episode) among the page's links. */
private fun pickLink(json: String?, wanted: SearchKey, pageUrl: String?, episodeOnly: Boolean = false, seasonOnly: Boolean = false, note: (String) -> Unit): String? =
    pickLinks(json, wanted, pageUrl, episodeOnly, seasonOnly, note).firstOrNull()

/** Every matching link, best first (the first may be the wrong version of a shared title: the page is checked before it is used). */
private fun pickLinks(json: String?, wanted: SearchKey, pageUrl: String?, episodeOnly: Boolean = false, seasonOnly: Boolean = false, note: (String) -> Unit): List<String> {
    val arr = runCatching { org.json.JSONArray(json ?: return emptyList()) }.getOrNull() ?: return emptyList()
    val host = Uri.parse(pageUrl ?: "").host
    val titleKey = key(wanted.title)
    val found = ArrayList<Pair<String, Int>>()
    for (i in 0 until arr.length()) {
        val o = arr.getJSONObject(i)
        val url = o.optString("u")
        val text = norm(o.optString("t") + " " + Uri.decode(url))
        val parsed = Uri.parse(url)
        if (parsed.host != host || url.substringBefore('#') == pageUrl?.substringBefore('#')) continue
        if (parsed.getQueryParameter("s") != null || parsed.path.isNullOrBlank() || parsed.path == "/") continue
        if (Regex("/(category|genre|tag|page|author|actor|cast)/").containsMatchIn(url)) continue
        if (titleKey.isNotEmpty() && !key(text).contains(titleKey)) continue
        var score = 10
        if (wanted.year.toString() in text) score += 5
        if (wanted.episode != null) {
            val sxe = Regex("-s(\\d+)-e(\\d+)").find(url.lowercase())
            val ep = sxe?.groupValues?.get(2)?.toIntOrNull()
                ?: Regex("(?:الحلقه|episode|ep)\\s*-?\\s*(\\d+)").find(text)?.groupValues?.get(1)?.toIntOrNull()
            if (ep != null && ep != wanted.episode) continue
            if (ep == wanted.episode) score += 20
            val season = sxe?.groupValues?.get(1)?.toIntOrNull() ?: Regex("(?:الموسم|season)\\s*-?\\s*([^\\s-]+)").find(text)?.groupValues?.get(1)?.let { s ->
                s.toIntOrNull() ?: ORDINALS_AR.indexOf(s).takeIf { it >= 0 }?.plus(1)
            }
            if (season != null && season != wanted.season) continue
            if (season == wanted.season) score += 5
            if (episodeOnly && ep == null) continue
            // A season's own page: the right season named, no episode.
            if (seasonOnly && (season != wanted.season || ep != null)) continue
        }
        if (com.alyoushw.watchhub.data.BlockedSources.blockedUrl(url)) continue
        found += url to score
    }
    val ranked = found.sortedByDescending { it.second }.map { it.first }.distinct().take(5)
    note("pick ${ranked.firstOrNull()} (${arr.length()} links, ${ranked.size} candidates)")
    return ranked
}

/** IMDb numbers, title and visible text of the page now open, to check it is the work asked for. */
private const val FACTS_SCRIPT = """(function(){var im=[];document.querySelectorAll('a[href*="imdb.com/title/"]').forEach(function(a){var m=a.href.match(/tt\d{7,10}/);if(m)im.push(m[0]);});
var h=document.querySelector('h1');var hd=(h?h.textContent:'')+' '+document.title;var t=(document.body?document.body.innerText:'');
return JSON.stringify({i:im,h:hd.replace(/\s+/g,' ').slice(0,300),t:t.replace(/\s+/g,' ').slice(0,6000)});})()"""


/** Every link on the page with its visible text (or image title). */
private const val LINKS_SCRIPT = """(function(){var o=[];document.querySelectorAll('a[href]').forEach(function(a){
var t=(a.textContent||'')+' '+(a.title||'');var i=a.querySelector('img');if(i)t+=' '+(i.alt||'')+' '+(i.title||'');
o.push({u:a.href,t:t.replace(/\s+/g,' ').trim().slice(0,200)});});return JSON.stringify(o.slice(0,400));})()"""

/**
 * Clickable server entries: inside the block titled like "سيرفرات المشاهدة" when there is one,
 * else anywhere on the page (player pages); menus, downloads and social buttons are left out.
 */
private const val CANDIDATES = """function cands(){
var heads=[].slice.call(document.querySelectorAll('h1,h2,h3,h4,h5,h6,div,span,p,strong')).filter(function(e){var t=(e.textContent||'').trim();
return e.children.length<3&&t.length<40&&/سيرفرات المشاهده|سيرفرات المشاهدة|المشاهدة|watch servers|servers/i.test(t);});
var root=null;for(var h=0;h<heads.length&&!root;h++){var p=heads[h].parentElement;for(var k=0;k<4&&p;k++){
if(p.querySelectorAll('button,a,li,[onclick],[data-id],[data-server],[data-url],[data-link],[role=button]').length>0){root=p;break;}p=p.parentElement;}}
if(!root)root=document.body;if(!root)return [];
var els=[].slice.call(root.querySelectorAll('button,li,a,[onclick],[data-id],[data-server],[data-url],[data-link],[role=button]')).filter(function(e){
var t=(e.textContent||'').replace(/\s+/g,' ').trim();if(!t||t.length>60)return false;
if(/تحميل|download|تليجرام|telegram|عودة|back|skip|تخطي|facebook|twitter|الرئيسية|home|بحث|search|حمل/i.test(t))return false;
if(e.closest('header,nav,footer,[class*=menu],[class*=nav]'))return false;
var r=e.getBoundingClientRect();if(r.width<20||r.height<10)return false;
if(e.tagName==='A'){var href=e.getAttribute('href')||'';if(href&&!/^(#|javascript)/i.test(href)){try{if(new URL(e.href).host!==location.host)return false;}catch(x){return false;}}}
return true;});
return els.filter(function(e){return !els.some(function(o){return o!==e&&e.contains(o);});}).slice(0,15);}"""

/** A short picture of the server area and frames, for the report (no scripts or images). */
private const val DUMP_SCRIPT = """(function(){var b=document.body?document.body.innerHTML:'';var i=b.search(/سيرفرات|المشاهدة|servers/i);
var s=(i>=0?b.substr(Math.max(0,i-200),2500):b.substr(0,1500)).replace(/<svg[\s\S]*?<\/svg>/g,'').replace(/<script[\s\S]*?<\/script>/g,'').replace(/<img[^>]*>/g,'').replace(/\s+/g,' ');
var f=[].slice.call(document.querySelectorAll('iframe')).map(function(x){return x.src}).join(' | ');return 'iframes: '+f+' || '+s;})()"""

/** The page's server buttons (their encoded data-link), player frames and download links. */
private const val SERVER_LINKS_SCRIPT = """(function(){
var l=[].slice.call(document.querySelectorAll('[data-link]')).map(function(e){return e.getAttribute('data-link')||''});
var f=[].slice.call(document.querySelectorAll('iframe[src]')).map(function(e){return e.src});
var dl=[].slice.call(document.querySelectorAll('.downloads a[href], a[href*="go.php"]')).map(function(a){return {u:a.href,t:(a.textContent||'').replace(/\s+/g,' ').trim()}});
return JSON.stringify({l:l,f:f,dl:dl});})()"""

/** A link to the page's separate "watch" page, if it has one. */
private const val WATCH_LINK_SCRIPT = """(function(){var a=[].slice.call(document.querySelectorAll('a[href]')).find(function(a){
var t=(a.textContent||'')+' '+(a.className||'');return /(^|\s)(مشاهدة|شاهد|watch)(\s|$)|watch/i.test(t)&&a.host===location.host&&a.href!==location.href;});
return a?a.href:'';})()"""

/**
 * Runs in every frame (the player's server list is usually an iframe of another host): reports
 * server addresses, download links and media the frame's player holds, a few times while it loads.
 */
private val FRAME_SCAN = """
(function(){
  if(window.__whScan)return;window.__whScan=true;
  var skip=/(t\.me|telegram|twitter\.com|x\.com\/|facebook|instagram|tiktok|play\.google|apps\.apple|\.apk(\?|$)|whatsapp|doubleclick|googlesyndication)/i;
  function abs(u){try{return new URL(u,location.href).href}catch(e){return null}}
  function scan(){
    var links=[],media=[],seen={};
    function add(u,l,k){u=abs(u);if(!u||!/^https?:/.test(u)||skip.test(u)||seen[u])return;if(u.split('#')[0]===location.href.split('#')[0])return;
      seen[u]=1;links.push({u:u,l:(l||'').replace(/\s+/g,' ').trim().slice(0,50),k:k});}
    function m(u){u=abs(u);if(u&&/^https:/.test(u)&&media.indexOf(u)<0)media.push(u);}
    var attrs=['data-src','data-url','data-link','data-embed','data-embed-url','data-server','data-watch','data-iframe','data-frame','data-href','data-video'];
    document.querySelectorAll('['+attrs.join('],[')+']').forEach(function(e){attrs.forEach(function(a){var v=e.getAttribute(a);
      if(v&&/^(https?:)?\/\//.test(v)&&!/\.(jpe?g|png|webp|gif|svg|css|js)(\?|$)/i.test(v))add(v,e.textContent||e.title,'watch');});});
    function chrome(e){return e.closest&&e.closest('header,nav,footer,aside,.menu,.navbar,.footer,.header,[class*="menu"],[class*="nav"],[id*="menu"]');}
    document.querySelectorAll('iframe[src]').forEach(function(f){var r=f.getBoundingClientRect();if(r.width>200&&r.height>100)add(f.src,'','watch');});
    document.querySelectorAll('a[href]').forEach(function(a){if(chrome(a))return;var t=(a.textContent||'')+' '+(a.className||'')+' '+((a.parentElement&&a.parentElement.className)||'');
      if(/\.(mp4|mkv|m3u8)(\?|$)/i.test(a.href))m(a.href);
      if(/تحميل|download/i.test(t))add(a.href,a.textContent,'download');});
    try{if(window.jwplayer){(jwplayer().getPlaylist()||[]).forEach(function(i){(i.sources||[{file:i.file}]).forEach(function(s){if(s.file)m(s.file);});});}}catch(e){}
    document.querySelectorAll('video,source').forEach(function(v){var s=v.currentSrc||v.src;if(s&&!/^blob:/.test(s))m(s);});
    var html=document.documentElement?document.documentElement.innerHTML:'',re=/https?:\/\/[^"'\s<>\\]+?\.(m3u8|mp4|mkv)(\?[^"'\s<>\\]*)?/gi,x,n=0;
    while((x=re.exec(html))&&n<20){m(x[0]);n++;}
    try{window.watchHubScan.postMessage(JSON.stringify({page:location.href,links:links.slice(0,60),media:media.slice(0,10)}));}catch(e){}
  }
  var runs=0;var t=setInterval(function(){scan();if(++runs>=8)clearInterval(t);},1500);
  document.addEventListener('DOMContentLoaded',scan);
})();
""".trimIndent()
