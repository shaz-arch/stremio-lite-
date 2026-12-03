package app.stremiolite

/**
 * Your own lists ("Morning shows", "Evening films"): Basket folders you make and fill yourself.
 * A list can have hours, and while they're on it goes to the top of the Basket. Kept on the
 * account in the same record shape as [NextWatch], so every device has the same lists:
 * the lists themselves in [ID] (name, and hours as "6-11" in the year field), and each
 * list's titles in its own record ([titlesId]).
 */
object MyLists {
    const val ID = "stremiolite:mylists"
    private const val TITLES = "stremiolite:mylist:"

    /** [from] and [to] are hours of the day (0-23; [to] is the hour it ends); -1 for no hours. */
    class UserList(val id: String, val name: String, val from: Int = -1, val to: Int = -1) {
        val timed get() = from in 0..23 && to in 0..24 && from != to
        val titlesId get() = TITLES + id

        /** Whether [hour] is inside the list's hours (they can run past midnight, e.g. 22-2). */
        fun on(hour: Int): Boolean = timed && if (from < to) hour in from until to else hour >= from || hour < to

        /** "6am–11am", or "". */
        val hours: String get() = if (!timed) "" else clock(from) + "–" + clock(to)

        fun entry() = NextWatch.Entry(id, "list", name, if (timed) "$from-$to" else "")
    }

    fun clock(h: Int): String = when (val x = ((h % 24) + 24) % 24) {
        0 -> "midnight"; 12 -> "noon"; in 1..11 -> "${x}am"; else -> "${x - 12}pm"
    }

    fun parse(raw: String?): List<UserList> = NextWatch.parse(raw).map { e ->
        val h = e.year.split('-').mapNotNull { it.trim().toIntOrNull() }
        UserList(e.id, e.name, h.getOrElse(0) { -1 }, h.getOrElse(1) { -1 })
    }

    private fun record(raw: String?, lists: List<UserList>) = NextWatch.record(raw, lists.map { it.entry() }, ID)

    /** The record with a new list called [name] at the end (its id from the time, so devices never clash). */
    fun made(raw: String?, name: String, now: Long = System.currentTimeMillis()) =
        record(raw, parse(raw) + UserList(java.lang.Long.toString(now, 36), name.trim().ifEmpty { "My list" }))

    /** The record with [l] in place of the list with the same id. */
    fun changed(raw: String?, l: UserList) = record(raw, parse(raw).map { if (it.id == l.id) l else it })

    fun deleted(raw: String?, id: String) = record(raw, parse(raw).filter { it.id != id })

    /** Moved one place up ([by] -1) or down (+1). */
    fun moved(raw: String?, id: String, by: Int): org.json.JSONObject {
        val all = parse(raw).toMutableList()
        val i = all.indexOfFirst { it.id == id }
        val j = i + by
        if (i >= 0 && j in all.indices) { val t = all[i]; all[i] = all[j]; all[j] = t }
        return record(raw, all)
    }

    fun titles(raw: String?) = NextWatch.parse(raw)
    fun withTitle(raw: String?, list: UserList, e: NextWatch.Entry) = NextWatch.record(raw, NextWatch.added(titles(raw), e), list.titlesId)
    fun withoutTitle(raw: String?, list: UserList, id: String) = NextWatch.record(raw, NextWatch.removed(titles(raw), id), list.titlesId)
    fun emptied(raw: String?, list: UserList) = NextWatch.record(raw, emptyList(), list.titlesId)
}
