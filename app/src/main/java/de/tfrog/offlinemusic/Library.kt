package de.tfrog.offlinemusic

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.util.Log
import android.webkit.MimeTypeMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The audio files on the phone. New files show up on their own. */
class Library(private val ctx: Context, private val scope: CoroutineScope) {
    data class State(val allowed: Boolean = false, val loaded: Boolean = false, val songs: List<Song> = emptyList())

    data class Added(val new: Int, val same: Int, val failed: Int)

    private val _state = MutableStateFlow(State(allowed = allowed()))
    val state: StateFlow<State> = _state.asStateFlow()
    private val wanted = Channel<Unit>(Channel.CONFLATED)
    private var watching = false

    private val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) = refresh()
    }

    init {
        scope.launch(Dispatchers.IO) {
            for (x in wanted) {
                runCatching { read() }
                    .onSuccess { songs -> _state.value = State(allowed = true, loaded = true, songs = songs) }
                    .onFailure { Log.e("Library", "can't read the music", it) }
                delay(600)      // many changes at once lead to one more reading, not to hundreds
            }
        }
    }

    fun allowed() = ctx.checkSelfPermission(PERMISSION) == PackageManager.PERMISSION_GRANTED

    /** Call when the app comes to the front or the permission changed. */
    fun start() {
        val ok = allowed()
        _state.update { it.copy(allowed = ok) }
        if (!ok) return
        if (!watching) {
            watching = true
            ctx.contentResolver.registerContentObserver(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, true, observer)
        }
        refresh()
    }

    fun refresh() {
        if (allowed()) wanted.trySend(Unit)
    }

    private fun read(): List<Song> {
        val m = MediaStore.Audio.Media._ID
        val columns = arrayOf(
            m, MediaStore.Audio.Media.TITLE, MediaStore.Audio.Media.ARTIST, MediaStore.Audio.Media.ALBUM, MediaStore.Audio.Media.ALBUM_ID,
            MediaStore.Audio.Media.TRACK, MediaStore.Audio.Media.DURATION, MediaStore.Audio.Media.DATE_ADDED, MediaStore.Audio.Media.SIZE,
            MediaStore.Audio.Media.RELATIVE_PATH, MediaStore.Audio.Media.DISPLAY_NAME, MediaStore.Audio.Media.VOLUME_NAME,
        )
        val out = ArrayList<Song>()
        ctx.contentResolver.query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, columns, "${MediaStore.Audio.Media.IS_MUSIC} != 0", null, null)?.use { c ->
            while (c.moveToNext()) {
                val file = c.getString(10) ?: continue
                val (title, artist) = Rules.names(c.getString(1), c.getString(2), file)
                val volume = c.getString(11).orEmpty()
                val path = c.getString(9).orEmpty() + file
                out += Song(
                    id = c.getLong(0),
                    path = if (volume.isEmpty() || volume == MediaStore.VOLUME_EXTERNAL_PRIMARY) path else "$volume:$path",
                    title = title,
                    artist = artist,
                    album = Rules.known(c.getString(3)),
                    albumId = c.getLong(4),
                    track = c.getInt(5),
                    duration = c.getLong(6),
                    added = c.getLong(7),
                    size = c.getLong(8),
                )
            }
        }
        val real = out.groupBy { it.albumId }.mapValues { (_, l) -> Rules.realAlbum(l[0].album, l[0].folder, l.any { it.track > 0 }) }
        return out.map { if (real[it.albumId] == false && it.album.isNotEmpty()) it.copy(album = "") else it }
    }

    /** Copies files into Music/Offline Music, for example from the downloads of another app or from a cloud drive. */
    suspend fun add(files: List<Uri>): Added = withContext(Dispatchers.IO) {
        val known = state.value.songs.map { it.path.substringAfterLast('/') to it.size }.toSet()
        var new = 0
        var same = 0
        var failed = 0
        for (uri in files) {
            val done = runCatching { copy(uri, known) }.onFailure { Log.e("Library", "can't add $uri", it) }.getOrNull()
            when (done) {
                true -> new++
                false -> same++
                null -> failed++
            }
        }
        if (new > 0) refresh()
        Added(new, same, failed)
    }

    private fun copy(uri: Uri, known: Set<Pair<String, Long>>): Boolean {
        val cr = ctx.contentResolver
        var name = ""
        var size = -1L
        cr.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use {
            if (it.moveToFirst()) {
                name = it.getString(0).orEmpty()
                size = if (it.isNull(1)) -1 else it.getLong(1)
            }
        }
        if (name.isEmpty()) name = uri.lastPathSegment?.substringAfterLast('/') ?: "music.mp3"
        if (name to size in known) return false
        val type = cr.getType(uri)?.takeIf { it.startsWith("audio/") }
            ?: MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.', "").lowercase()) ?: "audio/mpeg"
        require(type.startsWith("audio/")) { "not an audio file: $type" }
        val values = ContentValues().apply {
            put(MediaStore.Audio.Media.DISPLAY_NAME, name)
            put(MediaStore.Audio.Media.MIME_TYPE, type)
            put(MediaStore.Audio.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MUSIC}/Offline Music")
            put(MediaStore.Audio.Media.IS_PENDING, 1)
        }
        val target = checkNotNull(cr.insert(MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values))
        try {
            checkNotNull(cr.openInputStream(uri)).use { from -> checkNotNull(cr.openOutputStream(target)).use { from.copyTo(it) } }
            cr.update(target, ContentValues().apply { put(MediaStore.Audio.Media.IS_PENDING, 0) }, null, null)
        } catch (e: Exception) {
            cr.delete(target, null, null)
            throw e
        }
        return true
    }

    companion object {
        val PERMISSION = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE
    }
}
