package app.stremiolite

/**
 * The rating filter on catalogue rows and lists, from the settings Modern made ("rating.min", "rating.where",
 * "rating.all"): an IMDb rating to keep to, and whether titles under it are left out or put last. One whose rating
 * isn't known is always kept. Modern has other places it can apply (its Taste lab rows); those are left as they are.
 */
object RowRating {
    val STEPS = listOf(0.0, 6.0, 6.5, 7.0, 7.5)
    const val MIN = "rating.min"; const val WHERE = "rating.where"; const val MODE = "rating.all"
    private const val HERE = "all"
    private const val USUAL = "profile,groups,top"

    class Rule(val min: Double, val sort: Boolean)

    private fun places(where: String?) = (where?.ifBlank { null } ?: USUAL).split(',').filter { it.isNotBlank() && it != "none" }

    /** What to do with a row's titles, or null for nothing. */
    fun rule(min: String?, where: String?, mode: String?): Rule? {
        val m = min?.toDoubleOrNull() ?: 0.0
        return if (m > 0 && HERE in places(where)) Rule(m, mode == "sort") else null
    }

    /** The next step round (off, 6, 6.5, 7, 7.5): the new "min" and "where". Off only here leaves the other places as they were. */
    fun next(min: String?, where: String?): Pair<String, String> {
        val now = rule(min, where, null)?.min ?: 0.0
        val to = STEPS[(STEPS.indexOf(now) + 1) % STEPS.size]
        val p = places(where)
        return if (to > 0) to.toString() to (if (HERE in p) p else p + HERE).joinToString(",")
        else (min ?: "0.0") to (p - HERE).joinToString(",").ifEmpty { "none" }
    }

    fun label(r: Rule?) = if (r == null) "off" else "IMDb " + (if (r.min % 1.0 == 0.0) r.min.toInt().toString() else r.min.toString()) + "+"

    /** [list] as the rule has it; [rating] is a title's, or null when it isn't known. */
    fun <T> apply(list: List<T>, r: Rule?, rating: (T) -> Double?): List<T> = when {
        r == null -> list
        r.sort -> list.map { it to (rating(it) ?: 0.0) }.sortedByDescending { it.second }.map { it.first }
        else -> list.filter { x -> rating(x)?.let { it >= r.min } ?: true }
    }

    /** What's known of [m]'s rating: the row's own, then what its page or MDBList said. */
    fun of(m: Meta): Double? = m.rating.trim().toDoubleOrNull()?.takeIf { it > 0 }
        ?: m.id.substringBefore(':').let { id -> Ratings.known(id)?.scores?.get("imdb")?.value?.takeIf { it > 0 } ?: Predict.merit(id, "") }
}
