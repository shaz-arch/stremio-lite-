package app.stremonino.modern

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.font.FontWeight

/**
 * The Taste lab's guess for you, in blue, on a title page's and Browse's header, set against the titles you've
 * scored: "Likely good · beats 62% of yours" (a "?" when it isn't sure yet), the kind when it's one you don't
 * watch, "You scored 8.5 · beats 70% of yours" for a title you've scored. Worked out in the background.
 */
@Composable
fun ForYouTag(id: String, type: String, genres: List<String>, year: String, rating: String) {
    val tt = id.substringBefore(':')
    @Suppress("UNUSED_VARIABLE") val lv = Library.version
    var text by remember(tt) { mutableStateOf("") }
    androidx.compose.runtime.LaunchedEffect(tt, lv) {
        text = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            RankModel.of(tt)?.let { r -> return@withContext "You scored " + r.shown + (Predicted.standing(r.score)?.let { " · beats ${it.first}% of yours" } ?: "") }
            val g = runCatching { Predicted.of(tt, genres.map { it.lowercase() }, year, rating) }.getOrNull()
            when {
                g == null -> "Not sure yet"
                g.capped -> g.parts.firstOrNull { it.key == "kind" }?.label?.substringAfter(": ", "")?.ifEmpty { null }?.replaceFirstChar { it.uppercase() }
                    ?: g.parts.firstOrNull { it.key == "kind" }?.label ?: "Not your usual kind"
                else -> Predicted.standing(g.score)?.let { (beats, word) -> word + (if (g.sure) "" else "?") + " · beats $beats% of yours" }
                    ?: (if (g.sure) "For you · ${g.percent}%" else "Not sure yet · ${g.percent}%")
            }
        }
    }
    if (text.isNotEmpty()) Text(text, fontFamily = Mono, fontWeight = FontWeight.Bold, fontSize = T.meta, color = Ink.blue, maxLines = 1)
}
