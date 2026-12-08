package app.stremonino.modern

import android.app.UiModeManager
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier

class MainActivity : ComponentActivity() {
    /**
     * The remote's Back is always Back: Compose would otherwise use it to move the focus out of the
     * group it's in (a row, the title page) and only go back once nothing is focused.
     */
    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        if (event.keyCode == android.view.KeyEvent.KEYCODE_BACK) {
            if (event.action == android.view.KeyEvent.ACTION_UP && !event.isCanceled) onBackPressedDispatcher.onBackPressed()
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    /** Where the last press landed: the poster a title is opened from flies into the title page ([Fly]). */
    override fun dispatchTouchEvent(ev: android.view.MotionEvent): Boolean {
        if (ev.actionMasked == android.view.MotionEvent.ACTION_DOWN) { Fly.touch = androidx.compose.ui.geometry.Offset(ev.x, ev.y); Fly.lit = null }
        return super.dispatchTouchEvent(ev)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        ModernPlatform.install(this)
        CrashNote.watch(this)
        Perf.watch(this)
        Setup.init(this)
        Picture.init(this)
        SearchModel.init(this)
        // Waiting is checked in the background on a phone; a notification opens Ready.
        WaitingCheck.schedule(this)
        openFrom(intent)
        // VLC reports back here when it closes: where it got to, so the play is filed.
        Playback.launcher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r -> Playback.returned(r.data) }
        val tv = isTv()
        setContent {
            // Every part sizes itself for a phone or a TV from this (Design.kt).
            androidx.compose.runtime.CompositionLocalProvider(LocalTv provides tv) { StremoninoTheme {
                var signedIn by remember { mutableStateOf(Account.authKey != null) }
                // "Who's watching?" when the app starts with two or more profiles (not after a switch,
                // and not from a locked profile, which needs the PIN to leave).
                var choose by remember {
                    mutableStateOf(signedIn && !Profiles.consumeChosen() && Profiles.askAtStart && Profiles.all().size > 1 && !Kids.locked())
                }
                Box(Modifier.fillMaxSize().background(Ink.ground)) {
                    when {
                        !signedIn -> SignInScreen(tv) { signedIn = true }
                        choose || WhoNav.open -> {
                            // Asked for from the menu (not at start): Back goes back to the app.
                            androidx.activity.compose.BackHandler(enabled = WhoNav.open && !choose) { WhoNav.open = false }
                            WhoScreen(tv) { choose = false; WhoNav.open = false }
                        }
                        else -> {
                            Shell(tv) {
                                Account.signOut()
                                HomeModel.forget()
                                BasketModel.forget()
                                signedIn = false
                            }
                            UpNextBar(tv)
                            AfterWatchBar(tv)
                            ReadyBar(tv)
                            UpdatePill(tv)
                        }
                    }
                    SayHost()
                    PinDialog()
                }
            } }
        }
    }

    override fun onPause() {
        super.onPause()
        WaitingCheck.lookedNow()
    }

    override fun onResume() {
        super.onResume()
        if (Account.authKey != null) { Library.pull(); Kids.syncIn(); StreamWatch.check() }
        Updates.check()
    }

    /** A TV (Fire TV, Android TV) gets the remote-first layout; anything else the phone one. */
    private fun isTv(): Boolean {
        val ui = getSystemService(UI_MODE_SERVICE) as? UiModeManager
        return ui?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION ||
            packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (Updates.status(this, intent)) return
        openFrom(intent)
    }

    private fun openFrom(i: Intent?) {
        if (i?.getBooleanExtra(WaitingCheck.OPEN_READY, false) == true) { QueueNav.folder = WFolder.READY; i.removeExtra(WaitingCheck.OPEN_READY) }
        if (i?.getBooleanExtra(WaitingCheck.OPEN_ALERTS, false) == true) { QueueNav.folder = WFolder.ALERTS; i.removeExtra(WaitingCheck.OPEN_ALERTS) }
    }
}


/**
 * If the app ever closes on an error, what went wrong is kept, and the next start puts it in
 * Checks › Debug log (with a short note), so it can be fixed.
 */
object CrashNote {
    private var set = false
    fun watch(c: android.content.Context) {
        val prefs = c.applicationContext.getSharedPreferences("crash", android.content.Context.MODE_PRIVATE)
        prefs.getString("last", null)?.let { t ->
            prefs.edit().remove("last").commit()
            t.lines().take(14).forEach { app.stremiolite.DebugLog.add("Closed on an error: " + it.trim()) }
            Say.it("Stremonino closed on an error last time: Checks › Debug log has what happened")
        }
        if (set) return
        set = true
        val before = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { th, e ->
            runCatching { prefs.edit().putString("last", android.util.Log.getStackTraceString(e).take(4000)).commit() }
            before?.uncaughtException(th, e)
        }
    }
}
