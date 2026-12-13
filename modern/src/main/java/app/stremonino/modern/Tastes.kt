package app.stremonino.modern

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.stremiolite.AccountLibrary
import app.stremiolite.Taste

/** You › Watching › Your tastes: the one-minute survey, a question per tier; each press counts at once (on the account). */
object TastesPage : Page()

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun TastesScreen(tv: Boolean) {
    val start = remember {
        Taste.parse(AccountLibrary.raw(Taste.ID)).firstOrNull { it.id == Taste.YOU }?.answers.orEmpty()
            .filter { it.startsWith("taste:") || it.startsWith("adventure:") }
    }
    var picked by remember { mutableStateOf(start.toSet()) }
    fun save(p: Set<String>) {
        picked = p
        if (Account.authKey != null) AccountLibrary.put(Account.authKey, Taste.with(AccountLibrary.raw(Taste.ID), Taste.YOU, "you", "Your tastes", "profile", p.toList()))
    }
    LazyColumn(
        Modifier.fillMaxSize().then(if (tv) Modifier else Modifier.statusBarsPadding()),
        contentPadding = PaddingValues(horizontal = Space.side(tv), vertical = Space.top(tv)),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item { ScreenTop("Your tastes", tv, back = { Pages.back() }, line = "About a minute. It steers Samples and suggestions; change it any time.") }
        Taste.TASTES.forEach { (q, options) ->
            item(key = q) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(q, fontFamily = Body, fontSize = T.body, color = Ink.text)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        options.forEach { o ->
                            val k = "taste:$o"
                            ToolChip(o, on = k in picked) { save(if (k in picked) picked - k else picked + k) }
                        }
                    }
                }
            }
        }
        item(key = "learnt") {
            val p = remember { TasteModel.profile() }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("What it's learnt so far", fontFamily = Body, fontSize = T.body, color = Ink.text)
                ToolChip("Your profile", on = false) { Pages.open(ProfilePage) }
                if (Extras.on) ToolChip("Open Stremonino Bespoke", on = false) { Pages.open(BespokePage) }
                // The welcome again (three favourites and the this-or-thats): adds to what it knows, takes nothing away.
                ToolChip("Run the welcome again", on = false) { Pages.open(WelcomePage) }
                if (Extras.on) ToolChip("Play the Genie", on = false) { Pages.open(GeniePage) }
                var ex by remember { mutableStateOf(Extras.on) }
                ToolChip(if (ex) "Extras: on" else "Extras: off", on = ex) { ex = !ex; Shared.putFlag("extras", ex); BespokeModel.ensureNow() }
                var confirm by remember { mutableStateOf(false) }
                ToolChip("Start over", on = false) { confirm = true }
                if (confirm) ActionPanel("Start over?", "Wipes what Stremonino has learnt about your taste, on every device. It can't be undone.", listOf(
                    Action("Start over, keep my playlists and Basket", main = true) { StartOver.run(keepLists = true); Pages.open(WelcomePage) },
                    Action("Start over and clear my playlists and Basket too") { StartOver.run(keepLists = false); Pages.open(WelcomePage) },
                    Action("Cancel") {},
                )) { confirm = false }
                if (p.empty) Text("Nothing yet: answer the survey after a few watches.", fontFamily = Body, fontSize = T.label, color = Ink.dim)
                else {
                    val l = p.leans(); val a = p.avoids()
                    if (l.isNotEmpty()) Text("Leans towards: " + l.joinToString(", "), fontFamily = Body, fontSize = T.label, color = Ink.dim)
                    if (a.isNotEmpty()) Text("Steers clear of: " + a.joinToString(", "), fontFamily = Body, fontSize = T.label, color = Ink.dim)
                }
                val i = remember { InterestsModel.found() }
                if (i.subjects.isNotEmpty()) Text("Into: " + i.subjects.take(6).joinToString(", ") { it.name }, fontFamily = Body, fontSize = T.label, color = Ink.dim)
                if (i.people.isNotEmpty()) Text("People you follow: " + i.people.take(6).joinToString(", ") { it.name }, fontFamily = Body, fontSize = T.label, color = Ink.dim)
            }
        }
        item(key = "adventure") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 12.dp)) {
                Text("Tasters: how adventurous?", fontFamily = Body, fontSize = T.body, color = Ink.text)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Taste.ADVENTURE.forEach { o ->
                        val k = "adventure:$o"
                        ToolChip(o, on = k in picked) { save(picked.filterNot { it.startsWith("adventure:") }.toSet() + k) }
                    }
                }
            }
        }
    }
}
