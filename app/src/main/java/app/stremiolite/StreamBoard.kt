package app.stremiolite

import android.annotation.SuppressLint
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Typeface
import android.view.KeyEvent

/**
 * Finding a stream, the list of them, and "up next", in the light poster look. It draws the lines Classic's
 * own screen would have shown (kept up to date by the same code), so what plays, and when, is unchanged.
 */
@SuppressLint("ViewConstructor")
class StreamBoard private constructor(app: MainActivity, private val screen: Screen, private val big: Boolean, private val head: String, private val under: String, id: String) : Board(app) {
    companion object {
        /** The artwork the title page last showed: on the disk already. */
        var lastArt: Pair<String, String> = "" to ""

        /** One title and what's happening with it, over its artwork. [id]: the film's or the show's. */
        fun stage(app: MainActivity, s: Screen, title: String, id: String) { if (PosterHome.on(app)) s.board = StreamBoard(app, s, true, title, "", id) }

        /** The streams as cards. */
        fun list(app: MainActivity, s: Screen, title: String, under: String) { if (PosterHome.on(app)) s.board = StreamBoard(app, s, false, title, under, "") }

        /** Whether the cursor is still where the screen put it (so results arriving may move it). */
        fun untouched(s: Screen): Boolean? = (s.board as? StreamBoard)?.let { !it.moved }
    }

    /** The line lit, or -1 for none (nothing to press yet). */
    private var at = -1
    private var moved = false
    private var y = -1f
    private var wantY = 0f

    private val left = 68 * u
    private val aw = (832 * u).toInt()
    private val ah = (468 * u).toInt()
    private val art = if (!big) null else Posters(app.applicationContext, aw, ah, THEME.background, Posters.Finish.FADE, threads = 1, share = 24) { invalidate() }
    private val tt = id.substringBefore(':')
    private val artLink = when {
        art == null -> ""
        lastArt.first == tt && lastArt.second.isNotEmpty() -> lastArt.second
        Regex("tt\\d+").matches(tt) -> "https://images.metahub.space/background/medium/$tt/img"
        else -> ""
    }

    private val title = ink(if (big) 44f else 38f, THEME.text, space)
    private val mono = ink(15f, THEME.dim, Typeface.MONOSPACE)
    private val gold = ink(15f, THEME.title, Typeface.MONOSPACE)
    private val body = ink(19f, THEME.text, inter)
    private val soft = ink(15f, THEME.dim, inter)
    private val quality = ink(23f, THEME.text, space)
    private val name = ink(18f, THEME.text, inter)
    private val button = ink(18f, THEME.text, space)
    private val headLines = wrap(head, title, if (big) 760 * u else 1000 * u, 2)

    // ---- what's on it --------------------------------------------------------------------------

    private enum class Look { TEXT, HEAD, BUTTON, CARD }
    private fun look(r: Row): Look? = when {
        r.stream != null -> Look.CARD
        r.label.startsWith("────") -> if (r.label.any { it.isLetter() }) Look.HEAD else null
        r.action != null || r.opens != null -> Look.BUTTON
        r.label.isBlank() -> null
        else -> Look.TEXT
    }
    /** Lines the remote stops on: buttons, and every stream in the list (some can only be read). */
    private fun stop(r: Row) = when (look(r)) { Look.BUTTON -> true; Look.CARD -> !big; else -> false }

    private var litRow: Row? = null

    private fun settle() {
        val rows = screen.rows
        val go = screen.moveTo
        screen.moveTo = null
        val was = litRow
        if (go != null && !(moved && !big)) at = if (rows.getOrNull(go)?.let { stop(it) } == true) go else -1
        else if (was != null) {
            // The same line, wherever it is now.
            at = rows.indexOfFirst { if (was.stream != null) it.stream === was.stream && stop(it) else it.label == was.label && stop(it) }
                .takeIf { it >= 0 } ?: at.takeIf { rows.getOrNull(it)?.let { r -> stop(r) } == true } ?: rows.indexOfFirst { stop(it) }
        }
        if (at < 0 && !big) at = rows.indexOfFirst { it.stream != null }.takeIf { it >= 0 } ?: rows.indexOfFirst { stop(it) }
        litRow = rows.getOrNull(at)
    }

    override fun shown() {
        sliding = PosterHome.slides(app)
        if (litRow == null && screen.position > 0 && screen.moveTo == null) screen.moveTo = screen.position
        settle()
        if (artLink.isNotEmpty()) art?.want(listOf(artLink))
        invalidate()
    }
    override fun refreshed() { settle(); invalidate() }
    override fun covered() = rest()
    override fun rest() { art?.rest() }
    override fun close() { art?.close() }

    // ---- the remote ----------------------------------------------------------------------------

    override fun back() = app.back()

    private fun move(by: Int): Boolean {
        val n = if (by > 0) (at + 1..screen.rows.lastIndex).firstOrNull { stop(screen.rows[it]) } else (at - 1 downTo 0).firstOrNull { stop(screen.rows[it]) }
        if (n == null) return false
        at = n; litRow = screen.rows[n]; moved = true
        return true
    }

    override fun press(code: Int, repeats: Int) {
        screen.count?.let { n -> if (repeats == 0) { if (code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER || code == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE || code == KeyEvent.KEYCODE_MEDIA_PLAY) n.now() else n.stop() }; return }
        when (code) {
            KeyEvent.KEYCODE_DPAD_UP -> if (!move(-1)) wantY = 0f
            KeyEvent.KEYCODE_DPAD_DOWN -> move(1)
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_MEDIA_REWIND -> if (!big) for (i in 1..5) if (screen.rows.getOrNull(at)?.stream != null) move(-1)
            KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> if (!big) for (i in 1..5) move(1)
            else -> if (repeats == 0) {
                val r = screen.rows.getOrNull(at) ?: return
                val list = r.choices?.invoke()
                if (list != null) openPanel(r.label, "", list)
                else r.opens?.let { app.push(it()) } ?: r.action?.invoke()
            }
        }
    }

    // ---- drawing -------------------------------------------------------------------------------

    private fun tall(l: Look?, r: Row, w: Float) = when (l) {
        Look.CARD -> 86 * u
        Look.BUTTON -> 62 * u
        Look.HEAD -> 52 * u
        Look.TEXT -> wrap(text(r), if (big) body else soft, w, 3).size * (if (big) 28 else 23) * u
        null -> 0f
    }
    private fun text(r: Row) = r.label + r.detail.removeSuffix("►").trim().let { if (it.isEmpty()) "" else " · $it" }

    override fun onDraw(c: Canvas) {
        val now = frame()
        if (big) art?.get(artLink)?.let { c.drawBitmap(it, width - aw.toFloat(), 0f, picture) }
        val top = if (big) 0f else 128 * u
        val w = width - left * 2
        val cardW = if (big) 720 * u else w

        // Where the lit line is, to keep it in view.
        var yy = if (big) 150 * u + headLines.size * 52 * u else top + 8 * u
        val start = yy
        val places = FloatArray(screen.rows.size)
        screen.rows.forEachIndexed { i, r -> places[i] = yy; val l = look(r); yy += tall(l, r, cardW) + if (l == Look.TEXT || (big && l == Look.CARD)) 12 * u else 0f }
        if (at in places.indices) {
            val a = places[at]
            val first = (0 until at).none { stop(screen.rows[it]) }
            if (first) wantY = 0f
            if (a - 100 * u < wantY + top) wantY = (a - 100 * u - top).coerceAtLeast(0f)
            if (a + 180 * u > wantY + height) wantY = a + 180 * u - height
        }
        wantY = wantY.coerceIn(0f, (yy + 30 * u - height).coerceAtLeast(0f))
        y = ease(y, wantY)
        val off = Math.round(y).toFloat()

        c.save()
        c.clipRect(0f, top, width.toFloat(), height.toFloat())
        if (big) {
            var hy = 150 * u - off
            headLines.forEach { c.drawText(it, left, hy, title); hy += 52 * u }
        }
        screen.rows.forEachIndexed { i, r ->
            val ry = places[i] - off
            val l = look(r)
            if (l == null || ry > height || ry < top - 100 * u) return@forEachIndexed
            when (l) {
                Look.TEXT -> {
                    val p = if (big) body else soft
                    val step = (if (big) 28 else 23) * u
                    wrap(text(r), p, cardW, 3).forEachIndexed { n, t -> c.drawText(t, left, ry + n * step + 12 * u, p) }
                }
                Look.HEAD -> c.drawText(r.label.trim('─', ' '), left, ry + 34 * u, gold)
                Look.BUTTON -> press(c, r, ry, i == at)
                Look.CARD -> card(c, r, ry, cardW, i == at && !big)
            }
        }
        // Still looking: three dots that take turns, four times a second.
        if (big && screen.busy) {
            val lit = (now / 280 % 3).toInt()
            for (n in 0..2) { fill.color = if (n == lit) THEME.title else LINE; c.drawCircle(left + (6 + n * 22) * u, start - 40 * u - off, 6 * u, fill) }
            postInvalidateDelayed(280)
        }
        c.restore()

        if (!big) {
            c.drawText(headLines.first(), left, 66 * u, title)
            c.drawText(cut(under, mono, w), left, 98 * u, mono)
        }
        screen.count?.let { lights(c, it) }
        drawPanel(c)
        if (moving) postInvalidateOnAnimation()
    }

    private val countInk = ink(34f, THEME.text, space)
    private val countHead = ink(23f, THEME.text, space)

    /** The lights going down, and a ring filling round 3, 2, 1. */
    private fun lights(c: Canvas, n: Screen.Count) {
        c.drawColor(Color.argb((140 + 100 * n.part).toInt(), 0, 0, 0))
        val x = width / 2f
        val y = height / 2f - 20 * u
        stroke.strokeWidth = 4 * u
        stroke.color = Color.argb(60, Color.red(THEME.title), Color.green(THEME.title), Color.blue(THEME.title))
        c.drawCircle(x, y, 46 * u, stroke)
        stroke.color = THEME.title
        box.set(x - 46 * u, y - 46 * u, x + 46 * u, y + 46 * u)
        c.drawArc(box, -90f, 360f * n.part, false, stroke)
        val t = "" + n.number
        c.drawText(t, x - countInk.measureText(t) / 2, y + 12 * u, countInk)
        val h = "Lights down"
        c.drawText(h, x - countHead.measureText(h) / 2, y + 90 * u, countHead)
        // Fifteen steps a second: smooth enough for a ring, and light on an old stick.
        postInvalidateDelayed(66)
    }

    private fun press(c: Canvas, r: Row, y: Float, lit: Boolean) {
        val d = r.detail.removeSuffix("►").trim()
        val t = cut(r.label.removePrefix("↗ "), button, 420 * u)
        val dw = if (d.isEmpty()) 0f else 24 * u + soft.measureText(d)
        val w = maxOf(button.measureText(t) + 44 * u, if (big) 380 * u else 0f) + dw
        round(c, left, y, w.coerceAtMost(width - left * 2), 50 * u, 11 * u, if (lit) THEME.title else RAISED)
        button.color = if (lit) THEME.barText else THEME.text
        c.drawText(t, left + 22 * u, y + 32 * u, button)
        if (d.isNotEmpty()) { soft.color = if (lit) THEME.barText else THEME.dim; c.drawText(d, left + 40 * u + button.measureText(t), y + 31 * u, soft); soft.color = THEME.dim }
    }

    private fun card(c: Canvas, r: Row, y: Float, w: Float, lit: Boolean) {
        val s = r.stream ?: return
        val out = r.kind == "out"
        round(c, left, y, w, 78 * u, 11 * u, RAISED)
        quality.color = if (out) THEME.dim else THEME.text
        name.color = quality.color
        c.drawText(s.quality.ifBlank { "?" }, left + 20 * u, y + 48 * u, quality)
        val tx = left + 122 * u
        val right = left + w - 20 * u
        val size = s.size
        if (size.isNotEmpty()) c.drawText(size, right - gold.measureText(size), y + 33 * u, gold)
        val flag = r.kind.substringAfter("flag:", "")
        var room = right - tx - gold.measureText(size) - 24 * u
        val line = listOf(s.tags, s.audio, s.provider).filter { it.isNotBlank() }.joinToString("  ·  ").replace(Regex("\\s{2,}·"), "  ·").ifBlank { s.addon }
        if (flag.isNotEmpty()) room -= mono.measureText(flag) + 30 * u
        val shown = cut(line, name, room)
        c.drawText(shown, tx, y + 34 * u, name)
        if (flag.isNotEmpty()) badge(c, flag, tx + name.measureText(shown) + 14 * u, y + 16 * u, 260 * u, loud = true)
        c.drawText(cut(r.detail, soft, w - 142 * u), tx, y + 60 * u, soft)
        if (lit) ring(c, left, y, w, 78 * u, 11 * u)
    }
}
