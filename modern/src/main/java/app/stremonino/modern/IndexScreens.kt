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
    class Folder(val node: Layout.Node) : Page()
    class Catalogue(val addon: Addon, val catalog: Addon.Catalog, val title: String) : Page()
}

/** The pages open, most recent last (a title opened from one goes on top of all of them). */
object Pages {
    val stack = mutableStateListOf<Page>()
    fun open(p: Page) { stack += p }
    fun back() { if (stack.isNotEmpty()) stack.removeAt(stack.lastIndex) }
}

private fun pad(tv: Boolean) = if (tv) 40.dp else 20.dp

// ── Index: your folders, as Classic's Index ─────────────────────────────

@Composable
fun IndexScreen(tv: Boolean) {
    LaunchedEffect(Unit) { HomeModel.loadOnce() }
    val tree = HomeModel.tree
    LazyColumn(
        Modifier.fillMaxSize().then(if (tv) Modifier else Modifier.statusBarsPadding()),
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
            ListLine(row.title, row.tag, tv) { Pages.open(Page.Catalogue(row.addon, row.catalog, row.title)) }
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

private class CatalogueState(val addon: Addon, val catalog: Addon.Catalog) {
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

@Composable
fun CatalogueScreen(p: Page.Catalogue, tv: Boolean, onOpen: (Meta) -> Unit) {
    val state = remember(p) { CatalogueState(p.addon, p.catalog) }
    val grid = rememberLazyGridState()
    LaunchedEffect(state) { state.more() }
    // Near the end: the next page.
    LaunchedEffect(grid, state) {
        snapshotFlow { grid.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }
            .collect { last -> if (last >= state.items.size - 12) state.more() }
    }
    val hideWatched = Shared.flag("hideWatched")
    val marks = MyQueue.lists().marks
    val shown = if (hideWatched) state.items.filter { marks[it.id] != app.stremiolite.Marks.WATCHED } else state.items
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
