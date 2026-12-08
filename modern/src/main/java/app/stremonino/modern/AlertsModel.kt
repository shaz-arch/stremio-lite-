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

    // The feed is read once per change (the Basket asks for it on every redraw).
    private var lastRaw: String? = null
    private var lastAlerts: List<Alerts.Alert> = emptyList()
    fun alerts(): List<Alerts.Alert> {
        val raw = AccountLibrary.raw(Alerts.ID)
        if (raw !== lastRaw || lastRaw == null) { lastAlerts = Alerts.read(raw).alerts; lastRaw = raw }
        return lastAlerts
    }

    /**
     * "Act on": a stream turning up (Ready), a title checked in Check out or added from your
     * watchlist, something that stopped playing, and anything about a title you've pinned. The rest
     * (dates set or moved, moves between lists) is for info.
     */
    fun act(a: Alerts.Alert, pins: Set<String> = pins()): Boolean =
        a.kind == "watchlist" || a.kind == "episode" || a.id.substringBefore(':') in pins ||
            (a.kind == "where" && a.text.endsWith("to Ready")) ||
            (a.kind == "status" && (a.text.startsWith("a stream turned up") || a.text.startsWith("no longer plays") || a.text.startsWith("checked:")))

    private fun pins() = app.stremiolite.Pinned.ids(AccountLibrary.raw(app.stremiolite.Pinned.ID))

    /**
     * Act-on alerts that still need you: kept at the top until you've dealt with the title (it left
     * Ready or Check out), or, for the rest, until you've seen them.
     */
    fun pending(): List<Alerts.Alert> {
        val pins = pins()
        val q = MyQueue.lists().folders
        val ready = q[Queue.Folder.READY].orEmpty().map { it.titleId }.toSet() + q[Queue.Folder.NEXT].orEmpty().map { it.titleId }
        val basket = q[Queue.Folder.BASKET].orEmpty().map { it.titleId }.toSet()
        val s = seen()
        return alerts().filter { act(it, pins) }.filter { a ->
            val id = a.id.substringBefore(':')
            when {
                a.kind == "watchlist" || a.text.startsWith("checked:") -> id in basket
                a.text.startsWith("a stream turned up") -> id in ready || id in basket
                a.kind == "where" -> id in q[Queue.Folder.READY].orEmpty().map { it.titleId }
                else -> a.at > s
            }
        }.distinctBy { it.id.substringBefore(':') + "|" + it.kind }
    }

    fun actCount() = pending().size

    /** The Basket tab's count: act-on alerts you haven't seen yet (info alerts don't count). */
    fun newCount() = seen().let { s -> val pins = pins(); alerts().count { it.at > s && act(it, pins) } }

    fun infoNew() = seen().let { s -> val pins = pins(); alerts().count { it.at > s && !act(it, pins) } }

    fun items(): List<Queue.Item> = alerts().map { Queue.Item(it.key, it.type, it.name, "", it.text, it.id.substringBefore(':')) }

    /** The feed by day ("Today", "Yesterday", "Mon 30 Nov"), newest first; new ones marked. */
    fun groups(): List<Pair<String, List<Queue.Item>>> {
        val s = seen()
        val top = pending()
        val keys = top.map { it.key }.toSet()
        val head = if (top.isEmpty()) emptyList() else listOf("To act on" to top.map { a ->
            Queue.Item(a.key, a.type, a.name, "", (if (a.at > s) "● " else "") + a.text + " · " + Alerts.dayName(a.at).lowercase(), a.id.substringBefore(':'))
        })
        // Below them, the week's news (older info is left out: it was turning into a log).
        val week = System.currentTimeMillis() - 7 * 86_400_000L
        val pins = pins()
        return head + alerts().filter { it.key !in keys && (it.at > week || act(it, pins)) }.groupBy { Alerts.dayName(it.at) }.map { (day, l) ->
            day to l.map { a -> Queue.Item(a.key, a.type, a.name, "", (if (a.at > s) "● " else "") + a.text, a.id.substringBefore(':')) }
        }
    }

    /** One alert for something that happened (a title added from your watchlist, say). */
    fun add(kind: String, id: String, type: String, name: String, text: String) {
        val raw = AccountLibrary.raw(Alerts.ID)
        AccountLibrary.put(Account.authKey, Alerts.record(raw, Alerts.add(raw, Alerts.Alert("$kind|$id", System.currentTimeMillis(), kind, id, type, name, text))))
    }

    fun clear() = AccountLibrary.put(Account.authKey, Alerts.record(AccountLibrary.raw(Alerts.ID), Alerts.cleared(AccountLibrary.raw(Alerts.ID))))

    private val place = mapOf(
        WFolder.NEXT to "Next watch", WFolder.READY to "Ready", WFolder.WAITING to "Waiting", WFolder.CHECKOUT to "Checkout",
    )

    /**
     * Compares what the Basket shows now with last time: the feed's record with what changed added,
     * or null if nothing did. Only reads, so it can run off the screen's thread; put the result on
     * the account on the screen's thread.
     */
    fun logRecord(all: Map<WFolder, List<Queue.Item>>): org.json.JSONObject? {
        if (Account.authKey == null) return null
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
        if (facts.isEmpty()) return null
        val raw = AccountLibrary.raw(Alerts.ID)
        val s = Alerts.observe(raw, facts) ?: return null
        return Alerts.record(raw, s)
    }
}
