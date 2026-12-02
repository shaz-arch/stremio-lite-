package app.stremonino.modern

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.stremiolite.AioRows
import app.stremiolite.Failsafe
import app.stremiolite.Health
import app.stremiolite.Http
import app.stremiolite.KeyCheck
import app.stremiolite.RowSetup
import app.stremiolite.SetupFlow
import app.stremiolite.StreamSetup
import app.stremiolite.Stremio

/**
 * Set up Stremonino in Modern, as Classic's: account, keys, rows, streams, Home, check. The work is
 * the shared [SetupFlow] (the same as Classic's and Linux's); these are its screens.
 */
object Setup {
    /** Goes up when anything here changes, so the open setup page redraws. */
    var version by mutableIntStateOf(0)
        private set
    fun changed() { version++ }

    private lateinit var aio: android.content.SharedPreferences
    fun init(c: Context) { aio = c.getSharedPreferences(Profiles.name("aio"), Context.MODE_PRIVATE) }

    // ── Keys (debrid ones stay on this device; TMDB, region, MDBList and Gemini sync to your own devices) ──
    fun debrid(): List<Pair<String, String>> = StreamSetup.parseKeys(Shared.text("debridKeys"))
    fun setDebrid(k: List<Pair<String, String>>) { Shared.putText("debridKeys", StreamSetup.writeKeys(k)); changed() }
    fun setSynced(key: String, v: String) { Shared.putText(key, v.trim()); Shared.send(); changed() }

    // ── AIOMetadata passwords, remembered on this device per install (as Classic) ──
    fun savedPassword(i: AioRows.Install): String? = aio.getString("pw:" + i.server + "/" + i.id, null)
    fun remember(i: AioRows.Install, pw: String) { aio.edit().putString("pw:" + i.server + "/" + i.id, pw).apply() }
    fun rememberLink(installUrl: String, pw: String) {
        val m = Regex("""^(https?://[^/]+(?:/.*?)?)/stremio/([^/]+)/manifest\.json$""").find(installUrl) ?: return
        aio.edit().putString("pw:" + m.groupValues[1] + "/" + m.groupValues[2], pw).apply()
    }

    fun addons() = HomeModel.addons
    /** The account's add-ons again, then a redraw. */
    fun refresh(done: () -> Unit = {}) = HomeModel.load { HomeModel.rearranged(); changed(); done() }

    fun status(step: String): String = when (step) {
        "account" -> "✓ " + Account.email.ifEmpty { "signed in" }
        "keys" -> listOfNotNull(
            "TMDB".takeIf { Shared.text("tmdbKey").isNotBlank() },
            StreamSetup.names(debrid()).joinToString(", ").ifEmpty { null },
            "MDBList".takeIf { Shared.text("mdblistKey").isNotBlank() },
            "Gemini".takeIf { Shared.text("geminiKey").isNotBlank() },
        ).let { if (it.isEmpty()) "○ none yet" else "✓ " + it.joinToString(", ") }
        "rows" -> SetupFlow.rowsStatus(addons())
        "streams" -> SetupFlow.streamsStatus(addons(), debrid())
        else -> ""
    }
}

/** A setup page, opened over the tabs. */
sealed class SetupPage : Page() {
    object Overview : SetupPage()
    class Step(val i: Int) : SetupPage()
    object Keys : SetupPage()
    object Streams : SetupPage()
    object Rows : SetupPage()
    class Checklist(val picks: RowSetup.Picks, val edit: AioRows.Loaded?, val password: String?) : SetupPage()
    /** One category's rows, to tick one by one (the same picks as the checklist it came from). */
    class CategoryRows(val picks: RowSetup.Picks, val category: String, val edit: AioRows.Loaded?) : SetupPage()
    object Collections : SetupPage()
    object Check : SetupPage()
    /** Something running (creating rows…): its lines as they come. */
    class Progress(val title: String) : SetupPage() {
        val lines = mutableStateListOf<String>()
        var next by mutableStateOf<(() -> Unit)?>(null)
    }
}

// ── Building blocks ─────────────────────────────────────────────────────

private fun pad(tv: Boolean) = if (tv) 40.dp else 20.dp

@Composable
private fun Form(tv: Boolean, title: String, sub: String = "", body: LazyListScope.() -> Unit) {
    LazyColumn(
        Modifier.fillMaxSize().then(if (tv) Modifier else Modifier.statusBarsPadding()),
        contentPadding = PaddingValues(horizontal = pad(tv), vertical = if (tv) 36.dp else 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // Read here, inside the list: a changed setting redraws its lines (read outside, the list kept the old text).
        @Suppress("UNUSED_VARIABLE") val v = Setup.version
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Button("Back") { Pages.back() }
                Heading(title, tv)
                if (sub.isNotEmpty()) Text(sub, fontFamily = Body, fontSize = 14.sp, color = Ink.dim)
            }
        }
        body()
    }
}

private fun LazyListScope.section(text: String) = item { Text(text, fontFamily = Display, fontSize = 15.sp, color = Ink.dim, modifier = Modifier.fillMaxWidth()) }
private fun LazyListScope.note(text: String) = item { Text(text, fontFamily = Body, fontSize = 13.sp, color = Ink.dim) }
private fun LazyListScope.line(label: String, detail: String, tv: Boolean, click: () -> Unit) = item { ListLine(label, detail, tv, click) }

/** Asks for text: a key (hidden while typed), a password, or a link. */
@Composable
fun AskText(title: String, message: String, initial: String = "", secret: Boolean = false, link: String = "", tv: Boolean = false, done: (String?) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    var show by remember { mutableStateOf(!secret) }
    var qr by remember { mutableStateOf(tv) }
    val ctx = LocalContext.current
    AlertDialog(
        onDismissRequest = { done(null) },
        containerColor = Ink.raised,
        title = { Text(title, color = Ink.text) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (message.isNotEmpty()) Text(message, color = Ink.dim, fontSize = 14.sp)
                // Get key: the page in the browser on a phone; on a TV (or if no browser opens) a QR code to scan.
                if (link.isNotEmpty()) {
                    if (!tv) Button("Get key ›") {
                        runCatching { ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(link))) }
                            .onFailure { qr = true }
                    }
                    if (qr) LinkQr(link) else if (!tv) Button("Show a QR code instead") { qr = true }
                }
                OutlinedTextField(value = text, onValueChange = { text = it }, singleLine = true,
                    visualTransformation = if (show) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = if (secret) KeyboardType.Password else KeyboardType.Text),
                    colors = OutlinedTextFieldDefaults.colors(focusedTextColor = Ink.text, unfocusedTextColor = Ink.text,
                        focusedBorderColor = Ink.amber, unfocusedBorderColor = Ink.line, cursorColor = Ink.amber))
                if (secret) Button(if (show) "Hide" else "Show") { show = !show }
            }
        },
        confirmButton = { Button("OK") { done(text.trim()) } },
        dismissButton = { Button("Cancel") { done(null) } },
    )
}

/** Opens a web page (a key's page): the browser on a phone; on a TV, the address to type on a phone. */
private fun openPage(c: Context, tv: Boolean, url: String, note: (String) -> Unit) {
    if (tv) { note("On your phone or computer, open: $url"); return }
    runCatching { c.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url)).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
        .onFailure { note("Open on another device: $url") }
}

@Composable
fun SetupScreen(p: SetupPage, tv: Boolean) {
    when (p) {
        SetupPage.Overview -> Overview(tv)
        is SetupPage.Step -> Step(p.i, tv)
        SetupPage.Keys -> Keys(tv)
        SetupPage.Streams -> Streams(tv)
        SetupPage.Rows -> Rows(tv)
        is SetupPage.Checklist -> Checklist(p, tv)
        is SetupPage.CategoryRows -> CategoryRows(p, tv)
        SetupPage.Collections -> Collections(tv)
        SetupPage.Check -> Check(tv)
        is SetupPage.Progress -> Progress(p, tv)
    }
}

// ── The steps ───────────────────────────────────────────────────────────

@Composable
private fun Overview(tv: Boolean) {
    Form(tv, "Set up Stremonino", "Everything Stremonino can set up, in order. Skip any step; nothing you already have is replaced without asking.") {
        SetupFlow.STEPS.forEachIndexed { i, (id, name) ->
            line("${i + 1}. $name", Setup.status(id).ifEmpty { "›" }, tv) { Pages.open(SetupPage.Step(i)) }
        }
        item { Button("Start from step 1", Modifier.fillMaxWidth(), primary = true) { Pages.open(SetupPage.Step(0)) } }
    }
}

@Composable
private fun Step(i: Int, tv: Boolean) {
    val (id, name) = SetupFlow.STEPS[i]
    val addons = Setup.addons()
    Form(tv, "Step ${i + 1} of ${SetupFlow.STEPS.size}: $name", Setup.status(id)) {
        when (id) {
            "account" -> {
                note("Signed in to Stremio as ${Account.email.ifEmpty { "your account" }}. Rows, streams and your lists live on this account, so every device signed in to it gets them.")
                note("A different account: sign out in Settings, then sign in or make a free account at stremio.com.")
            }
            "keys" -> {
                note("TMDB: where to watch, age ratings, For you (recommended). Debrid: what your streams play from. MDBList, Gemini: optional.")
                line("Your keys", "›", tv) { Pages.open(SetupPage.Keys) }
            }
            "rows" -> if (SetupFlow.aioRows(addons).isEmpty()) {
                note("Your Browse rows and the Index come from AIOMetadata.")
                line("Make my rows", "›", tv) { Pages.open(SetupPage.Checklist(RowSetup.defaults(), null, null)) }
            } else {
                val missing = SetupFlow.newRows(addons)
                note(if (missing.isEmpty()) "Your rows have everything in the catalogue's latest categories." else "New since your rows were made: ${missing.size} rows.")
                line("Your rows", "›", tv) { Pages.open(SetupPage.Rows) }
            }
            "streams" -> {
                note(if (SetupFlow.hasStreams(addons)) "You have streams. To use your keys from step 2, update them." else "Your streams come from AIOStreams with your debrid services (step 2).")
                line("Your streams", "›", tv) { Pages.open(SetupPage.Streams) }
                line("Fail-safe: Torrentio, used only if AIOStreams fails", if (SetupFlow.hasFailsafe(addons)) "✓ added ›" else "add ›", tv) { Pages.open(SetupPage.Streams) }
            }
            "home" -> {
                note("Browse and the Index: order, folders and hidden rows.")
                line("Arrange your rows", "›", tv) { ArrangeModel.start(); Pages.open(ArrangePage.Top) }
                val hide = Shared.flag("hideWatched")
                line("Watched films in lists", if (hide) "hidden" else "shown", tv) {
                    Shared.change({ Shared.putFlag("hideWatched", !hide) }) { Setup.changed() }
                }
            }
            else -> {
                note("Checks your account, add-ons, rows, streams and every key.")
                line("Is everything working?", "›", tv) { Pages.open(SetupPage.Check) }
            }
        }
        item {
            Button(if (i + 1 < SetupFlow.STEPS.size) "Next: ${SetupFlow.STEPS[i + 1].second}" else "Finish", Modifier.fillMaxWidth(), primary = true) {
                Pages.back()
                if (i + 1 < SetupFlow.STEPS.size) Pages.open(SetupPage.Step(i + 1)) else SetupFlow.end()
            }
        }
    }
}

// ── Keys ────────────────────────────────────────────────────────────────

private class KeyAsk(val title: String, val page: String, val about: String, val current: String, val save: (String) -> Unit)

@Composable
private fun Keys(tv: Boolean) {
    var asking by remember { mutableStateOf<KeyAsk?>(null) }
    var result by remember { mutableStateOf("") }
    fun check(name: String, f: () -> Health.Outcome) {
        result = "Checking your $name…"
        ModernPlatform.async({ f() }) { r ->
            val o = r.getOrNull()
            result = if (o == null) "$name: couldn't check (" + Http.describe(r.exceptionOrNull()!!) + ")"
            else (if (o.ok) "✓ " else "✗ ") + "$name: " + o.text + (if (!o.ok && o.help.isNotEmpty()) " · " + o.help else "")
        }
    }
    val tmdb = Shared.text("tmdbKey"); val mdb = Shared.text("mdblistKey"); val gem = Shared.text("geminiKey")
    val keys = Setup.debrid()
    Form(tv, "Your keys", "Each key is checked as soon as you enter it. Debrid keys stay on this device; TMDB, MDBList and Gemini go to your other devices.") {
        if (result.isNotEmpty()) item { Text(result, fontFamily = Mono, fontSize = 12.sp, color = Ink.amber) }
        section("TMDB")
        line("TMDB key", if (tmdb.isBlank()) "add ›" else "…" + tmdb.takeLast(4) + " ›", tv) {
            asking = KeyAsk("TMDB key", RowSetup.TMDB_KEY_PAGE, "Free account at themoviedb.org, then Settings › API › API Key.", tmdb) { v ->
                Setup.setSynced("tmdbKey", v); if (v.isNotBlank()) check("TMDB key") { KeyCheck.tmdb(v) }
            }
        }
        line("Your country (where to watch)", Shared.text("watchRegion").ifEmpty { "GB" } + " ›", tv) {
            val next = if (Shared.text("watchRegion").ifEmpty { "GB" } == "GB") "US" else "GB"
            Setup.setSynced("watchRegion", next)
        }
        section("Debrid (what your streams play from)")
        SetupFlow.serviceOrder(keys).forEach { svc ->
            val k = keys.firstOrNull { it.first == svc.id }?.second.orEmpty()
            line(svc.name, SetupFlow.keyDetail(keys, svc.id) + " ›", tv) {
                asking = KeyAsk("${svc.name} key", svc.keyPage, svc.hint, k) { v ->
                    Setup.setDebrid(StreamSetup.withKey(Setup.debrid(), svc.id, v))
                    if (v.isNotBlank()) check("${svc.name} key") { KeyCheck.debrid(svc.id, v) }
                }
            }
        }
        if (keys.size > 1) {
            note("The first is used first; the others are backups. Move one to the top:")
            keys.drop(1).forEach { (id, _) ->
                line("Use ${StreamSetup.service(id)?.name ?: id} first", "", tv) { Setup.setDebrid(listOf(keys.first { it.first == id }) + keys.filter { it.first != id }) }
            }
        }
        section("Optional")
        line("MDBList key (ratings, MDBList rows)", if (mdb.isBlank()) "add ›" else "…" + mdb.takeLast(4) + " ›", tv) {
            asking = KeyAsk("MDBList key", RowSetup.MDBLIST_KEY_PAGE, "Free account at mdblist.com, then Preferences › API key.", mdb) { v ->
                Setup.setSynced("mdblistKey", v); if (v.isNotBlank()) check("MDBList key") { KeyCheck.mdblist(v) }
            }
        }
        line("Gemini key (Ask AI in Search)", if (gem.isBlank()) "add ›" else "…" + gem.takeLast(4) + " ›", tv) {
            asking = KeyAsk("Gemini key", "https://aistudio.google.com/apikey", "Free at Google AI Studio: Get API key.", gem) { v ->
                Setup.setSynced("geminiKey", v); if (v.isNotBlank()) check("Gemini key") { KeyCheck.gemini(v) }
            }
        }
        item {
            Button("Check all my keys", Modifier.fillMaxWidth()) {
                result = "Checking…"
                ModernPlatform.async({ KeyCheck.checks(tmdb, keys, mdb, gem) { Http.describe(it) }.map { ch -> ch.name to ch.run() } }) { r ->
                    result = r.getOrNull()?.joinToString("\n") { (n, o) -> (if (o.ok) "✓ " else "✗ ") + "$n: " + o.text } ?: "Couldn't check"
                }
            }
        }
    }
    asking?.let { a ->
        AskText(a.title, a.about + if (a.current.isNotBlank()) "\nLeave it empty to remove it." else "", a.current, secret = true, link = a.page, tv = tv) { v ->
            asking = null
            if (v != null) a.save(v)
        }
    }
}

// ── Streams (AIOStreams and the Torrentio fail-safe) ────────────────────

@Composable
private fun Streams(tv: Boolean) {
    val addons = Setup.addons()
    val keys = Setup.debrid()
    val current = SetupFlow.currentStreams(addons.filter { StreamSetup.isAioStreams(it) })
    var replace by remember { mutableStateOf(addons.any { StreamSetup.isAioStreams(it) }) }
    var ask by remember { mutableStateOf<String?>(null) }   // "update" or "create"
    var msg by remember { mutableStateOf("") }
    Form(tv, "Your streams (AIOStreams)", "Makes an AIOStreams install with the stick-tuned settings, on ElfHosted's free server, with your debrid services, and adds it to your Stremio account.") {
        if (msg.isNotEmpty()) item { Text(msg, fontFamily = Mono, fontSize = 12.sp, color = Ink.amber) }
        section("Your debrid services")
        note(if (keys.isEmpty()) "None yet: add one in Your keys first." else StreamSetup.names(keys).joinToString(", then "))
        line("Your keys", "›", tv) { Pages.open(SetupPage.Keys) }
        if (current != null) {
            item { Button("Update my streams with these keys", Modifier.fillMaxWidth(), primary = true) { if (keys.isEmpty()) msg = "Add a debrid key first" else ask = "update" } }
            note("Same install: only the debrid services change. Needs its password.")
        }
        if (addons.any { StreamSetup.isAioStreams(it) }) line((if (replace) "✓ " else "") + "Replace my current AIOStreams", "", tv) { replace = !replace }
        item { Button(if (current != null) "Create my streams (a new install)" else "Create my streams", Modifier.fillMaxWidth(), primary = current == null) {
            if (keys.isEmpty()) msg = "Add a debrid key first" else { val pw = SetupFlow.password; if (pw != null) createStreams(keys, pw, replace) else ask = "create" }
        } }
        section("Fail-safe")
        val torrentio = addons.firstOrNull { Failsafe.isTorrentio(it) }
        line("Torrentio (if AIOStreams fails)", if (torrentio != null) "✓ added · update ›" else "add ›", tv) {
            val link = SetupFlow.failsafeLink(keys); val key = Account.authKey
            when {
                link == null -> msg = "Add a debrid key first"
                key == null -> msg = "Sign in first"
                else -> {
                    msg = if (torrentio != null) "Updating Torrentio with your key…" else "Adding Torrentio…"
                    ModernPlatform.async({ Stremio.installAddon(key, link) }) { r ->
                        msg = if (r.isFailure) "Couldn't add it: " + Http.describe(r.exceptionOrNull()!!) else "✓ Torrentio added: used only when AIOStreams gives nothing"
                        Setup.refresh()
                    }
                }
            }
        }
    }
    when (ask) {
        "update" -> AskText("AIOStreams password", "The one you chose when your streams were made.", secret = true) { pw ->
            ask = null
            if (!pw.isNullOrEmpty() && current != null) {
                val p = SetupPage.Progress("Updating your streams"); p.lines += "Saving your debrid services into your AIOStreams…"; Pages.open(p)
                ModernPlatform.async({ StreamSetup.update(current.transportUrl, pw, keys) }) { r ->
                    p.lines.clear()
                    r.onSuccess { p.lines += "Done: your streams now use ${StreamSetup.names(keys).joinToString(", then ")}."; p.lines += "Nothing else changed. Every device signed in uses them." }
                        .onFailure { e -> p.lines += "Couldn't update: " + SetupFlow.errorText(e) }
                }
            }
        }
        "create" -> AskText("AIOStreams password", "Choose one (6+ characters). Needed to change these settings later on AIOStreams' page.", secret = true) { pw ->
            ask = null
            when {
                pw == null -> {}
                pw.length < SetupFlow.MIN_PASSWORD -> msg = "Use at least ${SetupFlow.MIN_PASSWORD} characters"
                else -> { SetupFlow.offer(pw); createStreams(keys, pw, replace) }
            }
        }
    }
}

private fun createStreams(keys: List<Pair<String, String>>, pw: String, replace: Boolean) {
    val key = Account.authKey ?: return
    val p = SetupPage.Progress("Creating your streams"); p.lines += "Creating your AIOStreams… (this can take a minute)"; Pages.open(p)
    ModernPlatform.async({ SetupFlow.createStreams(key, keys, pw, replace) }) { r ->
        p.lines.clear()
        r.onSuccess { removed ->
            p.lines += "Done. Your streams are on your Stremio account."
            if (removed > 0) p.lines += "Your old AIOStreams was taken off the account."
            p.lines += "Every device signed in to it uses them. Keep your password: it opens the settings on AIOStreams' page."
            Setup.refresh()
        }.onFailure { e -> p.lines += "Couldn't create the streams: " + SetupFlow.errorText(e) }
    }
}

// ── Rows (AIOMetadata) ──────────────────────────────────────────────────

@Composable
private fun Rows(tv: Boolean) {
    val list = SetupFlow.aioRows(Setup.addons())
    var loading by remember { mutableStateOf("") }
    var askFor by remember { mutableStateOf<AioRows.Install?>(null) }
    fun open(i: AioRows.Install, pw: String) {
        loading = "Loading your AIOMetadata settings…"
        ModernPlatform.async({ AioRows.load(i, pw) }) { r ->
            r.onSuccess { l ->
                Setup.remember(i, pw); loading = ""
                val picks = RowSetup.picksFrom(l.config)
                RowSetup.complete(l.catalogs, picks.region)
                Pages.open(SetupPage.Checklist(picks, l, pw))
            }.onFailure { e -> loading = "Couldn't open your rows: " + SetupFlow.errorText(e) }
        }
    }
    Form(tv, "Your rows (AIOMetadata)", "Pick streaming services and categories from the full catalogue.") {
        // What the free server counts: switched-on rows, on Browse and in the Index together.
        SetupFlow.inUseLine(Setup.addons())?.let { line(it, "copies and combined rows don't count", tv) {} }
        if (loading.isNotEmpty()) item { Text(loading, fontFamily = Mono, fontSize = 12.sp, color = Ink.amber) }
        val a = list.firstOrNull { it.stickRows } ?: list.firstOrNull()
        val inst = a?.let { AioRows.install(it) }
        if (inst != null) line("Categories and streaming services", "›", tv) {
            val saved = Setup.savedPassword(inst)
            if (saved != null) open(inst, saved) else askFor = inst
        }
        line("TMDB Collections add-on", (if (RowSetup.hasCollectionsAddon(Setup.addons())) "on your account ✓" else "needed for Collections") + " ›", tv) { Pages.open(SetupPage.Collections) }
        line(if (list.isEmpty()) "Create your rows" else "Start again from the full catalogue", "›", tv) { Pages.open(SetupPage.Checklist(RowSetup.defaults(), null, null)) }
        if (list.isNotEmpty()) note("(Starting again makes a new AIOMetadata and replaces yours.)")
    }
    askFor?.let { i ->
        AskText("AIOMetadata password", "The one you chose when your rows were made. This device remembers it.", secret = true) { pw ->
            askFor = null
            if (!pw.isNullOrEmpty()) open(i, pw)
        }
    }
}

/** Bumped when rows are ticked on a category's page, so the checklist's counts follow. */
private object PickCounts { var version by mutableIntStateOf(0) }

/** "Selected: 176 of 200 rows": what the free server would count after saving these picks. */
private fun selectedLine(picks: RowSetup.Picks, edit: AioRows.Loaded?): Pair<String, Boolean> {
    val n = if (edit != null) RowSetup.serverCountFor(picks, edit.catalogs) else RowSetup.count(picks)
    val over = n > RowSetup.SERVER_LIMIT
    return "Selected: $n of ${RowSetup.SERVER_LIMIT} rows" + (if (over) " · ${n - RowSetup.SERVER_LIMIT} over" else " · ${RowSetup.SERVER_LIMIT - n} left") to over
}

@Composable
private fun CategoryRows(p: SetupPage.CategoryRows, tv: Boolean) {
    val picks = p.picks
    @Suppress("UNUSED_VARIABLE") val v = PickCounts.version
    val rows = RowSetup.rowsIn(picks, p.category)
    Form(tv, p.category, "Tick the rows you want. Your choices stay when you save the categories again.") {
        val (sel, over) = selectedLine(picks, p.edit)
        item { Text(sel, fontFamily = Mono, fontSize = 13.sp, color = if (over) Ink.amber else Ink.text) }
        val on = p.category in picks.categories
        line((if (on) "✓ " else "    ") + "The whole category", "${rows.count { it.on }} of ${rows.size} on", tv) {
            RowSetup.setCategory(picks, p.category, !on); PickCounts.version++
        }
        section("Rows")
        rows.forEach { r ->
            line((if (r.on) "✓ " else "    ") + r.label, if (r.needsKey) "needs an MDBList key" else app.stremiolite.MetaParse.typeLabel(r.type), tv) {
                if (!r.needsKey) { RowSetup.setRow(picks, r.key, !r.on); PickCounts.version++ }
            }
        }
    }
}

@Composable
private fun Checklist(p: SetupPage.Checklist, tv: Boolean) {
    val picks = p.picks
    if (picks.mdblistKey.isBlank()) picks.mdblistKey = Shared.text("mdblistKey")
    if (picks.tmdbKey.isBlank()) picks.tmdbKey = Shared.text("tmdbKey")
    if (picks.geminiKey.isBlank()) picks.geminiKey = Shared.text("geminiKey")
    var ver by remember { mutableIntStateOf(0) }
    var ask by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf("") }
    fun bump() { ver++ }
    val edit = p.edit
    Form(tv, if (edit != null) "Categories" else "Create your rows") {
        @Suppress("UNUSED_VARIABLE") val v = ver + PickCounts.version
        // The running count against the free server's limit, as you tick.
        val (sel, over) = selectedLine(picks, edit)
        item { Text(sel, fontFamily = Mono, fontSize = 13.sp, color = if (over) Ink.amber else Ink.text) }
        if (msg.isNotEmpty()) item { Text(msg, fontFamily = Mono, fontSize = 12.sp, color = Ink.amber) }
        if (edit == null) line("Region", picks.region.label + " ›", tv) {
            picks.region = if (picks.region == RowSetup.Region.UK) RowSetup.Region.US else RowSetup.Region.UK
            picks.services.clear(); picks.services += RowSetup.defaultServices(picks.region); bump()
        } else note("Region: ${picks.region.label} (set when created)")
        line("Size", picks.size.label + " ›", tv) {
            val sizes = RowSetup.Size.values(); RowSetup.resize(picks, sizes[(picks.size.ordinal + 1) % sizes.size]); bump()
        }
        section("Streaming services (Top 10 and Streaming)")
        RowSetup.services(picks.region).forEach { svc ->
            line((if (svc in picks.services) "✓ " else "    ") + svc, "", tv) { if (svc in picks.services) picks.services -= svc else picks.services += svc; bump() }
        }
        section("Categories")
        note("Open a category to tick its rows one by one.")
        RowSetup.categories.forEach { c ->
            val rows = RowSetup.rowsIn(picks, c)
            val on = rows.count { it.on }
            line((if (on > 0) "✓ " else "    ") + c, "$on of ${rows.size} rows ›", tv) { Pages.open(SetupPage.CategoryRows(picks, c, edit)) }
        }
        if (edit != null) {
            val others = RowSetup.others(edit.catalogs)
            if (others.isNotEmpty()) line("Other rows in your config (${others.size})", if (picks.othersOff) "turn off" else "keep", tv) { picks.othersOff = !picks.othersOff; bump() }
        }
        section("Optional keys (from Your keys)")
        note("MDBList: " + (if (picks.mdblistKey.isNotBlank()) "set ✓" else "adds ${RowSetup.mdblistCount(picks)} rows") + " · TMDB: " + (if (picks.tmdbKey.isNotBlank()) "set ✓" else "not needed"))
        line("Your keys", "›", tv) { Pages.open(SetupPage.Keys) }
        item {
            Button(if (edit != null) "Save to AIOMetadata" else "Create my rows", Modifier.fillMaxWidth(), primary = true) {
                val problem = SetupFlow.tooManyRows(picks, edit)
                when {
                    problem != null -> msg = problem
                    edit != null -> {
                        msg = "Saving…"
                        ModernPlatform.async({ SetupFlow.saveRows(edit, p.password!!, picks) }) { r ->
                            msg = if (r.isSuccess) "✓ Saved. Browse reloads your rows." else "Couldn't save: " + SetupFlow.errorText(r.exceptionOrNull()!!)
                            if (r.isSuccess) Setup.refresh()
                        }
                    }
                    else -> { val pw = SetupFlow.password; if (pw != null) createRows(picks, pw) else ask = true }
                }
            }
        }
    }
    if (ask) AskText("AIOMetadata password", "Choose one (6+ characters): it changes these rows later, here or on AIOMetadata's page. This device remembers it.", secret = true) { pw ->
        ask = false
        when {
            pw == null -> {}
            pw.length < SetupFlow.MIN_PASSWORD -> msg = "Use at least ${SetupFlow.MIN_PASSWORD} characters"
            else -> { SetupFlow.offer(pw); createRows(picks, pw) }
        }
    }
}

private fun createRows(picks: RowSetup.Picks, pw: String, tmdbKey: String = picks.tmdbKey) {
    val key = Account.authKey ?: return
    val p = SetupPage.Progress("Creating your rows"); p.lines += "Creating your AIOMetadata… (up to a minute)"; Pages.open(p)
    val addons = Setup.addons()
    ModernPlatform.async({ SetupFlow.createRows(key, picks, pw, tmdbKey, addons) }) { r ->
        p.lines.clear()
        r.onSuccess { made ->
            Setup.rememberLink(made.installUrl, pw)
            p.lines += "Done. Your rows are on your Stremio account; every device signed in to it gets them."
            p.lines += "Keep your password: you need it to change rows on another device."
            Setup.refresh()
        }.onFailure { e ->
            p.lines += "Couldn't create the rows: " + SetupFlow.errorText(e)
            if (SetupFlow.needsTmdbKey(e)) p.lines += "It needs a TMDB key: add yours in Your keys, then try again."
            p.next = { Pages.back(); createRows(picks, pw, Shared.text("tmdbKey")) }
        }
    }
}

@Composable
private fun Collections(tv: Boolean) {
    val on = RowSetup.hasCollectionsAddon(Setup.addons())
    var msg by remember { mutableStateOf("") }
    var ask by remember { mutableStateOf(false) }
    fun install(link: String) {
        val key = Account.authKey ?: return
        msg = "Adding TMDB Collections…"
        ModernPlatform.async({ SetupFlow.addCollections(key, link) }) { r ->
            msg = if (r.isSuccess) "✓ Added. Collections now open their film series." else "Couldn't add it: " + Http.describe(r.exceptionOrNull()!!)
            Setup.refresh()
        }
    }
    Form(tv, "TMDB Collections", "Collections rows list film series (Harry Potter, Alien…). Opening one needs the TMDB Collections add-on on your account. It's added for details only: no extra rows.") {
        if (msg.isNotEmpty()) item { Text(msg, fontFamily = Mono, fontSize = 12.sp, color = Ink.amber) }
        note("On your account: " + if (on) "yes ✓" else "no")
        if (!on) line("Add it now (standard settings)", "›", tv) { install(RowSetup.collectionsAddon) }
        line("Use my own install link", "paste ›", tv) { ask = true }
        if (on) line("Take it off the account", "", tv) {
            val key = Account.authKey
            if (key != null) ModernPlatform.async({ SetupFlow.removeCollections(key) }) { r ->
                msg = if (r.isSuccess) "Taken off. Collections rows won't open." else "Couldn't: " + Http.describe(r.exceptionOrNull()!!)
                Setup.refresh()
            }
        }
    }
    if (ask) AskText("TMDB Collections install link", "From its settings page: Install, or copy the link.") { v -> ask = false; if (!v.isNullOrBlank()) install(v) }
}

// ── Check ───────────────────────────────────────────────────────────────

@Composable
private fun Check(tv: Boolean) {
    val results = remember { mutableStateListOf<String>() }
    var started by remember { mutableStateOf(false) }
    if (!started) {
        started = true
        val addons = Setup.addons()
        val keys = Setup.debrid()
        results += "Account: " + (if (Account.authKey != null) "✓ signed in as ${Account.email}" else "✗ not signed in")
        results += "Rows: " + Setup.status("rows")
        results += "Streams: " + Setup.status("streams") + (if (SetupFlow.hasFailsafe(addons)) " · fail-safe ✓" else " · no fail-safe")
        results += "Checking your keys…"
        ModernPlatform.async({ KeyCheck.checks(Shared.text("tmdbKey"), keys, Shared.text("mdblistKey"), Shared.text("geminiKey")) { Http.describe(it) }.map { it.name to it.run() } }) { r ->
            results.remove("Checking your keys…")
            r.getOrNull()?.forEach { (n, o) -> results += (if (o.ok) "✓ " else "✗ ") + "$n: " + o.text + (if (!o.ok && o.help.isNotEmpty()) " · " + o.help else "") }
            if (r.getOrNull().isNullOrEmpty()) results += "No keys to check yet."
        }
    }
    Form(tv, "Is everything working?") {
        results.forEach { l -> item { Text(l, fontFamily = Mono, fontSize = 13.sp, color = if (l.startsWith("✗")) Ink.amber else Ink.text) } }
    }
}

@Composable
private fun Progress(p: SetupPage.Progress, tv: Boolean) {
    Form(tv, p.title) {
        p.lines.forEach { l -> item { Text(l, fontFamily = Body, fontSize = 15.sp, color = Ink.text) } }
        p.next?.let { n -> item { Button("Try again", Modifier.fillMaxWidth(), primary = true) { n() } } }
    }
}
