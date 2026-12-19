package com.alyoushw.watchhub.player.casting

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.alyoushw.watchhub.player.PlayerIcons
import com.alyoushw.watchhub.ui.Gold

@Composable
internal fun PhoneCastButton(controller: PhoneCastController) {
    TextButton(onClick = { controller.dialog = true }, contentPadding = PaddingValues(4.dp)) {
        Icon(PlayerIcons.Cast, contentDescription = "البث إلى التلفاز", tint = if (controller.connected) Gold else Color.White)
        Spacer(Modifier.width(5.dp))
        Text("كروم كاست", color = if (controller.connected) Gold else Color.White)
    }
}

@Composable
internal fun PhoneCastPanel(controller: PhoneCastController) {
    // A direct cast survives leaving the player, so Back simply exits; the button still stops it.
    BackHandler(enabled = controller.connected && !controller.dialog && !controller.direct) { controller.disconnect() }
    // Remote transport controls replace local playback controls while the TV is playing.
    if (controller.connected) Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
        PhoneCastButtonInCorner(controller)
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.padding(20.dp)) {
            Icon(PlayerIcons.Cast, null, Modifier.size(56.dp), tint = Gold)
            Text("${controller.protocol} · ${controller.deviceName}", color = Color.White, textAlign = TextAlign.Center)
            Text(if (controller.remotePlaying) "يتم التشغيل على جهاز البث" else "التحكم بالتشغيل على جهاز البث", color = Color.LightGray)
            Text(if (controller.direct) "التلفاز يشغّل الرابط بنفسه؛ تقدر تقفل الجوال أو تطلع من التطبيق."
                else "الفيديو يمر عبر الجوال؛ خلّه شغالاً وعلى نفس شبكة Wi-Fi.", color = Color.LightGray, textAlign = TextAlign.Center)
            if (!controller.live) Text(castTime(controller.remotePosition), color = Color.LightGray)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (!controller.live && controller.duration > 0) OutlinedButton(onClick = { controller.seekBy(-10_000) }) { Text("−10 ث") }
                Button(onClick = controller::togglePlay) { Text(if (controller.remotePlaying) "إيقاف مؤقت" else "تشغيل") }
                if (!controller.live && controller.duration > 0) OutlinedButton(onClick = { controller.seekBy(30_000) }) { Text("+30 ث") }
            }
            if (controller.canNext) OutlinedButton(onClick = controller::next) { Text("التالي") }
            OutlinedButton(onClick = { controller.disconnect() }) { Text("إيقاف البث والعودة للجوال") }
            controller.error?.let { Text(it, color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center) }
        }
    }
    if (controller.dialog) AlertDialog(onDismissRequest = controller::dismissDialog, title = { Text("البث إلى التلفاز") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            if (controller.connected) {
                Text("${controller.protocol} · ${controller.deviceName}")
                Button(onClick = controller::togglePlay, modifier = Modifier.fillMaxWidth()) { Text(if (controller.remotePlaying) "إيقاف مؤقت" else "تشغيل") }
                OutlinedButton(onClick = { controller.disconnect(); controller.dialog = false }, modifier = Modifier.fillMaxWidth()) { Text("إيقاف البث") }
            } else if (controller.whPicker) {
                Text("شاشات فيها Watch Hub على نفس الواي فاي")
                val need = controller.whNeedCode
                if (need != null) {
                    var code by remember(need.host) { mutableStateOf("") }
                    Text("اكتب رمز التأكيد اللي يطلع في «${need.name}»")
                    OutlinedTextField(code, { v -> code = v.filter { it.isDigit() }.take(4) }, singleLine = true,
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.NumberPassword),
                        modifier = Modifier.fillMaxWidth())
                    Button(onClick = { controller.watchHub(need, code) }, enabled = code.length == 4 && !controller.busy, modifier = Modifier.fillMaxWidth()) { Text("اعرض") }
                } else {
                    if (controller.whDevices.isEmpty()) Text("ندوّر… شغّل «استقبال عرض الشاشة» في التلفزيون أو السيارة من Watch Hub.",
                        style = MaterialTheme.typography.bodySmall)
                    controller.whDevices.forEach { device ->
                        OutlinedButton(onClick = { controller.watchHub(device) }, enabled = !controller.busy, modifier = Modifier.fillMaxWidth()) {
                            Text(device.name, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                        }
                    }
                }
                TextButton(onClick = { controller.whPicker = false; controller.whNeedCode = null }, enabled = !controller.busy) { Text("رجوع") }
            } else if (controller.dlnaPicker) {
                Text("DLNA · أجهزة تشغيل الفيديو على الشبكة")
                if (!controller.busy && controller.devices.isEmpty() && controller.error == null)
                    Text("لم يُعثر على أجهزة. تأكد من دعم التلفاز لـDLNA ومن اتصال الجهازين بشبكة Wi-Fi نفسها، دون عزل الأجهزة عن بعضها.")
                controller.devices.forEach { device ->
                    OutlinedButton(onClick = { controller.select(device) }, enabled = !controller.busy, modifier = Modifier.fillMaxWidth()) { Text(device.name) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    TextButton(onClick = controller::discoverDlna, enabled = !controller.busy) { Text("إعادة البحث") }
                    TextButton(onClick = { controller.dlnaPicker = false }, enabled = !controller.busy) { Text("رجوع") }
                }
            } else {
                Text("اختر نوع الجهاز. يجب أن يكون الجوال والتلفاز على شبكة Wi-Fi نفسها.")
                OutlinedButton(onClick = controller::discoverWatchHub, enabled = !controller.busy, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.fillMaxWidth()) { Text("شاشة فيها Watch Hub"); Text("تلفزيون أو سيارة: جودة كاملة، والجوال يصير ريموت", style = MaterialTheme.typography.bodySmall) }
                }
                OutlinedButton(onClick = controller::google, enabled = !controller.busy, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.fillMaxWidth()) { Text("Google Cast"); Text("Chromecast وأجهزة التلفاز الداعمة لـGoogle Cast", style = MaterialTheme.typography.bodySmall) }
                }
                OutlinedButton(onClick = controller::discoverDlna, enabled = !controller.busy, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.fillMaxWidth()) { Text("DLNA"); Text("التلفزيونات وأجهزة استقبال DLNA MediaRenderer", style = MaterialTheme.typography.bodySmall) }
                }
                Text("يعتمد التشغيل على دعم جهاز البث لصيغة الفيديو وترميزه. أبقِ الجوال متصلاً بالشبكة أثناء البث.", style = MaterialTheme.typography.bodySmall)
            }
            if (controller.busy) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                CircularProgressIndicator(Modifier.size(24.dp)); Text("جاري الاتصال…")
            }
            controller.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
    }, confirmButton = {}, dismissButton = { TextButton(onClick = controller::dismissDialog) { Text("إغلاق") } })
}

@Composable
private fun BoxScope.PhoneCastButtonInCorner(controller: PhoneCastController) {
    Box(Modifier.align(AbsoluteAlignment.TopLeft).padding(12.dp)) { PhoneCastButton(controller) }
}

private fun castTime(ms: Long): String {
    val s = ms / 1000
    return String.format(java.util.Locale.US, "%02d:%02d:%02d", s / 3600, s / 60 % 60, s % 60)
}

/** «وين تبي تشغّله؟»: the phone is shown on a screen (or one is chosen); the video can play there in full quality. */
@Composable
internal fun ScreenChoiceDialog(screen: String, onScreen: (remember: Boolean) -> Unit, onPhone: (remember: Boolean) -> Unit) {
    var keep by remember { mutableStateOf(false) }
    AlertDialog(onDismissRequest = { onPhone(false) }, title = { Text("وين تبي تشغّله؟") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(onClick = { onScreen(keep) }, modifier = Modifier.fillMaxWidth()) {
                Icon(PlayerIcons.Cast, null, Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text("على «$screen» بجودة كاملة", maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            }
            OutlinedButton(onClick = { onPhone(keep) }, modifier = Modifier.fillMaxWidth()) { Text("على الجوال") }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Checkbox(keep, { keep = it }, colors = CheckboxDefaults.colors(checkedColor = Gold))
                Text("لا تسألني مرة ثانية", style = MaterialTheme.typography.bodyMedium)
            }
            Text("على الشاشة يصير الجوال ريموت: إيقاف، تقديم، التالي.", style = MaterialTheme.typography.bodySmall, color = Color.Gray)
        }
    }, confirmButton = {})
}
