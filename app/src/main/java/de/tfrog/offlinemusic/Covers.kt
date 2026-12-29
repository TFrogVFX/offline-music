package de.tfrog.offlinemusic

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.media.MediaMetadataRetriever
import android.util.LruCache
import android.util.Size
import de.tfrog.offlinemusic.ui.Tint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer
import java.util.concurrent.ConcurrentHashMap

/** Cover pictures from the files, or from a picture in the same folder. */
class Covers(private val ctx: Context) {
    private val io = Dispatchers.IO.limitedParallelism(4)
    private val none = ConcurrentHashMap.newKeySet<Long>()
    private val seeds = ConcurrentHashMap<Long, Int>()
    private val large = LruCache<Long, Bitmap>(4)
    private val small = object : LruCache<Long, Bitmap>(32 * 1024) {
        override fun sizeOf(key: Long, value: Bitmap) = value.byteCount / 1024
    }

    fun peek(id: Long): Bitmap? = small[id]
    fun peekLarge(id: Long): Bitmap? = large[id]
    fun peekSeed(id: Long): Int? = seeds[id]

    /** For lists. null if there is no cover. */
    suspend fun small(id: Long): Bitmap? {
        small[id]?.let { return it }
        if (id in none) return null
        return withContext(io) {
            small[id] ?: thumbnail(id, 192).also { if (it != null) small.put(id, it) else none += id }
        }
    }

    /** For the player. */
    suspend fun large(id: Long): Bitmap? {
        large[id]?.let { return it }
        return withContext(io) {
            large[id] ?: (embedded(id) ?: thumbnail(id, 900))?.also { large.put(id, it) }
        }
    }

    /** The colour that stands for a cover. */
    suspend fun seed(id: Long): Int? {
        seeds[id]?.let { return it }
        val b = small(id) ?: return null
        return withContext(Dispatchers.Default) { Tint.seed(b) }.also { seeds[id] = it }
    }

    private fun thumbnail(id: Long, px: Int): Bitmap? = runCatching { ctx.contentResolver.loadThumbnail(uriOf(id), Size(px, px), null) }.getOrNull()

    private fun embedded(id: Long): Bitmap? {
        val bytes = runCatching {
            val r = MediaMetadataRetriever()
            try {
                r.setDataSource(ctx, uriOf(id))
                r.embeddedPicture
            } finally {
                r.release()
            }
        }.getOrNull() ?: return null
        return runCatching {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(bytes))) { d, info, _ ->
                val side = minOf(info.size.width, info.size.height)
                if (side > 1200) d.setTargetSampleSize(side / 1000)
                d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
        }.getOrNull()
    }
}
