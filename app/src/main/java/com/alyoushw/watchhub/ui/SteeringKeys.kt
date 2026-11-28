package com.alyoushw.watchhub.ui

import android.view.KeyEvent
import androidx.compose.foundation.focusable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.nativeKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView

/**
 * Car steering-wheel buttons (they arrive as media keys): «next» / channel-up move to the next control, «previous» /
 * channel-down to the one before, and play-pause (or the headset button) presses the focused control, exactly like the
 * remote's OK. Put on the root of a screen or dialog so the keys work there even before anything was touched.
 */
@Composable
fun Modifier.steeringKeys(): Modifier {
    val focus = LocalFocusManager.current
    val view = LocalView.current
    val fr = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { fr.requestFocus() } }
    return this
        .focusRequester(fr)
        .onPreviewKeyEvent { e ->
            val code = e.nativeKeyEvent.keyCode
            val down = e.type == KeyEventType.KeyDown
            when (code) {
                KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.KEYCODE_CHANNEL_UP -> { if (down) focus.moveFocus(FocusDirection.Next); true }
                KeyEvent.KEYCODE_MEDIA_PREVIOUS, KeyEvent.KEYCODE_CHANNEL_DOWN -> { if (down) focus.moveFocus(FocusDirection.Previous); true }
                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PAUSE, KeyEvent.KEYCODE_HEADSETHOOK -> {
                    if (down) {
                        view.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER))
                        view.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER))
                    }
                    true
                }
                else -> false
            }
        }
        .focusable()
}
