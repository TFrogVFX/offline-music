package de.tfrog.offlinemusic

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.pow
import kotlin.math.sqrt

/** How loud a song is along its length, for the bar in the player. Read once per song, then kept in the cache. */
class Waves(private val ctx: Context) {
    private val dir by lazy { File(ctx.cacheDir, "waves").apply { mkdirs() } }
    private val one = Mutex()

    /** [BARS] values from 0 to 1, or null if the file can't be read or is very long (mixes, audio books). */
    suspend fun of(id: Long, duration: Long): FloatArray? {
        if (duration !in 1..LONGEST) return null
        val file = File(dir, "$id-$duration")
        return withContext(Dispatchers.IO) {
            kept(file) ?: one.withLock { kept(file) ?: read(id, duration, file) }
        }
    }

    private fun kept(file: File): FloatArray? = runCatching { if (file.exists()) file.readBytes() else null }.getOrNull()?.takeIf { it.size == BARS }?.let(::values)

    private suspend fun read(id: Long, duration: Long, file: File): FloatArray? {
        val t = System.nanoTime()
        val sum = DoubleArray(BARS)
        val count = LongArray(BARS)
        try {
            coroutineScope {
                List(PARTS) { part -> async { measure(uriOf(id), part) { isActive } } }.awaitAll()
            }.forEach { (s, n) ->
                for (i in 0 until BARS) {
                    sum[i] += s[i]
                    count[i] += n[i]
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("Waves", "can't read $id", e)
            return null
        }
        val bars = bars(sum, count)
        Log.i("Waves", "$id: ${duration / 1000} s read in ${(System.nanoTime() - t) / 1_000_000} ms")
        runCatching { file.writeBytes(ByteArray(BARS) { (bars[it] * 255).toInt().toByte() }) }
        return bars
    }

    private fun values(b: ByteArray) = FloatArray(b.size) { (b[it].toInt() and 0xff) / 255f }

    /** One of [PARTS] equally long pieces of the song: the sum of the squares and how many there were, for each bar. */
    private fun measure(uri: Uri, part: Int, alive: () -> Boolean): Pair<DoubleArray, LongArray> {
        val ex = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            ex.setDataSource(ctx, uri, null)
            val track = (0 until ex.trackCount).first { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true }
            ex.selectTrack(track)
            val format = ex.getTrackFormat(track)
            val total = format.getLong(MediaFormat.KEY_DURATION)
            val end = if (part == PARTS - 1) Long.MAX_VALUE else total * (part + 1) / PARTS
            if (part > 0) ex.seekTo(total * part / PARTS, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
            codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
            codec.configure(format, null, null, 0)
            codec.start()
            val sum = DoubleArray(BARS)
            val count = LongArray(BARS)
            val info = MediaCodec.BufferInfo()
            var float = false
            var second = 1L             // values per second of sound
            var fed = false
            var given = 0L              // sound given to the decoder so far, in µs
            var got = 0L                // values that came back
            val pieces = ArrayDeque<Pair<Long, Int>>()      // up to where the given sound belongs to which bar
            while (alive()) {
                while (!fed) {
                    // Short pieces are enough for a picture, and three times as fast as the whole song.
                    while (ex.sampleTime in 0 until end && ex.sampleTime % PERIOD >= LISTEN) if (!ex.advance()) break
                    val i = codec.dequeueInputBuffer(0)
                    if (i < 0) break
                    val at = ex.sampleTime
                    val n = if (at < 0 || at >= end) -1 else ex.readSampleData(codec.getInputBuffer(i)!!, 0)
                    if (n < 0) {
                        codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        fed = true
                    } else {
                        codec.queueInputBuffer(i, 0, n, at, 0)
                        ex.advance()
                        given += (ex.sampleTime - at).takeIf { it in 1..200_000 } ?: 26_000
                        pieces += given to (at * BARS / total).toInt().coerceIn(0, BARS - 1)
                    }
                }
                val o = codec.dequeueOutputBuffer(info, 10_000)
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val f = codec.outputFormat
                    float = f.containsKey(MediaFormat.KEY_PCM_ENCODING) && f.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                    second = f.getInteger(MediaFormat.KEY_SAMPLE_RATE).toLong() * f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                } else if (o >= 0) {
                    if (info.size > 0) {
                        // The decoder doesn't know about the gaps, so the bar comes from what was given to it.
                        while (pieces.size > 1 && pieces.first().first <= got * 1_000_000 / second) pieces.removeFirst()
                        val bar = pieces.first().second
                        got += info.size / if (float) 4 else 2
                        val b = codec.getOutputBuffer(o)!!
                        b.position(info.offset)
                        b.limit(info.offset + info.size)
                        count[bar] += add(b.order(ByteOrder.nativeOrder()), float) { sum[bar] += it }
                    }
                    codec.releaseOutputBuffer(o, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return sum to count
                }
            }
            throw CancellationException()
        } finally {
            runCatching { codec?.stop() }
            codec?.release()
            ex.release()
        }
    }

    /** Every 6th sample is enough for a picture. */
    private inline fun add(b: ByteBuffer, float: Boolean, to: (Double) -> Unit): Long {
        var s = 0.0
        var n = 0L
        if (float) {
            val f = b.asFloatBuffer()
            for (i in 0 until f.remaining() step 6) {
                val v = f.get(i).toDouble()
                s += v * v
                n++
            }
        } else {
            val f = b.asShortBuffer()
            for (i in 0 until f.remaining() step 6) {
                val v = f.get(i) / 32768.0
                s += v * v
                n++
            }
        }
        to(s)
        return n
    }

    companion object {
        const val BARS = 180
        private const val PARTS = 4
        private const val PERIOD = 312_000L
        private const val LISTEN = 104_000L
        private const val LONGEST = 20 * 60_000L

        /** Loudness per bar, stretched so that quiet and loud parts can be told apart. */
        fun bars(sum: DoubleArray, count: LongArray): FloatArray {
            val rms = DoubleArray(sum.size) { if (count[it] == 0L) 0.0 else sqrt(sum[it] / count[it]) }
            val max = rms.max()
            if (max <= 0.0) return FloatArray(sum.size)
            return FloatArray(sum.size) { (rms[it] / max).pow(1.4).toFloat() }
        }
    }
}
