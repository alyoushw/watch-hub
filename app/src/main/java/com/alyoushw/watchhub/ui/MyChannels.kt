package com.alyoushw.watchhub.ui

import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.alyoushw.watchhub.data.MyChannel
import com.alyoushw.watchhub.data.WatchEntry
import com.alyoushw.watchhub.data.XtreamAccount
import com.alyoushw.watchhub.data.XtreamItem
import com.alyoushw.watchhub.data.XtreamKind
import com.alyoushw.watchhub.player.PlayerActivity
import com.alyoushw.watchhub.player.QueueItem
import kotlinx.coroutines.launch

/** A colour per account, so each entry shows at a glance which account it is from. */
private val MineColors = listOf(Color(0xFFE8A93E), Color(0xFF57C98A), Color(0xFF4BB3D4), Color(0xFFB38BF0), Color(0xFFE5894D), Color(0xFFD98AC0))

/**
 * The «قنواتي» tab: the IPTV folders and channels picked with a long press («أضف إلى قنواتي»). A folder opens its
 * channels (from the account's list, already kept in memory by the channels page); a channel plays at once.
 */
@Composable
fun MyChannelsScreen() {
    val container = appContainer()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val mine by container.settings.myChannels.collectAsStateWithLifecycle()
    val accounts by container.settings.xtreamAccounts.collectAsStateWithLifecycle()
    val usable = accounts.filter { it.isComplete }
    var openFolder by remember { mutableStateOf<MyChannel?>(null) }
    var remove by remember { mutableStateOf<MyChannel?>(null) }
    var busy by remember { mutableStateOf(false) }

    fun accountOf(e: MyChannel): XtreamAccount? = usable.firstOrNull { it.id == e.accountId }
    fun colorOf(e: MyChannel) = MineColors[(usable.indexOfFirst { it.id == e.accountId }.coerceAtLeast(0)) % MineColors.size]

    fun play(list: List<Pair<XtreamItem, XtreamAccount>>, at: Int) {
        if (list.isEmpty()) return
        val items = list.mapIndexed { i, (ch, acc) -> QueueItem(container.xtream.playUrls(ch, acc), WatchEntry.live(ch, acc), ch.num ?: (i + 1), ch) }
        PlayerActivity.start(context, items, at.coerceIn(0, items.lastIndex))
    }

    /** A saved channel: found in its account's list (kept in memory), played with the other saved channels to zap through. */
    fun playChannel(e: MyChannel) {
        if (busy) return
        val acc = accountOf(e) ?: run { Toast.makeText(context, "الحساب مو موجود أو مطفّى", Toast.LENGTH_SHORT).show(); return }
        busy = true
        scope.launch {
            try {
                val singles = mine.filter { !it.folder }
                val lists = singles.mapNotNull { accountOf(it) }.distinctBy { it.id }.associate { a ->
                    a.id to try { container.xtream.all(XtreamKind.LIVE, a) }
                    catch (c: kotlinx.coroutines.CancellationException) { throw c } catch (_: Exception) { emptyList() }
                }
                val found = singles.mapNotNull { s ->
                    val a = accountOf(s) ?: return@mapNotNull null
                    lists[a.id]?.firstOrNull { it.id == s.id }?.let { s to (it to a) }
                }
                val at = found.indexOfFirst { it.first.same(e) }
                if (at < 0) Toast.makeText(context, "ما لقينا القناة في «${acc.label}»، يمكن انشالت", Toast.LENGTH_SHORT).show()
                else play(found.map { it.second }, at)
            } finally { busy = false }
        }
    }

    remove?.let { e ->
        val first = remember { FocusRequester() }
        LaunchedEffect(Unit) { withFrameNanos { }; runCatching { first.requestFocus() } }
        AlertDialog(
            onDismissRequest = { remove = null },
            title = { Text(e.name, maxLines = 2, overflow = TextOverflow.Ellipsis) },
            text = { Text(if (e.folder) "تشيل هالمجلد من «قنواتي»؟" else "تشيل هالقناة من «قنواتي»؟") },
            confirmButton = {
                TextButton(modifier = Modifier.focusRequester(first).focusFrame(), onClick = {
                    container.settings.setMyChannel(e, false); remove = null
                }) { Text("شيله") }
            },
            dismissButton = { TextButton(modifier = Modifier.focusFrame(), onClick = { remove = null }) { Text("إلغاء") } },
        )
    }

    openFolder?.let { f ->
        androidx.activity.compose.BackHandler { openFolder = null }
        FolderChannels(f, accountOf(f), onBack = { openFolder = null }, onPlay = ::play)
        return
    }

    val folders = mine.filter { it.folder }
    val channels = mine.filter { !it.folder }
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(mine.isEmpty()) { if (mine.isNotEmpty() && isTvDevice(context)) { withFrameNanos { }; runCatching { firstFocus.requestFocus() } } }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Text("قنواتي", fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Text(if (mine.isEmpty()) "في صفحة القنوات اضغط مطوّلاً على مجلد أو قناة واختر «أضف إلى قنواتي»."
                else "اضغط مطوّلاً على أي واحد عشان تشيله.",
                fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp, bottom = 4.dp))
        }
        if (folders.isNotEmpty()) item { Section("المجلدات") }
        items(folders, key = { "f:${it.accountId}:${it.id}" }) { e ->
            MineRow(e, WhIcons.Folder, accountOf(e)?.label, colorOf(e),
                Modifier.then(if (e == mine.firstOrNull()) Modifier.focusRequester(firstFocus) else Modifier),
                onClick = { if (accountOf(e) != null) openFolder = e else Toast.makeText(context, "الحساب مو موجود أو مطفّى", Toast.LENGTH_SHORT).show() },
                onLong = { remove = e })
        }
        if (channels.isNotEmpty()) item { Section("القنوات") }
        items(channels, key = { "c:${it.accountId}:${it.id}" }) { e ->
            MineRow(e, WhIcons.LiveTv, accountOf(e)?.label, colorOf(e),
                Modifier.then(if (e == mine.firstOrNull()) Modifier.focusRequester(firstFocus) else Modifier),
                onClick = { playChannel(e) }, onLong = { remove = e })
        }
    }
}

private fun isTvDevice(c: android.content.Context) =
    c.packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_LEANBACK)

@Composable
private fun Section(text: String) {
    Text(text, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MineRow(
    e: MyChannel, icon: androidx.compose.ui.graphics.vector.ImageVector, account: String?, color: Color,
    modifier: Modifier, onClick: () -> Unit, onLong: () -> Unit,
) {
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier.fillMaxWidth().focusFrame(shape).clip(shape).background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .remoteLongPress(onLong, onClick).combinedClickable(onClick = onClick, onLongClick = onLong)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(40.dp).clip(RoundedCornerShape(10.dp)).background(Gold.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, tint = Gold, modifier = Modifier.size(22.dp))
        }
        Text(e.name, Modifier.weight(1f), fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (account != null) {
            Text(account, fontSize = 11.sp, color = color, maxLines = 1,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(color.copy(alpha = 0.16f)).padding(horizontal = 8.dp, vertical = 3.dp))
        }
    }
}

/** A saved folder opened: its channels from the account's list; a press plays one, the folder's others to zap through. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FolderChannels(f: MyChannel, acc: XtreamAccount?, onBack: () -> Unit, onPlay: (List<Pair<XtreamItem, XtreamAccount>>, Int) -> Unit) {
    val container = appContainer()
    var list by remember(f) { mutableStateOf<List<XtreamItem>?>(null) }
    var failed by remember(f) { mutableStateOf(false) }
    LaunchedEffect(f, acc) {
        if (acc == null) { failed = true; return@LaunchedEffect }
        list = try { container.xtream.all(XtreamKind.LIVE, acc).filter { it.categoryId == f.id } }
        catch (c: kotlinx.coroutines.CancellationException) { throw c } catch (_: Exception) { failed = true; null }
    }
    val backFocus = remember { FocusRequester() }
    val firstFocus = remember { FocusRequester() }
    val l = list
    LaunchedEffect(l != null) { withFrameNanos { }; runCatching { if (!l.isNullOrEmpty()) firstFocus.requestFocus() else backFocus.requestFocus() } }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack, modifier = Modifier.focusRequester(backFocus).focusFrame()) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع")
            }
            Column(Modifier.weight(1f)) {
                Text(f.name, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(listOfNotNull(acc?.label, l?.let { "${it.size} قناة" }).joinToString(" · "), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        when {
            failed -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("ما قدرنا نجيب قنوات المجلد، جرّب بعدين", color = MaterialTheme.colorScheme.onSurfaceVariant) }
            l == null -> CenteredLoading()
            l.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("المجلد فاضي أو انشال من الحساب", color = MaterialTheme.colorScheme.onSurfaceVariant) }
            acc != null -> LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items(l.size, key = { l[it].id }) { i ->
                    val ch = l[i]
                    val shape = RoundedCornerShape(12.dp)
                    Row(
                        Modifier.fillMaxWidth().then(if (i == 0) Modifier.focusRequester(firstFocus) else Modifier).focusFrame(shape).clip(shape)
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                            .combinedClickable(onClick = { onPlay(l.map { it to acc }, i) })
                            .padding(horizontal = 12.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text((ch.num ?: (i + 1)).toString(), color = Gold, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        Text(ch.name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}
