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
        // Your tastes (the survey, and what stood out after watching), as words to find in a pick's flavour.
        val you = app.stremiolite.Taste.profile(app.stremiolite.AccountLibrary.raw(app.stremiolite.Taste.ID))
        fun yours(id: String) = app.stremiolite.Flavour.known(id)?.count { tag -> you.any { it in tag } } ?: 0
        val seedByName = seeds.associateBy { it.name }
        FlavourModel.want(seeds.map { app.stremiolite.Flavour.Title(it.id, it.name, "", it.type) } +
            count.values.map { (p, _) -> app.stremiolite.Flavour.Title(p.id, p.name, p.year, p.type) })
        val no = LikesModel.all().filter { it.verdict == app.stremiolite.Likes.DOWN }.mapTo(HashSet()) { it.id }
        return count.values.filter { (p, _) -> p.id !in exclude && p.id !in no && !(p.type == "movie" && Library.info(p.id)?.filmWatched == true) }
            // Most of yours first; among equals, each seed's best, then each seed's second… (a mix, not one seed's list).
            .sortedWith(compareByDescending<Pair<ForYou.Pick, MutableList<String>>> { it.second.size }
                .thenByDescending { app.stremiolite.Flavour.overlap(app.stremiolite.Flavour.known(it.first.id), taste).coerceAtMost(3) + yours(it.first.id).coerceAtMost(2) }
                .thenBy { place[it.first.id] ?: 0 })
            .take(max)
            .map { (p, by) ->
                // Why, when the flavours say: what it shares with the title it's like ("dry humour · like Frasier").
                val seedTags = seedByName[by.first()]?.let { app.stremiolite.Flavour.known(it.id) }.orEmpty()
                val shared = app.stremiolite.Flavour.known(p.id)?.firstOrNull { it in seedTags }
                val like = if (by.size >= 2) "like ${by.size} of yours" else "like ${by.first()}"
                Pick(p.id, p.type, p.name, p.year, by.size, if (shared != null) "$shared · $like" else like)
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

    @Synchronized fun want(titles: List<app.stremiolite.Flavour.Title>) {
        if (Shared.text("geminiKey").isBlank()) return
        titles.filter { it.id.startsWith("tt") && app.stremiolite.Flavour.known(it.id) == null }.forEach { waiting.putIfAbsentCompat(it.id, it) }
        kick()
    }

    private fun <K, V> java.util.LinkedHashMap<K, V>.putIfAbsentCompat(k: K, v: V) { if (!containsKey(k)) put(k, v) }

    @Synchronized private fun kick() {
        if (busy || waiting.isEmpty()) return
        val now = System.currentTimeMillis() / 3_600_000L
        if (now != hour) { hour = now; sent = 0 }
        if (sent >= 6) return
        sent++
        busy = true
        val batch = waiting.values.take(25)
        batch.forEach { waiting.remove(it.id) }
        ModernPlatform.async({ app.stremiolite.Flavour.describe(Shared.text("geminiKey"), batch) }) { r ->
            app.stremiolite.DebugLog.add("Flavour: ${r.getOrNull() ?: 0} of ${batch.size} described" + (r.exceptionOrNull()?.let { " (" + it.message + ")" } ?: ""))
            android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ synchronized(this) { busy = false }; kick() }, 60_000)
        }
    }

    /** Your tiered titles, described first (once, after the app has settled). */
    fun start() {
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
            want(TiersModel.all().map { app.stremiolite.Flavour.Title(it.id, it.name, "", it.type) })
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
        item(key = "suggest") {
            SuggestRow("More " + Tiers.plural(p.tier).lowercase() + " like these", all.map { ListSuggest.Seed(it.id, it.type, it.name) },
                all.mapTo(HashSet()) { it.id }, tv, onOpen)
        }
    }
}
