package app.stremonino.modern

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow

/**
 * In blue, on a title page's and Browse's header: only what your scores say, nothing guessed. "You scored 8.5"
 * for a title you've scored; for one that's close to titles you've scored, "Your kind of thing" (or "A bit like
 * ones you've scored") and, under it, the closest of them with what you gave them: "Like The Last Dance 10 ·
 * Tyson 7.5". Nothing when none are close: no scores to go on isn't a verdict. Worked out in the background.
 */
@Composable
fun ForYouTag(id: String, type: String, genres: List<String>, year: String, rating: String) {
    val tt = id.substringBefore(':')
    @Suppress("UNUSED_VARIABLE") val lv = Library.version
    var shown by remember(tt) { mutableStateOf<Pair<String, String>?>(null) }
    androidx.compose.runtime.LaunchedEffect(tt, lv) {
        shown = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            runCatching { YourSimilar.line(tt, genres) }.getOrNull()
        }
    }
    val s = shown ?: return
    Column {
        Text(s.first, fontFamily = Mono, fontWeight = FontWeight.Bold, fontSize = T.meta, color = Ink.blue, maxLines = 1)
        if (s.second.isNotEmpty()) Text(s.second, fontFamily = Body, fontSize = T.meta, color = Ink.dim, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** The titles you've scored that are closest to one, from shared tags, people and meaning. */
object YourSimilar {
    class Near(val id: String, val name: String, val score: Double, val close: Double)

    fun of(id: String, genres: List<String> = emptyList()): List<Near> {
        val facts = app.stremiolite.Facts.known(id)
        val tags = app.stremiolite.Flavour.known(id).orEmpty() + genres + facts?.genres.orEmpty() + facts?.keywords.orEmpty().take(10)
        val people = (app.stremiolite.Interests.people(id).orEmpty() + facts?.people.orEmpty()).distinct()
        val vec = app.stremiolite.Embed.known(id)
        return Predicted.knownNow().filter { it.weight >= 1.0 && it.id != id }.mapNotNull { k ->
            val r = RankModel.of(k.id) ?: return@mapNotNull null
            Near(k.id, r.name, r.score, app.stremiolite.Predict.closeness(id, tags, people, vec, k))
        }.filter { it.close >= 0.4 }.sortedByDescending { it.close }.take(3)
    }

    /** ("Your kind of thing", "Like The Last Dance 10 · Tyson 7.5"), ("You scored 8.5", ""), or null. */
    fun line(id: String, genres: List<String>): Pair<String, String>? {
        RankModel.of(id)?.let { return ("You scored " + it.shown) to "" }
        val near = of(id, genres.map { it.lowercase() })
        if (near.isEmpty()) return null
        val head = if (near.first().close >= 0.55) "Your kind of thing" else "A bit like ones you've scored"
        return head to "Like " + near.joinToString(" · ") { short(it.name) + " " + num(it.score) }
    }

    private fun short(name: String) = name.substringBefore(" (").substringBefore(": ").trim()
    private fun num(d: Double) = if (d % 1.0 == 0.0) d.toInt().toString() else "%.1f".format(java.util.Locale.UK, d)
}
