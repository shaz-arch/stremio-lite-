package app.stremonino.modern

import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import app.stremiolite.AccountLibrary
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** "Next: S01E02 in 8 s", over whatever is showing, with Play now and Stop (Back stops too). */
@Composable
fun UpNextBar(tv: Boolean) {
    val w = Autoplay.next ?: return
    val focus = remember { FocusRequester() }
    // A window of its own (as Ready): it has the remote, and when it closes the remote goes back where it was.
    PopCard(top = false, takesRemote = true, onDismiss = { Autoplay.stop(); Playback.note("Autoplay stopped") }) {
        LaunchedEffect(w.videoId) { androidx.compose.runtime.withFrameNanos { }; runCatching { focus.requestFocus() } }
        Text("Up next", fontFamily = Mono, fontSize = T.meta, color = Ink.amber)
        Text(w.name + " · " + w.label, fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.title, color = Ink.text)
        if (Autoplay.left > 0) Text("Starting in ${Autoplay.left} s", fontFamily = Body, fontSize = T.body, color = Ink.dim)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(if (Autoplay.left > 0) "Play now" else "Play next episode", Modifier.focusRequester(focus), primary = true) { Autoplay.go() }
            Button(if (Autoplay.left > 0) "Stop" else "Not now") { Autoplay.stop(); Playback.note(if (Autoplay.left > 0) "Autoplay stopped" else "") }
        }
    }
}

/** What just finished, and what's next: kept until you choose (Play next, Back to the show, Done). */
object AfterWatch {
    var done by androidx.compose.runtime.mutableStateOf<Watch?>(null)
        private set
    var next by androidx.compose.runtime.mutableStateOf<Watch?>(null)
        private set
    fun show(w: Watch, n: Watch?) { done = w; next = n }
    fun clear() { done = null; next = null }
}

/**
 * After watching, in Up next's place and look (bottom, the same buttons in the same order every time):
 * Play the next episode first, then Back to the show (or the film), then Done. Back closes it.
 */
@Composable
fun AfterWatchBar(tv: Boolean) {
    val w = AfterWatch.done ?: return
    if (Autoplay.next != null || Survey.now != null) return
    val n = AfterWatch.next
    val focus = remember { FocusRequester() }
    PopCard(top = false, takesRemote = true, onDismiss = { AfterWatch.clear() }) {
        LaunchedEffect(w.videoId) { androidx.compose.runtime.withFrameNanos { }; runCatching { focus.requestFocus() } }
        Text("Watched ✓", fontFamily = Mono, fontSize = T.meta, color = Ink.amber)
        Text(w.name + (if (w.label.isNotBlank()) " · " + w.label else ""), fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.title, color = Ink.text)
        // The end of a season (nothing next, or the next is another season's): follow the next one, unless you do.
        fun season(v: String) = v.split(':').let { it.getOrNull(it.size - 2) }
        val seasonEnd = w.type == "series" && (n == null || season(n.videoId) != season(w.videoId))
        val rec = if (seasonEnd) AccountLibrary.raw(app.stremiolite.Following.ID)?.let { runCatching { org.json.JSONObject(it) }.getOrNull() } else null
        val followed = seasonEnd && app.stremiolite.Following.isFollowed(w.id, AccountLibrary.infos(), rec, Shared.flag("autoFollow")) &&
            app.stremiolite.Following.mode(rec, w.id).isNotEmpty()
        var said by remember(w.videoId) { mutableStateOf("") }
        val offerFollow = seasonEnd && !followed && said.isEmpty()
        if (said.isNotEmpty()) Text(said, fontFamily = Body, fontSize = T.meta, color = Ink.amber)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (n != null) Button("Play " + n.label, Modifier.focusRequester(focus), primary = true) { AfterWatch.clear(); Playback.playBest(n, 0) }
            if (offerFollow) Button("Follow the next season", if (n == null) Modifier.focusRequester(focus) else Modifier, primary = n == null) {
                AccountLibrary.put(Account.authKey, app.stremiolite.Following.follow(rec, w.id, w.name, app.stremiolite.Following.SEASONS))
                said = "Following: you'll hear when the next season starts"
            }
            Button(if (w.type == "series") "Back to the show" else "Back to the film", if (n == null && !offerFollow) Modifier.focusRequester(focus) else Modifier) {
                AfterWatch.clear()
                TabNav.title = app.stremiolite.Meta(w.id, w.type, w.name, "", "", "", emptyList(), "", poster = Library.poster(w.id))
            }
            Button("Done") { AfterWatch.clear() }
        }
    }
}

/**
 * A quick yes or no after you've acted on a title, in Up next's place and look: done with something in
 * Checkout (played, put on a list, followed)? Off Continue watching once you're waiting for a better version?
 */
object QuickAsk {
    class Ask(val title: String, val line: String, val yes: String, val no: String, val onNo: (() -> Unit)? = null, val budget: Boolean = false, val act: () -> Unit)
    var now by mutableStateOf<Ask?>(null)
        private set
    fun clear() { now = null }

    /**
     * You stopped early (a film before 40%, or the first two episodes of a show before half way): "Not
     * tonight, or not for you?" Not tonight: leaving it doesn't count against it. Not for me: it counts
     * as not your taste. Within the question budget (AskBudget).
     */
    fun dropped(id: String, type: String, name: String, videoId: String, pos: Long, dur: Long) {
        if (!Extras.on || now != null || dur <= 0 || pos < 120_000 || !AskBudget.may()) return
        val pct = pos * 100 / dur
        val early = if (type == "movie") pct < 40 else {
            val p = videoId.split(':')
            pct < 50 && p.getOrNull(1) == "1" && (p.getOrNull(2)?.toIntOrNull() ?: 9) <= 2
        }
        if (!early) return
        AskBudget.asked()
        app.stremiolite.DebugLog.add("Asked: not tonight or not for you? ($name, stopped at $pct%)")
        now = Ask("Not tonight, or not for you?", "You stopped $name early.", "Not tonight", "Not for me", budget = true, onNo = {
            AskBudget.answered()
            Account.authKey?.let { k -> app.stremiolite.AccountLibrary.put(k, app.stremiolite.Taste.with(app.stremiolite.AccountLibrary.raw(app.stremiolite.Taste.ID), id, type, name, app.stremiolite.Taste.DOWN, listOf("left:early"))) }
            Playback.note("$name: not for you, noted")
        }) {
            AskBudget.answered(); app.stremiolite.Signals.excuse(id, type, name); Playback.note("$name: another time")
        }
    }

    /** [id] still in Checkout after you've acted on it: asks whether it can go. */
    fun checkout(id: String, name: String) {
        if (!MyQueue.inBasket(id)) return
        now = Ask("Done with it?", "$name is still in Checkout.", "Take it out", "Keep it") { MyQueue.outOfBasket(id); Playback.note("$name: out of Checkout") }
    }

    /** Waiting for a better version of something you'd started: asks whether it leaves Continue watching. */
    fun continuing(id: String, name: String) {
        if (Library.continuing().none { it.id == id }) return
        now = Ask("Off Continue watching?", "You're waiting for a better version of $name.", "Take it off", "Keep it") { MyQueue.removeFromContinue(id); Playback.note("$name: off Continue watching") }
    }
}

@Composable
fun QuickAskBar(tv: Boolean) {
    val a = QuickAsk.now ?: return
    if (Autoplay.next != null || AfterWatch.done != null || Survey.now != null) return
    val focus = remember { FocusRequester() }
    PopCard(top = false, takesRemote = true, onDismiss = { if (a.budget) AskBudget.ignored(); QuickAsk.clear() }) {
        LaunchedEffect(a) { androidx.compose.runtime.withFrameNanos { }; runCatching { focus.requestFocus() } }
        Text(a.title, fontFamily = Mono, fontSize = T.meta, color = Ink.amber)
        Text(a.line, fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.title, color = Ink.text)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(a.yes, Modifier.focusRequester(focus), primary = true) { QuickAsk.clear(); a.act() }
            Button(a.no) { QuickAsk.clear(); a.onNo?.invoke() }
        }
    }
}
