package app.stremonino.modern

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.stremiolite.AccountLibrary
import app.stremiolite.Meta
import app.stremiolite.Profile

/** Your profile on the account (core [Profile]): read, and written again when your rankings have moved on. */
object ProfileModel {
    var version by mutableStateOf(0)
        private set
    @Volatile private var writing = false

    fun written(): Profile.Written? = Profile.parse(AccountLibrary.raw(Profile.ID))

    /** Whether it should be written again: none yet (from three rankings), or three or more rankings new or changed since. */
    fun stale(): Boolean {
        val ranks = RankModel.all()
        if (ranks.size < 3) return false
        val w = written() ?: return true
        // Written the old, wordier way: written again, plainly.
        if (w.v < 4) return true
        return Profile.changes(w.from, Profile.signature(ranks)) >= 3
    }

    fun write(done: (Boolean) -> Unit = {}) {
        if (writing) return
        val key = Account.authKey ?: return
        writing = true
        val ranks = RankModel.all()
        ModernPlatform.async({ Profile.write(Shared.text("geminiKey"), AccountLibrary.raw(Profile.ID), ranks) }) { r ->
            writing = false
            val rec = r.getOrNull()
            if (rec != null) { AccountLibrary.put(key, rec); version++ }
            done(rec != null)
        }
    }

    val busy get() = writing
}

/**
 * Your profile: your groups (what links them, the titles), what runs through everything, what it's
 * noticed, and your rankings under it as the evidence. Each group can be searched on its own (More
 * like this: modern only).
 */
object ProfilePage : Page()

@Composable
fun ProfileScreen(tv: Boolean, onOpen: (Meta) -> Unit) {
    @Suppress("UNUSED_VARIABLE") val pv = ProfileModel.version
    @Suppress("UNUSED_VARIABLE") val fv0 = FactsModel.version
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val p = remember(pv) { ProfileModel.written() }
    val ranks = remember(pv) { RankModel.all() }
    val gemini = remember { Shared.text("geminiKey") }
    fun write() { busy = true; failed = false; ProfileModel.write { ok -> busy = false; failed = !ok } }
    LaunchedEffect(Unit) { if (gemini.isNotBlank() && ProfileModel.stale()) write() }
    LazyColumn(
        Modifier.fillMaxSize().then(if (tv) Modifier else Modifier.statusBarsPadding()),
        contentPadding = PaddingValues(horizontal = Space.side(tv), vertical = Space.top(tv)),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            ScreenTop("Your profile", tv, back = { Pages.back() }, line = when {
                ranks.size < 3 -> "Rank three or more titles you've watched and your profile is written from them."
                busy -> "Writing your profile from ${ranks.size} rankings…"
                p == null && gemini.isBlank() -> "The words your favourites share (with a Gemini key it's written out in full)."
                failed -> "Gemini didn't answer. Try again in a moment."
                p == null -> "Not written yet."
                else -> "Written from ${ranks.size} rankings" + (app.stremiolite.Predict.record()?.let { " · my $it" } ?: "")
            })
        }
        item {
            androidx.compose.foundation.layout.Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button("Your rankings ›", primary = ranks.size < 3) { Pages.open(RankingsPage) }
                if (ranks.size >= 3 && gemini.isNotBlank() && !busy) Button(if (p == null) "Write it" else "Write it again", kind = Kind.Quiet) { write() }
            }
        }
        // Without Gemini: the words that come up most across what you've scored 8 or more.
        if (p == null && gemini.isBlank() && ranks.size >= 3) item {
            val words = remember(pv) {
                ranks.filter { it.score >= 8 }.flatMap { app.stremiolite.Flavour.known(it.id).orEmpty().map { t -> t.lowercase() }.distinct() }
                    .groupingBy { it }.eachCount().filter { it.value >= 2 }.entries.sortedByDescending { it.value }.take(6).map { it.key }
            }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("WHAT RUNS THROUGH IT", fontFamily = Mono, fontSize = T.small, color = Ink.amber)
                Text(if (words.isEmpty()) "Rank a few more you love and the words they share show here." else words.joinToString(" · "),
                    fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.title, color = Ink.text)
            }
        }
        // Your groups: fixed kinds (Superhero, Animation, Sports documentaries…), from what you've scored.
        val kinds = GroupsModel.rows()
        if (kinds.isNotEmpty()) {
            item { Text("YOUR GROUPS", fontFamily = Mono, fontSize = T.small, color = Ink.amber, modifier = Modifier.padding(top = 6.dp)) }
            items(kinds, key = { "k:" + it.name }) { g ->
                val kc = KindColour.of(g.name)
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(kc.copy(alpha = 0.28f), Ink.raised, Ink.raised))).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(g.name, fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.title, color = Ink.text)
                    Text(g.line + "  Your average: " + "%.1f".format(java.util.Locale.UK, g.members.map { it.score }.average()), fontFamily = Body, fontSize = T.meta, color = Ink.dim)
                    Text(g.members.sortedByDescending { it.score }.joinToString(" · ") { "${it.name} ${it.shown}" }, fontFamily = Mono, fontSize = T.small, color = Ink.amber)
                    Button("More like this") { MatchesPage.picked = g.members; MatchesPage.group = g.name; Pages.open(MatchesPage) }
                }
            }
        }
        if (p != null) {
            if (p.through.isNotEmpty()) item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("WHAT RUNS THROUGH IT", fontFamily = Mono, fontSize = T.small, color = Ink.amber)
                    Text(p.through.joinToString(" · "), fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.title, color = Ink.text)
                }
            }
            if (p.noticed.isNotEmpty()) item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 6.dp)) {
                    Text("WHAT I'VE NOTICED", fontFamily = Mono, fontSize = T.small, color = Ink.amber)
                    p.noticed.forEach { Text("· $it", fontFamily = Body, fontSize = T.label, color = Ink.text) }
                }
            }
        }
    }
}
