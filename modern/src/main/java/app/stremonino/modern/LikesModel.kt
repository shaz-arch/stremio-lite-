package app.stremonino.modern

import app.stremiolite.AccountLibrary
import app.stremiolite.Likes

/** Your likes and "Not for me"s (the shared [Likes], on the account): read, set, and For you told. */
object LikesModel {
    fun all(): List<Likes.Entry> = Likes.parse(AccountLibrary.raw(Likes.ID))

    /** [Likes.UP], [Likes.DOWN] or null. */
    fun of(id: String): String? = all().lastOrNull { it.id == id }?.verdict

    /** Every title you've given a verdict (For you leaves them out: you know them already). */
    fun rated(): Set<String> = all().mapTo(HashSet()) { it.id }

    fun set(id: String, type: String, name: String, verdict: String?) {
        if (Account.authKey == null) return
        AccountLibrary.put(Account.authKey, Likes.set(AccountLibrary.raw(Likes.ID), id, type, name, verdict))
        ForYouModel.likesChanged()
    }

    /** The word for a verdict, as the title page and the player show it. */
    fun word(v: String?) = when (v) { Likes.UP -> "Liked"; Likes.DOWN -> "Not for me"; else -> "Like" }
}
