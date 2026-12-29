package de.tfrog.offlinemusic.ui

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import de.tfrog.offlinemusic.R
import de.tfrog.offlinemusic.Theme

/**
 * Quiet greys for the lists. The only strong colour is the one of the cover that's playing:
 * it fills the player ([field]) and marks the playing song ([accent]).
 */
@Immutable
data class Colors(
    val dark: Boolean,
    val back: Color,
    val panel: Color,
    val key: Color,
    val text: Color,
    val dim: Color,
    val accent: Color,
    val field: Color,
    val onField: Color,
)

private val LocalColors = staticCompositionLocalOf<Colors> { error("no colours") }
val C: Colors @Composable @ReadOnlyComposable get() = LocalColors.current

/** Buttons are flat keys with nearly sharp corners, covers are sharp like a sleeve. */
val KeyShape = RoundedCornerShape(3.dp)

/** Archivo can be made wider and narrower. Texts use a slightly narrow cut, so long titles fit. */
fun archivo(weight: Int, width: Float): Font =
    Font(R.font.archivo, FontWeight(weight), variationSettings = FontVariation.Settings(FontVariation.weight(weight), FontVariation.width(width)))

private val Archivo = FontFamily(archivo(400, 94f), archivo(500, 94f), archivo(600, 94f), archivo(700, 94f))

/** From wide to narrow, for the title in the player. */
val TitleWidths: List<FontFamily> = listOf(125f, 114f, 104f, 95f, 86f, 78f, 70f, 62f).map { FontFamily(archivo(760, it)) }

object T {
    val tab = TextStyle(fontFamily = Archivo, fontWeight = FontWeight.SemiBold, fontSize = 22.sp, lineHeight = 28.sp, letterSpacing = (-.2).sp)
    val page = TextStyle(fontFamily = Archivo, fontWeight = FontWeight.Bold, fontSize = 27.sp, lineHeight = 31.sp, letterSpacing = (-.3).sp)
    val head = TextStyle(fontFamily = Archivo, fontWeight = FontWeight.SemiBold, fontSize = 18.sp, lineHeight = 24.sp)
    val song = TextStyle(fontFamily = Archivo, fontWeight = FontWeight.Medium, fontSize = 16.sp, lineHeight = 21.sp)
    val body = TextStyle(fontFamily = Archivo, fontWeight = FontWeight.Normal, fontSize = 15.sp, lineHeight = 21.sp)
    val small = TextStyle(fontFamily = Archivo, fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 18.sp)
    val time = TextStyle(fontFamily = Archivo, fontWeight = FontWeight.Normal, fontSize = 13.sp, lineHeight = 17.sp, fontFeatureSettings = "tnum")
    val key = TextStyle(fontFamily = Archivo, fontWeight = FontWeight.Medium, fontSize = 15.sp, lineHeight = 20.sp)
}

/** [seed] is the colour of the playing cover or the one chosen in the settings, null while nothing plays. */
@Composable
fun AppTheme(theme: Theme, seed: Int?, playerOpen: Boolean, content: @Composable () -> Unit) {
    val dark = when (theme) {
        Theme.SYSTEM -> isSystemInDarkTheme()
        Theme.DARK -> true
        Theme.LIGHT -> false
    }
    val c = remember(dark, seed) {
        val back = if (dark) Color(0xFF1C1C1C) else Color(0xFFF4F4F4)
        val text = if (dark) Color(0xFFECECEC) else Color(0xFF181818)
        val field = Tint.field(seed ?: Tint.GREY, dark)
        Colors(
            dark = dark,
            back = back,
            panel = if (dark) Color(0xFF272727) else Color.White,
            key = if (dark) Color(0xFF303030) else Color(0xFFE2E2E2),
            text = text,
            dim = if (dark) Color(0xFFA8A8A8) else Color(0xFF5A5A5A),
            accent = seed?.let { Tint.text(it, back.toArgb(), dark) }?.let { Color(it) } ?: text,
            field = Color(field),
            onField = Color(Tint.on(field)),
        )
    }
    // Clock and battery have to be readable on whatever is behind them.
    val view = LocalView.current
    val darkTop = if (playerOpen) c.onField == Color.White else dark
    val darkBottom = if (seed != null) c.onField == Color.White else dark
    SideEffect {
        val window = (view.context as? Activity)?.window ?: return@SideEffect
        WindowCompat.getInsetsController(window, view).run {
            isAppearanceLightStatusBars = !darkTop
            isAppearanceLightNavigationBars = !darkBottom
        }
    }
    val scheme = if (dark) darkColorScheme() else lightColorScheme()
    CompositionLocalProvider(LocalColors provides c) {
        MaterialTheme(
            colorScheme = scheme.copy(
                primary = c.text, onPrimary = c.back, primaryContainer = c.key, onPrimaryContainer = c.text,
                secondary = c.text, onSecondary = c.back, secondaryContainer = c.key, onSecondaryContainer = c.text,
                background = c.back, onBackground = c.text, surface = c.back, onSurface = c.text, surfaceVariant = c.key, onSurfaceVariant = c.dim,
                surfaceContainerLowest = c.back, surfaceContainerLow = c.panel, surfaceContainer = c.panel, surfaceContainerHigh = c.panel, surfaceContainerHighest = c.key,
                outline = c.dim, outlineVariant = c.key,
            ),
            typography = Typography(bodyLarge = T.body, bodyMedium = T.body, labelLarge = T.key, titleLarge = T.head, headlineSmall = T.head),
            shapes = Shapes(extraSmall = KeyShape, small = KeyShape, medium = KeyShape, large = RoundedCornerShape(6.dp), extraLarge = RoundedCornerShape(6.dp)),
            content = content,
        )
    }
}
