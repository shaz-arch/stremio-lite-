package app.stremonino.modern

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.stremiolite.AddonFinder

/**
 * You › Your add-ons › Find add-ons, as Classic's: the add-on lists your add-ons offer, searched
 * and sorted; each one set up on its own page (a QR code on a TV) or installed straight away.
 */
class FindAddonsPage : Page() {
    var query by mutableStateOf("")
    var shown by mutableStateOf("")
    var all by mutableStateOf<List<AddonFinder.Entry>?>(null)
    var failed by mutableStateOf(false)
    var sortBy by mutableIntStateOf(0)
    var open by mutableStateOf<String?>(null)
    var note by mutableStateOf("")
    var asking by mutableStateOf(false)
}

private const val SITE_LIST = "https://stremio-addons.net/addons/stremio-addons.net"

@Composable
fun FindAddonsScreen(p: FindAddonsPage, tv: Boolean) {
    val ctx = LocalContext.current
    val sources = AddonFinder.sources(HomeModel.addons)
    LaunchedEffect(sources.size) {
        if (p.all != null || sources.isEmpty()) return@LaunchedEffect
        ModernPlatform.async({ sources.flatMap { runCatching { AddonFinder.list(it) }.getOrDefault(emptyList()) }.distinctBy { it.transportUrl } }) { r ->
            p.failed = r.isFailure; p.all = r.getOrDefault(emptyList())
        }
    }
    fun installed(id: String) = HomeModel.addons.any { it.id == id }
    fun openLink(url: String) {
        if (tv) { p.open = "qr:$url"; return }
        runCatching { ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url))) }.onFailure { p.open = "qr:$url" }
    }
    LazyColumn(
        Modifier.fillMaxSize().then(if (tv) Modifier else Modifier.statusBarsPadding()),
        state = p.list,
        contentPadding = PaddingValues(horizontal = if (tv) 40.dp else 20.dp, vertical = if (tv) 36.dp else 16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        item { Button("Back") { Pages.back() } }
        item { Heading("Find add-ons", tv) }
        if (sources.isEmpty()) {
            item { Text("None of your add-ons offer an add-on list. Add the stremio-addons.net list to browse one.", fontFamily = Body, fontSize = 14.sp, color = Ink.dim) }
        } else {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(p.query, { p.query = it }, label = { Text("Search add-ons") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                        colors = OutlinedTextFieldDefaults.colors(focusedTextColor = Ink.text, unfocusedTextColor = Ink.text,
                            focusedBorderColor = Ink.amber, unfocusedBorderColor = Ink.line, cursorColor = Ink.amber))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button("Search", primary = true) { p.shown = p.query.trim() }
                        Button("Sort: " + AddonFinder.SORTS[p.sortBy]) { p.sortBy = (p.sortBy + 1) % AddonFinder.SORTS.size }
                    }
                    Text("From: " + sources.joinToString(", ") { it.label }, fontFamily = Mono, fontSize = 11.sp, color = Ink.dim)
                }
            }
            val all = p.all
            when {
                all == null -> item { Text("Loading the lists…", fontFamily = Body, fontSize = 14.sp, color = Ink.dim) }
                all.isEmpty() -> item { Text(if (p.failed) "Couldn't load the lists." else "The lists are empty.", fontFamily = Body, fontSize = 14.sp, color = Ink.dim) }
                else -> AddonFinder.sorted(all.filter { AddonFinder.matches(it, p.shown) }, p.sortBy).forEach { (heading, list) ->
                    heading?.let { h -> item(key = "h:$h") {
                        Text("$h (${list.size})", fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = 15.sp, color = Ink.dim, modifier = Modifier.padding(top = 10.dp))
                    } }
                    list.forEach { e ->
                        item(key = "e:" + e.transportUrl) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                ListLine((if (installed(e.id)) "✓ " else "") + e.name, e.what.ifEmpty { "›" }, tv) {
                                    p.open = if (p.open == e.transportUrl) null else e.transportUrl
                                }
                                if (p.open == e.transportUrl || p.open == "qr:" + e.configureUrl) Column(
                                    Modifier.padding(start = 14.dp).widthIn(max = 600.dp), verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    if (installed(e.id)) Text("✓ Installed on your account", fontFamily = Body, fontSize = 13.sp, color = Ink.amber)
                                    if (e.description.isNotEmpty()) Text(e.description.take(400), fontFamily = Body, fontSize = 13.sp, color = Ink.dim)
                                    if (e.version.isNotEmpty()) Text("Version " + e.version, fontFamily = Mono, fontSize = 11.sp, color = Ink.dim)
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        if (e.configurable || e.configurationRequired) Button("Set it up on its page") { openLink(e.configureUrl) }
                                        if (!e.configurationRequired) Button(if (e.configurable) "Install as it is" else "Install", primary = true) {
                                            AddonInstall.install(e.transportUrl) { p.note = it }
                                        }
                                    }
                                    if (e.configurable || e.configurationRequired) {
                                        Text("Set it up there, copy its install link, then paste it here.", fontFamily = Body, fontSize = 12.sp, color = Ink.dim)
                                        Button("Paste its install link") { p.asking = true }
                                    }
                                    if (p.open == "qr:" + e.configureUrl) LinkQr(e.configureUrl)
                                }
                            }
                        }
                    }
                }
            }
        }
        if (p.note.isNotEmpty()) item { Text(p.note, fontFamily = Body, fontSize = 13.sp, color = Ink.amber) }
        item { ListLine("Add the stremio-addons.net list", "›", tv) { if (tv) p.open = "qr:$SITE_LIST" else openLink(SITE_LIST) } }
        if (p.open == "qr:$SITE_LIST") item { LinkQr(SITE_LIST) }
    }
    if (p.asking) AskText("Add-on link", "Paste the add-on's install link (…/manifest.json).") { link ->
        p.asking = false
        if (!link.isNullOrBlank()) AddonInstall.install(link) { p.note = it }
    }
}
