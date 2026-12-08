package app.stremonino.modern

import android.annotation.SuppressLint
import android.webkit.JavascriptInterface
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

/** The page YouTube's embedded player runs in: muted, no controls; it tells the app when it plays. */
private const val PLAYER_PAGE = """<!doctype html><html><head><meta name="viewport" content="width=device-width,initial-scale=1">
<style>html,body{margin:0;height:100%;background:#000;overflow:hidden}#p,iframe{position:absolute;inset:0;width:100%;height:100%;border:0}</style></head>
<body><div id="p"></div><script src="https://www.youtube.com/iframe_api"></script><script>
var player=null,ready=false,pending=null;
function onYouTubeIframeAPIReady(){ready=true;if(pending){var p=pending;pending=null;load(p);}}
function load(id){
 if(!ready){pending=id;return;}
 if(player&&player.loadVideoById){player.mute();player.loadVideoById({videoId:id,startSeconds:0});return;}
 player=new YT.Player('p',{width:'100%',height:'100%',videoId:id,host:'https://www.youtube-nocookie.com',
  playerVars:{autoplay:1,mute:1,controls:0,disablekb:1,fs:0,iv_load_policy:3,modestbranding:1,playsinline:1,rel:0,cc_load_policy:0,origin:'https://stremonino.app'},
  events:{onReady:function(e){e.target.mute();e.target.playVideo();},
   onStateChange:function(e){Bridge.state(e.data);},
   onError:function(e){Bridge.error(e.data);Bridge.state(-2);}}});
}
function stop(){pending=null;if(player&&player.stopVideo){player.stopVideo();}}
</script></body></html>"""

/**
 * The trailer window: [youtubeId] plays (muted) once it's set, and stops when it's null. Shown only
 * while it's really playing; [playing] says so (the band dims its picture meanwhile).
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
            webChromeClient = object : WebChromeClient() {
                override fun onConsoleMessage(m: android.webkit.ConsoleMessage): Boolean {
                    if (m.messageLevel() == android.webkit.ConsoleMessage.MessageLevel.ERROR) app.stremiolite.DebugLog.add("Trailer player: " + m.message().take(160))
                    return true
                }
            }
            addJavascriptInterface(object {
                @JavascriptInterface fun state(s: Int) { post { state = s } }
                @JavascriptInterface fun error(code: Int) {
                    app.stremiolite.DebugLog.add("Trailer player: YouTube error $code" + when (code) {
                        101, 150 -> " (the owner doesn't allow it in apps)"; 152, 153 -> " (YouTube refused the player)"; 100 -> " (video gone)"; else -> "" })
                }
            }, "Bridge")
            loadDataWithBaseURL("https://stremonino.app/", PLAYER_PAGE, "text/html", "utf-8", null)
        }
    }
    DisposableEffect(web) { onDispose { runCatching { web.evaluateJavascript("stop()", null); web.destroy() } } }
    LaunchedEffect(state) { if (youtubeId != null && state >= 0) app.stremiolite.DebugLog.add("Trailer player: state $state" + if (state == 1) " (playing)" else "") }
    LaunchedEffect(youtubeId) {
        state = -1
        if (youtubeId == null) web.evaluateJavascript("stop()", null)
        else web.evaluateJavascript("load('" + youtubeId.filter { it.isLetterOrDigit() || it == '_' || it == '-' } + "')", null)
    }
    // 1 = playing (YouTube's own numbers); ended (0) or an error (-2: embedding not allowed) hides it.
    val shown = youtubeId != null && state == 1
    LaunchedEffect(shown) { playing(shown) }
    val a by animateFloatAsState(if (shown) 1f else 0f, Motion.fade(if (shown) 520 else 260), label = "trailer")
    val w = height * 16f / 9f
    // Never quite invisible: a web page that isn't drawn at all doesn't start playing (so would never show).
    Column(Modifier.alpha(a.coerceAtLeast(0.01f)), horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.size(w, height).clip(RoundedCornerShape(14.dp)).background(androidx.compose.ui.graphics.Color.Black)) {
            AndroidView({ web }, Modifier.fillMaxSize())
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Glyph(androidx.compose.material.icons.Icons.AutoMirrored.Outlined.VolumeOff, Ink.dim, 14.dp)
            Text("trailer · muted", fontFamily = Mono, fontSize = T.small, color = Ink.dim)
        }
    }
}
