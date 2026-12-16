package app.stremonino.modern

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.stremiolite.AccountLibrary
import app.stremiolite.TasteMap
import org.json.JSONObject

/** Your taste map, summed up for the screens that show it (the Basket, Your profile, the TV's read-only map). */
object TasteSummary {
    class Thread(val theme: String, val titles: List<String>, val ids: List<String> = emptyList())
    /** [wheel]: 12 themes, 0–3. [dark]: 0–10. [sits]: your average on each spectrum, 0–10. */
    class S(val count: Int, val wheel: List<Float>, val dark: Float, val threads: List<Thread>, val sits: List<Float>) {
        val top get() = wheel.mapIndexed { i, v -> v to i }.sortedByDescending { it.first }.take(3).filter { it.first > 0.3f }.map { TasteMap.THEMES[it.second].lowercase() }
        val leans get() = sits.mapIndexedNotNull { j, v -> if (v >= 6) TasteMap.SPECTRUMS[j].second.lowercase() else if (v <= 4) TasteMap.SPECTRUMS[j].first.lowercase() else null }
    }

    /**
     * How well a title's shape (themes 0–3, spectrums 0–10) fits your map, 0–1: how far it leans the way
     * your higher scores lean, against your own average and the average title (as on the map page).
     */
    fun fitter(without: String = ""): ((List<Float>, List<Float>) -> Float)? = runCatching {
        val all = JSONObject(TasteMapStore.load()).optJSONObject("entries") ?: return null
        val list = all.keys().asSequence().filter { it != without }.mapNotNull { all.optJSONObject(it) }.filter { !it.optDouble("score").isNaN() }.toList()
        if (list.size < 3) return null
        fun arr(o: JSONObject, k: String) = o.optJSONArray(k)?.let { a -> (0 until a.length()).map { a.optDouble(it).toFloat() } }.orEmpty()
        fun vec(t: List<Float>, s: List<Float>, landed: Set<Int>) = t.mapIndexed { i, v -> (v + if (i in landed) 1.5f else 0f) / 3f } + s.map { it / 10f }
        val scores = list.map { it.optDouble("score") }
        val mean = scores.average()
        val sd = kotlin.math.sqrt(scores.sumOf { (it - mean) * (it - mean) } / scores.size).coerceAtLeast(0.5)
        val v = list.mapNotNull { o ->
            val t = arr(o, "t"); val s = arr(o, "s")
            if (t.size != 12 || s.size != 4) null else vec(t, s, o.optJSONArray("landed")?.let { a -> (0 until a.length()).map { a.optInt(it) }.toSet() }.orEmpty()) to o.optDouble("score")
        }
        if (v.size < 3) return null
        val base = (0 until 16).map { k -> v.map { it.first[k] }.average().toFloat() }
        val w = FloatArray(16)
        v.forEach { (x, sc) -> val z = ((sc - mean) / sd).toFloat(); for (k in 0 until 16) w[k] += z * (x[k] - base[k]) }
        val nw = kotlin.math.sqrt(w.sumOf { (it * it).toDouble() }).toFloat()
        if (nw == 0f) return null
        return { t: List<Float>, s: List<Float> ->
            val x = vec(t, s, emptySet()).mapIndexed { k, xv -> xv - base[k] }
            val nx = kotlin.math.sqrt(x.sumOf { (it * it).toDouble() }).toFloat()
            if (nx == 0f) 0.5f else ((x.indices.sumOf { (x[it] * w[it]).toDouble() }.toFloat() / (nx * nw)) + 1f) / 2f
        }
    }.getOrNull()

    /** The themes a title of yours is strongest on (the ones that landed for you first), from your map: "Power · Family". */
    fun themes(): Map<String, String> = runCatching {
        val all = JSONObject(TasteMapStore.load()).optJSONObject("entries") ?: return emptyMap()
        all.keys().asSequence().mapNotNull { k ->
            val o = all.optJSONObject(k) ?: return@mapNotNull null
            val t = o.optJSONArray("t")?.let { a -> (0 until a.length()).map { a.optDouble(it) } }.orEmpty()
            val landed = o.optJSONArray("landed")?.let { a -> (0 until a.length()).map { a.optInt(it) } }.orEmpty()
            val strong = landed + t.indices.filter { t[it] >= 2.0 && it !in landed }.sortedByDescending { t[it] }
            k to strong.take(2).mapNotNull { TasteMap.THEMES.getOrNull(it) }.joinToString(" · ")
        }.filter { it.second.isNotEmpty() }.toMap()
    }.getOrDefault(emptyMap())

    fun of(): S? = runCatching {
        val all = JSONObject(TasteMapStore.load()).optJSONObject("entries") ?: return null
        // Each entry with its id alongside (a copy, so the stored map isn't changed).
        val list = all.keys().asSequence().mapNotNull { k -> all.optJSONObject(k)?.let { JSONObject(it.toString()).put("__id", k) } }.toList()
        if (list.isEmpty()) return null
        fun arr(o: JSONObject, k: String) = o.optJSONArray(k)?.let { a -> (0 until a.length()).map { a.optDouble(it).toFloat() } }.orEmpty()
        fun landed(o: JSONObject) = o.optJSONArray("landed")?.let { a -> (0 until a.length()).map { a.optInt(it) } }.orEmpty()
        val scores = list.mapNotNull { o -> o.optDouble("score").takeIf { !it.isNaN() } }
        val mean = if (scores.isEmpty()) 7.0 else scores.average()
        val sd = if (scores.isEmpty()) 1.0 else kotlin.math.sqrt(scores.sumOf { (it - mean) * (it - mean) } / scores.size).coerceAtLeast(0.5)
        val t = FloatArray(12); val s = FloatArray(4); var tw = 0f
        list.forEach { o ->
            val sc = o.optDouble("score").takeIf { !it.isNaN() }
            val w = ((sc?.let { ((it - mean) / sd).coerceAtLeast(0.0) } ?: 0.0) + 0.2).toFloat()
            val th = arr(o, "t"); val sp = arr(o, "s"); val l = landed(o)
            if (th.size != 12 || sp.size != 4) return@forEach
            th.forEachIndexed { i, v -> t[i] += w * (v + if (i in l) 2 else 0) }
            sp.forEachIndexed { j, v -> s[j] += w * v }
            tw += w
        }
        if (tw == 0f) return null
        val maxT = t.maxOrNull()?.takeIf { it > 0f } ?: 1f
        val threads = TasteMap.THEMES.mapIndexed { i, name ->
            val inIt = list.filter { o ->
                val l = landed(o)
                if (l.isNotEmpty()) i in l else (o.optDouble("score").takeIf { !it.isNaN() } ?: 0.0) >= mean && (arr(o, "t").getOrNull(i) ?: 0f) >= 2f
            }
            Thread(name, inIt.map { it.optString("name") }, inIt.map { it.optString("__id") })
        }.filter { it.titles.size >= 2 }.sortedByDescending { it.titles.size }
        S(list.size, t.map { it / maxT * 3f }, s[0] / tw, threads, s.map { it / tw })
    }.getOrNull()
}

/** The taste wheel: 12 themes round, three rings out for how strong, deeper colours for darker. */
@Composable
fun TasteWheel(wheel: List<Float>, dark: Float, size: Dp, modifier: Modifier = Modifier) {
    Canvas(modifier.size(size)) {
        val c = center; val half = this.size.minDimension / 2f
        val r0 = half * 0.24f; val rw = (half - r0) / 3f
        for (k in 2 downTo 0) {
            val r = r0 + (k + 1) * rw
            for (i in 0 until 12) {
                val lit = (wheel.getOrNull(i) ?: 0f) >= k + 0.5f
                val col = if (lit) Color.hsl(i * 30f, 0.62f, (0.72f - dark * 0.042f - k * 0.03f).coerceIn(0.18f, 0.85f)) else Color(0xFF1C1915)
                drawArc(col, i * 30f - 105f + 0.8f, 28.4f, useCenter = true, topLeft = Offset(c.x - r, c.y - r), size = Size(2 * r, 2 * r))
            }
            drawCircle(Color(0xFF2E2A24), r, c, style = Stroke(1.5f))
        }
        drawCircle(Color(0xFF0F0D0A), r0, c)
    }
}

/** The Basket's Taste lab: one wide card with your wheel, opening Your profile. */
@Composable
fun ProfileShelf(pad: Dp) {
    @Suppress("UNUSED_VARIABLE") val fv = FactsModel.version
    // Each group's matches, your stats and your taste map, kept up to date in the background.
    LaunchedEffect(fv) { HabitsModel.refresh(); GroupsModel.ensure(); TasteMapModel.fill(); TastePicks.ensure() }
    val ranks = remember(Library.version) { RankModel.all() }
    val taste = remember(Library.version) { TasteSummary.of() }
    val tv = LocalTv.current
    val ring = rememberFocus()
    val shape = RoundedCornerShape(18.dp)
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("TASTE LAB", fontFamily = Mono, fontWeight = FontWeight.Bold, fontSize = T.small, color = Ink.amber, letterSpacing = 1.5.sp,
            modifier = Modifier.padding(start = pad, end = pad, top = 8.dp))
        Row(Modifier.padding(horizontal = pad).fillMaxWidth().height(if (tv) 150.dp else 132.dp).focusLook(ring, shape).clip(shape)
            .background(Ink.raised).border(1.dp, Ink.amber.copy(alpha = 0.45f), shape).clickable { Pages.open(ProfileHubPage) }.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            if (taste != null) TasteWheel(taste.wheel, taste.dark, if (tv) 118.dp else 100.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Your profile ›", fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.title, color = Ink.text, maxLines = 1)
                Text(when {
                    taste != null && taste.top.isNotEmpty() -> "Your taste: " + (taste.top + taste.leans.take(2)).joinToString(", ")
                    ranks.isNotEmpty() -> "${ranks.size} scored"
                    else -> "Score what you've watched to build it"
                }, fontFamily = Body, fontSize = T.body, color = Ink.amber, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text((if (ranks.isEmpty()) "" else "${ranks.size} scored · ") + "scores, taste map, stats, lists and groups",
                    fontFamily = Body, fontSize = T.meta, color = Ink.dim, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** Your profile at a glance: each part as a card with a snapshot of what's in it, each opening its full page. */
object ProfileHubPage : Page()

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun ProfileHubScreen(tv: Boolean) {
    @Suppress("UNUSED_VARIABLE") val fv = FactsModel.version
    @Suppress("UNUSED_VARIABLE") val lv = YourLists.version
    val ranks = remember(Library.version) { RankModel.all().sortedByDescending { it.score } }
    val toScore = remember(Library.version) {
        val scored = ranks.mapTo(HashSet()) { it.id }
        val skip = ToScore.skipped()
        AccountLibrary.infos().count { it.id.startsWith("tt") && it.type != "other" && (it.filmWatched || it.lastWatched > 0) && it.id !in scored && it.id !in skip }
    }
    val toScoreList = remember(Library.version) {
        val scored = ranks.mapTo(HashSet()) { it.id }
        val skip = ToScore.skipped()
        AccountLibrary.infos().filter { it.id.startsWith("tt") && it.type != "other" && (it.filmWatched || it.lastWatched > 0) && it.id !in scored && it.id !in skip }
            .sortedByDescending { it.lastWatched }
    }
    val groups = remember(fv) { GroupsModel.rows() }
    val stats = HabitsModel.keptLines
    val taste = remember(Library.version) { TasteSummary.of() }
    LaunchedEffect(Unit) { TastePicks.ensure(); if (BlueLine.on) ProfileNew.ensure() }
    val cardW: Modifier = if (tv) Modifier.width(560.dp) else Modifier.fillMaxWidth()
    LazyColumn(
        Modifier.fillMaxSize().then(if (tv) Modifier else Modifier.statusBarsPadding()),
        contentPadding = PaddingValues(horizontal = Space.side(tv), vertical = Space.top(tv)),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { ScreenTop("Your profile", tv, back = { Pages.back() }, line = "What you've told the app about your taste, and what it has worked out from what you watch.") }
        item {
            androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                HubCard("Your taste map", cardW, { Pages.open(if (tv) TasteMapViewPage else TasteMapPage) }) {
                    if (taste == null) Snap("Your titles on a wheel: your threads and what lifts your top scores. It fills in as you score.")
                    else Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        TasteWheel(taste.wheel, taste.dark, 112.dp)
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text((taste.top + taste.leans.take(2)).joinToString(", "), fontFamily = Body, fontSize = T.body, color = Ink.amber, maxLines = 2)
                            taste.threads.take(3).forEach { Snap("${it.theme} · ${it.titles.size}: " + it.titles.take(3).joinToString(", ")) }
                            Snap("${taste.count} on your map")
                        }
                    }
                }
                HubCard("Your groups", cardW, { Pages.open(ProfilePage) }) {
                    if (groups.isEmpty()) Snap("By kind, as you score")
                    groups.take(5).forEach { g ->
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Box(Modifier.size(10.dp).clip(CircleShape).background(KindColour.of(g.name)))
                            Text("${g.name} · ${g.members.size}", fontFamily = Body, fontSize = T.meta, color = Ink.text, maxLines = 1)
                        }
                    }
                }
                // Side by side on a TV (stacked on a phone, where three across would be too narrow to read).
                listOf("" to "Your Top 10", "movie" to "Your Top 10 films", "series" to "Your Top 10 shows").let { tops ->
                    if (tv) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        tops.forEach { (ty, name) -> TopTile(ty, name, Modifier.weight(1f)) }
                    } else tops.forEach { (ty, name) -> TopTile(ty, name, cardW) }
                }
                val recentTile: @Composable (Modifier) -> Unit = { w ->
                    HubCard("Your recent scores", w, { Pages.open(RankingsPage) }) {
                        val recent = remember(Library.version) {
                            val at = Shared.text("rankedAt").split(';').mapNotNull { e -> val i = e.lastIndexOf('='); if (i <= 0) null else e.substring(0, i) to (e.substring(i + 1).toLongOrNull() ?: 0L) }.toMap()
                            ranks.sortedByDescending { at[it.id] ?: 0L }
                        }
                        Snap(if (ranks.isEmpty()) "Score what you've watched" else "${ranks.size} scored")
                        recent.take(5).forEach { r ->
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text(r.shown, fontFamily = Mono, fontWeight = FontWeight.Bold, fontSize = T.meta, color = Ink.amber, modifier = Modifier.width(34.dp))
                                Text(r.name, fontFamily = Body, fontSize = T.meta, color = Ink.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
                val toScoreTile: @Composable (Modifier) -> Unit = { w ->
                    HubCard("Watched, not scored yet", w, { Pages.open(RankingsPage) }) {
                        Snap(if (toScoreList.isEmpty()) "Nothing waiting" else "${toScoreList.size} to score")
                        toScoreList.take(5).forEach { Text(it.name, fontFamily = Body, fontSize = T.meta, color = Ink.text, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    }
                }
                if (tv) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    recentTile(Modifier.weight(1f)); toScoreTile(Modifier.weight(1f))
                } else { recentTile(cardW); toScoreTile(cardW) }
                HubCard("Your stats", cardW, { Pages.open(HabitsPage) }) {
                    if (stats.isEmpty()) Snap("What you watch, when, and what you finish") else stats.take(4).forEach { Snap(it) }
                }
                HubCard("Your lists", cardW, { Pages.open(YourListsPage) }) {
                    val filled = YourLists.DEFS.mapNotNull { d -> YourLists.of(d.key).takeIf { it.isNotEmpty() }?.let { d.title to it } }
                    if (filled.isEmpty()) Snap("Favourites, surprises, not for you")
                    filled.take(4).forEach { (t, l) -> Snap("$t: " + l.joinToString(", ") { it.name }) }
                }
            }
        }
    }
}

@Composable
private fun TopTile(ty: String, name: String, w: Modifier) {
    HubCard(name, w, { Pages.open(ProfileTopPage(ty)) }) {
        val t = ProfileNew.top10(ty)
        if (t.isEmpty()) Snap(if (ProfileNew.result == null) "Working it out…" else if (BlueLine.on) "What's new that's like what you've scored." else "The best of what's new, through your groups, then your threads in each.")
        else t.take(5).forEachIndexed { i, p -> Text("${i + 1}  ${p.name}", fontFamily = Body, fontSize = T.meta, color = Ink.text, maxLines = 1, overflow = TextOverflow.Ellipsis) }
    }
}

@Composable
private fun Snap(text: String) = Text(text, fontFamily = Body, fontSize = T.meta, color = Ink.dim, maxLines = 2, overflow = TextOverflow.Ellipsis)

@Composable
private fun HubCard(title: String, width: Modifier, open: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val ring = rememberFocus()
    val shape = RoundedCornerShape(16.dp)
    Column(width.focusLook(ring, shape).clip(shape).background(Ink.raised).clickable { open() }.padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("$title ›", fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.title, color = Ink.text, maxLines = 1)
        content()
    }
}

/** Your taste map on the TV: to look at (it's made and corrected on the phone). */
object TasteMapViewPage : Page()

@Composable
fun TasteMapViewScreen(tv: Boolean) {
    val taste = remember { TasteSummary.of() }
    YouList(tv, TasteMapViewPage.list) {
        item { ScreenTop("Your taste map", tv, back = { Pages.back() }, line = "Made from what you've scored. Correct titles and tap what landed for you on your phone: You › Your taste map.") }
        if (taste == null) item { ListLine("Nothing on it yet", "it fills in as you score", tv) {} }
        else {
            item {
                // Focusable, so the remote lands on the page (not the side menu).
                val ring = rememberFocus()
                val shape = RoundedCornerShape(16.dp)
                Row(Modifier.focusLook(ring, shape).clip(shape).focusable().padding(8.dp), horizontalArrangement = Arrangement.spacedBy(28.dp), verticalAlignment = Alignment.CenterVertically) {
                    TasteWheel(taste.wheel, taste.dark, 260.dp)
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text((taste.top + taste.leans).joinToString(", "), fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.title, color = Ink.amber)
                        Text("${taste.count} titles on your map", fontFamily = Body, fontSize = T.meta, color = Ink.dim)
                        TasteMap.SPECTRUMS.forEachIndexed { j, (a, b) ->
                            Text("$a ${"·".repeat(1)} " + bar(taste.sits[j]) + " · $b", fontFamily = Mono, fontSize = T.meta, color = Ink.text)
                        }
                    }
                }
            }
            item { Text("Your threads", fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.title, color = Ink.text, modifier = Modifier.padding(top = 8.dp)) }
            if (taste.threads.isEmpty()) item { ListLine("None yet", "a theme shows once it's strong in two of your titles", tv) {} }
            taste.threads.forEach { th -> item { ListLine("${th.theme} · ${th.titles.size}", th.titles.take(4).joinToString(", ") + " ›", tv) { Pages.open(ThreadPage(th.theme)) } } }
        }
    }
}

/** 0–10 as a little track: ━━━━●━━━━━ */
private fun bar(v: Float): String { val at = (v / 10f * 9f).toInt().coerceIn(0, 9); return (0 until 10).joinToString("") { if (it == at) "●" else "━" } }


/** One of your threads: every title of yours in it, highest scored first. */
class ThreadPage(val theme: String) : Page()

@Composable
fun ThreadScreen(p: ThreadPage, tv: Boolean, onOpen: (app.stremiolite.Meta) -> Unit) {
    val th = remember(p.theme) { TasteSummary.of()?.threads?.firstOrNull { it.theme == p.theme } }
    val themes = remember { TasteSummary.themes() }
    val items = remember(p.theme) {
        th?.ids.orEmpty().zip(th?.titles.orEmpty()).map { (id, name) -> Triple(id, name, RankModel.of(id)) }
            .sortedByDescending { it.third?.score ?: 0.0 }
    }
    YouList(tv, p.list) {
        item { ScreenTop("${p.theme} thread", tv, back = { Pages.back() }, line = "${items.size} of your titles, where ${p.theme.lowercase()} lands for you, highest scored first.") }
        items.forEach { (id, name, r) -> item(key = id) {
            ListLine(name, listOfNotNull(r?.shown, themes[id]).joinToString("  ·  ") + " ›", tv) {
                val type = r?.type ?: app.stremiolite.Facts.known(id)?.let { if (it.seasons.isNotEmpty()) "series" else "movie" } ?: "movie"
                onOpen(app.stremiolite.Meta(id, type, name, r?.year.orEmpty(), "", "", emptyList(), "", poster = Library.poster(id)))
            }
        } }
    }
}
