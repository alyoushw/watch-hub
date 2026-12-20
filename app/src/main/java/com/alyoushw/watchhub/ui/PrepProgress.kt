package com.alyoushw.watchhub.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * How far the background preparation of the IPTV channels has got (the accounts' channel lists, the live folders), so a
 * person on a slow TV knows to wait before moving. Only counts; never changes what is loaded or when.
 */
object PrepProgress {
    data class State(val done: Int, val total: Int, val label: String, val finished: Boolean)

    class Job internal constructor(val total: Int) {
        @Volatile var done = 0
        @Volatile var label = ""
    }

    private val jobs = mutableListOf<Job>()
    private val _state = MutableStateFlow<State?>(null)
    val state: StateFlow<State?> = _state.asStateFlow()

    fun begin(total: Int): Job {
        val j = Job(total.coerceAtLeast(1))
        synchronized(jobs) { jobs += j }
        publish()
        return j
    }

    fun step(j: Job, label: String? = null) {
        if (label != null) j.label = label
        j.done = (j.done + 1).coerceAtMost(j.total)
        publish()
    }

    fun label(j: Job, label: String) {
        j.label = label
        publish()
    }

    fun end(j: Job) {
        synchronized(jobs) { jobs -= j }
        publish()
    }

    private fun publish() {
        val now = synchronized(jobs) { jobs.toList() }
        _state.value = if (now.isEmpty()) {
            if (_state.value == null) null else State(1, 1, "", true)
        } else {
            State(now.sumOf { it.done }, now.sumOf { it.total }, now.lastOrNull { it.label.isNotBlank() }?.label.orEmpty(), false)
        }
    }

    internal fun clear() { if (_state.value?.finished == true) _state.value = null }
}

/** The small corner card: «نجهّز القنوات 62%», then «القنوات جاهزة» for two seconds. Never takes the remote's focus. */
@Composable
fun PrepProgressBadge(modifier: Modifier = Modifier) {
    val s by PrepProgress.state.collectAsStateWithLifecycle()
    var shown by remember { mutableStateOf<PrepProgress.State?>(null) }
    LaunchedEffect(s) {
        val v = s
        if (v == null) { shown = null; return@LaunchedEffect }
        // A very short job (all saved already) shows nothing.
        if (shown == null && !v.finished) kotlinx.coroutines.delay(1_200)
        if (v.finished && shown == null) { PrepProgress.clear(); return@LaunchedEffect }
        shown = v
        if (v.finished) {
            kotlinx.coroutines.delay(2_000)
            PrepProgress.clear()
            shown = null
        }
    }
    val v = shown
    AnimatedVisibility(v != null, enter = fadeIn(), exit = fadeOut(), modifier = modifier) {
        val cur = v ?: return@AnimatedVisibility
        val green = Color(0xFF57C98A)
        val accent = if (cur.finished) green else Gold
        val pct = if (cur.finished) 100 else (cur.done * 100 / cur.total.coerceAtLeast(1)).coerceIn(0, 99)
        Column(
            Modifier.padding(12.dp).width(230.dp).clip(RoundedCornerShape(14.dp)).background(Color(0xC8000000))
                .border(1.dp, accent.copy(alpha = 0.45f), RoundedCornerShape(14.dp)).padding(horizontal = 12.dp, vertical = 8.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(if (cur.finished) "القنوات جاهزة" else "نجهّز القنوات", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                Text("$pct%", color = accent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
            Box(Modifier.padding(top = 6.dp).fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)).background(Color(0xFF333333))) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(pct / 100f).clip(RoundedCornerShape(3.dp)).background(accent))
            }
            Text(
                if (cur.finished) "تقدر تتحرك براحتك" else (cur.label.takeIf { it.isNotBlank() }?.let { "$it · " } ?: "") + "انتظر قبل لا تتحرك",
                color = Color(0xFFAAAAAA), fontSize = 10.5.sp, maxLines = 1, modifier = Modifier.padding(top = 5.dp),
            )
        }
    }
}

/** «نجمع قنواتك…» inside a window (the corner card is under it), with how far the preparation has got when one is running. */
@Composable
fun PrepProgressInline() {
    val s by PrepProgress.state.collectAsStateWithLifecycle()
    val cur = s?.takeIf { !it.finished }
    Column(Modifier.fillMaxWidth()) {
        val pct = cur?.let { (it.done * 100 / it.total.coerceAtLeast(1)).coerceIn(0, 99) }
        Text(if (pct != null) "نجمع قنواتك… $pct%" else "نجمع قنواتك…")
        if (cur != null && pct != null) {
            Box(Modifier.padding(top = 6.dp).width(220.dp).height(5.dp).clip(RoundedCornerShape(3.dp)).background(Color(0xFF333333))) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(pct / 100f).clip(RoundedCornerShape(3.dp)).background(Gold))
            }
            Text(
                (cur.label.takeIf { it.isNotBlank() }?.let { "$it · " } ?: "") + "انتظر قبل لا تتحرك",
                color = Color(0xFFAAAAAA), fontSize = 10.5.sp, maxLines = 1, modifier = Modifier.padding(top = 5.dp),
            )
        }
    }
}
