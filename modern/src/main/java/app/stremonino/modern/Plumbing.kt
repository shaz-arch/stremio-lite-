package app.stremonino.modern

import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import app.stremiolite.Async
import app.stremiolite.Http
import app.stremiolite.Layout
import app.stremiolite.Platform
import app.stremiolite.SharedSettings
import app.stremiolite.AccountLibrary
import app.stremiolite.Storage
import app.stremiolite.Stremio
import app.stremiolite.Sync
import org.json.JSONObject
import java.util.concurrent.Executors

/** The Modern app's side of the shared core's [Platform]: background threads and stored values. */
object ModernPlatform {
    private val pool = Executors.newFixedThreadPool(6)
    private val main = Handler(Looper.getMainLooper())
    private var installed = false

    fun install(context: Context) {
        if (installed) return
        installed = true
        val c = context.applicationContext
        Http.userAgent = "Stremonino Modern/${BuildConfig.VERSION_NAME} (Android)"
        // Posters: no fade-in, half-size pixels (they're small tiles), and once a poster is on the
        // device it's reused rather than fetched again whatever the picture server says.
        coil.Coil.setImageLoader(
            coil.ImageLoader.Builder(c).crossfade(false).allowRgb565(true).respectCacheHeaders(false).build(),
        )
        app.stremiolite.AgeRatings.dir = c.filesDir
        // Each profile keeps its own sign-in, settings, library and caches ([Profiles]).
        Profiles.init(c)
        HomeModel.dir = Profiles.dir(c)
        Platform.async = object : Async {
            override fun <T> background(work: () -> T, done: (Result<T>) -> Unit) = async(work, done)
            override fun later(delayMs: Long, block: () -> Unit) {
                main.postDelayed({ block() }, delayMs)
            }
        }
        Platform.storage = object : Storage {
            private fun prefs(store: String) = c.getSharedPreferences("store-$store", Context.MODE_PRIVATE)
            override fun get(store: String, key: String): String? = prefs(store).getString(key, null)
            override fun keys(store: String): List<String> = prefs(store).all.keys.toList()
            override fun edit(store: String, changes: Map<String, String?>) {
                val e = prefs(store).edit()
                for ((k, v) in changes) if (v == null) e.remove(k) else e.putString(k, v)
                e.apply()
            }
        }
        Account.init(c)
        Shared.init(c)
        Library.init(c)
        Playback.init(c)
        Offline.init(c)
        PlaySettings.init(c)
        SleepArm.init(c)
        ForYouModel.init(c)
        Kids.init(c)
        StreamWatch.init(c)
        Look.init(c)
        Speed.init(c)
        ReadyNote.init(c)
    }

    /** Quick reads from this device's own storage: never queued behind network requests. */
    private val disk = Executors.newFixedThreadPool(2)
    fun <T> asyncDisk(work: () -> T, done: (Result<T>) -> Unit) {
        disk.execute {
            val result = runCatching(work)
            main.post { done(result) }
        }
    }

    /** Runs [work] in the background, then [done] on the screen's thread. */
    fun <T> async(work: () -> T, done: (Result<T>) -> Unit) {
        pool.execute {
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND)
            val result = runCatching(work)
            main.post { done(result) }
        }
    }
}

/** Your Stremio account on this device (the same account as Classic, signed in separately). */
object Account {
    private lateinit var prefs: SharedPreferences

    fun init(c: Context) {
        prefs = c.getSharedPreferences(Profiles.name("account"), Context.MODE_PRIVATE)
    }

    val authKey: String? get() = prefs.getString("authKey", null)
    val email: String get() = prefs.getString("email", null) ?: ""

    fun signedIn(key: String, email: String) {
        prefs.edit().putString("authKey", key).putString("email", email).commit()
        Profiles.signedIn(email)
    }

    fun signOut() {
        val key = authKey
        prefs.edit().clear().apply()
        Shared.forget()
        Library.forget()
        ForYouModel.forget()
        if (key != null) ModernPlatform.async({ Stremio.logout(key) }) {}
    }
}

/**
 * The settings every device shares through your account (row layout, hidden rows, keys and so on),
 * taken from the account so Modern shows the same rows as Classic. Modern only reads them for now:
 * changing settings comes with the Settings stage.
 */
object Shared {
    private lateinit var prefs: SharedPreferences

    fun init(c: Context) {
        prefs = c.getSharedPreferences(Profiles.name("settings"), Context.MODE_PRIVATE)
        app.stremiolite.SoundPick.wanted = { flag(app.stremiolite.SoundPick.KEY) }
    }

    fun forget() = prefs.edit().clear().apply()

    fun layout(): Layout.Data = Layout.parse(prefs.getString("layout", null))

    /**
     * Changes the shared settings and sends them to your account. The account's latest are taken
     * first (so a change made in Classic meanwhile isn't undone), then [change] runs on those, then
     * they're sent; [done] runs on the main thread after.
     */
    fun change(change: () -> Unit, done: (Result<Unit>) -> Unit = {}) {
        ModernPlatform.async({
            runCatching { syncIn() }
            change()
            outgoing = null
            SharedSettings.syncOut(host)
            outgoing
        }) { r ->
            r.getOrNull()?.let { AccountLibrary.put(Account.authKey, it) }
            done(r.map { })
        }
    }
    @Volatile private var outgoing: JSONObject? = null

    /** Sends the settings here to the account as they are (after changes made here). */
    fun send(done: (Result<Unit>) -> Unit = {}) {
        ModernPlatform.async({ outgoing = null; SharedSettings.syncOut(host); outgoing }) { r ->
            r.getOrNull()?.let { AccountLibrary.put(Account.authKey, it) }
            done(r.map { })
        }
    }

    /** A text setting here (keys, region); synced ones go to the account with [send]. */
    fun putText(key: String, v: String) { prefs.edit().putString(key, v).commit() }
    fun putFlag(key: String, v: Boolean) { prefs.edit().putBoolean(key, v).commit() }
    fun putInt(key: String, v: Int) { prefs.edit().putInt(key, v).commit() }
    /** Forgets every setting here whose key starts with one of [prefixes]. */
    fun forget(vararg prefixes: String) {
        val e = prefs.edit()
        prefs.all.keys.filter { k -> prefixes.any { k.startsWith(it) } }.forEach { e.remove(it) }
        e.commit()
    }

    fun putLayout(d: Layout.Data) = prefs.edit().putString("layout", Layout.json(d)).commit()
    fun setHidden(key: String, hide: Boolean) {
        val now = hiddenRows().toMutableSet()
        if (hide) now += key else now -= key
        prefs.edit().putStringSet("hiddenRows", now).commit()
    }
    fun hiddenRows(): Set<String> = prefs.getStringSet("hiddenRows", emptySet()) ?: emptySet()
    /** A text setting from the account ("" if not set), e.g. "tmdbKey", "watchRegion". */
    fun text(key: String): String = runCatching { prefs.getString(key, null) }.getOrNull() ?: ""
    fun int(key: String, default: Int): Int = runCatching { prefs.getInt(key, default) }.getOrNull() ?: default
    fun flag(key: String): Boolean = runCatching { prefs.getBoolean(key, false) }.getOrNull() ?: false

    /** Takes the account's settings (blocks: call in the background). */
    fun syncIn(): Boolean {
        outgoing = null
        return SharedSettings.syncIn(host).also { outgoing?.let { AccountLibrary.put(Account.authKey, it) }; outgoing = null }
    }

    private val host = object : SharedSettings.Host {
        override fun has(key: String) = prefs.contains(key)
        override fun get(key: String, kind: SharedSettings.Kind): Any? {
            if (!prefs.contains(key)) return null
            return runCatching {
                when (kind) {
                    SharedSettings.Kind.INT -> prefs.getInt(key, 0)
                    SharedSettings.Kind.BOOL -> prefs.getBoolean(key, false)
                    SharedSettings.Kind.LONG -> prefs.getLong(key, 0L)
                    SharedSettings.Kind.TEXT -> prefs.getString(key, null)
                    SharedSettings.Kind.LIST -> prefs.getStringSet(key, null)?.toSet()
                }
            }.getOrNull()
        }
        override fun edit(changes: Map<String, Any?>) {
            val e = prefs.edit()
            for ((k, v) in changes) when (v) {
                null -> e.remove(k)
                is Int -> e.putInt(k, v)
                is Boolean -> e.putBoolean(k, v)
                is Long -> e.putLong(k, v)
                is String -> e.putString(k, v)
                is Set<*> -> e.putStringSet(k, v.filterIsInstance<String>().toSet())
            }
            e.apply()
        }
        override fun profileName(): String? = Profiles.ownName()
        override fun takeName(name: String) = Profiles.takeName(name)
        override fun record(): String? {
            val key = Account.authKey ?: return null
            return Sync.pullIds(key, listOf(SharedSettings.ID)).optJSONObject(0)?.toString()
        }
        // Sent from the main thread once worked out ([change]).
        override fun putRecord(item: JSONObject) { outgoing = item }
    }
}
