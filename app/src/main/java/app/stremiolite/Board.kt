package app.stremiolite

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import android.view.KeyEvent
import android.view.View

/**
 * A light screen for old sticks: one view that draws everything itself, on a sheet 1280 dots wide
 * ([u] is one of them), and is given the remote. Also the panel that opens at the right for choices.
 */
abstract class Board(protected val app: MainActivity) : View(app) {
    /** Takes a key; false leaves it to the app. */
    fun key(event: KeyEvent): Boolean {
        val code = event.keyCode
        if (code !in KEYS) return false
        val down = event.action == KeyEvent.ACTION_DOWN
        if (code == KeyEvent.KEYCODE_BACK) {
            // On key-up, as everywhere in Classic, so one press never goes back twice.
            if (!down) { if (panel != null) closePanel() else back(); invalidate() }
            return true
        }
        if (!down) return true
        if (panel != null) panelKey(code, event.repeatCount) else press(code, event.repeatCount)
        invalidate()
        return true
    }

    protected abstract fun press(code: Int, repeats: Int)
    protected abstract fun back()
    /** Has come to the front (again). */
    abstract fun shown()
    /** Something behind it changed (a list, a mark) while it's at the front. */
    open fun refreshed() { invalidate() }
    /** Another screen has gone in front of it. */
    open fun covered() {}
    /** Lets its pictures go: the player needs the memory. */
    abstract fun rest()
    /** The line of its screen the remote is on, where it draws a screen's own lines. */
    open val cursor: Int? get() = null
    abstract fun close()

    protected val u = resources.displayMetrics.widthPixels / 1280f
    protected fun ink(size: Float, colour: Int, face: Typeface) =
        TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = size * u; color = colour; typeface = face }
    protected val space = face(app, "space-bold.ttf", Typeface.DEFAULT_BOLD)
    protected val inter = face(app, "inter-regular.ttf", Typeface.DEFAULT)
    protected val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    protected val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    protected val picture = Paint(Paint.FILTER_BITMAP_FLAG)
    protected val box = RectF()
    private val badgeInk = ink(13f, THEME.text, Typeface.MONOSPACE)

    init { setBackgroundColor(THEME.background) }

    protected fun cut(t: String, p: TextPaint, w: Float) = TextUtils.ellipsize(t, p, w, TextUtils.TruncateAt.END).toString()

    protected fun wrap(t: String, p: TextPaint, w: Float, most: Int): List<String> {
        val out = ArrayList<String>()
        var rest = t.replace(Regex("\\s+"), " ").trim()
        while (rest.isNotEmpty() && out.size < most) {
            if (out.size == most - 1) { out += cut(rest, p, w); break }
            var n = p.breakText(rest, true, w, null)
            if (n < rest.length) rest.lastIndexOf(' ', n).takeIf { it > 0 }?.let { n = it }
            out += rest.substring(0, n).trim()
            rest = rest.substring(n).trim()
        }
        return out
    }

    protected fun round(c: Canvas, x: Float, y: Float, w: Float, h: Float, r: Float, colour: Int) {
        fill.color = colour
        box.set(x, y, x + w, y + h)
        c.drawRoundRect(box, r, r, fill)
    }

    /** The white line round what you're on. */
    protected fun ring(c: Canvas, x: Float, y: Float, w: Float, h: Float, r: Float) {
        stroke.color = THEME.text
        stroke.strokeWidth = 4 * u
        box.set(x - 5 * u, y - 5 * u, x + w + 5 * u, y + h + 5 * u)
        c.drawRoundRect(box, r + 4 * u, r + 4 * u, stroke)
    }

    /** A word on a picture, no wider than [most]; at the left of [x], or ending at it. */
    protected fun badge(c: Canvas, t: String, x: Float, y: Float, most: Float, loud: Boolean = false, ends: Boolean = false) {
        val s = if (badgeInk.measureText(t) > most) cut(t, badgeInk, most) else t
        val w = badgeInk.measureText(s) + 14 * u
        val left = if (ends) x - w else x
        round(c, left, y, w, 24 * u, 5 * u, if (loud) THEME.title else Color.argb(230, 14, 11, 7))
        badgeInk.color = if (loud) THEME.barText else THEME.text
        c.drawText(s, left + 7 * u, y + 17 * u, badgeInk)
    }

    protected fun bar(c: Canvas, x: Float, y: Float, w: Float, part: Float) {
        fill.color = Color.argb(230, 14, 11, 7)
        c.drawRect(x, y - 6 * u, x + w, y, fill)
        fill.color = THEME.title
        c.drawRect(x, y - 6 * u, x + w * part.coerceIn(0f, 1f), y, fill)
    }

    // ---- sliding -------------------------------------------------------------------------------

    protected var sliding = PosterHome.slides(app)
    private var lastFrame = 0L
    private var frameMs = 16L
    /** Set by [ease] when there's more to come; read and cleared as each frame starts. */
    protected var moving = false

    protected fun frame(): Long { val now = System.currentTimeMillis(); frameMs = (now - lastFrame).coerceIn(8, 48); lastFrame = now; moving = false; return now }

    /** [now] eased towards [to]: quick at first, then settling. */
    protected fun ease(now: Float, to: Float): Float {
        if (now < 0 || !sliding) return to
        val next = now + (to - now) * (1f - Math.exp(-frameMs / 55.0).toFloat())
        return if (Math.abs(to - next) < 0.75f) to else { moving = true; next }
    }

    // ---- whose profile -------------------------------------------------------------------------

    private val whoInk = ink(15f, THEME.dim, inter)
    private val initialInk = ink(16f, THEME.title, space)
    protected var whose = Profiles.current(app)?.name.orEmpty()
        private set
    /** Read again whenever a screen comes to the front: it may have been renamed, or changed. */
    fun readName() { whose = Profiles.current(app)?.name.orEmpty() }

    /** Your initial in a circle, as in Modern's menu. */
    protected fun initial(c: Canvas, x: Float, cy: Float, r: Float, lit: Boolean = false) {
        fill.color = if (lit) THEME.barText else TINT
        c.drawCircle(x, cy, r, fill)
        stroke.color = THEME.title
        stroke.strokeWidth = 1.5f * u
        if (!lit) c.drawCircle(x, cy, r, stroke)
        val t = whose.trim().take(1).uppercase()
        initialInk.textSize = r * 1.05f
        c.drawText(t, x - initialInk.measureText(t) / 2, cy + r * 0.37f, initialInk)
    }

    /** Whose profile this is, at the top right of a page. */
    protected fun who(c: Canvas, right: Float = width - 37 * u, cy: Float = 40 * u) {
        if (whose.isBlank()) return
        val x = right - 15 * u
        initial(c, x, cy, 15 * u)
        val t = cut(whose, whoInk, 220 * u)
        c.drawText(t, x - 25 * u - whoInk.measureText(t), cy + 5 * u, whoInk)
    }

    // ---- the panel -----------------------------------------------------------------------------

    /** A line of the panel: [on] shows a tick and keeps it open; no [act] makes it a heading. */
    class Choice(val label: () -> String, val on: (() -> Boolean)? = null, val act: (() -> Unit)? = null) {
        constructor(label: String, act: () -> Unit) : this({ label }, null, act)
        /** One of Classic's own lines, doing just what it does there. */
        constructor(r: Row, app: MainActivity) : this({ r.label }, null, { r.opens?.let { app.push(it()) } ?: r.action?.invoke() ?: Unit })
    }

    private class Panel(val title: String, val line: List<String>, val list: List<Choice>, var at: Int, var top: Int = 0)
    private var panel: Panel? = null
    protected val panelOpen get() = panel != null
    private val panelTitle = ink(23f, THEME.text, space)
    private val panelLine = ink(16f, THEME.dim, inter)
    private val panelInk = ink(18f, THEME.text, inter)

    protected fun openPanel(title: String, line: String, list: List<Choice>) {
        val all = list + Choice("Close") {}
        panel = Panel(cut(title, panelTitle, 340 * u), wrap(line, panelLine, 340 * u, 4), all, all.indexOfFirst { it.act != null })
        invalidate()
    }

    protected fun closePanel() { panel = null; invalidate() }

    private fun panelKey(code: Int, repeats: Int) {
        val p = panel ?: return
        when (code) {
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> {
                val by = if (code == KeyEvent.KEYCODE_DPAD_UP) -1 else 1
                var n = p.at + by
                while (n in p.list.indices && p.list[n].act == null) n += by
                if (n in p.list.indices) p.at = n
            }
            KeyEvent.KEYCODE_DPAD_LEFT -> if (repeats == 0) closePanel()
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> if (repeats == 0) {
                val x = p.list[p.at]
                if (x.on == null) closePanel()
                x.act?.invoke()
                refreshed()
            }
        }
    }

    protected fun drawPanel(c: Canvas) {
        val p = panel ?: return
        c.drawColor(Color.argb(150, 0, 0, 0))
        val x = width - 420 * u
        fill.color = RAISED
        c.drawRect(x, 0f, width.toFloat(), height.toFloat(), fill)
        c.drawText(p.title, x + 38 * u, 72 * u, panelTitle)
        var y = 100 * u
        p.line.forEach { c.drawText(it, x + 38 * u, y, panelLine); y += 23 * u }
        y += 8 * u
        val each = 62 * u
        val fits = ((height - y - 20 * u) / each).toInt().coerceAtLeast(3)
        if (p.at < p.top) p.top = p.at
        if (p.at > p.top + fits - 1) p.top = p.at - fits + 1
        for (i in p.top until minOf(p.list.size, p.top + fits)) {
            val l = p.list[i]
            if (l.act == null) c.drawText(l.label(), x + 38 * u, y + 38 * u, panelLine)
            else {
                val lit = i == p.at
                round(c, x + 34 * u, y, 352 * u, 52 * u, 10 * u, if (lit) THEME.title else THEME.background)
                panelInk.color = if (lit) THEME.barText else THEME.text
                c.drawText(cut((if (l.on?.invoke() == true) "✓  " else "") + l.label(), panelInk, 318 * u), x + 52 * u, y + 32 * u, panelInk)
            }
            y += each
        }
    }

    // ---- icons, drawn with a line ----------------------------------------------------------------

    enum class Icon { BASKET, GRID, FOLDER, ROWS, SEARCH, YOU, CHECKOUT, LISTS, FOLLOW, MORE }

    private fun path(f: Path.(Float) -> Unit) = Path().apply { f(u) }
    private val shapes by lazy {
        mapOf(
            Icon.BASKET to path { k -> moveTo(-10 * k, -3 * k); lineTo(10 * k, -3 * k); lineTo(7.5f * k, 9 * k); lineTo(-7.5f * k, 9 * k); close()
                moveTo(-6 * k, -3 * k); lineTo(-1.5f * k, -10 * k); moveTo(6 * k, -3 * k); lineTo(1.5f * k, -10 * k) },
            Icon.FOLDER to path { k -> moveTo(-10 * k, 8 * k); lineTo(-10 * k, -8 * k); lineTo(-3 * k, -8 * k); lineTo(0f, -5 * k); lineTo(10 * k, -5 * k); lineTo(10 * k, 8 * k); close() },
            Icon.CHECKOUT to path { k -> moveTo(-10 * k, -8 * k); lineTo(-7.5f * k, -8 * k); lineTo(-5 * k, 3 * k); lineTo(6 * k, 3 * k); lineTo(8.5f * k, -4.5f * k); lineTo(-6.5f * k, -4.5f * k)
                addCircle(-3.5f * k, 8 * k, 1.2f * k, Path.Direction.CW); addCircle(5 * k, 8 * k, 1.2f * k, Path.Direction.CW) },
            Icon.LISTS to path { k -> moveTo(-6 * k, -9 * k); lineTo(6 * k, -9 * k); lineTo(6 * k, 9 * k); lineTo(0f, 4 * k); lineTo(-6 * k, 9 * k); close() },
            Icon.FOLLOW to path { k -> moveTo(-7 * k, 5 * k); lineTo(-7 * k, -1 * k); cubicTo(-7 * k, -11 * k, 7 * k, -11 * k, 7 * k, -1 * k); lineTo(7 * k, 5 * k); lineTo(9 * k, 7 * k); lineTo(-9 * k, 7 * k); close()
                moveTo(-2 * k, 10 * k); lineTo(2 * k, 10 * k) },
        )
    }

    protected fun icon(c: Canvas, p: Icon, x: Float, cy: Float, ink: Int) {
        stroke.color = ink
        stroke.strokeWidth = 2 * u
        c.save()
        c.translate(x, cy)
        when (p) {
            Icon.GRID -> for (a in 0..1) for (b in 0..1) { val l = (-9 + a * 11) * u; val t = (-9 + b * 11) * u; c.drawRect(l, t, l + 7 * u, t + 7 * u, stroke) }
            Icon.ROWS -> for (i in -1..1) { c.drawRect(-10 * u, (i * 7 - 1.5f) * u, -7 * u, (i * 7 + 1.5f) * u, stroke); c.drawLine(-2 * u, i * 7 * u, 10 * u, i * 7 * u, stroke) }
            Icon.SEARCH -> { c.drawCircle(-2 * u, -2 * u, 7 * u, stroke); c.drawLine(3 * u, 3 * u, 9 * u, 9 * u, stroke) }
            Icon.YOU -> { c.drawCircle(0f, 0f, 10 * u, stroke); c.drawCircle(0f, -3 * u, 3.2f * u, stroke); box.set(-6 * u, 2 * u, 6 * u, 13 * u); c.drawArc(box, 200f, 140f, false, stroke) }
            Icon.MORE -> { fill.color = ink; for (i in -1..1) c.drawCircle(i * 7 * u, 0f, 2 * u, fill) }
            else -> shapes[p]?.let { c.drawPath(it, stroke) }
        }
        c.restore()
    }

    companion object {
        /** Modern's colours, for Classic's own screens too while this look is on. */
        val THEME = Look.Theme("Modern", Color.rgb(14, 11, 7), Color.rgb(244, 235, 221), Color.rgb(179, 165, 142),
            Color.rgb(242, 181, 63), Color.rgb(242, 181, 63), Color.rgb(26, 18, 6))
        val RAISED = Color.rgb(26, 21, 14)
        val BAR = Color.rgb(18, 14, 9)
        val LINE = Color.rgb(46, 38, 26)
        val TINT = Color.rgb(42, 31, 12)

        private val KEYS = setOf(KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_MEDIA_REWIND, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD,
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY)

        // Read once: old Android never lets go of a font read from a file.
        private val faces = HashMap<String, Typeface>()
        private fun face(app: MainActivity, n: String, other: Typeface) =
            faces.getOrPut(n) { runCatching { Typeface.createFromAsset(app.assets, "fonts/$n") }.getOrDefault(other) }
    }
}
