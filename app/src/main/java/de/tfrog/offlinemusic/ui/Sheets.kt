package de.tfrog.offlinemusic.ui

import android.os.SystemClock
import androidx.annotation.DrawableRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.tfrog.offlinemusic.Model
import de.tfrog.offlinemusic.Page
import de.tfrog.offlinemusic.R
import de.tfrog.offlinemusic.Rules
import de.tfrog.offlinemusic.Sheet
import de.tfrog.offlinemusic.Shelf
import de.tfrog.offlinemusic.Sleep
import de.tfrog.offlinemusic.Song
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Closes the sheet and then does something. */
private typealias Close = (then: () -> Unit) -> Unit

@Composable
fun Sheets(m: Model, shelf: Shelf) {
    when (val s = m.sheet) {
        null -> Unit
        is Sheet.OfSong -> Bottom({ m.sheet = null }) { close -> SongMenu(m, shelf, s, close) }
        is Sheet.AddTo -> Bottom({ m.sheet = null }) { close -> AddTo(m, shelf, s.songs, close) }
        Sheet.SleepTimer -> Bottom({ m.sheet = null }) { close -> SleepTimer(m, close) }
        is Sheet.NewList -> NameDialog("New playlist", "", "Create", { m.sheet = null }) { name ->
            val id = m.create(name, s.songs)
            m.sheet = null
            if (s.songs.isEmpty()) {
                m.open(Page.OneMix(id))
                m.open(Page.Pick(id))
            } else {
                m.say("Added to “$name”")
            }
        }
        is Sheet.Rename -> NameDialog("Rename playlist", s.mix.name, "Rename", { m.sheet = null }) { name ->
            m.rename(s.mix.id, name)
            m.sheet = null
        }
        is Sheet.DeleteList -> AlertDialog(
            { m.sheet = null },
            {
                TextButton({
                    m.sheet = null
                    m.deleteList(s.mix)
                }) { Text("Delete", color = C.text) }
            },
            dismissButton = { TextButton({ m.sheet = null }) { Text("Cancel", color = C.dim) } },
            title = { Text("Delete “${s.mix.name}”?") },
            text = { Text("The songs stay on your phone.") },
            containerColor = C.panel,
        )
    }
}

@Composable
private fun Bottom(onGone: () -> Unit, content: @Composable ColumnScope.(Close) -> Unit) {
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    ModalBottomSheet(onGone, sheetState = state, shape = RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp), containerColor = C.panel, contentColor = C.text, dragHandle = null) {
        content { then ->
            scope.launch { state.hide() }.invokeOnCompletion {
                onGone()
                then()
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun Line(@DrawableRes icon: Int, text: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable(role = Role.Button, onClick = onClick).padding(horizontal = Edge, vertical = 6.dp),
        Arrangement.spacedBy(18.dp), Alignment.CenterVertically,
    ) {
        Glyph(icon, tint = C.dim)
        Text(text, color = C.text, style = T.song, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun SongMenu(m: Model, shelf: Shelf, s: Sheet.OfSong, close: Close) {
    val song = s.song
    val doors = LocalDoors.current
    val loved = song.id in shelf.favorites
    Row(Modifier.fillMaxWidth().padding(start = Edge, end = Edge, top = 18.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Cover(song.id, song.title, Modifier.size(58.dp))
        Column(Modifier.weight(1f).padding(start = 14.dp)) {
            Text(song.title, color = C.text, style = T.head, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(song.artist.ifEmpty { "Unknown artist" }, color = C.dim, style = T.small, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
    Line(if (loved) R.drawable.i_heart_full else R.drawable.i_heart, if (loved) "Remove from favorites" else "Add to favorites") { close { m.toggleFavorite(song) } }
    Line(R.drawable.i_next_up, "Play next") {
        close {
            m.remote.playNext(listOf(song))
            m.say("Plays next")
        }
    }
    Line(R.drawable.i_queue, "Add to queue") {
        close {
            m.remote.enqueue(listOf(song))
            m.say("Added to the queue")
        }
    }
    Line(R.drawable.i_playlist_add, "Add to playlist") { close { m.sheet = Sheet.AddTo(listOf(song)) } }
    val mix = shelf.mixes.firstOrNull { it.id == s.mix && it.own }
    if (mix != null) Line(R.drawable.i_close, "Remove from “${mix.name}”") { close { m.takeOut(mix, song) } }
    if (song.artist.isNotEmpty()) Line(R.drawable.i_artist, "Go to ${song.artist}") { close { m.open(Page.OneArtist(song.artist)) } }
    if (song.album.isNotEmpty()) Line(R.drawable.i_album, "Go to ${song.album}") { close { m.open(Page.OneAlbum(song.albumId)) } }
    Line(R.drawable.i_delete, "Delete from phone") { close { doors.delete(song) } }
}

@Composable
private fun AddTo(m: Model, shelf: Shelf, songs: List<Song>, close: Close) {
    Text("Add to playlist", Modifier.padding(start = Edge, end = Edge, top = 20.dp, bottom = 8.dp), C.text, style = T.head)
    Line(R.drawable.i_add, "New playlist") { close { m.sheet = Sheet.NewList(songs) } }
    LazyColumn {
        items(shelf.mixes.filter { it.own }, { it.id }) { mix -> MixRow(mix) { close { m.addTo(mix, songs) } } }
    }
}

@Composable
private fun NameDialog(title: String, start: String, action: String, onClose: () -> Unit, onDone: (String) -> Unit) {
    var text by remember { mutableStateOf(TextFieldValue(start, TextRange(0, start.length))) }
    val focus = remember { FocusRequester() }
    val ok = text.text.isNotBlank()
    LaunchedEffect(Unit) { focus.requestFocus() }
    AlertDialog(
        onClose,
        { TextButton({ onDone(text.text.trim()) }, enabled = ok) { Text(action, color = if (ok) C.text else C.dim) } },
        dismissButton = { TextButton(onClose) { Text("Cancel", color = C.dim) } },
        title = { Text(title) },
        text = {
            OutlinedTextField(
                text, { text = it }, Modifier.fillMaxWidth().focusRequester(focus), label = { Text("Name") }, singleLine = true, textStyle = T.song.copy(color = C.text),
                keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { if (ok) onDone(text.text.trim()) }),
            )
        },
        containerColor = C.panel,
    )
}

// ---- sleep timer

/** "in 24 min", or null while no timer runs. */
@Composable
fun sleepText(m: Model): State<String?> {
    val sleep by m.app.sleep.collectAsStateWithLifecycle()
    return produceState<String?>(null, sleep) {
        val s = sleep
        while (true) {
            value = when (s) {
                null -> null
                Sleep.AfterSong -> "after this song"
                is Sleep.At -> {
                    val left = ((s.time - SystemClock.elapsedRealtime()) / 1000).coerceAtLeast(0)
                    if (left < 60) "in $left s" else "in ${(left + 59) / 60} min"
                }
            }
            if (s !is Sleep.At) return@produceState
            delay(1000)
        }
    }
}

@Composable
private fun SleepTimer(m: Model, close: Close) {
    val running by sleepText(m)
    Text("Stop the music", Modifier.padding(start = Edge, end = Edge, top = 20.dp), C.text, style = T.head)
    Text(running?.let { "Stops $it." } ?: "It gets quieter at the end and then stops.", Modifier.padding(start = Edge, end = Edge, top = 2.dp, bottom = 10.dp), C.dim, style = T.small)
    for (row in listOf(listOf(15, 30, 45), listOf(60, 90, 120))) {
        Row(Modifier.fillMaxWidth().padding(horizontal = Edge, vertical = 2.dp), Arrangement.spacedBy(4.dp)) {
            for (min in row) Key({ close { m.sleepIn(min) } }, Modifier.weight(1f), text = "$min min")
        }
    }
    Key({ close { m.app.sleep.value = Sleep.AfterSong } }, Modifier.fillMaxWidth().padding(horizontal = Edge, vertical = 2.dp), text = "After this song")
    if (running != null) Key({ close { m.app.sleep.value = null } }, Modifier.fillMaxWidth().padding(horizontal = Edge, vertical = 2.dp), C.text, C.back, text = "Turn off the timer")
    Text("Counts even while the music is paused.", Modifier.padding(horizontal = Edge, vertical = 6.dp), C.dim, style = T.small)
}
