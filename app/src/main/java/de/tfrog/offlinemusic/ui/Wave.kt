package de.tfrog.offlinemusic.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import de.tfrog.offlinemusic.Now
import de.tfrog.offlinemusic.Remote
import de.tfrog.offlinemusic.Rules
import kotlinx.coroutines.delay
import kotlin.math.max
import kotlin.math.min

/** The place in the song in ms, only kept up to date while the app is on the screen. */
@Composable
fun rememberPosition(r: Remote, now: Now): State<Long> {
    val owner = LocalLifecycleOwner.current
    return produceState(r.position(), now.entry?.key, now.playing, now.jumps, owner) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                value = r.position()
                delay(if (now.playing) 100 else 1000)
            }
        }
    }
}

/**
 * The song from left to right, tall where it's loud. Tap or drag to go somewhere else.
 * [wave] is null until the song has been read, then the bars grow out of the line.
 */
@Composable
fun WaveBar(wave: FloatArray?, position: State<Long>, length: Long, ink: Color, onSeek: (Long) -> Unit, height: Dp, modifier: Modifier = Modifier) {
    var finger by remember { mutableStateOf<Float?>(null) }
    val seek by rememberUpdatedState(onSeek)
    val total by rememberUpdatedState(length)
    val grown by animateFloatAsState(if (wave == null) 0f else 1f, tween(350), label = "wave")
    var shown by remember { mutableStateOf<FloatArray?>(null) }
    if (wave != null) shown = wave
    fun place() = finger ?: if (total <= 0) 0f else (position.value.toFloat() / total).coerceIn(0f, 1f)
    val second by remember { derivedStateOf { (place() * total).toLong() / 1000 } }

    Column(modifier) {
        Canvas(
            Modifier.fillMaxWidth().height(height)
                .semantics {
                    contentDescription = "Place in the song"
                    stateDescription = "${Rules.time(second * 1000)} of ${Rules.time(total)}"
                    progressBarRangeInfo = ProgressBarRangeInfo((second * 1000f).coerceIn(0f, max(1f, total.toFloat())), 0f..max(1f, total.toFloat()))
                    setProgress {
                        seek(it.toLong())
                        true
                    }
                }
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        if (total <= 0) return@awaitEachGesture
                        down.consume()
                        fun at(x: Float) = (x / size.width).coerceIn(0f, 1f)
                        finger = at(down.position.x)
                        while (true) {
                            val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                            finger = at(c.position.x)
                            if (c.changedToUpIgnoreConsumed()) {
                                c.consume()
                                finger?.let { seek((it * total).toLong()) }
                                break
                            }
                            c.consume()
                        }
                        finger = null
                    }
                },
        ) {
            val step = 4.dp.toPx()
            val thick = 2.5.dp.toPx()
            val low = 3.dp.toPx()
            val n = max(1, (size.width / step).toInt())
            val gap = (size.width - thick) / max(1, n - 1)
            val edge = place() * size.width
            val w = shown
            for (i in 0 until n) {
                val v = if (w == null) 0f else loudest(w, i, n) * grown
                val h = max(low, v * size.height)
                val x = i * gap
                val part = ((edge - x) / thick).coerceIn(0f, 1f)        // the bar at the current place fills up slowly
                drawRect(ink, Offset(x, (size.height - h) / 2), Size(thick, h), alpha = .38f + .62f * part)
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), Arrangement.SpaceBetween) {
            Text(Rules.time(second * 1000), color = ink, style = T.time)
            Text(Rules.time(total), color = ink, style = T.time)
        }
    }
}

/** The loudest value that falls on bar [i] of [n]. */
private fun loudest(w: FloatArray, i: Int, n: Int): Float {
    val from = i * w.size / n
    val to = min(w.size, max(from + 1, (i + 1) * w.size / n))
    var v = 0f
    for (k in from until to) v = max(v, w[k])
    return v
}
