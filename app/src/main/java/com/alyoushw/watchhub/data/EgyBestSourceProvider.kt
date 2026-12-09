package com.alyoushw.watchhub.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import org.jsoup.Jsoup
import org.jsoup.nodes.Document

/** Resolve public episode servers afresh; never persist session URLs as source identifiers. */
class EgyBestSourceProvider : WatchSourceProvider {
    private val embeds = TopCinemaSourceProvider()
    private val probe = StreamProbe(verifyHlsSegments = true)

    /**
     * Fast and forgiving: one search per name (all at once), the result with this season and episode (or this film) first.
     * The site often names a show differently («Kusuriya no Hitorigoto» for «The Apothecary Diaries»): a result counts when
     * its name is one of ours or when its page's story names the show. Not found → nothing, quickly.
     */
    override suspend fun search(query: SourceQuery): List<WatchSource> = withContext(Dispatchers.IO) {
        if (!query.valid) return@withContext emptyList()
        val titles = aliases(query)
        val names = titles.toMutableList()
        val tv = query.type == MediaType.TV
        suspend fun hits(terms: List<String>) = coroutineScope {
            terms.distinct().map { t -> async { try { list(t, tv) } catch (e: CancellationException) { throw e } catch (_: Exception) { emptyList() } } }
                .awaitAll().flatten().distinctBy { it.first }
        }
        val visited = mutableSetOf<String>()
        suspend fun tryPages(found: List<Pair<String, String>>): WatchSource? {
            val wanted = found.filter { (_, name) -> parse(name)?.let { sameEpisode(it, query, tv) } == true }
                .sortedBy { (_, name) -> if (nameOk(parse(name)!!.name, names)) 0 else 1 }
            for ((url, _) in wanted.take(5)) {
                if (!visited.add(url)) continue
                val doc = try { read(url) } catch (e: CancellationException) { throw e } catch (_: Exception) { continue }
                safelyResolve(doc, query, names)?.let { return it }
                // A page of the same season lists all its episodes: take ours from there.
                if (tv) episodeLink(doc, query)?.takeIf { visited.add(it) }?.let { link ->
                    try { safelyResolve(read(link), query, names)?.let { return it } } catch (e: CancellationException) { throw e } catch (_: Exception) {}
                }
            }
            return null
        }
        // The site's search is literal: «El Camino: A Breaking Bad Movie» finds nothing, «El Camino» does.
        val terms = titles.take(3).flatMap { t ->
            listOf(t, t.replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim(), t.split(Regex("\\s*[:–-]\\s+|:\\s*")).first().trim())
        }.filter { it.length >= 3 }.distinctBy { it.lowercase() }
        val first = hits(terms)
        tryPages(first)?.let { return@withContext listOf(it) }
        if (!tv) return@withContext emptyList()
        // The show is there under the site's own name: search that name with the season and the episode.
        // Each different name once (one page read for it at most).
        val siteNames = first.mapNotNull { (url, name) -> parse(name)?.takeIf { it.series }?.let { url to it.name } }
            .distinctBy { SourceQuery.titleKey(it.second) }.take(4)
            .filter { (url, n) -> nameOk(n, titles) || mentionsShow(url, titles) }.map { it.second }.take(2)
        // A name the site's own pages confirmed counts as the show's from here on.
        names += siteNames
        val searchNames = siteNames.ifEmpty { titles.take(2) }
        val ord = ORDINALS.getOrNull((query.season ?: 1) - 1) ?: "${query.season}"
        val more = searchNames.flatMap { n -> listOf("$n الموسم $ord الحلقة ${query.episode}", "$n الحلقة ${query.episode}") }
        tryPages(hits(more).filterNot { it.first in visited })?.let { return@withContext listOf(it) }
        emptyList()
    }

    /** One search page: (link, name) of each result. */
    private fun list(term: String, tv: Boolean): List<Pair<String, String>> {
        val url = BASE.toHttpUrl().newBuilder().addQueryParameter("s", term)
            .addQueryParameter("type", if (tv) "series" else "movies").build().toString()
        return read(url).select("a.block[href]").mapNotNull { a ->
            val href = a.absUrl("href").takeIf { it.toHttpUrlOrNull()?.host == HOST } ?: return@mapNotNull null
            href to a.selectFirst("h3.title")?.text().orEmpty()
        }
    }

    private fun mentionsShow(url: String, titles: List<String>): Boolean =
        try { mentions(read(url), titles) } catch (e: CancellationException) { throw e } catch (_: Exception) { false }

    /** The page's story names the show (in English, the original or Arabic). */
    private fun mentions(doc: Document, titles: List<String>): Boolean {
        val text = " " + SourceQuery.titleKey(arabic(doc.select("h1.main-title, .story, .main-article p, meta[name=description]")
            .joinToString(" ") { it.text() + " " + it.attr("content") })) + " "
        return titles.map { SourceQuery.titleKey(arabic(it)) }.any { it.length >= 4 && " $it " in text }
    }

    /** In a season's episode list (on any of its pages): the link to episode [query.episode]. */
    private fun episodeLink(doc: Document, query: SourceQuery): String? {
        val here = parse(doc.selectFirst("h1.main-title")?.text().orEmpty()) ?: return null
        if (here.season != (query.season ?: 1)) return null
        return doc.select("a[href]").firstOrNull { a ->
            Regex("^الحلقه\\s*(\\d+)$").find(arabic(a.text()).trim())?.groupValues?.get(1)?.toIntOrNull() == query.episode &&
                a.absUrl("href").toHttpUrlOrNull()?.host == HOST
        }?.absUrl("href")
    }

    override suspend fun find(query: SourceQuery, id: String): WatchSource? = withContext(Dispatchers.IO) {
        if (!query.valid) return@withContext null
        val post = Regex("egybest-(\\d{1,10})").matchEntire(id)?.groupValues?.get(1) ?: return@withContext null
        // Our own earlier find: the page was checked then (its name can be the site's own).
        safelyResolve(read("$BASE?p=$post"), query, aliases(query), trusted = true)
    }

    override suspend fun findVariant(query: SourceQuery, id: String, variantId: String): WatchSource? = withContext(Dispatchers.IO) {
        if (!query.valid) return@withContext null
        val post = Regex("egybest-(\\d{1,10})").matchEntire(id)?.groupValues?.get(1) ?: return@withContext null
        resolve(read("$BASE?p=$post"), query, aliases(query), variantId, trusted = true)
    }

    private suspend fun safelyResolve(doc: Document, query: SourceQuery, titles: List<String>, trusted: Boolean = false): WatchSource? = try {
        resolve(doc, query, titles, trusted = trusted)
    } catch (e: CancellationException) { throw e }
    catch (_: Exception) { null }

    private suspend fun resolve(doc: Document, query: SourceQuery, titles: List<String>, targetId: String? = null, trusted: Boolean = false): WatchSource? {
        val page = doc.location().toHttpUrlOrNull()?.takeIf { it.host == HOST } ?: return null
        val title = doc.selectFirst("h1.main-title")?.text() ?: return null
        val parsed = parse(title) ?: return null
        val tv = query.type == MediaType.TV
        if (!sameEpisode(parsed, query, tv, requireEpisode = true)) return null
        val named = nameOk(parsed.name, titles)
        if (!trusted && !named && !mentions(doc, titles)) return null
        val imdb = doc.select("a[href*=imdb.com/title/]").mapNotNull { Regex("tt\\d{7,10}").find(it.attr("href"))?.value }
        if (!query.imdbId.isNullOrBlank() && imdb.isNotEmpty() && query.imdbId !in imdb) return null
        // A later season's air year differs from the series debut year in TMDB.
        // Compare against TMDB's selected season year, never the WordPress publication date.
        val years = Regex("\\b(?:18|19|20|21)\\d{2}\\b").findAll(arabic(title)).mapNotNull { it.value.toIntOrNull() }.toList()
        val yearMatches = query.year in years || query.type == MediaType.TV && query.seasonYear != null && query.seasonYear in years
        if (!yearMatches && !tv && (query.imdbId.isNullOrBlank() || query.imdbId !in imdb)) return null
        val post = doc.selectFirst("link[rel=shortlink]")?.absUrl("href")?.toHttpUrlOrNull()?.queryParameter("p")
            ?.takeIf { it.matches(Regex("\\d{1,10}")) } ?: return null
        val servers = doc.select("#WatchServers [data-embed-url]").mapNotNull {
            val url = it.attr("data-embed-url").toHttpUrlOrNull()?.takeIf { parsed -> parsed.isHttps } ?: return@mapNotNull null
            SourceWebLink(it.text().ifBlank { url.host }, url.toString())
        }.distinctBy { it.url }
        val downloads = doc.select(".download-section .tr, .downloads .tr").mapNotNull { row ->
            val url = row.selectFirst("a[href]")?.absUrl("href")?.toHttpUrlOrNull()?.takeIf { it.isHttps } ?: return@mapNotNull null
            val label = row.children().take(2).joinToString(" · ") { it.text() }.ifBlank { url.host }
            SourceWebLink(label, url.toString(), download = true)
        }.distinctBy { it.url }
        val limit = Semaphore(4)
        val variants = coroutineScope {
            servers.withIndex().filter { (index, server) ->
                server.url.toHttpUrlOrNull()?.host in EMBED_HOSTS &&
                    (targetId == null || targetId.startsWith("egy-${serverKey(server.url)}-") || targetId.startsWith("server-$index-"))
            }.map { (index, server) -> async {
                limit.withPermit {
                    try {
                        embeds.resolveEmbed(server.url, page.toString(), server.label, index.toString(), EMBED_HOSTS)
                            .map { variant -> variant.copy(id = if (targetId?.startsWith("server-") == true) variant.id
                                else "egy-${serverKey(server.url)}-${variantKey(variant)}") }
                            .filter { targetId == null || it.id == targetId }
                            .filter { probe.compatible(it) }
                    } catch (e: CancellationException) { throw e }
                    catch (_: Exception) { emptyList() }
                }
            } }.awaitAll().flatten().distinctBy { it.url }
        }
        if (variants.isEmpty() && servers.isEmpty() && downloads.isEmpty()) return null
        return WatchSource("egybest-$post", "egybest", "EgyBest", query, variants,
            attribution = "EgyBest · ${query.originalTitle} (${query.year}) · $page", licenceUrl = page.toString(),
            webLinks = servers + downloads)
    }

    /** A result's name read: films or series, its season and episode, the show's own name. */
    private class Parsed(val series: Boolean, val season: Int, val episode: Int?, val name: String)

    private fun parse(raw: String): Parsed? {
        var text = arabic(raw).removePrefix("مشاهده ").trim()
        val kind = text.substringBefore(' ')
        val series = kind in setOf("مسلسل", "انمي", "كرتون", "برنامج")
        if (!series && kind != "فيلم") return null
        text = text.substringAfter(' ')
        val seasonWord = Regex("(?:الموسم|الجزء)\\s+(\\d+|[^\\s]+(?:\\s+عشر)?)").find(text)?.groupValues?.get(1)?.trim()
        val season = seasonWord?.let { w -> w.toIntOrNull() ?: ORDINALS.indexOfFirst { o -> o == w || o.trimEnd('ي') == w.trimEnd('ي', 'ى') }.takeIf { it >= 0 }?.plus(1) }
            ?: Regex("season\\s*(\\d+)", RegexOption.IGNORE_CASE).find(text)?.groupValues?.get(1)?.toIntOrNull() ?: 1
        val episode = Regex("الحلقه\\s*(\\d+)").find(text)?.groupValues?.get(1)?.toIntOrNull()
        val name = text.split(Regex("\\s+(?:الموسم|الجزء|الحلقه|مترجم|مترجمه|مدبلج|مدبلجه|اون\\s*لاين|اونلاين)(?=\\s|$)")).first()
            .replace(Regex("\\bseason\\s*\\d+.*$", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\(?\\b(?:18|19|20|21)\\d{2}\\b\\)?\\s*$"), "").trim()
        return Parsed(series, season, episode, name)
    }

    private fun sameEpisode(p: Parsed, query: SourceQuery, tv: Boolean, requireEpisode: Boolean = false): Boolean {
        if (p.series != tv) return false
        if (!tv) return true
        if (p.season != query.season) return false
        return if (requireEpisode) p.episode == query.episode else p.episode == null || p.episode == query.episode
    }

    /** The same name, or one that starts with ours (a subtitle after it). */
    private fun nameOk(name: String, titles: List<String>): Boolean {
        val n = SourceQuery.titleKey(arabic(name))
        if (n.isEmpty()) return false
        return titles.map { SourceQuery.titleKey(arabic(it)) }.any { t -> t == n || (t.length >= 6 && (n.startsWith("$t ") || t.startsWith("$n ") && n.length >= 6)) }
    }

    private fun aliases(query: SourceQuery) = listOfNotNull(query.searchTitle, query.originalTitle, query.arabicTitle)
        .filter { it.isNotBlank() }.distinctBy { SourceQuery.titleKey(it) }

    /** Host order can change on the website; source identity must follow the embed, not its row. */
    private fun serverKey(url: String): String = java.security.MessageDigest.getInstance("SHA-256")
        .digest(url.toByteArray(Charsets.UTF_8)).take(8).joinToString("") { "%02x".format(it.toInt() and 255) }

    private fun variantKey(variant: SourceVariant): String =
        Regex("/(hls[234]?)(?:/|_)").find(variant.url.toHttpUrlOrNull()?.encodedPath.orEmpty())?.groupValues?.get(1)
            ?: "${variant.transport.name.lowercase(java.util.Locale.ROOT)}-${variant.id.substringAfterLast('-')}"

    private fun read(url: String): Document {
        val parsed = url.toHttpUrlOrNull()?.takeIf { it.isHttps && it.host == HOST } ?: throw SourceException("رابط EgyBest غير متوافق")
        return SourceHttp.client.newCall(Request.Builder().url(parsed).header("User-Agent", AGENT).build()).execute().use { response ->
            if (!response.isSuccessful || response.request.url.host != HOST) throw SourceException("تعذر الوصول إلى EgyBest (${response.code})")
            val source = response.body?.source() ?: throw SourceException("صفحة EgyBest فارغة")
            if (source.request(2 * 1024 * 1024L + 1)) throw SourceException("صفحة EgyBest أكبر من الحد المسموح")
            Jsoup.parse(source.readByteArray().toString(Charsets.UTF_8), response.request.url.toString())
        }
    }

    private fun arabic(value: String) = value.map { char -> when (char) {
        'أ', 'إ', 'آ' -> 'ا'; 'ة' -> 'ه'; 'ى' -> 'ي'; in '٠'..'٩' -> '0' + (char - '٠'); in '۰'..'۹' -> '0' + (char - '۰'); else -> char
    } }.joinToString("").trim()

    companion object {
        private const val HOST = "egytbest.live"
        private const val BASE = "https://egytbest.live/"
        private const val AGENT = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0.0.0 Safari/537.36"
        private val EMBED_HOSTS = setOf("uqload.vc", "uqload.net", "www.mp4upload.com", "mp4upload.com", "vidspeed.org", "vidmoly.org", "1vid.xyz", "mp4plus.org",
            "forafile.com", "smoothpre.com", "minochinos.com", "stmruby.com", "streamruby.com", "hgcloud.to", "playmogo.com", "mixdrop.top", "mixdrop.ps", "voe.sx")
        private val ORDINALS = listOf("الاول", "الثاني", "الثالث", "الرابع", "الخامس", "السادس", "السابع", "الثامن", "التاسع", "العاشر",
            "الحادي عشر", "الثاني عشر", "الثالث عشر", "الرابع عشر", "الخامس عشر", "السادس عشر", "السابع عشر", "الثامن عشر", "التاسع عشر", "العشرون")
    }
}
