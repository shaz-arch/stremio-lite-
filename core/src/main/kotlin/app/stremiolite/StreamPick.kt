package app.stremiolite

import org.json.JSONObject
import java.net.URLEncoder

class Stream(
    val url: String,
    val addon: String,
    val quality: String,
    val tags: String,
    val size: String,
    val sizeMb: Double,
    val provider: String,
    val cached: Boolean?,
    val rank: Int,
    val order: Int,
    /** Everything the add-on said about it, upper-cased, for scoring. */
    val text: String,
    /** e.g. "Atmos 5.1", "2.0" (blank if the add-on doesn't say). */
    val audio: String = "",
    /** e.g. "English, Hindi" or "Multi" (blank if not said). */
    val langs: String = "",
    /** Seeders for a not-yet-cached torrent (0 if not said). */
    val seeders: Int = 0,
) {
    val summary: String
        get() = listOf(quality.padEnd(5), tags, audio, size, provider, if (seeders > 0 && cached != true) "$seeders seeds" else "")
            .filter { it.isNotBlank() }.joinToString("  ")

    /** The release group (e.g. "NTB" in "Show.S01E02.1080p.WEB-DL-NTB.mkv"), if one can be seen. */
    val group: String by lazy {
        // Parts of a release's name that follow a hyphen but aren't a group ("WEB-DL", "WEB-Rip").
        val notGroups = setOf("DL", "RIP", "DLRIP", "HD", "SD", "HDR", "DV", "TS", "TC", "CAM", "NF", "AMZN")
        val file = Regex("""-([A-Z0-9]{2,15})\.(MKV|MP4|AVI|M4V|TS)\b""").findAll(text).map { it.groupValues[1] }.lastOrNull { it !in notGroups }
        file ?: Regex("""-([A-Z0-9]{2,15})(?=\s|$|\]|\))""").findAll(text).map { it.groupValues[1] }.lastOrNull { it !in notGroups } ?: ""
    }

    /** What a later episode should try to match. */
    val source: String get() = tags.split(' ').firstOrNull { it in setOf("REMUX", "BluRay", "WEB-DL", "WEBRip", "HDTV") } ?: ""
}

/** The release last played for each show, so the next episode keeps the same look and timing. */
class Pref(val group: String, val quality: String, val source: String)


/** Reads an add-on's stream entries into [Stream]s, and asks add-ons for streams directly. */
object StreamParse {
    private const val TIMEOUT_MS = 10_000

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    fun shortName(name: String) = AddonNames.shown(name.substringBefore('|').trim().ifEmpty { name }).take(22)

    private val sizeRegex = Regex("""(\d+(?:[.,]\d+)?)\s*(GB|MB|GiB|MiB)""", RegexOption.IGNORE_CASE)

    fun parse(o: JSONObject, url: String, addon: String, order: Int): Stream {
        val name = o.optString("name")
        val hints = o.optJSONObject("behaviorHints")
        val text = name + " " + o.optString("title") + " " + o.optString("description") + " " + (hints?.optString("filename") ?: "")
        val up = text.uppercase()

        val (quality, rank) = when {
            "2160" in up || "4K" in up || "UHD" in up -> "4K" to 4
            "1080" in up -> "1080p" to 3
            "720" in up -> "720p" to 2
            "480" in up || "SD" in up.split(Regex("[^A-Z0-9]")) -> "480p" to 1
            else -> "?" to 0
        }
        val tags = buildList {
            if (Regex("""\bDV\b|DOLBY ?VISION|\bDOVI\b""").containsMatchIn(up)) add("DV")
            if ("HDR" in up) add("HDR")
            when {
                "HEVC" in up || "X265" in up || "H265" in up || "H.265" in up -> add("HEVC")
                Regex("""\bAV1\b""").containsMatchIn(up) -> add("AV1")
                "X264" in up || "H264" in up || "H.264" in up || Regex("""\bAVC\b""").containsMatchIn(up) -> add("H.264")
            }
            when {
                "REMUX" in up -> add("REMUX")
                "BLURAY" in up || "BLU-RAY" in up || "BDRIP" in up || "BRRIP" in up -> add("BluRay")
                "WEB-DL" in up || "WEBDL" in up -> add("WEB-DL")
                "WEBRIP" in up -> add("WEBRip")
                "HDTV" in up -> add("HDTV")
                Best.isCam(up) -> add("CAM")
            }
        }.joinToString(" ")

        val bytes = hints?.optLong("videoSize", 0L) ?: 0L
        val sizeMb = when {
            bytes > 0 -> bytes / 1_048_576.0
            else -> sizeRegex.find(text)?.let { m ->
                val v = m.groupValues[1].replace(',', '.').toDoubleOrNull() ?: 0.0
                if (m.groupValues[2].uppercase().startsWith("G")) v * 1024 else v
            } ?: 0.0
        }
        val size = when {
            sizeMb >= 1024 -> "%.1f GB".format(sizeMb / 1024)
            sizeMb > 0 -> "%.0f MB".format(sizeMb)
            else -> ""
        }

        // Debrid tag such as [RD+] / [TB+] (cached) or [TB download] (not cached yet).
        val bracket = Regex("""\[([A-Za-z]{2,4})(\+| download)?[^\]]*]""").find(name)
        val provider = bracket?.let { "[" + it.groupValues[1].uppercase() + (if (it.groupValues[2] == "+") "+" else "") + "]" } ?: ""
        val lowerName = name.lowercase()
        val cached = when {
            bracket?.groupValues?.get(2) == "+" || "⚡" in name -> true
            bracket?.groupValues?.get(2) == " download" || "⏳" in name || "uncached" in lowerName -> false
            else -> null
        }
        // Needs special headers: played through a link on this device that adds them.
        val headers = HeaderBridge.headersOf(hints?.optJSONObject("proxyHeaders"))
        val playUrl = if (headers.isEmpty()) url else HeaderBridge.wrap(url, headers)
        return Stream(playUrl, addon, quality, tags, size, sizeMb, provider, cached, rank, order, up, audio(up), langs(text, up), seeders(text))
    }
    private fun audio(up: String): String {
        val kind = when {
            "ATMOS" in up -> "Atmos"
            "TRUEHD" in up -> "TrueHD"
            Regex("""DTS-?HD|DTS-?X""").containsMatchIn(up) -> "DTS-HD"
            Regex("""\bDTS\b""").containsMatchIn(up) -> "DTS"
            Regex("""DD\+|DDP|E-?AC-?3""").containsMatchIn(up) -> "DD+"
            Regex("""\bAAC\b""").containsMatchIn(up) -> "AAC"
            else -> ""
        }
        val ch = Regex("""(?<![\d.])([2578])[ .]([01])(?![\d])""").find(up)?.let { "${it.groupValues[1]}.${it.groupValues[2]}" } ?: ""
        return listOf(kind, ch).filter { it.isNotEmpty() }.joinToString(" ")
    }

    private val flagLangs = mapOf(
        "🇬🇧" to "English", "🇺🇸" to "English", "🇮🇳" to "Hindi", "🇪🇸" to "Spanish", "🇲🇽" to "Spanish", "🇫🇷" to "French",
        "🇩🇪" to "German", "🇮🇹" to "Italian", "🇵🇹" to "Portuguese", "🇧🇷" to "Portuguese", "🇷🇺" to "Russian", "🇯🇵" to "Japanese",
        "🇰🇷" to "Korean", "🇨🇳" to "Chinese", "🇵🇰" to "Urdu", "🇸🇦" to "Arabic", "🇹🇷" to "Turkish", "🇳🇱" to "Dutch", "🇵🇱" to "Polish",
    )
    private val wordLangs = listOf("ENGLISH", "HINDI", "URDU", "SPANISH", "FRENCH", "GERMAN", "ITALIAN", "PORTUGUESE", "RUSSIAN",
        "JAPANESE", "KOREAN", "CHINESE", "ARABIC", "TURKISH", "TAMIL", "TELUGU", "DUTCH", "POLISH")

    private fun langs(text: String, up: String): String {
        val found = LinkedHashSet<String>()
        flagLangs.forEach { (flag, name) -> if (flag in text) found += name }
        wordLangs.forEach { w -> if (Regex("""\b$w\b""").containsMatchIn(up)) found += w.lowercase().replaceFirstChar { it.uppercase() } }
        return when {
            found.size > 3 -> "Multi (${found.size})"
            found.isNotEmpty() -> found.joinToString(", ")
            Regex("""\bMULTI\b|DUAL[ .-]?AUDIO""").containsMatchIn(up) -> "Multi"
            else -> ""
        }
    }

    private fun seeders(text: String): Int =
        (Regex("""👤\s*(\d+)""").find(text) ?: Regex("""(?i)seed(?:er)?s?\W{0,3}(\d+)""").find(text))
            ?.groupValues?.get(1)?.toIntOrNull() ?: 0

    /**
     * Asks the stream add-ons directly (blocking, for background checks) whether a stream that
     * Play best would choose exists right now.
     */
    fun availableNow(addons: List<Addon>, type: String, id: String): Boolean = bestPlayable(addons, type, id) != null

    /**
     * With an AIOStreams on the account, the other stream add-ons (Torrentio and the like) are
     * fail-safes: asked only when AIOStreams gives nothing playable. Without one, all are asked.
     */
    fun tiers(streamAddons: List<Addon>): Pair<List<Addon>, List<Addon>> {
        val main = streamAddons.filter { StreamSetup.isAioStreams(it) }
        return if (main.isEmpty() || main.size == streamAddons.size) streamAddons to emptyList()
        else main to streamAddons.filter { it !in main }
    }

    /**
     * An entry that's a web page rather than a video (an add-on's "open in browser" link, or a page on
     * its own site such as a ratings or details page): (label, link), or null for a real stream.
     */
    fun webLink(o: JSONObject, addon: Addon): Pair<String, String>? {
        val label = listOf("name", "title", "description").map { o.optString(it).replace(Regex("\\s+"), " ").trim() }
            .filter { it.isNotEmpty() }.joinToString(" · ").take(90).ifEmpty { shortName(addon.name) }
        o.optString("externalUrl").takeIf { it.startsWith("http") && o.optString("url").isBlank() }?.let { return label to it }
        val url = o.optString("url")
        if (!url.startsWith("http")) return null
        val path = url.substringBefore('?').lowercase()
        val ownSite = runCatching { java.net.URL(url).host == java.net.URL(addon.transportUrl).host }.getOrDefault(false)
        // A page, not a video: any add-on's configure or sign-up page (even on another site), or its own details pages.
        if (path.endsWith(".html") || path.endsWith(".htm") || path.endsWith("/configure") || path.contains("/configure/") || (ownSite && path.contains("/details"))) return label to url
        return null
    }

    /**
     * When AIOStreams last gave nothing: for 10 minutes after, titles go straight to the fail-safes
     * (no waiting on it each time); then it's asked first again, and back to normal once it answers.
     */
    @Volatile private var mainDownUntil = 0L
    private const val MAIN_DOWN_MS = 10 * 60_000L
    fun mainDown() = System.currentTimeMillis() < mainDownUntil
    fun noteMain(worked: Boolean) { mainDownUntil = if (worked) 0L else System.currentTimeMillis() + MAIN_DOWN_MS }

    /** Something here could play now (not waiting to be fetched by the debrid service). */
    fun hasPlayable(found: List<Stream>) = found.any { it.cached != false }

    /** The same file from two add-ons: same height, size and release group. */
    fun dupKey(s: Stream): String = if (s.sizeMb > 0) s.quality + "|" + Math.round(s.sizeMb * 10) + "|" + s.group.lowercase() else s.url

    fun addUnique(found: MutableList<Stream>, s: Stream) { val k = dupKey(s); if (found.none { dupKey(it) == k }) found += s }

    /** Every direct stream the add-ons offer for a title right now (blocking); fail-safes only if needed. */
    fun fetchAll(addons: List<Addon>, type: String, id: String): List<Stream> {
        val (main, backup) = tiers(addons.filter { it.supports("stream", type, id) })
        if (backup.isNotEmpty() && mainDown()) { DebugLog.add("  main add-on gave nothing a few minutes ago: fail-safes only"); return fetchFrom(backup, type, id) }
        val found = fetchFrom(main, type, id)
        if (backup.isNotEmpty()) noteMain(hasPlayable(found))
        if (backup.isNotEmpty() && !hasPlayable(found)) {
            DebugLog.add("  nothing ready from the main add-on: asking the fail-safes")
            fetchFrom(backup, type, id).forEach { addUnique(found, it) }
        }
        return found
    }

    /** Only the fail-safes' streams (blocking), for when the main add-on's picks turn out not to open. */
    fun fetchBackup(addons: List<Addon>, type: String, id: String): List<Stream> =
        tiers(addons.filter { it.supports("stream", type, id) }).second.let {
            if (it.isEmpty()) { DebugLog.add("  none of the best few opened, and there are no fail-safes"); emptyList() }
            else { DebugLog.add("  none of the best few opened: trying the fail-safes"); fetchFrom(it, type, id) }
        }

    private fun fetchFrom(addons: List<Addon>, type: String, id: String): MutableList<Stream> {
        val found = mutableListOf<Stream>()
        for (a in addons) {
            val url = a.base + "/stream/" + enc(type) + "/" + enc(id) + ".json"
            val start = System.currentTimeMillis()
            val r = runCatching { JSONObject(Http.get(url, timeoutMs = TIMEOUT_MS)).optJSONArray("streams") }
            val arr = r.getOrNull()
            if (arr == null) {
                DebugLog.add("  " + shortName(a.name) + ": failed after " + DebugLog.ms(start) + " (" + (r.exceptionOrNull()?.let { Http.describe(it) } ?: "no streams list") + ")")
                continue
            }
            val before = found.size
            var notReady = 0
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val link = o.optString("url")
                if (link.startsWith("http") && webLink(o, a) == null) {
                    val s = parse(o, link, shortName(a.name), found.size)
                    if (s.cached == false) notReady++
                    addUnique(found, s)
                }
            }
            DebugLog.add("  " + shortName(a.name) + ": " + arr.length() + " answered, " + (found.size - before) + " direct" +
                (if (notReady > 0) " ($notReady not cached)" else "") + " in " + DebugLog.ms(start))
        }
        return found
    }

    private fun minutesFor(type: String) = if (type == "movie") 110.0 else 45.0

    /**
     * The stream Play best would choose now, with its score, if it really plays: the best few links
     * are checked (broken releases give a tiny error clip), up to 3 of them.
     */
    fun bestPlayable(addons: List<Addon>, type: String, id: String): Pair<Stream, Double>? =
        playableAbove(fetchAll(addons, type, id), minutesFor(type), Double.NEGATIVE_INFINITY)

    /**
     * A stream clearly better than [bar] (a score from [bestPlayable]) that really plays, or null.
     * "Clearly" means a step up Play best would notice, e.g. a better source, audio or size, not a tie.
     */
    fun betterThan(addons: List<Addon>, type: String, id: String, bar: Double): Pair<Stream, Double>? =
        playableAbove(fetchAll(addons, type, id), minutesFor(type), bar + BETTER_BY)

    const val BETTER_BY = 15.0

    private fun playableAbove(found: List<Stream>, minutes: Double, above: Double): Pair<Stream, Double>? {
        val ranked = found.mapNotNull { s -> Best.score(s, minutes)?.let { s to it } }
            .filter { it.second > above }
            .sortedWith(compareBy<Pair<Stream, Double>>({ -it.second }, { it.first.order }))
        for (c in ranked.take(3)) if (!StreamCheck.broken(c.first.url)) return c
        return null
    }

}

/**
 * Scores streams for a 1080p stick playing through VLC over Wi-Fi, after Stremio Origin's approach:
 * read each stream's own text, leave out what won't play, prefer the best picture the device shows,
 * a good source, English (or multi-language) audio, and a bitrate Wi-Fi carries comfortably.
 */
object Best {
    /**
     * What this device can show and play. Classic and anything that hasn't looked: [Device.OLD_STICK]
     * (a 1080p stick on Wi-Fi, the rules Play best always had). Modern reads its TV and sets this.
     */
    class Device(
        /** It has looked (otherwise the old stick's rules, unchanged). */
        val known: Boolean = false,
        /** A 4K screen and a hardware decoder that plays 4K HEVC. */
        val fourK: Boolean = false,
        /** The screen shows HDR10 (and 10-bit HEVC decodes in hardware). */
        val hdr10: Boolean = false,
        /** The screen and the decoder both do Dolby Vision. */
        val dolbyVision: Boolean = false,
        /** 10-bit HEVC in hardware. */
        val hevc10: Boolean = false,
        /** AV1 in hardware. */
        val av1: Boolean = false,
        /** Sound formats the TV or soundbar takes as they are: "AC3", "EAC3", "ATMOS", "DTS", "TRUEHD". */
        val passthrough: Set<String> = emptySet(),
    ) {
        companion object { val OLD_STICK = Device() }
    }
    @Volatile var device: Device = Device.OLD_STICK

    /** 4K is in play: the device shows it and the connection (if measured) carries it. */
    private fun fourKOk(): Boolean = device.fourK && (linkMbps?.let { it >= 25.0 } ?: true)

    // Bitrate for an old 1080p stick on Wi-Fi: 6-15 Mbps looks as good as it gets on its screen and
    // streams comfortably; above 15 is marked down progressively, above 25 heavily.
    private const val SWEET_LOW = 6.0
    private const val SWEET_HIGH = 15.0
    private const val HEAVY = 25.0

    /**
     * What a stream should stay under on this device's connection, from the speed test (null =
     * not measured). Streams above it are marked down, enough to choose a smaller file of the same
     * quality, or a lower quality when it's far over; never ruled out.
     */
    @Volatile var linkMbps: Double? = null

    /**
     * Chosen limits for this device: the tallest picture (720, 1080…) and the biggest file (GB); 0 = none.
     * Anything over one comes after everything within them, so a title with nothing smaller still plays.
     */
    @Volatile var maxHeight = 0
    @Volatile var maxGb = 0
    private val heights = mapOf(4 to 2160, 3 to 1080, 2 to 720, 1 to 480)
    fun overLimit(s: Stream): Boolean =
        (maxHeight > 0 && (heights[s.rank] ?: 0) > maxHeight) || (maxGb > 0 && s.sizeMb > maxGb * 1024.0)

    private val camWords = Regex("""\b(CAM|CAMRIP|HDCAM|TS|HDTS|TELESYNC|TC|TELECINE|SCR|SCREENER|DVDSCR)\b""")
    fun isCam(up: String) = camWords.containsMatchIn(up)

    private val englishTags = Regex("""\b(ENG|ENGLISH)\b|🇬🇧|🇺🇸""")
    private val multiTags = Regex("""\b(MULTI|DUAL|DUAL[ -]AUDIO)\b""")
    private val otherTags = Regex(
        """\b(ITA|ITALIAN|FRE|FRENCH|VFF|VFQ|VF|TRUEFRENCH|SPA|SPANISH|ESP|CASTELLANO|LATINO|GER|GERMAN|DEU|RUS|RUSSIAN|""" +
            """POR|PORTUGUESE|PT-BR|POL|POLISH|TUR|TURKISH|HIN|HINDI|TAM|TAMIL|TEL|TELUGU|KOR|KOREAN|JPN|JAPANESE|""" +
            """CHI|CHINESE|ARA|ARABIC|DUT|DUTCH|NLD)\b|🇮🇹|🇫🇷|🇪🇸|🇲🇽|🇩🇪|🇷🇺|🇵🇹|🇧🇷|🇵🇱|🇹🇷|🇮🇳|🇰🇷|🇯🇵|🇨🇳|🇳🇱"""
    )

    /** "2h37min", "1h 52m", "45min", "110" → minutes. */
    fun minutes(runtime: String): Double? {
        val t = runtime.lowercase()
        val h = Regex("""(\d+)\s*h""").find(t)?.groupValues?.get(1)?.toDoubleOrNull() ?: 0.0
        val m = Regex("""(\d+)\s*m""").find(t)?.groupValues?.get(1)?.toDoubleOrNull()
            ?: if (h == 0.0) t.trim().toDoubleOrNull() else null
        val total = h * 60 + (m ?: 0.0)
        return if (total in 5.0..600.0) total else null
    }

    /** Why [score] leaves a stream out (for the "Why this stream?" screen). */
    fun whyOut(s: Stream): String = when {
        isCam(s.text) -> "cam copy"
        s.cached == false -> "not cached yet"
        s.rank >= 4 && !device.fourK -> "4K: above this device"
        s.rank >= 4 && !fourKOk() -> "4K: needs a faster connection (speed test)"
        Regex("""\bHI10P?\b""").containsMatchIn(s.text) -> "10-bit H.264"
        else -> "left out"
    }

    /** A score, or null when the stream shouldn't be auto-played at all. */
    /**
     * A nudge towards the release the last episode used: enough to choose it over a similar
     * stream, never enough to pick a worse resolution or anything score() rules out.
     */
    fun match(s: Stream, prefer: Pref?): Double {
        if (prefer == null) return 0.0
        var b = 0.0
        if (prefer.group.isNotEmpty() && s.group == prefer.group) b += 40.0
        if (s.quality == prefer.quality) b += 15.0
        if (prefer.source.isNotEmpty() && s.source == prefer.source) b += 10.0
        return b
    }

    fun score(s: Stream, minutes: Double): Double? {
        val up = s.text
        if (isCam(up)) return null
        if (s.cached == false) return null                            // debrid file not ready yet
        if (s.rank >= 4 && !fourKOk()) return null                    // 4K: above this device (or its connection)
        if (Regex("""\bHI10P?\b""").containsMatchIn(up)) return null  // 10-bit H.264: no hardware decoder

        var sc = when (s.rank) { 4 -> 380.0; 3 -> 300.0; 2 -> 200.0; 1 -> 80.0; else -> 160.0 }
        val d = device
        sc += when {
            "REMUX" in s.tags -> 10.0          // best source, but huge files for no visible gain on this stick
            "BluRay" in s.tags -> 24.0
            "WEB-DL" in s.tags || "WEBRip" in s.tags -> 20.0
            "HDTV" in s.tags -> 4.0
            else -> 0.0
        }
        when {
            // Dolby Vision: right on a screen that does it; elsewhere a DV-only file shows wrong colours.
            "DV" in s.tags && d.dolbyVision -> sc += 8.0
            "DV" in s.tags -> sc -= if ("HDR" in s.tags && d.hdr10) 0.0 else if ("HDR" in s.tags) 20.0 else 60.0
            // HDR10: a gain on an HDR screen (more so in 4K); tone-mapped on an SDR one.
            "HDR" in s.tags && d.hdr10 -> sc += if (s.rank >= 4) 12.0 else 4.0
            "HDR" in s.tags -> sc -= 10.0
        }
        // 10-bit HEVC (most HDR) needs the decoder for it, once the device has said what it has.
        if (d.known && !d.hevc10 && "HEVC" in s.tags && ("HDR" in s.tags || Regex("""\b10[ -]?BIT\b""").containsMatchIn(up))) sc -= 80.0
        if (Regex("""\bAV1\b""").containsMatchIn(up) && !d.av1) sc -= 200.0
        sc += when {
            "TRUEHD" in up -> if ("TRUEHD" in d.passthrough) 16.0 else -20.0
            Regex("""\bDTS""").containsMatchIn(up) -> if ("DTS" in d.passthrough) 10.0 else -20.0
            ("EAC3" in up || "DDP" in up || "DD+" in up) && "ATMOS" in up && "ATMOS" in d.passthrough -> 18.0
            "EAC3" in up || "DDP" in up || "DD+" in up -> 14.0
            "AC3" in up || Regex("""\bDD\b""").containsMatchIn(up) -> 12.0
            "AAC" in up -> 8.0
            else -> 0.0
        }

        val eng = englishTags.containsMatchIn(up)
        val multi = multiTags.containsMatchIn(up)
        val other = otherTags.containsMatchIn(up)
        sc += when {
            eng -> 30.0
            multi -> -10.0
            other -> -160.0       // only another language named: last resort
            else -> 0.0           // nothing named: usually the original
        }

        if (s.cached == true) sc += 10.0
        if (s.sizeMb > 0) {
            val mbps = s.sizeMb * 8 / (minutes * 60)
            // 4K's sweet spot sits higher (15-40 Mbps, heavy past 60); everything else as for the stick.
            val low = if (s.rank >= 4) 15.0 else SWEET_LOW
            val high = if (s.rank >= 4) 40.0 else SWEET_HIGH
            val heavy = if (s.rank >= 4) 60.0 else HEAVY
            sc += when {
                mbps < low -> mbps / low * 14                          // small files: a little softer
                mbps <= high -> 14.0 + (mbps - low) / (high - low) * 6  // the sweet spot
                mbps <= heavy -> 20.0 - (mbps - high) * 3              // fading out
                else -> -10.0 - (mbps - heavy) * 6                     // likely to buffer
            }
            linkMbps?.let { limit -> if (mbps > limit) sc -= 30.0 + (mbps - limit) * 8 }   // more than your connection keeps up with
        }
        sc += SoundPick.score(s)
        if (overLimit(s)) sc -= 1000.0
        return sc
    }

    /**
     * There's a stream among [others] worth leaving [now] for (it has only audio description): about as good,
     * so never a dubbed copy or one two sizes smaller.
     */
    fun worthMoving(now: Stream, others: List<Stream>, minutes: Double, prefer: Pref? = null): Boolean {
        val next = pick(others, minutes, prefer) ?: return false
        fun plain(s: Stream) = (score(s, minutes) ?: Double.NEGATIVE_INFINITY) - SoundPick.score(s)
        return plain(next) >= plain(now) - 130
    }

    fun pick(streams: List<Stream>, minutes: Double, prefer: Pref? = null): Stream? =
        streams.mapNotNull { s -> score(s, minutes)?.let { s to it + match(s, prefer) } }
            .maxWithOrNull(compareBy<Pair<Stream, Double>>({ it.second }, { -it.first.order }))
            ?.first
}
