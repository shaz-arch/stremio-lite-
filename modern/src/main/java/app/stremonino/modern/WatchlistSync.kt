package app.stremonino.modern

import app.stremiolite.AccountLibrary
import app.stremiolite.Basket
import app.stremiolite.CataloguePages
import app.stremiolite.Meta
import app.stremiolite.NextWatch
import app.stremiolite.Queue
import app.stremiolite.WaitingList
import app.stremiolite.WatchlistSeen
import app.stremiolite.Http
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

/**
 * Your watchlist row (the MDBList Watchlist in Browse, or any row named "watchlist"): what you add
 * to it anywhere goes into the basket, so it's checked in the background and waiting in Check out
 * when you get home. Checked when the app loads and when Basket opens (at most every 10 minutes).
 * The first time it only takes note of what's there; after that, new titles go in (once each).
 */
object WatchlistSync {
    private var last = 0L
    var running by androidx.compose.runtime.mutableStateOf(false)
        private set
    /** What the last check did, for Check out ("checked 2 min ago · 1 added"). */
    var status by androidx.compose.runtime.mutableStateOf("")
        private set
    private var at = 0L

    fun line(): String = if (status.isEmpty()) "" else status + if (at > 0) " · " + ago(System.currentTimeMillis() - at) else ""
    private fun ago(ms: Long) = when { ms < 90_000 -> "just now"; ms < 3_600_000 -> "${ms / 60_000} min ago"; else -> "${ms / 3_600_000} h ago" }

    /** At most every 2 minutes unless [force] (Check watchlist now). */
    fun check(force: Boolean = false) {
        val key = Account.authKey ?: return
        if (running || (!force && System.currentTimeMillis() - last < 2 * 60_000L)) return
        if (Kids.locked()) return
        running = true
        last = System.currentTimeMillis()
        ModernPlatform.async({
            // Your watchlist rows, of any kind: AIOMetadata can serve one row with films and shows together.
            val rows = app.stremiolite.Folders.rowAddons(HomeModel.addonsNow()).filter { !it.isLocal }
                .flatMap { a -> a.catalogs.filter { app.stremiolite.Folders.isPersonal(it) && app.stremiolite.Folders.openable(it) }.map { a to it } }
            rows.size to rows.flatMap { (a, c) -> runCatching { CataloguePages.page(a, c, 0) }.getOrDefault(emptyList()) }
                .filter { it.type == "movie" || it.type == "series" }
        }) { r ->
            running = false
            at = System.currentTimeMillis()
            val (rows, list) = r.getOrNull() ?: run { status = "Watchlist: couldn't read it (" + Http.describe(r.exceptionOrNull()!!) + ")"; return@async }
            if (rows == 0) { status = "Watchlist: no watchlist row in your add-ons"; return@async }
            val raw = AccountLibrary.raw(WatchlistSeen.ID)
            val q = MyQueue.lists()
            val inQueue = (q.folders.values.flatten().map { it.titleId } + WaitingList.parse(AccountLibrary.raw(WaitingList.ID)).map { it.id }).toSet()
            val add = WatchlistSeen.toAdd(raw, list) { id -> id in inQueue || Library.info(id)?.let { it.filmWatched || it.continuing || it.timesWatched > 0 } == true }
            add.forEach { m ->
                AccountLibrary.put(key, Queue.withBasket(AccountLibrary.raw(Basket.ID), NextWatch.Entry(m.id, m.type, m.name, m.year)))
                AlertsModel.add("watchlist", m.id, m.type, m.name, "added from your watchlist: in Check out")
            }
            AccountLibrary.put(key, WatchlistSeen.record(raw, list.map { it.id }))
            status = when {
                raw == null -> "Watchlist: first look, ${list.size} titles noted; what you add from now goes to Check out"
                add.isEmpty() -> "Watchlist: nothing new"
                else -> "Watchlist: added " + add.joinToString(", ") { it.name }
            }
            if (add.isNotEmpty()) MyQueue.checkQueue { true }
        }
    }
}
