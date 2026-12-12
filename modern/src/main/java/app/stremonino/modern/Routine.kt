package app.stremonino.modern

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.stremiolite.Tiers

/**
 * Your routine for the Rotation (You › Watching › Routine): which tier leads each part of the day,
 * whether films wait until the afternoon, and what your occasions are called ("Together" → "With Sam").
 * Kept on this device for now.
 */
object Routine {
    var version by mutableIntStateOf(0)
        private set
    fun lead(part: String): String? = Shared.text("routine.$part").takeIf { it in Tiers.ALL }
    fun setLead(part: String, tier: String?) { Shared.putText("routine.$part", tier.orEmpty()); version++ }
    val noMorningFilms: Boolean get() = !Shared.flag("routine.filmsMorning")
    fun toggleMorningFilms() { Shared.putFlag("routine.filmsMorning", !Shared.flag("routine.filmsMorning")); version++ }
    /** An occasion's name as you call it. */
    fun name(occasion: String): String = Shared.text("routine.name.$occasion").ifBlank { Tiers.whenName(occasion) }
    fun rename(occasion: String, to: String) { Shared.putText("routine.name.$occasion", to.trim()); version++ }
}

object RoutinePage : Page()

@Composable
fun RoutineScreen(tv: Boolean) {
    @Suppress("UNUSED_VARIABLE") val v = Routine.version
    var naming by remember { mutableStateOf<String?>(null) }
    fun leadWord(part: String) = Routine.lead(part)?.let { Tiers.plural(it) + " first" } ?: ("as usual: " + Tiers.plural(Tiers.order(part, null).first()) + " first")
    fun next(part: String) {
        // Cycles: as usual, then each tier in turn.
        val now = Routine.lead(part)
        val i = if (now == null) 0 else Tiers.PICK.indexOf(now) + 1
        Routine.setLead(part, Tiers.PICK.getOrNull(i))
    }
    LazyColumn(
        Modifier.fillMaxSize().then(if (tv) Modifier else Modifier.statusBarsPadding()),
        contentPadding = PaddingValues(horizontal = Space.side(tv), vertical = Space.top(tv)),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        item(key = "top") { ScreenTop("Routine", tv, back = { Pages.back() }) }
        youNote("What comes first in the Rotation, by the time of day. Nothing is ever hidden, only put lower.")
        youSub("Times of day")
        youChoice("Mornings (5–11)", leadWord(Tiers.MORNING), tv) { next(Tiers.MORNING) }
        youChoice("Daytime (11–18)", leadWord(Tiers.DAYTIME), tv) { next(Tiers.DAYTIME) }
        youChoice("Evenings (18 on)", leadWord(Tiers.EVENING), tv) { next(Tiers.EVENING) }
        youToggle("No films in the mornings", Routine.noMorningFilms, tv) { Routine.toggleMorningFilms() }
        youSub("Occasions")
        youNote("Chosen on the Rotation banner; each lasts until the next part of the day. Give them your own names.")
        listOf(Tiers.ME, Tiers.TOGETHER, Tiers.FAMILY).forEach { o ->
            youLine(Tiers.whenName(o), Routine.name(o) + " ›", tv) { naming = o }
        }
    }
    naming?.let { o -> NameDialog("Call it", Routine.name(o)) { n -> if (n != null) Routine.rename(o, n); naming = null } }
}
