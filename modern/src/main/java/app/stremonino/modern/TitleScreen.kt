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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.stremiolite.Best
import app.stremiolite.Full
import app.stremiolite.Http
import app.stremiolite.LibraryItems
import app.stremiolite.Meta
import app.stremiolite.MetaParse
import app.stremiolite.PlayOutcome
import app.stremiolite.Queue
import app.stremiolite.TitleDetails
import app.stremiolite.Video
import app.stremiolite.WatchState
import coil.compose.AsyncImage
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * A title's page: its picture and details, one Play best button that says what it will play
 * (resume, next episode, or from the start), and for a show its seasons and episodes on the same page.
 */
@Composable
fun TitleScreen(m: Meta, tv: Boolean, close: () -> Unit) {
    var full by remember(m.id) { mutableStateOf<Full?>(null) }
    var error by remember(m.id) { mutableStateOf("") }
    var panel by remember(m.id) { mutableStateOf(false) }
    var season by remember(m.id) { mutableStateOf<Int?>(null) }
    // An episode picked from the list: Play best plays that one (tapping an episode never plays it straight away).
    var chosen by remember(m.id) { mutableStateOf<String?>(null) }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    LaunchedEffect(m.id) {
        Library.pull()
        ModernPlatform.async({ TitleDetails.load(HomeModel.addonsNow(), null, m.type, m.id) }) { r ->
            r.onSuccess { full = it }.onFailure { error = "Couldn't load this title: " + Http.describe(it) }
        }
    }
    val version = Library.version
    val item = remember(version, m.id) { Library.info(m.id) }
    val today = remember { SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()) }
    val f = full
    val watched = f?.let { WatchState.watched(it, item) } ?: emptySet()
    val episodes = f?.let { WatchState.episodes(it) } ?: emptyList()
    val pick = chosen?.let { id -> episodes.firstOrNull { it.id == id } }
    val target = if (pick != null) {
        val at = WatchState.resumeAt(item, pick.id)
        WatchState.Target(pick, when { at > 0 -> WatchState.Kind.RESUME; pick.id in watched -> WatchState.Kind.WATCHED; else -> WatchState.Kind.NEXT }, at)
    } else f?.let { WatchState.target(it, item, today) }
    // Once the picked episode is watched, Play best goes back to choosing the next one itself.
    LaunchedEffect(Playback.status) { if (Playback.titleId == m.id && Playback.status.startsWith("Watched")) chosen = null }
    val shown = season ?: target?.video?.season ?: episodes.firstOrNull()?.season

    fun watchFor(v: Video?): Watch? {
        val t = f ?: return null
        val series = t.type != "movie" && v != null
        return Watch(
            id = t.id, type = t.type, name = t.name, videoId = v?.id ?: t.id,
            label = if (series) WatchState.label(v!!) else "",
            runtime = t.runtime.ifBlank { m.runtime },
            nextVideoId = if (series) WatchState.nextAfter(t, v!!.id, "9999-12-31")?.id else null,
            videoIds = if (series) MetaParse.stremioOrder(t) else emptyList(),
        )
    }
    val targetWatch = watchFor(target?.video)

    BackHandler(enabled = panel) { panel = false }
    val play = remember { FocusRequester() }
    LaunchedEffect(f != null) { if (tv && f != null) runCatching { play.requestFocus() } }

    Box(Modifier.fillMaxSize().background(Ink.ground)) {
        Backdrop(f?.background?.ifEmpty { null } ?: m.background.ifEmpty { f?.poster ?: m.poster }, tv)

        val head: @Composable () -> Unit = {
            Heads(m, f, item, target, pick != null, error, tv, play, targetWatch,
                onPlay = { targetWatch?.let { Playback.playBest(it, target?.resumeAt ?: 0) } },
                onFromStart = { targetWatch?.let { Playback.playBest(it, 0) } },
                onStreams = { targetWatch?.let { Playback.look(it); panel = true } },
                close = close)
        }
        val epList: LazyListScope.() -> Unit = {
            if (episodes.isNotEmpty()) {
                item(key = "seasons") {
                    val seasons = episodes.map { it.season }.distinct()
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(seasons) { s -> Chip("Season $s", s == shown) { season = s } }
                    }
                }
                items(episodes.filter { it.season == shown }, key = { it.id }) { v ->
                    EpisodeRow(v, tv, today, watched, item, target?.video?.id == v.id) {
                        // Picks it: Play best (at the top) now says this episode. Press it to play.
                        chosen = v.id
                        if (tv) runCatching { play.requestFocus() } else scope.launch { listState.animateScrollToItem(0) }
                    }
                }
            }
        }

        if (tv) {
            Row(Modifier.fillMaxSize().padding(horizontal = 56.dp, vertical = 44.dp), horizontalArrangement = Arrangement.spacedBy(48.dp)) {
                Column(Modifier.width(540.dp).fillMaxHeight().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) { head() }
                LazyColumn(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 24.dp)) { epList() }
            }
        } else {
            LazyColumn(
                Modifier.fillMaxSize().statusBarsPadding(),
                state = listState,
                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item(key = "head") { Column(verticalArrangement = Arrangement.spacedBy(14.dp)) { head() } }
                epList()
            }
        }

        if (panel && targetWatch != null) {
            StreamPanel(targetWatch, target?.resumeAt ?: 0, tv) { panel = false }
        }
    }
}

/** The backdrop, fading into the page so text over it stays readable. */
@Composable
private fun Backdrop(url: String?, tv: Boolean) {
    if (url.isNullOrEmpty()) return
    val h = if (tv) 720.dp else 340.dp
    Box(Modifier.fillMaxWidth().height(h)) {
        AsyncImage(model = url, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        Box(
            Modifier.fillMaxSize().background(
                if (tv) Brush.horizontalGradient(0f to Color(0xF20E0B07), 0.55f to Color(0xCC0E0B07), 1f to Color(0x660E0B07))
                else Brush.verticalGradient(0f to Color(0x660E0B07), 0.6f to Color(0xB30E0B07), 1f to Ink.ground),
            ),
        )
        if (tv) Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.6f to Color.Transparent, 1f to Ink.ground)))
    }
}

@Composable
private fun Heads(
    m: Meta, f: Full?, item: LibraryItems.Info?, target: WatchState.Target?, picked: Boolean, error: String, tv: Boolean,
    play: FocusRequester, w: Watch?,
    onPlay: () -> Unit, onFromStart: () -> Unit, onStreams: () -> Unit, close: () -> Unit,
) {
    Button("◄ Back", click = close)
    if (!tv) Spacer(Modifier.height(110.dp))
    target?.let { t -> Badge(if (picked) "PICKED" + (t.video?.let { " · " + WatchState.label(it) } ?: "") else badge(f!!, t)) }
    Text(f?.name ?: m.name, fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = if (tv) 50.sp else 32.sp,
        lineHeight = if (tv) 54.sp else 36.sp, color = Ink.text)
    val facts = listOf(
        f?.year ?: m.year, f?.runtime ?: m.runtime, f?.certification ?: "",
        (f?.rating ?: m.rating).takeIf { it.isNotEmpty() }?.let { "IMDb $it" } ?: "",
        (f?.genres ?: m.genres).take(3).joinToString(", "), f?.statusText ?: "",
    ).filter { it.isNotBlank() }.joinToString("  ·  ")
    if (facts.isNotEmpty()) Text(facts, fontFamily = Body, fontSize = if (tv) 16.sp else 13.sp, color = Ink.dim)
    if (error.isNotEmpty()) Text(error, fontFamily = Body, fontSize = 14.sp, color = Ink.amber)

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Button(if (f == null || target == null) "Loading…" else playLabel(f, target), Modifier.fillMaxWidth().focusRequester(play), primary = true) {
            if (f != null) onPlay()
        }
        // What's happening with this title (finding, playing, "Watched ✓"), even once Play best has moved on to the next episode.
        val mine = Playback.titleId == m.id && Playback.status.isNotEmpty()
        val playing = w != null && Playback.videoId == w.videoId
        val line = when {
            mine -> Playback.status + (if (playing) Playback.picked?.let { "  ·  " + it.summary } ?: "" else "")
            target?.kind == WatchState.Kind.RESUME && item != null && item.duration > 0 ->
                PlayOutcome.clock(target.resumeAt) + " of " + PlayOutcome.clock(item.duration) + " watched"
            else -> ""
        }
        if (line.isNotEmpty()) Text(line, fontFamily = Mono, fontSize = 12.sp, color = Ink.dim, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (target?.kind == WatchState.Kind.RESUME) Button("From the start", Modifier.weight(1f), click = onFromStart)
        Button("Streams & why", Modifier.weight(1f), click = onStreams)
    }
    QueueButtons(m, f)
    val about = f?.description?.ifBlank { null } ?: m.description
    if (about.isNotBlank()) Text(about, fontFamily = Body, fontSize = if (tv) 16.sp else 15.sp, lineHeight = if (tv) 24.sp else 22.sp,
        color = Ink.text, maxLines = if (tv) 6 else 10, overflow = TextOverflow.Ellipsis)
    if (f != null && f.type != "movie" && WatchState.episodes(f).isNotEmpty()) {
        Text("Episodes", fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = if (tv) 22.sp else 18.sp, color = Ink.text,
            modifier = Modifier.padding(top = 6.dp))
    }
}

private fun badge(f: Full, t: WatchState.Target): String {
    val ep = t.video?.let { " · " + WatchState.label(it) } ?: ""
    return when (t.kind) {
        WatchState.Kind.RESUME -> "CONTINUE$ep"
        WatchState.Kind.NEXT -> "NEXT UP$ep"
        WatchState.Kind.WATCHED -> if (f.type == "movie") "WATCHED ✓" else "ALL WATCHED ✓"
        WatchState.Kind.START -> if (f.type == "movie") "FILM" else "START$ep"
    }
}

private fun playLabel(f: Full, t: WatchState.Target): String {
    val ep = t.video?.let { " · " + WatchState.label(it) } ?: ""
    return when (t.kind) {
        WatchState.Kind.RESUME -> "► Resume$ep from ${PlayOutcome.clock(t.resumeAt)}"
        WatchState.Kind.WATCHED -> "► Play again$ep"
        else -> "► Play best$ep"
    }
}

@Composable
private fun Badge(text: String) {
    Text(text, fontFamily = Mono, fontSize = 11.sp, color = Ink.onAmber,
        modifier = Modifier.clip(RoundedCornerShape(4.dp)).background(Ink.amber).padding(horizontal = 7.dp, vertical = 3.dp))
}

@Composable
private fun Chip(label: String, on: Boolean, click: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(20.dp)
    Box(
        Modifier.heightIn(min = 40.dp).clip(shape)
            .background(if (on) Ink.text else Color.Transparent)
            .border(if (focused) 3.dp else 1.dp, if (focused) Ink.amber else Ink.line, shape)
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = click).padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, fontFamily = Body, fontWeight = FontWeight.Medium, fontSize = 14.sp, color = if (on) Ink.onAmber else Ink.dim)
    }
}

@Composable
private fun EpisodeRow(v: Video, tv: Boolean, today: String, watched: Set<String>, item: LibraryItems.Info?, isTarget: Boolean, click: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(10.dp)
    val aired = WatchState.aired(v, today)
    val progress = WatchState.progress(item, v.id)
    val seen = v.id in watched
    val info = when {
        !aired -> "airs " + MetaParse.niceDate(v.released)
        progress != null -> PlayOutcome.clock((item!!.duration - WatchState.resumeAt(item, v.id)).coerceAtLeast(0)) + " left"
        seen -> "watched"
        isTarget -> "next up"
        v.released.length >= 10 -> MetaParse.niceDate(v.released)
        else -> ""
    }
    val mark = when { isTarget -> "►"; seen -> "✓"; !aired -> "○"; else -> "" }
    Row(
        Modifier.fillMaxWidth().clip(shape)
            .background(if (isTarget) Color(0xFF2A1F0C) else if (focused) Ink.raised else Color.Transparent)
            .border(if (focused) 3.dp else 1.dp, if (focused) Ink.text else if (isTarget) Ink.amber else Color.Transparent, shape)
            .onFocusChanged { focused = it.isFocused }
            .clickable(enabled = aired, onClick = click)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("E${v.episode}  ${v.title.ifBlank { "Episode ${v.episode}" }}", fontFamily = Body, fontWeight = FontWeight.SemiBold,
                fontSize = if (tv) 17.sp else 14.sp, color = if (aired) Ink.text else Ink.dim, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (info.isNotEmpty()) Text(info, fontFamily = Mono, fontSize = if (tv) 12.sp else 11.sp, color = Ink.dim)
            if (progress != null) {
                Box(Modifier.fillMaxWidth().height(3.dp).background(Ink.line)) {
                    Box(Modifier.fillMaxWidth(progress).height(3.dp).background(Ink.amber))
                }
            }
        }
        Text(mark, fontFamily = Mono, fontSize = if (tv) 16.sp else 13.sp, color = Ink.amber, modifier = Modifier.width(22.dp))
    }
}

/**
 * Every stream found for this film or episode, best first, with why: the add-ons that answered,
 * whether the fail-safe was needed, the binge match, and a reason for each one left out.
 */
@Composable
private fun StreamPanel(w: Watch, startAt: Long, tv: Boolean, close: () -> Unit) {
    @Suppress("UNUSED_VARIABLE") val tick = Playback.answers
    val f = Playback.fetch
    val ranked = Playback.ranked()
    val prefer = Playback.prefer
    Box(Modifier.fillMaxSize().background(Color(0xB3000000))) {
        Column(
            Modifier.align(if (tv) Alignment.CenterEnd else Alignment.BottomCenter)
                .then(if (tv) Modifier.width(620.dp).fillMaxHeight() else Modifier.fillMaxWidth().heightIn(max = 640.dp))
                .clip(if (tv) RoundedCornerShape(0.dp) else RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
                .background(Color(0xFF15110B))
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("Streams · ${w.label.ifEmpty { w.name }}", fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = 20.sp, color = Ink.text)
            val head = when {
                f == null -> "Not looked yet."
                !f.done -> "Finding… ${f.found.size} so far"
                else -> "${f.found.size} found from ${f.addons.size} add-on${if (f.addons.size == 1) "" else "s"} in ${Playback.seconds()} s"
            }
            Text(head, fontFamily = Mono, fontSize = 12.sp, color = Ink.dim)
            f?.failsafeLine()?.let { Text(it, fontFamily = Body, fontSize = 13.sp, color = Ink.amber) }
            f?.notes?.toList()?.forEach { Text("Problem: $it", fontFamily = Body, fontSize = 12.sp, color = Ink.dim) }
            prefer?.let { p ->
                val last = listOf(p.group.ifEmpty { "group not shown" }, p.quality.trim(), p.source).filter { it.isNotBlank() }.joinToString(" · ")
                Text("Binge: last episode was $last", fontFamily = Body, fontSize = 13.sp, color = Ink.text)
            }
            LazyColumn(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val good = ranked.filter { it.second != null }
                val out = ranked.filter { it.second == null }
                items(good, key = { "g" + it.first.order }) { (s, score) ->
                    val same = prefer != null && prefer.group.isNotEmpty() && s.group == prefer.group
                    val detail = listOf(s.addon, s.group, if (same) "= last release" else "", if (Playback.picked?.url == s.url) "◄ picked" else "")
                        .filter { it.isNotEmpty() }.joinToString(" · ")
                    StreamRow("${score!!.toInt()}  ${s.summary}", detail, Playback.picked?.url == s.url) { close(); Playback.play(w, s, startAt) }
                }
                if (out.isNotEmpty()) item(key = "out") { Text("Left out", fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = 15.sp, color = Ink.dim, modifier = Modifier.padding(top = 6.dp)) }
                items(out, key = { "o" + it.first.order }) { (s, _) ->
                    StreamRow(s.summary, Best.whyOut(s), false) { close(); Playback.play(w, s, startAt) }
                }
            }
            Button("Close", Modifier.fillMaxWidth(), click = close)
        }
    }
}

@Composable
private fun StreamRow(text: String, detail: String, picked: Boolean, click: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(10.dp)
    Column(
        Modifier.fillMaxWidth().clip(shape)
            .background(if (picked) Color(0xFF2A1F0C) else if (focused) Ink.raised else Color.Transparent)
            .border(if (focused) 3.dp else 1.dp, if (focused) Ink.text else if (picked) Ink.amber else Ink.line, shape)
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = click)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Text(text, fontFamily = Body, fontWeight = FontWeight.Medium, fontSize = 13.sp, color = Ink.text)
        if (detail.isNotEmpty()) Text(detail, fontFamily = Mono, fontSize = 11.sp, color = Ink.dim)
    }
}

/**
 * Where this title sits in your queue, with one tap to change it: Next watch, the basket, and
 * waiting (for a first stream, or for a better version once there is one).
 */
@Composable
private fun QueueButtons(m: Meta, f: Full?) {
    @Suppress("UNUSED_VARIABLE") val version = Library.version
    val id = f?.id ?: m.id
    val type = f?.type ?: m.type
    val name = f?.name ?: m.name
    val year = f?.year ?: m.year
    val next = MyQueue.inNext(id)
    val basket = MyQueue.inBasket(id)
    val wait = MyQueue.waitingFor(id)
    var note by remember(id) { mutableStateOf("") }
    // Streams already found for this title: waiting is then for a better version.
    val fetch = Playback.fetch
    val found = Playback.titleId == id && fetch != null && fetch.done && fetch.found.isNotEmpty()
    val fav = MyQueue.isFavourite(id)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(if (next) "✓ Next watch" else "+ Next watch", Modifier.weight(1f)) { MyQueue.toggleNext(id, type, name, year) }
        Button(if (basket) "✓ Basket" else "+ Basket", Modifier.weight(1f)) { MyQueue.toggleBasket(id, type, name, year) }
    }
    Button(if (fav) "♡ In Favourites ✓" else "♡ Add to Favourites", Modifier.fillMaxWidth()) { MyQueue.toggleFavourite(id, type, name) }
    if (type == "movie") {
        val label = when {
            wait != null && wait.better -> "◇ Waiting for better ✓"
            wait != null -> "◷ Waiting ✓"
            found -> "◇ Tell me about a better version"
            else -> "◷ Tell me when it's available"
        }
        Button(label, Modifier.fillMaxWidth()) {
            when {
                wait != null -> { MyQueue.removeWaiting(id); note = "No longer waiting" }
                found -> { note = "Noting what plays now…"; MyQueue.waitForBetter(id, type, name, year) { note = it } }
                else -> { MyQueue.waitForStream(id, type, name, year); note = "Waiting: you'll see it in Ready when a stream turns up" }
            }
        }
        wait?.let { Text(Queue.waitingLine(it), fontFamily = Mono, fontSize = 11.sp, color = Ink.dim) }
    }
    if (note.isNotEmpty()) Text(note, fontFamily = Mono, fontSize = 11.sp, color = Ink.amber)
}
