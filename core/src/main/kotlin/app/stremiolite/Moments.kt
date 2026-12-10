package app.stremiolite

import org.json.JSONObject

/**
 * Moments: spots you saved in a film or episode (hold OK on the stick, a long press on a phone), to
 * jump back to from the player's panel. Kept on the Stremio account as one hidden record (the same
 * shape as [NextWatch]), so every device has them: each entry's id is "<video>@<ms>", its name the
 * title as the player showed it, its year the day it was saved.
 */
object Moments {
    const val ID = "stremiolite:moments"
    private const val KEEP = 400

    class Moment(val video: String, val at: Long, val name: String, val day: String)

    fun parse(raw: String?): List<Moment> = NextWatch.parse(raw).mapNotNull { e ->
        val i = e.id.lastIndexOf('@')
        val at = if (i > 0) e.id.substring(i + 1).toLongOrNull() else null
        if (at == null) null else Moment(e.id.substring(0, i), at, e.name, e.year)
    }

    /** [video]'s moments, in the order they come in it. */
    fun of(raw: String?, video: String): List<Moment> = parse(raw).filter { it.video == video }.sortedBy { it.at }

    private fun record(base: String?, list: List<Moment>): JSONObject =
        NextWatch.record(base, list.takeLast(KEEP).map { NextWatch.Entry(it.video + "@" + it.at, "", it.name, it.day) }, ID)

    /** With a moment added (one within 5 s of another in the same video replaces it). */
    fun add(base: String?, m: Moment): JSONObject =
        record(base, parse(base).filter { !(it.video == m.video && Math.abs(it.at - m.at) < 5_000) } + m)

    fun clear(base: String?, video: String): JSONObject = record(base, parse(base).filter { it.video != video })
}
