package de.tfrog.offlinemusic

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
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
    suspend fun of(id: Long, size: Long, duration: Long): FloatArray? {
        if (duration > LONGEST) return null
        val file = File(dir, "$id-$size")
        return withContext(Dispatchers.Default) {
            runCatching { if (file.exists()) file.readBytes() else null }.getOrNull()?.takeIf { it.size == BARS }?.let { return@withContext values(it) }
            one.withLock {
                val t = System.nanoTime()
                val bars = try {
                    measure(uriOf(id)) { isActive }
                } catch (e: Exception) {
                    Log.w("Waves", "can't read $id", e)
                    null
                }
                ensureActive()
                if (bars != null) {
                    Log.i("Waves", "$id: ${duration / 1000} s read in ${(System.nanoTime() - t) / 1_000_000} ms")
                    runCatching { file.writeBytes(ByteArray(BARS) { (bars[it] * 255).toInt().toByte() }) }
                }
                bars
            }
        }
    }

    private fun values(b: ByteArray) = FloatArray(b.size) { (b[it].toInt() and 0xff) / 255f }

    private fun measure(uri: Uri, alive: () -> Boolean): FloatArray? {
        val ex = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            ex.setDataSource(ctx, uri, null)
            val track = (0 until ex.trackCount).firstOrNull { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true } ?: return null
            ex.selectTrack(track)
            val format = ex.getTrackFormat(track)
            val total = if (format.containsKey(MediaFormat.KEY_DURATION)) format.getLong(MediaFormat.KEY_DURATION) else 0
            if (total <= 0) return null
            codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
            codec.configure(format, null, null, 0)
            codec.start()
            val sum = DoubleArray(BARS)
            val count = LongArray(BARS)
            val info = MediaCodec.BufferInfo()
            var float = false
            var fed = false
            while (alive()) {
                while (!fed) {
                    val i = codec.dequeueInputBuffer(0)
                    if (i < 0) break
                    val n = ex.readSampleData(codec.getInputBuffer(i)!!, 0)
                    if (n < 0) {
                        codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        fed = true
                    } else {
                        codec.queueInputBuffer(i, 0, n, ex.sampleTime, 0)
                        ex.advance()
                    }
                }
                val o = codec.dequeueOutputBuffer(info, 10_000)
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val f = codec.outputFormat
                    float = f.containsKey(MediaFormat.KEY_PCM_ENCODING) && f.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                } else if (o >= 0) {
                    if (info.size > 0) {
                        val bar = (info.presentationTimeUs * BARS / total).toInt().coerceIn(0, BARS - 1)
                        val b = codec.getOutputBuffer(o)!!
                        b.position(info.offset)
                        b.limit(info.offset + info.size)
                        count[bar] += add(b.order(ByteOrder.nativeOrder()), float) { sum[bar] += it }
                    }
                    codec.releaseOutputBuffer(o, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return bars(sum, count)
                }
            }
            return null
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
