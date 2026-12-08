package app.stremonino.modern

import android.annotation.SuppressLint
import android.webkit.WebChromeClient
import android.webkit.WebView
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import app.stremiolite.TitleDetails
import app.stremiolite.Trailer
import androidx.compose.material.icons.automirrored.outlined.VolumeOff
import androidx.compose.material.icons.automirrored.outlined.VolumeUp

/**
 * Trailer previews: rest on a poster on Browse and, after a few seconds, its trailer plays, fading in
 * only once it's really moving (no black box, no spinner) and away when it ends or the remote moves on.
 * Trailers are IMDb's own files, played in our own player ([TrailerPlayer]): behind the title in the
 * band (Netflix's way) or in the poster itself, which widens to hold it (You › Watching). A title IMDb
 * has none for falls back to YouTube's trailer in YouTube's own small window, with nothing over it.
 * A title page plays its trailer in its backdrop (carrying on from Browse's), and a phone's Browse
 * card plays the title it shows; a phone only on Wi-Fi unless mobile data is allowed, with a speaker
 * button for the sound.
 */
object TrailerPreviews {
    private lateinit var prefs: android.content.SharedPreferences
    var on by mutableStateOf(false)
        private set

    fun init(c: android.content.Context) {
        prefs = c.applicationContext.getSharedPreferences("trailers", android.content.Context.MODE_PRIVATE)
        // On unless switched off (the player only starts after resting on a poster).
        on = prefs.getBoolean("on", true)
    }

    fun toggle() { on = !on; prefs.edit().putBoolean("on", on).apply() }

    /** Where a trailer plays: behind the title in the band (Netflix's way), or in the poster. */
    var inPoster by mutableStateOf(false)
        private set
    /** The trailer's sound, brought up softly once it moves (off: it plays silent). */
    var sound by mutableStateOf(false)
        private set
    val placeName get() = if (inPoster) "In the poster" else "Behind the title"
    fun nextPlace() { inPoster = !inPoster; prefs.edit().putBoolean("inPoster", inPoster).apply() }
    fun toggleSound() { sound = !sound; prefs.edit().putBoolean("sound", sound).apply() }
    fun initPlace() { inPoster = prefs.getBoolean("inPoster", false); sound = prefs.getBoolean("sound", false); mobileData = prefs.getBoolean("mobile", false) }

    /** A phone: trailers on mobile data too (off: on Wi-Fi only, as downloads). */
    var mobileData by mutableStateOf(false)
        private set
    fun toggleMobileData() { mobileData = !mobileData; prefs.edit().putBoolean("mobile", mobileData).apply() }

    /** Trailers may play now: switched on and, on a phone, on Wi-Fi (or mobile data allowed). */
    fun allowedNow(c: android.content.Context, tv: Boolean): Boolean {
        if (!on) return false
        if (tv || mobileData) return true
        val cm = c.getSystemService(android.content.Context.CONNECTIVITY_SERVICE) as? android.net.ConnectivityManager ?: return true
        return !cm.isActiveNetworkMetered
    }

    /** A title's trailer: IMDb's own file (played in our player), else a YouTube id (YouTube's window). */
    class Found(val file: String?, val youtube: String?)
    private class Known(val found: Found?, val at: Long)

    /** Each title's trailer, found once (IMDb's links are signed: kept 3 hours). */
    private val known = java.util.concurrent.ConcurrentHashMap<String, Known>()

    /** [id]'s trailer: IMDb's own, else the add-on's YouTube link, else TMDB's (with your key). */
    fun find(id: String, type: String, done: (Found?) -> Unit) {
        known[id]?.takeIf { System.currentTimeMillis() - it.at < 3 * 3600_000L }?.let { done(it.found); return }
        ModernPlatform.async<Pair<Found?, String>>({
            val imdb = runCatching { Trailer.fromImdb(id.substringBefore(':')) }
            val note = imdb.exceptionOrNull()?.let { "IMDb didn't answer (${app.stremiolite.Http.describe(it)})" }
            imdb.getOrNull()?.let { v -> return@async Pair(Found(v.url, null), "IMDb's \"${v.name}\" (${v.seconds} s)") }
            val all = HomeModel.addonsNow()
            val full = runCatching { TitleDetails.load(all, HomeModel.metaSource(all, type, id), type, id) }.getOrNull()
            val url = full?.trailerUrl?.takeIf { it.isNotBlank() } ?: Trailer.fromTmdb(Shared.text("tmdbKey"), type, id)
            val y = url?.let { Trailer.youtubeId(it) }
            Pair(y?.let { Found(null, it) }, (note ?: "none on IMDb") + " · " + (y?.let { "YouTube $it" } ?: "none on YouTube"))
        }) { r ->
            val f = r.getOrNull()
            known[id] = Known(f?.first, System.currentTimeMillis())
            app.stremiolite.DebugLog.add("Trailer $id: " + (f?.second ?: "lookup failed: ${r.exceptionOrNull()?.message}"))
            done(f?.first)
        }
    }
}

/**
 * One player for every trailer (a stick has few video decoders): Media3, drawing into whichever
 * [TrailerSurface] is on screen. [shown] is true once the first picture is drawn, so what covers the
 * video lifts only then. Let go of when the app goes to the background (the film's player needs it).
 */
object TrailerPlayer {
    private lateinit var appCtx: android.content.Context
    private var player: androidx.media3.exoplayer.ExoPlayer? = null
    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    /** The title whose trailer is loaded (null: none). */
    var titleId by mutableStateOf<String?>(null)
        private set
    /** Where it's drawn: "band" (behind the title on Browse), "poster", "title" (a title page), "hero" (a phone's Browse card). */
    var place by mutableStateOf("")
        private set
    /** Paused where it is (a phone's title page scrolled down, the streams list open): the picture covers it meanwhile. */
    var held by mutableStateOf(false)
        private set
    /** On screen: moving, its picture drawn, not held. */
    val visible get() = shown && !held
    private var sounded = false
    /** The video is moving and its first picture is drawn. */
    var shown by mutableStateOf(false)
        private set
    /** The video's shape (width / height), for cropping it to fill a space. */
    var aspect by mutableStateOf(16f / 9f)
        private set
    private var lit = 0L

    fun init(c: android.content.Context) { appCtx = c.applicationContext }

    private fun make(): androidx.media3.exoplayer.ExoPlayer = player ?: androidx.media3.exoplayer.ExoPlayer.Builder(appCtx)
        // A trailer needs little ahead of it: less memory on a stick, and it starts sooner.
        .setLoadControl(androidx.media3.exoplayer.DefaultLoadControl.Builder().setBufferDurationsMs(4_000, 15_000, 700, 1_500).build())
        .build().also { p ->
            p.volume = 0f
            p.addListener(object : androidx.media3.common.Player.Listener {
                override fun onRenderedFirstFrame() {
                    // (Again each time it moves to another place's surface.)
                    if (titleId == null || shown) return
                    shown = true
                    if (sounded) return
                    sounded = true
                    app.stremiolite.DebugLog.add("Trailer: playing (${System.currentTimeMillis() - lit} ms to the first picture)")
                    soundUp()
                }
                override fun onVideoSizeChanged(v: androidx.media3.common.VideoSize) {
                    if (v.width > 0 && v.height > 0) aspect = v.width * v.pixelWidthHeightRatio / v.height
                }
                override fun onPlaybackStateChanged(s: Int) {
                    if (s == androidx.media3.common.Player.STATE_ENDED) finish()
                }
                override fun onPlayerError(e: androidx.media3.common.PlaybackException) {
                    app.stremiolite.DebugLog.add("Trailer: couldn't play (${e.errorCodeName})")
                    finish()
                }
            })
            player = p
        }

    /** Plays [url] as [id]'s trailer in [at] (if it's already playing, it just moves there). */
    fun play(id: String, url: String, at: String) {
        if (take(id, at)) return
        main.removeCallbacks(letGo)
        val p = make()
        main.removeCallbacks(rise)
        shown = false; held = false; sounded = false; aspect = 16f / 9f; titleId = id; place = at; lit = System.currentTimeMillis()
        p.playWhenReady = true
        p.volume = 0f
        p.setMediaItem(androidx.media3.common.MediaItem.fromUri(url))
        p.prepare()
        p.playWhenReady = true
    }

    /**
     * [id]'s trailer already playing (Browse's, as its title page opens; the title page's, as it closes):
     * it carries on in [at], from where it is. False if another title's (or none) is loaded.
     */
    fun take(id: String, at: String): Boolean {
        if (titleId != id) return false
        main.removeCallbacks(letGo)
        if (place != at) { place = at; shown = false }
        if (held) { held = false; player?.playWhenReady = true }
        return true
    }

    /** Stops at once (the remote moved on, a page opened). */
    fun stop() {
        main.removeCallbacks(letGo); main.removeCallbacks(rise)
        shown = false; held = false; titleId = null; place = ""
        player?.run { stop(); clearMediaItems() }
    }

    /** Stops it if it's playing in one of [at] (a place going away leaves another place's trailer alone). */
    fun stopIf(vararg at: String) { if (titleId != null && place in at) stop() }

    /** Pauses (or carries on) the trailer playing in [at]. */
    fun hold(at: String, on: Boolean) {
        if (titleId == null || place != at || held == on) return
        held = on
        player?.playWhenReady = !on
        if (on) player?.volume = 0f else soundUp()
    }

    /** The sound was switched on or off (a phone's speaker button): heard, or silenced, at once. */
    fun applySound() { if (TrailerPreviews.sound) soundUp() else { main.removeCallbacks(rise); player?.volume = 0f } }

    /** Ended or failed: what covered the video comes back, then the player stops (its last picture stays meanwhile). */
    private fun finish() { shown = false; main.removeCallbacks(rise); main.postDelayed(letGo, 700) }
    private val letGo = Runnable { titleId = null; place = ""; held = false; player?.run { stop(); clearMediaItems() } }

    /** The app went to the background: the decoder is given back. */
    fun release() { stop(); player?.release(); player = null }

    // The sound comes up softly to 70% over about 2 s (You › Watching › Trailer sound).
    private var step = 0
    private val rise: Runnable = object : Runnable {
        override fun run() {
            val p = player ?: return
            step++
            p.volume = 0.7f * (step / 20f).coerceAtMost(1f)
            if (step < 20) main.postDelayed(this, 100)
        }
    }
    private fun soundUp() { if (!TrailerPreviews.sound) return; step = 0; main.removeCallbacks(rise); main.post(rise) }

    fun attach(v: android.view.TextureView) { make().setVideoTextureView(v) }
    fun detach(v: android.view.TextureView) { player?.clearVideoTextureView(v) }
}

/**
 * Where the trailer is drawn: the video cropped to fill [modifier]'s space (as a picture would be).
 * Nothing fades or hides the video itself; whatever covers it lifts once [TrailerPlayer.shown].
 */
@Composable
fun TrailerSurface(modifier: Modifier) {
    val ctx = LocalContext.current
    val view = remember { android.view.TextureView(ctx).apply { isFocusable = false; isFocusableInTouchMode = false } }
    DisposableEffect(view) {
        TrailerPlayer.attach(view)
        onDispose { TrailerPlayer.detach(view) }
    }
    androidx.compose.foundation.layout.BoxWithConstraints(modifier.clipToBounds(), contentAlignment = Alignment.Center) {
        val a = TrailerPlayer.aspect
        val wide = maxWidth.value / maxHeight.value.coerceAtLeast(1f) > a
        val w = if (wide) maxWidth else maxHeight * a
        val h = if (wide) maxWidth / a else maxHeight
        AndroidView({ view }, Modifier.requiredSize(w, h))
    }
}

/** What's open over Browse: a title page stops a trailer playing beneath it. */
object TitleOpen { var id by mutableStateOf<String?>(null) }

/** YouTube's embedded player for one trailer: muted, no controls, no suggestions; it names this app (some refuse otherwise). */
private fun embedUrl(id: String): String {
    val clean = id.filter { it.isLetterOrDigit() || it == '_' || it == '-' }
    val app = "https%3A%2F%2Fstremonino.app"
    return "https://www.youtube.com/embed/$clean?autoplay=1&mute=1&controls=0&playsinline=1&modestbranding=1&rel=0" +
        "&iv_load_policy=3&disablekb=1&fs=0&cc_load_policy=0&enablejsapi=1&origin=$app&widget_referrer=$app"
}

/**
 * Asked of the player page every moment: its video's state ("playing:3.2", "paused:0.0", "ended",
 * "novideo", or "error:" + what YouTube says). A video sitting at the start is nudged to play, muted.
 */
private const val POLL = """(function(){
var e=document.querySelector('.ytp-error');
if(e&&e.offsetParent!==null){return 'error:'+(e.innerText||'').replace(/\s+/g,' ').slice(0,120);}
var v=document.querySelector('video');
if(!v){return 'novideo';}
if(v.ended){return 'ended';}
if(v.paused&&v.currentTime<0.1){v.muted=true;var p=v.play();if(p&&p.catch){p.catch(function(){});}}
var b=v.buffered.length?v.buffered.end(v.buffered.length-1).toFixed(1):'0';
return (v.paused?'paused':'playing')+':'+v.currentTime.toFixed(1)+' ready='+v.readyState+' net='+v.networkState+' size='+v.videoWidth+'x'+v.videoHeight+' buffered='+b+(v.error?' err='+v.error.code:'');
})()"""

/**
 * The trailer window: [youtubeId] plays (muted) once it's set, and stops when it's null. Shown only
 * while it's really playing; [playing] says so (the band dims its picture meanwhile). The video's own
 * state is read from the page (not from YouTube's messages), so it can't be missed.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun TrailerWindow(youtubeId: String?, height: Dp, playing: (Boolean) -> Unit) {
    val ctx = LocalContext.current
    var state by remember { mutableStateOf(-1) }
    val web = remember {
        WebView(ctx).apply {
            isFocusable = false; isFocusableInTouchMode = false
            descendantFocusability = android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS
            setBackgroundColor(android.graphics.Color.BLACK)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.mediaPlaybackRequiresUserGesture = false
            webChromeClient = WebChromeClient()
            webViewClient = object : android.webkit.WebViewClient() {
                // It stays on YouTube's player (nothing it shows can take it elsewhere).
                override fun shouldOverrideUrlLoading(v: WebView, r: android.webkit.WebResourceRequest): Boolean =
                    r.isForMainFrame && r.url.host?.let { "youtube" in it } != true
                override fun onReceivedHttpError(v: WebView, r: android.webkit.WebResourceRequest, e: android.webkit.WebResourceResponse) {
                    if (r.isForMainFrame) app.stremiolite.DebugLog.add("Trailer player: YouTube answered ${e.statusCode}")
                }
                override fun onReceivedError(v: WebView, r: android.webkit.WebResourceRequest, e: android.webkit.WebResourceError) {
                    if (r.isForMainFrame) app.stremiolite.DebugLog.add("Trailer player: couldn't load (${e.description})")
                }
            }
        }
    }
    DisposableEffect(web) { onDispose { runCatching { web.loadUrl("about:blank"); web.destroy() } } }
    LaunchedEffect(youtubeId) {
        state = -1
        if (youtubeId == null) { web.loadUrl("about:blank"); return@LaunchedEffect }
        web.loadUrl(embedUrl(youtubeId), mapOf("Referer" to "https://stremonino.app/"))
        val began = System.currentTimeMillis()
        var last = ""
        while (true) {
            kotlinx.coroutines.delay(400)
            val r = kotlinx.coroutines.suspendCancellableCoroutine<String> { c ->
                web.evaluateJavascript(POLL) { v -> if (c.isActive) c.resumeWith(Result.success(v.orEmpty().trim('"'))) }
            }
            val kind = r.substringBefore(':')
            val sig = kind + Regex("ready=\\d|size=\\S+|err=\\d").findAll(r).joinToString { it.value }
            if (sig != last) { app.stremiolite.DebugLog.add("Trailer player: $r"); last = sig }
            when (kind) {
                "playing" -> if ((r.substringAfter(':').substringBefore(' ').toDoubleOrNull() ?: 0.0) > 0.2) state = 1
                "ended" -> { state = 0; web.loadUrl("about:blank"); break }
                "error" -> { state = -2; web.loadUrl("about:blank"); break }
            }
            if (state != 1 && System.currentTimeMillis() - began > 20_000) {
                app.stremiolite.DebugLog.add("Trailer player: didn't start in 20 s ($r)")
                state = -2; web.loadUrl("about:blank"); break
            }
        }
    }
    // Shown once the video is really moving; hidden when it ends, can't play, or the remote moves on.
    val shown = youtubeId != null && state == 1
    LaunchedEffect(shown) { playing(shown) }
    // On a stick the video is drawn on a layer of its own: nothing may fade, clip or layer the player
    // itself, or the video never starts. So the window is there only while a trailer is wanted (the
    // player is in the screen only then), and a dark cover over it lifts once the video moves.
    if (youtubeId == null || state == 0 || state == -2) return
    val cover by animateFloatAsState(if (shown) 0f else 1f, Motion.fade(if (shown) 600 else 200), label = "cover")
    val w = height * 16f / 9f
    Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.size(w, height)) {
            AndroidView({ web }, Modifier.fillMaxSize())
            if (cover > 0.01f) Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color.Black.copy(alpha = cover)))
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Glyph(androidx.compose.material.icons.Icons.AutoMirrored.Outlined.VolumeOff, Ink.dim, 14.dp)
            Text(if (shown) "trailer · muted" else "trailer loading", fontFamily = Mono, fontSize = T.small, color = Ink.dim)
        }
    }
}

/** A phone's speaker button over a trailer: its sound on or off (remembered for the next one). */
@Composable
fun TrailerSoundButton(modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(50)
    Box(
        modifier.size(40.dp).clip(shape).background(Ink.scrim).clickable { TrailerPreviews.toggleSound(); TrailerPlayer.applySound() },
        contentAlignment = Alignment.Center,
    ) {
        Glyph(if (TrailerPreviews.sound) androidx.compose.material.icons.Icons.AutoMirrored.Outlined.VolumeUp
            else androidx.compose.material.icons.Icons.AutoMirrored.Outlined.VolumeOff, Ink.onScrim, 20.dp)
    }
}
