package app.stremonino.modern

import androidx.compose.foundation.background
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

/** "Who's watching?" at start (two or more profiles): pick one, or carry on with the last. */
@Composable
fun WhoScreen(tv: Boolean, done: () -> Unit) {
    val act = LocalContext.current as? android.app.Activity
    @Suppress("UNUSED_VARIABLE") val v = Kids.version
    val s = Kids.state()
    Box(Modifier.fillMaxSize().background(Ink.ground), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier.widthIn(max = 560.dp).fillMaxWidth().statusBarsPadding().verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = if (tv) 48.dp else 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Who's watching?", fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.screen, color = Ink.text)
            var note by remember { mutableStateOf("") }
            Profiles.all().forEach { p ->
                val here = p.id == Profiles.currentId
                val tags = listOfNotNull(if (p.pinned) "PIN" else null, if (s.isLocked(p.id)) "kids" else null)
                Button(p.name + tags.joinToString("") { "  ·  $it" }, Modifier.fillMaxWidth(), primary = here) {
                    if (here) done() else act?.let { a -> Profiles.use(a, p) { note = it } }
                }
            }
            if (note.isNotEmpty()) Notice(note, Mood.Problem)
            Box(Modifier.fillMaxWidth().padding(vertical = 4.dp).background(Ink.line).padding(top = 1.dp))
            // As Classic: a new profile (create a free Stremio account, sign in with a code or with
            // email and password), and managing them (You › Profiles: rename, kids lock, remove).
            Button("Add a profile", Modifier.fillMaxWidth()) { act?.let { Profiles.addNew(it) } }
            Button("Manage profiles", Modifier.fillMaxWidth()) { TabNav.request = Tab.You; done() }
            Button("Don't ask at start", Modifier.fillMaxWidth()) { Profiles.askAtStart = false; done() }
        }
    }
}

/** You › Profiles: who's in use, switching, adding, renaming, the kids lock. */
@Composable
fun ProfilesSection(tv: Boolean) {
    val act = LocalContext.current as? android.app.Activity
    @Suppress("UNUSED_VARIABLE") val v = Kids.version
    var renaming by remember { mutableStateOf<String?>(null) }
    var newName by remember { mutableStateOf("") }
    var removing by remember { mutableStateOf<String?>(null) }
    var ask by remember { mutableStateOf(Profiles.askAtStart) }
    var failed by remember { mutableStateOf("") }
    val s = Kids.state()
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Profiles", fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.body, color = Ink.text, modifier = Modifier.padding(top = 8.dp))
        Profiles.all().forEach { p ->
            val here = p.id == Profiles.currentId
            val tag = listOfNotNull(if (here) "in use" else null, if (p.isStremioProfile) "Stremio profile of ${Profiles.mainOf(p)?.name ?: "a login"}" else null,
                if (p.pinned) "PIN" else null, if (s.isLocked(p.id)) "locked" else null).joinToString(" · ")
            Text(p.name + (if (tag.isNotEmpty()) "  ($tag)" else "") + Profiles.email(p.id).let { if (it.isEmpty()) "" else "  ·  $it" },
                fontFamily = Body, fontSize = T.body, color = Ink.text)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!here) Button("Switch") { act?.let { a -> Profiles.use(a, p) { failed = it } } }
                if (p.isStremioProfile) Button("Manage on Stremio") { Pages.open(StremioProfilesPage(p.parent)) }
                else {
                    Button("Rename") { renaming = p.id; newName = p.name }
                    Button("Stremio profiles") { Pages.open(StremioProfilesPage(p.id)) }
                }
                Button("Kids lock") { Pages.open(KidsPage(p.id, p.name)) }
                if (!here) Button(if (removing == p.id) "Yes, remove" else "Remove") {
                    if (removing == p.id) { Profiles.remove(act ?: return@Button, p.id); removing = null } else removing = p.id
                }
            }
            if (removing == p.id) Text("Takes ${p.name} off this device. Its Stremio account and everything in it stay.", fontFamily = Body, fontSize = T.label, color = Ink.dim)
            if (renaming == p.id) Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(newName, { newName = it }, singleLine = true, modifier = Modifier.widthIn(max = 280.dp))
                Button("Save", primary = true) { Profiles.rename(p.id, newName); renaming = null }
            }
        }
        if (failed.isNotEmpty()) Notice(failed, Mood.Problem)
        Button("Add a profile") { act?.let { Profiles.addNew(it) } }
        if (Profiles.all().size > 1) Button("Ask who's watching at start: " + if (ask) "on" else "off") {
            ask = !ask; Profiles.askAtStart = ask
        }
        Text("Each login is a Stremio account; its Stremio profiles (Stremio profiles) share that one sign-in. Every profile has its own add-ons, Basket and history. The kids lock and its PIN are the same as Classic's and follow the accounts to your other devices.",
            fontFamily = Body, fontSize = T.label, color = Ink.dim, modifier = Modifier.widthIn(max = 560.dp))
    }
}


/** You › Profiles › Stremio profiles: Stremio's own profiles on one login here ([mainId]). */
class StremioProfilesPage(val mainId: String) : Page() {
    var info by mutableStateOf<StremioProfiles.Info?>(null)
    var note by mutableStateOf("Asking Stremio…")
    val list = androidx.compose.foundation.lazy.LazyListState()
}

/**
 * Stremio's own profiles on a login, as Stremio's Manage Profiles: use one here (it joins Who's
 * watching), make a new one (with the login's add-ons), rename one, set or change its PIN, delete
 * one. One sign-in for all of them; each has its own history, Continue watching and add-ons, the
 * same as in Stremio's app.
 */
@Composable
fun StremioProfilesScreen(p: StremioProfilesPage, tv: Boolean) {
    val act = LocalContext.current as? android.app.Activity
    val main = Profiles.all().firstOrNull { it.id == p.mainId }
    val key = Profiles.keys()[p.mainId]
    var reload by remember { mutableStateOf(0) }
    var open by remember { mutableStateOf<String?>(null) }
    var naming by remember { mutableStateOf("") }
    var pinning by remember { mutableStateOf("") }
    var deleting by remember { mutableStateOf<String?>(null) }
    var newName by remember { mutableStateOf("") }
    var newPin by remember { mutableStateOf("") }
    var making by remember { mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(reload) {
        if (key == null) { p.note = "${main?.name ?: "This login"} isn't signed in on this device."; return@LaunchedEffect }
        ModernPlatform.async({ StremioProfiles.info(key) }) { r ->
            r.onSuccess { p.info = it; Profiles.refreshStremio(p.mainId, it.subs) }
                .onFailure { p.note = "Couldn't ask Stremio: " + ((it as? app.stremiolite.Stremio.ApiError)?.message ?: "no connection") }
        }
    }
    /** Runs a change on Stremio, then reloads the list (or says what went wrong). */
    fun change(done: String, call: () -> Unit) {
        p.note = "Asking Stremio…"
        ModernPlatform.async({ call() }) { r ->
            r.onSuccess { p.note = done; open = null; deleting = null; making = false; reload++ }
                .onFailure { p.note = "Stremio said no: " + ((it as? app.stremiolite.Stremio.ApiError)?.message ?: "no connection") }
        }
    }
    val pinOk = { pin: String -> pin.isEmpty() || (pin.length == 4 && pin.all(Char::isDigit)) }
    YouList(tv, p.list) {
        item { ScreenTop("Stremio profiles", tv, back = { Pages.back() }, line = Profiles.email(p.mainId).ifEmpty { main?.name ?: "" }) }
        item { Text("Profiles on this login, the same as in Stremio's app: each has its own history, Continue watching and add-ons, with one sign-in for all.",
            fontFamily = Body, fontSize = T.label, color = Ink.dim, modifier = Modifier.widthIn(max = 560.dp)) }
        val i = p.info
        if (i == null) { item { Notice(p.note, if (p.note.startsWith("Asking")) Mood.Loading else Mood.Problem) }; return@YouList }
        items(i.subs.size) { k ->
            val s = i.subs[k]
            val here = if (s.master) main else Profiles.stremioHere(p.mainId, s.id)
            val tags = listOfNotNull(if (s.master) "the login itself" else null, if (s.hasPin) "PIN" else null,
                if (here != null && !s.master) "on this device" else null, if (here?.id == Profiles.currentId) "in use" else null)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(s.name + tags.joinToString("") { "  ·  $it" }, fontFamily = Body, fontWeight = FontWeight.Medium, fontSize = T.body, color = Ink.text)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (here?.id != Profiles.currentId) Button(if (here != null) "Switch" else "Use here", primary = true) {
                        val a = act ?: return@Button
                        when {
                            s.master -> Profiles.switchTo(a, p.mainId)
                            s.hasPin -> Pin.askPlain("${s.name}'s PIN") { pin -> Profiles.useStremio(a, main!!, s, pin) { p.note = it; reload++ } }
                            else -> Profiles.useStremio(a, main!!, s, "") { p.note = it; reload++ }
                        }
                    }
                    Button("Rename", kind = Kind.Quiet) { open = "name:" + s.id; naming = s.name }
                    Button(if (s.hasPin) "Change PIN" else "Set a PIN", kind = Kind.Quiet) { open = "pin:" + s.id; pinning = "" }
                    if (!s.master) Button(if (deleting == s.id) "Yes, delete everywhere" else "Delete", kind = Kind.Quiet) {
                        if (deleting == s.id) change("${s.name} deleted") {
                            StremioProfiles.delete(key!!, s.id)
                        }.also { Profiles.stremioHere(p.mainId, s.id)?.let { h -> act?.let { a -> Profiles.remove(a, h.id) } } }
                        else deleting = s.id
                    }
                }
                if (deleting == s.id) Text("Deletes ${s.name} on every device, as in Stremio's app.", fontFamily = Body, fontSize = T.label, color = Ink.dim)
                if (open == "name:" + s.id) Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(naming, { naming = it }, singleLine = true, modifier = Modifier.widthIn(max = 280.dp))
                    Button("Save", primary = true) { if (naming.isNotBlank()) change("Renamed") { StremioProfiles.update(key!!, s.id, name = naming.trim()) } }
                }
                if (open == "pin:" + s.id) Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(pinning, { pinning = it.filter(Char::isDigit).take(4) }, singleLine = true, label = { Text("4 digits") },
                        visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.NumberPassword),
                        modifier = Modifier.widthIn(max = 200.dp))
                    Button("Save", primary = true) { if (pinning.length == 4) change("PIN saved") { StremioProfiles.update(key!!, s.id, pin = pinning) } }
                }
            }
        }
        if (p.note.isNotEmpty() && !p.note.startsWith("Asking")) item { Notice(p.note, if (p.note.startsWith("Stremio said") || p.note.startsWith("Couldn")) Mood.Problem else Mood.Empty) }
        item {
            val room = i.allowed?.let { it - i.subs.size }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!making) Button("New profile", primary = room == null || room > 0) {
                    if (room != null && room <= 0) p.note = "Stremio allows ${i.allowed} profiles on this login." else making = true
                } else {
                    OutlinedTextField(newName, { newName = it }, singleLine = true, label = { Text("Name (e.g. Kids)") }, modifier = Modifier.widthIn(max = 320.dp))
                    OutlinedTextField(newPin, { newPin = it.filter(Char::isDigit).take(4) }, singleLine = true, label = { Text("PIN (optional, 4 digits)") },
                        visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.NumberPassword),
                        modifier = Modifier.widthIn(max = 320.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button("Create", primary = true) {
                            if (newName.isBlank() || !pinOk(newPin)) p.note = "Give it a name (and a 4-digit PIN, if any)."
                            else change("${newName.trim()} made, with ${main?.name ?: "the login"}'s add-ons") {
                                StremioProfiles.create(key!!, newName.trim(), newPin.ifEmpty { null })
                            }
                        }
                        Button("Cancel", kind = Kind.Quiet) { making = false }
                    }
                }
                i.allowed?.let { Text("Stremio allows $it profiles on this login.", fontFamily = Body, fontSize = T.label, color = Ink.dim) }
            }
        }
    }
}
