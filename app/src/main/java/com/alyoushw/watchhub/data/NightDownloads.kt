package com.alyoushw.watchhub.data

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.alyoushw.watchhub.WatchHubApp
import java.io.File
import java.util.Calendar
import java.util.concurrent.TimeUnit

/**
 * «التحميل التلقائي بالليل» (off by default): at night, on Wi-Fi only, the next two episodes of
 * each IPTV series watched in the last month join the downloads, while the downloads stay under
 * the space chosen. The downloads queue itself takes them one at a time.
 */
class NightDownloadsWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        try {
            val ctx = applicationContext
            val p = prefs(ctx)
            if (!p.getBoolean(KEY_ON, false)) return Result.success()
            val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
            if (!inNightWindow(hour, p.getInt(KEY_START, 1), WINDOW_HOURS)) return Result.success()
            val container = (ctx as? WatchHubApp)?.container ?: return Result.success()
            val capBytes = p.getInt(KEY_CAP_GB, 10).toLong() shl 30
            val dir = ctx.getExternalFilesDir(android.os.Environment.DIRECTORY_MOVIES) ?: ctx.filesDir
            var used = dirSize(dir)
            if (used >= capBytes) return Result.success()
            val since = System.currentTimeMillis() - 30L * 86_400_000
            val watched = container.history.entries.value.filter { it.kind == WatchEntry.EPISODE && it.seriesId != null && it.accountId != null && it.updatedAt > since }
            val bySeries = watched.groupBy { it.accountId + "|" + it.seriesId }.entries.sortedByDescending { e -> e.value.maxOf { it.updatedAt } }.take(8)
            val add = mutableListOf<Pair<WatchEntry, String>>()
            for ((_, list) in bySeries) {
                val first = list.first()
                val account = container.settings.xtreamAccount(first.accountId) ?: continue
                val series = try { container.xtream.series(first.seriesId ?: continue, account) }
                    catch (c: kotlinx.coroutines.CancellationException) { throw c } catch (_: Exception) { continue }
                val seen = list.map { it.itemId }.toSet()
                val next = nextEpisodes(series.episodes.map { EpRef(it.id, it.season, it.number) }, seen, 2)
                for (ref in next) {
                    val ep = series.episodes.firstOrNull { it.id == ref.id } ?: continue
                    val entry = WatchEntry.episode(account, first.seriesId ?: continue, series.name.ifBlank { first.title }, series.cover, ep)
                    if (container.downloads.has(entry.key)) continue
                    // An episode is about half a gigabyte: stop adding before the space chosen is reached.
                    if (used + EST_EPISODE_BYTES > capBytes) break
                    used += EST_EPISODE_BYTES
                    container.xtream.playUrls(ep, account).firstOrNull()?.let { add += entry to it }
                }
            }
            if (add.isNotEmpty()) container.downloads.startAll(add)
        } catch (c: kotlinx.coroutines.CancellationException) {
            throw c
        } catch (_: Exception) {
        }
        return Result.success()
    }

    companion object {
        const val KEY_ON = "on"
        const val KEY_START = "start"
        const val KEY_CAP_GB = "capGb"
        const val WINDOW_HOURS = 5
        private const val EST_EPISODE_BYTES = 600L shl 20

        fun prefs(context: Context) = context.getSharedPreferences("night_downloads", Context.MODE_PRIVATE)

        /** Hourly checks on Wi-Fi only (unmetered); it does nothing outside the chosen hours or when turned off. */
        fun schedule(context: Context) {
            val wm = WorkManager.getInstance(context)
            if (!prefs(context).getBoolean(KEY_ON, false)) { wm.cancelUniqueWork("night-downloads"); return }
            val request = PeriodicWorkRequestBuilder<NightDownloadsWorker>(1, TimeUnit.HOURS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.UNMETERED).setRequiresStorageNotLow(true).build())
                .build()
            wm.enqueueUniquePeriodicWork("night-downloads", ExistingPeriodicWorkPolicy.UPDATE, request)
        }

        private fun dirSize(dir: File): Long = dir.listFiles()?.sumOf { if (it.isFile) it.length() else 0L } ?: 0L
    }
}

internal data class EpRef(val id: String, val season: Int, val number: Int)

/** From [start] o'clock for [hours] hours (it may pass midnight). */
internal fun inNightWindow(hour: Int, start: Int, hours: Int): Boolean = ((hour - start + 24) % 24) < hours

/** The [count] episodes after the furthest one watched (in season / episode order) that were not watched. */
internal fun nextEpisodes(all: List<EpRef>, watchedIds: Set<String>, count: Int): List<EpRef> {
    val ordered = all.sortedWith(compareBy({ it.season }, { it.number }))
    val last = ordered.indexOfLast { it.id in watchedIds }
    if (last < 0) return emptyList()
    return ordered.drop(last + 1).filter { it.id !in watchedIds }.take(count)
}
