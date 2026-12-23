package app.stremiolite

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * Profiles: each one is a Stremio account signed in on this device, with its own add-ons,
 * Continue watching, Library and watched marks (all synced by Stremio). No server of our own.
 */
object Profiles {
    private const val PREFS = "profiles"

    /**
     * [sid] and [parent] are set for one of Stremio's own profiles on a login ([StremioProfiles]):
     * its Stremio profile id, and the local id of the main login it belongs to. [pinned]: it has a
     * Stremio PIN, asked each time you switch to it.
     */
    data class Profile(
        val id: String, val name: String, val authKey: String, val email: String,
        val sid: String = "", val parent: String = "", val pinned: Boolean = false,
    ) {
        val isStremioProfile get() = sid.isNotEmpty()
    }

    private fun prefs(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun all(c: Context): List<Profile> {
        migrate(c)
        val arr = runCatching { JSONArray(prefs(c).getString("list", "[]")) }.getOrDefault(JSONArray())
        return (0 until arr.length()).mapNotNull { i ->
            arr.optJSONObject(i)?.let {
                Profile(it.optString("id"), it.optString("name"), it.optString("key"), it.optString("email"),
                    it.optString("sid"), it.optString("parent"), it.optBoolean("pinned", false))
            }
        }
    }

    private fun write(c: Context, list: List<Profile>) {
        val arr = JSONArray()
        list.forEach {
            val o = JSONObject().put("id", it.id).put("name", it.name).put("key", it.authKey).put("email", it.email)
            if (it.isStremioProfile) o.put("sid", it.sid).put("parent", it.parent).put("pinned", it.pinned)
            arr.put(o)
        }
        prefs(c).edit().putString("list", arr.toString()).apply()
    }

    fun current(c: Context): Profile? {
        val list = all(c)
        val id = prefs(c).getString("current", null)
        return list.firstOrNull { it.id == id } ?: list.firstOrNull()
    }

    fun select(c: Context, id: String) {
        prefs(c).edit().putString("current", id).apply()
    }

    /** Adds a profile (or updates one already signed in to the same account) and makes it current. */
    /** Set by "Sign in again": the next sign-in renews this profile instead of making a new one. */
    var renewing: String? = null

    /** Stremio's reply when a saved sign-in has been ended (signed out elsewhere, password changed). */
    fun isExpired(e: Throwable) = e is Stremio.ApiError && e.message?.contains("session", ignoreCase = true) == true

    /** Opens the sign-in screen to renew profile [id]'s sign-in. */
    fun signInAgain(app: MainActivity, id: String): Screen {
        renewing = id
        return SignIn.screen(app, addingProfile = true)
    }

    fun add(c: Context, name: String, authKey: String, email: String): Profile {
        val list = all(c).toMutableList()
        val renew = renewing?.let { r -> list.firstOrNull { it.id == r } }
        renewing = null
        val same = renew ?: list.firstOrNull { !it.isStremioProfile && ((email.isNotEmpty() && it.email.equals(email, true)) || it.authKey == authKey) }
        val id = same?.id ?: "p" + System.currentTimeMillis().toString(36)
        if (same == null) current(c)?.let { copySettings(c, it.id, id) }
        val label = name.ifBlank { same?.name ?: email.substringBefore('@').ifBlank { "Profile ${list.size + 1}" } }
        list.removeAll { it.id == id }
        list += (same?.copy(name = label, authKey = authKey, email = email.ifEmpty { same.email }) ?: Profile(id, label, authKey, email))
        write(c, list)
        select(c, id)
        // A name typed here goes to the account; otherwise the account's name (from another device) is taken.
        if (name.isNotBlank()) settingsOf(c, id).edit().putBoolean("pendingSync", true).apply()
        return list.last()
    }

    /**
     * Puts one of Stremio's own profiles ([sub]) of main login [master] on this device with its own
     * key, or renews the one already here; it becomes current. Settings start as a copy of the
     * main login's, as for any new profile.
     */
    fun addStremio(c: Context, master: Profile, sub: StremioProfiles.Sub, key: String): Profile {
        val list = all(c).toMutableList()
        val same = list.firstOrNull { it.parent == master.id && it.sid == sub.id }
        val id = same?.id ?: "p" + System.currentTimeMillis().toString(36)
        if (same == null) copySettings(c, master.id, id)
        val p = Profile(id, same?.name ?: sub.name, key, master.email, sub.id, master.id, sub.hasPin)
        list.removeAll { it.id == id }
        list += p
        write(c, list)
        select(c, id)
        return p
    }

    /** Keeps a Stremio profile's name and PIN flag as Stremio has them. */
    fun refreshStremio(c: Context, master: Profile, subs: List<StremioProfiles.Sub>) {
        write(c, all(c).map { p ->
            val s = if (p.parent == master.id) subs.firstOrNull { it.id == p.sid } else null
            if (s == null) p else p.copy(name = s.name, pinned = s.hasPin)
        })
    }

    fun rename(c: Context, id: String, name: String) {
        write(c, all(c).map { if (it.id == id) it.copy(name = name) else it })
        // The name follows the account to other devices: now, or when that profile is next used.
        settingsOf(c, id).edit().putLong("profileNameAt", System.currentTimeMillis()).apply()
        if (current(c)?.id == id) Settings.syncOut(c)
    }

    /** The account's name for the profile in use, from another device (no sync back). */
    fun takeName(c: Context, name: String) {
        val cur = current(c) ?: return
        // One of Stremio's own profiles has its name on Stremio ([refreshStremio]).
        if (name.isBlank() || name == cur.name || cur.isStremioProfile) return
        write(c, all(c).map { if (it.id == cur.id) it.copy(name = name) else it })
    }

    fun updateEmail(c: Context, email: String) {
        val cur = current(c) ?: return
        write(c, all(c).map { if (it.id == cur.id) it.copy(name = it.name.ifBlank { email.substringBefore('@') }, email = email) else it })
    }

    fun remove(c: Context, id: String) {
        write(c, all(c).filter { it.id != id })
        if (prefs(c).getString("current", null) == id) prefs(c).edit().remove("current").apply()
    }

    /** A profile's own settings store; the first profile keeps the original one from before profiles existed. */
    fun prefsFor(c: Context, base: String): android.content.SharedPreferences {
        val id = current(c)?.id ?: "main"
        return c.getSharedPreferences(if (id == "main") base else "$base-$id", Context.MODE_PRIVATE)
    }

    /** A profile's own settings (not just the current one's). */
    fun settingsOf(c: Context, id: String): android.content.SharedPreferences =
        c.getSharedPreferences(if (id == "main") "settings" else "settings-$id", Context.MODE_PRIVATE)

    /** A new profile starts with a copy of the settings of the profile it was made from. */
    private fun copySettings(c: Context, fromId: String, toId: String) {
        for (base in listOf("settings", "search")) {
            val from = c.getSharedPreferences(if (fromId == "main") base else "$base-$fromId", Context.MODE_PRIVATE)
            val to = c.getSharedPreferences(if (toId == "main") base else "$base-$toId", Context.MODE_PRIVATE).edit().clear()
            from.all.forEach { (k, v) ->
                when (v) {
                    is Boolean -> to.putBoolean(k, v)
                    is Int -> to.putInt(k, v)
                    is Long -> to.putLong(k, v)
                    is Float -> to.putFloat(k, v)
                    is String -> to.putString(k, v)
                    is Set<*> -> to.putStringSet(k, v.filterIsInstance<String>().toSet())
                }
            }
            // A new account takes its own synced settings (and name) if it has them, not this device's copy's age.
            to.remove("syncedAt").remove("pendingSync")
            to.apply()
        }
    }

    /** Each profile's own files; the first profile keeps the original names from before profiles existed. */
    fun fileName(c: Context, base: String): String {
        val id = current(c)?.id ?: "main"
        return if (id == "main") "$base.json" else "$base-$id.json"
    }

    /** The single account from before profiles becomes profile "main". */
    private fun migrate(c: Context) {
        val p = prefs(c)
        if (p.getBoolean("migrated", false)) return
        val old = c.getSharedPreferences("account", Context.MODE_PRIVATE)
        val key = old.getString("authKey", null)
        if (key != null) {
            val email = old.getString("email", "") ?: ""
            val arr = JSONArray().put(JSONObject().put("id", "main").put("name", email.substringBefore('@').ifBlank { "Me" })
                .put("key", key).put("email", email))
            p.edit().putString("list", arr.toString()).putString("current", "main").apply()
        }
        p.edit().putBoolean("migrated", true).apply()
    }

    // ---- screens ----------------------------------------------------------------------------

    private var namesAt = 0L
    /** Stremio's own profiles may have been renamed on another device: asked now and then. */
    fun renewNames(app: MainActivity, done: () -> Unit) {
        if (System.currentTimeMillis() - namesAt < 10 * 60_000L) return
        namesAt = System.currentTimeMillis()
        val list = all(app)
        list.filter { m -> list.any { it.parent == m.id } }.forEach { m ->
            Net.async({ StremioProfiles.info(m.authKey) }) { r -> r.onSuccess { refreshStremio(app, m, it.subs); done() } }
        }
    }

    /** "Who's watching?" (shown at start-up when there's more than one profile, and from Home). */
    fun chooser(app: MainActivity): Screen {
        lateinit var screen: Screen
        fun build(): List<Row> {
            val cur = current(app)
            val rows = mutableListOf<Row>()
            all(app).forEach { p ->
                val tag = listOfNotNull(if (p.id == cur?.id) "current" else null, if (p.isStremioProfile) "Stremio profile" else null,
                    if (p.pinned) "PIN" else null).joinToString(" · ")
                rows += Row(p.name, tag, action = { use(app, p) }).also { r -> r.kind = "person" }
            }
            rows += Row("────────────────────")
            mainOf(app, cur)?.let { m -> rows += Row("Stremio profiles on ${m.name}", "one sign-in, several profiles  ►", opens = { stremioScreen(app, m) }) }
            rows += Row("Add a profile", "►", opens = { addScreen(app) })
            rows += Row("Manage profiles", "►", opens = { manageScreen(app) })
            rows += Row("────────────────────")
            rows += Row("Games", "2048, Minesweeper, noughts & crosses, film quiz  ►", opens = { GamesScreen.screen(app) })
            return rows
        }
        screen = Screen("Who's watching?", build())
        screen.position = all(app).indexOfFirst { it.id == current(app)?.id }.coerceAtLeast(0)
        screen.onShow = {
            screen.rows = build(); app.refresh(screen)
            renewNames(app) { screen.rows = build(); app.refresh(screen) }
        }
        return screen
    }

    /** Switches to [p]; one of Stremio's profiles with a PIN asks for it first (as Stremio does). */
    fun use(app: MainActivity, p: Profile) {
        val main = all(app).firstOrNull { it.id == p.parent }
        if (!p.isStremioProfile || !p.pinned || main == null) { switchTo(app, p.id); return }
        askStremioPin(app, p.name) { pin ->
            app.toast("Checking the PIN…")
            Net.async({ StremioProfiles.authenticate(main.authKey, p.sid, pin) }) { r ->
                r.onSuccess { key -> write(app, all(app).map { if (it.id == p.id) it.copy(authKey = key) else it }); switchTo(app, p.id) }
                    .onFailure { app.toast("Couldn't switch: " + (if (it is Stremio.ApiError) it.message else Net.describe(it))) }
            }
        }
    }

    /** The main login a profile belongs to: itself, or (for a Stremio profile) the login it's on. */
    fun mainOf(c: Context, p: Profile?): Profile? = when {
        p == null -> null
        p.isStremioProfile -> all(c).firstOrNull { it.id == p.parent }
        else -> p
    }

    fun switchTo(app: MainActivity, id: String) {
        History.flush()
        select(app, id)
        History.reset()
        Home.forget()
        app.applyLook()   // this profile's theme and text size
        app.resetTo(Home.screen(app))
    }

    // ---- Stremio's own profiles on a login -------------------------------------------------------

    /**
     * Stremio's own profiles on login [main], as Stremio's Manage Profiles: pick one to use it here
     * (it joins Who's watching), make a new one, rename one, set or change its PIN, or delete it.
     * Uses the same calls as Stremio's apps (see [StremioProfiles]).
     */
    fun stremioScreen(app: MainActivity, main: Profile): Screen {
        lateinit var screen: Screen
        var info: StremioProfiles.Info? = null
        var note = "Asking Stremio…"
        fun build(): List<Row> {
            val rows = mutableListOf<Row>()
            val i = info
            rows += Row("Profiles on ${main.email.ifEmpty { main.name }}, as in Stremio's app.")
            rows += Row("────────────────────")
            if (i == null) { rows += Row(note); return rows }
            val here = all(app)
            i.subs.forEach { s ->
                val mine = if (s.master) main else here.firstOrNull { it.parent == main.id && it.sid == s.id }
                val bits = listOfNotNull(
                    if (s.master) "main login" else null, if (s.hasPin) "PIN" else null, if (s.locked) "locked" else null,
                    if (mine != null && !s.master) "on this stick" else null, if (mine != null && mine.id == current(app)?.id) "current" else null,
                )
                rows += Row(s.name, bits.joinToString(" · ") + "  ►", opens = { stremioProfileScreen(app, main, s) { screen.onShow?.invoke() } })
            }
            if (i.subs.isEmpty()) rows += Row("No profiles yet: Stremio shows the main login as Master Profile once you add one.")
            rows += Row("────────────────────")
            val room = i.allowed?.let { it - i.subs.size }
            rows += Row("New profile", if (room != null && room <= 0) "Stremio allows ${i.allowed} on this login" else "►", action = {
                if (room != null && room <= 0) { app.toast("Stremio allows ${i.allowed} profiles on this login"); return@Row }
                askNewStremioProfile(app, main) { screen.onShow?.invoke() }
            })
            i.allowed?.let { rows += Row("Stremio allows $it profiles on this login.") }
            return rows
        }
        screen = Screen("Stremio profiles", build())
        screen.onShow = {
            Net.async({ StremioProfiles.info(main.authKey) }) { r ->
                r.onSuccess { info = it; refreshStremio(app, main, it.subs) }
                    .onFailure { note = "Couldn't ask Stremio: " + (if (it is Stremio.ApiError) it.message else Net.describe(it)) }
                screen.rows = build(); app.refresh(screen)
            }
        }
        return screen
    }

    /** One of Stremio's profiles: use it here, rename it, its PIN, delete it. */
    private fun stremioProfileScreen(app: MainActivity, main: Profile, s: StremioProfiles.Sub, changed: () -> Unit): Screen {
        val here = all(app).firstOrNull { it.parent == main.id && it.sid == s.id }
        val rows = mutableListOf<Row>()
        rows += Row(if (s.master) "Use ${main.name} (the main login)" else if (here != null) "Switch to ${s.name}" else "Use ${s.name} on this stick", action = {
            if (s.master) { switchTo(app, main.id); return@Row }
            fun go(pin: String) {
                app.toast("Switching to ${s.name}…")
                Net.async({ StremioProfiles.authenticate(main.authKey, s.id, pin) }) { r ->
                    r.onSuccess { key ->
                        History.flush()
                        addStremio(app, main, s, key)
                        History.reset(); Home.forget(); app.applyLook()
                        app.resetTo(Home.screen(app))
                    }.onFailure { app.toast("Couldn't switch: " + (if (it is Stremio.ApiError) it.message else Net.describe(it))) }
                }
            }
            if (s.hasPin) askStremioPin(app, s.name) { go(it) } else go("")
        })
        rows += Row("Rename", action = {
            val input = android.widget.EditText(app).apply { setText(s.name); setSingleLine() }
            android.app.AlertDialog.Builder(app).setTitle("Rename ${s.name}").setView(input)
                .setPositiveButton("Save") { _, _ ->
                    val n = input.text.toString().trim().takeIf { it.isNotEmpty() } ?: return@setPositiveButton
                    stremioChange(app, "Renamed", { StremioProfiles.update(main.authKey, s.id, name = n) }) { app.back(); changed() }
                }
                .setNegativeButton("Cancel", null).show()
        })
        rows += Row(if (s.hasPin) "Change its PIN" else "Set a PIN", action = {
            val a = KidsGuard.pinBox(app, "New PIN (4 digits)")
            android.app.AlertDialog.Builder(app).setTitle("PIN for ${s.name}").setView(KidsGuard.boxed(app, a))
                .setPositiveButton("Save") { _, _ ->
                    val p = a.text.toString()
                    if (p.length < 4 || p.any { !it.isDigit() }) { app.toast("A PIN is 4 digits"); return@setPositiveButton }
                    stremioChange(app, "PIN saved", { StremioProfiles.update(main.authKey, s.id, pin = p) }) { app.back(); changed() }
                }
                .setNegativeButton("Cancel", null).show()
        })
        if (!s.master) {
            var sure = false
            rows += Row("────────────────────")
            rows += Row("Delete ${s.name} from Stremio", "on every device", action = {
                if (!sure) { sure = true; app.toast("Press again to delete ${s.name} on every device"); return@Row }
                stremioChange(app, "${s.name} deleted", { StremioProfiles.delete(main.authKey, s.id) }) {
                    here?.let { h -> if (current(app)?.id != h.id) remove(app, h.id) }
                    app.back(); changed()
                }
            })
        }
        return Screen(s.name, rows)
    }

    private fun askNewStremioProfile(app: MainActivity, main: Profile, changed: () -> Unit) {
        val name = android.widget.EditText(app).apply { hint = "Name (e.g. Kids)"; setSingleLine() }
        val pin = KidsGuard.pinBox(app, "PIN (optional, 4 digits)")
        android.app.AlertDialog.Builder(app).setTitle("New Stremio profile")
            .setView(KidsGuard.boxed(app, name, pin))
            .setPositiveButton("Create") { _, _ ->
                val n = name.text.toString().trim()
                val p = pin.text.toString().trim()
                if (n.isEmpty()) { app.toast("Give it a name"); return@setPositiveButton }
                if (p.isNotEmpty() && (p.length < 4 || p.any { !it.isDigit() })) { app.toast("A PIN is 4 digits"); return@setPositiveButton }
                stremioChange(app, "$n created, with ${main.name}'s add-ons", { StremioProfiles.create(main.authKey, n, p.ifEmpty { null }) }) { changed() }
            }
            .setNegativeButton("Cancel", null).show()
    }

    /** Runs a change on Stremio, then says so (or what went wrong). */
    private fun stremioChange(app: MainActivity, done: String, call: () -> Unit, then: () -> Unit) {
        app.toast("Asking Stremio…")
        Net.async({ call() }) { r ->
            r.onSuccess { app.toast(done); then() }
                .onFailure { app.toast("Stremio said no: " + (if (it is Stremio.ApiError) it.message else Net.describe(it))) }
        }
    }

    private fun askStremioPin(app: MainActivity, name: String, then: (String) -> Unit) {
        val box = KidsGuard.pinBox(app, "PIN")
        android.app.AlertDialog.Builder(app).setTitle("$name's PIN").setView(KidsGuard.boxed(app, box))
            .setPositiveButton("OK") { _, _ -> then(box.text.toString()) }
            .setNegativeButton("Cancel", null).show()
    }

    private fun addScreen(app: MainActivity) = Screen(
        "Add a profile",
        listOf(
            Row("Create a new profile here", "►", opens = { createScreen(app) }),
            Row("   (makes a new free Stremio account, and can copy your add-ons into it)"),
            Row("Add an existing Stremio account (code on your phone)", "►", opens = { SignIn.screen(app, addingProfile = true) }),
            Row("Add an existing account with email and password", action = { app.askEmailAndPassword() }),
        ),
    )

    /** New Stremio account from the stick: agree to the terms, type the details, then optionally copy add-ons. */
    private fun createScreen(app: MainActivity): Screen = Screen(
        "New profile",
        listOf(
            Row("A profile is a free Stremio account of its own."),
            Row("Creating one means agreeing to Stremio's Terms of Service"),
            Row("and Privacy Policy (stremio.com/tos and stremio.com/privacy)."),
            Row("────────────────────"),
            Row("I agree. Create the account", "►", action = { askNewAccount(app) }),
            Row("Cancel", action = { app.back() }),
        ),
    ).also { it.position = 4 }

    private fun askNewAccount(app: MainActivity) {
        val name = android.widget.EditText(app).apply { hint = "Profile name (e.g. Kids)"; setSingleLine() }
        val email = android.widget.EditText(app).apply {
            hint = "Email for the new account"
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
            setSingleLine()
        }
        val password = android.widget.EditText(app).apply {
            hint = "Password (8+ characters)"
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
            setSingleLine()
        }
        val box = android.widget.LinearLayout(app).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            setPadding(48, 24, 48, 0)
            addView(name); addView(email); addView(password); addView(Secret.toggle(app, password))
        }
        android.app.AlertDialog.Builder(app)
            .setTitle("New profile")
            .setView(box)
            .setPositiveButton("Create") { _, _ ->
                val n = name.text.toString().trim()
                val e = email.text.toString().trim()
                val pw = password.text.toString()
                if (e.isEmpty() || pw.length < 8) {
                    app.toast("Enter an email and a password of at least 8 characters.")
                    return@setPositiveButton
                }
                val from = current(app)
                app.toast("Creating the account…")
                Net.async({ Stremio.register(e, pw) }) { r ->
                    r.onSuccess { key ->
                        if (from != null) app.push(copyOffer(app, from, n, key, e))
                        else app.signedIn(key, e, n)
                    }.onFailure { err ->
                        app.toast("Couldn't create it: " + (if (err is Stremio.ApiError) err.message else Net.describe(err)))
                    }
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    /** After creating an account: copy the current profile's add-ons into it, or start empty. */
    private fun copyOffer(app: MainActivity, from: Profile, name: String, key: String, email: String) = Screen(
        "Account created",
        listOf(
            Row("Copy add-ons from ${from.name} into ${name.ifBlank { "the new profile" }}?"),
            Row("────────────────────"),
            Row("Yes, copy them (recommended)", action = {
                app.toast("Copying add-ons…")
                Net.async({ copyAddons(from.authKey, key) }) { r ->
                    r.onFailure { app.toast("Couldn't copy add-ons: ${Net.describe(it)}. You can try again in Manage profiles.") }
                    app.signedIn(key, email, name)
                }
            }),
            Row("No, start with Stremio's defaults", action = { app.signedIn(key, email, name) }),
        ),
    ).also { it.position = 2 }

    /** Copies one account's add-on list (in order, with their settings) onto another. */
    /**
     * Copies one account's add-ons to another. If Stremio says the list is too big (large
     * AIOMetadata setups), the big add-ons are copied in slimmed form; the app still reads
     * their full row lists live from the add-on.
     */
    /** Says which side of a copy failed: "from" (reading) or "to" (writing). */
    private class CopyError(val profileName: String, cause: Throwable) : Exception(cause.message, cause)

    private fun copyAddons(fromKey: String, toKey: String) {
        val addons = try {
            JSONObject(Stremio.addonsJson(fromKey)).optJSONArray("addons") ?: JSONArray()
        } catch (e: Exception) { throw CopyError("from", e) }
        try {
            Stremio.setAddons(toKey, addons)
        } catch (e: Stremio.ApiError) {
            if (isExpired(e)) throw CopyError("to", e)
            if (e.message?.contains("size", ignoreCase = true) != true) throw e
            for (i in 0 until addons.length()) {
                val o = addons.optJSONObject(i) ?: continue
                o.optJSONObject("manifest")?.let { o.put("manifest", Stremio.slim(it)) }
            }
            Stremio.setAddons(toKey, addons)
        }
    }

    /** Shown when a profile's saved sign-in no longer works. */
    fun expiredScreen(app: MainActivity, p: Profile) = Screen(
        "Sign-in expired",
        listOf(
            Row("${p.name}'s sign-in has ended on Stremio's side."),
            Row("This happens after signing out elsewhere or changing the password."),
            Row("Signing in again keeps the profile, its settings and history."),
            Row("────────────────────"),
            Row("Sign ${p.name} in again", "►", opens = { signInAgain(app, p.id) }),
            Row("Not now", action = { app.back() }),
        ),
    )

    private fun manageScreen(app: MainActivity): Screen {
        lateinit var screen: Screen
        fun build(): List<Row> = all(app).map { p -> Row(p.name, p.email + "  ►", opens = { profileScreen(app, p) }) }
            .ifEmpty { listOf(Row("No profiles yet.")) } + listOf(
            Row("────────────────────"),
            Row("Copy my add-ons to other accounts", "►", opens = { CloneScreen.screen(app) }),
        )
        screen = Screen("Manage profiles", build())
        screen.onShow = { screen.rows = build(); app.refresh(screen) }
        return screen
    }

    fun profileScreen(app: MainActivity, p: Profile): Screen {
        val others = all(app).filter { it.id != p.id }
        val main = mainOf(app, p)
        val rows = mutableListOf(
            Row("Switch to ${p.name}", action = { use(app, p) }),
        )
        // One of Stremio's profiles is renamed (and its PIN set) on Stremio, for every device.
        if (p.isStremioProfile && main != null) rows += Row("Rename, PIN, delete (Stremio profiles on ${main.name})", "►", opens = { stremioScreen(app, main) })
        else rows += Row("Rename", action = {
                val input = android.widget.EditText(app).apply { setText(p.name); setSingleLine() }
                android.app.AlertDialog.Builder(app).setTitle("Rename profile").setView(input)
                    .setPositiveButton("Save") { _, _ ->
                        input.text.toString().trim().takeIf { it.isNotEmpty() }?.let { rename(app, p.id, it); app.toast("Renamed"); app.back() }
                    }
                    .setNegativeButton("Cancel", null).show()
            })
        if (!p.isStremioProfile) rows += Row("Stremio profiles on ${p.name}", "one sign-in, several profiles  ►", opens = { stremioScreen(app, p) })
        if (others.isNotEmpty()) {
            rows += Row("Copy add-ons from another profile", "►", opens = {
                Screen("Copy add-ons into ${p.name}", others.map { o ->
                    Row("From ${o.name}", "replaces ${p.name}'s add-ons", action = {
                        app.toast("Copying add-ons…")
                        Net.async({ copyAddons(o.authKey, p.authKey) }) { r ->
                            r.onSuccess {
                                app.toast("Copied ${o.name}'s add-ons into ${p.name}")
                                if (current(app)?.id == p.id) { Home.forget(); runCatching { Account.addonCache(app).delete() } }
                            }.onFailure { e ->
                                val who = (e as? CopyError)?.profileName?.let { side -> if (side == "from") o else p }
                                if (who != null && isExpired(e.cause ?: e)) {
                                    app.push(expiredScreen(app, who))
                                } else app.toast("Couldn't copy: ${Net.describe(e.cause ?: e)}")
                            }
                        }
                    })
                })
            })
        }
        if (others.isNotEmpty()) {
            rows += Row("Copy Live TV from another profile", "►", opens = {
                Screen("Copy Live TV into ${p.name}", others.map { o ->
                    val theirs = Settings.liveOf(settingsOf(app, o.id))
                    Row("From ${o.name}", theirs.summary() + if (theirs.isEmpty) "" else "  ►", action = {
                        if (theirs.isEmpty) { app.toast("${o.name} has no Live TV playlists or favourites"); return@Row }
                        val target = settingsOf(app, p.id)
                        val isCurrent = current(app)?.id == p.id
                        Settings.putLive(target, theirs.into(Settings.liveOf(target)), app, send = isCurrent)
                        app.toast("Added ${o.name}'s Live TV to ${p.name}: ${theirs.summary()}")
                        app.back()
                    })
                } + listOf(Row("────────────────────"), Row("Adds their playlists, favourites and guide link."), Row("${p.name} keeps everything it already has.")))
            })
        }
        if (others.isNotEmpty()) rows += Row("Copy keys from another profile", "►", opens = {
            Screen("Copy keys into ${p.name}", others.map { o ->
                val theirs = Settings.keysOf(settingsOf(app, o.id))
                Row("From ${o.name}", if (theirs.isEmpty) "no keys" else theirs.names.joinToString(", ") + "  ►", action = {
                    if (theirs.isEmpty) { app.toast("${o.name} has no keys saved"); return@Row }
                    Settings.putKeys(settingsOf(app, p.id), theirs, app, send = current(app)?.id == p.id)
                    app.toast("Copied ${theirs.names.joinToString(", ")} key${if (theirs.names.size > 1) "s" else ""} from ${o.name} to ${p.name}")
                    app.back()
                })
            } + listOf(
                Row("────────────────────"),
                Row("TMDB (Where to watch, ages, Coming soon) with its region,"),
                Row("and the debrid, MDBList and Gemini keys used in setup."),
                Row("Keys ${p.name} doesn't get from them stay as they are."),
            ))
        })
        if (!p.isStremioProfile) rows += Row("Sign ${p.name} in again", "►", opens = { signInAgain(app, p.id) })
        rows += Row("Kids lock (parent PIN)", (if (KidsGuard.state(app).isLocked(p.id)) "locked" else "off") + "  ►", opens = { KidsGuard.screen(app, p) })
        rows += Row("────────────────────")
        rows += Row("Remove ${p.name} from this stick", action = {
            val wasCurrent = current(app)?.id == p.id
            if (wasCurrent) { History.clear(app); Account.clear(app) } else remove(app, p.id)
            app.toast("${p.name} removed from this stick (the Stremio account still exists)")
            if (wasCurrent) {
                History.reset(); Home.forget(); app.applyLook()
                app.resetTo(if (current(app) != null) Home.screen(app) else SignIn.screen(app))
            } else app.back()
        })
        return Screen(p.name, rows)
    }
}
