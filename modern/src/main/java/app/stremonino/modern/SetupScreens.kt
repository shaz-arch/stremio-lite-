package app.stremonino.modern

import androidx.compose.ui.Alignment
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Folder
import app.stremiolite.Addon
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
    /** Get started: the three things Stremonino needs (debrid, streams, rows), each set up from here. */
    object Start : SetupPage()
    /** Tailoring rows further on AIOMetadata's own site, and how Stremonino files what you add there. */
    object Tailor : SetupPage()
    object Overview : SetupPage()
    class Step(val i: Int) : SetupPage()
    object Keys : SetupPage()
    object Streams : SetupPage()
    object Rows : SetupPage()
    class Checklist(val picks: RowSetup.Picks, val edit: AioRows.Loaded?, val password: String?) : SetupPage()
    /** One category's rows, to tick one by one (the same picks as the checklist it came from). */
    class CategoryRows(val picks: RowSetup.Picks, val category: String, val edit: AioRows.Loaded?) : SetupPage()
    object Collections : SetupPage()
    /** Export or import your setup (rows, layout, lists) as a file. */
    object Transfer : SetupPage()
    object Check : SetupPage()
    /** Something running (creating rows…): its lines as they come. */
    class Progress(val title: String) : SetupPage() {
        val lines = mutableStateListOf<String>()
        var next by mutableStateOf<(() -> Unit)?>(null)
        /** Finished (done or not): OK then leaves setup. */
        var finished by mutableStateOf(false)
    }
}

// ── Building blocks ─────────────────────────────────────────────────────

private fun pad(tv: Boolean) = Space.side(tv)

@Composable
private fun Form(tv: Boolean, title: String, sub: String = "", body: LazyListScope.() -> Unit) {
    val own = androidx.compose.runtime.saveable.rememberSaveable(saver = androidx.compose.foundation.lazy.LazyListState.Saver) { androidx.compose.foundation.lazy.LazyListState() }
    LazyColumn(
        Modifier.fillMaxSize().then(if (tv) Modifier else Modifier.statusBarsPadding()),
        state = LocalSetupList.current ?: own,
        contentPadding = PaddingValues(horizontal = pad(tv), vertical = Space.top(tv)),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // Read here, inside the list: a changed setting redraws its lines (read outside, the list kept the old text).
        @Suppress("UNUSED_VARIABLE") val v = Setup.version
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                ScreenTop(title, tv, back = { Pages.back() })
                if (sub.isNotEmpty()) Text(sub, fontFamily = Body, fontSize = T.body, color = Ink.dim)
            }
        }
        body()
    }
}

private fun LazyListScope.section(text: String) = item {
    Text(text.uppercase(), fontFamily = Mono, fontWeight = FontWeight.Bold, fontSize = T.small, color = Ink.dim, letterSpacing = 1.5.sp,
        modifier = Modifier.fillMaxWidth().padding(start = 6.dp, top = 18.dp, bottom = 2.dp))
}
private fun LazyListScope.note(text: String) = item { Text(text, fontFamily = Body, fontSize = T.meta, color = Ink.dim, modifier = Modifier.padding(horizontal = 6.dp)) }
private fun LazyListScope.line(label: String, detail: String, tv: Boolean, click: () -> Unit) = item { ListLine(label, detail, tv, click) }

/** Asks for text: a key (hidden while typed), a password, or a link. */
@Composable
fun AskText(title: String, message: String, initial: String = "", secret: Boolean = false, link: String = "", tv: Boolean = false, done: (String?) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    var show by remember { mutableStateOf(!secret) }
    var qr by remember { mutableStateOf(tv) }
    val ctx = LocalContext.current
    // Its own window: the list it was opened from must not try to ring its buttons.
    androidx.compose.runtime.CompositionLocalProvider(LocalGlide provides null) {
    AlertDialog(
        onDismissRequest = { done(null) },
        containerColor = Ink.raised,
        title = { Text(title, color = Ink.text) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (message.isNotEmpty()) Text(message, color = Ink.dim, fontSize = T.body)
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
}

/** Opens a web page (a key's page): the browser on a phone; on a TV, the address to type on a phone. */
private fun openPage(c: Context, tv: Boolean, url: String, note: (String) -> Unit) {
    if (tv) { note("On your phone or computer, open: $url"); return }
    runCatching { c.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url)).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
        .onFailure { note("Open on another device: $url") }
}

/** The setup page's own scroll place (kept with the page, so Back lands where you were). */
private val LocalSetupList = androidx.compose.runtime.compositionLocalOf<androidx.compose.foundation.lazy.LazyListState?> { null }

/** Leaves the setup pages: back to where setup was opened from (You, or the tab). */
fun leaveSetup() { while (Pages.stack.lastOrNull() is SetupPage) Pages.back() }

@Composable
fun SetupScreen(p: SetupPage, tv: Boolean) = androidx.compose.runtime.CompositionLocalProvider(LocalSetupList provides p.list) {
    when (p) {
        SetupPage.Start -> Start(tv)
        SetupPage.Tailor -> Tailor(tv)
        SetupPage.Overview -> Overview(tv)
        is SetupPage.Step -> Step(p.i, tv)
        SetupPage.Keys -> Keys(tv)
        SetupPage.Streams -> Streams(tv)
        SetupPage.Rows -> Rows(tv)
        is SetupPage.Checklist -> Checklist(p, tv)
        is SetupPage.CategoryRows -> CategoryRows(p, tv)
        SetupPage.Collections -> Collections(tv)
        SetupPage.Transfer -> Transfer(tv)
        SetupPage.Check -> Check(tv)
        is SetupPage.Progress -> Progress(p, tv)
    }
}

// ── Get started ─────────────────────────────────────────────────────────

/** Get started is offered once per start when the account can't play anything yet (or has only basic rows). */
object SetupNudge {
    var shown = false
    fun wanted(addons: List<Addon>): Boolean =
        addons.isNotEmpty() && !Shared.flag("setupNudgeOff") && !Kids.locked() &&
            (!SetupFlow.hasStreams(addons) || SetupFlow.aioRows(addons).isEmpty())
}

/** One of Get started's three needs: what it is, why, whether it's done, and the one button for it. */
private fun LazyListScope.need(tv: Boolean, n: Int, title: String, done: Boolean, status: String, why: String, button: String, main: Boolean, go: () -> Unit) = item(key = "need$n") {
    val shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp)
    Column(
        Modifier.fillMaxWidth().widthIn(max = 760.dp).clip(shape)
            .background(if (done) Ink.groundAt(0.6f) else Ink.raised).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(if (done) "✓" else "$n", fontFamily = Mono, fontWeight = FontWeight.Bold, fontSize = T.label,
                color = if (done) Ink.onAmber else Ink.amber,
                modifier = Modifier.clip(androidx.compose.foundation.shape.RoundedCornerShape(50)).background(if (done) Ink.amber else Ink.ground)
                    .padding(horizontal = 9.dp, vertical = 3.dp))
            Text(title, fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.title, color = Ink.text, modifier = Modifier.weight(1f))
            Text(status, fontFamily = Mono, fontSize = T.meta, color = if (done) Ink.dim else Ink.amber, maxLines = 1)
        }
        Text(why, fontFamily = Body, fontSize = T.label, color = Ink.dim)
        Button(button, primary = main, click = go)
    }
}

/**
 * Get started: Stremio on its own only has a basic catalogue and nothing to play. Stremonino needs a
 * debrid service (fast streams, and the background checks), AIOStreams (finds streams for each title,
 * cached ones only) and AIOMetadata (Browse and the Index). The next one to do is the lit button.
 */
@Composable
private fun Start(tv: Boolean) {
    @Suppress("UNUSED_VARIABLE") val v = Setup.version
    val addons = Setup.addons()
    val keys = Setup.debrid()
    val hasKey = keys.isNotEmpty()
    val streams = SetupFlow.hasStreams(addons)
    val rows = SetupFlow.aioRows(addons).isNotEmpty()
    val next = when { !hasKey -> 1; !streams -> 2; !rows -> 3; else -> 0 }
    Form(tv, "Get started", if (next == 0) "All set: everything Stremonino needs is in place." else "Three things, each set up here once. Your keys and rows stay on your Stremio account.") {
        need(tv, 1, "A debrid service", hasKey, if (hasKey) StreamSetup.names(keys).joinToString(", ") else "needed",
            "Fetches streams fast, and lets Stremonino check in the background which titles are ready to play. You get an account with one (Real-Debrid, TorBox, AllDebrid…) and add its key here.",
            if (hasKey) "Your keys" else "Add my debrid key", next == 1) { Pages.open(SetupPage.Keys) }
        need(tv, 2, "Somewhere to find streams", streams, if (streams) "AIOStreams" else "needed",
            "AIOStreams looks for streams for each title through your debrid service. Stremonino makes yours: cached streams only, so what plays starts straight away.",
            if (streams) "Your streams" else "Make my streams", next == 2) { Pages.open(SetupPage.Streams) }
        need(tv, 3, "Rows to browse", rows, if (rows) "AIOMetadata" else "basic only",
            "AIOMetadata gives you Browse and the Index: the main rows on Browse, everything else filed into Index folders. Pick a size and your services; tailor it later if you like.",
            if (rows) "Your rows" else "Make my rows", next == 3) {
            if (rows) Pages.open(SetupPage.Rows) else Pages.open(SetupPage.Checklist(RowSetup.defaults(), null, null))
        }
        line("Tailor your rows further", "on AIOMetadata's site ›", tv) { Pages.open(SetupPage.Tailor) }
        line("Every setup step", "keys, rows, streams, extras, a full check ›", tv) { SetupFlow.begin(); Pages.open(SetupPage.Overview) }
        if (next != 0) item(key = "later") {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button("Not now", kind = Kind.Quiet) { Pages.back() }
                Button("Don't show this at start", kind = Kind.Quiet) { Shared.putFlag("setupNudgeOff", true); Shared.send(); Pages.back() }
            }
        }
    }
}

/**
 * Tailoring rows further: AIOMetadata's own site has every option. What Stremonino does with a row
 * comes from its name ("Folder > Movies: Name" goes into the Index, in that folder; no ">" goes on
 * Browse), or from Arrange your rows, which moves any row without renaming it.
 */
@Composable
private fun Tailor(tv: Boolean) {
    val list = SetupFlow.aioRows(Setup.addons())
    val a = list.firstOrNull { it.stickRows } ?: list.firstOrNull()
    val page = a?.transportUrl?.removeSuffix("/manifest.json")?.trimEnd('/')?.plus("/configure") ?: (RowSetup.SERVER + "/configure")
    val id = a?.let { AioRows.install(it) }?.id
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var reload by remember { mutableStateOf("") }
    Form(tv, "Tailor your rows", "Your starter rows cover most of it. For anything more, AIOMetadata's own site has every option.") {
        section("How Stremonino files a row")
        note("A name like \"Horror > Movies: Slashers\" goes into the Index, in a folder called Horror. A name with no \">\" goes on Browse.")
        note("Or don't worry about names: add the row on the site, then move it with Arrange, to Browse or any Index folder.")
        section("On the site")
        note("Sign in with your AIOMetadata ID" + (id?.let { " ($it)" } ?: "") + " and the password you chose. Save there, then reload your rows here.")
        if (tv) { item(key = "qr") { LinkQr(page) }; note(page) }
        else line("Open AIOMetadata's site", "›", tv) { runCatching { ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(page))) } }
        line("Reload my rows", reload.ifEmpty { "after saving on the site ›" }, tv) {
            reload = "Reloading…"
            HomeModel.reload { reload = if (HomeModel.status.startsWith("Couldn't")) HomeModel.status else "Reloaded: ${HomeModel.rows.size} rows ✓"; Setup.changed() }
        }
        line("Arrange Browse", "›", tv) { ArrangeModel.start(); Pages.open(ArrangeEditPage(true)) }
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
                line("Arrange Browse", "›", tv) { ArrangeModel.start(); Pages.open(ArrangeEditPage(true)) }
                line("Trailers on the Browse billboard (phone)", if (HeroTrailers.on) "on" else "off", tv) { HeroTrailers.flip() }
                @Suppress("UNUSED_VARIABLE") val rv = RatingFilter.version
                line("Rating filter: keep to IMDb", RatingFilter.label(), tv) { RatingFilter.nextMin() }
                if (RatingFilter.min > 0) {
                    fun yn(w: String) = if (RatingFilter.applies(w)) "on" else "off"
                    line("  · Your profile rows", yn(RatingFilter.PROFILE), tv) { RatingFilter.toggle(RatingFilter.PROFILE) }
                    line("  · Your groups rows", yn(RatingFilter.GROUPS), tv) { RatingFilter.toggle(RatingFilter.GROUPS) }
                    line("  · Your Top 10 (Taste lab)", yn(RatingFilter.TOP), tv) { RatingFilter.toggle(RatingFilter.TOP) }
                    line("  · Every other catalogue row", yn(RatingFilter.ALL), tv) { RatingFilter.toggle(RatingFilter.ALL) }
                    if (RatingFilter.applies(RatingFilter.ALL))
                        line("    there: under it", if (RatingFilter.allMode == "hide") "hidden" else "kept, highest rated first", tv) { RatingFilter.flipAllMode() }
                }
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
        if (result.isNotEmpty()) item { Text(result, fontFamily = Mono, fontSize = T.meta, color = Ink.amber) }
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
    Form(tv, "Your streams (AIOStreams)", "Makes an AIOStreams install (cached only, up to 4K) on ElfHosted's free server, with your debrid services, and adds it to your Stremio account.") {
        if (msg.isNotEmpty()) item { Text(msg, fontFamily = Mono, fontSize = T.meta, color = Ink.amber) }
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
                    p.lines.clear(); p.finished = true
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
    // Modern's streams come with 4K allowed (cached only): Play best picks it only where this TV shows it.
    ModernPlatform.async({ SetupFlow.createStreams(key, keys, pw, replace, fourK = true) }) { r ->
        p.lines.clear(); p.finished = true
        if (r.isSuccess) { Shared.putFlag("aio4k", true); Shared.send(); Setup.changed() }
        Say.it(if (r.isSuccess) "✓ Your streams are made" else "Couldn't create the streams")
        r.onSuccess { removed ->
            p.lines += "Done. Your streams are on your Stremio account: cached only, up to 4K where this TV shows it."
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
        if (loading.isNotEmpty()) item { Text(loading, fontFamily = Mono, fontSize = T.meta, color = Ink.amber) }
        val a = list.firstOrNull { it.stickRows } ?: list.firstOrNull()
        val inst = a?.let { AioRows.install(it) }
        if (inst != null) line("Categories and streaming services", "›", tv) {
            val saved = Setup.savedPassword(inst)
            if (saved != null) open(inst, saved) else askFor = inst
        }
        line("Export or import your setup", "rows, layout and lists, as a file ›", tv) { Pages.open(SetupPage.Transfer) }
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
        item { Text(sel, fontFamily = Mono, fontSize = T.label, color = if (over) Ink.amber else Ink.text) }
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
        item { Text(sel, fontFamily = Mono, fontSize = T.label, color = if (over) Ink.amber else Ink.text) }
        if (msg.isNotEmpty()) item { Text(msg, fontFamily = Mono, fontSize = T.meta, color = Ink.amber) }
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
        p.lines.clear(); p.finished = true
        Say.it(if (r.isSuccess) "✓ Your rows are made" else "Couldn't create the rows")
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
        if (msg.isNotEmpty()) item { Text(msg, fontFamily = Mono, fontSize = T.meta, color = Ink.amber) }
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
        results.forEach { l -> item { Text(l, fontFamily = Mono, fontSize = T.label, color = if (l.startsWith("✗")) Ink.amber else Ink.text) } }
    }
}

@Composable
private fun Progress(p: SetupPage.Progress, tv: Boolean) {
    // The remote rests on OK from the start (nothing else here takes it, so it never falls to the menu).
    val ok = remember { androidx.compose.ui.focus.FocusRequester() }
    androidx.compose.runtime.LaunchedEffect(p.finished) { repeat(6) { androidx.compose.runtime.withFrameNanos { }; if (runCatching { ok.requestFocus() }.isSuccess) return@LaunchedEffect } }
    Form(tv, p.title) {
        p.lines.forEach { l -> item { Text(l, fontFamily = Body, fontSize = T.body, color = Ink.text) } }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 8.dp)) {
                Button(if (p.finished) "OK" else "Carry on in the background", Modifier.focusRequester(ok), primary = p.finished || p.next == null) { leaveSetup() }
                p.next?.let { n -> Button("Try again") { n() } }
            }
        }
    }
}


// ── Export / import ─────────────────────────────────────────────────────

/** The file being imported, and what to take from it (kept while the page is open). */
private object TransferState {
    var read by mutableStateOf<app.stremiolite.SetupFile.Read?>(null)
    var takeRows by mutableStateOf(true)
    var takeLayout by mutableStateOf(true)
    var takeLists by mutableStateOf(true)
    var note by mutableStateOf("")
    var busy by mutableStateOf(false)
}

/** Your lists' records, for the file. */
private fun listRecords(): Triple<String?, Map<String, String?>, String?> {
    val raw = app.stremiolite.AccountLibrary.raw(app.stremiolite.MyLists.ID)
    val titles = app.stremiolite.MyLists.parse(raw).associate { it.id to app.stremiolite.AccountLibrary.raw(it.titlesId) }
    return Triple(raw, titles, app.stremiolite.AccountLibrary.raw(app.stremiolite.MyLists.ORDER_ID))
}

/** Adds the file's lists to yours: into a list of the same name, else as a new list (with its hours). */
private fun importLists(r: app.stremiolite.SetupFile.Read): Int {
    var n = 0
    app.stremiolite.MyLists.parse(r.lists).forEach { l ->
        val mine = MyListsModel.all().firstOrNull { it.name.equals(l.name, ignoreCase = true) }
            ?: MyListsModel.byId(MyListsModel.make(l.name))?.also { MyListsModel.change(app.stremiolite.MyLists.UserList(it.id, it.name, l.from, l.to)) }
            ?: return@forEach
        app.stremiolite.MyLists.titles(r.listTitles[l.id]).forEach { e ->
            if (!MyListsModel.has(mine, e.id)) { MyListsModel.toggle(mine, e.id, e.type, e.name, e.year); n++ }
        }
    }
    return n
}

@Composable
private fun Transfer(tv: Boolean) {
    val ctx = LocalContext.current
    val list = SetupFlow.aioRows(Setup.addons())
    val inst = (list.firstOrNull { it.stickRows } ?: list.firstOrNull())?.let { AioRows.install(it) }
    var askFor by remember { mutableStateOf<String?>(null) }   // "export" or "import"
    var pending by remember { mutableStateOf<String?>(null) }  // the file's text, to save
    val saver = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/json")) { uri ->
        val text = pending
        if (uri == null || text == null) { TransferState.note = "Not saved"; return@rememberLauncherForActivityResult }
        TransferState.note = runCatching { ctx.contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray()) }; "Saved your setup file" }
            .getOrElse { "Couldn't save it: " + (it.message ?: "") }
    }
    val opener = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val r = runCatching { app.stremiolite.SetupFile.read(ctx.contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readText() }) }
        r.onSuccess { TransferState.read = it; TransferState.note = "" }.onFailure { TransferState.note = "Couldn't read it: " + (it.message ?: "") }
    }
    fun clipboard(): android.content.ClipboardManager? = ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager

    /** Builds the file ([pw] opens your AIOMetadata for its rows; null leaves rows out), then [then] gets the text. */
    fun build(pw: String?, then: (String) -> Unit) {
        TransferState.busy = true; TransferState.note = "Gathering your setup…"
        ModernPlatform.async({
            val rows = if (inst != null && pw != null) AioRows.load(inst, pw).catalogs else null
            val (lists, titles, order) = listRecords()
            app.stremiolite.SetupFile.build(rows, app.stremiolite.Layout.json(Shared.layout()), lists, titles, order).toString(1)
        }) { r ->
            TransferState.busy = false
            r.onSuccess { if (inst != null && pw != null) Setup.remember(inst, pw); TransferState.note = ""; then(it) }
                .onFailure { TransferState.note = "Couldn't gather it: " + SetupFlow.errorText(it) }
        }
    }
    fun exportWith(pw: String?, toClipboard: Boolean) = build(pw) { text ->
        if (toClipboard) { clipboard()?.setPrimaryClip(android.content.ClipData.newPlainText("Stremonino setup", text)); TransferState.note = "Copied: paste it into a message or a note" }
        else { pending = text; runCatching { saver.launch("stremonino-setup.json") }.onFailure { TransferState.note = "This device can't save files here: use Copy instead" } }
    }
    var exportTo by remember { mutableStateOf(false) }   // true = clipboard
    fun startExport(clip: Boolean) {
        exportTo = clip
        if (inst == null) { exportWith(null, clip); return }
        val saved = Setup.savedPassword(inst)
        if (saved != null) exportWith(saved, clip) else askFor = "export"
    }

    fun runImport(pw: String?) {
        val r = TransferState.read ?: return
        TransferState.busy = true; TransferState.note = "Importing…"
        ModernPlatform.async({
            val said = ArrayList<String>()
            val fileRows = r.rows
            if (TransferState.takeRows && fileRows != null && inst != null && pw != null) {
                val l = AioRows.load(inst, pw)
                val rows = app.stremiolite.SetupFile.applyRows(l.catalogs, fileRows)
                val n = RowSetup.serverCount(rows)
                if (n > RowSetup.SERVER_LIMIT) throw AioRows.Failed("the file switches on $n rows, over the free server's ${RowSetup.SERVER_LIMIT}: nothing was changed")
                l.config.put("catalogs", rows)
                AioRows.save(l, pw)
                said += "rows: $n on"
            }
            said
        }) { res ->
            res.onSuccess { said ->
                if (TransferState.takeRows && r.rows != null && inst != null && pw != null) Setup.remember(inst, pw)
                if (TransferState.takeLayout && r.layout != null) {
                    Shared.putLayout(app.stremiolite.Layout.parse(r.layout)); Shared.send(); said += "Browse and Index arrangement"
                }
                if (TransferState.takeLists && r.lists != null) said += "lists: ${importLists(r)} titles added"
                TransferState.busy = false
                TransferState.note = "Imported " + said.joinToString(", ") + ". Reloading your rows…"
                HomeModel.reload { TransferState.note = "Imported " + said.joinToString(", ") + "." }
                TransferState.read = null
            }.onFailure { TransferState.busy = false; TransferState.note = "Couldn't import: " + SetupFlow.errorText(it) }
        }
    }
    fun startImport() {
        val r = TransferState.read ?: return
        if (TransferState.takeRows && r.rows != null) {
            if (inst == null) { TransferState.note = "There's no AIOMetadata on this account to put the rows in: make your rows first (Your rows), or untick Rows"; return }
            val saved = Setup.savedPassword(inst)
            if (saved != null) runImport(saved) else askFor = "import"
        } else runImport(null)
    }

    Form(tv, "Export or import your setup", "Your rows (which are on, their names, order and combinations), how Browse and the Index are arranged, and your own lists, as one file. Keys and passwords are never in it.") {
        if (TransferState.note.isNotEmpty()) item { Text(TransferState.note, fontFamily = Mono, fontSize = T.meta, color = Ink.amber) }
        section("Export")
        if (!tv) line("Save as a file", "stremonino-setup.json ›", tv) { if (!TransferState.busy) startExport(false) }
        line("Copy it", "to paste into a message or a note ›", tv) { if (!TransferState.busy) startExport(true) }
        if (inst == null) note("(No AIOMetadata on this account, so the file will have your layout and lists, but no rows.)")
        section("Import")
        if (!tv) line("Open a setup file", "›", tv) { runCatching { opener.launch(arrayOf("application/json", "text/plain", "application/octet-stream", "*/*")) } }
        line("Paste a copied setup", "›", tv) {
            val text = clipboard()?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(ctx)?.toString().orEmpty()
            runCatching { app.stremiolite.SetupFile.read(text) }.onSuccess { TransferState.read = it; TransferState.note = "" }
                .onFailure { TransferState.note = "Nothing to paste: copy a setup first (" + (it.message ?: "") + ")" }
        }
        TransferState.read?.let { r ->
            section("In the file" + if (r.made > 0) " (made " + java.text.SimpleDateFormat("d MMM yyyy", java.util.Locale.UK).format(java.util.Date(r.made)) + ")" else "")
            if (r.rows != null) line((if (TransferState.takeRows) "✓ " else "    ") + "Rows", "${r.rowCount} on · replaces which of yours are on", tv) { TransferState.takeRows = !TransferState.takeRows }
            if (r.layout != null) line((if (TransferState.takeLayout) "✓ " else "    ") + "Browse and Index arrangement", "replaces yours", tv) { TransferState.takeLayout = !TransferState.takeLayout }
            if (r.lists != null && r.listCount > 0) line((if (TransferState.takeLists) "✓ " else "    ") + "Lists", "${r.listCount} · added to yours (same name: merged)", tv) { TransferState.takeLists = !TransferState.takeLists }
            item { Button(if (TransferState.busy) "Importing…" else "Import", Modifier.fillMaxWidth(), primary = true) { if (!TransferState.busy) startImport() } }
            note("Rows go into your own AIOMetadata (your keys stay). Rows the file doesn't have are switched off; ones it has that yours lacks are added.")
        }
    }
    askFor?.let { what ->
        AskText("AIOMetadata password", "The one you chose when your rows were made. This device remembers it.", secret = true) { pw ->
            askFor = null
            if (pw.isNullOrEmpty()) return@AskText
            if (what == "export") exportWith(pw, exportTo) else runImport(pw)
        }
    }
}

// ── You › Streams: the three parts that find streams, as cards ──────────

/** Adds Torrentio (with your debrid keys) to the account, or updates it with them. */
private fun addFailsafe(keys: List<Pair<String, String>>, had: Boolean) {
    val link = SetupFlow.failsafeLink(keys); val key = Account.authKey
    when {
        link == null -> Say.it("Add a debrid key first")
        key == null -> Say.it("Sign in first")
        else -> {
            Say.it(if (had) "Updating Torrentio with your keys…" else "Adding Torrentio…")
            ModernPlatform.async({ Stremio.installAddon(key, link) }) { r ->
                Say.it(if (r.isFailure) "Couldn't add it: " + Http.describe(r.exceptionOrNull()!!) else "✓ Torrentio added: used only when AIOStreams gives nothing")
                Setup.refresh()
            }
        }
    }
}

/**
 * You › Streams: Debrid keys, then AIOStreams (the main streams, cached only), then Torrentio (the
 * fail-safe), in the order they work; each says whether it's set up, and OK opens it. AIOStreams made
 * for the old stick stops at 1080p: Allow 4K lifts that (still cached only), and Play best picks 4K
 * only on a TV that shows it.
 */
@Composable
fun StreamCards(tv: Boolean) {
    @Suppress("UNUSED_VARIABLE") val v = Setup.version
    val addons = Setup.addons()
    val keys = Setup.debrid()
    val aio = SetupFlow.currentStreams(addons.filter { StreamSetup.isAioStreams(it) })
    val torrentio = addons.firstOrNull { Failsafe.isTorrentio(it) }
    val fourK = Shared.flag("aio4k")
    var ask by remember { mutableStateOf(false) }
    fun allow(pw: String) {
        val link = aio?.transportUrl ?: return
        Say.it("Allowing 4K in your AIOStreams…")
        ModernPlatform.async({ StreamSetup.allow4k(link, pw) }) { r ->
            r.onSuccess { SetupFlow.offer(pw); Shared.putFlag("aio4k", true); Shared.send(); Setup.changed(); Say.it("✓ Up to 4K, cached only: Play best picks it where this TV shows it") }
                .onFailure { e -> Say.it("Couldn't: " + SetupFlow.errorText(e)) }
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        StreamCard(1, "Debrid keys",
            if (keys.isEmpty()) "None yet: TorBox, Real-Debrid and others" else StreamSetup.names(keys).joinToString(", then "),
            if (keys.isEmpty()) "set up" else "✓ ${keys.size} key" + (if (keys.size == 1) "" else "s"), keys.isNotEmpty(), tv) { Pages.open(SetupPage.Keys) }
        StreamCard(2, "Main · AIOStreams",
            when { aio == null -> "Made for you from your debrid keys"; fourK -> "Cached only · up to 4K"; else -> "Cached only · up to 1080p (the old stick's setup)" },
            when { aio == null -> "set up"; fourK -> "✓ up to 4K"; else -> "up to 1080p" }, aio != null && fourK, tv,
            action = if (aio != null && !fourK) "Allow 4K · cached only" else null,
            onAction = { val pw = SetupFlow.password; if (pw != null) allow(pw) else ask = true }) { Pages.open(SetupPage.Streams) }
        StreamCard(3, "Fail-safe · Torrentio", "Used only when AIOStreams finds nothing that plays",
            if (torrentio != null) "✓ added" else "add", torrentio != null, tv) {
            if (keys.isEmpty()) Pages.open(SetupPage.Keys) else addFailsafe(keys, torrentio != null)
        }
    }
    if (ask) AskText("AIOStreams password", "The one you chose when your streams were made.", secret = true, tv = tv) { pw ->
        ask = false
        if (!pw.isNullOrEmpty()) allow(pw)
    }
}

/** One of You › Streams' cards: its step, name and line, whether it's set up, and an action under it. */
@Composable
private fun StreamCard(step: Int, title: String, line: String, status: String, ok: Boolean, tv: Boolean,
                       action: String? = null, onAction: () -> Unit = {}, click: () -> Unit) {
    val ring = rememberFocus()
    val shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp)
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            Modifier.fillMaxWidth().focusLook(ring, shape, rest = Ink.line).clip(shape)
                .background(if (ring.on) Ink.tileLit else Ink.ground).clickable(onClick = click).padding(horizontal = 18.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            androidx.compose.foundation.layout.Box(
                Modifier.size(34.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(50))
                    .background(if (ok) Ink.amberTint else Ink.ground).border(1.dp, if (ok) Ink.amber else Ink.line, androidx.compose.foundation.shape.RoundedCornerShape(50)),
                contentAlignment = Alignment.Center,
            ) { Text("$step", fontFamily = Mono, fontSize = T.meta, color = if (ok) Ink.amber else Ink.dim) }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(title, fontFamily = Body, fontWeight = FontWeight.SemiBold, fontSize = T.body, color = Ink.text)
                Text(line, fontFamily = Body, fontSize = T.meta, color = Ink.dim, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            }
            Text(status, fontFamily = Body, fontWeight = FontWeight.Medium, fontSize = T.meta, color = if (ok) Ink.green else Ink.amber, maxLines = 1)
            Glyph(androidx.compose.material.icons.Icons.AutoMirrored.Outlined.KeyboardArrowRight, Ink.dim, IconSize.inline)
        }
        if (action != null) Row(Modifier.padding(start = 68.dp)) { Button(action, primary = true) { onAction() } }
    }
}

// ── You › Catalogue: where the rows come from, and what you see ─────────

/**
 * You › Catalogue: AIOMetadata (where the rows come from: import or update it, start from
 * Stremonino's catalogue, or tailor it on its site); then the Index (every row) and Browse (your
 * picks from it), each opening its editor on the screen itself.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun CatalogueCards(tv: Boolean) {
    @Suppress("UNUSED_VARIABLE") val v = Setup.version
    @Suppress("UNUSED_VARIABLE") val av = ArrangeModel.version
    val addons = Setup.addons()
    val installs = SetupFlow.aioRows(addons)
    val tree = HomeModel.tree
    val shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp)
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(
            Modifier.fillMaxWidth().clip(shape).background(Ink.ground).border(1.dp, Ink.line, shape).padding(horizontal = 18.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text("AIOMetadata", fontFamily = Body, fontWeight = FontWeight.SemiBold, fontSize = T.body, color = Ink.text)
                    Text(if (installs.isEmpty()) "Where your rows come from: not set up yet" else "Your setup · ${tree?.count ?: 0} rows",
                        fontFamily = Body, fontSize = T.meta, color = Ink.dim, maxLines = 1)
                }
                Text(if (installs.isEmpty()) "set up" else "✓ imported", fontFamily = Body, fontWeight = FontWeight.Medium, fontSize = T.meta,
                    color = if (installs.isEmpty()) Ink.amber else Ink.green)
            }
            androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(if (installs.isEmpty()) "Import mine" else "Import or update", primary = installs.isEmpty()) { HomeModel.loadOnce(); Pages.open(SetupPage.Rows) }
                Button("Start from Stremonino's catalogue", kind = Kind.Quiet) { Pages.open(SetupPage.Checklist(RowSetup.defaults(), null, null)) }
                Button("Tailor on AIOMetadata's site ›", kind = Kind.Quiet) { HomeModel.loadOnce(); Pages.open(SetupPage.Tailor) }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            CatalogueTile(androidx.compose.material.icons.Icons.Outlined.Folder, "Index",
                "Every row, in ${tree?.folders?.size ?: 0} folders · ${tree?.count ?: 0} rows", "Arrange the Index ›", Modifier.weight(1f)) {
                HomeModel.loadOnce(); ArrangeModel.start(); Pages.open(ArrangeEditPage(false))
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Glyph(androidx.compose.material.icons.Icons.AutoMirrored.Outlined.ArrowForward, Ink.amber, IconSize.inline)
                Text("picks", fontFamily = Mono, fontSize = T.small, color = Ink.dim)
            }
            CatalogueTile(androidx.compose.material.icons.Icons.Outlined.GridView, "Browse",
                "Your picks from the Index · ${HomeModel.rows.size} rows", "Arrange Browse ›", Modifier.weight(1f)) {
                HomeModel.loadOnce(); ArrangeModel.start(); Pages.open(ArrangeEditPage(true))
            }
        }
    }
}

@Composable
private fun CatalogueTile(icon: androidx.compose.ui.graphics.vector.ImageVector, name: String, line: String, action: String, modifier: Modifier, click: () -> Unit) {
    val shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp)
    Column(
        modifier.clip(shape).background(Ink.ground).border(1.dp, Ink.line, shape).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Glyph(icon, Ink.amber, IconSize.big)
        Text(name, fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.title, color = Ink.text)
        Text(line, fontFamily = Body, fontSize = T.meta, color = Ink.dim, maxLines = 2, minLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        Row(Modifier.padding(top = 4.dp)) { Button(action) { click() } }
    }
}
