package com.alyoushw.watchhub.player

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.alyoushw.watchhub.data.WatchEntry
import com.alyoushw.watchhub.data.XtreamAccount
import com.alyoushw.watchhub.data.XtreamApi
import com.alyoushw.watchhub.data.XtreamItem
import com.alyoushw.watchhub.data.XtreamKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** One thing the player can play: its links (tried in order) and its history entry. */
@kotlinx.serialization.Serializable
data class QueueItem(
    val urls: List<String>,
    val entry: WatchEntry,
    /** For channels: the number to show ("12"), when known. */
    val number: Int? = null,
    /** For channels: the item itself (used to find the same channel in other accounts). */
    val channel: XtreamItem? = null,
    val subtitles: List<com.alyoushw.watchhub.data.SourceSubtitle> = emptyList(),
    val mimeType: String? = null,
    /** Ephemeral provider session headers; never persisted in viewing history. */
    val httpHeaders: Map<String, String> = emptyMap(),
    /** Temporary web sessions must not be saved as permanent/replayable stream sources. */
    val recordHistory: Boolean = true,
)

/**
 * What the player goes through: the channels of the list it was opened from (left/right switch
 * channel), or a series' episodes (for "الحلقة الجاية"). Handed over in memory: lists can hold
 * thousands of channels, too many for an Intent.
 */
object PlayerQueue {
    var items: List<QueueItem> = emptyList()
    var index: Int = 0
}

/** Another source for the same channel: same name and quality, from any account. */
data class ChannelSource(val label: String, val account: String, val item: QueueItem)

/** What the player screen shows and reacts to; the activity changes it as playback moves. */
class PlayerSession {
    var title by mutableStateOf("")
    var subtitle by mutableStateOf<String?>(null)
    /** For channels: which IPTV account it plays from ("Strong", "Vulture"…), shown after the name. */
    var source by mutableStateOf<String?>(null)
    /** The account's place among the accounts: its colour, the same as in the server lists. */
    var sourceIndex by mutableStateOf(0)
    var live by mutableStateOf(false)
    var number by mutableStateOf<Int?>(null)
    var hasPrevious by mutableStateOf(false)
    var hasNext by mutableStateOf(false)
    /** "الحلقة الجاية" card: the next episode's name, and seconds left before it starts by itself. */
    var upNext by mutableStateOf<String?>(null)
    var upNextSeconds by mutableIntStateOf(0)
    /** Set while left/right go through the same channel's sources (not the list it came from). */
    var filter by mutableStateOf<String?>(null)
    /** "تخطي المقدمة" is shown while this is set (the label on the button). */
    var skipIntroLabel by mutableStateOf<String?>(null)
    /** The video keeps stopping to load: the "النت بطيء" card shows (with this explanation). */
    var slowNet by mutableStateOf<String?>(null)
    /** Loading ahead before going on: (ms ready, ms wanted). */
    var preloading by mutableStateOf<Pair<Long, Long>?>(null)
    /** "تلقائي دايماً": load ahead by itself whenever it starts to stall. */
    var autoPreload by mutableStateOf(false)
    var preparingSource by mutableStateOf(false)
    /** What the preparing step is doing now («نبحث في فاصل…»). */
    var sourceStatus by mutableStateOf<String?>(null)
    var sourceProgress by mutableStateOf<Float?>(null)
    var sourceQualities by mutableStateOf<List<Pair<String, String>>>(emptyList())
    var sourceQuality by mutableStateOf<String?>(null)
    var sourceMessage by mutableStateOf<String?>(null)
    /** Live channels: play the direct .ts link instead of .m3u8 (HLS shows only one audio track of each kind; the .ts link shows them all). */
    var moreAudio by mutableStateOf<(() -> Unit)?>(null)
    /** Live IPTV channels: go back [minutes] from the provider's archive (0 = back to live). */
    var rewind by mutableStateOf<((Int) -> Unit)?>(null)
    /** How far behind live it plays now (minutes, 0 = live). */
    var rewindMin by mutableIntStateOf(0)
    /** «مباراة ثانية»: the channels of this list (name, link) to pick the second one from. */
    var secondChoices by mutableStateOf<List<Pair<String, String>>>(emptyList())
}

/**
 * Where a series' opening and closing credits are, learned from what the user does:
 * pressing "تخطي المقدمة" (and adjusting after) teaches the intro; pressing "الحلقة الجاية"
 * early teaches how long the end credits are. Kept per series, on the device.
 */
class SeriesMarks(context: Context) {
    private val prefs = context.getSharedPreferences("series_marks", Context.MODE_PRIVATE)

    /** Set by the account sync: a learned intro/credits applies on every device. */
    var onChange: ((String) -> Unit)? = null

    /** Every intro place learned for this show (up to 4: a show can have more than one), most seen first. */
    fun intros(series: String): List<IntroMark> = parseIntros(prefs.getString("intro:$series", null))

    /** Adds what was just learned to the show's places: the same place (within 5 s) counts once more, a new one is kept beside them. */
    fun learnIntro(series: String, start: Long, end: Long) {
        if (end <= start) return
        val all = mergeIntro(intros(series), start, end)
        prefs.edit().putString("intro:$series", encodeIntros(all)).putLong("introAt:$series", System.currentTimeMillis()).apply()
        onChange?.invoke(series)
    }

    /** The intro moved in an episode (the user skipped it by hand elsewhere): the button stays offered through the opening minutes. */
    fun introVaries(series: String): Boolean = prefs.getBoolean("introVaries:$series", false)
    fun setIntroVaries(series: String, on: Boolean) { prefs.edit().putBoolean("introVaries:$series", on).apply() }

    /** How long before the end the credits start, in ms: the middle of the last 5 learned (one odd press does not move it), or null. */
    fun credits(series: String): Long? {
        val list = creditsList(series)
        return if (list.isNotEmpty()) middle(list) else prefs.getLong("credits:$series", -1).takeIf { it > 0 }
    }

    private fun creditsList(series: String): List<Long> =
        prefs.getString("creditsList:$series", null)?.split(',')?.mapNotNull { it.toLongOrNull() }.orEmpty()

    fun setCredits(series: String, remainingMs: Long) {
        if (remainingMs in 10_000..240_000) {
            val list = (creditsList(series).ifEmpty { listOfNotNull(prefs.getLong("credits:$series", -1).takeIf { it > 0 }) } + remainingMs).takeLast(5)
            prefs.edit().putString("creditsList:$series", list.joinToString(",")).putLong("credits:$series", middle(list))
                .putLong("creditsAt:$series", System.currentTimeMillis()).apply()
            onChange?.invoke(series)
        }
    }

    // ---- account sync ----
    fun seriesKeys(): Set<String> = prefs.all.keys.filter { !it.startsWith("creditsList:") }.mapNotNull { k ->
        listOf("intro:", "credits:").firstOrNull { k.startsWith(it) }?.let { k.removePrefix(it) }
    }.toSet()

    class Record(val intro: String?, val introAt: Long, val credits: Long, val creditsAt: Long)

    fun record(series: String) = Record(
        prefs.getString("intro:$series", null), prefs.getLong("introAt:$series", 0),
        prefs.getLong("credits:$series", -1), prefs.getLong("creditsAt:$series", 0),
    )

    /** Applies a learned mark from another device when it is newer. Returns true if anything changed. */
    fun applyRemote(series: String, intro: String?, introAt: Long, credits: Long, creditsAt: Long): Boolean {
        val e = prefs.edit(); var changed = false
        if (intro != null && introAt > prefs.getLong("introAt:$series", 0)) {
            e.putString("intro:$series", intro).putLong("introAt:$series", introAt); changed = true
        }
        if (credits > 0 && creditsAt > prefs.getLong("creditsAt:$series", 0)) {
            e.putLong("credits:$series", credits).putLong("creditsAt:$series", creditsAt); changed = true
        }
        if (changed) e.apply()
        return changed
    }
}

/** One place a show's intro was learned: from [start] to [end] (ms), seen [count] times. */
data class IntroMark(val start: Long, val end: Long, val count: Int = 1) {
    /** Where the skip button is offered: from 3 s before it starts to 5 s before it ends. */
    fun offersAt(pos: Long) = pos in (start - 3_000)..(end - 5_000)
}

/** «s,e» (older apps) or «s,e,n;s,e,n» → the places, most seen first; anything unreadable is skipped. */
fun parseIntros(text: String?): List<IntroMark> = text.orEmpty().split(';').mapNotNull { part ->
    val n = part.split(',').mapNotNull { it.trim().toLongOrNull() }
    if (n.size < 2 || n[1] <= n[0] || n[0] < 0) null else IntroMark(n[0], n[1], n.getOrNull(2)?.toInt()?.coerceAtLeast(1) ?: 1)
}.sortedByDescending { it.count }

fun encodeIntros(list: List<IntroMark>): String = list.joinToString(";") { "${it.start},${it.end},${it.count}" }

/**
 * Adds a learned intro: a place within 5 s of a known one (start and end) is that one seen again (moved to the new
 * numbers); else a new place. At most 4 kept: a 5th drops the least seen (the older of equals).
 */
fun mergeIntro(list: List<IntroMark>, start: Long, end: Long): List<IntroMark> {
    val same = list.indexOfFirst { kotlin.math.abs(it.start - start) <= 5_000 && kotlin.math.abs(it.end - end) <= 5_000 }
    val out = list.toMutableList()
    if (same >= 0) out[same] = IntroMark(start, end, (out[same].count + 1).coerceAtMost(1000))
    else {
        if (out.size >= 4) out.removeAt(out.indices.minByOrNull { i -> out[i].count * 10 + i } ?: 0)
        out.add(IntroMark(start, end, 1))
    }
    return out.sortedByDescending { it.count }
}

/** The middle value (the lower of the two middles for an even count). */
fun middle(list: List<Long>): Long = list.sorted()[(list.size - 1) / 2]

/**
 * Each account's live channels grouped by [channelKey], built once (off the main thread) and kept,
 * so "نفس القناة في حسابات ثانية" answers at once after the first time.
 */
object ChannelIndex {
    private val cache = mutableMapOf<String, Map<String, List<XtreamItem>>>()
    private val lock = Mutex()

    private val flat = java.util.concurrent.ConcurrentHashMap<String, Pair<Map<String, List<XtreamItem>>, List<XtreamItem>>>()

    /** Every live channel of the account (the index flattened), the same list each time while the index is the same. */
    suspend fun channels(api: XtreamApi, account: XtreamAccount): List<XtreamItem> {
        val map = of(api, account)
        val k = "${account.host}|${account.username}"
        flat[k]?.let { (m, l) -> if (m === map) return l }
        val l = map.values.flatten()
        flat[k] = map to l
        return l
    }

    suspend fun of(api: XtreamApi, account: XtreamAccount): Map<String, List<XtreamItem>> {
        val k = "${account.host}|${account.username}"
        lock.withLock { cache[k]?.let { return it } }
        val list = api.all(XtreamKind.LIVE, account)
        val map = withContext(Dispatchers.Default) { list.groupBy { channelKey(it.name) } }
        lock.withLock { cache[k] = map }
        return map
    }
}

/**
 * A looser key for finding the same channel under different spellings ("beIN SPORTS 1", "beIN 1", "بي ان سبورت 1" → "bein1").
 * Used to gather every source of one channel from all the accounts.
 */
fun matchKey(name: String): String {
    // Arabic-Indic digits (١ ٢ ٣) count as 1 2 3, and tiny modifier letters ("ᴿᴬᵂ") are dropped.
    val plain = name.map { c -> if (c in '\u0660'..'\u0669') ('0' + (c - '\u0660')) else if (c in '\u06F0'..'\u06F9') ('0' + (c - '\u06F0')) else c }
        .filter { Character.getType(it) != Character.MODIFIER_LETTER.toInt() }.joinToString("")
    var k = channelKey(plain)
    k = k.replace(ReBayan, "bein").replace(ReBein, "bein").replace(ReBn, "bein")
    // Thmanyah is written many ways in provider lists: Thmanyah, Thamanya, Thamaniya, ثمانية.
    k = k.replace(ReThmanyah, "thmanyah").replace("ثمانيه", "thmanyah")
    return k.replace("sports", "").replace("sport", "").replace("سبورتس", "").replace("سبورت", "")
}

/** Lower is better: 4K, then FHD, HD, anything unlabelled, and SD last. */
fun channelQualityOrder(name: String): Int {
    val t = qualityTags(name)
    return when {
        "4k" in t || "8k" in t -> 0
        "fhd" in t -> 1
        "hd" in t || "hdr" in t -> 2
        "sd" in t || "low" in t -> 4
        else -> 3
    }
}

/** Quality words in channel names ("MBC 1 4K", "MBC1 FHD", "beIN 1 RAW"). */
private val QualityWords = listOf("4k", "uhd", "8k", "fhd", "hd", "hdr", "sd", "raw", "hevc", "h265", "50fps", "60fps", "low")

/** The quality tags of a channel name, e.g. {"4k"} or {"raw","fhd"}. */
fun qualityTags(name: String): Set<String> {
    val words = name.lowercase().split(ReNonWord).toSet()
    val tags = QualityWords.filter { it in words }.toMutableSet()
    if ("uhd" in tags) { tags.remove("uhd"); tags.add("4k") }
    if ("h265" in tags) { tags.remove("h265"); tags.add("hevc") }
    return tags
}

/** The channel itself without prefixes, quality words or symbols: "AR| MBC 1 4K ᴿᴬᵂ" → "mbc1". */
fun channelKey(name: String): String {
    var t = name.lowercase()
        .replace(RePrefix, "")
        .replace(ReBrackets, " ")
    val words = t.split(ReNonWord).filter { it.isNotBlank() && it !in QualityWords }
    t = words.joinToString("")
    return t
        .replace('أ', 'ا').replace('إ', 'ا').replace('آ', 'ا').replace('ة', 'ه').replace('ى', 'ي')
}

// Compiled once: these run over tens of thousands of channel names.
private val ReBayan = Regex("^بيان")
private val ReBein = Regex("^بين")
private val ReBn = Regex("^bn(?=\\d)")
private val ReThmanyah = Regex("^th?a?m[ae]?n(?:iy|i|y)a?h?")
private val ReNonWord = Regex("[^\\p{L}\\p{Nd}]+")
private val RePrefix = Regex("^\\s*(\\[[^\\]]*\\]|\\|[^|]{1,6}\\||[a-z]{2,3}\\s*[|:]\\s*|[a-z]{2,3}\\s+-\\s+)")
private val ReBrackets = Regex("[(\\[{][^)\\]}]*[)\\]}]")
