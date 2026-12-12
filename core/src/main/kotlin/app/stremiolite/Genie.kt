package app.stremiolite

import org.json.JSONArray
import org.json.JSONObject

/**
 * The Genie: think of a title you love, and it guesses it from yes/no questions, the way Akinator does.
 *
 * It guesses from a pool of well-known films and shows (TMDB's most voted, and this week's trending;
 * about 500, kept a week on the device). Every title starts equally likely; each answer (yes, probably,
 * don't know, probably not, no) makes the ones that fit more likely and the rest less, so one wrong
 * answer doesn't end it. Each question is the one that splits what's still likely closest to half and
 * half. Once a few titles hold most of the chance, it looks up who's in them and can ask about people.
 * It guesses when one title is clearly ahead.
 */
object Genie {
    class Cand(val tmdb: String, val tv: Boolean, val name: String, val year: Int, val genres: Set<Int>, val lang: String,
               val countries: Set<String>, val votes: Int)

    private const val STORE = "genie"
    @Volatile private var pool: List<Cand>? = null

    // ---- the pool --------------------------------------------------------------------------------

    /** Blocking: the pool (from the device if under a week old, else TMDB: about 26 calls). */
    fun pool(key: String): List<Cand> {
        pool?.let { return it }
        stored()?.let { pool = it; return it }
        val out = LinkedHashMap<String, Cand>()
        fun take(path: String, tv: Boolean?) {
            val a = runCatching { WhereToWatch.get(key, path).optJSONArray("results") }.getOrNull() ?: return
            (0 until a.length()).mapNotNull { a.optJSONObject(it) }.filter { !it.optBoolean("adult") }.forEach { o ->
                val mt = o.optString("media_type")
                if (mt.isNotEmpty() && mt != "tv" && mt != "movie") return@forEach
                val isTv = tv ?: (mt == "tv")
                val name = o.optString(if (isTv) "name" else "title")
                if (name.isBlank()) return@forEach
                val g = o.optJSONArray("genre_ids")?.let { x -> (0 until x.length()).map { x.optInt(it) }.toSet() }.orEmpty()
                val c = o.optJSONArray("origin_country")?.let { x -> (0 until x.length()).map { x.optString(it) }.toSet() }.orEmpty()
                val k = (if (isTv) "tv:" else "movie:") + o.optLong("id")
                if (k !in out) out[k] = Cand(o.optLong("id").toString(), isTv, name,
                    o.optString(if (isTv) "first_air_date" else "release_date").take(4).toIntOrNull() ?: 0, g, o.optString("original_language"), c, o.optInt("vote_count"))
            }
        }
        for (p in 1..12) take("/discover/movie?sort_by=vote_count.desc&page=$p", false)
        for (p in 1..12) take("/discover/tv?sort_by=vote_count.desc&page=$p", true)
        take("/trending/all/week", null)
        take("/trending/all/week?page=2", null)
        val list = out.values.toList()
        if (list.size > 50) { pool = list; store(list) }
        return list
    }

    private fun store(list: List<Cand>) = runCatching {
        val a = JSONArray()
        list.forEach { c ->
            a.put(JSONObject().put("t", c.tmdb).put("v", c.tv).put("n", c.name).put("y", c.year).put("g", JSONArray(c.genres.toList()))
                .put("l", c.lang).put("c", JSONArray(c.countries.toList())).put("o", c.votes))
        }
        Platform.storage.edit(STORE, mapOf("pool" to JSONObject().put("at", System.currentTimeMillis()).put("items", a).toString()))
    }

    private fun stored(): List<Cand>? = runCatching {
        val o = JSONObject(Platform.storage.get(STORE, "pool") ?: return null)
        if (System.currentTimeMillis() - o.getLong("at") > 7 * 86_400_000L) return null
        val a = o.getJSONArray("items")
        (0 until a.length()).map { i ->
            val x = a.getJSONObject(i)
            fun ints(k: String) = x.optJSONArray(k)?.let { y -> (0 until y.length()).map { y.optInt(it) }.toSet() }.orEmpty()
            fun strs(k: String) = x.optJSONArray(k)?.let { y -> (0 until y.length()).map { y.optString(it) }.toSet() }.orEmpty()
            Cand(x.optString("t"), x.optBoolean("v"), x.optString("n"), x.optInt("y"), ints("g"), x.optString("l"), strs("c"), x.optInt("o"))
        }
    }.getOrNull()

    /** Blocking: who's in a title (six of the cast), for the last questions. */
    fun cast(key: String, c: Cand): List<String> = runCatching {
        val o = WhereToWatch.get(key, "/" + (if (c.tv) "tv" else "movie") + "/" + c.tmdb + "/credits")
        o.optJSONArray("cast")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it)?.optString("name") } }.orEmpty().take(6)
    }.getOrDefault(emptyList())

    // ---- the questions -------------------------------------------------------------------------------

    /** A question: its words, and whether it's true of a title (null: not known, e.g. a film's country). */
    class Q(val key: String, val text: String, val test: (Cand) -> Boolean?)

    private fun g(vararg ids: Int): (Cand) -> Boolean? = { c -> ids.any { it in c.genres } }

    val QUESTIONS = listOf(
        Q("tv", "Is it a TV show (not a film)?") { it.tv },
        Q("comedy", "Is it a comedy?", g(35)),
        Q("drama", "Is it a drama?", g(18)),
        Q("crime", "Is it about crime?", g(80)),
        Q("action", "Is it action or adventure?", g(28, 12, 10759)),
        Q("scifi", "Is it sci-fi or fantasy?", g(878, 14, 10765)),
        Q("animated", "Is it animated?", g(16)),
        Q("thriller", "Is it a thriller?", g(53)),
        Q("horror", "Is it horror?", g(27)),
        Q("romance", "Is there a lot of romance in it?", g(10749)),
        Q("family", "Is it made for families or children?", g(10751, 10762)),
        Q("doc", "Is it a documentary?", g(99)),
        Q("reality", "Is it reality TV?", g(10764)),
        Q("mystery", "Is it a mystery?", g(9648)),
        Q("war", "Is it about war or politics?", g(10752, 10768)),
        Q("history", "Is it based on history?", g(36)),
        Q("english", "Is it in English?") { it.lang == "en" },
        Q("british", "Is it British?") { c -> if (c.tv || c.countries.isNotEmpty()) "GB" in c.countries else null },
        Q("american", "Is it American?") { c -> if (c.tv || c.countries.isNotEmpty()) "US" in c.countries else null },
        Q("pre1990", "Did it come out before 1990?") { it.year in 1..1989 },
        Q("pre2000", "Did it come out before 2000?") { it.year in 1..1999 },
        Q("pre2010", "Did it come out before 2010?") { it.year in 1..2009 },
        Q("since2015", "Did it come out in 2015 or later?") { it.year >= 2015 },
        Q("since2020", "Did it come out in 2020 or later?") { it.year >= 2020 },
        Q("famous", "Is it one of the most famous ever, known by nearly everyone?") { it.votes >= 15_000 },
    )

    const val YES = "yes"; const val PROBABLY = "probably"; const val DUNNO = "dunno"; const val PROBABLY_NOT = "probably not"; const val NO = "no"

    private fun fits(a: String, truth: Boolean?): Double {
        if (truth == null || a == DUNNO) return 1.0
        val p = when (a) { YES -> 0.92; PROBABLY -> 0.7; PROBABLY_NOT -> 0.3; else -> 0.08 }
        return if (truth) p else 1 - p
    }

    /** A round in progress. */
    class Round(val all: List<Cand>) {
        val weight = DoubleArray(all.size) { 1.0 + kotlin.math.ln(1.0 + all[it].votes) / 10 }   // a little start for the well known
        val asked = LinkedHashMap<String, String>()     // question key → answer
        val ruledOut = HashSet<Int>()
        val people = HashMap<Int, List<String>>()       // cast of the leaders, once looked up
        private val idx = java.util.IdentityHashMap<Cand, Int>().apply { all.forEachIndexed { i, c -> put(c, i) } }
        var guesses = 0

        fun total() = weight.sum()
        fun leaders(n: Int) = weight.indices.filter { it !in ruledOut }.sortedByDescending { weight[it] }.take(n)
        fun share(i: Int) = weight[i] / total().coerceAtLeast(1e-12)

        fun answer(q: Q, a: String) {
            asked[q.key] = a
            for (i in all.indices) weight[i] *= fits(a, q.test(all[i]))
        }

        /** The question that best splits what's still likely (people questions once their cast is known). */
        fun next(): Q? {
            val t = total()
            val qs = QUESTIONS.filter { it.key !in asked } + people.values.flatten().distinct().map { name ->
                Q("p:$name", "Is $name in it?") { c -> people[idx[c]]?.let { name in it } }
            }.filter { it.key !in asked }
            return qs.minByOrNull { q ->
                var yes = 0.0; var known = 0.0
                for (i in all.indices) {
                    if (i in ruledOut) continue
                    val v = q.test(all[i]) ?: continue
                    known += weight[i]; if (v) yes += weight[i]
                }
                if (known < t * 0.3) 9.0 else kotlin.math.abs(yes / known - 0.5) + (1 - known / t) * 0.3
            }
        }

        /** Ready to guess: one title clearly ahead, or many questions asked. */
        fun ready(): Int? {
            val l = leaders(2)
            if (l.isEmpty()) return null
            val a = share(l[0]); val b = if (l.size > 1) share(l[1]) else 0.0
            return if ((a > 0.55 && a > b * 3) || asked.size >= 22 + guesses * 3) l[0] else null
        }

        fun wrong(i: Int) { ruledOut += i; weight[i] = 0.0; guesses++ }

        /** Whether it's time to look up who's in the leaders. */
        fun wantsPeople() = people.isEmpty() && leaders(8).sumOf { share(it) } > 0.7 && asked.size >= 8
    }
}
