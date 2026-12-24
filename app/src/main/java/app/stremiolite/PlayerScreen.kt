package app.stremiolite

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

/**
 * What's drawn over the picture in the app's own player, in your Classic theme and plain text: the
 * bar at the bottom, the prompts, and the panel. It only draws; [ClassicPlayerActivity] decides.
 */
class PlayerScreen(context: Context, private val touch: Boolean) : FrameLayout(context) {
    interface Taps {
        fun picture()
        fun toggle()
        fun more()
        fun close()
        fun prompt()
        fun undo()
        fun row(index: Int)
        fun spot(fraction: Float, done: Boolean)
    }

    /** One line of the panel: a heading, a choice ([on] shows its mark), or a step with ◄ ► ([less], [more]). */
    class Line(
        val text: String, val heading: Boolean = false, val on: Boolean? = null, val value: String? = null,
        val less: (() -> Unit)? = null, val more: (() -> Unit)? = null, val act: (() -> Unit)? = null,
    ) {
        val can get() = act != null || more != null
    }

    var taps: Taps? = null
    private val theme = Look.theme(context)
    private val sp = Look.size(context).sp.coerceAtMost(24f)
    private val density = resources.displayMetrics.density
    private fun dp(v: Int) = (v * density).toInt()
    private fun see(colour: Int, alpha: Int) = Color.argb(alpha, Color.red(colour), Color.green(colour), Color.blue(colour))

    private fun text(size: Float, colour: Int) = TextView(context).apply {
        typeface = Typeface.MONOSPACE
        setTextSize(TypedValue.COMPLEX_UNIT_SP, size)
        setTextColor(colour)
        maxLines = 1
        ellipsize = android.text.TextUtils.TruncateAt.END
    }

    private fun boxed(colour: Int, back: Int) = text(sp, colour).apply { setBackgroundColor(back); setPadding(dp(14), dp(8), dp(14), dp(8)); visibility = GONE }

    private val middle = boxed(theme.text, see(theme.background, 200))
    private val note = boxed(theme.text, see(theme.background, 220))
    private val undo = boxed(theme.text, see(theme.background, 220)).apply { setOnClickListener { taps?.undo() } }
    private val prompt = boxed(theme.barText, theme.bar).apply { maxLines = 3; setOnClickListener { taps?.prompt() } }

    private val title = text(sp, theme.title)
    private val state = text(sp * 0.85f, theme.title)
    private val clockNow = text(sp, theme.text)
    private val clockEnd = text(sp, theme.text)
    private val left = text(sp * 0.85f, theme.dim)
    private val hint = text(sp * 0.85f, theme.dim)
    val track = Track(context)
    /** The picture of the spot you're moving to, over its place on the bar. */
    private val shot = android.widget.ImageView(context).apply {
        setBackgroundColor(theme.bar)
        val edge = (2 * density).toInt(); setPadding(edge, edge, edge, edge)
        scaleType = android.widget.ImageView.ScaleType.FIT_XY
        visibility = GONE
    }
    private val bar = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundColor(see(theme.background, 215))
        setPadding(dp(36), dp(12), dp(36), dp(18))
        visibility = GONE
        isClickable = true          // a tap on it isn't a tap on the picture
    }

    /** The times in the corners: beside the controls, or left on by themselves, dimmed. */
    private fun corner() = text(sp * 0.85f, Color.WHITE).apply { setShadowLayer(3f * density, 0f, density, Color.BLACK); visibility = GONE }
    private val topTimes = corner()
    private val underTimes = corner().apply { alpha = 0.6f }
    private val leftTimes = corner()
    private val rightTimes = corner()
    private val lowTimes = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        setPadding(dp(36), 0, dp(36), dp(20))
        addView(leftTimes, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
        addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
        addView(rightTimes, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
    }

    /** The play bar kept on by itself: a thin line beneath the times, clear of the subtitles. */
    private inner class Thin(context: Context) : View(context) {
        var gone = 0f
        private val p = Paint()
        override fun onDraw(c: Canvas) {
            val w = width.toFloat(); val h = height.toFloat()
            p.color = Color.argb(90, 255, 255, 255); c.drawRect(0f, 0f, w, h, p)
            p.color = theme.title; c.drawRect(0f, 0f, w * gone, h, p)
        }
    }
    private val thin = Thin(context).apply { visibility = GONE }

    /** The bar by itself, [bright] (0 to 1), or put away with 0. It's only redrawn when it has moved on. */
    fun thin(bright: Float) {
        val v = if (bright > 0f) VISIBLE else GONE
        if (thin.visibility != v) { thin.visibility = v; lowTimes.setPadding(dp(36), 0, dp(36), dp(if (v == VISIBLE) 6 else 20)) }
        if (v == GONE) return
        if (thin.alpha != bright) thin.alpha = bright
        if (Math.abs(part - thin.gone) * thin.width >= 1f) { thin.gone = part; thin.invalidate() }
    }

    private val panel = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundColor(see(theme.background, 235))
        setPadding(dp(20), dp(24), dp(20), dp(24))
        visibility = GONE
        isClickable = true
    }
    /** The lights down: black, a ring and a word, over everything until the film is ready. */
    private inner class Curtain(context: Context) : View(context) {
        var part = -1f; var number = ""; var word = ""; var line = ""
        private val u get() = width / 1280f
        private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
        private val box = android.graphics.RectF()
        private val bold = if (PosterHome.on(context)) runCatching { Typeface.createFromAsset(context.assets, "fonts/space-bold.ttf") }.getOrDefault(Typeface.DEFAULT_BOLD) else Typeface.MONOSPACE
        private fun said(c: Canvas, t: String, y: Float, size: Float, colour: Int, face: Typeface) {
            p.style = Paint.Style.FILL; p.typeface = face; p.textSize = size * u; p.color = colour
            c.drawText(t, (width - p.measureText(t)) / 2, y, p)
        }
        override fun onDraw(c: Canvas) {
            c.drawColor(Color.BLACK)
            val x = width / 2f
            val y = height / 2f - 20 * u
            val r = 46 * u
            p.style = Paint.Style.STROKE; p.strokeWidth = 4 * u
            p.color = see(theme.title, 60)
            c.drawCircle(x, y, r, p)
            p.color = theme.title
            box.set(x - r, y - r, x + r, y + r)
            // Filling while it counts; going round while it waits.
            if (part >= 0) c.drawArc(box, -90f, 360f * part, false, p)
            else c.drawArc(box, (System.currentTimeMillis() % 1_100) / 1_100f * 360f, 100f, false, p)
            if (number.isNotEmpty()) said(c, number, y + 12 * u, 34f, Color.WHITE, bold)
            said(c, word, y + 90 * u, 23f, Color.WHITE, bold)
            if (line.isNotEmpty()) said(c, line, y + 124 * u, 15f, Color.argb(150, 255, 255, 255), Typeface.MONOSPACE)
        }
    }
    private val curtain = Curtain(context)

    /** [part]: how much of the count has gone (0 to 1), or -1 while waiting. */
    fun lights(part: Float, number: String, word: String, line: String) {
        curtain.part = part; curtain.number = number; curtain.word = word; curtain.line = line
        curtain.invalidate()
    }
    fun liftLights() { curtain.animate().alpha(0f).setDuration(450).withEndAction { curtain.visibility = GONE }.start() }

    private val pool = ArrayList<TextView>()
    private var first = 0

    init {
        setOnClickListener { taps?.picture() }
        fun row(a: View, b: View) = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(a, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)); addView(b, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
        }
        bar.addView(row(title, state))
        bar.addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(8), 0, dp(8))
            addView(clockNow, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
            addView(track, LinearLayout.LayoutParams(0, dp(if (touch) 36 else 18), 1f).apply { leftMargin = dp(14); rightMargin = dp(14) })
            addView(clockEnd, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
        })
        bar.addView(row(left, hint))
        // Buttons for a finger; a remote has its own.
        if (touch) bar.addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            fun button(label: String, act: () -> Unit) = addView(text(sp, theme.text).apply { text = "[ $label ]"; setPadding(0, dp(12), dp(24), dp(4)); setOnClickListener { act() } })
            button("play / pause") { taps?.toggle() }
            button("sound, subtitles") { taps?.more() }
            button("close") { taps?.close() }
        })
        addView(middle, LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.CENTER))
        addView(note, LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = dp(28) })
        val low = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            fun right() = LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { gravity = Gravity.END; rightMargin = dp(36); bottomMargin = dp(14) }
            addView(undo, right())
            addView(prompt, right())
            addView(lowTimes, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            addView(thin, LinearLayout.LayoutParams(MATCH_PARENT, dp(3)).apply { leftMargin = dp(36); rightMargin = dp(36); bottomMargin = dp(11) })
            addView(shot, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { bottomMargin = dp(10) })
            addView(bar, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        }
        addView(topTimes, LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.TOP or Gravity.END).apply { topMargin = dp(24); rightMargin = dp(36) })
        addView(underTimes, LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.TOP or Gravity.END).apply { topMargin = dp(48); rightMargin = dp(36) })
        addView(low, LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.BOTTOM))
        addView(panel, LayoutParams(0, MATCH_PARENT, Gravity.END))
        addView(curtain, LayoutParams(MATCH_PARENT, MATCH_PARENT))
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val wide = maxOf(w * 45 / 100, minOf(w, dp(420)))
        if (panel.layoutParams.width != wide) post { panel.layoutParams = LayoutParams(wide, MATCH_PARENT, Gravity.END) }
    }

    private fun TextView.say(t: String?) {
        val v = if (t.isNullOrEmpty()) GONE else VISIBLE
        if (visibility != v) visibility = v
        if (v == VISIBLE && text.toString() != t) text = signed(t!!)
    }

    /** How much of the film has played (0 to 1), for the circle that fills. */
    var part = 0f

    /** The signs in [t] drawn as pictures the height of the letters. */
    private fun signed(t: String): CharSequence {
        if (t.none { it in PlayerTimes.SIGNS }) return t
        return android.text.SpannableString(t).apply {
            t.forEachIndexed { i, ch -> if (ch in PlayerTimes.SIGNS) setSpan(Sign(ch), i, i + 1, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) }
        }
    }

    private inner class Sign(private val sign: Char) : android.text.style.ReplacementSpan() {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
        private val box = android.graphics.RectF()
        private fun side(paint: Paint) = paint.textSize * 0.78f
        override fun getSize(paint: Paint, text: CharSequence?, start: Int, end: Int, fm: Paint.FontMetricsInt?) = Math.ceil(side(paint).toDouble()).toInt()

        override fun draw(c: Canvas, text: CharSequence?, start: Int, end: Int, x: Float, top: Int, y: Int, bottom: Int, paint: Paint) {
            val s = side(paint)
            val cx = x + s / 2
            val cy = y - paint.textSize * 0.34f
            val line = s * 0.12f
            val r = s / 2 - line / 2
            p.color = paint.color
            p.strokeWidth = line
            fun ring(r: Float) { p.style = Paint.Style.STROKE; c.drawCircle(cx, cy, r, p) }
            fun wedge(part: Float) {
                p.style = Paint.Style.FILL
                box.set(cx - r, cy - r, cx + r, cy + r)
                if (part >= 1f) c.drawCircle(cx, cy, r, p) else if (part > 0f) c.drawArc(box, -90f, 360f * part, true, p)
            }
            fun hands(r: Float) { p.style = Paint.Style.STROKE; c.drawLine(cx, cy, cx, cy - r * 0.55f, p); c.drawLine(cx, cy, cx + r * 0.42f, cy + r * 0.22f, p) }
            when (sign) {
                PlayerTimes.SIGN_PIE -> { ring(r); wedge(part) }
                PlayerTimes.SIGN_HALF -> { ring(r); wedge(0.5f) }
                PlayerTimes.SIGN_FULL -> { ring(r); wedge(1f) }
                PlayerTimes.SIGN_ALARM -> {
                    val small = r * 0.8f
                    ring(small); hands(small)
                    c.drawLine(cx - r, cy - r * 0.6f, cx - r * 0.55f, cy - r, p); c.drawLine(cx + r, cy - r * 0.6f, cx + r * 0.55f, cy - r, p)
                }
                // A clock turned back: most of a circle, with its arrow head at the open end.
                PlayerTimes.SIGN_SITTING -> {
                    p.style = Paint.Style.STROKE
                    box.set(cx - r, cy - r, cx + r, cy + r)
                    c.drawArc(box, -150f, 300f, false, p)
                    c.drawLine(cx - r, cy - r * 0.95f, cx - r * 0.87f, cy - r * 0.45f, p); c.drawLine(cx - r * 0.35f, cy - r * 0.4f, cx - r * 0.87f, cy - r * 0.45f, p)
                    hands(r)
                }
                PlayerTimes.SIGN_FROM -> {
                    p.style = Paint.Style.FILL_AND_STROKE
                    c.drawLine(cx - r, cy - r * 0.8f, cx - r, cy + r * 0.8f, p)
                    c.drawPath(android.graphics.Path().apply { moveTo(cx - r * 0.4f, cy - r * 0.75f); lineTo(cx + r * 0.85f, cy); lineTo(cx - r * 0.4f, cy + r * 0.75f); close() }, p)
                }
                PlayerTimes.SIGN_PAUSED -> {
                    p.style = Paint.Style.FILL
                    c.drawRect(cx - r * 0.75f, cy - r, cx - r * 0.2f, cy + r, p); c.drawRect(cx + r * 0.2f, cy - r, cx + r * 0.75f, cy + r, p)
                }
            }
        }
    }

    /** What each corner says ("" for nothing) and how bright; it eases there as the controls come and go. */
    fun times(top: String, left: String, right: String, bright: Float) {
        for ((v, t) in listOf(topTimes to top, leftTimes to left, rightTimes to right)) {
            val new = v.visibility != VISIBLE && t.isNotEmpty()
            v.say(t)
            if (new) { v.animate().cancel(); v.alpha = 0f; v.tag = null }
            if (t.isNotEmpty() && v.tag != bright) { v.tag = bright; v.animate().alpha(bright).setDuration(260).start() }
        }
    }

    /** A quiet line under the times: how the previews are coming on. */
    fun under(t: String) = underTimes.say(t)
    fun middle(t: String?) = middle.say(t)
    fun note(t: String?) = note.say(t)
    fun undo(t: String?) = undo.say(t)
    fun prompt(t: String?) = prompt.say(t)

    fun hideBar() { if (bar.visibility != GONE) bar.visibility = GONE; shot(null, 0f) }

    /** Shows [b] above the bar at [fraction] of the film, or nothing. */
    fun shot(b: android.graphics.Bitmap?, fraction: Float) {
        if (b == null || track.width == 0) { if (shot.visibility != GONE) shot.visibility = GONE; return }
        val w = width * 21 / 100
        val h = w * b.height / b.width
        val l = shot.layoutParams
        if (l.width != w || l.height != h) { l.width = w; l.height = h; shot.layoutParams = l }
        if (shot.tag !== b) { shot.tag = b; shot.setImageBitmap(b) }
        shot.translationX = ((track.parent as View).left + track.left + track.width * fraction - w / 2f)
            .coerceIn(bar.paddingLeft.toFloat(), (width - bar.paddingRight - w).toFloat().coerceAtLeast(bar.paddingLeft.toFloat()))
        if (shot.visibility != VISIBLE) shot.visibility = VISIBLE
    }

    fun bar(title: String, state: String, now: String, end: String, left: String, hint: String) {
        if (bar.visibility != VISIBLE) bar.visibility = VISIBLE
        this.title.say(title.ifEmpty { " " }); this.state.say(state); clockNow.say(now); clockEnd.say(end); this.left.say(left.ifEmpty { " " }); this.hint.say(hint)
        track.invalidate()
    }

    // ---- the panel ---------------------------------------------------------------------------

    val panelShown get() = panel.visibility == VISIBLE
    fun hidePanel() { panel.visibility = GONE }

    /** Draws the part of [lines] around the one you're on. */
    fun panel(lines: List<Line>, at: Int) {
        if (pool.isEmpty()) {
            val paint = Paint().apply { typeface = Typeface.MONOSPACE; textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, sp, resources.displayMetrics) }
            val pad = dp(if (touch) 9 else 4)
            val each = (paint.fontSpacing + pad * 2 + 2).toInt()
            val fits = ((height.takeIf { it > 0 } ?: resources.displayMetrics.heightPixels) - dp(48)) / each
            for (i in 0 until fits.coerceIn(5, 24)) pool += text(sp, theme.text).apply {
                setPadding(dp(10), pad, dp(10), pad)
                includeFontPadding = false
                setOnClickListener { taps?.row(first + i) }
                panel.addView(this, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            }
        }
        val room = pool.size
        // Two lines kept above and below, so a heading stays with its first choice.
        if (at < first + 2) first = at - 2
        if (at > first + room - 3) first = at - room + 3
        first = first.coerceIn(0, (lines.size - room).coerceAtLeast(0))
        pool.forEachIndexed { i, v ->
            val l = lines.getOrNull(first + i)
            if (l == null) { v.text = ""; v.setBackgroundColor(Color.TRANSPARENT); return@forEachIndexed }
            val lit = first + i == at
            v.text = when {
                l.heading -> "── ${l.text} ──"
                l.value != null -> "  ${l.text}  ◄ ${l.value} ►"
                l.on != null -> (if (l.on) "● " else "  ") + l.text
                else -> "  " + l.text
            }
            v.setTextColor(if (lit) theme.barText else if (l.heading) theme.title else if (l.can) theme.text else theme.dim)
            v.setBackgroundColor(if (lit) theme.bar else Color.TRANSPARENT)
        }
        if (panel.visibility != VISIBLE) panel.visibility = VISIBLE
    }

    /** The line showing where you are: played, loaded, the intro and credits, your moments, where you were. */
    inner class Track(context: Context) : View(context) {
        var length = 0L
        var at = 0L
        var loaded = 0L
        var was = -1L
        var parts: List<Skips.Seg> = emptyList()
        var moments: List<Long> = emptyList()
        private val p = Paint()

        private fun box(c: Canvas, from: Long, to: Long, colour: Int, top: Float, bottom: Float) {
            if (length <= 0 || to <= from) return
            p.color = colour
            c.drawRect(width * (from.toFloat() / length), height * top, width * (to.toFloat() / length).coerceAtMost(1f), height * bottom, p)
        }

        private fun mark(c: Canvas, ms: Long, colour: Int) {
            if (length <= 0) return
            val x = (width * (ms.toFloat() / length)).coerceIn(0f, width - 3 * density)
            p.color = colour
            c.drawRect(x, 0f, x + 3 * density, height.toFloat(), p)
        }

        override fun onDraw(c: Canvas) {
            p.color = see(theme.dim, 90)
            c.drawRect(0f, height * 0.25f, width.toFloat(), height * 0.75f, p)
            box(c, 0, loaded, see(theme.dim, 150), 0.25f, 0.75f)
            box(c, 0, at, theme.bar, 0.25f, 0.75f)
            for (s in parts) box(c, s.start, if (s.end <= s.start) length else s.end, theme.title, 0.82f, 0.95f)
            for (m in moments) mark(c, m, theme.title)
            if (was >= 0) mark(c, was, theme.dim)
            mark(c, at, theme.text)
        }

        @android.annotation.SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(e: MotionEvent): Boolean {
            if (length <= 0) return false
            val f = (e.x / width.coerceAtLeast(1)).coerceIn(0f, 1f)
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> { parent?.requestDisallowInterceptTouchEvent(true); taps?.spot(f, false) }
                MotionEvent.ACTION_UP -> taps?.spot(f, true)
            }
            return true
        }
    }
}
