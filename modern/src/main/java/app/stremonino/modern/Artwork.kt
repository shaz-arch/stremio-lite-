package app.stremonino.modern

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import coil.compose.AsyncImage

/** Where a title's logo art is: its own, else metahub's for an IMDb id; "" when there's none to try. */
fun logoUrl(id: String, own: String = ""): String =
    own.ifEmpty { if (id.startsWith("tt")) "https://images.metahub.space/logo/medium/${id.substringBefore(':')}/img" else "" }

/**
 * A title's name as its logo art (O11), as Stremio Origin draws it; the name in words while the
 * logo loads, when there's none, or when it can't be read on the page ([onLight]: a light page).
 */
@Composable
fun TitleLogo(
    id: String, name: String, own: String, maxHeight: Dp, maxWidth: Dp, fontSize: TextUnit, color: Color,
    modifier: Modifier = Modifier, onLight: Boolean = false, lines: Int = 2,
) {
    val url = if (onLight) "" else logoUrl(id, own)
    var state by remember(url) { mutableStateOf(if (url.isEmpty()) 2 else 0) } // 0 loading, 1 shown, 2 words
    Box(modifier, contentAlignment = Alignment.CenterStart) {
        if (state != 1) Text(name, fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = fontSize, color = color,
            maxLines = lines, overflow = TextOverflow.Ellipsis)
        if (url.isNotEmpty() && state != 2) AsyncImage(
            model = url, contentDescription = name, contentScale = ContentScale.Fit, alignment = Alignment.CenterStart,
            onSuccess = { state = 1 }, onError = { state = 2 },
            modifier = Modifier.heightIn(max = maxHeight).widthIn(max = maxWidth),
        )
    }
}

/**
 * While a title's page is open, the app's accent becomes a colour from its picture (O12): the most
 * lively one, made light enough to read on a dark page (or dark enough on a light one).
 */
@Composable
fun AccentFrom(picture: String, key: String) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    DisposableEffect(key) { onDispose { Ink.titleAccent = null } }
    LaunchedEffect(picture, Ink.light) {
        if (picture.isEmpty()) return@LaunchedEffect
        val req = coil.request.ImageRequest.Builder(ctx).data(picture).size(160).allowHardware(false).build()
        val bmp = (coil.Coil.imageLoader(ctx).execute(req) as? coil.request.SuccessResult)?.drawable
            ?.let { (it as? android.graphics.drawable.BitmapDrawable)?.bitmap } ?: return@LaunchedEffect
        val c = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            val p = androidx.palette.graphics.Palette.from(bmp).generate()
            val sw = p.vibrantSwatch ?: p.lightVibrantSwatch ?: p.darkVibrantSwatch ?: p.mutedSwatch ?: p.dominantSwatch
            sw?.hsl?.let { hsl ->
                val h = hsl[0]; val sat = hsl[1].coerceIn(0.45f, 0.85f)
                val l = if (Ink.light) hsl[2].coerceIn(0.30f, 0.42f) else hsl[2].coerceIn(0.58f, 0.70f)
                androidx.core.graphics.ColorUtils.HSLToColor(floatArrayOf(h, sat, l))
            }
        } ?: return@LaunchedEffect
        // A colour too close to grey says nothing: keep the amber.
        if (sat(c) < 0.3f) return@LaunchedEffect
        Ink.titleAccent = Color(c)
    }
}

private fun sat(c: Int): Float { val hsl = FloatArray(3); androidx.core.graphics.ColorUtils.colorToHSL(c, hsl); return hsl[1] }
