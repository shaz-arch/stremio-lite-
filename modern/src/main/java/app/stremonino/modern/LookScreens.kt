package app.stremonino.modern

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.stremiolite.Addon
import app.stremiolite.Best
import app.stremiolite.Health
import app.stremiolite.Http
import app.stremiolite.Ratings
import app.stremiolite.SpeedTest
import kotlinx.coroutines.delay

/** You › Look: the theme (this device), the clock and ratings (shared with Classic). */
object Look {
    private var prefs: SharedPreferences? = null
    const val SYSTEM = 0
    const val DARK = 1
    const val LIGHT = 2

    var mode by mutableIntStateOf(SYSTEM)
        private set
    var clockVersion by mutableIntStateOf(0)
        private set

    fun init(c: Context) {
        prefs = c.getSharedPreferences("look", Context.MODE_PRIVATE)
        refresh()
    }

    /** The theme as the account has it (or this device, with Look kept to it). */
    fun refresh() { mode = Shared.int("modernTheme", prefs?.getInt("mode", SYSTEM) ?: SYSTEM).coerceIn(0, 2); clockVersion++ }

    fun nextMode() {
        mode = (mode + 1) % 3
        prefs?.edit()?.putInt("mode", mode)?.apply()
        Shared.putInt("modernTheme", mode)
        if (!Shared.flag("lookLocal")) Shared.send()
    }
    fun modeLabel() = when (mode) { DARK -> "Dark"; LIGHT -> "Light"; else -> "Follow system" }

    /** Classic's clock choices, in the same order (the setting is shared with Classic). */
    val clocks = listOf(
        "Day/month, 24 h" to "dd/MM HH:mm",
        "Weekday, day/month, 24 h" to "EEE dd/MM HH:mm",
        "Time only, 24 h" to "HH:mm",
        "Day/month, 12 h" to "dd/MM h:mm a",
        "Off" to "",
        "Day/month, 24 h, seconds" to "dd/MM HH:mm:ss",
        "Weekday, day/month, 24 h, seconds" to "EEE dd/MM HH:mm:ss",
        "Time only, 24 h, seconds" to "HH:mm:ss",
        "Day/month, 12 h, seconds" to "dd/MM h:mm:ss a",
    )

    fun clock(): Pair<String, String> = clocks.getOrElse(Shared.int("clock", 0)) { clocks[0] }
    fun nextClock() { Shared.putInt("clock", (Shared.int("clock", 0) + 1) % clocks.size); if (!Shared.flag("lookLocal")) Shared.send(); clockVersion++ }
}

/** The clock (Classic's choice), ticking; nothing when it's off. */
@Composable
fun ClockText(tv: Boolean, short: Boolean = false) {
    @Suppress("UNUSED_VARIABLE") val v = Look.clockVersion
    val chosen = Look.clock().second
    // Short (the TV menu shut): just the time.
    val pattern = if (short && chosen.isNotEmpty()) "HH:mm" else chosen
    if (pattern.isEmpty()) return
    val fmt = remember(pattern) { java.text.SimpleDateFormat(pattern, java.util.Locale.UK) }
    var now by remember { mutableStateOf(fmt.format(java.util.Date())) }
    LaunchedEffect(pattern) {
        while (true) { now = fmt.format(java.util.Date()); delay(if ("ss" in pattern) 1_000 else 10_000) }
    }
    Text(now, fontFamily = Mono, fontSize = T.label, color = Ink.dim, maxLines = 1, softWrap = false,
        modifier = Modifier.wrapContentWidth(Alignment.Start, unbounded = true))
}

private fun pad(tv: Boolean) = Space.side(tv)

@Composable
private fun PageList(tv: Boolean, page: Page, title: String, content: LazyListScope.() -> Unit) = LazyColumn(
    Modifier.fillMaxSize().then(if (tv) Modifier else Modifier.statusBarsPadding()),
    state = page.list,
    contentPadding = PaddingValues(horizontal = pad(tv), vertical = Space.top(tv)),
    verticalArrangement = Arrangement.spacedBy(6.dp),
) {
    item { ScreenTop(title, tv, back = { Pages.back() }) }
    content()
}

private fun LazyListScope.say(text: String, amber: Boolean = false) = item {
    Text(text, fontFamily = Body, fontSize = T.label, color = if (amber) Ink.amber else Ink.dim, modifier = Modifier.widthIn(max = 560.dp))
}

private fun LazyListScope.part(text: String) = item {
    Text(text, fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.body, color = Ink.dim, modifier = Modifier.padding(top = 12.dp))
}

// ── Ratings ───────────────────────────────────────────────────────────

/** You › Catalogue › Ratings on titles, and Choose ratings in a title's Score panel: which scores, in what order, vote counts, percentages (shared with Classic). */
object RatingsPage : Page()

@Composable
fun RatingsScreen(tv: Boolean) {
    var ver by remember { mutableIntStateOf(0) }
    val order = Ratings.Config.orderOf(Shared.text("ratingsOrder").ifEmpty { null })
    fun name(k: String) = Ratings.SOURCES.firstOrNull { it.first == k }?.second ?: k
    fun setOrder(o: List<String>) { Shared.putText("ratingsOrder", o.joinToString(",")); Shared.send(); ver++ }
    fun flip(k: String) { Shared.putFlag(k, !Shared.flag(k)); Shared.send(); ver++ }
    PageList(tv, RatingsPage, "Ratings") {
        @Suppress("UNUSED_VARIABLE") val v = ver
        item { ListLine("Vote counts", if (Shared.flag("ratingsVotes")) "on" else "off", tv) { flip("ratingsVotes") } }
        item { ListLine("Show as percentages", if (Shared.flag("ratingsPercent")) "on" else "off", tv) { flip("ratingsPercent") } }
        part("Shown, in this order")
        itemsIndexed(order, key = { _, k -> "o:$k" }) { i, k ->
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("${i + 1}. ${name(k)}", fontFamily = Body, fontSize = T.body, color = Ink.text)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (i > 0) Button("Up") { setOrder(order.toMutableList().also { java.util.Collections.swap(it, i, i - 1) }) }
                    if (i < order.size - 1) Button("Down") { setOrder(order.toMutableList().also { java.util.Collections.swap(it, i, i + 1) }) }
                    Button("Hide") { setOrder(order - k) }
                }
            }
        }
        val hidden = Ratings.SOURCES.map { it.first }.filter { it !in order }
        if (hidden.isNotEmpty()) {
            part("Not shown")
            hidden.forEach { k -> item(key = "h:$k") { ListLine(name(k), "add", tv) { setOrder(order + k) } } }
        }
        say("The same scores and order show in Classic. Some need an MDBList key (You › Checks › Other keys).")
    }
}

// ── Your add-ons ──────────────────────────────────────────────────────

/** You › Your setup › Your add-ons: each one, its version, whether it connects, and what it gives. */
class AddonsPage : Page() {
    val checks = mutableStateMapOf<String, String>()
    var open by mutableStateOf<String?>(null)
    var round by mutableIntStateOf(0)
    var asking by mutableStateOf(false)
    var note by mutableStateOf("")
}

@Composable
fun AddonsScreen(p: AddonsPage, tv: Boolean) {
    val list = HomeModel.addons
    LaunchedEffect(list.size, p.round) {
        HomeModel.loadOnce()
        list.filter { it.transportUrl !in p.checks }.forEach { a ->
            if (a.isLocal) { p.checks[a.transportUrl] = "built in"; return@forEach }
            val t = System.currentTimeMillis()
            ModernPlatform.async({ Http.get(a.transportUrl, timeoutMs = 10_000) }) { r ->
                val ms = System.currentTimeMillis() - t
                p.checks[a.transportUrl] = r.fold({ if (ms > 4_000) "slow: $ms ms" else "OK  $ms ms" }, { "FAILED: " + Http.describe(it) })
            }
        }
    }
    PageList(tv, p, "Your add-ons") {
        if (list.isEmpty()) say(HomeModel.status.ifEmpty { "Your add-ons are loading…" })
        val done = list.count { it.transportUrl in p.checks }
        val failed = list.count { p.checks[it.transportUrl]?.startsWith("FAILED") == true }
        if (list.isNotEmpty()) say(if (done < list.size) "Checking ${list.size} add-ons… $done done"
            else "${list.size} add-ons: ${list.size - failed} connect" + if (failed > 0) ", $failed FAILED" else "", amber = failed > 0)
        list.forEach { a ->
            item(key = "a:" + a.transportUrl) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    ListLine(app.stremiolite.AddonNames.shown(a.name), "v${a.version}  " + (p.checks[a.transportUrl] ?: "checking…") + " ›", tv) {
                        Pages.open(AddonPage(a, p))
                    }
                }
            }
        }
        part("More")
        item { ListLine("Check connections again", "", tv) { p.checks.clear(); p.round++ } }
        item { ListLine("Find add-ons", "community lists ›", tv) { Pages.open(FindAddonsPage()) } }
        item { ListLine("Install or replace an add-on by link", "›", tv) { p.asking = true } }
        if (p.note.isNotEmpty()) say(p.note, amber = true)
        say("Removing an add-on is done on stremio.com or in Stremio. Set up Stremonino adds AIOStreams and AIOMetadata.")
    }
    if (p.asking) AskText("Add-on link", "Paste the add-on's install link (…/manifest.json). If you already have this add-on, it's replaced.") { link ->
        p.asking = false
        if (!link.isNullOrBlank()) AddonInstall.install(link) { p.note = it; p.checks.clear(); p.round++ }
    }
}

/** Installs an add-on on your account by its link, then reloads your rows and add-ons. */
object AddonInstall {
    fun install(link: String, done: (String) -> Unit) {
        val key = Account.authKey ?: return done("Sign in first")
        done("Installing…")
        ModernPlatform.async({ app.stremiolite.Stremio.installAddon(key, link.trim()) }) { r ->
            r.onSuccess { name -> done("Installed: $name. Your rows and add-ons are reloading."); HomeModel.reload() }
                .onFailure { e -> done("Couldn't install: " + if (e is app.stremiolite.Stremio.ApiError) e.message else Http.describe(e)) }
        }
    }
}

/** One add-on, as Classic's: what it is and gives, its rows, and editing, keeping or removing it. */
class AddonPage(val a: Addon, val from: AddonsPage) : Page() {
    var qr by mutableStateOf("")
    var removing by mutableStateOf(false)
    var note by mutableStateOf("")
}

@Composable
fun AddonScreen(p: AddonPage, tv: Boolean) {
    val a = p.a
    val ctx = androidx.compose.ui.platform.LocalContext.current
    fun open(url: String) {
        if (tv) { p.qr = url; return }
        runCatching { ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url))) }.onFailure { p.qr = url }
    }
    fun copy(text: String, what: String) {
        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
        cm?.setPrimaryClip(android.content.ClipData.newPlainText(what, text)); p.note = "$what copied"
    }
    val configure = a.transportUrl.removeSuffix("/manifest.json").trimEnd('/') + "/configure"
    PageList(tv, p, app.stremiolite.AddonNames.shown(a.name)) {
        val searchOnly = a.catalogs.count { it.required.isNotEmpty() }
        listOf(
            "Version" to a.version, "Server" to a.host,
            "Connection" to (p.from.checks[a.transportUrl] ?: "not checked yet"),
            "Types" to a.types.joinToString(", ").ifEmpty { "-" },
            "Provides" to a.resources.joinToString(", ").ifEmpty { "-" },
            "Catalogue rows" to "${a.catalogs.size}" + if (searchOnly > 0) " ($searchOnly only for search)" else "",
        ).forEach { (k, v) -> item(key = "i:$k") { ListLine(k, v, tv) {} } }
        if (!a.isLocal) {
            part("This add-on")
            item(key = "edit") { ListLine("Edit its settings", if (tv) "QR code ›" else "opens its page ›", tv) { open(configure) } }
            item(key = "link") {
                ListLine(if (tv) "Show its install link" else "Copy its install link", "to keep a copy", tv) { if (tv) p.qr = a.transportUrl else copy(a.transportUrl, "Install link") }
            }
            if (!tv) item(key = "cfg") { ListLine("Copy its settings page link", "", tv) { copy(configure, "Settings page link") } }
            if (p.qr.isNotEmpty()) item(key = "qr") { LinkQr(p.qr) }
            item(key = "rm") {
                ListLine(if (p.removing) "Yes, remove it from this Stremio account" else "Remove from this account", if (p.removing) "press again" else "", tv) {
                    if (!p.removing) { p.removing = true; return@ListLine }
                    val key = Account.authKey ?: return@ListLine
                    p.note = "Removing…"
                    ModernPlatform.async({ app.stremiolite.Stremio.removeAddon(key, a.transportUrl) }) { r ->
                        r.onSuccess { p.note = "Removed ${app.stremiolite.AddonNames.shown(a.name)}"; HomeModel.reload(); Pages.back() }
                            .onFailure { p.note = "Couldn't remove: " + Http.describe(it) }
                    }
                }
            }
            if (p.note.isNotEmpty()) say(p.note, amber = true)
        }
        if (a.catalogs.isNotEmpty()) {
            part("Catalogue rows")
            a.catalogs.forEachIndexed { i, c ->
                item(key = "c:$i") { ListLine(c.name, app.stremiolite.MetaParse.typeLabel(c.type) + if (c.required.isNotEmpty()) " · search only" else "", tv) {} }
            }
        }
    }
}

private fun about(a: Addon): String {
    val gives = listOfNotNull(
        a.catalogs.size.takeIf { it > 0 }?.let { "$it rows" },
        "streams".takeIf { a.resources.contains("stream") },
        "subtitles".takeIf { a.resources.contains("subtitles") },
        "details".takeIf { a.resources.contains("meta") },
    )
    return "Gives: " + (if (gives.isEmpty()) "nothing Stremonino uses" else gives.joinToString(", ")) +
        "\nFor: " + a.types.joinToString(", ").ifEmpty { "—" } +
        "\n" + a.transportUrl.substringBefore("/manifest.json").let { u -> u.substringBefore("://") + "://" + u.substringAfter("://").substringBefore('/') + "/…" }
}

// ── Stream speed ──────────────────────────────────────────────────────

/** This device's stream speed tests (as Classic's): Play best keeps to what the connection keeps up with. */
object Speed {
    private var prefs: SharedPreferences? = null
    var version by mutableIntStateOf(0)
        private set
    private var running = false

    fun init(c: Context) { prefs = c.getSharedPreferences("speed", Context.MODE_PRIVATE); apply() }

    fun history() = SpeedTest.parse(prefs?.getString("tests", null))
    private fun apply() { Best.linkMbps = SpeedTest.usable(SpeedTest.typical(history())) }

    fun record(mbps: Double) {
        prefs?.edit()?.putString("tests", SpeedTest.write(SpeedTest.added(history(), SpeedTest.Result(System.currentTimeMillis(), mbps))))?.apply()
        apply(); version++
    }

    /** "18 Mbps usually (last 01/12 14:20)". */
    fun summary(): String {
        val h = history()
        val t = SpeedTest.typical(h) ?: return "not measured"
        val last = java.text.SimpleDateFormat("dd/MM HH:mm", java.util.Locale.UK).format(java.util.Date(h.last().at))
        return "%.0f Mbps usually (last %s)".format(java.util.Locale.UK, t, last)
    }

    /** A few seconds' test when the last is over 6 hours old; never while something plays. */
    fun maybe() {
        if (running || Playback.playing() || !SpeedTest.due(history())) return
        val addons = HomeModel.addons.takeIf { it.isNotEmpty() } ?: return
        running = true
        ModernPlatform.async({ SpeedTest.testUrl(addons)?.let { SpeedTest.measure(it) } }) { r ->
            running = false
            r.getOrNull()?.let { record(it) }
        }
    }
}

object SpeedPage : Page()

@Composable
fun SpeedScreen(tv: Boolean) {
    var testing by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<Health.Outcome?>(null) }
    val fmt = remember { java.text.SimpleDateFormat("dd/MM HH:mm", java.util.Locale.UK) }
    PageList(tv, SpeedPage, "Stream speed") {
        @Suppress("UNUSED_VARIABLE") val v = Speed.version
        val h = Speed.history()
        val usual = SpeedTest.typical(h)
        say(if (usual == null) "Not measured yet." else SpeedTest.advice(usual))
        item {
            Button(if (testing) "Testing… (a few seconds)" else "Test now", primary = !testing) {
                if (testing) return@Button
                val addons = HomeModel.addons.filter { !it.isLocal && it.supports("stream", "movie", Health.TEST_ID) }
                if (addons.isEmpty()) { result = Health.Outcome(false, "no stream add-on to test with"); return@Button }
                testing = true; result = null
                val check = Health.speedCheck(addons, { Http.describe(it) }) { mbps -> ModernPlatform.async({ }) { Speed.record(mbps) } }
                ModernPlatform.async({ check.run() }) { r -> testing = false; result = r.getOrNull() }
            }
        }
        result?.let { r ->
            say((if (r.ok) "✓ " else "✗ ") + r.text, amber = !r.ok)
            if (!r.ok && r.help.isNotEmpty()) say(r.help)
        }
        if (h.isNotEmpty()) {
            part("Recent tests")
            h.reversed().forEach { t -> item { ListLine(fmt.format(java.util.Date(t.at)), "%.0f Mbps".format(java.util.Locale.UK, t.mbps), tv) {} } }
        }
        say("Tested with a stream for ${Health.TEST_NAME} through your stream add-on, so it's the speed your films actually come at. Play best keeps to what this connection keeps up with.")
    }
}

// ── A link for another device ─────────────────────────────────────────

/** A link as a QR code to scan with a phone, with the address underneath (for a TV). */
@Composable
fun LinkQr(url: String) {
    val bmp = remember(url) {
        runCatching {
            val size = 360
            val m = com.google.zxing.qrcode.QRCodeWriter().encode(url, com.google.zxing.BarcodeFormat.QR_CODE, size, size,
                mapOf(com.google.zxing.EncodeHintType.MARGIN to 2))
            val px = IntArray(size * size) { i -> if (m[i % size, i / size]) android.graphics.Color.BLACK else android.graphics.Color.WHITE }
            android.graphics.Bitmap.createBitmap(px, size, size, android.graphics.Bitmap.Config.RGB_565)
        }.getOrNull()
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        bmp?.let { Image(it.asImageBitmap(), "QR code for $url", Modifier.size(180.dp)) }
        Text(url, fontFamily = Mono, fontSize = T.body, color = Ink.amber)
        Text("Scan it with your phone, or type the address on your phone or computer.", fontFamily = Body, fontSize = T.meta, color = Ink.dim)
    }
}
