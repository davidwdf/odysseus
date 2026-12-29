package hk.nextbus.app

import hk.nextbus.data.LiveRoute
import hk.nextbus.kernel.Bound
import hk.nextbus.kernel.ErrorCode
import hk.nextbus.kernel.Eta
import hk.nextbus.kernel.EtaFailure
import hk.nextbus.kernel.I18nText
import hk.nextbus.kernel.LatLng
import hk.nextbus.kernel.OperatorId
import hk.nextbus.kernel.Route
import hk.nextbus.kernel.RouteDetail
import hk.nextbus.kernel.RouteDetailStop
import hk.nextbus.kernel.RouteRef
import hk.nextbus.kernel.Stop
import hk.nextbus.kernel.StopSource
import hk.nextbus.kernel.WireError
import kotlin.time.Instant

const val NOW = 1_800_000_000_000L

fun text(s: String) = I18nText(s, s, s)

fun iso(minutes: Int, from: Long = NOW) = Instant.fromEpochMilliseconds(from + minutes * 60_000L).toString()

fun failure(poleId: String) =
    EtaFailure(poleId, WireError(ErrorCode.UPSTREAM_TIMEOUT, "", retryable = true))

fun eta(poleId: String, vararg minutes: Int, routeId: String = "KMB:1:outbound:1", from: Long = NOW) = Eta(
    routeId = routeId,
    stopId = poleId,
    operator = OperatorId.KMB,
    routeNo = "1",
    bound = Bound.OUTBOUND,
    arrivals = minutes.map { iso(it, from) },
    dataTimestamp = iso(0, from),
    observedAt = iso(0, from),
)

/** Stops about 330 m apart on a line north, named by [poleIds]. */
fun route(id: String, poleIds: List<String>, reverse: String? = null, east: Double = 114.17) = RouteDetail(
    route = Route(id, OperatorId.KMB, "1", Bound.OUTBOUND, "1", null, text("A"), text("B")),
    stops = poleIds.mapIndexed { i, pole ->
        val at = LatLng(22.3 + i * 0.003, east)
        RouteDetailStop(i + 1, Stop(pole, listOf(pole), text(pole), at, listOf(StopSource(OperatorId.KMB, pole))))
    },
    reverse = reverse?.let { RouteRef(it, text("B"), text("A")) },
)

/** One reading per stop, in order; null is a stop with no bus. */
fun RouteDetail.round(
    vararg minutes: Int?,
    failed: Set<String> = emptySet(),
    pending: Set<String> = emptySet(),
    from: Long = NOW,
) = LiveRoute(
    routeId = route.id,
    etas = stops.zip(minutes.toList()).mapNotNull { (stop, due) ->
        due?.let { stop.seq to eta(stop.stop.id, it, routeId = route.id, from = from) }
    }.toMap(),
    failed = failed.map(::failure),
    pending = pending,
)
