package app.stremiolite

/**
 * Whether a stream's file probably carries its own subtitles (tracks inside the video), which
 * the subtitle add-ons don't know about. The release name says so ("ESub", "Multi-Sub", "Subs"),
 * or it's a streaming-service rip (WEB-DL), which nearly always keeps the service's subtitles.
 */
object OwnSubs {
    enum class Likely { SAID, PROBABLY }

    private val said = Regex("""\b(E|M|ENG|MULTI)[ ._-]?SUBS?\b|\bSUBS?\b|\bSUBBED\b|\bSUBTITLES?\b|\bMULTI[ ._-]?SUB""")

    fun of(s: Stream?): Likely? {
        if (s == null) return null
        if (said.containsMatchIn(s.text)) return Likely.SAID
        if (s.source == "WEB-DL" || Regex("""\bWEB[ ._-]?DL\b""").containsMatchIn(s.text)) return Likely.PROBABLY
        return null
    }

    /** The note added where no subtitle file in your language was found. */
    fun note(s: Stream?, lang: String): String = when (of(s)) {
        Likely.SAID -> "this release says it has subtitles in the file: pick $lang in the player's subtitle menu"
        Likely.PROBABLY -> "a WEB-DL usually has its own $lang subtitles in the file: check the player's subtitle menu"
        null -> ""
    }
}
