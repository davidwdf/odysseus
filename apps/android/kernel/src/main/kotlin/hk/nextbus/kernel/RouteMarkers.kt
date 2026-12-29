package hk.nextbus.kernel

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Added to a marker's bearing to reach the kerb: Hong Kong drives on the left. */
const val KERB_OFFSET_DEG = -90

@Serializable
enum class StopMarkerKind {
    @SerialName("terminus") TERMINUS,
    @SerialName("interchange") INTERCHANGE,
    @SerialName("stop") STOP,
}

@Serializable
data class MarkerStop(val location: LatLng, val name: String)

/** [bearing] is the direction of travel through the stop. */
@Serializable
data class StopMarker(val index: Int, val kind: StopMarkerKind, val at: LatLng, val bearing: Double)

// Not \b: on the JVM and Android a Chinese character is a word character, so 轉車站BBI would not match.
private val BBI = Regex("(?<![A-Za-z0-9_])BBI(?![A-Za-z0-9_])")

/** One marker per stop, placed on [line] when there is one. */
fun routeMarkers(stops: List<MarkerStop>, line: List<PathPoint>? = null): List<StopMarker> =
    stops.mapIndexed { index, stop ->
        val kind = kindOf(stop, index, stops.size)
        val hit = line?.let { nearestOnPath(it, stop.location) }
        if (line != null && hit != null) {
            StopMarker(
                index = index,
                kind = kind,
                at = pointAt(line, hit).toLatLng(),
                bearing = bearingBetween(line[hit.index].toLatLng(), line[hit.index + 1].toLatLng()),
            )
        } else {
            val from = stops.getOrElse(index - 1) { stop }
            val to = stops.getOrElse(index + 1) { stop }
            StopMarker(index, kind, stop.location, bearingBetween(from.location, to.location))
        }
    }

private fun PathPoint.toLatLng() = LatLng(lat, lng)

private fun kindOf(stop: MarkerStop, index: Int, count: Int): StopMarkerKind = when {
    index == 0 || index == count - 1 -> StopMarkerKind.TERMINUS
    BBI.containsMatchIn(stop.name) -> StopMarkerKind.INTERCHANGE
    else -> StopMarkerKind.STOP
}

private fun bearingBetween(from: LatLng, to: LatLng): Double =
    if (from == to) 0.0 else initialBearingDeg(from, to)
