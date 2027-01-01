package hk.nextbus.kernel.corpus

import hk.nextbus.kernel.*
import kotlinx.serialization.Serializable

@Serializable private data class IdArgs(val id: String)
@Serializable private data class KeyArgs(val key: String)
@Serializable private data class StopIdArgs(val operator: OperatorId, val rawId: String)
@Serializable private data class FavoriteArgs(val stopId: String, val routeId: String)

@Serializable
private data class RouteIdArgs(
    val operator: OperatorId,
    val routeNo: String,
    val bound: Bound,
    val variant: String,
)

val idsSpec = spec("ids") {
    group("parseStopId") { a: IdArgs -> parseStopId(a.id) }
    group("parseRouteId") { a: IdArgs -> parseRouteId(a.id) }
    group("parseFavoriteRouteKey") { a: IdArgs -> parseFavoriteRouteKey(a.id) }
    group("migrateStopId") { a: IdArgs -> migrateStopId(a.id) }
    group("expandLegacyFavoriteKey") { a: KeyArgs -> expandLegacyFavoriteKey(a.key) }
    group("formatStopId") { a: StopIdArgs -> formatStopId(a.operator, a.rawId) }
    group("formatRouteId") { a: RouteIdArgs ->
        formatRouteId(a.operator, a.routeNo, a.bound, a.variant)
    }
    group("formatFavoriteRouteKey") { a: FavoriteArgs ->
        formatFavoriteRouteKey(a.stopId, a.routeId)
    }
}

/** A row's `policy` may name only the knobs it is about; the rest are the defaults. */
fun ClientPolicy?.resolved(): ResolvedClientPolicy = resolveClientPolicy(this)

@Serializable
private data class ArrivalArgs(
    val arrivalIso: String? = null,
    val nowIso: String,
    val locale: Locale = Locale.EN,
    val dueUnderSec: Double = CLIENT_POLICY_DEFAULTS.dueUnderSec,
    val policy: ClientPolicy? = null,
)

@Serializable private data class ClockArgs(val arrivalIso: String)

@Serializable
private data class StaleArgs(
    val dataTimestamp: String,
    val nowIso: String,
    val staleAfterMs: Long = CLIENT_POLICY_DEFAULTS.staleAfterMs,
)

@Serializable
private data class ReadoutArgs(
    val eta: Eta,
    val locale: Locale,
    val nowIso: String,
    val policy: ClientPolicy? = null,
)

/** The corpus states only the fields a grouping rule reads. */
@Serializable
private data class EtaRow(
    val operator: OperatorId,
    val routeNo: String,
    val bound: Bound,
    val routeId: String = "",
    val stopId: String = "",
    val arrivals: List<String> = emptyList(),
    val destination: I18nText? = null,
) {
    fun toEta(dataTimestamp: String = "2026-07-27T12:00:00+08:00") = Eta(
        routeId = routeId,
        stopId = stopId,
        operator = operator,
        routeNo = routeNo,
        bound = bound,
        arrivals = arrivals,
        destination = destination,
        dataTimestamp = dataTimestamp,
        observedAt = "2026-07-27T04:00:00.000Z",
    )
}

@Serializable private data class RowsArgs(val etas: List<EtaRow>)
@Serializable private data class FareArgs(val fare: String)
@Serializable private data class FaresArgs(val fares: List<String?>)
@Serializable private data class FareRangeArgs(val range: FareRange)
@Serializable private data class AdultFareArgs(val adultFare: String)
@Serializable private data class JoyYouArgs(val routeNo: String? = null)
@Serializable private data class JourneyArgs(val min: Double, val locale: Locale)
@Serializable private data class HeadwayArgs(val headway: HeadwayRange, val locale: Locale)
@Serializable private data class FrequencyArgs(val service: RouteServiceSummary? = null, val locale: Locale)
@Serializable private data class HoursArgs(val hours: ServiceHours)

@Serializable
private data class RemarkArgs(
    val remark: I18nText? = null,
    val locale: Locale = Locale.EN,
    val servedKind: RemarkKind? = null,
)

@Serializable
private data class NoticeArgs(
    val lastUpdatedIso: String? = null,
    val now: Long,
    val online: Boolean,
    val trouble: FeedTrouble,
    val staleAfterMs: Long,
)

@Serializable private data class TimestampsArgs(val timestamps: List<String?>)
@Serializable private data class NearbyArgs(val stops: List<NearbyStop>)
@Serializable private data class PlacesArgs(val places: List<StopDetail>)

@Serializable private data class CitybusReading(val bound: Bound, val seq: Int)
@Serializable private data class CitybusArgs(val calls: List<CitybusCall>, val reading: CitybusReading)

val etaSpec = spec("eta") {
    group("etaView") { a: ArrivalArgs -> etaView(a.arrivalIso!!, at(a.nowIso), a.dueUnderSec) }
    group("formatRelative") { a: ArrivalArgs ->
        formatRelative(a.arrivalIso!!, at(a.nowIso), a.locale)
    }
    group("etaLabelParts") { a: ArrivalArgs ->
        etaLabelParts(a.arrivalIso!!, at(a.nowIso), a.locale, a.dueUnderSec)
    }
    group("etaUrgency") { a: ArrivalArgs ->
        etaUrgency(a.arrivalIso, at(a.nowIso), a.policy.resolved())
    }
    group("etaReadout") { a: ReadoutArgs ->
        etaReadout(a.eta, a.locale, at(a.nowIso), a.policy.resolved())
    }
    group("isStale") { a: StaleArgs ->
        val eta = EtaRow(OperatorId.KMB, "1", Bound.OUTBOUND).toEta(a.dataTimestamp)
        isStale(eta, at(a.nowIso), a.staleAfterMs)
    }
    group("formatClock") { a: ClockArgs -> formatClock(a.arrivalIso) }
    group("etaLineKey") { a: EtaRow -> etaLineKey(a.toEta()) }
    group("etaBoardingKey") { a: EtaRow -> etaBoardingKey(a.toEta()) }
    group("citybusBound") { a: CitybusArgs -> citybusBound(a.calls, a.reading.bound, a.reading.seq) }
    group("dedupeEtas") { a: RowsArgs -> dedupeEtas(a.etas.map { it.toEta() }).map { it.routeId } }
    group("formatFare") { a: FareArgs -> formatFare(a.fare) }
    group("fareRange") { a: FaresArgs -> fareRange(a.fares) }
    group("formatFareRange") { a: FareRangeArgs -> formatFareRange(a.range) }
    group("fareStages") { a: FaresArgs -> fareStages(a.fares) }
    group("estimateChildFare") { a: AdultFareArgs -> estimateChildFare(a.adultFare) }
    group("estimateElderlyFare") { a: AdultFareArgs -> estimateElderlyFare(a.adultFare) }
    group("joyYouEligible") { a: JoyYouArgs -> joyYouEligible(a.routeNo) }
    group("formatJourney") { a: JourneyArgs -> formatJourney(a.min, a.locale) }
    group("formatHeadway") { a: HeadwayArgs -> formatHeadway(a.headway, a.locale) }
    group("formatInterval") { a: HeadwayArgs -> formatInterval(a.headway, a.locale) }
    group("formatFrequency") { a: FrequencyArgs ->
        formatFrequency(a.service?.headway, a.service?.hours, a.locale)
    }
    group("formatServiceHours") { a: HoursArgs -> formatServiceHours(a.hours) }
    group("classifyRemark") { a: RemarkArgs -> classifyRemark(a.remark!!) }
    group("remarkView") { a: RemarkArgs -> remarkView(a.remark, a.locale, a.servedKind) }
    group("feedNotice") { a: NoticeArgs ->
        feedNotice(a.lastUpdatedIso, a.now, a.online, a.trouble, a.staleAfterMs)
    }
    group("newestBoard") { a: TimestampsArgs -> newestBoard(a.timestamps) }
    group("newestNearbyBoard") { a: NearbyArgs -> newestNearbyBoard(a.stops) }
    group("newestPlaceBoard") { a: PlacesArgs -> newestPlaceBoard(a.places) }
}

@Serializable private data class ReadingPairArgs(val a: Eta, val b: Eta)
@Serializable private data class FailurePairArgs(val a: List<EtaFailure>, val b: List<EtaFailure>)
@Serializable private data class FailureListsArgs(val lists: List<List<EtaFailure>>)
@Serializable private data class NarrowArgs(val etas: List<Eta>, val routeIds: List<String>? = null)

@Serializable
private data class RetainArgs(
    val prev: List<Eta>,
    val next: List<Eta>,
    val failedStopIds: List<String>,
)

@Serializable
private data class ApplyToStopArgs(
    val detail: StopDetail,
    val etas: List<Eta>,
    val failed: List<EtaFailure>? = null,
)

@Serializable
private data class ApplyToRouteArgs(
    val detail: RouteDetail,
    val etas: List<Eta>,
    val failed: List<EtaFailure>? = null,
)

@Serializable
private data class ApplyToNearbyArgs(
    val stops: List<NearbyStop>,
    val etas: List<Eta>,
    val failed: List<EtaFailure>? = null,
)

private fun <T> symmetric(a: T, b: T, same: (T, T) -> Boolean): Boolean =
    same(a, b).also { check(it == same(b, a)) { "the answer depends on the order" } }

val liveSpec = spec("live") {
    group("sameReading") { a: ReadingPairArgs -> symmetric(a.a, a.b, ::sameReading) }
    group("sameFailures") { a: FailurePairArgs -> symmetric(a.a, a.b, ::sameFailures) }
    group("unionFailures") { a: FailureListsArgs -> unionFailures(a.lists) }
    group("retainFailedPoles") { a: RetainArgs -> retainFailedPoles(a.prev, a.next, a.failedStopIds) }
    group("narrowEtasToRoutes") { a: NarrowArgs -> narrowEtasToRoutes(a.etas, a.routeIds) }
    group("applyLiveEtasToStopDetail") { a: ApplyToStopArgs ->
        applyLiveEtasToStopDetail(a.detail, a.etas, a.failed)
    }
    group("applyLiveEtasToRouteDetail") { a: ApplyToRouteArgs ->
        applyLiveEtasToRouteDetail(a.detail, a.etas, a.failed)
    }
    group("applyLiveEtasToNearby") { a: ApplyToNearbyArgs ->
        applyLiveEtasToNearby(a.stops, a.etas, a.failed)
    }
}
