package app.stremonino.modern

import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.UnfoldMore
import androidx.compose.material.icons.outlined.DragHandle
import androidx.compose.foundation.layout.Box
import kotlinx.coroutines.launch
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.stremiolite.Folders
import app.stremiolite.Layout
import app.stremiolite.MetaParse

/** Settings › Arrange your rows: as Classic's Arrange your Index and Hide rows, saved to your account. */
object ArrangeModel {
    /** Goes up after each change, so the open arrange page redraws. */
    var version by mutableIntStateOf(0)
        private set
    var note by mutableStateOf("")
    var busy by mutableStateOf(false)
        private set
    /** On while the Browse or Index editor is open: changes wait for its Done (or go with its Cancel). */
    var editing = false

    /** Takes the account's latest settings when Arrange opens (so changes made in Classic meanwhile aren't undone). */
    fun start() {
        note = "Getting your latest layout…"
        busy = true
        Shared.change({ }) { busy = false; note = ""; HomeModel.rearranged(); version++ }
    }

    private var sendToken = 0

    /**
     * Makes a change here straight away (the list redraws at once, so you can press ↓ three times),
     * then sends the settings to your account a moment after the last change.
     */
    fun change(what: String, work: () -> Unit) {
        work()
        HomeModel.rearranged()
        version++
        note = what
        if (editing) return
        val token = ++sendToken
        app.stremiolite.Platform.async.later(1_200) {
            if (token != sendToken) return@later
            Shared.send { r -> if (r.isFailure && token == sendToken) note = "Couldn't save to your account: " + (r.exceptionOrNull()?.message ?: "") }
        }
    }

    fun layoutChange(what: String, edit: (Layout.Data, List<Folders.Entry>) -> Unit) = change(what) {
        val d = Shared.layout(); edit(d, HomeModel.entries()); Shared.putLayout(d)
    }

    fun keyOf(e: Folders.Entry) = Folders.rowKey(e.addon, e.catalog)
    fun typeOf(e: Folders.Entry) = MetaParse.typeLabel(e.catalog.type)
}

sealed class ArrangePage : Page() {
    /** [path]: "" = the Index's folders, [Layout.FRONT] = Browse, else a folder. */
    class Folder(val path: String) : ArrangePage()
    class RowOptions(val key: String, val from: String) : ArrangePage()
    class MoveTo(val key: String, val from: String) : ArrangePage()
    object Hidden : ArrangePage()
    /** Settings' Hide Browse rows ([browse]) or Hide Index rows: every row there, each shown or hidden. */
    class HideIn(val browse: Boolean) : ArrangePage()
    /** Making ([id] null) or changing one of your combined rows: the draft lives here while you pick. */
    class ComboEdit(val id: String?) : ArrangePage() {
        var name by androidx.compose.runtime.mutableStateOf("")
        val parts = androidx.compose.runtime.mutableStateListOf<String>()
        var browse by androidx.compose.runtime.mutableStateOf(true)
        var index by androidx.compose.runtime.mutableStateOf(true)
        var loaded = false
    }
    /** The top: Browse and the Index, each with its own page. */
    object Top : ArrangePage()
    /** Your combined rows, to change one. */
    object Combos : ArrangePage()
    /** The Basket's Lists section: yours and shared ones, in order. */
    object Lists : ArrangePage()
    class ListOptions(val key: String) : ArrangePage() {
        var confirm by androidx.compose.runtime.mutableStateOf(false)
    }
}

private fun pad(tv: Boolean) = Space.side(tv)

@Composable
private fun ArrangeColumn(tv: Boolean, title: String, sub: String = "", body: androidx.compose.foundation.lazy.LazyListScope.() -> Unit) {
    LazyColumn(
        Modifier.fillMaxSize().then(if (tv) Modifier else Modifier.statusBarsPadding()),
        contentPadding = PaddingValues(horizontal = pad(tv), vertical = Space.top(tv)),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                ScreenTop(title, tv, back = { Pages.back() })
                if (sub.isNotEmpty()) Text(sub, fontFamily = Body, fontSize = T.label, color = Ink.dim)
                if (ArrangeModel.note.isNotEmpty()) Text(ArrangeModel.note, fontFamily = Mono, fontSize = T.meta, color = Ink.amber)
            }
        }
        body()
    }
}

/**
 * A line you can move. TV: OK picks it up (it turns amber), ▲ ▼ move it, OK or Back puts it down; › opens
 * it. Phone: drag the handle on the left up or down; tap the line to open it.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun MoveLine(label: String, detail: String, tv: Boolean, up: () -> Unit, down: () -> Unit, open: () -> Unit) {
    val ring = rememberFocus()
    val shape = RoundedCornerShape(12.dp)
    var moving by remember { androidx.compose.runtime.mutableStateOf(false) }
    val upNow by androidx.compose.runtime.rememberUpdatedState(up)
    val downNow by androidx.compose.runtime.rememberUpdatedState(down)
    val seen = remember { androidx.compose.foundation.relocation.BringIntoViewRequester() }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    fun keepInView() = scope.launch { androidx.compose.runtime.withFrameNanos { }; seen.bringIntoView() }
    if (tv) androidx.activity.compose.BackHandler(enabled = moving) { moving = false }
    val step = with(androidx.compose.ui.platform.LocalDensity.current) { 60.dp.toPx() }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            Modifier.weight(1f).heightIn(min = if (tv) 56.dp else 52.dp)
                .then(Modifier.bringIntoViewRequester(seen))
                .focusLook(ring, shape, rest = if (moving) Ink.amber else Ink.line, restWidth = if (moving) 2.dp else 1.dp).clip(shape)
                .background(if (moving) Ink.amberTint else if (ring.on) Ink.raised else androidx.compose.ui.graphics.Color.Transparent)
                .then(if (tv) Modifier
                    .onFocusChanged { if (!it.isFocused) moving = false }
                    .onPreviewKeyEvent { e ->
                        if (!moving) return@onPreviewKeyEvent false
                        val down = e.type == androidx.compose.ui.input.key.KeyEventType.KeyDown
                        when (e.key) {
                            androidx.compose.ui.input.key.Key.DirectionUp -> { if (down) { upNow(); keepInView() }; true }
                            androidx.compose.ui.input.key.Key.DirectionDown -> { if (down) { downNow(); keepInView() }; true }
                            androidx.compose.ui.input.key.Key.DirectionLeft, androidx.compose.ui.input.key.Key.DirectionRight -> true
                            else -> false
                        }
                    } else Modifier)
                .clickable { if (tv) moving = !moving else open() }
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // The handle: dragged on a phone; on a TV it shows the line is picked up.
            Box(if (tv) Modifier else Modifier.pointerInput(Unit) {
                var acc = 0f
                detectVerticalDragGestures(
                    onDragStart = { moving = true; acc = 0f },
                    onDragEnd = { moving = false }, onDragCancel = { moving = false },
                ) { change, dy ->
                    change.consume()
                    acc += dy
                    if (acc > step) { downNow(); acc -= step } else if (acc < -step) { upNow(); acc += step }
                }
            }.padding(vertical = 10.dp, horizontal = 2.dp)) {
                Glyph(if (moving && tv) androidx.compose.material.icons.Icons.Outlined.UnfoldMore else androidx.compose.material.icons.Icons.Outlined.DragHandle,
                    if (moving) Ink.amber else Ink.dim, IconSize.inline)
            }
            Column(Modifier.weight(1f)) {
                Text(label, fontFamily = Body, fontSize = T.body, color = Ink.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val sub = if (moving && tv) "▲ ▼ to move  ·  OK to put down" else detail
                if (sub.isNotEmpty()) Text(sub, fontFamily = if (moving && tv) Mono else Body, fontSize = T.meta, color = if (moving) Ink.amber else Ink.dim, maxLines = 1)
            }
        }
        Button("›", click = open)
    }
}

/** Asks for a name (a folder's or a row's); ">" can't be used, as it separates folders. */
@Composable
internal fun NameDialog(title: String, initial: String, done: (String?) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = { done(null) },
        containerColor = Ink.raised,
        title = { Text(title, color = Ink.text) },
        text = {
            OutlinedTextField(value = text, onValueChange = { text = it }, singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(focusedTextColor = Ink.text, unfocusedTextColor = Ink.text,
                    focusedBorderColor = Ink.amber, unfocusedBorderColor = Ink.line, cursorColor = Ink.amber))
        },
        confirmButton = { Button("OK") { done(text.trim().replace(">", "›").ifEmpty { null }) } },
        dismissButton = { Button("Cancel") { done(null) } },
    )
}

@Composable
fun ArrangeScreen(p: ArrangePage, tv: Boolean) {
    @Suppress("UNUSED_VARIABLE") val v = ArrangeModel.version
    when (p) {
        is ArrangePage.Folder -> FolderArrange(p.path, tv)
        is ArrangePage.RowOptions -> RowOptions(p, tv)
        is ArrangePage.MoveTo -> MoveTo(p, tv)
        ArrangePage.Hidden -> HiddenRows(tv)
        is ArrangePage.HideIn -> HideIn(p.browse, tv)
        ArrangePage.Top -> ArrangeTop(tv)
        is ArrangePage.ComboEdit -> ComboEdit(p, tv)
        ArrangePage.Combos -> CombosList(tv)
        ArrangePage.Lists -> ListsArrange(tv)
        is ArrangePage.ListOptions -> ListOptions(p, tv)
    }
}

@Composable
private fun FolderArrange(path: String, tv: Boolean) {
    @Suppress("UNUSED_VARIABLE") val v = ArrangeModel.version
    val d = Shared.layout()
    val entries = HomeModel.entries()
    var naming by remember { mutableStateOf<String?>(null) }   // "new" or "rename"
    if (path.isEmpty()) {
        // The top: Browse, then the Index's folders in order.
        val tree = Layout.tree(entries, d, withHidden = true)
        val items = tree.folders.map { Layout.folderItem(it.name) }
        ArrangeColumn(tv, "Index", "Its folders, top to bottom. Open one to arrange its rows.") {
            @Suppress("UNUSED_VARIABLE") val vv = ArrangeModel.version
            items(tree.folders, key = { it.path }) { n ->
                val item = Layout.folderItem(n.name)
                MoveLine(n.name, (if (n.path in d.hidden) "hidden · " else "") + "${n.count} rows", tv,
                    up = { ArrangeModel.layoutChange("Moved up") { dd, _ -> Layout.shift(dd, "", items, item, -1) } },
                    down = { ArrangeModel.layoutChange("Moved down") { dd, _ -> Layout.shift(dd, "", items, item, 1) } },
                    open = { Pages.open(ArrangePage.Folder(n.path)) })
            }
            // Hidden rows whose folder isn't showing (every row in it hidden): here, to show again.
            hiddenSection(tv, hiddenIn(false) { f -> f != null && tree.folders.none { n -> f == n.path || f.startsWith(n.path + " > ") } }, false)
            item {
                ResetButton("Reset the Index to default", "Yes, reset the Index",
                    "Back to the automatic Index: folders, order and names as your add-ons give them (Browse and hidden rows stay as they are).") {
                    ArrangeModel.layoutChange("The Index is back to its default") { dd, e -> resetIndex(dd, e) }
                }
            }
        }
        return
    }
    val front = path == Layout.FRONT
    val names = HashMap<String, String>(); val details = HashMap<String, String>()
    val node = if (front) null else Layout.find(Layout.tree(entries, d, withHidden = true), path)
    val items: List<String> = if (front) Layout.front(entries, d).map { e ->
        Layout.rowItem(ArrangeModel.keyOf(e)).also { names[it] = e.name; details[it] = ArrangeModel.typeOf(e) }
    } else {
        node?.folders?.forEach { f -> val k = Layout.folderItem(f.name); names[k] = "▸ " + f.name; details[k] = (if (f.path in d.hidden) "hidden · " else "") + "${f.count} rows" }
        node?.rows?.forEach { e -> val k = Layout.rowItem(ArrangeModel.keyOf(e)); names[k] = e.name; details[k] = ArrangeModel.typeOf(e) }
        node?.items ?: emptyList()
    }
    val title = if (front) "Browse" else Layout.parts(path).joinToString(" · ")
    ArrangeColumn(tv, title, if (front) "The rows on Browse, top to bottom." else "") {
        if (!front) item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button("Rename") { naming = "rename" }
                Button(if (path in d.hidden) "Show folder" else "Hide folder") {
                    val hide = path !in d.hidden
                    ArrangeModel.layoutChange(if (hide) "Folder hidden (it stays here to show again)" else "Folder shown again") { dd, _ -> Layout.hideFolder(dd, path, hide) }
                }
                Button("Empty to Browse") {
                    ArrangeModel.layoutChange("Its rows are on Browse now") { dd, e -> Layout.emptyFolder(dd, e, path, "") }
                    Pages.back()
                }
            }
        }
        items(items, key = { it }) { item ->
            MoveLine(names[item] ?: item.substring(2), details[item] ?: "", tv,
                up = { ArrangeModel.layoutChange("Moved up") { dd, _ -> Layout.shift(dd, path, items, item, -1) } },
                down = { ArrangeModel.layoutChange("Moved down") { dd, _ -> Layout.shift(dd, path, items, item, 1) } },
                open = {
                    if (item.startsWith("f:")) Pages.open(ArrangePage.Folder(Layout.join(Layout.parts(path) + item.removePrefix("f:"))))
                    else Pages.open(ArrangePage.RowOptions(item.removePrefix("r:"), path))
                })
        }
        if (items.isEmpty()) item { Notice("Nothing in here yet.") }
        // Rows hidden from here: at the bottom, to show again.
        hiddenSection(tv, hiddenIn(front) { f -> if (front) f == null else f == path }, front)
        if (front) item {
            ResetButton("Reset Browse to default", "Yes, reset Browse",
                "Back to Browse as your add-ons give it: their order, and rows you moved here go back to their folders (hidden rows stay hidden).") {
                ArrangeModel.layoutChange("Browse is back to its default") { dd, _ -> resetBrowse(dd) }
            }
        }
    }
    if (naming == "rename") NameDialog("Rename folder", Layout.parts(path).lastOrNull() ?: "") { n ->
        naming = null
        if (n != null) {
            ArrangeModel.layoutChange("Renamed") { dd, e -> Layout.renameFolder(dd, e, path, n) }
            Pages.back()
        }
    }
}

@Composable
private fun RowOptions(p: ArrangePage.RowOptions, tv: Boolean) {
    @Suppress("UNUSED_VARIABLE") val v = ArrangeModel.version
    val e = HomeModel.entries().firstOrNull { ArrangeModel.keyOf(it) == p.key }
    val name = e?.name ?: p.key
    var naming by remember { mutableStateOf(false) }
    ArrangeColumn(tv, name, e?.let { it.addon.name.substringBefore('|').trim() + " · " + ArrangeModel.typeOf(it) } ?: "") {
        val combo = e?.let { app.stremiolite.BrowsePicks.comboOf(it) }?.let { id -> Shared.layout().combos.firstOrNull { it.id == id } }
        if (combo != null) {
            comboOptions(combo, e!!.folder == null, tv)
            return@ArrangeColumn
        }
        val copied = e?.let { app.stremiolite.BrowsePicks.copied(it) }
        val ownRow = e != null && app.stremiolite.BrowsePicks.owns(e.addon)
        // A pick on Browse (a combined row also listed in a folder is an Index row there).
        val isPick = ownRow && e?.folder == null
        if (!isPick) item { ListLine("Move to another folder", "›", tv) { Pages.open(ArrangePage.MoveTo(p.key, p.from)) } }
        // An Index row can show on Browse too, staying in its folder; a Browse pick comes off Browse.
        if (e != null && !ownRow && e.folder != null) {
            val on = p.key in Shared.layout().copies
            item {
                ListLine(if (on) "Take its copy off Browse" else "Also show on Browse", if (on) "on Browse too" else "stays here too", tv) {
                    ArrangeModel.layoutChange(if (on) "Taken off Browse (still here)" else "On Browse too") { dd, _ -> Layout.setCopy(dd, p.key, !on) }
                }
            }
        }
        if (isPick) item {
            ListLine("Take off Browse", if (copied != null) "its row stays in the Index" else "the rows it's made from stay in the Index", tv) {
                if (copied != null) ArrangeModel.layoutChange("Taken off Browse") { dd, _ -> Layout.setCopy(dd, copied, false) }
                else hideIn(p.key, true)
                Pages.back()
            }
        }
        item { ListLine("Rename", "›", tv) { naming = true } }
        if (!isPick) {
            val onBrowse = p.from == Layout.FRONT
            item {
                ListLine(if (onBrowse) "Hide from Browse" else "Hide from the Index", if (onBrowse) "stays in its Index folder, if it's in one" else "stays on Browse, if it's there too", tv) {
                    hideIn(p.key, onBrowse); Pages.back()
                }
            }
            item {
                ListLine("Hide it everywhere", "Browse and the Index", tv) {
                    ArrangeModel.change("Hidden everywhere.") { Shared.setHidden(p.key, true) }
                    Pages.back()
                }
            }
        }
        item { ListLine("Open it", "›", tv) { e?.let { Pages.open(Page.Catalogue(it.addon, it.catalog, it.name)) } } }
    }
    if (naming) NameDialog("Rename row", name) { n ->
        naming = false
        if (n != null) ArrangeModel.layoutChange("Renamed") { dd, _ -> Layout.rename(dd, p.key, n) }
    }
}

@Composable
private fun MoveTo(p: ArrangePage.MoveTo, tv: Boolean) {
    @Suppress("UNUSED_VARIABLE") val v = ArrangeModel.version
    val entries = HomeModel.entries()
    val d = Shared.layout()
    val here = if (p.from == Layout.FRONT) "" else p.from
    var naming by remember { mutableStateOf(false) }
    fun to(path: String) {
        ArrangeModel.layoutChange("Moved to " + (if (path.isEmpty()) "Browse" else path.replace(" > ", " · "))) { dd, e -> Layout.moveRow(dd, e, p.key, path) }
        Pages.back(); Pages.back()
    }
    val paths = Layout.allPaths(Layout.tree(entries, d, withHidden = true))
    ArrangeColumn(tv, "Move to…") {
        item { ListLine("New folder", "›", tv) { naming = true } }
        item { ListLine("Browse (the front page)", if (here.isEmpty()) "here now" else "", tv) { to("") } }
        items(paths, key = { it }) { path ->
            val depth = Layout.parts(path).size - 1
            ListLine("    ".repeat(depth) + "▸ " + Layout.parts(path).last(), if (path == here) "here now" else "", tv) { to(path) }
        }
    }
    if (naming) NameDialog("New folder", "") { n -> naming = false; if (n != null) to(n) }
}

@Composable
private fun HiddenRows(tv: Boolean) {
    @Suppress("UNUSED_VARIABLE") val v = ArrangeModel.version
    val hidden = Shared.hiddenRows()
    // Every row (hidden ones included), to show the hidden ones by name.
    val all = Folders.entries(ComingRows.with(HomeModel.addons), emptySet(), Shared.layout(), indexAll = true).filter { ArrangeModel.keyOf(it) in hidden }
    ArrangeColumn(tv, "Hidden rows", "Hidden on every device. Choose one to show it again.") {
        items(all, key = { ArrangeModel.keyOf(it) }) { e ->
            ListLine(e.name, e.addon.name.substringBefore('|').trim() + " · " + ArrangeModel.typeOf(e) + " · show", tv) {
                ArrangeModel.change("Shown again") { Shared.setHidden(ArrangeModel.keyOf(e), false) }
            }
        }
        // Hidden (often on Classic) under a name no row has now (an add-on renamed or removed): still listed,
        // so nothing hidden is out of sight.
        val known = all.map { ArrangeModel.keyOf(it) }.toSet()
        val lost = hidden.filter { it !in known }.sorted()
        if (lost.isNotEmpty()) item(key = "lost-head") {
            Text("Not among your rows now (${lost.size})", fontFamily = Display, fontSize = T.body, color = Ink.dim, modifier = Modifier.padding(top = 12.dp))
        }
        items(lost, key = { "lost:" + it }) { k ->
            val p = k.split('|')
            ListLine(p.getOrNull(2) ?: k, (p.getOrNull(0) ?: "") + " · " + (p.getOrNull(1) ?: "") + " · forget", tv) {
                ArrangeModel.change("Forgotten") { Shared.setHidden(k, false) }
            }
        }
        if (all.isEmpty() && lost.isEmpty()) item { Notice("None yet.") }
    }
}


/** Arrange your rows: Browse and the Index. */
@Composable
private fun ArrangeTop(tv: Boolean) {
    val d = Shared.layout()
    val entries = HomeModel.entries()
    val tree = Layout.tree(entries, d, withHidden = true)
    ArrangeColumn(tv, "Arrange your rows", "Saved to your account: Classic and every device follow.") {
        @Suppress("UNUSED_VARIABLE") val v = ArrangeModel.version
        item { ListLine("Browse", "${Layout.front(entries, d).size} rows ›", tv) { Pages.open(ArrangePage.Folder(Layout.FRONT)) } }
        item { ListLine("Index", "${tree.folders.size} folders ›", tv) { Pages.open(ArrangePage.Folder("")) } }
        item { ListLine("Make a combined row", "mix rows you have · free ›", tv) { Pages.open(ArrangePage.ComboEdit(null)) } }
        if (d.combos.isNotEmpty()) item { ListLine("Your combined rows", "${d.combos.size} ›", tv) { Pages.open(ArrangePage.Combos) } }
        item { ListLine("Export or import your setup", "rows, layout and lists, as a file ›", tv) { Pages.open(SetupPage.Transfer) } }
        item { ListLine("Basket lists", "${MyListsModel.ordered(withHidden = true).size} lists: yours and shared ›", tv) { Pages.open(ArrangePage.Lists) } }
        val dd = Shared.layout()
        val every = Shared.hiddenRows()
        item { ListLine("Hide Browse rows", "${dd.hideBrowse.size + every.size} hidden ›", tv) { Pages.open(ArrangePage.HideIn(true)) } }
        item { ListLine("Hide Index rows", "${dd.hideIndex.size + every.size} hidden ›", tv) { Pages.open(ArrangePage.HideIn(false)) } }
        if (every.isNotEmpty()) item { ListLine("Hidden everywhere", "${every.size} rows, Classic's too ›", tv) { Pages.open(ArrangePage.Hidden) } }
        item { Text("Hidden rows also show at the bottom of Browse or of their folder, to show again.", fontFamily = Body, fontSize = T.label, color = Ink.dim) }
    }
}

/** The rows hidden from this place (Browse when [browse]; hidden everywhere, or from here only) whose folder matches. */
private fun hiddenIn(browse: Boolean, where: (String?) -> Boolean): List<Folders.Entry> {
    val everywhere = Shared.hiddenRows()
    val d = Shared.layout()
    val here = if (browse) d.hideBrowse else d.hideIndex
    if (everywhere.isEmpty() && here.isEmpty()) return emptyList()
    return Folders.entries(ComingRows.with(HomeModel.addons), emptySet(), d, indexAll = true)
        .filter { val k = ArrangeModel.keyOf(it); (k in everywhere || k in here) && where(it.folder) }
}

/** Shows [key] in this place (Browse when [browse]) again; one hidden everywhere stays hidden in the other place. */
private fun showIn(key: String, browse: Boolean) {
    ArrangeModel.change("Shown again " + if (browse) "on Browse" else "in the Index") {
        val d = Shared.layout()
        if (key in Shared.hiddenRows()) {
            Shared.setHidden(key, false)
            Layout.hideIn(d, key, !browse, true)
        }
        Layout.hideIn(d, key, browse, false)
        Shared.putLayout(d)
    }
}

private fun hideIn(key: String, browse: Boolean) {
    ArrangeModel.change("Hidden " + (if (browse) "from Browse (still in the Index)." else "from the Index.")) {
        val d = Shared.layout(); Layout.hideIn(d, key, browse, true); Shared.putLayout(d)
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.hiddenSection(tv: Boolean, list: List<Folders.Entry>, browse: Boolean) {
    if (list.isEmpty()) return
    val everywhere = Shared.hiddenRows()
    item(key = "hidden-head") { Text("Hidden (${list.size})", fontFamily = Display, fontSize = T.body, color = Ink.dim, modifier = Modifier.padding(top = 12.dp)) }
    items(list, key = { "hidden:" + ArrangeModel.keyOf(it) }) { e ->
        val k = ArrangeModel.keyOf(e)
        ListLine(e.name, ArrangeModel.typeOf(e) + (if (k in everywhere) " · hidden everywhere" else "") + " · show", tv) { showIn(k, browse) }
    }
}

/** You › Arrange your rows › Hide Browse rows / Hide Index rows: every row there, tap to hide or show. */
@Composable
private fun HideIn(browse: Boolean, tv: Boolean) {
    @Suppress("UNUSED_VARIABLE") val v = ArrangeModel.version
    val d = Shared.layout()
    val everywhere = Shared.hiddenRows()
    val all = Folders.entries(ComingRows.with(HomeModel.addons), emptySet(), d, indexAll = true)
    fun line(e: Folders.Entry): Pair<String, Boolean> {
        val k = ArrangeModel.keyOf(e)
        val hidden = k in everywhere || k in (if (browse) d.hideBrowse else d.hideIndex)
        return (if (hidden) (if (k in everywhere) "hidden everywhere" else "hidden") else "shown") to hidden
    }
    val title = if (browse) "Hide Browse rows" else "Hide Index rows"
    val sub = if (browse) "Rows hidden here come off Browse only: any that are in an Index folder stay there."
        else "Rows hidden here come out of the Index only: any that are also on Browse stay there."
    ArrangeColumn(tv, title, sub) {
        if (browse) {
            val rows = Layout.front(all, d, withHiddenRows = true)
            items(rows, key = { "b:" + ArrangeModel.keyOf(it) }) { e ->
                val (what, hidden) = line(e)
                ListLine((if (hidden) "    " else "✓ ") + e.name, ArrangeModel.typeOf(e) + " · " + what, tv) {
                    if (hidden) showIn(ArrangeModel.keyOf(e), true) else hideIn(ArrangeModel.keyOf(e), true)
                }
            }
            if (rows.isEmpty()) item { Notice("No rows on Browse yet.") }
        } else {
            fun walk(n: Layout.Node, out: MutableList<Pair<String, List<Folders.Entry>>>) {
                n.folders.forEach { f -> if (f.rows.isNotEmpty()) out += f.path to f.rows; walk(f, out) }
            }
            val groups = ArrayList<Pair<String, List<Folders.Entry>>>().also { walk(Layout.tree(all, d, withHidden = true, withHiddenRows = true), it) }
            groups.forEach { (path, rows) ->
                item(key = "h:$path") { Text(path.replace(" > ", " › "), fontFamily = Display, fontSize = T.body, color = Ink.dim, modifier = Modifier.padding(top = 10.dp)) }
                items(rows, key = { "i:$path/" + ArrangeModel.keyOf(it) }) { e ->
                    val (what, hidden) = line(e)
                    ListLine((if (hidden) "    " else "✓ ") + e.name, ArrangeModel.typeOf(e) + " · " + what, tv) {
                        if (hidden) showIn(ArrangeModel.keyOf(e), false) else hideIn(ArrangeModel.keyOf(e), false)
                    }
                }
            }
        }
    }
}

/** A reset that asks twice: the first press says what it does, the second does it. */
@Composable
private fun ResetButton(label: String, sure: String, about: String, go: () -> Unit) {
    var asked by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 12.dp)) {
        if (asked) Text(about, fontFamily = Body, fontSize = T.label, color = Ink.amber)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(if (asked) sure else label, primary = asked) { if (asked) { asked = false; go() } else asked = true }
            if (asked) Button("Cancel") { asked = false }
        }
    }
}

/** Browse as the add-ons give it: no order of yours, and rows moved here back to their folders. */
private fun resetBrowse(d: Layout.Data) {
    d.order.remove(Layout.FRONT)
    d.folder.entries.removeIf { it.value.isEmpty() }
}

/** The Index as the add-ons give it; Browse (its order, rows moved to it) stays. */
private fun resetIndex(d: Layout.Data, entries: List<Folders.Entry>) {
    val front = entries.filter { it.folder == null }.map { ArrangeModel.keyOf(it) }.toSet()
    d.folder.entries.removeIf { it.value.isNotEmpty() }
    d.order.keys.removeIf { it != Layout.FRONT }
    d.name.keys.removeIf { it !in front }
    d.hidden.clear()
}

/** The options for one of your combined rows ([onBrowse]: opened from Browse, else from its folder). */
private fun androidx.compose.foundation.lazy.LazyListScope.comboOptions(c: Layout.Combo, onBrowse: Boolean, tv: Boolean) {
    item { ListLine("Rows in it", "${c.parts.size} · change ›", tv) { Pages.open(ArrangePage.ComboEdit(c.id)) } }
    item {
        ListLine(if (c.browse) "Take off Browse" else "Show on Browse", if (c.browse) "on Browse" else "not on Browse", tv) {
            ArrangeModel.layoutChange(if (c.browse) "Taken off Browse" else "On Browse") { d, _ -> d.combos.firstOrNull { it.id == c.id }?.browse = !c.browse }
            if (onBrowse && c.browse) Pages.back()
        }
    }
    item {
        ListLine(if (c.index) "Take out of the Index" else "Also in the Index", if (c.index) "in the Index" else "not in the Index", tv) {
            ArrangeModel.layoutChange(if (c.index) "Taken out of the Index" else "In ${Layout.COMBINED}") { d, _ -> d.combos.firstOrNull { it.id == c.id }?.index = !c.index }
            if (!onBrowse && c.index) Pages.back()
        }
    }
    // Its Index copy moves like any row.
    val inIndex = HomeModel.entries().firstOrNull { app.stremiolite.BrowsePicks.comboOf(it) == c.id && it.folder != null }
    if (!onBrowse && inIndex != null) item {
        ListLine("Move to another folder", "›", tv) { Pages.open(ArrangePage.MoveTo(ArrangeModel.keyOf(inIndex), inIndex.folder ?: "")) }
    }
    item {
        ListLine("Delete this combined row", "its rows stay as they are", tv) {
            ArrangeModel.layoutChange("Deleted") { d, _ -> Layout.removeCombo(d, c.id) }
            Pages.back()
        }
    }
}

/** Your combined rows. */
@Composable
private fun CombosList(tv: Boolean) {
    @Suppress("UNUSED_VARIABLE") val v = ArrangeModel.version
    val list = Shared.layout().combos
    ArrangeColumn(tv, "Your combined rows", "Rows you made by mixing others. They don't count towards your 200.") {
        items(list, key = { it.id }) { c ->
            ListLine(c.name, "${c.parts.size} rows · " + listOfNotNull("Browse".takeIf { c.browse }, "Index".takeIf { c.index }).joinToString(" + ").ifEmpty { "hidden" } + " ›", tv) {
                Pages.open(ArrangePage.ComboEdit(c.id))
            }
        }
        if (list.isEmpty()) item { Notice("None yet.") }
    }
}

/** Make or change a combined row: name, where it shows, and the rows it mixes. */
@Composable
private fun ComboEdit(p: ArrangePage.ComboEdit, tv: Boolean) {
    @Suppress("UNUSED_VARIABLE") val v = ArrangeModel.version
    if (!p.loaded) {
        p.loaded = true
        Shared.layout().combos.firstOrNull { it.id == p.id }?.let { c -> p.name = c.name; p.parts.addAll(c.parts); p.browse = c.browse; p.index = c.index }
    }
    var naming by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf("") }
    // Every row you have (hidden ones too), except the app's own and other combined rows.
    val all = remember {
        Folders.entries(ComingRows.with(HomeModel.addons), emptySet(), Shared.layout(), indexAll = true)
            .filter { !app.stremiolite.BrowsePicks.owns(it.addon) && it.addon !== ComingRows.addon && it.addon !== ForYouRows.addon && !it.addon.isLocal }
    }
    ArrangeColumn(tv, if (p.id == null) "Make a combined row" else "Change combined row",
        "Pick two or more rows: they're mixed in turn (one from each, then the next). Free: it doesn't count towards your 200.") {
        if (problem.isNotEmpty()) item { Text(problem, fontFamily = Mono, fontSize = T.meta, color = Ink.amber) }
        item { ListLine("Name", p.name.ifEmpty { "choose one" } + " ›", tv) { naming = true } }
        item { ListLine((if (p.browse) "✓ " else "    ") + "On Browse", "", tv) { p.browse = !p.browse } }
        item { ListLine((if (p.index) "✓ " else "    ") + "In the Index", "in ${Layout.COMBINED} (move it from there)", tv) { p.index = !p.index } }
        item {
            Button(if (p.id == null) "Make it (${p.parts.size} rows)" else "Save (${p.parts.size} rows)", Modifier.fillMaxWidth(), primary = true) {
                problem = when {
                    p.name.isBlank() -> "Give it a name first."
                    p.parts.size < 2 -> "Pick at least two rows."
                    !p.browse && !p.index -> "Choose Browse, the Index, or both."
                    else -> ""
                }
                if (problem.isEmpty()) {
                    val id = p.id ?: java.lang.Long.toString(System.currentTimeMillis(), 36)
                    ArrangeModel.layoutChange(if (p.id == null) "Made “${p.name}”" else "Saved") { d, _ ->
                        Layout.putCombo(d, Layout.Combo(id, p.name, p.parts.toMutableList(), p.browse, p.index))
                    }
                    Pages.back()
                }
            }
        }
        if (p.id != null) item {
            Button("Delete this combined row", Modifier.fillMaxWidth()) {
                ArrangeModel.layoutChange("Deleted") { d, _ -> Layout.removeCombo(d, p.id) }
                Pages.back()
            }
        }
        // The rows to pick from, by where they are now (Browse first).
        all.groupBy { it.folder ?: "" }.toList().sortedBy { if (it.first.isEmpty()) 0 else 1 }.forEach { (folder, rows) ->
            item { Text(if (folder.isEmpty()) "Browse" else folder.replace(" > ", " › "), fontFamily = Display, fontSize = T.body, color = Ink.dim) }
            rows.forEach { e ->
                val k = ArrangeModel.keyOf(e)
                item(key = "c:" + k) {
                    ListLine((if (k in p.parts) "✓ " else "    ") + e.name, ArrangeModel.typeOf(e), tv) { if (k in p.parts) p.parts.remove(k) else p.parts.add(k) }
                }
            }
        }
    }
    if (naming) NameDialog("Name your combined row", p.name) { n -> naming = false; if (n != null) p.name = n }
}


/** Arrange your rows › Basket lists: the Lists section's order (yours and shared together). */
@Composable
private fun ListsArrange(tv: Boolean) {
    @Suppress("UNUSED_VARIABLE") val lv = MyListsModel.version
    @Suppress("UNUSED_VARIABLE") val sv = SharedModel.version
    androidx.compose.runtime.LaunchedEffect(Unit) { SharedModel.refresh() }
    val all = MyListsModel.ordered(withHidden = true)
    ArrangeColumn(tv, "Basket lists", "The Lists section of the Basket, top to bottom: your lists and shared ones. A list with hours still goes to the top of the Basket during them.") {
        items(all, key = { it.key }) { e ->
            val hidden = MyListsModel.isHidden(e.key)
            val kind = when (e) {
                is MyListsModel.Entry.Mine -> "your list" + (e.l.hours.takeIf { it.isNotEmpty() }?.let { " · $it" } ?: "")
                is MyListsModel.Entry.Shared -> "shared"
            }
            MoveLine(e.name, (if (hidden) "hidden · " else "") + kind, tv,
                up = { MyListsModel.shift(e.key, -1); ArrangeModel.note = "Moved up" },
                down = { MyListsModel.shift(e.key, 1); ArrangeModel.note = "Moved down" },
                open = { Pages.open(ArrangePage.ListOptions(e.key)) })
        }
        if (all.isEmpty()) item { Notice("No lists yet.") }
    }
}

/** One Basket list: rename, hide or show, delete (or leave, for a shared list someone else made). */
@Composable
private fun ListOptions(p: ArrangePage.ListOptions, tv: Boolean) {
    @Suppress("UNUSED_VARIABLE") val lv = MyListsModel.version
    @Suppress("UNUSED_VARIABLE") val sv = SharedModel.version
    val e = MyListsModel.ordered(withHidden = true).firstOrNull { it.key == p.key }
    if (e == null) { androidx.compose.runtime.LaunchedEffect(Unit) { Pages.back() }; return }
    var naming by remember { mutableStateOf(false) }
    val hidden = MyListsModel.isHidden(p.key)
    val shared = (e as? MyListsModel.Entry.Shared)?.m
    val owner = shared?.let { SharedModel.views[it.list]?.isOwner } ?: true
    ArrangeColumn(tv, e.name, if (shared != null) "Shared list" else "Your list") {
        item { ListLine("Rename", "›", tv) { naming = true } }
        item {
            ListLine(if (hidden) "Show it in the Basket" else "Hide it", if (hidden) "hidden now" else "it stays here, to show again", tv) {
                MyListsModel.hide(p.key, !hidden); ArrangeModel.note = if (hidden) "Shown in the Basket again" else "Hidden from the Basket"
            }
        }
        item {
            val what = if (shared == null) "Delete this list" else if (owner) "Delete this list (for everyone on it)" else "Leave this list"
            Button(if (p.confirm) "Yes: " + what.lowercase() else what, Modifier.fillMaxWidth(), primary = p.confirm) {
                if (!p.confirm) { p.confirm = true; return@Button }
                p.confirm = false
                when (e) {
                    is MyListsModel.Entry.Mine -> { MyListsModel.delete(e.l); ArrangeModel.note = "Deleted ${e.name}"; Pages.back() }
                    is MyListsModel.Entry.Shared -> {
                        ArrangeModel.note = if (owner) "Deleting…" else "Leaving…"
                        ModernPlatform.async({ if (owner) app.stremiolite.SharedLists.delete(e.m) else app.stremiolite.SharedLists.leave(e.m) }) { r ->
                            if (r.isSuccess) { SharedModel.forget(e.m.list); ArrangeModel.note = (if (owner) "Deleted " else "Left ") + e.name; Pages.back() }
                            else ArrangeModel.note = "Couldn't: " + app.stremiolite.Http.describe(r.exceptionOrNull()!!)
                        }
                    }
                }
            }
        }
        if (p.confirm) item {
            Text(if (shared == null) "Deletes it on every device. Its titles stay wherever else they are."
                else if (owner) "Deletes the list for everyone on it." else "Takes you off the list; everyone else keeps it.",
                fontFamily = Body, fontSize = T.meta, color = Ink.dim)
        }
    }
    if (naming) NameDialog("Rename list", e.name) { n ->
        naming = false
        if (n == null) return@NameDialog
        when (e) {
            is MyListsModel.Entry.Mine -> { MyListsModel.change(app.stremiolite.MyLists.UserList(e.l.id, n, e.l.from, e.l.to)); ArrangeModel.note = "Renamed" }
            is MyListsModel.Entry.Shared -> {
                ArrangeModel.note = "Renaming…"
                SharedModel.run(e.m, { app.stremiolite.SharedLists.rename(it, n) }) { err -> ArrangeModel.note = err?.let { "Couldn't rename: $it" } ?: "Renamed (for everyone on it)" }
            }
        }
    }
}
