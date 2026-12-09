package com.alyoushw.watchhub.data

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * TukTuk without the hidden browser, once that browser has opened the site on this device: its pages are read
 * directly with the same browser name and the site's cookies the browser already holds (Cloudflare let this
 * device in). Much quicker (no page drawing), and it works from the player, so «الحلقة الجاية» finds its link.
 * When the site wants the browser again (the pass ran out), this answers null and the browser is used.
 */
object TukTukHttp {
    private const val PREFS = "tuktuk"
    private val client by lazy { SourceHttp.client.newBuilder().callTimeout(10, TimeUnit.SECONDS).followRedirects(true).build() }
    private val found = java.util.concurrent.ConcurrentHashMap<String, Found>()

    data class Found(val variant: SourceVariant, val page: String)

    /** The browser reached the site at [pageUrl]: remember the site's real address for direct reads. */
    fun remember(context: Context, pageUrl: String?) {
        val url = pageUrl?.toHttpUrlOrNull()?.takeIf { it.isHttps && "tuktuk" in it.host } ?: return
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("home", "https://${url.host}/").apply()
    }

    private fun home(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("home", null)

    private fun agent(context: Context): String? = try { android.webkit.WebSettings.getDefaultUserAgent(context) } catch (_: Throwable) { null }

    private fun read(url: String, agent: String): String? {
        val cookies = try { android.webkit.CookieManager.getInstance().getCookie(url) } catch (_: Throwable) { null }
        if (cookies.isNullOrBlank()) return null
        return client.newCall(Request.Builder().url(url).header("User-Agent", agent).header("Cookie", cookies)
            .header("Accept", "text/html,application/xhtml+xml").build()).execute().use { r ->
            if (!r.isSuccessful) return null
            val body = r.body?.source() ?: return null
            if (body.request(3L * 1024 * 1024 + 1)) return null
            body.readUtf8().takeUnless { "cf-chl" in it || "Just a moment" in it }
        }
    }

    /** The film's or episode's first playing link, or null (not there, or the site wants the browser first). */
    suspend fun find(context: Context, query: SourceQuery, onProgress: (String) -> Unit = {}): Found? = withContext(Dispatchers.IO) {
        val key = "${query.type}:${query.tmdbId}:${query.season}:${query.episode}"
        found[key]?.let { return@withContext it }
        val home = home(context) ?: return@withContext null
        val agent = agent(context) ?: return@withContext null
        val title = query.searchTitle?.takeIf { it.isNotBlank() } ?: query.originalTitle
        val slug = title.lowercase().replace(Regex("[^a-z0-9\\s-]"), "").trim().replace(Regex("[\\s-]+"), "-")
        if (slug.length < 2) return@withContext null
        val tv = query.type == MediaType.TV
        val pages = if (tv) listOf("series-$slug-s%02d-e%02d/", "$slug-s%02d-e%02d/").map { home + it.format(query.season ?: 1, query.episode ?: 1) }
            else listOf("$home$slug-${query.year}/")
        for (page in pages) {
            val html = try { read(page, agent) } catch (e: CancellationException) { throw e } catch (_: Exception) { null } ?: continue
            val doc = org.jsoup.Jsoup.parse(html, page)
            val links = doc.select("[data-link]").mapNotNull { TukTukMirrors.decodeLink(it.attr("data-link")) } +
                doc.select("iframe[src]").map { it.absUrl("src") }.filter { "/iframe/" in it }
            if (links.isEmpty()) continue
            // The same check as the browser's: the page must be this work (IMDb number, or its name and year).
            val imdb = doc.select("a[href*=imdb.com/title/]").mapNotNull { Regex("tt\\d{7,10}").find(it.attr("href"))?.value }
            val head = (doc.selectFirst("h1")?.text().orEmpty() + " " + doc.title()).take(300)
            if (TukTukPageCheck.reject(query, imdb, doc.body()?.text().orEmpty().take(6000), page, head) != null) continue
            withContext(Dispatchers.Main) { onProgress("لقينا الحلقة، نجهّز السيرفر…") }
            for (mirror in links.distinct().take(3)) {
                // The first playing server wins; the rest are not waited for (they finish on their own, apart).
                val variant = run {
                    val first = CompletableDeferred<SourceVariant?>()
                    val job = kotlinx.coroutines.CoroutineScope(Dispatchers.IO).launch {
                        val r = try { TukTukMirrors.resolve(mirror, page, onVariant = { first.complete(it) }) }
                            catch (e: CancellationException) { throw e } catch (_: Exception) { null }
                        first.complete(r?.variants?.firstOrNull())
                    }
                    val v = withTimeoutOrNull(20_000) { first.await() }
                    job.cancel()
                    v
                }
                if (variant != null) return@withContext Found(variant, page).also { found[key] = it }
            }
        }
        null
    }
}
