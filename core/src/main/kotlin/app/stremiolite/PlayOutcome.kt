package app.stremiolite

/**
 * How a play went, from what the video player said when it closed: where it got to, how long the
 * video is, whether it counts as watched, and whether it failed to play at all. Shared by every
 * front-end, so a play is judged the same way everywhere.
 */
object PlayOutcome {
    class Result(
        /** Where it got to (ms), or null if the player didn't say. */
        val position: Long?,
        /** The video's length (ms), or null if not known. */
        val duration: Long?,
        /** Reached the end (or the end credits). */
        val completed: Boolean,
        /** Closed by the sleep timer. */
        val slept: Boolean,
        /** The stream didn't play: try another rather than saving a position. */
        val failed: Boolean,
    ) {
        /** Counts as watched: completed, or close enough to the end. */
        val finished: Boolean get() = completed || LibraryItems.finished(position ?: 0, duration ?: 0)
    }

    /**
     * [position] and [reportedDuration]: what the player said (null if it didn't); [knownDuration]:
     * the length from an earlier play of the same video; [endByCompletion]: the player said it reached
     * the end; [launched]: when the player was started (0 if unknown); [runtime]: the title's running
     * time as the add-on gives it ("22 min"); [videoId]: the film or episode, when one was being filed.
     */
    fun judge(
        position: Long?, reportedDuration: Long?, knownDuration: Long?, endByCompletion: Boolean,
        launched: Long, runtime: String?, videoId: String?, now: Long = System.currentTimeMillis(),
    ): Result {
        // Closed by the sleep timer: the player may not say where it got to, so use the time it ran.
        val slept = launched > 0 && Sleep.stoppedSince(launched)
        var pos = position?.takeIf { it >= 0 } ?: if (slept) Sleep.reached(now) else null
        val reported = reportedDuration?.takeIf { it > 0 }
        // Some players don't say how long the video is: use the length from an earlier play of it.
        val duration = reported ?: knownDuration?.takeIf { it > 0 }
        var completed = endByCompletion
        if (videoId != null && !slept && launched > 0) {
            // With no length at all, the title's running time ("22 min") is close enough to tell the end.
            val length = duration ?: runtime?.let { Best.minutes(it) }?.let { (it * 60_000).toLong() }
            // VLC on some devices only reports where it started or was last moved to, not where it got to,
            // so when it closes itself at the end the position looks early. Where it started plus how long
            // it was open says where it really reached: closing within a minute or so of the end, played
            // straight through, is the end. (Paused for long and stopped part-way lands well past it: not counted.)
            if (length != null && now - launched > 60_000) {
                val reached = Sleep.reached(now)
                if (reached in (length - 60_000)..(length + 90_000)) {
                    completed = true
                    if ((pos ?: 0L) < reached) pos = minOf(reached, length)
                }
            }
            val at = pos ?: 0L
            // Into the end credits (where they're known), or the end by the running time: that's watched.
            val credits = Skips.known(videoId)?.let { Skips.creditsAt(it) }
            if ((credits != null && at >= credits) || (length != null && LibraryItems.finished(at, length))) completed = true
        }
        // Back within 15 seconds without getting past 5: the stream didn't play.
        // A "video" under 2 minutes is an error clip (e.g. ElfHosted's "couldn't play this" screen), not the title.
        val errorClip = reported != null && reported < 120_000
        val failed = !slept && (errorClip || (!completed && launched > 0 && now - launched < 15_000 && (pos ?: 0) < 5_000))
        return Result(pos, duration, completed, slept, failed)
    }

    /**
     * Stopped early enough to ask whether it's for you: from 2 minutes in (less is just a look), a film
     * before a quarter of the way, or a show's first episode (any season) before half way. Never once
     * you've watched any of the show ([episodesWatched]): getting through one says you're giving it a go.
     */
    fun leftEarly(type: String, videoId: String, pos: Long, dur: Long, episodesWatched: Int): Boolean {
        if (dur <= 0 || pos < 120_000) return false
        val pct = pos * 100 / dur
        if (type == "movie") return pct < 25
        return pct < 50 && episodesWatched == 0 && videoId.substringAfterLast(':').toIntOrNull() == 1
    }

    /** "12:09" or "1:02:45". */
    fun clock(ms: Long): String {
        val s = ms / 1000
        val h = s / 3600
        val m = (s % 3600) / 60
        val sec = s % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
    }
}
