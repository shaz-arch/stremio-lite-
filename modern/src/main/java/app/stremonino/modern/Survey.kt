package app.stremonino.modern

import androidx.compose.foundation.layout.Arrangement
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
import app.stremiolite.Taste

/**
 * The after-watch survey, in Up next's place once nothing else is showing: at a film's end, after a
 * show's first episode, at a season's end or on its latest episode. At most once a day for a title,
 * never while Autoplay carries on, and Back skips it (skipping says nothing either way).
 */
object Survey {
    class Ask(val id: String, val type: String, val name: String, val kind: Taste.Kind)
    var now by mutableStateOf<Ask?>(null)
        private set

    private val askedOn = HashMap<String, String>()
    private fun today() = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())

    /** After [w] ended: asks if it's one of the natural ends and not asked about today. */
    fun maybe(w: Watch, next: Watch?) {
        val season = { v: String -> v.split(':').let { it.getOrNull(it.size - 2) } }
        val firstEp = w.type == "series" && w.videoId.endsWith(":1:1")
        val end = w.type != "series" || firstEp || next == null || season(next.videoId) != season(w.videoId)
        if (!end) return
        val day = Shared.text("survey." + w.id)
        if (day == today() || askedOn[w.id] == today()) return
        askedOn[w.id] = today()
        Shared.putText("survey." + w.id, today())
        val f = runCatching { app.stremiolite.TitleDetails.known(w.type, w.id.substringBefore(':')) }.getOrNull()
        now = Ask(w.id, w.type, w.name, Taste.kindOf(w.type, f?.genres.orEmpty()))
        app.stremiolite.DebugLog.add("Survey: ${w.name} (${now?.kind?.name})")
    }

    fun clear() { now = null }

    fun save(a: Ask, stood: List<String>, deeper: List<String>, scale: String?, notWorked: List<String>, kept: String? = null, said: String? = null) {
        // Said outright (Loved it, It was fine), or kept in a playlist, or worked out from the answers.
        val verdict = said ?: if (kept != null) Taste.UP else Taste.verdict(stood, scale, a.kind, notWorked)
        val answers = stood.map { "stood:$it" } + deeper.map { "kind:$it" } + listOfNotNull(scale?.let { "scale:${a.kind.scale.first}=$it" }) + notWorked.map { "not:$it" } +
            listOfNotNull(kept?.let { "kept:$it" })
        if (Account.authKey != null) AccountLibrary.put(Account.authKey, Taste.with(AccountLibrary.raw(Taste.ID), a.id, a.type, a.name, verdict, answers))
        // The likes For you already reads, from the answers.
        when (verdict) {
            Taste.UP -> LikesModel.set(a.id, a.type, a.name, app.stremiolite.Likes.UP)
            Taste.DOWN -> LikesModel.set(a.id, a.type, a.name, app.stremiolite.Likes.DOWN)
        }
        app.stremiolite.DebugLog.add("Survey: ${a.name}: $verdict · " + answers.joinToString(", "))
        BespokeModel.surveyed(a.id, a.type, a.name, verdict)
        Playback.note("Thanks: noted for your suggestions")
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun SurveyBar(tv: Boolean) {
    val a = Survey.now ?: return
    if (Autoplay.next != null) return
    // How was it? first (the verdict, and for a show whether to follow it); "Tell us more" (extras) is the fuller survey.
    var step by remember(a) { mutableStateOf("keep") }
    val guess = remember(a) { PlaylistGuess.guess(a.id, a.type, runCatching { app.stremiolite.TitleDetails.known(a.type, a.id.substringBefore(':')) }.getOrNull()).first }
    var stood by remember(a) { mutableStateOf(listOf<String>()) }
    var deeper by remember(a) { mutableStateOf(listOf<String>()) }
    var notWorked by remember(a) { mutableStateOf(listOf<String>()) }
    val focus = remember(a, step) { FocusRequester() }
    val follow = stood.firstOrNull { it in a.kind.deeper }
    fun finish(scale: String?) { Survey.save(a, stood, deeper, scale, notWorked); Survey.clear() }
    PopCard(top = false, takesRemote = true, onDismiss = { Survey.clear() }) {
        LaunchedEffect(a, step) { androidx.compose.runtime.withFrameNanos { }; runCatching { focus.requestFocus() } }
        Text("YOU WATCHED · ${a.name.uppercase()}", fontFamily = Mono, fontSize = T.small, color = Ink.amber, maxLines = 1)
        when (step) {
            "keep" -> {
                // The verdict, and for a show: follow it for more (the clearest "I want more of this").
                val rec = remember(a) { WaitingModel.record() }
                var follow by remember(a) { mutableStateOf(a.type == "series" && a.id in app.stremiolite.Following.onPurpose(rec)) }
                fun done(v: String, note: String) {
                    if (a.type == "series" && follow && a.id !in app.stremiolite.Following.onPurpose(rec))
                        AccountLibrary.put(Account.authKey, app.stremiolite.Following.follow(rec, a.id, a.name, app.stremiolite.Following.SEASONS))
                    Survey.save(a, emptyList(), emptyList(), null, emptyList(), said = v); Survey.clear(); Playback.note(note)
                }
                Text("How was it?", fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.title, color = Ink.text)
                androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button("Loved it", Modifier.focusRequester(focus), primary = true) { done(Taste.UP, "${a.name}: loved") }
                    Button("It was fine") { done(Taste.MID, "${a.name}: fine") }
                    Button("Not for me") { step = "not" }
                }
                if (a.type == "series") ToolChip(if (follow) "Follow next season ✓" else "Follow next season", on = follow) { follow = !follow }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (Extras.on) Button("Tell us more", kind = Kind.Quiet) { step = "stood" }
                    Button("Skip", kind = Kind.Quiet) { Survey.clear() }
                }
            }
            "stood" -> {
                Text("What stood out?", fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.title, color = Ink.text)
                androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    a.kind.stood.forEachIndexed { i, s ->
                        ToolChip(s, on = s in stood, modifier = if (i == 0) Modifier.focusRequester(focus) else Modifier) { stood = if (s in stood) stood - s else stood + s }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button("Next", primary = true) { step = if (stood.any { it in a.kind.deeper }) "deeper" else "scale" }
                    Button("Not for me") { step = "not" }
                    Button("Skip", kind = Kind.Quiet) { Survey.clear() }
                }
            }
            "deeper" -> {
                Text("What kind of ${follow?.removePrefix("The ")?.lowercase() ?: "thing"}?", fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.title, color = Ink.text)
                androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    a.kind.deeper[follow].orEmpty().forEachIndexed { i, s ->
                        ToolChip(s, on = s in deeper, modifier = if (i == 0) Modifier.focusRequester(focus) else Modifier) { deeper = if (s in deeper) deeper - s else deeper + s }
                    }
                }
                Button("Next", primary = true) { step = "scale" }
            }
            "scale" -> {
                Text(a.kind.scale.first + "…", fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.title, color = Ink.text)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    a.kind.scale.second.forEachIndexed { i, s ->
                        Button(s, if (i == 1) Modifier.focusRequester(focus) else Modifier, primary = i == 1) { finish(s) }
                    }
                }
            }
            "not" -> {
                Text("What didn't work?", fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.title, color = Ink.text)
                androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Taste.NOT_WORKED.forEachIndexed { i, s ->
                        ToolChip(s, on = s in notWorked, modifier = if (i == 0) Modifier.focusRequester(focus) else Modifier) { notWorked = if (s in notWorked) notWorked - s else notWorked + s }
                    }
                }
                Button("Done", primary = true) { if (notWorked.isEmpty()) notWorked = listOf("Not for me"); finish(null) }
            }
        }
    }
}
