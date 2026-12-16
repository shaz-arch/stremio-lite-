package app.stremonino.modern

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.height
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
        runCatching { app.stremiolite.Predict.ranked(id, Rankings.clamp(score)) }
        AccountLibrary.put(key, Rankings.set(AccountLibrary.raw(Rankings.ID), id, type, name, score, year))
        val verdict = when (Rankings.level(Rankings.clamp(score))) { "loved" -> app.stremiolite.Taste.UP; "into" -> app.stremiolite.Taste.MID; else -> app.stremiolite.Taste.DOWN }
        AccountLibrary.put(key, app.stremiolite.Taste.with(AccountLibrary.raw(app.stremiolite.Taste.ID), id, type, name, verdict, listOf("score:" + Rankings.clamp(score))))
        LikesModel.set(id, type, name, if (verdict == app.stremiolite.Taste.DOWN) app.stremiolite.Likes.DOWN else null)
        FlavourModel.want(listOf(app.stremiolite.Flavour.Title(id, name, year, type)))
        app.stremiolite.DebugLog.add("Ranked: $name ${Rankings.clamp(score)}")
        GroupsModel.scored(id)
    }

    fun place(r: Rankings.Rank, than: Rankings.Rank, better: Boolean) {
        val key = Account.authKey ?: return
        AccountLibrary.put(key, Rankings.place(AccountLibrary.raw(Rankings.ID), r.id, r.type, r.name, r.score, r.year, than, better))
    }

    fun remove(id: String) { Account.authKey?.let { AccountLibrary.put(it, Rankings.remove(AccountLibrary.raw(Rankings.ID), id)) } }

    /** Scored the same (or half a point either side) as [r]: the one to compare it with. */
    /**
     * For the open question ("Which did you enjoy more?"): a title of another kind scored about the same,
     * not one this title has been asked against before. Null when there's none.
     */
    fun other(r: Rankings.Rank): Rankings.Rank? {
        val kind = app.stremiolite.Kinds.of(r.id)
        val asked = app.stremiolite.Events.all().filter { it.kind == "prefer" && r.id in it.id }.map { it.id }.toSet()
        return all().filter { it.id != r.id && kotlin.math.abs(it.score - r.score) <= 1.0 && app.stremiolite.Kinds.of(it.id) != kind &&
            asked.none { a -> it.id in a } }.minByOrNull { kotlin.math.abs(it.score - r.score) }
    }

    fun neighbour(r: Rankings.Rank): Rankings.Rank? {
        // Scored about the same: the one most like it (Spider-Man against Fantastic 4, not a sports documentary), else the same kind.
        // Only against the same kind of title (a biopic against a biopic, not a sports documentary): with
        // nothing of its kind scored nearby, there's no comparison (the score stands as given).
        val kind = app.stremiolite.Kinds.of(r.id)?.takeIf { it != "Other" } ?: return null
        val near = all().filter { it.id != r.id && kotlin.math.abs(it.score - r.score) <= 1.0 && app.stremiolite.Kinds.of(it.id) == kind }
        return near.map { it to (Predicted.closeTo(r.id, setOf(it.id)) ?: 0.0) }
            .sortedWith(compareByDescending<Pair<Rankings.Rank, Double>> { it.second }.thenBy { kotlin.math.abs(it.first.score - r.score) }).firstOrNull()?.first
    }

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
/** Titles you'd rather not score: left out of To score (kept on this device and shared with your others). */
object ToScore {
    fun skipped(): Set<String> = Shared.text("toScoreSkip").split(',').filter { it.isNotBlank() }.toSet()
    fun skip(id: String) { Shared.putText("toScoreSkip", (skipped() + id).joinToString(",")); runCatching { Shared.send() } }
}

/** Whether scoring asks "Which did you enjoy more?" after (off). */
private const val ASK_WHICH = false

@Composable
fun ScoreTitle(id: String, type: String, name: String, year: String, tv: Boolean, autoFocus: Boolean = true, compare: Boolean = true, done: (String) -> Unit) {
    val had = remember(id) { RankModel.of(id) }
    var score by remember(id) { mutableStateOf(had?.score ?: 7.0) }
    var comparing by remember(id) { mutableStateOf<Pair<Rankings.Rank, Rankings.Rank>?>(null) }
    // Comparing across kinds: the open question (which did you enjoy more), noted as feedback, scores left alone.
    var openAsk by remember(id) { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(comparing == null) { if (autoFocus || comparing != null) { androidx.compose.runtime.withFrameNanos { }; runCatching { focus.requestFocus() } } }
    // Saved: said so (its score and place) for a moment, then done.
    var saved by remember(id) { mutableStateOf("") }
    // What made the difference, asked only when the score is a point or more from IMDb's (1 above, -1 below).
    var why by remember(id) { mutableStateOf(0) }
    // Its facts (who made it, what it's about), so that question has real answers to choose from.
    LaunchedEffect(id) {
        val tt = id.substringBefore(':')
        PosterFacts.want(tt, if (type == "movie") "movie" else "series")
        if (tt.startsWith("tt") && !YourSimilar.full(tt)) kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching { app.stremiolite.Facts.fetch(Shared.text("tmdbKey"), listOf(tt to type), max = 1, full = true) }
        }
    }
    fun finish() {
        val me = RankModel.of(id)
        val place = me?.let { m -> RankModel.all().filter { it.type == m.type }.indexOfFirst { it.id == id } + 1 } ?: 0
        saved = if (me == null) "Taken off your rankings" else "Saved ✓  ${me.shown} · #$place of your " + (if (me.type == "movie") "films" else "shows") +
            (GroupsModel.groupOf(id)?.let { " · new picks coming for $it" } ?: "")
    }
    if (saved.isNotEmpty()) {
        LaunchedEffect(saved) { kotlinx.coroutines.delay(1400); done(saved) }
        Text(saved, fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.title, color = Ink.amber)
        return
    }
    if (why != 0) { WhyQuestion(id, why) { why = 0; finish() }; return }
    val c = comparing
    if (c == null) {
        Text("Your score for $name", fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.title, color = Ink.text)
        fun save() {
            RankModel.score(id, type, name, score, year.ifEmpty { RankModel.yearOf(type, id) })
            val me = RankModel.of(id)
            // The follow-up question only sometimes: not after watching (the score is enough there), and the
            // open one (which did you enjoy more) at most once a day.
            val today = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())
            // "Which did you enjoy more?" is no longer asked (your taste map tells it better); kept, switched off.
            val ask = ASK_WHICH && compare
            val n = if (ask) me?.let { RankModel.neighbour(it) } else null
            val o = if (ask && n == null && Shared.text("openAskDay") != today) me?.let { RankModel.other(it) }?.also { Shared.putText("openAskDay", today) } else null
            if (me != null && n != null) comparing = me to n
            else if (me != null && o != null) { openAsk = true; comparing = me to o }
            else { why = WhyModel.ask(id, type, score); if (why == 0) finish() }
        }
        ScoreDial(score, { score = it }, tv, focus) { save() }
        Text(app.stremiolite.GuidedRank.word(score), fontFamily = Body, fontWeight = FontWeight.Medium, fontSize = T.body, color = Ink.text)
        if (had != null) remember(id) { WhyModel.line(id) }?.let { Text(it, fontFamily = Body, fontSize = T.meta, color = Ink.dim, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button("Save", primary = true) { save() }
            if (had != null) Button("Take it off your rankings", kind = Kind.Quiet) { RankModel.remove(id); WhyModel.remove(id); finish() }
        }
    } else if (openAsk) {
        val (me, n) = c
        fun pick(winner: String?) {
            runCatching { app.stremiolite.Events.add("prefer", if (winner == null) "${me.id}=${n.id}" else if (winner == me.id) "${me.id}>${n.id}" else "${n.id}>${me.id}") }
            // Scored the same: the one you enjoyed more goes above.
            if (winner != null && me.score == n.score) RankModel.of(id)?.let { RankModel.place(it, n, winner == me.id) }
            finish()
        }
        Text("Which did you enjoy more?", fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.title, color = Ink.text)
        Text("Two different kinds, both scored about the same: it helps tell what you go for.", fontFamily = Body, fontSize = T.meta, color = Ink.dim)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            listOf(me, n).forEachIndexed { i, t ->
                val ring = rememberFocus()
                val shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp)
                Column(Modifier.weight(1f).then(if (i == 0) Modifier.focusRequester(focus) else Modifier).focusLook(ring, shape, grow = true).clip(shape)
                    .background(Ink.raised).clickable { pick(t.id) }.padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    androidx.compose.foundation.layout.Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(androidx.compose.foundation.shape.RoundedCornerShape(8.dp))) {
                        PosterImage(t.id, t.type, Library.poster(t.id), Modifier.fillMaxSize())
                    }
                    Text(t.name, fontFamily = Body, fontWeight = FontWeight.Medium, fontSize = T.label, color = Ink.text, maxLines = 2,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button("About the same") { pick(null) }
            Button("Skip", kind = Kind.Quiet) { finish() }
        }
    } else {
        val (me, n) = c
        Text("Compared with ${n.name} (${n.shown})?", fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.title, color = Ink.text)
        Text("So your rankings sit right against each other.", fontFamily = Body, fontSize = T.meta, color = Ink.dim)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button("Better", Modifier.focusRequester(focus), primary = true) {
                if (n.score > me.score) RankModel.score(id, type, name, n.score, me.year)
                RankModel.of(id)?.let { RankModel.place(it, n, true) }; finish()
            }
            Button("About the same") { if (n.score != me.score) RankModel.score(id, type, name, n.score, me.year); finish() }
            Button("Worse") {
                if (n.score < me.score) RankModel.score(id, type, name, n.score, me.year)
                RankModel.of(id)?.let { RankModel.place(it, n, false) }; finish()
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
    var view by remember { mutableStateOf("pools") }  // pools (by how much you liked them), groups (by kind), list
    var kind by remember { mutableStateOf("") }       // "", movie, series
    var picking by remember { mutableStateOf(false) }
    var picked by remember { mutableStateOf(setOf<String>()) }
    var open by remember { mutableStateOf<Rankings.Rank?>(null) }
    var adding by remember { mutableStateOf(false) }
    open?.let { r ->
        PanelShell(Predicted.named(r.name, r.year), "Your score ${r.shown}", { open = null }) {
            ScoreTitle(r.id, r.type, r.name, r.year, tv) { open = null; ver++ }
            Button("Open the title", Modifier.fillMaxWidth(), kind = Kind.Quiet) { open = null; onOpen(Meta(r.id, r.type, r.name, r.year, "", "", emptyList(), "", poster = Library.poster(r.id))) }
        }
    }
    if (adding) { RankSomething(tv) { adding = false; ver++ }; return }
    // To score: what you've watched or are watching that isn't scored yet, newest first.
    val toScore = remember(ver, lv) {
        val scored = all.mapTo(HashSet()) { it.id }
        val skip = ToScore.skipped()
        AccountLibrary.infos().filter { it.id.startsWith("tt") && it.type != "other" && (it.filmWatched || it.lastWatched > 0) && it.id !in scored && it.id !in skip }
            .sortedByDescending { it.lastWatched }.take(15)
    }
    var scoringNew by remember { mutableStateOf<app.stremiolite.LibraryItems.Info?>(null) }
    var notMine by remember { mutableStateOf<NotForMe.Item?>(null) }
    notMine?.let { t ->
        PanelShell(t.name, "Not for me · stopped at ${t.stoppedAt}%", { notMine = null }) {
            Button("Open the title", Modifier.fillMaxWidth()) { notMine = null; onOpen(Meta(t.id, t.type, t.name, "", "", "", emptyList(), "", poster = Library.poster(t.id))) }
            Button("Take it off Not for me", Modifier.fillMaxWidth(), kind = Kind.Quiet) { NotForMe.remove(t.id); notMine = null; ver++ }
        }
    }
    scoringNew?.let { s ->
        PanelShell("Score · ${s.name}", "Out of 10, in halves", { scoringNew = null }) {
            ScoreTitle(s.id, s.type, s.name, "", tv) { scoringNew = null; ver++ }
            Button("Don't score this one", kind = Kind.Quiet) { ToScore.skip(s.id); scoringNew = null; ver++ }
        }
    }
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
                ScreenTop("Your scores", tv, back = { Pages.back() },
                    line = if (all.isEmpty()) "Score what you've watched, out of 10. It's your own record, and what you rank highly is what Stremonino looks for more of."
                    else "${all.size} ranked · " + all.count { it.score >= 8 } + " at 8 or more" + (app.stremiolite.Predict.record()?.let { " · my $it" } ?: ""))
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
                    listOf("pools" to "How much", "groups" to "By group", "list" to "Full list").forEach { (k, l) -> ToolChip(l, on = view == k) { view = k } }
                    listOf("" to "All", "movie" to "Films", "series" to "Shows").forEach { (k, l) -> ToolChip(l, on = kind == k) { kind = k } }
                    if (view == "list") listOf("rank" to "By score", "newest" to "Newest", "oldest" to "Oldest", "theme" to "By theme").forEach { (k, l) -> ToolChip(l, on = sort == k) { sort = k } }
                }
            }
        }
        // How you score: the spread as one bar, and how lately compares.
        if (all.size >= 3) item(key = "spread") { ScoreSpread(all) }
        if (toScore.isNotEmpty()) item(key = "toscore") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("TO SCORE · WATCHED, NOT SCORED YET (${toScore.size})", fontFamily = Mono, fontSize = T.small, color = Ink.amber)
                androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(toScore, key = { "ts:" + it.id }) { t ->
                        val ring = rememberFocus()
                        val shape = androidx.compose.foundation.shape.RoundedCornerShape(8.dp)
                        Column(Modifier.width(if (tv) 110.dp else 88.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            androidx.compose.foundation.layout.Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f).focusLook(ring, shape, grow = true).clip(shape).background(Ink.raised).clickable { scoringNew = t }) {
                                PosterImage(t.id, t.type, Library.poster(t.id), Modifier.fillMaxSize())
                            }
                            Text(t.name, fontFamily = Body, fontSize = T.small, color = Ink.dim, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
        // Not for me: started, then stopped (the prompt on leaving early). Tap one to open it or take it off.
        val nfm = NotForMe.items()
        if (nfm.isNotEmpty()) item(key = "nfm-${NotForMe.version}") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("NOT FOR ME · STARTED, THEN STOPPED (${nfm.size})", fontFamily = Mono, fontSize = T.small, color = Ink.amber)
                androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(nfm, key = { "nfm:" + it.id }) { t ->
                        val ring = rememberFocus()
                        val shape = androidx.compose.foundation.shape.RoundedCornerShape(8.dp)
                        Column(Modifier.width(if (tv) 110.dp else 88.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            androidx.compose.foundation.layout.Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f).focusLook(ring, shape, grow = true).clip(shape).background(Ink.raised).clickable { notMine = t }) {
                                PosterImage(t.id, t.type, Library.poster(t.id), Modifier.fillMaxSize())
                            }
                            Text(t.name, fontFamily = Body, fontSize = T.small, color = Ink.dim, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                            Text("stopped at ${t.stoppedAt}%", fontFamily = Mono, fontSize = T.small, color = Ink.dim.copy(alpha = 0.7f), maxLines = 1)
                        }
                    }
                }
            }
        }
        if (view != "list") {
            val pools: List<Triple<String, String, List<Rankings.Rank>>> = if (view == "pools")
                Bands.ALL.map { b -> Triple(b.name, b.range, shown.filter { it.score >= b.from && it.score < b.to }.sortedByDescending { it.score }) }.filter { it.third.isNotEmpty() }
            else GroupsModel.rows().map { g -> Triple(g.name, "average " + "%.1f".format(java.util.Locale.UK, g.members.map { it.score }.average()),
                    g.members.filter { m -> shown.any { it.id == m.id } }.sortedByDescending { it.score }) }.filter { it.third.isNotEmpty() } +
                listOfNotNull(shown.filter { r -> GroupsModel.rows().none { g -> g.members.any { it.id == r.id } } }.takeIf { it.isNotEmpty() }
                    ?.let { Triple("Not grouped yet", "looked up soon", it) })
            pools.forEach { (name, range, list) ->
                item(key = "p:$view:$name") {
                    PoolCard(name, range, list, if (view == "groups") KindColour.of(name) else Bands.colour(name), picking, picked, tv) { r ->
                        if (picking) picked = if (r.id in picked) picked - r.id else picked + r.id else open = r
                    }
                }
            }
            return@LazyColumn
        }
        val themesOf = TasteSummary.themes()
        groups.forEach { (head, list) ->
            if (head.isNotEmpty()) item(key = "h:$head") { Text(head, fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.body, color = Ink.dim, modifier = Modifier.padding(top = 10.dp)) }
            items(list, key = { head + it.id }) { r ->
                val place = all.filter { it.type == r.type }.indexOfFirst { it.id == r.id } + 1
                val on = r.id in picked
                Button((if (picking) (if (on) "✓  " else "○  ") else "#$place  ") + Predicted.named(r.name, r.year) + "   " + r.shown +
                    (themesOf[r.id]?.let { "   ·   $it" } ?: ""),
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
object MatchesPage : Page() { var picked: List<Rankings.Rank> = emptyList(); var group: String? = null }

@Composable
fun MatchesScreen(tv: Boolean, onOpen: (Meta) -> Unit) {
    val picks = remember { MatchesPage.picked }
    val group = remember { MatchesPage.group.also { MatchesPage.group = null } }
    var modern by remember { mutableStateOf(true) }
    var got by remember(modern) { mutableStateOf<List<app.stremiolite.Matches.Match>?>(null) }
    // The same question put to the blue line's rules, to compare: null while it's being worked out.
    var blue by remember(modern) { mutableStateOf<List<ProfileNew.Pick>?>(null) }
    var side by remember { mutableStateOf("now") }
    LaunchedEffect(modern) {
        val m = modern
        ModernPlatform.async({ BlueLine.matches(picks, m) }) { r -> if (m == modern) blue = r.getOrNull().orEmpty() }
    }
    var seenIt by remember { mutableStateOf<app.stremiolite.Matches.Match?>(null) }
    seenIt?.let { s ->
        PanelShell("Watched · ${s.name}", "Your score: it leaves your matches and picks, and counts in your profile", { seenIt = null }) {
            ScoreTitle(s.id, s.type, s.name, s.year, tv) { seenIt = null; got = got?.filter { it.id != s.id }; blue = blue?.filter { it.id != s.id }; LabPicks.refresh(force = true) }
        }
    }
    LaunchedEffect(modern) {
        val exclude = RankModel.all().mapTo(HashSet()) { it.id } + AccountLibrary.infos().filter { it.lastWatched > 0 || it.filmWatched }.map { it.id }
        YourLists.share()
        ModernPlatform.async({
            app.stremiolite.Matches.find(Shared.text("geminiKey"), Shared.text("tmdbKey"),
                picks.map { app.stremiolite.Matches.Seed(it.id, it.type, it.name, it.year, it.score) }, modern, exclude)
        }) { r ->
            val list = r.getOrNull().orEmpty()
            val s = picks.sumOf { it.score * it.score } / picks.sumOf { it.score }.coerceAtLeast(0.1)
            val label = "Matched to " + picks.joinToString(", ") { it.name }
            list.forEach { Predicted.matched[it.id] = s to label }
            FlavourModel.want(list.map { app.stremiolite.Flavour.Title(it.id, it.name, it.year, it.type) })
            got = list
        }
    }
    LazyColumn(
        Modifier.fillMaxSize().then(if (tv) Modifier else Modifier.statusBarsPadding()),
        contentPadding = PaddingValues(horizontal = Space.side(tv), vertical = Space.top(tv)),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                ScreenTop(group ?: "Matches", tv, back = { Pages.back() }, line = "For " + picks.joinToString(", ") { "${it.name} (${it.shown})" })
                // A group's page: the backdrop of your top-scored title in it, in the group's colour.
                if (group != null) picks.maxByOrNull { it.score }?.let { top -> GroupBackdrop(group, top.id, top.type, picks.size) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ToolChip("Modern only", on = modern) { modern = true }
                    ToolChip("Any era", on = !modern) { modern = false }
                }
                // Two ways of matching, to compare: the one from before, and the blue line's rules.
                val a = got; val b = blue
                val both = if (a == null || b == null) null else a.count { x -> b.any { it.id == x.id } }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ToolChip("Current" + (a?.let { " · ${it.size}" } ?: ""), on = side == "now") { side = "now" }
                    ToolChip("Blue line" + (b?.let { " · ${it.size}" } ?: " · looking…"), on = side == "blue") { side = "blue" }
                    ToolChip("In both" + (both?.let { " · $it" } ?: ""), on = side == "both") { side = "both" }
                }
                Text(when (side) {
                    "blue" -> "Same kind, two specific things in common (or the same small shelf), best IMDb rating first. No Gemini."
                    "both" -> "What the two ways agree on, best IMDb rating first."
                    else -> "TMDB's facts and Gemini's picks, strongest link first."
                }, fontFamily = Body, fontSize = T.meta, color = Ink.dim)
            }
        }
        val g = got
        val inNow = got.orEmpty().mapTo(HashSet()) { it.id }
        val inBlue = blue.orEmpty().mapTo(HashSet()) { it.id }
        if (side != "now" && Shared.text("tmdbKey").isNotBlank()) {
            val l = if (side == "both") blue?.filter { it.id in inNow }.takeIf { g != null } else blue
            if (l == null) item { Text("Working it out (a minute or so the first time)…", fontFamily = Body, fontSize = T.label, color = Ink.dim) }
            else if (l.isEmpty()) item { Text(if (side == "both") "They don't agree on anything here." else if (picks.none { it.score >= 7 }) "Nothing here is scored 7 or more, so there's nothing to match to." else
                "Nothing passes the blue line's rules here. Any era looks further back.", fontFamily = Body, fontSize = T.label, color = Ink.dim) }
            else items(l, key = { "b:" + it.id }) { p ->
                val meta = p.meta()
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Poster(meta, tv, caption = "") { onOpen(meta) }
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(Predicted.named(p.name, p.year), fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.body, color = Ink.text)
                        Text(p.say, fontFamily = Body, fontWeight = FontWeight.Medium, fontSize = T.label, color = Ink.blue)
                        Text((if (p.rating > 0) "IMDb ${p.rating}" else "Not rated yet") + (if (side == "blue" && p.id in inNow) "  ·  in both lists" else ""), fontFamily = Mono, fontSize = T.small, color = Ink.dim)
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            if (!MyQueue.inBasket(p.id)) Button("Put it in my Basket") { MyQueue.toggleBasket(p.id, p.type, p.name, p.year) }
                            Button("Watched", kind = Kind.Quiet) { seenIt = app.stremiolite.Matches.Match(p.id, p.type, p.name, p.year, 0, "") }
                        }
                    }
                }
            }
        } else when {
            Shared.text("tmdbKey").isBlank() -> item { Text("Matches need a TMDB key (You › Settings).", fontFamily = Body, fontSize = T.label, color = Ink.dim) }
            g == null -> item { Text("Checking what these share with other titles…", fontFamily = Body, fontSize = T.label, color = Ink.dim) }
            g.isEmpty() -> item { Text("Nothing matched strongly enough to suggest. Score a few more titles like these, or try Any era.", fontFamily = Body, fontSize = T.label, color = Ink.dim) }
            else -> items(g, key = { it.id }) { m ->
                val meta = Meta(m.id, m.type, m.name, m.year, "", "", emptyList(), "", poster = Library.poster(m.id))
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Poster(meta, tv, caption = "") { onOpen(meta) }
                    // Not one big tap target: the poster opens the title, and the remote moves on to the buttons.
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        // How strong the facts linking it are (core Matches), never a number Gemini made up; the
                        // facts themselves underneath, so you can see why it's here.
                        val fv = FlavourModel.version
                        val g = remember(m.id, fv) { if (BlueLine.on) null else Predicted.of(m.id, year = m.year) }
                        val strong = m.percent >= app.stremiolite.Matches.STRONG_FROM * 10
                        Text(if (strong) "Strong match" else "Good match", fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.title,
                            color = if (strong) Ink.amber else Ink.dim)
                        val sure = g?.takeIf { it.sure && it.percent >= 80 }
                        if (sure != null) Text("For you · ${sure.percent}%", fontFamily = Body, fontSize = T.label, color = Ink.amber)
                        Text(Predicted.named(m.name, m.year), fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.body, color = Ink.text)
                        if (m.thread.isNotEmpty()) Text(m.thread.replaceFirstChar { it.uppercase() }, fontFamily = Body, fontSize = T.meta, color = Ink.dim)
                        val facts = m.reasons.filter { it != m.thread }.take(3)
                        if (facts.isNotEmpty()) Text(facts.joinToString("\n"), fontFamily = Mono, fontSize = T.small, color = Ink.dim)
                        if (m.id in inBlue) Text("In both lists", fontFamily = Mono, fontSize = T.small, color = Ink.blue)
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            if (!MyQueue.inBasket(m.id)) Button("Put it in my Basket") { MyQueue.toggleBasket(m.id, m.type, m.name, m.year) }
                            // Seen it already (Gemini can't know what you've watched elsewhere): score it, and it leaves the lab's picks.
                            Button("Watched", kind = Kind.Quiet) { seenIt = m }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Our predicted score for a title (core [Predict]), from your rankings (or, with none yet, what you've
 * shown: loved as 8.5, into as 7, not for you as 4), each with its descriptive words, people and the
 * titles suggested as connected to it. Worked out again at most every few seconds.
 */
object Predicted {
    /** How close [id] is to the closest of [to] (titles you scored), 0 to 1; null until it's described. */
    fun closeTo(id: String, to: Set<String>): Double? {
        val tags = app.stremiolite.Flavour.known(id).orEmpty(); val vec = app.stremiolite.Embed.known(id)
        if (tags.isEmpty() && vec == null) return null
        val people = app.stremiolite.Interests.people(id).orEmpty()
        return known().filter { it.id in to }.maxOfOrNull { app.stremiolite.Predict.closeness(id, tags, people, vec, it) }
    }

    /** Titles Gemini matched to titles you picked (Matches): their scores together (the higher counting more), and what they were matched to. */
    val matched = java.util.concurrent.ConcurrentHashMap<String, Pair<Double, String>>()

    @Volatile private var cached: Pair<Long, List<app.stremiolite.Predict.Known>>? = null

    internal fun knownNow(): List<app.stremiolite.Predict.Known> = known()
    private fun known(): List<app.stremiolite.Predict.Known> {
        cached?.let { if (System.currentTimeMillis() - it.first < 5_000) return it.second }
        val ranks = RankModel.all()
        val base: List<Pair<Triple<String, String, String>, Double>> = if (ranks.isNotEmpty()) ranks.map { Triple(it.id, it.type, it.name) to it.score }
            else Evidence.all().map { Triple(it.id, it.type, it.name) to when (it.level) { Evidence.LOVED -> 8.5; Evidence.INTO -> 7.0; else -> 4.0 } }
        val k = base.map { (t, s) ->
            val linked = (app.stremiolite.Threads.known(t.first).orEmpty() + app.stremiolite.Threads.knownNot(t.first).orEmpty()).mapTo(HashSet()) { it.id }
            app.stremiolite.Predict.Known(t.first, s, app.stremiolite.Flavour.known(t.first).orEmpty().map { it.lowercase() }.toSet(),
                app.stremiolite.Interests.people(t.first).orEmpty().toSet(), linked, app.stremiolite.Embed.known(t.first))
        } + quiet(base.mapTo(HashSet()) { it.first.first })
        cached = System.currentTimeMillis() to k
        return k
    }

    /**
     * Titles your watching speaks for (you finished a season, binged it, dropped it after the pilot), each
     * counting a little over half as much as one you scored. Those you've scored are left to your score.
     */
    private fun quiet(scored: Set<String>): List<app.stremiolite.Predict.Known> = runCatching {
        Habit.quiet().filter { it.key !in scored }.map { (id, s) ->
            app.stremiolite.Predict.Known(id, s, app.stremiolite.Flavour.known(id).orEmpty().map { it.lowercase() }.toSet(),
                app.stremiolite.Interests.people(id).orEmpty().toSet(), emptySet(), app.stremiolite.Embed.known(id), weight = 0.6)
        }
    }.getOrDefault(emptyList())

    /**
     * Your profile's groups, each as one more title to compare with: its marker words, the titles connected
     * to its members, and their scores together (a steadier base than any one title).
     */
    private fun groups(ranks: List<app.stremiolite.Rankings.Rank>): List<app.stremiolite.Predict.Known> {
        val p = ProfileModel.written() ?: return emptyList()
        return p.groups.mapNotNull { g ->
            val members = ranks.filter { r -> g.titles.any { app.stremiolite.Profile.same(it, r.name) } }
            if (members.isEmpty() || g.markers.isEmpty()) return@mapNotNull null
            val linked = members.flatMap { app.stremiolite.Threads.known(it.id).orEmpty() }.mapTo(HashSet()) { it.id }
            app.stremiolite.Predict.Known("group:" + g.name, members.map { it.score }.average(), g.markers.toSet(), emptySet(), linked,
                app.stremiolite.Embed.mean(members.mapNotNull { app.stremiolite.Embed.known(it.id) }))
        }
    }

    /** The guess for [id] ("~8"), or null with nothing close enough to go on; kept, so a later ranking checks it. */
    /**
     * The mark: "For you · 88%" on a title we're confident you'll love (80% or more, with real evidence
     * behind it); nothing otherwise, so a weak guess never reads as "you won't like this".
     */
    fun mark(id: String, year: String = "", rating: String = ""): String? =
        of(id, year = year, rating = rating)?.takeIf { it.sure && it.percent >= 80 }?.let { words(it) }

    /**
     * What a guessed [score] means against the titles you've scored, however hard you score: a word from where it
     * likely lands ("Likely favourite" for your top quarter, "Likely good" for your top half, "Hit or miss",
     * "Probably not") and the chance it lands in your top half, i.e. above your middle score (from how far off
     * guesses usually run). Null before 5 scores.
     */
    fun standing(score: Double): Pair<Int, String>? {
        val all = RankModel.all().map { it.score }.sorted()
        if (all.size < 5) return null
        fun at(q: Double) = all[((all.size - 1) * q).toInt()]
        val s = app.stremiolite.Predict.spread()
        fun p(line: Double) = 1.0 / (1.0 + kotlin.math.exp(-1.7 * (score - line) / s))
        val good = p(at(0.5)); val fav = p(at(0.75))
        val word = when { fav >= 0.5 -> "Likely favourite"; good >= 0.5 -> "Likely good"; good >= 0.25 -> "Hit or miss"; else -> "Probably not" }
        return (good * 100).toInt().coerceIn(1, 99) to word
    }

    /** One wording for the chance, everywhere: "For you · 84%" (sure, 60% or more). */
    fun words(g: app.stremiolite.Predict.Guess): String = "For you · ${g.percent}%"

    /** A Bespoke list's line under a poster: its place (Your Top 10), the mark if it has one, and why it's new. */
    /** Your Top 10's line: "1 ▲3 · 84% · in cinemas" (the chance only when the Taste lab is sure). */
    fun top10(e: app.stremiolite.Bespoke.Item): String {
        val g = of(e.id, year = e.year)?.takeIf { it.sure && it.percent >= 60 }
        return listOfNotNull(if (e.rank > 0) e.rank.toString() + (if (e.moved.isNotEmpty()) " ${e.moved}" else "") else null,
            g?.let { words(it) }, e.note.ifEmpty { null }).joinToString(" · ")
    }

    fun caption(e: app.stremiolite.Bespoke.Item): String =
        listOfNotNull(if (e.rank > 0) e.rank.toString() + (if (e.moved.isNotEmpty()) " ${e.moved}" else "") else null,
            mark(e.id, e.year), e.note.ifEmpty { null }).joinToString(" · ")

    fun of(id: String, extraTags: List<String> = emptyList(), year: String = "", rating: String = "", lang: String = ""): app.stremiolite.Predict.Guess? {
        if (RankModel.of(id) != null) return null
        // The blend: kind (the gate), taste map, closeness, rating, era (the era as your profile has it).
        val known = known()
        val mean = known.map { it.score }.takeIf { it.isNotEmpty() }?.average() ?: 7.0
        val g = app.stremiolite.Predict.guess(id, app.stremiolite.Flavour.known(id).orEmpty() + extraTags,
            app.stremiolite.Interests.people(id).orEmpty(), known, app.stremiolite.Predict.bias(), app.stremiolite.Embed.known(id),
            year.take(4).toIntOrNull(), app.stremiolite.Predict.merit(id, rating), ProfileModel.written()?.modernFrom ?: 0,
            { k -> RankModel.of(k)?.name }, KindGate.of(id, extraTags, lang), MapFit.part(id, mean)) ?: return null
        runCatching { app.stremiolite.Predict.noted(id, g) }
        return g
    }

    /** A name with its year, unless the name already has it ("Scrubs (2026)"). */
    fun named(name: String, year: String) = if (year.isEmpty() || name.contains("($year)")) name else "$name ($year)"
}


/** How much you liked something, in bands: the pools Your rankings shows instead of one long list. */
object Bands {
    class Band(val name: String, val range: String, val from: Double, val to: Double)
    val ALL = listOf(
        Band("Loved", "9 to 10", 9.0, 11.0), Band("Really liked", "8 to 8.5", 8.0, 9.0), Band("Liked", "7 to 7.5", 7.0, 8.0),
        Band("Mixed", "6 to 6.5", 6.0, 7.0), Band("Not for me", "under 6", 0.0, 6.0),
    )
    fun colour(name: String): androidx.compose.ui.graphics.Color = when (name) {
        "Loved" -> androidx.compose.ui.graphics.Color(0xFFF5B83D); "Really liked" -> androidx.compose.ui.graphics.Color(0xFFD99A2B)
        "Liked" -> androidx.compose.ui.graphics.Color(0xFFA8812F); "Mixed" -> androidx.compose.ui.graphics.Color(0xFF7D6B4A)
        else -> androidx.compose.ui.graphics.Color(0xFF5E5A55)
    }
}

/** The spread of your scores as one bar (a part per band), how generous you are, and how lately compares. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun ScoreSpread(all: List<Rankings.Rank>) {
    val counts = Bands.ALL.map { b -> b to all.count { it.score >= b.from && it.score < b.to } }
    val at = Shared.text("rankedAt").split(';').mapNotNull { e -> val i = e.lastIndexOf('='); if (i <= 0) null else e.substring(0, i) to (e.substring(i + 1).toLongOrNull() ?: 0L) }.toMap()
    val dated = all.filter { at.containsKey(it.id) }.sortedBy { at[it.id] }
    val lately = dated.takeLast(5).map { it.score }
    val before = dated.dropLast(5).map { it.score }
    val mean = all.map { it.score }.average()
    Column(Modifier.fillMaxWidth().clip(androidx.compose.foundation.shape.RoundedCornerShape(14.dp)).background(Ink.raised).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("HOW YOU SCORE", fontFamily = Mono, fontSize = T.small, color = Ink.amber)
        Row(Modifier.fillMaxWidth().height(14.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(7.dp))) {
            counts.forEach { (b, n) -> if (n > 0) androidx.compose.foundation.layout.Box(Modifier.weight(n.toFloat()).fillMaxSize().background(Bands.colour(b.name))) }
        }
        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            counts.filter { it.second > 0 }.forEach { (b, n) ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    androidx.compose.foundation.layout.Box(Modifier.width(8.dp).height(8.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(4.dp)).background(Bands.colour(b.name)))
                    Text("${b.name} $n", fontFamily = Mono, fontSize = T.small, color = Ink.dim)
                }
            }
        }
        Text("Average " + "%.1f".format(java.util.Locale.UK, mean) + " · " + (all.count { it.score >= 8 } * 100 / all.size) + "% scored 8 or more",
            fontFamily = Body, fontSize = T.meta, color = Ink.text)
        if (lately.size >= 3 && before.size >= 3) {
            val d = lately.average() - before.average()
            Text("Lately: your last ${lately.size} average " + "%.1f".format(java.util.Locale.UK, lately.average()) +
                (if (kotlin.math.abs(d) < 0.3) ", about as usual" else if (d > 0) ", up from " + "%.1f".format(java.util.Locale.UK, before.average())
                    else ", down from " + "%.1f".format(java.util.Locale.UK, before.average())),
                fontFamily = Body, fontSize = T.meta, color = Ink.dim)
        }
    }
}

/** A pool: its name, range and count, then its titles as posters in a row, each with its score. */
@Composable
private fun PoolCard(name: String, range: String, list: List<Rankings.Rank>, colour: androidx.compose.ui.graphics.Color, picking: Boolean, picked: Set<String>,
                     tv: Boolean, tap: (Rankings.Rank) -> Unit) {
    Column(Modifier.fillMaxWidth().clip(androidx.compose.foundation.shape.RoundedCornerShape(14.dp))
        .background(Ink.raised).padding(vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            androidx.compose.foundation.layout.Box(Modifier.width(10.dp).height(10.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(5.dp)).background(colour))
            Text(name, fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.title, color = Ink.text)
            Text("$range · ${list.size}", fontFamily = Mono, fontSize = T.small, color = Ink.dim)
        }
        androidx.compose.foundation.lazy.LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(list, key = { it.id }) { r ->
                val ring = rememberFocus()
                val shape = androidx.compose.foundation.shape.RoundedCornerShape(8.dp)
                Column(Modifier.width(if (tv) 110.dp else 92.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    androidx.compose.foundation.layout.Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f).focusLook(ring, shape, grow = true).clip(shape).background(Ink.raised).clickable { tap(r) }) {
                        PosterImage(r.id, r.type, Library.poster(r.id), Modifier.fillMaxSize())
                        Text(if (picking) (if (r.id in picked) "✓" else "○") else r.shown, fontFamily = Mono, fontWeight = FontWeight.Bold, fontSize = T.small, color = Ink.onAmber,
                            modifier = Modifier.align(Alignment.TopStart).padding(4.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(4.dp)).background(if (picking && r.id in picked) Ink.text else Ink.amber).padding(horizontal = 5.dp))
                    }
                    Text(r.name, fontFamily = Body, fontSize = T.small, color = Ink.dim, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                }
            }
        }
    }
}
