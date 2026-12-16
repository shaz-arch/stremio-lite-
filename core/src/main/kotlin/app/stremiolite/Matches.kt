package app.stremiolite

import org.json.JSONArray
import org.json.JSONObject

/**
 * Matches: titles that match a few of your ranked titles, built to not be wrong rather than to be clever.
 *
 * 1. Candidates come only from facts, never from Gemini's memory: TMDB's recommendations and "similar",
 *    the same series (collection), other work by the same director, creator or writer, the same lead
 *    actors, and titles sharing the picked titles' themes (TMDB keywords).
 * 2. Each candidate's own details are fetched and compared with each picked title. It's kept only with
 *    at least two separate facts in common (a shared person, a shared series, TMDB's recommendation,
 *    two or more shared themes), and a shared genre unless it's the same series or the same creator.
 *    Genre alone never counts.
 * 3. Gemini, when there's a key, only judges that list: it's told what each title is about (so a title
 *    newer than Gemini's knowledge isn't a blind guess), can only take titles out, never add one, and
 *    says what connects each one. If Gemini doesn't answer, the facts stand on their own.
 *
 * Each match carries the facts that link it ([Match.reasons]) and a strength worked out from them
 * ([Match.percent]), never a number Gemini made up. [modern]: only titles from the last eight years.
 */
object Matches {
    /** A title you ranked: its id ("tt…" or "tmdb:…"), type ("movie"/"series"), name, year and score out of 10. */
    class Seed(val id: String, val type: String, val name: String, val year: String, val score: Double)

    /** [percent]: how strong the facts linking it are (70 and over: a strong match). [reasons]: those facts, in words. */
    class Match(val id: String, val type: String, val name: String, val year: String, val percent: Int, val thread: String,
                val reasons: List<String> = emptyList(),
                /** TMDB genres, when it was just found (not kept): for the litmus tests. */
                val genres: Set<Int> = emptySet())

    /** The least a match needs to be shown at all, in points (see [link]). */
    const val SHOW_FROM = 4.0
    /** Points for a strong match. */
    const val STRONG_FROM = 7.0
    private const val MAX = 12

    // ---- kept answers ----------------------------------------------------------------------------

    // Kept three days per question (the same titles at the same scores, modern or not). "v2": answers
    // from the old Gemini-only way aren't used again.
    private const val STORE = "matches"
    private fun sig(seeds: List<Seed>, modern: Boolean) =
        "v7|" + (seeds.sortedBy { it.id }.joinToString("|") { it.id + "=" + it.score } + "|m=" + modern + "|a=" + about.hashCode()).hashCode()

    fun kept(seeds: List<Seed>, modern: Boolean, exclude: Set<String>): List<Match>? = runCatching {
        val o = JSONObject(Platform.storage.get(STORE, sig(seeds, modern)) ?: return null)
        if (System.currentTimeMillis() - o.optLong("at") > 3 * 86_400_000L) return null
        read(o.getJSONArray("m")).filter { it.id !in exclude }
    }.getOrNull()

    /** [list] as JSON, for keeping (here and in Modern's groups). */
    fun write(list: List<Match>): JSONArray {
        val a = JSONArray()
        for (m in list) {
            val r = JSONArray(); m.reasons.forEach { r.put(it) }
            a.put(JSONObject().put("id", m.id).put("type", m.type).put("name", m.name).put("year", m.year)
                .put("percent", m.percent).put("thread", m.thread).put("reasons", r))
        }
        return a
    }

    fun read(a: JSONArray): List<Match> = (0 until a.length()).mapNotNull { a.optJSONObject(it) }.map { o ->
        val r = o.optJSONArray("reasons")
        Match(o.optString("id"), o.optString("type"), o.optString("name"), o.optString("year"), o.optInt("percent"), o.optString("thread"),
            if (r == null) emptyList() else (0 until r.length()).map { r.optString(it) }.filter { it.isNotBlank() })
    }

    /**
     * Blocking: matches for [seeds] (needs a TMDB key; [gemini] is optional and only takes titles out).
     * [exclude]: ids you've watched or ranked, never suggested.
     */
    fun find(gemini: String, tmdb: String, seeds: List<Seed>, modern: Boolean, exclude: Set<String>): List<Match> {
        if (tmdb.isBlank() || seeds.isEmpty()) return emptyList()
        kept(seeds, modern, exclude)?.let { return it }
        lastAsked = false
        val list = runCatching { build(gemini, tmdb, seeds, modern, exclude) }
            .onFailure { DebugLog.add("Matches: failed (${it.javaClass.simpleName}: ${it.message})") }.getOrNull() ?: return emptyList()
        if (list.isNotEmpty()) runCatching {
            // Made without Gemini (busy, not missing): kept an hour, then asked again.
            val at = System.currentTimeMillis() - (if (gemini.isNotBlank() && !lastAsked) 3 * 86_400_000L - 3_600_000L else 0L)
            Platform.storage.edit(STORE, mapOf(sig(seeds, modern) to JSONObject().put("at", at).put("m", write(list)).toString()))
        }
        return list
    }

    /** Blocking: a list made now, nothing kept or reused (the litmus tests). */
    fun fresh(gemini: String, tmdb: String, seeds: List<Seed>, modern: Boolean): List<Match> = build(gemini, tmdb, seeds, modern, emptySet())

    // ---- facts about a title ---------------------------------------------------------------------

    internal class Person(val id: Long, val name: String, val role: String)

    /** What TMDB says about one title, as far as matching needs it. [key]: "movie:123" or "tv:123". */
    internal class Facts(
        val kind: String, val tmdb: Long, val name: String, val year: String, val overview: String,
        val genres: Set<Int>, val genreNames: List<String>,
        /** Director, creator, writer, novel: the people behind it. */
        val makers: List<Person>,
        /** Top-billed cast, lead first. */
        val cast: List<Person>,
        val keywords: Map<Long, String>,
        val collection: Long, val collectionName: String,
        /** TMDB's recommendations and "similar" for it, as keys, best first. */
        val recs: List<String>, val similar: List<String>,
        val imdb: String, val votes: Int,
    ) {
        val key get() = "$kind:$tmdb"
        /** The id the app and your history use. */
        val appId get() = imdb.ifEmpty { "tmdb:$tmdb" }
        val appType get() = if (kind == "tv") "series" else "movie"
    }

    /** TMDB's TV genres as their film ones, so a show and a film can share one. */
    private val TV_GENRES = mapOf(10759 to listOf(28, 12), 10765 to listOf(878, 14), 10768 to listOf(10752), 10762 to listOf(10751))
    internal fun genres(ids: List<Int>): Set<Int> = ids.flatMap { TV_GENRES[it] ?: listOf(it) }.toSet()

    /** Genres that say little about a title's feel on their own. */
    private const val DRAMA = 18
    /** Never suggested unless a picked title is one too (documentaries, talk shows, news, TV films). */
    private val ODD_GENRES = setOf(99, 10763, 10767, 10770)

    /** Keywords that say nothing about what a title is about. */
    private val EMPTY_WORDS = setOf("duringcreditsstinger", "aftercreditsstinger", "woman director", "sequel", "prequel", "remake",
        "reboot", "3d", "imax", "live action remake", "based on true story", "anime", "short film", "female protagonist", "male protagonist")

    private val MAKER_JOBS = mapOf("Director" to "director", "Screenplay" to "writer", "Writer" to "writer", "Novel" to "author", "Creator" to "creator")

    private fun yearOf(o: JSONObject) = o.optString("release_date").ifEmpty { o.optString("first_air_date") }.take(4)

    // Facts kept in memory while the app runs (groups share titles, and the same candidates come up again).
    private val factsKept = HashMap<String, Facts>()

    /** Blocking: one title's facts (one TMDB call, then kept). */
    private fun facts(key: String, kind: String, tmdbId: String): Facts {
        val k = "$kind:$tmdbId"
        synchronized(factsKept) { factsKept[k] }?.let { return it }
        return fetchFacts(key, kind, tmdbId).also { f -> synchronized(factsKept) { if (factsKept.size >= 400) factsKept.clear(); factsKept[k] = f } }
    }

    private fun fetchFacts(key: String, kind: String, tmdbId: String): Facts {
        val tv = kind == "tv"
        val o = WhereToWatch.get(key, "/$kind/$tmdbId?append_to_response=" +
            (if (tv) "aggregate_credits" else "credits") + ",keywords,recommendations,similar,external_ids")
        val gs = o.optJSONArray("genres")
        val genreIds = (0 until (gs?.length() ?: 0)).mapNotNull { gs!!.optJSONObject(it)?.optInt("id") }
        val genreNames = (0 until (gs?.length() ?: 0)).mapNotNull { gs!!.optJSONObject(it)?.optString("name") }
        val makers = ArrayList<Person>()
        if (tv) o.optJSONArray("created_by")?.let { a ->
            for (i in 0 until a.length()) a.optJSONObject(i)?.let { makers += Person(it.optLong("id"), it.optString("name"), "creator") }
        }
        val credits = o.optJSONObject(if (tv) "aggregate_credits" else "credits")
        if (!tv) credits?.optJSONArray("crew")?.let { a ->
            for (i in 0 until a.length()) a.optJSONObject(i)?.let { c ->
                MAKER_JOBS[c.optString("job")]?.let { role -> makers += Person(c.optLong("id"), c.optString("name"), role) }
            }
        }
        // A show's directors and writers of two or more episodes (Guy Ritchie on MobLand), the busiest first.
        if (tv) credits?.optJSONArray("crew")?.let { a ->
            val found = ArrayList<Pair<Person, Int>>()
            for (i in 0 until a.length()) a.optJSONObject(i)?.let { c ->
                val jobs = c.optJSONArray("jobs") ?: return@let
                for (j in 0 until jobs.length()) jobs.optJSONObject(j)?.let { job ->
                    val role = MAKER_JOBS[job.optString("job")]
                    if (role != null && role != "creator" && job.optInt("episode_count") >= 2)
                        found += Person(c.optLong("id"), c.optString("name"), role) to job.optInt("episode_count")
                }
            }
            found.sortedByDescending { it.second }.take(6).forEach { makers += it.first }
        }
        val cast = ArrayList<Person>()
        credits?.optJSONArray("cast")?.let { a ->
            val list = (0 until a.length()).mapNotNull { a.optJSONObject(it) }.sortedBy { it.optInt("order", 999) }
            // A show's cast: those in a good share of it, not one-episode guests.
            val most = list.maxOfOrNull { it.optInt("total_episode_count") } ?: 0
            list.filter { !tv || it.optInt("total_episode_count") * 4 >= most }.take(8)
                .forEach { cast += Person(it.optLong("id"), it.optString("name"), "cast") }
        }
        val kw = LinkedHashMap<Long, String>()
        o.optJSONObject("keywords")?.let { k ->
            val a = k.optJSONArray(if (tv) "results" else "keywords")
            if (a != null) for (i in 0 until a.length()) a.optJSONObject(i)?.let {
                // "london, england" reads as two themes in a list: just "london".
                val n = it.optString("name").lowercase().substringBefore(',').trim()
                if (n.isNotBlank() && n !in EMPTY_WORDS) kw[it.optLong("id")] = n
            }
        }
        fun keys(name: String) = o.optJSONObject(name)?.optJSONArray("results")?.let { a ->
            (0 until a.length()).mapNotNull { a.optJSONObject(it) }.filter { !it.optBoolean("adult") }.map { "$kind:" + it.optLong("id") }
        }.orEmpty()
        val coll = o.optJSONObject("belongs_to_collection")
        return Facts(kind, o.optLong("id"), o.optString(if (tv) "name" else "title"), yearOf(o), o.optString("overview"),
            genres(genreIds), genreNames, makers.distinctBy { it.id to it.role }, cast, kw,
            coll?.optLong("id") ?: 0L, coll?.optString("name").orEmpty().removeSuffix(" Collection").trim(),
            keys("recommendations"), keys("similar"),
            o.optJSONObject("external_ids")?.optString("imdb_id")?.takeIf { it.startsWith("tt") }.orEmpty(), o.optInt("vote_count"))
    }

    // ---- how a candidate links to a picked title -------------------------------------------------

    /** What links a candidate to one picked title: [points], the separate kinds of fact, and each in words. */
    internal class Link(val points: Double, val kinds: Set<String>, val reasons: List<String>, val genreShared: Boolean)

    /**
     * The facts [c] shares with [seed]. Pure (no network), so it can be checked on its own.
     * Points: same series 4; a shared director/creator 3 (writer or author 2), up to 5; a shared lead
     * actor 1.5, up to 3; TMDB recommending it 2.5 (in the top ten) or 1.5, or "similar" 1; shared
     * themes 0.75 each, up to 3; shared genres 0.5 each, up to 1.5.
     */
    internal fun link(seed: Facts, c: Facts, many: Boolean): Link {
        var pts = 0.0
        val kinds = LinkedHashSet<String>()
        val why = ArrayList<String>()
        val of = if (many) " (${seed.name})" else ""

        if (seed.collection != 0L && seed.collection == c.collection) {
            pts += 4; kinds += "series"; why += "Same series: " + seed.collectionName.ifEmpty { seed.name }
        }
        val makers = c.makers.filter { m -> seed.makers.any { it.id == m.id } }.distinctBy { it.id }
        if (makers.isNotEmpty()) {
            pts += makers.sumOf { if (it.role == "director" || it.role == "creator") 3.0 else 2.0 }.coerceAtMost(5.0)
            kinds += "maker"
            makers.take(2).forEach { m ->
                val role = seed.makers.first { it.id == m.id }.role
                why += "Same $role: ${m.name}"
            }
        }
        val leadIds = seed.cast.take(5).map { it.id }.toSet()
        val cast = c.cast.filter { it.id in leadIds }.distinctBy { it.id }
        if (cast.isNotEmpty()) {
            pts += (cast.size * 1.5).coerceAtMost(3.0); kinds += "cast"
            why += "Also stars " + cast.take(2).joinToString(" and ") { it.name }
        }
        val recAt = seed.recs.indexOf(c.key)
        if (recAt >= 0) {
            pts += if (recAt < 10) 2.5 else 1.5; kinds += "recommended"
            why += "Often watched by fans of ${seed.name}"
        } else if (c.key in seed.similar) {
            pts += 1.0; kinds += "recommended"
            why += "Listed as similar to ${seed.name}"
        }
        val themes = c.keywords.keys.filter { it in seed.keywords }.map { seed.keywords.getValue(it) }
        if (themes.isNotEmpty()) {
            pts += (themes.size * 0.75).coerceAtMost(3.0)
            // One shared theme is a hint; two or more is a fact.
            if (themes.size >= 2) { kinds += "themes"; why += "Both: " + themes.take(3).joinToString(", ") + of }
        }
        val sharedGenres = c.genres.intersect(seed.genres)
        // Drama counts only when it's all the picked title is.
        val meaningful = if (seed.genres == setOf(DRAMA)) sharedGenres else sharedGenres - DRAMA
        pts += (meaningful.size * 0.5).coerceAtMost(1.5)
        return Link(pts, kinds, why, meaningful.isNotEmpty())
    }

    private val FAMILIES = listOf(setOf(80, 53, 9648), setOf(28, 12, 10752, 37), setOf(878, 14), setOf(35, 10751), setOf(27, 53, 9648))
    /** The same genre (drama included) or genres of one family. */
    internal fun related(a: Set<Int>, b: Set<Int>) = (a intersect b).isNotEmpty() || FAMILIES.any { f -> a.any { it in f } && b.any { it in f } }

    /** Whether a link is enough to show: the same series, or two kinds of fact plus a shared genre (or the same maker). */
    internal fun passes(l: Link): Boolean =
        "series" in l.kinds || (l.kinds.size >= 2 && (l.genreShared || "maker" in l.kinds))

    /** A candidate scored against every picked title (the higher scores counting more), or null if it doesn't pass. */
    internal class Scored(val c: Facts, val points: Double, val reasons: List<String>)

    internal fun score(seeds: List<Pair<Facts, Double>>, c: Facts, proposed: Boolean = false): Scored? {
        val top = seeds.maxOf { it.second }.coerceAtLeast(0.1)
        val many = seeds.size > 1
        var pts = 0.0; var linked = 0
        val why = ArrayList<String>()
        for ((s, score) in seeds) {
            val l = link(s, c, many)
            // Suggested by Gemini for the same kind of story: one fact and a shared genre are enough (it still has to share something real).
            // Gemini's pick (it knows the feel) or TMDB's recommendation (what fans of it watch), with a genre in common,
            // is enough: the facts only check it's real and the right kind of thing. Anything else needs two facts.
            // Gemini's picks may cross genres: a related genre is enough for them (drama counts; crime, thriller and mystery are one family).
            val ok = passes(l) || (l.genreShared && (proposed || "recommended" in l.kinds)) || (proposed && related(s.genres, c.genres))
            if (!ok) continue
            linked++
            pts += l.points * (score / top)
            l.reasons.forEach { if (it !in why) why += it }
        }
        if (linked == 0) return null
        // Linked to several of the picked titles: what they have in common.
        pts += 1.5 * (linked - 1)
        val vouched = proposed || why.any { it.startsWith("Often watched") || it.startsWith("Listed as similar") }
        if (proposed) { pts += 3.0; why.add(0, "Gemini's pick for these") }
        if (!vouched && pts < SHOW_FROM) return null
        return Scored(c, pts, why)
    }

    private fun norm(s: String) = s.lowercase().replace(Regex("[^a-z0-9]+"), " ").trim()

    // ---- building the list -----------------------------------------------------------------------

    /** Whether the last build got Gemini's picks (one build at a time: groups are built one after another). */
    @Volatile private var lastAsked = false

    private class Cand(val kind: String, val tmdb: String, var prelim: Double)

    private fun build(gemini: String, tmdb: String, picked: List<Seed>, modern: Boolean, exclude: Set<String>): List<Match> {
        val thisYear = java.util.Calendar.getInstance().get(java.util.Calendar.YEAR)
        val pool = java.util.concurrent.Executors.newFixedThreadPool(10)
        val started = System.currentTimeMillis()
        try {
            // The picked titles' facts.
            val seedJobs = picked.take(6).map { s ->
                pool.submit(java.util.concurrent.Callable {
                    val tv = s.type == "series"
                    val id = WhereToWatch.tmdbId(tmdb, tv, s.id, "") ?: return@Callable null
                    runCatching { facts(tmdb, if (tv) "tv" else "movie", id) to s.score }.getOrNull()
                })
            }
            // Gemini, if there's a key, also proposes titles (good at the feel a group shares); each is then checked
            // against the facts like any other, so it can't add one that shares nothing real.
            val proposals: java.util.concurrent.Future<List<Pair<String, Long>>>? = if (gemini.isBlank()) null
                else pool.submit(java.util.concurrent.Callable<List<Pair<String, Long>>> { runCatching { propose(gemini, tmdb, picked, modern) }.getOrDefault(emptyList()) })
            val seeds = seedJobs.mapNotNull { it.get() }
            if (seeds.isEmpty()) { DebugLog.add("Matches: TMDB didn't know " + picked.joinToString(", ") { it.name }); return emptyList() }
            val seedKeys = seeds.map { it.first.key }.toSet()
            val seedGenres = seeds.flatMap { it.first.genres }.toSet()

            // Candidates, from facts only.
            val cands = LinkedHashMap<String, Cand>()
            fun add(kind: String, id: Long, weight: Double) {
                if (id <= 0) return
                val k = "$kind:$id"
                if (k in seedKeys) return
                val c = cands[k]
                if (c == null) cands[k] = Cand(kind, id.toString(), weight) else c.prelim += weight
            }
            val more = ArrayList<java.util.concurrent.Future<List<Pair<Pair<String, Long>, Double>>>>()
            for ((f, _) in seeds) {
                f.recs.take(20).forEachIndexed { i, k -> add(k.substringBefore(':'), k.substringAfter(':').toLong(), 3.0 - i * 0.1) }
                f.similar.take(10).forEach { k -> add(k.substringBefore(':'), k.substringAfter(':').toLong(), 1.0) }
                if (f.collection != 0L) more += pool.submit(java.util.concurrent.Callable {
                    runCatching {
                        val a = WhereToWatch.get(tmdb, "/collection/${f.collection}").optJSONArray("parts") ?: JSONArray()
                        (0 until a.length()).mapNotNull { a.optJSONObject(it) }.map { ("movie" to it.optLong("id")) to 3.0 }
                    }.getOrDefault(emptyList())
                })
                // The people behind it and its leads: their other work.
                // (For one or two titles; a group has Gemini and the recommendations for that, and it's the slow part.)
                val people = if (seeds.size > 2) emptyList() else f.makers.filter { it.role == "director" || it.role == "creator" }.take(2) +
                    f.makers.filter { it.role == "writer" || it.role == "author" }.take(1) + f.cast.take(2)
                for (p in people.distinctBy { it.id }) more += pool.submit(java.util.concurrent.Callable {
                    runCatching { worksOf(tmdb, p) }.getOrDefault(emptyList())
                })
                // Titles about the same things.
                if (f.keywords.isNotEmpty()) more += pool.submit(java.util.concurrent.Callable {
                    runCatching {
                        val ids = f.keywords.keys.take(6).joinToString("|")
                        val a = WhereToWatch.get(tmdb, "/discover/${f.kind}?with_keywords=$ids&sort_by=vote_count.desc&include_adult=false")
                            .optJSONArray("results") ?: JSONArray()
                        (0 until a.length()).mapNotNull { a.optJSONObject(it) }.take(20).map { (f.kind to it.optLong("id")) to 0.8 }
                    }.getOrDefault(emptyList())
                })
            }
            for (job in more) runCatching { job.get() }.getOrNull()?.forEach { (k, w) -> add(k.first, k.second, w) }
            val proposed = HashSet<String>()
            proposals?.let { p -> runCatching { p.get() }.getOrNull()?.also { lastAsked = it.isNotEmpty() }?.forEach { (kind, id) -> add(kind, id, 6.0); proposed += "$kind:$id" } }
            // What every picked title is (all animated, all documentaries): a match has to be that too.
            val form = setOf(16, 99)
            val mustBe = seeds.map { it.first.genres intersect form }.reduce { a, b -> a intersect b }

            // The likeliest, in detail, each compared with every picked title.
            val shortlist = cands.values.filter { "${it.kind}:${it.tmdb}" in proposed } +
                cands.values.filter { "${it.kind}:${it.tmdb}" !in proposed }.sortedByDescending { it.prelim }.take(24)
            val detailed = shortlist.map { c -> pool.submit(java.util.concurrent.Callable { runCatching { facts(tmdb, c.kind, c.tmdb) }.getOrNull() }) }
                .mapNotNull { runCatching { it.get() }.getOrNull() }
            val minYear = thisYear - 8
            val out = LinkedHashMap<String, Int>()
            // What happened to each of Gemini's picks (for the litmus tests).
            val trace = LinkedHashMap<String, String>()
            detailed.filter { it.key in proposed }.forEach { trace[it.key] = it.name + " (${it.year})" }
            fun drop(c: Facts, why: String) {
                out[why] = (out[why] ?: 0) + 1
                if (c.key in proposed) trace[c.key] = c.name + " (${c.year}): left out, " +
                    (if (why == "too little in common") "no genre in common (it's " + c.genreNames.joinToString(", ") + ")" else why)
            }
            val scored = detailed.mapNotNull { c ->
                when {
                    c.appId in exclude || c.key in seedKeys -> { drop(c, "seen"); null }
                    modern && (c.year.toIntOrNull() ?: thisYear) < minYear -> { drop(c, "older"); null }
                    (c.genres intersect ODD_GENRES).any { it !in seedGenres } || !mustBe.all { it in c.genres } -> { drop(c, "wrong kind"); null }
                    // Barely seen titles (not new ones, which haven't had the chance) don't have the facts to trust.
                    c.votes < 30 && (c.year.toIntOrNull() ?: thisYear) < thisYear - 1 -> { drop(c, "barely seen"); null }
                    else -> score(seeds, c, c.key in proposed) ?: run { drop(c, "too little in common"); null }
                }
            }.sortedByDescending { it.points }
                // One title per series (a sequel shares everything with the original, so it would fill the list). A title named
                // after a starting title (The Godfather Coda) counts as its series even when TMDB doesn't list it in one.
                .let { list ->
                    val names = seeds.map { norm(it.first.name) }.filter { it.length >= 5 }
                    val seedColl = seeds.filter { it.first.collection != 0L }.associate { it.first.collection to norm(it.first.name) }
                    val seen = HashSet<String>()
                    list.filter { sc ->
                        val n = norm(sc.c.name)
                        val key = names.firstOrNull { n.startsWith(it) }?.let { "n$it" } ?: seedColl[sc.c.collection]?.let { "n$it" }
                            ?: (if (sc.c.collection != 0L) "c" + sc.c.collection else null)
                        (key == null || seen.add(key)).also { kept -> if (!kept && sc.c.key in proposed) trace[sc.c.key] = sc.c.name + ": left out, same series as one above" }
                    }
                }
                // Fair shares: titles both Gemini and TMDB's facts back first, then Gemini's and TMDB's taking turns, so
                // neither side's best can be pushed below the cut by the other's.
                .let { list ->
                    val gem = { sc: Scored -> sc.c.key in proposed }
                    val both = list.filter { gem(it) && it.reasons.size > 1 }
                    val g = ArrayDeque(list.filter { gem(it) && it.reasons.size <= 1 })
                    val t = ArrayDeque(list.filter { !gem(it) })
                    val out = ArrayList(both)
                    while (g.isNotEmpty() || t.isNotEmpty()) { g.removeFirstOrNull()?.let { out += it }; t.removeFirstOrNull()?.let { out += it } }
                    out
                }
                .take(20)
            val fromGemini = scored.count { it.c.key in proposed }
            DebugLog.add("Matches: " + picked.joinToString(", ") { it.name } + " · ${detailed.size} checked, ${scored.size} kept " +
                "(${fromGemini} Gemini's, ${scored.size - fromGemini} TMDB's)" +
                (if (out.isEmpty()) "" else "; left out: " + out.entries.joinToString(", ") { "${it.value} ${it.key}" }) +
                (if (gemini.isNotBlank() && proposed.isEmpty()) "; Gemini didn't answer" else ""))

            // No second Gemini pass to judge the list: it was the slow part, often didn't answer, and took out good
            // titles. The facts decide, and Gemini's own proposals already carry its judgement.
            val judged = scored.map { it to "" }
            scored.forEachIndexed { i, sc ->
                if (sc.c.key in proposed) trace[sc.c.key] = sc.c.name + " (${sc.c.year}): " + (if (i < MAX) "shown, ${i + 1} of $MAX" else "kept but below the $MAX shown (${i + 1})")
            }
            lastTrace = proposeMissed + trace.values.toList()
            DebugLog.add("Matches: done in " + ((System.currentTimeMillis() - started) / 100) / 10.0 + " s")
            return judged.take(MAX).map { (s, thread) ->
                Match(s.c.appId, s.c.appType, s.c.name, s.c.year, (s.points * 10).toInt().coerceIn(1, 99),
                    thread.ifBlank { s.reasons.firstOrNull().orEmpty() }, s.reasons, s.c.genres)
            }
        } finally {
            pool.shutdownNow()
        }
    }

    /** Blocking: a person's other titles in the same kind of part (directing, writing or leading), most watched first. */
    private fun worksOf(tmdb: String, p: Person): List<Pair<Pair<String, Long>, Double>> {
        val o = WhereToWatch.get(tmdb, "/person/${p.id}/combined_credits")
        val out = ArrayList<Pair<Pair<String, Long>, Double>>()
        fun take(a: JSONArray?, ok: (JSONObject) -> Boolean, weight: Double) {
            if (a == null) return
            (0 until a.length()).mapNotNull { a.optJSONObject(it) }
                .filter { !it.optBoolean("adult") && (it.optString("media_type") == "movie" || it.optString("media_type") == "tv") && ok(it) }
                .sortedByDescending { it.optInt("vote_count") }.take(8)
                .forEach { out += (it.optString("media_type") to it.optLong("id")) to weight }
        }
        if (p.role == "cast") take(o.optJSONArray("cast"), { c ->
            if (c.optString("media_type") == "tv") c.optInt("episode_count") >= 6 else c.optInt("order", 99) <= 2
        }, 0.7)
        else take(o.optJSONArray("crew"), { c -> c.optString("job") in MAKER_JOBS }, 1.2)
        return out
    }

    /**
     * Blocking: titles that might be like [seeds], from TMDB alone, likeliest first, as ("movie"/"tv", id): what
     * it recommends, the same makers' other work, and what's about the same specific things. Nothing is judged
     * here; whatever asks decides.
     */
    fun pool(tmdb: String, seeds: List<Seed>, modern: Boolean, max: Int = 90): List<Pair<String, String>> {
        val from = java.util.Calendar.getInstance().get(java.util.Calendar.YEAR) - 8
        val known = app.stremiolite.Facts.several(seeds) { s ->
            val tv = s.type == "series"
            WhereToWatch.tmdbId(tmdb, tv, s.id, "")?.let { facts(tmdb, if (tv) "tv" else "movie", it) }
        }
        val weights = LinkedHashMap<String, Double>()
        val skip = known.mapTo(HashSet()) { it.key }
        fun add(k: String, w: Double) { if (k !in skip && !k.endsWith(":0")) weights[k] = (weights[k] ?: 0.0) + w }
        known.forEach { f ->
            f.recs.take(20).forEachIndexed { i, k -> add(k, 3.0 - i * 0.1) }
            f.similar.take(10).forEach { add(it, 1.0) }
        }
        val jobs = ArrayList<() -> List<Pair<String, Double>>>()
        known.forEach { f ->
            f.makers.filter { it.role == "director" || it.role == "creator" }.distinctBy { it.id }.take(2).forEach { p ->
                jobs += { worksOf(tmdb, p).map { (k, w) -> "${k.first}:${k.second}" to w } }
            }
            val about = f.keywords.filter { (_, w) -> Alike.specific(w) && !Alike.setting(w) }.keys.take(6)
            // A documentary or an animation only leads to more of them.
            val form = listOf(99, 16).filter { it in f.genres }.joinToString(",")
            if (about.isNotEmpty()) jobs += {
                val o = WhereToWatch.get(tmdb, "/discover/${f.kind}?with_keywords=${about.joinToString("|")}&sort_by=vote_count.desc&include_adult=false" +
                    (if (form.isEmpty()) "" else "&with_genres=$form") +
                    (if (modern) "&" + (if (f.kind == "tv") "first_air_date" else "primary_release_date") + ".gte=$from-01-01" else ""))
                val a = o.optJSONArray("results") ?: JSONArray()
                (0 until a.length()).mapNotNull { a.optJSONObject(it) }.map { "${f.kind}:" + it.optLong("id") to 1.5 }
            }
        }
        app.stremiolite.Facts.several(jobs) { it() }.forEach { l -> l.forEach { (k, w) -> add(k, w) } }
        return weights.entries.sortedByDescending { it.value }.take(max).map { it.key.substringBefore(':') to it.key.substringAfter(':') }
    }

    // ---- Gemini: proposes (checked against the facts), then judges the list ---------------------------

    /** The Gemini model that last answered (the first one is often busy). */
    @Volatile private var goodModel: String? = null
    /** The last list's account of Gemini's picks, each with what became of it (the litmus tests show it). */
    @Volatile var lastTrace: List<String> = emptyList()
    @Volatile private var proposeMissed: List<String> = emptyList()
    /** What you've said about your taste (Your lists), told to Gemini with each question. Set by the app. */
    @Volatile var about: String = ""
    private var lastGeminiAt = 0L

    /** Blocking: Gemini's 12 titles for these picks, found on TMDB as (kind, id). */
    private fun propose(gemini: String, tmdb: String, picked: List<Seed>, modern: Boolean): List<Pair<String, Long>> {
        val thisYear = java.util.Calendar.getInstance().get(java.util.Calendar.YEAR)
        val list = picked.take(6).joinToString("\n") { "- ${it.name}" + (if (it.year.isNotBlank()) " (${it.year})" else "") + ": ${trim(it.score)}/10" }
        val prompt = "Someone scored these out of 10:\n$list\n\n" +
            "Suggest 12 films or TV shows they probably haven't seen that someone who loved these would love for the same deeper reason: " +
            "the same heart, kind of story, tone or feel. Think of the link a friend who has seen both would make, not just the same genre. " +
            "Every suggestion must connect directly to the titles above (the higher scores counting more). " +
            "Most should be close matches; a few may cross into other genres, eras or forms (animation or live action) when they share that same deeper appeal. " +
            "At most one title from any franchise; no sequels of the titles listed. " +
            (if (modern) "Only titles from ${thisYear - 8} onwards. " else "Any era. ") +
            (if (about.isNotBlank()) "\n\nPopular titles they didn't like (never suggest these, or titles liked mainly for what these have):\n$about\n\n" else "") +
            "Reply with only a JSON array of {\"title\", \"year\", \"type\": \"film\" or \"tv\"}."
        val body = JSONObject()
            .put("contents", JSONArray().put(JSONObject().put("parts", JSONArray().put(JSONObject().put("text", prompt)))))
            .put("generationConfig", JSONObject().put("responseMimeType", "application/json").put("temperature", 0.3))
        // Spaced out: asked in quick succession, the first model answers "too many" (429).
        synchronized(this) {
            val wait = lastGeminiAt + 4_000 - System.currentTimeMillis()
            if (wait > 0) Thread.sleep(wait)
            lastGeminiAt = System.currentTimeMillis()
        }
        var text: String? = null
        for (model in listOfNotNull(goodModel) + (AiSearch.MODELS - listOfNotNull(goodModel))) {
            val got = runCatching { Http.sendJson("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent", "POST", body.toString(), 25_000,
                mapOf("x-goog-api-key" to gemini.trim())) }.getOrNull()
            if (got != null && got.first in 200..299) { text = got.second; goodModel = model; break }
            if (model == goodModel) goodModel = null
            DebugLog.add("Matches: Gemini $model " + (got?.first?.toString() ?: "no answer"))
        }
        if (text == null) return emptyList()
        val out = JSONObject(text).getJSONArray("candidates").getJSONObject(0).getJSONObject("content").getJSONArray("parts").getJSONObject(0).getString("text")
        val a = JSONArray(out.trim().removePrefix("```json").removeSuffix("```").trim())
        val found = ArrayList<Pair<String, Long>>()
        val missed = ArrayList<String>()
        for (i in 0 until a.length()) {
            val o = a.optJSONObject(i) ?: continue
            val kind = if (o.optString("type") == "tv") "tv" else "movie"
            val q = java.net.URLEncoder.encode(o.optString("title"), "UTF-8")
            val y = o.optString("year").take(4)
            val hit = runCatching {
                WhereToWatch.get(tmdb, "/search/$kind?query=$q" + (if (y.isNotEmpty()) (if (kind == "tv") "&first_air_date_year=$y" else "&year=$y") else ""))
                    .optJSONArray("results")?.optJSONObject(0)?.optLong("id")
            }.getOrNull() ?: run { missed += o.optString("title") + " ($y): not found on TMDB"; null } ?: continue
            found += kind to hit
        }
        proposeMissed = missed
        DebugLog.add("Matches: Gemini proposed ${found.size}")
        return found
    }

    /**
     * The list as Gemini leaves it, each with what connects it (at most 10 words). Gemini can only take
     * titles out. Without a key, or if it doesn't answer, the list stands as the facts made it.
     */
    private fun judge(gemini: String, seeds: List<Pair<Facts, Double>>, list: List<Scored>): List<Pair<Scored, String>> {
        if (gemini.isBlank() || list.isEmpty()) return list.map { it to "" }
        fun about(f: Facts, max: Int) = f.overview.replace('\n', ' ').let { if (it.length > max) it.take(max).substringBeforeLast(' ') + "…" else it }
        val seedLines = seeds.joinToString("\n") { (f, score) ->
            "- ${f.name} (${f.year}), ${if (f.kind == "tv") "TV show" else "film"}, scored ${trim(score)}/10. " +
                "Genres: ${f.genreNames.joinToString(", ")}. " +
                (f.makers.take(2).joinToString(", ") { "${it.role} ${it.name}" }.let { if (it.isEmpty()) "" else "Made by: $it. " }) +
                (if (f.cast.isNotEmpty()) "Stars: " + f.cast.take(4).joinToString(", ") { it.name } + ". " else "") +
                (if (f.keywords.isNotEmpty()) "Themes: " + f.keywords.values.take(8).joinToString(", ") + ". " else "") +
                "About: " + about(f, 320)
        }
        val candLines = list.mapIndexed { i, s ->
            "${i + 1}. ${s.c.name} (${s.c.year}), ${if (s.c.kind == "tv") "TV show" else "film"}. Genres: ${s.c.genreNames.joinToString(", ")}. " +
                "Linked by: ${s.reasons.joinToString("; ")}. About: " + about(s.c, 200)
        }.joinToString("\n")
        val prompt = "Someone scored these out of 10:\n$seedLines\n\n" +
            "These titles were found because they share facts with them:\n$candLines\n\n" +
            "For each numbered title, decide whether someone who scored those titles that way would genuinely enjoy it " +
            "for the same reasons (the same kind of story, tone and audience), not just because a fact is shared. " +
            "Be strict: if unsure, say no. Judge from the details given here, which are more up to date than what you remember. " +
            "Reply with only a JSON array, one object per numbered title: {\"n\": number, \"keep\": true or false, " +
            "\"thread\": what connects it to the scored titles, at most 10 plain words}."
        val body = JSONObject()
            .put("contents", JSONArray().put(JSONObject().put("parts", JSONArray().put(JSONObject().put("text", prompt)))))
            .put("generationConfig", JSONObject().put("responseMimeType", "application/json").put("temperature", 0))
        // One model, the same each time (no falling back to lighter ones that judge differently).
        val model = AiSearch.MODELS.first()
        val a = runCatching {
            val (code, text) = Http.sendJson("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent", "POST", body.toString(), 60_000,
                mapOf("x-goog-api-key" to gemini.trim()))
            if (code !in 200..299) throw Http.HttpError(code)
            val out = JSONObject(text).getJSONArray("candidates").getJSONObject(0).getJSONObject("content").getJSONArray("parts").getJSONObject(0).getString("text")
            JSONArray(out.trim().removePrefix("```json").removeSuffix("```").trim())
        }.getOrNull()
        if (a == null) { DebugLog.add("Matches: Gemini didn't answer; showing the facts alone"); return list.map { it to "" } }
        val verdict = HashMap<Int, Pair<Boolean, String>>()
        for (i in 0 until a.length()) a.optJSONObject(i)?.let { o ->
            verdict[o.optInt("n")] = o.optBoolean("keep", false) to o.optString("thread").trim().removeSuffix(".")
        }
        // A title Gemini didn't answer for is left out (not being wrong comes first).
        val kept = list.mapIndexedNotNull { i, s -> verdict[i + 1]?.takeIf { it.first }?.let { s to it.second } }
        val out = list.filterIndexed { i, _ -> verdict[i + 1]?.first != true }
        if (out.isNotEmpty()) DebugLog.add("Matches: Gemini took out " + out.joinToString(", ") { it.c.name })
        return kept
    }

    private fun trim(d: Double) = if (d % 1.0 == 0.0) d.toInt().toString() else d.toString()
}
