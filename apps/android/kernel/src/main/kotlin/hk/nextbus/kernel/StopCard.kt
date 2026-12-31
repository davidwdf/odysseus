// The compact card Nearby and Favourites both draw.
package hk.nextbus.kernel

import kotlin.math.max
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Whether the rider can walk to the stop before the bus: with time to spare, or only by leaving now. */
@Serializable
enum class CatchBand {
    @SerialName("comfortable") COMFORTABLE,
    @SerialName("tight") TIGHT,
}

/** One line at a stop. [headline] is the destination, or the remark when there is none. */
@Serializable
data class StopCardRow(
    val routeId: String,
    val stopId: String,
    val operator: OperatorId,
    val routeNo: String,
    val headline: String? = null,
    val remark: RemarkView? = null,
    val label: EtaLabelParts,
    val urgency: EtaUrgency,
    val stale: Boolean,
    val saved: Boolean? = null,
    /** The saved key a saved row came from. A minibus row may show a variant other than the one saved. */
    val favourite: String? = null,
    /** Only on Home, and only when the bus can be caught. */
    val catch: CatchBand? = null,
    /** Its hashtags. Only on Home, and only where there are some. */
    val tags: List<String>? = null,
)

/** [remaining] is how many lines are not shown; [incomplete] means some pole did not answer. */
@Serializable
data class StopCardView(
    val stopId: String,
    val name: StopCodeSplit,
    val caption: String,
    val bearingDeg: Double? = null,
    val rows: List<StopCardRow>,
    val remaining: Int,
    val incomplete: Boolean,
)

@Serializable
data class StopCardInput(
    val stop: Stop,
    val distanceM: Double? = null,
    val etas: List<Eta>,
    val routeCount: Int? = null,
    val failed: List<EtaFailure>? = null,
)

/** [now] is epoch milliseconds. */
data class StopCardOptions(
    val locale: Locale,
    val now: Long,
    val policy: ResolvedClientPolicy = CLIENT_POLICY_DEFAULTS,
)

/** Expects [StopCardInput.etas] soonest first. */
fun stopCardView(input: StopCardInput, opts: StopCardOptions): StopCardView {
    val lines = input.etas.distinctBy { etaLineKey(it) }
    val shown = lines.take(opts.policy.maxRows)
    return StopCardView(
        stopId = input.stop.id,
        name = displayName(input.stop.name[opts.locale]),
        caption = stopCardCaption(input.distanceM, input.stop.bearingDeg, opts.locale),
        bearingDeg = input.stop.bearingDeg,
        rows = shown.map { stopCardRow(it, opts) },
        remaining = max(0, (input.routeCount ?: lines.size) - shown.size),
        incomplete = !input.failed.isNullOrEmpty(),
    )
}

/** Splits off the pole code, then softens the capitals. */
fun displayName(name: String): StopCodeSplit =
    splitStopCode(name).let { it.copy(label = titleCaseName(it.label)) }

fun stopCardCaption(distanceM: Double?, bearingDeg: Double?, locale: Locale): String =
    listOfNotNull(
        bearingDeg?.let { formatBearing(it, locale) },
        distanceM?.let { "${formatDistance(it)} · ${formatWalk(it, locale)}" },
    ).joinToString("  ·  ")

private fun stopCardRow(eta: Eta, opts: StopCardOptions): StopCardRow = cardRow(
    routeId = eta.routeId,
    stopId = eta.stopId,
    operator = eta.operator,
    routeNo = eta.routeNo,
    destination = eta.destination?.get(opts.locale),
    remark = remarkView(eta.remark, opts.locale, eta.remarkKind),
    readout = etaReadout(eta, opts.locale, opts.now, opts.policy),
)

internal fun cardRow(
    routeId: String,
    stopId: String,
    operator: OperatorId,
    routeNo: String,
    destination: String?,
    remark: RemarkView?,
    readout: EtaReadout,
): StopCardRow {
    val hasDestination = !destination.isNullOrEmpty()
    return StopCardRow(
        routeId = routeId,
        stopId = stopId,
        operator = operator,
        routeNo = routeNo,
        headline = if (hasDestination) titleCaseName(destination) else remark?.text,
        remark = remark.takeIf { hasDestination },
        label = readout.label,
        urgency = readout.urgency,
        stale = readout.stale,
    )
}

/** Nearest first. */
fun nearbyView(stops: List<NearbyStop>, opts: StopCardOptions): List<StopCardView> =
    stops.sortedBy { it.distanceM }.map {
        stopCardView(StopCardInput(it.stop, it.distanceM, it.etas, it.routeCount, it.failed), opts)
    }
