package hk.nextbus.kernel.corpus

import hk.nextbus.kernel.HeadingSources
import hk.nextbus.kernel.LatLng
import hk.nextbus.kernel.LatLngBounds
import hk.nextbus.kernel.Locale
import hk.nextbus.kernel.SNAP_GRID_M
import hk.nextbus.kernel.ZoomRange
import hk.nextbus.kernel.accuracyRadiusM
import hk.nextbus.kernel.bearingOctant
import hk.nextbus.kernel.boundsOf
import hk.nextbus.kernel.centreOf
import hk.nextbus.kernel.clampZoom
import hk.nextbus.kernel.fitZoom
import hk.nextbus.kernel.focusZoom
import hk.nextbus.kernel.formatBearing
import hk.nextbus.kernel.formatDistance
import hk.nextbus.kernel.formatWalk
import hk.nextbus.kernel.formatWalkRange
import hk.nextbus.kernel.haversineMeters
import hk.nextbus.kernel.initialBearingDeg
import hk.nextbus.kernel.latToWorldY
import hk.nextbus.kernel.lngToWorldX
import hk.nextbus.kernel.locationMark
import hk.nextbus.kernel.metresPerPixel
import hk.nextbus.kernel.nearestIndex
import hk.nextbus.kernel.routeDistanceM
import hk.nextbus.kernel.snapFix
import hk.nextbus.kernel.tileZoomPlan
import hk.nextbus.kernel.walkMinutes
import hk.nextbus.kernel.worldScale
import kotlinx.serialization.Serializable

@Serializable private data class PairArgs(val a: LatLng, val b: LatLng)
@Serializable private data class PointsArgs(val points: List<LatLng>)
@Serializable private data class DistanceArgs(val distanceM: Double, val locale: Locale = Locale.EN)
@Serializable private data class BearingArgs(val deg: Double, val locale: Locale = Locale.EN)

@Serializable
private data class RangeArgs(val minDistanceM: Double, val maxDistanceM: Double, val locale: Locale)

@Serializable
private data class NearestArgs(val points: List<LatLng>, val to: LatLng, val maxMeters: Double? = null)

val geoSpec = spec("geo") {
    group("haversineMeters") { a: PairArgs -> mapOf("meters" to haversineMeters(a.a, a.b)) }
    group("routeDistanceM") { a: PointsArgs -> mapOf("meters" to routeDistanceM(a.points)) }
    group("walkMinutes") { a: DistanceArgs -> walkMinutes(a.distanceM) }
    group("formatDistance") { a: DistanceArgs -> formatDistance(a.distanceM) }
    group("formatWalk") { a: DistanceArgs -> formatWalk(a.distanceM, a.locale) }
    group("formatWalkRange") { a: RangeArgs ->
        formatWalkRange(a.minDistanceM, a.maxDistanceM, a.locale)
    }
    group("formatBearing") { a: BearingArgs -> formatBearing(a.deg, a.locale) }
    group("bearingOctant") { a: BearingArgs -> bearingOctant(a.deg) }
    group("initialBearingDeg") { a: PairArgs -> mapOf("degrees" to initialBearingDeg(a.a, a.b)) }
    group("nearestIndex") { a: NearestArgs ->
        if (a.maxMeters == null) nearestIndex(a.points, a.to)
        else nearestIndex(a.points, a.to, a.maxMeters)
    }
}

@Serializable private data class SnapArgs(val fix: LatLng, val gridM: Double? = null)

val geoSnapSpec = spec("geo-snap") {
    group("snapFix") { a: SnapArgs -> snapFix(a.fix, a.gridM ?: SNAP_GRID_M) }
}

@Serializable private data class HeadingArgs(val sources: HeadingSources)
@Serializable private data class AccuracyArgs(val accuracyM: Double? = null)

val locationMarkSpec = spec("location-mark") {
    group("locationMark") { a: HeadingArgs -> locationMark(a.sources) }
    group("accuracyRadiusM") { a: AccuracyArgs -> accuracyRadiusM(a.accuracyM) }
}

@Serializable private data class ZoomArgs(val zoom: Double)
@Serializable private data class LngArgs(val lng: Double, val scale: Double)
@Serializable private data class LatArgs(val lat: Double, val scale: Double)
@Serializable private data class LatZoomArgs(val lat: Double, val zoom: Double)
@Serializable private data class ClampArgs(val zoom: Double, val zooms: ZoomRange)
@Serializable private data class BoundsArgs(val bounds: LatLngBounds)
@Serializable private data class FocusArgs(val current: Double, val zooms: ZoomRange)

@Serializable
private data class FitArgs(
    val points: List<LatLng>,
    val widthPx: Double,
    val heightPx: Double,
    val zooms: ZoomRange,
)

@Serializable
private data class PlanArgs(val zoom: Double, val devicePixelRatio: Double, val zooms: ZoomRange)

val mercatorSpec = spec("mercator") {
    group("worldScale") { a: ZoomArgs -> mapOf("value" to worldScale(a.zoom)) }
    group("lngToWorldX") { a: LngArgs -> mapOf("value" to lngToWorldX(a.lng, a.scale)) }
    group("latToWorldY") { a: LatArgs -> mapOf("value" to latToWorldY(a.lat, a.scale)) }
    group("metresPerPixel") { a: LatZoomArgs -> mapOf("value" to metresPerPixel(a.lat, a.zoom)) }
    group("clampZoom") { a: ClampArgs -> clampZoom(a.zoom, a.zooms) }
    group("fitZoom") { a: FitArgs -> fitZoom(a.points, a.widthPx, a.heightPx, a.zooms) }
    group("tileZoomPlan", Matching(tolerances = mapOf("base" to 0.0, "label" to 0.0))) { a: PlanArgs ->
        tileZoomPlan(a.zoom, a.devicePixelRatio, a.zooms)
    }
    group("boundsOf") { a: PointsArgs -> boundsOf(a.points) }
    group("centreOf") { a: BoundsArgs -> centreOf(a.bounds) }
    group("focusZoom") { a: FocusArgs -> focusZoom(a.current, a.zooms) }
}
