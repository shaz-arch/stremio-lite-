package app.stremonino.modern

import app.stremiolite.PreviewData
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.animation.togetherWith
import androidx.compose.material.icons.outlined.Refresh
import android.content.Context
import android.content.SharedPreferences
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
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

/** A small heading inside a section (Streams' "Play best on this TV"). */
private fun LazyListScope.sub(text: String) = item(key = "s:$text") {
    Text(text.uppercase(), fontFamily = Mono, fontSize = T.small, color = Ink.dim, letterSpacing = 1.5.sp,
        modifier = Modifier.padding(start = 6.dp, top = 14.dp, bottom = 2.dp))
}

private fun LazyListScope.head(text: String) = item(key = "h:$text") {
    // A section's name: small, spaced capitals above its tiles.
    Text(text.uppercase(), fontFamily = Mono, fontWeight = FontWeight.Bold, fontSize = T.small, color = Ink.dim, letterSpacing = 1.5.sp,
        modifier = Modifier.padding(start = 6.dp, top = 22.dp, bottom = 4.dp))
}

private fun LazyListScope.note(text: String) = item {
    Text(text, fontFamily = Body, fontSize = T.meta, color = Ink.dim, modifier = Modifier.widthIn(max = 560.dp).padding(horizontal = 6.dp))
}

/** A line that opens something: its name, what it is now (dim), and a chevron. */
private fun LazyListScope.line(label: String, value: String, tv: Boolean, key: String = "l:$label", click: () -> Unit) = item(key = key) {
    val v = value.removeSuffix("›").trimEnd()
    SettingLine(label, tv, click) {
        if (v.isNotEmpty()) Text(v, fontFamily = Body, fontSize = T.meta, color = Ink.dim, maxLines = 1,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = if (tv) 300.dp else 170.dp))
        if (value.endsWith("›")) Glyph(androidx.compose.material.icons.Icons.AutoMirrored.Outlined.KeyboardArrowRight, Ink.dim, IconSize.inline)
    }
}

/** The one line that matters most right now (setup not finished): amber. */
private fun LazyListScope.urgent(label: String, value: String, tv: Boolean, key: String = "u:$label", click: () -> Unit) = item(key = key) {
    SettingLine(label, tv, click, hot = true) {
        Text(value, fontFamily = Body, fontWeight = FontWeight.Medium, fontSize = T.meta, color = Ink.amber, maxLines = 1)
        Glyph(androidx.compose.material.icons.Icons.AutoMirrored.Outlined.KeyboardArrowRight, Ink.amber, IconSize.inline)
    }
}

/** A setting that's on or off: a switch on the right. */
private fun LazyListScope.toggle(label: String, on: Boolean, tv: Boolean, click: () -> Unit) = item(key = "l:$label") { SettingLine(label, tv, click) { Switch(on) } }

/** A setting with a few values that OK steps through: the value on the right in amber. */
private fun LazyListScope.choice(label: String, value: String, tv: Boolean, click: () -> Unit) = item(key = "l:$label") {
    SettingLine(label, tv, click) {
        androidx.compose.animation.AnimatedContent(value, label = "choice", transitionSpec = {
            (androidx.compose.animation.fadeIn(Motion.fade(200)) + androidx.compose.animation.slideInHorizontally(Motion.glide(260)) { it / 4 }) togetherWith
                androidx.compose.animation.fadeOut(Motion.fade(120))
        }) { t -> Text(t, fontFamily = Body, fontWeight = FontWeight.Medium, fontSize = T.meta, color = Ink.amber, maxLines = 1) }
    }
}

/** A tile of You: its name on the left, what it is now on the right (a switch, a value, or a chevron). */
@Composable
private fun SettingLine(label: String, tv: Boolean, click: () -> Unit, hot: Boolean = false, end: @Composable () -> Unit) {
    val ring = rememberFocus()
    val shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp)
    // At rest each tile is a soft card (on a TV's panel, a shade darker than the panel); lit, it lifts.
    val rest = if (hot) Ink.amberTint else Ink.tile
    androidx.compose.foundation.layout.Row(
        Modifier.fillMaxWidth().heightIn(min = if (tv) 56.dp else 54.dp)
            .focusLook(ring, shape, rest = if (hot) Ink.amber else androidx.compose.ui.graphics.Color.Transparent).clip(shape)
            .background(if (ring.on && !hot) Ink.tileLit else rest)
            .clickable(onClick = click).padding(start = 16.dp, end = 12.dp),
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(label, fontFamily = Body, fontWeight = FontWeight.Medium, fontSize = T.body, color = Ink.text, maxLines = 2,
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
    // Subtitles: the languages as a list to pick from (OK used to step through them one by one).
    var pickLang by remember { mutableStateOf(false) }
    if (pickLang) {
        val langs = Languages.all
        val li = Shared.int("subLang", 1).coerceIn(0, langs.size - 1)
        ActionPanel("Subtitles", line = "The language Stremonino looks for first: a subtitle file in it when your add-ons have one, otherwise the video's own.",
            actions = langs.mapIndexed { i, l ->
                Action((if (i == li) "✓  " else "") + l.name, main = i == li) { Shared.putInt("subLang", i); Shared.send(); ver++ }
            }) { pickLang = false }
    }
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
    val addons = HomeModel.addons
    // Everything you rarely need, folded under one line (a phone) or its own section (a TV).
    // Checks: everything to look into or fix, and the rarely needed.
    val checks: LazyListScope.() -> Unit = {
        line("Is everything working?", StreamWatch.line() + " ›", tv) { Pages.open(HealthPage()) }
        line("Stream speed", Speed.summary() + " ›", tv) { HomeModel.loadOnce(); Pages.open(SpeedPage) }
        line("Setup check", "rows, streams, keys ›", tv) { Pages.open(SetupPage.Check) }
        line("Refresh all", RefreshAll.line(), tv) { RefreshAll.go() }
        line("Reload rows and add-ons", reloadNote.ifEmpty { "${HomeModel.rows.size} on Browse" + (HomeModel.tree?.count?.let { " · $it in the Index" } ?: "") }, tv) {
            reloadNote = "reloading…"
            HomeModel.reload { reloadNote = if (HomeModel.status.startsWith("Couldn't")) HomeModel.status else "reloaded ✓" }
            StreamWatch.check(force = true)
        }
        line("Export or import your setup", "rows, layout and lists, as a file ›", tv) { Pages.open(SetupPage.Transfer) }
        line("Guided setup", "debrid, streams, rows ›", tv) { HomeModel.loadOnce(); Pages.open(SetupPage.Start) }
        line("Your add-ons", "${addons.size} ›", tv) { HomeModel.loadOnce(); Pages.open(AddonsPage()) }
        line("Other keys", "TMDB, MDBList, Gemini ›", tv) { Pages.open(SetupPage.Keys) }
        if (WaitingCheck.isPhone(c)) {
            val last = WaitingCheck.lastRun()
            line("Notifications", (if (last == 0L) "check hasn't run yet" else "checked " + StreamWatchAgo(System.currentTimeMillis() - last)) + " · test ›", tv) {
                WaitingCheck.test(c)
                (c as? android.app.Activity)?.let { WaitingCheck.ask(it) }
            }
            line("Run the background check now", bg.ifEmpty { "›" }, tv) {
                bg = "checking…"
                ModernPlatform.async({ WaitingCheck.runAll(c.applicationContext) }) { r -> bg = r.getOrNull() ?: ("couldn't: " + r.exceptionOrNull()?.let { app.stremiolite.Http.describe(it) }) }
            }
        }
        line("Developer", "timings, debug log, tests ›", tv) { Pages.open(DeveloperPage) }
    }
    val sections = listOf(
        sec("Logins") {
            // Each login and its profiles as circles (the kids lock, PINs and renaming are in each one's Manage).
            item(key = "logins") { LoginsSection(tv) }
            if (Profiles.all().size > 1) toggle("Ask who's watching at start", Profiles.askAtStart, tv) { Profiles.askAtStart = !Profiles.askAtStart; ver++ }
        },
        sec("Watching") {
            line("Player", Playback.playerName() + " ›", tv) { Pages.open(PlayerPage) }
            val langs = Languages.all
            val li = Shared.int("subLang", 1).coerceIn(0, langs.size - 1)
            line("Subtitles", langs[li].name + " ›", tv) { pickLang = true }
            run {
                val l = LikesModel.all()
                val up = l.count { it.verdict == app.stremiolite.Likes.UP }
                val down = l.size - up
                line("Your likes", (if (l.isEmpty()) "none yet" else "$up liked · $down not for me") + " ›", tv) { Pages.open(LikesPage()) }
            }
            toggle("Autoplay next episode", PlaySettings.autoplay, tv) { PlaySettings.toggleAutoplay() }
            toggle("Skip intros and recaps", PlaySettings.skipIntros, tv) { PlaySettings.toggleSkipIntros() }
            toggle("Trailer previews", TrailerPreviews.on, tv) { TrailerPreviews.toggle(); ver++ }
            if (TrailerPreviews.on) {
                if (tv) choice("Where trailers play", TrailerPreviews.placeName, tv) { TrailerPreviews.nextPlace(); ver++ }
                toggle("Trailer sound", TrailerPreviews.sound, tv) { TrailerPreviews.toggleSound(); ver++ }
                if (!tv) toggle("Trailers on mobile data", TrailerPreviews.mobileData, tv) { TrailerPreviews.toggleMobileData(); ver++ }
            }
            // Seek previews in Stremonino's player: light films on mobile data anyway; heavier ones with this on.
            if (!tv) { PreviewData.init(c); toggle("Seek previews on mobile data", PreviewData.mobile, tv) { PreviewData.mobile = !PreviewData.mobile; ver++ } }
            toggle("Hide spoilers", Shared.flag("hideSpoilers"), tv) { Shared.putFlag("hideSpoilers", !Shared.flag("hideSpoilers")); Shared.send(); ver++ }
            toggle("Follow shows I start", Shared.flag("autoFollow"), tv) { Shared.putFlag("autoFollow", !Shared.flag("autoFollow")); Shared.send(); ver++ }
            line("Routine", "what comes first in the Rotation ›", tv) { Pages.open(RoutinePage) }
            line("Your profile", "Taste lab: scores, taste map, stats, lists and groups ›", tv) { Pages.open(ProfileHubPage) }
            line("Sleep timer", (if (Sleep.on) Sleep.summary() else "off") + " ›", tv) { Pages.open(SleepPage) }
            if (!tv) line("Downloads", "quality, Wi-Fi ›", tv) { Pages.open(DownloadPage.Settings) }
        },
        sec("Streams") {
            // Debrid keys, AIOStreams, Torrentio: the three parts that find streams, in the order they work.
            item(key = "streamcards") { StreamCards(tv) }
            sub("Play best on this TV")
            @Suppress("UNUSED_VARIABLE") val pv = Picture.version
            line("Picture", Picture.modeNames[Picture.mode] + " · " + Picture.summary() + " ›", tv) { Pages.open(PicturePage) }
            val described = app.stremiolite.SoundPick.KEY
            choice("Audio description", if (Shared.flag(described)) "with, where there is one" else "without", tv) { Shared.putFlag(described, !Shared.flag(described)); Shared.send(); ver++ }
            choice("Look when a title opens", PlaySettings.titleLookNames[PlaySettings.titleLook], tv) { PlaySettings.nextTitleLook() }
        },
        sec("Catalogue") {
            // AIOMetadata (where the rows come from), then the Index (every row) and Browse (your picks from it).
            item(key = "catalogue") { CatalogueCards(tv) }
            toggle("Show watched films", !Shared.flag("hideWatched"), tv) { Shared.putFlag("hideWatched", !Shared.flag("hideWatched")); Shared.send(); ver++ }
            if (!tv) toggle("Trailers on the Browse billboard", HeroTrailers.on, tv) { HeroTrailers.flip(); ver++ }
            line("Ratings on titles", "which sources, and their order ›", tv) { Pages.open(RatingsPage) }
            // The rating filter: an IMDb rating to keep to, and where it applies.
            @Suppress("UNUSED_VARIABLE") val rv = RatingFilter.version
            choice("Rating filter (IMDb)", RatingFilter.label(), tv) { RatingFilter.nextMin() }
            if (RatingFilter.min > 0) {
                fun yn(w: String) = RatingFilter.applies(w)
                toggle("  On Your profile rows", yn(RatingFilter.PROFILE), tv) { RatingFilter.toggle(RatingFilter.PROFILE) }
                toggle("  On Your groups rows", yn(RatingFilter.GROUPS), tv) { RatingFilter.toggle(RatingFilter.GROUPS) }
                toggle("  On Your Top 10 by your groups", yn(RatingFilter.TOP), tv) { RatingFilter.toggle(RatingFilter.TOP) }
                toggle("  On every other row and list", yn(RatingFilter.ALL), tv) { RatingFilter.toggle(RatingFilter.ALL) }
                if (yn(RatingFilter.ALL)) choice("  Those rows: under the rating", if (RatingFilter.allMode == "hide") "hidden" else "kept, highest first", tv) { RatingFilter.flipAllMode() }
            }
            val combos = Shared.layout().combos.size
            line("Combined rows", (if (combos == 0) "mix rows into one" else "$combos") + " ›", tv) {
                HomeModel.loadOnce(); ArrangeModel.start(); Pages.open(if (combos == 0) ArrangePage.ComboEdit(null) else ArrangePage.Combos)
            }
            line("Basket lists", "yours and shared, in order ›", tv) { ArrangeModel.start(); Pages.open(ArrangePage.Lists) }
        },
        sec("App") {
            // One place for both, so the remote stays on it when a check finds a new build.
            val up = Updates.available
            if (up != null) urgent("Install build $up", "ready", tv, key = "updates") { Updates.install(c) }
            else line("Updates", Updates.status.ifEmpty { "build " + BuildConfig.VERSION_NAME }, tv, key = "updates") { Updates.check(force = true) }
            line("What's new", "›", tv) { Pages.open(WhatsNewPage) }
            choice("Theme", Look.modeLabel(), tv) { Look.nextMode() }
            choice("Clock", Look.clock().first, tv) { Look.nextClock() }
            if (tv) toggle("Interface sounds", UiSounds.on, tv) { UiSounds.toggle(); ver++ }
            choice("Theme and clock for", if (Shared.flag("lookLocal")) "this device only" else "all your devices", tv) {
                Shared.putFlag("lookLocal", !Shared.flag("lookLocal")); if (!Shared.flag("lookLocal")) Shared.send(); ver++
            }
            line("Share Stremonino", "Downloader ${app.stremiolite.AppLinks.MODERN_CODE} ›", tv) { Pages.open(SharePage()) }
            line(if (confirmOut) "Yes, sign out" else "Sign out", if (confirmOut) "press again" else "", tv) {
                if (confirmOut) onSignOut() else confirmOut = true
            }
        },
        sec("Checks", checks),
    )
    // Each section's lines are built from settings kept outside Compose (Shared): reading [ver] as they're
    // built is what redraws them when one changes (without it a press seemed to do nothing, and the
    // next press undid it). Wrapped once here for every section.
    val live = sections.map { (n, body) ->
        val w: LazyListScope.() -> Unit = { @Suppress("UNUSED_VARIABLE") val seen = ver; body() }
        n to w
    }
    // A TV: the sections down the left, the lit one on the right (as the Basket). A phone: one list.
    if (tv) TvPanes("you", "You", who, live)
    else YouList(tv, youScroll) {
        item(key = "head") { ScreenTop("You", tv) }
        live.forEach { (name, lines) -> head(name); lines() }
        item(key = "foot") {
            Text("Stremonino Modern · build ${BuildConfig.VERSION_NAME}", fontFamily = Mono, fontSize = T.small, color = Ink.dim,
                modifier = Modifier.fillMaxWidth().padding(top = 20.dp, bottom = 8.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        }
    }
}

/** A section of You: its name and its lines. */
private fun sec(name: String, lines: LazyListScope.() -> Unit): Pair<String, LazyListScope.() -> Unit> = name to lines

/** You › Checks › Developer: this device's timings, the debug log and the tests of how titles are chosen. */
object DeveloperPage : Page()

@Composable
fun DeveloperScreen(tv: Boolean) {
    YouList(tv, DeveloperPage.list) {
        item { ScreenTop("Developer", tv, back = { Pages.back() }, line = "For looking into a problem. Nothing here needs setting.") }
        line("Timings", "this device's speed ›", tv) { Pages.open(TimingsPage) }
        line("Debug log", "what each check did ›", tv) { Pages.open(DebugLogPage) }
        line("Matches litmus tests", LitmusPage.summary() + " ›", tv) { Pages.open(LitmusPage) }
        line("Your kind of thing", KindCheckPage.summary() + " ›", tv) { Pages.open(KindCheckPage) }
        line("Which score is right?", "the Taste lab's % against your groups ›", tv) { Pages.open(ScoreTestPage) }
    }
}

/** You › Player: which player, and how each handles subtitles. */
object PlayerPage : Page()

@Composable
fun PlayerScreen(tv: Boolean) {
    @Suppress("UNUSED_VARIABLE") val p = Playback.player
    YouList(tv, PlayerPage.list) {
        item { ScreenTop("Player", tv, back = { Pages.back() }) }
        line((if (Playback.player == OwnPlayer.ID) "✓ " else "    ") + "Stremonino", "built in", tv) { Playback.choosePlayer(OwnPlayer.ID) }
        note("Built in: English sound and subtitles in your language are chosen before it starts, and Back closes it. Nothing else to install.")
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

/** You › Streams › Picture: what this device shows and plays, and what Play best goes for. */
@Composable
fun PictureScreen(tv: Boolean) {
    @Suppress("UNUSED_VARIABLE") val v = Picture.version
    val f = Picture.found
    fun yes(b: Boolean) = if (b) "yes" else "no"
    YouList(tv, PicturePage.list) {
        item { ScreenTop("Picture", tv, back = { Pages.back() }, line = "What this " + (if (tv) "TV" else "device") + " plays") }
        note("Play best picks the best stream this device shows properly: " + Picture.summary() + ".")
        choice("Picture", Picture.modeNames[Picture.mode], tv) { Picture.nextMode() }
        note(when (Picture.mode) {
            Picture.UP_TO_1080 -> "Held at 1080p: smaller files, kinder to a slow connection."
            Picture.UP_TO_4K -> "4K let through even if this device didn't say it can."
            else -> "Auto: from what this device says below, and your speed test."
        })
        if (f == null) note("Couldn't read this device, so Play best uses the 1080p rules.") else {
            head("Screen")
            line("Picture size", if (f.screenHeight >= 2160) "4K" else "${f.screenHeight}p", tv) {}
            line("HDR10", yes(f.hdr10Screen), tv) {}
            line("Dolby Vision", yes(f.dvScreen), tv) {}
            head("Plays in hardware")
            line("4K (HEVC)", yes(f.hevc4k), tv) {}
            line("10-bit HEVC (HDR)", yes(f.hevc10), tv) {}
            line("AV1", yes(f.av1), tv) {}
            line("Dolby Vision decoding", yes(f.dvDecoder), tv) {}
            head("Sound to the TV or soundbar")
            if (!f.soundKnown) note("Not said here (phone speakers or Bluetooth): Play best prefers ordinary Dolby sound.")
            else {
                line("Dolby Digital Plus", yes("EAC3" in f.sound), tv) {}
                line("Dolby Atmos", yes("ATMOS" in f.sound), tv) {}
                line("DTS", yes("DTS" in f.sound), tv) {}
                line("Dolby TrueHD", yes("TRUEHD" in f.sound), tv) {}
            }
            head("Connection")
            line("Speed test", Speed.summary() + " ›", tv) { HomeModel.loadOnce(); Pages.open(SpeedPage) }
        }
        note("For 4K and HDR streams to come through at all, your AIOStreams mustn't be capped at 1080p: remove the cap on its settings page.")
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

/** You › Checks › Developer › Timings. */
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

/** You › Checks › Developer › Matches litmus tests: fixed tests a good Matches list has to pass, run by hand. */
object LitmusPage : Page() {
    val results = androidx.compose.runtime.mutableStateListOf<app.stremiolite.Litmus.Result>()
    var running by androidx.compose.runtime.mutableStateOf(false)
    var open by androidx.compose.runtime.mutableStateOf("")

    fun summary(): String = when {
        running -> "running ${results.size + 1} of ${app.stremiolite.Litmus.TESTS.size}…"
        results.isEmpty() -> "not run yet"
        else -> "${results.count { it.pass }} of ${results.size} passed"
    }

    /** Runs every test, one after another (each a fresh list, about 3–6 s). */
    fun run() {
        if (running) return
        val gemini = Shared.text("geminiKey"); val tmdb = Shared.text("tmdbKey")
        if (tmdb.isBlank()) return
        YourLists.share()
        running = true; results.clear()
        fun next(i: Int) {
            if (i >= app.stremiolite.Litmus.TESTS.size) { running = false; return }
            val t = app.stremiolite.Litmus.TESTS[i]
            ModernPlatform.async({ app.stremiolite.Litmus.run(gemini, tmdb, t) }) { r ->
                r.getOrNull()?.let { results += it }
                next(i + 1)
            }
        }
        next(0)
    }
}

@Composable
fun LitmusScreen(tv: Boolean) {
    YouList(tv, LitmusPage.list) {
        item { ScreenTop("Matches litmus tests", tv, back = { Pages.back() }) }
        note("Fixed starting titles and what a good list for them has to have. Each list is made fresh, so it's the same test every time. " +
            "About 30 seconds for all ${app.stremiolite.Litmus.TESTS.size}.")
        item {
            Button(if (LitmusPage.running) LitmusPage.summary() else if (LitmusPage.results.isEmpty()) "Run the tests" else "Run again · " + LitmusPage.summary(),
                primary = !LitmusPage.running) { LitmusPage.run() }
        }
        if (Shared.text("tmdbKey").isBlank()) note("Needs a TMDB key (You › Checks › Other keys).")
        LitmusPage.results.forEach { r -> item(key = "lit-" + r.test.name) {
            Column {
                ListLine((if (r.pass) "Pass · " else "Fail · ") + r.test.name, r.why + " · ${r.seconds} s · ${r.found.size} found ›", tv) {
                    LitmusPage.open = if (LitmusPage.open == r.test.name) "" else r.test.name
                }
                if (LitmusPage.open == r.test.name) Text("Shown:\n" + r.found.joinToString("\n").ifEmpty { "nothing" } +
                    "\n\nGemini's picks:\n" + r.gemini.joinToString("\n").ifEmpty { "none (Gemini didn't answer)" },
                    fontFamily = Body, fontSize = T.meta, color = Ink.dim,
                    modifier = androidx.compose.ui.Modifier.padding(start = 16.dp, top = 4.dp, bottom = 8.dp))
            }
        } }
    }
}

/** You › Checks › Developer › Debug log. */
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
        // A TV: lines in blocks the remote can step through (lines alone can't take the remote, so it couldn't scroll).
        else if (tv) lines.asReversed().chunked(6).forEach { block -> item {
            val ring = rememberFocus()
            val shape = androidx.compose.foundation.shape.RoundedCornerShape(8.dp)
            Column(androidx.compose.ui.Modifier.fillMaxWidth().focusLook(ring, shape).focusable().padding(horizontal = 8.dp, vertical = 4.dp)) {
                block.forEach { l -> Text(l, fontFamily = Mono, fontSize = T.meta, color = if (l.drop(17).startsWith("  ")) Ink.dim else Ink.text,
                    modifier = androidx.compose.ui.Modifier.padding(vertical = 2.dp)) }
            }
        } }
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


// The same lines for other screens (the kids lock), by names of their own.
internal fun LazyListScope.youSub(text: String) = sub(text)
internal fun LazyListScope.youNote(text: String) = note(text)
internal fun LazyListScope.youLine(label: String, value: String, tv: Boolean, click: () -> Unit) = line(label, value, tv, click = click)
internal fun LazyListScope.youToggle(label: String, on: Boolean, tv: Boolean, click: () -> Unit) = toggle(label, on, tv, click)
internal fun LazyListScope.youChoice(label: String, value: String, tv: Boolean, click: () -> Unit) = choice(label, value, tv, click)
