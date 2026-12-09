package app.stremonino.modern

import app.stremiolite.AccountLibrary
import app.stremiolite.Likes

/** Your likes and "Not for me"s (the shared [Likes], on the account): read, set, and For you told. */
object LikesModel {
    private var seenRaw: String? = null
    private var seen: List<Likes.Entry> = emptyList()
    private var byId: Map<String, String> = emptyMap()

    /** Read again only when the account's record has changed (every poster asks). */
    fun all(): List<Likes.Entry> {
        val raw = AccountLibrary.raw(Likes.ID)
        if (raw !== seenRaw) { seenRaw = raw; seen = Likes.parse(raw); byId = seen.associate { it.id to it.verdict } }
        return seen
    }

    /** [Likes.UP], [Likes.DOWN] or null. */
    fun of(id: String): String? { all(); return byId[id] }

    /** Every title you've given a verdict (For you leaves them out: you know them already). */
    fun rated(): Set<String> = all().mapTo(HashSet()) { it.id }

    fun set(id: String, type: String, name: String, verdict: String?) {
        if (Account.authKey == null) return
        AccountLibrary.put(Account.authKey, Likes.set(AccountLibrary.raw(Likes.ID), id, type, name, verdict))
        ForYouModel.likesChanged()
    }

    /** The film or show as a list line or poster shows it. */
    fun meta(e: Likes.Entry) = app.stremiolite.Meta(e.id, e.type, e.name, "", "", "", emptyList(), "", poster = Library.poster(e.id))

    /** The word for a verdict, as the title page and the player show it. */
    fun word(v: String?) = when (v) { Likes.UP -> "Liked"; Likes.DOWN -> "Not for me"; else -> "Like" }
}
