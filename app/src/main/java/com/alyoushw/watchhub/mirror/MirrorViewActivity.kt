package com.alyoushw.watchhub.mirror

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaCodec
import android.media.MediaFormat
import android.os.Build
import android.os.Bundle
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.alyoushw.watchhub.ui.Gold
import com.alyoushw.watchhub.ui.WatchHubTheme
import com.alyoushw.watchhub.ui.focusFrame
import kotlinx.coroutines.delay
import java.io.EOFException
import java.nio.ByteBuffer
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit

/** The TV / car screen showing a phone's screen: the picture in its own shape, a bar with the phone's name and «إيقاف». */
class MirrorViewActivity : ComponentActivity() {
    private var session: MirrorReceiver.Session? = null
    @Volatile private var surface: Surface? = null
    @Volatile private var closed = false
    private var reader: Thread? = null
    private val shape = mutableStateOf(9 to 16)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val s = MirrorReceiver.take()
        if (s == null) { finish(); return }
        session = s
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContent {
            WatchHubTheme(forceDark = true) {
                MirrorPage(s.sender)
            }
        }
    }

    @androidx.compose.runtime.Composable
    private fun MirrorPage(sender: String) {
        var bar by remember { mutableStateOf(true) }
        var poke by remember { mutableStateOf(0) }
        val stopFocus = remember { FocusRequester() }
        LaunchedEffect(poke) { bar = true; delay(4_000); bar = false }
        LaunchedEffect(Unit) { runCatching { stopFocus.requestFocus() } }
        BackHandler { finish() }
        val (w, h) = shape.value
        Box(
            Modifier.fillMaxSize().background(Color.Black)
                // Any key while the bar is hidden only shows it (so a stray press never stops the show).
                .onPreviewKeyEvent { e ->
                    if (e.type == KeyEventType.KeyDown && !bar && e.key != Key.Back) { poke++; true } else { if (e.type == KeyEventType.KeyDown) poke++; false }
                }
                .pointerInput(Unit) { detectTapGestures { poke++ } },
            contentAlignment = Alignment.Center,
        ) {
            AndroidView(
                factory = { ctx ->
                    SurfaceView(ctx).apply {
                        holder.addCallback(object : SurfaceHolder.Callback {
                            override fun surfaceCreated(holder: SurfaceHolder) { surface = holder.surface; startReading() }
                            override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {}
                            override fun surfaceDestroyed(holder: SurfaceHolder) { finish() }
                        })
                    }
                },
                modifier = Modifier.aspectRatio(w.toFloat() / h.coerceAtLeast(1), matchHeightConstraintsFirst = w < h),
            )
            AnimatedVisibility(bar, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.TopCenter)) {
                Row(
                    Modifier.fillMaxWidth().padding(14.dp).clip(RoundedCornerShape(24.dp)).background(Color(0xCC000000))
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(Modifier.size(9.dp).clip(CircleShape).background(Color(0xFFE0453A)))
                    Text("$sender يعرض شاشته", color = Color.White, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f))
                    Text(
                        "إيقاف", color = Gold, fontWeight = FontWeight.Bold, fontSize = 15.sp,
                        modifier = Modifier.focusRequester(stopFocus).focusFrame().clip(RoundedCornerShape(50))
                            .clickable { finish() }.padding(horizontal = 16.dp, vertical = 6.dp),
                    )
                }
            }
        }
    }

    private fun startReading() {
        if (reader != null) return
        val s = session ?: return
        reader = Thread({ read(s) }, "mirror-read").apply { isDaemon = true; start() }
    }

    private class Decoder(val codec: MediaCodec) {
        @Volatile var alive = true
        val thread = Thread({
            val info = MediaCodec.BufferInfo()
            while (alive) {
                val i = try { codec.dequeueOutputBuffer(info, 20_000) } catch (_: Exception) { break }
                if (i >= 0) runCatching { codec.releaseOutputBuffer(i, true) }
            }
        }, "mirror-dec").apply { isDaemon = true; start() }

        fun release() {
            alive = false
            runCatching { thread.join(300) }
            runCatching { codec.stop() }
            runCatching { codec.release() }
        }
    }

    private fun read(s: MirrorReceiver.Session) {
        var decoder: Decoder? = null
        val sound = ArrayBlockingQueue<ByteArray>(16)
        var player: Thread? = null
        val input = s.input
        var message = "انتهى العرض"
        try {
            while (!closed) {
                val type = input.readByte().toInt()
                val len = input.readInt()
                val pts = input.readLong()
                if (len < 0 || len > Wire.MAX_PACKET) break
                when (type) {
                    Wire.VIDEO_CONFIG -> {
                        val w = input.readInt()
                        val h = input.readInt()
                        val csd = ByteArray((len - 8).coerceAtLeast(0)).also { input.readFully(it) }
                        if (w !in 16..4096 || h !in 16..4096) continue
                        decoder?.release()
                        decoder = null
                        val target = surface ?: break
                        val f = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, w, h)
                        val (sps, pps) = splitConfig(csd)
                        f.setByteBuffer("csd-0", ByteBuffer.wrap(sps))
                        if (pps != null) f.setByteBuffer("csd-1", ByteBuffer.wrap(pps))
                        if (Build.VERSION.SDK_INT >= 30) f.setInteger(MediaFormat.KEY_LOW_LATENCY, 1)
                        val codec = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
                        try {
                            codec.configure(f, target, null, 0)
                            codec.start()
                        } catch (e: Exception) {
                            runCatching { codec.release() }
                            throw e
                        }
                        decoder = Decoder(codec)
                        runOnUiThread { shape.value = w to h }
                    }
                    Wire.VIDEO -> {
                        val data = ByteArray(len).also { input.readFully(it) }
                        val d = decoder ?: continue
                        val i = d.codec.dequeueInputBuffer(40_000)
                        if (i >= 0) {
                            val buf = d.codec.getInputBuffer(i)
                            if (buf != null && buf.capacity() >= len) {
                                buf.clear(); buf.put(data)
                                d.codec.queueInputBuffer(i, 0, len, pts, 0)
                            } else {
                                d.codec.queueInputBuffer(i, 0, 0, pts, 0)
                            }
                        }
                    }
                    Wire.AUDIO -> {
                        val data = ByteArray(len).also { input.readFully(it) }
                        if (player == null) player = Thread({ play(sound) }, "mirror-sound").apply { isDaemon = true; start() }
                        // Keep the sound close to the picture: drop the oldest piece rather than fall behind.
                        if (!sound.offer(data)) { sound.poll(); sound.offer(data) }
                    }
                    Wire.BYE -> break
                    else -> input.skipBytes(len)
                }
            }
        } catch (_: EOFException) {
        } catch (_: java.net.SocketTimeoutException) {
            message = "انقطع العرض"
        } catch (_: Exception) {
            if (!closed) message = "انقطع العرض"
        } finally {
            closed = true
            decoder?.release()
            player?.interrupt()
            runCatching { s.socket.close() }
            runOnUiThread {
                if (!isFinishing) { Toast.makeText(this, message, Toast.LENGTH_SHORT).show(); finish() }
            }
        }
    }

    private fun play(queue: ArrayBlockingQueue<ByteArray>) {
        var track: AudioTrack? = null
        try {
            val min = AudioTrack.getMinBufferSize(Wire.RATE, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT)
            track = AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build())
                .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(Wire.RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build())
                .setBufferSizeInBytes(maxOf(min, 3840 * 4))
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
            track.play()
            while (!closed) {
                val piece = queue.poll(500, TimeUnit.MILLISECONDS) ?: continue
                track.write(piece, 0, piece.size)
            }
        } catch (_: InterruptedException) {
        } catch (_: Exception) {
        } finally {
            runCatching { track?.stop() }
            runCatching { track?.release() }
        }
    }

    override fun onStop() {
        super.onStop()
        // The TV went to its home screen or another app: the show ends (the phone is told by the closed connection).
        if (!isChangingConfigurations) finish()
    }

    override fun onDestroy() {
        closed = true
        session?.let { runCatching { it.socket.close() } }
        if (session != null) MirrorReceiver.done()
        session = null
        super.onDestroy()
    }

    companion object {
        /** The encoder's config buffer holds SPS and PPS one after the other (each after 00 00 00 01). */
        internal fun splitConfig(csd: ByteArray): Pair<ByteArray, ByteArray?> {
            val starts = mutableListOf<Int>()
            var i = 0
            while (i + 3 < csd.size) {
                if (csd[i].toInt() == 0 && csd[i + 1].toInt() == 0 && csd[i + 2].toInt() == 0 && csd[i + 3].toInt() == 1) { starts += i; i += 4 } else i++
            }
            if (starts.size < 2) return csd to null
            val second = starts[1]
            return csd.copyOfRange(0, second) to csd.copyOfRange(second, csd.size)
        }
    }
}
