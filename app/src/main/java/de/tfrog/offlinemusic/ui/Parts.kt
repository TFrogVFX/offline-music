package de.tfrog.offlinemusic.ui

import android.graphics.Bitmap
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import de.tfrog.offlinemusic.R
import de.tfrog.offlinemusic.Rules
import de.tfrog.offlinemusic.Song
import de.tfrog.offlinemusic.app
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** Things only the activity can do. */
class Doors(
    val allow: () -> Unit,
    val addFiles: () -> Unit,
    val delete: (Song) -> Unit,
    val saveBackup: () -> Unit,
    val loadBackup: () -> Unit,
    val web: (String) -> Unit,
)

val LocalDoors = staticCompositionLocalOf<Doors> { error("no doors") }

/** Space at the bottom of every list, so the last row isn't under the player. */
val LocalBottom = staticCompositionLocalOf<Dp> { 0.dp }

/** How far everything is from the left and right edge. */
val Edge = 20.dp

@Composable
fun Glyph(@DrawableRes icon: Int, size: Dp = 24.dp, tint: Color = LocalContentColor.current, says: String? = null) =
    Icon(painterResource(icon), says, Modifier.size(size), tint)

@Composable
fun Tap(@DrawableRes icon: Int, says: String, modifier: Modifier = Modifier, size: Dp = 24.dp, tint: Color = LocalContentColor.current, onClick: () -> Unit) {
    IconButton(onClick, modifier.size(48.dp)) { Glyph(icon, size, tint, says) }
}

/** A flat, wide button. */
@Composable
fun Key(onClick: () -> Unit, modifier: Modifier = Modifier, color: Color = C.key, ink: Color = C.text, @DrawableRes icon: Int? = null, text: String) {
    Row(
        modifier.heightIn(min = 46.dp).clip(KeyShape).background(color).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp),
        Arrangement.spacedBy(9.dp), Alignment.CenterVertically,
    ) {
        if (icon != null) Glyph(icon, 20.dp, ink)
        Text(text, color = ink, style = T.key, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

// ---- covers

/** A cover, or a drawn record if the file has none. */
@Composable
fun Cover(id: Long, name: String, modifier: Modifier = Modifier, big: Boolean = false) {
    val covers = LocalContext.current.app.covers
    val picture by produceState(if (big) covers.peekLarge(id) ?: covers.peek(id) else covers.peek(id), id, big) {
        val sharp = if (big) covers.peekLarge(id) else null
        value = sharp ?: covers.small(id)
        if (big && sharp == null && value != null) value = covers.large(id) ?: value
    }
    Box(modifier.aspectRatio(1f)) {
        val p = picture
        if (p != null) Picture(p) else NoCover(name)
    }
}

@Composable
private fun Picture(b: Bitmap) = Image(remember(b) { b.asImageBitmap() }, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)

@Composable
private fun NoCover(name: String) {
    val hue = remember(name) { Tint.hue(name) }
    Canvas(Modifier.fillMaxSize().clipToBounds()) {
        val s = size.width
        drawRect(Color.hsl(hue, .24f, .33f))
        for ((r, light) in listOf(.86f to .40f, .60f to .46f, .34f to .54f)) {
            drawCircle(Color.hsl(hue, .26f, light), s * r, Offset(s, s), style = Stroke(s * .13f))
        }
    }
}

/** Up to four covers in one square, for playlists. */
@Composable
fun Covers(songs: List<Song>, name: String, modifier: Modifier = Modifier) {
    val four = remember(songs) { songs.distinctBy { if (it.album.isEmpty()) it.id else it.albumId }.take(4) }
    when {
        songs.isEmpty() -> Box(modifier.aspectRatio(1f).background(C.key), Alignment.Center) { Glyph(R.drawable.i_note, tint = C.dim) }
        songs.size < 4 -> Cover(songs[0].id, songs[0].title, modifier)
        else -> {
            val show = if (four.size == 4) four else songs.take(4)
            Column(modifier.aspectRatio(1f)) {
                for (pair in show.chunked(2)) Row(Modifier.weight(1f)) { for (s in pair) Cover(s.id, s.title, Modifier.weight(1f)) }
            }
        }
    }
}

// ---- rows

@Composable
fun SongRow(
    song: Song,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    current: Boolean = false,
    playing: Boolean = false,
    second: String = song.artist.ifEmpty { "Unknown artist" },
    onMore: (() -> Unit)? = null,
    end: @Composable (RowScope.() -> Unit)? = null,
) {
    Row(
        modifier.fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onMore, onLongClickLabel = "More")
            .then(if (current) Modifier.semantics { stateDescription = if (playing) "Playing" else "Paused" } else Modifier)
            .padding(start = Edge, end = 6.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(50.dp)) {
            Cover(song.id, song.title)
            if (current) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .55f)), Alignment.Center) { Dancing(playing) }
        }
        Column(Modifier.weight(1f).padding(start = 14.dp, end = 10.dp)) {
            Text(song.title, color = if (current) C.accent else C.text, style = T.song, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(second, color = C.dim, style = T.small, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (end != null) end() else {
            if (song.duration > 0) Text(Rules.time(song.duration), color = C.dim, style = T.time)
            if (onMore != null) Tap(R.drawable.i_more, "More about ${song.title}", tint = C.dim, onClick = onMore) else Spacer(Modifier.width(14.dp))
        }
    }
}

/** Three bars on the cover of the playing song. They only move while there's sound. */
@Composable
private fun Dancing(on: Boolean) {
    val heights = if (on) {
        val t = rememberInfiniteTransition(label = "bars")
        listOf(520 to 0, 430 to 140, 610 to 60).map { (ms, wait) ->
            t.animateFloat(.3f, 1f, infiniteRepeatable(tween(ms, wait, LinearEasing), RepeatMode.Reverse), label = "bar")
        }
    } else null
    Canvas(Modifier.size(18.dp)) {
        val w = size.width / 4
        for (i in 0..2) {
            val h = size.height * (heights?.get(i)?.value ?: .3f)
            drawRect(Color.White, Offset(i * (w * 1.5f), size.height - h), Size(w, h))
        }
    }
}

@Composable
fun Heading(text: String, modifier: Modifier = Modifier) = Text(text, modifier.padding(start = Edge, end = Edge, top = 22.dp, bottom = 6.dp), C.text, style = T.head)

/** What to do when a list has nothing in it. */
@Composable
fun Empty(title: String, text: String, modifier: Modifier = Modifier, action: String? = null, onAction: () -> Unit = {}) {
    Column(modifier.fillMaxWidth().padding(horizontal = Edge, vertical = 28.dp), Arrangement.spacedBy(8.dp)) {
        Text(title, color = C.text, style = T.head)
        Text(text, color = C.dim, style = T.body)
        if (action != null) Key(onAction, Modifier.padding(top = 10.dp), color = C.text, ink = C.back, text = action)
    }
}

// ---- fast scrolling

/** A handle at the right edge of long lists. While it's dragged it shows where one is. */
@Composable
fun BoxScope.FastScroll(list: LazyListState, count: Int, label: (Int) -> String) {
    if (count < 60) return
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val bottom = LocalBottom.current
    val handle = 52.dp
    var height by remember { mutableIntStateOf(0) }
    var dragging by remember { mutableStateOf(false) }
    var at by remember { mutableFloatStateOf(0f) }
    var visible by remember { mutableStateOf(false) }
    val place by remember(count) {
        derivedStateOf {
            if (dragging) at else {
                val shown = list.layoutInfo.visibleItemsInfo.size.coerceAtLeast(1)
                (list.firstVisibleItemIndex.toFloat() / (count - shown).coerceAtLeast(1)).coerceIn(0f, 1f)
            }
        }
    }
    val moving = list.isScrollInProgress || dragging
    LaunchedEffect(moving) {
        if (moving) visible = true else {
            delay(1200)
            visible = false
        }
    }
    val range = with(density) { (height - (handle + bottom).toPx()).coerceAtLeast(1f) }
    val name by rememberUpdatedState(label)
    AnimatedVisibility(visible, Modifier.align(Alignment.TopEnd).fillMaxHeight().onSizeChanged { height = it.height }, enter = fadeIn(), exit = fadeOut()) {
        Box(Modifier.fillMaxHeight().width(120.dp)) {
            if (dragging) {
                Text(
                    name((at * (count - 1)).roundToInt()),
                    Modifier.align(Alignment.TopStart).offset { IntOffset(0, (at * range).roundToInt()) }.clip(KeyShape).background(C.text).padding(horizontal = 12.dp, vertical = 9.dp),
                    C.back, style = T.head, maxLines = 1,
                )
            }
            Box(
                Modifier.align(Alignment.TopEnd).offset { IntOffset(0, (place * range).roundToInt()) }.size(28.dp, handle)
                    .pointerInput(count, range) {
                        detectVerticalDragGestures(
                            onDragStart = {
                                at = place
                                dragging = true
                            },
                            onDragEnd = { dragging = false },
                            onDragCancel = { dragging = false },
                        ) { change, delta ->
                            change.consume()
                            at = (at + delta / range).coerceIn(0f, 1f)
                            scope.launch { list.scrollToItem((at * (count - 1)).roundToInt()) }
                        }
                    }
                    .clearAndSetSemantics { },
            ) {
                Box(Modifier.align(Alignment.CenterEnd).padding(end = 5.dp).size(5.dp, handle).clip(KeyShape).background(if (dragging) C.text else C.dim))
            }
        }
    }
}
