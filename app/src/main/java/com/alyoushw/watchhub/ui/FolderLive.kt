package com.alyoushw.watchhub.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.alyoushw.watchhub.data.WatchEntry
import com.alyoushw.watchhub.data.XtreamAccount
import com.alyoushw.watchhub.data.XtreamApi
import com.alyoushw.watchhub.data.XtreamItem
import com.alyoushw.watchhub.data.XtreamKind
import com.alyoushw.watchhub.player.PlayerActivity
import com.alyoushw.watchhub.player.QueueItem
import com.alyoushw.watchhub.player.qualityTags
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

// Structure: section (رياضة/أخبار/أفلام…) ▸ brand (beIN Sport, ألوان, الثمانية…) ▸ channel number ▸
// quality ▸ server. Section and brand are canonical names matched by keyword from the provider
// category and channel name together; the number and resolution come from the name. English/French
// feeds are filtered out.

@kotlinx.serialization.Serializable
private data class Quality(val label: String, val hits: List<LiveHit>)
@kotlinx.serialization.Serializable
private data class ChannelNode(val key: String, val title: String, val number: Int?, val qualities: List<Quality>)
@kotlinx.serialization.Serializable
private data class Brand(val label: String, val channels: List<ChannelNode>)
@kotlinx.serialization.Serializable
private data class Section(val label: String, val brands: List<Brand>)

// A favourite can be a whole brand, a channel, or one quality — starred from wherever you are.
private fun brandFav(s: Section, b: Brand) = "B\u0001${s.label}\u0001${b.label}"
private fun channelFav(ch: ChannelNode) = "C\u0001${ch.key}"
private fun qualityFav(ch: ChannelNode, q: Quality) = "Q\u0001${ch.key}\u0001${q.label}"

private val QUALITY_ORDER = listOf("8k", "4k", "fhd", "hd", "sd", "hevc", "raw", "50fps", "60fps", "low")
private val SECTION_ORDER = listOf("رياضة", "أخبار", "أفلام", "مسلسلات", "أطفال", "دينية", "موسيقى", "وثائقي", "أخرى")

private fun normKey(s: String): String =
    s.lowercase().replace('أ', 'ا').replace('إ', 'ا').replace('آ', 'ا').replace('ة', 'ه').replace('ى', 'ي')

/** Superscript / modifier letters (ᴿᴬᵂ, ᴴᴰ, ʰᵉᵛᶜ…) some servers use for the quality → plain ASCII. */
private val SUPER = mapOf(
    'ᴬ' to 'A', 'ᴮ' to 'B', 'ᴰ' to 'D', 'ᴱ' to 'E', 'ᴳ' to 'G', 'ᴴ' to 'H',
    'ᴵ' to 'I', 'ᴶ' to 'J', 'ᴷ' to 'K', 'ᴸ' to 'L', 'ᴹ' to 'M', 'ᴺ' to 'N',
    'ᴼ' to 'O', 'ᴾ' to 'P', 'ᴿ' to 'R', 'ᵀ' to 'T', 'ᵁ' to 'U', 'ᵂ' to 'W',
    'ⱽ' to 'V',
    'ʰ' to 'h', 'ʲ' to 'j', 'ʳ' to 'r', 'ʷ' to 'w', 'ʸ' to 'y', 'ˡ' to 'l',
    'ˢ' to 's', 'ˣ' to 'x', 'ᵃ' to 'a', 'ᵇ' to 'b', 'ᶜ' to 'c', 'ᵈ' to 'd',
    'ᵉ' to 'e', 'ᶠ' to 'f', 'ᵍ' to 'g', 'ᶦ' to 'i', 'ᵏ' to 'k', 'ᵐ' to 'm',
    'ⁿ' to 'n', 'ᵒ' to 'o', 'ᵖ' to 'p', 'ᵗ' to 't', 'ᵘ' to 'u', 'ᵛ' to 'v',
    '⁰' to '0', '¹' to '1', '²' to '2', '³' to '3', '⁴' to '4', '⁵' to '5',
    '⁶' to '6', '⁷' to '7', '⁸' to '8', '⁹' to '9',
)

/** Small capitals some servers use (ꜱᴏʟᴏ, ᴛᴏᴅ) → plain letters. */
private val SMALL_CAPS: Map<Char, Char> = "ᴀʙᴄᴅᴇꜰɢʜɪᴊᴋʟᴍɴᴏᴘʀꜱᴛᴜᴠᴡʏᴢ".zip("ABCDEFGHIJKLMNOPRSTUVWYZ").toMap() + mapOf('ғ' to 'F', 'ǫ' to 'Q')

/** Fancy letters → plain: superscripts (ᴿᴬᵂ → RAW), small capitals, and bold/full-width forms (𝐒𝐎𝐋𝐎, ＳＯＬＯ) via NFKC. */
internal fun deSuper(s: String): String {
    var t = if (s.none { it in SUPER || it in SMALL_CAPS || it == '\u26BD' }) s else buildString { for (c in s) append(SUPER[c] ?: SMALL_CAPS[c] ?: if (c == '\u26BD') 'O' else c) }
    if (t.any { it.code >= 0xFF00 || Character.isSurrogate(it) }) t = java.text.Normalizer.normalize(t, java.text.Normalizer.Form.NFKC)
    return t
}

private fun natKey(s: String): String = FlDigits.replace(s) { it.value.padStart(6, '0') }

/** Feeds the owner does not want listed: foreign languages, France (FR), Turkey (TK/TR), Extra. */
private fun isUnwanted(name: String): Boolean {
    val n = normKey(name)
    if (listOf("english", "anglais", "french", "francais", "franc", "espanol", "deutsch", "italiano", "portugu", "turkish", "turkey", "extra", "xtra").any { it in n }) return true
    return FlUnwanted.containsMatchIn(n)
}

/** Drops a leading feed prefix like "UHD:", "F:", "NM:", "VIP:", "AR:" so it does not pollute the
 *  quality or the brand (the resolution lives at the end of the name). */
private fun stripFeedPrefix(name: String): String =
    name.replaceFirst(FlFeedPrefix, "")

/** The top section of a channel from its category and name. */
private fun sectionOf(text: String): String {
    val t = normKey(text)
    fun has(vararg k: String) = k.any { it in t }
    return when {
        has("شاهد", "shahid") && has("sport", "سبورت", "رياض") -> "رياضة"
        has("news", "اخبار", "jazeera", "الجزير", "alarabiya", "العربيه", "الحدث", "sky news", "cnn", "bbc", "euronews") -> "أخبار"
        has("kids", "cartoon", "atfal", "اطفال", "spacetoon", "سبيستون", "baraem", "براعم", "jeem", "جيم", "majid", "ماجد", "disney", "nick") -> "أطفال"
        has("aflam", "افلam", "افلام", "movie", "cinema", "سينما", "film", "box office", "mbc2", "mbc max", "rotana cinema", "osn movies", "action") -> "أفلام"
        has("series", "drama", "دراما", "مسلسل", "mbc4", "mbc drama", "rotana drama", "osn series", "shahid", "شاهد") -> "مسلسلات"
        has("quran", "قران", "قرآن", "sunnah", "islam", "اسلام", "اقرا", "المجد", "مكه", "المدينه", "دينيه") -> "دينية"
        has("documentary", "وثائق", "nat geo", "discovery", "history", "animal planet") -> "وثائقي"
        has("music", "موسيق", "اغاني", "clip", "كليب", "mtv", "mazzika", "مزيكا") -> "موسيقى"
        has("sport", "سبورت", "رياض", "bein", "بين", "ssc", "alkass", "الكاس", "kass", "dazn", "koora", "كوره", "كوورة", "football", "nba", "ufc", "wwe", "thmany", "thamany", "ثماني", "arryadia", "الرياضي", "abu dhabi", "dubai sport", "ad sport") -> "رياضة"
        else -> "أخرى"
    }
}

private fun qualityLabel(name: String): String {
    val tags = qualityTags(name)
    if (tags.isEmpty()) return "عادي"
    return tags.sortedBy { QUALITY_ORDER.indexOf(it).let { i -> if (i < 0) 99 else i } }.joinToString(" ") { it.uppercase() }
}

private const val REAL_4K = "4K حقيقي"
/** The number of a name's «4K حقيقي و HDR» node (never a real channel number). */
private const val SPECIAL_NUM = -1

/** A numbered channel with its name's real 4K and HDR qualities added (they are saved once, not in every number). */
private fun ChannelNode.withSpecial(all: Map<String, ChannelNode>): ChannelNode {
    val n = number ?: return this
    if (n == SPECIAL_NUM) return this
    val prefix = key.substringBeforeLast('\u0001') + '\u0001'
    val sp = all.values.firstOrNull { it.number == SPECIAL_NUM && it.key.startsWith(prefix) } ?: return this
    return copy(qualities = (sp.qualities + qualities).sortedBy { qualityRank(it.label) })
}

/** A name's channels as listed: its «4K حقيقي و HDR» node only when it has no numbered channel to show them in. */
private fun Brand.listed(): List<ChannelNode> =
    if (channels.any { it.number != null && it.number != SPECIAL_NUM }) channels.filter { it.number != SPECIAL_NUM } else channels

private fun qualityRank(label: String): Int =
    if (label == REAL_4K) -2 else if (label == "HDR") -1 else QUALITY_ORDER.indexOf(label.lowercase().substringBefore(' ')).let { if (it < 0) 90 else it }

private val BRAND_DECORATORS = setOf("ar", "en", "eng", "عربي", "عربيه", "vip", "hd", "fhd", "uhd", "sd", "4k", "8k", "hevc", "raw", "h265", "hdr", "tv", "plus", "backup", "new")

private fun canonicalBrand(categoryAndName: String): String = knownBrand(normKey(categoryAndName)) ?: cleanBrand(categoryAndName)

/** The brands the app knows, or null. The names that carry beIN's channels (ألوان, سولو, TOD) come first: a server can file
 *  them under a «beIN SPORTS» category. */
private fun knownBrand(n: String): String? {
    fun has(vararg k: String) = k.any { it in n }
    return when {
        has("الوان", "alwan") -> "ألوان"
        has("سولو", "solo") -> "سولو"
        FlTod.containsMatchIn(n) || has("تود") -> "TOD"
        has("bein", "بين") && has("sport", "سبورت", "رياض") -> "beIN Sport"
        has("bein", "بين") && FlBeinNum.containsMatchIn(n) -> "beIN Sport"
        has("bein", "بين") && has("news", "اخبار") -> "beIN News"
        has("bein", "بين") -> "beIN"
        has("شاهد", "shahid") && has("sport", "سبورت", "رياض") -> "شاهد سبورت"
        has("ثماني", "ثمانيه", "thmany", "thamany", "thamanya") -> "الثمانية"
        has("ssc") -> "SSC"
        has("alkass", "الكاس", "kass") -> "الكأس"
        has("relax") -> "Relax"
        else -> null
    }
}

/** The names that carry beIN's channels: in the channel's name, or the folder (category) it is in. */
private fun mirrorBrand(n: String): String? = knownBrand(n)?.takeIf { it == "ألوان" || it == "سولو" || it == "TOD" }

/** A «SOLO 1» in a «beIN» category is سولو, and a «beIN SPORTS 2» in a «SOLO» category is سولو too; otherwise the channel's
 *  own name decides first, the category only when the name says nothing. */
private fun brandOf(category: String, name: String): String {
    val n = normKey(name)
    return mirrorBrand(n) ?: mirrorBrand(normKey(category)) ?: knownBrand(n) ?: canonicalBrand("$category $name")
}

private fun cleanBrand(text: String): String {
    val base = text.replace(FlBrackets, " ").replace("|", " ")
    val tokens = base.split(FlNonWord).filter { it.isNotBlank() }
    var sawLetter = false
    val kept = tokens.filter { t ->
        val keep = normKey(t) !in BRAND_DECORATORS && !(t.length == 1 && t[0].isLetter()) && !(t.all { it.isDigit() } && sawLetter)
        if (t.any { it.isLetter() }) sawLetter = true
        keep
    }
    return kept.joinToString(" ").trim().ifBlank { text.trim() }
}

/** "hdr" for any HDR feed, "4k-real" for 4K/UHD with no channel number or with 3840/2160p or «event only»; else null. */
internal fun specialQuality(name: String): String? {
    if (FlNba.containsMatchIn(name)) return null // «beIN NBA 4K» is its own channel, not the match feed
    val tags = qualityTags(name)
    if ("hdr" in tags) return "hdr"
    val n = name.lowercase()
    if (FlRealRes.containsMatchIn(n) || ("4k" in tags && "event only" in n)) return "4k-real"
    if ("4k" in tags && numberOf(name) == null) return "4k-real"
    return null
}

/** Only Smarters' «THMANYAH | NM» folder: its «Thamanya 4K 1…4» are real 4K although they carry a number. */
private fun isSmartersThmanyah4k(acc: XtreamAccount, category: String, name: String): Boolean {
    val a = (acc.name + " " + acc.label).lowercase()
    if (!("smarter" in a || "سمارتر" in a)) return false
    // Any separator between the two words («THMANYAH | NM», «THMANYAH ┃ NM», «THMANYAH-NM»).
    val words = category.lowercase().split(Regex("[^a-z0-9]+")).filter { it.isNotBlank() }
    return words.any { it.startsWith("thmany") || it.startsWith("thamany") } && "nm" in words && "4k" in qualityTags(name)
}

private val FlNba = Regex("(?i)(?<![a-z])nba(?![a-z])")
private val FlRealRes = Regex("(?<!\\d)(3840|2160)(?!\\d)")

private fun numberOf(name: String): Int? =
    numberIn(name) ?: numberIn(name.replace(FlQualNum, " ").replace(FlGlued, " ")) // «TOD1», «SOLO2»

private val FlGlued = Regex("(?i)(?<=\\b(?:tod|bein|solo|alwan|ssc))(?=\\d)")

private fun numberIn(name: String): Int? {
    val cleaned = name.replace(FlQualNum, " ")
    var seenLetter = false
    var last: Int? = null
    for (tok in cleaned.split(FlNonWord).filter { it.isNotBlank() }) {
        if (tok.all { it.isDigit() }) { if (seenLetter) last = tok.toIntOrNull() ?: last }
        else if (tok.any { it.isLetter() }) seenLetter = true
    }
    return last
}

private fun cleanTitle(name: String): String = name
    .replace(FlBrackets, " ")
    .replace(FlQual, " ")
    .replace(FlSpaces, " ").trim().ifBlank { name.trim() }

private fun brandPriority(label: String): Int = when (label) {
    "beIN Sport" -> 0
    "الثمانية" -> 10
    "ألوان" -> 20
    "شاهد سبورت" -> 22
    "سولو" -> 30
    "TOD" -> 32
    "SSC" -> 40
    "الكأس" -> 50
    "beIN", "beIN News" -> 900
    else -> 500
}

private suspend fun <T> twice(block: suspend () -> List<T>): List<T>? {
    repeat(2) { attempt ->
        val r = try { block() } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { null }
        if (!r.isNullOrEmpty()) return r
        if (attempt == 0) kotlinx.coroutines.delay(700)
    }
    return null
}

private class FolderCache(val key: String, val at: Long, val sections: List<Section>, val all: Map<String, ChannelNode>)
private var folderCache: FolderCache? = null
// The built tree is served at once and only rebuilt in the background once older than this.
private const val FOLDER_FRESH_MS = 10 * 60_000L
private val folderWarming = java.util.concurrent.atomic.AtomicBoolean(false)
private val folderJson = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }

@kotlinx.serialization.Serializable
private class FolderDisk(val key: String, val at: Long, val sections: List<Section>)

private fun accountsKey(accounts: List<XtreamAccount>) = accounts.filter { it.isComplete }.joinToString { it.id }.let { if (it.isBlank()) it else "v8|$it" }

/** The lookup map is derived from the tree, so only the tree itself is stored on disk. */
private fun rebuildAll(sections: List<Section>): Map<String, ChannelNode> {
    val all = LinkedHashMap<String, ChannelNode>()
    for (s in sections) for (b in s.brands) for (c in b.channels) all[c.key] = c
    return all
}

/**
 * Whether a saved tree is for these accounts, read from its first few bytes only («{"key":"…",…}»): an old file (another
 * key) was read whole before being thrown away, and the big ones saved by the builds that copied the real 4K and HDR
 * into every number ran the memory out and closed the app each time the channels opened.
 */
private fun savedKeyIs(f: java.io.File, key: String): Boolean = runCatching {
    val head = f.inputStream().buffered(8 * 1024).use { raw ->
        raw.mark(2)
        val gz = raw.read() == 0x1f && raw.read() == 0x8b
        raw.reset()
        val input = if (gz) java.util.zip.GZIPInputStream(raw) else raw
        val buf = ByteArray(4096)
        var n = 0
        while (n < buf.size) { val r = input.read(buf, n, buf.size - n); if (r < 0) break; n += r }
        String(buf, 0, n, Charsets.UTF_8)
    }
    head.startsWith("{\"key\":" + kotlinx.serialization.json.JsonPrimitive(key).toString() + ",")
}.getOrDefault(false)

/** Load the saved tree from disk into memory (whatever its age) when memory has none for these
 *  accounts, so «المباشر» opens instantly after the app was fully closed. */
private fun loadFolderDisk(file: java.io.File?, key: String): FolderCache? {
    if (file == null || key.isBlank() || !file.exists()) return null
    val hit = folderCache
    if (hit != null && hit.key == key) return hit
    if (!savedKeyIs(file, key)) { file.delete(); return null }
    return runCatching {
        val disk = folderJson.decodeFromString(FolderDisk.serializer(), file.readBytes().let { b ->
            if (b.size > 2 && b[0] == 0x1f.toByte() && b[1] == 0x8b.toByte()) java.util.zip.GZIPInputStream(b.inputStream()).use { it.readBytes() }.decodeToString() else b.decodeToString()
        })
        if (disk.key != key || disk.sections.isEmpty()) return null
        FolderCache(disk.key, disk.at, disk.sections, rebuildAll(disk.sections)).also {
            folderCache = it
            // Saved before the sports part existed: make it now, so the next restart reads only that.
            if (sportsFile(file)?.exists() != true) writeSportsDisk(file, it)
        }
    }.getOrNull()
}

/** The sports part of the tree on its own (a small file): what a match's «اختر المصدر» needs, read fast after a restart. */
private class SportsCache(val key: String, val all: Map<String, ChannelNode>)
@Volatile private var sportsCache: SportsCache? = null
// The whole tree (every account's channels) was the one big list never let go on memory pressure: dropped then too
// (it reloads from the saved file), so a 4K match on a screen short of memory is not closed by the system.
@Suppress("unused") private val folderTrimHook = com.alyoushw.watchhub.data.MemoryTrim.register { folderCache = null; sportsCache = null }
private fun sportsFile(file: java.io.File?) = file?.let { java.io.File(it.parentFile, it.name.removeSuffix(".json") + "_sports.json.gz") }

private fun writeSportsDisk(file: java.io.File?, cache: FolderCache) {
    val f = sportsFile(file) ?: return
    val sports = cache.sections.filter { it.label == "رياضة" }
    if (sports.isEmpty()) return
    runCatching {
        val tmp = java.io.File(f.parentFile, f.name + ".tmp")
        java.util.zip.GZIPOutputStream(tmp.outputStream().buffered(64 * 1024)).use { it.write(folderJson.encodeToString(FolderDisk.serializer(), FolderDisk(cache.key, cache.at, sports)).encodeToByteArray()) }
        if (!tmp.renameTo(f)) tmp.delete()
    }
    sportsCache = SportsCache(cache.key, rebuildAll(sports))
}

private fun loadSportsDisk(file: java.io.File?, key: String): Map<String, ChannelNode>? {
    if (key.isBlank()) return null
    sportsCache?.takeIf { it.key == key }?.let { return it.all }
    val f = sportsFile(file)?.takeIf { it.exists() } ?: return null
    if (!savedKeyIs(f, key)) { f.delete(); return null }
    return runCatching {
        val disk = folderJson.decodeFromString(FolderDisk.serializer(), java.util.zip.GZIPInputStream(f.inputStream().buffered(64 * 1024)).use { it.readBytes() }.decodeToString())
        if (disk.key != key || disk.sections.isEmpty()) return null
        rebuildAll(disk.sections).also { sportsCache = SportsCache(key, it) }
    }.getOrElse { f.delete(); null }
}

private fun writeFolderDisk(file: java.io.File?, cache: FolderCache) {
    writeSportsDisk(file, cache)
    if (file == null) return
    runCatching {
        val tmp = java.io.File(file.parentFile, file.name + ".tmp")
        java.util.zip.GZIPOutputStream(tmp.outputStream().buffered(64 * 1024)).use { it.write(folderJson.encodeToString(FolderDisk.serializer(), FolderDisk(cache.key, cache.at, cache.sections)).encodeToByteArray()) }
        if (!tmp.renameTo(file)) tmp.delete()
    }
}

/** The saved live folders being read ahead (from a match page), so «اختر المصدر» finds them in memory. */
@Volatile private var folderPrewarm: kotlinx.coroutines.Deferred<Unit>? = null

/**
 * Called when a match page opens: reads the saved channel tree into memory in the background (a TV reads a few MB,
 * which took seconds at the moment of pressing «اختر المصدر»). Builds it only if nothing is saved yet.
 */
internal fun prewarmLiveFolders(api: XtreamApi, accounts: List<XtreamAccount>, cacheFile: java.io.File?) {
    val key = accountsKey(accounts)
    if (key.isBlank() || folderCache?.key == key || folderPrewarm?.isActive == true) return
    folderPrewarm = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.IO).async {
        try {
            if (loadSportsDisk(cacheFile, key) != null) return@async
            if (loadFolderDisk(cacheFile, key) == null) loadFolderTree(api, accounts, cacheFile)
        } catch (c: kotlinx.coroutines.CancellationException) { throw c } catch (_: Exception) {}
        Unit
    }
}

/** Fetch the live channels for every account and build the folder tree; caches a complete result
 *  both in memory and on disk so a later cold start opens instantly. */
private val folderBuildLock = kotlinx.coroutines.sync.Mutex()

/** Only one tree is built at a time (two builds together doubled the memory on a TV); a caller that waited reuses the fresh result. */
private suspend fun loadFolderTree(api: XtreamApi, accounts: List<XtreamAccount>, cacheFile: java.io.File?): Pair<List<Section>, Map<String, ChannelNode>>? =
    folderBuildLock.withLock {
        val ready = folderCache?.takeIf { it.key == accountsKey(accounts) && System.currentTimeMillis() - it.at < 60_000L }
        if (ready != null) ready.sections to ready.all else buildAndCacheFolderTree(api, accounts, cacheFile)
    }

private suspend fun buildAndCacheFolderTree(api: XtreamApi, accounts: List<XtreamAccount>, cacheFile: java.io.File?): Pair<List<Section>, Map<String, ChannelNode>>? {
    val usable = accounts.filter { it.isComplete }
    if (usable.isEmpty()) return null
    // Accounts side by side; within one account the two calls go one after the other, since many
    // IPTV servers refuse a second connection at the same moment.
    val prep = PrepProgress.begin(usable.size + 2)
    try {
    PrepProgress.label(prep, "مجلدات المباشر")
    val loaded = coroutineScope {
        usable.map { acc ->
            async {
                val cats = twice { api.categories(XtreamKind.LIVE, acc) }.orEmpty().associate { it.id to it.name }
                val chans = twice { api.all(XtreamKind.LIVE, acc) }.orEmpty()
                PrepProgress.step(prep, acc.label)
                Triple(acc, cats, chans)
            }
        }.awaitAll()
    }
    val whole = loaded.all { (_, cats, chans) -> cats.isNotEmpty() && chans.isNotEmpty() }
    PrepProgress.label(prep, "ترتيب المجلدات")
    val built = withContext(Dispatchers.Default) { buildFolderTree(loaded) }
    PrepProgress.step(prep)
    if (built.first.isNotEmpty()) {
        // Keep any non-empty tree in memory AND on disk so the next cold start opens instantly. A
        // partial result (an account was down) is stamped stale so it refreshes next time instead
        // of being served for the whole freshness window.
        val at = if (whole) System.currentTimeMillis() else 0L
        val cache = FolderCache(accountsKey(usable), at, built.first, built.second)
        folderCache = cache
        withContext(Dispatchers.IO) { writeFolderDisk(cacheFile, cache) }
    }
    return built
    } finally { PrepProgress.end(prep) }
}

/**
 * Build (or quietly refresh) the folder tree in the background so «المباشر» opens instantly later,
 * even though the owner rarely opens it. Loads the tree saved on disk first (so it survives a full
 * app close), then refreshes once it is stale; any failure leaves the previous tree in place.
 */
fun warmFolderCache(api: XtreamApi, accounts: List<XtreamAccount>, scope: kotlinx.coroutines.CoroutineScope, cacheFile: java.io.File?) {
    val key = accountsKey(accounts)
    if (key.isBlank()) return
    // A TV does not rebuild tens of thousands of channels at every start: the saved tree is used, and it is rebuilt when you open the folders.
    if (api.lowRam) return
    if (!folderWarming.compareAndSet(false, true)) return
    scope.launch {
        try {
            // Not at every start: the saved tree is kept up to 12 hours (opening «المباشر» refreshes it anyway), and the
            // file's date is checked without reading the few MB. When it is rebuilt, it waits for the home page first.
            val age = withContext(Dispatchers.IO) { cacheFile?.takeIf { it.exists() }?.let { System.currentTimeMillis() - it.lastModified() } }
            if (age != null && age in 0 until 12 * 3600_000L) return@launch
            kotlinx.coroutines.delay(30_000)
            com.alyoushw.watchhub.AppVisible.waitShown()
            loadFolderTree(api, accounts, cacheFile)
        } catch (_: Exception) { /* keep the old tree */ }
        finally { folderWarming.set(false) }
    }
}

private class FolderLiveViewModel(
    private val api: XtreamApi,
    private val accounts: List<XtreamAccount>,
    private val cacheFile: java.io.File?,
) : ViewModel() {
    var loading by mutableStateOf(true)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var sections by mutableStateOf<List<Section>>(emptyList())
        private set
    var allChannels by mutableStateOf<Map<String, ChannelNode>>(emptyMap())
        private set

    init {
        val key = accountsKey(accounts)
        val mem = folderCache?.takeIf { it.key == key }
        if (mem != null) {
            // Already in memory: show at once; refresh quietly if stale.
            sections = mem.sections; allChannels = mem.all; loading = false
            if (System.currentTimeMillis() - mem.at >= FOLDER_FRESH_MS) refresh()
        } else {
            // Read the copy saved on disk off the main thread (it can be a few MB), else download.
            viewModelScope.launch {
                val disk = withContext(Dispatchers.IO) { loadFolderDisk(cacheFile, key) }
                if (disk != null) {
                    sections = disk.sections; allChannels = disk.all; loading = false
                    if (System.currentTimeMillis() - disk.at >= FOLDER_FRESH_MS) refresh()
                } else load()
            }
        }
    }

    fun load() {
        viewModelScope.launch {
            loading = true
            error = null
            try {
                if (accountsKey(accounts).isBlank()) { sections = emptyList(); loading = false; return@launch }
                val built = loadFolderTree(api, accounts, cacheFile)
                sections = built?.first.orEmpty()
                allChannels = built?.second.orEmpty()
                if (sections.isEmpty()) error = "ما وصلت قنوات من الحسابات، تأكد من الاشتراك والإنترنت"
            } catch (e: Exception) {
                error = e.message ?: "تعذّر تحميل القنوات"
            }
            loading = false
        }
    }

    /** Rebuild in the background without a spinner, keeping the shown tree if it fails. */
    private fun refresh() {
        viewModelScope.launch {
            try {
                loadFolderTree(api, accounts, cacheFile)?.takeIf { it.first.isNotEmpty() }?.let {
                    sections = it.first; allChannels = it.second
                }
            } catch (_: Exception) { /* keep what is shown */ }
        }
    }
}

private fun buildFolderTree(loaded: List<Triple<XtreamAccount, Map<String, String>, List<XtreamItem>>>): Pair<List<Section>, Map<String, ChannelNode>> {
        class QAcc(val label: String, val hits: MutableList<LiveHit> = mutableListOf())
        class CAcc(val title: String, val num: Int?, val qualities: LinkedHashMap<String, QAcc> = linkedMapOf())
        class BAcc(val label: String, val channels: LinkedHashMap<String, CAcc> = linkedMapOf())
        class SAcc(val label: String, val brands: LinkedHashMap<String, BAcc> = linkedMapOf())
        val sectionMap = linkedMapOf<String, SAcc>()
        for ((acc, cats, chans) in loaded) {
            for (ch in chans) {
                val plain = deSuper(ch.name) // superscript quality letters → ASCII (ᴿᴬᵂ → RAW)
                if (isUnwanted(plain)) continue
                val catName = ch.categoryId?.let { cats[it] }.orEmpty()
                val name = stripFeedPrefix(plain) // parse the real name, not the "UHD:"/"F:" prefix
                val combined = "$catName $name"
                val section = sectionOf(combined)
                val bLabel = brandOf(catName, name)
                // Sports: HDR feeds and the real 4K («4K» with no number, 3840/2160p, event only) are two qualities listed inside
                // every numbered channel of that name (they carry no number of their own).
                val special = if (section == "رياضة") (specialQuality(name)?.takeUnless { it == "4k-real" && bLabel == "ألوان" } // ألوان has no real 4K
                    ?: if (isSmartersThmanyah4k(acc, catName, name)) "4k-real" else null) else null
                val num = if (special != null) null else numberOf(name)
                val qLabel = when (special) { "hdr" -> "HDR"; "4k-real" -> REAL_4K; else -> qualityLabel(name) }
                val chTitle = if (special != null) "$bLabel HDR" else if (num != null) "$bLabel $num" else cleanTitle(name)
                val chKey = (if (special != null) "special" else null) ?: num?.toString() ?: ("n:" + normKey(chTitle).filter { it.isLetterOrDigit() })
                val s = sectionMap.getOrPut(section) { SAcc(section) }
                val b = s.brands.getOrPut(bLabel) { BAcc(bLabel) }
                val c = b.channels.getOrPut(chKey) { CAcc(chTitle, num) }
                val q = c.qualities.getOrPut(qLabel) { QAcc(qLabel) }
                q.hits.add(LiveHit(ch, acc))
            }
        }
        val all = linkedMapOf<String, ChannelNode>()
        val sections = sectionMap.entries
            .sortedBy { SECTION_ORDER.indexOf(it.key).let { i -> if (i < 0) 50 else i } }
            .map { (_, s) ->
                val brands = s.brands.entries
                    .sortedWith(compareBy({ brandPriority(it.key) }, { it.value.label }))
                    .map { (_, b) ->
                        // The real 4K and HDR are kept once, in their own node (number SPECIAL_NUM), and listed inside each numbered
                        // channel only when it is shown (withSpecial): copied into every number, the saved tree grew so big that
                        // writing it closed the app.
                        val channels = b.channels.entries
                            .sortedWith(compareBy({ if (it.key == "special") -1 else it.value.num ?: Int.MAX_VALUE }, { natKey(it.value.title) }))
                            .map { (k, c) ->
                                val qualities = c.qualities.values.sortedBy { qualityRank(it.label) }
                                    .map { q -> Quality(q.label, q.hits.sortedBy { natKey(it.channel.name) }) }
                                val title = if (k == "special" && REAL_4K in c.qualities) "${b.label} $REAL_4K و HDR" else c.title
                                val node = ChannelNode("${s.label}\u0001${b.label}\u0001$title", title, if (k == "special") SPECIAL_NUM else c.num, qualities)
                                all[node.key] = node
                                node
                            }
                        Brand(b.label, channels)
                    }
                Section(s.label, brands)
            }
        return sections to all
    }

/** A colour per server so every quality shows which server it is at a glance. */
private val SERVER_COLORS = listOf(
    Color(0xFF4BB3D4), Color(0xFF57C98A), Color(0xFFB38BF0),
    Color(0xFFE0863C), Color(0xFFE5894D), Color(0xFF8AA4FF), Color(0xFFD98AC0),
)

/** The open folders, remembered across leaving the screen (player, other tabs). */
private object FolderNav { var stack: List<Level> = listOf(Level.Root) }

/**
 * The refresh button of the IPTV pages: every account's lists downloaded again, then the live folders built again from
 * them. Runs on its own (leaving the page does not stop it); the pages reopen their lists when [done] changes.
 */
object IptvReload {
    val running = kotlinx.coroutines.flow.MutableStateFlow(false)
    val done = kotlinx.coroutines.flow.MutableStateFlow(0L)
    private val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.IO)

    fun start(api: XtreamApi, accounts: List<XtreamAccount>, cacheFile: java.io.File?, context: android.content.Context) {
        val usable = accounts.filter { it.isComplete }
        if (usable.isEmpty() || !running.compareAndSet(false, true)) return
        val app = context.applicationContext
        scope.launch {
            var ok = false
            try {
                for (acc in usable) if (api.reloadAll(acc)) ok = true
                if (ok) folderBuildLock.withLock { buildAndCacheFolderTree(api, usable, cacheFile) }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (_: Exception) { /* what was saved stays */ }
            finally {
                running.value = false
                if (ok) done.value = System.currentTimeMillis()
                withContext(kotlinx.coroutines.NonCancellable + Dispatchers.Main) {
                    android.widget.Toast.makeText(app, if (ok) "تم تحديث القنوات والمجلدات" else "تعذّر التحديث، تأكد من الإنترنت والاشتراك", android.widget.Toast.LENGTH_SHORT).show()
                }
            }
        }
    }
}

/** The refresh button (a turning wheel while it works). */
@Composable
fun IptvReloadButton() {
    val container = appContainer()
    val context = LocalContext.current
    val running by IptvReload.running.collectAsStateWithLifecycle()
    val accounts by container.settings.xtreamAccounts.collectAsStateWithLifecycle()
    androidx.compose.material3.IconButton(
        modifier = Modifier.focusFrame(),
        enabled = !running,
        onClick = { IptvReload.start(container.xtream, accounts, container.liveFolderCache, context) },
    ) {
        if (running) androidx.compose.material3.CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = Gold)
        else androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.Filled.Refresh, contentDescription = "تحديث القنوات", tint = Gold)
    }
}

private sealed interface Level {
    data object Root : Level
    data object Favorites : Level
    data class SectionLevel(val section: Section) : Level
    data class BrandLevel(val section: Section, val brand: Brand) : Level
    data class ChannelLevel(val channel: ChannelNode) : Level
    data class QualityLevel(val channel: ChannelNode, val quality: Quality) : Level
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FolderLiveScreen() {
    val container = appContainer()
    val context = LocalContext.current
    val savedAccounts by container.settings.xtreamAccounts.collectAsStateWithLifecycle()
    val favorites by container.settings.folderFavorites.collectAsStateWithLifecycle()
    val accounts = remember(savedAccounts) { savedAccounts.filter { it.isComplete } }
    val colorOf = remember(accounts) { accounts.mapIndexed { i, a -> a.id to SERVER_COLORS[i % SERVER_COLORS.size] }.toMap() }
    val reloaded by IptvReload.done.collectAsStateWithLifecycle()
    val vm: FolderLiveViewModel = viewModel(key = "folderlive:${accounts.joinToString { it.id }}:$reloaded") {
        FolderLiveViewModel(container.xtream, accounts, container.liveFolderCache)
    }

    // Where you were (section ▸ channel ▸ quality) is kept for as long as the app runs: coming back from the player or
    // from another tab opens the same folder, and Back goes up one folder at a time.
    var stack by remember { mutableStateOf(FolderNav.stack) }
    LaunchedEffect(stack) { FolderNav.stack = stack }
    // After a refresh the folders are new ones: back to the first page.
    LaunchedEffect(reloaded) { if (reloaded > 0L && stack.size > 1) stack = listOf(Level.Root) }
    BackHandler(enabled = stack.size > 1) { stack = stack.dropLast(1) }

    if (vm.loading && vm.sections.isEmpty()) { CenteredLoading(); return }
    if (vm.error != null && vm.sections.isEmpty()) { MessageBox(vm.error.orEmpty(), actionLabel = "حاول مرة ثانية", onAction = vm::load); return }

    val accent = MaterialTheme.colorScheme.primary
    val hiddenKeys = rememberHiddenKeys()
    fun push(l: Level) { stack = stack + l }
    fun fav(k: String) = container.settings.toggleFolderFavorite(k)

    fun play(hit: LiveHit, siblings: List<LiveHit>) {
        container.settings.addXtreamRecent(hit.channel.id)
        val items = siblings.map { h ->
            QueueItem(
                container.xtream.playUrls(h.channel, h.account),
                WatchEntry.live(h.channel, h.account),
                h.channel.num ?: 1,
                h.channel,
                httpHeaders = emptyMap(),
            )
        }
        PlayerActivity.start(context, items, siblings.indexOf(hit).coerceAtLeast(0))
    }

    fun openQuality(ch: ChannelNode, q: Quality, go: (Level) -> Unit) {
        if (q.hits.size <= 1) play(q.hits.first(), q.hits) else go(Level.QualityLevel(ch, q))
    }

    Column(Modifier.fillMaxSize()) {
        val crumbs = buildList {
            add("المباشر")
            stack.drop(1).forEach {
                add(
                    when (it) {
                        Level.Favorites -> "المفضلة"
                        is Level.SectionLevel -> it.section.label
                        is Level.BrandLevel -> it.brand.label
                        is Level.ChannelLevel -> it.channel.title
                        is Level.QualityLevel -> it.quality.label
                        Level.Root -> ""
                    },
                )
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (stack.size > 1) {
                TextButton(onClick = { stack = stack.dropLast(1) }, modifier = Modifier.focusFrame()) { Text("‹ رجوع", color = accent) }
                Spacer(Modifier.width(8.dp))
            }
            Text(crumbs.joinToString("  ‹  "), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            IptvReloadButton()
        }
        fun isFolder(l: Level) = l is Level.Root || l is Level.Favorites || l is Level.SectionLevel
        val left = stack.last { isFolder(it) }
        val right = stack.lastOrNull { !isFolder(it) }
        // From the folder pane a folder opens inside it; a group or channel opens in the right pane.
        fun fromLeft(l: Level) { stack = stack.filter { isFolder(it) } + l }
        fun fromRight(l: Level) { stack = stack + l }

        fun LazyListScope.levelItems(level: Level, go: (Level) -> Unit) {
            when (level) {
                Level.Root -> {
                    if (favorites.isNotEmpty()) item { FolderRow("⭐ المفضلة", "${favorites.size} مفضّلة") { go(Level.Favorites) } }
                    items(vm.sections) { s -> FolderRow(s.label, "${s.brands.size} مجموعة") { go(Level.SectionLevel(s)) } }
                }
                Level.Favorites -> {
                    if (favorites.isEmpty()) item { Text("لا توجد مفضّلة بعد. اضغط مطولاً على أي مجموعة أو قناة أو جودة لإضافتها.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    // Walked in tree order, so favourites stay sorted the same way as the folders.
                    vm.sections.forEach { s ->
                        s.brands.forEach { b ->
                            val bk = brandFav(s, b)
                            if (bk in favorites) item(key = bk) { FolderRow(b.label, "${b.channels.size} قناة · ${s.label}", favorite = true, onLong = { fav(bk) }) { go(Level.BrandLevel(s, b)) } }
                            b.channels.forEach { ch ->
                                val ck = channelFav(ch)
                                if (ck in favorites) item(key = ck) { ChannelRow(ch, colorOf, favorite = true, onClick = { go(Level.ChannelLevel(ch)) }, onLong = { fav(ck) }) }
                                ch.qualities.forEach { q ->
                                    val qk = qualityFav(ch, q)
                                    if (qk in favorites) item(key = qk) { QualityRow(q, colorOf, accent, favorite = true, onLong = { fav(qk) }) { openQuality(ch, q, go) } }
                                }
                            }
                        }
                    }
                }
                is Level.SectionLevel -> items(level.section.brands) { b ->
                    val bk = brandFav(level.section, b)
                    FolderRow(b.label, "${b.channels.size} قناة", favorite = bk in favorites, onLong = { fav(bk) }) { go(Level.BrandLevel(level.section, b)) }
                }
                is Level.BrandLevel -> items(level.brand.listed()) { ch ->
                    val ck = channelFav(ch)
                    ChannelRow(ch, colorOf, favorite = ck in favorites, onClick = { go(Level.ChannelLevel(ch)) }, onLong = { fav(ck) })
                }
                is Level.ChannelLevel -> items(level.channel.withSpecial(vm.allChannels).without(hiddenKeys).qualities) { q ->
                    val qk = qualityFav(level.channel, q)
                    QualityRow(q, colorOf, accent, favorite = qk in favorites, onLong = { fav(qk) }) { openQuality(level.channel, q, go) }
                }
                is Level.QualityLevel -> {
                    val shown = level.quality.without(hiddenKeys)
                    items(shown.hits) { hit ->
                        ServerRow(hit, colorOf[hit.account.id] ?: accent, accent, onHide = { hideServer(context, container.settings, hit) }) { play(hit, shown.hits) }
                    }
                }
            }
        }

        val folderWidth = (LocalConfiguration.current.screenWidthDp.dp * 0.45f).coerceIn(140.dp, 360.dp)
        // Right-to-left: the first child sits on the right, so the folders end up on the left.
        Row(Modifier.fillMaxSize().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            LazyColumn(
                Modifier.weight(1f).fillMaxHeight(),
                contentPadding = PaddingValues(vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (right == null) {
                    item { Text("اختر مجموعة من اليسار", Modifier.padding(12.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
                } else {
                    levelItems(right, ::fromRight)
                }
            }
            LazyColumn(
                Modifier.width(folderWidth).fillMaxHeight(),
                contentPadding = PaddingValues(vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                levelItems(left, ::fromLeft)
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RowCard(onClick: () -> Unit, onLong: (() -> Unit)? = null, content: @Composable RowScope.() -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(scheme.surfaceVariant.copy(alpha = 0.5f))
            .focusFrame(RoundedCornerShape(12.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLong),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(11.dp), content = content)
    }
}

@Composable
private fun FolderRow(title: String, subtitle: String, favorite: Boolean = false, onLong: (() -> Unit)? = null, onClick: () -> Unit) {
    RowCard(onClick, onLong) {
        if (favorite) Text("⭐", fontSize = 13.sp)
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
        }
        Text("‹", color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun ServerDots(hits: List<LiveHit>, colorOf: Map<String, Color>) {
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        hits.map { it.account.id }.distinct().take(5).forEach { id ->
            Box(Modifier.size(8.dp).clip(RoundedCornerShape(50)).background(colorOf[id] ?: Color.Gray))
        }
    }
}

@Composable
private fun ChannelRow(ch: ChannelNode, colorOf: Map<String, Color>, favorite: Boolean, onClick: () -> Unit, onLong: () -> Unit) {
    val hits = ch.qualities.flatMap { it.hits }
    RowCard(onClick, onLong) {
        if (favorite) Text("⭐", fontSize = 13.sp)
        Column(Modifier.weight(1f)) {
            Text(ch.title, fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                Text("${ch.qualities.size} جودة", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
                ServerDots(hits, colorOf)
            }
        }
        Text("‹", color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun QualityRow(q: Quality, colorOf: Map<String, Color>, accent: Color, favorite: Boolean = false, onLong: (() -> Unit)? = null, onClick: () -> Unit) {
    val single = q.hits.size <= 1
    RowCard(onClick, onLong) {
        if (favorite) Text("⭐", fontSize = 13.sp)
        Box(Modifier.clip(RoundedCornerShape(7.dp)).background(accent).padding(horizontal = 9.dp, vertical = 3.dp)) {
            Text(q.label, color = MaterialTheme.colorScheme.onPrimary, fontWeight = FontWeight.Bold, fontSize = 12.sp)
        }
        Column(Modifier.weight(1f)) {
            Text("جودة ${q.label}", fontWeight = FontWeight.Bold, fontSize = 15.sp)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                Text(if (single) "سيرفر واحد" else "${q.hits.size} تغذية", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
                ServerDots(q.hits, colorOf)
            }
        }
        Text(if (single) "▶" else "‹", color = if (single) accent else MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** A hidden server: «accountId\u0001channelId»; the saved entry adds «\u0001server · name» for the settings list. */
private fun hideKey(h: LiveHit) = "${h.account.id}\u0001${h.channel.id}"
private fun Quality.without(hidden: Set<String>) = if (hidden.isEmpty()) this else copy(hits = hits.filter { hideKey(it) !in hidden })
private fun ChannelNode.without(hidden: Set<String>) =
    if (hidden.isEmpty()) this else copy(qualities = qualities.map { it.without(hidden) }.filter { it.hits.isNotEmpty() })

@Composable
private fun rememberHiddenKeys(): Set<String> {
    val hidden by appContainer().settings.hiddenChannels.collectAsStateWithLifecycle()
    return remember(hidden) { hidden.map { it.substringBeforeLast('\u0001') }.toSet() }
}

private fun hideServer(context: android.content.Context, settings: com.alyoushw.watchhub.data.SettingsStore, hit: LiveHit) {
    val entry = hideKey(hit) + "\u0001" + hit.account.label + " · " + deSuper(hit.channel.name).replace('\u0001', ' ')
    settings.setHiddenChannels(settings.hiddenChannels.value + entry)
    android.widget.Toast.makeText(context, "انشال · ترجعه من الإعدادات ← حسابات IPTV", android.widget.Toast.LENGTH_SHORT).show()
}

@Composable
private fun ServerRow(hit: LiveHit, color: Color, accent: Color, onHide: (() -> Unit)? = null, onClick: () -> Unit) {
    // The hide button sits beside the row, not inside it, so the TV remote reaches both.
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.weight(1f)) {
            RowCard(onClick) {
                Box(Modifier.clip(RoundedCornerShape(50)).background(color.copy(alpha = 0.18f)).padding(horizontal = 10.dp, vertical = 3.dp)) {
                    Text(hit.account.label, color = color, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                }
                Column(Modifier.weight(1f)) {
                    Text(deSuper(hit.channel.name), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Text("▶", color = accent)
            }
        }
        if (onHide != null) Box(
            Modifier.size(38.dp).focusFrame(CircleShape).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)).clickable(onClick = onHide),
            contentAlignment = Alignment.Center,
        ) {
            androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.Outlined.Delete, contentDescription = "إخفاء هذا السيرفر", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(19.dp))
        }
    }
}

/** Settings ▸ IPTV: the servers hidden from the lists, each can be brought back. */
@Composable
internal fun HiddenChannelsSection() {
    val settings = appContainer().settings
    val hidden by settings.hiddenChannels.collectAsStateWithLifecycle()
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("القنوات المخفية (${hidden.size})", fontWeight = FontWeight.Bold, fontSize = 16.sp)
        if (hidden.isEmpty()) Text("ما فيه شي مخفي. زر السلة جنب أي سيرفر في المباشر يخفيه من كل أجهزتك.", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        hidden.sorted().forEach { e ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(e.substringAfterLast('\u0001'), Modifier.weight(1f), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                androidx.compose.material3.OutlinedButton(modifier = Modifier.focusFrame(), onClick = { settings.setHiddenChannels(settings.hiddenChannels.value - e) }) { Text("رجّعها") }
            }
        }
        if (hidden.size > 1) androidx.compose.material3.OutlinedButton(modifier = Modifier.focusFrame(), onClick = { settings.setHiddenChannels(emptySet()) }) { Text("رجّع الكل") }
    }
}

/**
 * The channel that carries a match (e.g. «ثمانية 2», «beIN SPORTS 5»), opened exactly like the live folders:
 * its qualities (4K, FHD, HD, SD) first, then the servers/feeds of the quality you pick. When the channel is not in your
 * accounts' folders, [fallback] shows the plain search instead.
 */
@Composable
internal fun CarrierFolder(
    carrier: String, onPlayed: () -> Unit, fallback: @Composable () -> Unit,
    /** Inside the player: the picked server's list is played there (no second player on top). */
    onPlay: ((List<QueueItem>, Int) -> Unit)? = null,
) {
    val container = appContainer()
    val context = LocalContext.current
    val saved by container.settings.xtreamAccounts.collectAsStateWithLifecycle()
    val accounts = remember(saved) { saved.filter { it.isComplete } }
    val colorOf = remember(accounts) { accounts.mapIndexed { i, a -> a.id to SERVER_COLORS[i % SERVER_COLORS.size] }.toMap() }
    var loaded by remember(carrier, accounts) { mutableStateOf(false) }
    // The carrying channel and the same channel under the other names that show beIN (ألوان, TOD, سولو), same number.
    var nodes by remember(carrier, accounts) { mutableStateOf<List<ChannelNode>>(emptyList()) }
    var chosen by remember(carrier, accounts) { mutableStateOf(0) }
    val node = nodes.getOrNull(chosen)
    var picked by remember(carrier, accounts) { mutableStateOf<Quality?>(null) }

    LaunchedEffect(carrier, accounts) {
        val key = accountsKey(accounts)
        val num = numberOf(stripFeedPrefix(deSuper(carrier)))
        val brand = canonicalBrand(carrier)
        val family = if (brand in BEIN_FAMILY) listOf(brand) + BEIN_FAMILY.filter { it != brand } else listOf(brand)
        fun pickOne(tree: Map<String, ChannelNode>?, b: String): ChannelNode? {
            val same = tree?.values?.filter { it.number == num && it.key.split('\u0001').getOrNull(1) == b }.orEmpty()
            if (same.size <= 1) return same.firstOrNull()?.withSpecial(tree.orEmpty())
            // The same channel filed in two sections on different servers (with «sport» on one, without on another): one folder.
            val main = same.firstOrNull { it.key.startsWith("رياضة\u0001") } ?: same.first()
            val merged = same.flatMap { it.qualities }.groupBy { it.label }
                .map { (label, qs) -> Quality(label, qs.flatMap { it.hits }.distinctBy { it.key }) }
                .sortedBy { qualityRank(it.label) }
            return main.copy(qualities = merged).withSpecial(tree.orEmpty())
        }
        fun pick(tree: Map<String, ChannelNode>?): List<ChannelNode> = if (num == null) listOfNotNull(pickOne(tree, brand)) else family.mapNotNull { pickOne(tree, it) }
        // After the app was closed: the small saved sports part opens at once (the whole tree took ~6 s on a TV).
        val quick = folderCache?.takeIf { it.key == key }?.all ?: withContext(Dispatchers.IO) { loadSportsDisk(container.liveFolderCache, key) }
        nodes = pick(quick)
        if (nodes.isEmpty()) {
            // Being read ahead already: wait for it instead of reading the same file a second time.
            if (folderCache?.key != key) try { folderPrewarm?.await() } catch (c: kotlinx.coroutines.CancellationException) { throw c } catch (_: Exception) {}
            val tree = folderCache?.takeIf { it.key == key }?.all
                ?: withContext(Dispatchers.IO) { loadFolderDisk(container.liveFolderCache, key) }?.all
                ?: runCatching { loadFolderTree(container.xtream, accounts, container.liveFolderCache)?.second }.getOrNull()
            nodes = pick(tree)
        }
        loaded = true
    }

    val accent = MaterialTheme.colorScheme.primary
    fun play(hit: LiveHit, siblings: List<LiveHit>) {
        container.settings.addXtreamRecent(hit.channel.id)
        val items = siblings.map { h ->
            QueueItem(
                container.xtream.playUrls(h.channel, h.account), WatchEntry.live(h.channel, h.account), h.channel.num ?: 1, h.channel,
                httpHeaders = emptyMap(),
            )
        }
        onPlayed()
        if (onPlay != null) onPlay(items, siblings.indexOf(hit).coerceAtLeast(0))
        else PlayerActivity.start(context, items, siblings.indexOf(hit).coerceAtLeast(0))
    }

    val hiddenKeys = rememberHiddenKeys()
    val n = node?.without(hiddenKeys)
    when {
        !loaded -> PrepProgressInline()
        n == null -> fallback()
        else -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (nodes.size > 1) {
                val first = remember { FocusRequester() }
                LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    nodes.forEachIndexed { i, c ->
                        val sel = i == chosen
                        Row(
                            Modifier.then(if (i == 0) Modifier.focusRequester(first) else Modifier).focusFrame(RoundedCornerShape(12.dp))
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (sel) accent.copy(alpha = 0.18f) else MaterialTheme.colorScheme.surfaceContainerHigh)
                                .border(1.5.dp, if (sel) accent else Color.Transparent, RoundedCornerShape(12.dp))
                                .clickable { chosen = i; picked = null }.padding(horizontal = 14.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(c.title, fontWeight = FontWeight.Bold, fontSize = 15.sp, color = if (sel) accent else MaterialTheme.colorScheme.onSurface, maxLines = 1)
                            Text("${c.qualities.sumOf { it.hits.size }}", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
            // The chosen chip already names the channel; only a single one (no chips) needs its title.
            if (nodes.size <= 1 || picked != null) Text("\u2068${n.title}\u2069" + (picked?.let { "  ·  \u2068${it.label}\u2069" } ?: ""), fontWeight = FontWeight.Bold, fontSize = 14.sp)
            val q = picked?.without(hiddenKeys)
            LazyColumn(Modifier.heightIn(max = (LocalConfiguration.current.screenHeightDp - 190f).coerceIn(150f, 560f).dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (q == null) {
                    items(n.qualities) { ql -> QualityRow(ql, colorOf, accent) { if (ql.hits.size <= 1) play(ql.hits.first(), ql.hits) else picked = ql } }
                } else {
                    item { TextButton(onClick = { picked = null }, modifier = Modifier.focusFrame()) { Text("‹ الجودات", color = accent) } }
                    items(q.hits) { hit -> ServerRow(hit, colorOf[hit.account.id] ?: accent, accent, onHide = { hideServer(context, container.settings, hit) }) { play(hit, q.hits) } }
                }
            }
        }
    }
}

// Compiled once (used for every channel of every account).
private val FlDigits = Regex("\\d+")
private val FlUnwanted = Regex("\\b(fr|tk|tr)\\b")
private val FlFeedPrefix = Regex("^\\s*[\\p{L}0-9]{1,6}\\s*:\\s*")
private val FlBeinNum = Regex("\\bbe?in\\b\\s*\\d")
/** The names that show beIN's channels under the same numbers. */
private val BEIN_FAMILY = listOf("beIN Sport", "ألوان", "TOD", "سولو")
private val FlTod = Regex("(?<![a-z])tod(?![a-z])")
private val FlQualNum = Regex("(?i)\\b(4k|8k|uhd|fhd|hd|sd|raw|hevc|h265|hdr|50fps|60fps)\\b")
private val FlNonWord = Regex("[^\\p{L}\\p{Nd}]+")
private val FlBrackets = Regex("[(\\[{][^)\\]}]*[)\\]}]")
private val FlQual = Regex("(?i)\\b(4k|8k|uhd|fhd|hd|sd|raw|hevc|h265|hdr)\\b")
private val FlSpaces = Regex("\\s+")
