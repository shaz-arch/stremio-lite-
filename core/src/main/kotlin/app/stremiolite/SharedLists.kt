package app.stremiolite

import org.json.JSONArray
import org.json.JSONObject

/**
 * Shared lists (movie nights): a list one person makes, others join with a 6-letter code, everyone
 * adds titles to and votes on. They live on Stremonino's small list service ([BASE]); each member is
 * only a display name and a random token there (no Stremio keys, debrid keys or emails ever go).
 *
 * Which lists you're in (and your token for each) is a hidden record on your own Stremio account,
 * so all your devices are in them with you.
 */
object SharedLists {
    const val BASE = "https://stremonino-lists.stremonino.workers.dev"
    const val ID = "stremiolite:sharedlists"

    /** You in one list: [token] is your private key to it; [me] your display name there. */
    class Membership(val list: String, val member: String, val token: String, val name: String, val me: String) {
        fun json(): JSONObject = JSONObject().put("list", list).put("member", member).put("token", token).put("name", name).put("me", me)
    }

    class Item(val title: String, val type: String, val name: String, val year: String, val by: String, val byName: String,
               val added: Long, val watched: Long, val votes: Int, val voters: List<String>, val mine: Boolean)

    class Person(val id: String, val name: String)

    class View(val id: String, val name: String, val code: String, val owner: String, val me: String, val members: List<Person>, val items: List<Item>) {
        val isOwner get() = owner == me
        /** Still to watch, most votes first (then the oldest added). */
        val toWatch get() = items.filter { it.watched == 0L }.sortedWith(compareByDescending<Item> { it.votes }.thenBy { it.added })
        val watchedTogether get() = items.filter { it.watched > 0L }.sortedByDescending { it.watched }
        fun canRemove(i: Item) = isOwner || i.by == me
    }

    // ---- your memberships, on your account ----------------------------------------------------

    fun memberships(raw: String?): List<Membership> {
        val name = raw?.let { runCatching { JSONObject(it).optString("name") }.getOrNull() } ?: return emptyList()
        val a = runCatching { JSONArray(name) }.getOrNull() ?: return emptyList()
        return (0 until a.length()).mapNotNull { a.optJSONObject(it) }.map {
            Membership(it.optString("list"), it.optString("member"), it.optString("token"), it.optString("name"), it.optString("me"))
        }.filter { it.list.isNotEmpty() && it.token.isNotEmpty() }.distinctBy { it.list }
    }

    fun record(raw: String?, list: List<Membership>): JSONObject {
        val item = raw?.let { runCatching { JSONObject(it) }.getOrNull() } ?: Sync.newItem(ID, "other", "[]")
        return item.put("name", JSONArray().apply { list.forEach { put(it.json()) } }.toString())
            .put("removed", true).put("temp", false).put("_mtime", Sync.iso(System.currentTimeMillis()))
    }

    fun with(raw: String?, m: Membership) = record(raw, memberships(raw).filter { it.list != m.list } + m)
    fun without(raw: String?, list: String) = record(raw, memberships(raw).filter { it.list != list })

    // ---- the service (all blocking) -----------------------------------------------------------

    /** The service said no: its own words (e.g. "No list has that code"). [gone]: you're no longer in it. */
    class Refused(message: String, val gone: Boolean, val status: Int = 400) : Exception(message)

    private fun call(method: String, path: String, body: JSONObject? = null, token: String? = null): JSONObject =
        try { call1(method, path, body, token) } catch (e: Refused) {
            // A hiccup on the service's side (not a "no"): once more after a moment.
            if (e.status < 500) throw e
            Thread.sleep(1500)
            call1(method, path, body, token)
        }

    private fun call1(method: String, path: String, body: JSONObject?, token: String?): JSONObject {
        val (code, text) = Http.sendJson(BASE + path, method, body?.toString(), timeoutMs = 20_000,
            headers = if (token != null) kotlin.collections.mapOf("Authorization" to "Bearer $token") else emptyMap())
        val o = runCatching { JSONObject(text) }.getOrNull()
        if (code >= 400) throw Refused(o?.optString("error")?.ifEmpty { null } ?: "The list service answered $code", code == 403 || code == 404, code)
        return o ?: throw Refused("The list service gave an odd answer", false, 502)
    }
    private fun enc(s: String) = java.net.URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    fun create(name: String, me: String): Membership {
        val o = call("POST", "/lists", JSONObject().put("name", name).put("me", me))
        return Membership(o.getString("list"), o.getString("member"), o.getString("token"), name.trim(), me.trim())
    }

    fun join(code: String, me: String): Membership {
        val o = call("POST", "/join", JSONObject().put("code", code).put("me", me))
        return Membership(o.getString("list"), o.getString("member"), o.getString("token"), o.optString("name"), me.trim())
    }

    fun load(m: Membership): View = parse(call("GET", "/lists/" + m.list, token = m.token))
    fun add(m: Membership, title: String, type: String, name: String, year: String): View =
        parse(call("POST", "/lists/${m.list}/items", JSONObject().put("title", title).put("type", type).put("name", name).put("year", year), m.token))
    fun remove(m: Membership, title: String): View = parse(call("DELETE", "/lists/${m.list}/items/" + enc(title), token = m.token))
    fun vote(m: Membership, title: String): View = parse(call("POST", "/lists/${m.list}/votes/" + enc(title), JSONObject(), m.token))
    fun watched(m: Membership, title: String): View = parse(call("POST", "/lists/${m.list}/watched/" + enc(title), JSONObject(), m.token))
    fun newCode(m: Membership): View = parse(call("POST", "/lists/${m.list}/code", JSONObject(), m.token))
    fun rename(m: Membership, name: String): View = parse(call("POST", "/lists/${m.list}/name", JSONObject().put("name", name), m.token))
    fun removeMember(m: Membership, member: String): View = parse(call("DELETE", "/lists/${m.list}/members/" + enc(member), token = m.token))
    fun leave(m: Membership) { call("POST", "/lists/${m.list}/leave", JSONObject(), m.token) }
    fun delete(m: Membership) { call("DELETE", "/lists/" + m.list, token = m.token) }

    fun parse(o: JSONObject): View {
        fun arr(k: String) = o.optJSONArray(k)?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) } }.orEmpty()
        return View(
            o.optString("id"), o.optString("name"), o.optString("code"), o.optString("owner"), o.optString("me"),
            arr("members").map { Person(it.optString("id"), it.optString("name")) },
            arr("items").map { i ->
                Item(i.optString("title"), i.optString("type"), i.optString("name"), i.optString("year"), i.optString("by"), i.optString("byName"),
                    i.optLong("added"), i.optLong("watched"), i.optInt("votes"),
                    i.optJSONArray("voters")?.let { a -> (0 until a.length()).map { a.optString(it) } }.orEmpty(), i.optBoolean("mine"))
            },
        )
    }

    /** What to send someone so they can join. */
    fun invite(v: View, appName: String = "Stremonino") =
        "Join my $appName list \"${v.name}\": in Basket › Shared lists › Join a list, type the code ${v.code}\n" +
            "Don't have $appName? ${AppLinks.PAGE}"
}
