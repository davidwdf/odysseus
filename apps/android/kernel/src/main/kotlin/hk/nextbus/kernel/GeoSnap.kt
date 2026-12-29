package hk.nextbus.kernel

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max

private const val M_PER_DEG_LAT = 111_320

const val SNAP_GRID_M = 25.0

/** Moves a fix to a fixed grid, so standing still asks the same question twice. */
fun snapFix(fix: LatLng, gridM: Double = SNAP_GRID_M): LatLng {
    val latStep = gridM / M_PER_DEG_LAT
    val lat = jsRound(fix.lat / latStep) * latStep
    // The longitude step comes from the snapped latitude, or snapping twice could move the fix.
    val lngStep = gridM / (M_PER_DEG_LAT * max(0.01, cos(lat * PI / 180)))
    val lng = jsRound(fix.lng / lngStep) * lngStep
    return LatLng(round6(lat), round6(lng))
}

private fun round6(n: Double): Double = jsRound(n * 1e6) / 1e6
