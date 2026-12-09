package app.stremonino.modern

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.ShoppingBasket
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.outlined.Settings
import app.stremiolite.Meta
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.blur
import androidx.compose.animation.togetherWith

/** The tabs, as Classic's Home sections: Watching, Browse, Index, App, then Settings. */
/** Basket (your lists, the heart of it), Browse, Search, Index, and You (settings, your keys, the player…). */
enum class Tab(val label: String) { Basket("Basket"), Browse("Browse"), Index("Index"), Search("Search"), You("You") }

/** The frame around every screen: tabs along the bottom on a phone, a menu down the left on a TV. */
@Composable
fun Shell(tv: Boolean, onSignOut: () -> Unit) {
    var tab by rememberSaveable { mutableStateOf(Tab.Basket) }
    var open by remember { mutableStateOf<Meta?>(null) }
    // The Ready pop-up's Open (and anything else outside asking for a tab).
    val asked = TabNav.request
    LaunchedEffect(asked) { if (asked != null) { open = null; Pages.stack.clear(); tab = asked; TabNav.request = null } }
    // An account that can't play anything yet (or has only Stremio's basic rows): Get started, once a start.
    LaunchedEffect(Unit) { HomeModel.loadOnce() }
    val loaded = HomeModel.tree
    val loadStatus = HomeModel.status
    LaunchedEffect(loaded, loadStatus) {
        val known = HomeModel.addons
        if (!SetupNudge.shown && SetupNudge.wanted(known)) { SetupNudge.shown = true; Pages.open(SetupPage.Start) }
    }
    // Back from a page (a TV): the remote goes back to what opened it, as soon as that's on screen again,
    // rather than falling onto the menu while the page leaves.
    val backs = FocusSpots.returns
    val railEdge = with(androidx.compose.ui.platform.LocalDensity.current) { 100.dp.toPx() }
    LaunchedEffect(backs) {
        val to = FocusSpots.returnTo ?: return@LaunchedEffect
        if (!tv || backs == 0) return@LaunchedEffect
        repeat(45) { n ->
            androidx.compose.runtime.withFrameNanos { }
            // The exact spot first; once the old page has gone, whatever is nearest it.
            val r = FocusSpots.nearest(to, railEdge, near = if (n < 30) 24f else null)
            if (r != null && runCatching { r.requestFocus() }.isSuccess && n >= 24) return@LaunchedEffect
        }
    }
    // Something new opened (a page, or a tab picked from the menu), a TV: the remote goes into it (its
    // first thing, top left), unless the screen has already put it somewhere of its own.
    val lands = FocusSpots.lands
    val rowPx = with(androidx.compose.ui.platform.LocalDensity.current) { 24.dp.toPx() }
    LaunchedEffect(lands) {
        if (!tv || lands == 0) return@LaunchedEffect
        val mark = FocusSpots.mark
        repeat(50) {
            androidx.compose.runtime.withFrameNanos { }
            if (FocusSpots.lastBorn > mark) return@LaunchedEffect   // it's in the new screen
            FocusSpots.firstNew(mark, railEdge, rowPx)?.let { r -> runCatching { r.requestFocus() } }
        }
    }
    val askedTitle = TabNav.title
    LaunchedEffect(askedTitle) { if (askedTitle != null) { if (open?.id != askedTitle.id) open = askedTitle; TabNav.title = null } }
    // Newly Ready titles, said once (a pop-up: a TV has no notifications), as the library changes.
    ReadyWatch()
    BackHandler(enabled = open != null) { open = null }
    BackHandler(enabled = open == null && Pages.stack.isEmpty() && tab != Tab.Basket) { tab = Tab.Basket }
    BackHandler(enabled = open == null && Pages.stack.isNotEmpty()) { Pages.back() }

    // Which screen is showing, so dropped frames are counted against it (You › Checks › Timings).
    val folder = QueueNav.folder
    androidx.compose.runtime.SideEffect {
        val p = Pages.stack.lastOrNull()
        Perf.screen = when {
            open != null -> "Title page"
            p != null -> when (p) {
                is Page.Catalogue -> "Catalogue list"
                is Page.Folder -> "Index folder"
                else -> p::class.simpleName.orEmpty().removeSuffix("Page").ifEmpty { "Page" }
            }
            tab == Tab.Basket && folder != null -> "Basket › " + folder.title
            else -> tab.name
        }
    }
    val title = open
    // A download page opened from a title page shows over it; Back returns to the title.
    (Pages.stack.lastOrNull() as? DownloadPage)?.let { dp ->
        if (title != null) {
            BackHandler { Pages.back() }
            DownloadScreen(dp, tv)
            return
        }
    }
    Box(Modifier.fillMaxSize()) {
        // The screen beneath stays as it was (its scroll, its place) while a title is open over it.
        // Back from a title (TV): the remote goes back where it was, by the screens' own route memory.
        var hadTitle by remember { mutableStateOf(false) }
        // Where the remote was when the title opened (the poster, or an Index line), noted before the title
        // page takes it: the very thing it was on, and the screen's remembered spot.
        var cameFrom by remember { mutableStateOf<Spot?>(null) }
        var cameReq by remember { mutableStateOf<androidx.compose.ui.focus.FocusRequester?>(null) }
        LaunchedEffect(open == null) {
            if (open != null) { hadTitle = true; return@LaunchedEffect }
            if (!hadTitle || !tv) return@LaunchedEffect
            // Straight away, while the title is still fading out (so the menu never gets the remote in between).
            repeat(40) {
                // The thing it was on, if it's still there (it is: the screen beneath stayed as it was).
                val r = cameReq
                if (r != null && FocusSpots.live.containsKey(r)) {
                    runCatching { r.requestFocus() }
                    androidx.compose.runtime.withFrameNanos { }
                    if (FocusSpots.lastReq == r) return@LaunchedEffect
                } else if ((cameFrom ?: Spots.lastAnywhere())?.focus() == true) return@LaunchedEffect
                androidx.compose.runtime.withFrameNanos { }
            }
        }
        // With a title open, the screen beneath sinks back a little: blurred where the phone can (Android 12
        // and later), dimmed and slightly smaller everywhere. It comes forward again as the title goes.
        val depth by androidx.compose.animation.core.animateFloatAsState(if (open != null) 1f else 0f,
            if (open != null) Motion.glide(420) else Motion.leave(380), label = "depth")
        Box(Modifier.fillMaxSize()
            .then(if (depth > 0.001f) Modifier.graphicsLayer { val k = 1f - 0.035f * depth; scaleX = k; scaleY = k } else Modifier)
            .then(if (depth > 0.01f && CAN_BLUR) Modifier.blur((22 * depth).dp) else Modifier)) {
            Beneath(tab, { tab = it }, tv, { open = it }, onSignOut)
            if (depth > 0.01f) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f * depth)))
        }
        // The title page rises over it and settles away on Back; it's only there while a title is open
        // (nothing sits over the screen otherwise). Another title fades across.
        var shown by remember { mutableStateOf<Meta?>(null) }
        // The poster it was opened from flies in; on Back it flies home ([Fly]).
        val flyScope = androidx.compose.runtime.rememberCoroutineScope()
        var wasOpen by remember { mutableStateOf(false) }
        if (title != null && !wasOpen) { cameFrom = Spots.lastAnywhere(); cameReq = FocusSpots.lastReq; wasOpen = true }
        if (title == null && wasOpen) wasOpen = false
        // Anything playing beneath (a trailer on Browse) stops while a title is open.
        androidx.compose.runtime.SideEffect { TitleOpen.id = title?.id }
        if (title != null && shown?.id != title.id) { Fly.start(title.id); shown = title }
        LaunchedEffect(title == null) { if (title == null) shown?.let { Fly.back(it.id, flyScope) } }
        androidx.compose.animation.AnimatedVisibility(
            title != null, Modifier.fillMaxSize(),
            enter = androidx.compose.animation.fadeIn(Motion.fade(300)) + androidx.compose.animation.slideInVertically(Motion.glide(420)) { it / 12 },
            // Out as it came in: the same distance, and as long, eased in and out so it isn't a cut.
            exit = androidx.compose.animation.fadeOut(Motion.leave(380)) + androidx.compose.animation.slideOutVertically(Motion.leave(400)) { it / 12 },
        ) {
            val t = shown ?: return@AnimatedVisibility
            androidx.compose.animation.AnimatedContent(t, Modifier.fillMaxSize(), label = "title", contentKey = { it.id },
                transitionSpec = { androidx.compose.animation.fadeIn(Motion.fade(260)) togetherWith androidx.compose.animation.fadeOut(Motion.fade(200)) },
            ) { m ->
                // Opened now, so it's the newest Back: it closes the title before anything beneath hears it.
                BackHandler(enabled = title != null) { open = null }
                // The remote stays on the title page (it never wanders onto the screen beneath).
                @OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
                // (Only while it's open: as it closes, the remote must be free to go back to the poster.)
                // (The rule goes before the group so it's the group's own: after it, it lands on every row
                // inside the page instead, and a row then never lets the remote go.) Arrow moves off the page
                // are stopped; the page's own moves (and the next title's) always go through.
                Box(Modifier.fillMaxSize().focusProperties {
                    exit = { d -> if (open != null && d != androidx.compose.ui.focus.FocusDirection.Enter) androidx.compose.ui.focus.FocusRequester.Cancel else androidx.compose.ui.focus.FocusRequester.Default }
                }.focusGroup()) {
                    TitleScreen(m, tv, close = { open = null }, openTitle = { open = it }, showing = { open?.id == m.id })
                }
            }
        }
        FlyLayer()
    }
}

/** Live blur (the screen beneath a title): Android 12 and later; Fire OS (Android 11) dims instead. */
val CAN_BLUR = android.os.Build.VERSION.SDK_INT >= 31

/** Whatever is under a title page: a page over the tabs, or a tab. */
@Composable
private fun Beneath(tab: Tab, setTab: (Tab) -> Unit, tv: Boolean, openTitle: (Meta) -> Unit, onSignOut: () -> Unit) {
    // A folder or a whole catalogue, over the tabs (on a TV the menu stays beside it).
    val page = Pages.stack.lastOrNull()
    val pageBody: (Page) -> @Composable () -> Unit = { page -> {
            when (page) {
                is Page.Folder -> FolderScreen(page, tv) { openTitle(it) }
                is Page.Catalogue -> if (page.addon === ComingRows.addon) ComingSoonScreen(ComingSoonPage(page.catalog.type), tv, page.list) { openTitle(it) }
                    else if (page.addon === ForYouRows.addon) ForYouScreen(ForYouPage(page.catalog.id), tv, page.list) { openTitle(it) }
                    else CatalogueScreen(page, tv) { openTitle(it) }
                Page.Search -> SearchScreen(tv) { openTitle(it) }
                is Page.SearchGroup -> SearchGroupScreen(page, tv) { openTitle(it) }
                is ArrangePage -> ArrangeScreen(page, tv)
                is ArrangeEditPage -> ArrangeEditScreen(page, tv)
                is AddFromIndexPage -> AddFromIndexScreen(tv)
                is SetupPage -> SetupScreen(page, tv)
                is KidsPage -> KidsScreen(page, tv)
                is PlayerPage -> PlayerScreen(tv)
                is SleepPage -> SleepScreen(tv)
                is PicturePage -> PictureScreen(tv)
                is WhatsNewPage -> WhatsNewScreen(tv)
                is HealthPage -> HealthScreen(page, tv)
                is RatingsPage -> RatingsScreen(tv)
                is AddonsPage -> AddonsScreen(page, tv)
                is FindAddonsPage -> FindAddonsScreen(page, tv)
                is AddonPage -> AddonScreen(page, tv)
                is SharePage -> ShareScreen(page, tv)
                is SharedListsPage -> SharedListsScreen(page, tv)
                is MakeListPage -> MakeListScreen(page, tv)
                is SharedListPage -> SharedListScreen(page, tv) { openTitle(it) }
                is SpeedPage -> SpeedScreen(tv)
                is TimingsPage -> TimingsScreen(tv)
                is DebugLogPage -> DebugLogScreen(tv)
                is DownloadPage -> DownloadScreen(page, tv)
                is ComingSoonPage -> ComingSoonScreen(page, tv) { openTitle(it) }
                is LikesPage -> LikesScreen(page, tv) { openTitle(it) }
                else -> {}
            }
    } }
    // Pages grow out of the tile they were opened from and shrink back into it (PageMotion); the tab
    // under them fades back. One menu (TV) or tab bar (phone) stays put throughout.
    val pick: (Tab) -> Unit = { if (it == Tab.Search) SearchModel.fresh(); PageMotion.forward = true; Pages.stack.clear(); setTab(it); FocusSpots.landNew() }
    val moving: @Composable () -> Unit = {
        var box by remember { mutableStateOf(androidx.compose.ui.geometry.Rect.Zero) }
        fun origin(o: Offset?): androidx.compose.ui.graphics.TransformOrigin =
            if (o == null || box.width <= 0f || box.height <= 0f) androidx.compose.ui.graphics.TransformOrigin.Center
            else androidx.compose.ui.graphics.TransformOrigin(((o.x - box.left) / box.width).coerceIn(0f, 1f), ((o.y - box.top) / box.height).coerceIn(0f, 1f))
        androidx.compose.animation.AnimatedContent(
            Shown(tab, page, Pages.stack.size),
            Modifier.fillMaxSize().then(Modifier.onGloballyPositioned { box = it.boundsInRoot() }),
            contentKey = { it.page ?: it.tab },
            label = "page",
            transitionSpec = {
                val a = initialState; val b = targetState
                when {
                    // Another tab: a plain cross-fade.
                    a.page == null && b.page == null || a.tab != b.tab && b.page == null && a.page == null ->
                        androidx.compose.animation.fadeIn(Motion.fade(220)) togetherWith androidx.compose.animation.fadeOut(Motion.fade(140))
                    // In: the page grows out of its tile; what's behind eases back and fades.
                    b.depth > a.depth -> (androidx.compose.animation.fadeIn(Motion.fade(240)) +
                        androidx.compose.animation.scaleIn(Motion.glide(420), initialScale = 0.9f, transformOrigin = origin(b.page?.grewFrom))) togetherWith
                        (androidx.compose.animation.fadeOut(Motion.fade(200)) + androidx.compose.animation.scaleOut(Motion.glide(420), targetScale = 1.04f))
                    // Back: the page shrinks into the tile it came from; what's behind comes forward again.
                    else -> (androidx.compose.animation.fadeIn(Motion.fade(260)) +
                        androidx.compose.animation.scaleIn(Motion.glide(420), initialScale = 1.04f)) togetherWith
                        (androidx.compose.animation.fadeOut(Motion.leave(240)) +
                            androidx.compose.animation.scaleOut(Motion.leave(340), targetScale = 0.9f, transformOrigin = origin(a.page?.grewFrom)))
                }
            },
        ) { shown ->
            val pg = shown.page
            if (pg != null) Box(Modifier.fillMaxSize().background(Ink.ground)) { pageBody(pg)() }
            else Box(Modifier.fillMaxSize().background(Ink.ground)) {
                Content(shown.tab, tv, openTitle, onSignOut)
                // The clock (You › Look), beside each tab's heading (not over a Basket folder's buttons).
                if (!tv && (QueueNav.folder == null || shown.tab != Tab.Basket))
                    Box(Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(top = 26.dp, end = 20.dp)) { ClockText(tv = false) }
            }
        }
    }
    if (tv) TvFrame(tab, atRoot = page == null, pick = pick) { moving() }
    else Column(Modifier.fillMaxSize().background(Ink.ground)) {
        Box(Modifier.weight(1f).fillMaxWidth()) { moving() }
        BottomTabs(tab) { pick(it) }
    }
}

/** What the screen shows: a tab, or a page over it (and how deep the pages go). */
private data class Shown(val tab: Tab, val page: Page?, val depth: Int)

/**
 * "Build 297 is ready", as a small pill at the top middle of every tab (it pushes nothing around).
 * A phone taps it to install; a TV installs from You › App, which the pill says.
 */
@Composable
fun UpdatePill(tv: Boolean) {
    val n = Updates.available ?: return
    val c = androidx.compose.ui.platform.LocalContext.current
    androidx.compose.ui.window.Popup(alignment = Alignment.TopCenter, properties = androidx.compose.ui.window.PopupProperties(focusable = false)) {
        val shape = RoundedCornerShape(50)
        Text(
            (Updates.status.ifEmpty { "Build $n is ready" }) + if (tv) "  ·  You › App to install" else "  ·  Install",
            fontFamily = Body, fontWeight = FontWeight.Medium, fontSize = T.meta, color = Ink.onAmber, maxLines = 1,
            modifier = Modifier.then(if (tv) Modifier.padding(top = 10.dp) else Modifier.statusBarsPadding().padding(top = 4.dp))
                .clip(shape).background(Ink.amber).clickable { if (!tv) Updates.install(c) }.padding(horizontal = 14.dp, vertical = 6.dp),
        )
    }
}

@Composable
private fun Content(tab: Tab, tv: Boolean, onOpen: (Meta) -> Unit, onSignOut: () -> Unit) {
    when (tab) {
        Tab.Basket -> WatchingScreen(tv, onOpen)
        Tab.Browse -> HomeScreen(tv, onOpen)
        Tab.Index -> IndexScreen(tv)
        Tab.Search -> androidx.compose.runtime.key(SearchModel.resets) { SearchScreen(tv, asTab = true, onOpen = onOpen) }
        Tab.You -> SettingsScreen(tv, onSignOut)
    }
}

@Composable
private fun BottomTabs(current: Tab, pick: (Tab) -> Unit) {
    Column(Modifier.fillMaxWidth().background(Ink.bar)) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(Ink.line))
        Row(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(top = 6.dp, bottom = 8.dp),
            horizontalArrangement = Arrangement.SpaceAround,
        ) {
            shownTabs().forEach { t ->
                val color = if (t == current) Ink.amber else Ink.dim
                Column(
                    Modifier.clip(RoundedCornerShape(10.dp)).clickable { pick(t) }
                        .widthIn(min = 60.dp).heightIn(min = 48.dp).padding(horizontal = 6.dp, vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    val n = needsYou(t)
                    Box {
                        TabIcon(t, color)
                        if (n > 0) Box(Modifier.align(Alignment.TopEnd).offset(x = 10.dp, y = (-6).dp)) { CountBadge(n) }
                    }
                    Text(t.label, fontFamily = Body, fontWeight = if (t == current) FontWeight.SemiBold else FontWeight.Normal, fontSize = T.small, color = color)
                }
            }
        }
    }
}

/** When Left or Back last asked for the menu (the menu opens only when asked). */
object RailAsk { @Volatile var at = 0L }

/** The TV menu's width: icons only, and opened (when the remote is on it). */
private val RAIL_SHUT = 80.dp
private val RAIL_OPEN = 240.dp

/**
 * On a TV: the menu down the left, icons only until the remote moves onto it; then it opens over the
 * screen (the screen doesn't move, so nothing re-lays out). Moving onto it always lands on the tab
 * you're on. On a tab's own screen, Back opens the menu; Back from the menu goes to Basket, then leaves,
 * so Back never leaves the app by surprise.
 */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
private fun TvFrame(current: Tab, atRoot: Boolean, pick: (Tab) -> Unit, content: @Composable () -> Unit) {
    var opened by remember { mutableStateOf(false) }
    // The menu opens once the remote has rested on it a moment, so a page that's still placing the
    // remote (an Index folder opening) doesn't flash the menu open on the way.
    var railHas by remember { mutableStateOf(false) }
    val railEdge = with(androidx.compose.ui.platform.LocalDensity.current) { 100.dp.toPx() }
    LaunchedEffect(railHas) {
        if (!railHas) { opened = false; return@LaunchedEffect }
        // Not asked for (no Left or Back just now): the remote lost its place on the screen (a pop-up
        // closed, a button turned into a message, a list changed under it). Put it back instead.
        if (System.currentTimeMillis() - RailAsk.at > 1200) repeat(12) {
            val r = FocusSpots.lastLive() ?: FocusSpots.last?.let { FocusSpots.nearest(it, railEdge) }
            if (r != null) runCatching { r.requestFocus() }
            androidx.compose.runtime.withFrameNanos { }
            if (!railHas) return@LaunchedEffect
        }
        kotlinx.coroutines.delay(140); opened = true
    }
    val here = remember { androidx.compose.ui.focus.FocusRequester() }
    val tabs = shownTabs()
    val width by androidx.compose.animation.core.animateDpAsState(
        if (opened) RAIL_OPEN else RAIL_SHUT, Motion.glide(260), label = "rail")
    BackHandler(enabled = atRoot && !opened) { runCatching { here.requestFocus() } }
    Box(Modifier.fillMaxSize().background(Ink.ground).onPreviewKeyEvent { e ->
        // Left and Back are how the menu is asked for: noted, so the menu opens only then.
        if (e.type == androidx.compose.ui.input.key.KeyEventType.KeyDown &&
            (e.key == androidx.compose.ui.input.key.Key.DirectionLeft || e.key == androidx.compose.ui.input.key.Key.Back)) RailAsk.at = System.currentTimeMillis()
        false
    }) {
        Row(Modifier.fillMaxSize()) {
            androidx.compose.foundation.layout.Spacer(Modifier.width(RAIL_SHUT))
            Box(Modifier.weight(1f).fillMaxHeight()) { content() }
        }
        // The screen dims as the menu opens (and clears as it shuts), on the app's one curve.
        val dim by androidx.compose.animation.core.animateFloatAsState(if (opened) 1f else 0f, Motion.glide(260), label = "dim")
        if (dim > 0.01f) Box(Modifier.fillMaxSize().background(Ink.groundAt(0.6f * dim)))
        Column(
            Modifier.width(width).fillMaxHeight().background(Ink.bar)
                .onFocusChanged { railHas = it.hasFocus }
                // Right goes back to the very thing the remote left on the screen (not whatever is nearest
                // the menu item, which in a list was often the line below).
                .onPreviewKeyEvent { e ->
                    if (e.type != androidx.compose.ui.input.key.KeyEventType.KeyDown || e.key != androidx.compose.ui.input.key.Key.DirectionRight) return@onPreviewKeyEvent false
                    val r = FocusSpots.lastReq?.takeIf { FocusSpots.live.containsKey(it) } ?: return@onPreviewKeyEvent false
                    runCatching { r.requestFocus() }.isSuccess
                }
                .focusProperties { enter = { if (current in tabs) here else androidx.compose.ui.focus.FocusRequester.Default } }
                .focusGroup()
                .padding(horizontal = 12.dp, vertical = 32.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            // Who's watching: the profile's name when open, its initial when shut; OK goes to Who's watching.
            val who = Profiles.current()?.name?.ifBlank { null } ?: "Stremonino"
            WhoItem(who, opened) { WhoNav.ask() }
            tabs.forEach { t ->
                RailItem(t, t == current, opened, needsYou(t), if (t == current) Modifier.focusRequester(here) else Modifier) { pick(t) }
            }
            // The clock (You › Look), under the menu.
            androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))
            // Shut, only the time fits; open, the date and time. Each fades over the other as the menu
            // moves (the leaving one first), each on one line in its own place, so nothing jumps or wraps.
            Box(Modifier.fillMaxWidth().then(Modifier.clipToBounds())) {
                androidx.compose.animation.AnimatedVisibility(!opened, Modifier.align(Alignment.Center),
                    enter = androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(Motion.ms(220), Motion.ms(110))), exit = androidx.compose.animation.fadeOut(Motion.fade(110))) {
                    ClockText(tv = true, short = true)
                }
                androidx.compose.animation.AnimatedVisibility(opened, Modifier.align(Alignment.CenterStart).padding(start = 16.dp),
                    enter = androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(Motion.ms(260), Motion.ms(120))), exit = androidx.compose.animation.fadeOut(Motion.fade(110))) {
                    ClockText(tv = true)
                }
            }
        }
    }
}

/** The top of the TV menu: who's watching (the name, or its initial when shut); OK changes profile. */
@Composable
private fun WhoItem(who: String, opened: Boolean, click: () -> Unit) {
    val ring = rememberFocus()
    val shape = RoundedCornerShape(12.dp)
    Box(
        Modifier.padding(bottom = 14.dp).fillMaxWidth().heightIn(min = 56.dp).focusLook(ring, shape, note = false).clip(shape)
            .background(if (ring.on) Ink.raised else Color.Transparent)
            .clickable { click() }
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        androidx.compose.animation.Crossfade(opened, animationSpec = Motion.fade(220), label = "who") { o ->
            if (o) Column {
                Text(who, fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.heading, color = Ink.text,
                    maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                Text("Switch profile", fontFamily = Body, fontSize = T.small, color = if (ring.on) Ink.amber else Ink.dim, maxLines = 1)
            } else Text(who.take(1).uppercase(), fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.heading, color = Ink.amber, maxLines = 1)
        }
    }
}

/** One tab in the TV menu: its icon (with the Basket's count), and its name once the menu is open. */
@Composable
private fun RailItem(t: Tab, on: Boolean, opened: Boolean, count: Int, modifier: Modifier, click: () -> Unit) {
    val ring = rememberFocus()
    val shape = RoundedCornerShape(12.dp)
    val color = if (on) Ink.onAmber else if (ring.on) Ink.text else Ink.dim
    Row(
        modifier.fillMaxWidth().heightIn(min = buttonHeight(true)).focusLook(ring, shape, note = false).clip(shape)
            .background(if (on) Ink.amber else if (ring.on) Ink.raised else Color.Transparent)
            .clickable { click() }
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box {
            TabIcon(t, color)
            if (count > 0 && !opened) Box(Modifier.align(Alignment.TopEnd).offset(x = 8.dp, y = (-6).dp)) { CountBadge(count) }
        }
        androidx.compose.animation.AnimatedVisibility(opened, Modifier.weight(1f),
            enter = androidx.compose.animation.fadeIn(Motion.fade(260)), exit = androidx.compose.animation.fadeOut(Motion.fade(120))) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(t.label, fontFamily = Body, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium, fontSize = T.title,
                    color = color, maxLines = 1, softWrap = false, modifier = Modifier.weight(1f))
                if (count > 0) CountBadge(count)
            }
        }
    }
}

/** A small amber count (what needs you in the Basket). */
@Composable
private fun CountBadge(n: Int) {
    Box(
        Modifier.heightIn(min = 18.dp).widthIn(min = 18.dp).clip(RoundedCornerShape(50)).background(Ink.amber)
            .padding(horizontal = 5.dp),
        contentAlignment = Alignment.Center,
    ) { Text(if (n > 99) "99+" else n.toString(), fontFamily = Mono, fontWeight = FontWeight.Medium, fontSize = T.small, color = Ink.onAmber) }
}

/** The tab's icon, from the one outline set. */
@Composable
private fun TabIcon(t: Tab, color: Color) {
    Glyph(
        when (t) {
            Tab.Basket -> androidx.compose.material.icons.Icons.Outlined.ShoppingBasket
            Tab.Browse -> androidx.compose.material.icons.Icons.Outlined.GridView
            Tab.Index -> androidx.compose.material.icons.Icons.Outlined.FolderOpen
            Tab.Search -> androidx.compose.material.icons.Icons.Outlined.Search
            Tab.You -> androidx.compose.material.icons.Icons.Outlined.AccountCircle
        }, color, IconSize.big,
    )
}


/** The tabs this profile shows: a locked profile can hide Search ([Kids]). */
@Composable
private fun shownTabs(): List<Tab> {
    @Suppress("UNUSED_VARIABLE") val v = Kids.version
    return Tab.entries.filter { it != Tab.Search || !Kids.hides() }
}


/** The count on the Basket tab: what needs you (new in Ready, Continue titles that don't play now). */
@Composable
private fun needsYou(t: Tab): Int {
    if (t != Tab.Basket) return 0
    @Suppress("UNUSED_VARIABLE") val r = ReadySeen.version + ContinueSeen.version
    return BasketModel.needsYou()
}

/** Says newly Ready titles as the library changes; on its own so only this part redraws then. */
@Composable
private fun ReadyWatch() {
    val lv = Library.version
    LaunchedEffect(lv) { ReadyNote.check() }
}
