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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import java.net.URLEncoder
import java.time.Instant
import java.time.ZoneOffset

/**
 * X's own search for a goal's clip: the scorer's last name (as the source writes it, or in Arabic,
 * either one), videos only, from the match's day
 * (UTC, as X counts days) to the next. No team name: tweets write it in other languages or
 * spellings, and asking for both found nothing. Nothing is read from X: it opens in the person's
 * own X app (or, on a TV, on the phone through a QR code).
 */
internal fun goalXUrl(names: List<String>, startMs: Long): String {
    val lasts = names.mapNotNull { lastName(it) }.distinct()
    val who = if (lasts.size > 1) lasts.joinToString(" OR ", "(", ")") else lasts.firstOrNull().orEmpty()
    val day = Instant.ofEpochMilli(startMs).atZone(ZoneOffset.UTC).toLocalDate()
    val q = (if (who.isNotBlank()) "$who " else "هدف ") + "filter:videos since:$day until:${day.plusDays(2)}"
    return "https://x.com/search?q=" + URLEncoder.encode(q, "UTF-8")
}

private fun lastName(player: String): String? =
    player.trim().split(Regex("\\s+")).map { it.trim('.', ',', '-', '\'') }
        .lastOrNull { it.length > 1 && it.lowercase() !in NameSuffixes }

private val NameSuffixes = setOf("jr", "sr", "junior", "ii", "iii", "iv")

/** The small round play button of a goal that has its clip (the row itself plays it). */
@Composable
internal fun GoalPlayMark(onClick: () -> Unit) {
    // Its own button, so the TV remote can reach it (and the X button beside it).
    Box(Modifier.size(32.dp).focusFrame(CircleShape).clip(CircleShape).background(MaterialTheme.colorScheme.primary).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(Icons.Filled.PlayArrow, contentDescription = "الهدف", tint = Color(0xFF111111), modifier = Modifier.size(20.dp))
    }
}

/** «See it on X» next to every goal: the X app on a phone or car screen, a QR code on a TV. */
@Composable
internal fun GoalXButton(player: String, minute: String, startMs: Long) {
    val context = LocalContext.current
    var qr by remember { mutableStateOf(false) }
    val shown = playerName(player)
    val url = remember(player, shown, startMs) { goalXUrl(listOf(player, shown), startMs) }
    Box(
        Modifier.size(32.dp).focusFrame(CircleShape).clip(CircleShape)
            .border(1.dp, MaterialTheme.colorScheme.primary, CircleShape)
            .clickable {
                if (com.alyoushw.watchhub.mirror.MirrorPrefs.isTvDevice(context)) qr = true
                else try {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                } catch (e: Exception) {
                    Toast.makeText(context, "ما لقيت تطبيق يفتح X", Toast.LENGTH_SHORT).show()
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(WhIcons.XLogo, contentDescription = "شوفه في X", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(15.dp))
    }
    if (qr) {
        val focus = remember { FocusRequester() }
        LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
        Dialog(onDismissRequest = { qr = false }) {
            Column(
                Modifier.width(400.dp).clip(RoundedCornerShape(20.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Text("هدف $shown $minute", fontWeight = FontWeight.Bold, fontSize = 19.sp, color = MaterialTheme.colorScheme.primary, textAlign = TextAlign.Center)
                Box(Modifier.clip(RoundedCornerShape(12.dp)).background(Color.White).padding(10.dp)) { QrCode(url, Modifier.size(190.dp)) }
                Text("صوّر الرمز بجوالك، يفتح لك X على مقاطع الهدف.", fontSize = 13.sp, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Button(onClick = { qr = false }, modifier = Modifier.focusRequester(focus).focusFrame()) { Text("تم") }
            }
        }
    }
}
