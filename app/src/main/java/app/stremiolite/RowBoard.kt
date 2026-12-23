package app.stremiolite

import android.annotation.SuppressLint
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.text.TextPaint
import android.view.KeyEvent

/**
 * Any of Classic's screens in the light poster look: films and shows as posters, people as circles, everything
 * else as cards. A screen with no design of its own gets this one ([MainActivity.render]), so while posters are
 * on nothing is plain text. It draws the screen's own lines, kept up to date by the same code, so what each one
 * does is unchanged.
 */
@SuppressLint("ViewConstructor")
class RowBoard(app: MainActivity, private val screen: Screen) : Board(app) {
    private enum class Kind { POSTERS, PEOPLE, STRIP, CARD, TEXT, FACT, HEAD, GAP }

    /** One line across the screen: which of the screen's rows are on it, and where. */
    private class Line(val look: Kind, val rows: IntArray, val y: Float, val h: Float, val said: List<String> = emptyList())

    private var lines: List<Line> = emptyList()
    private var deep = 0f
    /** The row the remote is on (an index into the screen's own rows), or -1. */
    private var at = -1
    private var lit: Row? = null
    private var y = -1f
    private var wantY = 0f
    private var begun = false

    override val cursor: Int? get() = at.takeIf { it >= 0 }

    private val left = 68 * u
    private val top = 136 * u
    private val pw = (150 * u).toInt()
    private val ph = (225 * u).toInt()
    private val step = pw + 16 * u
    private val across get() = if (screen.image == null) 7 else 4
    private val wide get() = if (screen.image == null) width.takeIf { it > 0 }?.let { it - left * 2 } ?: (1144 * u) else 690 * u

    private var grid: Posters? = null
    private var strip: Posters? = null
    private fun grid() = grid ?: Posters(app.applicationContext, pw, ph, THEME.background) { invalidate() }.also { grid = it }
    private fun strip() = strip ?: Posters(app.applicationContext, (54 * u).toInt(), (81 * u).toInt(), RAISED, threads = 2, share = 24) { invalidate() }.also { strip = it }

    // The words follow the Text size setting; the layout stays the same.
    private val more = floatArrayOf(0.92f, 1f, 1.12f, 1.22f).getOrElse(Look.sizes.indexOf(Look.size(app))) { 1f }
    private val big = ink(38f, THEME.text, space)
    private val gold = ink(16f, THEME.title, Typeface.MONOSPACE)
    private val mono = ink(15f, THEME.dim, Typeface.MONOSPACE)
    private val name = ink(19f * more, THEME.text, space)
    private val body = ink(18f * more, THEME.text, inter)
    private val soft = ink(16f * more, THEME.dim, inter)
    private val head = ink(21f, THEME.text, space)
    private val letter = ink(46f, THEME.title, space)

    // ---- laying it out -------------------------------------------------------------------------

    private fun can(r: Row) = r.opens != null || r.action != null || r.choices != null
    private fun look(r: Row): Kind {
        val l = r.label.trim()
        val t = r.about
        return when {
            t != null -> if (t.strip) Kind.STRIP else Kind.POSTERS
            r.kind == "person" -> Kind.PEOPLE
            l.isEmpty() && r.detail.isBlank() -> Kind.GAP
            l.startsWith("──") -> if (l.any { it.isLetterOrDigit() }) Kind.HEAD else Kind.GAP
            can(r) -> Kind.CARD
            parts(r).let { it.first.length <= 30 && it.second.isNotEmpty() } -> Kind.FACT
            else -> Kind.TEXT
        }
    }

    private fun arrange() {
        val out = ArrayList<Line>()
        var down = 0f
        fun put(look: Kind, rows: IntArray, h: Float, said: List<String> = emptyList()) { out += Line(look, rows, down, h, said); down += h }
        val all = screen.rows
        var i = 0
        while (i < all.size) {
            val r = all[i]
            when (val l = look(r)) {
                Kind.POSTERS, Kind.PEOPLE -> {
                    val run = ArrayList<Int>()
                    while (i < all.size && look(all[i]) == l) run += i++
                    run.chunked(across).forEach { put(l, it.toIntArray(), (if (l == Kind.PEOPLE) 206 else 251) * u) }
                    continue
                }
                Kind.STRIP -> put(l, intArrayOf(i), 98 * u)
                Kind.CARD -> put(l, intArrayOf(i), 62 * u)
                Kind.HEAD -> put(l, intArrayOf(i), (if (out.isEmpty()) 44 else 64) * u)
                Kind.GAP -> if (out.isNotEmpty() && out.last().look != Kind.GAP) put(l, intArrayOf(i), 18 * u)
                Kind.FACT -> { val (_, v) = parts(r); val s = wrap(v, body, wide - 330 * u, 4).ifEmpty { listOf("") }; put(l, intArrayOf(i), (12 + s.size * 26) * u, s) }
                Kind.TEXT -> { val s = wrap(listOf(r.label, r.detail.removeSuffix("►")).joinToString("  ").trim(), body, wide, 8); put(l, intArrayOf(i), (6 + s.size * 26) * u, s) }
            }
            i++
        }
        lines = out
        deep = down
    }

    /** "Label      value" and "label" with its own detail, as the two halves of a fact. */
    private fun parts(r: Row): Pair<String, String> {
        val d = r.detail.removeSuffix("►").trim()
        if (d.isNotEmpty()) return r.label.trim() to d
        val m = Regex("^(.*?\\S) {2,}(\\S.*)$").find(r.label.trim()) ?: return r.label.trim() to ""
        return m.groupValues[1] to m.groupValues[2]
    }

    private fun lineOf(row: Int) = lines.indexOfFirst { row in it.rows }
    private fun stops(l: Line) = l.rows.any { can(screen.rows[it]) }
    private fun key(r: Row?) = r?.let { it.about?.let { t -> t.type + t.id + it.detail } ?: it.label }

    private fun settle() {
        val rows = screen.rows
        arrange()
        val go = screen.moveTo ?: if (!begun) screen.position else null
        screen.moveTo = null
        val was = lit
        val stay = when {
            go != null -> go
            was != null && rows.getOrNull(at)?.let { key(it) == key(was) } == true -> at
            // The same line, wherever it is now.
            was != null -> rows.indexOfFirst { key(it) == key(was) }.takeIf { it >= 0 } ?: at
            else -> at
        }
        begun = true
        val fits = rows.indices.filter { can(rows[it]) }
        at = if (rows.getOrNull(stay)?.let { can(it) } == true) stay else fits.firstOrNull { it >= stay } ?: fits.lastOrNull() ?: -1
        lit = rows.getOrNull(at)
        if (at >= 0) screen.position = at
        show()
        want()
    }

    /** Scrolls so the line you're on is in view, with what's just above it. */
    private fun show() {
        val view = height.takeIf { it > 0 }?.let { it - top } ?: (584 * u)
        val n = lineOf(at)
        if (n >= 0) {
            val l = lines[n]
            // Whatever only reads, above the first thing to press, stays in view with it.
            val first = lines.take(n).none { stops(it) }
            val above = if (first) 0f else if (n > 0 && lines[n - 1].look == Kind.HEAD) lines[n - 1].y else l.y
            if (above - 14 * u < wantY) wantY = above - 14 * u
            if (l.y + l.h + 26 * u > wantY + view) wantY = l.y + l.h + 26 * u - view
        }
        wantY = wantY.coerceIn(0f, (deep + 30 * u - view).coerceAtLeast(0f))
    }

    private fun small(t: About) = strip().let { it.tiny(it.link(t.poster.ifEmpty { History.poster(t.id) }, t.id)) }
    private fun art(t: About) = grid().link(t.poster.ifEmpty { History.poster(t.id) }, t.id)

    private fun want() {
        val n = lineOf(at).coerceAtLeast(0)
        val near = (listOf(n) + (n - 2..n + 4)).distinct().mapNotNull { lines.getOrNull(it) }
        fun links(l: Kind, f: (About) -> String) = near.filter { it.look == l }.flatMap { x -> x.rows.toList().mapNotNull { screen.rows.getOrNull(it)?.about } }.map(f).filter { it.isNotEmpty() }.distinct()
        if (near.any { it.look == Kind.POSTERS }) grid().want(links(Kind.POSTERS) { art(it) })
        if (lines.any { it.look == Kind.STRIP }) strip().want((n - 4..n + 9).mapNotNull { lines.getOrNull(it) }.filter { it.look == Kind.STRIP }.mapNotNull { screen.rows.getOrNull(it.rows[0])?.about }.map { small(it) }.distinct())
    }

    override fun shown() { sliding = PosterHome.slides(app); settle(); invalidate() }
    override fun refreshed() { settle(); invalidate() }
    override fun covered() { rest() }
    override fun rest() { grid?.rest(); strip?.rest() }
    override fun close() { grid?.close(); strip?.close() }
    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) { if (begun) { settle(); y = -1f } }

    // ---- the remote ----------------------------------------------------------------------------

    override fun back() = app.back()

    private fun to(row: Int) {
        if (row == at) return
        at = row
        lit = screen.rows.getOrNull(row)
        screen.position = row
        show()
        want()
        screen.onSelect?.invoke(row)
    }

    /** Up or down a line, keeping to the same place across; a long read in between is scrolled through first. */
    private fun line(by: Int) {
        val view = height - top
        val n = lineOf(at)
        val col = if (n >= 0) lines[n].rows.indexOf(at) else 0
        var m = n + by
        while (m in lines.indices && !stops(lines[m])) m += by
        val next = lines.getOrNull(m)
        val far = next == null || (if (by > 0) next.y + next.h > wantY + view * 1.7f else next.y < wantY - view * 0.7f)
        if (far) {
            val limit = (deep + 30 * u - view).coerceAtLeast(0f)
            val w = (wantY + by * view * 0.6f).coerceIn(0f, limit)
            if (Math.abs(w - wantY) > 2 * u) { wantY = w; return }
        }
        if (next != null) to(next.rows.filter { can(screen.rows[it]) }.let { it[col.coerceAtMost(it.size - 1)] })
    }

    override fun press(code: Int, repeats: Int) {
        val n = lineOf(at)
        when (code) {
            KeyEvent.KEYCODE_DPAD_UP -> line(-1)
            KeyEvent.KEYCODE_DPAD_DOWN -> line(1)
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_MEDIA_REWIND, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                val by = if (code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_MEDIA_REWIND) -1 else 1
                val row = lines.getOrNull(n)?.rows
                val slow = code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT
                if (slow && row != null && row.size > 1) row.getOrNull(row.indexOf(at) + by)?.let { to(it) }
                else if (!slow || lines.getOrNull(n)?.look == Kind.STRIP || lines.size > 14) repeat(if (slow) 5 else 3) { line(by) }
            }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> if (repeats == 0) press(false)
            else -> if (repeats == 0) press(true)
        }
    }

    private fun press(play: Boolean) {
        val r = screen.rows.getOrNull(at) ?: return
        screen.position = at
        if (play && r.play != null) { r.play.invoke(); return }
        val list = r.choices?.invoke()
        when {
            list != null -> openPanel(r.label, "", list)
            r.opens != null -> app.push(r.opens.invoke())
            else -> r.action?.invoke()
        }
    }

    // ---- drawing -------------------------------------------------------------------------------

    /** The old monospace marks (✓ ◷ ♡ …) have no shapes in these fonts on old Android: a name is drawn without them. */
    private fun plain(s: String) = s.replace(Regex("[◄►▶◆◇◷♡♥●○⌂↗⚠☰★]"), "").replace(Regex(" {2,}"), "  ").trim()
    private fun value(r: Row) = plain(r.detail)

    override fun onDraw(c: Canvas) {
        frame()
        y = ease(y, wantY)
        val off = Math.round(y).toFloat()
        c.save()
        c.clipRect(0f, top - 12 * u, width.toFloat(), height.toFloat())
        for (l in lines) {
            val ly = top + l.y - off
            if (ly > height) break
            if (ly + l.h < top - 20 * u) continue
            val r = screen.rows.getOrNull(l.rows[0]) ?: continue
            when (l.look) {
                Kind.POSTERS -> l.rows.forEachIndexed { n, i -> screen.rows.getOrNull(i)?.let { poster(c, it, left + n * step, ly, i == at) } }
                Kind.PEOPLE -> l.rows.forEachIndexed { n, i -> screen.rows.getOrNull(i)?.let { person(c, it, left + n * step, ly, i == at) } }
                Kind.STRIP -> strip(c, r, ly, l.rows[0] == at)
                Kind.CARD -> card(c, r, ly, l.rows[0] == at)
                Kind.HEAD -> c.drawText(cut(plain(r.label.trim('─', ' ')), head, wide), left, ly + l.h - 16 * u, head)
                Kind.TEXT -> l.said.forEachIndexed { n, s -> c.drawText(s, left, ly + (20 + n * 26) * u, body) }
                Kind.FACT -> {
                    c.drawText(cut(plain(parts(r).first), soft, 300 * u), left, ly + 20 * u, soft)
                    l.said.forEachIndexed { n, s -> c.drawText(s, left + 326 * u, ly + (20 + n * 26) * u, body) }
                }
                Kind.GAP -> Unit
            }
        }
        c.restore()

        // The screen's name; on a film or show, its own name, with the screen's above.
        val t = lit?.about
        val room = width - left * 2
        if (t != null) {
            c.drawText(screen.title, left, 40 * u, mono)
            c.drawText(cut(t.name, big, room), left, 82 * u, big)
            c.drawText(cut(value(lit!!).ifEmpty { if (t.type == "movie") "Film" else "Show" }, gold, room), left, 112 * u, gold)
        } else {
            c.drawText(cut(screen.title, big, room - 200 * u), left, 82 * u, big)
            val n = screen.rows.count { it.about != null }
            val s = screen.tag.ifEmpty { if (n > 1) "$n titles" else "" }
            if (s.isNotEmpty()) c.drawText(cut(s, gold, room), left, 112 * u, gold)
        }
        if (screen.image == null) who(c)
        screen.image?.let { b ->
            val s = 400 * u
            round(c, width - left - s, top, s, s, 14 * u, android.graphics.Color.WHITE)
            box.set(width - left - s + 18 * u, top + 18 * u, width - left - 18 * u, top + s - 18 * u)
            c.drawBitmap(b, null, box, square)
        }
        drawPanel(c)
        if (moving) postInvalidateOnAnimation()
    }
    /** A QR code's squares stay square. */
    private val square = Paint()

    private fun poster(c: Canvas, r: Row, fx: Float, fy: Float, on: Boolean) {
        val t = r.about ?: return
        val x = Math.round(fx).toFloat()
        val y = Math.round(fy).toFloat()
        val b = grid?.get(art(t))
        if (b != null) c.drawBitmap(b, x, y, picture)
        else {
            round(c, x, y, pw.toFloat(), ph.toFloat(), 11 * u, RAISED)
            wrap(t.name, tileInk, pw - 20 * u, 4).forEachIndexed { i, s -> c.drawText(s, x + (pw - tileInk.measureText(s)) / 2, y + ph * 0.45f + i * 21 * u, tileInk) }
        }
        val d = value(r)
        val s = d.split(Regex(" {2,}| · ")).first().trim()
        if (s.isNotEmpty() && s.length <= 22) badge(c, s, x + 8 * u, y + 8 * u, pw - 24 * u)
        if (t.part > 0) bar(c, x, y + ph, pw.toFloat(), t.part)
        if (on) ring(c, x, y, pw.toFloat(), ph.toFloat(), 11 * u)
    }
    private val tileInk: TextPaint = ink(16f, THEME.dim, space)

    private fun person(c: Canvas, r: Row, x: Float, y: Float, on: Boolean) {
        val cx = x + pw / 2f
        val cy = y + 66 * u
        fill.color = TINT
        c.drawCircle(cx, cy, 56 * u, fill)
        val s = r.label.trim().take(1).uppercase()
        c.drawText(s, cx - letter.measureText(s) / 2, cy + 16 * u, letter)
        if (on || "current" in r.detail) {
            stroke.color = if (on) THEME.text else THEME.title
            stroke.strokeWidth = 4 * u
            c.drawCircle(cx, cy, 62 * u, stroke)
        }
        val n = cut(r.label, name, pw - 6 * u)
        c.drawText(n, cx - name.measureText(n) / 2, y + 152 * u, name)
        val d = cut(value(r), mono, pw - 6 * u)
        c.drawText(d, cx - mono.measureText(d) / 2, y + 176 * u, mono)
    }

    /** A title with something to say about it (the log, the calendar): its poster small, the words beside it. */
    private fun strip(c: Canvas, r: Row, y: Float, on: Boolean) {
        val t = r.about ?: return
        round(c, left, y, wide, 90 * u, 11 * u, RAISED)
        strip?.get(small(t))?.let { c.drawBitmap(it, left + 8 * u, y + 4.5f * u, picture) }
        c.drawText(cut((if (r.label.startsWith("● ")) "New · " else "") + t.name, name, wide - 110 * u), left + 80 * u, y + 38 * u, name)
        c.drawText(cut(value(r), soft, wide - 110 * u), left + 80 * u, y + 65 * u, soft)
        if (on) ring(c, left, y, wide, 90 * u, 11 * u)
    }

    /** A line to press: what it is on the left, how it is now (or what it opens) on the right. */
    private fun card(c: Canvas, r: Row, y: Float, on: Boolean) {
        round(c, left, y, wide, 54 * u, 11 * u, if (on) THEME.title else RAISED)
        val d = r.detail
        val turns = "◄" in d
        val opens = !turns && (r.opens != null || "►" in d)
        val v = cut(value(r), body, wide * 0.55f)
        val right = left + wide - (if (opens) 44 else 20) * u
        val ink = if (on) THEME.barText else THEME.text
        body.color = if (on) THEME.barText else if (turns) THEME.title else THEME.dim
        if (v.isNotEmpty()) c.drawText(v, right - body.measureText(v), y + 34 * u, body)
        val vw = if (v.isEmpty()) 0f else body.measureText(v) + 24 * u
        body.color = THEME.text
        name.color = ink
        c.drawText(cut(plain(r.label), name, right - left - 40 * u - vw), left + 20 * u, y + 34 * u, name)
        name.color = THEME.text
        if (opens) {
            stroke.color = if (on) THEME.barText else THEME.dim
            stroke.strokeWidth = 2.5f * u
            val x = left + wide - 26 * u
            c.drawLine(x, y + 20 * u, x + 7 * u, y + 27 * u, stroke)
            c.drawLine(x + 7 * u, y + 27 * u, x, y + 34 * u, stroke)
        }
    }
}
