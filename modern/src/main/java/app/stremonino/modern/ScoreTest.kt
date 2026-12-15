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
 *  C: the two together;
 *  D: your tags (each scored title gives its score to each of its tags; a title is guessed from the averages
 *     of the tags it shares, the ones on few of your titles counting most).
 */
object ScoreTest {
    class Row(val name: String, val actual: Double, val a: Double?, val b: Double?, val d: Double? = null, val why: String = "", val e: Double? = null) {
        val c: Double? get() = when { a != null && b != null -> (a + b) / 2; else -> a ?: b }
    }
    class Stat(val name: String, val n: Int, val mae: Double, val within1: Int, val said8: Int, val said8Right: Int, val loved: Int, val lovedFound: Int,
               /** Of pairs you scored differently, how many it put the right way round; of your top quarter, how many it put in its own. */
               val pairs: Int = 0, val pairsRight: Int = 0, val top: Int = 0, val topFound: Int = 0)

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
        val tagsOf = ranks.associate { it.id to TagBoard.tags(it.id) }
        // Each scored title's rating: looked up now for any not kept yet (its details, as its title page would).
        val all = HomeModel.addonsNow()
        val imdb = ranks.associate { r ->
            val t = if (r.type == "movie") "movie" else "series"
            r.id to (PosterFacts.ratingValue(r.id, t) ?: runCatching {
                app.stremiolite.TitleDetails.load(all, HomeModel.metaSource(all, t, r.id), t, r.id).rating.trim().toDoubleOrNull()
                    ?.takeIf { it > 0 }?.also { app.stremiolite.Predict.merit(r.id, it.toString()) }
            }.getOrNull())
        }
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
            // D: your tags, from every other scored title.
            val board = TagBoard.board(ranks.filter { it.id != r.id }.map { it.score to tagsOf[it.id].orEmpty() })
            val d = TagBoard.guess(tagsOf[r.id].orEmpty(), board)
            // E: its IMDb rating alone, moved onto your scale (your average, plus how far it sits from your titles' average rating).
            val others = ranks.filter { it.id != r.id }
            val rated = others.mapNotNull { o -> imdb[o.id]?.let { o.score to it } }
            val e = imdb[r.id]?.takeIf { rated.size >= 3 }?.let { it - rated.map { x -> x.second }.average() + rated.map { x -> x.first }.average() }
            Row(Predicted.named(r.name, r.year), r.score, a, b, d?.first, d?.second.orEmpty(), e)
        }
    }

    fun stats(rows: List<Row>): List<Stat> = listOf<Pair<String, (Row) -> Double?>>(
        "A · Taste lab %" to { it.a }, "B · Your groups" to { it.b }, "C · A and B" to { it.c }, "D · Your tags" to { it.d }, "E · IMDb rating only" to { it.e },
    ).map { (name, f) ->
        val got = rows.mapNotNull { r -> f(r)?.let { r to it } }
        Stat(name, got.size,
            if (got.isEmpty()) 0.0 else got.map { kotlin.math.abs(it.second - it.first.actual) }.average(),
            got.count { kotlin.math.abs(it.second - it.first.actual) <= 1.0 },
            got.count { it.second >= 8.0 }, got.count { it.second >= 8.0 && it.first.actual >= 8.0 },
            got.count { it.first.actual >= 8.0 }, got.count { it.first.actual >= 8.0 && it.second >= 8.0 },
            order(got).first, order(got).second, topOf(got).first, topOf(got).second)
    }

    private fun order(got: List<Pair<Row, Double>>): Pair<Int, Int> {
        var n = 0; var right = 0.0
        for (i in got.indices) for (j in i + 1 until got.size) {
            val (x, gx) = got[i]; val (y, gy) = got[j]
            if (x.actual == y.actual) continue
            n++
            right += if (gx == gy) 0.5 else if ((gx > gy) == (x.actual > y.actual)) 1.0 else 0.0
        }
        return n to right.toInt()
    }

    private fun topOf(got: List<Pair<Row, Double>>): Pair<Int, Int> {
        if (got.size < 4) return 0 to 0
        val k = (got.size + 3) / 4
        val yours = got.sortedByDescending { it.first.actual }.take(k).map { it.first }.toSet()
        val its = got.sortedByDescending { it.second }.take(k).map { it.first }.toSet()
        return k to yours.count { it in its }
    }
}

object ScoreTestPage : Page()

@Composable
fun ScoreTestScreen(tv: Boolean) {
    val rows = ScoreTest.rows
    androidx.compose.runtime.LaunchedEffect(Unit) { if (ScoreTest.rows == null) ScoreTest.run() }
    YouList(tv, ScoreTestPage.list) {
        item { ScreenTop("Which score is right?", tv, back = { Pages.back() },
            line = "Each title you've scored is hidden in turn and guessed from the rest. A: the Taste lab's % (kind, taste map, closeness, rating, how new). B: your groups (its group, and how alike it is to that group's titles). C: A and B. D: your tags (the averages of the tags it shares with your titles). E: its IMDb rating alone, as a baseline.") }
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
                        Text("Order: put ${if (s.pairs == 0) 0 else s.pairsRight * 100 / s.pairs}% of pairs the right way round · of your top ${s.top}, put ${s.topFound} in its top ${s.top}",
                            fontFamily = Body, fontSize = T.meta, color = Ink.text)
                    }
                }
            } }
            item { Text("Each title: your score, then A · B · C · D · E", fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.title, color = Ink.text) }
            fun f(d: Double?) = d?.let { "%.1f".format(java.util.Locale.UK, it) } ?: "–"
            rows.sortedByDescending { r -> listOfNotNull(r.a, r.b, r.d, r.e).maxOfOrNull { kotlin.math.abs(it - r.actual) } ?: 0.0 }.forEach { r ->
                item(key = "r:" + r.name) { ListLine(r.name + (if (r.why.isNotEmpty()) "\nD from: " + r.why else ""), "${f(r.actual)}   ·   A ${f(r.a)}  B ${f(r.b)}  C ${f(r.c)}  D ${f(r.d)}  E ${f(r.e)}", tv) {} }
            }
        }
    }
}


/**
 * Your tags: each title you've scored gives its score to each of its tags (TMDB's genres and keywords, its
 * main people, the themes on your taste map). Each tag keeps an average and a count. A title is guessed from
 * the tags it shares: the ones on few of your titles count most (they tell titles apart), the ones on most of
 * them hardly at all (they only say your usual score), genres a little less than keywords.
 */
object TagBoard {
    class Tag(val avg: Double, val n: Int)
    class Board(val tags: Map<String, Tag>, val mean: Double, val titles: Int)

    /** A title's tags: "g:drama", "k:basketball", "p:michael jordan", "t:power". */
    fun tags(id: String): Set<String> {
        val f = app.stremiolite.Facts.known(id)
        val out = HashSet<String>()
        f?.genres?.forEach { out += "g:" + it.lowercase() }
        f?.keywords?.forEach { out += "k:" + it.lowercase() }
        (f?.people.orEmpty().take(6) + app.stremiolite.Interests.people(id).orEmpty().take(6)).forEach { out += "p:" + it.lowercase() }
        TasteSummary.themes()[id]?.split(" · ")?.forEach { if (it.isNotBlank()) out += "t:" + it.lowercase() }
        return out
    }

    fun board(scored: List<Pair<Double, Set<String>>>): Board {
        val mean = scored.map { it.first }.takeIf { it.isNotEmpty() }?.average() ?: 7.0
        val sums = HashMap<String, Pair<Double, Int>>()
        scored.forEach { (s, tags) -> tags.forEach { t -> val (a, n) = sums[t] ?: (0.0 to 0); sums[t] = (a + s) to (n + 1) } }
        // A tag from one title counts a little less than one several back up: its average is steadied
        // slightly towards your usual score (a single 10 reads as about 9.5).
        return Board(sums.mapValues { (_, v) -> Tag((v.first + 0.3 * mean) / (v.second + 0.3), v.second) }, mean, scored.size)
    }

    /** The guess for a title with these [tags], and the tags that carried it most; null with none in common. */
    fun guess(tags: Set<String>, b: Board): Pair<Double, String>? {
        val shared = tags.mapNotNull { t -> b.tags[t]?.let { t to it } }
        if (shared.isEmpty()) return null
        var sum = 0.0; var w = 0.0
        val weights = shared.map { (t, tag) ->
            val share = tag.n.toDouble() / b.titles.coerceAtLeast(1)
            val x = (1.0 / kotlin.math.sqrt(tag.n.toDouble())) * (if (share > 0.4) 0.2 else 1.0) * (if (t.startsWith("g:")) 0.5 else 1.0)
            sum += x * tag.avg; w += x
            Triple(t, tag, x)
        }
        val why = weights.sortedByDescending { it.third * kotlin.math.abs(it.second.avg - b.mean) }.take(3)
            .joinToString(", ") { it.first.substringAfter(':') + " " + "%.1f".format(java.util.Locale.UK, it.second.avg) }
        return (sum / w) to why
    }
}
