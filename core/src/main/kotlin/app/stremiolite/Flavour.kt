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
