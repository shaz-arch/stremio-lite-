package app.stremonino.modern

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import app.stremiolite.AccountLibrary
import org.json.JSONObject

/**
 * Not for me: titles you started and stopped early because they weren't for you. One press takes a
 * title off Continue watching and out of the Basket's folders, and keeps it here (Your scores › Not
 * for me). Kept on the account, so every device has it; what Your Top 10 and the kind gate learn from.
 */
object NotForMe {
    const val ID = "stremiolite:notforme"

    class Item(val id: String, val type: String, val name: String, val at: Long, val stoppedAt: Int)

    var version by mutableIntStateOf(0)
        private set

    private fun all(): JSONObject = runCatching {
        JSONObject(JSONObject(AccountLibrary.raw(ID) ?: return JSONObject()).optString("name").ifEmpty { "{}" })
    }.getOrDefault(JSONObject())

    fun items(): List<Item> = runCatching {
        val o = all()
        o.keys().asSequence().mapNotNull { k -> o.optJSONObject(k)?.let { Item(k, it.optString("type"), it.optString("name"), it.optLong("at"), it.optInt("pct")) } }
            .sortedByDescending { it.at }.toList()
    }.getOrDefault(emptyList())

    fun has(id: String) = all().has(id)

    /** Kinds you've given up on, and how often (for the kind gate). */
    fun ids(): Set<String> = all().keys().asSequence().toHashSet()

    private fun save(o: JSONObject) {
        val base = AccountLibrary.raw(ID)?.let { runCatching { JSONObject(it) }.getOrNull() } ?: app.stremiolite.Sync.newItem(ID, "other", "{}")
        AccountLibrary.put(Account.authKey, base.put("name", o.toString()).put("removed", true).put("temp", false)
            .put("_mtime", app.stremiolite.Sync.iso(System.currentTimeMillis())))
        version++
    }

    /** Not for me: off Continue watching, out of Next watch, Waiting, the Basket and Checkout; kept here. */
    fun add(id: String, type: String, name: String, pct: Int) {
        val k = Account.authKey
        runCatching { MyQueue.removeFromContinue(id) }
        runCatching {
            AccountLibrary.put(k, app.stremiolite.Queue.withoutNext(AccountLibrary.raw(app.stremiolite.NextWatch.ID), id))
            AccountLibrary.put(k, app.stremiolite.Queue.withoutWaiting(AccountLibrary.raw(app.stremiolite.WaitingList.ID), id))
        }
        runCatching { MyQueue.outOfBasket(id) }
        // Still counted as not your taste, as before (the Taste record).
        runCatching { k?.let { AccountLibrary.put(it, app.stremiolite.Taste.with(AccountLibrary.raw(app.stremiolite.Taste.ID), id, type, name, app.stremiolite.Taste.DOWN, listOf("left:early"))) } }
        save(all().put(id, JSONObject().put("type", type).put("name", name).put("at", System.currentTimeMillis()).put("pct", pct)))
        app.stremiolite.DebugLog.add("Not for me: $name (stopped at $pct%): off Continue watching and the Basket")
    }

    fun remove(id: String) { val o = all(); o.remove(id); save(o) }

    /** Asked once per title: the stop that asked is remembered here (on this device). */
    fun asked(id: String) = Shared.text("nfmAsked").split(',').contains(id)
    fun markAsked(id: String) {
        val l = Shared.text("nfmAsked").split(',').filter { it.isNotBlank() }
        Shared.putText("nfmAsked", (l.takeLast(300) + id).joinToString(","))
    }
}
