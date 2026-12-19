package com.alyoushw.watchhub.player

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.alyoushw.watchhub.mirror.MirrorDiscovery
import com.alyoushw.watchhub.mirror.MirrorPrefs
import com.alyoushw.watchhub.mirror.ScreenTarget
import com.alyoushw.watchhub.mirror.WhCastLink
import com.alyoushw.watchhub.mirror.Wire
import com.alyoushw.watchhub.ui.Gold
import com.alyoushw.watchhub.ui.WatchHubTheme
import com.alyoushw.watchhub.ui.WhIcons
import com.alyoushw.watchhub.ui.focusFrame
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Share → «اعرض على الشاشة»: a YouTube video from any app plays on a TV / car screen that has Watch Hub (in its
 * YouTube page). Inside Watch Hub it also asks «وين تبي تشغّله؟» while the phone is shown on a screen.
 */
class ScreenShareActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val url = intent?.getStringExtra("url") ?: firstUrl(intent?.getStringExtra(Intent.EXTRA_TEXT) ?: intent?.dataString)
        if (url == null || youTubeVideo(url) == null) {
            runCatching { Toast.makeText(this, "هذا مو رابط مقطع يوتيوب", Toast.LENGTH_LONG).show() }
            finish(); return
        }
        // From the app: «على الجوال» opens it here (before), or leaves it playing here (the YouTube page).
        val local = intent?.getBooleanExtra("local", false) == true
        val inApp = intent?.getBooleanExtra("in_app", false) == true
        val active = ScreenTarget.watchHub()
        if (active != null && MirrorPrefs.playChoice(this) == "screen") { send(active, url, quiet = false); return }
        setContent {
            WatchHubTheme(forceDark = true) {
                SharePage(url, phoneChoice = local || inApp, onPhone = { remember ->
                    if (remember) MirrorPrefs.setPlayChoice(this, "phone")
                    if (local) runCatching { YouTubeTvActivity.openHere(this, url) }
                    finish()
                }, onScreen = { d, remember ->
                    if (remember) MirrorPrefs.setPlayChoice(this, "screen")
                    send(d, url, quiet = false)
                }, onClose = ::finish)
            }
        }
    }

    private fun send(d: MirrorDiscovery.Device, url: String, quiet: Boolean) {
        val app = applicationContext
        Thread({
            val r = WhCastLink.sendYouTube(app, d, url)
            runOnUiThread {
                val msg = when (r) {
                    Wire.OK -> { sent = true; MirrorPrefs.remember(app, d); "اشتغل على «${d.name}»" }
                    Wire.BAD_CODE -> "الشاشة تطلب رمز التأكيد. ابدأ «عرض الشاشة» لها مرة وحدة من Watch Hub"
                    Wire.BUSY -> "الاستقبال مطفي في الشاشة"
                    else -> "ما قدرنا نوصل للشاشة. تأكد إنكم على نفس الواي فاي"
                }
                if (!quiet || r != Wire.OK) runCatching { Toast.makeText(app, msg, Toast.LENGTH_LONG).show() }
                finish()
            }
        }, "cast-youtube").apply { isDaemon = true; start() }
    }

    companion object {
        /** A video just went to the screen: the app's YouTube page pauses its own copy. */
        @Volatile var sent = false
    }
}

@Composable
private fun SharePage(
    url: String, phoneChoice: Boolean,
    onPhone: (Boolean) -> Unit, onScreen: (MirrorDiscovery.Device, Boolean) -> Unit, onClose: () -> Unit,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val discovery = remember { MirrorDiscovery(context) }
    DisposableEffect(Unit) { discovery.start(); onDispose { discovery.stop() } }
    val found by discovery.devices.collectAsStateWithLifecycle()
    var scanned by remember { mutableStateOf<List<MirrorDiscovery.Device>>(emptyList()) }
    var scanning by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var keep by remember { mutableStateOf(false) }
    val known = remember { listOfNotNull(ScreenTarget.watchHub()) + MirrorPrefs.known(context) }
    val ownName = remember { if (MirrorPrefs.receiving(context)) MirrorPrefs.name(context) else null }
    val devices = (known + found + scanned).filter { it.name != ownName }.distinctBy { it.host }.distinctBy { it.name }
    LaunchedEffect(Unit) {
        scanned = try { withContext(Dispatchers.IO) { MirrorDiscovery.scan() } }
            catch (c: kotlinx.coroutines.CancellationException) { throw c } catch (_: Exception) { emptyList() }
        scanning = false
    }
    val first = remember { FocusRequester() }
    LaunchedEffect(devices.isNotEmpty()) { if (devices.isNotEmpty()) runCatching { first.requestFocus() } }
    val scope = rememberCoroutineScope()
    Box(
        Modifier.fillMaxSize().background(Color(0x99000000)).pointerInput(Unit) { detectTapGestures { onClose() } },
        contentAlignment = Alignment.BottomCenter,
    ) {
        Column(
            Modifier.widthIn(max = 520.dp).fillMaxWidth().clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                .background(MaterialTheme.colorScheme.surface).pointerInput(Unit) { detectTapGestures { } }
                .navigationBarsPadding().verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(WhIcons.Cast, null, tint = Gold, modifier = Modifier.size(24.dp))
                Text(if (phoneChoice) "وين تبي تشغّله؟" else "اعرض على الشاشة", fontSize = 19.sp, fontWeight = FontWeight.Bold)
            }
            Text("الشاشة لازم يكون فيها Watch Hub و«استقبال عرض الشاشة» مفعّل، وعلى نفس الواي فاي.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            devices.forEachIndexed { i, d ->
                Row(
                    Modifier.fillMaxWidth().then(if (i == 0) Modifier.focusRequester(first) else Modifier)
                        .focusFrame(RoundedCornerShape(14.dp)).clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainer)
                        .clickable(enabled = !busy) { busy = true; scope.launch { onScreen(d, keep) } }.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(Modifier.size(40.dp).clip(CircleShape).background(Gold.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
                        Icon(if (d.tv) WhIcons.Tv else WhIcons.Car, null, tint = Gold, modifier = Modifier.size(22.dp))
                    }
                    Text(d.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                }
            }
            if (scanning || busy) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                CircularProgressIndicator(Modifier.size(20.dp), color = Gold, strokeWidth = 2.dp)
                Text(if (busy) "نرسله…" else "ندوّر على الشاشات…", color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else if (devices.isEmpty()) Text("ما لقينا شاشات. شغّل «استقبال عرض الشاشة» في Watch Hub على التلفزيون.")
            if (phoneChoice) {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp).focusFrame(RoundedCornerShape(14.dp)).clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainer).clickable { onPhone(keep) }.padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) { Text("على الجوال", fontWeight = FontWeight.SemiBold) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(keep, { keep = it }, colors = CheckboxDefaults.colors(checkedColor = Gold))
                    Text("لا تسألني مرة ثانية", style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}
