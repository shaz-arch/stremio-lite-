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
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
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
    if (title != null) {
        // A title on its own, so the remote can't wander onto the rows behind it.
        TitleScreen(title, tv, close = { open = null }, openTitle = { open = it })
        return
    }
    // A folder or a whole catalogue, over the tabs (on a TV the menu stays beside it).
    val page = Pages.stack.lastOrNull()
    if (page != null) {
        val body: @Composable () -> Unit = {
            when (page) {
                is Page.Folder -> FolderScreen(page, tv) { open = it }
                is Page.Catalogue -> if (page.addon === ComingRows.addon) ComingSoonScreen(ComingSoonPage(page.catalog.type), tv, page.list) { open = it }
                    else if (page.addon === ForYouRows.addon) ForYouScreen(ForYouPage(page.catalog.id), tv, page.list) { open = it }
                    else CatalogueScreen(page, tv) { open = it }
                Page.Search -> SearchScreen(tv) { open = it }
                is Page.SearchGroup -> SearchGroupScreen(page, tv) { open = it }
                is Page.AboutRow -> AboutRowScreen(page, tv)
                is ArrangePage -> ArrangeScreen(page, tv)
                is SetupPage -> SetupScreen(page, tv)
                is KidsPage -> KidsScreen(page, tv)
                is ProfilesPage -> ProfilesScreen(tv)
                is PlayerPage -> PlayerScreen(tv)
                is SleepPage -> SleepScreen(tv)
                is WhatsNewPage -> WhatsNewScreen(tv)
                is HealthPage -> HealthScreen(page, tv)
                is RatingsPage -> RatingsScreen(tv)
                is AddonsPage -> AddonsScreen(page, tv)
                is FindAddonsPage -> FindAddonsScreen(page, tv)
                is AddonPage -> AddonScreen(page, tv)
                is SharePage -> ShareScreen(page, tv)
                is SharedListsPage -> SharedListsScreen(page, tv)
                is MakeListPage -> MakeListScreen(page, tv)
                is SharedListPage -> SharedListScreen(page, tv) { open = it }
                is SpeedPage -> SpeedScreen(tv)
                is TimingsPage -> TimingsScreen(tv)
                is DebugLogPage -> DebugLogScreen(tv)
                is DownloadPage -> DownloadScreen(page, tv)
                is ComingSoonPage -> ComingSoonScreen(page, tv) { open = it }
                else -> {}
            }
        }
        if (tv) Row(Modifier.fillMaxSize().background(Ink.ground)) {
            Rail(tab) { if (it == Tab.Search) SearchModel.fresh(); Pages.stack.clear(); tab = it }
            Box(Modifier.weight(1f).fillMaxHeight()) { body() }
        } else Column(Modifier.fillMaxSize().background(Ink.ground)) {
            Box(Modifier.weight(1f).fillMaxWidth()) { body() }
            BottomTabs(tab) { if (it == Tab.Search) SearchModel.fresh(); Pages.stack.clear(); tab = it }
        }
        return
    }
    if (tv) {
        Row(Modifier.fillMaxSize().background(Ink.ground)) {
            Rail(tab) { if (it == Tab.Search) SearchModel.fresh(); tab = it }
            Column(Modifier.weight(1f).fillMaxHeight()) {
                UpdateBar(tv)
                Box(Modifier.weight(1f).fillMaxWidth()) { Content(tab, tv, { open = it }, onSignOut) }
            }
        }
    } else {
        Column(Modifier.fillMaxSize().background(Ink.ground)) {
            UpdateBar(tv)
            Box(Modifier.weight(1f).fillMaxWidth()) {
                Content(tab, tv, { open = it }, onSignOut)
                // The clock (You › Look), beside each tab's heading (not over a Basket folder's buttons).
                if (QueueNav.folder == null || tab != Tab.Basket)
                    Box(Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(top = 26.dp, end = 20.dp)) { ClockText(tv = false) }
            }
            BottomTabs(tab) { if (it == Tab.Search) SearchModel.fresh(); tab = it }
        }
    }
}

/** "Build 297 is ready · Install", across the top of every tab when there's an update. */
@Composable
private fun UpdateBar(tv: Boolean) {
    val n = Updates.available ?: return
    val c = androidx.compose.ui.platform.LocalContext.current
    Row(
        Modifier.fillMaxWidth().then(if (tv) Modifier else Modifier.statusBarsPadding()).background(Ink.raised)
            .padding(horizontal = if (tv) 40.dp else 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(Updates.status.ifEmpty { "Build $n is ready" }, fontFamily = Body, fontSize = 13.sp, color = Ink.text, modifier = Modifier.weight(1f))
        Button("Install", primary = true) { Updates.install(c) }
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
                    TabIcon(t, color)
                    Text(t.label + badge(t), fontFamily = Body, fontSize = 11.sp, color = if (badge(t).isNotEmpty() && t != current) Ink.amber else color)
                }
            }
        }
    }
}

@Composable
private fun Rail(current: Tab, pick: (Tab) -> Unit) {
    Column(
        Modifier.width(200.dp).fillMaxHeight().background(Ink.bar).padding(horizontal = 16.dp, vertical = 32.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text("Stremonino", fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = 22.sp, color = Ink.text,
            modifier = Modifier.padding(start = 12.dp, bottom = 20.dp))
        shownTabs().forEach { t -> RailItem(t.label + badge(t), t == current) { pick(t) } }
        // The clock (You › Look), under the menu.
        androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))
        Box(Modifier.padding(start = 12.dp)) { ClockText(tv = true) }
    }
}

@Composable
private fun RailItem(label: String, on: Boolean, click: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(10.dp)
    Box(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(shape)
            .background(if (on) Ink.amber else if (focused) Ink.raised else Color.Transparent)
            .then(if (focused) Modifier.border(2.dp, Ink.text, shape) else Modifier)
            .onFocusChanged { focused = it.isFocused }
            .clickable { click() }
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(label, fontFamily = Body, fontSize = 17.sp, color = if (on) Ink.onAmber else if (focused) Ink.text else Ink.dim)
    }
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
        }, color, 22.dp,
    )
}


/** The tabs this profile shows: a locked profile can hide Search ([Kids]). */
@Composable
private fun shownTabs(): List<Tab> {
    @Suppress("UNUSED_VARIABLE") val v = Kids.version
    return Tab.entries.filter { it != Tab.Search || !Kids.hides() }
}


/** " · 3" on the Basket tab: what needs you (new in Ready, Continue titles that don't play now). */
@Composable
private fun badge(t: Tab): String {
    if (t != Tab.Basket) return ""
    @Suppress("UNUSED_VARIABLE") val r = ReadySeen.version + ContinueSeen.version
    val n = BasketModel.needsYou()
    return if (n > 0) " · $n" else ""
}

/** Says newly Ready titles as the library changes; on its own so only this part redraws then. */
@Composable
private fun ReadyWatch() {
    val lv = Library.version
    LaunchedEffect(lv) { ReadyNote.check() }
}
