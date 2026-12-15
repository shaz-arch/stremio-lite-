@file:OptIn(ExperimentalTextApi::class)

package app.stremonino.modern

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * The colours: warm near-black, cream text and one amber accent (Classic's look, grown up), or the
 * light version of the same (warm paper, ink-brown text, a deeper amber), as You › Look says.
 */
object Ink {
    var light by androidx.compose.runtime.mutableStateOf(false)
    val ground get() = if (light) Color(0xFFF7F1E6) else Color(0xFF0E0B07)
    val raised get() = if (light) Color(0xFFFFFBF4) else Color(0xFF1A150E)
    val bar get() = if (light) Color(0xFFEFE7D9) else Color(0xFF120E09)
    val line get() = if (light) Color(0xFFD9CCB6) else Color(0xFF2E261A)
    val text get() = if (light) Color(0xFF221B11) else Color(0xFFF4EBDD)
    val dim get() = if (light) Color(0xFF6B5E4A) else Color(0xFFB3A58E)
    val green get() = if (light) Color(0xFF2E7D32) else Color(0xFF7BC67E)
    /** The Taste lab's chance for you ("For you · 92%"): a bright blue beside the amber and green. */
    val blue get() = if (light) Color(0xFF1565C0) else Color(0xFF5BB8FF)
    val amber get() = if (light) Color(0xFF9A6410) else Color(0xFFF2B53F)
    val onAmber get() = if (light) Color(0xFFFFFFFF) else Color(0xFF1A1206)
    /** A soft amber wash behind a lit card, the picked stream or the episode you're on. */
    val amberTint get() = if (light) Color(0xFFF6E6C4) else Color(0xFF2A1F0C)
    /** The page colour, see-through by [alpha]: for fading a backdrop picture into the page. */
    fun groundAt(alpha: Float) = ground.copy(alpha = alpha)
    /** A settings or list tile at rest: a faint lift that reads on the page and on a panel alike. */
    val tile get() = text.copy(alpha = if (light) 0.05f else 0.06f)
    /** The same tile with the remote on it. */
    val tileLit get() = text.copy(alpha = if (light) 0.10f else 0.13f)
    /** Marks laid over a picture (a poster's badge) stay dark with light text in both looks. */
    val scrim = Color(0xE60E0B07)
    val onScrim = Color(0xFFF4EBDD)
}

/** One weight of a bundled variable font. */
private fun weight(res: Int, w: Int) =
    Font(res, FontWeight(w), FontStyle.Normal, variationSettings = FontVariation.Settings(FontVariation.weight(w)))

/** Inter for reading, Space Grotesk for headings, JetBrains Mono for status marks (✓ ◐ ○). */
val Body = FontFamily(weight(R.font.inter, 400), weight(R.font.inter, 500), weight(R.font.inter, 600))
val Display = FontFamily(weight(R.font.space_grotesk, 500), weight(R.font.space_grotesk, 700))
val Mono = FontFamily(weight(R.font.jetbrains_mono, 400), weight(R.font.jetbrains_mono, 500))

@Composable
fun StremoninoTheme(content: @Composable () -> Unit) {
    val systemDark = androidx.compose.foundation.isSystemInDarkTheme()
    val light = when (Look.mode) { Look.LIGHT -> true; Look.DARK -> false; else -> !systemDark }
    if (Ink.light != light) Ink.light = light
    val scheme = if (light) androidx.compose.material3.lightColorScheme(
        primary = Ink.amber, onPrimary = Ink.onAmber,
        background = Ink.ground, onBackground = Ink.text,
        surface = Ink.raised, onSurface = Ink.text, onSurfaceVariant = Ink.dim,
        outline = Ink.line,
    ) else darkColorScheme(
        primary = Ink.amber, onPrimary = Ink.onAmber,
        background = Ink.ground, onBackground = Ink.text,
        surface = Ink.raised, onSurface = Ink.text, onSurfaceVariant = Ink.dim,
        outline = Ink.line,
    )
    // The status bar's icons dark on the light look, light on the dark one.
    val view = androidx.compose.ui.platform.LocalView.current
    androidx.compose.runtime.SideEffect {
        (view.context as? android.app.Activity)?.window?.let { w ->
            androidx.core.view.WindowCompat.getInsetsController(w, view).isAppearanceLightStatusBars = light
            androidx.core.view.WindowCompat.getInsetsController(w, view).isAppearanceLightNavigationBars = light
        }
    }
    MaterialTheme(
        colorScheme = scheme,
        typography = Typography(
            bodyLarge = TextStyle(fontFamily = Body, fontSize = 16.sp),
            bodyMedium = TextStyle(fontFamily = Body, fontSize = 14.sp),
            bodySmall = TextStyle(fontFamily = Body, fontSize = 12.sp),
            labelLarge = TextStyle(fontFamily = Body, fontWeight = FontWeight.SemiBold, fontSize = 14.sp),
        ),
        content = content,
    )
}
