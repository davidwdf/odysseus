// The time axis on Stop detail: what is leaving soon, from any pole.
package hk.nextbus.kernel

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

const val AXIS_WINDOW_MIN = 10

/** Fewer buses than this is a list, not an axis. */
const val AXIS_MIN_DEPARTURES = 3

private const val AXIS_TICK_EVERY_MIN = 2

/** Of the axis's height, in thousandths: shared equally by the buses, so two never overlap. */
private const val AXIS_PACKED = 780

/** A gap drawn wider than this, in thousandths of the clock's own spacing, is marked as stretched. */
private const val AXIS_STRETCH_FACTOR = 1350

/** One line at one pole. [arrivalIso] is absent where nothing is on its way. */
@Serializable
data class DepartureInput(
    val routeId: String,
    val stopId: String,
    val operator: OperatorId,
    val routeNo: String,
    val destination: String,
    /** The code on the pole, where the place has more than one. */
    val kerb: String? = null,
    val arrivalIso: String? = null,
    val saved: Boolean? = null,
)

/** [at] is where it goes, in thousandths from the top. [seconds] is what placed it: never show it. */
@Serializable
data class DepartureToken(
    val routeId: String,
    val stopId: String,
    val operator: OperatorId,
    val routeNo: String,
    val destination: String,
    val kerb: String? = null,
    val arrivalIso: String,
    val saved: Boolean? = null,
    val seconds: Long,
    val label: EtaLabelParts,
    val urgency: EtaUrgency,
    val at: Int,
)

@Serializable
enum class TickKind {
    @SerialName("due") DUE,
    @SerialName("minute") MINUTE,
}

/** [stretched] is about the gap above the mark: it is drawn longer than the time it stands for. */
@Serializable
data class DepartureTick(val kind: TickKind, val minute: Int, val at: Int, val stretched: Boolean)

@Serializable
data class DepartureAxis(
    val windowMin: Int,
    val ticks: List<DepartureTick>,
    val stretched: Boolean,
    val tokens: List<DepartureToken>,
)

/** Soonest first. Null when too little is leaving inside the window. */
fun departureAxis(
    rows: List<DepartureInput>,
    now: Long,
    locale: Locale,
    windowMin: Int = AXIS_WINDOW_MIN,
): DepartureAxis? {
    val windowSec = windowMin * 60L
    val placed = rows.mapNotNull { row ->
        val eta = etaView(row.arrivalIso ?: return@mapNotNull null, now)
        if (eta.hasDeparted || eta.seconds > windowSec) null else row to eta.seconds.coerceAtLeast(0)
    }.sortedBy { it.second }
    if (placed.size < AXIS_MIN_DEPARTURES) return null

    // Every bus gets an equal slot above it, even two due in the same second, and what is left over follows
    // the clock. A bus at the top has nothing above it.
    val lead = if (placed.first().second > 0) 1 else 0
    val beats = List(lead) { 0L } + placed.map { it.second } + windowSec
    val slotted = placed.size - 1 + lead
    val slot = AXIS_PACKED.toDouble() / slotted
    val free = 1000 - slot * slotted
    val at = (1..beats.lastIndex).runningFold(0.0) { held, i ->
        // Summed in the corpus's order: a position can land on exactly half.
        held + ((if (i - lead < placed.size) slot else 0.0) + free * (beats[i] - beats[i - 1]) / windowSec)
    }
    fun positionOf(seconds: Long): Int {
        val i = (1..beats.lastIndex).first { seconds <= beats[it] }
        val (from, to) = beats[i - 1] to beats[i]
        return jsRound(at[i - 1] + (seconds - from).toDouble() / (to - from) * (at[i] - at[i - 1])).toInt()
    }

    val threshold = 1000.0 / windowSec * AXIS_STRETCH_FACTOR / 1000
    // The window's end is marked even where the step misses it.
    val minutes = (AXIS_TICK_EVERY_MIN..windowMin step AXIS_TICK_EVERY_MIN).toSet() + windowMin
    val ticks = minutes.runningFold(DepartureTick(TickKind.DUE, 0, 0, false)) { above, minute ->
        val here = positionOf(minute * 60L)
        val perSecond = (here - above.at).toDouble() / ((minute - above.minute) * 60)
        DepartureTick(TickKind.MINUTE, minute, here, stretched = perSecond > threshold)
    }
    return DepartureAxis(
        windowMin = windowMin,
        ticks = ticks,
        stretched = ticks.any { it.stretched },
        tokens = placed.mapIndexed { i, (row, seconds) ->
            val arrival = row.arrivalIso!!
            DepartureToken(
                routeId = row.routeId,
                stopId = row.stopId,
                operator = row.operator,
                routeNo = row.routeNo,
                destination = row.destination,
                kerb = row.kerb,
                arrivalIso = arrival,
                saved = row.saved,
                seconds = seconds,
                label = etaLabelParts(arrival, now, locale),
                urgency = etaUrgency(arrival, now),
                at = jsRound(at[i + lead]).toInt(),
            )
        },
    )
}
