package app.stremonino.modern

import app.stremiolite.StremioProfiles
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.combinedClickable
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * "Who's watching?" at start (two or more profiles), Stremio's way: round tiles in the middle, each
 * login followed by its Stremio profiles, with PIN and kids marks; a dotted Add. Menu on a tile (TV)
 * or a long press (phone) has its choices: switch, kids lock, its Stremio profiles.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun WhoScreen(tv: Boolean, done: () -> Unit) {
    val act = LocalContext.current as? android.app.Activity
    @Suppress("UNUSED_VARIABLE") val v = Kids.version
    val s = Kids.state()
    var note by remember { mutableStateOf("") }
    var menu by remember { mutableStateOf<Profiles.Profile?>(null) }
    // Each login, then its Stremio profiles beside it.
    val all = Profiles.all()
    val ordered = all.filter { !it.isStremioProfile }.flatMap { m -> listOf(m) + all.filter { it.isStremioProfile && it.parent == m.id } } +
        all.filter { p -> p.isStremioProfile && all.none { it.id == p.parent } }
    val first = remember { androidx.compose.ui.focus.FocusRequester() }
    fun pick(p: Profiles.Profile) { if (p.id == Profiles.currentId) done() else act?.let { a -> Profiles.use(a, p) { note = it } } }
    Box(Modifier.fillMaxSize().background(Ink.ground), contentAlignment = Alignment.Center) {
        Column(
            Modifier.fillMaxWidth().statusBarsPadding().verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = if (tv) 40.dp else 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(22.dp),
        ) {
            Text("Who's watching?", fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.screen, color = Ink.text)
            androidx.compose.foundation.layout.FlowRow(
                Modifier.widthIn(max = if (tv) 900.dp else 560.dp),
                horizontalArrangement = Arrangement.spacedBy(if (tv) 28.dp else 18.dp, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                ordered.forEachIndexed { k, p ->
                    val here = p.id == Profiles.currentId
                    val tags = listOfNotNull(if (p.pinned) "PIN" else null, if (s.isLocked(p.id)) "kids" else null,
                        if (p.isStremioProfile) "on " + (Profiles.mainOf(p)?.name ?: "a login") else null).joinToString(" · ")
                    ProfileTile(p.name, tags, here, tv, Profiles.tint(if (p.isStremioProfile) "s:" + p.sid else p.id), if (here || (k == 0 && ordered.none { it.id == Profiles.currentId })) Modifier.focusRequester(first) else Modifier,
                        onMenu = { menu = p }) { pick(p) }
                }
                ProfileTile("Add", "a login", false, tv, 0, Modifier, add = true, onMenu = {}) { act?.let { Profiles.addNew(it) } }
            }
            if (note.isNotEmpty()) Notice(note, Mood.Problem)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button("Manage logins", kind = Kind.Quiet) { PanesMemory.lit["you"] = "Logins"; TabNav.request = Tab.You; done() }
                Button("Don't ask at start", kind = Kind.Quiet) { Profiles.askAtStart = false; done() }
            }
        }
    }
    androidx.compose.runtime.LaunchedEffect(Unit) { androidx.compose.runtime.withFrameNanos { }; runCatching { first.requestFocus() } }
    menu?.let { p ->
        ActionPanel(p.name, actions = buildList {
            add(Action(if (p.id == Profiles.currentId) "Carry on as ${p.name}" else "Watch as ${p.name}", main = true) { pick(p) })
            // Renaming, colour, the kids lock and PINs live in You › Logins (a TV opens You on that section).
            add(Action("Manage in You › Logins") { PanesMemory.lit["you"] = "Logins"; TabNav.request = Tab.You; done() })
        }) { menu = null }
    }
}

/** Who's watching, asked for from the menu (the profile's name at the top of the stick's menu). */
object WhoNav {
    var open by mutableStateOf(false)
    /** Opens it; a locked (kids) profile needs the parent PIN first (as at start, where it isn't asked). */
    fun ask() { if (Kids.locked()) Pin.ask("Parent PIN") { open = true } else open = true }
}

/** The colours a profile's circle can have: its fill and its letter. */
object ProfileTints {
    class Tint(val name: String, val fill: Color, val letter: Color)
    val all = listOf(
        Tint("Amber", Color(0xFF3A2A12), Color(0xFFF2B53F)),
        Tint("Blue", Color(0xFF23303A), Color(0xFFCFE0EC)),
        Tint("Green", Color(0xFF2C3A24), Color(0xFFD6E8C8)),
        Tint("Rose", Color(0xFF3A2433), Color(0xFFEBCFE0)),
        Tint("Teal", Color(0xFF203A36), Color(0xFFC8E8E2)),
        Tint("Clay", Color(0xFF41301C), Color(0xFFF0D2B4)),
    )
    fun of(i: Int) = all[Math.floorMod(i, all.size)]
}

/** A round tile on Who's watching: the first letter on its colour, the name under it, its marks under that. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun ProfileTile(name: String, tags: String, here: Boolean, tv: Boolean, tint: Int, modifier: Modifier, add: Boolean = false,
                        onMenu: () -> Unit, click: () -> Unit) {
    @Suppress("UNUSED_VARIABLE") val tv2 = Profiles.tintVersion
    val ring = rememberFocus()
    val shape = androidx.compose.foundation.shape.RoundedCornerShape(50)
    val d = if (tv) 104.dp else 84.dp
    val t = ProfileTints.of(tint)
    Column(Modifier.width(d + 36.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(
            modifier.size(d).focusLook(ring, shape, rest = if (here) Ink.amber else if (add) Ink.line else Color.Transparent, restWidth = if (here) 3.dp else 1.dp, grow = true)
                .clip(shape)
                .background(if (add) Ink.ground else t.fill)
                .onMenuKey(onMenu, click)
                .combinedClickable(onClick = click, onLongClick = onMenu),
            contentAlignment = Alignment.Center,
        ) {
            Text(if (add) "+" else name.trim().take(1).uppercase(), fontFamily = Display, fontWeight = FontWeight.Bold,
                fontSize = if (tv) 44.sp else 36.sp, color = if (add) Ink.dim else t.letter)
        }
        Text(name, fontFamily = Body, fontWeight = FontWeight.Medium, fontSize = T.body, color = if (ring.on || here) Ink.text else Ink.dim,
            maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        if (tags.isNotEmpty()) Text(tags, fontFamily = Mono, fontSize = T.small, color = Ink.dim, maxLines = 2,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
    }
}

/** Each login's profiles as Stremio has them (loaded when You › Logins shows), by the login's id here. */
object LoginsModel {
    val info = androidx.compose.runtime.mutableStateMapOf<String, StremioProfiles.Info>()
    fun load(mainId: String) {
        val key = Profiles.keys()[mainId] ?: return
        ModernPlatform.async({ StremioProfiles.info(key) }) { r ->
            r.onSuccess { info[mainId] = it; Profiles.refreshStremio(mainId, it.subs) }
        }
    }
}

/** One circle in a login's block: the login itself, or one of its profiles (on this device or not yet). */
private class Circle(val login: Profiles.Profile, val sub: StremioProfiles.Sub?, val here: Profiles.Profile?) {
    val isLogin get() = sub == null || sub.master
    val name get() = if (isLogin) login.name else sub!!.name
    val tintKey get() = if (isLogin) login.id else "s:" + sub!!.id
    val pinned get() = sub?.hasPin ?: (here?.pinned ?: false)
}

/**
 * You › Logins: each login (a Stremio account) as a block headed by its email, its profiles as
 * circles (the login itself first); OK on one watches as it, holding OK (or a long press) manages it.
 * "+" makes a new profile on that login; Add a login signs in another account.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun LoginsSection(tv: Boolean) {
    val act = LocalContext.current as? android.app.Activity
    @Suppress("UNUSED_VARIABLE") val v = Kids.version
    @Suppress("UNUSED_VARIABLE") val tv2 = Profiles.tintVersion
    var menu by remember { mutableStateOf<Circle?>(null) }
    var confirm by remember { mutableStateOf<Circle?>(null) }
    var naming by remember { mutableStateOf<Circle?>(null) }
    var pinFor by remember { mutableStateOf<Circle?>(null) }
    var adding by remember { mutableStateOf<Profiles.Profile?>(null) }
    // A change made: the list is read again (names, PINs, profiles added or deleted elsewhere).
    var ver by remember { mutableStateOf(0) }
    val logins = remember(ver) { Profiles.all().filter { !it.isStremioProfile } }
    logins.forEach { m -> androidx.compose.runtime.LaunchedEffect(m.id, ver) { LoginsModel.load(m.id) } }
    val kids = Kids.state()

    fun say(t: String) = Say.it(t)
    fun failed(e: Throwable) = say("Stremio said no: " + ((e as? app.stremiolite.Stremio.ApiError)?.message ?: "no connection"))
    /** A change on Stremio for [m]'s login, then everything read again. */
    fun onStremio(m: Profiles.Profile, done: String, call: (String) -> Unit) {
        val key = Profiles.keys()[m.id] ?: return say("${m.name} isn't signed in on this device")
        ModernPlatform.async({ call(key) }) { r -> r.onSuccess { say(done); ver++ }.onFailure { failed(it) } }
    }
    fun watch(c: Circle) {
        val a = act ?: return
        when {
            c.here != null -> Profiles.use(a, c.here) { say(it) }
            c.sub != null && c.sub.hasPin -> Pin.askPlain("${c.name}'s PIN") { pin -> Profiles.useStremio(a, c.login, c.sub, pin) { say(it) } }
            c.sub != null -> Profiles.useStremio(a, c.login, c.sub, "") { say(it) }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        logins.forEach { m ->
            val info = LoginsModel.info[m.id]
            val circles = buildList {
                add(Circle(m, info?.subs?.firstOrNull { it.master }, m))
                if (info != null) info.subs.filter { !it.master }.forEach { s -> add(Circle(m, s, Profiles.stremioHere(m.id, s.id))) }
                else Profiles.all().filter { it.parent == m.id }.forEach { p ->
                    add(Circle(m, StremioProfiles.Sub(p.sid, p.name, p.pinned, false, null, false), p))
                }
            }
            val shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp)
            Column(
                Modifier.fillMaxWidth().clip(shape).background(Ink.ground).border(1.dp, Ink.line, shape).padding(horizontal = 18.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(Profiles.email(m.id).ifEmpty { m.name }, fontFamily = Mono, fontSize = T.small, color = Ink.dim,
                        maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    Text("${circles.size} profile" + (if (circles.size == 1) "" else "s"), fontFamily = Body, fontSize = T.small, color = Ink.dim)
                }
                androidx.compose.foundation.layout.FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(if (tv) 22.dp else 14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    circles.forEach { c ->
                        val watching = c.here?.id == Profiles.currentId
                        val locked = c.here?.let { kids.isLocked(it.id) } == true
                        val caption = when {
                            c.isLogin -> if (watching) "main · watching" else "main"
                            watching -> "watching"
                            locked -> "locked"
                            c.pinned -> "PIN"
                            else -> "profile"
                        }
                        LoginCircle(c.name, caption, Profiles.tint(c.tintKey), watching, c.isLogin, locked, tv,
                            onMenu = { menu = c }) { if (watching) menu = c else watch(c) }
                    }
                    LoginCircle("Add profile", "", 0, false, false, false, tv, add = true, onMenu = {}) {
                        val room = info?.allowed?.let { it - info.subs.size }
                        if (room != null && room <= 0) say("Stremio allows ${info.allowed} profiles on this login") else adding = m
                    }
                }
            }
        }
        Row { Button("+ Add a login") { act?.let { Profiles.addNew(it) } } }
    }

    menu?.let { c ->
        val watching = c.here?.id == Profiles.currentId
        val locked = c.here?.let { kids.isLocked(it.id) } == true
        val tint = ProfileTints.of(Profiles.tint(c.tintKey))
        ActionPanel(c.name,
            line = if (c.isLogin) "the login " + Profiles.email(c.login.id) else "a profile on " + Profiles.email(c.login.id),
            actions = buildList {
                if (!watching) add(Action("Watch as ${c.name}", main = true) { watch(c) })
                add(Action("Rename") { naming = c })
                add(Action("Colour: ${tint.name}") { Profiles.nextTint(c.tintKey); menu = c })
                c.here?.let { h -> add(Action("Kids lock: " + if (locked) "on" else "off") { Pages.open(KidsPage(h.id, h.name)) }) }
                if (c.sub != null) add(Action("PIN to open: " + if (c.pinned) "set" else "none") { pinFor = c })
                if (c.isLogin) { if (!watching) add(Action("Sign out of this login") { confirm = c }) }
                else add(Action("Delete profile") { confirm = c })
            }) { menu = null }
    }
    confirm?.let { c ->
        ActionPanel(if (c.isLogin) "Sign out of ${c.name}?" else "Delete ${c.name}?",
            line = if (c.isLogin) "Takes this login and its profiles off this device. The Stremio account stays." else "Deletes it on every device, as in Stremio's app.",
            actions = listOf(
                Action(if (c.isLogin) "Sign out" else "Delete") {
                    val a = act ?: return@Action
                    if (c.isLogin) {
                        Profiles.all().filter { it.parent == c.login.id }.forEach { Profiles.remove(a, it.id) }
                        Profiles.remove(a, c.login.id); LoginsModel.info.remove(c.login.id); ver++; say("Signed out of ${c.name}")
                    } else onStremio(c.login, "${c.name} deleted") { key ->
                        StremioProfiles.delete(key, c.sub!!.id)
                    }.also { c.here?.let { h -> Profiles.remove(a, h.id) } }
                },
                Action("Cancel", main = true) {},
            )) { confirm = null }
    }
    naming?.let { c ->
        AskText("Rename ${c.name}", "", initial = c.name, tv = tv) { name ->
            naming = null
            val n = name?.trim().orEmpty()
            if (n.isEmpty() || n == c.name) return@AskText
            if (c.isLogin) { Profiles.renameEverywhere(c.login.id, n); ver++ }
            else onStremio(c.login, "Renamed") { key -> StremioProfiles.update(key, c.sub!!.id, name = n) }.also { c.here?.let { Profiles.rename(it.id, n) } }
        }
    }
    pinFor?.let { c ->
        AskText("PIN to open ${c.name}", "4 digits, asked each time someone switches to it.", secret = true, tv = tv) { pin ->
            pinFor = null
            val p = pin?.trim().orEmpty()
            if (pin == null) return@AskText
            if (p.length != 4 || !p.all(Char::isDigit)) { say("A PIN is 4 digits"); return@AskText }
            onStremio(c.login, "PIN saved") { key -> StremioProfiles.update(key, c.sub!!.id, pin = p) }
        }
    }
    adding?.let { m ->
        AskText("New profile on ${Profiles.email(m.id).ifEmpty { m.name }}", "Its name, e.g. Kids. It starts with this login's add-ons.", tv = tv) { name ->
            adding = null
            val n = name?.trim().orEmpty()
            if (n.isNotEmpty()) onStremio(m, "$n made") { key -> StremioProfiles.create(key, n, null) }
        }
    }
}

/** A circle in You › Logins: amber ringed while you watch as it; a lock on it when the kids lock is on. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun LoginCircle(name: String, caption: String, tint: Int, watching: Boolean, login: Boolean, locked: Boolean, tv: Boolean,
                        add: Boolean = false, onMenu: () -> Unit, click: () -> Unit) {
    val ring = rememberFocus()
    val shape = androidx.compose.foundation.shape.RoundedCornerShape(50)
    val d = if (tv) 76.dp else 64.dp
    val t = ProfileTints.of(tint)
    Column(Modifier.width(d + 24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box {
            Box(
                Modifier.size(d).focusLook(ring, shape, rest = when { watching -> Ink.amber; add -> Ink.line; login -> t.letter.copy(alpha = 0.45f); else -> Color.Transparent },
                    restWidth = if (watching) 3.dp else if (login) 2.dp else 1.dp, grow = true)
                    .clip(shape).background(if (add) Color.Transparent else t.fill)
                    .onMenuKey(onMenu, click)
                    .combinedClickable(onClick = click, onLongClick = onMenu),
                contentAlignment = Alignment.Center,
            ) {
                Text(if (add) "+" else name.trim().take(1).uppercase(), fontFamily = Display, fontWeight = FontWeight.Bold,
                    fontSize = if (tv) 30.sp else 26.sp, color = if (add) Ink.dim else t.letter)
            }
            if (locked) Box(Modifier.align(Alignment.BottomEnd).size(24.dp).clip(shape).background(Ink.amber), contentAlignment = Alignment.Center) {
                Glyph(androidx.compose.material.icons.Icons.Outlined.Lock, Ink.onAmber, 14.dp)
            }
        }
        Text(name, fontFamily = Body, fontWeight = if (add) FontWeight.Normal else FontWeight.SemiBold, fontSize = T.label,
            color = if (add) Ink.dim else Ink.text, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        if (caption.isNotEmpty()) Text(caption, fontFamily = Body, fontSize = T.small, color = if (watching) Ink.amber else Ink.dim, maxLines = 1)
    }
}
