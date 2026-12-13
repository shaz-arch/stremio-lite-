package app.stremonino.modern

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.stremiolite.AccountLibrary
import app.stremiolite.Meta

/** A title's facts (TMDB genres, keywords, year, season sizes), looked up in the background, 15 at a time. */
object FactsModel {
    var version by mutableIntStateOf(0)
        private set
    @Volatile private var busy = false
    private val waiting = java.util.Collections.synchronizedMap(LinkedHashMap<String, String>())

    fun want(titles: List<Pair<String, String>>) {
        titles.forEach { (id, type) -> if (id.startsWith("tt") && app.stremiolite.Facts.known(id) == null) waiting[id] = type }
        go()
    }

    private fun go() {
        if (busy || waiting.isEmpty()) return
        val tmdb = Shared.text("tmdbKey")
        if (tmdb.isBlank()) return
        val batch = synchronized(waiting) { waiting.entries.take(15).map { it.key to it.value } }
        batch.forEach { waiting.remove(it.first) }
        busy = true
        ModernPlatform.async({ app.stremiolite.Facts.fetch(tmdb, batch) }) { r ->
            busy = false
            if ((r.getOrNull() ?: 0) > 0) version++
            go()
        }
    }
}

/** Your habits, counted (see core Habits), worked out again when more facts arrive. */
object HabitsModel {
    private fun lib(): List<app.stremiolite.Habits.Library> = AccountLibrary.infos().filter { it.id.startsWith("tt") && it.type != "other" }.map { i ->
        app.stremiolite.Habits.Library(i.id, i.type, i.name, i.filmWatched || (i.type == "series" && i.lastWatched > 0), maxOf(i.timesWatched, i.flaggedWatched), i.watchedMs, i.lastWatched)
    }

    fun sections(): List<app.stremiolite.Habits.Section> {
        val lib = lib()
        val log = app.stremiolite.ViewLog.all()
        FactsModel.want(lib.filter { it.watched }.sortedByDescending { it.last }.map { it.id to it.type } + log.map { it.id to it.type }.distinct())
        val names = lib.associate { it.id to it.name }
        return app.stremiolite.Habits.sections(log, lib, { names[it] ?: RankModel.of(it)?.name ?: it },
            { app.stremiolite.Kinds.of(it) }, { app.stremiolite.Facts.known(it)?.year?.toIntOrNull() },
            { id, s -> app.stremiolite.Facts.known(id)?.seasons?.get(s) })
    }

    fun highlights(): List<String> = app.stremiolite.Habits.highlights(sections())
}

/** A pick from the Taste lab: your groups' matches and what's connected to what you loved, unseen and unscored. */
object LabPicks {
    fun all(): List<Meta> {
        val ranked = RankModel.all().mapTo(HashSet()) { it.id }
        fun seen(id: String) = Library.info(id)?.let { it.filmWatched || it.lastWatched > 0 } == true
        val fromGroups = GroupsModel.rows().flatMap { g -> GroupsModel.of(g).orEmpty().map { Meta(it.id, it.type, it.name, it.year, "", "", emptyList(), "", poster = Library.poster(it.id)) } }
        val fromThreads = ThreadsModel.seeds().flatMap { s -> ThreadsModel.of(s).orEmpty().map { Meta(it.id, it.type, it.name, it.year, "", "", emptyList(), "", poster = Library.poster(it.id)) } }
        return (fromGroups + fromThreads).filter { it.id !in ranked && !seen(it.id) }.distinctBy { it.id }
    }
}

object TasteLabPage : Page()
object HabitsPage : Page()

/** The Taste lab: your habits, profile, rankings and matches. Experimental, and kept apart from Browse. */
@Composable
fun TasteLabScreen(tv: Boolean, onOpen: (Meta) -> Unit) {
    @Suppress("UNUSED_VARIABLE") val fv = FactsModel.version
    @Suppress("UNUSED_VARIABLE") val gv = GroupsModel.version
    LaunchedEffect(Unit) { GroupsModel.ensure(); ThreadsModel.ensure() }
    val highlights = remember(fv) { HabitsModel.highlights() }
    val groups = remember(fv, gv) { GroupsModel.rows() }
    val n = remember { RankModel.all().size }
    LazyColumn(
        Modifier.fillMaxSize().then(if (tv) Modifier else Modifier.statusBarsPadding()),
        contentPadding = PaddingValues(horizontal = Space.side(tv), vertical = Space.top(tv)),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item { ScreenTop("Taste lab", tv, back = { Pages.back() }, line = "Experimental. What you watch, counted, and titles matched to your profile and habits. It gets better the more you score.") }
        item {
            LabCard("Your habits", highlights.take(3).joinToString("\n").ifEmpty { "What you watch, when, how you binge and finish. Fills in as you watch." }) { Pages.open(HabitsPage) }
        }
        item {
            LabCard("Your profile", if (n == 0) "Score what you've watched and your groups appear." else "$n scored · ${groups.size} group" + (if (groups.size == 1) "" else "s") +
                (if (groups.isNotEmpty()) ": " + groups.joinToString(", ") { it.name } else "")) { Pages.open(ProfilePage) }
        }
        item { LabCard("Your rankings", "Everything you've scored, best first. Score something you've seen.") { Pages.open(RankingsPage) } }
        if (groups.isNotEmpty()) {
            item { Text("MATCHES BY GROUP", fontFamily = Mono, fontSize = T.small, color = Ink.amber, modifier = Modifier.padding(top = 6.dp)) }
            items(groups, key = { "m:" + it.name }) { g ->
                LabCard(g.name, "From " + g.members.sortedByDescending { it.score }.take(3).joinToString(", ") { it.name } +
                    (if (g.members.size <= 2) " · score more like these to sharpen it" else "")) { MatchesPage.picked = g.members; Pages.open(MatchesPage) }
            }
        }
        item { LabCard("Connected to what you loved", "For each title you scored 8 or more: what a friend who'd seen it would suggest.") { Pages.open(ThreadsPage) } }
    }
}

@Composable
private fun LabCard(title: String, line: String, open: () -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Ink.raised).clickable { open() }.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("$title ›", fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.title, color = Ink.text)
        Text(line, fontFamily = Body, fontSize = T.meta, color = Ink.dim)
    }
}

/** Your habits: counted from what you play (on this device) and your library. */
@Composable
fun HabitsScreen(tv: Boolean) {
    @Suppress("UNUSED_VARIABLE") val fv = FactsModel.version
    val sections = remember(fv) { HabitsModel.sections() }
    val since = remember { app.stremiolite.ViewLog.since() }
    LazyColumn(
        Modifier.fillMaxSize().then(if (tv) Modifier else Modifier.statusBarsPadding()),
        contentPadding = PaddingValues(horizontal = Space.side(tv), vertical = Space.top(tv)),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            ScreenTop("Your habits", tv, back = { Pages.back() }, line = if (since == null) "From your library for now. Times, binges and finishing fill in from your next plays on this device."
                else "Counted from your library and everything played on this device since " +
                    java.text.SimpleDateFormat("d MMM", java.util.Locale.UK).format(java.util.Date(since)) + ".")
        }
        sections.forEach { s ->
            item(key = s.title) {
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Ink.raised).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(s.title.uppercase(), fontFamily = Mono, fontSize = T.small, color = Ink.amber)
                    s.stats.forEach { st ->
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(st.label, fontFamily = Body, fontSize = T.meta, color = Ink.dim)
                            Text(st.value, fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.body, color = Ink.text)
                            if (st.note.isNotEmpty()) Text(st.note, fontFamily = Body, fontSize = T.small, color = Ink.dim)
                        }
                    }
                }
            }
        }
    }
}

/**
 * Browse's small card above the rows: one of your trends at a time (turning every 7 s), and a pick from
 * the Taste lab with Shuffle for another. Tapping the trend opens Your habits.
 */
@Composable
fun TrendCard(tv: Boolean, pad: Dp, onOpen: (Meta) -> Unit) {
    @Suppress("UNUSED_VARIABLE") val fv = FactsModel.version
    @Suppress("UNUSED_VARIABLE") val gv = GroupsModel.version
    @Suppress("UNUSED_VARIABLE") val tv2 = ThreadsModel.version
    val lines = remember(fv) { HabitsModel.highlights() }
    val picks = remember(gv, tv2) { LabPicks.all() }
    if (lines.isEmpty() && picks.isEmpty()) return
    var at by remember { mutableStateOf(0) }
    LaunchedEffect(lines.size) { if (lines.size < 2) return@LaunchedEffect; while (true) { kotlinx.coroutines.delay(7_000); at = (at + 1) % lines.size } }
    var pick by remember(picks.size) { mutableStateOf(picks.randomOrNull()) }
    Column(Modifier.padding(horizontal = pad).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Ink.raised).padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (lines.isNotEmpty()) Column(Modifier.fillMaxWidth().clickable { Pages.open(HabitsPage) }, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("YOUR TRENDS", fontFamily = Mono, fontSize = T.small, color = Ink.amber)
            androidx.compose.animation.Crossfade(lines[at.coerceIn(0, lines.size - 1)], label = "trend") { l ->
                Text(l, fontFamily = Body, fontSize = T.label, color = Ink.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        val p = pick
        if (p != null) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(Modifier.weight(1f).clickable { onOpen(p) }) {
                Text("A PICK FOR YOU · EXPERIMENTAL", fontFamily = Mono, fontSize = T.small, color = Ink.dim)
                Text(p.name, fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.body, color = Ink.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (picks.size > 1) Button("Shuffle", kind = Kind.Quiet) { pick = picks.filter { it.id != p.id }.randomOrNull() ?: p }
        }
    }
}
