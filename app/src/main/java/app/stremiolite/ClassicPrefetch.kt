package app.stremiolite

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import java.io.File

/**
 * Seek previews made ahead in Classic, so the first move in a film has its pictures: once a film is closed, the
 * next episode, then the top two of Continue watching. As Modern does it ([KeyPreviews]), but gently: never while
 * a film plays (the player stops it as it opens), held while you're moving about the menus on an old stick, one at
 * a time, only streams already ready to play, never 4K, and made the same way the player would (the light way on
 * an old stick), so the player finds them kept.
 */
object ClassicPrefetch {
    private val main = Handler(Looper.getMainLooper())
    private class Job(val type: String, val showId: String, val videoId: String, val name: String)

    private val queue = ArrayList<Job>()
    private var ctx: Context? = null
    private var running: KeyPreviews? = null
    private var finding: String? = null
    private var paused = false
    private var touchedAt = 0L

    private val kick = Runnable { next() }
    /** On an old stick: held while you've pressed a key in the last 8 seconds. */
    private val watch = object : Runnable {
        override fun run() {
            val k = running ?: return
            k.hold = paused || (light() != null && System.currentTimeMillis() - touchedAt < 8_000)
            main.postDelayed(this, 1_000)
        }
    }

    private fun root(): File? = ctx?.let { File(it.cacheDir, "previews").apply { mkdirs() } }
    private fun light(): KeyPreviews.Light? = ctx?.let { if (ClassicPlayerActivity.oldStick(it)) KeyPreviews.Light() else null }
    private fun log(m: String) = Log.i("Stremonino", "previews ahead: $m")

    /** A key pressed in the menus. */
    fun touched() { touchedAt = System.currentTimeMillis() }

    /** The device is short of memory: what's being made eases off for a while. */
    fun ease() { running?.ease() }

    /** A film is opening: what's being made stops (what's made so far is kept, and carried on from later). */
    fun pause() {
        paused = true
        main.removeCallbacks(kick)
        running?.stop(); running = null
        finding = null
    }

    /** The player has closed: [w] was what played. In line: its next episode, then Continue watching's top two. */
    fun playerClosed(c: Context, w: History.Watch?) {
        ctx = c.applicationContext
        paused = false
        if (!ClassicPlayerActivity.previewsOn(c)) { queue.clear(); return }
        val r = root() ?: return
        queue.clear()
        if (w != null && w.type == "series") w.nextVideoId?.let { queue += Job("series", w.id, it, "${w.name} ${w.nextLabel.orEmpty()}".trim()) }
        runCatching {
            History.continueWatching(c).filter { !History.isFinished(it.position, it.duration) && it.videoId != w?.videoId }.take(2).forEach { i ->
                queue += Job(if (i.type == "movie") "movie" else "series", i.id, i.videoId, i.name)
            }
        }
        queue.removeAll { previewsReady(r, it.videoId) }
        if (queue.isEmpty()) return
        // A moment first: the menus come back, and whatever's next is chosen, before anything is made.
        main.removeCallbacks(kick)
        main.postDelayed(kick, 20_000)
    }

    private fun next() {
        if (paused || running != null || finding != null) return
        val c = ctx ?: return
        val r = root() ?: return
        if (!ClassicPlayerActivity.previewsOn(c)) { queue.clear(); return }
        val j = queue.firstOrNull() ?: return
        queue.removeAt(0)
        if (previewsReady(r, j.videoId)) { next(); return }
        val addons = Home.allAddons()
        if (addons.isEmpty()) { main.postDelayed(kick, 60_000); queue.add(0, j); return }
        finding = j.videoId
        val f = StreamFetch(j.type, j.videoId, addons)
        f.listen {
            if (!f.done) return@listen
            main.post {
                if (paused || finding != j.videoId) return@post
                finding = null
                // As Play best would pick it (so the pictures fit what plays), from what's ready to stream.
                val pool = f.found.filter { it.cached != false }
                val s = Best.pick(pool, if (j.type == "movie") 110.0 else 45.0, if (j.type == "series") StreamMemory.lastFor(j.showId) else null)
                if (s == null) { log("${j.name}: no ready stream"); main.postDelayed(kick, 5_000); return@post }
                start(j, s.url, r)
            }
        }
    }

    private fun start(j: Job, url: String, r: File) {
        val t0 = System.currentTimeMillis()
        var me: KeyPreviews? = null
        fun over() { if (running === me) { running = null; if (!paused) main.postDelayed(kick, 5_000) } }
        me = KeyPreviews(
            url = url, ua = Http.userAgent, durMs = 0, tv = true, key = j.videoId, cacheRoot = r,
            metered = { false }, main = main,
            ready = { _, _ -> }, put = { _, _ -> },
            failed = { why -> log("${j.name}: not made ($why)"); over() },
            broken = { why -> log("${j.name}: stopped part way ($why)"); over() },
            log = { m -> log("${j.name}: " + m.removePrefix("previews: ")) },
            maxHeight = 1100,
            finished = { log("${j.name}: ready in ${(System.currentTimeMillis() - t0) / 1000} s"); over() },
            light = light(), ahead = true,
        )
        running = me
        me.hold = paused
        me.start()
        main.removeCallbacks(watch)
        main.post(watch)
    }
}
