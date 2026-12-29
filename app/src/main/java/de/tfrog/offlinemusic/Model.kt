package de.tfrog.offlinemusic

import android.app.Application
import android.net.Uri
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The screens one can open from the start screen. */
sealed interface Page {
    data object Home : Page
    data object Search : Page
    data object Settings : Page
    data class OneMix(val id: Long) : Page
    data class OneAlbum(val id: Long) : Page
    data class OneArtist(val name: String) : Page
    data class Pick(val id: Long) : Page
}

/** What can slide in from the bottom or open on top. */
sealed interface Sheet {
    data class OfSong(val song: Song, val mix: Long? = null) : Sheet
    data class AddTo(val songs: List<Song>) : Sheet
    data class NewList(val songs: List<Song>) : Sheet
    data class Rename(val mix: Mix) : Sheet
    data class DeleteList(val mix: Mix) : Sheet
    data object SleepTimer : Sheet
}

/** A short message at the bottom, if possible with a way back. */
data class Note(val text: String, val action: String? = null, val undo: (() -> Unit)? = null)

class Model(application: Application) : AndroidViewModel(application) {
    val app = application as App
    val remote = Remote(app)
    val shelf: StateFlow<Shelf> = combine(app.library.state, app.store.data) { lib, data -> Shelf.build(lib, data) }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.Eagerly, Shelf(allowed = app.library.allowed()))

    val pages = mutableStateListOf<Page>(Page.Home)
    var sheet by mutableStateOf<Sheet?>(null)
    var note by mutableStateOf<Note?>(null)
    var player by mutableStateOf(false)         // the player fills the screen
    var queue by mutableStateOf(false)          // the player shows the queue instead of the cover
    var query by mutableStateOf("")
    var refused by mutableStateOf(false)        // Android doesn't ask for the permission any more
    var adding by mutableStateOf(false)

    init {
        remote.connect()
        viewModelScope.launch { app.messages.collect { say(it) } }
    }

    override fun onCleared() = remote.release()

    fun start() {
        app.library.start()
        remote.connect()
    }

    // ---- moving around

    fun open(p: Page) {
        if (pages.last() == p) return
        pages += p
        player = false
    }

    fun back() {
        if (pages.size > 1) pages.removeAt(pages.lastIndex)
    }

    fun say(text: String, action: String? = null, undo: (() -> Unit)? = null) {
        note = Note(text, action, undo)
    }

    // ---- favorites and playlists

    fun toggleFavorite(s: Song) = app.store.change { it.toggleFavorite(Ref.of(s)) }

    fun create(name: String, songs: List<Song>): Long {
        var id = 0L
        app.store.change { d ->
            id = d.newId()
            d.copy(playlists = d.playlists + Playlist(id, name.trim(), songs.map(Ref::of)))
        }
        return id
    }

    fun rename(id: Long, name: String) = app.store.change { d -> d.change(id) { it.copy(name = name.trim()) } }

    fun deleteList(mix: Mix) {
        val old = app.store.data.value.playlists.firstOrNull { it.id == mix.id } ?: return
        if (pages.last() == Page.OneMix(mix.id)) back()
        app.store.change { d -> d.copy(playlists = d.playlists.filterNot { it.id == mix.id }) }
        say("Deleted “${mix.name}”", "Undo") { app.store.change { it.copy(playlists = it.playlists + old) } }
    }

    fun addTo(mix: Mix, songs: List<Song>) {
        val has = mix.songs.map { it.id }.toSet()
        val new = songs.filterNot { it.id in has }
        if (new.isEmpty()) {
            say(if (songs.size == 1) "Already in “${mix.name}”" else "All of them are already in “${mix.name}”")
            return
        }
        app.store.change { d -> d.change(mix.id) { it.copy(songs = it.songs + new.map(Ref::of)) } }
        say("Added ${if (new.size == 1) "" else "${Rules.count(new.size)} "}to “${mix.name}”")
    }

    /** Takes a song out of a playlist or puts it in, without a message. */
    fun toggleIn(id: Long, song: Song) = app.store.change { d ->
        val r = Ref.of(song)
        d.change(id) { p ->
            val rest = p.songs.filterNot { it.path == r.path || it.name == r.name }
            p.copy(songs = if (rest.size < p.songs.size) rest else p.songs + r)
        }
    }

    fun takeOut(mix: Mix, song: Song) {
        val old = app.store.data.value.playlists.firstOrNull { it.id == mix.id }?.songs ?: return
        toggleIn(mix.id, song)
        say("Removed from “${mix.name}”", "Undo") { app.store.change { d -> d.change(mix.id) { it.copy(songs = old) } } }
    }

    fun reorder(mix: Mix, songs: List<Song>) = app.store.change { d -> d.change(mix.id) { it.copy(songs = songs.map(Ref::of)) } }

    // ---- files

    fun add(files: List<Uri>) {
        if (files.isEmpty()) return
        viewModelScope.launch {
            adding = true
            val r = app.library.add(files)
            adding = false
            say(
                listOfNotNull(
                    if (r.new > 0) "Added ${Rules.count(r.new)}" else null,
                    if (r.same > 0) "${if (r.same == 1) "1 was" else "${r.same} were"} already here" else null,
                    if (r.failed > 0) "${r.failed} couldn't be added" else null,
                ).joinToString(", "),
            )
        }
    }

    fun deleted(song: Song) {
        remote.forget(song.id)
        app.library.refresh()
        say("Deleted “${song.title}”")
    }

    fun saveBackup(to: Uri) = viewModelScope.launch {
        val ok = withContext(Dispatchers.IO) {
            runCatching { app.contentResolver.openOutputStream(to, "wt")!!.use { it.write(app.store.data.value.json().toByteArray()) } }.isSuccess
        }
        say(if (ok) "Backup saved" else "The backup couldn't be saved")
    }

    fun loadBackup(from: Uri) = viewModelScope.launch {
        val data = withContext(Dispatchers.IO) {
            runCatching { Data.parse(app.contentResolver.openInputStream(from)!!.use { it.readBytes().decodeToString() }) }.getOrNull()
        }
        if (data == null) {
            say("That isn't a backup from Offline Music")
        } else {
            app.store.change { it.merge(data) }
            say("Favorites and playlists are back")
        }
    }

    // ---- sleep timer

    fun sleepIn(minutes: Int) {
        app.sleep.value = Sleep.At(SystemClock.elapsedRealtime() + minutes * 60_000L)
    }
}
