package app.stremonino.modern

import androidx.compose.material.icons.outlined.PushPin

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
import app.stremiolite.DetailExtras
import app.stremiolite.Trailer
import app.stremiolite.SearchRank
import androidx.compose.material.icons.outlined.EventAvailable
import androidx.compose.material.icons.outlined.ClosedCaption
import app.stremiolite.ForYou
import app.stremiolite.Ratings
import app.stremiolite.AccountLibrary
import app.stremiolite.WhereToWatch
import app.stremiolite.TitleDetails
import app.stremiolite.NextStatus
import app.stremiolite.Video
import app.stremiolite.WatchState
import coil.compose.AsyncImage
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.NotificationsNone
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.List
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ShoppingBasket
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.automirrored.outlined.PlaylistPlay
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.FactCheck
import androidx.compose.material.icons.outlined.HighQuality
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.RemoveCircleOutline
import androidx.compose.material.icons.outlined.Replay
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.VisibilityOff
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * A title's page: its picture and details, one Play best button that says what it will play
 * (resume, next episode, or from the start), and for a show its seasons and episodes on the same page.
 */
@Composable
fun TitleScreen(m: Meta, tv: Boolean, close: () -> Unit, openTitle: (Meta) -> Unit = {}) {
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
        val done = Perf.start("Title page: details")
        // Your AIOMetadata first (as Classic: its details follow your country), then any other add-on.
        ModernPlatform.async({ HomeModel.addonsNow().let { all -> TitleDetails.load(all, HomeModel.metaSource(all, m.type, m.id), m.type, m.id) } }) { r ->
            done()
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
    // Episode scores (TMDB), the whole season in one go, as Classic's season lists.
    var seasonScores by remember(m.id) { mutableStateOf(0) }
    LaunchedEffect(f?.id, shown) {
        val tmdb = Shared.text("tmdbKey")
        val s = shown ?: return@LaunchedEffect
        if (f != null && tmdb.isNotBlank() && f.id.startsWith("tt") && !Ratings.triedSeason(f.id, s))
            ModernPlatform.async({ Ratings.season(tmdb, f.id, s) }) { r -> if (r.getOrNull() == true) seasonScores++ }
    }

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
    // Streams and subtitles are looked for when the page opens, so Play best, Check streams and the
    // Subtitles choice have answers by the time you look: straight away, after a moment on the page
    // (as Classic, so flicking past titles costs nothing), or only when asked (You › Playing).
    val look = PlaySettings.titleLook
    LaunchedEffect(targetWatch?.videoId, look) {
        val w = targetWatch ?: return@LaunchedEffect
        // The same title looked at under 10 minutes ago keeps that answer; older, it looks again.
        val recent = Playback.videoId == w.videoId && System.currentTimeMillis() - Playback.lookedAt < 10 * 60_000L
        val skip = when {
            look == 2 -> "set to only when asked"
            recent -> "looked " + ((System.currentTimeMillis() - Playback.lookedAt) / 60_000) + " min ago"
            Playback.playing() -> "something is playing"
            Autoplay.next != null -> "autoplay is counting down"
            else -> null
        }
        if (skip != null) { app.stremiolite.DebugLog.add("Title page: ${w.name}: no look on opening ($skip)"); return@LaunchedEffect }
        if (look == 1) kotlinx.coroutines.delay(1_500)
        app.stremiolite.DebugLog.add("Title page: ${w.name}: looking for streams" + if (look == 1) " (after a moment)" else "")
        Playback.look(w, fresh = Playback.videoId == w.videoId)
    }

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
                onCheck = { targetWatch?.let { Playback.look(it, fresh = true) } },
                close = close, onPart = openTitle)
        }
        val details: @Composable () -> Unit = { if (f != null) DetailsSection(f, item, tv, openTitle) }
        val epList: LazyListScope.() -> Unit = {
            // The picked episode's own details, as Classic's episode page (they change with the episode).
            if (pick != null && f != null) item(key = "episode") {
                EpisodeDetails(f, pick, episodes, tv) { next -> chosen = next?.id }
            }
            if (episodes.isNotEmpty()) {
                item(key = "seasons") {
                    val seasons = episodes.map { it.season }.distinct()
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(seasons) { s -> Chip("Season $s", s == shown) { season = s } }
                    }
                }
                items(episodes.filter { it.season == shown }, key = { it.id }) { v ->
                    @Suppress("UNUSED_VARIABLE") val sc = seasonScores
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
                Column(Modifier.width(540.dp).fillMaxHeight().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    head()
                    if (episodes.isEmpty()) details()
                }
                LazyColumn(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
                    epList()
                    if (episodes.isNotEmpty()) item(key = "details") { Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { details() } }
                }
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
                item(key = "details") { Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 10.dp)) { details() } }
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
    onPlay: () -> Unit, onFromStart: () -> Unit, onStreams: () -> Unit, onCheck: () -> Unit, close: () -> Unit,
    onPart: (Meta) -> Unit = {},
) {
    Button("Back", icon = Icons.AutoMirrored.Outlined.ArrowBack, click = close)
    if (!tv) Spacer(Modifier.height(110.dp))
    target?.let { t -> Badge(if (picked) "PICKED" + (t.video?.let { " · " + WatchState.label(it) } ?: "") else badge(f!!, t)) }
    Text(f?.name ?: m.name, fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = if (tv) 50.sp else 32.sp,
        lineHeight = if (tv) 54.sp else 36.sp, color = Ink.text)
    if (error.isNotEmpty()) Text(error, fontFamily = Body, fontSize = 14.sp, color = Ink.amber)

    // A film collection: each part is a film of its own, in release order, with its watched mark (as Classic).
    val collection = f != null && f.videos.isNotEmpty() && f.videos.none { it.season > 0 || it.episode > 0 }
    if (collection && f != null) {
        Text("Films in this collection: ${f.videos.size}", fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = 17.sp, color = Ink.text)
        SearchRank.parts(f.videos).forEach { v ->
            val name = v.title.ifEmpty { v.id }
            val seen = Library.info(v.id)?.filmWatched == true
            Button((if (seen) "✓ " else "") + name + (v.released.take(4).takeIf { it.isNotBlank() }?.let { "  ($it)" } ?: ""), Modifier.fillMaxWidth(),
                icon = Icons.Outlined.Movie) { onPart(Meta(v.id, "movie", name, v.released.take(4), "", "", emptyList(), "", poster = Library.poster(v.id))) }
        }
        return
    }
    // Playing (Classic's first lines): Resume / Play best, from the start, Choose a stream, Check streams.
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // Not highlighted once this page has found nothing that opens (Wait: stream is the step then).
        Button(if (f == null || target == null) "Loading…" else playLabel(f, target, item), Modifier.fillMaxWidth().focusRequester(play),
            primary = !Playback.noneOpens(w?.videoId), icon = Icons.Outlined.PlayArrow) {
            if (f != null) onPlay()
        }
        // The other ways to play, as tiles like the rest of the page.
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (target?.kind == WatchState.Kind.RESUME) {
                var sure by remember(target.resumeAt) { mutableStateOf(false) }
                Tile(if (sure) "Yes, start" else "From start", Icons.Outlined.Replay, sure, Modifier.weight(1f)) {
                    if (!sure) sure = true else { sure = false; onFromStart() }
                }
            }
            Tile("Choose stream", Icons.AutoMirrored.Outlined.List, false, Modifier.weight(1f), click = onStreams)
            Tile("Check streams", Icons.Outlined.FactCheck, false, Modifier.weight(1f), click = onCheck)
        }
        // What's happening with this title (finding, playing, "Watched ✓"), even once Play best has moved on to the next episode.
        val mine = Playback.titleId == m.id && Playback.status.isNotEmpty()
        val playing = w != null && Playback.videoId == w.videoId
        // Not looked yet: the last check's result, if there's a fresh one (from any of your devices).
        val known = if (mine) null else (w?.let { NextStatus.of(it.videoId) } ?: NextStatus.of(m.id))
        val line = if (mine) Playback.status + (if (playing) Playback.picked?.let { "  ·  " + it.summary } ?: "" else "")
            else known?.let { s -> "Last check: " + if (s.group == NextStatus.Group.READY) "plays" + s.found.takeIf { it.isNotEmpty() }?.let { " · $it" }.orEmpty() else s.detail }.orEmpty()
        if (line.isNotEmpty()) Text(line, fontFamily = Mono, fontSize = 12.sp, color = Ink.dim, maxLines = 3, overflow = TextOverflow.Ellipsis)
    }
    // Your lists, then waiting, then taking it off what it's on (Classic's next lines).
    QueueButtons(m, f, item, w, tv)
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

private fun playLabel(f: Full, t: WatchState.Target, item: LibraryItems.Info?): String {
    val ep = t.video?.let { " · " + WatchState.label(it) } ?: ""
    val of = item?.duration?.takeIf { it > 0 && t.kind == WatchState.Kind.RESUME }?.let { " of " + PlayOutcome.clock(it) } ?: ""
    return when (t.kind) {
        WatchState.Kind.RESUME -> "Resume$ep from ${PlayOutcome.clock(t.resumeAt)}$of"
        WatchState.Kind.WATCHED -> "Play again$ep"
        else -> "Play best$ep"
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
    val score = Ratings.episodeShort(v.id, Ratings.Config(Ratings.Config.orderOf(Shared.text("ratingsOrder").ifEmpty { null }), Shared.flag("ratingsVotes"), Shared.flag("ratingsPercent")))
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
            val line = listOf(info, score).filter { it.isNotEmpty() }.joinToString("   ")
            if (line.isNotEmpty()) Text(line, fontFamily = Mono, fontSize = if (tv) 12.sp else 11.sp, color = Ink.dim)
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
            Playback.subtitleLine().takeIf { it.isNotEmpty() }?.let { Text(it.replaceFirstChar { c -> c.uppercase() }, fontFamily = Mono, fontSize = 12.sp, color = Ink.dim) }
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
                    StreamRow("${score!!.toInt()}  ${s.summary}", listOf(detail, Playback.warning(s)).filter { it.isNotEmpty() }.joinToString("  "), Playback.picked?.url == s.url) { close(); Playback.play(w, s, startAt) }
                }
                if (out.isNotEmpty()) item(key = "out") { Text("Left out", fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = 15.sp, color = Ink.dim, modifier = Modifier.padding(top = 6.dp)) }
                items(out, key = { "o" + it.first.order }) { (s, _) ->
                    StreamRow(s.summary, Best.whyOut(s), false) { close(); Playback.play(w, s, startAt) }
                }
            }
            Button("Close", Modifier.fillMaxWidth(), icon = Icons.Outlined.Close, click = close)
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
 * Classic's list lines as buttons: the basket, Favourites and Next watch in one row; for a film,
 * "Tell me when a stream is available" and "… a better version appears"; then taking it off
 * watched or Continue watching when it's on them.
 */
@Composable
private fun QueueButtons(m: Meta, f: Full?, item: LibraryItems.Info?, downloadWatch: Watch? = null, tv: Boolean = false) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    @Suppress("UNUSED_VARIABLE") val version = Library.version
    val id = f?.id ?: m.id
    val type = f?.type ?: m.type
    val name = f?.name ?: m.name
    val year = f?.year ?: m.year
    val next = MyQueue.inNext(id)
    val basket = MyQueue.inBasket(id)
    val fav = MyQueue.isFavourite(id)
    val wait = MyQueue.waitingFor(id)
    var note by remember(id) { mutableStateOf("") }
    // A confirmed "Remove from watched" hides the button straight away.
    var unwatched by remember(id) { mutableStateOf(false) }
    var confirmUnwatch by remember(id) { mutableStateOf(false) }
    var confirmOff by remember(id) { mutableStateOf(false) }
    // Your lists as icon tiles: amber with a tick once it's on that list.
    // The start of the journey: Add to basket (checked in the background, then decided in Check out).
    // The main button when nothing is known to play right now; Play best stays first when it does.
    val f0 = Playback.fetch
    val playsNow = NextStatus.of(id)?.group == NextStatus.Group.READY ||
        (Playback.titleId == id && f0 != null && f0.done && app.stremiolite.StreamParse.hasPlayable(f0.found))
    // Check out: coloured with a tick once it's there, like Favourites and Next watch (tap again to take it off).
    @Suppress("UNUSED_VARIABLE") val unused = playsNow
    Button(
        if (basket) "Check out ✓" else "Check out",
        Modifier.fillMaxWidth(), primary = basket, icon = Icons.Outlined.ShoppingBasket,
    ) {
        MyQueue.toggleBasket(id, type, name, year)
        note = if (basket) "Taken off Check out" else "On Check out: its streams are checked, then choose in Basket › Check out"
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Tile("Favourites", Icons.Outlined.FavoriteBorder, fav, Modifier.weight(1f)) {
            MyQueue.toggleFavourite(id, type, name); note = if (fav) "Removed from Favourites" else "Added to Favourites"
        }
        Tile("Next watch", Icons.AutoMirrored.Outlined.PlaylistPlay, next, Modifier.weight(1f)) {
            MyQueue.toggleNext(id, type, name, year); note = if (next) "Removed from Next watch" else "Added to Next watch"
        }
        // Pinned: your priority list in Basket (it stays wherever else it is too).
        val pinned = MyQueue.isPinned(id)
        Tile("Pinned", androidx.compose.material.icons.Icons.Outlined.PushPin, pinned, Modifier.weight(1f)) {
            MyQueue.togglePin(id, type, name, year); note = if (pinned) "Unpinned" else "Pinned: in Basket › Pinned, and its alerts are ones to act on"
        }
    }
    // Your own lists (Morning shows, Evening films…).
    MyListButtons(id, type, name, year) { note = it }
    // Downloads, to watch without internet (phone).
    if (!tv) DownloadButtons(downloadWatch, f)
    // Shared lists (movie nights): add it for everyone on the list to vote on.
    if (!Kids.locked()) SharedListButtons(id, type, name, year) { note = it }
    if (type == "series") {
        val rec = AccountLibrary.raw(app.stremiolite.Following.ID)?.let { runCatching { org.json.JSONObject(it) }.getOrNull() }
        val followed = app.stremiolite.Following.isFollowed(id, AccountLibrary.infos(), rec, Shared.flag("autoFollow"))
        val mode = if (followed) app.stremiolite.Following.mode(rec, id) else ""
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Tile("Follow: episodes", Icons.Outlined.NotificationsActive, mode == app.stremiolite.Following.EPISODES, Modifier.weight(1f)) {
                if (mode == app.stremiolite.Following.EPISODES) { AccountLibrary.put(Account.authKey, app.stremiolite.Following.unfollow(rec, id)); note = "Stopped following $name" }
                else { AccountLibrary.put(Account.authKey, app.stremiolite.Following.follow(rec, id, name, app.stremiolite.Following.EPISODES)); note = "Following: you'll hear about new episodes and seasons" }
            }
            Tile("Follow: seasons", Icons.Outlined.NotificationsNone, mode == app.stremiolite.Following.SEASONS, Modifier.weight(1f)) {
                if (mode == app.stremiolite.Following.SEASONS) { AccountLibrary.put(Account.authKey, app.stremiolite.Following.unfollow(rec, id)); note = "Stopped following $name" }
                else { AccountLibrary.put(Account.authKey, app.stremiolite.Following.follow(rec, id, name, app.stremiolite.Following.SEASONS)); note = "Following: you'll hear when a new season starts" }
            }
        }
    }
    if (type == "movie") {
        val waiting = wait != null && !wait.better
        val better = wait != null && wait.better
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Tile("Wait: stream", Icons.Outlined.Schedule, waiting, Modifier.weight(1f)) {
                // Only for something with no stream that plays (from this page's check, or Check Out's).
                // "Plays" means a stream that really opens (tested), as Wait for better and Check Out use.
                fun go(known: NextStatus.Status?) {
                    val refused = app.stremiolite.CheckOut.cantWaitForStream(known)
                    if (refused != null) { note = refused; return }
                    MyQueue.waitForStream(id, type, name, year); (ctx as? android.app.Activity)?.let { WaitingCheck.ask(it) }
                    note = if (better) "Now waiting for a stream instead of a better version" else "Added to Waiting: it moves to Ready when a stream turns up"
                }
                when {
                    waiting -> { MyQueue.removeWaiting(id); note = "Removed from Waiting" }
                    NextStatus.of(id) != null -> go(NextStatus.of(id))
                    else -> {
                        note = "Checking whether a stream really plays…"
                        ModernPlatform.async({
                            NextStatus.check(HomeModel.addonsNow(), app.stremiolite.NextWatch.Entry(id, type, name, year, ""),
                                tmdbKey = Shared.text("tmdbKey"), region = Shared.text("watchRegion").ifEmpty { "GB" })
                        }) { r -> MyQueue.saveChecks(); go(r.getOrNull()) }
                    }
                }
            }
            Tile("Wait: better", Icons.Outlined.HighQuality, better, Modifier.weight(1f)) {
                val f1 = Playback.fetch
                val nothing = (Playback.titleId == id && f1 != null && f1.done && !app.stremiolite.StreamParse.hasPlayable(f1.found)) ||
                    NextStatus.of(id)?.let { it.group != NextStatus.Group.READY } == true
                if (better) { MyQueue.removeWaiting(id); note = "Removed from Waiting" }
                else if (nothing) note = "Nothing plays yet, so there's nothing to beat: it can only wait for a stream"
                else { note = "Checking what's there now…"; (ctx as? android.app.Activity)?.let { WaitingCheck.ask(it) }; MyQueue.waitForBetter(id, type, name, year) { note = if (it.startsWith("Waiting")) "Added to Waiting: it moves to Ready when a better stream turns up" else it } }
            }
        }
        wait?.let { Text(Queue.waitingLine(it).substringAfter(' '), fontFamily = Mono, fontSize = 12.sp, color = Ink.dim) }
    }
    val watchedFilm = type == "movie" && item?.filmWatched == true && !unwatched
    val going = item?.continuing == true && item.offset > 1
    if (watchedFilm || going) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (watchedFilm) Tile(if (confirmUnwatch) "Yes, remove" else "Not watched", Icons.Outlined.VisibilityOff, confirmUnwatch, Modifier.weight(1f)) {
            if (!confirmUnwatch) { confirmUnwatch = true; note = "Take ${name} off watched? Press again to confirm." }
            else {
                confirmUnwatch = false; unwatched = true
                MyQueue.removeWatched(Queue.Item(id, type, name, year, "", id)) { note = it }
            }
        }
        if (going) Tile(if (confirmOff) "Yes, remove" else "Off Continue", Icons.Outlined.RemoveCircleOutline, confirmOff, Modifier.weight(1f)) {
            if (!confirmOff) { confirmOff = true; note = "Take ${name} off Continue watching? Press again to confirm." }
            else { confirmOff = false; MyQueue.removeFromContinue(id); note = "Removed from Continue watching" }
        }
    }
    if (note.isNotEmpty()) Text(note, fontFamily = Mono, fontSize = 12.sp, color = Ink.amber)
}

// ── Details: your history with it, then everything about it (Classic's lines below the lists) ──

@Composable
private fun DetailsSection(f: Full, item: LibraryItems.Info?, tv: Boolean, openTitle: (Meta) -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val tmdb = Shared.text("tmdbKey")
    val mdb = Shared.text("mdblistKey")
    val region = Shared.text("watchRegion").ifEmpty { "GB" }
    var scores by remember(f.id) { mutableStateOf(Ratings.known(f.id)) }
    var ages by remember(f.id) { mutableStateOf(0) }
    var where by remember(f.id) { mutableStateOf<WhereToWatch.Info?>(null) }
    var whereNote by remember(f.id) { mutableStateOf(if (tmdb.isBlank()) "" else "Looking it up…") }
    var similar by remember(f.id) { mutableStateOf(ForYou.knownSimilar(f.id)) }
    LaunchedEffect(f.id) {
        if (mdb.isNotBlank() && f.id.startsWith("tt") && scores == null)
            ModernPlatform.async({ Ratings.load(mdb, f.type, f.id) }) { r -> r.getOrNull()?.let { scores = it } }
        if (tmdb.isNotBlank() && (f.type == "movie" || f.type == "series")) {
            ModernPlatform.async({ WhereToWatch.load(tmdb, f.type, f.id, f.imdbUrl, region) }) { r ->
                r.onSuccess { where = it; whereNote = "" }.onFailure { whereNote = "Couldn't look it up: " + Http.describe(it) }
            }
            // Your country's age rating when the details have none (before MDBList's US one).
            if (f.certification.isBlank()) ModernPlatform.async({ app.stremiolite.AgeRatings.fetch(tmdb, region, f.type, f.id); app.stremiolite.AgeRatings.save() }) { ages++ }
            if (similar == null) ModernPlatform.async({ ForYou.findSimilar(tmdb, f.type, f.id, f.name) }) { r -> similar = r.getOrNull() ?: emptyList() }
        }
    }
    fun browse(url: String) = runCatching { ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url))) }

    val history = DetailExtras.history(item)
    if (history.isNotEmpty()) {
        Section("Your history")
        history.forEach { (k, v) -> InfoLine(k, v) }
    }
    Section("Details")
    val isShow = f.type != "movie" && f.videos.any { it.season > 0 || it.episode > 0 }
    InfoLine("Type", if (isShow) "Series" else if (f.type == "movie") "Film" else f.type)
    if (f.year.isNotBlank()) InfoLine("Year", f.year)
    val sc = scores
    // In the order (and style) you chose in Settings › Ratings.
    val cfg = Ratings.Config(Ratings.Config.orderOf(Shared.text("ratingsOrder").ifEmpty { null }), Shared.flag("ratingsVotes"), Shared.flag("ratingsPercent"))
    // One per line, as Classic.
    if (sc != null && (sc.scores.isNotEmpty() || sc.overall > 0)) Ratings.lines(sc, cfg, 1).forEachIndexed { n, l -> InfoLine(if (n == 0) "Ratings" else "", l) }
    else if (f.rating.isNotBlank()) InfoLine("IMDb rating", "★ ${f.rating}")
    @Suppress("UNUSED_VARIABLE") val a = ages
    Ratings.ageLine(f.certification, sc, f.id).takeIf { it.isNotEmpty() }?.let { InfoLine("Age rating", it) }
    if (f.runtime.isNotBlank()) InfoLine("Runtime", hoursMinutes(f.runtime))
    if (f.genres.isNotEmpty()) InfoLine("Genres", f.genres.joinToString(", "))
    if (f.director.isNotEmpty()) InfoLine("Director", f.director.take(3).joinToString(", "))
    if (f.cast.isNotEmpty()) InfoLine("Cast", f.cast.take(4).joinToString(", "))
    DetailExtras.facts(f, DetailExtras.today()).filter { it.first != "Age rating" }.forEach { (k, v) -> InfoLine(k, v) }
    var trailerNote by remember(f.id) { mutableStateOf("") }
    val canTrailer = f.trailerUrl.isNotBlank() || tmdb.isNotBlank()
    // Not out yet: put its release day in the phone's calendar (as Classic).
    val outDay = f.releasedDay.takeIf { f.type == "movie" && it.length >= 10 && it > DetailExtras.today() }
    if (f.imdbUrl.isNotBlank() || canTrailer || outDay != null) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (f.imdbUrl.isNotBlank()) Tile("IMDb page", Icons.AutoMirrored.Outlined.OpenInNew, false, Modifier.weight(1f)) { browse(f.imdbUrl) }
        if (canTrailer) Tile("Trailer", Icons.Outlined.Movie, false, Modifier.weight(1f)) {
            fun open(url: String) = browse(Trailer.youtubeId(url)?.let { "https://www.youtube.com/watch?v=$it" } ?: url)
            if (f.trailerUrl.isNotBlank()) open(f.trailerUrl)
            else {
                // The add-on has none: look it up (TMDB), as Classic does.
                trailerNote = "Finding the trailer…"
                ModernPlatform.async({ Trailer.fromTmdb(tmdb, f.type, f.id) }) { r ->
                    val url = r.getOrNull()
                    if (url == null) trailerNote = "No trailer found for ${f.name}" else { trailerNote = ""; open(url) }
                }
            }
        }
        if (outDay != null) Tile("Add to calendar", Icons.Outlined.EventAvailable, false, Modifier.weight(1f)) {
            runCatching {
                val day = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }.parse(outDay.take(10))!!.time
                ctx.startActivity(
                    android.content.Intent(android.content.Intent.ACTION_INSERT).setData(android.provider.CalendarContract.Events.CONTENT_URI)
                        .putExtra(android.provider.CalendarContract.Events.TITLE, "${f.name} out")
                        .putExtra(android.provider.CalendarContract.Events.DESCRIPTION, "Stremonino: ${f.name}")
                        .putExtra(android.provider.CalendarContract.EXTRA_EVENT_ALL_DAY, true)
                        .putExtra(android.provider.CalendarContract.EXTRA_EVENT_BEGIN_TIME, day)
                        .putExtra(android.provider.CalendarContract.EXTRA_EVENT_END_TIME, day + 86_400_000L),
                )
            }.onFailure { trailerNote = "No calendar app to add it to" }
        }
    }
    if (trailerNote.isNotEmpty()) Text(trailerNote, fontFamily = Mono, fontSize = 12.sp, color = Ink.amber)

    if (f.type == "movie" || f.type == "series") {
        Section("Where to watch (${WhereToWatch.regionName(region)})")
        val w = where
        when {
            tmdb.isBlank() -> Text("Add a TMDB key to see this (Classic: Settings › Where to watch).", fontFamily = Body, fontSize = 13.sp, color = Ink.dim)
            w == null -> Text(whereNote, fontFamily = Body, fontSize = 13.sp, color = Ink.dim)
            else -> {
                w.released.forEach { (k, v) -> InfoLine(k, v) }
                listOf("Included with" to w.included, "Free" to w.free, "Rent" to w.rent, "Buy" to w.buy).forEach { (label, names) ->
                    if (names.isNotEmpty()) InfoLine(label, names.joinToString(", "))
                }
                if (w.included.isEmpty() && w.free.isEmpty() && w.rent.isEmpty() && w.buy.isEmpty())
                    Text("Not on any ${WhereToWatch.regionName(region)} service just now.", fontFamily = Body, fontSize = 13.sp, color = Ink.dim)
                if (w.link.isNotBlank()) Button("All the options", Modifier.fillMaxWidth(), icon = Icons.AutoMirrored.Outlined.OpenInNew) { browse(w.link) }
                Text("Where-to-watch data from JustWatch, via TMDB.", fontFamily = Body, fontSize = 11.sp, color = Ink.dim)
            }
        }
    }

    if (f.description.isNotBlank()) {
        Section("About")
        Text(f.description, fontFamily = Body, fontSize = if (tv) 16.sp else 15.sp, lineHeight = if (tv) 24.sp else 22.sp, color = Ink.text)
    }
    InfoLine("Details from", f.source)

    val more = similar
    if (tmdb.isNotBlank() && (f.type == "movie" || f.type == "series")) {
        Section("More like this")
        when {
            more == null -> Text("Finding similar titles…", fontFamily = Body, fontSize = 13.sp, color = Ink.dim)
            more.isEmpty() -> Text("Nothing similar found.", fontFamily = Body, fontSize = 13.sp, color = Ink.dim)
            else -> LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                items(more.distinctBy { it.id }, key = { it.id }) { p ->
                    val mm = Meta(p.id, p.type, p.name, p.year, "", "", emptyList(), "", poster = Library.poster(p.id))
                    Poster(mm, tv) { openTitle(mm) }
                }
            }
        }
    }
}

@Composable
private fun Section(title: String) {
    Text(title, fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = 17.sp, color = Ink.text, modifier = Modifier.padding(top = 14.dp))
}

/** "Runtime    1h48min": a label and its value, lined up like Classic's. */
@Composable
private fun InfoLine(label: String, value: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(label, fontFamily = Body, fontSize = 13.sp, color = Ink.dim, modifier = Modifier.width(110.dp))
        Text(value, fontFamily = Body, fontSize = 13.sp, color = Ink.text, modifier = Modifier.weight(1f))
    }
}

/** An icon above a short word; filled amber with a tick once it's on (on a list, waiting). */
@Composable
internal fun Tile(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, on: Boolean, modifier: Modifier, click: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(12.dp)
    val color = if (on) Ink.onAmber else Ink.text
    Column(
        modifier.heightIn(min = 64.dp).clip(shape)
            .background(if (on) Ink.amber else if (focused) Ink.raised else Color.Transparent)
            .border(if (focused) 3.dp else 1.dp, if (focused) Ink.text else if (on) Ink.amber else Ink.line, shape)
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = click)
            .padding(horizontal = 6.dp, vertical = 9.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterVertically),
    ) {
        Box {
            Glyph(icon, color, 22.dp)
            if (on) Box(Modifier.align(Alignment.TopEnd).padding(start = 18.dp).clip(RoundedCornerShape(8.dp)).background(Ink.onAmber)) {
                Glyph(Icons.Outlined.Check, Ink.amber, 11.dp)
            }
        }
        Text(label, fontFamily = Body, fontWeight = FontWeight.Medium, fontSize = 13.sp, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** "109 min" → "1h49min", as Classic shows it; anything else as it is. */
fun hoursMinutes(r: String): String {
    val m = Regex("""^\s*(\d+)\s*(min|mins|m)?\s*$""", RegexOption.IGNORE_CASE).find(r)?.groupValues?.get(1)?.toIntOrNull() ?: return r
    return if (m >= 60) "${m / 60}h" + (if (m % 60 > 0) "${m % 60}min" else "") else "${m}min"
}

/**
 * The picked episode's own page part, as Classic's: its name, season and episode, release date,
 * rating (TMDB), what happens, and the next episode (picking it changes all of this).
 */
@Composable
private fun EpisodeDetails(f: Full, v: Video, episodes: List<Video>, tv: Boolean, pickNext: (Video?) -> Unit) {
    val cfg = Ratings.Config(Ratings.Config.orderOf(Shared.text("ratingsOrder").ifEmpty { null }), Shared.flag("ratingsVotes"), Shared.flag("ratingsPercent"))
    var score by remember(v.id) { mutableStateOf(Ratings.knownEpisode(v.id)) }
    LaunchedEffect(v.id) {
        val tmdb = Shared.text("tmdbKey")
        if (score == null && tmdb.isNotBlank() && !Ratings.triedEpisode(v.id))
            ModernPlatform.async({ Ratings.episode(tmdb, v.id) }) { r -> score = r.getOrNull() }
    }
    val i = episodes.indexOfFirst { it.id == v.id }
    val next = episodes.getOrNull(i + 1)
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Ink.raised).border(1.dp, Ink.line, RoundedCornerShape(12.dp)).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(WatchState.label(v) + "  " + v.title.ifBlank { "Episode ${v.episode}" }, fontFamily = Display, fontWeight = FontWeight.Bold,
            fontSize = if (tv) 20.sp else 17.sp, color = Ink.text)
        InfoLine("Episode", "Season ${v.season}, episode ${v.episode}")
        if (v.released.length >= 10) InfoLine("Released", MetaParse.niceDate(v.released))
        score?.let { InfoLine("Rating", Ratings.episodeLine(it, cfg)) }
        if (v.overview.isNotBlank()) Text(v.overview, fontFamily = Body, fontSize = 14.sp, color = Ink.text)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (next != null) Button("Next: " + WatchState.label(next) + "  " + next.title.ifBlank { "Episode ${next.episode}" }, Modifier.weight(1f)) { pickNext(next) }
            Button("Back to the show") { pickNext(null) }
        }
    }
}

