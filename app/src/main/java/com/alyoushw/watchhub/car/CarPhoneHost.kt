package com.alyoushw.watchhub.car

import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.OnBackPressedDispatcherOwner
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.core.app.ActivityOptionsCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import com.alyoushw.watchhub.player.PlayerActivity
import com.alyoushw.watchhub.player.QueueItem

// ---------------------------------------------------------------------------------------------
// The phone's whole interface on the car screen («التطبيق»): the same screens, settings, favourites and sources as on
// the phone. What a phone screen gives an app (back, its windows, the player) is given here by the car.
// ---------------------------------------------------------------------------------------------

/** The windows the phone's interface opens on the car screen (dialogs, menus), newest last: the car's touches go to the top one. */
internal object CarWindows {
    private val list = java.util.concurrent.CopyOnWriteArrayList<View>()
    /** How many are open now: while one is, the floating tools are drawn above them (see CarToolsOver). */
    val open = androidx.compose.runtime.mutableIntStateOf(0)
    private fun count() { open.intValue = list.size }
    fun add(v: View) { list.remove(v); list.add(v); count() }
    fun remove(v: View) { list.remove(v); count() }
    /**
     * The window a touch at ([x], [y]) goes to: the newest dialog or menu (they take every touch, a touch outside closes
     * them); a small window that does not take the keys (a hint) only where it is. Null: the screen itself.
     */
    fun top(x: Float? = null, y: Float? = null): View? {
        for (v in list.reversed()) {
            if (!v.isAttachedToWindow || !v.isShown) continue
            val p = v.layoutParams as? WindowManager.LayoutParams ?: continue
            val passive = p.type in WindowManager.LayoutParams.FIRST_SUB_WINDOW..WindowManager.LayoutParams.LAST_SUB_WINDOW &&
                p.type != WindowManager.LayoutParams.TYPE_APPLICATION_ATTACHED_DIALOG &&
                (p.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE) != 0
            if (!passive) return v
            if (x != null && y != null) {
                val at = IntArray(2)
                runCatching { v.getLocationOnScreen(at) }
                if (x >= at[0] && x < at[0] + v.width && y >= at[1] && y < at[1] + v.height) return v
            }
        }
        return null
    }
    fun clear() { list.clear(); count() }

    private var watching = false
    /** The car screen's window (its token), set while it is shown: the dialogs open attached to it. */
    @Volatile var host: (() -> android.os.IBinder?)? = null
    /** The dialogs' windows can be made the car screen's kind (the system's list of windows was reached). */
    @Volatile var watched = false
        private set

    /**
     * A phone window (a dialog) needs an activity, and the car screen has none: just before such a window opens on the car
     * screen it becomes the car screen's own kind (as the car screen itself is), and is remembered so touches and back reach it.
     * Done where the system lists the app's windows; if that cannot be reached, nothing changes.
     */
    @android.annotation.SuppressLint("PrivateApi", "DiscouragedPrivateApi", "SoonBlockedPrivateApi", "BlockedPrivateApi")
    fun watch() {
        if (watching) return
        watching = true
        try {
            val global = Class.forName("android.view.WindowManagerGlobal")
            val instance = global.getMethod("getInstance").invoke(null)
            val field = global.getDeclaredField("mViews").apply { isAccessible = true }
            @Suppress("UNCHECKED_CAST")
            val old = field.get(instance) as ArrayList<View>
            val views = object : ArrayList<View>(old) {
                override fun add(element: View): Boolean {
                    runCatching { onAdd(element) }
                    return super.add(element)
                }
                override fun remove(element: View): Boolean {
                    CarWindows.remove(element)
                    return super.remove(element)
                }
                override fun removeAt(index: Int): View {
                    val v = super.removeAt(index)
                    CarWindows.remove(v)
                    return v
                }
            }
            field.set(instance, views)
            watched = true
        } catch (e: Throwable) {
            android.util.Log.w("WatchHubCar", "windows of the phone interface not watched", e)
        }
    }

    private fun onAdd(v: View) {
        if (!v.context.isCarScreen()) return
        val p = v.layoutParams as? WindowManager.LayoutParams ?: return
        if (p.type in WindowManager.LayoutParams.FIRST_APPLICATION_WINDOW..WindowManager.LayoutParams.LAST_APPLICATION_WINDOW) {
            // A dialog of the car screen itself (like a dialog of an activity); else a window of the car screen's own kind.
            val host = runCatching { host?.invoke() }.getOrNull()
            if (host != null) { p.type = WindowManager.LayoutParams.TYPE_APPLICATION_ATTACHED_DIALOG; p.token = host }
            else { p.type = WindowManager.LayoutParams.TYPE_PRIVATE_PRESENTATION; p.token = null }
            add(v)
        } else if (p.type in WindowManager.LayoutParams.FIRST_SUB_WINDOW..WindowManager.LayoutParams.LAST_SUB_WINDOW) add(v) // menus: touches go to them

    }
}

/**
 * The car screen's context: anything the phone's interface starts from it (another app) opens as a task of its own,
 * and the windows it opens (dialogs) are made the car screen's own kind (see [CarWindows.watch]).
 */
internal class CarPhoneContext(base: Context) : ContextWrapper(base) {
    init { CarWindows.watch() }

    /**
     * The windows of the car screen, but not tied to the car screen's own window kind: on newer Android a window opened
     * through the car screen's context must be that kind, and a dialog is made that kind only just before it opens.
     */
    private val windows: Any? by lazy {
        if (!CarWindows.watched) return@lazy null
        try {
            @Suppress("DEPRECATION")
            val display = (base.getSystemService(Context.WINDOW_SERVICE) as WindowManager).defaultDisplay
            base.applicationContext.createDisplayContext(display).getSystemService(Context.WINDOW_SERVICE)
        } catch (e: Exception) { null }
    }

    override fun getSystemService(name: String): Any? =
        if (name == Context.WINDOW_SERVICE) windows ?: super.getSystemService(name) else super.getSystemService(name)
    override fun startActivity(intent: Intent) { startActivity(intent, null) }
    override fun startActivity(intent: Intent, options: Bundle?) {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try { super.startActivity(intent, options) } catch (_: Exception) { }
    }
}

/** The context is the car screen's (also through a dialog's themed context). */
internal fun Context.isCarScreen(): Boolean {
    var c: Context? = this
    while (c != null) {
        if (c is CarPhoneContext) return true
        c = (c as? ContextWrapper)?.baseContext
    }
    return false
}

/** What an activity would give the phone's screens: their kept state, back, and the requests to other apps (none in a car). */
internal class CarPhoneOwner : ViewModelStoreOwner, OnBackPressedDispatcherOwner, ActivityResultRegistryOwner {
    private val registry = LifecycleRegistry(this).apply { currentState = Lifecycle.State.RESUMED }
    override val lifecycle: Lifecycle get() = registry
    override val viewModelStore = ViewModelStore()
    override val onBackPressedDispatcher = OnBackPressedDispatcher()
    override val activityResultRegistry = object : ActivityResultRegistry() {
        override fun <I, O> onLaunch(requestCode: Int, contract: ActivityResultContract<I, O>, input: I, options: ActivityOptionsCompat?) {
            // Permissions, pickers and voice typing are the phone's: nothing opens on the car screen.
        }
    }
    fun release() { viewModelStore.clear(); registry.currentState = Lifecycle.State.DESTROYED }
}

/** Back on the car screen: a dialog of the phone's interface closes first. */
internal fun backToTopWindow(): Boolean {
    val top = CarWindows.top() ?: return false
    val t = android.os.SystemClock.uptimeMillis()
    top.dispatchKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK, 0))
    top.dispatchKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK, 0))
    return true
}

/** Videos the phone's interface plays on the car screen go to the car's player (the rest opens on the phone, as before). */
internal fun carPlayerSink(s: CarUiState): (Context, List<QueueItem>, Int) -> Boolean = { context, items, index ->
    val sel = items.getOrNull(index)
    if (!context.isCarScreen() || sel == null) false
    else {
        val list = items.map { CarItem(it.urls, it.entry, it.mimeType, it.httpHeaders, it.subtitles) }
        android.os.Handler(android.os.Looper.getMainLooper()).post { s.play(list, index) }
        true
    }
}

/** The phone's interface, as on the phone (its theme, its screens), in the car's page area. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun PhoneAppPage(s: CarUiState, modifier: Modifier) {
    val owner = s.phone
    Box(modifier.carDrag(s) { }) {
        CompositionLocalProvider(
            LocalViewModelStoreOwner provides owner,
            LocalOnBackPressedDispatcherOwner provides owner,
            LocalActivityResultRegistryOwner provides owner,
            com.alyoushw.watchhub.ui.LocalCarRailExtras provides remember(s) {
                listOf(
                    Triple<String, androidx.compose.ui.graphics.vector.ImageVector, () -> Unit>("الجوال", CarIcons.Phone, { s.select(CarTab.PHONE) }),
                    Triple<String, androidx.compose.ui.graphics.vector.ImageVector, () -> Unit>("يوتيوب", CarIcons.YouTube, { s.select(CarTab.YOUTUBE) }),
                )
            },
        ) {
            com.alyoushw.watchhub.ui.WatchHubTheme {
                val margin = with(LocalDensity.current) { androidx.compose.ui.unit.Dp(24f).toPx() }
                CompositionLocalProvider(
                    androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides remember(margin) { com.alyoushw.watchhub.ui.CalmBringIntoView(margin) },
                ) {
                    // The screen's size as the phone's screens read it, in the car's sizes (the car screen's own numbers are for
                    // its pixels): they lay out as on a phone held sideways.
                    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
                        val base = androidx.compose.ui.platform.LocalConfiguration.current
                        val w = maxWidth.value.toInt().coerceAtLeast(1); val h = maxHeight.value.toInt().coerceAtLeast(1)
                        val conf = remember(base, w, h) {
                            android.content.res.Configuration(base).apply {
                                screenWidthDp = w; screenHeightDp = h; smallestScreenWidthDp = minOf(w, h)
                                orientation = if (w >= h) android.content.res.Configuration.ORIENTATION_LANDSCAPE else android.content.res.Configuration.ORIENTATION_PORTRAIT
                            }
                        }
                        CompositionLocalProvider(androidx.compose.ui.platform.LocalConfiguration provides conf) {
                            CarTyping(s) { com.alyoushw.watchhub.ui.TvKeyboardGate { com.alyoushw.watchhub.ui.NextRoot() } }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Typing on the car screen: a text box of the phone's interface that starts taking text opens the car's keyboard (or
 * typing from the phone's notification, as for the car's own search) instead of the phone's keyboard, and what is typed
 * goes into that box, then its action runs (search, next, done). The box lets go afterwards, so tapping it again types again.
 */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
internal fun CarTyping(s: CarUiState, content: @Composable () -> Unit) {
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    val interceptor = remember(s, focus) {
        val open = booleanArrayOf(false)
        val conn = arrayOfNulls<android.view.inputmethod.InputConnection>(1)
        androidx.compose.ui.platform.PlatformTextInputInterceptor { request, _ ->
            val info = android.view.inputmethod.EditorInfo()
            val ic = request.createInputConnection(info)
            conn[0] = ic
            if (!open[0]) {
                open[0] = true
                val now = textOf(ic)
                val hint = info.hintText?.toString()?.takeIf { it.isNotBlank() } ?: "اكتب هنا"
                val finish = {
                    open[0] = false
                    s.keyboardClosed = null
                    runCatching { focus.clearFocus(force = true) }
                    Unit
                }
                s.keyboardClosed = finish
                s.typeInPage(now, hint) { text ->
                    val c = conn[0]
                    if (c != null) runCatching {
                        val old = textOf(c)
                        c.beginBatchEdit()
                        c.setSelection(0, old.length)
                        c.commitText(text, 1)
                        c.endBatchEdit()
                        val action = info.imeOptions and android.view.inputmethod.EditorInfo.IME_MASK_ACTION
                        if (action != android.view.inputmethod.EditorInfo.IME_ACTION_NONE && action != android.view.inputmethod.EditorInfo.IME_ACTION_UNSPECIFIED)
                            c.performEditorAction(action)
                    }
                    finish()
                }
            }
            kotlinx.coroutines.awaitCancellation()
        }
    }
    androidx.compose.ui.platform.InterceptPlatformTextInput(interceptor) { content() }
}

/** The whole text of a text box, through its connection. */
private fun textOf(c: android.view.inputmethod.InputConnection): String =
    runCatching { c.getExtractedText(android.view.inputmethod.ExtractedTextRequest(), 0)?.text?.toString() }.getOrNull()
        ?: runCatching { "${c.getTextBeforeCursor(4000, 0) ?: ""}${c.getTextAfterCursor(4000, 0) ?: ""}" }.getOrDefault("")
