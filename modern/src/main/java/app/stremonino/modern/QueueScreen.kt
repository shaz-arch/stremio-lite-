package app.stremonino.modern

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import app.stremiolite.MetaParse
import app.stremiolite.TitleDetails
import app.stremiolite.Marks
import app.stremiolite.WatchState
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

    /** Out of Favourites (your library on the account). */
    fun removeFavourite(id: String, type: String, name: String) =
        AccountLibrary.setInLibrary(Account.authKey, listOf(AccountLibrary.Title(id, type, name)), false)

    fun isFavourite(id: String) = Library.info(id)?.inLibrary == true

    fun toggleFavourite(id: String, type: String, name: String) =
        AccountLibrary.setInLibrary(Account.authKey, listOf(AccountLibrary.Title(id, type, name)), !isFavourite(id))

    /**
     * Off the watched list: a film's watched mark, or a show's last-watched episode (its episode
     * list is fetched first, to find that episode's mark), as Classic does.
     */
    fun removeWatched(i: Queue.Item, done: (String) -> Unit) {
        if (i.type == "movie") {
            AccountLibrary.unwatch(Account.authKey, i.id, i.type, i.id, emptyList())
            done("Removed from watched")
            return
        }
        val last = Library.info(i.id)?.videoId ?: i.id
        ModernPlatform.async({ TitleDetails.load(HomeModel.addonsNow(), null, "series", i.id) }) { r ->
            r.onSuccess { show ->
                AccountLibrary.unwatch(Account.authKey, i.id, i.type, last, MetaParse.stremioOrder(show))
                done("Removed from watched")
            }.onFailure { done("Couldn't remove: " + Http.describe(it)) }
        }
    }

    fun clearContinue(ids: List<String>) = AccountLibrary.removeFromContinue(Account.authKey, ids)
    fun clearFavourites(items: List<Queue.Item>) =
        AccountLibrary.setInLibrary(Account.authKey, items.map { AccountLibrary.Title(it.id, it.type, it.name) }, false)
    fun clearBasket() = put(Basket.record(AccountLibrary.raw(Basket.ID), emptyList()))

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

/** Watching's folders, in Classic's order. [queue]: the queue folder it shows (each title in one of those only). */
enum class WFolder(val title: String, val queue: Queue.Folder? = null, val later: String = "") {
    SEARCH("Search", later = "Search comes next, as its own step."),
    CONTINUE("Continue watching", Queue.Folder.CONTINUE),
    NEXT("Next watch", Queue.Folder.NEXT),
    READY("Ready", Queue.Folder.READY),
    WAITING("Waiting", Queue.Folder.WAITING),
    CALENDAR("Calendar", later = "The Calendar (and following shows) comes as its own step."),
    WATCHED("Watched"),
    FAVOURITES("Favourites"),
    BASKET("Basket", Queue.Folder.BASKET),
}

/** Which Watching folder is open, and which title in it is picked (kept while a title's page is open on top). */
object QueueNav {
    var folder by mutableStateOf<WFolder?>(null)
    var picked by mutableStateOf<Queue.Item?>(null)
    var note by mutableStateOf("")
}

private val day = java.text.SimpleDateFormat("d MMM yyyy", java.util.Locale.UK)

/** Each Watching folder's titles, with Classic's detail for each. */
private fun contents(q: Queue.Lists): Map<WFolder, List<Queue.Item>> {
    val infos = AccountLibrary.infos().filter { it.type == "movie" || it.type == "series" }
    return WFolder.entries.associateWith { f ->
        when {
            f.queue != null -> q.folders[f.queue].orEmpty()
            f == WFolder.WATCHED -> infos.filter { it.filmWatched || (it.type == "series" && (it.timesWatched > 0 || it.watchedField.isNotEmpty())) }
                .sortedByDescending { maxOf(it.lastWatched, it.updated) }
                .map { i ->
                    val ep = if (i.type == "series") WatchState.label(i.videoId) else ""
                    val at = maxOf(i.lastWatched, i.updated)
                    Queue.Item(i.id, i.type, i.name, "", listOf(ep, if (at > 0) day.format(java.util.Date(at)) else "").filter { it.isNotEmpty() }.joinToString("   "), i.id)
                }
            f == WFolder.FAVOURITES -> infos.filter { it.inLibrary }.sortedByDescending { maxOf(it.added, it.updated) }
                .map { Queue.Item(it.id, it.type, it.name, "", if (it.type == "movie") "Film" else "Show", it.id) }
            else -> emptyList()
        }
    }
}

/** The folder's status, as Classic shows it under each Watching line. */
private fun status(f: WFolder, items: List<Queue.Item>): String = when (f) {
    WFolder.SEARCH -> "find a film or show"
    WFolder.CALENDAR -> "coming as its own step"
    WFolder.CONTINUE, WFolder.READY -> if (items.isEmpty()) "nothing yet" else "${items.size}"
    WFolder.WATCHED -> if (items.isEmpty()) "" else "${items.size}"
    WFolder.WAITING -> if (items.isEmpty()) "empty" else items.size.let { n -> "$n film" + if (n == 1) "" else "s" }
    else -> if (items.isEmpty()) "empty" else "${items.size}"
}

/** The mark in front of a title in a list, as Classic's (● watched, ◐ watching, ♡ favourite, □ basket…). */
private fun markFor(f: WFolder, marks: Map<String, String>, i: Queue.Item): String = when (f) {
    WFolder.FAVOURITES -> marks[i.titleId] ?: Marks.FAVOURITE
    WFolder.WATCHED -> Marks.WATCHED
    WFolder.BASKET -> Marks.BASKET
    WFolder.WAITING -> Marks.WAITING
    WFolder.READY -> Marks.READY
    WFolder.NEXT -> Marks.NEXT
    WFolder.CONTINUE -> Marks.CONTINUE
    else -> marks[i.titleId] ?: ""
}

/**
 * Watching: Classic's Watching section as folders (Search, Continue watching, Next watch, Ready,
 * Waiting, Calendar, Watched, Favourites, Basket), each with its status and a few posters. A folder
 * opens as Classic's list (with posters); picking a title gives Open and its Remove.
 */
@Composable
fun WatchingScreen(tv: Boolean, onOpen: (Meta) -> Unit) {
    val version = Library.version
    val q = remember(version) { MyQueue.lists() }
    val all = remember(version) { contents(q) }
    val open = QueueNav.folder
    BackHandler(enabled = QueueNav.picked != null) { QueueNav.picked = null }
    BackHandler(enabled = QueueNav.picked == null && open != null) { QueueNav.folder = null; QueueNav.note = "" }
    val pad = if (tv) 40.dp else 20.dp
    Box(Modifier.fillMaxSize()) {
        if (open == null) {
            LazyColumn(
                Modifier.fillMaxSize().then(if (tv) Modifier else Modifier.statusBarsPadding()),
                contentPadding = PaddingValues(start = pad, end = pad, top = if (tv) 36.dp else 16.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                item(key = "head") { Heading("Watching", tv) }
                items(WFolder.entries.toList(), key = { it.name }) { f ->
                    FolderCard(f, all[f].orEmpty(), tv) { QueueNav.folder = f }
                }
            }
        } else {
            FolderList(open, all[open].orEmpty(), q.marks, tv, pad)
        }
        QueueNav.picked?.let { item -> TitleOptions(open ?: WFolder.BASKET, item, tv, onOpen) }
    }
}

@Composable
private fun FolderCard(f: WFolder, items: List<Queue.Item>, tv: Boolean, click: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(12.dp)
    val lit = f == WFolder.READY && items.isNotEmpty()
    Column(
        Modifier.fillMaxWidth().clip(shape).background(if (lit) Color(0xFF2A1F0C) else Ink.raised)
            .border(if (focused) 3.dp else 1.dp, if (focused) Ink.text else if (lit) Ink.amber else Ink.line, shape)
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = click).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(f.title, fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = if (tv) 20.sp else 17.sp, color = if (lit) Ink.amber else Ink.text)
                val st = status(f, items)
                if (st.isNotEmpty()) Text(st, fontFamily = Mono, fontSize = 13.sp, color = if (lit) Ink.amber else Ink.dim)
            }
            Text("►", fontFamily = Mono, fontSize = 13.sp, color = Ink.dim)
        }
        if (items.isNotEmpty()) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items.take(if (tv) 8 else 5).forEach { i -> SmallPoster(i.titleId, if (tv) 56.dp else 48.dp) }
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

/** A folder as Classic's list: each title with its mark and details, and a small poster beside it. */
@Composable
private fun FolderList(f: WFolder, items: List<Queue.Item>, marks: Map<String, String>, tv: Boolean, pad: androidx.compose.ui.unit.Dp) {
    var confirm by remember(f) { mutableStateOf(false) }
    LazyColumn(
        Modifier.fillMaxSize().then(if (tv) Modifier else Modifier.statusBarsPadding()),
        contentPadding = PaddingValues(start = pad, end = pad, top = if (tv) 36.dp else 16.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item(key = "head") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Button("◄ Watching") { QueueNav.folder = null; QueueNav.note = "" }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Heading(f.title, tv)
                    Spacer(Modifier.weight(1f))
                    if (f == WFolder.WAITING) Button(if (MyQueue.checking) "Checking…" else "Check now") { MyQueue.checkNow() }
                }
                if (f == WFolder.WAITING && MyQueue.checkNote.isNotEmpty()) Text(MyQueue.checkNote, fontFamily = Mono, fontSize = 11.sp, color = Ink.amber)
                if (QueueNav.note.isNotEmpty()) Text(QueueNav.note, fontFamily = Mono, fontSize = 11.sp, color = Ink.amber)
                when {
                    f.later.isNotEmpty() -> Text(f.later, fontFamily = Body, fontSize = 14.sp, color = Ink.dim)
                    items.isEmpty() -> Text("Empty.", fontFamily = Body, fontSize = 14.sp, color = Ink.dim)
                }
            }
        }
        items(items, key = { it.id }) { i ->
            ListRow(markFor(f, marks, i), i, tv) { QueueNav.picked = i }
        }
        // Classic's "Clear …" at the end of the list, asked twice.
        val clear = when (f) {
            WFolder.CONTINUE -> "Clear Continue watching"
            WFolder.FAVOURITES -> "Clear Favourites"
            WFolder.BASKET -> "Clear the basket"
            else -> null
        }
        if (clear != null && items.isNotEmpty()) item(key = "clear") {
            Column(Modifier.padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Button(if (confirm) "Yes, clear all ${items.size}" else clear, Modifier.fillMaxWidth(), primary = confirm) {
                    if (!confirm) { confirm = true; return@Button }
                    when (f) {
                        WFolder.CONTINUE -> MyQueue.clearContinue(items.map { it.id })
                        WFolder.FAVOURITES -> MyQueue.clearFavourites(items)
                        WFolder.BASKET -> MyQueue.clearBasket()
                        else -> {}
                    }
                    confirm = false
                    QueueNav.note = "Cleared"
                }
                if (confirm) Text(
                    when (f) {
                        WFolder.CONTINUE -> "Removes all ${items.size} from Continue watching on every device. Watched marks stay."
                        WFolder.FAVOURITES -> "Removes all ${items.size} from your Favourites on every device. History and watched marks stay."
                        else -> "Takes all ${items.size} out, on every device. Whatever you chose for them (Next watch, Waiting) stays."
                    }, fontFamily = Body, fontSize = 12.sp, color = Ink.dim,
                )
            }
        }
    }
}

@Composable
private fun ListRow(mark: String, i: Queue.Item, tv: Boolean, click: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(10.dp)
    Row(
        Modifier.fillMaxWidth().clip(shape).background(if (focused) Ink.raised else Color.Transparent)
            .border(if (focused) 3.dp else 1.dp, if (focused) Ink.text else Ink.line, shape)
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = click).padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SmallPoster(i.titleId, if (tv) 44.dp else 38.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (mark.isNotEmpty()) Text(mark, fontFamily = Mono, fontSize = if (tv) 16.sp else 14.sp, color = Ink.amber)
                Text(i.name + if (i.year.isNotEmpty()) " (${i.year})" else "", fontFamily = Body, fontWeight = FontWeight.SemiBold,
                    fontSize = if (tv) 17.sp else 15.sp, color = Ink.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (i.line.isNotEmpty()) Text(i.line, fontFamily = Mono, fontSize = if (tv) 12.sp else 11.sp, color = Ink.dim, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Text("►", fontFamily = Mono, fontSize = 12.sp, color = Ink.dim)
    }
}

/** A title's options in its folder: Open, then its Remove (and Classic's moves where it has them). */
@Composable
private fun TitleOptions(f: WFolder, i: Queue.Item, tv: Boolean, onOpen: (Meta) -> Unit) {
    val close = { QueueNav.picked = null }
    fun done(note: String) { QueueNav.note = note; QueueNav.picked = null }
    fun open() { QueueNav.picked = null; onOpen(Meta(i.titleId, i.type, i.name, i.year, "", "", emptyList(), "", poster = Library.poster(i.titleId))) }
    val film = i.type == "movie"
    val choices = buildList<Pair<String, () -> Unit>> {
        add("Open" to { open() })
        when (f) {
            WFolder.CONTINUE -> add("Remove from Continue watching" to { MyQueue.removeFromContinue(i.id); done("Removed from Continue watching") })
            WFolder.NEXT -> add("Remove from Next watch" to { MyQueue.toggleNext(i.id, i.type, i.name, i.year, i.show); done("Removed from Next watch") })
            WFolder.READY -> {
                add("Move to Next watch" to { MyQueue.toggleNext(i.id, i.type, i.name, i.year); done("Moved to Next watch") })
                add("Remove from Ready (dismiss)" to { MyQueue.dismiss(i.id); done("Dismissed") })
            }
            WFolder.WAITING -> add("Remove from Waiting" to { MyQueue.dismiss(i.id); done("Removed from Waiting") })
            WFolder.WATCHED -> add("Remove from watched" to { QueueNav.picked = null; QueueNav.note = "Removing…"; MyQueue.removeWatched(i) { QueueNav.note = it } })
            WFolder.FAVOURITES -> add("Remove from Favourites" to { MyQueue.removeFavourite(i.id, i.type, i.name); done("Removed from Favourites") })
            WFolder.BASKET -> {
                add("Move to Next watch" to { MyQueue.toggleNext(i.id, i.type, i.name, i.year); done("Moved to Next watch") })
                if (film) add("Wait for a stream" to { MyQueue.waitForStream(i.id, i.type, i.name, i.year); done("Waiting for a stream") })
                add("Remove from the basket" to { MyQueue.dismiss(i.id); done("Removed from the basket") })
            }
            else -> {}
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
                    if (i.line.isNotEmpty()) Text(i.line, fontFamily = Mono, fontSize = 11.sp, color = Ink.dim, maxLines = 2)
                }
            }
            choices.forEachIndexed { n, (label, act) ->
                Button(label, Modifier.fillMaxWidth().then(if (n == 0) Modifier.focusRequester(first) else Modifier), primary = n == 0, click = act)
            }
        }
    }
}
