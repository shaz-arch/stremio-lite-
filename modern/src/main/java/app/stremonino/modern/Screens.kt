@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package app.stremonino.modern

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.stremiolite.LibraryItems
import app.stremiolite.Meta
import app.stremiolite.PlayOutcome
import app.stremiolite.Queue
import app.stremiolite.SetupFlow
import app.stremiolite.WatchState
import coil.compose.AsyncImage

// ── Tonight (stage 1: your front-page rows as posters) ─────────────────

@Composable
fun HomeScreen(tv: Boolean, onOpen: (Meta) -> Unit) {
    LaunchedEffect(Unit) { HomeModel.loadOnce() }
    val pad = Space.side(tv)
    val version = Library.version
    val going = remember(version) { Library.continuing().take(20) }
    val marks = remember(version) { MyQueue.lists().marks }
    LazyColumn(
        Modifier.fillMaxSize().then(if (tv) Modifier else Modifier.statusBarsPadding()),
        state = HomeModel.scroll,
        contentPadding = PaddingValues(top = Space.top(tv), bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(Space.part(tv)),
    ) {
        item(key = "head") {
            Column(Modifier.padding(horizontal = pad), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                ScreenTop("Browse", tv, line = if (HomeModel.rows.isEmpty()) "" else "${HomeModel.rows.size} rows · for browsing")
                StreamBanner(tv)
                if (HomeModel.status.isNotEmpty()) {
                    val failed = HomeModel.status.startsWith("Couldn't")
                    Notice(HomeModel.status, if (failed) Mood.Problem else Mood.Loading, if (failed) "Try again" else null) { HomeModel.reload() }
                }
            }
        }
        items(HomeModel.rows, key = { it.key }) { row -> RowOfPosters(row, tv, pad, marks, onOpen) }
    }
}

/** A title from your library, as the screens' title type. */
fun metaOf(i: LibraryItems.Info) = Meta(i.id, i.type, i.name, "", "", "", emptyList(), "", poster = Library.poster(i.id))

/** "S01E02 · 12:09 left", "Next: S01E08", or "58:12 left". */
fun continueLine(i: LibraryItems.Info): String {
    val ep = WatchState.label(i.videoId)
    return when {
        i.upNext -> if (ep.isNotEmpty()) "Next: $ep" else "Next episode"
        i.duration > 0 && i.offset > 0 -> (if (ep.isNotEmpty()) "$ep · " else "") + PlayOutcome.clock((i.duration - i.offset).coerceAtLeast(0)) + " left"
        else -> ep
    }
}

/** Tonight's lead: the title you were last watching, ready to carry on. */
@Composable
private fun NextUp(i: LibraryItems.Info, tv: Boolean, pad: Dp, onOpen: (Meta) -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    val poster = Library.poster(i.id)
    Row(
        Modifier.padding(horizontal = pad).fillMaxWidth().clip(shape).background(Ink.raised).border(1.dp, Ink.line, shape).padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(Modifier.size(if (tv) 110.dp else 92.dp, if (tv) 165.dp else 138.dp).clip(RoundedCornerShape(8.dp)).background(Ink.line)) {
            if (poster.isNotEmpty()) AsyncImage(model = poster, contentDescription = i.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(if (i.upNext) "NEXT UP" else "CONTINUE", fontFamily = Mono, fontSize = T.small, color = Ink.amber)
            Text(i.name, fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.heading, color = Ink.text,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(continueLine(i), fontFamily = Body, fontSize = T.label, color = Ink.dim)
            Spacer(Modifier.height(4.dp))
            Button(if (i.upNext) "► Next episode" else "► Carry on", Modifier.fillMaxWidth(), primary = true) { onOpen(metaOf(i)) }
        }
    }
}

@Composable
private fun ContinueRow(list: List<LibraryItems.Info>, tv: Boolean, pad: Dp, onOpen: (Meta) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Continue", fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.title, color = Ink.text,
            modifier = Modifier.padding(horizontal = pad))
        LazyRow(contentPadding = PaddingValues(horizontal = pad), horizontalArrangement = Arrangement.spacedBy(Space.beside(tv))) {
            items(list, key = { it.id }) { i ->
                val frac = if (i.duration > 0 && i.offset > 1) (i.offset.toFloat() / i.duration).coerceIn(0f, 1f) else 0f
                Poster(metaOf(i), tv, caption = continueLine(i), progress = frac) { onOpen(metaOf(i)) }
            }
        }
    }
}

@Composable
fun RowOfPosters(row: PosterRow, tv: Boolean, pad: Dp, marks: Map<String, String>, onOpen: (Meta) -> Unit) {
    LaunchedEffect(row) { HomeModel.loadRow(row) }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.padding(horizontal = pad).clickable { Pages.open(Page.Catalogue(row.addon, row.catalog, row.title, asList = true)) },
            verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(row.title, fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.title, color = Ink.text,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            Text(row.tag, fontFamily = Body, fontSize = T.meta, color = Ink.dim, maxLines = 1)
            Text("All ›", fontFamily = Body, fontSize = T.meta, color = Ink.amber, maxLines = 1)
        }
        @Suppress("UNUSED_VARIABLE") val kv = Kids.version
        val metas = row.items?.let { Kids.visible(it) }
        if (metas == null || metas.isEmpty()) {
            val note = when {
                row.failed -> "Couldn't load this row."
                metas == null -> "Loading…"
                else -> "Nothing in this row right now."
            }
            Text(note, fontFamily = Body, fontSize = T.meta, color = Ink.dim, modifier = Modifier.padding(horizontal = pad))
        } else {
            LazyRow(
                state = row.scroll,
                contentPadding = PaddingValues(horizontal = pad),
                horizontalArrangement = Arrangement.spacedBy(Space.beside(tv)),
            ) {
                items(metas, key = { it.id }) { m -> Poster(m, tv, mark = marks[m.id] ?: "") { onOpen(m) } }
            }
        }
    }
}

/** A poster tile; the highlighted one gets the focus look (and grows a little on a TV). */
@Composable
fun Poster(m: Meta, tv: Boolean, caption: String = "", progress: Float = 0f, mark: String = "", click: () -> Unit) {
    val w = if (tv) 150.dp else 110.dp
    val shape = RoundedCornerShape(if (tv) 10.dp else 8.dp)
    val ring = rememberFocus()
    Column(Modifier.width(w), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(
            Modifier.size(w, w * 1.5f).focusLook(ring, shape, grow = true).clip(shape).background(Ink.raised)
                .clickable(onClick = click),
            contentAlignment = Alignment.BottomStart,
        ) {
            // The name shows until (or instead of) the picture.
            Text(m.name, fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.meta, color = Ink.dim,
                maxLines = 3, modifier = Modifier.padding(8.dp))
            PosterImage(m.id, m.type, m.poster, Modifier.fillMaxSize(), m.background)
            if (progress > 0f) Box(Modifier.fillMaxWidth(progress).height(4.dp).background(Ink.amber))
            // Where it is in your queue (watched, ready, waiting…), as a plain mark.
            if (mark.isNotEmpty()) Row(
                Modifier.align(Alignment.TopStart).padding(6.dp).clip(RoundedCornerShape(4.dp)).background(Ink.scrim)
                    .padding(horizontal = 5.dp, vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Glyphs.forMark(mark)?.let { Glyph(it, Ink.onScrim, IconSize.tiny) }
                Text(Glyphs.word(mark), fontFamily = Mono, fontSize = T.small, color = Ink.onScrim)
            }
        }
        Text(m.name, fontFamily = Body, fontSize = T.meta, color = if (ring.on) Ink.text else Ink.dim,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (caption.isNotEmpty()) Text(caption, fontFamily = Mono, fontSize = T.small, color = Ink.amber, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

// ── Settings (stage 1: the account) ───────────────────────────────────

@Composable
fun Later(tv: Boolean, title: String, text: String) {
    Column(
        Modifier.fillMaxSize().then(if (tv) Modifier else Modifier.statusBarsPadding())
            .padding(horizontal = Space.side(tv), vertical = Space.top(tv))
            .focusable(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        ScreenTop(title, tv)
        Notice(text)
    }
}

@Composable
fun Heading(text: String, tv: Boolean) =
    Text(text, fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = T.screen, color = Ink.text)

@Composable
private fun Info(label: String, value: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(label, fontFamily = Body, fontSize = T.body, color = Ink.dim, modifier = Modifier.width(90.dp))
        Text(value, fontFamily = Body, fontSize = T.body, color = Ink.text)
    }
}

