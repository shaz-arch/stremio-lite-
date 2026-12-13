package app.stremonino.modern

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.stremiolite.AccountLibrary
import app.stremiolite.Meta
import app.stremiolite.Rankings

/** Your rankings on the account: read, scored, placed (core [Rankings]). */
object RankModel {
    fun all(): List<Rankings.Rank> = Rankings.parse(AccountLibrary.raw(Rankings.ID))
    fun of(id: String) = all().firstOrNull { it.id == id }

    /**
     * Scores [id]; the score also counts for your taste (8 and up as loved, 6 to 7.5 fine, under 6 not for you),
     * so threads and chances follow your rankings.
     */
    fun score(id: String, type: String, name: String, score: Double, year: String = "") {
        val key = Account.authKey ?: return
        AccountLibrary.put(key, Rankings.set(AccountLibrary.raw(Rankings.ID), id, type, name, score, year))
        val verdict = when (Rankings.level(Rankings.clamp(score))) { "loved" -> app.stremiolite.Taste.UP; "into" -> app.stremiolite.Taste.MID; else -> app.stremiolite.Taste.DOWN }
        AccountLibrary.put(key, app.stremiolite.Taste.with(AccountLibrary.raw(app.stremiolite.Taste.ID), id, type, name, verdict, listOf("score:" + Rankings.clamp(score))))
        LikesModel.set(id, type, name, if (verdict == app.stremiolite.Taste.DOWN) app.stremiolite.Likes.DOWN else null)
        FlavourModel.want(listOf(app.stremiolite.Flavour.Title(id, name, year, type)))
        app.stremiolite.DebugLog.add("Ranked: $name ${Rankings.clamp(score)}")
    }

    fun place(r: Rankings.Rank, than: Rankings.Rank, better: Boolean) {
        val key = Account.authKey ?: return
        AccountLibrary.put(key, Rankings.place(AccountLibrary.raw(Rankings.ID), r.id, r.type, r.name, r.score, r.year, than, better))
    }

    fun remove(id: String) { Account.authKey?.let { AccountLibrary.put(it, Rankings.remove(AccountLibrary.raw(Rankings.ID), id)) } }

    /** Scored the same (or half a point either side) as [r]: the one to compare it with. */
    fun neighbour(r: Rankings.Rank): Rankings.Rank? =
        all().filter { it.id != r.id && it.type == r.type && kotlin.math.abs(it.score - r.score) <= 0.5 }.minByOrNull { kotlin.math.abs(it.score - r.score) }

    /** Its year, when the details are known. */
    fun yearOf(type: String, id: String): String = runCatching { app.stremiolite.TitleDetails.known(type, id.substringBefore(':'))?.year?.take(4) }.getOrNull().orEmpty()
}

/**
 * The score dial: out of 10 in halves. On the stick, Left and Right move it (OK does what [ok] says);
 * on a phone, − and +.
 */
@Composable
fun ScoreDial(value: Double, onChange: (Double) -> Unit, tv: Boolean, focus: FocusRequester? = null, ok: (() -> Unit)? = null) {
    val ring = rememberFocus()
    val shape = RoundedCornerShape(14.dp)
    fun move(by: Double) = onChange(Rankings.clamp(value + by))
    val shown = if (value % 1.0 == 0.0) value.toInt().toString() else value.toString()
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        if (!tv) Button("−") { move(-0.5) }
        Row(Modifier.then(if (focus != null) Modifier.focusRequester(focus) else Modifier).focusLook(ring, shape).clip(shape).background(Ink.raised)
            .onPreviewKeyEvent { k ->
                if (k.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (k.key) {
                    Key.DirectionLeft -> { move(-0.5); true }
                    Key.DirectionRight -> { move(0.5); true }
                    Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> { ok?.invoke(); ok != null }
                    else -> false
                }
            }.focusable().padding(horizontal = 22.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (tv) Text("‹", fontFamily = Display, fontSize = T.title, color = Ink.dim)
            Text(shown, fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.heading, color = Ink.amber, modifier = Modifier.width(64.dp))
            Text("/ 10", fontFamily = Mono, fontSize = T.meta, color = Ink.dim)
            if (tv) Text("›", fontFamily = Display, fontSize = T.title, color = Ink.dim)
        }
        if (!tv) Button("+") { move(0.5) }
    }
}

/** Scoring one title: the dial, then (if something's scored about the same) better, about the same, or worse. */
@Composable
fun ScoreTitle(id: String, type: String, name: String, year: String, tv: Boolean, autoFocus: Boolean = true, done: () -> Unit) {
    val had = remember(id) { RankModel.of(id) }
    var score by remember(id) { mutableStateOf(had?.score ?: 7.0) }
    var comparing by remember(id) { mutableStateOf<Pair<Rankings.Rank, Rankings.Rank>?>(null) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(comparing == null) { if (autoFocus || comparing != null) { androidx.compose.runtime.withFrameNanos { }; runCatching { focus.requestFocus() } } }
    val c = comparing
    if (c == null) {
        Text("Your score for $name", fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.title, color = Ink.text)
        fun save() {
            RankModel.score(id, type, name, score, year.ifEmpty { RankModel.yearOf(type, id) })
            val me = RankModel.of(id)
            val n = me?.let { RankModel.neighbour(it) }
            if (me != null && n != null) comparing = me to n else done()
        }
        ScoreDial(score, { score = it }, tv, focus) { save() }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button("Save", primary = true) { save() }
            if (had != null) Button("Take it off your rankings", kind = Kind.Quiet) { RankModel.remove(id); done() }
        }
    } else {
        val (me, n) = c
        Text("Compared with ${n.name} (${n.shown})?", fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.title, color = Ink.text)
        Text("So your rankings sit right against each other.", fontFamily = Body, fontSize = T.meta, color = Ink.dim)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button("Better", Modifier.focusRequester(focus), primary = true) {
                if (n.score > me.score) RankModel.score(id, type, name, n.score, me.year)
                RankModel.of(id)?.let { RankModel.place(it, n, true) }; done()
            }
            Button("About the same") { if (n.score != me.score) RankModel.score(id, type, name, n.score, me.year); done() }
            Button("Worse") {
                if (n.score < me.score) RankModel.score(id, type, name, n.score, me.year)
                RankModel.of(id)?.let { RankModel.place(it, n, false) }; done()
            }
        }
    }
}

/** Your rankings: everything you've scored, best first; sorted or grouped your way; matches from a few of them. */
object RankingsPage : Page()

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun RankingsScreen(tv: Boolean, onOpen: (Meta) -> Unit) {
    @Suppress("UNUSED_VARIABLE") val lv = Library.version
    var ver by remember { mutableStateOf(0) }
    val all = remember(ver, lv) { RankModel.all() }
    var sort by remember { mutableStateOf("rank") }   // rank, newest, oldest, theme
    var kind by remember { mutableStateOf("") }       // "", movie, series
    var picking by remember { mutableStateOf(false) }
    var picked by remember { mutableStateOf(setOf<String>()) }
    var open by remember { mutableStateOf<Rankings.Rank?>(null) }
    var adding by remember { mutableStateOf(false) }
    open?.let { r ->
        PanelShell("${r.name}" + (if (r.year.isNotEmpty()) " (${r.year})" else ""), "Your score ${r.shown}", { open = null }) {
            ScoreTitle(r.id, r.type, r.name, r.year, tv) { open = null; ver++ }
            Button("Open the title", Modifier.fillMaxWidth(), kind = Kind.Quiet) { open = null; onOpen(Meta(r.id, r.type, r.name, r.year, "", "", emptyList(), "", poster = Library.poster(r.id))) }
        }
    }
    if (adding) { RankSomething(tv) { adding = false; ver++ }; return }
    val shown = all.filter { kind.isEmpty() || it.type == kind }.let { l ->
        when (sort) {
            "newest" -> l.sortedByDescending { it.year }
            "oldest" -> l.sortedBy { it.year.ifEmpty { "9999" } }
            else -> l
        }
    }
    val groups: List<Pair<String, List<Rankings.Rank>>> = if (sort == "theme")
        shown.groupBy { app.stremiolite.Flavour.known(it.id)?.firstOrNull()?.replaceFirstChar { c -> c.uppercase() } ?: "Not described yet" }
            .entries.sortedByDescending { e -> e.value.maxOf { it.score } }.map { it.key to it.value }
    else listOf("" to shown)
    LazyColumn(
        Modifier.fillMaxSize().then(if (tv) Modifier else Modifier.statusBarsPadding()),
        contentPadding = PaddingValues(horizontal = Space.side(tv), vertical = Space.top(tv)),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                ScreenTop("Your rankings", tv, back = { Pages.back() },
                    line = if (all.isEmpty()) "Score what you've watched, out of 10. It's your own record, and what you rank highly is what Stremonino looks for more of."
                    else "${all.size} ranked · " + all.count { it.score >= 8 } + " at 8 or more")
                androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button("Rank something you've seen", primary = all.isEmpty()) { adding = true }
                    if (all.size >= 2) Button(if (picking) "Find matches (${picked.size})" else "Find matches", primary = picking && picked.isNotEmpty()) {
                        if (!picking) { picking = true; picked = emptySet() }
                        else if (picked.isNotEmpty()) { MatchesPage.picked = all.filter { it.id in picked }; picking = false; Pages.open(MatchesPage) }
                        else picking = false
                    }
                }
                if (picking) Text("Pick the titles to match (the ones that are your kind of thing), then Find matches.", fontFamily = Body, fontSize = T.meta, color = Ink.amber)
                androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("rank" to "By score", "newest" to "Newest", "oldest" to "Oldest", "theme" to "By theme").forEach { (k, l) -> ToolChip(l, on = sort == k) { sort = k } }
                    listOf("" to "All", "movie" to "Films", "series" to "Shows").forEach { (k, l) -> ToolChip(l, on = kind == k) { kind = k } }
                }
            }
        }
        groups.forEach { (head, list) ->
            if (head.isNotEmpty()) item(key = "h:$head") { Text(head, fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.body, color = Ink.dim, modifier = Modifier.padding(top = 10.dp)) }
            items(list, key = { head + it.id }) { r ->
                val place = all.filter { it.type == r.type }.indexOfFirst { it.id == r.id } + 1
                val on = r.id in picked
                Button((if (picking) (if (on) "✓  " else "○  ") else "#$place  ") + r.name + (if (r.year.isNotEmpty()) " (${r.year})" else "") + "   " + r.shown,
                    Modifier.fillMaxWidth(), primary = on) {
                    if (picking) picked = if (on) picked - r.id else picked + r.id else open = r
                }
            }
        }
    }
}

/** Rank something you've seen: from what you've watched (not ranked yet), or a search. */
@Composable
private fun RankSomething(tv: Boolean, done: () -> Unit) {
    val key = remember { Shared.text("tmdbKey") }
    var query by remember { mutableStateOf("") }
    var found by remember { mutableStateOf<List<app.stremiolite.ForYou.Pick>?>(null) }
    var scoring by remember { mutableStateOf<app.stremiolite.ForYou.Pick?>(null) }
    val ranked = remember { RankModel.all().mapTo(HashSet()) { it.id } }
    val watched = remember {
        AccountLibrary.infos().filter { (it.type == "movie" || it.type == "series") && (it.lastWatched > 0 || it.filmWatched) && it.id !in ranked }
            .sortedByDescending { it.lastWatched }.take(40).map { app.stremiolite.ForYou.Pick(it.id, it.type, it.name, "") }
    }
    scoring?.let { p ->
        PanelShell(p.name, "Out of 10", { scoring = null }) { ScoreTitle(p.id, p.type, p.name, p.year, tv) { scoring = null } }
    }
    Column(Modifier.fillMaxSize().then(if (tv) Modifier else Modifier.statusBarsPadding()).padding(horizontal = Space.side(tv), vertical = Space.top(tv)),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        ScreenTop("Rank something you've seen", tv, back = done, line = "From what you've watched here, or search for anything (Rush Hour, The Godfather…).")
        androidx.compose.material3.OutlinedTextField(
            value = query, onValueChange = { query = it }, singleLine = true, label = { Text("Search for a title") }, modifier = Modifier.fillMaxWidth(),
            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Search),
            keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSearch = {
                if (query.isNotBlank() && key.isNotBlank()) ModernPlatform.async({ app.stremiolite.ForYou.search(key, query) }) { r -> found = r.getOrNull().orEmpty() }
            }),
            colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
                focusedTextColor = Ink.text, unfocusedTextColor = Ink.text, focusedBorderColor = Ink.amber,
                unfocusedBorderColor = Ink.line, focusedLabelColor = Ink.amber, unfocusedLabelColor = Ink.dim, cursorColor = Ink.amber),
        )
        val list = found ?: watched
        Text(if (found != null) "Found for \"$query\"" else "What you've watched lately", fontFamily = Mono, fontSize = T.small, color = Ink.dim)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(if (tv) 14.dp else 10.dp)) {
            items(list, key = { it.id }) { p ->
                Poster(Meta(p.id, p.type, p.name, p.year, "", "", emptyList(), "", poster = Library.poster(p.id)), tv, caption = p.name) { scoring = p }
            }
        }
        Button("Done", kind = Kind.Quiet) { done() }
    }
}

/** Matches from the rankings you picked: what they have in common, found by Gemini, each with how well it matches. */
object MatchesPage : Page() { var picked: List<Rankings.Rank> = emptyList() }

@Composable
fun MatchesScreen(tv: Boolean, onOpen: (Meta) -> Unit) {
    val picks = remember { MatchesPage.picked }
    var modern by remember { mutableStateOf(true) }
    var got by remember(modern) { mutableStateOf<List<app.stremiolite.Matches.Match>?>(null) }
    LaunchedEffect(modern) {
        val exclude = RankModel.all().mapTo(HashSet()) { it.id } + AccountLibrary.infos().filter { it.lastWatched > 0 || it.filmWatched }.map { it.id }
        ModernPlatform.async({
            app.stremiolite.Matches.find(Shared.text("geminiKey"), Shared.text("tmdbKey"), picks.map { Triple(it.name, it.year, it.shown) }, modern, exclude)
        }) { r -> got = r.getOrNull().orEmpty() }
    }
    LazyColumn(
        Modifier.fillMaxSize().then(if (tv) Modifier else Modifier.statusBarsPadding()),
        contentPadding = PaddingValues(horizontal = Space.side(tv), vertical = Space.top(tv)),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                ScreenTop("Matches", tv, back = { Pages.back() }, line = "For " + picks.joinToString(", ") { "${it.name} (${it.shown})" })
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ToolChip("Modern only", on = modern) { modern = true }
                    ToolChip("Any era", on = !modern) { modern = false }
                }
            }
        }
        val g = got
        when {
            Shared.text("geminiKey").isBlank() -> item { Text("Matches need a Gemini key (You › Settings).", fontFamily = Body, fontSize = T.label, color = Ink.dim) }
            g == null -> item { Text("Finding matches…", fontFamily = Body, fontSize = T.label, color = Ink.dim) }
            g.isEmpty() -> item { Text("Nothing came back. Try other titles, or Any era.", fontFamily = Body, fontSize = T.label, color = Ink.dim) }
            else -> items(g, key = { it.id }) { m ->
                val meta = Meta(m.id, m.type, m.name, m.year, "", "", emptyList(), "", poster = Library.poster(m.id))
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Poster(meta, tv, caption = "") { onOpen(meta) }
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.clickable { onOpen(meta) }) {
                        Text("${m.percent}% match", fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.title, color = Ink.amber)
                        Text(m.name + (if (m.year.isNotEmpty()) " (${m.year})" else ""), fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.body, color = Ink.text)
                        if (m.thread.isNotEmpty()) Text(m.thread.replaceFirstChar { it.uppercase() }, fontFamily = Body, fontSize = T.meta, color = Ink.dim)
                        if (!MyQueue.inBasket(m.id)) Button("Put it in my Basket") { MyQueue.toggleBasket(m.id, m.type, m.name, m.year) }
                    }
                }
            }
        }
    }
}
