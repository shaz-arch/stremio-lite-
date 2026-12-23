package app.stremiolite

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Posters for the light poster screens. Each is kept at exactly the size it's drawn, two bytes a dot,
 * and only what's near the remote is fetched: [want] replaces the whole waiting list each time you move.
 */
class Posters(
    private val context: Context, private val w: Int, private val h: Int, private val ground: Int,
    /** ROUND: corners rounded onto the background. FADE: fades into it at the left and the bottom (artwork behind words). */
    private val finish: Finish = Finish.ROUND, private val threads: Int = 4, share: Int = 6,
    private val ready: () -> Unit,
) {
    enum class Finish { ROUND, FADE }
    /** Two bytes a dot; a fade needs four, or it shows as bands. */
    private val depth = if (finish == Finish.FADE) Bitmap.Config.ARGB_8888 else Bitmap.Config.RGB_565

    private val main = Handler(Looper.getMainLooper())
    private val heap = (context.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager).memoryClass
    private val room = (heap / share).coerceIn(if (finish == Finish.FADE) 4 else 3, 24) * 1024 * 1024
    private val kept = object : LruCache<String, Bitmap>(room) { override fun sizeOf(k: String, v: Bitmap) = v.byteCount }
    private val dir = File(context.cacheDir, if (finish == Finish.FADE) "art2-$w" else "posters-$w").apply { mkdirs() }

    private val lock = Object()
    private var waiting: List<String> = emptyList()
    /** Wanted later: saved to the disk while there's nothing better to do, one at a time. */
    private var spare: List<String> = emptyList()
    private var sparing = false
    /** The full-size link for a smaller one, for when a source has no smaller copy. */
    private val full = java.util.concurrent.ConcurrentHashMap<String, String>()
    private val busy = HashSet<String>()
    private val failed = HashMap<String, Long>()
    @Volatile private var closed = false
    @Volatile private var resting = true

    @Volatile var fetched = 0; private set
    @Volatile var fetchMs = 0L; private set
    @Volatile var fetchedBytes = 0L; private set
    @Volatile var fromDisk = 0; private set
    @Volatile var made = 0; private set
    @Volatile var makeMs = 0L; private set
    @Volatile var failures = 0; private set
    val keptBytes get() = kept.size()
    val roomBytes get() = room

    private var workers: List<Thread> = emptyList()

    fun get(url: String): Bitmap? = if (url.isEmpty()) null else kept.get(url)

    /** The small link for a poster (what to pass to [get] and [want]). */
    fun link(url: String, id: String): String = keep(PosterLinks.small(url, id), url)
    /** The link for a very small one, from [link]'s. */
    fun tiny(small: String): String { val t = PosterLinks.tiny(small); if (t != small) full[t] = small; return t }
    /** The same for a wide picture, asked for at one of TMDB's widths ([size], e.g. "w780"). */
    fun wide(url: String, size: String): String = keep(PosterLinks.wide(url, size), url)
    private fun keep(small: String, url: String): String { if (url.isNotEmpty() && small != url) full[small] = url; return small }

    /** Posters likely to be wanted soon: put on the disk in the background. */
    fun later(urls: List<String>) = synchronized(lock) { if (!resting && !closed) { spare = urls; lock.notifyAll() } }

    /** The posters worth having now, most wanted first; anything asked for before and not here is forgotten. */
    fun want(urls: List<String>) {
        if (closed) return
        synchronized(lock) {
            resting = false
            waiting = urls.filter { it.isNotEmpty() && kept.get(it) == null }
            lock.notifyAll()
        }
        if (workers.isEmpty()) workers = (1..threads).map { n -> Thread({ work() }, "poster-$n").apply { isDaemon = true; start() } }
    }

    /** Lets every picture go (the player needs the memory); they come back quickly from the disk. */
    fun rest() { synchronized(lock) { resting = true; waiting = emptyList(); spare = emptyList() }; kept.evictAll() }

    fun close() { closed = true; synchronized(lock) { waiting = emptyList(); lock.notifyAll() }; kept.evictAll() }

    private fun next(): String? = synchronized(lock) {
        while (!closed) {
            val now = System.currentTimeMillis()
            val u = waiting.firstOrNull { it !in busy && kept.get(it) == null && now - (failed[it] ?: 0L) > 60_000 }
            if (u != null) { busy += u; return u }
            if (!sparing && spare.isNotEmpty()) {
                val s = spare.first()
                spare = spare.drop(1)
                if (s.isNotEmpty() && s !in busy && kept.get(s) == null) { sparing = true; busy += s; return SPARE + s }
                continue
            }
            lock.wait()
        }
        null
    }

    private fun work() {
        // Behind the screen, so loading never makes moving stutter.
        android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND)
        tidy()
        while (true) {
            var url = next() ?: return
            if (url.startsWith(SPARE)) {
                url = url.removePrefix(SPARE)
                try { if (!File(dir, name(url)).isFile) load(url) } catch (e: Throwable) { }
                synchronized(lock) { busy -= url; sparing = false; lock.notifyAll() }
                continue
            }
            val b = try { load(url) } catch (e: Throwable) { null }   // an OutOfMemoryError too: go without
            synchronized(lock) {
                busy -= url
                if (b == null) { failed[url] = System.currentTimeMillis(); failures++ }
                else if (!resting && !closed) kept.put(url, b)
            }
            if (b != null) main.post { if (!closed) ready() }
        }
    }

    private fun load(url: String): Bitmap? {
        val file = File(dir, name(url))
        if (file.isFile) {
            val t = System.currentTimeMillis()
            val b = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inPreferredConfig = depth })
            if (b != null && b.width == w && b.height == h) {
                fromDisk++; made++; makeMs += System.currentTimeMillis() - t
                file.setLastModified(System.currentTimeMillis())
                return b
            }
        }
        var t = System.currentTimeMillis()
        val bytes = (download(url) ?: full[url]?.let { download(it) }) ?: return null
        synchronized(lock) { fetched++; fetchMs += System.currentTimeMillis() - t; fetchedBytes += bytes.size }
        t = System.currentTimeMillis()
        val b = fit(bytes) ?: return null
        synchronized(lock) { made++; makeMs += System.currentTimeMillis() - t }
        runCatching {
            val part = File(dir, file.name + ".part")
            part.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, if (finish == Finish.FADE) 94 else 85, it) }
            part.renameTo(file)
        }
        return b
    }

    /** Decoded no bigger than needed, filled to the poster's shape, its corners rounded onto the background. */
    private fun fit(bytes: ByteArray): Bitmap? {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
        if (o.outWidth <= 0 || o.outHeight <= 0) return null
        var s = 1
        while (o.outWidth / (s * 2) >= w && o.outHeight / (s * 2) >= h) s *= 2
        val raw = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply {
            inSampleSize = s; inPreferredConfig = depth
        }) ?: return null
        val out = Bitmap.createBitmap(w, h, depth)
        val k = maxOf(w.toFloat() / raw.width, h.toFloat() / raw.height)
        val cw = (w / k).toInt().coerceAtMost(raw.width)
        val ch = (h / k).toInt().coerceAtMost(raw.height)
        val from = Rect((raw.width - cw) / 2, (raw.height - ch) / 2, (raw.width + cw) / 2, (raw.height + ch) / 2)
        Canvas(out).apply {
            drawBitmap(raw, from, Rect(0, 0, w, h), Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG))
            if (finish == Finish.FADE) {
                val p = Paint(Paint.DITHER_FLAG)
                val clear = ground and 0xFFFFFF
                val veil = (0x66 shl 24) or clear
                p.shader = LinearGradient(0f, 0f, w * 0.75f, 0f, ground, veil, Shader.TileMode.CLAMP)
                drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
                p.shader = LinearGradient(0f, h * 0.35f, 0f, h.toFloat(), clear, ground, Shader.TileMode.CLAMP)
                drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
            } else {
                val corners = Path().apply {
                    fillType = Path.FillType.INVERSE_WINDING
                    val r = minOf(w, h) * 0.07f
                    addRoundRect(RectF(0f, 0f, w.toFloat(), h.toFloat()), r, r, Path.Direction.CW)
                }
                drawPath(corners, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ground })
            }
        }
        if (raw !== out) raw.recycle()
        return out
    }

    /** Read to the end and left open, so the next poster from the same place needs no new connection. */
    private fun download(url: String): ByteArray? {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 10_000
        c.readTimeout = 15_000
        c.setRequestProperty("User-Agent", Http.userAgent)
        if (c.responseCode >= 400) { c.disconnect(); return null }
        val out = ByteArrayOutputStream(48 * 1024)
        c.inputStream.use { s ->
            val buf = ByteArray(8 * 1024)
            while (true) {
                val n = s.read(buf)
                if (n < 0) break
                out.write(buf, 0, n)
                if (out.size() > MOST) { c.disconnect(); return null }
            }
        }
        return out.toByteArray()
    }

    private fun name(url: String) = java.security.MessageDigest.getInstance("MD5").digest(url.toByteArray())
        .joinToString("") { "%02x".format(it) } + ".jpg"

    /** Keeps the newest 1,200 or so on the disk (about 25 MB). */
    private fun tidy() = synchronized(Posters::class.java) {
        runCatching {
            val all = dir.listFiles() ?: return@runCatching
            if (all.size > 1_200) all.map { it to it.lastModified() }.sortedBy { it.second }.take(all.size - 900).forEach { it.first.delete() }
        }
        Unit
    }

    private companion object { const val MOST = 3 * 1024 * 1024; const val SPARE = "later:" }
}
