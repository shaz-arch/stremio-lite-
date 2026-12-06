package app.stremonino.modern

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/*
 * The design base every screen is built from (the polish plan's Foundations, F1–F7): one type scale,
 * one set of spaces, one focus look, one button set, one set of icon sizes, one screen top and one
 * rule for Back. A phone and a TV use the same parts; only the numbers differ.
 */

/** True on a TV (Fire TV, Android TV). Set once in MainActivity, so any part can size itself. */
val LocalTv = staticCompositionLocalOf { false }

// ── F1: type scale ────────────────────────────────────────────────────

/**
 * Every text size in the app is one of these. TV sizes are for a 960dp-wide screen seen from the sofa.
 * Phone sizes keep what the phone app already used.
 */
object T {
    /** Badges, poster captions, tiny marks. */
    val small: TextUnit @Composable @ReadOnlyComposable get() = if (LocalTv.current) 12.sp else 11.sp
    /** Status lines (Mono) and small notes. */
    val meta: TextUnit @Composable @ReadOnlyComposable get() = if (LocalTv.current) 14.sp else 12.sp
    /** Secondary text: the detail beside a name, a note under a heading. */
    val label: TextUnit @Composable @ReadOnlyComposable get() = if (LocalTv.current) 15.sp else 13.sp
    /** Main text: names in lists, buttons, descriptions. */
    val body: TextUnit @Composable @ReadOnlyComposable get() = if (LocalTv.current) 17.sp else 15.sp
    /** Section and row headings. */
    val title: TextUnit @Composable @ReadOnlyComposable get() = if (LocalTv.current) 20.sp else 17.sp
    /** Larger headings inside a screen: a hero card's name, a panel's heading. */
    val heading: TextUnit @Composable @ReadOnlyComposable get() = if (LocalTv.current) 24.sp else 20.sp
    /** A screen's own heading. */
    val screen: TextUnit @Composable @ReadOnlyComposable get() = if (LocalTv.current) 32.sp else 26.sp
    /** A title page's name. */
    val display: TextUnit @Composable @ReadOnlyComposable get() = if (LocalTv.current) 46.sp else 32.sp
}

// ── F2: spaces ────────────────────────────────────────────────────────

/** Every screen's edges and gaps. A TV keeps clear of the edge, where some sets cut the picture off. */
object Space {
    /** Left and right edge of a screen. */
    fun side(tv: Boolean): Dp = if (tv) 48.dp else 20.dp
    /** Top of a screen (under the status bar on a phone). */
    fun top(tv: Boolean): Dp = if (tv) 32.dp else 16.dp
    /** Bottom of a screen. */
    fun bottom(tv: Boolean): Dp = if (tv) 32.dp else 28.dp
    /** Between the lines of a list. */
    val line: Dp = 8.dp
    /** Between the parts of a screen (rows of posters, sections). */
    fun part(tv: Boolean): Dp = if (tv) 28.dp else 22.dp
    /** Between things side by side (posters, buttons, chips). */
    fun beside(tv: Boolean): Dp = if (tv) 16.dp else 10.dp
    /** A whole screen's list padding. */
    fun screen(tv: Boolean) = PaddingValues(start = side(tv), end = side(tv), top = top(tv), bottom = bottom(tv))
}

// ── F5: icon sizes ────────────────────────────────────────────────────

/** The one outline set, in three sizes by role (never any other size). */
object IconSize {
    /** On its own: tabs, folder cards, tiles. */
    val big: Dp @Composable @ReadOnlyComposable get() = if (LocalTv.current) 26.dp else 22.dp
    /** Beside text: in buttons and list lines. */
    val inline: Dp @Composable @ReadOnlyComposable get() = if (LocalTv.current) 22.dp else 18.dp
    /** Inside a badge, sized to its small text. */
    val tiny: Dp @Composable @ReadOnlyComposable get() = if (LocalTv.current) 14.dp else 12.dp
}

// ── F3: the focus look ────────────────────────────────────────────────

/** Whether the remote is on something; [focusLook] keeps it up to date. */
@Stable
class Focus {
    var on by mutableStateOf(false)
}

@Composable
fun rememberFocus() = remember { Focus() }

/**
 * The one focus look: a cream outline on whatever the remote is on, and on a TV posters and tiles
 * grow a little ([grow]). Goes before the part's clip and background, so the outline sits on top.
 * [rest] is the outline when it isn't focused (the list's line, amber for a lit card, or none).
 */
fun Modifier.focusLook(
    f: Focus,
    shape: Shape,
    rest: Color = Color.Transparent,
    restWidth: Dp = 1.dp,
    grow: Boolean = false,
): Modifier = composed {
    val tv = LocalTv.current
    // The ring only when moving with keys (a TV, or a keyboard): a phone that's been tapped shows none.
    val keys = tv || androidx.compose.ui.platform.LocalInputModeManager.current.inputMode == androidx.compose.ui.input.InputMode.Keyboard
    val lit = f.on && keys
    val scale by animateFloatAsState(if (grow && tv && lit) 1.06f else 1f, tween(110), label = "focus")
    this
        .then(if (grow && tv) Modifier.graphicsLayer { scaleX = scale; scaleY = scale } else Modifier)
        .border(if (lit) 3.dp else if (rest == Color.Transparent) 0.dp else restWidth, if (lit) Ink.text else rest, shape)
        .onFocusChanged { f.on = it.isFocused }
}

// ── F4: buttons ───────────────────────────────────────────────────────

/** Every button is one of these, all the same height. */
enum class Kind {
    /** The screen's one main action: filled amber. */
    Main,
    /** Everything else: outlined. */
    Second,
    /** Small print: no outline until focused (toolbars, less-used actions). */
    Quiet,
}

/** The one button height, whatever its kind. */
fun buttonHeight(tv: Boolean): Dp = if (tv) 52.dp else 48.dp

/** A button from the set: [Kind.Main], [Kind.Second] or [Kind.Quiet], with an optional icon. */
@Composable
fun Button(
    label: String,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    kind: Kind = if (primary) Kind.Main else Kind.Second,
    click: () -> Unit,
) {
    val tv = LocalTv.current
    val f = rememberFocus()
    val shape = RoundedCornerShape(10.dp)
    val main = kind == Kind.Main
    val color = if (main) Ink.onAmber else Ink.text
    Row(
        modifier.heightIn(min = buttonHeight(tv))
            .focusLook(f, shape, rest = if (kind == Kind.Second) Ink.line else Color.Transparent)
            .clip(shape)
            .background(if (main) Ink.amber else if (f.on) Ink.raised else Color.Transparent)
            .clickable(onClick = click)
            .padding(horizontal = if (tv) 16.dp else 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
    ) {
        if (icon != null) Glyph(icon, color, IconSize.inline)
        Text(label, fontFamily = Body, fontWeight = if (main) FontWeight.SemiBold else FontWeight.Medium, fontSize = T.body,
            color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** A toolbar choice (Films / Shows, a sort, a season): a pill, filled when it's the one picked. */
@Composable
fun ToolChip(label: String, on: Boolean = false, icon: androidx.compose.ui.graphics.vector.ImageVector? = null, click: () -> Unit) {
    val tv = LocalTv.current
    val f = rememberFocus()
    val shape = RoundedCornerShape(50)
    val color = if (on) Ink.onAmber else Ink.text
    Row(
        Modifier.heightIn(min = if (tv) 44.dp else 40.dp)
            .focusLook(f, shape, rest = if (on) Color.Transparent else Ink.line)
            .clip(shape)
            .background(if (on) Ink.amber else if (f.on) Ink.raised else Color.Transparent)
            .clickable(onClick = click)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (icon != null) Glyph(icon, color, IconSize.inline)
        Text(label, fontFamily = Body, fontWeight = FontWeight.Medium, fontSize = T.label, color = color, maxLines = 1)
    }
}

// ── F6 + F7: the screen top and Back ──────────────────────────────────

/**
 * The top of every screen, always in this order: Back (phone only), the heading, a dim line under it,
 * then a toolbar of chips that scrolls sideways if it's wide. On the right of the heading, [actions].
 *
 * Back: on a phone a back arrow left of the heading; on a TV nothing on screen, as the remote's Back
 * key does it. [back] runs for both, and for the phone's own back gesture, so they always agree.
 */
@Composable
fun ScreenTop(
    title: String,
    tv: Boolean,
    back: (() -> Unit)? = null,
    line: String = "",
    actions: @Composable RowScope.() -> Unit = {},
    toolbar: (@Composable RowScope.() -> Unit)? = null,
) {
    if (back != null) BackHandler(onBack = back)
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (back != null && !tv) BackArrow(back)
            Text(title, fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.screen, color = Ink.text,
                maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            Spacer(Modifier.weight(1f))
            actions()
        }
        if (line.isNotEmpty()) Text(line, fontFamily = Body, fontSize = T.label, color = Ink.dim)
        if (toolbar != null) Row(
            Modifier.horizontalScroll(rememberScrollState()),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            content = toolbar,
        )
    }
}

/** The phone's back arrow: one size, one place (left of the heading). Never shown on a TV. */
@Composable
fun BackArrow(click: () -> Unit) {
    val f = rememberFocus()
    val shape = RoundedCornerShape(50)
    Box(
        Modifier.size(44.dp).focusLook(f, shape).clip(shape).clickable(onClick = click),
        contentAlignment = Alignment.Center,
    ) { Glyph(Icons.AutoMirrored.Outlined.ArrowBack, Ink.text, IconSize.big) }
}

/**
 * Back for screens that keep their own top: the phone's back arrow on its own line, nothing on a TV
 * (the remote's Back key does the same [back]).
 */
@Composable
fun BackLine(tv: Boolean, back: () -> Unit) {
    BackHandler(onBack = back)
    if (!tv) BackArrow(back)
}

// ── F8: empty, loading and problem notes ──────────────────────────────

/** What a [Notice] is saying. */
enum class Mood {
    /** Nothing here (yet): says how something gets here. */
    Empty,
    /** Still on its way. */
    Loading,
    /** Something went wrong: says what, and usually offers Try again. */
    Problem,
}

/**
 * The one way a screen (or a part of one) says "nothing here", "loading" or "something went wrong":
 * a quiet box with a mark, the words, and a next step when there is one ([action]).
 */
@Composable
fun Notice(text: String, mood: Mood = Mood.Empty, action: String? = null, onAction: (() -> Unit)? = null) {
    val tv = LocalTv.current
    val shape = RoundedCornerShape(12.dp)
    Row(
        Modifier.fillMaxWidth()
            .border(1.dp, if (mood == Mood.Problem) Ink.amber else Ink.line, shape)
            .padding(horizontal = if (tv) 20.dp else 16.dp, vertical = if (tv) 16.dp else 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        when (mood) {
            Mood.Loading -> androidx.compose.material3.CircularProgressIndicator(
                Modifier.size(IconSize.inline), color = Ink.amber, strokeWidth = 2.dp)
            Mood.Empty -> Glyph(Icons.Outlined.Inbox, Ink.dim, IconSize.inline)
            Mood.Problem -> Glyph(Icons.Outlined.ErrorOutline, Ink.amber, IconSize.inline)
        }
        Text(text, fontFamily = Body, fontSize = T.body, color = if (mood == Mood.Problem) Ink.text else Ink.dim,
            modifier = Modifier.weight(1f))
        if (action != null && onAction != null) Button(action, kind = Kind.Second, click = onAction)
    }
}

// ── TV routes: coming back to where you were ─────────────────────────

/**
 * Which item of a group (a row of posters, a list, the Basket's folders) the remote was last on, so
 * moving back into the group, or coming back from a title page, lands there and not at the top.
 * With nothing remembered yet, the group's first item (or the one marked first) is the spot.
 */
@Stable
class Spot {
    var id by mutableStateOf<String?>(null)
    internal var attachedId: String? = null
    val req = androidx.compose.ui.focus.FocusRequester()
    val attached get() = attachedId != null
    /** Moves the remote here, if the spot is on screen. */
    fun focus(): Boolean = attached && runCatching { req.requestFocus() }.isSuccess
}

object Spots {
    private val map = HashMap<String, Spot>()
    fun of(key: String): Spot = map.getOrPut(key) { Spot() }
    /** The group the remote was last in, per screen ("browse", "basket"). */
    private val last = HashMap<String, String>()
    fun noteLast(screen: String, key: String) { last[screen] = key }
    fun lastOf(screen: String): Spot? = last[screen]?.let { map[it] }
}

/** A group whose way in lands on its [Spot]. */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
fun Modifier.spotGroup(s: Spot): Modifier = this
    .focusProperties { enter = { if (s.attached) s.req else androidx.compose.ui.focus.FocusRequester.Default } }
    .focusGroup()

/**
 * One item of a [spotGroup]: remembered when the remote lands on it. [first] marks the item that's
 * the spot until one is remembered. [screen] and [key] note the group as the screen's last.
 */
fun Modifier.spotItem(s: Spot, id: String, first: Boolean = false, screen: String = "", key: String = ""): Modifier = composed {
    val mine = s.id == id || (s.id == null && first)
    if (mine) androidx.compose.runtime.DisposableEffect(id) {
        s.attachedId = id
        onDispose { if (s.attachedId == id) s.attachedId = null }
    }
    (if (mine) Modifier.focusRequester(s.req) else Modifier)
        .onFocusChanged { if (it.isFocused) { s.id = id; if (screen.isNotEmpty()) Spots.noteLast(screen, key) } }
}

/**
 * On a TV, when a screen opens (a tab picked, or back from a title page): the remote goes to where it
 * was on this screen, else to [start]. Tried for a few frames while the lists lay out.
 */
@Composable
fun ComeBack(screen: String, start: () -> Spot?) {
    if (!LocalTv.current) return
    androidx.compose.runtime.LaunchedEffect(Unit) {
        repeat(6) {
            androidx.compose.runtime.withFrameNanos { }
            if (Spots.lastOf(screen)?.focus() == true) return@LaunchedEffect
            if (start()?.focus() == true) return@LaunchedEffect
        }
    }
}

// ── Action panels (the remote's Menu key, Check out's choices) ────────

/** One choice in an [ActionPanel]; [main] is focused first and filled amber. */
class Action(val label: String, val main: Boolean = false, val run: () -> Unit)

/**
 * A small panel of choices over the screen: the main one has the remote, Back closes it.
 * Used for a title's actions (Menu key) and Check out's choices.
 */
@Composable
fun ActionPanel(title: String, line: String = "", actions: List<Action>, onClose: () -> Unit) {
    androidx.compose.ui.window.Dialog(onDismissRequest = onClose) {
        val first = remember { androidx.compose.ui.focus.FocusRequester() }
        val pick = actions.indexOfFirst { it.main }.coerceAtLeast(0)
        val shape = RoundedCornerShape(16.dp)
        Column(
            Modifier.widthIn(min = 300.dp, max = 440.dp).clip(shape).background(Ink.raised).border(1.dp, Ink.line, shape)
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(title, fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.title, color = Ink.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (line.isNotEmpty()) Text(line, fontFamily = Mono, fontSize = T.meta, color = Ink.dim, maxLines = 3, overflow = TextOverflow.Ellipsis)
            actions.forEachIndexed { k, a ->
                Button(a.label, Modifier.fillMaxWidth().then(if (k == pick) Modifier.focusRequester(first) else Modifier),
                    kind = if (a.main) Kind.Main else Kind.Second) { onClose(); a.run() }
            }
        }
        androidx.compose.runtime.LaunchedEffect(Unit) { androidx.compose.runtime.withFrameNanos { }; runCatching { first.requestFocus() } }
    }
}

/** The remote's Menu key (≡) on whatever has focus. */
fun Modifier.onMenuKey(run: () -> Unit): Modifier = this.onPreviewKeyEvent {
    if (it.key == androidx.compose.ui.input.key.Key.Menu) {
        if (it.type == androidx.compose.ui.input.key.KeyEventType.KeyUp) run()
        true
    } else false
}

/** The remote's Play button (▶‖) on whatever has focus: on Browse, it puts the title in Checkout (as Classic). */
fun Modifier.onPlayKey(run: () -> Unit): Modifier = this.onPreviewKeyEvent {
    val k = it.key
    if (k == androidx.compose.ui.input.key.Key.MediaPlayPause || k == androidx.compose.ui.input.key.Key.MediaPlay) {
        if (it.type == androidx.compose.ui.input.key.KeyEventType.KeyUp) run()
        true
    } else false
}

// ── TV: a list of sections on the left, the lit one's contents on the right (origin's settings) ──

/** Which section each [TvPanes] screen was last on, so coming back opens there. */
object PanesMemory { val lit = HashMap<String, String>() }

/**
 * A TV screen in two panes, the Basket's route: the sections down the left (the remote resting on one
 * shows it on the right), Right or OK goes into it, Left or Back comes out again. A hint line says so.
 */
@Composable
fun TvPanes(key: String, title: String, line: String, sections: List<Pair<String, androidx.compose.foundation.lazy.LazyListScope.() -> Unit>>) {
    if (sections.isEmpty()) return
    var lit by remember { mutableStateOf(PanesMemory.lit[key]?.takeIf { k -> sections.any { it.first == k } } ?: sections.first().first) }
    val tabs = remember { HashMap<String, androidx.compose.ui.focus.FocusRequester>() }
    var inPanel by remember { mutableStateOf(false) }
    val moves = androidx.compose.ui.platform.LocalFocusManager.current
    BackHandler(enabled = inPanel) { runCatching { tabs[lit]?.requestFocus() } }
    Row(
        Modifier.fillMaxSize().padding(start = Space.side(true), end = Space.side(true), top = Space.top(true), bottom = 18.dp),
        horizontalArrangement = Arrangement.spacedBy(28.dp),
    ) {
        Column(Modifier.width(290.dp).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            ScreenTop(title, true, line = line)
            Spacer(Modifier.height(8.dp))
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                sections.forEach { (name, _) ->
                    PaneTab(name, on = name == lit, Modifier.focusRequester(tabs.getOrPut(name) { androidx.compose.ui.focus.FocusRequester() }),
                        onLit = { lit = name; PanesMemory.lit[key] = name }) {
                        lit = name; PanesMemory.lit[key] = name
                        moves.moveFocus(androidx.compose.ui.focus.FocusDirection.Right)
                    }
                }
            }
            HintLine(if (inPanel) "OK Choose  ·  Back Sections" else "OK Open  ·  Back Leave")
        }
        val shape = RoundedCornerShape(16.dp)
        Box(Modifier.weight(1f).fillMaxHeight().clip(shape).background(Ink.raised).onFocusChanged { inPanel = it.hasFocus }) {
            val body = sections.firstOrNull { it.first == lit }?.second
            if (body != null) androidx.compose.runtime.key(lit) {
                androidx.compose.foundation.lazy.LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    item(key = "pane:title") {
                        Text(lit, fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.heading, color = Ink.text,
                            modifier = Modifier.padding(start = 16.dp, bottom = 6.dp))
                    }
                    body()
                }
            }
        }
    }
}

/** A section in [TvPanes]' left pane: amber while it's the one shown on the right. */
@Composable
private fun PaneTab(name: String, on: Boolean, modifier: Modifier, onLit: () -> Unit, click: () -> Unit) {
    val ring = rememberFocus()
    val shape = RoundedCornerShape(10.dp)
    androidx.compose.runtime.LaunchedEffect(ring.on) { if (ring.on) { kotlinx.coroutines.delay(120); onLit() } }
    Row(
        modifier.fillMaxWidth().heightIn(min = 46.dp).focusLook(ring, shape).clip(shape)
            .background(if (ring.on) Ink.raised else if (on) Ink.amberTint else Color.Transparent)
            .clickable(onClick = click).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(name, fontFamily = Body, fontWeight = FontWeight.Medium, fontSize = T.body, color = if (on) Ink.amber else Ink.text,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        if (on) Text("›", fontFamily = Mono, fontSize = T.title, color = Ink.amber)
    }
}

/** On a TV, the remote's keys for this screen, along the bottom: "OK Open · Menu More · Back Leave". */
@Composable
fun HintLine(text: String, modifier: Modifier = Modifier) {
    if (!LocalTv.current) return
    Text(text, fontFamily = Mono, fontSize = T.small, color = Ink.dim, maxLines = 1, modifier = modifier.padding(top = 6.dp))
}
