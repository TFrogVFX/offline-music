package de.tfrog.offlinemusic.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.tfrog.offlinemusic.Model
import de.tfrog.offlinemusic.Note
import de.tfrog.offlinemusic.Page
import kotlinx.coroutines.delay

@Composable
fun Root(m: Model, doors: Doors) {
    val shelf by m.shelf.collectAsStateWithLifecycle()
    val now by m.remote.now.collectAsStateWithLifecycle()
    val id = now.entry?.id
    val cover by produceState(id?.let { m.app.covers.peekSeed(it) }, id, shelf.allowed) {
        // the old colour stays until the new one is known
        value = if (id == null) null else m.app.covers.seed(id) ?: Tint.plain(now.entry?.title.orEmpty())
    }
    AppTheme(shelf.data.theme, if (id == null) null else shelf.data.color ?: cover, m.player && id != null) {
        val bar = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        CompositionLocalProvider(LocalDoors provides doors, LocalBottom provides bar + if (id != null) MiniHeight + 12.dp else 16.dp) {
            Box(Modifier.fillMaxSize().background(C.back)) {
                val saved = rememberSaveableStateHolder()
                BackHandler(m.pages.size > 1) { m.back() }
                AnimatedContent(
                    m.pages.lastIndex to m.pages.last(),
                    // what's behind the open player is not there for screen readers
                    Modifier.windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.displayCutout).only(WindowInsetsSides.Horizontal))
                        .then(if (m.player && id != null) Modifier.clearAndSetSemantics { } else Modifier),
                    transitionSpec = { fadeIn(tween(160)) togetherWith fadeOut(tween(110)) },
                    label = "page",
                ) { (depth, page) ->
                    saved.SaveableStateProvider("$depth $page") {
                        when (page) {
                            Page.Home -> Home(m, shelf, now)
                            Page.Search -> Search(m, shelf, now)
                            Page.Settings -> SettingsPage(m, shelf)
                            is Page.OneMix -> MixPage(m, shelf, now, page.id)
                            is Page.OneAlbum -> AlbumPage(m, shelf, now, page.id)
                            is Page.OneArtist -> ArtistPage(m, shelf, now, page.name)
                            is Page.Pick -> PickPage(m, shelf, page.id)
                        }
                    }
                }
                if (id != null) PlayerSheet(m, shelf, now)
                NoteBar(m)
            }
            Sheets(m, shelf)
        }
    }
}

/** Short messages above the player. */
@Composable
private fun BoxScope.NoteBar(m: Model) {
    val note = m.note
    var last by remember { mutableStateOf<Note?>(null) }
    if (note != null) last = note
    LaunchedEffect(note) {
        if (note == null) return@LaunchedEffect
        delay(if (note.undo != null) 6000 else 3500)
        if (m.note === note) m.note = null
    }
    AnimatedVisibility(note != null, Modifier.align(Alignment.BottomCenter).padding(horizontal = 12.dp).padding(bottom = LocalBottom.current), enter = fadeIn(), exit = fadeOut()) {
        val n = last ?: return@AnimatedVisibility
        Row(
            Modifier.fillMaxWidth().clip(KeyShape).background(C.text).padding(start = 16.dp).semantics { liveRegion = LiveRegionMode.Polite },
            Arrangement.SpaceBetween, Alignment.CenterVertically,
        ) {
            Text(n.text, Modifier.weight(1f).padding(vertical = 14.dp), C.back, style = T.body, maxLines = 2)
            val undo = n.undo
            if (n.action != null && undo != null) {
                Text(n.action, Modifier.clickable {
                    undo()
                    m.note = null
                }.padding(horizontal = 18.dp, vertical = 14.dp), C.back, style = T.key)
            } else {
                Box(Modifier.padding(end = 16.dp))
            }
        }
    }
}
