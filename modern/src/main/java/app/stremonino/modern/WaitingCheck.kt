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
                jobFinished(params, false)
            }.start()
            return true
        }

        override fun onStopJob(params: JobParameters) = true
    }
}
