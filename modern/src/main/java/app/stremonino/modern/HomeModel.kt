package app.stremonino.modern

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.stremiolite.Addon
import app.stremiolite.CataloguePages
import app.stremiolite.Folders
import app.stremiolite.Http
import app.stremiolite.Layout
import app.stremiolite.Meta
import app.stremiolite.MetaParse
import app.stremiolite.Stremio

/** One row of posters: an add-on catalogue, loaded when it first comes into view. */
class PosterRow(val addon: Addon, val catalog: Addon.Catalog, val title: String, val tag: String) {
    val key = Folders.rowKey(addon, catalog)
    var items by mutableStateOf<List<Meta>?>(null)
    /** A line under a poster, by title id (Bespoke's "81% · dry wit"); none on add-on rows. */
    var captions by mutableStateOf<Map<String, String>>(emptyMap())
    var failed by mutableStateOf(false)
    var loading = false
    /** Posters from last time: shown, but fetched again. */
    var stale = false
    /** Kept here so the row stays where you scrolled it when you come back. */
    val scroll = LazyListState()
}

/**
 * Home's rows: the same front page as Classic (your add-ons' rows, in your order, without the ones
 * you've hidden), taken from your account and its shared settings.
 */
object HomeModel {
    var status by mutableStateOf("")
    val rows = mutableStateListOf<PosterRow>()
    val scroll = LazyListState()
    @Volatile var addons: List<Addon> = emptyList()
        private set
    private var started = false
    /** Where the last add-ons and each row's first page are kept, so Browse shows at once on the next start. */
    var dir: java.io.File? = null
    private fun addonFile() = dir?.let { java.io.File(it, "addons.json") }
    private fun rowFile(url: String) = dir?.let { java.io.File(java.io.File(it, "rows").apply { mkdirs() }, Integer.toHexString(url.hashCode()) + ".json") }
    /** The Index: every folder with its sub-folders and rows, in your order (null until loaded). */
    var tree by mutableStateOf<Layout.Node?>(null)
        private set
    private var why = ""

    fun loadOnce() {
        if (started) return
        started = true
        // The add-ons from last time straight away (as Classic), then fresh ones behind them.
        if (addons.isEmpty()) runCatching { addonFile()?.takeIf { it.exists() }?.readText() }.getOrNull()?.let { text ->
            runCatching { Stremio.parseAddons(text) }.getOrNull()?.takeIf { it.isNotEmpty() }?.let { list -> addons = list; rearranged() }
        }
        load()
    }

    fun load(done: () -> Unit = {}) {
        val key = Account.authKey ?: return done()
        if (rows.isEmpty()) status = "Loading your add-ons…"
        ModernPlatform.async({
            // Each add-on's current rows from its own manifest, as Classic: the account keeps a slimmed
            // copy (AIOMetadata's stored manifest has only a few of the rows you set up).
            val json = Stremio.withLiveManifests(Stremio.addonsJson(key))
            val list = Stremio.parseAddons(json)
            runCatching { addonFile()?.writeText(json) }
            // Your layout and hidden rows from the account; still shows rows if that fails.
            val synced = runCatching { Shared.syncIn() }
            val layout = Shared.layout()
            val hidden = Shared.hiddenRows()
            val entries = Folders.entries(ComingRows.with(list), hidden, layout, indexAll = true)
            val front = Layout.front(entries, layout).distinctBy { Folders.rowKey(it.addon, it.catalog) }
            // Why Browse could be empty, in numbers (shown only then).
            val rowAddons = Folders.rowAddons(list).filter { !it.isLocal }
            val catalogues = rowAddons.sumOf { a -> a.catalogs.count { Folders.openable(it) } }
            why = "${list.size} add-ons, ${rowAddons.count { it.catalogs.isNotEmpty() }} with rows, $catalogues rows, " +
                "${hidden.size} hidden, ${entries.size} shown, ${entries.count { it.folder != null }} in Index folders, " +
                "layout ${if (layout.isEmpty) "none" else "${layout.folder.size} moved"}" +
                (synced.exceptionOrNull()?.let { ", account settings failed: " + Http.describe(it) } ?: "")
            Triple(list, front, Layout.tree(entries, layout))
        }) { r ->
            // Stremio's own profiles may have been renamed on another device.
            Profiles.all().map { it.parent }.filter { it.isNotEmpty() }.distinct().forEach { LoginsModel.load(it) }
            r.onSuccess { (list, front, index) ->
                tree = index
                addons = list
                // Continue watching and the watched marks, from the account.
                Library.pull(force = true)
                // Rows already showing (from last time's add-ons) keep their posters; each row fetched itself fresh.
                rearranged()
                status = if (front.isEmpty()) "No rows on Browse ($why)." else ""
                // Your streams, checked quietly (every few hours) so a problem shows before you sit down.
                StreamWatch.check()
                // The theme and clock from the account (another device may have changed them).
                Look.refresh()
                // This connection's speed, re-measured every few hours (Play best keeps to it).
                Speed.maybe()
                // Continue watching checked for streams, and new watchlist titles into the basket.
                MyQueue.checkContinue()
                WatchlistSync.check()
                // Waiting: a TV has no background check, so it's checked here when due (any device).
                MyQueue.checkWaitingIfDue()
                done()
            }.onFailure { e ->
                status = "Couldn't load your add-ons: " + Http.describe(e)
                started = false
                done()
            }
        }
    }

    /** Your add-ons, fetching them if Home hasn't yet (blocks: call in the background). */
    fun addonsNow(): List<Addon> {
        if (addons.isNotEmpty()) return addons
        val key = Account.authKey ?: return emptyList()
        return Stremio.parseAddons(Stremio.withLiveManifests(Stremio.addonsJson(key))).also { addons = it }
    }

    /** Where a title's details come from: your AIOMetadata (it follows your country), as Classic. */
    fun metaSource(all: List<Addon>, type: String, id: String): Addon? =
        all.filter { !it.isLocal && it.supports("meta", type, id) }.sortedBy { if (it.stickRows) 0 else if (app.stremiolite.AioRows.isAio(it)) 1 else 2 }.firstOrNull()

    /** Every row with its folder (hidden ones left out), from the add-ons and settings here. */
    fun entries(): List<Folders.Entry> = Folders.entries(ComingRows.with(addons), Shared.hiddenRows(), Shared.layout(), indexAll = true)

    /** After rows were arranged: Browse and the Index again, from the settings here. */
    fun rearranged() {
        if (addons.isEmpty()) return
        val layout = Shared.layout()
        val entries = entries()
        val front = Layout.front(entries, layout).distinctBy { Folders.rowKey(it.addon, it.catalog) }
        tree = Layout.tree(entries, layout)
        val keep = rows.associateBy { it.key }
        val main = front.filter { it.addon !== ComingRows.addon && it.addon !== ForYouRows.addon && !app.stremiolite.BrowsePicks.owns(it.addon) }.groupingBy { it.addon }.eachCount().maxByOrNull { it.value }?.key
        rows.clear()
        front.forEach { e ->
            val key = Folders.rowKey(e.addon, e.catalog)
            val tag = if (e.addon === ComingRows.addon) "by release date" else if (e.addon === ForYouRows.addon) "picked for you" else (if (e.addon === main || app.stremiolite.BrowsePicks.owns(e.addon)) "" else e.addon.name.substringBefore('|').trim().take(18) + " · ") + MetaParse.typeLabel(e.catalog.type)
            rows += PosterRow(e.addon, e.catalog, e.name, tag).also { n -> keep[key]?.let { o -> n.items = o.items; n.stale = o.stale } }
        }
    }

    /** Poster rows for a folder's rows, each saying where it comes from (AIOMetadata, Stremonino, Cinemeta…). */
    fun rowsFor(entries: List<Folders.Entry>): List<PosterRow> {
        return entries.distinctBy { Folders.rowKey(it.addon, it.catalog) }.map { e ->
            val tag = app.stremiolite.AddonNames.shown(e.addon.name.substringBefore('|').trim()).take(22) + " · " + MetaParse.typeLabel(e.catalog.type)
            PosterRow(e.addon, e.catalog, e.name, tag)
        }
    }

    /** A row's first posters, made ready before they're scrolled to. */
    private fun ahead(items: List<Meta>?) { items?.take(8)?.let { l -> Posters.prefetch(l.map { Posters.sized(Posters.of(it.id, it.poster)) }, poster = true) } }

    fun loadRow(r: PosterRow) {
        if ((r.items != null && !r.stale) || r.loading) return
        if (r.addon === ForYouRows.addon) { ForYouRows.load(r); return }
        if (r.addon === NowRows.addon) return   // filled by NowRows itself
        if (r.addon.id == GroupRows.ID) { GroupRows.fill(r); return }
        if (r.addon.id == ProfileNew.ID) { ProfileNew.fill(r); return }
        // A Browse copy (or a mix) of our own rows (Your groups, Your profile): filled from them, not fetched.
        if (app.stremiolite.BrowsePicks.owns(r.addon) && Synthetic.fill(r)) return
        // Coming soon: from your Releases lists, soonest first (not an add-on of its own).
        if (r.addon === ComingRows.addon) {
            r.loading = true
            ComingSoonModel.load(r.catalog.type) { metas -> r.loading = false; r.stale = false; r.items = metas }
            return
        }
        r.stale = false
        r.loading = true
        r.failed = false
        val url = CataloguePages.url(r.addon, r.catalog, 0)
        val savedDone = Perf.start("Browse row: saved posters")
        val freshDone = Perf.start("Browse row: from the add-on")
        // Last time's posters at once, then this time's.
        // (Read on the device's own queue: on the network one it waited behind every row's request.)
        ModernPlatform.asyncDisk({ runCatching { rowFile(url)?.takeIf { it.exists() }?.readText() }.getOrNull()?.let { MetaParse.parse(it) } }) { saved ->
            saved.getOrNull()?.takeIf { it.isNotEmpty() && r.items == null }?.let { savedDone(); r.items = it.distinctBy { m -> m.id }; ahead(r.items) }
            ModernPlatform.async({
                // A Browse pick (a copy, or rows combined): its rows' pages taken in turn.
                val text = if (app.stremiolite.BrowsePicks.owns(r.addon)) app.stremiolite.BrowsePicks.text(r.catalog, 0) else Http.get(url)
                val metas = MetaParse.parse(text)
                if (metas.isNotEmpty()) runCatching { rowFile(url)?.writeText(text) }
                metas
            }) { res ->
                r.loading = false
                // The same posters as last time: left as they are (no second redraw of the row).
                res.onSuccess { freshDone(); val fresh = it.distinctBy { m -> m.id }; if (r.items?.map { m -> m.id + m.poster + m.name } != fresh.map { m -> m.id + m.poster + m.name }) { r.items = fresh; ahead(fresh) } }
                    .onFailure { if (r.items == null) r.failed = true }
            }
        }
    }

    /** Fresh add-ons and rows from the account now ([done] when they're in). */
    fun reload(done: () -> Unit = {}) {
        forget()
        started = true
        load(done)
    }

    fun forget() {
        rows.clear()
        addons = emptyList()
        tree = null
        started = false
        status = ""
    }
}
