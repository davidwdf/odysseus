package hk.nextbus.kernel.corpus

import hk.nextbus.kernel.*
import kotlinx.serialization.Serializable

@Serializable
private data class UpcomingArgs(
    val arrivals: List<String>? = null,
    val nowIso: String,
    val maxArrivals: Int = CLIENT_POLICY_DEFAULTS.maxArrivals,
)

@Serializable
private data class BusMarkersArgs(
    val markers: List<BusMarker>,
    val soonest: List<String?>,
    val nowIso: String,
)

@Serializable
private data class TerminusArgs(
    val stopNames: List<I18nText>,
    val route: RouteEnds? = null,
    val locale: Locale,
)

@Serializable
private data class DetailArgs(
    val detail: RouteDetail,
    val locale: Locale,
    /** Null in a fact sheet is a caller with no clock. */
    val now: String? = null,
    val arrivedFromStop: String? = null,
    val flipped: Boolean = false,
    val savedRouteKeys: List<String> = emptyList(),
    val policy: ClientPolicy? = null,
    val kind: RouteFactKey? = null,
) {
    fun view() = routeDetailView(
        detail,
        RouteDetailOptions(
            locale = locale,
            now = at(now ?: "2026-07-27T12:00:00+08:00"),
            labels = DETAIL_LABELS,
            policy = policy.resolved(),
            arrivedFromStop = arrivedFromStop,
            flipped = flipped,
            savedRouteKeys = savedRouteKeys,
        ),
    )
}

@Serializable
private data class BoardArgs(
    val report: EtaReport? = null,
    val poleId: String,
    val routeId: String,
    val now: String,
    val locale: Locale,
    val policy: ClientPolicy? = null,
)

@Serializable
private data class StopEtaArgs(
    val report: EtaReport? = null,
    val poleId: String,
    val routeId: String,
)

@Serializable private data class OperatorArgs(val operator: OperatorId)
@Serializable private data class StopFaresArgs(val fare: String? = null, val routeNo: String? = null)

private val DETAIL_LABELS = RouteDetailLabels(
    stopCount = { "$it stops" },
    holiday = "hol",
    circularVia = { "Circular via $it" },
    busApproaching = { "Bus approaching $it" },
    busAtStop = { "Bus at $it" },
)

private val FACT_LABELS = RouteFactLabels(
    stopCount = { "$it stops" },
    dayNames = listOf("Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat"),
    day = {
        when (it) {
            ServiceDayType.WEEKDAY -> "Mon – Fri"
            ServiceDayType.SATURDAY -> "Saturday"
            ServiceDayType.SUNDAY -> "Sunday & holidays"
            ServiceDayType.DAILY -> "Every day"
            else -> "Selected days"
        }
    },
)

val routeDetailSpec = spec("route-detail") {
    group("upcoming") { a: UpcomingArgs -> upcoming(a.arrivals, at(a.nowIso), a.maxArrivals) }
    group("visibleBusMarkers") { a: BusMarkersArgs ->
        visibleBusMarkers(a.markers, a.soonest, at(a.nowIso))
    }
    group("routeTerminusNames") { a: TerminusArgs ->
        routeTerminusNames(a.stopNames, a.route, a.locale)
    }
    group("routeDetailView", Matching(mapOf("distanceM" to 0.5))) { a: DetailArgs -> a.view() }
    group("routeFactSheet") { a: DetailArgs ->
        val opts = RouteFactSheetOptions(a.locale, FACT_LABELS, a.now?.let(::at))
        routeFactSheet(a.kind!!, a.view(), a.detail.route.service, opts)
    }
    group("routeStopBoard") { a: BoardArgs ->
        routeStopBoard(a.report, a.poleId, a.routeId, at(a.now), a.locale, a.policy.resolved())
    }
    group("routeStopEta") { a: StopEtaArgs -> routeStopEta(a.report, a.poleId, a.routeId) }
    group("routeVehicle") { a: OperatorArgs -> routeVehicle(a.operator) }
    group("stopFares") { a: StopFaresArgs -> stopFares(a.fare, a.routeNo) }
}

@Serializable
private data class ExpiredArgs(
    val watch: WatchRecord,
    val now: String,
    val ttlMs: Long? = null,
)

@Serializable
private data class WatchArgs(
    val watch: WatchRecord,
    val report: EtaReport? = null,
    val now: String,
    val locale: Locale,
    val online: Boolean,
    val trouble: FeedTrouble,
    val distanceM: Double? = null,
    val showing: WatchShowing? = null,
)

val watchSpec = spec("watch") {
    group("watchExpired") { a: ExpiredArgs -> watchExpired(a.watch, at(a.now), a.ttlMs ?: WATCH_TTL_MS) }
    group("watchView") { a: WatchArgs ->
        watchView(
            WatchViewInput(
                watch = a.watch,
                report = a.report,
                now = at(a.now),
                locale = a.locale,
                online = a.online,
                trouble = a.trouble,
                distanceM = a.distanceM,
                showing = a.showing,
            ),
        )
    }
}
