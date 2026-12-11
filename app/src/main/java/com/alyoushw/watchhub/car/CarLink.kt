package com.alyoushw.watchhub.car

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.Surface
import android.widget.Toast
import androidx.compose.runtime.mutableStateOf
import com.alyoushw.watchhub.R

/** What the phone hands to the car screen: a shared link, and the phone's own screen. */
object CarLink {
    /** A link shared from the phone, waiting for the car screen to open it. */
    val shared = mutableStateOf<String?>(null)
    /** The car screen is showing Watch Hub's interface. */
    @Volatile var carOn = false
    /** Brings Watch Hub to the front of the car screen (set while the car app runs). */
    var wake: (() -> Unit)? = null

    fun send(context: Context, text: String?) {
        val url = firstUrl(text)
        if (url == null) { toast(context, "ما لقيت رابط في اللي شاركته"); return }
        shared.value = url
        if (carOn) { runCatching { wake?.invoke() }; toast(context, "انفتح في شاشة السيارة") }
        else toast(context, "السيارة مو متصلة الحين. أول ما تفتح Watch Hub في السيارة بيشتغل")
    }

    private fun toast(context: Context, text: String) = runCatching { Toast.makeText(context, text, Toast.LENGTH_LONG).show() }
}

/** The first web link in shared text (apps often share «title + link»). */
internal fun firstUrl(text: String?): String? {
    if (text.isNullOrBlank()) return null
    val m = Regex("""https?://[^\s<>"']+""").find(text) ?: return null
    return m.value.trimEnd('.', ',', ')', '،')
}

/** A YouTube video id and start second from any YouTube link (watch, youtu.be, shorts, live, embed), or null. */
internal fun youTubeVideo(url: String): Pair<String, Int>? {
    val u = try { android.net.Uri.parse(url) } catch (_: Exception) { return null }
    return youTubeVideo(u.host.orEmpty(), u.path.orEmpty(), u.getQueryParameter("v"), u.getQueryParameter("t") ?: u.getQueryParameter("start"))
}

internal fun youTubeVideo(host: String, path: String, v: String?, t: String?): Pair<String, Int>? {
    val h = host.lowercase().removePrefix("www.").removePrefix("m.").removePrefix("music.")
    val segs = path.split('/').filter { it.isNotEmpty() }
    val id = when {
        h == "youtu.be" -> segs.firstOrNull()
        h == "youtube.com" || h == "youtube-nocookie.com" -> when {
            !v.isNullOrBlank() -> v
            segs.size >= 2 && segs[0] in setOf("shorts", "live", "embed", "v") -> segs[1]
            else -> null
        }
        else -> null
    } ?: return null
    if (!Regex("[A-Za-z0-9_-]{6,20}").matches(id)) return null
    return id to startSeconds(t)
}

/** «90», «90s», «1m30s», «1h2m3s» → seconds. */
internal fun startSeconds(t: String?): Int {
    if (t.isNullOrBlank()) return 0
    t.toIntOrNull()?.let { return it.coerceAtLeast(0) }
    var total = 0; var any = false
    for (m in Regex("""(\d+)([hms])""").findAll(t.lowercase())) {
        val n = m.groupValues[1].toIntOrNull() ?: continue
        total += when (m.groupValues[2]) { "h" -> n * 3600; "m" -> n * 60; else -> n }; any = true
    }
    return if (any) total else 0
}

/** The address to open in the car's YouTube page for its current look (0 regular, 1 TV, 2 phone). */
internal fun carWebUrl(url: String, look: Int): String {
    val (id, t) = youTubeVideo(url) ?: return url
    val start = if (t > 0) "&t=${t}s" else ""
    return when (look) {
        1 -> "https://www.youtube.com/tv#/watch?v=$id" + (if (t > 0) "&t=$t" else "")
        0 -> "https://www.youtube.com/watch?v=$id$start"
        else -> "https://m.youtube.com/watch?v=$id$start"
    }
}

/** «Share → شغّل في السيارة» on the phone: the link opens on the car screen. */
class CarShareActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val text = intent?.getStringExtra(Intent.EXTRA_TEXT) ?: intent?.dataString
        CarLink.send(this, text)
        finish()
    }
}

/** The phone's screen on the car screen (Android asks the user's consent on the phone each time). */
object CarMirror {
    val projection = mutableStateOf<MediaProjection?>(null)
    private var display: VirtualDisplay? = null
    private var current: Surface? = null
    private const val CHANNEL = "car_mirror"
    private const val ASK_ID = 7301

    /** Asks the phone for its screen: opens the consent screen, and leaves a notification in case the phone holds it back. */
    fun ask(context: Context) {
        val app = context.applicationContext
        val open = Intent(app, CarMirrorActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { app.startActivity(open) }
        runCatching {
            channel(app)
            val pi = PendingIntent.getActivity(app, 1, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            val n = builder(app).setContentTitle("اعرض شاشة الجوال في السيارة").setContentText("اضغط هنا ووافق")
                .setContentIntent(pi).setAutoCancel(true).build()
            app.getSystemService(NotificationManager::class.java)?.notify(ASK_ID, n)
        }
    }

    internal fun channel(context: Context) {
        if (Build.VERSION.SDK_INT >= 26) context.getSystemService(NotificationManager::class.java)
            ?.createNotificationChannel(NotificationChannel(CHANNEL, "شاشة الجوال في السيارة", NotificationManager.IMPORTANCE_LOW))
    }

    @Suppress("DEPRECATION")
    internal fun builder(context: Context): Notification.Builder =
        (if (Build.VERSION.SDK_INT >= 26) Notification.Builder(context, CHANNEL) else Notification.Builder(context))
            .setSmallIcon(R.drawable.ic_car_tv)

    internal fun clearAsk(context: Context) { runCatching { context.getSystemService(NotificationManager::class.java)?.cancel(ASK_ID) } }

    /** Shows the phone's screen on [surface] (sized w×h); the same mirror is kept and moved between surfaces. */
    fun show(surface: Surface, w: Int, h: Int, dpi: Int) {
        val p = projection.value ?: return
        if (w <= 0 || h <= 0) return
        try {
            val d = display
            if (d == null) {
                display = p.createVirtualDisplay("WatchHubMirror", w, h, dpi, DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, surface, null, null)
                current = surface
            } else {
                d.surface = null
                d.resize(w, h, dpi)
                d.surface = surface
                current = surface
            }
        } catch (e: Exception) {
            stop(null)
        }
    }

    /** [surface] is going away: stop drawing into it (unless the mirror already moved to another one). */
    fun hide(surface: Surface) { if (current === surface) { runCatching { display?.surface = null }; current = null } }

    fun stop(context: Context?) {
        runCatching { display?.release() }
        display = null; current = null
        val p = projection.value
        projection.value = null
        runCatching { p?.stop() }
        context?.let { runCatching { it.stopService(Intent(it, CarMirrorService::class.java)) } }
    }

    internal fun started(p: MediaProjection) {
        runCatching { display?.release() }
        display = null; current = null
        projection.value?.let { old -> if (old !== p) runCatching { old.stop() } }
        projection.value = p
    }

    /** The phone stopped [p]; true when it was the one being shown. */
    internal fun ended(p: MediaProjection): Boolean {
        if (projection.value !== p) return false
        runCatching { display?.release() }
        display = null; current = null
        projection.value = null
        return true
    }
}

/** Android's consent screen for showing the phone's screen; hands the answer to [CarMirrorService]. */
class CarMirrorActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CarMirror.clearAsk(this)
        if (savedInstanceState != null) return
        val mpm = getSystemService(MediaProjectionManager::class.java)
        if (mpm == null) { finish(); return }
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(mpm.createScreenCaptureIntent(), 1)
        } catch (e: Exception) { finish() }
    }

    @Deprecated("Activity result")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 1 && resultCode == RESULT_OK && data != null) {
            val svc = Intent(this, CarMirrorService::class.java).putExtra("code", resultCode).putExtra("data", data)
            try {
                if (Build.VERSION.SDK_INT >= 26) startForegroundService(svc) else startService(svc)
                Toast.makeText(this, "شاشة الجوال الحين في السيارة. خلّ الجوال مفتوح", Toast.LENGTH_LONG).show()
            } catch (e: Exception) {
                Toast.makeText(this, "ما قدرت أعرض الشاشة", Toast.LENGTH_LONG).show()
            }
        }
        finish()
    }
}

/** Holds the phone's screen for the car while it is shown (Android needs a service with a notification for that). */
class CarMirrorService : Service() {
    private val main = Handler(Looper.getMainLooper())

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == STOP) { CarMirror.stop(null); stopSelf(); return START_NOT_STICKY }
        CarMirror.channel(this)
        val stopIntent = PendingIntent.getService(this, 2, Intent(this, CarMirrorService::class.java).setAction(STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        @Suppress("DEPRECATION")
        val n = CarMirror.builder(this).setContentTitle("شاشة الجوال معروضة في السيارة").setContentText("اضغط لإيقاف العرض")
            .setContentIntent(stopIntent).setOngoing(true).build()
        try {
            if (Build.VERSION.SDK_INT >= 29) startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
            else startForeground(ID, n)
        } catch (e: Exception) { stopSelf(); return START_NOT_STICKY }
        val code = intent?.getIntExtra("code", 0) ?: 0
        @Suppress("DEPRECATION")
        val data = intent?.getParcelableExtra<Intent>("data")
        val mpm = getSystemService(MediaProjectionManager::class.java)
        val p = try { if (data != null && mpm != null) mpm.getMediaProjection(code, data) else null } catch (e: Exception) { null }
        if (p == null) { stopSelf(); return START_NOT_STICKY }
        p.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() { CarMirror.ended(p); if (CarMirror.projection.value == null) stopSelf() }
        }, main)
        CarMirror.started(p)
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        CarMirror.projection.value?.let { CarMirror.ended(it); runCatching { it.stop() } }
        super.onDestroy()
    }

    private companion object {
        const val ID = 7302
        const val STOP = "stop"
    }
}

/**
 * Typing a search for the car screen in two ways at once: the car's own keyboard, and the phone's keyboard from a
 * notification with a reply box (like answering a message). Whichever sends first is searched.
 */
object CarSearch {
    private const val CHANNEL = "car_search"
    private const val ID = 7311
    internal const val KEY = "q"
    private val main = Handler(Looper.getMainLooper())
    /** Where the text goes while a search is open on the car screen. */
    @Volatile private var target: ((String) -> Unit)? = null

    fun open(context: Context, hint: String, onText: (String) -> Unit) {
        target = onText
        val app = context.applicationContext
        try {
            val nm = app.getSystemService(NotificationManager::class.java) ?: return
            if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel(CHANNEL, "بحث السيارة", NotificationManager.IMPORTANCE_HIGH))
            val input = android.app.RemoteInput.Builder(KEY).setLabel(hint).build()
            // A reply box needs a changeable intent from Android 12 on.
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
            val pi = PendingIntent.getBroadcast(app, 11, Intent(app, CarSearchReceiver::class.java), flags)
            val icon = android.graphics.drawable.Icon.createWithResource(app, R.drawable.ic_car_search)
            val action = Notification.Action.Builder(icon, "اكتب البحث", pi).addRemoteInput(input).build()
            @Suppress("DEPRECATION")
            val n = (if (Build.VERSION.SDK_INT >= 26) Notification.Builder(app, CHANNEL) else Notification.Builder(app).setPriority(Notification.PRIORITY_HIGH))
                .setSmallIcon(R.drawable.ic_car_search).setContentTitle("بحث السيارة").setContentText("اكتب هنا بكيبورد الجوال: $hint")
                .addAction(action).setAutoCancel(true).setOnlyAlertOnce(true)
                .apply { if (Build.VERSION.SDK_INT >= 26) setTimeoutAfter(10 * 60_000L) }
                .build()
            nm.notify(ID, n)
        } catch (_: Exception) {}
    }

    /** The search was sent (from the car's keyboard or the phone's): the notification goes. */
    fun close(context: Context) {
        target = null
        runCatching { context.applicationContext.getSystemService(NotificationManager::class.java)?.cancel(ID) }
    }

    /** Text typed on the phone. */
    internal fun fromPhone(context: Context, text: String) {
        val t = target
        close(context)
        val q = text.trim()
        if (q.isNotEmpty() && t != null) main.post { t(q) }
    }
}

/** The reply typed in the «بحث السيارة» notification. */
class CarSearchReceiver : android.content.BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val text = android.app.RemoteInput.getResultsFromIntent(intent)?.getCharSequence(CarSearch.KEY)?.toString().orEmpty()
        CarSearch.fromPhone(context, text)
    }
}
