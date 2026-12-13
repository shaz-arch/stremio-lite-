package app.stremiolite

import kotlin.math.abs

/**
 * Our own guess at the score you'd give a title, out of 10 (Gemini only suggests titles and says what
 * connects them; this is ours, and measured). From your rankings: how close the title is to each title
 * you've scored (the descriptive words they share, the people in both, and whether it was suggested as
 * connected to it), the close ones counting far more; the guess is their scores, weighted by closeness,
 * pulled a little towards your usual score. Then corrected by how far off the past guesses were, once
 * you've ranked a few titles it had guessed.
 */
object Predict {
    private const val STORE = "predicted"

    /** One of your ranked titles, as the guess sees it. */
    class Known(val id: String, val score: Double, val tags: Set<String>, val people: Set<String>, val linked: Set<String>)

    class Guess(val score: Double, val sure: Boolean) {
        val shown get() = "~" + (if (score % 1.0 == 0.0) score.toInt().toString() else score.toString())
    }

    private fun close(tc: Set<String>, pc: Set<String>, k: Known, id: String): Double {
        val shared = tc.count { t -> k.tags.any { it == t || (t.length >= 5 && (it.contains(t) || t.contains(it))) } }
        val tag = if (tc.isEmpty() || k.tags.isEmpty()) 0.0 else (shared.toDouble() / maxOf(4, minOf(tc.size, k.tags.size))).coerceAtMost(1.0)
        val people = (pc.count { it in k.people } * 0.35).coerceAtMost(0.7)
        val link = if (id in k.linked) 0.4 else 0.0
        return (tag * 0.7 + people + link).coerceAtMost(1.0)
    }

    /** The guess for [id] (its [tags] and [people]) from [known], or null with nothing close enough. */
    fun guess(id: String, tags: List<String>, people: List<String>, known: List<Known>, bias: Double): Guess? {
        if (known.isEmpty()) return null
        val tc = tags.map { it.lowercase().trim() }.filter { it.isNotEmpty() }.toSet()
        val pc = people.filter { it != "-" }.toSet()
        var sum = 0.0; var weight = 0.0
        known.forEach { k -> if (k.id != id) { val c = close(tc, pc, k, id); val w = c * c; sum += w * k.score; weight += w } }
        if (weight < 0.12) return null
        val mean = known.map { it.score }.average()
        val raw = (sum + 0.3 * mean) / (weight + 0.3) + bias
        return Guess((Math.round(raw.coerceIn(1.0, 10.0) * 2) / 2.0), weight >= 0.5)
    }

    // ---- checking itself --------------------------------------------------------------------------

    /** Keeps the latest guess for [id], so ranking it later shows how far off it was. */
    fun noted(id: String, g: Guess) {
        val was = Platform.storage.get(STORE, id)
        val v = g.score.toString()
        if (was?.substringBefore('|') != v) Platform.storage.edit(STORE, mapOf(id to v + "|" + System.currentTimeMillis()))
    }

    /** You ranked [id] [actual]: if it had been guessed, the miss is kept (the newest 30). */
    fun ranked(id: String, actual: Double) {
        val g = Platform.storage.get(STORE, id)?.substringBefore('|')?.toDoubleOrNull() ?: return
        val raw = Platform.storage.get(STORE, "~misses").orEmpty()
        val list = (raw.split(',').filter { it.isNotEmpty() } + "%.1f:%.1f".format(java.util.Locale.UK, g, actual)).takeLast(30)
        Platform.storage.edit(STORE, mapOf("~misses" to list.joinToString(","), id to null))
        DebugLog.add("Predict: guessed $g, you gave $actual")
    }

    private fun misses(): List<Pair<Double, Double>> = Platform.storage.get(STORE, "~misses").orEmpty().split(',').mapNotNull { p ->
        val a = p.split(':'); if (a.size != 2) null else a[0].toDoubleOrNull()?.let { g -> a[1].toDoubleOrNull()?.let { g to it } }
    }

    /** How far off past guesses ran (what you gave minus what it guessed), from three; half of it applied. */
    fun bias(): Double {
        val m = misses()
        if (m.size < 3) return 0.0
        return (m.map { it.second - it.first }.average() * 0.7).coerceIn(-1.5, 1.5)
    }

    /** Its record: "within a point 5 of 7 times", once there's one. */
    fun record(): String? {
        val m = misses()
        if (m.isEmpty()) return null
        return "guesses within a point ${m.count { abs(it.first - it.second) <= 1.0 }} of ${m.size} times"
    }
}
