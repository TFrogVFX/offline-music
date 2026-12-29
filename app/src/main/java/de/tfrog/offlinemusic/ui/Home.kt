package de.tfrog.offlinemusic.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.tfrog.offlinemusic.Mix
import de.tfrog.offlinemusic.Model
import de.tfrog.offlinemusic.Now
import de.tfrog.offlinemusic.Page
import de.tfrog.offlinemusic.R
import de.tfrog.offlinemusic.Rules
import de.tfrog.offlinemusic.Sheet
import de.tfrog.offlinemusic.Shelf
import de.tfrog.offlinemusic.Song
import de.tfrog.offlinemusic.Sort
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val TABS = listOf("Songs", "Playlists", "Albums", "Artists")

@Composable
fun Home(m: Model, shelf: Shelf, now: Now) {
    val pager = rememberPagerState { TABS.size }
    val scope = rememberCoroutineScope()
    BackHandler(m.pages.size == 1 && pager.currentPage > 0) { scope.launch { pager.animateScrollToPage(0) } }
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(Modifier.padding(start = Edge - 12.dp, end = Edge - 12.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier.weight(1f).heightIn(min = 48.dp).clip(KeyShape).clickable(role = Role.Button) { m.open(Page.Search) }.padding(horizontal = 12.dp),
                Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
            ) {
                Glyph(R.drawable.i_search, tint = C.dim)
                Text("Search", color = C.dim, style = T.song)
            }
            Tap(R.drawable.i_settings, "Settings", tint = C.dim) { m.open(Page.Settings) }
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = Edge - 9.dp).selectableGroup()) {
            TABS.forEachIndexed { i, name ->
                val on = pager.currentPage == i
                Text(
                    name,
                    Modifier.clip(KeyShape).selectable(on, role = Role.Tab) { scope.launch { pager.animateScrollToPage(i) } }.padding(horizontal = 9.dp, vertical = 10.dp),
                    if (on) C.text else C.dim.copy(alpha = .78f), style = T.tab, maxLines = 1,
                )
            }
        }
        if (!shelf.allowed) Permission(m) else HorizontalPager(pager, Modifier.weight(1f), beyondViewportPageCount = 1, key = { it }) { page ->
            when (page) {
                0 -> Songs(m, shelf, now)
                1 -> Playlists(m, shelf)
                2 -> Albums(m, shelf)
                else -> Artists(m, shelf)
            }
        }
    }
}

@Composable
private fun Permission(m: Model) {
    val doors = LocalDoors.current
    if (m.refused) {
        Empty("Offline Music can't see your music", "Turn on “Music and audio” under Permissions in the phone's settings.", action = "Open settings", onAction = doors.allow)
    } else {
        Empty(
            "Play the music on this phone", "To list your songs, the app needs to read the audio files. Nothing leaves the phone: the app has no internet access.",
            action = "Allow access", onAction = doors.allow,
        )
    }
}

@Composable
private fun Songs(m: Model, shelf: Shelf, now: Now) {
    val songs = shelf.songs
    val doors = LocalDoors.current
    if (songs.isEmpty()) {
        if (shelf.loaded) {
            if (shelf.hidden > 0) Empty("All songs are hidden", "Your folders are turned off in the settings.", action = "Choose folders") { m.open(Page.Settings) }
            else Empty("No music here yet", "Copy MP3s to the Music folder of this phone, or add them here. They show up on their own.", action = "Add files", onAction = doors.addFiles)
        }
        return
    }
    val list = rememberLazyListState()
    // A new order starts at the top
    var seen by rememberSaveable { mutableStateOf(shelf.data.sort) }
    LaunchedEffect(shelf.data.sort) {
        if (seen != shelf.data.sort) {
            seen = shelf.data.sort
            list.scrollToItem(0)
        }
    }
    val current = now.entry?.id
    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), list, PaddingValues(bottom = LocalBottom.current)) {
            item("keys") {
                Row(Modifier.padding(start = Edge, end = Edge, bottom = 8.dp), Arrangement.spacedBy(4.dp)) {
                    Key({ m.remote.shuffle(songs) }, Modifier.weight(1f), icon = R.drawable.i_shuffle, text = "Shuffle ${Rules.count(songs.size)}")
                    SortKey(m, shelf.data.sort)
                }
            }
            itemsIndexed(songs, { _, s -> s.id }) { i, s ->
                SongRow(s, { m.remote.play(songs, i) }, current = s.id == current, playing = now.playing, onMore = { m.sheet = Sheet.OfSong(s) })
            }
        }
        FastScroll(list, songs.size + 1) { i -> label(songs[(i - 1).coerceIn(songs.indices)], shelf.data.sort) }
    }
}

private fun label(s: Song, sort: Sort): String = when (sort) {
    Sort.TITLE -> Rules.letter(s.title)
    Sort.ARTIST -> Rules.letter(s.artist)
    Sort.NEWEST -> SimpleDateFormat("MMM yy", Locale.ENGLISH).format(Date(s.added * 1000))
}

@Composable
private fun SortKey(m: Model, sort: Sort) {
    var open by remember { mutableStateOf(false) }
    Box {
        Key({ open = true }, icon = R.drawable.i_sort, text = sort.label)
        DropdownMenu(open, { open = false }, containerColor = C.panel) {
            for (s in Sort.entries) DropdownMenuItem(
                { Text(if (s == Sort.NEWEST) "Newest first" else s.label, color = C.text, style = T.body) },
                {
                    open = false
                    m.app.store.change { it.copy(sort = s) }
                },
                trailingIcon = { if (s == sort) Glyph(R.drawable.i_check, 20.dp, C.text) },
            )
        }
    }
}

@Composable
private fun Playlists(m: Model, shelf: Shelf) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = LocalBottom.current)) {
        item("new") {
            Key({ m.sheet = Sheet.NewList(emptyList()) }, Modifier.fillMaxWidth().padding(start = Edge, end = Edge, bottom = 8.dp), icon = R.drawable.i_add, text = "New playlist")
        }
        items(shelf.mixes, { it.id }) { mix -> MixRow(mix) { m.open(Page.OneMix(mix.id)) } }
    }
}

@Composable
fun MixRow(mix: Mix, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = Edge, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        MixCover(mix, Modifier.size(58.dp))
        Column(Modifier.weight(1f).padding(start = 14.dp)) {
            Text(mix.name, color = C.text, style = T.song, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(if (mix.songs.isEmpty()) "Empty" else Rules.count(mix.songs.size), color = C.dim, style = T.small)
        }
    }
}

@Composable
fun MixCover(mix: Mix, modifier: Modifier) {
    val icon = when (mix.id) {
        Mix.FAVORITES -> R.drawable.i_heart_full
        Mix.RECENT -> R.drawable.i_recent
        Mix.MOST -> R.drawable.i_most
        else -> null
    }
    if (icon == null) Covers(mix.songs, mix.name, modifier) else Box(modifier.background(C.text), Alignment.Center) { Glyph(icon, 26.dp, C.back) }
}

@Composable
private fun Albums(m: Model, shelf: Shelf) {
    if (shelf.albums.isEmpty()) {
        if (shelf.loaded) Empty("No albums", "Songs show up here if their file says which album they are from.")
        return
    }
    LazyVerticalGrid(
        GridCells.Adaptive(150.dp), Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = Edge, end = Edge, top = 2.dp, bottom = LocalBottom.current),
        horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        items(shelf.albums, { it.id }) { a ->
            Column(Modifier.clickable { m.open(Page.OneAlbum(a.id)) }) {
                Cover(a.songs[0].id, a.name)
                Text(a.name, Modifier.padding(top = 8.dp), C.text, style = T.song, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(a.artist.ifEmpty { Rules.count(a.songs.size) }, color = C.dim, style = T.small, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun Artists(m: Model, shelf: Shelf) {
    val artists = shelf.artists
    if (artists.isEmpty()) {
        if (shelf.loaded) Empty("No artists", "Songs show up here if their file says who made them.")
        return
    }
    val list = rememberLazyListState()
    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), list, PaddingValues(bottom = LocalBottom.current)) {
            items(artists, { it.name }) { a ->
                Row(Modifier.fillMaxWidth().clickable { m.open(Page.OneArtist(a.name)) }.padding(horizontal = Edge, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Covers(a.songs, a.name, Modifier.size(50.dp))
                    Column(Modifier.weight(1f).padding(start = 14.dp)) {
                        Text(a.name, color = C.text, style = T.song, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(Rules.count(a.songs.size), color = C.dim, style = T.small)
                    }
                }
            }
        }
        FastScroll(list, artists.size) { Rules.letter(artists[it.coerceIn(artists.indices)].name) }
    }
}
