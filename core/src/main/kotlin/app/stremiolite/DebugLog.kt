package app.stremiolite

/**
 * What the stream checks did, step by step (Settings › Checks › Debug log), for checking a result
 * against what you saw. The last [MAX] lines, kept on this device across restarts; never sent anywhere.
 */
object DebugLog {
    private const val MAX = 400
    private const val STORE = "debuglog"
    private val lines = ArrayDeque<String>()
    private var loaded = false
    private var saving = false
    @Volatile var version = 0; private set

    private val clock = java.text.SimpleDateFormat("dd MMM HH:mm:ss", java.util.Locale.UK)

    private fun load() {
        if (loaded) return
        loaded = true
        runCatching { Platform.storage.get(STORE, "lines") }.getOrNull()?.split('\n')?.filter { it.isNotEmpty() }?.let { lines.addAll(it.takeLast(MAX)) }
    }

    /** Adds [text] (indent follow-on lines with two spaces) with the time. */
    @Synchronized fun add(text: String) {
        load()
        lines.addLast(clock.format(java.util.Date()) + "  " + text.replace('\n', ' '))
        while (lines.size > MAX) lines.removeFirst()
        version++
        if (!saving) {
            saving = true
            runCatching { Platform.async.later(3_000) { save() } }.onFailure { saving = false }
        }
    }

    @Synchronized private fun save() {
        saving = false
        runCatching { Platform.storage.edit(STORE, mapOf("lines" to lines.joinToString("\n"))) }
    }

    @Synchronized fun clear() {
        lines.clear(); loaded = true; version++
        runCatching { Platform.storage.edit(STORE, mapOf("lines" to null)) }
    }

    /** Oldest first. */
    @Synchronized fun all(): List<String> { load(); return lines.toList() }

    /** Newest first, as on screen: if it's cut short on the way (a paste, a message), the old end goes. */
    fun text(header: String): String = header + "\n" + all().asReversed().joinToString("\n")

    fun ms(start: Long) = (System.currentTimeMillis() - start).let { if (it < 1_000) "$it ms" else String.format(java.util.Locale.UK, "%.1f s", it / 1000.0) }
}
