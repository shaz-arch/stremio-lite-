package app.stremonino.modern

import androidx.compose.material.icons.outlined.Refresh
import android.content.Context
import android.content.SharedPreferences
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.stremiolite.Health
import app.stremiolite.Http
import app.stremiolite.Languages
import app.stremiolite.Sleep
import app.stremiolite.SetupFlow
import app.stremiolite.WhatsNew

private fun LazyListScope.head(text: String) = item(key = "h:$text") {
    Text(text, fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.body, color = Ink.dim, modifier = Modifier.padding(top = 14.dp))
}

private fun LazyListScope.note(text: String) = item {
    Text(text, fontFamily = Body, fontSize = T.label, color = Ink.dim, modifier = Modifier.widthIn(max = 560.dp))
}

private fun LazyListScope.line(label: String, value: String, tv: Boolean, click: () -> Unit) = item(key = "l:$label") { ListLine(label, value, tv, click) }

/** A setting that's on or off: a switch on the right. */
private fun LazyListScope.toggle(label: String, on: Boolean, tv: Boolean, click: () -> Unit) = item(key = "l:$label") { SettingLine(label, tv, click) { Switch(on) } }

/** A setting with a few values that OK steps through: the value on the right in amber, with ‹ ›. */
private fun LazyListScope.choice(label: String, value: String, tv: Boolean, click: () -> Unit) = item(key = "l:$label") {
    SettingLine(label, tv, click) { Text("‹ $value ›", fontFamily = Body, fontWeight = FontWeight.Medium, fontSize = T.meta, color = Ink.amber, maxLines = 1) }
}

/** A line of You: its name on the left, what it is now on the right (a switch, a value, or › for a page). */
@Composable
private fun SettingLine(label: String, tv: Boolean, click: () -> Unit, end: @Composable () -> Unit) {
    val ring = rememberFocus()
    val shape = androidx.compose.foundation.shape.RoundedCornerShape(10.dp)
    androidx.compose.foundation.layout.Row(
        Modifier.fillMaxWidth().heightIn(min = if (tv) 50.dp else 46.dp).focusLook(ring, shape).clip(shape)
            .background(if (ring.on) Ink.raised else androidx.compose.ui.graphics.Color.Transparent)
            .clickable(onClick = click).padding(horizontal = 16.dp),
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(label, fontFamily = Body, fontSize = T.body, color = Ink.text, maxLines = 2,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        end()
    }
}

/** An on/off switch drawn in the app's colours. */
@Composable
private fun Switch(on: Boolean) {
    val shape = androidx.compose.foundation.shape.RoundedCornerShape(50)
    androidx.compose.foundation.layout.Box(
        Modifier.size(44.dp, 24.dp).clip(shape).background(if (on) Ink.amber else Ink.line).padding(3.dp),
        contentAlignment = if (on) androidx.compose.ui.Alignment.CenterEnd else androidx.compose.ui.Alignment.CenterStart,
    ) {
        androidx.compose.foundation.layout.Box(Modifier.size(18.dp, 18.dp).clip(shape).background(if (on) Ink.onAmber else Ink.dim))
    }
}

private fun pad(tv: Boolean) = Space.side(tv)

@Composable
internal fun YouList(tv: Boolean, state: androidx.compose.foundation.lazy.LazyListState, content: LazyListScope.() -> Unit) = LazyColumn(
    Modifier.fillMaxSize().then(if (tv) Modifier else Modifier.statusBarsPadding()),
    state = state,
    contentPadding = PaddingValues(horizontal = pad(tv), vertical = Space.top(tv)),
    verticalArrangement = Arrangement.spacedBy(6.dp),
    content = content,
)

private val youScroll = androidx.compose.foundation.lazy.LazyListState()

/**
 * You: settings in sections, as Classic's Settings. Profiles; Playing; Lists; Your setup; Checks;
 * About. Kept short: each line shows its value, and opens a page where there's more to it.
 */
@Composable
fun SettingsScreen(tv: Boolean, onSignOut: () -> Unit) {
    var ver by remember { mutableIntStateOf(0) }
    var unlocked by remember { mutableStateOf(false) }
    var confirmOut by remember { mutableStateOf(false) }
    var reloadNote by remember { mutableStateOf("") }
    val c = LocalContext.current
    var bg by remember { mutableStateOf("") }
    // Read here, so each line redraws when its value changes.
    @Suppress("UNUSED_VARIABLE") val kv = Kids.version
    @Suppress("UNUSED_VARIABLE") val sv = SleepArm.version
    @Suppress("UNUSED_VARIABLE") val wv = StreamWatch.version
    @Suppress("UNUSED_VARIABLE") val v = ver
    @Suppress("UNUSED_VARIABLE") val lv = Look.mode
    @Suppress("UNUSED_VARIABLE") val cv = Look.clockVersion
    @Suppress("UNUSED_VARIABLE") val spv = Speed.version
    val who = (Profiles.current()?.name ?: "You") + "  ·  " + Account.email.ifEmpty { "signed in" }
    // A locked (kids) profile: settings, profiles and signing out are behind the parent PIN.
    if (Kids.locked() && !unlocked) {
        YouList(tv, youScroll) {
            item(key = "head") { ScreenTop("You", tv, line = who) }
            note("This profile is locked." + (Kids.timeSummary()?.let { " $it." } ?: ""))
            item { Button("Parent: unlock settings", primary = true) { Pin.ask("Parent PIN") { unlocked = true } } }
            line("Version", BuildConfig.VERSION_NAME, tv) {}
        }
        return
    }
    val me = Profiles.current()
    val sections = listOf(
        sec("Profiles") {
            // On a TV the profiles sit right in the panel; a phone opens their page.
            if (tv) item(key = "profiles") { ProfilesSection(tv) }
            else line("Switch, add, Stremio profiles", "${Profiles.all().size} ›", tv) { Pages.open(ProfilesPage) }
        },
        sec("Watching") {
            line("Player", Playback.playerName() + " ›", tv) { Pages.open(PlayerPage) }
            val langs = Languages.all
            val li = Shared.int("subLang", 1).coerceIn(0, langs.size - 1)
            choice("Subtitle language", langs[li].name, tv) {
                Shared.putInt("subLang", (li + 1) % langs.size); Shared.send(); ver++
            }
            toggle("Autoplay next episode", PlaySettings.autoplay, tv) { PlaySettings.toggleAutoplay() }
            toggle("Skip intros and recaps", PlaySettings.skipIntros, tv) { PlaySettings.toggleSkipIntros() }
            choice("Look for streams when a title opens", PlaySettings.titleLookNames[PlaySettings.titleLook], tv) { PlaySettings.nextTitleLook() }
            toggle("Follow shows I start watching", Shared.flag("autoFollow"), tv) {
                Shared.putFlag("autoFollow", !Shared.flag("autoFollow")); Shared.send(); ver++
            }
            line("Sleep timer", (if (Sleep.on) Sleep.summary() else "off") + " ›", tv) { Pages.open(SleepPage) }
            if (!tv) line("Downloads", "quality, Wi-Fi, delete once watched ›", tv) { Pages.open(DownloadPage.Settings) }
        },
        sec("Rows") {
            line("Arrange your rows", "move, hide, file into folders ›", tv) { HomeModel.loadOnce(); ArrangeModel.start(); Pages.open(ArrangePage.Top) }
            line("Your rows", "AIOMetadata ›", tv) { HomeModel.loadOnce(); Pages.open(SetupPage.Rows) }
            toggle("Show watched films in lists", !Shared.flag("hideWatched"), tv) {
                Shared.putFlag("hideWatched", !Shared.flag("hideWatched")); Shared.send(); ver++
            }
            line("Reload my rows and add-ons", "${HomeModel.rows.size} on Browse" + (HomeModel.tree?.count?.let { " · $it in the Index" } ?: "") + " ›", tv) {
                reloadNote = "Reloading your rows and add-ons…"
                HomeModel.reload { reloadNote = if (HomeModel.status.startsWith("Couldn't")) HomeModel.status
                    else "Reloaded: ${HomeModel.rows.size} rows from ${HomeModel.addons.size} add-ons ✓" }
                StreamWatch.check(force = true)
            }
            if (reloadNote.isNotEmpty()) note(reloadNote)
        },
        sec("Streams") {
            line("Your streams", "AIOStreams ›", tv) { HomeModel.loadOnce(); Pages.open(SetupPage.Streams) }
            line("Your add-ons", "${HomeModel.addons.size} · versions, connecting ›", tv) { HomeModel.loadOnce(); Pages.open(AddonsPage()) }
            line("Streams", StreamWatch.line() + " ›", tv) { Pages.open(HealthPage()) }
            line("Is everything working?", "check it all ›", tv) { Pages.open(HealthPage()) }
            line("Stream speed", Speed.summary() + " ›", tv) { HomeModel.loadOnce(); Pages.open(SpeedPage) }
        },
        sec("Look") {
            choice("Theme", Look.modeLabel(), tv) { Look.nextMode() }
            choice("Clock", Look.clock().first, tv) { Look.nextClock() }
            choice("Theme and clock", if (Shared.flag("lookLocal")) "this device only" else "the same on all your devices", tv) {
                Shared.putFlag("lookLocal", !Shared.flag("lookLocal")); if (!Shared.flag("lookLocal")) Shared.send(); ver++
            }
            line("Ratings", "which scores, in what order ›", tv) { Pages.open(RatingsPage) }
        },
        sec("Kids lock") {
            if (me != null) line("Kids lock for ${me.name}", (if (Kids.state().isLocked(me.id)) "on" else "off") + " ›", tv) { Pages.open(KidsPage(me.id, me.name)) }
            note("Each profile has its own lock (You › Profiles). The PIN is the same as Classic's.")
        },
        sec("App") {
            val up = Updates.available
            line(if (up != null) "Install build $up" else "Check for updates", if (up != null) "new build ready ›" else "build " + BuildConfig.VERSION_NAME, tv) {
                if (up != null) Updates.install(c) else Updates.check(force = true)
            }
            // What the check found, on a line of its own (as Classic: "You're on the latest build").
            if (Updates.status.isNotEmpty()) note(Updates.status)
            line("What's new", "›", tv) { Pages.open(WhatsNewPage) }
            line("Set up Stremonino", "step by step ›", tv) { HomeModel.loadOnce(); SetupFlow.begin(); Pages.open(SetupPage.Overview) }
            line("Your keys", "TMDB, debrid, MDBList, Gemini, country ›", tv) { Pages.open(SetupPage.Keys) }
            line("Share Stremonino", "links, Downloader codes ${app.stremiolite.AppLinks.MODERN_CODE} · ${app.stremiolite.AppLinks.DOWNLOADER_CODE} ›", tv) { Pages.open(SharePage()) }
            line(if (confirmOut) "Yes, sign out" else "Sign out of this profile", if (confirmOut) "press again" else "", tv) {
                if (confirmOut) onSignOut() else confirmOut = true
            }
        },
        sec("Advanced") {
            if (WaitingCheck.isPhone(c)) {
                val last = WaitingCheck.lastRun()
                line("Notifications", (if (last == 0L) "background check hasn't run yet" else "background check ran " + StreamWatchAgo(System.currentTimeMillis() - last)) + " · test ›", tv) {
                    WaitingCheck.test(c)
                    (c as? android.app.Activity)?.let { WaitingCheck.ask(it) }
                }
                line("Run the background check now", bg.ifEmpty { "Waiting, new episodes, alerts ›" }, tv) {
                    bg = "checking…"
                    ModernPlatform.async({ WaitingCheck.runAll(c.applicationContext) }) { r -> bg = r.getOrNull() ?: ("couldn't: " + r.exceptionOrNull()?.let { app.stremiolite.Http.describe(it) }) }
                }
            }
            line("Refresh all", RefreshAll.line(), tv) { RefreshAll.go() }
            line("Setup check", "rows, streams, keys ›", tv) { Pages.open(SetupPage.Check) }
            line("Timings", "speed and smoothness on this device ›", tv) { Pages.open(TimingsPage) }
            line("Debug log", "what each stream check did ›", tv) { Pages.open(DebugLogPage) }
        },
    )
    // A TV: the sections down the left, the lit one on the right (as the Basket). A phone: one list.
    if (tv) TvPanes("you", "You", who, sections)
    else YouList(tv, youScroll) {
        item(key = "head") { ScreenTop("You", tv, line = who) }
        sections.forEach { (name, lines) -> head(name); lines() }
        note("Modern uses the same Stremio account, rows and settings as Classic.")
    }
}

/** A section of You: its name and its lines. */
private fun sec(name: String, lines: LazyListScope.() -> Unit): Pair<String, LazyListScope.() -> Unit> = name to lines

/** You › Profiles. */
object ProfilesPage : Page()

@Composable
fun ProfilesScreen(tv: Boolean) {
    YouList(tv, ProfilesPage.list) {
        item { ScreenTop("Profiles", tv, back = { Pages.back() }) }
        item { ProfilesSection(tv) }
    }
}

/** You › Player: which player, and how each handles subtitles. */
object PlayerPage : Page()

@Composable
fun PlayerScreen(tv: Boolean) {
    @Suppress("UNUSED_VARIABLE") val p = Playback.player
    YouList(tv, PlayerPage.list) {
        item { ScreenTop("Player", tv, back = { Pages.back() }) }
        note("Subtitles are automatic: a subtitle file in your language when your add-ons have one, otherwise the video's own.")
        listOf(Playback.MPV, Playback.JUST, Playback.VLC).forEach { pkg ->
            val name = Playback.playerName(pkg)
            val has = Playback.installed(pkg)
            line((if (Playback.player == pkg) "✓ " else "    ") + name, if (has) "installed" else "not installed", tv) { Playback.choosePlayer(pkg) }
            note(when (pkg) {
                Playback.MPV -> "Stremio's player. Set your subtitle language once in mpv's own settings and it picks the video's own English track itself." +
                    if (has) "" else " Get \"mpv\" (mpv-android) from the Play Store or GitHub."
                Playback.JUST -> "Loads subtitle links itself. For the video's own tracks it may pick the file's default language: switch in its subtitle menu." +
                    if (has) "" else " Get it from the Play Store or Amazon Appstore."
                else -> "Takes subtitles only as a file on this device, so it needs All files access (Android Settings › Apps › VLC › Permissions)."
            })
        }
    }
}

/** You › Sleep timer. */
object SleepPage : Page()

@Composable
fun SleepScreen(tv: Boolean) {
    YouList(tv, SleepPage.list) {
        @Suppress("UNUSED_VARIABLE") val sv = SleepArm.version
        item { ScreenTop("Sleep timer", tv, back = { Pages.back() }) }
        note(if (Sleep.on) Sleep.summary() else "Off. When time's up, Stremonino comes to the front so the player pauses, and Autoplay doesn't start the next episode.")
        (Sleep.CHOICES + Sleep.END_OF_THIS).forEach { m ->
            line(if (m == Sleep.END_OF_THIS) "After this film or episode" else Sleep.label(m), "", tv) { SleepArm.set(m); Pages.back() }
        }
        if (Sleep.on) line("Turn it off", "", tv) { SleepArm.set(null); Pages.back() }
    }
}

/** You › What's new: the notes for each build. */
object WhatsNewPage : Page()

@Composable
fun WhatsNewScreen(tv: Boolean) {
    YouList(tv, WhatsNewPage.list) {
        item { ScreenTop("What's new", tv, back = { Pages.back() }) }
        WhatsNew.NOTES.take(15).forEach { n ->
            head("Build ${n.build}")
            n.lines.forEach { note("• $it") }
        }
    }
}

/** You › Is everything working?: each link in the chain, as Classic's check. */
class HealthPage : Page() {
    val results = mutableStateListOf<Pair<String, Health.Outcome?>>()
    var round by mutableIntStateOf(0)
}

@Composable
fun HealthScreen(p: HealthPage, tv: Boolean) {
    LaunchedEffect(p.round) {
        HomeModel.loadOnce()
        StreamWatch.check(force = true)
        val checks = Health.checks(Account.authKey, HomeModel.addonsNow().takeIf { it.isNotEmpty() }, Shared.text("tmdbKey"), { Http.describe(it) })
        p.results.clear(); p.results.addAll(checks.map { it.name to null })
        checks.forEachIndexed { i, chk ->
            val mine = p.round
            ModernPlatform.async({ chk.run() }) { r ->
                if (mine != p.round || i >= p.results.size) return@async
                p.results[i] = chk.name to r.getOrElse { Health.Outcome(false, Http.describe(it)) }
            }
        }
    }
    YouList(tv, p.list) {
        item { ScreenTop("Is everything working?", tv, back = { Pages.back() }) }
        val done = p.results.count { it.second != null }
        val failed = p.results.count { it.second?.ok == false }
        note(Health.summary(done, p.results.size, failed))
        items(p.results.toList()) { (name, r) ->
            Column {
                ListLine(name, when { r == null -> "checking…"; r.ok -> "✓ " + r.text; else -> "✗ " + r.text }, tv) {}
                if (r != null && !r.ok && r.help.isNotEmpty())
                    Text(r.help, fontFamily = Body, fontSize = T.label, color = Ink.amber, modifier = Modifier.padding(start = 14.dp, top = 2.dp))
            }
        }
        item { Button("Check again") { p.round++ } }
        note("Streams are checked with ${Health.TEST_NAME}.")
    }
}

/**
 * Checks quietly that your streams still work (as Classic): every 3 hours, every 10 minutes while
 * something's wrong. A problem shows at the top of Basket and Browse, with Check ›.
 */
fun StreamWatchAgo(ms: Long): String = when {
    ms < 90_000 -> "just now"
    ms < 3_600_000 -> "${ms / 60_000} min ago"
    else -> "${ms / 3_600_000} h ago"
}

object StreamWatch {
    private const val EVERY_MS = 3 * 3_600_000L
    private const val WHILE_BROKEN_MS = 10 * 60_000L
    private var prefs: SharedPreferences? = null
    private var running = false
    var version by mutableIntStateOf(0)
        private set

    fun init(c: Context) { prefs = c.getSharedPreferences(Profiles.name("streamwatch"), Context.MODE_PRIVATE) }

    fun problem(): String = prefs?.getString("problem", "") ?: ""
    private fun at(): Long = prefs?.getLong("at", 0L) ?: 0L

    /** "working · checked 2 h ago", or the problem. */
    fun line(): String {
        val p = problem()
        val t = at()
        val ago = if (t == 0L) "not checked yet" else "checked " + ago(System.currentTimeMillis() - t)
        return if (p.isEmpty()) (if (t == 0L) ago else "working ✓ · $ago") else "⚠ " + Health.problemText(p)
    }

    private fun ago(ms: Long): String = when {
        ms < 90_000 -> "just now"
        ms < 3_600_000 -> "${ms / 60_000} min ago"
        else -> "${ms / 3_600_000} h ago"
    }

    /** The banner text for Basket and Browse, or "". */
    fun banner(): String {
        val p = problem().ifEmpty { return "" }
        return (if (Health.usingFailsafe(p)) "AIOStreams isn't working (your fail-safes are covering): " else "Streams aren't working: ") + Health.problemText(p)
    }

    private var runningSince = 0L

    fun check(force: Boolean = false) {
        val pr = prefs ?: return
        val now = System.currentTimeMillis()
        // A title's stream from AIOStreams opened since the last check: that's proof enough.
        val seen = app.stremiolite.NextStatus.mainOpenedAt
        if (!force && seen > at()) {
            pr.edit().putLong("at", seen).putString("problem", "").apply()
            version++
            app.stremiolite.DebugLog.add("Streams line: working (a title's AIOStreams stream just opened)")
            return
        }
        // A check that never came back (the app was paused mid-way) doesn't block the next one.
        if (running && now - runningSince > 3 * 60_000L) running = false
        val wait = if (problem().isEmpty()) EVERY_MS else WHILE_BROKEN_MS
        if (running || (!force && now - at() < wait)) return
        val addons = HomeModel.addons
        if (addons.isEmpty() || Account.authKey == null) {
            app.stremiolite.DebugLog.add("Streams line: due but skipped (" + (if (addons.isEmpty()) "add-ons not loaded yet" else "not signed in") + ")")
            return
        }
        running = true
        runningSince = now
        app.stremiolite.DebugLog.add("Streams line: checking (last " + (if (at() == 0L) "never" else ago(now - at())) + ")")
        ModernPlatform.async({ Health.streamProblem(addons) }) { r ->
            running = false
            pr.edit().putLong("at", System.currentTimeMillis()).putString("problem", r.getOrNull() ?: "").apply()
            app.stremiolite.DebugLog.add("Streams line: " + (r.getOrNull()?.takeIf { it.isNotEmpty() }?.let { Health.problemText(it) } ?: if (r.isFailure) "check failed, counted as working" else "working") + " · " + app.stremiolite.DebugLog.ms(now))
            version++
        }
    }
}

/** The streams' state at the top of Basket and Browse: a problem, or a quiet "working" line. */
@Composable
fun StreamBanner(tv: Boolean) {
    @Suppress("UNUSED_VARIABLE") val v = StreamWatch.version
    val b = StreamWatch.banner()
    if (b.isNotEmpty()) { ListLine("⚠ $b", "Check ›", tv) { Pages.open(HealthPage()) }; return }
    val line = StreamWatch.line()
    if (!line.startsWith("working")) return
    val ring = rememberFocus()
    // On a TV it's only a line to read (not a stop for the remote) while all is well.
    androidx.compose.foundation.layout.Row(
        (if (tv) androidx.compose.ui.Modifier else androidx.compose.ui.Modifier.focusLook(ring, androidx.compose.foundation.shape.RoundedCornerShape(8.dp))
            .clip(androidx.compose.foundation.shape.RoundedCornerShape(8.dp))
            .clickable { Pages.open(HealthPage()) }).padding(horizontal = 6.dp, vertical = 4.dp),
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text("●", fontSize = T.small, color = Ink.green)
        Text("Streams " + line, fontFamily = Mono, fontSize = T.meta, color = Ink.green)
    }
}

/** You › Checks › Timings. */
object TimingsPage : Page() {
    var version by androidx.compose.runtime.mutableIntStateOf(0)
}

@Composable
fun TimingsScreen(tv: Boolean) {
    @Suppress("UNUSED_VARIABLE") val v = TimingsPage.version
    // Kept up to date while it's open.
    LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(2_000); TimingsPage.version++ } }
    YouList(tv, TimingsPage.list) {
        item { ScreenTop("Timings", tv, back = { Pages.back() }) }
        note("How long things take on this device, and how smoothly each screen draws. Kept in memory only (cleared when the app closes), never sent anywhere.")
        head("Smoothness")
        val frames = Perf.lines()
        if (frames.isEmpty()) note("Nothing drawn yet.") else frames.forEach { (k, s) -> info(k, s, tv) }
        note("A dropped frame took longer than the screen's refresh (a stutter); a hitch is over 100 ms (a visible pause).")
        head("Timings")
        val t = app.stremiolite.Timings.lines()
        if (t.isEmpty()) note("Nothing timed yet.") else t.forEach { (k, s) -> info(k, s, tv) }
        item { Button("Clear and start again") { Perf.clear(); TimingsPage.version++ } }
    }
}

private fun LazyListScope.info(k: String, s: String, tv: Boolean) = item { ListLine(k, s, tv) {} }

/** You › Checks › Debug log. */
object DebugLogPage : Page() {
    var version by androidx.compose.runtime.mutableIntStateOf(0)
    var note by androidx.compose.runtime.mutableStateOf("")
}

@Composable
fun DebugLogScreen(tv: Boolean) {
    @Suppress("UNUSED_VARIABLE") val v = DebugLogPage.version
    val ctx = androidx.compose.ui.platform.LocalContext.current
    // Kept up to date while it's open.
    LaunchedEffect(Unit) {
        var seen = -1
        while (true) { if (app.stremiolite.DebugLog.version != seen) { seen = app.stremiolite.DebugLog.version; DebugLogPage.version++ }; kotlinx.coroutines.delay(1_500) }
    }
    val lines = app.stremiolite.DebugLog.all()
    YouList(tv, DebugLogPage.list) {
        item { ScreenTop("Debug log", tv, back = { Pages.back() }) }
        note("What each stream check did, newest first: which add-ons answered, how many streams, which ones opened, and when the fail-safe was used. The last 400 lines, kept on this device only.")
        if (!tv) item {
            Button("Copy the log" + if (DebugLogPage.note.isNotEmpty()) " · " + DebugLogPage.note else "") {
                val cm = ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                cm?.setPrimaryClip(android.content.ClipData.newPlainText("Stremonino debug log",
                    app.stremiolite.DebugLog.text("Stremonino Modern build " + BuildConfig.VERSION_NAME + " · " + android.os.Build.MODEL)))
                DebugLogPage.note = "copied"
            }
        }
        item { Button("Clear") { app.stremiolite.DebugLog.clear(); DebugLogPage.note = ""; DebugLogPage.version++ } }
        if (lines.isEmpty()) note("Nothing yet: open the Basket or a title and it fills in.")
        else lines.asReversed().forEach { l -> item {
            Text(l, fontFamily = Mono, fontSize = T.meta, color = if (l.drop(17).startsWith("  ")) Ink.dim else Ink.text,
                modifier = androidx.compose.ui.Modifier.padding(vertical = 2.dp))
        } }
    }
}


/**
 * Refresh all (and sync): sends this device's changes, takes the account's latest (layout, lists,
 * check results, shared lists), reloads the rows, then rechecks Continue watching, the basket and
 * Next watch, and the streams line, as if none had been checked yet.
 */
object RefreshAll {
    var running by androidx.compose.runtime.mutableStateOf(false)
        private set
    private var at = 0L
    @Suppress("unused") var tick by androidx.compose.runtime.mutableIntStateOf(0)

    fun line(): String = when {
        running -> "refreshing…"
        at == 0L -> "sync, reload rows, recheck streams"
        else -> (System.currentTimeMillis() - at).let { ms -> "done " + if (ms < 90_000) "just now" else if (ms < 3_600_000) "${ms / 60_000} min ago" else "${ms / 3_600_000} h ago" }
    }

    fun go() {
        if (running || Account.authKey == null) return
        running = true; tick++
        val start = System.currentTimeMillis()
        app.stremiolite.DebugLog.add("Refresh all")
        MyQueue.saveChecks()
        Shared.change({ }) {
            Library.pull(force = true)
            SharedModel.refresh(force = true)
            app.stremiolite.NextStatus.refreshedAt = System.currentTimeMillis()
            HomeModel.reload {
                MyQueue.checkContinue()
                MyQueue.checkQueue { true }
                StreamWatch.check(force = true)
                running = false; at = System.currentTimeMillis(); tick++
                app.stremiolite.DebugLog.add("Refresh all: synced and rows reloaded in " + app.stremiolite.DebugLog.ms(start) + "; rechecks running")
            }
        }
    }
}

/** The Basket's Refresh all line: a small button by the streams line. */
@Composable
fun RefreshAllLine(tv: Boolean) {
    @Suppress("UNUSED_VARIABLE") val t = RefreshAll.tick
    @Suppress("UNUSED_VARIABLE") val c = QueueNav.checked
    Button(if (RefreshAll.running) "Refreshing…" else "Refresh all", icon = androidx.compose.material.icons.Icons.Outlined.Refresh) { RefreshAll.go() }
}
