package app.stremonino.modern

import android.annotation.SuppressLint
import android.webkit.WebChromeClient
import android.webkit.WebView
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import app.stremiolite.TitleDetails
import app.stremiolite.Trailer
import androidx.compose.material.icons.automirrored.outlined.VolumeOff

/**
 * Trailer previews: rest on a poster on Browse and, after a few seconds, its trailer plays muted in a
 * window in the band, fading in only once it's really playing (no black box, no spinner) and away
 * when it ends or the remote moves on. Trailers are YouTube's, played in YouTube's own embedded
 * player with nothing drawn over it. On by default where there's memory for it; You › Watching.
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

    /** Each title's trailer (its YouTube id; "" = none), found once. */
    private val known = java.util.concurrent.ConcurrentHashMap<String, String>()

    /** The trailer's YouTube id for [id]: the add-on's own link, else TMDB's (with your key). */
    fun find(id: String, type: String, done: (String?) -> Unit) {
        known[id]?.let { done(it.ifEmpty { null }); return }
        ModernPlatform.async({
            val all = HomeModel.addonsNow()
            val full = runCatching { TitleDetails.load(all, HomeModel.metaSource(all, type, id), type, id) }.getOrNull()
            val url = full?.trailerUrl?.takeIf { it.isNotBlank() } ?: Trailer.fromTmdb(Shared.text("tmdbKey"), type, id)
            url?.let { Trailer.youtubeId(it) }
        }) { r ->
            val y = r.getOrNull()
            known[id] = y.orEmpty()
            app.stremiolite.DebugLog.add("Trailer $id: " + (y?.let { "found $it" } ?: r.exceptionOrNull()?.let { "lookup failed: ${it.message}" } ?: "none (no link, and no TMDB key or no TMDB trailer)"))
            done(y)
        }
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
