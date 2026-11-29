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
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.runtime.LaunchedEffect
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
import app.stremiolite.Following
import app.stremiolite.Sync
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

    /** Out of the queue altogether: off Waiting, the basket and Next watch. */
    fun dismiss(id: String) = Queue.dismissed({ AccountLibrary.raw(it) }, id).forEach { put(it) }

    /** Off Continue watching (the account's record stays, with its watched marks). */
    fun removeFromContinue(id: String) = AccountLibrary.removeFromContinue(Account.authKey, listOf(id))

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
            val got = WaitingList.check(key, HomeModel.addonsNow(), Shared.text("tmdbKey"), Shared.text("watchRegion").ifEmpty { "GB" })
            // The check saved its results on the account: take that list straight back, so Ready shows them now.
            val fresh = runCatching { Sync.pullIds(key, listOf(WaitingList.ID, Following.ID)) }.getOrNull()
            got to fresh
        }) { r ->
            checking = false
            r.onSuccess { (got, fresh) ->
                fresh?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) }.forEach { AccountLibrary.took(it) } }
                checkNote = if (got.isEmpty()) "Checked: nothing new yet." else "Checked: ${got.size} ready ✓ (see Ready)"
            }.onFailure { checkNote = "Couldn't check: " + Http.describe(it) }
        }
    }
}

/** Which folder of My queue is open (kept while a title's page is open on top). */
object QueueNav {
    var folder by mutableStateOf<Queue.Folder?>(null)
    var picked by mutableStateOf<Queue.Item?>(null)
}

/**
 * My queue, as folders (like Classic): each shows how many it holds and a few posters; open one
 * for its titles, and pick a title for what you can do with it there.
 */
@Composable
fun QueueScreen(tv: Boolean, onOpen: (Meta) -> Unit) {
    val version = Library.version
    val q = remember(version) { MyQueue.lists() }
    val folders = q.folders
    val open = QueueNav.folder
    BackHandler(enabled = QueueNav.picked != null) { QueueNav.picked = null }
    BackHandler(enabled = QueueNav.picked == null && open != null) { QueueNav.folder = null }
    val pad = if (tv) 40.dp else 20.dp
    Box(Modifier.fillMaxSize()) {
        if (open == null) {
            LazyColumn(
                Modifier.fillMaxSize().then(if (tv) Modifier else Modifier.statusBarsPadding()),
                contentPadding = PaddingValues(start = pad, end = pad, top = if (tv) 36.dp else 16.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item(key = "head") {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Heading("My queue", tv)
                        Text("Basket → Waiting → Ready → Next watch → Continue", fontFamily = Mono, fontSize = 10.sp, color = Ink.dim)
                    }
                }
                items(Queue.Folder.entries.toList(), key = { it.name }) { f ->
                    FolderCard(f, folders[f].orEmpty(), tv) { QueueNav.folder = f }
                }
            }
        } else {
            FolderView(open, folders[open].orEmpty(), tv, pad)
        }
        QueueNav.picked?.let { item ->
            TitleOptions(open ?: Queue.Folder.BASKET, item, tv, onOpen)
        }
    }
}

@Composable
private fun FolderCard(f: Queue.Folder, items: List<Queue.Item>, tv: Boolean, click: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(14.dp)
    val lit = f == Queue.Folder.READY && items.isNotEmpty()
    Column(
        Modifier.fillMaxWidth().clip(shape).background(if (lit) Color(0xFF2A1F0C) else Ink.raised)
            .border(if (focused) 3.dp else 1.dp, if (focused) Ink.text else if (lit) Ink.amber else Ink.line, shape)
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = click).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(f.title, fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = if (tv) 22.sp else 18.sp, color = if (lit) Ink.amber else Ink.text)
                Text(f.about, fontFamily = Body, fontSize = 12.sp, color = Ink.dim)
            }
            Text(if (items.isEmpty()) "empty" else "${items.size}  ►", fontFamily = Mono, fontSize = 13.sp, color = if (lit) Ink.amber else Ink.dim)
        }
        if (items.isNotEmpty()) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items.take(if (tv) 8 else 5).forEach { i -> SmallPoster(i.titleId, if (tv) 60.dp else 52.dp) }
            }
        }
    }
}

@Composable
private fun SmallPoster(titleId: String, w: androidx.compose.ui.unit.Dp) {
    Box(Modifier.size(w, w * 1.5f).clip(RoundedCornerShape(6.dp)).background(Ink.line)) {
        val p = Library.poster(titleId)
        if (p.isNotEmpty()) AsyncImage(model = p, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
    }
}

/** A folder's titles as a poster grid; pick one for its options. */
@Composable
private fun FolderView(f: Queue.Folder, items: List<Queue.Item>, tv: Boolean, pad: androidx.compose.ui.unit.Dp) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(if (tv) 150.dp else 104.dp),
        modifier = Modifier.fillMaxSize().then(if (tv) Modifier else Modifier.statusBarsPadding()),
        contentPadding = PaddingValues(start = pad, end = pad, top = if (tv) 36.dp else 16.dp, bottom = 28.dp),
        horizontalArrangement = Arrangement.spacedBy(if (tv) 16.dp else 10.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item(key = "head", span = { GridItemSpan(maxLineSpan) }) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Button("◄ My queue") { QueueNav.folder = null }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Column(Modifier.weight(1f)) {
                        Heading(f.title, tv)
                        Text(f.about, fontFamily = Body, fontSize = 13.sp, color = Ink.dim)
                    }
                    if (f == Queue.Folder.WAITING) Button(if (MyQueue.checking) "Checking…" else "Check now") { MyQueue.checkNow() }
                }
                if (f == Queue.Folder.WAITING && MyQueue.checkNote.isNotEmpty()) Text(MyQueue.checkNote, fontFamily = Mono, fontSize = 11.sp, color = Ink.amber)
                if (items.isEmpty()) Text("Nothing here.", fontFamily = Body, fontSize = 14.sp, color = Ink.dim)
            }
        }
        items(items, key = { it.id }) { i ->
            Poster(Meta(i.titleId, i.type, i.name, i.year, "", "", emptyList(), "", poster = Library.poster(i.titleId)), tv, caption = i.line) {
                QueueNav.picked = i
            }
        }
    }
}

/** What you can do with a title in its folder, as a panel over the folder. */
@Composable
private fun TitleOptions(f: Queue.Folder, i: Queue.Item, tv: Boolean, onOpen: (Meta) -> Unit) {
    val close = { QueueNav.picked = null }
    fun open() { QueueNav.picked = null; onOpen(Meta(i.titleId, i.type, i.name, i.year, "", "", emptyList(), "", poster = Library.poster(i.titleId))) }
    val film = i.type == "movie"
    val choices = buildList<Pair<String, () -> Unit>> {
        add((if (f == Queue.Folder.CONTINUE) "► Carry on" else if (f == Queue.Folder.NEXT || f == Queue.Folder.READY) "► Play" else "Open its page") to { open() })
        when (f) {
            Queue.Folder.READY -> {
                add("► Move to Next watch" to { MyQueue.toggleNext(i.id, i.type, i.name, i.year); close() })
                add("Dismiss (out of the queue)" to { MyQueue.dismiss(i.id); close() })
            }
            Queue.Folder.NEXT -> add("Take out of Next watch" to { MyQueue.toggleNext(i.id, i.type, i.name, i.year, i.show); close() })
            Queue.Folder.CONTINUE -> add("Remove from Continue" to { MyQueue.removeFromContinue(i.id); close() })
            Queue.Folder.WAITING -> add("Stop waiting (out of the queue)" to { MyQueue.dismiss(i.id); close() })
            Queue.Folder.BASKET -> {
                add("► Move to Next watch" to { MyQueue.toggleNext(i.id, i.type, i.name, i.year); close() })
                if (film) add("◷ Wait for a stream" to { MyQueue.waitForStream(i.id, i.type, i.name, i.year); close() })
                add("Take out of the basket" to { MyQueue.dismiss(i.id); close() })
            }
        }
        add("Close" to close)
    }
    val first = remember { FocusRequester() }
    LaunchedEffect(i.id) { if (tv) runCatching { first.requestFocus() } }
    // Tapping outside the panel closes it; taps inside stay in it.
    Box(Modifier.fillMaxSize().background(Color(0xB3000000)).pointerInput(Unit) { detectTapGestures { close() } }) {
        Column(
            Modifier.align(if (tv) Alignment.CenterEnd else Alignment.BottomCenter)
                .then(if (tv) Modifier.width(520.dp).fillMaxHeight() else Modifier.fillMaxWidth())
                .clip(if (tv) RoundedCornerShape(0.dp) else RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
                .background(Color(0xFF15110B)).pointerInput(Unit) { detectTapGestures { } }
                .navigationBarsPadding().padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                SmallPoster(i.titleId, 64.dp)
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(i.name + if (i.year.isNotEmpty()) " (${i.year})" else "", fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = 19.sp,
                        color = Ink.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(f.title + "  ·  " + i.line, fontFamily = Mono, fontSize = 11.sp, color = Ink.dim, maxLines = 2)
                }
            }
            choices.forEachIndexed { n, (label, act) ->
                Button(label, Modifier.fillMaxWidth().then(if (n == 0) Modifier.focusRequester(first) else Modifier), primary = n == 0, click = act)
            }
        }
    }
}
