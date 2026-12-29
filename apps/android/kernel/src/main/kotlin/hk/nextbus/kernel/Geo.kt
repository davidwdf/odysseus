package hk.nextbus.kernel

import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

private const val EARTH_R = 6_371_008.8
private const val NEAR_LIMIT_M = 500.0
private const val WALK_M_PER_MIN = 80
private const val WALK_HOURS_FROM_MIN = 60

private val WALK_LABEL = I18nText("min walk", "分鐘路程", "分钟路程")
private val WALK_HOURS_LABEL = I18nText("hr walk", "小時路程", "小时路程")

private val COMPASS_LABELS = listOf(
    I18nText("Northbound", "北行", "北行"),
    I18nText("Northeast-bound", "東北行", "东北行"),
    I18nText("Eastbound", "東行", "东行"),
    I18nText("Southeast-bound", "東南行", "东南行"),
    I18nText("Southbound", "南行", "南行"),
    I18nText("Southwest-bound", "西南行", "西南行"),
    I18nText("Westbound", "西行", "西行"),
    I18nText("Northwest-bound", "西北行", "西北行"),
)

/** Straight-line distance, not a walking one. */
fun haversineMeters(a: LatLng, b: LatLng): Double {
    val toRad = PI / 180
    val sinLat = sin((b.lat - a.lat) * toRad / 2)
    val sinLng = sin((b.lng - a.lng) * toRad / 2)
    val h = sinLat * sinLat + cos(a.lat * toRad) * cos(b.lat * toRad) * sinLng * sinLng
    return 2 * EARTH_R * asin(min(1.0, sqrt(h)))
}

fun routeDistanceM(points: List<LatLng>): Double {
    var total = 0.0
    for (i in 1 until points.size) total += haversineMeters(points[i - 1], points[i])
    return total
}

/** The first of the closest points within [maxMeters], or -1. */
fun nearestIndex(points: List<LatLng>, to: LatLng, maxMeters: Double = NEAR_LIMIT_M): Int {
    var best = -1
    var bestM = Double.POSITIVE_INFINITY
    points.forEachIndexed { i, p ->
        val m = haversineMeters(p, to)
        if (m < bestM && m <= maxMeters) {
            best = i
            bestM = m
        }
    }
    return best
}

fun walkMinutes(distanceM: Double): Int = max(1, jsRound(distanceM / WALK_M_PER_MIN).toInt())

fun formatDistance(distanceM: Double): String {
    val rounded = jsRound(distanceM / 10) * 10
    return if (rounded < 1000) "${rounded.toLong()}m" else "${toFixed1(distanceM / 1000)}km"
}

private fun walkHours(minutes: Int): String = toFixed1(minutes / 60.0).removeSuffix(".0")

fun formatWalk(distanceM: Double, locale: Locale): String =
    formatWalkRange(distanceM, distanceM, locale)

/** One unit for both ends: once the far end reads in hours, so does the near one. */
fun formatWalkRange(minDistanceM: Double, maxDistanceM: Double, locale: Locale): String {
    val lo = walkMinutes(min(minDistanceM, maxDistanceM))
    val hi = walkMinutes(max(minDistanceM, maxDistanceM))
    val hours = hi >= WALK_HOURS_FROM_MIN
    val label = (if (hours) WALK_HOURS_LABEL else WALK_LABEL)[locale]
    val low = if (hours) walkHours(lo) else "$lo"
    val high = if (hours) walkHours(hi) else "$hi"
    return if (low == high) "$low $label" else "$low–$high $label"
}

/** 0 is north, clockwise in steps of 45°. */
fun bearingOctant(deg: Double): Int = jsRound(normalizeDeg(deg) / 45).toInt() % 8

fun bearingOctantDeg(deg: Double): Int = bearingOctant(deg) * 45

fun formatBearing(deg: Double, locale: Locale): String = COMPASS_LABELS[bearingOctant(deg)][locale]

fun initialBearingDeg(a: LatLng, b: LatLng): Double {
    val lat1 = a.lat * PI / 180
    val lat2 = b.lat * PI / 180
    val dLng = (b.lng - a.lng) * PI / 180
    val y = sin(dLng) * cos(lat2)
    val x = cos(lat1) * sin(lat2) - sin(lat1) * cos(lat2) * cos(dLng)
    return (atan2(y, x) * 180 / PI + 360) % 360
}

internal fun normalizeDeg(deg: Double): Double = (deg % 360 + 360) % 360
