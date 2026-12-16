@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package app.stremonino.modern

import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material.icons.outlined.ThumbDown
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.background
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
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
    LaunchedEffect(Unit) { HomeModel.loadOnce(); TastePicks.ensure() }
    val libNow = Library.version; val groupsNow = GroupsModel.version
    LaunchedEffect(libNow, groupsNow) { if (BlueLine.on) { kotlinx.coroutines.delay(1_500); ProfileNew.ensure() } }
    // Can't decide? after four minutes here without playing (once a visit, and only with tiers to pick from).
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(4 * 60_000L)
        if (Extras.on && !CantDecide.shownThisVisit && TiersModel.all().isNotEmpty() && TitleOpen.id == null) { CantDecide.shownThisVisit = true; CantDecide.open = true }
    }
    CantDecideCard(onOpen)
    val pad = Space.side(tv)
    val version = Library.version
    val going = remember(version) { Library.continuing().take(20) }
    val marks = remember(version) { MyQueue.lists().marks }
    // A TV starts on Continue (or the first row's first poster), or comes back to where it was.
    ComeBack("browse") {
        if (going.isNotEmpty()) Spots.of("browse:continue")
        else HomeModel.rows.firstOrNull()?.let { Spots.of("browse:" + it.key) }
    }
    Column(Modifier.fillMaxSize()) {
    if (tv) InfoBand(marks)
    // On a TV the lit row moves up under the band (its name still showing above it), and the lit poster
    // stays at the left edge (as Stremio).
    Box(Modifier.weight(1f).fillMaxWidth()) {
    PinOnTv(tv, 46.dp) {
    LazyColumn(
        Modifier.fillMaxSize().then(if (tv) Modifier else Modifier.statusBarsPadding()),
        state = HomeModel.scroll,
        contentPadding = PaddingValues(top = if (tv) 4.dp else Space.top(tv), bottom = if (tv) 300.dp else 28.dp),
        verticalArrangement = Arrangement.spacedBy(Space.part(tv)),
    ) {
        item(key = "head") {
            Column(Modifier.padding(horizontal = pad), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (!tv) ScreenTop("Browse", tv, line = if (HomeModel.rows.isEmpty()) "" else "${HomeModel.rows.size} rows · for browsing")
                // A phone: what's lined up (Ready, then Next watch) as a hero that turns over by itself,
                // and chips for films, shows or the Index (the stick has the band and the rail instead).
                if (!tv) {
                    Hero(onOpen)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ToolChip("All", on = BrowseFocus.kind == "") { BrowseFocus.kind = "" }
                        ToolChip("Films", on = BrowseFocus.kind == "movie") { BrowseFocus.kind = "movie" }
                        ToolChip("Shows", on = BrowseFocus.kind == "series") { BrowseFocus.kind = "series" }
                        ToolChip("Index ›") { TabNav.request = Tab.Index }
                    }
                }
                StreamBanner(tv)
                if (HomeModel.status.isNotEmpty()) {
                    val failed = HomeModel.status.startsWith("Couldn't")
                    Notice(HomeModel.status, if (failed) Mood.Problem else Mood.Loading, if (failed) "Try again" else null) { HomeModel.reload() }
                }
            }
        }
        if (going.isNotEmpty()) item(key = "continue") { ContinueRow(going, tv, pad, onOpen) }
        // Your tiers for now, then Samples like them (once titles have a tier), before the rest.
        @Suppress("UNUSED_VARIABLE") val tv2 = Routine.version
        NowRows.rows().forEach { row -> item(key = row.key) { RowOfPosters(row, tv, pad, marks, onOpen) } }
        // Nothing to go on yet: an invitation to the welcome (a minute of favourites).
        if (Welcome.due()) item(key = "welcome") {
            Column(Modifier.padding(horizontal = pad), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Help us get to know you", fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.title, color = Ink.text)
                Text("Tell us three favourites and your own lists start making themselves.", fontFamily = Body, fontSize = T.meta, color = Ink.dim)
                Button("Tell us 3 favourites", primary = true) { Pages.open(WelcomePage) }
            }
        }
        val kind = if (tv) "" else BrowseFocus.kind
        items(HomeModel.rows.filter { (kind.isEmpty() || it.catalog.type == kind) }, key = { it.key }) { row -> RowOfPosters(row, tv, pad, marks, onOpen) }
    }
    }
    }
    }
}

/**
 * On a TV, what's lit is brought to the start of its list rather than just into view: a row to the
 * top (under the band), a poster to the left edge ([lead] in from it). A phone scrolls as usual.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun PinOnTv(tv: Boolean, lead: Dp, content: @Composable () -> Unit) {
    if (!tv) { content(); return }
    val px = with(androidx.compose.ui.platform.LocalDensity.current) { lead.toPx() }
    val spec = remember(px) {
        object : androidx.compose.foundation.gestures.BringIntoViewSpec {
            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float = offset - px
            @Suppress("OVERRIDE_DEPRECATION")
            override val scrollAnimationSpec: androidx.compose.animation.core.AnimationSpec<Float> = Motion.row(330)
        }
    }
    androidx.compose.runtime.CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides spec, content = content)
}

/** The poster the remote is on, on Browse (a TV shows its details in [InfoBand]). */
/**
 * Age ratings as shown on the title page and Browse: the UK's (your region's) from TMDB, else the US
 * one, else what the title's details say. [ask] looks one up in the background (with your TMDB key);
 * [version] goes up when one arrives, so what shows it redraws.
 */
/** Ratings for posters whose row sent none: from details already loaded, MDBList's, or a quiet lookup (two at a time). */
object PosterFacts {
    var version by mutableStateOf(0)
        private set
    private val asked = java.util.Collections.synchronizedSet(HashSet<String>())
    private val waiting = java.util.concurrent.ConcurrentLinkedQueue<Pair<String, String>>()
    @Volatile private var running = 0

    /**
     * The one rating a title shows everywhere (poster, title page, the rating filter): the title page's own
     * (its details, kept once seen), else MDBList's IMDb, else what the row sent. One decimal.
     */
    fun rating(id: String, type: String, row: String = ""): String? {
        val t = if (type == "movie") "movie" else "series"
        val tt = id.substringBefore(':')
        fun ok(s: String?) = s?.trim()?.toDoubleOrNull()?.takeIf { it > 0 }
        val v = ok(app.stremiolite.TitleDetails.known(t, tt)?.rating)?.also { app.stremiolite.Predict.merit(tt, it.toString()) }
            ?: app.stremiolite.Predict.merit(tt, "")
            ?: app.stremiolite.Ratings.known(tt)?.scores?.get("imdb")?.value?.takeIf { it > 0 }
            ?: ok(row)
        return v?.let { String.format(java.util.Locale.UK, "%.1f", it) }
    }
    fun ratingValue(id: String, type: String, row: String = ""): Double? = rating(id, type, row)?.toDoubleOrNull()

    /** Asks for a title's details (its rating) if they aren't kept yet. */
    fun want(id: String, type: String) {
        val tt = id.substringBefore(':')
        if (app.stremiolite.Predict.merit(tt, "") == null && app.stremiolite.TitleDetails.known(if (type == "movie") "movie" else "series", tt) == null) ask(id, type)
    }

    fun ask(id: String, type: String) {
        val tt = id.substringBefore(':')
        if (!tt.startsWith("tt") || (type != "movie" && type != "series") || !asked.add(tt)) return
        waiting += tt to type
        pump()
    }

    @Synchronized private fun pump() {
        while (running < 2) {
            val (id, type) = waiting.poll() ?: return
            running++
            ModernPlatform.async({
                val all = HomeModel.addonsNow()
                val f = app.stremiolite.TitleDetails.load(all, HomeModel.metaSource(all, type, id), type, id)
                // Kept, so the poster shows the title page's rating after the details are gone from memory.
                f.rating.trim().toDoubleOrNull()?.takeIf { it > 0 }?.let { app.stremiolite.Predict.merit(id, it.toString()) }
            }) { synchronized(this) { running-- }; version++; pump() }
        }
    }
}

object AgeNow {
    var version by mutableStateOf(0)
        private set
    private val asking = java.util.Collections.synchronizedSet(HashSet<String>())

    fun of(id: String, details: String = ""): String = app.stremiolite.AgeRatings.shown(id) ?: details
    /** Something about ratings changed (a title's details came in): redraw. */
    fun ping() { version++ }

    fun ask(id: String, type: String) {
        val key = Shared.text("tmdbKey")
        if (key.isBlank() || (type != "movie" && type != "series") || app.stremiolite.AgeRatings.of(id) != null || !asking.add(id)) return
        val region = Shared.text("watchRegion").ifEmpty { "GB" }
        ModernPlatform.async({ app.stremiolite.AgeRatings.fetch(key, region, type, id); app.stremiolite.AgeRatings.save() }) { asking.remove(id); version++ }
    }
}

object BrowseFocus {
    var meta by mutableStateOf<Meta?>(null)
    /** Stories fetched for titles whose row sent none (a show in Continue watching), by id. */
    val stories = androidx.compose.runtime.mutableStateMapOf<String, String>()
    /** A show's state (Ended, Returning) from its details, by id, for the band's facts line. */
    val status = androidx.compose.runtime.mutableStateMapOf<String, String>()

    /** Phone: the chip picked above the rows ("" all, "movie" films, "series" shows). */
    var kind by mutableStateOf("")

    /** What the remote's Play button just did ("✓ In Checkout"), shown in the band for the lit title. */
    var flash by mutableStateOf("")

    /** The remote's Play button on a poster: into Checkout (its streams are checked), or out again. */
    fun checkout(m: Meta) {
        val was = MyQueue.inBasket(m.id)
        MyQueue.toggleBasket(m.id, m.type, m.name, m.year)
        Say.it(if (was) "${m.name}: taken off Checkout" else "✓ ${m.name} in Checkout: its streams are being checked")
    }
}

/**
 * On a TV, above Browse's rows (Stremio's band): the lit title's name, its details (year, film or
 * show, runtime, rating, genres, where it is in your Basket) and three lines of its story, with its
 * backdrop on the right fading into the page. The backdrop waits a moment, so flicking along a row
 * doesn't load a picture for every poster passed. "Browse" until the remote is on a poster.
 */
@Composable
private fun InfoBand(marks: Map<String, String>) {
    // The band follows the remote once it has rested a moment (a held key doesn't flicker through every title).
    val live = BrowseFocus.meta
    var m by remember { mutableStateOf(live) }
    LaunchedEffect(live?.id) { if (m != null && live != null) kotlinx.coroutines.delay(Motion.REST); m = live }
    var backdrop by remember { mutableStateOf("") }
    // No story from the row (Continue watching's shows): look it up once the remote has rested a moment.
    // Once the remote has rested a moment: the title's details (the story if the row sent none, a show's
    // Ended or Returning, the age rating they carry) and the UK age rating from TMDB, as the title page has.
    LaunchedEffect(m?.id) {
        val x = m ?: return@LaunchedEffect
        if (!x.id.startsWith("tt")) return@LaunchedEffect
        kotlinx.coroutines.delay(600)
        AgeNow.ask(x.id, x.type)
        if (BrowseFocus.stories.containsKey(x.id) && (x.type != "series" || BrowseFocus.status.containsKey(x.id))) return@LaunchedEffect
        ModernPlatform.async({ HomeModel.addonsNow().let { all -> app.stremiolite.TitleDetails.load(all, HomeModel.metaSource(all, x.type, x.id), x.type, x.id) } }) { r ->
            val full = r.getOrNull()
            BrowseFocus.stories[x.id] = full?.description.orEmpty()
            if (x.type == "series") BrowseFocus.status[x.id] = full?.statusText.orEmpty()
            AgeNow.ping()
        }
    }
    // Resting a few seconds on a poster: its trailer (You › Watching): IMDb's in our own player, behind
    // the title here or in the poster; else YouTube's in a small window here.
    var trailer by remember { mutableStateOf<String?>(null) }
    var trailerOn by remember { mutableStateOf(false) }
    val titleOpen = TitleOpen.id != null
    // The remote moving on stops a trailer at once (the band itself follows a moment later).
    LaunchedEffect(live?.id) {
        if (TrailerPlayer.titleId != live?.id) TrailerPlayer.stopIf("band", "poster")
        // Its picture starts loading now, so it's ready when the band follows.
        live?.let { Posters.prefetch(listOf(Posters.bandPicture(it)), poster = false) }
    }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val here = if (TrailerPreviews.inPoster) "poster" else "band"
    LaunchedEffect(m?.id, titleOpen, TrailerPreviews.on, here) {
        trailer = null; trailerOn = false
        val x = m
        // A title page opening takes this trailer over if it's that title's (it carries on there).
        if (titleOpen) { if (TrailerPlayer.titleId != TitleOpen.id?.substringBefore(':')) TrailerPlayer.stopIf("band", "poster"); return@LaunchedEffect }
        if (x == null || !TrailerPreviews.on || !x.id.startsWith("tt")) { TrailerPlayer.stopIf("band", "poster"); return@LaunchedEffect }
        // Back from its title page with its trailer still going: it carries on here.
        if (TrailerPlayer.take(x.id, here)) return@LaunchedEffect
        TrailerPlayer.stopIf("band", "poster", "title")
        kotlinx.coroutines.delay(2600)
        if (!TrailerPreviews.allowedNow(ctx, true)) return@LaunchedEffect
        TrailerPreviews.find(x.id, x.type) { f ->
            if (BrowseFocus.meta?.id != x.id || TitleOpen.id != null || f == null) return@find
            if (f.file != null) TrailerPlayer.play(x.id, f.file, if (TrailerPreviews.inPoster) "poster" else "band") else trailer = f.youtube
        }
    }
    DisposableEffect(Unit) { onDispose { TrailerPlayer.stopIf("band", "poster") } }
    // Behind the title: the trailer takes the backdrop's place (a little taller, into the lit row's
    // name), the picture giving way to it once it moves, and coming back when it ends.
    val ours = m != null && TrailerPlayer.titleId == m?.id && TrailerPlayer.place == "band"
    val behind = ours && TrailerPlayer.visible
    val veil by androidx.compose.animation.core.animateFloatAsState(if (behind) 0f else 1f, Motion.fade(if (behind) 900 else 450), label = "veil")
    val pictureAlpha by androidx.compose.animation.core.animateFloatAsState(if (trailerOn) 0.35f else 1f, Motion.fade(500), label = "dim")
    LaunchedEffect(m?.id) {
        BrowseFocus.flash = ""
        kotlinx.coroutines.delay(350)
        backdrop = m?.let { Posters.bandPicture(it) }.orEmpty()
    }
    Box(Modifier.fillMaxWidth().height(232.dp)) {
        if (ours) Box(Modifier.align(Alignment.TopEnd).fillMaxWidth(0.66f).wrapContentHeight(Alignment.Top, unbounded = true).height(296.dp)) {
            TrailerSurface(Modifier.fillMaxSize())
            // Shaded into the page on the left (the title stays readable) and below (into the rows).
            Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Brush.horizontalGradient(0f to Ink.ground, 0.32f to Ink.groundAt(0.6f), 0.6f to Color.Transparent)))
            Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Brush.verticalGradient(0.6f to Color.Transparent, 1f to Ink.ground)))
            // Until it moves (and as it ends) the page covers it.
            if (veil > 0.01f) Box(Modifier.fillMaxSize().background(Ink.groundAt(veil)))
        }
        androidx.compose.animation.Crossfade(backdrop, Modifier.align(Alignment.TopEnd).fillMaxWidth(0.62f).fillMaxHeight().graphicsLayer { alpha = if (ours) pictureAlpha * veil else pictureAlpha }, Motion.fade(420), label = "backdrop") { pic ->
        if (pic.isNotEmpty()) Box(Modifier.fillMaxSize()) {
            AsyncImage(model = pic, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Brush.horizontalGradient(0f to Ink.ground, 0.45f to Ink.groundAt(0.55f), 1f to Ink.groundAt(0.15f))))
            Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Brush.verticalGradient(0.55f to Color.Transparent, 1f to Ink.ground)))
        }
        }
        // YouTube's trailer (none on IMDb): its own small window, top right, with nothing over it.
        if (TrailerPreviews.on && trailer != null) Box(Modifier.align(Alignment.TopEnd).padding(top = 14.dp, end = 30.dp)) {
            TrailerWindow(trailer, 190.dp) { trailerOn = it }
        }
        androidx.compose.animation.Crossfade(m, animationSpec = Motion.fade(220), label = "band") { m ->
        Column(
            Modifier.widthIn(max = 560.dp).padding(start = Space.side(true), end = Space.side(true), top = Space.top(true)),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (m == null) {
                Text("Browse", fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.screen, color = Ink.text)
                return@Column
            }
            Text(m.name, fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.screen, color = Ink.text,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            ForYouTag(m.id, m.type, browse = true)
            // The same two lines as the title page: the facts, then the genres (a press of ▶‖ says what it did there for a moment).
            @Suppress("UNUSED_VARIABLE") val ages = AgeNow.version
            FactLines(m.type, m.year, m.runtime, m.rating, AgeNow.of(m.id), BrowseFocus.status[m.id].orEmpty(), m.genres, flash = BrowseFocus.flash,
                tag = filmTag(m.id, m.type, wait = 700))
            val story = m.description.ifEmpty { BrowseFocus.stories[m.id].orEmpty() }
            if (story.isNotEmpty()) Text(story, fontFamily = Body, fontSize = T.label, lineHeight = 21.sp, color = Ink.text,
                maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
        }
    }
}

/**
 * A recent film's IN CINEMAS or STREAMING (TMDB's dates, your key; "" otherwise). Looked up once the
 * remote has rested on it [wait] ms (Browse: not for every poster passed), then kept for a day.
 */
@Composable
fun filmTag(id: String, type: String, imdbUrl: String = "", wait: Long = 0, look: Boolean = true): String {
    val filmId = id.substringBefore(':')
    val region = Shared.text("watchRegion").ifEmpty { "GB" }
    val key = Shared.text("tmdbKey")
    var tag by androidx.compose.runtime.remember(filmId) {
        androidx.compose.runtime.mutableStateOf(app.stremiolite.WhereToWatch.known("movie", filmId, region)?.tag(System.currentTimeMillis()).orEmpty())
    }
    androidx.compose.runtime.LaunchedEffect(filmId, type) {
        if (!look || type != "movie" || key.isBlank() || tag.isNotEmpty() || app.stremiolite.WhereToWatch.known("movie", filmId, region) != null) return@LaunchedEffect
        if (wait > 0) kotlinx.coroutines.delay(wait)
        ModernPlatform.async({ app.stremiolite.WhereToWatch.load(key, "movie", filmId, imdbUrl, region) }) { r -> r.getOrNull()?.let { tag = it.tag(System.currentTimeMillis()) } }
    }
    return if (type == "movie") tag else ""
}

/**
 * A title's details in two lines, the same on Browse's band and the title page: Film or Show (amber),
 * year, runtime, rating, age rating and (a show) ended or returning; then the genres on a line of
 * their own, so they're never cut off. [flash] takes the genres' place for a moment (what ▶‖ did).
 */
@Composable
fun FactLines(type: String, year: String, runtime: String, rating: String, cert: String, status: String, genres: List<String>, flash: String = "", tag: String = "") {
    val kind = when (type) { "movie" -> "Film"; "series" -> "Show"; else -> "" }
    val rest = listOf(
        year, runtime.takeIf { it.isNotBlank() }?.let { hoursMinutes(it) }.orEmpty(),
        rating.takeIf { it.isNotBlank() }?.let { "★\u00A0$it" }.orEmpty(), cert, status,
    ).filter { it.isNotBlank() }
    val amber = Ink.amber
    val tv = LocalTv.current
    // A phone's column is narrow: tighter dots, and the facts may run onto a second line (breaking
    // only between them, never inside one) rather than being cut off.
    // A recent film's word at the end, outlined: IN CINEMAS (amber) or STREAMING (green).
    androidx.compose.foundation.layout.Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
    Text(androidx.compose.ui.text.buildAnnotatedString {
        if (kind.isNotEmpty()) withStyle(androidx.compose.ui.text.SpanStyle(color = amber, fontWeight = FontWeight.Bold)) { append(kind) }
        rest.forEach { r -> if (length > 0) append(if (tv) "\u00A0 ·  " else "\u00A0· "); append(r.replace(' ', '\u00A0')) }
        if (length == 0) append(" ")
    }, fontFamily = Mono, fontSize = T.meta, color = Ink.dim, maxLines = if (tv) 1 else 2, overflow = TextOverflow.Ellipsis,
        modifier = Modifier.weight(1f, fill = false))
    androidx.compose.animation.AnimatedVisibility(tag.isNotEmpty(), enter = androidx.compose.animation.fadeIn(Motion.fade(300)), exit = androidx.compose.animation.fadeOut(Motion.fade(200))) {
        val c = if (tag == "STREAMING") Ink.green else Ink.amber
        Text(tag, fontFamily = Mono, fontSize = T.small, color = c, letterSpacing = 1.sp, maxLines = 1,
            modifier = Modifier.border(1.dp, c, RoundedCornerShape(6.dp)).padding(horizontal = 7.dp, vertical = 2.dp))
    }
    }
    if (flash.isNotEmpty()) Text(flash, fontFamily = Mono, fontSize = T.meta, color = Ink.amber, maxLines = 1)
    else Text(genres.take(4).joinToString(", ").ifEmpty { " " }, fontFamily = Mono, fontSize = T.meta, color = Ink.dim,
        maxLines = 1, overflow = TextOverflow.Ellipsis)
}

/**
 * The phone's hero: what's lined up to watch (Ready first, then Next watch), one at a time on a wide
 * picture, turning over every few seconds. Tap opens it, where Play best is waiting.
 */
@Composable
private fun Hero(onOpen: (Meta) -> Unit) {
    val version = Library.version
    val picks = remember(version) {
        val q = MyQueue.lists()
        (q.ready.map { Triple(it.id.substringBefore(':'), it.type, it.name) to "READY" } +
            q.next.map { Triple(it.id.substringBefore(':'), if (it.isEpisode) "series" else it.type, it.show.ifEmpty { it.name }) to "NEXT WATCH" })
            .distinctBy { it.first.first }.take(6)
    }
    if (picks.isEmpty()) return
    var at by remember { mutableIntStateOf(0) }
    // A trailer on its way or playing holds the card on its title; it turns over once it's done.
    var looking by remember { mutableStateOf(false) }
    var touched by remember { mutableStateOf(0L) }
    val (t, label) = picks[at % picks.size]
    val (id, type, name) = t
    LaunchedEffect(picks.size) {
        while (true) {
            kotlinx.coroutines.delay(6_000)
            while (looking || (TrailerPlayer.place == "hero" && TrailerPlayer.titleId != null)) kotlinx.coroutines.delay(400)
            if (System.currentTimeMillis() - touched < 8_000L) continue
            at = (at + 1) % picks.size
        }
    }
    // The title on the card: after a moment, its trailer plays in the card (on Wi-Fi, You › Watching).
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val titleOpen = TitleOpen.id != null
    LaunchedEffect(id, titleOpen, TrailerPreviews.on, HeroTrailers.on) {
        looking = false
        if (titleOpen) return@LaunchedEffect
        // Trailers on the billboard: off unless switched on (Settings › Browse); it just turns over the pictures.
        if (!HeroTrailers.on) { TrailerPlayer.stopIf("hero"); return@LaunchedEffect }
        if (TrailerPlayer.take(id, "hero")) return@LaunchedEffect
        TrailerPlayer.stopIf("hero", "title")
        if (!id.startsWith("tt") || !TrailerPreviews.allowedNow(ctx, false)) return@LaunchedEffect
        looking = true
        kotlinx.coroutines.delay(2_000)
        TrailerPreviews.find(id, type) { f ->
            looking = false
            if (f?.file != null && TitleOpen.id == null && picks.getOrNull(at % picks.size)?.first?.first == id) TrailerPlayer.play(id, f.file, "hero")
        }
    }
    DisposableEffect(Unit) { onDispose { TrailerPlayer.stopIf("hero") } }
    val ours = TrailerPlayer.titleId == id && TrailerPlayer.place == "hero"
    val veil by androidx.compose.animation.core.animateFloatAsState(if (ours && TrailerPlayer.visible) 0f else 1f, Motion.fade(if (ours && TrailerPlayer.visible) 800 else 400), label = "veil")
    val shape = RoundedCornerShape(14.dp)
    val wide = if (id.startsWith("tt")) "https://images.metahub.space/background/medium/$id/img" else ""
    val meta = Meta(id, type, name, "", "", "", emptyList(), "", poster = Library.poster(id))
    Box(Modifier.fillMaxWidth().height(190.dp).clip(shape).background(Ink.raised)
        .then(if (picks.size < 2) Modifier else Modifier.swipeSides(
            prev = { touched = System.currentTimeMillis(); TrailerPlayer.stopIf("hero"); at = (at - 1 + picks.size) % picks.size },
            next = { touched = System.currentTimeMillis(); TrailerPlayer.stopIf("hero"); at = (at + 1) % picks.size }))
        .clickable { onOpen(meta) }) {
        if (ours) TrailerSurface(Modifier.fillMaxSize())
        Box(Modifier.fillMaxSize().then(if (ours) Modifier.graphicsLayer { alpha = veil } else Modifier)) {
            if (wide.isNotEmpty()) AsyncImage(model = wide, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            else PosterImage(id, type, meta.poster, Modifier.fillMaxSize())
        }
        if (ours && TrailerPlayer.visible) TrailerSoundButton(Modifier.align(Alignment.TopEnd).padding(10.dp))
        Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Brush.verticalGradient(0.35f to Color.Transparent, 1f to Ink.scrim)))
        Column(Modifier.align(Alignment.BottomStart).padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(label, fontFamily = Mono, fontSize = T.small, color = Ink.onAmber,
                modifier = Modifier.clip(RoundedCornerShape(4.dp)).background(Ink.amber).padding(horizontal = 6.dp, vertical = 2.dp))
            Text(name, fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.heading, color = Ink.onScrim, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (picks.size > 1) Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                picks.indices.forEach { k ->
                    Box(Modifier.size(if (k == at % picks.size) 14.dp else 6.dp, 6.dp).clip(RoundedCornerShape(3.dp))
                        .background(if (k == at % picks.size) Ink.amber else Ink.onScrim.copy(alpha = 0.5f)))
                }
            }
        }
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
            Text(if (i.upNext) "NEXT UP" else "CONTINUE", fontFamily = Mono, fontSize = T.small, color = Ink.amber)
            Text(i.name, fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.heading, color = Ink.text,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(continueLine(i), fontFamily = Body, fontSize = T.label, color = Ink.dim)
            Spacer(Modifier.height(4.dp))
            Button(if (i.upNext) "► Next episode" else "► Carry on", Modifier.fillMaxWidth(), primary = true) { onOpen(metaOf(i)) }
        }
    }
}

/** Continue watching as wide cards (origin's): the picture, the name, the time left and how far you are. */
@Composable
private fun ContinueRow(list: List<LibraryItems.Info>, tv: Boolean, pad: Dp, onOpen: (Meta) -> Unit) {
    val spot = Spots.of("browse:continue")
    val first = list.first().id
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Continue watching", fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.title, color = Ink.text,
            modifier = Modifier.padding(horizontal = pad))
        PinOnTv(tv, pad) {
            LazyRow(
                Modifier.then(if (tv) Modifier.spotGroup(spot) else Modifier),
                contentPadding = PaddingValues(horizontal = pad, vertical = if (tv) 6.dp else 0.dp),
                horizontalArrangement = Arrangement.spacedBy(Space.beside(tv)),
            ) {
                items(list, key = { it.id }) { i ->
                    ContinueCard(i, tv,
                        modifier = if (tv) Modifier.spotItem(spot, i.id, first = i.id == first, screen = "browse", key = "browse:continue") else Modifier,
                        onFocus = { BrowseFocus.meta = metaOf(i) }) { onOpen(metaOf(i)) }
                }
            }
        }
    }
}

@Composable
private fun ContinueCard(i: LibraryItems.Info, tv: Boolean, modifier: Modifier, onFocus: () -> Unit, click: () -> Unit) {
    val ring = rememberFocus()
    val shape = RoundedCornerShape(12.dp)
    val w = if (tv) 300.dp else 240.dp
    LaunchedEffect(ring.on) { if (ring.on) onFocus() }
    val frac = if (i.duration > 0 && i.offset > 1) (i.offset.toFloat() / i.duration).coerceIn(0f, 1f) else 0f
    // A wide picture: Stremio's backdrop for the title, else its poster, cropped.
    val wide = if (i.id.startsWith("tt")) "https://images.metahub.space/background/medium/${i.id}/img" else ""
    Box(
        modifier.size(w, w * 9f / 16f).focusLook(ring, shape, grow = true).clip(shape).background(Ink.raised).clickable(onClick = click),
    ) {
        if (wide.isNotEmpty()) AsyncImage(model = wide, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        else PosterImage(i.id, i.type, Library.poster(i.id), Modifier.fillMaxSize())
        Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Brush.verticalGradient(0.45f to Color.Transparent, 1f to Ink.scrim)))
        val left = if (i.duration > 0 && i.offset > 0 && !i.upNext) {
            val m = ((i.duration - i.offset).coerceAtLeast(0) / 60_000).toInt()
            (WatchState.label(i.videoId).takeIf { it.isNotEmpty() }?.let { "$it · " } ?: "") + (if (m >= 60) "${m / 60}h ${m % 60}m" else "${m}m") + " left"
        } else continueLine(i)
        if (left.isNotEmpty()) Text(left, fontFamily = Mono, fontSize = T.small, color = Ink.onScrim, maxLines = 1,
            modifier = Modifier.align(Alignment.TopEnd).padding(8.dp).clip(RoundedCornerShape(4.dp)).background(Ink.scrim)
                .padding(horizontal = 6.dp, vertical = 2.dp))
        Text(i.name, fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.label, color = Ink.onScrim, maxLines = 1,
            overflow = TextOverflow.Ellipsis, modifier = Modifier.align(Alignment.BottomStart).padding(start = 10.dp, end = 10.dp, bottom = 12.dp))
        if (frac > 0f) Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(4.dp).background(Ink.scrim)) {
            Box(Modifier.fillMaxWidth(frac).height(4.dp).background(Ink.amber))
        }
    }
}

@Composable
fun RowOfPosters(row: PosterRow, tv: Boolean, pad: Dp, marks: Map<String, String>, onOpen: (Meta) -> Unit) {
    LaunchedEffect(row) { HomeModel.loadRow(row) }
    // The titles on show described quietly in the background, so the chance you'll love each can show.
    val fv = FlavourModel.version
    val shownItems = row.items
    LaunchedEffect(shownItems?.size) {
        shownItems?.take(15)?.let { l -> if (RankModel.all().isNotEmpty()) FlavourModel.want(l.map { app.stremiolite.Flavour.Title(it.id, it.name, it.year, it.type) }) }
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        val all = { Pages.open(Page.Catalogue(row.addon, row.catalog, row.title, asList = true)) }
        Row(Modifier.padding(horizontal = pad).then(if (tv) Modifier else Modifier.clickable { all() }),
            verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            // The row's name always shows in full; the line beside it gives way (cut short) when there's no room.
            Text(row.title, fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.title, color = Ink.text, maxLines = 1)
            Text(row.tag, fontFamily = Body, fontSize = T.meta, color = Ink.dim, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            if (!tv) Text("See all ›", fontFamily = Body, fontSize = T.meta, color = Ink.amber, maxLines = 1)
        }
        @Suppress("UNUSED_VARIABLE") val kv = Kids.version
        @Suppress("UNUSED_VARIABLE") val rfv = RatingFilter.version + PosterFacts.version
        // The rating filter on add-on rows, as they show (our own rows filter themselves).
        val ours = row.addon.id.startsWith("stremonino.") && !app.stremiolite.BrowsePicks.owns(row.addon) || Synthetic.of(row.addon, row.catalog) != null
        val metas = row.items?.let { Kids.visible(it) }?.let { if (ours) it else RatingFilter.catalogue(it) }
        if (metas == null || metas.isEmpty()) {
            val note = when {
                row.failed -> "Couldn't load this row."
                metas == null -> "Loading…"
                else -> "Nothing in this row right now."
            }
            Text(note, fontFamily = Body, fontSize = T.meta, color = Ink.dim, modifier = Modifier.padding(horizontal = pad))
        } else {
            val spot = Spots.of("browse:" + row.key)
            val first = metas.first().id
            PinOnTv(tv, pad) {
            LazyRow(
                Modifier.then(if (tv) Modifier.spotGroup(spot) else Modifier),
                state = row.scroll,
                contentPadding = PaddingValues(horizontal = pad, vertical = if (tv) 6.dp else 0.dp),
                horizontalArrangement = Arrangement.spacedBy(Space.beside(tv)),
            ) {
                items(metas, key = { it.id }) { m ->
                    // No names under the posters (Stremio's): the TV's band says it, and posters carry their own titles.
                    // No predictions on Browse's posters (they live in the Taste lab).
                    val guess: String? = null
                    Poster(m, tv, caption = row.captions[m.id] ?: guess ?: "", mark = marks[m.id] ?: "", showName = false,
                        modifier = if (tv) Modifier
                            .spotItem(spot, m.id, first = m.id == first, screen = "browse", key = "browse:" + row.key) else Modifier,
                        onFocus = if (tv) ({ BrowseFocus.meta = m }) else null, trailer = tv) { onOpen(m) }
                }
                if (tv) item(key = "all") { AllTile(row.title) { all() } }
            }
            }
        }
    }
}

/** On a TV, the last tile of a Browse row: opens the whole row as a list. */
@Composable
private fun AllTile(title: String, click: () -> Unit) {
    val ring = rememberFocus()
    val shape = RoundedCornerShape(10.dp)
    Box(
        Modifier.size(130.dp, 195.dp).focusLook(ring, shape, rest = Ink.line, grow = true).clip(shape)
            .background(if (ring.on) Ink.raised else Color.Transparent).clickable(onClick = click).padding(14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("All", fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.title, color = Ink.amber)
            Text(title, fontFamily = Body, fontSize = T.label, color = Ink.dim, maxLines = 3, overflow = TextOverflow.Ellipsis,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        }
    }
}

/** A poster tile; the highlighted one gets the focus look (and grows a little on a TV). */
@Composable
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
fun Poster(
    m: Meta, tv: Boolean, caption: String = "", progress: Float = 0f, mark: String = "",
    showName: Boolean = true, modifier: Modifier = Modifier, onFocus: (() -> Unit)? = null, trailer: Boolean = false, click: () -> Unit,
) {
    // Hold OK (or Menu) on a TV, a long press on a phone: Open, and in or out of Checkout.
    var menu by remember { mutableStateOf(false) }
    if (menu) ActionPanel(m.name, actions = listOf(
        Action("Open", main = true) { click() },
        Action(if (MyQueue.inBasket(m.id)) "Take off Checkout" else "Into Checkout") { BrowseFocus.checkout(m) },
    )) { menu = false }
    val w = if (tv) 130.dp else 110.dp
    val shape = RoundedCornerShape(if (tv) 10.dp else 8.dp)
    val ring = rememberFocus()
    if (onFocus != null) LaunchedEffect(ring.on) { if (ring.on) onFocus() }
    // In the poster (You › Watching): the lit poster widens into a 16:9 card once its trailer moves,
    // the poster giving way to it; back to a poster when it ends or the remote moves on.
    val card = trailer && TrailerPlayer.place == "poster" && TrailerPlayer.titleId == m.id
    val open = card && TrailerPlayer.visible
    val tw by androidx.compose.animation.core.animateDpAsState(if (open) w * 1.5f * 16f / 9f else w, Motion.glide(520), label = "card")
    val veil by androidx.compose.animation.core.animateFloatAsState(if (open) 0f else 1f, Motion.fade(if (open) 700 else 350), label = "veil")
    Column(Modifier.width(tw), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(
            modifier.size(tw, w * 1.5f).focusLook(ring, shape, grow = true).clip(shape).background(Ink.raised)
                // ▶‖ on any poster (Browse, the Index's lists, Search, More like this): into Checkout, or out again.
                .then(if (tv) Modifier.onMenuKey({ menu = true }, click).onPlayKey { BrowseFocus.checkout(m) } else Modifier)
                .combinedClickable(onClick = click, onLongClick = { menu = true }),
            contentAlignment = Alignment.BottomStart,
        ) {
            if (card) TrailerSurface(Modifier.fillMaxSize())
            Box(Modifier.fillMaxSize().then(if (card) Modifier.graphicsLayer { alpha = veil }.background(Ink.raised) else Modifier), contentAlignment = Alignment.BottomStart) {
            // The name shows until (or instead of) the picture.
            Text(m.name, fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.meta, color = Ink.dim,
                maxLines = 3, modifier = Modifier.padding(8.dp))
            PosterImage(m.id, m.type, m.poster, Modifier.fillMaxSize(), m.background)
            }
            if (progress > 0f) Box(Modifier.fillMaxWidth(progress).height(4.dp).background(Ink.amber))
            PosterStrip(m.id, m.type, m.year, m.rating, Modifier.align(Alignment.BottomStart), lift = if (progress > 0f) 4.dp else 0.dp, released = m.released)
            // Where it is in your queue (watched, ready, waiting…), as a plain mark.
            if (mark.isNotEmpty()) Row(
                Modifier.align(Alignment.TopStart).padding(6.dp).clip(RoundedCornerShape(4.dp)).background(Ink.scrim)
                    .padding(horizontal = 5.dp, vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Glyphs.forMark(mark)?.let { Glyph(it, Ink.onScrim, IconSize.tiny) }
                Text(Glyphs.word(mark), fontFamily = Mono, fontSize = PosterTag.size, color = Ink.onScrim)
            }
        }
        if (showName) Text(m.name, fontFamily = Body, fontSize = T.meta, color = if (ring.on) Ink.text else Ink.dim,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (caption.isNotEmpty()) Text(caption, fontFamily = Mono, fontSize = T.small, color = Ink.amber, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * A poster's release word: OUT 17 DEC (not out yet), IN CINEMAS or STREAMING (a film, from TMDB), NEW SEASON
 * (a show whose latest season began in the last 30 days, once its episodes are known), NEW (out in the last 30 days).
 */
object ReleaseWord {
    private val day = 86_400_000L
    private fun parse(s: String): Long? = runCatching { java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.UK).parse(s.take(10))?.time }.getOrNull()
    fun of(id: String, type: String, released: String, film: String): String {
        val now = System.currentTimeMillis()
        val d = if (released.length >= 10) parse(released) else null
        if (d != null && d > now) return "OUT " + java.text.SimpleDateFormat("d MMM", java.util.Locale.UK).format(java.util.Date(d)).uppercase()
        if (film.isNotEmpty()) return film
        if (type == "series") {
            val v = app.stremiolite.TitleDetails.known("series", id.substringBefore(':'))?.videos.orEmpty()
            val latest = v.filter { it.episode == 1 && it.season > 1 }.maxByOrNull { it.season }
            val at = latest?.released?.let { parse(it) }
            if (at != null && at <= now && now - at < 30 * day) return "NEW SEASON"
        }
        if (d != null && now - d < 30 * day) return "NEW"
        return ""
    }
}

/** The words on posters: a size smaller than small, and the release word smaller again. */
object PosterTag {
    val size: androidx.compose.ui.unit.TextUnit @Composable get() = if (LocalTv.current) 7.5.sp else 8.sp
    val release: androidx.compose.ui.unit.TextUnit @Composable get() = size
}

/**
 * A poster's one strip along the bottom (a soft fade): IN CINEMAS or STREAMING on the left, the IMDb
 * rating and Film or Show on the right, all in the same small type. Nothing when there's nothing to say.
 */
@Composable
fun PosterStrip(id: String, type: String, year: String, rating: String, modifier: Modifier = Modifier, lift: androidx.compose.ui.unit.Dp = 0.dp, released: String = "") {
    val kind = when (type) { "movie" -> "FILM"; "series" -> "SHOW"; else -> "" }
    val y = Regex("""\d{4}""").find(year)?.value?.toIntOrNull()
    val recent = y == null || y >= java.util.Calendar.getInstance().get(java.util.Calendar.YEAR) - 1
    val film = if (type == "movie") filmTag(id, type, wait = 1_500, look = recent) else ""
    @Suppress("UNUSED_VARIABLE") val dv = PosterFacts.version
    val rel = remember(id, film, released, dv) { ReleaseWord.of(id, type, released, film) }
    // A row that sent no rating: the title's details (looked up quietly, a few at a time) or MDBList's.
    @Suppress("UNUSED_VARIABLE") val fv = PosterFacts.version
    // The title page's rating when it's known (looked up quietly), so the poster and the page agree.
    val r = PosterFacts.rating(id, type, rating)
    androidx.compose.runtime.LaunchedEffect(id) { kotlinx.coroutines.delay(1_200); PosterFacts.want(id, type)
        if (type == "series" && app.stremiolite.TitleDetails.known("series", id.substringBefore(':')) == null) PosterFacts.ask(id, type) }
    if (kind.isEmpty() && rel.isEmpty() && r == null) return
    val fs = PosterTag.size
    androidx.compose.foundation.layout.Row(
        modifier.fillMaxWidth().background(androidx.compose.ui.graphics.Brush.verticalGradient(0f to Color.Transparent, 1f to Ink.scrim))
            .padding(start = 6.dp, end = 6.dp, top = 14.dp, bottom = 5.dp + lift),
        verticalAlignment = Alignment.Bottom,
    ) {
        Text(rel, fontFamily = Mono, fontWeight = FontWeight.Bold, fontSize = fs, color = if (rel == "STREAMING" || rel.startsWith("NEW")) Ink.green else Ink.amber,
            maxLines = 1, letterSpacing = 0.3.sp, modifier = Modifier.weight(1f))
        // The rating on top of Film or Show, both to the right.
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(1.dp)) {
            if (r != null) Text(r, fontFamily = Mono, fontWeight = FontWeight.Bold, fontSize = fs, color = Ink.onScrim, maxLines = 1, letterSpacing = 0.3.sp)
            if (kind.isNotEmpty()) Text(kind, fontFamily = Mono, fontWeight = FontWeight.Bold, fontSize = fs, color = Ink.amber, maxLines = 1, letterSpacing = 0.3.sp)
        }
    }
}

/**
 * IN CINEMAS (amber) or STREAMING (green) in a poster's bottom-left corner, outlined, for a recent film
 * (as on its page). Recent films are looked up quietly after a moment; any other only shows what's known.
 */
@Composable
fun ReleaseTag(id: String, type: String, year: String, modifier: Modifier = Modifier) {
    if (type != "movie") return
    val y = Regex("""\d{4}""").find(year)?.value?.toIntOrNull()
    val recent = y == null || y >= java.util.Calendar.getInstance().get(java.util.Calendar.YEAR) - 1
    val tag = filmTag(id, type, wait = 1_500, look = recent)
    if (tag.isEmpty()) return
    val c = if (tag == "STREAMING") Ink.green else Ink.amber
    Text(tag, fontFamily = Mono, fontWeight = FontWeight.Bold, fontSize = PosterTag.release, color = c, maxLines = 1, letterSpacing = 0.5.sp,
        modifier = modifier.padding(5.dp).padding(bottom = 2.dp).clip(RoundedCornerShape(4.dp)).background(Ink.scrim)
            .border(1.dp, c.copy(alpha = 0.8f), RoundedCornerShape(4.dp)).padding(horizontal = 4.dp, vertical = 1.dp))
}

/** Film or Show, in amber, in a poster's bottom-right corner (nothing for anything else). */
@Composable
fun KindTag(type: String, modifier: Modifier = Modifier, rating: String = "") {
    val word = when (type) { "movie" -> "FILM"; "series" -> "SHOW"; else -> return }
    // The IMDb rating sits on top of it, when it's known.
    Column(modifier.padding(5.dp).padding(bottom = 2.dp), horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        val r = rating.trim().takeIf { it.isNotEmpty() && it != "0" && it != "0.0" }
        if (r != null) Text("★ $r", fontFamily = Mono, fontWeight = FontWeight.Bold, fontSize = PosterTag.size, color = Ink.onScrim, maxLines = 1,
            modifier = Modifier.clip(RoundedCornerShape(4.dp)).background(Ink.scrim).padding(horizontal = 4.dp, vertical = 1.dp))
        Text(word, fontFamily = Mono, fontWeight = FontWeight.Bold, fontSize = PosterTag.size, color = Ink.amber, maxLines = 1,
            modifier = Modifier.clip(RoundedCornerShape(4.dp)).background(Ink.scrim).padding(horizontal = 4.dp, vertical = 1.dp))
    }
}

// ── Settings (stage 1: the account) ───────────────────────────────────

@Composable
fun Later(tv: Boolean, title: String, text: String) {
    Column(
        Modifier.fillMaxSize().then(if (tv) Modifier else Modifier.statusBarsPadding())
            .padding(horizontal = Space.side(tv), vertical = Space.top(tv))
            .focusable(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        ScreenTop(title, tv)
        Notice(text)
    }
}

@Composable
fun Heading(text: String, tv: Boolean) =
    Text(text, fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.screen, color = Ink.text)

@Composable
private fun Info(label: String, value: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(label, fontFamily = Body, fontSize = T.body, color = Ink.dim, modifier = Modifier.width(90.dp))
        Text(value, fontFamily = Body, fontSize = T.body, color = Ink.text)
    }
}

