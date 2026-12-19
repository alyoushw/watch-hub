package com.alyoushw.watchhub.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration

/**
 * The window the app really has (not the phone's whole screen): its width and height in dp, and the size classes Material
 * defines for them (compact < 600dp, medium 600–839dp, expanded ≥ 840dp). It follows the window when a foldable opens or
 * closes, the device turns, or the window is resized, because it reads the activity's configuration (the activity handles
 * those changes itself and is not recreated).
 */
enum class SizeClass { Compact, Medium, Expanded }

class WindowInfo(val widthDp: Int, val heightDp: Int) {
    val width: SizeClass get() = when { widthDp < 600 -> SizeClass.Compact; widthDp < 840 -> SizeClass.Medium; else -> SizeClass.Expanded }
    val height: SizeClass get() = when { heightDp < 480 -> SizeClass.Compact; heightDp < 900 -> SizeClass.Medium; else -> SizeClass.Expanded }
    val landscape: Boolean get() = widthDp > heightDp
}

@Composable
fun rememberWindowInfo(): WindowInfo {
    val c = LocalConfiguration.current
    return WindowInfo(c.screenWidthDp, c.screenHeightDp)
}
