package app.stremonino.modern

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * The opening, once per start of the app (not coming back from the player or another app):
 * the play shape and "stremo" come in warm, out of a soft amber haze; then, as "nino" slides out
 * from behind "stremo", the ring draws itself round the play anticlockwise from the top, the grey
 * filling in just behind it (the player's circle), stopping where the icon does. A phone then fades
 * into the app; a TV's logo shrinks into the menu's corner, where it becomes your initial.
 * The app loads underneath meanwhile, so it adds no wait of its own.
 */
object Opening {
    /** Played (or skipped) in this run of the app. */
    var done by mutableStateOf(false)
    /** The TV menu's initial: its box in the window, for the logo to land on (null: not on screen). */
    var initial: Rect? = null
}

private val Warm = Color(0xFFE8B25A)
private val Cream = Color(0xFFF4EBDD)
private val Ground = Color(0xFF0E0B07)
private val Grey = Color(0xFF5A5246)
private val Amber = Color(0xFFF2B53F)
/** The ring and nino's pace: eased in and out (cubic-bezier(.45,0,.25,1)). */
private val Draw = CubicBezierEasing(0.45f, 0f, 0.25f, 1f)

/** 0 before [from], 1 after [to], eased between (times in ms). */
private fun part(t: Float, from: Int, to: Int, easing: androidx.compose.animation.core.Easing = Motion.Ease): Float =
    easing.transform(((t - from) / (to - from)).coerceIn(0f, 1f))

@Composable
fun OpeningOverlay(tv: Boolean) {
    if (Opening.done) return
    // Phone: in, held, then faded into the app. TV: in, held, then the logo flies to the menu.
    val total = if (tv) 2300 else 1950
    val clock = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        clock.animateTo(total.toFloat(), tween(total, easing = LinearEasing))
        Opening.done = true
    }
    val t = clock.value
    val warm = part(t, 0, 420)
    val cool = part(t, 420, 760)
    val draw = part(t, 480, 1250, Draw)
    val fill = part(t, 560, 1330, Draw)
    val glow = part(t, 0, 500) * (1f - part(t, 1650, 2000))
    // Leaving: a phone fades the whole of it; a TV fades the name, flies the logo, then clears the ground.
    val leave = if (tv) 0f else part(t, 1650, 1950)
    val word = if (tv) 1f - part(t, 1650, 1820) else 1f
    val fly = if (tv) part(t, 1700, 2150) else 0f
    val markGone = if (tv) part(t, 2150, 2300) else 0f
    val ground = if (tv) 1f - part(t, 1750, 2200) else 1f - leave

    val density = LocalDensity.current
    val markSize = if (tv) 110.dp else 92.dp
    val font = if (tv) 46.sp else 38.sp
    val style = TextStyle(fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = font, letterSpacing = (-0.5).sp)
    val measurer = rememberTextMeasurer()
    val ninoWidth = with(density) { measurer.measure("nino", style).size.width.toDp() }
    var markAt by remember { mutableStateOf<Rect?>(null) }

    Box(
        Modifier.fillMaxSize()
            // Nothing underneath reacts to a tap while it plays.
            .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = ground }.background(Ground))
        // The warm light behind.
        Box(Modifier.size(600.dp).graphicsLayer { alpha = glow * 0.6f * (1f - leave) }
            .background(Brush.radialGradient(listOf(Amber.copy(alpha = 0.26f), Amber.copy(alpha = 0f)))))
        Row(
            Modifier.graphicsLayer {
                alpha = 1f - leave
                val s = 1f - 0.03f * leave
                scaleX = s; scaleY = s
            },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (tv) 18.dp else 14.dp),
        ) {
            // The logo: on a TV it flies to the menu's initial and shrinks to its size.
            val target = Opening.initial
            Canvas(
                Modifier.size(markSize)
                    .onGloballyPositioned { if (markAt == null) markAt = it.boundsInRoot() }
                    .blur(((1f - warm) * 6f).dp)
                    .graphicsLayer {
                        val from = markAt
                        if (tv && from != null && target != null && fly > 0f) {
                            translationX = (target.center.x - from.center.x) * fly
                            translationY = (target.center.y - from.center.y) * fly
                            val s = 1f + ((target.height * 1.3f / from.height) - 1f) * fly
                            scaleX = s; scaleY = s
                        }
                        alpha = 1f - markGone
                    },
            ) { drawMark(warm, draw, fill) }
            // stremo, then nino tucked behind it: the room for nino is kept from the start, so nothing moves.
            Row(Modifier.graphicsLayer { alpha = word }) {
                Text("stremo", style = style, color = lerp(Warm, Cream, cool),
                    modifier = Modifier.graphicsLayer { alpha = warm }.blur(((1f - warm) * 6f).dp))
                Box(Modifier.width(ninoWidth).drawWithContent { clipRect(right = size.width * draw) { this@drawWithContent.drawContent() } }) {
                    Text("nino", style = style, color = Amber, softWrap = false, maxLines = 1,
                        modifier = Modifier.graphicsLayer { translationX = -(1f - draw) * ninoWidth.toPx() * 0.4f })
                }
            }
        }
    }
}

/** The icon's mark in a square: the grey (filled to three quarters), the ring, the amber play. */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawMark(warm: Float, draw: Float, fill: Float) {
    val u = size.minDimension / 108f
    val c = Offset(size.width / 2, size.height / 2)
    // Both from the top, anticlockwise (left side first), as the player's circle fills.
    if (fill > 0f) {
        val r = 27f * u
        drawArc(Grey, -90f, -270f * fill, useCenter = true, topLeft = Offset(c.x - r, c.y - r), size = Size(r * 2, r * 2))
    }
    if (draw > 0f) {
        val r = 30f * u
        drawArc(Cream.copy(alpha = 0.85f), -90f, -360f * draw, useCenter = false, topLeft = Offset(c.x - r, c.y - r),
            size = Size(r * 2, r * 2), style = Stroke(width = 3.5f * u, cap = if (draw < 1f) StrokeCap.Round else StrokeCap.Butt))
    }
    val play = Path().apply {
        moveTo(c.x - 8f * u, c.y - 13f * u); lineTo(c.x - 8f * u, c.y + 13f * u); lineTo(c.x + 14f * u, c.y); close()
    }
    drawPath(play, Amber.copy(alpha = warm))
    drawPath(play, Amber.copy(alpha = warm), style = Stroke(width = 2.5f * u, join = StrokeJoin.Round))
}
