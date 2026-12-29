package app.stremiolite

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Full details for a title from the add-ons' /meta endpoint, then seasons and episodes for shows.
 * The catalogue's own info shows straight away while the full details load.
 */
object Details {
    /** Ask the add-on the title came from first (if it can describe it), then any other that can ([TitleDetails]). */
    private fun fetch(from: Addon, type: String, id: String): Full = TitleDetails.load(Home.allAddons(), from, type, id)

    /** [autoPlay]: go straight on to playing (Play/Pause on a list), via the same resume/next logic. */
    fun screen(app: MainActivity, from: Addon, item: Meta, autoPlay: Boolean = false, text: Boolean = false): Screen {
        if (!text && PosterHome.on(app)) return posterScreen(app, from, item, autoPlay)
        // Start with what the catalogue already knows, so there's something to read at once.
        val quick = Catalogs.preview(app, item)
        val loadingRow = Row("Loading full details…")
        quick.rows = quick.rows.dropLast(1) + loadingRow
        var started = false
        var full: Full? = null

        quick.onSynced = { full?.let { f -> marks(app, f); quick.rows = rows(app, f); app.refresh(quick) } }
        quick.onShow = {
            // Picks up where you got to on another device (resume point, watched marks).
            History.pullFresh(app) { if (app.isTop(quick)) quick.onSynced?.invoke() }
            val f = full
            if (f != null) {
                marks(app, f)
                // Back from the player or an episode: redraw so resume points and marks are current.
                quick.rows = rows(app, f)
                app.refresh(quick)
                lookUpWatch(app, f, quick); lookUpSimilar(app, f, quick); lookUpRatings(app, f, quick)
            } else if (!started) {
                started = true
                Net.async({ fetch(from, item.type, item.id) }) { r ->
                    r.onSuccess { loaded ->
                        full = loaded
                        marks(app, loaded)
                        quick.rows = rows(app, loaded)
                        lookUpWatch(app, loaded, quick); lookUpSimilar(app, loaded, quick); lookUpRatings(app, loaded, quick)
                        val target = mainVideo(app, loaded)
                        if (autoPlay && target != null && app.isTop(quick)) {
                            app.refresh(quick)
                            app.push(target.second)
                            return@async
                        }
                        // Fetch the streams you'd most likely play next, so Play best is quick,
                        // but only once you've stayed on this title (not while browsing past it).
                        target?.first?.let { vid ->
                            Net.later(1_500, Runnable { if (app.isTop(quick)) Streams.prefetch(app, loaded.type, vid) })
                        }
                    }.onFailure { e ->
                        loadingRow.label = "Couldn't load full details: ${Net.describe(e).let { d -> if (d == e.javaClass.simpleName) e.message ?: d else d }}"
                    }
                    app.refresh(quick)
                }
            }
        }
        return quick
    }

    /** The same page as Modern lays it out ([PosterTitle]), for the light poster look. */
    private fun posterScreen(app: MainActivity, from: Addon, item: Meta, autoPlay: Boolean): Screen {
        val s = Screen(item.name, emptyList())
        val board = PosterTitle(app, item) { screen(app, from, item, text = true) }
        s.board = board
        var full: Full? = null
        var started = false
        s.onSynced = { full?.let { marks(app, it); board.refreshed() } }
        s.onShow = {
            History.pullFresh(app) { if (app.isTop(s)) s.onSynced?.invoke() }
            if (full != null) s.onSynced?.invoke()
            else if (!started) {
                started = true
                Net.async({ fetch(from, item.type, item.id) }) { r ->
                    r.onSuccess { loaded ->
                        full = loaded
                        marks(app, loaded)
                        board.loaded(loaded)
                        val target = mainVideo(app, loaded)
                        if (autoPlay && target != null && app.isTop(s)) { app.push(target.second); return@onSuccess }
                        target?.first?.let { vid -> Net.later(1_500, Runnable { if (app.isTop(s)) Streams.prefetch(app, loaded.type, vid) }) }
                    }.onFailure { e -> started = false; board.failed(Net.describe(e)) }
                }
            }
        }
        return s
    }

    /** The episodes the account has as watched now, some maybe on another device since this page was opened. */
    private fun marks(app: MainActivity, f: Full) {
        if (f.videos.isNotEmpty()) History.applyAccountWatched(app, f.id, stremioOrder(f))
    }

    /** Opens a title from Continue watching or the Library, where only the basics were saved. */
    fun screenFor(app: MainActivity, id: String, type: String, name: String, year: String, autoPlay: Boolean = false): Screen? {
        val from = Home.allAddons().firstOrNull { it.supports("meta", type, id) } ?: Home.allAddons().firstOrNull() ?: return null
        return screen(app, from, Meta(id, type, name, year, "", "", emptyList(), ""), autoPlay)
    }

    /**
     * What "play this title" means: a film (resuming if started); for a show, the episode in progress,
     * the next one, or the first one not yet watched. Returns its video id and the Play best screen.
     */
    private fun mainVideo(app: MainActivity, f: Full): Pair<String, Screen>? {
        val isShow = f.videos.any { it.season > 0 || it.episode > 0 } && f.type != "movie"
        if (!isShow) {
            if (f.videos.isNotEmpty()) return null   // a collection: pick a part yourself
            val w = watchFor(f, null)
            val at = History.resumeAt(app, f.id)
            return f.id to Streams.playBest(app, f.type, f.id, f.name, f.runtime, w, at)
        }
        val list = ordered(f).filter { !upcoming(it.released) }
        val v = History.item(app, f.id)?.let { item -> list.firstOrNull { it.id == item.videoId } }
            ?: list.firstOrNull { History.progress(app, it.id)?.done != true }
            ?: list.firstOrNull()
            ?: return null
        val at = History.resumeAt(app, v.id)
        return v.id to Streams.playBest(app, f.type, v.id, "${f.name} ${epLabel(v)}", f.runtime, watchFor(f, v), at)
    }

    /** Full details for a title from whichever add-on can describe it (background threads only). */
    fun loadFull(type: String, id: String): Full {
        val from = Home.allAddons().firstOrNull { it.supports("meta", type, id) }
            ?: throw IllegalStateException("none of your add-ons can describe this title")
        return fetch(from, type, id)
    }

    /** One episode's screen, and playing it, for lists outside the show's own screens (New episodes). */
    fun episodeScreen(app: MainActivity, f: Full, v: Video): Screen =
        episode(app, f, if (v.season > 0) "Season ${v.season}" else "Specials", v)

    fun playEpisode(app: MainActivity, f: Full, v: Video): Screen =
        Streams.playBest(app, f.type, v.id, "${f.name} ${epLabel(v)}", f.runtime, watchFor(f, v), History.resumeAt(app, v.id))

    fun isUpcoming(date: String) = upcoming(date)

    fun epLabel(v: Video) = MetaParse.epLabel(v)

    internal fun ordered(f: Full) = MetaParse.ordered(f)

    /** Every video in Stremio's order (season, episode, release date), as its watched marks expect. */
    internal fun stremioOrder(f: Full) = MetaParse.stremioOrder(f)

    /** What to file the playback under; for an episode, also which episode comes next. */
    internal fun watchFor(f: Full, v: Video?): History.Watch {
        if (v == null) return History.Watch(f.id, f.type, f.name, f.year, f.id, "", f.runtime, null, null, emptyList())
        val list = ordered(f)
        val next = list.getOrNull(list.indexOfFirst { it.id == v.id }.let { if (it < 0) -1 else it + 1 })
            ?.takeIf { !upcoming(it.released) }
        return History.Watch(
            f.id, f.type, f.name, f.year, v.id, (epLabel(v) + " " + v.title).trim(), f.runtime,
            next?.id, next?.let { (epLabel(it) + " " + it.title).trim() },
            stremioOrder(f),
        )
    }

    /** "Resume from …" (when there's a saved position), "Play best", "Choose a stream". */
    private fun playRows(app: MainActivity, f: Full, v: Video?, title: String): List<Row> {
        val w = watchFor(f, v)
        val at = History.resumeAt(app, w.videoId)
        val rows = mutableListOf<Row>()
        if (at > 0) {
            val length = History.progress(app, w.videoId)?.duration?.takeIf { it > 0 }
            rows += Row("Resume from ${History.clock(at)}" + (length?.let { " of " + History.clock(it) } ?: ""), "►", opens = { Streams.playBest(app, f.type, w.videoId, title, f.runtime, w, at) })
            rows += Row("Play best from the start", opens = { Streams.playBest(app, f.type, w.videoId, title, f.runtime, w, 0) })
        } else {
            rows += Row("Play best", "►", opens = { Streams.playBest(app, f.type, w.videoId, title, f.runtime, w, 0) })
        }
        rows += Row("Choose a stream", opens = { Streams.screen(app, f.type, w.videoId, title, w, at) })
        // Just see whether a good stream is there (for later), without playing it.
        rows += Row("Check streams", "►", opens = { Streams.playBest(app, f.type, w.videoId, title, f.runtime, w, at, checkOnly = true) })
        TvRemote.sendRow(app, f, v)?.let { rows += it }
        if (app.isPhone) rows += Row("Download", if (Offline.has(app, w.videoId)) "in Downloads  ►" else "►", opens = { if (Offline.has(app, w.videoId)) Offline.screen(app) else Offline.chooseScreen(app, w, title) })
        return rows
    }

    internal fun libraryRows(app: MainActivity, f: Full): List<Row> {
        val rows = mutableListOf<Row>()
        rows += Ready.rowsFor(app, f).onEach { it.kind = "ready" }
        lateinit var lib: Row
        lib = Row(if (History.inLibrary(app, f.id)) "♡ Remove from favourites" else "Add to favourites", action = {
            val added = History.toggleLibrary(app, History.Saved(f.id, f.type, f.name, f.year))
            lib.label = if (added) "♡ Remove from favourites" else "Add to favourites"
            app.toast(if (added) "Added to favourites" + (if (f.type == "series") ": following new episodes" else "") else "Removed from favourites")
            app.refreshTop()
        })
        rows += BasketList.row(app, f)
        // The next dated thing (a coming episode, or the film's release) into the phone's calendar.
        val nextEp = if (f.type == "series") Releases.upcoming(f, 3650).firstOrNull() else null
        when {
            nextEp != null -> CalendarExport.row(app, "${f.name} ${epLabel(nextEp)}", nextEp.released, "Stremonino: ${f.name}")
            f.type == "movie" && f.releasedDay > Releases.day() -> CalendarExport.row(app, "${f.name} out", f.releasedDay, "Stremonino: ${f.name}")
            else -> null
        }?.let { rows += it.also { r -> r.kind = "more" } }
        rows += lib.also { it.kind = "favourite" }
        NextList.row(app, f)?.let { rows += it.also { r -> r.kind = "next" } }
        if (f.type == "series") {
            // Following is separate from the Library: shows you've started are followed automatically.
            lateinit var fol: Row
            // OK goes round: every new episode → new seasons only → not following.
            fun folLabel() = when {
                !Follow.isFollowed(app, f.id) -> "Follow: tell me about new episodes or seasons"
                Follow.mode(app, f.id) == Following.EPISODES -> "Following: new episodes and seasons ✓ (OK: seasons only)"
                else -> "Following: new seasons only ✓ (OK: stop)"
            }
            fol = Row(folLabel(), action = {
                when {
                    !Follow.isFollowed(app, f.id) -> {
                        Follow.follow(app, f.id, f.name, Following.EPISODES); Waiting.askToNotify(app)
                        app.toast("Following ${f.name}: new episodes and seasons come to Ready")
                    }
                    Follow.mode(app, f.id) == Following.EPISODES -> {
                        Follow.follow(app, f.id, f.name, Following.SEASONS)
                        app.toast("Following ${f.name}: only a new season comes to Ready")
                    }
                    else -> { Follow.unfollow(app, f.id); app.toast("Stopped following ${f.name}") }
                }
                fol.label = folLabel()
                app.refreshTop()
            })
            rows += fol
        }
        if (f.type == "movie" && History.isWatched(app, f.id)) rows += Row("Remove from watched", action = {
            History.unwatch(app, f.id, f.type, f.id, "", emptyList())
            app.toast("${f.name} is no longer marked as watched")
            app.refreshTop()
        })
        if (f.type == "movie") {
            lateinit var wait: Row
            fun waitLabel() = when {
                Follow.followsFilm(app, f.id) -> "Waiting until it's out to stream ✓ (stop)"
                Waiting.has(app, f.id) -> "Stop waiting for a stream"
                else -> "Tell me when a stream is available"
            }
            wait = Row(waitLabel(), action = {
                when {
                    Follow.followsFilm(app, f.id) -> { Follow.unfollowFilms(app, listOf(f.id)); app.toast("Stopped following ${f.name}") }
                    Waiting.has(app, f.id) -> { Waiting.remove(app, f.id); app.toast("Removed from Waiting") }
                    else -> {
                        // Not out to stream yet: it's followed until it is, then waits for a good stream.
                        app.toast("Checking…")
                        val addons = Home.allAddons()
                        Net.async({
                            // Only for something with nothing that plays (Wait for better is for the rest).
                            val st = NextStatus.check(addons, NextWatch.Entry(f.id, f.type, f.name, f.year), System.currentTimeMillis(), Settings.tmdbKey(app), Settings.watchRegion(app))
                            st to FilmOut.check(addons, Settings.tmdbKey(app), Settings.watchRegion(app), f.id)
                        }) { r0 ->
                            CheckOut.cantWaitForStream(r0.getOrNull()?.first)?.let { app.toast(it); return@async }
                            // One wait at a time: this replaces watching for a better version.
                            if (Waiting.watchingForBetter(app, f.id)) Waiting.remove(app, f.id)
                            val r = r0.map { it.second }
                            val (out, note) = r.getOrDefault(true to "")
                            if (out) { Waiting.add(app, WaitingList.Entry(f.id, f.type, f.name, f.year, 0)); app.toast("Added to Waiting") }
                            else {
                                Follow.followFilms(app, listOf(Following.Film(f.id, f.name, f.year, note)))
                                Waiting.askToNotify(app)
                                app.toast("Not out to stream yet ($note): added to Waiting")
                            }
                            wait.label = waitLabel(); app.refreshTop()
                        }
                    }
                }
                wait.label = waitLabel()
                app.refreshTop()
            })
            rows += wait.also { it.kind = "follow" }
            // Played it but the picture wasn't great? Keep an eye out for a better release.
            lateinit var better: Row
            fun betterLabel() = if (Waiting.watchingForBetter(app, f.id))
                "Watching for better than " + (Waiting.list(app).firstOrNull { it.id == f.id && it.better }?.have?.ifBlank { null } ?: "what's out now") + " ✓ (stop)"
                else "Tell me when a better version appears"
            better = Row(betterLabel(), action = {
                if (Waiting.watchingForBetter(app, f.id)) {
                    Waiting.remove(app, f.id); app.toast("Stopped watching for a better version")
                    better.label = betterLabel(); app.refreshTop()
                } else {
                    app.toast("Checking what's there now…")
                    // One wait at a time: this replaces waiting until it's out.
                    if (Follow.followsFilm(app, f.id)) Follow.unfollowFilms(app, listOf(f.id))
                    Waiting.addBetter(app, f.id, f.type, f.name, f.year) { have ->
                        app.toast("I'll tell you when something better than $have appears")
                        better.label = betterLabel(); wait.label = waitLabel(); app.refreshTop()
                    }
                }
            })
            rows += better.also { it.kind = "follow" }
        }
        if (History.item(app, f.id) != null) {
            lateinit var cw: Row
            cw = Row("Remove from Continue watching", action = {
                History.removeItem(app, f.id)
                cw.label = "Removed from Continue watching"
                app.refreshTop()
            })
            rows += cw.also { it.kind = "more" }
        }
        return rows
    }

    private fun rows(app: MainActivity, f: Full): List<Row> {
        val rows = mutableListOf<Row>()
        val isShow = f.videos.any { it.season > 0 || it.episode > 0 } && f.type != "movie"

        // What you'll want first goes at the top: the way in to watch.
        if (isShow) {
            History.item(app, f.id)?.let { item ->
                val v = f.videos.firstOrNull { it.id == item.videoId }
                if (v != null && !upcoming(v.released)) {
                    val title = "${f.name} ${epLabel(v)}"
                    val at = History.resumeAt(app, v.id)
                    val label = when {
                        item.upNext -> "Next: ${epLabel(v)}  ${v.title}"
                        at > 0 -> "Resume ${epLabel(v)} from ${History.clock(at)}"
                        else -> "Continue: ${epLabel(v)}  ${v.title}"
                    }
                    rows += Row(label, "►", opens = { Streams.playBest(app, f.type, v.id, title, f.runtime, watchFor(f, v), at) })
                    rows += Row("────────────────────")
                }
            }
            val bySeason = f.videos.groupBy { it.season }
            val seasons = bySeason.keys.filter { it > 0 }.sorted() + bySeason.keys.filter { it <= 0 }
            for (s in seasons) {
                val eps = bySeason.getValue(s).sortedBy { it.episode }
                val name = if (s > 0) "Season $s" else "Specials"
                val aired = eps.count { !upcoming(it.released) }
                val watched = eps.count { History.progress(app, it.id)?.done == true }
                val count = when {
                    watched == eps.size -> "all ${eps.size} watched ✓"
                    watched > 0 -> "$watched of ${eps.size} watched"
                    aired == eps.size -> "${eps.size} episodes"
                    else -> "$aired of ${eps.size} aired"
                }
                rows += Row(name, "$count  ►", opens = { episodes(app, f, name, eps) })
            }
            if (app.isPhone) rows += Row("Download episodes", "choose  ►", opens = { Offline.episodesScreen(app, f) { v -> watchFor(f, v) } })
        } else if (f.videos.isNotEmpty()) {
            // A film collection: each part is a film of its own, in release order, with ✓ on the ones watched.
            val marks = History.marks(app)
            rows += Row("Films in this collection: ${f.videos.size}")
            SearchRank.parts(f.videos).forEach { v ->
                val name = v.title.ifEmpty { v.id }
                val own = v.id.startsWith("tt") || v.id.startsWith("tmdb:")
                rows += Row(Marks.title(marks[v.id], name), v.released.take(4), opens = {
                    if (own) screenFor(app, v.id, "movie", name, v.released.take(4)) ?: Streams.screen(app, "movie", v.id, name)
                    else Streams.screen(app, "movie", v.id, name)
                }, play = {
                    if (own) screenFor(app, v.id, "movie", name, v.released.take(4), autoPlay = true)?.let { app.push(it) }
                    else app.push(Streams.screen(app, "movie", v.id, name))
                })
            }
        } else {
            rows += playRows(app, f, null, f.name)
        }
        val collection = !isShow && f.videos.isNotEmpty()
        rows += Row("────────────────────")
        if (!collection) {
            rows += libraryRows(app, f)
            rows += Row("────────────────────")
        }
        // Your own history with it first, then the details.
        DetailExtras.history(History.infos(app).firstOrNull { it.id == f.id }).let { h ->
            h.forEach { (k, v) -> rows += Row(info(k, v)) }
            if (h.isNotEmpty()) rows += Row("────────────────────")
        }
        val cols = app.columns()

        rows += Row(info("Type", if (isShow) "Series" else if (collection) "Collection" else Catalogs.typeLabel(f.type).removeSuffix("s")))
        if (f.year.isNotBlank()) rows += Row(info("Year", f.year))
        val scores = Ratings.known(f.id)
        if (scores != null && (scores.scores.isNotEmpty() || scores.overall > 0)) Ratings.lines(scores, Settings.ratingsConfig(app), maxOf(12, cols - (if (narrow) 13 else 22) - 2)).forEachIndexed { i, l -> rows += Row(info(if (i == 0) "Ratings" else "", l)) }
        else if (f.rating.isNotBlank()) rows += Row(info("IMDb rating", "★ ${f.rating}"))
        Ratings.ageLine(f.certification, scores, f.id).takeIf { it.isNotEmpty() }?.let { rows += Row(info("Age rating", it)) }
        if (f.runtime.isNotBlank()) rows += Row(info("Runtime", f.runtime))
        if (f.genres.isNotEmpty()) rows += infoRows("Genres", f.genres.joinToString(", "), cols)
        if (f.director.isNotEmpty()) rows += infoRows("Director", f.director.take(3).joinToString(", "), cols)
        if (f.cast.isNotEmpty()) rows += infoRows("Cast", f.cast.take(4).joinToString(", "), cols)
        DetailExtras.facts(f, DetailExtras.today()).filter { it.first != "Age rating" }.forEach { (k, v) -> rows += infoRows(k, v, cols) }
        if (f.imdbUrl.isNotBlank()) rows += LinkOut.row(app, "IMDb page", "IMDb: ${f.name}", f.imdbUrl)
        Trailers.row(app, f)?.let { rows += it }
        rows += watchRows(app, f)
        if (f.description.isNotBlank()) {
            rows += Row("────────────────────")
            Catalogs.wrap(f.description, app.columns()).forEach { rows += Row(it) }
        }
        rows += Row("────────────────────")
        rows += Row(info("Details from", f.source))
        rows += moreLikeThis(app, f)
        return rows
    }

    /** "More like this" at the bottom of a title's page (TMDB's recommendations; needs the key). */
    private fun moreLikeThis(app: MainActivity, f: Full): List<Row> {
        if ((f.type != "movie" && f.type != "series") || Settings.tmdbKey(app).isBlank()) return emptyList()
        val head = Row("──── More like this ────")
        val list = ForYou.knownSimilar(f.id) ?: return listOf(head, Row("Finding similar titles…"))
        val marks = History.marks(app)
        val allowed = list.filter { KidsGuard.allows(app, it.id) }
        if (allowed.isEmpty()) return listOf(head, Row("Nothing similar found."))
        return listOf(head) + allowed.map { p ->
            lateinit var r: Row
            r = Row(Marks.title(marks[p.id], p.name) + if (p.year.isNotEmpty()) " (${p.year})" else "", Catalogs.typeLabel(p.type).removeSuffix("s") + "  ►",
                opens = { screenFor(app, p.id, p.type, p.name, p.year) ?: Screen(p.name, listOf(Row("Your add-ons are still loading."))) },
                play = PlayKind.basket { BasketList.toggle(app, p.id, p.type, p.name, p.year); r.label = Marks.title(History.marks(app)[p.id], p.name) + if (p.year.isNotEmpty()) " (${p.year})" else ""; app.refreshTop() })
            r
        }
    }

    private fun lookUpSimilar(app: MainActivity, f: Full, screen: Screen) {
        val key = Settings.tmdbKey(app)
        if (key.isBlank() || (f.type != "movie" && f.type != "series") || ForYou.knownSimilar(f.id) != null) return
        Net.async({ ForYou.findSimilar(key, f.type, f.id, f.name) }) {
            // Keeps your place: only the rows change.
            if (app.inStack(screen)) { screen.rows = rows(app, f); if (app.isTop(screen)) app.refresh(screen) }
        }
    }

    /** Where to watch: how it was first released and where it's on now (needs your TMDB key). */
    private fun watchRows(app: MainActivity, f: Full): List<Row> {
        if (f.type != "movie" && f.type != "series") return emptyList()
        val region = Settings.watchRegion(app)
        val where = WhereToWatch.regionName(region)
        val head = Row("──── Where to watch ($where) ────")
        if (Settings.tmdbKey(app).isBlank()) return listOf(head, Row("Add a TMDB key to see this", "►", opens = { Settings.whereToWatch(app) }))
        val w = WhereToWatch.known(f.type, f.id, region)
            ?: return listOf(head, Row(WhereToWatch.error(f.type, f.id, region)?.let { "Couldn't look it up: $it" } ?: "Looking it up…"))
        val rows = mutableListOf(head)
        val cols = app.columns()
        // "UK cinemas  14 Aug 2026": the label is where, so it lines up with the others.
        w.released.forEach { (k, v) -> rows += infoRows(k, v, cols) }
        fun line(label: String, names: List<String>) { if (names.isNotEmpty()) rows += infoRows(label, names.joinToString(", "), cols) }
        line("Included with", w.included)
        line("Free", w.free)
        line("Rent", w.rent)
        line("Buy", w.buy)
        if (w.included.isEmpty() && w.free.isEmpty() && w.rent.isEmpty() && w.buy.isEmpty()) rows += Row("Not on any $where service just now.")
        if (w.link.isNotBlank()) rows += LinkOut.row(app, "All the options", "Where to watch: ${f.name}", w.link)
        Catalogs.wrap("Where-to-watch data from JustWatch, via TMDB.", cols).forEach { rows += Row(it) }
        return rows
    }

    /** Review scores and the age rating, from MDBList with your key (kept 12 hours). */
    private fun lookUpRatings(app: MainActivity, f: Full, screen: Screen) {
        val key = Settings.mdblistKey(app)
        if (key.isBlank() || !f.id.startsWith("tt") || Ratings.known(f.id) != null) return
        Net.async({ Ratings.load(key, f.type, f.id) }) { r ->
            if (r.getOrNull() != null && app.isTop(screen)) { screen.rows = rows(app, f); app.refresh(screen) }
        }
    }

    /** Looks up Where to watch once the details are in (a quick TMDB call; kept a day). */
    private fun lookUpWatch(app: MainActivity, f: Full, screen: Screen) {
        val key = Settings.tmdbKey(app)
        val region = Settings.watchRegion(app)
        if (key.isBlank() || (f.type != "movie" && f.type != "series") || WhereToWatch.known(f.type, f.id, region) != null) return
        Net.async({
            WhereToWatch.load(key, f.type, f.id, f.imdbUrl, region)
            // Your country's age rating when the details have none (before MDBList's US one).
            if (f.certification.isBlank()) runCatching { AgeRatings.fetch(key, region, f.type, f.id); AgeRatings.save() }
        }) {
            if (app.isTop(screen)) { screen.rows = rows(app, f); app.refresh(screen) }
        }
    }

    /** A plain text bar, filled as far as [pos] is through [dur]. */
    private fun progressBar(pos: Long, dur: Long, width: Int = 8): String {
        val n = (pos.toDouble() / dur * width).toInt().coerceIn(0, width)
        return "█".repeat(n) + "░".repeat(width - n)
    }

    /** ✓ for watched, time left for started. */
    private fun mark(app: MainActivity, v: Video): String {
        val p = History.progress(app, v.id) ?: return ""
        return when {
            p.done -> "✓"
            p.position > 60_000 && p.duration > 0 -> "${History.clock(p.duration - p.position)} left"
            p.position > 60_000 -> "started"
            else -> ""
        }
    }

    private fun episodes(app: MainActivity, f: Full, seasonName: String, eps: List<Video>): Screen {
        val rc = Settings.ratingsConfig(app)
        fun build() = eps.map { v ->
            val num = "E" + v.episode.toString().padStart(2, '0')
            val title = v.title.ifEmpty { "Episode ${v.episode}" }
            val date = when {
                v.released.isBlank() -> ""
                upcoming(v.released) -> "${v.released}  upcoming"
                else -> v.released
            }
            Row(
                "$num  $title", listOf(mark(app, v), date, Ratings.episodeShort(v.id, rc)).filter { it.isNotEmpty() }.joinToString("   "),
                opens = { episode(app, f, seasonName, v) },
                play = {
                    app.push(Streams.playBest(app, f.type, v.id, "${f.name} ${epLabel(v)}", f.runtime, watchFor(f, v), History.resumeAt(app, v.id)))
                },
            )
        }
        val screen = Screen("${f.name} › $seasonName", build())
        // Start on the first episode not yet watched.
        screen.position = eps.indexOfFirst { History.progress(app, it.id)?.done != true }.coerceAtLeast(0)
        screen.onShow = {
            screen.rows = build()
            app.refresh(screen)
        }
        // Episode scores (TMDB), the whole season in one go.
        val tmdb = Settings.tmdbKey(app); val season = eps.firstOrNull()?.season ?: 0
        if (tmdb.isNotBlank() && f.id.startsWith("tt") && !Ratings.triedSeason(f.id, season)) Net.async({ Ratings.season(tmdb, f.id, season) }) { r ->
            if (r.getOrNull() == true) { screen.rows = build(); if (app.isTop(screen)) app.refresh(screen) }
        }
        return screen
    }

    private fun episode(app: MainActivity, f: Full, seasonName: String, v: Video): Screen {
        val label = epLabel(v)
        var told = !Settings.hideSpoilers(app)
        fun build(): List<Row> {
            val rows = playRows(app, f, v, "${f.name} $label").toMutableList()
            if (upcoming(v.released)) CalendarExport.row(app, "${f.name} $label", v.released, "Stremonino: ${f.name}")?.let { rows += it }
            rows += Row("────────────────────")
            rows += Row(info("Episode", "$seasonName, episode ${v.episode}"))
            if (v.released.isNotBlank()) rows += Row(info("Released", v.released + if (upcoming(v.released)) " (upcoming)" else ""))
            Ratings.knownEpisode(v.id)?.let { rows += Row(info("Rating", Ratings.episodeLine(it, Settings.ratingsConfig(app)))) }
            mark(app, v).takeIf { it.isNotEmpty() }?.let { rows += Row(info("Watched", if (it == "✓") "yes ✓" else it)) }
            // How far through, out of how long, as a bar.
            History.progress(app, v.id)?.takeIf { !it.done && it.position > 60_000 && it.duration > 0 }?.let { p ->
                rows += Row(info("Progress", progressBar(p.position, p.duration) + " " + (p.position * 100 / p.duration) + "%"))
            }
            if (mark(app, v) == "✓") rows += Row("Remove from watched", action = {
                History.unwatch(app, f.id, f.type, v.id, label, stremioOrder(f))
                app.toast("$label is no longer marked as watched")
                app.refreshTop()
            })
            if (v.overview.isNotBlank()) {
                rows += Row("────────────────────")
                if (told || History.progress(app, v.id) != null) Catalogs.wrap(v.overview, app.columns()).forEach { rows += Row(it) }
                else rows += Row("Its story is hidden until you've seen it", "show it  ►", action = { told = true; app.refreshTop() })
            }
            // Step through the episodes from here, instead of going back to the list.
            val list = ordered(f)
            val i = list.indexOfFirst { it.id == v.id }
            val prev = if (i > 0) list[i - 1] else null
            val next = if (i >= 0) list.getOrNull(i + 1) else null
            if (prev != null || next != null) rows += Row("────────────────────")
            next?.let { n -> rows += Row("Next episode: ${(epLabel(n) + "  " + n.title).trim()}", "►", action = { app.replaceTop(episodeScreen(app, f, n)) }) }
            prev?.let { p -> rows += Row("Previous episode: ${(epLabel(p) + "  " + p.title).trim()}", "◄", action = { app.replaceTop(episodeScreen(app, f, p)) }) }
            return rows
        }
        val screen = Screen("${f.name} › $label  ${v.title}", build())
        screen.onShow = {
            screen.rows = build()
            app.refresh(screen)
            Net.later(1_500, Runnable { if (app.isTop(screen)) Streams.prefetch(app, f.type, v.id) })
            val tmdb = Settings.tmdbKey(app)
            if (tmdb.isNotBlank() && !Ratings.triedEpisode(v.id)) Net.async({ Ratings.episode(tmdb, v.id) }) { r ->
                if (r.getOrNull() != null && app.isTop(screen)) { screen.rows = build(); app.refresh(screen) }
            }
        }
        return screen
    }

    private val day = SimpleDateFormat("yyyy-MM-dd", Locale.UK).apply { timeZone = TimeZone.getTimeZone("UTC") }

    private fun upcoming(date: String): Boolean =
        date.length == 10 && date > day.format(Date())
}
