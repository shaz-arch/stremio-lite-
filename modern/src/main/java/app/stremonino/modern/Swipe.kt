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

/**
 * The rating filter (Settings › Browse): an IMDb rating to keep to (off, 6, 6.5, 7, 7.5), and where it
 * applies: Your profile rows, Your groups rows, Your Top 10 (Taste lab), and every other catalogue
 * row, where it either hides what's under it or puts the highest first. A title whose rating isn't
 * known is kept.
 */
object RatingFilter {
    val STEPS = listOf(0.0, 6.0, 6.5, 7.0, 7.5)
    const val PROFILE = "profile"; const val GROUPS = "groups"; const val TOP = "top"; const val ALL = "all"
    var version by mutableStateOf(0)
        private set
    val min: Double get() { @Suppress("UNUSED_VARIABLE") val v = version; return Shared.text("rating.min").toDoubleOrNull() ?: 0.0 }
    fun on(where: String): Boolean { @Suppress("UNUSED_VARIABLE") val v = version; return min > 0 && Shared.text("rating.where").ifEmpty { "$PROFILE,$GROUPS,$TOP" }.split(',').contains(where) }
    fun applies(where: String): Boolean { @Suppress("UNUSED_VARIABLE") val v = version; return Shared.text("rating.where").ifEmpty { "$PROFILE,$GROUPS,$TOP" }.split(',').contains(where) }
    /** Every other row: "hide" (under the rating left out) or "sort" (highest first). */
    val allMode: String get() { @Suppress("UNUSED_VARIABLE") val v = version; return Shared.text("rating.all").ifEmpty { "hide" } }
    fun nextMin() { val i = STEPS.indexOf(min); set("rating.min", STEPS[(i + 1) % STEPS.size].toString()) }
    fun toggle(where: String) {
        val now = Shared.text("rating.where").ifEmpty { "$PROFILE,$GROUPS,$TOP" }.split(',').filter { it.isNotBlank() }.toMutableSet()
        if (!now.remove(where)) now += where
        set("rating.where", now.joinToString(",").ifEmpty { "none" })
    }
    fun flipAllMode() = set("rating.all", if (allMode == "hide") "sort" else "hide")
    private fun set(k: String, v: String) {
        Shared.putText(k, v); version++
        Shared.change({ Shared.putText(k, v) }) { }
        // Rows already showing: filtered again (add-on rows fetched again on their next showing).
        runCatching { ProfileNew.refillNow(); GroupRows.refilter(); HomeModel.rows.forEach { it.stale = true } }
    }
    fun label() = if (min <= 0) "off" else "IMDb " + (if (min % 1.0 == 0.0) min.toInt().toString() else min.toString()) + "+"

    /** A title's rating: the row's own, else TMDB's (kept facts); null when not known. */
    fun rating(m: app.stremiolite.Meta): Double? = m.rating.toDoubleOrNull()?.takeIf { it > 0 }
        ?: app.stremiolite.Predict.merit(m.id, "") ?: app.stremiolite.Facts.known(m.id)?.vote?.takeIf { it > 0 }
    fun keep(m: app.stremiolite.Meta, where: String): Boolean = !on(where) || (rating(m)?.let { it >= min } ?: true)

    /** Every other catalogue row's titles, as set: under the rating hidden, or highest first. */
    fun catalogue(l: List<app.stremiolite.Meta>): List<app.stremiolite.Meta> {
        if (!on(ALL)) return l
        return if (allMode == "sort") l.sortedByDescending { rating(it) ?: 0.0 } else l.filter { keep(it, ALL) }
    }
}
