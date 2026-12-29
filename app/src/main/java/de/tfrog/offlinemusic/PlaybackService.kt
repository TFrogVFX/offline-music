package de.tfrog.offlinemusic

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.ShuffleOrder
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.session.CommandButton
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaButtonReceiver
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Plays the music, also when the app is closed. Lock screen, headphones and the notification talk to it as well. */
@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {
    private val scope = MainScope()
    private val prefs by lazy { getSharedPreferences("player", MODE_PRIVATE) }
    private val file by lazy { File(filesDir, QUEUE) }
    private lateinit var exo: ExoPlayer
    private lateinit var session: MediaSession

    /** The order of the queue before it was shuffled. */
    private var plain = emptyList<String>()
    private var mixed = false
    private var loved = false
    private var heard = 0L
    private var counted = false
    private var failed = 0
    private var ticker: Job? = null
    private var saver: Job? = null
    private var reader: Job? = null

    override fun onCreate() {
        super.onCreate()
        exo = ExoPlayer.Builder(this, DefaultMediaSourceFactory(this, DefaultExtractorsFactory().setConstantBitrateSeekingEnabled(true)))
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true)
            .setHandleAudioBecomingNoisy(true)      // pause when the headphones are pulled out
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()
        // Shuffling really changes the order of the queue (see shuffle), so the player itself must not mix it again.
        exo.setShuffleOrder(ShuffleOrder.UnshuffledShuffleOrder(0))
        restore()
        exo.addListener(events)
        loved = isLoved()
        session = MediaSession.Builder(this, exo)
            .setCallback(callback)
            .setSessionActivity(PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java).setAction(OPEN), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            .setMediaButtonPreferences(ImmutableList.of(heart()))
            .build()
        setMediaNotificationProvider(DefaultMediaNotificationProvider(this).apply { setSmallIcon(R.drawable.i_note) })
        scope.launch { app.store.data.collectLatest { updateHeart() } }
        scope.launch { app.sleep.collectLatest { sleep(it) } }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        savePlace()
        app.scope.launch(Dispatchers.IO) { app.store.save() }
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        saver?.cancel()
        write(queue())
        savePlace()
        app.sleep.value = null
        scope.cancel()
        session.release()
        exo.release()
        super.onDestroy()
    }

    // ---- what happens in the player

    private val events = object : Player.Listener {
        override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
            // The queue must not change while the player is still telling everybody about the button.
            scope.launch {
                when (exo.shuffleModeEnabled) {
                    mixed -> Unit
                    true -> shuffle()
                    false -> unshuffle()
                }
                savePlace()
            }
        }

        override fun onRepeatModeChanged(repeatMode: Int) = savePlace()

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            heard = 0
            counted = false
            updateHeart()
            savePlace()
            if (exo.playWhenReady) readWaves()
        }

        override fun onTimelineChanged(timeline: Timeline, reason: Int) {
            if (reason == Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED) saveSoon()
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (isPlaying) {
                failed = 0
                readWaves()
            } else {
                savePlace()
            }
            ticker?.cancel()
            ticker = if (isPlaying) scope.launch { tick() } else null
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM) app.sleep.value = null
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_ENDED && app.sleep.value == Sleep.AfterSong) app.sleep.value = null
        }

        override fun onPlayerError(error: PlaybackException) {
            Log.w(TAG, "can't play ${exo.currentMediaItem?.mediaId}", error)
            app.messages.tryEmit("Can't play ${exo.currentMediaItem?.mediaMetadata?.title ?: "this file"}")
            scope.launch {
                if (exo.playWhenReady && ++failed < 5 && exo.hasNextMediaItem()) {
                    exo.seekToNextMediaItem()
                    exo.prepare()
                } else {
                    exo.pause()
                }
            }
        }
    }

    /** Reads the waveform of this song and the next one ahead, so the player can show them right away. */
    private fun readWaves() {
        reader?.cancel()
        reader = scope.launch {
            delay(300)
            for (i in listOf(exo.currentMediaItemIndex, exo.nextMediaItemIndex)) {
                if (i in 0 until exo.mediaItemCount) exo.getMediaItemAt(i).let { app.waves.of(Items.id(it), Items.ref(it).duration) }
            }
        }
    }

    /** Counts a song as played after half a minute and remembers the place in it. */
    private suspend fun tick() {
        while (true) {
            delay(STEP)
            heard += STEP
            val half = exo.duration.takeIf { it > 0 }?.div(2) ?: Long.MAX_VALUE
            if (!counted && heard >= minOf(30_000L, half)) {
                counted = true
                exo.currentMediaItem?.let { item -> app.store.change { it.played(Items.ref(item).path, System.currentTimeMillis()) } }
            }
            savePlace()
        }
    }

    private suspend fun sleep(s: Sleep?) {
        exo.pauseAtEndOfMediaItems = s == Sleep.AfterSong
        exo.volume = 1f
        if (s !is Sleep.At) return
        delay((s.time - FADE - SystemClock.elapsedRealtime()).coerceAtLeast(0))
        if (exo.isPlaying) for (i in 40 downTo 1) {
            exo.volume = i / 40f
            delay(FADE / 40)
        }
        exo.pause()
        delay(300)
        app.sleep.value = null      // this also sets the volume back
    }

    // ---- shuffle: the playing song goes first, all others follow in a new order

    private fun items(): List<MediaItem> = List(exo.mediaItemCount) { exo.getMediaItemAt(it) }

    private fun shuffle() {
        mixed = true
        val all = items()
        if (all.isEmpty()) return
        plain = all.map { it.mediaId }
        val at = exo.currentMediaItemIndex
        around(at, emptyList(), all.filterIndexed { i, _ -> i != at }.shuffled())
    }

    private fun unshuffle() {
        mixed = false
        val all = items()
        if (all.isEmpty()) return
        val rank = plain.withIndex().associate { it.value to it.index }
        val order = all.indices.sortedBy { rank[all[it].mediaId] ?: Int.MAX_VALUE }
        val at = exo.currentMediaItemIndex
        val pos = order.indexOf(at)
        around(at, order.take(pos).map { all[it] }, order.drop(pos + 1).map { all[it] })
    }

    /** Puts new songs before and after the playing one, without a break in the sound. */
    private fun around(at: Int, before: List<MediaItem>, after: List<MediaItem>) {
        if (at + 1 < exo.mediaItemCount) exo.removeMediaItems(at + 1, exo.mediaItemCount)
        if (at > 0) exo.removeMediaItems(0, at)
        if (before.isNotEmpty()) exo.addMediaItems(0, before)
        if (after.isNotEmpty()) exo.addMediaItems(after)
    }

    // ---- requests from the app, the lock screen and headphones

    private val callback = object : MediaSession.Callback {
        override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult =
            MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                .setAvailableSessionCommands(MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon().add(HEART).build())
                .setMediaButtonPreferences(ImmutableList.of(heart()))
                .build()

        override fun onSetMediaItems(
            mediaSession: MediaSession, controller: MediaSession.ControllerInfo, mediaItems: List<MediaItem>, startIndex: Int, startPositionMs: Long,
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
            if (mediaItems.any { it.localConfiguration == null }) return Futures.immediateFailedFuture(UnsupportedOperationException())
            plain = mediaItems.map { it.mediaId }
            mixed = exo.shuffleModeEnabled
            if (!mixed || startIndex !in mediaItems.indices) {
                return Futures.immediateFuture(MediaSession.MediaItemsWithStartPosition(mediaItems, startIndex, startPositionMs))
            }
            val order = listOf(mediaItems[startIndex]) + mediaItems.filterIndexed { i, _ -> i != startIndex }.shuffled()
            return Futures.immediateFuture(MediaSession.MediaItemsWithStartPosition(order, 0, startPositionMs))
        }

        /** Play on headphones or in the notification after the app was closed: the last queue is already back, see restore. */
        override fun onPlaybackResumption(
            mediaSession: MediaSession, controller: MediaSession.ControllerInfo, isForPlayback: Boolean,
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
            val all = items()
            if (all.isEmpty()) return Futures.immediateFailedFuture(UnsupportedOperationException())
            return Futures.immediateFuture(MediaSession.MediaItemsWithStartPosition(all, exo.currentMediaItemIndex, exo.currentPosition))
        }

        override fun onCustomCommand(
            session: MediaSession, controller: MediaSession.ControllerInfo, customCommand: SessionCommand, args: Bundle,
        ): ListenableFuture<SessionResult> {
            if (customCommand.customAction != HEART.customAction) return super.onCustomCommand(session, controller, customCommand, args)
            exo.currentMediaItem?.let { item -> app.store.change { it.toggleFavorite(Items.ref(item)) } }
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }
    }

    // ---- the heart in the notification and on the lock screen

    private fun isLoved() = exo.currentMediaItem?.let { app.store.data.value.isFavorite(Items.ref(it)) } == true

    private fun heart(): CommandButton = CommandButton.Builder(if (loved) CommandButton.ICON_HEART_FILLED else CommandButton.ICON_HEART_UNFILLED)
        .setDisplayName(if (loved) "Remove from favorites" else "Add to favorites")
        .setSessionCommand(HEART)
        .build()

    private fun updateHeart() {
        val now = isLoved()
        if (now == loved) return
        loved = now
        session.setMediaButtonPreferences(ImmutableList.of(heart()))
    }

    // ---- the queue is kept for the next start

    private fun saveSoon() {
        saver?.cancel()
        saver = scope.launch {
            delay(800)
            val text = queue()
            withContext(Dispatchers.IO) { write(text) }
        }
    }

    private fun queue(): String? {
        val all = items()
        if (all.isEmpty()) return null
        val rank = plain.withIndex().associate { it.value to it.index }
        val songs = JSONArray()
        all.forEach { songs.put(Items.json(it).put("rank", rank[it.mediaId] ?: Int.MAX_VALUE)) }
        return JSONObject().put("songs", songs).toString()
    }

    private fun write(text: String?) {
        if (text == null) {
            file.delete()
            return
        }
        val tmp = File(file.path + ".new")
        runCatching {
            tmp.writeText(text)
            check(tmp.renameTo(file))
        }.onFailure { Log.e(TAG, "can't save the queue", it) }
    }

    private fun savePlace() {
        val item = exo.currentMediaItem
        prefs.edit()
            .putInt("index", exo.currentMediaItemIndex)
            .putString("path", item?.let { Items.ref(it).path })
            .putLong("at", if (exo.playbackState == Player.STATE_ENDED) 0 else exo.currentPosition)
            .putBoolean("shuffle", exo.shuffleModeEnabled)
            .putInt("repeat", exo.repeatMode)
            .apply()
    }

    private fun restore() {
        exo.repeatMode = prefs.getInt("repeat", Player.REPEAT_MODE_OFF)
        mixed = prefs.getBoolean("shuffle", false)
        exo.shuffleModeEnabled = mixed
        if (!file.exists()) return
        runCatching {
            val songs = JSONObject(file.readText()).getJSONArray("songs")
            val all = List(songs.length()) { Items.of(songs.getJSONObject(it)) }
            if (all.isEmpty()) return
            plain = all.indices.sortedBy { songs.getJSONObject(it).optInt("rank", Int.MAX_VALUE) }.map { all[it].mediaId }
            val path = prefs.getString("path", null)
            val index = prefs.getInt("index", 0).takeIf { it in all.indices && Items.ref(all[it]).path == path }
                ?: all.indexOfFirst { Items.ref(it).path == path }.coerceAtLeast(0)
            exo.setMediaItems(all, index, prefs.getLong("at", 0).coerceAtLeast(0))
        }.onFailure { Log.e(TAG, "can't read the queue", it) }
    }

    companion object {
        const val QUEUE = "queue.json"
        const val OPEN = "de.tfrog.offlinemusic.PLAYER"
        private const val TAG = "PlaybackService"
        private const val STEP = 5_000L
        private const val FADE = 8_000L
        private val HEART = SessionCommand("heart", Bundle.EMPTY)
    }
}

/** The play button on headphones. Without a last queue there is nothing to start. */
@OptIn(UnstableApi::class)
class ButtonReceiver : MediaButtonReceiver() {
    override fun shouldStartForegroundService(context: Context, intent: Intent): Boolean = File(context.filesDir, PlaybackService.QUEUE).exists()
}
