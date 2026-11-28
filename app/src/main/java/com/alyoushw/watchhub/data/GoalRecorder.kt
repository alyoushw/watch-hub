package com.alyoushw.watchhub.data

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.alyoushw.watchhub.MainActivity
import com.alyoushw.watchhub.R
import com.alyoushw.watchhub.WatchHubApp
import com.alyoushw.watchhub.ui.carrierStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

/** One saved goal clip. */
data class GoalClip(val file: File, val matchId: String, val label: String, val at: Long)

/**
 * Goal clips from your own subscription: while a match is on, this service reads its carrying channel into a short rolling
 * buffer (the last few minutes, on the phone), and when a goal appears in the match feed it cuts the clip around it and keeps it.
 * It holds the account's one connection while it runs, so nothing else can watch from that account meanwhile.
 */
class GoalRecorderService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    @Volatile private var call: Call? = null

    private class Chunk(val file: File, val start: Long, @Volatile var end: Long)
    private val chunks = ArrayList<Chunk>()
    @Volatile private var current: Chunk? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) { stopSelf(); return START_NOT_STICKY }
        val id = intent?.getStringExtra("id") ?: run { stopSelf(); return START_NOT_STICKY }
        if (active.value == id) return START_NOT_STICKY
        job?.cancel(); call?.cancel()
        val title = "${intent.getStringExtra("home")} × ${intent.getStringExtra("away")}"
        startAsForeground(title)
        active.value = id
        job = scope.launch { record(intent, id) }
        return START_NOT_STICKY
    }

    private fun startAsForeground(title: String) {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "تسجيل لقطات الأهداف", NotificationManager.IMPORTANCE_LOW))
        val stop = PendingIntent.getService(this, 1, Intent(this, GoalRecorderService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE)
        val open = PendingIntent.getActivity(this, 2, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val n: Notification = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification).setContentTitle("⏺ يسجّل لقطات الأهداف").setContentText(title)
            .setOngoing(true).setContentIntent(open).addAction(0, "إيقاف", stop).build()
        if (Build.VERSION.SDK_INT >= 29) startForeground(NOTIF, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC) else startForeground(NOTIF, n)
    }

    private suspend fun record(i: Intent, id: String) {
        val slug = i.getStringExtra("slug").orEmpty(); val homeId = i.getStringExtra("homeId").orEmpty()
        val home = i.getStringExtra("home").orEmpty(); val away = i.getStringExtra("away").orEmpty()
        val startMs = i.getLongExtra("startMs", System.currentTimeMillis())
        val container = (application as WatchHubApp).container
        var stream: Pair<XtreamItem, XtreamAccount>? = null
        for (c in i.getStringArrayListExtra("carriers").orEmpty()) { stream = runCatching { carrierStream(container, c) }.getOrNull(); if (stream != null) break }
        if (stream == null) { stopSelf(); return }
        val url = container.xtream.playUrls(stream.first, stream.second).last()
        val dir = File(cacheDir, "rec-$id").apply { deleteRecursively(); mkdirs() }
        val clipsDir = clipsDir(this)

        // The recorder: reads the stream into 20-second pieces and keeps only the last six minutes.
        val recorder = scope.launch {
            val client = OkHttpClient.Builder().readTimeout(30, TimeUnit.SECONDS).build()
            var seq = 0
            while (isActive) {
                try {
                    val c = client.newCall(Request.Builder().url(url).build()); call = c
                    c.execute().use { r ->
                        if (!r.isSuccessful) throw java.io.IOException("HTTP ${r.code}")
                        val src = r.body!!.byteStream(); val buf = ByteArray(64 * 1024)
                        var cur = Chunk(File(dir, "c${seq++}.ts"), System.currentTimeMillis(), 0).also { current = it }
                        var out = cur.file.outputStream()
                        while (isActive) {
                            val n = src.read(buf); if (n < 0) break
                            out.write(buf, 0, n)
                            val now = System.currentTimeMillis()
                            if (now - cur.start >= 20_000) {
                                out.close(); cur.end = now
                                synchronized(chunks) {
                                    chunks += cur
                                    while (chunks.isNotEmpty() && chunks.first().end < now - 6 * 60_000L) chunks.removeAt(0).file.delete()
                                }
                                cur = Chunk(File(dir, "c${seq++}.ts"), now, 0).also { current = it }
                                out = cur.file.outputStream()
                            }
                        }
                        runCatching { out.close() }
                    }
                } catch (e: CancellationException) { throw e } catch (_: Exception) { if (isActive) delay(5_000) }
            }
        }

        fun cut(from: Long, label: String) {
            val now = System.currentTimeMillis()
            val parts = synchronized(chunks) { chunks.filter { it.end >= from }.map { it.file } } + listOfNotNull(current?.takeIf { it.start >= from - 20_000 }?.file)
            if (parts.isEmpty()) return
            val out = File(clipsDir, "${id}_$now.ts")
            runCatching {
                out.outputStream().use { o -> parts.distinct().forEach { f -> if (f.exists()) f.inputStream().use { it.copyTo(o) } } }
                File(clipsDir, "${id}_$now.txt").writeText(label)
            }
        }

        // The watcher: asks the match feed every 30 seconds; a new goal cuts a clip from about two minutes before it was noticed.
        var known = -1
        try {
            while (scope.isActive && System.currentTimeMillis() < startMs + 3 * 3600_000L) {
                val d = runCatching { ScoresApi.details(slug, id, homeId, false) }.getOrNull()
                if (d != null) {
                    val goals = d.events.filter { it.kind.startsWith("هدف") || it.kind == "ركلة جزاء (هدف)" }
                    if (known < 0) known = goals.size
                    else if (goals.size > known) {
                        val noticed = System.currentTimeMillis()
                        goals.drop(known).forEach { g ->
                            val team = if (g.teamId == homeId) home else away
                            val label = "${g.minute} · ${g.player.ifBlank { "هدف" }} (${team})"
                            scope.launch { delay(25_000); cut(noticed - 110_000L, label) }
                        }
                        known = goals.size
                    }
                }
                delay(30_000)
            }
        } finally { recorder.cancel() }
        stopSelf()
    }

    override fun onDestroy() {
        job?.cancel(); call?.cancel(); scope.cancel()
        active.value = null
        runCatching { cacheDir.listFiles { f -> f.name.startsWith("rec-") }?.forEach { it.deleteRecursively() } }
        super.onDestroy()
    }

    companion object {
        const val ACTION_STOP = "com.alyoushw.watchhub.GOAL_REC_STOP"
        private const val CHANNEL = "goal_rec"
        private const val NOTIF = 9_911
        /** The match being recorded now, or null. */
        val active = MutableStateFlow<String?>(null)

        fun clipsDir(c: Context) = File(c.filesDir, "goal-clips").apply { mkdirs() }

        fun start(c: Context, m: LiveMatch, carriers: List<String>) {
            val i = Intent(c, GoalRecorderService::class.java).putExtra("id", m.id).putExtra("slug", m.leagueSlug).putExtra("homeId", m.homeId)
                .putExtra("home", m.home).putExtra("away", m.away).putExtra("startMs", m.startMs).putStringArrayListExtra("carriers", ArrayList(carriers))
            ContextCompat.startForegroundService(c, i)
        }

        fun stop(c: Context) { c.stopService(Intent(c, GoalRecorderService::class.java)) }

        fun clips(c: Context, matchId: String): List<GoalClip> =
            clipsDir(c).listFiles { f -> f.name.startsWith(matchId + "_") && f.name.endsWith(".ts") }.orEmpty().map { f ->
                GoalClip(f, matchId, File(f.parentFile, f.nameWithoutExtension + ".txt").takeIf { it.exists() }?.readText() ?: "هدف",
                    f.nameWithoutExtension.substringAfterLast('_').toLongOrNull() ?: f.lastModified())
            }.sortedBy { it.at }
    }
}
