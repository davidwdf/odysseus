// Operator boards → canonical readings. The rules are packages/data-normalize's (kmb, citybus, gmb,
// normalize) and the stamping in apps/edge/src/stop-route.ts.
package hk.nextbus.data

import hk.nextbus.kernel.Bound
import hk.nextbus.kernel.CitybusCall
import hk.nextbus.kernel.Eta
import hk.nextbus.kernel.I18nText
import hk.nextbus.kernel.KernelJson
import hk.nextbus.kernel.Locale
import hk.nextbus.kernel.OperatorId
import hk.nextbus.kernel.Route
import hk.nextbus.kernel.RouteDetail
import hk.nextbus.kernel.RouteDetailStop
import hk.nextbus.kernel.citybusBound
import hk.nextbus.kernel.classifyRemark
import hk.nextbus.kernel.dedupeEtas
import kotlin.math.abs
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonPrimitive

/** Where the operators publish. Tests point these at a local server. */
internal data class Endpoints(
    val kmb: String = "https://data.etabus.gov.hk",
    val citybus: String = "https://rt.data.gov.hk",
    val gmb: String = "https://data.etagmb.gov.hk",
) {
    /** One call answers for every route at the pole, whichever operator it is. */
    fun stopBoard(operator: OperatorId, stopId: String, locale: Locale): String = when (operator) {
        OperatorId.CTB -> "$citybus/v1/transport/batch/stop-eta/CTB/$stopId?lang=${citybusLang(locale)}"
        OperatorId.GMB -> "$gmb/eta/stop/$stopId"
        else -> "$kmb/v1/transport/kmb/stop-eta/$stopId"
    }

    /** Every stop of a KMB route, both directions, in one call. No other operator has this. */
    fun kmbRouteBoard(routeNo: String, serviceType: String): String =
        "$kmb/v1/transport/kmb/route-eta/$routeNo/$serviceType"
}

private fun citybusLang(locale: Locale) = when (locale) {
    Locale.ZH_HANT -> "zh-hant"
    Locale.ZH_HANS -> "zh-hans"
    else -> "en"
}

/** A pole to ask, with the lines of the place it stands in. */
internal class Board(
    val poleId: String,
    val operator: OperatorId,
    val operatorStopId: String,
    val lines: List<Line>,
)

/** A route calling at one pole of a place. */
internal class Line(
    val poleId: String,
    val fare: String?,
    val routeId: String,
    val operator: OperatorId,
    val routeNo: String,
    val bound: Bound,
    val serviceType: String,
    val operatorRouteId: String?,
    val destination: I18nText,
    /** Where in the route's stop list this pole comes; twice for some circulars. */
    val seqs: List<Int>,
    /** The list starts and ends at one pole. */
    val loop: Boolean,
)

/** One route-direction's arrivals at one call, still in the operator's terms. */
internal data class BoardRow(
    val operator: OperatorId,
    /** Null for a minibus, whose board names only [operatorRouteId]. */
    val routeNo: String?,
    val bound: Bound,
    val serviceType: String,
    val operatorRouteId: String?,
    /** Where along the route, as the operator counts it. Tells a circular's two calls apart. */
    val seq: Int,
    val arrivals: List<String>,
    val remark: I18nText?,
    val dataTimestamp: String,
)

internal fun parseBoard(operator: OperatorId, body: String): List<BoardRow> = when (operator) {
    OperatorId.CTB -> parseCitybus(body)
    OperatorId.GMB -> parseGmb(body)
    else -> parseKmb(body)
}

/** The board's readings, each stamped with the pole that was asked. */
internal fun Board.readings(rows: List<BoardRow>, observedAt: String): List<Eta> {
    // A stop board is about the pole, so two calls there are one reading. The edge leaves a minibus's
    // two calls to `dedupeEtas`, which keeps the sooner.
    val lines = rows
        .map { if (operator == OperatorId.CTB) it.copy(bound = boundHere(it)) else it }
        .groupBy { listOf(it.operator, it.routeNo, it.bound, it.serviceType, it.operatorRouteId) }
        .values.flatMap { calls -> if (operator == OperatorId.GMB) calls else listOf(calls.merged()) }
    return dedupeEtas(
        lines.filter { it.arrivals.isNotEmpty() }.mapNotNull { reading(it, observedAt) },
    )
}

private fun Board.boundHere(row: BoardRow): Bound = citybusBound(
    lines.filter { it.poleId == poleId && it.operator == operator && it.routeNo == row.routeNo }
        .flatMap { line -> line.seqs.map { CitybusCall(line.bound, it, line.loop) } },
    row.bound,
    row.seq,
)

/**
 * This route's readings off one of its poles, by stop `seq`.
 *
 * Citybus has no service types and counts the stops of whichever variant is running, so its rows go to
 * the nearest call rather than an exact one. It also turns a loop from "O" to "I" halfway round while
 * counting straight on, so on a loop the count decides and the direction is ignored.
 */
internal fun RouteDetail.readingsAt(
    poleId: String,
    rows: List<BoardRow>,
    observedAt: String,
): Map<Int, Eta> {
    val calls = stops.filter { it.stop.id == poleId }
    val loop = route.operator == OperatorId.CTB && stops.first().stop.id == stops.last().stop.id
    return rows
        .filter { it.arrivals.isNotEmpty() && (loop || it.bound == route.bound) }
        .filter {
            if (it.operatorRouteId != null) it.operatorRouteId == route.operatorRouteId
            else it.routeNo == route.routeNo
        }
        .groupBy { row -> calls.minBy { abs(it.seq - row.seq) } }
        .entries.associate { (call, mine) -> call.seq to route.reading(call, mine.merged(), observedAt) }
}

/** This route's readings off its own `route-eta` feed, by stop `seq`. */
internal fun RouteDetail.readingsAlong(rows: List<BoardRow>, observedAt: String): Map<Int, Eta> {
    val bySeq = rows
        .filter {
            it.arrivals.isNotEmpty() && it.bound == route.bound && it.serviceType == route.serviceType
        }
        .associateBy { it.seq }
    return stops.mapNotNull { stop ->
        bySeq[stop.seq]?.let { stop.seq to route.reading(stop, it, observedAt) }
    }.toMap()
}

private fun Route.reading(call: RouteDetailStop, row: BoardRow, observedAt: String) = Eta(
    routeId = id,
    stopId = call.stop.id,
    operator = operator,
    routeNo = routeNo,
    bound = bound,
    arrivals = row.arrivals,
    destination = destination,
    fare = call.fare,
    remark = row.remark,
    remarkKind = row.remark?.let(::classifyRemark),
    dataTimestamp = row.dataTimestamp,
    observedAt = observedAt,
)

private fun List<BoardRow>.merged(): BoardRow =
    soonest { it.arrivals.firstOrNull() }.copy(arrivals = flatMap { it.arrivals }.sorted())

/** The one that comes first. Its remark is the one to show; a slot with no time says nothing of it. */
private fun <T> List<T>.soonest(eta: (T) -> String?): T =
    filterNot { eta(it).isNullOrEmpty() }.minByOrNull { eta(it)!! } ?: first()

private fun Board.reading(row: BoardRow, observedAt: String): Eta? {
    // This pole's own rows first, then the rest of the place: a board can publish a variant the static
    // data lists only at the pole next to it.
    val known = lines.sortedBy { it.poleId != poleId }
    val exact = known.firstOrNull {
        if (row.operatorRouteId != null) {
            it.operatorRouteId == row.operatorRouteId && it.bound == row.bound
        } else {
            it.runs(row) && it.serviceType == row.serviceType
        }
    }
    // A minibus board carries no number, so a route the place does not list cannot be named.
    val routeNo = row.routeNo ?: exact?.routeNo ?: return null
    return Eta(
        // An unlisted KMB or Citybus variant is still a real bus; name it as the dataset would.
        routeId = exact?.routeId ?: "${row.operator}:$routeNo:${row.bound}:${row.serviceType}",
        stopId = poleId,
        operator = row.operator,
        routeNo = routeNo,
        bound = row.bound,
        arrivals = row.arrivals,
        destination = (exact ?: lines.firstOrNull { it.poleId == poleId && it.runs(row) })?.destination,
        fare = exact?.takeIf { it.poleId == poleId }?.fare,
        remark = row.remark,
        remarkKind = row.remark?.let(::classifyRemark),
        dataTimestamp = row.dataTimestamp,
        observedAt = observedAt,
    )
}

private fun Line.runs(row: BoardRow) =
    operator == row.operator && routeNo == row.routeNo && bound == row.bound

@Serializable
private data class KmbBoard(
    @SerialName("generated_timestamp") val generated: String,
    val data: List<KmbRow>,
)

@Serializable
private data class KmbRow(
    val co: String,
    val route: String,
    val dir: String,
    /** Published as a number or a string. */
    @SerialName("service_type") val serviceType: JsonPrimitive,
    val seq: Int,
    val eta: String?,
    @SerialName("rmk_en") val remarkEn: String? = null,
    @SerialName("rmk_tc") val remarkTc: String? = null,
    @SerialName("rmk_sc") val remarkSc: String? = null,
    @SerialName("data_timestamp") val dataTimestamp: String? = null,
)

private fun parseKmb(body: String): List<BoardRow> {
    val board = KernelJson.decodeFromString<KmbBoard>(body)
    fun operatorOf(row: KmbRow) = if (row.co == "LWB") OperatorId.LWB else OperatorId.KMB
    return board.data
        .groupBy { listOf(operatorOf(it), it.route, boundOf(it.dir), it.serviceType.content, it.seq) }
        .values.map { rows ->
            val first = rows.first()
            BoardRow(
                operator = operatorOf(first),
                routeNo = first.route,
                bound = boundOf(first.dir),
                serviceType = first.serviceType.content,
                operatorRouteId = null,
                seq = first.seq,
                arrivals = cleanArrivals(rows.map { it.eta }),
                remark = rows.soonest { it.eta }.run { remarkOf(remarkEn, remarkTc, remarkSc) },
                dataTimestamp = first.dataTimestamp ?: board.generated,
            )
        }
}

@Serializable
private data class CitybusBoard(
    @SerialName("generated_timestamp") val generated: String,
    val data: List<CitybusRow>,
)

@Serializable
private data class CitybusRow(
    val route: String,
    val dir: String,
    val seq: Int,
    /** `""` where the slot is run by the other operator of a joint route. */
    val eta: String?,
    val rmk: String? = null,
    @SerialName("data_timestamp") val dataTimestamp: String? = null,
)

private fun parseCitybus(body: String): List<BoardRow> {
    val board = KernelJson.decodeFromString<CitybusBoard>(body)
    return board.data.groupBy { Triple(it.route, boundOf(it.dir), it.seq) }.values.map { rows ->
        val first = rows.first()
        BoardRow(
            operator = OperatorId.CTB,
            routeNo = first.route,
            bound = boundOf(first.dir),
            serviceType = "1",
            operatorRouteId = null,
            seq = first.seq,
            arrivals = cleanArrivals(rows.map { it.eta }),
            // The board answers in the one language it was asked for, so all three carry it.
            remark = rows.soonest { it.eta }.rmk.let { remarkOf(it, it, it) },
            dataTimestamp = first.dataTimestamp ?: board.generated,
        )
    }
}

@Serializable
private data class GmbBoard(
    @SerialName("generated_timestamp") val generated: String,
    val data: List<GmbRow>,
)

@Serializable
private data class GmbRow(
    @SerialName("route_id") val routeId: Long,
    @SerialName("route_seq") val routeSeq: Int,
    @SerialName("stop_seq") val stopSeq: Int,
    val enabled: Boolean,
    val eta: List<GmbArrival>? = null,
)

@Serializable
private data class GmbArrival(
    val timestamp: String,
    @SerialName("remarks_en") val remarkEn: String? = null,
    @SerialName("remarks_tc") val remarkTc: String? = null,
    @SerialName("remarks_sc") val remarkSc: String? = null,
)

private fun parseGmb(body: String): List<BoardRow> {
    val board = KernelJson.decodeFromString<GmbBoard>(body)
    return board.data.filter { it.enabled }.map { row ->
        val first = row.eta?.firstOrNull()
        BoardRow(
            operator = OperatorId.GMB,
            routeNo = null,
            bound = if (row.routeSeq == 2) Bound.INBOUND else Bound.OUTBOUND,
            serviceType = "1",
            operatorRouteId = row.routeId.toString(),
            seq = row.stopSeq,
            arrivals = cleanArrivals(row.eta.orEmpty().map { it.timestamp }),
            remark = remarkOf(first?.remarkEn, first?.remarkTc, first?.remarkSc),
            dataTimestamp = board.generated,
        )
    }
}

/** "I"/"O", occasionally spelled out. */
private fun boundOf(dir: String) =
    if (dir.trim().startsWith("I", ignoreCase = true)) Bound.INBOUND else Bound.OUTBOUND

/** All one fixed offset, so text order is time order. */
private fun cleanArrivals(arrivals: List<String?>): List<String> =
    arrivals.filterNot { it.isNullOrEmpty() }.filterNotNull().sorted()

private fun remarkOf(en: String?, tc: String?, sc: String?): I18nText? =
    I18nText(en.orEmpty(), tc.orEmpty(), sc.orEmpty()).takeIf { it != I18nText("", "", "") }
