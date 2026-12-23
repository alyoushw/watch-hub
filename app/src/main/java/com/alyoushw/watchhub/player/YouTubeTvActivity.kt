package com.alyoushw.watchhub.player

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Color as AndroidColor
import android.os.Bundle
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.alyoushw.watchhub.ui.Gold
import com.alyoushw.watchhub.ui.focusFrame
import com.alyoushw.watchhub.ui.WatchHubTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * YouTube itself inside the app, with Watch Hub's tools on the left: back, home, and picture
 * size. The default is YouTube's regular site (touch, seeking, the list beside the video); the
 * TV interface is there too, for signing in with a code. The picture tools scale only the playing
 * video (in the TV interface, which is drawn for 16:9, they scale its 16:9 frame).
 */
class YouTubeTvActivity : ComponentActivity() {
    private var web: WebView? = null
    private var host: FrameLayout? = null
    private var fullscreenView: View? = null
    private var fullscreenDone: WebChromeClient.CustomViewCallback? = null
    private val ui: MutableIntState = mutableIntStateOf(0)
    private val signInBlocked = mutableStateOf(false)
    /** Google's sign-in page is open: a spare «سجّل بالرمز» shows under it, in case Google refuses the app. */
    private val onGooglePage = mutableStateOf(false)
    private lateinit var prefs: android.content.SharedPreferences
    private var railToggle: (() -> Unit)? = null
    private var railOpen: () -> Boolean = { false }
    private var closeRail: () -> Unit = {}
    private var lastBack = 0L

    private val tvInterface get() = Interfaces[ui.intValue].url.endsWith("/tv")

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        if (savedInstanceState == null && intent?.getBooleanExtra(YouTubeAutoStart.EXTRA_AUTO, false) == true) YouTubeAutoStart.note(this, "open")
        prefs = getSharedPreferences("youtube", Context.MODE_PRIVATE)
        sharedUrl = intent?.getStringExtra(EXTRA_URL)
        // The car started: the last video carries on where it stopped.
        if (sharedUrl == null && savedInstanceState == null && intent?.getBooleanExtra(YouTubeAutoStart.EXTRA_AUTO, false) == true) {
            sharedUrl = youTubeResumeUrl(prefs.getString("lastId", null), prefs.getFloat("lastT", 0f).toDouble(),
                prefs.getFloat("lastDur", -1f).toDouble(), prefs.getLong("lastAt", 0L), System.currentTimeMillis())
        }
        offeredVideo = sharedUrl?.let { youTubeVideo(it)?.first }
        // Phones open YouTube's own mobile look (like the app); TVs its TV look. Still switchable.
        val tv = packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_LEANBACK) ||
            !packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_TOUCHSCREEN)
        ui.intValue = prefs.getInt("ui3", if (tv) 1 else 2).coerceIn(0, Interfaces.lastIndex)
        pageFactor.value = prefs.getFloat("page", 0.75f)

        val frame = FrameLayout(this).apply {
            clipChildren = false
            setBackgroundColor(AndroidColor.BLACK)
        }
        host = frame
        val view = WebView(this).apply {
            setBackgroundColor(AndroidColor.BLACK)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.mediaPlaybackRequiresUserGesture = false
            settings.setSupportZoom(false)
            CookieManager.getInstance().setAcceptCookie(true)
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
            webChromeClient = object : WebChromeClient() {
                // YouTube's own "exit" closes the window: leave with it.
                override fun onCloseWindow(window: WebView?) = leave()

                // YouTube's full-screen button: its player fills the screen, over everything.
                override fun onShowCustomView(view: View, callback: CustomViewCallback) {
                    fullscreenView?.let { frame.removeView(it) }
                    fullscreenView = view
                    fullscreenDone = callback
                    titleStyle.value = YtTitle.style(this@YouTubeTvActivity, fullscreen = true)
                    frame.addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                }

                override fun onHideCustomView() = leaveFullscreen()
            }
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView, url: String?) {
                    view.evaluateJavascript(LightScript, null)
                    view.evaluateJavascript(PictureScript, null)
                    // The TV look is scaled as a whole (not inside the page): the choice is for the other looks.
                    if (!tvInterface) view.evaluateJavascript(pictureNow(), null)
                    autoFull(view)
                    onGooglePage.value = url?.let { android.net.Uri.parse(it).host } == "accounts.google.com"
                }
                override fun onPageStarted(view: WebView, url: String?, favicon: android.graphics.Bitmap?) {
                    onGooglePage.value = url?.let { android.net.Uri.parse(it).host } == "accounts.google.com"
                }

                // YouTube moves between videos without loading a page: each new video can go to the screen.
                override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
                    view.evaluateJavascript(LightScript, null)
                    // A new page or video: nothing of the last video's layer stays on it, and a page still thinking it is in
                    // full screen (back was pressed there) leaves it, so the new video goes to full screen as it should.
                    controlsAt.longValue = 0L
                    videoTitle.value = "" to ""
                    // Left the video for the home page (or any page that is not a video) while it was in full screen: the
                    // full screen and its play / pause layer end with it, or they stay over the home page.
                    if (!isWatch(url) && fullscreenView != null) {
                        view.evaluateJavascript("(function(){var d=document;if((d.fullscreenElement||d.webkitFullscreenElement)){try{(d.exitFullscreen||d.webkitExitFullscreen).call(d)}catch(x){}}})()", null)
                        leaveFullscreen()
                    }
                    if (fullscreenView == null) view.evaluateJavascript(
                        "(function(){var d=document;if((d.fullscreenElement||d.webkitFullscreenElement)){try{(d.exitFullscreen||d.webkitExitFullscreen).call(d)}catch(x){}}})()", null)
                    // A new video: its name is read (twice: the page names it a moment late), so it shows for a few seconds.
                    view.postDelayed({ runCatching { view.evaluateJavascript("window.__whMeta && window.__whMeta()", null) } }, 2_500)
                    view.postDelayed({ runCatching { view.evaluateJavascript("window.__whMeta && window.__whMeta()", null) } }, 6_000)
                    offerScreen(url)
                    autoFull(view)
                    if (!tvInterface) view.evaluateJavascript(pictureNow(), null)
                }

                // No internet yet (the car just started): the page failed. It loads again by itself once the network is up.
                override fun onReceivedError(view: WebView, request: android.webkit.WebResourceRequest, error: android.webkit.WebResourceError) {
                    if (!request.isForMainFrame) return
                    pageFailed = true
                    // The network may already count as «up» while the internet is not yet there: tried again every 5 s (a minute at most).
                    if (retries++ < 12) view.postDelayed({
                        if (pageFailed && !isFinishing && web != null) { pageFailed = false; load(view, keepPage = view.url?.startsWith("http") == true) }
                    }, 5_000)
                }

                // Google's own sign-in page opens here (e-mail and password), as in the car version.
            }
            addJavascriptInterface(FullTap(), "WHFull")
            addJavascriptInterface(VoiceBridge(), "WHVoice")
            addJavascriptInterface(TapBridge(), "WHTap")
            isFocusable = true
            isFocusableInTouchMode = true
            // The TV interface follows only a remote: on a touch screen, swipes move like the arrows.
            setOnTouchListener(TvSwipe(resources.displayMetrics.density * 70f, { tvInterface }) { sendKey(it) })
        }
        web = view
        // Before YouTube's own code runs (so it picks H.264 from the first video); on older WebViews at the page's end.
        runCatching {
            if (androidx.webkit.WebViewFeature.isFeatureSupported(androidx.webkit.WebViewFeature.DOCUMENT_START_SCRIPT))
                androidx.webkit.WebViewCompat.addDocumentStartJavaScript(view, LightScript, setOf("https://www.youtube.com", "https://m.youtube.com"))
        }
        watchNetwork()
        frame.addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER))
        load(view)
        startWheelKeys()

        setContent {
            WatchHubTheme(forceDark = true) {
                YouTubeScreen(
                    web = view,
                    frame = frame,
                    tvInterface = tvInterface,
                    interfaceName = Interfaces[ui.intValue].name,
                    signInBlocked = signInBlocked.value,
                    googlePage = onGooglePage.value && !tvInterface,
                    onCodeSignIn = { signInBlocked.value = true },
                    onUseTv = {
                        signInBlocked.value = false
                        switchTo(1)
                    },
                    onDismissSignIn = { signInBlocked.value = false },
                    pageSize = pageFactor.value,
                    onPageSize = { delta ->
                        val f = (pageFactor.value + delta).coerceIn(0.4f, 1.6f).let { Math.round(it * 100) / 100f }
                        pageFactor.value = f
                        prefs.edit().putFloat("page", f).apply()
                        load(view, keepPage = true)
                    },
                    onBack = ::goBack,
                    onKey = ::sendKey,
                    onHome = ::leave,
                    onInterface = {
                        switchTo((ui.intValue + 1) % Interfaces.size)
                        Interfaces[ui.intValue].name
                    },
                    tools = tools,
                    touches = touches,
                    onAutoFull = { web?.let { autoFull(it) } },
                    onVoice = ::startVoice,
                    onHistory = ::openHistory,
                    onSearch = ::searchFor,
                    onYouTubeHome = ::youTubeHome,
                    controlsAt = controlsAt.longValue,
                    videoPaused = videoPaused.value,
                    videoTitle = videoTitle.value,
                    titleStyle = titleStyle.value,
                    onTitleStyle = { titleStyle.value = YtTitle.style(this, fullscreen = fullscreenView != null) },
                    onPrevious = { videoStep(false) },
                    onNext = { videoStep(true) },
                    onPlayPause = {
                        playPause(null)
                        videoPaused.value = !videoPaused.value
                    },
                    onControlsUsed = { controlsAt.longValue = System.currentTimeMillis() },
                    bind = { toggle, isOpen, close ->
                        railToggle = toggle
                        railOpen = isOpen
                        closeRail = close
                    },
                )
                com.alyoushw.watchhub.ui.GoalAlertHost()
            }
        }
        view.requestFocus()
    }

    /** The floating tools' settings, and the last touch on the page (it brings hidden tools back). */
    private val tools by lazy { ToolPrefs(prefs) }
    private val touches = androidx.compose.runtime.mutableLongStateOf(System.currentTimeMillis())

    /** The picture choice kept in the tools (`ملء الشاشة`, zoom…), for the page now open. */
    private fun pictureNow(): String {
        val f = Fits.getOrElse(tools.fit.intValue) { Fits.first() }
        return "window.__wh && __wh.set({mode:'${f.mode}',ratio:${f.ratio},zoom:${tools.zoom.floatValue}})"
    }

    /** The page failed to load (no network): loaded again when a network comes. */
    @Volatile private var pageFailed = false
    private var retries = 0
    private var netWatch: android.net.ConnectivityManager.NetworkCallback? = null

    private fun watchNetwork() {
        val cm = getSystemService(android.net.ConnectivityManager::class.java) ?: return
        // Started before the car's internet is up: nothing is loaded until it is (a black page otherwise).
        if (cm.activeNetwork == null) pageFailed = true
        val cb = object : android.net.ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: android.net.Network) {
                runOnUiThread {
                    val w = web ?: return@runOnUiThread
                    if (pageFailed && !isFinishing) {
                        pageFailed = false
                        load(w, keepPage = w.url?.startsWith("http") == true)
                    }
                }
            }
        }
        if (runCatching { cm.registerDefaultNetworkCallback(cb) }.isSuccess) netWatch = cb
    }

    /** Full screen on play (phone and regular looks), when chosen in the tools' settings. */
    private fun autoFull(view: WebView) {
        view.evaluateJavascript(AutoFullScript, null)
        if (!tvInterface) {
            view.evaluateJavascript(AutoplayScript, null)
            view.evaluateJavascript(NextScript, null)
            view.evaluateJavascript(RepeatScript, null)
        }
        view.evaluateJavascript("window.__whAuto=${tools.autoFull.value && !tvInterface}", null)
        if (!tvInterface) {
            view.evaluateJavascript(VoiceScript, null)
            view.evaluateJavascript(SeekScript, null)
            view.evaluateJavascript(tools.seekJs(), null)
        }
    }

    /** Voice search: Android's voice typing (YouTube's own microphone cannot listen in the app). */
    private val voiceAsk = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()) { r ->
        val text = r.data?.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.trim()
        if (r.resultCode == RESULT_OK && !text.isNullOrEmpty()) searchFor(text)
    }

    fun startVoice() {
        val ask = Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL, android.speech.RecognizerIntent.LANGUAGE_MODEL_WEB_SEARCH)
            .putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE, "ar-SA")
            .putExtra(android.speech.RecognizerIntent.EXTRA_PROMPT, "قل اللي تبي تدوّر عليه في يوتيوب")
        val ok = runCatching { voiceAsk.launch(ask) }.isSuccess
        if (!ok) {
            android.widget.Toast.makeText(
                this, "ما فيه خدمة تحويل الصوت لكتابة في هذا الجهاز: ثبّت تطبيق Google أو «الكتابة بالصوت من Google».",
                android.widget.Toast.LENGTH_LONG,
            ).show()
        }
    }

    /** Opens YouTube's results for [text] in the current look. */
    /** «أكمل المشاهدة»: the account's watch history (what was watched on the phone too), each video resumes where it stopped. */
    private fun openHistory() {
        val w = web ?: return
        val host = w.url?.let { android.net.Uri.parse(it).host }?.takeIf { it.endsWith("youtube.com") }
            ?: android.net.Uri.parse(Interfaces[ui.intValue].url).host ?: "m.youtube.com"
        w.loadUrl("https://$host/feed/history")
    }

    /** «رئيسية يوتيوب»: YouTube's own home (the suggestions for the account) in the look in use. */
    private fun youTubeHome() {
        // From a video in full screen: the full screen and its play / pause layer must not stay over the home page.
        if (fullscreenView != null) leaveFullscreen()
        web?.loadUrl(Interfaces[ui.intValue].url)
    }

    private fun searchFor(text: String) {
        val w = web ?: return
        if (fullscreenView != null) leaveFullscreen()
        val q = android.net.Uri.encode(text)
        if (tvInterface) {
            w.loadUrl("https://www.youtube.com/tv#/search?q=$q")
            return
        }
        val host = w.url?.let { android.net.Uri.parse(it).host }?.takeIf { it.endsWith("youtube.com") }
            ?: android.net.Uri.parse(Interfaces[ui.intValue].url).host ?: "m.youtube.com"
        w.loadUrl("https://$host/results?search_query=$q")
    }

    /** One tap on the video in full screen: the app's own play / pause, next and previous show. */
    private val controlsAt = androidx.compose.runtime.mutableLongStateOf(0L)
    private val videoPaused = androidx.compose.runtime.mutableStateOf(false)

    private val videoTitle = androidx.compose.runtime.mutableStateOf("" to "")
    /** The video's name on top in full screen: with the buttons, always, or never, and how see-through (Settings ▸ YouTube). */
    private val titleStyle = androidx.compose.runtime.mutableStateOf(YtTitle.Style())

    private inner class TapBridge {
        /** The playing video's name and channel, read from the page with each tap. */
        @android.webkit.JavascriptInterface
        fun info(title: String?, channel: String?) {
            val t = title.orEmpty().take(200)
            val c = channel.orEmpty().take(100)
            runOnUiThread { videoTitle.value = t to c }
        }

        @android.webkit.JavascriptInterface
        fun tap(paused: Boolean) {
            runOnUiThread {
                videoPaused.value = paused
                controlsAt.longValue = System.currentTimeMillis()
            }
        }
    }

    private inner class VoiceBridge {
        private var last = 0L

        @android.webkit.JavascriptInterface
        fun listen() {
            runOnUiThread {
                val now = android.os.SystemClock.uptimeMillis()
                if (now - last < 1_500) return@runOnUiThread
                last = now
                startVoice()
            }
        }
    }

    /** A YouTube link shared to the app, opened once the page is ready. */
    private var sharedUrl: String? = null

    /** Page size for the regular and phone interfaces (1 = Android's normal size). */
    private val pageFactor = androidx.compose.runtime.mutableFloatStateOf(0.75f)

    /** The major version of this device's web engine (Android System WebView), e.g. 142; 124 if it cannot be read. */
    private val engineVersion: Int by lazy {
        runCatching {
            Regex("Chrome/(\\d+)").find(android.webkit.WebSettings.getDefaultUserAgent(this))?.groupValues?.get(1)?.toIntOrNull()
        }.getOrNull()?.takeIf { it >= 60 } ?: 124
    }

    private fun switchTo(i: Int) {
        prefs.edit().putInt("ui3", i).apply()
        ui.intValue = i
        web?.let { load(it) }
    }

    private fun load(view: WebView, keepPage: Boolean = false) {
        val i = Interfaces[ui.intValue]
        // The regular and phone looks name this device's real browser version (as Chrome does), not a fixed old one:
        // YouTube sends an old browser a heavier fallback page where parts do not work.
        view.settings.userAgentString = i.agent.replace("Chrome/124.0.0.0", "Chrome/$engineVersion.0.0.0")
        if (tvInterface) {
            view.settings.useWideViewPort = true
            view.settings.loadWithOverviewMode = true
            view.setInitialScale(0)
        } else {
            // The page is laid out for the screen's width at this scale: smaller = more fits.
            view.settings.useWideViewPort = false
            view.settings.loadWithOverviewMode = false
            view.setInitialScale(Math.round(resources.displayMetrics.density * 100 * pageFactor.value))
        }
        val here = view.url
        // A video shared to the app («افتح في Watch Hub») opens first, in the current look.
        val shared = sharedUrl?.let { youTubeWatchUrl(it, ui.intValue) }
        sharedUrl = null
        if (shared != null) {
            view.loadUrl(shared)
            // A search opened from the app («ابحث عن الإعلان») in the TV look: the remote goes into the page and onto the results.
            if (tvInterface && shared.contains("#/search")) {
                view.postDelayed({ runCatching { view.requestFocus() } }, 1_500)
                view.postDelayed({
                    runCatching {
                        if (view.url?.contains("#/search") == true) {
                            view.requestFocus()
                            view.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN))
                            view.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_DOWN))
                        }
                    }
                }, 3_500)
            }
        }
        else if (keepPage && here != null && here.startsWith("http")) view.loadUrl(here) else view.loadUrl(i.url)
    }

    private fun leaveFullscreen() {
        fullscreenView?.let { host?.removeView(it) }
        fullscreenView = null
        controlsAt.longValue = 0L
        titleStyle.value = titleStyle.value.copy(fullscreen = false)
        fullscreenDone?.onCustomViewHidden()
        fullscreenDone = null
    }

    /** The on-screen remote: a key press as if from a TV remote. */
    private fun sendKey(code: Int) {
        val w = web ?: return
        if (code == KeyEvent.KEYCODE_BACK) return goBack()
        w.requestFocus()
        w.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
        w.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
    }

    /** One step back: out of full screen, then back in YouTube, then out of YouTube. */
    private fun goBack() {
        val w = web ?: return finish()
        when {
            fullscreenView != null -> {
                w.evaluateJavascript("document.exitFullscreen && document.exitFullscreen()", null)
                leaveFullscreen()
            }
            tvInterface -> {
                w.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ESCAPE))
                w.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ESCAPE))
            }
            // From a video (and the ones played after it), back goes to the page it was opened from, not the videos before.
            isWatch(w.url) -> {
                val list = w.copyBackForwardList()
                val cur = list.currentIndex
                var i = cur - 1
                while (i >= 0 && !isYoutubePage(list.getItemAtIndex(i)?.url)) i--
                if (i >= 0) w.goBackOrForward(i - cur)
                else w.loadUrl("https://" + (android.net.Uri.parse(w.url).host?.takeIf { it.endsWith("youtube.com") } ?: "www.youtube.com") + "/")
            }
            w.canGoBack() -> w.goBack()
            else -> leave()
        }
    }

    private fun isWatch(url: String?): Boolean {
        val u = url?.let { runCatching { android.net.Uri.parse(it) }.getOrNull() } ?: return false
        val path = u.path.orEmpty()
        return u.host.orEmpty().endsWith("youtube.com") && (path.startsWith("/watch") || path.startsWith("/shorts/"))
    }

    /** A YouTube page that is not a video (home, search, history, a channel…). */
    private fun isYoutubePage(url: String?): Boolean {
        val u = url?.let { runCatching { android.net.Uri.parse(it) }.getOrNull() } ?: return false
        return u.host.orEmpty().endsWith("youtube.com") && !isWatch(url)
    }

    /**
     * Out of YouTube, to the app's main page. Opened by itself when the car starts, YouTube is alone in its task: closing
     * it then left the app altogether, so the main page is opened under it first.
     */
    private fun leave() {
        if (isTaskRoot) runCatching {
            startActivity(Intent(this, com.alyoushw.watchhub.MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP))
        }
        finish()
    }

    /** Any touch anywhere (page, YouTube's full screen, the tools) brings hidden tools back. */
    override fun dispatchTouchEvent(ev: android.view.MotionEvent): Boolean {
        if (ev.actionMasked == android.view.MotionEvent.ACTION_DOWN) touches.longValue = System.currentTimeMillis()
        return super.dispatchTouchEvent(ev)
    }

    // This Activity override must delegate unhandled keys to its superclass. AndroidX core
    // marks that implementation restricted, although delegating from an override is required.
    @SuppressLint("RestrictedApi")
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (web == null) return super.dispatchKeyEvent(event)
        when (event.keyCode) {
            // Picture tools: Menu (or the info / settings / red button) opens the rail.
            // The steering wheel's (or a keyboard's) next / previous / play-pause.
            KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.KEYCODE_MEDIA_PREVIOUS, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
            KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PAUSE, KeyEvent.KEYCODE_HEADSETHOOK -> {
                if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                    when (event.keyCode) {
                        KeyEvent.KEYCODE_MEDIA_NEXT -> videoStep(true)
                        KeyEvent.KEYCODE_MEDIA_PREVIOUS -> videoStep(false)
                        KeyEvent.KEYCODE_MEDIA_PLAY -> playPause(true)
                        KeyEvent.KEYCODE_MEDIA_PAUSE -> playPause(false)
                        else -> playPause(null)
                    }
                }
                return true
            }
            KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_SETTINGS, KeyEvent.KEYCODE_INFO, KeyEvent.KEYCODE_PROG_RED, KeyEvent.KEYCODE_GUIDE -> {
                if (event.action == KeyEvent.ACTION_DOWN) railToggle?.invoke()
                return true
            }
            KeyEvent.KEYCODE_BACK -> {
                if (event.action != KeyEvent.ACTION_DOWN) return true
                if (railOpen()) {
                    closeRail()
                    web?.requestFocus()
                    return true
                }
                // Twice quickly leaves YouTube.
                val now = System.currentTimeMillis()
                if (now - lastBack < 500) {
                    leave()
                    return true
                }
                lastBack = now
                goBack()
                return true
            }
        }
        return super.dispatchKeyEvent(event)
    }

    /** Every 10 s the video and second reached are kept, so the car's next start resumes there (the power can go any moment). */
    private val keepPlace = object : Runnable {
        override fun run() {
            notePlace()
            web?.postDelayed(this, 10_000)
        }
    }

    /**
     * The app's additions (its tap, bar and title in full screen, swipes, voice, next / repeat) live in the page. YouTube can
     * load a new page without the app hearing of it, and then they were gone until the next page. Every 4 s a tiny check asks
     * the page whether they are there, and puts them back if not.
     */
    private val keepScripts = object : Runnable {
        override fun run() {
            val w = web ?: return
            if (!tvInterface) runCatching {
                w.evaluateJavascript("!!(window.__whSk && window.__whFs)") { r -> if (r != "true" && web === w && !isFinishing) autoFull(w) }
            }
            w.postDelayed(this, 4_000)
        }
    }

    private fun notePlace() {
        val w = web ?: return
        runCatching {
            w.evaluateJavascript(PlaceJs) { r ->
                val p = parsePlace(r) ?: return@evaluateJavascript
                prefs.edit().putString("lastId", p.first).putFloat("lastT", p.second.toFloat()).putFloat("lastDur", p.third.toFloat())
                    .putLong("lastAt", System.currentTimeMillis()).apply()
            }
        }
    }

    override fun onPause() {
        web?.removeCallbacks(keepPlace)
        web?.removeCallbacks(keepScripts)
        notePlace()
        super.onPause()
        web?.onPause()
        CookieManager.getInstance().flush()
    }

    override fun onResume() {
        super.onResume()
        titleStyle.value = YtTitle.style(this, fullscreen = fullscreenView != null)
        web?.onResume()
        // Back in the app with no full-screen video: the page leaves any full screen it still thinks it is in, and the app's
        // buttons are not left over it.
        if (fullscreenView == null) {
            controlsAt.longValue = 0L
            web?.evaluateJavascript("(function(){var d=document;if((d.fullscreenElement||d.webkitFullscreenElement)){try{(d.exitFullscreen||d.webkitExitFullscreen).call(d)}catch(x){}}})()", null)
        }
        web?.removeCallbacks(keepPlace)
        web?.postDelayed(keepPlace, 10_000)
        web?.removeCallbacks(keepScripts)
        web?.postDelayed(keepScripts, 4_000)
        // The video went to the screen: it does not play here too.
        if (ScreenShareActivity.sent) {
            ScreenShareActivity.sent = false
            web?.evaluateJavascript("document.querySelectorAll('video').forEach(function(v){v.pause()})", null)
        }
    }

    private var offeredVideo: String? = null

    /** While the phone is shown on a Watch Hub screen, a video opened here asks once whether to play it there. */
    private fun offerScreen(url: String?) {
        if (url == null || isFinishing) return
        if (com.alyoushw.watchhub.mirror.ScreenTarget.watchHub() == null || com.alyoushw.watchhub.mirror.MirrorPrefs.isTvDevice(this)) return
        if (com.alyoushw.watchhub.mirror.MirrorPrefs.playChoice(this) == "phone") return
        val id = youTubeVideo(url)?.first ?: return
        if (id == offeredVideo) return
        offeredVideo = id
        runCatching { startActivity(Intent(this, ScreenShareActivity::class.java).putExtra(EXTRA_URL, url).putExtra("in_app", true)) }
    }

    /**
     * The car's steering wheel sends next / previous to the app that holds a media session, not
     * always to the screen in front: this page holds one while it is open.
     */
    private var wheel: android.media.session.MediaSession? = null

    private fun startWheelKeys() {
        runCatching {
            val s = android.media.session.MediaSession(this, "WatchHubYouTube")
            s.setCallback(object : android.media.session.MediaSession.Callback() {
                override fun onSkipToNext() = videoStep(true)
                override fun onSkipToPrevious() = videoStep(false)
                override fun onPlay() = playPause(true)
                override fun onPause() = playPause(false)
                override fun onStop() = playPause(false)
            })
            val p = android.media.session.PlaybackState.ACTION_PLAY or android.media.session.PlaybackState.ACTION_PAUSE or
                android.media.session.PlaybackState.ACTION_PLAY_PAUSE or android.media.session.PlaybackState.ACTION_SKIP_TO_NEXT or
                android.media.session.PlaybackState.ACTION_SKIP_TO_PREVIOUS or android.media.session.PlaybackState.ACTION_STOP
            s.setPlaybackState(
                android.media.session.PlaybackState.Builder().setActions(p)
                    .setState(android.media.session.PlaybackState.STATE_PLAYING, 0L, 1f).build(),
            )
            s.isActive = true
            wheel = s
        }
    }

    /** Next / previous video: YouTube's own buttons, else the first suggested video / going back. */
    private fun videoStep(next: Boolean) {
        val w = web ?: return
        if (tvInterface) {
            val code = if (next) KeyEvent.KEYCODE_MEDIA_NEXT else KeyEvent.KEYCODE_MEDIA_PREVIOUS
            w.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
            w.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
            return
        }
        w.evaluateJavascript("($StepScript)($next)", null)
    }

    /** The page asks for one tap (YouTube goes full screen only after a tap): tapped here, held back from YouTube. */
    private inner class FullTap {
        private var last = 0L

        @android.webkit.JavascriptInterface
        fun tap() {
            runOnUiThread {
                val w = web ?: return@runOnUiThread
                val now = android.os.SystemClock.uptimeMillis()
                if (!tools.autoFull.value || tvInterface || now - last < 3_000 || w.width == 0) return@runOnUiThread
                last = now
                val x = w.width / 2f
                val y = w.height / 3f
                val down = android.view.MotionEvent.obtain(now, now, android.view.MotionEvent.ACTION_DOWN, x, y, 0)
                w.dispatchTouchEvent(down)
                down.recycle()
                w.postDelayed({
                    val up = android.view.MotionEvent.obtain(now, android.os.SystemClock.uptimeMillis(), android.view.MotionEvent.ACTION_UP, x, y, 0)
                    w.dispatchTouchEvent(up)
                    up.recycle()
                }, 40)
            }
        }
    }

    /** Play / pause the video on the page (null = switch). */
    private fun playPause(play: Boolean?) {
        val w = web ?: return
        if (tvInterface) {
            val code = when (play) { true -> KeyEvent.KEYCODE_MEDIA_PLAY; false -> KeyEvent.KEYCODE_MEDIA_PAUSE; null -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE }
            w.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
            w.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
            return
        }
        val js = when (play) { true -> "v.play()"; false -> "v.pause()"; null -> "v.paused ? v.play() : v.pause()" }
        w.evaluateJavascript("(function(){var v=document.querySelector('video');if(v){$js}})()", null)
    }

    override fun onDestroy() {
        netWatch?.let { cb -> runCatching { getSystemService(android.net.ConnectivityManager::class.java)?.unregisterNetworkCallback(cb) } }
        netWatch = null
        runCatching { wheel?.release() }
        wheel = null
        web?.apply {
            loadUrl("about:blank")
            destroy()
        }
        web = null
        super.onDestroy()
    }

    private class Interface(val name: String, val agent: String, val url: String)

    companion object {
        fun start(context: Context) = context.startActivity(Intent(context, YouTubeTvActivity::class.java))

        private const val EXTRA_URL = "url"

        /**
         * Opens a YouTube video (any YouTube link) in the app's YouTube page. While the phone is shown on a Watch Hub
         * screen, it asks first whether to play it there (see [ScreenShareActivity]).
         */
        fun open(context: Context, url: String) {
            if (com.alyoushw.watchhub.mirror.ScreenTarget.watchHub() != null && youTubeVideo(url) != null &&
                !com.alyoushw.watchhub.mirror.MirrorPrefs.isTvDevice(context) &&
                com.alyoushw.watchhub.mirror.MirrorPrefs.playChoice(context) != "phone") {
                context.startActivity(Intent(context, ScreenShareActivity::class.java).putExtra(EXTRA_URL, url).putExtra("local", true)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return
            }
            openHere(context, url)
        }

        /** Opens it here, never asking. */
        fun openHere(context: Context, url: String) = context.startActivity(
            Intent(context, YouTubeTvActivity::class.java).putExtra(EXTRA_URL, url).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )

        /**
         * `(next) => …`: the next / previous video on YouTube's regular and phone pages. Tried in turn until the video
         * changes: YouTube's own button when it shows, the player's own next / previous (works in full screen and when
         * YouTube hides or moves its buttons), then the first suggested video (next) or going back (previous).
         */
        internal val StepScript = """
            function(next){
              function vid(){ var m = /[?&]v=([^&#]+)/.exec(location.href); return m ? m[1] : location.pathname; }
              var start = vid();
              function later(f){ setTimeout(function(){ if (vid() === start) f(); }, 2500); }
              function tap(sel){ var b = document.querySelector(sel); if (b && b.getClientRects().length) { b.click(); return true; } return false; }
              var v = document.querySelector('video');
              var mp = document.getElementById('movie_player');
              function suggested(){
                if (location.pathname.indexOf('/watch') !== 0) return;
                var as = document.querySelectorAll('ytm-video-with-context-renderer a[href*="/watch"], ytm-compact-video-renderer a[href*="/watch"], ' +
                  'ytd-compact-video-renderer a[href*="/watch"], #related a[href*="/watch"], yt-lockup-view-model a[href*="/watch"]');
                var pick = null;
                for (var i = 0; i < as.length; i++) {
                  if (as[i].href.indexOf('v=' + start) >= 0) continue;
                  if (as[i].getClientRects().length) { pick = as[i]; break; }
                  if (!pick) pick = as[i];
                }
                if (pick) pick.click();
              }
              function api(f, done){
                if (mp && typeof mp[f] === 'function') { try { mp[f](); } catch (e) {} later(done); } else done();
              }
              if (next) {
                window.__whAutoAt = Date.now();
                if (tap('.ytp-next-button:not([aria-disabled="true"])') || tap('button[aria-label*="Next" i], button[aria-label*="التالي"]')) {
                  later(function(){ api('nextVideo', suggested); });
                  return;
                }
                api('nextVideo', suggested);
              } else {
                window.__whAutoAt = 0;
                if (v && v.currentTime > 5) { v.currentTime = 0; return; }
                if (tap('.ytp-prev-button:not([aria-disabled="true"])') || tap('button[aria-label*="Previous" i], button[aria-label*="السابق"]')) {
                  later(function(){ history.back(); });
                  return;
                }
                if (/[?&]list=/.test(location.search)) api('previousVideo', function(){ history.back(); });
                else history.back();
              }
            }
        """.trimIndent()

        /**
         * A video that ends and stays ended (YouTube's own autoplay did not move on within 6 s): the next one plays, as in
         * the YouTube app (its next in the list, else the first suggested video). A video YouTube moved on from is left alone.
         */
        internal val NextScript = """
            (function(){
              if (window.__whNx) return; window.__whNx = 1;
              document.addEventListener('ended', function(e){
                var v = e.target;
                if (!v || v.tagName !== 'VIDEO' || location.pathname.indexOf('/watch') !== 0) return;
                var here = location.href;
                setTimeout(function(){
                  if (location.href !== here || !v.ended) return;
                  try { (STEP)(true); } catch (x) {}
                }, 6000);
              }, true);
            })();
        """.trimIndent().replace("(STEP)", "(" + StepScript + ")")

        /**
         * The video that comes after «التالي» or after one ends is never one played in the last 15 (this session): then a
         * suggested video not among them plays instead (at most 3 times in a row). A video picked by hand is left alone.
         */
        internal val RepeatScript = """
            (function(){
              if (window.__whRg) return; window.__whRg = 1;
              function vid(){ var m = /[?&]v=([A-Za-z0-9_-]{6,20})/.exec(location.search); return m ? m[1] : null; }
              var recent = [];
              try { recent = JSON.parse(sessionStorage.getItem('__whRecent') || '[]') || []; } catch (x) {}
              function keep(id){
                recent = recent.filter(function(x){ return x !== id; });
                recent.push(id);
                if (recent.length > 15) recent.shift();
                try { sessionStorage.setItem('__whRecent', JSON.stringify(recent)); } catch (x) {}
              }
              var cur = vid(), skips = 0;
              if (cur) keep(cur);
              document.addEventListener('ended', function(e){ if (e.target && e.target.tagName === 'VIDEO') window.__whAutoAt = Date.now(); }, true);
              function fresh(){
                var as = document.querySelectorAll('ytm-video-with-context-renderer a[href*="/watch"], ytm-compact-video-renderer a[href*="/watch"], ' +
                  'ytd-compact-video-renderer a[href*="/watch"], #related a[href*="/watch"], yt-lockup-view-model a[href*="/watch"]');
                var later = null;
                for (var i = 0; i < as.length; i++) {
                  var m = /[?&]v=([A-Za-z0-9_-]{6,20})/.exec(as[i].href);
                  if (!m || recent.indexOf(m[1]) >= 0) continue;
                  if (as[i].getClientRects().length) return as[i];
                  if (!later) later = as[i];
                }
                return later;
              }
              function check(){
                var id = vid();
                if (!id || id === cur) return;
                cur = id;
                var auto = Date.now() - (window.__whAutoAt || 0) < 15000;
                if (auto && recent.indexOf(id) >= 0 && skips < 3) {
                  skips++;
                  window.__whAutoAt = Date.now();
                  setTimeout(function(){
                    if (vid() !== id) return;
                    var a = fresh();
                    if (a) a.click(); else try { (STEP)(true); } catch (x) {}
                  }, 1200);
                  return;
                }
                skips = 0;
                keep(id);
              }
              ['yt-navigate-finish', 'state-navigateend', 'popstate'].forEach(function(t){ window.addEventListener(t, function(){ setTimeout(check, 300); }); });
              document.addEventListener('loadedmetadata', function(e){ if (e.target && e.target.tagName === 'VIDEO') check(); }, true);
            })();
        """.trimIndent().replace("(STEP)", "(" + StepScript + ")")

        /**
         * YouTube's own autoplay switched on (it is on in the YouTube app, but the site keeps its own switch per device):
         * then YouTube picks the next video with its own suggestions for the account. Checked once per page, on the first
         * video: switched on only if it is off, and a switch the viewer turns off afterwards is left off.
         */
        internal val AutoplayScript = """
            (function(){
              if (window.__whAp) return; window.__whAp = 1;
              var done = false;
              var OFF = '.ytp-autonav-toggle-button[aria-checked="false"], button.ytm-autonav-toggle-button-container[aria-pressed="false"], ' +
                'button[aria-pressed="false"][aria-label*="utoplay" i], button[aria-pressed="false"][aria-label*="التشغيل التلقائي"]';
              var ON = '.ytp-autonav-toggle-button[aria-checked="true"], button.ytm-autonav-toggle-button-container[aria-pressed="true"], ' +
                'button[aria-pressed="true"][aria-label*="utoplay" i], button[aria-pressed="true"][aria-label*="التشغيل التلقائي"]';
              function check(){
                var off = document.querySelector(OFF);
                if (off) { (off.closest('button') || off).click(); return true; }
                return !!document.querySelector(ON);
              }
              document.addEventListener('playing', function(e){
                if (done || !e.target || e.target.tagName !== 'VIDEO' || location.pathname.indexOf('/watch') !== 0) return;
                setTimeout(function(){ if (!done && check()) done = true; }, 2000);
              }, true);
            })();
        """.trimIndent()

        /**
         * The regular and phone looks, from the page's very start: the H.264 picture (the screen's
         * own chip decodes it; AV1 / VP9 were decoded by the processor and slowed the whole page,
         * quality stays automatic), and only the video, its description and the suggested videos
         * (no comments, shorts shelves, chat, shop or the like / share buttons over the video).
         * Not the TV look (/tv).
         */
        internal val LightScript = """
            (function(){
              if (location.pathname.indexOf('/tv') === 0) return;
              var heavy = /av01|vp0?9/i;
              if (!window.__whLight) try {
                window.__whLight = true;
                [window.MediaSource, window.ManagedMediaSource, window.WebKitMediaSource].forEach(function(M){
                  if (!M || !M.isTypeSupported) return;
                  var f = M.isTypeSupported.bind(M);
                  M.isTypeSupported = function(t){ return heavy.test(t || '') ? false : f(t); };
                });
                var cp = HTMLMediaElement.prototype.canPlayType;
                HTMLMediaElement.prototype.canPlayType = function(t){ return heavy.test(t || '') ? '' : cp.call(this, t); };
                var mc = navigator.mediaCapabilities;
                if (mc && mc.decodingInfo) {
                  var di = mc.decodingInfo.bind(mc);
                  mc.decodingInfo = function(c){
                    var t = (c && c.video && c.video.contentType) || '';
                    if (heavy.test(t)) return Promise.resolve({supported: false, smooth: false, powerEfficient: false});
                    return di(c);
                  };
                }
              } catch (e) {}
              var css = [
                'ytd-comments', '#comments', 'ytd-engagement-panel-section-list-renderer[target-id*="comment"]',
                'ytd-reel-shelf-renderer', 'ytd-rich-shelf-renderer[is-shorts]', 'ytd-merch-shelf-renderer',
                'ytd-live-chat-frame', '#chat', '#chat-container', 'ytd-ad-slot-renderer', '#player-ads',
                '#secondary yt-chip-cloud-renderer', 'yt-related-chip-cloud-renderer', 'ytd-donation-shelf-renderer',
                '.ytp-fullscreen-quick-actions',
                'ytm-comment-section-renderer', 'ytm-comments-entry-point-header-renderer',
                'ytm-item-section-renderer[section-identifier="comments-entry-point"]', 'ytm-reel-shelf-renderer',
                'ytm-merch-shelf-renderer', 'ytm-promoted-sparkles-web-renderer', 'ytm-companion-ad-renderer'
              ].join(',') + '{display:none !important}';
              function put(){
                var root = document.head || document.documentElement;
                if (!root || document.getElementById('__whlight')) return;
                var st = document.createElement('style');
                st.id = '__whlight';
                st.textContent = css;
                root.appendChild(st);
              }
              // At the page's very start there is nothing to add it to yet: tried again for a few seconds,
              // and again at the page's end and on each new video (from the app).
              var tries = 0;
              (function again(){ put(); if (++tries < 20) setTimeout(again, 500); })();
            })();
        """.trimIndent()

        /** YouTube's interfaces, as (name, browser id, address): the regular site first. */
        private val Interfaces = listOf(
            Interface(
                "واجهة يوتيوب العادية",
                "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36",
                "https://www.youtube.com",
            ),
            Interface(
                "واجهة التلفاز",
                "Mozilla/5.0 (Linux; Tizen 6.5) AppleWebKit/537.36 (KHTML, like Gecko) 85.0.4183.93/6.5 TV Safari/537.36 SMART-TV",
                "https://www.youtube.com/tv",
            ),
            Interface(
                "واجهة الجوال",
                "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36",
                "https://m.youtube.com",
            ),
        )

        /**
         * Installed in the page: `__wh.set({mode, ratio, zoom, widen})` scales only the playing
         * <video> inside YouTube's player (mode: orig | cover | stretch | ratio), re-applied while
         * YouTube swaps videos. The player box clips it, so in full screen it fills the screen.
         */
        private val PictureScript = """
            (function(){
              if (window.__wh) { window.__wh.apply(); return; }
              var s = {mode:'orig', ratio:0, zoom:1, widen:1};
              // One style sheet rule (!important), not the video's own style: YouTube's phone page keeps
              // resetting that, and the picture jumped between its size and ours. The video is sized and
              // placed inside the player (as YouTube does itself), not scaled over it: a scaled video
              // stopped YouTube's swipe up for suggested videos.
              function apply(){
                var vs = document.querySelectorAll('video'), v = null, best = 0;
                for (var i = 0; i < vs.length; i++) {
                  var a = vs[i].clientWidth * vs[i].clientHeight;
                  if (a > best) { best = a; v = vs[i]; }
                }
                for (var j = 0; j < vs.length; j++) if (vs[j] !== v && vs[j].hasAttribute('data-whfit')) vs[j].removeAttribute('data-whfit');
                var css = '';
                if (v && v.videoWidth && v.videoHeight) {
                  var box = v.closest('.html5-video-player') || v.parentElement || document.body;
                  var W = box.clientWidth || innerWidth, H = box.clientHeight || innerHeight;
                  var vw = v.videoWidth, vh = v.videoHeight;
                  // YouTube's own picture: the video fitted inside the player.
                  var f = Math.min(W / vw, H / vh), pw = vw * f, ph = vh * f, sx = 1, sy = 1;
                  if (s.mode === 'cover') { sx = sy = Math.max(W / pw, H / ph); }
                  else if (s.mode === 'stretch') { sx = W / pw; sy = H / ph; }
                  else if (s.mode === 'ratio' && s.ratio > 0) { var h = Math.min(H, W / s.ratio); sx = h * s.ratio / pw; sy = h / ph; }
                  sx *= s.zoom * s.widen; sy *= s.zoom;
                  if (isFinite(sx) && isFinite(sy) && (Math.abs(sx - 1) > 0.002 || Math.abs(sy - 1) > 0.002)) {
                    var tw = pw * sx, th = ph * sy;
                    var par = v.offsetParent || box, br = box.getBoundingClientRect(), pr = par.getBoundingClientRect();
                    var r1 = function(x){ return Math.round(x * 10) / 10; };
                    var left = r1(br.left - pr.left + (W - tw) / 2), top = r1(br.top - pr.top + (H - th) / 2);
                    if (!v.hasAttribute('data-whfit')) v.setAttribute('data-whfit', '');
                    css = 'video[data-whfit]{position:absolute !important;object-fit:fill !important;transform:none !important;' +
                      'width:' + r1(tw) + 'px !important;height:' + r1(th) + 'px !important;left:' + left + 'px !important;top:' + top + 'px !important}';
                  }
                }
                var st = document.getElementById('__whfit');
                if (!st) {
                  if (!css) return;
                  st = document.createElement('style');
                  st.id = '__whfit';
                  (document.head || document.documentElement).appendChild(st);
                }
                if (st.textContent !== css) st.textContent = css;
              }
              window.__wh = { set: function(o){ for (var k in o) s[k] = o[k]; apply(); }, apply: apply };
              // Only when something changed (a new video, its size, full screen, a new page), not on a
              // timer: a timer made the page lay itself out again every 1.5 s and slowed it on weak screens.
              var queued = false;
              function soon(){ if (queued) return; queued = true; requestAnimationFrame(function(){ queued = false; apply(); }); }
              ['loadedmetadata', 'resize', 'playing'].forEach(function(e){ document.addEventListener(e, soon, true); });
              ['resize', 'fullscreenchange', 'webkitfullscreenchange', 'yt-navigate-finish', 'state-navigateend'].forEach(function(e){ window.addEventListener(e, soon, true); document.addEventListener(e, soon, true); });
            })();
        """.trimIndent()
    }
}

/** A picture choice on the rail. */
private data class Fit(val label: String, val mode: String, val ratio: Float = 0f)

private val Fits = listOf(
    Fit("ملائمة", "orig"),
    Fit("ملء الشاشة", "cover"),
    Fit("تمديد", "stretch"),
    Fit("16:9", "ratio", 16f / 9f),
    Fit("4:3", "ratio", 4f / 3f),
    Fit("21:9", "ratio", 21f / 9f),
)

@Composable
private fun YouTubeScreen(
    web: WebView,
    frame: FrameLayout,
    tvInterface: Boolean,
    interfaceName: String,
    signInBlocked: Boolean,
    googlePage: Boolean,
    onCodeSignIn: () -> Unit,
    onUseTv: () -> Unit,
    onDismissSignIn: () -> Unit,
    pageSize: Float,
    onPageSize: (Float) -> Unit,
    onBack: () -> Unit,
    onKey: (Int) -> Unit,
    onHome: () -> Unit,
    onInterface: () -> String,
    tools: ToolPrefs,
    touches: androidx.compose.runtime.MutableLongState,
    onAutoFull: (Boolean) -> Unit,
    onVoice: () -> Unit,
    onHistory: () -> Unit,
    onSearch: (String) -> Unit,
    onYouTubeHome: () -> Unit,
    controlsAt: Long,
    videoPaused: Boolean,
    videoTitle: Pair<String, String>,
    titleStyle: YtTitle.Style = YtTitle.Style(),
    onTitleStyle: () -> Unit = {},
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onPlayPause: () -> Unit,
    onControlsUsed: () -> Unit,
    bind: (toggle: () -> Unit, isOpen: () -> Boolean, close: () -> Unit) -> Unit,
) {
    var typing by remember { mutableStateOf(false) }
    // 0 nothing open, 1 «أبعاد الصورة», 2 the tools' settings.
    var panel by remember { mutableIntStateOf(0) }
    val backFocus = remember { FocusRequester() }
    // The last picture choice stays for every video and every visit.
    var fit by remember { mutableStateOf(Fits.getOrElse(tools.fit.intValue) { Fits.first() }) }
    var zoom by remember { mutableFloatStateOf(tools.zoom.floatValue) }
    LaunchedEffect(fit, zoom) {
        tools.fit.intValue = Fits.indexOf(fit).coerceAtLeast(0)
        tools.zoom.floatValue = zoom
        tools.save()
    }
    var widen by remember { mutableFloatStateOf(1f) }
    var note by remember { mutableStateOf<String?>(null) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var screen by remember { mutableStateOf(IntSize.Zero) }
    // The on-screen remote for the TV interface: shown on touch screens (cars, phones), not on TVs.
    val context = androidx.compose.ui.platform.LocalContext.current
    var remote by remember { mutableStateOf(!context.packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_LEANBACK)) }
    // The remote's Menu key: hidden tools come back first (with the focus on «رجوع»), then the picture panel.
    bind({
        val hidden = tools.show.intValue == 2 && System.currentTimeMillis() - touches.longValue > 4_000
        when {
            panel != 0 -> panel = 0
            hidden -> {
                touches.longValue = System.currentTimeMillis()
                scope.launch { delay(150); runCatching { backFocus.requestFocus() } }
            }
            else -> panel = 1
        }
    }, { panel != 0 }, { panel = 0 })

    // TV interface: a 16:9 frame (it is drawn for 16:9), scaled by the tools. Other interfaces:
    // the whole screen, and the tools scale only the video inside YouTube's player.
    LaunchedEffect(screen, fit, zoom, widen, tvInterface) {
        val w = screen.width.toFloat()
        val h = screen.height.toFloat()
        if (w <= 0 || h <= 0) return@LaunchedEffect
        val lp = web.layoutParams as FrameLayout.LayoutParams
        if (tvInterface) {
            val bw = minOf(w, h * 16f / 9f)
            val bh = bw * 9f / 16f
            var sx = 1f
            var sy = 1f
            when (fit.mode) {
                "cover" -> { sx = maxOf(w / bw, h / bh); sy = sx }
                "stretch" -> { sx = w / bw; sy = h / bh }
                "ratio" -> {
                    val th = minOf(h, w / fit.ratio)
                    sx = th * fit.ratio / bw
                    sy = th / bh
                }
            }
            if (lp.width != bw.toInt() || lp.height != bh.toInt()) {
                lp.width = bw.toInt()
                lp.height = bh.toInt()
                web.layoutParams = lp
            }
            web.pivotX = bw / 2f
            web.pivotY = bh / 2f
            web.scaleX = sx * zoom * widen
            web.scaleY = sy * zoom
        } else {
            if (lp.width != ViewGroup.LayoutParams.MATCH_PARENT || lp.height != ViewGroup.LayoutParams.MATCH_PARENT) {
                lp.width = ViewGroup.LayoutParams.MATCH_PARENT
                lp.height = ViewGroup.LayoutParams.MATCH_PARENT
                web.layoutParams = lp
            }
            web.scaleX = 1f
            web.scaleY = 1f
            web.evaluateJavascript(
                "window.__wh && __wh.set({mode:'${fit.mode}',ratio:${fit.ratio},zoom:$zoom,widen:$widen})",
                null,
            )
        }
    }

    LaunchedEffect(note) {
        if (note != null) {
            delay(2_500)
            note = null
        }
    }
    val changed = fit != Fits.first() || zoom != 1f || widen != 1f

    // Laid out left to right: the tools sit on the left whatever the language.
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            AndroidView(factory = { frame }, modifier = Modifier.fillMaxSize().onSizeChanged { screen = it })

            if (tvInterface && remote && panel == 0) {
                val p = tools.place.intValue
                ScreenRemote(
                    onKey,
                    Modifier.align(if (p == 3) Alignment.BottomEnd else Alignment.BottomStart)
                        .padding(start = if (p == 0) 72.dp else 12.dp, end = 12.dp, bottom = 12.dp),
                )
            }

            // Only over a video in full screen: on YouTube's pages (home, search…) the app's buttons never show.
            if (panel == 0 && !tvInterface && titleStyle.fullscreen) {
                CenterControls(
                    controlsAt, videoPaused, onPrevious, onPlayPause, onNext, onControlsUsed, videoTitle.first, videoTitle.second,
                    titleStyle = titleStyle,
                    progress = {
                        kotlinx.coroutines.suspendCancellableCoroutine { c ->
                            runCatching { web.evaluateJavascript(ProgressJs) { r -> if (c.isActive) c.resumeWith(Result.success(parseProgress(r))) } }
                                .onFailure { if (c.isActive) c.resumeWith(Result.success(null)) }
                        }
                    },
                    onSeek = { f -> web.evaluateJavascript(seekToJs(f), null) },
                )
            }

            // The floating tools (placed, shown and sized as chosen in their settings).
            if (panel == 0) {
                ToolBar(
                    tools = tools, touches = touches, screen = screen, tvInterface = tvInterface,
                    sizeChanged = changed, remoteOn = remote, backFocus = backFocus,
                    onBack = onBack, onHome = onHome,
                    onSize = { panel = 1 },
                    onRemote = { remote = !remote },
                    onSettings = { panel = 2 },
                    onVoice = onVoice,
                    onHistory = onHistory,
                    onTypeSearch = { typing = true },
                    onYouTubeHome = onYouTubeHome,
                )
            }
            if (typing) TypeSearchDialog(onSearch = { typing = false; onSearch(it) }, onClose = { typing = false })

            if (panel == 1) {
                FitPanel(
                    fits = Fits.mapIndexed { i, f -> f.label to i },
                    selected = Fits.indexOf(fit).coerceAtLeast(0),
                    zoom = zoom,
                    onPick = { fit = Fits[it] },
                    onZoom = { zoom = it.round() },
                    onReset = {
                        fit = Fits.first()
                        zoom = 1f
                        widen = 1f
                    },
                    onClose = {
                        panel = 0
                        web.requestFocus()
                    },
                )
            }

            if (panel == 2) {
                ToolSettings(
                    tools = tools, tvInterface = tvInterface, pageSize = pageSize, interfaceName = interfaceName,
                    onPageSize = onPageSize, onAutoFull = onAutoFull,
                    onSeek = { onAutoFull(tools.autoFull.value) },
                    onInterface = { note = "فتحنا ${onInterface()}" },
                    onTitleStyle = onTitleStyle,
                    onClose = {
                        panel = 0
                        web.requestFocus()
                    },
                )
            }

            // Spare way in, under Google's own page: the TV look's sign-in with a code.
            if (googlePage && !signInBlocked) {
                Text(
                    "ما ضبط؟ سجّل بالرمز (واجهة التلفاز)",
                    color = Color.Black, fontSize = 15.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 18.dp).focusFrame()
                        .clip(RoundedCornerShape(50)).background(Gold).clickable(onClick = onCodeSignIn)
                        .padding(horizontal = 18.dp, vertical = 10.dp),
                )
            }

            if (signInBlocked) {
                androidx.compose.material3.AlertDialog(
                    onDismissRequest = onDismissSignIn,
                    title = { Text("تسجيل الدخول") },
                    text = {
                        Text(
                            "إذا قوقل رفضت الدخول بالإيميل هنا، " +
                                "سجّل دخولك من «واجهة التلفاز»: يطلع لك باركود، تصوّره بجوالك وتوافق، ويصير يوتيوب بحسابك (واشتراك بريميوم يشتغل).",
                        )
                    },
                    confirmButton = { androidx.compose.material3.TextButton(onClick = onUseTv) { Text("افتح واجهة التلفاز") } },
                    dismissButton = { androidx.compose.material3.TextButton(onClick = onDismissSignIn) { Text("إلغاء") } },
                )
            }

            note?.let {
                Text(
                    it,
                    color = Color.White,
                    modifier = Modifier.align(Alignment.TopCenter).padding(top = 20.dp).clip(RoundedCornerShape(10.dp))
                        .background(Color.Black.copy(alpha = 0.75f)).padding(horizontal = 14.dp, vertical = 8.dp),
                )
            }
        }
    }
}

private fun Float.round(): Float = String.format(Locale.US, "%.2f", this).toFloat()

/**
 * A remote control on the screen, for YouTube's TV interface on touch screens: arrows move
 * (and during a video ◀ ▶ go back / forward), OK picks, ⏯ plays / pauses, ↩ goes back.
 */
@Composable
private fun ScreenRemote(onKey: (Int) -> Unit, modifier: Modifier) {
    @Composable
    fun key(symbol: String, code: Int, big: Boolean = false) {
        Box(
            Modifier
                .size(if (big) 58.dp else 50.dp)
                .clip(RoundedCornerShape(if (big) 29.dp else 14.dp))
                .background(if (big) Gold.copy(alpha = 0.55f) else Color.Black.copy(alpha = 0.5f))
                .border(1.dp, Color.White.copy(alpha = 0.3f), RoundedCornerShape(if (big) 29.dp else 14.dp))
                .clickable { onKey(code) },
            contentAlignment = Alignment.Center,
        ) { Text(symbol, color = Color.White, fontSize = if (big) 16.sp else 20.sp, fontWeight = FontWeight.Bold) }
    }
    androidx.compose.foundation.layout.Row(modifier, horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Bottom) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            key("▲", KeyEvent.KEYCODE_DPAD_UP)
            androidx.compose.foundation.layout.Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                key("◀", KeyEvent.KEYCODE_DPAD_LEFT)
                key("OK", KeyEvent.KEYCODE_DPAD_CENTER, big = true)
                key("▶", KeyEvent.KEYCODE_DPAD_RIGHT)
            }
            key("▼", KeyEvent.KEYCODE_DPAD_DOWN)
        }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            key("↩", KeyEvent.KEYCODE_BACK)
            key("⏯", KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
        }
    }
}
