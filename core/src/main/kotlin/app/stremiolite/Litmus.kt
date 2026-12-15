package app.stremiolite

/**
 * Litmus tests for Matches: fixed starting titles, and what an honest list for them has to have (or must
 * not). Run by hand from Checks; each list is made fresh (nothing kept, nothing you've watched left out),
 * so it tests how well Matches finds things, the same way every time.
 */
object Litmus {
    /** A starting title, found on TMDB by name and year. */
    class Start(val name: String, val year: String, val tv: Boolean)

    class Test(
        val name: String,
        val starts: List<Start>,
        /** At least one of these has to be in the list. */
        val wantAny: List<String> = emptyList(),
        /** None of these may be in the list. */
        val never: List<String> = emptyList(),
        /** No title of these TMDB genres. */
        val noGenres: Set<Int> = emptySet(),
        /** Every title has to be one of these TMDB genres (80 crime, 9648 mystery); empty for any. */
        val allOf: Set<Int> = emptySet(),
        /** At most this many titles whose name contains [seriesName]. */
        val seriesName: String = "", val seriesMax: Int = 1,
        val modern: Boolean = true,
        /** Or this many shown titles of none of [without]'s genres (the kind of link, not one title). */
        val orAtLeast: Int = 0, val without: Set<Int> = emptySet(),
    )

    /** [gemini]: what became of each of Gemini's picks. */
    class Result(val test: Test, val pass: Boolean, val why: String, val found: List<String>, val seconds: Double, val gemini: List<String> = emptyList())

    val TESTS = listOf(
        Test("Arcane → the same edge", listOf(Start("Arcane", "2021", true)),
            wantAny = listOf("Blue Eye Samurai", "Cyberpunk: Edgerunners")),
        Test("Scrubs → the same heart", listOf(Start("Scrubs", "2001", true)),
            wantAny = listOf("Shrinking", "Abbott Elementary", "Ted Lasso")),
        // The kind of link, not one title: Avatar, Creed or Friday Night Lights all count, or any title that isn't action.
        Test("Cobra Kai → across kinds", listOf(Start("Cobra Kai", "2018", true)),
            wantAny = listOf("Avatar: The Last Airbender", "Creed", "Friday Night Lights"), modern = false, orAtLeast = 1, without = setOf(28, 12)),
        Test("The Godfather → not just gangsters", listOf(Start("The Godfather", "1972", false)),
            wantAny = listOf("Killers of the Flower Moon"), seriesName = "Godfather", seriesMax = 1, modern = false, orAtLeast = 2, without = setOf(80)),
        // Crime with jokes (The Gentlemen) is still crime; a comedy that isn't crime fails.
        Test("Crime group → all crime", listOf(Start("MobLand", "2025", true), Start("The Lincoln Lawyer", "2022", true)),
            allOf = setOf(80, 9648)),
    )

    private fun norm(s: String) = s.lowercase().replace(Regex("[^a-z0-9]+"), " ").trim()

    /** Blocking: the IMDb id of the title TMDB finds for [s]; null when it's not there or has none. */
    fun imdbOf(tmdb: String, s: Start): String? {
        val kind = if (s.tv) "tv" else "movie"
        val hit = WhereToWatch.get(tmdb, "/search/$kind?query=" + java.net.URLEncoder.encode(s.name, "UTF-8") +
            (if (s.tv) "&first_air_date_year=" else "&year=") + s.year).optJSONArray("results")?.optJSONObject(0)?.optLong("id") ?: return null
        return WhereToWatch.get(tmdb, "/$kind/$hit/external_ids").optString("imdb_id").takeIf { it.startsWith("tt") }
    }

    /** Blocking: one test. */
    fun run(gemini: String, tmdb: String, t: Test): Result {
        val started = System.currentTimeMillis()
        fun secs() = ((System.currentTimeMillis() - started) / 100) / 10.0
        val seeds = t.starts.mapNotNull { s ->
            val kind = if (s.tv) "tv" else "movie"
            val q = java.net.URLEncoder.encode(s.name, "UTF-8")
            val id = runCatching {
                WhereToWatch.get(tmdb, "/search/$kind?query=$q" + (if (s.tv) "&first_air_date_year=" else "&year=") + s.year)
                    .optJSONArray("results")?.optJSONObject(0)?.optLong("id")
            }.getOrNull() ?: return@mapNotNull null
            Matches.Seed("tmdb:$id", if (s.tv) "series" else "movie", s.name, s.year, 9.0)
        }
        if (seeds.size < t.starts.size) return Result(t, false, "TMDB didn't find a starting title", emptyList(), secs())
        val list = runCatching { Matches.fresh(gemini, tmdb, seeds, t.modern) }.getOrElse {
            return Result(t, false, "failed: " + it.message, emptyList(), secs())
        }
        val names = list.map { it.name + (if (it.year.isNotBlank()) " (${it.year})" else "") }
        val fails = ArrayList<String>()
        if (list.isEmpty()) fails += "no matches"
        // A wanted title already in Your lists isn't suggested (you've seen it): that counts.
        val inLists = t.wantAny.filter { norm(Matches.about).contains(norm(it)) }
        val beyond = list.count { m -> m.genres.isNotEmpty() && m.genres.none { it in t.without } }
        if (t.wantAny.isNotEmpty() && inLists.isEmpty() && list.none { m -> t.wantAny.any { norm(m.name) == norm(it) } } &&
            (t.orAtLeast == 0 || beyond < t.orAtLeast))
            fails += "none of " + t.wantAny.joinToString(", ") + (if (t.orAtLeast > 0) ", and $beyond of ${t.orAtLeast} beyond its genre" else "")
        list.filter { m -> t.never.any { norm(m.name) == norm(it) } }.forEach { fails += "has " + it.name }
        list.filter { m -> m.genres.any { it in t.noGenres } || (t.allOf.isNotEmpty() && m.genres.none { it in t.allOf }) }.forEach { fails += "${it.name} is the wrong kind" }
        if (t.seriesName.isNotBlank()) {
            val n = list.count { norm(it.name).contains(norm(t.seriesName)) }
            if (n > t.seriesMax) fails += "$n ${t.seriesName} titles"
        }
        val r = Result(t, fails.isEmpty(), if (fails.isEmpty()) "passed" else fails.joinToString("; "), names, secs(), Matches.lastTrace)
        DebugLog.add("Litmus: ${t.name}: ${if (r.pass) "PASS" else "FAIL (${r.why})"} in ${r.seconds} s")
        return r
    }
}
