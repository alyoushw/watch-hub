package com.alyoushw.watchhub.player

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import com.alyoushw.watchhub.data.MediaType
import com.alyoushw.watchhub.data.SourceQuery
import com.alyoushw.watchhub.data.SourceTransport
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/**
 * FaselHD (behind Cloudflare) through a tiny hidden browser on this device, like a person browsing: search the title, open
 * the film or the season, then the episode, open its player and take the video link the player asks for. Used by the
 * title page (a small card) and by the player itself («كمّل», next / previous episode). Adverts, images and fonts are not
 * loaded; every step has a time limit; the browser is removed at the end.
 */
object FaselResolver {
    const val HOME = "https://www.faselhd.cc/"
    private const val PREFS = "fasel"

    data class Found(val url: String, val transport: SourceTransport, val headers: Map<String, String>, val page: String)

    private val found = java.util.concurrent.ConcurrentHashMap<String, Found>()
    /** What each step did (for «انسخ التقرير»); no secrets. */
    val log = java.util.concurrent.ConcurrentLinkedDeque<String>()
    private fun note(s: String) { log.addFirst(s.take(300)); while (log.size > 120) log.removeLast() }

    private fun key(q: SourceQuery) = "${q.type}:${q.tmdbId}:${q.season}:${q.episode}"

    private val BLOCK = Regex("agl\\d|xbeat|histats|adangle|popads|propeller|adsterra|exoclick|doubleclick|googlesyndication|googletagmanager|google-analytics|clarity\\.ms|onclicka|pubfuture|a-ads")
    private val MEDIA = Regex("\\.(m3u8|mp4)(\\?|$)", RegexOption.IGNORE_CASE)

    private val ORDINALS = listOf("الاول", "الثاني", "الثالث", "الرابع", "الخامس", "السادس", "السابع", "الثامن", "التاسع", "العاشر",
        "الحادي عشر", "الثاني عشر", "الثالث عشر", "الرابع عشر", "الخامس عشر")
    private fun norm(s: String) = s.lowercase().replace('أ', 'ا').replace('إ', 'ا').replace('آ', 'ا').replace('ة', 'ه').replace('ى', 'ي')
        .map { c -> if (c in '٠'..'٩') '0' + (c - '٠') else c }.joinToString("")
    private fun compact(s: String) = norm(s).filter { it.isLetterOrDigit() }

    /** The season named in a text («الموسم الثاني», «موسم 2», «Season 2»), or null. */
    private fun seasonIn(text: String): Int? {
        val t = norm(text)
        Regex("(?:الموسم|موسم|season)\\s*(\\d{1,2})").find(t)?.let { return it.groupValues[1].toIntOrNull() }
        val after = Regex("(?:الموسم|موسم)\\s+(.+)").find(t)?.groupValues?.get(1) ?: return null
        // Longest ordinal first («الحادي عشر» before «الحادي»).
        return ORDINALS.withIndex().sortedByDescending { it.value.length }.firstOrNull { after.startsWith(norm(it.value)) }?.index?.plus(1)
    }
    private fun episodeIn(text: String): Int? = Regex("(?:الحلقه|حلقه|episode|ep)\\s*(\\d{1,4})").find(norm(text))?.groupValues?.get(1)?.toIntOrNull()

    private class Page(val web: WebView) {
        @Volatile var media: Pair<String, Map<String, String>>? = null
        var started: CompletableDeferred<Unit>? = null
    }

    @SuppressLint("SetJavaScriptEnabled")
    suspend fun find(activity: Activity, query: SourceQuery, onStatus: (String) -> Unit = {}): Found? {
        found[key(query)]?.let { return it }
        if (activity.isFinishing) return null
        val root = activity.window?.decorView as? ViewGroup ?: return null
        val web = try { WebView(activity) } catch (_: Throwable) { return null }
        val page = Page(web)
        return try {
            web.alpha = 0f
            web.settings.javaScriptEnabled = true
            web.settings.domStorageEnabled = true
            web.settings.blockNetworkImage = true
            web.settings.mediaPlaybackRequiresUserGesture = false
            web.settings.javaScriptCanOpenWindowsAutomatically = false
            web.settings.setSupportMultipleWindows(false)
            CookieManager.getInstance().setAcceptThirdPartyCookies(web, true)
            web.webViewClient = object : WebViewClient() {
                override fun onPageStarted(view: WebView, url: String?, favicon: android.graphics.Bitmap?) {
                    if (url != null && url != "about:blank") page.started?.complete(Unit)
                }
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    val scheme = request.url.scheme
                    return scheme != "http" && scheme != "https"
                }
                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                    val u = request.url
                    val s = u.toString()
                    // The player asks for its video: that link (with the headers it was asked with) is the answer.
                    if (MEDIA.containsMatchIn(u.path.orEmpty() + if (u.query != null) "?" else "") && page.media == null && !BLOCK.containsMatchIn(u.host.orEmpty()))
                        page.media = s to request.requestHeaders.orEmpty()
                    if (!request.isForMainFrame && (BLOCK.containsMatchIn(u.host.orEmpty()) ||
                            Regex("\\.(png|jpe?g|gif|webp|svg|ico|woff2?|ttf|otf)$").containsMatchIn(u.path.orEmpty().lowercase())))
                        return WebResourceResponse("text/plain", "utf-8", java.io.ByteArrayInputStream(ByteArray(0)))
                    return null
                }
            }
            root.addView(web, ViewGroup.LayoutParams(1, 1))
            resolve(activity, page, query, onStatus)?.also { found[key(query)] = it }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { note("error $e"); null }
        finally { runCatching { web.stopLoading(); root.removeView(web); web.destroy() } }
    }

    private suspend fun js(web: WebView, script: String): String? = suspendCancellableCoroutine { c ->
        web.evaluateJavascript(script) { encoded ->
            if (c.isActive) c.resume(runCatching { org.json.JSONTokener(encoded).nextValue() as? String }.getOrNull())
        }
    }

    /** Opens [url] and waits until [ready] holds (or [timeoutMs]); true when it did. */
    private suspend fun load(page: Page, url: String, ready: String, timeoutMs: Long = 20_000, referer: String? = null): Boolean {
        val started = CompletableDeferred<Unit>()
        page.started = started
        if (referer != null) page.web.loadUrl(url, mapOf("Referer" to referer)) else page.web.loadUrl(url)
        return withTimeoutOrNull(timeoutMs) {
            started.await()
            while (js(page.web, "(function(){try{return String(!!($ready))}catch(e){return 'false'}})()") != "true") delay(250)
        } != null
    }

    private data class Link(val url: String, val text: String)
    private suspend fun links(page: Page, selector: String): List<Link> {
        val raw = js(page.web, """(function(){var o=[];document.querySelectorAll('$selector').forEach(function(a){var i=a.querySelector('img');
            var t=(a.textContent||'')+' '+(a.title||'')+' '+(i?(i.alt||''):'');var h=a.href||'';
            if(!h){var m=(a.getAttribute('onclick')||'').match(/['"]([^'"]*\?p=\d+[^'"]*|https?:[^'"]+)['"]/);if(m)h=new URL(m[1],location.href).href;}
            if(h)o.push({u:h,t:t.replace(/\s+/g,' ').trim().slice(0,200)});});return JSON.stringify(o.slice(0,300));})()""") ?: return emptyList()
        val a = runCatching { org.json.JSONArray(raw) }.getOrNull() ?: return emptyList()
        return (0 until a.length()).map { a.getJSONObject(it) }.map { Link(it.optString("u"), it.optString("t")) }
    }

    private suspend fun resolve(context: Context, page: Page, q: SourceQuery, onStatus: (String) -> Unit): Found? {
        val tv = q.type == MediaType.TV
        val names = listOfNotNull(q.searchTitle, q.originalTitle, q.arabicTitle).map { it.trim() }.filter { it.length >= 2 }.distinct()
        val keys = names.map(::compact).filter { it.length >= 2 }
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val seasonKey = "season:${q.tmdbId}:${q.season}"
        var target: String? = null
        // A season page found before: its episode list is one step away.
        val knownSeason = if (tv) prefs.getString(seasonKey, null) else prefs.getString("film:${q.tmdbId}", null)
        if (knownSeason != null) { note("known $knownSeason"); target = knownSeason }
        if (target == null) {
            for (name in names.take(3)) {
                onStatus("نبحث عن «$name» في فاصل…")
                val ok = load(page, HOME + "?s=" + android.net.Uri.encode(name), "document.querySelector('.postDiv a, #postList a')||document.readyState==='complete'")
                note("search $name -> $ok ${page.web.url}")
                val results = links(page, ".postDiv a, #postList a").filter { l -> keys.any { compact(l.text + " " + android.net.Uri.decode(l.url)).contains(it) } }
                note("results ${results.size}: ${results.take(4).joinToString { it.text.take(50) }}")
                val pick = if (tv) {
                    // A result of this season (or any of the show's), never a film of the same name.
                    results.filter { !norm(it.text).contains("فيلم") }.let { r ->
                        r.firstOrNull { seasonIn(it.text) == q.season } ?: r.firstOrNull()
                    }
                } else {
                    results.filter { !norm(it.text).contains("مسلسل") }.let { r ->
                        r.firstOrNull { q.year > 0 && it.text.contains(q.year.toString()) } ?: r.firstOrNull { q.year <= 0 }
                    }
                }
                if (pick != null) { target = pick.url; break }
            }
        }
        val start = target ?: run { onStatus("مو موجود في فاصل."); return null }
        var pageUrl = start
        if (tv) {
            onStatus("نفتح صفحة المسلسل…")
            load(page, start, "document.querySelector('#epAll a, .epAll a, #seasonList, .seasonDiv')||document.readyState==='complete'")
            // The right season: its own page when the list names it.
            val seasons = links(page, "#seasonList .seasonDiv, .seasonDiv, #seasonList a")
            note("seasons ${seasons.joinToString { it.text.take(20) }}")
            val wantedSeason = seasons.firstOrNull { seasonIn(it.text) == q.season }
            if (wantedSeason != null && wantedSeason.url != page.web.url) {
                load(page, wantedSeason.url, "document.querySelector('#epAll a, .epAll a')||document.readyState==='complete'")
            } else if (seasons.size > 1 && wantedSeason == null) { onStatus("ما لقينا الموسم ${q.season} في فاصل."); return null }
            val seasonUrl = page.web.url ?: start
            val eps = links(page, "#epAll a, .epAll a")
            val ep = eps.firstOrNull { episodeIn(it.text) == q.episode }
            note("episodes ${eps.size}, wanted ${q.episode} -> ${ep?.url}")
            if (ep == null) { onStatus("ما لقينا الحلقة ${q.episode} في فاصل."); return null }
            prefs.edit().putString(seasonKey, seasonUrl).apply()
            pageUrl = ep.url
            onStatus("نفتح الحلقة…")
        } else onStatus("نفتح صفحة الفيلم…")
        load(page, pageUrl, "document.querySelector('[onclick*=\"player_iframe\"], iframe[name=\"player_iframe\"], iframe[src*=\"video_player\"]')||document.readyState==='complete'")
        if (!tv) prefs.edit().putString("film:${q.tmdbId}", pageUrl).apply()
        // The page's servers: «player_iframe.location.href = '…'» buttons and the player frame itself.
        val players = js(page.web, """(function(){var o=[];document.querySelectorAll('[onclick*="player_iframe"]').forEach(function(e){
            var m=(e.getAttribute('onclick')||'').match(/['"](https?:[^'"]+)['"]/);if(m)o.push(m[1]);});
            document.querySelectorAll('iframe[name="player_iframe"], iframe[src*="video_player"]').forEach(function(f){if(f.src)o.push(f.src);});
            return JSON.stringify(o);})()""")?.let { r -> runCatching { org.json.JSONArray(r) }.getOrNull() }
            ?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty().distinct()
        note("players ${players.size}: ${players.take(3).joinToString { it.take(80) }}")
        if (players.isEmpty()) { onStatus("ما لقينا سيرفر في صفحة فاصل."); return null }
        for (p in players.take(4)) {
            onStatus("نجهّز السيرفر…")
            page.media = null
            load(page, p, "true", timeoutMs = 8_000, referer = pageUrl)
            // Some players start only after a tap: press play once.
            js(page.web, "(function(){try{var b=document.querySelector('.jw-icon-display, .vjs-big-play-button, .plyr__control--overlaid, video');if(b){b.click&&b.click();}if(window.jwplayer){jwplayer().play();}}catch(e){}return ''})()")
            val media = withTimeoutOrNull(12_000) { while (page.media == null) delay(200); page.media }
            note("player $p -> ${media?.first?.take(100)}")
            if (media != null) {
                val (url, asked) = media
                val headers = buildMap {
                    put("User-Agent", page.web.settings.userAgentString)
                    put("Referer", asked["Referer"] ?: p)
                    asked["Origin"]?.let { put("Origin", it) }
                }
                return Found(url, if (url.contains(".m3u8", true)) SourceTransport.HLS else SourceTransport.MP4, headers, pageUrl)
            }
        }
        onStatus("السيرفرات ما اشتغلت.")
        return null
    }
}
