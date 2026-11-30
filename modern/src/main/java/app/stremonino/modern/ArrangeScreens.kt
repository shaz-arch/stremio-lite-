package app.stremonino.modern

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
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
}

private fun pad(tv: Boolean) = if (tv) 40.dp else 20.dp

@Composable
private fun ArrangeColumn(tv: Boolean, title: String, sub: String = "", body: androidx.compose.foundation.lazy.LazyListScope.() -> Unit) {
    LazyColumn(
        Modifier.fillMaxSize().then(if (tv) Modifier else Modifier.statusBarsPadding()),
        contentPadding = PaddingValues(horizontal = pad(tv), vertical = if (tv) 36.dp else 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Button("Back") { Pages.back() }
                Heading(title, tv)
                if (sub.isNotEmpty()) Text(sub, fontFamily = Body, fontSize = 13.sp, color = Ink.dim)
                if (ArrangeModel.note.isNotEmpty()) Text(ArrangeModel.note, fontFamily = Mono, fontSize = 12.sp, color = Ink.amber)
            }
        }
        body()
    }
}

/** A line you can move: its name, ↑ ↓, and what it opens. */
@Composable
private fun MoveLine(label: String, detail: String, tv: Boolean, up: () -> Unit, down: () -> Unit, open: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Column(Modifier.weight(1f)) {
            Text(label, fontFamily = Body, fontSize = if (tv) 16.sp else 15.sp, color = Ink.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (detail.isNotEmpty()) Text(detail, fontFamily = Body, fontSize = 12.sp, color = Ink.dim, maxLines = 1)
        }
        Button("↑", click = up)
        Button("↓", click = down)
        Button("›", click = open)
    }
}

/** Asks for a name (a folder's or a row's); ">" can't be used, as it separates folders. */
@Composable
private fun NameDialog(title: String, initial: String, done: (String?) -> Unit) {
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
        ArrangeColumn(tv, "Arrange your rows", "Saved to your account: Classic and every device follow.") {
            item { ListLine("Browse (the front page)", "${Layout.front(entries, d).size} rows ›", tv) { Pages.open(ArrangePage.Folder(Layout.FRONT)) } }
            item { ListLine("Hidden rows", "${Shared.hiddenRows().size} ›", tv) { Pages.open(ArrangePage.Hidden) } }
            item { Text("Index folders", fontFamily = Display, fontSize = 15.sp, color = Ink.dim) }
            items(tree.folders, key = { it.path }) { n ->
                val item = Layout.folderItem(n.name)
                MoveLine(n.name, (if (n.path in d.hidden) "hidden · " else "") + "${n.count} rows", tv,
                    up = { ArrangeModel.layoutChange("Moved up") { dd, _ -> Layout.shift(dd, "", items, item, -1) } },
                    down = { ArrangeModel.layoutChange("Moved down") { dd, _ -> Layout.shift(dd, "", items, item, 1) } },
                    open = { Pages.open(ArrangePage.Folder(n.path)) })
            }
            item {
                Button("Back to the automatic Index", Modifier.fillMaxWidth()) {
                    ArrangeModel.layoutChange("The Index is back to automatic (hidden rows stay hidden)") { dd, _ -> Layout.reset(dd) }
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
        if (items.isEmpty()) item { Text("Empty.", fontFamily = Body, fontSize = 14.sp, color = Ink.dim) }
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
        item { ListLine("Move to another folder", "›", tv) { Pages.open(ArrangePage.MoveTo(p.key, p.from)) } }
        item { ListLine("Rename", "›", tv) { naming = true } }
        item {
            ListLine("Hide it everywhere", "", tv) {
                ArrangeModel.change("Hidden. Arrange your rows › Hidden rows brings it back.") { Shared.setHidden(p.key, true) }
                Pages.back()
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
    val all = Folders.entries(ComingRows.with(HomeModel.addons), emptySet(), Shared.layout()).filter { ArrangeModel.keyOf(it) in hidden }
    ArrangeColumn(tv, "Hidden rows", "Hidden on every device. Choose one to show it again.") {
        items(all, key = { ArrangeModel.keyOf(it) }) { e ->
            ListLine(e.name, e.addon.name.substringBefore('|').trim() + " · " + ArrangeModel.typeOf(e) + " · show", tv) {
                ArrangeModel.change("Shown again") { Shared.setHidden(ArrangeModel.keyOf(e), false) }
            }
        }
        if (all.isEmpty()) item { Text("None.", fontFamily = Body, fontSize = 14.sp, color = Ink.dim) }
    }
}
