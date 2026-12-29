package app.stremonino.modern

import app.stremiolite.KeyPreviews
import app.stremiolite.PreviewData
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Alarm
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.VolumeUp
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material.icons.outlined.ThumbDown
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.animateFloat
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.layout
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.PlayerView
import androidx.media3.ui.SubtitleView
import app.stremiolite.DebugLog
import app.stremiolite.Skips

/**
 * Stremonino's own player (Media3), Modern only. Play best hands it the stream, the subtitles found
 * in your language and the languages to choose, so English sound and English subtitles are on from
 * the first picture, with nothing to pick by hand. Closing is just Back: there's no other app to
 * leave open. Where it got to is handed back as VLC's result is, so the play is filed, the next
 * stream tried, and Autoplay and the sleep timer work as before.
 *
 * In the player: a side panel (Menu on a TV, the tune button on a phone) for the sound and
 * subtitle tracks, subtitle size, height and timing, picture size, speed and seek previews; Skip
 * intro and recap (automatic with You › Watching › Skip intros); Up next at the credits; pictures
 * above the bar while moving; picture-in-picture on a phone; time left with a filling circle by the bar, kept on (dimmed) when the bar
 * fades (Down on a TV, a tap on it on a phone).
 */
object OwnPlayer {
    const val ID = "stremonino"

    class Sub(val url: String, val lang: String, val label: String, val mime: String? = null)

    class Request(
        val url: String, val title: String, val line: String, val startAt: Long,
        val subs: List<Sub>, val audio: List<String>, val text: List<String>, val subsOff: Boolean,
        /** "tt…:1:5" for an episode (its intro and credits), "" otherwise. */
        val videoId: String = "",
        /** The next episode ("S01E06") when Up next may offer it, else null. */
        val nextLabel: String? = null,
        /** "★ 7.6  ·  15": the rating and age rating, beside the title. */
        val facts: String = "",
        /** The film or show ("tt…"), its type and name, for "Liked it?" at the end. */
        val titleId: String = "", val type: String = "", val name: String = "",
        /** Ask "Liked it?" near the end (a film, or a show's season or latest episode, not rated yet). */
        val askLike: Boolean = false,
    )

    /** What the next player to open plays (set just before it's started). */
    var request: Request? = null

    /** A subtitle file's kind, by its address (add-ons' links often have no ending: those are SubRip). */
    fun mimeOf(url: String): String {
        val u = url.substringBefore('?').lowercase()
        return when {
            u.endsWith(".vtt") -> MimeTypes.TEXT_VTT
            u.endsWith(".ass") || u.endsWith(".ssa") -> MimeTypes.TEXT_SSA
            u.endsWith(".ttml") || u.endsWith(".dfxp") -> MimeTypes.APPLICATION_TTML
            else -> MimeTypes.APPLICATION_SUBRIP
        }
    }

    /** Every subtitle time in a file moved by [ms] (SubRip, WebVTT, ASS). */
    fun shift(text: String, ms: Long): String {
        val srt = Regex("""(\d{1,2}):(\d{2}):(\d{2})([,.])(\d{3})""")
        val vttShort = Regex("""(?<![\d:])(\d{2}):(\d{2})\.(\d{3})""")
        val ass = Regex("""(\d):(\d{2}):(\d{2})\.(\d{2})""")
        fun clock(t: Long, sep: String): String { val v = t.coerceAtLeast(0); return "%02d:%02d:%02d%s%03d".format(v / 3_600_000, v / 60_000 % 60, v / 1000 % 60, sep, v % 1000) }
        return text.lineSequence().joinToString("\n") { line ->
            when {
                line.startsWith("Dialogue:") -> ass.replace(line) { m ->
                    val (h, mi, s, cs) = m.destructured
                    val t = (h.toLong() * 3_600_000 + mi.toLong() * 60_000 + s.toLong() * 1000 + cs.toLong() * 10 + ms).coerceAtLeast(0)
                    "%d:%02d:%02d.%02d".format(t / 3_600_000, t / 60_000 % 60, t / 1000 % 60, t % 1000 / 10)
                }
                "-->" in line -> {
                    val a = srt.replace(line) { m -> val (h, mi, s, sep, f) = m.destructured; clock(h.toLong() * 3_600_000 + mi.toLong() * 60_000 + s.toLong() * 1000 + f.toLong() + ms, sep) }
                    if (a != line) a else vttShort.replace(line) { m -> val (mi, s, f) = m.destructured; clock(mi.toLong() * 60_000 + s.toLong() * 1000 + f.toLong() + ms, ".") }
                }
                else -> line
            }
        }
    }
}

/** The player's own settings, kept on this device. */
/** The player's times and counts that On screen can switch off, in the panel's order. */
private object OnScreen {
    const val AT = "at"; const val LENGTH = "length"; const val FROM = "from"; const val SITTING = "sitting"; const val LEFT = "left"
    const val REMIND = "remind"; const val REMIND_AT = "remindAt"; const val NOW = "now"; const val HALF = "half"; const val END = "end"; const val PREVIEWS = "previews"
    /** The play bar: kept on, it slides beneath the times, clear of the subtitles. */
    const val BAR = "bar"
    /** The ones at the bottom, and at the top right (each can stay on, dimmed). */
    val BOTTOM = setOf(AT, LENGTH, FROM, SITTING, LEFT, REMIND, BAR)
    val TOP = setOf(NOW, HALF, END, REMIND_AT)
    /** "Times kept on screen" (Down on the stick, a tap on a phone): off, time left, with the end time, everything. */
    fun keptFor(corner: Int): Set<String> = when (corner) {
        0 -> emptySet(); 1 -> setOf(LEFT); 2 -> setOf(LEFT, END, REMIND_AT)
        else -> setOf(LEFT, SITTING, REMIND, END, NOW, HALF, REMIND_AT)
    }
    val ALL = listOf(BAR to "play bar", AT to "playing time", LENGTH to "length", FROM to "resumed from", SITTING to "watched this sitting", LEFT to "time left",
        REMIND to "reminder count", REMIND_AT to "reminder clock time", NOW to "time now", HALF to "half way time", END to "end time", PREVIEWS to "previews count")
}

private object PlayerPrefs {
    private var p: android.content.SharedPreferences? = null
    fun init(c: android.content.Context) { if (p == null) p = c.getSharedPreferences("ownplayer", android.content.Context.MODE_PRIVATE) }
    var subSize: Int get() = p?.getInt("subSize", 1) ?: 1; set(v) { p?.edit()?.putInt("subSize", v)?.apply() }
    var subRaise: Int get() = p?.getInt("subRaise", 0) ?: 0; set(v) { p?.edit()?.putInt("subRaise", v)?.apply() }
    var fit: Int get() = p?.getInt("fit", 0) ?: 0; set(v) { p?.edit()?.putInt("fit", v)?.apply() }
    var previews: Boolean get() = p?.getBoolean("previews", true) ?: true; set(v) { p?.edit()?.putBoolean("previews", v)?.apply() }
    /** The reminder counts from the start of the sitting (true) or from when it's set (false). */
    var remindFromStart: Boolean get() = p?.getBoolean("remindFromStart", false) ?: false; set(v) { p?.edit()?.putBoolean("remindFromStart", v)?.apply() }
    /** The times switched off in On screen (their keys, OnScreen's). */
    /** The times kept on when the controls fade (null: as "times kept on screen" says). */
    var kept: Set<String>? get() = p?.getString("kept", null)?.split(',')?.filter { it.isNotEmpty() }?.toSet()
        set(v) { p?.edit()?.putString("kept", v?.joinToString(","))?.apply() }
    /** How bright the kept times are, in %. */
    var dim: Int get() = p?.getInt("dim", 70) ?: 70; set(v) { p?.edit()?.putInt("dim", v)?.apply() }
    var hidden: Set<String> get() = p?.getString("hidden", "")?.split(',')?.filter { it.isNotEmpty() }?.toSet() ?: emptySet()
        set(v) { p?.edit()?.putString("hidden", v.joinToString(","))?.apply() }
    /** The time-left ring stays on screen when the controls fade (Down on a TV, a tap on it on a phone). */
    var ring: Boolean get() = p?.getBoolean("timeLeft", false) ?: false; set(v) { p?.edit()?.putBoolean("timeLeft", v)?.apply() }
    /** What stays, dimmed, when the controls fade: 0 nothing, 1 time left, 2 time left and the end time, 3 all the times. */
    var corner: Int get() = p?.getInt("corner", if (ring) 1 else 0) ?: 0; set(v) { p?.edit()?.putInt("corner", v)?.apply() }
    /** The sound and subtitle language you picked for a title (its episodes too), first next time. */
    fun audioFor(title: String): String? = if (title.isEmpty()) null else p?.getString("audio.$title", null)
    fun textFor(title: String): String? = if (title.isEmpty()) null else p?.getString("text.$title", null)
    fun keepAudio(title: String, lang: String) { if (title.isNotEmpty()) p?.edit()?.putString("audio.$title", lang)?.apply() }
    fun keepText(title: String, lang: String) { if (title.isNotEmpty()) p?.edit()?.putString("text.$title", lang)?.apply() }
    /** Audio description picked (or turned down) in the panel for a title; null: as You › Streams says. */
    fun describedFor(title: String): Boolean? = p?.takeIf { title.isNotEmpty() && it.contains("described.$title") }?.getBoolean("described.$title", false)
    fun keepDescribed(title: String, on: Boolean) { if (title.isNotEmpty()) p?.edit()?.putBoolean("described.$title", on)?.apply() }
    val SIZES = listOf(0.8f to "small", 1.0f to "medium", 1.2f to "large", 1.45f to "larger", 1.75f to "huge")
    val FITS = listOf(AspectRatioFrameLayout.RESIZE_MODE_FIT to "fit", AspectRatioFrameLayout.RESIZE_MODE_ZOOM to "fill", AspectRatioFrameLayout.RESIZE_MODE_FILL to "stretch")
    val SPEEDS = listOf(0.75f, 1f, 1.25f, 1.5f, 2f)
}

class PlayerActivity : ComponentActivity() {
    private var player: ExoPlayer? = null
    private var view: PlayerView? = null
    private lateinit var req: OwnPlayer.Request
    private val main = Handler(Looper.getMainLooper())
    private val ui = Ui()
    private var tv = false
    private var started = false
    private var ended = false
    /** Reconnects after a dropped connection part-way (up to three, waiting longer each time). */
    private var reconnects = 0
    private var reconnecting = false
    private var opened = 0L
    private var segs: List<Skips.Seg> = emptyList()

    /** What the screen shows: kept apart from the player so the controls redraw on their own. */
    class Ui {
        var visible by mutableStateOf(true)
        var playing by mutableStateOf(false)
        var loading by mutableStateOf(true)
        /** The picture's first frame is up: the black cover over it fades away. */
        var shown by mutableStateOf(false)
        var pos by mutableLongStateOf(0L)
        var dur by mutableLongStateOf(0L)
        var buffered by mutableLongStateOf(0L)
        /** Where the remote is moving to (null: not moving); applied a moment after the last press. */
        var target by mutableStateOf<Long?>(null)
        var note by mutableStateOf("")
        var shownAt = 0L
        /** The side panel, and the line the remote is on in it. */
        var panel by mutableStateOf(false)
        var at by mutableIntStateOf(0)
        /** Goes up when tracks or settings change, so the panel redraws. */
        var ver by mutableIntStateOf(0)
        /** The intro or recap playing now (Skip), and when it skips by itself (0: it doesn't). */
        var skip by mutableStateOf<Skips.Seg?>(null)
        var skipAt by mutableLongStateOf(0L)
        /** Up next: seconds left (0: not showing). */
        var next by mutableIntStateOf(0)
        /** Up next without a timer (paused at the end, or the controls up after it was put aside). */
        var nextStill by mutableStateOf(false)
        /** Near the end, before the credits: Next episode offered (no count) with the controls up or paused. */
        var nextEarly by mutableStateOf(false)
        var thumb by mutableStateOf<ImageBitmap?>(null)
        /** The film's own chapters, your moments in it, and where you've jumped from lately (newest first, with when). */
        var chapters by mutableStateOf<List<Chapters.Chapter>>(emptyList())
        var moments by mutableStateOf<List<app.stremiolite.Moments.Moment>>(emptyList())
        var places by mutableStateOf<List<Pair<Long, Long>>>(emptyList())
        /** Where it was before a big jump (null: none lately): "back to 1:23:45" for a while, and a mark on the bar. */
        var undo by mutableStateOf<Long?>(null)
        /** Where this sitting began (a resumed show or film: the spot it picked up from; -1 from the start), and how long it's been playing since. */
        var from by mutableStateOf(-1L)
        var watched by mutableStateOf(0L)
        /** "Remind me after": minutes of watching this sitting (0: off), and the soft reminder while it shows. */
        var remindAfter by mutableIntStateOf(0)
        /** When the reminder goes, in this sitting's watched time (-1: none); counted from when it was set. */
        var remindEnd by mutableStateOf(-1L)
        var hidden by mutableStateOf(emptySet<String>())
        var reminding by mutableStateOf("")
        /** A phone's swipe: "volume" or "brightness" while one is being moved, and its level (0 to 1). */
        var swipe by mutableStateOf("")
        var swipeLevel by mutableStateOf(0f)
        var pip by mutableStateOf(false)
        /** Choosing a spot (a TV: Up twice): ◀ ▶ move the picture, OK plays from there, Back keeps your place. */
        var choosing by mutableStateOf(false)
        var lastKey = 0L
        var delay by mutableLongStateOf(0L)
        /** Seek previews made so far, of how many (0 of 0: not started). */
        var made by mutableIntStateOf(0)
        var of by mutableIntStateOf(0)
        var speed by mutableStateOf(1f)
        /** The time-left ring kept on when the controls fade. */
        var corner by mutableStateOf(0)
        /** The times that stay, dimmed, when the controls fade (OnScreen's keys), and how bright, in %. */
        var kept by mutableStateOf(emptySet<String>())
        var dim by mutableIntStateOf(70)
        val ring get() = kept.any { it in OnScreen.BOTTOM }
        /** "Liked it?" showing near the end; what was just said to it ("Liked", "Not for me") for a moment. */
        var like by mutableStateOf(false)
        var likeSaid by mutableStateOf("")
        /** Why previews aren't the usual count (none for this film, only where you move…); empty: the count. */
        var pvNote by mutableStateOf("")
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val r = OwnPlayer.request ?: run { finish(); return }
        req = r
        app.stremiolite.PlayPlace.playing = true
        Playback.readySince = 0L
        PlayerPrefs.init(this)
        PreviewData.init(this)
        tv = isTv()
        ui.corner = PlayerPrefs.corner
        ui.kept = PlayerPrefs.kept ?: OnScreen.keptFor(ui.corner)
        ui.dim = PlayerPrefs.dim
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, false)
        androidx.core.view.WindowInsetsControllerCompat(window, window.decorView).run {
            hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        opened = System.currentTimeMillis()
        val p = build(r)
        player = p
        val v = PlayerView(this).apply {
            useController = false
            isFocusable = false
            setShutterBackgroundColor(android.graphics.Color.BLACK)
            resizeMode = PlayerPrefs.FITS.getOrElse(PlayerPrefs.fit) { PlayerPrefs.FITS[0] }.first
            subtitleView?.apply {
                setApplyEmbeddedStyles(true)
                setApplyEmbeddedFontSizes(false)
                setStyle(CaptionStyleCompat(android.graphics.Color.WHITE, android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT,
                    CaptionStyleCompat.EDGE_TYPE_OUTLINE, android.graphics.Color.BLACK, null))
            }
            player = p
        }
        view = v
        grabView = android.view.TextureView(this).apply { isFocusable = false }
        styleSubs()
        // The file's chapters (an MKV's, one or two small reads) and your moments in it.
        ui.moments = MomentsModel.of(r.videoId)
        app.stremiolite.Platform.async.background({ Chapters.read(r.url, app.stremiolite.Http.userAgent) }) { res ->
            ui.chapters = res.getOrNull().orEmpty()
            if (ui.chapters.isNotEmpty()) DebugLog.add("Player: ${ui.chapters.size} chapters in the file")
        }
        onBackPressedDispatcher.addCallback(this, object : androidx.activity.OnBackPressedCallback(true) {
            override fun handleOnBackPressed() { if (ui.panel) ui.panel = false else backToClose() }
        })
        lastTouchPos = r.startAt.coerceAtLeast(0)
        // Picked up part way (over a minute in): its marker on the bar, and "from 12:03" by the time.
        ui.from = if (r.startAt > 60_000) r.startAt else -1L
        ui.hidden = PlayerPrefs.hidden
        lastTouchAt = System.currentTimeMillis()
        // An episode's intro, recap and credits (TheIntroDB / IntroDB), looked up if not known yet.
        if (r.videoId.count { it == ':' } >= 2) {
            Skips.known(r.videoId)?.let { segs = it } ?: app.stremiolite.Platform.async.background({ Skips.find(r.videoId) }) { res -> segs = res.getOrNull().orEmpty(); ui.ver++ }
        }
        setContent {
            androidx.compose.runtime.CompositionLocalProvider(LocalTv provides tv) {
                // The whole screen fades in from black on opening (the bars and lines with it); the picture
                // itself stays covered until its first frame, then fades in too.
                var on by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
                androidx.compose.runtime.LaunchedEffect(Unit) { on = true }
                val all by androidx.compose.animation.core.animateFloatAsState(if (on) 1f else 0f, androidx.compose.animation.core.tween(1_200), label = "open")
                Box(Modifier.fillMaxSize().background(Color.Black)) {
                    Box(Modifier.fillMaxSize().graphicsLayer { alpha = all }) { PlayerScreen(v, r) }
                    if (all < 0.999f) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 1f - all)))
                }
            }
        }
        tick()
    }

    private fun isTv(): Boolean {
        val m = getSystemService(UI_MODE_SERVICE) as? android.app.UiModeManager
        return m?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION || packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
    }

    private fun styleSubs() {
        val sv: SubtitleView = view?.subtitleView ?: return
        val k = PlayerPrefs.SIZES.getOrElse(PlayerPrefs.subSize) { PlayerPrefs.SIZES[1] }.first
        sv.setFractionalTextSize(SubtitleView.DEFAULT_TEXT_SIZE_FRACTION * k * if (tv) 1f else 1.1f)
        // Height: the whole subtitle layer is lifted. (Its bottom padding only moves cues that don't
        // say where they go, and SubRip's, the usual add-on kind, always do, so that never moved them.)
        sv.setBottomPaddingFraction(SubtitleView.DEFAULT_BOTTOM_PADDING_FRACTION)
        val lift = { sv.translationY = -sv.height * 0.05f * PlayerPrefs.subRaise }
        if (!subsWatched) { subsWatched = true; sv.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> lift() } }
        if (sv.height > 0) lift() else sv.post { lift() }
    }
    private var subsWatched = false

    private fun item(subs: List<OwnPlayer.Sub>): MediaItem {
        val cfg = subs.mapIndexed { i, s ->
            MediaItem.SubtitleConfiguration.Builder(Uri.parse(s.url))
                .setMimeType(s.mime ?: OwnPlayer.mimeOf(s.url))
                .setLanguage(s.lang)
                .setLabel(s.label)
                .setSelectionFlags(if (i == 0) C.SELECTION_FLAG_DEFAULT else 0)
                .build()
        }
        return MediaItem.Builder().setUri(req.url).setSubtitleConfigurations(cfg).build()
    }

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    /** Sound decoded here rather than sent on as it is (passthrough), so the speed can change. */
    private var decodeHere = false

    private fun build(r: OwnPlayer.Request, startAt: Long = r.startAt): ExoPlayer {
        // Your language first for the sound and the subtitles, decided before the first picture.
        val tracks = DefaultTrackSelector(this).apply {
            parameters = buildUponParameters()
                .setPreferredAudioLanguages(*(listOfNotNull(PlayerPrefs.audioFor(r.titleId)) + r.audio).toTypedArray())
                .setPreferredTextLanguages(*(listOfNotNull(PlayerPrefs.textFor(r.titleId)?.takeIf { it != "off" }) + r.text).toTypedArray())
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, PlayerPrefs.textFor(r.titleId)?.let { it == "off" } ?: r.subsOff)
                .build()
        }
        val http = androidx.media3.datasource.DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(15_000).setReadTimeoutMs(20_000)
            .setUserAgent(app.stremiolite.Http.userAgent)
            .let { app.stremiolite.StickyLink(it) }
        val sources = DefaultMediaSourceFactory(androidx.media3.datasource.DefaultDataSource.Factory(this, http))
        // Sound the device can't play itself (a phone and Dolby Digital Plus, DTS, TrueHD): decoded
        // here instead. What the device or the TV's sound system plays stays theirs.
        val renderers = object : DefaultRenderersFactory(this) {
            override fun buildAudioSink(context: android.content.Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean): androidx.media3.exoplayer.audio.AudioSink? =
                if (!decodeHere) super.buildAudioSink(context, enableFloatOutput, enableAudioTrackPlaybackParams)
                // Sound sent on to the TV or sound system untouched (Dolby, DTS) can't be sped up: decoded here instead.
                else androidx.media3.exoplayer.audio.DefaultAudioSink.Builder(context)
                    .setAudioCapabilities(androidx.media3.exoplayer.audio.AudioCapabilities.DEFAULT_AUDIO_CAPABILITIES)
                    .setEnableFloatOutput(enableFloatOutput)
                    .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                    .build()
        }.setEnableDecoderFallback(true)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
        val p = ExoPlayer.Builder(this, renderers)
            .setTrackSelector(tracks)
            .setMediaSourceFactory(sources)
            // Headphones taken off or switched off: it pauses rather than play out loud.
            .setHandleAudioBecomingNoisy(true)
            .build()
        p.setMediaItem(item(r.subs), startAt.coerceAtLeast(0))
        p.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                ui.loading = state == Player.STATE_BUFFERING || (state == Player.STATE_IDLE && !started)
                aheadWaits()
                if (state == Player.STATE_READY && reconnecting) {
                    reconnecting = false; ui.note = ""; aheadWaits()
                    DebugLog.add("Player: ${r.title}: back after reconnecting")
                    main.postDelayed({ if (!reconnecting) startStrip() }, 30_000)
                }
                if (state == Player.STATE_READY && !started) {
                    started = true
                    // The picture fades in, from the dark of Getting ready. (A black cover drawn over the video
                    // fades out: the video's own surface ignores a view's alpha, which is why no fade showed.)
                    ui.shown = true
                    DebugLog.add("Player: ${r.title}: picture after ${System.currentTimeMillis() - opened} ms")
                    hideSoon()
                    // The preview strip starts a little after the film, so its start isn't slowed.
                    main.postDelayed({ startStrip() }, 8_000)
                }
                if (state == Player.STATE_ENDED) { ended = true; keepResult(); finish() }
            }
            override fun onPlayWhenReadyChanged(on: Boolean, reason: Int) { buttons?.state(on, p.currentPosition, ui.speed) }
            override fun onIsPlayingChanged(isPlaying: Boolean) { ui.playing = isPlaying; keepResult(); if (!isPlaying) show() else hideSoon() }
            override fun onTracksChanged(t: Tracks) { rightSound(p, t); describe(t); ui.ver++ }
            override fun onPlaybackParametersChanged(pp: androidx.media3.common.PlaybackParameters) {
                // Asked for another speed and the sound stayed at normal: it's going out untouched. Decode it here.
                if (ui.speed != 1f && pp.speed == 1f && !decodeHere) main.post { decodeForSpeed() }
            }
            override fun onPlayerError(e: PlaybackException) {
                DebugLog.add("Player: ${r.title}: couldn't play (${e.errorCodeName}" + (e.cause?.message?.let { ": " + it.take(80) } ?: "") + ")")
                val at = p.currentPosition
                // A dropped connection part-way: picked up again from where it was, up to three times (after 2, 5
                // and 10 s), with this film's previews and the next episode's stopped meanwhile so it has the line.
                if (started && reconnects < 3 && at > 5_000 && e.errorCode in 2000..2999) {
                    reconnects++
                    reconnecting = true
                    stopStrip(); aheadWaits()
                    ui.note = "reconnecting… ($reconnects of 3)"
                    DebugLog.add("Player: ${r.title}: reconnecting ($reconnects of 3) at ${at / 1000} s")
                    // Paused meanwhile (earphones put away, say), it stays paused: never out loud by itself.
                    main.postDelayed({ if (player === p) p.prepare() }, longArrayOf(2_000, 5_000, 10_000)[reconnects - 1])
                    return
                }
                // Still not playing: handed back as failed, with where it got to, so the next stream carries on from there.
                keepResult(failed = true)
                finish()
            }
        })
        p.prepare()
        p.playWhenReady = true
        return p
    }

    private fun soundTracks(t: Tracks): List<Pair<TrackSelectionOverride, app.stremiolite.SoundPick.Track>> =
        t.groups.filter { it.type == C.TRACK_TYPE_AUDIO }.flatMap { g -> (0 until g.length).map { i ->
            val f = g.getTrackFormat(i)
            TrackSelectionOverride(g.mediaTrackGroup, i) to app.stremiolite.SoundPick.Track(f.language.orEmpty(), f.label.orEmpty(), f.channelCount,
                g.isTrackSelected(i), g.isTrackSupported(i), f.roleFlags and C.ROLE_FLAG_DESCRIBES_VIDEO != 0)
        } }

    private var passing = false
    /**
     * With or without audio description, as you've asked: the player goes by language alone, so it can start on the
     * narrated sound. When there's no other sound in the file, Play best's next stream is tried instead.
     */
    private fun rightSound(p: ExoPlayer, t: Tracks) {
        // Chosen already, here or in the panel.
        if (passing || p.trackSelectionParameters.overrides.values.any { it.type == C.TRACK_TYPE_AUDIO }) return
        val sounds = soundTracks(t)
        val want = PlayerPrefs.describedFor(req.titleId) ?: app.stremiolite.SoundPick.wanted()
        val i = app.stremiolite.SoundPick.better(sounds.map { it.second }, listOfNotNull(PlayerPrefs.audioFor(req.titleId)) + req.audio, want)
        if (i != null) {
            DebugLog.add("Player: sound changed to the one " + (if (want) "with" else "without") + " audio description")
            p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().setOverrideForType(sounds[i].first).build()
        } else if (!want && !started && app.stremiolite.SoundPick.only(sounds.map { it.second }) && Playback.canPass()) passOn()
    }

    /** On to Play best's next stream, from the same place: this one has only audio description. */
    private fun passOn() {
        passing = true
        DebugLog.add("Player: ${req.title}: only audio description in this stream, trying the next")
        Playback.pass()
        keepResult(failed = true)
        finish()
    }

    /** Says in the log which sound and subtitles it went for, and warns when the sound can't play here. */
    private fun describe(t: Tracks) {
        val audio = t.groups.filter { it.type == C.TRACK_TYPE_AUDIO }
        val text = t.groups.filter { it.type == C.TRACK_TYPE_TEXT }
        fun name(g: Tracks.Group): String {
            val i = (0 until g.length).firstOrNull { g.isTrackSelected(it) } ?: 0
            val f = g.getTrackFormat(i)
            return listOfNotNull(f.language, f.label, f.sampleMimeType?.substringAfter('/')).joinToString(" ")
        }
        val a = audio.firstOrNull { it.isSelected }
        val s = text.firstOrNull { it.isSelected }
        DebugLog.add("Player: sound " + (a?.let { name(it) } ?: "none") + (if (a == null) " · extra decoder " + (if (runCatching { androidx.media3.decoder.ffmpeg.FfmpegLibrary.isAvailable() }.getOrDefault(false)) "ready" else "missing") else "") +
            " (of ${audio.size}) · subtitles " + (s?.let { name(it) } ?: "off") + " (of ${text.size})")
        ui.note = if (audio.isNotEmpty() && a == null) {
            "no sound: this file's audio (" + audio.joinToString { g -> g.getTrackFormat(0).sampleMimeType?.substringAfter('/').orEmpty() } + ") doesn't play here"
        } else if (ui.note.startsWith("no sound")) "" else ui.note
    }

    private var lastPlace = 0L
    /** Kept as it plays, for when the app is left and the result never arrives ([app.stremiolite.PlayPlace]). */
    private fun keepPlace(leaving: Boolean = false) {
        val p = player ?: return
        if (!started) return
        val dur = p.duration.takeIf { it > 0 } ?: 0L
        val at = if (ended && dur > 0) dur else (dozeAt ?: p.currentPosition).coerceAtLeast(0)
        app.stremiolite.PlayPlace.note(req.videoId, at, dur, ended, now = leaving)
        if (leaving) app.stremiolite.PlayPlace.peek(req.videoId)?.let { Playback.left(it) }
    }

    /** Where it got to, handed back as a player's result (kept current, so however it closes it's known). */
    private fun keepResult(failed: Boolean = false, nextNow: Boolean = false) {
        val p = player ?: return
        val dur = p.duration.takeIf { it > 0 } ?: 0L
        val pos = if (ended) dur else (dozeAt ?: p.currentPosition).coerceAtLeast(0)
        setResult(RESULT_OK, Intent().putExtra("extra_position", pos).putExtra("extra_duration", dur).apply {
            if (ended) putExtra("end_by", "playback_completion")
            if (failed) putExtra("own_failed", true)
            if (nextNow) putExtra("next_now", true)
        })
    }

    // ── Every moment: the bar, Skip, Up next ──────────────────────────────

    private val tickRun = Runnable { tick() }
    private var lastKept = 0L
    private var lastSec = -1L
    private val REMIND = listOf(0, 10, 15, 20, 30, 45, 60, 90)
    private var nextAt = 0L
    private var nextShut = false
    private val skipShut = HashSet<Long>()

    private fun tick() {
        val p = player ?: return
        val now = System.currentTimeMillis()
        ui.pos = p.currentPosition.coerceAtLeast(0)
        ui.dur = p.duration.takeIf { it > 0 } ?: 0L
        ui.buffered = p.bufferedPosition
        if (now - lastKept > 5_000) { lastKept = now; keepResult() }
        if (now - lastPlace > 10_000) { lastPlace = now; keepPlace() }
        // This sitting: time actually playing (not paused, loading or jumping), counted a whole second at a time,
        // on the same tick the playing time's seconds turn, so every count on screen changes together.
        val sec = ui.pos / 1000
        if (lastSec >= 0 && p.isPlaying && sec - lastSec in 1..2) ui.watched += (sec - lastSec) * 1000
        lastSec = sec
        // The reminder: once, when this sitting's watching reaches it; it fades by itself (nothing stops).
        if (ui.remindEnd >= 0 && ui.watched >= ui.remindEnd) {
            ui.remindEnd = -1L
            ui.reminding = "${ui.remindAfter} minutes watched"
            DebugLog.add("Player: reminder at ${ui.remindAfter} minutes")
            main.postDelayed({ ui.reminding = "" }, 20_000)
        }
        keys?.let { k -> k.pos = ui.pos; k.hold = ui.loading; if (ui.target == null) { k.focus = -1; lastFocus = -1 } }
        if (ui.choosing && now - ui.lastKey > 12_000) endChoosing(play = false)
        if (ui.visible && ui.playing && ui.target == null && !ui.panel && now - ui.shownAt > 4_000) ui.visible = false
        skipCheck(now)
        nextCheck(now)
        likeCheck(now)
        if (ui.undo != null && now > undoUntil) ui.undo = null
        main.postDelayed(tickRun, if (ui.visible || ui.skip != null || ui.next > 0) 250 else 500)
    }

    /** An intro or recap playing now: Skip shows (and, with You › Watching › Skip intros, skips by itself in a moment). */
    private fun skipCheck(now: Long) {
        val pos = ui.pos
        val seg = segs.firstOrNull { (it.kind == "intro" || it.kind == "recap") && pos >= it.start && pos < (if (it.end < 0) ui.dur else it.end) - 1_000 && it.start !in skipShut }
        if (seg !== ui.skip) {
            ui.skip = seg
            ui.skipAt = if (seg != null && PlaySettings.skipIntros && started) now + 2_500 else 0L
        }
        if (seg != null && ui.skipAt in 1..now && ui.playing) skipNow()
    }

    fun skipNow() {
        val s = ui.skip ?: return
        val end = if (s.end < 0) ui.dur else s.end
        player?.seekTo(end)
        skipShut += s.start
        ui.skip = null; ui.skipAt = 0
        DebugLog.add("Player: skipped the ${s.kind}")
    }

    /** At the credits (or the last 25 s): Up next, counting down from 10. */
    private fun nextCheck(now: Long) {
        if (req.nextLabel == null || ui.dur < 5 * 60_000) return
        val credits = Skips.creditsAt(segs) ?: (ui.dur - 25_000)
        val inEnd = ui.pos >= credits
        // Paused while it counts: the count stops (Up next stays, without a timer).
        val paused = player?.playWhenReady == false   // (not a moment's loading)
        if (nextAt != 0L && paused) { nextShut = true; nextAt = 0L; ui.next = 0 }
        if (inEnd && nextAt == 0L && ui.playing && !nextShut) nextAt = now + 10_000
        if (!inEnd && nextAt != 0L) { nextAt = 0L; ui.next = 0 }
        // At the end, once the count is over or put aside: Up next again, still, whenever the controls are up
        // or it's paused (Back puts it away until the next press).
        ui.nextStill = inEnd && nextAt == 0L && !stillAway && (ui.visible || paused)
        // Before the credits, in the last stretch (the last 15%, at most 8 minutes): Next episode, if you're ready.
        val earlyFrom = credits - minOf(8 * 60_000L, credits * 15 / 100)
        ui.nextEarly = !inEnd && ui.pos >= earlyFrom && (ui.visible || paused)
        // From the credits on, the next episode's streams are found already, so it starts at once.
        if (inEnd) Playback.lookAhead()
        if (nextAt != 0L) {
            val left = ((nextAt - now + 999) / 1000).toInt()
            ui.next = left.coerceAtLeast(0)
            if (left <= 0) goNext()
        }
    }

    fun goNext() {
        ended = true
        keepResult(nextNow = true)
        finish()
    }

    fun closeNext() { nextShut = true; nextAt = 0L; ui.next = 0; stillAway = true; ui.nextStill = false }
    /** Up next put away (Back, or Watch the credits) until the next press. */
    private var stillAway = false

    // "Liked it?": once, as the credits start (a film: their time if known, else the last few minutes;
    // an episode: as Up next), for 20 seconds. A TV answers with Up (like) or Down (not for me).
    private var likeShut = false
    private var likeFrom = 0L

    private fun likeCheck(now: Long) {
        if (!req.askLike || likeShut || ui.dur < 5 * 60_000) return
        val start = Skips.creditsAt(segs) ?: if (req.type == "movie") ui.dur - minOf(180_000L, ui.dur * 5 / 100) else ui.dur - 60_000
        if (!ui.like && ui.pos >= start && ui.pos < ui.dur - 3_000) { ui.like = true; likeFrom = now }
        if (ui.like && now - likeFrom > 20_000) closeLike()
    }

    fun closeLike() { likeShut = true; ui.like = false }

    fun answerLike(v: String) {
        LikesModel.set(req.titleId, req.type, req.name, v)
        closeLike()
        ui.likeSaid = LikesModel.word(v)
        main.postDelayed({ ui.likeSaid = "" }, 2_000)
    }

    // ── Controls ─────────────────────────────────────────────────────────

    private fun show() { ui.visible = true; ui.shownAt = System.currentTimeMillis() }


    /**
     * What stays, dimmed, when the controls fade, in turn (Down on the stick, a tap on the times on a phone):
     * nothing → all the times → the end time and time left → time left → nothing.
     */
    fun flipRing() = setCorner(when (ui.corner) { 0 -> 3; 3 -> 2; 2 -> 1; else -> 0 })

    private fun setCorner(c: Int) { ui.corner = c; PlayerPrefs.corner = c; ui.kept = OnScreen.keptFor(c) + ui.kept.filter { it == OnScreen.BAR }; PlayerPrefs.kept = ui.kept; ui.ver++ }

    private val CORNER_WORDS = listOf("off", "time left", "end and time left", "all")
    private fun hideSoon() { ui.shownAt = System.currentTimeMillis() }

    fun togglePause() {
        val p = player ?: return
        if (p.isPlaying) p.pause() else { if (p.playbackState == Player.STATE_ENDED) p.seekTo(0); p.play() }
        show()
    }

    private val commit = Runnable {
        ui.target?.let { to ->
            val p = player ?: return@let
            val from = p.currentPosition
            // A jump of more than 20 s can be taken back for a while (an accidental move, a slip of the thumb).
            if (kotlin.math.abs(to - from) > 20_000) {
                ui.undo = from; undoUntil = System.currentTimeMillis() + 12_000
                // Places you've been: the last six spots you jumped away from (one near another replaces it).
                ui.places = (listOf(from to System.currentTimeMillis()) + ui.places.filter { kotlin.math.abs(it.first - from) > 30_000 }).take(6)
            }
            p.seekTo(to)
        }
        ui.target = null
        ui.thumb = null
        // The controls stay a few seconds longer after moving, so where you landed is seen.
        ui.shownAt = System.currentTimeMillis() + 4_000
    }

    private var undoUntil = 0L

    /** Saves where it is as a moment (hold OK on the stick, a long press on a phone, or the panel). */
    fun addMoment() {
        val p = player ?: return
        val at = p.currentPosition.coerceAtLeast(0)
        if (!MomentsModel.add(req.videoId, at, req.title)) { note("moments need your Stremio account"); return }
        ui.moments = MomentsModel.of(req.videoId)
        window.decorView.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
        DebugLog.add("Player: moment saved at ${PlayClock.of(at)}")
        note("moment saved · " + PlayClock.of(at))
        show()
    }

    /** A line above the bar for a moment. */
    private fun note(m: String) { ui.note = m; main.postDelayed({ if (ui.note == m) ui.note = "" }, 2_500) }

    /** Straight to [ms] (a moment, a chapter, a place): a jump like any other, so it can be taken back. */
    fun jumpTo(ms: Long) { ui.panel = false; main.removeCallbacks(commit); ui.target = ms; main.post(commit); show() }

    // Where you last touched the remote or the screen (and where it was playing then): if the sleep timer
    // stops the film long after, that's where you'll carry on from, as you'd likely nodded off by then.
    private var lastTouchAt = 0L
    private var lastTouchPos = 0L
    private fun touched() { stillAway = false; lastTouchAt = System.currentTimeMillis(); player?.let { lastTouchPos = it.currentPosition } }
    override fun dispatchTouchEvent(ev: android.view.MotionEvent): Boolean {
        if (ev.actionMasked == android.view.MotionEvent.ACTION_DOWN) touched()
        return super.dispatchTouchEvent(ev)
    }
    private var dozeAt: Long? = null

    /** Back to where it was before the jump. */
    fun goBack() {
        val to = ui.undo ?: return
        ui.undo = null
        player?.seekTo(to)
        DebugLog.add("Player: back to ${PlayClock.of(to)} (after a jump)")
        show()
    }

    /** Moves by [d] ms; presses add up, and it jumps once the remote stops. */
    fun scrub(d: Long) {
        val p = player ?: return
        val dur = p.duration.takeIf { it > 0 } ?: Long.MAX_VALUE
        val t = ((ui.target ?: p.currentPosition) + d).coerceIn(0, (dur - 1_000).coerceAtLeast(0))
        ui.target = t
        show()
        preview(t)
        main.removeCallbacks(commit)
        if (!ui.choosing) main.postDelayed(commit, 700)
    }

    /** Up with the controls showing: choosing a spot from where it plays. */
    fun startChoosing() {
        val p = player ?: return
        ui.choosing = true
        ui.target = p.currentPosition
        show()
        preview(p.currentPosition)
    }

    /** Done choosing: [play] there, or back to where it was. */
    fun endChoosing(play: Boolean) {
        ui.choosing = false
        main.removeCallbacks(commit)
        if (play) main.post(commit) else { ui.target = null; ui.thumb = null; hideSoon() }
    }

    /** Tapped on a phone's bar: straight there. */
    fun seekTo(ms: Long) { main.removeCallbacks(commit); ui.target = ms; main.postDelayed(commit, 50) }

    /** A finger along a phone's bar: the time and picture follow it; it jumps when the finger lifts. */
    fun drag(ms: Long) {
        main.removeCallbacks(commit); ui.target = ms; show(); preview(ms)
        // A light tick as the finger passes each step along the bar (a sixtieth of the film, at least 30 s),
        // so you can feel it move.
        val step = maxOf(30_000L, ui.dur / 60)
        val notch = ms / step
        if (notch != lastNotch) {
            if (lastNotch != Long.MIN_VALUE) window.decorView.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
            lastNotch = notch
        }
    }
    private var lastNotch = Long.MIN_VALUE
    private var okDown = false
    private var okHeld = false
    fun dragEnd() { lastNotch = Long.MIN_VALUE; main.removeCallbacks(commit); main.post(commit) }

    // A phone's swipes, as VLC's: up and down on the right for the volume, on the left for the brightness.
    private var swipeStart = 0f
    private var swipeAt = 0f
    private val swipeHide = Runnable { ui.swipe = "" }

    fun swipeBegin(right: Boolean) {
        main.removeCallbacks(swipeHide)
        if (right) {
            val am = getSystemService(AUDIO_SERVICE) as android.media.AudioManager
            val max = am.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC).coerceAtLeast(1)
            swipeStart = am.getStreamVolume(android.media.AudioManager.STREAM_MUSIC).toFloat() / max
            ui.swipe = "volume"
        } else {
            val w = window.attributes.screenBrightness
            swipeStart = if (w >= 0f) w else runCatching {
                android.provider.Settings.System.getInt(contentResolver, android.provider.Settings.System.SCREEN_BRIGHTNESS) / 255f
            }.getOrDefault(0.5f)
            ui.swipe = "brightness"
        }
        swipeAt = swipeStart
        ui.swipeLevel = swipeStart
    }

    /** [by]: how far the finger has gone, as a share of the screen's height (up is more). */
    fun swipeMove(by: Float) {
        val level = (swipeStart + by).coerceIn(0f, 1f)
        if (ui.swipe == "volume") {
            val am = getSystemService(AUDIO_SERVICE) as android.media.AudioManager
            val max = am.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC).coerceAtLeast(1)
            val step = Math.round(level * max)
            if (step != am.getStreamVolume(android.media.AudioManager.STREAM_MUSIC)) {
                am.setStreamVolume(android.media.AudioManager.STREAM_MUSIC, step, 0)
                window.decorView.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
            }
            ui.swipeLevel = step.toFloat() / max
        } else if (ui.swipe == "brightness") {
            window.attributes = window.attributes.apply { screenBrightness = level.coerceAtLeast(0.01f) }
            ui.swipeLevel = level
        }
        swipeAt = level
    }

    fun swipeEnd() { main.postDelayed(swipeHide, 700) }

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        val down = e.action == KeyEvent.ACTION_DOWN
        val k = e.keyCode
        val ok = k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_ENTER || k == KeyEvent.KEYCODE_NUMPAD_ENTER || k == KeyEvent.KEYCODE_SPACE
        val back = k == KeyEvent.KEYCODE_BACK || k == KeyEvent.KEYCODE_ESCAPE
        // The panel has the remote while it's open.
        if (ui.panel) {
            if (!down) return true
            val list = rows()
            val picks = list.indices.filter { list[it] !is PRow.Head }
            if (picks.isEmpty()) { ui.panel = false; return true }
            val i = picks.indexOf(ui.at).let { if (it < 0) 0 else it }
            when {
                back || k == KeyEvent.KEYCODE_MENU -> ui.panel = false
                k == KeyEvent.KEYCODE_DPAD_UP -> ui.at = picks.getOrElse(i - 1) { picks.first() }
                k == KeyEvent.KEYCODE_DPAD_DOWN -> ui.at = picks.getOrElse(i + 1) { picks.last() }
                k == KeyEvent.KEYCODE_DPAD_LEFT -> (list.getOrNull(ui.at) as? PRow.Step)?.dec?.invoke()
                k == KeyEvent.KEYCODE_DPAD_RIGHT -> (list.getOrNull(ui.at) as? PRow.Step)?.inc?.invoke()
                ok -> when (val r = list.getOrNull(ui.at)) { is PRow.Pick -> r.act(); is PRow.Step -> r.inc(); else -> {} }
                k == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> togglePause()
            }
            return true
        }
        if (down) { ui.lastKey = System.currentTimeMillis(); touched() }
        // "Liked it?" showing: Up likes it, Down says it's not for you.
        if (ui.like && !ui.choosing && (k == KeyEvent.KEYCODE_DPAD_UP || k == KeyEvent.KEYCODE_DPAD_DOWN)) {
            if (down && e.repeatCount == 0) answerLike(if (k == KeyEvent.KEYCODE_DPAD_UP) app.stremiolite.Likes.UP else app.stremiolite.Likes.DOWN)
            return true
        }
        // Choosing a spot: OK plays from it, Back (or Down) keeps your place; ◀ ▶ as usual.
        if (ui.choosing) when {
            ok -> { if (down && e.repeatCount == 0) endChoosing(play = true); return true }
            back || k == KeyEvent.KEYCODE_DPAD_DOWN -> { if (down) endChoosing(play = false); return true }
            k == KeyEvent.KEYCODE_DPAD_UP -> return true
        }
        when (k) {
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_SPACE,
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_HEADSETHOOK -> {
                // OK held: a moment saved. A press (let go before that) pauses or plays, as before.
                if (ok && ui.next <= 0 && !ui.nextStill && ui.skip == null) {
                    if (down) {
                        if (e.repeatCount == 0) { okDown = true; okHeld = false }
                        else if (!okHeld && okDown) { okHeld = true; addMoment() }
                    } else if (okDown) { okDown = false; if (!okHeld) togglePause() }
                    return true
                }
                if (down && e.repeatCount == 0) when {
                    // OK does what's on screen: Up next, then Skip, else pause.
                    ok && (ui.next > 0 || ui.nextStill) -> goNext()
                    ok && ui.skip != null -> skipNow()
                    else -> togglePause()
                }
                return true
            }
            KeyEvent.KEYCODE_MEDIA_PLAY -> { if (down) { player?.play(); show() }; return true }
            KeyEvent.KEYCODE_MEDIA_PAUSE -> { if (down) { player?.pause(); show() }; return true }
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                if (down) {
                    // Held: 10 s steps, then 30 s, then a minute.
                    val step = when { e.repeatCount >= 30 -> 60_000L; e.repeatCount >= 10 -> 30_000L; else -> 10_000L }
                    scrub(if (k == KeyEvent.KEYCODE_DPAD_LEFT) -step else step)
                }
                return true
            }
            KeyEvent.KEYCODE_MEDIA_REWIND -> { if (down) scrub(-30_000); return true }
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> { if (down) scrub(30_000); return true }
            // Down: the controls (what stays on screen is set in the panel, and kept); Menu: the panel.
            // With Next episode offered before the credits, Down (controls already up) plays it.
            KeyEvent.KEYCODE_DPAD_DOWN -> { if (down && e.repeatCount == 0) { if (ui.nextEarly && ui.visible) { DebugLog.add("Player: next episode before the credits"); goNext() } else show() }; return true }
            KeyEvent.KEYCODE_MENU -> { if (down) openPanel(); return true }
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_INFO -> {
                // Up shows the controls; Up again (with them showing) is choosing a spot.
                if (down && e.repeatCount == 0) { if (ui.visible && k == KeyEvent.KEYCODE_DPAD_UP && ui.target == null) startChoosing() else show() }
                return true
            }
            KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_ESCAPE, KeyEvent.KEYCODE_MEDIA_STOP -> {
                if (!down) return true
                when {
                    // Back undoes what's in hand first: moving, Up next, an automatic skip; then it closes.
                    ui.target != null -> { main.removeCallbacks(commit); ui.target = null; ui.thumb = null }
                    // Just jumped a long way: Back takes you back to where you were.
                    ui.undo != null -> goBack()
                    ui.like -> closeLike()
                    ui.next > 0 || ui.nextStill -> closeNext()
                    ui.skip != null && ui.skipAt > 0 -> { ui.skip?.let { skipShut += it.start }; ui.skip = null; ui.skipAt = 0 }
                    else -> backToClose()
                }
                return true
            }
        }
        return super.dispatchKeyEvent(e)
    }

    fun close() { keepResult(); finish() }

    /** Back with nothing else to undo: a first press says so, a second within a moment closes. */
    private var backAt = 0L
    fun backToClose() {
        val now = System.currentTimeMillis()
        if (now - backAt < 2_500) { close(); return }
        backAt = now
        note("press Back again to close")
        show()
    }

    fun openPanel() { ui.panel = true; ui.at = rows().indexOfFirst { it !is PRow.Head }.coerceAtLeast(0); ui.visible = false }

    // ── The panel ────────────────────────────────────────────────────────

    sealed class PRow {
        class Head(val text: String) : PRow()
        class Pick(val text: String, val on: Boolean, val act: () -> Unit) : PRow()
        class Step(val text: String, val value: String, val dec: () -> Unit, val inc: () -> Unit) : PRow()
    }

    private fun trackName(f: Format, type: Int): String {
        val lang = f.language?.takeIf { it.isNotBlank() && it != "und" }?.let { java.util.Locale.forLanguageTag(it).getDisplayLanguage(java.util.Locale.UK).ifEmpty { it } }
        val label = f.label?.takeIf { it.isNotBlank() }
        val parts = mutableListOf<String>()
        if (label != null && lang != null && label.startsWith(lang, true)) parts += label
        else { parts += lang ?: "unknown"; label?.let { parts += it } }
        if (type == C.TRACK_TYPE_AUDIO) {
            if (f.roleFlags and C.ROLE_FLAG_DESCRIBES_VIDEO != 0 && !app.stremiolite.SoundPick.describes(label.orEmpty())) parts += "audio description"
            when (f.sampleMimeType) {
                MimeTypes.AUDIO_E_AC3, MimeTypes.AUDIO_E_AC3_JOC -> "DD+"
                MimeTypes.AUDIO_AC3 -> "DD"
                MimeTypes.AUDIO_DTS, MimeTypes.AUDIO_DTS_HD -> "DTS"
                MimeTypes.AUDIO_TRUEHD -> "TrueHD"
                MimeTypes.AUDIO_AAC -> "AAC"
                MimeTypes.AUDIO_OPUS -> "Opus"
                MimeTypes.AUDIO_FLAC -> "FLAC"
                else -> null
            }?.let { parts += it }
            when (f.channelCount) { 1 -> "mono"; 2 -> "stereo"; 6 -> "5.1"; 8 -> "7.1"; else -> null }?.let { parts += it }
        }
        if (type == C.TRACK_TYPE_TEXT && (f.selectionFlags and C.SELECTION_FLAG_FORCED) != 0) parts += "forced"
        return parts.joinToString("  ·  ")
    }

    private var lastKeys: List<String>? = null
    private fun rows(): List<PRow> {
        val p = player ?: return emptyList()
        val out = mutableListOf<PRow>()
        val groups = p.currentTracks.groups
        val params = p.trackSelectionParameters
        // This sitting: where it was resumed, how long it's played since, and a reminder after a while.
        out += PRow.Head(if (ui.from >= 0) "Resumed from " + PlayClock.of(ui.from) + "  ·  " + PlayClock.of(ui.watched) + " watched" else "This sitting  ·  " + PlayClock.of(ui.watched) + " watched")
        // Counted from the moment it's set (pauses don't count); changing it starts it again from now.
        fun moveRemind(by: Int) {
            val i = (REMIND.indexOf(ui.remindAfter).coerceAtLeast(0) + by).coerceIn(0, REMIND.lastIndex)
            ui.remindAfter = REMIND[i]; ui.remindEnd = if (ui.remindAfter > 0) (if (PlayerPrefs.remindFromStart) 0L else ui.watched / 1000 * 1000) + ui.remindAfter * 60_000L else -1L; ui.ver++
        }
        fun flipRemindFrom() { PlayerPrefs.remindFromStart = !PlayerPrefs.remindFromStart; if (ui.remindAfter > 0) moveRemind(0) else ui.ver++ }
        out += PRow.Step("remind me after", if (ui.remindAfter == 0 || ui.remindEnd < 0) (if (ui.remindAfter == 0) "off" else "${ui.remindAfter} min · done")
            else "${ui.remindAfter} min · " + PlayClock.of(ui.remindEnd - ui.watched) + " left", { moveRemind(-1) }, { moveRemind(1) })
        out += PRow.Step("counting from", if (PlayerPrefs.remindFromStart) "start of watching" else "when it's set", { flipRemindFrom() }, { flipRemindFrom() })
        val sound = mutableListOf<PRow>()
        sound += PRow.Head("Languages")
        val heard = soundTracks(p.currentTracks).map { it.second }
        groups.filter { it.type == C.TRACK_TYPE_AUDIO }.forEach { g ->
            for (i in 0 until g.length) if (g.isTrackSupported(i)) sound += PRow.Pick(trackName(g.getTrackFormat(i), C.TRACK_TYPE_AUDIO), g.isTrackSelected(i)) {
                p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().setOverrideForType(TrackSelectionOverride(g.mediaTrackGroup, i)).build()
                val f = g.getTrackFormat(i)
                f.language?.let { PlayerPrefs.keepAudio(req.titleId, it) }
                // With or without audio description, for this title from now on (only where there's a choice of it).
                if (heard.any { it.described }) PlayerPrefs.keepDescribed(req.titleId, f.roleFlags and C.ROLE_FLAG_DESCRIBES_VIDEO != 0 || app.stremiolite.SoundPick.describes(f.label.orEmpty()))
                ui.ver++
            }
        }
        if (app.stremiolite.SoundPick.only(heard) && Playback.canPass()) sound += PRow.Pick("try a stream without audio description", false) { passOn() }
        val subs = mutableListOf<PRow>()
        subs += PRow.Head("Subtitles")
        val textOff = params.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT) || groups.none { it.type == C.TRACK_TYPE_TEXT && it.isSelected }
        subs += PRow.Pick("off", textOff) {
            p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build()
            PlayerPrefs.keepText(req.titleId, "off")
            ui.ver++
        }
        groups.filter { it.type == C.TRACK_TYPE_TEXT }.forEach { g ->
            for (i in 0 until g.length) if (g.isTrackSupported(i)) subs += PRow.Pick(trackName(g.getTrackFormat(i), C.TRACK_TYPE_TEXT), !textOff && g.isTrackSelected(i)) {
                p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                    .setOverrideForType(TrackSelectionOverride(g.mediaTrackGroup, i)).build()
                g.getTrackFormat(i).language?.let { PlayerPrefs.keepText(req.titleId, it) }
                ui.ver++
            }
        }
        val look = mutableListOf<PRow>()
        look += PRow.Head("Subtitle look")
        look += PRow.Step("size", PlayerPrefs.SIZES.getOrElse(PlayerPrefs.subSize) { PlayerPrefs.SIZES[1] }.second,
            { PlayerPrefs.subSize = (PlayerPrefs.subSize - 1).coerceAtLeast(0); styleSubs(); ui.ver++ },
            { PlayerPrefs.subSize = (PlayerPrefs.subSize + 1).coerceAtMost(PlayerPrefs.SIZES.lastIndex); styleSubs(); ui.ver++ })
        look += PRow.Step("height", if (PlayerPrefs.subRaise == 0) "lowest" else "+${PlayerPrefs.subRaise}",
            { PlayerPrefs.subRaise = (PlayerPrefs.subRaise - 1).coerceAtLeast(0); styleSubs(); ui.ver++ },
            { PlayerPrefs.subRaise = (PlayerPrefs.subRaise + 1).coerceAtMost(6); styleSubs(); ui.ver++ })
        if (req.subs.isNotEmpty()) {
            // Asked as what you see: are they early or late? ▶ "late" brings them in sooner, ◀ "early" later.
            val d = ui.delay
            val by = String.format(java.util.Locale.UK, "%.2f s", kotlin.math.abs(d) / 1000f)
            val shown = when { d == 0L -> "‹ early · late ›"; d < 0 -> "were late: $by sooner"; else -> "were early: $by later" }
            look += PRow.Step("subtitles out of time?", shown, { setDelay(ui.delay + 250) }, { setDelay(ui.delay - 250) })
        }
        val pic = mutableListOf<PRow>()
        pic += PRow.Head("Picture")
        pic += PRow.Step("size", PlayerPrefs.FITS.getOrElse(PlayerPrefs.fit) { PlayerPrefs.FITS[0] }.second,
            { setFit((PlayerPrefs.fit - 1 + PlayerPrefs.FITS.size) % PlayerPrefs.FITS.size) }, { setFit((PlayerPrefs.fit + 1) % PlayerPrefs.FITS.size) })
        val si = PlayerPrefs.SPEEDS.indexOf(ui.speed).let { if (it < 0) 1 else it }
        pic += PRow.Step("speed", if (ui.speed == 1f) "normal" else "${ui.speed}×",
            { setSpeed(PlayerPrefs.SPEEDS[(si - 1).coerceAtLeast(0)]) }, { setSpeed(PlayerPrefs.SPEEDS[(si + 1).coerceAtMost(PlayerPrefs.SPEEDS.lastIndex)]) })
        pic += PRow.Step("previews while moving", if (PlayerPrefs.previews) "on" else "off",
            { flipPreviews() }, { flipPreviews() })
        // What stays, dimmed, when the controls fade (also Down on the stick, a tap on the times on a phone).
        pic += PRow.Step("times kept on screen", CORNER_WORDS[ui.corner.coerceIn(0, 3)],
            { setCorner(when (ui.corner) { 0 -> 1; 1 -> 2; 2 -> 3; else -> 0 }) }, { flipRing() })
        // Moments: yours in this film or episode, and saving one here.
        out += PRow.Head("Moments")
        out += PRow.Pick("save this moment (" + PlayClock.of(p.currentPosition.coerceAtLeast(0)) + ")", false) { addMoment(); ui.ver++ }
        ui.moments.forEach { m -> out += PRow.Pick(PlayClock.of(m.at) + "  ·  saved " + MomentsModel.day(m.day), false) { jumpTo(m.at) } }
        if (ui.moments.isNotEmpty()) out += PRow.Pick("clear these moments", false) { MomentsModel.clear(req.videoId); ui.moments = emptyList(); ui.ver++ }
        // Places you've been: where you jumped away from lately.
        if (ui.places.isNotEmpty()) {
            out += PRow.Head("Places you've been")
            val t = System.currentTimeMillis()
            ui.places.forEach { (at, w) ->
                val ago = ((t - w) / 60_000).let { if (it < 1) "just now" else "$it min ago" }
                out += PRow.Pick(PlayClock.of(at) + "  ·  " + ago, false) { jumpTo(at) }
            }
        }
        // The file's own chapters, the one playing marked.
        if (ui.chapters.isNotEmpty()) {
            out += PRow.Head("Chapters")
            val now = p.currentPosition
            val playing = ui.chapters.indexOfLast { it.at <= now }
            ui.chapters.forEachIndexed { i, c ->
                out += PRow.Pick((c.name.ifBlank { "Chapter ${i + 1}" }) + "  ·  " + PlayClock.of(c.at), i == playing) { jumpTo(c.at) }
            }
        }
        // On screen: each time and count, shown or not (Down / a tap still sets what stays when the controls fade).
        out += PRow.Head("On screen")
        // Each one on (with the controls), on and kept dimmed when they fade, or off.
        val DIMS = listOf(20, 30, 40, 50, 60, 70, 80, 90, 100)
        fun moveDim(by: Int) { val i = DIMS.indexOfFirst { it >= ui.dim }.let { if (it < 0) DIMS.lastIndex else it }; ui.dim = DIMS[(i + by).coerceIn(0, DIMS.lastIndex)]; PlayerPrefs.dim = ui.dim; ui.ver++ }
        out += PRow.Step("kept times' brightness", "${ui.dim}%", { moveDim(-1) }, { moveDim(1) })
        OnScreen.ALL.forEach { (k, name) ->
            val fades = k != OnScreen.PREVIEWS
            val now = when { k in ui.hidden -> "off"; fades && k in ui.kept -> "on, kept dimmed"; else -> "on" }
            fun set(to: String) {
                ui.hidden = if (to == "off") ui.hidden + k else ui.hidden - k
                ui.kept = if (to == "kept") ui.kept + k else ui.kept - k
                PlayerPrefs.hidden = ui.hidden; PlayerPrefs.kept = ui.kept; ui.ver++
            }
            val order = if (k == OnScreen.BAR) listOf("on", "kept") else if (fades) listOf("on", "kept", "off") else listOf("on", "off")
            val i = order.indexOf(when (now) { "off" -> "off"; "on" -> "on"; else -> "kept" })
            out += PRow.Step(name, now, { set(order[(i - 1 + order.size) % order.size]) }, { set(order[(i + 1) % order.size]) })
        }
        out += pic; out += look; out += sound; out += subs
        // The list can change under you (subtitles reloaded after a timing change drop the track rows for a
        // moment): the row you're on stays the one you're on, found again by its section and name.
        var head = ""
        val keys = out.map { r -> when (r) { is PRow.Head -> { head = r.text; "#" + r.text }; is PRow.Pick -> head + "/" + r.text; is PRow.Step -> head + "/" + r.text } }
        lastKeys?.let { was -> if (was != keys) { val want = was.getOrNull(ui.at); val j = if (want == null) -1 else keys.indexOf(want); if (j >= 0 && j != ui.at) ui.at = j } }
        lastKeys = keys
        return out
    }

    private fun flipPreviews() { PlayerPrefs.previews = !PlayerPrefs.previews; if (PlayerPrefs.previews) startStrip() else stopStrip(); ui.ver++ }
    private fun setFit(i: Int) {
        PlayerPrefs.fit = i; view?.resizeMode = PlayerPrefs.FITS[i].first; ui.ver++
        val v = player?.videoSize
        DebugLog.add("Player: picture ${PlayerPrefs.FITS[i].second}" + (v?.let { " (film ${it.width}×${it.height}, screen ${view?.width}×${view?.height})" } ?: ""))
    }
    private fun setSpeed(s: Float) { ui.speed = s; player?.setPlaybackSpeed(s); DebugLog.add("Player: speed $s×"); ui.ver++ }

    /** The player again, from where it is, with the sound decoded here so the speed can change. */
    private fun decodeForSpeed() {
        val old = player ?: return
        if (decodeHere) return
        decodeHere = true
        val at = old.currentPosition
        val playing = old.playWhenReady
        val choice = old.trackSelectionParameters
        old.release()
        val p = build(req, at)
        p.trackSelectionParameters = choice
        p.playWhenReady = playing
        p.setPlaybackSpeed(ui.speed)
        player = p
        view?.player = p
        if (ui.delay != 0L) setDelay(ui.delay)
        DebugLog.add("Player: speed ${ui.speed}×: the sound was going out untouched (passthrough), so it's decoded here now")
        ui.note = "sound decoded here so the speed can change"
        main.postDelayed({ if (ui.note.startsWith("sound decoded")) ui.note = "" }, 3_000)
    }

    // Subtitle timing: the add-on subtitle files are rewritten with every time moved, and reloaded
    // where the film is (a moment after the last press). The file's own subtitles keep their timing.
    private val originals = java.util.concurrent.ConcurrentHashMap<String, String>()
    private var shiftRun = 0
    private fun setDelay(ms: Long) {
        ui.delay = ms.coerceIn(-10_000, 10_000)
        ui.ver++
        val mine = ++shiftRun
        main.postDelayed({ if (mine == shiftRun) applyDelay(ui.delay, mine) }, 900)
    }

    private fun applyDelay(ms: Long, mine: Int) {
        val dir = java.io.File(cacheDir, "subtitles").apply { mkdirs() }
        app.stremiolite.Platform.async.background({
            req.subs.mapIndexed { i, s ->
                val text = originals.getOrPut(s.url) { runCatching { java.io.File(Uri.parse(s.url).path!!).readText() }.getOrDefault("") }
                if (text.isEmpty()) s else {
                    val f = java.io.File(dir, "shift$mine.$i." + (Uri.parse(s.url).lastPathSegment ?: "sub.srt")).apply { writeText(OwnPlayer.shift(text, ms)) }
                    OwnPlayer.Sub(Uri.fromFile(f).toString(), s.lang, s.label, s.mime)
                }
            }
        }) { r ->
            val subs = r.getOrNull() ?: return@background
            val p = player ?: return@background
            if (mine != shiftRun) return@background
            p.setMediaItem(item(subs), p.currentPosition)
            p.prepare()
            DebugLog.add("Player: subtitle timing $ms ms")
        }
    }

    // ── Seek previews ────────────────────────────────────────────────────
    // A strip of small pictures across the whole film, so moving shows the nearest one at once.
    // Made from the file's own key frames where it can be ([KeyPreviews]: an MKV's index, one small
    // read per picture, kept on the device); otherwise by a second, silent copy of this player
    // (paused, key picture to key picture, into a hidden surface). Not for 4K on a TV (a second 4K
    // decoder can upset the film's own); on mobile data a heavy film only where you move.

    private var strip: Array<ByteArray?> = emptyArray()
    private var stripStep = 0L
    private val none = ByteArray(0)
    private val shown = android.util.LruCache<Int, ImageBitmap>(24)
    private var keys: KeyPreviews? = null
    private var keyFailed = false
    private var stripOn = false
    private var stripDone = false
    private var lastFocus = -1L

    private fun previewsAllowed() = PlayerPrefs.previews && !(tv && (player?.videoSize?.height ?: 0) > 1100)

    private fun metered(): Boolean {
        if (tv) return false
        val cm = getSystemService(CONNECTIVITY_SERVICE) as? android.net.ConnectivityManager ?: return false
        return cm.isActiveNetworkMetered
    }

    /** Previews made ahead (the next episode's) wait while this one loads or makes its own. */
    private fun aheadWaits() {
        val ownGoing = stripOn && !stripDone && !(ui.of > 0 && ui.made >= ui.of)
        PreviewPrefetch.playerBusy = ui.loading || ownGoing || reconnecting || tv
    }

    private fun counted() {
        ui.made = strip.count { it != null }; ui.of = strip.size
        aheadWaits()
        // All tried and not one picture: none for this film.
        if (ui.of > 0 && ui.made == ui.of && ui.pvNote.isEmpty() && strip.none { it != null && it.isNotEmpty() }) ui.pvNote = "no previews for this one"
    }

    private fun place(i: Int, jpg: ByteArray?) {
        if (i !in strip.indices) return
        strip[i] = jpg ?: none
        shown.remove(i)
        counted()
        showThumb()
    }

    /** Starts (or carries on) the strip once the film's length is known. */
    private fun startStrip() {
        val dur = player?.duration?.takeIf { it > 0 } ?: return
        if (PlayerPrefs.previews && !previewsAllowed()) ui.pvNote = "no previews for 4K here"
        if (stripOn || stripDone || reconnecting || !previewsAllowed()) return
        stripOn = true
        aheadWaits()
        if (!keyFailed) startKeys(dur) else startGrab(dur)
    }

    private fun startKeys(dur: Long) {
        val k = KeyPreviews(
            url = req.url, ua = app.stremiolite.Http.userAgent, durMs = dur, tv = tv,
            key = req.videoId.ifEmpty { req.url.hashCode().toString() },
            cacheRoot = java.io.File(cacheDir, "previews").apply { mkdirs() },
            metered = { metered() }, main = main,
            ready = { step, n -> if (strip.size != n || stripStep != step) { strip = arrayOfNulls(n); stripStep = step; shown.evictAll() }; counted() },
            put = { i, jpg -> place(i, jpg) },
            failed = { why ->
                DebugLog.add("Player: previews: not from the file itself ($why): the player's way")
                keys = null; keyFailed = true; stripOn = false; startStrip()
            },
            broken = { why ->
                DebugLog.add("Player: previews: the file's own way stopped ($why): the player's way for the rest")
                keys = null; keyFailed = true; stripOn = false; startStrip()
            },
            log = { m -> main.post { DebugLog.add("Player: $m") } },
            onlyMoving = { main.post { ui.pvNote = "previews where you move (mobile data)" } },
        )
        keys = k
        k.pos = ui.pos
        k.start()
    }

    // The player's way (any file, a little slower): a second, silent copy, its pictures into a hidden surface.
    private var grab: ExoPlayer? = null
    private var grabView: android.view.TextureView? = null
    private var grabOrder = IntArray(0)
    private var grabOrderAt = 0
    private var wanted = -1
    private var grabAt = -1
    private var grabSeq = 0
    private var grabTries = 0
    private var grabMisses = 0
    private var lastSig = 0L
    private var grabMade = 0
    private var grabStarted = 0L

    private fun startGrab(dur: Long) {
        if (grabView == null) { stripOn = false; return }
        if (metered() && !PreviewData.mobile) { DebugLog.add("Player: previews: not on mobile data for this file"); ui.pvNote = "no previews on mobile data"; stripOn = false; stripDone = true; return }
        if (strip.isEmpty()) { stripStep = maxOf(10_000L, dur / 200); strip = arrayOfNulls((dur / stripStep).toInt() + 1); counted() }
        val n = strip.size
        val seen = BooleanArray(n)
        val o = ArrayList<Int>(n)
        for (gap in intArrayOf(8, 4, 2, 1)) for (i in 0 until n step gap) if (!seen[i]) { seen[i] = true; o += i }
        grabOrder = o.toIntArray(); grabOrderAt = 0
        grabStarted = System.currentTimeMillis()
        if (grab == null) grab = buildGrab()
        nextGrab()
    }

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    private fun buildGrab(): ExoPlayer {
        val http = androidx.media3.datasource.DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(15_000).setReadTimeoutMs(20_000)
            .setUserAgent(app.stremiolite.Http.userAgent)
        val g = ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(androidx.media3.datasource.DefaultDataSource.Factory(this, http)))
            .setLoadControl(androidx.media3.exoplayer.DefaultLoadControl.Builder().setBufferDurationsMs(1_000, 2_000, 250, 250).build())
            .build()
        g.trackSelectionParameters = g.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true).setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build()
        g.setSeekParameters(androidx.media3.exoplayer.SeekParameters.CLOSEST_SYNC)
        g.volume = 0f
        g.playWhenReady = false
        g.setVideoTextureView(grabView)
        g.addListener(object : Player.Listener {
            override fun onRenderedFirstFrame() { frameIn() }
            override fun onPlaybackStateChanged(state: Int) { if (state == Player.STATE_READY) frameIn() }
            override fun onPlayerError(e: PlaybackException) {
                grabMisses++
                if (grabAt >= 0) place(grabAt, null)
                grabAt = -1
                if (grabMisses >= 6) {
                    DebugLog.add("Player: previews: stopped (${e.errorCodeName})")
                    ui.pvNote = if (grabMade == 0) "no previews for this one" else "previews stopped part way"
                    endGrab(); return
                }
                main.postDelayed({ if (stripOn) { g.prepare(); nextGrab() } }, 3_000)
            }
        })
        g.setMediaItem(MediaItem.fromUri(req.url))
        g.prepare()
        return g
    }

    private fun nextGrab() {
        if (!stripOn || keys != null) return
        val g = grab ?: return
        if (ui.loading && wanted < 0) { main.postDelayed({ nextGrab() }, 1_000); return }
        val n = strip.size
        val w = wanted
        var i = if (w >= 0) (0..6).flatMap { listOf(w + it, w - it) }.firstOrNull { it in 0 until n && strip[it] == null } else null
        if (i == null) {
            wanted = -1
            while (grabOrderAt < grabOrder.size && strip[grabOrder[grabOrderAt]] != null) grabOrderAt++
            i = grabOrder.getOrNull(grabOrderAt)
        }
        if (i == null) { endGrab(); return }
        grabAt = i
        grabTries = 0
        val seq = ++grabSeq
        g.seekTo(i * stripStep)
        main.postDelayed({ if (seq == grabSeq && grabAt == i) { place(i, null); grabAt = -1; nextGrab() } }, 10_000)
    }

    private fun frameIn() { val seq = grabSeq; main.postDelayed({ take(seq) }, 120) }

    private fun take(seq: Int) {
        if (seq != grabSeq || grabAt < 0) return
        val at = grabAt
        val b = runCatching { grabView?.getBitmap(256, 144) }.getOrNull()
        val sig = b?.let { signature(it) } ?: 0L
        if ((b == null || sig == lastSig) && ++grabTries < 4) { main.postDelayed({ take(seq) }, 200); return }
        val jpg = if (b != null && sig != lastSig && !blank(b)) {
            lastSig = sig; grabMade++
            java.io.ByteArrayOutputStream().also { o -> b.compress(android.graphics.Bitmap.CompressFormat.JPEG, 72, o) }.toByteArray()
        } else null
        grabAt = -1
        place(at, jpg)
        main.postDelayed({ nextGrab() }, if (wanted >= 0) 0 else if (ui.playing) 250 else 60)
    }

    private fun signature(b: android.graphics.Bitmap): Long {
        var h = 17L
        for (y in 1..5) for (x in 1..5) h = h * 31 + b.getPixel(b.width * x / 6, b.height * y / 6)
        return h
    }

    private fun endGrab() {
        stripOn = false
        stripDone = true
        aheadWaits()
        DebugLog.add("Player: previews: $grabMade pictures in ${(System.currentTimeMillis() - grabStarted) / 1000} s (the player's way)")
        grab?.release(); grab = null
    }

    /** Paused (the app in the background, previews switched off): both ways let go. */
    private fun stopStrip() {
        stripOn = false
        keys?.stop(); keys = null
        grabSeq++
        grabAt = -1
        grab?.release(); grab = null
    }

    /** Where it's moving to now: the nearest picture there is, at once, and that spot made next. */
    private fun preview(ms: Long) {
        if (!previewsAllowed()) return
        if (!stripOn && !stripDone) startStrip()
        val d = if (lastFocus < 0) 0 else java.lang.Long.signum(ms - lastFocus)
        lastFocus = ms
        keys?.let { it.dir = d; it.focus = ms }
        if (stripStep > 0 && strip.isNotEmpty()) wanted = (ms / stripStep).toInt().coerceIn(0, strip.size - 1)
        showThumb()
    }

    /** All but black (a decoder that couldn't, rather than a dark scene: those still have some light). */
    private fun blank(b: android.graphics.Bitmap): Boolean {
        var top = 0
        for (y in 1..7) for (x in 1..7) {
            val c = b.getPixel(b.width * x / 8, b.height * y / 8)
            val l = (android.graphics.Color.red(c) * 3 + android.graphics.Color.green(c) * 6 + android.graphics.Color.blue(c)) / 10
            if (l > top) top = l
        }
        return top < 12
    }

    private fun showThumb() {
        val t = ui.target ?: return
        if (strip.isEmpty() || stripStep <= 0) return
        val c = (t / stripStep).toInt().coerceIn(0, strip.size - 1)
        for (d in 0..12) for (i in intArrayOf(c - d, c + d)) {
            val jpg = strip.getOrNull(i) ?: continue
            if (jpg.isEmpty()) continue
            val img = shown.get(i) ?: android.graphics.BitmapFactory.decodeByteArray(jpg, 0, jpg.size)?.asImageBitmap()?.also { shown.put(i, it) } ?: continue
            ui.thumb = img
            return
        }
    }

    // ── Picture-in-picture (a phone) ─────────────────────────────────────

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (!tv && ui.playing && android.os.Build.VERSION.SDK_INT >= 26 &&
            packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)) {
            runCatching { enterPictureInPictureMode(android.app.PictureInPictureParams.Builder().setAspectRatio(android.util.Rational(16, 9)).build()) }
        }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        ui.pip = isInPictureInPictureMode
        if (isInPictureInPictureMode) { ui.visible = false; ui.panel = false }
    }

    override fun onStop() {
        super.onStop()
        buttons?.on(false)
        // The small window closed: the player closes too. Home or another app otherwise: paused where it is.
        if (ui.pip) { close(); return }
        player?.pause()
        // The sleep timer stopped it, and nobody had touched anything for 10 minutes: you'd likely nodded off,
        // so it carries on from where you last touched the remote (a little before).
        if (dozeAt == null && app.stremiolite.Sleep.stoppedSince(opened) && System.currentTimeMillis() - lastTouchAt > 10 * 60_000) {
            val at = (lastTouchPos - 30_000).coerceAtLeast(0)
            dozeAt = at
            player?.seekTo(at)
            DebugLog.add("Player: sleep timer: carrying on from ${PlayClock.of(at)}, where the remote was last touched")
            Playback.note("Sleep timer: you'll carry on from ${PlayClock.of(at)}, where you last touched the remote")
        }
        stopStrip()
        keepResult()
        if (!isFinishing) keepPlace(leaving = true)
    }

    /** Taps on headphones: play or pause; two or three (next, previous) move 10 seconds. */
    private var buttons: app.stremiolite.MediaButtons? = null
    private fun tapped(code: Int) {
        val p = player ?: return
        when (code) {
            KeyEvent.KEYCODE_MEDIA_PLAY -> { p.play(); show() }
            KeyEvent.KEYCODE_MEDIA_PAUSE -> { p.pause(); show() }
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_HEADSETHOOK -> togglePause()
            KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> scrub(10_000)
            KeyEvent.KEYCODE_MEDIA_PREVIOUS, KeyEvent.KEYCODE_MEDIA_REWIND -> scrub(-10_000)
        }
    }

    override fun onStart() {
        super.onStart()
        if (buttons == null) buttons = app.stremiolite.MediaButtons(this, OwnPlayer.request?.title.orEmpty()) { tapped(it) }
        buttons?.on(true)
        player?.let { buttons?.state(it.playWhenReady, it.currentPosition, ui.speed) }
        if (started) main.postDelayed({ startStrip() }, 3_000)
    }

    override fun onDestroy() {
        app.stremiolite.PlayPlace.playing = false
        PreviewPrefetch.playerBusy = false
        buttons?.release(); buttons = null
        main.removeCallbacksAndMessages(null)
        player?.release()
        player = null
        stopStrip()
        if (OwnPlayer.request != null && isFinishing) OwnPlayer.request = null
        super.onDestroy()
    }

    // ── The screen ───────────────────────────────────────────────────────

    @Composable
    private fun PlayerScreen(view: PlayerView, r: OwnPlayer.Request) {
        val amber = Color(0xFFF2B53F)
        val white = Ink.onScrim
        val side = if (tv) 48.dp else 20.dp
        val top = if (tv) 28.dp else 16.dp
        Box(Modifier.fillMaxSize().background(Color.Black)
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { if (ui.panel) ui.panel = false else if (ui.visible) ui.visible = false else show() },
                    onDoubleTap = { o -> scrub(if (o.x < size.width / 2) -10_000 else 10_000) },
                    onLongPress = { if (!ui.panel) addMoment() },
                )
            }
            .then(if (tv) Modifier else Modifier.pointerInput(Unit) {
                // Up and down: the volume on the right, the brightness on the left. Not from the very top
                // (the phone's own pull-down) or the bottom (the bar), nor with the panel open.
                var on = false
                var from = 0f
                detectVerticalDragGestures(
                    onDragStart = { o ->
                        on = !ui.panel && o.y > size.height * 0.12f && o.y < size.height * 0.78f
                        if (on) { from = o.y; swipeBegin(right = o.x > size.width / 2) }
                    },
                    onDragEnd = { if (on) swipeEnd(); on = false },
                    onDragCancel = { if (on) swipeEnd(); on = false },
                ) { change, _ ->
                    if (on) { change.consume(); swipeMove((from - change.position.y) / (size.height * 0.8f)) }
                }
            })) {
            // The previews' hidden surface: a dot under the film's own picture, never seen.
            grabView?.let { gv -> AndroidView({ gv }, Modifier.align(Alignment.Center).size(2.dp)) }
            AndroidView({ view }, Modifier.fillMaxSize())
            if (ui.pip) return@Box
            val cover by androidx.compose.animation.core.animateFloatAsState(if (ui.shown) 0f else 1f,
                androidx.compose.animation.core.tween(1_000), label = "cover")
            if (cover > 0.001f) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = cover)))
            if (ui.loading) Text(if (started) "buffering…" else "loading…", fontFamily = Mono, fontSize = T.meta, color = white,
                modifier = Modifier.align(Alignment.Center).clip(RoundedCornerShape(6.dp)).background(Ink.scrim).padding(horizontal = 12.dp, vertical = 6.dp))
            AnimatedVisibility(ui.visible, Modifier.fillMaxSize(), enter = fadeIn(Motion.fade(180)), exit = fadeOut(Motion.fade(260))) {
                Box(Modifier.fillMaxSize()) {
                    // Top: what's playing, and the time it'll end.
                    Box(Modifier.fillMaxWidth().height(140.dp).background(Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.75f), 1f to Color.Transparent)))
                    Row(Modifier.fillMaxWidth().padding(horizontal = side, vertical = top), verticalAlignment = Alignment.Top) {
                        if (!tv) Box(Modifier.size(40.dp).clip(RoundedCornerShape(50)).clickable { close() }, contentAlignment = Alignment.Center) {
                            Glyph(androidx.compose.material.icons.Icons.AutoMirrored.Outlined.ArrowBack, white, IconSize.big)
                        }
                        if (!tv) Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            // The title, and beside it the rating and age rating.
                            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                Text(r.title, Modifier.weight(1f, fill = false).alignByBaseline(), fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.heading, color = white, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (r.facts.isNotEmpty()) Text(r.facts, Modifier.alignByBaseline(), fontFamily = Mono, fontSize = T.meta, color = white.copy(alpha = 0.75f), maxLines = 1)
                            }
                            if (r.line.isNotEmpty()) Text(r.line, fontFamily = Mono, fontSize = T.meta, color = white.copy(alpha = 0.75f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            // Seek previews: a quiet count while they're made, a tick when they're all there, or why there aren't any.
                            if (ui.dur > 0 && OnScreen.PREVIEWS !in ui.hidden) previewLine()?.let { Text(it, fontFamily = Mono, fontSize = T.small, color = white.copy(alpha = 0.5f)) }
                        }
                        // The top right corner: the times, the previews line under them, and (a phone) the settings under that.
                        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            if (ui.dur > 0) Ends(white, amber)
                            if (ui.dur > 0) RemindEnds(white)
                            // The settings button's icon lines up with the times' right edge.
                            if (!tv) Box(Modifier.offset(x = 8.dp).size(40.dp).clip(RoundedCornerShape(50)).clickable { openPanel() }, contentAlignment = Alignment.Center) {
                                Glyph(androidx.compose.material.icons.Icons.Outlined.Tune, white, IconSize.big)
                            }
                        }
                    }
                    // Middle (a phone): pause and play.
                    if (!tv) Box(Modifier.align(Alignment.Center).size(72.dp).clip(RoundedCornerShape(50)).background(Ink.scrim).clickable { togglePause() },
                        contentAlignment = Alignment.Center) {
                        Glyph(if (ui.playing) androidx.compose.material.icons.Icons.Outlined.Pause else androidx.compose.material.icons.Icons.Outlined.PlayArrow, white, 36.dp)
                    }
                }
            }
            // Bottom: the bar and the times. Faded with the controls, except time left when it's kept on (Down on a TV,
            // a tap on it on a phone): that only dims, like a light turned down, and comes back up with them.
            val shownA by androidx.compose.animation.core.animateFloatAsState(if (ui.visible) 1f else 0f,
                if (ui.visible) Motion.fade(180) else Motion.fade(260), label = "bar")
            val keepOk = ui.dur > 0 && !ui.panel
            val dimF = ui.dim / 100f
            // Each time's own brightness: with the controls, or dimmed when it's kept on.
            fun a(k: String) = maxOf(shownA, if (keepOk && k in ui.kept) dimF else 0f)
            if (shownA > 0f || (keepOk && ui.kept.any { it in OnScreen.BOTTOM })) {
                Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(190.dp).alpha(shownA)
                    .background(Brush.verticalGradient(0f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.8f))))
                Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = side, vertical = if (tv) 32.dp else 18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    val at = ui.target ?: ui.pos
                    // Only the times stay while it's dimmed (nothing to catch a touch); the row keeps its place at the bottom.
                    if (shownA > 0f) Column(Modifier.alpha(shownA), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (ui.note.isNotEmpty()) Text(ui.note, fontFamily = Mono, fontSize = T.meta, color = amber)
                        if (tv && !ui.choosing && !ui.playing && ui.target == null) Text("paused", fontFamily = Mono, fontSize = T.meta, color = amber)
                    }
                    // The bar, kept on: as the controls fade it slides down past the times, to lie beneath them.
                    val barKept = keepOk && OnScreen.BAR in ui.kept
                    val down by androidx.compose.animation.core.animateFloatAsState(if (barKept && !ui.visible) 1f else 0f, Motion.glide(420), label = "barDown")
                    var rowH by remember { mutableStateOf(0) }
                    if (shownA > 0f || barKept) Box(Modifier.graphicsLayer {
                        alpha = a(OnScreen.BAR)
                        translationY = down * (rowH + ((if (tv) 9 else 18) + 16).dp.toPx())
                    }) { SeekBar(at, ui.dur, ui.buffered, moving = ui.target != null, amber = amber, shown = shownA) }
                    val hid = ui.hidden
                    Row(Modifier.onSizeChanged { rowH = it.height }.graphicsLayer { translationY = -down * 4.dp.toPx() }, verticalAlignment = Alignment.Bottom) {
                        // Left: where it resumed from (above), then where it is and the length beside it.
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            if (ui.from >= 0 && OnScreen.FROM !in hid) FadingClock(PlayClock.of(ui.from), a(OnScreen.FROM), shownA, white)
                            Row {
                                // Its seconds tuck away as the controls fade, as time left's do; kept on, the rest stays dimmed.
                                if (OnScreen.AT !in hid) FadingClock(PlayClock.of(at), a(OnScreen.AT), shownA, white, amber)
                                if (ui.dur > 0 && OnScreen.LENGTH !in hid) {
                                    if (OnScreen.AT !in hid) Text("  ·  ", Modifier.alpha(a(OnScreen.LENGTH)), fontFamily = Mono, fontSize = T.label, color = white.copy(alpha = 0.75f))
                                    FadingClock(PlayClock.of(ui.dur), a(OnScreen.LENGTH), shownA, white)
                                }
                            }
                        }
                        Spacer(Modifier.weight(1f))
                        // Right, one above the other, each with its sign after it and its seconds fading as the
                        // controls do: the reminder counting down, this sitting's count from zero, and time left.
                        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            if (ui.remindEnd >= 0 && OnScreen.REMIND !in hid) Row(verticalAlignment = Alignment.CenterVertically) {
                                // How long it was set for slides out beside it with the controls, and tucks away as they fade.
                                Text(PlayClock.of(ui.remindAfter * 60_000L) + "   ", Modifier.alpha(shownA).clipToBounds().layout { m, c ->
                                    val p = m.measure(c.copy(minWidth = 0))
                                    val w = (p.width * shownA).toInt()
                                    layout(w, p.height) { p.place(w - p.width, 0) }
                                }, fontFamily = Mono, fontSize = T.label, color = white.copy(alpha = 0.45f), maxLines = 1, softWrap = false)
                                FadingClock(PlayClock.of((ui.remindEnd - ui.watched).coerceAtLeast(0)), a(OnScreen.REMIND), shownA, white)
                                Spacer(Modifier.width(6.dp))
                                Box(Modifier.alpha(a(OnScreen.REMIND)).size(12.dp), contentAlignment = Alignment.Center) {
                                    Glyph(androidx.compose.material.icons.Icons.Outlined.Alarm, white.copy(alpha = 0.8f), 12.dp)
                                }
                            }
                            if (ui.from >= 0 && OnScreen.SITTING !in hid) Row(verticalAlignment = Alignment.CenterVertically) {
                                FadingClock(PlayClock.of(ui.watched), a(OnScreen.SITTING), shownA, white)
                                Spacer(Modifier.width(6.dp))
                                Box(Modifier.alpha(a(OnScreen.SITTING)).size(12.dp), contentAlignment = Alignment.Center) {
                                    Glyph(androidx.compose.material.icons.Icons.Outlined.History, white.copy(alpha = 0.8f), 12.dp)
                                }
                            }
                            // Time left with its filling circle (a tap on a phone keeps it on).
                            if (ui.dur > 0 && OnScreen.LEFT !in hid) Row(Modifier.then(if (tv || !ui.visible && OnScreen.LEFT !in ui.kept) Modifier else Modifier.clickable { flipRing() }), verticalAlignment = Alignment.CenterVertically) {
                                FadingClock("-" + PlayClock.of(((ui.dur / 1000 - at / 1000) * 1000).coerceAtLeast(0)), a(OnScreen.LEFT), shownA, white)
                                Spacer(Modifier.width(6.dp))
                                Box(Modifier.alpha(a(OnScreen.LEFT))) { Pie(white, 1f - leftFrac(at)) }
                            }
                        }
                    }
                }
            }
            // Kept on with the end time or everything: those times stay top right, dimmed, where they were,
            // as the controls fade (the end time; with "all", the time now and half way too).
            if (keepOk && ui.kept.any { it in OnScreen.TOP } && shownA < 1f) Box(
                Modifier.align(Alignment.TopEnd).padding(top = top, end = side)
                    .alpha((1f - shownA) * dimF).then(if (tv) Modifier else Modifier.clickable { flipRing() })) {
                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Ends(white, amber, showNow = OnScreen.NOW in ui.kept, showHalf = OnScreen.HALF in ui.kept, showEnd = OnScreen.END in ui.kept)
                    if (OnScreen.REMIND_AT in ui.kept) RemindEnds(white)
                }
            }
            // The reminder: a soft note at the top, fading in and out by itself.
            AnimatedVisibility(ui.reminding.isNotEmpty(), Modifier.align(Alignment.TopCenter).padding(top = top),
                enter = fadeIn(Motion.fade(600)), exit = fadeOut(Motion.fade(1200))) {
                // A slow blink (about one a second and a half) so it catches the eye without startling.
                val blink by androidx.compose.animation.core.rememberInfiniteTransition(label = "remind").animateFloat(1f, 0.35f,
                    androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(1500), androidx.compose.animation.core.RepeatMode.Reverse), label = "blink")
                Text(ui.reminding, fontFamily = Mono, fontSize = T.meta, color = amber,
                    modifier = Modifier.alpha(blink).clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = 0.55f)).padding(horizontal = 14.dp, vertical = 6.dp))
            }
            // Just jumped a long way: a way back, bottom left (tap on a phone, Back on a TV).
            AnimatedVisibility(ui.undo != null && !ui.panel, Modifier.align(Alignment.BottomStart)
                .padding(start = side, bottom = if (ui.visible) 150.dp else 48.dp),
                enter = fadeIn(Motion.fade(180)), exit = fadeOut(Motion.fade(260))) {
                val was = ui.undo ?: 0L
                Row(Modifier.clip(RoundedCornerShape(50)).background(Ink.scrim).border(1.dp, amber.copy(alpha = 0.6f), RoundedCornerShape(50))
                    .clickable { goBack() }.padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Glyph(androidx.compose.material.icons.Icons.AutoMirrored.Outlined.Undo, amber, IconSize.inline)
                    Text("back to " + PlayClock.of(was) + if (tv) "  ·  Back" else "", fontFamily = Mono, fontSize = T.label, color = white)
                }
            }
            // A swipe's level: a slim bar at its side of the screen, with its icon and how much.
            AnimatedVisibility(ui.swipe.isNotEmpty(), Modifier.align(if (ui.swipe == "brightness") Alignment.CenterStart else Alignment.CenterEnd)
                .padding(horizontal = 36.dp), enter = fadeIn(Motion.fade(120)), exit = fadeOut(Motion.fade(260))) {
                Column(Modifier.clip(RoundedCornerShape(18.dp)).background(Ink.scrim).padding(horizontal = 10.dp, vertical = 14.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("${(ui.swipeLevel * 100).toInt()}", fontFamily = Mono, fontSize = T.small, color = white)
                    Box(Modifier.width(6.dp).height(120.dp).clip(RoundedCornerShape(50)).background(white.copy(alpha = 0.25f)), contentAlignment = Alignment.BottomCenter) {
                        Box(Modifier.fillMaxWidth().fillMaxHeight(ui.swipeLevel.coerceIn(0f, 1f)).clip(RoundedCornerShape(50)).background(amber))
                    }
                    Glyph(if (ui.swipe == "brightness") androidx.compose.material.icons.Icons.Outlined.LightMode
                        else androidx.compose.material.icons.Icons.Outlined.VolumeUp, white, IconSize.inline)
                }
            }
            // Skip intro / recap, bottom right, over everything but the panel.
            ui.skip?.let { s ->
                val word = if (s.kind == "recap") "recap" else "intro"
                Text(if (ui.skipAt > 0) "skipping $word…" else "Skip $word ›", fontFamily = Body, fontWeight = FontWeight.SemiBold, fontSize = T.body,
                    color = if (ui.skipAt > 0) white else Ink.onAmber,
                    modifier = Modifier.align(Alignment.BottomEnd).padding(end = side, bottom = if (ui.visible) 150.dp else if (ui.ring) 72.dp else 48.dp)
                        .clip(RoundedCornerShape(10.dp)).background(if (ui.skipAt > 0) Ink.scrim else amber).clickable { skipNow() }
                        .padding(horizontal = 18.dp, vertical = 12.dp))
            }
            // "Liked it?", bottom right (above Up next when both are there), then a moment's word once answered.
            val likeBottom = (if (ui.visible) 150.dp else if (ui.ring) 72.dp else 48.dp) + if (ui.next > 0 || ui.nextStill) 150.dp else 0.dp
            AnimatedVisibility(ui.like || ui.likeSaid.isNotEmpty(), Modifier.align(Alignment.BottomEnd).padding(end = side, bottom = likeBottom),
                enter = fadeIn(Motion.fade(220)), exit = fadeOut(Motion.fade(220))) {
                Column(Modifier.clip(RoundedCornerShape(14.dp)).background(Ink.scrim).border(1.dp, amber.copy(alpha = 0.5f), RoundedCornerShape(14.dp)).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (ui.likeSaid.isNotEmpty()) Text(ui.likeSaid + " ✓", fontFamily = Mono, fontSize = T.label, color = amber)
                    else {
                        Text("liked it?" + if (tv) "   ▲ like  ·  ▼ not for me" else "", fontFamily = Mono, fontSize = T.small, color = amber)
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            listOf(app.stremiolite.Likes.UP to androidx.compose.material.icons.Icons.Outlined.ThumbUp,
                                app.stremiolite.Likes.DOWN to androidx.compose.material.icons.Icons.Outlined.ThumbDown).forEach { (v, icon) ->
                                Row(Modifier.clip(RoundedCornerShape(8.dp)).border(1.dp, white.copy(alpha = 0.4f), RoundedCornerShape(8.dp))
                                    .clickable { answerLike(v) }.padding(horizontal = 14.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Glyph(icon, white, IconSize.inline)
                                    Text(if (v == app.stremiolite.Likes.UP) "Like" else "Not for me", fontFamily = Body, fontSize = T.label, color = white)
                                }
                            }
                        }
                    }
                }
            }
            // Before the credits: Next episode, no count (the credits' Up next still comes if not taken).
            if (ui.nextEarly && ui.next <= 0 && !ui.nextStill) Row(Modifier.align(Alignment.BottomEnd).padding(end = side, bottom = if (ui.visible) 150.dp else if (ui.ring) 72.dp else 48.dp)
                .clip(RoundedCornerShape(12.dp)).background(Ink.scrim).border(1.dp, amber.copy(alpha = 0.4f), RoundedCornerShape(12.dp))
                .clickable { DebugLog.add("Player: next episode before the credits"); goNext() }.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("next episode", fontFamily = Mono, fontSize = T.small, color = amber)
                Text(r.nextLabel ?: "", fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.label, color = white)
                Text(if (tv) "▼ play" else "▶ play", fontFamily = Mono, fontSize = T.small, color = white.copy(alpha = 0.7f))
            }
            // Up next, bottom right.
            if (ui.next > 0 || ui.nextStill) Column(Modifier.align(Alignment.BottomEnd).padding(end = side, bottom = if (ui.visible) 150.dp else if (ui.ring) 72.dp else 48.dp)
                .clip(RoundedCornerShape(14.dp)).background(Ink.scrim).border(1.dp, amber.copy(alpha = 0.5f), RoundedCornerShape(14.dp)).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("up next", fontFamily = Mono, fontSize = T.small, color = amber)
                Text((r.nextLabel ?: "") + if (ui.next > 0) "  ·  in ${ui.next}" else "", fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.title, color = white)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Play now", fontFamily = Body, fontWeight = FontWeight.SemiBold, fontSize = T.label, color = Ink.onAmber,
                        modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(amber).clickable { goNext() }.padding(horizontal = 14.dp, vertical = 8.dp))
                    Text("Watch the credits", fontFamily = Body, fontSize = T.label, color = white,
                        modifier = Modifier.clip(RoundedCornerShape(8.dp)).border(1.dp, white.copy(alpha = 0.4f), RoundedCornerShape(8.dp)).clickable { closeNext() }
                            .padding(horizontal = 14.dp, vertical = 8.dp))
                }
            }
            // The side panel.
            AnimatedVisibility(ui.panel, Modifier.align(Alignment.CenterEnd).fillMaxHeight(),
                enter = slideInHorizontally(Motion.glide(320)) { it } + fadeIn(Motion.fade(200)),
                exit = slideOutHorizontally(Motion.leave(260)) { it } + fadeOut(Motion.fade(160))) {
                Panel(amber, white)
            }
        }
    }

    /**
     * A count in the bottom right's style: dimmed, its seconds fade out where they stand and shrink,
     * so "-2:27" glides up to its sign (which never moves).
     */
    @Composable
    private fun FadingClock(text: String, leftA: Float, shownA: Float, white: Color, ink: Color = white.copy(alpha = 0.75f)) {
        val cut = text.lastIndexOf(':').let { if (it < 0) text.length else it }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(text.substring(0, cut), Modifier.alpha(leftA), fontFamily = Mono, fontSize = T.label, color = ink)
            if (cut < text.length) Text(text.substring(cut), Modifier.alpha(shownA).clipToBounds().layout { m, c ->
                val p = m.measure(c.copy(minWidth = 0))
                layout((p.width * shownA).toInt(), p.height) { p.place(0, 0) }
            }, fontFamily = Mono, fontSize = T.label, color = ink, maxLines = 1, softWrap = false)
        }
    }

    /** Under the end times: the clock time the reminder will go at, with its alarm sign. */
    @Composable
    private fun RemindEnds(white: Color) {
        if (ui.remindEnd < 0 || OnScreen.REMIND_AT in ui.hidden) return
        val at = System.currentTimeMillis() + ((ui.remindEnd - ui.watched).coerceAtLeast(0) / ui.speed).toLong()
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(java.text.SimpleDateFormat("HH:mm", java.util.Locale.UK).format(java.util.Date(at)), fontFamily = Mono, fontSize = T.meta, color = white.copy(alpha = 0.75f))
            Glyph(androidx.compose.material.icons.Icons.Outlined.Alarm, white.copy(alpha = 0.8f), 12.dp)
        }
    }

    /** The time now (the filling circle), when it's half watched (a half circle, before the half-way point) and when it ends (a full circle). */
    @Composable
    private fun Ends(white: Color, amber: Color, showNow: Boolean = true, showHalf: Boolean = true, showEnd: Boolean = true) {
        val fmt = java.text.SimpleDateFormat("HH:mm", java.util.Locale.UK)
        val now = System.currentTimeMillis()
        val end = now + ((ui.dur - ui.pos).coerceAtLeast(0) / ui.speed).toLong()
        val half = if (ui.pos < ui.dur / 2) now + ((ui.dur / 2 - ui.pos) / ui.speed).toLong() else null
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            // Now: the clock, with the circle filling as the film goes.
            // Each time with its circle after it.
            if (showNow && OnScreen.NOW !in ui.hidden) {
                Text(fmt.format(java.util.Date(now)), fontFamily = Mono, fontSize = T.meta, color = white.copy(alpha = 0.75f))
                Pie(white, 1f - leftFrac(ui.target ?: ui.pos))
                Spacer(Modifier.width(6.dp))
            }
            if (half != null && showHalf && OnScreen.HALF !in ui.hidden) {
                Text(fmt.format(java.util.Date(half)), fontFamily = Mono, fontSize = T.meta, color = white.copy(alpha = 0.75f))
                Circle(white, half = true)
                Spacer(Modifier.width(6.dp))
            }
            if (showEnd && OnScreen.END !in ui.hidden) {
                Text(fmt.format(java.util.Date(end)), fontFamily = Mono, fontSize = T.meta, color = white.copy(alpha = 0.75f))
                Circle(white, half = false)
            }
        }
    }

    /** How much of the film is left, 0 to 1. */
    private fun leftFrac(at: Long) = if (ui.dur > 0) ((ui.dur - at).coerceAtLeast(0).toFloat() / ui.dur).coerceIn(0f, 1f) else 0f

    /** The ◐ ● circles' look, filling clockwise from the top as it plays, so half way looks like ◑ ([frac]: how much is watched). */
    @Composable
    private fun Pie(c: Color, frac: Float) {
        androidx.compose.foundation.Canvas(Modifier.size(12.dp)) {
            val st = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.5.dp.toPx())
            drawCircle(c.copy(alpha = 0.8f), radius = size.minDimension / 2 - st.width / 2, style = st)
            if (frac > 0f) drawArc(c.copy(alpha = 0.8f), -90f, 360f * frac, useCenter = true)
        }
    }

    /** The previews line under the end times (null: nothing to say, or previews switched off). */
    private fun previewLine(): String? {
        if (!PlayerPrefs.previews) return null
        if (ui.pvNote.isNotEmpty()) return ui.pvNote
        if (ui.of <= 0) return null
        return if (ui.made < ui.of) "previews ${ui.made * 100 / ui.of}%" else "previews ✓"
    }

    @Composable
    private fun Circle(c: Color, half: Boolean) {
        androidx.compose.foundation.Canvas(Modifier.size(12.dp)) {
            val st = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.5.dp.toPx())
            drawCircle(c.copy(alpha = 0.8f), radius = size.minDimension / 2 - st.width / 2, style = st)
            if (half) drawArc(c.copy(alpha = 0.8f), -90f, 180f, useCenter = true)
            else drawCircle(c.copy(alpha = 0.8f))
        }
    }

    @Composable
    private fun Panel(amber: Color, white: Color) {
        @Suppress("UNUSED_VARIABLE") val v = ui.ver
        val list = rows()
        val state = rememberLazyListState()
        LaunchedEffect(ui.at) { state.animateScrollToItem((ui.at - 3).coerceAtLeast(0)) }
        LazyColumn(
            Modifier.width(if (tv) 420.dp else 340.dp).fillMaxHeight().background(Color(0xF20E0B07))
                .pointerInput(Unit) { detectTapGestures { } },
            state = state,
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 18.dp, vertical = 24.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            itemsIndexed(list) { i, row ->
                val lit = tv && i == ui.at
                val shape = RoundedCornerShape(10.dp)
                when (row) {
                    is PRow.Head -> Text(row.text.uppercase(), fontFamily = Mono, fontSize = T.small, color = amber,
                        modifier = Modifier.padding(top = if (i == 0) 0.dp else 14.dp, bottom = 4.dp, start = 10.dp))
                    is PRow.Pick -> Row(Modifier.fillMaxWidth().clip(shape).background(if (lit) amber.copy(alpha = 0.22f) else Color.Transparent)
                        .then(if (lit) Modifier.border(1.dp, amber, shape) else Modifier).clickable { ui.at = i; row.act() }
                        .padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(if (row.on) "●" else "○", fontFamily = Mono, fontSize = T.label, color = if (row.on) amber else white.copy(alpha = 0.5f))
                        Spacer(Modifier.width(10.dp))
                        Text(row.text, fontFamily = Body, fontSize = T.label, color = white, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    is PRow.Step -> Row(Modifier.fillMaxWidth().clip(shape).background(if (lit) amber.copy(alpha = 0.22f) else Color.Transparent)
                        .then(if (lit) Modifier.border(1.dp, amber, shape) else Modifier)
                        .padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(row.text, fontFamily = Body, fontSize = T.label, color = white, modifier = Modifier.weight(1f))
                        Text("‹", fontFamily = Mono, fontSize = T.title, color = white.copy(alpha = 0.7f),
                            modifier = Modifier.clip(RoundedCornerShape(50)).clickable { ui.at = i; row.dec() }.padding(horizontal = 10.dp))
                        Text(row.value, fontFamily = Mono, fontSize = T.label, color = amber)
                        Text("›", fontFamily = Mono, fontSize = T.title, color = white.copy(alpha = 0.7f),
                            modifier = Modifier.clip(RoundedCornerShape(50)).clickable { ui.at = i; row.inc() }.padding(horizontal = 10.dp))
                    }
                }
            }
        }
    }

    @Composable
    private fun SeekBar(at: Long, dur: Long, buffered: Long, moving: Boolean, amber: Color, shown: Float = 1f) {
        val frac = if (dur > 0) (at.toFloat() / dur).coerceIn(0f, 1f) else 0f
        val buf = if (dur > 0) (buffered.toFloat() / dur).coerceIn(0f, 1f) else 0f
        var width by remember { mutableStateOf(1) }
        val thick by androidx.compose.animation.core.animateDpAsState(if (moving) (if (tv) 8.dp else 14.dp) else if (ui.visible) 5.dp else 3.dp, Motion.glide(200), label = "barThick")
        @Suppress("UNUSED_VARIABLE") val v = ui.ver
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val full = maxWidth
            // The picture of where it's moving to, above the bar.
            val img = ui.thumb
            if (img != null && moving) {
                val w = 200.dp
                val x = (full * frac - w / 2).coerceIn(0.dp, (full - w).coerceAtLeast(0.dp))
                Image(img, null, contentScale = ContentScale.Crop, modifier = Modifier.offset(x = x, y = (-128).dp).size(w, 112.dp)
                    .clip(RoundedCornerShape(8.dp)).border(2.dp, amber, RoundedCornerShape(8.dp)))
            }
            Box(Modifier.fillMaxWidth().height(if (tv) 18.dp else 36.dp)
                .onSizeChanged { width = it.width }
                // Dimmed, it's only there to look at: a touch on it is a touch on the picture.
                .then(if (tv || !ui.visible) Modifier else Modifier.pointerInput(dur) {
                    detectTapGestures { o -> if (dur > 0) seekTo((o.x / width * dur).toLong()) }
                }.pointerInput(dur) {
                    fun at(x: Float) = ((x / width).coerceIn(0f, 1f) * dur).toLong()
                    detectHorizontalDragGestures(
                        onDragStart = { o -> if (dur > 0) drag(at(o.x)) },
                        onDragEnd = { dragEnd() },
                        onDragCancel = { dragEnd() },
                    ) { change, _ -> change.consume(); if (dur > 0) drag(at(change.position.x)) }
                }), contentAlignment = Alignment.CenterStart) {
                Box(Modifier.fillMaxWidth().height(thick).clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.2f)))
                Box(Modifier.fillMaxWidth(buf).height(thick).clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.35f)))
                // Intro, recap and credits marked on the bar.
                if (dur > 0) segs.forEach { s ->
                    val a = (s.start.toFloat() / dur).coerceIn(0f, 1f)
                    val b = ((if (s.end < 0) dur else s.end).toFloat() / dur).coerceIn(0f, 1f)
                    if (b > a) Box(Modifier.offset(x = full * a).width(full * (b - a)).height(thick).background(Color.White.copy(alpha = 0.45f)))
                }
                Box(Modifier.fillMaxWidth(frac).height(thick).clip(RoundedCornerShape(50)).background(amber))
                // The file's chapters: small breaks in the bar.
                if (dur > 0) ui.chapters.forEach { c ->
                    if (c.at > 0) Box(Modifier.offset(x = (full * (c.at.toFloat() / dur).coerceIn(0f, 1f) - 1.dp).coerceIn(0.dp, full - 2.dp))
                        .size(2.dp, thick).background(Color.Black.copy(alpha = 0.7f)))
                }
                // Your moments: amber dots just above the bar.
                if (dur > 0) ui.moments.forEach { m ->
                    Box(Modifier.offset(x = (full * (m.at.toFloat() / dur).coerceIn(0f, 1f) - 3.dp).coerceIn(0.dp, full - 6.dp), y = -(thick / 2 + 7.dp)).alpha(shown)
                        .size(6.dp).clip(RoundedCornerShape(50)).background(amber))
                }
                // Where this sitting picked up: a small mark under the bar.
                if (ui.from >= 0 && dur > 0) {
                    val ff = (ui.from.toFloat() / dur).coerceIn(0f, 1f)
                    Box(Modifier.offset(x = (full * ff - 1.dp).coerceIn(0.dp, full - 2.dp), y = thick / 2 + 3.dp).alpha(shown).size(2.dp, 7.dp)
                        .clip(RoundedCornerShape(1.dp)).background(Color.White.copy(alpha = 0.7f)))
                }
                // Where you were: while moving, the spot it's still playing; just after a jump, the spot you left.
                val was = if (moving) ui.pos else ui.undo
                if (was != null && dur > 0) {
                    val wf = (was.toFloat() / dur).coerceIn(0f, 1f)
                    Box(Modifier.offset(x = (full * wf - 1.5.dp).coerceIn(0.dp, full - 3.dp)).alpha(shown).size(3.dp, thick + 10.dp)
                        .clip(RoundedCornerShape(2.dp)).background(Color(0xFFF4EBDD)))
                }
                // A phone's handle: a small upright bar to grab, which grows and lights while it's moved,
                // standing above and below the bar so it shows past a thumb.
                if (!tv && dur > 0) {
                    val hw by androidx.compose.animation.core.animateDpAsState(if (moving) 12.dp else 8.dp, Motion.glide(200), label = "handleW")
                    val hh by androidx.compose.animation.core.animateDpAsState(if (moving) 34.dp else 20.dp, Motion.glide(200), label = "handleH")
                    Box(Modifier.offset(x = (full * frac - hw / 2).coerceIn(0.dp, full - hw)).alpha(shown).size(hw, hh)
                        .clip(RoundedCornerShape(4.dp)).background(if (moving) amber else Color(0xFFF4EBDD))
                        .border(1.5.dp, Color.Black.copy(alpha = 0.55f), RoundedCornerShape(4.dp)))
                }
            }
        }
    }
}

/** "12:09" or "1:02:45". */
object PlayClock {
    fun of(ms: Long): String = app.stremiolite.PlayOutcome.clock(ms)
}
