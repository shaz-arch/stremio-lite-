package app.stremonino.modern

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.stremiolite.Meta
import app.stremiolite.Tiers

/**
 * Browse opens on your tiers for now (above the rest of the rows, once titles have a tier): "Mains for
 * Friday evening", the tiers that suit now in their order, then "Samples for now", like the lead tier's.
 * A stand-in add-on as [ForYouRows]: nothing is fetched from it; See all opens the lead tier's page.
 */
object NowRows {
    val addon = app.stremiolite.Addon(
        "stremonino.now", false, "Stremonino", "1", "https://stremonino.local/now/manifest.json",
        listOf("movie", "series"), listOf("catalog"), emptyList(),
    )
    private val made = HashMap<String, PosterRow>()
    private fun row(id: String, title: String, tag: String) = made.getOrPut("$id|$title") {
        PosterRow(addon, app.stremiolite.Addon.Catalog("all", id, title, emptyList()), title, tag)
    }

    /** The two rows for now (none without tiers); their posters filled here. */
    fun rows(): List<PosterRow> {
        val all = TiersModel.all()
        if (all.isEmpty()) return emptyList()
        val n = TiersModel.now()
        val occ = TiersModel.occasion
        val order = Tiers.order(n.part, occ, Routine.lead(n.part))
        val lead = order.first()
        val skipFilms = n.part == Tiers.MORNING && occ == null && Routine.noMorningFilms
        val fit = all.filter { TiersModel.playable(it) && Tiers.suits(it, n.part, n.weekend, occ) && !(skipFilms && it.type == "movie") }
            .sortedBy { order.indexOf(it.tier) }
        val first = row("now-$lead", Tiers.plural(lead) + " for " + (occ?.let { Routine.name(it) } ?: n.label.lowercase()).replaceFirstChar { it.uppercase() }, "your tiers, for now")
        // Only when what's in it has changed (this runs while Browse is laid out).
        val want = fit.take(20)
        if (first.items?.map { it.id } != want.map { it.id })
            first.items = want.map { Meta(it.id, it.type, it.name, "", "", "", emptyList(), "", poster = Library.poster(it.id)) }
        val samples = row("now-samples-$lead", "Samples for now", "like your " + Tiers.plural(lead).lowercase())
        if (samples.items == null && !samples.loading) {
            samples.loading = true
            val seeds = all.filter { it.tier == lead }.map { ListSuggest.Seed(it.id, it.type, it.name) }
            ModernPlatform.async({ ListSuggest.find(seeds, all.mapTo(HashSet()) { it.id }, 15) }) { r ->
                samples.loading = false
                samples.items = r.getOrNull().orEmpty().filter { !(skipFilms && it.type == "movie") }
                    .map { Meta(it.id, it.type, it.name, it.year, "", "", emptyList(), "", poster = Library.poster(it.id)) }
            }
        }
        return listOfNotNull(first.takeIf { !it.items.isNullOrEmpty() }, samples.takeIf { !it.items.isNullOrEmpty() })
    }

    /** The tier a row's See all opens ("now-mains" → main). */
    fun tierOf(catalogId: String) = catalogId.removePrefix("now-samples-").removePrefix("now-").takeIf { it in Tiers.ALL } ?: Tiers.STAPLE
}

/**
 * "Can't decide?": a few minutes on Browse without playing anything, a small card asks three quick
 * things (how much attention, how long, light or weighty) and ends in three picks from your tiers to
 * play now. Once a visit; Back closes it. Its answers are kept with your taste for later.
 */
object CantDecide {
    var open by mutableStateOf(false)
    var shownThisVisit = false
}

@Composable
fun CantDecideCard(onOpen: (Meta) -> Unit) {
    if (!CantDecide.open) return
    var step by remember { mutableStateOf(0) }
    var attention by remember { mutableStateOf("") }
    var length by remember { mutableStateOf("") }
    var mood by remember { mutableStateOf("") }
    val focus = remember(step) { FocusRequester() }
    PopCard(top = true, takesRemote = true, onDismiss = { CantDecide.open = false }) {
        LaunchedEffect(step) { androidx.compose.runtime.withFrameNanos { }; runCatching { focus.requestFocus() } }
        Text("CAN'T DECIDE?", fontFamily = Mono, fontSize = T.small, color = Ink.amber)
        @Composable fun Choices(q: String, options: List<String>, pick: (String) -> Unit) {
            Text(q, fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.title, color = Ink.text)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                options.forEachIndexed { i, o -> Button(o, if (i == 0) Modifier.focusRequester(focus) else Modifier, primary = i == 0) { pick(o) } }
            }
        }
        when (step) {
            0 -> Choices("How much attention have you got?", listOf("Half-watching", "Properly")) { attention = it; step = 1 }
            1 -> Choices("How long?", listOf("An episode", "A film", "Either")) { length = it; step = 2 }
            2 -> Choices("Something…", listOf("Light", "With some weight")) { mood = it; step = 3 }
            else -> {
                val order = when {
                    attention == "Half-watching" -> listOf(Tiers.STAPLE, Tiers.TASTER, Tiers.SPECIALITY, Tiers.MAIN)
                    mood == "Light" -> listOf(Tiers.TASTER, Tiers.STAPLE, Tiers.MAIN, Tiers.SPECIALITY)
                    else -> listOf(Tiers.SPECIALITY, Tiers.MAIN, Tiers.TASTER, Tiers.STAPLE)
                }
                val picks = TiersModel.all().filter { TiersModel.playable(it) }
                    .filter { when (length) { "An episode" -> it.type == "series"; "A film" -> it.type == "movie"; else -> true } }
                    .sortedBy { order.indexOf(it.tier) }.take(3)
                app.stremiolite.DebugLog.add("Can't decide: $attention · $length · $mood → " + picks.joinToString(", ") { it.name })
                Text(if (picks.isEmpty()) "Nothing in your tiers fits that. Give more titles a tier (Survey, on a title page)." else "Try one of these",
                    fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.title, color = Ink.text)
                picks.forEachIndexed { i, e ->
                    Button(e.name + "  ·  " + Tiers.name(e.tier), Modifier.fillMaxWidth().then(if (i == 0) Modifier.focusRequester(focus) else Modifier), primary = i == 0) {
                        CantDecide.open = false
                        onOpen(Meta(e.id, e.type, e.name, "", "", "", emptyList(), "", poster = Library.poster(e.id)))
                    }
                }
                Button("Close", kind = Kind.Quiet) { CantDecide.open = false }
            }
        }
    }
}
