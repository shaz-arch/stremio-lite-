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

@Composable
fun WelcomeScreen(tv: Boolean, onOpen: (Meta) -> Unit) {
    remember { Welcome.seed(); 0 }
    var step by remember { mutableStateOf(-1) }   // -1 start, -2 the Genie, 0 favourites, 1..5 pairs, then my turn, done
    var picked by remember { mutableStateOf(listOf<Welcome.T>()) }
    fun meta(t: Welcome.T) = Meta(t.id, t.type, t.name, "", "", "", emptyList(), "", poster = Library.poster(t.id))
    val side = Space.side(tv)
    // The start: the Genie (it guesses a title you love), or pick favourites from a list.
    if (step == -1) {
        val f = remember { androidx.compose.ui.focus.FocusRequester() }
        androidx.compose.runtime.LaunchedEffect(Unit) { androidx.compose.runtime.withFrameNanos { }; runCatching { f.requestFocus() } }
        Column(Modifier.fillMaxSize().then(if (tv) Modifier else Modifier.statusBarsPadding()).padding(horizontal = side, vertical = Space.top(tv)),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            ScreenTop("Help us get to know you", tv, back = { Pages.back() },
                line = "Think of a film or show you love, and the Genie will try to guess it. Then it's its turn to learn: a few picks for you, yes or no.")
            Button("Play the Genie", Modifier.focusRequester(f), primary = true) { step = -2 }
            Button("Pick favourites from a list instead") { step = 0 }
            Button("Not now", kind = Kind.Quiet) { Shared.putFlag("welcome.done", true); Pages.back() }
        }
        return
    }
    if (step == -2) {
        GenieScreen(tv, onOpen) { Shared.putFlag("welcome.done", true); Pages.back() }
        return
    }
    if (step == 0) {
        LazyVerticalGrid(GridCells.Adaptive(if (tv) 130.dp else 104.dp),
            Modifier.fillMaxSize().then(if (tv) Modifier else Modifier.statusBarsPadding()),
            contentPadding = PaddingValues(horizontal = side, vertical = Space.top(tv)),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    ScreenTop("Help us get to know you", tv, back = { Pages.back() },
                        line = "Pick three you love (about a minute). Then a few quick this-or-thats, and your lists start making themselves.")
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(if (picked.size < 3) "Pick ${3 - picked.size} more" else "Next", primary = picked.size >= 3) { if (picked.isNotEmpty()) step = 1 }
                        Button("Not now", kind = Kind.Quiet) { Shared.putFlag("welcome.done", true); Pages.back() }
                    }
                }
            }
            items(Welcome.TITLES, key = { it.id }) { t ->
                val on = t in picked
                Poster(meta(t), tv, caption = if (on) "✓ picked" else "", mark = if (on) "✓" else "") {
                    picked = if (on) picked - t else if (picked.size < 3) picked + t else picked
                    if (picked.size >= 3 && !on) step = 1
                }
            }
        }
        return
    }
    Column(Modifier.fillMaxSize().then(if (tv) Modifier else Modifier.statusBarsPadding()).padding(horizontal = side, vertical = Space.top(tv)),
        verticalArrangement = Arrangement.spacedBy(16.dp)) {
        if (step <= Welcome.PAIRS.size) {
            val (a, b) = Welcome.PAIRS[step - 1]
            ScreenTop("This or that?", tv, back = { step-- }, line = "$step of ${Welcome.PAIRS.size} · whichever you'd rather put on")
            Row(horizontalArrangement = Arrangement.spacedBy(if (tv) 28.dp else 16.dp)) {
                listOf(a to b, b to a).forEach { (pick, other) ->
                    Poster(meta(pick), tv, caption = pick.tags.take(2).joinToString(" · ")) {
                        runCatching { app.stremiolite.Signals.chose(Triple(pick.id, pick.type, pick.name), Triple(other.id, other.type, other.name)) }
                        step++
                    }
                }
            }
            Button("Not sure, skip", kind = Kind.Quiet) { step++ }
        } else {
            remember { Welcome.finish(picked); 0 }
            ScreenTop("That's a start", tv, back = { Pages.back() },
                line = "Your Top 10, Something for you and Your essentials are being made now. They get sharper as you watch: keep what you love in a playlist, and answer the odd question when it suits you.")
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button("See Stremonino Bespoke", primary = true) { Pages.back(); Pages.open(BespokePage) }
                Button("Done", kind = Kind.Quiet) { Pages.back() }
            }
        }
    }
}
