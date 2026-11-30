package app.stremiolite

/**
 * Subtitles for VLC as a file. VLC for Android only loads a subtitle passed by another app from a
 * file on the device ("subtitles_location" is a file path: an http link is read as a file name and
 * silently skipped, and a link to this app can't be reached once VLC is in front). So the file is
 * fetched here (unpacked if gzip-packed, checked it really is subtitles), saved where VLC can read
 * it, and VLC gets that path.
 */
object SubtitleFile {
    class Got(val bytes: ByteArray, val ext: String)

    /** The first of [urls] that gives a real subtitle file (blocking: call in the background). */
    fun fetchFirst(urls: List<String>): Got? {
        for (u in urls.distinct().take(4)) {
            val b = SubtitleRelay.fetch(u) ?: continue
            val head = String(b, 0, minOf(b.size, 2_000), Charsets.ISO_8859_1).trimStart('﻿', ' ', '\n', '\r', 'ï', '»', '¿')
            val ext = when {
                head.startsWith("WEBVTT") -> "vtt"
                "[Script Info]" in head -> "ass"
                else -> "srt"
            }
            return Got(b, ext)
        }
        return null
    }

    /** A file name for [videoId] and [lang] ("tt0104431.en.srt"). */
    fun name(videoId: String, lang: String, ext: String): String =
        videoId.replace(Regex("[^A-Za-z0-9]+"), "_").take(40) + "." + lang.replace(Regex("[^A-Za-z]"), "").take(3).ifEmpty { "sub" } + "." + ext
}
