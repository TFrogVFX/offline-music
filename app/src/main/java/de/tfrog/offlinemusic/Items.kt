package de.tfrog.offlinemusic

import androidx.annotation.OptIn
import androidx.core.os.bundleOf
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.UnstableApi
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicLong

/** Songs as the player knows them. Every entry of the queue has its own name, so a song can be in it twice. */
@OptIn(UnstableApi::class)
object Items {
    private val next = AtomicLong()

    fun of(s: Song): MediaItem = of(s.id, s.path, s.title, s.artist, s.album, s.duration)

    fun of(o: JSONObject): MediaItem = of(o.getLong("id"), o.getString("path"), o.getString("title"), o.getString("artist"), o.getString("album"), o.getLong("ms"))

    private fun of(id: Long, path: String, title: String, artist: String, album: String, duration: Long): MediaItem = MediaItem.Builder()
        .setMediaId("$id/${next.incrementAndGet()}")
        .setUri(uriOf(id))
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(title)
                .setArtist(artist.ifEmpty { null })
                .setAlbumTitle(album.ifEmpty { null })
                .setDurationMs(duration.takeIf { it > 0 })
                .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
                .setIsPlayable(true)
                .setIsBrowsable(false)
                .setExtras(bundleOf("path" to path))
                .build(),
        )
        .build()

    fun id(i: MediaItem): Long = i.mediaId.substringBefore('/').toLongOrNull() ?: -1

    fun ref(i: MediaItem) = Ref(
        i.mediaMetadata.extras?.getString("path").orEmpty(), i.mediaMetadata.title?.toString().orEmpty(),
        i.mediaMetadata.artist?.toString().orEmpty(), i.mediaMetadata.durationMs ?: 0,
    )

    fun json(i: MediaItem): JSONObject = ref(i).let {
        JSONObject().put("id", id(i)).put("path", it.path).put("title", it.title).put("artist", it.artist)
            .put("album", i.mediaMetadata.albumTitle?.toString().orEmpty()).put("ms", it.duration)
    }
}
