package app.stremonino.modern

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import app.stremiolite.AccountLibrary
import app.stremiolite.LibraryItems
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Your account's library on this device (watched marks, where you stopped, Continue watching):
 * the shared core's [AccountLibrary], kept in a file here and synced with the account.
 */
object Library {
    /** Goes up with every change, so screens showing the library redraw. */
    var version by mutableIntStateOf(0)
        private set

    private lateinit var file: File
    private val main = Handler(Looper.getMainLooper())
    private val save = Runnable { write() }

    /** For the background check: the saved copy, read once (the app may not be open). */
    fun initOnce(c: Context) { if (!::file.isInitialized) init(c) }

    fun init(c: Context) {
        file = File(Profiles.dir(c), "library.json")
        runCatching {
            val o = JSONObject(file.readText())
            val recs = o.optJSONObject("records") ?: JSONObject()
            val saved = LinkedHashMap<String, String>()
            recs.keys().forEach { saved[it] = recs.optString(it) }
            val unsent = o.optJSONArray("unsent")?.let { a -> (0 until a.length()).map { a.optString(it) } } ?: emptyList()
            AccountLibrary.load(saved, unsent)
        }
        AccountLibrary.onChanged = {
            version++
            main.removeCallbacks(save)
            main.postDelayed(save, 1_000)
        }
    }

    private fun write() {
        val recs = JSONObject()
        AccountLibrary.all().forEach { (id, raw) -> recs.put(id, raw) }
        val text = JSONObject().put("records", recs).put("unsent", JSONArray(AccountLibrary.unsentIds())).toString()
        ModernPlatform.async({ file.writeText(text) }) {}
    }

    /** Brings in changes from the account (at most once a minute unless [force]). */
    fun pull(force: Boolean = false) {
        AccountLibrary.pull(Account.authKey, force, prepare = { }) { version++ }
    }

    fun info(id: String): LibraryItems.Info? = AccountLibrary.get(id)?.let { runCatching { LibraryItems.read(it) }.getOrNull() }

    /**
     * The poster saved on the title's record (Stremio keeps one); when it has none, the poster
     * Stremio's own picture service keeps for IMDb titles; else "".
     */
    fun poster(id: String): String =
        AccountLibrary.get(id)?.optString("poster")?.takeIf { it.startsWith("http") }
            ?: if (id.startsWith("tt")) "https://images.metahub.space/poster/medium/$id/img" else ""

    /** Continue watching: films and shows stopped part-way or with a next episode, most recent first (not TV channels). */
    fun continuing(): List<LibraryItems.Info> =
        AccountLibrary.infos().filter { it.continuing && (it.type == "movie" || it.type == "series") }
            .sortedByDescending { maxOf(it.lastWatched, it.updated) }

    fun forget() {
        AccountLibrary.clear()
        runCatching { file.delete() }
    }
}
