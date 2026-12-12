package app.stremiolite

import org.json.JSONArray
import org.json.JSONObject

/**
 * Each title's flavour in a few words ("dry humour", "ensemble", "self-contained episodes", "90s"),
 * from Gemini with your own key, asked in the background in batches and kept on the device, so
 * Samples and suggestions can match how a title feels, not only its genre. Never asked while you
 * wait: what isn't known yet simply doesn't count.
 */
object Flavour {
    private const val STORE = "flavour"
    private const val KEEP = 1500

    class Title(val id: String, val name: String, val year: String, val type: String)

    /** Keeps [tags] for titles not described yet (e.g. the welcome's titles, known in advance). */
    fun seed(tags: Map<String, List<String>>) {
        val changes = LinkedHashMap<String, String?>()
        tags.forEach { (id, t) -> if (known(id) == null && t.isNotEmpty()) changes[id] = t.joinToString("|") { it.lowercase().replace('|', '/') } }
        if (changes.isNotEmpty()) Platform.storage.edit(STORE, changes)
    }

    private val PLAIN = setOf("duringcreditsstinger", "aftercreditsstinger", "woman director", "based on novel or book", "sequel", "remake",
        "3d", "imax", "anime", "live action", "short film", "independent film", "miniseries", "tv special")

    /**
     * Without Gemini: TMDB's keywords for each title (with the TMDB key you already have), the plainest
     * left out, eight at most. How many were described. Blocking.
     */
    fun keywords(tmdbKey: String, titles: List<Title>): Int {
        val changes = LinkedHashMap<String, String?>()
        titles.filter { it.id.startsWith("tt") && known(it.id) == null }.forEach { t ->
            runCatching {
                val f = WhereToWatch.get(tmdbKey, "/find/${t.id}?external_source=imdb_id")
                val tv = t.type == "series"
                val hit = f.optJSONArray(if (tv) "tv_results" else "movie_results")?.optJSONObject(0) ?: return@runCatching
                val k = WhereToWatch.get(tmdbKey, "/" + (if (tv) "tv" else "movie") + "/" + hit.optLong("id") + "/keywords")
                val a = k.optJSONArray(if (tv) "results" else "keywords") ?: return@runCatching
                val tags = (0 until a.length()).mapNotNull { a.optJSONObject(it)?.optString("name")?.lowercase()?.trim() }
                    .filter { it.isNotEmpty() && it !in PLAIN }.take(8)
                // Genres too, so a title with few keywords still says something.
                val g = hit.optJSONArray("genre_ids")?.let { ids -> (0 until ids.length()).mapNotNull { TasteScore.genre(ids.optInt(it)) } }.orEmpty()
                val all = (tags + g).distinct().map { it.replace('|', '/') }
                if (all.isNotEmpty()) changes[t.id] = all.joinToString("|")
            }
        }
        val keys = Platform.storage.keys(STORE)
        if (keys.size + changes.size > KEEP) keys.take(keys.size + changes.size - KEEP).forEach { if (it !in changes) changes[it] = null }
        if (changes.isNotEmpty()) Platform.storage.edit(STORE, changes)
        return changes.size
    }

    fun known(id: String): List<String>? =
        Platform.storage.get(STORE, id)?.split('|')?.map { it.trim() }?.filter { it.isNotEmpty() }

    /** How much [a] and [b] share (0 when either isn't known). */
    fun overlap(a: List<String>?, b: Collection<String>?): Int =
        if (a == null || b == null) 0 else a.count { it in b }

    /**
     * Asks Gemini (blocking) for the flavour of up to 25 of [titles] not known yet, and keeps what
     * comes back. Returns how many were described.
     */
    fun describe(key: String, titles: List<Title>): Int {
        val todo = titles.filter { known(it.id) == null }.distinctBy { it.id }.take(25)
        if (todo.isEmpty() || key.isBlank()) return 0
        val list = todo.joinToString("\n") { "${it.id} | ${it.name} (${it.year.take(4).ifBlank { "?" }}, ${if (it.type == "movie") "film" else "TV show"})" }
        val prompt = "For each title below, give 5 to 8 short lowercase tags for how it feels to watch: tone, kind of humour, pace, " +
            "format (such as sitcom, panel show, docuseries, procedural, anthology), main subject, era, and how much attention it asks for. " +
            "Use common words so tags repeat across titles. Reply with only a JSON object mapping each id to an array of tags.\n\n$list"
        val body = JSONObject()
            .put("contents", JSONArray().put(JSONObject().put("parts", JSONArray().put(JSONObject().put("text", prompt)))))
            .put("generationConfig", JSONObject().put("responseMimeType", "application/json").put("temperature", 0.2))
        var last: String? = null
        for (model in AiSearch.MODELS) {
            val got = runCatching {
                Http.sendJson("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent", "POST", body.toString(), 60_000,
                    mapOf("x-goog-api-key" to key.trim()))
            }
            if (got.isFailure) { last = got.exceptionOrNull()?.message; continue }
            val (code, text) = got.getOrThrow()
            if (code !in 200..299) { last = "Google answered $code"; if (code == 400 || code == 403) break else continue }
            val out = runCatching {
                JSONObject(text).getJSONArray("candidates").getJSONObject(0).getJSONObject("content").getJSONArray("parts").getJSONObject(0).getString("text")
            }.getOrNull() ?: continue
            val o = runCatching { JSONObject(out.trim().removePrefix("```json").removeSuffix("```").trim()) }.getOrNull() ?: continue
            val changes = LinkedHashMap<String, String?>()
            todo.forEach { t ->
                val a = o.optJSONArray(t.id) ?: return@forEach
                val tags = (0 until a.length()).map { a.optString(it).lowercase().trim().replace('|', '/') }.filter { it.isNotEmpty() }.take(8)
                if (tags.isNotEmpty()) changes[t.id] = tags.joinToString("|")
            }
            val all = Platform.storage.keys(STORE)
            if (all.size + changes.size > KEEP) all.take(all.size + changes.size - KEEP).forEach { if (it !in changes) changes[it] = null }
            Platform.storage.edit(STORE, changes)
            return changes.values.count { it != null }
        }
        DebugLog.add("Flavour: Gemini didn't describe them (" + (last ?: "no answer") + ")")
        return 0
    }
}
