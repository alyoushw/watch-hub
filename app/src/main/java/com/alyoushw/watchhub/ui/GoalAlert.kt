package com.alyoushw.watchhub.ui

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.alyoushw.watchhub.data.LiveMatch
import com.alyoushw.watchhub.data.ScoresApi
import kotlinx.coroutines.delay

/** «تنبيه الهدف وأنت تتفرج» (in the matches settings, off by default). */
internal object GoalAlert {
    private fun prefs(c: Context) = c.getSharedPreferences("goal_alert", Context.MODE_PRIVATE)
    fun on(c: Context) = prefs(c).getBoolean("on", false)
    fun set(c: Context, on: Boolean) = prefs(c).edit().putBoolean("on", on).apply()
}

private class GoalNote(val match: LiveMatch, val score: String, val scorer: String?, val minute: String?)

/** Which side scored between two readings of a score, or null when nothing changed (or a reading is missing). */
internal fun scoredSide(before: Pair<Int, Int>?, now: Pair<Int, Int>): String? = when {
    before == null -> null
    now.first > before.first -> "home"
    now.second > before.second -> "away"
    else -> null
}

/**
 * Over a channel or YouTube: while a favourite club plays, its score is read once a minute (only
 * those matches; the day's list again every 15 minutes), and a goal shows a small bar on top for
 * 15 seconds with «شاهد» (the match's page and channels) and the X clip search.
 */
@Composable
internal fun GoalAlertHost() {
    val context = LocalContext.current
    if (remember { !GoalAlert.on(context) }) return
    val settings = appContainer().settings
    var note by remember { mutableStateOf<GoalNote?>(null) }
    LaunchedEffect(Unit) {
        val fav = settings.matchTeams.value.map { it.substringAfter(':') }.toSet()
        if (fav.isEmpty()) return@LaunchedEffect
        var watch = emptyList<LiveMatch>()
        var listedAt = 0L
        val last = mutableMapOf<String, Pair<Int, Int>>()
        while (true) {
            try {
                val now = System.currentTimeMillis()
                if (now - listedAt > 15 * 60_000L) {
                    listedAt = now
                    watch = ScoresApi.fetchMonths(1, (ScoresApi.leagues + ScoresApi.cups).distinctBy { it.slug })
                        .filter { (it.homeId in fav || it.awayId in fav) && (it.state == "in" || (it.state == "pre" && it.startMs - now < 20 * 60_000L)) }
                        .distinctBy { it.id }
                }
                for (m in watch) {
                    val f = ScoresApi.matchById(m.leagueSlug, m.id) ?: continue
                    val h = f.homeScore.toIntOrNull() ?: continue
                    val a = f.awayScore.toIntOrNull() ?: continue
                    val side = scoredSide(last[m.id], h to a)
                    last[m.id] = h to a
                    if (side == null) continue
                    val goal = try {
                        ScoresApi.details(m.leagueSlug, m.id, m.homeId, false)?.events
                            ?.lastOrNull { e -> e.kind.startsWith("هدف") || e.kind.startsWith("ركلة جزاء (هدف") }
                    } catch (c: kotlinx.coroutines.CancellationException) { throw c } catch (_: Exception) { null }
                    note = GoalNote(m, "${m.home} $h - $a ${m.away}", goal?.player?.ifBlank { null }, goal?.minute)
                }
                if (watch.none { it.state == "in" || it.state == "pre" }) listedAt = minOf(listedAt, now - 10 * 60_000L)
            } catch (c: kotlinx.coroutines.CancellationException) {
                throw c
            } catch (_: Exception) {
            }
            delay(60_000)
        }
    }
    val n = note ?: return
    LaunchedEffect(n) { delay(15_000); if (note === n) note = null }
    val tv = remember { com.alyoushw.watchhub.mirror.MirrorPrefs.isTvDevice(context) }
    androidx.compose.runtime.CompositionLocalProvider(
        androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Rtl,
    ) {
        Box(Modifier.fillMaxWidth().padding(top = 14.dp), contentAlignment = Alignment.TopCenter) {
            Row(
                Modifier.widthIn(max = 520.dp).clip(RoundedCornerShape(16.dp)).background(Color(0xF00F0D0A))
                    .border(1.dp, Gold, RoundedCornerShape(16.dp)).padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(Modifier.size(10.dp).clip(CircleShape).background(Color(0xFFE5484D)))
                Column(Modifier.weight(1f, fill = false)) {
                    Text("هدف! ${n.score}", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val sub = listOfNotNull(n.scorer?.let { playerName(it) }, n.minute).joinToString(" · ")
                    if (sub.isNotBlank()) Text(sub, color = Color.White.copy(alpha = 0.7f), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (tv) Text("تلقاها في «المباريات»", color = Gold, fontSize = 11.sp)
                }
                // The remote stays on the player: on a TV the bar only tells; on touch screens it has its buttons.
                if (!tv) {
                    Text(
                        "شاهد", color = Color(0xFF111111), fontWeight = FontWeight.Bold, fontSize = 14.sp,
                        modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(Gold).clickable {
                            note = null
                            runCatching { context.startActivity(com.alyoushw.watchhub.data.MatchLinks.intent(context, n.match.leagueSlug, n.match.id)) }
                        }.padding(horizontal = 14.dp, vertical = 6.dp),
                    )
                    n.scorer?.let { GoalXButton(it, n.minute.orEmpty(), n.match.startMs) }
                    Icon(Icons.Filled.Close, contentDescription = "سكّر", tint = Color.White.copy(alpha = 0.7f),
                        modifier = Modifier.size(28.dp).clip(CircleShape).clickable { note = null }.padding(4.dp))
                }
            }
        }
    }
}
