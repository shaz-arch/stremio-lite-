package app.stremiolite

/** Sorting a list of titles (search results), shared by every front-end. */
object MetaSort {
    enum class Mode(val label: String) { RELEVANCE("Best match"), NAME("Name A–Z"), NEWEST("Newest first"), OLDEST("Oldest first"), RATING("Highest rated") }

    fun next(m: Mode): Mode = Mode.values()[(m.ordinal + 1) % Mode.values().size]

    private fun year(m: Meta): Int = Regex("""\d{4}""").find(m.year)?.value?.toIntOrNull() ?: 0

    /**
     * When it came out, to sort by: the full day when the row sends one ("2026-12-04"), else just
     * its year ("2026-00-00", so before that year's dated ones); "" when neither.
     */
    private fun day(m: Meta): String = m.released.ifEmpty { year(m).takeIf { it > 0 }?.let { "$it-00-00" } ?: "" }
    private fun rating(m: Meta): Double = m.rating.replace(',', '.').toDoubleOrNull() ?: 0.0

    /** [list] in [mode]'s order; titles without a year or rating go last. Best match keeps the add-ons' order. */
    fun <T> apply(list: List<T>, mode: Mode, meta: (T) -> Meta): List<T> = when (mode) {
        Mode.RELEVANCE -> list
        Mode.NAME -> list.sortedBy { meta(it).name.lowercase().removePrefix("the ") }
        Mode.NEWEST -> list.sortedWith(compareByDescending<T> { day(meta(it)) })
        Mode.OLDEST -> list.sortedWith(compareBy<T> { day(meta(it)).ifEmpty { "9999" } })
        Mode.RATING -> list.sortedWith(compareByDescending<T> { rating(meta(it)) })
    }
}
