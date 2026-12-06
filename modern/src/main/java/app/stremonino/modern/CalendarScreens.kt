package app.stremonino.modern

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.stremiolite.AccountLibrary
import app.stremiolite.Basket
import app.stremiolite.ComingSoon
import app.stremiolite.FilmDates
import app.stremiolite.FollowedShows
import app.stremiolite.Following
import app.stremiolite.Full
import app.stremiolite.Meta
import app.stremiolite.NextWatch
import app.stremiolite.Queue
import app.stremiolite.Releases
import app.stremiolite.TitleDetails
import app.stremiolite.WaitingList
import org.json.JSONObject

/**
 * The Calendar, as Classic's: the next 30 days of episodes for the shows you follow and the
 * dates of films you're waiting on, following, lining up or have in the basket, by day. The
 * shows and dates come from the shared [FollowedShows] (the same as Classic and Linux).
 */
object CalendarModel {
    var version by mutableStateOf(0)
        private set
    private var installed = false
    private var started = false

    private fun rec(): JSONObject? = AccountLibrary.raw(Following.ID)?.let { runCatching { JSONObject(it) }.getOrNull() }

    private fun install() {
        if (installed) return
        installed = true
        FollowedShows.host = object : FollowedShows.Host {
            override fun addons() = HomeModel.addonsNow()
            override fun followed(lists: List<Pair<String, String>>) =
                Following.shows(AccountLibrary.infos(), rec(), lists, Shared.flag("autoFollow"))
            override fun continuing() = AccountLibrary.infos().filter { it.type == "series" && it.continuing }.map { it.id to it.name }
            override fun fetchShow(id: String): Full = addons().let { all -> TitleDetails.load(all, HomeModel.metaSource(all, "series", id), "series", id) }
            override fun readSaved(): String? = file()?.takeIf { it.exists() }?.readText()
            override fun writeSaved(o: JSONObject) { file()?.writeText(o.toString()) }
            override fun calendarFilms(): List<FilmDates.Film> {
                val waits = WaitingList.parse(AccountLibrary.raw(WaitingList.ID)).filter { it.type == "movie" }.map { FilmDates.Film(it.id, it.name, it.year) }
                val follows = Following.films(rec()).map { FilmDates.Film(it.id, it.name, it.year) }
                val next = NextWatch.parse(AccountLibrary.raw(NextWatch.ID)).filter { it.type == "movie" }.map { FilmDates.Film(it.id, it.name, it.year) }
                val basket = Basket.parse(AccountLibrary.raw(Basket.ID)).filter { it.type == "movie" }.map { FilmDates.Film(it.id, it.name, it.year) }
                return (waits + follows + next + basket).distinctBy { it.id }
            }
            override fun tmdbKey() = Shared.text("tmdbKey")
            override fun region() = Shared.text("watchRegion").ifEmpty { "GB" }
            override fun stopped() = Following.stopped(rec())
        }
    }

    private fun file() = HomeModel.dir?.let { java.io.File(it, "shows.json") }

    /** Reads the saved copy at once, then fetches (shows hourly, film dates fresh each time it opens). */
    fun open() {
        install()
        FollowedShows.warm { version++ }
        FollowedShows.load(onProgress = { version++ }) { version++ }
        if (!started) {
            started = true
            FollowedShows.refreshFilms(force = true) { FollowedShows.filmsTried(); version++ }
        }
    }

    /** For the Watching line: "3 this week". */
    fun summary(): String { prime(); return summaryNow() }

    /** Sets up the shows' copy (on the screen's thread), so [summaryNow] only reads. */
    fun prime() {
        install()
        if (!started && !warmed) { warmed = true; FollowedShows.warm { version++ } }
    }
    private var warmed = false

    /** The Basket line from what's loaded, without starting anything: safe off the screen's thread. */
    fun summaryNow(): String {
        val week = FollowedShows.weekCount() ?: return "next 30 days"
        val month = FollowedShows.shows().sumOf { Releases.upcoming(it).size } + FollowedShows.filmEvents().orEmpty().size
        val recent = FollowedShows.shows().sumOf { Releases.recent(it, Releases.day(RECENT)).size }
        return listOfNotNull("$month in the next 30 days", week.takeIf { it > 0 }?.let { "$it this week" }, recent.takeIf { it > 0 }?.let { "$it just out" })
            .joinToString(" · ")
    }

    fun status(): String {
        val films = FollowedShows.filmEvents()
        val n = FollowedShows.shows().sumOf { Releases.upcoming(it).size } + films.orEmpty().size
        return when {
            FollowedShows.isLoading() -> "Checking ${FollowedShows.followedTotal()} shows… ${FollowedShows.checkedSoFar()} done"
            n == 0 && films == null -> "Finding film dates…"
            n == 0 -> "Nothing dated in the next 30 days. Shows you follow and films you're waiting on, lining up or have in the basket show here."
            else -> "Next 30 days · ${FollowedShows.followedTotal()} shows followed" +
                (films?.map { it.film.id }?.distinct()?.size?.takeIf { it > 0 }?.let { " · $it films" } ?: "")
        }
    }

    /** How many days back "just out" goes (episodes that came out while you were away). */
    private const val RECENT = 3

    /** Episodes and films together, by day (the last few days first, marked "just out"); each opens its page. */
    fun groups(): List<Pair<String, List<Queue.Item>>> {
        val films = FollowedShows.filmEvents().orEmpty()
        val today = Releases.day()
        val eps = FollowedShows.shows().flatMap { sh -> (Releases.recent(sh, Releases.day(RECENT)) + Releases.upcoming(sh)).distinctBy { it.id }.map { sh to it } }
        val days = (eps.map { it.second.released } + films.map { it.day }).distinct().sorted()
        return days.map { day ->
            (if (day < today) "Just out · " + Releases.dayName(day) else Releases.dayName(day)) to (
                eps.filter { it.second.released == day }
                    .sortedWith(compareBy<Pair<Full, app.stremiolite.Video>> { it.first.name }.thenBy { it.second.season }.thenBy { it.second.episode })
                    .map { (sh, ep) ->
                        val line = listOf(epLabel(ep), if (Releases.opensSeason(ep)) "new season" else "", ep.title).filter { it.isNotBlank() }.joinToString(" · ")
                        Queue.Item(ep.id, "series", sh.name, "", line, sh.id)
                    } +
                    films.filter { it.day == day }.map { e -> Queue.Item(e.film.id, "movie", e.film.name, e.film.year, "Film · ${e.what}", e.film.id) }
                )
        }
    }

    /** What comes out on each day ("yyyy-MM-dd" → titles), for the Basket's calendar widget. */
    fun byDay(): Map<String, List<Queue.Item>> {
        val films = FollowedShows.filmEvents().orEmpty()
        val out = HashMap<String, MutableList<Queue.Item>>()
        FollowedShows.shows().forEach { sh ->
            (Releases.recent(sh, Releases.day(RECENT)) + Releases.upcoming(sh, 40)).distinctBy { it.id }.forEach { ep ->
                out.getOrPut(ep.released.take(10)) { mutableListOf() } += Queue.Item(ep.id, "series", sh.name, "", epLabel(ep) + if (Releases.opensSeason(ep)) " · new season" else "", sh.id)
            }
        }
        films.forEach { e -> out.getOrPut(e.day.take(10)) { mutableListOf() } += Queue.Item(e.film.id, "movie", e.film.name, e.film.year, "Film · ${e.what}", e.film.id) }
        return out
    }

    private fun epLabel(v: app.stremiolite.Video) = "S%02dE%02d".format(v.season, v.episode)
}

private fun pad(tv: Boolean) = Space.side(tv)

/**
 * Coming soon as two Browse rows ("Films coming soon", "Shows coming soon"): a stand-in add-on, so
 * they can be moved, hidden and filed in Arrange like any row. Nothing is ever fetched from it:
 * the rows and their full lists come from [ComingSoonModel].
 */
object ComingRows {
    val addon = app.stremiolite.Addon(
        "stremonino.coming", false, "Stremonino", "1", "https://stremonino.local/coming/manifest.json",
        listOf("movie", "series"), listOf("catalog"),
        listOf(
            app.stremiolite.Addon.Catalog("movie", "coming-soon", "Films coming soon", emptyList()),
            app.stremiolite.Addon.Catalog("series", "coming-soon", "Shows coming soon", emptyList()),
        ),
    )
    fun with(list: List<app.stremiolite.Addon>) = if (list.isEmpty()) list else list + addon + ForYouRows.addon
}

/**
 * For you as Browse rows after Coming soon (Classic's For you rows): Top picks, Because you
 * watched…, More like your favourites. A stand-in add-on like [ComingRows]: the titles come from
 * [ForYouModel] (TMDB), and See all opens the whole For you list.
 */
object ForYouRows {
    val addon = app.stremiolite.Addon(
        "stremonino.foryou", false, "Stremonino", "1", "https://stremonino.local/foryou/manifest.json",
        listOf("movie", "series"), listOf("catalog"),
        listOf(
            app.stremiolite.Addon.Catalog("all", "foryou-top", "Top picks for you", emptyList()),
            app.stremiolite.Addon.Catalog("all", "foryou-because", "Because you watched…", emptyList()),
            app.stremiolite.Addon.Catalog("all", "foryou-favs", "More like your favourites", emptyList()),
        ),
    )

    fun meta(p: app.stremiolite.ForYou.Pick) = Meta(p.id, p.type, p.name, p.year, "", "", emptyList(), "", poster = Library.poster(p.id))

    /** A row's titles ("Because you watched…" takes every title you watched, in turn). */
    fun metas(catalogId: String): List<Meta> {
        val r = ForYouModel.result ?: return emptyList()
        return when (catalogId) {
            "foryou-top" -> r.top
            "foryou-because" -> r.because.flatMap { it.second }.distinctBy { it.id }
            else -> r.favourites
        }.map { meta(it) }
    }

    /** Fills the For you rows (after a refresh, or straight away when suggestions are already there). */
    fun fill() {
        HomeModel.rows.filter { it.addon === addon }.forEach { it.loading = false; it.stale = false; it.items = metas(it.catalog.id) }
    }

    fun load(r: PosterRow) {
        if (ForYouModel.result != null) { r.items = metas(r.catalog.id); return }
        if (!ForYouModel.hasKey()) { r.items = emptyList(); return }
        r.loading = true
        ForYouModel.refresh()
        // Not building (tried a moment ago, or not signed in): an empty row rather than waiting.
        if (!ForYouModel.building) { r.loading = false; r.items = emptyList() }
    }
}

/** One of For you's lists: "foryou-top", "foryou-because" (each title you watched in turn) or "foryou-favs". */
class ForYouPage(val section: String) : Page()

@Composable
fun ForYouScreen(p: ForYouPage, tv: Boolean, state: androidx.compose.foundation.lazy.LazyListState = p.list, onOpen: (Meta) -> Unit) {
    LaunchedEffect(Unit) { ForYouModel.refresh() }
    val r = ForYouModel.result
    val marks = MyQueue.lists().marks
    val groups = r?.let {
        when (p.section) {
            "foryou-because" -> it.because.map { (seed, l) -> "Because you watched ${seed.name}" to l }
            "foryou-favs" -> listOf("" to it.favourites)
            else -> listOf("" to it.top)
        }
    }.orEmpty().filter { it.second.isNotEmpty() }
    val title = when (p.section) { "foryou-because" -> "Because you watched…"; "foryou-favs" -> "More like your favourites"; else -> "Top picks for you" }
    LazyColumn(
        Modifier.fillMaxSize().then(if (tv) Modifier else Modifier.statusBarsPadding()),
        state = state,
        contentPadding = PaddingValues(horizontal = pad(tv), vertical = Space.top(tv)),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                ScreenTop(title, tv, back = { Pages.back() })
                if (!ForYouModel.hasKey()) Text("For you needs a TMDB key: add it in You › Your keys.", fontFamily = Body, fontSize = T.body, color = Ink.dim)
                else Button(if (ForYouModel.building) "Finding suggestions…" else "Refresh suggestions") { ForYouModel.refresh(force = true) }
                if (ForYouModel.note.isNotEmpty()) Text(ForYouModel.note, fontFamily = Mono, fontSize = T.meta, color = Ink.amber)
            }
        }
        if (r != null && groups.isEmpty()) item { Notice("Nothing here yet: it fills as you watch and add favourites.") }
        groups.forEach { (name, list) ->
            if (name.isNotEmpty()) item(key = "h$name") {
                Text(name, fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.body, color = Ink.dim, modifier = Modifier.padding(top = 10.dp))
            }
            items(Kids.visible(list.map { ForYouRows.meta(it) }), key = { name + "/" + it.id }) { m ->
                MetaLine(m, marks[m.id] ?: "", tv) { onOpen(m) }
            }
        }
    }
}

/** Coming soon, as Classic's: films or shows from your Releases (or Upcoming and In Cinemas) lists, by week. */
class ComingSoonPage(val type: String) : Page()

object ComingSoonModel {
    var version by mutableStateOf(0)
        private set
    private val lists = HashMap<String, List<ComingSoon.Entry>>()
    private val loading = HashSet<String>()

    fun entries(type: String) = lists[type]
    private val waiting = HashMap<String, MutableList<(List<Meta>) -> Unit>>()

    /** The list's titles in date order (soonest first), for a Browse row. */
    fun metas(type: String): List<Meta> = lists[type]?.let { l -> ComingSoon.groups(l).flatMap { g -> g.second.map { it.meta } } }.orEmpty()

    /** Loads [type]'s list (once); [ready] gets its titles as soon as the list is there. */
    fun load(type: String, ready: ((List<Meta>) -> Unit)? = null) {
        if (lists[type] != null) { ready?.invoke(metas(type)); return }
        if (ready != null) waiting.getOrPut(type) { mutableListOf() } += ready
        if (type in loading) return
        loading += type
        var addons: List<app.stremiolite.Addon> = emptyList()
        val key = Shared.text("tmdbKey")
        val region = Shared.text("watchRegion").ifEmpty { "GB" }
        ModernPlatform.async({ addons = HomeModel.addonsNow(); ComingSoon.entries(addons, "", type) }) { r ->
            val list = r.getOrDefault(emptyList())
            lists[type] = list; version++
            waiting.remove(type)?.forEach { it(metas(type)) }
            // Dates (and, with a TMDB key, where it'll be shown) one at a time.
            val todo = list.filter { it.date < 0 || (key.isNotBlank() && it.where == null) }
            fun next(i: Int) {
                if (i >= todo.size) {
                    loading -= type
                    // Dates known: the Browse row in date order.
                    HomeModel.rows.filter { it.addon === ComingRows.addon && it.catalog.type == type }.forEach { it.items = metas(type) }
                    return
                }
                ModernPlatform.async({
                    ComingSoon.lookUp(addons, todo[i])
                    if (key.isNotBlank()) ComingSoon.lookWhere(key, region, todo[i])
                }) { version++; next(i + 1) }
            }
            next(0)
        }
    }
}

@Composable
fun ComingSoonScreen(p: ComingSoonPage, tv: Boolean, state: androidx.compose.foundation.lazy.LazyListState = p.list, onOpen: (Meta) -> Unit) {
    val films = p.type == "movie"
    LaunchedEffect(p.type) { ComingSoonModel.load(p.type) }
    @Suppress("UNUSED_VARIABLE") val v = ComingSoonModel.version
    val list = ComingSoonModel.entries(p.type)
    val marks = MyQueue.lists().marks
    val used = ComingSoon.catalogs(HomeModel.addonsNow(), "", p.type)
    LazyColumn(
        Modifier.fillMaxSize().then(if (tv) Modifier else Modifier.statusBarsPadding()),
        state = state,
        contentPadding = PaddingValues(horizontal = pad(tv), vertical = Space.top(tv)),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                ScreenTop(if (films) "Coming soon: films" else "Coming soon: shows", tv, back = { Pages.back() })
                val from = if (used.isEmpty()) "none" else used.joinToString(" + ") { it.second.name }
                Text("From: $from", fontFamily = Mono, fontSize = T.meta, color = Ink.dim)
                val note = when {
                    used.isEmpty() -> if (films) "None of your catalogues has an Upcoming or In Cinemas list. Tick Releases in Your rows (AIOMetadata)."
                        else "None of your catalogues has a list of new or coming series."
                    list == null -> "Looking at what's coming…"
                    list.isEmpty() -> "Nothing in that list just now."
                    list.any { it.date < 0 } -> "Looking up release dates: ${list.count { it.date >= 0 }} of ${list.size}…"
                    else -> ""
                }
                if (note.isNotEmpty()) Text(note, fontFamily = Body, fontSize = T.label, color = Ink.dim)
            }
        }
        if (list != null) ComingSoon.groups(list).forEach { (name, group) ->
            item(key = "h$name") {
                Text(name, fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.body, color = Ink.dim, modifier = Modifier.padding(top = 10.dp))
            }
            val ok = Kids.visible(group.map { it.meta }).mapTo(HashSet()) { it.id }
            items(group.filter { it.meta.id in ok }, key = { name + "/" + it.meta.id }) { e ->
                MetaLine(e.meta, marks[e.meta.id] ?: "", tv, extra = ComingSoon.detail(e)) { onOpen(e.meta) }
            }
        }
    }
}
