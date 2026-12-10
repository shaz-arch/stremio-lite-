package app.stremonino.modern

import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * A film's own chapters, from an MKV's Chapters element: found through its SeekHead (or near the
 * front), read with one or two small range requests. Empty when the file has none, isn't MKV, or
 * won't give ranges. The first edition's visible chapters, in order.
 */
object Chapters {
    class Chapter(val at: Long, val name: String)

    fun read(url: String, ua: String): List<Chapter> = runCatching { readOrFail(url, ua) }.getOrDefault(emptyList())

    private fun readOrFail(url: String, ua: String): List<Chapter> {
        val local = url.startsWith("file:")
        fun range(from: Long, len: Int): ByteArray {
            if (local) java.io.RandomAccessFile(android.net.Uri.parse(url).path!!, "r").use { f ->
                if (from >= f.length()) return ByteArray(0)
                val n = minOf(len.toLong(), f.length() - from).toInt()
                return ByteArray(n).also { f.seek(from); f.readFully(it) }
            }
            val c = URL(url).openConnection() as HttpURLConnection
            c.connectTimeout = 10_000; c.readTimeout = 12_000; c.instanceFollowRedirects = true
            c.setRequestProperty("User-Agent", ua)
            c.setRequestProperty("Range", "bytes=$from-${from + len - 1}")
            try {
                if (c.responseCode != 206) return ByteArray(0)
                val out = ByteArrayOutputStream(len)
                c.inputStream.use { s -> val b = ByteArray(16 * 1024); while (out.size() < len) { val n = s.read(b, 0, minOf(b.size, len - out.size())); if (n < 0) break; out.write(b, 0, n) } }
                return out.toByteArray()
            } finally { c.disconnect() }
        }
        val head = range(0, 64 * 1024)
        val e = Reader(head, 0)
        if (head.size < 64 || e.id() != 0x1A45DFA3L) return emptyList()
        val hs = e.size(); e.p += hs.toInt()
        if (e.id() != 0x18538067L) return emptyList()
        e.size()
        val segStart = e.p.toLong()
        var chaptersAt = -1L
        var inHead: ByteArray? = null
        while (e.left() > 12) {
            val id = e.id(); val sz = e.size(); val at = e.p
            if (sz < 0 || id == 0x1F43B675L || at + sz > head.size) break
            when (id) {
                0x114D9B74L -> Reader(head, at).each(at + sz.toInt()) { sid, a2, s2 ->
                    if (sid != 0x4DBBL) return@each
                    var which = 0L; var where = -1L
                    Reader(head, a2).each(a2 + s2) { k, a3, s3 -> val x = Reader(head, a3); if (k == 0x53ABL) which = x.uint(s3); if (k == 0x53ACL) where = x.uint(s3) }
                    if (which == 0x1043A770L) chaptersAt = where
                }
                0x1043A770L -> inHead = head.copyOfRange(at, at + sz.toInt())
            }
            e.p = at + sz.toInt()
        }
        val data = inHead ?: run {
            if (chaptersAt < 0) return emptyList()
            val abs = segStart + chaptersAt
            val h = range(abs, 16)
            if (h.size < 8) return emptyList()
            val r = Reader(h, 0)
            if (r.id() != 0x1043A770L) return emptyList()
            val sz = r.size()
            if (sz !in 1..(1L shl 20)) return emptyList()
            val all = range(abs, r.p + sz.toInt())
            all.copyOfRange(r.p, all.size)
        }
        val out = ArrayList<Chapter>()
        var editions = 0
        Reader(data, 0).each(data.size) { id, at, sz ->
            if (id != 0x45B9L || editions++ > 0) return@each
            Reader(data, at).each(at + sz) { aid, a2, s2 ->
                if (aid != 0xB6L) return@each
                var start = -1L; var hidden = false; var name = ""
                Reader(data, a2).each(a2 + s2) { k, a3, s3 ->
                    when (k) {
                        0x91L -> start = Reader(data, a3).uint(s3)
                        0x98L -> hidden = Reader(data, a3).uint(s3) == 1L
                        0x80L -> Reader(data, a3).each(a3 + s3) { dk, a4, s4 -> if (dk == 0x85L && name.isEmpty()) name = String(data, a4, s4, Charsets.UTF_8).trim() }
                    }
                }
                if (start >= 0 && !hidden) out += Chapter(start / 1_000_000, name)
            }
        }
        return out.sortedBy { it.at }.takeIf { it.size >= 2 }.orEmpty()
    }

    private class Reader(val b: ByteArray, var p: Int) {
        fun left() = b.size - p
        fun id(): Long {
            val f = b[p].toInt() and 0xFF
            val n = Integer.numberOfLeadingZeros(f) - 23
            require(n in 1..4)
            var v = 0L
            repeat(n) { v = (v shl 8) or (b[p++].toLong() and 0xFF) }
            return v
        }
        fun size(): Long {
            val f = b[p++].toInt() and 0xFF
            val n = Integer.numberOfLeadingZeros(f) - 23
            require(n in 1..8)
            var v = (f and (0xFF shr n)).toLong()
            repeat(n - 1) { v = (v shl 8) or (b[p++].toLong() and 0xFF) }
            return if (v == (1L shl (7 * n)) - 1) -1 else v
        }
        fun uint(n: Int): Long { var v = 0L; repeat(n) { v = (v shl 8) or (b[p++].toLong() and 0xFF) }; return v }
        inline fun each(end: Int, f: (id: Long, at: Int, size: Int) -> Unit) {
            while (p < end && left() >= 2) {
                val id = id(); val sz = size(); val at = p
                if (sz < 0 || at + sz > b.size) return
                f(id, at, sz.toInt())
                p = at + sz.toInt()
            }
        }
    }
}
