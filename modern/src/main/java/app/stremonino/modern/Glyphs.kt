package app.stremonino.modern

import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.PlaylistPlay
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.HighQuality
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.NotificationsNone
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.ShoppingBasket
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.stremiolite.Marks

/** The one icon set's pictures for Classic's marks, so lists, posters and folders all use the same ones. */
object Glyphs {
    fun forMark(mark: String?): ImageVector? = when (mark) {
        Marks.WATCHED -> Icons.Outlined.Visibility
        Marks.CONTINUE -> Icons.Outlined.History
        Marks.NEXT -> Icons.AutoMirrored.Outlined.PlaylistPlay
        Marks.READY -> Icons.Outlined.CheckCircle
        Marks.BETTER -> Icons.Outlined.HighQuality
        Marks.WAITING -> Icons.Outlined.Schedule
        Marks.BASKET -> Icons.Outlined.ShoppingBasket
        Marks.FAVOURITE -> Icons.Outlined.FavoriteBorder
        Marks.FOLLOWING -> Icons.Outlined.NotificationsNone
        else -> null
    }

    /** A mark's word, without its old text symbol ("watched", "ready"…). */
    fun word(mark: String?): String = if (mark == Marks.BASKET) "check out"
        else app.stremiolite.Queue.word(mark).substringAfter(' ').let { if (it == "♡") "favourite" else it }
}

/** An icon from the set, in one of its three sizes ([IconSize]) and in the text's colour. */
@Composable
fun Glyph(icon: ImageVector, color: Color, size: Dp = IconSize.inline) {
    Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(size))
}
