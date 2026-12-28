package app.stremiolite

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** The two choices people actually need: which player, and which subtitle language. */
object Settings {
    private const val PREFS = "settings"

    val languages = Languages.all

    class PlayerChoice(val name: String, val pkg: String?)

    val players = listOf(
        PlayerChoice("VLC", Player.VLC),
        PlayerChoice("Just Player", Player.JUST_PLAYER),
        PlayerChoice("Ask each time", null),
        // Added later, so earlier choices keep their place.
        PlayerChoice("Kodi", "org.xbmc.kodi"),
        PlayerChoice("A TV on my Wi-Fi (DLNA)", Cast.PKG),
        PlayerChoice("This app (new)", Player.INTERNAL),
    )

    /** Each profile has its own settings. */
    private fun prefs(c: Context) = Profiles.prefsFor(c, PREFS)

    /** Where subtitles come from; with none, one press adds OpenSubtitles' free add-on. */
    private fun subsAddonRow(app: MainActivity): Row {
        lateinit var r: Row
        fun detail(): String {
            val names = Stremio.subtitleAddons(Home.allAddons()).map { it.name.substringBefore('|').trim() }
            return if (names.isEmpty()) "none: add OpenSubtitles (free)  ►" else names.joinToString(", ")
        }
        r = Row("Subtitles from", detail(), action = {
            if (Stremio.subtitleAddons(Home.allAddons()).isNotEmpty()) { app.toast("Subtitles come from: " + detail()); return@Row }
            val key = Account.authKey(app) ?: run { app.toast("Sign in first"); return@Row }
            app.toast("Adding OpenSubtitles…")
            Net.async({ Stremio.installAddon(key, Stremio.OPENSUBTITLES) }) { res ->
                if (res.isFailure) { app.toast("Couldn't add it: " + (res.exceptionOrNull()?.message ?: "")); return@async }
                Home.refreshAddons(app) { r.detail = detail(); app.refreshTop(); app.toast("OpenSubtitles added: subtitles in your language are picked when you play") }
            }
        })
        return r
    }

    fun player(c: Context): PlayerChoice =
        players.getOrElse(prefs(c).getInt("player", 0)) { players[0] }

    fun subtitleLanguage(c: Context): Language =
        languages.getOrElse(prefs(c).getInt("subLang", 1)) { languages[1] }

    fun autoNext(c: Context): Boolean = prefs(c).getBoolean("autoNext", true)

    // ---- Home rows hidden on this device ----

    // ---- settings that follow the account ------------------------------------------------
    // Kept as one hidden record on the Stremio account (like the waiting list), so the phone, the
    // stick and the computer share them; which ones is decided with the Linux app ([SharedSettings]).
    // The player stays per device: a phone and a TV want different ones.

    fun lookLocal(c: Context) = prefs(c).getBoolean("lookLocal", false)

    /** This profile's settings, as the shared code sees them. */
    private class Host(val c: Context) : SharedSettings.Host {
        private val p get() = prefs(c)
        override fun has(key: String) = p.contains(key)
        override fun get(key: String, kind: SharedSettings.Kind): Any? {
            if (!p.contains(key)) return null
            // A value saved as another type by an older build reads as missing.
            return runCatching {
                when (kind) {
                    SharedSettings.Kind.INT -> p.getInt(key, 0)
                    SharedSettings.Kind.BOOL -> p.getBoolean(key, false)
                    SharedSettings.Kind.LONG -> p.getLong(key, 0L)
                    SharedSettings.Kind.TEXT -> p.getString(key, null)
                    SharedSettings.Kind.LIST -> p.getStringSet(key, null)?.toSet()
                }
            }.getOrNull()
        }
        override fun edit(changes: Map<String, Any?>) {
            val e = p.edit()
            for ((k, v) in changes) when (v) {
                null -> e.remove(k)
                is Int -> e.putInt(k, v)
                is Boolean -> e.putBoolean(k, v)
                is Long -> e.putLong(k, v)
                is String -> e.putString(k, v)
                is Set<*> -> e.putStringSet(k, v.filterIsInstance<String>().toSet())
            }
            e.apply()
        }
        override fun profileName(): String? = Profiles.current(c)?.takeIf { !it.isStremioProfile }?.name
        override fun takeName(name: String) = Profiles.takeName(c, name)
        override fun record(): String? = History.rawRemote(c, SharedSettings.ID)
        override fun putRecord(item: JSONObject) = History.putRemote(c, item)
    }

    /** The shared settings as JSON (what "Share my setup" sends). */
    fun exportShared(c: Context): JSONObject = SharedSettings.exportShared(Host(c))

    /** Takes shared settings from someone's setup: their options, plus their hidden rows and [alsoHide]. */
    fun importShared(c: Context, o: JSONObject, alsoHide: Set<String>) = SharedSettings.importShared(Host(c), o, alsoHide)

    /** Flips an on/off setting and syncs it (for Set up Stremonino's switches). */
    fun flip(c: Context, key: String, default: Boolean) {
        prefs(c).edit().putBoolean(key, !prefs(c).getBoolean(key, default)).apply()
        syncOut(c)
    }

    /** Set up Stremonino's own progress on this device (which steps you've been through). */
    fun setupDone(c: Context): Set<String> = prefs(c).getStringSet("setupDone", emptySet()) ?: emptySet()
    fun markSetup(c: Context, step: String) { prefs(c).edit().putStringSet("setupDone", setupDone(c) + step).apply() }

    /** Sends this device's shared settings to the account. */
    fun syncOut(c: Context) = SharedSettings.syncOut(Host(c))

    /** Takes the account's settings if they're newer than this device's. Returns true if anything changed. */
    fun syncIn(c: Context): Boolean = SharedSettings.syncIn(Host(c))

    /** Lists show watched films with a ✓, or leave them out. */
    /** Pictures and stories of episodes you haven't seen are kept back. */
    fun hideSpoilers(c: Context) = prefs(c).getBoolean("hideSpoilers", false)

    /** The rating filter on rows and lists, or null when it's off. */
    fun rowRating(c: Context): RowRating.Rule? = prefs(c).run { RowRating.rule(getString(RowRating.MIN, null), getString(RowRating.WHERE, null), getString(RowRating.MODE, null)) }
    private fun nextRating(app: MainActivity) {
        val p = prefs(app)
        val (min, where) = RowRating.next(p.getString(RowRating.MIN, null), p.getString(RowRating.WHERE, null))
        p.edit().putString(RowRating.MIN, min).putString(RowRating.WHERE, where).apply(); syncOut(app); PosterHome.sift()
    }

    fun hideWatched(c: Context) = prefs(c).getBoolean("hideWatched", false)
    /** Streams and sound with audio description ([SoundPick]). */
    fun described(c: Context) = prefs(c).getBoolean(SoundPick.KEY, false)
    fun skipIntros(c: Context) = prefs(c).getBoolean("skipIntros", true)
    /** An ntfy.sh topic that alerts also go to (this device only), or "". */
    fun ntfyTopic(c: Context) = prefs(c).getString("ntfyTopic", "").orEmpty()

    /** Follow a show for new episodes as soon as you start watching it (off: you choose which). */
    fun autoFollow(c: Context) = prefs(c).getBoolean("autoFollow", false)

    fun rowKey(a: Addon, c: Addon.Catalog) = Folders.rowKey(a, c)

    /** Live TV on Home (on unless turned off). */
    fun liveTv(c: Context) = prefs(c).getBoolean("liveTv", true)

    /** Your M3U playlists for Live TV, shared with your other devices through the account. */
    fun playlists(c: Context): List<LiveTv.Playlist> = LiveTv.playlists(prefs(c).getString("playlists", null))

    /** Your favourite Live TV channels, from any list; shared with your other devices, never with "Share". */
    fun favourites(c: Context): List<LiveTv.Channel> = LiveTv.favourites(prefs(c).getString("liveFavs", null))

    fun setFavourites(c: Context, list: List<LiveTv.Channel>) {
        prefs(c).edit().putString("liveFavs", LiveTv.favouritesJson(list)).apply()
        syncOut(c)
    }

    /** What's hidden in Live TV's built-in Free channels (synced to your devices). */
    fun builtinHidden(c: Context): Set<String> = runCatching {
        val a = org.json.JSONArray(prefs(c).getString("liveFreeHide", "[]"))
        (0 until a.length()).map { a.getString(it) }.toSet()
    }.getOrDefault(emptySet())

    fun setBuiltinHidden(c: Context, h: Set<String>) {
        prefs(c).edit().putString("liveFreeHide", org.json.JSONArray(h.toList()).toString()).apply()
        syncOut(c)
    }

    /** News and Coming soon on Home (on unless turned off). */
    fun newsOn(c: Context) = prefs(c).getBoolean("newsOn", true)
    fun comingOn(c: Context) = prefs(c).getBoolean("comingOn", true)
    fun sleepOnHome(c: Context) = prefs(c).getBoolean("sleepOnHome", false)

    fun ratingsConfig(c: Context) = Ratings.Config(
        Ratings.Config.orderOf(prefs(c).getString("ratingsOrder", null)),
        prefs(c).getBoolean("ratingsVotes", false), prefs(c).getBoolean("ratingsPercent", false),
    )

    private fun setRatingsOrder(c: Context, order: List<String>) { prefs(c).edit().putString("ratingsOrder", order.joinToString(",")).apply(); syncOut(c) }

    /** Settings › Catalogue › Ratings: which scores, in what order, vote counts, percentages. */
    fun ratingsScreen(app: MainActivity): Screen {
        lateinit var s: Screen
        fun name(k: String) = Ratings.SOURCES.firstOrNull { it.first == k }?.second ?: k
        fun build(): List<Row> {
            val c = ratingsConfig(app)
            val rows = mutableListOf(
                Row("Vote counts", "◄ ${if (c.votes) "On" else "Off"} ►", action = { flip(app, "ratingsVotes", false); s.rows = build(); app.refresh(s) }),
                Row("Show as percentages", "◄ ${if (c.percent) "On" else "Off"} ►", action = { flip(app, "ratingsPercent", false); s.rows = build(); app.refresh(s) }),
                Row("──── Shown, in this order ────"),
            )
            c.order.forEachIndexed { i, k ->
                rows += Row("${i + 1}. ${name(k)}", "►", opens = {
                    Screen(name(k), listOfNotNull(
                        if (i > 0) Row("Move up", action = { setRatingsOrder(app, c.order.toMutableList().also { java.util.Collections.swap(it, i, i - 1) }); app.back() }) else null,
                        if (i < c.order.size - 1) Row("Move down", action = { setRatingsOrder(app, c.order.toMutableList().also { java.util.Collections.swap(it, i, i + 1) }); app.back() }) else null,
                        Row("Hide", action = { setRatingsOrder(app, c.order - k); app.back() }),
                    ))
                })
            }
            val hidden = Ratings.SOURCES.map { it.first }.filter { it !in c.order }
            if (hidden.isNotEmpty()) {
                rows += Row("──── Not shown ────")
                hidden.forEach { k -> rows += Row(name(k), "add  ►", action = { setRatingsOrder(app, c.order + k); s.rows = build(); app.refresh(s) }) }
            }
            return rows
        }
        s = Screen("Ratings", build())
        s.onShow = { s.rows = build(); app.refresh(s) }
        return s
    }

    /** Every line on Home you can show or hide (Settings › Catalogue › Show on Home), by section. */
    private val HOME_LINES = listOf(
        "Basket" to listOf("notices" to "Notices at the top", "search" to "Search", "alerts" to "Log", "continue" to "Continue watching", "next" to "Next watch",
            "ready" to "Ready", "waiting" to "Waiting", "calendar" to "Calendar", "watched" to "Watched", "favourites" to "Favourites", "lists" to "Your lists", "checkout" to "Check out"),
        "For you" to listOf("foryou.top" to "Top picks for you", "foryou.because" to "Because you watched…", "foryou.favs" to "More like your favourites"),
        "Browse" to listOf("coming" to "Coming soon"),
        "App" to listOf("live" to "Live TV", "downloads" to "Downloads", "news" to "News", "sleep" to "Sleep timer"),
    )
    private fun hiddenOnHome(c: Context): Set<String> = prefs(c).getStringSet("homeHidden", emptySet()) ?: emptySet()

    fun onHome(c: Context, key: String): Boolean = when (key) {
        "live" -> liveTv(c); "news" -> newsOn(c); "coming" -> comingOn(c); "sleep" -> sleepOnHome(c)
        else -> key !in hiddenOnHome(c)
    }

    private fun setOnHome(c: Context, key: String, on: Boolean) {
        when (key) {
            "live" -> prefs(c).edit().putBoolean("liveTv", on).apply()
            "news" -> prefs(c).edit().putBoolean("newsOn", on).apply()
            "coming" -> prefs(c).edit().putBoolean("comingOn", on).apply()
            "sleep" -> prefs(c).edit().putBoolean("sleepOnHome", on).apply()
            else -> prefs(c).edit().putStringSet("homeHidden", if (on) hiddenOnHome(c) - key else hiddenOnHome(c) + key).apply()
        }
        syncOut(c)
    }

    private fun homeLines(app: MainActivity): Screen {
        lateinit var s: Screen
        fun build(): List<Row> = HOME_LINES.flatMap { (section, lines) ->
            listOf(Row("──── $section ────")) + lines.map { (key, label) ->
                Row(label, "◄ ${if (onHome(app, key)) "Shown" else "Hidden"} ►", action = {
                    setOnHome(app, key, !onHome(app, key)); Home.redraw(); s.rows = build(); app.refresh(s)
                })
            }
        }
        s = Screen("Show on Home", build())
        return s
    }

    /** News feeds you've added (synced). */
    fun newsFeeds(c: Context): List<News.Feed> = News.feeds(prefs(c).getString("newsFeeds", null))

    fun setNewsFeeds(c: Context, list: List<News.Feed>) { prefs(c).edit().putString("newsFeeds", News.feedsJson(list)).apply(); syncOut(c) }

    /** Starter feeds switched off (their links; synced). */
    fun newsHidden(c: Context): Set<String> = runCatching {
        val a = org.json.JSONArray(prefs(c).getString("newsHide", "[]"))
        (0 until a.length()).map { a.getString(it) }.toSet()
    }.getOrDefault(emptySet())

    fun setNewsHidden(c: Context, h: Set<String>) { prefs(c).edit().putString("newsHide", org.json.JSONArray(h.toList()).toString()).apply(); syncOut(c) }

    /** The film list Coming soon reads ("" = automatic). */
    fun comingFrom(c: Context, type: String = "movie"): String = prefs(c).getString(if (type == "movie") "comingFrom" else "comingFromShows", "") ?: ""

    fun setComingFrom(c: Context, type: String, key: String) =
        prefs(c).edit().putString(if (type == "movie") "comingFrom" else "comingFromShows", key).apply()

    /** Game scores (this profile, this device). */
    fun gameStats(c: Context): String? = prefs(c).getString("games", null)

    fun setGameStats(c: Context, json: String) = prefs(c).edit().putString("games", json).apply()

    /** Your TMDB key, for Where to watch on details pages ("" if none). */
    fun tmdbKey(c: Context): String = prefs(c).getString("tmdbKey", "") ?: ""

    fun setTmdbKey(c: Context, k: String) { prefs(c).edit().putString("tmdbKey", k).apply(); WhereToWatch.forget(); syncOut(c) }

    /** The country for Where to watch: "GB" or "US". */
    fun watchRegion(c: Context): String = prefs(c).getString("watchRegion", "GB") ?: "GB"

    fun setWatchRegion(c: Context, r: String) { prefs(c).edit().putString("watchRegion", r).apply(); syncOut(c) }

    /** Settings → Where to watch: your TMDB key and the country. */
    /** Settings › Streams › Your keys: see, change or remove each key this profile uses. */
    fun keysScreen(app: MainActivity): Screen {
        lateinit var s: Screen
        fun set(k: String) = if (k.isBlank()) "not set" else "…" + k.takeLast(4)
        fun build(): List<Row> = listOf(
            Row("Check all my keys", "►", opens = { KeysCheck.screen(app) }),
        ) + KeyDropUi.rows(app) + listOf(
            Row("────────────────────"),
            Row("TMDB key", set(tmdbKey(app)) + "  ►", opens = { whereToWatch(app) }),
            Row("Debrid keys", debridKeys(app).let { if (it.isEmpty()) "not set" else StreamSetup.names(it).joinToString(", ") } + "  ►", opens = { StreamsSetup.screen(app, keysOnly = true) }),
            Row("MDBList key", set(mdblistKey(app)) + "  ►", opens = {
                RowsSetup.keyScreen(app, "MDBList key", RowSetup.MDBLIST_KEY_PAGE, listOf(
                    "Your MDBList account: its lists, and your own Watchlist row.",
                    "Your rows keep the key they were made with: after changing it,",
                    "use 'Put this key in my rows' below.",
                ), { mdblistKey(app) }, { setMdblistKey(app, it); if (it.isNotBlank()) KeysCheck.quick(app, "MDBList key") { KeyCheck.mdblist(it) } }, after = { listOf(Row("Put this key in my rows", "►", action = { app.push(RowsSetup.useMdblistKey(app, mdblistKey(app))) })) })
            }),
            Row("Gemini key", set(geminiKey(app)) + "  ►", opens = {
                RowsSetup.keyScreen(app, "Gemini key", RowSetup.GEMINI_KEY_PAGE, listOf(
                    "For Ask AI in Search: describe what you want, AI finds the titles.",
                    "Free from Google AI Studio (aistudio.google.com): Get API key.",
                    "Your rows keep the key they were made with: after changing it,",
                    "use 'Put this key in my rows' below. AI only runs when you Ask AI.",
                ), { geminiKey(app) }, { setGeminiKey(app, it); if (it.isNotBlank()) KeysCheck.quick(app, "Gemini key") { KeyCheck.gemini(it) } }, after = { listOf(
                    Row("Put this key in my rows", "►", action = { app.push(RowsSetup.useAiKey(app, geminiKey(app))) }),
                    Row("Check my AI setup", "►", opens = { AiCheck.screen(app) }),
                ) })
            }),
        )
        s = Screen("Your keys", build())
        s.onShow = { s.rows = build(); app.refresh(s) }
        s.position = 5
        return s
    }

    fun whereToWatch(app: MainActivity): Screen {
        lateinit var keys: Screen
        val region = Row("Country", "◄ ${WhereToWatch.regionName(watchRegion(app))} ►")
        region.action = {
            setWatchRegion(app, if (watchRegion(app) == "GB") "US" else "GB")
            region.detail = "◄ ${WhereToWatch.regionName(watchRegion(app))} ►"
            app.refresh(keys)
        }
        keys = RowsSetup.keyScreen(app, "TMDB key", WhereToWatch.KEY_PAGE, listOf(
            "Shows how a title was first released (cinemas, Netflix,",
            "TV…) and where to watch it now, on its details page.",
            "Free TMDB account, then Settings › API: copy the API key",
            "(or the longer read access token). Follows your account.",
        ), { tmdbKey(app) }, { setTmdbKey(app, it); if (it.isNotBlank()) KeysCheck.quick(app, "TMDB key") { KeyCheck.tmdb(it) } }, top = listOf(region, Row("")))
        return keys
    }

    /** Channels played lately (this device only). */
    fun recent(c: Context): List<LiveTv.Channel> = LiveTv.favourites(prefs(c).getString("liveRecent", null))

    fun setRecent(c: Context, list: List<LiveTv.Channel>) = prefs(c).edit().putString("liveRecent", LiveTv.favouritesJson(list)).apply()

    /** Your TV guide link (XMLTV) for Live TV, or "". */
    fun liveGuide(c: Context): String = prefs(c).getString("liveGuide", "") ?: ""

    fun setLiveGuide(c: Context, url: String) {
        prefs(c).edit().putString("liveGuide", url).apply()
        syncOut(c)
    }

    /** This profile's Live TV (playlists, favourites, guide link), for copying. */
    fun live(c: Context): LiveTv.Bundle = liveOf(prefs(c))

    fun liveOf(p: android.content.SharedPreferences) =
        LiveTv.Bundle(LiveTv.playlists(p.getString("playlists", null)), LiveTv.favourites(p.getString("liveFavs", null)), p.getString("liveGuide", "") ?: "")

    // ---- keys -------------------------------------------------------------------------------

    /** Debrid keys (in your order) and the MDBList key, remembered on this device for setup (never synced or shared). */
    fun debridKeys(c: Context): List<Pair<String, String>> = debridOf(prefs(c))
    fun setDebridKeys(c: Context, keys: List<Pair<String, String>>) {
        prefs(c).edit().putString("debridKeys", StreamSetup.writeKeys(keys)).remove("torboxKey").apply()
    }

    /** A profile's debrid keys; a TorBox key saved by an earlier build counts too. */
    private fun debridOf(p: android.content.SharedPreferences): List<Pair<String, String>> {
        val raw = p.getString("debridKeys", null)
        if (raw == null) p.getString("torboxKey", "")?.takeIf { it.isNotBlank() }?.let { return listOf("torbox" to it) }
        return StreamSetup.parseKeys(raw)
    }
    fun torboxKey(c: Context): String = debridKeys(c).firstOrNull { it.first == "torbox" }?.second ?: ""
    fun setTorboxKey(c: Context, k: String) = setDebridKeys(c, StreamSetup.withKey(debridKeys(c), "torbox", k))
    fun mdblistKey(c: Context): String = prefs(c).getString("mdblistKey", "") ?: ""
    /** Gemini key for Ask AI (it lives in your rows' config; remembered here, never synced or shared). */
    fun geminiKey(c: Context): String = prefs(c).getString("geminiKey", "") ?: ""
    fun setGeminiKey(c: Context, k: String) { prefs(c).edit().putString("geminiKey", k).apply(); syncOut(c) }
    fun setMdblistKey(c: Context, k: String) { prefs(c).edit().putString("mdblistKey", k).apply() }

    class Keys(val tmdb: String, val region: String, val debrid: List<Pair<String, String>>, val mdblist: String, val gemini: String = "") {
        val names get() = listOfNotNull(if (tmdb.isNotBlank()) "TMDB" else null) + StreamSetup.names(debrid) +
            listOfNotNull(if (mdblist.isNotBlank()) "MDBList" else null, if (gemini.isNotBlank()) "Gemini" else null)
        val isEmpty get() = names.isEmpty()
    }

    fun keysOf(p: android.content.SharedPreferences) = Keys(
        p.getString("tmdbKey", "") ?: "", p.getString("watchRegion", "GB") ?: "GB",
        debridOf(p), p.getString("mdblistKey", "") ?: "", p.getString("geminiKey", "") ?: "",
    )

    /** Copies the keys [k] has into a profile's settings (blank ones leave its own); [send] syncs the TMDB key now. */
    fun putKeys(p: android.content.SharedPreferences, k: Keys, c: Context?, send: Boolean) {
        val e = p.edit()
        if (k.tmdb.isNotBlank()) e.putString("tmdbKey", k.tmdb).putString("watchRegion", k.region).putBoolean("pendingSync", !send)
        if (k.debrid.isNotEmpty()) e.putString("debridKeys", StreamSetup.writeKeys(k.debrid)).remove("torboxKey")
        if (k.mdblist.isNotBlank()) e.putString("mdblistKey", k.mdblist)
        if (k.gemini.isNotBlank()) e.putString("geminiKey", k.gemini)
        e.apply()
        if (send && c != null && k.tmdb.isNotBlank()) { WhereToWatch.forget(); syncOut(c) }
    }

    /** Writes [b] into a profile's settings; [send] syncs it now (the current profile), otherwise on its next start. */
    fun putLive(p: android.content.SharedPreferences, b: LiveTv.Bundle, c: Context?, send: Boolean) {
        p.edit().putString("playlists", LiveTv.playlistsJson(b.playlists)).putString("liveFavs", LiveTv.favouritesJson(b.favourites))
            .putString("liveGuide", b.guide).putBoolean("pendingSync", !send).apply()
        if (send && c != null) syncOut(c)
    }

    /** Adds someone's Live TV to this profile's. */
    fun addLive(c: Context, theirs: LiveTv.Bundle) = putLive(prefs(c), theirs.into(live(c)), c, send = true)

    fun setPlaylists(c: Context, list: List<LiveTv.Playlist>) {
        prefs(c).edit().putString("playlists", LiveTv.playlistsJson(list)).apply()
        syncOut(c)
    }

    /** Your arrangement of the Index (see Layout), shared with the other devices. */
    fun layout(c: Context): Layout.Data = Layout.parse(prefs(c).getString("layout", null))

    fun saveLayout(c: Context, d: Layout.Data) {
        prefs(c).edit().putString("layout", Layout.json(d)).apply()
        syncOut(c)
    }

    fun hiddenRows(c: Context): Set<String> = prefs(c).getStringSet("hiddenRows", emptySet()) ?: emptySet()

    fun setHidden(c: Context, key: String, hide: Boolean) {
        val now = hiddenRows(c).toMutableSet()
        if (hide) now += key else now -= key
        prefs(c).edit().putStringSet("hiddenRows", now).apply()
        syncOut(c)
    }

    /** Every catalogue row from the add-ons, each switchable between shown and hidden on Home. */
    private fun rowsScreen(app: MainActivity): Screen {
        lateinit var screen: Screen
        fun build(): List<Row> {
            val pairs = Home.rowAddons().filter { !it.isLocal }.flatMap { a -> a.catalogs.filter { Index.openable(it) }.map { a to it } }
            if (pairs.isEmpty()) return listOf(Row("Your rows are still loading. Go back and try again in a moment."))
            val hidden = hiddenRows(app)
            val rows = mutableListOf(
                Row("Show all rows", action = { prefs(app).edit().remove("hiddenRows").apply(); syncOut(app); screen.rows = build(); app.refresh(screen) }),
                Row("────────────────────"),
            )
            pairs.forEach { (a, c) ->
                val key = rowKey(a, c)
                lateinit var r: Row
                r = Row("${c.name}  ·  ${Catalogs.typeLabel(c.type)}", if (key in hidden) "hidden" else "shown", action = {
                    val hide = key !in hiddenRows(app)
                    setHidden(app, key, hide)
                    r.detail = if (hide) "hidden" else "shown"
                    app.refresh(screen)
                })
                rows += r
            }
            return rows
        }
        screen = Screen("Hide rows", build())
        screen.position = 3
        return screen
    }

    /** A page of settings: built again after each change, so every line shows how it is now. */
    private fun page(app: MainActivity, title: String, lines: (redo: () -> Unit) -> List<Row>): Screen {
        lateinit var s: Screen
        fun build(): List<Row> = lines { s.rows = build(); app.refresh(s) }
        s = Screen(title, emptyList())
        s.rows = build()
        s.onShow = { s.rows = build(); app.refresh(s) }
        return s
    }

    private fun onOff(b: Boolean) = "◄ ${if (b) "On" else "Off"} ►"

    /** Settings, in the same six sections as Modern's and the web version's. */
    fun screen(app: MainActivity): Screen = page(app, "Settings") { _ ->
        listOfNotNull(
            Updates.available?.let { Row("Install build $it", "ready  ►", action = { Updates.install(app) }) },
            Row("Logins", "profiles, sign out  ►", opens = { logins(app) }),
            Row("Watching", "player, subtitles, next episode  ►", opens = { watching(app) }),
            Row("Streams", "where they come from, quality  ►", opens = { streams(app) }),
            Row("Catalogue", "your rows, Home, ratings  ►", opens = { catalogue(app) }),
            Row("App", "look, updates, backup  ►", opens = { appPage(app) }),
            Row("Checks", "is everything working?  ►", opens = { checks(app) }),
        )
    }

    private fun logins(app: MainActivity) = page(app, "Logins") { _ ->
        listOf(
            Row(info("Using now", Profiles.current(app)?.name ?: "…")),
            Row("Switch or add a profile", "►", opens = { Profiles.chooser(app) }),
            Row("Sign out of this profile", "►", opens = { Home.signOut(app) }),
        )
    }

    private fun watching(app: MainActivity) = page(app, "Watching") { redo ->
        /** Flips an on/off line; [shared]: on your other devices too. */
        fun flips(label: String, key: String, now: Boolean, shared: Boolean = true) = Row(label, onOff(now), action = {
            prefs(app).edit().putBoolean(key, !now).apply(); if (shared) syncOut(app); redo()
        })
        val own = player(app).pkg == Player.INTERNAL
        listOfNotNull(
            Row("Player", "◄ ${player(app).name} ►", action = {
                prefs(app).edit().putInt("player", (players.indexOf(player(app)) + 1) % players.size).apply(); redo()
            }),
            if (own) Row("Sound in this app's player", "◄ ${ClassicPlayerActivity.audioMode(app)} ►", action = { ClassicPlayerActivity.toggleAudioMode(app); redo() }) else null,
            Row("Subtitle language", "◄ ${subtitleLanguage(app).name} ►", action = {
                prefs(app).edit().putInt("subLang", (languages.indexOf(subtitleLanguage(app)) + 1) % languages.size).apply(); syncOut(app); redo()
            }),
            subsAddonRow(app),
            flips("Auto-play next episode", "autoNext", autoNext(app)),
            flips("Skip intros (start after them)", "skipIntros", skipIntros(app), shared = false),
            flips("Hide spoilers (episodes you haven't seen)", "hideSpoilers", hideSpoilers(app)),
            flips("Follow shows I start watching", "autoFollow", autoFollow(app)),
            SleepTimer.row(app),
            // A stick sends no alerts of its own: these are the phone's.
            if (app.isPhone) ntfyRow(app, redo) else null,
            Offline.settingsRow(app),
            // Drives are hidden; if this phone was already sharing its videos, it can still be switched off.
            if (PhoneShare.on(app)) PhoneShare.row(app) else null,
        )
    }

    private fun streams(app: MainActivity) = page(app, "Streams") { redo ->
        listOf(
            Row("Your streams (AIOStreams)", "►", opens = { StreamsSetup.screen(app) }),
            Row("Your add-ons", (Home.addonCount()?.let { "$it  " } ?: "") + "►", opens = { Home.addonsScreen(app) }),
            Row("Your keys", "TMDB, debrid, MDBList, Gemini  ►", opens = { keysScreen(app) }),
            Row("──── Play best on this device ────"),
            Row("Best quality to pick", "◄ ${Limits.height()} ►", action = { Limits.nextHeight(app); redo() }),
            Row("Biggest file to pick", "◄ ${Limits.size()} ►", action = { Limits.nextSize(app); redo() }),
            Row("Anything over these is only played when there's nothing smaller."),
            Row("Audio description", "◄ ${if (described(app)) "With, where there is one" else "Without"} ►", action = {
                prefs(app).edit().putBoolean(SoundPick.KEY, !described(app)).apply(); syncOut(app); redo()
            }),
        )
    }

    private fun catalogue(app: MainActivity) = page(app, "Catalogue") { redo ->
        listOf(
            Row("Your rows (AIOMetadata)", "►", opens = { RowsSetup.screen(app) }),
            Row("Show on Home", "►", opens = { homeLines(app) }),
            Row("Arrange your Index", "►", opens = { Arrange.screen(app) }),
            Row("Hide rows", "►", opens = { rowsScreen(app) }),
            Row("Watched films in lists", "◄ ${if (hideWatched(app)) "Hide them" else "Show with ●"} ►", action = {
                prefs(app).edit().putBoolean("hideWatched", !hideWatched(app)).apply(); syncOut(app); PosterHome.sift(); redo()
            }),
            Row("Rating filter on rows and lists", "◄ ${RowRating.label(rowRating(app))} ►", action = { nextRating(app); redo() }),
        ) + listOfNotNull(
            rowRating(app)?.let { r -> Row("Titles under it", "◄ ${if (r.sort) "Shown last" else "Left out"} ►", action = {
                prefs(app).edit().putString(RowRating.MODE, if (r.sort) "hide" else "sort").apply(); syncOut(app); PosterHome.sift(); redo()
            }) },
        ) + listOf(
            Row("Ratings", "which scores, order  ►", opens = { ratingsScreen(app) }),
            Row("Reload my rows and add-ons", action = { Home.reload(); app.toast("Reloading your rows and add-ons…") }),
        )
    }

    private fun appPage(app: MainActivity) = page(app, "App") { redo ->
        listOfNotNull(
            Row(Updates.available?.let { "Install build $it" } ?: "Check for updates", if (Updates.available != null) "ready  ►" else BuildConfig.VERSION_NAME, action = {
                if (Updates.available != null) Updates.install(app) else Updates.checkNow(app) { redo(); Updates.install(app) }
            }),
            Row("What's new", "►", opens = { WhatsNewUi.screen(BuildConfig.VERSION_CODE) }),
            if (PosterHome.onTv(app)) Row("Home", "◄ ${if (PosterHome.on(app)) "Posters" else "Text"} ►", action = {
                PosterHome.set(app, !PosterHome.on(app)); app.applyLook(); app.resetTo(Home.screen(app))
            }) else null,
            if (PosterHome.on(app)) Row("Posters slide along", onOff(PosterHome.slides(app)), action = { PosterHome.setSlides(app, !PosterHome.slides(app)); redo() }) else null,
            Row("Text size", "◄ ${Look.size(app).name} ►", action = { Look.nextSize(app); app.applyLook(); syncOut(app); redo() }),
            Row("Clock", "◄ ${Look.clock(app).name} ►", action = { Look.nextClock(app); app.updateClock(); redo() }),
            Row("Text size and clock for", "◄ ${if (lookLocal(app)) "This device only" else "All your devices"} ►", action = {
                val local = !lookLocal(app)
                prefs(app).edit().putBoolean("lookLocal", local).apply()
                if (!local) syncOut(app)   // back to shared: this device's become everyone's
                redo()
            }),
            Row("──── Your setup ────"),
            Row("Set up Stremonino", "step by step  ►", opens = { SetupWizard.screen(app) }),
            BackupUi.row(app),
            Row("Export my setup to another account", "►", opens = { Share.screen(app) }),
            Row("Import a setup from another account", "►", opens = { Share.importScreen(app) }),
            // Links are easier to send from a phone.
            if (app.isPhone) Row("Share Stremonino", "download links  ►", opens = { AppShare.screen(app) }) else null,
        )
    }

    private fun checks(app: MainActivity) = page(app, "Checks") { _ ->
        listOfNotNull(
            Row("Is everything working?", "check it all  ►", opens = { HealthScreen.screen(app) }),
            Row(info("Stream speed", SpeedCheck.summary(app)), "►", opens = { SpeedScreen.screen(app) }),
            Row("Last thing played in this app", "►", action = {
                android.app.AlertDialog.Builder(app).setTitle("Last thing played in this app")
                    .setMessage(ClassicPlayerActivity.lastAudioCheck(app)).setPositiveButton("OK", null).show()
            }),
            if (PosterHome.on(app)) Row("Poster speed", "►", opens = { PosterHome.speed(app) }) else null,
            Row("Device check", "►", opens = { DemoMenus.deviceCheck(app) }),
            Row("Timings", "►", opens = { Screen("Timings", Timings.lines().ifEmpty { listOf("Nothing timed yet" to "") }.map { (k, v) -> Row(info(k, v)) }) }),
        )
    }

    private fun ntfyRow(app: MainActivity, done: () -> Unit) = Row("Alerts also to ntfy", ntfyTopic(app).ifEmpty { "off" } + "  ►", action = {
        val input = android.widget.EditText(app).apply { setText(ntfyTopic(app)); setSingleLine(); hint = "a topic name only you know" }
        android.app.AlertDialog.Builder(app).setTitle("ntfy topic (empty: off)")
            .setMessage("Ready and new-episode alerts from this phone also go to ntfy.sh/<topic>. Subscribe to the same topic in the ntfy app or website on any device. Pick a long, unguessable name: anyone who knows it can read the alerts.")
            .setView(input)
            .setPositiveButton("Save") { _, _ ->
                val t = input.text.toString().trim().filter { it.isLetterOrDigit() || it == '-' || it == '_' }
                prefs(app).edit().putString("ntfyTopic", t).apply(); done()
                if (t.isNotEmpty()) Ntfy.send(app, "Stremonino alerts will arrive here")
            }
            .setNegativeButton("Cancel", null).show()
    })
}
