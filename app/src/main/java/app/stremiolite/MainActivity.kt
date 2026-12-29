package app.stremiolite

import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle
import android.text.InputType
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast

/**
 * The whole app is this one activity: a stack of text screens.
 * OK opens a line (pushes a screen), Back pops one, Back on the first screen exits.
 */
class MainActivity : Activity() {
    companion object { @JvmStatic var startedAt = 0L }


    private val stack = mutableListOf<Screen>()

    private lateinit var titleView: TextView
    private lateinit var counterView: TextView
    private lateinit var list: ListView
    private lateinit var sideImage: ImageView
    private lateinit var adapter: RowAdapter
    /** Holds the poster Home while it's the screen showing. */
    private lateinit var boards: android.widget.FrameLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        startedAt = System.currentTimeMillis()
        super.onCreate(savedInstanceState)
        Guide.dir = java.io.File(cacheDir, "guides")
        AgeRatings.dir = filesDir
        SpeedCheck.apply(this)
        narrow = resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_PORTRAIT
        setContentView(R.layout.activity_main)
        // The wide borders keep text inside a TV's overscan; a phone has no overscan, so use its full width.
        if (isPhone) {
            val d = resources.displayMetrics.density
            val root = findViewById<android.view.View>(R.id.root)
            // Add the phone's own bars (status bar, gesture bar, camera cut-out) to a small margin,
            // so nothing sits underneath them in portrait or landscape.
            fun pad(l: Int, t: Int, r: Int, b: Int) =
                root.setPadding(l + (14 * d).toInt(), t + (10 * d).toInt(), r + (14 * d).toInt(), b + (12 * d).toInt())
            pad(0, 0, 0, 0)
            root.setOnApplyWindowInsetsListener { v, ins ->
                @Suppress("DEPRECATION")
                pad(ins.systemWindowInsetLeft, ins.systemWindowInsetTop, ins.systemWindowInsetRight, ins.systemWindowInsetBottom)
                ins
            }
            root.requestApplyInsets()
        }

        titleView = findViewById(R.id.title)
        counterView = findViewById(R.id.counter)
        list = findViewById(R.id.list)
        sideImage = findViewById(R.id.side_image)
        adapter = RowAdapter(layoutInflater, this)
        list.adapter = adapter
        boards = android.widget.FrameLayout(this).apply { visibility = View.GONE }
        addContentView(boards, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        list.setOnItemClickListener { _, _, position, _ -> choose(position) }
        // Phones and tablets have no Left/Right keys for paging: give long lists a drag handle instead.
        if (packageManager.hasSystemFeature("android.hardware.touchscreen")) {
            list.isFastScrollEnabled = true
            list.isFastScrollAlwaysVisible = false
            // Finger scrolling doesn't move the cursor, so tell the list what's on screen:
            // reaching the bottom loads the next page just as moving the cursor there does.
            list.setOnScrollListener(object : android.widget.AbsListView.OnScrollListener {
                override fun onScrollStateChanged(view: android.widget.AbsListView?, state: Int) {}
                override fun onScroll(view: android.widget.AbsListView?, first: Int, visible: Int, total: Int) {
                    if (total > 0 && visible > 0) stack.lastOrNull()?.onSelect?.invoke(first + visible - 1)
                }
            })
        }
        list.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                updateCounter(position)
                stack.lastOrNull()?.onSelect?.invoke(position)
            }

            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }

        applyLook()
        Waiting.schedule(this)
        History.onPulled = {
            if (Settings.syncIn(this)) {
                applyLook()
                stack.forEach { it.board?.readName() }
                Home.redraw()
                refreshTop()
            }
        }
        Net.init(this)
        PlayPlace.init(filesDir) { Profiles.fileName(this.applicationContext, "history") }
        if (PlayPlace.peek() != null) recoverSoon()
        push(
            when {
                Profiles.all(this).size > 1 -> Profiles.chooser(this)   // "Who's watching?"
                Account.authKey(this) != null -> Home.screen(this)
                else -> SignIn.screen(this)
            }
        )
        Share.open(this, intent?.data)
        DriveUi.back(this, intent?.data)
        FinderUi.open(this, intent?.data)
        if (Account.authKey(this) != null) WhatsNewUi.maybeShow(this)
    }

    /** A "Share my setup" link opened while the app was already running. */
    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        if (Updates.status(this, intent)) return
        setIntent(intent)
        Share.open(this, intent.data)
        DriveUi.back(this, intent.data)
        FinderUi.open(this, intent.data)
    }

    /** The player has closed: file how far it got (VLC: extra_position/extra_duration; MX-style: position/duration). */
    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: android.content.Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == Voice.REQUEST) { Voice.heard(data)?.let { Search.spoken(this, it) }; return }
        if (requestCode != Player.REQUEST_PLAY) return
        playerOpen = false
        Player.nextSoon = null
        // Closed for you (Home, then the app's icon) rather than by you: the player's result is empty, and saying
        // "stopped at the start" from it lost your place. What was kept as it played is filed instead.
        if (extras0(data) == null && PlayPlace.peek() != null) {
            // Left like that a while ago: you may have watched on elsewhere since, so the account is asked first.
            val kept = PlayPlace.peek()?.time ?: 0L
            if (System.currentTimeMillis() - kept < 10 * 60_000L) recovered()
            else { History.pull(this, force = true); recoverSoon(after = System.currentTimeMillis()) }
            return
        }
        PlayPlace.clear()
        val (watch, launched) = History.takePending(this)
        // Previews for what's likeliest next, made while the menus are quiet (the next film to open stops them).
        if (extras0(data)?.getBoolean("own_player") == true) ClassicPrefetch.playerClosed(this, watch)
        KidsGuard.disarm()
        if (launched > 0) KidsGuard.addTime(this, System.currentTimeMillis() - launched)
        val extras = data?.extras
        fun num(vararg keys: String): Long? = keys.firstNotNullOfOrNull { k -> (extras?.get(k) as? Number)?.toLong() }
        // How it went (watched, stopped part-way, or didn't play): the shared rules, in the core.
        val o = PlayOutcome.judge(
            position = num("extra_position", "position"),
            reportedDuration = num("extra_duration", "duration"),
            knownDuration = watch?.let { History.progress(this, it.videoId)?.duration },
            endByCompletion = extras?.getString("end_by") == "playback_completion",
            launched = launched, runtime = watch?.runtime, videoId = watch?.videoId,
        )
        val position = o.position
        val duration = o.duration
        val completed = if (extras?.getBoolean("own_player") == true)
            extras.getString("end_by") == "playback_completion" else o.completed
        if (o.slept) {
            onPlayerFailed = null
            if (watch != null) History.record(this, watch, position, duration, false)
            toast("Sleep timer: stopped at ${History.clock(position ?: 0)}")
            refreshTop()
            stack.lastOrNull()?.onShow?.invoke()
            return
        }

        // Stopped while the lights were still going down: nothing has played.
        when (extras?.getString("own_stop").orEmpty()) {
            "back" -> { onPlayerFailed = null; back(); return }
            "choose" -> { onPlayerFailed = null; Player.choosing = true; refreshTop(); stack.lastOrNull()?.onShow?.invoke(); return }
            "gone" -> { onPlayerFailed = null; refreshTop(); return }
        }

        // Internal playback reports actual errors instead of inferring them from a quick Back.
        val internal = extras?.getBoolean("own_player") == true
        val failed = if (internal) extras?.getBoolean("own_failed") == true else o.failed
        val retry = onPlayerFailed
        onPlayerFailed = null
        if (failed) {
            // Don't overwrite the saved position; let Play best try its next choice.
            // It broke part-way in our own player: keep the place, so the next stream carries on from there.
            if (internal && watch != null && extras?.getBoolean("own_started") == true && (position ?: 0) > 60_000) {
                History.record(this, watch, position, duration, false)
                failedAt = position ?: 0
            }
            if (internal) toast(if (extras?.getBoolean("own_described") == true) "Audio description only: trying another stream" else "That stream stopped playing")
            if (retry?.invoke() == true) return
        } else if (watch != null && (!internal || extras?.getBoolean("own_started") == true)) {
            History.record(this, watch, position, duration, completed)
            val finished = completed || History.isFinished(position ?: 0, duration ?: 0)
            // Where it got to, so it's clear what was saved (and whether it counted as watched).
            toast(if (finished) "Watched ✓" else "Stopped at " + History.clock(position ?: 0) + (duration?.let { " of " + History.clock(it) } ?: ""))
            val next = extras?.getString("own_next")
            if (next == "now" && watch.nextVideoId != null) { Binge.now(this, watch); return }
            if (finished && next != "no" && watch.nextVideoId != null && Settings.autoNext(this) && !Sleep.stopsNext()) {
                push(Binge.upNext(this, watch))
                return
            }
        }
        refreshTop()
        stack.lastOrNull()?.onShow?.invoke()
    }

    private fun extras0(d: android.content.Intent?) = d?.extras

    /** Files the last play from the place kept as it played, if its player never said how it went. */
    private fun recovered() {
        val kept = PlayPlace.peek() ?: return
        val (watch, launched) = History.takePending(this)
        KidsGuard.disarm()
        if (launched > 0 && kept.time > launched) KidsGuard.addTime(this, kept.time - launched)
        onPlayerFailed = null
        if (watch == null) { PlayPlace.clear(); return }
        val (at, done) = History.recover(this, watch) ?: run { refreshTop(); stack.lastOrNull()?.onShow?.invoke(); return }
        DebugLog.add("Played: ${watch.name} ${watch.label} to ${History.clock(at)} (the app was left with it open)")
        toast(if (done) "Watched ✓" else "Stopped at " + History.clock(at))
        refreshTop()
        stack.lastOrNull()?.onShow?.invoke()
    }

    /** The app was shut down with a film open: filed once the account's own copy is in (a phone may be further on by now). */
    private fun recoverSoon(tries: Int = 0, after: Long = 0L) {
        clockHandler.postDelayed({
            if (isFinishing || PlayPlace.playing || playerOpen || PlayPlace.peek() == null) return@postDelayed
            if (AccountLibrary.lastPull <= after && tries < 10) recoverSoon(tries + 1, after) else recovered()
        }, 2_000)
    }

    /** Where our own player got to when a stream broke part-way (ms), for the next one to start from; 0 = none. */
    var failedAt = 0L

    /** Set by Play best before starting the player; returns true if it is trying another stream. */
    var onPlayerFailed: (() -> Boolean)? = null

    /** True while the video player we started is open (for the sleep timer). */
    var playerOpen = false

    override fun onPause() {
        super.onPause()
        inFront = false
        History.flush()
        TvRemote.stop()
        clockTick?.let { clockHandler.removeCallbacks(it) }
    }

    override fun onResume() {
        super.onResume()
        updateClock()
        // Coming back to the app (it may have been running in the background for days).
        Updates.check { Home.redraw() }
        // A profile locked (or unlocked) on another device: follow it here.
        KidsGuard.syncSoon(this) { Home.redraw() }
        TvRemote.listen(this)
        stack.lastOrNull()?.board?.run { readName(); shown() }
        PhoneShare.resume(this)
        inFront = true
        catchUp()
    }

    private var inFront = false

    /**
     * Back in the app: what you've watched on another device since, for whichever screen was left open. A stick
     * just woken may not have its connection yet, so it tries again a few times.
     */
    private fun catchUp(tries: Int = 0) {
        if (!inFront || isFinishing || playerOpen || Account.authKey(this) == null) return
        if (System.currentTimeMillis() - AccountLibrary.lastPull < 15_000) return
        // One already running was asked for by the screen in front; this only checks that it got through.
        if (!AccountLibrary.pulling) History.pullFresh(this) { stack.lastOrNull()?.onSynced?.invoke() }
        if (tries < 5) clockHandler.postDelayed({ catchUp(tries + 1) }, 4_000L * (tries + 1))
    }

    private val clockHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private var clockTick: Runnable? = null

    /** Shows the time, then wakes again just after the next minute (or second, when showing seconds) starts. */
    fun updateClock() {
        clockTick?.let { clockHandler.removeCallbacks(it) }
        // Ricing: the clock can sit in the top bar instead.
        val atTop = Look.rice(this).clockTop
        val view = findViewById<TextView>(if (atTop) R.id.clock_top else R.id.clock)
        findViewById<TextView>(if (atTop) R.id.clock else R.id.clock_top).visibility = View.GONE
        val pattern = Look.clock(this).pattern
        if (pattern.isEmpty()) { view.visibility = View.GONE; return }
        view.visibility = View.VISIBLE
        view.text = java.text.SimpleDateFormat(pattern, java.util.Locale.UK).format(java.util.Date())
        val tick = Runnable { updateClock() }
        clockTick = tick
        // Only the clock's own few characters are redrawn, so even once a second costs next to nothing.
        val step = if (pattern.contains("ss")) 1_000L else 60_000L
        clockHandler.postDelayed(tick, step - System.currentTimeMillis() % step + 20L)
    }

    /** The app's own player is over it: the posters' memory goes to the film (they come back as they're drawn). */
    override fun onStop() {
        super.onStop()
        if (playerOpen) restPictures()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_UI_HIDDEN || (level == TRIM_MEMORY_RUNNING_CRITICAL && stack.lastOrNull()?.board == null)) restPictures()
        if (level >= TRIM_MEMORY_RUNNING_CRITICAL) ClassicPrefetch.ease()
    }

    override fun onDestroy() {
        stack.lastOrNull()?.onHide?.invoke()
        stack.forEach { it.board?.close() }
        super.onDestroy()
    }

    // ---- navigation -------------------------------------------------------

    /** Cursor line per remembered list (Screen.key), for this run of the app. */
    private val places = HashMap<String, Int>()

    fun savedPlace(key: String): Int? = places[key]

    private fun rememberPlace(s: Screen) {
        val k = s.key ?: return
        if (stack.lastOrNull() === s) (if (s.board != null) s.board?.cursor else list.selectedItemPosition.takeIf { it >= 0 })?.let { s.position = it }
        places[k] = s.position
    }

    fun push(screen: Screen) {
        stack.lastOrNull()?.let { rememberPlace(it); it.onHide?.invoke(); it.board?.covered() }
        screen.key?.let { k -> places[k]?.let { screen.position = it } }
        stack.add(screen)
        render()
        screen.onShow?.invoke()
    }

    /** Go up one screen (or exit from the first screen). */
    fun back() {
        if (stack.size <= 1) {
            finish()
            return
        }
        stack.last().let { rememberPlace(it) }
        stack.removeAt(stack.lastIndex).let { it.onHide?.invoke(); it.board?.close() }
        render()
        stack.last().onShow?.invoke()
    }

    /** Throw away the whole history and start again from [screen] (after sign-in or sign-out). */
    fun resetTo(screen: Screen) {
        stack.lastOrNull()?.onHide?.invoke()
        stack.forEach { it.board?.close() }
        stack.clear()
        push(screen)
    }

    /** Redraw [screen] if it's the one showing, keeping the cursor where it is. */
    /**
     * Redraws [screen] if it's showing: just the text, so the cursor stays put and nothing re-lays out
     * unless the screen asked to move the cursor ([Screen.moveTo]).
     */
    fun refresh(screen: Screen) {
        if (stack.lastOrNull() !== screen || isFinishing) return
        screen.board?.let { it.refreshed(); return }
        adapter.rows = screen.rows
        adapter.notifyDataSetChanged()
        showImage(screen)
        val move = screen.moveTo
        screen.moveTo = null
        if (move != null) {
            val p = move.coerceIn(0, (screen.rows.size - 1).coerceAtLeast(0))
            list.setSelection(p)
            screen.position = p
        } else {
            list.selectedItemPosition.takeIf { it >= 0 }?.let { screen.position = it }
        }
        updateCounter(screen.position)
    }

    /** A touch device that isn't a TV (phones and tablets). */
    val isPhone: Boolean by lazy {
        packageManager.hasSystemFeature("android.hardware.touchscreen") && !packageManager.hasSystemFeature("android.software.leanback")
    }

    /** Where the cursor is on the current screen. */
    fun cursor(): Int = stack.lastOrNull()?.board?.let { it.cursor ?: 0 } ?: list.selectedItemPosition

    private fun showImage(screen: Screen) {
        // The side picture (the sign-in QR code) is for scanning a TV with a phone; on a phone it only takes up room.
        val image = screen.image?.takeIf { !isPhone && !narrow }
        if (image != null) {
            if (sideImage.visibility != View.VISIBLE || sideImage.tag !== image) {
                sideImage.setImageBitmap(image)
                sideImage.tag = image
            }
            sideImage.visibility = View.VISIBLE
        } else if (sideImage.visibility != View.GONE) {
            sideImage.setImageDrawable(null)
            sideImage.tag = null
            sideImage.visibility = View.GONE
        }
    }

    /** How many characters of list text fit across the screen, for wrapping descriptions. */
    fun columns(): Int {
        val paint = android.graphics.Paint().apply {
            typeface = android.graphics.Typeface.MONOSPACE
            textSize = Look.size(this@MainActivity).sp * resources.displayMetrics.scaledDensity
        }
        val rowPadding = 24f * resources.displayMetrics.density
        val width = (if (list.width > 0) list.width else resources.displayMetrics.widthPixels) - rowPadding
        return ((width / paint.measureText("M")).toInt() - 1).coerceIn(30, 120)
    }

    /** Back down to the screen drawn by [board], closing what's on top of it; false if it isn't there. */
    fun backTo(board: Board): Boolean {
        val i = stack.indexOfFirst { it.board === board }
        if (i < 0) return false
        if (i == stack.lastIndex) return true
        while (stack.lastIndex > i) stack.removeAt(stack.lastIndex).let { it.onHide?.invoke(); it.board?.close() }
        render()
        stack.last().onShow?.invoke()
        return true
    }

    /** Swaps the top screen for another (the up-next countdown handing over to playback). */
    fun replaceTop(screen: Screen) {
        stack.removeAt(stack.lastIndex).let { it.onHide?.invoke(); it.board?.close() }
        stack.add(screen)
        render()
        screen.onShow?.invoke()
    }

    /** The player is about to open, or memory is short: every poster screen lets its pictures go. */
    fun restPictures() = stack.forEach { it.board?.rest() }

    fun isTop(screen: Screen) = stack.lastOrNull() === screen
    fun inStack(screen: Screen) = stack.any { it === screen }

    /** Applies the chosen theme and text size to the whole screen. */
    fun applyLook() {
        val t = Look.theme(this)
        val sp = Look.size(this).sp
        window.decorView.setBackgroundColor(t.background)
        RiceLook.applyLook(this, findViewById(R.id.root), findViewById(R.id.rule_top), findViewById(R.id.rule_bottom), t)
        findViewById<TextView>(R.id.clock_top).apply {
            setTextColor(t.dim); setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, sp)
        }
        titleView.setTextColor(t.title)
        titleView.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, sp + 2)
        counterView.setTextColor(t.dim)
        counterView.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, sp)
        for (id in intArrayOf(R.id.footer, R.id.clock)) findViewById<TextView>(id).apply {
            setTextColor(t.dim)
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, (sp * 0.8f).coerceAtLeast(14f))
        }
        updateClock()
        // Touch screens have no cursor to show; the bar would stay where a finger last pressed.
        list.selector = android.graphics.drawable.ColorDrawable(
            if (isPhone) android.graphics.Color.TRANSPARENT else t.bar,
        )
        adapter.notifyDataSetChanged()
    }

    fun refreshTop() {
        stack.lastOrNull()?.let { refresh(it) }
    }

    /** A new sign-in becomes a profile (or refreshes the existing one for that account) and opens its Home. */
    fun signedIn(authKey: String, email: String = "", name: String = "") {
        History.flush()
        Profiles.add(this, name, authKey, email)
        History.reset()
        Home.forget()
        applyLook()
        resetTo(Home.screen(this))
    }

    /**
     * Sign-in by typing: the email, then the password, each in a box of its own (a stick's remote can't always
     * get from one to the other in the same box), with "Type on my phone" for both. Nothing typed is kept.
     */
    fun askEmailAndPassword(was: String = "") {
        typeBox("Your Stremio email", "Next", was, InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS) { e ->
            typeBox("Password for $e", "Sign in", "", InputType.TYPE_TEXT_VARIATION_PASSWORD, secret = true) { p ->
                toast("Signing in…")
                Net.async({ Stremio.login(e.trim(), p) }) { r ->
                    r.onSuccess { key -> signedIn(key, e.trim()) }.onFailure { err ->
                        if (isFinishing) return@async
                        AlertDialog.Builder(this).setTitle("That didn't sign in")
                            .setMessage(if (err is Stremio.ApiError) "Stremio said: ${err.message}" else "Couldn't reach Stremio: ${Net.describe(err)}")
                            .setPositiveButton("Try again") { _, _ -> askEmailAndPassword(e) }
                            .setNegativeButton("Cancel", null).show()
                    }
                }
            }
        }
    }

    /** One line to type; the keyboard's own Next or Done moves on as the box's button does. */
    private fun typeBox(title: String, ok: String, was: String, kind: Int, secret: Boolean = false, done: (String) -> Unit) {
        val input = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_TEXT or kind
            setSingleLine()
            setText(was)
            setSelection(text.length)
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_DONE
        }
        var sent = false
        fun send(d: android.content.DialogInterface) {
            val t = input.text.toString()
            if (sent || t.isBlank()) return
            sent = true
            d.dismiss()
            done(t)
        }
        val dialog = PhoneTyping.show(this, AlertDialog.Builder(this).setTitle(title).setPositiveButton(ok) { d, _ -> send(d) }.setNegativeButton("Cancel", null),
            input, title, secret = secret, submit = { send(it) })
        input.setOnEditorActionListener { _, action, event ->
            if (action == android.view.inputmethod.EditorInfo.IME_ACTION_DONE || action == android.view.inputmethod.EditorInfo.IME_ACTION_NEXT ||
                (event != null && event.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN)) { send(dialog); true } else false
        }
        input.requestFocus()
    }

    private fun choose(position: Int) {
        val screen = stack.last()
        val row = screen.rows.getOrNull(position) ?: return
        screen.position = position
        when {
            row.opens != null -> push(row.opens.invoke())
            row.action != null -> row.action?.invoke()
        }
    }

    private fun render() {
        val screen = stack.last()
        // With posters on, a screen with no design of its own is drawn as posters and cards. Games are drawn in letters.
        if (screen.board == null && screen.onKey == null && PosterHome.on(this)) screen.board = RowBoard(this, screen)
        val board = screen.board
        if (board != null) {
            if (board.parent == null) boards.addView(board)
            for (i in boards.childCount - 1 downTo 0) boards.getChildAt(i).let { if (it !== board) boards.removeViewAt(i) }
            boards.visibility = View.VISIBLE
            findViewById<View>(R.id.root).visibility = View.INVISIBLE
            board.readName(); board.shown()
            return
        }
        if (boards.visibility != View.GONE) {
            boards.visibility = View.GONE
            findViewById<View>(R.id.root).visibility = View.VISIBLE
        }
        val rice = Look.rice(this)
        titleView.text = buildString {
            // Ricing: the whole way here (⌂ › Settings › Look), its start cut off if too long.
            if (rice.path && stack.size > 1) append((listOf("⌂") + stack.drop(1).map { it.title }).joinToString(" › ").uppercase())
            else append(screen.title.uppercase())
        }
        titleView.ellipsize = if (rice.path) android.text.TextUtils.TruncateAt.START else android.text.TextUtils.TruncateAt.END
        adapter.rows = screen.rows
        adapter.notifyDataSetChanged()
        screen.moveTo = null
        showImage(screen)
        list.requestFocus()
        list.setSelection(screen.position.coerceIn(0, (screen.rows.size - 1).coerceAtLeast(0)))
        updateCounter(screen.position)
    }

    private fun updateCounter(position: Int) {
        val count = adapter.count
        val rice = Look.rice(this)
        // The profile (or the screen's tag) beside the counter: "SR │ 3/12".
        counterView.text = Rice.right(stack.lastOrNull()?.tag.orEmpty(), if (count == 0 || !rice.counter) "" else "${position + 1}/$count", rice)
        // What ▶ does on this line: add to basket, play, or nothing.
        val row = stack.lastOrNull()?.rows?.getOrNull(position)
        findViewById<TextView>(R.id.footer).text = if (!rice.hints) "" else
            Rice.style("↑↓ move   OK open   " + (PlayKind.of(row)?.let { "▶ $it   " } ?: "") + "◄► page   BACK back   ☰ search", rice)
    }

    /** Left / Right jump a page at a time in long lists. */
    private fun jumpPage(direction: Int) {
        val count = adapter.count
        if (count == 0) return
        val page = (list.lastVisiblePosition - list.firstVisiblePosition).coerceAtLeast(1)
        val from = list.selectedItemPosition.coerceAtLeast(0)
        val target = (from + direction * page).coerceIn(0, count - 1)
        list.setSelection(target)
        updateCounter(target)
        stack.lastOrNull()?.onSelect?.invoke(target)
    }

    // ---- remote keys --------------------------------------------------------

    /** Keys pressed here and not yet let go. */
    private val held = HashSet<Int>()

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        ClassicPrefetch.touched()
        // A key let go here but pressed somewhere else (Back in the player, which closed it) isn't a press here.
        // Nor are the repeats of one still held down from there.
        if (event.action == KeyEvent.ACTION_DOWN) { if (event.repeatCount == 0) held += event.keyCode else if (event.keyCode !in held) return true }
        else if (event.action == KeyEvent.ACTION_UP && !held.remove(event.keyCode)) return true
        // A game screen takes the arrows, OK and Play/Pause itself (Back still goes back).
        stack.lastOrNull()?.onKey?.let { handler ->
            val name = when (event.keyCode) {
                KeyEvent.KEYCODE_DPAD_UP -> "up"
                KeyEvent.KEYCODE_DPAD_DOWN -> "down"
                KeyEvent.KEYCODE_DPAD_LEFT -> "left"
                KeyEvent.KEYCODE_DPAD_RIGHT -> "right"
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> "ok"
                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY -> "play"
                else -> null
            }
            if (name != null) {
                if (event.action == KeyEvent.ACTION_DOWN) handler(name)
                return true
            }
        }
        stack.lastOrNull()?.board?.let { if (it.key(event)) return true }
        when (event.keyCode) {
            KeyEvent.KEYCODE_BACK -> {
                // Act on key-up only, so one press never goes back two screens.
                if (event.action == KeyEvent.ACTION_UP) back()
                return true
            }
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_MEDIA_REWIND -> {
                if (event.action == KeyEvent.ACTION_DOWN) jumpPage(-1)
                return true
            }
            KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                if (event.action == KeyEvent.ACTION_DOWN) jumpPage(1)
                return true
            }
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY -> {
                if (event.action == KeyEvent.ACTION_UP) {
                    val row = stack.lastOrNull()?.rows?.getOrNull(list.selectedItemPosition)
                    (row?.play ?: row?.action)?.invoke()
                }
                return true
            }
            KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_SEARCH -> {
                if (event.action == KeyEvent.ACTION_UP && Account.authKey(this) != null && !KidsGuard.hides(this) && !PosterHome.search(this, null)) Search.start(this)
                return true
            }
        }
        return super.dispatchKeyEvent(event)
    }

    fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    // ---- list adapter -------------------------------------------------------

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        narrow = newConfig.orientation == android.content.res.Configuration.ORIENTATION_PORTRAIT
        adapter.notifyDataSetChanged()
    }

    private class RowAdapter(private val inflater: LayoutInflater, private val context: android.content.Context) : BaseAdapter() {
        var rows: List<Row> = emptyList()

        override fun getCount() = rows.size
        override fun getItem(position: Int) = rows[position]
        override fun getItemId(position: Int) = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val view = convertView ?: inflater.inflate(R.layout.row, parent, false).also {
                it.tag = Holder(it.findViewById(R.id.label), it.findViewById(R.id.detail))
            }
            val holder = view.tag as Holder
            val row = rows[position]
            val t = Look.theme(context)
            val sp = Look.size(context).sp
            if (holder.sp != sp || holder.theme !== t) {
                holder.label.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, sp)
                holder.detail.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, sp)
                holder.label.setTextColor(t.label)
                holder.detail.setTextColor(t.detail)
                holder.sp = sp
                holder.theme = t
            }
            // Portrait (phones): the label gets the whole width and the detail goes on a smaller line
            // below, so titles aren't squeezed down to a few letters.
            val stacked = narrow
            if (holder.stacked != stacked) {
                (view as LinearLayout).orientation = if (stacked) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
                holder.label.layoutParams = LinearLayout.LayoutParams(
                    if (stacked) ViewGroup.LayoutParams.MATCH_PARENT else 0, ViewGroup.LayoutParams.WRAP_CONTENT, if (stacked) 0f else 1f,
                )
                // Portrait: long lines wrap onto a second line instead of being cut short.
                holder.label.setSingleLine(!stacked)
                holder.label.maxLines = if (stacked) 2 else 1
                holder.label.ellipsize = android.text.TextUtils.TruncateAt.END
                holder.detail.setSingleLine(!stacked)
                holder.detail.maxLines = if (stacked) 2 else 1
                holder.detail.ellipsize = android.text.TextUtils.TruncateAt.END
                holder.detail.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    marginStart = if (stacked) 0 else (16 * context.resources.displayMetrics.density).toInt()
                }
                holder.stacked = stacked
                holder.sp = 0f
            }
            if (holder.sp != sp || holder.theme !== t) {
                holder.label.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, sp)
                holder.detail.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, if (stacked) (sp * 0.8f).coerceAtLeast(13f) else sp)
                holder.label.setTextColor(t.label)
                holder.detail.setTextColor(t.detail)
                holder.sp = sp
                holder.theme = t
            }
            // Side by side (TV, landscape): the right-hand text gets at most just over half the width, so a long
            // episode title is cut short (…) instead of squeezing the name on the left down to a few letters.
            val half = if (stacked || parent.width <= 0) Int.MAX_VALUE else (parent.width * 0.55f).toInt()
            if (holder.detail.maxWidth != half) holder.detail.maxWidth = half
            val rice = Look.rice(context)
            holder.label.text = Rice.style(row.label, rice)
            val detail = Rice.style(when {
                row.detail.isNotEmpty() -> row.detail
                row.opens != null -> "►"
                else -> ""
            }, rice)
            if (stacked) {
                // A lone arrow needs no line of its own on a touch screen.
                val d = detail.removeSuffix("►").removeSuffix(">").trim().takeIf { t -> t.any { it.isLetterOrDigit() } } ?: ""
                holder.detail.text = d
                holder.detail.visibility = if (d.isEmpty()) View.GONE else View.VISIBLE
            } else {
                holder.detail.text = detail
                holder.detail.visibility = View.VISIBLE
            }
            return view
        }

        private class Holder(val label: TextView, val detail: TextView) {
            var stacked = false
            var sp = 0f
            var theme: Look.Theme? = null
        }
    }
}
