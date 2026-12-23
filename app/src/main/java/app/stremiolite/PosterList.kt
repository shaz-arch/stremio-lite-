package app.stremiolite

import android.annotation.SuppressLint
import android.graphics.Canvas
import android.graphics.Typeface
import android.view.KeyEvent

/**
 * A row opened as a detailed list, for the light poster look: a small poster, then the title, its genres
 * and length, when it came out, its score and age rating. Pages load as you near the bottom.
 */
@SuppressLint("ViewConstructor")
class PosterList private constructor(
    app: MainActivity, private val title: String, private val about: String,
    /** Titles after the first [skip]; blocking. */
    private val page: (Int) -> List<Pair<Addon, Meta>>,
    /** Everything comes at once. */
    private val whole: Boolean, private val placeKey: String?, private val firstOrder: String,
    /** The rating filter is for this list (not your own lists, nor a search). */
    private val sifted: Boolean = false,
) : Board(app) {
    companion object {
        private val places = HashMap<String, Int>()

        private fun open(b: PosterList, title: String) = Screen(title, emptyList()).also { s -> s.board = b; b.screen = s; s.onShow = { b.begin() } }

        /** A catalogue row. */
        fun row(app: MainActivity, a: Addon, c: Addon.Catalog, title: String): Screen = open(
            PosterList(app, title, listOf(a.name.substringBefore('|').trim().replace(Regex("(?i)\\s*\\(stick\\)"), ""), MetaParse.typeLabel(c.type)).filter { it.isNotBlank() }.joinToString(" · "),
                { skip -> CataloguePages.page(a, c, skip).map { a to it } }, false, "${a.transportUrl}|${c.type}|${c.id}", "the row's order", sifted = !CataloguePages.isPersonal(c)), title)

        /** Titles already found (a search), or found all at once ([load], blocking). */
        fun of(app: MainActivity, title: String, about: String, load: () -> List<Pair<Addon, Meta>>): Screen =
            open(PosterList(app, title, about, { load() }, true, null, "best match"), title)
    }

    private class Item(val addon: Addon, val meta: Meta, val poster: String) {
        var line = ""; var out = ""; var score = ""; var kind = ""; var name: String? = null
    }

    private lateinit var screen: Screen
    private val all = ArrayList<Item>()
    private val seen = HashSet<String>()
    private var shown: List<Item> = emptyList()
    private var sent = 0
    private var busy = false
    private var ended = false
    private var error = ""
    private var sort = MetaSort.Mode.RELEVANCE
    private var marks: Map<String, String> = emptyMap()
    /** -1: on Sort, at the top. */
    private var at = 0
    private var y = -1f
    private var wantY = 0f
    private var pending = placeKey?.let { places[it] }?.takeIf { it in 1..400 }

    private val left = 68 * u
    private val top = 138 * u
    private val each = 98 * u
    private val pw = (54 * u).toInt()
    private val ph = (81 * u).toInt()
    private val posters = Posters(app.applicationContext, pw, ph, RAISED, threads = 3, share = 24) { invalidate() }

    private val big = ink(38f, THEME.text, space)
    private val mono = ink(15f, THEME.dim, Typeface.MONOSPACE)
    private val gold = ink(15f, THEME.title, Typeface.MONOSPACE)
    private val nameInk = ink(20f, THEME.text, space)
    private val soft = ink(15f, THEME.dim, inter)
    private val chip = ink(16f, THEME.text, inter)

    private fun begin() { marks = History.marks(app); if (all.isEmpty() && !ended && error.isEmpty()) more() else refreshed() }

    override fun shown() { sliding = PosterHome.slides(app); want(); invalidate() }
    override fun refreshed() { marks = History.marks(app); arrange(); want(); invalidate() }
    override fun covered() { placeKey?.let { places[it] = at }; posters.rest() }
    override fun rest() = posters.rest()
    override fun close() { placeKey?.let { places[it] = at }; posters.close() }

    private fun more() {
        if (busy || ended) return
        busy = true
        error = ""
        val skip = sent
        Net.async({ page(skip) }) { r ->
            busy = false
            r.onSuccess { got ->
                sent += got.size
                var added = 0
                got.forEach { (a, m) -> if (seen.add(m.type + ":" + m.id)) { all += item(a, m); added++ } }
                // An empty page, or only what's here already (some add-ons ignore skip): that's all.
                if (whole || got.isEmpty() || added == 0) ended = true
            }.onFailure { error = it.message?.takeIf { m -> it !is java.io.IOException && m.length < 90 } ?: Net.describe(it) }
            arrange()
            pending?.let { p -> if (p < shown.size) { at = p; pending = null; y = -1f } else if (ended || error.isNotEmpty()) pending = null else more() }
            RatingFill.fill(app, screen, all.map { it.meta }) { all.forEach { words(it) }; invalidate() }
            want()
            invalidate()
        }
        invalidate()
    }

    private fun item(a: Addon, m: Meta) = Item(a, m, posters.link(m.poster, m.id).let { posters.tiny(it) }).also { words(it) }

    private fun words(i: Item) {
        val m = i.meta
        i.line = listOf(m.genres.take(3).joinToString(", "), m.runtime, AgeRatings.label(m.id)).filter { it.isNotBlank() }.joinToString("  ·  ")
        i.out = (if (m.released.length == 10) BasketShelves.short(m.released) + " " + m.released.take(4) else m.year).take(12)
        i.score = if (m.rating.isNotBlank()) "★ ${m.rating}" else ""
        i.kind = when { SearchRank.isCollection(m, i.addon.name) -> "Collection"; m.type == "movie" -> "Film"; m.type == "series" -> "Show"; else -> m.type.replaceFirstChar { it.uppercase() } }
    }

    private fun arrange() {
        val on = shown.getOrNull(at)
        val hide = placeKey != null && Settings.hideWatched(app)
        val kept = if (sifted) RowRating.apply(all, Settings.rowRating(app)) { RowRating.of(it.meta) } else all
        shown = MetaSort.apply(kept.filter { !(hide && marks[it.meta.id] == Marks.WATCHED) && KidsGuard.allows(app, it.meta.id) }, sort) { it.meta }
        if (on != null && at >= 0) shown.indexOf(on).takeIf { it >= 0 }?.let { at = it }
        at = at.coerceIn(-1, (shown.size - 1).coerceAtLeast(0))
    }

    private fun want() {
        posters.want((listOf(at) + (at - 4..at + 9)).distinct().mapNotNull { shown.getOrNull(it)?.poster })
        if (at > shown.size - 15 && !ended && error.isEmpty()) more()
    }

    // ---- the remote ----------------------------------------------------------------------------

    override fun back() = app.back()

    override fun press(code: Int, repeats: Int) {
        when (code) {
            KeyEvent.KEYCODE_DPAD_UP -> if (at > -1 && (at > 0 || repeats == 0)) at--
            KeyEvent.KEYCODE_DPAD_DOWN -> if (at < shown.size - 1) at++ else if (error.isNotEmpty() && repeats == 0) { error = ""; more() }
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_MEDIA_REWIND -> if (at > 0) at = (at - 5).coerceAtLeast(0)
            KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> if (at >= 0) at = (at + 5).coerceAtMost((shown.size - 1).coerceAtLeast(0))
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> if (repeats == 0) {
                val i = shown.getOrNull(at)
                if (at == -1) { sort = MetaSort.next(sort); arrange(); at = -1 }
                else if (i != null) app.push(Details.screen(app, i.addon, i.meta))
            }
            else -> if (repeats == 0) shown.getOrNull(at)?.meta?.let { m -> BasketList.toggle(app, m.id, m.type, m.name, m.year); marks = History.marks(app) }
        }
        want()
    }

    // ---- drawing -------------------------------------------------------------------------------

    override fun onDraw(c: Canvas) {
        frame()
        val wide = width.toFloat()
        // The line you're on stays in view with one above and one below it.
        val view = height - top
        val a = at.coerceAtLeast(0) * each
        if (a - each < wantY) wantY = (a - each).coerceAtLeast(0f)
        if (a + each * 2 > wantY + view) wantY = a + each * 2 - view
        wantY = wantY.coerceIn(0f, (shown.size * each + 70 * u - view).coerceAtLeast(0f))
        y = ease(y, wantY)

        c.save()
        c.clipRect(0f, top - 8 * u, wide, height.toFloat())
        var n = (y / each).toInt().coerceAtLeast(0)
        while (n < shown.size) {
            val ly = Math.round(top + n * each - y).toFloat()
            if (ly > height) break
            line(c, shown[n], ly, wide - left * 2, n == at)
            n++
        }
        val foot = when {
            error.isNotEmpty() -> "Couldn't load ${if (shown.isEmpty()) "it" else "more"}: $error. Press Down to try again."
            busy -> "Loading…"
            shown.isEmpty() -> if (ended) "Nothing here right now." else "Loading…"
            ended -> "end of list  ·  ${shown.size} titles"
            else -> ""
        }
        if (foot.isNotEmpty()) c.drawText(cut(foot, mono, wide - left * 2), left, top + shown.size * each - y + 34 * u, mono)
        c.restore()

        c.drawText(cut(title, big, wide - left * 2 - 580 * u), left, 66 * u, big)
        c.drawText(about, left, 98 * u, mono)
        val label = "Sort: " + if (sort == MetaSort.Mode.RELEVANCE) firstOrder else sort.label.replaceFirstChar { it.lowercase() }
        val w = chip.measureText(label) + 36 * u
        who(c, wide - left - w - 26 * u, 58 * u)
        round(c, wide - left - w, 36 * u, w, 44 * u, 10 * u, if (at == -1) THEME.title else RAISED)
        chip.color = if (at == -1) THEME.barText else THEME.text
        c.drawText(label, wide - left - w + 18 * u, 64 * u, chip)
        if (moving) postInvalidateOnAnimation()
    }

    private fun line(c: Canvas, i: Item, y: Float, w: Float, lit: Boolean) {
        round(c, left, y, w, each - 8 * u, 11 * u, RAISED)
        posters.get(i.poster)?.let { c.drawBitmap(it, left + 8 * u, y + 4.5f * u, picture) }
        val tx = left + 80 * u
        val right = left + w
        val mark = when (val m = marks[i.meta.id]) { null -> ""; Marks.FAVOURITE -> "favourite"; else -> Queue.word(m).let { if (it.startsWith("✓")) it else it.substringAfter(' ') } }
        val room = w - 80 * u - 400 * u - if (mark.isEmpty()) 0f else gold.measureText(mark) + 24 * u
        val name = i.name ?: cut(i.meta.name, nameInk, w - 490 * u).also { i.name = it }
        c.drawText(if (mark.isEmpty()) name else cut(name, nameInk, room), tx, y + 38 * u, nameInk)
        if (mark.isNotEmpty()) c.drawText(mark, right - 410 * u - gold.measureText(mark), y + 38 * u, gold)
        c.drawText(cut(i.line, soft, w - 490 * u), tx, y + 65 * u, soft)
        c.drawText(i.out, right - 385 * u, y + 50 * u, mono)
        c.drawText(i.score, right - 225 * u, y + 50 * u, gold)
        c.drawText(i.kind, right - 115 * u, y + 50 * u, mono)
        if (lit) ring(c, left, y, w, each - 8 * u, 11 * u)
    }
}
