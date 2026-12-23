package app.stremonino.modern

import app.stremiolite.KeyPreviews
import app.stremiolite.previewsReady
import android.content.Context
import android.os.Handler
import android.os.Looper
import app.stremiolite.Best
import app.stremiolite.DebugLog
import app.stremiolite.Stream
import app.stremiolite.StreamFetch
import app.stremiolite.StreamMemory
import java.io.File

/**
 * Seek previews made ahead, so they're there the moment you start: the next episode while you
 * watch this one, then the few things the Basket says you're most likely to play (the top of
 * Continue watching, Next watch and Ready).
 *
 * Quietly: Wi-Fi only on a phone (the stick is always on its own network), never 4K on the stick,
 * only streams your debrid service already has (nothing is added to it just for pictures), one at a
 * time at the lowest priority, and waiting whenever the player is loading or making its own. Kept
 * on this device (300 MB at most, a week untouched and they go): each device makes its own.
 */
object PreviewPrefetch {
    private var ctx: Context? = null
    private var tv = false
    private val main = Handler(Looper.getMainLooper())

    private class Job(val type: String, val showId: String, val videoId: String, val name: String, val why: String)

    private val queue = ArrayList<Job>()
    private var running: KeyPreviews? = null
    private var finding: String? = null
    private var waiting = false

    /** The player is loading, or making its own previews: the one made ahead waits. */
    @Volatile var playerBusy = false
        set(v) { field = v; running?.hold = v }

    fun init(c: Context, tv: Boolean) { ctx = c.applicationContext; this.tv = tv }

    private fun root(): File? = ctx?.let { File(it.cacheDir, "previews").apply { mkdirs() } }

    private fun allowed(): String? {
        val c = ctx ?: return "not ready"
        if (!c.getSharedPreferences("ownplayer", Context.MODE_PRIVATE).getBoolean("previews", true)) return "previews are off"
        if (tv) return null
        val cm = c.getSystemService(Context.CONNECTIVITY_SERVICE) as? android.net.ConnectivityManager ?: return "no network"
        if (cm.activeNetwork == null) return "no network"
        return if (cm.isActiveNetworkMetered) "on mobile data" else null
    }

    /** While [w] plays: the episode after it, first in line, started a minute in (the player's own go first). */
    fun nextEpisode(w: Watch) {
        if (w.type != "series") return
        val n = Autoplay.nextOf(w) ?: return
        add(Job("series", w.id, n.videoId, "${w.name} ${n.label}".trim(), "next episode"), first = true)
        later(60_000)
    }

    /** The Basket's likeliest few: Continue watching's top three, Next watch's top two, Ready's first. */
    fun basket() {
        val all = BasketModel.all ?: return
        fun of(f: WFolder, n: Int) = all[f].orEmpty().take(n).mapNotNull { i ->
            val vid = when {
                i.type == "movie" -> i.id
                f == WFolder.CONTINUE -> MyQueue.continueKey(i)
                else -> Library.info(i.id)?.videoId?.takeIf { ':' in it } ?: (i.id + ":1:1")
            } ?: return@mapNotNull null
            Job(if (i.type == "movie") "movie" else "series", i.id, vid, i.name, f.title)
        }
        val add = of(WFolder.CONTINUE, 3) + of(WFolder.NEXT, 2) + of(WFolder.READY, 1)
        var n = 0
        add.forEach { j -> if (add(j, first = false)) n++ }
        if (n > 0) { DebugLog.add("Previews ahead: $n from the Basket in line"); later(15_000) }
    }

    private fun add(j: Job, first: Boolean): Boolean {
        val r = root() ?: return false
        if (previewsReady(r, j.videoId)) return false
        if (finding == j.videoId) return false
        queue.removeAll { it.videoId == j.videoId }
        if (first) queue.add(0, j) else queue.add(j)
        while (queue.size > 8) queue.removeAt(queue.lastIndex)
        return true
    }

    private fun later(ms: Long) {
        if (waiting) return
        waiting = true
        main.postDelayed({ waiting = false; kick() }, ms)
    }

    private fun kick() {
        if (running != null || finding != null) return
        val j = queue.firstOrNull() ?: return
        allowed()?.let { why -> DebugLog.add("Previews ahead: waiting ($why)"); later(10 * 60_000); return }
        queue.removeAt(0)
        val r = root() ?: return
        if (previewsReady(r, j.videoId)) { kick(); return }
        finding = j.videoId
        val t0 = System.currentTimeMillis()
        ModernPlatform.async({ HomeModel.addonsNow() }) { got ->
            val addons = got.getOrNull().orEmpty()
            if (addons.isEmpty()) { finding = null; later(60_000); return@async }
            val f = StreamFetch(j.type, j.videoId, addons)
            f.listen {
                if (!f.done || finding != j.videoId) return@listen
                main.post {
                    if (finding != j.videoId) return@post
                    finding = null
                    // As Play would pick it (so the pictures fit what plays), but only what's ready to stream.
                    val pool = f.found.filter { it.cached != false && Playback.rightEpisode(j.type, j.videoId, it) }
                    val minutes = if (j.type == "movie") 110.0 else 45.0
                    val s = Best.pick(pool, minutes, if (j.type == "series") StreamMemory.lastFor(j.showId) else null)
                    if (s == null) {
                        DebugLog.add("Previews ahead: ${j.name} (${j.why}): no ready stream (${f.found.size} found)")
                        kick(); return@post
                    }
                    DebugLog.add("Previews ahead: ${j.name} (${j.why}): ${s.quality.trim()} ${s.size}, stream found in ${DebugLog.ms(t0)}")
                    start(j, s, r)
                }
            }
        }
    }

    private fun start(j: Job, s: Stream, r: File) {
        val t0 = System.currentTimeMillis()
        fun over() { running = null; main.postDelayed({ kick() }, 5_000) }
        val k = KeyPreviews(
            url = s.url, ua = app.stremiolite.Http.userAgent, durMs = 0, tv = tv, key = j.videoId, cacheRoot = r,
            metered = { false }, main = main,
            ready = { _, _ -> }, put = { _, _ -> },
            failed = { why -> DebugLog.add("Previews ahead: ${j.name}: not made ($why)"); over() },
            broken = { why -> DebugLog.add("Previews ahead: ${j.name}: stopped part way ($why)"); over() },
            log = { m -> main.post { DebugLog.add("Previews ahead: ${j.name}: " + m.removePrefix("previews: ")) } },
            maxHeight = if (tv) 1100 else 0,
            finished = { DebugLog.add("Previews ahead: ${j.name}: ready (${DebugLog.ms(t0)} in all)"); over() },
        )
        k.hold = playerBusy
        running = k
        k.start()
    }

    /** Off (the previews setting turned off): what's running stops; what's in line goes. */
    fun stopAll() { running?.stop(); running = null; queue.clear() }
}
