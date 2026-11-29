package app.stremiolite

/**
 * Your queue, as every front-end shows it: Basket → Waiting → Ready → Next watch → Continue, plus
 * the mark each title gets in lists. Worked out from your account's records (the lists are kept
 * there, so every device sees the same queue) and your library's records.
 */
object Queue {
    class Lists(
        /** Put aside while browsing, to decide on later. */
        val basket: List<NextWatch.Entry>,
        /** Waiting for a stream, or for a better version (still current: not yet watched). */
        val waiting: List<WaitingList.Entry>,
        /** Films whose stream (or better version) has turned up, newest first, not yet lined up. */
        val ready: List<WaitingList.Entry>,
        /** Lined up to watch next, not yet started. */
        val next: List<NextWatch.Entry>,
        /** Each title's mark (see [Marks]). */
        val marks: Map<String, String>,
    )

    /**
     * [raw]: the account's record for an id (JSON text) or null; [infos]: the library's records.
     */
    fun read(raw: (String) -> String?, infos: List<LibraryItems.Info>): Lists {
        val byId = infos.associateBy { it.id }
        val continuing = infos.filter { it.continuing }.mapTo(HashSet()) { it.id }
        val watched = infos.filter { it.filmWatched }.mapTo(HashSet()) { it.id }
        val saved = infos.filter { it.inLibrary }.mapTo(HashSet()) { it.id }

        val waitAll = WaitingList.parse(raw(WaitingList.ID))
        val waiting = waitAll.filter { e ->
            val i = byId[e.id]
            !WaitRules.done(e.better, e.ready, e.id in continuing, e.id in watched, i?.let { maxOf(it.lastWatched, it.updated) } ?: 0)
        }
        // An episode lined up leaves once it's started; a film once it's started or watched.
        val next = NextWatch.stillNext(NextWatch.parse(raw(NextWatch.ID))) { id ->
            if (':' in id) {
                val show = byId[id.substringBeforeLast(':').substringBeforeLast(':')]
                show != null && show.videoId == id && show.offset > 1
            } else id in continuing || id in watched
        }
        val nextIds = next.mapTo(HashSet()) { it.id }
        val ready = waiting.filter { it.ready > 0 && it.id !in nextIds }.sortedByDescending { it.ready }
        val basket = Basket.parse(raw(Basket.ID))
        val basketIds = basket.mapTo(HashSet()) { it.id }
        val waits = waiting.associateBy { it.id }

        val marks = HashMap<String, String>()
        for (id in watched + continuing + saved + waits.keys + nextIds + basketIds) {
            val w = waits[id]
            Marks.pick(
                watched = id in watched, continuing = id in continuing,
                ready = w != null && w.ready > 0, better = w != null && w.better, waiting = w != null,
                library = id in saved, next = id in nextIds, basket = id in basketIds,
            )?.let { marks[id] = it }
        }
        return Lists(basket, waiting, ready, next, marks)
    }

    /** A plain word for a mark, for a badge on a poster. */
    fun word(mark: String?): String = when (mark) {
        Marks.WATCHED -> "✓ watched"
        Marks.CONTINUE -> "◐ watching"
        Marks.NEXT -> "► next"
        Marks.READY -> "✓ ready"
        Marks.BETTER -> "◇ better soon"
        Marks.WAITING -> "◷ waiting"
        Marks.BASKET -> "□ basket"
        Marks.FAVOURITE -> "♡"
        Marks.FOLLOWING -> "○ following"
        else -> ""
    }

    /** What a Waiting entry is waiting for, in a line. */
    fun waitingLine(e: WaitingList.Entry): String = when {
        e.better && e.ready > 0 -> "◇ better version found" + (e.found.takeIf { it.isNotBlank() }?.let { ": $it" } ?: "")
        e.better -> "◇ waiting for better than " + e.have.ifBlank { "what's out now" }
        e.ready > 0 -> "✓ a stream turned up" + (e.found.takeIf { it.isNotBlank() }?.let { ": $it" } ?: "")
        else -> "◷ waiting for a stream"
    }

    // ── Changes: the account record to send, given the one it has now ──

    fun withBasket(base: String?, e: NextWatch.Entry): org.json.JSONObject = Basket.record(base, NextWatch.added(Basket.parse(base), e))
    fun withoutBasket(base: String?, id: String): org.json.JSONObject = Basket.record(base, NextWatch.removed(Basket.parse(base), id))
    fun withNext(base: String?, e: NextWatch.Entry): org.json.JSONObject = NextWatch.record(base, NextWatch.added(NextWatch.parse(base), e))
    fun withoutNext(base: String?, id: String): org.json.JSONObject = NextWatch.record(base, NextWatch.removed(NextWatch.parse(base), id))
    fun withWaiting(base: String?, e: WaitingList.Entry): org.json.JSONObject = WaitingList.record(base, WaitingList.with(WaitingList.parse(base), e))
    fun withoutWaiting(base: String?, id: String): org.json.JSONObject = WaitingList.record(base, WaitingList.parse(base).filter { it.id != id })
}
