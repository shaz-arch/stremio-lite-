package app.stremonino.modern

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.stremiolite.AppLinks

/** You › Share Stremonino, as Classic's: the download links to send (a phone) or scan (a TV). */
class SharePage : Page() {
    var qr by mutableStateOf("")
}

@Composable
fun ShareScreen(p: SharePage, tv: Boolean) {
    val ctx = LocalContext.current
    fun send(text: String) {
        runCatching { ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "Share Stremonino")) }
    }
    fun link(label: String, url: String, text: String) = @Composable {
        ListLine(label, if (tv) "QR ›" else "share ›", tv) { if (tv) p.qr = if (p.qr == url) "" else url else send(text) }
        if (p.qr == url) LinkQr(url)
    }
    @Composable fun head(t: String) = Text(t, fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = 15.sp, color = Ink.dim, modifier = Modifier.padding(top = 12.dp))
    LazyColumn(
        Modifier.fillMaxSize().then(if (tv) Modifier else Modifier.statusBarsPadding()),
        state = p.list,
        contentPadding = PaddingValues(horizontal = if (tv) 40.dp else 20.dp, vertical = if (tv) 36.dp else 16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        item { Button("Back") { Pages.back() } }
        item { Heading("Share Stremonino", tv) }
        if (!tv) item { Button("Share all the links", primary = true) { send(AppLinks.message()) } }
        item { head("Modern: posters (phones, Fire TV 4K, Android TV)") }
        item { link("Modern", AppLinks.MODERN, "Stremonino Modern for Android: ${AppLinks.MODERN}\nOn a Fire TV, in the Downloader app type the code ${AppLinks.MODERN_CODE}")() }
        item { ListLine("Downloader code", AppLinks.MODERN_CODE, tv) {} }
        item { ListLine("Or type in Downloader", AppLinks.MODERN.removePrefix("https://"), tv) {} }
        item { head("Classic: text menus (any Fire Stick, Android 5+)") }
        item { link("Classic", AppLinks.ANDROID, "Stremonino for Android: ${AppLinks.ANDROID}\nOn a Fire Stick, in the Downloader app type the code ${AppLinks.DOWNLOADER_CODE}")() }
        item { ListLine("Downloader code", AppLinks.DOWNLOADER_CODE, tv) {} }
        item { ListLine("Or type in Downloader", AppLinks.ANDROID.removePrefix("https://"), tv) {} }
        item { head("Linux") }
        item { link("Linux app", AppLinks.LINUX, "Stremonino for Linux (needs Java 17): ${AppLinks.LINUX}\nRun it with: java -jar stremonino-linux.jar")() }
        item { ListLine("Run it with", "java -jar stremonino-linux.jar", tv) {} }
        item { head("All builds") }
        item { link("Releases page", AppLinks.PAGE, "Stremonino releases: ${AppLinks.PAGE}")() }
        item { Text("Everyone signs in with their own Stremio account (or makes a free one in the app).", fontFamily = Body, fontSize = 13.sp, color = Ink.dim) }
    }
}
