package de.tfrog.offlinemusic.ui

import android.graphics.Bitmap
import androidx.core.graphics.ColorUtils
import androidx.palette.graphics.Palette
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.pow

/** Colours that come from a cover, always dark or light enough to read what's on them. */
object Tint {
    const val WHITE = 0xFFFFFFFF.toInt()
    const val INK = 0xFF171717.toInt()
    const val GREY = 0xFF63666A.toInt()

    /** The colour one would name when asked about the cover: much of it, and not grey if there's something better. */
    fun seed(cover: Bitmap): Int {
        val b = if (cover.config == Bitmap.Config.HARDWARE) cover.copy(Bitmap.Config.ARGB_8888, false) else cover
        val swatches = Palette.from(b).maximumColorCount(16).clearFilters().generate().swatches
        val total = swatches.sumOf { it.population }.toFloat()
        return swatches.maxByOrNull { s ->
            val (_, sat, light) = s.hsl
            val strong = sat * (1 - abs(2 * light - 1))
            (s.population / total).pow(.6f) * (.12f + strong)
        }?.rgb ?: GREY
    }

    /** Songs without a cover get a quiet colour of their own, always the same for the same title. */
    fun plain(title: String): Int = ColorUtils.HSLToColor(floatArrayOf(hue(title), .24f, .33f))

    fun hue(title: String): Float = title.hashCode().mod(360).toFloat()

    /** The full colour behind the player. */
    fun field(seed: Int, dark: Boolean): Int {
        val hsl = hsl(seed)
        if (!dark && ColorUtils.calculateLuminance(seed) > .3) {
            hsl[1] = min(hsl[1], .85f)
            while (contrast(INK, rgb(hsl)) < 7.5 && hsl[2] < .97f) hsl[2] += .01f
            return rgb(hsl)
        }
        hsl[1] = min(hsl[1], if (dark) .62f else .75f)
        hsl[2] = hsl[2].coerceIn(.18f, .42f)
        while (contrast(WHITE, rgb(hsl)) < 6.5 && hsl[2] > .1f) hsl[2] -= .01f
        return rgb(hsl)
    }

    fun on(field: Int): Int = if (contrast(WHITE, field) >= contrast(INK, field)) WHITE else INK

    /** The same colour as text on the grey of the lists, or null if the cover is grey itself. */
    fun text(seed: Int, back: Int, dark: Boolean): Int? {
        val hsl = hsl(seed)
        if (hsl[1] < .12f) return null
        hsl[1] = hsl[1].coerceIn(.45f, .9f)
        hsl[2] = if (dark) hsl[2].coerceIn(.68f, .8f) else hsl[2].coerceIn(.2f, .4f)
        while (contrast(rgb(hsl), back) < 5.5 && hsl[2] in .06f..<.94f) hsl[2] += if (dark) .01f else -.01f
        return rgb(hsl)
    }

    fun contrast(a: Int, b: Int): Double = ColorUtils.calculateContrast(a, b)

    private fun hsl(c: Int) = FloatArray(3).also { ColorUtils.colorToHSL(c, it) }
    private fun rgb(hsl: FloatArray): Int = ColorUtils.HSLToColor(hsl)
}
