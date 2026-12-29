package de.tfrog.offlinemusic

import android.app.Application
import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.File

/** Everything the screens and the player share. Nothing here talks to the internet. */
class App : Application() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val store by lazy { Store(File(filesDir, "library.json"), scope) }
    val library by lazy { Library(this, scope) }
    val covers by lazy { Covers(this) }
    val waves by lazy { Waves(this) }
    val sleep = MutableStateFlow<Sleep?>(null)

    /** Short messages from the player, shown at the bottom of the screen. */
    val messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
}

val Context.app get() = applicationContext as App

/** When the music should stop on its own. */
sealed interface Sleep {
    data object AfterSong : Sleep

    /** [time] in SystemClock.elapsedRealtime */
    data class At(val time: Long) : Sleep
}
