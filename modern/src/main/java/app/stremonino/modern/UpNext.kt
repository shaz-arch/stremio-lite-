package app.stremonino.modern

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** "Next: S01E02 in 8 s", over whatever is showing, with Play now and Stop (Back stops too). */
@Composable
fun UpNextBar(tv: Boolean) {
    val w = Autoplay.next ?: return
    BackHandler { Autoplay.stop(); Playback.note("Autoplay stopped") }
    val focus = remember { FocusRequester() }
    LaunchedEffect(w.videoId) { runCatching { focus.requestFocus() } }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
        Column(
            Modifier.padding(if (tv) 40.dp else 16.dp).navigationBarsPadding().widthIn(max = 640.dp).fillMaxWidth()
                .clip(RoundedCornerShape(14.dp)).background(Ink.raised).padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("Up next", fontFamily = Mono, fontSize = 12.sp, color = Ink.amber)
            Text(w.name + " · " + w.label, fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = if (tv) 22.sp else 18.sp, color = Ink.text)
            Text("Starting in ${Autoplay.left} s", fontFamily = Body, fontSize = 14.sp, color = Ink.dim)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button("Play now", Modifier.focusRequester(focus), primary = true) { Autoplay.go() }
                Button("Stop") { Autoplay.stop(); Playback.note("Autoplay stopped") }
            }
        }
    }
}
