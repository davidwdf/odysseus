// What a screen asks of the one map behind them all.
package hk.nextbus.kernel

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Zoom for a lone point. */
const val SINGLE_POINT_ZOOM = 16.0

/** [FLY] answers a tap; [CUT] is the app placing the camera. */
@Serializable
enum class MapEase {
    @SerialName("cut") CUT,
    @SerialName("fly") FLY,
}

@Serializable
sealed interface MapIntent {
    @Serializable
    @SerialName("frame")
    data class Frame(val bounds: LatLngBounds, val ease: MapEase) : MapIntent

    @Serializable
    @SerialName("point")
    data class Point(val at: LatLng, val zoom: Double, val ease: MapEase) : MapIntent

    /** Nothing to show yet, so leave the camera alone. */
    @Serializable
    @SerialName("hold")
    data object Hold : MapIntent
}

/** [focus] is the point the rider tapped, and wins. [rider] is given only where they belong in the frame. */
@Serializable
data class MapIntentInput(
    val frame: List<LatLng>,
    val rider: LatLng? = null,
    val focus: LatLng? = null,
)

/** [placed] once this screen's camera has been set at least once. */
@Serializable
data class MapIntentOptions(
    val zooms: ZoomRange,
    val currentZoom: Double? = null,
    val placed: Boolean = false,
)

fun mapIntent(input: MapIntentInput, opts: MapIntentOptions): MapIntent {
    if (input.focus != null) {
        val ease = if (opts.placed) MapEase.FLY else MapEase.CUT
        return MapIntent.Point(input.focus, focusZoom(opts.currentZoom ?: 0.0, opts.zooms), ease)
    }
    val bounds = boundsOf(input.frame + listOfNotNull(input.rider)) ?: return MapIntent.Hold
    if (bounds.north == bounds.south && bounds.east == bounds.west) {
        return MapIntent.Point(LatLng(bounds.north, bounds.east), SINGLE_POINT_ZOOM, MapEase.CUT)
    }
    return MapIntent.Frame(bounds, MapEase.CUT)
}
