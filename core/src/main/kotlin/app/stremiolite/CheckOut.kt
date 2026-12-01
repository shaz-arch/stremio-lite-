package app.stremiolite

/**
 * Check Out: the basket's titles once their streams have been checked, to choose what each is for.
 * The basket stays instant (adding never checks anything); the checks run quietly afterwards, a
 * few at a time ([NextStatus]), and a title moves from Basket to Check Out once its check is in.
 *
 * Then, by what was found:
 *  - streams that play: Next watch, or Wait for a better version;
 *  - none yet (or not out yet): Wait for a stream;
 *  - or take it out.
 * Next watch holds only titles that play; a title there that stops having streams goes to Waiting
 * for a stream, and comes back to Ready by itself once one turns up.
 */
object CheckOut {
    enum class Choice(val label: String) { NEXT("Next watch"), WAIT_STREAM("Wait for a stream"), WAIT_BETTER("Wait for a better version"), REMOVE("Remove") }

    /** The basket split: (checked → Check Out, still to check → Basket). */
    fun split(basket: List<NextWatch.Entry>): Pair<List<NextWatch.Entry>, List<NextWatch.Entry>> =
        basket.partition { NextStatus.of(it.id) != null }

    /** What a Check Out line says: "9 streams · best 1080p H.264", "out Tue 8 Dec", "no streams yet". */
    fun line(id: String): String {
        val s = NextStatus.of(id) ?: return "checking…"
        return when (s.group) {
            NextStatus.Group.READY -> s.found.ifEmpty { s.detail }
            else -> s.detail
        }
    }

    /** Check out's subtitle note for a title that plays: "English subtitles ✓ (4)", "no English subtitles (6 in others)". */
    fun subs(id: String, lang: Language): String {
        val s = NextStatus.of(id)?.takeIf { it.group == NextStatus.Group.READY } ?: return ""
        val langs = s.subLangs ?: return ""
        if (lang.codes.isEmpty()) return ""
        val mine = langs.count { Languages.matches(Sub("", it, ""), lang) }
        return when {
            mine > 0 -> "${lang.name} subtitles ✓ ($mine)"
            s.ownSubs -> "no ${lang.name} subtitle files, but likely ${lang.name} in the file itself"
            langs.isEmpty() -> "no subtitles found"
            else -> "no ${lang.name} subtitles (${langs.size} in others)"
        }
    }

    fun playable(id: String) = NextStatus.of(id)?.group == NextStatus.Group.READY

    /** The choices for a checked title: what it can be, given what was found. */
    fun choices(type: String, id: String): List<Choice> {
        val ok = playable(id)
        return listOfNotNull(
            if (ok) Choice.NEXT else null,
            if (!ok) Choice.WAIT_STREAM else null,
            if (ok && type == "movie") Choice.WAIT_BETTER else null,
            Choice.REMOVE,
        )
    }

    /**
     * Next watch films that don't play (checked: coming soon or no streams): they belong in Waiting
     * for a stream instead. Episodes lined up are left alone.
     */
    fun notReady(next: List<NextWatch.Entry>): List<NextWatch.Entry> =
        next.filter { !it.isEpisode && NextStatus.of(it.id)?.let { s -> s.group != NextStatus.Group.READY } == true }

    /** Wait for better needs something that plays to beat: the reason it's refused, or null. */
    /** Wait for better found nothing that really opens: it waits for a stream instead. */
    const val STREAM_INSTEAD = "None of the streams found actually plays, so it's waiting for a stream instead"

    fun cantWaitForBetter(e: WaitingList.Entry): String? =
        if (e.have == WaitingList.NOTHING) "Nothing plays yet, so there's nothing to beat: it can only wait for a stream" else null

    /** Wait for a stream is only for titles with nothing that plays: the reason it's refused, or null. */
    fun cantWaitForStream(s: NextStatus.Status?): String? =
        if (s?.group == NextStatus.Group.READY) "It has streams that play already" + (s.best.takeIf { it.isNotEmpty() }?.let { " ($it)" } ?: "") + ": use Wait for better instead" else null
}
