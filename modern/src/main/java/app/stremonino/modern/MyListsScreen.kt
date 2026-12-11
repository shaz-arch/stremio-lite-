package app.stremonino.modern

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.CameraRoll
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.LiveTv
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.stremiolite.AccountLibrary
import app.stremiolite.Meta
import app.stremiolite.MyLists
import app.stremiolite.NextStatus
import app.stremiolite.NextWatch
import app.stremiolite.Queue

/** Your own lists (Basket folders you make and fill): which is open, and checking their titles' streams. */
object MyListsModel {
    /** The list open in the Basket (its id), or null. */
    private var shown by mutableStateOf<String?>(null)
    var open: String?
        get() = shown
        set(v) { if (v != null && shown == null) BasketReturn.opening(); if (v == null && shown != null) BasketReturn.closing(); shown = v }
    /** The hour now, kept current while the Basket is showing, so timed lists move at the hour. */
    var hour by mutableIntStateOf(java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY))
    private val lists = HashMap<String, LazyListState>()
    fun list(id: String) = lists.getOrPut(id) { LazyListState() }
    val sorts = androidx.compose.runtime.mutableStateMapOf<String, ListSort>()
    val kinds = androidx.compose.runtime.mutableStateMapOf<String, String?>()

    /** Goes up after each change here, so the Basket and Arrange redraw at once. */
    var version by mutableIntStateOf(0)
        private set

    private fun put(o: org.json.JSONObject) { AccountLibrary.put(Account.authKey, o); version++ }

    /** One list in the Basket's Lists section: yours, or a shared one. */
    sealed class Entry(val key: String) {
        class Mine(val l: MyLists.UserList) : Entry("p:" + l.id)
        class Shared(val m: app.stremiolite.SharedLists.Membership) : Entry("s:" + m.list)
        val name: String get() = when (this) {
            is Mine -> l.name
            is Shared -> SharedModel.views[m.list]?.name ?: m.name
        }
    }

    /** Your lists and shared ones, in the order set in Arrange ([withHidden] for Arrange itself). */
    fun ordered(withHidden: Boolean = false): List<Entry> {
        val all: List<Entry> = all().map { Entry.Mine(it) } + SharedModel.mine().map { Entry.Shared(it) }
        val raw = AccountLibrary.raw(MyLists.ORDER_ID)
        val hidden = MyLists.hiddenOf(raw)
        val by = all.associateBy { it.key }
        return MyLists.arranged(raw, all.map { it.key }).mapNotNull { by[it] }.filter { withHidden || it.key !in hidden }
    }
    fun isHidden(key: String) = key in MyLists.hiddenOf(AccountLibrary.raw(MyLists.ORDER_ID))
    private fun keys() = (all().map { "p:" + it.id } + SharedModel.mine().map { "s:" + it.list })
    fun shift(key: String, by: Int) = put(MyLists.shifted(AccountLibrary.raw(MyLists.ORDER_ID), keys(), key, by))
    fun hide(key: String, hide: Boolean) = put(MyLists.hidden(AccountLibrary.raw(MyLists.ORDER_ID), keys(), key, hide))

    fun all(): List<MyLists.UserList> = MyLists.parse(AccountLibrary.raw(MyLists.ID))
    fun byId(id: String) = all().firstOrNull { it.id == id }
    fun titles(l: MyLists.UserList): List<NextWatch.Entry> = MyLists.titles(AccountLibrary.raw(l.titlesId))
    fun has(l: MyLists.UserList, id: String) = titles(l).any { it.id == id }

    fun make(name: String): String {
        val raw = AccountLibrary.raw(MyLists.ID)
        val rec = MyLists.made(raw, name)
        put(rec)
        return MyLists.parse(rec.toString()).last().id
    }
    fun change(l: MyLists.UserList) = put(MyLists.changed(AccountLibrary.raw(MyLists.ID), l))
    fun delete(l: MyLists.UserList) {
        put(MyLists.emptied(AccountLibrary.raw(l.titlesId), l))
        put(MyLists.deleted(AccountLibrary.raw(MyLists.ID), l.id))
    }
    fun toggle(l: MyLists.UserList, id: String, type: String, name: String, year: String): Boolean {
        val raw = AccountLibrary.raw(l.titlesId)
        val on = has(l, id)
        put(if (on) MyLists.withoutTitle(raw, l, id)
            else MyLists.withTitle(raw, l, NextWatch.Entry(id, type, name.replace(Regex("""\s*\(\d{4}[^)]*\)$"""), ""), year)))
        // Put on a list while it's in Checkout: done with it there?
        if (!on) QuickAsk.checkout(id, name)
        return !on
    }
    fun remove(l: MyLists.UserList, id: String) = put(MyLists.withoutTitle(AccountLibrary.raw(l.titlesId), l, id))
    /** Your order: [id] one place earlier (-1) or later (1). */
    fun move(l: MyLists.UserList, id: String, by: Int) { MyLists.moved(AccountLibrary.raw(l.titlesId), l, id, by)?.let { put(it) } }
    fun empty(l: MyLists.UserList) = put(MyLists.emptied(AccountLibrary.raw(l.titlesId), l))

    /** What a check is about: the film, or a show's episode you're up to (the first, if not started). */
    fun key(e: NextWatch.Entry): String =
        if (e.type == "movie") e.id else Library.info(e.id)?.videoId?.takeIf { ':' in it } ?: "${e.id}:1:1"

    /** A title as a Basket line: "S2E3 · ✓ plays · 1080p…", or "✗ doesn't play now: …". */
    fun item(e: NextWatch.Entry): Queue.Item {
        val k = key(e)
        val s = NextStatus.of(k)
        val ep = if (e.type == "movie") (if (Library.info(e.id)?.filmWatched == true) "watched" else "")
            else app.stremiolite.WatchState.label(k).ifEmpty { "Show" }
        val st = when {
            s == null -> "checking…"
            s.group == NextStatus.Group.READY -> "✓ plays" + (s.best.takeIf { it.isNotEmpty() }?.let { " · $it" } ?: "")
            else -> "✗ doesn't play now: " + s.detail
        }
        return Queue.Item(e.id, e.type, e.name, e.year, listOf(ep, st).filter { it.isNotEmpty() }.joinToString(" · "), e.id)
    }

    /** "3 films · 2 shows · 4 play now · 6am–11am", for the list's card. */
    fun status(l: MyLists.UserList, items: List<Queue.Item>): String {
        if (items.isEmpty()) return listOf(l.hours).filter { it.isNotEmpty() }.joinToString(" · ")
        val films = items.count { it.type == "movie" }
        val plays = items.count { it.line.contains("✓ plays") }
        return listOfNotNull(
            films.takeIf { it > 0 }?.let { "$it film" + if (it == 1) "" else "s" },
            (items.size - films).takeIf { it > 0 }?.let { "$it show" + if (it == 1) "" else "s" },
            plays.takeIf { it > 0 }?.let { "$it play now" },
            l.hours.takeIf { it.isNotEmpty() }?.let { if (l.on(hour)) "$it · now" else it },
        ).joinToString(" · ")
    }

    private var checking = false

    /** Checks the list's titles that are due (a few at a time, one after another), as Continue watching's are. */
    fun check(l: MyLists.UserList) {
        if (checking || Account.authKey == null) return
        MyQueue.takeChecks()
        val todo = titles(l).map { it to key(it) }.filter { NextStatus.due(it.second) }.take(12)
        if (todo.isEmpty()) return
        app.stremiolite.DebugLog.add("${l.name}: checking " + todo.size + " due (" + todo.joinToString(", ") { it.first.name } + ")")
        checking = true
        fun step(n: Int) {
            if (n >= todo.size) { checking = false; MyQueue.saveChecks(); StreamWatch.check(); return }
            val (e, k) = todo[n]
            MyQueue.takeChecks()
            if (!NextStatus.due(k)) { step(n + 1); return }
            ModernPlatform.async({ NextStatus.checkPlay(HomeModel.addonsNow(), if (e.type == "movie") "movie" else "series", k, label = e.name) }) {
                QueueNav.checked++
                step(n + 1)
            }
        }
        step(0)
    }
}

/** A list's card in the Basket: like a folder's, amber while it's in its hours. */
@Composable
fun MyListCard(l: MyLists.UserList, tv: Boolean, click: () -> Unit) {
    @Suppress("UNUSED_VARIABLE") val c = QueueNav.checked
    val items = MyListsModel.titles(l).map { MyListsModel.item(it) }
    val now = l.on(MyListsModel.hour)
    val ring = rememberFocus()
    val shape = RoundedCornerShape(12.dp)
    Column(
        Modifier.fillMaxWidth().focusLook(ring, shape, rest = if (now) Ink.amber else Ink.line).clip(shape).background(Ink.raised)
            .clickable(onClick = click).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Glyph(Icons.Outlined.BookmarkBorder, if (now) Ink.amber else Ink.text, IconSize.big)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(l.name, fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.title, color = if (now) Ink.amber else Ink.text)
                Text(MyListsModel.status(l, items), fontFamily = Mono, fontSize = T.label, color = if (now) Ink.amber else Ink.dim)
            }
            Text("►", fontFamily = Mono, fontSize = T.label, color = Ink.dim)
        }
        if (items.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items.take(if (tv) 8 else 5).forEach { i -> SmallPoster(i.titleId, if (tv) 56.dp else 48.dp) }
        }
    }
}

/** "+ New list", always last in the Lists section: a list of your own, or a shared one (made or joined). */
@Composable
fun NewListLine(tv: Boolean) {
    var menu by remember { mutableStateOf(false) }
    var naming by remember { mutableStateOf(false) }
    Button("New list", Modifier.fillMaxWidth(), primary = menu, icon = Icons.Outlined.Add) { menu = !menu; naming = false }
    if (!menu) return
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ListLine("New personal list", "just yours, e.g. Morning shows ›", tv) { naming = true }
        ListLine("New shared list", "with friends or your partner, to vote on ›", tv) { menu = false; Pages.open(MakeListPage()) }
        ListLine("Join a shared list", "with a code someone sent you ›", tv) { menu = false; Pages.open(SharedListsPage()) }
    }
    // A pop-up, so the keyboard never covers what you're typing.
    if (naming) NameDialog("New list (e.g. Morning shows)", "") { n ->
        naming = false
        if (n != null) { MyListsModel.open = MyListsModel.make(n); menu = false }
    }
}

/** A shared list's card in the Basket's Lists section: the people icon, what's left to watch. */
@Composable
fun SharedListCard(m: app.stremiolite.SharedLists.Membership, tv: Boolean, click: () -> Unit) {
    @Suppress("UNUSED_VARIABLE") val sv = SharedModel.version
    val view = SharedModel.views[m.list]
    val ring = rememberFocus()
    val shape = RoundedCornerShape(12.dp)
    Column(
        Modifier.fillMaxWidth().focusLook(ring, shape, rest = Ink.line).clip(shape).background(Ink.raised)
            .clickable(onClick = click).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Glyph(Icons.Outlined.Groups, Ink.text, IconSize.big)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(view?.name ?: m.name, fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.title, color = Ink.text)
                Text(view?.let { v -> (if (v.toWatch.isEmpty()) "nothing to watch" else "${v.toWatch.size} to watch") + " · ${v.members.size} " + (if (v.members.size == 1) "person" else "people") } ?: "shared · opening…",
                    fontFamily = Mono, fontSize = T.label, color = Ink.dim)
            }
            Text("►", fontFamily = Mono, fontSize = T.label, color = Ink.dim)
        }
        val posters = view?.toWatch.orEmpty()
        if (posters.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            posters.take(if (tv) 8 else 5).forEach { i -> SmallPoster(i.title, if (tv) 56.dp else 48.dp) }
        }
    }
}

@Composable
private fun NameField(value: String, label: String, change: (String) -> Unit) {
    androidx.compose.material3.OutlinedTextField(
        value = value, onValueChange = change, singleLine = true,
        label = { Text(label) }, modifier = Modifier.fillMaxWidth(),
        colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
            focusedTextColor = Ink.text, unfocusedTextColor = Ink.text, focusedBorderColor = Ink.amber,
            unfocusedBorderColor = Ink.line, focusedLabelColor = Ink.amber, unfocusedLabelColor = Ink.dim, cursorColor = Ink.amber,
        ),
    )
}

/** One of your lists, open: its titles with whether they play now, and its settings (name, hours, order). */
@Composable
fun MyListScreen(id: String, tv: Boolean, pad: androidx.compose.ui.unit.Dp, onOpen: (Meta) -> Unit, spot: Spot? = null) {
    @Suppress("UNUSED_VARIABLE") val v = Library.version
    @Suppress("UNUSED_VARIABLE") val c = QueueNav.checked
    val l = MyListsModel.byId(id)
    BackHandler(enabled = spot == null) { MyListsModel.open = null; QueueNav.note = "" }
    var acting by remember(id) { mutableStateOf<Queue.Item?>(null) }
    if (l == null) { LaunchedEffect(Unit) { MyListsModel.open = null }; return }
    LaunchedEffect(id) { MyListsModel.check(l) }
    var editing by remember(id) { mutableStateOf(false) }
    var name by remember(id) { mutableStateOf(l.name) }
    var confirmDelete by remember(id) { mutableStateOf(false) }
    var confirmEmpty by remember(id) { mutableStateOf(false) }
    val items = MyListsModel.titles(l).map { MyListsModel.item(it) }
    val sort = MyListsModel.sorts[id] ?: ListSort.YOURS
    val kind = MyListsModel.kinds[id]
    val shown = items.filter { i -> when (kind) { "movie" -> i.type == "movie"; "series" -> i.type != "movie"; else -> true } }
    val groups = byKind(listOf("" to MyQueue.frontFirst(sort.apply(shown))))
    LazyColumn(
        state = MyListsModel.list(id),
        modifier = Modifier.fillMaxSize().then(if (tv) Modifier else Modifier.statusBarsPadding()),
        contentPadding = PaddingValues(start = pad, end = pad, top = Space.top(tv), bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item(key = "head") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ScreenTop(l.name, tv, back = if (spot != null) null else ({ MyListsModel.open = null; QueueNav.note = "" }),
                    actions = { Button(if (editing) "Done" else "Edit list", primary = editing, kind = if (editing) Kind.Main else Kind.Quiet) { editing = !editing; name = l.name; confirmDelete = false } },
                    toolbar = if (items.isEmpty()) null else ({
                        ToolChip("Both", on = kind == null) { MyListsModel.kinds[id] = null }
                        ToolChip("Films · ${items.count { it.type == "movie" }}", on = kind == "movie", icon = Icons.Outlined.CameraRoll) { MyListsModel.kinds[id] = "movie" }
                        ToolChip("Shows · ${items.count { it.type != "movie" }}", on = kind == "series", icon = Icons.Outlined.LiveTv) { MyListsModel.kinds[id] = "series" }
                        ToolChip("Sort: ${sort.label}") { MyListsModel.sorts[id] = sort.next() }
                    }))
                if (l.timed) Text("At the top of the Basket " + l.hours + if (l.on(MyListsModel.hour)) " (now)" else "",
                    fontFamily = Mono, fontSize = T.meta, color = if (l.on(MyListsModel.hour)) Ink.amber else Ink.dim)
                if (editing) ListSettings(l, name, { name = it }, confirmDelete, { confirmDelete = it })
                if (QueueNav.note.isNotEmpty()) Text(QueueNav.note, fontFamily = Mono, fontSize = T.small, color = Ink.amber)
                if (items.isEmpty()) Notice("Empty.")
            }
        }
        groups.forEach { (heading, list) ->
            if (heading.isNotEmpty()) item(key = "g$heading") {
                Column(Modifier.padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(Modifier.fillMaxWidth().height(1.dp).background(Ink.line))
                    Text(heading, fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.body, color = Ink.dim)
                }
            }
            items(list, key = { heading + "/" + it.id }) { i ->
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    val firstId = groups.firstOrNull { it.second.isNotEmpty() }?.second?.first()?.id
                    ListRow("", i, tv,
                        modifier = spot?.let { Modifier.spotItem(it, i.id, first = i.id == firstId, screen = "basket", key = "basket:list:" + id) } ?: Modifier,
                        onMenu = if (tv) ({ acting = i }) else null, onMore = if (!tv) ({ acting = i }) else null) {
                        onOpen(Meta(i.titleId, i.type, i.name, i.year, "", "", emptyList(), "", poster = Library.poster(i.titleId)))
                    }
                    if (editing) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        // Your order, arranged by hand (shown in Your order with both kinds).
                        if (sort == ListSort.YOURS && kind == null) {
                            Button("▲ Earlier") { MyListsModel.move(l, i.id, -1) }
                            Button("▼ Later") { MyListsModel.move(l, i.id, 1) }
                        }
                        Button("Take off") { MyListsModel.remove(l, i.id); QueueNav.note = "${i.name}: off ${l.name}" }
                    }
                }
            }
        }
        // Suggestions like what's on it (TMDB, with your key), worked out once the page is in.
        if (items.isNotEmpty()) item(key = "suggest") {
            SuggestRow("Suggested for ${l.name}", items.map { ListSuggest.Seed(it.titleId.ifEmpty { it.id }, it.type, it.name) },
                items.mapTo(HashSet()) { it.titleId.ifEmpty { it.id } }, tv, onOpen)
        }
        if (items.isNotEmpty()) item(key = "empty") {
            Column(Modifier.padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Button(if (confirmEmpty) "Yes, all ${items.size}" else "Empty ${l.name}", Modifier.fillMaxWidth(), primary = confirmEmpty) {
                    if (!confirmEmpty) { confirmEmpty = true; return@Button }
                    MyListsModel.empty(l); confirmEmpty = false; QueueNav.note = "Emptied"
                }
                if (confirmEmpty) Text("Takes all ${items.size} off ${l.name}, on every device. The list stays, and the titles stay wherever else they are.",
                    fontFamily = Body, fontSize = T.meta, color = Ink.dim)
            }
        }
    }
    acting?.let { i ->
        val pinned = MyQueue.isPinned(i.titleId)
        ActionPanel(i.name, i.line, listOf(
            Action("Open", main = true) { onOpen(metaOfItem(i)) },
            Action(if (pinned) "Unpin" else "Pin to the top") { MyQueue.togglePin(i.titleId, i.type, i.name, i.year) },
            Action("Take off ${l.name}") { MyListsModel.remove(l, i.id); QueueNav.note = "${i.name}: off ${l.name}" },
        ) + (if (sort == ListSort.YOURS && kind == null) listOf(
            Action("Move earlier") { MyListsModel.move(l, i.id, -1); QueueNav.note = "${i.name}: moved earlier" },
            Action("Move later") { MyListsModel.move(l, i.id, 1); QueueNav.note = "${i.name}: moved later" },
        ) else emptyList())) { acting = null }
    }
}

/** A list's name, hours, place among your lists, and deleting it. */
@Composable
private fun ListSettings(l: MyLists.UserList, name: String, setName: (String) -> Unit, confirmDelete: Boolean, setConfirm: (Boolean) -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Ink.raised).border(1.dp, Ink.line, RoundedCornerShape(12.dp)).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        NameField(name, "Name") { setName(it) }
        if (name.isNotBlank() && name.trim() != l.name) Button("Save the name", primary = true) {
            MyListsModel.change(MyLists.UserList(l.id, name.trim(), l.from, l.to)); QueueNav.note = "Renamed"
        }
        Text("Hours", fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.body, color = Ink.text)
        Text(
            if (l.timed) "From ${MyLists.clock(l.from)} to ${MyLists.clock(l.to)} it goes to the top of the Basket." else "No hours: it stays in its place in the Basket.",
            fontFamily = Body, fontSize = T.label, color = Ink.dim,
        )
        if (!l.timed) Button("Give it hours") { MyListsModel.change(MyLists.UserList(l.id, l.name, 6, 11)) }
        else {
            fun set(from: Int, to: Int) = MyListsModel.change(MyLists.UserList(l.id, l.name, (from + 24) % 24, ((to + 24) % 24).let { if (it == (from + 24) % 24) (it + 1) % 24 else it }))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("From " + MyLists.clock(l.from), fontFamily = Mono, fontSize = T.label, color = Ink.text, modifier = Modifier.weight(1f))
                Button("−") { set(l.from - 1, l.to) }
                Button("+") { set(l.from + 1, l.to) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("To " + MyLists.clock(l.to), fontFamily = Mono, fontSize = T.label, color = Ink.text, modifier = Modifier.weight(1f))
                Button("−") { set(l.from, l.to - 1) }
                Button("+") { set(l.from, l.to + 1) }
            }
            Button("No hours") { MyListsModel.change(MyLists.UserList(l.id, l.name)) }
        }
        Text("Its place in the Basket, and hiding it: You › Catalogue › Basket lists.", fontFamily = Body, fontSize = T.meta, color = Ink.dim)
        Button(if (confirmDelete) "Yes, delete ${l.name}" else "Delete this list", primary = confirmDelete) {
            if (!confirmDelete) { setConfirm(true); return@Button }
            MyListsModel.delete(l); MyListsModel.open = null; QueueNav.note = ""
        }
        if (confirmDelete) Text("Deletes the list on every device. Its titles stay wherever else they are.", fontFamily = Body, fontSize = T.meta, color = Ink.dim)
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
/** On a title's page: add it to (or take it off) your lists, or make a new one with it in. */
@Composable
fun MyListButtons(id: String, type: String, name: String, year: String, say: (String) -> Unit) {
    @Suppress("UNUSED_VARIABLE") val v = Library.version
    var picking by remember(id) { mutableStateOf(false) }
    var naming by remember(id) { mutableStateOf(false) }
    val all = MyListsModel.all()
    val on = all.filter { MyListsModel.has(it, id) }
    Button(if (on.isNotEmpty()) "My lists: " + on.joinToString(", ") { it.name } + " ✓" else "My lists", Modifier.fillMaxWidth(),
        primary = on.isNotEmpty(), icon = Icons.Outlined.BookmarkBorder) { picking = !picking; naming = false }
    if (picking) androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        all.forEach { l ->
            val there = l in on
            Button(if (there) "${l.name} ✓" else "Add to ${l.name}", primary = there) {
                val now = MyListsModel.toggle(l, id, type, name, year)
                say(if (now) "On ${l.name}: in Basket › ${l.name}" else "Taken off ${l.name}")
            }
        }
        if (!naming) Button("New list", icon = Icons.Outlined.Add) { naming = true }
        Button("Done") { picking = false; naming = false }
    }
    if (picking && naming) NameDialog("New list, with $name on it", "") { n ->
        naming = false
        if (n != null) {
            val listId = MyListsModel.make(n)
            MyListsModel.byId(listId)?.let { MyListsModel.toggle(it, id, type, name, year) }
            say("Made $n, with $name on it")
        }
    }
}
