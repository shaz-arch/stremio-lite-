package app.stremiolite

/**
 * Your rankings: your own score out of 10 (in halves) for what you've watched, kept on the account (in
 * [NextWatch]'s shape: the score where the year goes, and "y=1972;o=3" for the title's year and, among
 * equal scores, its place). Highest first; equal scores in the order you put them (better / about the
 * same / worse). The scores say how much you liked something: 8 and up loved, 6 to 7.5 into, under 6
 * not for you.
 */
object Rankings {
    const val ID = "stremiolite:ranks"

    class Rank(val id: String, val type: String, val name: String, val score: Double, val year: String, val order: Int) {
        val shown get() = if (score % 1.0 == 0.0) score.toInt().toString() else score.toString()
    }

    private fun parts(show: String) = show.split(';').mapNotNull { p -> p.indexOf('=').takeIf { it > 0 }?.let { p.substring(0, it) to p.substring(it + 1) } }.toMap()

    fun parse(raw: String?): List<Rank> = NextWatch.parse(raw).mapNotNull { e ->
        val s = e.year.toDoubleOrNull() ?: return@mapNotNull null
        val p = parts(e.show)
        Rank(e.id, e.type, e.name, s, p["y"].orEmpty(), p["o"]?.toIntOrNull() ?: 0)
    }.sortedWith(compareByDescending<Rank> { it.score }.thenBy { it.order })

    fun of(raw: String?, id: String) = parse(raw).firstOrNull { it.id == id }

    /** Halves only, 0.5 to 10. */
    fun clamp(score: Double) = (Math.round(score * 2) / 2.0).coerceIn(0.5, 10.0)

    /** The record with [id] scored [score] (and placed [order] among equal scores). */
    fun set(raw: String?, id: String, type: String, name: String, score: Double, year: String = "", order: Int? = null): org.json.JSONObject {
        val list = parse(raw)
        val was = list.firstOrNull { it.id == id }
        val o = order ?: was?.order ?: ((list.filter { it.score == clamp(score) }.maxOfOrNull { it.order } ?: 0) + 1)
        val y = year.ifEmpty { was?.year.orEmpty() }
        val e = NextWatch.Entry(id, type, name, clamp(score).toString(), "y=$y;o=$o")
        return NextWatch.record(raw, NextWatch.removed(NextWatch.parse(raw), id) + e, ID)
    }

    fun remove(raw: String?, id: String): org.json.JSONObject = NextWatch.record(raw, NextWatch.removed(NextWatch.parse(raw), id), ID)

    /** Placed just above (better) or just below (worse) [than]: same score, the order around it; the others move along. */
    fun place(raw: String?, id: String, type: String, name: String, score: Double, year: String, than: Rank, better: Boolean): org.json.JSONObject {
        val s = clamp(score)
        // Renumber everyone at that score, leaving room for this one beside [than].
        val same = parse(raw).filter { it.score == s && it.id != id }
        val ordered = ArrayList<String>()
        same.forEach { r -> if (r.id == than.id && better) ordered += id; ordered += r.id; if (r.id == than.id && !better) ordered += id }
        if (id !in ordered) ordered += id
        var rec: org.json.JSONObject? = null
        var cur = raw
        ordered.forEachIndexed { i, rid ->
            val r = if (rid == id) null else same.first { it.id == rid }
            rec = set(cur, rid, r?.type ?: type, r?.name ?: name, s, r?.year ?: year, i + 1)
            cur = rec.toString()
        }
        return rec ?: set(raw, id, type, name, s, year)
    }

    /** What a score says: loved (8 and up), into (6 to 7.5), not (under 6). */
    fun level(score: Double) = when { score >= 8.0 -> "loved"; score >= 6.0 -> "into"; else -> "not" }
}
