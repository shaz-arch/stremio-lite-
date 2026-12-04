package app.stremonino.modern

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.CameraRoll
import androidx.compose.foundation.layout.imePadding
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material.icons.outlined.LiveTv
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.stremiolite.AccountLibrary
import app.stremiolite.Http
import app.stremiolite.Meta
import app.stremiolite.SharedLists
import coil.compose.AsyncImage

/**
 * Shared lists on this device: which lists you're in (from your account), each one's latest copy
 * from the list service, and the changes you make (each sent straight away, then the list redrawn).
 */
object SharedModel {
    var version by mutableStateOf(0)
        private set
    val views = mutableStateMapOf<String, SharedLists.View>()
    var note by mutableStateOf("")
    private var at = 0L

    fun mine(): List<SharedLists.Membership> = SharedLists.memberships(AccountLibrary.raw(SharedLists.ID))
    fun of(list: String) = mine().firstOrNull { it.list == list }

    /** The display name to offer: the one you used last, else this profile's name. */
    fun lastName(): String = mine().lastOrNull()?.me ?: Profiles.current()?.name?.takeIf { !it.startsWith("New profile") }.orEmpty()

    /** Every list's latest copy (at most once a minute unless [force]). */
    fun refresh(force: Boolean = false) {
        if (Account.authKey == null || (!force && System.currentTimeMillis() - at < 60_000)) return
        at = System.currentTimeMillis()
        mine().forEach { m -> run(m, { SharedLists.load(it) }) {} }
    }

    /** Does [work] on [m]'s list, keeps the result, and says how it went ([done] gets null when fine). */
    fun run(m: SharedLists.Membership, work: (SharedLists.Membership) -> SharedLists.View, done: (String?) -> Unit) {
        ModernPlatform.async({ work(m) }) { r ->
            r.onSuccess {
                views[m.list] = it
                // Renamed (here or by someone else): the name kept on your account follows, so title pages show it.
                if (it.name.isNotEmpty() && it.name != m.name) of(m.list)?.let { k -> keep(SharedLists.Membership(k.list, k.member, k.token, it.name, k.me)) }
                version++; done(null)
            }
                .onFailure { e ->
                    if (e is SharedLists.Refused && e.gone) {
                        forget(m.list)
                        done("${m.name}: ${e.message}")
                    } else done(Http.describe(e))
                }
        }
    }

    fun keep(m: SharedLists.Membership) {
        AccountLibrary.put(Account.authKey, SharedLists.with(AccountLibrary.raw(SharedLists.ID), m))
        version++
    }

    fun forget(list: String) {
        AccountLibrary.put(Account.authKey, SharedLists.without(AccountLibrary.raw(SharedLists.ID), list))
        views.remove(list)
        version++
    }

    /** Everything still to watch across your lists (for the Basket drawer's posters). */
    fun toWatch(): List<SharedLists.Item> = mine().flatMap { views[it.list]?.toWatch.orEmpty() }.distinctBy { it.title }
}

class SharedListsPage : Page()
class MakeListPage : Page()
class SharedListPage(val listId: String) : Page() {
    var confirm by mutableStateOf("")
}

@Composable
private fun Field(value: String, label: String, onChange: (String) -> Unit) {
    androidx.compose.material3.OutlinedTextField(
        value = value, onValueChange = onChange, singleLine = true, label = { Text(label) }, modifier = Modifier.fillMaxWidth(),
        colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
            focusedTextColor = Ink.text, unfocusedTextColor = Ink.text, focusedBorderColor = Ink.amber,
            unfocusedBorderColor = Ink.line, focusedLabelColor = Ink.amber, unfocusedLabelColor = Ink.dim, cursorColor = Ink.amber,
        ),
    )
}

@Composable
private fun Small(t: String, color: androidx.compose.ui.graphics.Color = Ink.dim) = Text(t, fontFamily = Mono, fontSize = 12.sp, color = color)

@Composable
private fun Section(t: String) = Text(t, fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = 15.sp, color = Ink.dim, modifier = Modifier.padding(top = 12.dp))

private fun padOf(tv: Boolean) = PaddingValues(horizontal = if (tv) 40.dp else 20.dp, vertical = if (tv) 36.dp else 16.dp)

/** Basket › Shared lists: the lists you're in, joining one with a code, and Make a new list ›. */
@Composable
fun SharedListsScreen(p: SharedListsPage, tv: Boolean) {
    @Suppress("UNUSED_VARIABLE") val v = SharedModel.version
    @Suppress("UNUSED_VARIABLE") val lv = Library.version
    LaunchedEffect(Unit) { SharedModel.refresh(force = true) }
    var me by remember { mutableStateOf(SharedModel.lastName()) }
    var code by remember { mutableStateOf("") }
    var joining by remember { mutableStateOf(false) }
    val mine = SharedModel.mine()
    LazyColumn(
        Modifier.fillMaxSize().then(if (tv) Modifier else Modifier.statusBarsPadding()).imePadding(),
        state = p.list, contentPadding = padOf(tv), verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item { Button("Back") { Pages.back() } }
        item { Heading("Shared lists", tv) }
        item { Text("Lists you share with friends or your partner: everyone adds titles and votes, and on the night the top one's ready to play.",
            fontFamily = Body, fontSize = 14.sp, color = Ink.dim) }
        if (SharedModel.note.isNotEmpty()) item { Small(SharedModel.note, Ink.amber) }
        if (mine.isEmpty()) item { Small("You're not in any yet: join with a code someone sent you, or make one.") }
        items(mine, key = { it.list }) { m ->
            val view = SharedModel.views[m.list]
            ListLine(view?.name ?: m.name, view?.let { "${it.toWatch.size} to watch · ${it.members.size} " + (if (it.members.size == 1) "person" else "people") + " ›" } ?: "opening… ›", tv) {
                Pages.open(SharedListPage(m.list))
            }
        }
        item { ListLine("Make a new list", "›", tv) { Pages.open(MakeListPage()) } }
        item { Section("Join a list") }
        item { Field(code, "The 6-letter code") { code = it.uppercase().filter { c -> c.isLetterOrDigit() }.take(6) } }
        item { Field(me, "Your name (what others on the list see)") { me = it.take(30) } }
        item {
            Button(if (joining) "Joining…" else "Join", Modifier.fillMaxWidth(), primary = code.length == 6) {
                if (joining) return@Button
                if (code.length < 6 || me.isBlank()) { SharedModel.note = "Type the 6-letter code, and your name"; return@Button }
                joining = true
                ModernPlatform.async({ SharedLists.join(code, me) }) { r ->
                    joining = false
                    r.onSuccess { m -> SharedModel.keep(m); SharedModel.note = "Joined ${m.name}"; code = ""; Pages.open(SharedListPage(m.list)) }
                        .onFailure { SharedModel.note = "Couldn't join: " + Http.describe(it) }
                }
            }
        }
        item { Small("Only list names, titles, display names and votes are kept on the list service: never your accounts or keys. Lists nobody opens for 6 months are deleted.") }
    }
}

/** Shared lists › Make a new list. */
@Composable
fun MakeListScreen(p: MakeListPage, tv: Boolean) {
    var me by remember { mutableStateOf(SharedModel.lastName()) }
    var name by remember { mutableStateOf("") }
    var making by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf("") }
    LazyColumn(
        Modifier.fillMaxSize().then(if (tv) Modifier else Modifier.statusBarsPadding()).imePadding(),
        state = p.list, contentPadding = padOf(tv), verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item { Button("Shared lists") { Pages.back() } }
        item { Heading("Make a new list", tv) }
        item { Text("You'll get a 6-letter code to send to the people you want on it. Up to 10 people.", fontFamily = Body, fontSize = 14.sp, color = Ink.dim) }
        if (note.isNotEmpty()) item { Small(note, Ink.amber) }
        item { Field(name, "List name, e.g. Friday films") { name = it.take(40) } }
        item { Field(me, "Your name (what others on the list see)") { me = it.take(30) } }
        item {
            Button(if (making) "Making…" else "Make the list", Modifier.fillMaxWidth(), primary = true, icon = Icons.Outlined.Groups) {
                if (making) return@Button
                if (name.isBlank() || me.isBlank()) { note = "Give the list a name, and your name"; return@Button }
                making = true
                ModernPlatform.async({ SharedLists.create(name, me) }) { r ->
                    making = false
                    r.onSuccess { m -> SharedModel.keep(m); SharedModel.note = "Made ${m.name}: invite people with its code"; Pages.back(); Pages.open(SharedListPage(m.list)) }
                        .onFailure { note = "Couldn't make it: " + Http.describe(it) }
                }
            }
        }
    }
}

/** One shared list: what's on it by votes, who added what, Watch this, and the list's people. */
@Composable
fun SharedListScreen(p: SharedListPage, tv: Boolean, onOpen: (Meta) -> Unit) {
    @Suppress("UNUSED_VARIABLE") val v = SharedModel.version
    val ctx = LocalContext.current
    val m = SharedModel.of(p.listId)
    val view = SharedModel.views[p.listId]
    var note by remember { mutableStateOf("") }
    LaunchedEffect(p.listId) { m?.let { SharedModel.run(it, { x -> SharedLists.load(x) }) { e -> if (e != null) note = e } } }
    fun act(work: (SharedLists.Membership) -> SharedLists.View, said: String) {
        val mm = m ?: return
        note = "…"
        SharedModel.run(mm, work) { e -> note = e ?: said }
    }
    fun open(i: SharedLists.Item) = onOpen(Meta(i.title, i.type, i.name, i.year, "", "", emptyList(), "", poster = Library.poster(i.title)))
    LazyColumn(
        Modifier.fillMaxSize().then(if (tv) Modifier else Modifier.statusBarsPadding()),
        state = p.list, contentPadding = padOf(tv), verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item { Button("Shared lists") { Pages.back() } }
        if (m == null) { item { Small("You're no longer in this list.") }; return@LazyColumn }
        item { Heading(view?.name ?: m.name, tv) }
        if (view == null) { item { Small(note.ifEmpty { "Opening…" }) }; return@LazyColumn }
        item { Small("Code ${view.code} · ${view.members.size} " + (if (view.members.size == 1) "person" else "people") + " · you're ${m.me}" + if (view.isOwner) " (you made it)" else "") }
        if (note.isNotEmpty()) item { Small(note, Ink.amber) }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                view.toWatch.firstOrNull()?.let { top ->
                    Button("Watch this: ${top.name}", primary = true, icon = Icons.Outlined.PlayArrow) { open(top) }
                }
                if (!tv) Button("Invite", icon = Icons.Outlined.Share) {
                    runCatching { ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, SharedLists.invite(view)), "Invite to ${view.name}")) }
                }
            }
        }
        if (tv) item { Text("Join code: ${view.code}", fontFamily = Mono, fontWeight = FontWeight.Bold, fontSize = 22.sp, color = Ink.amber) }
        item { Section(if (view.toWatch.isEmpty()) "Nothing on it yet: add titles from their page (Shared list)" else "To watch, most votes first") }
        items(view.toWatch, key = { "w" + it.title }) { i ->
            SharedRow(i, tv, { open(i) }) {
                Button(if (i.mine) "👍 ${i.votes} · yours" else "👍 ${i.votes}", primary = i.mine, icon = Icons.Outlined.ThumbUp) {
                    act({ SharedLists.vote(it, i.title) }, if (i.mine) "Vote taken back" else "Voted for ${i.name}")
                }
                Button("Watched") { act({ SharedLists.watched(it, i.title) }, "${i.name}: watched together") }
                if (view.canRemove(i)) Button(if (p.confirm == i.title) "Yes, take off" else "Take off", primary = p.confirm == i.title) {
                    if (p.confirm != i.title) { p.confirm = i.title; return@Button }
                    p.confirm = ""; act({ SharedLists.remove(it, i.title) }, "${i.name}: taken off")
                }
            }
        }
        if (view.watchedTogether.isNotEmpty()) {
            item { Section("Watched together") }
            items(view.watchedTogether, key = { "d" + it.title }) { i ->
                SharedRow(i, tv, { open(i) }) {
                    Button("Not watched") { act({ SharedLists.watched(it, i.title) }, "${i.name}: back on the list") }
                }
            }
        }
        item { Section("People") }
        items(view.members, key = { "p" + it.id }) { person ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(person.name + (if (person.id == view.owner) " · made it" else "") + if (person.id == view.me) " · you" else "",
                    fontFamily = Body, fontSize = 14.sp, color = Ink.text, modifier = Modifier.weight(1f))
                if (view.isOwner && person.id != view.me) Button(if (p.confirm == "m" + person.id) "Yes, remove" else "Remove", primary = p.confirm == "m" + person.id) {
                    if (p.confirm != "m" + person.id) { p.confirm = "m" + person.id; return@Button }
                    p.confirm = ""; act({ SharedLists.removeMember(it, person.id) }, "${person.name} removed")
                }
            }
        }
        if (view.isOwner) item {
            Button("New join code") { act({ SharedLists.newCode(it) }, "New code: the old one stops working") }
        }
        item {
            val leaving = if (view.isOwner) "Delete this list" else "Leave this list"
            Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Button(if (p.confirm == "end") "Yes, " + leaving.lowercase() else leaving, Modifier.fillMaxWidth(), primary = p.confirm == "end") {
                    if (p.confirm != "end") { p.confirm = "end"; return@Button }
                    p.confirm = ""; note = "…"
                    ModernPlatform.async({ if (view.isOwner) SharedLists.delete(m) else SharedLists.leave(m) }) { r ->
                        r.onSuccess { SharedModel.forget(m.list); SharedModel.note = if (view.isOwner) "Deleted ${view.name}" else "Left ${view.name}"; Pages.back() }
                            .onFailure { note = Http.describe(it) }
                    }
                }
                if (p.confirm == "end") Small(if (view.isOwner) "Deletes it for everyone, with all its titles and votes." else "You can join again with the code.")
            }
        }
    }
}

@Composable
private fun SharedRow(i: SharedLists.Item, tv: Boolean, open: () -> Unit, actions: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Ink.raised).padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(if (tv) 44.dp else 38.dp, if (tv) 66.dp else 57.dp).clip(RoundedCornerShape(6.dp)).background(Ink.line)) {
                val poster = Library.poster(i.title)
                if (poster.isNotEmpty()) AsyncImage(model = poster, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(i.name + if (i.year.isNotEmpty()) " (${i.year.take(4)})" else "", fontFamily = Body, fontWeight = FontWeight.SemiBold,
                    fontSize = if (tv) 17.sp else 15.sp, color = Ink.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Small("added by ${i.byName}" + if (i.voters.isNotEmpty()) " · votes: " + i.voters.joinToString(", ") else "")
            }
            Glyph(if (i.type == "movie") Icons.Outlined.CameraRoll else Icons.Outlined.LiveTv, Ink.dim, 18.dp)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Button("Open", click = open)
            actions()
        }
    }
}

/** On a title's page: add it to one of your shared lists (or see which it's on). */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun SharedListButtons(id: String, type: String, name: String, year: String, say: (String) -> Unit) {
    @Suppress("UNUSED_VARIABLE") val v = SharedModel.version
    LaunchedEffect(Unit) { SharedModel.refresh() }
    var picking by remember(id) { mutableStateOf(false) }
    val mine = SharedModel.mine()
    val on = mine.filter { m -> SharedModel.views[m.list]?.items?.any { it.title == id } == true }
    fun add(m: SharedLists.Membership) {
        say("Adding to ${m.name}…")
        SharedModel.run(m, { SharedLists.add(it, id, if (type == "series") "series" else "movie", name, year) }) { e -> say(e ?: "On ${m.name}: everyone there can vote for it") }
    }
    Button(
        when {
            on.isNotEmpty() -> "Shared: " + on.joinToString(", ") { SharedModel.views[it.list]?.name ?: it.name } + " ✓"
            else -> "Shared list"
        },
        icon = Icons.Outlined.Groups,
    ) {
        when {
            mine.isEmpty() -> say("Make or join a list first, in Basket › Shared lists")
            else -> picking = !picking
        }
    }
    // Always asks which list (even with one), so a tap never adds by accident.
    if (picking) androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        mine.forEach { m ->
            val already = m in on
            val shown = SharedModel.views[m.list]?.name ?: m.name
            Button(if (already) "$shown ✓" else "Add to $shown", primary = !already) {
                if (!already) { add(m); picking = false }
            }
        }
        Button("Cancel") { picking = false }
    }
}
