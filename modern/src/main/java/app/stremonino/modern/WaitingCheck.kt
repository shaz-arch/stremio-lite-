package app.stremonino.modern

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import app.stremiolite.WaitingList
import app.stremiolite.Alerts
import app.stremiolite.AccountLibrary

/**
 * Waiting, checked in the background on a phone (as Classic): every 6 hours while there's a
 * connection, kept after a restart. A film that now has a stream (or a better one) moves to Ready
 * on your account, and the phone shows a notification that opens Ready.
 */
object WaitingCheck {
    private const val JOB_ID = 7301
    private const val CHANNEL = "waiting"
    private const val EVERY_MS = 3 * 3_600_000L
    const val OPEN_READY = "openReady"
    const val OPEN_ALERTS = "openAlerts"

    fun isPhone(c: Context) = c.packageManager.hasSystemFeature("android.hardware.touchscreen")

    /** On adding to Waiting: asks once to show notifications (Android 13+), and makes sure the check is set up. */
    fun ask(a: Activity) {
        if (Build.VERSION.SDK_INT >= 33 && isPhone(a) &&
            a.checkSelfPermission("android.permission.POST_NOTIFICATIONS") != PackageManager.PERMISSION_GRANTED
        ) a.requestPermissions(arrayOf("android.permission.POST_NOTIFICATIONS"), 7)
        schedule(a)
    }

    fun schedule(c: Context) {
        if (!isPhone(c)) return
        val js = c.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler ?: return
        if (js.allPendingJobs.any { it.id == JOB_ID }) return
        runCatching {
            js.schedule(
                JobInfo.Builder(JOB_ID, ComponentName(c, Job::class.java))
                    .setPeriodic(EVERY_MS)
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setPersisted(true)
                    .build(),
            )
        }
    }

    /** Titles told about in the last 2 days (so the same one isn't told twice by two routes). */
    private fun toldFile() = HomeModel.dir?.let { java.io.File(it, "notified-ids") }
    private fun told(c: Context): Set<String> {
        val cut = System.currentTimeMillis() - 2 * 86_400_000L
        return runCatching { toldFile()!!.readLines() }.getOrDefault(emptyList())
            .mapNotNull { l -> l.split('|').takeIf { it.size == 2 && (it[1].toLongOrNull() ?: 0) > cut }?.get(0) }.toSet()
    }
    private fun remember(c: Context, ids: List<String>) {
        val cut = System.currentTimeMillis() - 2 * 86_400_000L
        val now = System.currentTimeMillis()
        runCatching {
            val f = toldFile()!!
            val keep = (if (f.exists()) f.readLines() else emptyList()).filter { l -> (l.substringAfter('|').toLongOrNull() ?: 0) > cut }
            f.writeText((keep + ids.map { "$it|$now" }).joinToString("\n"))
        }
    }

    /** You've been looking at the app: what's in Alerts up to now isn't news for a notification. */
    fun lookedNow() {
        val t = System.currentTimeMillis()
        ModernPlatform.async({ HomeModel.dir?.let { d -> java.io.File(d, "notified-at").takeIf { it.exists() }?.writeText(t.toString()) } }) {}
    }

    /** When the background check last ran here (0: never), for You › Checks. */
    fun lastRun(): Long = runCatching { HomeModel.dir!!.let { java.io.File(it, "background-ran").readText().trim().toLong() } }.getOrDefault(0L)

    /** A notification now, to see they show (You › Checks). */
    fun test(c: Context) = send(c, "alerts", "Basket alerts", JOB_ID + 3, "Stremonino notifications work",
        "This is how films now available, new episodes and alerts to act on will show.", OPEN_ALERTS)

    /** Everything the background check does (also from You › Checks › Run it now). Blocking. */
    fun runAll(c: Context): String {
        val key = Account.authKey ?: return "not signed in"
        val ready = runCatching {
            WaitingList.check(key, HomeModel.addonsNow(), Shared.text("tmdbKey"), Shared.text("watchRegion").ifEmpty { "GB" })
        }.getOrDefault(emptyList())
        notify(c, ready)
        remember(c, ready.map { it.id })
        runCatching { Library.initOnce(c) }
        val told = runCatching { episodes(c, key) }.getOrDefault(emptySet())
        runCatching { feed(c, key, told) }
        val now = System.currentTimeMillis()
        runCatching { HomeModel.dir?.let { java.io.File(it, "waiting-checked").writeText(now.toString()); java.io.File(it, "background-ran").writeText(now.toString()) } }
        // Said in the Debug log (this device's), so when a title became ready can be seen afterwards.
        runCatching {
            app.stremiolite.DebugLog.add("Background check: " + (if (ready.isEmpty()) "nothing new in Waiting" else "${ready.size} now available: " + ready.joinToString(", ") { it.name }) +
                (if (told.isNotEmpty()) " · ${told.size} new episode alerts" else "") + " (notified)".takeIf { ready.isNotEmpty() }.orEmpty())
        }
        return listOfNotNull(
            if (ready.isEmpty()) "nothing new in Waiting" else "${ready.size} now available",
            told.size.takeIf { it > 0 }?.let { "$it new episode alerts" },
        ).joinToString(" · ")
    }

    private fun notify(c: Context, ready: List<WaitingList.Entry>) {
        if (ready.isEmpty()) return
        val nm = c.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Streams now available", NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(
            c, 0, Intent(c, MainActivity::class.java).putExtra(OPEN_READY, true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val title = when {
            ready.size == 1 && ready[0].better -> "Better version: ${ready[0].name}"
            ready.size == 1 -> "Now available: ${ready[0].name}"
            else -> "${ready.size} films ready to watch"
        }
        val text = ready.joinToString(", ") { if (it.better) "${it.name} (${it.found})" else it.name }
        val n = Notification.Builder(c, CHANNEL).setSmallIcon(R.mipmap.ic_launcher).setContentTitle(title).setContentText(text)
            .setContentIntent(open).setAutoCancel(true).build()
        runCatching { nm.notify(JOB_ID, n) }
    }

    private fun send(c: Context, channel: String, channelName: String, id: Int, title: String, text: String, extra: String) {
        val nm = c.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        nm.createNotificationChannel(NotificationChannel(channel, channelName, NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(
            c, id, Intent(c, MainActivity::class.java).putExtra(extra, true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = Notification.Builder(c, channel).setSmallIcon(R.mipmap.ic_launcher).setContentTitle(title).setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text)).setContentIntent(open).setAutoCancel(true).build()
        runCatching { nm.notify(id, n) }
    }

    /**
     * New episodes and seasons of the shows you follow or are watching (as Classic's): each told
     * once, when it plays (or after a couple of days without a stream). Also put in Alerts, as one to act on.
     */
    private fun episodes(c: Context, key: String): Set<String> {
        val rec = AccountLibrary.raw(app.stremiolite.Following.ID)?.let { runCatching { org.json.JSONObject(it) }.getOrNull() }
        val infos = AccountLibrary.infos()
        val shows = app.stremiolite.Following.shows(infos, rec, emptyList(), Shared.flag("autoFollow")) +
            infos.filter { it.type == "series" && it.continuing }.map { it.id to it.name }
        if (shows.isEmpty()) return emptySet()
        val found = app.stremiolite.FollowedShows.check(HomeModel.addonsNow(), shows) { show, ep ->
            ep.season > 0 && (app.stremiolite.Following.mode(rec, show.id) != app.stremiolite.Following.SEASONS || ep.episode == 1)
        }
        if (found.isEmpty()) return emptySet()
        var raw = AccountLibrary.raw(Alerts.ID)
        val keys = HashSet<String>()
        val now = System.currentTimeMillis()
        found.forEach { a ->
            val ep = a.episodes.last()
            val k = "episode|" + ep.id
            keys += k
            val what = when {
                a.newSeason != null -> "season ${a.newSeason} is out"
                a.episodes.size == 1 -> app.stremiolite.MetaParse.epLabel(ep) + " is out"
                else -> "${a.episodes.size} new episodes are out"
            } + if (a.note.isNotEmpty()) " · ${a.note}" else ""
            raw = Alerts.record(raw, Alerts.add(raw, Alerts.Alert(k, now, "episode", a.show.id, "series", a.show.name, what))).toString()
        }
        raw?.let { AccountLibrary.put(key, org.json.JSONObject(it)) }
        send(c, "episodes", "New episodes and seasons", JOB_ID + 1,
            if (found.size == 1) found[0].text.substringBefore(",") else "${found.size} shows have new episodes",
            found.joinToString("\n") { it.text }, OPEN_ALERTS)
        return keys
    }

    /**
     * Alerts to act on that another device added to your feed since the last look here (a stream
     * turning up, something stopping, titles from your watchlist). The first time it only notes the time.
     */
    private fun feed(c: Context, key: String, skip: Set<String>) {
        val f = HomeModel.dir?.let { java.io.File(it, "notified-at") } ?: return
        val last = runCatching { f.readText().trim().toLong() }.getOrNull()
        val now = System.currentTimeMillis()
        runCatching { f.writeText(now.toString()) }
        if (last == null) return
        val toldIds = told(c)
        val raw = runCatching { app.stremiolite.Sync.pullIds(key, listOf(Alerts.ID)).optJSONObject(0)?.toString() }.getOrNull() ?: return
        val tell = Alerts.read(raw).alerts.filter { a ->
            a.at > last && a.key !in skip && a.id.substringBefore(':') !in toldIds && (a.kind == "watchlist" || a.kind == "episode" ||
                (a.kind == "where" && a.text.endsWith("to Ready")) ||
                (a.kind == "status" && (a.text.startsWith("a stream turned up") || a.text.startsWith("no longer plays"))))
        }.distinctBy { it.id.substringBefore(':') + it.kind }
        if (tell.isEmpty()) return
        remember(c, tell.map { it.id.substringBefore(':') })
        send(c, "alerts", "Basket alerts", JOB_ID + 2,
            if (tell.size == 1) "${tell[0].name}: ${tell[0].text}" else "${tell.size} alerts to act on",
            tell.joinToString("\n") { "${it.name}: ${it.text}" }, OPEN_ALERTS)
    }

    class Job : JobService() {
        override fun onStartJob(params: JobParameters): Boolean {
            // The app may not be open: the shared code still needs its storage and threads.
            ModernPlatform.install(applicationContext)
            Thread {
                runCatching { runAll(applicationContext) }
                jobFinished(params, false)
            }.start()
            return true
        }

        override fun onStopJob(params: JobParameters) = true
    }
}
