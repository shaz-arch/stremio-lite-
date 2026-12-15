package app.stremiolite

import org.json.JSONArray
import org.json.JSONObject

/**
 * Browse picks: extra Browse rows that leave the Index as it is. A pick is either a copy of an
 * Index row (it stays in its folder too) or several rows combined into one, taken in turn (a
 * service's films and shows, or a few services together).
 *
 * The default picks come with the Stremonino catalogue (its "browse" list, matched to your rows
 * by catalogue id, so any part your setup doesn't have is left out). A combined default can name
 * an Index folder too, where it's listed as well, under its own key (taking it off Browse leaves
 * it there, and the other way round). Your own copies come from
 * your layout ("Also show on Browse"). Picks are served by a stand-in add-on, so every front-end
 * shows and opens them like any other row: hide one, move it or rename it as usual.
 */
object BrowsePicks {
    const val ID = "stremonino.browse"
    private const val NAME = "Stremonino Browse"

    /** [browse] false: listed in its Index folder only (e.g. each US service, with US TV on Browse). */
    private class Def(val name: String, val parts: List<String>, val folder: String?, val browse: Boolean)

    /** The default picks, in Browse order ("id|type" parts). */
    private val defaults: List<Def> by lazy {
        runCatching {
            val text = BrowsePicks::class.java.getResourceAsStream("/stremonino-catalogue.json")!!.use { it.readBytes().toString(Charsets.UTF_8) }
            val a = JSONObject(text).optJSONArray("browse") ?: JSONArray()
            (0 until a.length()).mapNotNull { i ->
                val o = a.optJSONObject(i) ?: return@mapNotNull null
                val p = o.optJSONArray("parts") ?: return@mapNotNull null
                Def(o.optString("name"), (0 until p.length()).map { p.optString(it) }, o.optString("folder").ifBlank { null }, o.optBoolean("browse", true))
            }
        }.getOrDefault(emptyList())
    }

    /** Each pick's rows, by the pick's catalogue id (from the last time entries were made). */
    @Volatile private var parts: Map<String, List<Pair<Addon, Addon.Catalog>>> = emptyMap()

    fun owns(a: Addon) = a.id == ID

    /** The rows a pick is made of (one for a copy, several for a mix); null if it isn't a pick. */
    fun partsOf(c: Addon.Catalog): List<Pair<Addon, Addon.Catalog>>? = parts[c.id]

    /** For a row of yours made by combining: its id in the layout's combos (else null). */
    fun comboOf(e: Folders.Entry): String? = e.catalog.id.takeIf { owns(e.addon) && (it.startsWith("ub:") || it.startsWith("ui:")) }?.drop(3)

    /** The row with key [k] ("add-on name|type|id"), from any add-on in [list]. */
    private fun byKey(list: List<Addon>, k: String): Pair<Addon, Addon.Catalog>? {
        val id = k.substringAfterLast('|'); val rest = k.substringBeforeLast('|')
        val type = rest.substringAfterLast('|'); val name = rest.substringBeforeLast('|')
        for (a in Folders.rowAddons(list)) if (a.name == name) a.catalogs.firstOrNull { it.id == id && it.type == type }?.let { return a to it }
        return null
    }

    /**
     * A copy's name on Browse: with its folder's name when the row's own name doesn't say it
     * ("Popular" in Channels › Food Network shows as "Food Network · Popular").
     */
    private fun shownName(e: Folders.Entry): String {
        val f = Layout.parts(e.folder).lastOrNull() ?: return e.name
        return if (e.name.contains(f, ignoreCase = true)) e.name else "$f · ${e.name}"
    }

    /** The rows a pick shows, by row key, by the pick's catalogue id (one key for a pick of a single row). */
    fun partKeys(pickId: String): List<String> = parts[pickId].orEmpty().map { Folders.rowKey(it.first, it.second) }

    /** The pick key for your own copy of the row [rowKey]. */
    fun copyKey(rowKey: String) = "c:$rowKey"

    /** For a pick's row: the row it copies, if it's your own copy (else null). */
    fun copied(e: Folders.Entry): String? = e.catalog.id.takeIf { owns(e.addon) && it.startsWith("c:") }?.removePrefix("c:")

    /**
     * The picks as Browse entries (folder null), for [base] (every row, already arranged) from
     * [list]. A pick that's only a copy of a row already on Browse is left out.
     */
    fun entries(list: List<Addon>, base: List<Folders.Entry>, layout: Layout.Data?, hidden: Set<String>): List<Folders.Entry> {
        val addons = Folders.rowAddons(list).filter { !it.isLocal }.sortedBy { if (it.stickRows) 0 else if (AioRows.isAio(it)) 1 else 2 }
        fun find(part: String): Pair<Addon, Addon.Catalog>? {
            val id = part.substringBeforeLast('|')
            val type = part.substringAfterLast('|')
            for (a in addons) a.catalogs.firstOrNull { it.id == id && it.type == type && Folders.openable(it) }?.let { return a to it }
            return null
        }
        val onBrowse = base.filter { it.folder == null }.map { it.addon to it.catalog.id + "|" + it.catalog.type }.toSet()
        val found = LinkedHashMap<String, Pair<String, List<Pair<Addon, Addon.Catalog>>>>()
        // Combined rows listed in an Index folder too: key → folder.
        val inIndex = LinkedHashMap<String, String>()
        defaults.forEach { d ->
            val p = d.parts.mapNotNull(::find)
            if (p.isEmpty()) return@forEach
            if (p.size == 1 && (p[0].first to p[0].second.id + "|" + p[0].second.type) in onBrowse) return@forEach
            if (d.browse) found["d:" + d.name] = d.name to p
            if (p.size > 1 && d.folder != null) { found["i:" + d.name] = d.name to p; inIndex["i:" + d.name] = d.folder }
        }
        // Your own copies, unless the row is on Browse already or a default pick copies it.
        val single = found.values.filter { it.second.size == 1 }.map { Folders.rowKey(it.second[0].first, it.second[0].second) }.toSet()
        // Your own combined rows: parts by row key, from every row (hidden ones too).
        layout?.combos?.forEach { c ->
            val p = c.parts.mapNotNull { k -> byKey(list, k) }
            if (p.isEmpty()) return@forEach
            if (c.browse) found["ub:" + c.id] = c.name to p
            if (c.index) { found["ui:" + c.id] = c.name to p; inIndex["ui:" + c.id] = Layout.COMBINED }
        }
        layout?.copies?.forEach { k ->
            // A combined row listed in the Index only (one of the catalogue's): shown on Browse too.
            if (k.startsWith("$NAME|")) {
                val id = k.substringAfterLast('|')
                val browseTwin = if (id.startsWith("i:")) "d:" + id.removePrefix("i:") else null
                found[id]?.takeIf { browseTwin == null || browseTwin !in found }?.let { found[copyKey(k)] = it }
                return@forEach
            }
            val e = base.firstOrNull { Folders.rowKey(it.addon, it.catalog) == k } ?: return@forEach
            if (e.folder == null || k in single) return@forEach
            found[copyKey(k)] = shownName(e) to listOf(e.addon to e.catalog)
        }
        val cats = found.map { (key, v) ->
            val types = v.second.map { it.second.type }.toSet()
            Addon.Catalog(types.singleOrNull() ?: "all", key, v.first, emptyList())
        }
        parts = found.mapValues { it.value.second }
        val addon = Addon(ID, false, NAME, "1", "https://stremonino.local/browse/manifest.json", listOf("movie", "series"), listOf("catalog"), cats)
        return cats.filter { Folders.rowKey(addon, it) !in hidden }.map { Folders.Entry(addon, it, inIndex[it.id], it.name) }
    }

    /**
     * A pick's page as add-on JSON ({"metas": [...]}): each part's page asked at the same time, then
     * taken in turn (films, shows, films…) without repeats. Fails only if every part failed.
     */
    fun text(c: Addon.Catalog, skip: Int): String {
        val p = parts[c.id] ?: return """{"metas":[]}"""
        val n = p.size
        val got = arrayOfNulls<Result<JSONArray>>(n)
        val threads = p.mapIndexed { i, (a, cat) ->
            Thread {
                got[i] = runCatching { JSONObject(Http.get(CataloguePages.url(a, cat, skip / n))).optJSONArray("metas") ?: JSONArray() }
            }.also { it.start() }
        }
        threads.forEach { it.join() }
        val lists = got.mapNotNull { it?.getOrNull() }
        if (lists.isEmpty()) got.firstNotNullOfOrNull { it?.exceptionOrNull() }?.let { throw it }
        val out = JSONArray()
        val seen = HashSet<String>()
        val longest = lists.maxOfOrNull { it.length() } ?: 0
        for (i in 0 until longest) for (l in lists) {
            val m = l.optJSONObject(i) ?: continue
            if (seen.add(m.optString("id"))) out.put(m)
        }
        return JSONObject().put("metas", out).toString()
    }
}
