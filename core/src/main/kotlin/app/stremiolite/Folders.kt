package app.stremiolite

/** How catalogue rows are sorted into the Index: "Folder: Name" prefixes first, then keywords. */
object Folders {
    /** Rows the app can open: nothing required, or only a genre (AIOMetadata fills a default). */
    fun openable(c: Addon.Catalog) = c.required.isEmpty() || c.required.all { it == "genre" }

    private val auto = listOf(
        "Streaming" to listOf("netflix", "prime video", "disney+", "apple tv", "hbo", "paramount", "hulu", "peacock", "starz", "crunchyroll", "hayu", "sky ", "now tv", "itv", "bbc", "channel 4"),
        "Kids & Family" to listOf("kids", "family", "nick", "cartoon", "pixar", "dreamworks", "disney"),
        "Documentaries" to listOf("documentar", "docs", "nature"),
        "Decades" to listOf("70s", "80s", "90s", "2000s", "2010s", "2020s", "decade"),
        "Studios & Directors" to listOf("studio", "pictures", "director", "a24", "marvel", "lucasfilm", "blumhouse"),
        "Collections" to listOf("collection", "film series"),
        "Indian" to listOf("bollywood", "india", "hindi", "tamil", "telugu"),
        "Anime" to listOf("anime", "mal "),
        "Charts" to listOf("top 250", "top rated", "imdb", "anticipated", "certified", "chart", "award"),
        "Genres" to listOf("action", "adventure", "comedy", "crime", "drama", "fantasy", "horror", "mystery", "romance", "sci-fi", "science fiction", "thriller", "war", "western", "history", "music", "animat", "sitcom"),
    )

    fun autoFolder(name: String): String {
        val n = " ${name.lowercase()} "
        return auto.firstOrNull { (_, words) -> words.any { it in n } }?.first ?: "More"
    }

    /** Splits "Folder: Name" (short folder part only, so titles with colons are left alone). */
    fun split(name: String): Pair<String?, String> {
        val i = name.indexOf(": ")
        // A folder path ("World > Korean") may be longer than a plain folder name.
        val max = if (name.substring(0, maxOf(i, 0)).contains(" > ")) 60 else 24
        if (i in 1..max) return name.substring(0, i).trim() to name.substring(i + 2).trim()
        return null to name
    }


    /**
     * Add-ons whose rows and search the apps use: an add-on installed as "stick rows" takes the
     * place of the add-on with the same id (e.g. the phone's AIOMetadata) for rows and search.
     */
    fun rowAddons(list: List<Addon>): List<Addon> {
        val replaced = list.filter { it.stickRows }.map { it.id }.toSet()
        return list.filter { it.stickRows || it.id !in replaced }
    }

    /**
     * A row with the folder it belongs in (null = the front page) and its name without the prefix.
     * [indexCopy]: the Index's listing of a row whose own place is Browse (the Index has every row).
     */
    class Entry(val addon: Addon, val catalog: Addon.Catalog, val folder: String?, val name: String, val indexCopy: Boolean = false)

    /** "addonName|type|id", the key hidden rows are stored under. */
    fun rowKey(a: Addon, c: Addon.Catalog) = "${a.name}|${c.type}|${c.id}"

    /** Every openable, not hidden row, with its folder. */
    fun entries(list: List<Addon>, hidden: Set<String>, layout: Layout.Data? = null, indexAll: Boolean = false): List<Entry> {
        val arranged = auto(list, hidden, indexAll).let { if (layout == null) it else Layout.apply(it, layout) }
        // A Browse row moved into a folder of yours is in the Index already: no second listing of it.
        val inFolders = arranged.filter { !it.indexCopy && it.folder != null }.map { rowKey(it.addon, it.catalog) }.toSet()
        val base = arranged.filter { !it.indexCopy || rowKey(it.addon, it.catalog) !in inFolders }
        // Browse picks (copies of Index rows, and combined rows) after them, arranged the same way.
        val picks = BrowsePicks.entries(list, base, layout, hidden).let { if (layout == null) it else Layout.apply(it, layout) }
        return base + picks
    }

    /** [indexAll] (Modern): the Index lists Browse's rows too, each in its topic's folder. */
    private fun auto(list: List<Addon>, hidden: Set<String>, indexAll: Boolean = false): List<Entry> {
        val pairs = rowAddons(list).filter { !it.isLocal }.flatMap { a ->
            a.catalogs.filter { openable(it) && rowKey(a, it) !in hidden }.map { a to it }
        }
        // A prefix used by only one row is part of a title (e.g. "UK TV: BBC, ITV…"), not a folder.
        // Counted by top-level folder, so "Top 10 > Movies" and "Top 10 > Shows" count together.
        fun topOf(p: String) = p.substringBefore(" > ").trim()
        val prefixCount = pairs.mapNotNull { split(it.second.name).first?.let(::topOf) }.groupingBy { it }.eachCount()
        // Cinemeta (which every Stremio account has) goes in its own Index folder when other add-ons
        // give Browse its rows, so its Popular and Featured rows don't sit among them.
        val othersOnBrowse = pairs.any { (a, c) -> a.id != CINEMETA && c.required.isEmpty() }
        return pairs.map { (a, c) ->
            val (prefix, rest) = split(c.name).let { (p, r) -> if (p != null && (prefixCount[topOf(p)] ?: 0) >= 2) p to r else null to c.name }
            val folder = refiled[c.id + "|" + c.type]
                ?: (if (a.id == CINEMETA && othersOnBrowse) "Cinemeta" else null)
                ?: prefix ?: if (c.required.isEmpty()) null else autoFolder(c.name)
            Entry(a, c, folder, rest)
        }.let { rows ->
            // The Index has every row: each Browse row is listed there too, in its topic's folder.
            // Stremonino's own rows (Coming soon, For you) go together in a folder of their own.
            if (!indexAll) rows else rows + rows.filter { it.folder == null }.map {
                Entry(it.addon, it.catalog, if (it.addon.id.startsWith("stremonino.")) "Stremonino" else topicOf(it.catalog), it.name, indexCopy = true)
            }
        }
    }

    /**
     * The Index folder for a row whose own place is Browse, by what its name says it is ("Great
     * Directors" → Directors). Rows that fit none go in More rows; you can move any of them.
     */
    fun topicOf(c: Addon.Catalog): String {
        val n = c.name.lowercase(); val id = c.id.lowercase()
        fun has(vararg w: String) = w.any { it in n }
        return when {
            isPersonal(c) -> "Your lists"
            has("director") -> "Directors"
            has("actor", "starring") -> "Actors"
            has("anime") -> "Anime"
            has("doc", "true crime", "nature", "history", "space ", "war ") || "docs_" in id -> "Documentaries"
            has("kids", "family", "animation", "cartoon") -> "Kids & Family"
            has("collection", "franchise", "saga") || id.startsWith("tmdb.collection") -> "Collections"
            has("top 10", "top 100", "trending", "chart", "popular", "most watched") -> "Charts"
            has("latest", "new ", "cinema", "coming", "upcoming", "release") -> "New & Latest"
            Regex("""\b(19|20)\d0s\b""").containsMatchIn(n) || has("decade") -> "Decades"
            has("based on", "gems", "true stor", "book", "award", "oscar") -> "Themes"
            has("sitcom") -> "Sitcoms"
            has("reality") -> "Reality"
            else -> "More rows"
        }
    }

    private const val CINEMETA = "com.linvo.cinemeta"

    /**
     * Rows the Stremonino catalogue files somewhere other than their name's folder ("id|type" →
     * folder): e.g. Discovery+ under Streaming, the directors under Directors › Individual. Changing
     * this list refiles existing installs at once, without renaming their rows.
     */
    private val refiled: Map<String, String> by lazy {
        runCatching {
            val text = Folders::class.java.getResourceAsStream("/stremonino-catalogue.json")!!.use { it.readBytes().toString(Charsets.UTF_8) }
            val o = org.json.JSONObject(text).optJSONObject("refile") ?: org.json.JSONObject()
            o.keys().asSequence().associateWith { o.optString(it) }
        }.getOrDefault(emptyMap())
    }

    /** Your own list rows (MDBList/Trakt/Simkl watchlists, or any row named "watchlist"). */
    fun isPersonal(c: Addon.Catalog) =
        listOf("mdblist.watchlist", "trakt.watchlist", "simkl.watchlist").any { c.id.startsWith(it) } ||
            c.name.contains("watchlist", ignoreCase = true)
}
