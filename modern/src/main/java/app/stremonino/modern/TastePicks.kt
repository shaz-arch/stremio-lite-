package app.stremonino.modern

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.stremiolite.Meta
import app.stremiolite.TasteMap
import org.json.JSONArray
import org.json.JSONObject

/**
 * From your taste map: the new and coming films and shows (the same pool as Your Top 10), each shaped by
 * Gemini (kept, ten at a time), ranked by how they lean the way your higher scores lean (your taste map's
 * fit); and a few for each of your threads, so it isn't one kind over and over. Worked out once a day, in
 * the background.
 */
object TastePicks {
    class Pick(val id: String, val type: String, val name: String, val year: String, val fit: Float, val why: String)
    class Result(val top: List<Pick>, val threads: List<Pair<String, List<Pick>>>, val at: Long)

    private const val STORE = "tastepicks"
    var result by mutableStateOf<Result?>(null)
        private set
    @Volatile private var busy = false
    private var loaded = false

    private fun load() {
        if (loaded) return
        loaded = true
        result = runCatching {
            val o = JSONObject(app.stremiolite.Platform.storage.get(STORE, "now") ?: return)
            fun picks(a: JSONArray) = (0 until a.length()).map { a.getJSONObject(it) }.map {
                Pick(it.getString("id"), it.getString("type"), it.getString("name"), it.optString("year"), it.optDouble("fit").toFloat(), it.optString("why"))
            }
            val th = o.getJSONArray("threads")
            Result(picks(o.getJSONArray("top")), (0 until th.length()).map { th.getJSONObject(it) }.map { it.getString("theme") to picks(it.getJSONArray("picks")) }, o.getLong("at"))
        }.getOrNull()
    }

    private fun save(r: Result) {
        fun arr(l: List<Pick>) = JSONArray().apply { l.forEach { put(JSONObject().put("id", it.id).put("type", it.type).put("name", it.name).put("year", it.year).put("fit", it.fit.toDouble()).put("why", it.why)) } }
        val o = JSONObject().put("at", r.at).put("top", arr(r.top))
            .put("threads", JSONArray().apply { r.threads.forEach { (t, l) -> put(JSONObject().put("theme", t).put("picks", arr(l))) } })
        app.stremiolite.Platform.storage.edit(STORE, mapOf("now" to o.toString()))
    }

    /** Worked out again when a day old (or [force]). */
    fun ensure(force: Boolean = false) {
        if (BlueLine.on) return
        load()
        val r = result
        if (busy || (!force && r != null && System.currentTimeMillis() - r.at < 20 * 3_600_000L)) return
        val key = Shared.text("tmdbKey"); val gemini = Shared.text("geminiKey")
        if (key.isBlank() || gemini.isBlank()) return
        busy = true
        val region = java.util.Locale.getDefault().country.ifBlank { "GB" }
        val seen = RankModel.all().mapTo(HashSet()) { it.id }
        ModernPlatform.async({ work(key, gemini, region, seen) }) { res ->
            busy = false
            res.getOrNull()?.let { result = it; save(it); app.stremiolite.DebugLog.add("Taste map picks: ${it.top.size} in the top, ${it.threads.size} threads") }
            res.exceptionOrNull()?.let { app.stremiolite.DebugLog.add("Taste map picks: couldn't (${it.message})") }
        }
    }

    private fun work(key: String, gemini: String, region: String, scored: Set<String>): Result? {
        val fit = TasteSummary.fitter() ?: return null
        val summary = TasteSummary.of() ?: return null
        val onMap = runCatching { JSONObject(TasteMapStore.load()).optJSONObject("entries")?.keys()?.asSequence()?.toSet() }.getOrNull().orEmpty()
        val pool = app.stremiolite.ForYou.fresh(key, region)
            .filter { f -> f.pick.id.startsWith("tt") && f.pick.id !in scored && f.pick.id !in onMap }
            .filter { f -> Library.info(f.pick.id)?.let { it.filmWatched || it.lastWatched > 0 } != true }
            .filter { f -> KindGate.of(f.pick.id, f.genres.map { it.lowercase() }, f.lang)?.capped != true }
            .sortedByDescending { it.popularity }.take(120)
        if (pool.isEmpty()) return null
        val titles = pool.map { TasteMap.Title(it.pick.id, it.pick.type, it.pick.name, it.pick.year) }
        val shapes = HashMap<String, String>()
        for (chunk in titles.chunked(10)) shapes.putAll(TasteMap.shapes(gemini, chunk))
        val strong = summary.threads.map { it.theme }.toSet()
        // The kind gate: a kind you don't watch is left out here too.
        val kindOf = HashMap<String, String?>()
        val scoredPool = pool.mapNotNull { f ->
            val gate = KindGate.of(f.pick.id, f.genres.map { it.lowercase() }, f.lang)
            if (gate?.capped == true) return@mapNotNull null
            kindOf[f.pick.id] = gate?.name
            val sh = shapes[f.pick.id]?.let { runCatching { JSONObject(it) }.getOrNull() } ?: return@mapNotNull null
            val t = sh.getJSONArray("t").let { a -> (0 until a.length()).map { a.optDouble(it).toFloat() } }
            val s = sh.getJSONArray("s").let { a -> (0 until a.length()).map { a.optDouble(it).toFloat() } }
            val themes = t.indices.filter { t[it] >= 2f }.sortedByDescending { t[it] }.map { TasteMap.THEMES[it] }
            val why = (themes.filter { it in strong } + themes.filter { it !in strong }).take(2).joinToString(" · ")
            Triple(Pick(f.pick.id, f.pick.type, f.pick.name, f.pick.year, fit(t, s), why), t, s)
        }.sortedByDescending { it.first.fit }
        val top = scoredPool.take(10).map { it.first }
        val used = top.mapTo(HashSet()) { it.id }
        val threads = summary.threads.take(4).mapNotNull { th ->
            val i = TasteMap.THEMES.indexOf(th.theme)
            // The kinds this thread is made of (your Power thread: crime and drama, say): its picks are those kinds.
            val kinds = th.ids.mapNotNull { app.stremiolite.Kinds.of(it) }.filter { it != "Other" }.toSet()
            val l = scoredPool.filter { it.first.id !in used && it.second.getOrElse(i) { 0f } >= 2f &&
                (kinds.isEmpty() || kindOf[it.first.id] == null || kindOf[it.first.id] in kinds) }.take(6).map { it.first }
            used += l.map { it.id }
            if (l.isEmpty()) null else th.theme to l
        }
        return Result(top, threads, System.currentTimeMillis())
    }

    fun meta(p: Pick) = Meta(p.id, p.type, p.name, p.year, "", "", emptyList(), "", poster = Library.poster(p.id))
}

/**
 * Your Top 10 (one list, ranked by the blend: kind, taste map, closeness, rating, era), then a few for
 * each of your threads, for variety: each thread's picks are the kinds that thread is made of.
 */
@Composable
fun TastePicksScreen(tv: Boolean, onOpen: (Meta) -> Unit) {
    val r = TastePicks.result
    androidx.compose.runtime.LaunchedEffect(Unit) { TastePicks.ensure(); BespokeModel.ensure() }
    val top = BespokeModel.lists?.get(app.stremiolite.Bespoke.NEW).orEmpty()
    val inTop = top.mapTo(HashSet()) { it.id }
    YouList(tv, TastePicksPage.list) {
        item { ScreenTop("Your Top 10 and threads", tv, back = { Pages.back() },
            line = "New and coming, ranked by your kinds, your taste map, the titles you scored, rating and how new. Then a few for each of your threads. Worked out once a day.") }
        if (top.isNotEmpty()) item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Your Top 10", fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.title, color = Ink.text)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(if (tv) 14.dp else 10.dp), contentPadding = PaddingValues(vertical = if (tv) 6.dp else 0.dp)) {
                    items(top, key = { it.id }) { s ->
                        val m = Meta(s.id, s.type, s.name, s.year, "", "", emptyList(), "", poster = Library.poster(s.id))
                        Poster(m, tv, caption = Predicted.top10(s)) { onOpen(m) }
                    }
                }
            }
        }
        if (r == null) item { Text("Threads: working them out (Gemini shapes the new titles first; a minute or so)…", fontFamily = Body, fontSize = T.label, color = Ink.dim) }
        else r.threads.forEach { (theme, l) ->
            val left = l.filter { it.id !in inTop }.take(4)
            if (left.isNotEmpty()) item { PickRow("For your $theme thread", left, tv, onOpen) }
        }
    }
}

object TastePicksPage : Page()

@Composable
private fun PickRow(title: String, l: List<TastePicks.Pick>, tv: Boolean, onOpen: (Meta) -> Unit, numbered: Boolean = false) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(title, fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.title, color = Ink.text)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(if (tv) 14.dp else 10.dp), contentPadding = PaddingValues(vertical = if (tv) 6.dp else 0.dp)) {
            items(l.withIndex().toList(), key = { it.value.id }) { (i, p) ->
                Poster(TastePicks.meta(p), tv, caption = (if (numbered) "${i + 1} · " else "") + p.why) { onOpen(TastePicks.meta(p)) }
            }
        }
    }
}
