package app.stremonino.modern

import app.stremiolite.AccountLibrary
import app.stremiolite.Moments

/** Your moments (the shared [Moments], on the account): read and saved. */
object MomentsModel {
    fun of(video: String): List<Moments.Moment> = Moments.of(AccountLibrary.raw(Moments.ID), video)

    fun add(video: String, at: Long, name: String): Boolean {
        val key = Account.authKey ?: return false
        val day = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.UK).format(java.util.Date())
        AccountLibrary.put(key, Moments.add(AccountLibrary.raw(Moments.ID), Moments.Moment(video, at, name, day)))
        return true
    }

    fun clear(video: String) {
        val key = Account.authKey ?: return
        AccountLibrary.put(key, Moments.clear(AccountLibrary.raw(Moments.ID), video))
    }

    /** "12 Dec" from the saved day. */
    fun day(d: String): String = runCatching {
        val p = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.UK).parse(d)!!
        java.text.SimpleDateFormat("d MMM", java.util.Locale.UK).format(p)
    }.getOrDefault(d)
}
