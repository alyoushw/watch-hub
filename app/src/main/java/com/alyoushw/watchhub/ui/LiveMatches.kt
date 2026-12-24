package com.alyoushw.watchhub.ui

import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.flow.first

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.alyoushw.watchhub.data.LiveMatch
import com.alyoushw.watchhub.data.ScoresApi
import com.alyoushw.watchhub.data.WatchEntry
import com.alyoushw.watchhub.data.XtreamItem
import com.alyoushw.watchhub.player.ChannelIndex
import com.alyoushw.watchhub.player.PlayerActivity
import com.alyoushw.watchhub.player.QueueItem
import com.alyoushw.watchhub.player.channelQualityOrder
import com.alyoushw.watchhub.player.matchKey
import com.alyoushw.watchhub.player.qualityTags
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** The channel group last used for each league, so it comes first next time (kept on this device). */
private object MatchPrefs {
    fun get(c: Context, league: String): String? = c.getSharedPreferences("match_prefs", Context.MODE_PRIVATE).getString(league, null)
    fun set(c: Context, league: String, key: String) { c.getSharedPreferences("match_prefs", Context.MODE_PRIVATE).edit().putString(league, key).apply() }
}

/** The broadcaster families: what to look for in the channel names of your accounts (names are written many ways). */
private val FAMILIES = mapOf(
    "ثمانية" to listOf("thmanyah", "thamanya", "thamaniya", "thmania", "tmanyah", "ثمانية", "ثمانيه"),
    "bein" to listOf("bein", "بي ان", "بي إن", "بين سبورت"),
)

@kotlinx.serialization.Serializable
private data class FoundChannel(val account: String, val item: XtreamItem)
private val foundChannelsSerializer = kotlinx.serialization.builtins.ListSerializer(FoundChannel.serializer())

private data class SourceGroup(val key: String, val title: String, val sources: List<Source>)
/** A channel with its comparison keys worked out once (thousands of channels: never redo it on the screen thread). */
private class Source(val account: com.alyoushw.watchhub.data.XtreamAccount, val channel: XtreamItem) {
    val lname: String = channel.name.lowercase()
    val key: String = matchKey(channel.name)
    /** Quality rank (4K first), worked out once instead of inside every sort. */
    val order: Int by lazy(LazyThreadSafetyMode.NONE) { channelQualityOrder(channel.name) }
}

/** The keyed sources of each account, kept while the account's channel list is the same: reopening the sources is instant. */
/** The match sources made ready in the background at start (channels of every account, keyed), so a match's sources show at once. */
/** One gathering of the match sources at a time: the sources window opened while the start-up one runs waits for it
 *  (then finds every account ready) instead of gathering the same channels beside it, which ran the memory out. */
internal val matchSourcesLock = kotlinx.coroutines.sync.Mutex()

internal suspend fun warmMatchSources(api: com.alyoushw.watchhub.data.XtreamApi, accounts: List<com.alyoushw.watchhub.data.XtreamAccount>) = matchSourcesLock.withLock {
    val prep = PrepProgress.begin(accounts.size)
    try {
        for (acc in accounts) {
            PrepProgress.label(prep, acc.label)
            try {
                val channels = com.alyoushw.watchhub.player.ChannelIndex.channels(api, acc)
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { SourceCache.of(acc, channels) }
            } catch (c: kotlinx.coroutines.CancellationException) { throw c } catch (_: Exception) {}
            PrepProgress.step(prep)
        }
    } finally { PrepProgress.end(prep) }
}

private object SourceCache {
    private val map = java.util.concurrent.ConcurrentHashMap<String, Pair<List<XtreamItem>, List<Source>>>()
    init { com.alyoushw.watchhub.data.MemoryTrim.register { map.clear() } }
    fun of(acc: com.alyoushw.watchhub.data.XtreamAccount, channels: List<XtreamItem>): List<Source> {
        val k = "${acc.host}|${acc.username}"
        map[k]?.let { (list, src) -> if (list === channels) return src }
        val src = channels.map { Source(acc, it) }
        map[k] = channels to src
        return src
    }
}

/** Words of sports channels' names: these are kept on the phone so the sources show at once after a restart. */
private val SPORT_WORDS = listOf("sport", "سبورت", "bein", "بي ان", "بي إن", "ssc", "thmanyah", "thamanya", "thamaniya", "ثماني",
    "kass", "الكاس", "الكأس", "abu dhabi", "ابوظبي", "أبوظبي", "ابو ظبي", "أبو ظبي", "dubai", "دبي", "رياضي", "yas", "ad sport", "starzplay sport")

/** The sports channels of all accounts, saved after each gathering: used at once on the next start while the full lists load. */
private object SportsSnapshot {
    private fun file(c: Context) = java.io.File(c.filesDir, "match_sports.json")
    fun isSport(s: Source) = SPORT_WORDS.any { s.lname.contains(it) } || s.key.contains("bein") || s.key.contains("thmanyah")
    fun load(c: Context, accounts: List<com.alyoushw.watchhub.data.XtreamAccount>): List<Source> = try {
        val f = file(c)
        if (!f.exists()) emptyList() else kotlinx.serialization.json.Json.decodeFromString(foundChannelsSerializer, f.readText())
            .mapNotNull { x -> accounts.firstOrNull { it.id == x.account }?.let { Source(it, x.item) } }
    } catch (_: Exception) { emptyList() }
    fun save(c: Context, all: List<Source>) {
        try {
            val list = all.filter(::isSport).take(4000).map { FoundChannel(it.account.id, it.channel) }
            if (list.isNotEmpty()) file(c).writeText(kotlinx.serialization.json.Json.encodeToString(foundChannelsSerializer, list))
        } catch (_: Exception) {}
    }
}

/** Every source of every channel matching the search, gathered from all your accounts, grouped by channel. */
@Composable
internal fun MatchSourcesDialog(m: LiveMatch, onClose: () -> Unit) {
    val container = appContainer()
    val context = LocalContext.current
    val league = remember { ScoresApi.league(m.leagueSlug) }
    val keywords = remember { league?.keywords.orEmpty() }
    var query by remember { mutableStateOf(keywords.firstOrNull().orEmpty()) }
    // The channel(s) that really carry this match (Tifo / Kooora / Yallakora): the search goes by that channel's number, automatically.
    fun carrierNames(found: List<com.alyoushw.watchhub.data.TChannel>) = found
            .map { it.channel.trim() }.filter { it.isNotEmpty() && !it.startsWith("تطبيق") && !it.contains("app", true) && !it.contains("tv", true) || it.contains("beIN", true) }
            .distinctBy { matchKey(it) }
            .let { l -> l.filter { c -> l.none { o -> o !== c && matchKey(o).length > matchKey(c).length && matchKey(o).startsWith(matchKey(c)) } } }
    val knownCarriers = remember(m.id) { carrierNames(com.alyoushw.watchhub.data.MatchTv.known(m)) }
    var carriers by remember { mutableStateOf(knownCarriers) }
    var exact by remember { mutableStateOf(knownCarriers.firstOrNull()) }
    var carriersDone by remember { mutableStateOf(false) }
    LaunchedEffect(m.id) {
        val list = carrierNames(runCatching { com.alyoushw.watchhub.data.MatchTv.channels(m) }.getOrDefault(emptyList()))
        if (list.isNotEmpty()) carriers = list
        if (list.isNotEmpty() && exact == null && query == keywords.firstOrNull().orEmpty()) exact = list.first()
        carriersDone = true
    }
    var all by remember { mutableStateOf<List<Source>?>(null) }
    var openKey by remember { mutableStateOf<String?>(null) }
    val allAccounts by container.settings.xtreamAccounts.collectAsStateWithLifecycle()
    val accounts = remember(allAccounts) { allAccounts.filter { it.isComplete } }

    // Gathering and keying tens of thousands of channels happens off the main thread, so the screen never freezes.
    // Shown as it comes: the sports channels saved last time at once, then each account's full list as soon as it is ready.
    LaunchedEffect(Unit) {
        MatchPrefs.get(context, m.leagueSlug)?.let { openKey = it }
        val quick = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { SportsSnapshot.load(context, accounts) }
        if (all == null && quick.isNotEmpty()) all = quick
        // Wait for the carrier lookup (at most 12 s): the carrying channel opens from the saved live folders, which is instant.
        kotlinx.coroutines.withTimeoutOrNull(12_000) { androidx.compose.runtime.snapshotFlow { carriersDone }.first { it } }
        val out = ArrayList<Source>()
        val done = HashSet<String>()
        matchSourcesLock.withLock { for (acc in accounts) {
            val got = try {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { SourceCache.of(acc, ChannelIndex.channels(container.xtream, acc)) }
            } catch (c: kotlinx.coroutines.CancellationException) { throw c } catch (_: Exception) { null }
            if (got != null) out += got
            done += acc.id
            // Accounts still loading keep their saved sports channels meanwhile.
            all = out + quick.filter { it.account.id !in done }
        } }
        if (accounts.isEmpty()) all = emptyList()
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { SportsSnapshot.save(context, out) }
    }

    var groups by remember { mutableStateOf<List<SourceGroup>>(emptyList()) }
    LaunchedEffect(all, query, exact) {
        val ex = exact
        val src = all ?: run {
            // Channels still being gathered: the carrying channel's sources found last time show at once.
            if (ex != null) runCatching {
                val saved = context.getSharedPreferences("match_found", Context.MODE_PRIVATE).getString(matchKey(ex), null) ?: return@runCatching
                val list = kotlinx.serialization.json.Json.decodeFromString(foundChannelsSerializer, saved)
                    .mapNotNull { f -> accounts.firstOrNull { it.id == f.account }?.let { Source(it, f.item) } }
                if (list.isNotEmpty()) {
                    groups = list.groupBy { it.key }.map { (kk, v) -> SourceGroup(kk, v.minByOrNull { it.order }!!.channel.name, v.sortedBy { it.order }) }
                    if (groups.size == 1) openKey = groups[0].key
                }
            }
            return@LaunchedEffect
        }
        if (ex == null) delay(250) // typing: wait for a pause
        if (ex != null) {
            // Search by the broadcasting channel's own number: «beIN SPORTS 5» finds beIN 5 / BN5 / بي ان سبورت 5, never beIN 6.
            val k = matchKey(ex)
            groups = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                src.filter { it.key == k || (it.key.startsWith(k) && !it.key[k.length].isDigit()) }.groupBy { it.key }
                    .map { (kk, v) -> SourceGroup(kk, v.minByOrNull { it.order }!!.channel.name, v.sortedBy { it.order }) }
            }
            // The carrying channel opens at once, with all its qualities (4K, FHD, HD, SD) listed.
            if (groups.size == 1) openKey = groups[0].key
            // Kept for next time: this channel's sources show before the channels are gathered again.
            runCatching {
                context.getSharedPreferences("match_found", Context.MODE_PRIVATE).edit().putString(k, kotlinx.serialization.json.Json.encodeToString(
                    foundChannelsSerializer, groups.flatMap { g -> g.sources.map { FoundChannel(it.account.id, it.channel) } }.take(80))).apply()
            }
            return@LaunchedEffect
        }
        val q = query.trim().lowercase()
        val tokens = FAMILIES[q] ?: FAMILIES.entries.firstOrNull { it.key.equals(q, true) }?.value ?: listOf(q)
        val keys = tokens.map { matchKey(it) }.filter { it.isNotEmpty() }
        groups = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            if (q.isBlank()) emptyList() else src.filter { s -> tokens.any { s.lname.contains(it) } || keys.any { s.key.startsWith(it) } }
                .groupBy { it.key }
                .map { (k, v) -> SourceGroup(k, v.minByOrNull { it.order }!!.channel.name, v.sortedBy { it.order }) }
                .sortedBy { it.key }.take(60)
        }
    }
    val preferred = MatchPrefs.get(context, m.leagueSlug)
    val ordered = remember(groups, preferred) { groups.sortedByDescending { it.key == preferred } }

    // Almost the whole screen (a TV showed it as a small box): one short header line, and the rest for the qualities and servers.
    var showSearch by remember { mutableStateOf(false) }
    androidx.compose.ui.window.Dialog(onDismissRequest = onClose, properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
        androidx.compose.material3.Surface(
            shape = RoundedCornerShape(22.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.fillMaxWidth(0.94f).widthIn(max = 1100.dp),
        ) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp).steeringKeys(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("${m.home} - ${m.away}", fontWeight = FontWeight.Bold, fontSize = 16.sp, maxLines = 1)
                    Text(
                        if (m.broadcasts.isNotEmpty()) "الناقلة: ${m.broadcasts.joinToString("، ")}" else "",
                        fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, modifier = Modifier.weight(1f),
                    )
                    if (exact != null && !showSearch) TextButton(modifier = Modifier.focusFrame(), onClick = { showSearch = true }) {
                        androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.Default.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                        Text("بحث", modifier = Modifier.padding(start = 4.dp))
                    }
                    TextButton(modifier = Modifier.focusFrame(), onClick = onClose) {
                        androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.Default.Close, contentDescription = null, modifier = Modifier.size(18.dp))
                        Text("إغلاق", modifier = Modifier.padding(start = 4.dp))
                    }
                }
                if (carriers.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    carriers.forEach { c -> FilterChip(modifier = Modifier.focusFrame(), selected = exact == c, onClick = { exact = c; query = "" }, label = { Text(c) }) }
                }
                // With the carrying channel chosen, the search box and league chips stay folded away so the qualities get the room
                // (a car screen is very short); «بحث» opens them.
                if (exact == null || showSearch) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        // The channels that carry this competition here (Thmanyah: the Saudi league; beIN: the European leagues), then your own search.
                        keywords.forEach { k -> FilterChip(modifier = Modifier.focusFrame(), selected = exact == null && query.equals(k, true), onClick = { exact = null; query = k }, label = { Text(if (k == "bein") "beIN" else k) }) }
                    }
                    OutlinedTextField(value = query, onValueChange = { exact = null; query = it }, label = { Text("بحث آخر عن قناة (اختياري)") },
                        modifier = Modifier.fillMaxWidth().tvTextField(), keyboardOptions = tvKeyboard(), singleLine = true)
                }
                val searchList: @Composable () -> Unit = {
                when {
                    accounts.isEmpty() -> Text("أضف حساب IPTV من الإعدادات أول.")
                    all == null && ordered.isEmpty() -> PrepProgressInline()
                    ordered.isEmpty() -> Text(if (exact != null) "ما لقينا ${exact} في حساباتك. جرّب بحثاً آخر أو اختر قناة ثانية." else "ما لقينا قناة بهذا الاسم في حساباتك.")
                    else -> LazyColumn(Modifier.heightIn(max = (androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp - 190f).coerceIn(150f, 560f).dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(ordered, key = { it.key }) { g ->
                            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceContainer)) {
                                Text(
                                    "${g.title}  ·  ${g.sources.size} مصدر",
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.fillMaxWidth().focusFrame(RoundedCornerShape(12.dp)).clickable { openKey = if (openKey == g.key) null else g.key }.padding(12.dp),
                                )
                                if (openKey == g.key) g.sources.forEachIndexed { i, s ->
                                    val order = s.order
                                    if (i == 0 || order != g.sources[i - 1].order) {
                                        val label = when (order) { 0 -> "4K"; 1 -> "FHD"; 2 -> "HD"; 4 -> "SD"; else -> "جودة عادية" }
                                        Text("$label  (${g.sources.count { it.order == order }})", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 16.dp, top = 6.dp))
                                    }
                                    val q = qualityTags(s.channel.name).joinToString(" ") { it.uppercase() }
                                    Text(
                                        "${s.account.label} · ${s.channel.name}" + if (q.isNotBlank()) "  [$q]" else "",
                                        fontSize = 13.sp,
                                        modifier = Modifier.fillMaxWidth().focusFrame(RoundedCornerShape(10.dp)).clickable {
                                            MatchPrefs.set(context, m.leagueSlug, g.key)
                                            val items = g.sources.map { QueueItem(container.xtream.playUrls(it.channel, it.account), WatchEntry.live(it.channel, it.account), it.channel.num, it.channel) }
                                            onClose()
                                            PlayerActivity.start(context, items, i)
                                        }.padding(horizontal = 16.dp, vertical = 9.dp),
                                    )
                                }
                            }
                        }
                    }
                }
                }
                val ex = exact
                // The carrying channel opens like the live folders (quality ▸ server); the plain search is the fallback.
                if (ex != null && accounts.isNotEmpty()) CarrierFolder(ex, onPlayed = onClose, fallback = searchList) else searchList()
            }
        }
    }
}
