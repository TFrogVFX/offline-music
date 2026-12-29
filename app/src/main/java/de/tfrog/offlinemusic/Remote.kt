package de.tfrog.offlinemusic

import android.content.ComponentName
import androidx.annotation.OptIn
import androidx.compose.runtime.Immutable
import androidx.core.content.ContextCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** What is playing right now. */
@Immutable
data class Now(
    val queue: List<Entry> = emptyList(),
    val index: Int = 0,
    val playing: Boolean = false,
    val shuffle: Boolean = false,
    val repeat: Int = Player.REPEAT_MODE_OFF,
    val length: Long = 0,
    val jumps: Int = 0,         // goes up when the place in the song changes by hand
) {
    val entry: Entry? get() = queue.getOrNull(index)
}

@Immutable
data class Entry(val key: String, val id: Long, val title: String, val artist: String, val duration: Long)

/** The app's own remote control for [PlaybackService]. */
@OptIn(UnstableApi::class)
class Remote(private val app: App) {
    private val state = MutableStateFlow(Now())
    val now: StateFlow<Now> = state.asStateFlow()
    private var future: ListenableFuture<MediaController>? = null
    private var player: MediaController? = null
    private val waiting = ArrayDeque<(MediaController) -> Unit>()

    private val events = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) = read(
            queue = events.contains(Player.EVENT_TIMELINE_CHANGED),
            jump = events.contains(Player.EVENT_POSITION_DISCONTINUITY),
        )
    }

    fun connect() {
        if (future != null) return
        val f = MediaController.Builder(app, SessionToken(app, ComponentName(app, PlaybackService::class.java)))
            .setListener(object : MediaController.Listener {
                override fun onDisconnected(controller: MediaController) {
                    if (player === controller) forget()
                }
            })
            .buildAsync()
        future = f
        f.addListener({
            if (future !== f) return@addListener
            val c = runCatching { f.get() }.getOrNull()
            if (c == null) {
                forget()
            } else {
                player = c
                c.addListener(events)
                read(queue = true, jump = true)
                while (waiting.isNotEmpty()) waiting.removeFirst()(c)
            }
        }, ContextCompat.getMainExecutor(app))
    }

    fun release() {
        future?.let { MediaController.releaseFuture(it) }
        forget()
    }

    private fun forget() {
        player = null
        future = null
    }

    private fun read(queue: Boolean, jump: Boolean) {
        val p = player ?: return
        val old = state.value
        val list = if (queue) List(p.mediaItemCount) { entry(p.getMediaItemAt(it)) } else old.queue
        val index = p.currentMediaItemIndex
        state.value = Now(
            queue = list,
            index = index,
            playing = !Util.shouldShowPlayButton(p),
            shuffle = p.shuffleModeEnabled,
            repeat = p.repeatMode,
            length = p.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: list.getOrNull(index)?.duration ?: 0,
            jumps = if (jump) old.jumps + 1 else old.jumps,
        )
    }

    private fun entry(i: MediaItem) = Items.ref(i).let { Entry(i.mediaId, Items.id(i), it.title, it.artist, it.duration) }

    /** Does something with the player, as soon as it's there. */
    private fun ask(f: (MediaController) -> Unit) {
        val p = player
        if (p != null) f(p) else {
            waiting += f
            connect()
        }
    }

    fun position(): Long = player?.currentPosition?.coerceAtLeast(0) ?: 0

    fun play(songs: List<Song>, index: Int) = ask {
        if (songs.isEmpty()) return@ask
        it.setMediaItems(songs.map(Items::of), index.coerceIn(songs.indices), 0)
        it.prepare()
        it.play()
    }

    /** From the first to the last song, whatever shuffle was set to before. */
    fun playInOrder(songs: List<Song>) {
        ask { it.shuffleModeEnabled = false }
        play(songs, 0)
    }

    fun shuffle(songs: List<Song>) {
        if (songs.isEmpty()) return
        play(songs, songs.indices.random())
        ask { it.shuffleModeEnabled = true }
    }

    fun playNext(songs: List<Song>) = ask {
        if (it.mediaItemCount == 0) play(songs, 0) else it.addMediaItems(it.currentMediaItemIndex + 1, songs.map(Items::of))
    }

    fun enqueue(songs: List<Song>) = ask {
        if (it.mediaItemCount == 0) play(songs, 0) else it.addMediaItems(songs.map(Items::of))
    }

    fun toggle() = ask { Util.handlePlayPauseButtonAction(it) }

    fun next() = ask { it.seekToNext() }

    fun previous() = ask { it.seekToPrevious() }

    fun seek(ms: Long) = ask { it.seekTo(ms) }

    /** Goes to another song of the queue. */
    fun jump(index: Int, play: Boolean = false) = ask {
        if (index !in 0 until it.mediaItemCount) return@ask
        it.seekToDefaultPosition(index)
        if (play) {
            if (it.playbackState == Player.STATE_IDLE) it.prepare()
            it.play()
        }
    }

    fun toggleShuffle() = ask { it.shuffleModeEnabled = !it.shuffleModeEnabled }

    fun toggleRepeat() = ask {
        it.repeatMode = when (it.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
    }

    fun move(from: Int, to: Int) = ask { it.moveMediaItem(from, to) }

    fun remove(index: Int) = ask { if (index in 0 until it.mediaItemCount) it.removeMediaItem(index) }

    /** Everything after the playing song. */
    fun clearNext() = ask { if (it.currentMediaItemIndex + 1 < it.mediaItemCount) it.removeMediaItems(it.currentMediaItemIndex + 1, it.mediaItemCount) }

    /** A file was deleted. */
    fun forget(id: Long) = ask { p -> (p.mediaItemCount - 1 downTo 0).forEach { if (Items.id(p.getMediaItemAt(it)) == id) p.removeMediaItem(it) } }
}
