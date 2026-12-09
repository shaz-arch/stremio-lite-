package app.stremonino.modern

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.stremiolite.Addon
import app.stremiolite.AiSearch
import app.stremiolite.CataloguePages
import app.stremiolite.Folders
import app.stremiolite.Http
import app.stremiolite.Meta
import app.stremiolite.MetaParse
import app.stremiolite.MetaSort
import app.stremiolite.SearchRank

/**
 * Search, as Classic's: every catalogue of your add-ons that can search, all at once; best matches
 * first, then collections, films and shows; recent searches; Ask AI with a Gemini key.
 */
object SearchModel {
    private lateinit var prefs: android.content.SharedPreferences
    fun init(c: Context) { prefs = c.getSharedPreferences(Profiles.name("search"), Context.MODE_PRIVATE) }

    var recent by mutableStateOf<List<String>>(emptyList())
        private set
    fun loadRecent() { recent = prefs.getString("recent", "")!!.split('\n').filter { it.isNotBlank() } }
    fun remember(q: String) {
        recent = (listOf(q) + recent.filter { !it.equals(q, ignoreCase = true) }).take(8)
        prefs.edit().putString("recent", recent.joinToString("\n")).apply()
    }
    fun clearRecent() { recent = emptyList(); prefs.edit().remove("recent").apply() }

    // The current search
    var query by mutableStateOf("")
        private set
    var ai by mutableStateOf(false)
        private set
    var sources = emptyList<Pair<Addon, Addon.Catalog>>()
        private set
    var answered by mutableIntStateOf(0)
        private set
    val errors = mutableStateListOf<String>()
    private var results = arrayOfNulls<List<Meta>>(0)
    /** Each result with the add-on it came from, in catalogue order (no repeats). */
    var found by mutableStateOf<List<Pair<Addon, Meta>>>(emptyList())
        private set
    val collections = HashSet<String>()
    var aiError by mutableStateOf<String?>(null)
        private set
    private var run = 0

    fun search(q: String) {
        val text = q.trim()
        if (text.length < 2) return
        remember(text)
        query = text; ai = false; aiError = null
        val mine = ++run
        sources = Folders.rowAddons(HomeModel.addons).filter { !it.isLocal }.flatMap { a ->
            a.catalogs.filter { it.searchable && !AiSearch.isAiCatalog(it) }.map { c -> a to c }
        }
        results = arrayOfNulls(sources.size)
        answered = 0; errors.clear(); found = emptyList(); collections.clear()
        sources.forEachIndexed { i, (a, c) ->
            ModernPlatform.async({ MetaParse.parse(Http.get(CataloguePages.searchUrl(a, c, text), timeoutMs = 12_000)) }) { r ->
                if (mine != run) return@async
                answered++
                r.onSuccess { results[i] = it }.onFailure { e -> errors += "${c.name}: ${Http.describe(e)}" }
                gather()
            }
        }
    }

    fun askAi(q: String) {
        val text = q.trim()
        if (text.length < 3) return
        query = text; ai = true; aiError = null
        val mine = ++run
        sources = emptyList(); answered = 0; errors.clear(); found = emptyList(); collections.clear()
        ModernPlatform.async({ AiSearch.ask(HomeModel.addons, text) }) { r ->
            if (mine != run) return@async
            r.onSuccess { found = it; AgeFill.fill(it.map { p -> p.second }) }.onFailure { aiError = it.message ?: Http.describe(it) }
            answered = 1
        }
    }

    private fun gather() {
        val seen = HashSet<String>()
        val all = mutableListOf<Pair<Addon, Meta>>()
        sources.forEachIndexed { i, (a, c) ->
            results[i]?.forEach { m ->
                if (seen.add(m.type + ":" + m.id)) {
                    all += a to m
                    if (SearchRank.isCollection(m, a.name, c.type)) collections += m.id
                }
            }
        }
        found = all
        if (answered >= sources.size) AgeFill.fill(all.map { it.second })
    }

    val done get() = if (ai) answered > 0 else answered >= sources.size

    /** Opening Search from Watching starts fresh: the box empty, your recent searches below. */
    /** Bumped by [fresh]: the Search tab starts over (empty box, top of the page). */
    var resets by mutableStateOf(0)
        private set
    fun fresh() { resets++; run++; query = ""; ai = false; aiError = null; found = emptyList(); errors.clear(); answered = 0; sources = emptyList() }
}

/** One group of results (Films, Shows…), opened from Search as its own list, with Sort. */
@Composable
fun SearchGroupScreen(p: Page.SearchGroup, tv: Boolean, onOpen: (Meta) -> Unit) {
    val sort = p.sort
    val marks = MyQueue.lists().marks
    @Suppress("UNUSED_VARIABLE") val ages = AgeFill.version
    val pad = Space.side(tv)
    LazyColumn(
        Modifier.fillMaxSize().then(if (tv) Modifier else Modifier.statusBarsPadding()),
        state = p.list,
        contentPadding = PaddingValues(horizontal = pad, vertical = Space.top(tv)),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                ScreenTop(p.name + ": " + p.query, tv, back = { Pages.back() }, toolbar = { ToolChip("Sort: ${sort.label}") { p.sort = MetaSort.next(sort) } })
            }
        }
        items(MetaSort.apply(Kids.visible(p.items), sort) { it }, key = { it.type + it.id }) { m -> MetaLine(m, marks[m.id] ?: "", tv) { onOpen(m) } }
    }
}

@Composable
fun SearchScreen(tv: Boolean, asTab: Boolean = false, onOpen: (Meta) -> Unit) {
    LaunchedEffect(Unit) { HomeModel.loadOnce(); SearchModel.loadRecent() }
    var text by remember { mutableStateOf(SearchModel.query) }
    var sort by Page.Search::sort
    val focus = remember { FocusRequester() }
    // On a TV the box doesn't open the keyboard just by being reached (it flashed up and away as the page
    // opened): OK opens it. Left from the box goes back to the menu, as from anything else.
    var typing by remember { mutableStateOf(!tv) }
    val keys = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    val moves = androidx.compose.ui.platform.LocalFocusManager.current
    val marks = MyQueue.lists().marks
    @Suppress("UNUSED_VARIABLE") val ages = AgeFill.version
    val pad = Space.side(tv)
    val hasAi = Shared.text("geminiKey").isNotBlank()
    LaunchedEffect(SearchModel.resets) {
        if (SearchModel.query.isEmpty()) { runCatching { Page.Search.list.scrollToItem(0) }; runCatching { focus.requestFocus() } }
    }
    LazyColumn(
        Modifier.fillMaxSize().then(if (tv) Modifier else Modifier.statusBarsPadding()),
        state = Page.Search.list,
        contentPadding = PaddingValues(horizontal = pad, vertical = Space.top(tv)),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                ScreenTop("Search", tv, back = if (asTab) null else ({ Pages.back() }))
                OutlinedTextField(
                    value = text, onValueChange = { text = it }, singleLine = true,
                    label = { Text(if (hasAi) "Film or show (or describe one, then Ask AI)" else "Film or show name") },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { SearchModel.search(text); if (tv) { typing = false; keys?.hide() } }),
                    readOnly = !typing,
                    modifier = Modifier.fillMaxWidth().focusRequester(focus)
                        .onFocusChanged { if (tv && !it.isFocused) typing = false }
                        .then(if (!tv) Modifier else Modifier.onPreviewKeyEvent { e ->
                            if (e.type != androidx.compose.ui.input.key.KeyEventType.KeyDown) return@onPreviewKeyEvent false
                            when (e.key) {
                                androidx.compose.ui.input.key.Key.DirectionCenter, androidx.compose.ui.input.key.Key.Enter,
                                androidx.compose.ui.input.key.Key.NumPadEnter -> if (!typing) { typing = true; keys?.show(); true } else false
                                androidx.compose.ui.input.key.Key.DirectionLeft -> if (!typing) { RailAsk.at = System.currentTimeMillis(); moves.moveFocus(androidx.compose.ui.focus.FocusDirection.Left); true } else false
                                androidx.compose.ui.input.key.Key.DirectionDown -> if (!typing) { moves.moveFocus(androidx.compose.ui.focus.FocusDirection.Down); true } else false
                                else -> false
                            }
                        }),
                    colors = OutlinedTextFieldDefaults.colors(focusedTextColor = Ink.text, unfocusedTextColor = Ink.text, focusedBorderColor = Ink.amber,
                        unfocusedBorderColor = Ink.line, focusedLabelColor = Ink.amber, unfocusedLabelColor = Ink.dim, cursorColor = Ink.amber),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button("Search", primary = true) { SearchModel.search(text) }
                    if (hasAi) Button("Ask AI") { SearchModel.askAi(text) }
                    // Start again: clears the box and the results.
                    if (text.isNotEmpty() || SearchModel.query.isNotEmpty()) Button("New search") { text = ""; SearchModel.fresh() }
                }
            }
        }
        val q = SearchModel.query
        if (q.isEmpty()) {
            // Recent searches as chips, one press down from the box (on a TV, without typing).
            if (SearchModel.recent.isNotEmpty()) {
                item(key = "h:recent") { Text("Recent searches", fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.body, color = Ink.dim) }
                item(key = "recent") {
                    androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(SearchModel.recent, key = { "r:$it" }) { r -> ToolChip(r) { text = r; SearchModel.search(r) } }
                        item(key = "clear") { ToolChip("Clear") { SearchModel.clearRecent() } }
                    }
                }
            }
            return@LazyColumn
        }
        // Where it stands
        item {
            when {
                SearchModel.ai && SearchModel.aiError != null -> Notice("Couldn't ask: ${SearchModel.aiError}", Mood.Problem, "Try again") { SearchModel.askAi(q) }
                SearchModel.ai && !SearchModel.done -> Notice("Asking AI about \"$q\"… (a few seconds)", Mood.Loading)
                SearchModel.ai -> Text("AI's picks for \"$q\"", fontFamily = Mono, fontSize = T.meta, color = Ink.dim)
                SearchModel.sources.isEmpty() -> Notice("None of your add-ons supports search.")
                !SearchModel.done -> Notice("Searching ${SearchModel.sources.size} catalogues… ${SearchModel.answered} done", Mood.Loading)
                SearchModel.found.isEmpty() -> Notice("Nothing found for \"$q\".")
                else -> Text("Results for \"$q\"", fontFamily = Mono, fontSize = T.meta, color = Ink.dim)
            }
        }
        if (SearchModel.ai) {
            item(key = "ai") { ResultRow("AI's picks", SearchModel.found.map { it.second }, tv, marks, onOpen, null) }
            return@LazyColumn
        }
        // As Classic: best matches first, then each kind (Collections, Films, Shows) as a row of posters,
        // with See all opening it as a list with Sort; then your Index folders and rows that match.
        @Suppress("UNUSED_VARIABLE") val kv = Kids.version
        val allowed = Kids.visible(SearchModel.found.map { it.second }).mapTo(HashSet()) { it.id }
        val g = SearchRank.group(SearchModel.found.filter { it.second.id in allowed }, q, { it.second }) { it.second.id in SearchModel.collections }
        if (g.best.isNotEmpty()) item(key = "best") { ResultRow("Best matches", g.best.map { it.second }, tv, marks, onOpen, null) }
        listOf("Films" to g.films, "Shows" to g.shows, "Collections" to g.collections, "Other" to g.other).forEach { (name, list) ->
            if (list.isNotEmpty()) item(key = "g:$name") {
                val metas = list.map { it.second }
                ResultRow(name, metas, tv, marks, onOpen) { Pages.open(Page.SearchGroup(name, q, metas)) }
            }
        }
        // Your Index folders and rows whose names match ("nature" → Documentaries › Nature): instant, no add-ons asked.
        val places = IndexSearch.find(q)
        if (places.isNotEmpty()) {
            item(key = "h:places") { Text("Folders & rows", fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.title, color = Ink.text, modifier = Modifier.fillMaxWidth().padding(top = 6.dp)) }
            items(places, key = { "place:" + it.key }) { pl -> ListLine(pl.name, pl.where + " ›", tv, pl.open) }
        }
        if (SearchModel.errors.isNotEmpty()) item {
            Text(SearchModel.errors.joinToString("\n"), fontFamily = Mono, fontSize = T.small, color = Ink.dim)
        }
    }
}

/** A group of results as a row of posters (names under them: there's no band on Search), and See all. */
@Composable
private fun ResultRow(title: String, metas: List<Meta>, tv: Boolean, marks: Map<String, String>, onOpen: (Meta) -> Unit, seeAll: (() -> Unit)?) {
    Column(Modifier.padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.then(if (!tv && seeAll != null) Modifier.clickable(onClick = seeAll) else Modifier),
            verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.title, color = Ink.text)
            Text("${metas.size}", fontFamily = Mono, fontSize = T.meta, color = Ink.dim)
            if (!tv && seeAll != null) Text("See all ›", fontFamily = Body, fontSize = T.meta, color = Ink.amber)
        }
        PinOnTv(tv, 0.dp) {
            androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(Space.beside(tv)), contentPadding = PaddingValues(vertical = if (tv) 6.dp else 0.dp)) {
                items(metas.take(20), key = { it.type + it.id }) { m -> Poster(m, tv, mark = marks[m.id] ?: "") { onOpen(m) } }
                if (seeAll != null && (tv || metas.size > 20)) item(key = "all") { SeeAllTile(title, seeAll) }
            }
        }
    }
}

/** The last tile of a results row: the whole group as a list, with Sort. */
@Composable
private fun SeeAllTile(title: String, click: () -> Unit) {
    val ring = rememberFocus()
    val shape = androidx.compose.foundation.shape.RoundedCornerShape(10.dp)
    val tv = LocalTv.current
    androidx.compose.foundation.layout.Box(
        Modifier.size(if (tv) 130.dp else 110.dp, if (tv) 195.dp else 165.dp).focusLook(ring, shape, rest = Ink.line, grow = true).clip(shape)
            .background(if (ring.on) Ink.raised else androidx.compose.ui.graphics.Color.Transparent).clickable(onClick = click).padding(12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("See all", fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.title, color = Ink.amber)
            Text(title, fontFamily = Body, fontSize = T.label, color = Ink.dim, maxLines = 2)
        }
    }
}


/** Search › Folders & rows: Index folders and rows (and Browse rows) whose names hold every word typed. */
object IndexSearch {
    class Place(val key: String, val name: String, val where: String, val open: () -> Unit)

    fun find(q: String, max: Int = 8): List<Place> {
        val words = q.lowercase().split(Regex("\\s+")).filter { it.length > 1 }
        if (words.isEmpty()) return emptyList()
        fun hit(s: String) = s.lowercase().let { n -> words.all { it in n } }
        val entries = HomeModel.entries()
        val d = Shared.layout()
        val out = ArrayList<Place>()
        val seen = HashSet<String>()
        fun walk(n: app.stremiolite.Layout.Node, trail: List<String>) {
            for (f in n.folders) {
                val t = trail + f.name
                if (hit(f.name) && seen.add("f:" + f.path)) out += Place("f:" + f.path, f.name, "folder · Index › " + trail.joinToString(" › ").ifEmpty { "top" } + " · ${f.count} rows") { Pages.open(Page.Folder(f)) }
                walk(f, t)
            }
            for (e in n.rows) {
                val k = app.stremiolite.Folders.rowKey(e.addon, e.catalog)
                if (hit(e.name) && seen.add("r:" + k)) out += Place("r:" + k, e.name, "row · Index › " + trail.joinToString(" › ")) {
                    Pages.open(Page.Catalogue(e.addon, e.catalog, e.name, asList = true))
                }
            }
        }
        walk(app.stremiolite.Layout.tree(entries, d), emptyList())
        app.stremiolite.Layout.front(entries, d).forEach { e ->
            val k = app.stremiolite.Folders.rowKey(e.addon, e.catalog)
            if (hit(e.name) && seen.add("r:" + k)) out += Place("r:" + k, e.name, "row · Browse") { Pages.open(Page.Catalogue(e.addon, e.catalog, e.name)) }
        }
        // Folders first, then rows; whole-name matches before partial ones.
        return out.sortedWith(compareBy<Place>({ !it.key.startsWith("f:") }, { it.name.lowercase() != q.trim().lowercase() })).take(max)
    }
}
