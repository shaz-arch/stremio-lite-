package app.stremonino.modern

import app.stremiolite.Kinds
import app.stremiolite.Predict

/**
 * The kind gate: what kind a title is (Kinds: the same kinds as your groups), and how that kind goes for
 * you, from what you've scored and watched, and what you've put down as Not for me.
 *  - a kind you watch and score well: its scores (steadied towards your usual score);
 *  - a kind you rarely watch: pulled down a point; each Not for me in it, a little more;
 *  - a kind you've never watched, or mostly stop, or rarely watch and don't score above your usual: capped
 *    ("not your usual kind"): 50% at most, never in a Top 10;
 *  - a language you've never watched a title in (Hindi, Korean…): capped the same way.
 */
object KindGate {
    class Stat(val scores: List<Double>, val watched: Int, val stopped: Int)

    @Volatile private var cached: Pair<Long, Map<String, Stat>>? = null
    @Volatile private var meanCached = 7.0
    /** The original languages of what you've scored and watched, and how many titles' languages are known. */
    @Volatile private var langs: Pair<Set<String>, Int> = emptySet<String>() to 0

    private fun stats(without: String = ""): Map<String, Stat> {
        if (without.isEmpty()) cached?.let { if (System.currentTimeMillis() - it.first < 30_000) return it.second }
        val ranks = RankModel.all().filter { it.id != without }
        meanCached = ranks.map { it.score }.takeIf { it.isNotEmpty() }?.average() ?: 7.0
        val scores = HashMap<String, MutableList<Double>>()
        val watched = HashMap<String, Int>()
        val stopped = HashMap<String, Int>()
        val counted = HashSet<String>()
        ranks.forEach { r -> Kinds.of(r.id)?.let { k -> scores.getOrPut(k) { ArrayList() } += r.score; watched[k] = (watched[k] ?: 0) + 1; counted += r.id } }
        runCatching {
            app.stremiolite.AccountLibrary.infos().filter { (it.filmWatched || it.lastWatched > 0) && it.id !in counted && it.id != without }.forEach { i ->
                Kinds.of(i.id)?.let { k -> watched[k] = (watched[k] ?: 0) + 1 }
            }
        }
        NotForMe.ids().forEach { id -> Kinds.of(id)?.let { k -> stopped[k] = (stopped[k] ?: 0) + 1 } }
        val seenLangs = (ranks.map { it.id } + runCatching { app.stremiolite.AccountLibrary.infos().filter { it.filmWatched || it.lastWatched > 0 }.map { it.id } }.getOrDefault(emptyList()))
            .distinct().mapNotNull { app.stremiolite.Facts.known(it)?.lang?.takeIf { l -> l.isNotBlank() } }
        langs = seenLangs.toSet() to seenLangs.size
        val out = (scores.keys + watched.keys + stopped.keys).associateWith { k -> Stat(scores[k].orEmpty(), watched[k] ?: 0, stopped[k] ?: 0) }
        if (without.isEmpty()) cached = System.currentTimeMillis() to out
        return out
    }

    /** The kind of [id] (its facts, else [genres]) and how it goes for you; null when its kind isn't known. */
    fun of(id: String, genres: List<String> = emptyList(), lang: String = "", without: String = ""): Predict.Kind? {
        val kind = Kinds.of(id) ?: genres.takeIf { it.isNotEmpty() }?.let { Kinds.of(it, app.stremiolite.Flavour.known(id).orEmpty()) } ?: return null
        val all = stats(without)
        if (all.isEmpty()) return null
        // A language you don't watch in (once enough titles' languages are known to say).
        val l = lang.ifBlank { app.stremiolite.Facts.known(id)?.lang.orEmpty() }
        val (mine, known) = langs
        if (l.isNotBlank() && l != "en" && known >= 5 && l !in mine)
            return Predict.Kind(kind, meanCached - 2.5, true, "Not your usual language")
        if (kind == "Other") return null
        val mean = meanCached
        val st = all[kind]
        val most = all.values.maxOf { it.watched }.coerceAtLeast(1)
        if (st == null || st.watched == 0) return Predict.Kind(kind, mean - 2.5, true, "$kind: not your usual kind")
        if (st.stopped >= 2 && st.stopped >= st.watched) return Predict.Kind(kind, mean - 2.5, true, "$kind: not your usual kind")
        // Its scores, steadied only a little towards your usual score; and your best in it lifts the whole kind
        // (a 10 for The Last Dance says you love sports documentaries, even with nothing else to go on).
        val steady = (st.scores.sum() + mean) / (st.scores.size + 1)
        val best = st.scores.maxOrNull() ?: steady
        val base = maxOf(steady, (best + steady) / 2)
        val rare = st.watched.toDouble() / most < 0.15 && st.scores.size < 3
        // Rarely watched and scored below your usual: off the Top 10, as a kind you don't watch. Never a kind
        // you've scored three or more of, or score at your usual or above (your sports documentaries, say).
        if (st.scores.size < 3 && st.watched.toDouble() / all.values.sumOf { it.watched }.coerceAtLeast(1) < 0.08 && base < mean - 0.3)
            return Predict.Kind(kind, base - 1.5, true, "$kind: not your usual kind")
        val score = base - (if (rare) 1.0 else 0.0) - minOf(2.0, 0.7 * st.stopped)
        val label = when {
            rare -> "$kind: rarely yours"
            base >= mean + 0.3 -> "$kind: your kind"
            base <= mean - 0.5 -> "$kind: you score it lower"
            else -> kind
        }
        return Predict.Kind(kind, score, false, label)
    }

    fun forget() { cached = null }
}

/** How a title fits your taste map, as a score out of 10, when Gemini has shaped it (kept from Taste map picks). */
object MapFit {
    @Volatile private var cached: Pair<Long, ((List<Float>, List<Float>) -> Float)?>? = null

    private fun fitter(): ((List<Float>, List<Float>) -> Float)? {
        cached?.let { if (System.currentTimeMillis() - it.first < 60_000) return it.second }
        val f = runCatching { TasteSummary.fitter() }.getOrNull()
        cached = System.currentTimeMillis() to f
        return f
    }

    fun fitWith(id: String, f: (List<Float>, List<Float>) -> Float): Float? {
        val sh = app.stremiolite.TasteMap.kept(id)?.let { runCatching { org.json.JSONObject(it) }.getOrNull() } ?: return null
        val t = sh.optJSONArray("t")?.let { a -> (0 until a.length()).map { a.optDouble(it).toFloat() } } ?: return null
        val s = sh.optJSONArray("s")?.let { a -> (0 until a.length()).map { a.optDouble(it).toFloat() } } ?: return null
        return if (t.size == 12 && s.size == 4) f(t, s) else null
    }

    /** [id]'s fit (0 to 1), or null with no shape or no map yet. */
    fun fit(id: String): Float? {
        val sh = app.stremiolite.TasteMap.kept(id)?.let { runCatching { org.json.JSONObject(it) }.getOrNull() } ?: return null
        val t = sh.optJSONArray("t")?.let { a -> (0 until a.length()).map { a.optDouble(it).toFloat() } } ?: return null
        val s = sh.optJSONArray("s")?.let { a -> (0 until a.length()).map { a.optDouble(it).toFloat() } } ?: return null
        if (t.size != 12 || s.size != 4) return null
        return fitter()?.invoke(t, s)
    }

    /** The map's part: your usual score, up to three points either way by how well it fits. */
    fun part(id: String, mean: Double, fitter: ((List<Float>, List<Float>) -> Float)? = null): Pair<Double, String>? {
        val f = (if (fitter != null) fitWith(id, fitter) else fit(id)) ?: return null
        return (mean + (f - 0.5) * 6.0) to "Taste map fit ${(f * 100).toInt()}%"
    }
}
