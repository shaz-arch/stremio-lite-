package app.stremiolite

import android.content.Context

/**
 * Basket › Log on Classic (called Alerts before): the feed of what changed (moves, checks, dates), shared on your
 * account with Modern ([Alerts]), newest first by day. Opening it marks them seen on this device.
 */
object AlertsList {
    private fun raw(c: Context) = History.rawRemote(c, Alerts.ID)
    private fun prefs(c: Context) = c.getSharedPreferences("alerts", Context.MODE_PRIVATE)
    private fun seen(c: Context) = prefs(c).getLong("seen", 0L)

    fun summary(c: Context): String {
        val list = Alerts.read(raw(c)).alerts
        val n = seen(c).let { s -> list.count { it.at > s } }
        return (if (n > 0) "$n new" else if (list.isEmpty()) "nothing yet" else "nothing new") + "  ►"
    }

    fun screen(app: MainActivity): Screen {
        val s = seen(app)
        val list = Alerts.read(raw(app)).alerts
        prefs(app).edit().putLong("seen", System.currentTimeMillis()).apply()
        if (list.isEmpty()) return Screen("Log", listOf(Row("Nothing yet: moves, checks and new dates show here.")))
        val rows = mutableListOf<Row>()
        list.groupBy { Alerts.dayName(it.at) }.forEach { (day, l) ->
            rows += Row("──── $day ────")
            l.forEach { a ->
                rows += Row((if (a.at > s) "● " else "") + a.name, a.text + "  ►", opens = {
                    Details.screenFor(app, a.id.substringBefore(':'), a.type, a.name, "") ?: Screen(a.name, listOf(Row("Your add-ons are still loading. Try again in a moment.")))
                }).about(a.id, a.type, a.name, strip = true)
            }
        }
        rows += Row("────────────────────")
        rows += Row("Clear the log", "►", opens = {
            confirmScreen(app, "Clear the log?", "Clears all ${list.size} entries, on every device.", "Yes, clear all ${list.size}") {
                History.putRemote(app, Alerts.record(raw(app), Alerts.cleared(raw(app)))); app.toast("Log cleared"); app.back(); app.back()
            }
        })
        return Screen("Log", rows)
    }
}
