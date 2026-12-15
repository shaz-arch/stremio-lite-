package app.stremonino.modern

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import app.stremiolite.AccountLibrary
import app.stremiolite.Meta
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
    private const val STORE = "grouprows3"
    private const val DAYS = 3

    class Row(val name: String, val line: String, val members: List<app.stremiolite.Rankings.Rank>) {
        val key get() = name.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-')
        /** What it was asked from: when this changes (a score in it), it's asked again. */
        val sig get() = members.sortedBy { it.id }.joinToString(",") { it.id + "=" + it.score } + "|a=" + app.stremiolite.Matches.about.hashCode()
        val from get() = (if (members.size <= 2) "Score more to sharpen · " else "") + "from " +
            members.sortedByDescending { it.score }.take(3).joinToString(", ") { it.name.replace(Regex("\\s*\\(\\d{4}\\)"), "") }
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
        val ranks = RankModel.all()
        FactsModel.want(ranks.map { it.id to it.type })
        // Fixed kinds (from TMDB's genres and keywords): the same title is always in the same group.
        val groups = ranks.mapNotNull { r -> app.stremiolite.Kinds.of(r.id)?.takeIf { it != "Other" }?.let { it to r } }.groupBy({ it.first }, { it.second })
        val at = scoredAt(); val now = System.currentTimeMillis()
        fun lately(r: Row) = r.members.maxOf { at[it.id] ?: 0L }.let { if (now - it < DAYS * 86_400_000L) it else 0L }
        val out = groups.map { (k, m) -> Row(k, app.stremiolite.Kinds.LINES[k].orEmpty(), m) }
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
        // "v" 2: found from facts (core Matches); lists from the old Gemini-only way are found again.
        if (o.optInt("v") < 4 || o.optString("sig") != r.sig || System.currentTimeMillis() - o.optLong("at") > DAYS * 86_400_000L) return null
        val list = app.stremiolite.Matches.read(o.getJSONArray("matches"))
        val s = r.members.sumOf { it.score * it.score } / r.members.sumOf { it.score }.coerceAtLeast(0.1)
        list.forEach { Predicted.matched.putIfAbsent(it.id, s to "Matched to your ${r.name.lowercase()}") }
        list
    }.getOrNull()

    private fun keep(r: Row, list: List<app.stremiolite.Matches.Match>) {
        val a = app.stremiolite.Matches.write(list)
        // Made while Gemini was busy (none of its picks in it): kept an hour, then found again.
        val noGemini = Shared.text("geminiKey").isNotBlank() && list.none { it.reasons.firstOrNull() == "Gemini's pick for these" }
        val at = System.currentTimeMillis() - (if (noGemini) DAYS * 86_400_000L - 3_600_000L else 0L)
        app.stremiolite.Platform.storage.edit(STORE, mapOf(r.key to JSONObject().put("v", 4).put("sig", r.sig).put("at", at).put("matches", a).toString()))
    }

    /** Finds the groups not found yet, one at a time (needs a TMDB key; Gemini, if there is one, only takes titles out). */
    fun ensure() {
        if (busy) return
        YourLists.share()
        val gemini = Shared.text("geminiKey"); val tmdb = Shared.text("tmdbKey")
        // Gemini is optional (it only takes titles out); the facts come from TMDB.
        if (tmdb.isBlank()) return
        val todo = rows().firstOrNull { of(it) == null && it.sig !in tried } ?: return
        busy = true; tried += todo.sig
        val exclude = RankModel.all().mapTo(HashSet()) { it.id } + AccountLibrary.infos().filter { it.lastWatched > 0 || it.filmWatched }.map { it.id }
        val picks = todo.members.sortedByDescending { it.score }.take(6).map { app.stremiolite.Matches.Seed(it.id, it.type, it.name, it.year, it.score) }
        ModernPlatform.async({ app.stremiolite.Matches.find(gemini, tmdb, picks, true, exclude) }) { res ->
            busy = false
            res.getOrNull()?.takeIf { it.isNotEmpty() }?.let { list ->
                keep(todo, list)
                FlavourModel.want(list.map { app.stremiolite.Flavour.Title(it.id, it.name, it.year, it.type) })
            }
            version++
            runCatching { GroupRows.changed() }
            ensure()
        }
    }
}


/**
 * Your groups as rows of their own, in the Index (folder "Your groups"): each kind you've scored
 * (Crime & mystery, Sci-fi & fantasy…) with its matches. Put the ones you want on Browse the usual
 * way (Arrange); none are put there for you. A stand-in add-on as [ComingRows].
 */
object GroupRows {
    const val ID = "stremonino.groups"
    private var made: Pair<String, app.stremiolite.Addon>? = null
    private val shown = java.util.Collections.newSetFromMap(java.util.WeakHashMap<PosterRow, Boolean>())

    /** The add-on, its rows your groups now (the same add-on while they're the same). */
    fun addon(): app.stremiolite.Addon {
        val rows = runCatching { GroupsModel.rows() }.getOrDefault(emptyList())
        val sig = rows.joinToString(",") { it.key }
        made?.let { if (it.first == sig) return it.second }
        val a = app.stremiolite.Addon(ID, false, "Your groups", "1", "https://stremonino.local/groups/manifest.json",
            listOf("movie", "series"), listOf("catalog"),
            rows.map { app.stremiolite.Addon.Catalog("all", "group-" + it.key, "Your groups: " + it.name, emptyList()) })
        made = sig to a
        return a
    }

    /** A group row's titles (its matches, with the rating filter when set for Your groups); null while being found. */
    fun metas(c: app.stremiolite.Addon.Catalog): List<Meta>? {
        val g = GroupsModel.byKey(c.id.removePrefix("group-")) ?: return emptyList()
        val list = GroupsModel.of(g) ?: run { GroupsModel.ensure(); return null }
        return list.map { Meta(it.id, it.type, it.name, it.year, "", "", emptyList(), "", poster = Library.poster(it.id)) }
            .filter { RatingFilter.keep(it, RatingFilter.GROUPS) }
    }

    /** A row's titles: the group's matches, once found (found now if not). */
    fun fill(r: PosterRow) {
        synchronized(shown) { shown += r }
        val l = metas(r.catalog) ?: return
        r.stale = false
        r.items = l
    }

    /** The rating filter changed: the rows showing groups filled again. */
    fun refilter() { synchronized(shown) { shown.toList() }.forEach { fill(it) } }

    /** Groups found or changed: the rows showing them filled again (and the Index's list of them). */
    fun changed() {
        val now = synchronized(shown) { shown.toList() }
        now.forEach { if (it.items == null) fill(it) }
        Synthetic.ready()
        val sig = runCatching { GroupsModel.rows() }.getOrDefault(emptyList()).joinToString(",") { it.key }
        if (made?.first != sig) HomeModel.rearranged()
    }
}
