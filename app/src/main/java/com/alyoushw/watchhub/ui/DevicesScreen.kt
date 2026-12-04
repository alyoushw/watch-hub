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

/** «أجهزتي»: every device signed in to your account, with a button to sign any of them out from here. */
@Composable
fun DevicesScreen() {
    val cloud = appContainer().cloud
    val state by cloud.state.collectAsStateWithLifecycle()
    val devices by cloud.devices.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var confirm by remember { mutableStateOf<CloudSync.Device?>(null) }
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
        item { Text("الأجهزة المسجّل فيها دخول بحسابك. تقدر تطلّع أي جهاز من هنا، ويطلع بروحه أول ما يتصل بالنت.", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        message?.let { m -> item { Text(m, color = Gold) } }
        if (devices.isEmpty()) item { Text("ما فيه أجهزة ظاهرة بعد. الأجهزة تظهر هنا بعد ما تفتح عليها آخر نسخة من التطبيق.") }
        items(devices, key = { it.id }) { d ->
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surfaceContainer).padding(14.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(if (d.tv) WhIcons.Tv else WhIcons.Person, contentDescription = null, tint = Gold, modifier = Modifier.size(30.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(d.name + if (d.mine) "  (هذا الجهاز)" else "", fontWeight = FontWeight.Bold)
                    Text("آخر استخدام: ${shortWhen(d.lastSeen)}" + (d.version?.let { " · نسخة $it" } ?: ""), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                OutlinedButton(onClick = { confirm = d }, modifier = Modifier.focusFrame()) { Text("تسجيل خروج") }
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
}

private fun shortWhen(ms: Long): String =
    if (ms <= 0) "—" else java.text.SimpleDateFormat("d/M/yyyy  HH:mm", java.util.Locale.ENGLISH).format(java.util.Date(ms))
