package app.stremiolite

import org.json.JSONObject

/**
 * Likes: a film or show you liked ([UP]) or that's not for you ([DOWN]). They steer For you: liked
 * titles count towards Top picks however long ago you watched them, and "Not for me" titles are
 * never suggested or followed. Kept on the Stremio account as one hidden record (the same shape as
 * [NextWatch], the verdict where Next watch keeps the year), so every device shares them.
 */
object Likes {
    const val ID = "stremiolite:likes"
    const val UP = "up"
    const val DOWN = "down"
    private const val KEEP = 500

    class Entry(val id: String, val type: String, val name: String, val verdict: String)

    fun parse(raw: String?): List<Entry> = NextWatch.parse(raw)
        .map { Entry(it.id, it.type, it.name, it.year) }.filter { it.verdict == UP || it.verdict == DOWN }

    /** The record with [id] set to [verdict] (null: taken off), newest last, the oldest dropped past a few hundred. */
    fun set(base: String?, id: String, type: String, name: String, verdict: String?): JSONObject {
        val list = parse(base).filter { it.id != id } + (if (verdict != null) listOf(Entry(id, type, name, verdict)) else emptyList())
        return NextWatch.record(base, list.takeLast(KEEP).map { NextWatch.Entry(it.id, it.type, it.name, it.verdict) }, ID)
    }
}
