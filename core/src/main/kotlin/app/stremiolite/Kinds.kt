package app.stremiolite

import org.json.JSONObject

/**
 * A title's facts that don't change, from TMDB (kept on the device): its genres, keywords, year, and for
 * a show how many episodes each season has. What Your habits and your groups are counted from, so they
 * stay the same from one day to the next (no AI wording involved).
 */
object Facts {
    private const val STORE = "facts"

    class Fact(val genres: List<String>, val keywords: List<String>, val year: String, val seasons: Map<Int, Int>,
               /** Release (a film) or first air date (a show), "2024-03-01". */
               val date: String = "", /** Each season's air date. */ val seasonDates: Map<Int, String> = emptyMap(),
               /** TMDB's audience score, out of 10. */ val vote: Double = 0.0, /** Creators, director and top cast. */ val people: List<String> = emptyList(),
               /** Minutes: a film's length, a show's usual episode. */ val runtime: Int = 0,
               val v: Int = 1, /** Its original language ("en", "hi"). */ val lang: String = "",
               /** Its name, what it's about, who made it (a show's creators and main directors, a film's director), and its age rating (UK first). From v 5. */
               val name: String = "", val about: String = "", val makers: List<String> = emptyList(), val cert: String = "")

    fun known(id: String): Fact? = runCatching {
        val o = JSONObject(Platform.storage.get(STORE, id) ?: return null)
        val g = o.optJSONArray("g"); val k = o.optJSONArray("k"); val s = o.optJSONObject("s"); val sa = o.optJSONObject("sa"); val p = o.optJSONArray("p")
        Fact(
            (0 until (g?.length() ?: 0)).map { g!!.optString(it) },
            (0 until (k?.length() ?: 0)).map { k!!.optString(it) },
            o.optString("y"),
            s?.keys()?.asSequence()?.mapNotNull { key -> key.toIntOrNull()?.let { it to s.optInt(key) } }?.toMap().orEmpty(),
            o.optString("d"),
            sa?.keys()?.asSequence()?.mapNotNull { key -> key.toIntOrNull()?.let { it to sa.optString(key) } }?.toMap().orEmpty(),
            o.optDouble("va", 0.0),
            (0 until (p?.length() ?: 0)).map { p!!.optString(it) },
            o.optInt("rt", 0),
            o.optInt("v", 1),
            o.optString("ol"),
            o.optString("n"), o.optString("ov"),
            o.optJSONArray("mk")?.let { a -> (0 until a.length()).map { a.optString(it) } }.orEmpty(), o.optString("ct"),
        )
    }.getOrNull()

    /** Looks up the ones not known yet (at most [max]), blocking; how many were found. [full]: also those kept before v 5. */
    fun fetch(tmdbKey: String, titles: List<Pair<String, String>>, max: Int = 15, full: Boolean = false): Int {
        if (tmdbKey.isBlank()) return 0
        val changes = LinkedHashMap<String, String?>()
        titles.filter { it.first.startsWith("tt") && (known(it.first)?.v ?: 0) < (if (full) 5 else 4) }.distinctBy { it.first }.take(max).forEach { (id, type) ->
            runCatching {
                val f = WhereToWatch.get(tmdbKey, "/find/$id?external_source=imdb_id")
                var tv = type == "series"
                var hit = f.optJSONArray(if (tv) "tv_results" else "movie_results")?.optJSONObject(0)
                if (hit == null) { tv = !tv; hit = f.optJSONArray(if (tv) "tv_results" else "movie_results")?.optJSONObject(0) }
                if (hit == null) return@runCatching
                val path = "/" + (if (tv) "tv" else "movie") + "/" + hit.optLong("id")
                changes[id] = made(WhereToWatch.get(tmdbKey, path + asked(tv)), tv)
            }
        }
        if (changes.isNotEmpty()) Platform.storage.edit(STORE, changes)
        return changes.size
    }

    /** What's asked of TMDB about a title, all in one call. */
    private fun asked(tv: Boolean) = "?append_to_response=keywords,credits,external_ids," + (if (tv) "content_ratings,aggregate_credits" else "release_dates")

    /** TMDB's answer as it's kept. */
    private fun made(d: JSONObject, tv: Boolean): String {
        val ages = if (tv) "content_ratings" else "release_dates"
        val genres = d.optJSONArray("genres")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it)?.optString("name")?.lowercase() } }.orEmpty()
        val ka = d.optJSONObject("keywords")?.optJSONArray(if (tv) "results" else "keywords")
        val keywords = (0 until (ka?.length() ?: 0)).mapNotNull { ka!!.optJSONObject(it)?.optString("name")?.lowercase() }.take(20)
        val year = (if (tv) d.optString("first_air_date") else d.optString("release_date")).take(4)
        val seasons = JSONObject(); val seasonDates = JSONObject()
        d.optJSONArray("seasons")?.let { a -> for (i in 0 until a.length()) { val s = a.optJSONObject(i) ?: continue; val n = s.optInt("season_number"); if (n > 0) { seasons.put(n.toString(), s.optInt("episode_count")); seasonDates.put(n.toString(), s.optString("air_date")) } } }
        // Who made it and who's in it: creators (a show) or the director (a film), and the top five billed.
        val people = ArrayList<String>()
        d.optJSONArray("created_by")?.let { a -> for (i in 0 until a.length()) a.optJSONObject(i)?.optString("name")?.takeIf { it.isNotEmpty() }?.let { people += it } }
        val makers = ArrayList(people)
        // A show's directors of at least half its episodes (Jason Hehir on The Last Dance).
        if (tv) d.optJSONObject("aggregate_credits")?.optJSONArray("crew")?.let { a ->
            val half = maxOf(1, (d.optInt("number_of_episodes") + 1) / 2)
            for (i in 0 until a.length()) { val c = a.optJSONObject(i) ?: continue; val jobs = c.optJSONArray("jobs") ?: continue
                if ((0 until jobs.length()).any { j -> jobs.optJSONObject(j)?.let { it.optString("job") == "Director" && it.optInt("episode_count") >= half } == true }) makers += c.optString("name") }
        }
        d.optJSONObject("credits")?.let { cr ->
            cr.optJSONArray("crew")?.let { a -> for (i in 0 until a.length()) a.optJSONObject(i)?.takeIf { it.optString("job") == "Director" }?.optString("name")?.let { people += it; if (!tv) makers += it } }
            cr.optJSONArray("cast")?.let { a -> for (i in 0 until minOf(5, a.length())) a.optJSONObject(i)?.optString("name")?.takeIf { it.isNotEmpty() }?.let { people += it } }
        }
        return JSONObject().put("g", org.json.JSONArray(genres)).put("k", org.json.JSONArray(keywords)).put("y", year).put("s", seasons)
            .put("d", if (tv) d.optString("first_air_date") else d.optString("release_date")).put("sa", seasonDates)
            .put("va", d.optDouble("vote_average", 0.0)).put("p", org.json.JSONArray(people.distinct().take(8)))
            .put("rt", if (tv) (d.optJSONArray("episode_run_time")?.optInt(0) ?: 0).let { if (it > 0) it else d.optJSONObject("last_episode_to_air")?.optInt("runtime") ?: 0 } else d.optInt("runtime"))
            .put("ol", d.optString("original_language"))
            .put("n", d.optString(if (tv) "name" else "title")).put("ov", d.optString("overview").take(500)).put("mk", org.json.JSONArray(makers.distinct().take(4)))
            .put("ct", d.optJSONObject(ages)?.let { runCatching { AgeRatings.pick(it, tv, "GB") }.getOrNull() }.orEmpty())
            .put("v", 5)
            .put("at", System.currentTimeMillis()).toString()
    }

    class Ref(val id: String, val type: String, val name: String, val year: String)

    /** Blocking: a title by its TMDB id, its facts kept under its IMDb id; null when it has none. */
    fun byTmdb(tmdbKey: String, tv: Boolean, tmdb: String): Ref? {
        val d = WhereToWatch.get(tmdbKey, "/" + (if (tv) "tv" else "movie") + "/" + tmdb + asked(tv))
        val id = d.optJSONObject("external_ids")?.optString("imdb_id")?.takeIf { it.startsWith("tt") } ?: return null
        if ((known(id)?.v ?: 0) < 5) Platform.storage.edit(STORE, mapOf(id to made(d, tv)))
        return Ref(id, if (tv) "series" else "movie", d.optString(if (tv) "name" else "title"), d.optString(if (tv) "first_air_date" else "release_date").take(4))
    }

    /** Blocking: [run] on each of [items], a few at a time (TMDB allows plenty, not everything at once); what worked, in order. */
    fun <T, R : Any> several(items: List<T>, run: (T) -> R?): List<R> {
        if (items.isEmpty()) return emptyList()
        val pool = java.util.concurrent.Executors.newFixedThreadPool(5)
        try { return items.map { t -> pool.submit(java.util.concurrent.Callable { runCatching { run(t) }.getOrNull() }) }.mapNotNull { runCatching { it.get() }.getOrNull() } }
        finally { pool.shutdown() }
    }

    /** Blocking: every one of [titles] with all its facts, a few at a time. */
    fun fetchAll(tmdbKey: String, titles: List<Pair<String, String>>) {
        val todo = titles.filter { it.first.startsWith("tt") && (known(it.first)?.v ?: 0) < 5 }.distinctBy { it.first }
        several(todo.chunked(5)) { fetch(tmdbKey, it, max = 5, full = true) }
    }
}

/**
 * Fixed kinds of title, from genres and keywords alone: the same title is always the same kind.
 * Your groups, and Your habits' "what you watch", are counted in these.
 */
object Kinds {
    val LINES = mapOf(
        "Sports documentaries" to "Real athletes, teams and races, behind the scenes.",
        "Documentaries" to "True stories and real people.",
        "Reality TV" to "Real lives, real drama.",
        "Talk shows" to "Hosts, guests and chat.",
        "Family & kids" to "Made for children and families.",
        "Animation" to "Drawn and animated stories.",
        "Superhero" to "Capes, powers and comic-book worlds.",
        "Crime & mystery" to "Crimes, cases and the people behind them.",
        "Comedy" to "Shows and films to laugh at.",
        "Sci-fi & fantasy" to "Other worlds, futures and magic.",
        "Thrillers & horror" to "Tension, scares and suspense.",
        "Action & adventure" to "Big action, chases and quests.",
        "Drama" to "Character stories and serious drama.",
        "Other" to "Everything else.",
    )

    private val SPORT = Regex("\\b(sport|sports|football|soccer|basketball|nba|nfl|formula 1|formula one|f1|racing|tennis|boxing|athlete|golf|cricket|olympic|rugby|baseball|ufc|wrestling|cycling)\\b")
    private val HERO = Regex("\\b(superhero|super hero|marvel|dc comics|based on comic|mutant|superpower|super power|avengers|x-men|spider-man|batman|superman)\\b")

    /** The kind of a title with these [genres] (lower case) and [words] (keywords, descriptive words). */
    fun of(genres: List<String>, words: List<String>): String {
        val g = genres.map { it.lowercase() }.toSet()
        val w = words.joinToString(" ").lowercase()
        fun has(vararg n: String) = n.any { it in g }
        return when {
            has("documentary") -> if (SPORT.containsMatchIn(w)) "Sports documentaries" else "Documentaries"
            has("talk") -> "Talk shows"
            has("reality") -> if (SPORT.containsMatchIn(w)) "Sports documentaries" else "Reality TV"
            // Made for children: TMDB's Family or Kids, unless it's also crime or drama (a family drama is a drama).
            has("family", "kids") && !has("crime", "drama", "documentary", "war") -> "Family & kids"
            has("animation") -> "Animation"
            HERO.containsMatchIn(w) -> "Superhero"
            has("crime", "mystery") -> "Crime & mystery"
            has("comedy") -> "Comedy"
            has("science fiction", "fantasy", "sci-fi & fantasy", "sci-fi") -> "Sci-fi & fantasy"
            has("horror", "thriller") -> "Thrillers & horror"
            has("action", "adventure", "action & adventure", "war", "war & politics", "western") -> "Action & adventure"
            has("drama", "family", "romance", "history", "music", "soap") -> "Drama"
            else -> "Other"
        }
    }

    /** A title's kind, from what's known of it; null until its facts (or descriptive words) are known. */
    fun of(id: String): String? {
        val f = Facts.known(id)
        val tags = Flavour.known(id).orEmpty()
        if (f == null && tags.isEmpty()) return null
        return of(f?.genres ?: tags, (f?.keywords.orEmpty() + tags))
    }
}
