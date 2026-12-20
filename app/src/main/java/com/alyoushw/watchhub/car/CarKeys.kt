package com.alyoushw.watchhub.car

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** An open typing: what it starts with, its hint, and what happens on send, on close, and for the car's own keyboard. */
internal class CarKeysRequest(
    val start: String,
    val hint: String,
    val onText: (String) -> Unit,
    val onCancel: () -> Unit,
    val carKeyboard: () -> Unit,
) {
    /** What is typed so far. */
    val text: MutableState<String> = mutableStateOf(start)
}

private val ArabicRows = listOf(
    "ضصثقفغعهخحج",
    "شسيبلاتنمكط",
    "ئءؤرىةوزظدذ",
)
private val EnglishRows = listOf("qwertyuiop", "asdfghjkl", "zxcvbnm")
private val NumberRows = listOf("1234567890", "-/:;()&@\"'", ".,?!_#%+=*")

private const val AR = 0
private const val EN = 1
private const val NUM = 2

private val BackspaceIcon: ImageVector = ImageVector.Builder("Backspace", 24.dp, 24.dp, 24f, 24f)
    .addPath(PathParser().parsePathString(
        "M22 3H7c-.69 0-1.23.35-1.59.88L0 12l5.41 8.11c.36.53.9.89 1.59.89h15c1.1 0 2-.9 2-2V5c0-1.1-.9-2-2-2zm-3 12.59L17.59 17 14 13.41 10.41 17 9 15.59 12.59 12 9 8.41 10.41 7 14 10.59 17.59 7 19 8.41 15.41 12 19 15.59z",
    ).toNodes(), fill = SolidColor(Color.White)).build()

private val KeyboardIcon: ImageVector = ImageVector.Builder("Keyboard", 24.dp, 24.dp, 24f, 24f)
    .addPath(PathParser().parsePathString(
        "M20 5H4c-1.1 0-1.99.9-1.99 2L2 17c0 1.1.9 2 2 2h16c1.1 0 2-.9 2-2V7c0-1.1-.9-2-2-2zm-9 3h2v2h-2V8zm0 3h2v2h-2v-2zM8 8h2v2H8V8zm0 3h2v2H8v-2zm-1 2H5v-2h2v2zm0-3H5V8h2v2zm9 7H8v-2h8v2zm0-4h-2v-2h2v2zm0-3h-2V8h2v2zm3 3h-2v-2h2v2zm0-3h-2V8h2v2z",
    ).toNodes(), fill = SolidColor(Color.White)).build()

private val KeyBg = Color(0xFF2A2723)
private val KeyBgDark = Color(0xFF1C1A17)

/**
 * Watch Hub's own keyboard over the car screen: Arabic, English and numbers, with the text above it. Its keys are pressed
 * straight from the car's taps (see carHit), and it takes every touch while it is open.
 */
@Composable
internal fun CarKeyboard(s: CarUiState, r: CarKeysRequest, gold: Color) {
    var mode by remember(r) { mutableIntStateOf(if (r.start.any { it in 'a'..'z' || it in 'A'..'Z' }) EN else AR) }
    var caps by remember(r) { mutableStateOf(false) }
    var text by r.text
    val add: (String) -> Unit = { k -> if (text.length < 200) text += if (caps && mode == EN) k.uppercase() else k }
    val send = { r.onText(text.trim()) }
    val top = with(LocalDensity.current) { (s.visible.value?.top ?: 0).toDp() }
    Box(
        Modifier.fillMaxSize().background(Color(0xF2100F0D))
            // Every touch stays on the keyboard (nothing behind it moves or opens).
            .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } } }
            .carHit(null)
            .padding(top = top + 8.dp, start = 10.dp, end = 10.dp, bottom = 8.dp),
    ) {
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            // The text, with close, the car's own keyboard, and send.
            Row(Modifier.fillMaxWidth().height(52.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                IconKey(Icons.Filled.Close, Modifier.size(52.dp)) { r.onCancel() }
                Box(
                    Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(12.dp)).background(KeyBgDark)
                        .border(1.dp, gold.copy(alpha = 0.6f), RoundedCornerShape(12.dp)).padding(horizontal = 14.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (text.isEmpty()) Text(r.hint, color = Color.White.copy(alpha = 0.45f), fontSize = 20.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    else Text(if (text.length > 40) "…" + text.takeLast(40) else text, color = Color.White, fontSize = 22.sp, maxLines = 1, overflow = TextOverflow.Clip)
                }
                IconKey(KeyboardIcon, Modifier.size(52.dp)) { r.carKeyboard() }
                Box(
                    Modifier.width(96.dp).fillMaxHeight().clip(RoundedCornerShape(12.dp)).background(gold).carHit(send),
                    contentAlignment = Alignment.Center,
                ) { Text("تم", color = Color.Black, fontSize = 20.sp, fontWeight = FontWeight.Bold) }
            }
            val rows = when (mode) { EN -> EnglishRows; NUM -> NumberRows; else -> ArabicRows }
            // English and numbers left to right, Arabic right to left (as on a phone's keyboard).
            val dir = if (mode == AR) LayoutDirection.Rtl else LayoutDirection.Ltr
            CompositionLocalProvider(LocalLayoutDirection provides dir) {
                rows.forEachIndexed { i, row ->
                    Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        if (mode == EN && i == 2) WideKey(if (caps) "ABC" else "abc", 1.5f, if (caps) gold else KeyBgDark, if (caps) Color.Black else Color.White) { caps = !caps }
                        row.forEach { c -> CharKey(if (caps && mode == EN) c.uppercaseChar().toString() else c.toString()) { add(c.toString()) } }
                    }
                }
            }
            // Switching, space, delete.
            Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                WideKey(if (mode == NUM) "أبج" else "123", 1.4f) { mode = if (mode == NUM) AR else NUM }
                WideKey(if (mode == EN) "عربي" else "EN", 1.4f) { mode = if (mode == EN) AR else EN; caps = false }
                WideKey("مسافة", 5f) { add(" ") }
                IconWideKey(BackspaceIcon, 1.6f) { text = text.dropLast(1) }
            }
        }
    }
}

@Composable
private fun RowScope.CharKey(label: String, onPress: () -> Unit) {
    Box(
        Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(9.dp)).background(KeyBg).carHit(onPress),
        contentAlignment = Alignment.Center,
    ) { Text(label, color = Color.White, fontSize = 22.sp, maxLines = 1) }
}

@Composable
private fun RowScope.WideKey(label: String, weight: Float, bg: Color = KeyBgDark, fg: Color = Color.White, onPress: () -> Unit) {
    Box(
        Modifier.weight(weight).fillMaxHeight().clip(RoundedCornerShape(9.dp)).background(bg).carHit(onPress),
        contentAlignment = Alignment.Center,
    ) { Text(label, color = fg, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1) }
}

@Composable
private fun RowScope.IconWideKey(icon: ImageVector, weight: Float, onPress: () -> Unit) {
    Box(
        Modifier.weight(weight).fillMaxHeight().clip(RoundedCornerShape(9.dp)).background(KeyBgDark).carHit(onPress),
        contentAlignment = Alignment.Center,
    ) {
        // The delete mark as drawn (not mirrored by the right-to-left layout).
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(26.dp))
        }
    }
}

@Composable
private fun IconKey(icon: ImageVector, modifier: Modifier, onPress: () -> Unit) {
    Box(
        modifier.clip(RoundedCornerShape(12.dp)).background(KeyBgDark).carHit(onPress),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(26.dp)) }
}
