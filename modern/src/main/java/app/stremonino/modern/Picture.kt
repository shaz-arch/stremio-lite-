package app.stremonino.modern

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import app.stremiolite.Best

/**
 * What this TV (or phone) can show and play, read once from the device itself: the screen's biggest
 * picture and HDR, the hardware decoders, and the sound formats the TV or soundbar takes as they are.
 * Play best picks from it ([Best.device]). Picture is kept on this device: Auto (what it found), or
 * held at 1080p, or 4K let through.
 */
object Picture {
    /** What was found on this device. */
    class Found(
        val screenHeight: Int,
        val hdr10Screen: Boolean,
        val dvScreen: Boolean,
        val hevc4k: Boolean,
        val hevc10: Boolean,
        val av1: Boolean,
        val dvDecoder: Boolean,
        val sound: Set<String>,
        val soundKnown: Boolean,
    )

    const val AUTO = 0
    const val UP_TO_1080 = 1
    const val UP_TO_4K = 2
    val modeNames = listOf("Auto", "Up to 1080p", "Up to 4K")

    var mode by mutableIntStateOf(AUTO)
        private set
    /** Goes up when the picture rules change, so lines showing them redraw. */
    var version by mutableIntStateOf(0)
        private set
    var found: Found? = null
        private set

    private lateinit var prefs: android.content.SharedPreferences

    fun init(c: Context) {
        prefs = c.getSharedPreferences("picture", Context.MODE_PRIVATE)
        mode = prefs.getInt("mode", AUTO).coerceIn(0, 2)
        found = runCatching { read(c) }.getOrNull()
        apply()
    }

    fun nextMode() {
        mode = (mode + 1) % 3
        prefs.edit().putInt("mode", mode).apply()
        apply()
    }

    private fun apply() {
        val f = found
        Best.device = if (f == null) Best.Device.OLD_STICK else Best.Device(
            known = true,
            fourK = when (mode) { UP_TO_1080 -> false; UP_TO_4K -> true; else -> f.screenHeight >= 2160 && f.hevc4k },
            hdr10 = f.hdr10Screen && f.hevc10,
            dolbyVision = f.dvScreen && f.dvDecoder,
            hevc10 = f.hevc10,
            av1 = f.av1,
            passthrough = f.sound,
        )
        version++
    }

    /** "Up to 4K · HDR10 · Dolby Vision": what Play best goes for now. */
    fun summary(): String {
        val d = Best.device
        if (!d.known) return "1080p"
        return listOfNotNull(
            if (d.fourK) "up to 4K" else "up to 1080p",
            "HDR10".takeIf { d.hdr10 },
            "Dolby Vision".takeIf { d.dolbyVision },
            "Atmos".takeIf { "ATMOS" in d.passthrough },
        ).joinToString(" · ")
    }

    private fun read(c: Context): Found {
        // The screen: its biggest mode, and the HDR kinds it shows.
        val wm = c.getSystemService(Context.WINDOW_SERVICE) as android.view.WindowManager
        @Suppress("DEPRECATION") val display: android.view.Display = wm.defaultDisplay
        val height = display.supportedModes.maxOfOrNull { minOf(it.physicalWidth, it.physicalHeight) } ?: 1080
        @Suppress("DEPRECATION") val hdrTypes = display.hdrCapabilities?.supportedHdrTypes?.toSet().orEmpty()
        val hdr10Screen = android.view.Display.HdrCapabilities.HDR_TYPE_HDR10 in hdrTypes
        val dvScreen = android.view.Display.HdrCapabilities.HDR_TYPE_DOLBY_VISION in hdrTypes

        // The decoders: hardware ones only (software decoding 4K or AV1 won't keep up on a stick).
        val decoders = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.filter { !it.isEncoder && hardware(it) }
        fun caps(type: String) = decoders.mapNotNull { info ->
            info.supportedTypes.firstOrNull { it.equals(type, ignoreCase = true) }?.let { runCatching { info.getCapabilitiesForType(it) }.getOrNull() }
        }
        val hevc = caps("video/hevc")
        val hevc4k = hevc.any { it.videoCapabilities?.isSizeSupported(3840, 2160) == true }
        val hevc10 = hevc.any { cc -> cc.profileLevels.any { it.profile == MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10 || it.profile == MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10HDR10 } }
        val av1 = caps("video/av01").isNotEmpty()
        val dvDecoder = caps("video/dolby-vision").isNotEmpty()

        // The sound: what the HDMI output (TV or soundbar) says it takes as it is.
        val am = c.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val hdmi = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).filter {
            it.type == AudioDeviceInfo.TYPE_HDMI || it.type == AudioDeviceInfo.TYPE_HDMI_ARC || (Build.VERSION.SDK_INT >= 31 && it.type == AudioDeviceInfo.TYPE_HDMI_EARC)
        }
        val encodings = hdmi.flatMap { it.encodings.toList() }.toSet()
        val sound = buildSet {
            if (AudioFormat.ENCODING_AC3 in encodings) add("AC3")
            if (AudioFormat.ENCODING_E_AC3 in encodings) add("EAC3")
            if (Build.VERSION.SDK_INT >= 28 && AudioFormat.ENCODING_E_AC3_JOC in encodings) add("ATMOS")
            if (AudioFormat.ENCODING_DTS in encodings || AudioFormat.ENCODING_DTS_HD in encodings) add("DTS")
            if (AudioFormat.ENCODING_DOLBY_TRUEHD in encodings) { add("TRUEHD"); add("ATMOS") }
        }
        return Found(height, hdr10Screen, dvScreen, hevc4k, hevc10, av1, dvDecoder, sound, soundKnown = hdmi.isNotEmpty())
    }

    private fun hardware(i: MediaCodecInfo): Boolean =
        if (Build.VERSION.SDK_INT >= 29) i.isHardwareAccelerated
        else !i.name.startsWith("OMX.google.", ignoreCase = true) && !i.name.startsWith("c2.android.", ignoreCase = true)
}

/** You › Streams › What this TV plays. */
object PicturePage : Page()
