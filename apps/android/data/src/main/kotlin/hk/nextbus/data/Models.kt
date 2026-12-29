package hk.nextbus.data

import hk.nextbus.kernel.Eta
import hk.nextbus.kernel.EtaFailure
import hk.nextbus.kernel.I18nText
import hk.nextbus.kernel.LatLng
import hk.nextbus.kernel.LiveArrivals
import hk.nextbus.kernel.OperatorId
import hk.nextbus.kernel.RouteDetail

/** One physical pole as the dataset knows it. */
data class Pole(
    val id: String,
    /** The place that holds this pole today. */
    val placeId: String,
    /** The pole it is displayed as: itself, unless upstream published one pole under two ids. */
    val memberId: String,
    val operator: OperatorId,
    val operatorStopId: String,
    val name: I18nText,
    val location: LatLng,
)

data class DatasetInfo(val buildHash: String, val sourceHash: String, val builtAt: String)

/**
 * The live times for a set of poles. `etas` holds at most one reading per line per pole, in
 * `(stopId, routeId)` order.
 *
 * An empty pole means "no buses" only when it is in neither [failed] nor [pending].
 */
data class LiveEtas(
    val etas: List<Eta>,
    /** Poles that did not answer. Their last readings, if any, are still in [etas]. */
    val failed: List<EtaFailure>,
    /** Poles still being asked; empty on the last emission of a round. */
    val pending: Set<String>,
) {
    val isComplete: Boolean get() = pending.isEmpty()
}

/**
 * One route's live times.
 *
 * Infer bus positions only when [isComplete], and treat a pole in [failed] as unknown: its reading here,
 * if any, is an old one.
 */
data class LiveRoute(
    val routeId: String,
    /** By stop `seq`, not by pole: a circular calls at its terminus twice, with different times. */
    val etas: Map<Int, Eta>,
    val failed: List<EtaFailure>,
    val pending: Set<String>,
) {
    val isComplete: Boolean get() = pending.isEmpty()
}

/**
 * Puts these times on the route's stops, replacing whatever was there.
 *
 * The kernel's `applyLiveEtasToRouteDetail` matches on the pole alone, which would give both calls of a
 * circular the same time.
 */
fun RouteDetail.withLive(live: LiveRoute): RouteDetail {
    val refused = live.failed.map { it.stopId }.toSet()
    val silent = live.etas.isEmpty() && stops.isNotEmpty() && stops.all { it.stop.id in refused }
    return copy(
        stops = stops.map { it.copy(eta = live.etas[it.seq]) },
        liveArrivals = if (silent) LiveArrivals.UNAVAILABLE else null,
        failed = live.failed.ifEmpty { null },
    )
}
