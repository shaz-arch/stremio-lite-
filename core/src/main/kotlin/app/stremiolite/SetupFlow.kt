package app.stremiolite

/**
 * What the setup screens do (Set up Stremonino, Your rows, Your streams), shared by every app.
 * The screens only draw these, ask for input and show the outcome. Everything here that goes over
 * the network blocks: call it in the background.
 */
object SetupFlow {
    // ── Set up Stremonino ─────────────────────────────────────────────

    val STEPS = listOf("account" to "Account", "keys" to "Keys", "rows" to "Rows", "streams" to "Streams", "home" to "Home & extras", "check" to "Check")

    const val MIN_PASSWORD = 6

    /** The one password for rows and streams while setting up (kept in memory only). */
    var password: String? = null
        private set
    var active = false
        private set

    fun begin() { active = true; password = null }
    fun end() { active = false; password = null }

    /** A password just chosen for rows or streams: the other uses it too. */
    fun offer(v: String) { if (active && password == null) password = v }

    fun aioRows(addons: List<Addon>) = addons.filter { AioRows.isAio(it) }

    /** Catalogue rows your rows install doesn't have yet (the stick rows install first). */
    fun newRows(addons: List<Addon>): List<String> {
        val l = aioRows(addons)
        val a = l.firstOrNull { it.stickRows } ?: l.firstOrNull() ?: return emptyList()
        return RowSetup.newRowsFromIds(a.catalogs.map { it.id }.toSet())
    }

    /**
     * Rows switched on in your rows install (the stick rows one first), as its add-on lists them:
     * what ElfHosted's free server counts against its limit, on Browse and in the Index together.
     * Copies, combined rows and other add-ons' rows aren't in it. Null with no rows install.
     */
    fun rowsInUse(addons: List<Addon>): Int? {
        val l = aioRows(addons)
        val a = l.firstOrNull { it.stickRows } ?: l.firstOrNull() ?: return null
        return a.catalogs.count { Folders.openable(it) }
    }

    /** "In use: 172 of 200 rows" (null with no rows install). */
    fun inUseLine(addons: List<Addon>): String? = rowsInUse(addons)?.let { n ->
        "In use: $n of ${RowSetup.SERVER_LIMIT} rows" + if (n > RowSetup.SERVER_LIMIT) " (over the limit)" else ""
    }

    fun rowsStatus(addons: List<Addon>): String {
        if (aioRows(addons).isEmpty()) return "○ none yet"
        val n = newRows(addons).size
        return if (n > 0) "◐ $n new rows to add" else "✓ up to date"
    }

    fun hasStreams(addons: List<Addon>) = addons.any { StreamSetup.isAioStreams(it) }
    fun hasFailsafe(addons: List<Addon>) = addons.any { Failsafe.isTorrentio(it) }

    fun streamsStatus(addons: List<Addon>, keys: List<Pair<String, String>>): String =
        if (!hasStreams(addons)) "○ none yet"
        else "✓ " + StreamSetup.names(keys).joinToString(", then ").ifEmpty { "on your account" }

    // ── Errors ────────────────────────────────────────────────────────

    /** What went wrong, in words: AIOMetadata's or AIOStreams' own message, or the network's. */
    fun errorText(e: Throwable): String = if (e is AioRows.Failed) e.message ?: "it failed" else Http.describe(e)

    fun needsTmdbKey(e: Throwable) = e is AioRows.Failed && e.message?.contains("TMDB") == true

    // ── Your rows (AIOMetadata) ───────────────────────────────────────

    /** Your ticks and keys into the install, then saved. */
    fun saveRows(l: AioRows.Loaded, password: String, p: RowSetup.Picks) {
        RowSetup.putKeys(l.config, p)
        RowSetup.apply(l.catalogs, p)
        AioRows.save(l, password)
    }

    fun saveMdblistKey(l: AioRows.Loaded, password: String, key: String) {
        RowSetup.setMdblistKey(l.config, key)
        AioRows.save(l, password)
    }

    fun saveAiKey(l: AioRows.Loaded, password: String, key: String) {
        RowSetup.setAiKey(l.config, key)
        AioRows.save(l, password)
    }

    /** New rows switched on, changed ones refreshed, keys put in; how many rows were added. */
    fun updateRows(l: AioRows.Loaded, password: String, tmdbKey: String, mdblistKey: String, geminiKey: String): Int {
        val added = RowSetup.bringUpToDate(l.config, tmdbKey, mdblistKey, geminiKey)
        // Nothing is saved if the new rows would take the install over the server's limit.
        val n = RowSetup.serverCount(l.catalogs)
        if (added > 0 && n > RowSetup.SERVER_LIMIT) {
            val big = RowSetup.biggest(RowSetup.picksFrom(l.catalogs), existing = l.catalogs).joinToString(", ") { "${it.first} (${it.second})" }
            throw AioRows.Failed("adding the $added new rows would switch on $n rows, and ElfHosted's free AIOMetadata allows " +
                "${RowSetup.SERVER_LIMIT}. Nothing was changed. Untick some categories in Your rows first (biggest: $big), then try again.")
        }
        AioRows.save(l, password)
        return added
    }

    /** A new AIOMetadata with your picks, added to the account (and TMDB Collections when it's needed). */
    fun createRows(authKey: String, p: RowSetup.Picks, password: String, tmdbKey: String, addons: List<Addon>): RowSetup.Created {
        val made = RowSetup.create(p, password, tmdbKey.ifBlank { p.tmdbKey })
        Stremio.installAddon(authKey, made.installUrl)
        if ("Collections" in p.categories && !RowSetup.hasCollectionsAddon(addons))
            runCatching { Stremio.installAddon(authKey, RowSetup.collectionsAddon, detailsOnly = true) }
        return made
    }

    /** ElfHosted's free server takes at most 200 rows per install: null if it fits, else what to say. */
    fun tooManyRows(p: RowSetup.Picks, existing: AioRows.Loaded? = null): String? {
        val n = RowSetup.serverCountFor(p, existing?.catalogs)
        if (n <= RowSetup.SERVER_LIMIT) return null
        val big = RowSetup.biggest(p, existing = existing?.catalogs).joinToString(", ") { "${it.first} (${it.second})" }
        return "Too many rows: $n. ElfHosted's free AIOMetadata allows ${RowSetup.SERVER_LIMIT} rows per install. Untick some of the biggest: $big."
    }

    /** TMDB Collections, for details only (no extra rows). */
    fun addCollections(authKey: String, link: String = RowSetup.collectionsAddon) {
        Stremio.installAddon(authKey, link, detailsOnly = true)
    }

    fun removeCollections(authKey: String) {
        RowSetup.collectionsAddons(Stremio.parseAddons(Stremio.addonsJson(authKey))).forEach { Stremio.removeAddon(authKey, it.transportUrl) }
    }

    // ── Your streams (AIOStreams) ─────────────────────────────────────

    /** Services with a key first, in your order, then the rest. */
    fun serviceOrder(keys: List<Pair<String, String>>): List<StreamSetup.Service> =
        keys.mapNotNull { StreamSetup.service(it.first) } + StreamSetup.SERVICES.filter { svc -> keys.none { it.first == svc.id } }

    /** "not set", "…abcd", "…abcd · first", "…abcd · backup 2". */
    fun keyDetail(keys: List<Pair<String, String>>, id: String): String {
        val at = keys.indexOfFirst { it.first == id }
        if (at < 0) return "not set"
        val tail = "…" + keys[at].second.takeLast(4)
        return when {
            keys.size == 1 -> tail
            at == 0 -> "$tail · first"
            else -> "$tail · backup $at"
        }
    }

    /** A new AIOStreams added to the account; how many old ones were taken off. */
    fun createStreams(authKey: String, keys: List<Pair<String, String>>, password: String, replace: Boolean, fourK: Boolean = false): Int =
        StreamSetup.install(authKey, StreamSetup.create(keys, password, fourK = fourK), replace)

    /** The current install, whose debrid services can be updated in place. */
    fun currentStreams(addons: List<Addon>): Addon? =
        addons.filter { StreamSetup.isAioStreams(it) }.firstOrNull { StreamSetup.installOf(it.transportUrl) != null }

    /** The fail-safe's install link with your debrid keys, or null with none. */
    fun failsafeLink(keys: List<Pair<String, String>>): String? = Failsafe.torrentioUrl(keys)
}
