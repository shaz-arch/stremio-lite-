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
    class Known(val id: String, val score: Double, val tags: Set<String>, val people: Set<String>, val linked: Set<String>, val vec: FloatArray? = null,
                /** How much it counts: 1 for a title you scored, less for one only your watching speaks for (finished, dropped). */
                val weight: Double = 1.0)

    /** The guess: the score you'd give it, and the chance you'll love it (give it 8 or more), 1 to 99. */
    class Guess(val score: Double, val sure: Boolean, val percent: Int = 50, val parts: List<Part> = emptyList(),
                /** A kind you don't watch (never, or put down as not for you): held at 50% at most, kept off Top 10s. */
                val capped: Boolean = false) {
        /** "Taste 9 · Connected to Arcane · Rated 7.8 · New" */
        val why get() = parts.joinToString(" · ") { it.label }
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

    /** How close [id] (its [tags], [people], fingerprint [vec]) is to [k], 0 to 1. */
    fun closeness(id: String, tags: List<String>, people: List<String>, vec: FloatArray?, k: Known): Double =
        close(tags.map { it.lowercase().trim() }.filter { it.isNotEmpty() }.toSet(), people.filter { it != "-" }.toSet(), vec, k, id)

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

    /** One signal in the composite: its score out of 10, how much it counts, and how it reads ("Connected to Arcane"). */
    class Part(val key: String, val score: Double, val weight: Double, val label: String)

    /**
     * The kind gate's verdict on a title's kind for you: [score] out of 10 (how you score that kind, pulled
     * down when you rarely watch it), and [capped] when it's a kind you never watch or keep stopping.
     */
    class Kind(val name: String, val score: Double, val capped: Boolean, val label: String)

    /** Starting weights (shares of the blend); each then moves with how well it has predicted your scores. */
    private const val W_KIND = 3.5
    private const val W_MAP = 3.0
    private const val W_CLOSE = 2.0
    private const val W_MERIT = 1.0
    private const val W_ERA = 0.5

    /**
     * The composite guess for [id]: separate signals, each a score out of 10, blended by how much each
     * counts (learned from how well each one has predicted your scores):
     *  - kind (35%): how you score its kind, pulled down when you rarely watch it (the gate: a kind you
     *    never watch, or keep stopping, holds the chance at 50% and keeps it off Top 10s);
     *  - map (30%): how it fits your taste map (the themes that land for you), when Gemini has shaped it;
     *  - closeness (20%): how your closest scored titles went, and people from them;
     *  - merit (10%): what audiences rate it (on your scale);
     *  - era (5%): new, a well-loved classic, or older.
     * Sure only when the signals agree and at least one is about you. Null when nothing about you points at it.
     */
    fun guess(id: String, tags: List<String>, people: List<String>, known: List<Known>, bias: Double, vec: FloatArray? = null,
              year: Int? = null, rating: Double? = null, modernFrom: Int = 0, nameOf: (String) -> String? = { null },
              kind: Kind? = null, map: Pair<Double, String>? = null): Guess? {
        if (known.isEmpty()) return null
        val tc = tags.map { it.lowercase().trim() }.filter { it.isNotEmpty() }.toSet()
        val pc = people.filter { it != "-" }.toSet()
        val mean = known.map { it.score }.average()
        val titles = known.filter { !it.id.startsWith("group:") && it.id != id }
        val parts = ArrayList<Part>()

        val near = known.filter { it.id != id }.map { it to close(tc, pc, vec, it, id) }.filter { it.second >= 0.35 }
            .sortedByDescending { it.second }.take(4)
        if (near.isNotEmpty()) {
            var sum = 0.0; var weight = 0.0
            near.forEach { (k, c) -> val w = c * c * k.weight; sum += w * k.score; weight += w }
            var t = (sum + 0.15 * mean) / (weight + 0.15)
            // A very close match to one you scored highly pulls it up towards that score (the closer, the more),
            // instead of being averaged down with the rest.
            near.filter { it.second >= 0.55 }.maxOfOrNull { (k, c) -> k.score - (1 - c) * 3 }?.let { pull -> if (pull > t) t = pull }
            parts += Part("taste", t, W_CLOSE * (near[0].second / 0.7).coerceAtMost(1.0), "Close to ${nameOf(near[0].first.id) ?: "ones you scored"}")
        }
        if (pc.isNotEmpty()) {
            val sharing = titles.map { it to pc.count { p -> p in it.people } }.filter { it.second > 0 }
            if (sharing.isNotEmpty()) {
                val n = sharing.sumOf { it.second }
                val s = sharing.sumOf { it.first.score * it.second } / n
                val top = sharing.maxByOrNull { it.second }!!.first
                parts += Part("people", s, (0.2 + 0.15 * minOf(3, n)).coerceAtMost(0.6), "People from ${nameOf(top.id) ?: "one you scored"}")
            }
        }
        if (kind != null) parts += Part("kind", kind.score.coerceIn(1.0, 10.0), W_KIND, kind.label)
        if (map != null) parts += Part("map", map.first.coerceIn(1.0, 10.0), W_MAP, map.second)
        if (parts.isEmpty()) return null
        if (rating != null && rating > 0) parts += Part("merit", (mean + (rating - 7.0) * 1.2).coerceIn(1.0, 10.0), W_MERIT, "Rated " + rating)
        if (year != null && year > 1900) {
            val thisYear = java.util.Calendar.getInstance().get(java.util.Calendar.YEAR)
            val from = if (modernFrom > 0) modernFrom else thisYear - 8
            val classic = (rating ?: 0.0) >= 7.5
            val (s, l) = when { year >= from -> mean + 0.5 to "New"; classic -> mean to "Classic"; else -> mean - 1.5 to "Older" }
            parts += Part("era", s.coerceIn(1.0, 10.0), W_ERA, l)
        }

        val learned = factors()
        val ws = parts.map { it.weight * (learned[it.key] ?: 1.0) }
        val total = parts.indices.sumOf { ws[it] * parts[it].score } / ws.sum() + bias
        val std = kotlin.math.sqrt(parts.indices.sumOf { ws[it] * (parts[it].score - total) * (parts[it].score - total) } / ws.sum())
        val capped = kind?.capped == true
        val personal = (kind != null && !capped) || map != null || (near.isNotEmpty() && near[0].second >= 0.5)
        val sure = personal && !capped && parts.size >= 3 && std <= 1.3
        val z = (total - 7.75) / maxOf(0.7, (spread() + std) / 2)
        val p = 1.0 / (1.0 + kotlin.math.exp(-1.7 * z))
        val pct = corrected((p * 100).toInt().coerceIn(1, 99)).let { if (capped) minOf(it, 50) else it }
        return Guess(Math.round(total.coerceIn(1.0, 10.0) * 2) / 2.0, sure, pct, parts, capped)
    }

    private fun show(d: Double): String { val h = Math.round(d * 2) / 2.0; return if (h % 1.0 == 0.0) h.toInt().toString() else h.toString() }

    /** How much each signal counts now: from how close it came to your scores (1 until it's been checked 3 times). */
    private fun factors(): Map<String, Double> = Platform.storage.get(STORE, "~sig").orEmpty().split(',').mapNotNull { e ->
        val a = e.split(':'); if (a.size != 3) return@mapNotNull null
        val err = a[1].toDoubleOrNull() ?: return@mapNotNull null; val n = a[2].toIntOrNull() ?: return@mapNotNull null
        val mae = err / maxOf(1, n)
        a[0] to (3 * 1.0 + n * (1.2 / (0.4 + mae)).coerceIn(0.3, 2.5)) / (3 + n)
    }.toMap()

    /** Each signal's checks so far, "name:total miss:count", for the record. */
    fun signals(): String? = factors().takeIf { it.isNotEmpty() }?.entries?.joinToString(" · ") { "${it.key} ×" + "%.1f".format(java.util.Locale.UK, it.value) }

    /** A guess at [raw] (its percentage worked out and checked against what happened). */
    fun make(raw: Double, sure: Boolean): Guess {
        val score = Math.round(raw.coerceIn(1.0, 10.0) * 2) / 2.0
        val pct = corrected((chance(raw.coerceIn(1.0, 10.0)) * 100).toInt().coerceIn(1, 99))
        return Guess(score, sure, pct)
    }

    /** A title's audience rating, kept when seen ([rating] given) so it's there wherever the title shows. */
    fun merit(id: String, rating: String): Double? {
        val r = rating.trim().toDoubleOrNull()?.takeIf { it > 0 }
        if (r != null) { if (Platform.storage.get(STORE, "r:$id") != r.toString()) Platform.storage.edit(STORE, mapOf("r:$id" to r.toString())); return r }
        return Platform.storage.get(STORE, "r:$id")?.toDoubleOrNull()
    }

    // ---- checking itself --------------------------------------------------------------------------

    /** Keeps the latest guess for [id], so ranking it later shows how far off it was. */
    fun noted(id: String, g: Guess) {
        val was = Platform.storage.get(STORE, id)
        val v = g.score.toString() + "|" + g.percent
        if (was?.substringBeforeLast('|') != v) Platform.storage.edit(STORE, mapOf(id to v + "|" + System.currentTimeMillis(),
            "p:$id" to g.parts.joinToString(",") { it.key + ":" + "%.2f".format(java.util.Locale.UK, it.score) }))
    }

    /** You ranked [id] [actual]: if it had been guessed, the miss is kept (the newest 30). */
    fun ranked(id: String, actual: Double) {
        // Each signal checked against what you gave it.
        Platform.storage.get(STORE, "p:$id")?.takeIf { it.isNotEmpty() }?.let { saved ->
            val now = LinkedHashMap<String, Pair<Double, Int>>()
            Platform.storage.get(STORE, "~sig").orEmpty().split(',').forEach { e -> val a = e.split(':')
                if (a.size == 3) { val err = a[1].toDoubleOrNull(); val n = a[2].toIntOrNull(); if (err != null && n != null) now[a[0]] = err to n } }
            saved.split(',').forEach { e -> val a = e.split(':'); val sc = a.getOrNull(1)?.toDoubleOrNull()
                if (a.size == 2 && sc != null) { val (err, n) = now[a[0]] ?: (0.0 to 0); now[a[0]] = (err + abs(sc - actual)) to (n + 1) } }
            Platform.storage.edit(STORE, mapOf("~sig" to now.entries.joinToString(",") { "${it.key}:" + "%.2f".format(java.util.Locale.UK, it.value.first) + ":${it.value.second}" }, "p:$id" to null))
        }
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
