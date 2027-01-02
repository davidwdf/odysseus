// Watching one route at one pole until it comes.
package hk.nextbus.kernel

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

const val WATCH_TTL_MS = 90 * 60 * 1000L

/** What is saved about a watch, with its own words so it reads without a network. */
@Serializable
data class WatchRecord(
    val poleId: String,
    val routeId: String,
    val routeNo: String,
    val operator: OperatorId,
    val stop: I18nText,
    val destination: I18nText,
    val stand: I18nText? = null,
    val startedIso: String,
    val touchedIso: String,
)

fun watchExpired(watch: WatchRecord, now: Long, ttlMs: Long = WATCH_TTL_MS): Boolean =
    epochMs(watch.touchedIso)?.let { now - it > ttlMs } ?: true

@Serializable
sealed interface WatchReadout {
    @Serializable
    @SerialName("pending")
    data object Pending : WatchReadout

    @Serializable
    @SerialName("reading")
    data class Reading(val lead: RouteStopArrival, val rest: List<RouteStopArrival>) : WatchReadout

    @Serializable
    @SerialName("unavailable")
    data object Unavailable : WatchReadout

    @Serializable
    @SerialName("noService")
    data object NoService : WatchReadout
}

@Serializable
enum class WatchSubLineKind {
    @SerialName("destination") DESTINATION,
    @SerialName("offline") OFFLINE,
    @SerialName("unavailable") UNAVAILABLE,
    @SerialName("noService") NO_SERVICE,
    @SerialName("scheduled") SCHEDULED,
}

@Serializable
enum class WatchTone {
    @SerialName("warn") WARN,
    @SerialName("muted") MUTED,
}

@Serializable
data class WatchSubLine(val kind: WatchSubLineKind, val tone: WatchTone)

@Serializable
data class WatchLeave(val walkMin: Int, val leaveInMin: Long)

@Serializable
data class WatchView(
    val routeNo: String,
    val operator: OperatorId,
    val stop: StopCodeSplit,
    val destination: String,
    val stand: String? = null,
    val readout: WatchReadout,
    val subLine: WatchSubLine,
    val arrivals: List<RouteStopArrival>,
    val notice: FeedNotice,
    /** Null when it is too late to walk there, or we do not know how far it is. */
    val leave: WatchLeave? = null,
    val lastUpdatedIso: String? = null,
    /** The screen on view already shows this watch. */
    val redundant: Boolean,
)

@Serializable
data class WatchShowing(val poleId: String? = null, val routeId: String? = null)

data class WatchViewInput(
    val watch: WatchRecord,
    /** Null until the first answer. */
    val report: EtaReport?,
    val now: Long,
    val locale: Locale,
    val online: Boolean,
    val trouble: FeedTrouble,
    val distanceM: Double? = null,
    val showing: WatchShowing? = null,
    val policy: ResolvedClientPolicy = CLIENT_POLICY_DEFAULTS,
)

fun watchView(input: WatchViewInput): WatchView {
    val (watch, report, now, locale) = input
    val policy = input.policy
    val board = routeStopBoard(report, watch.poleId, watch.routeId, now, locale, policy)
    val eta = routeStopEta(report, watch.poleId, watch.routeId)
    val readout = when {
        report == null -> WatchReadout.Pending
        board.incomplete -> WatchReadout.Unavailable
        board.arrivals.isEmpty() -> WatchReadout.NoService
        else -> WatchReadout.Reading(board.arrivals.first(), board.arrivals.drop(1))
    }
    return WatchView(
        routeNo = watch.routeNo,
        operator = watch.operator,
        stop = displayName(watch.stop[locale]),
        destination = headsign(watch.destination, locale),
        stand = watch.stand?.get(locale),
        readout = readout,
        subLine = subLineFor(
            readout,
            input.online,
            remarkView(eta?.remark, locale, eta?.remarkKind)?.kind,
        ),
        arrivals = board.arrivals,
        notice = feedNotice(
            lastUpdatedIso = eta?.dataTimestamp,
            now = now,
            online = input.online,
            trouble = input.trouble,
            staleAfterMs = policy.staleAfterMs,
        ),
        leave = leaveFor(readout, input.distanceM, now),
        lastUpdatedIso = eta?.dataTimestamp,
        redundant = input.showing?.poleId == watch.poleId &&
            (input.showing.routeId == null || input.showing.routeId == watch.routeId),
    )
}

private fun subLineFor(readout: WatchReadout, online: Boolean, remark: RemarkKind?): WatchSubLine =
    when {
        !online -> WatchSubLine(WatchSubLineKind.OFFLINE, WatchTone.WARN)
        readout == WatchReadout.Unavailable ->
            WatchSubLine(WatchSubLineKind.UNAVAILABLE, WatchTone.WARN)
        readout == WatchReadout.NoService ->
            WatchSubLine(WatchSubLineKind.NO_SERVICE, WatchTone.MUTED)
        readout is WatchReadout.Reading && remark == RemarkKind.SCHEDULED ->
            WatchSubLine(WatchSubLineKind.SCHEDULED, WatchTone.MUTED)
        else -> WatchSubLine(WatchSubLineKind.DESTINATION, WatchTone.MUTED)
    }

private fun leaveFor(readout: WatchReadout, distanceM: Double?, now: Long): WatchLeave? {
    if (distanceM == null || readout !is WatchReadout.Reading) return null
    val walkMin = walkMinutes(distanceM)
    val leaveInMin = etaView(readout.lead.iso, now).minutes - walkMin
    return if (leaveInMin < 0) null else WatchLeave(walkMin, leaveInMin)
}
