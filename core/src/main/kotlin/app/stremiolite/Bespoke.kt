package app.stremiolite

import kotlin.math.exp

/**
 * Stremonino Bespoke: lists made for you from what you've told the surveys (what you like and why),
 * each title with a chance you'll enjoy it.
 *
 *  - Your essentials: what you already know you love and come back to, and what sits closest to it.
 *  - Something for you: titles you haven't seen that are like your favourites and suit your taste.
 *  - Something new: what's just out or talked about, kept to what suits you.
 *
 * The chance: the title's points from [TasteScore] plus what's known about it directly (you liked it,
 * it's like several of yours), through a curve to 1–99%, pulled towards 50% while few answers stand
 * behind it. It also checks itself: each survey of a title it offered is kept with the chance it gave,
 * and if what you thought runs above or below what it said, every chance shifts to match.
 */
object Bespoke {
    const val ID = "stremiolite:bespoke"
    const val ESSENTIALS = "essentials"
    const val FOR_YOU = "for-you"
    const val NEW = "new"

    fun name(list: String) = when (list) { ESSENTIALS -> "Your essentials"; FOR_YOU -> "Something for you"; else -> "Your Top 10" }
    fun line(list: String) = when (list) {
        ESSENTIALS -> "What you love and come back to"
        FOR_YOU -> "Like your favourites, picked by your taste"
        else -> "New and coming, ranked for you · changes every week"
    }

    class Item(val id: String, val type: String, val name: String, val year: String, val list: String, val chance: Int, val sure: Boolean, val why: String?,
               /** What it's based on: "you kept it in On repeat", "like Frasier", "trending". */
               val because: String? = null,
               /** In Your Top 10: its place ("1"), how it moved since last week ("▲3", "▼2", "new", "="), and why it's new. */
               val rank: Int = 0, val moved: String = "", val note: String = "") {
        /** "84% · dry humour" (or "learning · …" while it's unsure); in Your Top 10, "1 ▲3 · 84% · in cinemas". */
        fun caption(): String =
            if (rank > 0) "$rank" + (if (moved.isNotEmpty()) " $moved" else "") + " · " + (if (sure) "$chance% · " else "") + note
            else (if (sure) "$chance%" else "learning") + (why?.let { " · $it" } ?: "")
    }

    /**
     * The chance (1–99) from a title's [score] (TasteScore points plus [prior]: direct evidence), with
     * [backing] answers behind it, shifted by [bias] (from [bias]).
     */
    fun chance(score: Double, prior: Double, backing: Int, bias: Double): Int {
        val raw = 1.0 / (1.0 + exp(-(0.45 * (score + prior) + bias)))
        val sure = backing / (backing + 4.0)
        return ((0.5 + (raw - 0.5) * sure) * 100).toInt().coerceIn(1, 99)
    }

    /** Whether there's enough behind a chance to show it as a number. */
    fun sure(backing: Int) = backing >= 4

    // ---- checking itself ------------------------------------------------------------------------

    class Outcome(val id: String, val said: Int, val verdict: String)

    fun outcomes(raw: String?): List<Outcome> =
        NextWatch.parse(raw).mapNotNull { e -> e.year.toIntOrNull()?.let { Outcome(e.id, it, e.show) } }

    /** [raw] with how [id] turned out ([said]: the chance it was offered with); the newest 40 kept. */
    fun noted(raw: String?, id: String, type: String, name: String, said: Int, verdict: String): org.json.JSONObject {
        val list = NextWatch.added(NextWatch.parse(raw), NextWatch.Entry(id, type, name, said.toString(), verdict))
        return NextWatch.record(raw, list.takeLast(40), ID)
    }

    /**
     * How far off its chances have been: positive when you enjoy what it offers more than it said
     * (so chances go up), negative when less. Nothing until five surveys of offered titles.
     */
    fun bias(raw: String?): Double {
        val o = outcomes(raw)
        if (o.size < 5) return 0.0
        val actual = o.map { when (it.verdict) { Taste.UP -> 1.0; Taste.DOWN -> 0.0; else -> 0.5 } }.average()
        val said = o.map { it.said / 100.0 }.average()
        return ((actual - said) * 4).coerceIn(-1.5, 1.5)
    }

    /** How right it's been: e.g. "right about 7 of 9" (liked what it rated 60%+, or not what it rated under 40%). */
    fun accuracy(raw: String?): String? {
        val o = outcomes(raw).filter { it.said >= 60 || it.said < 40 }
        if (o.isEmpty()) return null
        val right = o.count { (it.said >= 60 && it.verdict == Taste.UP) || (it.said < 40 && it.verdict == Taste.DOWN) }
        return "right about $right of ${o.size}"
    }
}
