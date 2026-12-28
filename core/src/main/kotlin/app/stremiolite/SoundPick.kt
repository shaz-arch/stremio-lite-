package app.stremiolite

/**
 * Audio description: a second sound with a narrator saying what's on screen. Off unless you ask for it
 * (the "Audio description" setting, which follows the account), so a film starts with its ordinary sound.
 *
 * An add-on hardly ever says a stream has it, so most of this works on the film's own list of sounds
 * once it's open: players choose by language alone and can land on the narrated one.
 */
object SoundPick {
    /** The setting's key, on every device ([SharedSettings]). */
    const val KEY = "audioDesc"

    /** Whether you want it, as set on this profile. Each app says where to look as it starts. */
    @Volatile var wanted: () -> Boolean = { false }

    /** One sound in a film. [flagged]: the file itself marks it as described. */
    class Track(val lang: String, val label: String, val channels: Int, val selected: Boolean, val plays: Boolean = true, flagged: Boolean = false) {
        val described = flagged || describes(label)
        val plain get() = !described && !aside.containsMatchIn(label)
    }

    private val words = Regex("""descri|\bdvs\b|visually|\bblind\b""", RegexOption.IGNORE_CASE)
    // "AD" in capitals only, on its own: "English AD", "English [AD]".
    private val short = Regex("""(?<![A-Za-z])AD(?![A-Za-z-])""")
    private val aside = Regex("""comment|karaoke""", RegexOption.IGNORE_CASE)

    /** A sound's name says it's audio description. */
    fun describes(label: String) = words.containsMatchIn(label) || short.containsMatchIn(label)

    // Not "AD" by itself: in a stream's name that's AllDebrid's tag, or part of a title.
    private val named = Regex("""AUDIO[ ._-]?DESCRI|DESCRIPTIVE[ ._-]?AUDIO|DESCRIBED[ ._-]?(VIDEO|AUDIO)""")

    /** A stream's own text (upper-cased) says it has audio description. */
    fun named(text: String) = named.containsMatchIn(text)

    private fun code(lang: String) = lang.lowercase().substringBefore('-').substringBefore('_').let { if (it == "eng") "en" else if (it == "und") "" else it }

    /**
     * The sound to change to (its place in [tracks]), or null when the one playing is right or there's nothing
     * better. Never swaps the narrator for a language you didn't ask for. [langs]: yours, best first.
     */
    fun better(tracks: List<Track>, langs: List<String>, want: Boolean): Int? {
        val now = tracks.firstOrNull { it.selected } ?: return null
        if (if (want) now.described else now.plain) return null
        val order = (listOf(code(now.lang)) + langs.map { code(it) } + "").distinct()
        return tracks.indices.filter { i -> tracks[i].let { it.plays && (if (want) it.described else it.plain) && code(it.lang) in order } }
            .minWithOrNull(compareBy({ order.indexOf(code(tracks[it].lang)) }, { -tracks[it].channels }))
    }

    /** Every sound that plays here is audio description: only another stream can be without it. */
    fun only(tracks: List<Track>) = tracks.filter { it.plays }.let { t -> t.isNotEmpty() && t.all { it.described } }

    /** Streams opened and found to have nothing else, until the app closes. */
    private val found = java.util.Collections.synchronizedSet(HashSet<String>())
    fun noteOnly(s: Stream) { found += StreamParse.dupKey(s) }
    fun knownOnly(s: Stream) = StreamParse.dupKey(s) in found

    /** What it's worth to Play best: enough to settle it between like streams, not to drop from 1080p to 720p on a name alone. */
    fun score(s: Stream): Double {
        val only = knownOnly(s)
        if (!only && !named(s.text)) return 0.0
        return if (wanted()) 60.0 else if (only) -150.0 else -60.0
    }
}
