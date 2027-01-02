// Every stop in Hong Kong on Home's map: a dot each where there is room, and gathered into numbers where there is not.
package hk.nextbus.app.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme.colorScheme
import androidx.compose.material3.MaterialTheme.typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import hk.nextbus.kernel.LatLng
import hk.nextbus.kernel.StopLite
import hk.nextbus.kernel.latToWorldY
import hk.nextbus.kernel.lngToWorldX
import hk.nextbus.kernel.worldScale
import hk.nextbus.tokens.NextBusTokens.Motion
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.log10
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Stops close together for this zoom, or one alone. [x] and [y] are their middle, in the whole Mercator square. */
class Bunch(val x: Double, val y: Double, val stops: List<StopLite>)

/** From here in, every stop is drawn. */
private const val ALL_APART = 16

/** Further out than a district, the numbers would be large, and say nothing, and hide the names of places. */
private const val FAINT = 12.4f
private const val PLAIN = 13f

/** How near each other stops are gathered, in dp. */
private const val REACH = 50.0

/** [stops] as they are drawn at [zoom]. It gives the same answer wherever the map is looking, so a pan moves nothing. */
fun gather(stops: List<StopLite>, zoom: Int): List<Bunch> {
    val scale = worldScale(zoom.toDouble())
    class Spot(val stop: StopLite) {
        val x = lngToWorldX(stop.lng, 1.0)
        val y = latToWorldY(stop.lat, 1.0)
        val column = floor(x * scale / REACH).toInt()
        val row = floor(y * scale / REACH).toInt()
        var taken = false
    }
    val spots = stops.map(::Spot)
    if (zoom >= ALL_APART) return spots.map { Bunch(it.x, it.y, listOf(it.stop)) }
    val cells = spots.groupBy { it.column to it.row }
    return spots.mapNotNull { first ->
        if (first.taken) return@mapNotNull null
        val near = (-1..1).flatMap { dx -> (-1..1).flatMap { dy -> cells[first.column + dx to first.row + dy].orEmpty() } }
            .filter { !it.taken && hypot(it.x - first.x, it.y - first.y) * scale < REACH }
        near.forEach { it.taken = true }
        Bunch(near.sumOf { it.x } / near.size, near.sumOf { it.y } / near.size, near.map { it.stop })
    }
}

private fun MapCamera.level() = zoom.roundToInt().coerceIn(FAINT.toInt(), ALL_APART)

/** [stops] gathered for where the map is, and the last lot while they give way. */
@Composable
fun rememberCrowd(stops: List<StopLite>): Crowd {
    val camera = LocalStage.current.camera
    val crowd = remember { Crowd() }
    LaunchedEffect(stops, camera) {
        val done = HashMap<Int, List<Bunch>>()
        snapshotFlow { camera.level() }.collect { level ->
            val next = done[level] ?: withContext(Dispatchers.Default) { gather(stops, level) }.also { done[level] = it }
            crowd.become(next)
        }
    }
    return crowd
}

class Crowd {
    var now by mutableStateOf(emptyList<Bunch>())
        private set
    internal var before by mutableStateOf(emptyList<Bunch>())
    internal val turn = Animatable(1f)

    internal suspend fun become(next: List<Bunch>) {
        before = now
        now = next
        turn.snapTo(0f)
        turn.animateTo(1f, tween(Motion.slow))
        before = emptyList()
    }

    /** What a tap is on or near. */
    fun under(tap: Offset, camera: MapCamera, density: Density): Bunch? = with(density) {
        fun Bunch.away() = (camera.at(x, y) - tap).getDistance()
        if (camera.zoom < PLAIN) return null
        now.minByOrNull { it.away() }?.takeIf { it.away() < 24.dp.toPx() }
    }
}

/** [but] are the places that are drawn larger already. */
@Composable
fun CrowdDots(crowd: Crowd, but: Set<LatLng>) {
    val camera = LocalStage.current.camera
    val measurer = rememberTextMeasurer(cacheSize = 128)
    val figure = typography.labelMedium.copy(fontWeight = FontWeight.Bold)
    val land = Color(mapStyle().land)
    val (dot, ground) = colorScheme.secondary to colorScheme.secondaryContainer
    val ink = colorScheme.onSecondaryContainer
    fun DrawScope.draw(bunches: List<Bunch>, alpha: Float) {
        if (alpha <= 0f) return
        for (bunch in bunches) {
            val at = camera.at(bunch.x, bunch.y)
            if (at.x < -40 || at.y < -40 || at.x > size.width + 40 || at.y > size.height + 40) continue
            val one = bunch.stops.singleOrNull()
            if (one != null) {
                if (LatLng(one.lat, one.lng) in but) continue
                drawCircle(land, 5.5.dp.toPx(), at, alpha)
                drawCircle(dot, 3.5.dp.toPx(), at, alpha * 0.8f)
                continue
            }
            val radius = (9 + 4 * log10(bunch.stops.size.toFloat())).dp.toPx()
            drawCircle(land, radius + 1.5.dp.toPx(), at, alpha)
            drawCircle(ground, radius, at, alpha)
            val text: TextLayoutResult = measurer.measure("${bunch.stops.size}", figure)
            drawText(text, ink, at - Offset(text.size.width / 2f, text.size.height / 2f), alpha)
        }
    }
    Spacer(
        Modifier.onMap().fillMaxSize().clipToBounds().drawBehind {
            val near = ramp(FAINT, PLAIN, camera.zoom.toFloat())
            draw(crowd.before, near * (1 - crowd.turn.value))
            draw(crowd.now, near * crowd.turn.value)
        },
    )
}
