package app.stremonino.modern

import androidx.compose.foundation.layout.offset
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material.icons.outlined.ThumbDown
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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.ShoppingCartCheckout
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.ui.text.withStyle
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.focus.focusProperties
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.animateContentSize
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.animation.togetherWith
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.blur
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
import androidx.compose.material.icons.outlined.StarBorder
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
 * A title's page. At the top: its name, facts and story, one Play best button that says what it will
 * play (with how the look for streams is going under it), and five round actions: Basket, Favourite,
 * Lists, Trailer and More. A show's episodes follow; on a TV the streams follow as a row of their own
 * (on a phone, "Other streams ›" opens them). Details are below.
 */
@Composable
fun TitleScreen(m: Meta, tv: Boolean, close: () -> Unit, openTitle: (Meta) -> Unit = {}, showing: () -> Boolean = { true }) {
    var full by remember(m.id) { mutableStateOf<Full?>(null) }
    var error by remember(m.id) { mutableStateOf("") }
    var panel by remember(m.id) { mutableStateOf(false) }
    var season by remember(m.id) { mutableStateOf<Int?>(null) }
    // An episode picked from the list: Play best plays that one (picking an episode never plays it straight away).
    var chosen by remember(m.id) { mutableStateOf<String?>(null) }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    LaunchedEffect(m.id) {
        Library.pull()
        val done = Perf.start("Title page: details")
        // Your AIOMetadata first (as Classic: its details follow your country), then any other add-on.
        // On a TV, Cinemeta's story too: the page uses the shorter one (more room on one screen).
        ModernPlatform.async({ TitleDetails.cinemetaStory(HomeModel.addonsNow(), m.type, m.id) }) { r -> r.getOrNull()?.let { TitleTv.story[m.id] = it } }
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
    val collection = f != null && f.videos.isNotEmpty() && f.videos.none { it.season > 0 || it.episode > 0 }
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
    // Streams and subtitles are looked for when the page opens, so Play best's line and the streams
    // have answers by the time you look: straight away, after a moment on the page (as Classic, so
    // flicking past titles costs nothing), or only when asked (You › Playing).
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

    val play = remember { FocusRequester() }
    // A TV: the page's rows top to bottom and the place in each; every arrow press is decided from this.
    val nav = remember(m.id) { TitleNav() }
    // Basket's Tonight: Play best was pressed there, so play as soon as the page knows what that is.
    LaunchedEffect(targetWatch?.videoId) {
        val w = targetWatch ?: return@LaunchedEffect
        if (TitleAuto.play == m.id) { TitleAuto.play = null; Playback.playBest(w, target?.resumeAt ?: 0) }
    }
    // On a TV, once you're down in the episodes, the top describes the lit episode instead of the show.
    var lit by remember(m.id) { mutableStateOf<Video?>(null) }
    // Down in the seasons, episodes or More like this: the top shrinks so they have the room.
    val inEpisodes = tv && (nav.at == Zone.CHIPS || nav.at == Zone.EPISODES || nav.at == Zone.LIKES)
    var episodeMenu by remember(m.id) { mutableStateOf<Video?>(null) }
    var storyCut by remember(m.id) { mutableStateOf(false) }
    LaunchedEffect(m.id) { TitleTv.storyOpen = false; runCatching { app.stremiolite.Events.add("title", m.id) } }
    androidx.activity.compose.BackHandler(enabled = tv && TitleTv.storyOpen) { TitleTv.storyOpen = false }
    // Back up to the full top, the remote on Play best (it's hidden while you're in the episodes).
    val toPlay: () -> Unit = {
        lit = null
        nav.go?.invoke(Zone.PLAY)
    }
    val pickEpisode: (Video) -> Unit = { v ->
        // Picks it: Play best (at the top) now says this episode. Press it to play.
        chosen = v.id
        if (tv) toPlay() else scope.launch { listState.animateScrollToItem(0) }
    }

    // The title's trailer in the backdrop after a moment (You › Watching; a phone on Wi-Fi), or carrying
    // on from Browse if it was already playing there. Paused while the streams list is up, or a phone's
    // page is scrolled down past the top; stopped when the page goes.
    val trailerId = m.id.substringBefore(':').takeIf { it.startsWith("tt") }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(trailerId, TrailerPreviews.on) {
        val id = trailerId ?: return@LaunchedEffect
        if (TrailerPlayer.take(id, "title")) return@LaunchedEffect
        kotlinx.coroutines.delay(2_000)
        if (!showing() || !TrailerPreviews.allowedNow(ctx, tv)) return@LaunchedEffect
        TrailerPreviews.find(id, m.type) { f -> if (f?.file != null && showing() && TitleOpen.id?.substringBefore(':') == id) TrailerPlayer.play(id, f.file, "title") }
    }
    DisposableEffect(trailerId) { onDispose { if (TrailerPlayer.titleId == trailerId) TrailerPlayer.stopIf("title") } }
    val scrolledAway by remember { androidx.compose.runtime.derivedStateOf { listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 320 } }
    // Paused down in the episodes or More like this (TV) and while scrolled down (phone); on again coming back up.
    LaunchedEffect(panel, scrolledAway, inEpisodes) { TrailerPlayer.hold("title", panel || (!tv && scrolledAway) || inEpisodes) }

    val glass = CAN_BLUR && !tv
    val pageColor = if (glass) Ink.ground.copy(alpha = 0.84f) else Ink.ground
    Box(Modifier.fillMaxSize().background(pageColor)) {
        // One backdrop for the whole visit: the wide picture known from the start (no poster first, then a swap).
        var bg by remember(m.id) { mutableStateOf(Posters.wide(m.background.ifEmpty { if (m.id.startsWith("tt")) "https://images.metahub.space/background/medium/${m.id.substringBefore(':')}/img" else "" })) }
        LaunchedEffect(f) { if (bg.isEmpty() && f != null) bg = Posters.wide(f.background).ifEmpty { f.poster } }
        // Lights down: the trailer playing and nothing pressed for 8 s, the words fade slowly so it
        // comes forward; any press or tap brings them back (that press does nothing else).
        val trailerVis = trailerId != null && TrailerPlayer.titleId == trailerId && TrailerPlayer.place == "title" && TrailerPlayer.visible
        LaunchedEffect(trailerVis, LightsDown.lastInput, panel, TitleTv.storyOpen) {
            LightsDown.down = false
            if (trailerVis && !panel && !TitleTv.storyOpen) { kotlinx.coroutines.delay(8_000); LightsDown.down = true }
        }
        DisposableEffect(Unit) { onDispose { LightsDown.down = false } }
        val dim by androidx.compose.animation.core.animateFloatAsState(if (LightsDown.down) 0.1f else 1f,
            androidx.compose.animation.core.tween(if (LightsDown.down) 2_600 else 450, easing = androidx.compose.animation.core.FastOutSlowInEasing), label = "lights")
        Backdrop(bg, tv, pageColor, trailerId, lights = dim)

        val head: @Composable () -> Unit = {
            val upTop = if (nav.at == Zone.LIKES) "More like this"
                else shown?.let { s -> val n = episodes.count { it.season == s }; "Season $s  ·  $n episode" + if (n == 1) "" else "s" }.orEmpty()
            Heads(m, f, item, target, pick != null, error, tv, play, targetWatch, if (tv && nav.at == Zone.EPISODES) lit else null, compact = inEpisodes,
                nav = if (tv) nav else null, line = upTop,
                onPlay = { targetWatch?.let { Playback.playBest(it, target?.resumeAt ?: 0) } },
                onFromStart = { targetWatch?.let { Playback.playBest(it, 0) } },
                onStreams = { targetWatch?.let { Playback.look(it); panel = true } },
                onCheck = { targetWatch?.let { Playback.look(it, fresh = true) } },
                close = close, onPart = openTitle, onStoryCut = { storyCut = it },
                onPlayFocus = { on -> if (tv) { nav.held("play", on); if (on) nav.at = Zone.PLAY } })
        }
        // The full story shows in the details only on a TV, and only when the top had to cut it.
        // On a TV the story is whole at the top (up to six lines); the details below don't repeat it.
        val details: @Composable () -> Unit = {
            if (f != null) {
                val shown = remember { androidx.compose.animation.core.MutableTransitionState(false).apply { targetState = true } }
                androidx.compose.animation.AnimatedVisibility(shown, enter = androidx.compose.animation.fadeIn(Motion.fade(320))) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { DetailsSection(f, item, tv, openTitle, story = false) }
                }
            }
        }

        if (tv) {
            // One screen, nothing to scroll (a TV): the title, its facts and story, Play best and the round
            // buttons; a show's seasons and episodes run sideways along the bottom. Down into the episodes,
            // the top shrinks to the show and the lit episode, so the row comes up into view; Up goes back.
            val tmdbKey = Shared.text("tmdbKey")
            var similar by remember(m.id) { mutableStateOf(ForYou.knownSimilar(m.id)) }
            LaunchedEffect(m.id, tmdbKey, f != null) {
                if (similar == null && f != null && tmdbKey.isNotBlank() && (f.type == "movie" || f.type == "series"))
                    ModernPlatform.async({ ForYou.findSimilar(tmdbKey, f.type, f.id, f.name) }) { r -> similar = r.getOrNull() ?: emptyList() }
            }
            val likes = similar.orEmpty().distinctBy { it.id }
            val shows = f != null && episodes.isNotEmpty() && !collection
            val seasons = episodes.map { it.season }.distinct()
            val these = episodes.filter { it.season == shown }
            // The rows, top to bottom: Play best, the round buttons, the seasons (more than one), the
            // episodes, More like this. Up and Down step between them; Left and Right go along the row.
            val order = buildList {
                add(Zone.PLAY); add(Zone.ACTIONS)
                if (shows && seasons.size > 1) add(Zone.CHIPS)
                if (shows) add(Zone.EPISODES)
                if (likes.isNotEmpty()) add(Zone.LIKES)
            }
            fun startOf(season: Int?): Int = episodes.filter { it.season == season }.indexOfFirst { it.id == target?.video?.id }.coerceAtLeast(0)
            fun rowOf(season: Int): androidx.compose.foundation.lazy.LazyListState =
                nav.epRows.getOrPut(season) { androidx.compose.foundation.lazy.LazyListState(startOf(season)) }
            LaunchedEffect(shown, target?.video?.id) { if (nav.at != Zone.EPISODES) nav.ep = startOf(shown) }
            // Puts the remote on the place the map says, as soon as it's on screen (the top may be
            // changing size, a row may be coming in): tried each frame for a moment.
            fun land(z: Zone, tries: Int = 30) {
                nav.job?.cancel()
                nav.job = scope.launch {
                    repeat(tries) {
                        // Asks for the place, then checks the place itself reports having the remote.
                        val want: String = when (z) {
                            Zone.PLAY -> { runCatching { play.requestFocus() }; "play" }
                            Zone.ACTIONS -> { val i = nav.act.coerceIn(0, nav.acts.lastIndex); runCatching { nav.acts[i].requestFocus() }; "act$i" }
                            Zone.CHIPS -> { runCatching { nav.chipReq(nav.chip).requestFocus() }; "chip${nav.chip}" }
                            Zone.EPISODES -> {
                                val list = episodes.filter { it.season == shown }
                                val k = nav.ep.coerceIn(0, (list.size - 1).coerceAtLeast(0))
                                val v = list.getOrNull(k) ?: return@launch
                                nav.lazyFocus(rowOf(shown ?: return@launch), k, nav.epReq(v.id)); "ep:" + v.id
                            }
                            Zone.LIKES -> {
                                val k = nav.like.coerceIn(0, (likes.size - 1).coerceAtLeast(0))
                                val p = likes.getOrNull(k) ?: return@launch
                                nav.lazyFocus(nav.likeRow, k, nav.likeReq(p.id)); "like:" + p.id
                            }
                        }
                        if (nav.holder == want) return@launch
                        androidx.compose.runtime.withFrameNanos { }
                        if (nav.holder == want) return@launch
                    }
                }
            }
            fun goTo(z: Zone) {
                if (z == Zone.CHIPS) nav.chip = seasons.indexOf(shown).coerceAtLeast(0)
                if (z != Zone.EPISODES) lit = null
                nav.at = z
                land(z)
            }
            SideEffect { nav.go = { z -> goTo(z) } }
            // The remote starts on Play best as soon as the page is up, and again once the details are in
            // (if it hasn't been moved by then). Longer tries: the page it came from may still be leaving.
            LaunchedEffect(f != null) { if (nav.at == Zone.PLAY) land(Zone.PLAY, tries = 90) }
            fun step(key: androidx.compose.ui.input.key.Key): Boolean {
                val here = order.indexOf(nav.at).let { if (it < 0) 0 else it }
                // The description opened in full: Down (or Back) closes it before anything moves.
                if (TitleTv.storyOpen && key != androidx.compose.ui.input.key.Key.DirectionUp) { TitleTv.storyOpen = false; return true }
                when (key) {
                    androidx.compose.ui.input.key.Key.DirectionUp -> if (here > 0) goTo(order[here - 1]) else if (storyCut || TitleTv.storyOpen) TitleTv.storyOpen = true
                    androidx.compose.ui.input.key.Key.DirectionDown -> if (here < order.lastIndex) goTo(order[here + 1])
                    androidx.compose.ui.input.key.Key.DirectionLeft, androidx.compose.ui.input.key.Key.DirectionRight -> {
                        val d = if (key == androidx.compose.ui.input.key.Key.DirectionLeft) -1 else 1
                        when (nav.at) {
                            Zone.PLAY -> {}
                            Zone.ACTIONS -> { nav.act = (nav.act + d).coerceIn(0, nav.acts.lastIndex); land(Zone.ACTIONS) }
                            Zone.CHIPS -> {
                                // Along the seasons: the episodes below follow the lit season straight away.
                                val n = (nav.chip + d).coerceIn(0, (seasons.size - 1).coerceAtLeast(0))
                                if (n != nav.chip) { nav.chip = n; season = seasons[n]; nav.ep = startOf(seasons[n]) }
                                land(Zone.CHIPS)
                            }
                            Zone.EPISODES -> { nav.ep = (nav.ep + d).coerceIn(0, (these.size - 1).coerceAtLeast(0)); land(Zone.EPISODES) }
                            Zone.LIKES -> { nav.like = (nav.like + d).coerceIn(0, (likes.size - 1).coerceAtLeast(0)); land(Zone.LIKES) }
                        }
                    }
                    else -> return false
                }
                return true
            }
            val arrows = setOf(androidx.compose.ui.input.key.Key.DirectionUp, androidx.compose.ui.input.key.Key.DirectionDown,
                androidx.compose.ui.input.key.Key.DirectionLeft, androidx.compose.ui.input.key.Key.DirectionRight)
            // One screen, nothing to scroll (a TV). Down into the seasons, episodes or More like this, the top
            // shrinks to the title (and the lit episode) so they come into view; Up goes back the same way.
            Box(Modifier.fillMaxSize().clipToBounds().graphicsLayer { alpha = dim }
                .onPreviewKeyEvent { e ->
                    // The arrows are this page's own (a film collection keeps the usual moves).
                    if (collection || e.key !in arrows) return@onPreviewKeyEvent false
                    if (e.type == androidx.compose.ui.input.key.KeyEventType.KeyDown) step(e.key)
                    true
                }
                .onPlayKey {
                    // ▶‖ plays the lit episode down in the row; anywhere else, what Play best says.
                    val v = lit
                    if (nav.at == Zone.EPISODES && v != null) { if (WatchState.aired(v, today)) watchFor(v)?.let { Playback.playBest(it, WatchState.resumeAt(item, v.id)) } }
                    else targetWatch?.let { Playback.playBest(it, target?.resumeAt ?: 0) }
                }
                .onKeyEvent { e ->
                    if (e.key == androidx.compose.ui.input.key.Key.Menu && e.type == androidx.compose.ui.input.key.KeyEventType.KeyUp) { TitleTv.menu++; true } else false
                }
                .onFocusChanged {
                    nav.inside = it.hasFocus
                    if (!it.hasFocus) {
                        nav.holder = ""
                        // The remote dropped off the page while it's open (what it was on went away):
                        // back where the map says, unless a move is already on its way.
                        // (Not while the streams list is up over the page: the remote is meant to be there.)
                        if (showing() && !panel) scope.launch {
                            androidx.compose.runtime.withFrameNanos { }
                            if (showing() && !panel && !nav.inside && nav.job?.isActive != true) land(nav.at)
                        }
                    }
                }
                .padding(start = Space.side(true), end = Space.side(true), top = 24.dp)) {
                Column(
                    Modifier.fillMaxWidth().wrapContentHeight(Alignment.Top, unbounded = true),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Column(Modifier.widthIn(max = 640.dp).animateContentSize(Motion.glide(320)), verticalArrangement = Arrangement.spacedBy(10.dp)) { head() }
                    androidx.compose.animation.AnimatedContent(nav.at == Zone.LIKES, label = "shelf",
                        // 14dp further left than the words above, with the rows padded back in: the lit
                        // card's outline has room inside the box, so a fade (drawn in its own layer, which
                        // crops to the box) never cuts it off.
                        modifier = Modifier.offset(x = (-ROOM).dp),
                        transitionSpec = {
                            val down = targetState
                            ((androidx.compose.animation.slideInVertically(Motion.glide(360)) { if (down) it / 3 else -it / 3 } + androidx.compose.animation.fadeIn(Motion.fade(240))) togetherWith
                                (androidx.compose.animation.slideOutVertically(Motion.glide(300)) { if (down) -it / 3 else it / 3 } + androidx.compose.animation.fadeOut(Motion.fade(160))))
                                .using(androidx.compose.animation.SizeTransform(clip = false))
                        },
                    ) { onLikes ->
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            if (!onLikes) {
                                if (shows) {
                                    if (seasons.size > 1) SeasonChips(seasons, shown, nav) { s -> season = s; nav.ep = startOf(s); goTo(Zone.EPISODES) }
                                    else if (inEpisodes) Text("Episodes", fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.title, color = Ink.text,
                                        modifier = Modifier.padding(start = ROOM.dp))
                                    if (inEpisodes && shown != null) {
                                        @Suppress("UNUSED_VARIABLE") val sc = seasonScores
                                        EpisodeCards(these, rowOf(shown), nav, target?.video, today, watched, item,
                                            onLit = { lit = it }, click = pickEpisode, menu = { episodeMenu = it })
                                    } else {
                                        if (seasons.size <= 1) ShelfLabel("Episodes")
                                        // A peek of the episodes below (as the next row peeks on Browse): the top of
                                        // the cards from where you're up to, faded into the bottom edge. Not for the remote.
                                        if (shown != null && these.isNotEmpty()) EpisodePeek(these.drop(startOf(shown)).take(6), target?.video?.id, today)
                                    }
                                    // Down there, More like this is one further: said under the episodes, as a film says it.
                                    if (inEpisodes && likes.isNotEmpty()) ShelfLabel("More like this")
                                } else if (likes.isNotEmpty()) ShelfLabel("More like this")
                                // (ShelfLabel is padded in by ROOM itself.)
                            } else LikeRow(likes, nav) { p ->
                                openTitle(Meta(p.id, p.type, p.name, p.year, "", "", emptyList(), "", poster = Library.poster(p.id)))
                            }
                        }
                    }
                }
            }
        } else {
            LazyColumn(
                Modifier.fillMaxSize().statusBarsPadding().graphicsLayer { alpha = dim },
                state = listState,
                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item(key = "head") { Column(Modifier.animateContentSize(Motion.glide(320)), verticalArrangement = Arrangement.spacedBy(14.dp)) { head() } }
                // The picked episode's own details, as Classic's episode page (they change with the episode).
                if (pick != null && f != null) item(key = "episode") {
                    EpisodeDetails(f, pick, episodes, tv) { next -> chosen = next?.id }
                }
                if (episodes.isNotEmpty() && !collection) {
                    item(key = "seasons") {
                        val seasons = episodes.map { it.season }.distinct()
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(seasons) { s -> ToolChip("Season $s", on = s == shown) { season = s } }
                        }
                    }
                    items(episodes.filter { it.season == shown }, key = { it.id }) { v ->
                        @Suppress("UNUSED_VARIABLE") val sc = seasonScores
                        EpisodeRow(v, tv, today, watched, item, target?.video?.id == v.id, toggleSeen = {
                            f?.let { show ->
                                val order = MetaParse.stremioOrder(show)
                                if (v.id in watched) app.stremiolite.AccountLibrary.unwatch(Account.authKey, show.id, show.type, v.id, order)
                                else app.stremiolite.AccountLibrary.markWatched(Account.authKey, show.id, show.type, show.name, v.id, order)
                            }
                        }) { pickEpisode(v) }
                    }
                }
                if (f != null) item(key = "like") { Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { DetailsSection(f, item, tv, openTitle, part = "more") } }
            }
            // The trailer's sound, top right (the back arrow's line), while it plays.
            if (trailerId != null && TrailerPlayer.titleId == trailerId && TrailerPlayer.place == "title" && TrailerPlayer.visible)
                TrailerSoundButton(Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(top = 10.dp, end = 20.dp))
        }

        episodeMenu?.let { v ->
            ActionPanel(WatchState.label(v) + "  " + v.title.ifBlank { "Episode ${v.episode}" }, actions = listOf(
                Action("Play best: this episode", main = true) { watchFor(v)?.let { Playback.playBest(it, WatchState.resumeAt(item, v.id)) } },
                Action("Pick it (Play best says it)") { pickEpisode(v) },
            )) { episodeMenu = null }
        }
        if (panel && targetWatch != null) {
            // Registered after the page's own Back, so Back closes the streams first.
            BackHandler { panel = false }
            StreamPanel(targetWatch, target?.resumeAt ?: 0, tv) { panel = false }
        }
    }
}

/** The backdrop, fading into the page so text over it stays readable. */
@Composable
private fun Backdrop(url: String?, tv: Boolean, page: Color = Ink.ground, trailerId: String? = null, lights: Float = 1f) {
    // Lights down: the shading that keeps the words readable thins with them.
    val shade = 0.25f + 0.75f * lights
    // The title's trailer, when it's playing here: under the picture, which gives way to it once it moves.
    val ours = trailerId != null && TrailerPlayer.titleId == trailerId && TrailerPlayer.place == "title"
    val vis = ours && TrailerPlayer.visible
    val veil by androidx.compose.animation.core.animateFloatAsState(if (vis) 0f else 1f, Motion.fade(if (vis) 900 else 450), label = "veil")
    if (url.isNullOrEmpty() && !ours) return
    val ctx = androidx.compose.ui.platform.LocalContext.current
    // A slow drift (a few percent over twenty seconds), so the picture feels alive without moving anything else.
    // (A phone only: on a stick it kept the whole page redrawing every frame, faster than it can.)
    val kState: androidx.compose.runtime.State<Float>? = if (tv) null else {
        val drift = androidx.compose.animation.core.rememberInfiniteTransition(label = "drift")
        drift.animateFloat(1f, 1.06f, androidx.compose.animation.core.infiniteRepeatable(
            androidx.compose.animation.core.tween(20_000, easing = androidx.compose.animation.core.LinearEasing),
            androidx.compose.animation.core.RepeatMode.Reverse), label = "k")
    }
    val pic: @Composable () -> Unit = {
        if (ours) TrailerSurface(Modifier.fillMaxSize())
        if (!url.isNullOrEmpty()) AsyncImage(model = remember(url) { coil.request.ImageRequest.Builder(ctx).data(url).crossfade(Motion.ms(450)).build() },
            contentDescription = null, contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize().graphicsLayer { val k = kState?.value ?: 1f; scaleX = k; scaleY = k; alpha = if (ours) veil else 1f })
    }
    if (tv) Box(Modifier.fillMaxSize()) {
        // The right of the screen only: the left stays clear for the words.
        Box(Modifier.align(Alignment.TopEnd).fillMaxWidth(0.62f).fillMaxHeight(0.82f).clipToBounds()) {
            pic()
            Box(Modifier.fillMaxSize().graphicsLayer { alpha = shade }.background(Brush.horizontalGradient(0f to Ink.ground, 0.35f to Ink.groundAt(0.35f), 1f to Color.Transparent)))
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.55f to Color.Transparent, 1f to Ink.ground)))
        }
    } else Box(Modifier.fillMaxWidth().height(260.dp).clipToBounds()) {
        pic()
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = shade }.background(Brush.verticalGradient(0f to Ink.groundAt(0.35f), 0.55f to Ink.groundAt(0.25f), 1f to page)))
    }
}

/** Lights down behind a title's trailer ([TitleScreen]): whether it's down, and when anything was last pressed. */
object LightsDown {
    var down by mutableStateOf(false)
    var lastInput by androidx.compose.runtime.mutableLongStateOf(0L)
    /** A press or tap ([starting]: its first moment). True when it only brought the page back (it does nothing else). */
    fun press(starting: Boolean): Boolean {
        if (!starting) return false
        val was = down
        lastInput = System.currentTimeMillis()
        if (was) down = false
        return was
    }
}

@Composable
private fun Heads(
    m: Meta, f: Full?, item: LibraryItems.Info?, target: WatchState.Target?, picked: Boolean, error: String, tv: Boolean,
    play: FocusRequester, w: Watch?, lit: Video?, compact: Boolean = false, nav: TitleNav? = null, line: String = "",
    onPlay: () -> Unit, onFromStart: () -> Unit, onStreams: () -> Unit, onCheck: () -> Unit, close: () -> Unit,
    onPart: (Meta) -> Unit = {}, onStoryCut: (Boolean) -> Unit = {}, onPlayFocus: (Boolean) -> Unit = {},
) {
    BackLine(tv, close)
    // A phone: the backdrop is a band across the top; the poster sits on its lower edge.
    if (!tv) Spacer(Modifier.height(150.dp))
    // The poster (the one you opened it from flies here) beside the badge, the name and three short lines:
    // year · runtime · genres; the rating and age; who made it and who's in it. On a TV down in the
    // shelf, only a small poster, the name and the lit episode (so the shelf has the room it needs).
    Row(Modifier.rise(0), horizontalArrangement = Arrangement.spacedBy(if (tv) 18.dp else 14.dp), verticalAlignment = if (compact) Alignment.CenterVertically else Alignment.Bottom) {
        val pw by androidx.compose.animation.core.animateDpAsState(if (tv) (if (compact) 56.dp else 96.dp) else 96.dp, Motion.glide(320), label = "poster")
        Box(Modifier.size(pw, pw * 1.5f).clip(RoundedCornerShape(10.dp)).background(Ink.raised).flyTarget(m.id)) {
            val pic = Posters.of(m.id, m.poster.takeUnless { Posters.standIn(it) }.orEmpty()).ifEmpty { f?.poster.orEmpty() }
            if (pic.isNotEmpty()) AsyncImage(model = pic, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(if (tv) 4.dp else 6.dp)) {
            if (compact) {
                Text(f?.name ?: m.name, fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.heading, color = Ink.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val l = if (f != null) lit else null
                Text(if (l != null) WatchState.label(l) + "  ·  " + l.title.ifBlank { "Episode ${l.episode}" } +
                        (if (l.released.length >= 10) "  ·  " + MetaParse.niceDate(l.released) else "") else line.ifEmpty { " " },
                    fontFamily = Body, fontWeight = FontWeight.SemiBold, fontSize = T.title, color = Ink.amber, maxLines = 1, overflow = TextOverflow.Ellipsis)
            } else {
                // The badge's place is kept while the details load (so the name doesn't move down when it comes).
                if (target == null) Box(Modifier.graphicsLayer { alpha = 0f }) { Badge("FILM") }
                else Badge(if (picked) "PICKED" + (target.video?.let { " · " + WatchState.label(it) } ?: "") else badge(f!!, target))
                Text(f?.name ?: m.name, fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.screen,
                    lineHeight = if (tv) 40.sp else 32.sp, color = Ink.text, maxLines = if (tv) 1 else 2, overflow = TextOverflow.Ellipsis)
                // The same two lines as Browse's band: Film or Show, year, runtime, rating, age rating, ended or
                // returning; then the genres on their own line (never cut off).
                @Suppress("UNUSED_VARIABLE") val ages = AgeNow.version
                LaunchedEffect(m.id) { AgeNow.ask(m.id.substringBefore(':'), f?.type ?: m.type) }
                LaunchedEffect(m.id) { runCatching { app.stremiolite.Signals.opened(m.id.substringBefore(':'), m.type, m.name) } }
                ForYouTag(m.id, f?.type ?: m.type)
                FactLines(f?.type ?: m.type, f?.year ?: m.year, f?.runtime ?: m.runtime, f?.rating ?: m.rating,
                    AgeNow.of(m.id.substringBefore(':'), f?.certification.orEmpty()),
                    if ((f?.type ?: m.type) == "series") f?.statusText.orEmpty() else "", f?.genres ?: m.genres,
                    tag = filmTag(m.id, f?.type ?: m.type, f?.imdbUrl.orEmpty()))
                // Who made it and who's in it (kept in place while the details load).
                val people = listOfNotNull(
                    f?.director?.take(2)?.takeIf { it.isNotEmpty() }?.let { "Dir. " + it.joinToString(", ") },
                    f?.cast?.take(3)?.takeIf { it.isNotEmpty() }?.joinToString(", "),
                ).joinToString("  ·  ")
                Text(people.ifEmpty { " " }, fontFamily = Body, fontSize = T.meta, color = Ink.dim, maxLines = if (tv) 1 else 2, overflow = TextOverflow.Ellipsis)
                // Stremonino Bespoke: its chance for you, and where it sits or sounds like it'd go.
                @Suppress("UNUSED_VARIABLE") val lv = Library.version
                LaunchedEffect(m.id) { FlavourModel.now(app.stremiolite.Flavour.Title(m.id.substringBefore(':'), m.name, m.year, m.type)) }
                val fv = FlavourModel.version
                val chance = remember(m.id, f != null, lv, fv) { if (RankModel.of(m.id) == null) null else TitleChance.line(m.id, f?.genres ?: m.genres, f?.year ?: m.year)?.ifEmpty { null } }
                val placed = TiersModel.of(m.id)?.takeIf { it.tier in app.stremiolite.Tiers.PICK }
                val where = if (placed != null) "In " + app.stremiolite.Tiers.name(placed.tier) +
                        (if (placed.whens.isNotEmpty()) " · " + placed.whens.filter { it in app.stremiolite.Tiers.OCCASIONS }.joinToString(", ") { app.stremiolite.Tiers.whenName(it).lowercase() } else "")
                    else if (f != null) remember(m.id) { PlaylistGuess.guess(m.id, f.type, f) }.let { (t, _) -> "Maybe for " + app.stremiolite.Tiers.name(t) } else ""
                val bits = listOfNotNull(chance, where.ifEmpty { null })
                if (bits.isNotEmpty()) Text(androidx.compose.ui.text.buildAnnotatedString {
                    bits.forEachIndexed { i, b ->
                        if (i > 0) append("   ·   ")
                        val pct = Regex("^\\d+%").find(b)?.value
                        if (pct != null) { withStyle(androidx.compose.ui.text.SpanStyle(color = Ink.amber, fontWeight = FontWeight.Bold)) { append(pct) }; append(b.removePrefix(pct)) } else append(b)
                    }
                }, fontFamily = Body, fontSize = T.meta, color = Ink.dim, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
    if (error.isNotEmpty()) Text(error, fontFamily = Body, fontSize = T.body, color = Ink.amber)

    // A film collection: each part is a film of its own, in release order, with its watched mark (as Classic).
    val collection = f != null && f.videos.isNotEmpty() && f.videos.none { it.season > 0 || it.episode > 0 }
    if (collection && f != null) {
        Text("Films in this collection: ${f.videos.size}", fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.title, color = Ink.text)
        SearchRank.parts(f.videos).forEach { v ->
            val name = v.title.ifEmpty { v.id }
            val seen = Library.info(v.id)?.filmWatched == true
            Button((if (seen) "✓ " else "") + name + (v.released.take(4).takeIf { it.isNotBlank() }?.let { "  ($it)" } ?: ""), Modifier.fillMaxWidth(),
                icon = Icons.Outlined.Movie) { onPart(Meta(v.id, "movie", name, v.released.take(4), "", "", emptyList(), "", poster = Library.poster(v.id))) }
        }
        return
    }
    if (f != null && lit != null) {
        // Down in the episodes (TV): the lit episode's story, two lines (its name and date are by the poster).
        // With spoilers hidden, an episode not watched yet keeps its story to itself.
        val hide = Spoilers.hides(lit, WatchState.watched(f, item), item)
        val none = !hide && lit.overview.isBlank()
        Text(if (hide) "story hidden" else lit.overview.ifBlank { "No description yet" }, fontFamily = if (hide || none) Mono else Body, fontSize = if (hide || none) T.meta else T.body,
            lineHeight = 24.sp, color = if (hide || none) Ink.dim else Ink.text, maxLines = 2, minLines = 2, overflow = TextOverflow.Ellipsis)
    } else {
        // What the row already knew, until the details come: the facts and the story keep their places
        // (no line arriving later and pushing Play best down).
        val long = f?.description?.ifBlank { null } ?: m.description
        val alt = TitleTv.story[m.id]
        // The story, once, and the same one Browse showed (its row's own); the details' or Cinemeta's only when
        // the row had none. Opened in full (Up on a TV, a tap on a phone), it's that same text, uncut.
        var wholeHere by remember(m.id) { mutableStateOf(false) }
        // A TV opens it from the page's own Up (TitleTv.storyOpen); a phone with a tap.
        val whole = if (tv) TitleTv.storyOpen else wholeHere
        val story = m.description.ifBlank { long.ifBlank { alt.orEmpty() } }
        var cut by remember(m.id) { mutableStateOf(false) }
        val fade = !tv && cut && !whole
        val lines = if (tv) (if (compact) 2 else 3) else 4
        if (story.isNotBlank() || f == null) Text(story.ifBlank { " " }, fontFamily = Body, fontSize = T.body, lineHeight = if (tv) 24.sp else 22.sp,
            color = Ink.text, maxLines = if (whole) (if (tv) 12 else Int.MAX_VALUE) else lines, minLines = if (f == null || compact) lines else 1,
            overflow = if (fade) TextOverflow.Clip else TextOverflow.Ellipsis,
            onTextLayout = { if (!whole) { cut = it.hasVisualOverflow; onStoryCut(it.hasVisualOverflow) } },
            modifier = Modifier.rise(1).then(if (tv) Modifier else Modifier.clickable { wholeHere = !wholeHere }).animateContentSize(Motion.glide(320)).then(
                if (fade) Modifier.graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }
                    .drawWithContent {
                        drawContent()
                        drawRect(Brush.verticalGradient(0.62f to Color.Black, 1f to Color.Transparent), blendMode = androidx.compose.ui.graphics.BlendMode.DstIn)
                    } else Modifier))
    }
    // In the episodes (TV): only the show and the lit episode at the top; Up brings the rest back.
    if (compact) return
    // Play best: what it will play, and under it how the look for streams is going.
    val look = Playback.lookOf(w?.videoId)
    // Not looked yet: the last check's result, if there's a fresh one (from any of your devices).
    val known = w?.let { NextStatus.of(it.videoId) } ?: NextStatus.of(m.id)
    Column(Modifier.rise(2), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        // Not highlighted once this page has found nothing that opens (waiting for a stream is the step then).
        Button(if (f == null || target == null) "Loading…" else playLabel(f, target, item),
            Modifier.then(if (tv) Modifier.widthIn(min = 300.dp) else Modifier.fillMaxWidth()).focusRequester(play)
                .onFocusChanged { onPlayFocus(it.isFocused) },
            primary = look == Playback.Look.FOUND || (look == Playback.Look.IDLE && known?.group == NextStatus.Group.READY),
            icon = Icons.Outlined.PlayArrow) {
            if (f != null) onPlay()
        }
        // The line under Play best: always there, always the same height, so nothing below it moves.
        // Finding (with soft dots), then found (Play best lights up) or not found; playing news once it plays.
        val words = streamLine(m, w, look, known)
        Box(Modifier.fillMaxWidth()) {
            androidx.compose.animation.AnimatedContent(words, label = "streamLine",
                transitionSpec = {
                    (androidx.compose.animation.fadeIn(Motion.fade(260)) + androidx.compose.animation.slideInVertically(Motion.glide(320)) { -it / 3 }) togetherWith
                        androidx.compose.animation.fadeOut(Motion.fade(140))
                },
            ) { t ->
                if (t == FINDING) FindingLine(tv)
                else Text(t.ifEmpty { " " }, fontFamily = Mono, fontSize = T.meta, color = if (t.startsWith("✓")) Ink.text else Ink.dim,
                    minLines = if (tv) 1 else 2, maxLines = if (tv) 1 else 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.fillMaxWidth())
            }
        }
        // On a phone the other streams are a link here (always in its place; quiet until there's a look to show).
        if (!tv) Text("Other streams ›", fontFamily = Body, fontWeight = FontWeight.Medium, fontSize = T.label,
            color = if (w != null) Ink.amber else Ink.dim,
            modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable(enabled = w != null, onClick = onStreams).padding(vertical = 6.dp))
    }
    Column(Modifier.rise(3), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        TitleActions(m, f, item, w, tv, target?.kind == WatchState.Kind.RESUME, onFromStart, onCheck, nav, onStreams)
    }
    if (!tv && f != null && f.type != "movie" && WatchState.episodes(f).isNotEmpty()) {
        Text("Episodes", fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.title, color = Ink.text,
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

/** The TV title page's shorter story (Cinemeta's), by title id. */
object TitleTv {
    val story = androidx.compose.runtime.mutableStateMapOf<String, String>()
    /** The description opened in full (TV: Up from Play best when it's cut short; Down or Back closes it). */
    var storyOpen by mutableStateOf(false)
    /** Goes up with each press of the remote's Menu key on a title page (opens More). */
    var menu by mutableStateOf(0)
}

/** The stream line's "still finding" (shown as [FindingLine]). */
private const val FINDING = "\u0000finding"

/** What the line under Play best says now (see [Heads]). */
private fun streamLine(m: Meta, w: Watch?, look: Playback.Look, known: NextStatus.Status?): String {
    val mine = Playback.titleId == m.id && Playback.status.isNotEmpty()
    val playing = w != null && Playback.videoId == w.videoId
    val st = Playback.status
    return when {
        // Playing, or back from the player: its news ("Watched ✓", "Opening in VLC…").
        mine && playing && Playback.picked != null && look != Playback.Look.FINDING -> st + (Playback.picked?.let { "  ·  " + it.summary } ?: "")
        look == Playback.Look.FINDING -> FINDING
        look == Playback.Look.FOUND -> "✓ ${Playback.foundCount()} streams  ·  best: " + Playback.bestSummary()
        look == Playback.Look.NONE -> if (Playback.foundCount() == 0) "no stream yet" else "${Playback.foundCount()} found, none that plays yet"
        mine && !playing -> quiet(st)
        known != null -> "last check: " + if (known.group == NextStatus.Group.READY) "plays" + known.found.takeIf { it.isNotEmpty() }?.let { " · $it" }.orEmpty() else quiet(known.detail)
        else -> FINDING
    }.let { if (it == FINDING) it else quiet(it) }
}

/** A status in lower case, as the page's statuses are ("opening in VLC…"); a name in capitals stays. */
private fun quiet(s: String): String =
    if (s.length > 1 && s[0].isUpperCase() && !s[1].isUpperCase()) s[0].lowercaseChar() + s.substring(1) else s

/** "Finding streams" with three soft dots coming and going (monospaced, so nothing shifts). */
@Composable
private fun FindingLine(tv: Boolean) {
    val pulse = androidx.compose.animation.core.rememberInfiniteTransition(label = "finding")
    val n by pulse.animateFloat(0f, 4f, androidx.compose.animation.core.infiniteRepeatable(
        androidx.compose.animation.core.tween(1600, easing = androidx.compose.animation.core.LinearEasing)), label = "dots")
    val dots = n.toInt().coerceIn(0, 3)
    // Slow: says so, and who it's waiting for (or that AIOStreams didn't answer and the fail-safes are asked).
    val slow = Playback.fetch?.slowLine()
    Text((slow ?: "finding streams") + " " + "·".repeat(dots).padEnd(3, ' '), fontFamily = Mono, fontSize = T.meta, color = if (slow != null) Ink.amber else Ink.dim,
        minLines = if (tv) 1 else 2, maxLines = if (tv) 1 else 2, modifier = Modifier.fillMaxWidth())
}

@Composable
private fun Badge(text: String) {
    Text(text, fontFamily = Mono, fontSize = T.small, color = Ink.onAmber,
        modifier = Modifier.clip(RoundedCornerShape(4.dp)).background(Ink.amber).padding(horizontal = 7.dp, vertical = 3.dp))
}

@Composable
private fun EpisodeRow(v: Video, tv: Boolean, today: String, watched: Set<String>, item: LibraryItems.Info?, isTarget: Boolean,
                       toggleSeen: (() -> Unit)? = null, click: () -> Unit) {
    val ring = rememberFocus()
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
        Modifier.fillMaxWidth().focusLook(ring, shape, rest = if (isTarget) Ink.amber else Color.Transparent).clip(shape)
            .background(if (isTarget) Ink.amberTint else if (ring.on) Ink.raised else Color.Transparent)
            .clickable(enabled = aired, onClick = click)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("E${v.episode}  ${v.title.ifBlank { "Episode ${v.episode}" }}", fontFamily = Body, fontWeight = FontWeight.SemiBold,
                fontSize = T.body, color = if (aired) Ink.text else Ink.dim, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val line = listOf(info, score).filter { it.isNotEmpty() }.joinToString("   ")
            if (line.isNotEmpty()) Text(line, fontFamily = Mono, fontSize = T.small, color = Ink.dim)
            if (progress != null) {
                Box(Modifier.fillMaxWidth().height(3.dp).background(Ink.line)) {
                    Box(Modifier.fillMaxWidth(progress).height(3.dp).background(Ink.amber))
                }
            }
        }
        // On a phone the mark is its own button (O15): a tap marks the episode watched, or takes the mark off.
        if (!tv && aired && toggleSeen != null) {
            val circle = RoundedCornerShape(50)
            Box(Modifier.size(34.dp).clip(circle).border(1.5.dp, if (seen) Ink.amber else Ink.line, circle)
                .background(if (seen) Ink.amber else Color.Transparent).clickable(onClick = toggleSeen),
                contentAlignment = Alignment.Center) {
                Glyph(Icons.Outlined.Check, if (seen) Ink.onAmber else Ink.dim, IconSize.tiny)
            }
        } else Text(mark, fontFamily = Mono, fontSize = T.label, color = Ink.amber, modifier = Modifier.width(22.dp))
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
    val good = ranked.filter { it.second != null }
    val out = ranked.filter { it.second == null }
    val list = androidx.compose.foundation.lazy.rememberLazyListState()
    // A TV: the remote is on the top stream as soon as there is one, and stays with the best as more
    // come in, until an arrow is pressed; then it's left alone (unless the stream it was on goes).
    val spots = remember { HashMap<Int, FocusRequester>() }
    val first = (good + out).firstOrNull()?.first?.order
    var on by remember { mutableStateOf<Int?>(null) }
    var moved by remember { mutableStateOf(false) }
    if (tv) LaunchedEffect(first, on == null) {
        if (first == null || on == first || (moved && on != null)) return@LaunchedEffect
        list.scrollToItem(0)
        repeat(30) {
            androidx.compose.runtime.withFrameNanos { }
            runCatching { spots[first]?.requestFocus() }
            if (on == first) return@LaunchedEffect
        }
    }
    val remote = if (!tv) Modifier else Modifier.onPreviewKeyEvent { e ->
        if (e.type == androidx.compose.ui.input.key.KeyEventType.KeyDown &&
            (e.key == androidx.compose.ui.input.key.Key.DirectionUp || e.key == androidx.compose.ui.input.key.Key.DirectionDown)) moved = true
        false
    }
    fun place(order: Int): Modifier = if (!tv) Modifier else Modifier.focusRequester(spots.getOrPut(order) { FocusRequester() })
        .onFocusChanged { if (it.isFocused) on = order else if (on == order) on = null }
    val content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit = {
        Text("Streams · ${w.label.ifEmpty { w.name }}", fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.heading, color = Ink.text)
        val head = when {
            f == null -> "Not looked yet."
            !f.done -> f.slowLine()?.let { "${f.found.size} so far · $it" } ?: "Finding… ${f.found.size} so far"
            else -> "${f.found.size} found from ${f.addons.size} add-on${if (f.addons.size == 1) "" else "s"} in ${Playback.seconds()} s"
        }
        Text(head, fontFamily = Mono, fontSize = T.meta, color = Ink.dim)
        Playback.subtitleLine().takeIf { it.isNotEmpty() }?.let { Text(it.replaceFirstChar { c -> c.uppercase() }, fontFamily = Mono, fontSize = T.meta, color = Ink.dim) }
        f?.failsafeLine()?.let { Text(it, fontFamily = Body, fontSize = T.label, color = Ink.amber) }
        f?.notes?.toList()?.forEach { Text("Problem: $it", fontFamily = Body, fontSize = T.meta, color = Ink.dim) }
        LazyColumn(Modifier.weight(1f, fill = false).then(remote), state = list, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(good, key = { "g" + it.first.order }) { (s, score) ->
                val same = prefer != null && prefer.group.isNotEmpty() && s.group == prefer.group
                val detail = listOf(s.addon, s.group, if (same) "= last release" else "", if (Playback.picked?.url == s.url) "◄ picked" else "")
                    .filter { it.isNotEmpty() }.joinToString(" · ")
                StreamRow("${score!!.toInt()}  ${s.summary}", listOf(detail, Playback.warning(s)).filter { it.isNotEmpty() }.joinToString("  "), Playback.picked?.url == s.url, place(s.order)) { close(); Playback.play(w, s, startAt) }
            }
            if (out.isNotEmpty()) item(key = "out") { Text("Left out", fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.body, color = Ink.dim, modifier = Modifier.padding(top = 6.dp)) }
            items(out, key = { "o" + it.first.order }) { (s, _) ->
                StreamRow(s.summary, Best.whyOut(s), false, place(s.order)) { close(); Playback.play(w, s, startAt) }
            }
        }
    }
    // A TV: the same sheet as every other panel, a window of its own (the title page behind keeps the arrows
    // for itself, so a list drawn on the page never got the remote).
    if (tv) TvSheet(close, width = 620.dp) {
        Column(Modifier.fillMaxSize().padding(horizontal = 32.dp, vertical = 40.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
    } else Box(Modifier.fillMaxSize().background(Color(0xB3000000))) {
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().heightIn(max = 640.dp)
                .clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
                .background(Ink.raised)
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            content()
            Button("Close", Modifier.fillMaxWidth(), icon = Icons.Outlined.Close, click = close)
        }
    }
}

@Composable
private fun StreamRow(text: String, detail: String, picked: Boolean, modifier: Modifier = Modifier, click: () -> Unit) {
    val ring = rememberFocus()
    val shape = RoundedCornerShape(10.dp)
    Column(
        modifier.fillMaxWidth().focusLook(ring, shape, rest = if (picked) Ink.amber else Ink.line).clip(shape)
            .background(if (picked) Ink.amberTint else if (ring.on) Ink.raised else Color.Transparent)
            .clickable(onClick = click)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Text(text, fontFamily = Body, fontWeight = FontWeight.Medium, fontSize = T.label, color = Ink.text)
        if (detail.isNotEmpty()) Text(detail, fontFamily = Mono, fontSize = T.small, color = Ink.dim)
    }
}

// ── TV: the episodes as wide cards, three on screen (origin's), with Stremio's band at the top ──

/** The seasons as chips (TV): each has its place on the page's map. */
@Composable
private fun SeasonChips(seasons: List<Int>, shown: Int?, nav: TitleNav, pick: (Int) -> Unit) {
    // The padding is inside the scroll: the first chip lines up with the words, with room for its outline.
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(start = ROOM.dp, top = 4.dp, bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        seasons.forEachIndexed { i, s ->
            ToolChip("Season $s", on = s == shown,
                modifier = Modifier.focusRequester(nav.chipReq(i)).onFocusChanged { nav.held("chip$i", it.isFocused); if (it.isFocused) { nav.at = Zone.CHIPS; nav.chip = i } }) { pick(s) }
        }
    }
}

/** A season's episodes as wide cards in a row (TV); the lit one stays at the left edge. */
@Composable
private fun EpisodeCards(
    these: List<Video>, state: androidx.compose.foundation.lazy.LazyListState, nav: TitleNav, target: Video?, today: String,
    watched: Set<String>, item: LibraryItems.Info?, onLit: (Video?) -> Unit, click: (Video) -> Unit, menu: (Video) -> Unit,
) {
    // A week back: episodes out since then (and not watched) say NEW.
    val weekAgo = remember { SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(System.currentTimeMillis() - 7 * 86_400_000L)) }
    // The shelf starts ROOM further left; the row's padding brings the cards back in line, with room for the outline.
    PinOnTv(true, ROOM.dp) {
        LazyRow(Modifier.fillMaxWidth(), state = state, horizontalArrangement = Arrangement.spacedBy(14.dp),
            contentPadding = PaddingValues(start = ROOM.dp, top = 6.dp, bottom = 6.dp, end = 48.dp)) {
            itemsIndexed(these, key = { _, v -> v.id }) { k, v ->
                EpisodeCard(v, today, weekAgo, watched, item, v.id == target?.id, onLit = { onLit(v) }, menu = { menu(v) },
                    modifier = Modifier.focusRequester(nav.epReq(v.id)).onFocusChanged { nav.held("ep:" + v.id, it.isFocused); if (it.isFocused) { nav.at = Zone.EPISODES; nav.ep = k } }) { click(v) }
            }
        }
    }
}

/** The episode row's top, peeking in under the page (TV, before the remote goes down there). */
@Composable
private fun EpisodePeek(eps: List<Video>, targetId: String?, today: String) {
    val shape = RoundedCornerShape(12.dp)
    Row(
        Modifier.padding(start = ROOM.dp, top = 4.dp).focusProperties { canFocus = false }
            .graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen; alpha = 0.8f }
            .drawWithContent {
                drawContent()
                drawRect(Brush.verticalGradient(0f to Color.Black, 0.85f to Color.Transparent), blendMode = androidx.compose.ui.graphics.BlendMode.DstIn)
            },
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        eps.forEach { v ->
            val aired = WatchState.aired(v, today)
            Box(Modifier.width(208.dp).aspectRatio(16f / 9f).clip(shape).background(Ink.raised)
                .then(if (v.id == targetId) Modifier.border(2.dp, Ink.amber, shape) else Modifier)) {
                // Pictures dimmed (spoilers stay unseen this small and this faint).
                if (v.thumbnail.isNotBlank()) AsyncImage(model = v.thumbnail, contentDescription = null, contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(), alpha = if (aired) 0.55f else 0.3f)
                else Text("E${v.episode}", fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = 32.sp, color = Ink.dim, modifier = Modifier.align(Alignment.Center))
            }
        }
    }
}

/** The name of what's below, when the remote isn't down there yet (TV). */
@Composable
private fun ShelfLabel(label: String) {
    Row(Modifier.padding(start = ROOM.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Glyph(Icons.Outlined.KeyboardArrowDown, Ink.amber, IconSize.inline)
        Text(label, fontFamily = Body, fontWeight = FontWeight.Medium, fontSize = T.label, color = Ink.dim, maxLines = 1)
    }
}

/** More like this (TV): posters in a row, each with its place on the page's map. */
@Composable
private fun LikeRow(likes: List<ForYou.Pick>, nav: TitleNav, open: (ForYou.Pick) -> Unit) {
    Column(Modifier.padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("More like this", fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.title, color = Ink.text,
            modifier = Modifier.padding(start = ROOM.dp))
        PinOnTv(true, ROOM.dp) {
            LazyRow(Modifier.fillMaxWidth(), state = nav.likeRow, horizontalArrangement = Arrangement.spacedBy(14.dp),
                contentPadding = PaddingValues(start = ROOM.dp, top = 6.dp, bottom = 6.dp, end = 48.dp)) {
                itemsIndexed(likes, key = { _, p -> p.id }) { k, p ->
                    val mm = Meta(p.id, p.type, p.name, p.year, "", "", emptyList(), "", poster = Library.poster(p.id))
                    Box(Modifier.focusRequester(nav.likeReq(p.id)).onFocusChanged { nav.held("like:" + p.id, it.hasFocus); if (it.hasFocus) { nav.at = Zone.LIKES; nav.like = k } }) {
                        Poster(mm, true, showName = false) { open(p) }
                    }
                }
            }
        }
    }
}

/** Room on the left of the TV title page's shelf for the lit card's outline (dp). */
private const val ROOM = 14

/** The rows of a TV title page, top to bottom. */
internal enum class Zone { PLAY, ACTIONS, CHIPS, EPISODES, LIKES }

/**
 * Where the remote is on a TV title page: which row ([at]) and its place along each row. The page moves
 * the remote itself from this (every arrow press), rather than leaving it to the stick's nearest-thing
 * search, which lost its way on this page.
 */
internal class TitleNav {
    var at by mutableStateOf(Zone.PLAY)
    var act by mutableStateOf(0)
    var chip by mutableStateOf(0)
    var ep by mutableStateOf(0)
    var like by mutableStateOf(0)
    /** The place that has the remote, as the places themselves report it ("play", "act2", "ep:…"). */
    var holder = ""
    fun held(key: String, on: Boolean) { if (on) holder = key else if (holder == key) holder = "" }
    /** Whether anything on the page has the remote. */
    var inside = false
    /** Moves the remote to a row (set by the TV page; Play best's Pick uses it). */
    var go: ((Zone) -> Unit)? = null
    val acts = List(6) { FocusRequester() }
    private val chips = HashMap<Int, FocusRequester>()
    private val eps = HashMap<String, FocusRequester>()
    private val likes = HashMap<String, FocusRequester>()
    fun chipReq(i: Int) = chips.getOrPut(i) { FocusRequester() }
    fun epReq(id: String) = eps.getOrPut(id) { FocusRequester() }
    fun likeReq(id: String) = likes.getOrPut(id) { FocusRequester() }
    val epRows = HashMap<Int, androidx.compose.foundation.lazy.LazyListState>()
    /** The move in progress (a newer press, or Back to Play best, stops it). */
    var job: kotlinx.coroutines.Job? = null
    val likeRow = androidx.compose.foundation.lazy.LazyListState()

    /** Focuses item [i] of a row, bringing it on screen first if it's off the edge. */
    suspend fun lazyFocus(state: androidx.compose.foundation.lazy.LazyListState, i: Int, r: FocusRequester): Boolean {
        val info = state.layoutInfo
        if (info.totalItemsCount > 0 && info.visibleItemsInfo.none { it.index == i }) state.animateScrollToItem(i)
        return runCatching { r.requestFocus() }.isSuccess
    }
}

@Composable
private fun EpisodeCard(
    v: Video, today: String, weekAgo: String, watched: Set<String>, item: LibraryItems.Info?, isTarget: Boolean,
    onLit: () -> Unit, menu: () -> Unit, modifier: Modifier = Modifier, click: () -> Unit,
) {
    val ring = rememberFocus()
    val shape = RoundedCornerShape(12.dp)
    val aired = WatchState.aired(v, today)
    val progress = WatchState.progress(item, v.id)
    val seen = v.id in watched
    val fresh = aired && !seen && v.released.length >= 10 && v.released >= weekAgo
    val ready = NextStatus.of(v.id)?.group == NextStatus.Group.READY
    val mark = when {
        seen -> "✓ WATCHED"
        !aired -> "AIRS " + MetaParse.niceDate(v.released).uppercase()
        isTarget -> "NEXT UP"
        fresh -> "NEW"
        ready -> "READY"
        else -> ""
    }
    val loud = isTarget || fresh
    val cfg = Ratings.Config(Ratings.Config.orderOf(Shared.text("ratingsOrder").ifEmpty { null }), Shared.flag("ratingsVotes"), Shared.flag("ratingsPercent"))
    val score = Ratings.episodeShort(v.id, cfg)
    Column(Modifier.width(208.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Box(
            modifier.fillMaxWidth().aspectRatio(16f / 9f)
                .focusLook(ring, shape, rest = if (isTarget) Ink.amber else Color.Transparent, restWidth = 2.dp, grow = true)
                .clip(shape).background(Ink.raised)
                .onFocusChanged { if (it.isFocused) onLit() }
                .onMenuKey(menu) { if (aired) click() }
                .clickable { if (aired) click() },
        ) {
            // With spoilers hidden, an aired episode not watched yet shows its picture blurred (dimmed where there's no blur).
            val hide = aired && Spoilers.hides(v, watched, item)
            if (v.thumbnail.isNotBlank()) AsyncImage(model = v.thumbnail, contentDescription = null, contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().then(if (hide && CAN_BLUR) Modifier.blur(18.dp) else Modifier), alpha = if (aired) 1f else 0.45f)
            if (hide && !CAN_BLUR && v.thumbnail.isNotBlank()) Box(Modifier.fillMaxSize().background(Ink.groundAt(0.82f)))
            else Text("E${v.episode}", fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = 40.sp, color = Ink.dim,
                modifier = Modifier.align(Alignment.Center))
            if (mark.isNotEmpty()) Text(mark, fontFamily = Mono, fontSize = T.small, color = if (loud) Ink.onAmber else Ink.onScrim,
                modifier = Modifier.align(Alignment.TopEnd).padding(8.dp).clip(RoundedCornerShape(4.dp))
                    .background(if (loud) Ink.amber else Ink.scrim).padding(horizontal = 6.dp, vertical = 2.dp))
            if (progress != null) Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(4.dp).background(Ink.scrim)) {
                Box(Modifier.fillMaxWidth(progress).height(4.dp).background(Ink.amber))
            }
        }
        Text("${v.episode}. " + v.title.ifBlank { "Episode ${v.episode}" }, fontFamily = Body, fontWeight = FontWeight.SemiBold,
            fontSize = T.body, color = if (aired) Ink.text else Ink.dim, maxLines = 1, overflow = TextOverflow.Ellipsis)
        val line = listOf(if (v.released.length >= 10) MetaParse.niceDate(v.released) else "", score).filter { it.isNotEmpty() }.joinToString("   ")
        if (line.isNotEmpty()) Text(line, fontFamily = Mono, fontSize = T.small, color = Ink.dim, maxLines = 1)
    }
}

// ── TV: the streams as a row (Stremio's), a tab for each add-on; Play best's pick is marked ──

@Composable
private fun StreamStrip(w: Watch, startAt: Long) {
    @Suppress("UNUSED_VARIABLE") val tick = Playback.answers
    val f = Playback.fetch
    val mine = f != null && Playback.videoId == w.videoId
    var addon by remember(w.videoId) { mutableStateOf<String?>(null) }
    val ranked = if (mine) Playback.ranked() else emptyList()
    val addons = ranked.map { it.first.addon }.filter { it.isNotBlank() }.distinct()
    Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("Streams" + (w.label.takeIf { it.isNotEmpty() }?.let { " · $it" } ?: ""), fontFamily = Display, fontWeight = FontWeight.Bold,
                fontSize = T.title, color = Ink.text)
            val head = when {
                !mine -> "not looked yet"
                !f!!.done -> "finding… ${f.found.size} so far"
                else -> "${f.found.size} found from ${f.addons.size} add-on${if (f.addons.size == 1) "" else "s"}"
            }
            Text(head, fontFamily = Mono, fontSize = T.meta, color = Ink.dim)
        }
        if (addons.size > 1) LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            item(key = "all") { ToolChip("All", on = addon == null) { addon = null } }
            items(addons, key = { "a:$it" }) { a -> ToolChip(a, on = addon == a) { addon = a } }
        }
        val list = ranked.filter { addon == null || it.first.addon == addon }
        PinOnTv(true, 0.dp) {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(top = 6.dp, bottom = 6.dp, end = 48.dp)) {
            if (!mine) item(key = "look") { StreamCard("Look for streams", "Finds what plays, as Play best does", "", false, false) { Playback.look(w) } }
            items(list, key = { "s" + it.first.order }) { (s, score) ->
                val picked = Playback.picked?.url == s.url
                val detail = if (score == null) "left out: " + Best.whyOut(s)
                    else listOf(listOf(s.addon, s.group).filter { it.isNotBlank() }.joinToString(" · "), Playback.warning(s)).filter { it.isNotEmpty() }.joinToString("  ")
                StreamCard(s.summary, detail, if (picked) "PLAY BEST'S PICK" else "", picked, score == null) { Playback.play(w, s, startAt) }
            }
            if (mine && f!!.done && ranked.isEmpty()) item(key = "none") {
                StreamCard("Nothing found", "More › Check streams, or Follow a stream", "", false, true) { Playback.look(w, fresh = true) }
            }
        }
        }
    }
}

@Composable
private fun StreamCard(text: String, detail: String, mark: String, picked: Boolean, out: Boolean, click: () -> Unit) {
    val ring = rememberFocus()
    val shape = RoundedCornerShape(12.dp)
    Column(
        Modifier.width(250.dp).heightIn(min = 104.dp)
            .focusLook(ring, shape, rest = if (picked) Ink.amber else Ink.line, grow = true).clip(shape)
            .background(if (picked) Ink.amberTint else if (ring.on) Ink.raised else Ink.groundAt(0.7f))
            .clickable(onClick = click)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        if (mark.isNotEmpty()) Badge(mark)
        Text(text, fontFamily = Body, fontWeight = FontWeight.Medium, fontSize = T.label, color = if (out) Ink.dim else Ink.text,
            maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (detail.isNotEmpty()) Text(detail, fontFamily = Mono, fontSize = T.small, color = Ink.dim, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

// ── The five round actions: Basket, Checkout, Lists, Follow, More ──

/**
 * A round action. On a TV the one the remote is on opens out to say what it is (as Stremio and
 * origin do); on a phone its word sits under it. Filled amber when it's on; [count] for Lists;
 * [nudge] outlines it in amber when it's the next step (Follow, when nothing plays yet).
 */
/**
 * Where it fits: the four tiers (the suggested one marked, with why), the optional whens, and Like or
 * Not for me (until the after-watch survey takes their place). Each press counts at once.
 */
/** Score: your own, out of 10 in halves; under it, what everyone else gave it (the sources you chose). */
@Composable
private fun ScorePanel(id: String, type: String, name: String, f: Full?, say: (String) -> Unit, close: () -> Unit) {
    PanelShell("Score · $name", if (LocalTv.current) "Out of 10, in halves: Left and Right, then OK" else "Out of 10, in halves", close) {
        ScoreTitle(id, type, name, f?.year?.take(4).orEmpty(), LocalTv.current) { msg -> say(msg); close() }
        OtherRatings(id.substringBefore(':'), f?.type ?: type, f?.rating.orEmpty()) { close(); Pages.open(RatingsPage) }
    }
}

/**
 * The title's ratings from MDBList, in the sources and order set in Ratings (shared with Classic), two to a
 * row. [imdb]: the rating its details carry, shown on its own without a key or when MDBList has nothing.
 */
@Composable
private fun OtherRatings(id: String, type: String, imdb: String, choose: () -> Unit) {
    val key = Shared.text("mdblistKey")
    var got by remember(id) { mutableStateOf(Ratings.known(id)) }
    var note by remember(id) { mutableStateOf("") }
    LaunchedEffect(id) {
        if (got != null || !id.startsWith("tt")) return@LaunchedEffect
        if (key.isBlank()) { note = "Add an MDBList key for more sources (You › Checks › Other keys)."; return@LaunchedEffect }
        note = "Looking them up…"
        ModernPlatform.async({ Ratings.load(key, type, id) }) { r ->
            got = r.getOrNull()
            note = r.exceptionOrNull()?.let { "MDBList didn't answer: " + Http.describe(it) }.orEmpty()
        }
    }
    val cfg = Ratings.Config(Ratings.Config.orderOf(Shared.text("ratingsOrder").ifEmpty { null }), Shared.flag("ratingsVotes"), Shared.flag("ratingsPercent"))
    val mine = got?.let { Ratings.list(it, cfg) }.orEmpty()
    val lines = mine.ifEmpty { if (imdb.isNotBlank()) listOf(Ratings.Line("IMDb", imdb, "")) else emptyList() }
    Text("RATINGS", fontFamily = Mono, fontSize = T.small, color = Ink.dim, letterSpacing = 1.5.sp, modifier = Modifier.padding(top = 14.dp))
    lines.chunked(2).forEach { pair ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            pair.forEach { l ->
                Column(Modifier.weight(1f)) {
                    Text(l.name, fontFamily = Body, fontSize = T.meta, color = Ink.dim, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(l.value, fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.title, color = Ink.text, maxLines = 1)
                        if (l.votes.isNotEmpty()) Text(l.votes + " votes", fontFamily = Mono, fontSize = T.small, color = Ink.dim, maxLines = 1)
                    }
                }
            }
            if (pair.size == 1) Spacer(Modifier.weight(1f))
        }
    }
    val said = note.ifEmpty { if (lines.isEmpty()) "No ratings yet from the sources you chose." else "" }
    if (said.isNotEmpty()) Text(said, fontFamily = Body, fontSize = T.meta, color = Ink.dim)
    Button("Choose ratings", kind = Kind.Quiet) { choose() }
}

@Suppress("unused")
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun FitsPanel(id: String, type: String, name: String, f: Full?, say: (String) -> Unit, close: () -> Unit) {
    val e = TiersModel.of(id)
    var tier by remember(id) { mutableStateOf(e?.tier) }
    var whens by remember(id) { mutableStateOf(e?.whens ?: emptySet()) }
    val (sug, why) = remember(id) { PlaylistGuess.guess(id, type, f) }
    val first = remember { androidx.compose.ui.focus.FocusRequester() }
    fun save(t: String?, w: Set<String>) { TiersModel.set(id, type, name, t, w) }
    PanelShell("Playlist · $name", if (tier == null || tier !in app.stremiolite.Tiers.PICK) "Save it for the right moment · sounds like ${app.stremiolite.Tiers.name(sug)}" else app.stremiolite.Tiers.line(tier!!), close, focus = first) {
        app.stremiolite.Tiers.PICK.forEach { t ->
            val chosen = tier == t
            val label = app.stremiolite.Tiers.name(t) + when { chosen -> "  ✓"; tier == null && t == sug -> "  · suggested"; else -> "" }
            Button(label, Modifier.fillMaxWidth().then(if ((tier ?: sug) == t) Modifier.focusRequester(first) else Modifier),
                kind = if (chosen || (tier == null && t == sug)) Kind.Main else Kind.Second) {
                tier = t; save(t, whens); say("In ${app.stremiolite.Tiers.name(t)}")
            }
            Text(app.stremiolite.Tiers.line(t), fontFamily = Body, fontSize = T.meta, color = Ink.dim, modifier = Modifier.padding(start = 4.dp, bottom = 4.dp))
        }
        if (tier != null) {
            Text("WHO FOR · OPTIONAL", fontFamily = Mono, fontSize = T.small, color = Ink.dim, letterSpacing = 1.5.sp, modifier = Modifier.padding(top = 8.dp))
            androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                app.stremiolite.Tiers.OCCASIONS.forEach { w ->
                    ToolChip(Routine.name(w), on = w in whens) {
                        whens = if (w in whens) whens - w else whens + w; save(tier, whens)
                    }
                }
            }
            Button("Take it out of ${app.stremiolite.Tiers.name(tier!!)}", Modifier.fillMaxWidth(), kind = Kind.Quiet) { tier = null; whens = emptySet(); save(null, emptySet()); say("Out of your playlists") }
        }
        // Your score (apart from the plan above): what threads and matches learn from.
        Text("YOUR SCORE", fontFamily = Mono, fontSize = T.small, color = Ink.dim, letterSpacing = 1.5.sp, modifier = Modifier.padding(top = 8.dp))
        ScoreTitle(id, type, name, f?.year?.take(4).orEmpty(), LocalTv.current, autoFocus = false) { msg -> say(msg) }
        // Its chance for you, and whether that's right: each answer teaches it (and checks its chances).
        val c = remember(id) { TitleChance.of(id, f?.genres.orEmpty()) }
        if (c != null && Extras.on) {
            var said by remember(id) { mutableStateOf("") }
            Text(c.text.uppercase() + " · RIGHT?", fontFamily = Mono, fontSize = T.small, color = Ink.dim, letterSpacing = 1.5.sp, modifier = Modifier.padding(top = 8.dp))
            androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("right" to "About right", "more" to "More my thing", "less" to "Less my thing").forEach { (k, label) ->
                    Button(if (said == k) "$label ✓" else label, kind = if (said == k) Kind.Main else Kind.Second) {
                        if (said.isEmpty()) { said = k; TitleChance.answer(id, type, name, c.chance, k); say("Thanks: it learns from that") }
                    }
                }
            }
        }
    }
}

@Composable
private fun RoundAction(icon: ImageVector, label: String, on: Boolean, tv: Boolean, modifier: Modifier = Modifier, count: Int = 0,
                        nudge: Boolean = false, circle: androidx.compose.ui.unit.Dp = 48.dp, short: String? = null,
                        side: Alignment.Horizontal = Alignment.CenterHorizontally, click: () -> Unit) {
    val ring = rememberFocus()
    val shape = RoundedCornerShape(50)
    val color = if (on) Ink.onAmber else if (nudge) Ink.amber else Ink.text
    val edge = if (on) Color.Transparent else if (nudge) Ink.amber else Ink.line
    val glyph: @Composable () -> Unit = {
        Box {
            Glyph(icon, color, IconSize.big)
            if (count > 0) Text("$count", fontFamily = Mono, fontWeight = FontWeight.Bold, fontSize = T.small, color = Ink.amber,
                modifier = Modifier.align(Alignment.TopEnd).padding(start = 22.dp).clip(RoundedCornerShape(50)).background(Ink.onAmber)
                    .padding(horizontal = 4.dp))
        }
    }
    if (tv) {
        Row(
            modifier.height(52.dp).widthIn(min = 52.dp)
                .focusLook(ring, shape, rest = edge, restWidth = if (nudge) 2.dp else 1.dp).clip(shape)
                .background(if (on) Ink.amber else if (ring.on) Ink.raised else Ink.groundAt(0.6f))
                .clickable(onClick = click)
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            glyph()
            if (ring.on) Text(label, fontFamily = Body, fontWeight = FontWeight.Medium, fontSize = T.label, color = color, maxLines = 1)
        }
    } else {
        Column(
            modifier.clip(RoundedCornerShape(12.dp)).clickable(onClick = click).padding(vertical = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                Modifier.size(circle).clip(shape).background(if (on) Ink.amber else Color.Transparent)
                    .border(if (nudge) 2.dp else 1.dp, edge, shape),
                contentAlignment = Alignment.Center,
            ) { glyph() }
            Text(short ?: label, fontFamily = Body, fontWeight = FontWeight.Medium, fontSize = T.small, color = if (nudge) Ink.amber else Ink.text,
                maxLines = 1, softWrap = false, modifier = Modifier.wrapContentWidth(side, unbounded = true))
        }
    }
}

/**
 * The title's actions as six round icons, lining up your watching:
 * - Basket: ready to watch: Next watch, Favourite, Pin (its word says where it sits).
 * - Checkout: one press, the supermarket way: its streams are checked, then you choose where it goes.
 * - Lists: your lists and shared ones in one panel, with a count once it's on any.
 * - Follow: a film: a stream, or a better stream; a show: new episodes, or new seasons. Outlined
 *   amber when nothing plays yet, as that's the next step.
 * - Like: Like or Not for me (or take it off), which steer For you.
 * - More: the trailer, from the start, check streams again, downloads, taking it off watched or Continue, IMDb.
 */
@Composable
private fun TitleActions(m: Meta, f: Full?, item: LibraryItems.Info?, w: Watch?, tv: Boolean, resuming: Boolean,
                         onFromStart: () -> Unit, onCheck: () -> Unit, nav: TitleNav? = null, onStreams: () -> Unit = {}) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    @Suppress("UNUSED_VARIABLE") val version = Library.version
    @Suppress("UNUSED_VARIABLE") val lv = MyListsModel.version
    @Suppress("UNUSED_VARIABLE") val sv = SharedModel.version
    val id = f?.id ?: m.id
    val type = f?.type ?: m.type
    val name = f?.name ?: m.name
    val year = f?.year ?: m.year
    val next = MyQueue.inNext(id)
    val basket = MyQueue.inBasket(id)
    val fav = MyQueue.isFavourite(id)
    val wait = MyQueue.waitingFor(id)
    val pinned = MyQueue.isPinned(id)
    var note by remember(id) { mutableStateOf("") }
    var open by remember(id) { mutableStateOf("") }
    // A confirmed "Take off watched" hides the choice straight away.
    var unwatched by remember(id) { mutableStateOf(false) }
    val tmdb = Shared.text("tmdbKey")
    fun browse(url: String) = runCatching { ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url))) }

    fun trailer() {
        val t = f ?: return
        fun go(url: String) = browse(Trailer.youtubeId(url)?.let { "https://www.youtube.com/watch?v=$it" } ?: url)
        if (t.trailerUrl.isNotBlank()) go(t.trailerUrl)
        else {
            // The add-on has none: look it up (TMDB), as Classic does.
            note = "Finding the trailer…"
            ModernPlatform.async({ Trailer.fromTmdb(tmdb, t.type, t.id) }) { r ->
                val url = r.getOrNull()
                if (url == null) note = "No trailer found for ${t.name}" else { note = ""; go(url) }
            }
        }
    }
    val waiting = wait != null && !wait.better
    val better = wait != null && wait.better
    // Only for something with no stream that plays (from this page's check, or Checkout's).
    // "Plays" means a stream that really opens (tested), as following a better stream and Checkout use.
    fun waitForStream() {
        fun go(known: NextStatus.Status?) {
            val refused = app.stremiolite.CheckOut.cantWaitForStream(known)
            if (refused != null) { note = refused.replace("use Wait for better instead", "follow a better stream instead"); return }
            MyQueue.waitForStream(id, type, name, year); (ctx as? android.app.Activity)?.let { WaitingCheck.ask(it) }
            note = if (better) "Now following a stream instead of a better one" else "Following: it moves to Ready when a stream turns up"
        }
        when {
            NextStatus.of(id) != null -> go(NextStatus.of(id))
            else -> {
                note = "Checking whether a stream really plays…"
                ModernPlatform.async({
                    NextStatus.check(HomeModel.addonsNow(), app.stremiolite.NextWatch.Entry(id, type, name, year, ""),
                        tmdbKey = tmdb, region = Shared.text("watchRegion").ifEmpty { "GB" })
                }) { r -> MyQueue.saveChecks(); go(r.getOrNull()) }
            }
        }
    }
    val f1 = Playback.fetch
    // Nothing that opens has been found for this title: Follow is the next step, not Play.
    val nothingPlays = (Playback.titleId == id && f1 != null && f1.done && !app.stremiolite.StreamParse.hasPlayable(f1.found)) ||
        Playback.noneOpens(w?.videoId) || NextStatus.of(id)?.let { it.group != NextStatus.Group.READY } == true
    fun waitForBetter() {
        if (nothingPlays) note = "Nothing plays yet, so there's nothing to beat: follow a stream instead"
        else {
            note = "Checking what's there now…"; (ctx as? android.app.Activity)?.let { WaitingCheck.ask(it) }
            MyQueue.waitForBetter(id, type, name, year) {
                note = if (it.startsWith("Waiting")) "Following: it moves to Ready when a better stream turns up" else it
                if (it.startsWith("Waiting")) QuickAsk.continuing(id, name)
            }
        }
    }
    // A show's following (new episodes, or only new seasons).
    val rec = if (type == "series") AccountLibrary.raw(app.stremiolite.Following.ID)?.let { runCatching { org.json.JSONObject(it) }.getOrNull() } else null
    val followed = type == "series" && app.stremiolite.Following.isFollowed(id, AccountLibrary.infos(), rec, Shared.flag("autoFollow"))
    val mode = if (followed) app.stremiolite.Following.mode(rec, id) else ""
    val following = wait != null || (followed && mode.isNotEmpty())

    // Where it sits among what's ready to watch, for the Basket icon's word.
    val ready = when { next -> "Next watch"; pinned -> "Pinned"; fav -> "Favourites"; else -> "" }
    val myOn = MyListsModel.all().count { MyListsModel.has(it, id) }
    val sharedOn = if (Kids.locked()) 0 else SharedModel.mine().count { s -> SharedModel.views[s.list]?.items?.any { it.title == id } == true }
    val lists = myOn + sharedOn
    val canTrailer = f != null && (f.trailerUrl.isNotBlank() || tmdb.isNotBlank())
    val nudge = type == "movie" && nothingPlays && !following
    // A phone spreads the six across; a TV keeps them together after Play best.
    // A phone: six circles spread edge to edge (the first on the text's left edge, the last on the right),
    // as big as fit up to 48dp; their words may reach a little past the circles.
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.then(if (tv) Modifier else Modifier.fillMaxWidth())) {
    val circle = if (tv) 48.dp else minOf(48.dp, (maxWidth - 6.dp * 5) / 6)
    Row(
        Modifier.then(if (tv) Modifier else Modifier.fillMaxWidth()),
        horizontalArrangement = if (tv) Arrangement.spacedBy(14.dp) else Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top,
    ) {
        val each = if (tv) Modifier else Modifier.width(circle)
        // On a TV each button has its place on the page's map (Left and Right go along them).
        fun at(i: Int): Modifier = if (nav == null) each else each.focusRequester(nav.acts[i]).onFocusChanged { nav.held("act$i", it.hasFocus); if (it.hasFocus) { nav.at = Zone.ACTIONS; nav.act = i } }
        RoundAction(Icons.Outlined.ShoppingBasket, if (ready.isEmpty()) "Basket" else "In $ready", ready.isNotEmpty(), tv, at(0), circle = circle,
            short = "Basket", side = Alignment.Start) { open = "basket" }
        RoundAction(Icons.Outlined.ShoppingCartCheckout, if (basket) "In Checkout" else "Checkout", basket, tv, at(1), circle = circle, short = "Checkout") {
            MyQueue.toggleBasket(id, type, name, year)
            note = if (basket) "Taken off Checkout" else "In Checkout: its streams are checked, then you choose where it goes (Basket › Checkout)"
        }
        // Lists: your playlists (On repeat, My thing, Big night) and your own lists, together.
        val inPlaylist = TiersModel.of(id)?.tier in app.stremiolite.Tiers.PICK
        val onLists = lists + (if (inPlaylist) 1 else 0)
        RoundAction(Icons.Outlined.BookmarkBorder, if (onLists > 0) "On $onLists list${if (onLists == 1) "" else "s"}" else "Lists", onLists > 0, tv, at(2), circle = circle, count = onLists, short = "Lists") { open = "lists" }
        RoundAction(if (following) Icons.Outlined.NotificationsActive else Icons.Outlined.NotificationsNone, if (following) "Following" else "Follow",
            following, tv, at(3), nudge = nudge, circle = circle, short = "Follow") { open = "follow" }
        // Your score out of 10 (it ranks it among the rest).
        val ranked = RankModel.of(id)
        RoundAction(Icons.Outlined.StarBorder, ranked?.let { "Your ${it.shown}" } ?: "Score", ranked != null, tv, at(4), circle = circle,
            short = ranked?.let { "Your ${it.shown}" } ?: "Score") { open = "like" }
        RoundAction(Icons.Outlined.MoreHoriz, "More", false, tv, at(5), circle = circle, side = Alignment.End) { open = "more" }
    }
    }
    // A download under way or done (phone) shows here; starting one is in More.
    if (!tv && w != null && Offline.item(w.videoId) != null) DownloadButtons(w, f)
    // Where it already sits in your watching, at a glance (no panel to open to find out).
    val sits = buildList {
        if (ready.isNotEmpty()) add("in " + ready.lowercase())
        if (pinned && ready != "Pinned") add("pinned")
        TiersModel.of(id)?.let { add(app.stremiolite.Tiers.name(it.tier).lowercase()) }
        LikesModel.of(id)?.let { add(LikesModel.word(it).lowercase()) }
        if (basket) add("in checkout")
        MyListsModel.all().filter { MyListsModel.has(it, id) }.forEach { add(it.name) }
        if (!Kids.locked()) SharedModel.mine().forEach { sl -> SharedModel.views[sl.list]?.let { v -> if (v.items.any { it.title == id }) add(v.name) } }
        if (type == "movie") wait?.let { add(quiet(Queue.waitingLine(it).substringAfter(' '))) }
        else if (followed && mode.isNotEmpty()) add(if (mode.contains("season")) "following new seasons" else "following new episodes")
    }
    if (sits.isNotEmpty()) Text(sits.joinToString("  ·  "), fontFamily = Mono, fontSize = T.meta, color = Ink.dim, maxLines = if (tv) 1 else 2, overflow = TextOverflow.Ellipsis)
    // What a press just did ("Added to Next watch"), as the app's one short message at the bottom.
    LaunchedEffect(note) { if (note.isNotEmpty()) { Say.it(note); note = "" } }
    // The remote's Menu key, anywhere on the page: More.
    val menuAt = remember { TitleTv.menu }
    LaunchedEffect(TitleTv.menu) { if (TitleTv.menu != menuAt) open = "more" }

    when (open) {
        "basket" -> ActionPanel(
            "Basket · $name",
            line = if (ready.isEmpty()) "Ready to watch: line it up next, keep it as a favourite, or pin it." else "In $ready" + if (pinned && ready != "Pinned") " · pinned" else "",
            actions = listOf(
                Action(if (next) "Take off Next watch" else "Add to Next watch", main = !next) {
                    MyQueue.toggleNext(id, type, name, year); note = if (next) "Removed from Next watch" else "Added to Next watch"
                },
                Action(if (fav) "Take off Favourites" else "Add to Favourites") {
                    MyQueue.toggleFavourite(id, type, name); note = if (fav) "Removed from Favourites" else "Added to Favourites"
                },
                Action(if (pinned) "Unpin" else "Pin") {
                    MyQueue.togglePin(id, type, name, year); note = if (pinned) "Unpinned" else "Pinned: in Basket › Pinned, and its alerts are ones to act on"
                },
            ),
        ) { open = "" }
        "follow" -> ActionPanel(
            "Follow · $name",
            line = if (type == "movie") (if (nothingPlays) "Nothing plays yet. " else "") + "It moves to Ready when what you follow turns up."
                else "You'll hear when new ones come out.",
            actions = buildList {
                if (type == "movie") {
                    add(Action(if (waiting) "Stop following a stream" else "Follow: a stream", main = nothingPlays && !waiting) {
                        if (waiting) { MyQueue.removeWaiting(id); note = "Stopped following" } else waitForStream()
                    })
                    add(Action(if (better) "Stop following a better stream" else "Follow: a better stream", main = !nothingPlays && !better) {
                        if (better) { MyQueue.removeWaiting(id); note = "Stopped following" } else waitForBetter()
                    })
                } else {
                    // Waiting for its first stream (New streams) is a follow too: choosing how to follow, or
                    // stopping, takes it off that list so it's in one place only.
                    val streamWait = app.stremiolite.WaitingList.parse(AccountLibrary.raw(app.stremiolite.WaitingList.ID)).any { it.id == id }
                    fun follow(how: String, said: String) {
                        if (streamWait) MyQueue.removeWaiting(id)
                        AccountLibrary.put(Account.authKey, app.stremiolite.Following.follow(rec, id, name, how)); note = said
                        QuickAsk.checkout(id, name)
                    }
                    add(Action(if (mode == app.stremiolite.Following.EPISODES) "Following: new episodes ✓" else "Follow: new episodes", main = mode.isEmpty()) {
                        if (mode != app.stremiolite.Following.EPISODES) follow(app.stremiolite.Following.EPISODES, "Following: you'll hear about new episodes and seasons")
                    })
                    add(Action(if (mode == app.stremiolite.Following.SEASONS) "Following: new seasons ✓" else "Follow: only new seasons") {
                        if (mode != app.stremiolite.Following.SEASONS) follow(app.stremiolite.Following.SEASONS, "Following: you'll hear when a new season starts")
                    })
                    if ((followed && mode.isNotEmpty()) || streamWait) add(Action("Stop following") {
                        if (streamWait) MyQueue.removeWaiting(id)
                        AccountLibrary.put(Account.authKey, app.stremiolite.Following.unfollow(rec, id)); note = "Stopped following $name"
                    })
                }
            },
        ) { open = "" }
        "lists" -> ListsPanel(id, type, name, year, { note = it }) { open = "" }
        "like" -> ScorePanel(id, type, name, f, { note = it }) { open = "" }
        "likeOld" -> {
            val v = LikesModel.of(id)
            ActionPanel(
                "Like · $name",
                line = "Likes steer For you: more like what you liked, nothing like what's not for you.",
                actions = buildList {
                    add(Action(if (v == app.stremiolite.Likes.UP) "Liked ✓" else "Like", main = v == null) {
                        LikesModel.set(id, type, name, app.stremiolite.Likes.UP); note = "Liked: For you will find more like it"
                    })
                    add(Action(if (v == app.stremiolite.Likes.DOWN) "Not for me ✓" else "Not for me") {
                        LikesModel.set(id, type, name, app.stremiolite.Likes.DOWN); note = "Not for me: For you won't suggest it, or anything because of it"
                    })
                    if (v != null) add(Action("Take my verdict off") { LikesModel.set(id, type, name, null); note = "Verdict taken off" })
                },
            ) { open = "" }
        }
        "more" -> {
            val watchedFilm = type == "movie" && item?.filmWatched == true && !unwatched
            val going = item?.continuing == true && item.offset > 1
            ActionPanel(name, actions = buildList {
                if (resuming) add(Action("Play from the start", main = true) { onFromStart() })
                if (canTrailer) add(Action("Trailer", main = !resuming) { trailer() })
                // On the stick the other streams are here (a phone has its link under Play best).
                if (tv && w != null) add(Action("Other streams") { onStreams() })
                if (w != null) add(Action("Check streams") { onCheck(); note = "Looking for streams again…" })
                if (!tv && w != null && Offline.item(w.videoId) == null) add(Action("Download" + if (w.label.isNotEmpty()) " " + w.label else "") { Pages.open(DownloadPage.Choose(w)) })
                if (!tv && f != null && f.type != "movie" && f.videos.isNotEmpty()) add(Action("Download episodes") {
                    Pages.open(DownloadPage.Episodes(f) { v -> TitleWatch.of(f, v) })
                })
                if (watchedFilm) add(Action("Take off watched") {
                    unwatched = true; MyQueue.removeWatched(Queue.Item(id, type, name, year, "", id)) { note = it }
                })
                if (going) add(Action("Take off Continue watching") { MyQueue.removeFromContinue(id); note = "Removed from Continue watching" })
            }) { open = "" }
        }
    }
}

/**
 * One Lists panel for your lists and shared ones: a tick on each list it's on (press to add or take
 * off), the shared lists only if you're in any, and New list… with this title already on it.
 */
@Composable
private fun ListsPanel(id: String, type: String, name: String, year: String, say: (String) -> Unit, onClose: () -> Unit) {
    var naming by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { SharedModel.refresh() }
    val first = remember { FocusRequester() }
    PanelShell("Lists · $name", "", onClose, focus = first) {
        @Suppress("UNUSED_VARIABLE") val v = Library.version
        @Suppress("UNUSED_VARIABLE") val lv = MyListsModel.version
        @Suppress("UNUSED_VARIABLE") val sv = SharedModel.version
        val mine = MyListsModel.all()
        val shared = if (Kids.locked()) emptyList() else SharedModel.mine()
        var placed = false
        fun Modifier.firstOne(): Modifier = if (placed) this else { placed = true; this.focusRequester(first) }
        // Your playlists (one at a time; choosing another moves it there): when you'll watch it, not a verdict.
        Text("Playlists", fontFamily = Mono, fontSize = T.meta, color = Ink.dim)
        var tierHere by remember(id) { mutableStateOf(TiersModel.of(id)) }
        app.stremiolite.Tiers.PICK.forEach { t ->
            val there = tierHere?.tier == t
            Button(if (there) "✓  ${app.stremiolite.Tiers.plural(t)}" else app.stremiolite.Tiers.plural(t), Modifier.fillMaxWidth().firstOne(), kind = if (there) Kind.Main else Kind.Second) {
                TiersModel.set(id, type, name, if (there) null else t, tierHere?.whens ?: emptySet())
                tierHere = TiersModel.of(id)
                say(if (there) "Off ${app.stremiolite.Tiers.plural(t)}" else "On ${app.stremiolite.Tiers.plural(t)}")
            }
        }
        if (mine.isEmpty() && shared.isEmpty()) Text("Make a list, with this on it.", fontFamily = Body, fontSize = T.label, color = Ink.dim)
        if (mine.isNotEmpty()) Text("Your lists", fontFamily = Mono, fontSize = T.meta, color = Ink.dim)
        mine.forEach { l ->
            val there = MyListsModel.has(l, id)
            Button(if (there) "✓  ${l.name}" else l.name, Modifier.fillMaxWidth().firstOne(), kind = if (there) Kind.Main else Kind.Second) {
                val now = MyListsModel.toggle(l, id, type, name, year)
                say(if (now) "On ${l.name}: in Basket › ${l.name}" else "Taken off ${l.name}")
            }
        }
        if (shared.isNotEmpty()) {
            Text("Shared lists", fontFamily = Mono, fontSize = T.meta, color = Ink.dim, modifier = Modifier.padding(top = 6.dp))
            shared.forEach { s ->
                val already = SharedModel.views[s.list]?.items?.any { it.title == id } == true
                val shown = SharedModel.views[s.list]?.name ?: s.name
                Button(if (already) "✓  $shown" else shown, Modifier.fillMaxWidth().firstOne(), kind = if (already) Kind.Main else Kind.Second) {
                    if (already) say("Already on $shown: take it off from the list's page")
                    else {
                        say("Adding to $shown…")
                        SharedModel.run(s, { app.stremiolite.SharedLists.add(it, id, if (type == "series") "series" else "movie", name, year) }) { e ->
                            say(e ?: "On $shown: everyone there can vote for it")
                        }
                    }
                }
            }
        }
        Button("New list…", Modifier.fillMaxWidth().firstOne(), icon = Icons.Outlined.Add, kind = Kind.Quiet) { naming = true }
        Button("Done", Modifier.fillMaxWidth(), kind = Kind.Quiet, click = onClose)
    }
    if (naming) NameDialog("New list, with $name on it", "") { n ->
        naming = false
        if (n != null) {
            val listId = MyListsModel.make(n)
            MyListsModel.byId(listId)?.let { MyListsModel.toggle(it, id, type, name, year) }
            say("Made $n, with $name on it")
        }
    }
}

// ── Details: your history with it, then everything about it (Classic's lines below the lists) ──

@Composable
private fun DetailsSection(f: Full, item: LibraryItems.Info?, tv: Boolean, openTitle: (Meta) -> Unit, story: Boolean = false, part: String = "all") {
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
        if (part != "more" && mdb.isNotBlank() && f.id.startsWith("tt") && scores == null)
            ModernPlatform.async({ Ratings.load(mdb, f.type, f.id) }) { r -> r.getOrNull()?.let { scores = it } }
        if (part != "more" && tmdb.isNotBlank() && (f.type == "movie" || f.type == "series")) {
            ModernPlatform.async({ WhereToWatch.load(tmdb, f.type, f.id, f.imdbUrl, region) }) { r ->
                r.onSuccess { where = it; whereNote = "" }.onFailure { whereNote = "Couldn't look it up: " + Http.describe(it) }
            }
            // Your country's age rating when the details have none (before MDBList's US one).
            if (f.certification.isBlank()) ModernPlatform.async({ app.stremiolite.AgeRatings.fetch(tmdb, region, f.type, f.id); app.stremiolite.AgeRatings.save() }) { ages++ }
        }
        if (part != "info" && tmdb.isNotBlank() && (f.type == "movie" || f.type == "series")) {
            if (similar == null) ModernPlatform.async({ ForYou.findSimilar(tmdb, f.type, f.id, f.name) }) { r -> similar = r.getOrNull() ?: emptyList() }
        }
    }
    fun browse(url: String) = runCatching { ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url))) }

    if (part != "more") {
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
    if (sc != null && (sc.scores.isNotEmpty() || sc.overall > 0)) InfoLine("Ratings", Ratings.lines(sc, cfg, 1).joinToString("  ·  "))
    else if (f.rating.isNotBlank()) InfoLine("IMDb rating", "★ ${f.rating}")
    @Suppress("UNUSED_VARIABLE") val a = ages
    Ratings.ageLine(f.certification, sc, f.id).takeIf { it.isNotEmpty() }?.let { InfoLine("Age rating", it) }
    if (f.runtime.isNotBlank()) InfoLine("Runtime", hoursMinutes(f.runtime))
    if (f.genres.isNotEmpty()) InfoLine("Genres", f.genres.joinToString(", "))
    if (f.director.isNotEmpty()) InfoLine("Director", f.director.take(3).joinToString(", "))
    if (f.cast.isNotEmpty()) InfoLine("Cast", f.cast.take(4).joinToString(", "))
    DetailExtras.facts(f, DetailExtras.today()).filter { it.first != "Age rating" }.forEach { (k, v) -> InfoLine(k, v) }
    var trailerNote by remember(f.id) { mutableStateOf("") }
    // Not out yet: put its release day in the phone's calendar (as Classic). The trailer is a round action at the top.
    val outDay = f.releasedDay.takeIf { f.type == "movie" && it.length >= 10 && it > DetailExtras.today() }
    // On a TV there's no browser to open IMDb in, so no link.
    if ((f.imdbUrl.isNotBlank() && !tv) || outDay != null) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (f.imdbUrl.isNotBlank() && !tv) Button("IMDb page", icon = Icons.AutoMirrored.Outlined.OpenInNew, kind = Kind.Quiet) { browse(f.imdbUrl) }
        if (outDay != null) Button("Add to calendar", icon = Icons.Outlined.EventAvailable, kind = Kind.Quiet) {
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
    if (trailerNote.isNotEmpty()) Text(trailerNote, fontFamily = Mono, fontSize = T.meta, color = Ink.amber)

    if (f.type == "movie" || f.type == "series") {
        Section("Where to watch (${WhereToWatch.regionName(region)})")
        val w = where
        when {
            tmdb.isBlank() -> Text("Add a TMDB key to see this (You › Checks › Other keys).", fontFamily = Body, fontSize = T.label, color = Ink.dim)
            w == null -> Text(whereNote, fontFamily = Body, fontSize = T.label, color = Ink.dim)
            else -> {
                w.released.forEach { (k, v) -> InfoLine(k, v) }
                listOf("Included with" to w.included, "Free" to w.free, "Rent" to w.rent, "Buy" to w.buy).forEach { (label, names) ->
                    if (names.isNotEmpty()) InfoLine(label, names.joinToString(", "))
                }
                if (w.included.isEmpty() && w.free.isEmpty() && w.rent.isEmpty() && w.buy.isEmpty())
                    Text("Not on any ${WhereToWatch.regionName(region)} service just now.", fontFamily = Body, fontSize = T.label, color = Ink.dim)
                if (w.link.isNotBlank()) Button("All the options", Modifier.fillMaxWidth(), icon = Icons.AutoMirrored.Outlined.OpenInNew) { browse(w.link) }
                Text("Where-to-watch data from JustWatch, via TMDB.", fontFamily = Body, fontSize = T.small, color = Ink.dim)
            }
        }
    }

    if (story && f.description.isNotBlank()) {
        Section("About")
        Text(f.description, fontFamily = Body, fontSize = T.body, lineHeight = if (tv) 24.sp else 22.sp, color = Ink.text)
    }
    InfoLine("Details from", f.source)
    }

    val more = similar
    if (part != "info" && tmdb.isNotBlank() && (f.type == "movie" || f.type == "series")) {
        Section("More like this")
        when {
            more == null -> Notice("Finding similar titles…", Mood.Loading)
            more.isEmpty() -> Notice("Nothing similar found.")
            else -> LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                items(more.distinctBy { it.id }, key = { it.id }) { p ->
                    val mm = Meta(p.id, p.type, p.name, p.year, "", "", emptyList(), "", poster = Library.poster(p.id))
                    Poster(mm, tv, showName = false) { openTitle(mm) }
                }
            }
        }
    }
}

@Composable
private fun Section(title: String) {
    Text(title, fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.title, color = Ink.text, modifier = Modifier.padding(top = 14.dp))
}

/** "Runtime    1h48min": a label and its value, lined up like Classic's. */
@Composable
private fun InfoLine(label: String, value: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(label, fontFamily = Body, fontSize = T.label, color = Ink.dim, modifier = Modifier.width(110.dp))
        Text(value, fontFamily = Body, fontSize = T.label, color = Ink.text, modifier = Modifier.weight(1f))
    }
}

/** An icon above a short word; filled amber with a tick once it's on (on a list, waiting). */
@Composable
internal fun Tile(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, on: Boolean, modifier: Modifier, click: () -> Unit) {
    val ring = rememberFocus()
    val shape = RoundedCornerShape(12.dp)
    val color = if (on) Ink.onAmber else Ink.text
    Column(
        modifier.heightIn(min = 64.dp).focusLook(ring, shape, rest = if (on) Ink.amber else Ink.line).clip(shape)
            .background(if (on) Ink.amber else if (ring.on) Ink.raised else Color.Transparent)
            .clickable(onClick = click)
            .padding(horizontal = 6.dp, vertical = 9.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterVertically),
    ) {
        Box {
            Glyph(icon, color, IconSize.big)
            if (on) Box(Modifier.align(Alignment.TopEnd).padding(start = 18.dp).clip(RoundedCornerShape(8.dp)).background(Ink.onAmber)) {
                Glyph(Icons.Outlined.Check, Ink.amber, IconSize.tiny)
            }
        }
        Text(label, fontFamily = Body, fontWeight = FontWeight.Medium, fontSize = T.label, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
            fontSize = T.title, color = Ink.text)
        InfoLine("Episode", "Season ${v.season}, episode ${v.episode}")
        if (v.released.length >= 10) InfoLine("Released", MetaParse.niceDate(v.released))
        score?.let { InfoLine("Rating", Ratings.episodeLine(it, cfg)) }
        if (v.overview.isNotBlank()) Text(v.overview, fontFamily = Body, fontSize = T.body, color = Ink.text)
        else Text("No description yet", fontFamily = Mono, fontSize = T.meta, color = Ink.dim)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (next != null) Button("Next: " + WatchState.label(next) + "  " + next.title.ifBlank { "Episode ${next.episode}" }, Modifier.weight(1f)) { pickNext(next) }
            Button("Back to the show") { pickNext(null) }
        }
    }
}



/** Hide spoilers (You › Watching): episodes not watched yet keep their pictures blurred and their stories hidden. */
object Spoilers {
    val on: Boolean get() = Shared.flag("hideSpoilers")
    /** [v] is hidden: the setting's on, it isn't watched and it isn't started. */
    fun hides(v: Video, watched: Set<String>, item: LibraryItems.Info?): Boolean =
        on && v.id !in watched && WatchState.progress(item, v.id) == null
}
