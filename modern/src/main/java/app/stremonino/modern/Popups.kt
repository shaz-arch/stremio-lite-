package app.stremonino.modern

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties

/**
 * The app's pop-ups, all one look: a card with a line round it. Ones that ask something (Ready,
 * Up next) sit at the top or bottom and, on a TV, take the remote; it goes back where it was when
 * they close, as they're a window of their own. Short messages ([Say]) sit at the bottom and don't.
 */
@Composable
fun PopCard(top: Boolean, takesRemote: Boolean, onDismiss: () -> Unit, content: @Composable () -> Unit) {
    val tv = LocalTv.current
    Popup(
        alignment = if (top) Alignment.TopCenter else Alignment.BottomCenter,
        onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = takesRemote, dismissOnBackPress = true, dismissOnClickOutside = false),
    ) {
        val shape = RoundedCornerShape(16.dp)
        val shown = androidx.compose.runtime.remember { androidx.compose.animation.core.MutableTransitionState(false).apply { targetState = true } }
        androidx.compose.animation.AnimatedVisibility(shown,
            enter = androidx.compose.animation.fadeIn(Motion.fade(220)) + androidx.compose.animation.slideInVertically(Motion.glide(320)) { if (top) -it / 3 else it / 3 }) {
        Column(
            Modifier.then(if (top) Modifier.statusBarsPadding() else Modifier.navigationBarsPadding())
                .padding(horizontal = if (tv) 40.dp else 12.dp, vertical = if (tv) 28.dp else 12.dp)
                .widthIn(max = 640.dp).fillMaxWidth()
                .clip(shape).background(Ink.raised).border(1.dp, Ink.line, shape).padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) { content() }
        }
    }
}

/** Short messages ("Added to Next watch", "In Checkout"): one at a time, at the bottom, for a few seconds. */
object Say {
    var text by mutableStateOf("")
        private set
    private var n by mutableStateOf(0)
    val count get() = n
    fun it(t: String) { if (t.isBlank()) return; text = t; n++ }
    fun clear() { text = "" }
}

@Composable
fun SayHost() {
    val t = Say.text
    if (t.isEmpty()) return
    val tv = LocalTv.current
    LaunchedEffect(Say.count) { kotlinx.coroutines.delay(if (t.length > 60) 4_500 else 2_800); Say.clear() }
    Popup(alignment = Alignment.BottomCenter, properties = PopupProperties(focusable = false)) {
        val shape = RoundedCornerShape(50)
        val shown = androidx.compose.runtime.remember(Say.count) { androidx.compose.animation.core.MutableTransitionState(false).apply { targetState = true } }
        androidx.compose.animation.AnimatedVisibility(shown,
            enter = androidx.compose.animation.fadeIn(Motion.fade(200)) + androidx.compose.animation.slideInVertically(Motion.glide(300)) { it / 2 }) {
        Text(t, fontFamily = Body, fontWeight = FontWeight.Medium, fontSize = T.label, color = Ink.text, maxLines = 3,
            modifier = Modifier.navigationBarsPadding().padding(bottom = if (tv) 36.dp else 84.dp, start = 24.dp, end = 24.dp)
                .widthIn(max = 620.dp).clip(shape).background(Ink.raised).border(1.dp, Ink.amber, shape)
                .clickable { Say.clear() }.padding(horizontal = 20.dp, vertical = 12.dp))
        }
    }
}
