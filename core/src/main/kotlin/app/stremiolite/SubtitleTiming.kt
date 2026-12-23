package app.stremiolite

/** Moves every time in a subtitle file (SubRip, WebVTT, ASS), for subtitles that run early or late. */
object SubtitleTiming {
    private val srt = Regex("""(\d{1,2}):(\d{2}):(\d{2})([,.])(\d{3})""")
    private val vttShort = Regex("""(?<![\d:])(\d{2}):(\d{2})\.(\d{3})""")
    private val ass = Regex("""(\d):(\d{2}):(\d{2})\.(\d{2})""")

    private fun clock(t: Long, sep: String): String {
        val v = t.coerceAtLeast(0)
        return "%02d:%02d:%02d%s%03d".format(java.util.Locale.ROOT, v / 3_600_000, v / 60_000 % 60, v / 1000 % 60, sep, v % 1000)
    }

    fun shift(text: String, ms: Long): String = if (ms == 0L) text else text.lineSequence().joinToString("\n") { line ->
        when {
            line.startsWith("Dialogue:") -> ass.replace(line) { m ->
                val (h, mi, s, cs) = m.destructured
                val t = (h.toLong() * 3_600_000 + mi.toLong() * 60_000 + s.toLong() * 1000 + cs.toLong() * 10 + ms).coerceAtLeast(0)
                "%d:%02d:%02d.%02d".format(java.util.Locale.ROOT, t / 3_600_000, t / 60_000 % 60, t / 1000 % 60, t % 1000 / 10)
            }
            "-->" in line -> {
                if (srt.containsMatchIn(line)) srt.replace(line) { m ->
                    val (h, mi, s, sep, f) = m.destructured
                    clock(h.toLong() * 3_600_000 + mi.toLong() * 60_000 + s.toLong() * 1000 + f.toLong() + ms, sep)
                } else vttShort.replace(line) { m ->
                    val (mi, s, f) = m.destructured
                    clock(mi.toLong() * 60_000 + s.toLong() * 1000 + f.toLong() + ms, ".")
                }
            }
            else -> line
        }
    }
}
