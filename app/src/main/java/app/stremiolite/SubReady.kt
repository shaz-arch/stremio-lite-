package app.stremiolite

import java.util.concurrent.FutureTask

/** Subtitle files fetched as soon as a film is chosen, so they're here by the time the player asks for them. */
object SubReady {
    private val kept = LinkedHashMap<String, FutureTask<SubtitleFile.Got?>>()

    /** Starts on each of [urls] that isn't here or on its way. */
    fun want(urls: List<String>) = urls.distinct().take(3).forEach { task(it) }

    /** The file at [url], waiting for it if it's on its way (blocking). One that couldn't be had is asked for again next time. */
    fun get(url: String): SubtitleFile.Got? {
        val got = runCatching { task(url).get() }.getOrNull()
        if (got == null) synchronized(kept) { kept.remove(url) }
        return got
    }

    private fun task(url: String): FutureTask<SubtitleFile.Got?> {
        synchronized(kept) { kept[url] }?.let { return it }
        val t = FutureTask { runCatching { SubtitleFile.fetchFirst(listOf(url)) }.getOrNull() }
        synchronized(kept) { kept[url] = t; while (kept.size > 6) kept.remove(kept.keys.first()) }
        Thread(t, "subtitles").apply { isDaemon = true }.start()
        return t
    }
}
