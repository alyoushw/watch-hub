package com.alyoushw.watchhub.ui

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.alyoushw.watchhub.data.Download
import com.alyoushw.watchhub.data.DownloadState
import com.alyoushw.watchhub.data.WatchEntry
import com.alyoushw.watchhub.player.PlayerActivity
import kotlinx.coroutines.delay
import java.util.Locale

/**
 * "1.4 GB", "350 MB" — kept as one left-to-right piece (Unicode isolate), so inside an Arabic
 * line the number and its unit never swap places or drift apart.
 */
fun sizeText(bytes: Long): String = "\u2066" + when {
    bytes >= 1L shl 30 -> String.format(Locale.US, "%.2f GB", bytes / (1L shl 30).toDouble())
    bytes >= 1L shl 20 -> String.format(Locale.US, "%.1f MB", bytes / (1L shl 20).toDouble())
    else -> "${bytes / 1024} KB"
} + "\u2069"

/**
 * "⬇" in the home bar: shows only when there are downloads, with a ring of progress while one
 * is downloading. Opens the downloads page.
 */
@Composable
fun DownloadsButton() {
    val container = appContainer()
    val list by container.downloads.items.collectAsStateWithLifecycle()
    if (list.isEmpty()) return
    var open by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf<Float?>(null) }
    LaunchedEffect(list) {
        while (true) {
            val states = list.map { container.downloads.state(it) }
            val active = states.filter { !it.done && !it.failed && !it.paused }
            progress = if (active.isEmpty()) null else active.sumOf { it.bytes }.toFloat() / active.sumOf { it.total }.coerceAtLeast(1)
            delay(1_500)
        }
    }
    Box(
        Modifier.size(44.dp).focusFrame(CircleShape).clip(CircleShape).clickable { open = true },
        contentAlignment = Alignment.Center,
    ) {
        progress?.let { CircularProgressIndicator(progress = { it }, modifier = Modifier.size(38.dp), color = Gold, strokeWidth = 3.dp, trackColor = Color.White.copy(alpha = 0.2f)) }
        Text("⬇", color = if (progress != null) Gold else Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
    }
    if (open) DownloadsPage(onClose = { open = false })
}

/** The downloads page: each film / episode with %, speed, size so far of the total and time left. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun DownloadsPage(onClose: () -> Unit) {
    val container = appContainer()
    val context = LocalContext.current
    val saved by container.downloads.items.collectAsStateWithLifecycle()
    val live by container.downloads.live.collectAsStateWithLifecycle()
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (true) { delay(1_000); tick++ } }
    val dl = container.downloads
    val states = remember(tick, saved, live) { saved.associate { it.key to (live[it.key] ?: dl.state(it)) } }
    val running = saved.filter { states[it.key]?.done != true }
    val done = saved.filter { states[it.key]?.done == true }
    var tab by remember { mutableIntStateOf(if (running.isEmpty() && done.isNotEmpty()) 1 else 0) }
    var confirm by remember { mutableStateOf<Download?>(null) }
    // A finished one opens its episode page (played from the device without internet); a film plays straight away.
    fun open(d: Download) {
        val e = dl.entryOf(d) ?: return
        if (e.kind == WatchEntry.MOVIE) {
            dl.localUrl(d.key)?.let { onClose(); PlayerActivity.start(context, listOf(it), e) }
        } else {
            onClose()
            container.openEpisode.value = e.key
        }
    }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.readableWidth(900.dp)) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(modifier = Modifier.focusFrame(), onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع") }
                    Text("التنزيلات", fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.weight(1f), maxLines = 1)
                    if (tab == 0 && running.isNotEmpty()) {
                        val anyActive = running.any { val st = states[it.key]; st != null && !st.paused && !st.failed }
                        OutlinedButton(modifier = Modifier.focusFrame(), onClick = {
                            val keys = running.map { it.key }
                            if (anyActive) dl.pauseAll(keys) else dl.resumeAll(keys)
                        }) { Text(if (anyActive) "⏸ إيقاف الكل" else "▶ استكمال الكل", fontSize = 13.sp, maxLines = 1) }
                    }
                }
                FramedTabs(listOf("جاري التنزيل (${running.size})", "المحمّلة (${done.size})"), tab) { tab = it }
                val list = if (tab == 0) running else done
                if (list.isEmpty()) {
                    MessageBox(if (tab == 0) "ما فيه تنزيل شغّال" else "ما فيه حلقات محمّلة",
                        "من صفحة الحلقة اضغط «تحميل»، أو اضغط مطولاً على أي حلقة واختر «تحميل».")
                } else {
                    LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(list, key = { it.key }) { d ->
                            val st = states[d.key] ?: dl.state(d)
                            DownloadCard(d, st, dl.canPause(d),
                                onPause = { dl.pause(d.key) }, onResume = { dl.resume(d.key) },
                                onOpen = { open(d) }, onDelete = { confirm = d })
                        }
                    }
                }
            }
            confirm?.let { d ->
                AlertDialog(
                    onDismissRequest = { confirm = null },
                    title = { Text(if (states[d.key]?.done == true) "حذف «${d.title}»؟" else "إلغاء التنزيل؟") },
                    text = { Text(listOfNotNull(d.subtitle, "بينحذف من الجهاز.").joinToString(" · ")) },
                    confirmButton = { TextButton(modifier = Modifier.focusFrame(), onClick = { dl.remove(d.key); confirm = null }) { Text("احذف", color = MaterialTheme.colorScheme.error) } },
                    dismissButton = { TextButton(modifier = Modifier.focusFrame(), onClick = { confirm = null }) { Text("رجوع") } },
                )
            }
        }
    }
}

/** One download: picture, name, episode; pause/resume and cancel; progress; speed, saved of total, what is left and how long. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun DownloadCard(d: Download, st: DownloadState, canPause: Boolean, onPause: () -> Unit, onResume: () -> Unit, onOpen: () -> Unit, onDelete: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Column(
        Modifier.fillMaxWidth().focusFrame(shape).clip(shape).background(MaterialTheme.colorScheme.surfaceContainer)
            .clickable(enabled = st.done, onClick = onOpen).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(width = 96.dp, height = 56.dp).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceVariant)) {
                if (d.image != null) AsyncImage(model = d.image, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(d.title, fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                d.subtitle?.let { Text(it, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                if (st.done) Text("✓ جاهزة بدون نت · ${sizeText(st.total.takeIf { it > 0 } ?: st.bytes)}", fontSize = 12.sp, color = Gold, maxLines = 1)
            }
            if (!st.done && canPause) {
                val paused = st.paused || st.failed
                RoundIcon(if (paused) "▶" else "⏸", Gold, if (paused) "استكمال" else "إيقاف") { if (paused) onResume() else onPause() }
            }
            if (st.done) RoundIcon("▶", Gold, "تشغيل", onOpen)
            RoundIcon(if (st.done) "🗑" else "✕", MaterialTheme.colorScheme.onSurfaceVariant, if (st.done) "حذف" else "إلغاء", onDelete)
        }
        if (!st.done) {
            LinearProgressIndicator(
                progress = { st.progress },
                modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)),
                color = if (st.paused || st.failed) Gold.copy(alpha = 0.45f) else Gold,
                trackColor = MaterialTheme.colorScheme.surfaceVariant,
            )
            val left = (st.total - st.bytes).coerceAtLeast(0)
            val secs = if (st.speed > 0 && st.total > 0 && !st.paused) left / st.speed else null
            // Three short facts on one line each side; they wrap onto a second line on a narrow screen instead of overlapping.
            androidx.compose.foundation.layout.FlowRow(
                Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(when {
                    st.failed -> "⚠️ انقطع · اضغط ▶"
                    st.paused -> "⏸ متوقف"
                    st.waiting -> "⏳ بالانتظار"
                    else -> "⚡ ${sizeText(st.speed)}/ث"
                }, fontSize = 12.sp, color = if (st.failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
                Text(if (st.total > 0) "${sizeText(st.bytes)} / ${sizeText(st.total)} · \u2066${Math.round(st.progress * 100)}%\u2069" else sizeText(st.bytes), fontSize = 12.sp)
                if (st.total > 0) Text(listOfNotNull("متبقي ${sizeText(left)}", secs?.let { s -> if (s >= 3600) "${s / 3600} س ${s % 3600 / 60} د" else "${s / 60}:${"%02d".format(s % 60)} د" }).joinToString(" · "),
                    fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun RoundIcon(symbol: String, tint: Color, label: String, onClick: () -> Unit) {
    Box(
        Modifier.size(40.dp).focusFrame(CircleShape).clip(CircleShape).background(tint.copy(alpha = 0.12f)).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Text(symbol, color = tint, fontSize = 15.sp, fontWeight = FontWeight.Bold) }
}

/**
 * A small fixed badge at the top left of every page while something is downloading (its progress); tap → the downloads page.
 * It goes away by itself when the downloads finish.
 */
@Composable
fun DownloadsBadge() {
    val container = appContainer()
    val saved by container.downloads.items.collectAsStateWithLifecycle()
    val live by container.downloads.live.collectAsStateWithLifecycle()
    val active = saved.mapNotNull { d -> (live[d.key] ?: container.downloads.state(d)).takeIf { !it.done && !it.paused && !it.failed }?.let { d to it } }
    if (active.isEmpty()) return
    var open by remember { mutableStateOf(false) }
    if (open) DownloadsPage(onClose = { open = false })
    val running = active.firstOrNull { it.second.speed > 0 }?.second ?: active.first().second
    androidx.compose.ui.window.Popup(alignment = androidx.compose.ui.AbsoluteAlignment.TopLeft, offset = androidx.compose.ui.unit.IntOffset(0, 0)) {
        Row(
            Modifier.padding(start = 10.dp, top = 34.dp).focusFrame(RoundedCornerShape(50)).clip(RoundedCornerShape(50))
                .background(Color(0xE61D1A17)).border(1.dp, Gold.copy(alpha = 0.7f), RoundedCornerShape(50)).clickable { open = true }
                .padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            CircularProgressIndicator(progress = { running.progress.coerceIn(0f, 1f) }, modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = Gold)
            Text("\u2066${Math.round(running.progress * 100)}%\u2069" + if (active.size > 1) " · ${active.size}" else "", fontSize = 12.sp, color = Gold, fontWeight = FontWeight.Bold, maxLines = 1)
        }
    }
}

/**
 * Download: inside the app (watch it here without internet), or with ADM (its own window opens
 * and the file is ADM's).
 */
@Composable
fun DownloadChoiceDialog(entry: WatchEntry, url: String, onDone: () -> Unit) {
    val container = appContainer()
    val context = LocalContext.current
    val name = listOfNotNull(entry.title, entry.subtitle?.substringBefore(" · ", entry.subtitle)).joinToString(" - ")
    AlertDialog(
        onDismissRequest = onDone,
        title = { Text("تنزيل «${entry.title}»") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(modifier = Modifier.fillMaxWidth().focusFrame(), onClick = {
                    container.downloads.start(entry, url)
                    Toast.makeText(context, "📥 بدأ التنزيل، تشوف تفاصيله من السهم ⬇ فوق في الرئيسية", Toast.LENGTH_LONG).show()
                    onDone()
                }) { Text("📥 تحميل داخل التطبيق") }
                Text("تشوفه بعدين بدون نت من التطبيق نفسه، مع كل أدوات المشغل.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedButton(modifier = Modifier.fillMaxWidth().focusFrame(), onClick = {
                    if (!container.downloads.sendToAdm(context, url, name)) {
                        Toast.makeText(context, "برنامج ADM مو مثبّت، نفتح لك صفحته في المتجر", Toast.LENGTH_LONG).show()
                        runCatching {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=com.dv.adm")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        }
                    }
                    onDone()
                }) { Text("⚡ تحميل بـ ADM") }
                Text("يفتح لك نافذة ADM ويبدأ التحميل فيه (أسرع، يكمل لو انقطع). الملف يكون في ADM، تشغّله من هناك.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(modifier = Modifier.focusFrame(), onClick = onDone) { Text("إلغاء") } },
    )
}
