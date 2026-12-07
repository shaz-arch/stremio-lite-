package app.stremonino.modern

import android.content.Context
import android.content.SharedPreferences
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

/** Asks the tabs to switch (from outside the Shell): the Ready pop-up's Open. */
object TabNav {
    var request by mutableStateOf<Tab?>(null)
    /** A title page to open from anywhere (After watching's Back to the show). */
    var title by mutableStateOf<app.stremiolite.Meta?>(null)
}

/**
 * Ready to watch, said where you'll see it: a phone has its notification, a TV doesn't, so when
 * Stremonino opens (or comes back) with titles newly in Ready, a pop-up says so for a few seconds,
 * with Open. Each title is said once. The Basket tab also shows how many alerts are new.
 */
object ReadyNote {
    private var prefs: SharedPreferences? = null
    var text by mutableStateOf("")
        private set

    fun init(c: Context) { prefs = c.getSharedPreferences(Profiles.name("readynote"), Context.MODE_PRIVATE) }

    /** Titles in Ready not yet said: say them. */
    fun check() {
        val p = prefs ?: return
        val ready = MyQueue.lists().folders[app.stremiolite.Queue.Folder.READY].orEmpty()
        val said = p.getStringSet("said", emptySet()).orEmpty()
        val fresh = ready.filter { it.id !in said }
        // What's no longer in Ready is forgotten, so it's said again if it comes back.
        p.edit().putStringSet("said", (said.intersect(ready.map { it.id }.toSet()) + fresh.map { it.id }).toSet()).apply()
        if (fresh.isEmpty()) return
        val names = fresh.map { it.name.replace(Regex("""\s*\(\d{4}[^)]*\)$"""), "") }
        text = "Ready to watch: " + names.take(2).joinToString(", ") + if (names.size > 2) " and ${names.size - 2} more" else ""
    }

    fun close() { text = "" }
}

@Composable
fun ReadyBar(tv: Boolean) {
    val t = ReadyNote.text
    if (t.isEmpty()) return
    LaunchedEffect(t) { delay(12_000); ReadyNote.close() }
    // At the top, the same card as Up next; on a TV it has the remote (Open Ready first), and Back
    // or Later hands it back to where it was.
    PopCard(top = true, takesRemote = tv, onDismiss = { ReadyNote.close() }) {
        val first = androidx.compose.runtime.remember { androidx.compose.ui.focus.FocusRequester() }
        Text("Ready", fontFamily = Mono, fontSize = T.meta, color = Ink.amber)
        Text(t.removePrefix("Ready to watch: "), fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.title, color = Ink.text)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button("Open Ready", Modifier.focusRequester(first), primary = true) {
                ReadyNote.close(); QueueNav.folder = WFolder.READY; TabNav.request = Tab.Basket
            }
            Button("Later") { ReadyNote.close() }
        }
        if (tv) LaunchedEffect(Unit) { androidx.compose.runtime.withFrameNanos { }; runCatching { first.requestFocus() } }
    }
}
