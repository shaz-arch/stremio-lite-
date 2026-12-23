package app.stremiolite

/**
 * What a remote does in the app's own player: jumping and going back, choosing a spot, skipping a
 * recap or intro, going on to the next episode. The same keys as Modern and the web player. No Android
 * here: the player passes keys and the time in, and does what [Film] asks.
 */
class PlayerRemote(private val film: Film, private val autoNext: Boolean) {
    interface Film {
        /** Where it is and how long it is (ms); a length of 0 when it isn't known (live TV). */
        val position: Long
        val length: Long
        /** Meant to be playing (not paused by you). */
        val playing: Boolean
        val started: Boolean
        val hasNext: Boolean
        fun jump(to: Long)
        fun play(on: Boolean)
        fun openPanel()
        fun saveMoment()
        fun note(text: String)
        fun close()
        /** On to the next episode; [done] when this one counts as watched. */
        fun next(done: Boolean)
        /** The end is near: have the next episode's streams ready. */
        fun nextSoon()
    }

    enum class Key { OK, LEFT, RIGHT, UP, DOWN, BACK, MENU, PLAY_PAUSE, PLAY, PAUSE, REWIND, FORWARD, NEXT, STOP }

    class Place(val at: Long, val saved: Long)

    /** Recaps, intros and credits, once they're known. */
    var segments: List<Skips.Seg> = emptyList()

    /** The spot a jump is heading for, before the film moves there. */
    var target: Long? = null; private set
    /** Choosing a spot: nothing moves until OK. */
    var choosing = false; private set
    var barShown = false; private set
    /** Where Back returns to after a big jump. */
    var undo: Long? = null; private set
    /** Places you've jumped away from, newest first. */
    var places: List<Place> = emptyList(); private set
    var skip: Skips.Seg? = null; private set
    /** "Next episode" is on screen; [countdown] is when it starts by itself (0: it waits for OK). */
    var offering = false; private set
    var countdown = 0L; private set
    /** The next episode was turned down with Back. */
    var declined = false; private set

    private var shownAt = 0L
    private var commitAt = 0L
    private var undoUntil = 0L
    private var backAt = 0L
    private var wasPlaying = false
    private var asked = false
    private val shut = HashSet<Long>()

    fun show(now: Long) { barShown = true; shownAt = now }
    fun hide() { barShown = false }

    fun key(k: Key, repeats: Int, now: Long) {
        when (k) {
            Key.OK -> ok(repeats, now)
            Key.LEFT -> move(-pace(repeats), now)
            Key.RIGHT -> move(pace(repeats), now)
            Key.REWIND -> move(-maxOf(30_000L, pace(repeats)), now)
            Key.FORWARD -> move(maxOf(30_000L, pace(repeats)), now)
            else -> if (repeats == 0) press(k, now)
        }
    }

    private fun press(k: Key, now: Long) {
        when (k) {
            Key.UP -> if (barShown && target == null && !choosing && film.length > 0) { choosing = true; target = film.position; show(now) } else show(now)
            Key.DOWN -> when {
                choosing -> stopChoosing()
                barShown -> film.openPanel()
                else -> show(now)
            }
            Key.MENU -> film.openPanel()
            Key.BACK -> back(now)
            Key.PLAY_PAUSE -> toggle(now)
            Key.PLAY -> { film.play(true); show(now) }
            Key.PAUSE -> { film.play(false); show(now) }
            Key.NEXT -> if (film.hasNext) next()
            Key.STOP -> film.close()
            else -> Unit
        }
    }

    /** 10 s a press; held, it speeds up. */
    private fun pace(repeats: Int) = if (repeats >= 30) 60_000L else if (repeats >= 10) 30_000L else 10_000L

    private fun ok(repeats: Int, now: Long) {
        if (repeats > 0) {
            // Held: a moment saved, with the film left as it was.
            if (repeats == HOLD && target == null && !offering && skip == null) { film.saveMoment(); film.play(wasPlaying) }
            return
        }
        wasPlaying = film.playing
        when {
            target != null -> { val chose = choosing; choosing = false; commit(now); if (chose) film.play(true) }
            offering -> next()
            skip != null -> skipNow(now)
            else -> toggle(now)
        }
    }

    private fun toggle(now: Long) { film.play(!film.playing); show(now) }

    private fun move(by: Long, now: Long) {
        val length = film.length
        if (length <= 0 || !film.started) { show(now); return }
        aim((target ?: film.position) + by, now)
    }

    /** Points at a spot (a finger on the bar does this too); it's gone to a moment after the last press. */
    fun aim(at: Long, now: Long) {
        val length = film.length
        if (length <= 0) return
        target = at.coerceIn(0L, (length - 1_000).coerceAtLeast(0))
        commitAt = now + SETTLE
        show(now)
    }

    /** Goes straight to a spot (a moment, a place you've been, the start). */
    fun goTo(at: Long, now: Long) { target = at.coerceAtLeast(0); choosing = false; commit(now) }

    private fun commit(now: Long) {
        val to = target ?: return
        target = null
        val from = film.position
        if (Math.abs(to - from) > 20_000) remember(from, now)
        go(to)
        show(now)
    }

    private fun remember(from: Long, now: Long) {
        undo = from
        undoUntil = now + UNDO
        places = (listOf(Place(from, now)) + places.filter { Math.abs(it.at - from) > 30_000 }).take(6)
    }

    private fun go(to: Long) { declined = false; endOffer(); film.jump(to) }

    fun skipNow(now: Long) {
        val s = skip ?: return
        shut += s.start
        skip = null
        undo = film.position
        undoUntil = now + UNDO
        go(s.end)
    }

    fun next() {
        if (!film.hasNext) return
        val length = film.length
        val end = endAt(length)
        // From a little before the credits on, moving on counts as having watched it.
        val done = offering || (length > 0 && film.position >= end - minOf(480_000L, (end * 0.15).toLong()))
        film.next(done)
    }

    /** Back: undoes the last thing first, and closes the player on a second press. */
    private fun back(now: Long) {
        val to = undo
        when {
            target != null -> stopChoosing()
            // The first Back stops the count; the offer stays (without it) until the episode ends.
            offering && !declined -> { declined = true; countdown = 0 }
            to != null -> { undo = null; go(to); show(now) }
            !film.started || now - backAt < 2_500 -> film.close()
            else -> { backAt = now; film.note("press Back again to close"); show(now) }
        }
    }

    private fun stopChoosing() { choosing = false; target = null }
    private fun endOffer() { offering = false; countdown = 0 }
    private fun endAt(length: Long) = Skips.creditsAt(segments)?.takeIf { it < length } ?: (length - 25_000)

    /** Call a few times a second. */
    fun tick(now: Long) {
        if (target != null && !choosing && now >= commitAt) commit(now)
        if (undo != null && now > undoUntil) undo = null
        val playing = film.playing
        if (barShown && film.started && playing && target == null && !choosing && now - shownAt > 4_500) barShown = false
        if (!film.started) return
        val at = film.position
        skip = Skips.skipAt(segments, at)?.takeIf { it.start !in shut }
        val length = film.length
        // Short things (clips, trailers) have no "next".
        if (!film.hasNext || length < 300_000) { endOffer(); return }
        val inEnd = at >= endAt(length)
        if (!inEnd) { endOffer(); return }
        if (!asked) { asked = true; film.nextSoon() }
        offering = true
        if (declined) { countdown = 0; return }
        if (!playing) countdown = 0
        else if (autoNext && countdown == 0L) countdown = now + 10_000
        if (countdown > 0 && now >= countdown) { film.next(true) }
    }

    companion object {
        /** Repeats of a held OK before it saves a moment (about a second on a Fire TV remote). */
        const val HOLD = 8
        private const val SETTLE = 700L
        private const val UNDO = 12_000L

        /** How much video to keep loaded (bytes), for a device that allows an app [heapMb] MB of memory. */
        fun bufferBytes(heapMb: Int): Int = (heapMb / 4).coerceIn(12, 64) * 1024 * 1024
    }
}
