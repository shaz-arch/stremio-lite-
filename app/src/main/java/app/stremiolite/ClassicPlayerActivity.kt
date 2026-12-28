package app.stremiolite

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.Player as MediaPlayer
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.decoder.ffmpeg.FfmpegLibrary
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.PlayerView
import androidx.media3.ui.SubtitleView
import java.io.File

/**
 * The app's own player. It plays the video (Media3), draws [PlayerScreen] over it and passes the
 * remote to [PlayerRemote]; how far it got goes back to MainActivity, as from any other player.
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class ClassicPlayerActivity : Activity() {
    companion object {
        /** The longest the film waits for its subtitle file. */
        private const val SUB_WAIT = 1_500L
        private const val AUDIO_PREFS = "own_player_audio"
        private fun prefs(context: Context) =
            context.getSharedPreferences(AUDIO_PREFS, Context.MODE_PRIVATE)

        fun softwareFirst(context: Context) = prefs(context).getBoolean("software_first", false)
        fun toggleAudioMode(context: Context) {
            prefs(context).edit().putBoolean("software_first", !softwareFirst(context)).apply()
        }
        fun audioMode(context: Context) = if (softwareFirst(context)) "This app decodes it" else "The device, if it can"
        /** The player's Previews setting (on unless turned off). */
        fun previewsOn(context: Context) = prefs(context).getBoolean("previews", true)
        /** An old stick: previews made the light way (fewer, smaller, gentler). */
        fun oldStick(context: Context) = android.os.Build.VERSION.SDK_INT < 26 ||
            (context.getSystemService(ACTIVITY_SERVICE) as android.app.ActivityManager).isLowRamDevice
        fun lastAudioCheck(context: Context) = prefs(context).getString("last_report", null)
            ?: "Nothing played in this app yet."

        fun request(context: Context, url: String, title: String, startAt: Long,
                    languages: List<String>, subtitles: List<Sub> = emptyList(),
                    subtitlesOff: Boolean = languages.isEmpty()): Intent =
            Intent(context, ClassicPlayerActivity::class.java)
                .putExtra("url", url).putExtra("title", title).putExtra("startAt", startAt)
                .putStringArrayListExtra("languages", ArrayList(languages))
                .putExtra("subtitles_off", subtitlesOff)
                .putParcelableArrayListExtra("subtitles", ArrayList(subtitles.take(3).map { sub ->
                    Bundle().apply { putString("url", sub.url); putString("lang", sub.lang); putString("addon", sub.addon) }
                }))

        private val SUB_SIZES = listOf("small" to 0.8f, "normal" to 1f, "large" to 1.25f, "largest" to 1.5f)
        private val SUB_HEIGHTS = listOf("normal", "higher", "higher still", "highest")
        private val FITS = listOf("fit" to AspectRatioFrameLayout.RESIZE_MODE_FIT, "fill" to AspectRatioFrameLayout.RESIZE_MODE_ZOOM,
            "stretch" to AspectRatioFrameLayout.RESIZE_MODE_FILL)
        private val SPEEDS = listOf(0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f)
    }

    private var player: ExoPlayer? = null
    private var picture: PlayerView? = null
    private val main = Handler(Looper.getMainLooper())
    private var started = false
    /** The lights are down over it until the film is ready and the count is over. */
    private var covered = true
    private var cover = Player.Cover(0, false).also { it.broken = false }
    private var ready = false
    private var openedAt = 0L
    private var filmAt = 0L
    private var readyAt = 0L
    /** Where the wait before the first picture went, for the panel. */
    private var startNote = ""
    private var stopped = ""
    private var ended = false
    private var failed = false
    /** Another stream to go to when this one has only audio description, and that it was for that. */
    private var another: Player.Another? = null
    private var passing = false
    private var lastAudioReport: String? = null
    private var audioModeUsed = ""
    @Volatile private var subtitleCancelled = false
    private var subtitleDir: File? = null
    private var externalSubtitlesAttached = false
    /** The film has been opened: subtitle files from here on are late. */
    private var opened = false
    /** Still being looked for when the film was started (asked once a second until they turn up). */
    private var later: Player.LateSubs? = null
    /** Files that came after it opened, not in use: the panel offers them. */
    private var lateFiles: List<SubFile> = emptyList()
    private var retriedWithoutSubtitles = false
    private var screen: PlayerScreen? = null
    private var title = ""
    private var video: String? = null
    private var hasNext = false
    private var loading = "opening…"
    private var goingNext = false
    private var reconnects = 0
    private var reconnecting = false
    private var steadySince = 0L
    private var noteUntil = 0L
    private var noteText = ""
    private var speed = 1f
    private var moments: List<Moments.Moment> = emptyList()
    private var ticks = 0

    /** A subtitle file as it was fetched; [delay] ms is added to its times when it's given to the player. */
    private class SubFile(val file: File, val mime: String, val lang: String, val label: String, val addon: String)
    private var subFiles: List<SubFile> = emptyList()
    private var delay = 0L
    private var delayRun = 0

    /** The subtitles to be on: a track's label, "" for the player's own choice, null for none yet decided. */
    private var wanted: String? = null
    private var textPicked = false
    private var lateUsed = false

    // The times, and this sitting (see [PlayerTimes]).
    private var hiddenTimes: Set<String> = emptySet()
    private var keptTimes: Set<String> = emptySet()
    private var from = -1L
    private var watched = 0L
    private var lastSecond = -1L
    private var remindAfter = 0
    private var remindEnd = -1L

    private lateinit var remote: PlayerRemote

    private val film = object : PlayerRemote.Film {
        override val position get() = player?.currentPosition?.coerceAtLeast(0) ?: 0L
        override val length get() = player?.duration?.takeIf { it > 0 && player?.isCurrentMediaItemLive != true } ?: 0L
        override val playing get() = player?.playWhenReady == true
        override val started get() = this@ClassicPlayerActivity.started
        override val hasNext get() = this@ClassicPlayerActivity.hasNext
        override fun jump(to: Long) { player?.seekTo(to) }
        override fun play(on: Boolean) { player?.playWhenReady = on }
        override fun openPanel() = this@ClassicPlayerActivity.openPanel()
        override fun saveMoment() = addMoment()
        override fun note(text: String) = say(text)
        override fun close() = finish()
        override fun next(done: Boolean) {
            if (isFinishing) return
            goingNext = true
            if (done) ended = true
            finish()
        }
        override fun nextSoon() { Player.nextSoon?.invoke() }
    }

    private val tick = object : Runnable {
        override fun run() {
            val now = System.currentTimeMillis()
            if (++ticks % 4 == 0) { saveResult(); lookLate() }
            if (now - keptAt > 10_000) { keptAt = now; keepPlace() }
            // Found while it plays, if they weren't there at the start.
            if (remote.segments.isEmpty()) video?.let { Skips.known(it) }?.let { remote.segments = it }
            if (reconnects > 0 && steadySince > 0 && now - steadySince > 60_000) reconnects = 0
            if (covered) { lights(now); if (!isFinishing) main.postDelayed(this, if (covered) 66 else 250); return }
            sitting()
            remote.tick(now)
            if (isFinishing) return
            followPictures(now)
            draw()
            main.postDelayed(this, 250)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or
            View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        openedAt = System.currentTimeMillis()
        PlayPlace.playing = true
        // Brought back by Android after the app was shut down behind it: on from where it had got to.
        if (savedInstanceState != null) {
            Net.init(this)
            PlayPlace.init(filesDir) { Profiles.fileName(applicationContext, "history") }
        }
        if (savedInstanceState != null) PlayPlace.peek(intent.getStringExtra("video").orEmpty())?.takeIf { it.shown }?.let { intent.putExtra("startAt", it.at) }
        Player.cover?.let { cover = it }
        Player.cover = null
        cover.taken = true
        another = Player.another
        Player.another = null
        val url = intent.getStringExtra("url")
        if (cover.stop.isNotEmpty()) { stop(cover.stop); return }
        if (url.isNullOrBlank()) {
            failed = true
            finish()
            return
        }

        title = intent.getStringExtra("title").orEmpty()
        video = intent.getStringExtra("video")
        hasNext = intent.getBooleanExtra("has_next", false)
        later = Player.lateSubs
        Player.lateSubs = null
        moments = readMoments()
        from = intent.getLongExtra("startAt", 0L).takeIf { it > 60_000 } ?: -1L
        prefs(this).let { p -> hiddenTimes = words(p.getString("timesHidden", "")); keptTimes = words(p.getString("timesKept", "")) }
        remote = PlayerRemote(film, Settings.autoNext(this) && !(Sleep.on && Sleep.left() == null))

        val view = PlayerView(this).apply {
            useController = false
            // The last picture stays while subtitles are reopened with new times.
            setKeepContentOnPlayerReset(true)
            isFocusable = false
            setShutterBackgroundColor(android.graphics.Color.BLACK)
            subtitleView?.apply {
                setApplyEmbeddedFontSizes(false)
                setStyle(CaptionStyleCompat(android.graphics.Color.WHITE, android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT,
                    CaptionStyleCompat.EDGE_TYPE_OUTLINE, android.graphics.Color.BLACK, null))
            }
        }
        picture = view
        val over = PlayerScreen(this, touch = !packageManager.hasSystemFeature("android.software.leanback") &&
            packageManager.hasSystemFeature("android.hardware.touchscreen"))
        over.taps = taps
        screen = over
        setContentView(FrameLayout(this).apply {
            setBackgroundColor(android.graphics.Color.BLACK)
            addView(view, FrameLayout.LayoutParams(-1, -1))
            addView(over, FrameLayout.LayoutParams(-1, -1))
        })
        styleSubtitles()
        fitPicture()
        try {
            val http = DefaultHttpDataSource.Factory()
                .setAllowCrossProtocolRedirects(true)
                .setConnectTimeoutMs(15_000)
                .setReadTimeoutMs(20_000)
                .setUserAgent(Http.userAgent)
                .let { StickyLink(it) }
            audioModeUsed = audioMode(this)
            val renderers = DefaultRenderersFactory(this)
                .setEnableDecoderFallback(true)
                .setExtensionRendererMode(if (softwareFirst(this)) DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER
                    else DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
            // Match Modern's selector setup before constructing the player.
            val langs = intent.getStringArrayListExtra("languages").orEmpty()
            val subtitlesOff = intent.getBooleanExtra("subtitles_off", langs.isEmpty())
            val tracks = DefaultTrackSelector(this).apply {
                parameters = buildUponParameters()
                    .setPreferredAudioLanguages("en", "eng")
                    .setPreferredTextLanguages(*langs.toTypedArray())
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, subtitlesOff)
                    .build()
            }
            // Keep only as much video loaded as this device has room for: the player's own default can
            // pass 130 MB, more than an old stick lets one app have.
            val heap = (getSystemService(ACTIVITY_SERVICE) as android.app.ActivityManager).memoryClass
            val load = DefaultLoadControl.Builder()
                .setTargetBufferBytes(PlayerRemote.bufferBytes(heap))
                .setPrioritizeTimeOverSizeThresholds(false)
                .setBufferDurationsMs(30_000, 60_000, 1_000, 3_000)
                .setBackBuffer(0, false)
                .build()
            val p = ExoPlayer.Builder(this, renderers)
                .setTrackSelector(tracks)
                .setLoadControl(load)
                // Headphones taken off or switched off: it pauses rather than play out loud.
                .setHandleAudioBecomingNoisy(true)
                // A jump may land up to 2 s from the spot when that's a quicker place to start from.
                .setSeekParameters(SeekParameters(2_000_000, 2_000_000))
                .setMediaSourceFactory(DefaultMediaSourceFactory(DefaultDataSource.Factory(this, http)))
                .build()
            player = p
            view.player = p
            p.setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
            prefs(this).edit().putString("last_report", "Opened · $audioModeUsed · waiting for tracks").apply()
            p.addListener(object : MediaPlayer.Listener {
                override fun onTracksChanged(tracks: Tracks) {
                    main.post { if (player === p) { rightSound(p); pickSubtitles(p) } }
                    if (started) describeAudio(tracks)
                }

                override fun onPlaybackStateChanged(state: Int) {
                    loading = when {
                        state == MediaPlayer.STATE_BUFFERING -> if (reconnecting) loading else if (started) "buffering…" else "opening…"
                        state == MediaPlayer.STATE_READY || state == MediaPlayer.STATE_ENDED -> ""
                        else -> loading
                    }
                    if (covered && state == MediaPlayer.STATE_BUFFERING) ready = false
                    if (state == MediaPlayer.STATE_READY) {
                        // Behind the lights it only gets ready; [lift] starts it.
                        if (covered) { ready = true; readyAt = System.currentTimeMillis(); lights(System.currentTimeMillis()); return }
                        if (!started) remote.show(System.currentTimeMillis())
                        started = true
                        reconnecting = false
                        steadySince = System.currentTimeMillis()
                        describeAudio(p.currentTracks)
                    }
                    if (state == MediaPlayer.STATE_ENDED && !covered) {
                        ended = true
                        // Over while "Next episode" was counting down: straight on to it.
                        if (remote.countdown > 0) goingNext = true
                        finish()
                    } else saveResult()
                }

                override fun onPlayerError(error: PlaybackException) {
                    // A bad subtitle file mustn't stop the film: once, without the files.
                    if ((!started || lateUsed) && externalSubtitlesAttached && !retriedWithoutSubtitles) {
                        retriedWithoutSubtitles = true
                        externalSubtitlesAttached = false
                        subFiles = emptyList()
                        say("trying without the subtitle files")
                        p.setMediaItem(MediaItem.fromUri(url), if (started) p.currentPosition else intent.getLongExtra("startAt", 0L).coerceAtLeast(0L))
                        p.prepare()
                        return
                    }
                    // The connection dropped part-way: carry on from there, up to three times.
                    if (started && reconnects < 3 && error.errorCode in 2000..2999) {
                        reconnects++
                        reconnecting = true
                        steadySince = 0
                        loading = "reconnecting… ($reconnects of 3)"
                        draw()
                        main.postDelayed({ if (player === p && !isFinishing) p.prepare() }, longArrayOf(2_000, 5_000, 10_000)[reconnects - 1])
                        return
                    }
                    failed = true
                    prefs(this@ClassicPlayerActivity).edit().putString("last_report",
                        "Couldn't play: " + error.errorCodeName + "\n" + (lastAudioReport ?: audioModeUsed)).apply()
                    finish()
                }

                override fun onIsPlayingChanged(isPlaying: Boolean) { buttons?.state(p.playWhenReady && !covered, p.currentPosition, speed) }

                override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                    buttons?.state(playWhenReady && !covered, p.currentPosition, speed)
                    saveResult()
                    if (covered) return
                    remote.show(System.currentTimeMillis())
                    draw()
                }

                override fun onPlaybackParametersChanged(now: PlaybackParameters) {
                    // Sound sent straight to a TV or soundbar can't be sped up here.
                    if (speed != 1f && now.speed == 1f) { speed = 1f; say("this sound can't change speed"); drawPanel() }
                }
            })
            p.playWhenReady = false
            buttons = MediaButtons(this, intent.getStringExtra("title").orEmpty()) { tapped(it) }
            prepareWithSubtitles(p, url, subtitlesOff)
            main.post(tick)
        } catch (e: Exception) {
            failed = true
            finish()
        }
    }

    /**
     * Fetches the chosen subtitle and up to two others in its language, all at once, and opens the film as soon as
     * the chosen one is here: it never waits more than [SUB_WAIT] for them. Any that come after are put on then.
     */
    @Suppress("DEPRECATION")
    private fun prepareWithSubtitles(p: ExoPlayer, url: String, off: Boolean) {
        if (off) later = null
        val candidates = if (off) emptyList() else intent.getParcelableArrayListExtra<Bundle>("subtitles").orEmpty().mapNotNull { b ->
            val link = b.getString("url") ?: return@mapNotNull null
            Sub(link, b.getString("lang").orEmpty(), b.getString("addon").orEmpty())
        }
        if (candidates.isEmpty()) { open(p, url, emptyList()); return }
        later = null
        loading = "getting subtitles…"
        fetchSubtitles(candidates) { files, first, left ->
            if (!opened && (left == 0 || first)) {
                // The chosen one is here: a moment more for the others, then the film.
                if (left == 0) open(p, url, files) else main.postDelayed({ if (!opened) open(p, url, gotFiles()) }, 300)
            } else if (opened && left == 0) late(files)
        }
        main.postDelayed({ if (!opened) open(p, url, gotFiles()) }, SUB_WAIT)
    }

    private fun open(p: ExoPlayer, url: String, files: List<SubFile>) {
        if (opened || subtitleCancelled || isFinishing || player !== p) return
        opened = true
        filmAt = System.currentTimeMillis()
        loading = "opening…"
        subFiles = files
        externalSubtitlesAttached = files.isNotEmpty()
        try {
            p.setMediaItem(item(url, files.map { it.file }), intent.getLongExtra("startAt", 0L).coerceAtLeast(0L))
            p.prepare()
        } catch (e: Exception) {
            failed = true
            finish()
        }
    }

    private val got = java.util.TreeMap<Int, SubFile>()
    private fun gotFiles() = got.values.toList()

    /** [each] is told after every answer: what's here so far, whether the chosen one is, and how many are still to come. */
    private fun fetchSubtitles(from: List<Sub>, each: (List<SubFile>, Boolean, Int) -> Unit) {
        val candidates = from.distinctBy { it.url }.take(3)
        // Unique private cache prevents collisions with other launches or VLC's subtitle files.
        val dir = subtitleDir ?: File(File(cacheDir, "internal-subtitles"), java.util.UUID.randomUUID().toString()).also { subtitleDir = it }
        var left = candidates.size
        candidates.forEachIndexed { index, sub ->
            Net.async({
                val g = SubReady.get(sub.url)
                if (subtitleCancelled || g == null || g.bytes.size > 5 * 1024 * 1024) null
                else {
                    dir.mkdirs()
                    val f = File(dir, "$index." + g.ext).apply { writeBytes(g.bytes) }
                    val mime = when (g.ext) {
                        "vtt" -> MimeTypes.TEXT_VTT
                        "ass" -> MimeTypes.TEXT_SSA
                        else -> MimeTypes.APPLICATION_SUBRIP
                    }
                    SubFile(f, mime, sub.lang, Languages.name(sub.lang) + " " + (index + 1) + " · " + sub.addon, sub.addon)
                }
            }) { r ->
                if (subtitleCancelled || isFinishing) { dir.deleteRecursively(); return@async }
                r.getOrNull()?.let { got[index] = it }
                left--
                each(gotFiles(), 0 in got, left)
            }
        }
    }

    /** None in your language had been found when the film started: looks again each second until they are, or none will be. */
    private fun lookLate() {
        val l = later ?: return
        if (!opened) return
        val found = l.found()
        if (found.isEmpty()) { if (l.done()) later = null; return }
        later = null
        fetchSubtitles(found) { files, _, left -> if (left == 0) late(files) }
    }

    /**
     * Files that came once the film was going. With nothing on yet they're put on (the picture holds for a
     * moment); with the film's own full subtitles on, or them turned off, nothing is interrupted: the panel has them.
     */
    private fun late(files: List<SubFile>) {
        val p = player ?: return
        if (files.isEmpty() || subFiles.isNotEmpty()) return
        lateFiles = files
        // One that only covers signs, put on by the video itself, doesn't count.
        val on = textTracks(p).any { (t, g, i) -> g.isTrackSelected(i) && t.mine && SubtitlePick.whole(t) }
        if (on || prefs(this).getString(titleKey(), null) == "off" || textPicked) { drawPanel(); return }
        useLate()
    }

    private fun useLate() {
        val p = player ?: return
        val url = intent.getStringExtra("url") ?: return
        if (lateFiles.isEmpty()) return
        subFiles = lateFiles
        lateFiles = emptyList()
        externalSubtitlesAttached = true
        lateUsed = true
        wanted = null
        val at = if (started) p.currentPosition else intent.getLongExtra("startAt", 0L).coerceAtLeast(0L)
        p.setMediaItem(item(url, subFiles.map { it.file }), at)
        p.prepare()
    }

    // Only report audio formats and decoder availability; never log stream URLs or account data.
    private fun describeAudio(tracks: Tracks) {
        val audio = tracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }
        val count = audio.sumOf { it.length }
        val supported = audio.sumOf { g -> (0 until g.length).count { g.isTrackSupported(it) } }
        val selected = audio.flatMap { g ->
            (0 until g.length).filter { g.isTrackSelected(it) }.map { g.getTrackFormat(it) }
        }
        val formats = audio.flatMap { g ->
            (0 until g.length).map { i ->
                val f = g.getTrackFormat(i)
                val format = listOfNotNull(f.sampleMimeType?.substringAfter('/') ?: "unknown",
                    f.channelCount.takeIf { it > 0 }?.let { "${it}ch" },
                    f.language?.takeIf { it.isNotBlank() }).joinToString(" ")
                format + if (g.isTrackSelected(i)) " (selected)"
                    else if (g.isTrackSupported(i)) " (supported)" else " (unsupported)"
            }
        }.distinct()
        val ffmpeg = if (runCatching { FfmpegLibrary.isAvailable() }.getOrDefault(false))
            "FFmpeg ready" else "FFmpeg unavailable"
        val summary = when {
            count == 0 -> "No audio tracks detected"
            selected.isEmpty() -> "No audio selected ($supported/$count supported)"
            else -> "Audio selected ($supported/$count supported)"
        }
        val text = tracks.groups.filter { it.type == C.TRACK_TYPE_TEXT }.flatMap { g -> (0 until g.length).map { i ->
            val f = g.getTrackFormat(i)
            listOfNotNull(f.language, f.label, "forced".takeIf { f.selectionFlags and C.SELECTION_FLAG_FORCED != 0 }).joinToString(" ").ifEmpty { "unnamed" } + if (g.isTrackSelected(i)) " (selected)" else ""
        } }
        val report = listOf(summary, audioModeUsed, ffmpeg,
            formats.joinToString("\n").ifEmpty { "No audio formats reported" },
            "Subtitles: " + text.joinToString(", ").ifEmpty { "none" }).joinToString("\n")
        if (report == lastAudioReport) return
        lastAudioReport = report
        prefs(this).edit().putString("last_report", report).apply()
        Log.i("ClassicPlayerAudio", report)
        if (count > 0 && selected.isEmpty()) say("no sound: this device can't play it. Try another stream")
    }

    private fun soundTracks(p: ExoPlayer): List<Triple<SoundPick.Track, Tracks.Group, Int>> =
        p.currentTracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }.flatMap { g -> (0 until g.length).map { i ->
            val f = g.getTrackFormat(i)
            Triple(SoundPick.Track(f.language.orEmpty(), f.label.orEmpty(), f.channelCount, g.isTrackSelected(i), g.isTrackSupported(i),
                f.roleFlags and C.ROLE_FLAG_DESCRIBES_VIDEO != 0), g, i)
        } }

    private fun describedKey() = "described." + (video?.substringBefore(':') ?: title)

    /**
     * With or without audio description, as you've asked: the player goes by language alone, so it can start on the
     * narrated sound. When there's no other sound in the file, Play best's next stream is tried instead.
     */
    private fun rightSound(p: ExoPlayer) {
        // Chosen already, here or in the panel.
        if (passing || p.trackSelectionParameters.overrides.values.any { it.type == C.TRACK_TYPE_AUDIO }) return
        val sounds = soundTracks(p)
        val want = prefs(this).getBoolean(describedKey(), Settings.described(this))
        val i = SoundPick.better(sounds.map { it.first }, listOf("en"), want)
        if (i != null) choose(sounds[i].second, sounds[i].third, C.TRACK_TYPE_AUDIO)
        else if (!want && !started && SoundPick.only(sounds.map { it.first }) && another?.left?.invoke() == true) passOn()
    }

    /** On to Play best's next stream: this one has only audio description. */
    private fun passOn() {
        another?.let { SoundPick.noteOnly(it.stream) }
        passing = true
        failed = true
        finish()
    }

    /** Every subtitle track the player can show, with where it is, for [SubtitlePick]. */
    private fun textTracks(p: ExoPlayer): List<Triple<SubtitlePick.Track, Tracks.Group, Int>> {
        val langs = intent.getStringArrayListExtra("languages").orEmpty().map { androidx.media3.common.util.Util.normalizeLanguageCode(it) }
        return p.currentTracks.groups.filter { it.type == C.TRACK_TYPE_TEXT }.flatMap { g ->
            (0 until g.length).filter { g.isTrackSupported(it) }.map { i ->
                val f = g.getTrackFormat(i)
                val mime = f.sampleMimeType.orEmpty() + f.codecs.orEmpty()
                Triple(SubtitlePick.Track(f.label.orEmpty(), f.language?.let { androidx.media3.common.util.Util.normalizeLanguageCode(it) } in langs, subFiles.firstOrNull { it.label == f.label }?.addon,
                    f.selectionFlags and C.SELECTION_FLAG_FORCED != 0, "pgs" in mime || "vobsub" in mime || "dvbsubs" in mime), g, i)
            }
        }
    }

    private fun titleKey() = "subs." + (video?.substringBefore(':') ?: title)

    /** Puts the right subtitles on once the tracks are known, and again if the film is reopened (new times). */
    private fun pickSubtitles(p: ExoPlayer) {
        if (intent.getBooleanExtra("subtitles_off", false)) return
        val list = textTracks(p)
        if (list.isEmpty()) return
        val last = prefs(this).getString(titleKey(), null)
        val first = wanted == null
        if (first && last == "off") { wanted = ""; turnOff(p); say("subtitles are off for this title"); return }
        val i = when (val w = wanted) {
            // The very track you picked for this film or episode, when it's here again; else by the rules.
            null -> prefs(this).getString(titleKey() + ".exact", null)?.takeIf { it.startsWith("$video|") }?.let { e -> list.indexOfFirst { it.first.label == e.substringAfter('|') } }?.takeIf { it >= 0 }
                ?: SubtitlePick.choose(list.map { it.first }, last)
            "" -> return
            else -> list.indexOfFirst { it.first.label == w }
        }
        if (i < 0) { if (first) wanted = ""; return }
        val (t, g, n) = list[i]
        wanted = t.label
        if (!g.isTrackSelected(n)) p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            .clearOverridesOfType(C.TRACK_TYPE_TEXT).setOverrideForType(TrackSelectionOverride(g.mediaTrackGroup, n)).build()
        if (first) say("subtitles: " + (t.file?.let { t.label } ?: "the video's own"))
    }

    private fun turnOff(p: ExoPlayer) {
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).clearOverridesOfType(C.TRACK_TYPE_TEXT).build()
    }

    // ---- this sitting, and the times ----------------------------------------------------------

    private fun words(s: String?) = s.orEmpty().split(',').filter { it.isNotEmpty() }.toSet()

    /** How long it's played since it was opened (jumps don't count), and the reminder. */
    private fun sitting() {
        val p = player ?: return
        val sec = p.currentPosition / 1000
        if (lastSecond >= 0 && p.isPlaying && sec - lastSecond in 1..2) watched += (sec - lastSecond) * 1000
        lastSecond = sec
        if (remindEnd in 0..watched) {
            remindEnd = -1
            say("$remindAfter minutes watched", 20_000)
        }
    }

    private fun setReminder(minutes: Int) {
        remindAfter = minutes
        remindEnd = if (minutes == 0) -1 else (if (prefs(this).getBoolean("remindFromStart", false)) 0 else watched) + minutes * 60_000L
    }

    private fun keepTimes(hidden: Set<String>, kept: Set<String>) {
        hiddenTimes = hidden; keptTimes = kept
        prefs(this).edit().putString("timesHidden", hidden.joinToString(",")).putString("timesKept", kept.joinToString(",")).apply()
    }

    /** The corners: with the controls, the clock times at the top; without them, only what's kept, dimmed. */
    private fun drawTimes(s: PlayerScreen, now: Long) {
        val shown = remote.barShown && !panelOpen
        s.thin(if (started && !shown && !panelOpen && film.length > 0 && PlayerTimes.BAR in keptTimes) prefs(this).getInt("timesDim", 70) / 100f else 0f)
        if (!started || panelOpen || (!shown && keptTimes.isEmpty())) { s.times("", "", "", 1f); s.under(""); return }
        val at = remote.target ?: film.position
        val w = PlayerTimes.words(PlayerTimes.Film(at, film.length, from, watched, remindEnd, speed, now), brief = !shown)
        val kept = if (shown) null else keptTimes
        val top = PlayerTimes.line(w, listOf(PlayerTimes.REMIND_AT, PlayerTimes.NOW, PlayerTimes.HALF, PlayerTimes.END), hiddenTimes, kept)
        s.under(if (shown) previewLine() else "")
        if (shown) { s.times(top, "", "", 1f); return }
        s.times(top, PlayerTimes.line(w, listOf(PlayerTimes.AT, PlayerTimes.LENGTH, PlayerTimes.FROM), hiddenTimes, kept),
            PlayerTimes.line(w, listOf(PlayerTimes.REMIND, PlayerTimes.SITTING, PlayerTimes.LEFT), hiddenTimes, kept), prefs(this).getInt("timesDim", 70) / 100f)
    }

    // ---- the lights ----------------------------------------------------------------------------

    /** Behind the lights: the ring fills for the count, then turns while there's still something to wait for. */
    private fun lights(now: Long) {
        if (!covered || isFinishing) return
        if (cover.stop.isNotEmpty()) { stop(cover.stop); return }
        if (cover.broken == true) { failed = true; finish(); return }
        // A film of a proper length can't be a stand-in clip: no need to wait for the check.
        if (cover.broken == null && ready && film.length > 10 * 60_000L) cover.broken = false
        val left = if (cover.hurry || cover.from == 0L) 0 else cover.from + Streams.COUNTDOWN - now
        // The link's check nearly always answers during the count; it isn't waited for past a few seconds.
        if (left <= 0 && ready && (cover.broken != null || now - openedAt > 5_000)) { lift(); return }
        val long = now - openedAt
        // Slow isn't broken: it's given up on only when nothing more has come for 20 s (or after two minutes in all).
        val got = player?.bufferedPosition ?: 0L
        if (got != lastGot || ready) { lastGot = got; gotAt = now }
        if (long > 40_000 && (now - maxOf(gotAt, openedAt) > 20_000 || long > 120_000)) { failed = true; finish(); return }
        screen?.lights(if (left > 0) 1f - left.toFloat() / Streams.COUNTDOWN else -1f, if (left > 0) "" + (left + 999) / 1000 else "",
            if (left > 0) "Lights down" else if (cover.from > 0) "Nearly ready" else "Getting ready",
            if (left > 0) "" else if (long > 12_000) "Taking longer than usual · Back to stop" else loading.trimEnd('…'))
    }

    private var lastGot = -1L
    private var gotAt = 0L

    private fun lift() {
        val p = player ?: return
        covered = false
        started = true
        liftedAt = System.currentTimeMillis()
        steadySince = System.currentTimeMillis()
        loading = ""
        fun s(ms: Long) = "%.1f".format(ms.coerceAtLeast(0) / 1000.0)
        startNote = "started in ${s(System.currentTimeMillis() - openedAt)} s: subtitles ${s(filmAt - openedAt)}, film ${s(readyAt - filmAt)}" + if (cover.broken == null) ", check slow" else ""
        p.playWhenReady = true
        screen?.liftLights()
        remote.show(System.currentTimeMillis())
        describeAudio(p.currentTracks)
        draw()
    }

    /** Stopped under the lights: back to the title ("back"), or to choose something else ("choose"). */
    private fun stop(how: String) {
        stopped = if (how == "back" && !cover.auto) "choose" else how
        setResult(RESULT_OK, Intent().putExtra("own_player", true).putExtra("own_stop", stopped))
        finish()
    }

    private var keptAt = 0L
    /** Kept as it plays, for when the app is left and the result never arrives ([PlayPlace]). */
    private fun keepPlace(leaving: Boolean = false) {
        val p = player ?: return
        if (!started || covered || stopped.isNotEmpty()) return
        val length = p.duration.takeIf { it > 0 } ?: 0L
        val at = if (ended && length > 0) length else p.currentPosition.coerceAtLeast(0L)
        PlayPlace.note(video, at, length, ended, now = leaving)
        if (leaving) PlayPlace.peek(video.orEmpty())?.let { History.left(this, it) }
    }

    private fun saveResult() {
        if (stopped.isNotEmpty()) return
        val p = player
        val result = Intent().putExtra("own_player", true)
            .putExtra("own_started", started).putExtra("own_failed", failed).putExtra("own_described", passing)
        val duration = p?.duration?.takeIf { it > 0 }
        if (duration != null) result.putExtra("extra_duration", duration)
        if (started && p != null) result.putExtra("extra_position",
            if (ended && duration != null) duration else p.currentPosition.coerceAtLeast(0L))
        if (ended) result.putExtra("end_by", "playback_completion")
        // "now": the next episode was started from here; "no": it was turned down.
        if (goingNext) result.putExtra("own_next", "now")
        else if (::remote.isInitialized && remote.declined) result.putExtra("own_next", "no")
        setResult(RESULT_OK, result)
    }

    // ---- the remote, and a finger ------------------------------------------------------------

    private fun keyOf(code: Int): PlayerRemote.Key? = when (code) {
        KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_SPACE -> PlayerRemote.Key.OK
        KeyEvent.KEYCODE_DPAD_LEFT -> PlayerRemote.Key.LEFT
        KeyEvent.KEYCODE_DPAD_RIGHT -> PlayerRemote.Key.RIGHT
        KeyEvent.KEYCODE_DPAD_UP -> PlayerRemote.Key.UP
        KeyEvent.KEYCODE_DPAD_DOWN -> PlayerRemote.Key.DOWN
        KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_ESCAPE, KeyEvent.KEYCODE_BUTTON_B -> PlayerRemote.Key.BACK
        KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_CAPTIONS, KeyEvent.KEYCODE_MEDIA_AUDIO_TRACK -> PlayerRemote.Key.MENU
        KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_HEADSETHOOK -> PlayerRemote.Key.PLAY_PAUSE
        KeyEvent.KEYCODE_MEDIA_PLAY -> PlayerRemote.Key.PLAY
        KeyEvent.KEYCODE_MEDIA_PAUSE -> PlayerRemote.Key.PAUSE
        KeyEvent.KEYCODE_MEDIA_REWIND -> PlayerRemote.Key.REWIND
        KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> PlayerRemote.Key.FORWARD
        KeyEvent.KEYCODE_MEDIA_NEXT -> PlayerRemote.Key.NEXT
        KeyEvent.KEYCODE_MEDIA_STOP -> PlayerRemote.Key.STOP
        else -> null
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val key = keyOf(event.keyCode) ?: return super.dispatchKeyEvent(event)
        if (event.action != KeyEvent.ACTION_DOWN || isFinishing || !::remote.isInitialized) return true
        if (covered) {
            if (event.repeatCount == 0) when (key) {
                PlayerRemote.Key.OK, PlayerRemote.Key.PLAY, PlayerRemote.Key.PLAY_PAUSE -> { cover.hurry = true; lights(System.currentTimeMillis()) }
                PlayerRemote.Key.BACK, PlayerRemote.Key.STOP -> stop("back")
                else -> stop("choose")
            }
            return true
        }
        if (panelOpen) panelKey(key, event.repeatCount) else remote.key(key, event.repeatCount, System.currentTimeMillis())
        if (!isFinishing) draw()
        return true
    }

    private var buttons: MediaButtons? = null

    /** A tap on headphones: play or pause; two or three (next, previous) move 10 seconds. */
    private fun tapped(code: Int) {
        if (covered || isFinishing) return
        val key = when (code) {
            KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> PlayerRemote.Key.RIGHT
            KeyEvent.KEYCODE_MEDIA_PREVIOUS, KeyEvent.KEYCODE_MEDIA_REWIND -> PlayerRemote.Key.LEFT
            else -> keyOf(code) ?: return
        }
        remote.key(key, 0, System.currentTimeMillis())
        if (!isFinishing) draw()
    }

    override fun onStart() { super.onStart(); buttons?.on(true) }
    override fun onStop() {
        buttons?.on(false)
        // Gone to Home under the lights: it doesn't start by itself behind another app. (Only really gone: a pop-up
        // over it, Alexa's or the remote's battery, pauses the screen without leaving it.)
        if (covered && !isFinishing) stop("choose")
        if (!isFinishing) keepPlace(leaving = true)
        super.onStop()
    }

    private val taps = object : PlayerScreen.Taps {
        private val now get() = System.currentTimeMillis()
        override fun picture() { if (panelOpen) closePanel() else if (remote.barShown) remote.hide() else remote.show(now); draw() }
        override fun toggle() { remote.key(PlayerRemote.Key.PLAY_PAUSE, 0, now); draw() }
        override fun more() = openPanel()
        override fun close() = finish()
        override fun prompt() { if (remote.offering) remote.next() else remote.skipNow(now); if (!isFinishing) draw() }
        override fun undo() { remote.key(PlayerRemote.Key.BACK, 0, now); if (!isFinishing) draw() }
        override fun row(index: Int) { if (lines.getOrNull(index)?.can == true) { at = index; panelKey(PlayerRemote.Key.OK, 0) } }
        override fun spot(fraction: Float, done: Boolean) {
            remote.aim((fraction * film.length).toLong(), now)
            if (done) remote.goTo(remote.target ?: return, now)
            draw()
        }
    }

    // ---- what's on screen --------------------------------------------------------------------

    private fun say(text: String, ms: Long = 2_800) { noteText = text; noteUntil = System.currentTimeMillis() + ms; screen?.note(text) }

    private fun draw() {
        val s = screen ?: return
        val now = System.currentTimeMillis()
        val r = remote
        if (covered) return
        s.middle(loading.ifEmpty { null })
        if (noteUntil in 1..now) { noteUntil = 0; noteText = "" }
        s.note(noteText)
        s.part = if (film.length > 0) ((r.target ?: film.position).toFloat() / film.length).coerceIn(0f, 1f) else 0f
        drawTimes(s, now)
        if (panelOpen) { s.hideBar(); s.prompt(null); s.undo(null); return }
        s.undo(r.undo?.let { "Back: return to " + PlayOutcome.clock(it) })
        val skip = r.skip
        s.prompt(when {
            r.offering -> "Next episode" + (intent.getStringExtra("next_label")?.let { ": $it" } ?: "") + "\n" +
                if (r.countdown > 0) "Starting in ${((r.countdown - now + 999) / 1000).coerceAtLeast(1)}…  OK now, Back stops" else if (r.declined) "OK plays it" else "OK plays it, Back stays here"
            skip != null -> "OK: skip the " + if (skip.kind == "recap") "recap" else "intro"
            else -> null
        })
        if (!r.barShown || !started) { s.hideBar(); return }
        val length = film.length
        val at = r.target ?: film.position
        s.track.length = length
        s.track.at = at
        s.track.loaded = player?.bufferedPosition ?: 0
        s.track.was = if (r.target != null) film.position else r.undo ?: -1
        s.track.parts = r.segments
        s.track.moments = moments.map { it.at }
        val w = PlayerTimes.words(PlayerTimes.Film(at, length, from, watched, remindEnd, speed, now), brief = false)
        val target = r.target
        s.shot(if (target != null) pictureAt(target) else null, if (target != null && length > 0) target.toFloat() / length else 0f)
        s.bar(
            title,
            if (r.choosing) "choose a spot: OK plays from it, Back keeps your place" else if (!film.playing) PlayerTimes.SIGN_PAUSED.toString() else "",
            if (PlayerTimes.AT in hiddenTimes) "" else PlayOutcome.clock(at), if (length <= 0) "live" else if (PlayerTimes.LENGTH in hiddenTimes) "" else PlayOutcome.clock(length),
            PlayerTimes.line(w, listOf(PlayerTimes.LEFT, PlayerTimes.FROM, PlayerTimes.SITTING, PlayerTimes.REMIND), hiddenTimes, null),
            if (r.choosing) "" else "▼ sound, subtitles and more",
        )
    }

    // ---- pictures of where you're moving to ----------------------------------------------------
    // As Modern makes them (see [KeyPreviews]), and on an old stick fewer, smaller and gentler.

    private var pictures: KeyPreviews? = null
    private var strip: Array<ByteArray?> = emptyArray()
    private var stripStep = 0L
    private var noPictures = false
    /** Why there aren't any, for the panel. */
    private var whyNone = ""
    private var liftedAt = 0L
    private var lastTarget = -1L
    private val decoded = android.util.LruCache<Int, android.graphics.Bitmap>(12)

    /** Every tick: starts them once the film is steady, and tells them where you are. */
    private fun followPictures(now: Long) {
        val p = player ?: return
        val target = remote.target
        val wants = prefs(this).getBoolean("previews", true)
        if (!wants) { stopPictures(); return }
        val k = pictures
        if (k == null) {
            // Not for 4K; and the film first: 12 s after the picture, or 4 s if you move.
            if (!noPictures && p.videoSize.height in 1..1100 && film.length > 60_000 && (now - liftedAt > 12_000 || target != null && now - liftedAt > 4_000)) startPictures()
            return
        }
        k.pos = film.position
        k.hold = p.playbackState != MediaPlayer.STATE_READY || reconnecting || p.bufferedPosition - p.currentPosition < 6_000 && p.bufferedPosition < film.length - 1_000
        k.dir = if (target == null || lastTarget < 0) 0 else if (target > lastTarget) 1 else if (target < lastTarget) -1 else k.dir
        lastTarget = target ?: -1
        k.focus = target ?: -1
    }

    private fun startPictures() {
        val url = intent.getStringExtra("url") ?: return
        val tv = packageManager.hasSystemFeature("android.software.leanback") || packageManager.hasSystemFeature("amazon.hardware.fire_tv")
        val old = oldStick(this)
        val net = getSystemService(CONNECTIVITY_SERVICE) as? android.net.ConnectivityManager
        PreviewData.init(this)
        // What a run says is heard only while it's the current one (turned off and on, the old one may still answer).
        var me: KeyPreviews? = null
        fun mine() = me != null && pictures === me
        me = KeyPreviews(
            url = url, ua = Http.userAgent, durMs = film.length, tv = tv,
            key = video ?: url.hashCode().toString(),
            cacheRoot = File(cacheDir, "previews").apply { mkdirs() },
            metered = { !tv && net?.isActiveNetworkMetered == true }, main = main,
            ready = { step, n -> if (mine()) { strip = arrayOfNulls(n); stripStep = step; decoded.evictAll() } },
            put = { i, jpg -> if (mine() && i in strip.indices) { strip[i] = jpg; decoded.remove(i); if (remote.target != null) draw() } },
            failed = { why -> if (mine()) noMore(why) },
            broken = { why -> if (mine()) noMore(why) },
            log = { m -> android.util.Log.i("Stremonino", m) },
            light = if (old) KeyPreviews.Light() else null,
        )
        pictures = me
        me.pos = film.position
        me.start()
    }

    private var eased = 0

    /** How much memory the device has left (MB). */
    private fun freeMb(): Long = android.app.ActivityManager.MemoryInfo().also { (getSystemService(ACTIVITY_SERVICE) as android.app.ActivityManager).getMemoryInfo(it) }.availMem shr 20

    private fun noMore(why: String) {
        android.util.Log.i("Stremonino", "previews: none ($why)")
        pictures = null; noPictures = true; whyNone = why
    }

    /** The count under the times, as in Modern. */
    private fun previewLine(): String {
        val p = player ?: return ""
        return when {
            !prefs(this).getBoolean("previews", true) || film.length <= 60_000 -> ""
            noPictures -> "no previews"
            p.videoSize.height > 1100 -> "no previews for 4K"
            pictures == null || stripStep <= 0 -> ""
            else -> pictures!!.percent.let { if (it >= 100) "previews ✓" else "previews $it%" }
        }
    }

    private fun stopPictures() { pictures?.stop(); pictures = null; strip = emptyArray() }

    /** The picture nearest [ms], if there's one within two minutes. */
    private fun pictureAt(ms: Long): android.graphics.Bitmap? {
        if (stripStep <= 0 || strip.isEmpty()) return null
        val at = ((ms + stripStep / 2) / stripStep).toInt().coerceIn(strip.indices)
        for (off in 0..(120_000 / stripStep).toInt()) for (i in intArrayOf(at - off, at + off)) {
            val jpg = strip.getOrNull(i) ?: continue
            decoded.get(i)?.let { return it }
            return android.graphics.BitmapFactory.decodeByteArray(jpg, 0, jpg.size)?.also { decoded.put(i, it) }
        }
        return null
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        // Short of memory (an old stick says so all through a film): the previews ease off for a while, then carry on.
        if (level >= TRIM_MEMORY_RUNNING_CRITICAL) { decoded.evictAll(); if (pictures != null) { eased++; pictures?.ease() } }
    }

    // ---- the panel ---------------------------------------------------------------------------

    private var panelOpen = false
    private var lines: List<PlayerScreen.Line> = emptyList()
    private var at = 0

    private fun openPanel() {
        if (!started) return
        panelOpen = true
        remote.hide()
        lines = panelLines()
        at = lines.indexOfFirst { it.can }
        screen?.panel(lines, at)
        draw()
    }

    private fun closePanel() { panelOpen = false; screen?.hidePanel(); remote.show(System.currentTimeMillis()); draw() }

    private fun drawPanel() {
        if (!panelOpen) return
        val was = lines.getOrNull(at)
        lines = panelLines()
        if (lines.getOrNull(at)?.text != was?.text) lines.indexOfFirst { it.can && it.text == was?.text }.takeIf { it >= 0 }?.let { at = it }
        at = at.coerceIn(0, lines.lastIndex)
        if (!lines[at].can) at = lines.indexOfFirst { it.can }
        screen?.panel(lines, at)
    }

    private fun panelKey(k: PlayerRemote.Key, repeats: Int) {
        val line = lines.getOrNull(at)
        when (k) {
            PlayerRemote.Key.UP, PlayerRemote.Key.DOWN -> {
                val by = if (k == PlayerRemote.Key.UP) -1 else 1
                var n = at + by
                while (n in lines.indices && !lines[n].can) n += by
                if (n in lines.indices) { at = n; screen?.panel(lines, at) }
            }
            PlayerRemote.Key.LEFT -> if (line?.less != null) { line.less.invoke(); drawPanel() } else if (repeats == 0) closePanel()
            PlayerRemote.Key.RIGHT -> line?.more?.let { it(); drawPanel() }
            PlayerRemote.Key.OK -> if (repeats == 0) { (line?.act ?: line?.more)?.invoke(); drawPanel() }
            PlayerRemote.Key.BACK, PlayerRemote.Key.MENU -> if (repeats == 0) closePanel()
            else -> remote.key(k, repeats, System.currentTimeMillis())
        }
    }

    private fun jumpTo(ms: Long) { closePanel(); remote.goTo(ms, System.currentTimeMillis()); draw() }

    private fun panelLines(): List<PlayerScreen.Line> {
        val out = mutableListOf<PlayerScreen.Line>()
        fun head(t: String) { out += PlayerScreen.Line(t, heading = true) }
        fun pick(t: String, on: Boolean? = null, act: () -> Unit) { out += PlayerScreen.Line(t, on = on, act = act) }
        fun step(t: String, value: String, less: () -> Unit, more: () -> Unit) { out += PlayerScreen.Line(t, value = value, less = less, more = more) }
        /** A note over as many lines as it needs. */
        fun fold(t: String): List<String> {
            val lines = ArrayList<String>()
            for (w in t.split(" ")) if (lines.isNotEmpty() && lines.last().length + w.length < 28) lines[lines.lastIndex] += " $w" else lines += w
            return lines
        }
        fun <T> turn(list: List<T>, now: Int, by: Int) = (now + by + list.size) % list.size
        val p = player ?: return out
        val prefs = prefs(this)

        head("Subtitles")
        val textOff = C.TRACK_TYPE_TEXT in p.trackSelectionParameters.disabledTrackTypes
        val texts = p.currentTracks.groups.filter { it.type == C.TRACK_TYPE_TEXT }
        pick("Off", textOff || texts.none { it.isSelected }) { chooseText(null) }
        for (g in texts) for (i in 0 until g.length) if (g.isTrackSupported(i)) {
            val f = g.getTrackFormat(i)
            val file = subFiles.firstOrNull { it.label == f.label }
            val name = file?.label ?: (listOfNotNull(f.language?.let { Languages.name(it) }, f.label).distinct().joinToString(" · ").ifEmpty { "Subtitles" } + " · in the video")
            pick(name, !textOff && g.isTrackSelected(i)) { chooseText(g to i) }
        }
        if (lateFiles.isNotEmpty()) pick("Use the files found since (${lateFiles.size})") { prefs.edit().remove(titleKey()).apply(); useLate() }
        else if (later != null) out += PlayerScreen.Line("still looking for files…")
        val size = prefs.getInt("subSize", 1).coerceIn(SUB_SIZES.indices)
        step("Size", SUB_SIZES[size].first, { keep("subSize", (size - 1).coerceAtLeast(0)) }, { keep("subSize", (size + 1).coerceAtMost(SUB_SIZES.lastIndex)) })
        val height = prefs.getInt("subHeight", 0).coerceIn(SUB_HEIGHTS.indices)
        step("Height", SUB_HEIGHTS[height], { keep("subHeight", (height - 1).coerceAtLeast(0)) }, { keep("subHeight", (height + 1).coerceAtMost(SUB_HEIGHTS.lastIndex)) })
        if (subFiles.isNotEmpty() && !textOff) step("Timing", when {
            delay == 0L -> "in time"
            delay < 0 -> "${-delay / 1000.0} s sooner"
            else -> "${delay / 1000.0} s later"
        }, { shift(-250) }, { shift(250) })

        head("Sound")
        val sounds = p.currentTracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }
        if (sounds.isEmpty()) out += PlayerScreen.Line("none in this video")
        val heard = soundTracks(p)
        for (g in sounds) for (i in 0 until g.length) {
            val f = g.getTrackFormat(i)
            val described = heard.first { it.second === g && it.third == i }.first.described
            val name = listOfNotNull(f.language?.takeIf { it != "und" }?.let { Languages.name(it) }, f.label,
                if (described && !SoundPick.describes(f.label.orEmpty())) "audio description" else null,
                f.channelCount.takeIf { it > 0 }?.let { if (it == 1) "mono" else if (it == 2) "stereo" else if (it == 6) "5.1" else if (it == 8) "7.1" else "$it channels" })
                .distinct().joinToString(" · ").ifEmpty { "Sound" }
            if (g.isTrackSupported(i)) pick(name, g.isTrackSelected(i)) {
                // With or without audio description, for this title from now on (only where there's a choice of it).
                if (heard.any { it.first.described }) prefs.edit().putBoolean(describedKey(), described).apply()
                choose(g, i, C.TRACK_TYPE_AUDIO)
            }
            else out += PlayerScreen.Line("$name · can't play here")
        }
        if (SoundPick.only(heard.map { it.first }) && another?.left?.invoke() == true) pick("Try a stream without audio description") { passOn() }

        head(if (hasNext || video?.contains(':') == true) "This episode" else "This film")
        if (hasNext) pick("Next episode") { remote.next() }
        pick("Start from the beginning") { jumpTo(0) }
        val r = PlayerTimes.REMINDERS.indexOf(remindAfter).coerceAtLeast(0)
        fun remind(i: Int) = setReminder(PlayerTimes.REMINDERS[i.coerceIn(PlayerTimes.REMINDERS.indices)])
        step("Remind me after", if (remindAfter == 0) "off" else "$remindAfter min" + if (remindEnd < 0) ", done" else "", { remind(r - 1) }, { remind(r + 1) })
        val fromStart = prefs.getBoolean("remindFromStart", false)
        fun flip() { prefs.edit().putBoolean("remindFromStart", !fromStart).apply(); setReminder(remindAfter) }
        step("Counting from", if (fromStart) "the start" else "now", { flip() }, { flip() })
        if (video != null) {
            pick("Save this moment (or hold OK)") { addMoment() }
            for (m in moments) pick(PlayOutcome.clock(m.at) + "  saved") { jumpTo(m.at) }
            if (moments.isNotEmpty()) pick("Clear these moments") { clearMoments() }
        }
        val now = System.currentTimeMillis()
        if (remote.places.isNotEmpty()) {
            head("Places you've been")
            for (x in remote.places) pick(PlayOutcome.clock(x.at) + "  " + ((now - x.saved) / 60_000).let { if (it < 1) "just now" else "$it min ago" }) { jumpTo(x.at) }
        }

        if (startNote.isNotEmpty()) for (l in fold(startNote)) out += PlayerScreen.Line(l)

        head("Picture")
        val fit = prefs.getInt("fit", 0).coerceIn(FITS.indices)
        step("Shape", FITS[fit].first, { keep("fit", turn(FITS, fit, -1)) }, { keep("fit", turn(FITS, fit, 1)) })
        val sp = SPEEDS.indexOf(speed).coerceAtLeast(0)
        fun pace(i: Int) { speed = SPEEDS[i.coerceIn(SPEEDS.indices)]; p.setPlaybackSpeed(speed) }
        val previews = prefs.getBoolean("previews", true)
        fun flipPreviews() { prefs.edit().putBoolean("previews", !previews).apply() }
        step("Previews", if (previews) "on" else "off", { flipPreviews() }, { flipPreviews() })
        if (previews && noPictures) for (l in fold("none here: $whyNone")) out += PlayerScreen.Line(l)
        else if (previews && eased > 0) for (l in fold("eased off $eased times, ${freeMb()} MB of memory free")) out += PlayerScreen.Line(l)
        step("Speed", if (speed == 1f) "normal" else "$speed×", { pace(sp - 1) }, { pace(sp + 1) })

        // The times, as in Modern: which there are, and which stay (dimmed) when the controls fade.
        head("On screen")
        val set = PlayerTimes.setOf(keptTimes)
        fun turnSet(by: Int) = keepTimes(hiddenTimes, PlayerTimes.keptFor(if (set < 0) 0 else turn(PlayerTimes.SETS, set, by)) + keptTimes.filter { it == PlayerTimes.BAR })
        step("Keep on screen", PlayerTimes.SETS.getOrElse(set) { "your own choice" }, { turnSet(-1) }, { turnSet(1) })
        val barKept = PlayerTimes.BAR in keptTimes
        fun flipBar() = keepTimes(hiddenTimes, if (barKept) keptTimes - PlayerTimes.BAR else keptTimes + PlayerTimes.BAR)
        step("Play bar", if (barKept) "on, kept dimmed" else "on", { flipBar() }, { flipBar() })
        val dim = PlayerTimes.DIMS.indexOf(prefs.getInt("timesDim", 70)).coerceAtLeast(0)
        fun bright(i: Int) = prefs.edit().putInt("timesDim", PlayerTimes.DIMS[i.coerceIn(PlayerTimes.DIMS.indices)]).apply()
        step("Their brightness", "${PlayerTimes.DIMS[dim]}%", { bright(dim - 1) }, { bright(dim + 1) })
        for ((k, name) in PlayerTimes.ALL) {
            val is_ = if (k in hiddenTimes) 2 else if (k in keptTimes) 1 else 0
            fun put(i: Int) = keepTimes(if (i == 2) hiddenTimes + k else hiddenTimes - k, if (i == 1) keptTimes + k else keptTimes - k)
            step(name, listOf("on", "on, kept dimmed", "off")[is_], { put((is_ + 2) % 3) }, { put((is_ + 1) % 3) })
        }
        return out
    }

    private fun keep(key: String, value: Int) { prefs(this).edit().putInt(key, value).apply(); styleSubtitles(); fitPicture() }

    /** Subtitles picked by you: kept for this title (and a show's other episodes). */
    private fun chooseText(t: Pair<Tracks.Group, Int>?) {
        val p = player ?: return
        textPicked = true
        val track = t?.let { (g, i) -> textTracks(p).firstOrNull { it.second === g && it.third == i }?.first }
        wanted = if (t == null) "" else track?.label ?: ""
        prefs(this).edit().putString(titleKey(), SubtitlePick.remember(if (t == null) null else track ?: SubtitlePick.Track("", true)))
            .putString(titleKey() + ".exact", if (t == null) null else "$video|$wanted").apply()
        choose(t?.first, t?.second ?: 0, C.TRACK_TYPE_TEXT)
    }

    /** Uses one track, or none ([g] null). */
    private fun choose(g: Tracks.Group?, i: Int, type: Int) {
        val p = player ?: return
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().setTrackTypeDisabled(type, g == null)
            .clearOverridesOfType(type).apply { if (g != null) setOverrideForType(TrackSelectionOverride(g.mediaTrackGroup, i)) }.build()
        // The player says when the change has happened; the panel is redrawn a moment later to match.
        main.postDelayed({ drawPanel() }, 400)
    }

    private fun fitPicture() { picture?.resizeMode = FITS[prefs(this).getInt("fit", 0).coerceIn(FITS.indices)].second }

    private var watchingSubs = false
    private fun styleSubtitles() {
        val v = picture?.subtitleView ?: return
        v.setFractionalTextSize(SubtitleView.DEFAULT_TEXT_SIZE_FRACTION * SUB_SIZES[prefs(this).getInt("subSize", 1).coerceIn(SUB_SIZES.indices)].second)
        // The whole layer is lifted: SubRip lines say where they go, so padding wouldn't move them.
        fun lift() { v.translationY = -v.height * 0.06f * prefs(this).getInt("subHeight", 0) }
        if (!watchingSubs) { watchingSubs = true; v.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> lift() } }
        lift()
    }

    // ---- subtitle files and their timing -----------------------------------------------------

    private fun item(url: String, files: List<File>): MediaItem = MediaItem.Builder().setUri(url)
        .setSubtitleConfigurations(subFiles.zip(files).mapIndexed { i, (s, f) ->
            MediaItem.SubtitleConfiguration.Builder(Uri.fromFile(f)).setMimeType(s.mime).setLanguage(s.lang).setLabel(s.label)
                .setSelectionFlags(if (i == 0) C.SELECTION_FLAG_DEFAULT else 0).build()
        }).build()

    /** The files are rewritten with every time moved, and reopened where the film is, once you stop pressing. */
    private fun shift(by: Long) {
        delay = (delay + by).coerceIn(-10_000, 10_000)
        val mine = ++delayRun
        main.postDelayed({ if (mine == delayRun) reopen(mine) }, 1_000)
    }

    private fun reopen(mine: Int) {
        val dir = subtitleDir ?: return
        val url = intent.getStringExtra("url") ?: return
        val files = subFiles
        val ms = delay
        Net.async({
            files.mapIndexed { i, s ->
                if (ms == 0L) s.file
                else File(dir, "moved$mine.$i." + s.file.extension).apply { writeText(SubtitleTiming.shift(s.file.readText(), ms)) }
            }
        }) { r ->
            val moved = r.getOrNull()
            val p = player
            if (moved == null || p == null || isFinishing || mine != delayRun) return@async
            p.setMediaItem(item(url, moved), p.currentPosition)
            p.prepare()
        }
    }

    // ---- moments (kept on the account, shared with Modern and the web player) ----------------

    private fun readMoments(): List<Moments.Moment> = video?.let { v -> runCatching { Moments.of(History.rawRemote(this, Moments.ID), v) }.getOrNull() }.orEmpty()

    private fun addMoment() {
        val v = video ?: return
        if (Account.authKey(this) == null) { say("sign in to save moments"); return }
        val at = film.position
        val day = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.UK).format(java.util.Date())
        History.putRemote(this, Moments.add(History.rawRemote(this, Moments.ID), Moments.Moment(v, at, title, day)))
        moments = readMoments()
        say("moment saved at " + PlayOutcome.clock(at))
        drawPanel()
    }

    private fun clearMoments() {
        val v = video ?: return
        History.putRemote(this, Moments.clear(History.rawRemote(this, Moments.ID), v))
        moments = readMoments()
    }

    override fun finish() {
        saveResult()
        super.finish()
    }

    override fun onPause() {
        player?.pause()
        saveResult()
        super.onPause()
    }

    override fun onDestroy() {
        PlayPlace.playing = false
        subtitleCancelled = true
        stopPictures()
        buttons?.release()
        buttons = null
        main.removeCallbacksAndMessages(null)
        picture?.player = null
        player?.release()
        subtitleDir?.deleteRecursively()
        subtitleDir = null
        picture = null
        player = null
        super.onDestroy()
    }
}
