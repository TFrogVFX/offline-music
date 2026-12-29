package de.tfrog.offlinemusic.ui

import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import de.tfrog.offlinemusic.Entry
import de.tfrog.offlinemusic.Model
import de.tfrog.offlinemusic.Now
import de.tfrog.offlinemusic.Page
import de.tfrog.offlinemusic.R
import de.tfrog.offlinemusic.Sheet
import de.tfrog.offlinemusic.Shelf
import de.tfrog.offlinemusic.Song
import kotlinx.coroutines.launch
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

val MiniHeight = 64.dp

/** The strip at the bottom that can be pulled up to the full player. It has the colour of the cover. */
@Composable
fun PlayerSheet(m: Model, shelf: Shelf, now: Now) {
    val scope = rememberCoroutineScope()
    val settle = remember { spring<Float>(dampingRatio = 1f, stiffness = 420f) }
    val open = remember { Animatable(if (m.player) 1f else 0f) }
    LaunchedEffect(m.player) {
        open.animateTo(if (m.player) 1f else 0f, settle)
        if (!m.player) m.queue = false
    }
    BackHandler(m.player) { if (m.queue) m.queue = false else m.player = false }
    val field by animateColorAsState(C.field, tween(450), label = "field")
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val range = (constraints.maxHeight - WindowInsets.navigationBars.getBottom(density) - with(density) { MiniHeight.toPx() }).coerceAtLeast(1f)
        var finger by remember { mutableFloatStateOf(0f) }
        val pull = rememberDraggableState { d ->
            finger = (finger - d / range).coerceIn(0f, 1f)
            val to = finger
            scope.launch { open.snapTo(to) }
        }
        val full by remember { derivedStateOf { open.value > 0f } }
        val mini by remember { derivedStateOf { open.value < .25f } }
        Box(
            Modifier.fillMaxSize()
                .offset { IntOffset(0, ((1 - open.value) * range).roundToInt()) }
                .drawBehind { drawRect(field) }
                .draggable(pull, Orientation.Vertical, onDragStarted = { finger = open.value }, onDragStopped = { speed ->
                    // a short pull in one direction is enough
                    val up = if (abs(speed) > 600f) speed < 0 else if (m.player) finger > .85f else finger > .15f
                    if (m.player == up) scope.launch { open.animateTo(if (up) 1f else 0f, settle) } else m.player = up
                }),
        ) {
            if (full) Full(m, shelf, now, Modifier.graphicsLayer { alpha = ((open.value - .15f) / .55f).coerceIn(0f, 1f) })
            if (mini) Mini(m, now, Modifier.graphicsLayer { alpha = (1 - open.value * 4).coerceIn(0f, 1f) })
        }
    }
}

@Composable
private fun Mini(m: Model, now: Now, modifier: Modifier) {
    val e = now.entry ?: return
    val ink = C.onField
    val position = rememberPosition(m.remote, now)
    val length = now.length
    Row(
        modifier.fillMaxWidth().height(MiniHeight).clickable(onClickLabel = "Open the player") { m.player = true }
            .drawWithContent {
                drawContent()
                if (length > 0) drawRect(ink, Offset.Zero, Size(size.width * (position.value.toFloat() / length).coerceIn(0f, 1f), 2.dp.toPx()))
            },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Cover(e.id, e.title, Modifier.windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal)).size(MiniHeight))
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text(e.title, color = ink, style = T.song, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (e.artist.isNotEmpty()) Text(e.artist, color = ink.copy(alpha = .85f), style = T.small, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Tap(if (now.playing) R.drawable.i_pause else R.drawable.i_play, if (now.playing) "Pause" else "Play", size = 32.dp, tint = ink) { m.remote.toggle() }
        Tap(R.drawable.i_next, "Next song", size = 28.dp, tint = ink) { m.remote.next() }
        Spacer(Modifier.width(8.dp))
    }
}

@Composable
private fun Full(m: Model, shelf: Shelf, now: Now, modifier: Modifier) {
    val e = now.entry ?: return
    val ink = C.onField
    val song = shelf.byId[e.id]
    BoxWithConstraints(modifier.fillMaxSize().windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout))) {
        if (maxWidth > maxHeight) {
            // on its side: the cover on the left, everything else on the right, as flat as possible
            Row(Modifier.fillMaxSize().padding(end = 22.dp, bottom = 6.dp)) {
                Tap(R.drawable.i_down, "Close the player", size = 30.dp, tint = ink) { m.player = false }
                Stage(m, now, ink, Modifier.weight(.8f).fillMaxHeight())
                Column(Modifier.weight(1f).fillMaxHeight(), Arrangement.Center) {
                    About(m, shelf, now, e, song, ink, flat = true)
                    Controls(m, now, ink, flat = true)
                }
            }
        } else Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                Tap(R.drawable.i_down, "Close the player", size = 30.dp, tint = ink) { m.player = false }
                StopsIn(m, ink, Modifier.weight(1f))
                More(m, song, ink)
            }
            Stage(m, now, ink, Modifier.weight(1f).fillMaxWidth())
            Column(Modifier.padding(start = 22.dp, end = 22.dp, bottom = 12.dp)) {
                AnimatedVisibility(!m.queue) { Column { About(m, shelf, now, e, song, ink, flat = false) } }
                Controls(m, now, ink, flat = false)
            }
        }
    }
}

/** When the sleep timer will stop the music. */
@Composable
private fun StopsIn(m: Model, ink: Color, modifier: Modifier) {
    val stop by sleepText(m)
    Text(
        stop?.let { "Stops $it" }.orEmpty(), modifier.then(if (stop != null) Modifier.clickable { m.sheet = Sheet.SleepTimer } else Modifier).padding(vertical = 12.dp),
        ink, style = T.small, textAlign = TextAlign.Center, maxLines = 1,
    )
}

@Composable
private fun More(m: Model, song: Song?, ink: Color) {
    if (song != null) Tap(R.drawable.i_more, "More about this song", tint = ink) { m.sheet = Sheet.OfSong(song) } else Spacer(Modifier.size(48.dp))
}

/** The cover, or the queue in its place. */
@Composable
private fun Stage(m: Model, now: Now, ink: Color, modifier: Modifier) {
    Crossfade(m.queue, modifier, tween(180), label = "stage") { queue -> if (queue) Queue(m, now, ink) else Sleeves(m, now) }
}

/** The covers of the queue side by side. Swiping changes the song. */
@Composable
private fun Sleeves(m: Model, now: Now) {
    val pager = rememberPagerState(now.index) { now.queue.size }
    val index by rememberUpdatedState(now.index)
    var shown by remember { mutableStateOf(now.entry?.key) }
    LaunchedEffect(now.index, now.entry?.key) {
        val same = shown == now.entry?.key
        shown = now.entry?.key
        if (pager.currentPage == now.index || now.index !in now.queue.indices) return@LaunchedEffect
        if (!same && abs(pager.currentPage - now.index) == 1) pager.animateScrollToPage(now.index) else pager.scrollToPage(now.index)
    }
    val dragged by pager.interactionSource.collectIsDraggedAsState()
    var byHand by remember { mutableStateOf(false) }
    LaunchedEffect(dragged) { if (dragged) byHand = true }
    LaunchedEffect(pager) {
        snapshotFlow { pager.isScrollInProgress }.collect { moving ->
            if (!moving && byHand) {
                byHand = false
                if (pager.currentPage != index) m.remote.jump(pager.currentPage)
            }
        }
    }
    HorizontalPager(pager, Modifier.fillMaxSize(), key = { now.queue.getOrNull(it)?.key ?: it }) { page ->
        val e = now.queue.getOrNull(page)
        Box(Modifier.fillMaxSize().padding(horizontal = 22.dp, vertical = 6.dp), Alignment.Center) { if (e != null) Cover(e.id, e.title, big = true) }
    }
}

@Composable
private fun About(m: Model, shelf: Shelf, now: Now, e: Entry, song: Song?, ink: Color, flat: Boolean) {
    val app = m.app
    val position = rememberPosition(m.remote, now)
    val wave by produceState<FloatArray?>(null, e.id) {
        value = null
        value = app.waves.of(e.id, e.duration)
    }
    FitTitle(e.title, ink, if (flat) 1 else 2)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            e.artist.ifEmpty { "Unknown artist" },
            Modifier.weight(1f).then(if (e.artist.isNotEmpty() && song != null) Modifier.clickable(onClickLabel = "Go to this artist") { m.open(Page.OneArtist(e.artist)) } else Modifier).padding(vertical = 8.dp),
            ink, style = T.head.copy(fontWeight = FontWeight.Normal), maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        if (song != null) {
            val loved = song.id in shelf.favorites
            Tap(
                if (loved) R.drawable.i_heart_full else R.drawable.i_heart, if (loved) "Remove from favorites" else "Add to favorites",
                if (flat) Modifier else Modifier.offset { IntOffset(11.dp.roundToPx(), 0) }, 27.dp, ink,
            ) { m.toggleFavorite(song) }
            if (flat) More(m, song, ink)
        }
    }
    WaveBar(wave, position, now.length, ink, { m.remote.seek(it) }, if (flat) 44.dp else 62.dp, if (flat) Modifier.padding(bottom = 8.dp) else Modifier.padding(top = 8.dp, bottom = 14.dp))
}

@Composable
private fun Controls(m: Model, now: Now, ink: Color, flat: Boolean) {
    val soft = ink.copy(alpha = .13f)
    Row(Modifier.fillMaxWidth().height(if (flat) 56.dp else 74.dp), Arrangement.spacedBy(4.dp)) {
        DeckKey(R.drawable.i_prev, "Previous song", soft, ink, 34.dp, Modifier.weight(1f)) { m.remote.previous() }
        DeckKey(if (now.playing) R.drawable.i_pause else R.drawable.i_play, if (now.playing) "Pause" else "Play", ink, C.field, 42.dp, Modifier.weight(1.7f)) { m.remote.toggle() }
        DeckKey(R.drawable.i_next, "Next song", soft, ink, 34.dp, Modifier.weight(1f)) { m.remote.next() }
    }
    Row(Modifier.fillMaxWidth().padding(top = if (flat) 4.dp else 8.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
        Mode(R.drawable.i_shuffle, "Shuffle", if (now.shuffle) "On" else "Off", now.shuffle, ink) { m.remote.toggleShuffle() }
        val once = now.repeat == Player.REPEAT_MODE_ONE
        Mode(
            if (once) R.drawable.i_repeat_one else R.drawable.i_repeat, "Repeat", if (once) "This song" else if (now.repeat == Player.REPEAT_MODE_ALL) "All songs" else "Off",
            now.repeat != Player.REPEAT_MODE_OFF, ink,
        ) { m.remote.toggleRepeat() }
        val stop by sleepText(m)
        Mode(R.drawable.i_sleep, "Sleep timer", stop ?: "Off", stop != null, ink) { m.sheet = Sheet.SleepTimer }
        val next = now.queue.getOrNull(now.index + 1) ?: if (now.repeat == Player.REPEAT_MODE_ALL) now.queue.firstOrNull() else null
        Row(
            Modifier.weight(1f).height(48.dp).clip(KeyShape).background(soft)
                .clickable(role = Role.Button, onClickLabel = if (m.queue) "Show the cover" else "Show the queue") { m.queue = !m.queue }.padding(start = 14.dp, end = 12.dp),
            Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
        ) {
            Text(
                if (m.queue) "Show cover" else if (next != null) "Next: ${next.title}" else "Last song",
                Modifier.weight(1f), ink, style = T.small, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Glyph(if (m.queue) R.drawable.i_album else R.drawable.i_queue, tint = ink)
        }
    }
}

/** Large, flat keys like on a tape deck. Easy to hit without looking. */
@Composable
private fun DeckKey(@DrawableRes icon: Int, says: String, back: Color, ink: Color, size: Dp, modifier: Modifier, onClick: () -> Unit) {
    val view = LocalView.current
    Box(
        modifier.fillMaxHeight().clip(KeyShape).background(back).clickable(role = Role.Button) {
            view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
            onClick()
        },
        Alignment.Center,
    ) { Glyph(icon, size, ink, says) }
}

@Composable
private fun Mode(@DrawableRes icon: Int, says: String, state: String, on: Boolean, ink: Color, onClick: () -> Unit) {
    Box(
        Modifier.size(48.dp).clip(KeyShape).background(if (on) ink else Color.Transparent).clickable(role = Role.Button, onClick = onClick)
            .semantics {
                contentDescription = says
                stateDescription = state
            },
        Alignment.Center,
    ) { Glyph(icon, tint = if (on) C.field else ink) }
}

// ---- the title fills its line: short ones get wide letters, long ones narrow letters

@Composable
private fun FitTitle(text: String, ink: Color, lines: Int) {
    val measurer = rememberTextMeasurer(16)
    val density = LocalDensity.current
    BoxWithConstraints(Modifier.fillMaxWidth().height(with(density) { (if (lines == 1) 52.sp else 74.sp).toDp() }), Alignment.BottomStart) {
        val width = constraints.maxWidth
        val style = remember(text, width, density, lines) { fit(measurer, text, width, lines) }
        Text(text, color = ink, style = style, maxLines = lines, overflow = TextOverflow.Ellipsis)
    }
}

private fun fit(measurer: TextMeasurer, text: String, width: Int, lines: Int): TextStyle {
    fun style(font: FontFamily, size: Float) = TextStyle(fontFamily = font, fontWeight = FontWeight(760), fontSize = size.sp, lineHeight = (size * 1.06f).sp, letterSpacing = (-.3).sp)
    val start = if (lines == 1) 32f else 36f
    for (font in TitleWidths) {
        val w = measurer.measure(text, style(font, start), softWrap = false, maxLines = 1).size.width
        if (w <= width) return style(font, ((start - .5f) * width / max(1, w)).coerceAtMost(if (lines == 1) 44f else 56f))
    }
    if (lines == 1) return style(TitleWidths.last(), 30f)
    for (font in TitleWidths.drop(2)) {
        val r = measurer.measure(text, style(font, 33f), maxLines = 2, constraints = Constraints(maxWidth = width))
        if (!r.hasVisualOverflow) return style(font, 33f)
    }
    return style(TitleWidths.last(), 32f)
}

// ---- the queue

@Composable
private fun Queue(m: Model, now: Now, ink: Color) {
    val latest by rememberUpdatedState(now)
    var items by remember(now.queue) { mutableStateOf(now.queue) }
    val list = rememberLazyListState(max(0, now.index - 1))
    val drag = rememberReorderableLazyListState(list) { from, to ->
        if (to.index in items.indices) items = items.toMutableList().apply { add(to.index, removeAt(from.index)) }
    }
    val current = now.entry?.key
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 12.dp), list) {
        itemsIndexed(items, { _, e -> e.key }) { _, e ->
            ReorderableItem(drag, e.key) { moving ->
                Row(
                    Modifier.fillMaxWidth().clip(KeyShape)
                        .background(if (moving) ink.copy(alpha = .26f) else if (e.key == current) ink.copy(alpha = .16f) else Color.Transparent)
                        .clickable { m.remote.jump(latest.queue.indexOfFirst { it.key == e.key }, play = true) }
                        .padding(start = 10.dp, top = 5.dp, bottom = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Cover(e.id, e.title, Modifier.size(44.dp))
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text(e.title, color = ink, style = T.song, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(e.artist.ifEmpty { "Unknown artist" }, color = ink.copy(alpha = .85f), style = T.small, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Tap(R.drawable.i_close, "Remove ${e.title}", tint = ink, size = 20.dp) { m.remote.remove(latest.queue.indexOfFirst { it.key == e.key }) }
                    Box(
                        Modifier.draggableHandle(onDragStopped = {
                            val from = latest.queue.indexOfFirst { it.key == e.key }
                            val to = items.indexOfFirst { it.key == e.key }
                            if (from >= 0 && to >= 0 && from != to) m.remote.move(from, to)
                        }).size(44.dp, 48.dp).semantics { contentDescription = "Move ${e.title}" },
                        Alignment.Center,
                    ) { Glyph(R.drawable.i_drag, tint = ink) }
                }
            }
        }
        if (now.index < now.queue.lastIndex) item("clear") {
            Key({ m.remote.clearNext() }, Modifier.fillMaxWidth().padding(vertical = 10.dp), ink.copy(alpha = .13f), ink, text = "Clear what comes next")
        }
    }
}
