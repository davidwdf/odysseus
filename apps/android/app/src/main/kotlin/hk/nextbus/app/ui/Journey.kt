// A route's two ends as the list of stops draws them: a square for each terminus, and the line between.
package hk.nextbus.app.ui

import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme.colorScheme
import androidx.compose.material3.MaterialTheme.typography
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import hk.nextbus.kernel.StopMarkerKind
import kotlin.math.PI
import kotlin.math.sin

/** A change of direction on its way: 0 as it was, 1 as it is now. */
@Stable
class Turn(private var route: String) {
    var at by mutableFloatStateOf(1f)
        private set

    /** Half turns made so far, for what only ever turns onwards. */
    var turns by mutableIntStateOf(0)
        private set
    private val motion = Animatable(1f)

    /** Called as the new direction is first drawn, so it is never seen in place before it moves there. */
    internal fun to(next: String) {
        if (next == route) return
        route = next
        turns++
        at = 0f
    }

    internal suspend fun run() {
        if (at == 1f) return
        motion.snapTo(at)
        motion.animateTo(1f, spring(0.72f, 220f)) { this@Turn.at = value }
    }
}

@Composable
fun rememberTurn(routeId: String): Turn {
    val turn = remember { Turn(routeId) }
    val resolver = LocalContext.current.contentResolver
    val still = remember { Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
    turn.to(routeId)
    LaunchedEffect(routeId, still) { turn.run() }
    return turn
}

/**
 * Where the route starts, over where it ends. When the direction turns, each name goes to the other's place and the
 * line makes half a turn. A loop ends where it began, so its lower mark is the stop where it turns back.
 */
@Composable
fun Journey(
    origin: String,
    destination: String,
    loop: Boolean,
    modifier: Modifier = Modifier,
    turn: Turn? = null,
    from: TextStyle = typography.bodyMedium,
    to: TextStyle = typography.titleMedium,
    /** For names of one line that slide when they are too long, how often the rider asked to see them again. */
    asked: Int? = null,
) {
    val quiet = colorScheme.onSurfaceVariant
    val loud = colorScheme.onSurface
    var upper by remember { mutableIntStateOf(0) }
    var lower by remember { mutableIntStateOf(0) }
    val ratio = to.fontSize.value / from.fontSize.value

    /** Each name starts from the other's slot, at the other's size. */
    fun Modifier.crosses(down: Boolean) = if (turn == null) this else graphicsLayer {
        val left = 1 - turn.at
        val far = (upper + lower) / 2f
        translationY = if (down) -far * left else far * left
        // They pass on either side of each other, the one going up in front.
        val aside = sin(turn.at.coerceIn(0f, 1f) * PI.toFloat())
        translationX = aside * (if (down) 6 else 16).dp.toPx()
        alpha = 1 - aside * (if (down) 0.65f else 0.15f)
        val size = lerp(1f, if (down) 1 / ratio else ratio, left)
        scaleX = size
        scaleY = size
        transformOrigin = TransformOrigin(0f, 0.5f)
    }
    Row(modifier.height(IntrinsicSize.Min)) {
        Spacer(
            Modifier.width(18.dp).fillMaxHeight().drawBehind {
                val x = 5.5.dp.toPx()
                val top = Offset(x, upper / 2f)
                val bottom = Offset(x, size.height - lower / 2f)
                val left = 1 - (turn?.at ?: 1f)
                rotate(-180f * left, (top + bottom) / 2f) {
                    // What is quiet above is loud below, all the way round.
                    val was = left.coerceIn(0f, 1f)
                    end(top, lerp(quiet, loud, was), was)
                    end(bottom, lerp(loud, quiet, was), 1 - was, if (loop) StopMarkerKind.STOP else StopMarkerKind.TERMINUS)
                    drawLine(quiet, top + Offset(0f, 5.dp.toPx()), bottom - Offset(0f, 5.dp.toPx()), 1.5.dp.toPx(), alpha = 0.7f)
                }
            },
        )
        Column {
            Name(origin, from, asked, quiet, Modifier.onSizeChanged { upper = it.height }.crosses(down = false))
            Name(destination, to, asked, loud, Modifier.onSizeChanged { lower = it.height }.crosses(down = true))
        }
    }
}

@Composable
private fun Name(text: String, style: TextStyle, asked: Int?, color: Color, modifier: Modifier) = Box(modifier) {
    if (asked != null) Marquee(text, style, asked, color)
    else Text(text, color = color, style = style, maxLines = 2, overflow = TextOverflow.Ellipsis)
}

/** Where a route goes, where there is no room to say where it comes from. */
@Composable
fun Towards(destination: String, loop: Boolean) {
    val ink = colorScheme.onSurfaceVariant
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        Spacer(Modifier.size(11.dp).drawBehind { end(center, ink, 1f, if (loop) StopMarkerKind.STOP else StopMarkerKind.TERMINUS) })
        Text(destination, color = ink, style = typography.bodySmall)
    }
}

/** A terminus in small. [full] fills it in. */
private fun DrawScope.end(at: Offset, color: Color, full: Float, kind: StopMarkerKind = StopMarkerKind.TERMINUS) {
    val shape = stopShape(kind, at, 4.dp.toPx())
    drawPath(shape, color, full)
    drawPath(shape, color, style = Stroke(2.dp.toPx()))
}
