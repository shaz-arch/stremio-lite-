package app.stremiolite

import android.content.Context
import android.content.Intent
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent

/**
 * Taps on headphones (and a headset's button, a watch, a voice remote's "pause") for the app's own player. [press] is
 * given the key: play, pause, play/pause, next or previous. Earphones put away are a "pause" too ([EarphonesGone]). The remote's own keys go to the player's screen as before.
 */
class MediaButtons(context: Context, title: String, private val press: (Int) -> Unit) {
    private val session = MediaSession(context, "Stremonino")
    private val earphones = EarphonesGone(context) { press(KeyEvent.KEYCODE_MEDIA_PAUSE) }

    init {
        @Suppress("DEPRECATION")
        session.setFlags(MediaSession.FLAG_HANDLES_MEDIA_BUTTONS or MediaSession.FLAG_HANDLES_TRANSPORT_CONTROLS)
        session.setCallback(object : MediaSession.Callback() {
            @Suppress("DEPRECATION")
            override fun onMediaButtonEvent(i: Intent): Boolean {
                val e = i.getParcelableExtra<KeyEvent>(Intent.EXTRA_KEY_EVENT) ?: return super.onMediaButtonEvent(i)
                if (e.action == KeyEvent.ACTION_DOWN && e.repeatCount == 0) press(e.keyCode)
                return true
            }
            override fun onPlay() = press(KeyEvent.KEYCODE_MEDIA_PLAY)
            override fun onPause() = press(KeyEvent.KEYCODE_MEDIA_PAUSE)
            override fun onSkipToNext() = press(KeyEvent.KEYCODE_MEDIA_NEXT)
            override fun onSkipToPrevious() = press(KeyEvent.KEYCODE_MEDIA_PREVIOUS)
        }, Handler(Looper.getMainLooper()))
        session.setMetadata(MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, title).build())
        state(false, 0)
        session.isActive = true
    }

    /** Whether it's playing: headphones send "play" or "pause" by this. */
    fun state(playing: Boolean, at: Long, speed: Float = 1f) {
        session.setPlaybackState(PlaybackState.Builder()
            .setActions(PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or
                PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS)
            .setState(if (playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED, at, if (playing) speed else 0f).build())
    }

    /** Off while another app is in front, so its taps go there. */
    fun on(yes: Boolean) { session.isActive = yes }
    fun release() { earphones.release(); session.release() }
}
