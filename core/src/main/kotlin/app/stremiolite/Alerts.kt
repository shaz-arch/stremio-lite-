package app.stremiolite

import org.json.JSONArray
import org.json.JSONObject

/**
 * Alerts: what changed in your Basket, newest first. A title checked in Check out, one moved
 * from Next watch to Waiting, a stream turning up (Ready), a release or streaming date set or
 * moved, a show's next episode or season dated.
 *
 * Kept on the Stremio account as one hidden record (like [NextWatch]), so every device shows the
 * same feed. Changes are found by comparing what's known now with the last [facts] (also in the
 * record, so two devices share one baseline); each alert has a [Alert.key] built from what
 * changed, so the same change seen by two devices is one alert. Alerts older than [KEEP_DAYS]
 * days fall off.
 */
object Alerts {
    const val ID = "stremiolite:alerts"
    private const val KEEP_DAYS = 30
    private const val MAX = 200
    private const val MAX_FACTS = 800

    class Alert(val key: String, val at: Long, val kind: String, val id: String, val type: String, val name: String, val text: String) {
        fun json(): JSONObject = JSONObject().put("k", key).put("at", at).put("kind", kind).put("id", id).put("type", type).put("name", name).put("text", text)
    }

    /** Something known about a title now: [field] ("status", "date", "next"…) and its [value]. */
    class Fact(val id: String, val type: String, val name: String, val field: String, val value: String,
               /** The alert when it changes (given the old value, "" the first time it's seen). */
               val text: (old: String) -> String?,
               /** Alert the first time it's seen too (a title just checked), not only on a change. */
               val firstToo: Boolean = false)

    class State(val alerts: List<Alert>, val facts: Map<String, String>)

    fun read(raw: String?): State {
        val o = raw?.let { runCatching { JSONObject(JSONObject(it).optString("name")) }.getOrNull() } ?: return State(emptyList(), emptyMap())
        val alerts = o.optJSONArray("alerts")?.let { a ->
            (0 until a.length()).mapNotNull { a.optJSONObject(it) }.map {
                Alert(it.optString("k"), it.optLong("at"), it.optString("kind"), it.optString("id"), it.optString("type"), it.optString("name"), it.optString("text"))
            }
        }.orEmpty()
        val facts = LinkedHashMap<String, String>()
        o.optJSONObject("facts")?.let { f -> f.keys().forEach { k -> facts[k] = f.optString(k) } }
        return State(alerts, facts)
    }

    fun record(base: String?, s: State, now: Long = System.currentTimeMillis()): JSONObject {
        val keep = now - KEEP_DAYS * 86_400_000L
        val alerts = s.alerts.filter { it.at >= keep }.sortedByDescending { it.at }.distinctBy { it.key }.take(MAX)
        val facts = s.facts.entries.toList().takeLast(MAX_FACTS)
        val o = JSONObject()
            .put("alerts", JSONArray().apply { alerts.forEach { put(it.json()) } })
            .put("facts", JSONObject().apply { facts.forEach { (k, v) -> put(k, v) } })
        val item = base?.let { runCatching { JSONObject(it) }.getOrNull() } ?: Sync.newItem(ID, "other", "{}")
        return item.put("name", o.toString()).put("removed", true).put("temp", false).put("_mtime", Sync.iso(now))
    }

    /**
     * Compares [facts] with what was last known: new alerts for what changed, and the facts kept.
     * The very first time (nothing known yet) it only takes note, so you don't get a flood.
     * Null when nothing changed (no need to write).
     */
    fun observe(raw: String?, facts: List<Fact>, now: Long = System.currentTimeMillis()): State? {
        val s = read(raw)
        val first = s.facts.isEmpty()
        val known = LinkedHashMap(s.facts)
        val added = mutableListOf<Alert>()
        var changed = false
        facts.forEach { f ->
            val k = f.id + "|" + f.field
            val old = known[k]
            if (old == f.value) return@forEach
            known.remove(k); known[k] = f.value
            changed = true
            if (first) return@forEach
            if (old == null && !f.firstToo) return@forEach
            val text = f.text(old.orEmpty()) ?: return@forEach
            added += Alert("$k|${f.value}", now, f.field, f.id, f.type, f.name, text)
        }
        if (!changed) return null
        val seen = s.alerts.map { it.key }.toSet()
        return State(added.filter { it.key !in seen } + s.alerts, known)
    }

    /** One alert for something that happened (not a change in a fact): a title moved, say. */
    fun add(raw: String?, a: Alert): State {
        val s = read(raw)
        return if (s.alerts.any { it.key == a.key }) s else State(listOf(a) + s.alerts, s.facts)
    }

    /** The feed emptied (what's known stays, so nothing old comes back). */
    fun cleared(raw: String?): State = State(emptyList(), read(raw).facts)

    /** "Today", "Yesterday", "Mon 30 Nov": the heading an alert sits under. */
    fun dayName(at: Long, now: Long = System.currentTimeMillis()): String {
        val tz = java.util.TimeZone.getDefault()
        fun day(t: Long) = (t + tz.getOffset(t)) / 86_400_000L
        return when (day(now) - day(at)) {
            0L -> "Today"
            1L -> "Yesterday"
            else -> java.text.SimpleDateFormat("EEE d MMM", java.util.Locale.UK).format(java.util.Date(at))
        }
    }
}
