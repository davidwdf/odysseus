// Chooses, orients and trims the surveyed line for a route.
package hk.nextbus.kernel

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

private const val R = 6_371_000

const val ROUTE_PATH_REJECT_METRES = 100.0
const val APPROXIMATION_MAX_MEAN_GAP_M = 500.0
const val APPROXIMATION_MIN_STOPS = 4

@Serializable
data class RoutePathCandidate(
    val id: String,
    val seq: Int? = null,
    val matchedBy: RoutePathMatch? = null,
    val line: List<PathPoint>,
)

@Serializable
data class ResolvedRoutePath(
    val id: String,
    val seq: Int? = null,
    val matchedBy: RoutePathMatch,
    val path: List<PathPoint>,
    val fitMetres: Double,
    val reversed: Boolean,
    val trimmedStart: Int,
    val trimmedEnd: Int,
)

/** A point on segment [index] of a line, [t] of the way along it. */
@Serializable
data class PathProjection(val index: Int, val t: Double, val distanceMetres: Double)

data class OrientedPath(val line: List<PathPoint>, val reversed: Boolean)

data class TrimmedPath(val path: List<PathPoint>, val trimmedStart: Int, val trimmedEnd: Int)

@Serializable
sealed interface RoutePathPresentation {
    @Serializable
    @SerialName("surveyed")
    data class Surveyed(val line: List<PathPoint>) : RoutePathPresentation

    /** The stops joined up, where they are close enough together to pass for the road. */
    @Serializable
    @SerialName("approximate")
    data class Approximate(val line: List<PathPoint>) : RoutePathPresentation

    @Serializable
    @SerialName("none")
    data object None : RoutePathPresentation
}

private class Local(val x: Double, val y: Double)

private fun toLocal(lat: Double, lng: Double, cos0: Double) =
    Local(lng * PI * R * cos0 / 180, lat * PI * R / 180)

private fun LatLng.toLocal(cos0: Double) = toLocal(lat, lng, cos0)

private fun PathPoint.toLocal(cos0: Double) = toLocal(lat, lng, cos0)

/** (distance, how far along the segment), the second clamped to 0..1. */
private fun distanceToSegment(p: Local, a: Local, b: Local): Pair<Double, Double> {
    val dx = b.x - a.x
    val dy = b.y - a.y
    val len2 = dx * dx + dy * dy
    if (len2 == 0.0) return hypot(p.x - a.x, p.y - a.y) to 0.0
    val t = (((p.x - a.x) * dx + (p.y - a.y) * dy) / len2).coerceIn(0.0, 1.0)
    return hypot(p.x - (a.x + t * dx), p.y - (a.y + t * dy)) to t
}

fun nearestOnPath(line: List<PathPoint>, p: LatLng): PathProjection? {
    val cos0 = cos(p.lat * PI / 180)
    val q = p.toLocal(cos0)
    var best: PathProjection? = null
    for (i in 0 until line.size - 1) {
        val (distance, t) = distanceToSegment(q, line[i].toLocal(cos0), line[i + 1].toLocal(cos0))
        if (best == null || distance < best.distanceMetres) best = PathProjection(i, t, distance)
    }
    return best
}

/** Infinity when there is nothing to measure. */
fun meanStopToLineMetres(stops: List<LatLng>, line: List<PathPoint>): Double {
    if (stops.isEmpty() || line.size < 2) return Double.POSITIVE_INFINITY
    val cos0 = cosOfMeanLat(stops)
    val local = line.map { it.toLocal(cos0) }
    val total = stops.sumOf { stop ->
        val q = stop.toLocal(cos0)
        (1 until local.size).minOf { distanceToSegment(q, local[it - 1], local[it]).first }
    }
    return total / stops.size
}

private fun cosOfMeanLat(stops: List<LatLng>): Double =
    cos(stops.sumOf { it.lat } / stops.size * PI / 180)

fun orientToStops(line: List<PathPoint>, first: LatLng, last: LatLng): OrientedPath {
    val a = nearestOnPath(line, first)
    val b = nearestOnPath(line, last)
    val backwards = a != null && b != null && a.index + a.t > b.index + b.t
    return OrientedPath(if (backwards) line.reversed() else line, backwards)
}

/** Cuts the line to the route's own ends, unless they project less than a segment apart. */
fun trimPathToStops(line: List<PathPoint>, first: LatLng, last: LatLng): TrimmedPath {
    val whole = TrimmedPath(line, 0, 0)
    val a = nearestOnPath(line, first) ?: return whole
    val b = nearestOnPath(line, last) ?: return whole
    if ((b.index + b.t) - (a.index + a.t) < 1) return whole
    val middle = line.subList(a.index + 1, b.index + 1)
    return TrimmedPath(
        path = listOf(pointAt(line, a)) + middle + pointAt(line, b),
        trimmedStart = a.index + 1,
        trimmedEnd = line.size - 1 - b.index,
    )
}

internal fun pointAt(line: List<PathPoint>, at: PathProjection): PathPoint {
    val p = line[at.index]
    val q = line[at.index + 1]
    return PathPoint(p.lng + (q.lng - p.lng) * at.t, p.lat + (q.lat - p.lat) * at.t)
}

/** The best-fitting candidate, or null: about 7% of routes have no line, and that is not an error. */
fun resolveRoutePath(
    stops: List<LatLng>,
    candidates: List<RoutePathCandidate>,
    rejectMetres: Double = ROUTE_PATH_REJECT_METRES,
): ResolvedRoutePath? {
    if (stops.size < 2) return null
    val (best, fit) = candidates
        .map { it to meanStopToLineMetres(stops, it.line) }
        .filter { (_, fit) -> fit.isFinite() }
        .minByOrNull { (_, fit) -> fit }
        ?: return null
    if (fit > rejectMetres) return null
    val oriented = orientToStops(best.line, stops.first(), stops.last())
    val trimmed = trimPathToStops(oriented.line, stops.first(), stops.last())
    return ResolvedRoutePath(
        id = best.id,
        seq = best.seq,
        matchedBy = best.matchedBy ?: RoutePathMatch.GTFS_ID,
        path = trimmed.path,
        fitMetres = fit,
        reversed = oriented.reversed,
        trimmedStart = trimmed.trimmedStart,
        trimmedEnd = trimmed.trimmedEnd,
    )
}

fun routePathView(
    available: Boolean,
    line: List<PathPoint>,
    stops: List<LatLng>,
): RoutePathPresentation {
    if (available && line.size >= 2) return RoutePathPresentation.Surveyed(line)
    if (stops.size < APPROXIMATION_MIN_STOPS) return RoutePathPresentation.None
    val cos0 = cosOfMeanLat(stops)
    val meanGap = stops.map { it.toLocal(cos0) }
        .zipWithNext { a, b -> hypot(b.x - a.x, b.y - a.y) }
        .average()
    if (meanGap > APPROXIMATION_MAX_MEAN_GAP_M) return RoutePathPresentation.None
    return RoutePathPresentation.Approximate(stops.map { PathPoint(it.lng, it.lat) })
}
