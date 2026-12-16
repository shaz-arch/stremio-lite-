package app.stremiolite

/**
 * Guided scoring: a score is how much you enjoyed it (IMDb already says how good it is), so each number has
 * words that keep it meaning the same thing; and when yours is a point or more away from IMDb's, one question
 * about what made the difference, its answers drawn from facts about the title.
 */
object GuidedRank {
    /** What a score says, shown as the dial moves (a half reads as the number under it). */
    fun word(score: Double): String = when {
        score >= 10 -> "An all-time favourite"
        score >= 9 -> "Loved it"
        score >= 8 -> "Really enjoyed it"
        score >= 7 -> "Good, glad I watched it"
        score >= 6 -> "Fine, wouldn't rush back"
        score >= 5 -> "Not my cup of tea"
        else -> "Didn't like it"
    }

    const val GAP = 1.0

    /** 1: you liked it clearly more than most did; -1: clearly less; 0: about the same, or IMDb has no rating. */
    fun gap(mine: Double, imdb: Double?): Int {
        if (imdb == null || imdb <= 0) return 0
        // In tenths, so 9 against 8.0 counts whatever the floating point makes of it.
        val d = Math.round((mine - imdb) * 10)
        return if (d >= GAP * 10) 1 else if (d <= -GAP * 10) -1 else 0
    }

    fun question(gap: Int) = if (gap > 0) "You liked this more than most. What did it for you?" else "You liked this less than most. What put you off?"

    /** The answers to choose from, most telling first, eight at most. */
    fun choices(gap: Int, genres: Collection<String>, keywords: Collection<String>, shelves: Collection<String>, makers: Collection<String>): List<String> {
        val g = genres.map { it.lowercase() }.toSet()
        val out = LinkedHashSet<String>()
        if ("animation" in g) out += "The animation"
        shelves.firstOrNull { it.endsWith(" documentary") }?.let { out += "The " + it.removeSuffix(" documentary") }
        val own = keywords.map { it.lowercase().trim() }
        own.filter { Alike.specific(it) && !Alike.setting(it) && it !in SAID && it.length <= 24 && out.none { o -> o.lowercase().endsWith(it) } }.take(2)
            .forEach { out += Alike.words(listOf(it)).replaceFirstChar { c -> c.uppercase() } }
        makers.firstOrNull { it.isNotBlank() }?.let { out += it }
        out += "The story"
        out += if ("documentary" in g || "reality" in g) "The people in it" else "The characters"
        if ("comedy" in g) out += "The humour"
        if (g.any { it in setOf("science fiction", "fantasy", "sci-fi & fantasy") }) out += "The world"
        if (g.any { it in setOf("action", "action & adventure") }) out += "The action"
        if (gap < 0) { val l = out.toList(); out.clear(); out += "The pace"; out += "Too long"; out += l }
        return out.take(8)
    }

    /** Said by another answer already, or no reason to like something. */
    private val SAID = setOf("adult animation", "cartoon", "sports documentary", "based on video game", "video game adaptation")
}
