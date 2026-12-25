package app.stremiolite

import java.io.File

/**
 * Where the film in the app's own player has got to, kept in a small file as it plays.
 *
 * A player hands its place back only when it closes itself. Leave with Home and open the app again from its
 * icon, and Android closes the player for you with an empty result; or the app is shut down behind you, and
 * there's no result at all. Either way the place is here, and the play is filed from it.
 */
object PlayPlace {
    /**
     * [at] and [length] in ms, [at] -1 until the picture has shown; [ended]: played to its end; [time]: when it
     * was noted; [filed]: already on the account (the place only, not as watched).
     */
    class Place(val video: String, val at: Long, val length: Long, val ended: Boolean, val time: Long, val filed: Boolean) {
        val shown get() = at >= 0
    }

    private var file: File? = null
    private val lock = Any()
    /** Goes up with every play, so a note still on its way for the last one is dropped. */
    @Volatile private var round = 0
    /** The app's own player is open. */
    @Volatile var playing = false

    /** [who]: the profile in use. A place kept in one profile isn't seen from another. */
    fun init(dir: File, who: () -> String) { file = File(dir, "play_place"); this.who = who }
    private var who: () -> String = { "" }

    /** The app's own player is about to open for [video]. */
    fun begin(video: String) = synchronized(lock) { round++; write(Place(video, -1, 0, false, System.currentTimeMillis(), false)) }

    /** Nothing to keep: another player is opening, or the play has been filed. */
    fun clear() { synchronized(lock) { round++; file?.delete() } }

    /** Where it is now. [now]: before this returns (leaving); otherwise written off the screen's thread. */
    fun note(video: String?, at: Long, length: Long, ended: Boolean = false, filed: Boolean = false, now: Boolean = false) {
        if (video.isNullOrEmpty() || at < 0) return
        val mine = round
        val p = Place(video, at, length.coerceAtLeast(0), ended, System.currentTimeMillis(), filed)
        val put = { synchronized(lock) { if (mine == round) write(p) } }
        if (now) put() else Thread { put() }.start()
    }

    /** What's kept, or null. [video]: only if it's for that one. */
    fun peek(video: String? = null): Place? = synchronized(lock) {
        val l = runCatching { file?.readText()?.split('\n') }.getOrNull() ?: return null
        if (l.size < 8 || l[7] != "." || l[6] != who() || (video != null && l[0] != video)) return null
        Place(l[0], l[1].toLongOrNull() ?: return null, l[2].toLongOrNull() ?: 0, l[3] == "1", l[4].toLongOrNull() ?: 0, l[5] == "1")
    }

    private fun write(p: Place) {
        val f = file ?: return
        // Whole or not at all: a stick can lose its power half-way through.
        runCatching {
            val part = File(f.path + ".new")
            part.writeText(listOf(p.video, p.at, p.length, if (p.ended) 1 else 0, p.time, if (p.filed) 1 else 0, who(), ".").joinToString("\n"))
            if (!part.renameTo(f)) { f.delete(); part.renameTo(f) }
        }
    }

    /** Whether it reached the end, or the end credits where they're known. */
    fun finished(p: Place): Boolean = p.ended || LibraryItems.finished(p.at, p.length) ||
        Skips.known(p.video)?.let { Skips.creditsAt(it) }?.let { p.at >= it } == true

    /**
     * Whether a place found later still needs filing for [record] (the title's, as the account has it): not one of a
     * few seconds, nor one already filed, nor older than something you've watched of it since, on any device.
     */
    fun wants(p: Place, record: LibraryItems.Info?): Boolean =
        p.shown && (p.at >= 5_000 || p.ended) && (!p.filed || finished(p)) && (record == null || record.lastWatched <= p.time + 60_000)
}
