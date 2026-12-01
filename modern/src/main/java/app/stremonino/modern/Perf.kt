package app.stremonino.modern

import android.app.Activity
import android.os.Handler
import android.os.HandlerThread
import android.view.FrameMetrics
import android.view.Window
import app.stremiolite.Timings

/**
 * Smoothness, per screen (You › Checks › Timings): every frame Android actually draws is counted
 * against the screen showing at the time. A frame that takes longer than the screen's refresh
 * (about 17 ms at 60 Hz) is a dropped frame you may notice as a stutter; one over 100 ms is a
 * visible hitch. In memory only, never sent anywhere, like Classic's timings.
 */
object Perf {
    /** The screen showing now, named by [Shell]. */
    @Volatile var screen = "Starting"

    private class S(var frames: Int = 0, var slow: Int = 0, var hitches: Int = 0, var worstMs: Long = 0)
    private val all = LinkedHashMap<String, S>()
    private var thread: HandlerThread? = null
    private var budgetNs = 16_700_000L

    /** When the app started (for "Opening to …"). */
    val started = System.currentTimeMillis()

    fun watch(a: Activity) {
        if (thread != null) return
        val t = HandlerThread("frames").also { it.start() }
        thread = t
        runCatching { @Suppress("DEPRECATION") if (android.os.Build.VERSION.SDK_INT >= 30) a.display?.refreshRate else a.windowManager.defaultDisplay.refreshRate }.getOrNull()?.takeIf { it > 1f }?.let { budgetNs = (1_000_000_000L / it).toLong() }
        a.window.addOnFrameMetricsAvailableListener(Window.OnFrameMetricsAvailableListener { _, m, _ ->
            val ns = m.getMetric(FrameMetrics.TOTAL_DURATION)
            if (m.getMetric(FrameMetrics.FIRST_DRAW_FRAME) == 1L) return@OnFrameMetricsAvailableListener
            synchronized(all) {
                val s = all.getOrPut(screen) { S() }
                s.frames++
                if (ns > budgetNs) s.slow++
                if (ns > 100_000_000L) s.hitches++
                val ms = ns / 1_000_000
                if (ms > s.worstMs) s.worstMs = ms
            }
        }, Handler(t.looper))
    }

    /** (screen, "12 of 900 frames dropped · 2 hitches · worst 140 ms"), busiest first. */
    fun lines(): List<Pair<String, String>> = synchronized(all) {
        all.entries.filter { it.value.frames > 0 }.sortedByDescending { it.value.frames }.map { (k, s) ->
            val pct = s.slow * 100 / s.frames
            k to "${s.slow} of ${s.frames} frames dropped ($pct%)" +
                (if (s.hitches > 0) " · ${s.hitches} hitch" + (if (s.hitches > 1) "es" else "") else "") + " · worst ${s.worstMs} ms"
        }
    }

    fun clear() { synchronized(all) { all.clear() }; Timings.clear() }

    /** Times a step that finishes later (a load, a play): call the result when it's done. */
    fun start(name: String): () -> Unit {
        val t = System.currentTimeMillis()
        var done = false
        return { if (!done) { done = true; Timings.record(name, System.currentTimeMillis() - t) } }
    }

    /** "Opening to …": from the app starting to [name] first on screen, once. */
    private val opened = HashSet<String>()
    fun openedOnce(name: String) {
        if (opened.add(name)) Timings.record("Opening to $name", System.currentTimeMillis() - started)
    }
}
