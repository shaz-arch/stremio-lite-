package app.stremonino.modern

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
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.PlayerView
import app.stremiolite.DebugLog

/**
 * Stremonino's own player (Media3), Modern only. Play best hands it the stream, the subtitles found
 * in your language and the languages to choose, so English sound and English subtitles are on from
 * the first picture, with nothing to pick by hand. Closing is just Back: there's no other app to
 * leave open. Where it got to is handed back as VLC's result is, so the play is filed, the next
 * stream tried, and Autoplay and the sleep timer work as before.
 */
object OwnPlayer {
    const val ID = "stremonino"

    class Sub(val url: String, val lang: String, val label: String, val mime: String? = null)

    class Request(
        val url: String, val title: String, val line: String, val startAt: Long,
        val subs: List<Sub>, val audio: List<String>, val text: List<String>, val subsOff: Boolean,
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
}

class PlayerActivity : ComponentActivity() {
    private var player: ExoPlayer? = null
    private val main = Handler(Looper.getMainLooper())
    private val ui = Ui()
    private var tv = false
    private var started = false
    private var ended = false
    private var retried = false
    private var opened = 0L

    /** What the screen shows: kept apart from the player so the controls redraw on their own. */
    class Ui {
        var visible by mutableStateOf(true)
        var playing by mutableStateOf(false)
        var loading by mutableStateOf(true)
        var pos by mutableLongStateOf(0L)
        var dur by mutableLongStateOf(0L)
        var buffered by mutableLongStateOf(0L)
        /** Where the remote is moving to (null: not moving); applied a moment after the last press. */
        var target by mutableStateOf<Long?>(null)
        var note by mutableStateOf("")
        var shownAt = 0L
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val r = OwnPlayer.request ?: run { finish(); return }
        tv = isTv()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, false)
        androidx.core.view.WindowInsetsControllerCompat(window, window.decorView).run {
            hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        opened = System.currentTimeMillis()
        val p = build(r)
        player = p
        val view = PlayerView(this).apply {
            useController = false
            isFocusable = false
            setShutterBackgroundColor(android.graphics.Color.BLACK)
            resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
            subtitleView?.apply {
                setApplyEmbeddedStyles(true)
                setApplyEmbeddedFontSizes(false)
                setFractionalTextSize(androidx.media3.ui.SubtitleView.DEFAULT_TEXT_SIZE_FRACTION * if (tv) 1.0f else 1.1f)
                setStyle(CaptionStyleCompat(android.graphics.Color.WHITE, android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT,
                    CaptionStyleCompat.EDGE_TYPE_OUTLINE, android.graphics.Color.BLACK, null))
            }
            player = p
        }
        setContent {
            androidx.compose.runtime.CompositionLocalProvider(LocalTv provides tv) {
                PlayerScreen(view, r)
            }
        }
        tick()
    }

    private fun isTv(): Boolean {
        val ui = getSystemService(UI_MODE_SERVICE) as? android.app.UiModeManager
        return ui?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION || packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
    }

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    private fun build(r: OwnPlayer.Request): ExoPlayer {
        // Your language first for the sound and the subtitles, decided before the first picture.
        val tracks = DefaultTrackSelector(this).apply {
            parameters = buildUponParameters()
                .setPreferredAudioLanguages(*r.audio.toTypedArray())
                .setPreferredTextLanguages(*r.text.toTypedArray())
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, r.subsOff)
                .build()
        }
        val http = androidx.media3.datasource.DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(15_000).setReadTimeoutMs(20_000)
            .setUserAgent(app.stremiolite.Http.userAgent)
        val sources = DefaultMediaSourceFactory(androidx.media3.datasource.DefaultDataSource.Factory(this, http))
        // Sound the device can't play itself (a phone and Dolby Digital Plus, DTS, TrueHD): decoded
        // here instead. What the device or the TV's sound system plays stays theirs.
        val renderers = DefaultRenderersFactory(this).setEnableDecoderFallback(true)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
        val p = ExoPlayer.Builder(this, renderers)
            .setTrackSelector(tracks)
            .setMediaSourceFactory(sources)
            .setSeekBackIncrementMs(10_000).setSeekForwardIncrementMs(10_000)
            .build()
        val subs = r.subs.mapIndexed { i, s ->
            MediaItem.SubtitleConfiguration.Builder(Uri.parse(s.url))
                .setMimeType(s.mime ?: OwnPlayer.mimeOf(s.url))
                .setLanguage(s.lang)
                .setLabel(s.label)
                .setSelectionFlags(if (i == 0) C.SELECTION_FLAG_DEFAULT else 0)
                .build()
        }
        p.setMediaItem(MediaItem.Builder().setUri(r.url).setSubtitleConfigurations(subs).build(), r.startAt.coerceAtLeast(0))
        p.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                ui.loading = state == Player.STATE_BUFFERING || (state == Player.STATE_IDLE && !started)
                if (state == Player.STATE_READY && !started) {
                    started = true
                    DebugLog.add("Player: ${r.title}: picture after ${System.currentTimeMillis() - opened} ms")
                    hideSoon()
                }
                if (state == Player.STATE_ENDED) { ended = true; keepResult(); finish() }
            }
            override fun onIsPlayingChanged(isPlaying: Boolean) { ui.playing = isPlaying; keepResult(); if (!isPlaying) show() else hideSoon() }
            override fun onTracksChanged(t: Tracks) { describe(t) }
            override fun onPlayerError(e: PlaybackException) {
                DebugLog.add("Player: ${r.title}: couldn't play (${e.errorCodeName}" + (e.cause?.message?.let { ": " + it.take(80) } ?: "") + ")")
                val at = p.currentPosition
                // A dropped connection part-way: picked up again once from where it was.
                if (started && !retried && at > 5_000 && e.errorCode in 2000..2999) {
                    retried = true
                    ui.note = "reconnecting…"
                    p.prepare(); p.play()
                    return
                }
                keepResult(failed = !started || at < 5_000)
                finish()
            }
        })
        p.prepare()
        p.playWhenReady = true
        return p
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
        DebugLog.add("Player: sound " + (a?.let { name(it) } ?: "none") + (if (a == null) " · extra decoder " + (if (runCatching { androidx.media3.decoder.ffmpeg.FfmpegLibrary.isAvailable() }.getOrDefault(false)) "ready" else "missing") else "") + " (of ${audio.size}) · subtitles " + (s?.let { name(it) } ?: "off") + " (of ${text.size})")
        ui.note = if (audio.isNotEmpty() && a == null) {
            "no sound: this file's audio (" + audio.joinToString { g -> g.getTrackFormat(0).sampleMimeType?.substringAfter('/').orEmpty() } + ") doesn't play here"
        } else ""
    }

    /** Where it got to, handed back as a player's result (kept current, so however it closes it's known). */
    private fun keepResult(failed: Boolean = false) {
        val p = player ?: return
        val dur = p.duration.takeIf { it > 0 } ?: 0L
        val pos = if (ended) dur else p.currentPosition.coerceAtLeast(0)
        setResult(RESULT_OK, Intent().putExtra("extra_position", pos).putExtra("extra_duration", dur).apply {
            if (ended) putExtra("end_by", "playback_completion")
            if (failed) putExtra("own_failed", true)
        })
    }

    private val tickRun = Runnable { tick() }
    private var lastKept = 0L
    private fun tick() {
        val p = player ?: return
        ui.pos = p.currentPosition.coerceAtLeast(0)
        ui.dur = p.duration.takeIf { it > 0 } ?: 0L
        ui.buffered = p.bufferedPosition
        if (System.currentTimeMillis() - lastKept > 5_000) { lastKept = System.currentTimeMillis(); keepResult() }
        if (ui.visible && ui.playing && ui.target == null && System.currentTimeMillis() - ui.shownAt > 4_000) ui.visible = false
        main.postDelayed(tickRun, if (ui.visible) 250 else 1_000)
    }

    private fun show() { ui.visible = true; ui.shownAt = System.currentTimeMillis() }
    private fun hideSoon() { ui.shownAt = System.currentTimeMillis() }

    fun togglePause() {
        val p = player ?: return
        if (p.isPlaying) p.pause() else { if (p.playbackState == Player.STATE_ENDED) p.seekTo(0); p.play() }
        show()
    }

    private val commit = Runnable {
        ui.target?.let { player?.seekTo(it) }
        ui.target = null
        hideSoon()
    }

    /** Moves by [d] ms; presses add up, and it jumps once the remote stops. */
    fun scrub(d: Long) {
        val p = player ?: return
        val dur = p.duration.takeIf { it > 0 } ?: Long.MAX_VALUE
        ui.target = ((ui.target ?: p.currentPosition) + d).coerceIn(0, (dur - 1_000).coerceAtLeast(0))
        show()
        main.removeCallbacks(commit)
        main.postDelayed(commit, 650)
    }

    /** Dragged on a phone's bar: straight there. */
    fun seekTo(ms: Long) { main.removeCallbacks(commit); ui.target = ms; main.postDelayed(commit, 50) }

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        val down = e.action == KeyEvent.ACTION_DOWN
        when (e.keyCode) {
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_SPACE,
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_HEADSETHOOK -> { if (down && e.repeatCount == 0) togglePause(); return true }
            KeyEvent.KEYCODE_MEDIA_PLAY -> { if (down) { player?.play(); show() }; return true }
            KeyEvent.KEYCODE_MEDIA_PAUSE -> { if (down) { player?.pause(); show() }; return true }
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                if (down) {
                    // Held: 10 s steps, then 30 s, then a minute.
                    val step = when { e.repeatCount >= 30 -> 60_000L; e.repeatCount >= 10 -> 30_000L; else -> 10_000L }
                    scrub(if (e.keyCode == KeyEvent.KEYCODE_DPAD_LEFT) -step else step)
                }
                return true
            }
            KeyEvent.KEYCODE_MEDIA_REWIND -> { if (down) scrub(-30_000); return true }
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> { if (down) scrub(30_000); return true }
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_INFO -> { if (down) show(); return true }
            KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_ESCAPE, KeyEvent.KEYCODE_MEDIA_STOP -> {
                if (!down) return true
                // Moving: Back puts it back where it was; otherwise it closes.
                if (ui.target != null) { main.removeCallbacks(commit); ui.target = null; return true }
                close(); return true
            }
        }
        return super.dispatchKeyEvent(e)
    }

    fun close() { keepResult(); finish() }

    override fun onStop() {
        super.onStop()
        // Home or another app: paused where it is (it carries on from there when you come back).
        player?.pause()
        keepResult()
    }

    override fun onDestroy() {
        main.removeCallbacksAndMessages(null)
        player?.release()
        player = null
        if (OwnPlayer.request != null && isFinishing) OwnPlayer.request = null
        super.onDestroy()
    }

    @Composable
    private fun PlayerScreen(view: PlayerView, r: OwnPlayer.Request) {
        val amber = Color(0xFFF2B53F)
        val white = Ink.onScrim
        Box(Modifier.fillMaxSize().background(Color.Black)
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { if (ui.visible) ui.visible = false else show() },
                    onDoubleTap = { o -> scrub(if (o.x < size.width / 2) -10_000 else 10_000) },
                )
            }) {
            AndroidView({ view }, Modifier.fillMaxSize())
            if (ui.loading) Text(if (started) "buffering…" else "loading…", fontFamily = Mono, fontSize = T.meta, color = white,
                modifier = Modifier.align(Alignment.Center).clip(RoundedCornerShape(6.dp)).background(Ink.scrim).padding(horizontal = 12.dp, vertical = 6.dp))
            AnimatedVisibility(ui.visible, Modifier.fillMaxSize(), enter = fadeIn(Motion.fade(180)), exit = fadeOut(Motion.fade(260))) {
                Box(Modifier.fillMaxSize()) {
                    // Top: what's playing, and the time it'll end.
                    Box(Modifier.fillMaxWidth().height(140.dp).background(Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.75f), 1f to Color.Transparent)))
                    Row(Modifier.fillMaxWidth().padding(horizontal = if (tv) 48.dp else 20.dp, vertical = if (tv) 28.dp else 16.dp),
                        verticalAlignment = Alignment.Top) {
                        if (!tv) Box(Modifier.size(40.dp).clip(RoundedCornerShape(50)).clickable { close() }, contentAlignment = Alignment.Center) {
                            Glyph(androidx.compose.material.icons.Icons.AutoMirrored.Outlined.ArrowBack, white, IconSize.big)
                        }
                        if (!tv) Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(r.title, fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.heading, color = white, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (r.line.isNotEmpty()) Text(r.line, fontFamily = Mono, fontSize = T.meta, color = white.copy(alpha = 0.75f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        val left = (ui.dur - ui.pos).coerceAtLeast(0)
                        if (ui.dur > 0) Text("ends " + java.text.SimpleDateFormat("HH:mm", java.util.Locale.UK).format(java.util.Date(System.currentTimeMillis() + left)),
                            fontFamily = Mono, fontSize = T.meta, color = white.copy(alpha = 0.75f))
                    }
                    // Middle (a phone): pause and play.
                    if (!tv) Box(Modifier.align(Alignment.Center).size(72.dp).clip(RoundedCornerShape(50)).background(Ink.scrim).clickable { togglePause() },
                        contentAlignment = Alignment.Center) {
                        Glyph(if (ui.playing) androidx.compose.material.icons.Icons.Outlined.Pause else androidx.compose.material.icons.Icons.Outlined.PlayArrow, white, 36.dp)
                    }
                    // Bottom: the bar and the times.
                    Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(170.dp)
                        .background(Brush.verticalGradient(0f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.8f))))
                    Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = if (tv) 48.dp else 20.dp, vertical = if (tv) 32.dp else 18.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        val at = ui.target ?: ui.pos
                        if (ui.note.isNotEmpty()) Text(ui.note, fontFamily = Mono, fontSize = T.meta, color = amber)
                        if (tv && !ui.playing && ui.target == null) Text("paused", fontFamily = Mono, fontSize = T.meta, color = amber)
                        SeekBar(at, ui.dur, ui.buffered, moving = ui.target != null, amber = amber)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(PlayClock.of(at), fontFamily = Mono, fontSize = T.label, color = if (ui.target != null) amber else white)
                            Spacer(Modifier.weight(1f))
                            if (ui.dur > 0) Text("-" + PlayClock.of((ui.dur - at).coerceAtLeast(0)) + "  ·  " + PlayClock.of(ui.dur),
                                fontFamily = Mono, fontSize = T.label, color = white.copy(alpha = 0.75f))
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun SeekBar(at: Long, dur: Long, buffered: Long, moving: Boolean, amber: Color) {
        val frac = if (dur > 0) (at.toFloat() / dur).coerceIn(0f, 1f) else 0f
        val buf = if (dur > 0) (buffered.toFloat() / dur).coerceIn(0f, 1f) else 0f
        var width by androidx.compose.runtime.remember { mutableStateOf(1) }
        Box(Modifier.fillMaxWidth().height(if (tv) 18.dp else 28.dp)
            .onSizeChanged { width = it.width }
            .then(if (tv) Modifier else Modifier.pointerInput(dur) {
                detectTapGestures { o -> if (dur > 0) seekTo((o.x / width * dur).toLong()) }
            }), contentAlignment = Alignment.CenterStart) {
            Box(Modifier.fillMaxWidth().height(if (moving) 8.dp else 5.dp).clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.2f)))
            Box(Modifier.fillMaxWidth(buf).height(if (moving) 8.dp else 5.dp).clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.35f)))
            Box(Modifier.fillMaxWidth(frac).height(if (moving) 8.dp else 5.dp).clip(RoundedCornerShape(50)).background(amber))
        }
    }
}

/** "12:09" or "1:02:45". */
object PlayClock {
    fun of(ms: Long): String = app.stremiolite.PlayOutcome.clock(ms)
}
