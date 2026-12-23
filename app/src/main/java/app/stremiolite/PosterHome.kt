package app.stremiolite

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Typeface
import android.view.KeyEvent

/**
 * Modern's menu, Basket, Browse, Index and Search, for a stick too old for Modern: the whole screen is one view that
 * draws itself, with nothing on it but text and pictures already at their size. No blur, no fades.
 */
@SuppressLint("ViewConstructor")
class PosterHome(app: MainActivity, private val open: (Part) -> Unit) : Board(app) {
    enum class Part(val label: String, val icon: Icon) {
        BASKET("Basket", Icon.BASKET), BROWSE("Browse", Icon.GRID), INDEX("Index", Icon.FOLDER), SEARCH("Search", Icon.SEARCH), YOU("You", Icon.YOU)
    }

    private class Tile(
        val id: String, val name: String, val facts: String, val about: String, val poster: String,
        /** Continue watching: "S02E04 · 25 min left" and how far (0 to 1). */
        val note: String = "", val part: Float = 0f,
        val basket: (() -> Unit)?,
        /** The words on the poster in amber. */
        val loud: Boolean = false,
        /** What a wide tile says above the name. */
        val label: String = "",
        val go: () -> Unit,
    ) { var nameLines: List<String>? = null }

    private enum class Kind { POSTERS, WIDE, CALENDAR, /** Folders and rows, four across. */ DOORS, /** The keyboard. */ KEYS, WIDEKEYS, CHIPS }

    private class Line(val key: String, val name: String, val entry: Folders.Entry?, val kind: Kind = Kind.POSTERS) {
        var tiles: List<Tile> = emptyList()
        var state = 0            // 0 not asked, 1 loading, 2 here, 3 failed
        var failedAt = 0L
        var at = 0L              // when its titles were fetched
        var ids: List<String> = emptyList()
        var refreshing = false
        var x = -1f              // where the row has slid to
    }

    companion object {
        fun on(c: Context) = Profiles.prefsFor(c, "settings").getBoolean("posterHome", true) && onTv(c)
        /** It's drawn for a remote; a phone has Modern. */
        fun onTv(c: Context) = c.packageManager.run { hasSystemFeature("android.software.leanback") || !hasSystemFeature("android.hardware.touchscreen") }
        fun set(c: Context, on: Boolean) = Profiles.prefsFor(c, "settings").edit().putBoolean("posterHome", on).apply()
        fun slides(c: Context) = Profiles.prefsFor(c, "settings").getBoolean("posterSlide", true)
        fun setSlides(c: Context, on: Boolean) = Profiles.prefsFor(c, "settings").edit().putBoolean("posterSlide", on).apply()

        /** Who's watching, in the menu: after the five parts, though it's drawn above them. */
        private val WHO = Part.values().size
        private const val MOST = 30      // posters in a row; "See all" opens the rest

        private var latest: java.lang.ref.WeakReference<PosterHome>? = null

        /** A setting that changes what's in the rows: they're gone through again. */
        fun sift() { latest?.get()?.run { browse.lines.forEach { if (it.state == 2 && it.entry != null) it.state = 0 }; settle() } }

        /** To Search in the menu ([q]: straight to its results); false when this look isn't on. */
        fun search(app: MainActivity, q: String?): Boolean {
            val h = latest?.get() ?: return false
            if (!on(app) || !app.backTo(h)) return false
            h.closePanel()
            h.turnTo(Part.SEARCH)
            if (q != null) h.find(q) else if (h.part == Part.SEARCH) h.toKeys()
            return true
        }

        fun speed(app: MainActivity): Screen {
            val h = latest?.get()
            val s = Screen("Poster speed", emptyList())
            fun kb(b: Long) = if (b > 1_048_576) "%.1f MB".format(b / 1_048_576.0) else "${b / 1024} KB"
            fun build(): List<Row> {
                if (h == null) return listOf(Row("Move around Browse first, then come back here."))
                val m = h.smooth
                val p = h.posters
                val rt = Runtime.getRuntime()
                val mem = android.app.ActivityManager.MemoryInfo().also { (app.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager).getMemoryInfo(it) }
                return listOf(
                    Row(info("Verdict", when {
                        m.frames < 100 && m.presses < 20 -> "move around Browse a bit more first"
                        m.frames < 100 -> if (m.averagePress <= 60) "quick" else if (m.averagePress <= 120) "fine" else "slow here"
                        m.evenPercent >= 90 && m.averagePress <= 60 -> "smooth"
                        m.evenPercent >= 70 && m.averagePress <= 120 -> "fine, a little uneven"
                        else -> "slow here: try Sliding off"
                    })),
                    Row(info("Frames on time", "${m.evenPercent}% of ${m.frames}")),
                    Row(info("Late · very late", "${m.late} · ${m.bad}   worst ${m.worst} ms")),
                    Row(info("Press to screen", "${m.averagePress} ms   slowest ${m.slowestPress} ms")),
                    Row(info("Posters fetched", "${p.fetched}   ${if (p.fetched > 0) p.fetchMs / p.fetched else 0} ms, ${kb(if (p.fetched > 0) p.fetchedBytes / p.fetched else 0)} each")),
                    Row(info("Posters from disk", "${p.fromDisk}")),
                    Row(info("Making a poster", "${if (p.made > 0) p.makeMs / p.made else 0} ms")),
                    Row(info("Posters that failed", "${p.failures}")),
                    Row(info("Poster memory", "${kb(p.keptBytes.toLong())} of ${kb(p.roomBytes.toLong())}")),
                    Row(info("App memory", "${kb(rt.totalMemory() - rt.freeMemory())} of ${kb(rt.maxMemory())}")),
                    Row(info("Free on the stick", kb(mem.availMem) + if (mem.lowMemory) "  (low)" else "")),
                    Row(info("Device", "${android.os.Build.MODEL} · Android ${android.os.Build.VERSION.RELEASE} · ${h.width}×${h.height}")),
                    Row("────────────────────"),
                    Row("Sliding", "◄ ${if (slides(app)) "On" else "Off"} ►", action = { setSlides(app, !slides(app)); m.clear(); s.rows = build(); app.refresh(s) }),
                    Row("Start counting again", action = { m.clear(); s.rows = build(); app.refresh(s) }),
                    Row("Back to Classic's text Home", "►", action = { set(app, false); app.applyLook(); app.resetTo(Home.screen(app)) }),
                )
            }
            s.onShow = { s.rows = build(); app.refresh(s) }
            s.rows = build()
            s.position = if (h == null) 0 else 13
            return s
        }
    }

    private val pw = (150 * u).toInt()
    private val ph = (225 * u).toInt()
    private val step = pw + 16 * u
    private val leftEdge = 128 * u
    private val top = 262 * u
    private val pitch = 306 * u

    private val big = ink(38f, THEME.text, space)
    private val factsInk = ink(16f, THEME.title, Typeface.MONOSPACE)
    private val aboutInk = ink(17f, THEME.dim, inter)
    private val headInk = ink(23f, THEME.text, space)
    private val nameInk = ink(16f, THEME.dim, space)
    private val menuInk = ink(20f, THEME.text, space)

    /** One part of the menu that's drawn here, with its own rows and its own place in them. */
    private inner class Page {
        var lines: List<Line> = emptyList()
        val grid = PosterGrid(7).also { g -> 
            g.acrossOf = { r -> when (lines.getOrNull(r)?.kind) { Kind.WIDE -> 2; Kind.DOORS -> 4; Kind.KEYS -> 10; Kind.WIDEKEYS -> 7; Kind.CHIPS -> 5; else -> 7 } }
            g.tied = { r -> lines.getOrNull(r)?.let { it.kind == Kind.DOORS || it.kind == Kind.KEYS || it.kind == Kind.WIDEKEYS } == true }
        }
        var y = -1f
        var want = 0f
        fun put(fresh: List<Line>) {
            val on = lines.getOrNull(grid.row)?.key
            val same = fresh.map { it.key } == lines.map { it.key }
            lines = fresh
            sizes()
            // The rows have changed places: stay on the one you were on, if it's still here.
            if (!same) {
                val was = grid.row; val col = grid.column()
                grid.reset()
                val i = fresh.indexOfFirst { it.key == on }
                if (i >= 0) grid.place(i, col) else grid.place(minOf(was, fresh.size - 1), 0)
                y = -1f
                fresh.forEach { it.x = -1f }
            }
        }
        fun sizes() { grid.sizes = lines.map { if (it.kind == Kind.CALENDAR) 1 else it.tiles.size } }
    }

    private val basketPage = Page()
    private val browse = Page()
    private val index = Page()
    private val finder = Page()
    private var part = Part.BASKET
    private var settled = false      // the part has been chosen (by you, or by what there is to show)
    private val page get() = when (part) { Part.BASKET -> basketPage; Part.INDEX -> index; Part.SEARCH -> finder; else -> browse }
    private val grid get() = page.grid
    private val lines get() = page.lines
    private val calendar = CalendarGrid()
    private var dated: Map<String, List<BasketShelves.Item>> = emptyMap()

    private val bw = (400 * u).toInt()
    private fun compact(l: Line?) = l != null && l.kind != Kind.POSTERS && l.kind != Kind.WIDE && l.kind != Kind.CALENDAR
    private fun tall(l: Line) = when (l.kind) { Kind.CALENDAR -> 400 * u; Kind.DOORS -> 158 * u; Kind.KEYS, Kind.WIDEKEYS -> 58 * u; Kind.CHIPS -> 66 * u; else -> pitch }
    private fun wideOf(l: Line) = when (l.kind) { Kind.WIDE -> bw; Kind.DOORS -> (258 * u).toInt(); Kind.KEYS -> (84 * u).toInt(); Kind.WIDEKEYS -> (145 * u).toInt(); Kind.CHIPS -> (200 * u).toInt(); else -> pw }
    private fun highOf(l: Line) = when (l.kind) { Kind.DOORS -> 142 * u; Kind.KEYS, Kind.WIDEKEYS -> 50 * u; Kind.CHIPS -> 50 * u; else -> ph.toFloat() }
    private fun stepOf(l: Line) = wideOf(l) + (if (l.kind == Kind.KEYS || l.kind == Kind.WIDEKEYS) 8 else 16) * u
    /** Where a page's rows start: lower where the words at the top change with the title you're on. */
    private val base get() = when (part) { Part.INDEX -> 138 * u; Part.SEARCH -> 200 * u; else -> top }
    private var menuAt = -1          // -1: among the posters
    val smooth = Smoothness()
    private var marks: Map<String, String> = emptyMap()
    private var message = "Loading your rows…"
    private var messageAction: (() -> Unit)? = null

    val posters = Posters(app.applicationContext, pw, ph, THEME.background) { invalidate() }

    private val wide = Posters(app.applicationContext, bw, ph, THEME.background, threads = 1, share = 24) { invalidate() }

    init { latest = java.lang.ref.WeakReference(this) }

    // ---- what's in it --------------------------------------------------------------------------

    /** The rows as they're arranged now. Rows already loaded are kept. */
    fun show(entries: List<Folders.Entry>, status: String, action: (() -> Unit)?) {
        message = status
        messageAction = action
        marks = History.marks(app)
        val front = Index.front(app, entries)
        this.entries = entries
        tree = null
        val old = browse.lines.associateBy { it.key }
        val watching = watching()
        val fresh = ArrayList<Line>()
        if (watching.isNotEmpty()) fresh += (old["watching"] ?: Line("watching", "Continue watching", null)).also { it.tiles = watching; it.state = 2 }
        front.forEach { e -> val k = Folders.rowKey(e.addon, e.catalog); fresh += old[k]?.takeIf { it.name == e.name && it.entry?.addon === e.addon } ?: Line(k, e.name, e) }
        browse.put(fresh)
        if (part == Part.BASKET || !settled) fillBasket()
        if (part == Part.INDEX) fillIndex()
        settle()
    }

    // ---- the Index -----------------------------------------------------------------------------

    private var entries: List<Folders.Entry> = emptyList()
    private var tree: Layout.Node? = null
    private var folder = ""
    private var indexLine = ""
    private val spots = HashMap<String, Pair<Int, Int>>()

    private fun node(n: Layout.Node, path: String): Layout.Node? = if (n.path == path) n else n.folders.firstNotNullOfOrNull { node(it, path) }
    private fun many(n: Int, what: String) = "$n $what" + if (n == 1) "" else "s"

    /** The folder you're in, as tiles: its folders first, then its rows. */
    private fun fillIndex() {
        val root = tree ?: Layout.tree(entries, Settings.layout(app)).also { tree = it }
        val n = node(root, folder) ?: root.also { folder = "" }
        indexLine = when {
            entries.isEmpty() -> message
            n.folders.isEmpty() && n.rows.isEmpty() -> "No folders: every row is on Browse."
            else -> listOf(if (n.folders.isNotEmpty()) many(n.folders.size, "folder") else "", if (n === root) many(n.count, "row") else if (n.rows.isNotEmpty()) many(n.rows.size, "row") else "").filter { it.isNotEmpty() }.joinToString(" · ")
        }
        val tiles = n.folders.map { f -> Tile("", f.name, many(f.count, "row"), "", "", note = "folder", basket = null) { goFolder(f.path) } } +
            n.rows.map { e -> Tile("", e.name, MetaParse.typeLabel(e.catalog.type), "", "", note = "rows", basket = null) { app.push(Catalogs.screen(app, e.addon, e.catalog, e.name)) } }
        index.put(tiles.chunked(4).mapIndexed { i, four -> Line("$folder/$i", "", null, Kind.DOORS).also { it.tiles = four; it.state = 2 } })
    }

    private fun goFolder(path: String) {
        spots[folder] = index.grid.row to index.grid.column()
        val back = folder.startsWith(path)
        folder = path
        fillIndex()
        (if (back) spots[path] else null).let { index.grid.place(it?.first ?: 0, it?.second ?: 0) }
        index.want = 0f
        settle()
    }

    // ---- Search --------------------------------------------------------------------------------

    private var typed = ""
    private var run: SearchRun? = null
    /** Go to the first result when it comes, unless you've moved on. */
    private var jump = false

    private fun key(face: String, act: () -> Unit) = Tile("", face, "", "", "", basket = null) { act() }
    private val board by lazy {
        listOf("1234567890", "QWERTYUIOP", "ASDFGHJKL'", "ZXCVBNM-&:").mapIndexed { i, k ->
            Line("key$i", "", null, Kind.KEYS).also { l -> l.state = 2; l.tiles = k.map { ch -> key(ch.toString()) { type(ch.toString()) } } }
        } + Line("keys", "", null, Kind.WIDEKEYS).also { l ->
            l.state = 2
            l.tiles = listOfNotNull(key("Space") { type(" ") }, key("Delete") { typed = typed.dropLast(1) }, key("Search") { find(typed) }, key("Clear") { typed = "" },
                if (Voice.available(app)) key("Speak") { Voice.listen(app) } else null, key("On my phone") { Search.start(app) },
                if (Settings.geminiKey(app).isNotBlank()) key("Ask AI") { Search.askAi(app) } else null)
        }
    }

    private fun type(s: String) { if (typed.length < 60) typed += if (typed.isEmpty() || typed.endsWith(" ")) s else s.lowercase() }

    /** Back at the top of Search, on the letters. */
    private fun toKeys() { finder.grid.place(1, 0); finder.want = 0f; settle() }

    private fun find(q: String) {
        val t = q.trim()
        if (t.length < 2) { app.toast("Type at least two letters"); return }
        typed = t
        Search.remember(app, t)
        run?.stop()
        jump = true
        val r = SearchRun(app, t) { fillSearch(); if (part == Part.SEARCH) settle() }
        run = r
        r.start()
    }

    private fun fillSearch() {
        val r = run
        val fresh = ArrayList(board)
        fun row(key: String, name: String, list: List<Pair<Addon, Meta>>, all: Boolean) {
            if (list.isEmpty()) return
            val old = finder.lines.firstOrNull { it.key == key && it.ids == list.map { p -> p.second.id } }
            fresh += old ?: Line(key, if (all) "$name  ·  ${list.size}" else name, null).also { l ->
                l.state = 2
                l.ids = list.map { it.second.id }
                l.tiles = list.take(MOST).map { (a, m) -> tile(a, m) } +
                    if (all && list.size > 7) listOf(Tile("", "See all", name, "Opens them as a list you can sort.", "", basket = null) { app.push(PosterList.of(app, name, "\"${r?.query}\"") { list }) }) else emptyList()
            }
        }
        if (r == null) {
            val recent = Search.recent(app)
            if (recent.isNotEmpty()) (recent.map { q -> key(q) { find(q) } } + key("Clear these") { Search.forget(app); fillSearch() })
                .chunked(5).forEachIndexed { i, five -> fresh += Line("recent$i", if (i == 0) "Recent searches" else "", null, Kind.CHIPS).also { it.tiles = five; it.state = 2 } }
        } else {
            row("best", "Best matches", r.groups.best, false)
            row("films", "Films", r.groups.films, true)
            row("shows", "Shows", r.groups.shows, true)
            row("collections", "Collections", r.groups.collections, true)
            row("other", "Other", r.groups.other, true)
            // Folders and rows of yours by that name, and Live TV channels.
            val root = tree ?: Layout.tree(entries, Settings.layout(app)).also { tree = it }
            fun folders(n: Layout.Node): List<Layout.Node> = n.folders + n.folders.flatMap { folders(it) }
            val doors = folders(root).filter { it.name.contains(r.query, true) }.take(4).map { f -> Tile("", f.name, "Index · " + many(f.count, "row"), "", "", note = "folder", basket = null) { turnTo(Part.INDEX); goFolder(f.path) } } +
                entries.filter { it.name.contains(r.query, true) }.distinctBy { it.name + it.catalog.type }.take(7).map { e -> Tile("", e.name, "Row · " + MetaParse.typeLabel(e.catalog.type), "", "", note = "rows", basket = null) { app.push(Catalogs.screen(app, e.addon, e.catalog, e.name)) } } +
                (if (r.channels.isEmpty()) emptyList() else listOf(Tile("", "Live TV", many(r.channels.size, "channel"), "", "", note = "rows", basket = null) { app.push(Screen("Channels: ${r.query}", r.channels.map { Live.searchRow(app, it) })) }))
            doors.chunked(4).forEachIndexed { i, four -> fresh += Line("place$i", if (i == 0) "Folders and rows" else "", null, Kind.DOORS).also { it.tiles = four; it.state = 2 } }
        }
        finder.put(fresh)
        if (jump && r != null && finder.lines.size > board.size) {
            if (finder.grid.row < board.size) finder.grid.place(board.size, 0)
            jump = false
        }
    }

    /** The Basket again, from your lists as they are now. */
    private fun fillBasket() {
        CheckOutList.start(app)
        ListsUi.refresh(app) { later() }
        val b = BasketShelves.read(app)
        dated = b.dated
        calendar.fill(dated.keys)
        val old = basketPage.lines.associateBy { it.key }
        fun line(key: String, name: String, kind: Kind, tiles: List<Tile>) = (old[key]?.takeIf { it.name == name } ?: Line(key, name, null, kind)).also { it.tiles = tiles; it.state = 2 }
        fun shelf(s: BasketShelves.Shelf) = line(s.key, s.name, Kind.POSTERS, s.items.take(MOST).map { tile(it) } +
            listOfNotNull(s.all?.let { all -> Tile("", "See all", s.name, "Opens the whole list, with its own choices.", "", basket = null) { app.push(all()) } }))
        val fresh = ArrayList<Line>()
        if (b.billboard.isNotEmpty()) fresh += line("BILLBOARD", "On the billboard", Kind.WIDE, b.billboard.map { (label, i) -> tile(i, label) })
        b.above.forEach { fresh += shelf(it) }
        if (dated.isNotEmpty() || !b.empty) fresh += line("CALENDAR", "Calendar", Kind.CALENDAR, emptyList())
        b.below.forEach { fresh += shelf(it) }
        fun door(name: String, about: String, to: () -> Screen) = Tile("", name, about, "", "", basket = null) { app.push(to()) }
        // A new build first of all, as Classic's Home has it.
        Updates.available?.let { n -> fresh.add(0, line("UPDATE", "Update", Kind.POSTERS, listOf(Tile("", "Install build $n", "A newer build is ready", "Press OK to install it from here.", "", basket = null) { Updates.install(app) }))) }
        fresh += line("DOORS", "Everything else", Kind.POSTERS, listOf(
            door("Your lists", "Make, fill and share lists") { ListsUi.screen(app) }, door("Favourites", "Films and shows you've kept") { Home.libraryScreen(app) }, door("Watched", "What you've finished") { Home.watchedScreen(app) },
            door("Coming up", "The next 30 days as a list") { NewEpisodes.calendar(app) }, door("Log", "What's been found for you") { AlertsList.screen(app) },
        ))
        basketPage.put(fresh)
        // Nothing in the Basket yet: start on Browse instead.
        if (!settled) { settled = true; if (b.empty) part = Part.BROWSE }
        if (!dates && Home.allAddons().isNotEmpty()) {
            dates = true
            val missing = NewEpisodes.followedNow(app).any { (id, _) -> NewEpisodes.shows().none { it.id == id } }
            NewEpisodes.load(app, force = missing) { later() }
            FollowedShows.refreshFilms { later() }
        }
    }
    private var dates = false
    private var queued = false
    /** Several things often arrive together: the Basket is put together once, a moment later. */
    private fun later() {
        if (queued) return
        queued = true
        postDelayed({ queued = false; if (part == Part.BASKET && isShown && !panelOpen) { fillBasket(); settle() } }, 400)
    }

    private fun tile(i: BasketShelves.Item, label: String = ""): Tile {
        fun page(play: Boolean) = Details.screenFor(app, i.id, i.type, i.name, i.year, autoPlay = play)?.let { app.push(it) } ?: app.toast("Your add-ons are still loading. Try again in a moment.")
        val art = if (label.isEmpty()) posters.link(i.poster, i.id) else when {
            i.background.isNotEmpty() -> wide.wide(i.background, "w780")
            Regex("tt\\d+").matches(i.id) -> "https://images.metahub.space/background/medium/${i.id}/img"
            else -> ""
        }
        return Tile(i.id, i.name, listOf(if (i.type == "movie") "Film" else "Show", i.year, i.line).filter { it.isNotBlank() }.joinToString("  ·  "), "", art, i.badge, i.part,
            basket = { i.play?.invoke() ?: page(true) }, loud = i.loud, label = label) {
            val e = i.choose
            if (e == null || label.isNotEmpty()) page(false)
            else openPanel(i.name, i.line, CheckOut.choices(e.type, e.id).map { c -> Choice(if (c == CheckOut.Choice.REMOVE) "Take out of Checkout" else c.label) { CheckOutList.decide(app, e, c) { later() } } } +
                Choice("Open its page") { page(false) })
        }
    }

    override fun refreshed() { marks = History.marks(app); if (part == Part.BASKET) { fillBasket(); settle() } else invalidate() }

    /** To another part of the menu, drawn here. */
    private fun turnTo(p: Part) {
        settled = true
        menuAt = -1
        if (p == Part.SEARCH && KidsGuard.hides(app)) { app.toast("Search is off on this profile"); menuAt = p.ordinal; return }
        if (p == Part.INDEX && p == part && folder.isNotEmpty()) goFolder("")
        if (p != part) {
            part = p
            when (p) { Part.BASKET -> fillBasket(); Part.INDEX -> fillIndex(); Part.SEARCH -> {
                    val new = finder.lines.isEmpty()
                    fillSearch()
                    if (new) finder.grid.place(1, 0)      // on the letters, not the numbers
                }
                else -> Unit
            }
        }
        if (lines.isEmpty()) menuAt = p.ordinal
        settle()
    }

    private fun watching(): List<Tile> = History.continueWatching(app).filter { KidsGuard.allows(app, it.id) }.take(MOST).map { i ->
        val ep = i.label.substringBefore(' ')
        val left = if (i.duration > 0) ((i.duration - i.position).coerceAtLeast(0) / 60_000).let { if (it >= 60) "${it / 60}h ${it % 60}m left" else "${it}m left" } else ""
        val note = if (i.upNext) "next: $ep" else listOf(ep.takeIf { it.isNotEmpty() && i.type != "movie" }, left.ifEmpty { null }).filterNotNull().joinToString(" · ")
        // On the poster: the episode (the bar shows how far), or the time left of a film.
        val short = if (i.upNext) note else if (i.type != "movie" && ep.isNotEmpty()) ep else left
        Tile(i.id, i.name, listOf(if (i.type == "movie") "Film" else "Show", note).filter { it.isNotEmpty() }.joinToString("  ·  "), "",
            posters.link("", i.id), short, if (i.duration > 0 && !i.upNext) i.position.toFloat() / i.duration else 0f, null) {
            Details.screenFor(app, i.id, i.type, i.name, i.year)?.let { app.push(it) } ?: app.toast("Your add-ons are still loading. Try again in a moment.")
        }
    }

    private fun file(e: Folders.Entry) = java.io.File(java.io.File(app.cacheDir, "poster-rows").apply { mkdirs() },
        java.security.MessageDigest.getInstance("MD5").digest(CataloguePages.url(e.addon, e.catalog, 0).toByteArray()).joinToString("") { "%02x".format(it) })

    /** What was there last time straight away; then a fresh copy, if that one's getting old. */
    private fun load(l: Line) {
        val e = l.entry ?: return
        when (l.state) {
            0 -> {
                l.state = 1
                Net.async({ file(e).takeIf { it.isFile }?.readText()?.let { PosterRows.read(it) } }) { r ->
                    r.getOrNull()?.let { (list, at) -> fill(l, e, list, at) }
                    refresh(l, e)
                }
            }
            2 -> refresh(l, e)
            3 -> if (System.currentTimeMillis() - l.failedAt > 30_000) { l.state = 1; refresh(l, e) }
        }
    }

    private fun refresh(l: Line, e: Folders.Entry) {
        val now = System.currentTimeMillis()
        // Your own lists change as you add to them; the rest change once a day or so.
        val good = if (CataloguePages.isPersonal(e.catalog)) 2 * 60_000L else 60 * 60_000L
        if (l.refreshing || (l.state == 2 && now - l.at in 0 until good) || now - l.failedAt < 30_000) return
        l.refreshing = true
        Net.async({
            CataloguePages.page(e.addon, e.catalog, 0).also { page ->
                if (page.isNotEmpty()) runCatching { file(e).writeText(PosterRows.write(page.distinctBy { it.type + it.id }.take(MOST * 2), System.currentTimeMillis())) }
            }
        }) { r ->
            l.refreshing = false
            r.onFailure { l.failedAt = System.currentTimeMillis(); if (l.state != 2) l.state = 3 }
            r.onSuccess { page -> fill(l, e, page, System.currentTimeMillis()) }
            settle()
        }
    }

    private fun fill(l: Line, e: Folders.Entry, page: List<Meta>, at: Long) {
        l.at = at
        val hide = Settings.hideWatched(app)
        val seen = HashSet<String>()
        val list = (if (CataloguePages.isPersonal(e.catalog)) page else RowRating.apply(page, Settings.rowRating(app)) { RowRating.of(it) }).filter { seen.add(it.type + it.id) && !(hide && marks[it.id] == Marks.WATCHED) && KidsGuard.allows(app, it.id) }.take(MOST)
        val ids = list.map { it.id }
        // The same titles as are showing: nothing to redraw.
        if (l.state != 2 || ids != l.ids) {
            l.ids = ids
            l.tiles = list.map { m -> tile(e.addon, m) } +
                Tile("", "See all", e.name, "Opens the whole row as a list.", "", basket = null) { app.push(Catalogs.screen(app, e.addon, e.catalog, e.name)) }
            l.state = 2
        }
        browse.sizes()
        settle()
    }

    /** Left alone for a moment: the next row not loaded yet, then the rows' first posters onto the disk. */
    private val ahead = Runnable {
        if (!isShown || part != Part.BROWSE || lines.any { it.state == 1 || it.refreshing }) return@Runnable
        val next = (lines.drop(grid.row) + lines.take(grid.row)).firstOrNull { it.state == 0 }
        if (next != null) load(next) else if (!warmed) { warmed = true; posters.later(lines.flatMap { l -> l.tiles.take(8).map { it.poster } }.distinct()) }
    }
    private var warmed = false

    private fun tile(from: Addon, m: Meta) = Tile(m.id, m.name,
        listOf(m.year, if (m.rating.isNotBlank()) "★ " + m.rating else "", m.runtime, m.genres.take(3).joinToString(", ")).filter { it.isNotBlank() }.joinToString("  ·  "),
        m.description.take(240), posters.link(m.poster, m.id),
        basket = { BasketList.toggle(app, m.id, m.type, m.name, m.year); marks = History.marks(app); invalidate() },
    ) { app.push(Details.screen(app, from, m)) }

    /** After a move or a change: asks for the rows and posters near the remote, and redraws. */
    private fun settle() {
        grid.near().forEach { load(lines[it]) }
        val want = grid.wanted().mapNotNull { (r, c) -> lines[r].tiles.getOrNull(c)?.let { lines[r].kind to it.poster } }
        posters.want(want.filter { it.first == Kind.POSTERS }.map { it.second }.distinct())
        wide.want(want.filter { it.first == Kind.WIDE }.map { it.second }.distinct())
        removeCallbacks(ahead)
        postDelayed(ahead, 1_200)
        invalidate()
    }

    override fun shown() { smooth.pause(); warmed = false; sliding = slides(app); settle() }
    override fun rest() { posters.rest(); wide.rest() }
    override fun close() { removeCallbacks(ahead); run?.stop(); posters.close(); wide.close() }

    // ---- the remote ----------------------------------------------------------------------------

    override fun back() {
        when {
            menuAt >= 0 -> app.back()
            part == Part.INDEX && folder.isNotEmpty() -> goFolder(Layout.join(Layout.parts(folder).dropLast(1)))
            // From the results back up to the keys, with a clean start.
            part == Part.SEARCH && run != null && grid.row >= board.size -> toKeys()
            part == Part.SEARCH && run != null -> { run?.stop(); run = null; typed = ""; fillSearch(); toKeys() }
            else -> menuAt = part.ordinal
        }
    }

    override fun press(code: Int, repeats: Int) {
        if (code != KeyEvent.KEYCODE_DPAD_CENTER && code != KeyEvent.KEYCODE_ENTER) smooth.pressed(System.currentTimeMillis())
        if (menuAt >= 0) menuKey(code, repeats) else gridKey(code, repeats)
    }

    private fun menuKey(k: Int, repeats: Int) {
        when (k) {
            // Who's watching is above the first of them.
            KeyEvent.KEYCODE_DPAD_UP -> if (menuAt == 0 && whose.isNotBlank()) menuAt = WHO else if (menuAt in 1 until WHO) menuAt--
            KeyEvent.KEYCODE_DPAD_DOWN -> if (menuAt == WHO) menuAt = 0 else if (menuAt < WHO - 1) menuAt++
            KeyEvent.KEYCODE_DPAD_RIGHT -> if (lines.isNotEmpty()) menuAt = -1
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> if (repeats == 0) {
                if (menuAt == WHO) { app.push(Profiles.chooser(app)); return }
                val p = Part.values()[menuAt]
                if (p != Part.YOU) turnTo(p) else open(p)
            }
        }
    }

    /** In the calendar: true when the key was for it. */
    private fun calendarKey(k: Int, repeats: Int): Boolean = when (k) {
        KeyEvent.KEYCODE_DPAD_UP -> calendar.week(-1)
        KeyEvent.KEYCODE_DPAD_DOWN -> calendar.week(1)
        KeyEvent.KEYCODE_DPAD_LEFT -> { if (!calendar.along(-1) && repeats == 0) menuAt = part.ordinal; true }
        KeyEvent.KEYCODE_DPAD_RIGHT -> { calendar.along(1); true }
        KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
            val day = calendar.days.getOrNull(calendar.at)
            val list = dated[day].orEmpty()
            if (repeats == 0 && list.size == 1) tile(list[0]).go()
            else if (repeats == 0 && day != null && list.isNotEmpty()) openPanel(Releases.dayName(day), "", list.map { i -> Choice(i.name + " · " + i.line.substringBefore(" · ")) { tile(i).go() } })
            true
        }
        else -> true
    }

    private fun gridKey(k: Int, repeats: Int) {
        if (lines.getOrNull(grid.row)?.kind == Kind.CALENDAR && calendarKey(k, repeats)) return
        val tile = lines.getOrNull(grid.row)?.tiles?.getOrNull(grid.column())
        val moved = when (k) {
            KeyEvent.KEYCODE_DPAD_UP -> grid.up()
            KeyEvent.KEYCODE_DPAD_DOWN -> grid.down()
            KeyEvent.KEYCODE_DPAD_RIGHT -> grid.along(1)
            KeyEvent.KEYCODE_DPAD_LEFT -> grid.along(-1).also { if (!it && repeats == 0) menuAt = part.ordinal }
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> grid.along(6)
            KeyEvent.KEYCODE_MEDIA_REWIND -> grid.along(-6)
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                if (repeats == 0 || lines.getOrNull(grid.row)?.kind == Kind.KEYS) { if (tile != null) tile.go() else if (lines.isEmpty()) messageAction?.invoke() }
                false
            }
            else -> { if (repeats == 0) tile?.basket?.invoke(); false }
        }
        if (moved && lines.getOrNull(grid.row)?.kind == Kind.CALENDAR) calendar.enter(if (k == KeyEvent.KEYCODE_DPAD_UP) -1 else 1)
        if (moved) settle()
    }

    // ---- drawing -------------------------------------------------------------------------------

    // The words at the top are worked out once per title, not on every frame.
    private var headFor: Tile? = null
    private var headName = ""
    private var headFacts = ""
    private var headAbout: List<String> = emptyList()

    override fun onDraw(c: Canvas) {
        val now = frame()
        val wide = width.toFloat()

        val on = lines.getOrNull(grid.row)
        val base = base
        // Tiles and keys: only as far as it takes to see the one you're on. Posters: their row at the same height every time.
        if (on != null && compact(on)) {
            val a = topOf(grid.row)
            if (a < page.want) page.want = a
            if (a + tall(on) + 10 * u > page.want + height - base) page.want = a + tall(on) + 10 * u - (height - base)
            if (grid.row == 0) page.want = 0f
        } else page.want = topOf(grid.row) - (top - base)
        page.y = ease(page.y, page.want)
        val y = page.y
        val edge = if (compact(on)) base - 12 * u else top - 46 * u

        c.save()
        c.clipRect(80 * u, edge, wide, height.toFloat())
        var down = 0f
        lines.forEachIndexed { r, l ->
            down += lead(r)
            val ly = base + down - y
            down += tall(l)
            if (ly - 46 * u > height || ly + tall(l) - 46 * u < edge) return@forEachIndexed
            if (l.kind == Kind.CALENDAR) { drawCalendar(c, ly, r == grid.row && menuAt < 0); return@forEachIndexed }
            val step = stepOf(l)
            val pw = wideOf(l)
            val wantX = grid.first(r) * step
            l.x = ease(l.x, wantX)
            c.drawText(l.name, leftEdge, ly - 18 * u, headInk)
            if (l.tiles.isEmpty()) {
                fill.color = RAISED
                val words = when (l.state) { 3 -> "Couldn't load this row"; 2 -> "Nothing in this row"; else -> null }
                if (words != null) c.drawText(words, leftEdge, ly + 40 * u, aboutInk)
                else for (n in 0 until 7) { box.set(leftEdge + n * step, ly, leftEdge + n * step + pw, ly + ph); c.drawRoundRect(box, 11 * u, 11 * u, fill) }
            }
            val from = ((l.x / step).toInt() - 1).coerceAtLeast(0)
            for (n in from until l.tiles.size) {
                val x = leftEdge + n * step - l.x
                if (x > wide) break
                if (x + pw < 80 * u) continue
                val lit = r == grid.row && n == grid.column() && menuAt < 0 && !panelOpen
                when (l.kind) {
                    Kind.WIDE -> wideAt(c, l.tiles[n], x, ly)
                    Kind.DOORS -> doorAt(c, l.tiles[n], x, ly, pw.toFloat())
                    Kind.KEYS, Kind.WIDEKEYS, Kind.CHIPS -> keyAt(c, l.tiles[n], x, ly, pw.toFloat(), lit)
                    else -> tileAt(c, l.tiles[n], x, ly)
                }
            }
        }
        if (menuAt < 0) focusBox(c)
        c.restore()

        heading(c, wide)
        menu(c)
        drawPanel(c)
        smooth.drawn(now, moving)
        if (moving) postInvalidateOnAnimation()
    }

    private fun focusBox(c: Canvas) {
        val l = lines.getOrNull(grid.row) ?: return
        if (l.tiles.isEmpty() || (compact(l) && l.kind != Kind.DOORS)) return
        val x = Math.round(leftEdge + grid.column() * stepOf(l) - l.x).toFloat()
        val ly = Math.round(base + topOf(grid.row) - page.y).toFloat()
        ring(c, x, ly, wideOf(l).toFloat(), highOf(l), 11 * u)
    }

    private fun tileAt(c: Canvas, t: Tile, fx: Float, fy: Float) {
        val x = Math.round(fx).toFloat()
        val ty = Math.round(fy).toFloat()
        val b = posters.get(t.poster)
        if (b != null) c.drawBitmap(b, x, ty, picture)
        else {
            fill.color = RAISED
            box.set(x, ty, x + pw, ty + ph)
            c.drawRoundRect(box, 11 * u, 11 * u, fill)
            val said = t.nameLines ?: wrap(t.name, nameInk, pw - 20 * u, 4).also { t.nameLines = it }
            nameInk.color = if (t.id.isEmpty()) THEME.title else THEME.dim
            said.forEachIndexed { i, s -> c.drawText(s, x + (pw - nameInk.measureText(s)) / 2, ty + ph * 0.45f + i * 21 * u, nameInk) }
        }
        val badge = t.note.ifEmpty { word(marks[t.id]) }
        if (badge.isNotEmpty()) badge(c, badge, x + 8 * u, ty + 8 * u, pw - 30 * u, loud = t.loud)
        if (t.part > 0) bar(c, x, ty + ph, pw.toFloat(), t.part)
    }

    /** How far down the page a row starts. */
    private fun topOf(row: Int): Float { var y = 0f; for (i in 0..minOf(row, lines.size - 1)) { y += lead(i); if (i < row) y += tall(lines[i]) }; return y }

    /** Room for a row's name, where the row before it is too close for one. */
    private fun lead(r: Int) = if (r > 0 && lines[r].name.isNotEmpty() && compact(lines[r - 1])) 58 * u else 0f

    private fun doorAt(c: Canvas, t: Tile, fx: Float, fy: Float, w: Float) {
        val x = Math.round(fx).toFloat()
        val y = Math.round(fy).toFloat()
        round(c, x, y, w, 142 * u, 13 * u, RAISED)
        icon(c, if (t.note == "folder") Icon.FOLDER else Icon.ROWS, x + 30 * u, y + 32 * u, THEME.title)
        val said = t.nameLines ?: wrap(t.name, doorInk, w - 36 * u, 2).also { t.nameLines = it }
        said.forEachIndexed { i, s -> c.drawText(s, x + 18 * u, y + (74 + i * 23) * u, doorInk) }
        mono.color = THEME.dim
        c.drawText(cut(t.facts, mono, w - 36 * u), x + 18 * u, y + 126 * u, mono)
    }

    private fun keyAt(c: Canvas, t: Tile, x: Float, y: Float, w: Float, lit: Boolean) {
        round(c, x, y, w, 50 * u, 10 * u, if (lit) THEME.title else RAISED)
        keyInk.color = if (lit) THEME.barText else THEME.text
        val s = t.nameLines?.first() ?: cut(t.name, keyInk, w - 20 * u).also { t.nameLines = listOf(it) }
        c.drawText(s, x + (w - keyInk.measureText(s)) / 2, y + 32 * u, keyInk)
    }
    private val doorInk = ink(19f, THEME.text, space)
    private val keyInk = ink(18f, THEME.text, inter)
    private val boxInk = ink(24f, THEME.text, inter)

    /** A billboard card: the artwork, with what it is and its name across the bottom. */
    private fun wideAt(c: Canvas, t: Tile, fx: Float, fy: Float) {
        val x = Math.round(fx).toFloat()
        val ty = Math.round(fy).toFloat()
        val b = wide.get(t.poster)
        if (b != null) c.drawBitmap(b, x, ty, picture) else round(c, x, ty, bw.toFloat(), ph.toFloat(), 14 * u, RAISED)
        fill.color = android.graphics.Color.argb(190, 14, 11, 7)
        c.drawRect(x, ty + ph - 88 * u, x + bw, ty + ph, fill)
        badge(c, t.label, x + 14 * u, ty + ph - 78 * u, bw - 40 * u, loud = true)
        c.drawText(cut(t.name, headInk, bw - 28 * u), x + 14 * u, ty + ph - 22 * u, headInk)
        if (t.part > 0) bar(c, x, ty + ph, bw.toFloat(), t.part)
    }

    private fun drawCalendar(c: Canvas, y: Float, on: Boolean) {
        c.drawText("Calendar", leftEdge, y - 18 * u, headInk)
        val wide = width - leftEdge - 48 * u
        round(c, leftEdge, y, wide, 322 * u, 14 * u, RAISED)
        val cw = 78 * u
        val ch = 52 * u
        val x0 = leftEdge + 22 * u
        "MTWTFSS".forEachIndexed { i, d -> mono.color = THEME.dim; val s = d.toString(); c.drawText(s, x0 + i * cw + (cw - mono.measureText(s)) / 2, y + 30 * u, mono) }
        calendar.days.forEachIndexed { i, day ->
            val x = x0 + (i % 7) * cw
            val ty = y + 44 * u + (i / 7) * ch
            val busy = i in calendar.busy
            if (busy) round(c, x + 5 * u, ty + 4 * u, cw - 10 * u, ch - 8 * u, 9 * u, TINT)
            if (day == calendar.today) { stroke.color = THEME.title; stroke.strokeWidth = 2 * u; box.set(x + 5 * u, ty + 4 * u, x + cw - 5 * u, ty + ch - 4 * u); c.drawRoundRect(box, 9 * u, 9 * u, stroke) }
            mono.color = if (busy) THEME.title else if (day < calendar.today) LINE else THEME.dim
            val n = calendar.numbers[i].toString()
            c.drawText(n, x + (cw - mono.measureText(n)) / 2, ty + ch / 2 + 6 * u, mono)
            if (on && i == calendar.at) { stroke.color = THEME.text; stroke.strokeWidth = 4 * u; box.set(x + 3 * u, ty + 2 * u, x + cw - 3 * u, ty + ch - 2 * u); c.drawRoundRect(box, 11 * u, 11 * u, stroke) }
        }
        // The day you're on.
        val rx = x0 + 7 * cw + 24 * u
        fill.color = LINE
        c.drawRect(rx - 14 * u, y + 24 * u, rx - 13 * u, y + 298 * u, fill)
        val room = leftEdge + wide - rx - 16 * u
        val day = calendar.days.getOrNull(calendar.at)
        if (day == null) { c.drawText(cut(if (NewEpisodes.isLoading()) "Checking the shows you follow…" else "Nothing out in these five weeks.", aboutInk, room), rx, y + 46 * u, aboutInk); return }
        val list = dated[day].orEmpty()
        goldHead.let { c.drawText(cut((if (day < calendar.today) "Just out · " else "") + Releases.dayName(day), it, room), rx, y + 46 * u, it) }
        list.take(5).forEachIndexed { i, t ->
            val ty = y + (82 + i * 47) * u
            nameInk.color = THEME.text
            c.drawText(cut(t.name, nameInk, room), rx, ty, nameInk)
            mono.color = THEME.dim
            c.drawText(cut(t.line, mono, room), rx, ty + 20 * u, mono)
        }
        if (list.size > 5) c.drawText("and ${list.size - 5} more", rx + room - mono.measureText("and ${list.size - 5} more"), y + 46 * u, mono)
    }
    private val mono = ink(15f, THEME.dim, Typeface.MONOSPACE)
    private val goldHead = ink(19f, THEME.title, space)

    /** A mark in words: the old monospace font has no shapes for most of them. */
    private fun word(mark: String?): String = if (mark == Marks.FAVOURITE) "favourite" else Queue.word(mark).let { if (it.startsWith("✓")) it else it.substringAfter(' ') }

    private fun heading(c: Canvas, wide: Float) {
        if (lines.getOrNull(grid.row)?.kind == Kind.CALENDAR) {
            val day = calendar.days.getOrNull(calendar.at)
            c.drawText(if (day == null) "Calendar" else Releases.dayName(day), leftEdge, 74 * u, big)
            val n = dated[day].orEmpty().size
            c.drawText(if (n == 0) "Shows you follow, and films you're waiting for" else if (n == 1) "1 out" else "$n out", leftEdge, 108 * u, factsInk)
            return
        }
        val room = wide - leftEdge - 60 * u
        if (part == Part.INDEX) {
            c.drawText(cut(if (folder.isEmpty()) "Index" else Layout.parts(folder).joinToString(" › "), big, room), leftEdge, 74 * u, big)
            c.drawText(cut(indexLine, factsInk, room), leftEdge, 106 * u, factsInk)
            return
        }
        if (part == Part.SEARCH && (lines.isEmpty() || compact(lines[grid.row]))) {
            c.drawText("Search", leftEdge, 66 * u, big)
            val w = 912 * u
            round(c, leftEdge, 92 * u, w, 58 * u, 12 * u, RAISED)
            icon(c, Icon.SEARCH, leftEdge + 32 * u, 121 * u, THEME.title)
            boxInk.color = if (typed.isEmpty()) THEME.dim else THEME.text
            // The end of it, if it's long, with the cursor after.
            var said = typed
            while (boxInk.measureText(said) > w - 90 * u) said = said.drop(1)
            c.drawText(if (typed.isEmpty()) "Film or show name" else said, leftEdge + 60 * u, 129 * u, boxInk)
            if (typed.isNotEmpty()) { fill.color = THEME.title; val cx = leftEdge + 62 * u + boxInk.measureText(said); c.drawRect(cx, 106 * u, cx + 3 * u, 136 * u, fill) }
            run?.let { c.drawText(cut(it.status, factsInk, room), leftEdge, 176 * u, factsInk) }
            return
        }
        val t = lines.getOrNull(grid.row)?.tiles?.getOrNull(grid.column())
        if (t == null) {
            if (lines.isEmpty()) wrap(message, headInk, room, 3).forEachIndexed { i, s -> c.drawText(s, leftEdge, 90 * u + i * 32 * u, headInk) }
            return
        }
        if (t !== headFor) {
            headFor = t
            headName = cut(t.name, big, room)
            headFacts = cut(t.facts, factsInk, room)
            headAbout = wrap(t.about, aboutInk, minOf(room, 900 * u), 2)
        }
        c.drawText(headName, leftEdge, 74 * u, big)
        c.drawText(headFacts, leftEdge, 108 * u, factsInk)
        headAbout.forEachIndexed { i, s -> c.drawText(s, leftEdge, (144 + i * 26) * u, aboutInk) }
    }

    /** The five parts down the side; their names show while you're in the menu. */
    private fun menu(c: Canvas) {
        val inIt = menuAt >= 0
        fill.color = BAR
        c.drawRect(0f, 0f, (if (inIt) 250 else 80) * u, height.toFloat(), fill)
        if (inIt) { fill.color = LINE; c.drawRect(249 * u, 0f, 250 * u, height.toFloat(), fill) }
        if (whose.isNotBlank()) {
            val cy = 54 * u
            val lit = inIt && menuAt == WHO
            if (lit) round(c, 12 * u, cy - 26 * u, 226 * u, 52 * u, 11 * u, THEME.title)
            initial(c, 40 * u, cy, 17 * u)
            if (inIt) { menuInk.color = if (lit) THEME.barText else THEME.text; c.drawText(cut(whose, menuInk, 156 * u), 78 * u, cy + 7 * u, menuInk) }
        }
        Part.values().forEachIndexed { i, p ->
            val cy = (128 + i * 62) * u
            val lit = if (inIt) i == menuAt else p == part
            if (lit) {
                fill.color = THEME.title
                box.set(12 * u, cy - 26 * u, (if (inIt) 238 else 68) * u, cy + 26 * u)
                c.drawRoundRect(box, 11 * u, 11 * u, fill)
            }
            val ink = if (lit) THEME.barText else THEME.text
            icon(c, p.icon, 40 * u, cy, ink)
            if (inIt) { menuInk.color = ink; c.drawText(p.label, 78 * u, cy + 7 * u, menuInk) }
        }
    }
}
