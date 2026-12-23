package app.stremiolite

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color

/** Classic's colours, and the text size and clock chosen in Settings. */
object Look {
    class Theme(
        val name: String,
        val background: Int,
        val text: Int,
        val dim: Int,
        val title: Int,
        val bar: Int,
        val barText: Int,
    ) {
        /** Row text: normal, and dark on the highlight bar. */
        val label = ColorStateList(arrayOf(intArrayOf(android.R.attr.state_selected), intArrayOf()), intArrayOf(barText, text))
        val detail = ColorStateList(arrayOf(intArrayOf(android.R.attr.state_selected), intArrayOf()), intArrayOf(barText, dim))
    }

    /** Classic is amber on black (the other themes, and making your own, went in build 598). */
    val AMBER = Theme("Amber", Color.rgb(16, 10, 0), Color.rgb(255, 176, 0), Color.rgb(190, 120, 0), Color.rgb(255, 214, 102), Color.rgb(255, 176, 0), Color.BLACK)

    class Size(val name: String, val sp: Float)

    val sizes = listOf(Size("Small", 16f), Size("Medium", 20f), Size("Large", 24f), Size("Extra large", 28f))

    private fun prefs(c: Context) = Profiles.prefsFor(c, "settings")

    fun theme(c: Context): Theme = if (PosterHome.on(c)) Board.THEME else AMBER
    fun size(c: Context): Size = sizes.getOrElse(prefs(c).getInt("textSize", 1)) { sizes[1] }

    /** Rules, title bar and key hints: the plain ones. */
    private val PLAIN = Rice.Config()
    @Suppress("UNUSED_PARAMETER") fun rice(c: Context): Rice.Config = PLAIN

    fun nextSize(c: Context) = prefs(c).edit().putInt("textSize", (sizes.indexOf(size(c)) + 1) % sizes.size).apply()

    /** Clock in the bottom-right corner; the pattern is for java.text.SimpleDateFormat, empty = off. */
    class Clock(val name: String, val pattern: String)

    val clocks = listOf(
        Clock("Day/month, 24 h", "dd/MM HH:mm"),
        Clock("Weekday, day/month, 24 h", "EEE dd/MM HH:mm"),
        Clock("Time only, 24 h", "HH:mm"),
        Clock("Day/month, 12 h", "dd/MM h:mm a"),
        Clock("Off", ""),
        // With seconds (added after "Off" so existing choices keep their place in the shared settings).
        Clock("Day/month, 24 h, seconds", "dd/MM HH:mm:ss"),
        Clock("Weekday, day/month, 24 h, seconds", "EEE dd/MM HH:mm:ss"),
        Clock("Time only, 24 h, seconds", "HH:mm:ss"),
        Clock("Day/month, 12 h, seconds", "dd/MM h:mm:ss a"),
    )

    fun clock(c: Context): Clock = clocks.getOrElse(prefs(c).getInt("clock", 0)) { clocks[0] }
    fun nextClock(c: Context) {
        prefs(c).edit().putInt("clock", (clocks.indexOf(clock(c)) + 1) % clocks.size).apply()
        Settings.syncOut(c)
    }
}
