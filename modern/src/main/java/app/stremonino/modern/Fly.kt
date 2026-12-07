package app.stremonino.modern

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/**
 * The poster you open a title from flies into its place on the title page, and back on Back.
 * Posters say where they are on screen ([flySource]); the title page says where its poster sits
 * ([flyTarget]); [FlyLayer] draws the poster in flight over everything, and each end hides its own
 * poster while it's in the air. Works the same on a phone and a TV (no blur or special effects).
 */
object Fly {
    private class Spot(var rect: Rect, var url: String)
    /** On-screen posters: title id → (one per poster on screen) its place and picture. */
    private val spots = HashMap<String, HashMap<Any, Spot>>()
    /** Where the last press was (a phone), and the remote's lit thing (a TV), in window pixels. */
    var touch: Offset? = null
    var lit: Rect? = null

    fun place(id: String, token: Any, rect: Rect, url: String) {
        val m = spots.getOrPut(id) { HashMap() }
        val s = m[token]
        if (s == null) m[token] = Spot(rect, url) else { s.rect = rect; s.url = url }
    }
    fun gone(id: String, token: Any) { spots[id]?.remove(token); if (spots[id]?.isEmpty() == true) spots.remove(id) }

    /** The flight under way (or the one that just landed). */
    var id by mutableStateOf<String?>(null); private set
    var url by mutableStateOf(""); private set
    private var sourceToken: Any? = null
    var from by mutableStateOf<Rect?>(null); private set
    var to by mutableStateOf<Rect?>(null); private set
    /** 0 = at the row's poster, 1 = at the title page's. */
    val t = Animatable(0f)
    /** In the air: both ends hide their own poster. */
    var flying by mutableStateOf(false); private set
    /** Coming back (Back): the title page's poster has gone, the row's stays hidden until it lands. */
    private var returning = false

    /** A title is being opened: the poster it was opened from (the one pressed, or the remote's), if any. */
    fun start(titleId: String) {
        val all = spots[titleId].orEmpty()
        val pick = all.entries.firstOrNull { (_, s) -> touch?.let { s.rect.contains(it) } == true }
            ?: all.entries.firstOrNull { (_, s) -> lit?.let { s.rect.overlaps(it) } == true }
            ?: all.entries.singleOrNull()?.takeIf { touch == null && lit == null }
        if (pick == null) { id = null; flying = false; return }
        id = titleId; sourceToken = pick.key; from = pick.value.rect; url = pick.value.url; to = null
        returning = false; flying = true
    }

    /** The title page's poster has a place: fly there. */
    fun landAt(titleId: String, rect: Rect, scope: kotlinx.coroutines.CoroutineScope) {
        if (titleId != id || !flying || returning) { if (titleId == id) to = rect; return }
        val first = to == null
        to = rect
        if (first) scope.launch {
            t.snapTo(0f)
            t.animateTo(1f, Motion.glide(520))
            if (!returning) flying = false
        }
    }

    /** Back: fly home to the row's poster, if it's still on screen. */
    fun back(titleId: String, scope: kotlinx.coroutines.CoroutineScope) {
        if (titleId != id || to == null) { id = null; flying = false; return }
        val home = sourceToken?.let { spots[titleId]?.get(it) } ?: run { id = null; flying = false; return }
        from = home.rect
        returning = true; flying = true
        scope.launch {
            t.snapTo(1f)
            t.animateTo(0f, Motion.leave(440))
            flying = false; returning = false; id = null
        }
    }

    fun hidesSource(titleId: String, token: Any) = flying && id == titleId && token === sourceToken
    fun hidesTarget(titleId: String) = flying && id == titleId
}

/** A poster on a row or list: tells [Fly] where it is, and hides while its picture is in the air. */
fun Modifier.flySource(id: String, url: String): Modifier = composed {
    val token = remember { Any() }
    androidx.compose.runtime.DisposableEffect(id) { onDispose { Fly.gone(id, token) } }
    this.onGloballyPositioned { c -> if (c.isAttached) Fly.place(id, token, c.boundsInWindow(), url) }
        .graphicsLayer { alpha = if (Fly.hidesSource(id, token)) 0f else 1f }
}

/** The title page's poster: where the flight lands; hidden until it has. */
fun Modifier.flyTarget(id: String): Modifier = composed {
    val scope = rememberCoroutineScope()
    this.onGloballyPositioned { c: LayoutCoordinates -> if (c.isAttached) Fly.landAt(id, c.boundsInWindow(), scope) }
        .graphicsLayer { alpha = if (Fly.hidesTarget(id)) 0f else 1f }
}

/** The poster in flight, drawn over everything (put last, filling the window). */
@Composable
fun FlyLayer() {
    if (!Fly.flying) return
    val a = Fly.from ?: return
    val b = Fly.to ?: return
    var origin by remember { mutableStateOf(Offset.Zero) }
    val k = Fly.t.value
    val left = a.left + (b.left - a.left) * k - origin.x
    val top = a.top + (b.top - a.top) * k - origin.y
    val w = a.width + (b.width - a.width) * k
    val h = a.height + (b.height - a.height) * k
    val d = LocalDensity.current
    Box(Modifier.fillMaxSize().onGloballyPositioned { origin = it.boundsInWindow().topLeft }) {
        coil.compose.AsyncImage(
            model = Fly.url, contentDescription = null, contentScale = ContentScale.Crop,
            modifier = Modifier.offset { IntOffset(left.toInt(), top.toInt()) }
                .size(with(d) { w.toDp() }, with(d) { h.toDp() })
                .clip(RoundedCornerShape(10)),
        )
    }
}

/** Rises into place a beat after the one before ([order]), when the title page opens. */
fun Modifier.rise(order: Int): Modifier = composed {
    val v = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(Motion.ms(90 + order * 55).toLong())
        v.animateTo(1f, Motion.glide(420))
    }
    val lift = with(LocalDensity.current) { 14.dp.toPx() }
    this.graphicsLayer { alpha = v.value; translationY = (1f - v.value) * lift }
}
