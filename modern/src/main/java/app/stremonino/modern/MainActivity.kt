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
    private var swallowing = false
    private var swallowKey = -1
    /**
     * The remote's Back is always Back: Compose would otherwise use it to move the focus out of the
     * group it's in (a row, the title page) and only go back once nothing is focused.
     */
    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        // Lights down behind a trailer: the first press only brings the page back.
        if (event.action == android.view.KeyEvent.ACTION_DOWN && event.repeatCount == 0 && LightsDown.press(true)) { swallowKey = event.keyCode; return true }
        if (event.keyCode == swallowKey) { if (event.action == android.view.KeyEvent.ACTION_UP) swallowKey = -1; return true }
        UiSounds.key(event)
        if (event.keyCode == android.view.KeyEvent.KEYCODE_BACK) {
            // Getting ready or the count: Back stops it, before anything else.
            if (event.action == android.view.KeyEvent.ACTION_UP && !event.isCanceled) {
                if (Playback.readySince != 0L) Playback.cancel() else onBackPressedDispatcher.onBackPressed()
            }
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    /** Where the last press landed: the poster a title is opened from flies into the title page ([Fly]). */
    override fun dispatchTouchEvent(ev: android.view.MotionEvent): Boolean {
        // Lights down: a tap (the whole of it) only brings the page back.
        if (ev.actionMasked == android.view.MotionEvent.ACTION_DOWN) swallowing = LightsDown.press(true)
        if (swallowing) { if (ev.actionMasked == android.view.MotionEvent.ACTION_UP || ev.actionMasked == android.view.MotionEvent.ACTION_CANCEL) swallowing = false; return true }
        if (ev.actionMasked == android.view.MotionEvent.ACTION_DOWN) { Fly.touch = androidx.compose.ui.geometry.Offset(ev.x, ev.y); Fly.lit = null }
        return super.dispatchTouchEvent(ev)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        ModernPlatform.install(this)
        CrashNote.watch(this)
        UiSounds.init(this)
        TrailerPreviews.init(this)
        TrailerPreviews.initPlace()
        TrailerPlayer.init(this)
        Posters.init(this)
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
        PreviewPrefetch.init(this, tv)
        FlavourModel.start()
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
                            SurveyBar(tv)
                            AfterWatchBar(tv)
                            QuickAskBar(tv)
                            GettingReady()
                            ReadyBar(tv)
                            UpdatePill(tv)
                        }
                    }
                    SayHost()
                    PinDialog()
                    // The opening, over everything, once per start of the app.
                    OpeningOverlay(tv)
                }
            } }
        }
    }

    override fun onPause() {
        super.onPause()
        WaitingCheck.lookedNow()
    }

    override fun onStop() {
        super.onStop()
        // In the background (or a film's player opened): the trailer's decoder is given back.
        TrailerPlayer.release()
    }

    override fun onResume() {
        super.onResume()
        // Opening the app (for Your habits' time to play).
        runCatching { app.stremiolite.Events.add("open") }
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
            Say.it("Stremonino closed on an error last time: Checks › Developer › Debug log has what happened")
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


/**
 * Interface sounds (You › App, on the stick): the Amber chime. Moving gives a faint tick, OK a rising
 * two-note chime, Back the same falling. Off unless switched on; this device only.
 */
object UiSounds {
    private var pool: android.media.SoundPool? = null
    private var move = 0; private var select = 0; private var back = 0
    private var lastMove = 0L
    private lateinit var prefs: android.content.SharedPreferences
    var on by androidx.compose.runtime.mutableStateOf(false)
        private set

    fun init(c: android.content.Context) {
        prefs = c.applicationContext.getSharedPreferences("sounds", android.content.Context.MODE_PRIVATE)
        on = prefs.getBoolean("on", false)
        if (on) load(c.applicationContext)
        appContext = c.applicationContext
    }
    private var appContext: android.content.Context? = null

    fun toggle() {
        on = !on; prefs.edit().putBoolean("on", on).apply()
        if (on) appContext?.let { load(it); android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ play(select) }, 250) }
    }

    private fun load(c: android.content.Context) {
        if (pool != null) return
        val p = android.media.SoundPool.Builder().setMaxStreams(3).setAudioAttributes(
            android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION).build()).build()
        move = p.load(c, R.raw.ui_move, 1); select = p.load(c, R.raw.ui_select, 1); back = p.load(c, R.raw.ui_back, 1)
        pool = p
    }

    private fun play(id: Int) { if (id != 0) runCatching { pool?.play(id, 1f, 1f, 1, 0, 1f) } }

    /** The remote's keys: arrows tick (not faster than a held key repeats), OK chimes up, Back chimes down. */
    fun key(e: android.view.KeyEvent) {
        if (!on) return
        when (e.keyCode) {
            android.view.KeyEvent.KEYCODE_DPAD_UP, android.view.KeyEvent.KEYCODE_DPAD_DOWN,
            android.view.KeyEvent.KEYCODE_DPAD_LEFT, android.view.KeyEvent.KEYCODE_DPAD_RIGHT -> if (e.action == android.view.KeyEvent.ACTION_DOWN) {
                val now = android.os.SystemClock.uptimeMillis()
                if (now - lastMove > 90) { lastMove = now; play(move) }
            }
            android.view.KeyEvent.KEYCODE_DPAD_CENTER, android.view.KeyEvent.KEYCODE_ENTER ->
                if (e.action == android.view.KeyEvent.ACTION_UP && !e.isCanceled) play(select)
            android.view.KeyEvent.KEYCODE_BACK -> if (e.action == android.view.KeyEvent.ACTION_UP && !e.isCanceled) play(back)
        }
    }
}
