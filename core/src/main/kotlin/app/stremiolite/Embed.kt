package app.stremiolite

import org.json.JSONArray
import org.json.JSONObject

/**
 * Meaning fingerprints: each title turned into 256 numbers by Gemini's embedding model, from its name,
 * year, kind, tags and description, so titles alike in meaning sit close together even when no word
 * matches (Arcane and Blue Eye Samurai). Kept on the device (1500 titles; about 1.4 KB each).
 */
object Embed {
    private const val STORE = "embed"
    private const val KEEP = 1500
    private const val DIMS = 256
    private const val MODEL = "gemini-embedding-001"

    class Title(val id: String, val text: String)

    fun known(id: String): FloatArray? = runCatching {
        val b = B64.decode(Platform.storage.get(STORE, id) ?: return null)
        val bb = java.nio.ByteBuffer.wrap(b)
        FloatArray(b.size / 4) { bb.float }
    }.getOrNull()

    private fun pack(v: FloatArray): String {
        val bb = java.nio.ByteBuffer.allocate(v.size * 4)
        v.forEach { bb.putFloat(it) }
        return B64.encode(bb.array())
    }

    /** Unit length, so likeness is a plain dot product. */
    fun normal(v: FloatArray): FloatArray {
        var s = 0.0; v.forEach { s += it * it }
        val n = kotlin.math.sqrt(s).toFloat().takeIf { it > 0f } ?: return v
        return FloatArray(v.size) { v[it] / n }
    }

    /** How alike two fingerprints are, -1 to 1 (both unit length). */
    fun like(a: FloatArray, b: FloatArray): Double {
        if (a.size != b.size) return 0.0
        var s = 0.0; for (i in a.indices) s += a[i] * b[i]
        return s
    }

    /** The average of several fingerprints (a group's), unit length. */
    fun mean(vs: List<FloatArray>): FloatArray? {
        val v = vs.firstOrNull() ?: return null
        val out = FloatArray(v.size)
        vs.filter { it.size == v.size }.forEach { x -> for (i in out.indices) out[i] += x[i] }
        return normal(out)
    }

    /** Blocking: fingerprints for [titles] not done yet, 100 a call. How many. */
    fun fetch(gemini: String, titles: List<Title>): Int {
        if (gemini.isBlank()) return 0
        val todo = titles.filter { known(it.id) == null && it.text.isNotBlank() }.distinctBy { it.id }
        var done = 0
        todo.chunked(100).forEach { chunk ->
            fun body(full: Boolean) = JSONObject().put("requests", JSONArray().apply {
                chunk.forEach { t ->
                    put(JSONObject().put("model", "models/$MODEL").put("content", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", t.text))))
                        .apply { if (full) put("taskType", "SEMANTIC_SIMILARITY").put("outputDimensionality", DIMS) })
                }
            }).toString()
            val url = "https://generativelanguage.googleapis.com/v1beta/models/$MODEL:batchEmbedContents"
            var got = runCatching { Http.sendJson(url, "POST", body(true), 60_000, mapOf("x-goog-api-key" to gemini.trim())) }.getOrNull()
            if (got != null && got.first == 400) got = runCatching { Http.sendJson(url, "POST", body(false), 60_000, mapOf("x-goog-api-key" to gemini.trim())) }.getOrNull()
            if (got == null || got.first !in 200..299) { DebugLog.add("Embed: ${got?.first ?: "no answer"}"); return done }
            val arr = runCatching { JSONObject(got.second).getJSONArray("embeddings") }.getOrNull() ?: return done
            val changes = LinkedHashMap<String, String?>()
            for (i in 0 until minOf(arr.length(), chunk.size)) {
                val vals = arr.optJSONObject(i)?.optJSONArray("values") ?: continue
                // Kept to the first 256 numbers (the model puts the most meaning first), made unit length.
                val n = minOf(DIMS, vals.length())
                changes[chunk[i].id] = pack(normal(FloatArray(n) { vals.optDouble(it).toFloat() }))
            }
            val keys = Platform.storage.keys(STORE)
            if (keys.size + changes.size > KEEP) keys.take(keys.size + changes.size - KEEP).forEach { if (it !in changes) changes[it] = null }
            if (changes.isNotEmpty()) Platform.storage.edit(STORE, changes)
            done += changes.count { it.value != null }
        }
        if (done > 0) DebugLog.add("Embed: $done fingerprints")
        return done
    }

    /** What a title's fingerprint is made from. */
    fun text(name: String, year: String, type: String, tags: List<String>, about: String): String =
        name + (if (year.isNotBlank()) " ($year)" else "") + ", " + (if (type == "movie") "film" else "TV series") +
            (if (tags.isNotEmpty()) ". " + tags.joinToString(", ") else "") + (if (about.isNotBlank()) ". " + about.take(600) else "")
}
