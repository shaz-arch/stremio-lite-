package app.stremonino.modern

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.stremiolite.Languages
import app.stremiolite.Platform
import app.stremiolite.Sleep

/** Playing settings on this device (You › Playing): Autoplay and skipping intros. */
object PlaySettings {
    private lateinit var prefs: SharedPreferences
    var autoplay by mutableStateOf(true)
        private set
    var skipIntros by mutableStateOf(true)
        private set
    /**
     * When a title's page looks for streams (on this device): 0 straight away, 1 after a moment
     * (as Classic: only if you stay on the page), 2 only when you ask (Play best or Check streams).
     */
    var titleLook by mutableStateOf(1)
        private set
    val titleLookNames = listOf("straight away", "after a moment", "only when I ask")

    fun init(c: Context) {
        prefs = c.getSharedPreferences("playing", Context.MODE_PRIVATE)
        autoplay = prefs.getBoolean("autoplay", true)
        skipIntros = prefs.getBoolean("skipIntros", true)
        titleLook = prefs.getInt("titleLook", 1).coerceIn(0, 2)
        SubChoice.init(prefs)
    }

    fun toggleAutoplay() { autoplay = !autoplay; prefs.edit().putBoolean("autoplay", autoplay).apply() }
    fun nextTitleLook() { titleLook = (titleLook + 1) % 3; prefs.edit().putInt("titleLook", titleLook).apply() }
    fun toggleSkipIntros() { skipIntros = !skipIntros; prefs.edit().putBoolean("skipIntros", skipIntros).apply() }
}

/**
 * Subtitles chosen for one title (a film, or a whole show): a language and the add-on it came
 * from, off, or the file's own. Kept on this device; without one, your usual language is used.
 */
object SubChoice {
    const val OFF = "off"
    const val OWN = "own"
    private var prefs: SharedPreferences? = null
    var version by mutableIntStateOf(0)
        private set

    fun init(p: SharedPreferences) { prefs = p }

    /** "off", "own", "lang|addon" (addon may be ""), or null (your usual). */
    fun of(titleId: String): String? = null   // parked: subtitles are automatic (your language's file, else the video's own)

    fun set(titleId: String, v: String?) {
        prefs?.edit()?.apply { if (v == null) remove("sub:$titleId") else putString("sub:$titleId", v) }?.apply()
        version++
    }

    fun lang(titleId: String): app.stremiolite.Language? = of(titleId)?.takeIf { '|' in it }?.substringBefore('|')?.let { code ->
        Languages.all.firstOrNull { l -> l.codes.any { it.equals(code, true) } } ?: app.stremiolite.Language(Languages.name(code), listOf(code))
    }

    fun addon(titleId: String): String = of(titleId)?.takeIf { '|' in it }?.substringAfter('|').orEmpty()

    /** What the title page's Subtitles line says. */
    fun label(titleId: String, usual: String): String = when (val v = of(titleId)) {
        null -> "Your usual ($usual)"
        OFF -> "Off"
        OWN -> "The file's own"
        else -> Languages.name(v.substringBefore('|')) + (v.substringAfter('|').takeIf { it.isNotEmpty() }?.let { " · $it" } ?: "")
    }
}

/**
 * Autoplay: when an episode ends (or reaches its credits), the next starts after a short
 * countdown you can stop. The sleep timer can stop it ("after this one", or time's up).
 */
object Autoplay {
    private const val SECONDS = 10
    var next by mutableStateOf<Watch?>(null)
        private set
    var left by mutableIntStateOf(0)
        private set
    private var run = 0

    /** The episode after [w], from the order saved when [w] started (regular episodes only). */
    fun nextOf(w: Watch): Watch? {
        val n = w.nextVideoId ?: return null
        val regular = w.videoIds.filter { v -> v.split(':').let { p -> p.size >= 3 && (p[p.size - 2].toIntOrNull() ?: 0) > 0 } }
        val i = regular.indexOf(n)
        val after = if (i >= 0) regular.getOrNull(i + 1) else null
        return Watch(w.id, w.type, w.name, n, label(n), w.runtime, after, w.videoIds)
    }

    private fun label(v: String): String {
        val p = v.split(':')
        val s = p.getOrNull(p.size - 2)?.toIntOrNull() ?: return ""
        val e = p.lastOrNull()?.toIntOrNull() ?: return ""
        return "S%02dE%02d".format(s, e)
    }

    /**
     * Up next for [w]. [counting]: the episode played to its end, so it starts by itself after the
     * count. Without (you left the player in the credits): Up next waits for you, no count.
     */
    fun begin(w: Watch, counting: Boolean = true) {
        next = w
        left = if (counting) SECONDS else 0
        val mine = ++run
        Playback.look(w)   // streams found while the countdown runs
        if (!counting) return
        fun tick() {
            if (mine != run || next == null) return
            if (left <= 1) { go(); return }
            left--
            Platform.async.later(1_000) { tick() }
        }
        Platform.async.later(1_000) { tick() }
    }

    fun go() {
        val w = next ?: return
        stop()
        if (Sleep.timeUp()) { Playback.note("Sleep timer: stopped before the next episode"); return }
        Playback.playBest(w, 0)
    }

    fun stop() { run++; next = null }
}

/** The sleep timer on Modern (You › Sleep timer): when time's up, Stremonino comes back to the front so the player pauses. */
object SleepArm {
    var version by mutableIntStateOf(0)
        private set
    private var mine = 0
    private var app: Context? = null

    fun init(c: Context) { app = c.applicationContext }

    fun set(minutes: Int?) {
        if (minutes == null) Sleep.off() else Sleep.set(minutes)
        version++
        val m = ++mine
        val ms = Sleep.left() ?: return
        Platform.async.later(ms + 500) { fire(m) }
    }

    private fun fire(m: Int) {
        if (m != mine) return
        if (!Sleep.timeUp()) return
        version++
        Autoplay.stop()
        Playback.note("Sleep timer: time's up")
        // The player pauses when it loses the screen.
        if (Playback.playing()) runCatching {
            app?.startActivity(Intent(app, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
}
