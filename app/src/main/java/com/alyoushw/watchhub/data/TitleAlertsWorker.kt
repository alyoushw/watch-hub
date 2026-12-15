package com.alyoushw.watchhub.data

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.alyoushw.watchhub.MainActivity
import com.alyoushw.watchhub.R
import com.alyoushw.watchhub.WatchHubApp
import java.util.concurrent.TimeUnit

/**
 * The bells' check while the app is not used: every 12 hours (when Android lets it run and there is internet), only
 * while at least one bell is on. Each account's films/series list is downloaded again only if the saved one is old
 * (the same refresh the app does while used), so a new item is found by comparing lists, not by searching each title.
 * A switched-off TV runs nothing: the check happens the next time Android runs it.
 */
class TitleAlertsWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val container = (applicationContext as? WatchHubApp)?.container ?: return Result.success()
        val alerts = container.titleAlerts.all()
        if (alerts.isEmpty()) return Result.success()
        val accounts = container.settings.xtreamAccounts.value.filter { it.isComplete }
        val kinds = buildList {
            if (alerts.any { !it.series }) add(XtreamKind.MOVIE)
            if (alerts.any { it.series }) add(XtreamKind.SERIES)
        }
        for (acc in accounts) for (kind in kinds) {
            try { kotlinx.coroutines.withContext(XtreamBackground.Work) { container.xtream.refreshList(kind, acc, 10 * 3600_000L) } }
            catch (c: kotlinx.coroutines.CancellationException) { throw c } catch (_: Exception) { /* not checked: nothing told */ }
        }
        // New episodes of the series a bell follows (one small request per followed series).
        for ((alert, where) in container.titleAlerts.followedSeries().distinctBy { it.second }.take(30)) {
            val acc = accounts.firstOrNull { it.id == where.first } ?: continue
            try {
                val s = container.xtream.seriesNow(where.second, acc)
                container.titleAlerts.onEpisodes(alert.type, alert.tmdbId, acc.label, "${acc.id}|${where.second}", s.episodes)
                    ?.let { notify(applicationContext, it) }
            } catch (c: kotlinx.coroutines.CancellationException) { throw c } catch (_: Exception) {}
        }
        return Result.success()
    }

    companion object {
        private const val WORK = "title-alerts"
        private const val CHANNEL = "title_alerts"

        /** Runs the check only while a bell is on. */
        fun sync(context: Context, any: Boolean) {
            runCatching {
                val wm = WorkManager.getInstance(context)
                if (!any) { wm.cancelUniqueWork(WORK); return }
                val request = PeriodicWorkRequestBuilder<TitleAlertsWorker>(12, TimeUnit.HOURS)
                    .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                    .build()
                wm.enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.KEEP, request)
            }
        }

        /** The notice: the title, what changed and where; a tap opens the title's page. */
        fun notify(context: Context, notice: TitleAlerts.Notice) {
            if (Build.VERSION.SDK_INT >= 33 &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
            runCatching {
                val nm = context.getSystemService(NotificationManager::class.java) ?: return
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    nm.createNotificationChannel(NotificationChannel(CHANNEL, "تنبيهات الأفلام والمسلسلات", NotificationManager.IMPORTANCE_DEFAULT))
                }
                val a = notice.alert
                val open = PendingIntent.getActivity(
                    context, a.key.hashCode(),
                    Intent(Intent.ACTION_VIEW, Uri.parse("watchhub://detail/${a.type}/${a.tmdbId}"), context, MainActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                )
                val n = NotificationCompat.Builder(context, CHANNEL)
                    .setSmallIcon(R.drawable.ic_notification)
                    .setContentTitle(a.title)
                    .setContentText(notice.text)
                    .setStyle(NotificationCompat.BigTextStyle().bigText(notice.text))
                    .setContentIntent(open)
                    .setAutoCancel(true)
                    .build()
                nm.notify(20_000 + (a.key.hashCode() and 0xFFFF), n)
            }
        }
    }
}
