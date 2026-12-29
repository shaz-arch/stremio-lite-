package app.stremiolite

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * What's been watched and how far, Continue watching, the Library and a Watched log, kept in one
 * small JSON file on the device. The account's own records, and syncing them, are shared with the
 * Linux app ([AccountLibrary]); this keeps the views built from them (and this device's own
 * resume points per episode) in the same file.
 *
 * The account is the source of truth: each pull replaces Continue watching and the Library with
 * what the account says, except titles changed here that haven't reached the account yet.
 */
object History {
    private const val MAX_VIDEOS = 3000
    private const val MAX_LOG = 300

    /** What is about to be played, so the result from the player can be filed against it. */
    class Watch(
        val id: String,
        val type: String,
        val name: String,
        val year: String,
        val videoId: String,
        val label: String,
        val runtime: String,
        val nextVideoId: String?,
        val nextLabel: String?,
        /** A show's episode ids in Stremio's order, for the account's watched marks. */
        val videoIds: List<String> = emptyList(),
    ) {
        fun toJson(): JSONObject = JSONObject()
            .put("id", id).put("type", type).put("name", name).put("year", year)
            .put("videoId", videoId).put("label", label).put("runtime", runtime)
            .put("nextVideoId", nextVideoId ?: "").put("nextLabel", nextLabel ?: "")
            .put("videoIds", JSONArray(videoIds))

        companion object {
            fun from(o: JSONObject) = Watch(
                o.optString("id"), o.optString("type"), o.optString("name"), o.optString("year"),
                o.optString("videoId"), o.optString("label"), o.optString("runtime"),
                o.optString("nextVideoId").ifEmpty { null }, o.optString("nextLabel").ifEmpty { null },
                o.optJSONArray("videoIds")?.let { a -> (0 until a.length()).map { a.optString(it) } } ?: emptyList(),
            )
        }
    }

    class Item(
        val id: String,
        val type: String,
        val name: String,
        val year: String,
        val videoId: String,
        val label: String,
        val position: Long,
        val duration: Long,
        /** True when [videoId] is the next episode, not one already started. */
        val upNext: Boolean,
        val updated: Long,
    )

    class Saved(val id: String, val type: String, val name: String, val year: String)

    class Progress(val position: Long, val duration: Long, val done: Boolean)

    class Finished(val id: String, val type: String, val name: String, val year: String, val label: String, val time: Long)

    private var loaded = false
    private lateinit var file: File
    private val videos = LinkedHashMap<String, Progress>()
    private val items = mutableListOf<Item>()
    private val library = mutableListOf<Saved>()
    private val log = mutableListOf<Finished>()
    private val account = AccountLibrary

    private fun ensure(c: Context) {
        if (loaded) return
        loaded = true
        file = File(c.applicationContext.filesDir, Profiles.fileName(c, "history"))
        account.onChanged = { save() }
        val json = runCatching { JSONObject(file.readText()) }.getOrNull()
        if (json == null) { account.load(emptyMap(), emptyList()); return }
        json.optJSONObject("videos")?.let { v ->
            v.keys().forEach { k ->
                v.optJSONObject(k)?.let { p -> videos[k] = Progress(p.optLong("pos"), p.optLong("dur"), p.optBoolean("done")) }
            }
        }
        json.optJSONArray("items")?.forEachObj { o ->
            items += Item(
                o.optString("id"), o.optString("type"), o.optString("name"), o.optString("year"),
                o.optString("videoId"), o.optString("label"), o.optLong("pos"), o.optLong("dur"),
                o.optBoolean("upNext"), o.optLong("updated"),
            )
        }
        json.optJSONArray("library")?.forEachObj { o ->
            library += Saved(o.optString("id"), o.optString("type"), o.optString("name"), o.optString("year"))
        }
        json.optJSONArray("log")?.forEachObj { o ->
            log += Finished(o.optString("id"), o.optString("type"), o.optString("name"), o.optString("year"), o.optString("label"), o.optLong("time"))
        }
        val remote = LinkedHashMap<String, String>()
        json.optJSONObject("remote")?.let { r -> r.keys().forEach { k -> r.optJSONObject(k)?.let { remote[k] = it.toString() } } }
        val unsent = mutableListOf<String>()
        json.optJSONArray("unsent")?.let { a -> for (i in 0 until a.length()) unsent += a.optString(i) }
        account.load(remote, unsent)
    }

    private inline fun JSONArray.forEachObj(f: (JSONObject) -> Unit) {
        for (i in 0 until length()) optJSONObject(i)?.let(f)
    }

    // Saving: grouped (one write a moment after the last change) and done off the screen's thread.
    private val saveTask = Runnable { writeNow() }
    private val writeLock = Any()
    @Volatile private var writeSeq = 0

    /** The status shape for each title in lists ([Marks]), by title id. Rebuilt only after a change. */
    private var marks: Map<String, String>? = null

    fun marks(c: Context): Map<String, String> {
        ensure(c)
        marks?.let { return it }
        val watched = HashSet<String>()
        log.forEach { if (it.type == "movie") watched += it.id }
        account.all().forEach { (id, raw) ->
            if (id in watched) return@forEach
            val o = runCatching { JSONObject(raw) }.getOrNull() ?: return@forEach
            val st = o.optJSONObject("state") ?: return@forEach
            if (o.optString("type") == "movie" && (st.optInt("timesWatched") > 0 || st.optInt("flaggedWatched") > 0)) watched += id
        }
        val continuing = items.mapTo(HashSet()) { it.id }
        val saved = library.mapTo(HashSet()) { it.id }
        val waits = runCatching { Waiting.list(c) }.getOrDefault(emptyList()).associateBy { it.id }
        val next = NextWatch.parse(account.raw(NextWatch.ID)).mapTo(HashSet()) { it.id }
        val followed = runCatching { NewEpisodes.followedNow(c).map { it.first } }.getOrDefault(emptyList()).toHashSet()
        val notOut = runCatching { Follow.films(c).map { it.id } }.getOrDefault(emptyList()).toHashSet()
        val basket = Basket.parse(account.raw(Basket.ID)).mapTo(HashSet()) { it.id }
        val m = HashMap<String, String>()
        for (id in watched + continuing + saved + waits.keys + next + followed + notOut + basket) {
            val w = waits[id]
            Marks.pick(
                watched = id in watched, continuing = id in continuing,
                ready = w != null && w.ready > 0, better = w != null && w.better, waiting = w != null || id in notOut,
                library = id in saved, next = id in next, following = id in followed, basket = id in basket,
            )?.let { m[id] = it }
        }
        marks = m
        return m
    }

    /** When [id] was last played or finished here or on the account (0 = never). */
    fun lastPlayed(c: Context, id: String): Long {
        ensure(c)
        val here = maxOf(items.firstOrNull { it.id == id }?.updated ?: 0L, log.firstOrNull { it.id == id }?.time ?: 0L)
        val acc = account.raw(id)?.let { runCatching { LibraryItems.read(JSONObject(it)) }.getOrNull() }?.let { maxOf(it.lastWatched, it.updated) } ?: 0L
        return maxOf(here, acc)
    }

    /** A film marked as watched. */
    fun isWatched(c: Context, id: String) = marks(c)[id] == Marks.WATCHED

    private fun save() {
        marks = null
        Pass.changed()
        Net.cancel(saveTask)
        Net.later(1_500, saveTask)
    }

    /** Writes any waiting change now (the app is going into the background). */
    fun flush() {
        if (!loaded) return
        Net.cancel(saveTask)
        writeNow()
    }

    private fun writeNow() {
        if (!loaded) return
        val seq = ++writeSeq
        val vSnap = videos.entries.toList().takeLast(MAX_VIDEOS).map { it.key to it.value }
        val iSnap = items.toList()
        val lSnap = library.toList()
        val gSnap = log.sortedByDescending { it.time }.take(MAX_LOG)
        val rSnap = account.all()
        val uSnap = account.unsentIds()
        val target = file
        Net.async({
            val v = JSONObject()
            vSnap.forEach { (k, p) -> v.put(k, JSONObject().put("pos", p.position).put("dur", p.duration).put("done", p.done)) }
            val arr = JSONArray()
            iSnap.forEach { e ->
                arr.put(
                    JSONObject().put("id", e.id).put("type", e.type).put("name", e.name).put("year", e.year)
                        .put("videoId", e.videoId).put("label", e.label).put("pos", e.position).put("dur", e.duration)
                        .put("upNext", e.upNext).put("updated", e.updated)
                )
            }
            val lib = JSONArray()
            lSnap.forEach { x -> lib.put(JSONObject().put("id", x.id).put("type", x.type).put("name", x.name).put("year", x.year)) }
            val lg = JSONArray()
            gSnap.forEach { f -> lg.put(JSONObject().put("id", f.id).put("type", f.type).put("name", f.name).put("year", f.year).put("label", f.label).put("time", f.time)) }
            val head = JSONObject().put("videos", v).put("items", arr).put("library", lib).put("log", lg)
                .put("unsent", JSONArray(uSnap)).toString()
            // The account's items are already JSON text: splice them in rather than re-parsing.
            val text = StringBuilder(head.length + rSnap.sumOf { it.second.length + it.first.length + 4 } + 16)
                .append(head, 0, head.length - 1)
                .append(",\"remote\":{")
            rSnap.forEachIndexed { n, (k, raw) ->
                if (n > 0) text.append(',')
                text.append(JSONObject.quote(k)).append(':').append(raw)
            }
            text.append("}}")
            synchronized(writeLock) {
                if (seq == writeSeq) target.writeText(text.toString())
            }
        }) { }
    }

    /** Forgets what's in memory, so the next use loads the (newly chosen) profile's file. */
    fun reset() {
        marks = null
        Pass.changed()
        Net.cancel(saveTask)
        loaded = false
        videos.clear(); items.clear(); library.clear(); log.clear()
        waiting.clear()
        account.forget()
    }

    /** Wipes everything (signing out). */
    fun clear(c: Context) {
        ensure(c)
        videos.clear(); items.clear(); library.clear(); log.clear()
        account.clear()
        save()
    }

    // ---- reading ---------------------------------------------------------------------------

    fun progress(c: Context, videoId: String): Progress? {
        ensure(c)
        return videos[videoId]
    }

    /** Where to start this film or episode, or 0 to start from the beginning. */
    fun resumeAt(c: Context, videoId: String): Long {
        val p = progress(c, videoId) ?: return 0
        return if (!p.done && p.position > WatchState.RESUME_FROM_MS) p.position else 0
    }

    fun item(c: Context, id: String): Item? {
        ensure(c)
        return items.firstOrNull { it.id == id }
    }

    fun continueWatching(c: Context): List<Item> {
        ensure(c)
        return items.sortedByDescending { it.updated }
    }

    fun inLibrary(c: Context, id: String): Boolean {
        ensure(c)
        return library.any { it.id == id }
    }

    fun library(c: Context): List<Saved> {
        ensure(c)
        return library.toList()
    }

    /** Finished films and episodes, newest first. */
    fun watched(c: Context): List<Finished> {
        ensure(c)
        return log.sortedByDescending { it.time }
    }

    /** Marks episodes the account says are watched, once a show's episode list is known. */
    fun applyAccountWatched(c: Context, id: String, orderedIds: List<String>) {
        ensure(c)
        val field = account.get(id)?.optJSONObject("state")?.optString("watched")
        val done = Sync.decodeWatched(field, orderedIds)
        var changed = false
        done.forEach { vid ->
            if (videos[vid]?.done != true) {
                videos[vid] = Progress(0, videos[vid]?.duration ?: 0, true)
                changed = true
            }
        }
        if (changed) save()
    }

    // ---- writing ---------------------------------------------------------------------------

    /** Counts as finished near the end: the last 8%, or the last 2 minutes (Stremio uses 90%). */
    fun isFinished(pos: Long, dur: Long) = finished(pos, dur)

    private fun finished(pos: Long, dur: Long) = LibraryItems.finished(pos, dur)

    /**
     * Files what the player reported ([position]/[duration] in ms, null if the player didn't say;
     * [completed] when it reached the end), then sends it to the account.
     */
    fun record(c: Context, w: Watch, position: Long?, duration: Long?, completed: Boolean, now: Long = System.currentTimeMillis()) {
        ensure(c)
        val pos = position ?: 0L
        val dur = duration ?: 0L
        val done = completed || finished(pos, dur)
        if (position != null || completed) {
            val wasDone = videos[w.videoId]?.done == true
            videos.remove(w.videoId)
            videos[w.videoId] = Progress(if (done) 0 else pos, dur, done || wasDone)
        }
        items.removeAll { it.id == w.id }
        when {
            !done -> items += Item(w.id, w.type, w.name, w.year, w.videoId, w.label, pos, dur, false, now)
            w.nextVideoId != null -> items += Item(w.id, w.type, w.name, w.year, w.nextVideoId, w.nextLabel ?: "", 0, 0, true, now)
        }
        if (done) {
            Offline.watched(c, w.videoId)
            log.removeAll { it.id == w.id && (it.label == w.label || it.label == "watched on another device") }
            log.add(0, Finished(w.id, w.type, w.name, w.year, w.label, now))
        }

        save()
        // The account's copy, updated the way Stremio's player does it (shared with the Linux app).
        account.recordPlay(
            Account.authKey(c), id = w.id, type = w.type, name = w.name, videoId = w.videoId,
            pos = pos, dur = dur, done = done, positionKnown = position != null,
            videoIds = w.videoIds, alsoDone = videos.filterValues { it.done }.keys, nextVideoId = w.nextVideoId, now = now,
        )
    }

    /**
     * Takes a film or an episode off the watched list, here and on the account.
     * [label]: the episode label ("S01E02") for episodes, empty for films.
     */
    fun unwatch(c: Context, id: String, type: String, videoId: String, label: String, videoIds: List<String>) {
        ensure(c)
        log.removeAll { it.id == id && (label.isEmpty() || it.label.startsWith(label)) }
        videos[videoId]?.let { videos[videoId] = Progress(0, it.duration, false) }
        save()
        account.unwatch(Account.authKey(c), id, type, videoId, videoIds)
    }

    fun removeItem(c: Context, id: String) {
        ensure(c)
        items.removeAll { it.id == id }
        save()
        account.removeFromContinue(Account.authKey(c), listOf(id))
    }

    /** Empties Continue watching (the account's resume points); watched marks stay. One sync for all. */
    fun clearContinue(c: Context) {
        ensure(c)
        val ids = items.map { it.id }
        items.clear()
        save()
        account.removeFromContinue(Account.authKey(c), ids)
    }

    /** Empties the Library (titles stay in your history and watched marks). One sync for all. */
    fun clearLibrary(c: Context) {
        ensure(c)
        val titles = library.map { AccountLibrary.Title(it.id, it.type, it.name) }
        library.clear()
        save()
        account.setInLibrary(Account.authKey(c), titles, inLibrary = false)
    }

    /** Every title record on the account, read (for following: which shows you've started). */
    fun infosById(c: Context): Map<String, LibraryItems.Info> = Pass.memo("infosById") { infos(c).associateBy { it.id } }

    fun infos(c: Context): List<LibraryItems.Info> = Pass.memo("infos") {
        ensure(c)
        account.infos().filter { it.type != "other" }
    }

    /** The poster saved on the account for a title ("" if none). */
    fun poster(id: String): String = account.poster(id)

    /** The account's copy of one record (e.g. the waiting list), as JSON text. */
    fun rawRemote(c: Context, id: String): String? {
        ensure(c)
        return account.raw(id)
    }

    /** Stores and sends one record exactly as given. */
    fun putRemote(c: Context, item: JSONObject) {
        Pass.changed()
        ensure(c)
        account.put(Account.authKey(c), item)
    }

    fun toggleLibrary(c: Context, s: Saved): Boolean {
        ensure(c)
        val had = library.removeAll { it.id == s.id }
        if (!had) library.add(0, s)
        save()
        account.setInLibrary(Account.authKey(c), listOf(AccountLibrary.Title(s.id, s.type, s.name)), inLibrary = !had)
        return !had
    }

    // ---- syncing with the account ----------------------------------------------------------

    /** What a pull found, worked out off the screen's thread. */
    private class Merge(
        val items: List<Item>,
        val library: List<Saved>,
        val progress: Map<String, Progress>,
        val log: List<Finished>,
        /** Left out of it: changed here and still to be sent when the pull began. */
        val skipped: Set<String>,
    )

    /** Screens that asked while a pull was already running: told when that one lands. */
    private val waiting = mutableListOf<() -> Unit>()

    /** Runs after every successful pull (e.g. to pick up settings changed on another device). */
    var onPulled: (() -> Unit)? = null

    /** For screens showing resume points: fetches from the account unless that happened in the last 15 seconds. */
    fun pullFresh(c: Context, changed: () -> Unit) =
        pull(c, force = System.currentTimeMillis() - account.lastPull > 15_000, changed = changed)

    /**
     * Brings in changes from the account ([AccountLibrary.pull]: normally only the records that
     * changed). [changed] runs only if Continue watching, the Library or the Watched list actually
     * changed, so screens aren't redrawn for nothing. Asked while one is already running (a title opened
     * from Home before Home's has finished), it's told by that one.
     */
    fun pull(c: Context, force: Boolean = false, full: Boolean = false, changed: (() -> Unit)? = null) {
        ensure(c)
        if (account.pulling) { changed?.let { waiting += it }; return }
        val doneIds = videos.filterValues { it.done }.keys.toHashSet()
        val logIds = log.map { it.id }.toHashSet()
        account.pull(Account.authKey(c), force, full,
            prepare = { p -> compute(p.records, p.skipped, doneIds, logIds) },
            done = { r ->
                val asked = waiting.toList()
                waiting.clear()
                r.onSuccess { m ->
                    if (m != null && apply(m)) {
                        save()
                        changed?.invoke()
                        asked.forEach { it() }
                    }
                    onPulled?.invoke()
                }
            })
    }

    private fun compute(arr: JSONArray, skip: Set<String>, doneIds: Set<String>, logIds: Set<String>): Merge {
        val newItems = mutableListOf<Item>()
        val newLib = mutableListOf<Saved>()
        val progress = HashMap<String, Progress>()
        val newLog = mutableListOf<Finished>()
        arr.forEachObj { o ->
            val id = o.optString("_id")
            val type = o.optString("type")
            if (id.isEmpty() || id in skip) return@forEachObj
            // Hidden records (waiting list, shared settings) are kept, but aren't titles.
            if (type == "other") return@forEachObj
            val name = o.optString("name")
            val removed = o.optBoolean("removed")
            val temp = o.optBoolean("temp")
            val st = o.optJSONObject("state") ?: JSONObject()
            val offset = st.optLong("timeOffset")
            val dur = st.optLong("duration")
            val videoId = st.optString("video_id").takeUnless { it.isBlank() || it == "null" } ?: id
            val updated = Sync.parseTime(st.optString("lastWatched")).takeIf { it > 0 } ?: Sync.parseTime(o.optString("_mtime"))

            if (!removed) newLib += Saved(id, type, name, "")
            if ((!removed || temp) && offset > 0) {
                val upNext = offset == 1L
                newItems += Item(id, type, name, "", videoId, if (videoId != id) episodeLabel(videoId) else "", if (upNext) 0 else offset, dur, upNext, updated)
                if (!upNext && videoId !in doneIds) progress[videoId] = Progress(offset, dur, false)
            }
            // Films watched to the end elsewhere count as watched here too.
            if (type == "movie" && (st.optInt("flaggedWatched") == 1 || st.optInt("timesWatched") > 0) && offset == 0L && id !in doneIds) {
                progress[id] = Progress(0, dur, true)
            }
            if (id !in logIds && (st.optInt("timesWatched") > 0 || st.optInt("flaggedWatched") == 1)) {
                newLog += Finished(id, type, name, "", if (type == "movie") "" else "watched on another device", updated)
            }
        }
        return Merge(newItems, newLib, progress, newLog, skip)
    }

    /** Applies a pull; true if anything you'd see changed. */
    private fun apply(m: Merge): Boolean {
        fun sig() = items.map { "${it.id}|${it.videoId}|${it.position / 60_000}|${it.upNext}" }.sorted().joinToString() +
            "#" + library.map { it.id }.sorted().joinToString() + "#" + log.size
        val before = sig()
        // Changed here: ours is kept, even if it has reached the account since the pull began.
        fun ours(id: String) = id in m.skipped || account.isNewer(id)
        val keepItems = items.filter { ours(it.id) }
        val keepLib = library.filter { ours(it.id) }
        var progressChanged = false
        m.progress.forEach { (vid, p) ->
            val old = videos[vid]
            if (old?.done != true && (old == null || old.position / 60_000 != p.position / 60_000 || old.done != p.done)) {
                videos[vid] = p
                progressChanged = true
            }
        }
        val logIds = log.map { it.id }.toHashSet()
        m.log.forEach { if (it.id !in logIds) log += it }
        items.clear()
        items += keepItems + m.items.filter { !ours(it.id) }
        library.clear()
        library += keepLib + m.library.filter { !ours(it.id) }
        marks = null
        Pass.changed()
        return sig() != before || progressChanged
    }

    /** "tt123:2:3" → "S02E03". */
    private fun episodeLabel(videoId: String): String {
        val parts = videoId.split(':')
        val s = parts.getOrNull(parts.size - 2)?.toIntOrNull()
        val e = parts.lastOrNull()?.toIntOrNull()
        return if (s != null && e != null && parts.size >= 3) "S${s.toString().padStart(2, '0')}E${e.toString().padStart(2, '0')}" else ""
    }

    fun clock(ms: Long): String {
        val s = ms / 1000
        val h = s / 3600
        val m = (s % 3600) / 60
        val sec = s % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
    }

    // ---- the pending playback survives the app being closed while the player runs ----------

    private const val PREFS = "playback"

    fun setPending(c: Context, w: Watch?) {
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("pending", w?.toJson()?.toString())
            .putLong("launched", System.currentTimeMillis()).apply()
    }

    /** What's playing now, left where it is. */
    fun pending(c: Context): Watch? = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("pending", null)
        ?.let { s -> runCatching { Watch.from(JSONObject(s)) }.getOrNull() }

    /** Leaving the app with a film in its own player: the place on the account now, as it may never come back to say so. */
    fun left(c: Context, p: PlayPlace.Place) {
        val w = pending(c)?.takeIf { it.videoId == p.video } ?: return
        if (p.at < 5_000 || PlayPlace.finished(p)) return   // watched: filed as such when the app is next opened
        record(c, w, p.at, p.length.takeIf { it > 0 }, false, p.time)
        flush()
        PlayPlace.note(p.video, p.at, p.length, filed = true, now = true)
    }

    /**
     * A play whose player never said how it went, filed from the place kept as it played. Gives where it
     * stopped (null: nothing played, or it's filed already) and whether that was the end.
     */
    fun recover(c: Context, w: Watch): Pair<Long, Boolean>? {
        val p = PlayPlace.peek(w.videoId)
        PlayPlace.clear()
        if (p == null || !p.shown) return null
        ensure(c)
        val done = PlayPlace.finished(p)
        if (PlayPlace.wants(p, account.info(w.id))) record(c, w, p.at, p.length.takeIf { it > 0 }, done, p.time)
        else if (!p.filed) return null
        return p.at to done
    }

    /** What was playing (if it should be filed) and when the player was started. */
    fun takePending(c: Context): Pair<Watch?, Long> {
        val p = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val s = p.getString("pending", null)
        val launched = p.getLong("launched", 0)
        p.edit().remove("pending").remove("launched").apply()
        return (s?.let { runCatching { Watch.from(JSONObject(it)) }.getOrNull() }) to launched
    }
}
