package com.alyoushw.watchhub.player

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings

/** Opening YouTube by itself: when the device (a car box) starts, and / or whenever the app opens. */
object YouTubeAutoStart {
    private fun prefs(context: Context) = context.getSharedPreferences("youtube", Context.MODE_PRIVATE)

    /**
     * The start-up choices live in storage readable before the device is unlocked, so the early
     * start-up message ([Intent.ACTION_LOCKED_BOOT_COMPLETED]) can read them.
     */
    private fun early(context: Context) =
        context.createDeviceProtectedStorageContext().getSharedPreferences("autostart", Context.MODE_PRIVATE)

    fun onBoot(context: Context): Boolean {
        val e = early(context)
        if (e.contains("boot")) return e.getBoolean("boot", false)
        // Chosen in an older version: kept in the regular storage.
        return runCatching { prefs(context).getBoolean("bootYouTube", false) }.getOrDefault(false)
    }

    fun setOnBoot(context: Context, on: Boolean) {
        early(context).edit().putBoolean("boot", on).apply()
        syncReceiver(context)
    }

    /**
     * The start-up listener is switched on only while «افتح يوتيوب أول ما يشتغل الجهاز» is chosen: otherwise Android
     * would wake the app at every start of every device for nothing.
     */
    fun syncReceiver(context: Context) {
        runCatching {
            val want = if (onBoot(context)) android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            else android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED
            val c = android.content.ComponentName(context, YouTubeBootReceiver::class.java)
            val pm = context.packageManager
            if (pm.getComponentEnabledSetting(c) != want) pm.setComponentEnabledSetting(c, want, android.content.pm.PackageManager.DONT_KILL_APP)
        }
    }
    fun onLaunch(context: Context) = prefs(context).getBoolean("launchYouTube", false)
    fun setOnLaunch(context: Context, on: Boolean) = prefs(context).edit().putBoolean("launchYouTube", on).apply()

    /** Seconds to wait after the start-up message, so the car box's own screen does not cover YouTube. */
    fun delay(context: Context) = early(context).getInt("delay", 0)
    fun setDelay(context: Context, s: Int) = early(context).edit().putInt("delay", s).apply()

    /** Android 10 and newer let an app open a screen by itself after start-up only with «الظهور فوق التطبيقات». */
    fun needsOverlay(context: Context) = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && !Settings.canDrawOverlays(context)

    fun overlaySettings(context: Context) = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, android.net.Uri.parse("package:${context.packageName}"))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun open(context: Context, auto: Boolean = false) {
        runCatching {
            context.startActivity(
                Intent(context, YouTubeTvActivity::class.java).putExtra(EXTRA_AUTO, auto)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT),
            )
        }
    }

    const val EXTRA_AUTO = "auto_start"

    /** The device's start, as a clock time in 10 s steps: the same for every message of one start. */
    private fun bootId() = (System.currentTimeMillis() - SystemClock.elapsedRealtime()) / 10_000

    /** Notes when [what] happened, in seconds after the device started (a new start clears the old notes). */
    fun note(context: Context, what: String) {
        runCatching {
            val e = early(context)
            val id = bootId()
            val ed = e.edit()
            if (Math.abs(e.getLong("bootId", 0L) - id) > 6) {
                ed.putLong("bootId", id).remove("t_early").remove("t_boot").remove("t_open").remove("opened")
            }
            ed.putLong("t_$what", SystemClock.elapsedRealtime() / 1000).commit()
        }
    }

    /** Whether YouTube was already opened by itself since this start. */
    fun openedThisBoot(context: Context): Boolean {
        val e = early(context)
        return Math.abs(e.getLong("bootId", 0L) - bootId()) <= 6 && e.getBoolean("opened", false)
    }

    fun markOpened(context: Context) = early(context).edit().putBoolean("opened", true).commit()

    /** «آخر تشغيل للجهاز: …» — when each start-up message came and when YouTube opened. */
    fun log(context: Context): String? {
        val e = early(context)
        if (!e.contains("bootId")) return null
        fun t(k: String) = if (e.contains(k)) "بعد ${e.getLong(k, 0)} ثانية" else "ما وصلت"
        return "آخر تشغيل للجهاز:\n• الرسالة المبكرة: ${t("t_early")}\n• الرسالة العادية: ${t("t_boot")}\n" +
            "• انفتح يوتيوب: ${if (e.contains("t_open")) "بعد ${e.getLong("t_open", 0)} ثانية" else "ما انفتح"}"
    }
}

/** The device finished starting (the early or the regular message): open YouTube if chosen, once per start. */
class YouTubeBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val what = when (intent.action) {
            Intent.ACTION_LOCKED_BOOT_COMPLETED -> "early"
            Intent.ACTION_BOOT_COMPLETED, "android.intent.action.QUICKBOOT_POWERON", "com.htc.intent.action.QUICKBOOT_POWERON" -> "boot"
            else -> return
        }
        YouTubeAutoStart.note(context, what)
        if (!YouTubeAutoStart.onBoot(context) || YouTubeAutoStart.openedThisBoot(context)) return
        val app = context.applicationContext
        val um = context.getSystemService(android.os.UserManager::class.java)
        fun unlocked() = um?.isUserUnlocked != false
        val wait = YouTubeAutoStart.delay(context) * 1000L
        val main = Handler(Looper.getMainLooper())
        // The early message (it comes long before the regular one, which waits behind every other app): YouTube
        // opens as soon as the device unlocks, a moment later on a car box. Not unlocked within 9 s: the regular
        // message opens it.
        val done = goAsync()
        val started = SystemClock.elapsedRealtime()
        fun tryOpen() {
            if (!unlocked()) {
                if (SystemClock.elapsedRealtime() - started < 9_000L) main.postDelayed({ tryOpen() }, 250) else runCatching { done.finish() }
                return
            }
            if (YouTubeAutoStart.openedThisBoot(context)) { runCatching { done.finish() }; return }
            YouTubeAutoStart.markOpened(context)
            runCatching { (app as? com.alyoushw.watchhub.WatchHubApp)?.startUnlocked() }
            if (wait <= 0) {
                YouTubeAutoStart.open(app, auto = true)
                runCatching { done.finish() }
                return
            }
            // Waiting: the app stays running for it (right after start-up there is plenty of room).
            main.postDelayed({ runCatching { done.finish() } }, minOf(wait, 9_000L))
            main.postDelayed({ YouTubeAutoStart.open(app, auto = true) }, wait)
        }
        tryOpen()
    }
}
