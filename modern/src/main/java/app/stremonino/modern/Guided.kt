package app.stremonino.modern

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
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
import app.stremiolite.AccountLibrary
import app.stremiolite.GuidedRank
import org.json.JSONArray
import org.json.JSONObject

/**
 * What made a score stand apart from IMDb's (core GuidedRank): your answers, kept on the account so every
 * device has them. They're yours to see with the score; nothing guesses from them yet.
 */
object WhyModel {
    const val ID = "stremiolite:why"

    /** [gap]: 1 liked more than most, -1 less. */
    class Why(val gap: Int, val answers: List<String>)

    private fun all(): JSONObject = runCatching {
        JSONObject(JSONObject(AccountLibrary.raw(ID) ?: return JSONObject()).optString("name").ifEmpty { "{}" })
    }.getOrDefault(JSONObject())

    fun of(id: String): Why? = runCatching {
        val o = all().optJSONObject(id.substringBefore(':')) ?: return null
        val a = o.optJSONArray("a") ?: return null
        Why(o.optInt("g"), (0 until a.length()).map { a.optString(it) })
    }.getOrNull()

    private fun save(o: JSONObject) {
        val base = AccountLibrary.raw(ID)?.let { runCatching { JSONObject(it) }.getOrNull() } ?: app.stremiolite.Sync.newItem(ID, "other", "{}")
        AccountLibrary.put(Account.authKey, base.put("name", o.toString()).put("removed", true).put("temp", false)
            .put("_mtime", app.stremiolite.Sync.iso(System.currentTimeMillis())))
    }

    fun set(id: String, gap: Int, answers: List<String>) =
        save(all().put(id.substringBefore(':'), JSONObject().put("g", gap).put("a", JSONArray(answers)).put("at", System.currentTimeMillis())))

    fun remove(id: String) { val o = all(); if (o.has(id.substringBefore(':'))) { o.remove(id.substringBefore(':')); save(o) } }

    /** "What did it for you: the animation, the story" */
    fun line(id: String): String? = of(id)?.takeIf { it.answers.isNotEmpty() }?.let { w ->
        (if (w.gap > 0) "What did it for you: " else "What put you off: ") + w.answers.joinToString(", ") { it.replaceFirst("The ", "the ") }
    }

    /** Which way to ask after a score of [score]: 0 when it's about what everyone gave it, or it's been answered that way already. */
    fun ask(id: String, type: String, score: Double): Int {
        val imdb = PosterFacts.ratingValue(id, if (type == "movie") "movie" else "series")
        val g = GuidedRank.gap(score, imdb)
        val had = of(id)
        // It moved back in line with everyone, or to the other side: the old answer no longer fits.
        if (had != null && had.gap != g) remove(id)
        return if (had != null && had.gap == g) 0 else g
    }

    fun choices(id: String, gap: Int): List<String> {
        val f = app.stremiolite.Facts.known(id.substringBefore(':'))
        val shelves = f?.let { app.stremiolite.Alike.shelves(it.genres, it.keywords, it.name, it.about, it.cert, it.lang) }.orEmpty()
        return GuidedRank.choices(gap, f?.genres.orEmpty(), f?.keywords.orEmpty(), shelves, f?.makers.orEmpty())
    }
}

/** The one question after a score that stands apart: as many answers as fit, then Done; Skip says nothing. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun WhyQuestion(id: String, gap: Int, done: () -> Unit) {
    val choices = remember(id, gap) { WhyModel.choices(id, gap) }
    var picked by remember(id, gap) { mutableStateOf(listOf<String>()) }
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { androidx.compose.runtime.withFrameNanos { }; runCatching { first.requestFocus() } }
    Text(GuidedRank.question(gap), fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.title, color = Ink.text)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        choices.forEachIndexed { i, c ->
            ToolChip(c, on = c in picked, modifier = if (i == 0) Modifier.focusRequester(first) else Modifier) { picked = if (c in picked) picked - c else picked + c }
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Button("Done", primary = true) { if (picked.isNotEmpty()) WhyModel.set(id, gap, picked); done() }
        Button("Skip", kind = Kind.Quiet) { done() }
    }
}
