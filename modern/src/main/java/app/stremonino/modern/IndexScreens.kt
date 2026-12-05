package app.stremonino.modern

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.stremiolite.Addon
import app.stremiolite.CataloguePages
import app.stremiolite.Http
import app.stremiolite.Layout
import app.stremiolite.Meta
import app.stremiolite.MetaParse

/** A page opened on top of the tabs: an Index folder, or a whole catalogue. Back closes it. */
abstract class Page {
    /** Where this page was scrolled to: kept with the page, so Back from a title lands where you were. */
    val list = androidx.compose.foundation.lazy.LazyListState()
    val grid = androidx.compose.foundation.lazy.grid.LazyGridState()
    /** The page's Sort choice, kept the same way. */
    var sort by mutableStateOf(app.stremiolite.MetaSort.Mode.RELEVANCE)
    class Folder(val node: Layout.Node) : Page()
    /** [list]: Classic's detailed list (from the Index) rather than posters (from Browse). */
    object Search : Page()
    class SearchGroup(val name: String, val query: String, val items: List<Meta>) : Page()
    /** What a row is and where it comes from (Classic's "About this row"). */
    class AboutRow(val addon: Addon, val catalog: Addon.Catalog) : Page()
    class Catalogue(val addon: Addon, val catalog: Addon.Catalog, val title: String, val asList: Boolean = false) : Page() {
        /** The titles loaded so far, kept with the page (not refetched after a title). */
        internal val state by lazy { CatalogueState(addon, catalog) }
    }
}

/** The pages open, most recent last (a title opened from one goes on top of all of them). */
object Pages {
    val stack = mutableStateListOf<Page>()
    fun open(p: Page) { stack += p }
    fun back() { if (stack.isNotEmpty()) stack.removeAt(stack.lastIndex) }
}

private fun pad(tv: Boolean) = if (tv) 40.dp else 20.dp

// ── Index: your folders, as Classic's Index ─────────────────────────────

private val indexScroll = androidx.compose.foundation.lazy.LazyListState()

@Composable
fun IndexScreen(tv: Boolean) {
    LaunchedEffect(Unit) { HomeModel.loadOnce() }
    val tree = HomeModel.tree
    LazyColumn(
        Modifier.fillMaxSize().then(if (tv) Modifier else Modifier.statusBarsPadding()),
        state = indexScroll,
        contentPadding = PaddingValues(horizontal = pad(tv), vertical = if (tv) 36.dp else 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item { Heading("Index", tv) }
        when {
            tree == null -> item { Text(HomeModel.status.ifEmpty { "Loading your folders…" }, fontFamily = Body, fontSize = 13.sp, color = Ink.dim) }
            tree.folders.isEmpty() -> item { Text("No folders: every row is on Browse.", fontFamily = Body, fontSize = 13.sp, color = Ink.dim) }
            else -> items(tree.folders, key = { it.path }) { n -> FolderLine(n, tv) { Pages.open(Page.Folder(n)) } }
        }

    }
}

@Composable
private fun FolderLine(n: Layout.Node, tv: Boolean, click: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(12.dp)
    Row(
        Modifier.fillMaxWidth().heightIn(min = if (tv) 60.dp else 54.dp).clip(shape)
            .background(if (focused) Ink.raised else Color.Transparent)
            .border(if (focused) 3.dp else 1.dp, if (focused) Ink.text else Ink.line, shape)
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = click)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Glyph(Icons.Outlined.Folder, Ink.amber, 22.dp)
        Text(n.name, fontFamily = Body, fontWeight = FontWeight.Medium, fontSize = if (tv) 18.sp else 16.sp, color = Ink.text,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Text("${n.count}", fontFamily = Mono, fontSize = 13.sp, color = Ink.dim)
    }
}

/** A folder, as Classic's filing list: its sub-folders, then its rows by name; a row opens its whole catalogue. */
@Composable
fun FolderScreen(p: Page.Folder, tv: Boolean, onOpen: (Meta) -> Unit) {
    val n = p.node
    val rows = remember(n.path) { HomeModel.rowsFor(n.rows) }
    LazyColumn(
        Modifier.fillMaxSize().then(if (tv) Modifier else Modifier.statusBarsPadding()),
        state = p.list,
        contentPadding = PaddingValues(horizontal = pad(tv), vertical = if (tv) 36.dp else 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Button("Back") { Pages.back() }
                Heading(Layout.parts(n.path).joinToString(" · "), tv)
            }
        }
        items(n.folders, key = { "f:" + it.path }) { f -> FolderLine(f, tv) { Pages.open(Page.Folder(f)) } }
        items(rows, key = { "r:" + it.key }) { row ->
            ListLine(row.title, row.tag, tv) { Pages.open(Page.Catalogue(row.addon, row.catalog, row.title, asList = true)) }
        }
    }
}

/** One line of a list: a name, a dim detail on the right; the remote's highlight when focused. */
@Composable
fun ListLine(label: String, detail: String, tv: Boolean, click: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(10.dp)
    Row(
        Modifier.fillMaxWidth().heightIn(min = if (tv) 50.dp else 46.dp).clip(shape)
            .background(if (focused) Ink.raised else Color.Transparent)
            .border(if (focused) 3.dp else 0.dp, if (focused) Ink.text else Color.Transparent, shape)
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = click)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(label, fontFamily = Body, fontSize = if (tv) 16.sp else 15.sp, color = Ink.text,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        if (detail.isNotEmpty()) Text(detail, fontFamily = Body, fontSize = 12.sp, color = Ink.dim, maxLines = 1)
    }
}

// ── A whole catalogue, page by page ─────────────────────────────────────

internal class CatalogueState(val addon: Addon, val catalog: Addon.Catalog) {
    val items = mutableStateListOf<Meta>()
    private val seen = HashSet<String>()
    var loading by mutableStateOf(false)
    var ended by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    private var fetched = 0

    fun more() {
        if (loading || ended) return
        loading = true
        val skip = fetched
        ModernPlatform.async({ CataloguePages.page(addon, catalog, skip) }) { r ->
            loading = false
            r.onSuccess { page ->
                fetched += page.size
                val fresh = page.filter { seen.add(it.id) }
                items += fresh
                // Stop when a page is empty or only repeats what we have (some add-ons ignore skip).
                if (page.isEmpty() || fresh.isEmpty()) ended = true
                error = null
            }.onFailure { e -> error = Http.describe(e) }
        }
    }
}

/** Fills in age ratings for a list on screen, one title at a time (as Classic's RatingFill); needs your TMDB key. */
object AgeFill {
    private val queue = ArrayDeque<Meta>()
    private var running = false
    var version by mutableStateOf(0)
        private set

    fun fill(metas: List<Meta>) {
        val key = Shared.text("tmdbKey")
        if (key.isBlank()) return
        val todo = app.stremiolite.AgeRatings.missing(metas)
        queue.clear(); queue.addAll(todo)
        if (!running && queue.isNotEmpty()) next(key, Shared.text("watchRegion").ifEmpty { "GB" })
    }

    private fun next(key: String, region: String) {
        val m = queue.removeFirstOrNull()
        if (m == null) { running = false; version++; ModernPlatform.async({ app.stremiolite.AgeRatings.save() }) {}; return }
        running = true
        ModernPlatform.async({ app.stremiolite.AgeRatings.fetch(key, region, m.type, m.id) }) { r ->
            if (r.exceptionOrNull() is app.stremiolite.WhereToWatch.KeyRefused) { queue.clear(); running = false; return@async }
            version++
            next(key, region)
        }
    }

    fun stop() = queue.clear()
}

/** "2026   ★ 7.4   12A   Movie", as Classic's lists. */
fun detailLine(m: Meta): String {
    val kind = when (m.type) { "movie" -> "Film"; "series" -> "Series"; else -> m.type }
    // The full release day when the row sends it ("4 Dec 2026"; a running show "12 Mar 2022–"), else the year.
    val nice = app.stremiolite.MetaParse.niceDay(m.released)
    val running = m.type != "movie" && (m.year.trim().endsWith("-") || m.year.trim().endsWith("–"))
    val out = if (nice.isEmpty()) m.year.take(9) else nice + if (running) "–" else ""
    return listOf(out, if (m.rating.isNotBlank()) "★ ${m.rating}" else "", app.stremiolite.AgeRatings.label(m.id), kind)
        .filter { it.isNotBlank() }.joinToString("   ")
}

/** "Comedy · Drama · 1h 33m" (a show's runtime is per episode), or "" when the row gave neither. */
fun genreLine(m: Meta): String {
    val mins = Regex("""(\d+)\s*h""").find(m.runtime)?.groupValues?.get(1)?.toIntOrNull()?.let { h ->
        h * 60 + (Regex("""(\d+)\s*m""").find(m.runtime)?.groupValues?.get(1)?.toIntOrNull() ?: 0)
    } ?: Regex("""\d+""").find(m.runtime)?.value?.toIntOrNull()
    val time = when {
        mins == null || mins <= 0 -> ""
        m.type == "series" -> "$mins min eps"
        mins < 60 -> "$mins min"
        else -> "${mins / 60}h" + if (mins % 60 > 0) " ${mins % 60}m" else ""
    }
    return (m.genres.filter { it.isNotBlank() }.take(3) + time).filter { it.isNotBlank() }.joinToString(" · ")
}

/** A title as a line: small poster, name (with its queue mark), and the detail line. */
@Composable
fun MetaLine(m: Meta, mark: String, tv: Boolean, extra: String = "", click: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(10.dp)
    Row(
        Modifier.fillMaxWidth().clip(shape).background(if (focused) Ink.raised else Color.Transparent)
            .border(if (focused) 3.dp else 1.dp, if (focused) Ink.text else Ink.line, shape)
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = click).padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        val w = if (tv) 44.dp else 38.dp
        androidx.compose.foundation.layout.Box(Modifier.size(w, w * 1.5f).clip(RoundedCornerShape(6.dp)).background(Ink.line)) {
            PosterImage(m.id, m.type, m.poster, Modifier.fillMaxSize(), m.background)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Glyphs.forMark(mark)?.let { Glyph(it, Ink.amber, 16.dp) }
                Text(m.name, fontFamily = Body, fontWeight = FontWeight.SemiBold, fontSize = if (tv) 17.sp else 15.sp, color = Ink.text,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(detailLine(m), fontFamily = Mono, fontSize = if (tv) 12.sp else 11.sp, color = Ink.dim, maxLines = 1)
            genreLine(m).takeIf { it.isNotEmpty() }?.let {
                Text(it, fontFamily = Body, fontSize = if (tv) 13.sp else 12.sp, color = Ink.dim, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            // A line of its own when the list adds one (Coming soon: the date and where it's shown).
            if (extra.isNotEmpty()) Text(extra, fontFamily = Mono, fontSize = if (tv) 12.sp else 11.sp, color = Ink.amber, maxLines = 1,
                overflow = TextOverflow.Ellipsis)
        }
        Text("►", fontFamily = Mono, fontSize = 12.sp, color = Ink.dim)
    }
}

@Composable
private fun CatalogueList(p: Page.Catalogue, state: CatalogueState, shown: List<Meta>, marks: Map<String, String>, hideWatched: Boolean, tv: Boolean, onOpen: (Meta) -> Unit) {
    val list = p.list
    LaunchedEffect(list, state) {
        snapshotFlow { list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }
            .collect { last -> if (last >= state.items.size - 8) state.more() }
    }
    LaunchedEffect(state.items.size) { AgeFill.fill(state.items.toList()) }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { AgeFill.stop() } }
    @Suppress("UNUSED_VARIABLE") val ages = AgeFill.version
    val sort = p.sort
    val sorted = app.stremiolite.MetaSort.apply(shown, sort) { it }
    LazyColumn(
        Modifier.fillMaxSize().then(if (tv) Modifier else Modifier.statusBarsPadding()),
        state = list,
        contentPadding = PaddingValues(horizontal = pad(tv), vertical = if (tv) 36.dp else 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Button("Back") { Pages.back() }
                Heading(p.title, tv)
                Text(p.addon.name.substringBefore('|').trim() + " · " + MetaParse.typeLabel(p.catalog.type) +
                    (if (hideWatched) " · watched hidden" else ""), fontFamily = Body, fontSize = 13.sp, color = Ink.dim)
                Button("Sort: " + if (sort == app.stremiolite.MetaSort.Mode.RELEVANCE) "the row's order" else sort.label) { p.sort = app.stremiolite.MetaSort.next(sort) }
            }
        }
        items(sorted, key = { it.id }) { m -> MetaLine(m, marks[m.id] ?: "", tv) { onOpen(m) } }
        item {
            val note = when {
                state.error != null -> "Couldn't load more: ${state.error}"
                state.loading -> "Loading…"
                state.ended && state.items.isEmpty() -> "Nothing in this row right now."
                state.ended -> "── end of list: ${shown.size} titles ──"
                else -> ""
            }
            if (note.isNotEmpty()) Text(note, fontFamily = Mono, fontSize = 12.sp, color = Ink.dim)
        }
    }
}

@Composable
fun CatalogueScreen(p: Page.Catalogue, tv: Boolean, onOpen: (Meta) -> Unit) {
    val state = p.state
    val grid = p.grid
    LaunchedEffect(state) { if (state.items.isEmpty()) state.more() }
    // Near the end: the next page.
    LaunchedEffect(grid, state) {
        snapshotFlow { grid.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }
            .collect { last -> if (last >= state.items.size - 12) state.more() }
    }
    val hideWatched = Shared.flag("hideWatched")
    val marks = MyQueue.lists().marks
    @Suppress("UNUSED_VARIABLE") val kv = Kids.version
    val shown = Kids.visible(if (hideWatched) state.items.filter { marks[it.id] != app.stremiolite.Marks.WATCHED } else state.items)
    if (p.asList) { CatalogueList(p, state, shown, marks, hideWatched, tv, onOpen); return }
    LazyVerticalGrid(
        columns = GridCells.Adaptive(if (tv) 150.dp else 110.dp),
        state = grid,
        modifier = Modifier.fillMaxSize().then(if (tv) Modifier else Modifier.statusBarsPadding()),
        contentPadding = PaddingValues(horizontal = pad(tv), vertical = if (tv) 36.dp else 16.dp),
        horizontalArrangement = Arrangement.spacedBy(if (tv) 16.dp else 10.dp),
        verticalArrangement = Arrangement.spacedBy(if (tv) 20.dp else 14.dp),
    ) {
        item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Button("Back") { Pages.back() }
                Heading(p.title, tv)
                Text(p.addon.name.substringBefore('|').trim() + " · " + MetaParse.typeLabel(p.catalog.type) +
                    (if (hideWatched) " · watched hidden" else ""), fontFamily = Body, fontSize = 13.sp, color = Ink.dim)
            }
        }
        items(shown, key = { it.id }) { m -> Poster(m, tv, mark = marks[m.id] ?: "") { onOpen(m) } }
        item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
            val note = when {
                state.error != null -> "Couldn't load more: ${state.error}"
                state.loading -> "Loading…"
                state.ended && state.items.isEmpty() -> "Nothing in this row right now."
                else -> ""
            }
            if (note.isNotEmpty()) Text(note, fontFamily = Body, fontSize = 13.sp, color = Ink.dim)
        }
    }
}

@Composable
fun AboutRowScreen(p: Page.AboutRow, tv: Boolean) {
    val r = app.stremiolite.RowSource.about(p.addon.name, p.catalog)
    LazyColumn(
        Modifier.fillMaxSize().then(if (tv) Modifier else Modifier.statusBarsPadding()),
        contentPadding = PaddingValues(horizontal = pad(tv), vertical = if (tv) 36.dp else 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item { Button("Back") { Pages.back() } }
        item { Heading("About: " + p.catalog.name, tv) }
        listOf("From" to r.addon, "Row ID" to r.id, "Source" to r.source, "Type" to r.type).forEach { (k, v) ->
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Text(k, fontFamily = Body, fontSize = 14.sp, color = Ink.dim, modifier = Modifier.width(110.dp))
                    Text(v, fontFamily = Body, fontSize = 14.sp, color = Ink.text)
                }
            }
        }
    }
}
