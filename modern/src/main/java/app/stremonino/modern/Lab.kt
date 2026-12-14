package app.stremonino.modern

import androidx.compose.foundation.background
import androidx.compose.material.icons.outlined.Person
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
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
import androidx.compose.ui.graphics.Color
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
        titles.forEach { (id, type) -> if (id.startsWith("tt") && (app.stremiolite.Facts.known(id)?.v ?: 0) < 3) waiting[id] = type }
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

    // Worked out in the background (it reads the logs and every title's facts) and kept a minute: the
    // Basket and the lab only read what's kept, so opening them never waits for it.
    var kept by androidx.compose.runtime.mutableStateOf<List<app.stremiolite.Habits.Section>>(emptyList())
        private set
    var keptLines by androidx.compose.runtime.mutableStateOf<List<String>>(emptyList())
        private set
    @Volatile private var keptAt = 0L
    @Volatile private var working = false
    fun refresh(force: Boolean = false) {
        if (working || (!force && System.currentTimeMillis() - keptAt < 60_000)) return
        working = true
        ModernPlatform.async({ val s = sections(); s to app.stremiolite.Habits.highlights(s) }) { r ->
            working = false; keptAt = System.currentTimeMillis()
            r.getOrNull()?.let { (s, l) -> kept = s; keptLines = l }
        }
    }

    fun sections(): List<app.stremiolite.Habits.Section> {
        val lib = lib()
        val log = app.stremiolite.ViewLog.all()
        FactsModel.want(lib.filter { it.watched }.sortedByDescending { it.last }.map { it.id to it.type } + log.map { it.id to it.type }.distinct())
        val names = lib.associate { it.id to it.name }
        return app.stremiolite.Habits.sections(log, lib, { names[it] ?: RankModel.of(it)?.name ?: it },
            { app.stremiolite.Kinds.of(it) }, { app.stremiolite.Facts.known(it)?.year?.toIntOrNull() },
            { id, s -> app.stremiolite.Facts.known(id)?.seasons?.get(s) }, app.stremiolite.Events.all(),
            { app.stremiolite.Facts.known(it) }, { RankModel.of(it)?.score })
    }

    fun highlights(): List<String> { refresh(); return keptLines }

    fun dayParts() = app.stremiolite.Habits.dayParts(app.stremiolite.ViewLog.all())
    fun seasons() = app.stremiolite.Habits.seasons(app.stremiolite.ViewLog.all()) { id, s -> app.stremiolite.Facts.known(id)?.seasons?.get(s) }

    class Year(val topId: String, val headline: String, val line: String)
    /** This year so far: hours, the kind you watched most, and the title you spent longest on (for its picture). */
    @Volatile private var yearKept: Pair<Long, Year?>? = null
    fun year(): Year? {
        yearKept?.let { if (System.currentTimeMillis() - it.first < 60_000) return it.second }
        return yearNow().also { yearKept = System.currentTimeMillis() to it }
    }
    private fun yearNow(): Year? {
        val start = java.util.Calendar.getInstance().apply { set(java.util.Calendar.DAY_OF_YEAR, 1); set(java.util.Calendar.HOUR_OF_DAY, 0) }.timeInMillis
        val l = lib().filter { it.watched && it.last >= start && it.id.startsWith("tt") }
        if (l.isEmpty()) return null
        val hours = (l.sumOf { it.ms } / 3_600_000.0).toInt()
        val kind = l.mapNotNull { app.stremiolite.Kinds.of(it.id) }.filter { it != "Other" }.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key
        val top = l.maxByOrNull { it.ms }!!
        val films = l.count { it.type == "movie" }; val shows = l.count { it.type == "series" }
        return Year(top.id, "$hours hours" + (kind?.let { " · mostly ${it.lowercase()}" } ?: ""),
            "$films film" + (if (films == 1) "" else "s") + " · $shows show" + (if (shows == 1) "" else "s") + " · most of all ${top.name}")
    }
}

/**
 * What your watching tells the picks: quiet scores (finished, binged, dropped), how you finish each kind,
 * and what fits now (the kind you watch at this time of day, and how long you usually sit).
 */
object Habit {
    @Volatile private var quietAt = 0L
    @Volatile private var quietKept: Map<String, Double> = emptyMap()
    @Volatile private var ratesAt = 0L
    @Volatile private var ratesKept: Map<String, Pair<Int, Int>> = emptyMap()
    private fun size(id: String, s: Int) = app.stremiolite.Facts.known(id)?.seasons?.get(s)

    fun quiet(): Map<String, Double> {
        if (System.currentTimeMillis() - quietAt > 60_000) {
            quietKept = app.stremiolite.Habits.quietScores(app.stremiolite.ViewLog.all(), app.stremiolite.Signals.all(), ::size)
            quietAt = System.currentTimeMillis()
        }
        return quietKept
    }

    private fun rates(): Map<String, Pair<Int, Int>> {
        if (System.currentTimeMillis() - ratesAt > 60_000) {
            ratesKept = app.stremiolite.Habits.finishRates(app.stremiolite.ViewLog.all(), ::size) { app.stremiolite.Kinds.of(it) }
            ratesAt = System.currentTimeMillis()
        }
        return ratesKept
    }

    /** For a title of a kind you finish more (or less) than usual: a score for the composite and its line ("You finish 80% of crime"). */
    fun finishing(id: String): Pair<Double, String>? {
        val kind = app.stremiolite.Kinds.of(id)?.takeIf { it != "Other" } ?: return null
        val mean = RankModel.all().map { it.score }.takeIf { it.isNotEmpty() }?.average() ?: 7.5
        var shift = 0.0; val lines = ArrayList<String>()
        // How you finish it, against everything.
        val all = rates()
        val total = all.values.sumOf { it.second }; val done = all.values.sumOf { it.first }
        all[kind]?.takeIf { it.second >= 3 && total >= 6 }?.let { (f, s) ->
            val r = f.toDouble() / s
            shift += ((r - done.toDouble() / total) * 4).coerceIn(-1.5, 1.5); lines += "You finish ${(r * 100).toInt()}% of ${kind.lowercase()}"
        }
        // Which you enjoy more, when asked against other kinds.
        prefs()[kind]?.takeIf { it.second >= 2 }?.let { (w, n) ->
            shift += ((w.toDouble() / n - 0.5) * 2).coerceIn(-1.0, 1.0); lines += "picked over other kinds $w of $n"
        }
        if (lines.isEmpty()) return null
        return (mean + shift.coerceIn(-2.0, 2.0)) to lines.joinToString(", ")
    }

    @Volatile private var prefsAt = 0L
    @Volatile private var prefsKept: Map<String, Pair<Int, Int>> = emptyMap()
    private fun prefs(): Map<String, Pair<Int, Int>> {
        if (System.currentTimeMillis() - prefsAt > 30_000) {
            prefsKept = app.stremiolite.Habits.kindPrefs(app.stremiolite.Events.all()) { app.stremiolite.Kinds.of(it) }
            prefsAt = System.currentTimeMillis()
        }
        return prefsKept
    }

    /** What fits now: the kind you usually watch at this hour, and your usual sitting today (minutes). */
    fun now(): Pair<String?, Int?> {
        val c = java.util.Calendar.getInstance()
        val log = app.stremiolite.ViewLog.all()
        val weekend = c.get(java.util.Calendar.DAY_OF_WEEK).let { it == java.util.Calendar.SATURDAY || it == java.util.Calendar.SUNDAY }
        return app.stremiolite.Habits.kindAt(log, { app.stremiolite.Kinds.of(it) }, c.get(java.util.Calendar.HOUR_OF_DAY)) to
            app.stremiolite.Habits.usualSitting(log, weekend)?.let { (it / 60_000).toInt() }
    }

    /** "this evening", "late tonight", for the pick's label. */
    fun moment(): String = when (java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)) {
        in 5..11 -> "this morning"; in 12..16 -> "this afternoon"; in 17..21 -> "this evening"; else -> "late tonight" }
}

/** A pick from the Taste lab: your groups' matches and what's connected to what you loved, unseen and unscored. */
object LabPicks {
    // The picks (and the one for now), worked out in the background and kept a minute.
    var kept by androidx.compose.runtime.mutableStateOf<List<Meta>>(emptyList())
        private set
    var forNowKept by androidx.compose.runtime.mutableStateOf<Meta?>(null)
        private set
    @Volatile private var keptAt = 0L
    @Volatile private var working = false
    fun refresh(force: Boolean = false) {
        if (working || (!force && System.currentTimeMillis() - keptAt < 60_000)) return
        working = true
        ModernPlatform.async({ all() to forNow() }) { r ->
            working = false; keptAt = System.currentTimeMillis()
            r.getOrNull()?.let { (a, n) -> kept = a; forNowKept = n }
        }
    }
    fun shuffle(current: String?): Meta? = kept.filter { it.id != current }.randomOrNull()

    fun all(): List<Meta> {
        val ranked = RankModel.all().mapTo(HashSet()) { it.id }
        fun seen(id: String) = Library.info(id)?.let { it.filmWatched || it.lastWatched > 0 } == true
        val fromGroups = GroupsModel.rows().flatMap { g -> GroupsModel.of(g).orEmpty().map { Meta(it.id, it.type, it.name, it.year, "", "", emptyList(), "", poster = Library.poster(it.id)) } }
        val fromThreads = ThreadsModel.seeds().flatMap { s -> ThreadsModel.of(s).orEmpty().map { Meta(it.id, it.type, it.name, it.year, "", "", emptyList(), "", poster = Library.poster(it.id)) } }
        return (fromGroups + fromThreads).filter { it.id !in ranked && !seen(it.id) }.distinctBy { it.id }
    }

    /**
     * A pick for now: the lab's picks, those of the kind you watch at this hour and short enough for your
     * usual sitting first (then the chance you'll love it), one of the best three.
     */
    fun forNow(): Meta? {
        val all = all()
        if (all.isEmpty()) return null
        val (kind, sitting) = runCatching { Habit.now() }.getOrDefault(null to null)
        fun fit(m: Meta): Double {
            var s = (Predicted.of(m.id, year = m.year)?.percent ?: 50) / 100.0
            if (kind != null && app.stremiolite.Kinds.of(m.id) == kind) s += 2
            val rt = app.stremiolite.Facts.known(m.id)?.runtime ?: 0
            if (sitting != null && rt > 0) s += if (rt <= sitting * 1.2) 1.0 else -0.5
            return s
        }
        FactsModel.want(all.take(30).map { it.id to it.type })
        return all.sortedByDescending { fit(it) }.take(3).randomOrNull()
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
    LaunchedEffect(fv) { HabitsModel.refresh(force = true) }
    val highlights = HabitsModel.keptLines
    val groups = remember(fv, gv) { GroupsModel.rows() }
    val n = remember { RankModel.all().size }
    var ver by remember { mutableStateOf(0) }
    val ranks = remember(ver) { RankModel.all().sortedByDescending { it.score } }
    val toScore = remember(ver) {
        val scored = ranks.mapTo(HashSet()) { it.id }
        AccountLibrary.infos().filter { it.id.startsWith("tt") && it.type != "other" && (it.filmWatched || it.lastWatched > 0) && it.id !in scored }
            .sortedByDescending { it.lastWatched }.take(12).map { Meta(it.id, it.type, it.name, "", "", "", emptyList(), "", poster = Library.poster(it.id)) }
    }
    var scoring by remember { mutableStateOf<Meta?>(null) }
    scoring?.let { s ->
        PanelShell("Score · ${s.name}", "Out of 10, in halves", { scoring = null }) {
            ScoreTitle(s.id, s.type, s.name, "", tv) { scoring = null; ver++ }
        }
    }
    val mostWatched = remember { AccountLibrary.infos().filter { it.id.startsWith("tt") }.sortedByDescending { it.watchedMs }.take(3).map { it.id to it.type } }
    LazyColumn(
        Modifier.fillMaxSize().then(if (tv) Modifier else Modifier.statusBarsPadding()),
        contentPadding = PaddingValues(horizontal = Space.side(tv), vertical = Space.top(tv)),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item { ScreenTop("Taste lab", tv, back = { Pages.back() }, line = "Experimental. Your profile and habits, and titles matched to them. It gets better the more you score.") }
        // To score: what you've watched or are watching that isn't scored yet (newest first); a tap scores it.
        if (toScore.isNotEmpty()) item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("TO SCORE · WATCHED, NOT SCORED YET", fontFamily = Mono, fontSize = T.small, color = Ink.amber)
                androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(toScore, key = { "ts:" + it.id }) { t ->
                        val ring = rememberFocus()
                        Column(Modifier.width(if (tv) 110.dp else 88.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f).focusLook(ring, RoundedCornerShape(8.dp), grow = true).clip(RoundedCornerShape(8.dp)).background(Ink.raised).clickable { scoring = t }) {
                                PosterImage(t.id, t.type, Library.poster(t.id), Modifier.fillMaxSize())
                            }
                            Text(t.name, fontFamily = Body, fontSize = T.small, color = Ink.dim, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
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
                    (if (g.members.size <= 2) " · score more like these to sharpen it" else ""), shown, colour = KindColour.of(g.name)) { MatchesPage.picked = g.members; MatchesPage.group = g.name; Pages.open(MatchesPage) }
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
private fun LabCard(title: String, line: String, art: List<Pair<String, String>> = emptyList(), badges: List<String> = emptyList(),
                    colour: Color? = null, open: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    val ring = rememberFocus()
    Row(Modifier.fillMaxWidth().focusLook(ring, shape).clip(shape)
        .background(Ink.raised)
        .clickable { open() }.padding(16.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (colour != null) Box(Modifier.width(10.dp).height(10.dp).clip(RoundedCornerShape(5.dp)).background(colour))
                Text("$title ›", fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.title, color = Ink.text)
            }
            Text(line, fontFamily = Body, fontSize = T.meta, color = Ink.dim, maxLines = 4, overflow = TextOverflow.Ellipsis)
        }
        // Posters only on a phone: on a TV the cards stay flat, so the list scrolls smoothly.
        if (!LocalTv.current) PosterFan(art, badges)
    }
}

/** Your habits: counted from what you play (on this device) and your library. */
@Composable
fun HabitsScreen(tv: Boolean) {
    @Suppress("UNUSED_VARIABLE") val fv = FactsModel.version
    LaunchedEffect(fv) { HabitsModel.refresh(force = true) }
    val sections = HabitsModel.kept
    val since = remember { app.stremiolite.ViewLog.since() }
    LazyColumn(
        Modifier.fillMaxSize().then(if (tv) Modifier else Modifier.statusBarsPadding()),
        contentPadding = PaddingValues(horizontal = Space.side(tv), vertical = Space.top(tv)),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            ScreenTop("Your stats", tv, back = { Pages.back() }, line = if (since == null) "From your library for now. Times, binges and finishing fill in from your next plays on this device."
                else "Counted from your library and everything played on this device since " +
                    java.text.SimpleDateFormat("d MMM", java.util.Locale.UK).format(java.util.Date(since)) + ".")
        }
        item {
            val parts = androidx.compose.runtime.produceState(emptyList<Pair<String, Int>>()) {
                value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { HabitsModel.dayParts() } }.value
            val (fin, started) = androidx.compose.runtime.produceState(0 to 0, fv) {
                value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { HabitsModel.seasons() } }.value
            if (parts.sumOf { it.second } > 0 || started > 0) Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Ink.raised).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)) {
                if (parts.sumOf { it.second } > 0) { Text("WHEN YOU WATCH", fontFamily = Mono, fontSize = T.small, color = Ink.amber); WhenBar(parts) }
                FinishRing(fin, started)
            }
        }
        sections.forEach { s ->
            item(key = s.title) {
                val ring = rememberFocus()
                Column(Modifier.fillMaxWidth().focusLook(ring, RoundedCornerShape(14.dp)).clip(RoundedCornerShape(14.dp)).background(Ink.raised).focusable().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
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
    LaunchedEffect(fv, gv, tv2) { HabitsModel.refresh(); LabPicks.refresh() }
    val lines = HabitsModel.keptLines
    val picks = LabPicks.kept
    val top = remember { RankModel.all().sortedByDescending { it.score }.take(3) }
    var at by remember { mutableStateOf(0) }
    LaunchedEffect(lines.size) { if (lines.size < 2) return@LaunchedEffect; while (true) { kotlinx.coroutines.delay(7_000); at = (at + 1) % lines.size } }
    var pick by remember(picks.size, LabPicks.forNowKept?.id) { mutableStateOf(LabPicks.forNowKept ?: picks.randomOrNull()) }
    LaunchedEffect(pick?.id) { pick?.let { runCatching { app.stremiolite.Events.offer(listOf(it.id)) } } }
    Column(Modifier.padding(horizontal = pad).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Ink.raised).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        val ring = rememberFocus()
        Row(Modifier.fillMaxWidth().focusLook(ring, RoundedCornerShape(10.dp)).clip(RoundedCornerShape(10.dp)).clickable { Pages.open(TasteLabPage) }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("TASTE LAB · EXPERIMENTAL", fontFamily = Mono, fontSize = T.small, color = Ink.amber)
                Text("Your taste, counted ›", fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.title, color = Ink.text)
                val l = lines.getOrNull(at.coerceIn(0, (lines.size - 1).coerceAtLeast(0)))
                androidx.compose.animation.Crossfade(l ?: "Score what you've watched: your profile, groups and habits build from it.", label = "trend") { t ->
                    Text(t, fontFamily = Body, fontSize = T.meta, color = Ink.dim, maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
            }
            if (!LocalTv.current) PosterFan(top.map { it.id to it.type }, top.map { it.shown }, 104.dp)
        }
        val p = pick
        if (p != null) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            val pr = rememberFocus()
            Column(Modifier.weight(1f).focusLook(pr, RoundedCornerShape(8.dp)).clip(RoundedCornerShape(8.dp)).clickable { onOpen(p) }.padding(4.dp)) {
                Text("A PICK FOR " + Habit.moment().uppercase(), fontFamily = Mono, fontSize = T.small, color = Ink.dim)
                Text(p.name, fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.body, color = Ink.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (picks.size > 1) Button("Shuffle", kind = Kind.Quiet) { pick = picks.filter { it.id != p.id }.randomOrNull() ?: p }
        }
    }
}


/** Each group's own colour, the same everywhere it shows. */
object KindColour {
    private val MAP = mapOf(
        "Superhero" to Color(0xFFE5484D), "Animation" to Color(0xFF9B6CF0), "Sports documentaries" to Color(0xFF46A758),
        "Documentaries" to Color(0xFF12A594), "Reality TV" to Color(0xFFD6409F), "Crime & mystery" to Color(0xFFB8455A),
        "Comedy" to Color(0xFFF5A524), "Sci-fi & fantasy" to Color(0xFF3E8EF0), "Thrillers & horror" to Color(0xFF6E6ADE),
        "Action & adventure" to Color(0xFFEF6C2E), "Drama" to Color(0xFF8B8D98),
    )
    fun of(kind: String): Color = MAP[kind] ?: Color(0xFF8B8D98)
}

/** A group's page header: the wide picture of your top-scored title in it, the group's name in its colour. */
@Composable
fun GroupBackdrop(group: String, id: String, type: String, count: Int) {
    val c = KindColour.of(group)
    Box(Modifier.fillMaxWidth().height(170.dp).clip(RoundedCornerShape(16.dp)).background(Ink.raised)) {
        if (id.startsWith("tt")) coil.compose.AsyncImage(model = "https://images.metahub.space/background/medium/$id/img", contentDescription = null,
            contentScale = androidx.compose.ui.layout.ContentScale.Crop, modifier = Modifier.fillMaxSize())
        else PosterImage(id, type, Library.poster(id), Modifier.fillMaxSize())
        Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Brush.verticalGradient(0.2f to Color.Transparent, 1f to c.copy(alpha = 0.85f))))
        Column(Modifier.align(Alignment.BottomStart).padding(16.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(group.uppercase(), fontFamily = Mono, fontSize = T.small, color = Color.White)
            Text("Matched to your $count", fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.title, color = Color.White)
        }
    }
}

/** Your year: the wide picture of what you watched most, one headline across it ("51 hours · mostly Crime & mystery"). */
@Composable
fun YourYear(open: (() -> Unit)? = null) {
    @Suppress("UNUSED_VARIABLE") val fv = FactsModel.version
    val y = androidx.compose.runtime.produceState<HabitsModel.Year?>(null, fv) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { runCatching { HabitsModel.year() }.getOrNull() }
    }.value ?: return
    val shape = RoundedCornerShape(16.dp)
    val ring = rememberFocus()
    Box(Modifier.fillMaxWidth().height(190.dp).focusLook(ring, shape).clip(shape).background(Ink.raised)
        .then(if (open != null) Modifier.clickable { open() } else Modifier.focusable())) {
        coil.compose.AsyncImage(model = "https://images.metahub.space/background/medium/${y.topId}/img", contentDescription = null,
            contentScale = androidx.compose.ui.layout.ContentScale.Crop, modifier = Modifier.fillMaxSize())
        Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Brush.verticalGradient(0.15f to Color.Transparent, 1f to Ink.scrim)))
        Column(Modifier.align(Alignment.BottomStart).padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("YOUR YEAR", fontFamily = Mono, fontSize = T.small, color = Ink.onAmber,
                modifier = Modifier.clip(RoundedCornerShape(4.dp)).background(Ink.amber).padding(horizontal = 6.dp, vertical = 2.dp))
            Text(y.headline, fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.heading, color = Ink.onScrim, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(y.line, fontFamily = Mono, fontSize = T.small, color = Ink.onScrim, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** When you watch, as one bar in four parts (Mornings, Afternoons, Evenings, Late nights). */
@Composable
fun WhenBar(parts: List<Pair<String, Int>>) {
    val total = parts.sumOf { it.second }
    if (total == 0) return
    val colours = listOf(Color(0xFFF5C26B), Color(0xFFEF8A3C), Color(0xFFB8455A), Color(0xFF5B5BD6))
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth().height(14.dp).clip(RoundedCornerShape(7.dp))) {
            parts.forEachIndexed { i, (_, n) -> if (n > 0) Box(Modifier.weight(n.toFloat()).fillMaxSize().background(colours[i])) }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            parts.forEachIndexed { i, (name, n) ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Box(Modifier.width(8.dp).height(8.dp).clip(RoundedCornerShape(4.dp)).background(colours[i]))
                    Text("$name ${n * 100 / total}%", fontFamily = Mono, fontSize = T.small, color = Ink.dim)
                }
            }
        }
    }
}

/** Seasons finished, as a ring with the share in the middle. */
@Composable
fun FinishRing(finished: Int, started: Int) {
    if (started == 0) return
    val share = finished.toFloat() / started
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Box(Modifier.width(76.dp).height(76.dp), contentAlignment = Alignment.Center) {
            val track = Ink.ground; val amber = Ink.amber
            androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
                val stroke = androidx.compose.ui.graphics.drawscope.Stroke(width = 9.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round)
                drawArc(track, 0f, 360f, false, style = stroke)
                drawArc(amber, -90f, 360f * share, false, style = stroke)
            }
            Text("${(share * 100).toInt()}%", fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.body, color = Ink.text)
        }
        Column {
            Text("Seasons finished", fontFamily = Body, fontSize = T.meta, color = Ink.dim)
            Text("$finished of $started", fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.title, color = Ink.text)
        }
    }
}


/**
 * The Basket's Your profile: a header like the Basket's other shelves, then three text cards, each opening
 * its own page: Your scores, Your stats, Your groups. Facts only.
 */
@Composable
fun ProfileShelf(pad: Dp) {
    @Suppress("UNUSED_VARIABLE") val fv = FactsModel.version
    // Each group's matches found in the background, one at a time, so opening a group is instant.
    LaunchedEffect(fv) { HabitsModel.refresh(); GroupsModel.ensure(); TasteMapModel.fill() }
    val ranks = remember(Library.version) { RankModel.all() }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.padding(horizontal = pad), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Glyph(androidx.compose.material.icons.Icons.Outlined.Person, Ink.amber, IconSize.inline)
            Text("Your profile", fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.title, color = Ink.text)
        }
        androidx.compose.foundation.layout.Box(Modifier.padding(horizontal = pad)) {
            ProfileCard("Open your profile", (if (ranks.isEmpty()) "" else "${ranks.size} scored · ") + "scores, stats, taste map, lists and groups", width = 340.dp) {
                Pages.open(ProfileHubPage)
            }
        }
    }
}

/** Your profile, all in one place: a card for each part, each opening its own page. */
object ProfileHubPage : Page()

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun ProfileHubScreen(tv: Boolean) {
    @Suppress("UNUSED_VARIABLE") val fv = FactsModel.version
    @Suppress("UNUSED_VARIABLE") val lv = YourLists.version
    val ranks = remember(Library.version) { RankModel.all() }
    val toScore = remember(Library.version) {
        val scored = ranks.mapTo(HashSet()) { it.id }
        AccountLibrary.infos().count { it.id.startsWith("tt") && it.type != "other" && (it.filmWatched || it.lastWatched > 0) && it.id !in scored }
    }
    val groups = remember(fv) { GroupsModel.rows() }
    val stat = HabitsModel.keptLines.firstOrNull()
    val mapped = remember { runCatching { org.json.JSONObject(TasteMapStore.load()).optJSONObject("entries")?.length() ?: 0 }.getOrDefault(0) }
    androidx.compose.foundation.lazy.LazyColumn(
        Modifier.fillMaxSize().then(if (tv) Modifier else Modifier.statusBarsPadding()),
        contentPadding = PaddingValues(horizontal = Space.side(tv), vertical = Space.top(tv)),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { ScreenTop("Your profile", tv, back = { Pages.back() }, line = "What you've told the app about your taste, and what it has worked out from what you watch.") }
        item {
            androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                ProfileCard("Your scores", if (ranks.isEmpty()) "Score what you've watched" else "${ranks.size} scored" + (if (toScore > 0) " · $toScore to score" else "")) { Pages.open(RankingsPage) }
                if (!tv) ProfileCard("Your taste map", if (mapped == 0) "Your titles on a wheel: your threads and what lifts your top scores" else "$mapped on your map · your threads") { Pages.open(TasteMapPage) }
                ProfileCard("Your stats", stat ?: "What you watch, when, and what you finish") { Pages.open(HabitsPage) }
                ProfileCard("Your lists", YourLists.filled().let { if (it == 0) "Favourites, surprises, not for you" else "$it of ${YourLists.DEFS.size} filled in" }) { Pages.open(YourListsPage) }
                ProfileCard("Your groups", if (groups.isEmpty()) "By kind, as you score" else groups.joinToString(" · ") { it.name }) { Pages.open(ProfilePage) }
            }
        }
    }
}

@Composable
private fun ProfileCard(title: String, line: String, width: Dp = 230.dp, open: () -> Unit) {
    val ring = rememberFocus()
    val shape = RoundedCornerShape(14.dp)
    Column(Modifier.width(width).height(104.dp).focusLook(ring, shape).clip(shape).background(Ink.raised).clickable { open() }.padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("$title ›", fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.body, color = Ink.text, maxLines = 1)
        Text(line, fontFamily = Body, fontSize = T.meta, color = Ink.dim, maxLines = 3, overflow = TextOverflow.Ellipsis)
    }
}
