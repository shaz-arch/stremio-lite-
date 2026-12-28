package app.stremonino.modern

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import androidx.activity.result.ActivityResultLauncher
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.foundation.background
import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import app.stremiolite.AccountLibrary
import app.stremiolite.Best
import app.stremiolite.PlayOutcome
import app.stremiolite.PlayPlace
import app.stremiolite.Pref
import app.stremiolite.Sleep
import app.stremiolite.Stream
import app.stremiolite.StreamFetch
import app.stremiolite.StreamMemory
import app.stremiolite.SubtitleFetch
import app.stremiolite.Languages
import app.stremiolite.Sub
import org.json.JSONArray
import org.json.JSONObject

/** A film or episode being played, kept until the player closes so the play can be filed. */
class Watch(
    val id: String,
    val type: String,
    val name: String,
    val videoId: String,
    /** "S01E05" for an episode, "" for a film. */
    val label: String,
    val runtime: String,
    val nextVideoId: String?,
    /** A show's episode ids in Stremio's order, for the account's watched marks. */
    val videoIds: List<String>,
) {
    val title get() = if (label.isEmpty()) name else "$name $label"

    fun json(): JSONObject = JSONObject().put("id", id).put("type", type).put("name", name).put("videoId", videoId)
        .put("label", label).put("runtime", runtime).put("next", nextVideoId ?: "").put("videoIds", JSONArray(videoIds))

    companion object {
        fun from(o: JSONObject) = Watch(
            o.optString("id"), o.optString("type"), o.optString("name"), o.optString("videoId"),
            o.optString("label"), o.optString("runtime"), o.optString("next").ifEmpty { null },
            o.optJSONArray("videoIds")?.let { a -> (0 until a.length()).map { a.optString(it) } } ?: emptyList(),
        )
    }
}

/**
 * Play best and playing: finding streams (the shared [StreamFetch]), picking the best (the shared
 * [Best], nudged towards the release the last episode played), playing it in VLC, and filing where
 * it got to on your account (the shared [PlayOutcome] and [AccountLibrary]).
 */
object Playback {
    const val VLC = "org.videolan.vlc"
    const val JUST = "com.brouken.player"
    /** mpv (mpv-android), Stremio's player: picks the video's own subtitles by the language set in its settings. */
    const val MPV = "is.xyz.mpv"

    /** The player's name, for lines and Settings. */
    fun playerName(p: String = player) = when (p) { OwnPlayer.ID -> "Stremonino"; JUST -> "Just Player"; MPV -> "mpv"; else -> "VLC" }

    /** Settings › Player: VLC → Just Player → mpv → VLC. */
    fun nextPlayer(): String = when (player) { OwnPlayer.ID -> VLC; VLC -> JUST; JUST -> MPV; else -> OwnPlayer.ID }

    /** The player (Settings › Player): VLC, or Just Player, which loads subtitle links itself. */
    var player by mutableStateOf(OwnPlayer.ID)
        private set
    fun choosePlayer(p: String) { player = p; prefs.edit().putString("player", p).apply() }
    fun installed(pkg: String): Boolean = runCatching { context?.packageManager?.getPackageInfo(pkg, 0) != null }.getOrDefault(false)

    /** Which film or episode the lines below are about, and its title. */
    var videoId by mutableStateOf("")
        private set
    var titleId by mutableStateOf("")
        private set
    /** What's happening, in a line ("Finding streams…", "Watched ✓"). */
    var status by mutableStateOf("")
        private set
    /** From when Play was pressed until Stremonino's player opens (0: not waiting), and what it's doing. */
    var readySince by mutableStateOf(0L)
    var readyStep by mutableStateOf("")
    /** When the lights came back up (back from the player), for the fade back in. */
    var lightsUpAt by mutableStateOf(0L)
    /** When the 3 · 2 · 1 began (0: still getting ready). It starts once the stream is ready to play. */
    var countFrom by mutableStateOf(0L)
        private set
    /** The lights-down count: three seconds from the moment it's ready, every time, straight into the player. */
    const val COUNTDOWN = 3_000L
    /** Getting ready longer than this: given up, the lights back up (never a curtain left frozen). */
    const val GIVE_UP = 40_000L
    /** Goes up with each stop (Back): a count or a wait from before it does nothing. */
    private var round = 0

    /** The curtain: from Play, "Getting ready" until the stream is ready, then the 3 · 2 · 1. */
    private fun lightsDown() { if (readySince == 0L) { readySince = System.currentTimeMillis(); countFrom = 0L; lightsUpAt = 0L } }
    /** Nothing to play after all: the lights straight back up. */
    private fun lightsUp() { readySince = 0L; countFrom = 0L }
    /** Ready: the 3 · 2 · 1 starts (if it hasn't), and [run] waits for its end; false when it's over (go on now). */
    private fun hold(run: () -> Unit): Boolean {
        if (readySince == 0L) return false
        val now = System.currentTimeMillis()
        if (countFrom == 0L) countFrom = now
        val left = countFrom + COUNTDOWN - now
        if (left <= 50) return false
        val mine = round
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ if (round == mine && !cancelled) run() }, left)
        return true
    }
    /** Getting ready that never got there: the lights up, said in the line and the Debug log. */
    fun gaveUp() {
        if (readySince == 0L) return
        app.stremiolite.DebugLog.add("Getting ready: gave up after ${GIVE_UP / 1000} s (${readyStep.ifEmpty { status }})")
        cancelled = true; round++; waiting = null
        lightsUp(); readyStep = ""
        status = "Didn't start in time: press Play to try again"
    }
    var fetch by mutableStateOf<StreamFetch?>(null)
        private set
    /** Goes up with each add-on's answer, so the stream panel redraws. */
    var answers by mutableIntStateOf(0)
        private set
    var picked by mutableStateOf<Stream?>(null)
        private set
    /** The binge nudge used for the current title: the release its last episode played. */
    var prefer by mutableStateOf<Pref?>(null)
        private set
    var minutes = 45.0
        private set

    private val tried = LinkedHashSet<String>()
    /** The next stream, from where it got to ([Long], ms; 0: where it was asked to start). */
    private var retry: ((Long) -> Boolean)? = null
    /** The player left the last stream because its only sound was audio description. */
    private var passed = false
    /** Another stream about as good as this one is left to try (only when Play best chose it). */
    fun canPass(): Boolean {
        val s = picked ?: return false
        val f = fetch ?: return false
        return retry != null && Best.worthMoving(s, f.found.filter { it.url !in tried && it.url !in bad }, minutes, prefer)
    }
    /** This stream has only audio description: remembered, and the next is tried when the player hands back. */
    fun pass() { picked?.let { app.stremiolite.SoundPick.noteOnly(it) }; passed = true }
    /** Back pressed while getting ready: nothing opens after all. */
    @Volatile private var cancelled = false

    /** Back while getting ready: the lights back up, and the player doesn't open. */
    fun cancel() {
        if (readySince == 0L) return
        cancelled = true; round++; waiting = null
        readySince = 0L; countFrom = 0L; readyStep = ""; status = ""
        app.stremiolite.DebugLog.add("Getting ready: stopped (Back)")
    }
    private lateinit var prefs: SharedPreferences
    lateinit var launcher: ActivityResultLauncher<Intent>
    private var context: Context? = null

    fun init(c: Context) {
        prefs = c.getSharedPreferences("playback", Context.MODE_PRIVATE)
        context = c.applicationContext
        PlayPlace.init(c.filesDir) { Profiles.currentId }
        if (PlayPlace.peek() != null) recoverSoon()
        // Stremonino's own player is everyone's to start with (once): VLC, Just Player and mpv stay as choices.
        if (!prefs.getBoolean("ownOffered", false)) prefs.edit().putString("player", OwnPlayer.ID).putBoolean("ownOffered", true).apply()
        player = prefs.getString("player", OwnPlayer.ID) ?: OwnPlayer.ID
    }

    /** The streams for [w] (fetching them if they aren't here yet), without playing. */
    fun look(w: Watch, fresh: Boolean = false) {
        if (!fresh && videoId == w.videoId && fetch != null) { status = summary(); return }
        begin(w)
        titleId = w.id
        status = "Checking streams…"
        fetch?.listen { if (videoId == w.videoId) status = summary() }
    }

    /** Play best: the best stream for [w], from [startAt] ms; if it doesn't play, the next best. */
    /** A locked profile: over its age limit, or bedtime / today's time used up (the parent PIN allows today). */
    private fun kidsStop(w: Watch, again: () -> Unit): Boolean {
        if (!Kids.allows(w.id)) { titleId = w.id; videoId = w.videoId; status = "Not for this profile: over its age limit (or not rated yet)"; return true }
        val why = Kids.blockedNow() ?: return false
        titleId = w.id; videoId = w.videoId; status = why
        Kids.checkTime(again)
        return true
    }

    /** Play best waiting for the search: [w] from [startAt] (null: not waiting). */
    private var waiting: Pair<Watch, Long>? = null

    fun playBest(w: Watch, startAt: Long) {
        // Already getting ready for this one: a second press does nothing (it used to start it again).
        if (readySince != 0L && videoId == w.videoId && !cancelled) {
            app.stremiolite.DebugLog.add("Play best: ${w.title}: already getting ready (press ignored)"); return
        }
        Autoplay.stop()   // one thing playing: a countdown left running can't start something else later
        if (kidsStop(w) { playBest(w, startAt) }) return
        // A Back before this one is over: this press plays (the flag left set kept the player from opening).
        cancelled = false; round++
        toPlayer = Perf.start("Play best: press to player")
        lightsDown()
        tried.clear()
        if (fetch?.done == true && videoId == w.videoId) { waiting = null; next(w, startAt); return }
        // The title page's search still going: that one, waited for (not thrown away and started again).
        if (fetch == null || videoId != w.videoId) begin(w)
        status = "Finding streams…"
        waiting = w to startAt
        follow()
    }

    /**
     * Play best waits on whichever search is current for its episode: if the title page starts
     * another (or the one waited on is replaced), the wait moves to it, so a finished search is
     * never missed. Once only: the search reports in many times.
     */
    private fun follow() {
        val (w, startAt) = waiting ?: return
        val mine = fetch ?: return
        if (videoId != w.videoId) return
        if (mine.done) { waiting = null; next(w, startAt); return }
        mine.listen {
            val now = waiting ?: return@listen
            if (cancelled || now.first.videoId != w.videoId) return@listen
            if (fetch !== mine) return@listen   // the new search has its own wait ([begin] calls this)
            if (!mine.done) status = "Finding streams… ${mine.found.size} so far"
            else { waiting = null; next(w, now.second) }
        }
    }

    /** One stream chosen from the list. */
    fun play(w: Watch, s: Stream, startAt: Long) {
        cancelled = false; round++; waiting = null
        Autoplay.stop()
        if (kidsStop(w) { play(w, s, startAt) }) return
        retry = null
        picked = s
        tried += s.url
        status = "Playing ${s.quality.trim()}…"
        lightsDown()
        start(s, w, startAt)
    }

    /**
     * A download, from this phone ([Offline]): [url] is the phone's own little server; [subFile]
     * a saved subtitle copy VLC can read, [subUrl] the same for Just Player or mpv.
     */
    fun playFile(w: Watch, url: String, subFile: String?, subUrl: String?, subLang: String, startAt: Long) {
        if (kidsStop(w) { playFile(w, url, subFile, subUrl, subLang, startAt) }) return
        if (readySince == 0L) { cancelled = false; round++ }
        lightsDown()
        if (hold { playFile(w, url, subFile, subUrl, subLang, startAt) }) return
        videoId = w.videoId; titleId = w.id
        picked = null; retry = null; tried.clear()
        status = "Playing your download" + (if (subLang.isNotEmpty()) " · ${Languages.name(subLang)} subtitles" else "")
        prefs.edit().putString("pending", w.json().toString()).putString("stream", url)
            .putLong("launched", System.currentTimeMillis()).apply()
        if (player == OwnPlayer.ID) {
            val off = subLang.isEmpty() || SubChoice.of(w.id) == SubChoice.OFF
            OwnPlayer.request = OwnPlayer.Request(url, w.name, w.label, startAt,
                listOfNotNull(subUrl?.let { OwnPlayer.Sub(it, subLang, Languages.name(subLang)) }), listOf("en", "eng"),
                if (off) emptyList() else listOf(subLang), off, videoId = w.videoId)
            PlayPlace.begin(w.videoId)
            try { launcher.launch(Intent(context, PlayerActivity::class.java)); Sleep.started(startAt); Kids.arm(); return } catch (e: Exception) { /* another player */ }
        }
        PlayPlace.clear()
        val video = Uri.parse(url)
        // The player may read the file (and its subtitles) only because it's told it can.
        fun grant(i: Intent): Intent = i.apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            clipData = android.content.ClipData.newRawUri("video", video).also { cd -> subUrl?.let { cd.addItem(android.content.ClipData.Item(Uri.parse(it))) } }
        }
        val just = (player == JUST || player == MPV) && installed(player)
        val tries = if (just) listOf(Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(video, "video/*")
            setPackage(player)
            putExtra("title", w.title)
            if (subUrl != null) {
                val u = Uri.parse(subUrl)
                putExtra("subs", arrayOf<android.os.Parcelable>(u))
                putExtra("subs.name", arrayOf(Languages.name(subLang)))
                putExtra("subs.enable", arrayOf<android.os.Parcelable>(u))
            }
            putExtra("return_result", true)
            if (startAt > 0) putExtra("position", startAt.toInt())
        }) else listOf(vlcIntent(url, w.title, startAt, true, subFile), vlcIntent(url, w.title, startAt, false, subFile))
        for (i in tries + Intent.createChooser(grant(Intent(Intent.ACTION_VIEW).setDataAndType(video, "video/*")), "Play with")) {
            try { launcher.launch(grant(i)); Sleep.started(startAt); Kids.arm(); return } catch (e: Exception) { /* the next way */ }
        }
        status = "No video player found: install VLC."
        lightsUp()
    }

    /** When the current look ([fetch]) started, so a title page reopened later looks again. */
    var lookedAt = 0L
        private set

    /** The next episode's streams, looked for while Up next shows in the player (its id, the search). */
    private var ahead: Pair<String, StreamFetch>? = null
    private var aheadFrom: String? = null

    /** Called from the player at the credits: the episode after the one playing, its streams found now. */
    fun lookAhead() {
        val raw = prefs.getString("pending", null) ?: return
        if (raw == aheadFrom) return
        aheadFrom = raw
        val w = runCatching { Watch.from(JSONObject(raw)) }.getOrNull() ?: return
        if (w.type != "series") return
        val n = Autoplay.nextOf(w) ?: return
        if (ahead?.first == n.videoId) return
        val t0 = System.currentTimeMillis()
        val f = StreamFetch(n.type, n.videoId, HomeModel.addons)
        var said = false
        f.listen { if (f.done && !said) { said = true; app.stremiolite.DebugLog.add("Up next: ${n.title}: ${f.found.size} streams found ahead in ${app.stremiolite.DebugLog.ms(t0)}") } }
        ahead = n.videoId to f
    }

    private fun begin(w: Watch) {
        cancelled = false
        lookedAt = System.currentTimeMillis()
        videoId = w.videoId
        titleId = w.id
        picked = null
        tried.clear()
        retry = null
        prefer = if (w.type == "series") StreamMemory.lastFor(w.id) else null
        minutes = Best.minutes(w.runtime) ?: if (w.type == "movie") 110.0 else 45.0
        doneAt = 0L
        if (PlaySettings.skipIntros && ':' in w.videoId && app.stremiolite.Skips.known(w.videoId) == null)
            app.stremiolite.Platform.async.background({ app.stremiolite.Skips.find(w.videoId) }) { }
        // Subtitles in your language (Settings › Subtitles, from Classic), found while the streams are.
        // (Always, so the title's Subtitles choice can list them even when set to Off or the file's own.)
        subs = SubtitleFetch.get(w.type, w.videoId, HomeModel.addons).also { s -> s.listen { answers++ } }
        // Found ahead during the credits: that search, not a new one.
        val early = ahead?.takeIf { it.first == w.videoId }?.second
        ahead = null
        val f = early ?: StreamFetch(w.type, w.videoId, HomeModel.addons)
        if (early != null) app.stremiolite.DebugLog.add("Play best: ${w.title}: using the streams found during the credits (${early.found.size}${if (early.done) "" else ", still looking"})")
        val searchStart = System.currentTimeMillis()
        verified = 0
        fetch = f
        // Play best waiting on a search this one replaces: it waits on this one now.
        if (waiting?.first?.videoId == w.videoId) app.stremiolite.Platform.async.later(0) { follow() }
        f.listen {
            answers++
            if (f.done && doneAt == 0L) {
                doneAt = System.currentTimeMillis()
                app.stremiolite.DebugLog.add("Title page search: " + w.name + " · " + f.found.size + " found in " + app.stremiolite.DebugLog.ms(searchStart) +
                    (f.failsafeLine()?.let { " · $it" } ?: ""))
                // What this search found, once its pick is tested to open, is the title's status too:
                // Continue watching, the Basket and the Wait buttons go by it at once (and your other
                // devices, through the account), so they never disagree with this page.
                verify(w.videoId, f) { opened ->
                    if (opened != null && f.failsafeLine() == null) app.stremiolite.NextStatus.mainOpenedAt = System.currentTimeMillis()
                    app.stremiolite.DebugLog.add("  " + w.name + ": " + (opened?.let { "plays: " + it.summary } ?: if (f.found.isEmpty()) "no stream right now" else "none of the best few opens"))
                    app.stremiolite.NextStatus.found(w.videoId, if (opened != null) f.found.size else 0, opened?.summary.orEmpty())
                    MyQueue.saveChecks()
                    QueueNav.checked++
                }
            }
        }
    }

    private var subs: SubtitleFetch? = null

    /** Your usual subtitle language (Settings › Subtitles, from Classic). */
    fun usualLanguage() = Languages.all.getOrElse(Shared.int("subLang", 1)) { Languages.all[1] }

    /** This title's language: chosen for it ([SubChoice]), else your usual; none when set Off or to the file's own. */
    private fun language(): app.stremiolite.Language {
        val c = SubChoice.of(titleId)
        if (c == SubChoice.OFF || c == SubChoice.OWN) return Languages.all[0]
        return SubChoice.lang(titleId) ?: usualLanguage()
    }

    /** The subtitles found in this title's language, the chosen add-on's first. */
    private fun mineFound(): List<Sub> {
        val lang = language()
        if (lang.codes.isEmpty()) return emptyList()
        val want = SubChoice.addon(titleId)
        return subs?.found?.toList().orEmpty().filter { Languages.matches(it, lang) }.sortedBy { if (want.isNotEmpty() && it.addon == want) 0 else 1 }
    }

    /** The subtitle VLC gets: the first found in this title's language. */
    private fun subtitle(): Sub? = mineFound().firstOrNull()

    /** Every subtitle found for what's showing (for choosing one), and whether all add-ons have answered. */
    fun subsFound(): List<Sub> = subs?.found?.toList().orEmpty()
    fun subsDone(): Boolean = subs?.done == true

    /** When nothing in your language was found: the hint that the file may have its own. */
    private fun ownHint(s: Stream?): String {
        if (SubChoice.of(titleId) == SubChoice.OWN) return "using the file's own subtitles"
        return app.stremiolite.OwnSubs.note(s, (SubChoice.lang(titleId) ?: usualLanguage()).name)
    }

    /** A line of its own on the title page (the sleep timer, Autoplay stopping). */
    fun note(text: String) { status = text }

    /** A player is open now (launched, not yet back). */
    fun playing(): Boolean = prefs.getString("pending", null) != null

    /** 0 = not tested yet, 1 = testing, 2 = Play best's pick tested (or none opened). */
    private var verified by mutableIntStateOf(0)

    /** Check streams, as Play best does: tests that the pick really opens, and the next ones if it doesn't. */
    private fun verify(vid: String, f: StreamFetch, done: (Stream?) -> Unit = {}) {
        verified = 1
        fun step(n: Int) {
            if (videoId != vid) return
            val s = Best.pick(f.found.filter { it.url !in bad }, minutes, prefer)
            if (s == null || n >= 3) { verified = 2; answers++; if (videoId == vid && !playing() && status.contains("streams found")) status = summary(); done(null); return }
            app.stremiolite.Platform.async.background({ app.stremiolite.StreamCheck.broken(s.url) }) { r ->
                if (r.getOrDefault(false)) { bad += s.url; step(n + 1) }
                else { verified = 2; answers++; if (videoId == vid && !playing() && status.contains("streams found")) status = summary(); done(s) }
            }
        }
        step(0)
    }

    /** Streams found not to open (a tiny clip, an error): Play best passes them by, the list warns. */
    private val bad = java.util.Collections.synchronizedSet(HashSet<String>())

    /** "⚠ …" for a stream in the list: one that doesn't open, or a not-cached one that may be slow to start. */
    fun warning(s: Stream): String = when {
        s.url in bad -> "⚠ didn't open: a placeholder clip, not the film"
        s.cached == false -> "⚠ not cached: may take a while to start, or not play"
        else -> ""
    }

    /** What was sent with the last play ("English subtitles (SubSense)"), kept for the line after the player closes. */
    private var subNote = ""

    /** When every add-on had answered (0 = still finding). */
    private var doneAt = 0L

    /** How long finding the streams took, in seconds (so far, while still finding). */
    fun seconds(): Long {
        val f = fetch ?: return 0
        return ((if (doneAt > 0) doneAt else System.currentTimeMillis()) - f.started) / 1000
    }

    /** Where the look for streams for [vid] is, on this visit (the title page's line and Play best's colour). */
    enum class Look { IDLE, FINDING, FOUND, NONE }
    fun lookOf(vid: String?): Look {
        @Suppress("UNUSED_VARIABLE") val s = status
        val f = fetch ?: return Look.IDLE
        if (vid == null || videoId != vid) return Look.IDLE
        if (!f.done || verified == 1) return Look.FINDING
        return if (Best.pick(f.found.filter { it.url !in bad }, minutes, prefer) != null) Look.FOUND else Look.NONE
    }
    /** The streams found so far for the current look, and what Play best would play ("1080p H.264 WEB-DL"). */
    fun foundCount() = fetch?.found?.size ?: 0
    fun bestSummary(): String = fetch?.let { f -> Best.pick(f.found.filter { it.url !in bad }, minutes, prefer)?.summary }.orEmpty()

    /** This page's search for [vid] is done and tested, and nothing Play best would pick opens. */
    fun noneOpens(vid: String?): Boolean {
        val f = fetch ?: return false
        return vid != null && videoId == vid && f.done && verified == 2 && Best.pick(f.found.filter { it.url !in bad }, minutes, prefer) == null
    }

    private fun summary(): String {
        val f = fetch ?: return ""
        if (!f.done) return "Finding streams… ${f.found.size} so far"
        val best = Best.pick(f.found.filter { it.url !in bad }, minutes, prefer)
        val anyPick = Best.pick(f.found, minutes, prefer) != null
        return when {
            f.found.isEmpty() -> "No streams yet. Tell me when one is available, below."
            best == null && anyPick && verified == 2 -> "${f.found.size} found, but none opens (placeholder clips, not the film): Wait for a stream"
            best == null -> "${f.found.size} found, none Play best would pick (see Choose a stream)"
            verified == 1 -> "${f.found.size} streams found in ${seconds()} s · checking Play best's pick opens…"
            else -> "${f.found.size} streams found in ${seconds()} s · Play best would play: ${best.summary}" + if (verified == 2) " ✓ opens" else ""
        } + (f.failsafeLine()?.let { " · fail-safe used" } ?: "") + subtitleLine().let { if (it.isEmpty()) "" else " · $it" }
    }

    /** "English subtitles: 3 found (SubSense)", as Classic's Subtitles line; "" with subtitles off. */
    fun subtitleLine(): String {
        when (SubChoice.of(titleId)) {
            SubChoice.OFF -> return "subtitles off for this title"
            SubChoice.OWN -> return "subtitles: the file's own (pick them in the player)"
        }
        val lang = language()
        if (lang.codes.isEmpty()) return ""
        val s = subs ?: return "subtitles: still looking"
        val mine = mineFound()
        val best = fetch?.let { f -> Best.pick(f.found, minutes, prefer) }
        val hint = ownHint(best).let { if (it.isEmpty()) "" else " · $it" }
        return when {
            mine.isNotEmpty() -> "${lang.name} subtitles: ${mine.size} found (" + mine.map { it.addon }.distinct().joinToString(", ") + ")"
            !s.done -> "subtitles: still looking"
            s.found.isEmpty() -> "no subtitle files found$hint"
            else -> "no ${lang.name} subtitle files (${s.found.size} in other languages)$hint"
        }
    }

    /** "S02E06" when [s]'s name names only other episodes than [w]'s (null: fine, or it doesn't say). */
    /** Whether [s] could be [videoId] (an episode's stream naming only other episodes can't). */
    fun rightEpisode(type: String, videoId: String, s: Stream): Boolean =
        wrongEpisode(Watch("", type, "", videoId, "", "", null, emptyList()), s) == null

    private fun wrongEpisode(w: Watch, s: Stream): String? {
        if (w.type != "series") return null
        val p = w.videoId.split(':')
        val ws = p.getOrNull(p.size - 2)?.toIntOrNull() ?: return null
        val we = p.lastOrNull()?.toIntOrNull() ?: return null
        val named = Regex("""S(\d{1,2})[ ._-]?E(\d{1,3})(?:[ ._-]?(?:-|E)[ ._-]?E?(\d{1,3}))?""").findAll(s.text).toList()
        if (named.isEmpty()) return null
        val fits = named.any { m ->
            val ns = m.groupValues[1].toInt(); val a = m.groupValues[2].toInt(); val b = m.groupValues[3].toIntOrNull() ?: a
            ns == ws && we in minOf(a, b)..maxOf(a, b)
        }
        return if (fits) null else named.first().value
    }

    private fun next(w: Watch, startAt: Long, checked: Boolean = false) {
        val f = fetch ?: return
        val s = Best.pick(f.found.filter { it.url !in tried && it.url !in bad }, minutes, prefer)
        if (s == null) {
            status = if (f.found.isEmpty()) "No streams found for this one yet." else "None of the streams played. Choose one from the list."
            lightsUp()
            return
        }
        // A quick look that it's the real thing (not a "not cached" clip) before handing it to the player.
        if (!checked) {
            status = "Checking the stream opens…"
            app.stremiolite.Platform.async.background({ app.stremiolite.StreamCheck.broken(s.url) }) { r ->
                if (r.getOrDefault(false)) { bad += s.url; status = "Skipped a stream that doesn't open: trying the next…"; next(w, startAt) }
                else next(w, startAt, checked = true)
            }
            return
        }
        // An episode's stream must be that episode: one whose name says another (a season pack's wrong
        // file, an add-on's mix-up) is passed over, so the next episode never replays the last one.
        wrongEpisode(w, s)?.let { other ->
            bad += s.url
            app.stremiolite.DebugLog.add("Play best: passed over a stream for $other when ${w.label} was wanted")
            next(w, startAt); return
        }
        tried += s.url
        picked = s
        passed = false
        status = "Playing ${s.quality.trim()}…"
        app.stremiolite.DebugLog.add("Play best: ${w.name} ${w.label}".trim() + " · " + s.quality.trim() + " " + s.size)
        retry = { at ->
            val more = Best.pick(f.found.filter { it.url !in tried }, minutes, prefer) != null
            if (more) { status = if (passed) "Audio description only: trying the next stream…" else "That stream stopped: trying the next…"; passed = false; next(w, if (at > 5_000) at else startAt) }
            more
        }
        start(s, w, startAt)
    }

    private fun vlcIntent(url: String, title: String, startAt: Long, direct: Boolean, subFile: String?) = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(Uri.parse(url), "video/*")
        putExtra("title", title)
        // A file on the device: VLC can't load a subtitle link ([SubtitleFile]); it switches to it over the film's own tracks.
        if (!subFile.isNullOrEmpty()) putExtra("subtitles_location", subFile)
        // VLC reports where playback stopped when it's started for a result.
        putExtra("return_result", true)
        if (direct) setComponent(ComponentName(VLC, "org.videolan.vlc.gui.video.VideoPlayerActivity")) else setPackage(VLC)
        if (startAt > 0) putExtra("position", startAt) else if (direct) putExtra("from_start", true)
    }

    /** Gives the subtitles up to 20s more if they're still coming (as Stremio waits for them), then plays. */
    /** Play best's timing, finished when the player opens. */
    private var toPlayer: (() -> Unit)? = null

    /** When this play began and where from (for Your habits: sittings, time to play). */
    private var sessionAt = 0L
    private var sessionFrom = -1L

    private fun start(s: Stream, w: Watch, startAtAsked: Long) {
        toPlayer?.invoke(); toPlayer = null
        sessionAt = System.currentTimeMillis(); sessionFrom = startAtAsked
        runCatching { app.stremiolite.Events.add("play", w.id) }
        // An episode from the start: after its recap and intro, when they're known (You › Playing).
        val opening = if (startAtAsked == 0L && PlaySettings.skipIntros && ':' in w.videoId)
            app.stremiolite.Skips.known(w.videoId)?.let { app.stremiolite.Skips.startAfterOpening(it) } ?: 0L else 0L
        val startAt = if (opening > 0) opening else startAtAsked
        if (opening > 0) status = status + " · skipping the intro (from " + PlayOutcome.clock(opening) + ")"
        // Asked again at Play when the earlier ask (from opening the page) found nothing or ran before
        // the add-ons had loaded, as Classic does each time its play screen opens.
        if (language().codes.isNotEmpty() && subtitle() == null && subs?.done != false) subs = SubtitleFetch.get(w.type, w.videoId, HomeModel.addons)
        val f = subs
        val playing = status
        if (f == null || f.done || subtitle() != null) { launch(s, w, startAt, playing); return }
        status = "Finding subtitles…"
        var went = false
        val mine = round
        // Only for this play: never after a Back, or after the player has come and gone.
        val go = { if (!went && round == mine && !cancelled) { went = true; launch(s, w, startAt, playing) } }
        f.listen { if (f.done || subtitle() != null) go() }
        app.stremiolite.Platform.async.later(20_000) { go() }
    }

    /**
     * Just Player or mpv: take the subtitle links as they are (MX Player's way), the first in your
     * language switched on. With none in your language, none are sent, so the player picks the
     * video's own (mpv by the language set in its settings).
     */
    private fun justIntent(url: String, title: String, startAt: Long, pkg: String = JUST): Intent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(Uri.parse(url), "video/*")
        setPackage(pkg)
        putExtra("title", title)
        val mine = mineFound().take(8)
        if (mine.isNotEmpty()) {
            val uris: Array<android.os.Parcelable> = mine.map { Uri.parse(it.url) as android.os.Parcelable }.toTypedArray()
            putExtra("subs", uris)
            putExtra("subs.name", mine.map { Languages.name(it.lang) + " · " + it.addon }.toTypedArray())
            putExtra("subs.enable", arrayOf(uris.first()))
        }
        putExtra("return_result", true)
        if (startAt > 0) putExtra("position", startAt.toInt())
    }

    private fun launch(s: Stream, w: Watch, startAt: Long, playing: String, subFile: String? = null) {
        if (player != OwnPlayer.ID && hold { launch(s, w, startAt, playing, subFile) }) return
        if (player == OwnPlayer.ID) { launchOwn(s, w, startAt, playing); return }
        if ((player == JUST || player == MPV) && installed(player)) { launchJust(s, w, startAt, playing); return }
        val first = subtitle()
        // VLC only takes a subtitle file on the device: fetch it and save it first.
        if (first != null && subFile == null) {
            status = "Getting subtitles…"
            val urls = listOf(first.url) + subs?.found?.toList().orEmpty().filter { it !== first && Languages.matches(it, language()) }.map { it.url }
            val c = context
            app.stremiolite.Platform.async.background({
                app.stremiolite.SubtitleFile.fetchFirst(urls)?.let { g -> c?.let { SubtitleSave.save(it, app.stremiolite.SubtitleFile.name(w.videoId, first.lang, g.ext), g.bytes) } }
            }) { r -> launch(s, w, startAt, playing, r.getOrNull().orEmpty()) }
            return
        }
        status = playing
        PlayPlace.clear()
        prefs.edit().putString("pending", w.json().toString()).putString("stream", s.url)
            .putLong("launched", System.currentTimeMillis()).apply()
        val sub = subtitle()
        val all = subs?.found?.size ?: 0
        val mine = subs?.found?.count { Languages.matches(it, language()) } ?: 0
        subNote = when {
            sub != null && subFile.isNullOrEmpty() -> "${Languages.name(sub.lang)} subtitles found ($mine) but none would download"
            sub != null -> "${Languages.name(sub.lang)} subtitles ($mine found, ${sub.addon})"
            SubChoice.of(titleId) == SubChoice.OFF -> "subtitles off"
            SubChoice.of(titleId) == SubChoice.OWN -> "the file's own subtitles (pick them in VLC)"
            language().codes.isEmpty() -> ""
            subs?.done != true -> "subtitles still coming"
            all == 0 -> "no subtitle files found" + ownHint(s).let { if (it.isEmpty()) "" else " · $it" }
            else -> "no ${language().name} subtitle files ($all in other languages)" + ownHint(s).let { if (it.isEmpty()) "" else " · $it" }
        }
        if (subNote.isNotEmpty()) status += " · $subNote"
        val tries = listOf(vlcIntent(s.url, w.title, startAt, true, subFile), vlcIntent(s.url, w.title, startAt, false, subFile))
        for (i in tries) {
            try {
                launcher.launch(i)
                Sleep.started(startAt); Kids.arm()
                return
            } catch (e: ActivityNotFoundException) {
                // the next way
            } catch (e: SecurityException) {
                // the next way
            }
        }
        // No VLC: let Android offer whatever plays video.
        try {
            launcher.launch(Intent.createChooser(Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse(s.url), "video/*"), "Play with"))
            Sleep.started(startAt); Kids.arm()
        } catch (e: Exception) {
            status = "No video player found: install VLC."
        }
    }

    /**
     * Stremonino's own player: the subtitles found in your language (up to six, the chosen add-on's
     * first, the first switched on), and the languages to choose from the file itself: English sound,
     * subtitles in your language (the file's own when no add-on had any).
     */
    private fun launchOwn(s: Stream, w: Watch, startAt: Long, playing: String) {
        if (cancelled) return
        status = playing
        if (readySince == 0L) readySince = System.currentTimeMillis()
        // The next episode's previews, made while this one plays.
        PreviewPrefetch.nextEpisode(w)
        prefs.edit().putString("pending", w.json().toString()).putString("stream", s.url)
            .putLong("launched", System.currentTimeMillis()).apply()
        val choice = SubChoice.of(titleId)
        val mine = mineFound().take(6)
        val usual = SubChoice.lang(titleId) ?: usualLanguage()
        val off = choice == SubChoice.OFF || usual.codes.isEmpty()
        subNote = when {
            off -> "subtitles off"
            mine.isNotEmpty() -> "${Languages.name(mine[0].lang)} subtitles (${mine.size} found, ${mine[0].addon})"
            else -> "${usual.name} subtitles from the file, if it has them"
        }
        status += " · $subNote"
        val c = context ?: return
        fun go(subs: List<OwnPlayer.Sub>) {
            if (cancelled) return
            if (hold { go(subs) }) return
            OwnPlayer.request = OwnPlayer.Request(
                s.url, w.name, listOf(w.label, s.quality.trim()).filter { it.isNotEmpty() }.joinToString("  ·  "), startAt,
                subs, audio = listOf("en", "eng"), text = if (off) emptyList() else usual.codes, subsOff = off,
                videoId = w.videoId,
                facts = run {
                    val f = runCatching { app.stremiolite.TitleDetails.known(w.type, w.id.substringBefore(':')) }.getOrNull()
                    listOf(f?.rating?.takeIf { it.isNotBlank() }?.let { "★ $it" }.orEmpty(), AgeNow.of(w.id.substringBefore(':'), f?.certification.orEmpty()))
                        .filter { it.isNotBlank() }.joinToString("  ·  ")
                },
                titleId = w.id, type = w.type, name = w.name,
                // "Liked it?" at the end: a film, or a show's season finale or latest episode; not if already rated.
                // (The after-watch survey has taken the place of "Liked it?" at the end.)
                askLike = false,
                // Up next at the credits: only when Autoplay is on and the sleep timer isn't stopping after this one.
                nextLabel = if (w.type == "series" && PlaySettings.autoplay && !Sleep.stopsNext()) Autoplay.nextOf(w)?.label?.ifEmpty { null } else null,
            )
            readyStep = "opening the player"
            try {
                PlayPlace.begin(w.videoId)
                launcher.launch(Intent(c, PlayerActivity::class.java), androidx.core.app.ActivityOptionsCompat.makeCustomAnimation(c, android.R.anim.fade_in, android.R.anim.fade_out))
                Sleep.started(startAt); Kids.arm()
            } catch (e: Exception) {
                lightsUp()
                status = "The player didn't open: " + (e.message ?: "unknown")
            }
        }
        readyStep = if (mine.isEmpty()) "opening the player" else "fetching subtitles"
        if (mine.isEmpty()) { go(emptyList()); return }
        // Each subtitle fetched here first, unpacked and checked (as for VLC), and handed over as a
        // file of the right kind: links straight from add-ons were loaded but showed nothing.
        val dir = java.io.File(c.cacheDir, "subtitles").apply { mkdirs(); listFiles()?.forEach { it.delete() } }
        app.stremiolite.Platform.async.background({
            mine.take(3).mapIndexedNotNull { i, sub ->
                val g = app.stremiolite.SubtitleFile.fetchFirst(listOf(sub.url)) ?: return@mapIndexedNotNull null
                val f = java.io.File(dir, "$i." + app.stremiolite.SubtitleFile.name(w.videoId, sub.lang, g.ext)).apply { writeBytes(g.bytes) }
                val mime = when (g.ext) { "vtt" -> androidx.media3.common.MimeTypes.TEXT_VTT; "ass" -> androidx.media3.common.MimeTypes.TEXT_SSA; else -> androidx.media3.common.MimeTypes.APPLICATION_SUBRIP }
                OwnPlayer.Sub(android.net.Uri.fromFile(f).toString(), sub.lang, Languages.name(sub.lang) + " · " + sub.addon, mime)
            }
        }) { r ->
            val got = r.getOrNull().orEmpty()
            app.stremiolite.DebugLog.add("Player: subtitles fetched ${got.size} of ${minOf(mine.size, 3)}")
            go(got)
        }
    }

    private fun launchJust(s: Stream, w: Watch, startAt: Long, playing: String) {
        status = playing
        PlayPlace.clear()
        prefs.edit().putString("pending", w.json().toString()).putString("stream", s.url)
            .putLong("launched", System.currentTimeMillis()).apply()
        val sub = subtitle()
        val mine = subs?.found?.count { Languages.matches(it, language()) } ?: 0
        val name = playerName()
        subNote = when {
            sub != null -> "${Languages.name(sub.lang)} subtitles ($mine found, ${sub.addon}) · $name"
            language().codes.isEmpty() -> name
            subs?.done != true -> "subtitles still coming · $name"
            player == MPV -> "no ${language().name} subtitle files: mpv picks the video's own ${language().name} · $name"
            else -> "no ${language().name} subtitle files: the player picks the video's own · $name"
        }
        status += " · $subNote"
        try {
            launcher.launch(justIntent(s.url, w.title, startAt, player))
            Sleep.started(startAt); Kids.arm()
        } catch (e: Exception) {
            status = "$name didn't open: choose another player in You."
            lightsUp()
        }
    }

    private val later = android.os.Handler(android.os.Looper.getMainLooper())

    private fun pendingWatch() = prefs.getString("pending", null)?.let { s -> runCatching { Watch.from(JSONObject(s)) }.getOrNull() }

    private fun file(w: Watch, p: PlayPlace.Place, done: Boolean) = AccountLibrary.recordPlay(
        Account.authKey, w.id, w.type, w.name, w.videoId, pos = p.at, dur = p.length, done = done, positionKnown = true,
        videoIds = w.videoIds, alsoDone = emptySet(), nextVideoId = w.nextVideoId, now = p.time,
    )

    /** Leaving the app with a film in its own player: the place on the account now, as it may never come back to say so. */
    fun left(p: PlayPlace.Place) {
        val w = pendingWatch()?.takeIf { it.videoId == p.video } ?: return
        if (p.at < 5_000 || PlayPlace.finished(p)) return   // watched: filed as such when the app is next opened
        file(w, p, false)
        PlayPlace.note(p.video, p.at, p.length, filed = true, now = true)
    }

    /**
     * Files the last play from the place kept as it played ([PlayPlace]): the player was closed for you (Home,
     * then the app's icon) or the app was shut down behind it, so its result is empty or never came.
     */
    private fun recovered() {
        val p = PlayPlace.peek() ?: return
        val w = pendingWatch()
        val launched = prefs.getLong("launched", 0)
        if (launched > 0 && p.time > launched) Kids.addTime(p.time - launched)
        Kids.disarm()
        prefs.edit().remove("pending").remove("stream").remove("launched").apply()
        PlayPlace.clear()
        retry = null
        if (w == null || w.videoId != p.video || !p.shown) return
        val ended = PlayPlace.finished(p)
        val wanted = PlayPlace.wants(p, Library.info(w.id))
        if (!wanted && !p.filed) return
        if (ended) Offline.watched(w.videoId)
        runCatching { app.stremiolite.ViewLog.add(w.id, w.type, w.videoId, p.at, p.length, ended, sessionFrom, sessionAt) }
        runCatching { app.stremiolite.Signals.played(w.id, w.type, w.name, p.at, p.length, ended, w.type == "movie" && Library.info(w.id)?.filmWatched == true) }
        if (wanted) file(w, p, ended)
        app.stremiolite.DebugLog.add("Played: ${w.name} ${w.label} to ${PlayOutcome.clock(p.at)}" + (if (ended) " (ended)" else "") + " (the app was left with it open)")
        status = if (ended) "Watched ✓" else "Stopped at " + PlayOutcome.clock(p.at)
    }

    /** The app was shut down with a film open: filed once the account's own copy is in (a phone may be further on by now). */
    private fun recoverSoon(tries: Int = 0) {
        later.postDelayed({
            if (PlayPlace.playing || PlayPlace.peek() == null) return@postDelayed
            if (AccountLibrary.lastPull == 0L && tries < 10) recoverSoon(tries + 1) else recovered()
        }, 2_000)
    }

    /** The player closed: judge how it went and file it. */
    fun returned(data: Intent?) {
        if (data?.extras == null && PlayPlace.peek() != null) {
            readySince = 0L; countFrom = 0L; lightsUpAt = System.currentTimeMillis(); round++; waiting = null
            recovered(); return
        }
        PlayPlace.clear()
        // Back from the player: the lights come back up.
        readySince = 0L; countFrom = 0L; lightsUpAt = System.currentTimeMillis()
        // Anything still waiting from before the player opened (a subtitle wait, a count) does nothing now.
        round++; waiting = null
        val raw = prefs.getString("pending", null)
        val launched = prefs.getLong("launched", 0)
        // A locked profile's watching time for today; the bedtime watch stops.
        if (launched > 0) Kids.addTime(System.currentTimeMillis() - launched)
        Kids.disarm()
        prefs.edit().remove("pending").remove("stream").remove("launched").apply()
        val w = raw?.let { runCatching { Watch.from(JSONObject(it)) }.getOrNull() } ?: return
        val extras = data?.extras
        fun num(vararg keys: String): Long? = keys.firstNotNullOfOrNull { k -> (extras?.get(k) as? Number)?.toLong() }
        val known = Library.info(w.id)?.takeIf { it.videoId == w.videoId }?.duration
        val o = PlayOutcome.judge(
            position = num("extra_position", "position"),
            reportedDuration = num("extra_duration", "duration"),
            knownDuration = known,
            endByCompletion = extras?.getString("end_by") == "playback_completion" ||
                (data?.action == "is.xyz.mpv.MPVActivity.result" && extras?.containsKey("position") != true),
            launched = launched, runtime = w.runtime, videoId = w.videoId,
        )
        videoId = w.videoId
        titleId = w.id
        if (o.failed || extras?.getBoolean("own_failed") == true) {
            val r = retry
            retry = null
            if (r?.invoke(o.position ?: 0) == true) return
            status = "That stream didn't play. Choose another from the list."
            // Watched a while before it stopped: where it got to is still kept.
            if ((o.position ?: 0) < 60_000) return
        }
        retry = null
        // Reaching the credits counts as the end (for Autoplay and the watched mark).
        val credits = app.stremiolite.Skips.known(w.videoId)?.let { app.stremiolite.Skips.creditsAt(it) }
        val ended = o.finished || (credits != null && (o.position ?: 0) >= credits)
        app.stremiolite.DebugLog.add("Played: ${w.name} ${w.label} to ${PlayOutcome.clock(o.position ?: 0)}" + (o.duration?.let { " of " + PlayOutcome.clock(it) } ?: "") + if (ended) " (ended)" else "")
        // A download watched to the end goes, if you've asked for that (Download settings).
        if (ended) Offline.watched(w.videoId)
        if (o.position != null || o.completed) {
            // What you did, for your taste (quietly): finished, binged, watched again.
            runCatching { app.stremiolite.ViewLog.add(w.id, w.type, w.videoId, o.position ?: 0, o.duration ?: 0, ended, sessionFrom, sessionAt) }
            runCatching { app.stremiolite.Signals.played(w.id, w.type, w.name, o.position ?: 0, o.duration ?: 0, ended, w.type == "movie" && Library.info(w.id)?.filmWatched == true) }
            AccountLibrary.recordPlay(
                Account.authKey, w.id, w.type, w.name, w.videoId,
                pos = o.position ?: 0, dur = o.duration ?: 0, done = ended, positionKnown = o.position != null,
                videoIds = w.videoIds, alsoDone = emptySet(), nextVideoId = w.nextVideoId,
            )
        }
        // Played something still in Checkout: done with it? (Asked once nothing else is showing.)
        if (o.position != null && (o.position ?: 0) > 60_000) QuickAsk.checkout(w.id, w.name)
        // Stopped early: not tonight, or not for you? (Rarely: one unasked question a day at most.)
        if (!ended && !o.slept && o.position != null) QuickAsk.dropped(w.id, w.type, w.name, w.videoId, o.position ?: 0, o.duration ?: 0)
        // Binge: the next episode leans towards the same release.
        picked?.let { if (w.type == "series") StreamMemory.remember(w.id, it) }
        // Up next was taken in Stremonino's player (its own countdown ran): the next episode straight away.
        if (ended && extras?.getBoolean("next_now") == true && w.type == "series") {
            Autoplay.nextOf(w)?.let { nw -> status = "Watched ✓"; playBest(nw, 0); return }
        }
        // Autoplay: the next episode after a countdown, unless the sleep timer says stop.
        if (ended && !o.slept && w.type == "series") {
            val nw = Autoplay.nextOf(w)
            when {
                nw == null -> {}
                Sleep.stopsNext() -> { status = "Watched ✓ · Sleep timer: stopped before the next episode"; SleepArm.set(null); return }
                // Left the player in the credits (Back): Up next waits for you, with no count.
                PlaySettings.autoplay -> { status = "Watched ✓"; Autoplay.begin(nw, counting = o.finished); return }
            }
        }
        // Watched to the end (and nothing counting down): After watching, with the next episode if there is one.
        // The survey first (at the natural ends), then After watching.
        // At the end, or stopped in the credits (nine tenths through or more): the one question, your score.
        val inCredits = (o.duration ?: 0) > 0 && (o.position ?: 0) >= (o.duration ?: 0) * 9 / 10
        if ((ended || inCredits) && !o.slept) Survey.maybe(w, if (w.type == "series") Autoplay.nextOf(w) else null)
        if (ended && !o.slept) AfterWatch.show(w, if (w.type == "series") Autoplay.nextOf(w) else null)
        status = when {
            o.slept -> "Sleep timer: stopped at " + PlayOutcome.clock(o.position ?: 0)
            ended -> "Watched ✓"
            else -> "Stopped at " + PlayOutcome.clock(o.position ?: 0) + (o.duration?.let { " of " + PlayOutcome.clock(it) } ?: "")
        } + (if (subNote.isNotEmpty()) " · $subNote" else "")
    }

    /** Lines for "Why this stream?": each stream with its score (with the binge nudge), best first. */
    fun ranked(): List<Pair<Stream, Double?>> {
        val f = fetch ?: return emptyList()
        return f.found.map { s -> s to Best.score(s, minutes)?.let { it + Best.match(s, prefer) } }
            .sortedWith(compareByDescending<Pair<Stream, Double?>> { it.second ?: Double.NEGATIVE_INFINITY }.thenBy { it.first.order })
    }
}

/**
 * The curtain. From Play: "Getting ready" (half dark, what it's doing under it) until the stream is
 * ready; then the lights go down over a 3 · 2 · 1, the same three seconds every time, straight into
 * the player. Back from the player, the lights come up again: the page fades in from dark.
 */
@androidx.compose.runtime.Composable
fun GettingReady() {
    val since = Playback.readySince
    val count = Playback.countFrom
    // Back while getting ready stops it (and the player doesn't open afterwards).
    // Keyed on each play: registered afresh, so it comes before the pages' own Back (registered earlier
    // it came last, and Back went to the page while the curtain carried on to the player).
    androidx.compose.runtime.key(since) { androidx.activity.compose.BackHandler(enabled = since != 0L) { Playback.cancel() } }
    val up = Playback.lightsUpAt
    var now by androidx.compose.runtime.remember { mutableStateOf(System.currentTimeMillis()) }
    androidx.compose.runtime.LaunchedEffect(since, up, count) {
        while (true) {
            now = System.currentTimeMillis()
            if (since != 0L && count == 0L && now - since > Playback.GIVE_UP) { Playback.gaveUp(); break }
            if (since != 0L && count != 0L && now - count > Playback.GIVE_UP) { Playback.gaveUp(); break }
            if (since == 0L && (up == 0L || now - up > 2_000)) break
            androidx.compose.runtime.withFrameNanos { }
        }
    }
    // Getting ready: half dark (the page still showing through). Ready: the lights go down over the 3 · 2 · 1.
    val half = 0.55f
    val dark = when {
        since != 0L && count == 0L -> ((now - since) / 500f).coerceIn(0f, 1f) * half
        since != 0L -> half + ((now - count) / Playback.COUNTDOWN.toFloat()).coerceIn(0f, 1f) * (0.97f - half)
        up != 0L && now - up < 1_800 -> 0.92f * (1f - ((now - up) / 1_800f).coerceIn(0f, 1f))
        else -> 0f
    }
    if (dark <= 0.001f && since == 0L) return
    androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color.Black.copy(alpha = dark)),
        contentAlignment = androidx.compose.ui.Alignment.Center) {
        if (since == 0L) return@Box
        val left = if (count == 0L) -1L else Playback.COUNTDOWN - (now - count)
        val spin = ((now - since) % 1_100) / 1_100f * 360f
        androidx.compose.foundation.layout.Column(horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally,
            verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(12.dp)) {
            androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.size(84.dp), contentAlignment = androidx.compose.ui.Alignment.Center) {
                androidx.compose.foundation.Canvas(androidx.compose.ui.Modifier.fillMaxSize()) {
                    val st = androidx.compose.ui.graphics.drawscope.Stroke(width = 3.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round)
                    drawArc(Ink.amber.copy(alpha = 0.2f), 0f, 360f, false, style = st)
                    if (left > 0) drawArc(Ink.amber, -90f, 360f * (1f - left / Playback.COUNTDOWN.toFloat()), false, style = st)
                    else drawArc(Ink.amber, spin - 90f, 100f, false, style = st)
                }
                if (left > 0) androidx.compose.material3.Text("" + ((left + 999) / 1000), fontFamily = Display,
                    fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, fontSize = T.heading, color = Ink.onScrim)
            }
            val line = Playback.readyStep.ifEmpty { Playback.status }
            val head = when { left > 0 -> "Lights down"; count != 0L -> "Opening the player"; else -> "Getting ready" }
            androidx.compose.material3.Text(head, fontFamily = Display,
                fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, fontSize = T.title, color = Ink.onScrim)
            if (line.isNotEmpty() && left <= 0) androidx.compose.material3.Text(line, fontFamily = Mono, fontSize = T.small, color = Ink.onScrim.copy(alpha = 0.7f), maxLines = 1)
            if (count == 0L && now - since > 12_000) androidx.compose.material3.Text("Taking longer than usual · Back to stop", fontFamily = Mono,
                fontSize = T.small, color = Ink.onScrim.copy(alpha = 0.5f), maxLines = 1)
        }
    }
}
