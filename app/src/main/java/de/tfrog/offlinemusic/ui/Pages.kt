package de.tfrog.offlinemusic.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.tfrog.offlinemusic.Album
import de.tfrog.offlinemusic.Artist
import de.tfrog.offlinemusic.Mix
import de.tfrog.offlinemusic.Model
import de.tfrog.offlinemusic.Now
import de.tfrog.offlinemusic.Page
import de.tfrog.offlinemusic.R
import de.tfrog.offlinemusic.Rules
import de.tfrog.offlinemusic.Sheet
import de.tfrog.offlinemusic.Shelf
import de.tfrog.offlinemusic.Song
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

@Composable
fun TopBar(m: Model, title: String = "", end: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(horizontal = Edge - 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Tap(R.drawable.i_back, "Back", tint = C.text) { m.back() }
        Text(title, Modifier.weight(1f).padding(horizontal = 8.dp), C.text, style = T.head, maxLines = 1, overflow = TextOverflow.Ellipsis)
        end()
    }
}

/** Cover, name and the two ways to start a list. */
@Composable
private fun Head(m: Model, title: String, second: String, songs: List<Song>, cover: @Composable (Modifier) -> Unit) {
    Column(Modifier.padding(start = Edge, end = Edge, bottom = 8.dp)) {
        Row(verticalAlignment = Alignment.Bottom) {
            cover(Modifier.size(120.dp))
            Column(Modifier.weight(1f).padding(start = 16.dp)) {
                Text(title, color = C.text, style = T.page, maxLines = 3, overflow = TextOverflow.Ellipsis)
                if (second.isNotEmpty()) Text(second, Modifier.padding(top = 4.dp), C.text, style = T.body, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(Rules.summary(songs), Modifier.padding(top = 2.dp), C.dim, style = T.small)
            }
        }
        if (songs.isNotEmpty()) Row(Modifier.padding(top = 16.dp), Arrangement.spacedBy(4.dp)) {
            Key({ m.remote.playInOrder(songs) }, Modifier.weight(1f), C.text, C.back, R.drawable.i_play, "Play")
            Key({ m.remote.shuffle(songs) }, Modifier.weight(1f), icon = R.drawable.i_shuffle, text = "Shuffle")
        }
    }
}

@Composable
fun MixPage(m: Model, shelf: Shelf, now: Now, id: Long) {
    val mix = shelf.mixes.firstOrNull { it.id == id } ?: Mix(id, "", emptyList())
    val current = now.entry?.id
    var edit by rememberSaveable { mutableStateOf(false) }
    var order by remember(mix.songs, edit) { mutableStateOf(mix.songs) }
    val list = rememberLazyListState()
    val drag = rememberReorderableLazyListState(list) { from, to ->
        order = order.toMutableList().apply {
            val a = indexOfFirst { it.id == from.key }
            val b = indexOfFirst { it.id == to.key }
            if (a >= 0 && b >= 0) add(b, removeAt(a))
        }
    }
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        TopBar(m) {
            if (edit) Key({ edit = false }, Modifier.padding(end = 12.dp), text = "Done")
            else if (mix.own) MixMenu(m, mix) { edit = true }
        }
        LazyColumn(Modifier.fillMaxSize(), list, PaddingValues(bottom = LocalBottom.current)) {
            item("head") { Head(m, mix.name, "", mix.songs) { MixCover(mix, it) } }
            if (mix.songs.isEmpty()) item("empty") {
                if (mix.id == Mix.FAVORITES) Empty("No favorites yet", "Tap the heart in the player, on the lock screen or in a song's menu.")
                else if (mix.own) Empty("This playlist is empty", "Pick songs from your library.", action = "Add songs") { m.open(Page.Pick(id)) }
            }
            itemsIndexed(order, { _, s -> s.id }) { i, s ->
                if (!edit) SongRow(
                    s, { m.remote.play(order, i) }, current = s.id == current, playing = now.playing, onMore = { m.sheet = Sheet.OfSong(s, id.takeIf { mix.own }) },
                ) else ReorderableItem(drag, s.id) {
                    SongRow(s, {}, end = {
                        Tap(R.drawable.i_close, "Remove ${s.title}", tint = C.dim) { m.takeOut(mix, s) }
                        Box(Modifier.draggableHandle(onDragStopped = { m.reorder(mix, order) }).size(48.dp).semantics { contentDescription = "Move ${s.title}" }, Alignment.Center) {
                            Glyph(R.drawable.i_drag, tint = C.dim)
                        }
                    })
                }
            }
        }
    }
}

@Composable
private fun MixMenu(m: Model, mix: Mix, onEdit: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Tap(R.drawable.i_playlist_add, "Add songs", tint = C.text) { m.open(Page.Pick(mix.id)) }
    Box {
        Tap(R.drawable.i_more, "More", tint = C.text) { open = true }
        DropdownMenu(open, { open = false }, containerColor = C.panel) {
            @Composable
            fun entry(text: String, action: () -> Unit) = DropdownMenuItem({ Text(text, color = C.text, style = T.body) }, {
                open = false
                action()
            })
            if (mix.songs.isNotEmpty()) entry("Change order", onEdit)
            entry("Rename") { m.sheet = Sheet.Rename(mix) }
            entry("Delete") { m.sheet = Sheet.DeleteList(mix) }
        }
    }
}

@Composable
fun AlbumPage(m: Model, shelf: Shelf, now: Now, id: Long) {
    val a = shelf.albums.firstOrNull { it.id == id }
    SongsPage(m, now, a?.songs.orEmpty(), { it.artist.ifEmpty { "Unknown artist" } }) {
        if (a != null) Head(m, a.name, a.artist, a.songs) { Cover(a.songs[0].id, a.name, it) }
    }
}

@Composable
fun ArtistPage(m: Model, shelf: Shelf, now: Now, name: String) {
    val a = shelf.artists.firstOrNull { Rules.fold(it.name) == Rules.fold(name) }
    SongsPage(m, now, a?.songs.orEmpty(), { it.album.ifEmpty { a?.name.orEmpty() } }) {
        if (a != null) Head(m, a.name, "", a.songs) { Covers(a.songs, a.name, it) }
    }
}

@Composable
private fun SongsPage(m: Model, now: Now, songs: List<Song>, second: (Song) -> String, head: @Composable () -> Unit) {
    val current = now.entry?.id
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        TopBar(m)
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = LocalBottom.current)) {
            item("head") { head() }
            itemsIndexed(songs, { _, s -> s.id }) { i, s ->
                SongRow(s, { m.remote.play(songs, i) }, current = s.id == current, playing = now.playing, second = second(s), onMore = { m.sheet = Sheet.OfSong(s) })
            }
        }
    }
}

// ---- search

private class Found(val query: String = "", val songs: List<Song> = emptyList(), val artists: List<Artist> = emptyList(), val albums: List<Album> = emptyList(), val mixes: List<Mix> = emptyList()) {
    val nothing get() = songs.isEmpty() && artists.isEmpty() && albums.isEmpty() && mixes.isEmpty()
}

@Composable
fun Search(m: Model, shelf: Shelf, now: Now) {
    val query = m.query
    val found by produceState(Found(), shelf, query) {
        value = withContext(Dispatchers.Default) {
            val q = Rules.fold(query).trim()
            if (q.isEmpty()) Found() else Found(
                query, Rules.search(shelf.songs, query), shelf.artists.filter { q in Rules.fold(it.name) }.take(3),
                shelf.albums.filter { q in Rules.fold(it.name) }.take(3), shelf.mixes.filter { q in Rules.fold(it.name) }.take(3),
            )
        }
    }
    val current = now.entry?.id
    Column(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = Edge - 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Tap(R.drawable.i_back, "Back", tint = C.text) {
                m.query = ""
                m.back()
            }
            SearchField(query, { m.query = it }, Modifier.weight(1f), focus = query.isEmpty())
        }
        if (query.isBlank()) Text("Search by title, artist or album.", Modifier.padding(horizontal = Edge, vertical = 16.dp), C.dim, style = T.body)
        else if (found.nothing && found.query == query) Text("Nothing on this phone matches “$query”.", Modifier.padding(horizontal = Edge, vertical = 16.dp), C.dim, style = T.body)
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = LocalBottom.current)) {
            items(found.artists, { "artist ${it.name}" }) { a -> Hit(a.name, "Artist, ${Rules.count(a.songs.size)}", { m.open(Page.OneArtist(a.name)) }) { Covers(a.songs, a.name, it) } }
            items(found.albums, { "album ${it.id}" }) { a -> Hit(a.name, "Album, ${Rules.count(a.songs.size)}", { m.open(Page.OneAlbum(a.id)) }) { Cover(a.songs[0].id, a.name, it) } }
            items(found.mixes, { "mix ${it.id}" }) { x -> Hit(x.name, "Playlist, ${Rules.count(x.songs.size)}", { m.open(Page.OneMix(x.id)) }) { MixCover(x, it) } }
            itemsIndexed(found.songs, { _, s -> s.id }) { i, s ->
                SongRow(s, { m.remote.play(found.songs, i) }, current = s.id == current, playing = now.playing, onMore = { m.sheet = Sheet.OfSong(s) })
            }
        }
    }
}

@Composable
private fun Hit(title: String, second: String, onClick: () -> Unit, cover: @Composable (Modifier) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = Edge, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        cover(Modifier.size(50.dp))
        Column(Modifier.weight(1f).padding(start = 14.dp)) {
            Text(title, color = C.text, style = T.song, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(second, color = C.dim, style = T.small, maxLines = 1)
        }
    }
}

@Composable
private fun SearchField(query: String, onChange: (String) -> Unit, modifier: Modifier = Modifier, focus: Boolean = false) {
    val requester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    if (focus) LaunchedEffect(Unit) { requester.requestFocus() }
    BasicTextField(
        query, onChange, modifier.focusRequester(requester), textStyle = T.song.copy(color = C.text), singleLine = true, cursorBrush = SolidColor(C.text),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
    ) { field ->
        Row(Modifier.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f).padding(horizontal = 8.dp)) {
                if (query.isEmpty()) Text("Search", color = C.dim, style = T.song)
                field()
            }
            if (query.isNotEmpty()) Tap(R.drawable.i_close, "Clear", tint = C.dim) {
                onChange("")
                requester.requestFocus()
            }
        }
    }
}

/** Choosing songs for a playlist. */
@Composable
fun PickPage(m: Model, shelf: Shelf, id: Long) {
    val mix = shelf.mixes.firstOrNull { it.id == id } ?: return
    var query by rememberSaveable { mutableStateOf("") }
    val inside = remember(mix.songs) { mix.songs.map { it.id }.toSet() }
    val songs = remember(shelf.songs, query) { if (query.isBlank()) shelf.songs else Rules.search(shelf.songs, query) }
    Column(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
        TopBar(m, "Add to “${mix.name}”") { Key({ m.back() }, Modifier.padding(end = 12.dp), C.text, C.back, text = "Done") }
        SearchField(query, { query = it }, Modifier.padding(horizontal = Edge - 8.dp))
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = LocalBottom.current)) {
            items(songs, { it.id }) { s ->
                val on = s.id in inside
                SongRow(s, { m.toggleIn(id, s) }, Modifier.semantics { stateDescription = if (on) "In the playlist" else "Not in the playlist" }, end = {
                    Box(Modifier.size(48.dp), Alignment.Center) { Glyph(if (on) R.drawable.i_check else R.drawable.i_add, tint = if (on) C.text else C.dim) }
                })
            }
        }
    }
}
