// A route's one drawing: a channel down the list, or a line along the road, or anything between the two.
package hk.nextbus.app.ui

import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.EaseInOutSine
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.MaterialTheme.colorScheme
import androidx.compose.material3.MaterialTheme.typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import hk.nextbus.app.R
import hk.nextbus.kernel.RouteVehicle
import hk.nextbus.kernel.StopMarkerKind
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlinx.coroutines.delay

/** Where the channel and its stops sit in a row of the list. */
val RailCentreX = 32.dp
val RailWidth = 64.dp
val NodeCentreY = 26.dp

/** Half the channel, and half of every stop: they touch its sides whatever their shape. */
private val ListRadius = 14.dp
private val ListRim = 2.5.dp

private class RouteInk(
    val channel: Color,
    val chevron: Color,
    /** The line on the map. */
    val line: Color,
    val chevronOnLine: Color,
    val node: Color,
    val text: Color,
    val bus: Color,
    val onBus: Color,
)

@Composable
private fun routeInk(style: MapStyle): RouteInk {
    val scheme = colorScheme
    return remember(scheme, style) {
        val dark = scheme.surface.luminance() < 0.5f
        RouteInk(
            channel = if (dark) scheme.secondaryContainer else lerp(scheme.secondaryContainer, scheme.secondary, 0.24f),
            chevron = lerp(scheme.secondaryContainer, scheme.onSecondaryContainer, if (dark) 0.62f else 0.58f),
            line = lerp(scheme.surface, scheme.secondary, if (dark) 0.62f else 0.76f),
            chevronOnLine = Color(style.land),
            node = scheme.surface,
            text = scheme.onSurface,
            bus = scheme.primary,
            onBus = scheme.onPrimary,
        )
    }
}

/** How far out a star or an arrow sits from its stop, in half stops: clear of the number. */
private const val CORNER = 1.04f

/** A name written on the map beside its stop, where one before it has not taken the room. */
class StopWord(val index: Int, val text: String, val above: Boolean)

/**
 * The route over the list and the map both. [mapped] is how far it has gone from one to the other, 0 to 1.
 * Screen readers hear the stops and the buses from the rows instead.
 */
@Composable
fun RouteLine(
    shape: RouteShape,
    kinds: List<StopMarkerKind>,
    /** How well the road is known: at 0 there is nothing to draw between the stops on the map. */
    known: () -> Float,
    /** The road is a guess, and is dashed to say so. */
    guessed: Boolean,
    /** The index of the stop that is picked out, and of the one nearest the rider, which has a small arrow. Each may be -1. */
    chosen: Int,
    nearest: Int,
    tokens: Tokens,
    vehicle: RouteVehicle,
    /** Which stops are favourites on this route. */
    saved: List<Boolean>,
    list: LazyListState,
    /** The list index of the first stop. */
    firstStop: Int,
    /** Where the list starts, down the screen, and the sheet that holds it. */
    listTop: () -> Float,
    sheet: SheetState,
    camera: MapCamera,
    mapped: () -> Float,
    /** How far a card has taken the list's place. */
    carded: () -> Float,
    words: List<StopWord>,
    modifier: Modifier = Modifier,
) {
    val style = mapStyle()
    val ink = routeInk(style)
    val painter = painterResource(if (vehicle == RouteVehicle.MINIBUS) R.drawable.ic_minibus else R.drawable.ic_bus)
    val stars = saved.map { starScale(it) }
    val measurer = rememberTextMeasurer(cacheSize = 0)
    // The shapes do not grow with the rider's font size, so neither do their numbers.
    val fontScale = LocalDensity.current.fontScale
    val figure = typography.bodySmall.copy(fontSize = 12.sp / fontScale, lineHeight = 12.sp / fontScale, fontWeight = FontWeight.Bold)
    val numbers = remember(kinds.size, figure) { kinds.indices.map { measurer.measure("${it + 1}", figure) } }
    val label = typography.bodySmall.copy(fontWeight = FontWeight.SemiBold)
    val names = remember(words, label) { words.map { it to measurer.measure(it.text, label, maxLines = 1) } }
    val ahead = rememberAhead { mapped() >= 1f && !sheet.moving }
    // Where the list has a panel of its own, the rail is in there and the line keeps off it.
    val panel = with(LocalDensity.current) { LocalRoom.current.panel?.toPx() }
    Spacer(
        modifier.clipToBounds().drawBehind {
            val m = ease(mapped())
            val rows = rows(list, firstStop, kinds.size, listTop())
            val laid = Laid(this, shape, rows, camera, mapped())
            val edge = size.width - (panel ?: 0f)
            /** By the number of the nearest stop: on its right, unless the star is there. */
            fun rider(stop: Offset, out: Float, scale: Float) {
                val side = if (saved.getOrElse(nearest) { false }) -out else out
                arrow(stop + Offset(side * 1.08f, -out * 1.02f), 12.dp.toPx(), 45f, ink.node, scale)
            }
            fun route() {
                line(laid, m, known(), guessed, ink, style)
                chevrons(laid, m, known(), tokens, ink)
                buses(laid, m, known(), tokens, ink, style, painter, kinds, numbers, chosen)
                val out = lerp(ListRadius.toPx(), laid.mapRadius, m) * CORNER
                stars.forEachIndexed { i, star ->
                    if (star.value > 0f) star(laid.stop(i) + Offset(out, -out), star.value, ink.bus, lerp(ink.node, Color(style.land), m))
                }
                // The map has the rider's own mark.
                if (m < 1f && nearest >= 0) rider(laid.stop(nearest), out, 1 - m)
                if (m > 0.5f) names(laid, names, (m - 0.5f) * 2, ink, style)
            }
            fun layer(alpha: Float, top: Float, draw: () -> Unit) {
                if (alpha <= 0f) return
                val canvas = drawContext.canvas
                if (alpha < 1f) canvas.saveLayer(Rect(0f, top, size.width, size.height), Paint().apply { this.alpha = alpha })
                clipRect(top = top) { draw() }
                if (alpha < 1f) canvas.restore()
            }
            // On the map it is behind the sheet, and on its way there it lets go of the list.
            if (mapped() > 0f) clipRect(right = edge, bottom = if (panel == null) sheet.y else size.height) { route() }
            layer(1 - ramp(0.5f, 0.92f, mapped()), lerp(listTop(), sheet.y, (mapped() / 0.05f).coerceIn(0f, 1f))) { route() }
            layer(ramp(0.55f, 1f, mapped()) * (1 - carded()), listTop()) {
                val beside = Laid(this, shape, rows, camera, 0f, left = if (panel == null) 0f else edge)
                rail(beside, tokens, ink, painter, kinds, numbers, chosen)
                stars.forEachIndexed { i, star ->
                    val out = RailRadius.toPx() * CORNER
                    if (star.value > 0f) star(beside.at(i.toFloat()) + Offset(out, -out), star.value, ink.bus, ink.node)
                }
                if (nearest >= 0) rider(beside.at(nearest.toFloat()), RailRadius.toPx() * CORNER, 1f)
            }
        },
    )
    Spacer(
        modifier.clipToBounds().drawBehind {
            val t = ahead.value
            if (t > 0f && t < 1f) clipRect(right = size.width - (panel ?: 0f), bottom = sheet.y) { ahead(Laid(this, shape, FloatArray(0), camera, 1f), t, known(), tokens, ink) }
        },
    )
}

/** Runs from 0 to 1 and rests, over and over, while [seen]. It stays at 0 with animations turned off. */
@Composable
private fun rememberAhead(seen: () -> Boolean): Animatable<Float, AnimationVector1D> {
    val run = remember { Animatable(0f) }
    val resolver = LocalContext.current.contentResolver
    val playing by remember {
        val still = Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
        derivedStateOf { !still && seen() }
    }
    LaunchedEffect(playing) {
        run.snapTo(0f)
        while (playing) {
            delay(1400)
            run.animateTo(1f, tween(1800, easing = EaseInOutSine))
            run.snapTo(0f)
        }
    }
    return run
}

/**
 * A chevron that leaves each bus for its next stop. The bus itself keeps still between readings: we know which
 * way it is going, and not how far it has got.
 */
private fun DrawScope.ahead(laid: Laid, t: Float, known: Float, tokens: Tokens, ink: RouteInk) {
    val stroke = Stroke(2.4f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    for (token in tokens.all) {
        val u = token.at.value
        val next = ceil(u)
        if (token.at.isRunning || next - u < 0.4f) continue
        val length = laid.length(floor(u).toInt())
        val from = u + 17.dp.toPx() / length
        val to = next - (laid.mapRadius + 8.dp.toPx()) / length
        if (to - from < 12.dp.toPx() / length) continue
        val at = lerp(from, to, t)
        val alpha = ramp(0f, 0.2f, t) * (1 - ramp(0.8f, 1f, t)) * known * token.alpha.value
        chevron(laid, at, 0.85f * density, ink.chevronOnLine, alpha, stroke)
    }
}

private fun DrawScope.chevron(laid: Laid, u: Float, scale: Float, color: Color, alpha: Float, stroke: Stroke) {
    val at = laid.at(u)
    val way = laid.at(u + 0.02f) - laid.at(u - 0.02f)
    translate(at.x, at.y) {
        rotate(atan2(way.y, way.x) * 180 / PI.toFloat(), Offset.Zero) {
            scale(scale, Offset.Zero) { drawPath(CHEVRONS, color, alpha, stroke) }
        }
    }
}

private fun ease(x: Float) = if (x < 0.5f) 4 * x * x * x else 1 - (2 - 2 * x).let { it * it * it } / 2

/** 0 up to [a], 1 from [b], and smooth between. [a] may be the larger. */
fun ramp(a: Float, b: Float, x: Float) = ((x - a) / (b - a)).coerceIn(0f, 1f).let { it * it * (3 - 2 * it) }

/** How far down the screen each stop is, those off it included. */
private fun DrawScope.rows(list: LazyListState, firstStop: Int, count: Int, top: Float): FloatArray {
    val seen = list.layoutInfo.visibleItemsInfo.filter { it.index - firstStop in 0 until count }
    // The list's own offsets start below what is over it.
    val node = NodeCentreY.toPx() + list.layoutInfo.beforeContentPadding + top
    val usual = 60.dp.toPx()
    if (seen.isEmpty()) return FloatArray(count) { node + it * usual }
    val first = seen.first()
    val last = seen.last()
    return FloatArray(count) { i ->
        val item = i + firstStop
        when {
            item < first.index -> first.offset + node - (first.index - item) * usual
            item > last.index -> last.offset + last.size + node + (item - last.index - 1) * usual
            else -> seen[item - first.index].offset + node
        }
    }
}

/** Where every point of the route is on the screen, on its way from the list to the map. */
private class Laid(
    scope: DrawScope,
    val shape: RouteShape,
    private val rows: FloatArray,
    private val camera: MapCamera,
    private val mapped: Float,
    /** Where the list's own left edge is. */
    left: Float = 0f,
) {
    private val gap = with(scope) { KerbGap.toPx() }
    private val x = with(scope) { RailCentreX.toPx() } + left
    private val height = scope.size.height
    val last = shape.last

    fun at(u: Float): Offset {
        val on = u.coerceIn(0f, last.toFloat())
        val (wx, wy) = shape.point(on)
        return at(on, wx, wy)
    }

    /** How far this part of the route has gone to the map. The first stop sets off before the last, so the line unrolls. */
    private fun along(u: Float) = ease((mapped * 1.45f - u / last * 0.45f).coerceIn(0f, 1f))

    private fun at(u: Float, wx: Double, wy: Double): Offset {
        if (mapped >= 1f) return camera.at(wx, wy)
        val i = floor(u).toInt().coerceAtMost(last - 1)
        val row = Offset(x, lerp(rows[i], rows[i + 1], u - i))
        val e = along(u)
        return if (e == 0f) row else lerp(row, camera.at(wx, wy), e)
    }

    fun path(from: Float, to: Float): Path = Path().apply {
        val start = at(from)
        moveTo(start.x, start.y)
        if (mapped == 0f) {
            // Down the list it is one straight line, and mostly off the screen.
            val end = at(to)
            lineTo(end.x, end.y.coerceIn(start.y, maxOf(start.y, height * 2)))
            return@apply
        }
        var before = start
        for (i in floor(from).toInt()..ceil(to).toInt().coerceAtMost(last) - 1) {
            val leg = shape.legs[i]
            for (k in leg.at.indices) {
                val u = i + leg.at[k]
                if (u <= from || u >= to) continue
                val next = at(u, leg.xs[k], leg.ys[k])
                // The survey is far finer than a whole route on one screen.
                if ((next - before).getDistance() < 1.5f) continue
                lineTo(next.x, next.y)
                before = next
            }
        }
        val end = at(to)
        lineTo(end.x, end.y)
    }

    /** From stop [i] to the next, in pixels, near enough. */
    fun length(i: Int): Float {
        val leg = i.coerceIn(0, last - 1)
        if (mapped == 0f) return rows[leg + 1] - rows[leg]
        var gone = 0f
        var before = at(leg.toFloat())
        for (k in 1..4) {
            val next = at(leg + k / 4f)
            gone += (next - before).getDistance()
            before = next
        }
        return gone.coerceAtLeast(1f)
    }

    /** Half a stop's width on the map. */
    val mapRadius = with(scope) { camera.stopRadius(shape, this) }

    /** Stop [i]: in the channel, or beside the line on its own side of the road. */
    fun stop(i: Int): Offset {
        val u = i.toFloat()
        return at(u) + shape.kerbs[i] * (along(u) * (mapRadius + gap))
    }
}

/** A number's room when the stops are far enough apart on the map, or else a dot. */
private fun MapCamera.stopRadius(shape: RouteShape, density: Density): Float = with(density) {
    val apart = (shape.spacing * span()).toFloat()
    lerp(4.5.dp.toPx(), 10.dp.toPx(), ramp(12.dp.toPx(), 34.dp.toPx(), apart))
}

private val KerbGap = 1.5.dp

/** Where stop [i] is drawn with the map open. */
fun MapCamera.stopAt(shape: RouteShape, i: Int, density: Density): Offset {
    val (x, y) = shape.point(i.toFloat())
    return at(x, y) + shape.kerbs[i] * (stopRadius(shape, density) + with(density) { KerbGap.toPx() })
}

/** How nearly a bus is at stop [i]: 1 when it is. */
private fun Token.standing(i: Int): Float {
    val head = at.value
    return 1 - ramp(0.02f, 0.34f, maxOf(abs(head - i), abs(minOf(tail.value, head) - i)))
}

private fun DrawScope.round(width: Float, cap: StrokeCap = StrokeCap.Round, dash: PathEffect? = null) =
    Stroke(width, cap = cap, join = StrokeJoin.Round, pathEffect = dash)

private fun DrawScope.width(m: Float) = lerp(2 * ListRadius.toPx(), 7.dp.toPx(), m)

private fun DrawScope.line(laid: Laid, m: Float, known: Float, guessed: Boolean, ink: RouteInk, style: MapStyle) {
    val path = laid.path(0f, laid.last.toFloat())
    val shown = lerp(1f, known, m)
    val width = width(m)
    val gap = if (guessed) 10.dp.toPx() * m else 0f
    val dash = if (gap > 1f) PathEffect.dashPathEffect(floatArrayOf(9.dp.toPx(), gap)) else null
    // A little of the land on each side keeps the line clear of the roads.
    if (m > 0f) drawPath(path, Color(style.land), m * shown, round(width + 4.dp.toPx()))
    drawPath(path, lerp(ink.channel, ink.line, m), shown, round(width, StrokeCap.Butt, dash))
}

/** Which way the buses run, halfway between two stops, and more often where the map has room. */
private fun DrawScope.chevrons(laid: Laid, m: Float, known: Float, tokens: Tokens, ink: RouteInk) {
    val color = lerp(ink.chevron, ink.chevronOnLine, m)
    val size = lerp(1.1f, 0.62f, m) * density
    val stroke = Stroke(2.2f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    for (i in 0 until laid.last) {
        val length = laid.length(i)
        if (length < 34.dp.toPx()) continue
        // An odd number, so that the one in the middle is always there.
        val count = if (m < 0.7f) 1 else (length / 80.dp.toPx()).toInt().coerceIn(1, 60).let { if (it % 2 == 0) it - 1 else it }
        for (k in 0 until count) {
            val u = i + (k + 0.5f) / count
            val at = laid.at(u)
            if (at.x < -20 || at.y < -20 || at.x > this.size.width + 20 || at.y > this.size.height + 20) continue
            val clear = tokens.all.minOfOrNull { abs((it.at.value + it.tail.value) / 2 - u) } ?: 9f
            // On the map a bus has its stretch of the line to itself.
            val alpha = ramp(lerp(0.2f, 0.46f, m), lerp(0.42f, 0.5f, m), clear) * lerp(1f, known, m) * if (k == count / 2) 1f else ramp(0.7f, 1f, m)
            if (alpha < 0.02f) continue
            chevron(laid, u, size, color, alpha, stroke)
        }
    }
}

private val CHEVRONS = Path().apply {
    for (x in listOf(-4.5f, 1.5f)) {
        moveTo(x, -3.5f)
        lineTo(x + 3.5f, 0f)
        lineTo(x, 3.5f)
    }
}

/**
 * The stops, and the buses in among them. In the list a bus is a short bead inside the channel, and takes
 * a stop's own shape when it is there. On the map it fills the whole stretch between two stops, because
 * that is all we know of where it is.
 */
private fun DrawScope.buses(
    laid: Laid,
    m: Float,
    known: Float,
    tokens: Tokens,
    ink: RouteInk,
    style: MapStyle,
    vehicle: Painter,
    kinds: List<StopMarkerKind>,
    numbers: List<TextLayoutResult>,
    chosen: Int,
) {
    val land = Color(style.land)
    val outer = lerp(ListRadius.toPx(), laid.mapRadius, m)
    val inner = outer - lerp(ListRim.toPx(), 2.dp.toPx(), m)
    val bead = ListRadius.toPx() - ListRim.toPx()

    class Bus(val middle: Offset, val stop: Int, val there: Float, val alpha: Float, val from: Float, val to: Float)

    val buses = tokens.all.map { token ->
        val head = token.at.value
        val tail = minOf(token.tail.value, head)
        val middle = (head + tail) / 2
        val near = middle.roundToInt().coerceIn(0, laid.last)
        val there = token.standing(near)
        val spare = 3.dp.toPx() * (1 - there) / laid.length(floor(middle).toInt())
        // Halfway between two stops this is all of the stretch. It draws in to each stop on the way through.
        val half = abs(middle - near)
        Bus(
            // It pulls in to the kerb, over the stop, and back out to the road.
            middle = lerp(laid.at(middle), laid.stop(near), there),
            stop = near,
            there = there,
            alpha = token.alpha.value,
            from = lerp(tail - spare, middle - half, m).coerceIn(0f, laid.last.toFloat()),
            to = lerp(head + spare, middle + half, m).coerceIn(0f, laid.last.toFloat()),
        )
    }
    fun body(bus: Bus) {
        val width = lerp(2 * bead, width(m), m)
        if (bus.to - bus.from < 0.001f) drawCircle(ink.bus, width / 2, laid.at(bus.from), bus.alpha)
        else drawPath(laid.path(bus.from, bus.to), ink.bus, bus.alpha * lerp(1f, known, m), round(width, if (m > 0.7f) StrokeCap.Butt else StrokeCap.Round))
    }
    if (m > 0f) buses.forEach(::body)

    val rim = lerp(ink.channel, ink.line, m)
    val written = lerp(1f, ramp(8.4f.dp.toPx(), 9.dp.toPx(), outer), m)
    val shrunk = lerp(1f, 0.82f, m)
    for (i in kinds.indices.reversed()) {
        val at = laid.stop(i)
        if (at.x < -60 || at.y < -60 || at.x > size.width + 60 || at.y > size.height + 60) continue
        val picked = i == chosen
        val grown = if (picked) lerp(1f, 1.2f, m) else 1f
        if (m > 0f) drawPath(stopShape(kinds[i], at, outer * grown + 1.5.dp.toPx()), land, m)
        drawPath(stopShape(kinds[i], at, outer * grown), rim)
        drawPath(stopShape(kinds[i], at, inner * grown), if (picked) ink.text else ink.node)
        if (written > 0.02f) {
            val number = numbers[i]
            scale(shrunk * grown, at) {
                drawText(
                    number, if (picked) ink.node else ink.text,
                    at - Offset(number.size.width / 2f, number.size.height / 2f), written,
                )
            }
        }
    }

    for (bus in buses) {
        val at = bus.middle
        if (at.x < -60 || at.y < -60 || at.x > size.width + 60 || at.y > size.height + 60) continue
        if (m == 0f) body(bus)
        if (m < 1f && bus.there > 0f) {
            val shape = stopShape(kinds[bus.stop], laid.stop(bus.stop), inner * lerp(0.8f, 1f, bus.there))
            drawPath(shape, ink.bus, bus.alpha * bus.there * (1 - m))
        }
        if (m > 0f) {
            drawCircle(land, lerp(bead, 12.5.dp.toPx(), m), at, bus.alpha * m)
            drawCircle(ink.bus, lerp(bead, 11.dp.toPx(), m), at, bus.alpha)
        }
        val side = lerp(19.dp.toPx(), 16.dp.toPx(), m)
        translate(at.x - side / 2, at.y - side / 2) {
            with(vehicle) { draw(Size(side, side), bus.alpha, ColorFilter.tint(ink.onBus)) }
        }
    }
}

/** Half of a stop beside the list. */
private val RailRadius = 11.dp

/** The route beside its list while it is also on the map: the same line, stops and buses, and slim. */
private fun DrawScope.rail(
    laid: Laid,
    tokens: Tokens,
    ink: RouteInk,
    vehicle: Painter,
    kinds: List<StopMarkerKind>,
    numbers: List<TextLayoutResult>,
    chosen: Int,
) {
    val width = round(4.dp.toPx())
    val end = laid.last.toFloat()
    drawPath(laid.path(0f, end), ink.line, style = width)
    for (token in tokens.all) {
        val middle = (token.at.value + token.tail.value) / 2
        val half = abs(middle - middle.roundToInt())
        if (half > 0.01f) {
            drawPath(laid.path((middle - half).coerceAtLeast(0f), (middle + half).coerceAtMost(end)), ink.bus, token.alpha.value, width)
        }
    }
    val radius = RailRadius.toPx()
    for (i in kinds.indices) {
        val at = laid.at(i.toFloat())
        if (at.y < -60 || at.y > size.height + 60) continue
        drawPath(stopShape(kinds[i], at, radius), ink.line)
        drawPath(stopShape(kinds[i], at, radius - 2.dp.toPx()), if (i == chosen) ink.text else ink.node)
        val number = numbers[i]
        scale(0.9f, at) {
            drawText(number, if (i == chosen) ink.node else ink.text, at - Offset(number.size.width / 2f, number.size.height / 2f))
        }
    }
    for (token in tokens.all) {
        val at = laid.at((token.at.value + token.tail.value) / 2)
        if (at.y < -60 || at.y > size.height + 60) continue
        drawCircle(ink.node, 12.5.dp.toPx(), at, token.alpha.value)
        drawCircle(ink.bus, 11.dp.toPx(), at, token.alpha.value)
        val side = 16.dp.toPx()
        translate(at.x - side / 2, at.y - side / 2) {
            with(vehicle) { draw(Size(side, side), token.alpha.value, ColorFilter.tint(ink.onBus)) }
        }
    }
}

/** [radius] is half the width, whatever the shape. */
fun stopShape(kind: StopMarkerKind, centre: Offset, radius: Float) = Path().apply {
    when (kind) {
        StopMarkerKind.TERMINUS -> addRoundRect(RoundRect(Rect(centre, radius), CornerRadius(radius * 0.62f)))
        StopMarkerKind.STOP -> addOval(Rect(centre, radius))
        StopMarkerKind.INTERCHANGE -> {
            val far = radius * 2 / sqrt(3f)
            val soft = 0.26f
            fun corner(k: Int): Offset {
                val angle = (k * 60 - 90) * PI.toFloat() / 180
                return centre + Offset(cos(angle), sin(angle)) * far
            }
            for (k in 0..5) {
                val point = corner(k)
                val arrive = point + (corner(k - 1) - point) * soft
                val leave = point + (corner(k + 1) - point) * soft
                if (k == 0) moveTo(arrive.x, arrive.y) else lineTo(arrive.x, arrive.y)
                quadraticTo(point.x, point.y, leave.x, leave.y)
            }
            close()
        }
    }
}

private fun DrawScope.names(laid: Laid, words: List<Pair<StopWord, TextLayoutResult>>, alpha: Float, ink: RouteInk, style: MapStyle) {
    val away = laid.mapRadius * 1.2f + 5.dp.toPx()
    val edge = 8.dp.toPx()
    val taken = ArrayList<Rect>()
    for ((word, text) in words) {
        val at = laid.stop(word.index)
        if (at.x < 0 || at.y < 0 || at.x > size.width || at.y > size.height) continue
        val corner = Offset(
            (at.x - text.size.width / 2f).coerceIn(edge, maxOf(edge, size.width - edge - text.size.width)),
            if (word.above) at.y - away - text.size.height else at.y + away,
        )
        val room = Rect(corner, Size(text.size.width.toFloat(), text.size.height.toFloat()))
        if (taken.any(room::overlaps)) continue
        taken += room
        drawText(text, Color(style.land), corner, alpha, drawStyle = Stroke(4.dp.toPx(), join = StrokeJoin.Round))
        // Said outright, or the outline above is kept for this one too.
        drawText(text, ink.text, corner, alpha, drawStyle = Fill)
    }
}
