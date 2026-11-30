package app.stremonino.modern

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.stremiolite.Http
import org.json.JSONObject

/**
 * Updates from inside the app, as Classic: finds a newer build on GitHub, downloads Modern's APK
 * here and hands it to Android's own installer, so it updates in place (no browser).
 */
object Updates {
    private const val LATEST = "https://api.github.com/repos/shaz-arch/stremio-lite-/releases/latest"
    private const val APK = "https://github.com/shaz-arch/stremio-lite-/releases/latest/download/stremonino-modern.apk"
    const val ACTION_STATUS = "app.stremonino.modern.INSTALL_STATUS"
    private const val EVERY_MS = 30 * 60_000L

    /** The newer build, once found. */
    var available by mutableStateOf<Int?>(null)
        private set
    /** What's happening ("Downloading…"), for the update line. */
    var status by mutableStateOf("")
        private set
    private var lastCheck = 0L
    private var busy = false

    fun current() = BuildConfig.VERSION_CODE

    /** Checks if half an hour has passed since the last check ([force]: now). */
    fun check(force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && now - lastCheck < EVERY_MS) return
        lastCheck = now
        if (force) status = "Checking…"
        ModernPlatform.async({ JSONObject(Http.get(LATEST)).optString("tag_name").removePrefix("build-").toIntOrNull() }) { r ->
            val n = r.getOrNull()
            when {
                n == null -> if (force) status = "Couldn't check: " + (r.exceptionOrNull()?.let { Http.describe(it) } ?: "no answer")
                n > current() -> { available = n; if (force) status = "" }
                else -> if (force) status = "You're on the latest build (${current()})."
            }
        }
    }

    fun install(c: Context) {
        if (Build.VERSION.SDK_INT >= 26 && !c.packageManager.canRequestPackageInstalls()) {
            status = "Allow Stremonino Modern to install apps (once), then press Install again"
            runCatching {
                c.startActivity(Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + c.packageName)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }.onFailure { status = "Settings › Apps › Special access › Install unknown apps › Stremonino Modern: allow" }
            return
        }
        if (busy) return
        busy = true
        status = "Downloading the update…"
        ModernPlatform.async({
            val pi = c.packageManager.packageInstaller
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
            params.setAppPackageName(c.packageName)
            val id = pi.createSession(params)
            val session = pi.openSession(id)
            try {
                val conn = java.net.URL(APK).openConnection() as java.net.HttpURLConnection
                conn.connectTimeout = 15_000; conn.readTimeout = 30_000; conn.instanceFollowRedirects = true
                conn.setRequestProperty("User-Agent", Http.userAgent)
                if (conn.responseCode != 200) throw IllegalStateException("HTTP " + conn.responseCode)
                val len = conn.getHeaderField("Content-Length")?.toLongOrNull() ?: -1L
                conn.inputStream.use { input ->
                    session.openWrite("modern.apk", 0, len).use { out ->
                        val buf = ByteArray(64 * 1024)
                        while (true) { val n = input.read(buf); if (n < 0) break; out.write(buf, 0, n) }
                        session.fsync(out)
                    }
                }
                val back = Intent(c, MainActivity::class.java).setAction(ACTION_STATUS)
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
                session.commit(PendingIntent.getActivity(c, id, back, flags).intentSender)
            } catch (e: Exception) {
                runCatching { session.abandon() }
                throw e
            } finally { session.close() }
        }) { r ->
            busy = false
            status = if (r.isSuccess) "Installing…" else "Update download failed: " + (r.exceptionOrNull()?.let { Http.describe(it) } ?: "")
        }
    }

    /** Android's installer answering: ask to confirm, or say how it went. True if it was this. */
    fun status(c: Context, intent: Intent?): Boolean {
        if (intent?.action != ACTION_STATUS) return false
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, Int.MIN_VALUE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                (intent.extras?.get(Intent.EXTRA_INTENT) as? Intent)?.let { runCatching { c.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
            }
            PackageInstaller.STATUS_SUCCESS -> status = "Updated"
            else -> status = "The update didn't install" + (intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)?.let { ": $it" } ?: "")
        }
        return true
    }
}
