package app.stremonino.modern

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.stremiolite.AccountLibrary
import app.stremiolite.Bespoke
import app.stremiolite.Flavour
import app.stremiolite.Taste
import app.stremiolite.TasteScore
import app.stremiolite.Tiers

/**
 * Stremonino Bespoke's three lists, worked out in the background (core [Bespoke] has the reasoning):
 * Your essentials from what you've liked and tiered; Something for you from titles like those;
 * Something new from what's trending and just out. No title is in two lists.
 */
/**
 * Your interests (core Interests): subjects and people from the titles you've shown you like, with how
 * clearly (liked or kept 3, a playlist or liked elsewhere 2, your Basket 1.5, what you did up to 1.5),
 * worked out again at most once a minute.
 */
object InterestsModel {
    @Volatile private var cached: Pair<Long, app.stremiolite.Interests.Found>? = null

    fun found(): app.stremiolite.Interests.Found {
        cached?.let { if (System.currentTimeMillis() - it.first < 60_000) return it.second }
        val w = LinkedHashMap<String, app.stremiolite.Interests.Liked>()
        fun add(id: String, name: String, weight: Double) { val o = w[id]; if (o == null || o.weight < weight) w[id] = app.stremiolite.Interests.Liked(id, name, weight) }
        Taste.parse(AccountLibrary.raw(Taste.ID)).filter { it.verdict == Taste.UP && it.id != Taste.YOU }.forEach { add(it.id, it.name, 3.0) }
        // Your rankings, by score (a 9.5 counts most; under 6 not at all).
        app.stremiolite.Rankings.parse(AccountLibrary.raw(app.stremiolite.Rankings.ID)).filter { it.score >= 6.0 }.forEach { add(it.id, it.name, ((it.score - 5) / 1.5).coerceAtMost(3.4)) }
        TiersModel.all().filter { it.tier in Tiers.PICK }.forEach { add(it.id, it.name, 1.0) }
        runCatching { LikesModel.all() }.getOrDefault(emptyList()).filter { it.verdict == app.stremiolite.Likes.UP }.forEach { add(it.id, it.name, 2.0) }
        runCatching { app.stremiolite.Basket.parse(AccountLibrary.raw(app.stremiolite.Basket.ID)) }.getOrDefault(emptyList()).forEach { add(it.id, it.name, 1.0) }
        runCatching { app.stremiolite.Following.onPurpose(WaitingModel.record()) }.getOrDefault(emptyMap()).forEach { (id, name) -> add(id, name, 3.0) }
        runCatching { app.stremiolite.Signals.all() }.getOrDefault(emptyList()).forEach { s ->
            val x = app.stremiolite.Signals.weight(s); if (x >= 0.6) add(s.id, s.name, (x * 1.5).coerceAtMost(1.5))
        }
        val f = app.stremiolite.Interests.find(w.values.toList(), { Flavour.known(it) }, { app.stremiolite.Interests.people(it) })
        cached = System.currentTimeMillis() to f
        return f
    }
}

object BespokeModel {
    var lists by androidx.compose.runtime.mutableStateOf<Map<String, List<Bespoke.Item>>?>(null)
    @Volatile private var builtAt = 0L
    @Volatile private var building = false

    /** Works the lists out again in the background when there are none or they're over ten minutes old. */
    fun ensure() {
        if (BlueLine.on) return
        if (building || (lists != null && System.currentTimeMillis() - builtAt < 600_000)) return
        building = true
        ModernPlatform.async({ build() }) { building = false }
    }

    /** After Start over: nothing kept from before. */
    fun forget() { offered.clear(); builtAt = 0L; android.os.Handler(android.os.Looper.getMainLooper()).post { lists = null } }

    /** Works them out again now (after the welcome), whatever their age. */
    fun ensureNow() { builtAt = 0L; ensure() }

    /** Which list leads now: Something new on Big night evenings, else Your essentials. */
    fun order(): List<String> {
        val n = TiersModel.now()
        val lead = Tiers.order(n.part, TiersModel.occasion, Routine.lead(n.part)).first()
        // Your Top 10 always leads (new is what browsing is mostly for); Something for you on Big night, else your essentials, next.
        return if (lead == Tiers.MAIN) listOf(Bespoke.NEW, Bespoke.FOR_YOU, Bespoke.ESSENTIALS) else listOf(Bespoke.NEW, Bespoke.ESSENTIALS, Bespoke.FOR_YOU)
    }

    /** Your essentials that suit now (the time of day, who's watching; no films on mornings if you said so), best first. */
    fun essentialsNow(): List<Bespoke.Item> {
        val n = TiersModel.now()
        val occ = TiersModel.occasion
        val order = Tiers.order(n.part, occ, Routine.lead(n.part))
        val skipFilms = n.part == Tiers.MORNING && occ == null && Routine.noMorningFilms
        return lists?.get(Bespoke.ESSENTIALS).orEmpty().filter { !(skipFilms && it.type == "movie") }
            .sortedBy { e -> TiersModel.of(e.id)?.let { t -> if (Tiers.suits(t, n.part, n.weekend, occ)) order.indexOf(t.tier) else 9 } ?: 5 }
    }
    /** The chance each title was last offered with, so a survey of it can check the chance. */
    private val offered = java.util.concurrent.ConcurrentHashMap<String, Int>()

    private fun bias() = Bespoke.bias(AccountLibrary.raw(Bespoke.ID))

    /** Blocking. */
    fun build(): Map<String, List<Bespoke.Item>> {
        val you = TasteModel.profile()
        val bias = bias()
        val taste = Taste.parse(AccountLibrary.raw(Taste.ID)).filter { it.id != Taste.YOU }
        val likes = runCatching { LikesModel.all() }.getOrDefault(emptyList())
        val down = (taste.filter { it.verdict == Taste.DOWN }.map { it.id } + likes.filter { it.verdict == app.stremiolite.Likes.DOWN }.map { it.id }).toHashSet()
        val tiers = TiersModel.all()
        val used = HashSet<String>()
        fun fit(id: String, extra: List<String> = emptyList()) = TasteScore.match(you, Flavour.known(id).orEmpty() + extra)

        // Your essentials: tiered (not Tasters) and liked titles, each with what's known about it directly.
        class Known(val id: String, val type: String, val name: String, var prior: Double = 0.0, var direct: Int = 0, var because: String? = null)
        val known = LinkedHashMap<String, Known>()
        fun know(id: String, type: String, name: String) = known.getOrPut(id) { Known(id, type, name) }
        tiers.filter { it.tier != Tiers.TASTER && it.id !in down && TiersModel.playable(it) }.forEach { e ->
            know(e.id, e.type, e.name).apply { prior += when (e.tier) { Tiers.STAPLE -> 2.0; Tiers.SPECIALITY -> 1.5; else -> 1.0 }; direct += 2; because = "you keep it in " + Tiers.name(e.tier) }
        }
        taste.filter { it.verdict == Taste.UP && it.id !in down }.forEach { e -> know(e.id, e.type, e.name).apply { prior += 3.0; direct += 3; if (because == null) because = if ("fav:welcome" in e.answers) "one of your favourites" else "you liked it" } }
        likes.filter { it.verdict == app.stremiolite.Likes.UP && it.id !in down }.forEach { e -> know(e.id, e.type, e.name).apply { prior += 2.0; direct += 2; if (because == null) because = "you liked it" } }
        // What you did: watched again, or several episodes a day, makes it an essential too.
        runCatching { app.stremiolite.Signals.all() }.getOrDefault(emptyList()).forEach { s ->
            val w = app.stremiolite.Signals.weight(s)
            if (w >= 1.0 && s.id !in down) know(s.id, s.type, s.name).apply { prior += w; direct += 1; if (because == null) because = if (s.rewatch > 0) "you watched it again" else "you binged it" }
        }
        val essentials = known.values.map { k ->
            val m = fit(k.id)
            Bespoke.Item(k.id, k.type, k.name, "", Bespoke.ESSENTIALS, Bespoke.chance(m.score, k.prior, m.backing + k.direct, bias),
                Bespoke.sure(m.backing + k.direct), m.why, k.because)
        }.sortedByDescending { it.chance }.take(15)
        used += known.keys

        // Something for you: like your essentials (TMDB), scored for your taste; like several of them counts for more.
        val seeds = if (Extras.on) essentials.take(8).map { ListSuggest.Seed(it.id, it.type, it.name) } else emptyList()
        val forYou = runCatching { ListSuggest.find(seeds, used + tiers.map { it.id } + down, 30) }.getOrDefault(emptyList()).map { p ->
            val m = fit(p.id)
            val prior = 0.5 + 0.6 * (p.matches - 1)
            Bespoke.Item(p.id, p.type, p.name, p.year, Bespoke.FOR_YOU, Bespoke.chance(m.score, prior, m.backing + p.matches, bias),
                Bespoke.sure(m.backing + p.matches), m.why ?: p.like, p.like.ifEmpty { null })
        }.filter { it.id !in used }.sortedByDescending { it.chance }.take(15)
        used += forYou.map { it.id }

        // Your Top 10: what's new and coming where you are, ranked by your chance (how popular it is breaks ties
        // while it's still learning); at most three not out yet; with how each moved since last week.
        val key = Shared.text("tmdbKey")
        val region = java.util.Locale.getDefault().country.ifBlank { "GB" }
        val fresh = if (key.isBlank()) emptyList() else runCatching { app.stremiolite.ForYou.fresh(key, region) }.getOrDefault(emptyList())
        FlavourModel.want(fresh.map { Flavour.Title(it.pick.id, it.pick.name, it.pick.year, it.pick.type) })
        // Your interests (subjects, people) get a new title noticed; your taste decides how much it suits you.
        val interests = InterestsModel.found()
        val hits = HashMap<String, app.stremiolite.Interests.Hit>()
        // Ranked by the Taste lab (one scoring everywhere): its likely score for you, its chance when it's sure,
        // how popular it is breaking ties; a title it's sure you won't love (under 30%) is left out.
        val guesses = HashMap<String, app.stremiolite.Predict.Guess?>()
        val ranked = fresh.filter { it.pick.id.startsWith("tt") && it.pick.id !in down && !(it.pick.type == "movie" && Library.info(it.pick.id)?.filmWatched == true) }
            .mapNotNull { f ->
                val g = runCatching { Predicted.of(f.pick.id, f.genres.map { it.lowercase() }, f.pick.year, lang = f.lang) }.getOrNull()
                if (g != null && g.sure && g.percent < 30) return@mapNotNull null
                // The kind gate: a kind you don't watch never makes your Top 10.
                if (g?.capped == true) return@mapNotNull null
                guesses[f.pick.id] = g
                val m = fit(f.pick.id, f.genres)
                val value = (g?.score ?: 6.5) + (if (g != null && g.sure) g.percent / 100.0 else 0.0) + 0.15 * kotlin.math.ln(1.0 + f.popularity)
                Triple(f, m, value)
            }.sortedByDescending { it.third }
        val top = ArrayList<Triple<app.stremiolite.ForYou.Fresh, TasteScore.Match, Double>>()
        var comingCount = 0
        // Your taste map as a filter: a title Gemini has shaped has to fit your map better than average. Not
        // shaped yet: only if there aren't ten that are (they're shaped once a day, with Taste map picks).
        val mapOn = runCatching { TasteSummary.fitter() }.getOrNull() != null
        val later = ArrayList<Triple<app.stremiolite.ForYou.Fresh, TasteScore.Match, Double>>()
        for (t in ranked) {
            if (top.size >= 10) break
            val fit = if (mapOn) MapFit.fit(t.first.pick.id) else null
            if (mapOn && fit != null && fit < 0.5f) continue
            if (mapOn && fit == null) { later += t; continue }
            if (t.first.coming) { if (comingCount >= 3) continue; comingCount++ }
            top += t
        }
        for (t in later) {
            if (top.size >= 10) break
            if (t.first.coming) { if (comingCount >= 3) continue; comingCount++ }
            top += t
        }
        top.sortByDescending { it.third }
        val moved = Top10Moves.moves(top.map { it.first.pick.id })
        val new = top.mapIndexed { i, (f, m, _) ->
            val g = guesses[f.pick.id]
            Bespoke.Item(f.pick.id, f.pick.type, f.pick.name, f.pick.year, Bespoke.NEW, g?.percent ?: 50,
                g?.sure == true, g?.why?.ifEmpty { null } ?: f.note, f.note, rank = i + 1, moved = moved[f.pick.id].orEmpty(),
                note = f.note)
        }

        val out = linkedMapOf(Bespoke.ESSENTIALS to essentials, Bespoke.FOR_YOU to forYou, Bespoke.NEW to new)
        // Described in the background (Gemini, or TMDB keywords), so their chances sharpen.
        FlavourModel.want((essentials + forYou).map { Flavour.Title(it.id, it.name, it.year, it.type) })
        out.values.flatten().forEach { offered[it.id] = it.chance }
        app.stremiolite.DebugLog.add("Bespoke: ${essentials.size} essentials, ${forYou.size} for you, ${new.size} new (bias " +
            String.format(java.util.Locale.UK, "%.2f", bias) + ")")
        builtAt = System.currentTimeMillis()
        android.os.Handler(android.os.Looper.getMainLooper()).post { lists = out }
        return out
    }

    /** After a survey: if Bespoke offered [id], how it turned out, kept so its chances check themselves. */
    fun surveyed(id: String, type: String, name: String, verdict: String) {
        val said = offered[id] ?: return
        val key = Account.authKey ?: return
        AccountLibrary.put(key, Bespoke.noted(AccountLibrary.raw(Bespoke.ID), id, type, name, said, verdict))
        app.stremiolite.DebugLog.add("Bespoke: $name was offered at $said%, you said $verdict")
    }
}

/** Stremonino Bespoke (for now from You › Your tastes): the three lists, to see how it's reading you. */
object BespokePage : Page()

@Composable
fun BespokeScreen(tv: Boolean, onOpen: (app.stremiolite.Meta) -> Unit) {
    var lists by remember { mutableStateOf(BespokeModel.lists) }
    LaunchedEffect(Unit) { ModernPlatform.async({ BespokeModel.build() }) { r -> r.getOrNull()?.let { lists = it } } }
    val shown = BespokeModel.lists
    if (shown != null && shown !== lists) lists = shown
    val how = remember { Bespoke.accuracy(AccountLibrary.raw(Bespoke.ID)) }
    LazyColumn(
        Modifier.fillMaxSize().then(if (tv) Modifier else Modifier.statusBarsPadding()),
        contentPadding = PaddingValues(horizontal = Space.side(tv), vertical = Space.top(tv)),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item {
            // Parked: only Your Top 10 (its See all), unless the extras are on.
            if (Extras.on) ScreenTop("Stremonino Bespoke", tv, back = { Pages.back() },
                line = "Tell us what you like and why, and these lists get to know you." + (how?.let { " So far it's been $it." } ?: ""))
            else ScreenTop("Your Top 10", tv, back = { Pages.back() }, line = "New and coming, ranked for you each week. The % is your Taste lab's chance you'll love it, where it's sure.")
        }
        val l = lists
        if (l == null) item { Text("Working it out…", fontFamily = Body, fontSize = T.label, color = Ink.dim) }
        else (if (Extras.on) listOf(Bespoke.ESSENTIALS, Bespoke.FOR_YOU, Bespoke.NEW) else listOf(Bespoke.NEW)).forEach { k ->
            val items = l[k].orEmpty()
            item(key = k) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(Bespoke.name(k), fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.title, color = Ink.text)
                    Text(Bespoke.line(k), fontFamily = Body, fontSize = T.small, color = Ink.dim)
                    if (items.isEmpty()) Text(if (k == Bespoke.ESSENTIALS) "Nothing yet: survey a few titles, or give them a tier." else "Nothing that suits yet.",
                        fontFamily = Body, fontSize = T.label, color = Ink.dim)
                    else LazyRow(horizontalArrangement = Arrangement.spacedBy(if (tv) 14.dp else 10.dp)) {
                        items(items, key = { it.id }) { s ->
                            val m = app.stremiolite.Meta(s.id, s.type, s.name, s.year, "", "", emptyList(), "", poster = Library.poster(s.id))
                            Poster(m, tv, caption = Predicted.caption(s)) { onOpen(m) }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Which playlist a title sounds like for you: where it is already; else the playlist whose titles
 * share most of its flavour ("like Frasier"); else a guess from what it is (core Tiers.suggest).
 */
object PlaylistGuess {
    fun guess(id: String, type: String, f: app.stremiolite.Full?): Pair<String, String> {
        TiersModel.of(id)?.takeIf { it.tier in Tiers.PICK }?.let { return it.tier to "" }
        val tags = Flavour.known(id)
        if (tags != null) {
            var best: Triple<String, String, Int>? = null
            TiersModel.all().filter { it.tier in Tiers.PICK && it.id != id }.forEach { e ->
                val o = Flavour.overlap(Flavour.known(e.id), tags)
                if (o >= 2 && (best == null || o > best!!.third)) best = Triple(e.tier, e.name, o)
            }
            best?.let { return it.first to "like ${it.second}" }
        }
        val thisYear = java.util.Calendar.getInstance().get(java.util.Calendar.YEAR)
        return Tiers.suggest(f?.type ?: type, f?.genres.orEmpty(), f?.runtime?.let { app.stremiolite.Best.minutes(it) },
            f?.year.orEmpty(), f?.rating.orEmpty(), thisYear)
    }
}

/** A title's chance for you in one line ("81% for you · dry humour"); null until there's a taste to go on. */
object TitleChance {
    class C(val chance: Int, val text: String)

    fun line(id: String, genres: List<String>, year: String = "", rating: String = ""): String? {
        // Ranked: your own score and its place, in place of a guess.
        val ranks = app.stremiolite.Rankings.parse(AccountLibrary.raw(app.stremiolite.Rankings.ID))
        ranks.firstOrNull { it.id == id }?.let { r ->
            val same = ranks.filter { it.type == r.type }
            return "Your score ${r.shown} · #${same.indexOfFirst { it.id == id } + 1} of your " + (if (r.type == "movie") "films" else "shows")
        }
        return Predicted.of(id, genres.map { it.lowercase() }, year, rating)?.let { g -> if (g.capped) "Not your usual kind" else g.takeIf { it.sure && it.percent >= 60 }?.let { Predicted.words(it) } }
    }

    /** Your answer to a chance (in Playlist): about right, more my thing, less my thing. */
    fun answer(id: String, type: String, name: String, said: Int, how: String) {
        val key = Account.authKey ?: return
        val verdict = when (how) { "more" -> Taste.UP; "less" -> Taste.DOWN; else -> if (said >= 60) Taste.UP else if (said < 40) Taste.DOWN else Taste.MID }
        if (how != "right") AccountLibrary.put(key, Taste.with(AccountLibrary.raw(Taste.ID), id, type, name, verdict, listOf("felt:$how")))
        AccountLibrary.put(key, Bespoke.noted(AccountLibrary.raw(Bespoke.ID), id, type, name, said, verdict))
        app.stremiolite.DebugLog.add("Bespoke: $name at $said%: you said $how")
    }

    fun of(id: String, genres: List<String>): C? {
        val you = TasteModel.profile()
        if (you.empty) return null
        val m = TasteScore.match(you, Flavour.known(id).orEmpty() + genres.map { it.lowercase() })
        var prior = 0.0; var direct = 0
        TiersModel.of(id)?.let { if (it.tier in Tiers.PICK) { prior += 1.5; direct += 2 } }
        when (LikesModel.of(id)) { app.stremiolite.Likes.UP -> { prior += 3.0; direct += 3 }; app.stremiolite.Likes.DOWN -> return C(5, "not for you") }
        val n = m.backing + direct
        val c = Bespoke.chance(m.score, prior, n, Bespoke.bias(AccountLibrary.raw(Bespoke.ID)))
        if (m.against != null && c < 50 && Bespoke.sure(n)) return C(c, "$c% for you")
        return C(c, if (Bespoke.sure(n)) "$c% for you" else "")
    }
}


/**
 * Your Top 10's week-on-week moves: this week's order kept, and last week's when a new week starts,
 * so each place can say ▲3, ▼2, new or =.
 */
object Top10Moves {
    private fun week() = System.currentTimeMillis() / (7 * 86_400_000L)

    fun moves(ids: List<String>): Map<String, String> {
        val wk = week().toString()
        if (Shared.text("top10.week") != wk) {
            Shared.putText("top10.prev", Shared.text("top10.now"))
            Shared.putText("top10.week", wk)
        }
        Shared.putText("top10.now", ids.joinToString(","))
        val prev = Shared.text("top10.prev").split(',').filter { it.isNotEmpty() }
        if (prev.isEmpty()) return emptyMap()
        return ids.mapIndexed { i, id ->
            val was = prev.indexOf(id)
            id to when { was < 0 -> "new"; was > i -> "▲" + (was - i); was < i -> "▼" + (i - was); else -> "=" }
        }.toMap()
    }
}

/**
 * Start over: forgets what it has learnt of you: survey answers and kept-it verdicts, likes, chances and
 * how right they were (on the account, so every device), and on this device what you did (signals,
 * this-or-that), the welcome, the questions already asked, Your Top 10's history. [keepLists] keeps your
 * playlists and Basket; otherwise they go too. Titles' descriptions and the Genie's titles stay (they're
 * about the titles, not you).
 */
object StartOver {
    fun run(keepLists: Boolean) {
        val key = Account.authKey
        val ids = listOf(Taste.ID, Bespoke.ID, app.stremiolite.Likes.ID) + if (keepLists) emptyList() else listOf(Tiers.ID, app.stremiolite.Basket.ID)
        if (key != null) ids.forEach { id -> AccountLibrary.put(key, app.stremiolite.NextWatch.record(AccountLibrary.raw(id), emptyList(), id)) }
        runCatching {
            val p = app.stremiolite.Platform.storage
            val gone = LinkedHashMap<String, String?>()
            p.keys("signals").forEach { gone[it] = null }
            if (gone.isNotEmpty()) p.edit("signals", gone)
        }
        Shared.forget("welcome.", "top10.", "ask.", "survey.")
        BespokeModel.forget()
        app.stremiolite.DebugLog.add("Start over (" + (if (keepLists) "kept playlists and Basket" else "everything") + ")")
    }
}

/**
 * The extras (the Genie, the small questions, this-or-that, Help me choose, the Essentials and
 * Something for you rows): off unless switched on in Your tastes, while threads and Your Top 10 are
 * got right.
 */
object Extras {
    // Parked: the old Bespoke lists (and their extras) use the old taste logic; the Taste lab has taken over.
    val on: Boolean get() = false
}

/**
 * What you've shown, in three strengths (a playlist or your Basket says what you plan, never a verdict):
 *  - loved: a verdict of Loved it, followed for more, finished (a film, or three episodes or a binge day), liked
 *  - into: in your Basket, in a playlist, played a little, "It was fine"
 *  - not: "Not for me" (the title and how it felt; not its world)
 * Most recent first.
 */
object Evidence {
    const val LOVED = "loved"; const val INTO = "into"; const val NOT = "not"
    class Title(val id: String, val type: String, val name: String, val level: String)

    @Volatile private var cached: Pair<Long, List<Title>>? = null

    /** Worked out again at most every few seconds (screens ask often while they're drawn). */
    fun all(): List<Title> {
        cached?.let { if (System.currentTimeMillis() - it.first < 4_000) return it.second }
        return work().also { cached = System.currentTimeMillis() to it }
    }

    private fun work(): List<Title> {
        val taste = Taste.parse(AccountLibrary.raw(Taste.ID)).filter { it.id != Taste.YOU }.asReversed()
        val likes = runCatching { LikesModel.all() }.getOrDefault(emptyList()).asReversed()
        val not = (taste.filter { it.verdict == Taste.DOWN }.map { it.id } + likes.filter { it.verdict == app.stremiolite.Likes.DOWN }.map { it.id }).toHashSet()
        // Your rankings come first and decide: 8 and up loved, 6 to 7.5 into, under 6 not (best first).
        val ranks = app.stremiolite.Rankings.parse(AccountLibrary.raw(app.stremiolite.Rankings.ID))
        val ranked = ranks.mapTo(HashSet()) { it.id }
        not.removeAll(ranked); ranks.filter { it.score < 6.0 }.forEach { not += it.id }
        val out = LinkedHashMap<String, Title>()
        ranks.forEach { r -> if (r.id.startsWith("tt")) out[r.id] = Title(r.id, r.type, r.name, app.stremiolite.Rankings.level(r.score)) }
        fun add(id: String, type: String, name: String, level: String) {
            if (!id.startsWith("tt") || id in ranked) return
            if (level != NOT && id in not) return
            val had = out[id]
            if (had == null || (had.level == INTO && level == LOVED)) out[id] = Title(id, type, name, level)
        }
        taste.filter { it.verdict == Taste.DOWN }.forEach { add(it.id, it.type, it.name, NOT) }
        likes.filter { it.verdict == app.stremiolite.Likes.DOWN }.forEach { add(it.id, it.type, it.name, NOT) }
        taste.filter { it.verdict == Taste.UP }.forEach { add(it.id, it.type, it.name, LOVED) }
        runCatching { app.stremiolite.Following.onPurpose(WaitingModel.record()) }.getOrDefault(emptyMap()).forEach { (id, name) -> add(id, "series", name, LOVED) }
        val sig = runCatching { app.stremiolite.Signals.all() }.getOrDefault(emptyList()).sortedByDescending { it.lastPlay }
        sig.filter { (it.type == "movie" && it.finished > 0) || it.finished >= 3 || it.binge >= 3 }.forEach { add(it.id, it.type, it.name, LOVED) }
        likes.filter { it.verdict == app.stremiolite.Likes.UP }.forEach { add(it.id, it.type, it.name, LOVED) }
        taste.filter { it.verdict == Taste.MID }.forEach { add(it.id, it.type, it.name, INTO) }
        runCatching { app.stremiolite.Basket.parse(AccountLibrary.raw(app.stremiolite.Basket.ID)) }.getOrDefault(emptyList()).asReversed().forEach { add(it.id, it.type, it.name, INTO) }
        TiersModel.all().filter { it.tier in Tiers.PICK }.asReversed().forEach { add(it.id, it.type, it.name, INTO) }
        sig.filter { it.plays > 0 }.forEach { add(it.id, it.type, it.name, INTO) }
        return out.values.toList()
    }
}

/**
 * Threads from what you've shown (core [Threads]): up to four titles you loved ("Because you loved"),
 * three you're into ("Since you're into") and the latest that wasn't for you ("Not … but", the same
 * world with a different feel). Found in the background one at a time; unseen titles only.
 */
object ThreadsModel {
    var version by androidx.compose.runtime.mutableIntStateOf(0)
        private set
    @Volatile private var busy = false
    private val tried = java.util.Collections.synchronizedSet(HashSet<String>())

    class Seed(val id: String, val type: String, val name: String, val level: String = Evidence.LOVED, val followed: Boolean = false) {
        val heading get() = if (followed) "You follow $name" else when (level) { Evidence.LOVED -> RankModel.of(id)?.let { "You scored $name ${it.shown}" } ?: "Like $name"; Evidence.INTO -> "Since you're into $name"; else -> "Not $name, but…" }
        val label get() = if (followed) "YOU FOLLOW " + name.uppercase() else if (level == Evidence.LOVED) (RankModel.of(id)?.let { "YOU SCORED IT ${it.shown} · " } ?: "LIKE ") + name.uppercase() else when (level) { Evidence.LOVED -> "BECAUSE YOU LOVED"; Evidence.INTO -> "SINCE YOU'RE INTO"; else -> "NOT THIS ONE, BUT" } + " " + name.uppercase()
        val line get() = if (followed) "Titles connected to it" else if (level == Evidence.LOVED) "Titles connected to it" else when (level) { Evidence.LOVED -> "Connected by what you loved about it"; Evidence.INTO -> "If it's your kind of thing, so might these be"; else -> "The same world, a different feel" }
    }

    /** What's searched from: titles you've given 8 or more (highest first), and shows you follow; six at most. */
    fun seeds(): List<Seed> {
        val out = LinkedHashMap<String, Seed>()
        RankModel.all().filter { it.score >= 8.0 && it.id.startsWith("tt") }.forEach { out.getOrPut(it.id) { Seed(it.id, it.type, it.name, Evidence.LOVED) } }
        runCatching { app.stremiolite.Following.onPurpose(WaitingModel.record()) }.getOrDefault(emptyMap())
            .forEach { (id, name) -> if (id.startsWith("tt") && RankModel.of(id)?.let { it.score < 8.0 } != true) out.getOrPut(id) { Seed(id, "series", name, Evidence.LOVED, followed = true) } }
        return out.values.take(6)
    }

    private fun seen(id: String): Boolean = Library.info(id)?.let { it.filmWatched || it.lastWatched > 0 } == true

    private fun knownFor(s: Seed) = if (s.level == Evidence.NOT) app.stremiolite.Threads.knownNot(s.id) else app.stremiolite.Threads.known(s.id)

    /** A seed's threads (unseen only), or null while they're being found. */
    fun of(s: Seed): List<app.stremiolite.Threads.Link>? = knownFor(s)?.filter { !seen(it.id) }?.let { links ->
        // Only what shares something real with it: the same kind, or a genre in common (drama alone doesn't count).
        // Facts not known yet: kept for now, looked up in the background.
        val seed = app.stremiolite.Facts.known(s.id)
        FactsModel.want(listOf(s.id to s.type) + links.map { it.id to it.type })
        if (seed == null) links else {
            val kind = app.stremiolite.Kinds.of(s.id)
            val gs = seed.genres.filter { it != "drama" }.toSet()
            links.filter { l ->
                val f = app.stremiolite.Facts.known(l.id) ?: return@filter true
                app.stremiolite.Kinds.of(l.id) == kind || f.genres.any { it in gs }
            }
        }
    }

    /** The thread from something you've shown to [id] ("Like The Gentlemen: …"), if there is one. */
    fun to(id: String): String? = app.stremiolite.Threads.threadTo(id, seeds().filter { it.level != Evidence.NOT }.map { it.id to it.name })

    /**
     * What Gemini is told about you with each question: what runs through what you love (your profile),
     * your top and bottom scores, and what not to suggest (ranked, watched, already in another row).
     */
    private fun about(except: String): String {
        val ranks = RankModel.all()
        val seen = (ranks.map { it.name } +
            AccountLibrary.infos().filter { it.lastWatched > 0 || it.filmWatched }.sortedByDescending { it.lastWatched }.take(40).map { it.name })
            .filter { it != except }.distinct().take(80)
        return buildString {
            if (seen.isNotEmpty()) append("Don't suggest any of these (already seen): ${seen.joinToString("; ")}.")
        }
    }

    /** Finds the threads not found yet, one title at a time. */
    fun ensure() {
        if (BlueLine.on) return
        if (busy) return
        val gemini = Shared.text("geminiKey"); val tmdb = Shared.text("tmdbKey")
        if (tmdb.isBlank()) return
        val todo = seeds().firstOrNull { knownFor(it) == null && (it.level + it.id) !in tried } ?: return
        busy = true; tried += todo.level + todo.id
        val about = about(todo.id)
        val year = RankModel.of(todo.id)?.year.orEmpty()
        ModernPlatform.async({ app.stremiolite.Threads.find(gemini, tmdb, todo.id, todo.type, todo.name, year, not = todo.level == Evidence.NOT, about = about) }) { r ->
            busy = false
            r.getOrNull()?.let { links -> FlavourModel.want(links.map { Flavour.Title(it.id, it.name, it.year, it.type) }) }
            version++
            ensure()
        }
    }
}

/** See more: every thread row, with each title's thread under it. */
object ThreadsPage : Page()

@Composable
fun ThreadsScreen(tv: Boolean, onOpen: (app.stremiolite.Meta) -> Unit) {
    @Suppress("UNUSED_VARIABLE") val v = ThreadsModel.version
    LaunchedEffect(Unit) { ThreadsModel.ensure() }
    val seeds = remember(v) { ThreadsModel.seeds() }
    LazyColumn(
        Modifier.fillMaxSize().then(if (tv) Modifier else Modifier.statusBarsPadding()),
        contentPadding = PaddingValues(horizontal = Space.side(tv), vertical = Space.top(tv)),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        item { ScreenTop("Connected to what you watch", tv, back = { Pages.back() }, line = "Found from what you've loved, what you're into, and what wasn't quite for you.") }
        if (seeds.isEmpty()) item { Text("Nothing to go on yet: watch, follow or save a few things and they'll appear here.", fontFamily = Body, fontSize = T.label, color = Ink.dim) }
        seeds.forEach { s ->
            item(key = s.level + s.id) {
                val links = ThreadsModel.of(s)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(s.heading, fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.title, color = Ink.text)
                    Text(s.line, fontFamily = Body, fontSize = T.small, color = Ink.dim)
                    if (links == null) Text("Finding them…", fontFamily = Body, fontSize = T.label, color = Ink.dim)
                    else if (links.isEmpty()) Text("Nothing new connected to it.", fontFamily = Body, fontSize = T.label, color = Ink.dim)
                    else LazyRow(horizontalArrangement = Arrangement.spacedBy(if (tv) 14.dp else 10.dp)) {
                        items(links, key = { it.id }) { k ->
                            val m = app.stremiolite.Meta(k.id, k.type, k.name, k.year, "", "", emptyList(), "", poster = Library.poster(k.id))
                            Poster(m, tv, caption = Predicted.mark(k.id, k.year) ?: "") { onOpen(m) }
                        }
                    }
                }
            }
        }
    }
}

