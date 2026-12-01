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
    private const val EVERY_MS = 6 * 3_600_000L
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
        val raw = runCatching { app.stremiolite.Sync.pullIds(key, listOf(Alerts.ID)).optJSONObject(0)?.toString() }.getOrNull() ?: return
        val tell = Alerts.read(raw).alerts.filter { a ->
            a.at > last && a.key !in skip && (a.kind == "watchlist" || a.kind == "episode" ||
                (a.kind == "status" && (a.text.startsWith("a stream turned up") || a.text.startsWith("no longer plays"))))
        }
        if (tell.isEmpty()) return
        send(c, "alerts", "Basket alerts", JOB_ID + 2,
            if (tell.size == 1) "${tell[0].name}: ${tell[0].text}" else "${tell.size} alerts to act on",
            tell.joinToString("\n") { "${it.name}: ${it.text}" }, OPEN_ALERTS)
    }

    class Job : JobService() {
        override fun onStartJob(params: JobParameters): Boolean {
            // The app may not be open: the shared code still needs its storage and threads.
            ModernPlatform.install(applicationContext)
            Thread {
                val key = Account.authKey
                val ready = if (key == null) emptyList() else runCatching {
                    WaitingList.check(key, HomeModel.addonsNow(), Shared.text("tmdbKey"), Shared.text("watchRegion").ifEmpty { "GB" })
                }.getOrDefault(emptyList())
                notify(applicationContext, ready)
                if (key != null) {
                    // The library as last saved (the app may not be open), then new episodes and alerts.
                    runCatching { Library.initOnce(applicationContext) }
                    val told = runCatching { episodes(applicationContext, key) }.getOrDefault(emptySet())
                    runCatching { feed(applicationContext, key, told) }
                    runCatching { HomeModel.dir?.let { java.io.File(it, "waiting-checked").writeText(System.currentTimeMillis().toString()) } }
                }
                jobFinished(params, false)
            }.start()
            return true
        }

        override fun onStopJob(params: JobParameters) = true
    }
}
