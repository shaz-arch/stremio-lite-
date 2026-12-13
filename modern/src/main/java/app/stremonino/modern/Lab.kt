package app.stremonino.modern

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.graphics.graphicsLayer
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
    val ranks = remember { RankModel.all().sortedByDescending { it.score } }
    val mostWatched = remember { AccountLibrary.infos().filter { it.id.startsWith("tt") }.sortedByDescending { it.watchedMs }.take(3).map { it.id to it.type } }
    LazyColumn(
        Modifier.fillMaxSize().then(if (tv) Modifier else Modifier.statusBarsPadding()),
        contentPadding = PaddingValues(horizontal = Space.side(tv), vertical = Space.top(tv)),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item { ScreenTop("Taste lab", tv, back = { Pages.back() }, line = "Experimental. Your profile and habits, and titles matched to them. It gets better the more you score.") }
        // Your top scores, side by side, with their scores.
        if (ranks.isNotEmpty()) item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ranks.take(5).forEach { r ->
                    Box(Modifier.weight(1f).aspectRatio(2f / 3f).clip(RoundedCornerShape(10.dp)).background(Ink.raised).clickable { onOpen(Meta(r.id, r.type, r.name, r.year, "", "", emptyList(), "", poster = Library.poster(r.id))) }) {
                        PosterImage(r.id, r.type, Library.poster(r.id), Modifier.fillMaxSize())
                        Text(r.shown, fontFamily = Mono, fontWeight = FontWeight.Bold, fontSize = T.small, color = Ink.onAmber,
                            modifier = Modifier.align(Alignment.TopStart).padding(5.dp).clip(RoundedCornerShape(4.dp)).background(Ink.amber).padding(horizontal = 5.dp, vertical = 1.dp))
                    }
                }
                repeat((5 - ranks.size).coerceAtLeast(0)) { Box(Modifier.weight(1f)) }
            }
        }
        item {
            LabCard("Your profile", if (n == 0) "Score what you've watched and your groups appear." else "$n scored · " +
                (if (groups.isEmpty()) "your groups appear as titles get looked up" else groups.joinToString(", ") { it.name }),
                groups.mapNotNull { g -> g.members.maxByOrNull { it.score }?.let { it.id to it.type } }) { Pages.open(ProfilePage) }
        }
        item { LabCard("Your rankings", if (n == 0) "Score something you've seen." else "Everything you've scored, best first. Top: " + ranks.take(3).joinToString(", ") { "${it.name} ${it.shown}" },
            ranks.take(3).map { it.id to it.type }, ranks.take(3).map { it.shown }) { Pages.open(RankingsPage) } }
        item {
            LabCard("Your habits", highlights.take(3).joinToString("\n").ifEmpty { "What you watch, when, how you binge and finish. Fills in as you watch." }, mostWatched) { Pages.open(HabitsPage) }
        }
        if (groups.isNotEmpty()) {
            item { Text("MATCHES BY GROUP", fontFamily = Mono, fontSize = T.small, color = Ink.amber, modifier = Modifier.padding(top = 6.dp)) }
            items(groups, key = { "m:" + it.name }) { g ->
                val shown = remember(g.sig, gv) { GroupsModel.of(g)?.take(3)?.map { it.id to it.type } ?: g.members.take(3).map { it.id to it.type } }
                LabCard(g.name, "From " + g.members.sortedByDescending { it.score }.take(3).joinToString(", ") { it.name } +
                    (if (g.members.size <= 2) " · score more like these to sharpen it" else ""), shown) { MatchesPage.picked = g.members; Pages.open(MatchesPage) }
            }
        }
        item { LabCard("Connected to what you loved", "For each title you scored 8 or more: what a friend who'd seen it would suggest.",
            ranks.filter { it.score >= 8 }.take(3).map { it.id to it.type }) { Pages.open(ThreadsPage) } }
    }
}

/** Up to three posters fanned out (the first on top), with an optional badge on each ("9.5"). */
@Composable
fun PosterFan(items: List<Pair<String, String>>, badges: List<String> = emptyList(), height: Dp = 92.dp) {
    val shown = items.take(3)
    if (shown.isEmpty()) return
    val w = height * (2f / 3f)
    Box(Modifier.width(w + 26.dp * (shown.size - 1) + 8.dp).height(height + 8.dp)) {
        shown.indices.reversed().forEach { i ->
            val (id, type) = shown[i]
            Box(Modifier.offset(x = 26.dp * i, y = 4.dp).width(w).height(height)
                .graphicsLayer { rotationZ = (i - (shown.size - 1) / 2f) * 6f }
                .clip(RoundedCornerShape(8.dp)).background(Ink.raised)) {
                PosterImage(id, type, Library.poster(id), Modifier.fillMaxSize())
                badges.getOrNull(i)?.let { b ->
                    Text(b, fontFamily = Mono, fontWeight = FontWeight.Bold, fontSize = T.small, color = Ink.onAmber,
                        modifier = Modifier.align(Alignment.TopStart).padding(4.dp).clip(RoundedCornerShape(4.dp)).background(Ink.amber).padding(horizontal = 4.dp))
                }
            }
        }
    }
}

@Composable
private fun LabCard(title: String, line: String, art: List<Pair<String, String>> = emptyList(), badges: List<String> = emptyList(), open: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Ink.raised).clickable { open() }.padding(16.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("$title ›", fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.title, color = Ink.text)
            Text(line, fontFamily = Body, fontSize = T.meta, color = Ink.dim, maxLines = 4, overflow = TextOverflow.Ellipsis)
        }
        PosterFan(art, badges)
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
 * The Taste lab's door (on the Basket): your top-scored posters fanned out, one of your trends at a time
 * (turning every 7 s) and a pick with Shuffle. Tapping it opens the Taste lab.
 */
@Composable
fun TrendCard(tv: Boolean, pad: Dp, onOpen: (Meta) -> Unit) {
    @Suppress("UNUSED_VARIABLE") val fv = FactsModel.version
    @Suppress("UNUSED_VARIABLE") val gv = GroupsModel.version
    @Suppress("UNUSED_VARIABLE") val tv2 = ThreadsModel.version
    val lines = remember(fv) { HabitsModel.highlights() }
    val picks = remember(gv, tv2) { LabPicks.all() }
    val top = remember { RankModel.all().sortedByDescending { it.score }.take(3) }
    var at by remember { mutableStateOf(0) }
    LaunchedEffect(lines.size) { if (lines.size < 2) return@LaunchedEffect; while (true) { kotlinx.coroutines.delay(7_000); at = (at + 1) % lines.size } }
    var pick by remember(picks.size) { mutableStateOf(picks.randomOrNull()) }
    Column(Modifier.padding(horizontal = pad).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Ink.raised).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth().clickable { Pages.open(TasteLabPage) }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("TASTE LAB · EXPERIMENTAL", fontFamily = Mono, fontSize = T.small, color = Ink.amber)
                Text("Your taste, counted ›", fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.title, color = Ink.text)
                val l = lines.getOrNull(at.coerceIn(0, (lines.size - 1).coerceAtLeast(0)))
                androidx.compose.animation.Crossfade(l ?: "Score what you've watched: your profile, groups and habits build from it.", label = "trend") { t ->
                    Text(t, fontFamily = Body, fontSize = T.meta, color = Ink.dim, maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
            }
            PosterFan(top.map { it.id to it.type }, top.map { it.shown }, 104.dp)
        }
        val p = pick
        if (p != null) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(Modifier.weight(1f).clickable { onOpen(p) }) {
                Text("A PICK FOR YOU", fontFamily = Mono, fontSize = T.small, color = Ink.dim)
                Text(p.name, fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.body, color = Ink.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (picks.size > 1) Button("Shuffle", kind = Kind.Quiet) { pick = picks.filter { it.id != p.id }.randomOrNull() ?: p }
        }
    }
}
