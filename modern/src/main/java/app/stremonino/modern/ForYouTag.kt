package app.stremonino.modern

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.font.FontWeight

/**
 * The Taste lab's chance for you, in blue, on a title page's and Browse's header: "For you · 92%" when it's
 * sure, "Not sure yet" when it isn't, "You scored 8.5" for a title you've scored. Worked out in the background.
 */
@Composable
fun ForYouTag(id: String, type: String, genres: List<String>, year: String, rating: String) {
    val tt = id.substringBefore(':')
    @Suppress("UNUSED_VARIABLE") val lv = Library.version
    var text by remember(tt) { mutableStateOf("") }
    androidx.compose.runtime.LaunchedEffect(tt, lv) {
        text = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            RankModel.of(tt)?.let { return@withContext "You scored " + it.shown }
            val g = runCatching { Predicted.of(tt, genres.map { it.lowercase() }, year, rating) }.getOrNull()
            when {
                g == null -> "Not sure yet"
                g.capped -> g.parts.firstOrNull { it.key == "kind" }?.label?.substringAfter(": ", "")?.ifEmpty { null }?.replaceFirstChar { it.uppercase() }
                    ?: g.parts.firstOrNull { it.key == "kind" }?.label ?: "Not your usual kind"
                g.sure -> "For you · ${g.percent}%"
                else -> "Not sure yet · ${g.percent}%"
            }
        }
    }
    if (text.isNotEmpty()) Text(text, fontFamily = Mono, fontWeight = FontWeight.Bold, fontSize = T.meta, color = Ink.blue, maxLines = 1)
}
