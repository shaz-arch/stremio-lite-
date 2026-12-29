package app.stremiolite

import android.graphics.Bitmap

/**
 * One line on a screen.
 *  - [opens] builds the next screen only when the line is chosen, so nothing
 *    is held in memory until it's needed.
 *  - [action] runs something instead (for example, play a stream).
 *  - A line with neither is information only; OK does nothing.
 *  - [detail] can change after the screen is shown (e.g. a connection result).
 */
class Row(
    var label: String,
    var detail: String = "",
    val opens: (() -> Screen)? = null,
    var action: (() -> Unit)? = null,
    /** What the Play/Pause button does on this line (start or resume watching straight away). */
    val play: (() -> Unit)? = null,
) {
    /** What the line is for, where another screen needs to find it ("next", "favourite", "follow"…). */
    var kind: String = ""

    /** The stream this line is about, for the light screens to lay out. */
    var stream: Stream? = null

    /** Its choices, where a light screen can show them in a panel at the side. */
    var choices: (() -> List<Board.Choice>)? = null

    /** The film or show this line stands for, so the poster look can show it as its poster. */
    var about: About? = null
}

/** [strip]: its words matter as much as its poster (the log, the calendar). [part]: how much of it is watched, 0 to 1. */
class About(val id: String, val type: String, val name: String, val strip: Boolean = false, val part: Float = 0f, val poster: String = "")

fun Row.about(id: String, type: String, name: String, strip: Boolean = false, part: Float = 0f, poster: String = ""): Row =
    also { it.about = About(id.substringBefore(':'), type, name, strip, part, poster) }

/** One text screen: a title and a vertical list of rows. */
class Screen(
    val title: String,
    var rows: List<Row>,
    var tag: String = "",
) {
    /** Where the cursor was, so Back returns to the same line. */
    var position: Int = 0

    /** Set on lists worth coming back to: the cursor returns to the same line next time it opens. */
    var key: String? = null

    /** Set to move the cursor on the next redraw (e.g. to the first stream once results arrive). */
    var moveTo: Int? = null

    /** Optional picture shown beside the list (only the sign-in QR code uses it). */
    var image: Bitmap? = null

    /** Called each time the screen comes to the front, and when it leaves the front. */
    var onShow: (() -> Unit)? = null

    /** Called when your history changed on another device and this screen is in front (resume points, watched marks). */
    var onSynced: (() -> Unit)? = null

    /** Called when the cursor moves to a line (lists use it to load the next page). */
    var onSelect: ((Int) -> Unit)? = null
    var onHide: (() -> Unit)? = null

    /** Games: takes the arrows, OK and Play/Pause ("up", "down", "left", "right", "ok", "play") instead of the list. */
    var onKey: ((String) -> Unit)? = null

    /** Drawn instead of the list, and given the remote (the light poster screens). */
    var board: Board? = null

    /** Still looking for something (the light screens show it). */
    var busy: Boolean = false

    /** Counting down to something ([from], for [ms]): OK does it [now]; any other key but Back [stop]s it. */
    class Count(val from: Long, val ms: Long, val now: () -> Unit, val stop: () -> Unit) {
        val left get() = (from + ms - System.currentTimeMillis()).coerceAtLeast(0)
        val part get() = 1f - left.toFloat() / ms
        val number get() = ((left + 999) / 1000).coerceAtLeast(1).toInt()
    }
    var count: Count? = null
}


/** An "are you sure?" screen: the cursor starts on "No", so a stray OK changes nothing. */
fun confirmScreen(app: MainActivity, title: String, question: String, yes: String, onYes: () -> Unit) = Screen(
    title,
    // One sentence per line, so nothing is cut off on a TV.
    question.split(Regex("(?<=[.;]) ")).map { Row(it) } + listOf(
        Row("────────────────────"),
        Row("No, keep everything", action = { app.back() }),
        Row(yes, action = onYes),
    ),
).also { it.position = it.rows.size - 2 }

/** What ▶ does on a line, for the hint at the bottom: "basket" for titles, "play" otherwise. */
object PlayKind {
    private val baskets = java.util.Collections.newSetFromMap(java.util.WeakHashMap<Any, Boolean>())
    /** Marks a ▶ action as putting the title in (or out of) the basket. */
    fun basket(f: () -> Unit): () -> Unit = f.also { synchronized(baskets) { baskets += it } }
    fun of(row: Row?): String? = row?.play?.let { p -> if (synchronized(baskets) { p in baskets }) "basket" else "play" }
}
