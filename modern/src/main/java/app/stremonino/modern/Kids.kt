package app.stremonino.modern

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.stremiolite.AgeRatings
import app.stremiolite.KidsLock
import app.stremiolite.KidsSync
import app.stremiolite.KidsTime
import app.stremiolite.Meta
import app.stremiolite.Platform
import app.stremiolite.Stremio
import app.stremiolite.Http

/**
 * The kids lock on Modern, the same as Classic's ([KidsLock]): a parent PIN, which profiles are
 * locked, and the rules for them (age limit, hiding Search, bedtime, a daily limit). Kept on this
 * device and on every profile's account ([KidsSync]), so a profile locked on the Fire Stick in
 * Classic is locked here too, with the same PIN.
 */
object Kids {
    private lateinit var prefs: SharedPreferences
    private var app: Context? = null

    /** Goes up when the lock or the ratings change, so screens redraw. */
    var version by mutableIntStateOf(0)
        private set

    fun init(c: Context) {
        app = c.applicationContext
        prefs = c.getSharedPreferences("kidslock", Context.MODE_PRIVATE)
    }

    fun state(): KidsLock.State = KidsLock.read(prefs.getString("state", null))

    fun save(s: KidsLock.State) {
        val now = System.currentTimeMillis()
        prefs.edit().putString("state", s.json()).putLong("updated", now).apply()
        version++
        val keys = Profiles.keys()
        ModernPlatform.async({ KidsSync.push(keys, s, now) }) {}
    }

    private var syncedAt = 0L

    /** Takes a newer lock from the accounts (set on another device), at most every few minutes unless [force]. */
    fun syncIn(force: Boolean = false) {
        if (!force && System.currentTimeMillis() - syncedAt < 5 * 60_000L) return
        syncedAt = System.currentTimeMillis()
        val keys = Profiles.keys()
        if (keys.isEmpty()) return
        val local = state(); val at = prefs.getLong("updated", 0L)
        ModernPlatform.async({ KidsSync.merge(local, at, KidsSync.pull(keys)) }) { r ->
            r.getOrNull()?.let { (s, t) -> prefs.edit().putString("state", s.json()).putLong("updated", t).apply(); version++ }
        }
    }

    /** The profile in use is locked. */
    fun locked(): Boolean = state().isLocked(Profiles.currentId)

    /** Search is hidden in this profile. */
    fun hides(): Boolean = state().let { it.isLocked(Profiles.currentId) && it.hideExtras }

    /** A locked profile with an age limit. */
    fun ageLimited(): Boolean = state().let { it.isLocked(Profiles.currentId) && it.maxAge > 0 }

    /** This profile may see and play [id]. */
    fun allows(id: String): Boolean = state().allows(Profiles.currentId, AgeRatings.shown(id.substringBefore(':')))

    // ---- the age limit on lists ------------------------------------------------------------------

    private val asking = java.util.Collections.synchronizedSet(HashSet<String>())

    /** [metas] as this profile may see them (all, unless age-limited); unrated ones are looked up and appear once rated within the limit. */
    fun visible(metas: List<Meta>): List<Meta> {
        if (!ageLimited()) return metas
        fill(metas)
        return metas.filter { allows(it.id) }
    }

    private fun fill(metas: List<Meta>) {
        val key = Shared.text("tmdbKey").ifBlank { return }
        val region = Shared.text("watchRegion").ifEmpty { "GB" }
        val todo = AgeRatings.missing(metas).filter { asking.add(it.id) }
        if (todo.isEmpty()) return
        ModernPlatform.async({
            todo.forEach { m -> runCatching { AgeRatings.fetch(key, region, m.type, m.id) } }
            AgeRatings.save()
        }) { version++ }
    }

    // ---- bedtime and the daily limit ([KidsTime]) --------------------------------------------------

    private fun timeKey() = "time_" + Profiles.currentId
    private fun timeRaw() = prefs.getString(timeKey(), null)

    fun blockedNow(): String? = KidsTime.blocked(state(), Profiles.currentId, timeRaw())
    fun timeSummary(): String? = KidsTime.summary(state(), Profiles.currentId, timeRaw())
    fun addTime(ms: Long) { if (locked()) prefs.edit().putString(timeKey(), KidsTime.add(timeRaw(), ms)).apply() }
    private fun allowToday() { prefs.edit().putString(timeKey(), KidsTime.withOverride(timeRaw())).apply(); version++ }

    /** Plays [then] now, or at bedtime / with today's time used up, after the parent PIN (which allows the rest of today). */
    fun checkTime(then: () -> Unit) {
        val why = blockedNow() ?: return then()
        Pin.ask("$why. Parent PIN to allow today") { allowToday(); then() }
    }

    private var armed = 0

    /** While the player is open: when bedtime comes or the day's time runs out, Stremonino comes to the front (the player pauses). */
    fun arm() {
        val mine = ++armed
        val left = KidsTime.leftMs(state(), Profiles.currentId, timeRaw()) ?: return
        Platform.async.later(left + 1_000) {
            if (mine != armed || !Playback.playing()) return@later
            Autoplay.stop()
            Playback.note(blockedNow() ?: "Time's up for today")
            runCatching {
                app?.startActivity(Intent(app, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }
    }

    fun disarm() { armed++ }

    /** Runs [then] straight away, or after the parent PIN when this profile is locked. */
    fun guard(title: String = "Parent PIN", then: () -> Unit) { if (!locked()) then() else Pin.ask(title, then) }

    /**
     * A forgotten PIN: signing in with the email and password of a Stremio account on this device
     * clears the lock (a child wouldn't know them).
     */
    fun forgot(email: String, password: String, done: (String) -> Unit) {
        val e = email.trim()
        if (Profiles.all().none { Profiles.email(it.id).equals(e, ignoreCase = true) }) { done("That account isn't signed in on this device"); return }
        ModernPlatform.async({ Stremio.login(e, password) }) { r ->
            r.onSuccess { key ->
                ModernPlatform.async({ runCatching { Stremio.logout(key) } }) {}
                save(KidsLock.NONE)
                done("Kids lock cleared.")
            }.onFailure { done("Couldn't sign in: " + (if (it is Stremio.ApiError) it.message else Http.describe(it))) }
        }
    }
}

/** The parent PIN prompts (shown over everything, from [PinDialog]). */
object Pin {
    /** [plain]: a PIN that isn't the kids lock's (a Stremio profile's), so no "Forgot PIN". */
    class Ask(val title: String, val newPin: Boolean, val plain: Boolean = false, val ok: (String) -> Unit)

    var asking by mutableStateOf<Ask?>(null)
        private set
    var forgetting by mutableStateOf(false)

    /** Asks for the parent PIN, then runs [then] if it's right. */
    fun ask(title: String, then: () -> Unit) {
        KidsLock.waitSeconds()?.let { Playback.note("Too many wrong PINs. Try again in $it seconds."); asking = Ask("Too many wrong PINs: wait $it seconds", false) {}; return }
        asking = Ask(title, false) { pin ->
            if (KidsLock.attempt(Kids.state(), pin)) { asking = null; then() }
            else asking = Ask(KidsLock.waitSeconds()?.let { "Wrong PIN. Wait $it seconds" } ?: "Wrong PIN: try again", false, ok = asking!!.ok)
        }
    }

    /** Asks for a new PIN twice, then [done] with it. */
    fun askNew(done: (String) -> Unit) { asking = Ask("Choose a parent PIN (4 to 8 digits)", true) { pin -> asking = null; done(pin) } }

    /** Asks for any PIN (a Stremio profile's), then [ok] with what was typed. */
    fun askPlain(title: String, ok: (String) -> Unit) { asking = Ask(title, false, plain = true) { pin -> asking = null; ok(pin) } }

    fun cancel() { asking = null; forgetting = false }
}

/**
 * The PIN prompt: its own number pad (no system keyboard to cover the page or come up as letters),
 * the same with the remote and a finger. A new PIN is typed twice, one after the other.
 */
@Composable
fun PinDialog() {
    val a = Pin.asking
    if (Pin.forgetting) { ForgotDialog(); return }
    if (a == null) return
    var pin by remember(a) { mutableStateOf("") }
    var first by remember(a) { mutableStateOf<String?>(null) }
    var note by remember(a) { mutableStateOf("") }
    val title = if (a.newPin && first != null) "The same PIN again" else a.title
    fun ok() {
        when {
            a.newPin && first == null -> if (!KidsLock.validPin(pin)) note = "A PIN is 4 to 8 digits" else { first = pin; pin = ""; note = "" }
            a.newPin -> if (pin != first) { note = "They didn't match: choose again"; first = null; pin = "" } else a.ok(pin)
            pin.isEmpty() -> note = "Type the PIN first"
            else -> a.ok(pin)
        }
    }
    val one = androidx.compose.runtime.remember(a) { androidx.compose.ui.focus.FocusRequester() }
    androidx.compose.ui.window.Dialog(onDismissRequest = { Pin.cancel() }) {
        Column(
            Modifier.widthIn(max = 340.dp).fillMaxWidth().clip(androidx.compose.foundation.shape.RoundedCornerShape(20.dp))
                .background(Ink.raised).padding(20.dp),
            horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(title, fontFamily = Display, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, fontSize = T.title, color = Ink.text,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                repeat(maxOf(4, pin.length)) { i ->
                    Box(Modifier.size(12.dp).clip(androidx.compose.foundation.shape.CircleShape).background(if (i < pin.length) Ink.amber else Ink.line))
                }
            }
            Text(note.ifEmpty { " " }, fontFamily = Body, fontSize = T.label, color = Ink.amber)
            listOf(listOf("1", "2", "3"), listOf("4", "5", "6"), listOf("7", "8", "9"), listOf("⌫", "0", "OK")).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { k ->
                        Button(k, Modifier.weight(1f).then(if (k == "1") Modifier.focusRequester(one) else Modifier), primary = k == "OK") {
                            when (k) {
                                "⌫" -> pin = pin.dropLast(1)
                                "OK" -> ok()
                                else -> if (pin.length < 8) { pin += k; note = "" }
                            }
                        }
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!a.newPin && !a.plain) Button("Forgot PIN", kind = Kind.Quiet) { Pin.forgetting = true }
                Button("Cancel", kind = Kind.Quiet) { Pin.cancel() }
            }
        }
        androidx.compose.runtime.LaunchedEffect(a) { androidx.compose.runtime.withFrameNanos { }; runCatching { one.requestFocus() } }
    }
}

@Composable
private fun ForgotDialog() {
    var email by remember { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("Sign in with the email and Stremio password of an account on this device to clear the lock.") }
    AlertDialog(
        onDismissRequest = { Pin.cancel() },
        title = { Text("Clear the kids lock") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(note, fontSize = T.label)
                OutlinedTextField(email, { email = it }, label = { Text("Email") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email))
                OutlinedTextField(pass, { pass = it }, label = { Text("Stremio password") }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
            }
        },
        confirmButton = { TextButton({ note = "Checking…"; Kids.forgot(email, pass) { msg -> note = msg; if (msg.startsWith("Kids lock cleared")) Pin.cancel() } }) { Text("Clear it") } },
        dismissButton = { TextButton({ Pin.cancel() }) { Text("Cancel") } },
    )
}

/** You › Profiles › a profile › Kids lock. Changes are kept with Save changes (parent PIN); locking needs none. */
class KidsPage(val profileId: String, val profileName: String) : Page() {
    var draft by mutableStateOf<KidsLock.State?>(null)
}

@Composable
fun KidsScreen(p: KidsPage, tv: Boolean) {
    @Suppress("UNUSED_VARIABLE") val v = Kids.version
    val saved = Kids.state()
    val s = p.draft ?: saved
    val pad = Space.side(tv)
    fun line(t: String) = @Composable { Text(t, fontFamily = Body, fontSize = T.body, color = Ink.dim, modifier = Modifier.widthIn(max = 560.dp)) }
    LazyColumn(
        Modifier.fillMaxSize().then(if (tv) Modifier else Modifier.statusBarsPadding()),
        state = p.list,
        contentPadding = PaddingValues(horizontal = pad, vertical = Space.top(tv)),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                ScreenTop("Kids lock: " + p.profileName, tv, back = { if (p.draft != null) Playback.note("Kids lock changes not saved"); Pages.back() })
                if (!saved.hasPin) {
                    line("A locked profile can't leave itself, change settings or switch profile without the parent PIN, and can have an age limit, bedtime and a daily limit. The same lock and PIN apply in Classic and on your other devices.")()
                    Button("Choose a PIN and lock ${p.profileName}", Modifier.fillMaxWidth(), primary = true) {
                        Pin.askNew { pin -> Kids.save(saved.withPin(pin).lock(p.profileId)); Playback.note("${p.profileName} is locked") }
                    }
                    return@Column
                }
                if (p.draft != null) {
                    Button("Save changes (parent PIN)", Modifier.fillMaxWidth(), primary = true) {
                        Pin.ask("Parent PIN to save") { Kids.save(p.draft!!); p.draft = null }
                    }
                    Button("Discard changes", Modifier.fillMaxWidth()) { p.draft = null }
                }
                fun edit(n: KidsLock.State) { p.draft = n }
                if (s.isLocked(p.profileId)) Button("${p.profileName}: locked  ·  unlock", Modifier.fillMaxWidth()) { edit(s.unlock(p.profileId)) }
                else Button("${p.profileName}: not locked  ·  lock", Modifier.fillMaxWidth()) {
                    // Locking only makes things stricter: straight away.
                    if (p.draft == null) Kids.save(saved.lock(p.profileId)) else edit(s.lock(p.profileId))
                }
                Button("Hide Search in locked profiles: " + if (s.hideExtras) "on" else "off", Modifier.fillMaxWidth()) { edit(s.withHide(!s.hideExtras)) }
                Button("Age limit: " + KidsLock.ageLabel(s.maxAge), Modifier.fillMaxWidth()) {
                    if (Shared.text("tmdbKey").isBlank()) Playback.note("The age limit needs a TMDB key (You › Checks › Other keys) for the ratings")
                    else edit(s.withAge(KidsLock.AGES[(KidsLock.AGES.indexOf(s.maxAge).coerceAtLeast(0) + 1) % KidsLock.AGES.size]))
                }
                if (Shared.text("tmdbKey").isBlank()) line("The age limit needs a TMDB key (You › Checks › Other keys) to know each title's rating.")()
                Button("Bedtime: " + KidsTime.bedtimeLabel(s), Modifier.fillMaxWidth()) { edit(s.withBedtime(KidsTime.next(KidsTime.BEDTIMES, s.bedtime))) }
                if (s.bedtime >= 0) Button("Allowed again from " + KidsTime.clock(s.wake), Modifier.fillMaxWidth()) { edit(s.withWake(KidsTime.next(KidsTime.WAKES, s.wake))) }
                Button("Daily watch limit: " + KidsTime.dailyLabel(s.dailyMins), Modifier.fillMaxWidth()) { edit(s.withDaily(KidsTime.next(KidsTime.DAILY, s.dailyMins))) }
                Button("Change the parent PIN", Modifier.fillMaxWidth()) {
                    Pin.ask("Current PIN") { Pin.askNew { pin -> Kids.save((p.draft ?: Kids.state()).withPin(pin)); p.draft = null } }
                }
                val others = Profiles.all().filter { s.isLocked(it.id) && it.id != p.profileId }.map { it.name }
                if (others.isNotEmpty()) line("Also locked: " + others.joinToString(", "))()
                line("Age limit, bedtime and the daily limit apply to every locked profile. Leaving a locked profile, its settings and switching profile ask for the PIN.")()
            }
        }
    }
}
