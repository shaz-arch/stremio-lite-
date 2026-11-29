package app.stremiolite

/**
 * Where you are with a title, from its account record: which episodes are watched, where to
 * resume, and what Play best should play next. Shared by every front-end.
 */
object WatchState {
    enum class Kind {
        /** Nothing played yet: start at the beginning (the first episode for a show). */
        START,
        /** Stopped part-way: carry on from [Target.resumeAt]. */
        RESUME,
        /** The last one was finished: the next episode. */
        NEXT,
        /** A film already watched, or every aired episode watched: play again from the start. */
        WATCHED,
    }

    class Target(val video: Video?, val kind: Kind, val resumeAt: Long)

    /**
     * Below this, a stopped position isn't worth resuming from (ms). Low enough that anything in
     * Continue watching offers Resume (every front-end uses this one).
     */
    const val RESUME_FROM_MS = 10_000L

    /** A show's regular episodes (no specials), in order. */
    fun episodes(f: Full): List<Video> = MetaParse.ordered(f)

    /** Episode ids (or the film's id) marked watched on the account. */
    fun watched(f: Full, item: LibraryItems.Info?): Set<String> {
        if (item == null) return emptySet()
        if (f.type == "movie") return if (item.filmWatched) setOf(f.id) else emptySet()
        return Sync.decodeWatched(item.watchedField, MetaParse.stremioOrder(f))
    }

    /** Where to carry on [videoId] from (ms), or 0 to start it from the beginning. */
    fun resumeAt(item: LibraryItems.Info?, videoId: String): Long {
        if (item == null || item.videoId != videoId || item.upNext) return 0
        if (item.offset < RESUME_FROM_MS) return 0
        if (item.duration > 0 && LibraryItems.finished(item.offset, item.duration)) return 0
        return item.offset
    }

    /** Where to carry on a film from (ms), or 0: its record's stopped position, whatever video id it names. */
    fun filmResumeAt(item: LibraryItems.Info?): Long {
        if (item == null || item.upNext || item.offset < RESUME_FROM_MS) return 0
        if (item.duration > 0 && LibraryItems.finished(item.offset, item.duration)) return 0
        return item.offset
    }

    /** How far through [videoId] you are (0..1), or null if not started. */
    fun progress(item: LibraryItems.Info?, videoId: String): Float? {
        val at = resumeAt(item, videoId)
        if (at <= 0 || item == null || item.duration <= 0) return null
        return (at.toFloat() / item.duration).coerceIn(0f, 1f)
    }

    /** Out already: no date, or a date up to [today] ("yyyy-mm-dd"). */
    fun aired(v: Video, today: String) = v.released.length < 10 || v.released.take(10) <= today

    /** The episode after [videoId], if it has aired. */
    fun nextAfter(f: Full, videoId: String, today: String): Video? {
        val eps = episodes(f)
        val i = eps.indexOfFirst { it.id == videoId }
        return eps.getOrNull(i + 1)?.takeIf { i >= 0 && aired(it, today) }
    }

    /** What Play best should play for this title now. */
    fun target(f: Full, item: LibraryItems.Info?, today: String): Target {
        if (f.type == "movie" || f.videos.isEmpty()) {
            // A film's record may not name a video (or names it differently): its stopped position is the film's.
            val at = filmResumeAt(item)
            return when {
                at > 0 -> Target(null, Kind.RESUME, at)
                item?.filmWatched == true -> Target(null, Kind.WATCHED, 0)
                else -> Target(null, Kind.START, 0)
            }
        }
        val eps = episodes(f)
        if (eps.isEmpty()) return Target(null, Kind.START, 0)
        val last = item?.videoId?.let { id -> eps.firstOrNull { it.id == id } }
        if (last != null && item != null) {
            // Stremio's "next episode" mark: that episode, from the start.
            if (item.upNext) return Target(last, Kind.NEXT, 0)
            val at = resumeAt(item, last.id)
            if (at > 0) return Target(last, Kind.RESUME, at)
            nextAfter(f, last.id, today)?.let { return Target(it, Kind.NEXT, 0) }
        }
        val done = watched(f, item)
        eps.firstOrNull { it.id !in done && aired(it, today) }?.let { return Target(it, if (done.isEmpty()) Kind.START else Kind.NEXT, 0) }
        return Target(eps.first(), if (done.isEmpty()) Kind.START else Kind.WATCHED, 0)
    }

    /** "S01E05". */
    fun label(v: Video) = MetaParse.epLabel(v)

    /** "S01E05" from an "id:1:5" video id ("" if it isn't one). */
    fun label(videoId: String): String {
        val p = videoId.split(':')
        if (p.size < 3) return ""
        val s = p[p.size - 2].toIntOrNull() ?: return ""
        val e = p.last().toIntOrNull() ?: return ""
        return "S${s.toString().padStart(2, '0')}E${e.toString().padStart(2, '0')}"
    }
}
