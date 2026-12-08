package app.stremonino.modern

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ViewList
import androidx.compose.material.icons.outlined.DragIndicator
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.SwapVert
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.stremiolite.Folders
import app.stremiolite.Layout
import androidx.compose.foundation.relocation.bringIntoViewRequester
import kotlinx.coroutines.launch

/**
 * Arranging Browse and the Index on the screens themselves (as Stremio Origin does): the real rows
 * with their posters, or the real folder tiles. OK picks one up (amber) and ▲ ▼ (◀ ▶ in the Index's
 * tiles) move it; OK or Back puts it down. Hidden ones stay, faded, so they can be shown again.
 * Nothing is saved until Done; Cancel puts everything back as it was.
 */
object ArrangeEdit {
    private var before: String? = null
    private var depth = 0
    /** Something changed since the editor opened (Back then asks). */
    var changed by mutableStateOf(false)

    /** An editor opened (an Index folder's is opened inside the Index's: one Done or Cancel for both). */
    fun begin() {
        if (depth++ == 0) { before = Layout.json(Shared.layout()); ArrangeModel.editing = true; changed = false }
    }
    private fun end() { depth = 0; before = null; ArrangeModel.editing = false; changed = false }
    fun done() {
        val any = changed
        end()
        if (any) Shared.send { r -> if (r.isFailure) Say.it("Couldn't save to your account: " + (r.exceptionOrNull()?.message ?: "")) }
        Say.it(if (any) "Saved" else "Nothing changed")
        closeAll()
    }
    fun cancel() {
        before?.let { Shared.putLayout(Layout.parse(it)) }
        end()
        HomeModel.rearranged()
        closeAll()
    }
    /** Leaves the editor pages (an Index folder's too). */
    private fun closeAll() { while (Pages.stack.lastOrNull() is ArrangeEditPage) Pages.back() }
    /** A change while arranging: shown at once, saved only on Done. */
    fun edit(what: (Layout.Data, List<Folders.Entry>) -> Unit) { ArrangeModel.layoutChange("") { d, e -> what(d, e) }; changed = true }
    /** A folder's editor closed with Back (the Index's own stays open). */
    fun left() { if (depth > 1) depth-- }
    /** The editor was left another way (a tab picked from the menu): what you changed is kept and saved. */
    fun leftAll() {
        if (depth == 0) return
        val any = changed
        end()
        if (any) Shared.send { }
    }
}

/** An editor: [browse] = Browse's rows; otherwise the Index at [path] ("" = its top). */
class ArrangeEditPage(val browse: Boolean, val path: String = "") : Page()

/** Browse's rows to add from the Index. */
object AddFromIndexPage : Page()

@Composable
fun ArrangeEditScreen(p: ArrangeEditPage, tv: Boolean) {
    LaunchedEffect(Unit) { ArrangeEdit.begin() }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { if (Pages.stack.none { it is ArrangeEditPage }) ArrangeEdit.leftAll() } }
    if (p.browse) BrowseEditor(p, tv) else IndexEditor(p, tv)
}

/** The top of an editor: its name and line, with Cancel and Done. */
@Composable
private fun EditTop(title: String, line: String, tv: Boolean) {
    Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.screen, color = Ink.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(line, fontFamily = Body, fontSize = T.meta, color = Ink.dim, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Button("Cancel") { ArrangeEdit.cancel() }
        Button("Done", primary = true) { ArrangeEdit.done() }
    }
}

/** Back in an editor: puts down what's picked up first; then, if anything changed, asks. */
@Composable
private fun EditBack(moving: Boolean, putDown: () -> Unit, top: Boolean) {
    var asking by remember { mutableStateOf(false) }
    BackHandler {
        when {
            moving -> putDown()
            !top -> { ArrangeEdit.left(); Pages.back() }
            ArrangeEdit.changed -> asking = true
            else -> ArrangeEdit.cancel()
        }
    }
    if (asking) ActionPanel("Keep your changes?", actions = listOf(
        Action("Done: keep them", main = true) { ArrangeEdit.done() },
        Action("Cancel: put it all back") { ArrangeEdit.cancel() },
        Action("Keep arranging") {},
    )) { asking = false }
}

// ── Browse ──────────────────────────────────────────────────────────────

@Composable
private fun BrowseEditor(p: ArrangeEditPage, tv: Boolean) {
    @Suppress("UNUSED_VARIABLE") val v = ArrangeModel.version
    val d = Shared.layout()
    val entries = HomeModel.entries()
    val rows = Layout.front(entries, d, withHiddenRows = true).distinctBy { ArrangeModel.keyOf(it) }
    val items = rows.map { Layout.rowItem(ArrangeModel.keyOf(it)) }
    var moving by remember { mutableStateOf<String?>(null) }
    var menu by remember { mutableStateOf<Folders.Entry?>(null) }
    var naming by remember { mutableStateOf<Folders.Entry?>(null) }
    // Each row's posters: Browse's own (already loaded), else loaded here.
    val posterRows = remember { HashMap<String, PosterRow>() }
    fun posters(e: Folders.Entry): PosterRow {
        val k = ArrangeModel.keyOf(e)
        return HomeModel.rows.firstOrNull { it.key == k } ?: posterRows.getOrPut(k) { HomeModel.rowsFor(listOf(e)).first() }
    }
    val hiddenCount = rows.count { ArrangeModel.keyOf(it) in d.hideBrowse }
    EditBack(moving != null, { moving = null }, top = true)
    LazyColumn(
        Modifier.fillMaxSize().then(if (tv) Modifier else Modifier.statusBarsPadding()),
        state = p.list,
        contentPadding = PaddingValues(horizontal = Space.side(tv), vertical = Space.top(tv)),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item(key = "top") { EditTop("Arrange Browse", "${rows.size} rows" + (if (hiddenCount > 0) " · $hiddenCount hidden" else "") + if (ArrangeEdit.changed) " · not saved yet" else "", tv) }
        items(rows, key = { ArrangeModel.keyOf(it) }) { e ->
            val k = ArrangeModel.keyOf(e)
            val item = Layout.rowItem(k)
            val hidden = k in d.hideBrowse
            EditRow(e.name, ArrangeModel.typeOf(e), posters(e), hidden, moving == item, tv,
                pick = { moving = if (moving == item) null else item },
                move = { by -> ArrangeEdit.edit { dd, _ -> Layout.shift(dd, Layout.FRONT, items, item, by) } },
                hide = { ArrangeEdit.edit { dd, _ -> Layout.hideIn(dd, k, true, !hidden) } },
                menu = { menu = e },
                modifier = Modifier.animateItem())
        }
        item(key = "add") {
            AddLine("+ Add or remove rows", tv) { Pages.open(AddFromIndexPage) }
        }
    }
    menu?.let { e ->
        val k = ArrangeModel.keyOf(e); val item = Layout.rowItem(k); val hidden = k in d.hideBrowse
        ActionPanel(e.name, actions = listOf(
            Action("Move", main = true) { moving = item },
            Action(if (hidden) "Show on Browse" else "Hide from Browse") { ArrangeEdit.edit { dd, _ -> Layout.hideIn(dd, k, true, !hidden) } },
            Action("Add or remove rows") { Pages.open(AddFromIndexPage) },
            Action("Rename") { naming = e },
            Action("To the top") { ArrangeEdit.edit { dd, _ -> Layout.shift(dd, Layout.FRONT, items, item, Int.MIN_VALUE) } },
            Action("To the bottom") { ArrangeEdit.edit { dd, _ -> Layout.shift(dd, Layout.FRONT, items, item, Int.MAX_VALUE) } },
        )) { menu = null }
    }
    naming?.let { e ->
        NameDialog("Rename row", e.name) { n -> naming = null; if (!n.isNullOrBlank()) ArrangeEdit.edit { dd, _ -> dd.name[ArrangeModel.keyOf(e)] = n.trim() } }
    }
}

/** A row in the Browse editor: its name and type, its posters, faded when hidden, amber when picked up. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun EditRow(name: String, type: String, r: PosterRow, hidden: Boolean, moving: Boolean, tv: Boolean,
                    pick: () -> Unit, move: (Int) -> Unit, hide: () -> Unit, menu: () -> Unit, modifier: Modifier = Modifier) {
    LaunchedEffect(r.key) { HomeModel.loadRow(r) }
    val ring = rememberFocus()
    val shape = RoundedCornerShape(14.dp)
    val seen = remember { androidx.compose.foundation.relocation.BringIntoViewRequester() }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    Column(
        modifier.fillMaxWidth()
            .bringIntoViewRequesterCompat(seen)
            .onPreviewKeyEvent { ev ->
                if (!moving || ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (ev.key) {
                    Key.DirectionUp -> { move(-1); scope.launchSeen(seen); true }
                    Key.DirectionDown -> { move(1); scope.launchSeen(seen); true }
                    Key.DirectionLeft, Key.DirectionRight -> true
                    else -> false
                }
            }
            .focusLook(ring, shape, rest = if (moving) Ink.amber else androidx.compose.ui.graphics.Color.Transparent, restWidth = 2.dp)
            .clip(shape)
            .background(if (moving) Ink.amberTint else if (ring.on) Ink.tileLit else androidx.compose.ui.graphics.Color.Transparent)
            .menuKeyOnly(menu)
            .then(if (tv) Modifier.clickable(onClick = pick) else Modifier.combinedClickable(onClick = pick, onLongClick = menu))
            .alpha(if (hidden && !moving) 0.4f else 1f)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (moving) {
                Glyph(Icons.Outlined.SwapVert, Ink.amber, IconSize.inline)
                // A phone moves it with these (a TV with ▲ ▼).
                if (!tv) { ToolChip("▲") { move(-1) }; ToolChip("▼") { move(1) } }
            } else Glyph(Icons.Outlined.DragIndicator, Ink.dim, IconSize.inline)
            Column(Modifier.weight(1f)) {
                Text(name, fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.title, color = Ink.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(type, fontFamily = Mono, fontSize = T.small, color = Ink.dim, maxLines = 1)
            }
            if (moving) Pill("moving", Ink.amber, Ink.onAmber) else if (hidden) Pill("hidden", Ink.line, Ink.dim)
            // The eye: shown or hidden (a phone taps it).
            Box(Modifier.clip(RoundedCornerShape(50)).then(if (tv) Modifier else Modifier.clickable(onClick = hide)).padding(6.dp)) {
                Glyph(if (hidden) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility, Ink.dim, IconSize.inline)
            }
        }
        val w = if (tv) 72.dp else 56.dp
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val list = r.items.orEmpty().take(14)
            if (list.isEmpty()) repeat(10) { Box(Modifier.size(w, w * 1.5f).clip(RoundedCornerShape(8.dp)).background(Ink.tile)) }
            list.forEach { m ->
                Box(Modifier.size(w, w * 1.5f).clip(RoundedCornerShape(8.dp)).background(Ink.tile)) {
                    PosterImage(m.id, m.type, m.poster, Modifier.fillMaxSize())
                }
            }
        }
    }
}

@Composable
private fun Pill(text: String, fill: androidx.compose.ui.graphics.Color, ink: androidx.compose.ui.graphics.Color) {
    Text(text, fontFamily = Body, fontWeight = FontWeight.SemiBold, fontSize = T.small, color = ink, maxLines = 1,
        modifier = Modifier.clip(RoundedCornerShape(50)).background(fill).padding(horizontal = 10.dp, vertical = 2.dp))
}

/** "+ Add a row from the Index": a dashed line at the end of the list. */
@Composable
private fun AddLine(label: String, tv: Boolean, click: () -> Unit) {
    val ring = rememberFocus()
    val shape = RoundedCornerShape(12.dp)
    Box(
        Modifier.fillMaxWidth().heightIn(min = buttonHeight(tv)).focusLook(ring, shape, rest = Ink.line).clip(shape)
            .background(if (ring.on) Ink.tileLit else androidx.compose.ui.graphics.Color.Transparent)
            .clickable(onClick = click),
        contentAlignment = Alignment.Center,
    ) { Text(label, fontFamily = Body, fontWeight = FontWeight.Medium, fontSize = T.body, color = Ink.dim) }
}

/**
 * Browse › Add or remove rows: every Index row by folder, each with a switch for Browse. Flip as many
 * as you like; Back returns to the editor (still nothing saved until Done).
 */
@Composable
fun AddFromIndexScreen(tv: Boolean) {
    @Suppress("UNUSED_VARIABLE") val v = ArrangeModel.version
    val d = Shared.layout()
    val entries = HomeModel.entries()
    val homeOnBrowse = entries.filter { it.folder == null && !it.indexCopy }.map { ArrangeModel.keyOf(it) }.toSet()
    // Rows the catalogue puts on Browse by itself: by the Index row's key, the Browse row's. A pick of
    // just that row; or a combined row (Top 10 on Netflix), listed in the Index and on Browse as twins.
    val picks = Layout.front(entries, d, withHiddenRows = true).filter { app.stremiolite.BrowsePicks.owns(it.addon) && app.stremiolite.BrowsePicks.copied(it) == null }
    val pickById = picks.associateBy { it.catalog.id }
    val pickOf = picks.mapNotNull { p -> app.stremiolite.BrowsePicks.partKeys(p.catalog.id).singleOrNull()?.let { it to ArrangeModel.keyOf(p) } }.toMap()
    fun twinOf(e: Folders.Entry): String? {
        if (!app.stremiolite.BrowsePicks.owns(e.addon)) return pickOf[ArrangeModel.keyOf(e)]
        val id = e.catalog.id
        return when {
            id.startsWith("i:") -> pickById["d:" + id.removePrefix("i:")]
            id.startsWith("ui:") -> pickById["ub:" + id.removePrefix("ui:")]
            else -> null
        }?.let { ArrangeModel.keyOf(it) }
    }
    val tree = Layout.tree(entries, d)
    val groups = mutableListOf<Pair<String, List<Folders.Entry>>>()
    fun walk(n: Layout.Node) { if (n.rows.isNotEmpty()) groups += Layout.parts(n.path).joinToString(" › ") to n.rows; n.folders.forEach { walk(it) } }
    tree.folders.forEach { walk(it) }
    val on = Layout.front(entries, d).count()
    YouList(tv, AddFromIndexPage.list) {
        item { ScreenTop("Rows on Browse", tv, line = "$on rows on Browse · switch any on or off", back = { Pages.back() }) }
        groups.forEach { (name, rows) ->
            item(key = "h:$name") {
                Text(name.uppercase(), fontFamily = Mono, fontSize = T.small, color = Ink.dim, letterSpacing = androidx.compose.ui.unit.TextUnit(1.5f, androidx.compose.ui.unit.TextUnitType.Sp),
                    modifier = Modifier.padding(start = 6.dp, top = 14.dp))
            }
            rows.distinctBy { ArrangeModel.keyOf(it) }.forEach { e ->
                val k = ArrangeModel.keyOf(e)
                val home = k in homeOnBrowse
                val pick = twinOf(e)
                // One of your own combined rows with no Browse twin yet: its Browse switch.
                val combo = e.catalog.id.takeIf { app.stremiolite.BrowsePicks.owns(e.addon) && it.startsWith("ui:") }?.removePrefix("ui:")
                    ?.let { id -> d.combos.firstOrNull { it.id == id } }
                val shown = when {
                    home -> k !in d.hideBrowse
                    pick != null -> pick !in d.hideBrowse
                    combo != null -> combo.browse
                    else -> k in d.copies
                }
                item(key = "r:$name:$k") {
                    SwitchLine(e.name, ArrangeModel.typeOf(e), shown, tv) {
                        ArrangeEdit.edit { dd, _ ->
                            // A row whose own place is Browse: shown or hidden there. Any other: listed on Browse too, or not.
                            when {
                                home -> Layout.hideIn(dd, k, true, shown)
                                pick != null -> Layout.hideIn(dd, pick, true, shown)
                                combo != null -> dd.combos.firstOrNull { it.id == combo.id }?.browse = !shown
                                else -> Layout.setCopy(dd, k, !shown)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** A line with a switch on the right (amber when on). */
@Composable
private fun SwitchLine(label: String, detail: String, on: Boolean, tv: Boolean, flip: () -> Unit) {
    val ring = rememberFocus()
    val shape = RoundedCornerShape(12.dp)
    Row(
        Modifier.fillMaxWidth().heightIn(min = buttonHeight(tv)).focusLook(ring, shape).clip(shape)
            .background(if (ring.on) Ink.tileLit else Ink.tile).clickable(onClick = flip).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, fontFamily = Body, fontSize = T.body, color = Ink.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (detail.isNotEmpty()) Text(detail, fontFamily = Mono, fontSize = T.small, color = Ink.dim, maxLines = 1)
        }
        val track = if (on) Ink.amber else Ink.line
        Box(Modifier.size(46.dp, 26.dp).clip(RoundedCornerShape(50)).background(track), contentAlignment = if (on) Alignment.CenterEnd else Alignment.CenterStart) {
            Box(Modifier.padding(3.dp).size(20.dp).clip(RoundedCornerShape(50)).background(if (on) Ink.onAmber else Ink.dim))
        }
    }
}

// ── The Index ───────────────────────────────────────────────────────────

@Composable
private fun IndexEditor(p: ArrangeEditPage, tv: Boolean) {
    @Suppress("UNUSED_VARIABLE") val v = ArrangeModel.version
    val d = Shared.layout()
    val entries = HomeModel.entries()
    val tree = Layout.tree(entries, d, withHidden = true, withHiddenRows = true)
    val node = if (p.path.isEmpty()) tree else Layout.find(tree, p.path)
    val items = node?.items ?: emptyList()
    var moving by remember { mutableStateOf<String?>(null) }
    var menu by remember { mutableStateOf<String?>(null) }
    var naming by remember { mutableStateOf<String?>(null) }
    var moveTo by remember { mutableStateOf<String?>(null) }
    val folderOf = node?.folders.orEmpty().associateBy { Layout.folderItem(it.name) }
    val rowOf = node?.rows.orEmpty().associateBy { Layout.rowItem(ArrangeModel.keyOf(it)) }
    fun hiddenOf(item: String): Boolean = folderOf[item]?.let { it.path in d.hidden } ?: rowOf[item]?.let { ArrangeModel.keyOf(it) in d.hideIndex } ?: false
    fun hide(item: String) {
        val h = !hiddenOf(item)
        folderOf[item]?.let { f -> ArrangeEdit.edit { dd, _ -> Layout.hideFolder(dd, f.path, h) } }
        rowOf[item]?.let { r -> ArrangeEdit.edit { dd, _ -> Layout.hideIn(dd, ArrangeModel.keyOf(r), false, h) } }
    }
    val cols = if (tv) 4 else 2
    val title = if (p.path.isEmpty()) "Arrange the Index" else Layout.parts(p.path).joinToString(" › ")
    EditBack(moving != null, { moving = null }, top = p.path.isEmpty())
    LazyVerticalGrid(
        columns = GridCells.Fixed(cols),
        state = p.grid,
        modifier = Modifier.fillMaxSize().then(if (tv) Modifier else Modifier.statusBarsPadding()),
        contentPadding = PaddingValues(horizontal = Space.side(tv), vertical = Space.top(tv)),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }, key = "top") {
            val folders = node?.folders?.size ?: 0; val rows = node?.rows?.size ?: 0
            EditTop(title, listOfNotNull(if (folders > 0) "$folders folders" else null, if (rows > 0) "$rows rows" else null).joinToString(" · ") +
                if (ArrangeEdit.changed) " · not saved yet" else "", tv)
        }
        items(items, key = { it }) { item ->
            val f = folderOf[item]; val r = rowOf[item]
            if (f == null && r == null) return@items
            EditTile(f?.name ?: r!!.name, if (f != null) "${f.count} rows" else ArrangeModel.typeOf(r!!), f != null,
                hiddenOf(item), moving == item, tv,
                // A folder opens with OK (its own rows to arrange); a row is picked up.
                click = { if (moving == item) moving = null else if (f != null && moving == null) Pages.open(ArrangeEditPage(false, f.path)) else moving = item },
                move = { by -> ArrangeEdit.edit { dd, _ -> Layout.shift(dd, p.path, items, item, by) } },
                cols = cols, menu = { menu = item }, modifier = Modifier.animateItem())
        }
    }
    menu?.let { item ->
        val f = folderOf[item]; val r = rowOf[item]
        ActionPanel(f?.name ?: r?.name ?: "", actions = buildList {
            add(Action("Move", main = true) { moving = item })
            if (f != null) add(Action("Open") { Pages.open(ArrangeEditPage(false, f.path)) })
            add(Action(if (hiddenOf(item)) "Show in the Index" else "Hide from the Index") { hide(item) })
            add(Action("Rename") { naming = item })
            if (r != null) add(Action("Move to another folder") { moveTo = item })
        }) { menu = null }
    }
    naming?.let { item ->
        val f = folderOf[item]; val r = rowOf[item]
        NameDialog(if (f != null) "Rename folder" else "Rename row", f?.name ?: r?.name ?: "") { n ->
            naming = null
            if (n.isNullOrBlank()) return@NameDialog
            if (f != null) ArrangeEdit.edit { dd, e -> Layout.renameFolder(dd, e, f.path, n.trim()) }
            else if (r != null) ArrangeEdit.edit { dd, _ -> dd.name[ArrangeModel.keyOf(r)] = n.trim() }
        }
    }
    moveTo?.let { item ->
        val r = rowOf[item]
        if (r != null) ActionPanel("Move ${r.name} to", actions = Layout.allPaths(tree).filter { it != p.path }.map { path ->
            Action(Layout.parts(path).joinToString(" › ")) {
                ArrangeEdit.edit { dd, e -> Layout.moveInIndex(dd, e, ArrangeModel.keyOf(r), path) }
                Say.it("Moved to " + Layout.parts(path).joinToString(" › "))
            }
        }) { moveTo = null }
    }
}

/** A tile in the Index editor: as the Index's, faded when hidden, amber when picked up. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun EditTile(name: String, detail: String, folder: Boolean, hidden: Boolean, moving: Boolean, tv: Boolean,
                     click: () -> Unit, move: (Int) -> Unit, cols: Int, menu: () -> Unit, modifier: Modifier = Modifier) {
    val ring = rememberFocus()
    val shape = RoundedCornerShape(14.dp)
    Column(
        modifier.fillMaxWidth()
            .onPreviewKeyEvent { ev ->
                if (!moving || ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (ev.key) {
                    Key.DirectionLeft -> { move(-1); true }
                    Key.DirectionRight -> { move(1); true }
                    Key.DirectionUp -> { move(-cols); true }
                    Key.DirectionDown -> { move(cols); true }
                    else -> false
                }
            }
            .focusLook(ring, shape, rest = if (moving) Ink.amber else Ink.line, restWidth = if (moving) 2.dp else 1.dp, grow = true)
            .clip(shape)
            .background(if (moving) Ink.amberTint else if (ring.on) Ink.raised else Ink.groundAt(0.6f))
            .menuKeyOnly(menu)
            .then(if (tv) Modifier.clickable(onClick = click) else Modifier.combinedClickable(onClick = click, onLongClick = menu))
            .alpha(if (hidden && !moving) 0.4f else 1f)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Glyph(if (folder) Icons.Outlined.Folder else Icons.AutoMirrored.Outlined.ViewList, Ink.amber, IconSize.big)
            Spacer(Modifier.weight(1f))
            if (moving) Pill("moving", Ink.amber, Ink.onAmber) else if (hidden) Pill("hidden", Ink.line, Ink.dim)
        }
        Text(name, fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.title, color = Ink.text, minLines = 3, maxLines = 3, overflow = TextOverflow.Ellipsis)
        Text(detail, fontFamily = Mono, fontSize = T.small, color = Ink.dim, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (moving && !tv) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { ToolChip("◀") { move(-1) }; ToolChip("▶") { move(1) } }
    }
}

// ── small helpers ───────────────────────────────────────────────────────

/** The remote's Menu key opens [menu] (holding OK does nothing extra here). */
private fun Modifier.menuKeyOnly(menu: () -> Unit): Modifier = onPreviewKeyEvent { e ->
    if (e.key != Key.Menu) return@onPreviewKeyEvent false
    if (e.type == KeyEventType.KeyUp) menu()
    true
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
private fun Modifier.bringIntoViewRequesterCompat(r: androidx.compose.foundation.relocation.BringIntoViewRequester): Modifier =
    this.bringIntoViewRequester(r)

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
private fun kotlinx.coroutines.CoroutineScope.launchSeen(r: androidx.compose.foundation.relocation.BringIntoViewRequester) {
    launch { androidx.compose.runtime.withFrameNanos { }; r.bringIntoView() }
}
