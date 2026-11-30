package com.alyoushw.watchhub.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.alyoushw.watchhub.data.PlayerInfo
import kotlinx.coroutines.launch

/** A player's small round photo (their initials until it loads / when there is none). Tapping it opens their page. */
@Composable
internal fun PlayerAvatar(name: String, fotmob: Long?, size: Dp, slug: String? = null, clickable: Boolean = true) {
    var id by remember(name, fotmob) { mutableStateOf(fotmob) }
    LaunchedEffect(name, fotmob, slug) { if (id == null && slug != null) id = runCatching { PlayerInfo.fotmobId(name, slug) }.getOrNull() }
    val initials = name.split(' ').filter { it.isNotBlank() }.let { p -> (p.firstOrNull()?.take(1).orEmpty() + (if (p.size > 1) p.last().take(1) else "")).uppercase() }
    Box(
        Modifier.size(size).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant)
            .then(if (clickable) Modifier.focusFrame(CircleShape).clickable { PlayerInfo.show(PlayerInfo.Ref(name, id, null, slug)) } else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        Text(initials, fontSize = (size.value * 0.36f).sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant)
        PlayerInfo.photo(id)?.let { AsyncImage(model = it, contentDescription = name, contentScale = ContentScale.Crop, modifier = Modifier.size(size)) }
    }
}

/** A player's name: the Arabic one when it is known (looked up once, then remembered), else as the source writes it. */
@Composable
internal fun playerName(name: String): String {
    var shown by remember(name) { mutableStateOf(PlayerInfo.arabicCached(name)?.ifBlank { null } ?: name) }
    LaunchedEffect(name) { runCatching { PlayerInfo.arabicName(name) }.getOrNull()?.let { shown = it } }
    return shown
}

/** Shows the player page asked for anywhere in the app (placed once, at the top of the app). */
@Composable
fun PlayerPageHost() {
    val context = LocalContext.current
    LaunchedEffect(Unit) { PlayerInfo.init(context.applicationContext) }
    val ref by PlayerInfo.open.collectAsState()
    ref?.let { r -> PlayerPage(r) { PlayerInfo.open.value = null } }
}

@Composable
private fun PlayerPage(r: PlayerInfo.Ref, onClose: () -> Unit) {
    val context = LocalContext.current
    var p by remember(r) { mutableStateOf<PlayerInfo.Profile?>(null) }
    var loaded by remember(r) { mutableStateOf(false) }
    // The page fills as the sources answer (the facts first); «جاري التحميل» stays only while something is still coming.
    LaunchedEffect(r) {
        PlayerInfo.cachedProfile(r)?.let { p = it; loaded = true }
        p = runCatching { PlayerInfo.profile(r) { partial -> p = partial } }.getOrNull() ?: p
        loaded = true
    }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize().steeringKeys(), color = MaterialTheme.colorScheme.background) {
            val listState = androidx.compose.foundation.lazy.rememberLazyListState()
            LazyColumn(Modifier.fillMaxSize().tvScrollAssist(listState), state = listState, contentPadding = PaddingValues(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item(key = "head") {
                    Column(Modifier.fillMaxWidth().padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(Modifier.fillMaxWidth()) { TextButton(modifier = Modifier.focusFrame(), onClick = onClose) { Text("‹ رجوع") } }
                        val photo = p?.photo ?: PlayerInfo.photo(r.fotmob)
                        // A player card: the player large on one side (his cut-out picture, over his match photo when
                        // there is one), his name, club and country on the other.
                        Box(
                            Modifier.fillMaxWidth().height(330.dp).clip(RoundedCornerShape(24.dp))
                                .background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color(0xFF2A2F45), Color(0xFF12141D)))),
                        ) {
                            p?.wide?.let { wide ->
                                AsyncImage(model = wide, contentDescription = null, contentScale = ContentScale.Crop, alignment = Alignment.TopCenter, modifier = Modifier.fillMaxSize(), alpha = 0.45f)
                                Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(Color(0xE612141D), Color(0x3312141D)))))
                            }
                            if (photo != null) AsyncImage(
                                model = photo, contentDescription = r.name, contentScale = ContentScale.Fit, alignment = Alignment.BottomCenter,
                                modifier = Modifier.align(Alignment.BottomEnd).height(300.dp).fillMaxWidth(0.48f).widthIn(max = 300.dp),
                            )
                            Column(Modifier.align(Alignment.TopStart).padding(18.dp).fillMaxWidth(0.58f).widthIn(max = 460.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Box(Modifier.size(64.dp).clip(RoundedCornerShape(14.dp)).background(Color.White), contentAlignment = Alignment.Center) {
                                    Text(r.name.split(' ').mapNotNull { it.firstOrNull()?.toString() }.take(2).joinToString("").uppercase(), fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Color.DarkGray)
                                    if (photo != null) AsyncImage(model = photo, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.size(64.dp))
                                }
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    p?.teamLogo?.let { TeamLogo(it, p?.team.orEmpty(), 30.dp) }
                                    p?.number?.let { Text(it, fontWeight = FontWeight.Bold, color = Color.White, fontSize = 13.sp, modifier = Modifier.clip(CircleShape).background(Color(0xFF3D5AFE)).padding(horizontal = 7.dp, vertical = 2.dp)) }
                                    p?.flag?.let { AsyncImage(model = it, contentDescription = null, modifier = Modifier.size(30.dp)) }
                                }
                                Text(p?.arabic ?: playerName(r.name), fontSize = 26.sp, fontWeight = FontWeight.Bold, color = Color.White, lineHeight = 30.sp)
                                p?.team?.let { Text(it, fontSize = 15.sp, color = Color(0xFFB8BCCB)) }
                                val latin = p?.name ?: r.name
                                if ((p?.arabic ?: "") != latin) Text(latin, fontSize = 13.sp, color = Color(0xFF8E93A6))
                            }
                        }
                        // The club and the national team, like a player card: each opens its own page.
                        val scope = androidx.compose.runtime.rememberCoroutineScope()
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            p?.team?.let { t ->
                                Row(
                                    Modifier.focusFrame(RoundedCornerShape(50)).clip(RoundedCornerShape(50)).background(MaterialTheme.colorScheme.surfaceContainer)
                                        .clickable { p?.club?.let { PlayerInfo.back = r; PlayerInfo.open.value = null; PlayerInfo.openClub.value = it } }.padding(horizontal = 12.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    TeamLogo(p?.teamLogo, t, 26.dp)
                                    Text(t + (p?.number?.let { " · $it" } ?: ""), fontSize = 15.sp)
                                }
                            }
                            p?.country?.let { c ->
                                Row(
                                    Modifier.focusFrame(RoundedCornerShape(50)).clip(RoundedCornerShape(50)).background(MaterialTheme.colorScheme.surfaceContainer)
                                        .clickable { val en = p?.countryEn ?: return@clickable; scope.launch {
                                            val t = PlayerInfo.nationalTeam(en, c)
                                            if (t != null) { PlayerInfo.back = r; PlayerInfo.open.value = null; PlayerInfo.openClub.value = t }
                                            else android.widget.Toast.makeText(context, "ما لقينا صفحة منتخب $c", android.widget.Toast.LENGTH_SHORT).show()
                                        } }
                                        .padding(horizontal = 12.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    p?.flag?.let { AsyncImage(model = it, contentDescription = c, modifier = Modifier.size(26.dp)) }
                                    Text(c, fontSize = 15.sp)
                                }
                            }
                        }
                    }
                }
                if (!loaded) item { Text("جاري التحميل…", Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
                val x = p
                if (loaded && x == null) item { Text("ما قدرنا نجيب معلومات هذا اللاعب.", Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
                if (x != null) {
                    item(key = "facts") {
                        // The key facts as cards in a row (position, age, height, weight…), then the rest as lines.
                        androidx.compose.foundation.lazy.LazyRow(contentPadding = PaddingValues(horizontal = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            val cards = listOfNotNull(x.position?.let { "المركز" to it }, x.age?.let { "العمر" to it }, x.height?.let { "الطول" to it }, x.weight?.let { "الوزن" to it }, x.number?.let { "الرقم" to it })
                            items(cards.size) { i ->
                                val (k, v) = cards[i]
                                Column(
                                    Modifier.focusFrame(RoundedCornerShape(16.dp)).clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceContainer).clickable { }
                                        .padding(horizontal = 18.dp, vertical = 12.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                ) {
                                    Text(v, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                                    Text(k, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                    if (x.born != null || x.country != null) item(key = "facts2") {
                        Section("معلومات") {
                            listOfNotNull(x.born?.let { "تاريخ الميلاد" to it }, x.country?.let { "الجنسية" to it }).forEach { (k, v) -> Line(k, v, if (k == "الجنسية") x.flag else null) }
                        }
                    }
                    if (x.season.isNotEmpty()) item(key = "season") {
                        Section("هذا الموسم في الدوري", readOnly = true) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                                x.season.forEach { (k, v) ->
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Text(v, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                                        Text(k, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                        }
                    }
                    if (x.career.isNotEmpty()) item(key = "career") {
                        Section("المسيرة") {
                            x.career.forEach { c ->
                                Row(Modifier.fillMaxWidth().focusFrame(RoundedCornerShape(10.dp)).clickable { }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    TeamLogo(c.logo, c.name, 30.dp)
                                    Text(c.name, Modifier.weight(1f), fontSize = 15.sp)
                                    Text(c.seasons, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                    if (x.moves.isNotEmpty()) item(key = "moves") {
                        Section("الانتقالات") {
                            x.moves.forEach { m ->
                                Column(Modifier.fillMaxWidth().focusFrame(RoundedCornerShape(10.dp)).clickable { }.padding(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Row(Modifier.fillMaxWidth()) {
                                        Text(m.date, Modifier.weight(1f), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        if (m.fee.isNotBlank()) Text(m.fee, fontSize = 12.sp, color = MaterialTheme.colorScheme.primary)
                                    }
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        TeamLogo(m.fromLogo, m.from, 24.dp); Text(m.from, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 14.sp)
                                        Text("←", color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        TeamLogo(m.toLogo, m.to, 24.dp); Text(m.to, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 14.sp)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Section(title: String, readOnly: Boolean = false, content: @Composable () -> Unit) {
    val tvStop = if (readOnly && isTv()) Modifier.focusFrame(RoundedCornerShape(18.dp)).focusable() else Modifier
    Column(
        Modifier.padding(horizontal = 14.dp).fillMaxWidth().then(tvStop).clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.surfaceContainer).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(title, fontWeight = FontWeight.Bold, fontSize = 17.sp, color = MaterialTheme.colorScheme.primary)
        content()
    }
}

@Composable
private fun Line(k: String, v: String, flag: String?) {
    Row(Modifier.fillMaxWidth().focusFrame(RoundedCornerShape(8.dp)).clickable { }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(k, Modifier.weight(1f), fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (flag != null) { AsyncImage(model = flag, contentDescription = null, modifier = Modifier.size(22.dp)); Spacer(Modifier.size(6.dp)) }
        Text(v, fontSize = 15.sp, fontWeight = FontWeight.Bold)
    }
}

@Suppress("unused")
private val keepColor = Color.Unspecified
