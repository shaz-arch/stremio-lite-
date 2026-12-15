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
 * Browse's Stremonino Bespoke rows (above the rest, under Continue watching): Your essentials (what suits
 * now), Something for you and Something new, each poster with its chance ("81% · dry wit"). Something new
 * leads on Big night evenings. A stand-in add-on as [ForYouRows]: nothing is fetched from it; See all opens
 * Stremonino Bespoke.
 */
object NowRows {
    val addon = app.stremiolite.Addon(
        "stremonino.now", false, "Stremonino", "1", "https://stremonino.local/now/manifest.json",
        listOf("movie", "series"), listOf("catalog"), emptyList(),
    )
    private val made = HashMap<String, PosterRow>()
    private fun row(id: String) = made.getOrPut(id) {
        PosterRow(addon, app.stremiolite.Addon.Catalog("all", "bespoke-$id", app.stremiolite.Bespoke.name(id), emptyList()),
            app.stremiolite.Bespoke.name(id), if (id == app.stremiolite.Bespoke.NEW) "New and coming · % from your Taste lab" else app.stremiolite.Bespoke.line(id))
    }
    private fun threadRow(s: ThreadsModel.Seed) = made.getOrPut("thread-" + s.level + s.id) {
        PosterRow(addon, app.stremiolite.Addon.Catalog("all", "thread-${s.level}-${s.id}", s.heading, emptyList()), s.heading, "")
    }
    private fun groupRow(g: GroupsModel.Row): PosterRow {
        val id = "group-" + g.key
        val have = made[id]
        if (have != null && have.tag == g.from) return have
        return PosterRow(addon, app.stremiolite.Addon.Catalog("all", id, g.name, emptyList()), g.name, g.from).also { made[id] = it }
    }
    @Volatile private var homesFor: Pair<String, Map<String, String>>? = null
    /** Which group row each title belongs in: the group it's closest to (worked out once per change). */
    private fun homes(lists: Map<GroupsModel.Row, List<app.stremiolite.Matches.Match>>): Map<String, String> {
        val sig = lists.entries.joinToString("|") { (g, l) -> g.key + ":" + g.sig + ":" + l.joinToString(",") { it.id } } + "#" + FlavourModel.version
        homesFor?.let { if (it.first == sig) return it.second }
        val out = HashMap<String, String>()
        val ids = lists.values.flatten().map { it.id }.distinct()
        ids.forEach { id ->
            val inRows = lists.filter { (_, l) -> l.any { it.id == id } }.keys.toList()
            out[id] = if (inRows.size == 1) inRows[0].key
                else inRows.maxByOrNull { g -> Predicted.closeTo(id, g.members.mapTo(HashSet()) { it.id }) ?: -1.0 }!!.key
        }
        homesFor = sig to out
        return out
    }
    private fun fill(r: PosterRow, items: List<Meta>, captions: Map<String, String>) {
        if (r.items?.map { it.id } != items.map { it.id }) r.items = items
        if (r.captions != captions) r.captions = captions
    }

    /**
     * The rows for now: Your Top 10, then a row of threads for each title you loved lately ("Because you
     * loved The Gentlemen"); with the extras on, your essentials and Something for you too.
     */
    fun rows(): List<PosterRow> {
        // Browse stays fixed rows; the one exception, first: Your Top 10 (new and coming, ranked), with the Taste lab's
        // chance you'll love each where it's sure. The rest of Bespoke is parked.
        BespokeModel.ensure()
        val l = BespokeModel.lists ?: return emptyList()
        return listOf(app.stremiolite.Bespoke.NEW).mapNotNull { k ->
            val items = if (k == app.stremiolite.Bespoke.ESSENTIALS) BespokeModel.essentialsNow() else l[k].orEmpty()
            if (items.isEmpty()) return@mapNotNull null
            val r = row(k)
            // Only when what's in it has changed (this runs while Browse is laid out).
            if (r.items?.map { it.id } != items.map { it.id }) {
                r.items = items.map { Meta(it.id, it.type, it.name, it.year, "", "", emptyList(), "", poster = Library.poster(it.id)) }
                // Its place now; the Taste lab's chance added in the background (never holding Browse up).
                r.captions = items.associate { e -> e.id to listOfNotNull(if (e.rank > 0) e.rank.toString() + (if (e.moved.isNotEmpty()) " ${e.moved}" else "") else null, e.note.ifEmpty { null }).joinToString(" · ") }
                ModernPlatform.async({ app.stremiolite.Events.offer(items.map { it.id }); items.associate { it.id to Predicted.top10(it) } }) { res -> res.getOrNull()?.let { r.captions = it } }
            }
            r
        } + listOfNotNull(mapRow()) + groupRows(l[app.stremiolite.Bespoke.NEW].orEmpty().mapTo(HashSet()) { it.id })
    }

    /**
     * Your groups as rows: your own genres (Crime & mystery, Sci-fi & fantasy…), each filled with its
     * matches, a title only in the group it's closest to, none from Your Top 10. They take the place of
     * the add-ons' genre rows (hidden while you have groups; Settings › Browse shows them again).
     */
    private fun groupRows(skip: Set<String>): List<PosterRow> {
        @Suppress("UNUSED_VARIABLE") val v = GroupsModel.version
        GroupsModel.ensure()
        val groups = GroupsModel.rows()
        val lists = groups.mapNotNull { g -> GroupsModel.of(g)?.takeIf { it.isNotEmpty() }?.let { g to it } }.toMap()
        if (lists.isEmpty()) { groupsShown = 0; return emptyList() }
        val home = homes(lists)
        val out = lists.mapNotNull { (g, l) ->
            val mine = l.filter { it.id !in skip && home[it.id] == g.key }
            if (mine.size < 3) return@mapNotNull null
            val r = groupRow(g)
            fill(r, mine.map { Meta(it.id, it.type, it.name, it.year, "", "", emptyList(), "", poster = Library.poster(it.id)) }, emptyMap())
            r
        }
        groupsShown = out.size
        return out
    }

    /** How many group rows Browse has (the add-ons' genre rows are hidden only while it has some). */
    @Volatile var groupsShown = 0
        private set

    private val GENRE = Regex("\\b(action|adventure|animation|animated|anime|comedy|comedies|crime|documentar(y|ies)|drama|dramas|family|fantasy|horror|mystery|romance|romantic|sci-?fi|science fiction|thriller|thrillers|war|western|reality|kids|superhero)\\b", RegexOption.IGNORE_CASE)

    /** An add-on's genre row ("Action Movies", "Comedy"): hidden while your groups stand in for them, unless shown in Settings. */
    fun hidden(r: PosterRow): Boolean = groupsShown > 0 && !Shared.flag("genreRowsShown") && GENRE.containsMatchIn(r.catalog.name)

    /** From your threads: a few new titles for each of your taste map's threads, for variety (See all: with Your Top 10). */
    private fun mapRow(): PosterRow? {
        val inTop = BespokeModel.lists?.get(app.stremiolite.Bespoke.NEW).orEmpty().mapTo(HashSet()) { it.id }
        val th = TastePicks.result?.threads.orEmpty()
        val p = th.flatMap { (theme, l) -> l.filter { it.id !in inTop }.take(3).map { it to theme } }.distinctBy { it.first.id }.takeIf { it.isNotEmpty() } ?: return null
        val r = made.getOrPut("tastemap") {
            PosterRow(addon, app.stremiolite.Addon.Catalog("all", "tastemap", "From your threads", emptyList()), "From your threads", "A few new ones for each thread on your taste map")
        }
        if (r.items?.map { it.id } != p.map { it.first.id }) {
            r.items = p.map { TastePicks.meta(it.first) }
            r.captions = p.associate { (x, theme) -> x.id to "$theme thread" }
        }
        return r
    }
}

/**
 * Help me choose: a few minutes on Browse without playing anything, a small card asks three quick
 * things (how long, which mood, who's watching) and ends in three picks to play now: a safe bet from
 * Your essentials, a good guess from Something for you and a wildcard from Something new. "Three more"
 * gives the next three. Once a visit; Back closes it.
 */
object CantDecide {
    var open by mutableStateOf(false)
    var shownThisVisit = false
}

@Composable
fun CantDecideCard(onOpen: (Meta) -> Unit) {
    if (!CantDecide.open) return
    var step by remember { mutableStateOf(0) }
    var length by remember { mutableStateOf("") }
    var mood by remember { mutableStateOf("") }
    var who by remember { mutableStateOf("") }
    var round by remember { mutableStateOf(0) }
    var favour by remember { mutableStateOf("") }
    val focus = remember(step, round) { FocusRequester() }
    LaunchedEffect(Unit) { BespokeModel.ensure() }
    val hour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
    val lengths = listOf("20 minutes", "About an hour", "The whole evening")
    val guessLength = when { hour >= 22 || hour < 9 -> 0; hour in 18..21 -> 2; else -> 1 }
    PopCard(top = true, takesRemote = true, onDismiss = { CantDecide.open = false }) {
        LaunchedEffect(step, round) { androidx.compose.runtime.withFrameNanos { }; runCatching { focus.requestFocus() } }
        Text("HELP ME CHOOSE", fontFamily = Mono, fontSize = T.small, color = Ink.amber)
        @Composable fun Choices(q: String, options: List<String>, lit: Int, pick: (String) -> Unit) {
            Text(q, fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.title, color = Ink.text)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                options.forEachIndexed { i, o -> Button(o, if (i == lit) Modifier.focusRequester(focus) else Modifier, primary = i == lit) { pick(o) } }
            }
        }
        when (step) {
            0 -> Choices("How long have you got?", lengths, guessLength) { length = it; step = 1 }
            1 -> {
                val lead = Tiers.order(TiersModel.now().part, TiersModel.occasion, Routine.lead(TiersModel.now().part)).first().takeIf { it in Tiers.PICK } ?: Tiers.STAPLE
                Choices("In the mood for…", Tiers.PICK.map { Tiers.name(it) }, Tiers.PICK.indexOf(lead)) { mood = Tiers.PICK.first { t -> Tiers.name(t) == it }; step = 2 }
            }
            2 -> Choices("Who's watching?", Tiers.OCCASIONS.map { Tiers.whenName(it) }, 0) { who = Tiers.OCCASIONS.first { o -> Tiers.whenName(o) == it }; step = 3 }
            // This or that: two you haven't seen, one tap (teaches your taste), or skip.
            3 -> {
                val l = BespokeModel.lists
                val a = l?.get(app.stremiolite.Bespoke.FOR_YOU)?.firstOrNull { it.id != favour }
                val b = l?.get(app.stremiolite.Bespoke.NEW)?.firstOrNull { it.id != a?.id } ?: l?.get(app.stremiolite.Bespoke.FOR_YOU)?.getOrNull(1)
                if (a == null || b == null) { LaunchedEffect(Unit) { step = 4 } }
                else {
                    Text("Quick one: which sounds better tonight?", fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.title, color = Ink.text)
                    listOf(a to b, b to a).forEachIndexed { i, (pick, other) ->
                        Button(pick.name + "  ·  " + pick.caption(), Modifier.fillMaxWidth().then(if (i == 0) Modifier.focusRequester(focus) else Modifier), primary = i == 0) {
                            runCatching { app.stremiolite.Signals.chose(Triple(pick.id, pick.type, pick.name), Triple(other.id, other.type, other.name)) }
                            app.stremiolite.DebugLog.add("This or that: ${pick.name} over ${other.name}")
                            favour = pick.id; step = 4
                        }
                    }
                    Button("Skip", kind = Kind.Quiet) { step = 4 }
                }
            }
            else -> {
                val l = BespokeModel.lists
                fun fits(type: String) = when (length) { "20 minutes" -> type == "series"; else -> true }
                fun ranked(list: List<app.stremiolite.Bespoke.Item>, own: Boolean) = list.filter { fits(it.type) }.sortedWith(
                    compareByDescending<app.stremiolite.Bespoke.Item> {
                        val t = if (own) TiersModel.of(it.id)?.tier else PlaylistGuess.guess(it.id, it.type, null).first
                        (if (t == mood) 2 else 0) + (if (own && TiersModel.of(it.id)?.whens?.contains(who) == true) 1 else 0) +
                            (if (length == "The whole evening" && it.type == "movie") 1 else 0)
                    }.thenByDescending { it.chance })
                val safe = ranked(BespokeModel.essentialsNow(), true)
                // What you chose in this or that comes first in its list.
                fun chosenFirst(x: List<app.stremiolite.Bespoke.Item>) = x.sortedByDescending { it.id == favour }
                val guess = chosenFirst(ranked(l?.get(app.stremiolite.Bespoke.FOR_YOU).orEmpty(), false))
                val wild = chosenFirst(ranked(l?.get(app.stremiolite.Bespoke.NEW).orEmpty(), false))
                // New first (from Your Top 10), then a good guess, then a safe bet.
                val picks = listOfNotNull(wild.getOrNull(round)?.let { "NEW FOR YOU" to it }, guess.getOrNull(round)?.let { "GOOD GUESS" to it }, safe.getOrNull(round)?.let { "SAFE BET" to it })
                if (round == 0) app.stremiolite.DebugLog.add("Help me choose: $length · $mood · $who → " + picks.joinToString(", ") { it.second.name })
                if (l != null && picks.isEmpty()) Button("Tell us 3 favourites", Modifier.focusRequester(focus), primary = true) { CantDecide.open = false; Pages.open(WelcomePage) }
                Text(if (l == null) "Working it out…" else if (picks.isEmpty()) "Nothing to go on yet: a minute of favourites gets it started." else "Try one of these",
                    fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.title, color = Ink.text)
                picks.forEachIndexed { i, (kind, e) ->
                    Button(kind.lowercase().replaceFirstChar { it.uppercase() } + "  ·  " + e.name + "  ·  " + e.caption() + (e.because?.let { "  ·  because $it" } ?: ""),
                        Modifier.fillMaxWidth().then(if (i == 0) Modifier.focusRequester(focus) else Modifier), primary = i == 0) {
                        CantDecide.open = false
                        onOpen(Meta(e.id, e.type, e.name, e.year, "", "", emptyList(), "", poster = Library.poster(e.id)))
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (picks.isNotEmpty()) Button("Three more") { round++ }
                    Button("Close", kind = Kind.Quiet) { CantDecide.open = false }
                }
            }
        }
    }
}
