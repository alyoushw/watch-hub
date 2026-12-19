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

    /** What a page holds: its server buttons (data-link) and player frames, IMDb numbers, heading and text (for the check). */
    data class Facts(val links: List<String>, val frames: List<String>, val imdb: List<String>, val head: String, val text: String)

    /** A link the in-app browser already found for this film / episode: «كمّل» on it plays at once. */
    fun keep(context: Context, query: SourceQuery, variant: SourceVariant, page: String) {
        found["${query.type}:${query.tmdbId}:${query.season}:${query.episode}"] = Found(variant, page)
        rememberPage(context, query, page)
    }

    /** The show's page address on the site («…-s01-e03/»): the other episodes are the same address with their numbers. */
    private fun rememberPage(context: Context, query: SourceQuery, page: String) {
        if (page.toHttpUrlOrNull()?.host?.contains("tuktuk") != true) return
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("page:${query.type}:${query.tmdbId}", page).apply()
    }

    private fun factsOf(html: String, page: String): Facts {
        val doc = org.jsoup.Jsoup.parse(html, page)
        return Facts(
            doc.select("[data-link]").map { it.attr("data-link") },
            doc.select("iframe[src]").map { it.absUrl("src") },
            doc.select("a[href*=imdb.com/title/]").mapNotNull { Regex("tt\\d{7,10}").find(it.attr("href"))?.value },
            (doc.selectFirst("h1")?.text().orEmpty() + " " + doc.title()).take(300),
            doc.body()?.text().orEmpty().take(6000),
        )
    }

    /** The browser reached the site at [pageUrl]: remember the site's real address for direct reads. */
    fun remember(context: Context, pageUrl: String?) {
        val url = pageUrl?.toHttpUrlOrNull()?.takeIf { it.isHttps && "tuktuk" in it.host } ?: return
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("home", "https://${url.host}/").apply()
    }

    private fun home(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("home", null)

    private fun agent(context: Context): String? = try { android.webkit.WebSettings.getDefaultUserAgent(context) } catch (_: Throwable) { null }

    private fun read(url: String, agent: String): String? {
        if (agent.isBlank()) return null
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
    suspend fun find(context: Context, query: SourceQuery, onProgress: (String) -> Unit = {},
        browser: (suspend (String) -> Facts?)? = null): Found? = withContext(Dispatchers.IO) {
        val key = "${query.type}:${query.tmdbId}:${query.season}:${query.episode}"
        found[key]?.let { return@withContext it }
        // The site's address the browser reached here, else its main one.
        val home = home(context) ?: "https://www.tuktukcinemas.com/"
        val agent = agent(context) ?: ""
        val title = query.searchTitle?.takeIf { it.isNotBlank() } ?: query.originalTitle
        val slug = title.lowercase().replace(Regex("[^a-z0-9\\s-]"), "").trim().replace(Regex("[\\s-]+"), "-")
        val tv = query.type == MediaType.TV
        val known = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("page:${query.type}:${query.tmdbId}", null)
        if (slug.length < 2 && known == null) return@withContext null
        val fromKnown = known?.let { k ->
            if (!tv) k else Regex("-s\\d+-e\\d+").find(k)?.let { m -> k.replaceRange(m.range, "-s%02d-e%02d".format(query.season ?: 1, query.episode ?: 1)) }
        }
        val guessed = if (tv) listOf("series-$slug-s%02d-e%02d/", "$slug-s%02d-e%02d/").map { home + it.format(query.season ?: 1, query.episode ?: 1) }
            else listOf("$home$slug-${query.year}/")
        val pages = (listOfNotNull(fromKnown) + guessed.takeIf { slug.length >= 2 }.orEmpty()).distinct()
        for (page in pages) {
            // Directly first; when the site wants a real browser (Cloudflare), the hidden one given here opens the page.
            val facts = (try { read(page, agent) } catch (e: CancellationException) { throw e } catch (_: Exception) { null })?.let { factsOf(it, page) }
                ?.takeIf { it.links.isNotEmpty() || it.frames.any { f -> "/iframe/" in f } }
                ?: browser?.let { b -> try { withContext(Dispatchers.Main) { b(page) } } catch (e: CancellationException) { throw e } catch (_: Exception) { null } }
                ?: continue
            val links = facts.links.mapNotNull { TukTukMirrors.decodeLink(it) } + facts.frames.filter { "/iframe/" in it }
            if (links.isEmpty()) continue
            // The same check as the browser's: the page must be this work (IMDb number, or its name and year).
            if (TukTukPageCheck.reject(query, facts.imdb, facts.text, page, facts.head) != null) continue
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
                if (variant != null) return@withContext Found(variant, page).also { found[key] = it; rememberPage(context, query, page) }
            }
        }
        null
    }
}
