package app.stremiolite

/**
 * Whether a title is like one you've scored, from plain facts (TMDB's genres, keywords and people), so every
 * link can be read and checked. Two rules, both needed:
 *  1. they're the same kind ([Kinds]: a sports documentary with a sports documentary);
 *  2. they share at least two specific things: what it's about (basketball, a heist) or who made it or is in it.
 * Genres, moods and how it was made ("drama", "hopeful", "based on novel") say nothing specific and never
 * count; a place or a time ("london", "1950s") counts as one of the two at most. Built to not be wrong: with
 * nothing that passes, there's no link at all.
 */
object Alike {
    /** One title's facts, as the rules see them. */
    class Title(val kind: String?, val keywords: Collection<String>, val people: Collection<String>)

    /** What two titles share: [things] (specific, most telling first), and whether that passes both rules. */
    class Link(val sameKind: Boolean, val things: List<String>, val passes: Boolean)

    const val NEEDED = 2

    fun link(a: Title, b: Title): Link {
        val same = a.kind != null && a.kind != "Other" && a.kind == b.kind
        val bk = b.keywords.map { norm(it) }.toSet()
        val words = a.keywords.map { norm(it) }.distinct().filter { it in bk && specific(it) }
        // "sport" beside "sports documentary" is one thing said twice: the fuller one stands.
        val told = words.filter { w -> words.none { o -> o != w && within(w, o) } }
        val (settings, subjects) = told.partition { setting(it) }
        val bp = b.people.map { it.lowercase().trim() }.toSet()
        val people = a.people.map { it.trim() }.filter { it.length > 1 && it.lowercase() in bp }.distinctBy { it.lowercase() }
        val real = people + subjects
        val things = real + settings
        return Link(same, things, same && real.isNotEmpty() && real.size + minOf(1, settings.size) >= NEEDED)
    }

    /** "basketball, NBA" */
    fun words(things: List<String>, max: Int = 2): String = things.take(max).joinToString(", ") { t ->
        t.split(' ').joinToString(" ") { if (it in CAPS) it.uppercase() else it }
    }

    private fun norm(s: String) = s.lowercase().trim().replace(Regex("\\s*\\([^)]*\\)"), "").replace(Regex("\\s+"), " ")

    /** Every word of [small] is in [big] (a plural counts as the same word). */
    private fun within(small: String, big: String): Boolean {
        val b = big.split(' ').map { stem(it) }.toSet()
        val s = small.split(' ').map { stem(it) }
        return s.size <= b.size && b.containsAll(s) && (s.size < b.size || small < big)
    }

    private fun stem(w: String) = if (w.length > 3) w.removeSuffix("s") else w

    internal fun specific(w: String): Boolean = w.length > 1 && w !in VAGUE && MADE.none { w.startsWith(it) }

    /** A place or a time: where or when it's set, not what it's about. */
    internal fun setting(w: String): Boolean = TIME.containsMatchIn(w) || w in PLACES || w.contains(", ")

    private val TIME = Regex("^(early |late |mid )?\\d{4}s?$|^\\d{1,2}(st|nd|rd|th) century|^(ancient|victorian|medieval|middle ages)")
    private val PLACES = setOf("usa", "united states of america", "america", "england", "london", "united kingdom", "great britain", "scotland", "ireland",
        "new york", "new york city", "manhattan", "brooklyn", "los angeles", "california", "san francisco", "chicago", "boston", "miami", "florida",
        "texas", "las vegas", "washington dc", "washington d.c.", "paris", "france", "italy", "rome", "germany", "berlin", "spain", "russia", "moscow",
        "soviet union", "japan", "tokyo", "china", "hong kong", "india", "mexico", "canada", "australia", "africa", "europe", "asia", "middle east",
        "small town", "big city", "suburb", "village", "island", "period drama", "period piece", "post war", "near future", "future")
    private val CAPS = setOf("nba", "nfl", "nhl", "mlb", "ufc", "wwe", "fbi", "cia", "mi6", "usa", "uk", "nyc", "dea", "nasa", "ai", "ii")

    /** How it was made or sold, by how the keyword starts. */
    private val MADE = listOf("based on", "woman director", "female director", "duringcredits", "aftercredits", "post credit", "post-credit", "live action")

    /** Words that fit almost anything: moods, forms, genres, and the stuff of any story. */
    private val VAGUE = setOf(
        // Made or sold as
        "sequel", "prequel", "remake", "reboot", "spin off", "spinoff", "spin-off", "3d", "imax", "anime", "short film", "independent film", "miniseries",
        "mini series", "limited series", "tv special", "tv movie", "series", "television series", "franchise", "trilogy", "black and white", "nonlinear timeline", "flashback", "voice over",
        "adaptation", "true story", "cult film", "blockbuster", "ensemble cast", "narration", "docuseries", "documentary", "biography", "biographical", "interview", "interviews", "archive footage",
        // Genres
        "drama", "comedy", "action", "adventure", "thriller", "horror", "fantasy", "science fiction", "sci-fi", "romance", "mystery", "crime", "family",
        "historical", "history", "dark comedy", "black comedy", "action comedy", "romantic comedy", "comedy drama", "family drama", "satire", "suspense", "sitcom", "war", "sport", "sports",
        // Who's in it
        "female protagonist", "male protagonist", "strong woman", "strong female lead", "female friendship", "male friendship", "anti hero", "hero", "villain",
        "man", "woman", "men", "women", "boy", "girl", "child", "children", "teenager", "teenage girl", "teenage boy", "baby", "dog", "couple", "friends",
        // Any story
        "friendship", "friend", "best friend", "love", "love story", "relationship", "marriage", "wedding", "husband wife relationship", "parent child relationship",
        "father", "mother", "father son relationship", "father daughter relationship", "mother son relationship", "mother daughter relationship",
        "brother", "sister", "siblings", "brother brother relationship", "brother sister relationship", "sister sister relationship", "family relationships", "dysfunctional family",
        "single mother", "single father", "divorce", "loss of loved one", "loss", "grief", "death", "dying and death", "murder", "violence", "fight", "gun", "shootout", "blood", "chase",
        "revenge", "betrayal", "secret", "lie", "money", "hope", "fear", "jealousy", "survival", "escape", "rescue", "kidnapping", "explosion", "car crash", "accident", "suicide", "suicide attempt", "hospital",
        "good versus evil", "good vs evil", "redemption", "coming of age", "new beginning", "dream", "power", "truth", "life", "society", "culture", "politics", "sex", "nudity", "party", "alcohol", "restaurant", "hotel", "police", "christmas", "holiday",
        "drug", "drugs", "drug use", "corruption", "government", "bank", "killer", "loss of father", "loss of mother", "loss of son", "loss of daughter", "job", "work", "workplace", "school", "apartment", "car", "train", "airplane", "ship", "beach", "night",
        // Moods (TMDB's newer keywords)
        "admiring", "adoring", "aggressive", "amused", "angry", "antagonistic", "anxious", "approving", "arrogant", "assertive", "audacious", "authoritarian", "awestruck",
        "baffled", "bewildered", "bitter", "blasphemous", "bold", "brisk", "callous", "candid", "casual", "cautionary", "celebratory", "cheerful", "clinical", "comforting", "commanding", "compassionate",
        "complex", "complicated", "condescending", "conceited", "critical", "cruel", "curious", "cynical", "defiant", "demeaning", "depressing", "derisive", "desperate", "detached", "didactic", "dignified", "direct", "disdainful", "disheartening", "disrespectful", "distressing", "dramatic", "dreary",
        "earnest", "egotistical", "embarrassed", "empathetic", "enchant", "encouraging", "enraged", "enthusiastic", "euphoric", "excited", "exhilarated", "exuberant", "factual", "familiar", "farcical", "feel good", "feel-good", "foreboding", "forceful", "frantic", "frightened", "frustrated",
        "ghoulish", "gloomy", "grand", "harsh", "heartwarming", "hilarious", "hopeful", "hopeless", "horrified", "hostile", "humiliating", "incendiary", "incredulous", "independent", "informative", "inflammatory", "inspirational", "inspiring", "intense", "intimate", "introspective", "ironic", "irreverent",
        "joyful", "joyous", "lighthearted", "light-hearted", "loving", "ludicrous", "macabre", "malicious", "mean spirited", "meditative", "melodramatic", "mischievous", "mocking", "modest", "mysterious", "negative", "nervous", "nostalgic", "objective", "ominous", "optimistic", "outrageous", "outraged",
        "passionate", "pessimistic", "philosophical", "playful", "powerful", "pretentious", "provocative", "reflective", "reverent", "ridiculous", "romantic", "sad", "sarcastic", "sardonic", "scathing", "scared", "sceptical", "sentimental", "serene", "serious", "shocking", "shrewd", "sincere", "sinister", "solemn", "somber", "straightforward",
        "suspenseful", "suspicious", "sympathetic", "taunting", "tense", "thoughtful", "thrilling", "tragic", "tragedy", "uplifting", "urgent", "vibrant", "vindictive", "whimsical", "witty", "wonder", "zealous", "emotional", "dark", "gritty", "slow burn", "fast paced")
}
