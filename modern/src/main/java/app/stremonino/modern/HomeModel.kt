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
    var failed by mutableStateOf(false)
    var loading = false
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
    /** The Index: every folder with its sub-folders and rows, in your order (null until loaded). */
    var tree by mutableStateOf<Layout.Node?>(null)
        private set
    private var why = ""

    fun loadOnce() {
        if (started) return
        started = true
        load()
    }

    fun load(done: () -> Unit = {}) {
        val key = Account.authKey ?: return done()
        status = "Loading your add-ons…"
        ModernPlatform.async({
            // Each add-on's current rows from its own manifest, as Classic: the account keeps a slimmed
            // copy (AIOMetadata's stored manifest has only a few of the rows you set up).
            val list = Stremio.parseAddons(Stremio.withLiveManifests(Stremio.addonsJson(key)))
            // Your layout and hidden rows from the account; still shows rows if that fails.
            val synced = runCatching { Shared.syncIn() }
            val layout = Shared.layout()
            val hidden = Shared.hiddenRows()
            val entries = Folders.entries(list, hidden, layout)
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
            r.onSuccess { (list, front, index) ->
                tree = index
                addons = list
                // Continue watching and the watched marks, from the account.
                Library.pull(force = true)
                // The add-on with the most rows (AIOMetadata) gets no name tag; others are labelled.
                val main = front.groupingBy { it.addon }.eachCount().maxByOrNull { it.value }?.key
                rows.clear()
                front.forEach { e ->
                    val tag = (if (e.addon === main) "" else e.addon.name.substringBefore('|').trim().take(18) + " · ") + MetaParse.typeLabel(e.catalog.type)
                    rows += PosterRow(e.addon, e.catalog, e.name, tag)
                }
                status = if (front.isEmpty()) "No rows on Browse ($why)." else ""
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

    /** Every row with its folder (hidden ones left out), from the add-ons and settings here. */
    fun entries(): List<Folders.Entry> = Folders.entries(addons, Shared.hiddenRows(), Shared.layout())

    /** After rows were arranged: Browse and the Index again, from the settings here. */
    fun rearranged() {
        if (addons.isEmpty()) return
        val layout = Shared.layout()
        val entries = entries()
        val front = Layout.front(entries, layout).distinctBy { Folders.rowKey(it.addon, it.catalog) }
        tree = Layout.tree(entries, layout)
        val keep = rows.associateBy { it.key }
        val main = front.groupingBy { it.addon }.eachCount().maxByOrNull { it.value }?.key
        rows.clear()
        front.forEach { e ->
            val key = Folders.rowKey(e.addon, e.catalog)
            val tag = (if (e.addon === main) "" else e.addon.name.substringBefore('|').trim().take(18) + " · ") + MetaParse.typeLabel(e.catalog.type)
            rows += keep[key]?.takeIf { it.title == e.name } ?: PosterRow(e.addon, e.catalog, e.name, tag)
        }
    }

    /** Poster rows for a folder's rows (the main add-on untagged, as on Browse). */
    fun rowsFor(entries: List<Folders.Entry>): List<PosterRow> {
        val main = entries.groupingBy { it.addon }.eachCount().maxByOrNull { it.value }?.key
        return entries.distinctBy { Folders.rowKey(it.addon, it.catalog) }.map { e ->
            val tag = (if (e.addon === main) "" else e.addon.name.substringBefore('|').trim().take(18) + " · ") + MetaParse.typeLabel(e.catalog.type)
            PosterRow(e.addon, e.catalog, e.name, tag)
        }
    }

    fun loadRow(r: PosterRow) {
        if (r.items != null || r.loading) return
        r.loading = true
        r.failed = false
        ModernPlatform.async({ CataloguePages.page(r.addon, r.catalog, 0) }) { res ->
            r.loading = false
            res.onSuccess { r.items = it.distinctBy { m -> m.id } }.onFailure { r.failed = true }
        }
    }

    fun forget() {
        rows.clear()
        addons = emptyList()
        tree = null
        started = false
        status = ""
    }
}
