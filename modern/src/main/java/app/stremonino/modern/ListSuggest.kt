package app.stremonino.modern

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.stremiolite.ForYou
import app.stremiolite.Meta
import app.stremiolite.Tiers

/**
 * Suggestions for a list from what's on it: each title's TMDB recommendations, those that come up
 * for several of the list's titles first ("like 3 of yours"), leaving out what's on it already, what
 * you've said isn't for you and films you've watched. Worked out in the background, a few at a time.
 */
object ListSuggest {
    class Seed(val id: String, val type: String, val name: String)
    class Pick(val id: String, val type: String, val name: String, val year: String, val matches: Int, val like: String)

    /** Blocking. Up to [max] picks from up to 8 of [seeds]. */
    fun find(seeds: List<Seed>, exclude: Set<String>, max: Int = 12): List<Pick> {
        val key = Shared.text("tmdbKey")
        if (key.isBlank()) return emptyList()
        val count = LinkedHashMap<String, Pair<ForYou.Pick, MutableList<String>>>()
        // Where each pick first came in its seed's list (0 = that seed's best), so ties take turns between seeds.
        val place = HashMap<String, Int>()
        seeds.filter { it.id.startsWith("tt") }.take(8).forEach { s ->
            val got = runCatching { ForYou.findSimilar(key, s.type, s.id, s.name) }.getOrDefault(emptyList())
            got.forEachIndexed { i, p ->
                count.getOrPut(p.id) { p to mutableListOf() }.second += s.name
                place[p.id] = minOf(place[p.id] ?: Int.MAX_VALUE, i)
            }
        }
        // How each feels (Gemini, worked out in the background): picks that share the list's flavour come up among equals.
        val taste = seeds.flatMap { app.stremiolite.Flavour.known(it.id).orEmpty() }.toHashSet()
        // Your taste in points (TasteModel): how well each pick's flavour suits you.
        val you = TasteModel.profile()
        val fit = HashMap<String, app.stremiolite.TasteScore.Match>()
        fun fit(id: String) = fit.getOrPut(id) { app.stremiolite.TasteScore.match(you, app.stremiolite.Flavour.known(id).orEmpty()) }
        val seedByName = seeds.associateBy { it.name }
        // With the blue line on, a list's suggestions go by what's on the list alone, not by mood words.
        if (!BlueLine.on) FlavourModel.want(seeds.map { app.stremiolite.Flavour.Title(it.id, it.name, "", it.type) } +
            count.values.map { (p, _) -> app.stremiolite.Flavour.Title(p.id, p.name, p.year, p.type) })
        val no = LikesModel.all().filter { it.verdict == app.stremiolite.Likes.DOWN }.mapTo(HashSet()) { it.id }
        return count.values.filter { (p, _) -> p.id !in exclude && p.id !in no && !(p.type == "movie" && Library.info(p.id)?.filmWatched == true) && (BlueLine.on || fit(p.id).score > -3) }
            // Most of yours first; among equals, each seed's best, then each seed's second… (a mix, not one seed's list).
            .sortedWith(compareByDescending<Pair<ForYou.Pick, MutableList<String>>> { it.second.size }
                .thenByDescending { if (BlueLine.on) 0 else app.stremiolite.Flavour.overlap(app.stremiolite.Flavour.known(it.first.id), taste).coerceAtMost(3) + fit(it.first.id).score.coerceIn(-3.0, 4.0).toInt() }
                .thenBy { place[it.first.id] ?: 0 })
            .take(max)
            .map { (p, by) ->
                // Why, when the flavours say: what it shares with the title it's like ("dry humour · like Frasier").
                val seedTags = seedByName[by.first()]?.let { app.stremiolite.Flavour.known(it.id) }.orEmpty()
                val shared = if (BlueLine.on) null else fit(p.id).why ?: app.stremiolite.Flavour.known(p.id)?.firstOrNull { it in seedTags }
                val like = if (by.size >= 2) "like ${by.size} of yours" else "like ${by.first()}"
                Pick(p.id, p.type, p.name, p.year, by.size, if (shared != null) "$shared · $like" else like)
            }
    }
}

/**
 * Your taste in points (core TasteScore), worked out again when your answers change or a minute
 * has passed (new flavours come in the background).
 */
object TasteModel {
    @Volatile private var cached: Triple<String, Long, app.stremiolite.TasteScore.Profile>? = null

    fun profile(): app.stremiolite.TasteScore.Profile {
        val raw = app.stremiolite.AccountLibrary.raw(app.stremiolite.Taste.ID).orEmpty()
        val now = System.currentTimeMillis()
        cached?.let { (r, at, p) -> if (r == raw && now - at < 60_000) return p }
        val no = runCatching { LikesModel.all().filter { it.verdict == app.stremiolite.Likes.DOWN }.map { it.id } }.getOrDefault(emptyList())
        val sig = HashMap(runCatching { app.stremiolite.Signals.weights() }.getOrDefault(emptyMap()))
        // Already in your Basket (from before it was tracked): committing to it counts too.
        runCatching { app.stremiolite.Basket.parse(app.stremiolite.AccountLibrary.raw(app.stremiolite.Basket.ID)) }.getOrDefault(emptyList())
            .forEach { if (it.id !in sig) sig[it.id] = 0.8 }
        val p = app.stremiolite.TasteScore.build(raw, { app.stremiolite.Flavour.known(it) }, no, sig)
        cached = Triple(raw, now, p)
        return p
    }
}

/**
 * "New for you": what's trending, in cinemas and airing now, kept to what scores for your taste,
 * best first. Nothing until your answers have taught it something.
 */
object NewForYou {
    class Pick(val id: String, val type: String, val name: String, val year: String, val caption: String, val score: Double)
    @Volatile var last: List<Pick>? = null

    /** Blocking. */
    fun find(max: Int = 12): List<Pick> {
        val key = Shared.text("tmdbKey")
        val you = TasteModel.profile()
        if (key.isBlank() || you.empty) return emptyList()
        val all = runCatching { app.stremiolite.ForYou.fresh(key) }.getOrDefault(emptyList())
        FlavourModel.want(all.map { app.stremiolite.Flavour.Title(it.pick.id, it.pick.name, it.pick.year, it.pick.type) })
        val no = LikesModel.all().filter { it.verdict == app.stremiolite.Likes.DOWN }.mapTo(HashSet()) { it.id }
        val tiered = TiersModel.all().mapTo(HashSet()) { it.id }
        return all.asSequence()
            .filter { it.pick.id.startsWith("tt") && it.pick.id !in no && it.pick.id !in tiered && Library.info(it.pick.id)?.filmWatched != true }
            .map { f -> f to app.stremiolite.TasteScore.match(you, app.stremiolite.Flavour.known(f.pick.id).orEmpty() + f.genres) }
            .filter { (_, m) -> m.score >= 0.8 && m.against == null }
            .sortedByDescending { it.second.score }
            .take(max)
            .map { (f, m) -> Pick(f.pick.id, f.pick.type, f.pick.name, f.pick.year, m.caption() ?: f.note, m.score) }
            .toList().also { last = it }
    }
}

/** The "New for you" row; nothing when it has nothing that suits. */
@Composable
fun NewForYouRow(tv: Boolean, pad: androidx.compose.ui.unit.Dp, onOpen: (Meta) -> Unit) {
    if (BlueLine.on) return
    var picks by remember { mutableStateOf(NewForYou.last) }
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(800)
        ModernPlatform.async({ NewForYou.find() }) { r -> r.getOrNull()?.let { picks = it } }
    }
    val p = picks ?: return
    if (p.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.padding(horizontal = pad)) {
            Text("New for you", fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.title, color = Ink.text)
            Text("Trending and just out, picked by your taste", fontFamily = Body, fontSize = T.small, color = Ink.dim)
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(if (tv) 14.dp else 10.dp), contentPadding = PaddingValues(horizontal = pad)) {
            items(p, key = { it.id }) { s ->
                val m = Meta(s.id, s.type, s.name, s.year, "", "", emptyList(), "", poster = Library.poster(s.id))
                Poster(m, tv, caption = s.caption) { onOpen(m) }
            }
        }
    }
}

/**
 * Flavour in the background (with your Gemini key): titles waiting to be described, sent 25 at a time,
 * a minute apart, at most six batches an hour, never while you wait for anything.
 */
object FlavourModel {
    private val waiting = java.util.LinkedHashMap<String, app.stremiolite.Flavour.Title>()
    @Volatile private var busy = false
    private var hour = 0L
    private var sent = 0
    /** Goes up as titles are described, so guesses on screen fill in. */
    var version by androidx.compose.runtime.mutableIntStateOf(0)
        private set

    /** What a title's meaning fingerprint is made from: its name, year, kind, tags and (when known) description. */
    fun fingerprintOf(t: app.stremiolite.Flavour.Title): app.stremiolite.Embed.Title {
        val about = runCatching { app.stremiolite.TitleDetails.known(t.type, t.id)?.description }.getOrNull().orEmpty()
        return app.stremiolite.Embed.Title(t.id, app.stremiolite.Embed.text(t.name, t.year, t.type, app.stremiolite.Flavour.known(t.id).orEmpty(), about))
    }

    /** One title described straight away (a title page you've just opened), ahead of the queue. */
    fun now(t: app.stremiolite.Flavour.Title) {
        if (!t.id.startsWith("tt") || (app.stremiolite.Flavour.known(t.id) != null && app.stremiolite.Interests.people(t.id) != null &&
                (Shared.text("geminiKey").isBlank() || app.stremiolite.Embed.known(t.id) != null))) return
        val gemini = Shared.text("geminiKey"); val tmdb = Shared.text("tmdbKey")
        if (gemini.isBlank() && tmdb.isBlank()) return
        ModernPlatform.async({
            if (tmdb.isNotBlank()) runCatching { app.stremiolite.Interests.fetch(tmdb, listOf(t)) }
            if (app.stremiolite.Flavour.known(t.id) == null) { if (gemini.isNotBlank()) app.stremiolite.Flavour.describe(gemini, listOf(t)) else app.stremiolite.Flavour.keywords(tmdb, listOf(t)) }
            if (gemini.isNotBlank()) runCatching { app.stremiolite.Embed.fetch(gemini, listOf(fingerprintOf(t))) }
        }) { version++ }
    }

    @Synchronized fun want(titles: List<app.stremiolite.Flavour.Title>) {
        if (Shared.text("geminiKey").isBlank() && Shared.text("tmdbKey").isBlank()) return
        val fingerprints = Shared.text("geminiKey").isNotBlank()
        titles.filter { it.id.startsWith("tt") && (app.stremiolite.Flavour.known(it.id) == null || app.stremiolite.Interests.people(it.id) == null ||
            (fingerprints && app.stremiolite.Embed.known(it.id) == null)) }
            .forEach { waiting.putIfAbsentCompat(it.id, it) }
        kick()
    }

    private fun <K, V> java.util.LinkedHashMap<K, V>.putIfAbsentCompat(k: K, v: V) { if (!containsKey(k)) put(k, v) }

    @Synchronized private fun kick() {
        if (busy || waiting.isEmpty()) return
        val now = System.currentTimeMillis() / 3_600_000L
        if (now != hour) { hour = now; sent = 0 }
        if (sent >= 40) return
        sent++
        busy = true
        val batch = waiting.values.take(25)
        batch.forEach { waiting.remove(it.id) }
        // Gemini when there's a key (richer words), else TMDB's keywords.
        val gemini = Shared.text("geminiKey")
        val tmdb = Shared.text("tmdbKey")
        ModernPlatform.async({
            // Who's in them too (for your interests in people), with the TMDB key.
            if (tmdb.isNotBlank()) runCatching { app.stremiolite.Interests.fetch(tmdb, batch) }
            val n = if (gemini.isNotBlank()) app.stremiolite.Flavour.describe(gemini, batch.filter { app.stremiolite.Flavour.known(it.id) == null })
                else app.stremiolite.Flavour.keywords(tmdb, batch)
            if (gemini.isNotBlank()) runCatching { app.stremiolite.Embed.fetch(gemini, batch.map { fingerprintOf(it) }) }
            n
        }) { r ->
            app.stremiolite.DebugLog.add("Flavour (" + (if (gemini.isNotBlank()) "Gemini" else "TMDB keywords") + "): ${r.getOrNull() ?: 0} of ${batch.size} described" + (r.exceptionOrNull()?.let { " (" + it.message + ")" } ?: ""))
            version++
            android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ synchronized(this) { busy = false }; kick() }, 15_000)
        }
    }

    /** Your playlists, Basket and liked titles, described first (once, after the app has settled). */
    fun start() {
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
            val basket = runCatching { app.stremiolite.Basket.parse(app.stremiolite.AccountLibrary.raw(app.stremiolite.Basket.ID)) }.getOrDefault(emptyList())
            val liked = app.stremiolite.Taste.parse(app.stremiolite.AccountLibrary.raw(app.stremiolite.Taste.ID)).filter { it.verdict == app.stremiolite.Taste.UP }
            want(TiersModel.all().map { app.stremiolite.Flavour.Title(it.id, it.name, "", it.type) } +
                basket.map { app.stremiolite.Flavour.Title(it.id, it.name, it.year, it.type) } +
                liked.map { app.stremiolite.Flavour.Title(it.id, it.name, "", it.type) } +
                RankModel.all().map { app.stremiolite.Flavour.Title(it.id, it.name, it.year, it.type) })
        }, 90_000)
    }
}

/** A row of suggestions for a list ([seeds] its titles); nothing without a TMDB key or before they're found. */
@Composable
fun SuggestRow(title: String, seeds: List<ListSuggest.Seed>, exclude: Set<String>, tv: Boolean, onOpen: (Meta) -> Unit) {
    val key = seeds.joinToString(",") { it.id }
    var picks by remember(key) { mutableStateOf<List<ListSuggest.Pick>?>(null) }
    LaunchedEffect(key) {
        if (seeds.isEmpty()) { picks = emptyList(); return@LaunchedEffect }
        kotlinx.coroutines.delay(600)   // after the page has come in
        ModernPlatform.async({ ListSuggest.find(seeds, exclude) }) { r -> picks = r.getOrNull().orEmpty() }
    }
    val p = picks ?: return
    if (p.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 10.dp)) {
        Text(title, fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.title, color = Ink.text)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(if (tv) 14.dp else 10.dp)) {
            items(p, key = { it.id }) { s ->
                val m = Meta(s.id, s.type, s.name, s.year, "", "", emptyList(), "", poster = Library.poster(s.id))
                Poster(m, tv, caption = s.like) { onOpen(m) }
            }
        }
    }
}

/** A tier as a ready-made list (Basket › Staples…): its titles, then suggestions like them. */
class TierPage(val tier: String) : Page()

@Composable
fun TierScreen(p: TierPage, tv: Boolean, onOpen: (Meta) -> Unit) {
    @Suppress("UNUSED_VARIABLE") val v = Library.version
    val all = TiersModel.all().filter { it.tier == p.tier }.reversed()
    val marks = MyQueue.lists().marks
    LazyColumn(
        Modifier.fillMaxSize().then(if (tv) Modifier else Modifier.statusBarsPadding()),
        state = p.list,
        contentPadding = PaddingValues(horizontal = Space.side(tv), vertical = Space.top(tv)),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                ScreenTop(Tiers.plural(p.tier), tv, back = { Pages.back() }, line = Tiers.line(p.tier))
                if (all.isEmpty()) Text("Nothing yet. Add titles from their page (Survey, or Lists).", fontFamily = Body, fontSize = T.label, color = Ink.dim)
            }
        }
        items(all, key = { it.id }) { e ->
            val m = Meta(e.id, e.type, e.name, "", "", "", emptyList(), "", poster = Library.poster(e.id))
            MetaLine(m, marks[m.id] ?: "", tv, extra = (if (e.type == "series") "Show" else "Film") +
                (if (e.whens.isNotEmpty()) " · " + e.whens.joinToString(", ") { Tiers.whenName(it) } else "")) { onOpen(m) }
        }
        if (p.tier == Tiers.MAIN) item(key = "new") { NewForYouRow(tv, 0.dp, onOpen) }
        item(key = "suggest") {
            SuggestRow("More " + Tiers.plural(p.tier).lowercase() + " like these", all.map { ListSuggest.Seed(it.id, it.type, it.name) },
                all.mapTo(HashSet()) { it.id }, tv, onOpen)
        }
    }
}
