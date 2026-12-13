package app.stremiolite

import org.json.JSONArray
import org.json.JSONObject

/**
 * Your profile: what your rankings say about you, written the way a film analyst would: your groups
 * (each with what links them and the marker words a new title would need to belong), what runs through
 * everything, plain observations, and the era you go for. Gemini writes it from your ranked titles and
 * scores; it's kept on the account (one hidden record, like the others), with the rankings it was
 * written from, so it's only written again when they've changed.
 */
object Profile {
    const val ID = "stremiolite:profile"

    class Group(val name: String, val line: String, val titles: List<String>, val markers: List<String>)
    class Written(val groups: List<Group>, val through: List<String>, val noticed: List<String>, val modernFrom: Int, val from: String, val at: Long, val v: Int = 1)

    private fun strings(a: JSONArray?) = a?.let { x -> (0 until x.length()).mapNotNull { x.optString(it).takeIf { s -> s.isNotBlank() } } }.orEmpty()

    /** A group's title as Gemini wrote it ("X-Men '97 (2024), TV") is your ranked [name]: years, kind and punctuation aside. */
    fun same(title: String, name: String): Boolean = norm(title) == norm(name)
    private fun norm(s: String) = s.lowercase().replace(Regex(",\\s*(tv|film|show|series|movie)\\s*$"), "")
        .replace(Regex("\\s*\\(\\d{4}\\)"), "").replace(Regex("[^a-z0-9]+"), " ").trim()

    fun parse(raw: String?): Written? = runCatching {
        val o = JSONObject(JSONObject(raw ?: return null).optString("name"))
        val g = o.optJSONArray("groups") ?: JSONArray()
        Written((0 until g.length()).mapNotNull { g.optJSONObject(it) }.map {
            Group(it.optString("name"), it.optString("line"), strings(it.optJSONArray("titles")), strings(it.optJSONArray("markers")).map { m -> m.lowercase() })
        }, strings(o.optJSONArray("through")), strings(o.optJSONArray("noticed")), o.optInt("modernFrom", 0), o.optString("from"), o.optLong("at"), o.optInt("v", 1))
    }.getOrNull()

    /** The rankings a profile is written from, as "id=score,…", to tell when they've changed. */
    fun signature(ranks: List<Rankings.Rank>) = ranks.sortedBy { it.id }.joinToString(",") { it.id + "=" + it.score }

    /** How many rankings are new, gone or changed since [from]. */
    fun changes(from: String, now: String): Int {
        fun map(s: String) = s.split(',').filter { it.contains('=') }.associate { it.substringBefore('=') to it.substringAfter('=') }
        val a = map(from); val b = map(now)
        return (a.keys + b.keys).count { a[it] != b[it] }
    }

    private fun record(base: String?, o: JSONObject): JSONObject {
        val item = base?.let { runCatching { JSONObject(it) }.getOrNull() } ?: Sync.newItem(ID, "other", "{}")
        return item.put("name", o.toString()).put("removed", true).put("temp", false).put("_mtime", Sync.iso(System.currentTimeMillis()))
    }

    /** Blocking: writes the profile from [ranks] with [gemini]; the account record to keep, or null if Gemini didn't answer. */
    fun write(gemini: String, base: String?, ranks: List<Rankings.Rank>): JSONObject? {
        if (gemini.isBlank() || ranks.size < 3) return null
        val list = ranks.joinToString("\n") { r -> "- ${r.name}" + (if (r.year.isNotBlank() && !r.name.contains("(${r.year})")) " (${r.year})" else "") + ", " + (if (r.type == "movie") "film" else "TV") + ": ${r.shown}/10" }
        val prompt = "Here is what someone has watched and how they ranked it out of 10:\n$list\n\n" +
            "Write their viewing profile, speaking to them as \"you\", in plain, simple British English, the way a friend who knows films would sum them up " +
            "so they could explain their own taste to someone else. No flowery or fancy words. " +
            "Use the scores: high ones are what they love, low ones what didn't work. Reply with only a JSON object with:\n" +
            "\"groups\": 3 to 6 groups the titles fall into by what they plainly are (every title in one; one kind per group, never two kinds joined with \"and\"; " +
            "a title unlike the rest can be a group of its own): the subject and the kind of show or film first " +
            "(like \"Sports documentaries\", \"Grown-up animation\", \"Reality TV\", \"Crime dramas\"), so anyone would agree at a glance which group a title is in; " +
            "never group by an abstract theme that cuts across different kinds of title. Each with \"name\" (2 or 3 plain words), \"line\" (under 12 words on what links them, like \"serious, high-stakes stories told in bold, stylised animation\"), " +
            "\"titles\" (the titles in it, by name only, exactly as in the list, without the year or film/TV), " +
            "and \"markers\" (6 to 8 lowercase words or short phrases for the themes, feel and subjects a new title would need to share to belong);\n" +
            "\"through\": 2 to 4 phrases of 2 to 4 plain words each for what runs through everything you love;\n" +
            "\"noticed\": 2 to 4 short, plain observations about how you watch, each under 14 words (for example whether you go for modern or older titles);\n" +
            "\"modernFrom\": the year from which titles suit them if they clearly prefer modern-made titles, else 0."
        val body = JSONObject()
            .put("contents", JSONArray().put(JSONObject().put("parts", JSONArray().put(JSONObject().put("text", prompt)))))
            .put("generationConfig", JSONObject().put("responseMimeType", "application/json").put("temperature", 0.5))
        for (model in AiSearch.MODELS) {
            val got = runCatching {
                Http.sendJson("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent", "POST", body.toString(), 90_000,
                    mapOf("x-goog-api-key" to gemini.trim()))
            }.getOrNull() ?: continue
            val (code, text) = got
            if (code !in 200..299) { if (code == 400 || code == 403) break else continue }
            val out = runCatching {
                JSONObject(text).getJSONArray("candidates").getJSONObject(0).getJSONObject("content").getJSONArray("parts").getJSONObject(0).getString("text")
            }.getOrNull() ?: continue
            val o = runCatching { JSONObject(out.trim().removePrefix("```json").removeSuffix("```").trim()) }.getOrNull() ?: continue
            if (o.optJSONArray("groups") == null) continue
            o.put("from", signature(ranks)).put("at", System.currentTimeMillis()).put("v", 4)
            DebugLog.add("Profile: written from ${ranks.size} rankings (${o.optJSONArray("groups")?.length() ?: 0} groups)")
            return record(base, o)
        }
        DebugLog.add("Profile: Gemini didn't answer")
        return null
    }
}
