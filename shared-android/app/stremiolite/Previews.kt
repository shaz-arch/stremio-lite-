package app.stremiolite

import android.graphics.Bitmap
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.os.Handler
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** "Previews on mobile data" (a phone): every film's seek previews made on mobile data too, not only light ones. */
object PreviewData {
    private var p: android.content.SharedPreferences? = null
    fun init(c: android.content.Context) { if (p == null) p = c.getSharedPreferences("ownplayer", android.content.Context.MODE_PRIVATE) }
    var mobile: Boolean
        get() = p?.getBoolean("previewsMobile", false) ?: false
        set(v) { p?.edit()?.putBoolean("previewsMobile", v)?.apply() }
}

/**
 * Seek previews read straight from an MKV file's own key frames: its index of where each key frame
 * sits (the Cues) is read once, then each picture is one small request for exactly that frame (a
 * few hundred KB), decoded on its own by the device's decoder and kept as a small JPEG. No player,
 * no buffering, no pauses: a film's strip in about a minute. What's made is kept on the device, so
 * the same film another time has its pictures at once.
 *
 * Which picture next: where you're moving to (and the next two the way you're going), then around
 * where it plays, then 96 spread over the film, then the rest of the grid coarse to fine. Light
 * films on mobile data too; a heavy one there only where you're moving (unless allowed).
 *
 * Anything it can't do (not MKV, no index, another codec, a decoder that won't) is said through
 * [failed] before [ready], or [broken] after, and the player makes the pictures its other way.
 */
/** A file-safe name for an episode's (or film's) previews folder. */
internal fun dirName(key: String) = key.replace(Regex("[^A-Za-z0-9._-]"), "_")

/** Whether [videoId]'s previews were all made already, on this device (any spacing). */
fun previewsReady(root: File, videoId: String): Boolean =
    root.listFiles()?.any { it.isDirectory && it.name.startsWith(dirName(videoId) + "_") && File(it, "complete").exists() } == true

class KeyPreviews(
    private val url: String,
    private val ua: String,
    /** The film's length; 0 (made ahead, no player yet): read from the file. */
    private var durMs: Long,
    private val tv: Boolean,
    private val key: String,
    private val cacheRoot: File,
    private val metered: () -> Boolean,
    /** On mobile data, a heavy film: pictures only where you move from now on. */
    private val onlyMoving: () -> Unit = {},
    private val main: Handler,
    private val ready: (stepMs: Long, n: Int) -> Unit,
    private val put: (i: Int, jpg: ByteArray?) -> Unit,
    private val failed: (String) -> Unit,
    private val broken: (String) -> Unit,
    private val log: (String) -> Unit,
    /** Made ahead: a file taller than this (4K on the stick) isn't done (0: any). */
    private val maxHeight: Int = 0,
    /** Every picture made (or tried): called once, at the end. */
    private val finished: () -> Unit = {},
    /** For an old stick (null: as a phone or a newer stick does it). */
    private val light: Light? = null,
    /** Made ahead, with no player to move in it: the light way is done once its spread is made. */
    private val ahead: Boolean = false,
) {
    /**
     * Fewer, smaller pictures, made gently: one every [stepMs], [wide] dots across. Only [spread] of them over the
     * film are made unasked (and a few round where it plays), with [rest] ms between them; the others only where you
     * move. The graphics chip shrinks them ([PictureCatcher]). At most [keepMb] MB kept.
     */
    class Light(val stepMs: Long = 30_000, val wide: Int = 256, val spread: Int = 60, val rest: Long = 900, val keepMb: Int = 40)

    /** Where you're moving to (-1: not moving) and which way (-1, 0, 1). */
    @Volatile var focus = -1L
    @Volatile var dir = 0
    /** Where the film plays, and whether it's loading (then only where you're moving is read). */
    @Volatile var pos = 0L
    @Volatile var hold = false
    @Volatile private var running = true
    @Volatile private var easeUntil = 0L

    /**
     * The device said it's short of memory. An old stick says so all through a film, so it isn't a reason to give up:
     * the decoder is let go and nothing more is made for 15 seconds, unless you're moving. Then at least 15 seconds' work.
     */
    fun ease() { val now = System.currentTimeMillis(); if (now > easeUntil + 15_000) easeUntil = now + 15_000 }
    /** How much of what it makes unasked is made (0 to 100). */
    @Volatile var percent = 0; private set

    fun start() = Thread({ run() }, "previews").apply { priority = Thread.MIN_PRIORITY; isDaemon = true }.start()
    fun stop() { running = false }

    // ── The file's index ─────────────────────────────────────────────────

    private var resolved = url
    private var total = -1L
    private var fetched = 0L

    private fun range(from: Long, len: Int): ByteArray {
        val c = URL(resolved).openConnection() as HttpURLConnection
        c.connectTimeout = 12_000; c.readTimeout = 15_000
        c.instanceFollowRedirects = true
        c.setRequestProperty("User-Agent", ua)
        c.setRequestProperty("Range", "bytes=$from-${from + len - 1}")
        try {
            val code = c.responseCode
            if (code != 206) throw IllegalStateException("no ranges ($code)")
            if (c.url.toString() != resolved) resolved = c.url.toString()
            c.getHeaderField("Content-Range")?.substringAfter('/')?.toLongOrNull()?.let { total = it }
            val out = ByteArrayOutputStream(len)
            c.inputStream.use { s ->
                val buf = ByteArray(32 * 1024)
                while (out.size() < len) { val n = s.read(buf, 0, minOf(buf.size, len - out.size())); if (n < 0) break; out.write(buf, 0, n) }
            }
            fetched += out.size()
            return out.toByteArray()
        } finally { c.disconnect() }
    }

    private class Ebml(val b: ByteArray, var p: Int) {
        fun left() = b.size - p
        fun id(): Long {
            val f = b[p].toInt() and 0xFF
            val n = Integer.numberOfLeadingZeros(f) - 23
            require(n in 1..4) { "bad id" }
            var v = 0L
            repeat(n) { v = (v shl 8) or (b[p++].toLong() and 0xFF) }
            return v
        }
        fun size(): Long {
            val f = b[p++].toInt() and 0xFF
            val n = Integer.numberOfLeadingZeros(f) - 23
            require(n in 1..8) { "bad size" }
            var v = (f and (0xFF shr n)).toLong()
            repeat(n - 1) { v = (v shl 8) or (b[p++].toLong() and 0xFF) }
            return if (v == (1L shl (7 * n)) - 1) -1 else v
        }
        fun uint(n: Int): Long { var v = 0L; repeat(n) { v = (v shl 8) or (b[p++].toLong() and 0xFF) }; return v }
        fun bytes(n: Int): ByteArray = b.copyOfRange(p, p + n).also { p += n }
        /** Each child of the element whose data runs to [end]: its id, data start and size. */
        inline fun each(end: Int, f: (id: Long, at: Int, size: Int) -> Unit) {
            while (p < end && left() >= 2) {
                val id = id(); val sz = size(); val at = p
                if (sz < 0 || at + sz > b.size) return
                f(id, at, sz.toInt())
                p = at + sz.toInt()
            }
        }
    }

    private var segStart = 0L
    private var scale = 1_000_000L
    private var track = -1L
    private var codec = ""
    private var priv = ByteArray(0)
    private var vw = 0
    private var vh = 0
    private var keyMs = LongArray(0)
    private var keyCluster = LongArray(0)
    private var keyRel = LongArray(0)

    private fun parseTracks(e: Ebml, end: Int) {
        e.each(end) { id, at, sz ->
            if (id != 0xAEL || track >= 0) return@each
            var num = -1L; var type = 0L; var cid = ""; var cp = ByteArray(0); var w = 0; var h = 0; var encoded = false
            val t = Ebml(e.b, at)
            t.each(at + sz) { cid2, a2, s2 ->
                val v = Ebml(e.b, a2)
                when (cid2) {
                    0xD7L -> num = v.uint(s2)
                    0x83L -> type = v.uint(s2)
                    0x86L -> cid = String(e.b, a2, s2, Charsets.US_ASCII)
                    0x63A2L -> cp = v.bytes(s2)
                    0x6D80L -> encoded = true
                    0xE0L -> v.each(a2 + s2) { vid, a3, s3 -> val x = Ebml(e.b, a3); if (vid == 0xB0L) w = x.uint(s3).toInt(); if (vid == 0xBAL) h = x.uint(s3).toInt() }
                }
            }
            if (type == 1L && !encoded && (cid == "V_MPEG4/ISO/AVC" || cid == "V_MPEGH/ISO/HEVC")) { track = num; codec = cid; priv = cp; vw = w; vh = h }
        }
    }

    private var fileDur = 0.0
    private fun parseInfo(e: Ebml, end: Int) {
        e.each(end) { id, at, sz ->
            if (id == 0x2AD7B1L) scale = Ebml(e.b, at).uint(sz)
            if (id == 0x4489L) { val v = Ebml(e.b, at).uint(sz); fileDur = if (sz == 4) java.lang.Float.intBitsToFloat(v.toInt()).toDouble() else if (sz == 8) java.lang.Double.longBitsToDouble(v) else 0.0 }
        }
    }

    /** An element at [abs] (absolute), whole: its data. */
    private fun element(abs: Long, max: Int): ByteArray {
        val h = range(abs, 16)
        val e = Ebml(h, 0); e.id(); val sz = e.size()
        require(sz in 1..max.toLong()) { "element too big" }
        val all = range(abs, e.p + sz.toInt())
        return all.copyOfRange(e.p, all.size)
    }

    private fun readIndex() {
        val head = range(0, 128 * 1024)
        val e = Ebml(head, 0)
        require(e.id() == 0x1A45DFA3L) { "not MKV" }
        val hs = e.size(); e.p += hs.toInt()
        require(e.id() == 0x18538067L) { "no segment" }
        e.size()
        segStart = e.p.toLong()
        var cuesAt = -1L; var tracksAt = -1L; var infoAt = -1L
        var gotTracks = false; var gotInfo = false
        while (e.left() > 12) {
            val start = e.p
            val id = e.id(); val sz = e.size(); val at = e.p
            if (sz < 0 || id == 0x1F43B675L) break
            if (at + sz > head.size) break
            when (id) {
                0x114D9B74L -> Ebml(head, at).each(at + sz.toInt()) { sid, a2, s2 ->
                    if (sid != 0x4DBBL) return@each
                    var which = 0L; var where = -1L
                    Ebml(head, a2).each(a2 + s2) { k, a3, s3 -> val x = Ebml(head, a3); if (k == 0x53ABL) which = x.uint(s3); if (k == 0x53ACL) where = x.uint(s3) }
                    when (which) { 0x1C53BB6BL -> cuesAt = where; 0x1654AE6BL -> tracksAt = where; 0x1549A966L -> infoAt = where }
                }
                0x1549A966L -> { parseInfo(Ebml(head, at), at + sz.toInt()); gotInfo = true }
                0x1654AE6BL -> { parseTracks(Ebml(head, at), at + sz.toInt()); gotTracks = true }
                0x1C53BB6BL -> if (cuesAt < 0) cuesAt = start - segStart  // (rare: the index at the front)
            }
            e.p = at + sz.toInt()
        }
        if (!gotInfo && infoAt >= 0) { val d = element(segStart + infoAt, 64 * 1024); parseInfo(Ebml(d, 0), d.size) }
        if (!gotTracks && tracksAt >= 0) { val d = element(segStart + tracksAt, 1 shl 20); parseTracks(Ebml(d, 0), d.size) }
        require(track >= 0) { "no H.264 or HEVC track" }
        require(maxHeight <= 0 || vh <= maxHeight) { "${vh}p: too big to make ahead here" }
        require(cuesAt >= 0) { "no key-frame index" }
        val cues = element(segStart + cuesAt, 16 shl 20)
        val ms = ArrayList<Long>(); val cl = ArrayList<Long>(); val rl = ArrayList<Long>()
        Ebml(cues, 0).each(cues.size) { id, at, sz ->
            if (id != 0xBBL) return@each
            var t = -1L
            Ebml(cues, at).each(at + sz) { k, a2, s2 ->
                if (k == 0xB3L) t = Ebml(cues, a2).uint(s2)
                if (k == 0xB7L && t >= 0) {
                    var tr = -1L; var c = -1L; var r = -1L
                    Ebml(cues, a2).each(a2 + s2) { k2, a3, s3 -> val x = Ebml(cues, a3); when (k2) { 0xF7L -> tr = x.uint(s3); 0xF1L -> c = x.uint(s3); 0xF0L -> r = x.uint(s3) } }
                    if (tr == track && c >= 0) { ms += t * scale / 1_000_000; cl += c; rl += r }
                }
            }
        }
        require(ms.size >= 4) { "key-frame index too small" }
        keyMs = ms.toLongArray(); keyCluster = cl.toLongArray(); keyRel = rl.toLongArray()
        if (durMs <= 0) durMs = (fileDur * scale / 1_000_000).toLong()
        require(durMs > 0) { "no length" }
    }

    // ── One key frame ────────────────────────────────────────────────────

    private var guess = 192 * 1024

    private fun keyFrame(k: Int): ByteArray? {
        val abs = segStart + keyCluster[k]
        val rel = keyRel[k]
        var buf = range(abs, ((if (rel >= 0) rel.toInt() + 32 else 64) + guess).coerceAtMost(8 shl 20))
        fun more(upTo: Int) { if (upTo > buf.size) buf += range(abs + buf.size, upTo - buf.size) }
        val e = Ebml(buf, 0)
        if (e.id() != 0x1F43B675L) return null
        e.size()
        val data = e.p
        var blockId = 0L; var blockAt = -1; var blockSize = 0
        if (rel >= 0) {
            more(data + rel.toInt() + 12)
            val b = Ebml(buf, data + rel.toInt())
            blockId = b.id(); blockSize = b.size().toInt(); blockAt = b.p
        } else {
            // No position in the index: the cluster's first block of this track.
            var p = data
            while (blockAt < 0) {
                more(p + 12)
                val b = Ebml(buf, p); val id = b.id(); val sz = b.size().toInt(); val at = b.p
                if (id == 0xA3L || id == 0xA0L) {
                    more(at + 8)
                    val inner = if (id == 0xA0L) Ebml(buf, at).let { g -> g.id(); g.size(); g.p } else at
                    val tr = Ebml(buf, inner).size()
                    if (tr == track) { blockId = id; blockAt = at; blockSize = sz }
                }
                p = at + sz
                if (p - data > 4 shl 20) return null
            }
        }
        more(blockAt + blockSize)
        var p = blockAt; var end = blockAt + blockSize
        if (blockId == 0xA0L) {
            // A block group: its Block inside.
            var found = false
            val g = Ebml(buf, blockAt)
            g.each(end) { id, at, sz -> if (id == 0xA1L && !found) { p = at; end = at + sz; found = true } }
            if (!found) return null
        } else if (blockId != 0xA3L) return null
        val b = Ebml(buf, p)
        if (b.size() != track) return null
        b.p += 2
        val flags = buf[b.p++].toInt()
        if (flags and 0x06 != 0) return null   // laced: not a lone frame
        val frame = buf.copyOfRange(b.p, end)
        guess = (guess * 0.7 + frame.size * 1.25 * 0.3).toInt().coerceIn(48 * 1024, 4 shl 20)
        return frame
    }

    // ── Decoding one picture ─────────────────────────────────────────────

    private var dec: MediaCodec? = null
    private var catcher: PictureCatcher? = null
    /** The light way's decoder: 0 the device's own, 1 Android's plain one (before Android 6 that can't do most films). */
    private var way = 0
    private var nalLen = 4
    private var outW = 320
    private var outH = 180

    private fun annexB(vararg nals: ByteArray): ByteArray {
        val o = ByteArrayOutputStream()
        nals.forEach { o.write(byteArrayOf(0, 0, 0, 1)); o.write(it) }
        return o.toByteArray()
    }

    private fun openDecoder() {
        val hevc = codec == "V_MPEGH/ISO/HEVC"
        val mime = if (hevc) MediaFormat.MIMETYPE_VIDEO_HEVC else MediaFormat.MIMETYPE_VIDEO_AVC
        val f = MediaFormat.createVideoFormat(mime, vw.coerceAtLeast(16), vh.coerceAtLeast(16))
        val p = priv
        if (!hevc) {
            require(p.size > 7 && p[0].toInt() == 1) { "unusual H.264 set-up" }
            nalLen = (p[4].toInt() and 3) + 1
            var i = 5
            val sps = ArrayList<ByteArray>(); val pps = ArrayList<ByteArray>()
            repeat(p[i++].toInt() and 0x1F) { val n = ((p[i].toInt() and 0xFF) shl 8) or (p[i + 1].toInt() and 0xFF); sps += p.copyOfRange(i + 2, i + 2 + n); i += 2 + n }
            repeat(p[i++].toInt() and 0xFF) { val n = ((p[i].toInt() and 0xFF) shl 8) or (p[i + 1].toInt() and 0xFF); pps += p.copyOfRange(i + 2, i + 2 + n); i += 2 + n }
            f.setByteBuffer("csd-0", java.nio.ByteBuffer.wrap(annexB(*sps.toTypedArray())))
            f.setByteBuffer("csd-1", java.nio.ByteBuffer.wrap(annexB(*pps.toTypedArray())))
        } else {
            require(p.size > 23) { "unusual HEVC set-up" }
            nalLen = (p[21].toInt() and 3) + 1
            var i = 23
            val all = ArrayList<ByteArray>()
            repeat(p[22].toInt() and 0xFF) {
                i++ // the array's type
                val count = ((p[i].toInt() and 0xFF) shl 8) or (p[i + 1].toInt() and 0xFF); i += 2
                repeat(count) { val n = ((p[i].toInt() and 0xFF) shl 8) or (p[i + 1].toInt() and 0xFF); all += p.copyOfRange(i + 2, i + 2 + n); i += 2 + n }
            }
            f.setByteBuffer("csd-0", java.nio.ByteBuffer.wrap(annexB(*all.toTypedArray())))
        }
        outW = light?.wide ?: if (tv) 384 else 320
        outH = ((outW.toLong() * vh.coerceAtLeast(1) / vw.coerceAtLeast(1)).toInt() and 1.inv()).coerceIn(64, 400)
        if (light != null) {
            f.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 2 shl 20)
            val to = catcher ?: PictureCatcher(outW, outH).also { catcher = it }
            var why: Exception? = null
            while (way < 2) {
                val c = if (way == 0) runCatching { MediaCodec.createDecoderByType(mime) }.getOrNull() else plainDecoder(mime)
                if (c != null) try { c.configure(f, to.surface, null, 0); c.start(); dec = c; return } catch (e: Exception) { why = e; runCatching { c.release() } }
                way++
            }
            throw IllegalStateException("this device's decoder is busy with the film" + (why?.let { " (" + it.javaClass.simpleName + ")" } ?: ""))
        }
        f.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
        f.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 6 shl 20)
        val c = MediaCodec.createDecoderByType(mime)
        try { c.configure(f, null, null, 0); c.start() } catch (e: Exception) { runCatching { c.release() }; throw e }
        dec = c
    }

    private fun closeDecoder() { dec?.let { c -> runCatching { c.stop() }; runCatching { c.release() } }; dec = null }

    /** Android's own software decoder. */
    private fun plainDecoder(mime: String): MediaCodec? = runCatching {
        android.media.MediaCodecList(android.media.MediaCodecList.REGULAR_CODECS).codecInfos
            .firstOrNull { i -> !i.isEncoder && (i.name.startsWith("OMX.google.") || i.name.startsWith("c2.android.")) && i.supportedTypes.any { it.equals(mime, true) } }
            ?.let { MediaCodec.createByCodecName(it.name) }
    }.getOrNull()

    /** Length-prefixed units (as stored) to start codes (as a decoder takes them). */
    private fun toAnnexB(frame: ByteArray): ByteArray {
        val o = ByteArrayOutputStream(frame.size + 64)
        var i = 0
        while (i + nalLen <= frame.size) {
            var n = 0
            repeat(nalLen) { n = (n shl 8) or (frame[i++].toInt() and 0xFF) }
            if (n <= 0 || i + n > frame.size) return frame
            o.write(byteArrayOf(0, 0, 0, 1)); o.write(frame, i, n); i += n
        }
        return o.toByteArray()
    }

    private fun decode(frame: ByteArray): ByteArray? {
        val c = dec ?: return null
        val data = toAnnexB(frame)
        val ii = c.dequeueInputBuffer(1_000_000)
        if (ii < 0) return null
        c.getInputBuffer(ii)!!.apply { clear(); put(data) }
        c.queueInputBuffer(ii, 0, data.size, 0, 0)
        val ei = c.dequeueInputBuffer(1_000_000)
        if (ei >= 0) c.queueInputBuffer(ei, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
        val info = MediaCodec.BufferInfo()
        var jpg: ByteArray? = null
        val until = System.currentTimeMillis() + 2_500
        while (System.currentTimeMillis() < until) {
            val oi = c.dequeueOutputBuffer(info, 50_000)
            if (oi >= 0) {
                val to = catcher
                if (to != null) {
                    val show = info.size > 0 && jpg == null
                    if (show) to.ready()
                    c.releaseOutputBuffer(oi, show)
                    if (show) jpg = to.take()?.let { small(it) }
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                    continue
                }
                if (info.size > 0 && jpg == null) jpg = runCatching { c.getOutputImage(oi)?.use { toJpeg(it) } }.getOrNull()
                c.releaseOutputBuffer(oi, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
            }
        }
        c.flush()
        return jpg
    }

    private fun small(b: Bitmap): ByteArray {
        val o = ByteArrayOutputStream()
        b.compress(Bitmap.CompressFormat.JPEG, 72, o)
        b.recycle()
        return o.toByteArray()
    }

    /** The decoded picture, shrunk (every few pixels sampled) and turned to colour, as a small JPEG. */
    private fun toJpeg(img: android.media.Image): ByteArray? {
        val crop = img.cropRect
        val pl = img.planes
        val y = pl[0]; val u = pl[1]; val v = pl[2]
        val ys = y.buffer; val us = u.buffer; val vs = v.buffer
        val wide = y.pixelStride >= 2   // 10-bit: the high byte of each
        val px = IntArray(outW * outH)
        var top = 0
        for (oy in 0 until outH) {
            val sy = crop.top + oy * crop.height() / outH
            for (ox in 0 until outW) {
                val sx = crop.left + ox * crop.width() / outW
                val yi = sy * y.rowStride + sx * y.pixelStride + if (wide) 1 else 0
                val ci = (sy / 2) * u.rowStride + (sx / 2) * u.pixelStride + if (wide) 1 else 0
                val vi = (sy / 2) * v.rowStride + (sx / 2) * v.pixelStride + if (wide) 1 else 0
                val yy = (ys.get(yi).toInt() and 0xFF) - 16
                val cb = (us.get(ci).toInt() and 0xFF) - 128
                val cr = (vs.get(vi).toInt() and 0xFF) - 128
                val r = ((298 * yy + 459 * cr + 128) shr 8).coerceIn(0, 255)
                val g = ((298 * yy - 55 * cb - 136 * cr + 128) shr 8).coerceIn(0, 255)
                val b = ((298 * yy + 541 * cb + 128) shr 8).coerceIn(0, 255)
                if (yy > top) top = yy
                px[oy * outW + ox] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
        if (top < 6) return null   // black: a decoder that couldn't
        val bmp = Bitmap.createBitmap(px, outW, outH, Bitmap.Config.ARGB_8888)
        val o = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.JPEG, 72, o)
        bmp.recycle()
        return o.toByteArray()
    }

    // ── The order, and the run ───────────────────────────────────────────

    private var step = 10_000L
    private var n = 0
    private lateinit var done: BooleanArray
    private val made = HashMap<Int, ByteArray?>()   // per key frame: what it gave (several slots can share one)

    private fun nearestKey(t: Long): Int {
        var lo = 0; var hi = keyMs.size - 1
        while (lo < hi) { val m = (lo + hi) / 2; if (keyMs[m] < t) lo = m + 1 else hi = m }
        return if (lo > 0 && t - keyMs[lo - 1] < keyMs[lo] - t) lo - 1 else lo
    }

    private fun coarse(from: Int, to: Int): Sequence<Int> = sequence {
        val count = to - from + 1; if (count <= 0) return@sequence
        var top = 1; while (top < count) top = top shl 1
        val seen = HashSet<Int>()
        var st = top
        while (st >= 1) { var i = 0; while (i < count) { if (seen.add(i)) yield(from + i); i += st }; st = st shr 1 }
    }

    private var spread = IntArray(0)
    /** Pictures that came to nothing the first time: when each may be asked for once more. */
    private val again = HashMap<Int, Long>()
    private val retried = HashSet<Int>()
    private var onlyFocus = false

    private fun pick(): Int? {
        val now = System.currentTimeMillis()
        fun open(i: Int) = i in 0 until n && !done[i] && (again[i] ?: 0L) <= now
        val f = focus
        if (f >= 0) {
            val s = (f / step).toInt(); val d = dir
            if (d != 0) for (j in 0..2) { val i = s + j * d; if (open(i)) return i }
            for (j in 0..3) for (sg in intArrayOf(-1, 1)) { val i = s + j * sg; if (open(i)) return i }
        }
        if (onlyFocus || hold || System.currentTimeMillis() < easeUntil) return null
        if (light != null) {
            val ps = (pos / step).toInt()
            coarse((ps - 1).coerceAtLeast(0), (ps + 4).coerceAtMost(n - 1)).firstOrNull { open(it) }?.let { return it }
            return spread.firstOrNull { open(it) }
        }
        val ps = (pos / step).toInt()
        coarse((ps - 1).coerceAtLeast(0), (ps + 12).coerceAtMost(n - 1)).firstOrNull { open(it) }?.let { return it }
        spread.firstOrNull { open(it) }?.let { return it }
        coarse((ps - 60).coerceAtLeast(0), (ps + 120).coerceAtMost(n - 1)).firstOrNull { open(it) }?.let { return it }
        return coarse(0, n - 1).firstOrNull { open(it) }
    }

    private fun run() {
        try {
            readIndex()
            openDecoder()
        } catch (e: Throwable) {
            val why = e.message ?: e.javaClass.simpleName
            main.post { failed(why) }
            closeDecoder()
            catcher?.release()
            return
        }
        val mbps = if (total > 0 && durMs > 0) total * 8.0 / (durMs / 1000.0) / 1e6 else 0.0
        step = light?.stepMs ?: if (mbps >= 20) 30_000 else 10_000
        // A phone: at most about 400 pictures (a long film spaced wider; dragging doesn't need every 10 s).
        // A TV keeps one every 10 s: each ◀ ▶ press its own picture.
        if (!tv && light == null) step = maxOf(step, ((durMs / 400 + 999) / 1000) * 1000)
        n = (durMs / step).toInt() + 1
        done = BooleanArray(n)
        val even = light?.spread ?: 96
        spread = IntArray(even) { ((durMs * (it + 0.5) / even) / step).toInt().coerceIn(0, n - 1) }.distinct().toIntArray()
        main.post { ready(step, n) }
        log("previews: from the file's key frames (${keyMs.size} of them, a picture every ${step / 1000} s, ${"%.0f".format(mbps)} Mb/s)")
        // Kept from another time (or made ahead): the episode's pictures, from any file of it as long as
        // its length matches (another release with another cut would show the wrong moments).
        val dir = File(cacheRoot, dirName(key) + "_" + step)
        runCatching {
            val was = File(dir, "length").takeIf { it.exists() }?.readText()?.trim()?.toLongOrNull()
            if (was != null && kotlin.math.abs(was - durMs) > 3_000) { log("previews: kept ones were for a file ${was / 1000} s long, this is ${durMs / 1000} s: made again"); dir.deleteRecursively() }
        }
        runCatching {
            dir.listFiles()?.forEach { f -> f.name.removeSuffix(".jpg").toIntOrNull()?.takeIf { it in 0 until n }?.let { i -> done[i] = true; val b = f.readBytes(); main.post { put(i, b) } } }
            dir.setLastModified(System.currentTimeMillis())
        }
        val kept = done.count { it }
        if (kept > 0) log("previews: $kept kept from before")
        dir.mkdirs()
        runCatching { File(dir, "length").writeText(durMs.toString()) }
        trim()
        val t0 = System.currentTimeMillis()
        var idle = 0
        var pictures = 0; var misses = 0; var noted = false; var none = 0
        fun counted() { percent = if (light != null) spread.count { done[it] } * 100 / spread.size.coerceAtLeast(1) else done.count { it } * 100 / n }
        counted()
        val startBytes = fetched
        while (running) {
            val i = pick()
            if (i == null) {
                if (done.all { it } || aheadDone()) break
                // Nothing to make for now: an old stick gets the decoder's memory back.
                if (light != null && dec != null && (++idle >= 12 || System.currentTimeMillis() < easeUntil)) { closeDecoder(); catcher?.release(); catcher = null }
                // An old stick with its share made: it only waits for you to move, gently.
                if (light != null && again.isEmpty()) { var slept = 0L; while (running && focus < 0 && slept < 1_000) { Thread.sleep(100); slept += 100 } }
                else Thread.sleep(250)
                continue
            }
            idle = 0
            val k = nearestKey(i * step)
            if (kotlin.math.abs(keyMs[k] - i * step) > step * 6 / 10) { done[i] = true; counted(); main.post { put(i, null) }; continue }
            var err: Throwable? = null
            // An old decoder sometimes says it's finished without giving the picture; asked again, it does.
            val jpg = if (made.containsKey(k)) made[k] else runCatching { keyFrame(k)?.let { if (dec == null) openDecoder(); decode(it) ?: if (light != null) decode(it) else null } }.onFailure { err = it }.getOrNull().also { made[k] = it }
            err?.let { e ->
                misses++
                if (misses >= 8) { main.post { broken(e.message ?: e.javaClass.simpleName) }; return@let }
            }
            if (misses >= 8) break
            // The light way: a decoder that failed is opened afresh, and one that never gives a picture is changed for the other.
            if (light != null && jpg == null && pictures == 0) none++
            if (light != null && (err != null || none >= 3 && pictures == 0)) {
                log("previews: decoder ${way + 1}: " + (err?.let { it.javaClass.simpleName + " " + (it.message ?: "") } ?: "no pictures"))
                closeDecoder()
                val before = way
                if (none >= 3 && pictures == 0) { way++; none = 0 }
                val again = runCatching { openDecoder() }
                if (again.isFailure) { main.post { broken(if (before == 0) "the decoder gave no pictures" else "no decoder here can make them") }; break }
                if (way != before) { made.remove(k); continue }
            }
            // Nothing the first time (the decoder short of memory, a request that failed): asked for once more, later.
            if (jpg == null && retried.add(i)) { made.remove(k); again[i] = System.currentTimeMillis() + 20_000; continue }
            again.remove(i)
            if (jpg != null) { misses = 0; pictures++; runCatching { File(dir, "$i.jpg").writeBytes(jpg) } }
            done[i] = true
            counted()
            main.post { put(i, jpg) }
            // An old stick gets its breath back between pictures, unless you're moving.
            if (light != null) { var slept = 0L; while (running && focus < 0 && slept < light.rest) { Thread.sleep(100); slept += 100 } }
            // Mobile data: once the size of a picture is known, a heavy film only where you're moving.
            if (!onlyFocus && pictures == 6 && metered() && !PreviewData.mobile) {
                val each = (fetched - startBytes) / 6
                val est = each * n / (1 shl 20)
                if (est > 40) { onlyFocus = true; onlyMoving(); if (!noted) { noted = true; log("previews: on mobile data, only where you move (the whole film would be about $est MB)") } }
            }
        }
        closeDecoder()
        catcher?.release()
        if (running && (done.all { it } || aheadDone())) { runCatching { File(dir, "complete").writeText("1") }; main.post { finished() } }
        if (pictures > 0) log("previews: $pictures pictures in ${(System.currentTimeMillis() - t0) / 1000} s, ${(fetched - startBytes) / (1 shl 20)} MB")
    }

    private fun aheadDone() = ahead && light != null && again.isEmpty() && spread.all { done[it] }

    /** Kept pictures past 300 MB, or untouched for a week: the oldest films' go. */
    private fun trim() = runCatching {
        val week = System.currentTimeMillis() - 7L * 86_400_000L
        cacheRoot.listFiles()?.filter { it.isDirectory && it.lastModified() < week }?.forEach { it.deleteRecursively() }
        val dirs = cacheRoot.listFiles()?.filter { it.isDirectory }?.sortedBy { it.lastModified() } ?: return@runCatching
        var size = dirs.sumOf { d -> d.listFiles()?.sumOf { it.length() } ?: 0L }
        for (d in dirs) { if (size < (light?.keepMb ?: 300).toLong() shl 20) break; val s = d.listFiles()?.sumOf { it.length() } ?: 0L; d.deleteRecursively(); size -= s }
    }
}
