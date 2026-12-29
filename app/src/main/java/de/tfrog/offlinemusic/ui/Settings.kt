package de.tfrog.offlinemusic.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import de.tfrog.offlinemusic.BuildConfig
import de.tfrog.offlinemusic.Model
import de.tfrog.offlinemusic.R
import de.tfrog.offlinemusic.Rules
import de.tfrog.offlinemusic.Shelf
import de.tfrog.offlinemusic.Theme

private const val RELEASES = "https://github.com/TFrogVFX/offline-music/releases/latest"

private val COLORS = listOf(
    "Red" to 0xFFB3262E, "Orange" to 0xFFC9601B, "Yellow" to 0xFFD8A400, "Green" to 0xFF2C7A4B, "Teal" to 0xFF1F7478, "Blue" to 0xFF2456B8, "Purple" to 0xFF6A3FA0, "Pink" to 0xFFB13A78,
    "Grey" to 0xFF63666A,
).map { (n, c) -> n to c.toInt() }

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsPage(m: Model, shelf: Shelf) {
    val doors = LocalDoors.current
    val data = shelf.data
    fun change(f: (de.tfrog.offlinemusic.Data) -> de.tfrog.offlinemusic.Data) = m.app.store.change(f)
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        TopBar(m, "Settings")
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = LocalBottom.current)) {
            item {
                Heading("Look")
                Row(Modifier.fillMaxWidth().padding(horizontal = Edge, vertical = 4.dp).selectableGroup(), Arrangement.spacedBy(4.dp)) {
                    for (t in Theme.entries) {
                        val on = data.theme == t
                        Box(
                            Modifier.weight(1f).heightIn(min = 46.dp).clip(KeyShape).background(if (on) C.text else C.key)
                                .selectable(on, role = Role.RadioButton) { change { it.copy(theme = t) } },
                            Alignment.Center,
                        ) { Text(t.label, color = if (on) C.back else C.text, style = T.key) }
                    }
                }
                Text("Color of the player", Modifier.padding(start = Edge, top = 14.dp, bottom = 6.dp), C.text, style = T.song)
                FlowRow(Modifier.padding(horizontal = Edge).selectableGroup(), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) {
                    val auto = data.color == null
                    Box(
                        Modifier.heightIn(min = 46.dp).clip(KeyShape).background(if (auto) C.text else C.key).selectable(auto, role = Role.RadioButton) { change { it.copy(color = null) } }.padding(horizontal = 14.dp),
                        Alignment.Center,
                    ) { Text("From the cover", color = if (auto) C.back else C.text, style = T.key) }
                    for ((name, color) in COLORS) {
                        val on = data.color == color
                        Box(
                            Modifier.size(46.dp).then(if (on) Modifier.border(3.dp, C.text, KeyShape).padding(6.dp) else Modifier).clip(KeyShape).background(Color(Tint.field(color, C.dark)))
                                .selectable(on, role = Role.RadioButton) { change { it.copy(color = color) } }.semantics { contentDescription = name },
                        )
                    }
                }
            }
            item {
                Heading("Music")
                Entry("Add files", "Copies them to Music/Offline Music on this phone", R.drawable.i_add, onClick = doors.addFiles)
                Toggle("Hide very short files", "Under 30 seconds, like sound effects", data.hideShort) { on -> change { it.copy(hideShort = on) } }
                if (shelf.folders.isNotEmpty()) Text("Folders with music", Modifier.padding(start = Edge, end = Edge, top = 12.dp, bottom = 2.dp), C.text, style = T.song)
            }
            items(shelf.folders, { "folder ${it.path}" }) { f ->
                Toggle(f.path.ifEmpty { "Main folder" }, Rules.count(f.songs, "file"), f.shown) { on -> change { it.copy(folders = it.folders + (f.path to on)) } }
            }
            item {
                Heading("Backup")
                Entry("Save favorites and playlists", "As a small file, wherever you like", R.drawable.i_playlist_add, onClick = doors.saveBackup)
                Entry("Load a backup", "Adds to what's already here", R.drawable.i_folder, onClick = doors.loadBackup)
                Heading("About")
                Entry("Offline Music ${BuildConfig.VERSION_NAME}", "No internet access. Tap to look for a new version in the browser.", R.drawable.i_open) { doors.web(RELEASES) }
                Text("by tfrog", Modifier.padding(horizontal = Edge, vertical = 14.dp), C.dim, style = T.small)
            }
        }
    }
}

@Composable
private fun Entry(title: String, second: String, icon: Int, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).padding(horizontal = Edge, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, color = C.text, style = T.song)
            Text(second, color = C.dim, style = T.small)
        }
        Glyph(icon, tint = C.dim)
    }
}

@Composable
private fun Toggle(title: String, second: String, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().toggleable(on, role = Role.Switch, onValueChange = onChange).padding(horizontal = Edge, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, color = C.text, style = T.song)
            Text(second, color = C.dim, style = T.small)
        }
        Switch(on, null, colors = SwitchDefaults.colors(checkedTrackColor = C.text, checkedThumbColor = C.back, uncheckedTrackColor = C.key, uncheckedThumbColor = C.dim, uncheckedBorderColor = C.key))
    }
}
