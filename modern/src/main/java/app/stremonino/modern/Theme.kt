@file:OptIn(ExperimentalTextApi::class)

package app.stremonino.modern

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/** The mockups' colours: warm near-black, cream text, one amber accent (Classic's look, grown up). */
object Ink {
    val ground = Color(0xFF0E0B07)
    val raised = Color(0xFF1A150E)
    val bar = Color(0xFF120E09)
    val line = Color(0xFF2E261A)
    val text = Color(0xFFF4EBDD)
    val dim = Color(0xFFB3A58E)
    val amber = Color(0xFFF2B53F)
    val onAmber = Color(0xFF1A1206)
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
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Ink.amber, onPrimary = Ink.onAmber,
            background = Ink.ground, onBackground = Ink.text,
            surface = Ink.raised, onSurface = Ink.text, onSurfaceVariant = Ink.dim,
            outline = Ink.line,
        ),
        typography = Typography(
            bodyLarge = TextStyle(fontFamily = Body, fontSize = 16.sp),
            bodyMedium = TextStyle(fontFamily = Body, fontSize = 14.sp),
            bodySmall = TextStyle(fontFamily = Body, fontSize = 12.sp),
            labelLarge = TextStyle(fontFamily = Body, fontWeight = FontWeight.SemiBold, fontSize = 14.sp),
        ),
        content = content,
    )
}
