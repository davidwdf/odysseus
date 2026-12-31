package hk.nextbus.kernel.corpus

import hk.nextbus.kernel.*
import kotlinx.serialization.Serializable

@Serializable
private data class HomeArgs(
    val saved: List<String>,
    val places: List<StopDetail>,
    val nearby: List<BoardPlace>,
    val locale: Locale,
    val now: String,
    val at: LatLng? = null,
)

val homeSpec = spec("home") {
    group("homeView") { a: HomeArgs ->
        homeView(HomeInput(a.saved, a.places, a.nearby, a.at), StopCardOptions(a.locale, at(a.now)))
    }
}

@Serializable
private data class AxisArgs(
    val rows: List<DepartureInput>,
    val nowIso: String,
    val locale: Locale,
    val windowMin: Int = AXIS_WINDOW_MIN,
)

val departuresSpec = spec("departures") {
    group("departureAxis") { a: AxisArgs -> departureAxis(a.rows, at(a.nowIso), a.locale, a.windowMin) }
}

@Serializable private data class IntentArgs(val input: MapIntentInput, val opts: MapIntentOptions)

val mapIntentSpec = spec("map-intent") {
    group("mapIntent") { a: IntentArgs -> mapIntent(a.input, a.opts) }
}
