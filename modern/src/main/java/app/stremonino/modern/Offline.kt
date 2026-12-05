package app.stremonino.modern

import android.app.DownloadManager
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import android.content.Context
import android.net.Uri
import android.os.Environment
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.stremiolite.Best
import app.stremiolite.Downloads
import app.stremiolite.Full
import app.stremiolite.Http
import app.stremiolite.LocalFiles
import app.stremiolite.Stream
import app.stremiolite.Video
import java.io.File

/**
 * Downloads (phone): films and episodes saved for watching without internet, as Classic does it.
 * Android's own download service does the work (in the background, with a notification), into
 * this app's folder; playing hands the player that one file (and its subtitles) to read. A finished
 * one can also be copied out to wherever you choose (Save to phone).
 */
object Offline {
    private lateinit var c: Context
    var version by mutableIntStateOf(0)
        private set
    var note by mutableStateOf("")

    fun init(ctx: Context) {
        c = ctx.applicationContext
        capState = prefs.getInt("cap", 3); mobileState = prefs.getBoolean("mobile", false); deleteState = prefs.getBoolean("deleteWatched", false)
    }
    private val ready get() = ::c.isInitialized
    private val prefs get() = c.getSharedPreferences(Profiles.name("downloads"), Context.MODE_PRIVATE)

    // Kept as screen state too, so a settings line changes the moment it's tapped.
    private var capState by mutableIntStateOf(3)
    private var mobileState by mutableStateOf(false)
    private var deleteState by mutableStateOf(false)

    /** "Download quality": the highest a download picks (the smallest good file at that height). */
    var cap: Int
        get() = capState
        set(v) { capState = v; prefs.edit().putInt("cap", v).apply(); version++ }
    var mobileData: Boolean
        get() = mobileState
        set(v) { mobileState = v; prefs.edit().putBoolean("mobile", v).apply(); version++ }
    var deleteWatched: Boolean
        get() = deleteState
        set(v) { deleteState = v; prefs.edit().putBoolean("deleteWatched", v).apply(); version++ }

    /** A short message at the top of the Downloads pages; it clears itself after a few seconds. */
    fun say(text: String) {
        note = text
        app.stremiolite.Platform.async.later(6_000) { if (note == text) note = "" }
    }

    private fun store() = File(c.filesDir, Profiles.name("downloads") + ".json")
    fun dir(): File = File(c.getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: c.filesDir, "Stremonino").also { it.mkdirs() }

    @Synchronized fun all(): MutableList<Downloads.Item> = if (!ready) mutableListOf() else Downloads.parse(runCatching { store().readText() }.getOrNull())
    @Synchronized private fun save(list: List<Downloads.Item>) { runCatching { store().writeText(Downloads.write(list)) }; version++ }
    @Synchronized private fun update(key: String, change: (Downloads.Item) -> Unit) { val list = all(); list.firstOrNull { it.key == key }?.let(change); save(list) }

    fun item(key: String) = all().firstOrNull { it.key == key }
    fun has(key: String) = item(key)?.let { it.status != Downloads.FAILED } == true
    private fun dm() = c.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager

    fun minutes(w: Watch) = Best.minutes(w.runtime) ?: if (w.type == "movie") 110.0 else 45.0

    // ── starting ──

    /** Downloads [s] for [w]; what to say. */
    fun start(w: Watch, s: Stream): String {
        item(w.videoId)?.let { if (it.status != Downloads.FAILED) return "Already in Downloads"; remove(w.videoId) }
        val name = Downloads.fileName(w.title, w.videoId, Downloads.ext(s))
        val file = File(dir(), name)
        val req = DownloadManager.Request(Uri.parse(s.url))
            .setTitle(w.title)
            .setDescription("Stremonino")
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setDestinationInExternalFilesDir(c, Environment.DIRECTORY_MOVIES, "Stremonino/$name")
            .setAllowedNetworkTypes(if (mobileData) DownloadManager.Request.NETWORK_WIFI or DownloadManager.Request.NETWORK_MOBILE else DownloadManager.Request.NETWORK_WIFI)
            .setAllowedOverRoaming(false)
        req.setAllowedOverMetered(mobileData)
        req.addRequestHeader("User-Agent", Http.userAgent)
        val id = runCatching { dm().enqueue(req) }.getOrElse { return "Couldn't start the download: ${it.message}" }
        val it = Downloads.Item(w.videoId, w.title, w.json(), file.absolutePath, s.url, s.quality + (if (s.size.isNotEmpty()) " · " + s.size else ""), Downloads.RUNNING, sysId = id)
        synchronized(this) { val list = all(); list.removeAll { x -> x.key == it.key }; list += it; save(list) }
        app.stremiolite.DebugLog.add("Download started: ${w.title} · ${s.summary}")
        // Subtitles in your language, saved next to it.
        val lang = Playback.usualLanguage()
        val addons = HomeModel.addonsNow()
        ModernPlatform.async({
            val sub = Downloads.subtitle(addons, w.type, w.videoId, lang) ?: return@async null
            Downloads.fetchTo(sub.url, File(file.parentFile, file.nameWithoutExtension + ".srt"))
            sub.lang
        }) { r -> r.getOrNull()?.let { l -> update(it.key) { d -> d.sub = l } } }
        return "Downloading: ${w.title}" + if (!mobileData) " (on Wi-Fi)" else ""
    }

    /** The best-fitting stream for each, one after another; [done] gets what to say. */
    fun startMany(list: List<Watch>, done: (String) -> Unit) {
        if (list.isEmpty()) return
        note = "Finding streams for ${list.size} episode" + (if (list.size == 1) "" else "s") + "…"
        val addons = HomeModel.addonsNow()
        var missed = 0
        fun next(i: Int) {
            if (i >= list.size) {
                note = ""
                done(if (missed == 0) "All ${list.size} downloading" else "${list.size - missed} downloading, $missed had no stream to download")
                return
            }
            val w = list[i]
            if (has(w.videoId)) { next(i + 1); return }
            ModernPlatform.async({ Downloads.pick(addons, w.type, w.videoId, minutes(w), cap) }) { r ->
                val s = r.getOrNull()
                if (s == null) missed++ else start(w, s)
                next(i + 1)
            }
        }
        next(0)
    }

    // ── keeping track ──

    /** Asks the download service how each one is doing. */
    fun refresh() {
        if (!ready) return
        val list = all()
        var changed = false
        for (it in list.filter { it.status == Downloads.RUNNING || it.status == Downloads.QUEUED }) {
            val cur = runCatching { dm().query(DownloadManager.Query().setFilterById(it.sysId)) }.getOrNull()
            if (cur == null || !cur.moveToFirst()) { cur?.close(); it.status = Downloads.FAILED; it.why = "stopped"; changed = true; continue }
            fun col(n: String) = cur.getColumnIndex(n)
            val st = cur.getInt(col(DownloadManager.COLUMN_STATUS))
            it.got = cur.getLong(col(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
            it.total = cur.getLong(col(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)).coerceAtLeast(0)
            val reason = cur.getInt(col(DownloadManager.COLUMN_REASON))
            cur.close()
            when (st) {
                DownloadManager.STATUS_SUCCESSFUL -> {
                    if (File(it.file).length() in 1 until Downloads.MIN_BYTES) {
                        // An error clip ("file unavailable"), not the film: don't keep it.
                        File(it.file).delete(); it.status = Downloads.FAILED; it.why = "no playable video in that copy"
                    } else { it.status = Downloads.DONE; it.why = "" }
                }
                DownloadManager.STATUS_FAILED -> { it.status = Downloads.FAILED; it.why = if (reason in 400..599) "the link stopped working" else "failed" }
                DownloadManager.STATUS_PAUSED -> { it.status = Downloads.RUNNING; it.why = when (reason) {
                    DownloadManager.PAUSED_QUEUED_FOR_WIFI -> "waiting for Wi-Fi"
                    DownloadManager.PAUSED_WAITING_FOR_NETWORK -> "waiting for a connection"
                    else -> "paused" } }
                DownloadManager.STATUS_PENDING -> { it.status = Downloads.RUNNING; it.why = "waiting" }
                else -> { it.status = Downloads.RUNNING; it.why = "" }
            }
            changed = true
        }
        if (changed) save(list)
    }

    fun remove(key: String) {
        val item = item(key) ?: return
        if (item.sysId >= 0) runCatching { dm().remove(item.sysId) }
        File(item.file).delete()
        File(File(item.file).parentFile, File(item.file).nameWithoutExtension + ".srt").delete()
        synchronized(this) { val list = all(); list.removeAll { it.key == key }; save(list) }
    }

    /** Watched to the end: delete the download if you've asked for that. */
    fun watched(key: String) {
        if (ready && deleteWatched && item(key)?.done == true) { remove(key); app.stremiolite.DebugLog.add("Download deleted once watched: $key") }
    }

    // ── playing ──

    private fun uri(f: File): Uri = androidx.core.content.FileProvider.getUriForFile(c, c.packageName + ".files", f)

    /** Plays [d] straight from the phone (the player is given permission to read just that file and its subtitles). */
    fun play(d: Downloads.Item) {
        val f = File(d.file)
        if (!f.isFile) { say("The file has gone: download it again"); return }
        val video = runCatching { uri(f) }.getOrElse { say("Couldn't open the file: ${it.message}"); return }
        val srt = File(f.parentFile, f.nameWithoutExtension + ".srt")
        val w = Watch.from(d.watch)
        val info = Library.info(w.id)?.takeIf { it.videoId == w.videoId }
        val startAt = info?.offset?.takeIf { it > 0 && (info.duration <= 0 || it < info.duration - 60_000) } ?: 0L
        app.stremiolite.DebugLog.add("Playing download: ${w.title} (" + LocalFiles.size(f.length()) + (if (srt.isFile) ", with subtitles" else "") + ")")
        if (!srt.isFile) { Playback.playFile(w, video.toString(), null, null, "", startAt); return }
        // VLC reads a subtitle file by its path, so it gets a copy it can reach (as for streams).
        ModernPlatform.async({ SubtitleSave.save(c, app.stremiolite.SubtitleFile.name(w.videoId, d.sub, "srt"), srt.readBytes()) }) { r ->
            Playback.playFile(w, video.toString(), r.getOrNull(), uri(srt).toString(), d.sub, startAt)
        }
    }

    /** Copies a finished download to [to] (a place you chose); [done] gets what to say. */
    fun copyOut(d: Downloads.Item, to: Uri, done: (String) -> Unit) {
        note = "Saving to your phone… (a big file takes a minute)"
        ModernPlatform.async({
            File(d.file).inputStream().use { i -> c.contentResolver.openOutputStream(to)?.use { o -> i.copyTo(o, 1 shl 16) } ?: error("couldn't write there") }
        }) { r -> note = ""; done(if (r.isSuccess) "Saved a copy to your phone" else "Couldn't save it: " + (r.exceptionOrNull()?.message ?: "")) }
    }

    /** "2 downloading · 3 saved", for the Basket's card. */
    fun summary(list: List<Downloads.Item>): String {
        val busy = list.count { !it.done && it.status != Downloads.FAILED }
        val failed = list.count { it.status == Downloads.FAILED }
        return listOfNotNull(
            busy.takeIf { it > 0 }?.let { "$it downloading" },
            list.count { it.done }.let { "$it saved" },
            failed.takeIf { it > 0 }?.let { "$it didn't finish" },
        ).joinToString(" · ")
    }
}

/** The Downloads pages: the list, one download, choosing a copy, ticking episodes, settings. */
sealed class DownloadPage : Page() {
    object List : DownloadPage()
    class One(val key: String) : DownloadPage() { var sure by mutableStateOf(false) }
    class Choose(val w: Watch) : DownloadPage() {
        var choice by mutableStateOf<Downloads.Choice?>(null)
        var asked = false
        var failed by mutableStateOf(false)
    }
    class Episodes(val f: Full, val watchFor: (Video) -> Watch?) : DownloadPage() {
        val ticked = androidx.compose.runtime.mutableStateListOf<String>()
    }
    object Settings : DownloadPage()
}

@Composable
fun DownloadScreen(p: DownloadPage, tv: Boolean) {
    when (p) {
        DownloadPage.List -> DownloadsList(tv)
        is DownloadPage.One -> DownloadOne(p, tv)
        is DownloadPage.Choose -> DownloadChoose(p, tv)
        is DownloadPage.Episodes -> DownloadEpisodes(p, tv)
        DownloadPage.Settings -> DownloadSettings(tv)
    }
}

@Composable
private fun DlColumn(tv: Boolean, title: String, sub: String = "", body: LazyListScope.() -> Unit) {
    @Suppress("UNUSED_VARIABLE") val v = Offline.version
    LazyColumn(
        Modifier.fillMaxSize().then(if (tv) Modifier else Modifier.statusBarsPadding()),
        contentPadding = PaddingValues(horizontal = if (tv) 40.dp else 20.dp, vertical = if (tv) 36.dp else 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Button("Back") { Pages.back() }
                Heading(title, tv)
                if (sub.isNotEmpty()) Text(sub, fontFamily = Body, fontSize = 13.sp, color = Ink.dim)
                if (Offline.note.isNotEmpty()) Text(Offline.note, fontFamily = Mono, fontSize = 12.sp, color = Ink.amber)
            }
        }
        body()
    }
}

private fun LazyListScope.heading(text: String) = item {
    Text(text, fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = 15.sp, color = Ink.dim, modifier = Modifier.padding(top = 8.dp))
}

/** Keeps asking the download service while a page is showing. */
@Composable
private fun Ticking() {
    LaunchedEffect(Unit) { while (true) { ModernPlatform.async({ Offline.refresh() }) { }; kotlinx.coroutines.delay(2_000) } }
}

@Composable
private fun DownloadsList(tv: Boolean) {
    Ticking()
    val list = Offline.all().sortedByDescending { it.added }
    DlColumn(tv, "Downloads", "Saved on this phone, for watching without internet.") {
        if (list.isEmpty()) item { Text("Nothing yet: open a film or episode and tap Download.", fontFamily = Body, fontSize = 14.sp, color = Ink.dim) }
        val busy = list.filter { !it.done && it.status != Downloads.FAILED }
        val failed = list.filter { it.status == Downloads.FAILED }
        val done = list.filter { it.done }
        if (busy.isNotEmpty()) { heading("Downloading"); busy.forEach { d -> item(key = "b" + d.key) { DownloadLine(d, tv) } } }
        if (failed.isNotEmpty()) { heading("Didn't finish"); failed.forEach { d -> item(key = "f" + d.key) { DownloadLine(d, tv) } } }
        if (done.isNotEmpty()) {
            heading("Saved")
            done.forEach { d -> item(key = "d" + d.key) { DownloadLine(d, tv) } }
            item { Text("Space used: " + LocalFiles.size(done.sumOf { File(it.file).length() }), fontFamily = Mono, fontSize = 12.sp, color = Ink.dim) }
        }
        item { ListLine("Download settings", "quality, Wi-Fi, delete once watched ›", tv) { Pages.open(DownloadPage.Settings) } }
    }
}

@Composable
private fun DownloadLine(d: Downloads.Item, tv: Boolean) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        ListLine(d.title, d.line() + (if (d.quality.isNotEmpty() && !d.done) " · " + d.quality else ""), tv) { Pages.open(DownloadPage.One(d.key)) }
        if (d.status == Downloads.RUNNING && d.total > 0)
            LinearProgressIndicator(progress = { (d.got.toFloat() / d.total).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth(), color = Ink.amber, trackColor = Ink.line)
        if (d.done) Button("Play", Modifier.fillMaxWidth(), primary = true) { Offline.play(d) }
    }
}

@Composable
private fun DownloadOne(p: DownloadPage.One, tv: Boolean) {
    Ticking()
    val ctx = LocalContext.current
    val d = Offline.item(p.key)
    if (d == null) { LaunchedEffect(Unit) { Pages.back() }; return }
    val saver = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.CreateDocument("video/*")) { uri ->
        if (uri != null) Offline.copyOut(d, uri) { Offline.say(it) }
    }
    DlColumn(tv, d.title) {
        if (d.done) item { Button("Play", Modifier.fillMaxWidth(), primary = true) { Offline.play(d) } }
        item { ListLine("Copy", d.quality.ifEmpty { "—" }, tv) {} }
        item { ListLine("Status", d.line(), tv) {} }
        if (d.sub.isNotEmpty()) item { ListLine("Subtitles", app.stremiolite.Languages.name(d.sub), tv) {} }
        if (d.done && !tv) item {
            ListLine("Save to phone", "a copy you can open in other apps ›", tv) {
                runCatching { saver.launch(File(d.file).name) }.onFailure { Offline.say("This phone can't save files here") }
            }
        }
        if (d.status == Downloads.FAILED) item {
            Button("Try again", Modifier.fillMaxWidth()) {
                val w = Watch.from(d.watch)
                Offline.remove(d.key)
                Offline.startMany(listOf(w)) { Offline.say(it) }
                Pages.back()
            }
        }
        item {
            val what = if (d.done) "Delete" else "Cancel"
            Button(if (p.sure) "Yes, $what".lowercase().replaceFirstChar { it.uppercase() } else what, Modifier.fillMaxWidth(), primary = p.sure) {
                if (!p.sure) { p.sure = true; return@Button }
                Offline.remove(d.key); Offline.say(if (d.done) "Deleted ${d.title}" else "Cancelled ${d.title}"); Pages.back()
            }
        }
        if (d.done) item { Text("Saved in this app's own folder, so other apps don't see it. Save to phone puts a copy where you choose.", fontFamily = Body, fontSize = 12.sp, color = Ink.dim) }
    }
    @Suppress("UNUSED_VARIABLE") val unused = ctx
}

@Composable
private fun DownloadChoose(p: DownloadPage.Choose, tv: Boolean) {
    val w = p.w
    LaunchedEffect(Unit) {
        if (p.asked) return@LaunchedEffect
        p.asked = true
        val addons = HomeModel.addonsNow()
        ModernPlatform.async({ Downloads.choose(addons, w.type, w.videoId, Offline.minutes(w), Offline.cap) }) { r ->
            p.choice = r.getOrNull(); p.failed = r.isFailure
        }
    }
    var checking by remember { mutableStateOf("") }
    DlColumn(tv, "Download: ${w.title}", "Download quality: ${Downloads.capLabel(Offline.cap)} (change it in Download settings).") {
        val c = p.choice
        when {
            c == null && !p.failed -> item { Text("Asking your add-ons…", fontFamily = Mono, fontSize = 13.sp, color = Ink.dim) }
            c == null || c.found.isEmpty() -> item { Text("No stream here can be downloaded.", fontFamily = Body, fontSize = 14.sp, color = Ink.text) }
            else -> {
                val best = c.best
                item {
                    if (best != null) Button("Download the best fit: " + best.quality.trim() + (if (best.size.isNotEmpty()) " · " + best.size else ""), Modifier.fillMaxWidth(), primary = true) {
                        Offline.say(Offline.start(w, best)); Pages.back()
                    } else Text("No good copy checked out: choose one below.", fontFamily = Body, fontSize = 14.sp, color = Ink.text)
                }
                if (checking.isNotEmpty()) item { Text(checking, fontFamily = Mono, fontSize = 12.sp, color = Ink.amber) }
                heading("Or choose a copy (best height, smallest first)")
                c.found.forEach { st ->
                    item {
                        ListLine(st.summary, (if (st in c.broken) "✗ no video · " else "") + st.addon, tv) {
                            checking = "Checking that copy…"
                            ModernPlatform.async({ app.stremiolite.StreamCheck.broken(st.url) }) { b ->
                                if (b.getOrDefault(false)) checking = "That copy has no playable video. Pick another."
                                else { checking = ""; Offline.say(Offline.start(w, st)); Pages.back() }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DownloadEpisodes(p: DownloadPage.Episodes, tv: Boolean) {
    @Suppress("UNUSED_VARIABLE") val lv = Library.version
    val today = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.UK).format(java.util.Date())
    val eps = p.f.videos.filter { app.stremiolite.WatchState.aired(it, today) }.sortedWith(compareBy({ if (it.season == 0) Int.MAX_VALUE else it.season }, { it.episode }))
    DlColumn(tv, "Download episodes", p.f.name + " · quality: " + Downloads.capLabel(Offline.cap)) {
        item {
            Button("Download ${p.ticked.size} ticked", Modifier.fillMaxWidth(), primary = p.ticked.isNotEmpty()) {
                if (p.ticked.isEmpty()) { Offline.say("Tick some episodes first"); return@Button }
                val pick = eps.filter { it.id in p.ticked }.mapNotNull { p.watchFor(it) }
                Offline.startMany(pick) { Offline.say(it) }
                Pages.back()
            }
        }
        eps.groupBy { it.season }.forEach { (n, list) ->
            heading(if (n > 0) "Season $n" else "Specials")
            item {
                val all = list.all { it.id in p.ticked }
                Button(if (all) "Untick this season" else "Tick this season") {
                    if (all) p.ticked.removeAll(list.map { it.id }.toSet()) else list.forEach { if (it.id !in p.ticked) p.ticked += it.id }
                }
            }
            list.forEach { v ->
                item(key = v.id) {
                    val saved = Offline.has(v.id)
                    ListLine((if (v.id in p.ticked) "✓ " else "    ") + "S%02dE%02d".format(v.season, v.episode) + "  " + v.title,
                        if (saved) "downloaded" else "", tv) {
                        if (!p.ticked.remove(v.id)) p.ticked += v.id
                    }
                }
            }
        }
    }
}

@Composable
private fun DownloadSettings(tv: Boolean) {
    DlColumn(tv, "Download settings") {
        item { ListLine("Download quality", Downloads.capLabel(Offline.cap) + " ›", tv) { Offline.cap = Downloads.nextCap(Offline.cap) } }
        item { Text("Downloads take the smallest good file at this height or below.", fontFamily = Body, fontSize = 12.sp, color = Ink.dim) }
        item { ListLine("Download over", (if (Offline.mobileData) "Wi-Fi or mobile data" else "Wi-Fi only") + " ›", tv) { Offline.mobileData = !Offline.mobileData } }
        item { ListLine("Delete once watched", (if (Offline.deleteWatched) "On" else "Off") + " ›", tv) { Offline.deleteWatched = !Offline.deleteWatched } }
        item { ListLine("Your downloads", "›", tv) { Pages.open(DownloadPage.List) } }
    }
}

/** On a title page (phone): Download this film or episode, or see it in Downloads; and, for a show, tick episodes. */
@Composable
fun DownloadButtons(w: Watch?, f: Full?) {
    @Suppress("UNUSED_VARIABLE") val v = Offline.version
    if (w == null) return
    val d = Offline.item(w.videoId)
    val busy = d != null && !d.done && d.status != Downloads.FAILED
    LaunchedEffect(busy) { while (busy) { ModernPlatform.async({ Offline.refresh() }) { }; kotlinx.coroutines.delay(2_000) } }
    val label = when {
        d == null || d.status == Downloads.FAILED -> "Download" + if (w.label.isNotEmpty()) " " + w.label else ""
        d.done -> "Downloaded ✓ · play offline"
        else -> "Downloading: " + d.line()
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(label, Modifier.weight(1f), primary = d?.done == true, icon = androidx.compose.material.icons.Icons.Outlined.Download) {
            when {
                d == null || d.status == Downloads.FAILED -> Pages.open(DownloadPage.Choose(w))
                d.done -> Offline.play(d)
                else -> Pages.open(DownloadPage.One(d.key))
            }
        }
        if (f != null && f.type != "movie" && f.videos.isNotEmpty()) Button("Episodes") {
            Pages.open(DownloadPage.Episodes(f) { v -> TitleWatch.of(f, v) })
        }
    }
}

/** A show episode as a Watch, for downloading several (as a title page would make it). */
object TitleWatch {
    fun of(f: Full, v: Video): Watch = Watch(
        id = f.id, type = f.type, name = f.name, videoId = v.id,
        label = app.stremiolite.WatchState.label(v), runtime = f.runtime,
        nextVideoId = app.stremiolite.WatchState.nextAfter(f, v.id, "9999-12-31")?.id,
        videoIds = app.stremiolite.MetaParse.stremioOrder(f),
    )
}


/** The Basket's Downloads card (phone), like the other folders: icon, what's downloading and saved, posters. */
@Composable
fun DownloadsCard(tv: Boolean) {
    @Suppress("UNUSED_VARIABLE") val v = Offline.version
    val list = Offline.all()
    val busy = list.any { !it.done && it.status != Downloads.FAILED }
    // While something is downloading, the card keeps up (and says when it's finished).
    LaunchedEffect(busy) {
        ModernPlatform.async({ Offline.refresh() }) { }
        while (busy) { kotlinx.coroutines.delay(3_000); ModernPlatform.async({ Offline.refresh() }) { } }
    }
    if (list.isEmpty()) return
    var focused by remember { mutableStateOf(false) }
    val shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp)
    Column(
        Modifier.fillMaxWidth().then(Modifier.clip(shape)).background(Ink.raised, shape)
            .border(if (focused) 3.dp else 1.dp, if (focused) Ink.text else Ink.line, shape)
            .onFocusChanged { focused = it.isFocused }
            .clickable { Pages.open(DownloadPage.List) }.padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Glyph(androidx.compose.material.icons.Icons.Outlined.Download, Ink.text, 22.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("Downloads", fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = if (tv) 20.sp else 17.sp, color = Ink.text)
                Text(Offline.summary(list), fontFamily = Mono, fontSize = 13.sp, color = Ink.dim)
            }
            Text("►", fontFamily = Mono, fontSize = 13.sp, color = Ink.dim)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            list.sortedByDescending { it.added }.map { Watch.from(it.watch).id }.distinct().take(if (tv) 8 else 5)
                .forEach { id -> SmallPoster(id, if (tv) 56.dp else 48.dp) }
        }
    }
}
