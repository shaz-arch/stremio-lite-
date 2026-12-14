package app.stremiolite

import org.json.JSONArray
import org.json.JSONObject

/**
 * Threads: for a title you loved, the titles connected to it by what actually links them (the same
 * creator's world, the same heart under a different genre: The Gentlemen → MobLand, Cobra Kai → Avatar:
 * The Last Airbender), each with the thread in a few words. Gemini makes the connections (it knows
 * themes, creators and feel); recent and coming titles first. Without a Gemini key, TMDB's
 * recommendations stand in (with no thread). Kept a fortnight per title on the device.
 */
object Threads {
    private const val STORE = "threads"
    private const val DAYS = 14

    class Link(val id: String, val type: String, val name: String, val year: String, val thread: String)

    fun known(seedId: String): List<Link>? = runCatching {
        val o = JSONObject(Platform.storage.get(STORE, seedId) ?: return null)
        if (System.currentTimeMillis() - o.optLong("at") > DAYS * 86_400_000L) return null
        if (o.optInt("v") < 4) return null   // asked an older way: asked again
        val a = o.getJSONArray("links")
        (0 until a.length()).map { i -> a.getJSONObject(i).let { Link(it.optString("id"), it.optString("type"), it.optString("name"), it.optString("year"), it.optString("thread")) } }
    }.getOrNull()

    private fun keep(seedId: String, links: List<Link>) {
        val a = JSONArray()
        links.forEach { l -> a.put(JSONObject().put("id", l.id).put("type", l.type).put("name", l.name).put("year", l.year).put("thread", l.thread)) }
        Platform.storage.edit(STORE, mapOf(seedId to JSONObject().put("at", System.currentTimeMillis()).put("v", 4).put("links", a).toString()))
    }

    /** The thread that links [id] to one of your loved titles, and which: "Same world as The Gentlemen: …". */
    fun threadTo(id: String, seeds: List<Pair<String, String>>): String? {
        seeds.forEach { (seedId, seedName) ->
            known(seedId)?.firstOrNull { it.id == id }?.let { l -> return if (l.thread.isNotBlank()) "Like $seedName: ${l.thread}" else "Like $seedName" }
        }
        return null
    }

    /**
     * Blocking: the threads from one loved title ([name], [year], [type] "movie"/"series"), found with
     * [gemini] (or TMDB's recommendations when there's no key), each matched to a real title with [tmdb].
     */
    /**
     * [not]: you tried it and it wasn't for you, but its world may still be: titles in the same world
     * (creator, subject, setting) with a different feel ("Not MobLand, but…"). Kept apart from the others.
     */
    fun find(gemini: String, tmdb: String, id: String, type: String, name: String, year: String, not: Boolean = false, about: String = ""): List<Link> {
        val key = (if (not) "not:" else "") + id
        known(key)?.let { return it }
        val links = if (gemini.isNotBlank()) ask(gemini, tmdb, type, name, year, not, about) else if (not) emptyList() else
            ForYou.like(tmdb, ForYou.Seed(id, type, name), 8).map { Link(it.id, it.type, it.name, it.year, "") }
        val clean = links.filter { it.id.startsWith("tt") && it.id != id }.distinctBy { it.id }
        if (clean.isNotEmpty()) keep(key, clean)
        return clean
    }

    fun knownNot(id: String) = known("not:$id")

    /** [about]: what's known of the person (their profile, top and bottom scores, what to leave out), so the picks are theirs. */
    private fun ask(gemini: String, tmdb: String, type: String, name: String, year: String, not: Boolean, about: String): List<Link> {
        val what = if (type == "movie") "film" else "TV show"
        val thisYear = java.util.Calendar.getInstance().get(java.util.Calendar.YEAR)
        val named = "the $what \"$name\"" + (if (year.isNotBlank()) " ($year)" else "")
        val ask = if (not) "Someone tried $named and it wasn't for them, but they're drawn to its world. Suggest 8 films or TV shows in the same world " +
            "(the same creator, subject or setting) that feel different from it in a way that might suit them better. "
        else "Someone loved $named. Suggest 8 films or TV shows they would love for the same deeper reason: " +
            "the same creator's world, the same themes, the same heart or feel, even across genres (the link a friend who's seen both would make, " +
            "not just the same genre). "
        val prompt = ask + "Every suggestion must connect to \"$name\" itself; " +
            (if (about.isNotBlank()) "use what's below about the person only to leave things out, never as the reason for a pick.\n\nAbout this person: $about\n\n" else "\n\n") +
            "Strongly prefer titles from ${thisYear - 4} onwards, including new seasons and ones coming soon. " +
            "For each, the thread that connects them in at most 10 plain words. Reply with only a JSON array of objects with " +
            "\"title\", \"year\" (first release year) , \"type\" (\"film\" or \"tv\") and \"thread\"."
        val body = JSONObject()
            .put("contents", JSONArray().put(JSONObject().put("parts", JSONArray().put(JSONObject().put("text", prompt)))))
            .put("generationConfig", JSONObject().put("responseMimeType", "application/json").put("temperature", 0.4))
        for (model in AiSearch.MODELS) {
            val got = runCatching {
                Http.sendJson("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent", "POST", body.toString(), 60_000,
                    mapOf("x-goog-api-key" to gemini.trim()))
            }.getOrNull() ?: continue
            val (code, text) = got
            if (code !in 200..299) { if (code == 400 || code == 403) break else continue }
            val out = runCatching {
                JSONObject(text).getJSONArray("candidates").getJSONObject(0).getJSONObject("content").getJSONArray("parts").getJSONObject(0).getString("text")
            }.getOrNull() ?: continue
            val a = runCatching { JSONArray(out.trim().removePrefix("```json").removeSuffix("```").trim()) }.getOrNull() ?: continue
            val res = ArrayList<Link>()
            for (i in 0 until a.length()) {
                val o = a.optJSONObject(i) ?: continue
                val t = o.optString("title")
                if (t.isBlank()) continue
                val y = o.optString("year").take(4)
                val tv = o.optString("type").lowercase().startsWith("tv")
                // Matched to a real title: same kind, the year within one where given.
                val hit = ForYou.search(tmdb, t, 6).firstOrNull { p ->
                    (p.type == "series") == tv && (y.isEmpty() || p.year.isEmpty() || kotlin.math.abs((p.year.toIntOrNull() ?: 0) - (y.toIntOrNull() ?: 0)) <= 1)
                } ?: continue
                res += Link(hit.id, hit.type, hit.name, hit.year, o.optString("thread").trim().removeSuffix("."))
            }
            DebugLog.add("Threads: $name → " + res.joinToString(", ") { it.name })
            return res
        }
        DebugLog.add("Threads: Gemini didn't answer for $name")
        return emptyList()
    }
}

