package app.stremiolite

import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.tanh

/**
 * Your taste as points: every word that describes how a title feels ("dry humour", "90s", "crude")
 * gets a running score from your answers. What stood out adds points, what didn't work takes them
 * away, a title you liked lends its flavour a little, one that wasn't for you counts against it.
 * Newer answers count more, so it follows you as you change. A title's match is the sum of the
 * points its own words carry, shown as a percentage, with how many answers stand behind it
 * (few: still learning).
 */
object TasteScore {
    class Profile(val points: Map<String, Double>, val backing: Map<String, Int>) {
        val empty get() = points.isEmpty()
        /** The strongest likes and dislikes, for You › Your tastes. */
        fun leans(n: Int = 6) = points.filter { it.value >= 1.0 }.entries.sortedByDescending { it.value }.take(n).map { it.key }
        fun avoids(n: Int = 6) = points.filter { it.value <= -1.0 }.entries.sortedBy { it.value }.take(n).map { it.key }
    }

    class Match(val score: Double, val percent: Int, val sure: Boolean, val why: String?, val against: String?, val backing: Int = 0) {
        /** A caption: "92% · dry humour", or "learning · dry humour" while few answers stand behind it. */
        fun caption(): String? = why?.let { (if (sure) "$percent%" else "learning") + " · " + it }
    }

    private val NOT_WORDS = mapOf(
        "Too slow" to listOf("slow"), "Too long" to listOf("long"), "Too dark" to listOf("dark", "bleak"),
        "Too silly" to listOf("silly", "slapstick", "goofy"), "Too crude" to listOf("crude", "gross", "raunchy", "vulgar", "toilet"),
    )
    private val HUMOUR = listOf("humour", "humor", "comedy", "funny", "satire", "jokes", "gags", "crude", "silly", "wit")

    private fun add(p: HashMap<String, Double>, b: HashMap<String, Int>, key: String, by: Double) {
        val k = key.lowercase().trim()
        if (k.length < 3) return
        p[k] = (p[k] ?: 0.0) + by
        b[k] = (b[k] ?: 0) + 1
    }

    /**
     * Your profile from the survey record [raw] (Taste's), [flavour] giving a title's words when
     * known, and [notForMe]: titles you've marked "not for me" elsewhere.
     */
    fun build(raw: String?, flavour: (String) -> List<String>?, notForMe: Collection<String> = emptyList(), signals: Map<String, Double> = emptyMap()): Profile {
        val p = HashMap<String, Double>()
        val b = HashMap<String, Int>()
        val all = Taste.parse(raw)
        val watches = all.filter { it.id != Taste.YOU }
        all.firstOrNull { it.id == Taste.YOU }?.answers?.forEach { a ->
            if (a.startsWith("taste:")) Taste.words(a.removePrefix("taste:")).forEach { add(p, b, it, 1.5) }
        }
        // The newest survey last: each one older counts 5% less, never under 40%.
        watches.forEachIndexed { i, e ->
            val fade = 0.95.pow((watches.size - 1 - i).toDouble()).coerceAtLeast(0.4)
            val tags = flavour(e.id).orEmpty()
            val sign = when (e.verdict) { Taste.UP -> 1.0; Taste.DOWN -> -1.0; else -> 0.3 }
            tags.forEach { add(p, b, it, sign * fade) }
            e.answers.forEach { a ->
                when {
                    a.startsWith("kind:") -> Taste.words(a.removePrefix("kind:")).forEach { add(p, b, it, 2.0 * fade) }
                    a == "stood:The era" -> tags.filter { Regex("\\d0s").containsMatchIn(it) }.forEach { add(p, b, it, 1.5 * fade) }
                    a == "stood:Easy to dip into" -> listOf("episodic", "self-contained", "easy").forEach { add(p, b, it, 1.5 * fade) }
                    a.startsWith("not:") -> {
                        val w = a.removePrefix("not:")
                        when (w) {
                            "Not my humour" -> tags.filter { t -> HUMOUR.any { it in t } }.ifEmpty { tags }.forEach { add(p, b, it, -2.0 * fade) }
                            "Seen enough like it" -> tags.forEach { add(p, b, it, -0.5 * fade) }
                            else -> NOT_WORDS[w]?.forEach { add(p, b, it, -2.0 * fade) }
                        }
                    }
                    a.startsWith("scale:") -> {
                        val v = a.substringAfter('=')
                        when (v) {
                            "Too much" -> tags.filter { t -> HUMOUR.any { it in t } }.forEach { add(p, b, it, -1.0 * fade) }
                            "Too heavy", "Too serious" -> listOf("heavy", "serious", "dark", "intense").forEach { add(p, b, it, -1.0 * fade) }
                            "Too slow" -> add(p, b, "slow", -1.0 * fade)
                            "Too light" -> listOf("light", "lighthearted").forEach { add(p, b, it, -0.5 * fade) }
                            "Dragged a bit" -> add(p, b, "long", -0.5 * fade)
                        }
                    }
                }
            }
        }
        notForMe.forEach { id -> flavour(id)?.forEach { add(p, b, it, -1.0) } }
        // What you did (Signals): quiet evidence, worth less than an answer, not counted twice for a title you answered about.
        val answered = watches.mapTo(HashSet()) { it.id }
        signals.forEach { (id, w) -> if (id !in answered) flavour(id)?.forEach { add(p, b, it, w * 0.6) } }
        return Profile(p, b)
    }

    private fun hits(key: String, tag: String) = tag == key || (key.length >= 3 && tag.contains(key)) || (tag.length >= 4 && key.contains(tag))

    /** How well a title described by [tags] (its flavour, and genres) suits [p]. */
    fun match(p: Profile, tags: List<String>): Match {
        if (p.empty || tags.isEmpty()) return Match(0.0, 50, false, null, null)
        val t = tags.map { it.lowercase().trim() }.filter { it.isNotEmpty() }
        var score = 0.0
        var backing = 0
        var best: Pair<String, Double>? = null
        var worst: Pair<String, Double>? = null
        p.points.forEach { (k, v) ->
            val tag = t.firstOrNull { hits(k, it) } ?: return@forEach
            score += v
            backing += p.backing[k] ?: 0
            if (v > 0 && (best == null || v > best!!.second)) best = tag to v
            if (v < 0 && (worst == null || v < worst!!.second)) worst = tag to v
        }
        val pct = (50 + 50 * tanh(score / 5)).roundToInt().coerceIn(1, 99)
        return Match(score, pct, backing >= 4, best?.takeIf { it.second >= 0.8 }?.first, worst?.takeIf { it.second <= -1.0 }?.first, backing)
    }

    private val GENRES = mapOf(28 to "action", 12 to "adventure", 16 to "animation", 35 to "comedy", 80 to "crime", 99 to "documentary",
        18 to "drama", 10751 to "family", 14 to "fantasy", 36 to "history", 27 to "horror", 10402 to "music", 9648 to "mystery",
        10749 to "romance", 878 to "science fiction", 53 to "thriller", 10752 to "war", 37 to "western", 10759 to "action",
        10762 to "kids", 10763 to "news", 10764 to "reality", 10765 to "sci-fi", 10766 to "soap", 10767 to "talk", 10768 to "politics")

    fun genre(id: Int): String? = GENRES[id]
}
