package hk.nextbus.app.ui

import androidx.compose.ui.geometry.Offset
import hk.nextbus.kernel.LatLng
import hk.nextbus.kernel.PathPoint
import hk.nextbus.kernel.latToWorldY
import hk.nextbus.kernel.lngToWorldX
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.hypot

/** The road from one stop to the next: its corners, and how far along the way each is, 0 to 1. */
class Leg(val xs: DoubleArray, val ys: DoubleArray) {
    val at: FloatArray
    val length: Double

    init {
        val gone = DoubleArray(xs.size)
        for (i in 1 until xs.size) gone[i] = gone[i - 1] + hypot(xs[i] - xs[i - 1], ys[i] - ys[i - 1])
        length = gone.last()
        at = FloatArray(xs.size) { if (length == 0.0) it / (xs.size - 1f) else (gone[it] / length).toFloat() }
    }

    /** The point a share [t] of the way along, as fractions of the whole Mercator square. */
    fun point(t: Float): Pair<Double, Double> {
        var i = 1
        while (i < at.lastIndex && at[i] < t) i++
        val step = at[i] - at[i - 1]
        val f = if (step == 0f) 0.0 else ((t - at[i - 1]) / step).coerceIn(0f, 1f).toDouble()
        return Pair(xs[i - 1] + (xs[i] - xs[i - 1]) * f, ys[i - 1] + (ys[i] - ys[i - 1]) * f)
    }
}

/**
 * A route cut at its stops, so that a place on it can be told in stops: 3.5 is halfway from the fourth to
 * the fifth. The list and the map are two ways to lay out the same thing.
 */
class RouteShape(val legs: List<Leg>) {
    val last get() = legs.size

    fun point(u: Float): Pair<Double, Double> {
        val i = floor(u).toInt().coerceIn(0, legs.lastIndex)
        return legs[i].point(u - i)
    }

    /** Which way is the kerb at each stop, as a step of length 1 on the screen: on the left of a bus going past. */
    val kerbs: List<Offset> = List(legs.size + 1) { i ->
        // From a little before the stop to a little after, so a bend at the stop itself does not decide it.
        fun near(leg: Int, back: Boolean): Pair<Double, Double> {
            val share = if (legs[leg].length == 0.0) 0.0 else minOf(20 * METRE / legs[leg].length, 0.5)
            return legs[leg].point((if (back) 1 - share else share).toFloat())
        }
        val here = point(i.toFloat())
        val from = if (i > 0) near(i - 1, back = true) else here
        val to = if (i < legs.size) near(i, back = false) else here
        fun left(a: Pair<Double, Double>, b: Pair<Double, Double>): Offset? {
            val (dx, dy) = b.first - a.first to b.second - a.second
            val far = hypot(dx, dy)
            return if (far < METRE) null else Offset((dy / far).toFloat(), (-dx / far).toFloat())
        }
        // Where the road turns back on itself, the way in says more than the turn.
        left(from, to) ?: left(from, here) ?: left(here, to) ?: Offset.Zero
    }

    /** What is usual between two stops, as a fraction of the Mercator square. */
    val spacing = legs.map { it.length }.sorted()[legs.size / 2]
}

/** [line] is the surveyed road. Without it, or where it goes back on itself, stops are joined up straight. */
fun routeShape(stops: List<LatLng>, line: List<PathPoint>?): RouteShape {
    fun world(at: LatLng) = Pair(lngToWorldX(at.lng, 1.0), latToWorldY(at.lat, 1.0))
    val places = stops.map(::world)
    val road = line?.map { world(LatLng(it.lat, it.lng)) }?.let(::thinned)
    val cuts = road?.takeIf { it.size > 1 }?.let { cuts(places, it) }
    return RouteShape(
        places.indices.drop(1).map { i ->
            val points = if (road == null || cuts == null) listOf(places[i - 1], places[i]) else {
                val (a, b) = cuts[i - 1] to cuts[i]
                val between = if (b < a) emptyList() else road.subList(floor(a).toInt() + 1, floor(b).toInt() + 1)
                listOf(road.at(a)) + between + road.at(b)
            }
            Leg(DoubleArray(points.size) { points[it].first }, DoubleArray(points.size) { points[it].second })
        },
    )
}

private typealias Point = Pair<Double, Double>

private fun List<Point>.at(position: Double): Point {
    val i = floor(position).toInt().coerceIn(0, size - 2)
    val f = position - i
    return Pair(
        this[i].first + (this[i + 1].first - this[i].first) * f,
        this[i].second + (this[i + 1].second - this[i].second) * f,
    )
}

/** About a metre, in fractions of the Mercator square at Hong Kong. */
private const val METRE = 1 / 37_100_000.0

/** Without the points a metre or two off a straight line: the survey has one every few steps. */
private fun thinned(line: List<Point>): List<Point> {
    val keep = BooleanArray(line.size)
    keep[0] = true
    keep[line.lastIndex] = true
    val spans = ArrayDeque(listOf(0 to line.lastIndex))
    while (spans.isNotEmpty()) {
        val (a, b) = spans.removeLast()
        val dx = line[b].first - line[a].first
        val dy = line[b].second - line[a].second
        val chord = hypot(dx, dy)
        val far = (a + 1 until b).maxByOrNull { off(line[it], line[a], dx, dy, chord) } ?: continue
        if (off(line[far], line[a], dx, dy, chord) < 1.5 * METRE) continue
        keep[far] = true
        spans += a to far
        spans += far to b
    }
    return line.filterIndexed { i, _ -> keep[i] }
}

private fun off(p: Point, a: Point, dx: Double, dy: Double, chord: Double) =
    if (chord == 0.0) hypot(p.first - a.first, p.second - a.second)
    else abs(dx * (p.second - a.second) - dy * (p.first - a.first)) / chord

/**
 * Where each stop falls along [road]: the segment, and how far along it. A road that passes a stop twice
 * offers two places, and the choice is the closest fit that never goes backwards.
 */
private fun cuts(stops: List<Point>, road: List<Point>): List<Double> {
    class Spot(val at: Double, val off: Double)

    val spots = stops.map { stop ->
        val near = (0 until road.lastIndex).map { i ->
            val dx = road[i + 1].first - road[i].first
            val dy = road[i + 1].second - road[i].second
            val square = dx * dx + dy * dy
            val t = if (square == 0.0) 0.0
            else (((stop.first - road[i].first) * dx + (stop.second - road[i].second) * dy) / square).coerceIn(0.0, 1.0)
            Spot(i + t, hypot(stop.first - road[i].first - t * dx, stop.second - road[i].second - t * dy))
        }
        val best = near.minOf { it.off }
        near.filterIndexed { i, spot ->
            spot.off <= best + 80 * METRE &&
                spot.off <= (near.getOrNull(i - 1)?.off ?: spot.off) &&
                spot.off <= (near.getOrNull(i + 1)?.off ?: spot.off)
        }
    }
    val costs = spots.map { DoubleArray(it.size) }
    val from = spots.map { IntArray(it.size) }
    for (i in spots.indices) {
        for ((j, spot) in spots[i].withIndex()) {
            var least = 0.0
            if (i > 0) {
                least = Double.POSITIVE_INFINITY
                for ((k, before) in spots[i - 1].withIndex()) {
                    // Backwards is allowed only when nothing else is left.
                    val cost = costs[i - 1][k] + if (before.at <= spot.at) 0.0 else 1.0
                    if (cost < least) {
                        least = cost
                        from[i][j] = k
                    }
                }
            }
            costs[i][j] = least + spot.off * spot.off
        }
    }
    var j = costs.last().indices.minBy { costs.last()[it] }
    return spots.indices.reversed().map { i -> spots[i][j].at.also { j = from[i][j] } }.reversed()
}
