package app.stremonino.modern

import app.stremiolite.Facts
import app.stremiolite.Kinds
import app.stremiolite.Meta
import app.stremiolite.Rankings
import org.json.JSONArray
import org.json.JSONObject

/**
 * One judge for everything that says it knows your taste, asked in two steps:
 *  1. is it your kind of thing? The blue line's rules ([YourSimilar], core Alike), Not for me included;
 *  2. how good is it? Its IMDb rating, which only sets the order.
 * Your Top 10 (Browse and your profile), your profile's New films and New shows, the billboard's pick and the
 * blue line side of a group's matches all come from here, so they can't disagree. The earlier ways of doing it
 * are kept and switched off by [on]: turn it to false and each screen goes back to its own.
 */
object BlueLine {
    val on: Boolean get() = true

    /** Rated under this, a title isn't put forward (your lists still show it if you look for it). */
    private const val FLOOR = 6.5
    private const val STORE = "bluematches"
    private const val DAYS = 3

    private fun seen(): Set<String> = RankModel.all().mapTo(HashSet()) { it.id } + NotForMe.ids() +
        runCatching { app.stremiolite.AccountLibrary.infos().filter { it.filmWatched || it.lastWatched > 0 }.map { it.id } }.getOrDefault(emptyList())

    /** When this changes (a score, or what wasn't for you), everything is worked out again. */
    fun sig(): String {
        val r = RankModel.all(); if (r.isEmpty()) return ""
        return "b1|" + (r.sortedBy { it.id }.joinToString(",") { it.id + "=" + it.score } + "|" + NotForMe.ids().sorted().joinToString(",") + "|" +
            YourLists.of("notme").joinToString(",") { it.id }).hashCode()
    }

    /** [m] as a pick, with its reason, when it's your kind of thing. Its facts must be known by now. */
    private fun judge(m: Meta, note: String = "", among: Set<String>? = null): ProfileNew.Pick? {
        val near = YourSimilar.best(m.id, among) ?: return null
        val rating = ProfileNew.imdb(m)
        return ProfileNew.Pick(m.id, m.type, m.name, m.year, m.poster, Kinds.of(m.id) ?: near.kind, "", near.name, rating, rating,
            YourSimilar.like(near) + (if (note.isEmpty()) "" else " · $note"))
    }

    /** Blocking: everything new, what your groups found, and your Top 10 from them. */
    fun work(key: String, sig: String): ProfileNew.Result? {
        val skip = seen()
        val thisYear = java.util.Calendar.getInstance().get(java.util.Calendar.YEAR)
        val region = java.util.Locale.getDefault().country.ifBlank { "GB" }
        val fresh = runCatching { app.stremiolite.ForYou.fresh(key, region) }.getOrDefault(emptyList()).filter { it.pick.id.startsWith("tt") && it.pick.id !in skip }
        val notes = fresh.associate { it.pick.id to it.note }
        val coming = fresh.filter { it.coming }.mapTo(HashSet()) { it.pick.id }
        val cinemeta = HomeModel.addonsNow().firstOrNull { it.id == "com.linvo.cinemeta" }
        val lists = listOf("movie", "series").associateWith { type ->
            val cat = cinemeta?.catalogs?.firstOrNull { it.type == type && (it.name.equals("New", true) || it.id == "year") }
            if (cinemeta == null || cat == null) emptyList() else (0..1).flatMap { p -> runCatching { app.stremiolite.CataloguePages.page(cinemeta, cat, p * 100) }.getOrDefault(emptyList()) }
                .filter { it.id.startsWith("tt") && it.id !in skip }.distinctBy { it.id }.take(160)
        }
        val groups = runCatching { GroupsModel.rows().flatMap { g -> GroupsModel.of(g).orEmpty() } }.getOrDefault(emptyList()).filter { it.id.startsWith("tt") && it.id !in skip }
            .map { Meta(it.id, it.type, it.name, it.year, "", "", emptyList(), "", poster = "") }
        val freshMetas = fresh.map { f -> Meta(f.pick.id, f.pick.type, f.pick.name, f.pick.year, "", "", f.genres, "", poster = "") }
        val all = (freshMetas + lists.values.flatten() + groups).distinctBy { it.id }
        if (all.isEmpty()) return null
        Facts.fetchAll(key, YourSimilar.needs() + all.map { it.id to it.type })
        YourSimilar.forget()
        val yes = all.mapNotNull { m -> runCatching { judge(m, notes[m.id].orEmpty()) }.getOrNull() }.associateBy { it.id }
        fun order(l: List<ProfileNew.Pick>) = l.sortedByDescending { it.rating }
        val out = LinkedHashMap<String, List<ProfileNew.Pick>>(); val counts = LinkedHashMap<String, String>()
        lists.forEach { (type, l) ->
            out[type] = order(l.mapNotNull { yes[it.id] })
            counts[if (type == "movie") "films" else "shows"] = "${l.size} looked at → ${out[type]!!.size} your kind of thing"
        }
        // New: this year's and last's. Rated ones first; three at most that nobody has rated yet.
        val new = yes.values.filter { (it.year.take(4).toIntOrNull() ?: thisYear) >= thisYear - 1 || it.id in notes }
        val good = order(new.filter { it.rating >= FLOOR })
        out["top"] = good + new.filter { it.rating <= 0 && it.id in notes }.take(3)
        counts["top"] = "${all.size} looked at → ${new.size} new and your kind of thing → ${good.size} rated $FLOOR or more"
        // For the billboard: anything of yours you can play now.
        out["pick"] = order(yes.values.filter { it.rating >= FLOOR && it.id !in coming }).take(40)
        return ProfileNew.Result(out, counts, System.currentTimeMillis(), sig)
    }

    // ---- a group's (or any picked titles') matches by the same rules ---------------------------------

    private fun keyOf(seeds: List<Rankings.Rank>, modern: Boolean) = seeds.sortedBy { it.id }.joinToString(",") { it.id }.hashCode().toString() + (if (modern) "m" else "")

    /** Blocking: what's like [seeds] by the blue line's rules, best rated first; kept a few days, or until a score changes. */
    fun matches(seeds: List<Rankings.Rank>, modern: Boolean): List<ProfileNew.Pick> {
        val key = Shared.text("tmdbKey"); if (key.isBlank() || seeds.isEmpty()) return emptyList()
        val skip = seen(); val s = sig(); val at = keyOf(seeds, modern)
        runCatching {
            val o = JSONObject(app.stremiolite.Platform.storage.get(STORE, at)!!)
            if (o.optString("sig") == s && System.currentTimeMillis() - o.optLong("at") < DAYS * 86_400_000L) {
                val a = o.getJSONArray("l")
                return (0 until a.length()).map { ProfileNew.read(a.getJSONObject(it)) }.filter { it.id !in skip }
            }
        }
        val thisYear = java.util.Calendar.getInstance().get(java.util.Calendar.YEAR)
        Facts.fetchAll(key, YourSimilar.needs())
        YourSimilar.forget()
        val from = seeds.filter { it.score >= 7 }.sortedByDescending { it.score }.take(8)
        val refs = Facts.several(app.stremiolite.Matches.pool(key, from.map { app.stremiolite.Matches.Seed(it.id, it.type, it.name, it.year, it.score) }, modern)) { (kind, id) ->
            Facts.byTmdb(key, kind == "tv", id)
        }.distinctBy { it.id }.filter { it.id !in skip && (!modern || (it.year.toIntOrNull() ?: thisYear) >= thisYear - 8) }
        val among = seeds.mapTo(HashSet()) { it.id }
        val out = refs.mapNotNull { r -> runCatching { judge(Meta(r.id, r.type, r.name, r.year, "", "", emptyList(), "", poster = ""), among = among) }.getOrNull() }
            // No rating, and not new: hardly anyone has seen it.
            .filter { it.rating > 0 || (it.year.toIntOrNull() ?: 0) >= thisYear - 1 }
            .sortedByDescending { it.rating }
        app.stremiolite.DebugLog.add("Blue line matches: " + from.joinToString(", ") { it.name } + " · ${refs.size} looked at, ${out.size} your kind of thing")
        if (refs.isNotEmpty()) app.stremiolite.Platform.storage.edit(STORE, mapOf(at to JSONObject().put("sig", s).put("at", System.currentTimeMillis())
            .put("l", JSONArray().apply { out.forEach { put(ProfileNew.write(it)) } }).toString()))
        return out
    }
}
