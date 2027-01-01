package com.alyoushw.watchhub.car

import android.app.Presentation
import android.graphics.Color
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.ViewGroup
import androidx.activity.OnBackPressedCallback
import androidx.car.app.AppManager
import androidx.car.app.CarContext
import androidx.car.app.SurfaceCallback
import androidx.car.app.SurfaceContainer
import androidx.car.app.model.Action
import androidx.car.app.model.ActionStrip
import androidx.car.app.model.ItemList
import androidx.car.app.model.SearchTemplate
import androidx.car.app.model.Template
import androidx.car.app.navigation.model.NavigationTemplate
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.alyoushw.watchhub.R
import com.alyoushw.watchhub.player.PlayerActivity

/**
 * The car app as one full screen in Watch Hub's own look. Android Auto lets an app draw freely only on a navigation
 * template's surface: the app's interface (Compose) is drawn there through a private display, and the car's taps
 * (and drags, where the car sends them) are passed on to it as touches.
 */
class CarSurfaceScreen(context: CarContext) : CarScreen(context) {
    private val ui = CarUiState(carContext, scope, { (carContext.applicationContext as com.alyoushw.watchhub.WatchHubApp).container },
        openKeyboard = ::openKeyboard)
    private var display: VirtualDisplay? = null
    private var presentation: Presentation? = null
    private var owner: ViewOwner? = null
    private val main = Handler(Looper.getMainLooper())

    private val back = object : OnBackPressedCallback(true) {
        override fun handleOnBackPressed() { if (!ui.back()) screenManager.pop() }
    }

    private val surfaceCallback = object : SurfaceCallback {
        override fun onSurfaceAvailable(container: SurfaceContainer) { reconnect(container) }
        override fun onVisibleAreaChanged(visibleArea: Rect) { ui.visible.value = Rect(visibleArea) }
        // The screen is taken away (the car's keyboard, the plain lists): the interface stays alive behind it, with its
        // pages (a half-filled sign-in page keeps what was typed), and is shown again when the screen comes back.
        override fun onSurfaceDestroyed(container: SurfaceContainer) { park() }
        override fun onClick(x: Float, y: Float) { tap(x, y) }
        override fun onScroll(distanceX: Float, distanceY: Float) { drag(distanceX, distanceY) }
        override fun onFling(velocityX: Float, velocityY: Float) {
            if (ui.phoneOn() && ui.modal == null) throwDrag(velocityX, velocityY) else ui.flingNow(velocityX, velocityY)
        }
        // The car turns a quick double tap into a zoom: on a video it is the two taps (seeking).
        override fun onScale(focusX: Float, focusY: Float, scaleFactor: Float) { scale(focusX, focusY) }
    }

    init {
        carContext.onBackPressedDispatcher.addCallback(this, back)
        // Videos the phone's interface plays on the car screen go to the car's player.
        PlayerActivity.carSink = carPlayerSink(ui)
        com.alyoushw.watchhub.player.YouTubeTvActivity.carOpen = { c ->
            if (c.isCarScreen()) { main.post { ui.select(CarTab.YOUTUBE) }; true } else false
        }
        // A link shared from the phone brings Watch Hub to the front of the car screen.
        CarLink.carOn = true
        CarLink.wake = {
            carContext.startCarApp(android.content.Intent().setComponent(android.content.ComponentName(carContext, WatchCarService::class.java)))
        }
        // Back on this screen (e.g. from the plain lists' own player, which takes the surface): take it again.
        lifecycle.addObserver(object : androidx.lifecycle.DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) {
                carContext.getCarService(AppManager::class.java).setSurfaceCallback(surfaceCallback)
            }
            override fun onStop(owner: LifecycleOwner) { park() }
        })
    }

    /**
     * Typing: Watch Hub's own keyboard drawn on the car screen (the car's keyboard is locked while driving), and at the
     * same time a reply box in a notification on the phone; the car's own keyboard is one button away. Whichever is sent first.
     */
    private fun openKeyboard(start: String, hint: String, onText: (String) -> Unit) {
        var kb: CarKeyboardScreen? = null
        var finished = false
        fun done(t: String) {
            if (finished) return
            finished = true
            CarSearch.close(carContext)
            ui.keys.value = null
            if (kb != null && screenManager.top === kb) screenManager.pop()
            kb = null
            onText(t)
        }
        fun cancel() {
            if (finished) return
            finished = true
            CarSearch.close(carContext)
            ui.keys.value = null
            if (kb != null && screenManager.top === kb) screenManager.pop()
            kb = null
            ui.keyboardClosed?.invoke()
        }
        fun carKeyboard() {
            if (finished || kb != null) return
            val k = CarKeyboardScreen(carContext, ui.keys.value?.text?.value ?: start, hint) { done(it) }
            kb = k
            // Closed with the car's back: Watch Hub's keyboard is there again.
            k.lifecycle.addObserver(androidx.lifecycle.LifecycleEventObserver { _, e ->
                if (e == androidx.lifecycle.Lifecycle.Event.ON_DESTROY && kb === k) kb = null
            })
            screenManager.push(k)
        }
        ui.keys.value = CarKeysRequest(start, hint, onText = { done(it) }, onCancel = { cancel() }, carKeyboard = { carKeyboard() })
        CarSearch.open(carContext, hint) { done(it) }
    }

    /** The size the interface was made for: the same screen back is drawn on again, a new size makes it anew. */
    private var shape: Triple<Int, Int, Int>? = null

    private fun reconnect(c: SurfaceContainer) {
        val surface = c.surface ?: return
        val vd = display
        if (vd != null && presentation != null && shape == Triple(c.width, c.height, c.dpi)) {
            if (runCatching { vd.surface = surface }.isSuccess) return
        }
        attach(c)
    }

    /** No screen for now: the interface keeps running, drawing nowhere. */
    private fun park() {
        finishDrag()
        runCatching { display?.surface = null }
    }

    private fun attach(c: SurfaceContainer) {
        detach()
        val surface = c.surface ?: return
        try {
            val dm = carContext.getSystemService(DisplayManager::class.java) ?: return
            val vd = dm.createVirtualDisplay("WatchHubCar", c.width, c.height, c.dpi, surface, DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY)
            val pres = Presentation(carContext, vd.display, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
            val o = ViewOwner().also { it.start() }
            // The car screen's context: windows the phone's interface opens (dialogs, menus) can show on it.
            val view = ComposeView(CarPhoneContext(pres.context)).apply {
                setViewTreeLifecycleOwner(o)
                setViewTreeSavedStateRegistryOwner(o)
                setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
                setContent { CarApp(ui, c.height) }
            }
            pres.setContentView(view, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            pres.window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            pres.window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.BLACK))
            pres.show()
            display = vd; presentation = pres; owner = o; shape = Triple(c.width, c.height, c.dpi)
            CarWindows.host = { presentation?.window?.decorView?.windowToken }
            addToolsOver(pres, o, c.height)
        } catch (e: Exception) {
            runCatching { presentation?.dismiss() }; runCatching { display?.release() }
            display = null; presentation = null
        }
    }

    /** The tools' own window (see [CarToolsOver]): a sub-panel, always above the dialogs attached to the car screen. */
    private var toolsView: ComposeView? = null

    private fun addToolsOver(pres: Presentation, o: ViewOwner, heightPx: Int) {
        val decor = pres.window?.decorView ?: return
        val wm = pres.window?.windowManager ?: return
        // Added once the car screen's window is there (its token), the window passes every touch through itself:
        // the car's touches on the tools are sent to it here.
        decor.post {
            if (presentation !== pres) return@post
            val token = decor.windowToken ?: return@post
            try {
                val v = ComposeView(pres.context).apply {
                    setViewTreeLifecycleOwner(o)
                    setViewTreeSavedStateRegistryOwner(o)
                    setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
                    setContent { CarToolsOver(ui, heightPx) }
                }
                val lp = android.view.WindowManager.LayoutParams(
                    android.view.WindowManager.LayoutParams.MATCH_PARENT, android.view.WindowManager.LayoutParams.MATCH_PARENT,
                    android.view.WindowManager.LayoutParams.TYPE_APPLICATION_SUB_PANEL,
                    android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                        android.view.WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                    android.graphics.PixelFormat.TRANSLUCENT,
                ).apply { this.token = token; title = "WatchHubCarTools" }
                wm.addView(v, lp)
                toolsView = v
                ui.toolsOver = true
            } catch (e: Exception) {
                android.util.Log.w("WatchHubCar", "tools window not added", e)
                ui.toolsOver = false
            }
        }
    }

    private fun detach() {
        ui.toolsOver = false
        toolsView?.let { v -> runCatching { presentation?.window?.windowManager?.removeViewImmediate(v) } }
        toolsView = null
        CarWindows.clear()
        CarWindows.host = null
        runCatching { presentation?.dismiss() }
        runCatching { display?.release() }
        owner?.stop()
        display = null; presentation = null; owner = null; shape = null
    }

    // --- Touches from the car ---
    private var dragDown = 0L
    private var dragX = 0f
    private var dragY = 0f
    private val endDrag = Runnable { finishDrag() }

    /** The window a touch went down on (a dialog or menu of the phone's interface, or null: the screen itself). */
    private var touchWindow: android.view.View? = null

    private fun send(action: Int, x: Float, y: Float, down: Long, at: Long = SystemClock.uptimeMillis()) {
        val p = presentation ?: return
        val ev = MotionEvent.obtain(down, at, action, x, y, 0)
        ev.source = InputDevice.SOURCE_TOUCHSCREEN
        // A dialog or menu open over the screen takes the touch, in its own coordinates (the whole gesture goes to one window).
        if (action == MotionEvent.ACTION_DOWN) touchWindow = toolsView.takeIf { ui.onToolsOver(x, y) } ?: CarWindows.top(x, y)
        val w = touchWindow
        if (w != null && w.isAttachedToWindow) {
            val at = IntArray(2)
            runCatching { w.getLocationOnScreen(at) }
            ev.offsetLocation(-at[0].toFloat(), -at[1].toFloat())
            runCatching { w.dispatchTouchEvent(ev) }
        } else runCatching { p.dispatchTouchEvent(ev) }
        ev.recycle()
    }

    private var tapAt = 0L
    private var tapX = 0f
    private var tapY = 0f
    private var scaleAt = 0L

    /**
     * A double tap reaches the app as a zoom, not as a second tap. On a video (the player, YouTube) it becomes the two
     * taps there, so two taps on a side seek: only the second when the first already came as a tap. A pinch sends many
     * zooms in a row: only its first one counts.
     */
    private fun scale(fx: Float, fy: Float) {
        val now = SystemClock.uptimeMillis()
        val burst = now - scaleAt < 400
        scaleAt = now
        if (burst || !ui.onVideo()) return
        val (x, y) = if (fx >= 0f && fy >= 0f) fx to fy else ui.lastTouch
        if (ui.hitAt(x, y) != null) return
        val near = Math.abs(x - tapX) < (shape?.first ?: 1000) * 0.15f && Math.abs(y - tapY) < (shape?.second ?: 600) * 0.3f
        if (now - tapAt < 800 && near) tap(x, y)
        else { tap(x, y); main.postDelayed({ tap(x, y) }, 120) }
    }

    private fun tap(x: Float, y: Float) {
        finishDrag()
        tapAt = SystemClock.uptimeMillis(); tapX = x; tapY = y
        // The floating tools and their panels: pressed here, by where they are (over a video the tap may not reach them).
        val press = if (CarWindows.top(x, y) != null && !ui.onToolsOver(x, y)) null else runCatching { ui.hitAt(x, y)?.action?.invoke() }.getOrNull()
        if (press != null) {
            ui.touched(x, y)
            ui.touchAt.longValue = System.currentTimeMillis()
            runCatching { press() }
            return
        }
        val down = SystemClock.uptimeMillis()
        send(MotionEvent.ACTION_DOWN, x, y, down)
        main.postDelayed({ send(MotionEvent.ACTION_UP, x, y, down) }, 40)
        // Over a window of the phone's interface the screen itself feels no touch: hidden tools come back here.
        if (CarWindows.open.intValue > 0) ui.touchAt.longValue = System.currentTimeMillis()
        ui.touched(x, y)
    }

    /** A drag the car reports as distances: one finger put down where the last tap was, moved, lifted when it stops. */
    private fun drag(dx: Float, dy: Float) {
        if (dragDown == 0L) {
            dragDown = SystemClock.uptimeMillis()
            dragMoved = 0f
            // From where the finger last was; on YouTube, from the middle of the page when the last tap was elsewhere.
            val start = ui.dragStart()
            ui.dragFrom = start
            dragX = start.first; dragY = start.second
            send(MotionEvent.ACTION_DOWN, dragX, dragY, dragDown)
        }
        dragX -= dx; dragY -= dy
        dragMoved += Math.abs(dx) + Math.abs(dy)
        send(MotionEvent.ACTION_MOVE, dragX, dragY, dragDown)
        main.removeCallbacks(endDrag)
        main.postDelayed(endDrag, 120)
    }

    private fun finishDrag() {
        main.removeCallbacks(endDrag)
        // A drag too small to move anything must not end as a tap on what the finger was put down on.
        if (dragDown != 0L) send(if (dragMoved < slop()) MotionEvent.ACTION_CANCEL else MotionEvent.ACTION_UP, dragX, dragY, dragDown)
        dragDown = 0L
    }

    private var dragMoved = 0f
    private fun slop(): Float = runCatching { android.view.ViewConfiguration.get(carContext).scaledTouchSlop.toFloat() }.getOrDefault(16f)

    /**
     * A quick swipe on the phone's interface: the finger goes on at the swipe's speed for a moment and lifts, so its lists
     * keep moving as on the phone (the car reports the speed apart from the drag).
     */
    private fun throwDrag(vx: Float, vy: Float) {
        main.removeCallbacks(endDrag)
        val cap = 6000f
        val sx = vx.coerceIn(-cap, cap); val sy = vy.coerceIn(-cap, cap)
        val now = SystemClock.uptimeMillis()
        if (dragDown == 0L) {
            dragDown = now
            val start = ui.dragStart()
            ui.dragFrom = start
            dragX = start.first; dragY = start.second
            send(MotionEvent.ACTION_DOWN, dragX, dragY, dragDown, now)
        }
        for (i in 1..5) {
            dragX += sx * 0.008f; dragY += sy * 0.008f
            send(MotionEvent.ACTION_MOVE, dragX, dragY, dragDown, now + 8L * i)
        }
        send(MotionEvent.ACTION_UP, dragX, dragY, dragDown, now + 40L)
        dragDown = 0L
    }

    override fun released() {
        CarSearch.close(carContext)
        CarLink.carOn = false
        CarLink.wake = null
        main.removeCallbacksAndMessages(null)
        runCatching { carContext.getCarService(AppManager::class.java).setSurfaceCallback(null) }
        detach()
        ui.release()
        PlayerActivity.carSink = null
        com.alyoushw.watchhub.player.YouTubeTvActivity.carOpen = null
        ui.releasePhone()
    }

    override fun onGetTemplate(): Template {
        // The car's own buttons over the picture: the keyboard for search, and the plain lists (in case a car does
        // not pass taps on to the screen).
        val strip = ActionStrip.Builder()
            .addAction(Action.Builder().setIcon(icon(R.drawable.ic_car_search)).setOnClickListener { ui.openSearch() }.build())
            .addAction(Action.Builder().setIcon(icon(R.drawable.ic_car_more)).setOnClickListener { screenManager.push(CarHomeScreen(carContext) { ui.select(CarTab.HOME) }) }.build())
            .build()
        return NavigationTemplate.Builder().setActionStrip(strip).build()
    }

    /** A lifecycle and saved state for the interface drawn on the car's screen. */
    private class ViewOwner : LifecycleOwner, SavedStateRegistryOwner {
        private val registry = LifecycleRegistry(this)
        private val saved = SavedStateRegistryController.create(this)
        override val lifecycle: Lifecycle get() = registry
        override val savedStateRegistry: SavedStateRegistry get() = saved.savedStateRegistry
        fun start() {
            saved.performRestore(Bundle())
            registry.currentState = Lifecycle.State.RESUMED
        }
        fun stop() { registry.currentState = Lifecycle.State.DESTROYED }
    }
}

/** The car's own keyboard (only it can type in the car): the text goes back to the search page. */
class CarKeyboardScreen(context: CarContext, private val start: String, private val hint: String, private val onSubmit: (String) -> Unit) : CarScreen(context) {
    override fun onGetTemplate(): Template = SearchTemplate.Builder(object : SearchTemplate.SearchCallback {
        override fun onSearchTextChanged(searchText: String) {}
        override fun onSearchSubmitted(searchText: String) {
            if (searchText.isBlank()) return
            onSubmit(searchText.trim())
        }
    }).setHeaderAction(Action.BACK).setSearchHint(hint).setShowKeyboardByDefault(true)
        .apply { if (start.isNotBlank()) setInitialSearchText(start) }
        .setItemList(ItemList.Builder().setNoItemsMessage("اكتب واضغط بحث، أو اكتب من إشعار «بحث السيارة» في الجوال").build()).build()
}
