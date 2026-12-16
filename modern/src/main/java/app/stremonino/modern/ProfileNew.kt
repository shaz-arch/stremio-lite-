package app.stremonino.modern

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import app.stremiolite.Kinds
import app.stremiolite.Meta
import app.stremiolite.TasteMap
import org.json.JSONArray
import org.json.JSONObject

/**
 * Your profile as a filter over Cinemeta's New films and New shows (their own rows stay as they are):
 *  1. your groups (Taste lab): a title is kept only if it's the kind of one of your groups, in a language
 *     that group's titles are in;
 *  2. your threads within that group: it has to lean the way that group's titles lean on your taste map
 *     (Gemini shapes the ones that got this far, kept);
 *  3. what's left is ranked by how well it fits you: the group's scores, the fit, how alike it is to the
 *     group's closest title, then its rating.
 * Two rows in the Index (folder "Your profile"), worked out once a day.
 */
object ProfileNew {
    const val ID = "stremonino.profile"
    val addon = app.stremiolite.Addon(
        ID, false, "Your profile", "1", "https://stremonino.local/profile/manifest.json",
        listOf("movie", "series"), listOf("catalog"),
        listOf(
            app.stremiolite.Addon.Catalog("movie", "profile-new", "Your profile: New films", emptyList()),
            app.stremiolite.Addon.Catalog("series", "profile-new", "Your profile: New shows", emptyList()),
        ),
    )

    class Pick(val id: String, val type: String, val name: String, val year: String, val poster: String,
               val group: String, val thread: String, val like: String, val fit: Double, val rating: Double = 0.0,
               /** Its reason in full ("Like Arcane 10 · adult animated drama"), when it came from the blue line. */ val say: String = "") {
        val why get() = if (say.isNotEmpty()) say else listOf(group, thread, if (like.isNotEmpty()) "like $like" else "").filter { it.isNotEmpty() }.joinToString(" · ")
        fun meta() = Meta(id, type, name, year, if (rating > 0) String.format(java.util.Locale.UK, "%.1f", rating) else "", "", emptyList(), "", poster = poster.ifEmpty { Library.poster(id) })
    }
    class Result(val picks: Map<String, List<Pick>>, val counts: Map<String, String>, val at: Long, val sig: String)

    private val STORE get() = if (BlueLine.on) "profilenew-blue" else "profilenew"
    var result by mutableStateOf<Result?>(null)
        private set
    @Volatile private var busy = false
    private var loaded = false
    private val shown = java.util.Collections.newSetFromMap(java.util.WeakHashMap<PosterRow, Boolean>())

    private fun sig() = if (BlueLine.on) runCatching { BlueLine.sig().let { b -> if (b.isEmpty()) "" else b + "|" + GroupsModel.rows().count { GroupsModel.of(it) != null } } }.getOrDefault("") else runCatching { GroupsModel.rows().joinToString(",") { it.key + ":" + it.members.size } }.getOrDefault("")

    private fun load() {
        if (loaded) return
        loaded = true
        result = runCatching {
            val o = JSONObject(app.stremiolite.Platform.storage.get(STORE, "now") ?: return)
            if (o.optInt("v") < 3) return   // from before IMDb ratings: worked out again
            val p = o.getJSONObject("picks")
            val c = o.optJSONObject("counts")
            Result(p.keys().asSequence().associateWith { t ->
                val a = p.getJSONArray(t)
                (0 until a.length()).map { read(a.getJSONObject(it)) }
            }, c?.keys()?.asSequence()?.associateWith { c.optString(it) }.orEmpty(), o.getLong("at"), o.optString("sig"))
        }.getOrNull()
    }

    internal fun read(o: JSONObject) = Pick(o.getString("id"), o.getString("type"), o.getString("name"), o.optString("year"), o.optString("poster"),
        o.optString("group"), o.optString("thread"), o.optString("like"), o.optDouble("fit"), o.optDouble("rating", 0.0), o.optString("say"))
    internal fun write(x: Pick): JSONObject = JSONObject().put("id", x.id).put("type", x.type).put("name", x.name).put("year", x.year).put("poster", x.poster)
        .put("group", x.group).put("thread", x.thread).put("like", x.like).put("fit", x.fit).put("rating", x.rating).put("say", x.say)

    private fun save(r: Result) {
        val p = JSONObject()
        r.picks.forEach { (t, l) -> p.put(t, JSONArray().apply { l.forEach { x -> put(write(x)) } }) }
        val c = JSONObject(); r.counts.forEach { (k, v) -> c.put(k, v) }
        app.stremiolite.Platform.storage.edit(STORE, mapOf("now" to JSONObject().put("v", 3).put("at", r.at).put("sig", r.sig).put("picks", p).put("counts", c).toString()))
    }

    /** Worked out again when a day old, when your groups change, or [force]. */
    fun ensure(force: Boolean = false) {
        load()
        val r = result
        val s = sig()
        // A result from before Your Top 10 was part of it: worked out again.
        val whole = r?.picks?.containsKey("top") == true
        if (busy || s.isEmpty() || (!force && r != null && whole && r.sig == s && System.currentTimeMillis() - r.at < 20 * 3_600_000L)) return
        val key = Shared.text("tmdbKey"); val gemini = Shared.text("geminiKey")
        if (key.isBlank()) return
        busy = true
        ModernPlatform.async({ if (BlueLine.on) BlueLine.work(key, s) else work(key, gemini, s) }) { res ->
            busy = false
            res.getOrNull()?.let { x ->
                result = x; save(x); refill()
                app.stremiolite.DebugLog.add("Your profile rows: " + x.counts.entries.joinToString(" · ") { "${it.key}: ${it.value}" })
            }
            res.exceptionOrNull()?.let { app.stremiolite.DebugLog.add("Your profile rows: couldn't (${it.message})") }
        }
    }

    private fun vec(t: List<Float>, s: List<Float>, landed: Set<Int>) = t.mapIndexed { i, v -> (v + if (i in landed) 1.5f else 0f) / 3f } + s.map { it / 10f }
    private fun cos(a: List<Float>, b: List<Float>): Double {
        var d = 0.0; var na = 0.0; var nb = 0.0
        for (i in a.indices) { d += a[i] * b[i]; na += a[i] * a[i]; nb += b[i] * b[i] }
        return if (na == 0.0 || nb == 0.0) 0.0 else d / kotlin.math.sqrt(na * nb)
    }
    private fun arr(o: JSONObject?, k: String) = o?.optJSONArray(k)?.let { a -> (0 until a.length()).map { a.optDouble(it).toFloat() } }.orEmpty()
    private fun shape(id: String): Pair<List<Float>, List<Float>>? {
        val o = TasteMap.kept(id)?.let { runCatching { JSONObject(it) }.getOrNull() } ?: return null
        val t = arr(o, "t"); val s = arr(o, "s")
        return if (t.size == 12 && s.size == 4) t to s else null
    }

    /**
     * A title's IMDb rating (the same one its page shows): the row's own, else one kept from before, else
     * Cinemeta's (looked up once, kept); TMDB's audience score only when IMDb has none.
     */
    /** A title's rating as its page shows it (its details, looked up once and kept); the row's if there's none. */
    internal fun imdb(m: Meta): Double {
        PosterFacts.ratingValue(m.id, m.type)?.let { return it }
        runCatching {
            val all = HomeModel.addonsNow()
            val f = app.stremiolite.TitleDetails.load(all, HomeModel.metaSource(all, m.type, m.id), m.type, m.id)
            f.rating.trim().toDoubleOrNull()?.takeIf { it > 0 }?.let { app.stremiolite.Predict.merit(m.id, it.toString()); return it }
        }
        return m.rating.toDoubleOrNull()?.takeIf { it > 0 } ?: 0.0
    }

    private fun work(key: String, gemini: String, s: String): Result? {
        val groups = GroupsModel.rows()
        if (groups.isEmpty()) return null
        val cinemeta = HomeModel.addonsNow().firstOrNull { it.id == "com.linvo.cinemeta" } ?: return null
        val skip = RankModel.all().mapTo(HashSet()) { it.id } + NotForMe.ids() +
            runCatching { app.stremiolite.AccountLibrary.infos().filter { it.filmWatched || it.lastWatched > 0 }.map { it.id } }.getOrDefault(emptyList())
        // Your taste map: each title's shape, score and the themes that landed, for the groups' threads.
        val entries = runCatching { JSONObject(TasteMapStore.load()).optJSONObject("entries") }.getOrNull()
        val onMap = entries?.keys()?.asSequence()?.mapNotNull { k -> entries.optJSONObject(k)?.let { k to it } }?.toMap().orEmpty()
        val mapScores = onMap.values.mapNotNull { it.optDouble("score").takeIf { d -> !d.isNaN() } }
        val mean = mapScores.takeIf { it.isNotEmpty() }?.average() ?: 7.0
        val sd = if (mapScores.isEmpty()) 1.0 else kotlin.math.sqrt(mapScores.sumOf { (it - mean) * (it - mean) } / mapScores.size).coerceAtLeast(0.5)
        fun entryVec(o: JSONObject): List<Float>? {
            val t = arr(o, "t"); val sp = arr(o, "s")
            if (t.size != 12 || sp.size != 4) return null
            val landed = o.optJSONArray("landed")?.let { a -> (0 until a.length()).map { a.optInt(it) }.toSet() }.orEmpty()
            return vec(t, sp, landed)
        }
        val all = onMap.values.mapNotNull { entryVec(it) }
        val base = if (all.isEmpty()) null else (0 until 16).map { k -> all.map { it[k] }.average().toFloat() }
        val rankMean = RankModel.all().map { it.score }.takeIf { it.isNotEmpty() }?.average() ?: 7.0

        // Each group: its languages, and its leaning on your map (its titles, the higher-scored counting more).
        class G(val row: GroupsModel.Row, val langs: Set<String>, val lean: List<Float>?, val members: List<Pair<String, List<Float>>>)
        val gs = groups.map { g ->
            val langs = g.members.mapNotNull { app.stremiolite.Facts.known(it.id)?.lang?.takeIf { l -> l.isNotBlank() } }.toSet().ifEmpty { setOf("en") }
            val mem = g.members.mapNotNull { m -> onMap[m.id]?.let { o -> entryVec(o)?.let { v -> Triple(m.id, v, o.optDouble("score").takeIf { !it.isNaN() } ?: m.score) } } }
            val lean = if (mem.isEmpty() || base == null) null else {
                val w = mem.map { (((it.third - mean) / sd) + 1.0).coerceAtLeast(0.2) }
                (0 until 16).map { k -> (mem.indices.sumOf { i -> w[i] * (mem[i].second[k] - base[k]) } / w.sum()).toFloat() }
            }
            G(g, langs, lean, mem.map { it.first to it.second })
        }.associateBy { it.row.name }

        // One title through the layers: its group (kind and language), then the group's threads, then its rank.
        fun judge(metas: List<Meta>): Pair<Int, List<Pick>> {
            runCatching { app.stremiolite.Facts.fetch(key, metas.map { it.id to it.type }, max = 160) }
            val inGroups = metas.mapNotNull { m ->
                val kind = Kinds.of(m.id) ?: Kinds.of(m.genres.map { it.lowercase() }, emptyList())
                val g = gs[kind] ?: return@mapNotNull null
                val lang = app.stremiolite.Facts.known(m.id)?.lang.orEmpty()
                if (lang.isBlank() || lang !in g.langs) return@mapNotNull null
                m to g
            }
            val need = inGroups.filter { shape(it.first.id) == null }.map { TasteMap.Title(it.first.id, it.first.type, it.first.name, it.first.year) }
            if (gemini.isNotBlank()) need.chunked(10).forEach { runCatching { TasteMap.shapes(gemini, it) } }
            val picks = inGroups.mapNotNull { (m, g) ->
                val sh = shape(m.id)
                val lean = g.lean
                var fit = 0.5; var thread = ""; var like = ""; var likeSim = 0.0
                if (sh != null && lean != null && base != null) {
                    val x = vec(sh.first, sh.second, emptySet())
                    fit = (cos(x.mapIndexed { k, v -> v - base[k] }, lean) + 1) / 2
                    if (fit < 0.55) return@mapNotNull null
                    thread = (0 until 12).maxByOrNull { i -> sh.first[i] * lean[i].coerceAtLeast(0f) }?.takeIf { i -> lean[i] > 0f && sh.first[i] >= 1f }?.let { TasteMap.THEMES[it] }.orEmpty()
                    g.members.maxByOrNull { cos(x, it.second) }?.let { (id, v) -> likeSim = cos(x, v); like = RankModel.of(id)?.name?.replace(Regex("\\s*\\(\\d{4}\\)"), "").orEmpty() }
                } else if (lean != null && gemini.isNotBlank()) return@mapNotNull null   // couldn't shape it: left out, not guessed
                val groupAvg = g.row.members.map { it.score }.average()
                val rating = imdb(m)
                val score = (groupAvg - rankMean) + fit * 4 + likeSim * 1.5 + rating / 10 * 0.5
                Pick(m.id, m.type, m.name, m.year, m.poster, g.row.name, thread, like, score, rating)
            }.sortedByDescending { it.fit }
            return inGroups.size to picks
        }

        val out = HashMap<String, List<Pick>>()
        val counts = LinkedHashMap<String, String>()
        for (type in listOf("movie", "series")) {
            val cat = cinemeta.catalogs.firstOrNull { it.type == type && (it.name.equals("New", true) || it.id == "year") } ?: continue
            val metas = (0..1).flatMap { p -> runCatching { app.stremiolite.CataloguePages.page(cinemeta, cat, p * 100) }.getOrDefault(emptyList()) }
                .filter { it.id.startsWith("tt") && it.id !in skip }.distinctBy { it.id }.take(160)
            if (metas.isEmpty()) continue
            val (inG, picks) = judge(metas)
            out[type] = picks
            counts[if (type == "movie") "films" else "shows"] = "${metas.size} looked at → $inG in your groups → ${picks.size} fit your threads"
        }
        // Your Top 10 (Taste lab): the best sandwiches from what's new and coming where you are (TMDB).
        runCatching {
            val region = java.util.Locale.getDefault().country.ifBlank { "GB" }
            val fresh = app.stremiolite.ForYou.fresh(key, region).filter { it.pick.id.startsWith("tt") && it.pick.id !in skip }
                .map { f -> Meta(f.pick.id, f.pick.type, f.pick.name, f.pick.year, "", "", f.genres, "", poster = Library.poster(f.pick.id)) }
            if (fresh.isNotEmpty()) {
                val (inG, picks) = judge(fresh.take(160))
                out["top"] = picks
                counts["top"] = "${fresh.size.coerceAtMost(160)} new and coming → $inG in your groups → ${picks.size} fit your threads"
            }
        }
        if (out.isEmpty()) return null
        return Result(out, counts, System.currentTimeMillis(), s)
    }

    /** A row's titles, best fit first, each with why it's there. */
    fun fill(r: PosterRow) {
        synchronized(shown) { shown += r }
        ensure()
        val l = picksFor(r.catalog.type) ?: return
        r.stale = false
        r.items = l.map { it.meta() }
        r.captions = l.associate { it.id to it.why }
    }

    /** A row's picks, with the rating filter (Settings › Browse) when it's set for Your profile rows. */
    fun picksFor(type: String): List<Pick>? = result?.picks?.get(type)?.filter { RatingFilter.keep(it.meta(), RatingFilter.PROFILE) }

    /** Your Top 10: the best sandwiches, at most 3 from any one group. */
    fun top10(type: String = ""): List<Pick> {
        val all = result?.picks?.get("top").orEmpty().filter { (type.isEmpty() || it.type == type) && RatingFilter.keep(it.meta(), RatingFilter.TOP) }
        val per = HashMap<String, Int>()
        val spread = all.filter { p -> val n = per[p.group] ?: 0; if (n >= 3) false else { per[p.group] = n + 1; true } }.take(10)
        // The blue line lets few through: a short list is filled up past three of a kind, in the same order.
        return if (!BlueLine.on || spread.size == 10) spread else { val ids = (spread + all.filter { it !in spread }).take(10).toSet(); all.filter { it in ids } }
    }

    fun refillNow() = refill()
    private fun refill() { synchronized(shown) { shown.toList() }.forEach { fill(it) }; Synthetic.ready() }
}

/** See all: every title that came through, best fit first, with why, and the counts at each step. */
@Composable
fun ProfileNewScreen(type: String, tv: Boolean, onOpen: (Meta) -> Unit) {
    val r = ProfileNew.result
    androidx.compose.runtime.LaunchedEffect(Unit) { ProfileNew.ensure() }
    @Suppress("UNUSED_VARIABLE") val rv = RatingFilter.version
    val l = ProfileNew.picksFor(type).orEmpty()
    androidx.compose.foundation.lazy.LazyColumn(
        androidx.compose.ui.Modifier.fillMaxSize().then(if (tv) androidx.compose.ui.Modifier else androidx.compose.ui.Modifier.statusBarsPadding()),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = Space.side(tv), vertical = Space.top(tv)),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                ScreenTop(if (type == "movie") "New films · your profile" else "New shows · your profile", tv, back = { Pages.back() },
                    line = if (BlueLine.on) "Cinemeta's New, only what's like something you scored 7 or more, best rated first." else "Cinemeta's New, through your groups, then your threads in each group, best fit first.")
                r?.counts?.get(if (type == "movie") "films" else "shows")?.let { Text(it + (if (RatingFilter.on(RatingFilter.PROFILE)) " → ${l.size} at ${RatingFilter.label()}" else ""), fontFamily = Mono, fontSize = T.small, color = Ink.amber) }
                if (r == null) Text(if (BlueLine.on) "Working it out (a minute or so the first time)…" else "Working it out (Gemini shapes the titles that pass your groups first; a minute or two)…", fontFamily = Body, fontSize = T.label, color = Ink.dim)
            }
        }
        l.forEach { p -> item(key = p.id) { MetaLine(p.meta(), "", tv, extra = p.why + (if (p.rating > 0) "  ·  IMDb " + p.rating else "")) { onOpen(p.meta()) } } }
    }
}


class ProfileTopPage(val type: String = "") : Page()

/** Taste lab › Your Top 10: the ten best sandwiches (group · thread · like), at most three from a group. */
@Composable
fun ProfileTopScreen(type: String, tv: Boolean, onOpen: (Meta) -> Unit) {
    val r = ProfileNew.result
    @Suppress("UNUSED_VARIABLE") val rv = RatingFilter.version
    androidx.compose.runtime.LaunchedEffect(Unit) { ProfileNew.ensure() }
    val l = ProfileNew.top10(type)
    androidx.compose.foundation.lazy.LazyColumn(
        androidx.compose.ui.Modifier.fillMaxSize().then(if (tv) androidx.compose.ui.Modifier else androidx.compose.ui.Modifier.statusBarsPadding()),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = Space.side(tv), vertical = Space.top(tv)),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                ScreenTop(when (type) { "movie" -> "Your Top 10 films"; "series" -> "Your Top 10 shows"; else -> "Your Top 10" }, tv, back = { Pages.back() },
                    line = if (BlueLine.on) "What's new and coming, only what's like something you scored 7 or more, best rated on IMDb first." else "What's new and coming, through your groups, then your threads in each, best fit first; at most three from any one group.")
                r?.counts?.get("top")?.let { Text(it + (if (RatingFilter.on(RatingFilter.TOP)) " · ${RatingFilter.label()}" else ""), fontFamily = Mono, fontSize = T.small, color = Ink.amber) }
                if (r?.picks?.containsKey("top") != true) Text(if (BlueLine.on) "Working it out (a minute or so the first time)…" else "Working it out (a minute or two: the new titles are looked up and shaped first)…", fontFamily = Body, fontSize = T.label, color = Ink.dim)
                else if (l.isEmpty()) Text((if (BlueLine.on) "Nothing new is like what you've scored right now" else "Nothing came through all the layers this time") + (if (RatingFilter.on(RatingFilter.TOP)) " (with the rating filter at ${RatingFilter.label()})" else "") + ".", fontFamily = Body, fontSize = T.label, color = Ink.dim)
            }
        }
        l.forEachIndexed { i, p -> item(key = p.id) { MetaLine(p.meta(), "", tv, extra = "${i + 1} · " + p.why + (if (p.rating > 0) "  ·  IMDb " + p.rating else "")) { onOpen(p.meta()) } } }
    }
}
