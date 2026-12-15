package app.stremonino.modern

import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.ui.focus.focusRequester

import androidx.compose.foundation.lazy.grid.itemsIndexed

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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.automirrored.outlined.ViewList
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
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
import app.stremiolite.Folders
import androidx.compose.foundation.combinedClickable
import app.stremiolite.Meta
import app.stremiolite.MetaParse

/** A page opened on top of the tabs: an Index folder, or a whole catalogue. Back closes it. */
abstract class Page {
    /** Where the remote was when this page was opened (a TV): Back returns it there. */
    var openedAt: androidx.compose.ui.geometry.Offset? = null
    /** The tile it was opened from (its centre on screen): it grows out of it and shrinks back into it. */
    var grewFrom: androidx.compose.ui.geometry.Offset? = null
    /** Where this page was scrolled to: kept with the page, so Back from a title lands where you were. */
    val list = androidx.compose.foundation.lazy.LazyListState()
    val grid = androidx.compose.foundation.lazy.grid.LazyGridState()
    /** The page's Sort choice, kept the same way. */
    var sort by mutableStateOf(app.stremiolite.MetaSort.Mode.RELEVANCE)
    class Folder(val node: Layout.Node) : Page()
    /** [list]: Classic's detailed list (from the Index) rather than posters (from Browse). */
    object Search : Page()
    class SearchGroup(val name: String, val query: String, val items: List<Meta>) : Page()
    class Catalogue(val addon: Addon, val catalog: Addon.Catalog, val title: String, val asList: Boolean = false) : Page() {
        /** The titles loaded so far, kept with the page (not refetched after a title). */
        internal val state by lazy { CatalogueState(addon, catalog) }
    }
}

/** The pages open, most recent last (a title opened from one goes on top of all of them). */
object Pages {
    val stack = mutableStateListOf<Page>()
    fun open(p: Page) {
        // Going somewhere else while Up next counts down means you've moved on: it stops, rather than starting later on its own.
        if (Autoplay.next != null) { Autoplay.stop(); app.stremiolite.DebugLog.add("Autoplay: stopped (opened another page)") }
        PageMotion.forward = true; if (p.openedAt == null) p.openedAt = FocusSpots.last; stack += p; FocusSpots.landNew() }
    fun back() {
        if (stack.isEmpty()) return
        PageMotion.forward = false
        // Back that closes a page isn't asking for the menu: the remote goes back to what opened it.
        RailAsk.at = 0L
        val gone = stack.removeAt(stack.lastIndex)
        FocusSpots.returnTo = gone.openedAt; gone.openedAt = null
        FocusSpots.returns++
    }
}

/**
 * How pages move: a page grows out of the tile (or line) it was opened from and shrinks back into it on
 * Back; the remote goes back to that tile. Tiles and lines report where they are and which one opened
 * what, by a key ("f:" a folder's path, "r:" a row's key).
 */
object PageMotion {
    /** The last move was into a page (not Back). */
    var forward = true
    /** Where each tile or line is on screen (its centre), by key. */
    val spots = HashMap<String, androidx.compose.ui.geometry.Offset>()
    /** The tile or line each page was opened from, by the opening page ("" the Index itself). */
    val came = HashMap<String, String>()
    private val reqs = HashMap<String, androidx.compose.ui.focus.FocusRequester>()
    fun req(key: String) = reqs.getOrPut(key) { androidx.compose.ui.focus.FocusRequester() }
    /** The tile with the remote (as the tiles report it). */
    var lit = ""

    /** Opens [p] from the tile [key] on the page [at]. */
    fun open(at: String, key: String, p: Page) {
        came[at] = key; p.grewFrom = spots[key]
        Pages.open(p)
    }
}

/** A tile or line that opens a page: reports where it is, and (TV) takes the remote back on return. */
@Composable
private fun Modifier.opens(key: String, tv: Boolean): Modifier =
    this.onGloballyPositioned { PageMotion.spots[key] = it.boundsInRoot().center }
        .then(if (tv) Modifier.focusRequester(PageMotion.req(key)).onFocusChanged { if (it.isFocused) PageMotion.lit = key } else Modifier)

/** Coming back to the page [at]: the remote goes to the tile its page was opened from. */
@Composable
private fun ReturnTo(at: String, tv: Boolean, orElse: (suspend () -> Unit)? = null) {
    LaunchedEffect(at) {
        val k = PageMotion.came[at]
        if (!tv) return@LaunchedEffect
        if (PageMotion.forward || k == null) { orElse?.invoke(); return@LaunchedEffect }
        repeat(40) {
            androidx.compose.runtime.withFrameNanos { }
            if (PageMotion.lit == k) return@LaunchedEffect
            runCatching { PageMotion.req(k).requestFocus() }
        }
    }
}

/** Tiles rise in one after another as a page opens (only going in, and only at first). */
@Composable
private fun Modifier.wave(order: Int, born: Long): Modifier =
    if (PageMotion.forward && order < 9 && android.os.SystemClock.uptimeMillis() - born < 700) this.rise(order) else this

private fun pad(tv: Boolean) = Space.side(tv)

// ── Index: your folders, as Classic's Index ─────────────────────────────

private val indexScroll = androidx.compose.foundation.lazy.LazyListState()
private val indexGrid = androidx.compose.foundation.lazy.grid.LazyGridState()

/**
 * The Index: your folders, with how many rows each holds. A phone lists them; a TV lays them out
 * as tiles four across, so the remote reaches any folder in a few presses.
 */
@Composable
fun IndexScreen(tv: Boolean) {
    LaunchedEffect(Unit) { HomeModel.loadOnce() }
    val tree = HomeModel.tree
    val line = if (tree == null || tree.folders.isEmpty()) "" else "${tree.folders.size} folders · ${tree.count} rows"
    val state: @Composable () -> Unit = {
        when {
            tree == null -> {
                val failed = HomeModel.status.startsWith("Couldn't")
                Notice(HomeModel.status.ifEmpty { "Loading your folders…" }, if (failed) Mood.Problem else Mood.Loading,
                    if (failed) "Try again" else null) { HomeModel.reload() }
            }
            tree.folders.isEmpty() -> Notice("No folders: every row is on Browse.")
        }
    }
    val born = remember { android.os.SystemClock.uptimeMillis() }
    ReturnTo("", tv)
    if (tv) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(4),
            state = indexGrid,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = pad(tv), vertical = Space.top(tv)),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { ScreenTop("Index", tv, line = line); state() }
            }
            itemsIndexed(tree?.folders.orEmpty(), key = { _, n -> n.path }) { i, n ->
                IndexTile(n.name, "${n.count} rows", Icons.Outlined.Folder, Modifier.wave(i / 4 + i % 4, born).opens("f:" + n.path, tv), folder = n) { PageMotion.open("", "f:" + n.path, Page.Folder(n)) }
            }
        }
        return
    }
    LazyColumn(
        Modifier.fillMaxSize().statusBarsPadding(),
        state = indexScroll,
        contentPadding = PaddingValues(horizontal = pad(tv), vertical = Space.top(tv)),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { ScreenTop("Index", tv, line = line); state() } }
        itemsIndexed(tree?.folders.orEmpty(), key = { _, n -> n.path }) { i, n ->
            FolderLine(n, tv, Modifier.wave(i, born).opens("f:" + n.path, tv)) { PageMotion.open("", "f:" + n.path, Page.Folder(n)) }
        }
    }
}

/**
 * A folder or a row as a TV tile: its icon, its name, and how many rows (or where it's from). Every
 * tile is the same size: the name always takes three lines' room, so a long name never makes its
 * tile taller than the rest.
 */
@Composable
private fun IndexTile(name: String, detail: String, icon: androidx.compose.ui.graphics.vector.ImageVector, modifier: Modifier = Modifier, folder: Layout.Node? = null, row: PosterRow? = null, click: () -> Unit) {
    val ring = rememberFocus()
    val shape = RoundedCornerShape(14.dp)
    var asking by remember { mutableStateOf(false) }
    if (asking && folder != null) FolderActions(folder) { asking = false }
    if (asking && row != null) RowActions(row) { asking = false }
    Column(
        modifier.fillMaxWidth().heightIn(min = 112.dp).focusLook(ring, shape, rest = Ink.line, grow = true).clip(shape)
            .background(if (ring.on) Ink.raised else Ink.groundAt(0.6f))
            .then(if (folder != null || row != null) Modifier.onMenuKey({ asking = true }, click) else Modifier).clickable(onClick = click).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Glyph(icon, Ink.amber, IconSize.big)
        Text(name, fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.title, color = Ink.text, minLines = 3, maxLines = 3, overflow = TextOverflow.Ellipsis)
        Text(detail, fontFamily = Mono, fontSize = T.small, color = Ink.dim, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
private fun FolderLine(n: Layout.Node, tv: Boolean, modifier: Modifier = Modifier, click: () -> Unit) {
    val ring = rememberFocus()
    val shape = RoundedCornerShape(12.dp)
    var asking by remember { mutableStateOf(false) }
    if (asking) FolderActions(n) { asking = false }
    Row(
        modifier.fillMaxWidth().heightIn(min = if (tv) 60.dp else 56.dp).focusLook(ring, shape).clip(shape)
            .background(if (ring.on) Ink.tileLit else Ink.tile)
            .then(if (tv) Modifier.onMenuKey({ asking = true }, click) else Modifier)
            .combinedClickable(onClick = click, onLongClick = { asking = true })
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Glyph(Icons.Outlined.Folder, Ink.amber, IconSize.big)
        Text(n.name, fontFamily = Body, fontWeight = FontWeight.Medium, fontSize = T.body, color = Ink.text,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Text("${n.count} ›", fontFamily = Mono, fontSize = T.label, color = Ink.dim)
    }
}

/** A folder's menu (Menu on the remote, a long press on a phone): make its rows into one row on Browse. */
@Composable
private fun FolderActions(n: Layout.Node, done: () -> Unit) {
    val id = "folder:" + n.path
    val made = Shared.layout().combos.any { it.id == id }
    fun keys(x: Layout.Node): List<String> = x.rows.map { Folders.rowKey(it.addon, it.catalog) } + x.folders.flatMap { keys(it) }
    ActionPanel(n.name, "${n.count} rows", listOf(
        if (!made) Action("Make it a row on Browse", main = true) {
            val parts = keys(n).distinct().take(20).toMutableList()
            ArrangeModel.layoutChange("${n.name}: a row on Browse") { d, _ -> Layout.putCombo(d, Layout.Combo(id, n.name, parts, true, false)) }
            Playback.note("${n.name}: a row on Browse (its ${parts.size} rows mixed)")
        } else Action("Take its row off Browse", main = true) {
            ArrangeModel.layoutChange("${n.name}: off Browse") { d, _ -> Layout.removeCombo(d, id) }
            Playback.note("${n.name}: its row is off Browse")
        },
    )) { done() }
}

/** A row's menu in the Index (Menu on the remote, a long press on a phone): show it on Browse too, or take it off. */
@Composable
private fun RowActions(row: PosterRow, done: () -> Unit) {
    val on = Shared.layout().copies.contains(row.key)
    ActionPanel(row.title, row.tag, listOf(
        if (!on) Action("Show it on Browse too", main = true) {
            ArrangeModel.layoutChange("${row.title}: on Browse too") { d, _ -> Layout.setCopy(d, row.key, true) }
            Playback.note("${row.title}: on Browse too (it stays here)")
        } else Action("Take it off Browse", main = true) {
            ArrangeModel.layoutChange("${row.title}: off Browse") { d, _ -> Layout.setCopy(d, row.key, false) }
            Playback.note("${row.title}: off Browse (still here)")
        },
    )) { done() }
}

/** Each folder page's sort: your order, or rows by name. */
object FolderSort { val byName = androidx.compose.runtime.mutableStateMapOf<String, Boolean>() }

/**
 * A folder, as Classic's filing list: its sub-folders, then its rows; a row opens its whole
 * catalogue. Sort (your order, or A–Z) sits in the toolbar. A TV shows both as tiles.
 */
@Composable
fun FolderScreen(p: Page.Folder, tv: Boolean, onOpen: (Meta) -> Unit) {
    val n = p.node
    val az = FolderSort.byName[n.path] == true
    val rows = remember(n.path, az) { HomeModel.rowsFor(n.rows).let { r -> if (az) r.sortedBy { it.title.lowercase() } else r } }
    val folders = if (az) n.folders.sortedBy { it.name.lowercase() } else n.folders
    val title = Layout.parts(n.path).joinToString(" › ")
    val line = listOfNotNull(if (folders.isNotEmpty()) "${folders.size} folders" else null, if (rows.isNotEmpty() || folders.isEmpty()) "${rows.size} rows" else null).joinToString(" · ")
    val toolbar: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit = { ToolChip("Sort: " + if (az) "A–Z" else "your order") { FolderSort.byName[n.path] = !az } }
    val born = remember(n.path) { android.os.SystemClock.uptimeMillis() }
    // Opening a folder: the remote lands on its first tile (not back on the menu); coming back to it,
    // on the tile you went in from.
    val firstKey = folders.firstOrNull()?.let { "f:" + it.path } ?: rows.firstOrNull()?.let { "r:" + it.key }
    ReturnTo(n.path, tv) {
        if (firstKey != null) repeat(20) {
            androidx.compose.runtime.withFrameNanos { }
            if (PageMotion.lit == firstKey) return@ReturnTo
            runCatching { PageMotion.req(firstKey).requestFocus() }
        }
    }
    if (tv) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(4),
            state = p.grid,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = pad(tv), vertical = Space.top(tv)),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                ScreenTop(title, tv, back = { Pages.back() }, line = line, toolbar = toolbar)
            }
            itemsIndexed(folders, key = { _, f -> "f:" + f.path }) { i, f ->
                IndexTile(f.name, "${f.count} rows", Icons.Outlined.Folder, Modifier.wave(i / 4 + i % 4, born).opens("f:" + f.path, tv), folder = f) { PageMotion.open(n.path, "f:" + f.path, Page.Folder(f)) }
            }
            itemsIndexed(rows, key = { _, row -> "r:" + row.key }) { i, row ->
                val k = folders.size + i
                IndexTile(row.title, row.tag, Icons.AutoMirrored.Outlined.ViewList, Modifier.wave(k / 4 + k % 4, born).opens("r:" + row.key, tv), row = row) {
                    PageMotion.open(n.path, "r:" + row.key, Page.Catalogue(row.addon, row.catalog, row.title, asList = true))
                }
            }
        }
        return
    }
    LazyColumn(
        Modifier.fillMaxSize().statusBarsPadding(),
        state = p.list,
        contentPadding = PaddingValues(horizontal = pad(tv), vertical = Space.top(tv)),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item { ScreenTop(title, tv, back = { Pages.back() }, line = line, toolbar = toolbar) }
        itemsIndexed(folders, key = { _, f -> "f:" + f.path }) { i, f ->
            FolderLine(f, tv, Modifier.wave(i, born).opens("f:" + f.path, tv)) { PageMotion.open(n.path, "f:" + f.path, Page.Folder(f)) }
        }
        itemsIndexed(rows, key = { _, row -> "r:" + row.key }) { i, row ->
            var asking by remember { mutableStateOf(false) }
            if (asking) RowActions(row) { asking = false }
            val onB = Shared.layout().copies.contains(row.key)
            ListLine(row.title, (if (onB) "on Browse · " else "") + row.tag + " ›", tv, Modifier.wave(folders.size + i, born).opens("r:" + row.key, tv), longClick = { asking = true }) {
                PageMotion.open(n.path, "r:" + row.key, Page.Catalogue(row.addon, row.catalog, row.title, asList = true))
            }
        }
    }
}

/** One line of a list: a name, a dim detail on the right; the remote's highlight when focused. */
@Composable
fun ListLine(label: String, detail: String, tv: Boolean, click: () -> Unit) = ListLine(label, detail, tv, Modifier, click = click)

/** [ListLine] with a modifier of its own (where it sits, what it reports). */
@Composable
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
fun ListLine(label: String, detail: String, tv: Boolean, modifier: Modifier, longClick: (() -> Unit)? = null, click: () -> Unit) {
    val ring = rememberFocus()
    val shape = RoundedCornerShape(12.dp)
    val opens = detail.trimEnd().endsWith("›")
    val shown = detail.trimEnd().removeSuffix("›").trimEnd()
    Row(
        modifier.fillMaxWidth().heightIn(min = if (tv) 56.dp else 54.dp).focusLook(ring, shape).clip(shape)
            .background(if (ring.on) Ink.tileLit else Ink.tile)
            .then(if (longClick == null) Modifier.clickable(onClick = click)
                else (if (tv) Modifier.onMenuKey(longClick, click) else Modifier).combinedClickable(onClick = click, onLongClick = longClick))
            .padding(start = 16.dp, end = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(label, fontFamily = Body, fontWeight = FontWeight.Medium, fontSize = T.body, color = Ink.text,
            maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        if (shown.isNotEmpty()) Text(shown, fontFamily = Body, fontSize = T.meta, color = Ink.dim, maxLines = 2,
            textAlign = androidx.compose.ui.text.style.TextAlign.End, modifier = Modifier.widthIn(max = 360.dp))
        if (opens) Glyph(androidx.compose.material.icons.Icons.AutoMirrored.Outlined.KeyboardArrowRight, Ink.dim, IconSize.inline)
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
fun detailLine(m: Meta): String = detailParts(m).filter { it.isNotBlank() }.joinToString("   ")

/** The detail line's four parts (out, score, age, kind), for a TV's lined-up columns. */
fun detailParts(m: Meta): List<String> {
    val kind = when (m.type) { "movie" -> "Film"; "series" -> "Series"; else -> m.type }
    // The full release day when the row sends it ("4 Dec 2026"; a running show "12 Mar 2022–"), else the year.
    val nice = app.stremiolite.MetaParse.niceDay(m.released)
    val running = m.type != "movie" && (m.year.trim().endsWith("-") || m.year.trim().endsWith("–"))
    val out = if (nice.isEmpty()) m.year.take(9) else nice + if (running) "–" else ""
    return listOf(out, if (m.rating.isNotBlank()) "★ ${m.rating}" else "", app.stremiolite.AgeRatings.label(m.id), kind)
}

/** The widths of a TV list's columns: Out, Score, Age, Type (the name takes the rest). */
private val columns = listOf(140.dp, 80.dp, 70.dp, 80.dp)

/** A TV list's column names, over the titles. */
@Composable
private fun ColumnHeads() {
    Row(Modifier.fillMaxWidth().padding(start = 10.dp + 44.dp + 12.dp, end = 10.dp + 12.dp + 14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Title", fontFamily = Mono, fontSize = T.small, color = Ink.dim, modifier = Modifier.weight(1f))
        listOf("Out", "Score", "Age", "Type").forEachIndexed { k, h -> Text(h, fontFamily = Mono, fontSize = T.small, color = Ink.dim, modifier = Modifier.width(columns[k])) }
    }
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
fun MetaLine(m: Meta, mark: String, tv: Boolean, extra: String = "", modifier: Modifier = Modifier, click: () -> Unit) {
    val ring = rememberFocus()
    val shape = RoundedCornerShape(10.dp)
    Row(
        modifier.fillMaxWidth().focusLook(ring, shape, rest = Ink.line).clip(shape).background(if (ring.on) Ink.raised else Color.Transparent)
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
                Glyphs.forMark(mark)?.let { Glyph(it, Ink.amber, IconSize.inline) }
                Text(m.name, fontFamily = Body, fontWeight = FontWeight.SemiBold, fontSize = T.body, color = Ink.text,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            // A phone has the details as one line; a TV lines them up in columns to the right.
            if (!tv) Text(detailLine(m), fontFamily = Mono, fontSize = T.small, color = Ink.dim, maxLines = 1)
            genreLine(m).takeIf { it.isNotEmpty() }?.let {
                Text(it, fontFamily = Body, fontSize = T.meta, color = Ink.dim, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            // A line of its own when the list adds one (Coming soon: the date and where it's shown).
            if (extra.isNotEmpty()) Text(extra, fontFamily = Mono, fontSize = T.small, color = Ink.amber, maxLines = 1,
                overflow = TextOverflow.Ellipsis)
        }
        if (tv) detailParts(m).forEachIndexed { k, v ->
            Text(v, fontFamily = Mono, fontSize = T.meta, color = if (k == 1 && v.isNotEmpty()) Ink.amber else Ink.dim, maxLines = 1,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.width(columns[k]))
        }
        Text("›", fontFamily = Mono, fontSize = T.meta, color = Ink.dim)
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
    // The lines rise in as the titles arrive (going in only); on a TV the remote lands on the first.
    val born = remember(p) { longArrayOf(0L) }
    if (born[0] == 0L && sorted.isNotEmpty()) born[0] = android.os.SystemClock.uptimeMillis()
    val first = remember(p) { androidx.compose.ui.focus.FocusRequester() }
    val firstLit = remember(p) { booleanArrayOf(false) }
    if (tv) LaunchedEffect(p, sorted.isNotEmpty()) {
        if (!PageMotion.forward || sorted.isEmpty() || list.firstVisibleItemIndex > 1) return@LaunchedEffect
        repeat(20) {
            androidx.compose.runtime.withFrameNanos { }
            if (firstLit[0]) return@LaunchedEffect
            runCatching { first.requestFocus() }
        }
    }
    LazyColumn(
        Modifier.fillMaxSize().then(if (tv) Modifier else Modifier.statusBarsPadding()),
        state = list,
        contentPadding = PaddingValues(horizontal = pad(tv), vertical = Space.top(tv)),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                ScreenTop(p.title, tv, back = { Pages.back() },
                    line = p.addon.name.substringBefore('|').trim() + " · " + MetaParse.typeLabel(p.catalog.type) +
                        (if (hideWatched) " · watched hidden" else ""),
                    toolbar = {
                        ToolChip("Sort: " + if (sort == app.stremiolite.MetaSort.Mode.RELEVANCE) "the row's order" else sort.label) { p.sort = app.stremiolite.MetaSort.next(sort) }
                    })
                if (tv) ColumnHeads()
            }
        }
        itemsIndexed(sorted, key = { _, m -> m.id }) { i, m ->
            MetaLine(m, marks[m.id] ?: "", tv, modifier = Modifier.wave(i, born[0])
                .then(if (i == 0) Modifier.focusRequester(first).onFocusChanged { if (it.isFocused) firstLit[0] = true } else Modifier)) { onOpen(m) }
        }
        item {
            val note = when {
                state.error != null -> "Couldn't load more: ${state.error}"
                state.loading -> "Loading…"
                state.ended && state.items.isEmpty() -> "Nothing in this row right now."
                state.ended -> "── end of list: ${shown.size} titles ──"
                else -> ""
            }
            if (note.isNotEmpty()) Text(note, fontFamily = Mono, fontSize = T.meta, color = Ink.dim)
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
    @Suppress("UNUSED_VARIABLE") val rv = RatingFilter.version
    val shown = Kids.visible(RatingFilter.catalogue(if (hideWatched) state.items.filter { marks[it.id] != app.stremiolite.Marks.WATCHED } else state.items))
    if (p.asList) { CatalogueList(p, state, shown, marks, hideWatched, tv, onOpen); return }
    LazyVerticalGrid(
        columns = GridCells.Adaptive(if (tv) 130.dp else 110.dp),
        state = grid,
        modifier = Modifier.fillMaxSize().then(if (tv) Modifier else Modifier.statusBarsPadding()),
        contentPadding = PaddingValues(horizontal = pad(tv), vertical = Space.top(tv)),
        horizontalArrangement = Arrangement.spacedBy(Space.beside(tv)),
        verticalArrangement = Arrangement.spacedBy(if (tv) 20.dp else 14.dp),
    ) {
        item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                ScreenTop(p.title, tv, back = { Pages.back() })
                Text(p.addon.name.substringBefore('|').trim() + " · " + MetaParse.typeLabel(p.catalog.type) +
                    (if (hideWatched) " · watched hidden" else ""), fontFamily = Body, fontSize = T.label, color = Ink.dim)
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
            if (note.isNotEmpty()) Text(note, fontFamily = Body, fontSize = T.label, color = Ink.dim)
        }
    }
}
