package com.alyoushw.watchhub.car

import android.app.Presentation
import android.graphics.Color
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.annotation.OptIn
import androidx.car.app.AppManager
import androidx.car.app.CarContext
import androidx.car.app.SurfaceCallback
import androidx.car.app.SurfaceContainer
import androidx.car.app.model.Action
import androidx.car.app.model.ActionStrip
import androidx.car.app.model.CarIcon
import androidx.car.app.model.Template
import androidx.car.app.navigation.model.MessageInfo
import androidx.car.app.navigation.model.NavigationTemplate
import androidx.core.graphics.drawable.IconCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.alyoushw.watchhub.R
import com.alyoushw.watchhub.data.Net
import com.alyoushw.watchhub.data.WatchEntry
import com.alyoushw.watchhub.data.playerRenderers

/**
 * The car's full-screen player. Android Auto lets an app draw on the whole screen only through a navigation
 * template's surface; the video goes there through a private display, with the buttons (back 10 s, play / pause,
 * forward 10 s, more) in the template's action strip.
 */
@OptIn(UnstableApi::class)
class CarPlayerScreen(context: CarContext, private val items: List<CarItem>, start: Int) : CarScreen(context) {
    private var index = start.coerceIn(0, (items.size - 1).coerceAtLeast(0))
    private var urlIndex = 0
    private var message: String? = null
    private var showTitleUntil = 0L
    private val main = Handler(Looper.getMainLooper())

    private val player: ExoPlayer = ExoPlayer.Builder(carContext, playerRenderers(carContext))
        .setMediaSourceFactory(DefaultMediaSourceFactory(DefaultDataSource.Factory(carContext, OkHttpDataSource.Factory(Net.streams))))
        .setSeekBackIncrementMs(10_000)
        .setSeekForwardIncrementMs(10_000)
        .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
        .build()

    private var display: VirtualDisplay? = null
    private var presentation: Presentation? = null
    private var playerView: PlayerView? = null
    private var directSurface = false
    /** Fill the car screen (cutting the edges) instead of showing the whole picture. */
    private var zoom = false

    private val current get() = items.getOrNull(index)

    private val saver = object : Runnable {
        override fun run() { save(); main.postDelayed(this, 15_000) }
    }

    private val surfaceCallback = object : SurfaceCallback {
        override fun onSurfaceAvailable(container: SurfaceContainer) { attach(container) }
        override fun onSurfaceDestroyed(container: SurfaceContainer) { detach() }
    }

    init {
        // Arabic sound and subtitles first when a file has them, like the app's player.
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setPreferredAudioLanguages("ar").setPreferredTextLanguages("ar").build()
        player.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_READY) message = null
                invalidate()
                if (state == Player.STATE_ENDED && current?.entry?.isLive != true) { save(); if (index < items.lastIndex) open(index + 1) }
            }
            override fun onIsPlayingChanged(isPlaying: Boolean) { if (!isPlaying) save(); invalidate() }
            override fun onPlayerError(error: PlaybackException) {
                val urls = current?.urls.orEmpty()
                if (urlIndex + 1 < urls.size) { urlIndex++; play(resume = false) }
                else { message = "تعذّر التشغيل، جرّب بعد شوي"; invalidate() }
            }
        })
        carContext.getCarService(AppManager::class.java).setSurfaceCallback(surfaceCallback)
        open(index)
        main.postDelayed(saver, 15_000)
    }

    private fun open(i: Int) {
        if (i !in items.indices) return
        if (i != index) save()
        index = i
        urlIndex = 0
        message = null
        showTitleUntil = System.currentTimeMillis() + 5_000
        main.postDelayed({ invalidate() }, 5_100)
        play(resume = true)
        invalidate()
    }

    private fun play(resume: Boolean) {
        val item = current ?: return
        val url = item.urls.getOrNull(urlIndex)
        if (url == null) { message = "ما فيه رابط لهذا"; invalidate(); return }
        val e = item.entry
        val saved = container.history.get(e.key)
        val from = if (resume && !e.isLive && saved != null && !saved.finished && saved.positionMs > 10_000) saved.positionMs else 0L
        player.setMediaItem(MediaItem.fromUri(url), from)
        player.prepare()
        player.playWhenReady = true
    }

    private fun save() {
        val e = current?.entry ?: return
        if (e.isLive) { container.history.save(e); return }
        val dur = player.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: return
        container.history.save(e.copy(positionMs = player.currentPosition.coerceAtLeast(0), durationMs = dur))
    }

    /** Shows the video on the car's surface: through a private display (the usual way), or straight onto it. */
    private var dead = false

    private fun attach(c: SurfaceContainer) {
        if (dead) return
        detach()
        val surface = c.surface ?: return
        try {
            val dm = carContext.getSystemService(DisplayManager::class.java) ?: throw IllegalStateException("no display manager")
            val vd = dm.createVirtualDisplay("WatchHubCar", c.width, c.height, c.dpi, surface,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY)
            val pres = Presentation(carContext, vd.display, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
            val view = PlayerView(pres.context).apply {
                useController = false
                resizeMode = if (zoom) AspectRatioFrameLayout.RESIZE_MODE_ZOOM else AspectRatioFrameLayout.RESIZE_MODE_FIT
                setShutterBackgroundColor(Color.BLACK)
                setBackgroundColor(Color.BLACK)
                setKeepContentOnPlayerReset(true)
                player = this@CarPlayerScreen.player
            }
            pres.setContentView(FrameLayout(pres.context).apply {
                setBackgroundColor(Color.BLACK)
                addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            })
            // The whole car screen, edge to edge (the buttons float over the picture).
            pres.window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            pres.window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.BLACK))
            pres.show()
            display = vd; presentation = pres; playerView = view
        } catch (e: Exception) {
            // Some cars refuse a private display; draw straight onto the surface (the picture may stretch).
            runCatching { presentation?.dismiss() }; runCatching { display?.release() }
            display = null; presentation = null; playerView = null
            player.setVideoSurface(surface)
            directSurface = true
        }
    }

    private fun detach() {
        playerView?.player = null
        runCatching { presentation?.dismiss() }
        runCatching { display?.release() }
        if (directSurface) player.clearVideoSurface()
        display = null; presentation = null; playerView = null; directSurface = false
    }

    override fun released() {
        main.removeCallbacksAndMessages(null)
        save()
        // The surface goes back to the full-screen page under this one (it takes it again when it shows).
        dead = true
        detach()
        player.release()
    }

    private fun action(res: Int, onClick: () -> Unit) = Action.Builder().setIcon(icon(res)).setOnClickListener(onClick).build()

    override fun onGetTemplate(): Template {
        val e = current?.entry
        val live = e?.isLive == true
        val strip = ActionStrip.Builder()
        if (!live) strip.addAction(action(R.drawable.ic_car_replay) { player.seekBack() })
        strip.addAction(action(if (player.playWhenReady) R.drawable.ic_car_pause else R.drawable.ic_car_play) {
            if (player.playbackState == Player.STATE_ENDED || player.playbackState == Player.STATE_IDLE) play(resume = false)
            else player.playWhenReady = !player.playWhenReady
            invalidate()
        })
        if (!live) strip.addAction(action(R.drawable.ic_car_forward) { player.seekForward() })
        strip.addAction(action(R.drawable.ic_car_more) {
            val hasNext = index < items.lastIndex
            val hasPrevious = index > 0
            screenManager.push(CarPlayerMenu(carContext, player, hasNext, hasPrevious, live, zoom,
                onNext = { open(index + 1) }, onPrevious = { open(index - 1) },
                onZoom = { zoom = !zoom; playerView?.resizeMode = if (zoom) AspectRatioFrameLayout.RESIZE_MODE_ZOOM else AspectRatioFrameLayout.RESIZE_MODE_FIT },
                onClose = { screenManager.pop() }))
        })
        val b = NavigationTemplate.Builder().setActionStrip(strip.build())
        val showInfo = message != null || !player.playWhenReady || System.currentTimeMillis() < showTitleUntil ||
            player.playbackState == Player.STATE_BUFFERING
        if (showInfo && e != null) {
            val info = MessageInfo.Builder(e.title.ifBlank { " " })
            val text = message ?: when {
                player.playbackState == Player.STATE_BUFFERING || player.playbackState == Player.STATE_IDLE -> "يتحمّل…"
                !player.playWhenReady -> "موقوف"
                else -> e.subtitle
            }
            if (!text.isNullOrBlank()) info.setText(text)
            b.setNavigationInfo(info.build())
        }
        return b.build()
    }
}

