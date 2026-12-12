package com.alyoushw.watchhub.player

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings

/** Opening YouTube by itself: when the device (a car box) starts, and / or whenever the app opens. */
object YouTubeAutoStart {
    private fun prefs(context: Context) = context.getSharedPreferences("youtube", Context.MODE_PRIVATE)

    fun onBoot(context: Context) = prefs(context).getBoolean("bootYouTube", false)
    fun setOnBoot(context: Context, on: Boolean) = prefs(context).edit().putBoolean("bootYouTube", on).apply()
    fun onLaunch(context: Context) = prefs(context).getBoolean("launchYouTube", false)
    fun setOnLaunch(context: Context, on: Boolean) = prefs(context).edit().putBoolean("launchYouTube", on).apply()

    /** Android 10 and newer let an app open a screen by itself after start-up only with «الظهور فوق التطبيقات». */
    fun needsOverlay(context: Context) = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && !Settings.canDrawOverlays(context)

    fun overlaySettings(context: Context) = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, android.net.Uri.parse("package:${context.packageName}"))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun open(context: Context) {
        runCatching {
            context.startActivity(
                Intent(context, YouTubeTvActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT),
            )
        }
    }
}

/** The device finished starting: open YouTube if chosen. */
class YouTubeBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val a = intent.action ?: return
        if (a != Intent.ACTION_BOOT_COMPLETED && a != "android.intent.action.QUICKBOOT_POWERON" && a != "com.htc.intent.action.QUICKBOOT_POWERON") return
        if (YouTubeAutoStart.onBoot(context)) YouTubeAutoStart.open(context)
    }
}
