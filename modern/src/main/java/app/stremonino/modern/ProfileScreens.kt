package app.stremonino.modern

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** "Who's watching?" at start (two or more profiles): pick one, or carry on with the last. */
@Composable
fun WhoScreen(tv: Boolean, done: () -> Unit) {
    val act = LocalContext.current as? android.app.Activity
    @Suppress("UNUSED_VARIABLE") val v = Kids.version
    val s = Kids.state()
    Box(Modifier.fillMaxSize().background(Ink.ground), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier.widthIn(max = 560.dp).fillMaxWidth().statusBarsPadding().verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = if (tv) 48.dp else 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Who's watching?", fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.screen, color = Ink.text)
            Profiles.all().forEach { p ->
                val here = p.id == Profiles.currentId
                Button(p.name + (if (s.isLocked(p.id)) "  ·  kids" else ""), Modifier.fillMaxWidth(), primary = here) {
                    if (here) done() else act?.let { Profiles.switchTo(it, p.id) }
                }
            }
            Box(Modifier.fillMaxWidth().padding(vertical = 4.dp).background(Ink.line).padding(top = 1.dp))
            // As Classic: a new profile (create a free Stremio account, sign in with a code or with
            // email and password), and managing them (You › Profiles: rename, kids lock, remove).
            Button("Add a profile", Modifier.fillMaxWidth()) { act?.let { Profiles.addNew(it) } }
            Button("Manage profiles", Modifier.fillMaxWidth()) { TabNav.request = Tab.You; done() }
            Button("Don't ask at start", Modifier.fillMaxWidth()) { Profiles.askAtStart = false; done() }
        }
    }
}

/** You › Profiles: who's in use, switching, adding, renaming, the kids lock. */
@Composable
fun ProfilesSection(tv: Boolean) {
    val act = LocalContext.current as? android.app.Activity
    @Suppress("UNUSED_VARIABLE") val v = Kids.version
    var renaming by remember { mutableStateOf<String?>(null) }
    var newName by remember { mutableStateOf("") }
    var removing by remember { mutableStateOf<String?>(null) }
    var ask by remember { mutableStateOf(Profiles.askAtStart) }
    val s = Kids.state()
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Profiles", fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.body, color = Ink.text, modifier = Modifier.padding(top = 8.dp))
        Profiles.all().forEach { p ->
            val here = p.id == Profiles.currentId
            val tag = listOfNotNull(if (here) "in use" else null, if (s.isLocked(p.id)) "locked" else null).joinToString(" · ")
            Text(p.name + (if (tag.isNotEmpty()) "  ($tag)" else "") + Profiles.email(p.id).let { if (it.isEmpty()) "" else "  ·  $it" },
                fontFamily = Body, fontSize = T.body, color = Ink.text)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!here) Button("Switch") { act?.let { Profiles.switchTo(it, p.id) } }
                Button("Rename") { renaming = p.id; newName = p.name }
                Button("Kids lock") { Pages.open(KidsPage(p.id, p.name)) }
                if (!here) Button(if (removing == p.id) "Yes, remove" else "Remove") {
                    if (removing == p.id) { Profiles.remove(act ?: return@Button, p.id); removing = null } else removing = p.id
                }
            }
            if (removing == p.id) Text("Takes ${p.name} off this device. Its Stremio account and everything in it stay.", fontFamily = Body, fontSize = T.label, color = Ink.dim)
            if (renaming == p.id) Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(newName, { newName = it }, singleLine = true, modifier = Modifier.widthIn(max = 280.dp))
                Button("Save", primary = true) { Profiles.rename(p.id, newName); renaming = null }
            }
        }
        Button("Add a profile") { act?.let { Profiles.addNew(it) } }
        if (Profiles.all().size > 1) Button("Ask who's watching at start: " + if (ask) "on" else "off") {
            ask = !ask; Profiles.askAtStart = ask
        }
        Text("Each profile is a Stremio account with its own add-ons, Basket and history. The kids lock and its PIN are the same as Classic's and follow the accounts to your other devices.",
            fontFamily = Body, fontSize = T.label, color = Ink.dim, modifier = Modifier.widthIn(max = 560.dp))
    }
}
