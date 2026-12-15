package app.stremonino.modern

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.stremiolite.Predict

/**
 * Which way of guessing your score is more consistent, tested on what you've scored: each title is hidden in
 * turn and guessed from the rest, then the guess is set against the score you gave it.
 *  A: the Taste lab's % (kind, taste map, closeness, rating, how new);
 *  B: your groups (the group it's in, and how alike it is to that group's titles: genres, keywords, people);
 *  C: the two together.
 */
object ScoreTest {
    class Row(val name: String, val actual: Double, val a: Double?, val b: Double?) {
        val c: Double? get() = when { a != null && b != null -> (a + b) / 2; else -> a ?: b }
    }
    class Stat(val name: String, val n: Int, val mae: Double, val within1: Int, val said8: Int, val said8Right: Int, val loved: Int, val lovedFound: Int)

    var rows by mutableStateOf<List<Row>?>(null)
        private set
    var running by mutableStateOf(false)
        private set

    fun run() {
        if (running) return
        running = true
        ModernPlatform.async({ work() }) { r ->
            running = false
            r.getOrNull()?.let { rows = it; app.stremiolite.DebugLog.add("Score test: " + stats(it).joinToString(" · ") { s -> "${s.name} ${"%.2f".format(java.util.Locale.UK, s.mae)} off" }) }
            r.exceptionOrNull()?.let { app.stremiolite.DebugLog.add("Score test: couldn't (${it.message})") }
        }
    }

    private fun work(): List<Row> {
        val ranks = RankModel.all()
        val known = Predicted.knownNow()
        val modernFrom = ProfileModel.written()?.modernFrom ?: 0
        return ranks.map { r ->
            val k = known.filter { it.id != r.id }
            val facts = app.stremiolite.Facts.known(r.id)
            val tags = app.stremiolite.Flavour.known(r.id).orEmpty() + facts?.genres.orEmpty() + facts?.keywords.orEmpty().take(10)
            val people = (app.stremiolite.Interests.people(r.id).orEmpty() + facts?.people.orEmpty()).distinct()
            val vec = app.stremiolite.Embed.known(r.id)
            val mean = k.filter { it.weight >= 1.0 }.map { it.score }.takeIf { it.isNotEmpty() }?.average() ?: 7.0
            // A: the Taste lab's guess, with this title left out of everything it learns from.
            val a = runCatching {
                Predict.guess(r.id, tags, people, k, 0.0, vec, r.year.take(4).toIntOrNull(), Predict.merit(r.id, ""), modernFrom,
                    { id -> RankModel.of(id)?.name }, KindGate.of(r.id, facts?.genres.orEmpty(), without = r.id),
                    MapFit.part(r.id, mean, TasteSummary.fitter(r.id)))?.score
            }.getOrNull()
            // B: your groups. The group it'd be in (its kind), and its closest titles there, the closest counting most.
            val b = runCatching {
                val kind = app.stremiolite.Kinds.of(r.id) ?: return@runCatching null
                val members = ranks.filter { it.id != r.id && app.stremiolite.Kinds.of(it.id) == kind }
                if (members.isEmpty()) return@runCatching null
                val groupMean = members.map { it.score }.average()
                val near = members.mapNotNull { m -> k.firstOrNull { it.id == m.id }?.let { kn -> m to Predict.closeness(r.id, tags, people, vec, kn) } }
                    .sortedByDescending { it.second }.take(4)
                var sum = 0.5 * groupMean; var w = 0.5
                near.forEach { (m, c) -> val x = c * c * 4; sum += x * m.score; w += x }
                var g = sum / w
                near.filter { it.second >= 0.55 }.maxOfOrNull { (m, c) -> m.score - (1 - c) * 3 }?.let { if (it > g) g = it }
                g
            }.getOrNull()
            Row(Predicted.named(r.name, r.year), r.score, a, b)
        }
    }

    fun stats(rows: List<Row>): List<Stat> = listOf<Pair<String, (Row) -> Double?>>(
        "A · Taste lab %" to { it.a }, "B · Your groups" to { it.b }, "C · both" to { it.c },
    ).map { (name, f) ->
        val got = rows.mapNotNull { r -> f(r)?.let { r to it } }
        Stat(name, got.size,
            if (got.isEmpty()) 0.0 else got.map { kotlin.math.abs(it.second - it.first.actual) }.average(),
            got.count { kotlin.math.abs(it.second - it.first.actual) <= 1.0 },
            got.count { it.second >= 8.0 }, got.count { it.second >= 8.0 && it.first.actual >= 8.0 },
            got.count { it.first.actual >= 8.0 }, got.count { it.first.actual >= 8.0 && it.second >= 8.0 })
    }
}

object ScoreTestPage : Page()

@Composable
fun ScoreTestScreen(tv: Boolean) {
    val rows = ScoreTest.rows
    androidx.compose.runtime.LaunchedEffect(Unit) { if (ScoreTest.rows == null) ScoreTest.run() }
    YouList(tv, ScoreTestPage.list) {
        item { ScreenTop("Which score is right?", tv, back = { Pages.back() },
            line = "Each title you've scored is hidden in turn and guessed from the rest. A: the Taste lab's % (kind, taste map, closeness, rating, how new). B: your groups (its group, and how alike it is to that group's titles). C: both.") }
        item { ListLine(if (ScoreTest.running) "Testing…" else "Test again", "${RankModel.all().size} scored titles", tv) { ScoreTest.run() } }
        if (rows != null) {
            ScoreTest.stats(rows).forEach { s -> item(key = s.name) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(s.name, fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.title, color = Ink.text)
                    if (s.n == 0) Text("No guesses (nothing to go on)", fontFamily = Body, fontSize = T.meta, color = Ink.dim)
                    else {
                        Text("${"%.1f".format(java.util.Locale.UK, s.mae)} points off on average · ${s.within1 * 100 / s.n}% within a point · guessed ${s.n} of ${rows.size}",
                            fontFamily = Body, fontSize = T.meta, color = Ink.text)
                        Text("Said 8+: ${s.said8} times, right ${s.said8Right} (${if (s.said8 == 0) 0 else s.said8Right * 100 / s.said8}%) · of the ${s.loved} you scored 8+, found ${s.lovedFound}",
                            fontFamily = Body, fontSize = T.meta, color = Ink.dim)
                    }
                }
            } }
            item { Text("Each title: your score, then A · B · C", fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.title, color = Ink.text) }
            fun f(d: Double?) = d?.let { "%.1f".format(java.util.Locale.UK, it) } ?: "–"
            rows.sortedByDescending { r -> listOfNotNull(r.a, r.b).maxOfOrNull { kotlin.math.abs(it - r.actual) } ?: 0.0 }.forEach { r ->
                item(key = "r:" + r.name) { ListLine(r.name, "${f(r.actual)}   ·   A ${f(r.a)}  B ${f(r.b)}  C ${f(r.c)}", tv) {} }
            }
        }
    }
}
