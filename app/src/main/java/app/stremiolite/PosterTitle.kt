package app.stremiolite

import android.annotation.SuppressLint
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Typeface
import android.view.KeyEvent

/**
 * A title's page as Modern lays it out, for sticks too old for Modern: Play best, then Basket, Checkout,
 * Lists, Follow and More, with a show's episodes a step below. Everything it does is Classic's own;
 * the whole text page is still there under More › Full details.
 */
@SuppressLint("ViewConstructor")
class PosterTitle(app: MainActivity, private val item: Meta, private val textPage: () -> Screen) : Board(app) {
    private enum class At { PLAY, ACTS, SEASONS, CARDS, /** Details, and more like this. */ ABOUT }

    /** An episode, or a film of a collection. */
    private class Card(val video: Video, val name: String, val date: String, val picture: String) {
        var word = ""; var loud = false; var part = 0f; var out = true
        /** Not seen, and you'd rather not know: no picture, no story. */
        var hush = false
    }
    private class Act(val icon: Icon, val label: String, val on: Boolean, val nudge: Boolean = false, val go: () -> Unit)
    /** What Play would play. */
    private class Target(val kind: String, val video: Video? = null, val at: Long = 0, val of: Long = 0)

    private var full: Full? = null
    private var problem = ""
    private var isShow = item.type == "series"
    private var collection = false

    private var at = At.PLAY
    private var act = 0
    private var season = 0           // place in [seasons]
    private var card = 0
    private var picked = ""
    private var seasons: List<Int> = emptyList()
    private var cards: List<Card> = emptyList()
    private var x = -1f
    private var chipsX = -1f

    // Worked out when something changes, not on every frame.
    private var target = Target("none")
    private var name = item.name
    private var badge = ""
    private var facts = ""
    private var people = ""
    private var story: List<String> = emptyList()
    private var playText = "Loading…"
    private var streams = ""
    private var sits = ""
    private var acts: List<Act> = emptyList()
    private var cardHead = ""
    private var cardStory: List<String> = emptyList()
    private var cardFor: Any? = null

    private val left = 68 * u
    private val pw = (150 * u).toInt()
    private val ph = (225 * u).toInt()
    private val cw = (262 * u).toInt()
    private val ch = (147 * u).toInt()
    private val step = cw + 18 * u
    private val aw = (832 * u).toInt()
    private val ah = (468 * u).toInt()

    private val poster = Posters(app.applicationContext, pw, ph, THEME.background, threads = 1, share = 32) { invalidate() }
    private val art = Posters(app.applicationContext, aw, ah, THEME.background, Posters.Finish.FADE, threads = 1, share = 24) { invalidate() }
    private val stills = Posters(app.applicationContext, cw, ch, THEME.background, threads = 2, share = 16) { invalidate() }
    private var posterLink = poster.link(item.poster, item.id)
    private var artLink = wideOf(item.background)

    private val big = ink(44f, THEME.text, space)
    private val head = ink(23f, THEME.text, space)
    private val body = ink(18f, THEME.text, inter)
    private val soft = ink(16f, THEME.dim, inter)
    private val mono = ink(14f, THEME.dim, Typeface.MONOSPACE)
    private val gold = ink(14f, THEME.title, Typeface.MONOSPACE)
    private val playInk = ink(20f, THEME.barText, space)
    private val small = ink(15f, THEME.text, inter)
    private val number = ink(38f, THEME.dim, space)
    private val cardInk = ink(17f, THEME.text, space)
    private val epInk = ink(20f, THEME.title, space)

    init { work() }

    private fun wideOf(url: String) = when {
        url.startsWith("http") -> art.wide(url, "w780")
        Regex("tt\\d+").matches(item.id) -> "https://images.metahub.space/background/medium/${item.id}/img"
        else -> ""
    }

    // ---- what's on it --------------------------------------------------------------------------

    fun loaded(f: Full) {
        full = f
        problem = ""
        isShow = f.videos.any { it.season > 0 || it.episode > 0 } && f.type != "movie"
        collection = !isShow && f.videos.isNotEmpty()
        if (item.poster.isEmpty()) poster.link(f.poster, f.id).let { if (it.isNotEmpty()) posterLink = it }
        if (f.background.isNotEmpty()) artLink = wideOf(f.background)
        seasons = if (!isShow) emptyList() else f.videos.map { it.season }.distinct().let { l -> l.filter { it > 0 }.sorted() + l.filter { it <= 0 }.sorted() }
        target = findTarget()
        target.video?.let { v -> season = seasons.indexOf(v.season).coerceAtLeast(0) }
        fillCards(toTarget = true)
        work()
        lookFor()
        want()
        invalidate()
    }

    fun failed(why: String) { problem = "Couldn't load the details ($why). Go back and open it again to retry."; work(); invalidate() }

    override fun shown() { sliding = PosterHome.slides(app); want(); invalidate() }

    override fun refreshed() {
        // Back from the player with the one you'd picked watched: on to whatever comes next.
        if (picked.isNotEmpty() && History.progress(app, picked)?.done == true) picked = ""
        val was = target.video?.id
        facts2 = null
        work()
        if (at != At.CARDS && at != At.SEASONS && target.video != null && target.video?.id != was) {
            season = seasons.indexOf(target.video!!.season).coerceAtLeast(0)
            fillCards(toTarget = true)
        } else markCards()
        want()
        invalidate()
    }

    override fun covered() = rest()
    override fun rest() { poster.rest(); art.rest(); stills.rest(); likes.rest() }
    override fun close() { shut = true; removeCallbacks(lookup); poster.close(); art.close(); stills.close(); likes.close() }

    // ---- details, and more like this -----------------------------------------------------------

    private val likes = Posters(app.applicationContext, pw, ph, THEME.background, threads = 2, share = 24) { invalidate() }
    private var liked: List<ForYou.Pick> = emptyList()
    private var likeNote = ""
    private var like = 0
    private var likeX = -1f
    private var shut = false
    /** The facts in two columns, wrapped; put together when they're first drawn, and again when more is known. */
    private var facts2: Pair<List<Pair<String, List<String>>>, List<Pair<String, List<String>>>>? = null

    /** Asked for a moment after the page opens, so its own picture and episodes come first. */
    private val lookup = Runnable {
        val f = full ?: return@Runnable
        if (f.type != "movie" && f.type != "series") return@Runnable
        val tmdb = Settings.tmdbKey(app)
        val mdb = Settings.mdblistKey(app)
        fun again(r: Result<*>) { if (!shut) { facts2 = null; work(); invalidate() } }
        if (mdb.isNotBlank() && f.id.startsWith("tt") && Ratings.known(f.id) == null) Net.async({ Ratings.load(mdb, f.type, f.id) }) { again(it) }
        if (tmdb.isBlank()) return@Runnable
        if (f.certification.isBlank()) Net.async({ AgeRatings.fetch(tmdb, Settings.watchRegion(app), f.type, f.id); AgeRatings.save() }) { again(it) }
        if (!collection) Net.async({ ForYou.findSimilar(tmdb, f.type, f.id, f.name) }) { r ->
            if (shut) return@async
            liked = r.getOrNull().orEmpty().distinctBy { it.id }.filter { KidsGuard.allows(app, it.id) }
            likeNote = r.exceptionOrNull()?.let { "Couldn't look for similar titles: " + Net.describe(it) } ?: if (liked.isEmpty()) "Nothing similar found." else ""
            want(); invalidate()
        }
    }

    private fun lookFor() {
        val f = full ?: return
        like = 0; likeX = -1f; facts2 = null
        liked = ForYou.knownSimilar(f.id).orEmpty().filter { KidsGuard.allows(app, it.id) }
        likeNote = if (collection) "" else if (Settings.tmdbKey(app).isBlank()) "Add a TMDB key in You › Settings › Streams › Your keys to see similar titles." else "Finding similar titles…"
        removeCallbacks(lookup)
        postDelayed(lookup, 700)
    }

    private val label = ink(16f, THEME.dim, inter)
    private val fact = ink(17f, THEME.text, inter)

    private fun factLines(): Pair<List<Pair<String, List<String>>>, List<Pair<String, List<String>>>> = facts2 ?: run {
        val f = full
        val one = ArrayList<Pair<String, List<String>>>()
        val two = ArrayList<Pair<String, List<String>>>()
        if (f != null) {
            val w = 420 * u
            fun add(to: ArrayList<Pair<String, List<String>>>, k: String, v: String, most: Int = 1) { if (v.isNotBlank()) to += k to wrap(v, fact, w, most) }
            val scores = Ratings.known(f.id)
            if (scores != null && (scores.scores.isNotEmpty() || scores.overall > 0)) one += "Ratings" to Ratings.lines(scores, Settings.ratingsConfig(app), 44).take(4)
            else add(one, "IMDb", f.rating)
            add(one, "Age rating", Ratings.ageLine(f.certification, scores, f.id))
            add(one, "Director", f.director.take(3).joinToString(", "))
            add(one, "Cast", f.cast.take(8).joinToString(", "), 3)
            add(one, "Genres", f.genres.joinToString(", "))
            DetailExtras.history(History.infos(app).firstOrNull { it.id == f.id }).forEach { (k, v) -> add(two, k, v) }
            DetailExtras.facts(f, DetailExtras.today()).filter { it.first != "Age rating" }.forEach { (k, v) -> add(two, k, v, 2) }
        }
        (one to two).also { facts2 = it }
    }

    private fun about(c: Canvas) {
        c.drawText(cut(name, big, width - left * 2 - 240 * u), left, 84 * u, big)
        val (one, two) = factLines()
        for ((n, col) in listOf(one, two).withIndex()) {
            val x0 = left + n * 580 * u
            var y0 = 130 * u
            for ((k, v) in col) {
                if (y0 + (v.size - 1) * 25 * u > 356 * u) break
                c.drawText(k, x0, y0, label)
                v.forEachIndexed { i, s -> c.drawText(s, x0 + 128 * u, y0 + i * 25 * u, fact) }
                y0 += (v.size * 25 + 5) * u
            }
        }
        if (collection) return
        c.drawText("More like this", left, 398 * u, head)
        if (liked.isEmpty()) { c.drawText(cut(likeNote, soft, width - left * 2), left, 432 * u, soft); return }
        likeRow(c, 414 * u, lit = true)
        liked.getOrNull(like)?.let { p -> c.drawText(cut(p.name + "  ·  " + listOf(if (p.type == "movie") "Film" else "Show", p.year).filter { it.isNotBlank() }.joinToString("  ·  "), cardInk, width - left * 2), left, 672 * u, cardInk.also { it.color = THEME.text }) }
    }

    private fun likeRow(c: Canvas, y: Float, lit: Boolean) {
        val each = pw + 16 * u
        val most = (liked.size * each - (width - left * 2) - 16 * u).coerceAtLeast(0f)
        likeX = ease(likeX, ((like - 1) * each).coerceIn(0f, most))
        for (i in ((likeX - left) / each).toInt().coerceAtLeast(0) until liked.size) {
            val x = Math.round(left + i * each - likeX).toFloat()
            if (x > width) break
            val p = liked[i]
            val b = likes.get(likes.link(History.poster(p.id), p.id))
            if (b != null) c.drawBitmap(b, x, y, picture)
            else {
                round(c, x, y, pw.toFloat(), ph.toFloat(), 11 * u, RAISED)
                wrap(p.name, soft, pw - 20 * u, 4).forEachIndexed { n, s -> c.drawText(s, x + 10 * u, y + 40 * u + n * 21 * u, soft) }
            }
            if (lit && i == like && !panelOpen) ring(c, x, y, pw.toFloat(), ph.toFloat(), 11 * u)
        }
    }

    private fun want() {
        poster.want(listOf(posterLink))
        art.want(listOf(artLink))
        StreamBoard.lastArt = item.id to artLink
        val first = card - 1
        stills.want((listOf(card) + (first..card + 4) + (card - 3 until first)).distinct().mapNotNull { cards.getOrNull(it)?.takeIf { c -> !c.hush }?.picture })
        if (liked.isNotEmpty() && (at == At.ABOUT || cards.isEmpty())) likes.want((like - 1..like + 6).mapNotNull { liked.getOrNull(it) }.map { likes.link(History.poster(it.id), it.id) })
    }

    private fun ep(v: Video) = Details.epLabel(v)

    private fun findTarget(): Target {
        val f = full ?: return Target("none")
        if (collection) return Target("parts")
        if (!isShow) {
            val at = History.resumeAt(app, f.id)
            return if (at > 0) Target("resume", null, at, History.progress(app, f.id)?.duration ?: 0)
            else Target(if (History.isWatched(app, f.id)) "watched" else "start")
        }
        fun with(kind: String, v: Video) = Target(kind, v, History.resumeAt(app, v.id), History.progress(app, v.id)?.duration ?: 0)
        f.videos.firstOrNull { it.id == picked }?.let { return with("picked", it) }
        val list = Details.ordered(f).filter { !Details.isUpcoming(it.released) }
        val item = History.item(app, f.id)
        item?.let { i -> list.firstOrNull { it.id == i.videoId } }?.let { v -> return with(if (item.upNext) "next" else "resume", v) }
        val next = list.firstOrNull { it.season > 0 && History.progress(app, it.id)?.done != true }
        if (next != null) return with(if (list.any { History.progress(app, it.id)?.done == true }) "next" else "start", next)
        return list.firstOrNull()?.let { Target("watched", it) } ?: Target("none")
    }

    private fun nice(day: String): String = runCatching {
        java.text.SimpleDateFormat("d MMM yyyy", java.util.Locale.UK).format(java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.UK).parse(day)!!)
    }.getOrDefault("")

    private fun fillCards(toTarget: Boolean) {
        val f = full ?: return
        cards = when {
            collection -> SearchRank.parts(f.videos).map { v -> Card(v, v.title.ifEmpty { v.id }, v.released.take(4), stills.wide(v.thumbnail, "w300")) }
            isShow -> f.videos.filter { it.season == seasons.getOrNull(season) }.sortedBy { it.episode }
                .map { v -> Card(v, "${v.episode}. " + v.title.ifEmpty { "Episode ${v.episode}" }, nice(v.released), stills.wide(v.thumbnail, "w300")) }
            else -> emptyList()
        }
        markCards()
        card = if (toTarget) cards.indexOfFirst { it.video.id == target.video?.id }.coerceAtLeast(0) else 0
        x = -1f
    }

    private fun markCards() {
        val week = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.UK).format(java.util.Date(System.currentTimeMillis() - 7 * 86_400_000L))
        val marks = if (collection) History.marks(app) else emptyMap()
        cards.forEach { c ->
            val p = History.progress(app, c.video.id)
            val mine = c.video.id == target.video?.id
            c.hush = isShow && p == null && Settings.hideSpoilers(app)
            c.out = !Details.isUpcoming(c.video.released)
            c.loud = false
            c.word = when {
                p?.done == true || marks[c.video.id] == Marks.WATCHED -> "✓ WATCHED"
                !c.out -> "OUT " + nice(c.video.released).uppercase()
                mine -> { c.loud = true; when (target.kind) { "resume" -> "CONTINUE"; "picked" -> "PICKED"; else -> "NEXT UP" } }
                c.video.released.length == 10 && c.video.released >= week -> { c.loud = true; "NEW" }
                else -> ""
            }
            c.part = if (p != null && !p.done && p.duration > 0 && p.position > 60_000) p.position.toFloat() / p.duration else 0f
        }
        cardFor = null
    }

    /** Works out every line again. */
    private fun work() {
        val f = full
        target = findTarget()
        val t = target
        name = f?.name ?: item.name
        val code = t.video?.let { " · " + ep(it) } ?: ""
        badge = when (t.kind) {
            "resume" -> "CONTINUE$code"; "next" -> "NEXT UP$code"; "picked" -> "PICKED$code"
            "watched" -> if (isShow) "ALL WATCHED ✓" else "WATCHED ✓"
            "parts" -> "COLLECTION"
            else -> if (isShow) (if (f == null) "SHOW" else "START$code") else "FILM"
        }
        val rating = (f?.rating ?: "").ifBlank { item.rating }
        facts = listOf(if (isShow) "Show" else if (collection) "Collection" else "Film", (f?.year ?: "").ifBlank { item.year }, (f?.runtime ?: "").ifBlank { item.runtime },
            if (rating.isNotBlank()) "★ $rating" else "", f?.let { Ratings.ageLine(it.certification, Ratings.known(it.id), it.id) } ?: "",
            (f?.genres ?: item.genres).take(3).joinToString(", ")).filter { it.isNotBlank() }.joinToString("  ·  ")
        people = if (f == null) "" else listOf(if (f.director.isNotEmpty()) "Dir. " + f.director.take(2).joinToString(", ") else "", f.cast.take(3).joinToString(", ")).filter { it.isNotEmpty() }.joinToString("  ·  ")
        story = wrap((f?.description ?: "").ifBlank { item.description }, body, 800 * u, 3)
        playText = when {
            f == null -> if (problem.isEmpty()) "Loading…" else "Not loaded"
            t.kind == "parts" -> "Choose a film below"
            t.kind == "none" -> "No episodes out yet"
            t.at > 0 -> "Resume$code from ${History.clock(t.at)}" + if (t.of > 0) " of ${History.clock(t.of)}" else ""
            t.kind == "watched" -> "Play again$code"
            else -> "Play best$code"
        }
        val st = t.video?.let { NextStatus.of(it.id) } ?: NextStatus.of(item.id)
        val plays = st?.group == NextStatus.Group.READY
        streams = when {
            problem.isNotEmpty() -> problem
            st == null -> ""
            plays -> "last check: plays" + if (st.found.isNotEmpty()) " · ${st.found}" else ""
            else -> "last check: " + if (Regex("S\\d.*").matches(st.detail)) st.detail else st.detail.replaceFirstChar { it.lowercase() }
        }
        if (f == null) { acts = emptyList(); sits = ""; return }

        val next = NextList.has(app, f.id)
        val fav = History.inLibrary(app, f.id)
        val pinned = f.id in Pinned.ids(raw(Pinned.ID))
        val checkout = BasketList.has(app, f.id)
        val tier = Tiers.parse(raw(Tiers.ID)).firstOrNull { it.id == f.id }?.tier
        val lists = MyLists.parse(raw(MyLists.ID)).filter { l -> MyLists.titles(raw(l.titlesId)).any { it.id == f.id } }
        val waits = Waiting.list(app).firstOrNull { it.id == f.id }
        val film = Follow.followsFilm(app, f.id)
        val follows = f.type == "series" && Follow.isFollowed(app, f.id)
        val following = waits != null || film || follows
        acts = if (collection) listOf(Act(Icon.MORE, "More", false) { more() }) else listOf(
            Act(Icon.BASKET, "Basket", next || fav || pinned) { basket() },
            Act(Icon.CHECKOUT, if (checkout) "In Checkout" else "Checkout", checkout) { BasketList.toggle(app, f.id, f.type, f.name, f.year); if (BasketList.has(app, f.id)) CheckOutList.start(app); refreshed() },
            (lists.size + if (tier != null) 1 else 0).let { n -> Act(Icon.LISTS, if (n > 0) "Lists · $n" else "Lists", n > 0) { lists() } },
            Act(Icon.FOLLOW, if (following) "Following" else "Follow", following, nudge = !following && f.type == "movie" && st != null && !plays) { follow() },
            Act(Icon.MORE, "More", false) { more() },
        )
        act = act.coerceIn(0, acts.size - 1)
        sits = listOf(if (next) "in next watch" else "", if (fav) "a favourite" else "", if (pinned) "pinned" else "", if (checkout) "in checkout" else "",
            tier?.let { Tiers.name(it) } ?: "", lists.joinToString("  ·  ") { it.name },
            when { waits == null -> ""; waits.ready > 0 -> "a stream turned up"; waits.better -> "waiting for better than " + waits.have.ifBlank { "what's out now" }; else -> "waiting for a stream" },
            if (film) "waiting until it's out" else "",
            if (follows) "following new " + (if (Follow.mode(app, f.id) == Following.SEASONS) "seasons" else "episodes") else "",
        ).filter { it.isNotEmpty() }.joinToString("  ·  ")
    }

    // ---- what the buttons do -------------------------------------------------------------------

    private fun raw(id: String) = History.rawRemote(app, id)
    private fun put(o: org.json.JSONObject) = History.putRemote(app, o)
    private fun lines(kind: String) = full?.let { Details.libraryRows(app, it) }.orEmpty().filter { it.kind == kind }
    private fun signedIn(): Boolean = (Account.authKey(app) != null).also { if (!it) app.toast("Sign in first") }

    private fun play(v: Video?, from: Long) {
        val f = full ?: return
        app.push(Streams.playBest(app, f.type, v?.id ?: f.id, if (v == null) f.name else "${f.name} ${ep(v)}", f.runtime, Details.watchFor(f, v), from))
    }

    private fun playTarget() {
        when {
            full == null -> return
            target.kind == "parts" -> { at = At.CARDS }
            target.kind == "none" -> app.toast("No episodes are out yet")
            else -> play(target.video, target.at)
        }
    }

    private fun basket() {
        val f = full ?: return
        val pins = { f.id in Pinned.ids(raw(Pinned.ID)) }
        openPanel("Basket · ${f.name}", "Ready to watch: line it up next, keep it as a favourite, or pin it.",
            (lines("next") + lines("favourite")).map { Choice(it, app) } + Choice(if (pins()) "Unpin" else "Pin") {
                if (signedIn()) {
                    val on = !pins()
                    put(if (on) Pinned.with(raw(Pinned.ID), NextWatch.Entry(f.id, f.type, f.name, f.year)) else Pinned.without(raw(Pinned.ID), f.id))
                    app.toast(if (on) "Pinned" else "Unpinned")
                }
            })
    }

    private fun lists() {
        val f = full ?: return
        fun tier() = Tiers.parse(raw(Tiers.ID)).firstOrNull { it.id == f.id }
        val mine = MyLists.parse(raw(MyLists.ID))
        openPanel("Lists · ${f.name}", "", listOf(Choice({ "Playlists" })) + Tiers.PICK.map { p ->
            Choice({ Tiers.name(p) }, { tier()?.tier == p }) {
                if (signedIn()) put(Tiers.set(raw(Tiers.ID), f.id, f.type, f.name, if (tier()?.tier == p) null else p, tier()?.whens ?: emptySet()))
            }
        } + listOf(Choice({ "Your lists" })) + mine.map { l ->
            fun on() = MyLists.titles(raw(l.titlesId)).any { it.id == f.id }
            Choice({ l.name }, { on() }) {
                if (signedIn()) put(if (on()) MyLists.withoutTitle(raw(l.titlesId), l, f.id) else MyLists.withTitle(raw(l.titlesId), l, NextWatch.Entry(f.id, f.type, f.name, f.year)))
            }
        } + Choice("New list…") { ListsUi.make(app, NextWatch.Entry(f.id, f.type, f.name, f.year)) { refreshed() } } +
            ListsUi.mine(app).let { shared -> if (shared.isEmpty()) emptyList() else listOf(Choice({ "Shared lists" })) + shared.map { m ->
                Choice({ m.name }, { ListsUi.onShared(m, f.id) }) { ListsUi.toggleShared(app, m, NextWatch.Entry(f.id, f.type, f.name, f.year)) { refreshed() } }
            } })
        ListsUi.refresh(app) { invalidate() }
    }

    private fun follow() {
        val f = full ?: return
        if (f.type != "series") { openPanel("Follow · ${f.name}", "It moves to Ready when a stream turns up.", lines("follow").map { Choice(it, app) }); return }
        val now = if (Follow.isFollowed(app, f.id)) Follow.mode(app, f.id) else ""
        fun set(mode: String, said: String) = Choice((if (now == mode) "Following: " else "Follow: ") + said + if (now == mode) " ✓" else "") {
            if (now != mode) { Follow.follow(app, f.id, f.name, mode); Waiting.askToNotify(app); app.toast("Following ${f.name}: $said") }
        }
        openPanel("Follow · ${f.name}", "New ones come to Ready.", listOf(set(Following.EPISODES, "new episodes"), set(Following.SEASONS, "only new seasons")) +
            if (now.isEmpty()) emptyList() else listOf(Choice("Stop following") { Follow.unfollow(app, f.id); app.toast("Stopped following ${f.name}") }))
    }

    private fun more() {
        val f = full ?: return
        val t = target
        val v = t.video
        val id = v?.id ?: f.id
        val title = if (v == null) f.name else "${f.name} ${ep(v)}"
        val list = ArrayList<Choice>()
        if (t.kind != "none" && !collection) {
            val w = Details.watchFor(f, v)
            list += Choice("Other streams") { app.push(Streams.screen(app, f.type, id, title, w, t.at)) }
            list += Choice("Check streams") { app.push(Streams.playBest(app, f.type, id, title, f.runtime, w, t.at, checkOnly = true)) }
            if (t.at > 0) list += Choice("Play from the start") { play(v, 0) }
            val seen = if (v != null) History.progress(app, v.id)?.done == true else History.isWatched(app, f.id)
            list += Choice((if (seen) "Take off watched" else "Mark watched") + if (v != null) " · " + ep(v) else "") {
                if (seen) History.unwatch(app, f.id, f.type, id, v?.let { ep(it) } ?: "", if (v == null) emptyList() else Details.stremioOrder(f))
                else { History.record(app, w, null, null, true); picked = "" }
                app.toast(if (seen) "Taken off watched" else "Marked watched")
            }
        }
        if (!collection) { list += lines("more").map { Choice(it, app) }; list += lines("ready").filter { it.action != null }.map { Choice(it, app) } }
        Trailers.row(app, f)?.let { list += Choice(it, app) }
        if (v != null) list += Choice("Episode details") { app.push(Details.episodeScreen(app, f, v)) }
        list += Choice("Full details") { app.push(textPage()) }
        openPanel(f.name, "", list)
    }

    // ---- the remote ----------------------------------------------------------------------------

    private val low get() = at == At.SEASONS || at == At.CARDS || at == At.ABOUT

    override fun back() { if (low) at = At.PLAY else app.back() }

    override fun press(code: Int, repeats: Int) {
        val ok = code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER
        if (code == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE || code == KeyEvent.KEYCODE_MEDIA_PLAY) {
            if (repeats == 0) { val c = cards.getOrNull(card); if (at == At.CARDS && c != null && c.out) go(c, play = true) else playTarget() }
            return
        }
        when (at) {
            At.PLAY -> if (ok) { if (repeats == 0) playTarget() } else if (code == KeyEvent.KEYCODE_DPAD_DOWN && acts.isNotEmpty()) at = At.ACTS
            At.ACTS -> when {
                ok -> if (repeats == 0) acts.getOrNull(act)?.go?.invoke()
                code == KeyEvent.KEYCODE_DPAD_LEFT -> if (act > 0) act--
                code == KeyEvent.KEYCODE_DPAD_RIGHT -> if (act < acts.size - 1) act++
                code == KeyEvent.KEYCODE_DPAD_UP -> at = At.PLAY
                code == KeyEvent.KEYCODE_DPAD_DOWN && repeats == 0 && full != null -> { at = if (cards.isNotEmpty()) At.CARDS else At.ABOUT; want() }
            }
            At.SEASONS -> when {
                ok || code == KeyEvent.KEYCODE_DPAD_DOWN -> if (repeats == 0) at = At.CARDS
                code == KeyEvent.KEYCODE_DPAD_UP -> if (repeats == 0) at = At.ACTS
                else -> {
                    val to = (season + if (code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_MEDIA_REWIND) -1 else 1).coerceIn(0, seasons.size - 1)
                    if (to != season) { season = to; fillCards(toTarget = true); want() }
                }
            }
            At.CARDS -> when {
                ok -> if (repeats == 0) cards.getOrNull(card)?.let { go(it, play = false) }
                code == KeyEvent.KEYCODE_DPAD_UP -> if (repeats == 0) at = if (seasons.size > 1) At.SEASONS else At.ACTS
                code == KeyEvent.KEYCODE_DPAD_DOWN -> if (repeats == 0) { at = At.ABOUT; want() }
                else -> {
                    val by = when (code) { KeyEvent.KEYCODE_DPAD_LEFT -> -1; KeyEvent.KEYCODE_DPAD_RIGHT -> 1; KeyEvent.KEYCODE_MEDIA_REWIND -> -4; else -> 4 }
                    val to = (card + by).coerceIn(0, cards.size - 1)
                    if (to != card) { card = to; want() }
                }
            }
            At.ABOUT -> when {
                ok -> if (repeats == 0) liked.getOrNull(like)?.let { p -> Details.screenFor(app, p.id, p.type, p.name, p.year)?.let { app.push(it) } }
                code == KeyEvent.KEYCODE_DPAD_UP -> if (repeats == 0) { at = if (cards.isNotEmpty()) At.CARDS else At.ACTS; want() }
                code == KeyEvent.KEYCODE_DPAD_DOWN -> Unit
                else -> {
                    val by = when (code) { KeyEvent.KEYCODE_DPAD_LEFT -> -1; KeyEvent.KEYCODE_DPAD_RIGHT -> 1; KeyEvent.KEYCODE_MEDIA_REWIND -> -5; else -> 5 }
                    val to = (like + by).coerceIn(0, (liked.size - 1).coerceAtLeast(0))
                    if (to != like) { like = to; want() }
                }
            }
        }
    }

    private fun go(c: Card, play: Boolean) {
        val v = c.video
        if (collection) {
            val own = v.id.startsWith("tt") || v.id.startsWith("tmdb:")
            app.push((if (own) Details.screenFor(app, v.id, "movie", c.name, v.released.take(4), autoPlay = play) else null) ?: Streams.screen(app, "movie", v.id, c.name))
            return
        }
        if (!c.out) { app.toast("${ep(v)} is out ${nice(v.released)}"); return }
        if (play) { play(v, History.resumeAt(app, v.id)); return }
        // Picked: back up to Play, now set to this one, with its buttons beside it.
        picked = v.id
        work(); markCards()
        at = At.PLAY
    }

    // ---- drawing -------------------------------------------------------------------------------

    override fun onDraw(c: Canvas) {
        frame()
        art.get(artLink)?.let { c.drawBitmap(it, width - aw.toFloat(), 0f, picture) }
        if (at == At.ABOUT) about(c) else if (low) episodes(c) else top(c)
        who(c)
        drawPanel(c)
        if (moving) postInvalidateOnAnimation()
    }

    private fun top(c: Canvas) {
        val has = posterLink.isNotEmpty()
        val tx = if (has) left + 154 * u else left
        if (has) {
            box.set(left, 34 * u, left + 128 * u, 226 * u)
            val b = poster.get(posterLink)
            if (b != null) c.drawBitmap(b, null, box, picture) else { fill.color = RAISED; c.drawRoundRect(box, 10 * u, 10 * u, fill) }
        }
        val room = width - tx - 60 * u
        badge(c, badge, tx, 84 * u, room, loud = true)
        c.drawText(cut(name, big, room), tx, 160 * u, big)
        c.drawText(cut(facts, body, room), tx, 194 * u, body)
        c.drawText(cut(people, soft, room), tx, 221 * u, soft)
        story.forEachIndexed { i, s -> c.drawText(s, left, (262 + i * 26) * u, body) }

        // Play best.
        val bw = playInk.measureText(playText) + 92 * u
        val lit = at == At.PLAY
        round(c, left, 345 * u, bw, 57 * u, 11 * u, THEME.title)
        fill.color = THEME.barText
        shapeOfPlay.let { c.save(); c.translate(left + 34 * u, 373.5f * u); c.drawPath(it, fill); c.restore() }
        c.drawText(playText, left + 58 * u, 380 * u, playInk)
        if (lit && !panelOpen) ring(c, left, 345 * u, bw, 57 * u, 11 * u)
        if (streams.isNotEmpty()) c.drawText(cut(streams, mono, width - left * 2), left, 427 * u, mono)

        acts.forEachIndexed { i, a ->
            val cx = left + (43 + i * 104) * u
            val cy = 476 * u
            val on = at == At.ACTS && i == act
            fill.color = if (on) THEME.title else if (a.on) TINT else RAISED
            c.drawCircle(cx, cy, 29 * u, fill)
            if (a.on || a.nudge) { stroke.color = THEME.title; stroke.strokeWidth = 1.5f * u; c.drawCircle(cx, cy, 29 * u, stroke) }
            icon(c, a.icon, cx, cy, if (on) THEME.barText else if (a.on || a.nudge) THEME.title else THEME.text)
            if (on && !panelOpen) { stroke.color = THEME.text; stroke.strokeWidth = 4 * u; c.drawCircle(cx, cy, 35 * u, stroke) }
            c.drawText(a.label, cx - small.measureText(a.label) / 2, 533 * u, small)
        }
        if (sits.isNotEmpty()) c.drawText(cut(sits, gold, width - left * 2), left, 562 * u, gold)
        if (cards.isNotEmpty()) {
            c.drawText(if (collection) "Films in this collection" else seasons.getOrNull(season)?.let { if (seasons.size > 1) "Episodes · " + seasonName(it) else "Episodes" } ?: "Episodes", left, 612 * u, head)
            row(c, 632 * u, lit = false)
        } else if (full != null && !isShow) {
            c.drawText(if (liked.isEmpty()) "Details" else "Details  ·  More like this", left, 612 * u, head)
            if (liked.isNotEmpty()) likeRow(c, 632 * u, lit = false) else c.drawText("Ratings, cast and more  ▾".removeSuffix("  ▾"), left, 642 * u, soft)
        }
    }

    private val shapeOfPlay = android.graphics.Path().apply { moveTo(-7 * u, -10 * u); lineTo(10 * u, 0f); lineTo(-7 * u, 10 * u); close() }

    private fun seasonName(s: Int) = if (s > 0) "Season $s" else "Specials"

    private fun episodes(c: Canvas) {
        val now = cards.getOrNull(card)
        if (now != null && cardFor !== now) {
            cardFor = now
            val v = now.video
            cardHead = cut(if (collection) now.name + "  ·  " + now.date else listOf(ep(v), v.title, now.date).filter { it.isNotEmpty() }.joinToString("  ·  "), epInk, width - left * 2)
            cardStory = if (now.hush && v.overview.isNotBlank()) listOf("Its story is hidden until you've seen it.") else wrap(v.overview.ifBlank { if (collection) "" else "No description yet." }, body, 900 * u, 4)
        }
        c.drawText(cut(name, big, width - left * 2), left, 84 * u, big)
        c.drawText(cardHead, left, 122 * u, epInk)
        cardStory.forEachIndexed { i, s -> c.drawText(s, left, (156 + i * 26) * u, body) }
        if (seasons.size > 1) chips(c)
        row(c, 350 * u, lit = at == At.CARDS)
        c.drawText(if (liked.isEmpty()) "Details" else "Details  ·  More like this", left, 640 * u, head)
        c.drawText("Press down", left, 668 * u, soft)
    }

    /** The seasons, the chosen one kept in view. */
    private fun chips(c: Canvas) {
        val w = 122 * u
        val gap = 12 * u
        val all = seasons.size * (w + gap)
        val want = (season * (w + gap) - width / 2f + w).coerceIn(0f, (all - (width - left * 2)).coerceAtLeast(0f))
        chipsX = ease(chipsX, want)
        seasons.forEachIndexed { i, s ->
            val cx = left + i * (w + gap) - chipsX
            if (cx > width || cx + w < 0) return@forEachIndexed
            val on = i == season
            round(c, cx, 276 * u, w, 44 * u, 10 * u, if (on) THEME.title else RAISED)
            val ink = if (on) playInk else small
            val label = seasonName(s)
            val size = ink.textSize
            ink.textSize = 16 * u
            c.drawText(label, cx + (w - ink.measureText(label)) / 2, 304 * u, ink)
            ink.textSize = size
            if (on && at == At.SEASONS && !panelOpen) ring(c, cx, 276 * u, w, 44 * u, 10 * u)
        }
    }

    private fun row(c: Canvas, y: Float, lit: Boolean) {
        // The one you're on stays second from the left, so the one before it shows.
        val most = (cards.size * step - (width - left * 2) - 18 * u).coerceAtLeast(0f)
        x = ease(x, ((card - 1) * step).coerceIn(0f, most))
        val from = ((x - left) / step).toInt().coerceAtLeast(0)
        for (i in from until cards.size) {
            val cx = Math.round(left + i * step - x).toFloat()
            if (cx > width) break
            val k = cards[i]
            val b = if (k.hush) null else stills.get(k.picture)
            if (b != null) c.drawBitmap(b, cx, y, picture)
            else {
                round(c, cx, y, cw.toFloat(), ch.toFloat(), 10 * u, RAISED)
                val n = if (collection) k.name else "E${k.video.episode}"
                if (collection) c.drawText(cut(n, cardInk, cw - 24 * u), cx + 12 * u, y + ch / 2, cardInk)
                else c.drawText(n, cx + (cw - number.measureText(n)) / 2, y + ch / 2 + 13 * u, number)
            }
            if (k.word.isNotEmpty()) badge(c, k.word, cx + cw - 8 * u, y + 8 * u, cw - 30 * u, loud = k.loud, ends = true)
            if (k.part > 0) bar(c, cx, y + ch, cw.toFloat(), k.part)
            if (low) {
                cardInk.color = if (k.out) THEME.text else THEME.dim
                c.drawText(cut(k.name, cardInk, cw.toFloat()), cx, y + ch + 30 * u, cardInk)
                c.drawText(k.date, cx, y + ch + 54 * u, mono)
            }
            if (lit && i == card && !panelOpen) ring(c, cx, y, cw.toFloat(), ch.toFloat(), 10 * u)
        }
    }
}
