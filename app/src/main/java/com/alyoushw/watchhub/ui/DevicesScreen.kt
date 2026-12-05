package com.alyoushw.watchhub.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.alyoushw.watchhub.data.CloudSync
import kotlinx.coroutines.launch

/** «أجهزتي»: every device signed in to your account (past ones too), with sign-out, rename and remove. */
@Composable
fun DevicesScreen() {
    val cloud = appContainer().cloud
    val state by cloud.state.collectAsStateWithLifecycle()
    val devices by cloud.devices.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var confirm by remember { mutableStateOf<CloudSync.Device?>(null) }
    var removing by remember { mutableStateOf<CloudSync.Device?>(null) }
    var renaming by remember { mutableStateOf<CloudSync.Device?>(null) }
    var howTo by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    val list = rememberLazyListState()
    LazyColumn(
        Modifier.fillMaxSize().tvScrollAssist(list), state = list,
        contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item { Text("أجهزتي", fontSize = 24.sp, fontWeight = FontWeight.ExtraBold) }
        if (state !is CloudSync.State.SignedIn) {
            item { Text("سجّل دخولك من الإعدادات عشان تشوف أجهزتك.") }
            return@LazyColumn
        }
        item { Text("كل الأجهزة اللي سبق سجّلت دخولك فيها بحسابك. الجهاز اللي طلع (خرج) تقدر ترجّعه لحسابك بضغطة «تسجيل دخول» من هنا، بدون ما تمسك ذاك الجهاز.", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        item {
            OutlinedButton(onClick = { howTo = true }, modifier = Modifier.focusFrame()) { Text("➕ أضف جهاز جديد بالمسح") }
        }
        message?.let { m -> item { Text(m, color = Gold) } }
        if (devices.isEmpty()) item { Text("ما فيه أجهزة ظاهرة بعد. الأجهزة تظهر هنا بعد ما تفتح عليها آخر نسخة من التطبيق.") }
        items(devices, key = { it.id }) { d ->
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surfaceContainer).padding(14.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(if (d.tv) WhIcons.Tv else WhIcons.Person, contentDescription = null, tint = if (d.signedOut) MaterialTheme.colorScheme.onSurfaceVariant else Gold, modifier = Modifier.size(30.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        d.name + when { d.mine -> "  (هذا الجهاز)"; d.signedOut -> "  (خرج)"; else -> "" },
                        fontWeight = FontWeight.Bold,
                        color = if (d.signedOut && !d.mine) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                    )
                    Text("آخر استخدام: ${shortWhen(d.lastSeen)}" + (d.version?.let { " · نسخة $it" } ?: ""), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                OutlinedButton(onClick = { renaming = d }, modifier = Modifier.focusFrame()) { Text("اسم الجهاز") }
                when {
                    d.signedOut && !d.mine -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(
                            onClick = {
                                scope.launch {
                                    message = runCatching { cloud.reloginDevice(d) }.fold(
                                        { "أرسلنا طلب الدخول لـ ${d.name}. بيدخل حسابك أول ما يفتح التطبيق على ذاك الجهاز ويكون متصل بالنت." },
                                        { "ما قدرنا: ${it.message?.take(80)}" },
                                    )
                                }
                            },
                            modifier = Modifier.focusFrame(),
                        ) { Text("تسجيل دخول") }
                        OutlinedButton(onClick = { removing = d }, modifier = Modifier.focusFrame()) { Text("حذف") }
                    }
                    else -> OutlinedButton(onClick = { confirm = d }, modifier = Modifier.focusFrame()) { Text("تسجيل خروج") }
                }
            }
        }
    }

    confirm?.let { d ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text("تسجيل خروج من ${d.name}؟") },
            text = { Text(if (d.mine) "بتطلع من حسابك على هذا الجهاز." else "الجهاز بيطلع من حسابك أول ما يكون متصل بالنت.") },
            confirmButton = {
                TextButton(modifier = Modifier.focusFrame(), onClick = {
                    confirm = null
                    scope.launch {
                        message = runCatching { cloud.signOutDevice(d) }.fold({ if (d.mine) null else "تم. ${d.name} بيطلع من حسابك." }, { "ما قدرنا: ${it.message?.take(80)}" })
                    }
                }) { Text("اطلع", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(modifier = Modifier.focusFrame(), onClick = { confirm = null }) { Text("إلغاء") } },
        )
    }

    removing?.let { d ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text("حذف ${d.name} من القائمة؟") },
            text = { Text("بينحذف الجهاز من قائمة أجهزتك. لو فتحت التطبيق عليه ودخلت مرة ثانية بيرجع يظهر.") },
            confirmButton = {
                TextButton(modifier = Modifier.focusFrame(), onClick = {
                    removing = null
                    scope.launch { message = runCatching { cloud.removeDevice(d) }.fold({ null }, { "ما قدرنا: ${it.message?.take(80)}" }) }
                }) { Text("احذف", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(modifier = Modifier.focusFrame(), onClick = { removing = null }) { Text("إلغاء") } },
        )
    }

    renaming?.let { d ->
        var name by remember(d.id) { mutableStateOf(d.name) }
        AlertDialog(
            onDismissRequest = { renaming = null },
            title = { Text("اسم هذا الجهاز") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("يظهر هذا الاسم لك في «أجهزتي» على كل أجهزتك" + if (!d.mine) "، حتى هذا الجهاز وأنت بعيد عنه." else ".", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    OutlinedTextField(name, { name = it }, singleLine = true, modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = {
                TextButton(modifier = Modifier.focusFrame(), enabled = name.isNotBlank(), onClick = {
                    val newName = name
                    renaming = null
                    scope.launch { message = runCatching { cloud.renameDevice(d, newName) }.fold({ "تم تغيير اسم الجهاز." }, { "ما قدرنا: ${it.message?.take(80)}" }) }
                }) { Text("حفظ") }
            },
            dismissButton = { TextButton(modifier = Modifier.focusFrame(), onClick = { renaming = null }) { Text("إلغاء") } },
        )
    }

    if (howTo) AlertDialog(
        onDismissRequest = { howTo = false },
        title = { Text("تسجيل دخول جهاز جديد بالمسح") },
        text = {
            Text(
                "تقدر تدخّل حسابك في أي جهاز جديد (تلفزيون أو جوال) بدون ما تكتب كلمة المرور فيه:\n\n" +
                    "١. على الجهاز الجديد: افتح Watch Hub ← الإعدادات ← حسابك ← «دخول بالمسح»، بيطلع رمز QR.\n" +
                    "٢. من هذا الجوال (المسجّل دخولك فيه): صوّر الرمز بالكاميرا، بيفتح التطبيق ويسألك تسمح.\n" +
                    "٣. اضغط «اسمح»، والجهاز الجديد يدخل حسابك على طول.",
                fontSize = 14.sp, lineHeight = 22.sp,
            )
        },
        confirmButton = { TextButton(modifier = Modifier.focusFrame(), onClick = { howTo = false }) { Text("تمام") } },
    )
}

private fun shortWhen(ms: Long): String =
    if (ms <= 0) "—" else java.text.SimpleDateFormat("d/M/yyyy  HH:mm", java.util.Locale.ENGLISH).format(java.util.Date(ms))
