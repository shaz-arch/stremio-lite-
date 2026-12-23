package app.stremiolite

import org.json.JSONObject

/**
 * A catalogue row opened as a text list. Titles load a page at a time
 * (most add-ons send about 100) and the next page loads as you near the bottom.
 */
object Catalogs {
    private const val LOAD_AHEAD = 15


    fun typeLabel(type: String) = MetaParse.typeLabel(type)

    fun parse(json: String): List<Meta> = MetaParse.parse(json)

    fun detail(m: Meta): String {
        val kind = when (m.type) { "movie" -> "Film"; "series" -> "Series"; else -> m.type }
        val rating = if (m.rating.isNotBlank()) "★ ${m.rating}" else ""
        return "${m.year.take(9).padEnd(9)} ${rating.padEnd(6)} ${AgeRatings.label(m.id).padEnd(if (narrow) 5 else 8)} ${kind.padEnd(6)}"
    }

    fun screen(app: MainActivity, a: Addon, c: Addon.Catalog, title: String = c.name): Screen {
        if (PosterHome.on(app)) return PosterList.row(app, a, c, title)
        val items = mutableListOf<Meta>()
        val seen = HashSet<String>()
        var fetched = 0
        var loading = false
        var ended = false
        var error: String? = null
        lateinit var screen: Screen
        lateinit var loadMore: () -> Unit

        val placeKey = "cat:${a.transportUrl}|${c.type}|${c.id}"
        // Return to the same line as last time (loading further pages if needed, up to a limit).
        var pending: Int? = app.savedPlace(placeKey)?.takeIf { it in 2..400 }
        // Row 0 is Sort; titles start at row 1.
        // Any list can be sorted: the row's own order, name, newest, oldest or highest rated.
        var sort = MetaSort.Mode.RELEVANCE
        lateinit var rebuildRef: () -> Unit
        val sortRow = Row("Sort", "◄ the row's order ►", action = {
            sort = MetaSort.next(sort)
            rebuildRef()
        })
        var shown = 0

        fun rebuild() {
            val marks = History.marks(app)
            val hide = Settings.hideWatched(app)
            val aged = KidsGuard.ageLimited(app)
            val visible = (if (hide) items.filter { marks[it.id] != Marks.WATCHED } else items)
                .let { l -> if (aged) l.filter { KidsGuard.allows(app, it.id) } else l }
                .let { l -> if (CataloguePages.isPersonal(c)) l else RowRating.apply(l, Settings.rowRating(app)) { RowRating.of(it) } }
            shown = visible.size
            sortRow.detail = "◄ " + (if (sort == MetaSort.Mode.RELEVANCE) "the row's order" else sort.label) + " ►"
            val rows = MetaSort.apply(visible, sort) { it }.mapTo(ArrayList<Row>(visible.size + 4).apply { add(sortRow) }) { m ->
                val mark = marks[m.id]
                // Play/Pause on a title while browsing puts it in (or out of) the basket.
                Row(Marks.title(mark, m.name), detail(m), opens = { Details.screen(app, a, m) }, play = PlayKind.basket {
                    BasketList.toggle(app, m.id, m.type, m.name, m.year); rebuild(); app.refresh(screen)
                }).about(m.id, m.type, m.name, poster = m.poster)
            }
            when {
                error != null -> {
                    rows += Row("Couldn't load: $error")
                    rows += Row("Try again", action = { error = null; loadMore() })
                }
                loading -> rows += Row(if (items.isEmpty()) "Loading…" else "Loading more…")
                ended -> rows += Row(if (items.isEmpty()) "This row is empty." else "──── end of list: ${items.size} titles ────")
            }
            screen.rows = rows
            pending?.let { want ->
                when {
                    want <= shown -> { screen.moveTo = want; pending = null }
                    ended || error != null -> { screen.moveTo = shown.coerceAtLeast(1); pending = null }
                }
            }
            app.refresh(screen)
            if (pending != null && !loading && !ended && error == null) Net.later(0) { loadMore() }
        }

        rebuildRef = { rebuild() }
        loadMore = {
            if (!loading && !ended) {
                loading = true
                rebuild()
                val skip = fetched
                Net.async({ CataloguePages.page(a, c, skip) }) { r ->
                    loading = false
                    r.onSuccess { page ->
                        fetched += page.size
                        var added = 0
                        for (m in page) if (seen.add(m.type + ":" + m.id)) { items += m; added++ }
                        // Stop when a page is empty or only repeats what we have (some add-ons ignore skip).
                        if (page.isEmpty() || added == 0) ended = true
                    }.onFailure { e -> error = Net.describe(e) }
                    rebuild()
                    RatingFill.fill(app, screen, items) { if (app.inStack(screen)) rebuild() }
                }
            }
        }

        screen = Screen(title, listOf(Row("Loading…")), tag = typeLabel(c.type))
        screen.key = placeKey
        screen.position = 1
        screen.onShow = {
            if (items.isEmpty() && !loading && error == null && !ended) loadMore()
            else if (items.isNotEmpty()) rebuild() // refresh ✓ marks after watching something
        }
        screen.onSelect = { pos -> if (pos >= shown + 1 - LOAD_AHEAD && error == null) loadMore() }
        return screen
    }

    /** Which add-on a row comes from and a guess at the list behind it. */
    private fun aboutRow(app: MainActivity, a: Addon, c: Addon.Catalog): Screen {
        val r = RowSource.about(a.name, c)
        return Screen(
            "About: ${c.name}",
            listOf(
                Row(info("From", r.addon)),
                Row(info("Row ID", r.id)),
                Row(info("Source", r.source)),
                Row(info("Type", r.type)),
            ),
        )
    }

    /** What the catalogue already tells us about a title. Step 4 adds full details and episodes. */
    fun preview(app: MainActivity, m: Meta): Screen {
        val rows = mutableListOf<Row>()
        rows += Row(info("Type", typeLabel(m.type).removeSuffix("s")))
        if (m.year.isNotBlank()) rows += Row(info("Year", m.year))
        if (m.rating.isNotBlank()) rows += Row(info("IMDb rating", "★ ${m.rating}"))
        if (m.runtime.isNotBlank()) rows += Row(info("Runtime", m.runtime))
        if (m.genres.isNotEmpty()) rows += Row(info("Genres", m.genres.joinToString(", ")))
        if (m.description.isNotBlank()) {
            rows += Row("────────────────────")
            wrap(m.description, app.columns()).forEach { rows += Row(it) }
        }
        rows += Row("────────────────────")
        rows += Row("Full details, seasons and streams arrive in steps 4 and 5.")
        return Screen(m.name, rows)
    }

    /** Blank for missing ratings ("", "null", "N/A"). */
    fun cleanRating(r: String) = MetaParse.cleanRating(r)

    fun wrap(text: String, width: Int): List<String> = MetaParse.wrap(text, width)
}
