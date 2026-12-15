package app.stremonino.modern

import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput

/** A sideways swipe on a phone: [prev] (to the right) or [next] (to the left); a tap still taps. */
fun Modifier.swipeSides(prev: () -> Unit, next: () -> Unit): Modifier = pointerInput(Unit) {
    var dx = 0f
    detectHorizontalDragGestures(
        onDragStart = { dx = 0f },
        onDragEnd = { if (dx < -60f) next() else if (dx > 60f) prev() },
        onDragCancel = { dx = 0f },
    ) { change, amount -> change.consume(); dx += amount }
}

/** Trailers on the Browse billboard (Settings › Browse): off unless switched on. Watched, so the setting's line shows the change. */
object HeroTrailers {
    private var v by mutableStateOf<Boolean?>(null)
    val on: Boolean get() = v ?: Shared.flag("heroTrailers").also { v = it }
    fun flip() { val n = !on; v = n; Shared.change({ Shared.putFlag("heroTrailers", n) }) { } }
}
