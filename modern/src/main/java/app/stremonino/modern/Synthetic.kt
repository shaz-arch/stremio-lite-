package app.stremonino.modern

import app.stremiolite.Addon

/**
 * Our own rows (Your groups, Your profile), wherever they show: as themselves in the Index, or as a
 * Browse copy or mix of them (BrowsePicks), which would otherwise try to fetch them from an add-on.
 */
object Synthetic {
    private fun ours(a: Addon) = a.id == GroupRows.ID || a.id == ProfileNew.ID

    /** The row of ours [c] is (itself, or the one row a Browse copy copies); null otherwise. */
    fun of(a: Addon, c: Addon.Catalog): Pair<Addon, Addon.Catalog>? {
        if (ours(a)) return a to c
        if (!app.stremiolite.BrowsePicks.owns(a)) return null
        return app.stremiolite.BrowsePicks.partsOf(c)?.singleOrNull()?.takeIf { ours(it.first) }
    }

    private fun metas(a: Addon, c: Addon.Catalog): Pair<List<app.stremiolite.Meta>, Map<String, String>>? = when (a.id) {
        GroupRows.ID -> GroupRows.metas(c)?.let { it to emptyMap() }
        ProfileNew.ID -> { ProfileNew.ensure(); ProfileNew.picksFor(c.type)?.let { l -> l.map { it.meta() } to l.associate { it.id to it.why } } }
        else -> null
    }

    private val waiting = java.util.Collections.newSetFromMap(java.util.WeakHashMap<PosterRow, Boolean>())

    /** Fills a Browse pick made only of our rows (true: it was ours, filled or on its way). */
    fun fill(r: PosterRow): Boolean {
        val parts = app.stremiolite.BrowsePicks.partsOf(r.catalog) ?: return false
        if (parts.isEmpty() || parts.any { !ours(it.first) }) return false
        val got = parts.map { metas(it.first, it.second) }
        if (got.any { it == null }) { synchronized(waiting) { waiting += r }; return true }
        // A mix: taken in turn from each, without repeats.
        val lists = got.map { it!!.first }
        val out = LinkedHashMap<String, app.stremiolite.Meta>()
        var i = 0
        while (lists.any { i < it.size }) { lists.forEach { l -> l.getOrNull(i)?.let { out.putIfAbsent(it.id, it) } }; i++ }
        r.stale = false
        r.items = out.values.toList()
        r.captions = got.fold(emptyMap()) { acc, p -> acc + p!!.second }
        return true
    }

    /** Our rows are ready (or changed): the Browse picks waiting on them filled now. */
    fun ready() { synchronized(waiting) { waiting.toList() }.forEach { synchronized(waiting) { waiting.remove(it) }; fill(it) } }
}
