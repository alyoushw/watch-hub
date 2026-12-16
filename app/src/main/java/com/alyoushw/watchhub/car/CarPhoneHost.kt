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
    fun add(v: View) { list.remove(v); list.add(v) }
    fun remove(v: View) { list.remove(v) }
    fun top(): View? = list.lastOrNull { it.isAttachedToWindow && it.isShown }
    fun clear() = list.clear()

    private var watching = false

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
                    list.remove(element)
                    return super.remove(element)
                }
                override fun removeAt(index: Int): View {
                    val v = super.removeAt(index)
                    list.remove(v)
                    return v
                }
            }
            field.set(instance, views)
        } catch (e: Throwable) {
            android.util.Log.w("WatchHubCar", "windows of the phone interface not watched", e)
        }
    }

    private fun onAdd(v: View) {
        if (!v.context.isCarScreen()) return
        val p = v.layoutParams as? WindowManager.LayoutParams ?: return
        if (p.type in WindowManager.LayoutParams.FIRST_APPLICATION_WINDOW..WindowManager.LayoutParams.LAST_APPLICATION_WINDOW) {
            p.type = WindowManager.LayoutParams.TYPE_PRIVATE_PRESENTATION
            p.token = null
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
                            com.alyoushw.watchhub.ui.TvKeyboardGate { com.alyoushw.watchhub.ui.NextRoot() }
                        }
                    }
                }
            }
        }
    }
}
