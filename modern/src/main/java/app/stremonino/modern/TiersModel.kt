package app.stremonino.modern

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.stremiolite.AccountLibrary
import app.stremiolite.Tiers

/** Your tiers ([Tiers], on the account): read (cached by the record), set, and the Rotation's picks now. */
object TiersModel {
    private var seenRaw: String? = null
    private var seen: List<Tiers.Entry> = emptyList()
    private var byId: Map<String, Tiers.Entry> = emptyMap()

    fun all(): List<Tiers.Entry> {
        val raw = AccountLibrary.raw(Tiers.ID)
        if (raw !== seenRaw) { seenRaw = raw; seen = Tiers.parse(raw); byId = seen.associateBy { it.id } }
        return seen
    }

    fun of(id: String): Tiers.Entry? { all(); return byId[id] }

    fun set(id: String, type: String, name: String, tier: String?, whens: Set<String>) {
        if (Account.authKey == null) return
        AccountLibrary.put(Account.authKey, Tiers.set(AccountLibrary.raw(Tiers.ID), id, type, name, tier, whens))
    }

    /** Each part of the day's Sample, once found (by the banner's key). */
    val samples = java.util.concurrent.ConcurrentHashMap<String, ListSuggest.Pick>()
    /** The banner's picks and its "whilst you wait" for each part of the day (by the banner's key). */
    val shopped = java.util.concurrent.ConcurrentHashMap<String, List<ListSuggest.Pick>>()
    val whilst = java.util.concurrent.ConcurrentHashMap<String, Pair<String, ListSuggest.Pick>>()

    /** The occasion chosen on the Rotation banner, kept until the next part of the day. */
    private var occasionFor by mutableStateOf("")
    private var chosen by mutableStateOf<String?>(null)

    private fun partKey(): String {
        val c = java.util.Calendar.getInstance()
        return c.get(java.util.Calendar.DAY_OF_YEAR).toString() + ":" + Tiers.partOf(c.get(java.util.Calendar.HOUR_OF_DAY))
    }
    var occasion: String?
        get() = if (occasionFor == partKey()) chosen else null
        set(v) { chosen = v; occasionFor = partKey() }

    class Now(val part: String, val weekend: Boolean, val label: String, val seed: Long)

    fun now(): Now {
        val c = java.util.Calendar.getInstance()
        val part = Tiers.partOf(c.get(java.util.Calendar.HOUR_OF_DAY))
        val dow = c.get(java.util.Calendar.DAY_OF_WEEK)
        val weekend = dow == java.util.Calendar.SATURDAY || dow == java.util.Calendar.SUNDAY
        val day = java.text.SimpleDateFormat("EEEE", java.util.Locale.UK).format(c.time)
        val partWord = when (part) { Tiers.MORNING -> "morning"; Tiers.DAYTIME -> "afternoon"; else -> "evening" }
        val seed = c.get(java.util.Calendar.YEAR) * 1000L + c.get(java.util.Calendar.DAY_OF_YEAR) * 3L + part.hashCode()
        return Now(part, weekend, "$day $partWord", seed)
    }

    /** The banner's picks now, and the tier they lead with. */
    fun rotation(): Pair<String, List<Tiers.Entry>> {
        val n = now()
        val occ = occasion
        val mine = Routine.lead(n.part)
        val lead = Tiers.order(n.part, occ, mine).first()
        return lead to Tiers.rotation(all().filter { playable(it) }, n.part, n.weekend, occ, 3, n.seed, mine, Routine.noMorningFilms)
    }

    /**
     * Whether [e] can be put on now, as far as is known: not a film still only in cinemas (or not out at
     * all), and not a show you're caught up on that's waiting for new episodes. Unknown counts as yes.
     */
    fun playable(e: Tiers.Entry): Boolean {
        val today = System.currentTimeMillis()
        val region = Shared.text("watchRegion").ifEmpty { "GB" }
        if (e.type == "movie") {
            if (app.stremiolite.WhereToWatch.known("movie", e.id, region)?.notOutYet(today) == true) return false
            return app.stremiolite.NextStatus.of(e.id)?.let { it.group == app.stremiolite.NextStatus.Group.READY } ?: true
        }
        val key = Library.info(e.id)?.videoId?.takeIf { ':' in it } ?: return true
        return app.stremiolite.NextStatus.of(key)?.let { it.group == app.stremiolite.NextStatus.Group.READY } ?: true
    }
}
