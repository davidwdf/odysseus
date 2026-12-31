// A route's one drawing: a channel down the list, or a line along the road, or anything between the two.
package hk.nextbus.app.ui

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.MaterialTheme.colorScheme
import androidx.compose.material3.MaterialTheme.typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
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
    /** The index of the rider's stop, or -1. */
    here: Int,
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
    Spacer(
        modifier.clipToBounds().drawBehind {
            val m = ease(mapped())
            val laid = Laid(this, shape, rows(list, firstStop, kinds.size, listTop()), camera, mapped())
            fun route() {
                line(laid, m, known(), guessed, ink, style)
                chevrons(laid, m, known(), tokens, ink)
                buses(laid, m, known(), tokens, ink, style, painter, kinds, numbers, here)
                val out = lerp(ListRadius.toPx(), laid.mapRadius(this), m) * 0.78f
                stars.forEachIndexed { i, star ->
                    if (star.value > 0f) star(laid.at(i.toFloat()) + Offset(out, -out), star.value, ink.bus, lerp(ink.node, Color(style.land), m))
                }
                if (m > 0.5f) names(laid, names, (m - 0.5f) * 2, ink, style)
            }
            // On the map it is behind the sheet, and on its way there it lets go of the list.
            if (mapped() > 0f) clipRect(bottom = sheet.y) { route() }
            val held = 1 - ramp(0.5f, 0.92f, mapped())
            if (held > 0f) {
                val top = lerp(listTop(), sheet.y, (mapped() / 0.05f).coerceIn(0f, 1f))
                val canvas = drawContext.canvas
                if (held < 1f) canvas.saveLayer(Rect(0f, top, size.width, size.height), Paint().apply { alpha = held })
                clipRect(top = top) { route() }
                if (held < 1f) canvas.restore()
            }
        },
    )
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
) {
    private val x = with(scope) { RailCentreX.toPx() }
    private val height = scope.size.height
    val last = shape.last

    fun at(u: Float): Offset {
        val on = u.coerceIn(0f, last.toFloat())
        val (wx, wy) = shape.point(on)
        return at(on, wx, wy)
    }

    private fun at(u: Float, wx: Double, wy: Double): Offset {
        if (mapped >= 1f) return camera.at(wx, wy)
        val i = floor(u).toInt().coerceAtMost(last - 1)
        val row = Offset(x, lerp(rows[i], rows[i + 1], u - i))
        // The first stop sets off before the last, so the line unrolls.
        val e = ease((mapped * 1.45f - u / last * 0.45f).coerceIn(0f, 1f))
        return if (e == 0f) row else androidx.compose.ui.geometry.lerp(row, camera.at(wx, wy), e)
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

    /** Half a stop's width on the map: a number's room when they are far enough apart, or else a dot. */
    fun mapRadius(scope: DrawScope): Float = with(scope) {
        val apart = (shape.spacing * camera.span()).toFloat()
        lerp(4.5.dp.toPx(), 10.dp.toPx(), ramp(12.dp.toPx(), 34.dp.toPx(), apart))
    }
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
            val alpha = ramp(0.2f, 0.42f, clear) * lerp(1f, known, m) * if (k == count / 2) 1f else ramp(0.7f, 1f, m)
            if (alpha < 0.02f) continue
            val way = laid.at(u + 0.02f) - laid.at(u - 0.02f)
            translate(at.x, at.y) {
                rotate(atan2(way.y, way.x) * 180 / PI.toFloat(), Offset.Zero) {
                    scale(size, Offset.Zero) { drawPath(CHEVRONS, color, alpha, stroke) }
                }
            }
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
    here: Int,
) {
    val land = Color(style.land)
    val outer = lerp(ListRadius.toPx(), laid.mapRadius(this), m)
    val inner = outer - lerp(ListRim.toPx(), 2.dp.toPx(), m)
    val bead = ListRadius.toPx() - ListRim.toPx()

    class Bus(val middle: Offset, val stop: Int, val there: Float, val alpha: Float, val from: Float, val to: Float)

    val buses = tokens.all.map { token ->
        val head = token.at.value
        val tail = minOf(token.tail.value, head)
        val middle = (head + tail) / 2
        val near = middle.roundToInt().coerceIn(0, laid.last)
        val there = 1 - ramp(0.02f, 0.34f, maxOf(abs(head - near), abs(tail - near)))
        val spare = 3.dp.toPx() * (1 - there) / laid.length(floor(middle).toInt())
        val moving = abs(middle - near) > 0.08f
        val leg = floor(middle).coerceIn(0f, laid.last - 1f)
        Bus(
            middle = laid.at(lerp(middle, if (moving) leg + 0.5f else near.toFloat(), m)),
            stop = near,
            there = there,
            alpha = token.alpha.value,
            from = lerp(tail - spare, if (moving) leg else near.toFloat(), m).coerceIn(0f, laid.last.toFloat()),
            to = lerp(head + spare, if (moving) leg + 1 else near.toFloat(), m).coerceIn(0f, laid.last.toFloat()),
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
        val at = laid.at(i.toFloat())
        if (at.x < -60 || at.y < -60 || at.x > size.width + 60 || at.y > size.height + 60) continue
        val chosen = i == here
        val grown = if (chosen) lerp(1f, 1.2f, m) else 1f
        if (m > 0f) drawPath(stopShape(kinds[i], at, outer * grown + 1.5.dp.toPx()), land, m)
        drawPath(stopShape(kinds[i], at, outer * grown), rim)
        drawPath(stopShape(kinds[i], at, inner * grown), if (chosen) ink.text else ink.node)
        if (written > 0.02f) {
            val number = numbers[i]
            scale(shrunk * grown, at) {
                drawText(
                    number, if (chosen) ink.node else ink.text,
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
            val shape = stopShape(kinds[bus.stop], laid.at(bus.stop.toFloat()), inner * lerp(0.8f, 1f, bus.there))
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

/** [radius] is half the width, whatever the shape. */
private fun stopShape(kind: StopMarkerKind, centre: Offset, radius: Float) = Path().apply {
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
    val away = laid.mapRadius(this) * 1.2f + 5.dp.toPx()
    val edge = 8.dp.toPx()
    val taken = ArrayList<Rect>()
    for ((word, text) in words) {
        val at = laid.at(word.index.toFloat())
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

/** What is left in the list once its line is on the map: the stops' numbers on a thread. */
@Composable
fun Modifier.thread(index: Int, count: Int, here: Boolean, mapped: () -> Float): Modifier {
    val measurer = rememberTextMeasurer(cacheSize = 1)
    val style = typography.bodySmall.copy(fontSize = 11.sp / LocalDensity.current.fontScale, fontWeight = FontWeight.Bold)
    val number = remember(index, style) { measurer.measure("${index + 1}", style) }
    val (line, ink) = colorScheme.outlineVariant to colorScheme.onSurfaceVariant
    val (full, paper) = colorScheme.onSurface to colorScheme.background
    return drawBehind {
        val alpha = ramp(0.55f, 1f, mapped())
        if (alpha == 0f) return@drawBehind
        val at = Offset(RailCentreX.toPx(), NodeCentreY.toPx())
        val radius = 11.dp.toPx()
        val width = 1.5.dp.toPx()
        if (index > 0) drawLine(line, Offset(at.x, 0f), at - Offset(0f, radius), width, alpha = alpha)
        if (index < count - 1) drawLine(line, at + Offset(0f, radius), Offset(at.x, size.height), width, alpha = alpha)
        if (here) drawCircle(full, radius, at, alpha) else drawCircle(line, radius, at, alpha, Stroke(width))
        drawText(number, if (here) paper else ink, at - Offset(number.size.width / 2f, number.size.height / 2f), alpha)
    }
}
