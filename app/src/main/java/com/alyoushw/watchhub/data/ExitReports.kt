package com.alyoushw.watchhub.data

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build

/** Android 11+: the times the system closed the app (froze, out of memory, internal error) since the last read under [seenKey]. */
object ExitReports {
    class Exit(val kind: String, val text: String, val at: Long)

    fun read(context: Context, seenKey: String): List<Exit> {
        if (Build.VERSION.SDK_INT < 30) return emptyList()
        return try {
            val prefs = context.getSharedPreferences("exits", Context.MODE_PRIVATE)
            val seen = prefs.getLong(seenKey, 0L)
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return emptyList()
            val all = am.getHistoricalProcessExitReasons(context.packageName, 0, 10).filter { it.timestamp > seen }
            all.maxOfOrNull { it.timestamp }?.let { prefs.edit().putLong(seenKey, it).apply() }
            val device = "${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE}"
            all.mapNotNull { e ->
                val kind = when (e.reason) {
                    ApplicationExitInfo.REASON_ANR -> CrashInfo.ANR
                    ApplicationExitInfo.REASON_CRASH_NATIVE -> CrashInfo.NATIVE
                    ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> CrashInfo.HEAVY
                    // Closed for memory only counts while it was on screen; in the background that's normal.
                    ApplicationExitInfo.REASON_LOW_MEMORY ->
                        if (e.importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_VISIBLE) CrashInfo.MEMORY else null
                    else -> null
                } ?: return@mapNotNull null
                // A freeze: where the app was stuck, from the system's dump of the main thread.
                val stuck = if (kind == CrashInfo.ANR) try {
                    e.traceInputStream?.use { it.readBytes().take(400_000).toByteArray().toString(Charsets.UTF_8) }?.let(CrashInfo::mainThread).orEmpty()
                } catch (_: Exception) { "" } else ""
                Exit(kind, "$device\n${e.description.orEmpty()}\nذاكرة التطبيق ${e.pss / 1024} MB (RSS ${e.rss / 1024} MB)" + if (stuck.isNotEmpty()) "\n$stuck" else "", e.timestamp)
            }
        } catch (_: Exception) { emptyList() }
    }
}
