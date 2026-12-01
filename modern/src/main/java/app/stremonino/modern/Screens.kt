@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package app.stremonino.modern

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.stremiolite.LibraryItems
import app.stremiolite.Meta
import app.stremiolite.PlayOutcome
import app.stremiolite.Queue
import app.stremiolite.SetupFlow
import app.stremiolite.WatchState
import coil.compose.AsyncImage

// ── Tonight (stage 1: your front-page rows as posters) ─────────────────

@Composable
fun HomeScreen(tv: Boolean, onOpen: (Meta) -> Unit) {
    LaunchedEffect(Unit) { HomeModel.loadOnce() }
    val pad = if (tv) 40.dp else 20.dp
    val version = Library.version
    val going = remember(version) { Library.continuing().take(20) }
    val marks = remember(version) { MyQueue.lists().marks }
    LazyColumn(
        Modifier.fillMaxSize().then(if (tv) Modifier else Modifier.statusBarsPadding()),
        state = HomeModel.scroll,
        contentPadding = PaddingValues(top = if (tv) 36.dp else 16.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(if (tv) 28.dp else 22.dp),
    ) {
        item(key = "head") {
            Column(Modifier.padding(horizontal = pad), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Heading("Browse", tv)
                if (HomeModel.status.isNotEmpty()) Text(HomeModel.status, fontFamily = Body, fontSize = 13.sp, color = Ink.dim)
            }
        }
        items(HomeModel.rows, key = { it.key }) { row -> RowOfPosters(row, tv, pad, marks, onOpen) }
    }
}

/** A title from your library, as the screens' title type. */
fun metaOf(i: LibraryItems.Info) = Meta(i.id, i.type, i.name, "", "", "", emptyList(), "", poster = Library.poster(i.id))

/** "S01E02 · 12:09 left", "Next: S01E08", or "58:12 left". */
fun continueLine(i: LibraryItems.Info): String {
    val ep = WatchState.label(i.videoId)
    return when {
        i.upNext -> if (ep.isNotEmpty()) "Next: $ep" else "Next episode"
        i.duration > 0 && i.offset > 0 -> (if (ep.isNotEmpty()) "$ep · " else "") + PlayOutcome.clock((i.duration - i.offset).coerceAtLeast(0)) + " left"
        else -> ep
    }
}

/** Tonight's lead: the title you were last watching, ready to carry on. */
@Composable
private fun NextUp(i: LibraryItems.Info, tv: Boolean, pad: Dp, onOpen: (Meta) -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    val poster = Library.poster(i.id)
    Row(
        Modifier.padding(horizontal = pad).fillMaxWidth().clip(shape).background(Ink.raised).border(1.dp, Ink.line, shape).padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(Modifier.size(if (tv) 110.dp else 92.dp, if (tv) 165.dp else 138.dp).clip(RoundedCornerShape(8.dp)).background(Ink.line)) {
            if (poster.isNotEmpty()) AsyncImage(model = poster, contentDescription = i.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(if (i.upNext) "NEXT UP" else "CONTINUE", fontFamily = Mono, fontSize = 11.sp, color = Ink.amber)
            Text(i.name, fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = if (tv) 26.sp else 19.sp, color = Ink.text,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(continueLine(i), fontFamily = Body, fontSize = 13.sp, color = Ink.dim)
            Spacer(Modifier.height(4.dp))
            Button(if (i.upNext) "► Next episode" else "► Carry on", Modifier.fillMaxWidth(), primary = true) { onOpen(metaOf(i)) }
        }
    }
}

@Composable
private fun ContinueRow(list: List<LibraryItems.Info>, tv: Boolean, pad: Dp, onOpen: (Meta) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Continue", fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = if (tv) 22.sp else 17.sp, color = Ink.text,
            modifier = Modifier.padding(horizontal = pad))
        LazyRow(contentPadding = PaddingValues(horizontal = pad), horizontalArrangement = Arrangement.spacedBy(if (tv) 16.dp else 10.dp)) {
            items(list, key = { it.id }) { i ->
                val frac = if (i.duration > 0 && i.offset > 1) (i.offset.toFloat() / i.duration).coerceIn(0f, 1f) else 0f
                Poster(metaOf(i), tv, caption = continueLine(i), progress = frac) { onOpen(metaOf(i)) }
            }
        }
    }
}

@Composable
fun RowOfPosters(row: PosterRow, tv: Boolean, pad: Dp, marks: Map<String, String>, onOpen: (Meta) -> Unit) {
    LaunchedEffect(row) { HomeModel.loadRow(row) }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.padding(horizontal = pad).clickable { Pages.open(Page.Catalogue(row.addon, row.catalog, row.title, asList = true)) },
            verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(row.title, fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = if (tv) 22.sp else 17.sp, color = Ink.text,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            Text(row.tag, fontFamily = Body, fontSize = 12.sp, color = Ink.dim, maxLines = 1)
            Text("All ›", fontFamily = Body, fontSize = 12.sp, color = Ink.amber, maxLines = 1)
        }
        @Suppress("UNUSED_VARIABLE") val kv = Kids.version
        val metas = row.items?.let { Kids.visible(it) }
        if (metas == null || metas.isEmpty()) {
            val note = when {
                row.failed -> "Couldn't load this row."
                metas == null -> "Loading…"
                else -> "Nothing in this row right now."
            }
            Text(note, fontFamily = Body, fontSize = 12.sp, color = Ink.dim, modifier = Modifier.padding(horizontal = pad))
        } else {
            LazyRow(
                state = row.scroll,
                contentPadding = PaddingValues(horizontal = pad),
                horizontalArrangement = Arrangement.spacedBy(if (tv) 16.dp else 10.dp),
            ) {
                items(metas, key = { it.id }) { m -> Poster(m, tv, mark = marks[m.id] ?: "") { onOpen(m) } }
            }
        }
    }
}

/** A poster tile; on a TV the highlighted one gets a cream outline. */
@Composable
fun Poster(m: Meta, tv: Boolean, caption: String = "", progress: Float = 0f, mark: String = "", click: () -> Unit) {
    val w = if (tv) 150.dp else 110.dp
    val shape = RoundedCornerShape(if (tv) 10.dp else 8.dp)
    var focused by remember { mutableStateOf(false) }
    Column(Modifier.width(w), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(
            Modifier.size(w, w * 1.5f).clip(shape).background(Ink.raised)
                .then(if (focused) Modifier.border(3.dp, Ink.text, shape) else Modifier)
                .onFocusChanged { focused = it.isFocused }
                .clickable(onClick = click),
            contentAlignment = Alignment.BottomStart,
        ) {
            // The name shows until (or instead of) the picture.
            Text(m.name, fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = 12.sp, color = Ink.dim,
                maxLines = 3, modifier = Modifier.padding(8.dp))
            if (m.poster.isNotEmpty()) {
                AsyncImage(model = m.poster, contentDescription = m.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            }
            if (progress > 0f) Box(Modifier.fillMaxWidth(progress).height(4.dp).background(Ink.amber))
            // Where it is in your queue (watched, ready, waiting…), as a plain mark.
            if (mark.isNotEmpty()) Row(
                Modifier.align(Alignment.TopStart).padding(6.dp).clip(RoundedCornerShape(4.dp)).background(Color(0xE60E0B07))
                    .padding(horizontal = 5.dp, vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Glyphs.forMark(mark)?.let { Glyph(it, Ink.text, 12.dp) }
                Text(Glyphs.word(mark), fontFamily = Mono, fontSize = 10.sp, color = Ink.text)
            }
        }
        Text(m.name, fontFamily = Body, fontSize = if (tv) 13.sp else 12.sp, color = if (focused) Ink.text else Ink.dim,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (caption.isNotEmpty()) Text(caption, fontFamily = Mono, fontSize = 10.sp, color = Ink.amber, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

// ── Settings (stage 1: the account) ───────────────────────────────────

@Composable
fun SettingsScreen(tv: Boolean, onSignOut: () -> Unit) {
    Column(
        Modifier.fillMaxSize().then(if (tv) Modifier else Modifier.statusBarsPadding())
            .verticalScroll(androidx.compose.foundation.rememberScrollState())
            .padding(horizontal = if (tv) 40.dp else 20.dp, vertical = if (tv) 36.dp else 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Heading("You", tv)
        // A locked (kids) profile: settings, profiles and signing out are behind the parent PIN.
        @Suppress("UNUSED_VARIABLE") val kv = Kids.version
        var unlocked by remember { mutableStateOf(false) }
        Info("Profile", (Profiles.current()?.name ?: "") + "  ·  " + Account.email.ifEmpty { "signed in" })
        if (Kids.locked() && !unlocked) {
            Text("This profile is locked." + (Kids.timeSummary()?.let { " $it." } ?: ""), fontFamily = Body, fontSize = 15.sp, color = Ink.text)
            Button("Parent: unlock settings", primary = true) { Pin.ask("Parent PIN") { unlocked = true } }
            Info("Version", BuildConfig.VERSION_NAME)
            return@Column
        }
        Text("Settings, profiles, your keys, the player and updates. Live TV and News will join them here.",
            fontFamily = Body, fontSize = 13.sp, color = Ink.dim, modifier = Modifier.widthIn(max = 560.dp))
        ProfilesSection(tv)
        Info("Version", BuildConfig.VERSION_NAME)
        val c = androidx.compose.ui.platform.LocalContext.current
        val up = Updates.available
        if (up != null) Button("Install build $up", primary = true) { Updates.install(c) }
        else Button("Check for updates") { Updates.check(force = true) }
        if (Updates.status.isNotEmpty()) Text(Updates.status, fontFamily = Body, fontSize = 13.sp, color = Ink.dim)
        Info("Rows", "${HomeModel.rows.size} on Browse, from your account's layout")
        Button("Set up Stremonino") { HomeModel.loadOnce(); SetupFlow.begin(); Pages.open(SetupPage.Overview) }
        Button("Your keys") { Pages.open(SetupPage.Keys) }
        Button("Arrange your rows") { HomeModel.loadOnce(); ArrangeModel.start(); Pages.open(ArrangePage.Folder("")) }
        Button("Player: " + Playback.playerName(), icon = null) { Playback.choosePlayer(Playback.nextPlayer()) }
        Text(
            "Subtitles are automatic: a subtitle file in your language when your add-ons have one, otherwise the video's own. " + when (Playback.player) {
                Playback.MPV -> if (Playback.installed(Playback.MPV)) "mpv is Stremio's player: set your subtitle language once in mpv's own settings and it picks the video's own English track itself."
                    else "mpv isn't installed: get \"mpv\" (mpv-android) from the Play Store or GitHub. Until then VLC plays."
                Playback.JUST -> if (Playback.installed(Playback.JUST)) "Just Player loads subtitle links itself; for the video's own tracks it may pick the file's default language (switch in its subtitle menu). mpv picks by your language."
                    else "Just Player isn't installed: get it from the Play Store or Amazon Appstore. Until then VLC plays."
                else -> "VLC only takes subtitles as a file on this device, so it needs All files access (Settings › Apps › VLC › Permissions)."
            },
            fontFamily = Body, fontSize = 13.sp, color = Ink.dim, modifier = Modifier.widthIn(max = 560.dp))
        // Playing: Autoplay, intros, the sleep timer.
        Text("Playing", fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = 16.sp, color = Ink.text, modifier = Modifier.padding(top = 8.dp))
        Button("Autoplay next episode: " + if (PlaySettings.autoplay) "on" else "off") { PlaySettings.toggleAutoplay() }
        Button("Skip intros and recaps: " + if (PlaySettings.skipIntros) "on" else "off") { PlaySettings.toggleSkipIntros() }
        Text("Episodes started from the beginning start after the recap and intro, where the intro databases know them. Reaching the credits counts as finished, so Autoplay starts sooner.",
            fontFamily = Body, fontSize = 13.sp, color = Ink.dim, modifier = Modifier.widthIn(max = 560.dp))
        @Suppress("UNUSED_VARIABLE") val sv = SleepArm.version
        Text("Sleep timer: " + app.stremiolite.Sleep.summary(), fontFamily = Body, fontSize = 14.sp, color = Ink.text)
        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            (app.stremiolite.Sleep.CHOICES + app.stremiolite.Sleep.END_OF_THIS).forEach { m ->
                Button(if (m == app.stremiolite.Sleep.END_OF_THIS) "After this one" else app.stremiolite.Sleep.label(m)) { SleepArm.set(m) }
            }
            if (app.stremiolite.Sleep.on) Button("Turn it off") { SleepArm.set(null) }
        }
        Text("Modern uses the same Stremio account, rows and settings as Classic; keep Classic installed alongside it.",
            fontFamily = Body, fontSize = 13.sp, color = Ink.dim, modifier = Modifier.widthIn(max = 560.dp))
        Button("Sign out of Modern", click = onSignOut)
    }
}

@Composable
fun Later(tv: Boolean, title: String, text: String) {
    Column(
        Modifier.fillMaxSize().then(if (tv) Modifier else Modifier.statusBarsPadding())
            .padding(horizontal = if (tv) 40.dp else 20.dp, vertical = if (tv) 36.dp else 16.dp)
            .focusable(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Heading(title, tv)
        Text(text, fontFamily = Body, fontSize = if (tv) 17.sp else 15.sp, color = Ink.dim)
    }
}

@Composable
fun Heading(text: String, tv: Boolean) =
    Text(text, fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = if (tv) 34.sp else 26.sp, color = Ink.text)

@Composable
private fun Info(label: String, value: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(label, fontFamily = Body, fontSize = 14.sp, color = Ink.dim, modifier = Modifier.width(90.dp))
        Text(value, fontFamily = Body, fontSize = 14.sp, color = Ink.text)
    }
}

/** An outlined button that shows the remote's highlight, with an optional icon from the one set. */
@Composable
fun Button(label: String, modifier: Modifier = Modifier, primary: Boolean = false, icon: androidx.compose.ui.graphics.vector.ImageVector? = null, click: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(10.dp)
    val color = if (primary) Ink.onAmber else Ink.text
    Row(
        modifier.heightIn(min = if (primary) 56.dp else 46.dp).clip(shape)
            .background(if (primary) Ink.amber else if (focused) Ink.raised else Color.Transparent)
            .border(if (focused) 3.dp else 1.dp, if (focused) Ink.text else Ink.line, shape)
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = click)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
    ) {
        if (icon != null) Glyph(icon, color, if (primary) 22.dp else 18.dp)
        Text(label, fontFamily = Body, fontWeight = if (primary) FontWeight.SemiBold else FontWeight.Medium, fontSize = if (primary) 17.sp else 15.sp,
            color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
