package app.stremiolite

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64

/**
 * Sign-in with a link code, the way Stremio's own TV apps do it: the TV shows a code,
 * you approve it on your phone, and the app picks up the sign-in key. No password typing.
 */
object SignIn {
    private const val POLL_MS = 3_000L
    private const val CODE_LIFETIME_MS = 10 * 60_000L

    /** The codes shown here lately, kept over the app being closed. */
    private object Codes {
        private fun prefs(app: MainActivity) = app.getSharedPreferences("signin", android.content.Context.MODE_PRIVATE)
        private fun all(app: MainActivity): List<Pair<String, Long>> = prefs(app).getString("codes", "").orEmpty().split(' ')
            .mapNotNull { e -> e.substringAfter('@', "").toLongOrNull()?.let { e.substringBefore('@') to it } }
            .filter { System.currentTimeMillis() - it.second in 0..CODE_LIFETIME_MS }
        /** Newest first, at most three. */
        fun live(app: MainActivity): List<String> = all(app).sortedByDescending { it.second }.map { it.first }.distinct().take(3)
        fun add(app: MainActivity, code: String) =
            prefs(app).edit().putString("codes", (all(app) + (code to System.currentTimeMillis())).joinToString(" ") { it.first + "@" + it.second }).apply()
        fun clear(app: MainActivity) = prefs(app).edit().clear().apply()
    }

    /** [addingProfile]: signing in an extra account as a new profile (reached from "Add a profile"). */
    fun screen(app: MainActivity, addingProfile: Boolean = false): Screen {
        val phone = app.isPhone
        var fullLink = ""
        fun openLink() {
            if (fullLink.isEmpty()) return
            runCatching { app.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(fullLink))) }
                .onFailure { app.toast("No browser to open $fullLink") }
        }
        val linkRow = Row("   getting a code…", action = { openLink() })
        val codeRow = Row("   ")
        val status = Row("")
        lateinit var screen: Screen

        var code: String? = null
        var active = false
        var signedIn = false
        var checks = 0
        var asking = false

        fun show(text: String) {
            status.label = text
            app.refresh(screen)
        }

        fun waiting() = (if (phone) "Waiting for approval. Come back here after approving." else "Waiting for you to approve it on your phone…") +
            if (checks > 0) "  (checked $checks×)" else ""

        lateinit var newCode: () -> Unit

        /**
         * Asks about every code shown in the last few minutes, not just the one on screen: the stick may have
         * closed the app (or a new code been asked for) while an earlier one was being approved.
         */
        val poll = object : Runnable {
            override fun run() {
                if (!active || signedIn || asking) return
                val live = Codes.live(app)
                if (code != null && code !in live) { newCode(); return }   // too old by now: a fresh one by itself
                if (live.isEmpty()) return
                val self = this
                asking = true
                Net.async({
                    var error: Throwable? = null
                    var key: String? = null
                    for (c in live) { key = runCatching { Stremio.linkRead(c) }.onFailure { error = it }.getOrNull(); if (key != null) break }
                    key to error
                }) { r ->
                    asking = false
                    val (key, error) = r.getOrDefault(null to null)
                    // Once given, a key isn't given again: it's used whatever is on screen by now.
                    if (key != null && !signedIn && !app.isFinishing) {
                        signedIn = true
                        active = false
                        Codes.clear(app)
                        app.toast("Signed in")
                        app.signedIn(key)
                        return@async
                    }
                    if (!active) return@async
                    checks++
                    show(if (error != null) "Couldn't ask Stremio just now (${Net.describe(error)}). Still trying…  ($checks×)" else waiting())
                    Net.later(POLL_MS, self)
                }
            }
        }

        newCode = {
            Net.cancel(poll)
            code = null
            checks = 0
            screen.image = null
            linkRow.label = "   getting a code…"
            codeRow.label = "   "
            show("")
            Net.async({ Stremio.linkCreate() }) { r ->
                r.onSuccess { lc ->
                    code = lc.code
                    Codes.add(app, lc.code)
                    fullLink = lc.link.ifEmpty { "https://www.stremio.com" }.let { if (it.startsWith("http")) it else "https://$it" }
                    linkRow.label = "   " + lc.link.ifEmpty { "www.stremio.com" }
                        .removePrefix("https://").removePrefix("http://")
                    codeRow.label = "   " + lc.code
                    show(waiting())
                    loadQr(lc.qrcode) { bmp ->
                        if (code == lc.code) {
                            screen.image = bmp
                            app.refresh(screen)
                        }
                    }
                }.onFailure { e ->
                    show("Couldn't get a code (${Net.describe(e)}). Choose 'Get a new code'.")
                }
                Net.cancel(poll)
                if (active) Net.later(POLL_MS, poll)
            }
        }

        screen = Screen(
            title = if (addingProfile) "Add a profile: sign in" else "Sign in to Stremio",
            rows = if (phone) listOf(
                Row("1. Tap to open the approval page:", action = { openLink() }),
                linkRow,
                Row("2. Sign in there and approve code:"),
                codeRow,
                Row("────────────────────"),
                status,
                Row("────────────────────"),
                Row("Get a new code", action = { newCode() }),
                Row("Sign in with email and password instead", action = { app.askEmailAndPassword() }),
            ) else listOf(
                Row("1. On your phone, scan the code or open:"),
                linkRow,
                Row("2. Sign in to Stremio and approve this code:"),
                codeRow,
                Row("────────────────────"),
                status,
                Row("────────────────────"),
                Row("Get a new code", action = { newCode() }),
                Row("Sign in with email and password instead", action = { app.askEmailAndPassword() }),
            ),
        )
        screen.position = 7
        screen.onShow = {
            active = true
            // The screensaver mustn't start while you're on your phone.
            app.window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            Net.cancel(poll)
            if (code == null) newCode() else Net.later(POLL_MS, poll)
        }
        screen.onHide = {
            active = false
            app.window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            Net.cancel(poll)
        }
        return screen
    }

    /** The QR code arrives as a data: link, a web link or plain base64; any failure just means no picture. */
    private fun loadQr(qr: String, done: (Bitmap) -> Unit) {
        if (qr.isBlank()) return
        Net.async({
            val bytes = when {
                qr.startsWith("data:") -> Base64.decode(qr.substringAfter(','), Base64.DEFAULT)
                qr.startsWith("http") -> Net.getBytes(qr)
                else -> Base64.decode(qr, Base64.DEFAULT)
            }
            val raw = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: error("not an image")
            // Scale up without smoothing so the squares stay sharp for the phone camera.
            val size = 480
            if (raw.width >= size) raw else Bitmap.createScaledBitmap(raw, size, size * raw.height / raw.width, false)
        }) { r -> r.onSuccess(done) }
    }
}
