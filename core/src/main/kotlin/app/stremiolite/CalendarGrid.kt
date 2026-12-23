package app.stremiolite

import java.util.Calendar
import java.util.Locale

/**
 * Five weeks from this Monday, as squares the remote moves between: only days with something on them
 * can be landed on. Plain sums, no Android.
 */
class CalendarGrid(now: Long = System.currentTimeMillis()) {
    /** 35 days, "yyyy-MM-dd", and each one's number. */
    val days: List<String>
    val numbers: List<Int>
    val today: String

    init {
        val c = Calendar.getInstance(Locale.UK).apply { timeInMillis = now; set(Calendar.HOUR_OF_DAY, 12) }
        fun key() = "%04d-%02d-%02d".format(Locale.ROOT, c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH))
        today = key()
        c.add(Calendar.DAY_OF_MONTH, -((c.get(Calendar.DAY_OF_WEEK) + 5) % 7))
        val d = ArrayList<String>(); val n = ArrayList<Int>()
        repeat(35) { d += key(); n += c.get(Calendar.DAY_OF_MONTH); c.add(Calendar.DAY_OF_MONTH, 1) }
        days = d; numbers = n
    }

    /** Which squares have something on. */
    var busy: Set<Int> = emptySet(); private set
    /** The square you're on, or -1 when there's nothing to land on. */
    var at = -1; private set

    fun fill(dated: Collection<String>) {
        val on = dated.toHashSet()
        busy = days.indices.filter { days[it] in on }.toSortedSet()
        if (at !in busy) at = busy.firstOrNull { days[it] >= today } ?: busy.lastOrNull() ?: -1
    }

    private fun nearest(week: Int, column: Int) = busy.filter { it / 7 == week }.minByOrNull { Math.abs(it % 7 - column) }

    /** Left or right within the week; false at its end. */
    fun along(by: Int): Boolean {
        val to = busy.filter { it / 7 == at / 7 && (it - at) * by > 0 }.minByOrNull { Math.abs(it - at) } ?: return false
        at = to
        return true
    }

    /** To the next week up or down with something on; false when there's none (leave the calendar). */
    fun week(by: Int): Boolean {
        if (at < 0) return false
        var w = at / 7 + by
        while (w in 0..4) { nearest(w, at % 7)?.let { at = it; return true }; w += by }
        return false
    }

    /** Coming in from above ([by] 1) or below (-1): the first or last week with something on. */
    fun enter(by: Int) {
        if (busy.isEmpty()) return
        at = if (by > 0) busy.firstOrNull { days[it] >= today } ?: busy.first() else busy.filter { it / 7 == busy.last() / 7 }.first()
    }
}
