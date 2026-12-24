package com.alyoushw.watchhub

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.alyoushw.watchhub.ui.WatchHubRoot
import com.alyoushw.watchhub.ui.WatchHubTheme
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.fillMaxSize

class MainActivity : ComponentActivity() {
    @OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleLink(intent)
        // «افتح يوتيوب على طول»: opening the app from its icon goes straight to YouTube.
        if (savedInstanceState == null && intent?.action == android.content.Intent.ACTION_MAIN &&
            com.alyoushw.watchhub.player.YouTubeAutoStart.onLaunch(this)) {
            com.alyoushw.watchhub.player.YouTubeAutoStart.open(this)
        }
        // Safety net: if this version closed while starting the new interface, it opens the previous interface instead (and shows
        // why it closed), so the app is never locked out. The next version tries the new interface again.
        val safety = getSharedPreferences("ui_safety", MODE_PRIVATE)
        val version = BuildConfig.VERSION_CODE
        val crashFile = java.io.File(filesDir, CRASH_FILE)
        if (safety.getInt("starting", -1) == version && crashFile.exists() && crashFile.lastModified() >= safety.getLong("startAt", Long.MAX_VALUE)) safety.edit().putInt("bad", version).commit()
        val safeMode = safety.getInt("bad", -1) == version
        if (!safeMode) safety.edit().putInt("starting", version).putLong("startAt", System.currentTimeMillis()).commit()
        setContent {
            WatchHubTheme {
                // Lists scroll only as far as needed to show what the remote moved to (see CalmBringIntoView).
                val margin = with(androidx.compose.ui.platform.LocalDensity.current) { 24.dp.toPx() }
                androidx.compose.runtime.CompositionLocalProvider(
                    androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides androidx.compose.runtime.remember(margin) { com.alyoushw.watchhub.ui.CalmBringIntoView(margin) },
                ) {
                    // TV: the keyboard opens only after OK on a text box, not when the remote lands on it.
                    com.alyoushw.watchhub.ui.TvKeyboardGate {
                        androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.fillMaxSize()) {
                        // The new interface (top tabs, matches section) is now the main app.
                        if (BuildConfig.IS_LITE) com.alyoushw.watchhub.ui.LiteRoot()
                        else if (safeMode) WatchHubRoot()
                        else {
                            com.alyoushw.watchhub.ui.NextRoot()
                            androidx.compose.runtime.LaunchedEffect(Unit) {
                                kotlinx.coroutines.delay(8_000)
                                safety.edit().putInt("starting", -1).apply()
                            }
                        }
                        // On every tab: how far the channels' preparation has got (bottom left).
                        com.alyoushw.watchhub.ui.PrepProgressBadge(androidx.compose.ui.Modifier.align(androidx.compose.ui.AbsoluteAlignment.BottomLeft))
                        }
                    }
                }
            }
        }
    }

    /**
     * Car steering-wheel buttons arrive as media keys: «next»/«previous» move to the next/previous control (like Tab), and
     * play-pause presses the focused one (like OK). Nothing here takes focus, so the TV remote moves exactly as before.
     */
    @android.annotation.SuppressLint("RestrictedApi")
    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        // The TV waiting screen takes the key (any key closes it, OK plays); the focus underneath stays put.
        if (com.alyoushw.watchhub.ui.TvIdle.key(event)) return true
        val mapped = when (event.keyCode) {
            android.view.KeyEvent.KEYCODE_MEDIA_NEXT -> android.view.KeyEvent.KEYCODE_TAB to 0
            android.view.KeyEvent.KEYCODE_MEDIA_PREVIOUS -> android.view.KeyEvent.KEYCODE_TAB to android.view.KeyEvent.META_SHIFT_ON
            android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, android.view.KeyEvent.KEYCODE_HEADSETHOOK -> android.view.KeyEvent.KEYCODE_DPAD_CENTER to 0
            else -> null
        }
        if (mapped != null) {
            return super.dispatchKeyEvent(android.view.KeyEvent(event.downTime, event.eventTime, event.action, mapped.first, event.repeatCount, mapped.second))
        }
        return super.dispatchKeyEvent(event)
    }

    override fun dispatchTouchEvent(ev: android.view.MotionEvent): Boolean {
        com.alyoushw.watchhub.ui.TvIdle.touch()
        if (com.alyoushw.watchhub.ui.TvIdle.showing) {
            if (ev.actionMasked == android.view.MotionEvent.ACTION_UP) com.alyoushw.watchhub.ui.TvIdle.showing = false
            return true
        }
        return super.dispatchTouchEvent(ev)
    }

    override fun onResume() {
        super.onResume()
        com.alyoushw.watchhub.ui.TvIdle.touch()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleLink(intent)
    }

    /** A TV's "scan to sign in" link (https://<site>/pair?s=<id>): ask this phone to approve it. */
    private fun handleLink(intent: Intent?) {
        // An intent is acted on once (the activity can be re-created with the same launching intent: not a second time).
        if (intent == null || intent.getBooleanExtra("wh_handled", false)) return
        intent.putExtra("wh_handled", true)
        // The owner tapped the «بلاغ جديد» notification.
        if (intent?.action == com.alyoushw.watchhub.data.AdminReportsWorker.ACTION_OPEN) {
            (application as WatchHubApp).container.openAdmin.value = true
            return
        }
        // A match reminder was tapped: open that match's page.
        // The widget's ⚙: the matches settings, on the widget's page.
        if (intent?.action == com.alyoushw.watchhub.data.MatchWidget.ACTION_SETTINGS) {
            com.alyoushw.watchhub.data.MatchWidget.openSettings.value = true
            (application as WatchHubApp).container.openMatchSettings.value = true
            return
        }
        if (intent?.action == com.alyoushw.watchhub.data.MatchReminders.ACTION_OPEN_MATCH) {
            val link = com.alyoushw.watchhub.data.MatchLinks.parse(intent)
            val slug = intent.getStringExtra("slug").orEmpty()
            if (link == null && slug.isNotBlank()) { (application as WatchHubApp).container.openMatch.value = "L:$slug"; return }
            // A match asked for from the widget or a reminder: opened as that match, whatever page the app was last on.
            if (link != null) (application as WatchHubApp).container.openMatch.value = com.alyoushw.watchhub.data.MatchLinks.request(link.first, link.second)
            return
        }
        // A programme reminder was tapped: open its channel.
        if (intent?.action == com.alyoushw.watchhub.data.Reminders.ACTION_PLAY_LIVE) {
            val container = (application as WatchHubApp).container
            val acc = container.settings.xtreamAccount(intent.getStringExtra(com.alyoushw.watchhub.data.Reminders.EXTRA_ACCOUNT)) ?: return
            val stream = intent.getStringExtra(com.alyoushw.watchhub.data.Reminders.EXTRA_STREAM) ?: return
            val name = intent.getStringExtra(com.alyoushw.watchhub.data.Reminders.EXTRA_CHANNEL).orEmpty()
            val ch = com.alyoushw.watchhub.data.XtreamItem(com.alyoushw.watchhub.data.XtreamKind.LIVE, stream, name, null, null, null)
            com.alyoushw.watchhub.player.PlayerActivity.start(this, container.xtream.playUrls(ch, acc), com.alyoushw.watchhub.data.WatchEntry.live(ch, acc))
            return
        }
        val uri = intent?.data ?: return
        if (intent.action == Intent.ACTION_VIEW && uri.scheme == "watchhub" && uri.host == "resume") {
            val container = (application as WatchHubApp).container
            val e = uri.pathSegments.singleOrNull()?.let(container.history::get)
            if (e == null || e.isLive || e.finished) {
                android.widget.Toast.makeText(this, "هذا العمل لم يعد ضمن متابعة المشاهدة", android.widget.Toast.LENGTH_SHORT).show()
                return
            }
            if (e.sourceRef?.providerId == "tuktuk") {
                android.widget.Toast.makeText(this, "افتح صفحة العمل واختر توك توك لتكمل", android.widget.Toast.LENGTH_LONG).show()
                return
            }
            val sourced = e.animeRef != null || e.sourceRef != null || e.fourURef != null
            if (!sourced && container.settings.xtreamAccount(e.accountId)?.isComplete != true) {
                android.widget.Toast.makeText(this, "أضف حساب المشاهدة من الإعدادات أولاً", android.widget.Toast.LENGTH_LONG).show()
                return
            }
            com.alyoushw.watchhub.player.PlayerActivity.start(this, if (sourced) emptyList() else container.xtream.playUrls(e), e)
            return
        }
        val shared = uri.scheme == "https" && uri.pathSegments.firstOrNull() == "t"
        if (intent.action == Intent.ACTION_VIEW && (uri.scheme == "watchhub" && uri.host == "detail" || shared)) {
            val parts = if (shared) uri.pathSegments.drop(1) else uri.pathSegments
            val type = parts.getOrNull(0)?.let { com.alyoushw.watchhub.data.MediaType.fromPath(it) }
            val id = parts.getOrNull(1)?.toIntOrNull()?.takeIf { it > 0 }
            if (parts.size == 2 && type != null && id != null) {
                (application as WatchHubApp).container.watchNextRequest.value = type to id
            }
            return
        }
        if (uri.path?.startsWith("/pair") == true) {
            (application as WatchHubApp).container.cloud.openPairingLink(uri.getQueryParameter("s"))
        }
    }
}
