// Web Mercator, 256 px tiles, y counted from the north.
package hk.nextbus.kernel

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlinx.serialization.Serializable

const val TILE_SIZE = 256
const val FOCUS_STOP_ZOOM = 16.0

private const val DEFAULT_ZOOM = 16.0
private const val SINGLE_PIN_MIN_SPAN_M = 100.0
private const val FRAME_MAX_Z = 19.0
private const val FIT_FRACTION = 0.7
private const val MULTI_PIN_FLOOR_Z = 12.0

@Serializable
data class ZoomRange(val minZoom: Double, val maxZoom: Double)

/** Which tiles to fetch for a zoom, and how much to scale them. */
@Serializable
data class TileZoomPlan(val base: Double, val label: Double, val scale: Double)

@Serializable
data class LatLngBounds(val south: Double, val west: Double, val north: Double, val east: Double)

fun boundsOf(points: List<LatLng>): LatLngBounds? {
    if (points.isEmpty()) return null
    return LatLngBounds(
        south = points.minOf { it.lat },
        west = points.minOf { it.lng },
        north = points.maxOf { it.lat },
        east = points.maxOf { it.lng },
    )
}

fun centreOf(bounds: LatLngBounds): LatLng =
    LatLng((bounds.south + bounds.north) / 2, (bounds.west + bounds.east) / 2)

/** Never zooms out from where the rider already is. */
fun focusZoom(current: Double, zooms: ZoomRange): Double =
    clampZoom(max(current, FOCUS_STOP_ZOOM), zooms)

fun worldScale(zoom: Double): Double = TILE_SIZE * 2.0.pow(zoom)

fun lngToWorldX(lng: Double, scale: Double): Double = (lng + 180) / 360 * scale

fun latToWorldY(lat: Double, scale: Double): Double {
    val s = sin(lat * PI / 180)
    return (0.5 - ln((1 + s) / (1 - s)) / (4 * PI)) * scale
}

fun metresPerPixel(lat: Double, zoom: Double): Double =
    156_543.03392 * cos(lat * PI / 180) / 2.0.pow(zoom)

fun clampZoom(zoom: Double, zooms: ZoomRange): Double =
    min(zooms.maxZoom, max(zooms.minZoom, zoom))

fun tileZoomPlan(zoom: Double, devicePixelRatio: Double, zooms: ZoomRange): TileZoomPlan {
    val overzoom = jsRound(log2(max(1.0, min(2.0, devicePixelRatio))))
    val nominal = jsRound(zoom)
    val base = clampZoom(nominal + overzoom, zooms)
    return TileZoomPlan(base, clampZoom(nominal, zooms), 2.0.pow(zoom - base))
}

private fun zoomForSpan(metres: Double, widthPx: Double, lat: Double, zooms: ZoomRange): Double {
    var z = min(FRAME_MAX_Z, zooms.maxZoom)
    while (z > zooms.minZoom) {
        if (widthPx * metresPerPixel(lat, z) >= metres) return z
        z--
    }
    return zooms.minZoom
}

/** The closest whole zoom that frames every point. */
fun fitZoom(points: List<LatLng>, widthPx: Double, heightPx: Double, zooms: ZoomRange): Double {
    if (widthPx <= 0) return DEFAULT_ZOOM
    val lat = points.firstOrNull()?.lat ?: 22.3
    val bounds = boundsOf(points)
    if (bounds == null || points.size < 2) {
        return zoomForSpan(SINGLE_PIN_MIN_SPAN_M, widthPx, lat, zooms)
    }
    var z = min(FRAME_MAX_Z, zooms.maxZoom)
    while (z > MULTI_PIN_FLOOR_Z - 1) {
        val scale = worldScale(z)
        val spanX = abs(lngToWorldX(bounds.east, scale) - lngToWorldX(bounds.west, scale))
        val spanY = abs(latToWorldY(bounds.north, scale) - latToWorldY(bounds.south, scale))
        if (spanX <= widthPx * FIT_FRACTION && spanY <= heightPx * FIT_FRACTION) return z
        z--
    }
    return MULTI_PIN_FLOOR_Z
}
