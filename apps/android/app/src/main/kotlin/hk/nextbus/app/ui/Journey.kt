// A route's two ends in small, as the list of stops draws them: a square for each terminus, and the line between.
package hk.nextbus.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme.colorScheme
import androidx.compose.material3.MaterialTheme.typography
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import hk.nextbus.kernel.StopMarkerKind

/** Where the route starts, over where it ends. A loop ends where it began, so its lower mark is where it turns back. */
@Composable
fun Journey(origin: String, destination: String, loop: Boolean, modifier: Modifier = Modifier) {
    val quiet = colorScheme.onSurfaceVariant
    val loud = colorScheme.onSurface
    var upper by remember { mutableIntStateOf(0) }
    var lower by remember { mutableIntStateOf(0) }
    Row(modifier.height(IntrinsicSize.Min)) {
        Spacer(
            Modifier.width(18.dp).fillMaxHeight().drawBehind {
                val top = Offset(5.5.dp.toPx(), upper / 2f)
                val bottom = Offset(top.x, size.height - lower / 2f)
                val gap = Offset(0f, 5.dp.toPx())
                val edge = Stroke(2.dp.toPx())
                val end = stopShape(if (loop) StopMarkerKind.STOP else StopMarkerKind.TERMINUS, bottom, 4.dp.toPx())
                drawLine(quiet, top + gap, bottom - gap, 1.5.dp.toPx(), alpha = 0.7f)
                drawPath(stopShape(StopMarkerKind.TERMINUS, top, 4.dp.toPx()), quiet, style = edge)
                drawPath(end, loud)
                drawPath(end, loud, style = edge)
            },
        )
        Column {
            Text(
                origin, Modifier.onSizeChanged { upper = it.height }, quiet,
                style = typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            Text(
                destination, Modifier.onSizeChanged { lower = it.height },
                style = typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
