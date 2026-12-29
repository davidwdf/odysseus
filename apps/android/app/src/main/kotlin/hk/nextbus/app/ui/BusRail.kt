package hk.nextbus.app.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.MaterialTheme.colorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.dp
import hk.nextbus.kernel.BusMarker
import hk.nextbus.kernel.RouteVehicle
import hk.nextbus.tokens.NextBusTokens.Motion
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs

/** Where the rail and its nodes sit in a stop's row. */
val RailCentreX = 30.dp
val RailWidth = RailCentreX * 2
val NodeSize = 26.dp
val NodeCentreY = 25.dp
val RailLine = 4.dp

private val TokenRadius = 15.dp
private val TokenWall = 4.dp
private val ThroatReach = (TokenRadius + TokenWall) * 1.9f
private const val TRAVEL_MS = 700

/** At a stop, or midway into it. The bus at the first stop is waiting there, not approaching. */
val BusMarker.railPosition: Float get() = if (atStop || toIndex == 0) toIndex.toFloat() else toIndex - 0.5f

/**
 * For each of [next], which of [previous] it is, or null for a bus not seen before. Both run along the
 * line in order. Buses only go forward, give or take one stop of guesswork. Matching starts from the
 * front, so buses close together each move up instead of trading places.
 */
fun matchBuses(previous: List<Float>, next: List<Float>): List<Int?> {
    var free = previous.size
    return next.asReversed().map { at ->
        (free - 1 downTo 0).filter { previous[it] <= at + 1 }.minByOrNull { abs(previous[it] - at) }
            ?.also { free = it }
    }.asReversed()
}

@Stable
class Token(at: Float, alpha: Float) {
    val at = Animatable(at)
    val alpha = Animatable(alpha)
    var leaving = false
}

/** The buses on screen, shared by the rows, whose rail swells around each, and [BusLayer]. */
@Stable
class Tokens {
    val all = mutableStateListOf<Token>()
    private var route: String? = null

    /** Moves the buses to [positions]; on another route, or the first time, they are simply there. */
    suspend fun show(routeId: String, positions: List<Float>?) {
        if (route != routeId) {
            route = routeId
            all.clear()
        }
        all.removeAll { it.leaving }
        if (positions == null) return
        val held = all.sortedBy { it.at.targetValue }
        val matches = matchBuses(held.map { it.at.targetValue }, positions)
        coroutineScope {
            held.filterIndexed { i, _ -> i !in matches }.forEach {
                it.leaving = true
                launch {
                    it.alpha.animateTo(0f, tween(Motion.slow))
                    all.remove(it)
                }
            }
            positions.forEachIndexed { i, at ->
                val token = matches[i]?.let(held::get) ?: Token(at, 0f).also(all::add)
                launch { token.alpha.animateTo(1f, tween(Motion.slow)) }
                if (token.at.targetValue != at || token.at.value != at) {
                    launch { token.at.animateTo(at, tween(TRAVEL_MS, easing = FastOutSlowInEasing)) }
                }
            }
        }
    }
}

@Composable
fun rememberBuses(routeId: String, buses: List<BusMarker>?): Tokens {
    val tokens = remember { Tokens() }
    val positions = buses?.map { it.railPosition }
    LaunchedEffect(routeId, positions) { tokens.show(routeId, positions) }
    return tokens
}

/** Where a bus is down the list, or null while its row is off screen. */
private fun DrawScope.centreY(token: Token, list: LazyListState, firstStop: Int): Float? {
    val at = token.at.value
    val row = list.layoutInfo.visibleItemsInfo.find { it.index == firstStop + at.toInt() } ?: return null
    return row.offset + NodeCentreY.toPx() + (at - at.toInt()) * row.size
}

/**
 * The rail swelling around each bus, like a throat around a mouthful. Each row draws its own slice, so
 * that its node stays on top. [item] is the row's index in [list].
 */
fun DrawScope.swell(tokens: Tokens, list: LazyListState, firstStop: Int, item: Int, line: Color) {
    if (tokens.all.isEmpty()) return
    val top = list.layoutInfo.visibleItemsInfo.find { it.index == item }?.offset ?: return
    clipRect {
        for (token in tokens.all) {
            val y = (centreY(token, list, firstStop) ?: continue) - top
            // It trails a little behind a bus on the move, and settles when the bus does.
            val drag = (token.at.velocity * 8).coerceIn(0f, 18f).dp.toPx()
            if (y + ThroatReach.toPx() < 0 || y - ThroatReach.toPx() - drag > size.height) continue
            drawPath(throat(Offset(RailCentreX.toPx(), y), token.alpha.value, drag), line)
        }
    }
}

/** The rail's own width at both ends, and a wall's thickness wider than the bus in the middle. */
private fun DrawScope.throat(centre: Offset, open: Float, drag: Float) = Path().apply {
    val half = RailLine.toPx() / 2
    val radius = half + (TokenRadius.toPx() + TokenWall.toPx() - half) * open
    val reach = radius * (ThroatReach / (TokenRadius + TokenWall))
    // The curve leaves the circle 50° from the vertical, along its tangent.
    val sin = 0.766f * radius
    val cos = 0.643f * radius
    val pull = radius * 0.5f
    val (x, y) = centre
    moveTo(x + half, y - reach - drag)
    cubicTo(x + half, y - reach * 0.7f - drag * 0.4f, x + sin - pull * 0.643f, y - cos - pull * 0.766f, x + sin, y - cos)
    arcTo(Rect(centre, radius), -40f, 80f, false)
    cubicTo(x + sin - pull * 0.643f, y + cos + pull * 0.766f, x + half, y + reach * 0.7f, x + half, y + reach)
    lineTo(x - half, y + reach)
    cubicTo(x - half, y + reach * 0.7f, x - sin + pull * 0.643f, y + cos + pull * 0.766f, x - sin, y + cos)
    arcTo(Rect(centre, radius), 140f, 80f, false)
    cubicTo(x - sin + pull * 0.643f, y - cos - pull * 0.766f, x - half, y - reach * 0.7f - drag * 0.4f, x - half, y - reach - drag)
    close()
}

/**
 * The buses, drawn over the list of stops. They hang off the list's own layout, so they scroll with it
 * and can travel between rows. Screen readers hear them from the rows instead.
 */
@Composable
fun BusLayer(
    tokens: Tokens,
    vehicle: RouteVehicle,
    list: LazyListState,
    /** The list index of the first stop. */
    firstStop: Int,
) {
    val fill = colorScheme.primary
    val ink = colorScheme.onPrimary
    Spacer(
        Modifier.fillMaxSize().clipToBounds().drawBehind {
            for (token in tokens.all) {
                val y = centreY(token, list, firstStop) ?: continue
                bus(Offset(RailCentreX.toPx(), y), token.alpha.value, vehicle, fill, ink)
            }
        },
    )
}

private fun DrawScope.bus(
    centre: Offset,
    alpha: Float,
    vehicle: RouteVehicle,
    fill: Color,
    ink: Color,
) {
    val radius = TokenRadius.toPx() * (0.7f + 0.3f * alpha)
    drawCircle(fill, radius, centre, alpha)
    // On the 24-unit grid of apps/web's BusGlyph.
    val unit = TokenRadius.toPx() * 1.2f / 24
    translate(centre.x - 12 * unit, centre.y - 12 * unit) {
        scale(unit, Offset.Zero) {
            fun box(x: Float, y: Float, w: Float, h: Float, r: Float) = drawRoundRect(
                ink, Offset(x, y), Size(w, h), CornerRadius(r), Stroke(2f), alpha,
            )
            fun wheel(x: Float, y: Float) =
                drawRoundRect(ink, Offset(x - 1.6f, y), Size(3.2f, 3.4f), CornerRadius(1.4f), alpha = alpha)
            if (vehicle == RouteVehicle.MINIBUS) {
                drawRoundRect(ink, Offset(7.8f, 3.6f), Size(8.4f, 3f), CornerRadius(1.5f), alpha = alpha)
                box(5f, 6.6f, 14f, 12.6f, 2f)
                box(8f, 9.9f, 8f, 4.4f, 1f)
                wheel(7.6f, 19.2f)
                wheel(16.4f, 19.2f)
            } else {
                box(5f, 2.2f, 14f, 17f, 2f)
                box(8f, 5.5f, 8f, 3.6f, 1f)
                box(8f, 12.3f, 8f, 3.6f, 1f)
                wheel(7.6f, 19.2f)
                wheel(16.4f, 19.2f)
            }
        }
    }
}
