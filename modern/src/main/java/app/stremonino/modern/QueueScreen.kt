package app.stremonino.modern

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.stremiolite.AccountLibrary
import app.stremiolite.Basket
import app.stremiolite.Http
import app.stremiolite.Meta
import app.stremiolite.NextWatch
import app.stremiolite.Queue
import app.stremiolite.WaitingList
import coil.compose.AsyncImage
import org.json.JSONObject

/**
 * Your queue's lists on the account (the same ones Classic shows), and the changes to them.
 * The rules for what's in each list are the shared core's [Queue].
 */
object MyQueue {
    fun lists(): Queue.Lists = Queue.read({ AccountLibrary.raw(it) }, AccountLibrary.infos())

    private fun put(o: JSONObject) = AccountLibrary.put(Account.authKey, o)

    fun inBasket(id: String) = Basket.parse(AccountLibrary.raw(Basket.ID)).any { it.id == id }
    fun inNext(id: String) = NextWatch.parse(AccountLibrary.raw(NextWatch.ID)).any { it.id == id }
    fun waitingFor(id: String) = WaitingList.parse(AccountLibrary.raw(WaitingList.ID)).firstOrNull { it.id == id }

    fun toggleBasket(id: String, type: String, name: String, year: String) = put(
        if (inBasket(id)) Queue.withoutBasket(AccountLibrary.raw(Basket.ID), id)
        else Queue.withBasket(AccountLibrary.raw(Basket.ID), NextWatch.Entry(id, type, name, year)),
    )

    fun toggleNext(id: String, type: String, name: String, year: String, show: String = "") = put(
        if (inNext(id)) Queue.withoutNext(AccountLibrary.raw(NextWatch.ID), id)
        else Queue.withNext(AccountLibrary.raw(NextWatch.ID), NextWatch.Entry(id, type, name, year, show)),
    )

    fun removeWaiting(id: String) = put(Queue.withoutWaiting(AccountLibrary.raw(WaitingList.ID), id))

    /** "Tell me when a stream is available". */
    fun waitForStream(id: String, type: String, name: String, year: String) =
        put(Queue.withWaiting(AccountLibrary.raw(WaitingList.ID), WaitingList.Entry(id, type, name, year, 0)))

    /** "Tell me when a better version appears": notes what Play best would pick now, so the check knows what to beat. */
    fun waitForBetter(id: String, type: String, name: String, year: String, done: (String) -> Unit) {
        ModernPlatform.async({ WaitingList.better(HomeModel.addonsNow(), id, type, name, year) }) { r ->
            r.onSuccess { e -> put(Queue.withWaiting(AccountLibrary.raw(WaitingList.ID), e)); done("Waiting for a better version") }
                .onFailure { done("Couldn't note the current version: " + Http.describe(it)) }
        }
    }

    var checking by mutableStateOf(false)
        private set
    var checkNote by mutableStateOf("")
        private set

    /** Checks everything waiting now (Classic also checks in the background every few hours). */
    fun checkNow() {
        val key = Account.authKey ?: return
        if (checking) return
        checking = true
        checkNote = "Checking…"
        ModernPlatform.async({
            WaitingList.check(key, HomeModel.addonsNow(), Shared.text("tmdbKey"), Shared.text("watchRegion").ifEmpty { "GB" })
        }) { r ->
            checking = false
            checkNote = r.fold({ got -> if (got.isEmpty()) "Checked: nothing new yet." else "Checked: ${got.size} ready ✓" }) { "Couldn't check: " + Http.describe(it) }
            Library.pull(force = true)
        }
    }
}

/** My queue: where everything you mean to watch is up to, from Basket to Continue. */
@Composable
fun QueueScreen(tv: Boolean, onOpen: (Meta) -> Unit) {
    val version = Library.version
    val q = remember(version) { MyQueue.lists() }
    val going = remember(version) { Library.continuing() }
    val pad = if (tv) 40.dp else 20.dp
    LazyColumn(
        Modifier.fillMaxSize().then(if (tv) Modifier else Modifier.statusBarsPadding()),
        contentPadding = PaddingValues(start = pad, end = pad, top = if (tv) 36.dp else 16.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item(key = "head") { Heading("My queue", tv) }
        item(key = "stages") {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("Basket" to q.basket.size, "Waiting" to q.waiting.count { it.ready == 0L }, "Ready" to q.ready.size,
                    "Next" to q.next.size, "Continue" to going.size).forEach { (name, n) ->
                    Column(
                        Modifier.weight(1f).clip(RoundedCornerShape(8.dp)).background(if (name == "Ready" && n > 0) Color(0xFF2A1F0C) else Ink.raised)
                            .border(1.dp, Ink.line, RoundedCornerShape(8.dp)).padding(vertical = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text("$n", fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = 18.sp, color = if (name == "Ready" && n > 0) Ink.amber else Ink.text)
                        Text(name, fontFamily = Body, fontSize = 10.sp, color = Ink.dim)
                    }
                }
            }
        }
        item(key = "flow") {
            Text("Basket → Waiting → Ready → Next watch → Continue", fontFamily = Mono, fontSize = 10.sp, color = Ink.dim,
                modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp))
        }

        section("ready", "Ready", "a stream turned up", q.ready.isEmpty(), "Nothing ready yet.")
        items(q.ready.distinctBy { it.id }, key = { "r" + it.id }) { e ->
            QueueRow(e.id, e.name, e.year, Queue.waitingLine(e), tv,
                actions = listOf("► Next watch" to { MyQueue.toggleNext(e.id, e.type, e.name, e.year) }, "Dismiss" to { MyQueue.removeWaiting(e.id) }),
            ) { onOpen(meta(e.id, e.type, e.name, e.year)) }
        }

        section("next", "Next watch", "lined up", q.next.isEmpty(), "Nothing lined up. Add from a title's page or from Ready.")
        items(q.next, key = { "n" + it.id }) { e ->
            val showId = if (e.isEpisode) e.show else e.id
            QueueRow(showId, e.name, e.year, if (e.isEpisode) "episode lined up" else "lined up", tv,
                actions = listOf("Remove" to { MyQueue.toggleNext(e.id, e.type, e.name, e.year, e.show) }),
            ) { onOpen(meta(showId, if (e.isEpisode) "series" else e.type, e.name, e.year)) }
        }

        section("continue", "Continue", "stopped part-way", going.isEmpty(), "Nothing part-watched.")
        items(going, key = { "c" + it.id }) { i ->
            QueueRow(i.id, i.name, "", continueLine(i), tv, actions = emptyList()) { onOpen(metaOf(i)) }
        }

        item(key = "waitingHead") {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Waiting", fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = if (tv) 22.sp else 17.sp, color = Ink.text, modifier = Modifier.weight(1f))
                    Button(if (MyQueue.checking) "Checking…" else "Check now") { MyQueue.checkNow() }
                }
                if (MyQueue.checkNote.isNotEmpty()) Text(MyQueue.checkNote, fontFamily = Mono, fontSize = 11.sp, color = Ink.dim)
                if (q.waiting.none { it.ready == 0L }) Text("Nothing waiting.", fontFamily = Body, fontSize = 13.sp, color = Ink.dim)
            }
        }
        items(q.waiting.filter { it.ready == 0L }.distinctBy { it.id }, key = { "w" + it.id }) { e ->
            QueueRow(e.id, e.name, e.year, Queue.waitingLine(e), tv,
                actions = listOf("Remove" to { MyQueue.removeWaiting(e.id) }),
            ) { onOpen(meta(e.id, e.type, e.name, e.year)) }
        }

        section("basket", "Basket", "to decide on", q.basket.isEmpty(), "Empty. Add titles from their page while browsing.")
        items(q.basket, key = { "b" + it.id }) { e ->
            QueueRow(e.id, e.name, e.year, "open to check streams or decide", tv,
                actions = listOf("Remove" to { MyQueue.toggleBasket(e.id, e.type, e.name, e.year) }),
            ) { onOpen(meta(e.id, e.type, e.name, e.year)) }
        }
    }
}

private fun meta(id: String, type: String, name: String, year: String) =
    Meta(id, type, name, year, "", "", emptyList(), "", poster = Library.poster(id))

private fun androidx.compose.foundation.lazy.LazyListScope.section(key: String, title: String, note: String, empty: Boolean, emptyText: String) {
    item(key = "h$key") {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(top = 14.dp)) {
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(title, fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = 17.sp, color = Ink.text)
                Text(note, fontFamily = Body, fontSize = 12.sp, color = Ink.dim)
            }
            if (empty) Text(emptyText, fontFamily = Body, fontSize = 13.sp, color = Ink.dim)
        }
    }
}

@Composable
private fun QueueRow(posterId: String, name: String, year: String, line: String, tv: Boolean, actions: List<Pair<String, () -> Unit>>, open: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(12.dp)
    Row(
        Modifier.fillMaxWidth().clip(shape).background(Ink.raised)
            .border(if (focused) 3.dp else 1.dp, if (focused) Ink.text else Ink.line, shape)
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = open).padding(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(if (tv) 48.dp else 40.dp, if (tv) 72.dp else 60.dp).clip(RoundedCornerShape(6.dp)).background(Ink.line)) {
            val p = Library.poster(posterId)
            if (p.isNotEmpty()) AsyncImage(model = p, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(name + if (year.isNotEmpty()) " ($year)" else "", fontFamily = Body, fontWeight = FontWeight.SemiBold, fontSize = if (tv) 16.sp else 14.sp,
                color = Ink.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (line.isNotEmpty()) Text(line, fontFamily = Mono, fontSize = 10.sp, color = Ink.dim, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        actions.forEach { (label, act) -> Button(label, click = act) }
    }
}
