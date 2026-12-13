package app.stremonino.modern

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import app.stremiolite.AccountLibrary
import org.json.JSONArray
import org.json.JSONObject

/**
 * Browse's rows from your profile's groups ("Grown-up animation", "Sports documentaries"): each filled
 * with the strongest matches for everything you've scored in it (Gemini, from all its titles together),
 * kept a few days and asked again whenever a score in it changes. Titles scored since the profile was
 * written join the group they're closest to. A group you've just scored in comes first for a few days;
 * then the groups you love most.
 */
object GroupsModel {
    var version by mutableIntStateOf(0)
        private set
    @Volatile private var busy = false
    private val tried = java.util.Collections.synchronizedSet(HashSet<String>())
    private const val STORE = "grouprows"
    private const val DAYS = 3

    class Row(val name: String, val line: String, val members: List<app.stremiolite.Rankings.Rank>) {
        val key get() = name.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-')
        /** What it was asked from: when this changes (a score in it), it's asked again. */
        val sig get() = members.sortedBy { it.id }.joinToString(",") { it.id + "=" + it.score }
        val from get() = "From " + members.sortedByDescending { it.score }.take(3).joinToString(", ") { it.name } +
            (if (members.size <= 2) " · score more like these to sharpen it" else "")
    }

    // ---- when you scored what (for the order) ------------------------------------------------------

    private fun scoredAt(): Map<String, Long> = Shared.text("rankedAt").split(';').mapNotNull { e ->
        val i = e.lastIndexOf('='); if (i <= 0) null else e.substring(i + 1).toLongOrNull()?.let { e.substring(0, i) to it }
    }.toMap()

    fun scored(id: String) {
        val m = LinkedHashMap(scoredAt()); m.remove(id); m[id] = System.currentTimeMillis()
        Shared.putText("rankedAt", m.entries.toList().takeLast(40).joinToString(";") { "${it.key}=${it.value}" })
        cached = null
    }

    // ---- the groups ----------------------------------------------------------------------------------

    @Volatile private var cached: Pair<Long, List<Row>>? = null

    fun rows(): List<Row> {
        cached?.let { if (System.currentTimeMillis() - it.first < 5_000) return it.second }
        val p = ProfileModel.written() ?: return emptyList()
        val ranks = RankModel.all()
        fun plain(s: String) = s.lowercase().replace(Regex("\\s*\\(\\d{4}\\)"), "").trim()
        val groups = p.groups.map { g -> g to ranks.filter { r -> g.titles.any { plain(it) == plain(r.name) } }.toMutableList() }
        // Scored since the profile was written: into the group it's closest to (fairly close only).
        val placed = groups.flatMap { it.second }.mapTo(HashSet()) { it.id }
        ranks.filter { it.id !in placed }.forEach { r ->
            groups.filter { it.second.isNotEmpty() }
                .mapNotNull { gm -> Predicted.closeTo(r.id, gm.second.mapTo(HashSet()) { it.id })?.let { gm to it } }
                .maxByOrNull { it.second }?.takeIf { it.second >= 0.55 }?.first?.second?.add(r)
        }
        val at = scoredAt(); val now = System.currentTimeMillis()
        fun lately(r: Row) = r.members.maxOf { at[it.id] ?: 0L }.let { if (now - it < DAYS * 86_400_000L) it else 0L }
        val out = groups.filter { it.second.isNotEmpty() }.map { (g, m) -> Row(g.name, g.line, m) }
            .sortedWith(compareByDescending<Row> { lately(it) }.thenByDescending { r -> r.members.map { it.score }.average() })
        cached = now to out
        return out
    }

    fun byKey(key: String): Row? = rows().firstOrNull { it.key == key }

    /** The group a title you scored is in ("Grown-up animation"), if any. */
    fun groupOf(id: String): String? = rows().firstOrNull { r -> r.members.any { it.id == id } }?.name

    // ---- what's in each ------------------------------------------------------------------------------

    /** A group's matches (kept), or null while they're being found. Each counts as connected to the group's titles. */
    fun of(r: Row): List<app.stremiolite.Matches.Match>? = runCatching {
        val o = JSONObject(app.stremiolite.Platform.storage.get(STORE, r.key) ?: return null)
        if (o.optString("sig") != r.sig || System.currentTimeMillis() - o.optLong("at") > DAYS * 86_400_000L) return null
        val a = o.getJSONArray("matches")
        val list = (0 until a.length()).map { i -> a.getJSONObject(i).let {
            app.stremiolite.Matches.Match(it.optString("id"), it.optString("type"), it.optString("name"), it.optString("year"), it.optInt("percent"), it.optString("thread")) } }
        val s = r.members.sumOf { it.score * it.score } / r.members.sumOf { it.score }.coerceAtLeast(0.1)
        list.forEach { Predicted.matched.putIfAbsent(it.id, s to "Matched to your ${r.name.lowercase()}") }
        list
    }.getOrNull()

    private fun keep(r: Row, list: List<app.stremiolite.Matches.Match>) {
        val a = JSONArray()
        list.forEach { m -> a.put(JSONObject().put("id", m.id).put("type", m.type).put("name", m.name).put("year", m.year).put("percent", m.percent).put("thread", m.thread)) }
        app.stremiolite.Platform.storage.edit(STORE, mapOf(r.key to JSONObject().put("sig", r.sig).put("at", System.currentTimeMillis()).put("matches", a).toString()))
    }

    /** Finds the groups not found yet, one at a time (needs a Gemini key). */
    fun ensure() {
        if (busy) return
        val gemini = Shared.text("geminiKey"); val tmdb = Shared.text("tmdbKey")
        if (gemini.isBlank() || tmdb.isBlank()) return
        val todo = rows().firstOrNull { of(it) == null && it.sig !in tried } ?: return
        busy = true; tried += todo.sig
        val exclude = RankModel.all().mapTo(HashSet()) { it.id } + AccountLibrary.infos().filter { it.lastWatched > 0 || it.filmWatched }.map { it.id }
        val picks = todo.members.sortedByDescending { it.score }.take(6).map { Triple(it.name, it.year, it.shown) }
        ModernPlatform.async({ app.stremiolite.Matches.find(gemini, tmdb, picks, true, exclude) }) { res ->
            busy = false
            res.getOrNull()?.takeIf { it.isNotEmpty() }?.let { list ->
                keep(todo, list)
                FlavourModel.want(list.map { app.stremiolite.Flavour.Title(it.id, it.name, it.year, it.type) })
            }
            version++
            ensure()
        }
    }
}
