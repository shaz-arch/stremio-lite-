package app.stremonino.modern

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.os.Bundle
import app.stremiolite.StremioProfiles
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Profiles on Modern, as Classic's: each is a Stremio account signed in on this device, with its own
 * add-ons, Basket, Continue watching and settings (all kept by Stremio, so they follow the account
 * to other devices). Each profile's things are kept apart here: its sign-in, settings, library and
 * caches. The first profile keeps the names from before profiles ("account", "settings", …).
 *
 * Switching restarts the app (quickly) so everything loads fresh for the other account.
 */
object Profiles {
    /**
     * [sid] and [parent] are set for one of Stremio's own profiles on a login ([StremioProfiles]):
     * its Stremio profile id, and the id here of the login it belongs to. [pinned]: it has a Stremio
     * PIN, asked each time you switch to it (as Stremio does).
     */
    data class Profile(val id: String, val name: String, val sid: String = "", val parent: String = "", val pinned: Boolean = false) {
        val isStremioProfile get() = sid.isNotEmpty()
    }

    private lateinit var prefs: SharedPreferences
    private lateinit var app: Context

    fun init(c: Context) {
        app = c.applicationContext
        prefs = app.getSharedPreferences("profiles", Context.MODE_PRIVATE)
        // The account signed in before profiles came becomes the first profile.
        if (all().isEmpty()) {
            val old = app.getSharedPreferences("account", Context.MODE_PRIVATE)
            if (old.getString("authKey", null) != null)
                write(listOf(Profile("main", old.getString("email", null).orEmpty().substringBefore('@').ifBlank { "Profile 1" })))
        }
    }

    fun all(): List<Profile> {
        val arr = runCatching { JSONArray(prefs.getString("list", "[]")) }.getOrDefault(JSONArray())
        return (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
            .map { Profile(it.optString("id"), it.optString("name"), it.optString("sid"), it.optString("parent"), it.optBoolean("pinned", false)) }
    }

    private fun write(list: List<Profile>) {
        prefs.edit().putString("list", JSONArray().apply {
            list.forEach {
                val o = JSONObject().put("id", it.id).put("name", it.name)
                if (it.isStremioProfile) o.put("sid", it.sid).put("parent", it.parent).put("pinned", it.pinned)
                put(o)
            }
        }.toString()).commit()
    }

    /** The profile in use ("main" until there are others). */
    val currentId: String get() = prefs.getString("current", null)?.takeIf { id -> all().any { it.id == id } } ?: all().firstOrNull()?.id ?: "main"
    fun current(): Profile? = all().firstOrNull { it.id == currentId }

    /** A store's name for profile [id] (the first profile keeps the plain name). */
    fun name(base: String, id: String = currentId) = if (id == "main") base else "$base-$id"

    /** The profile's own folder for caches (rows, Basket dates, alerts seen…). */
    fun dir(c: Context, id: String = currentId): File = if (id == "main") c.filesDir else File(c.filesDir, "p-$id").apply { mkdirs() }

    /** Each profile's Stremio sign-in (for the kids lock, which every account carries). */
    fun keys(): Map<String, String> = all().mapNotNull { p ->
        app.getSharedPreferences(name("account", p.id), Context.MODE_PRIVATE).getString("authKey", null)?.let { p.id to it }
    }.toMap()

    fun email(id: String): String = app.getSharedPreferences(name("account", id), Context.MODE_PRIVATE).getString("email", null).orEmpty()

    /** After signing in: the profile's name from its email, if it has none yet. */
    fun signedIn(email: String) {
        prefs.edit().remove("before").commit()
        val id = currentId
        val list = all()
        if (list.none { it.id == id }) write(list + Profile(id, email.substringBefore('@').ifBlank { "Profile ${list.size + 1}" }))
        else if (list.first { it.id == id }.name.startsWith("New profile")) rename(id, email.substringBefore('@').ifBlank { "Profile ${list.size}" })
    }

    /** A profile's colour (its circle), by [key]: a profile's id here, or "s:" + one of Stremio's profile ids. */
    val tintState = androidx.compose.runtime.mutableIntStateOf(0)
    val tintVersion get() = tintState.intValue
    fun tint(key: String): Int = prefs.getInt("tint:$key", Math.floorMod(key.hashCode(), ProfileTints.all.size))
    fun nextTint(key: String) { prefs.edit().putInt("tint:$key", (tint(key) + 1) % ProfileTints.all.size).apply(); tintState.intValue++ }

    fun rename(id: String, name: String) = write(all().map { if (it.id == id) it.copy(name = name.trim().ifBlank { it.name }) else it })

    /** Renamed by you: the name goes to your other devices, now, or when that profile is next used. */
    fun renameEverywhere(id: String, name: String) {
        rename(id, name)
        app.getSharedPreferences(name("settings", id), Context.MODE_PRIVATE).edit().putLong("profileNameAt", System.currentTimeMillis()).commit()
        if (id == currentId) Shared.send()
    }

    /**
     * The name in use, for your other devices: not one of Stremio's own profiles (its name is on Stremio),
     * nor a name the app gave by itself ("New profile 2", or the start of the email).
     */
    fun ownName(): String? = current()?.takeIf { p ->
        !p.isStremioProfile && !p.name.startsWith("New profile") && !p.name.equals(email(p.id).substringBefore('@'), ignoreCase = true)
    }?.name

    /** Your name for this profile, from another device. */
    fun takeName(name: String) { current()?.takeIf { !it.isStremioProfile && name.isNotBlank() && it.name != name }?.let { rename(it.id, name) } }

    /** Takes a profile off this device (its account and everything in it stay on Stremio). */
    fun remove(c: Context, id: String) {
        if (id == currentId) return
        write(all().filter { it.id != id })
        c.getSharedPreferences(name("account", id), Context.MODE_PRIVATE).edit().clear().apply()
        c.getSharedPreferences(name("settings", id), Context.MODE_PRIVATE).edit().clear().apply()
        if (id != "main") runCatching { dir(c, id).deleteRecursively() }
    }

    /** A new profile: the app restarts on the sign-in screen for it. [back] is where Cancel returns. */
    fun addNew(a: Activity) {
        val id = "p" + System.currentTimeMillis().toString(36)
        val list = all()
        write(list + Profile(id, "New profile ${list.size + 1}"))
        prefs.edit().putString("before", currentId).commit()
        switchTo(a, id)
    }

    /** Signing in to a new profile was cancelled: back to the one before. */
    fun cancelNew(a: Activity) {
        val id = currentId
        val before = prefs.getString("before", null) ?: return
        write(all().filter { it.id != id })
        switchTo(a, before)
    }

    /** There's a signed-in profile to go back to from this sign-in screen (even after closing the app). */
    fun canCancel(): Boolean = signedInOthers().isNotEmpty()

    fun switchTo(a: Activity, id: String) {
        prefs.edit().putString("current", id).putBoolean("chosen", true).commit()
        Restart.now(a)
    }

    /** The profiles that are signed in (to go back to from a new profile's sign-in). */
    fun signedInOthers(): List<Profile> = all().filter { it.id != currentId && keys().containsKey(it.id) }

    /** Signing in to an account already on this device: that profile, not a second copy of it. */
    fun sameAccount(email: String, key: String): Profile? = all().firstOrNull { p ->
        p.id != currentId && !p.isStremioProfile && (Profiles.email(p.id).equals(email.trim(), ignoreCase = true) && email.isNotBlank() || keys()[p.id] == key)
    }

    /** Drops this (new) profile and goes to [existing] instead. */
    fun useExisting(a: Activity, existing: String) {
        val id = currentId
        write(all().filter { it.id != id })
        a.getSharedPreferences(name("account", id), Context.MODE_PRIVATE).edit().clear().commit()
        prefs.edit().remove("before").commit()
        switchTo(a, existing)
    }

    /** Leaves a new profile's sign-in (dropping the unfinished profile) for a signed-in one. */
    fun leaveNew(a: Activity, to: String) {
        val id = currentId
        if (!keys().containsKey(id)) write(all().filter { it.id != id })
        prefs.edit().remove("before").commit()
        switchTo(a, to)
    }

    // ---- Stremio's own profiles on a login ---------------------------------------------------

    /** The login a profile belongs to: itself, or (for one of Stremio's profiles) the login it's on. */
    fun mainOf(p: Profile?): Profile? = when {
        p == null -> null
        p.isStremioProfile -> all().firstOrNull { it.id == p.parent }
        else -> p
    }

    /** This device's profile for Stremio profile [sid] on login [mainId], if it's here. */
    fun stremioHere(mainId: String, sid: String): Profile? = all().firstOrNull { it.parent == mainId && it.sid == sid }

    /** Keeps the names and PIN marks of a login's Stremio profiles as Stremio has them. */
    fun refreshStremio(mainId: String, subs: List<StremioProfiles.Sub>) {
        val list = all()
        val now = list.map { p ->
            val s = if (p.parent == mainId) subs.firstOrNull { it.id == p.sid } else null
            if (s == null) p else p.copy(name = s.name, pinned = s.hasPin)
        }
        if (now != list) write(now)
    }

    /**
     * Uses Stremio profile [sub] of login [main] on this device: asks Stremio for its key (with its
     * PIN, "" if none), keeps it as a profile of its own (settings start as a copy of the login's),
     * and switches to it. [failed] gets Stremio's answer if it says no.
     */
    fun useStremio(a: Activity, main: Profile, sub: StremioProfiles.Sub, pin: String, failed: (String) -> Unit) {
        val masterKey = keys()[main.id] ?: return failed("${main.name} isn't signed in on this device")
        ModernPlatform.async({ StremioProfiles.authenticate(masterKey, sub.id, pin) }) { r ->
            r.onSuccess { key ->
                val list = all()
                val same = stremioHere(main.id, sub.id)
                val id = same?.id ?: ("p" + System.currentTimeMillis().toString(36))
                if (same == null) copySettings(main.id, id)
                app.getSharedPreferences(name("account", id), Context.MODE_PRIVATE).edit()
                    .putString("authKey", key).putString("email", email(main.id)).commit()
                write(list.filter { it.id != id } + Profile(id, sub.name, sub.id, main.id, sub.hasPin))
                switchTo(a, id)
            }.onFailure { failed(if (it is app.stremiolite.Stremio.ApiError) it.message ?: "Stremio said no" else "Couldn't reach Stremio") }
        }
    }

    /** Switching to [p]: one of Stremio's profiles with a PIN asks Stremio again with the PIN. */
    fun use(a: Activity, p: Profile, failed: (String) -> Unit) {
        val main = mainOf(p)
        if (!p.isStremioProfile || !p.pinned || main == null) { switchTo(a, p.id); return }
        Pin.askPlain("${p.name}'s PIN") { pin ->
            useStremio(a, main, StremioProfiles.Sub(p.sid, p.name, true, false, null, false), pin, failed)
        }
    }

    /** A new profile starts with a copy of the settings of the login it was made on. */
    private fun copySettings(from: String, to: String) {
        val src = app.getSharedPreferences(name("settings", from), Context.MODE_PRIVATE)
        val dst = app.getSharedPreferences(name("settings", to), Context.MODE_PRIVATE).edit().clear()
        src.all.forEach { (k, v) ->
            when (v) {
                is Boolean -> dst.putBoolean(k, v)
                is Int -> dst.putInt(k, v)
                is Long -> dst.putLong(k, v)
                is Float -> dst.putFloat(k, v)
                is String -> dst.putString(k, v)
                is Set<*> -> dst.putStringSet(k, v.filterIsInstance<String>().toSet())
            }
        }
        dst.remove("syncedAt").remove("pendingSync").commit()
    }

    /** Ask "Who's watching?" when the app starts (with two or more profiles). */
    var askAtStart: Boolean
        get() = prefs.getBoolean("askAtStart", true)
        set(v) { prefs.edit().putBoolean("askAtStart", v).apply() }

    /** Chosen at this start already (so the chooser shows once per start). */
    var chosenThisStart = false

    /** Clears "just switched" so the next cold start asks again. */
    fun consumeChosen(): Boolean { val c = prefs.getBoolean("chosen", false); prefs.edit().putBoolean("chosen", false).apply(); return c }
}

/** Restarts the app in a fresh process (so a switched profile loads everything anew). */
object Restart {
    fun now(a: Activity) {
        a.startActivity(Intent(a, RestartActivity::class.java).putExtra("pid", android.os.Process.myPid())
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        a.finishAffinity()
        Runtime.getRuntime().exit(0)
    }
}

/** Runs in its own process: waits for the old one to end, then opens Stremonino again. */
class RestartActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val old = intent.getIntExtra("pid", -1)
        if (old > 0) runCatching { android.os.Process.killProcess(old) }
        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        finish()
        Runtime.getRuntime().exit(0)
    }
}
