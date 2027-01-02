// What the screens draw on the map: a stop's poles, and Home's places. A route draws its own line.
package hk.nextbus.app.ui

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme.colorScheme
import androidx.compose.material3.MaterialTheme.typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import hk.nextbus.app.Fix
import hk.nextbus.kernel.LatLng
import hk.nextbus.kernel.LocationMark
import hk.nextbus.kernel.MapPin
import hk.nextbus.kernel.OperatorId
import hk.nextbus.kernel.accuracyRadiusM
import hk.nextbus.kernel.metresPerPixel
import hk.nextbus.tokens.NextBusTokens.MapColor
import kotlin.math.abs

fun DrawScope.rider(camera: MapCamera, fix: Fix, mark: LocationMark) {
    val at = camera.at(fix.at)
    accuracyRadiusM(fix.accuracyM.toDouble())?.let {
        val radius = it / metresPerPixel(fix.at.lat, camera.zoom) * density
        drawCircle(MapColor.riderAccuracy, radius.toFloat(), at, alpha = 0.15f)
    }
    // The map's top is always north.
    if (mark is LocationMark.Dart) return arrow(at, 17.dp.toPx(), mark.bearing.toFloat(), MapColor.riderHalo)
    drawCircle(MapColor.riderHalo, 9.dp.toPx(), at)
    drawCircle(MapColor.rider, 6.5.dp.toPx(), at)
}

private val ARROW by lazy { PathParser().parsePathString("M12 2 20 21.500 12 17.500 4 21.500Z").toPath() }

/** The rider, as an arrow [height] long that turns about its middle, cut clear of what is under it by [rim]. */
fun DrawScope.arrow(centre: Offset, height: Float, bearing: Float, rim: Color, scale: Float = 1f) {
    if (scale <= 0f) return
    val unit = height * scale / 19.5f
    translate(centre.x - 12 * unit, centre.y - 12.5f * unit) {
        scale(unit, Offset.Zero) {
            rotate(bearing, Offset(12f, 12.5f)) {
                drawPath(ARROW, rim, style = Stroke(6f, join = StrokeJoin.Round))
                drawPath(ARROW, MapColor.rider, style = Stroke(1.5f, join = StrokeJoin.Round))
                drawPath(ARROW, MapColor.rider)
            }
        }
    }
}

/** A pole's livery, beside its heading in a list. */
@Composable
fun PoleMark(operator: OperatorId) =
    Spacer(Modifier.size(12.dp).background(livery(operator).fill, CircleShape))

private val PinHeight = 22.dp
private val PinRadius = 8.dp

/** How much bigger the pin of the pole being looked at is. */
private const val LIT = 0.28f

/** Moves [boxes] that overlap apart, each as little as will do: those side by side go up and down. */
fun spread(boxes: List<Rect>): List<Rect> {
    val out = boxes.toMutableList()
    repeat(60) {
        var still = true
        for (i in out.indices) for (j in i + 1..out.lastIndex) {
            val (a, b) = out[i] to out[j]
            val gap = b.center - a.center
            val deepX = (a.width + b.width) / 2 - abs(gap.x)
            val deepY = (a.height + b.height) / 2 - abs(gap.y)
            if (deepX <= 0.5f || deepY <= 0.5f) continue
            still = false
            val step = if (deepX < deepY) Offset(if (gap.x < 0) -deepX / 2 else deepX / 2, 0f)
            else Offset(0f, if (gap.y < 0) -deepY / 2 else deepY / 2)
            out[i] = a.translate(-step)
            out[j] = b.translate(step)
        }
        if (still) return out
    }
    return out
}

/** A stop's pins: each has the code on its pole, or is a plain dot where it has none. */
class Pins(val all: List<MapPin>, val codes: List<TextLayoutResult?>, private val density: Density) {
    /** Where each is drawn. Those too close together for this zoom stand apart. */
    fun on(camera: MapCamera): List<Rect> = with(density) {
        val clear = 3.dp.toPx()
        val boxes = all.mapIndexed { i, pin ->
            val high = (if (codes[i] == null) PinRadius * 2 else PinHeight).toPx()
            val wide = codes[i]?.let { it.size.width + 14.dp.toPx() } ?: high
            Rect(camera.at(pin.location) - Offset(wide / 2, high / 2), Size(wide, high)).inflate(clear / 2)
        }
        spread(boxes).map { it.deflate(clear / 2) }
    }

    /** The one under a tap, or near it. */
    fun under(tap: Offset, camera: MapCamera): MapPin? = with(density) {
        fun Rect.away() = Offset(tap.x - tap.x.coerceIn(left, right), tap.y - tap.y.coerceIn(top, bottom)).getDistance()
        on(camera).withIndex().minByOrNull { it.value.away() }?.takeIf { it.value.away() < 18.dp.toPx() }?.let { all[it.index] }
    }
}

@Composable
fun rememberPins(pins: List<MapPin>): Pins {
    val measurer = rememberTextMeasurer()
    val style = typography.labelMedium.copy(fontWeight = FontWeight.Bold)
    val density = LocalDensity.current
    return remember(pins, style, density) {
        Pins(pins, pins.map { pin -> pin.code?.let { measurer.measure(it, style, maxLines = 1) } }, density)
    }
}

/** A stop's poles, each on a line to its true spot where it stands away from it. The one with id [lit] is larger. */
@Composable
fun PolePins(pins: Pins, lit: String?) {
    val camera = LocalStage.current.camera
    val measurer = rememberTextMeasurer()
    val label = typography.bodySmall.copy(fontWeight = FontWeight.SemiBold)
    val names = remember(pins, label) {
        pins.all.map { pin -> pin.label?.takeIf { pin.code == null }?.let { measurer.measure(it, label) } }
    }
    val liveries = pins.all.map { pin -> pin.operator?.let { livery(it) } }
    val grown = pins.all.map { pin ->
        key(pin.ids) { animateFloatAsState(if (lit in pin.ids) 1f else 0f, spring(0.55f, Spring.StiffnessMediumLow)) }
    }
    val land = Color(mapStyle().land)
    val ink = colorScheme.onSurface
    Spacer(
        Modifier.onMap().fillMaxSize().clipToBounds().drawBehind {
            val boxes = pins.on(camera)
            boxes.forEachIndexed { i, box ->
                val spot = camera.at(pins.all[i].location)
                if (box.contains(spot)) return@forEachIndexed
                drawLine(ink, spot, box.center, 1.5.dp.toPx())
                drawCircle(ink, 2.5.dp.toPx(), spot)
            }
            for (i in boxes.indices.sortedBy { grown[it].value }) {
                val box = boxes[i]
                val up = grown[i].value
                scale(1 + LIT * up, box.center) {
                    val rim = 2.dp.toPx()
                    fun pill(by: Float, color: Color, alpha: Float = 1f) = box.inflate(by).let {
                        drawRoundRect(color, it.topLeft, it.size, CornerRadius(it.height / 2), alpha = alpha)
                    }
                    pill(rim * 2, ink, up.coerceIn(0f, 1f))
                    pill(rim, land)
                    pill(0f, liveries[i]?.fill ?: MapColor.pin)
                    pins.codes[i]?.let {
                        drawText(it, liveries[i]?.text ?: land, box.center - Offset(it.size.width / 2f, it.size.height / 2f))
                    }
                }
            }
            val taken = boxes.toMutableList()
            names.forEachIndexed { i, name ->
                if (name != null) word(name, boxes[i].center, boxes[i].height / 2 + 3.dp.toPx(), ink, land, taken)
            }
        },
    )
}

/** [text] beside [at], where nothing in [taken] is in the way: or else not at all. */
private fun DrawScope.word(
    text: TextLayoutResult, at: Offset, away: Float, ink: Color, land: Color, taken: MutableList<Rect>, alpha: Float = 1f,
) {
    val room = Size(text.size.width.toFloat(), text.size.height.toFloat())
    val spot = listOf(
        Offset(-room.width / 2, away),
        Offset(-room.width / 2, -away - room.height),
        Offset(away, -room.height / 2),
        Offset(-away - room.width, -room.height / 2),
    ).map { Rect(at + it, room) }.firstOrNull { spot ->
        spot.left >= 0 && spot.right <= size.width && taken.none(spot::overlaps)
    } ?: return
    taken += spot
    drawText(text, land, spot.topLeft, alpha, drawStyle = Stroke(4.dp.toPx(), join = StrokeJoin.Round))
    drawText(text, ink, spot.topLeft, alpha, drawStyle = Fill)
}

/** A place on Home's map. [quiet] is one the chosen hashtag leaves out. */
data class PlacePin(val id: String, val at: LatLng, val name: String, val saved: Boolean, val quiet: Boolean = false)

fun MapCamera.placeAt(pins: List<PlacePin>, tap: Offset, density: Density): PlacePin? =
    pins.minByOrNull { (at(it.at) - tap).getDistance() }
        ?.takeIf { (at(it.at) - tap).getDistance() < with(density) { 28.dp.toPx() } }

@Composable
fun PlacePins(pins: List<PlacePin>) {
    val camera = LocalStage.current.camera
    val measurer = rememberTextMeasurer(cacheSize = 32)
    val label = typography.bodySmall.copy(fontWeight = FontWeight.SemiBold)
    val names = remember(pins, label) { pins.map { measurer.measure(it.name, label, maxLines = 1) } }
    val land = Color(mapStyle().land)
    val (gold, onGold) = colorScheme.primary to colorScheme.onPrimary
    val (dot, ink) = colorScheme.secondary to colorScheme.onSurface
    Spacer(
        Modifier.onMap().fillMaxSize().clipToBounds().drawBehind {
            // The rider's own places last, over the rest, and first to be named.
            val order = pins.indices.sortedBy { (if (pins[it].saved) 2 else 0) - (if (pins[it].quiet) 1 else 0) }
            val taken = ArrayList<Rect>()
            for (i in order) {
                val pin = pins[i]
                val at = camera.at(pin.at)
                val radius = (if (pin.saved) 11.dp else 6.dp).toPx()
                taken += Rect(at, radius)
                val alpha = if (pin.quiet) 0.4f else 1f
                drawCircle(land, radius + 2.dp.toPx(), at, alpha)
                drawCircle(if (pin.saved) gold else dot, radius, at, alpha)
                if (pin.saved) star(at, 1f, onGold.copy(alpha = alpha), Color.Transparent)
            }
            for (i in order.asReversed()) {
                val pin = pins[i]
                val away = (if (pin.saved) 13.dp else 8.dp).toPx()
                if (!pin.quiet) word(names[i], camera.at(pin.at), away, ink, land, taken)
            }
        },
    )
}
