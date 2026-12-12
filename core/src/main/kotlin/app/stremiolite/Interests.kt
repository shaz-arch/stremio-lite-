package app.stremiolite

/**
 * What you like things to be about, apart from how they feel: subjects (basketball, farming, crime
 * families, Dubai) and people (Jeremy Clarkson, Tom Hardy, Christopher Nolan). Found from the titles
 * you've shown you like (kept, liked, finished, binged, in your Basket): a subject or person in two or
 * more of them is an interest; so is the lead of one you clearly love. A new title with one of your
 * interests gets noticed ("with Jeremy Clarkson", "basketball · like The Last Dance"); your taste then
 * decides whether it's for you.
 */
object Interests {
    private const val STORE = "people"
    private const val KEEP = 1500

    /** A title's people, lead first (cast, then the director). */
    fun people(id: String): List<String>? = Platform.storage.get(STORE, id)?.split('|')?.filter { it.isNotEmpty() }

    /** Blocking: the people in [titles] not looked up yet, from TMDB (four of the cast and the director). How many. */
    fun fetch(tmdbKey: String, titles: List<Flavour.Title>): Int {
        val changes = LinkedHashMap<String, String?>()
        titles.filter { it.id.startsWith("tt") && people(it.id) == null }.forEach { t ->
            runCatching {
                val f = WhereToWatch.get(tmdbKey, "/find/${t.id}?external_source=imdb_id")
                val tv = t.type == "series"
                val hit = f.optJSONArray(if (tv) "tv_results" else "movie_results")?.optJSONObject(0)
                if (hit == null) { changes[t.id] = "-"; return@runCatching }
                val c = WhereToWatch.get(tmdbKey, "/" + (if (tv) "tv" else "movie") + "/" + hit.optLong("id") + "/credits")
                val cast = c.optJSONArray("cast")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it)?.optString("name") } }.orEmpty().take(4)
                val dir = c.optJSONArray("crew")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) }.firstOrNull { it.optString("job") == "Director" }?.optString("name") }
                val all = (cast + listOfNotNull(dir)).filter { it.isNotBlank() }.distinct().map { it.replace('|', '/') }
                changes[t.id] = all.joinToString("|").ifEmpty { "-" }
            }
        }
        val keys = Platform.storage.keys(STORE)
        if (keys.size + changes.size > KEEP) keys.take(keys.size + changes.size - KEEP).forEach { if (it !in changes) changes[it] = null }
        if (changes.isNotEmpty()) Platform.storage.edit(STORE, changes)
        return changes.size
    }

    class Interest(val name: String, val weight: Double, val titles: Int, val example: String, val person: Boolean)
    class Found(val subjects: List<Interest>, val people: List<Interest>) {
        val empty get() = subjects.isEmpty() && people.isEmpty()
    }

    /** Too broad to be an interest (a genre says how, not what about). */
    private val BROAD = setOf("drama", "comedy", "action", "thriller", "adventure", "family", "series", "sitcom", "film", "movie", "crime",
        "documentary", "animation", "romance", "mystery", "fantasy", "science fiction", "sci-fi", "horror", "reality", "kids", "talk", "news",
        "soap", "war", "western", "music", "history", "politics", "british", "american", "short episodes", "-")

    class Liked(val id: String, val name: String, val weight: Double)

    /** From [liked] titles (each with how clearly you like it), their [flavour] and [cast]. */
    fun find(liked: List<Liked>, flavour: (String) -> List<String>?, cast: (String) -> List<String>?): Found {
        class Tally(var w: Double = 0.0, var n: Int = 0, var best: Pair<String, Double>? = null, var lead: Double = 0.0)
        val subj = HashMap<String, Tally>()
        val ppl = HashMap<String, Tally>()
        liked.forEach { t ->
            flavour(t.id)?.map { it.lowercase().trim() }?.filter { it.length >= 3 && it !in BROAD }?.distinct()?.forEach { tag ->
                val x = subj.getOrPut(tag) { Tally() }
                x.w += t.weight; x.n++
                if (x.best == null || t.weight > x.best!!.second) x.best = t.name to t.weight
            }
            cast(t.id)?.forEachIndexed { i, p ->
                if (p == "-") return@forEachIndexed
                val x = ppl.getOrPut(p) { Tally() }
                x.w += t.weight; x.n++
                if (i == 0) x.lead = maxOf(x.lead, t.weight)
                if (x.best == null || t.weight > x.best!!.second) x.best = t.name to t.weight
            }
        }
        val subjects = subj.filter { it.value.n >= 2 }.map { (k, v) -> Interest(k, v.w, v.n, v.best!!.first, false) }.sortedByDescending { it.weight }.take(20)
        val people = ppl.filter { it.value.n >= 2 || it.value.lead >= 2.5 }.map { (k, v) -> Interest(k, v.w, v.n, v.best!!.first, true) }
            .sortedByDescending { it.weight }.take(20)
        return Found(subjects, people)
    }

    class Hit(val boost: Double, val why: String?)

    /** How much a new title's [tags] and [cast] meet your interests, and the reason to show. */
    fun hit(f: Found, tags: List<String>, cast: List<String>): Hit {
        if (f.empty) return Hit(0.0, null)
        val t = tags.map { it.lowercase().trim() }
        val people = f.people.filter { it.name in cast }.take(2)
        val subjects = f.subjects.filter { s -> t.any { it == s.name || it.contains(s.name) } }.take(2)
        val boost = 1.8 * people.size + 1.2 * subjects.size
        val why = people.firstOrNull()?.let { "with ${it.name}" } ?: subjects.firstOrNull()?.let { "${it.name} · like ${it.example}" }
        return Hit(boost, why)
    }
}
