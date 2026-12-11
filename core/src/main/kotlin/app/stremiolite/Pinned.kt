package app.stremiolite

/**
 * Pinned: the titles you're keeping the closest eye on, your priority list in the Basket. A title
 * stays in its own place too (Waiting, Check out…); this only marks it. Kept on the account
 * (same record shape as [NextWatch]) so every device has the same pins.
 */
object Pinned {
    const val ID = "stremiolite:pinned"
    fun parse(raw: String?) = NextWatch.parse(raw)
    fun ids(raw: String?): Set<String> = parse(raw).mapTo(LinkedHashSet()) { it.id }
    fun with(raw: String?, e: NextWatch.Entry) = NextWatch.record(raw, NextWatch.added(parse(raw), e), ID)
    fun without(raw: String?, id: String) = NextWatch.record(raw, NextWatch.removed(parse(raw), id), ID)
}

/**
 * Your watchlist row's titles already seen, so only ones added since go to the basket (and one
 * taken out of the basket doesn't come back). Kept on the account, so a title is added once
 * whichever device sees it first.
 */
object WatchlistSeen {
    const val ID = "stremiolite:watchlistseen"
    private const val KEEP = 1000

    fun ids(raw: String?): Set<String> = NextWatch.parse(raw).mapTo(LinkedHashSet()) { it.id }

    fun record(raw: String?, ids: Collection<String>) =
        NextWatch.record(raw, (ids(raw) + ids).toList().takeLast(KEEP).map { NextWatch.Entry(it, "", "", "") }, ID)

    /**
     * The watchlist titles to put in the basket now: new since last time, not already somewhere in
     * your queue or watched ([known]). The first time nothing is added (it only takes note).
     */
    fun toAdd(raw: String?, watchlist: List<Meta>, known: (String) -> Boolean): List<Meta> {
        if (raw == null) return emptyList()
        val seen = ids(raw)
        return watchlist.filter { it.id !in seen && !known(it.id) && (it.type == "movie" || it.type == "series") }.distinctBy { it.id }
    }
}

/**
 * Kept at the front: titles that stay first in whichever Basket row or folder they're in (a show you
 * follow among many new seasons), however many more are added. On the account, as [Pinned].
 */
object AtFront {
    const val ID = "stremiolite:front"
    fun ids(raw: String?): Set<String> = NextWatch.parse(raw).mapTo(LinkedHashSet()) { it.id }
    fun with(raw: String?, e: NextWatch.Entry) = NextWatch.record(raw, NextWatch.added(NextWatch.parse(raw), e), ID)
    fun without(raw: String?, id: String) = NextWatch.record(raw, NextWatch.removed(NextWatch.parse(raw), id), ID)
}
