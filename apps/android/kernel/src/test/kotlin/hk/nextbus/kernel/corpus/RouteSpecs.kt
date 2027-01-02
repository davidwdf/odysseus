package hk.nextbus.kernel.corpus

import hk.nextbus.kernel.LatLng
import hk.nextbus.kernel.MarkerStop
import hk.nextbus.kernel.PathPoint
import hk.nextbus.kernel.RoutePathCandidate
import hk.nextbus.kernel.RoutePathPresentation
import hk.nextbus.kernel.inferBusMarkers
import hk.nextbus.kernel.meanStopToLineMetres
import hk.nextbus.kernel.nearestOnPath
import hk.nextbus.kernel.orientToStops
import hk.nextbus.kernel.resolveRoutePath
import hk.nextbus.kernel.routeMarkers
import hk.nextbus.kernel.routePathView
import hk.nextbus.kernel.trimPathToStops
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

@Serializable
private data class MarkersArgs(val stops: List<MarkerStop>, val line: List<PathPoint>? = null)

val routeMarkersSpec = spec("route-markers") {
    val tolerances = mapOf("bearing" to 1e-4, "lat" to 1e-9, "lng" to 1e-9) // from the corpus `doc`
    group("routeMarkers", Matching(tolerances)) { a: MarkersArgs -> routeMarkers(a.stops, a.line) }
}

@Serializable private data class ArrivalsArgs(val arrivals: List<List<String>>, val nowIso: String)

val routePositionSpec = spec("route-position") {
    group("inferBusMarkers") { a: ArrivalsArgs -> inferBusMarkers(a.arrivals, at(a.nowIso)) }
}

// This corpus writes stops as [lng, lat] too.
@Serializable private data class LineArgs(val stops: List<PathPoint>, val line: List<PathPoint>)
@Serializable private data class NearestOnPathArgs(val line: List<PathPoint>, val point: PathPoint)

@Serializable
private data class EndsArgs(val line: List<PathPoint>, val first: PathPoint, val last: PathPoint)

@Serializable
private data class ResolveArgs(val stops: List<PathPoint>, val candidates: List<RoutePathCandidate>)

@Serializable
private data class ViewArgs(
    val available: Boolean,
    val line: List<PathPoint>,
    val stops: List<PathPoint>,
)

private fun PathPoint.latLng() = LatLng(lat, lng)

/** The corpus states a long path by its ends and its length. */
private fun JsonObject.summarizing(path: List<PathPoint>) = buildJsonObject {
    (this@summarizing - "path").forEach { (key, value) -> put(key, value) }
    put("pathFirst", SpecJson.encodeToJsonElement(path.first()))
    put("pathLast", SpecJson.encodeToJsonElement(path.last()))
    put("pathLength", path.size)
}

val routePathSpec = spec("route-path") {
    group("meanStopToLineMetres") { a: LineArgs ->
        val metres = meanStopToLineMetres(a.stops.map { it.latLng() }, a.line)
        mapOf("metres" to metres.takeIf { it.isFinite() })
    }
    group("nearestOnPath", Matching(mapOf("t" to 1e-4))) { a: NearestOnPathArgs ->
        nearestOnPath(a.line, a.point.latLng())
    }
    group("orientToStops") { a: EndsArgs ->
        val oriented = orientToStops(a.line, a.first.latLng(), a.last.latLng())
        check(oriented.line == if (oriented.reversed) a.line.reversed() else a.line)
        mapOf("reversed" to oriented.reversed)
    }
    group("trimPathToStops") { a: EndsArgs ->
        val trimmed = trimPathToStops(a.line, a.first.latLng(), a.last.latLng())
        buildJsonObject {
            put("trimmedStart", trimmed.trimmedStart)
            put("trimmedEnd", trimmed.trimmedEnd)
        }.summarizing(trimmed.path)
    }
    group(
        "resolveRoutePath",
        Matching(
            tolerances = mapOf("pathFirst" to 1e-5, "pathLast" to 1e-5),
            mayOmit = setOf("seq", "pathFirst", "pathLast"),
        ),
    ) { a: ResolveArgs ->
        resolveRoutePath(a.stops.map { it.latLng() }, a.candidates)?.let {
            SpecJson.encodeToJsonElement(it).jsonObject.summarizing(it.path)
        }
    }
    group("routePathView") { a: ViewArgs ->
        val view = routePathView(a.available, a.line, a.stops.map { it.latLng() })
        val drawn = when (view) {
            is RoutePathPresentation.Surveyed -> view.line
            is RoutePathPresentation.Approximate -> view.line
            RoutePathPresentation.None -> emptyList()
        }
        val encoded = SpecJson.encodeToJsonElement(view).jsonObject
        JsonObject((encoded - "line") + ("lineLength" to JsonPrimitive(drawn.size)))
    }
}
