package app.stremonino.modern

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.stremiolite.Meta

/**
 * The welcome, "Help us get to know you" (about a minute, skippable): three favourites from a set of
 * well-known titles, then five this-or-that pairs that each split one thing (dry or silly, real or made
 * up, tense or warm, short or long, classic or new). The titles' flavours are known in advance, so it
 * works with no Gemini key and before anything is described. Favourites count as liked (and so are
 * Your essentials straight away); the pairs count as choices.
 */
object Welcome {
    class T(val id: String, val type: String, val name: String, val tags: List<String>)
    private fun s(id: String, name: String, vararg tags: String) = T(id, "series", name, tags.toList())
    private fun f(id: String, name: String, vararg tags: String) = T(id, "movie", name, tags.toList())

    val TITLES = listOf(
        s("tt0106004", "Frasier", "sitcom", "dry humour", "witty", "90s", "short episodes"),
        s("tt0098904", "Seinfeld", "sitcom", "dry humour", "observational", "90s", "short episodes"),
        s("tt0096697", "The Simpsons", "animated comedy", "satire", "90s", "short episodes"),
        s("tt0081912", "Only Fools and Horses", "british sitcom", "classic", "80s", "warm"),
        s("tt0796264", "Gavin & Stacey", "british sitcom", "warm", "feel-good"),
        s("tt0386676", "The Office", "sitcom", "cringe comedy", "mockumentary", "short episodes"),
        s("tt2467372", "Brooklyn Nine-Nine", "sitcom", "silly", "upbeat", "short episodes"),
        s("tt10986410", "Ted Lasso", "comedy drama", "warm", "feel-good", "sport"),
        s("tt5687612", "Fleabag", "dark comedy", "witty", "british"),
        s("tt0903747", "Breaking Bad", "crime drama", "tense", "gripping", "slow burn"),
        s("tt2442560", "Peaky Blinders", "crime drama", "period", "british", "gritty"),
        s("tt2303687", "Line of Duty", "police drama", "tense", "twists", "british"),
        s("tt7660850", "Succession", "drama", "satire", "prestige", "dialogue-driven"),
        s("tt4574334", "Stranger Things", "science fiction", "80s", "adventure", "mystery"),
        s("tt0944947", "Game of Thrones", "fantasy", "epic", "violent"),
        s("tt0795176", "Planet Earth", "nature documentary", "real life", "breathtaking"),
        s("tt5189670", "Making a Murderer", "true crime", "real life", "documentary"),
        s("tt8420184", "The Last Dance", "sports documentary", "real life", "basketball"),
        s("tt1628033", "Top Gear", "motoring", "banter", "british", "entertainment"),
        f("tt0111161", "The Shawshank Redemption", "drama", "uplifting", "classic"),
        f("tt0468569", "The Dark Knight", "superhero", "action", "tense", "epic"),
        f("tt0425112", "Hot Fuzz", "action comedy", "british", "parody"),
        f("tt0125439", "Notting Hill", "romantic comedy", "british", "warm"),
        f("tt4468740", "Paddington 2", "family", "feel-good", "warm"),
    )
    private fun t(id: String) = TITLES.first { it.id == id }

    /** Each pair splits one thing. */
    val PAIRS = listOf(
        t("tt0106004") to t("tt2467372"),   // dry or silly
        t("tt0795176") to t("tt4574334"),   // real or made up
        t("tt2303687") to t("tt10986410"),  // tense or warm
        t("tt0386676") to t("tt0944947"),   // short or long
        t("tt0081912") to t("tt7660850"),   // classic or new
    )

    /** Whether to invite you: nothing kept, liked or answered yet, and not done before. */
    fun due(): Boolean = !Shared.flag("welcome.done") && TiersModel.all().isEmpty() &&
        app.stremiolite.Taste.parse(app.stremiolite.AccountLibrary.raw(app.stremiolite.Taste.ID)).none { it.id != app.stremiolite.Taste.YOU }

    fun seed() = runCatching { app.stremiolite.Flavour.seed(TITLES.associate { it.id to it.tags }) }

    fun finish(favourites: List<T>) {
        Shared.putFlag("welcome.done", true)
        val key = Account.authKey
        if (key != null) {
            var raw = app.stremiolite.AccountLibrary.raw(app.stremiolite.Taste.ID)
            favourites.forEach { f ->
                val rec = app.stremiolite.Taste.with(raw, f.id, f.type, f.name, app.stremiolite.Taste.UP, listOf("fav:welcome"))
                app.stremiolite.AccountLibrary.put(key, rec)
                raw = app.stremiolite.AccountLibrary.raw(app.stremiolite.Taste.ID)
            }
        }
        app.stremiolite.DebugLog.add("Welcome: favourites " + favourites.joinToString(", ") { it.name })
        BespokeModel.ensureNow()
    }
}

object WelcomePage : Page()

/**
 * The welcome, as questions about you rather than a list to choose from:
 *  1. What are you watching at the moment? (from your Continue watching, or search)
 *  2. This or that: titles like those, two at a time
 *  3. Anything you want to watch? (Your Top 10, or search): into your Basket
 *  4. What's the last thing you watched and loved? (your history, or search): a favourite
 * then "my turn to learn" (the Genie's six picks). Or play the Genie instead. Every step can be skipped.
 */
@Composable
fun WelcomeScreen(tv: Boolean, onOpen: (Meta) -> Unit) {
    val key = remember { Shared.text("tmdbKey") }
    var step by remember { mutableStateOf("start") }   // start, genie, watching, pairs, want, loved, flip, done
    val watching = remember { androidx.compose.runtime.mutableStateListOf<app.stremiolite.ForYou.Pick>() }
    val focus = remember(step) { androidx.compose.ui.focus.FocusRequester() }
    androidx.compose.runtime.LaunchedEffect(step) { androidx.compose.runtime.withFrameNanos { }; runCatching { focus.requestFocus() } }
    val side = Space.side(tv)
    fun finish() { Shared.putFlag("welcome.done", true); BespokeModel.ensureNow(); Pages.back() }
    fun favourite(p: app.stremiolite.ForYou.Pick, why: String) {
        Account.authKey?.let { k -> app.stremiolite.AccountLibrary.put(k, app.stremiolite.Taste.with(app.stremiolite.AccountLibrary.raw(app.stremiolite.Taste.ID), p.id, p.type, p.name, app.stremiolite.Taste.UP, listOf(why))) }
        FlavourModel.want(listOf(app.stremiolite.Flavour.Title(p.id, p.name, p.year, p.type)))
    }
    if (step == "genie") { GenieScreen(tv, onOpen) { finish() }; return }
    Column(Modifier.fillMaxSize().then(if (tv) Modifier else Modifier.statusBarsPadding()).padding(horizontal = side, vertical = Space.top(tv)),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        when (step) {
            "start" -> {
                ScreenTop("Help us get to know you", tv, back = { Pages.back() },
                    line = "Three quick questions about what you watch (skip any): it finds what's connected to what you love.")
                Button("Let's start", Modifier.focusRequester(focus), primary = true) { step = if (key.isBlank()) "done" else "watching" }
                if (Extras.on) Button("Play the Genie instead") { step = "genie" }
                Button("Not now", kind = Kind.Quiet) { Shared.putFlag("welcome.done", true); Pages.back() }
            }
            "watching" -> PickStep(tv, focus, key, "What are you watching at the moment?", "Pick up to three, from Continue watching or a search.",
                remember { Library.continuing().take(12).map { app.stremiolite.ForYou.Pick(it.id, it.type, it.name, "") } }) { picks ->
                picks.forEach { favourite(it, "now:watching") }
                watching.clear(); watching.addAll(picks)
                step = if (picks.isEmpty() || !Extras.on) "want" else "pairs"
            }
            "pairs" -> PairsStep(tv, focus, key, watching) { step = "want" }
            "want" -> {
                var top by remember { mutableStateOf<List<app.stremiolite.ForYou.Pick>?>(null) }
                androidx.compose.runtime.LaunchedEffect(Unit) {
                    ModernPlatform.async({ app.stremiolite.ForYou.fresh(key, java.util.Locale.getDefault().country.ifBlank { "GB" }).map { it.pick }.filter { it.id.startsWith("tt") }.take(14) }) { r -> top = r.getOrNull().orEmpty() }
                }
                PickStep(tv, focus, key, "Anything you want to watch?", "New, coming soon, or anything you've been meaning to. It goes in your Basket.", top ?: emptyList()) { picks ->
                    picks.forEach { p -> if (!MyQueue.inBasket(p.id)) MyQueue.toggleBasket(p.id, p.type, p.name, p.year) }
                    step = "loved"
                }
            }
            "loved" -> PickStep(tv, focus, key, "What's the last thing you watched and loved?", "From what you've watched lately, or a search.",
                remember {
                    app.stremiolite.AccountLibrary.infos().filter { (it.type == "movie" || it.type == "series") && it.lastWatched > 0 }
                        .sortedByDescending { it.lastWatched }.take(14).map { app.stremiolite.ForYou.Pick(it.id, it.type, it.name, "") }
                }) { picks ->
                picks.forEach { favourite(it, "fav:loved") }
                app.stremiolite.DebugLog.add("Welcome: watching " + watching.joinToString(", ") { it.name } + "; loved " + picks.joinToString(", ") { it.name })
                BespokeModel.ensureNow()
                step = if (Extras.on) "flip" else "done"
            }
            "flip" -> FlipCards(tv, focus) { step = "done" }
            else -> {
                ScreenTop("That's a start", tv, back = { finish() },
                    line = "Your Top 10 and Something for you are being made now. They get sharper as you watch: keep what you love, and answer the odd question when it suits you.")
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button("See Stremonino Bespoke", Modifier.focusRequester(focus), primary = true) { finish(); Pages.open(BespokePage) }
                    if (Extras.on) Button("Play the Genie") { step = "genie" }
                    Button("Done", kind = Kind.Quiet) { finish() }
                }
            }
        }
    }
}

/** One question: suggestions to pick from (up to three) and a search for anything else. */
@Composable
private fun PickStep(tv: Boolean, focus: androidx.compose.ui.focus.FocusRequester, key: String, title: String, line: String,
                     suggested: List<app.stremiolite.ForYou.Pick>, next: (List<app.stremiolite.ForYou.Pick>) -> Unit) {
    var query by remember(title) { mutableStateOf("") }
    var found by remember(title) { mutableStateOf<List<app.stremiolite.ForYou.Pick>?>(null) }
    val picked = remember(title) { androidx.compose.runtime.mutableStateListOf<app.stremiolite.ForYou.Pick>() }
    fun search() { if (query.isNotBlank() && key.isNotBlank()) ModernPlatform.async({ app.stremiolite.ForYou.search(key, query) }) { r -> found = r.getOrNull().orEmpty() } }
    ScreenTop(title, tv, line = line)
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Button(if (picked.isEmpty()) "Skip" else "Next (${picked.size})", Modifier.focusRequester(focus), primary = picked.isNotEmpty()) { next(picked.toList()) }
        if (picked.isNotEmpty()) Text(picked.joinToString(", ") { it.name }, fontFamily = Body, fontSize = T.meta, color = Ink.amber,
            modifier = Modifier.padding(top = 12.dp), maxLines = 1)
    }
    androidx.compose.material3.OutlinedTextField(
        value = query, onValueChange = { query = it }, singleLine = true, label = { Text("Search for a title") },
        modifier = Modifier.fillMaxWidth(),
        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Search),
        keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSearch = { search() }),
        colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
            focusedTextColor = Ink.text, unfocusedTextColor = Ink.text, focusedBorderColor = Ink.amber,
            unfocusedBorderColor = Ink.line, focusedLabelColor = Ink.amber, unfocusedLabelColor = Ink.dim, cursorColor = Ink.amber),
    )
    val list = found ?: suggested
    if (found != null) Text(if (list.isEmpty()) "Nothing found for \"$query\"" else "Found for \"$query\"", fontFamily = Mono, fontSize = T.small, color = Ink.dim)
    androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(if (tv) 14.dp else 10.dp)) {
        items(list.size, key = { list[it].id }) { i ->
            val p = list[i]
            val on = picked.any { it.id == p.id }
            Poster(Meta(p.id, p.type, p.name, p.year, "", "", emptyList(), "", poster = Library.poster(p.id)), tv,
                caption = if (on) "✓ picked" else p.name, mark = if (on) "✓" else "") {
                if (on) picked.removeAll { it.id == p.id } else if (picked.size < 3) picked += p
            }
        }
    }
}

/** This or that, from titles like what you're watching: two at a time, four pairs at most. */
@Composable
private fun PairsStep(tv: Boolean, focus: androidx.compose.ui.focus.FocusRequester, key: String, watching: List<app.stremiolite.ForYou.Pick>, next: () -> Unit) {
    var pairs by remember { mutableStateOf<List<Pair<app.stremiolite.ForYou.Pick, app.stremiolite.ForYou.Pick>>?>(null) }
    var i by remember { mutableStateOf(0) }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        val seeds = watching.map { app.stremiolite.ForYou.Seed(it.id, it.type, it.name) }
        ModernPlatform.async({
            val lists = seeds.map { s -> app.stremiolite.ForYou.like(key, s, 8).filter { p -> watching.none { it.id == p.id } } }
            // One from each title's likes when there are two or more (they differ most), else neighbours from one list.
            val out = ArrayList<Pair<app.stremiolite.ForYou.Pick, app.stremiolite.ForYou.Pick>>()
            val used = HashSet<String>()
            for (k in 0 until 8) {
                if (out.size >= 4) break
                val a = lists.getOrNull(k % lists.size.coerceAtLeast(1))?.firstOrNull { it.id !in used } ?: continue
                used += a.id
                val b = (if (lists.size > 1) lists.getOrNull((k + 1) % lists.size) else lists.firstOrNull())?.firstOrNull { it.id !in used } ?: continue
                used += b.id
                out += a to b
            }
            out
        }) { r -> pairs = r.getOrNull().orEmpty() }
    }
    val p = pairs
    if (p == null) { ScreenTop("This or that?", tv, line = "Finding titles like the ones you're watching…"); return }
    val pair = p.getOrNull(i)
    if (pair == null) { androidx.compose.runtime.LaunchedEffect(Unit) { next() }; return }
    androidx.compose.runtime.LaunchedEffect(i) { androidx.compose.runtime.withFrameNanos { }; runCatching { focus.requestFocus() } }
    ScreenTop("This or that?", tv, line = "${i + 1} of ${p.size} · which would you rather watch?")
    Row(horizontalArrangement = Arrangement.spacedBy(if (tv) 28.dp else 16.dp)) {
        listOf(pair.first to pair.second, pair.second to pair.first).forEachIndexed { j, (pick, other) ->
            Poster(Meta(pick.id, pick.type, pick.name, pick.year, "", "", emptyList(), "", poster = Library.poster(pick.id)), tv,
                caption = pick.name + if (pick.year.isNotEmpty()) " (${pick.year})" else "",
                modifier = if (j == 0) Modifier.focusRequester(focus) else Modifier) {
                runCatching { app.stremiolite.Signals.chose(Triple(pick.id, pick.type, pick.name), Triple(other.id, other.type, other.name)) }
                FlavourModel.want(listOf(pick, other).map { app.stremiolite.Flavour.Title(it.id, it.name, it.year, it.type) })
                i++
            }
        }
    }
    Button("Neither, skip", kind = Kind.Quiet) { i++ }
}
