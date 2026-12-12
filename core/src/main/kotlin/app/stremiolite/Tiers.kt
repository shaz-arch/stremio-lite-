package app.stremiolite

/**
 * Where a title fits in your watching (Modern's Rotation): a Staple (dependable, rewatchable, on in the
 * background), a Speciality (your niche, watched properly, usually alone), a Main (the big ones you
 * look forward to, often together) or a Taster (heard about it, worth a go). Films and shows alike.
 *
 * Optional "when"s say the times and occasions it's for (mornings, weekends, me time…). Kept on the
 * account (the [NextWatch] record's shape: tier in `year`, the whens in `show`), so every device and
 * Classic agree.
 */
object Tiers {
    const val ID = "stremiolite:tiers"

    const val STAPLE = "staple"
    const val SPECIALITY = "speciality"
    const val MAIN = "main"
    const val TASTER = "taster"
    val ALL = listOf(STAPLE, SPECIALITY, MAIN, TASTER)
    /** The three playlists you place titles in (Stremonino Bespoke); Tasters from before show as To try. */
    val PICK = listOf(STAPLE, SPECIALITY, MAIN)

    /** Times of day, days, and occasions a title can be for. */
    const val MORNING = "morning"
    const val DAYTIME = "day"
    const val EVENING = "evening"
    const val WEEKEND = "weekend"
    const val ME = "me"
    const val TOGETHER = "together"
    const val FAMILY = "family"
    val WHENS = listOf(MORNING, DAYTIME, EVENING, WEEKEND, ME, TOGETHER, FAMILY)
    /** Who it's for: the only tags offered now (the time of day is worked out for you). */
    val OCCASIONS = listOf(ME, TOGETHER, FAMILY)

    class Entry(val id: String, val type: String, val name: String, val tier: String, val whens: Set<String>)

    fun parse(raw: String?): List<Entry> = NextWatch.parse(raw).mapNotNull { e ->
        if (e.year !in ALL) null else Entry(e.id, e.type, e.name, e.year, e.show.split(',').map { it.trim() }.filter { it in WHENS }.toSet())
    }

    /** [id] put in [tier] (null: taken out), with [whens]. */
    fun set(raw: String?, id: String, type: String, name: String, tier: String?, whens: Set<String>) =
        NextWatch.record(raw, NextWatch.removed(NextWatch.parse(raw), id) +
            (if (tier == null) emptyList() else listOf(NextWatch.Entry(id, type, name, tier, whens.filter { it in WHENS }.joinToString(",")))), ID)

    fun name(tier: String) = when (tier) { STAPLE -> "On repeat"; SPECIALITY -> "My thing"; MAIN -> "Big night"; TASTER -> "To try"; else -> "" }
    fun plural(tier: String) = name(tier)
    fun line(tier: String) = when (tier) {
        STAPLE -> "Easy comfort you put on without thinking"
        SPECIALITY -> "The subjects you're properly into"
        MAIN -> "The new and the special, given your full attention"
        TASTER -> "Heard about it, worth a go"
        else -> ""
    }
    fun whenName(w: String) = when (w) {
        MORNING -> "Mornings"; DAYTIME -> "Daytime"; EVENING -> "Evenings"; WEEKEND -> "Weekends"
        ME -> "Just me"; TOGETHER -> "Together"; FAMILY -> "Family"; else -> w
    }

    private val UNSCRIPTED = listOf("documentary", "reality", "talk", "news", "stand-up", "stand up", "sport", "nature", "game show", "game-show")

    /**
     * A first guess at the tier from what the title is ([genres], [minutes] an episode or the film, [year]),
     * with the reason in a few words. Only ever offered: you confirm it.
     */
    fun suggest(type: String, genres: List<String>, minutes: Double?, year: String, rating: String, thisYear: Int): Pair<String, String> {
        val g = genres.map { it.lowercase() }
        fun has(vararg w: String) = g.any { x -> w.any { it in x } }
        val y = Regex("""\d{4}""").find(year)?.value?.toIntOrNull()
        val score = rating.toDoubleOrNull() ?: 0.0
        val recent = y != null && y >= thisYear - 1
        return when {
            g.any { x -> UNSCRIPTED.any { it in x } } -> SPECIALITY to "unscripted, a subject of its own"
            type == "series" && has("comedy", "animation") && (minutes ?: 30.0) <= 35 -> STAPLE to "short comedy episodes, easy to dip into"
            recent && (type == "movie" || has("action", "adventure", "science fiction", "sci-fi", "fantasy", "drama", "thriller")) -> MAIN to "new and widely talked about"
            type == "movie" && has("action", "adventure", "science fiction", "sci-fi", "fantasy") && y != null && y >= thisYear - 3 -> MAIN to "a big, recent film"
            type == "movie" -> MAIN to "a film for a proper sit-down"
            has("drama", "thriller", "crime", "mystery", "science fiction", "sci-fi", "fantasy") -> MAIN to "a story to follow"
            else -> STAPLE to "easy to put on"
        }
    }

    /** The time of day [hour] falls in: [MORNING] (5–11), [DAYTIME] (11–18) or [EVENING]. */
    fun partOf(hour: Int) = when (hour) { in 5..10 -> MORNING; in 11..17 -> DAYTIME; else -> EVENING }

    /** Which tiers come first now: by the time of day, unless an occasion says otherwise. */
    fun order(part: String, occasion: String?, lead: String? = null): List<String> = orderBase(part, occasion).let { o ->
        if (occasion == null && lead != null && lead in o) listOf(lead) + (o - lead) else o
    }

    private fun orderBase(part: String, occasion: String?): List<String> = when (occasion) {
        ME -> listOf(SPECIALITY, TASTER, STAPLE, MAIN)
        TOGETHER -> listOf(MAIN, TASTER, STAPLE, SPECIALITY)
        FAMILY -> listOf(STAPLE, MAIN, TASTER, SPECIALITY)
        else -> when (part) {
            MORNING -> listOf(STAPLE, SPECIALITY, TASTER, MAIN)
            DAYTIME -> listOf(SPECIALITY, STAPLE, TASTER, MAIN)
            else -> listOf(MAIN, TASTER, SPECIALITY, STAPLE)
        }
    }

    /** Whether [e] suits now: no whens set, or one of them is the part of the day, the weekend, or the occasion. */
    fun suits(e: Entry, part: String, weekend: Boolean, occasion: String?): Boolean =
        e.whens.isEmpty() || part in e.whens || (weekend && WEEKEND in e.whens) || (occasion != null && occasion in e.whens) ||
            // Only occasions given (no times): fine at any time.
            e.whens.none { it == MORNING || it == DAYTIME || it == EVENING || it == WEEKEND } && occasion == null

    /** Up to [n] for the Rotation banner now: the first tier's first, then one from each next, never two films in the morning. */
    fun rotation(all: List<Entry>, part: String, weekend: Boolean, occasion: String?, n: Int = 3, seed: Long = 0,
                 lead: String? = null, noMorningFilms: Boolean = true): List<Entry> {
        val fit = all.filter { suits(it, part, weekend, occasion) }
            .filter { !(noMorningFilms && part == MORNING && occasion == null && it.type == "movie") }
        // A new mix each part of each day ([seed]), the same one all through it.
        val byTier = order(part, occasion, lead).map { t -> fit.filter { it.tier == t }.shuffled(kotlin.random.Random(seed + t.hashCode())) }
        val out = ArrayList<Entry>()
        // Two from the lead tier, then one from each of the rest, until there are n.
        byTier.firstOrNull()?.take(2)?.let { out += it }
        var i = 1
        while (out.size < n && i < byTier.size) { byTier[i].firstOrNull()?.let { out += it }; i++ }
        for (l in byTier) for (e in l) { if (out.size >= n) break; if (e !in out) out += e }
        return out.take(n)
    }
}
