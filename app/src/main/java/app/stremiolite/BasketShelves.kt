package app.stremiolite

/**
 * The Basket as Modern lays it out, put together from Classic's own lists: the billboard, a shelf for
 * each part of the journey, the calendar and your lists. Only what's in them; [PosterHome] draws it.
 */
class BasketShelves private constructor(
    val billboard: List<Pair<String, Item>>, val above: List<Shelf>, val dated: Map<String, List<Item>>, val below: List<Shelf>,
) {
    class Item(
        /** The film or show to open. */
        val id: String, val type: String, val name: String, val year: String,
        /** What it says at the top, and the few words on the poster. */
        val line: String, val badge: String = "", val loud: Boolean = false, val part: Float = 0f,
        val poster: String = "", val background: String = "",
        /** Plays it straight away (the Play button); null: the title's own "what's next". */
        val play: (() -> Unit)? = null,
        /** In Checkout: its entry, to choose where it goes. */
        val choose: NextWatch.Entry? = null,
    )

    class Shelf(val key: String, val name: String, val items: List<Item>, val all: (() -> Screen)? = null)

    val empty get() = above.isEmpty() && below.isEmpty()

    companion object {
        private val MONTHS = "Jan Feb Mar Apr May Jun Jul Aug Sep Oct Nov Dec".split(' ')

        /** "27 Dec" from "2026-12-27". */
        fun short(day: String): String = day.split('-').let { p -> if (p.size == 3) "${p[2].toIntOrNull() ?: ""} ${MONTHS.getOrElse((p[1].toIntOrNull() ?: 0) - 1) { "" }}" else "" }

        fun read(app: MainActivity): BasketShelves = Pass.run { build(app) }

        private fun build(app: MainActivity): BasketShelves {
            val shows = NewEpisodes.shows().associateBy { it.id }
            fun item(id: String, type: String, name: String, year: String, line: String, badge: String = "", loud: Boolean = false, part: Float = 0f,
                     play: (() -> Unit)? = null, choose: NextWatch.Entry? = null) =
                Item(id, if (type == "movie") "movie" else "series", name, year, line, badge, loud, part,
                    shows[id]?.poster?.ifEmpty { null } ?: History.poster(id), shows[id]?.background.orEmpty(), play, choose)

            val watching = History.continueWatching(app).map { i ->
                val ep = i.label.substringBefore(' ')
                val left = if (i.duration > 0) minutes(i.duration - i.position) + " left" else ""
                val say = if (i.upNext) "next: $ep" else listOf(if (i.type == "movie") "" else ep, left).filter { it.isNotEmpty() }.joinToString(" · ")
                item(i.id, i.type, i.name, i.year, say, if (i.upNext) say else if (i.type != "movie" && ep.isNotEmpty()) ep else left,
                    part = if (i.duration > 0 && !i.upNext) i.position.toFloat() / i.duration else 0f)
            }
            val waits = Waiting.current(app)
            val byId = waits.associate { it.id to (it.better to it.ready) }
            val next = NextList.all(app).distinctBy { it.show.ifEmpty { it.id } }.map { e ->
                val st = if (e.isEpisode) null else NextStatus.effective(e.id) { byId[it] }
                val plays = e.isEpisode || st?.group == NextStatus.Group.READY
                item(e.show.ifEmpty { e.id }, if (e.isEpisode) "series" else e.type, e.name, e.year, if (e.isEpisode) "new episode, lined up" else st?.detail ?: "lined up", if (plays) "plays" else "", plays)
            }
            val ready = Ready.films(app).map { e ->
                item(e.id, e.type, e.name, e.year, (if (e.better) "better version found" else "a stream turned up") + if (e.found.isNotBlank()) ": ${e.found}" else "", "plays", true)
            } + Ready.episodes(app).distinctBy { it.show.id }.map { x ->
                val ep = Details.epLabel(x.ep)
                item(x.show.id, "series", x.show.name, "", (if (Releases.opensSeason(x.ep)) "new season · " else "new episode · ") + listOf(ep, x.ep.title).filter { it.isNotBlank() }.joinToString(" "), ep, true,
                    play = { app.push(Details.playEpisode(app, x.show, x.ep)) })
            }
            val checkout = BasketList.all(app).map { e ->
                val st = NextStatus.of(e.id)
                val plays = st?.group == NextStatus.Group.READY
                item(e.id, e.type, e.name, e.year, if (st == null) "checking streams…" else CheckOut.line(e.id) + CheckOut.subs(e.id, Settings.subtitleLanguage(app)).let { if (it.isEmpty()) "" else " · $it" },
                    if (st == null) "" else if (plays) "plays" else if (st.group == NextStatus.Group.SOON) st.detail.substringBefore(" · ") else "no stream yet", plays, choose = if (st == null) null else e)
            }
            val notOut = Follow.films(app)
            val films = FollowedShows.filmEvents().orEmpty()
            val streams = waits.filter { !it.better && it.ready == 0L && notOut.none { f -> f.id == it.id } }.map { item(it.id, it.type, it.name, it.year, "no stream yet") } +
                notOut.map { f -> item(f.id, "movie", f.name, f.year, f.note.ifBlank { "not out yet" }, films.firstOrNull { it.film.id == f.id }?.let { "out " + short(it.day) } ?: "") }
            val better = waits.filter { it.better && it.ready == 0L }.map { item(it.id, it.type, it.name, it.year, "have: " + it.have.ifBlank { "what's out now" }) }

            // Followed shows with something still to come, soonest first.
            val rec = Follow.raw(app)
            val due = Waiting.shownShows(app).filter { !Following.ended(it) }.map { it to Releases.upcoming(it, 3650).firstOrNull() }.sortedBy { it.second?.released ?: "9" }
            fun coming(mode: Boolean) = due.filter { (Following.mode(rec, it.first.id) == Following.SEASONS) == mode }
                .map { (s, v) -> item(s.id, "series", s.name, "", Following.nextText(s), v?.let { short(it.released) } ?: "") }

            val everyone = watching + next + ready + streams + better + checkout
            fun known(id: String) = everyone.firstOrNull { it.id == id }
            fun kept(l: List<NextWatch.Entry>) = l.map { e -> known(e.show.ifEmpty { e.id })?.takeIf { e.show.isEmpty() } ?: item(e.show.ifEmpty { e.id }, if (e.isEpisode) "series" else e.type, e.name, e.year, "") }
            val pinned = kept(Pinned.parse(raw(app, Pinned.ID)))

            val hour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
            val lists = MyLists.parse(raw(app, MyLists.ID)).associateBy { "p:" + it.id }
            val shared = ListsUi.mine(app).associateBy { "s:" + it.list }
            val mine = ListsUi.ordered(app)
            /** One of your lists, or a shared one with what's to watch on it. */
            fun shelf(key: String): Shelf? = lists[key]?.let { l ->
                Shelf("l:" + l.id, l.name + if (l.timed) "  ·  ${l.hours}" else "", kept(MyLists.titles(raw(app, l.titlesId)))) { ListsUi.list(app, l.id) }
            } ?: shared[key]?.let { m ->
                Shelf(key, m.name + "  ·  shared", ListsUi.views[m.list]?.toWatch.orEmpty().map { i ->
                    val votes = if (i.votes > 0) "${i.votes} vote" + (if (i.votes == 1) "" else "s") else ""
                    item(i.title, i.type, i.name, i.year, listOf("added by ${i.byName}", votes).filter { it.isNotEmpty() }.joinToString(" · "), votes)
                }) { ListsUi.shared(app, m.list) }
            }
            fun now(key: String) = lists[key]?.on(hour) == true
            val tiers = Tiers.parse(raw(app, Tiers.ID))

            val above = listOf(Shelf("PINNED", "Pinned", pinned)) + mine.filter { now(it) }.mapNotNull { shelf(it) } + listOf(
                Shelf("CONTINUE", "Continue watching", watching) { Home.continueScreen(app) },
                Shelf("NEXT", "Next watch", next) { NextList.screen(app) },
                Shelf("READY", "Ready", ready) { Ready.screen(app) },
                Shelf("CHECKOUT", "Checkout", checkout) { CheckOutList.screen(app) },
            )
            val waiting = { Waiting.screen(app) }
            val below = listOf(
                Shelf("EPISODES", "New episodes coming", coming(false), waiting), Shelf("BETTER", "Better versions", better, waiting),
                Shelf("STREAMS", "Waiting for a stream", streams, waiting), Shelf("SEASONS", "Next seasons", coming(true), waiting),
            ) + mine.filter { !now(it) }.mapNotNull { shelf(it) } +
                Tiers.ALL.map { t -> Shelf("t:$t", Tiers.name(t), kept(tiers.filter { it.tier == t }.reversed().map { NextWatch.Entry(it.id, it.type, it.name, "") })) }

            val dated = LinkedHashMap<String, MutableList<Item>>()
            NewEpisodes.shows().forEach { s ->
                (Releases.recent(s) + Releases.upcoming(s, 36)).forEach { v ->
                    dated.getOrPut(v.released) { ArrayList() } += item(s.id, "series", s.name, "", listOf(Details.epLabel(v) + if (v.episode == 1) " · new season" else "", v.title).filter { it.isNotBlank() }.joinToString(" · "))
                }
            }
            films.forEach { e -> dated.getOrPut(e.day) { ArrayList() } += item(e.film.id, "movie", e.film.name, e.film.year, "Film · ${e.what}") }

            val board = ArrayList<Pair<String, Item>>()
            listOf("CONTINUE WATCHING" to watching, "NEXT WATCH" to next, "READY TO WATCH" to ready, "COMING BACK" to coming(false) + coming(true), "IN CHECKOUT" to checkout)
                .forEach { (label, l) -> l.firstOrNull { i -> board.none { it.second.id == i.id } }?.let { board += label to it } }
            fun real(l: List<Shelf>) = l.map { s -> Shelf(s.key, s.name, s.items.filter { KidsGuard.allows(app, it.id) }.distinctBy { it.id }, s.all) }.filter { it.items.isNotEmpty() }
            return BasketShelves(board.filter { KidsGuard.allows(app, it.second.id) }, real(above), dated, real(below))
        }

        private fun raw(app: MainActivity, id: String) = History.rawRemote(app, id)
        private fun minutes(ms: Long) = (ms.coerceAtLeast(0) / 60_000).let { if (it >= 60) "${it / 60}h ${it % 60}m" else "${it}m" }
    }
}
