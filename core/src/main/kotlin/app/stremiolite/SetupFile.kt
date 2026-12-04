package app.stremiolite

import org.json.JSONArray
import org.json.JSONObject

/**
 * Your whole setup as one file, to keep or to load on another account (family, friends, a fresh
 * start): the rows (which are on, their order, names and combinations, from your AIOMetadata),
 * how Browse and the Index are arranged, and your own lists. Never any keys or passwords.
 */
object SetupFile {
    const val KIND = "stremonino-setup"
    const val VERSION = 1

    /** Anything that looks like a key, token or password is left out, wherever it sits. */
    private val secretName = Regex("(?i)(api_?key|^key$|[a-z]Key$|_key$|token|password|secret|authkey)")
    private fun secret(name: String) = secretName.containsMatchIn(name)

    private fun clean(v: Any?): Any? = when (v) {
        is JSONObject -> JSONObject().also { o -> v.keys().forEach { k -> if (!secret(k)) o.put(k, clean(v.opt(k))) } }
        is JSONArray -> JSONArray().also { a -> for (i in 0 until v.length()) a.put(clean(v.opt(i))) }
        else -> v
    }

    /**
     * The file: [catalogs] from your AIOMetadata (null to leave rows out), the layout as Layout's
     * JSON, and your lists' records (the lists, each list's titles, and their order).
     */
    fun build(catalogs: JSONArray?, layout: String?, lists: String?, listTitles: Map<String, String?>, listOrder: String?, now: Long = System.currentTimeMillis()): JSONObject {
        val o = JSONObject().put("kind", KIND).put("version", VERSION).put("made", now)
        catalogs?.let { o.put("rows", clean(it)) }
        layout?.let { runCatching { o.put("layout", clean(JSONObject(it))) } }
        val l = JSONObject()
        lists?.let { l.put("lists", it) }
        listOrder?.let { l.put("order", it) }
        val t = JSONObject(); listTitles.forEach { (id, raw) -> if (raw != null) t.put(id, raw) }
        l.put("titles", t)
        o.put("lists", l)
        return o
    }

    class Read(val rows: JSONArray?, val layout: String?, val lists: String?, val listOrder: String?, val listTitles: Map<String, String>, val made: Long) {
        val rowCount get() = rows?.let { r -> (0 until r.length()).count { r.optJSONObject(it)?.optBoolean("enabled", true) == true } } ?: 0
        val listCount get() = MyLists.parse(lists).size
    }

    /** Reads a file made by [build]; throws with a plain reason if it isn't one. */
    fun read(text: String): Read {
        val o = runCatching { JSONObject(text.trim()) }.getOrNull() ?: throw IllegalArgumentException("that isn't a Stremonino setup file")
        if (o.optString("kind") != KIND) throw IllegalArgumentException("that isn't a Stremonino setup file")
        val l = o.optJSONObject("lists") ?: JSONObject()
        val t = l.optJSONObject("titles") ?: JSONObject()
        val titles = HashMap<String, String>(); t.keys().forEach { titles[it] = t.optString(it) }
        return Read(o.optJSONArray("rows"), o.optJSONObject("layout")?.toString(), l.optString("lists").ifEmpty { null },
            l.optString("order").ifEmpty { null }, titles, o.optLong("made"))
    }

    private fun keyOf(c: JSONObject) = c.optString("id") + "|" + c.optString("type")

    /**
     * Puts the file's rows into your install's [catalogs]: each row on or off, named, merged and
     * ordered as in the file; rows the file has that your install lacks are added; rows it
     * doesn't have are switched off. Your install's own settings (keys among them) stay.
     */
    fun applyRows(catalogs: JSONArray, rows: JSONArray): JSONArray {
        val mine = LinkedHashMap<String, JSONObject>()
        for (i in 0 until catalogs.length()) catalogs.optJSONObject(i)?.let { mine[keyOf(it)] = it }
        val out = JSONArray()
        val used = HashSet<String>()
        for (i in 0 until rows.length()) {
            val r = rows.optJSONObject(i) ?: continue
            val k = keyOf(r)
            if (!used.add(k)) continue
            val c = mine[k]
            if (c == null) { out.put(JSONObject(r.toString())); continue }
            listOf("enabled", "name", "showInHome", "mergedInto").forEach { f ->
                if (r.has(f)) c.put(f, r.opt(f)) else if (f == "mergedInto") c.remove(f)
            }
            out.put(c)
        }
        mine.forEach { (k, c) -> if (k !in used) { c.put("enabled", false); out.put(c) } }
        return out
    }
}
