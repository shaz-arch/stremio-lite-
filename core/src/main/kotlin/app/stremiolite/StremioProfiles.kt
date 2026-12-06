package app.stremiolite

import org.json.JSONObject

/**
 * Stremio's own profiles: several people on one Stremio login, each with their own watch history,
 * Continue watching, library and add-ons, the same ones the official Stremio apps show.
 *
 * Matches what Stremio's open-source core sends (github.com/Stremio/stremio-core:
 * src/types/api/request.rs, src/models/profiles_manager.rs, src/models/ctx/update_profile.rs).
 * Each profile is a sub-account of the main login (its "parent"). The main login's key asks Stremio
 * for a profile's own key ([authenticate]); with that key every other call (library, add-ons) works
 * as that profile, exactly as with a separate login. Not an official public API.
 */
object StremioProfiles {
    /** One profile on the login. [master] is the main login itself ("Master Profile" in Stremio). */
    class Sub(val id: String, val name: String, val hasPin: Boolean, val locked: Boolean, val avatar: Int?, val master: Boolean)

    /**
     * The login's profiles. [userId] is the account [info] was asked with (a profile's own id when
     * asked with a profile's key); [masterId] the main login's; [allowed] how many profiles Stremio
     * allows on it (null if it didn't say).
     */
    class Info(val userId: String, val masterId: String, val email: String, val allowed: Int?, val subs: List<Sub>)

    fun info(authKey: String): Info {
        val u = Stremio.call("getUser", JSONObject().put("type", "GetUser").put("authKey", authKey))
        return parse(u)
    }

    /** Reads a Stremio user record (its "premiumPrefs.userProfiles" and "features.profiles"). */
    fun parse(u: JSONObject): Info {
        val id = u.optString("_id")
        val master = u.optString("parent_id").takeIf { it.isNotEmpty() && it != "null" } ?: id
        val prefs = u.optJSONObject("premiumPrefs") ?: u.optJSONObject("premium_prefs")
        val map = prefs?.optJSONObject("userProfiles") ?: prefs?.optJSONObject("user_profiles")
        val subs = mutableListOf<Sub>()
        map?.keys()?.forEach { pid ->
            val p = map.optJSONObject(pid) ?: return@forEach
            subs += Sub(
                pid, p.optString("name").ifEmpty { "Profile" }, p.optBoolean("hasPin", false), p.optBoolean("locked", false),
                if (p.has("avatar") && !p.isNull("avatar")) p.optInt("avatar") else null, pid == master,
            )
        }
        // As Stremio: the main login first, then the rest in a steady order.
        subs.sortWith(compareBy<Sub>({ !it.master }, { it.id }))
        val allowed = u.optJSONObject("features")?.let { f -> if (f.has("profiles")) f.optInt("profiles") else null }
        return Info(id, master, u.optString("email"), allowed, subs)
    }

    /** A profile's own key, from the main login's key (and the profile's PIN, "" if it has none). */
    fun authenticate(masterKey: String, profileId: String, pin: String): String =
        Stremio.call(
            "premiumPrefs/authenticateProfile",
            JSONObject().put("type", "AuthenticateProfile").put("authKey", masterKey).put("profileId", profileId).put("pin", pin),
        ).getString("authKey")

    /** A new profile on the login; [cloneAddons] starts it with the main login's add-ons. */
    fun create(masterKey: String, name: String, pin: String?, cloneAddons: Boolean = true, avatar: Int? = null) {
        Stremio.call(
            "premiumPrefs/createProfile",
            JSONObject().put("type", "CreateProfile").put("authKey", masterKey).put("name", name)
                .put("cloneAddons", cloneAddons).put("pin", pin ?: JSONObject.NULL)
                .put("canManageAddons", true).put("avatar", avatar ?: JSONObject.NULL).put("gravatarHash", JSONObject.NULL),
        )
    }

    /** Renames a profile and/or sets its PIN (null leaves that as it is). */
    fun update(masterKey: String, profileId: String, name: String? = null, pin: String? = null) {
        Stremio.call(
            "premiumPrefs/updateProfile",
            JSONObject().put("type", "UpdateProfile").put("authKey", masterKey).put("profileId", profileId)
                .put("name", name ?: JSONObject.NULL).put("pin", pin ?: JSONObject.NULL)
                .put("canManageAddons", JSONObject.NULL).put("avatar", JSONObject.NULL).put("gravatarHash", JSONObject.NULL),
        )
    }

    /** Deletes a profile from the login (Stremio keeps it hidden, not wiped). */
    fun delete(masterKey: String, profileId: String) {
        Stremio.call(
            "premiumPrefs/deleteProfile",
            JSONObject().put("type", "DeleteProfile").put("authKey", masterKey).put("profileId", profileId),
        )
    }
}
