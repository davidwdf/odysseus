// What an unfolded phone, or one on its side, has room for.
package hk.nextbus.app.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * [panel] is how wide the list is where it stands to the right of the map, under the rider's thumb, and null
 * where it slides up over the map. [short] is the cover of a flip phone.
 */
data class Room(val panel: Dp?, val short: Boolean)

val LocalRoom = staticCompositionLocalOf { Room(null, false) }

/** What a panel's header covers of it. The map beside it has no header. */
val LocalPanelHead = compositionLocalOf { 0.dp }

@Composable
fun rememberRoom(): Room {
    val window = LocalWindowInfo.current.containerSize
    val density = LocalDensity.current
    return remember(window, density) {
        with(density) {
            val (width, height) = window.width.toDp() to window.height.toDp()
            // Half, so that the two meet at the fold.
            if (width >= 600.dp) Room((width / 2).coerceAtMost(460.dp), false) else Room(null, height < 480.dp)
        }
    }
}

/** Keeps to what the map has of the screen. */
@Composable
fun Modifier.onMap(): Modifier = LocalRoom.current.panel?.let { padding(end = it) } ?: this
