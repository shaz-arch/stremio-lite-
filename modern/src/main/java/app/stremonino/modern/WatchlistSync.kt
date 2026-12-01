package app.stremonino.modern

import app.stremiolite.AccountLibrary
import app.stremiolite.Basket
import app.stremiolite.CataloguePages
import app.stremiolite.Meta
import app.stremiolite.NextWatch
import app.stremiolite.Queue
import app.stremiolite.WaitingList
import app.stremiolite.WatchlistSeen

/**
 * Your watchlist row (the MDBList Watchlist in Browse, or any row named "watchlist"): what you add
 * to it anywhere goes into the basket, so it's checked in the background and waiting in Check out
 * when you get home. Checked when the app loads and when Basket opens (at most every 10 minutes).
 * The first time it only takes note of what's there; after that, new titles go in (once each).
 */
object WatchlistSync {
    private var last = 0L
    private var running = false

    fun check(force: Boolean = false) {
        val key = Account.authKey ?: return
        if (running || (!force && System.currentTimeMillis() - last < 10 * 60_000L)) return
        if (Kids.locked()) return
        running = true
        last = System.currentTimeMillis()
        ModernPlatform.async({
            HomeModel.addonsNow().flatMap { a -> a.catalogs.filter { app.stremiolite.Folders.isPersonal(it) && (it.type == "movie" || it.type == "series") && it.required.isEmpty() }.map { a to it } }
                .flatMap { (a, c) -> runCatching { CataloguePages.page(a, c, 0) }.getOrDefault(emptyList()) }
        }) { r ->
            running = false
            val list = r.getOrNull()?.takeIf { it.isNotEmpty() } ?: return@async
            val raw = AccountLibrary.raw(WatchlistSeen.ID)
            val q = MyQueue.lists()
            val inQueue = (q.folders.values.flatten().map { it.titleId } + WaitingList.parse(AccountLibrary.raw(WaitingList.ID)).map { it.id }).toSet()
            val add = WatchlistSeen.toAdd(raw, list) { id -> id in inQueue || Library.info(id)?.let { it.filmWatched || it.continuing || it.timesWatched > 0 } == true }
            add.forEach { m ->
                AccountLibrary.put(key, Queue.withBasket(AccountLibrary.raw(Basket.ID), NextWatch.Entry(m.id, m.type, m.name, m.year)))
                AlertsModel.add("watchlist", m.id, m.type, m.name, "added from your watchlist: in Check out")
            }
            AccountLibrary.put(key, WatchlistSeen.record(raw, list.map { it.id }))
            if (add.isNotEmpty()) MyQueue.checkQueue { true }
        }
    }
}
