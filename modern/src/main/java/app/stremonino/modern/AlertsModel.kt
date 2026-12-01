package app.stremonino.modern

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.stremiolite.AccountLibrary
import app.stremiolite.Alerts
import app.stremiolite.Following
import app.stremiolite.NextStatus
import app.stremiolite.Queue

/**
 * Basket › Alerts on Modern: the shared [Alerts] feed (on your account, so every device shows the
 * same), and what Modern notices to add to it. Each time the Basket's lists change, what's known
 * about their titles (where each sits, what its check found, its release date, a followed show's
 * next episode) is compared with last time; what changed becomes an alert.
 */
object AlertsModel {
    /** When you last opened Alerts on this device (what's newer is "new"). */
    var seenAt by mutableStateOf(0L)
        private set
    private var loaded = false

    private fun file() = HomeModel.dir?.let { java.io.File(it, "alerts-seen") }

    fun seen(): Long {
        if (!loaded) { loaded = true; seenAt = runCatching { file()?.readText()?.trim()?.toLong() }.getOrNull() ?: 0L }
        return seenAt
    }

    fun markSeen() {
        seenAt = System.currentTimeMillis()
        val t = seenAt
        ModernPlatform.async({ file()?.writeText(t.toString()) }) {}
    }

    fun alerts(): List<Alerts.Alert> = Alerts.read(AccountLibrary.raw(Alerts.ID)).alerts

    fun newCount() = seen().let { s -> alerts().count { it.at > s } }

    fun items(): List<Queue.Item> = alerts().map { Queue.Item(it.key, it.type, it.name, "", it.text, it.id.substringBefore(':')) }

    /** The feed by day ("Today", "Yesterday", "Mon 30 Nov"), newest first; new ones marked. */
    fun groups(): List<Pair<String, List<Queue.Item>>> {
        val s = seen()
        return alerts().groupBy { Alerts.dayName(it.at) }.map { (day, l) ->
            day to l.map { a -> Queue.Item(a.key, a.type, a.name, "", (if (a.at > s) "● " else "") + a.text, a.id.substringBefore(':')) }
        }
    }

    fun clear() = AccountLibrary.put(Account.authKey, Alerts.record(AccountLibrary.raw(Alerts.ID), Alerts.cleared(AccountLibrary.raw(Alerts.ID))))

    private val place = mapOf(
        WFolder.NEXT to "Next watch", WFolder.READY to "Ready", WFolder.WAITING to "Waiting", WFolder.CHECKOUT to "Check out",
    )

    /** Compares what the Basket shows now with last time, and adds what changed to the feed. */
    fun observe(all: Map<WFolder, List<Queue.Item>>) {
        if (Account.authKey == null) return
        val facts = mutableListOf<Alerts.Fact>()
        val day = java.text.SimpleDateFormat("d MMM yyyy", java.util.Locale.UK).apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }
        val seenIds = HashSet<String>()
        place.forEach { (f, label) ->
            all[f].orEmpty().forEach { i ->
                val id = i.titleId.ifEmpty { i.id }
                val name = i.name.replace(Regex("""\s*\(\d{4}[^)]*\)$"""), "")
                // Where it sits: a move between Next watch, Ready, Waiting and Check out.
                if (seenIds.add(id + "|where")) facts += Alerts.Fact(id, i.type, name, "where", label, { old ->
                    if (old.isEmpty()) null else "moved from $old to $label"
                })
                // What its check found (films): checked, a stream turned up, a date for streaming.
                if (':' !in i.id && seenIds.add(id + "|status")) NextStatus.of(i.id)?.let { s ->
                    val now = if (s.group == NextStatus.Group.READY) "plays now" + (s.best.takeIf { it.isNotEmpty() }?.let { " · best $it" } ?: "") else s.detail
                    facts += Alerts.Fact(id, i.type, name, "status", s.group.name + "|" + s.detail, { old ->
                        val was = old.substringBefore('|')
                        when {
                            old.isEmpty() -> "checked: $now"
                            s.group == NextStatus.Group.READY && was != "READY" -> "a stream turned up: $now"
                            was == "READY" && s.group != NextStatus.Group.READY -> "no longer plays: ${s.detail}"
                            else -> "now ${s.detail}"
                        }
                    }, firstToo = f == WFolder.CHECKOUT)
                }
                // Its release date, set or moved.
                if (i.type == "movie" && seenIds.add(id + "|date")) ReleaseInfo.known(id)?.let { d ->
                    val v = if (d > 0) day.format(java.util.Date(d)) else "none"
                    facts += Alerts.Fact(id, i.type, name, "date", v, { old ->
                        when {
                            v == "none" -> "release date taken off"
                            old == "none" -> "release date set: $v"
                            else -> "release date moved: $v (was $old)"
                        }
                    })
                }
            }
        }
        // Followed shows: the next episode or season getting a date, or the date moving.
        WaitingModel.followed().forEach { (id, name) ->
            val full = WaitingModel.show(id) ?: return@forEach
            val next = Following.nextText(full)
            facts += Alerts.Fact(id, "series", name, "next", next, { old ->
                when {
                    next.startsWith("ended") -> null
                    old == "no date yet" -> "dated: $next"
                    else -> "next episode now $next (was $old)"
                }
            })
        }
        if (facts.isEmpty()) return
        val raw = AccountLibrary.raw(Alerts.ID)
        val s = Alerts.observe(raw, facts) ?: return
        AccountLibrary.put(Account.authKey, Alerts.record(raw, s))
    }
}
