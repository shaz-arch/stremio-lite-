package app.stremonino.modern

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.stremiolite.Meta

/** The tabs, as Classic's Home sections: Watching, Browse, Index, App, then Settings. */
enum class Tab(val label: String) { Watching("Watching"), Browse("Browse"), Index("Index"), App("App"), Settings("Settings") }

/** The frame around every screen: tabs along the bottom on a phone, a menu down the left on a TV. */
@Composable
fun Shell(tv: Boolean, onSignOut: () -> Unit) {
    var tab by rememberSaveable { mutableStateOf(Tab.Watching) }
    var open by remember { mutableStateOf<Meta?>(null) }
    BackHandler(enabled = open != null) { open = null }
    BackHandler(enabled = open == null && tab != Tab.Watching) { tab = Tab.Watching }

    val title = open
    if (title != null) {
        // A title on its own, so the remote can't wander onto the rows behind it.
        TitleScreen(title, tv, close = { open = null }, openTitle = { open = it })
        return
    }
    if (tv) {
        Row(Modifier.fillMaxSize().background(Ink.ground)) {
            Rail(tab) { tab = it }
            Box(Modifier.weight(1f).fillMaxHeight()) { Content(tab, tv, { open = it }, onSignOut) }
        }
    } else {
        Column(Modifier.fillMaxSize().background(Ink.ground)) {
            Box(Modifier.weight(1f).fillMaxWidth()) { Content(tab, tv, { open = it }, onSignOut) }
            BottomTabs(tab) { tab = it }
        }
    }
}

@Composable
private fun Content(tab: Tab, tv: Boolean, onOpen: (Meta) -> Unit, onSignOut: () -> Unit) {
    when (tab) {
        Tab.Watching -> WatchingScreen(tv, onOpen)
        Tab.Browse -> HomeScreen(tv, onOpen)
        Tab.Index -> Later(tv, "Index", "Your Index folders come after Browse, as their own step.")
        Tab.App -> Later(tv, "App", "Live TV, News, the sleep timer and your profile come after the Index.")
        Tab.Settings -> SettingsScreen(tv, onSignOut)
    }
}

@Composable
private fun BottomTabs(current: Tab, pick: (Tab) -> Unit) {
    Column(Modifier.fillMaxWidth().background(Ink.bar)) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(Ink.line))
        Row(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(top = 6.dp, bottom = 8.dp),
            horizontalArrangement = Arrangement.SpaceAround,
        ) {
            Tab.entries.forEach { t ->
                val color = if (t == current) Ink.amber else Ink.dim
                Column(
                    Modifier.clip(RoundedCornerShape(10.dp)).clickable { pick(t) }
                        .widthIn(min = 60.dp).heightIn(min = 48.dp).padding(horizontal = 6.dp, vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    TabIcon(t, color)
                    Text(t.label, fontFamily = Body, fontSize = 11.sp, color = color)
                }
            }
        }
    }
}

@Composable
private fun Rail(current: Tab, pick: (Tab) -> Unit) {
    Column(
        Modifier.width(200.dp).fillMaxHeight().background(Ink.bar).padding(horizontal = 16.dp, vertical = 32.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text("Stremonino", fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = 22.sp, color = Ink.text,
            modifier = Modifier.padding(start = 12.dp, bottom = 20.dp))
        Tab.entries.forEach { t -> RailItem(t.label, t == current) { pick(t) } }
    }
}

@Composable
private fun RailItem(label: String, on: Boolean, click: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(10.dp)
    Box(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(shape)
            .background(if (on) Ink.amber else if (focused) Ink.raised else Color.Transparent)
            .then(if (focused) Modifier.border(2.dp, Ink.text, shape) else Modifier)
            .onFocusChanged { focused = it.isFocused }
            .clickable { click() }
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(label, fontFamily = Body, fontSize = 17.sp, color = if (on) Ink.onAmber else if (focused) Ink.text else Ink.dim)
    }
}

/** Plain line icons, drawn in the tab's colour (no icon set needed). */
@Composable
private fun TabIcon(t: Tab, color: Color) {
    Canvas(Modifier.size(22.dp)) {
        val s = Stroke(width = 1.8.dp.toPx())
        val u = size.width / 24f
        fun p(x: Float, y: Float) = Offset(x * u, y * u)
        fun line(x1: Float, y1: Float, x2: Float, y2: Float) = drawLine(color, p(x1, y1), p(x2, y2), s.width)
        when (t) {
            Tab.Watching -> { line(4f, 5f, 4f, 19f); line(4f, 5f, 19f, 12f); line(19f, 12f, 4f, 19f) }
            Tab.Browse -> { rect(this, color, s, p(3f, 4f), Size(8f * u, 7f * u)); rect(this, color, s, p(13f, 4f), Size(8f * u, 7f * u)); rect(this, color, s, p(3f, 13f), Size(8f * u, 7f * u)); rect(this, color, s, p(13f, 13f), Size(8f * u, 7f * u)) }
            Tab.Index -> { line(4f, 6f, 20f, 6f); line(4f, 12f, 20f, 12f); line(4f, 18f, 14f, 18f) }
            Tab.App -> { rect(this, color, s, p(4f, 4f), Size(16f * u, 16f * u)); line(4f, 9f, 20f, 9f) }
            Tab.Settings -> { drawCircle(color, 3f * u, p(12f, 12f), style = s); drawCircle(color, 8f * u, p(12f, 12f), style = s) }
        }
    }
}

private fun rect(d: DrawScope, color: Color, s: Stroke, at: Offset, size: Size) = d.drawRect(color, at, size, style = s)
