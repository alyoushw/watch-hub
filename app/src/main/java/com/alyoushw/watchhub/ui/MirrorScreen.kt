package com.alyoushw.watchhub.ui

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.alyoushw.watchhub.mirror.MirrorDiscovery
import com.alyoushw.watchhub.mirror.MirrorPrefs
import com.alyoushw.watchhub.mirror.MirrorSendService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** «عرض الشاشة» from the «المزيد» page: send this phone's screen, and / or receive one (TV, car screen). */
@Composable
fun MirrorScreen() {
    val tv = isTv()
    val scroll = rememberScrollState()
    Column(
        Modifier.fillMaxSize().tvScrollAssist(scroll).verticalScroll(scroll).readableWidth().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("عرض الشاشة", fontSize = 24.sp, fontWeight = FontWeight.ExtraBold)
        MirrorContent(tv)
    }
}

/** The same content in the settings page. */
@Composable
fun MirrorContent(tv: Boolean = isTv()) {
    if (tv) {
        MirrorReceiveSection(focusFirst = true)
    } else {
        MirrorSendSection()
        HorizontalDivider(Modifier.padding(vertical = 8.dp))
        OtherScreensSection()
        HorizontalDivider(Modifier.padding(vertical = 8.dp))
        MirrorReceiveSection(focusFirst = false)
    }
}

@Composable
private fun MirrorHeader(icon: ImageVector, title: String, sub: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Icon(icon, contentDescription = null, tint = Gold, modifier = Modifier.size(24.dp))
        Text(title, fontSize = 19.sp, fontWeight = FontWeight.Bold)
    }
    Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun MirrorSwitchRow(title: String, sub: String, checked: Boolean, modifier: Modifier = Modifier, onChange: (Boolean) -> Unit) {
    // The whole row is the button (the TV remote reaches it and its frame shows); the switch only shows the state.
    Row(
        modifier.fillMaxWidth().focusFrame(RoundedCornerShape(14.dp)).clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer).clickable { onChange(!checked) }
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
            Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}

@Composable
private fun MirrorActionRow(title: String, value: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().focusFrame(RoundedCornerShape(14.dp)).clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, modifier = Modifier.weight(1f))
        Text(value, color = Gold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** The TV / car screen side: on or off, its name, and the code a phone types the first time. */
@Composable
fun MirrorReceiveSection(focusFirst: Boolean) {
    val context = LocalContext.current
    var on by remember { mutableStateOf(MirrorPrefs.receiving(context)) }
    var name by remember { mutableStateOf(MirrorPrefs.name(context)) }
    var ask by remember { mutableStateOf(MirrorPrefs.askCode(context)) }
    var code by remember { mutableStateOf(MirrorPrefs.code(context)) }
    var renaming by remember { mutableStateOf(false) }
    val address = remember(on) { MirrorPrefs.localAddress() }
    val first = remember { FocusRequester() }
    if (focusFirst) LaunchedEffect(Unit) { runCatching { first.requestFocus() } }

    MirrorHeader(WhIcons.Cast, "استقبال عرض الشاشة", "للتلفزيون وشاشة السيارة: يخلي جوالك يعرض شاشته هنا، ويطلع هذا الجهاز في قائمة البث (DLNA) في أي جوال على نفس الواي فاي، حتى لو ما فيه Watch Hub.")
    MirrorSwitchRow("استقبال عرض الشاشة", if (on) "مفعّل" else "مطفي", on, Modifier.focusRequester(first)) {
        on = it
        MirrorPrefs.setReceiving(context, it)
    }
    if (on) {
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Gold.copy(alpha = 0.10f))
                .border(1.dp, Gold.copy(alpha = 0.35f), RoundedCornerShape(16.dp)).padding(18.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(Modifier.size(64.dp).clip(CircleShape).border(2.dp, Gold, CircleShape), contentAlignment = Alignment.Center) {
                Icon(WhIcons.Cast, contentDescription = null, tint = Gold, modifier = Modifier.size(32.dp))
            }
            Text("$name جاهز", fontSize = 18.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            Text("افتح Watch Hub في الجوال واضغط «عرض الشاشة» ثم «ابدأ العرض». ومن أي جوال: زر البث في تطبيق الفيديو أو Smart View ثم اختار «$name»", fontSize = 13.sp, textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (ask) {
                Text(code.toCharArray().joinToString("  "), fontSize = 30.sp, fontWeight = FontWeight.ExtraBold, color = Gold)
                Text("رمز التأكيد", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            address?.let { Text("العنوان: $it", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        Text("خل Watch Hub مفتوح في هذا الجهاز وقت العرض.", style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    MirrorActionRow("اسم الجهاز", name) { renaming = true }
    MirrorSwitchRow("رمز التأكيد", "يطلب الرمز من الجوال أول مرة يتصل", ask) {
        ask = it
        MirrorPrefs.setAskCode(context, it)
    }
    if (ask) MirrorActionRow("رمز جديد", "غيّر الرمز") { code = MirrorPrefs.newCode(context) }

    if (renaming) {
        var text by remember { mutableStateOf(name) }
        val field = remember { FocusRequester() }
        LaunchedEffect(Unit) { runCatching { field.requestFocus() } }
        AlertDialog(
            onDismissRequest = { renaming = false },
            title = { Text("اسم الجهاز") },
            text = { OutlinedTextField(text, { text = it.take(28) }, singleLine = true, modifier = Modifier.fillMaxWidth().focusRequester(field)) },
            confirmButton = {
                TextButton(modifier = Modifier.focusFrame(), onClick = {
                    if (text.isNotBlank()) { MirrorPrefs.setName(context, text); name = MirrorPrefs.name(context) }
                    renaming = false
                }) { Text("حفظ") }
            },
            dismissButton = { TextButton(modifier = Modifier.focusFrame(), onClick = { renaming = false }) { Text("إلغاء") } },
        )
    }
}

/** The phone side: the screens found on the Wi-Fi, sound on/off, and «ابدأ العرض». */
@Composable
private fun MirrorSendSection() {
    val context = LocalContext.current
    val discovery = remember { MirrorDiscovery(context) }
    DisposableEffect(Unit) {
        discovery.start()
        onDispose { discovery.stop() }
    }
    val found by discovery.devices.collectAsStateWithLifecycle()
    val active by MirrorSendService.active.collectAsStateWithLifecycle()
    var typed by remember { mutableStateOf<List<MirrorDiscovery.Device>>(emptyList()) }
    var scanned by remember { mutableStateOf<List<MirrorDiscovery.Device>>(emptyList()) }
    var scanning by remember { mutableStateOf(false) }
    val known = remember { MirrorPrefs.known(context) }
    val ownName = remember { if (MirrorPrefs.receiving(context)) MirrorPrefs.name(context) else null }
    // Found now first, then knocked-on addresses, typed ones, and screens used before.
    val devices = (found + scanned + typed + known).filter { it.name != ownName }
        .distinctBy { it.host + ":" + it.port }.distinctBy { it.name }
    // Where the network hides devices (car screens, a phone's hotspot): knock on every address of this network.
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(1_500)
        scanning = true
        scanned = try { MirrorDiscovery.scan() } catch (c: kotlinx.coroutines.CancellationException) { throw c } catch (_: Exception) { emptyList() }
        scanning = false
    }
    var chosen by remember { mutableStateOf<MirrorDiscovery.Device?>(null) }
    var sound by remember { mutableStateOf(MirrorPrefs.sound(context)) }
    var busy by remember { mutableStateOf(false) }
    var askCode by remember { mutableStateOf<MirrorDiscovery.Device?>(null) }
    var addAddress by remember { mutableStateOf(false) }
    var pending by remember { mutableStateOf<Pair<MirrorDiscovery.Device, String>?>(null) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(devices.size) { if (chosen == null && devices.size == 1) chosen = devices.first() }

    fun toast(t: String) = Toast.makeText(context, t, Toast.LENGTH_LONG).show()

    val consent = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val (d, code) = pending ?: return@rememberLauncherForActivityResult
        pending = null
        val data = r.data
        if (r.resultCode != Activity.RESULT_OK || data == null) return@rememberLauncherForActivityResult
        val i = Intent(context, MirrorSendService::class.java)
            .putExtra("code", r.resultCode).putExtra("data", data)
            .putExtra("name", d.name).putExtra("host", d.host).putExtra("port", d.port).putExtra("pin", code)
            .putExtra("sound", sound)
        try {
            if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(i) else context.startService(i)
        } catch (_: Exception) { toast("ما قدرنا نبدأ عرض الشاشة") }
    }
    fun askScreen() {
        val mpm = context.getSystemService(MediaProjectionManager::class.java)
        if (mpm == null) { toast("هذا الجوال ما يدعم عرض الشاشة"); return }
        try { consent.launch(mpm.createScreenCaptureIntent()) } catch (_: Exception) { toast("هذا الجوال ما يدعم عرض الشاشة") }
    }
    val mic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { askScreen() }

    fun go(d: MirrorDiscovery.Device, code: String) {
        busy = true
        scope.launch {
            val r = withContext(Dispatchers.IO) { MirrorDiscovery.check(context, d.host, d.port, code) }
            busy = false
            when (r) {
                1 -> {
                    MirrorPrefs.saveCode(context, d.name, code)
                    MirrorPrefs.remember(context, d)
                    pending = d to code
                    val needMic = sound && Build.VERSION.SDK_INT >= 29 &&
                        context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED
                    if (needMic) mic.launch(Manifest.permission.RECORD_AUDIO) else askScreen()
                }
                2 -> { if (code.isNotEmpty()) toast("الرمز غلط، شوف الرمز على الشاشة"); askCode = d }
                3 -> toast("الجهاز مشغول، أو «استقبال عرض الشاشة» مطفي فيه")
                else -> toast("ما قدرنا نوصل للجهاز. تأكد إنكم على نفس الواي فاي")
            }
        }
    }

    MirrorHeader(WhIcons.Cast, "اعرض شاشتي", "اختار التلفزيون أو شاشة السيارة. لازم يكون فيها Watch Hub و«استقبال عرض الشاشة» مفعّل، وعلى نفس الواي فاي.")
    val shown = active
    if (shown != null) {
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Gold.copy(alpha = 0.10f)).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.size(9.dp).clip(CircleShape).background(Color(0xFFE0453A)))
                Text("شاشتك معروضة على $shown", fontWeight = FontWeight.Bold)
            }
            Button(
                onClick = { MirrorSendService.stop(context) },
                colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Color(0xFF1C1206)),
                modifier = Modifier.fillMaxWidth().focusFrame(),
            ) { Text("إيقاف العرض", fontWeight = FontWeight.Bold) }
        }
        return
    }
    if (devices.isEmpty() || scanning) {
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surfaceContainer).padding(14.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            CircularProgressIndicator(Modifier.size(20.dp), color = Gold, strokeWidth = 2.dp)
            Text(if (devices.isEmpty()) "ندوّر على الأجهزة…" else "ندوّر على أجهزة ثانية…", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    devices.forEach { d ->
        val sel = chosen?.host == d.host && chosen?.port == d.port
        Row(
            Modifier.fillMaxWidth().focusFrame(RoundedCornerShape(14.dp)).clip(RoundedCornerShape(14.dp))
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .then(if (sel) Modifier.border(2.dp, Gold, RoundedCornerShape(14.dp)) else Modifier)
                .clickable { chosen = d }.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(Modifier.size(40.dp).clip(CircleShape).background(Gold.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
                Icon(if (d.tv) WhIcons.Tv else WhIcons.Car, contentDescription = null, tint = Gold, modifier = Modifier.size(22.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(d.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(if (d.tv) "تلفزيون" else "شاشة", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (sel) Icon(Icons.Filled.Check, contentDescription = null, tint = Gold, modifier = Modifier.size(22.dp))
        }
    }
    TextButton(onClick = { addAddress = true }, modifier = Modifier.focusFrame()) { Text("ما لقيت جهازك؟ اكتب عنوانه", color = Gold) }
    MirrorSwitchRow("الصوت", if (Build.VERSION.SDK_INT >= 29) "يطلع من التلفزيون أو الشاشة" else "يحتاج أندرويد 10 أو أحدث", sound && Build.VERSION.SDK_INT >= 29) {
        sound = it
        MirrorPrefs.setSound(context, it)
    }
    Button(
        onClick = { chosen?.let { d -> go(d, MirrorPrefs.savedCode(context, d.name)) } },
        enabled = chosen != null && !busy,
        colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Color(0xFF1C1206)),
        modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp).focusFrame(),
    ) { Text(if (busy) "نتصل…" else "ابدأ العرض", fontWeight = FontWeight.Bold, fontSize = 16.sp) }

    askCode?.let { d ->
        var pin by remember(d) { mutableStateOf("") }
        val field = remember { FocusRequester() }
        LaunchedEffect(d) { runCatching { field.requestFocus() } }
        AlertDialog(
            onDismissRequest = { askCode = null },
            title = { Text("رمز التأكيد") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("اكتب الرمز اللي يطلع على «${d.name}»")
                    OutlinedTextField(pin, { v -> pin = v.filter(Char::isDigit).take(4) }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        modifier = Modifier.fillMaxWidth().focusRequester(field))
                }
            },
            confirmButton = {
                TextButton(modifier = Modifier.focusFrame(), enabled = pin.length == 4, onClick = { askCode = null; go(d, pin) }) { Text("تم") }
            },
            dismissButton = { TextButton(modifier = Modifier.focusFrame(), onClick = { askCode = null }) { Text("إلغاء") } },
        )
    }
    if (addAddress) {
        var host by remember { mutableStateOf(MirrorPrefs.lastHost(context)) }
        val field = remember { FocusRequester() }
        LaunchedEffect(Unit) { runCatching { field.requestFocus() } }
        AlertDialog(
            onDismissRequest = { addAddress = false },
            title = { Text("عنوان الجهاز") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("تلقاه تحت «استقبال عرض الشاشة» في التلفزيون أو الشاشة، مثل 192.168.1.20")
                    OutlinedTextField(host, { v -> host = v.filter { it.isDigit() || it == '.' }.take(15) }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.fillMaxWidth().focusRequester(field))
                }
            },
            confirmButton = {
                TextButton(modifier = Modifier.focusFrame(), enabled = isIpv4(host), onClick = {
                    val d = MirrorDiscovery.Device(host, host, 47830, true)
                    MirrorPrefs.setLastHost(context, host)
                    typed = typed.filter { it.host != host } + d
                    chosen = d
                    addAddress = false
                }) { Text("إضافة") }
            },
            dismissButton = { TextButton(modifier = Modifier.focusFrame(), onClick = { addAddress = false }) { Text("إلغاء") } },
        )
    }
}

/**
 * Screens without Watch Hub: a Google Cast device or a DLNA TV stays chosen, and every video played in Watch Hub goes
 * to it in full quality (the phone is the remote). The whole phone screen goes to Google Cast through Android's own «بث الشاشة».
 */
@Composable
private fun OtherScreensSection() {
    val context = LocalContext.current
    val activity = remember(context) {
        var c: android.content.Context? = context
        while (c is android.content.ContextWrapper && c !is Activity) c = c.baseContext
        c as? Activity
    }
    val scope = rememberCoroutineScope()
    val changed by com.alyoushw.watchhub.mirror.ScreenTarget.changed.collectAsStateWithLifecycle()
    val google = remember(changed) { com.alyoushw.watchhub.mirror.ScreenTarget.googleName }
    val dlna = remember(changed) { com.alyoushw.watchhub.mirror.ScreenTarget.dlna }
    var searching by remember { mutableStateOf(false) }
    var tvs by remember { mutableStateOf<List<com.alyoushw.watchhub.player.casting.DlnaDevice>?>(null) }
    var choice by remember { mutableStateOf(MirrorPrefs.playChoice(context)) }
    fun toast(t: String) = Toast.makeText(context, t, Toast.LENGTH_LONG).show()

    MirrorHeader(WhIcons.Tv, "كروم كاست و DLNA", "اختار الشاشة مرة، وأي فيديو تشغّله في Watch Hub يروح لها بجودة كاملة، والجوال يصير ريموت.")
    val current = google ?: dlna?.name
    if (current != null) {
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Gold.copy(alpha = 0.10f)).padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(WhIcons.Cast, null, tint = Gold, modifier = Modifier.size(22.dp))
            Column(Modifier.weight(1f)) {
                Text(current, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(if (google != null) "Google Cast" else "DLNA", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            TextButton(modifier = Modifier.focusFrame(), onClick = {
                if (google != null && activity != null) com.alyoushw.watchhub.player.casting.GoogleScreen.forget(activity)
                com.alyoushw.watchhub.mirror.ScreenTarget.setDlna(null)
                com.alyoushw.watchhub.mirror.ScreenTarget.setGoogle(null)
            }) { Text("فصل", color = Gold) }
        }
    }
    MirrorActionRow("كروم كاست / Google TV", "اختيار") {
        if (activity == null) return@MirrorActionRow
        com.alyoushw.watchhub.player.casting.GoogleScreen.pick(activity) { toast(it) }
    }
    MirrorActionRow("تلفزيون DLNA", if (searching) "ندوّر…" else "بحث") {
        if (searching) return@MirrorActionRow
        searching = true
        scope.launch {
            tvs = try { com.alyoushw.watchhub.player.casting.Dlna(context.applicationContext).discover() }
                catch (c: kotlinx.coroutines.CancellationException) { throw c } catch (_: Exception) { emptyList() }
            searching = false
            if (tvs.isNullOrEmpty()) toast("ما لقينا تلفزيونات DLNA على نفس الواي فاي")
        }
    }
    tvs?.forEach { d ->
        val sel = dlna?.controlUrl == d.controlUrl
        Row(
            Modifier.fillMaxWidth().focusFrame(RoundedCornerShape(14.dp)).clip(RoundedCornerShape(14.dp))
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .then(if (sel) Modifier.border(2.dp, Gold, RoundedCornerShape(14.dp)) else Modifier)
                .clickable { com.alyoushw.watchhub.mirror.ScreenTarget.setDlna(d) }.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(WhIcons.Tv, null, tint = Gold, modifier = Modifier.size(22.dp))
            Text(d.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            if (sel) Icon(Icons.Filled.Check, contentDescription = null, tint = Gold, modifier = Modifier.size(22.dp))
        }
    }
    MirrorActionRow("اعرض الجوال كامل على كروم كاست", "بث الشاشة") {
        val opened = listOf(Intent(android.provider.Settings.ACTION_CAST_SETTINGS), Intent("android.settings.WIFI_DISPLAY_SETTINGS"))
            .any { i -> runCatching { context.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess }
        if (!opened) toast("افتح «بث الشاشة» أو Smart View من قائمة الإشعارات فوق")
    }
    if (choice != "ask") {
        MirrorActionRow("وين أشغّل الفيديو", if (choice == "screen") "دايم على الشاشة · غيّر" else "دايم على الجوال · غيّر") {
            MirrorPrefs.setPlayChoice(context, "ask")
            choice = "ask"
            toast("بنسألك «وين تبي تشغّله؟» من جديد")
        }
    }
}

internal fun isIpv4(s: String): Boolean {
    val parts = s.split('.')
    return parts.size == 4 && parts.all { p -> p.isNotEmpty() && p.length <= 3 && p.all(Char::isDigit) && p.toInt() in 0..255 }
}
