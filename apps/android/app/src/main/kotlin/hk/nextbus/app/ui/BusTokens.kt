package hk.nextbus.app.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import hk.nextbus.kernel.BusMarker
import hk.nextbus.tokens.NextBusTokens.Motion
import kotlin.math.abs
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/** How long the back of a bus waits after the front has set off. */
private const val STRETCH_MS = 170

/** Long enough to follow a bus round its corners, and no longer however far it has come. */
private fun travelMs(stops: Float) = (900 + 700 * stops).toInt().coerceAtMost(2600)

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
    /** The front of it, and then the back, which lags when it moves. */
    val at = Animatable(at)
    val tail = Animatable(at)
    val alpha = Animatable(alpha)
    var leaving = false
}

/** The buses on screen. [RouteLine] draws them. */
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
                    val time = travelMs(abs(at - token.at.value))
                    launch { token.at.animateTo(at, tween(time, easing = FastOutSlowInEasing)) }
                    launch { token.tail.animateTo(at, tween(time, STRETCH_MS, FastOutSlowInEasing)) }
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
