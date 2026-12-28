package app.stremonino.modern

import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.animation.togetherWith
import androidx.compose.ui.graphics.drawOutline
import kotlinx.coroutines.launch
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.draw.drawWithContent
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
import androidx.compose.ui.draw.drawBehind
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

// ── O1: motion. One curve, one speed, for every glide in the app (as Stremio Origin's one knob) ──

object Motion {
    /** The whole app's pace: every animation takes this share of the time it asks for. */
    const val SPEED = 0.83f
    /** The strong ease-out: sheets, pills, the highlight, pages (cubic-bezier(.23,1,.32,1)). */
    val Ease = androidx.compose.animation.core.CubicBezierEasing(0.23f, 1f, 0.32f, 1f)
    /** Rows scrolling under the remote (cubic-bezier(.25,1,.5,1)). */
    val Row = androidx.compose.animation.core.CubicBezierEasing(0.25f, 1f, 0.5f, 1f)
    fun ms(base: Int) = (base * SPEED).toInt()
    /** A move: a page, a panel, the highlight. */
    fun <T> glide(base: Int = 320) = tween<T>(ms(base), easing = Ease)
    /** Something showing or going. */
    fun <T> fade(base: Int = 200) = tween<T>(ms(base), easing = Ease)
    /** A row's scroll. */
    fun <T> row(base: Int = 330) = tween<T>(ms(base), easing = Row)
    /** Leaving (a page closing): eased in and out, so it doesn't read as a cut (cubic-bezier(.4,0,.2,1)). */
    val Out = androidx.compose.animation.core.CubicBezierEasing(0.4f, 0f, 0.2f, 1f)
    fun <T> leave(base: Int = 340) = tween<T>(ms(base), easing = Out)
    /** How long the remote must rest on something before the big picture follows it. */
    val REST = ms(220).toLong()
}

// ── O2: one highlight that glides from item to item (TV menus, sheets and side lists) ──

/**
 * Inside a [glideHost], items with [focusLook] don't draw their own ring: the host draws one ring
 * that glides to whichever has focus (its shape follows the item's), and gives a small press on OK.
 */
class Glide internal constructor(internal val scope: kotlinx.coroutines.CoroutineScope) {
    internal var host: androidx.compose.ui.layout.LayoutCoordinates? = null
    internal val x = androidx.compose.animation.core.Animatable(0f)
    internal val y = androidx.compose.animation.core.Animatable(0f)
    internal val w = androidx.compose.animation.core.Animatable(0f)
    internal val h = androidx.compose.animation.core.Animatable(0f)
    internal val alpha = androidx.compose.animation.core.Animatable(0f)
    internal val press = androidx.compose.animation.core.Animatable(1f)
    internal var shape by mutableStateOf<Shape>(RoundedCornerShape(12.dp))
    private var on: Any? = null

    internal fun moveTo(who: Any, item: androidx.compose.ui.layout.LayoutCoordinates, itemShape: Shape) {
        val hst = host ?: return
        if (!hst.isAttached || !item.isAttached) return
        // Something in another window (a pop-up opened from this list) isn't this list's to ring.
        val r = runCatching { hst.localBoundingBoxOf(item, clipBounds = false) }.getOrNull() ?: return
        val same = on === who
        val first = alpha.targetValue == 0f
        on = who
        shape = itemShape
        scope.launch {
            if (same || first) { x.snapTo(r.left); y.snapTo(r.top); w.snapTo(r.width); h.snapTo(r.height) }
            else {
                launch { x.animateTo(r.left, Motion.glide(270)) }; launch { y.animateTo(r.top, Motion.glide(270)) }
                launch { w.animateTo(r.width, Motion.glide(270)) }; launch { h.animateTo(r.height, Motion.glide(270)) }
            }
        }
        if (first) scope.launch { alpha.animateTo(1f, Motion.fade(160)) }
    }
    internal fun hide() { on = null; scope.launch { alpha.animateTo(0f, Motion.fade(120)) } }
    internal fun pressed() = scope.launch { press.animateTo(0.96f, tween(Motion.ms(90))); press.animateTo(1f, Motion.glide(160)) }
}

val LocalGlide = androidx.compose.runtime.compositionLocalOf<Glide?> { null }

/** A list (or any group) whose focus is shown by one gliding ring, on a TV; elsewhere it's just [content]. */
@Composable
fun GlideHost(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val tv = LocalTv.current
    if (!tv) { Box(modifier) { content() }; return }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val g = remember { Glide(scope) }
    Box(
        modifier
            .onGloballyPositioned { g.host = it }
            .onFocusChanged { if (!it.hasFocus) g.hide() }
            .onPreviewKeyEvent {
                if (it.type == androidx.compose.ui.input.key.KeyEventType.KeyDown &&
                    (it.key == androidx.compose.ui.input.key.Key.DirectionCenter || it.key == androidx.compose.ui.input.key.Key.Enter)) g.pressed()
                false
            }
            .drawWithContent {
                drawContent()
                val a = g.alpha.value
                if (a > 0.01f && g.w.value > 0f) {
                    val k = g.press.value
                    val ww = g.w.value * k; val hh = g.h.value * k
                    val left = g.x.value + (g.w.value - ww) / 2; val top = g.y.value + (g.h.value - hh) / 2
                    val outline = g.shape.createOutline(androidx.compose.ui.geometry.Size(ww, hh), layoutDirection, this)
                    clipRect {
                        translate(left, top) {
                            drawOutline(outline, Ink.text.copy(alpha = a), style = androidx.compose.ui.graphics.drawscope.Stroke(width = 3.dp.toPx()))
                        }
                    }
                }
            },
    ) {
        androidx.compose.runtime.CompositionLocalProvider(LocalGlide provides g) { content() }
    }
}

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
    /** False for the menu's own items: the remote's place on the screen stays noted while it's on the menu. */
    note: Boolean = true,
): Modifier = composed {
    val tv = LocalTv.current
    // The ring only when moving with keys (a TV, or a keyboard): a phone that's been tapped shows none.
    val keys = tv || androidx.compose.ui.platform.LocalInputModeManager.current.inputMode == androidx.compose.ui.input.InputMode.Keyboard
    val lit = f.on && keys
    val scale by animateFloatAsState(if (grow && tv && lit) 1.06f else 1f, Motion.glide(240), label = "focus")
    // In a gliding list the host draws the ring, moving it here.
    val glide = if (tv) LocalGlide.current else null
    var at by remember { mutableStateOf<androidx.compose.ui.layout.LayoutCoordinates?>(null) }
    // Every focusable thing on a TV says where it is, so Back can put the remote back on what opened a page.
    val back = if (tv) remember { androidx.compose.ui.focus.FocusRequester() } else null
    if (back != null) androidx.compose.runtime.DisposableEffect(back) { onDispose { FocusSpots.live.remove(back); FocusSpots.born.remove(back) } }
    this
        .then(if (back != null) Modifier.focusRequester(back).onGloballyPositioned { c -> if (c.isAttached) { FocusSpots.live[back] = c.boundsInWindow().center; FocusSpots.born.getOrPut(back) { ++FocusSpots.count } } } else Modifier)
        // The grow is only drawn (not a layer that moves its edges): rows and lists pin what's lit by
        // its edges, and chasing a growing edge made them bounce up and down as the remote moved along.
        .then(if (grow && tv) Modifier.drawWithContent {
            if (scale == 1f) drawContent()
            else withTransform({ scale(scale, scale, pivot = center) }) { this@drawWithContent.drawContent() }
        } else Modifier)
        .then(if (glide != null) Modifier.onGloballyPositioned { c -> if (f.on) glide.moveTo(f, c, shape) } else Modifier)
        .border(if (lit && glide == null) 3.dp else if (rest == Color.Transparent) 0.dp else restWidth, if (lit && glide == null) Ink.text else rest, shape)
        .then(if (tv) Modifier.onGloballyPositioned { c -> at = c; if (f.on && c.isAttached) { Fly.lit = c.boundsInWindow(); Fly.touch = null } } else Modifier)
        .onFocusChanged {
            f.on = it.isFocused
            if (it.isFocused && glide != null) at?.let { c -> glide.moveTo(f, c, shape) }
            if (it.isFocused && back != null && note) {
                FocusSpots.last = FocusSpots.live[back]; FocusSpots.lastBorn = FocusSpots.born[back] ?: 0L; FocusSpots.lastReq = back
                FocusSpots.recent.remove(back); FocusSpots.recent.addLast(back); while (FocusSpots.recent.size > 16) FocusSpots.recent.removeFirst()
            }
        }
}

/**
 * Where focusable things are on a TV screen (their centres), and where the remote last was. A page
 * opened keeps the spot it was opened from; Back puts the remote on whatever is there again (the same
 * tile or line, rebuilt), not on the menu.
 */
object FocusSpots {
    val live = java.util.concurrent.ConcurrentHashMap<androidx.compose.ui.focus.FocusRequester, androidx.compose.ui.geometry.Offset>()
    var last: androidx.compose.ui.geometry.Offset? = null
    /** The very thing the remote is on (or last was), off the menu: a title page goes back to it on Back,
     *  and Right from the menu goes back to it. */
    @Volatile var lastReq: androidx.compose.ui.focus.FocusRequester? = null
    /** The last few things the remote was on, newest last: when one goes (a pop-up closed), the one before. */
    val recent = ArrayDeque<androidx.compose.ui.focus.FocusRequester>()
    /** The newest thing the remote was on that's still on the screen. */
    fun lastLive(): androidx.compose.ui.focus.FocusRequester? = recent.lastOrNull { live.containsKey(it) }
    /** Asked for by Back: the spot to return to, and a count that changes each time. */
    var returnTo: androidx.compose.ui.geometry.Offset? = null
    var returns by androidx.compose.runtime.mutableIntStateOf(0)

    /** When each thing first appeared (a running count), and the count for what has the remote. */
    val born = java.util.concurrent.ConcurrentHashMap<androidx.compose.ui.focus.FocusRequester, Long>()
    @Volatile var count = 0L
    @Volatile var lastBorn = 0L
    /** Something new opened (a page, or a tab from the menu): the remote should go into it. */
    var mark = 0L
    var lands by androidx.compose.runtime.mutableIntStateOf(0)
    fun landNew() { mark = count; lands++ }

    /** The first thing (top, then left) inside [r], of what appeared since [since]. */
    fun firstIn(r: androidx.compose.ui.geometry.Rect, rowPx: Float, since: Long = 0L): androidx.compose.ui.focus.FocusRequester? =
        live.entries.filter { r.contains(it.value) && (born[it.key] ?: 0L) > since }
            .minWithOrNull(compareBy({ (it.value.y / rowPx).toInt() }, { it.value.x }))?.key

    /** The first thing (top, then left) that appeared since [since], off the menu. */
    fun firstNew(since: Long, leftEdge: Float, rowPx: Float): androidx.compose.ui.focus.FocusRequester? =
        live.entries.filter { (born[it.key] ?: 0L) > since && it.value.x > leftEdge }
            .minWithOrNull(compareBy({ (it.value.y / rowPx).toInt() }, { it.value.x }))?.key

    /** The thing nearest [p] (off the menu, which sits at the left edge), within [near] if given. */
    fun nearest(p: androidx.compose.ui.geometry.Offset, leftEdge: Float, near: Float? = null): androidx.compose.ui.focus.FocusRequester? =
        live.entries.filter { it.value.x > leftEdge }
            .minByOrNull { (it.value - p).getDistance() }
            ?.takeIf { near == null || (it.value - p).getDistance() <= near }?.key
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
    // A button that lights up (Play best once a stream is found) eases into its colours.
    val color by androidx.compose.animation.animateColorAsState(if (main) Ink.onAmber else Ink.text, Motion.fade(360), label = "btnText")
    val fill by androidx.compose.animation.animateColorAsState(if (main) Ink.amber else if (f.on) Ink.raised else Ink.ground.copy(alpha = 0f), Motion.fade(360), label = "btnFill")
    val edge by androidx.compose.animation.animateColorAsState(if (kind == Kind.Second) Ink.line else Ink.line.copy(alpha = 0f), Motion.fade(360), label = "btnEdge")
    Row(
        modifier.heightIn(min = buttonHeight(tv))
            .focusLook(f, shape, rest = edge)
            .clip(shape)
            .background(fill)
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
fun ToolChip(label: String, on: Boolean = false, icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
             modifier: Modifier = Modifier, click: () -> Unit) {
    val tv = LocalTv.current
    val f = rememberFocus()
    val shape = RoundedCornerShape(50)
    val color = if (on) Ink.onAmber else Ink.text
    Row(
        modifier.heightIn(min = if (tv) 44.dp else 40.dp)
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
            // The title takes the room left, so the actions sit flush with the right edge (a title that
            // didn't fill its share, with a spacer beside it, left them short of it).
            Text(title, fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.screen, color = Ink.text,
                maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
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
    /** The group the remote was last in, on any screen (where Back from a title page lands). */
    private var lastAny: String? = null
    fun noteLast(screen: String, key: String) { last[screen] = key; lastAny = key }
    fun lastOf(screen: String): Spot? = last[screen]?.let { map[it] }
    fun lastAnywhere(): Spot? = lastAny?.let { map[it] }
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
    val first = remember { androidx.compose.ui.focus.FocusRequester() }
    val pick = actions.indexOfFirst { it.main }.coerceAtLeast(0)
    PanelShell(title, line, onClose, focus = first) {
        actions.forEachIndexed { k, a ->
            Button(a.label, Modifier.fillMaxWidth().then(if (k == pick) Modifier.focusRequester(first) else Modifier),
                kind = if (a.main) Kind.Main else Kind.Second) { onClose(); a.run() }
        }
    }
}

/**
 * Every pop-up's frame (choices, Lists, Follow, More…), so they all look and move the same: on a phone a
 * sheet from the bottom you can pull down; on a TV a card in the middle with the gliding ring. [focus],
 * on a TV, is where the remote starts.
 */
@Composable
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
fun PanelShell(title: String, line: String, onClose: () -> Unit, focus: androidx.compose.ui.focus.FocusRequester? = null,
               content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    if (!LocalTv.current) {
        androidx.compose.material3.ModalBottomSheet(onDismissRequest = onClose, containerColor = Ink.raised, contentColor = Ink.text,
            scrimColor = Color.Black.copy(alpha = 0.5f)) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(title, fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.title, color = Ink.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (line.isNotEmpty()) Text(line, fontFamily = Mono, fontSize = T.meta, color = Ink.dim, maxLines = 3, overflow = TextOverflow.Ellipsis)
                content()
            }
        }
        return
    }
    TvSheet(onClose) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 32.dp, vertical = 40.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.title, color = Ink.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (line.isNotEmpty()) Text(line, fontFamily = Mono, fontSize = T.meta, color = Ink.dim, maxLines = 3, overflow = TextOverflow.Ellipsis)
            content()
        }
        if (focus != null) androidx.compose.runtime.LaunchedEffect(Unit) {
            repeat(4) { androidx.compose.runtime.withFrameNanos { }; if (runCatching { focus.requestFocus() }.isSuccess) return@LaunchedEffect }
        }
    }
}

/**
 * A TV's panel: a sheet the height of the screen, sliding in from the right edge (one style for every
 * panel). A window of its own, so the remote is in it and never on the page behind.
 */
@Composable
fun TvSheet(onClose: () -> Unit, width: Dp = 440.dp, content: @Composable () -> Unit) {
    androidx.compose.ui.window.Dialog(onDismissRequest = onClose,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val shown = remember { androidx.compose.animation.core.MutableTransitionState(false).apply { targetState = true } }
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterEnd) {
            androidx.compose.animation.AnimatedVisibility(shown,
                enter = androidx.compose.animation.fadeIn(Motion.fade(200)) + androidx.compose.animation.slideInHorizontally(Motion.glide(300)) { it / 2 }) {
                GlideHost(Modifier.width(width).fillMaxHeight().background(Ink.raised).drawBehind {
                    drawLine(Ink.line, androidx.compose.ui.geometry.Offset(0f, 0f), androidx.compose.ui.geometry.Offset(0f, size.height), 1.dp.toPx())
                }) { content() }
            }
        }
    }
}

/** The remote's Menu key (≡) on whatever has focus. */
fun Modifier.onMenuKey(run: () -> Unit, click: (() -> Unit)? = null): Modifier = composed {
    // With [click]: OK is taken here too, so holding OK opens the menu (and a short press still clicks).
    val held = remember { booleanArrayOf(false, false) }   // OK down; menu already opened by holding
    this.onPreviewKeyEvent {
        val k = it.key
        if (k == androidx.compose.ui.input.key.Key.Menu) {
            if (it.type == androidx.compose.ui.input.key.KeyEventType.KeyUp) run()
            return@onPreviewKeyEvent true
        }
        val ok = k == androidx.compose.ui.input.key.Key.DirectionCenter || k == androidx.compose.ui.input.key.Key.Enter || k == androidx.compose.ui.input.key.Key.NumPadEnter
        if (click == null || !ok) return@onPreviewKeyEvent false
        when (it.type) {
            androidx.compose.ui.input.key.KeyEventType.KeyDown ->
                if (it.nativeKeyEvent.repeatCount == 0) { held[0] = true; held[1] = false }
                else if (held[0] && !held[1]) { held[1] = true; run() }
            androidx.compose.ui.input.key.KeyEventType.KeyUp -> { if (held[0] && !held[1]) click(); held[0] = false; held[1] = false }
        }
        true
    }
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
    var paneRect by remember { mutableStateOf(androidx.compose.ui.geometry.Rect.Zero) }
    val rowPx = with(androidx.compose.ui.platform.LocalDensity.current) { 22.dp.toPx() }
    // What's in the panel since it last changed section (the old section's lines may still be fading out).
    val paneMark = remember(lit) { FocusSpots.count }
    fun intoPane(): Boolean {
        val r = FocusSpots.firstIn(paneRect, rowPx, since = paneMark) ?: FocusSpots.firstIn(paneRect, rowPx) ?: return false
        return runCatching { r.requestFocus() }.isSuccess
    }
    BackHandler(enabled = inPanel) { runCatching { tabs[lit]?.requestFocus() } }
    Row(
        Modifier.fillMaxSize().padding(start = Space.side(true), end = Space.side(true), top = Space.top(true), bottom = 18.dp),
        horizontalArrangement = Arrangement.spacedBy(28.dp),
    ) {
        Column(
            Modifier.width(290.dp).fillMaxHeight().onPreviewKeyEvent { e ->
                // Right from a section: the top of its panel (not whatever line happens to be level with it).
                if (e.key == androidx.compose.ui.input.key.Key.DirectionRight && e.type == androidx.compose.ui.input.key.KeyEventType.KeyDown) intoPane() else false
            },
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            ScreenTop(title, true, line = line)
            Spacer(Modifier.height(8.dp))
            GlideHost(Modifier.weight(1f)) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                sections.forEach { (name, _) ->
                    PaneTab(name, on = name == lit, Modifier.focusRequester(tabs.getOrPut(name) { androidx.compose.ui.focus.FocusRequester() }),
                        onLit = { lit = name; PanesMemory.lit[key] = name }) {
                        lit = name; PanesMemory.lit[key] = name
                        if (!intoPane()) moves.moveFocus(androidx.compose.ui.focus.FocusDirection.Right)
                    }
                }
            }
            }
        }
        val shape = RoundedCornerShape(16.dp)
        Box(
            Modifier.weight(1f).fillMaxHeight().clip(shape).background(Ink.raised).onFocusChanged { inPanel = it.hasFocus }
                .onGloballyPositioned { paneRect = it.boundsInWindow() }
                .onPreviewKeyEvent { e ->
                    // Left: along a row of buttons it moves to the one on the left; otherwise back to the
                    // section that's lit (not whichever section is nearest).
                    if (e.key != androidx.compose.ui.input.key.Key.DirectionLeft || e.type != androidx.compose.ui.input.key.KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    val p = FocusSpots.last
                    val leftOnRow = p != null && FocusSpots.live.values.any { o -> o.x < p.x - 4f && kotlin.math.abs(o.y - p.y) < rowPx && paneRect.contains(o) }
                    if (leftOnRow) false else { runCatching { tabs[lit]?.requestFocus() }; true }
                },
        ) {
            val body = sections.firstOrNull { it.first == lit }?.second
            // The section's contents fade across as the remote moves down the list.
            if (body != null) androidx.compose.animation.AnimatedContent(lit, label = "pane",
                transitionSpec = { androidx.compose.animation.fadeIn(Motion.fade(220)) togetherWith androidx.compose.animation.fadeOut(Motion.fade(120)) },
            ) { shownLit ->
                val shownBody = sections.firstOrNull { it.first == shownLit }?.second ?: return@AnimatedContent
                GlideHost(Modifier.fillMaxSize()) {
                androidx.compose.foundation.lazy.LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    item(key = "pane:title") {
                        Text(shownLit, fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.heading, color = Ink.text,
                            modifier = Modifier.padding(start = 16.dp, bottom = 6.dp))
                    }
                    shownBody()
                }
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

