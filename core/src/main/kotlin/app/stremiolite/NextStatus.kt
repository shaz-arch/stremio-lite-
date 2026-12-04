package app.stremiolite

import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

/**
 * Where each Next watch title stands: ready to play, coming (with its date), or out but with no
 * streams yet. Worked out one title at a time from its details and a quick stream check, and
 * remembered for 6 hours.
 */
object NextStatus {
    enum class Group(val heading: String) { READY("Ready now"), SOON("Coming soon"), WAITING("Waiting") }

    /** [key] orders titles inside a group (Coming soon: the date, soonest first). */
    class Status(val group: Group, val detail: String, val key: Long = 0, val streams: Int = 0, val best: String = "",
                 /** The languages of the subtitles found for it (null = not looked). */
                 val subLangs: List<String>? = null,
                 /** The best stream probably carries its own subtitles ([OwnSubs]). */
                 val ownSubs: Boolean = false) {
        /** "9 streams · best 1080p H.264 WEB-DL", for Check Out. */
        val found get() = if (streams <= 0) "" else "$streams stream" + (if (streams == 1) "" else "s") + (if (best.isNotEmpty()) " · best $best" else "")
        val shape get() = if (group == Group.READY) Marks.READY else Marks.WAITING
    }

    private const val KEEP_MS = 6 * 3600_000L
    private val known = ConcurrentHashMap<String, Pair<Status, Long>>()

    fun of(id: String, now: Long = System.currentTimeMillis()): Status? =
        known[id]?.takeIf { now - it.second < KEEP_MS }?.first

    /** A result saying there's no stream is checked again sooner: often it was only a brief outage. */
    private const val RETRY_MS = 30 * 60_000L

    /**
     * Whether [id] wants checking: no result, one over 6 hours old, or one saying it doesn't play
     * (Waiting) over 30 minutes old. Its last result still shows meanwhile ([of]).
     */
    /** Refresh all: every result from before this is due again (whatever the account's copy says). */
    @Volatile var refreshedAt = 0L

    fun due(id: String, now: Long = System.currentTimeMillis()): Boolean {
        val (s, at) = known[id] ?: return true
        if (at < refreshedAt) return true
        return now - at >= (if (s.group == Group.WAITING) RETRY_MS else KEEP_MS)
    }

    fun forget(id: String) { known.remove(id); forgotten[id] = System.currentTimeMillis() }

    // ---- shared on the account -----------------------------------------------------------------
    // Results are kept in one hidden record on the Stremio account, so a title checked on one
    // device shows its status on every device without being checked again. Each result keeps the
    // time it was checked; the newest wins, and anything over 6 hours old is checked again.

    const val ID = "stremiolite:checks"
    private const val MAX_SAVED = 400
    /** Results dropped here (e.g. a stream refused): an older copy from the account doesn't bring them back. */
    private val forgotten = ConcurrentHashMap<String, Long>()
    private var lastRaw: String? = null
    private var lastSaved: String? = null

    /** Takes in results from the account's record that are newer than this device's. */
    @Synchronized fun absorb(raw: String?, now: Long = System.currentTimeMillis()) {
        if (raw == null || raw == lastRaw) return
        lastRaw = raw
        val o = runCatching { JSONObject(JSONObject(raw).optString("name")) }.getOrNull() ?: return
        o.keys().forEach { id ->
            val e = o.optJSONObject(id) ?: return@forEach
            val at = e.optLong("at")
            if (now - at >= KEEP_MS || (forgotten[id] ?: 0L) >= at) return@forEach
            val mine = known[id]
            if (mine != null && mine.second >= at) return@forEach
            read(e)?.let { known[id] = it to at }
        }
    }

    /**
     * The account record with every fresh result (this device's and the account's own), or null
     * when there's nothing new to save. Put it on the account with the library's put.
     */
    @Synchronized fun record(base: String?, now: Long = System.currentTimeMillis()): JSONObject? {
        absorb(base, now)
        val o = JSONObject()
        known.entries.filter { now - it.value.second < KEEP_MS }.sortedByDescending { it.value.second }.take(MAX_SAVED)
            .forEach { (id, v) -> o.put(id, write(v.first, v.second)) }
        val text = o.toString()
        if (text == lastSaved) return null
        lastSaved = text
        val item = base?.let { runCatching { JSONObject(it) }.getOrNull() } ?: Sync.newItem(ID, "other", "{}")
        return item.put("name", text).put("removed", true).put("temp", false).put("_mtime", Sync.iso(now))
    }

    private fun write(s: Status, at: Long): JSONObject = JSONObject().put("at", at).put("g", s.group.name).put("d", s.detail)
        .put("k", s.key).put("n", s.streams).put("b", s.best).put("os", s.ownSubs)
        .apply { s.subLangs?.let { put("sl", JSONArray(it)) } }

    private fun read(e: JSONObject): Status? {
        val g = runCatching { Group.valueOf(e.optString("g")) }.getOrNull() ?: return null
        val sl = e.optJSONArray("sl")?.let { a -> (0 until a.length()).map { a.optString(it) } }
        return Status(g, e.optString("d"), e.optLong("k"), e.optInt("n"), e.optString("b"), sl, e.optBoolean("os"))
    }

    /** Titles still to check. */
    /** "no stream right now, 2 min ago (again in 28 min)" for the debug log, or "not checked yet". */
    fun ageLine(id: String, now: Long = System.currentTimeMillis()): String {
        val (s, at) = known[id] ?: return "not checked yet"
        val mins = (now - at) / 60_000
        val left = ((if (s.group == Group.WAITING) RETRY_MS else KEEP_MS) - (now - at)) / 60_000
        return s.detail + ", " + mins + " min ago" + if (left > 0) " (again in $left min)" else " (due)"
    }

    fun missing(list: List<NextWatch.Entry>) = list.filter { due(it.id) }

    private fun metaFirst(addons: List<Addon>) = addons.filter { !it.isLocal }.sortedBy { if (AioRows.isAio(it)) 0 else 1 }

    /** How many streams Play best would take, and the one it would play. */
    private class Plays(val n: Int, val best: String, val stream: Stream?) {
        operator fun component1() = n
        operator fun component2() = best
    }

    private fun playable(addons: List<Addon>, type: String, id: String, label: String = id): Plays {
        DebugLog.add("Check: $label ($id)")
        val start = System.currentTimeMillis()
        val streamers = addons.filter { !it.isLocal && it.supports("stream", type, id) && Health.isStreamProvider(it) }
        if (streamers.isEmpty()) { DebugLog.add("  → no stream add-ons for this"); return Plays(0, "", null) }
        val p = playableFrom(streamers, type, id)
        DebugLog.add("  → " + (if (p.n > 0) "plays (" + p.n + " usable): " + p.best else "no stream right now") + " · " + DebugLog.ms(start))
        return p
    }

    /**
     * When a stream from the main add-on (AIOStreams) last really opened, in any check or title
     * page: proof that streams work, so the "Streams working · checked" line can use it.
     */
    @Volatile var mainOpenedAt = 0L

    private fun playableFrom(streamers: List<Addon>, type: String, id: String): Plays {
        val minutes = if (type == "movie") 110.0 else 45.0
        val ok = StreamParse.fetchAll(streamers, type, id).filter { Best.score(it, minutes) != null }
        // Only a stream that really opens counts (a debrid "not cached" clip doesn't), the same
        // test Wait for better uses, so the two never disagree.
        DebugLog.add("  ${ok.size} usable for this device")
        opens(ok, minutes)?.let {
            val main = StreamParse.tiers(streamers).first.map { a -> StreamParse.shortName(a.name) }
            if (it.addon in main) mainOpenedAt = System.currentTimeMillis()
            return Plays(ok.size, it.summary, it)
        }
        // The main add-on's best few didn't open: try the fail-safes too, as a title page would,
        // so a check never says "no stream" when pressing Play would have found one.
        val seen = ok.map { StreamParse.dupKey(it) }.toSet()
        val backup = StreamParse.fetchBackup(streamers, type, id).filter { Best.score(it, minutes) != null && StreamParse.dupKey(it) !in seen }
        val plays = opens(backup, minutes) ?: return Plays(0, "", null)
        return Plays(ok.size + backup.size, plays.summary, plays)
    }

    private fun opens(ok: List<Stream>, minutes: Double): Stream? {
        val pick = Best.pick(ok, minutes) ?: return null
        val tries = (listOf(pick) + ok.filter { it !== pick }.sortedByDescending { Best.score(it, minutes) ?: 0.0 }).take(3)
        return tries.firstOrNull { t ->
            val bad = StreamCheck.broken(t.url)
            DebugLog.add("  tried " + t.summary + ": " + if (bad) "doesn't open" else "opens")
            !bad
        }
    }

    /** Works out [e]'s status (blocking) and remembers it. */
    fun check(addons: List<Addon>, e: NextWatch.Entry, now: Long = System.currentTimeMillis(), tmdbKey: String = "", region: String = "GB"): Status {
        val today = ComingSoon.today(now)
        val full = runCatching { MetaParse.fetch(metaFirst(addons), e.type, e.id) }.getOrNull()
        val s = if (e.type == "series") show(addons, full, today) else film(addons, e, full, today, tmdbKey, region)
        known[e.id] = s to now
        return s
    }

    /**
     * Whether [id] (a film, or the episode you're up to) plays right now: for Continue watching,
     * checked in the background so you know before you press Play. Remembered like [check].
     */
    /**
     * What a title page's own stream search found for [id] (the episode, or the film): kept like a
     * check's result, so Continue watching and the Basket show it without checking again.
     */
    fun found(id: String, streams: Int, best: String, now: Long = System.currentTimeMillis()) {
        DebugLog.add("Title page: $id → " + if (streams > 0) "plays ($streams found): $best" else "no stream right now")
        known[id] = (if (streams > 0) Status(Group.READY, "plays", streams = streams, best = best) else Status(Group.WAITING, "no stream right now")) to now
        forgotten.remove(id)
    }

    fun checkPlay(addons: List<Addon>, type: String, id: String, now: Long = System.currentTimeMillis(), label: String = id): Status {
        val p = playable(addons, type, id, label)
        val s = if (p.n > 0) Status(Group.READY, "plays", streams = p.n, best = p.best) else Status(Group.WAITING, "no stream right now")
        known[id] = s to now
        return s
    }

    /** The languages of [id]'s subtitles from your subtitle add-ons (asked one after another; [] if none). */
    fun subtitleLangs(addons: List<Addon>, type: String, id: String): List<String> =
        addons.filter { it.supports("subtitles", type, id) }.flatMap { a ->
            runCatching {
                val arr = org.json.JSONObject(Http.get(a.base + "/subtitles/" + type + "/" + java.net.URLEncoder.encode(id, "UTF-8") + ".json", timeoutMs = 25_000))
                    .optJSONArray("subtitles")
                (0 until (arr?.length() ?: 0)).mapNotNull { arr?.optJSONObject(it)?.optString("lang")?.takeIf { l -> l.isNotBlank() } }
            }.getOrDefault(emptyList())
        }

    private fun film(addons: List<Addon>, e: NextWatch.Entry, full: Full?, today: Long, tmdbKey: String, region: String): Status {
        val day = ComingSoon.day(full?.releasedDay.orEmpty())
        // A stream Play best would play makes it ready, whatever the dates say (it's out early).
        val p = playable(addons, "movie", e.id, e.name)
        val (n, best) = p
        if (n > 0) return Status(Group.READY, "ready", streams = n, best = best, subLangs = subtitleLangs(addons, "movie", e.id),
            ownSubs = OwnSubs.of(p.stream) != null)
        // Not out to stream yet (only in cinemas, digital later).
        if (tmdbKey.isNotBlank()) runCatching { WhereToWatch.load(tmdbKey, "movie", e.id, "", region) }.getOrNull()?.let { w ->
            if (w.notOutYet(today)) return Status(Group.SOON, w.notOutLabel(today), w.digitalFrom.takeIf { it > 0 } ?: Long.MAX_VALUE - 1)
        }
        if (day > today) return Status(Group.SOON, "out " + ComingSoon.label(day), day)
        // No streams and no date: a film announced for later.
        val year = (full?.year ?: e.year).take(4).toIntOrNull()
        val thisYear = java.util.Calendar.getInstance().get(java.util.Calendar.YEAR)
        if (day == 0L && year != null && year > thisYear) return Status(Group.SOON, "date not set", Long.MAX_VALUE)
        return Status(Group.WAITING, if (day > 0 && today - day < 120 * 86_400_000L) "no streams yet · out " + ComingSoon.label(day) else "no streams yet")
    }

    private fun show(addons: List<Addon>, full: Full?, today: Long): Status {
        // Not started (or it would be in Continue watching): the first episode is the one that matters.
        val first = full?.videos?.filter { it.season >= 1 }?.minWithOrNull(compareBy({ it.season }, { it.episode }))
            ?: return Status(Group.SOON, "date not set", Long.MAX_VALUE)
        val ep = "S%dE%d".format(first.season, first.episode)
        val day = ComingSoon.day(first.released)
        if (day > today) {
            // Started early somewhere? A stream that plays makes it ready.
            val (n, best) = playable(addons, "series", first.id)
            return if (n > 0) Status(Group.READY, "$ep ready", streams = n, best = best) else Status(Group.SOON, "starts " + ComingSoon.label(day), day)
        }
        val (n, best) = playable(addons, "series", first.id)
        return if (n > 0) Status(Group.READY, "$ep ready", streams = n, best = best)
        else Status(Group.WAITING, "$ep: no streams yet")
    }

    /**
     * What Waiting for streams says comes first: you asked to wait (no good copy yet, or for a
     * better one) unless it has since found one. [waiting] gives (better?, ready time) for titles there.
     */
    fun effective(id: String, waiting: (String) -> Pair<Boolean, Long>?): Status? {
        val s = of(id)
        val w = waiting(id) ?: return s
        val (better, ready) = w
        if (ready > 0) return Status(Group.READY, if (better) "better version found" else "ready")
        if (s?.group == Group.SOON) return s
        // It plays now and you'd like better: it stays ready while Waiting looks.
        if (better && s?.group == Group.READY) return Status(Group.READY, "ready · watching for better")
        return Status(Group.WAITING, if (better) "waiting for a better version" else "no streams yet")
    }

    /** [list] grouped by status (unchecked ones last, as "checking…"), your order kept inside each group. */
    fun grouped(list: List<NextWatch.Entry>, status: (String) -> Status? = { of(it) }): List<Pair<Group?, List<NextWatch.Entry>>> {
        val by = list.groupBy { status(it.id)?.group }
        return Group.values().mapNotNull { g ->
            by[g]?.let { items -> g to (if (g == Group.SOON) items.sortedBy { status(it.id)?.key ?: Long.MAX_VALUE } else items) }
        } + listOfNotNull(by[null]?.let { null to it })
    }
}
