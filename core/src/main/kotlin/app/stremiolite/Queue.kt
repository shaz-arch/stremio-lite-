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
        /** Films and shows stopped part-way (or with a next episode), most recent first. */
        val continuing: List<LibraryItems.Info> = emptyList(),
    ) {
        /**
         * The queue as folders, by Classic's rules: each list holds what you put in it (a title can be
         * in the basket and waiting at once; the basket keeps it until you take it out). Ready leaves
         * out what's lined up in Next watch, and Waiting what's already turned up (it's in Ready).
         */
        val folders: Map<Folder, List<Item>> by lazy {
            fun <T> take(list: List<T>, key: (T) -> String, item: (T) -> Item) = list.distinctBy(key).map(item)
            val out = LinkedHashMap<Folder, List<Item>>()
            out[Folder.CONTINUE] = take(continuing, { it.id }) { Item(it.id, it.type, it.name, "", continueLine(it), it.id) }
            out[Folder.NEXT] = take(next, { if (it.isEpisode) it.show else it.id }) {
                Item(it.id, if (it.isEpisode) "series" else it.type, it.name, it.year, if (it.isEpisode) "episode lined up" else "lined up",
                    if (it.isEpisode) it.show else it.id, it.show)
            }
            out[Folder.READY] = take(ready, { it.id }) { Item(it.id, it.type, it.name, it.year, waitingLine(it), it.id) }
            out[Folder.WAITING] = take(waiting.filter { it.ready == 0L }, { it.id }) { Item(it.id, it.type, it.name, it.year, waitingLine(it), it.id) }
            out[Folder.BASKET] = take(basket, { it.id }) { Item(it.id, it.type, it.name, it.year, "to decide on", it.id) }
            out
        }
    }

    enum class Folder(val title: String, val about: String) {
        READY("Ready", "a stream turned up"),
        NEXT("Next watch", "lined up to watch"),
        CONTINUE("Continue", "stopped part-way"),
        WAITING("Waiting", "for a stream or a better version"),
        BASKET("Basket", "put aside to decide on"),
    }

    /** One title in a folder. [titleId]: the film or show (for an episode lined up, its show). */
    class Item(val id: String, val type: String, val name: String, val year: String, val line: String, val titleId: String, val show: String = "")

    /** "S01E02 · 12:09 left", "Next: S01E08", or "58:12 left". */
    fun continueLine(i: LibraryItems.Info): String {
        val ep = WatchState.label(i.videoId)
        return when {
            i.upNext -> if (ep.isNotEmpty()) "Next: $ep" else "Next episode"
            i.duration > 0 && i.offset > 0 -> (if (ep.isNotEmpty()) "$ep · " else "") + PlayOutcome.clock((i.duration - i.offset).coerceAtLeast(0)) + " left"
            else -> ep
        }
    }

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
        val going = infos.filter { it.continuing && (it.type == "movie" || it.type == "series") }
            .sortedByDescending { maxOf(it.lastWatched, it.updated) }
        return Lists(basket, waiting, ready, next, marks, going)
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

    /**
     * Dismissing a title from the queue: it leaves every list it's on (Waiting, Basket, Next watch).
     * [raw] reads the account's record for a list; returns the records to send (only the lists it was on).
     */
    fun dismissed(raw: (String) -> String?, id: String): List<org.json.JSONObject> {
        val out = ArrayList<org.json.JSONObject>()
        if (WaitingList.parse(raw(WaitingList.ID)).any { it.id == id }) out += withoutWaiting(raw(WaitingList.ID), id)
        if (Basket.parse(raw(Basket.ID)).any { it.id == id }) out += withoutBasket(raw(Basket.ID), id)
        if (NextWatch.parse(raw(NextWatch.ID)).any { it.id == id }) out += withoutNext(raw(NextWatch.ID), id)
        return out
    }
}
