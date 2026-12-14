package app.stremiolite

import org.json.JSONArray
import org.json.JSONObject

/**
 * The taste map: each title's shape on a fixed wheel (12 themes, 0–3 each, and 4 two-ended spectrums,
 * 0–10), first guessed by Gemini and kept on the device, then corrected by you. Your map (what you
 * corrected, what landed for you, your scores) is kept on the account under [ID].
 */
object TasteMap {
    const val ID = "stremiolite:tastemap"
    private const val STORE = "tasteshapes"

    val THEMES = listOf("Underdog", "Rivalry", "Revenge", "Justice", "Power", "Survival", "Mystery", "Wonder",
        "Coming of age", "Love", "Family", "Redemption")
    val SPECTRUMS = listOf("Light" to "Dark", "Grounded" to "Fantastical", "Slow burn" to "Relentless", "Clear heroes" to "Moral grey")

    class Title(val id: String, val type: String, val name: String, val year: String)

    /** Gemini's guess for a title, kept: {"t":[12],"s":[4]} or null. */
    fun kept(id: String): String? = Platform.storage.get(STORE, id)

    @Volatile private var good: String? = null
    private val lock = Any()
    private var lastAt = 0L

    /** Blocking: Gemini's shapes for [titles] (the ones not kept yet), in one question. id → {"t":[..],"s":[..]}. */
    fun shapes(gemini: String, titles: List<Title>): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        val todo = ArrayList<Title>()
        titles.forEach { t -> kept(t.id)?.let { out[t.id] = it } ?: todo.add(t) }
        if (todo.isEmpty() || gemini.isBlank()) return out
        val list = todo.take(10).mapIndexed { i, t -> "${i + 1}. ${t.name}" + (if (t.year.isNotBlank()) " (${t.year})" else "") +
            ", " + (if (t.type == "series") "TV show" else "film") }.joinToString("\n")
        val prompt = "Score each title on a fixed taste wheel.\n" +
            "Themes, each 0 to 3 (0 absent, 1 present, 2 strong, 3 central to it): " + THEMES.joinToString(", ") + ".\n" +
            "Spectrums, each 0 to 10: " + SPECTRUMS.joinToString(", ") { "${it.first} (0) to ${it.second} (10)" } + ".\n" +
            "Most titles have three to five themes above 0; be honest rather than generous.\n\n$list\n\n" +
            "Reply with only a JSON array, one object per numbered title, in order: {\"n\": number, \"themes\": [12 numbers in the order given], \"spectrums\": [4 numbers in the order given]}."
        val body = JSONObject()
            .put("contents", JSONArray().put(JSONObject().put("parts", JSONArray().put(JSONObject().put("text", prompt)))))
            .put("generationConfig", JSONObject().put("responseMimeType", "application/json").put("temperature", 0.2))
        synchronized(lock) {
            val wait = lastAt + 4_000 - System.currentTimeMillis()
            if (wait > 0) Thread.sleep(wait)
            lastAt = System.currentTimeMillis()
        }
        var text: String? = null
        for (model in listOfNotNull(good) + (AiSearch.MODELS - listOfNotNull(good))) {
            val got = runCatching { Http.sendJson("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent", "POST", body.toString(), 30_000,
                mapOf("x-goog-api-key" to gemini.trim())) }.getOrNull()
            if (got != null && got.first in 200..299) { text = got.second; good = model; break }
            DebugLog.add("Taste map: Gemini $model " + (got?.first?.toString() ?: "no answer"))
        }
        if (text == null) return out
        runCatching {
            val reply = JSONObject(text).getJSONArray("candidates").getJSONObject(0).getJSONObject("content").getJSONArray("parts").getJSONObject(0).getString("text")
            val a = JSONArray(reply.trim().removePrefix("```json").removeSuffix("```").trim())
            val changes = LinkedHashMap<String, String?>()
            for (i in 0 until a.length()) {
                val o = a.optJSONObject(i) ?: continue
                val t = todo.getOrNull(o.optInt("n", i + 1) - 1) ?: continue
                val th = o.optJSONArray("themes") ?: continue
                val sp = o.optJSONArray("spectrums") ?: continue
                if (th.length() != THEMES.size || sp.length() != SPECTRUMS.size) continue
                val shape = JSONObject()
                    .put("t", JSONArray((0 until th.length()).map { th.optInt(it).coerceIn(0, 3) }))
                    .put("s", JSONArray((0 until sp.length()).map { sp.optInt(it).coerceIn(0, 10) })).toString()
                changes[t.id] = shape; out[t.id] = shape
            }
            if (changes.isNotEmpty()) Platform.storage.edit(STORE, changes)
            DebugLog.add("Taste map: ${changes.size} of ${todo.size} shaped")
        }.onFailure { DebugLog.add("Taste map: couldn't read Gemini's answer (${it.message})") }
        return out
    }
}
