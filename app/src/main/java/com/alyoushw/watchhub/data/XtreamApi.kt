package com.alyoushw.watchhub.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.decodeToSequence
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

/** One of the user's Xtream Codes logins from their providers, with the name they gave it. */
@kotlinx.serialization.Serializable
data class XtreamAccount(
    val host: String,
    val username: String,
    val password: String,
    val id: String = "",
    val name: String = "",
    /** Switched off by the owner: kept (to edit or switch on again) but not used anywhere. */
    val off: Boolean = false,
) {
    /** The three login fields are filled in. */
    val hasLogin: Boolean get() = host.isNotBlank() && username.isNotBlank() && password.isNotBlank()
    /** Usable: filled in and not switched off. */
    val isComplete: Boolean get() = hasLogin && !off

    /** What to call it on buttons: the user's name for it, else the server's host. */
    val label: String get() = name.ifBlank { host.substringAfter("://").substringBefore("/") }

    companion object {
        /**
         * The same id for the same login on every device (phone, TV, web), so synced history
         * points at the right account everywhere: FNV-1a of "host|username", base 36.
         * The web app computes it the same way (store.js stableAccountId).
         */
        fun stableId(host: String, username: String): String {
            val text = XtreamApi.normalizeHost(host).lowercase() + "|" + username.trim()
            var h = 0x811C9DC5L
            for (c in text) {
                h = h xor c.code.toLong()
                h = (h * 0x01000193L) and 0xFFFFFFFFL
            }
            return "x" + h.toString(36)
        }

        /**
         * Parses one or more accounts from pasted text. It accepts, in any mix:
         *  - one line per account: "name | host | user | pass" (separators | , ; or tab);
         *  - an Xtream URL: …/get.php?username=U&password=P;
         *  - labelled fields on their own lines in any order (الاسم/الهوست/المستخدم/المرور, or
         *    name/host/user/pass), one account per block, blocks split by a blank line.
         */
        fun parseList(text: String): List<XtreamAccount> {
            val records = mutableListOf<MutableList<String>>()
            var cur = mutableListOf<String>()
            for (raw in text.lines()) {
                val line = raw.trim()
                if (line.isEmpty()) { if (cur.isNotEmpty()) { records.add(cur); cur = mutableListOf() } }
                else cur.add(line)
            }
            if (cur.isNotEmpty()) records.add(cur)
            return records.flatMap { parseRecord(it) }.distinctBy { it.id }
        }

        private fun build(name: String, host: String, user: String, pass: String): XtreamAccount? {
            val h = XtreamApi.normalizeHost(host.trim())
            val u = user.trim()
            if (h.isBlank() || u.isBlank() || pass.isBlank()) return null
            return XtreamAccount(h, u, pass.trim(), stableId(h, u), name.trim())
        }

        /** Which field a label names, so the pasted order does not matter. */
        private fun labelKey(raw: String): String? {
            val s = raw.trim().lowercase()
            return when {
                s.contains("مستخدم") || s.contains("user") -> "user"
                s.contains("مرور") || s.contains("باسورد") || s.contains("pass") -> "pass"
                s.contains("هوست") || s.contains("رابط") || s.contains("host") || s.contains("url") || s.contains("سيرفر") || s.contains("server") -> "host"
                s.contains("اسم") || s == "name" -> "name"
                else -> null
            }
        }

        // A chat app (WhatsApp/Telegram) puts a timestamp and sender before each line; drop it so the data shows through.
        private val chatPrefix = Regex("""^\s*(?:\[[^\]]*\]|\d{1,2}[/.]\d{1,2}[/.]\d{2,4},?\s+\d{1,2}:\d{2}(?:\s*[APap]\.?[Mm]\.?)?\s*[-–])\s*""")
        // A known field label (Arabic or English) found anywhere in a line, with its value after the colon.
        private val labelAny = Regex("""(?i)(username|user|password|pass|host|url|server|portal|اسم المستخدم|المستخدم|مستخدم|كلمة المرور|المرور|باسورد|الباسورد|الهوست|هوست|الرابط|رابط|السيرفر|سيرفر|الاسم)\s*[:=]\s*(\S.*)$""")
        private val urlRe = Regex("""https?://[^\s]+""", RegexOption.IGNORE_CASE)
        private val domainRe = Regex("""[A-Za-z0-9-]+(?:\.[A-Za-z0-9-]+)+(?::\d{2,5})?(?:/\S*)?""")

        private fun fieldOf(label: String): String {
            val s = label.lowercase()
            return when {
                "user" in s || "مستخدم" in s -> "user"
                "pass" in s || "مرور" in s || "باسورد" in s -> "pass"
                "host" in s || "url" in s || "server" in s || "portal" in s || "هوست" in s || "رابط" in s || "سيرفر" in s -> "host"
                else -> "name"
            }
        }

        /**
         * One pasted record (the lines of one account) -> an account, however it was copied: a full Xtream/M3U link,
         * a single "name | host | user | pass" line, labelled lines in any order, bare host/user/pass lines, and even
         * text copied straight from WhatsApp or Telegram (the "[time] sender:" before each line is ignored).
         */
        private fun parseRecord(raw: List<String>): List<XtreamAccount> {
            val lines = raw.map { it.replaceFirst(chatPrefix, "").trim() }.filter { it.isNotEmpty() }
            if (lines.isEmpty()) return emptyList()
            if (lines.size == 1) return listOfNotNull(parseOne(lines[0]))
            // A full login link on any line carries everything by itself.
            lines.forEach { l ->
                if (l.contains("://") && (l.contains("username=", true) || l.contains("get.php", true) || l.contains("player_api", true)))
                    parseOne(l)?.let { return listOf(it) }
            }
            val fields = linkedMapOf<String, String>()
            val rest = mutableListOf<String>()
            lines.forEach { line ->
                val m = labelAny.find(line)
                if (m != null) {
                    val key = fieldOf(m.groupValues[1])
                    var v = m.groupValues[2].trim()
                    if (key == "host") v = urlRe.find(v)?.value ?: domainRe.find(v)?.value ?: v
                    if (key !in fields) fields[key] = v
                } else rest += line
            }
            // Host may be a bare URL or domain on its own line (no label).
            if (fields["host"].isNullOrBlank()) {
                for (l in rest) {
                    val h = urlRe.find(l)?.value ?: domainRe.find(l)?.value
                    if (h != null) { fields["host"] = h; rest.remove(l); break }
                }
            }
            // What is left and looks like a credential (no spaces, has a digit or plain ASCII) fills the empty user/pass.
            val creds = rest.filter { it.isNotBlank() && !it.contains(' ') && !it.contains("://") && it.length in 2..64 &&
                (it.any { c -> c.isDigit() } || it.all { c -> c.code < 128 && c.isLetterOrDigit() }) }
            val need = buildList { if (fields["user"].isNullOrBlank()) add("user"); if (fields["pass"].isNullOrBlank()) add("pass") }
            need.forEachIndexed { i, k -> creds.getOrNull(i)?.let { fields[k] = it } }
            val host = fields["host"] ?: return emptyList()
            return listOfNotNull(build(fields["name"].orEmpty(), host, fields["user"].orEmpty(), fields["pass"].orEmpty()))
        }


        private fun parseOne(line: String): XtreamAccount? {
            if (line.isBlank()) return null
            // An Xtream URL carries the login in its query.
            if (line.contains("://") && line.contains("username=", ignoreCase = true)) {
                val url = line.toHttpUrlOrNull() ?: return null
                val user = url.queryParameter("username") ?: return null
                val pass = url.queryParameter("password") ?: return null
                val host = url.scheme + "://" + url.host + ":" + url.port
                return build("", host, user, pass)
            }
            val parts = line.split(Regex("[|,;\\t]")).map { it.trim() }.filter { it.isNotEmpty() }
            val hostIdx = parts.indexOfFirst { it.contains("://") || Regex("\\.[A-Za-z]{2,}").containsMatchIn(it) }
            if (hostIdx < 0 || hostIdx + 2 > parts.lastIndex) return null
            val name = parts.take(hostIdx).joinToString(" ")
            return build(name, parts[hostIdx], parts[hostIdx + 1], parts[hostIdx + 2])
        }
    }
}

/** What the provider says about the account (from player_api.php's user_info). */
data class XtreamAccountInfo(
    val status: String?,
    val expiresAt: Date?,
    val maxConnections: String?,
    val activeConnections: String?,
)

/** The three kinds of content an Xtream Codes account has. */
@kotlinx.serialization.Serializable
enum class XtreamKind(val label: String, val categoriesAction: String, val listAction: String, val pathSegment: String) {
    LIVE("مباشر", "get_live_categories", "get_live_streams", "live"),
    MOVIE("الأفلام", "get_vod_categories", "get_vod_streams", "movie"),
    SERIES("المسلسلات", "get_series_categories", "get_series", "series"),
}

data class XtreamCategory(val id: String, val name: String)

/** A channel, a film or a series in the account. */
@kotlinx.serialization.Serializable
data class XtreamItem(
    val kind: XtreamKind,
    val id: String,
    val name: String,
    val image: String?,
    val extension: String?,
    val rating: String?,
    val categoryId: String? = null,
    /** Channel number from the provider. */
    val num: Int? = null,
    /** TMDB id when the provider has it, used to match a title page to the account. */
    val tmdb: String? = null,
    val year: String? = null,
    val directUrl: String? = null,
)

/** One programme from the channel guide. */
data class XtreamProgram(val title: String, val start: Date?, val end: Date?)

@kotlinx.serialization.Serializable
data class XtreamEpisode(
    val id: String,
    val season: Int,
    val number: Int,
    val title: String,
    val extension: String?,
    val image: String?,
    /** «00:45:12» or «45 min» as the account writes it. */
    val duration: String? = null,
    val plot: String? = null,
)

@kotlinx.serialization.Serializable
data class XtreamSeries(
    val name: String,
    val plot: String?,
    val cover: String?,
    val episodes: List<XtreamEpisode>,
    // The rest of what the account knows (any of it can be missing): shown on the series page when TMDB has no page.
    val backdrop: String? = null,
    /** Out of 10. */
    val rating: Double? = null,
    val genre: String? = null,
    val year: String? = null,
    val cast: String? = null,
    val director: String? = null,
    /** YouTube video id of the trailer. */
    val trailer: String? = null,
)

data class XtreamVodInfo(
    val plot: String?, val genre: String?, val country: String?, val duration: String?, val cast: String?,
    val director: String?, val backdrop: String?, val year: String?, val rating: Double?,
)

class XtreamException(message: String) : ApiException(message)

/** One entry of an Xtream list, only the fields the app uses (values may be numbers or text). */
@kotlinx.serialization.Serializable
internal class RawItem(
    @kotlinx.serialization.SerialName("stream_id") val streamId: JsonElement? = null,
    @kotlinx.serialization.SerialName("series_id") val seriesId: JsonElement? = null,
    val name: JsonElement? = null,
    val title: JsonElement? = null,
    val cover: JsonElement? = null,
    @kotlinx.serialization.SerialName("stream_icon") val streamIcon: JsonElement? = null,
    @kotlinx.serialization.SerialName("container_extension") val containerExtension: JsonElement? = null,
    val rating: JsonElement? = null,
    @kotlinx.serialization.SerialName("category_id") val categoryId: JsonElement? = null,
    val num: JsonElement? = null,
    val tmdb: JsonElement? = null,
    @kotlinx.serialization.SerialName("tmdb_id") val tmdbId: JsonElement? = null,
    @kotlinx.serialization.SerialName("direct_source") val directSource: JsonElement? = null,
    val year: JsonElement? = null,
    val releaseDate: JsonElement? = null,
    @kotlinx.serialization.SerialName("release_date") val releaseDate2: JsonElement? = null,
)

/** Minimal client for the Xtream Codes player API: checks the login and lists the account's content. */
class XtreamApi(private val settings: SettingsStore) {
    // Shares Net's pool, which is dropped when the phone changes network.
    private val client = Net.streams.newBuilder()
        .callTimeout(60, TimeUnit.SECONDS)
        .build()

    private val json = Json { ignoreUnknownKeys = true }

    /** The account shown on the channels / films / series screens. */
    private val active: XtreamAccount get() = settings.xtream.value

    /** Logs in with [account] and returns the account details, or throws [XtreamException]. */
    suspend fun check(account: XtreamAccount): XtreamAccountInfo {
        val root = call(account, action = null) as? JsonObject ?: throw notXtream()
        val user = root["user_info"] as? JsonObject ?: throw notXtream()
        if (user.text("auth") != "1") throw XtreamException("اسم المستخدم أو كلمة المرور غلط")
        return XtreamAccountInfo(
            status = user.text("status"),
            expiresAt = user.text("exp_date")?.toLongOrNull()?.let { Date(it * 1000) },
            maxConnections = user.text("max_connections"),
            activeConnections = user.text("active_cons"),
        )
    }

    suspend fun categories(kind: XtreamKind, account: XtreamAccount = active): List<XtreamCategory> =
        (call(account, kind.categoriesAction) as? JsonArray).orEmpty()
            .mapNotNull { it as? JsonObject }
            .mapNotNull { c ->
                val id = c.text("category_id") ?: return@mapNotNull null
                XtreamCategory(id, c.text("category_name") ?: id)
            }
            .distinctBy { it.id }

    private val countsMemo = java.util.concurrent.ConcurrentHashMap<String, Triple<Int, Int, Int>>()

    /** How many channels, films and series an account has (asked once, then kept). */
    private fun countsFile(account: XtreamAccount): java.io.File? =
        diskDir?.let { java.io.File(it, "c-" + Integer.toHexString("${account.host}|${account.username}".hashCode()) + ".txt") }

    /** The numbers counted before (kept in a tiny file); never touches the network or loads a list. */
    fun cachedCounts(account: XtreamAccount): Triple<Int, Int, Int>? {
        val k = "${account.host}|${account.username}"
        countsMemo[k]?.let { return it }
        val p = runCatching { countsFile(account)?.takeIf { it.exists() }?.readText()?.split(",")?.map { it.trim().toInt() } }.getOrNull()
        return p?.takeIf { it.size == 3 }?.let { Triple(it[0], it[1], it[2]) }?.also { countsMemo[k] = it }
    }

    /** Counting needs every list of the account (tens of thousands of items), so it is only done when asked. */
    suspend fun counts(account: XtreamAccount): Triple<Int, Int, Int> {
        val k = "${account.host}|${account.username}"
        countsMemo[k]?.let { return it }
        // A failed or empty read is -1 (not 0) and is never kept, so one slow answer from the server
        // does not show «0» until the app restarts; it is simply asked again next time.
        suspend fun n(kind: XtreamKind) = runCatching { all(kind, account).size }.getOrDefault(-1).takeIf { it > 0 } ?: -1
        val t = Triple(n(XtreamKind.LIVE), n(XtreamKind.MOVIE), n(XtreamKind.SERIES))
        if (t.first > 0 && t.second > 0 && t.third > 0) {
            countsMemo[k] = t
            runCatching { countsFile(account)?.writeText("${t.first},${t.second},${t.third}") }
        }
        return t
    }

    private val categoryNamesMemo = java.util.concurrent.ConcurrentHashMap<String, Map<String, String>>()

    /** Category id → name, asked once per account and kind while the app runs. */
    suspend fun categoryNames(kind: XtreamKind, account: XtreamAccount = active): Map<String, String> {
        val k = "${account.host}|${account.username}|$kind"
        categoryNamesMemo[k]?.let { return it }
        return categories(kind, account).associate { it.id to it.name }.also { if (it.isNotEmpty()) categoryNamesMemo[k] = it }
    }

    suspend fun items(kind: XtreamKind, categoryId: String?, account: XtreamAccount = active): List<XtreamItem> {
        val params = categoryId?.let { mapOf("category_id" to it) }.orEmpty()
        val rows: List<RawItem> =
            streamList(account, kind.listAction, params)
        return rows.mapNotNull { o ->
            val id = (if (kind == XtreamKind.SERIES) o.seriesId.str() else o.streamId.str()) ?: return@mapNotNull null
            XtreamItem(
                kind = kind,
                id = id,
                name = o.name.str() ?: o.title.str() ?: id,
                image = (if (kind == XtreamKind.SERIES) o.cover.str() else o.streamIcon.str())?.takeIf { it.startsWith("http") },
                extension = o.containerExtension.str(),
                rating = o.rating.str()?.takeIf { it != "0" && it != "0.0" },
                categoryId = o.categoryId.str(),
                num = o.num.str()?.toIntOrNull(),
                tmdb = (o.tmdb.str() ?: o.tmdbId.str())?.takeIf { it != "0" },
                directUrl = o.directSource.str(),
                year = o.year.str()?.take(4)
                    ?: (o.releaseDate.str() ?: o.releaseDate2.str())?.take(4)?.takeIf { it.length == 4 },
            )
        }.distinctBy { it.id }
    }

    /**
     * A channel / film / series list read straight from the network one entry at a time: no copy of
     * the whole reply as text or as a JSON tree (tens of thousands of entries ran TVs out of memory).
     */
    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    private suspend fun streamList(account: XtreamAccount, action: String, params: Map<String, String>): List<RawItem> =
        withContext(Dispatchers.IO) {
            if (!account.isComplete) throw XtreamException("أضف حساب Xtream Codes من الإعدادات أول")
            try {
                client.newCall(Request.Builder().url(urlFor(account, action, params)).build()).execute().use { response ->
                    if (response.code == 401 || response.code == 403) throw XtreamException("اسم المستخدم أو كلمة المرور غلط")
                    if (!response.isSuccessful) throw XtreamException("السيرفر رد بخطأ (${response.code})")
                    val input = java.io.BufferedInputStream(response.body?.byteStream() ?: return@use emptyList(), 64 * 1024)
                    // Some servers answer an empty list with {} or nothing.
                    input.mark(256)
                    var first = input.read()
                    while (first != -1 && first.toChar().isWhitespace()) first = input.read()
                    input.reset()
                    if (first != '['.code) return@use emptyList()
                    json.decodeToSequence(input, RawItem.serializer(), kotlinx.serialization.json.DecodeSequenceMode.ARRAY_WRAPPED).toList()
                }
            } catch (e: XtreamException) {
                throw e
            } catch (e: IOException) {
                throw XtreamException("ما قدرنا نوصل للسيرفر، تأكد من الهوست والإنترنت")
            } catch (e: kotlinx.serialization.SerializationException) {
                throw notXtream()
            }
        }

    private val cache = mutableMapOf<String, List<XtreamItem>>()
    private val cacheLock = Mutex()

    private val keyLocks = mutableMapOf<String, Mutex>()

    /**
     * True only on weak devices (old TV boxes with a small app heap). Set once at startup. On these,
     * the in-memory list cache is capped so several huge lists never pile up and crash the app; the
     * rest stay on disk and reload instantly. Phones and fast TVs leave this false and cache everything.
     */
    @Volatile var lowRam: Boolean = false
    private val lowRamCacheCap = 3 // one account's live + films + series
    // Phones too: only the lists used last stay in memory (several big accounts filled the app's memory and crashed it);
    // the rest reload from the phone's disk in a moment.
    private val phoneCacheCap = 8
    private val phoneIndexCap = 8

    init { MemoryTrim.register { releaseMemory() } }

    /** The account's items whose name has every word of [query] (for the search's «من اشتراكاتي»), from the saved lists. */
    suspend fun searchLocal(kind: XtreamKind, query: String, account: XtreamAccount, limit: Int = 30): List<XtreamItem> {
        val q = normalizeTitle(query)
        val words = (titleWords(coreTitle(q)).ifEmpty { titleWords(q) } + titleWords(arabicTitle(query))).distinct()
        if (words.isEmpty() || words.sumOf { it.length } < 2) return emptyList()
        val list = all(kind, account)
        return withContext(Dispatchers.Default) {
            // Worked out per search, not kept: a copy of every name for every account weighed too much.
            val ar = titleWords(arabicTitle(query)).toSet()
            val main = titleWords(coreTitle(q)).ifEmpty { titleWords(q) }.toSet()
            val out = ArrayList<XtreamItem>()
            for (item in list) {
                val key = normalizeTitle(item.name) + " " + arabicTitle(item.name)
                if (main.all { key.contains(it) } || (ar.isNotEmpty() && ar.all { key.contains(it) })) {
                    out += item
                    if (out.size >= limit) break
                }
            }
            out
        }
    }

    /** Caches [list] under [key]; on weak devices keeps only the few most-recently loaded lists in memory. */
    private fun putCache(key: String, list: List<XtreamItem>) {
        cache.remove(key)
        cache[key] = list
        run {
            val cap = if (lowRam) lowRamCacheCap else phoneCacheCap
            while (cache.size > cap) {
                val oldest = cache.keys.firstOrNull() ?: break
                if (oldest == key) break
                cache.remove(oldest)
            }
        }
    }

    /**
     * Drops the big in-memory caches when the device is low on memory (weak TV boxes). The lists stay
     * on disk and reload when next needed, so this never loses data — it only trades a little speed for
     * staying alive. The small counts/category memos are kept (they are tiny and save re-fetching).
     */
    fun releaseMemory() {
        refreshScope.launch {
            cacheLock.withLock { cache.clear() }
            matchLock.withLock { matchIndexes.clear() }
        }
    }

    /**
     * Every item of [kind] in the account, loaded once per login and kept in memory. One lock per
     * account, so several accounts load side by side instead of one after another.
     */
    suspend fun all(kind: XtreamKind, account: XtreamAccount = active): List<XtreamItem> {
        val key = "${account.host}|${account.username}|$kind"
        val lock = cacheLock.withLock {
            cache[key]?.let { return it }
            keyLocks.getOrPut(key) { Mutex() }
        }
        return lock.withLock {
            cacheLock.withLock { cache[key] }?.let { return it }
            // Saved copy from the last run: served at once (so search and lists open instantly), and
            // refreshed quietly in the background once it is a few hours old.
            val saved = gated { withContext(Dispatchers.IO) { readDisk(key) } }
            if (saved != null) {
                cacheLock.withLock { putCache(key, saved.first) }
                if (System.currentTimeMillis() - saved.second > DISK_FRESH_MS && refreshing.add(key)) {
                    refreshScope.launch {
                        try {
                            val fresh = gated { items(kind, null, account) }
                            if (fresh == saved.first) {
                                // The account's list did not change: the saved list and its finder stay as they are (only marked checked).
                                val now = System.currentTimeMillis()
                                diskFile(key)?.setLastModified(now); finderFile(key)?.takeIf { it.exists() }?.setLastModified(now)
                            } else if (fresh.isNotEmpty()) {
                                listChanged(account, kind, saved.first, fresh)
                                cacheLock.withLock { putCache(key, fresh) }; writeDisk(key, fresh)
                            }
                        } catch (_: Exception) { /* keep the saved copy */ } finally { refreshing.remove(key) }
                    }
                }
                return saved.first
            }
            val list = gated { withContext(Dispatchers.IO) { items(kind, null, account) } }
            if (list.isNotEmpty()) { cacheLock.withLock { putCache(key, list) }; withContext(Dispatchers.IO) { writeDisk(key, list) } }
            list
        }
    }

    /**
     * On weak devices, only one account's full list is built/parsed at a time. Signing in restores
     * several IPTV accounts and the home page then asks for them all at once; letting them all load
     * together spiked memory and crashed small-heap TV boxes. Capable devices skip the gate and keep
     * loading in parallel, so they stay fast.
     */
    private val heavyLoad = Semaphore(1)
    private suspend fun <T> gated(block: suspend () -> T): T =
        if (lowRam) heavyLoad.withPermit { block() } else block()

    /** Folder for the saved lists (set once at start); null in tests, which then skip the disk. */
    @Volatile var diskDir: java.io.File? = null
    private val refreshScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.IO)
    private val refreshing = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private val listSerializer = kotlinx.serialization.builtins.ListSerializer(XtreamItem.serializer())

    private fun diskFile(key: String): java.io.File? = diskDir?.let { java.io.File(it, "x-" + Integer.toHexString(key.hashCode()) + ".json.gz") }

    private fun readDisk(key: String): Pair<List<XtreamItem>, Long>? {
        val f = diskFile(key)?.takeIf { it.exists() } ?: return null
        return runCatching {
            val list = java.util.zip.GZIPInputStream(f.inputStream().buffered(64 * 1024)).use { json.decodeFromString(listSerializer, it.readBytes().decodeToString()) }
            if (list.isEmpty()) null else list to f.lastModified()
        }.getOrNull()
    }

    private fun writeDisk(key: String, list: List<XtreamItem>) {
        val f = diskFile(key) ?: return
        runCatching {
            f.parentFile?.mkdirs()
            val tmp = java.io.File(f.parentFile, f.name + ".tmp")
            java.util.zip.GZIPOutputStream(tmp.outputStream().buffered(64 * 1024)).use { it.write(json.encodeToString(listSerializer, list).encodeToByteArray()) }
            if (!tmp.renameTo(f)) tmp.delete()
        }
    }

    /** Now and next on a channel (titles come base64-encoded). */
    suspend fun shortEpg(streamId: String, account: XtreamAccount = active): List<XtreamProgram> {
        val root = call(account, "get_short_epg", mapOf("stream_id" to streamId, "limit" to "2")) as? JsonObject
            ?: return emptyList()
        return (root["epg_listings"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.mapNotNull { p ->
            val raw = p.text("title") ?: return@mapNotNull null
            XtreamProgram(
                title = decodeBase64(raw),
                start = p.text("start_timestamp")?.toLongOrNull()?.let { Date(it * 1000) },
                end = (p.text("stop_timestamp") ?: p.text("end_timestamp"))?.toLongOrNull()?.let { Date(it * 1000) },
            )
        }
    }

    /**
     * Finds a film or series from a title page in the account: by TMDB id when the provider
     * lists it, otherwise by name (Arabic or English), preferring the same year.
     */
    suspend fun findMatch(
        kind: XtreamKind,
        tmdbId: Int,
        titles: List<String>,
        year: String?,
        account: XtreamAccount = active,
    ): XtreamItem? = findMatches(kind, tmdbId, titles, year, account).firstOrNull()

    /** Preserve every matching provider entry so the viewer can choose its version/category. */
    suspend fun findMatches(
        kind: XtreamKind,
        tmdbId: Int,
        titles: List<String>,
        year: String?,
        account: XtreamAccount = active,
    ): List<XtreamItem> {
        val wanted = titles.map { normalizeTitle(it) }.filter { it.length >= 2 }.toSet()
        val id = tmdbId.toString()
        // Exact name; else the Arabic part of bilingual names; else the name without «مسلسل», «الموسم …».
        val arabic = titles.map(::arabicTitle).filter { it.length >= 3 }.toSet()
        val core = (wanted + arabic).map(::coreTitle).filter { it.length >= 3 }.toSet()
        // TVs: the saved finder (names cleaned once) instead of cleaning every name of the list again.
        val index = (if (lowRam) finderIndex(kind, account, id, wanted, arabic, core)
            ?: run { ensureFinder(kind, account); finderIndex(kind, account, id, wanted, arabic, core) } else null)
            ?: matchIndex(kind, account)
        // Series: every version together (Arabic shows often come as one entry per season: «بطن وظهر», «بطن وظهر 3»).
        val loose = if (kind == XtreamKind.SERIES)
            (wanted.flatMap { index.byName[it].orEmpty() } + arabic.flatMap { index.byArabic[it].orEmpty() } + core.flatMap { index.byCore[it].orEmpty() })
                .distinctBy { it.id }
        else wanted.flatMap { index.byName[it].orEmpty() }.ifEmpty { arabic.flatMap { index.byArabic[it].orEmpty() } }
            .ifEmpty { core.flatMap { index.byCore[it].orEmpty() } }
        // Nothing by the whole name: an entry whose every word is in one of the names and makes more than half of it
        // («انمي الصيدلانية» in «يوميات الصيدلانية»; never «Diaries» alone). Only names long enough to mean something.
        val found = loose.ifEmpty {
            val wantedWords = (wanted + arabic + core).map(::titleWords).filter { it.isNotEmpty() }
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                index.coreWords().filter { (_, w) -> wantedWords.any { it.containsAll(w) && w.sumOf { x -> x.length } * 2 > it.sumOf { x -> x.length } } }.flatMap { index.byCore[it.first].orEmpty() }.distinctBy { it.id }.toList()
            }
        }
        // A year one off is the same show (a series shown late in December, a site's date); a different TMDB id is
        // trusted only when nothing else matches and the year is the same (IPTV lists often carry a wrong id).
        fun near(y: String?) = year == null || y == null || y == year ||
            (y.toIntOrNull() != null && year.toIntOrNull() != null && kotlin.math.abs(y.toInt() - year.toInt()) <= 1)
        // A series' later season is listed with its own (later) year: the year only decides for films.
        val named = found.filter { (it.tmdb.isNullOrBlank() || it.tmdb == id) && (kind == XtreamKind.SERIES || near(it.year)) }
            .ifEmpty { if (index.byTmdb[id].isNullOrEmpty()) found.filter { year != null && it.year == year } else emptyList() }
        return (index.byTmdb[id].orEmpty() + named).distinctBy { it.id }
            .sortedWith(compareBy<XtreamItem> { if (it.tmdb == id) 0 else 1 }
                .thenBy { if (year != null && (it.year == year || it.name.contains(year))) 0 else 1 }
                .thenBy { it.name.lowercase(Locale.ROOT) }.thenBy { it.id })
    }

    /** An account's films or series by TMDB id and by cleaned-up name. */
    private class MatchIndex(val byTmdb: Map<String, List<XtreamItem>>, val byName: Map<String, List<XtreamItem>>,
        val byArabic: Map<String, List<XtreamItem>>, val byCore: Map<String, List<XtreamItem>>) {
        /** Each name's meaningful words, for the word-by-word fallback (only names with enough letters). */
        /** Worked out when needed, not kept (a word set for every name of every account weighed too much). */
        fun coreWords(): Sequence<Pair<String, Set<String>>> =
            byCore.keys.asSequence().mapNotNull { k -> titleWords(k).takeIf { w -> w.sumOf { it.length } >= 6 && w.any { it.length >= 4 } }?.let { k to it } }
    }

    private val matchIndexes = LinkedHashMap<String, MatchIndex>()
    private val matchLock = Mutex()

    /**
     * Built once per account and kind, off the main thread: cleaning tens of thousands of names
     * for every lookup froze TVs.
     */
    private suspend fun matchIndex(kind: XtreamKind, account: XtreamAccount): MatchIndex {
        val key = "${account.host}|${account.username}|$kind"
        matchLock.withLock { matchIndexes[key]?.let { return it } }
        val list = all(kind, account)
        val index = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            MatchIndex(
                list.filter { !it.tmdb.isNullOrBlank() }.groupBy { it.tmdb!! },
                list.groupBy { normalizeTitle(it.name) },
                list.groupBy { arabicTitle(it.name) }.filterKeys { it.length >= 3 },
                list.flatMap { i -> listOf(coreTitle(normalizeTitle(i.name)), coreTitle(arabicTitle(i.name))).filter { it.length >= 3 }.distinct().map { it to i } }
                    .groupBy({ it.first }, { it.second }),
            )
        }
        matchLock.withLock {
            matchIndexes.remove(key)
            matchIndexes[key] = index
            val cap = if (lowRam) 2 else phoneIndexCap
            while (matchIndexes.size > cap) matchIndexes.remove(matchIndexes.keys.first())
        }
        return index
    }

    /** The finder's layout version is in its name: a later layout makes new files and never misreads old ones. */
    /** Told when an account's films or series list was downloaded again and changed (the bells use it). */
    @Volatile var onListChanged: ((account: XtreamAccount, kind: XtreamKind, added: List<XtreamItem>) -> Unit)? = null

    private fun listChanged(account: XtreamAccount, kind: XtreamKind, old: List<XtreamItem>, fresh: List<XtreamItem>) {
        if (kind == XtreamKind.LIVE) return
        val hook = onListChanged ?: return
        val had = old.mapTo(HashSet(old.size)) { it.id }
        val added = fresh.filter { it.id !in had }
        if (added.isNotEmpty()) runCatching { hook(account, kind, added) }
    }

    /**
     * The background check of the bells: the account's list is downloaded again if the saved one is older than [olderThan]
     * (the same refresh the app does while used). A failed download changes nothing.
     */
    suspend fun refreshList(kind: XtreamKind, account: XtreamAccount, olderThan: Long) {
        val key = "${account.host}|${account.username}|$kind"
        val file = diskFile(key)
        if (file != null && file.exists() && System.currentTimeMillis() - file.lastModified() in 0 until olderThan) return
        if (!refreshing.add(key)) return
        try {
            val saved = gated { withContext(Dispatchers.IO) { readDisk(key) } }
            val fresh = gated { items(kind, null, account) }
            if (fresh.isEmpty()) return
            if (saved != null && fresh == saved.first) {
                val now = System.currentTimeMillis()
                file?.setLastModified(now); finderFile(key)?.takeIf { it.exists() }?.setLastModified(now)
                return
            }
            if (saved != null) listChanged(account, kind, saved.first, fresh)
            cacheLock.withLock { putCache(key, fresh) }
            withContext(Dispatchers.IO) { writeDisk(key, fresh) }
        } finally { refreshing.remove(key) }
    }

    /**
     * «حدّث القنوات»: the account's channels, films and series downloaded again now, one after another (many servers
     * refuse two at once). A list that fails keeps its saved copy. True when at least one list came.
     */
    suspend fun reloadAll(account: XtreamAccount): Boolean {
        var ok = false
        for (kind in XtreamKind.entries) {
            try { refreshList(kind, account, 0L); ok = true }
            catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (_: Exception) { /* this list keeps its saved copy */ }
        }
        return ok
    }

    /** A series' episodes read from the server now (for the bells), and saved like [series] does. */
    suspend fun seriesNow(seriesId: String, account: XtreamAccount): XtreamSeries {
        val key = "${account.host}|${account.username}|s|$seriesId"
        return fetchSeries(seriesId, account).also { fresh -> if (fresh.episodes.isNotEmpty()) { remember(key, fresh, System.currentTimeMillis()); saveSeries(key, fresh) } }
    }

    private fun finderFile(key: String): java.io.File? = diskDir?.let { java.io.File(it, "f${XtreamFinder.VERSION}-" + Integer.toHexString(key.hashCode()) + ".txt.gz") }

    private fun writeFinder(file: java.io.File, list: List<XtreamItem>) = XtreamFinder.write(file, list,
        { json.encodeToString(XtreamItem.serializer(), it) }, { XtreamFinder.keysOf(it, ::normalizeTitle, ::arabicTitle, ::coreTitle) })

    private val finderLocks = java.util.concurrent.ConcurrentHashMap<String, Mutex>()

    /**
     * TVs: makes the account's saved finder when it is missing or older than the saved list (one pass over the names,
     * nothing kept in memory). Runs once at a time per list; a second caller waits and then finds it ready.
     */
    suspend fun ensureFinder(kind: XtreamKind, account: XtreamAccount) {
        val key = "${account.host}|${account.username}|$kind"
        val ff = finderFile(key) ?: return
        finderLocks.getOrPut(key) { Mutex() }.withLock {
            if (ff.exists() && XtreamFinder.fresh(ff, diskFile(key))) return
            val list = all(kind, account)
            if (list.isEmpty()) return
            withContext(Dispatchers.Default) { writeFinder(ff, list) }
        }
    }

    /**
     * Only the items that can match, from the saved finder, as a small index; null when there is no finder yet.
     * An older finder (the list was refreshed since) is still used at once and remade quietly in the background.
     */
    private suspend fun finderIndex(kind: XtreamKind, account: XtreamAccount, id: String, wanted: Set<String>, arabic: Set<String>, core: Set<String>): MatchIndex? {
        val key = "${account.host}|${account.username}|$kind"
        matchLock.withLock { matchIndexes[key]?.let { return it } }
        val ff = finderFile(key)?.takeIf { it.exists() } ?: return null
        if (!XtreamFinder.fresh(ff, diskFile(key)) && refreshing.add("finder|$key")) refreshScope.launch {
            try { ensureFinder(kind, account) } catch (_: Exception) {} finally { refreshing.remove("finder|$key") }
        }
        val wantedWords = (wanted + arabic + core).map(::titleWords).filter { it.isNotEmpty() }
        val rows = withContext(Dispatchers.IO) {
            XtreamFinder.scan(ff, id, wanted, arabic, core, wantedWords, ::titleWords) { line ->
                runCatching { json.decodeFromString(XtreamItem.serializer(), line) }.getOrNull()
            }
        } ?: run { ff.delete(); return null } // damaged (e.g. cut off): removed, so it is made again
        return MatchIndex(
            rows.filter { it.second.tmdb.isNotBlank() }.groupBy({ it.second.tmdb }, { it.first }),
            rows.groupBy({ it.second.name }, { it.first }),
            rows.filter { it.second.arabic.length >= 3 }.groupBy({ it.second.arabic }, { it.first }),
            rows.flatMap { r -> r.second.cores.map { it to r.first } }.groupBy({ it.first }, { it.second }),
        )
    }

    /**
     * A series' seasons and episodes, ready at once: kept in memory and on the phone from the last time, and refreshed
     * quietly when older than half an hour (new episodes). Only the first time ever waits for the server.
     */
    suspend fun series(seriesId: String, account: XtreamAccount = active): XtreamSeries {
        val key = "${account.host}|${account.username}|s|$seriesId"
        synchronized(seriesCache) { seriesCache[key] }?.let { (s, at) ->
            if (System.currentTimeMillis() - at > SERIES_FRESH_MS) refreshSeries(key, seriesId, account)
            return s
        }
        val saved = withContext(Dispatchers.IO) { readSeries(key) }
        if (saved != null) {
            remember(key, saved.first, saved.second)
            if (System.currentTimeMillis() - saved.second > SERIES_FRESH_MS) refreshSeries(key, seriesId, account)
            return saved.first
        }
        return fetchSeries(seriesId, account).also { fresh -> remember(key, fresh, System.currentTimeMillis()); saveSeries(key, fresh) }
    }

    private val seriesCache = object : LinkedHashMap<String, Pair<XtreamSeries, Long>>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Pair<XtreamSeries, Long>>?) = size > 60
    }
    private fun remember(key: String, s: XtreamSeries, at: Long) { synchronized(seriesCache) { seriesCache[key] = s to at } }
    private fun refreshSeries(key: String, seriesId: String, account: XtreamAccount) {
        if (!refreshing.add(key)) return
        refreshScope.launch {
            try {
                val fresh = fetchSeries(seriesId, account)
                if (fresh.episodes.isNotEmpty()) { remember(key, fresh, System.currentTimeMillis()); saveSeries(key, fresh) }
            } catch (_: Exception) { /* keep the saved copy */ } finally { refreshing.remove(key) }
        }
    }
    private fun seriesFile(key: String) = diskDir?.let { java.io.File(it, "s-" + Integer.toHexString(key.hashCode()) + ".json.gz") }
    private fun readSeries(key: String): Pair<XtreamSeries, Long>? {
        val f = seriesFile(key)?.takeIf { it.exists() } ?: return null
        return runCatching {
            java.util.zip.GZIPInputStream(f.inputStream().buffered()).use { json.decodeFromString(XtreamSeries.serializer(), it.readBytes().decodeToString()) }
                .takeIf { it.episodes.isNotEmpty() }?.let { it to f.lastModified() }
        }.getOrNull()
    }
    private suspend fun saveSeries(key: String, s: XtreamSeries) = withContext(Dispatchers.IO) {
        if (s.episodes.isEmpty()) return@withContext
        val f = seriesFile(key) ?: return@withContext
        runCatching {
            f.parentFile?.mkdirs()
            val tmp = java.io.File(f.parentFile, f.name + ".tmp")
            java.util.zip.GZIPOutputStream(tmp.outputStream().buffered()).use { it.write(json.encodeToString(XtreamSeries.serializer(), s).encodeToByteArray()) }
            if (!tmp.renameTo(f)) tmp.delete()
        }
    }

    /**
     * Gets everything ready in the background (like apps that have it all prepared): each account's films and series
     * lists and their name/TMDB index, then the seasons and episodes of the series I am watching. Opening a page and
     * pressing play then needs no waiting for the server.
     */
    suspend fun warm(accounts: List<XtreamAccount>, watching: List<Pair<XtreamAccount, String>>) {
        for (a in accounts) for (k in listOf(XtreamKind.SERIES, XtreamKind.MOVIE)) {
            try { if (lowRam) ensureFinder(k, a) else matchIndex(k, a) } catch (c: kotlinx.coroutines.CancellationException) { throw c } catch (_: Exception) {}
        }
        for ((a, id) in watching) {
            try { series(id, a) } catch (c: kotlinx.coroutines.CancellationException) { throw c } catch (_: Exception) {}
        }
    }

    private suspend fun fetchSeries(seriesId: String, account: XtreamAccount): XtreamSeries {
        val root = call(account, "get_series_info", mapOf("series_id" to seriesId)) as? JsonObject ?: throw notXtream()
        val info = root["info"] as? JsonObject
        // Episodes come as {"1": [...], "2": [...]} on most servers, a plain list on some.
        val groups: List<JsonElement> = when (val e = root["episodes"]) {
            // Some send each season as {"1": {...}, "2": {...}} instead of a list.
            is JsonObject -> e.values.flatMap { s ->
                when (s) {
                    is JsonArray -> s
                    is JsonObject -> if (s["id"] != null) listOf(s) else s.values.toList()
                    else -> emptyList()
                }
            }
            is JsonArray -> e.flatMap { (it as? JsonArray) ?: listOf(it) }
            else -> emptyList()
        }
        val episodes = groups.mapNotNull { it as? JsonObject }.mapNotNull { ep ->
            val id = ep.text("id") ?: return@mapNotNull null
            val number = ep.text("episode_num")?.toIntOrNull() ?: 0
            XtreamEpisode(
                id = id,
                season = ep.text("season")?.toIntOrNull() ?: 1,
                number = number,
                title = ep.text("title") ?: "الحلقة $number",
                extension = ep.text("container_extension"),
                image = (ep["info"] as? JsonObject)?.text("movie_image")?.takeIf { it.startsWith("http") },
                duration = (ep["info"] as? JsonObject)?.text("duration")?.takeIf { it != "00:00:00" },
                plot = (ep["info"] as? JsonObject)?.text("plot"),
            )
        }.distinctBy { it.id }.sortedWith(compareBy({ it.season }, { it.number }))
        return XtreamSeries(
            name = info?.text("name").orEmpty(),
            plot = info?.text("plot"),
            cover = info?.text("cover")?.takeIf { it.startsWith("http") },
            episodes = episodes,
            backdrop = when (val b = info?.get("backdrop_path")) {
                is JsonArray -> b.firstNotNullOfOrNull { it.str() }
                else -> b.str()
            }?.takeIf { it.startsWith("http") },
            rating = (info?.text("rating")?.toDoubleOrNull() ?: info?.text("rating_5based")?.toDoubleOrNull()?.times(2))
                ?.takeIf { it > 0 && it <= 10 },
            genre = info?.text("genre"),
            year = (info?.text("releaseDate") ?: info?.text("release_date") ?: info?.text("year"))
                ?.let { Regex("(19|20)\\d{2}").find(it)?.value },
            cast = info?.text("cast"),
            director = info?.text("director"),
            trailer = info?.text("youtube_trailer")?.takeIf { Regex("[A-Za-z0-9_-]{11}").matches(it) },
        )
    }

    /** Links to try in order for a channel or a film (live: HLS first, then MPEG-TS). */
    fun playUrls(item: XtreamItem, account: XtreamAccount = active): List<String> = when (item.kind) {
        // Weak devices (every TV) keep the lighter .m3u8 first; the audio menu can still replay from .ts. The direct .ts link first: it shows every audio and subtitle track the channel carries (.m3u8 shows one audio of each kind); .m3u8 if it fails.
        XtreamKind.LIVE -> listOf(streamUrl(account, "live", "${item.id}.ts"), streamUrl(account, "live", "${item.id}.m3u8")).let { if (lowRam) it.reversed() else it }
        XtreamKind.MOVIE -> listOf(streamUrl(account, "movie", "${item.id}.${item.extension ?: "mp4"}"))
        XtreamKind.SERIES -> emptyList()
    }

    /** Links for something from the watch history, from the account it was watched on. */
    fun playUrls(entry: WatchEntry): List<String> {
        val a = settings.xtreamAccount(entry.accountId) ?: active
        return when (entry.kind) {
            WatchEntry.LIVE -> listOf(streamUrl(a, "live", "${entry.itemId}.ts"), streamUrl(a, "live", "${entry.itemId}.m3u8")).let { if (lowRam) it.reversed() else it }
            WatchEntry.MOVIE -> listOf(streamUrl(a, "movie", "${entry.itemId}.${entry.ext ?: "mp4"}"))
            else -> listOf(streamUrl(a, "series", "${entry.itemId}.${entry.ext ?: "mp4"}"))
        }
    }

    fun playUrls(episode: XtreamEpisode, account: XtreamAccount = active): List<String> =
        listOf(streamUrl(account, "series", "${episode.id}.${episode.extension ?: "mp4"}"))

    private val zoneMemo = java.util.concurrent.ConcurrentHashMap<String, java.util.TimeZone>()

    /** The provider's own clock zone (its archive is named by its local time); the device's when it does not say. */
    suspend fun serverZone(a: XtreamAccount): java.util.TimeZone {
        val k = "${a.host}|${a.username}"
        zoneMemo[k]?.let { return it }
        val id = try {
            ((call(a, action = null) as? JsonObject)?.get("server_info") as? JsonObject)?.text("timezone")
        } catch (c: kotlinx.coroutines.CancellationException) { throw c } catch (_: Exception) { null }
        val zone = id?.takeIf { it.isNotBlank() }?.let { java.util.TimeZone.getTimeZone(it) } ?: java.util.TimeZone.getDefault()
        return zone.also { zoneMemo[k] = it }
    }

    /** A live channel [minutesBack] minutes ago, from the provider's archive (catch-up); null if it is not an IPTV channel. */
    fun timeshiftUrl(entry: WatchEntry, minutesBack: Int, zone: java.util.TimeZone, now: Long = System.currentTimeMillis()): String? {
        if (!entry.isLive || minutesBack <= 0) return null
        val a = settings.xtreamAccount(entry.accountId) ?: return null
        val (duration, start) = timeshiftParts(now, minutesBack, zone)
        return baseUrl(a).newBuilder().addPathSegment("timeshift").addPathSegment(a.username).addPathSegment(a.password)
            .addPathSegment(duration).addPathSegment(start).addPathSegment("${entry.itemId}.ts").build().toString()
    }

    private fun streamUrl(a: XtreamAccount, type: String, file: String): String {
        return baseUrl(a).newBuilder()
            .addPathSegment(type)
            .addPathSegment(a.username)
            .addPathSegment(a.password)
            .addPathSegment(file)
            .build()
            .toString()
    }

    /** A film's page from the account (get_vod_info): its story, genre, country, length and cast. Null when the server has none. */
    suspend fun vodInfo(id: String, account: XtreamAccount): XtreamVodInfo? = try {
        val info = ((call(account, "get_vod_info", mapOf("vod_id" to id)) as? JsonObject)?.get("info") as? JsonObject)
        info?.let { i ->
            val back = when (val b = i["backdrop_path"]) {
                is JsonArray -> b.firstOrNull().str()
                else -> b.str()
            }?.takeIf { it.startsWith("http") }
            XtreamVodInfo(
                plot = i.text("plot") ?: i.text("description"), genre = i.text("genre"), country = i.text("country"),
                duration = i.text("duration")?.takeIf { it != "00:00:00" }, cast = i.text("cast") ?: i.text("actors"),
                director = i.text("director"), backdrop = back, year = (i.text("releasedate") ?: i.text("release_date"))?.take(4),
                rating = i.text("rating")?.toDoubleOrNull(),
            )
        }
    } catch (c: kotlinx.coroutines.CancellationException) { throw c } catch (_: Exception) { null }

    private fun baseUrl(account: XtreamAccount): HttpUrl =
        normalizeHost(account.host).toHttpUrlOrNull()
            ?: throw XtreamException("رابط الهوست غير صحيح، مثال: http://example.com:8080")

    private suspend fun call(account: XtreamAccount, action: String?, params: Map<String, String> = emptyMap()): JsonElement =
        withContext(Dispatchers.IO) {
            if (!account.isComplete) throw XtreamException("أضف حساب Xtream Codes من الإعدادات أول")
            val url = urlFor(account, action, params)

            val body = try {
                client.newCall(Request.Builder().url(url).build()).execute().use { response ->
                    if (response.code == 401 || response.code == 403) throw XtreamException("اسم المستخدم أو كلمة المرور غلط")
                    if (!response.isSuccessful) throw XtreamException("السيرفر رد بخطأ (${response.code})")
                    response.body?.string().orEmpty()
                }
            } catch (e: XtreamException) {
                throw e
            } catch (e: IOException) {
                throw XtreamException("ما قدرنا نوصل للسيرفر، تأكد من الهوست والإنترنت")
            }
            runCatching { json.parseToJsonElement(body) }.getOrNull() ?: throw notXtream()
        }

    private fun urlFor(account: XtreamAccount, action: String?, params: Map<String, String>): HttpUrl =
        baseUrl(account).newBuilder()
            .addPathSegment("player_api.php")
            .addQueryParameter("username", account.username)
            .addQueryParameter("password", account.password)
            .apply {
                action?.let { addQueryParameter("action", it) }
                params.forEach { (k, v) -> addQueryParameter(k, v) }
            }
            .build()

    private fun JsonElement?.str(): String? =
        (this as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content?.trim()?.takeIf { it.isNotEmpty() }

    private fun notXtream() = XtreamException("الرد مو من سيرفر Xtream Codes، تأكد من الهوست")

    private fun JsonObject.text(key: String): String? {
        val value: JsonElement = this[key] ?: return null
        if (value is JsonNull) return null
        return (value as? JsonPrimitive)?.content?.trim()?.takeIf { it.isNotEmpty() }
    }

    companion object {
        private const val DISK_FRESH_MS = 3 * 60 * 60_000L
        private const val SERIES_FRESH_MS = 30 * 60_000L
        /** "example.com:8080/" → "http://example.com:8080", and drops a pasted "player_api.php". */
        fun normalizeHost(raw: String): String {
            var host = raw.trim().trimEnd('/')
            if (host.endsWith("player_api.php")) host = host.removeSuffix("player_api.php").trimEnd('/')
            if (!host.startsWith("http://", ignoreCase = true) && !host.startsWith("https://", ignoreCase = true)) {
                host = "http://$host"
            }
            return host
        }

        fun formatDate(date: Date): String = SimpleDateFormat("yyyy/MM/dd", Locale.US).format(date)

        fun formatTime(date: Date): String = SimpleDateFormat("HH:mm", Locale.US).format(date)

        // Provider labels in front of the name: "[AR]", "|AR|", "AR:", "AR - ", "AR-AS-S:", "4K-AR|".
        private val tagPrefix = Regex("""^\s*(\[[^\]]*\]|\|[^|]{1,6}\||[A-Z0-9]{1,6}(-[A-Z0-9]{1,6}){1,4}\s*[|:]\s*|[A-Z]{2,3}\s*[|:]\s*|[A-Z]{2,3}\s+-\s+)""")
        private val bracketed = Regex("""[(\[{][^)\]}]*[)\]}]""")
        private val qualityWords = Regex("""\b(4k|8k|uhd|fhd|hd|sd|(?:360|480|576|720|1080|1440|2160|4320)p|hdr10\+?|hdr|hevc|[xh][ .]?26[45]|multi[- ]?sub|vip)\b""")
        private val yearWord = Regex("""\b(19|20)\d{2}\b""")
        private val nonWord = Regex("""[^\p{L}\p{Nd}]+""")
        // Arabic marks (tashkeel, shadda) and the stretch «ـ»: «شلّة» is «شلة».
        private val marks = Regex("""[\u0610-\u061A\u064B-\u065F\u0670\u06D6-\u06ED\u0640]""")
        private val arabicOnly = Regex("""[^\u0600-\u06FF\p{Nd} ]""")
        // Words around a series' name that are not its name («مسلسل شلة منتجة الموسم الاول»).
        private val filler = Regex("""(^| )(مسلسل|برنامج|فيلم|انمي|كرتون|anime|مدبلج|مترجم|كامل|الموسم|موسم|الجزء|جزء|الاول|الثاني|الثالث|الرابع|الخامس|series|season|s\d{1,2}|\d{1,2})(?= |$)""")

        /** The Arabic part of a bilingual name («Shillat Muntija شلة منتجة» → «شله منتجه»), or "". */
        fun arabicTitle(raw: String): String {
            var t = raw
            repeat(2) { t = t.replace(tagPrefix, "") }
            t = t.replace(bracketed, " ").replace(yearWord, " ").replace(marks, "")
                .replace('أ', 'ا').replace('إ', 'ا').replace('آ', 'ا').replace('ة', 'ه').replace('ى', 'ي')
                .replace(arabicOnly, " ")
            return t.replace(spaces, " ").trim()
        }

        /** A name's words without «ال» at the start («الصيدلانيه» → «صيدلانيه»). */
        fun titleWords(core: String): Set<String> = core.split(' ').filter { it.isNotEmpty() }
            .map { if (it.startsWith("ال") && it.length > 4) it.substring(2) else it }.filter { it.length >= 2 }.toSet()

        /** A name without the words around it, for a looser comparison. */
        fun coreTitle(normalized: String): String {
            var t = " $normalized "
            repeat(3) { t = t.replace(filler, " ") }
            return t.replace(spaces, " ").trim()
        }
        private val spaces = Regex("""\s+""")
        private val latinLetter = Regex("[a-z]")
        // Plain ranges (basic + accented Latin): Unicode script properties crash on Android 9 / old TV boxes.
        private val nonLatin = Regex("""[^A-Za-zÀ-ɏ\p{Nd} ]""")

        /** "AR| The Batman (2022) 4K" → "the batman"; also folds Arabic letter variants. */
        fun normalizeTitle(raw: String): String {
            var t = raw
            repeat(2) { t = t.replace(tagPrefix, "") }
            t = t.lowercase(Locale.ROOT)
                .replace(marks, "")
                .replace(bracketed, " ")
                .replace(qualityWords, " ")
                .replace(yearWord, " ")
                .replace('أ', 'ا').replace('إ', 'ا').replace('آ', 'ا')
                .replace('ة', 'ه').replace('ى', 'ي')
                .replace(nonWord, " ")
                .trim()
            // Bilingual IPTV names ("KRD-S: Djinn Wedding (2026) (KW) ئاهەنگی جن"): when there is a Latin title,
            // drop the Arabic/Kurdish/other-script part so the clean English name is what we search and match on.
            if (latinLetter.containsMatchIn(t)) t = t.replace(nonLatin, " ")
            return t.replace(spaces, " ").trim()
        }

        private fun decodeBase64(value: String): String =
            runCatching { String(android.util.Base64.decode(value, android.util.Base64.DEFAULT), Charsets.UTF_8) }
                .getOrNull()?.takeIf { it.isNotBlank() } ?: value
    }
}

/** The archive's length in minutes (to now and two hours on) and its start in the provider's time, «2026-12-17:20-15». */
internal fun timeshiftParts(now: Long, minutesBack: Int, zone: java.util.TimeZone): Pair<String, String> {
    val f = java.text.SimpleDateFormat("yyyy-MM-dd:HH-mm", java.util.Locale.ENGLISH).apply { timeZone = zone }
    return (minutesBack + 120).toString() to f.format(java.util.Date(now - minutesBack * 60_000L))
}
