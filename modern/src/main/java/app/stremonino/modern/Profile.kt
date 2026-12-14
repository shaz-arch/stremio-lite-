package app.stremonino.modern

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.stremiolite.AccountLibrary
import app.stremiolite.Meta
import app.stremiolite.Profile

/** Your profile on the account (core [Profile]): read, and written again when your rankings have moved on. */
object ProfileModel {
    var version by mutableStateOf(0)
        private set
    @Volatile private var writing = false

    fun written(): Profile.Written? = Profile.parse(AccountLibrary.raw(Profile.ID))

    /** Whether it should be written again: none yet (from three rankings), or three or more rankings new or changed since. */
    fun stale(): Boolean {
        val ranks = RankModel.all()
        if (ranks.size < 3) return false
        val w = written() ?: return true
        // Written the old, wordier way: written again, plainly.
        if (w.v < 4) return true
        return Profile.changes(w.from, Profile.signature(ranks)) >= 3
    }

    fun write(done: (Boolean) -> Unit = {}) {
        if (writing) return
        val key = Account.authKey ?: return
        writing = true
        val ranks = RankModel.all()
        ModernPlatform.async({ Profile.write(Shared.text("geminiKey"), AccountLibrary.raw(Profile.ID), ranks) }) { r ->
            writing = false
            val rec = r.getOrNull()
            if (rec != null) { AccountLibrary.put(key, rec); version++ }
            done(rec != null)
        }
    }

    val busy get() = writing
}

/**
 * Your profile: your groups (what links them, the titles), what runs through everything, what it's
 * noticed, and your rankings under it as the evidence. Each group can be searched on its own (More
 * like this: modern only).
 */
object ProfilePage : Page()

@Composable
fun ProfileScreen(tv: Boolean, onOpen: (Meta) -> Unit) {
    @Suppress("UNUSED_VARIABLE") val fv0 = FactsModel.version
    val ranks = remember { RankModel.all() }
    val kinds = remember(fv0) { GroupsModel.rows() }
    LazyColumn(
        Modifier.fillMaxSize().then(if (tv) Modifier else Modifier.statusBarsPadding()),
        contentPadding = PaddingValues(horizontal = Space.side(tv), vertical = Space.top(tv)),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            ScreenTop("Your groups", tv, back = { Pages.back() }, line = if (kinds.isEmpty())
                (if (ranks.isEmpty()) "Score what you've watched and your groups appear, by kind of title." else "Your scored titles are being looked up; their groups appear in a moment.")
                else "What you've scored, by kind of title. Each opens titles matched to it (experimental).")
        }
        items(kinds, key = { "k:" + it.name }) { g ->
            val ring = rememberFocus()
            val shape = RoundedCornerShape(14.dp)
            Column(Modifier.fillMaxWidth().focusLook(ring, shape).clip(shape).background(Ink.raised)
                .clickable { MatchesPage.picked = g.members; MatchesPage.group = g.name; Pages.open(MatchesPage) }.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                androidx.compose.foundation.layout.Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    androidx.compose.foundation.layout.Box(Modifier.size(10.dp).clip(RoundedCornerShape(5.dp)).background(KindColour.of(g.name)))
                    Text(g.name + " ›", fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.title, color = Ink.text)
                }
                Text("${g.members.size} scored · average " + "%.1f".format(java.util.Locale.UK, g.members.map { it.score }.average()), fontFamily = Body, fontSize = T.meta, color = Ink.dim)
                Text(g.members.sortedByDescending { it.score }.joinToString(" · ") { "${it.name} ${it.shown}" }, fontFamily = Mono, fontSize = T.small, color = Ink.amber)
            }
        }
    }
}
