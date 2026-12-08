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

    /**
     * AIOMetadata's "no poster yet" picture (missing_poster.png, sometimes inside its poster
     * proxy's link): a real image, so it never fails to load, but it isn't the title's.
     */
    fun standIn(url: String): Boolean = url.isNotEmpty() &&
        runCatching { java.net.URLDecoder.decode(url, "UTF-8") }.getOrDefault(url).contains("missing_poster", ignoreCase = true)

    /** The poster to show: one fetched for [id] if its own failed or was a stand-in, else [given]. */
    /**
     * The picture at about the size a poster is shown (a few hundred pixels wide), not the full-size
     * original: TMDB's and Metahub's come in sizes by address, so the smaller one is asked for.
     */
    fun sized(url: String): String = when {
        "image.tmdb.org/t/p/" in url -> url.replace(Regex("/t/p/(original|w500|w780|w1280)/"), "/t/p/w342/")
        "images.metahub.space/poster/large/" in url -> url.replace("/poster/large/", "/poster/medium/")
        else -> url
    }

    /**
     * A title's wide picture at the size it's shown (about a screen's width): add-ons often give
     * TMDB's original, a 4K file, which was fetched and decoded on every poster the remote rested on.
     */
    fun wide(url: String): String = when {
        "image.tmdb.org/t/p/" in url -> url.replace(Regex("/t/p/(original|w1280|w1920)/"), "/t/p/w1280/")
        "images.metahub.space/background/large/" in url -> url.replace("/background/large/", "/background/medium/")
        else -> url
    }

    /** The band's picture for [m], as [InfoBand] shows it. */
    fun bandPicture(m: app.stremiolite.Meta): String =
        wide(m.background.ifEmpty { if (m.id.startsWith("tt")) "https://images.metahub.space/background/medium/${m.id}/img" else "" })

    private var app: android.content.Context? = null
    private var tilePx = 260 to 390
    fun init(c: android.content.Context) {
        app = c.applicationContext
        val d = c.resources.displayMetrics.density
        tilePx = (130 * d).toInt() to (195 * d).toInt()
    }

    /**
     * Fetched and decoded ahead, off the screen's thread, so they're ready when they come into view:
     * a row's first posters as the row arrives, the band's picture the moment the remote lands on a poster.
     */
    fun prefetch(urls: List<String>, poster: Boolean) {
        val c = app ?: return
        val loader = coil.Coil.imageLoader(c)
        urls.filter { it.isNotEmpty() && !standIn(it) }.forEach { u ->
            val b = coil.request.ImageRequest.Builder(c).data(u)
            if (poster) b.size(tilePx.first, tilePx.second).scale(coil.size.Scale.FILL) else b.size(coil.size.Size.ORIGINAL)
            loader.enqueue(b.build())
        }
    }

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
                // Its poster, or (when that's a stand-in too, common for shows not out yet) its background picture.
                TitleDetails.load(all, HomeModel.metaSource(all, t, id), t, id).let { m ->
                    m.poster.takeUnless { it.isEmpty() || standIn(it) } ?: m.background.takeUnless { standIn(it) }.orEmpty()
                }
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
fun PosterImage(id: String, type: String, url: String, modifier: Modifier, background: String = "") {
    @Suppress("UNUSED_VARIABLE") val v = Posters.version
    val own = if (Posters.standIn(url)) "" else url
    // Meanwhile (or if nothing better turns up), the row's own background picture, cropped to fit.
    val shown = Posters.of(id, own).ifEmpty { background.takeUnless { Posters.standIn(it) }.orEmpty() }
    if (own.isEmpty()) androidx.compose.runtime.LaunchedEffect(id) { Posters.missing(id, type) }
    if (shown.isEmpty()) return
    coil.compose.AsyncImage(
        model = Posters.sized(shown), contentDescription = null, contentScale = ContentScale.Crop, modifier = modifier.flySource(id, shown),
        onError = { if (shown == own) Posters.missing(id, type) },
    )
}
