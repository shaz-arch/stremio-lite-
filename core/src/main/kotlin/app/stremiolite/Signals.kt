package app.stremiolite

/**
 * What you do, as quiet evidence for your taste (no questions): finishing a film or episodes, watching
 * several episodes in a day, coming back to something you'd already watched, starting something and
 * leaving it, and opening a title again and again without playing it. Kept on the device (the newest
 * 600 titles). Each counts for a little in [TasteScore]; an answer you give counts for more.
 */
object Signals {
    private const val STORE = "signals"
    private const val KEEP = 600
    private const val DAY = 86_400_000L

    class Title(
        val id: String, val type: String, val name: String,
        val plays: Int, val finished: Int, val rewatch: Int, val opens: Int,
        val day: Long, val dayCount: Int, val binge: Int, val lastPlay: Long, val furthest: Int,
        /** Left early but "not tonight" (so it doesn't count against); chosen in this-or-that; passed over there. */
        val excused: Int = 0, val chosen: Int = 0, val passed: Int = 0,
        /** When it went in your Basket (0: not there), and how often it came out again unplayed after a fortnight. */
        val basketAt: Long = 0, val dropped: Int = 0,
    ) {
        fun line() = listOf(type, name.replace('|', '/'), plays, finished, rewatch, opens, day, dayCount, binge, lastPlay, furthest, excused, chosen, passed, basketAt, dropped).joinToString("|")
        fun copy(excused: Int = this.excused, chosen: Int = this.chosen, passed: Int = this.passed, basketAt: Long = this.basketAt, dropped: Int = this.dropped) =
            Title(id, type, name, plays, finished, rewatch, opens, day, dayCount, binge, lastPlay, furthest, excused, chosen, passed, basketAt, dropped)
    }

    private fun parse(id: String, raw: String?): Title? {
        val p = raw?.split('|') ?: return null
        if (p.size < 11) return null
        fun i(n: Int) = p[n].toIntOrNull() ?: 0
        fun l(n: Int) = p[n].toLongOrNull() ?: 0L
        fun o(n: Int) = p.getOrNull(n)?.toIntOrNull() ?: 0
        return Title(id, p[0], p[1], i(2), i(3), i(4), i(5), l(6), i(7), i(8), l(9), i(10), o(11), o(12), o(13),
            p.getOrNull(14)?.toLongOrNull() ?: 0L, o(15))
    }

    fun of(id: String): Title? = parse(id, Platform.storage.get(STORE, id))

    fun all(): List<Title> = Platform.storage.keys(STORE).mapNotNull { of(it) }

    private fun save(t: Title) {
        val changes = LinkedHashMap<String, String?>()
        changes[t.id] = t.line()
        val keys = Platform.storage.keys(STORE)
        if (keys.size >= KEEP) keys.take(keys.size - KEEP + 1).forEach { if (it != t.id) changes[it] = null }
        Platform.storage.edit(STORE, changes)
    }

    /**
     * A play ended: [pos] of [dur] (ms), [done] if it reached the end; [again] if you'd already watched it
     * (a film) before this play.
     */
    fun played(id: String, type: String, name: String, pos: Long, dur: Long, done: Boolean, again: Boolean, now: Long = System.currentTimeMillis()) {
        if (pos < 60_000 && !done) return
        val t = of(id)
        val today = now / DAY
        val pct = if (dur > 0) (pos * 100 / dur).toInt().coerceIn(0, 100) else 0
        val dayCount = if (t != null && t.day == today) t.dayCount + (if (done) 1 else 0) else (if (done) 1 else 0)
        save(Title(id, type, name, (t?.plays ?: 0) + 1, (t?.finished ?: 0) + (if (done) 1 else 0), (t?.rewatch ?: 0) + (if (again && done) 1 else 0),
            0, today, dayCount, maxOf(t?.binge ?: 0, dayCount), now, maxOf(t?.furthest ?: 0, if (done) 100 else pct), t?.excused ?: 0, t?.chosen ?: 0, t?.passed ?: 0,
            t?.basketAt ?: 0, t?.dropped ?: 0))
    }

    /** A title page opened (plays reset the count). */
    fun opened(id: String, type: String, name: String) {
        if (!id.startsWith("tt")) return
        val t = of(id)
        save(Title(id, type, name, t?.plays ?: 0, t?.finished ?: 0, t?.rewatch ?: 0, (t?.opens ?: 0) + 1,
            t?.day ?: 0, t?.dayCount ?: 0, t?.binge ?: 0, t?.lastPlay ?: 0, t?.furthest ?: 0, t?.excused ?: 0, t?.chosen ?: 0, t?.passed ?: 0,
            t?.basketAt ?: 0, t?.dropped ?: 0))
    }

    private fun blank(id: String, type: String, name: String) = Title(id, type, name, 0, 0, 0, 0, 0, 0, 0, 0, 0)

    /**
     * In or out of your Basket (what you're committing to). Out unplayed after a fortnight or more counts
     * a little against it; out after playing, or soon, doesn't.
     */
    fun basket(id: String, type: String, name: String, inIt: Boolean, now: Long = System.currentTimeMillis()) {
        Events.add(if (inIt) "basket+" else "basket-", id, now)
        val t = of(id) ?: blank(id, type, name)
        save(if (inIt) t.copy(basketAt = now)
            else t.copy(basketAt = 0, dropped = t.dropped + (if (t.basketAt > 0 && t.plays == 0 && now - t.basketAt > 14 * DAY) 1 else 0)))
    }

    /** Left early, "not tonight": the leaving doesn't count against it. */
    fun excuse(id: String, type: String, name: String) { save((of(id) ?: blank(id, type, name)).copy(excused = 1)) }

    /** This or that: [chosen] picked over [passed]. */
    fun chose(chosen: Triple<String, String, String>, passed: Triple<String, String, String>) {
        val c = of(chosen.first) ?: blank(chosen.first, chosen.second, chosen.third)
        save(c.copy(chosen = c.chosen + 1))
        val p = of(passed.first) ?: blank(passed.first, passed.second, passed.third)
        save(p.copy(passed = p.passed + 1))
    }

    /**
     * How much a title says about your taste, from what you did: + finished (more for several), + three
     * or more episodes in a day, + watched again; − started and left early for two weeks, − opened three
     * times or more and never played. 0: nothing to go on.
     */
    fun weight(t: Title, now: Long = System.currentTimeMillis()): Double {
        var w = 0.0
        if (t.finished > 0) w += 0.6 + 0.2 * (t.finished - 1).coerceAtMost(3)
        if (t.binge >= 3) w += 0.6
        if (t.rewatch > 0) w += 1.0
        if (t.plays > 0 && t.finished == 0 && t.furthest < 30 && t.excused == 0 && now - t.lastPlay > 14 * DAY) w -= 0.8
        if (t.plays == 0 && t.opens >= 3) w -= 0.4
        if (t.chosen > 0) w += 0.4 * t.chosen.coerceAtMost(2)
        if (t.passed >= 2 && t.chosen == 0) w -= 0.2
        if (t.basketAt > 0) w += 0.8          // in your Basket now: you're committing to it
        if (t.dropped > 0 && t.plays == 0) w -= 0.3
        return w
    }

    /** Every title's weight (not the ones with none). */
    fun weights(now: Long = System.currentTimeMillis()): Map<String, Double> =
        all().associate { it.id to weight(it, now) }.filterValues { it != 0.0 }
}
