package app.stremonino.modern

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.HighQuality
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.foundation.combinedClickable
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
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
import androidx.compose.material.icons.outlined.Category
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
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
import androidx.compose.foundation.lazy.LazyListScope
import kotlinx.coroutines.launch
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.PlaylistPlay
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.ShoppingBasket
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.LiveTv
import androidx.compose.material.icons.outlined.CameraRoll
import app.stremiolite.AccountLibrary
import app.stremiolite.Basket
import app.stremiolite.Following
import app.stremiolite.Sync
import app.stremiolite.Http
import app.stremiolite.Meta
import app.stremiolite.MetaParse
import app.stremiolite.TitleDetails
import app.stremiolite.ComingSoon
import app.stremiolite.Marks
import app.stremiolite.NextStatus
import app.stremiolite.WatchStats
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.Checklist
import app.stremiolite.CheckOut
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Refresh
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

    fun toggleBasket(id: String, type: String, name: String, year: String) {
        val adding = !inBasket(id)
        put(
            if (!adding) Queue.withoutBasket(AccountLibrary.raw(Basket.ID), id)
            else Queue.withBasket(AccountLibrary.raw(Basket.ID), NextWatch.Entry(id, type, name, year)),
        )
        // Checked straight away in the background, so it's ready to decide in Check out.
        if (adding) checkQueue { true }
        // What you're committing to: counts for your taste and interests (and coming out unplayed, a little against).
        runCatching { app.stremiolite.Signals.basket(id, type, name, adding) }
        if (adding) { FlavourModel.want(listOf(app.stremiolite.Flavour.Title(id, name, year, type))) }
    }

    fun toggleNext(id: String, type: String, name: String, year: String, show: String = "") {
        val adding = !inNext(id)
        put(
            if (!adding) Queue.withoutNext(AccountLibrary.raw(NextWatch.ID), id)
            else Queue.withNext(AccountLibrary.raw(NextWatch.ID), NextWatch.Entry(id, type, name, year, show)),
        )
        // Into Next watch: it's decided, so it leaves the basket (and Check Out).
        if (adding) outOfBasket(id)
    }

    fun isPinned(id: String) = id in app.stremiolite.Pinned.ids(AccountLibrary.raw(app.stremiolite.Pinned.ID))

    /** Titles kept first in their rows and folders ([app.stremiolite.AtFront]). */
    fun atFront(): Set<String> = app.stremiolite.AtFront.ids(AccountLibrary.raw(app.stremiolite.AtFront.ID))
    fun toggleFront(id: String, type: String, name: String, year: String): Boolean {
        val raw = AccountLibrary.raw(app.stremiolite.AtFront.ID)
        val on = id !in app.stremiolite.AtFront.ids(raw)
        put(if (on) app.stremiolite.AtFront.with(raw, NextWatch.Entry(id, type, name, year)) else app.stremiolite.AtFront.without(raw, id))
        return on
    }
    /** [items] with the ones kept at the front first (in the order they were put there), the rest as they were. */
    fun frontFirst(items: List<Queue.Item>): List<Queue.Item> {
        val front = atFront().toList()
        if (front.isEmpty()) return items
        fun key(i: Queue.Item) = i.titleId.ifEmpty { i.id }
        val first = items.filter { key(it) in front }.sortedBy { front.indexOf(key(it)) }
        return first + items.filter { key(it) !in front }
    }

    fun togglePin(id: String, type: String, name: String, year: String): Boolean {
        val raw = AccountLibrary.raw(app.stremiolite.Pinned.ID)
        val on = !isPinned(id)
        put(if (on) app.stremiolite.Pinned.with(raw, NextWatch.Entry(id, type, name.replace(Regex("""\s*\(\d{4}[^)]*\)$"""), ""), year)) else app.stremiolite.Pinned.without(raw, id))
        return on
    }

    /** What Continue watching's Play would play: a film, or the episode you're up to. */
    fun continueKey(i: Queue.Item): String? =
        if (i.type == "movie") i.id else Library.info(i.id)?.videoId?.takeIf { ':' in it }

    /**
     * Continue watching checked in the background (a few at a time, each kept 6 hours): whether
     * what you'd play next has a stream that really opens, so you know before you sit down.
     */
    /** Check results from your other devices (on the account), taken in before checking anything. */
    fun takeChecks() = NextStatus.absorb(AccountLibrary.raw(NextStatus.ID))

    /** This device's new check results, onto the account for your other devices. */
    fun saveChecks() { NextStatus.record(AccountLibrary.raw(NextStatus.ID))?.let { put(it) } }

    fun checkContinue(explain: Boolean = false) {
        if (continueChecking) { if (explain) app.stremiolite.DebugLog.add("  a check is already running"); return }
        if (Account.authKey == null) return
        takeChecks()
        val all = Library.continuing().map { Queue.Item(it.id, it.type, it.name, "", "", it.id) }
            .mapNotNull { i -> continueKey(i)?.let { k -> i to k } }
        if (explain) all.forEach { (i, k) -> app.stremiolite.DebugLog.add("  " + i.name + ": " + NextStatus.ageLine(k)) }
        val todo = all.filter { NextStatus.due(it.second) }.take(12)
        if (todo.isEmpty()) { PreviewPrefetch.basket(); return }
        app.stremiolite.DebugLog.add("Continue watching: checking " + todo.size + " due (" + todo.joinToString(", ") { it.first.name } + ")")
        continueChecking = true
        fun step(n: Int) {
            if (n >= todo.size) { continueChecking = false; saveChecks(); StreamWatch.check(); PreviewPrefetch.basket(); return }
            val (i, k) = todo[n]
            // Checked on another device meanwhile: nothing to do.
            takeChecks()
            if (!NextStatus.due(k)) { step(n + 1); return }
            if (n > 0 && n % 5 == 0) saveChecks()
            ModernPlatform.async({ NextStatus.checkPlay(HomeModel.addonsNow(), if (i.type == "movie") "movie" else "series", k, label = i.name) }) {
                QueueNav.checked++
                step(n + 1)
            }
        }
        step(0)
    }
    private var continueChecking = false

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
        ModernPlatform.async({ HomeModel.addonsNow().let { all -> TitleDetails.load(all, HomeModel.metaSource(all, "series", i.id), "series", i.id) } }) { r ->
            r.onSuccess { show ->
                AccountLibrary.unwatch(Account.authKey, i.id, i.type, last, MetaParse.stremioOrder(show))
                done("Removed from watched")
            }.onFailure { done("Couldn't remove: " + Http.describe(it)) }
        }
    }

    fun clearContinue(ids: List<String>) = AccountLibrary.removeFromContinue(Account.authKey, ids)
    fun clearWatched(ids: List<String>) = AccountLibrary.unwatchAll(Account.authKey, ids)
    fun clearFavourites(items: List<Queue.Item>) =
        AccountLibrary.setInLibrary(Account.authKey, items.map { AccountLibrary.Title(it.id, it.type, it.name) }, false)
    fun clearBasket() = put(Basket.record(AccountLibrary.raw(Basket.ID), emptyList()))
    fun clearNext() = put(NextWatch.record(AccountLibrary.raw(NextWatch.ID), emptyList()))
    fun takeOut(ids: List<String>) = put(Basket.record(AccountLibrary.raw(Basket.ID), Basket.parse(AccountLibrary.raw(Basket.ID)).filter { it.id !in ids }))

    /** Off Continue watching (the account's record stays, with its watched marks). */
    fun removeFromContinue(id: String) = AccountLibrary.removeFromContinue(Account.authKey, listOf(id))

    /** A Check Out choice: the title goes where you chose and leaves the basket. */
    fun choose(i: Queue.Item, c: CheckOut.Choice, done: (String) -> Unit) {
        fun outOfBasket() = put(Queue.withoutBasket(AccountLibrary.raw(Basket.ID), i.id))
        when (c) {
            CheckOut.Choice.NEXT -> { if (!inNext(i.id)) toggleNext(i.id, i.type, i.name, i.year); outOfBasket(); done("${i.name}: in Next watch") }
            CheckOut.Choice.WAIT_STREAM -> { waitForStream(i.id, i.type, i.name, i.year); outOfBasket(); done("${i.name}: waiting for a stream") }
            CheckOut.Choice.WAIT_BETTER -> waitForBetter(i.id, i.type, i.name, i.year) { m -> if (m.startsWith("Waiting")) outOfBasket(); done("${i.name}: " + m.replaceFirstChar { it.lowercase() }) }
            CheckOut.Choice.REMOVE -> { outOfBasket(); done("${i.name}: taken out") }
        }
    }

    /**
     * Checks the basket's titles (they move to Check Out) and Next watch's films, a few at a time
     * while Watching is open; a Next watch film that doesn't play goes to Waiting for a stream.
     */
    fun checkQueue(stillOpen: () -> Boolean) {
        if (queueChecking) return
        takeChecks()
        val next = NextWatch.parse(AccountLibrary.raw(NextWatch.ID)).filter { !it.isEpisode }
        val todo = NextStatus.missing(Basket.parse(AccountLibrary.raw(Basket.ID)) + next).distinctBy { it.id }
        val tmdb = Shared.text("tmdbKey")
        val region = Shared.text("watchRegion").ifEmpty { "GB" }
        if (todo.isNotEmpty()) app.stremiolite.DebugLog.add("Basket: checking " + todo.size + " (" + todo.joinToString(", ") { it.name } + ")")
        queueChecking = true
        fun step(i: Int) {
            if (i >= todo.size || !stillOpen()) { queueChecking = false; saveChecks(); moveNotReady(); StreamWatch.check(); return }
            takeChecks()
            if (!NextStatus.due(todo[i].id)) { step(i + 1); return }
            if (i > 0 && i % 5 == 0) saveChecks()
            ModernPlatform.async({ NextStatus.check(HomeModel.addonsNow(), todo[i], System.currentTimeMillis(), tmdb, region) }) { _ ->
                QueueNav.checked++
                step(i + 1)
            }
        }
        step(0)
    }
    private var queueChecking = false

    /** Next watch only holds what plays: the rest waits for a stream (and comes back via Ready). */
    private fun moveNotReady() {
        val waits = WaitingList.parse(AccountLibrary.raw(WaitingList.ID)).associateBy { it.id }
        CheckOut.notReady(NextWatch.parse(AccountLibrary.raw(NextWatch.ID))).filter { waits[it.id] == null }.forEach { e ->
            waitForStream(e.id, e.type, e.name, e.year)
            put(Queue.withoutNext(AccountLibrary.raw(NextWatch.ID), e.id))
        }
    }

    /** "Tell me when a stream is available". */
    fun waitForStream(id: String, type: String, name: String, year: String) {
        put(Queue.withWaiting(AccountLibrary.raw(WaitingList.ID), WaitingList.Entry(id, type, name, year, 0)))
        outOfBasket(id)
    }

    /** Once a title has somewhere to go (Next watch, Waiting), it's decided: out of the basket and Check Out. */
    fun outOfBasket(id: String) {
        if (!inBasket(id)) return
        put(Queue.withoutBasket(AccountLibrary.raw(Basket.ID), id))
        runCatching { app.stremiolite.Signals.of(id)?.let { app.stremiolite.Signals.basket(id, it.type, it.name, false) } }
    }

    /** "Tell me when a better version appears": notes what Play best would pick now, so the check knows what to beat. */
    fun waitForBetter(id: String, type: String, name: String, year: String, done: (String) -> Unit) {
        ModernPlatform.async({ WaitingList.better(HomeModel.addonsNow(), id, type, name, year) }) { r ->
            r.onSuccess { e ->
                val refused = CheckOut.cantWaitForBetter(e)
                if (refused != null) { NextStatus.forget(id); waitForStream(id, type, name, year); done(CheckOut.STREAM_INSTEAD) } else { put(Queue.withWaiting(AccountLibrary.raw(WaitingList.ID), e)); outOfBasket(id); done("Waiting for a better version") }
            }
                .onFailure { done("Couldn't note the current version: " + Http.describe(it)) }
        }
    }

    var checking by mutableStateOf(false)
        private set
    var checkNote by mutableStateOf("")
        private set

    /** Waiting checked on opening the app when the last check (here or in the background) is over 6 hours old. */
    fun checkWaitingIfDue() {
        val f = HomeModel.dir?.let { java.io.File(it, "waiting-checked") } ?: return
        val last = runCatching { f.readText().trim().toLong() }.getOrDefault(0L)
        if (System.currentTimeMillis() - last < 6 * 3_600_000L) return
        if (WaitingList.parse(AccountLibrary.raw(WaitingList.ID)).none { it.ready == 0L }) return
        checkNow()
    }

    fun noteWaitingChecked() {
        val t = System.currentTimeMillis()
        ModernPlatform.async({ HomeModel.dir?.let { java.io.File(it, "waiting-checked").writeText(t.toString()) } }) {}
    }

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
            if (r.isSuccess) noteWaitingChecked()
            r.onSuccess { (got, fresh) ->
                fresh?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) }.forEach { AccountLibrary.took(it) } }
                checkNote = if (got.isEmpty()) "Checked: nothing new yet." else "Checked: ${got.size} ready ✓ (see Ready)"
                app.stremiolite.DebugLog.add("Waiting check (app open): " + if (got.isEmpty()) "nothing new" else "${got.size} now available: " + got.joinToString(", ") { it.name })
            }.onFailure { checkNote = "Couldn't check: " + Http.describe(it) }
        }
    }
}

/** Watching's folders, in Classic's order. [queue]: the queue folder it shows (each title in one of those only). */
enum class WFolder(val title: String, val icon: ImageVector, val queue: Queue.Folder? = null, val later: String = "") {
    /** Your priority list: the titles you're keeping the closest eye on (each stays in its own place too). */
    PINNED("Pinned", Icons.Outlined.PushPin),
    CONTINUE("Continue watching", Icons.Outlined.History, Queue.Folder.CONTINUE),
    NEXT("Next watch", Icons.AutoMirrored.Outlined.PlaylistPlay, Queue.Folder.NEXT),
    READY("Ready", Icons.Outlined.CheckCircle, Queue.Folder.READY),
    WAITING("Waiting", Icons.Outlined.Schedule, Queue.Folder.WAITING),
    /** What you've added to the basket: each checked in the background, then you choose where it goes. */
    CHECKOUT("Checkout", Icons.Outlined.ShoppingBasket),
    /** Everything on its way, together: Continue, Next watch, Ready, Waiting and Check out, in sections. */
    ALL("All", Icons.Outlined.Inventory2),
    CALENDAR("Calendar", Icons.Outlined.CalendarMonth),
    WATCHED("Watched", Icons.Outlined.Visibility),
    FAVOURITES("Favourites", Icons.Outlined.FavoriteBorder),
    /** Lists shared with friends or your partner (opens its own page). */
    SHARED("Shared lists", Icons.Outlined.Groups),
    /**
     * The shared feed of what changed (new episodes, streams turning up, checks, dates). Not a folder
     * of its own: an icon at the foot of the Basket (a phone) or a line under "Also yours" (a TV).
     */
    ALERTS("Alerts", Icons.Outlined.NotificationsActive);

    companion object {
        /** What an empty folder says: how titles get into it. */
        fun emptyNote(f: WFolder) = when (f) {
            PINNED -> "Nothing pinned."
            CONTINUE -> "Nothing part-watched."
            NEXT -> "Nothing to play next."
            READY -> "Nothing ready."
            WAITING -> "Nothing waiting."
            CHECKOUT -> "Checkout is empty."
            ALL -> "Nothing on its way yet."
            CALENDAR -> "Nothing coming up."
            WATCHED -> "Nothing watched yet."
            FAVOURITES -> "No favourites yet."
            SHARED -> "No shared lists yet."
            ALERTS -> "Nothing new."
        }
    }
}

/** The Basket's folders, as shown (the Alerts feed isn't one). */
private val shownFolders = WFolder.entries.filter { it != WFolder.ALERTS && it != WFolder.SHARED }

/** Which Watching folder is open, and which title in it is picked (kept while a title's page is open on top). */
/** Which Ready titles you've seen in the Ready folder (on this device), so only new ones light it up. */
object ReadySeen {
    var version by mutableStateOf(0)
        private set
    private var cache: Set<String>? = null
    private fun file() = HomeModel.dir?.let { java.io.File(it, "ready-seen") }
    fun ids(): Set<String> = cache ?: runCatching { file()!!.readLines().filter { it.isNotBlank() }.toSet() }.getOrDefault(emptySet()).also { cache = it }
    fun isNew(id: String) = id !in ids()
    fun mark(seen: List<String>) {
        val all = (ids() + seen).toList().takeLast(500).toSet()
        cache = all
        version++
        ModernPlatform.async({ file()?.writeText(all.joinToString("\n")) }) {}
    }
}

/**
 * Continue watching's highlight: lit for titles that don't play now that you haven't seen yet in
 * the folder. Opening the folder marks them seen; one that plays again is forgotten, so if it stops
 * playing later it lights the folder again.
 */
object ContinueSeen {
    var version by mutableStateOf(0)
        private set
    private var cache: Set<String>? = null
    private fun file() = HomeModel.dir?.let { java.io.File(it, "continue-seen") }
    fun ids(): Set<String> = cache ?: runCatching { file()!!.readLines().filter { it.isNotBlank() }.toSet() }.getOrDefault(emptySet()).also { cache = it }
    fun isNew(id: String) = id !in ids()
    /** Seen now: exactly the titles that don't play now (others are dropped, to light again later). */
    fun mark(notPlaying: List<String>) {
        val all = notPlaying.toSet()
        if (all == ids()) return
        cache = all
        version++
        ModernPlatform.async({ file()?.writeText(all.joinToString("\n")) }) {}
    }
}

/**
 * Opening a folder or list from the Basket and coming back (a TV): the remote returns to what opened it
 * (a row's See all), as Back from a page does, rather than landing on whatever is nearest the top.
 */
object BasketReturn {
    private var from: androidx.compose.ui.geometry.Offset? = null
    fun opening() { from = FocusSpots.last; FocusSpots.landNew() }
    fun closing() { from?.let { FocusSpots.returnTo = it; FocusSpots.returns++ }; from = null }
}

object QueueNav {
    private var shownFolder by mutableStateOf<WFolder?>(null)
    var folder: WFolder?
        get() = shownFolder
        set(v) { if (v != null && shownFolder == null) BasketReturn.opening(); if (v == null && shownFolder != null) BasketReturn.closing(); shownFolder = v }
    /** Each Basket row's own sideways place, kept while a folder or list is open. */
    private val rows = HashMap<String, LazyListState>()
    fun row(key: String) = rows.getOrPut(key) { LazyListState() }
    /** Where the Basket tab and each folder were scrolled to, and each folder's Sort: kept while a title is open. */
    val overview = LazyListState()
    private val lists = HashMap<WFolder, LazyListState>()
    fun list(f: WFolder) = lists.getOrPut(f) { LazyListState() }
    val sorts = androidx.compose.runtime.mutableStateMapOf<WFolder, ListSort>()
    var picked by mutableStateOf<Queue.Item?>(null)
    var note by mutableStateOf("")
    /** Goes up as Next watch's titles are checked, so the list redraws with their status. */
    var checked by mutableStateOf(0)
    /** Continue watching's Films / Shows switch (null: both), kept between visits. */
    var continueKind by mutableStateOf(runCatching { HomeModel.dir?.let { java.io.File(it, "continue-kind").readText().trim() } }.getOrNull()?.ifEmpty { null })
        private set
    fun pickKind(k: String?) {
        continueKind = k
        ModernPlatform.async({ HomeModel.dir?.let { java.io.File(it, "continue-kind").writeText(k.orEmpty()) } }) {}
    }
}

/**
 * Next watch's status for a title, as Classic's: ready, coming soon (with the date), or waiting
 * for streams; Waiting's own word comes first. An episode lined up is a new episode, ready.
 */
private fun nextStatus(id: String, waits: Map<String, Pair<Boolean, Long>>): NextStatus.Status? =
    if (':' in id) NextStatus.Status(NextStatus.Group.READY, "new episode") else NextStatus.effective(id) { waits[it] }

private fun waits(): Map<String, Pair<Boolean, Long>> =
    WaitingList.parse(AccountLibrary.raw(WaitingList.ID)).associate { it.id to (it.better to it.ready) }

private val day = java.text.SimpleDateFormat("d MMM yyyy", java.util.Locale.UK)

/** Starts a Continue watching line whose next play has no working stream right now. */
private const val NOT_PLAYING = "✗ doesn't play now: "

/** The parts of the journey All shows, in order. */
private val ALL_PARTS = listOf(WFolder.CONTINUE, WFolder.NEXT, WFolder.READY, WFolder.WAITING, WFolder.CHECKOUT)
/** The last [contents], for All's sections. */
private var lastAll: Map<WFolder, List<Queue.Item>> = emptyMap()

/** Each Watching folder's titles, with Classic's detail for each. */
private fun contents(q: Queue.Lists): Map<WFolder, List<Queue.Item>> {
    // Waiting as its folder shows it: films waiting (for a stream, for better, not out yet) and followed shows.
    val g = WaitingModel.groups(q)
    val m = contentsOf(q) + (WFolder.WAITING to (g.stream + g.better + g.episodes + g.seasons).distinctBy { it.id })
    // Pinned: each with where it is now ("Waiting · no stream yet").
    val pinned = app.stremiolite.Pinned.parse(AccountLibrary.raw(app.stremiolite.Pinned.ID)).map { e ->
        val at = ALL_PARTS.firstNotNullOfOrNull { f -> m[f].orEmpty().firstOrNull { it.titleId == e.id || it.id == e.id }?.let { f to it } }
        val where = at?.let { (f, i) -> f.title + if (i.line.isNotEmpty()) " · " + i.line else "" }
            ?: if (Library.info(e.id)?.filmWatched == true) "Watched" else "not in your basket's lists"
        Queue.Item(e.id, e.type, e.name, e.year, where, e.id)
    }
    // The Calendar's titles (one poster each) for its drawer.
    val cal = CalendarModel.groups().flatMap { it.second }.distinctBy { it.titleId }
    return m + (WFolder.ALL to ALL_PARTS.flatMap { m[it].orEmpty() }.distinctBy { it.titleId.ifEmpty { it.id } }) +
        (WFolder.PINNED to pinned) + (WFolder.CALENDAR to cal) + (WFolder.ALERTS to AlertsModel.items()) +
        (WFolder.SHARED to SharedModel.toWatch().map { Queue.Item(it.title, it.type, it.name, it.year, "", it.title) })
}

private fun contentsOf(q: Queue.Lists): Map<WFolder, List<Queue.Item>> {
    val infos = AccountLibrary.infos().filter { it.type == "movie" || it.type == "series" }
    val w = waits()
    return WFolder.entries.associateWith { f ->
        when {
            f == WFolder.NEXT -> q.folders[Queue.Folder.NEXT].orEmpty().map { i ->
                Queue.Item(i.id, i.type, i.name, i.year, nextStatus(i.id, w)?.detail ?: "checking…", i.titleId, i.show)
            }
            // Everything in the basket: "checking streams…" until its check is done, then what was found.
            f == WFolder.CHECKOUT -> q.folders[Queue.Folder.BASKET].orEmpty().map {
                val subs = CheckOut.subs(it.id, app.stremiolite.Languages.all.getOrElse(Shared.int("subLang", 1)) { app.stremiolite.Languages.all[1] })
                Queue.Item(it.id, it.type, it.name, it.year, if (NextStatus.of(it.id) == null) "checking streams…" else CheckOut.line(it.id) + (if (subs.isNotEmpty()) " · $subs" else ""), it.titleId)
            }
            // Continue watching, with whether what you'd play next plays (checked in the background).
            f == WFolder.CONTINUE -> q.folders[Queue.Folder.CONTINUE].orEmpty().map { i ->
                val s = MyQueue.continueKey(i)?.let { NextStatus.of(it) }
                val st = when {
                    s == null -> "checking…"
                    s.group == NextStatus.Group.READY -> "✓ plays" + (s.best.takeIf { it.isNotEmpty() }?.let { " · $it" } ?: "")
                    else -> NOT_PLAYING + s.detail
                }
                Queue.Item(i.id, i.type, i.name, i.year, listOf(i.line, st).filter { it.isNotEmpty() }.joinToString(" · "), i.titleId)
            }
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

/**
 * The Basket's lists and its heavier folder lines (Calendar, Waiting), built off the screen's
 * thread so stream checks landing one by one don't stall scrolling. Changes that arrive while a
 * build runs are folded into one more build. The first build (nothing to show yet) is done at once.
 */
object BasketModel {
    var all by mutableStateOf<Map<WFolder, List<Queue.Item>>?>(null)
        private set
    var lines by mutableStateOf<Map<WFolder, String>>(emptyMap())
        private set
    private var building = false
    private var again = false
    private var generation = 0

    private class Built(val all: Map<WFolder, List<Queue.Item>>, val lines: Map<WFolder, String>, val log: org.json.JSONObject? = null)

    private fun build(q: Queue.Lists): Built {
        val m = contents(q)
        val g = WaitingModel.groups(q)
        val shows = g.seasons.size + g.episodes.size
        val waiting = if (g.count == 0) "" else listOfNotNull(g.films.takeIf { it > 0 }?.let { "$it film" + if (it == 1) "" else "s" },
            shows.takeIf { it > 0 }?.let { "$it show" + if (it == 1) "" else "s" }).joinToString(" · ")
        // What changed since last time, for the shared log (Classic's Log): worked out here too.
        val log = runCatching { AlertsModel.logRecord(m) }.getOrNull()
        return Built(m, mapOf(WFolder.CALENDAR to CalendarModel.summaryNow(), WFolder.WAITING to waiting), log)
    }

    private fun apply(b: Built) {
        b.log?.let { AccountLibrary.put(Account.authKey, it) }
        lastAll = b.all
        ReleaseInfo.want(b.all.values.flatten())
        all = b.all
        lines = b.lines
    }

    /** The lists to show now: built at once the first time. */
    fun now(): Map<WFolder, List<Queue.Item>> = all ?: run {
        MyQueue.takeChecks()
        CalendarModel.prime()
        apply(app.stremiolite.Timings.time("· Basket lists (first)") { build(MyQueue.lists()) })
        all.orEmpty()
    }

    /** Something changed: build again in the background. */
    fun refresh() {
        if (all == null) { now(); return }
        if (building) { again = true; return }
        building = true
        // Read here, on the screen's thread: the library and the Calendar's setup.
        MyQueue.takeChecks()
        val q = MyQueue.lists()
        AccountLibrary.infos()
        CalendarModel.prime()
        val gen = generation
        ModernPlatform.async({ app.stremiolite.Timings.time("· Basket lists") { build(q) } }) { r ->
            building = false
            if (gen != generation) return@async
            // Very rarely a background read meets a change mid-way: then it's built here instead.
            apply(r.getOrElse { build(MyQueue.lists()) })
            if (again) { again = false; refresh() }
        }
    }

    /** For the Basket tab's count: new in Ready, plus Continue titles that don't play now. */
    fun needsYou(): Int {
        val a = all ?: return 0
        return a[WFolder.READY].orEmpty().count { ReadySeen.isNew(it.titleId) } +
            a[WFolder.CONTINUE].orEmpty().count { it.line.contains(NOT_PLAYING) && ContinueSeen.isNew(it.titleId) }
    }

    fun forget() { generation++; building = false; again = false; all = null; lines = emptyMap() }
}

/** The folder's status, as Classic shows it under each Watching line. */
private fun status(f: WFolder, items: List<Queue.Item>): String = when (f) {
    WFolder.CALENDAR -> CalendarModel.summary()
    WFolder.SHARED -> SharedModel.mine().size.let { n -> if (n == 0) "make a list or join one with a code" else "$n list" + (if (n == 1) "" else "s") + " · ${items.size} to watch" }
    WFolder.PINNED -> if (items.isEmpty()) "" else "${items.size}"
    WFolder.CONTINUE -> if (items.isEmpty()) "" else {
        val films = items.count { it.type == "movie" }
        val plays = items.count { it.line.contains("✓ plays") }
        val dead = items.count { it.line.contains(NOT_PLAYING) }
        listOfNotNull(dead.takeIf { it > 0 }?.let { "$it don't play now" }, "$films film" + (if (films == 1) "" else "s"), "${items.size - films} show" + (if (items.size - films == 1) "" else "s"),
            plays.takeIf { it > 0 }?.let { "$it play now" }).joinToString(" · ")
    }
    WFolder.READY -> if (items.isEmpty()) "" else "${items.size}"
    WFolder.WATCHED -> if (items.isEmpty()) "" else "${items.size}"
    WFolder.WAITING -> WaitingModel.groups(MyQueue.lists()).let { g ->
        val shows = g.seasons.size + g.episodes.size
        if (g.count == 0) "" else listOfNotNull(g.films.takeIf { it > 0 }?.let { "$it film" + if (it == 1) "" else "s" },
            shows.takeIf { it > 0 }?.let { "$it show" + if (it == 1) "" else "s" }).joinToString(" · ")
    }
    WFolder.CHECKOUT -> if (items.isEmpty()) "" else {
        val checking = items.count { NextStatus.of(it.id) == null }
        val ok = items.count { CheckOut.playable(it.id) }
        listOfNotNull(ok.takeIf { it > 0 }?.let { "$it play now" }, (items.size - checking - ok).takeIf { it > 0 }?.let { "$it to wait for" },
            checking.takeIf { it > 0 }?.let { "$it checking" }).joinToString(" · ")
    }
    WFolder.ALERTS -> listOfNotNull(AlertsModel.newCount().takeIf { it > 0 }?.let { "$it new to act on" }
        ?: AlertsModel.actCount().takeIf { it > 0 }?.let { "$it to act on" },
        AlertsModel.infoNew().takeIf { it > 0 }?.let { "$it for info" }).joinToString(" · ")
        .ifEmpty { if (items.isEmpty()) "" else "nothing new" }
    WFolder.ALL -> if (items.isEmpty()) "" else "${items.size} titles · " + ALL_PARTS.mapNotNull { p ->
        lastAll[p].orEmpty().size.takeIf { it > 0 }?.let { "$it ${p.title.lowercase()}" } }.joinToString(" · ")
    WFolder.NEXT -> if (items.isEmpty()) "" else {
        // As Classic: "2 ready · 1 on the way" once known.
        val w = waits()
        val ready = items.count { nextStatus(it.id, w)?.group == NextStatus.Group.READY }
        val known = items.count { nextStatus(it.id, w) != null }
        if (known < items.size && ready == 0) "${items.size}"
        else listOfNotNull("$ready ready", (items.size - ready).takeIf { it > 0 }?.let { "$it on the way" }).joinToString(" · ")
    }
    else -> if (items.isEmpty()) "" else "${items.size}"
}

/** The mark in front of a title in a list, as Classic's (● watched, ◐ watching, ♡ favourite, □ basket…). */
private fun markFor(f: WFolder, marks: Map<String, String>, i: Queue.Item): String = when (f) {
    WFolder.FAVOURITES -> marks[i.titleId] ?: Marks.FAVOURITE
    WFolder.WATCHED -> Marks.WATCHED
    WFolder.CHECKOUT -> Marks.BASKET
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
    val checked = QueueNav.checked
    val picks = ForYouModel.result
    LaunchedEffect(version) { ForYouModel.refresh() }
    // The basket's titles are checked (to Check Out) and Next watch's films too, while Watching is open.
    LaunchedEffect(version) { MyQueue.checkQueue { true }; MyQueue.checkContinue(); WatchlistSync.check() }
    LaunchedEffect(Unit) { WatchlistSync.check() }
    val wv = WaitingModel.version
    val rv = ReleaseInfo.version
    LaunchedEffect(Unit) { WaitingModel.load() }
    // The latest from your account whenever Basket is open (another device may have played or
    // moved something), and again every minute while it stays open.
    LaunchedEffect(Unit) {
        while (true) { Library.pull(force = true); kotlinx.coroutines.delay(60_000) }
    }
    val cv = CalendarModel.version
    val sv = SharedModel.version
    LaunchedEffect(Unit) { CalendarModel.summary(); SharedModel.refresh() }
    // Built in the background as things change (see BasketModel); shown at once from the last build.
    LaunchedEffect(version, checked, picks, wv, rv, cv, sv) { BasketModel.refresh() }
    val all = BasketModel.all ?: BasketModel.now()
    LaunchedEffect(Unit) { androidx.compose.runtime.withFrameNanos { }; Perf.openedOnce("Basket") }
    // What changed since last time goes to Alerts (moves, checks, dates).
    val open = QueueNav.folder
    BackHandler(enabled = open != null && !tv) { QueueNav.folder = null; QueueNav.note = "" }
    val pad = Space.side(tv)
    // Your own lists: those in their hours go to the top; the rest sit with Calendar and Favourites.
    @Suppress("UNUSED_VARIABLE") val lv = MyListsModel.version
    val myLists = MyListsModel.ordered()
    LaunchedEffect(Unit) {
        while (true) { MyListsModel.hour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY); kotlinx.coroutines.delay(60_000) }
    }
    val nowLists = myLists.filterIsInstance<MyListsModel.Entry.Mine>().filter { it.l.on(MyListsModel.hour) }
    val openList = MyListsModel.open
    // The stick has the phone's Basket too (one feed, in blocks), and Back closes a folder there as well.
    BackHandler(enabled = open != null && tv) { QueueNav.folder = null; QueueNav.note = "" }
    Box(Modifier.fillMaxSize()) {
        if (openList != null) {
            MyListScreen(openList, tv, pad, onOpen)
        } else if (open == null) {
            BasketHome(all, nowLists, myLists, pad, onOpen)
        } else {
            FolderList(open, all[open].orEmpty(), q.marks, tv, pad, onOpen)
        }
    }
}

@Composable
private fun FolderCard(f: WFolder, items: List<Queue.Item>, tv: Boolean, click: () -> Unit) {
    val ring = rememberFocus()
    val shape = RoundedCornerShape(12.dp)
    // Lit only for what you haven't looked at yet: opening the folder turns it off.
    @Suppress("UNUSED_VARIABLE") val sv = AlertsModel.seenAt + ReadySeen.version
    @Suppress("UNUSED_VARIABLE") val cs = ContinueSeen.version
    val lit = (f == WFolder.READY && items.any { ReadySeen.isNew(it.titleId) }) ||
        (f == WFolder.CONTINUE && items.any { it.line.contains(NOT_PLAYING) && ContinueSeen.isNew(it.titleId) }) ||
        // Checkout is the main step: it stands out while something in it is checked and waiting for your choice.
        (f == WFolder.CHECKOUT && items.any { NextStatus.of(it.id) != null })
    Column(
        Modifier.fillMaxWidth().focusLook(ring, shape, rest = if (lit) Ink.amber else Ink.line).clip(shape).background(if (lit) Ink.amberTint else Ink.raised)
            .clickable(onClick = click).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Glyph(f.icon, if (lit) Ink.amber else Ink.text, IconSize.big)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(f.title, fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.title, color = if (lit) Ink.amber else Ink.text)
                val st = BasketModel.lines[f] ?: status(f, items)
                if (st.isNotEmpty()) Text(st, fontFamily = Mono, fontSize = T.label, color = if (lit) Ink.amber else Ink.dim)
            }
            // How many, in the same place on every card.
            Text(if (items.isEmpty()) "›" else "${items.size} ›", fontFamily = Mono, fontWeight = FontWeight.Bold, fontSize = T.label,
                color = if (lit) Ink.amber else Ink.dim)
        }
        if (items.isNotEmpty()) {
            // The posters start under the name, lined up the same on every card.
            Row(Modifier.padding(start = IconSize.big + 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items.take(if (tv) 8 else 5).forEach { i -> SmallPoster(i.titleId, if (tv) 56.dp else 48.dp) }
            }
        }
    }
}

@Composable
internal fun SmallPoster(titleId: String, w: androidx.compose.ui.unit.Dp) {
    Box(Modifier.size(w, w * 1.5f).clip(RoundedCornerShape(6.dp)).background(Ink.line)) {
        PosterImage(titleId, "", Library.poster(titleId), Modifier.fillMaxSize())
    }
}

/** A folder as Classic's list: each title with its mark and details, and a small poster beside it. */
@Composable
private fun FolderList(
    f: WFolder, items: List<Queue.Item>, marks: Map<String, String>, tv: Boolean, pad: androidx.compose.ui.unit.Dp, onOpen: (Meta) -> Unit,
    spot: Spot? = null,
) {
    var acting by remember(f) { mutableStateOf<Queue.Item?>(null) }
    var choosing by remember(f) { mutableStateOf<Queue.Item?>(null) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var confirm by remember(f) { mutableStateOf(false) }
    var query by remember(f) { mutableStateOf("") }
    var stats by remember(f) { mutableStateOf(false) }
    val sort = QueueNav.sorts[f] ?: ListSort.YOURS
    var confirmShows by remember(f) { mutableStateOf(false) }
    @Suppress("UNUSED_VARIABLE") val wv = WaitingModel.version
    if (f == WFolder.WAITING) LaunchedEffect(f) { WaitingModel.load() }
    @Suppress("UNUSED_VARIABLE") val cv = CalendarModel.version
    if (f == WFolder.CALENDAR) LaunchedEffect(f) { CalendarModel.open() }
    val waitGroups = if (f == WFolder.WAITING) remember(Library.version, wv, QueueNav.checked) { WaitingModel.groups(MyQueue.lists()) } else null
    // Opening Alerts counts as seeing them (marked "new" until you leave).
    if (f == WFolder.ALERTS) androidx.compose.runtime.DisposableEffect(Unit) { AlertsModel.seen(); onDispose { AlertsModel.markSeen() } }
    // Ready: what's new is highlighted on this visit, and counts as seen once you leave.
    val readyBefore = remember(f) { if (f == WFolder.READY) ReadySeen.ids() else emptySet() }
    if (f == WFolder.READY) androidx.compose.runtime.DisposableEffect(Unit) { onDispose { ReadySeen.mark(items.map { it.titleId }) } }
    // Opening Continue watching checks any of its titles that are due (a failure after 30 minutes).
    if (f == WFolder.CONTINUE) androidx.compose.runtime.LaunchedEffect(Unit) {
        app.stremiolite.DebugLog.add("Opened Continue watching")
        MyQueue.checkContinue(explain = true)
    }
    // Continue watching: titles that don't play now count as seen once you've opened the folder.
    if (f == WFolder.CONTINUE) {
        val dead = items.filter { it.line.contains(NOT_PLAYING) }.map { it.titleId }
        androidx.compose.runtime.LaunchedEffect(dead) { ContinueSeen.mark(dead) }
    }

    val w = remember(Library.version, QueueNav.checked) { waits() }
    // Next watch, as Classic: what plays now first, then what's on its way (coming soon, waiting, still checking).
    val groups: List<Pair<String, List<Queue.Item>>> = when (f) {
        WFolder.NEXT -> {
            // Only what plays: anything else moves to Waiting for a stream once checked.
            val by = items.groupBy { nextStatus(it.id, w)?.group }
            listOfNotNull(
                by[NextStatus.Group.READY]?.let { "" to it },
                by[null]?.let { "Checking…" to it },
            )
        }
        // The overview: each part of the journey as a section.
        WFolder.ALERTS -> AlertsModel.groups()
        WFolder.ALL -> ALL_PARTS.map { it.title to lastAll[it].orEmpty() }.filter { it.second.isNotEmpty() }
        WFolder.CALENDAR -> CalendarModel.groups()
        WFolder.CONTINUE -> listOf("" to items.filter { i -> when (QueueNav.continueKind) { "movie" -> i.type == "movie"; "series" -> i.type != "movie"; else -> true } })
        WFolder.WATCHED -> listOf("" to items.filter { query.isBlank() || it.name.contains(query.trim(), ignoreCase = true) })
        WFolder.WAITING -> waitGroups!!.let { g ->
            when (if (tv) TvBasket.part else null) {
                "episodes" -> listOf("" to g.episodes)
                "better" -> listOf("" to g.better)
                "streams" -> listOf("" to g.stream.sortedBy { dateKey(it.line) })
                "seasons" -> listOf("" to g.seasons.sortedBy { dateKey(it.line) })
                else -> listOf(
                    "Films: waiting for a stream" to g.stream, "Films: waiting for a better version" to g.better,
                    "Shows: waiting for new episodes" to g.episodes, "Shows: waiting for a new season" to g.seasons,
                )
            }
        }
        else -> listOf("" to items)
    }.map { (h, l) -> h to MyQueue.frontFirst(sort.apply(l)) }.let { g -> if (f == WFolder.ALERTS || f == WFolder.CALENDAR || f == WFolder.WAITING) g else byKind(g) }
    LazyColumn(
        state = QueueNav.list(f),
        modifier = Modifier.fillMaxSize().then(if (tv) Modifier else Modifier.statusBarsPadding()),
        contentPadding = PaddingValues(start = pad, end = pad, top = Space.top(tv), bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item(key = "head") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val sorts = f != WFolder.CALENDAR && f != WFolder.ALERTS
                ScreenTop(f.title, tv, back = if (spot != null) null else ({ QueueNav.folder = null; QueueNav.note = "" }),

                    toolbar = if (f != WFolder.CONTINUE && !sorts) null else ({
                        if (f == WFolder.CONTINUE) {
                            val k = QueueNav.continueKind
                            ToolChip("Both", on = k == null) { QueueNav.pickKind(null) }
                            ToolChip("Films · ${items.count { it.type == "movie" }}", on = k == "movie", icon = Icons.Outlined.CameraRoll) { QueueNav.pickKind("movie") }
                            ToolChip("Shows · ${items.count { it.type != "movie" }}", on = k == "series", icon = Icons.Outlined.LiveTv) { QueueNav.pickKind("series") }
                        }
                        if (sorts) ToolChip("Sort: ${sort.label}") { QueueNav.sorts[f] = sort.next() }
                        if (f == WFolder.WAITING) ToolChip(if (MyQueue.checking) "Checking…" else "Check now") { MyQueue.checkNow() }
                        if (f == WFolder.CHECKOUT) ToolChip(if (WatchlistSync.running) "Checking…" else "Check watchlist") { WatchlistSync.check(force = true) }
                    }))
                if (f == WFolder.WAITING) {
                    val ready = MyQueue.lists().folders[Queue.Folder.READY].orEmpty().size
                    ListLine("Moved to Ready", (if (ready == 0) "none yet" else "$ready") + " ›", tv) { QueueNav.folder = WFolder.READY }
                    if (WaitingModel.showsLoading) Text("Checking the shows you follow…", fontFamily = Mono, fontSize = T.small, color = Ink.dim)
                }
                if (f == WFolder.WAITING && MyQueue.checkNote.isNotEmpty()) Text(MyQueue.checkNote, fontFamily = Mono, fontSize = T.small, color = Ink.amber)
                if (f == WFolder.CHECKOUT) WatchlistSync.line().takeIf { it.isNotEmpty() }?.let { Text(it, fontFamily = Mono, fontSize = T.small, color = Ink.dim) }
                if (QueueNav.note.isNotEmpty()) Text(QueueNav.note, fontFamily = Mono, fontSize = T.small, color = Ink.amber)
                when {
                    f.later.isNotEmpty() -> Text(f.later, fontFamily = Body, fontSize = T.body, color = Ink.dim)
                    f == WFolder.CALENDAR -> Text(CalendarModel.status(), fontFamily = Mono, fontSize = T.meta, color = Ink.dim)
                    f == WFolder.WAITING -> if (waitGroups!!.count == 0) Notice(WFolder.emptyNote(f))
                    items.isEmpty() -> Notice(WFolder.emptyNote(f))
                }
                if (f == WFolder.WATCHED) {
                    // Classic's "Search my history" and "Your stats", at the top of Watched.
                    androidx.compose.material3.OutlinedTextField(
                        value = query, onValueChange = { query = it }, singleLine = true,
                        label = { Text("Search my history") }, modifier = Modifier.fillMaxWidth(),
                        colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
                            focusedTextColor = Ink.text, unfocusedTextColor = Ink.text, focusedBorderColor = Ink.amber,
                            unfocusedBorderColor = Ink.line, focusedLabelColor = Ink.amber, unfocusedLabelColor = Ink.dim, cursorColor = Ink.amber,
                        ),
                    )
                    // Your stats now live in You › Your stats (and the Basket's Your profile).
                    if (false) {
                        val st = remember(Library.version) { WatchStats.compute(AccountLibrary.infos().filter { it.type != "other" }) }
                        st.lines.forEach { (k, v) -> StatLine(k, v) }
                        if (st.shows.isNotEmpty()) { Text("Most-watched shows", fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.body, color = Ink.text); st.shows.forEach { StatLine(it.name, it.detail) } }
                        if (st.films.isNotEmpty()) { Text("Films watched again", fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.body, color = Ink.text); st.films.forEach { StatLine(it.name, it.detail) } }
                    }
                }
            }
        }
        groups.forEach { (heading, list) ->
            if (heading.isNotEmpty()) item(key = "g$heading") {
                Column(Modifier.padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(Modifier.fillMaxWidth().height(1.dp).background(Ink.line))
                    Text(heading, fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.body, color = Ink.dim)
                }
            }
            items(list, key = { heading + "/" + it.id }) { i ->
            // Straight to its page: everything you can do with it is there.
            val hot = (f == WFolder.ALERTS && heading == "To act on" && i.line.startsWith("● ")) ||
                (f == WFolder.READY && i.titleId !in readyBefore)
            val firstId = groups.firstOrNull { it.second.isNotEmpty() }?.second?.first()?.id
            ListRow(markFor(f, marks, i), i, tv, hot = hot,
                modifier = spot?.let { Modifier.spotItem(it, i.id, first = i.id == firstId, screen = "basket", key = "basket:rows:" + f.name) } ?: Modifier,
                onMenu = if (tv) ({ acting = i }) else null, onMore = if (!tv && f != WFolder.ALERTS) ({ acting = i }) else null) {
                // On a TV, Check out's OK is the choice (the title page is one of them).
                if (tv && f == WFolder.CHECKOUT) choosing = i
                else onOpen(metaOfItem(i))
            }
            // Check Out: what it can be, from what was found (a TV asks in a panel instead).
            if (!tv && f == WFolder.CHECKOUT && NextStatus.of(i.id) != null) Row(Modifier.padding(start = 8.dp, bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                CheckOut.choices(i.type, i.id).forEach { c ->
                    Button(c.label, primary = c == CheckOut.Choice.NEXT) { MyQueue.choose(i, c) { QueueNav.note = it } }
                }
            }
            }
        }
        // Classic's "Clear …" at the end of the list, asked twice.
        val clear = when (f) {
            WFolder.CONTINUE -> "Clear Continue watching"
            WFolder.WATCHED -> "Clear watched"
            WFolder.FAVOURITES -> "Clear Favourites"
            WFolder.NEXT -> "Clear Next watch"
            WFolder.READY -> "Clear Ready"
            WFolder.CHECKOUT -> "Empty the basket"
            WFolder.ALERTS -> "Clear alerts"
            WFolder.PINNED -> "Unpin all"
            WFolder.WAITING -> "Stop waiting for all films"
            else -> null
        }
        val clearCount = if (f == WFolder.WAITING) waitGroups!!.films else items.size
        if (f == WFolder.WAITING && waitGroups!!.seasons.size + waitGroups.episodes.size > 0) item(key = "stopShows") {
            val n = waitGroups.seasons.size + waitGroups.episodes.size
            Column(Modifier.padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Button(if (confirmShows) "Yes, stop all $n" else "Stop following all shows", Modifier.fillMaxWidth(), primary = confirmShows) {
                    if (!confirmShows) { confirmShows = true; return@Button }
                    WaitingModel.stopShows(waitGroups); confirmShows = false; QueueNav.note = "Stopped following all shows"
                }
                if (confirmShows) Text("Stops all $n shows, on every device. Follow one again from its page.", fontFamily = Body, fontSize = T.meta, color = Ink.dim)
            }
        }
        if (clear != null && clearCount > 0) item(key = "clear") {
            Column(Modifier.padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Button(if (confirm) "Yes, all $clearCount" else clear, Modifier.fillMaxWidth(), primary = confirm) {
                    if (!confirm) { confirm = true; return@Button }
                    when (f) {
                        WFolder.CONTINUE -> MyQueue.clearContinue(items.map { it.id })
                        WFolder.WATCHED -> MyQueue.clearWatched(items.map { it.id })
                        WFolder.FAVOURITES -> MyQueue.clearFavourites(items)
                        WFolder.NEXT -> MyQueue.clearNext()
                        WFolder.READY -> items.forEach { MyQueue.removeWaiting(it.id) }
                        WFolder.CHECKOUT -> MyQueue.takeOut(items.map { it.id })
                        WFolder.ALERTS -> AlertsModel.clear()
                        WFolder.PINNED -> AccountLibrary.put(Account.authKey, app.stremiolite.NextWatch.record(AccountLibrary.raw(app.stremiolite.Pinned.ID), emptyList(), app.stremiolite.Pinned.ID))
                        WFolder.WAITING -> WaitingModel.stopFilms(waitGroups!!)
                        else -> {}
                    }
                    confirm = false
                    QueueNav.note = "Cleared"
                }
                if (confirm) Text(
                    when (f) {
                        WFolder.CONTINUE -> "Removes all ${items.size} from Continue watching on every device. Watched marks stay."
                        WFolder.WATCHED -> "Takes the watched marks off all ${items.size} (films, and every episode of the shows) on every device. Continue watching stays."
                        WFolder.FAVOURITES -> "Removes all ${items.size} from your Favourites on every device. History and watched marks stay."
                        WFolder.NEXT -> "Takes all ${items.size} off Next watch, on every device."
                        WFolder.READY -> "Dismisses all ${items.size} from Ready, on every device."
                        WFolder.CHECKOUT -> "Takes all ${items.size} out of the basket, on every device."
                        WFolder.PINNED -> "Unpins all ${items.size}, on every device. They stay where they are."
                        WFolder.ALERTS -> "Clears all ${items.size} alerts, on every device."
                        WFolder.WAITING -> "Stops waiting for all $clearCount films, on every device."
                        else -> "Takes all ${items.size} out, on every device. Whatever you chose for them (Next watch, Waiting) stays."
                    }, fontFamily = Body, fontSize = T.meta, color = Ink.dim,
                )
            }
        }
    }
    acting?.let { i -> ActionPanel(i.name, i.line, rowActions(f, i, onOpen)) { acting = null } }
    choosing?.let { i ->
        // The title after this one, so the remote goes straight on to it once you've chosen.
        val order = groups.flatMap { it.second }.map { it.id }
        val next = order.getOrNull(order.indexOf(i.id) + 1) ?: order.getOrNull(order.indexOf(i.id) - 1)
        val goOn: () -> Unit = {
            spot?.let { s ->
                if (next != null) s.id = next
                scope.launch { repeat(40) { androidx.compose.runtime.withFrameNanos { }; if (s.focus()) return@launch } }
            }
        }
        val checked = NextStatus.of(i.id) != null
        val choices = if (!checked) emptyList() else CheckOut.choices(i.type, i.id)
        val main = if (CheckOut.Choice.NEXT in choices) CheckOut.Choice.NEXT else choices.firstOrNull()
        ActionPanel(i.name, if (checked) i.line else "Still checking for streams…",
            choices.map { c -> Action(c.label, main = c == main) { MyQueue.choose(i, c) { QueueNav.note = it }; goOn() } } +
                Action("Open title page", main = main == null) { onOpen(metaOfItem(i)) },
        ) { choosing = null }
    }
}

/** A Basket title as the screens' title type. */
internal fun metaOfItem(i: Queue.Item) = Meta(i.titleId, i.type, i.name, i.year, "", "", emptyList(), "", poster = Library.poster(i.titleId))

/** What the Menu key offers on a Basket title: open it, pin it, and take it out of this folder. */
internal fun rowActions(f: WFolder, i: Queue.Item, onOpen: (Meta) -> Unit): List<Action> {
    val id = i.titleId.ifEmpty { i.id }
    val pinned = MyQueue.isPinned(id)
    val remove: (() -> Unit)? = when (f) {
        WFolder.CONTINUE -> ({ MyQueue.removeFromContinue(i.id) })
        WFolder.FAVOURITES -> ({ MyQueue.clearFavourites(listOf(i)) })
        WFolder.READY -> ({ MyQueue.removeWaiting(i.id) })
        WFolder.CHECKOUT -> ({ MyQueue.takeOut(listOf(i.id)) })
        WFolder.NEXT -> ({ if (MyQueue.inNext(i.id)) MyQueue.toggleNext(i.id, i.type, i.name, i.year) })
        // A film stops waiting; a show stops being followed.
        WFolder.WAITING -> if (i.type == "movie") ({ MyQueue.removeWaiting(i.id) }) else ({
            // A show can be waiting for its first stream too (New streams): off that list as well as unfollowed.
            MyQueue.removeWaiting(i.id)
            val rec = AccountLibrary.raw(app.stremiolite.Following.ID)?.let { runCatching { org.json.JSONObject(it) }.getOrNull() }
            AccountLibrary.put(Account.authKey, app.stremiolite.Following.unfollow(rec, i.titleId.ifEmpty { i.id }))
        })
        else -> null
    }
    return listOfNotNull(
        Action("Open", main = true) { onOpen(metaOfItem(i)) },
        Action(if (pinned) "Unpin" else "Pin to the top") {
            val now = MyQueue.togglePin(id, i.type, i.name, i.year)
            QueueNav.note = if (now) "${i.name}: pinned" else "${i.name}: unpinned"
        },
        Action(if (id in MyQueue.atFront()) "Stop keeping at the front" else "Keep at the front of its row") {
            val now = MyQueue.toggleFront(id, i.type, i.name, i.year)
            QueueNav.note = if (now) "${i.name}: kept first in its row" else "${i.name}: back in its place"
        },
        remove?.let { r ->
            val word = if (f == WFolder.WAITING) (if (i.type == "movie") "Stop waiting" else "Stop following") else "Remove from ${f.title}"
            Action(word) { r(); QueueNav.note = "${i.name}: " + word.lowercase().replace("remove from", "removed from") }
        },
    )
}

/** Each section split into Films and Shows ("Ready · Films"); a section of one kind keeps its name. */
internal fun byKind(groups: List<Pair<String, List<Queue.Item>>>): List<Pair<String, List<Queue.Item>>> = groups.flatMap { (h, l) ->
    val films = l.filter { it.type == "movie" }
    val shows = l.filter { it.type != "movie" }
    fun name(k: String) = if (h.isEmpty()) k else "$h · $k"
    when {
        l.isEmpty() -> emptyList()
        films.isEmpty() -> listOf((if (h.isEmpty()) "Shows" else h) to shows)
        shows.isEmpty() -> listOf((if (h.isEmpty()) "Films" else h) to films)
        else -> listOf(name("Films") to films, name("Shows") to shows)
    }
}

/**
 * A Basket title, lined up the same everywhere: small poster, name and year, its line (details,
 * status), film or show, then pinned or ⋯. On a phone ⋯ or a long press has its actions
 * ([onMore]); on a TV the Menu key does ([onMenu]).
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun ListRow(
    mark: String, i: Queue.Item, tv: Boolean, pin: String? = null, hot: Boolean = false,
    modifier: Modifier = Modifier, onMenu: (() -> Unit)? = null, onMore: (() -> Unit)? = null, click: () -> Unit,
) {
    val ring = rememberFocus()
    val shape = RoundedCornerShape(10.dp)
    Row(
        modifier.fillMaxWidth().then(if (onMenu != null) Modifier.onMenuKey(onMenu, click) else Modifier).focusLook(ring, shape, rest = if (hot) Ink.amber else Ink.line, restWidth = if (hot) 2.dp else 1.dp).clip(shape).background(if (ring.on) Ink.raised else if (hot) Ink.amber.copy(alpha = 0.10f) else Color.Transparent)
            .then(if (onMore != null) Modifier.combinedClickable(onClick = click, onLongClick = onMore) else Modifier.clickable(onClick = click))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SmallPoster(i.titleId, if (tv) 44.dp else 38.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Glyphs.forMark(mark)?.let { Glyph(it, Ink.amber, IconSize.inline) }
                Text(i.name + if (i.year.isNotEmpty()) " (${i.year})" else "", fontFamily = Body, fontWeight = FontWeight.SemiBold,
                    fontSize = T.body, color = Ink.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (i.line.isNotEmpty()) Text(i.line, fontFamily = Mono, fontSize = T.small, color = Ink.dim, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        // Film or show, on the right (out of the way of the status).
        when (i.type) {
            "movie" -> Glyph(Icons.Outlined.CameraRoll, Ink.dim, IconSize.inline)
            "series" -> Glyph(Icons.Outlined.LiveTv, Ink.dim, IconSize.inline)
        }
        if (MyQueue.isPinned(i.titleId.ifEmpty { i.id })) Glyph(Icons.Outlined.PushPin, Ink.amber, IconSize.inline)
        if (onMore != null) Box(
            Modifier.size(36.dp).clip(RoundedCornerShape(8.dp)).clickable(onClick = onMore),
            contentAlignment = Alignment.Center,
        ) { Glyph(Icons.Outlined.MoreHoriz, Ink.dim, IconSize.inline) }
        else if (pin != null) PinButton(pin, i)
        else if (!MyQueue.isPinned(i.titleId.ifEmpty { i.id })) Text("›", fontFamily = Mono, fontSize = T.meta, color = Ink.dim)
    }
}

/** Pin or unpin a title from any Basket list (amber when pinned). */
@Composable
private fun PinButton(id: String, i: Queue.Item) {
    @Suppress("UNUSED_VARIABLE") val v = Library.version
    val on = MyQueue.isPinned(id)
    val ring = rememberFocus()
    Box(
        Modifier.size(if (LocalTv.current) 44.dp else 34.dp).focusLook(ring, RoundedCornerShape(8.dp)).clip(RoundedCornerShape(8.dp))
            .clickable {
                val now = MyQueue.togglePin(id, i.type, i.name, i.year)
                QueueNav.note = if (now) "${i.name}: pinned" else "${i.name}: unpinned"
            },
        contentAlignment = Alignment.Center,
    ) { Glyph(Icons.Outlined.PushPin, if (on) Ink.amber else Ink.line, IconSize.inline) }
}


@Composable
private fun StatLine(label: String, value: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(label, fontFamily = Body, fontSize = T.label, color = Ink.dim, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(value, fontFamily = Body, fontSize = T.label, color = Ink.text)
    }
}


/**
 * Waiting as Classic's: films waiting for a stream (or not out yet), films waiting for a better
 * version, then the shows you follow, for a new season or for new episodes (with the next date).
 */
object WaitingModel {
    private val shows = java.util.concurrent.ConcurrentHashMap<String, app.stremiolite.Full>()
    var version by mutableStateOf(0)
        private set
    private var loading = false
    var showsLoading by mutableStateOf(false)
        private set

    fun record() = AccountLibrary.raw(app.stremiolite.Following.ID)?.let { runCatching { JSONObject(it) }.getOrNull() }

    /** The shows you follow (id to name), as Classic counts them. */
    fun followed(): List<Pair<String, String>> =
        app.stremiolite.Following.shows(AccountLibrary.infos(), record(), emptyList(), Shared.flag("autoFollow"))

    fun show(id: String) = shows[id]

    /** Each followed show's details (for its next episode), one at a time, kept for a day. */
    fun load() {
        if (loading) return
        val todo = followed().filter { shows[it.first] == null }
        if (todo.isEmpty()) return
        loading = true; showsLoading = true
        fun step(i: Int) {
            if (i >= todo.size) { loading = false; showsLoading = false; version++; return }
            ModernPlatform.async({ HomeModel.addonsNow().let { all -> TitleDetails.load(all, HomeModel.metaSource(all, "series", todo[i].first), "series", todo[i].first) } }) { r ->
                r.getOrNull()?.let { shows[todo[i].first] = it }
                version++
                step(i + 1)
            }
        }
        step(0)
    }

    class Groups(val stream: List<Queue.Item>, val better: List<Queue.Item>, val seasons: List<Queue.Item>, val episodes: List<Queue.Item>) {
        val films get() = stream.size + better.size
        val count get() = films + seasons.size + episodes.size
    }

    fun groups(q: Queue.Lists): Groups {
        val rec = record()
        val notOut = app.stremiolite.Following.films(rec)
        val waiting = q.waiting.filter { it.ready == 0L }
        val stream = waiting.filter { !it.better }.map { Queue.Item(it.id, it.type, it.name, it.year, notOut.firstOrNull { n -> n.id == it.id }?.note?.ifBlank { null } ?: "no stream yet", it.id) } +
            notOut.filter { n -> waiting.none { it.id == n.id } }.map { Queue.Item(it.id, "movie", it.name, it.year, it.note.ifBlank { "not out yet" }, it.id) }
        val better = waiting.filter { it.better }.map { Queue.Item(it.id, it.type, it.name, it.year, "have: " + it.have, it.id) }
        val (season, eps) = followed().mapNotNull { (id, name) ->
            val full = shows[id]
            // Date sorts go by the next episode's date for a show (none known: last).
            ReleaseInfo.next[id] = full?.let { app.stremiolite.Releases.upcoming(it, 3650).firstOrNull()?.released }
                ?.let { ComingSoon.day(it) }?.takeIf { it > 0 } ?: 0L
            if (full != null && app.stremiolite.Following.ended(full)) null
            else Queue.Item(id, "series", name, "", full?.let { app.stremiolite.Following.nextText(it) } ?: "checking…", id) to app.stremiolite.Following.mode(rec, id)
        }.partition { it.second == app.stremiolite.Following.SEASONS }
        // In the order you added them (Sort changes it).
        return Groups(stream.map { ReleaseInfo.withDate(it) }, better.map { ReleaseInfo.withDate(it) }, season.map { it.first }, eps.map { it.first })
    }

    fun stopFilms(g: Groups) {
        g.stream.forEach { MyQueue.removeWaiting(it.id) }
        g.better.forEach { MyQueue.removeWaiting(it.id) }
        val rec = record()
        val films = app.stremiolite.Following.films(rec).map { it.id }
        if (films.isNotEmpty()) AccountLibrary.put(Account.authKey, app.stremiolite.Following.unfollowFilms(rec, films))
    }

    fun stopShows(g: Groups) {
        var rec = record()
        (g.seasons + g.episodes).forEach { rec = app.stremiolite.Following.unfollow(rec, it.id) }
        rec?.let { AccountLibrary.put(Account.authKey, it) }
    }
}

/** Sort for any list: your order, name, newest or oldest. */
enum class ListSort(val label: String) { YOURS("Your order"), DUE("Due soonest"), NAME("Name A–Z"), NEWEST("Newest first"), OLDEST("Oldest first");
    fun next() = values()[(ordinal + 1) % values().size]
    fun apply(items: List<Queue.Item>): List<Queue.Item> = when (this) {
        YOURS -> items
        // By the date in each line ("S02E01 Fri 25 Dec", "out 17 Dec 2026"): nearest first, undated last.
        DUE -> items.sortedBy { dateKey(it.line) }
        NAME -> items.sortedBy { it.name.lowercase().removePrefix("the ") }
        // By release date (the year when that's all there is); titles with no date at all go last.
        NEWEST -> items.sortedByDescending { ReleaseInfo.date(it) }
        OLDEST -> items.sortedBy { ReleaseInfo.date(it).takeIf { d -> d > 0 } ?: Long.MAX_VALUE }
    }
}


/**
 * Release dates for the Basket's titles (from their details, fetched quietly once and kept), so
 * Newest / Oldest sort by the real date and Waiting's films can say when they came or come out.
 */
object ReleaseInfo {
    var version by mutableStateOf(0)
        private set
    private val days = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private val tried = java.util.Collections.newSetFromMap(java.util.concurrent.ConcurrentHashMap<String, Boolean>())
    private var loaded = false
    private var running = false
    private val queue = ArrayDeque<Pair<String, String>>()
    private val fmt = java.text.SimpleDateFormat("d MMM yyyy", java.util.Locale.UK).apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }

    private fun file() = HomeModel.dir?.let { java.io.File(it, "released.json") }

    private fun load() {
        if (loaded) return
        loaded = true
        runCatching { file()?.takeIf { it.exists() }?.readText()?.let { org.json.JSONObject(it) } }.getOrNull()?.let { o ->
            o.keys().forEach { k -> days[k] = o.optLong(k) }
        }
    }

    private fun idOf(i: Queue.Item) = i.titleId.ifEmpty { i.id }.substringBefore(':')

    /** Shows in Waiting: their next episode's day (0 = no date yet), which date sorts go by. */
    val next = java.util.concurrent.ConcurrentHashMap<String, Long>()

    /** The day it came (or comes) out, in ms; else 1 Jan of its year; else 0. */
    fun date(i: Queue.Item): Long {
        load()
        next[idOf(i)]?.let { return it }
        days[idOf(i)]?.takeIf { it > 0 }?.let { return it }
        val y = i.year.take(4).toIntOrNull() ?: Regex("""\((\d{4})""").find(i.name)?.groupValues?.get(1)?.toIntOrNull() ?: return 0
        return java.util.GregorianCalendar(java.util.TimeZone.getTimeZone("UTC")).apply { clear(); set(y, 0, 1) }.timeInMillis
    }

    /** Its release day if looked up (0 = it has none), null if not looked up yet. */
    fun known(id: String): Long? { load(); return days[id] }

    /** A Waiting film's line with its release date added, when known and not already there. */
    fun withDate(i: Queue.Item): Queue.Item {
        load()
        val d = days[idOf(i)]?.takeIf { it > 0 } ?: return i
        if (Regex("""\d{1,2} [A-Z][a-z]{2}""").containsMatchIn(i.line)) return i
        val word = if (d > System.currentTimeMillis()) "out " else "released "
        return Queue.Item(i.id, i.type, i.name, i.year, i.line + " · " + word + fmt.format(java.util.Date(d)), i.titleId, i.show)
    }

    /** Looks up the dates it doesn't have yet, one at a time, in the background. */
    fun want(items: List<Queue.Item>) {
        load()
        items.forEach { i ->
            val id = idOf(i)
            if (!id.startsWith("tt") || days.containsKey(id) || !tried.add(id)) return@forEach
            queue.addLast(id to (if (i.type == "series" || ':' in i.id) "series" else "movie"))
        }
        if (!running && queue.isNotEmpty()) next()
    }

    private fun next() {
        val (id, type) = queue.removeFirstOrNull() ?: run {
            running = false
            val o = org.json.JSONObject(); days.forEach { (k, v) -> o.put(k, v) }
            ModernPlatform.async({ file()?.writeText(o.toString()) }) {}
            version++
            return
        }
        running = true
        ModernPlatform.async({
            HomeModel.addonsNow().let { all -> TitleDetails.load(all, HomeModel.metaSource(all, type, id), type, id) }
        }) { r ->
            r.getOrNull()?.let { f -> days[id] = ComingSoon.day(f.releasedDay).takeIf { it > 0 } ?: 0L }
            next()
        }
    }
}


// ── Basket on a TV: two panes ─────────────────────────────────────────

/** What the right pane shows when it's a shared list (opened as its own page with OK). */
object TvBasket {
    var shared by mutableStateOf<String?>(null)
    /** Which part of Waiting the stick shows ("episodes", "better", "streams", "seasons"); null for all of it. */
    var part by mutableStateOf<String?>(null)
}

/** Whether a folder is lit: something in it you haven't seen yet (new in Ready, Continue titles that stopped playing). */
@Composable
private fun isLit(f: WFolder, items: List<Queue.Item>): Boolean {
    @Suppress("UNUSED_VARIABLE") val sv = ReadySeen.version + ContinueSeen.version
    return (f == WFolder.READY && items.any { ReadySeen.isNew(it.titleId) }) ||
        (f == WFolder.CONTINUE && items.any { it.line.contains(NOT_PLAYING) && ContinueSeen.isNew(it.titleId) })
}

/**
 * Basket on a TV, like a file manager: the folders (then Calendar, Watched, Favourites, then your
 * lists) down the left, and the titles of the one the remote is on down the right. Right goes in to
 * the titles, Left or Back comes back to the folders, Left again (or Back) opens the menu. It starts
 * on the lit folder (else Next watch), and comes back to where you were after a title page.
 */
@Composable
private fun BasketPanes(all: Map<WFolder, List<Queue.Item>>, marks: Map<String, String>, myLists: List<MyListsModel.Entry>, onOpen: (Meta) -> Unit) {
    val tv = true
    // Only folders with something in them (Calendar, Watched and Favourites always), All too.
    val split0 = shownFolders.indexOf(WFolder.CALENDAR)
    val journey = shownFolders.take(split0).filter { all[it].orEmpty().isNotEmpty() }
    val apart = shownFolders.drop(split0).filter { it == WFolder.CALENDAR || all[it].orEmpty().isNotEmpty() }
    val lit = journey.filter { it != WFolder.WAITING }.let { j -> j.firstOrNull { isLit(it, all[it].orEmpty()) } ?: WFolder.NEXT.takeIf { it in j } ?: j.firstOrNull() } ?: WFolder.CALENDAR
    val listId = MyListsModel.open
    val shared = TvBasket.shared
    val folder = QueueNav.folder ?: if (listId == null && shared == null) lit else null
    val folders = Spots.of("basket:folders")
    val part = TvBasket.part
    @Suppress("UNUSED_VARIABLE") val wv = WaitingModel.version
    LaunchedEffect(Unit) { WaitingModel.load() }
    val g = remember(Library.version, wv, QueueNav.checked) { WaitingModel.groups(MyQueue.lists()) }
    val rightKey = when {
        folder != null -> "basket:rows:" + folder.name + (if (folder == WFolder.WAITING) ":" + part.orEmpty() else "")
        listId != null -> "basket:list:" + listId
        else -> "basket:shared"
    }
    val rows = Spots.of(rightKey)
    var rightHas by remember { mutableStateOf(false) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    ComeBack("basket") { folders }
    BackHandler(enabled = rightHas) { folders.focus() }
    fun show(f: WFolder?, l: String?, sh: String?, p: String? = null) {
        if (TvBasket.part != p) TvBasket.part = p
        if (QueueNav.folder != f) QueueNav.folder = f
        if (MyListsModel.open != l) MyListsModel.open = l
        if (TvBasket.shared != sh) TvBasket.shared = sh
        QueueNav.note = ""
    }
    fun into(key: String) = scope.launch { repeat(20) { androidx.compose.runtime.withFrameNanos { }; if (Spots.of(key).focus()) return@launch } }
    fun line(key: String) = Modifier.spotItem(folders, key, first = key == "f:" + lit.name, screen = "basket", key = "basket:folders")

    Row(Modifier.fillMaxSize()) {
        Column(Modifier.width(320.dp).fillMaxHeight()) {
        GlideHost(Modifier.fillMaxWidth().weight(1f)) {
        LazyColumn(
            Modifier.fillMaxSize().spotGroup(folders),
            state = QueueNav.overview,
            contentPadding = PaddingValues(start = 32.dp, end = 12.dp, top = Space.top(tv), bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            item(key = "head") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Basket", fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.screen, color = Ink.text, modifier = Modifier.weight(1f))
                    RefreshAllLine(tv)
                }
            }
            item(key = "streamwarn") { StreamBanner(tv) }
            val split = shownFolders.indexOf(WFolder.CALENDAR)
            fun LazyListScope.folderLines(list: List<WFolder>) = items(list, key = { "f:" + it.name }) { f ->
                val its = all[f].orEmpty()
                PaneLine(f.icon, f.title, BasketModel.lines[f] ?: status(f, its), its.map { it.titleId }, isLit(f, its), f == folder,
                    line("f:" + f.name), onSelect = { show(f, null, null) }) { show(f, null, null); into("basket:rows:" + f.name) }
            }
            // The same blocks as the phone: what you're watching, what's next, what's on its way.
            fun block(title: String, fs: List<WFolder>) {
                val shown = fs.filter { it in journey || it in apart }
                if (shown.isEmpty()) return
                if (title.isNotEmpty()) item(key = "h:" + title) { PaneHeading(title) }
                folderLines(shown)
            }
            block("", listOf(WFolder.PINNED))
            block("Watching now", listOf(WFolder.CONTINUE))
            block("Up next", listOf(WFolder.NEXT, WFolder.READY, WFolder.CHECKOUT))
            // Waiting, in its parts: what's soon (new episodes, a better version), and what you'll wait for (Following).
            fun waitLine(key: String, icon: ImageVector, title: String, its: List<Queue.Item>) {
                if (its.isEmpty()) return
                item(key = "w:" + key) {
                    PaneLine(icon, title, "${its.size}", its.map { it.titleId }, false, folder == WFolder.WAITING && part == key,
                        line("w:" + key), onSelect = { show(WFolder.WAITING, null, null, key) }) {
                        show(WFolder.WAITING, null, null, key); into("basket:rows:WAITING:" + key)
                    }
                }
            }
            block("Coming soon", listOf(WFolder.CALENDAR))
            waitLine("episodes", Icons.Outlined.LiveTv, "New episodes", g.episodes)
            waitLine("better", Icons.Outlined.HighQuality, "Better versions", g.better)
            if (g.stream.isNotEmpty() || g.seasons.isNotEmpty()) item(key = "h:Following") { PaneHeading("Following") }
            waitLine("streams", Icons.Outlined.Movie, "New streams", g.stream)
            waitLine("seasons", Icons.Outlined.LiveTv, "Next seasons", g.seasons)
            item(key = "lists") { PaneHeading("Lists") }
            items(myLists, key = { "l:" + it.key }) { e ->
                when (e) {
                    is MyListsModel.Entry.Mine -> {
                        val its = MyListsModel.titles(e.l)
                        PaneLine(Icons.AutoMirrored.Outlined.PlaylistPlay, e.l.name, if (its.isEmpty()) "" else "${its.size}", its.map { it.id }, false,
                            listId == e.l.id, line("l:" + e.l.id), onSelect = { show(null, e.l.id, null) }) { show(null, e.l.id, null); into("basket:list:" + e.l.id) }
                    }
                    is MyListsModel.Entry.Shared -> {
                        val view = SharedModel.views[e.m.list]
                        PaneLine(Icons.Outlined.Groups, view?.name ?: e.m.name, view?.let { "${it.toWatch.size} to watch" } ?: "shared", emptyList(), false,
                            shared == e.m.list, line("s:" + e.m.list), onSelect = { show(null, null, e.m.list) }) { Pages.open(SharedListPage(e.m.list)) }
                    }
                }
            }
            item(key = "newlist") { NewListLine(tv) }
            block("Also yours", listOf(WFolder.ALL, WFolder.WATCHED, WFolder.FAVOURITES))
            // Alerts: what changed (new episodes, streams turning up), lit while some are new to act on.
            item(key = "f:ALERTS") {
                val n = AlertsModel.newCount()
                PaneLine(WFolder.ALERTS.icon, "Alerts", if (n > 0) "$n new" else "", emptyList(), n > 0, folder == WFolder.ALERTS,
                    line("f:ALERTS"), onSelect = { show(WFolder.ALERTS, null, null) }) { show(WFolder.ALERTS, null, null); into("basket:rows:ALERTS") }
            }
        }
        }
        }
        Box(Modifier.width(1.dp).fillMaxHeight().background(Ink.line))
        // Clear of the screen's right edge (TVs cut a little off each side).
        Box(Modifier.weight(1f).fillMaxHeight().padding(end = 24.dp).onFocusChanged { rightHas = it.hasFocus }.spotGroup(rows)) {
            when {
                folder != null -> FolderList(folder, all[folder].orEmpty(), marks, tv, 32.dp, onOpen, spot = rows)
                listId != null -> MyListScreen(listId, tv, 32.dp, onOpen, spot = rows)
                else -> Box(Modifier.padding(32.dp)) { Notice("Opens on its own page.") }
            }
        }
    }
}

@Composable
private fun PaneHeading(text: String) {
    Text(text.uppercase(), fontFamily = Mono, fontWeight = FontWeight.Bold, fontSize = T.small, color = Ink.amber, letterSpacing = 1.5.sp,
        modifier = Modifier.padding(start = 12.dp, top = 14.dp, bottom = 2.dp))
}

/**
 * A folder (or list) in the TV Basket's left pane: icon, name, its line, a few small posters.
 * The remote resting on it for a moment shows it on the right ([onSelect]); OK goes in ([onOk]).
 */
@Composable
private fun PaneLine(
    icon: ImageVector, title: String, status: String, posters: List<String>, lit: Boolean, shown: Boolean,
    modifier: Modifier, onSelect: () -> Unit, onOk: () -> Unit,
) {
    val ring = rememberFocus()
    val shape = RoundedCornerShape(12.dp)
    LaunchedEffect(ring.on) { if (ring.on) { kotlinx.coroutines.delay(150); onSelect() } }
    val tint = if (lit) Ink.amber else Ink.text
    Column(
        modifier.fillMaxWidth().focusLook(ring, shape, rest = if (lit) Ink.amber else Color.Transparent).clip(shape)
            .background(if (ring.on || shown) Ink.raised else if (lit) Ink.amberTint else Color.Transparent)
            .clickable(onClick = onOk).padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Glyph(icon, tint, IconSize.big)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.body, color = tint, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (status.isNotEmpty()) Text(status, fontFamily = Mono, fontSize = T.small, color = if (lit) Ink.amber else Ink.dim,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (shown) Text("›", fontFamily = Mono, fontSize = T.title, color = Ink.amber)
        }
        if (posters.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            posters.take(5).forEach { SmallPoster(it, 34.dp) }
        }
    }
}

// ── Basket on a phone: tonight's pick, then each folder with something in it as a row (Browse's way) ──

/** Tonight: the one title to watch now. Continue first, then Ready, then Next watch (what plays). */
private fun tonight(all: Map<WFolder, List<Queue.Item>>): Pair<WFolder, Queue.Item>? =
    all[WFolder.CONTINUE].orEmpty().firstOrNull { !it.line.contains(NOT_PLAYING) }?.let { WFolder.CONTINUE to it }
        ?: all[WFolder.READY].orEmpty().firstOrNull()?.let { WFolder.READY to it }
        ?: all[WFolder.NEXT].orEmpty().firstOrNull { NextStatus.of(it.id)?.group == NextStatus.Group.READY }?.let { WFolder.NEXT to it }

/** What a poster says in its corner, by folder: time left, plays, when it's out, still checking. */
private fun badgeFor(f: WFolder, i: Queue.Item): String = when (f) {
    WFolder.CONTINUE -> Library.info(i.titleId)?.let { x ->
        if (x.duration > 0 && x.offset > 1) ((x.duration - x.offset).coerceAtLeast(0) / 60_000).toInt().let { m -> (if (m >= 60) "${m / 60}h ${m % 60}m" else "${m}m") + " left" } else ""
    }.orEmpty()
    WFolder.READY -> "plays"
    WFolder.NEXT -> if (NextStatus.of(i.id)?.group == NextStatus.Group.READY) "plays" else ""
    WFolder.CHECKOUT -> when {
        NextStatus.of(i.id) == null -> "checking…"
        CheckOut.playable(i.id) -> "plays"
        else -> "no stream yet"
    }
    WFolder.WAITING -> waitBadge(i.line)
    else -> ""
}

/** A Waiting title's line, short enough for a poster: "out 17 Dec", "S06E01 · 8 Dec". */
private fun waitBadge(line: String): String {
    Regex("""out (\d{1,2} \w{3})""").find(line)?.let { return "out " + it.groupValues[1] }
    Regex("""(S\d+E\d+)\s+\w{3}\s+(\d{1,2} \w{3})""").find(line)?.let { return it.groupValues[1] + " · " + it.groupValues[2] }
    return line.substringBefore(" · ").take(16)
}

@Composable
internal fun BasketHome(
    all: Map<WFolder, List<Queue.Item>>, nowLists: List<MyListsModel.Entry.Mine>, myLists: List<MyListsModel.Entry>,
    pad: androidx.compose.ui.unit.Dp, onOpen: (Meta) -> Unit,
) {
    var acting by remember { mutableStateOf<Pair<WFolder, Queue.Item>?>(null) }
    var choosing by remember { mutableStateOf<Queue.Item?>(null) }
    @Suppress("UNUSED_VARIABLE") val wv = WaitingModel.version
    val g = remember(Library.version, wv, QueueNav.checked) { WaitingModel.groups(MyQueue.lists()) }
    val pick = tonight(all)
    val board = billboard(all)
    val tap: (WFolder) -> (Queue.Item) -> Unit = { f -> { i -> if (f == WFolder.CHECKOUT) choosing = i else onOpen(metaOfItem(i)) } }
    val hold: (WFolder) -> (Queue.Item) -> Unit = { f -> { i -> acting = f to i } }
    fun LazyListScope.shelf(key: String, title: String, icon: ImageVector, items: List<Queue.Item>, f: WFolder, badge: (Queue.Item) -> String = { badgeFor(f, it) }, open: () -> Unit) {
        if (items.isNotEmpty()) item(key = key) { ShelfRow(title, icon, items, pad, badge, open, tap(f), hold(f)) }
    }
    LazyColumn(
        Modifier.fillMaxSize().then(if (LocalTv.current) Modifier else Modifier.statusBarsPadding()),
        state = QueueNav.overview,
        contentPadding = PaddingValues(top = Space.top(LocalTv.current), bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        item(key = "head") {
            Column(Modifier.padding(horizontal = pad), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ScreenTop("Basket", LocalTv.current, actions = { RefreshAllLine(LocalTv.current) })
                StreamBanner(LocalTv.current)
                if (QueueNav.note.isNotEmpty()) Text(QueueNav.note, fontFamily = Mono, fontSize = T.small, color = Ink.amber)
                // What the number on the Basket icon counts.
                val need = BasketModel.needsYou()
                if (need > 0) {
                    val ready = all[WFolder.READY].orEmpty().count { ReadySeen.isNew(it.titleId) }
                    Text(listOfNotNull(ready.takeIf { it > 0 }?.let { "$it new in Ready" },
                        (need - ready).takeIf { it > 0 }?.let { "$it in Continue watching with no stream that plays now" }).joinToString(" · ") + " (the number on the Basket)",
                        fontFamily = Mono, fontSize = T.small, color = Ink.amber)
                }
            }
        }
        // Rotation (once you've given titles a tier): picks from your tiers for now; else the one thing to put on.
        // The billboard: Continue first, then the next watch, what's ready and coming back, Checkout, a trend and a pick, turning.
        if (board.isNotEmpty()) item(key = "billboard") { Billboard(board, pad, onOpen) }
        else if (pick != null) item(key = "tonight") { Tonight(pick.first, pick.second, pad, onOpen) }
        // The Taste lab's door: your trends, a pick, and the posters of what you've scored highest.
        item(key = "profile") { ProfileShelf(pad) }
        shelf("pinned", "Pinned", WFolder.PINNED.icon, all[WFolder.PINNED].orEmpty(), WFolder.PINNED) { QueueNav.folder = WFolder.PINNED }
        // Lists in their hours (Evening Movies at 9pm), once they have something in them.
        nowLists.forEach { e -> listShelf(e, pad, onOpen, now = true) }

        // What I'm watching right now.
        if (all[WFolder.CONTINUE].orEmpty().isNotEmpty()) item(key = "s-now") { SectionLabel("Watching now", pad) }
        shelf("continue", WFolder.CONTINUE.title, WFolder.CONTINUE.icon, all[WFolder.CONTINUE].orEmpty(), WFolder.CONTINUE) { QueueNav.folder = WFolder.CONTINUE }

        // What I could be watching right now.
        val upNext = listOf(WFolder.NEXT, WFolder.READY, WFolder.CHECKOUT).filter { all[it].orEmpty().isNotEmpty() }
        if (upNext.isNotEmpty()) item(key = "s-next") { SectionLabel("Up next", pad) }
        upNext.forEach { f -> shelf("f-" + f.name, f.title, f.icon, all[f].orEmpty(), f) { QueueNav.folder = f } }

        // Coming soon: the waits that end soon (new episodes, a better version), with the calendar.
        item(key = "s-soon") { SectionLabel("Coming soon", pad) }
        item(key = "calendar") { CalendarWidget(pad, onOpen) }
        shelf("episodes", "New episodes", Icons.Outlined.LiveTv, g.episodes, WFolder.WAITING) { QueueNav.folder = WFolder.WAITING }
        shelf("better", "Better versions", Icons.Outlined.HighQuality, g.better, WFolder.WAITING, badge = { "have: " + it.line.removePrefix("have: ").take(12) }) { QueueNav.folder = WFolder.WAITING }

        // Following: what you're keen on but will wait for (films not out to stream, new seasons), nearest first.
        val streams = g.stream.sortedBy { dateKey(it.line) }
        val seasons = g.seasons.sortedBy { dateKey(it.line) }
        val later = streams + seasons
        if (later.isNotEmpty()) {
            item(key = "s-follow") { SectionLabel("Following", pad) }
            shelf("streams", "New streams", Icons.Outlined.Movie, streams, WFolder.WAITING) { QueueNav.folder = WFolder.WAITING }
            shelf("seasons", "Next seasons", Icons.Outlined.LiveTv, seasons, WFolder.WAITING) { QueueNav.folder = WFolder.WAITING }
        }

        // Lists, each a row of posters (the ones with something in them).
        val rest = myLists.filter { e -> nowLists.none { it.key == e.key } }
        if (rest.isNotEmpty()) item(key = "s-lists") { SectionLabel("Lists", pad) }
        rest.forEach { e -> listShelf(e, pad, onOpen) }
        // The ready-made lists: your tiers, each a shelf (See all: the tier, with suggestions like it).
        app.stremiolite.Tiers.ALL.forEach { t ->
            val es = TiersModel.all().filter { it.tier == t }.reversed()
            if (es.isNotEmpty()) item(key = "tier-$t") {
                ShelfRow(app.stremiolite.Tiers.plural(t), androidx.compose.material.icons.Icons.Outlined.Category,
                    es.map { Queue.Item(it.id, it.type, it.name, "", "", it.id) }, pad, { "" },
                    { Pages.open(TierPage(t)) }, { onOpen(metaOfItem(it)) }, {})
            }
        }
        item(key = "newlist") { Box(Modifier.padding(horizontal = pad)) { NewListLine(false) } }

        // The rest, as icons: All, Watched, Favourites, Downloads.
        item(key = "icons") { BasketIcons(all, pad) }
    }
    acting?.let { (f, i) -> ActionPanel(i.name, i.line, rowActions(f, i, onOpen)) { acting = null } }
    choosing?.let { i ->
        val checked = NextStatus.of(i.id) != null
        val choices = if (!checked) emptyList() else CheckOut.choices(i.type, i.id)
        val main = if (CheckOut.Choice.NEXT in choices) CheckOut.Choice.NEXT else choices.firstOrNull()
        ActionPanel(i.name, if (checked) i.line else "Still checking for streams…",
            choices.map { c -> Action(c.label, main = c == main) { MyQueue.choose(i, c) { QueueNav.note = it } } } +
                Action("Open title page", main = main == null) { onOpen(metaOfItem(i)) },
        ) { choosing = null }
    }
}

/** A list as a row of posters (your own or a shared one); nothing when it's empty. */
private fun LazyListScope.listShelf(e: MyListsModel.Entry, pad: androidx.compose.ui.unit.Dp, onOpen: (Meta) -> Unit, now: Boolean = false) {
    when (e) {
        is MyListsModel.Entry.Mine -> item(key = "list-" + e.key) {
            @Suppress("UNUSED_VARIABLE") val lv = MyListsModel.version
            val items = MyListsModel.titles(e.l).map { Queue.Item(it.id, it.type, it.name, it.year, "", it.id) }
            // In its hours (and so at the top): framed, with its hours beside the name.
            if (items.isNotEmpty()) ShelfRow(e.l.name, Icons.Outlined.BookmarkBorder, items, pad, { "" }, { MyListsModel.open = e.l.id }, { onOpen(metaOfItem(it)) }, {},
                hours = if (now) e.l.hours else "")
        }
        is MyListsModel.Entry.Shared -> item(key = "list-" + e.key) {
            @Suppress("UNUSED_VARIABLE") val sv = SharedModel.version
            val view = SharedModel.views[e.m.list]
            val items = view?.toWatch.orEmpty().map { Queue.Item(it.title, it.type, it.name, it.year, "", it.title) }
            if (items.isNotEmpty()) ShelfRow(view?.name ?: e.m.name, Icons.Outlined.Groups, items, pad, { "" }, { Pages.open(SharedListPage(e.m.list)) }, { onOpen(metaOfItem(it)) }, {})
            else SharedListCard(e.m, false) { Pages.open(SharedListPage(e.m.list)) }
        }
    }
}

/** A quiet label over a block of the Basket ("WATCHING NOW", "UP NEXT"…). */
@Composable
private fun SectionLabel(text: String, pad: androidx.compose.ui.unit.Dp) {
    Text(text.uppercase(), fontFamily = Mono, fontWeight = FontWeight.Bold, fontSize = T.small, color = Ink.amber, letterSpacing = 1.5.sp,
        modifier = Modifier.padding(start = pad, end = pad, top = 8.dp))
}

/** For sorting Following by when: a date in the line ("out 17 Dec 2026", "S02E01 Fri 25 Dec"), else last. */
private fun dateKey(line: String): Long {
    val f = java.text.SimpleDateFormat("d MMM yyyy", java.util.Locale.UK)
    Regex("""(\d{1,2} \w{3} \d{4})""").find(line)?.let { m -> return runCatching { f.parse(m.value)!!.time }.getOrDefault(Long.MAX_VALUE) }
    Regex("""(\d{1,2} \w{3})""").find(line)?.let { m ->
        val now = java.util.Calendar.getInstance()
        val t = runCatching { f.parse(m.value + " " + now.get(java.util.Calendar.YEAR))!!.time }.getOrNull() ?: return Long.MAX_VALUE
        return if (t < now.timeInMillis - 86_400_000L * 60) t + 365L * 86_400_000L else t
    }
    return Long.MAX_VALUE
}

/**
 * The calendar at a glance: five weeks from this Monday, today outlined, days with something out
 * in amber. Tap a day for what's out; See all opens the Calendar.
 */
@Composable
private fun CalendarWidget(pad: androidx.compose.ui.unit.Dp, onOpen: (Meta) -> Unit) {
    @Suppress("UNUSED_VARIABLE") val cv = CalendarModel.version
    LaunchedEffect(Unit) { CalendarModel.summary() }
    val byDay = remember(cv) { CalendarModel.byDay() }
    val key = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US)
    val today = remember { key.format(java.util.Date()) }
    val start = remember {
        java.util.Calendar.getInstance().apply {
            firstDayOfWeek = java.util.Calendar.MONDAY
            set(java.util.Calendar.DAY_OF_WEEK, java.util.Calendar.MONDAY)
            if (key.format(time) > today) add(java.util.Calendar.DAY_OF_MONTH, -7)
        }
    }
    var picked by remember { mutableStateOf<String?>(null) }
    val shape = RoundedCornerShape(14.dp)
    Column(Modifier.padding(horizontal = pad).fillMaxWidth().clip(shape).background(Ink.raised).padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        // See all is its own stop for the remote (the whole line is the button on a phone).
        val ctv = LocalTv.current
        Row(Modifier.fillMaxWidth().then(if (ctv) Modifier else Modifier.clickable { QueueNav.folder = WFolder.CALENDAR }), verticalAlignment = Alignment.CenterVertically) {
            Glyph(WFolder.CALENDAR.icon, Ink.amber, IconSize.inline)
            Text("  Calendar", fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.body, color = Ink.text, modifier = Modifier.weight(1f))
            val allRing = rememberFocus()
            val chip = RoundedCornerShape(8.dp)
            Text("See all ›", fontFamily = Body, fontSize = T.meta, color = Ink.amber,
                modifier = if (!ctv) Modifier else Modifier.focusLook(allRing, chip).clip(chip)
                    .background(if (allRing.on) Ink.amberTint else Color.Transparent)
                    .clickable { QueueNav.folder = WFolder.CALENDAR }.padding(horizontal = 8.dp, vertical = 4.dp))
        }
        Row(Modifier.fillMaxWidth()) {
            listOf("M", "T", "W", "T", "F", "S", "S").forEach { d ->
                Text(d, fontFamily = Mono, fontSize = T.small, color = Ink.dim, textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.weight(1f))
            }
        }
        val c = start.clone() as java.util.Calendar
        repeat(5) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                repeat(7) {
                    val day = key.format(c.time)
                    val n = c.get(java.util.Calendar.DAY_OF_MONTH)
                    val has = byDay[day].orEmpty().isNotEmpty()
                    val isToday = day == today
                    val sel = picked == day
                    val cell = RoundedCornerShape(8.dp)
                    val dayRing = rememberFocus()
                    Box(
                        Modifier.weight(1f).height(36.dp).focusLook(dayRing, cell).clip(cell)
                            .background(if (sel) Ink.amber else if (has) Ink.amberTint else Color.Transparent)
                            .border(if (isToday) 1.5.dp else 0.dp, if (isToday) Ink.amber else Color.Transparent, cell)
                            .clickable(enabled = has) { picked = if (sel) null else day },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("$n", fontFamily = Mono, fontWeight = if (has) FontWeight.Bold else FontWeight.Normal, fontSize = T.label,
                            color = if (sel) Ink.onAmber else if (has) Ink.amber else if (day < today) Ink.dim.copy(alpha = 0.5f) else Ink.dim)
                    }
                    c.add(java.util.Calendar.DAY_OF_MONTH, 1)
                }
            }
        }
        picked?.let { d ->
            byDay[d].orEmpty().forEach { i ->
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable { onOpen(metaOfItem(i)) }.padding(vertical = 6.dp, horizontal = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    SmallPoster(i.titleId, 30.dp)
                    Column(Modifier.weight(1f)) {
                        Text(i.name, fontFamily = Body, fontWeight = FontWeight.SemiBold, fontSize = T.body, color = Ink.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(i.line, fontFamily = Mono, fontSize = T.small, color = Ink.dim, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

/** All, Watched, Favourites, Downloads and Alerts, as round icons with their word (their count on the circle; Alerts' new ones in amber). */
@Composable
private fun BasketIcons(all: Map<WFolder, List<Queue.Item>>, pad: androidx.compose.ui.unit.Dp) {
    @Suppress("UNUSED_VARIABLE") val ov = Offline.version
    val downloads = Offline.all().size
    @Suppress("UNUSED_VARIABLE") val av = AlertsModel.seenAt
    Row(Modifier.fillMaxWidth().padding(horizontal = pad, vertical = 6.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
        IconTile(WFolder.ALL.icon, "All", all[WFolder.ALL].orEmpty().size) { QueueNav.folder = WFolder.ALL }
        IconTile(WFolder.WATCHED.icon, "Watched", all[WFolder.WATCHED].orEmpty().size) { QueueNav.folder = WFolder.WATCHED }
        IconTile(WFolder.FAVOURITES.icon, "Favourites", all[WFolder.FAVOURITES].orEmpty().size) { QueueNav.folder = WFolder.FAVOURITES }
        IconTile(Icons.Outlined.Download, "Downloads", downloads) { Pages.open(DownloadPage.List) }
        IconTile(WFolder.ALERTS.icon, "Alerts", AlertsModel.newCount(), lit = true) { QueueNav.folder = WFolder.ALERTS }
    }
}

@Composable
private fun RowScope.IconTile(icon: ImageVector, label: String, count: Int, lit: Boolean = false, click: () -> Unit) {
    val shape = RoundedCornerShape(50)
    val ring = rememberFocus()
    Column(Modifier.weight(1f).focusLook(ring, RoundedCornerShape(12.dp)).clip(RoundedCornerShape(12.dp)).clickable(onClick = click).padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.size(56.dp)) {
            Box(Modifier.align(Alignment.Center).size(52.dp).clip(shape).border(1.dp, if (lit && count > 0) Ink.amber else Ink.line, shape), contentAlignment = Alignment.Center) {
                Glyph(icon, if (lit && count > 0) Ink.amber else Ink.text, IconSize.big)
            }
            if (count > 0) Text(if (count > 99) "99+" else "$count", fontFamily = Mono, fontWeight = FontWeight.Bold, fontSize = T.small,
                color = if (lit) Ink.onAmber else Ink.text, maxLines = 1,
                modifier = Modifier.align(Alignment.TopEnd).clip(RoundedCornerShape(50)).background(if (lit) Ink.amber else Ink.raised)
                    .border(1.dp, if (lit) Ink.amber else Ink.line, RoundedCornerShape(50)).padding(horizontal = 5.dp))
        }
        Text(label, fontFamily = Body, fontWeight = FontWeight.Medium, fontSize = T.small, color = Ink.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Tonight's pick, on a wide picture, with Play best on it (it opens the title and plays). */
/**
 * The Basket's banner, Picked for you: one title at a time on a wide picture, turning every 6 s, each the
 * first thread from something you've shown ("Because you loved MobLand", "Since you're into The
 * Gentlemen", "Not this one, but"), with the thread under its name. Left and Right turn it by hand;
 * Right past the last lights See more (above it, outside the banner, so nothing moves), OK opens what's
 * shown or Connected to what you watch.
 */
/** One slide of the Basket's billboard: a title (picture, name, line) or, with no id, a line of text (a trend). */
class Slide(val id: String, val type: String, val name: String, val label: String, val line: String, val open: (() -> Unit)? = null)

/** The billboard's slides, in order: the first of Continue, Next watch, Ready, Waiting and Checkout, then a trend and a pick. */
@Composable
private fun billboard(all: Map<WFolder, List<Queue.Item>>): List<Slide> {
    @Suppress("UNUSED_VARIABLE") val fv = FactsModel.version
    @Suppress("UNUSED_VARIABLE") val gv = GroupsModel.version
    // Only what's kept (worked out in the background): opening the Basket never waits for it.
    val blueAt = ProfileNew.result?.at
    LaunchedEffect(fv, gv, blueAt) { if (BlueLine.on) ProfileNew.ensure(); HabitsModel.refresh(); LabPicks.refresh(force = BlueLine.on && LabPicks.kept.isEmpty()) }
    val lines = HabitsModel.keptLines
    val pick = LabPicks.forNowKept
    LaunchedEffect(pick?.id) { pick?.let { runCatching { app.stremiolite.Events.offer(listOf(it.id)) } } }
    val trend = remember(lines.size) { lines.randomOrNull() }
    val out = ArrayList<Slide>()
    fun from(f: WFolder, label: String) { all[f].orEmpty().firstOrNull()?.let { i -> out += Slide(i.titleId, i.type, i.name, label, i.line) } }
    from(WFolder.CONTINUE, "CONTINUE WATCHING")
    from(WFolder.NEXT, "NEXT WATCH")
    from(WFolder.READY, "READY TO WATCH")
    from(WFolder.WAITING, "COMING BACK")
    from(WFolder.CHECKOUT, "IN CHECKOUT")
    if (trend != null) out += Slide("", "", trend.substringAfter(": ").substringBefore(" ("), "YOUR TRENDS", trend.substringBefore(": ")) { Pages.open(HabitsPage) }
    if (pick != null) out += Slide(pick.id, pick.type, pick.name, "A PICK FOR " + Habit.moment().uppercase(), LabPicks.why(pick.id) ?: "from your Taste lab")
    return out.distinctBy { it.id.ifEmpty { it.label } }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun Billboard(slides: List<Slide>, pad: androidx.compose.ui.unit.Dp, onOpen: (Meta) -> Unit) {
    val onTv = LocalTv.current
    var at by remember { mutableStateOf(0) }
    var held by remember { mutableStateOf(false) }
    // A swipe (phone) turns it by hand; it carries on by itself a little after.
    var touched by remember { mutableStateOf(0L) }
    LaunchedEffect(slides.size, held) {
        if (slides.size < 2 || held) return@LaunchedEffect
        // A TV turns it more slowly (each turn decodes a wide picture).
        while (true) {
            kotlinx.coroutines.delay(if (onTv) 10_000L else 6_000L)
            if (System.currentTimeMillis() - touched < 8_000L) continue
            at = (at + 1) % slides.size
        }
    }
    val shape = RoundedCornerShape(16.dp)
    val ring = rememberFocus()
    val s = slides.getOrNull(if (slides.isEmpty()) 0 else at % slides.size)
    // The picture changes only when the slide does (the list is made afresh as the Basket changes, and each
    // new copy of the same slide used to start the fade again: the flicker).
    val shownKey = s?.let { it.id.ifEmpty { it.label + it.name } }
    var moreLit by remember { mutableStateOf(false) }
    LaunchedEffect(ring.on) { if (!ring.on) moreLit = false }
    fun openShown() { s?.let { x -> x.open?.invoke() ?: onOpen(Meta(x.id, x.type, x.name, "", "", "", emptyList(), "", poster = Library.poster(x.id))) } }
    fun press() { if (moreLit || s == null) Pages.open(TasteLabPage) else openShown() }
    Column(Modifier.padding(horizontal = pad).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("ON THE BILLBOARD", fontFamily = Mono, fontSize = T.small, color = Ink.amber, modifier = Modifier.weight(1f))
            val litMore = moreLit && ring.on

        }
        Box(Modifier.fillMaxWidth().height(200.dp).focusLook(ring, shape).clip(shape).background(Ink.raised)
            .onPreviewKeyEvent { k ->
                if (k.type != androidx.compose.ui.input.key.KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (k.key) {
                    androidx.compose.ui.input.key.Key.DirectionLeft -> when {
                        moreLit -> { moreLit = false; true }
                        slides.size < 2 -> false
                        else -> { held = true; at = (at - 1 + slides.size) % slides.size; true }
                    }
                    androidx.compose.ui.input.key.Key.DirectionRight -> when {
                        moreLit -> true
                        slides.size < 2 || at == slides.size - 1 -> { held = true; true }
                        else -> { held = true; at = (at + 1) % slides.size; true }
                    }
                    else -> false
                }
            }
            .then(if (onTv || slides.size < 2) Modifier else Modifier.swipeSides(
                prev = { touched = System.currentTimeMillis(); at = (at - 1 + slides.size) % slides.size },
                next = { touched = System.currentTimeMillis(); at = (at + 1) % slides.size }))
            .combinedClickable(onClick = { press() }, onLongClick = { Pages.open(TasteLabPage) })) {
            androidx.compose.animation.Crossfade(shownKey, animationSpec = Motion.fade(900), label = "picked") { k ->
                val x = slides.firstOrNull { it.id.ifEmpty { it.label + it.name } == k }
                Box(Modifier.fillMaxSize()) {
                    if (x != null && x.id.isEmpty()) {
                        // A trend: words on the card.
                        Column(Modifier.align(Alignment.BottomStart).padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(x.label, fontFamily = Mono, fontSize = T.small, color = Ink.onAmber, modifier = Modifier.clip(RoundedCornerShape(4.dp)).background(Ink.amber).padding(horizontal = 6.dp, vertical = 2.dp))
                            Text(x.name, fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.heading, color = Ink.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(x.line, fontFamily = Mono, fontSize = T.small, color = Ink.dim, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    } else if (x != null) {
                        val wide = if (x.id.startsWith("tt")) "https://images.metahub.space/background/medium/${x.id}/img" else ""
                        if (wide.isNotEmpty()) coil.compose.AsyncImage(model = wide, contentDescription = null, contentScale = androidx.compose.ui.layout.ContentScale.Crop, modifier = Modifier.fillMaxSize())
                        else PosterImage(x.id, x.type, Library.poster(x.id), Modifier.fillMaxSize())
                        Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Brush.verticalGradient(0.3f to Color.Transparent, 1f to Ink.scrim)))
                        Column(Modifier.align(Alignment.BottomStart).padding(16.dp).padding(end = 90.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(x.label, fontFamily = Mono, fontSize = T.small, color = Ink.onAmber, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.clip(RoundedCornerShape(4.dp)).background(Ink.amber).padding(horizontal = 6.dp, vertical = 2.dp))
                            Text(x.name, fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.heading, color = Ink.onScrim, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (x.line.isNotEmpty()) Text(x.line, fontFamily = Mono, fontSize = T.small, color = Ink.onScrim, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    } else Column(Modifier.align(Alignment.Center).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(if (ThreadsModel.seeds().isEmpty()) "Nothing to go on yet" else "Finding what's connected to what you watch…",
                            fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.title, color = Ink.text)
                        if (ThreadsModel.seeds().isEmpty()) Text("Watch, follow or save a few things and picks appear here.", fontFamily = Body, fontSize = T.meta, color = Ink.dim)
                    }
                }
            }
            if (slides.size > 1) Row(Modifier.align(Alignment.BottomEnd).padding(16.dp), horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                slides.indices.forEach { i ->
                    val cur = i == at % slides.size && !moreLit
                    val w by androidx.compose.animation.core.animateDpAsState(if (cur) 18.dp else 6.dp, Motion.glide(300), label = "dot")
                    Box(Modifier.width(w).height(4.dp).clip(RoundedCornerShape(2.dp)).background(if (cur) Ink.amber else Ink.onScrim.copy(alpha = 0.5f)))
                }
            }
        }
    }
}

@Composable
private fun Tonight(f: WFolder, i: Queue.Item, pad: androidx.compose.ui.unit.Dp, onOpen: (Meta) -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    val meta = metaOfItem(i)
    val wide = if (i.titleId.startsWith("tt")) "https://images.metahub.space/background/medium/${i.titleId}/img" else ""
    val label = when (f) { WFolder.CONTINUE -> "CARRY ON"; WFolder.READY -> "READY"; else -> "NEXT WATCH" }
    val ring = rememberFocus()
    Box(Modifier.padding(horizontal = pad).fillMaxWidth().height(220.dp).focusLook(ring, shape).clip(shape).background(Ink.raised).clickable { onOpen(meta) }) {
        if (wide.isNotEmpty()) coil.compose.AsyncImage(model = wide, contentDescription = null, contentScale = androidx.compose.ui.layout.ContentScale.Crop, modifier = Modifier.fillMaxSize())
        else PosterImage(i.titleId, i.type, meta.poster, Modifier.fillMaxSize())
        Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Brush.verticalGradient(0.25f to Color.Transparent, 1f to Ink.scrim)))
        Column(Modifier.align(Alignment.BottomStart).padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(label, fontFamily = Mono, fontSize = T.small, color = Ink.onAmber,
                modifier = Modifier.clip(RoundedCornerShape(4.dp)).background(Ink.amber).padding(horizontal = 6.dp, vertical = 2.dp))
            Text(i.name, fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.heading, color = Ink.onScrim, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val line = badgeFor(f, i).ifEmpty { i.line.substringBefore(" · ") }
            if (line.isNotEmpty()) Text(line, fontFamily = Mono, fontSize = T.small, color = Ink.onScrim, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Button("Play best", primary = true, icon = Icons.Outlined.PlayArrow) { TitleAuto.play = i.titleId; onOpen(meta) }
        }
    }
}

/** A shelf: its name and count (tap for all of it), then its posters, each with its corner word. */
@Composable
private fun ShelfRow(
    title: String, icon: ImageVector, items: List<Queue.Item>, pad: androidx.compose.ui.unit.Dp, badge: (Queue.Item) -> String,
    open: () -> Unit, tap: (Queue.Item) -> Unit, hold: (Queue.Item) -> Unit,
    /** A list in its hours: "06:00–11:00" beside its name, and the shelf framed in amber. */
    hours: String = "",
) {
    val framed = hours.isNotEmpty()
    val outer = pad
    @Suppress("NAME_SHADOWING") val pad = if (framed) 12.dp else pad
    Column(Modifier.then(if (!framed) Modifier else Modifier.padding(horizontal = (outer - 12.dp).coerceAtLeast(0.dp))
        .border(1.5.dp, Ink.amber.copy(alpha = 0.55f), RoundedCornerShape(18.dp)).clip(RoundedCornerShape(18.dp)).padding(vertical = 12.dp)),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        val rt = LocalTv.current
        Row(Modifier.fillMaxWidth().then(if (rt) Modifier else Modifier.clickable(onClick = open)).padding(horizontal = pad), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            // Name and count take what they need; See all keeps to the right.
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Glyph(icon, Ink.amber, IconSize.inline)
                Text(title, fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.title, color = Ink.text, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false))
                Text("${items.size}", fontFamily = Mono, fontSize = T.meta, color = Ink.dim)
                if (framed) Text(hours, fontFamily = Mono, fontSize = T.small, color = Ink.onAmber, maxLines = 1,
                    modifier = Modifier.clip(RoundedCornerShape(4.dp)).background(Ink.amber).padding(horizontal = 6.dp, vertical = 2.dp))
            }
            if (!rt) Text("See all ›", fontFamily = Body, fontSize = T.meta, color = Ink.amber, maxLines = 1)
        }
        val tv = LocalTv.current
        val spot = Spots.of("basket:" + title)
        PinOnTv(tv, pad) {
            androidx.compose.foundation.lazy.LazyRow(Modifier.then(if (tv) Modifier.spotGroup(spot) else Modifier), state = QueueNav.row(title),
                contentPadding = PaddingValues(horizontal = pad), horizontalArrangement = Arrangement.spacedBy(if (tv) 14.dp else 10.dp)) {
                itemsIndexed(MyQueue.frontFirst(items).take(20), key = { _, it -> it.id }) { k, i ->
                    BasketPoster(i, badge(i), { tap(i) }, { hold(i) },
                        if (tv) Modifier.spotItem(spot, i.id, first = k == 0, screen = "basket", key = "basket:" + title) else Modifier)
                }
                // A TV opens the whole shelf from its end (a phone presses its heading).
                if (tv) item(key = "seeall") {
                    val ring = rememberFocus()
                    val sh = RoundedCornerShape(10.dp)
                    Box(Modifier.size(130.dp, 195.dp).focusLook(ring, sh, rest = Ink.line, grow = true).clip(sh)
                        .background(if (ring.on) Ink.raised else Ink.groundAt(0.6f)).clickable(onClick = open), contentAlignment = Alignment.Center) {
                        Text("See all ›", fontFamily = Body, fontWeight = FontWeight.Medium, fontSize = T.label, color = Ink.amber)
                    }
                }
            }
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun BasketPoster(i: Queue.Item, badge: String, click: () -> Unit, hold: () -> Unit, modifier: Modifier = Modifier) {
    val tv = LocalTv.current
    val w = if (tv) 130.dp else 110.dp
    val shape = RoundedCornerShape(10.dp)
    val ring = rememberFocus()
    val loud = badge == "plays" || badge == "checking…" || badge.endsWith("left")
    val prog = if (badge.endsWith("left")) Library.info(i.titleId)?.let { x -> if (x.duration > 0 && x.offset > 1) (x.offset.toFloat() / x.duration).coerceIn(0f, 1f) else null } else null
    Box(modifier.size(w, w * 1.5f).focusLook(ring, shape, grow = true).clip(shape).background(Ink.raised)
        .then(if (tv) Modifier.onMenuKey(hold, click).onPlayKey { MyQueue.toggleBasket(i.titleId.ifEmpty { i.id }, i.type, i.name, i.year); Say.it("${i.name}: Checkout") } else Modifier)
        .combinedClickable(onClick = click, onLongClick = hold)) {
        PosterImage(i.titleId, i.type, Library.poster(i.titleId), Modifier.fillMaxSize())
        if (badge.isNotEmpty()) Text(badge, fontFamily = Mono, fontSize = PosterTag.size, color = if (loud) Ink.onAmber else Ink.onScrim, maxLines = 1,
            modifier = Modifier.align(Alignment.TopStart).padding(6.dp).clip(RoundedCornerShape(4.dp)).background(if (loud) Ink.amber else Ink.scrim)
                .padding(horizontal = 5.dp, vertical = 2.dp))
        if (MyQueue.isPinned(i.titleId.ifEmpty { i.id })) Box(Modifier.align(Alignment.TopEnd).padding(6.dp).clip(RoundedCornerShape(50)).background(Ink.scrim).padding(3.dp)) {
            Glyph(Icons.Outlined.PushPin, Ink.amber, IconSize.tiny)
        }
        if (prog != null) Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(4.dp).background(Ink.scrim)) {
            Box(Modifier.fillMaxWidth(prog).height(4.dp).background(Ink.amber))
        }
        PosterStrip(i.titleId.ifEmpty { i.id }, i.type, i.year,
            app.stremiolite.TitleDetails.known(if (i.type == "movie") "movie" else "series", i.titleId.ifEmpty { i.id })?.rating.orEmpty(),
            Modifier.align(Alignment.BottomStart), lift = if (prog != null) 4.dp else 0.dp)
    }
}

/** A title to play as soon as its page has found what Play best would play (Basket's Tonight). */
object TitleAuto { var play: String? = null }
