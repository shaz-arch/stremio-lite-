package app.stremonino.modern

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.stremiolite.AccountLibrary
import app.stremiolite.Meta
import org.json.JSONArray
import org.json.JSONObject

/**
 * Your lists: a few fixed questions (favourite films, what surprised you…), each up to five titles in
 * your order. The order is a ranking (each title above another counts as "this one more"); titles not
 * scored yet are scored as they go in; and the lists go to Matches, as lines in what Gemini is asked.
 * Kept on the account, so every device has them.
 */
object YourLists {
    const val ID = "stremiolite:yourlists"
    const val MAX = 5

    class Item(val id: String, val type: String, val name: String, val year: String)
    class Def(val key: String, val title: String, val line: String)

    val DEFS = listOf(
        Def("films", "All-time favourite films", "The films you'd put first"),
        Def("shows", "All-time favourite shows", "The shows you'd put first"),
        Def("recent", "Recent favourites", "The best you've watched this year"),
        Def("surprised", "Surprised me", "Better than you expected"),
        Def("once", "Liked a lot, once was enough", "Glad you watched it, won't again"),
        Def("notme", "Everyone loves it, not me", "Popular, but not for you"),
    )

    var version by mutableIntStateOf(0)
        private set

    private fun all(): JSONObject = runCatching {
        JSONObject(JSONObject(AccountLibrary.raw(ID) ?: return JSONObject()).optString("name").ifEmpty { "{}" })
    }.getOrDefault(JSONObject())

    fun of(key: String): List<Item> = runCatching {
        val a = all().optJSONArray(key) ?: return emptyList()
        (0 until a.length()).mapNotNull { a.optJSONObject(it) }.map { Item(it.optString("id"), it.optString("type"), it.optString("name"), it.optString("year")) }
    }.getOrDefault(emptyList())

    fun set(key: String, list: List<Item>) {
        val o = all()
        o.put(key, JSONArray().apply { list.take(MAX).forEach { put(JSONObject().put("id", it.id).put("type", it.type).put("name", it.name).put("year", it.year)) } })
        val base = AccountLibrary.raw(ID)?.let { runCatching { JSONObject(it) }.getOrNull() } ?: app.stremiolite.Sync.newItem(ID, "other", "{}")
        AccountLibrary.put(Account.authKey, base.put("name", o.toString()).put("removed", true).put("temp", false)
            .put("_mtime", app.stremiolite.Sync.iso(System.currentTimeMillis())))
        version++
        share()
    }

    /** The order as "this one more" answers (only the ones not given already), the same as Your scores' compare question. */
    fun ranked(list: List<Item>) {
        val had = runCatching { app.stremiolite.Events.all().filter { it.kind == "prefer" }.mapTo(HashSet()) { it.id } }.getOrDefault(HashSet())
        for (i in list.indices) for (j in i + 1 until list.size) {
            val a = list[i].id; val b = list[j].id
            if ("$a>$b" !in had && "$b>$a" !in had) runCatching { app.stremiolite.Events.add("prefer", "$a>$b") }
        }
    }

    /**
     * What Matches tells Gemini about you: only "Everyone loves it, not me", as titles to avoid. Your favourites pulled Gemini
     * towards your taste in general and away from the title it was matching (they still shape your groups, made of them).
     */
    fun about(): String = DEFS.filter { it.key == "notme" }.mapNotNull { d ->
        of(d.key).takeIf { it.isNotEmpty() }?.let { l -> d.title + ": " + l.joinToString(", ") { it.name + (if (it.year.isNotBlank()) " (${it.year})" else "") } }
    }.joinToString("\n")

    /** Passes the lists to Matches (at start, and after each change). */
    fun share() { app.stremiolite.Matches.about = about() }

    fun filled() = DEFS.count { of(it.key).isNotEmpty() }
}

object YourListsPage : Page()
class YourListPage(val key: String) : Page()

@Composable
fun YourListsScreen(tv: Boolean) {
    @Suppress("UNUSED_VARIABLE") val v = YourLists.version
    YouList(tv, YourListsPage.list) {
        item { ScreenTop("Your lists", tv, back = { Pages.back() }, line = "Up to five titles each, in your order. Matches uses them to find what suits you.") }
        YourLists.DEFS.forEach { d -> item(key = d.key) {
            val l = YourLists.of(d.key)
            ListLine(d.title, if (l.isEmpty()) d.line + " ›" else "${l.size} of ${YourLists.MAX} · " + l.joinToString(", ") { it.name } + " ›", tv) {
                Pages.open(YourListPage(d.key))
            }
        } }
        item { ListLine("Would watch again", "your On repeat list ›", tv) { Pages.open(TierPage(app.stremiolite.Tiers.STAPLE)) } }
    }
}

@Composable
fun YourListScreen(page: YourListPage, tv: Boolean) {
    @Suppress("UNUSED_VARIABLE") val v = YourLists.version
    val def = YourLists.DEFS.first { it.key == page.key }
    val list = YourLists.of(page.key)
    val key = remember { Shared.text("tmdbKey") }
    var query by remember { mutableStateOf("") }
    var found by remember { mutableStateOf<List<app.stremiolite.ForYou.Pick>?>(null) }
    var scoring by remember { mutableStateOf<YourLists.Item?>(null) }
    val films = page.key == "films"; val shows = page.key == "shows"
    val watched = remember {
        val ids = list.mapTo(HashSet()) { it.id }
        AccountLibrary.infos().filter { (it.type == "movie" && !shows || it.type == "series" && !films) && (it.lastWatched > 0 || it.filmWatched) && it.id !in ids }
            .sortedByDescending { it.lastWatched }.take(40).map { app.stremiolite.ForYou.Pick(it.id, it.type, it.name, "") }
    }
    scoring?.let { s ->
        PanelShell("Score · ${s.name}", "Not scored yet: out of 10, in halves", { scoring = null }) {
            ScoreTitle(s.id, s.type, s.name, s.year, tv, compare = false) { scoring = null }
        }
    }
    fun add(p: app.stremiolite.ForYou.Pick) {
        if (list.size >= YourLists.MAX || list.any { it.id == p.id }) return
        val item = YourLists.Item(p.id, p.type, p.name, p.year)
        YourLists.set(page.key, list + item)
        if (RankModel.of(p.id) == null) scoring = item
    }
    fun move(i: Int, by: Int) {
        val j = i + by
        if (j !in list.indices) return
        val m = list.toMutableList(); val t = m[i]; m[i] = m[j]; m[j] = t
        YourLists.set(page.key, m)
    }
    // Leaving it: its order counts as "this one more" answers.
    androidx.compose.runtime.DisposableEffect(page.key) { onDispose { YourLists.ranked(YourLists.of(page.key)) } }
    YouList(tv, page.list) {
        item { ScreenTop(def.title, tv, back = { Pages.back() }, line = def.line + " · up to ${YourLists.MAX}, first is top") }
        list.forEachIndexed { i, it -> item(key = "in-" + it.id) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("${i + 1}. " + it.name + (if (it.year.isNotBlank()) " (${it.year})" else ""), fontFamily = Display, fontWeight = FontWeight.Bold,
                    fontSize = T.body, color = Ink.text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                if (i > 0) Button("Up", kind = Kind.Quiet) { move(i, -1) }
                if (i < list.size - 1) Button("Down", kind = Kind.Quiet) { move(i, 1) }
                Button("Remove", kind = Kind.Quiet) { YourLists.set(page.key, list.filter { x -> x.id != it.id }) }
            }
        } }
        if (list.size < YourLists.MAX) {
            item {
                androidx.compose.material3.OutlinedTextField(
                    value = query, onValueChange = { query = it }, singleLine = true, label = { Text("Search for a title to add") }, modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Search),
                    keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSearch = {
                        if (query.isNotBlank() && key.isNotBlank()) ModernPlatform.async({ app.stremiolite.ForYou.search(key, query) }) { r ->
                            found = r.getOrNull().orEmpty().filter { p -> (!films || p.type == "movie") && (!shows || p.type == "series") }
                        }
                    }),
                    colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Ink.text, unfocusedTextColor = Ink.text, focusedBorderColor = Ink.amber,
                        unfocusedBorderColor = Ink.line, focusedLabelColor = Ink.amber, unfocusedLabelColor = Ink.dim, cursorColor = Ink.amber),
                )
            }
            item {
                val pool = found ?: watched
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(if (found != null) "Found for \"$query\": pick one to add" else "What you've watched lately: pick one to add",
                        fontFamily = Mono, fontSize = T.small, color = Ink.dim, modifier = Modifier.padding(top = 4.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(if (tv) 14.dp else 10.dp)) {
                        items(pool.filter { p -> list.none { it.id == p.id } }, key = { it.id }) { p ->
                            Poster(Meta(p.id, p.type, p.name, p.year, "", "", emptyList(), "", poster = Library.poster(p.id)), tv, caption = p.name) { add(p) }
                        }
                    }
                }
            }
        }
    }
}
