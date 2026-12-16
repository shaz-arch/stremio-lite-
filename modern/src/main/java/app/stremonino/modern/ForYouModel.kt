package app.stremonino.modern

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.stremiolite.AccountLibrary
import app.stremiolite.Following
import app.stremiolite.ForYou
import app.stremiolite.NextWatch
import app.stremiolite.Queue

/**
 * Classic's "For you": suggestions from what you watch (the shared [ForYou], from TMDB), rebuilt
 * once a day. Needs the TMDB key in Settings.
 */
object ForYouModel {
    var result by mutableStateOf<ForYou.Result?>(null)
        private set
    var building by mutableStateOf(false)
        private set
    var note by mutableStateOf("")
        private set
    private lateinit var prefs: SharedPreferences
    private var tried = 0L

    fun init(c: Context) {
        prefs = c.getSharedPreferences(Profiles.name("foryou"), Context.MODE_PRIVATE)
        result = ForYou.parse(prefs.getString("forYou", null))
    }

    fun hasKey() = Shared.text("tmdbKey").isNotBlank()

    /** Rebuilds if a day old (or [force]: new suggestions, not the same ones again). */
    fun refresh(force: Boolean = false) {
        if (BlueLine.on) return   // its rows are off: nothing to look up
        val key = Shared.text("tmdbKey")
        val have = result
        val now = System.currentTimeMillis()
        if (key.isBlank() || building || Account.authKey == null) return
        if (!force && have != null && now - have.at < ForYou.KEEP_MS) return
        if (!force && now - tried < 10 * 60_000L) return
        tried = now
        building = true
        note = if (force) "Finding new suggestions…" else ""
        val infos = AccountLibrary.infos().filter { it.type == "movie" || it.type == "series" }
        val recent = infos.filter { it.lastWatched > 0 }.sortedByDescending { it.lastWatched }.map { ForYou.Seed(it.id, it.type, it.name) }
        val favs = infos.filter { it.inLibrary }.sortedByDescending { it.updated }.map { ForYou.Seed(it.id, it.type, it.name) }
        val next = NextWatch.parse(AccountLibrary.raw(NextWatch.ID)).map { it.id }
        val exclude = (infos.filter { it.filmWatched || it.continuing || Following.started(it) }.map { it.id } + next).toSet()
        val avoid = if (force) have?.top?.map { it.id }?.toSet().orEmpty() else emptySet()
        val likes = LikesModel.all()
        val liked = likes.filter { it.verdict == app.stremiolite.Likes.UP }.reversed().map { ForYou.Seed(it.id, it.type, it.name) }
        val disliked = likes.filter { it.verdict == app.stremiolite.Likes.DOWN }.mapTo(HashSet()) { it.id }
        ModernPlatform.async({ app.stremiolite.Timings.time("For you: suggestions") { ForYou.build(key, recent, favs, exclude, avoid = avoid, liked = liked, disliked = disliked) } }) { r ->
            building = false
            r.onSuccess { res -> result = res; note = ""; prefs.edit().putString("forYou", ForYou.json(res)).apply() }
                .onFailure { note = "Couldn't find suggestions: " + app.stremiolite.Http.describe(it) }
            ForYouRows.fill()
        }
    }

    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    private val rebuild = Runnable { tried = 0; result?.let { result = ForYou.Result(it.top, it.because, it.favourites, 0L) }; refresh() }

    /**
     * A like or "Not for me" changed: that title leaves the rows at once, and the suggestions are
     * built again a little later (one rebuild for several changes in a row).
     */
    fun likesChanged() {
        ForYouRows.fill()
        main.removeCallbacks(rebuild)
        main.postDelayed(rebuild, 20_000)
    }

    fun forget() { result = null; if (::prefs.isInitialized) prefs.edit().clear().apply() }

    fun item(p: ForYou.Pick) = Queue.Item(
        p.id, p.type, p.name, p.year,
        listOf(if (p.type == "series") "Show" else "Film", p.year).filter { it.isNotBlank() }.joinToString(" · "), p.id,
    )
}
