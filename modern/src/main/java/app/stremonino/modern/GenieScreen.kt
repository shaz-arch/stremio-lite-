package app.stremonino.modern

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.stremiolite.AccountLibrary
import app.stremiolite.Genie
import app.stremiolite.Meta
import app.stremiolite.Taste

/**
 * The Genie, both ways round:
 *  - Guess my title: think of something you love; it asks until it guesses (core [Genie]). Right or not,
 *    the title counts as a favourite (it's what you thought of).
 *  - Then it flips: "my turn to learn": six titles it picks for you (Your Top 10 and Something for you),
 *    one at a time: Yes, put it in my Basket / Seen it, loved it / Not for me / Skip. Each widens what it
 *    knows of your interests, and a yes is a title you're committing to.
 * [then] runs when it's finished (the welcome goes on to its end; elsewhere, back).
 */
object GeniePage : Page()

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun GenieScreen(tv: Boolean, onOpen: (Meta) -> Unit, then: () -> Unit = { Pages.back() }) {
    val key = remember { Shared.text("tmdbKey") }
    var round by remember { mutableStateOf<Genie.Round?>(null) }
    var stage by remember { mutableStateOf(if (key.isBlank()) "nokey" else "loading") }   // loading, ask, guess, won, lost, flip, done
    var q by remember { mutableStateOf<Genie.Q?>(null) }
    var guess by remember { mutableIntStateOf(-1) }
    var ver by remember { mutableIntStateOf(0) }
    var found by remember { mutableStateOf<Genie.Cand?>(null) }
    val focus = remember(stage, ver) { FocusRequester() }
    LaunchedEffect(stage, ver) { androidx.compose.runtime.withFrameNanos { }; runCatching { focus.requestFocus() } }
    LaunchedEffect(Unit) {
        if (key.isBlank()) return@LaunchedEffect
        ModernPlatform.async({ Genie.pool(key) }) { r ->
            val p = r.getOrNull().orEmpty()
            if (p.isEmpty()) stage = "nokey" else { val rd = Genie.Round(p); round = rd; q = rd.next(); stage = "ask" }
        }
    }
    fun step() {
        val rd = round ?: return
        val g = rd.ready()
        if (g != null) { guess = g; stage = "guess"; ver++; return }
        if (rd.wantsPeople()) {
            val l = rd.leaders(8)
            ModernPlatform.async({ l.associateWith { Genie.cast(key, rd.all[it]) } }) { r -> r.getOrNull()?.let { rd.people.putAll(it) }; q = rd.next(); ver++ }
            return
        }
        q = rd.next(); ver++
        if (q == null) { stage = "lost"; ver++ }
    }
    fun keep(c: Genie.Cand, how: String) {
        found = c
        ModernPlatform.async({ app.stremiolite.ForYou.pickOf(key, c.tmdb, if (c.tv) "tv" else "movie", c.name, c.year.toString()) }) { r ->
            val p = r.getOrNull() ?: return@async
            Account.authKey?.let { k -> AccountLibrary.put(k, Taste.with(AccountLibrary.raw(Taste.ID), p.id, p.type, p.name, Taste.UP, listOf("fav:genie"))) }
            FlavourModel.want(listOf(app.stremiolite.Flavour.Title(p.id, p.name, p.year, p.type)))
            app.stremiolite.DebugLog.add("Genie: ${p.name} ($how, ${round?.asked?.size ?: 0} questions)")
            BespokeModel.ensureNow()
        }
    }
    val side = Space.side(tv)
    Column(Modifier.fillMaxSize().then(if (tv) Modifier else Modifier.statusBarsPadding()).verticalScroll(rememberScrollState())
        .padding(horizontal = side, vertical = Space.top(tv)), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        val rd = round
        when (stage) {
            "nokey" -> {
                ScreenTop("The Genie", tv, back = { then() }, line = "It needs a TMDB key (You › Settings) to know the titles it guesses from.")
                Button("Carry on", Modifier.focusRequester(focus), primary = true) { then() }
            }
            "loading" -> ScreenTop("The Genie", tv, back = { then() }, line = "Think of a film or show you love. Gathering the titles I guess from (the first time takes a few seconds)…")
            "ask" -> {
                val qq = q
                ScreenTop("Question ${(rd?.asked?.size ?: 0) + 1}", tv, back = { then() }, line = "Thinking of a film or show you love…")
                if (qq != null) {
                    Text(qq.text, fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.heading, color = Ink.text)
                    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        listOf(Genie.YES to "Yes", Genie.PROBABLY to "Probably", Genie.DUNNO to "Don't know", Genie.PROBABLY_NOT to "Probably not", Genie.NO to "No").forEachIndexed { i, (a, label) ->
                            Button(label, if (i == 0) Modifier.focusRequester(focus) else Modifier, primary = i == 0) { rd?.answer(qq, a); step() }
                        }
                    }
                }
            }
            "guess" -> {
                val c = rd?.all?.getOrNull(guess)
                ScreenTop("I think it's…", tv, back = { then() }, line = "After ${rd?.asked?.size ?: 0} questions")
                if (c != null) {
                    Text(c.name + if (c.year > 0) " (${c.year})" else "", fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.heading, color = Ink.amber)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button("Yes, that's it!", Modifier.focusRequester(focus), primary = true) { keep(c, "guessed"); stage = "won"; ver++ }
                        Button("No") {
                            rd.wrong(guess)
                            if (rd.guesses >= 4) { stage = "lost"; ver++ } else { stage = "ask"; step() }
                        }
                    }
                }
            }
            "won" -> {
                ScreenTop("Got it in ${rd?.asked?.size ?: 0}!", tv, back = { then() }, line = "${found?.name} goes down as one of your favourites. Now my turn to learn: a few I'd pick for you.")
                Button("Go on", Modifier.focusRequester(focus), primary = true) { stage = "flip"; ver++ }
            }
            "lost" -> {
                ScreenTop("You've beaten me", tv, back = { then() }, line = "Which was it? (It helps me next time.)")
                rd?.leaders(6)?.forEachIndexed { i, idx ->
                    val c = rd.all[idx]
                    Button(c.name + if (c.year > 0) " (${c.year})" else "", Modifier.fillMaxWidth().then(if (i == 0) Modifier.focusRequester(focus) else Modifier)) {
                        keep(c, "told"); stage = "flip"; ver++
                    }
                }
                Button("None of these", kind = Kind.Quiet) { stage = "flip"; ver++ }
            }
            "flip" -> FlipCards(tv, focus) { stage = "done"; ver++ }
            else -> {
                ScreenTop("Thanks, that helps", tv, back = { then() }, line = "Your Top 10 and Something for you are being worked out again with what I've learnt.")
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button("Play again", Modifier.focusRequester(focus), primary = true) {
                        round?.let { val n = Genie.Round(it.all); round = n; q = n.next(); stage = "ask"; ver++ }
                    }
                    Button("Done", kind = Kind.Quiet) { then() }
                }
            }
        }
    }
}

/** "My turn to learn": six picks for you, one at a time. */
@Composable
internal fun FlipCards(tv: Boolean, focus: FocusRequester, done: () -> Unit) {
    LaunchedEffect(Unit) { BespokeModel.ensure() }
    val l = BespokeModel.lists
    val picks = remember(l != null) {
        val top = l?.get(app.stremiolite.Bespoke.NEW).orEmpty()
        val forYou = l?.get(app.stremiolite.Bespoke.FOR_YOU).orEmpty()
        (top.take(4) + forYou.take(4)).distinctBy { it.id }.filter { !MyQueue.inBasket(it.id) }.take(6)
    }
    var i by remember { mutableIntStateOf(0) }
    val e = picks.getOrNull(i)
    if (l == null) { ScreenTop("My turn to learn", tv, line = "Picking a few for you…"); return }
    if (e == null) { LaunchedEffect(Unit) { done() }; return }
    LaunchedEffect(i) { androidx.compose.runtime.withFrameNanos { }; runCatching { focus.requestFocus() } }
    ScreenTop("Would you watch this?", tv, line = "${i + 1} of ${picks.size} · my turn to learn")
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Poster(Meta(e.id, e.type, e.name, e.year, "", "", emptyList(), "", poster = Library.poster(e.id)), tv, caption = e.caption()) {}
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(e.name, fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.title, color = Ink.text)
            e.because?.let { Text("Because: $it", fontFamily = Body, fontSize = T.meta, color = Ink.dim) }
            fun next(how: String) { app.stremiolite.DebugLog.add("Genie, my turn: ${e.name}: $how"); i++ }
            Button("Yes, put it in my Basket", Modifier.focusRequester(focus), primary = true) {
                MyQueue.toggleBasket(e.id, e.type, e.name, e.year); next("in Basket")
            }
            Button("Seen it, loved it") {
                Account.authKey?.let { k -> AccountLibrary.put(k, Taste.with(AccountLibrary.raw(Taste.ID), e.id, e.type, e.name, Taste.UP, listOf("fav:genie-seen"))) }
                next("seen, loved")
            }
            Button("Not for me") {
                Account.authKey?.let { k -> AccountLibrary.put(k, Taste.with(AccountLibrary.raw(Taste.ID), e.id, e.type, e.name, Taste.DOWN, listOf("not:genie"))) }
                next("not for me")
            }
            Button("Skip", kind = Kind.Quiet) { next("skipped") }
        }
    }
}
