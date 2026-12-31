// What the screens draw on the map: a stop's poles, and Home's places. A route draws its own line.
package hk.nextbus.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme.colorScheme
import androidx.compose.material3.MaterialTheme.typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import hk.nextbus.app.Fix
import hk.nextbus.kernel.LatLng
import hk.nextbus.kernel.MapPin
import hk.nextbus.kernel.OperatorId
import hk.nextbus.kernel.accuracyRadiusM
import hk.nextbus.kernel.metresPerPixel
import hk.nextbus.tokens.NextBusTokens.MapColor
import kotlin.math.cos
import kotlin.math.sin

fun DrawScope.rider(camera: MapCamera, fix: Fix) {
    val at = camera.at(fix.at)
    accuracyRadiusM(fix.accuracyM.toDouble())?.let {
        val radius = it / metresPerPixel(fix.at.lat, camera.zoom) * density
        drawCircle(MapColor.riderAccuracy, radius.toFloat(), at, alpha = 0.15f)
    }
    drawCircle(MapColor.riderHalo, 9.dp.toPx(), at)
    drawCircle(MapColor.rider, 6.5.dp.toPx(), at)
}

/** The most dots that can be told apart: a domino's nine. */
private const val DOTS = 9

/** Where the dots of each count go on a grid of nine, read left to right and down. */
private val FACES = listOf(
    listOf(4), listOf(2, 6), listOf(2, 4, 6), listOf(0, 2, 6, 8), listOf(0, 2, 4, 6, 8), listOf(0, 2, 3, 5, 6, 8),
    listOf(0, 2, 3, 4, 5, 6, 8), listOf(0, 1, 2, 3, 5, 6, 7, 8), (0..8).toList(),
)

/**
 * A pole in its company's colour. Where a company has several here, each has its own count of dots, as on a
 * die: numbers already mean a stop's place along a route.
 */
private fun DrawScope.pole(at: Offset, radius: Float, fill: Color, ink: Color, mark: Int?) {
    drawCircle(fill, radius, at)
    if (mark == null || mark > DOTS) return
    val gap = radius * 0.46f
    FACES[mark - 1].forEach { drawCircle(ink, radius * 0.17f, at + Offset((it % 3 - 1) * gap, (it / 3 - 1) * gap)) }
}

/** The same mark, beside the pole's heading in a list. */
@Composable
fun PoleMark(operator: OperatorId, mark: Int?, modifier: Modifier = Modifier) {
    val livery = livery(operator)
    Canvas(modifier.size(22.dp)) { pole(center, size.minDimension / 2, livery.fill, livery.text, mark) }
}

private val PoleRadius = 11.dp

/** Moves [spots] that are closer than [apart] away from each other, as little as will do. */
fun spread(spots: List<Offset>, apart: Float): List<Offset> {
    val out = spots.toMutableList()
    repeat(40) {
        var still = true
        for (i in out.indices) for (j in i + 1..out.lastIndex) {
            val gap = out[j] - out[i]
            val distance = gap.getDistance()
            if (distance >= apart - 0.5f) continue
            still = false
            // Two on one spot part in a direction of their own.
            val way = if (distance > 0.01f) gap / distance else (i * 2.4f + j).let { Offset(cos(it), sin(it)) }
            val step = way * ((apart - distance) / 2)
            out[i] -= step
            out[j] += step
        }
        if (still) return out
    }
    return out
}

private fun MapCamera.poles(pins: List<MapPin>, density: Density) =
    spread(pins.map { at(it.location) }, with(density) { (PoleRadius * 2 + 3.dp).toPx() })

/** The pole under a tap, if there is one near it. */
fun MapCamera.poleAt(pins: List<MapPin>, tap: Offset, density: Density): MapPin? =
    poles(pins, density).withIndex().minByOrNull { (it.value - tap).getDistance() }
        ?.takeIf { (it.value - tap).getDistance() < with(density) { 26.dp.toPx() } }
        ?.let { pins[it.index] }

/** A stop's poles. Those too close together for this zoom stand apart, each on a line to its true spot. */
@Composable
fun PolePins(pins: List<MapPin>, focus: String?) {
    val camera = LocalStage.current.camera
    val measurer = rememberTextMeasurer()
    val label = typography.bodySmall.copy(fontWeight = FontWeight.SemiBold)
    val names = remember(pins, label) { pins.map { pin -> pin.label?.let { measurer.measure(it, label) } } }
    val liveries = pins.map { pin -> pin.operator?.let { livery(it) } }
    val land = Color(mapStyle().land)
    val ink = colorScheme.onSurface
    Spacer(
        Modifier.fillMaxSize().clipToBounds().drawBehind {
            val spots = camera.poles(pins, this)
            pins.forEachIndexed { i, pin ->
                val true_ = camera.at(pin.location)
                if ((spots[i] - true_).getDistance() < 2.dp.toPx()) return@forEachIndexed
                drawLine(ink, true_, spots[i], 1.5.dp.toPx())
                drawCircle(ink, 2.5.dp.toPx(), true_)
            }
            val taken = spots.map { Rect(it, PoleRadius.toPx()) }.toMutableList()
            pins.indices.sortedBy { pins[it].ids.contains(focus) }.forEach { i ->
                val chosen = focus != null && focus in pins[i].ids
                val radius = PoleRadius.toPx() * if (chosen) 1.35f else 1f
                drawCircle(land, radius + 2.dp.toPx(), spots[i])
                pole(spots[i], radius, liveries[i]?.fill ?: MapColor.pin, liveries[i]?.text ?: land, pins[i].mark)
            }
            names.forEachIndexed { i, name -> if (name != null) word(name, spots[i], PoleRadius.toPx() + 3.dp.toPx(), ink, land, taken) }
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
        Modifier.fillMaxSize().clipToBounds().drawBehind {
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
