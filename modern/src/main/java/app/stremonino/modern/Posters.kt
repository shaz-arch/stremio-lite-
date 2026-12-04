package app.stremonino.modern

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import app.stremiolite.TitleDetails

/**
 * Posters a row or list didn't have (or whose link is broken, common for films and shows not out
 * yet): fetched from the title's full details (as its page shows them), a few at a time, and
 * kept for this session.
 */
object Posters {
    var version by mutableIntStateOf(0)
        private set
    private val found = java.util.concurrent.ConcurrentHashMap<String, String>()
    private val queue = ArrayDeque<Pair<String, String>>()
    private val asked = HashSet<String>()
    private var running = 0

    /** The poster to show: one fetched for [id] if its own failed, else [given]. */
    fun of(id: String, given: String): String = found[id]?.takeIf { it.isNotEmpty() } ?: given

    /** [given] for [id] is missing or didn't load: look for the title's own. */
    @Synchronized fun missing(id: String, type: String) {
        if (id.isEmpty() || (type.isNotEmpty() && type != "movie" && type != "series") || !asked.add(id)) return
        queue.addLast(id to type.ifEmpty { Library.info(id)?.type ?: "movie" })
        next()
    }

    @Synchronized private fun next() {
        while (running < 3 && queue.isNotEmpty()) {
            val (id, type) = queue.removeFirst()
            running++
            ModernPlatform.async({
                val all = HomeModel.addonsNow()
                val t = if (type == "movie" || type == "series") type else "movie"
                TitleDetails.load(all, HomeModel.metaSource(all, t, id), t, id).poster
            }) { r ->
                synchronized(this) { running-- }
                val p = r.getOrNull().orEmpty()
                found[id] = p
                if (p.isNotEmpty()) version++
                next()
            }
        }
    }
}

/** A poster picture that asks [Posters] for the title's own when [url] is empty or fails to load. */
@Composable
fun PosterImage(id: String, type: String, url: String, modifier: Modifier) {
    @Suppress("UNUSED_VARIABLE") val v = Posters.version
    val shown = Posters.of(id, url)
    if (shown.isEmpty()) { androidx.compose.runtime.LaunchedEffect(id) { Posters.missing(id, type) }; return }
    coil.compose.AsyncImage(
        model = shown, contentDescription = null, contentScale = ContentScale.Crop, modifier = modifier,
        onError = { if (shown == url) Posters.missing(id, type) },
    )
}
