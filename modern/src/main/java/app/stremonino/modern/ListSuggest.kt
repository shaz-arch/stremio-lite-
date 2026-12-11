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
        val no = LikesModel.all().filter { it.verdict == app.stremiolite.Likes.DOWN }.mapTo(HashSet()) { it.id }
        return count.values.filter { (p, _) -> p.id !in exclude && p.id !in no && !(p.type == "movie" && Library.info(p.id)?.filmWatched == true) }
            // Most of yours first; among equals, each seed's best, then each seed's second… (a mix, not one seed's list).
            .sortedWith(compareByDescending<Pair<ForYou.Pick, MutableList<String>>> { it.second.size }.thenBy { place[it.first.id] ?: 0 })
            .take(max)
            .map { (p, by) -> Pick(p.id, p.type, p.name, p.year, by.size, if (by.size >= 2) "like ${by.size} of yours" else "like ${by.first()}") }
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
