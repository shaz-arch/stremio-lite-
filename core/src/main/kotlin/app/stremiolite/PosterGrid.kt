package app.stremiolite

import org.json.JSONArray
import org.json.JSONObject

/**
 * Where the remote is on a screen of poster rows, and what that means for the screen: which rows and
 * posters are in view, and where each row slides to. Plain sums, no Android, so it can be checked anywhere.
 */
class PosterGrid(
    /** Posters that fit across, whole. */
    private val across: Int,
) {
    /** How many tiles each row has (a row still loading has 0). */
    var sizes: List<Int> = emptyList()
        set(v) { field = v; row = row.coerceIn(0, (v.size - 1).coerceAtLeast(0)) }

    /** How many fit across in a row of wider tiles. */
    var acrossOf: (Int) -> Int = { across }

    var row = 0; private set
    private val columns = HashMap<Int, Int>()
    private val firsts = HashMap<Int, Int>()

    fun column(r: Int = row): Int = (columns[r] ?: 0).coerceIn(0, ((sizes.getOrNull(r) ?: 0) - 1).coerceAtLeast(0))

    /** The first poster in view in a row: it moves only when you'd go past either edge. */
    fun first(r: Int): Int {
        val size = sizes.getOrNull(r) ?: 0
        val at = column(r)
        var f = firsts[r] ?: 0
        if (at < f) f = at
        val fits = acrossOf(r)
        if (at > f + fits - 1) f = at - fits + 1
        return f.coerceIn(0, (size - fits).coerceAtLeast(0))
    }

    /** Rows that sit square under each other (a grid of tiles, a keyboard): moving between two of them keeps your place across. */
    var tied: (Int) -> Boolean = { false }

    fun up(): Boolean = step(-1)
    fun down(): Boolean = step(1)

    private fun step(by: Int): Boolean {
        val to = row + by
        if (to !in sizes.indices) return false
        if (tied(row) && tied(to)) {
            val a = acrossOf(row); val b = acrossOf(to)
            // A row of wider keys: the one roughly below.
            columns[to] = if (a == b) column() else ((column() + 0.5) * b / a).toInt()
        }
        row = to
        return true
    }

    /** Puts the remote on a tile. */
    fun place(r: Int, c: Int) { row = r.coerceIn(0, (sizes.size - 1).coerceAtLeast(0)); columns[row] = c }

    /** Moves along the row; false at its end (or its start, where Left goes to the menu). */
    fun along(by: Int): Boolean {
        val size = sizes.getOrNull(row) ?: 0
        val was = column()
        val to = (was + by).coerceIn(0, (size - 1).coerceAtLeast(0))
        if (to == was) return false
        firsts[row] = first(row)
        columns[row] = to
        firsts[row] = first(row)
        return true
    }

    /** Starts again (the rows have changed places). */
    fun reset() { row = 0; columns.clear(); firsts.clear() }

    /** Rows worth having: the one you're on, the two below, the one above. Nearest first. */
    fun near(): List<Int> = listOf(row, row + 1, row + 2, row - 1).filter { it in sizes.indices }

    /** (row, column) of every poster worth having, most wanted first: on screen, then one step beyond. */
    fun wanted(): List<Pair<Int, Int>> {
        val out = ArrayList<Pair<Int, Int>>()
        fun add(r: Int, from: Int, to: Int) { val n = sizes.getOrNull(r) ?: return; for (c in from.coerceAtLeast(0)..to) if (c < n) out += r to c }
        if (sizes.isEmpty()) return out
        add(row, first(row), first(row) + across)
        add(row + 1, first(row + 1), first(row + 1) + across)
        add(row, first(row) + across + 1, first(row) + across + 3)
        add(row + 2, first(row + 2), first(row + 2) + across)
        add(row - 1, first(row - 1), first(row - 1) + across)
        return out
    }
}

/** Poster links, asked for at a size an old stick can take (drawn about 225 dots wide). */
object PosterLinks {
    // Any size at all: add-ons use "original", "w500", "w600_and_h900_bestv2" and others.
    private val tmdb = Regex("(image\\.tmdb\\.org(/|%2F)t(?:/|%2F)p(?:/|%2F))([A-Za-z0-9_]+)(/|%2F)", RegexOption.IGNORE_CASE)
    private val hub = Regex("(images\\.metahub\\.space(?:/|%2F)poster(?:/|%2F))(large|medium)(/|%2F)", RegexOption.IGNORE_CASE)
    private val tvdb = Regex("^(https?://artworks\\.thetvdb\\.com/banners/.*posters/.*?)(\\.\\w+)$")
    private val already = Regex("w(92|94|130|154|185|188|220|300|342)(_.*)?", RegexOption.IGNORE_CASE)

    fun small(url: String, id: String): String = when {
        url.startsWith("http") -> url
            .let { u -> tmdb.replace(u) { m -> if (already.matches(m.groupValues[3])) m.value else m.groupValues[1] + "w300_and_h450_bestv2" + m.groupValues[4] } }
            .let { u -> hub.replace(u, "$1small$3") }
            .let { u -> if (tvdb.matches(u) && !u.substringBeforeLast('.').endsWith("_t")) tvdb.replace(u, "$1_t$2") else u }
        Regex("tt\\d+").matches(id) -> "https://images.metahub.space/poster/small/$id/img"
        else -> ""
    }

    /** A smaller copy still, for a poster an inch high, where the source has one. */
    fun tiny(small: String): String = small.replace("/w300_and_h450_bestv2/", "/w154/").replace("%2Fw300_and_h450_bestv2%2F", "%2Fw154%2F")

    private val hugeWide = Regex("original|w500|w780|w1280|w1920.*", RegexOption.IGNORE_CASE)
    /** A wide picture (artwork, an episode's still) at [size], where the source has sizes. */
    fun wide(url: String, size: String): String = if (!url.startsWith("http")) "" else
        tmdb.replace(url) { m -> if (m.groupValues[3].equals(size, true) || !hugeWide.matches(m.groupValues[3])) m.value else m.groupValues[1] + size + m.groupValues[4] }
}

/** A Browse row as last seen, small enough to keep on the device, so it's there at once next time. */
object PosterRows {
    fun write(list: List<Meta>, at: Long): String {
        val a = JSONArray()
        list.forEach { m ->
            a.put(JSONArray().put(m.id).put(m.type).put(m.name).put(m.year).put(m.rating).put(m.runtime)
                .put(m.genres.take(3).joinToString("|")).put(m.description.take(240)).put(m.poster))
        }
        return JSONObject().put("at", at).put("titles", a).toString()
    }

    /** The titles and when they were fetched, or null if there's nothing usable. */
    fun read(text: String): Pair<List<Meta>, Long>? = try {
        val o = JSONObject(text)
        val a = o.getJSONArray("titles")
        (0 until a.length()).map { i ->
            val t = a.getJSONArray(i)
            Meta(t.getString(0), t.getString(1), t.getString(2), t.getString(3), t.getString(4), t.getString(5),
                t.getString(6).split('|').filter { it.isNotEmpty() }, t.getString(7), t.getString(8))
        }.takeIf { it.isNotEmpty() }?.let { it to o.getLong("at") }
    } catch (e: Exception) { null }
}

/** Counts how evenly the screen is drawn, to see whether a device is quick enough. */
class Smoothness {
    var frames = 0; private set
    /** Drawn a frame or more late (over 25 ms after the one before), and badly late (over 60 ms). */
    var late = 0; private set
    var bad = 0; private set
    var worst = 0L; private set
    private var last = 0L
    var presses = 0; private set
    private var pressTotal = 0L
    var slowestPress = 0L; private set
    private var pressedAt = 0L

    fun pressed(nowMs: Long) { if (pressedAt == 0L) pressedAt = nowMs }

    /** Another screen came between: what's half counted doesn't count. */
    fun pause() { last = 0; pressedAt = 0 }

    /** Call as each frame is drawn; [moving]: more are coming, so the gap to the next one counts. */
    fun drawn(nowMs: Long, moving: Boolean) {
        if (pressedAt > 0) {
            val took = nowMs - pressedAt
            pressedAt = 0; presses++; pressTotal += took
            if (took > slowestPress) slowestPress = took
        }
        if (last > 0) {
            val gap = nowMs - last
            frames++
            if (gap > 25) late++
            if (gap > 60) bad++
            if (gap > worst) worst = gap
        }
        last = if (moving) nowMs else 0
    }

    val averagePress get() = if (presses == 0) 0 else pressTotal / presses
    val evenPercent get() = if (frames == 0) 0 else (frames - late) * 100 / frames
    fun clear() { frames = 0; late = 0; bad = 0; worst = 0; last = 0; presses = 0; pressTotal = 0; slowestPress = 0; pressedAt = 0 }
}
