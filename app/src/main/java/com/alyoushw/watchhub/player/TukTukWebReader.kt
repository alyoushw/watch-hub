package com.alyoushw.watchhub.player

import android.annotation.SuppressLint
import android.app.Activity
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import com.alyoushw.watchhub.data.TukTukHttp
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/**
 * Opens one TukTuk page in a tiny hidden browser inside the player (the site lets real browsers through, like the series
 * page's search does) and reads its server buttons, so «كمّل» and the next / previous episode find their link here.
 * Adverts, images and fonts are not loaded; the browser is removed as soon as the page answered (or after [timeoutMs]).
 */
object TukTukWebReader {
    private const val FACTS = """(function(){if(!document.querySelector('[data-link]')&&!document.querySelector('iframe[src*="/iframe/"]'))return '';
var im=[];document.querySelectorAll('a[href*="imdb.com/title/"]').forEach(function(a){var m=a.href.match(/tt\d{7,10}/);if(m)im.push(m[0]);});
var h=document.querySelector('h1');var t=document.body?document.body.innerText:'';
return JSON.stringify({l:[].slice.call(document.querySelectorAll('[data-link]')).map(function(e){return e.getAttribute('data-link')||''}),
f:[].slice.call(document.querySelectorAll('iframe[src]')).map(function(e){return e.src}),i:im,
h:((h?h.textContent:'')+' '+document.title).replace(/\s+/g,' ').slice(0,300),t:t.replace(/\s+/g,' ').slice(0,6000)});})()"""
    private val BLOCK = Regex("agl\\d|xbeat|histats|adangle|popads|propeller|adsterra|exoclick|doubleclick|googlesyndication|googletagmanager|google-analytics|clarity\\.ms")

    @SuppressLint("SetJavaScriptEnabled")
    suspend fun read(activity: Activity, url: String, timeoutMs: Long = 20_000): TukTukHttp.Facts? {
        if (activity.isFinishing) return null
        val root = activity.window?.decorView as? ViewGroup ?: return null
        val web = try { WebView(activity) } catch (_: Throwable) { return null } // no WebView on this device
        return try {
            web.alpha = 0f
            web.settings.javaScriptEnabled = true
            web.settings.domStorageEnabled = true
            web.settings.blockNetworkImage = true
            web.settings.mediaPlaybackRequiresUserGesture = true
            web.settings.javaScriptCanOpenWindowsAutomatically = false
            CookieManager.getInstance().setAcceptThirdPartyCookies(web, true)
            web.webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    val scheme = request.url.scheme
                    if (scheme != "http" && scheme != "https") return true
                    // The page itself (and Cloudflare's check) only: advert redirects stay out.
                    return request.isForMainFrame && !request.url.host.orEmpty().contains("tuktuk", true) && !request.url.host.orEmpty().contains("cloudflare", true)
                }
                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                    val path = request.url.path.orEmpty().lowercase()
                    if (!request.isForMainFrame && (BLOCK.containsMatchIn(request.url.host.orEmpty()) ||
                            Regex("\\.(png|jpe?g|gif|webp|svg|ico|woff2?|ttf|otf)$").containsMatchIn(path)))
                        return WebResourceResponse("text/plain", "utf-8", java.io.ByteArrayInputStream(ByteArray(0)))
                    return null
                }
            }
            root.addView(web, ViewGroup.LayoutParams(1, 1))
            web.loadUrl(url)
            withTimeoutOrNull(timeoutMs) {
                while (true) {
                    delay(300)
                    val raw = js(web, FACTS)
                    if (!raw.isNullOrBlank()) {
                        val o = runCatching { org.json.JSONObject(raw) }.getOrNull() ?: continue
                        fun list(k: String) = o.optJSONArray(k)?.let { a -> (0 until a.length()).map { a.optString(it) } }.orEmpty()
                        return@withTimeoutOrNull TukTukHttp.Facts(list("l"), list("f"), list("i"), o.optString("h"), o.optString("t"))
                    }
                }
                null
            }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { null }
        finally {
            runCatching { web.stopLoading(); root.removeView(web); web.destroy() }
        }
    }

    private suspend fun js(view: WebView, script: String): String? = suspendCancellableCoroutine { c ->
        view.evaluateJavascript(script) { encoded ->
            if (c.isActive) c.resume(runCatching { org.json.JSONTokener(encoded).nextValue() as? String }.getOrNull())
        }
    }
}
