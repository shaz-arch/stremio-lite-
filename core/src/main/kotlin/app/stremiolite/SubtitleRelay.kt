package app.stremiolite

import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.zip.GZIPInputStream

/**
 * Subtitles for VLC, passed through this device. Stremio's own player does the same job with its
 * streaming server: subtitle add-ons often give links VLC can't load as they are (no ".srt" on the
 * end, gzip-packed files from OpenSubtitles, or a dead link). Here the file is fetched, unpacked,
 * checked that it really is a subtitle file, and handed to VLC as a plain "…/sub.srt"; if one link
 * doesn't work, the next in the same language is tried.
 */
object SubtitleRelay {
    private class Entry(val urls: List<String>) { @Volatile var body: ByteArray? = null }
    private val links = LinkedHashMap<String, Entry>()
    private var server: ServerSocket? = null

    @Synchronized private fun start(): Int {
        server?.takeIf { !it.isClosed }?.let { return it.localPort }
        val s = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
        server = s
        Thread {
            while (!s.isClosed) {
                val c = runCatching { s.accept() }.getOrNull() ?: break
                Thread { runCatching { serve(c) }; runCatching { c.close() } }.apply { isDaemon = true }.start()
            }
        }.apply { isDaemon = true }.start()
        return s.localPort
    }

    /** A link VLC can load: the first of [urls] (in order) that gives a real subtitle file. */
    fun wrap(urls: List<String>): String {
        val ext = urls.firstOrNull()?.substringBefore('?')?.substringAfterLast('.', "")?.lowercase()
            ?.takeIf { it == "vtt" || it == "ass" || it == "ssa" } ?: "srt"
        val token = java.util.UUID.randomUUID().toString().replace("-", "").take(16)
        synchronized(links) {
            links[token] = Entry(urls.distinct().take(6))
            while (links.size > 20) links.remove(links.keys.first())
        }
        return "http://127.0.0.1:${start()}/sub/$token.$ext"
    }

    /** The file at [url], unpacked, if it looks like subtitles (SRT, WebVTT or ASS); else null. */
    fun fetch(url: String): ByteArray? {
        var bytes = runCatching { Http.getBytes(url, 20_000) }.getOrNull() ?: return null
        if (bytes.size > 2 && bytes[0] == 0x1f.toByte() && bytes[1] == 0x8b.toByte()) {
            bytes = runCatching {
                GZIPInputStream(bytes.inputStream()).use { g ->
                    val o = ByteArrayOutputStream(); val buf = ByteArray(16_384)
                    while (true) { val n = g.read(buf); if (n < 0) break; o.write(buf, 0, n) }
                    o.toByteArray()
                }
            }.getOrNull() ?: return null
        }
        val head = String(bytes, 0, minOf(bytes.size, 20_000), Charsets.ISO_8859_1)
        val looksRight = "-->" in head || "[Script Info]" in head || "Dialogue:" in head
        return if (looksRight) bytes else null
    }

    private fun serve(c: Socket) {
        val input = c.getInputStream()
        val sb = StringBuilder()
        var first: String? = null
        while (true) {
            val b = input.read(); if (b < 0) return
            if (b == '\n'.code) {
                val l = sb.toString().trimEnd('\r'); sb.setLength(0)
                if (l.isEmpty()) break
                if (first == null) first = l
            } else if (sb.length < 4_000) sb.append(b.toChar())
        }
        val parts = first?.split(' ') ?: return
        val head = parts.getOrNull(0) == "HEAD"
        val token = parts.getOrNull(1)?.removePrefix("/sub/")?.substringBefore('.') ?: return
        val out = c.getOutputStream()
        val e = synchronized(links) { links[token] }
        val body = e?.let { it.body ?: it.urls.firstNotNullOfOrNull { u -> fetch(u) }?.also { b -> it.body = b } }
        if (body == null) {
            out.write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray()); out.flush(); return
        }
        out.write("HTTP/1.1 200 OK\r\nContent-Type: text/plain; charset=utf-8\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n".toByteArray())
        if (!head) out.write(body)
        out.flush()
    }
}
