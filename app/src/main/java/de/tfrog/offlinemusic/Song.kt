package de.tfrog.offlinemusic

import android.content.ContentUris
import android.net.Uri
import android.provider.MediaStore
import androidx.compose.runtime.Immutable

@Immutable
data class Song(
    val id: Long,
    val path: String,       // "Music/Folder/name.mp3", stays the same when the phone reads its files again
    val title: String,
    val artist: String,     // empty if the file doesn't say
    val album: String,      // empty if the file doesn't say
    val albumId: Long,
    val track: Int,
    val duration: Long,     // ms
    val added: Long,        // seconds since 1970
    val size: Long,
) {
    val folder: String get() = path.substringBeforeLast('/', "")
    val uri: Uri get() = uriOf(id)
}

fun uriOf(id: Long): Uri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)

@Immutable
data class Album(val id: Long, val name: String, val artist: String, val songs: List<Song>)

@Immutable
data class Artist(val name: String, val songs: List<Song>)

@Immutable
data class Folder(val path: String, val songs: Int, val shown: Boolean)

/** A list to play: one of the automatic ones or an own playlist. */
@Immutable
data class Mix(val id: Long, val name: String, val songs: List<Song>) {
    val own get() = id > 0

    companion object {
        const val FAVORITES = -1L
        const val RECENT = -2L
        const val MOST = -3L
    }
}
