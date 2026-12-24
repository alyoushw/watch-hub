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
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.alyoushw.watchhub.BuildConfig
import com.alyoushw.watchhub.MainActivity
import com.alyoushw.watchhub.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

/** A newer build on GitHub: its number and where its APK is. */
data class AppUpdate(val build: Int, val url: String, val notes: String?, val version: String? = null)

/**
 * Keeps the app up to date from its GitHub releases ("build-N"): finds a newer build than this
 * one ([BuildConfig.BUILD_NUMBER]), downloads its APK and hands it to Android's installer (the
 * user confirms there; the same signing key lets it install over this one and keep everything).
 */
class Updater(private val context: Context) {
    private val http = OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).build()
    private val json = Json { ignoreUnknownKeys = true }
    private val prefs = context.getSharedPreferences("updates", Context.MODE_PRIVATE)

    private val _available = MutableStateFlow<AppUpdate?>(null)

    /** A newer build, once found (the update card shows while this is set). */
    val available: StateFlow<AppUpdate?> = _available.asStateFlow()

    private val _progress = MutableStateFlow<Float?>(null)

    /** Download progress 0..1 while an update downloads, else null. */
    val progress: StateFlow<Float?> = _progress.asStateFlow()

    val currentBuild: Int get() = BuildConfig.BUILD_NUMBER

    /** The clean shown version of this install (1, 2, 3…), from the VERSION file at build time. */
    val currentVersion: String get() = BuildConfig.VERSION_NAME.substringBefore('-')

    private var lastCheck = 0L

    /** Looks again when the app comes to the front, at most once every 10 minutes. */
    suspend fun checkIfDue() {
        if (System.currentTimeMillis() - lastCheck < 10 * 60_000L) return
        check()
    }

    /**
     * Asks GitHub for the newest release; sets [available] when it is newer than this app.
     * [manual] (the Settings button) shows the card again even after "لاحقاً".
     */
    suspend fun check(manual: Boolean = false): AppUpdate? = withContext(Dispatchers.IO) {
        if (BuildConfig.IS_PREVIEW) return@withContext null
        if (manual) {
            prefs.edit().remove(KEY_DISMISSED).apply()
            _available.value = null
        }
        // «Watch Hub IPTV» has its own releases («iptv-N», never "latest"): it reads the list and takes the newest of its own.
        val lite = BuildConfig.IS_LITE
        val tag = if (lite) "iptv-" else "build-"
        val list = manual || lite
        val found = runCatching {
            http.newCall(
                // The automatic check reads only the "latest" release (a silent release is skipped, so nobody
                // gets a notice). The Settings button also sees silent releases: it takes the newest build-N.
                Request.Builder().url(if (list) RELEASES else LATEST).header("Accept", "application/vnd.github+json").build(),
            ).execute().use { res ->
                if (!res.isSuccessful) return@use null
                val text = res.body?.string().orEmpty()
                val o = if (list) {
                    json.parseToJsonElement(text).jsonArray.map { it.jsonObject }
                        .filter { it["draft"]?.jsonPrimitive?.let { p -> p.contentOrNull == "true" } != true &&
                            it["prerelease"]?.jsonPrimitive?.let { p -> p.contentOrNull == "true" } != true }
                        .filter { it["tag_name"]?.jsonPrimitive?.contentOrNull?.startsWith(tag) == true }
                        .maxByOrNull { it["tag_name"]?.jsonPrimitive?.contentOrNull?.removePrefix(tag)?.toIntOrNull() ?: 0 }
                        ?: return@use null
                } else json.parseToJsonElement(text).jsonObject
                val build = o["tag_name"]?.jsonPrimitive?.contentOrNull?.removePrefix(tag)?.toIntOrNull() ?: return@use null
                // Clean shown version from the release name, e.g. "Watch Hub v7" → "7".
                val version = o["name"]?.jsonPrimitive?.contentOrNull?.let { Regex("v\\s*(\\d+)").find(it)?.groupValues?.get(1) }
                val apk = o["assets"]?.jsonArray?.map { it.jsonObject }
                    ?.firstOrNull { it["name"]?.jsonPrimitive?.contentOrNull?.endsWith(".apk") == true }
                    ?.get("browser_download_url")?.jsonPrimitive?.contentOrNull ?: return@use null
                val notes = o["body"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                    ?: runCatching { // The release has no text: use the notes file committed with that build.
                        http.newCall(Request.Builder().url("$NOTES/$tag$build/docs/whats-new.md").build()).execute().use { r ->
                            r.body?.string()?.takeIf { r.isSuccessful && it.isNotBlank() }
                        }
                    }.getOrNull()
                AppUpdate(build, apk, notes, version)
            }
        }.getOrNull()
        if (found != null) lastCheck = System.currentTimeMillis()
        val newer = found?.takeIf { currentBuild > 0 && it.build > currentBuild }
        _available.value = newer
        newer
    }

    /** The newest official (published) build number, as the app's own version code counts it (100 + build), or null. */
    suspend fun latestOfficialCode(): Int? = withContext(Dispatchers.IO) {
        runCatching {
            http.newCall(Request.Builder().url(LATEST).header("Accept", "application/vnd.github+json").build()).execute().use { res ->
                if (!res.isSuccessful) return@use null
                json.parseToJsonElement(res.body?.string().orEmpty()).jsonObject["tag_name"]?.jsonPrimitive?.contentOrNull
                    ?.removePrefix("build-")?.toIntOrNull()?.let { 100 + it }
            }
        }.getOrNull()
    }

    /**
     * How many times the app was downloaded from GitHub for each shown version from [from] on (all builds of a version
     * together: the in-app update, the link and the owner's own silent builds), or null when GitHub did not answer.
     */
    suspend fun downloadsByVersion(from: Int): Map<Int, Int>? = withContext(Dispatchers.IO) {
        runCatching {
            val out = sortedMapOf<Int, Int>()
            for (page in 1..6) {
                val arr = http.newCall(
                    Request.Builder().url("https://api.github.com/repos/alyoushw/watch-hub/releases?per_page=100&page=$page")
                        .header("Accept", "application/vnd.github+json").build(),
                ).execute().use { res ->
                    if (!res.isSuccessful) throw IllegalStateException("HTTP ${res.code}")
                    json.parseToJsonElement(res.body?.string().orEmpty()).jsonArray
                }
                for (e in arr) {
                    val o = e.jsonObject
                    val name = o["name"]?.jsonPrimitive?.contentOrNull?.trim() ?: continue
                    val v = Regex("^Watch Hub v(\\d+)$").find(name)?.groupValues?.get(1)?.toIntOrNull() ?: continue
                    if (v < from) continue
                    val n = runCatching { o["assets"]?.jsonArray?.sumOf { it.jsonObject["download_count"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 0 } }.getOrNull() ?: 0
                    out[v] = (out[v] ?: 0) + n
                }
                if (arr.size < 100) break
            }
            out.toMap()
        }.getOrNull()
    }

    /** "لاحقاً": hides this build's card until a newer one comes. */
    fun dismiss(update: AppUpdate) {
        prefs.edit().putInt(KEY_DISMISSED, update.build).apply()
        _available.value = null
    }

    fun wasDismissed(update: AppUpdate) = prefs.getInt(KEY_DISMISSED, 0) >= update.build

    /** Android's "install unknown apps" switch for this app (needed once). */
    fun canInstall(): Boolean = Build.VERSION.SDK_INT < Build.VERSION_CODES.O || context.packageManager.canRequestPackageInstalls()

    fun openInstallPermission() {
        val intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }.onFailure {
            runCatching { context.startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        }
    }

    /** Downloads [update] (showing [progress]) and opens the installer. Throws with a message on failure. */
    suspend fun downloadAndInstall(update: AppUpdate) {
        val file = withContext(Dispatchers.IO) {
            val dir = File(context.cacheDir, "updates").apply { mkdirs() }
            dir.listFiles()?.forEach { it.delete() }
            val out = File(dir, "WatchHub-${update.build}.apk")
            _progress.value = 0f
            try {
                http.newCall(Request.Builder().url(update.url).build()).execute().use { res ->
                    if (!res.isSuccessful) throw IllegalStateException("ما قدرنا ننزّل التحديث (${res.code})")
                    val body = res.body ?: throw IllegalStateException("ما وصل الملف")
                    val total = body.contentLength()
                    body.byteStream().use { input ->
                        out.outputStream().use { output ->
                            val buf = ByteArray(64 * 1024)
                            var done = 0L
                            while (true) {
                                val n = input.read(buf)
                                if (n < 0) break
                                output.write(buf, 0, n)
                                done += n
                                if (total > 0) _progress.value = (done.toFloat() / total).coerceIn(0f, 1f)
                            }
                        }
                    }
                }
            } catch (e: java.io.IOException) {
                throw IllegalStateException("انقطع التنزيل، تأكد من الإنترنت")
            } finally {
                _progress.value = null
            }
            out
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.updates", file)
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }

    /** Checks every few hours in the background and posts a notification for a new build. */
    fun scheduleBackgroundChecks() {
        if (BuildConfig.IS_PREVIEW) return
        val request = PeriodicWorkRequestBuilder<UpdateWorker>(6, TimeUnit.HOURS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork("update-check", ExistingPeriodicWorkPolicy.KEEP, request)
    }

    /** The phone / TV notification "يوجد تحديث جديد" (once per build). */
    fun notify(update: AppUpdate) {
        if (prefs.getInt(KEY_NOTIFIED, 0) >= update.build) return
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val nm = context.getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "تحديثات التطبيق", NotificationManager.IMPORTANCE_DEFAULT))
        }
        val open = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("يوجد تحديث جديد لـ Watch Hub")
            .setContentText("النسخة ${update.version?.let { "v$it" } ?: update.build} جاهزة، افتح التطبيق واضغط «تحديث»")
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        runCatching { nm.notify(1, n) }
        prefs.edit().putInt(KEY_NOTIFIED, update.build).apply()
    }

    companion object {
        private const val NOTES = "https://raw.githubusercontent.com/alyoushw/watch-hub"
        private const val LATEST = "https://api.github.com/repos/alyoushw/watch-hub/releases/latest"
        private const val RELEASES = "https://api.github.com/repos/alyoushw/watch-hub/releases?per_page=15"
        private const val KEY_DISMISSED = "dismissed"
        private const val KEY_NOTIFIED = "notified"
        private const val CHANNEL = "updates"
    }
}

class UpdateWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val updater = Updater(applicationContext)
        updater.check()?.let(updater::notify)
        return Result.success()
    }
}
