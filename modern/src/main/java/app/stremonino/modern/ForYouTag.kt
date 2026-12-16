package app.stremonino.modern

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * In blue, on a title page's and Browse's header: only what your scores say, nothing guessed. "You scored 8.5"
 * for a title you've scored; "Your kind of thing" for one that's like a title you scored well, by fixed rules on
 * plain facts (core Alike: the same kind, and two specific things in common), with which title and what they
 * share under it: "Like The Last Dance 10 · basketball, NBA". Nothing when none pass: no link isn't a verdict.
 * Its facts are looked up as it shows ([browse]: once the remote has rested on it a moment).
 */
@Composable
fun ForYouTag(id: String, type: String, browse: Boolean = false) {
    val tt = id.substringBefore(':')
    val lv = Library.version
    val fv = FactsModel.version
    var shown by remember(tt) { mutableStateOf<Pair<String, String>?>(null) }
    androidx.compose.runtime.LaunchedEffect(tt, lv, fv) {
        suspend fun look() = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { runCatching { YourSimilar.line(tt) }.getOrNull() }
        shown = look()
        YourSimilar.ready()
        if (shown == null && tt.startsWith("tt") && !YourSimilar.full(tt)) {
            if (browse) kotlinx.coroutines.delay(600)
            val got = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching { app.stremiolite.Facts.fetch(Shared.text("tmdbKey"), listOf(tt to type), max = 1, full = true) }.getOrDefault(0)
            }
            if (got > 0) shown = look()
        }
    }
    val s = shown ?: return
    Column {
        Text(s.first, fontFamily = Mono, fontWeight = FontWeight.Bold, fontSize = T.meta, color = Ink.blue, maxLines = 1)
        if (s.second.isNotEmpty()) Text(s.second, fontFamily = Body, fontSize = T.meta, color = Ink.dim, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** The titles you've scored that one is like, by core Alike's rules (the same kind, and two specific things in common). */
object YourSimilar {
    /** A title you've scored set against one: what they share, and whether that's enough. */
    class Near(val id: String, val name: String, val score: Double, val kind: String, val link: app.stremiolite.Alike.Link)

    /** Scored under this, being like it isn't a recommendation. */
    private const val LIKED = 7.0

    /** [id]'s facts for the rules; null until they've been looked up. */
    private fun facts(id: String): app.stremiolite.Alike.Title? {
        val f = app.stremiolite.Facts.known(id) ?: return null
        val shelves = app.stremiolite.Alike.shelves(f.genres, f.keywords, f.name, f.about, f.cert, f.lang)
        return app.stremiolite.Alike.Title(app.stremiolite.Alike.kind(app.stremiolite.Kinds.of(id), shelves), f.keywords, (f.people + app.stremiolite.Interests.people(id).orEmpty().filter { it != "-" } + f.makers).distinct(), shelves, f.makers)
    }

    /** Its facts are known, and all of them (facts kept before build 593 lack its description, makers and age rating). */
    fun full(id: String) = (app.stremiolite.Facts.known(id)?.v ?: 0) >= 5

    // Your scored titles' facts, read once per change (a header asks on every title the remote rests on).
    @Volatile private var cached: Pair<Pair<Int, Int>, List<Pair<app.stremiolite.Rankings.Rank, app.stremiolite.Alike.Title>>>? = null
    private fun scored(): List<Pair<app.stremiolite.Rankings.Rank, app.stremiolite.Alike.Title>> {
        val at = Library.version to FactsModel.version
        cached?.let { if (it.first == at) return it.second }
        return RankModel.all().mapNotNull { r -> facts(r.id)?.let { r to it } }.also { cached = at to it }
    }
    fun forget() { cached = null; gaveUp = null; langs = null }

    /** In a language you've scored something in (not known yet: yes). */
    @Volatile private var langs: Pair<Pair<Int, Int>, Set<String>>? = null
    private fun spoken(id: String): Boolean {
        val l = app.stremiolite.Facts.known(id)?.lang.orEmpty()
        if (l.isEmpty() || l == "en") return true
        val at = Library.version to FactsModel.version
        val mine = langs?.takeIf { it.first == at }?.second ?: RankModel.all().mapNotNullTo(HashSet()) { app.stremiolite.Facts.known(it.id)?.lang?.ifEmpty { null } }.also { langs = at to it }
        return l in mine
    }
    /** What has to be looked up before anything can be compared: your scored titles, and what wasn't for you. */
    fun needs(): List<Pair<String, String>> = RankModel.all().map { it.id to it.type } + notMine().map { it.first to it.second }

    // Not for me: what you started and stopped, and "Everyone loves it, not me". A score you gave says more than either.
    @Volatile private var gaveUp: Pair<Pair<Int, Int>, List<Pair<String, app.stremiolite.Alike.Title>>>? = null
    private fun notMine(): List<Triple<String, String, String>> {
        val scored = RankModel.all().mapTo(HashSet()) { it.id }
        return (NotForMe.items().map { Triple(it.id, it.type, it.name) } + YourLists.of("notme").map { Triple(it.id, it.type, it.name) })
            .filter { it.first.startsWith("tt") && it.first !in scored }.distinctBy { it.first }
    }
    private fun stopped(): List<Pair<String, app.stremiolite.Alike.Title>> {
        val at = (Library.version + NotForMe.version + YourLists.version) to FactsModel.version
        gaveUp?.let { if (it.first == at) return it.second }
        return notMine().mapNotNull { (id, _, name) -> facts(id)?.let { name to it } }.also { gaveUp = at to it }
    }

    /** The titles that weren't for you that [id] is like, by the same rules, each with what they share. */
    fun against(id: String): List<Pair<String, app.stremiolite.Alike.Link>> {
        val mine = facts(id) ?: return emptyList()
        val self = app.stremiolite.Facts.known(id)?.name
        return stopped().filter { it.first != self }.map { (n, t) -> n to app.stremiolite.Alike.link(mine, t) }.filter { it.second.passes }
            .sortedByDescending { it.second.things.size }
    }

    /** Every scored title that shares anything specific with [id], the most in common first. */
    fun all(id: String): List<Near> {
        val mine = facts(id) ?: return emptyList()
        return scored().filter { it.first.id != id }.map { (r, t) -> Near(r.id, r.name, r.score, t.kind ?: "?", app.stremiolite.Alike.link(mine, t)) }
            .filter { it.link.things.isNotEmpty() }
            .sortedWith(compareByDescending<Near> { it.link.passes }.thenByDescending { it.link.shelf }.thenByDescending { it.link.things.size }.thenByDescending { it.score })
    }

    /** The one [id] is most like that you scored well; null with none, or when it's closer to what wasn't for you. */
    fun best(id: String, among: Set<String>? = null): Near? {
        if (NotForMe.has(id) || !spoken(id)) return null
        val liked = all(id).filter { it.link.passes && it.score >= LIKED && (among == null || it.id in among) }
        if (liked.isEmpty() || app.stremiolite.Alike.held(liked.map { it.link.things.size }, against(id).map { it.second.things.size })) return null
        return liked.first()
    }

    /** ("Your kind of thing", "Like The Last Dance 10 · basketball, NBA"), ("You scored 8.5", ""), or null. */
    fun line(id: String): Pair<String, String>? {
        RankModel.of(id)?.let { return ("You scored " + it.shown) to "" }
        return best(id)?.let { "Your kind of thing" to like(it) }
    }

    fun like(n: Near) = "Like " + short(n.name) + " " + num(n.score) + " · " + app.stremiolite.Alike.words(n.link.things)

    // Scored titles whose facts aren't known yet, each asked for once while the app runs.
    private val asked = java.util.Collections.synchronizedSet(HashSet<String>())
    suspend fun ready() {
        val todo = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            (RankModel.all().map { it.id to it.type } + notMine().map { it.first to it.second }).filter { it.first !in asked && !full(it.first) }
        }
        if (todo.isEmpty() || Shared.text("tmdbKey").isBlank()) return
        todo.forEach { asked += it.first }
        FactsModel.want(todo, full = true)
    }

    fun short(name: String) = name.substringBefore(" (").substringBefore(": ").trim()
    fun num(d: Double) = if (d % 1.0 == 0.0) d.toInt().toString() else "%.1f".format(java.util.Locale.UK, d)
}

/**
 * You › Checks › Your kind of thing: a few fixed titles that must get the blue line, or must not, and for each
 * what it shares with the titles you've scored, so a wrong link can be traced to the words behind it.
 */
object KindCheckPage : Page() {
    /** [like]: one of your scored titles it has to be linked to (any will do when empty). */
    class Case(val name: String, val year: String, val tv: Boolean, val want: Boolean, val like: String = "")
    class Result(val case: Case, val pass: Boolean, val why: String, val detail: String)

    val CASES = listOf(
        Case("It's a Wonderful Life", "1946", false, false),
        Case("Call the Midwife: Sisters in Arms", "2026", true, false),
        Case("Blue Eye Samurai", "2023", true, true, like = "Arcane"),
        Case("Novak Djokovic: The Wolf in Winter", "2026", false, true, like = "Break Point"),
        Case("The Redeem Team", "2022", false, true),
        Case("Starting 5", "2024", true, true),
    )
    val results = androidx.compose.runtime.mutableStateListOf<Result>()
    var running by mutableStateOf(false)
    var open by mutableStateOf("")

    fun summary() = when { running -> "checking…"; results.isEmpty() -> "not run yet"; else -> "${results.count { it.pass }} of ${results.size} passed" }

    fun run() {
        val tmdb = Shared.text("tmdbKey")
        if (running || tmdb.isBlank()) return
        running = true; results.clear()
        ModernPlatform.async({
            // Every scored title's facts first, so nothing passes only because they're missing.
            runCatching { app.stremiolite.Facts.fetch(tmdb, RankModel.all().map { it.id to it.type }, max = 80, full = true) }
            YourSimilar.forget()
            CASES.map { c -> runCatching { check(tmdb, c) }.getOrElse { Result(c, false, "couldn't check: " + it.message, "") } }
        }) { r ->
            running = false
            r.getOrNull()?.let { l -> results += l; app.stremiolite.DebugLog.add("Your kind of thing: " + l.joinToString(" · ") { (if (it.pass) "pass " else "FAIL ") + it.case.name + " (" + it.why + ")" }) }
        }
    }

    private fun check(tmdb: String, c: Case): Result {
        val id = app.stremiolite.Litmus.imdbOf(tmdb, app.stremiolite.Litmus.Start(c.name, c.year, c.tv)) ?: return Result(c, false, "TMDB didn't find it", "")
        app.stremiolite.Facts.fetch(tmdb, listOf(id to (if (c.tv) "series" else "movie")), max = 1, full = true)
        val f = app.stremiolite.Facts.known(id) ?: return Result(c, false, "couldn't look up its facts", "")
        val near = YourSimilar.all(id)
        val best = YourSimilar.best(id)
        val shelves = app.stremiolite.Alike.shelves(f.genres, f.keywords, f.name, f.about, f.cert, f.lang)
        // The link asked for (Break Point), or any you scored well.
        val found = if (c.like.isEmpty() || best == null) best else near.firstOrNull { it.link.passes && it.name.startsWith(c.like) }
        val detail = "Kind: " + (app.stremiolite.Alike.kind(app.stremiolite.Kinds.of(id), shelves) ?: "?") + (if (shelves.isEmpty()) "" else "\nShelf: " + shelves.joinToString(", ")) +
            (if (f.cert.isEmpty()) "" else "\nAge rating: " + f.cert) + "\nKeywords: " + f.keywords.joinToString(", ").ifEmpty { "none on TMDB" } +
            "\n\nIn common with your scores:\n" + near.take(6).joinToString("\n") { n ->
                "${n.name} ${YourSimilar.num(n.score)} (${n.kind}): ${n.link.things.joinToString(", ")}" +
                    (if (n.link.passes) " ✓" else if (!n.link.sameKind) " · another kind" else " · not enough")
            }.ifEmpty { "nothing specific" } +
            YourSimilar.against(id).take(4).let { l -> if (l.isEmpty()) "" else "\n\nLike what wasn't for you:\n" + l.joinToString("\n") { (n, k) -> n + ": " + k.things.joinToString(", ") } +
                (if (best == null && near.any { it.link.passes && it.score >= 7 }) "\nso the line is held back" else "") }
        return Result(c, (found != null) == c.want, best?.let { YourSimilar.like(it) } ?: "no line", detail)
    }
}

@Composable
fun KindCheckScreen(tv: Boolean) {
    YouList(tv, KindCheckPage.list) {
        item { ScreenTop("Your kind of thing", tv, back = { Pages.back() },
            line = "The video shop test: told you liked one, would a clerk hand you the other, and would it feel obvious? The same narrow shelf is enough (two tennis documentaries, two adult animated dramas); anywhere else it takes the same kind and two specific things in common. The first two here must stay blank; the rest must get the line.") }
        item { androidx.compose.foundation.layout.Box { Button(if (KindCheckPage.running) "Checking…" else if (KindCheckPage.results.isEmpty()) "Run the check" else "Run again · " + KindCheckPage.summary(),
            primary = !KindCheckPage.running) { KindCheckPage.run() } } }
        if (Shared.text("tmdbKey").isBlank()) item { Text("Needs a TMDB key (You › Checks › Other keys).", fontFamily = Body, fontSize = T.meta, color = Ink.dim) }
        KindCheckPage.results.forEach { r -> item(key = "kc-" + r.case.name) {
            Column {
                ListLine((if (r.pass) "Pass · " else "Fail · ") + r.case.name, r.why + " ›", tv) { KindCheckPage.open = if (KindCheckPage.open == r.case.name) "" else r.case.name }
                if (KindCheckPage.open == r.case.name) Text(r.detail, fontFamily = Body, fontSize = T.meta, color = Ink.dim,
                    modifier = androidx.compose.ui.Modifier.padding(start = 16.dp, top = 4.dp, bottom = 8.dp))
            }
        } }
    }
}
