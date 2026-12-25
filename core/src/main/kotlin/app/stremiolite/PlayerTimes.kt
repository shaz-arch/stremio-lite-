package app.stremiolite

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * The player's times, as Modern's own player shows them: which there are, which are switched off, and which
 * stay on screen, dimmed, when the controls fade. Each is the time and a sign after it, never a word; the
 * signs are single private characters ([SIGNS]) that each player draws its own way.
 */
object PlayerTimes {
    const val AT = "at"; const val LENGTH = "length"; const val FROM = "from"; const val SITTING = "sitting"; const val LEFT = "left"
    const val REMIND = "remind"; const val REMIND_AT = "remindAt"; const val NOW = "now"; const val HALF = "half"; const val END = "end"

    /** A circle filling as it plays; a half circle; a full one; an alarm clock; a clock turned back; a triangle after a bar; two bars. */
    const val SIGN_PIE = '\uE001'; const val SIGN_HALF = '\uE002'; const val SIGN_FULL = '\uE003'
    const val SIGN_ALARM = '\uE004'; const val SIGN_SITTING = '\uE005'; const val SIGN_FROM = '\uE006'; const val SIGN_PAUSED = '\uE007'
    val SIGNS = SIGN_PIE..SIGN_PAUSED

    /** Each one's name in the panel, in its order. */
    val ALL = listOf(AT to "Playing time", LENGTH to "Length", FROM to "Resumed from", SITTING to "Watched this sitting", LEFT to "Time left",
        REMIND to "Reminder count", REMIND_AT to "Reminder clock time", NOW to "Time now", HALF to "Half way time", END to "End time")

    /** The play bar, in what's kept: thin and dimmed beneath the times. */
    const val BAR = "bar"

    /** "Times kept on screen": off, time left, with the end time, everything. */
    val SETS = listOf("off", "time left", "end and time left", "all")
    fun keptFor(set: Int): Set<String> = when (set) {
        0 -> emptySet()
        1 -> setOf(LEFT)
        2 -> setOf(LEFT, END, REMIND_AT)
        else -> setOf(LEFT, SITTING, REMIND, END, NOW, HALF, REMIND_AT)
    }
    /** Which of [SETS] [kept] is, or -1 for a choice of your own. */
    fun setOf(kept: Set<String>): Int = SETS.indices.firstOrNull { keptFor(it) == kept - BAR } ?: -1

    val DIMS = listOf(20, 30, 40, 50, 60, 70, 80, 90, 100)
    val REMINDERS = listOf(0, 10, 15, 20, 30, 45, 60, 90)

    /** Where the film is (ms). [from]: where it was resumed (-1: from the start); [watched]: played this sitting; [remindEnd]: in [watched]'s time (-1: none). */
    class Film(val at: Long, val length: Long, val from: Long, val watched: Long, val remindEnd: Long, val speed: Float, val now: Long)

    /** Each time with its sign; one that doesn't apply just now isn't there. [brief]: hours and minutes only, as they stand when dimmed (where it was resumed from keeps its seconds), as in Modern. */
    fun words(f: Film, brief: Boolean): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        fun span(ms: Long): String {
            val s = ms.coerceAtLeast(0) / 1000
            return if (!brief) PlayOutcome.clock(s * 1000) else if (s >= 3600) "${s / 3600}:${(s / 60 % 60).toString().padStart(2, '0')}" else "${s / 60}"
        }
        fun day(ms: Long) = SimpleDateFormat("HH:mm", Locale.UK).format(Date(ms))
        val known = f.length > 0
        out[AT] = span(f.at)
        if (known) out[LENGTH] = span(f.length)
        if (f.from >= 0) { out[FROM] = PlayOutcome.clock(f.from / 1000 * 1000) + " $SIGN_FROM"; out[SITTING] = span(f.watched) + " $SIGN_SITTING" }
        if (known) out[LEFT] = "-" + span(f.length - f.at) + " $SIGN_PIE"
        if (f.remindEnd >= 0) { out[REMIND] = span(f.remindEnd - f.watched) + " $SIGN_ALARM"; out[REMIND_AT] = day(f.now + ((f.remindEnd - f.watched).coerceAtLeast(0) / f.speed).toLong()) + " $SIGN_ALARM" }
        out[NOW] = day(f.now) + " $SIGN_PIE"
        if (known && f.at < f.length / 2) out[HALF] = day(f.now + ((f.length / 2 - f.at) / f.speed).toLong()) + " $SIGN_HALF"
        if (known) out[END] = day(f.now + ((f.length - f.at).coerceAtLeast(0) / f.speed).toLong()) + " $SIGN_FULL"
        return out
    }

    /** One line of [keys] that are to be seen: not switched off and, while the controls are away, among the [kept]. */
    fun line(words: Map<String, String>, keys: List<String>, hidden: Set<String>, kept: Set<String>?, between: String = "   "): String =
        keys.filter { it !in hidden && (kept == null || it in kept) }.mapNotNull { words[it] }.joinToString(between)
}

/**
 * Which subtitles a film starts with. The player's own choice goes by the file's flags, and a track marked
 * "default" can be one that only covers signs or the odd foreign line, so nothing seems to be on.
 */
object SubtitlePick {
    /** One track. [file]: the add-on a subtitle file came from (null: inside the video). [mine]: in your language. */
    class Track(val label: String, val mine: Boolean, val file: String? = null, val forced: Boolean = false, val picture: Boolean = false)

    private val partial = Regex("""(?i)\b(forced|signs?|songs?|foreign|commentary)\b""")
    /** A full set of subtitles, not just the signs or the odd foreign line. */
    fun whole(t: Track) = !t.forced && !partial.containsMatchIn(t.label)

    /** What to remember when you pick a track yourself: used for the show's other episodes. */
    fun remember(t: Track?): String = when { t == null -> "off"; t.file != null -> "file:" + t.file; else -> "own" }

    /**
     * The track to start with, or -1 to leave it to the player. [last]: what you picked for this title before.
     * Otherwise a subtitle file found for you comes first, then a full set inside the video in your language.
     */
    fun choose(tracks: List<Track>, last: String? = null): Int {
        val files = tracks.indices.filter { tracks[it].file != null }
        val own = tracks.indices.filter { tracks[it].file == null && tracks[it].mine }.sortedWith(compareBy({ if (whole(tracks[it])) 0 else 1 }, { if (tracks[it].picture) 1 else 0 }))
        if (last == "own") own.firstOrNull()?.let { return it }
        if (last != null && last.startsWith("file:")) files.firstOrNull { "file:" + tracks[it].file == last }?.let { return it }
        return files.firstOrNull() ?: own.firstOrNull { whole(tracks[it]) } ?: -1
    }
}
