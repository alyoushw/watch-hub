package com.alyoushw.watchhub.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import org.jsoup.Jsoup
import org.jsoup.nodes.Document

/**
 * LodyNet (Indian, Asian and Turkish films and series): the same flow as EgyBest / TukTuk. It finds the exact title on the
 * site (name + year + type, or series + season + episode), lists the public servers the page declares, resolves each server
 * to a video the in-app player can play (never a web page) and keeps only the ones that answer. Servers marked encrypted
 * («Lody Plus», a paid subscription) are never touched. Switched on in Settings; off by default.
 */
class LodyNetSourceProvider : WatchSourceProvider {
    private val embeds = TopCinemaSourceProvider()
    private val probe = StreamProbe(verifyHlsSegments = true)

    /** Cheap check for the detail page: is there a page for this exact title? (No server is opened.) */
    suspend fun available(query: SourceQuery): Boolean = unavailableReason(query) == null

    /** null when the site has this exact title; otherwise why not (shown on the detail page so a missing button is never a mystery). */
    suspend fun unavailableReason(query: SourceQuery): String? = withContext(Dispatchers.IO) {
        try {
            val found = if (query.type == MediaType.TV) {
                // A series: its season page exists on the site (the episode is chosen afterwards).
                val base = base()
                val titles = aliases(query)
                titles.take(2).any { t -> searchResults(read(base.newBuilder().addQueryParameter("s", t).build().toString(), base), base).any { seasonMatches(it.title, query, titles) } }
            } else locate(query, resolveServers = false) != null
            if (found) null else "ما لقينا هذا العمل في لودي نت"
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { "تعذر الاتصال بلودي نت: ${e.message ?: e.javaClass.simpleName}" }
    }

    override suspend fun search(query: SourceQuery): List<WatchSource> = withContext(Dispatchers.IO) {
        if (!query.valid) return@withContext emptyList()
        listOfNotNull(locate(query, resolveServers = true))
    }

    override suspend fun find(query: SourceQuery, id: String): WatchSource? = withContext(Dispatchers.IO) {
        if (!query.valid) return@withContext null
        val post = Regex("lodynet-(\\d{1,10})").matchEntire(id)?.groupValues?.get(1) ?: return@withContext null
        val base = base()
        resolve(read(base.newBuilder().addQueryParameter("p", post).build().toString(), base), base, query, null)
    }

    override suspend fun findVariant(query: SourceQuery, id: String, variantId: String): WatchSource? = withContext(Dispatchers.IO) {
        if (!query.valid) return@withContext null
        val post = Regex("lodynet-(\\d{1,10})").matchEntire(id)?.groupValues?.get(1) ?: return@withContext null
        val base = base()
        resolve(read(base.newBuilder().addQueryParameter("p", post).build().toString(), base), base, query, variantId)
    }

    private suspend fun locate(query: SourceQuery, resolveServers: Boolean): WatchSource? {
        if (!query.valid) return null
        val base = base()
        val titles = aliases(query)
        val visited = mutableSetOf<String>()
        for (title in titles.take(2)) {
            val results = searchResults(read(base.newBuilder().addQueryParameter("s", title).build().toString(), base), base)
            if (query.type == MediaType.MOVIE) {
                for (hit in results.filter { movieMatches(it.title, query, titles) }.take(3)) {
                    if (!visited.add(hit.url)) continue
                    val doc = try { read(hit.url, base) } catch (e: CancellationException) { throw e } catch (_: Exception) { continue }
                    if (!resolveServers) return pageSource(doc, query)
                    resolve(doc, base, query, null)?.let { return it }
                }
            } else {
                for (season in results.filter { seasonMatches(it.title, query, titles) }.take(3)) {
                    if (!visited.add(season.url)) continue
                    val episode = findEpisode(season.url, base, query) ?: continue
                    if (!resolveServers) return pageSource(episode, query)
                    resolve(episode, base, query, null)?.let { return it }
                }
            }
        }
        return null
    }

    /** Season pages list their episodes newest first, a few pages deep. */
    private fun findEpisode(seasonUrl: String, base: HttpUrl, query: SourceQuery): Document? {
        var next: String? = seasonUrl
        for (page in 1..6) {
            val doc = try { read(next ?: break, base) } catch (e: CancellationException) { throw e } catch (_: Exception) { return null }
            val hit = doc.select("#AreaNewly .ItemNewly a[title][href]").firstOrNull { a ->
                a.absUrl("href").toHttpUrlOrNull()?.host == base.host && episodeNumber(a.attr("title")) == query.episode
            }
            if (hit != null) return try { read(hit.absUrl("href"), base) } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
            next = doc.select("a.next, a[rel=next], a.next.page-numbers").map { it.absUrl("href") }
                .firstOrNull { it.toHttpUrlOrNull()?.host == base.host }
                ?: doc.select("a[href*=/page/${page + 1}/]").map { it.absUrl("href") }.firstOrNull { it.toHttpUrlOrNull()?.host == base.host }
        }
        return null
    }

    /** A source with no servers yet: only proves the exact page exists (for the detail-page button). */
    private fun pageSource(doc: Document, query: SourceQuery): WatchSource? {
        val page = doc.location().toHttpUrlOrNull() ?: return null
        val post = postId(doc) ?: return null
        return WatchSource("lodynet-$post", "lodynet", "LodyNet", query, emptyList(),
            attribution = "LodyNet · ${query.originalTitle} · $page", licenceUrl = page.toString(),
            webLinks = listOf(SourceWebLink("LodyNet", page.toString())))
    }

    private suspend fun resolve(doc: Document, base: HttpUrl, query: SourceQuery, targetId: String?): WatchSource? {
        val page = doc.location().toHttpUrlOrNull()?.takeIf { it.host == base.host } ?: return null
        val post = postId(doc) ?: return null
        val html = doc.html()
        // ViD LO's address needs the page's signed token appended (the site's own player does exactly this).
        val vidloToken = Regex("\"TokenVidlo\":\"([^\"]*)\"").find(html)?.groupValues?.get(1).orEmpty()
        val wantedServer = targetId?.let { Regex("lody-(\\d+)-").find(it)?.groupValues?.get(1)?.toIntOrNull() }
        val servers = parseServers(html).filter { !it.encrypted && it.embedUrl != null && (wantedServer == null || it.id == wantedServer) }
            .mapNotNull { s ->
                val url = s.embedUrl!!.let { u -> if (u.toHttpUrlOrNull()?.host in VIDLO_HOSTS && vidloToken.startsWith("?")) u + vidloToken else u }
                s.copy(embedUrl = url).takeIf { url.toHttpUrlOrNull()?.host in EMBED_HOSTS }
            }
        val limit = Semaphore(3)
        // One list per server (in the page's order); a server whose video does not answer contributes nothing.
        val perServer = coroutineScope {
            servers.withIndex().map { (index, server) -> async {
                limit.withPermit {
                    try {
                        embeds.resolveEmbed(server.embedUrl!!, page.toString(), server.name, index.toString(), EMBED_HOSTS)
                            .mapIndexed { n, variant -> variant.copy(id = "lody-${server.id}-$n") }
                            .filter { probe.compatible(it) }
                            .flatMap { expand(it) }
                    } catch (e: CancellationException) { throw e }
                    catch (_: Exception) { emptyList() }
                }
            } }.awaitAll()
        }
        val variants = arrange(perServer).filter { targetId == null || it.id == targetId }
        // Direct playback only: a page with no playable server is "no source", never a web page offered as a video.
        if (variants.isEmpty()) return null
        return WatchSource("lodynet-$post", "lodynet", "LodyNet", query, variants,
            attribution = "LodyNet · ${query.originalTitle} · $page", licenceUrl = page.toString())
    }

    /**
     * What the stream really offers, named by quality: an HLS master with several resolutions gives «تلقائي» and one entry per
     * resolution (the player caps the adaptive stream to the chosen one); one resolution is shown alone; a file with no declared
     * quality says so instead of guessing from a title.
     */
    private fun expand(variant: SourceVariant): List<SourceVariant> {
        if (variant.transport != SourceTransport.HLS) return qualityVariants(variant, emptyList())
        val heights = try {
            val request = Request.Builder().url(variant.url).apply { variant.httpHeaders.forEach { (k, v) -> header(k, v) } }.build()
            SourceHttp.client.newCall(request).execute().use { r ->
                if (!r.isSuccessful) emptyList() else hlsHeights(r.body?.source()?.let { s -> s.request(256 * 1024L); s.buffer.clone().readUtf8() }.orEmpty())
            }
        } catch (e: CancellationException) { throw e } catch (_: Exception) { emptyList() }
        return qualityVariants(variant, heights)
    }

    private fun aliases(query: SourceQuery) = listOfNotNull(query.searchTitle, query.originalTitle)
        .filter { it.isNotBlank() }.distinctBy { SourceQuery.titleKey(it) }

    private fun base(): HttpUrl {
        val now = System.currentTimeMillis()
        cached?.takeIf { now - cachedAt < 10 * 60_000L }?.let { return it }
        // The site rotates domains (m4.llodynet.cyou → … → current): follow the redirects and keep the live host.
        for (start in listOf(START, FALLBACK)) {
            try {
                SourceHttp.client.newCall(Request.Builder().url(start).header("User-Agent", AGENT).build()).execute().use { r ->
                    if (r.isSuccessful) {
                        val live = r.request.url.newBuilder().encodedPath("/").query(null).fragment(null).build()
                        if (live.isHttps) { cached = live; cachedAt = now; return live }
                    }
                }
            } catch (e: CancellationException) { throw e } catch (_: Exception) { /* try the next entry point */ }
        }
        throw SourceException("تعذر الوصول إلى لودي نت حالياً")
    }

    private fun read(url: String, base: HttpUrl): Document {
        val parsed = url.toHttpUrlOrNull()?.takeIf { it.isHttps } ?: throw SourceException("رابط لودي نت غير متوافق")
        return SourceHttp.client.newCall(Request.Builder().url(parsed).header("User-Agent", AGENT).build()).execute().use { response ->
            if (!response.isSuccessful) throw SourceException("تعذر الوصول إلى لودي نت (${response.code})")
            val source = response.body?.source() ?: throw SourceException("صفحة لودي نت فارغة")
            if (source.request(3 * 1024 * 1024L + 1)) throw SourceException("صفحة لودي نت أكبر من الحد المسموح")
            Jsoup.parse(source.readByteArray().toString(Charsets.UTF_8), response.request.url.toString())
        }
    }

    private fun searchResults(doc: Document, base: HttpUrl): List<Hit> =
        doc.select("#AreaNewly .ItemNewly a[title][href]").mapNotNull { a ->
            val url = a.absUrl("href").toHttpUrlOrNull()?.takeIf { it.host == base.host } ?: return@mapNotNull null
            Hit(Jsoup.parse(a.attr("title")).text(), url.toString())
        }.distinctBy { it.url }

    data class Hit(val title: String, val url: String)

    companion object {
        private const val START = "https://m4.llodynet.cyou/"
        private const val FALLBACK = "https://lodynet.top/"
        private const val AGENT = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0.0.0 Safari/537.36"
        @Volatile private var cached: HttpUrl? = null
        @Volatile private var cachedAt = 0L
        private val json = Json { ignoreUnknownKeys = true }
        private val ORDINALS = listOf("الاول", "الثاني", "الثالث", "الرابع", "الخامس", "السادس", "السابع", "الثامن", "التاسع", "العاشر")
        private val LANGUAGES = setOf("hi", "ta", "te", "ml", "kn", "bn", "mr", "pa", "ur", "gu", "tr", "ko", "ja", "zh", "cn", "th", "id", "ms", "tl", "vi", "fil")
        private val COUNTRIES = setOf("IN", "PK", "BD", "LK", "NP", "TR", "KR", "JP", "CN", "TW", "HK", "TH", "ID", "MY", "PH", "VN")

        /** LodyNet carries Indian, Asian and Turkish works only: other works never ask it. */
        fun covers(originalLanguage: String?, countries: List<String>): Boolean =
            originalLanguage?.lowercase() in LANGUAGES || countries.any { it.uppercase() in COUNTRIES }

        /** Only embed hosts the shared resolver reads (same set as EgyBest). */
        val EMBED_HOSTS = setOf("uqload.vc", "uqload.net", "www.mp4upload.com", "mp4upload.com", "vidspeed.org", "vidmoly.org", "1vid.xyz", "mp4plus.org",
            "forafile.com", "smoothpre.com", "minochinos.com", "stmruby.com", "streamruby.com", "hgcloud.to", "playmogo.com", "mixdrop.top", "mixdrop.ps",
            "mixdrop.ag", "voe.sx", "www.vidlo.us", "vidlo.us")
        private val VIDLO_HOSTS = setOf("www.vidlo.us", "vidlo.us")

        data class Server(val name: String, val id: Int, val encrypted: Boolean, val embedUrl: String?)

        @Serializable
        private data class RawServer(@SerialName("Name") val name: String = "", @SerialName("Embed") val embed: String = "",
            @SerialName("Id") val id: Int = 0, @SerialName("Encrypted") val encrypted: Boolean = false)

        /** The page declares its servers as `ServersWatch: [...]` with base64 embed addresses; encrypted ones are the paid plan. */
        fun parseServers(html: String): List<Server> {
            val raw = Regex("ServersWatch:\\s*(\\[.*?\\]),\\s*ID:", RegexOption.DOT_MATCHES_ALL).find(html)?.groupValues?.get(1) ?: return emptyList()
            val list = try { json.decodeFromString(ListSerializer(RawServer.serializer()), raw) } catch (_: Exception) { return emptyList() }
            return list.map { s ->
                val url = if (s.encrypted || s.embed.isBlank()) null
                else try { String(java.util.Base64.getDecoder().decode(s.embed), Charsets.UTF_8) } catch (_: Exception) { null }
                Server(s.name, s.id, s.encrypted, url?.takeIf { it.toHttpUrlOrNull()?.isHttps == true })
            }
        }

        /** The post number the page reports about itself (used to find it again later without storing a temporary link). */
        fun postId(doc: Document): String? = Regex("PostData\\s*=\\s*\\{.*?\\bID:\\s*(\\d{1,10})", RegexOption.DOT_MATCHES_ALL)
            .find(doc.html())?.groupValues?.get(1) ?: Regex("SeoData\\.Id\\s*=\\s*(\\d{1,10})").find(doc.html())?.groupValues?.get(1)

        /** The entries one stream gives: «تلقائي» + each resolution (HLS with several), the one resolution, or an unlabeled single quality. */
        fun qualityVariants(base: SourceVariant, heights: List<Int>): List<SourceVariant> = when {
            base.transport == SourceTransport.HLS && heights.size > 1 ->
                listOf(base.copy(id = base.id + "-a", label = AUTO)) + heights.map { base.copy(id = base.id + "-h$it", label = "${it}p") }
            base.transport == SourceTransport.HLS && heights.size == 1 -> listOf(base.copy(label = "${heights[0]}p"))
            else -> listOf(base.copy(label = SINGLE))
        }

        /**
         * One list for the viewer, named by quality only (never by player / host): «تلقائي» first, then resolutions from the highest, then
         * streams with no declared quality. The same quality from another working server follows as «… · سيرفر N» (N = the server's
         * place among the working ones), so a failure can fall back to it.
         */
        fun arrange(perServer: List<List<SourceVariant>>): List<SourceVariant> {
            val working = perServer.withIndex().filter { it.value.isNotEmpty() }
            val all = working.flatMapIndexed { ordinal, (_, list) -> list.map { ordinal + 1 to it } }
            fun rank(label: String) = when (label) { AUTO -> 100_000; SINGLE -> -1; else -> label.removeSuffix("p").toIntOrNull() ?: 0 }
            val seen = HashSet<String>()
            return all.sortedWith(compareByDescending<Pair<Int, SourceVariant>> { rank(it.second.label) }.thenBy { it.first })
                .map { (n, v) -> if (seen.add(v.label)) v else v.copy(label = "${v.label} · سيرفر $n") }
        }

        const val AUTO = "تلقائي"
        const val SINGLE = "جودة واحدة"

        /** Declared resolutions of an HLS master playlist, highest first (empty for a plain media playlist). */
        fun hlsHeights(text: String): List<Int> = Regex("#EXT-X-STREAM-INF:[^\\n]*RESOLUTION=\\d+x(\\d+)").findAll(text)
            .mapNotNull { it.groupValues[1].toIntOrNull() }.distinct().sortedDescending().toList()

        private fun norm(value: String) = value.map { char -> when (char) {
            'أ', 'إ', 'آ' -> 'ا'; 'ة' -> 'ه'; 'ى' -> 'ي'; in '٠'..'٩' -> '0' + (char - '٠'); in '۰'..'۹' -> '0' + (char - '۰'); else -> char
        } }.joinToString("").trim()

        private val TAIL = Regex("\\b(مترجم|مترجمه|مدبلج|مدبلجه|عربي|اونلاين|كامل|كاملا|اون لاين)\\b")

        fun episodeNumber(raw: String): Int? = Regex("الحلقه\\s*(\\d+)").find(norm(raw))?.groupValues?.get(1)?.toIntOrNull()

        /**
         * The site writes «اسم عربي English Name» (e.g. «100 يوم من الخداع 100Days of Deception»). The work is the same when the
         * Latin words and numbers of the site's name are exactly those of one of our titles (so «Spark Plug» is not «Spark», and a
         * sequel's number counts); a title with no Latin words must equal the site's Arabic words.
         */
        fun sameWork(name: String, aliases: List<String>, year: Int?): Boolean {
            fun words(v: String) = java.text.Normalizer.normalize(norm(v), java.text.Normalizer.Form.NFKC).lowercase(java.util.Locale.ROOT)
                .replace(Regex("(?<=\\d)(?=\\p{L})|(?<=\\p{L})(?=\\d)"), " ").split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }
            val n = words(name)
            val latinName = n.filter { w -> w.all { it in 'a'..'z' || it in '0'..'9' } }.filter { year == null || it != year.toString() }.toSet()
            return aliases.any { alias ->
                val a = words(alias)
                val latin = a.filter { w -> w.all { it in 'a'..'z' || it in '0'..'9' } }.filter { year == null || it != year.toString() }.toSet()
                if (latin.any { w -> w.any { it in 'a'..'z' } }) latin.isNotEmpty() && latin == latinName
                else a.isNotEmpty() && a == n.filter { w -> w.any { it !in 'a'..'z' && it !in '0'..'9' } || year == null }.filter { it != year?.toString() }
            }
        }

        /** «فيلم Spark 2026 مترجم» ↔ the film: same name (any alias) and the same year. */
        fun movieMatches(raw: String, query: SourceQuery, aliases: List<String>): Boolean {
            val text = norm(raw).removePrefix("مشاهده ")
            if (!text.startsWith("فيلم ")) return false
            val years = Regex("\\b(?:18|19|20|21)\\d{2}\\b").findAll(text).mapNotNull { it.value.toIntOrNull() }.toList()
            if (query.year !in years) return false
            return sameWork(TAIL.replace(text.removePrefix("فيلم "), " "), aliases, query.year)
        }

        /** «مسلسل X الموسم الثاني مترجم» (a season page) ↔ the series and season; no season word means the first. */
        fun seasonMatches(raw: String, query: SourceQuery, aliases: List<String>): Boolean {
            val text = norm(raw).removePrefix("مشاهده ")
            val body = when {
                text.startsWith("مسلسل ") -> text.removePrefix("مسلسل ")
                text.startsWith("الموسم ") -> text.substringAfter("لمسلسل ", "")
                else -> return false
            }
            val seasonWord = Regex("الموسم\\s+(\\S+)").find(text)?.groupValues?.get(1)
            val season = if (seasonWord == null) 1 else seasonWord.toIntOrNull() ?: ORDINALS.indexOf(seasonWord).takeIf { it >= 0 }?.plus(1) ?: return false
            if (season != (query.season?.takeIf { it > 0 } ?: 1)) return false
            return sameWork(TAIL.replace(body.substringBefore("الموسم"), " ").replace(Regex("\\b(?:18|19|20|21)\\d{2}\\b"), " "), aliases, null)
        }
    }
}
