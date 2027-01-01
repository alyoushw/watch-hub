package com.alyoushw.watchhub.player

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSpec
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InterruptedIOException
import java.io.RandomAccessFile

/**
 * «احفظ آخر 30 دقيقة من البث» (optional, off by default): the channel's one connection is read
 * here and kept on the device in one-minute-ish pieces, and the player plays from these pieces.
 * Watching live plays their newest end; going back plays an older piece while the newest keeps
 * being saved. No extra internet: it is the same stream the player would have read.
 */
@OptIn(UnstableApi::class)
internal class LiveTap(private val dir: File, val url: String, private val client: OkHttpClient, private val maxBytes: Long) {
    private class Seg(val start: Long, val file: File) { var length = 0L }

    private val lock = Object()
    private val segs = ArrayList<Seg>()
    @Volatile private var failed: IOException? = null
    @Volatile private var closed = false
    @Volatile private var call: Call? = null
    private val thread = Thread({ run() }, "live-buffer")

    val alive get() = !closed && failed == null

    fun start() {
        dir.mkdirs()
        dir.listFiles()?.forEach { it.delete() }
        thread.isDaemon = true
        thread.start()
    }

    fun stop() {
        closed = true
        runCatching { call?.cancel() }
        thread.interrupt()
        synchronized(lock) { lock.notifyAll() }
        // The pieces go once the reading has stopped (a player may still hold one open a moment).
        Thread {
            runCatching { thread.join(3_000) }
            synchronized(lock) { segs.forEach { it.file.delete() }; segs.clear() }
        }.start()
    }

    /** Whole minutes saved so far (how far back the channel can go). */
    fun minutesSaved(now: Long = System.currentTimeMillis()): Int = synchronized(lock) {
        val first = segs.firstOrNull() ?: return 0
        ((now - first.start) / 60_000L).toInt()
    }

    private fun newSeg(): Seg {
        val s = Seg(System.currentTimeMillis(), File(dir, "p${System.nanoTime()}.ts"))
        s.file.createNewFile()
        synchronized(lock) { segs.add(s) }
        return s
    }

    /** Pieces older than 30 minutes, or past the space allowed, are dropped. */
    private fun trim() = synchronized(lock) {
        while (segs.size > 2) {
            val first = segs[0]
            val total = segs.sumOf { it.length }
            if (System.currentTimeMillis() - segs[1].start > MAX_MS || total > maxBytes) {
                segs.removeAt(0)
                first.file.delete()
            } else break
        }
    }

    private fun run() {
        val buf = ByteArray(64 * 1024)
        var attempts = 0
        while (!closed) {
            try {
                val c = client.newCall(Request.Builder().url(url).build())
                call = c
                c.execute().use { resp ->
                    if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
                    val input = resp.body?.byteStream() ?: throw IOException("no body")
                    var seg = newSeg()
                    var out = FileOutputStream(seg.file)
                    try {
                        while (!closed) {
                            val n = input.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            synchronized(lock) { seg.length += n; lock.notifyAll() }
                            attempts = 0
                            if (System.currentTimeMillis() - seg.start >= SEG_MS) {
                                out.close()
                                seg = newSeg()
                                out = FileOutputStream(seg.file)
                                trim()
                            }
                        }
                    } finally {
                        runCatching { out.close() }
                    }
                }
            } catch (e: Exception) {
                if (closed) break
            }
            if (closed) break
            // A dropped stream (a busy server, the network) is opened again a few times.
            attempts++
            if (attempts > 5) {
                failed = IOException("live stream stopped")
                synchronized(lock) { lock.notifyAll() }
                break
            }
            try { Thread.sleep(1_000L * attempts) } catch (e: InterruptedException) { break }
        }
    }

    /** Reads the saved stream from [fromMs] (or about two seconds before the newest end, for live), following it as it grows. */
    @OptIn(UnstableApi::class)
    inner class Reader(private val fromMs: Long) : BaseDataSource(true) {
        private var seg: Seg? = null
        private var file: RandomAccessFile? = null
        private var pos = 0L
        private var uri: Uri? = null

        override fun open(dataSpec: DataSpec): Long {
            uri = dataSpec.uri
            transferInitializing(dataSpec)
            val picked = waitFor { pick() }
            seg = picked.first
            pos = picked.second
            file = RandomAccessFile(picked.first.file, "r").also { it.seek(pos) }
            transferStarted(dataSpec)
            return C.LENGTH_UNSET.toLong()
        }

        /** The piece and the place in it to start from; null while nothing is saved yet. */
        private fun pick(): Pair<Seg, Long>? {
            if (segs.isEmpty()) return null
            if (fromMs < 0) {
                val last = segs.last()
                val prev = segs.getOrNull(segs.size - 2)
                // Bytes a second, from the last full piece (or the piece so far).
                val rate = if (prev != null && prev.length > 0) prev.length.toDouble() / (last.start - prev.start).coerceAtLeast(1)
                    else last.length.toDouble() / (System.currentTimeMillis() - last.start).coerceAtLeast(1)
                val back = (rate * 2_500).toLong()
                if (last.length >= back || prev == null) return last to (last.length - back).coerceAtLeast(0)
                return prev to (prev.length - (back - last.length)).coerceAtLeast(0)
            }
            val i = segs.indexOfLast { it.start <= fromMs }.coerceAtLeast(0)
            val s = segs[i]
            val end = segs.getOrNull(i + 1)?.start ?: System.currentTimeMillis()
            val part = ((fromMs - s.start).toDouble() / (end - s.start).coerceAtLeast(1)).coerceIn(0.0, 1.0)
            return s to (s.length * part).toLong()
        }

        private fun <T> waitFor(get: () -> T?): T {
            while (true) {
                synchronized(lock) {
                    get()?.let { return it }
                    failed?.let { throw it }
                    if (closed) throw IOException("live buffer closed")
                    try { lock.wait(250) } catch (e: InterruptedException) { throw InterruptedIOException() }
                }
            }
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (length == 0) return 0
            while (true) {
                val s = seg ?: return C.RESULT_END_OF_INPUT
                val available = synchronized(lock) { s.length } - pos
                if (available > 0) {
                    val n = file?.read(buffer, offset, minOf(length.toLong(), available).toInt()) ?: return C.RESULT_END_OF_INPUT
                    if (n > 0) { pos += n; bytesTransferred(n); return n }
                }
                // This piece is read to its end: the next one when it exists, else wait for more of the stream.
                val next = waitFor {
                    val i = segs.indexOf(s)
                    when {
                        i < 0 -> segs.firstOrNull()
                        i + 1 < segs.size -> segs[i + 1]
                        s.length > pos -> s
                        else -> null
                    }
                }
                if (next !== s) {
                    runCatching { file?.close() }
                    file = RandomAccessFile(next.file, "r")
                    seg = next
                    pos = 0
                }
            }
        }

        override fun getUri(): Uri? = uri

        override fun close() {
            if (file != null) {
                runCatching { file?.close() }
                file = null
                transferEnded()
            }
            seg = null
        }
    }

    companion object {
        const val SEG_MS = 60_000L
        const val MAX_MS = 30 * 60_000L
    }
}

/** Where a goal was, in minutes back from now: [minute] is the feed's («57'», «45'+2'», «105'»), with the breaks. */
internal fun goalMinutesBack(minute: String, startMs: Long, now: Long): Int? {
    val nums = Regex("\\d+").findAll(minute).map { it.value.toInt() }.toList()
    val base = nums.firstOrNull() ?: return null
    val extra = nums.getOrNull(1) ?: 0
    val played = base + extra + (if (base > 45) 15 else 0) + (if (base > 90) 5 else 0)
    // The match usually starts a minute or two after its time: this lands a little before the goal.
    val at = startMs + played * 60_000L
    val back = ((now - at) / 60_000L).toInt() + 1
    return back.takeIf { it in 1..240 }
}
