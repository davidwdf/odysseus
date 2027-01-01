// The canonical model, matching packages/contract/src/wire. Decode with `KernelJson`.
//
// The wire's open enums are value classes, not `enum class`, so a member added by a server or an
// operator decodes and keeps its raw spelling. Every `when` over one therefore needs an `else`.
package hk.nextbus.kernel

import kotlin.jvm.JvmInline
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.DoubleArraySerializer
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json

/** Objects on the wire are open: an unknown field is ignored, never an error. */
val KernelJson: Json = Json { ignoreUnknownKeys = true }

@JvmInline
@Serializable
value class Locale(val tag: String) {
    override fun toString(): String = tag

    companion object {
        val EN = Locale("en")
        val ZH_HANT = Locale("zh-Hant")
        val ZH_HANS = Locale("zh-Hans")
    }
}

@JvmInline
@Serializable
value class OperatorId(val code: String) {
    override fun toString(): String = code

    companion object {
        val KMB = OperatorId("KMB")
        val LWB = OperatorId("LWB")
        val CTB = OperatorId("CTB")
        val GMB = OperatorId("GMB")
    }
}

@JvmInline
@Serializable
value class Bound(val value: String) {
    override fun toString(): String = value

    companion object {
        val INBOUND = Bound("inbound")
        val OUTBOUND = Bound("outbound")
    }
}

@JvmInline
@Serializable
value class GmbRegion(val code: String) {
    override fun toString(): String = code

    companion object {
        val HKI = GmbRegion("HKI")
        val KLN = GmbRegion("KLN")
        val NT = GmbRegion("NT")
    }
}

@JvmInline
@Serializable
value class RemarkKind(val value: String) {
    override fun toString(): String = value

    companion object {
        val SCHEDULED = RemarkKind("scheduled")
        val LAST_BUS = RemarkKind("lastBus")
        val INFO = RemarkKind("info")
    }
}

@JvmInline
@Serializable
value class ServiceDayType(val value: String) {
    override fun toString(): String = value

    companion object {
        val WEEKDAY = ServiceDayType("weekday")
        val SATURDAY = ServiceDayType("saturday")
        val SUNDAY = ServiceDayType("sunday")
        val DAILY = ServiceDayType("daily")
        val OTHER = ServiceDayType("other")
    }
}

@JvmInline
@Serializable
value class ErrorCode(val value: String) {
    override fun toString(): String = value

    companion object {
        val BAD_REQUEST = ErrorCode("bad_request")
        val NOT_FOUND = ErrorCode("not_found")
        val INTERNAL = ErrorCode("internal")
        val UPSTREAM_UNAVAILABLE = ErrorCode("upstream_unavailable")
        val UPSTREAM_TIMEOUT = ErrorCode("upstream_timeout")
    }
}

/** Whether a route's per-stop ETAs are a complete answer. The wire leaves it out when they are. */
@JvmInline
@Serializable
value class LiveArrivals(val value: String) {
    override fun toString(): String = value

    companion object {
        /** Only ever in a view: the wire says nothing instead. */
        val ANSWERED = LiveArrivals("answered")
        val UNAVAILABLE = LiveArrivals("unavailable")
        val PER_STOP_ONLY = LiveArrivals("perStopOnly")
    }
}

@JvmInline
@Serializable
value class RoutePathMatch(val value: String) {
    override fun toString(): String = value

    companion object {
        val GTFS_ID = RoutePathMatch("gtfsId")
        val ROUTE_NUMBER = RoutePathMatch("routeNumber")
    }
}

@Serializable
data class I18nText(
    val en: String,
    @SerialName("zh-Hant") val zhHant: String,
    @SerialName("zh-Hans") val zhHans: String,
) {
    /** TypeScript's `text[locale]`; an unknown locale reads English. */
    operator fun get(locale: Locale): String = when (locale) {
        Locale.ZH_HANT -> zhHant
        Locale.ZH_HANS -> zhHans
        else -> en
    }
}

@Serializable
data class LatLng(val lat: Double, val lng: Double)

/** One path vertex, `[lng, lat]` on the wire. */
@Serializable(with = PathPointSerializer::class)
data class PathPoint(val lng: Double, val lat: Double)

internal object PathPointSerializer : KSerializer<PathPoint> {
    private val pair = DoubleArraySerializer()
    override val descriptor: SerialDescriptor =
        SerialDescriptor("hk.nextbus.kernel.PathPoint", pair.descriptor)

    override fun serialize(encoder: Encoder, value: PathPoint) =
        encoder.encodeSerializableValue(pair, doubleArrayOf(value.lng, value.lat))

    override fun deserialize(decoder: Decoder): PathPoint {
        val point = decoder.decodeSerializableValue(pair)
        require(point.size == 2) { "a path point is [lng, lat], got ${point.size} numbers" }
        return PathPoint(point[0], point[1])
    }
}

// Stops

@Serializable
data class StopSource(val operator: OperatorId, val operatorStopId: String)

@Serializable
data class Stop(
    val id: String,
    /** Every pole this place answers for, folded ones included. */
    val poleIds: List<String>,
    val name: I18nText,
    val location: LatLng,
    val sources: List<StopSource>,
    val bearingDeg: Double? = null,
)

// Routes

/** `"HH:mm"` strings here may exceed 24: `"25:35"` is 01:35 the next day. */
@Serializable
data class FreqBand(val start: String, val end: String, val headwayMin: Int)

@Serializable
data class FreqPattern(
    val dayType: ServiceDayType,
    val days: List<Boolean>,
    val bands: List<FreqBand>,
    val first: String,
    val last: String,
)

@Serializable
data class HeadwayRange(val min: Int, val max: Int)

@Serializable
data class ServiceHours(val start: String, val end: String)

/** Fares are decimal strings: display verbatim, never as a Double. */
@Serializable
data class RouteServiceSummary(
    val fareFull: String? = null,
    val fareFullHoliday: String? = null,
    val journeyMin: Double? = null,
    val headway: HeadwayRange? = null,
    val hours: ServiceHours? = null,
    val runs: List<ServiceRun>? = null,
)

/**
 * When a route sets off from its first stop: minutes after midnight, past 1440 for the next day.
 * [days] is Sunday to Saturday, `1` where it runs. A public holiday counts as a Sunday.
 */
@Serializable
data class ServiceRun(val days: String, val from: Int, val to: Int)

/** The summary plus `patterns`; served with a route, never with a stop. */
@Serializable
data class RouteServiceInfo(
    val fareFull: String? = null,
    val fareFullHoliday: String? = null,
    val journeyMin: Double? = null,
    val headway: HeadwayRange? = null,
    val hours: ServiceHours? = null,
    val runs: List<ServiceRun>? = null,
    val patterns: List<FreqPattern>? = null,
)

/** `id` is opaque. Nothing may split it; what it used to encode is in the fields. */
@Serializable
data class Route(
    val id: String,
    val operator: OperatorId,
    val routeNo: String,
    val bound: Bound,
    val serviceType: String,
    val operatorRouteId: String? = null,
    val origin: I18nText,
    val destination: I18nText,
    val service: RouteServiceInfo? = null,
)

/** A route as a stop response carries it. */
@Serializable
data class RouteSummary(
    val id: String,
    val operator: OperatorId,
    val routeNo: String,
    val bound: Bound,
    val serviceType: String,
    val operatorRouteId: String? = null,
    val origin: I18nText,
    val destination: I18nText,
    val service: RouteServiceSummary? = null,
)

@Serializable
data class RouteRef(val id: String, val origin: I18nText, val destination: I18nText)

// Live times

@Serializable
data class WireError(val code: ErrorCode, val message: String, val retryable: Boolean)

/** A pole whose board did not answer. Its buses have not departed; we could not ask. */
@Serializable
data class EtaFailure(val stopId: String, val error: WireError)

@Serializable
data class Eta(
    val routeId: String,
    /** The pole whose board this came off, never a place. */
    val stopId: String,
    val operator: OperatorId,
    val routeNo: String,
    val bound: Bound,
    /** ISO-8601 at +08:00, soonest first. */
    val arrivals: List<String>,
    val destination: I18nText? = null,
    val fare: String? = null,
    val remark: I18nText? = null,
    /** Absent when there is no remark. Never default it. */
    val remarkKind: RemarkKind? = null,
    /** The operator's clock, and the one to judge staleness by. */
    val dataTimestamp: String,
    /** When we fetched it, in UTC. */
    val observedAt: String,
)

@Serializable
data class EtaReport(val etas: List<Eta>, val failed: List<EtaFailure>? = null)

/** When `error` is present, `etas` is empty and means nothing. */
@Serializable
data class EtaBatchEntry(
    val id: String,
    val etas: List<Eta>,
    val failed: List<EtaFailure>? = null,
    val error: WireError? = null,
)

@Serializable
data class EtaBatch(val reports: List<EtaBatchEntry>)

// Screens

@Serializable
data class NearbyStop(
    val stop: Stop,
    val distanceM: Double,
    val etas: List<Eta>,
    val routeCount: Int,
    val failed: List<EtaFailure>? = null,
)

/** One line at a place, once however many poles it boards at. */
@Serializable
data class BoardLine(
    val routeId: String,
    val stopId: String,
    val operator: OperatorId,
    val routeNo: String,
)

/** A [NearbyStop] with every line at the place, when the source knows them. */
@Serializable
data class BoardPlace(
    val stop: Stop,
    val distanceM: Double,
    val etas: List<Eta>,
    val routeCount: Int,
    val failed: List<EtaFailure>? = null,
    val lines: List<BoardLine>? = null,
)

@Serializable
data class StopDetailRoute(
    val route: RouteSummary,
    val eta: Eta? = null,
    val fare: String? = null,
    /** The pole it departs from; half of a favourite's key, so never re-base it. */
    val stopId: String,
)

@Serializable
data class StopMember(
    val id: String,
    val operator: OperatorId,
    val operatorStopId: String,
    val name: I18nText,
    val location: LatLng,
    val aliasIds: List<String>? = null,
)

@Serializable
data class StopDetail(
    val stop: Stop,
    val routes: List<StopDetailRoute>,
    val members: List<StopMember>,
    val failed: List<EtaFailure>? = null,
    /** Public holidays, `YYYY-MM-DD`, for reading `service.runs`. */
    val holidays: List<String>? = null,
)

@Serializable
data class RouteDetailStop(
    val seq: Int,
    val stop: Stop,
    val eta: Eta? = null,
    val fare: String? = null,
)

@Serializable
data class RouteDetail(
    val route: Route,
    val stops: List<RouteDetailStop>,
    val liveArrivals: LiveArrivals? = null,
    val reverse: RouteRef? = null,
    val failed: List<EtaFailure>? = null,
    /** Public holidays, `YYYY-MM-DD`, for reading `service.patterns`. */
    val holidays: List<String>? = null,
)

@Serializable
data class RoutePath(
    val routeId: String,
    val available: Boolean,
    val path: List<PathPoint>,
    val fitMetres: Double? = null,
    val matchedBy: RoutePathMatch? = null,
    val reversed: Boolean? = null,
    val source: String,
    val attribution: String,
)

// Search

@Serializable
data class RouteLite(
    val id: String,
    val operator: OperatorId,
    val routeNo: String,
    val bound: Bound,
    val origin: I18nText,
    val destination: I18nText,
    val region: GmbRegion? = null,
    val sortKey: String? = null,
)

@Serializable
data class StopLite(
    val id: String,
    val name: I18nText,
    val lat: Double,
    val lng: Double,
    val operators: List<OperatorId>,
    /** What the other poles here are called, where that differs from [name]. */
    val otherNames: List<I18nText>? = null,
)

@Serializable
data class SearchIndex(
    val version: String,
    val routes: List<RouteLite>,
    val stops: List<StopLite>,
)

// Policy

/** Advice from the server; every field may be missing. See `resolveClientPolicy`. */
@Serializable
data class ClientPolicy(
    val dueUnderSec: Double? = null,
    val warnUnderSec: Double? = null,
    val staleAfterMs: Double? = null,
    val refreshAfterMs: Double? = null,
    val maxArrivals: Double? = null,
    val maxRows: Double? = null,
)

@Serializable
data class ResolvedClientPolicy(
    val dueUnderSec: Double,
    val warnUnderSec: Double,
    val staleAfterMs: Long,
    val refreshAfterMs: Long,
    val maxArrivals: Int,
    val maxRows: Int,
)
