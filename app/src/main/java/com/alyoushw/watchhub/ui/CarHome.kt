package com.alyoushw.watchhub.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

/** On a car screen: whether the big-buttons page opens first («واجهة السيارة» in the settings, on by default). */
internal fun carHomeOn(context: android.content.Context) =
    context.getSharedPreferences("car", android.content.Context.MODE_PRIVATE).getBoolean("home", true)

/**
 * The car screen's first page: the clock and a few big buttons that are easy to hit while parked
 * (YouTube, channels, matches), and «الواجهة الكاملة» for the usual app.
 */
@Composable
internal fun CarHome(youtube: Boolean, onPick: (String) -> Unit, onClose: () -> Unit) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(10_000); now = System.currentTimeMillis() } }
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
    val tiles = buildList {
        if (youtube) add(Triple("يوتيوب", com.alyoushw.watchhub.player.PlayerIcons.YouTube, "youtube"))
        add(Triple("القنوات", WhIcons.LiveTv, "live"))
        add(Triple("المباريات", WhIcons.Sports, "matches"))
        add(Triple("الواجهة الكاملة", Icons.Filled.Home, ""))
    }
    Box(
        Modifier.fillMaxSize().background(Brush.radialGradient(listOf(Color(0xFF2A1E0E), Color(0xFF0B0A08)), radius = 1600f)),
    ) {
        Column(Modifier.fillMaxSize().padding(horizontal = 28.dp, vertical = 18.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("WATCH HUB", color = Gold, fontSize = 18.sp, fontWeight = FontWeight.Bold, letterSpacing = 3.sp, modifier = Modifier.weight(1f))
                val (time, half) = saverClock(java.util.Calendar.getInstance().apply { timeInMillis = now })
                Text("$time $half", color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Light)
            }
            Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                tiles.forEachIndexed { i, (label, icon, route) ->
                    CarTile(label, icon, Modifier.weight(1f).fillMaxHeight().then(if (i == 0) Modifier.focusRequester(first) else Modifier)) {
                        if (route.isEmpty()) onClose() else onPick(route)
                    }
                }
            }
        }
    }
}

@Composable
private fun CarTile(label: String, icon: ImageVector, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(26.dp)
    Column(
        modifier.focusFrame(shape).clip(shape).background(Color.White.copy(alpha = 0.07f))
            .border(1.dp, Gold.copy(alpha = 0.35f), shape).clickable(onClick = onClick).padding(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(icon, contentDescription = null, tint = Gold, modifier = Modifier.size(64.dp))
        Text(label, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 12.dp))
    }
}
