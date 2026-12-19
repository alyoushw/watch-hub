package com.alyoushw.watchhub.ui

import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.service.dreams.DreamService
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.alyoushw.watchhub.WatchHubApp
import com.alyoushw.watchhub.data.WatchEntry

/**
 * The same waiting screen as the TV's own screen saver (chosen in the TV's settings), so it shows outside the app too.
 * Any key closes it; OK carries on watching.
 */
class ScreensaverDream : DreamService(), LifecycleOwner, SavedStateRegistryOwner {
    private val registry = LifecycleRegistry(this)
    private val saved = SavedStateRegistryController.create(this)
    override val lifecycle: Lifecycle get() = registry
    override val savedStateRegistry: SavedStateRegistry get() = saved.savedStateRegistry
    private var entry: WatchEntry? = null

    override fun onCreate() {
        super.onCreate()
        saved.performRestore(null)
        registry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        isInteractive = true
        isFullscreen = true
        val app = application as? WatchHubApp
        entry = try { app?.container?.history?.continueList()?.firstOrNull { !it.finished && !it.isLive } } catch (_: Exception) { null }
        val shown = entry
        val view = ComposeView(this).apply {
            setViewTreeLifecycleOwner(this@ScreensaverDream)
            setViewTreeSavedStateRegistryOwner(this@ScreensaverDream)
            setContent { WatchHubTheme(forceDark = true) { SaverBody(shown, loadMatches = true) } }
        }
        window?.decorView?.let {
            it.setViewTreeLifecycleOwner(this)
            it.setViewTreeSavedStateRegistryOwner(this)
        }
        setContentView(view)
        registry.handleLifecycleEvent(Lifecycle.Event.ON_START)
        registry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_UP) {
            val ok = event.keyCode == KeyEvent.KEYCODE_DPAD_CENTER || event.keyCode == KeyEvent.KEYCODE_ENTER || event.keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER
            val e = entry
            val app = application as? WatchHubApp
            if (ok && e != null && app != null) runCatching { playEntry(NewTask(this), app.container, e) }
            finish()
        }
        return true
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_UP) finish()
        return true
    }

    override fun onDetachedFromWindow() {
        if (registry.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            registry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
            registry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
        }
        super.onDetachedFromWindow()
    }

    override fun onDestroy() {
        registry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        super.onDestroy()
    }

    /** The player opens from a service: it needs a task of its own. */
    private class NewTask(base: Context) : ContextWrapper(base) {
        override fun startActivity(intent: Intent) = super.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
