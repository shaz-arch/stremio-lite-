package app.stremiolite

import android.annotation.TargetApi
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper

/**
 * Bluetooth earphones put away while a stick or TV box plays: [gone] is called, on the main thread. Android's own
 * notice ("becoming noisy", which the players also follow) is only sent when nothing else is left that counts as
 * plugged in, and it counts HDMI: on a stick that's always there, so it never comes. Phones get the notice, and need none of this.
 */
class EarphonesGone(context: Context, private val gone: () -> Unit) {
    private val app = context.applicationContext
    private var stop: () -> Unit = {}

    init {
        val pm = app.packageManager
        if (pm.hasSystemFeature("android.software.leanback") || pm.hasSystemFeature("amazon.hardware.fire_tv")) runCatching {
            if (Build.VERSION.SDK_INT >= 23) watchDevices() else watchBluetooth()
        }.onFailure { DebugLog.add("Player: can't tell when earphones disconnect: ${it.message}") }
    }

    private fun left() { DebugLog.add("Player: Bluetooth earphones disconnected"); gone() }

    @TargetApi(23)
    private fun watchDevices() {
        val audio = app.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val watch = object : AudioDeviceCallback() {
            override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) {
                if (removed.any { it.isSink && it.type in WORN }) left()
            }
        }
        audio.registerAudioDeviceCallback(watch, Handler(Looper.getMainLooper()))
        stop = { audio.unregisterAudioDeviceCallback(watch) }
    }

    /** Android 5.1 (the 2016 stick) can't list its sound devices: Bluetooth's own word for it. */
    private fun watchBluetooth() {
        val watch = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                // From connected to anything else; a try at connecting that fails isn't one.
                if (i.getIntExtra(WAS, -1) == CONNECTED && i.getIntExtra(IS, -1) != CONNECTED) left()
            }
        }
        app.registerReceiver(watch, IntentFilter(CHANGED))
        stop = { app.unregisterReceiver(watch) }
    }

    fun release() { runCatching { stop() }; stop = {} }

    private companion object {
        // BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED and BluetoothProfile's extras and state.
        const val CHANGED = "android.bluetooth.a2dp.profile.action.CONNECTION_STATE_CHANGED"
        const val WAS = "android.bluetooth.profile.extra.PREVIOUS_STATE"
        const val IS = "android.bluetooth.profile.extra.STATE"
        const val CONNECTED = 2
        // AudioDeviceInfo's kinds: Bluetooth sound (A2DP), hearing aid, Bluetooth LE headset.
        val WORN = setOf(8, 23, 26)
    }
}
