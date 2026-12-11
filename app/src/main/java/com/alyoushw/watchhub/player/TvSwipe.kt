package com.alyoushw.watchhub.player

import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs
import kotlin.math.sign

/**
 * Swipes for YouTube's TV interface on a touch screen (it only follows a remote): the finger's travel becomes arrow
 * presses, one per [step] pixels, like scrolling: finger to the left → the row moves on (→), finger up → down the page.
 * A plain tap still reaches the page.
 */
internal class SwipeSteps(private val step: Float) {
    private var ax = 0f
    private var ay = 0f
    /** 0 until the finger has clearly moved, then 1 sideways or 2 up/down for the rest of the swipe. */
    var axis = 0
        private set

    fun move(dx: Float, dy: Float): List<Int> {
        ax += dx; ay += dy
        if (axis == 0) {
            if (abs(ax) < step * 0.5f && abs(ay) < step * 0.5f) return emptyList()
            axis = if (abs(ax) >= abs(ay)) 1 else 2
        }
        val out = ArrayList<Int>()
        if (axis == 1) {
            ay = 0f
            while (abs(ax) >= step) { out += if (ax < 0) KeyEvent.KEYCODE_DPAD_RIGHT else KeyEvent.KEYCODE_DPAD_LEFT; ax -= sign(ax) * step }
        } else {
            ax = 0f
            while (abs(ay) >= step) { out += if (ay < 0) KeyEvent.KEYCODE_DPAD_DOWN else KeyEvent.KEYCODE_DPAD_UP; ay -= sign(ay) * step }
        }
        return out
    }
}

/** Swipes on [view] become arrow presses through [send] while [enabled] (the TV interface is open). */
class TvSwipe(private val step: Float, private val enabled: () -> Boolean, private val send: (Int) -> Unit) : View.OnTouchListener {
    private var steps = SwipeSteps(step)
    private var lastX = 0f
    private var lastY = 0f
    private var swiping = false

    @android.annotation.SuppressLint("ClickableViewAccessibility")
    override fun onTouch(v: View, e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { steps = SwipeSteps(step); lastX = e.x; lastY = e.y; swiping = false; return false }
            MotionEvent.ACTION_MOVE -> {
                if (!enabled()) return false
                val keys = steps.move(e.x - lastX, e.y - lastY)
                lastX = e.x; lastY = e.y
                if (steps.axis != 0 && !swiping) {
                    swiping = true
                    // The page saw the finger go down: tell it the touch is over, so it is not taken as a tap.
                    val c = MotionEvent.obtain(e)
                    c.action = MotionEvent.ACTION_CANCEL
                    runCatching { v.onTouchEvent(c) }
                    c.recycle()
                }
                keys.forEach { runCatching { send(it) } }
                return swiping
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { val was = swiping; swiping = false; return was }
        }
        return swiping
    }
}
