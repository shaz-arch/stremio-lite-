package app.stremiolite

/** One search of every add-on catalogue that can, as the poster Search shows it. [changed] runs as answers come in. */
class SearchRun(private val app: MainActivity, val query: String, private val changed: () -> Unit) {
    private val sources = Home.rowAddons().filter { !it.isLocal }.flatMap { a ->
        a.catalogs.filter { it.searchable && !AiSearch.isAiCatalog(it) }.map { c -> a to c }
    }
    // Kept in catalogue order, so the results don't jump about as they arrive.
    private val got = arrayOfNulls<List<Meta>>(sources.size)
    private var answered = 0
    private var failed = 0
    private var stopped = false
    var channels: List<LiveTv.Channel> = emptyList(); private set
    var groups = SearchRank.Groups<Pair<Addon, Meta>>(emptyList(), emptyList(), emptyList(), emptyList(), emptyList()); private set
    val done get() = answered >= sources.size
    val any get() = groups.run { best.isNotEmpty() || films.isNotEmpty() || shows.isNotEmpty() || collections.isNotEmpty() || other.isNotEmpty() }

    val status: String get() = when {
        sources.isEmpty() -> "None of your add-ons can search."
        !done -> "Searching ${sources.size} catalogues… $answered done"
        any -> "Results for \"$query\"" + if (failed > 0) "  ·  $failed didn't answer" else ""
        failed == sources.size -> "Couldn't search just now. Press Search to try again."
        else -> "Nothing found for \"$query\""
    }

    fun start() {
        Live.search(app, query) { if (!stopped) { channels = it; changed() } }
        sources.forEachIndexed { i, (a, c) ->
            val url = CataloguePages.searchUrl(a, c, query)
            Net.async({ Catalogs.parse(Net.get(url, timeoutMs = 12_000)) }) { r ->
                if (stopped) return@async
                answered++
                r.onSuccess { got[i] = it }.onFailure { failed++ }
                work()
                changed()
            }
        }
        changed()
    }

    fun stop() { stopped = true }

    private fun work() {
        val seen = HashSet<String>()
        val collections = HashSet<String>()
        val all = ArrayList<Pair<Addon, Meta>>()
        sources.forEachIndexed { i, (a, c) ->
            got[i]?.forEach { m ->
                if (seen.add(m.type + ":" + m.id)) { all += a to m; if (SearchRank.isCollection(m, a.name, c.type)) collections += m.id }
            }
        }
        groups = SearchRank.group(all.filter { KidsGuard.allows(app, it.second.id) }, query, { it.second }) { it.second.id in collections }
    }
}
