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
    class Known(val id: String, val score: Double, val tags: Set<String>, val people: Set<String>, val linked: Set<String>, val vec: FloatArray? = null)

    /** The guess: the score you'd give it, and the chance you'll love it (give it 8 or more), 1 to 99. */
    class Guess(val score: Double, val sure: Boolean, val percent: Int = 50) {
        val shown get() = "~" + (if (score % 1.0 == 0.0) score.toInt().toString() else score.toString())
    }

    /** How far off its guesses usually are (from what you went on to give them); 1.2 until it knows. */
    private fun spread(): Double {
        val m = misses()
        if (m.size < 3) return 1.2
        val rms = kotlin.math.sqrt(m.map { (it.second - it.first) * (it.second - it.first) }.average())
        return ((rms * m.size + 1.2 * 3) / (m.size + 3)).coerceIn(0.6, 2.5)
    }

    /** The chance a title guessed at [score] gets 8 or more from you, given how far off guesses run. */
    private fun chance(score: Double): Double {
        val z = (score - 7.75) / spread()
        return 1.0 / (1.0 + kotlin.math.exp(-1.7 * z))
    }

    /** Checked against what happened: titles shown in the same band, how many you went on to love. */
    private fun corrected(p: Int): Int {
        val inBand = outcomes().filter { band(it.first) == band(p) }
        if (inBand.size < 4) return p
        val loved = inBand.count { it.second >= 8.0 } * 100.0 / inBand.size
        val shown = inBand.map { it.first }.average()
        return (p + (loved - shown) * inBand.size / (inBand.size + 4)).toInt().coerceIn(1, 99)
    }

    private fun band(p: Int) = when { p >= 85 -> 3; p >= 70 -> 2; p >= 50 -> 1; else -> 0 }

    private fun close(tc: Set<String>, pc: Set<String>, vc: FloatArray?, k: Known, id: String): Double {
        val shared = tc.count { t -> k.tags.any { it == t || (t.length >= 5 && (it.contains(t) || t.contains(it))) } }
        val tag = if (tc.isEmpty() || k.tags.isEmpty()) 0.0 else (shared.toDouble() / maxOf(4, minOf(tc.size, k.tags.size))).coerceAtMost(1.0)
        // Meaning fingerprints, when both have one: alike in meaning even with no word in common.
        val meaning = if (vc != null && k.vec != null) ((Embed.like(vc, k.vec) - 0.6) / 0.3).coerceIn(0.0, 1.0) else -1.0
        val base = if (meaning >= 0) maxOf(meaning * 0.85, tag * 0.7) else tag * 0.7
        val people = (pc.count { it in k.people } * 0.35).coerceAtMost(0.7)
        val link = if (id in k.linked) 0.4 else 0.0
        return (base + people + link).coerceAtMost(1.0)
    }

    /** The guess for [id] (its [tags] and [people]) from [known], or null with nothing close enough. */
    fun guess(id: String, tags: List<String>, people: List<String>, known: List<Known>, bias: Double, vec: FloatArray? = null): Guess? {
        if (known.isEmpty()) return null
        val tc = tags.map { it.lowercase().trim() }.filter { it.isNotEmpty() }.toSet()
        val pc = people.filter { it != "-" }.toSet()
        // The nearest few only: everything is a little alike, so only the closest three speak (and how close
        // decides how much), otherwise every guess drifts to your average.
        val near = known.filter { it.id != id }.map { it to close(tc, pc, vec, it, id) }.filter { it.second >= 0.35 }
            .sortedByDescending { it.second }.take(4)
        if (near.isEmpty()) return null
        // The chance: how much the close ones were loved (8 or more counts fully, 6.5 not at all), the closest counting most.
        var sum = 0.0; var love = 0.0; var weight = 0.0
        near.forEach { (k, c) -> val w = c * c; sum += w * k.score; love += w * loved(k.score); weight += w }
        val mean = known.map { it.score }.average()
        val prior = known.map { loved(it.score) }.average()
        val raw = (sum + 0.15 * mean) / (weight + 0.15) + bias
        val p = ((love + 0.3 * prior) / (weight + 0.3) + bias * 0.15).coerceIn(0.01, 0.99)
        // Sure: one title really close, and a second one fairly close (one alone could be chance).
        val sure = near[0].second >= 0.6 && near.count { it.second >= 0.45 } >= 2
        return Guess(Math.round(raw.coerceIn(1.0, 10.0) * 2) / 2.0, sure, corrected((p * 100).toInt().coerceIn(1, 99)))
    }

    private fun loved(s: Double) = ((s - 6.5) / 2.0).coerceIn(0.0, 1.0)

    /** [g] a few [points] lower (made before your era): its chance down with it. */
    fun lower(g: Guess, points: Double): Guess =
        Guess(Math.round((g.score - points).coerceIn(1.0, 10.0) * 2) / 2.0, g.sure, (g.percent * (1.0 - 0.4 * points)).toInt().coerceIn(1, 99))

    /** A guess at [raw] (its percentage worked out and checked against what happened). */
    fun make(raw: Double, sure: Boolean): Guess {
        val score = Math.round(raw.coerceIn(1.0, 10.0) * 2) / 2.0
        val pct = corrected((chance(raw.coerceIn(1.0, 10.0)) * 100).toInt().coerceIn(1, 99))
        return Guess(score, sure, pct)
    }

    // ---- checking itself --------------------------------------------------------------------------

    /** Keeps the latest guess for [id], so ranking it later shows how far off it was. */
    fun noted(id: String, g: Guess) {
        val was = Platform.storage.get(STORE, id)
        val v = g.score.toString() + "|" + g.percent
        if (was?.substringBeforeLast('|') != v) Platform.storage.edit(STORE, mapOf(id to v + "|" + System.currentTimeMillis()))
    }

    /** You ranked [id] [actual]: if it had been guessed, the miss is kept (the newest 30). */
    fun ranked(id: String, actual: Double) {
        val parts = Platform.storage.get(STORE, id)?.split('|') ?: return
        val g = parts.getOrNull(0)?.toDoubleOrNull() ?: return
        val p = parts.getOrNull(1)?.toIntOrNull()
        val raw = Platform.storage.get(STORE, "~misses").orEmpty()
        val list = (raw.split(',').filter { it.isNotEmpty() } + "%.1f:%.1f".format(java.util.Locale.UK, g, actual)).takeLast(30)
        val ch = Platform.storage.get(STORE, "~chances").orEmpty()
        val clist = if (p == null) ch.split(',').filter { it.isNotEmpty() } else (ch.split(',').filter { it.isNotEmpty() } + "$p:$actual").takeLast(60)
        Platform.storage.edit(STORE, mapOf("~misses" to list.joinToString(","), "~chances" to clist.joinToString(","), id to null))
        DebugLog.add("Predict: guessed $g" + (p?.let { " ($it%)" } ?: "") + ", you gave $actual")
    }

    private fun misses(): List<Pair<Double, Double>> = Platform.storage.get(STORE, "~misses").orEmpty().split(',').mapNotNull { p ->
        val a = p.split(':'); if (a.size != 2) null else a[0].toDoubleOrNull()?.let { g -> a[1].toDoubleOrNull()?.let { g to it } }
    }

    /** Each chance shown, and the score you then gave. */
    private fun outcomes(): List<Pair<Int, Double>> = Platform.storage.get(STORE, "~chances").orEmpty().split(',').mapNotNull { p ->
        val a = p.split(':'); if (a.size != 2) null else a[0].toIntOrNull()?.let { c -> a[1].toDoubleOrNull()?.let { c to it } }
    }

    /** How far off past guesses ran (what you gave minus what it guessed), from three; half of it applied. */
    fun bias(): Double {
        val m = misses()
        if (m.size < 3) return 0.0
        return (m.map { it.second - it.first }.average() * 0.7).coerceIn(-1.5, 1.5)
    }

    /** Its record: "within a point 5 of 7 times", once there's one. */
    fun record(): String? {
        val o = outcomes().filter { it.first >= 80 }
        if (o.isNotEmpty()) return "shown at 80% or more: you loved ${o.count { it.second >= 8.0 }} of ${o.size}"
        val m = misses()
        if (m.isEmpty()) return null
        return "guesses within a point ${m.count { abs(it.first - it.second) <= 1.0 }} of ${m.size} times"
    }
}
