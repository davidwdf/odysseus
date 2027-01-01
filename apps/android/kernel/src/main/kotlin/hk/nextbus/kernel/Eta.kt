// What an arrival, a board, a fare and a remark say to a rider. `now` is always epoch milliseconds.
package hk.nextbus.kernel

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

private const val HK_UTC_OFFSET_MIN = 8 * 60

private val DUE_LABEL = I18nText("Due", "即將", "即将")
private val MIN_LABEL = I18nText("min", "分鐘", "分钟")
private val EVERY_LABEL = I18nText("every", "每", "每")
private val ABOUT_LABEL = I18nText("~", "約", "约")

@Serializable
data class EtaView(
    val minutes: Long,
    val seconds: Long,
    val isDue: Boolean,
    val hasDeparted: Boolean,
)

/** An unreadable time counts as departed. */
fun etaView(
    arrivalIso: String,
    now: Long,
    dueUnderSec: Double = CLIENT_POLICY_DEFAULTS.dueUnderSec,
): EtaView {
    val arrivalMs = epochMs(arrivalIso)
        ?: return EtaView(minutes = 0, seconds = 0, isDue = false, hasDeparted = true)
    val seconds = (arrivalMs - now + 500).floorDiv(1000L)
    return EtaView(
        minutes = seconds.floorDiv(60L),
        seconds = seconds,
        isDue = seconds < dueUnderSec && seconds >= -dueUnderSec,
        hasDeparted = seconds < -dueUnderSec,
    )
}

fun isStale(
    eta: Eta,
    now: Long,
    staleAfterMs: Long = CLIENT_POLICY_DEFAULTS.staleAfterMs,
): Boolean = epochMs(eta.dataTimestamp)?.let { now - it > staleAfterMs } ?: false

fun formatRelative(arrivalIso: String, now: Long, locale: Locale): String =
    when (val label = etaLabelParts(arrivalIso, now, locale)) {
        is EtaLabelParts.Due -> label.label
        is EtaLabelParts.Mins -> "${label.value} ${label.unit}"
        else -> "—"
    }

@Serializable
sealed interface EtaLabelParts {
    @Serializable
    @SerialName("departed")
    data object Departed : EtaLabelParts

    @Serializable
    @SerialName("due")
    data class Due(val label: String) : EtaLabelParts

    @Serializable
    @SerialName("mins")
    data class Mins(val value: Long, val unit: String) : EtaLabelParts

    /** No reading, but the timetable gives a frequency. */
    @Serializable
    @SerialName("headway")
    data class Headway(val text: String) : EtaLabelParts

    @Serializable
    @SerialName("none")
    data object None : EtaLabelParts
}

/** The first bus that has not gone. */
fun nextArrival(
    eta: Eta?,
    now: Long,
    dueUnderSec: Double = CLIENT_POLICY_DEFAULTS.dueUnderSec,
): String? = eta?.arrivals?.firstOrNull { !etaView(it, now, dueUnderSec).hasDeparted }

fun etaLabelParts(
    arrivalIso: String,
    now: Long,
    locale: Locale,
    dueUnderSec: Double = CLIENT_POLICY_DEFAULTS.dueUnderSec,
): EtaLabelParts {
    val view = etaView(arrivalIso, now, dueUnderSec)
    return when {
        view.hasDeparted -> EtaLabelParts.Departed
        view.isDue -> EtaLabelParts.Due(DUE_LABEL[locale])
        else -> EtaLabelParts.Mins(max(view.minutes, 1), MIN_LABEL[locale])
    }
}

@Serializable
enum class EtaUrgency {
    @SerialName("due") DUE,
    @SerialName("soon") SOON,
    @SerialName("normal") NORMAL,
    @SerialName("none") NONE,
}

fun etaUrgency(
    arrivalIso: String?,
    now: Long,
    policy: ResolvedClientPolicy = CLIENT_POLICY_DEFAULTS,
): EtaUrgency {
    if (arrivalIso == null) return EtaUrgency.NONE
    val view = etaView(arrivalIso, now, policy.dueUnderSec)
    return when {
        view.hasDeparted -> EtaUrgency.NONE
        view.isDue -> EtaUrgency.DUE
        view.seconds < policy.warnUnderSec -> EtaUrgency.SOON
        else -> EtaUrgency.NORMAL
    }
}

@Serializable
data class EtaReadout(val label: EtaLabelParts, val urgency: EtaUrgency, val stale: Boolean)

/** The next arrival of a reading, ready to draw. Operators list a bus for a while after it has left. */
fun etaReadout(
    eta: Eta,
    locale: Locale,
    now: Long,
    policy: ResolvedClientPolicy = CLIENT_POLICY_DEFAULTS,
): EtaReadout {
    val next = eta.arrivals.firstOrNull { !etaView(it, now, policy.dueUnderSec).hasDeparted }
    return EtaReadout(
        label = if (next == null) EtaLabelParts.Departed
        else etaLabelParts(next, now, locale, policy.dueUnderSec),
        urgency = etaUrgency(next, now, policy),
        stale = isStale(eta, now, policy.staleAfterMs),
    )
}

@Serializable
data class RemarkView(val text: String, val kind: RemarkKind)

fun remarkView(remark: I18nText?, locale: Locale, servedKind: RemarkKind? = null): RemarkView? {
    val text = remark?.get(locale)
    if (text.isNullOrEmpty()) return null
    return RemarkView(text, servedKind ?: classifyRemark(remark))
}

/** The newest readable timestamp, as UTC. */
fun newestBoard(timestamps: List<String?>): String? =
    timestamps.mapNotNull { it?.let(::epochMs) }.maxOrNull()?.let(::toIsoString)

fun newestNearbyBoard(stops: List<NearbyStop>): String? =
    newestBoard(stops.flatMap { stop -> stop.etas.map { it.dataTimestamp } })

fun newestPlaceBoard(places: List<StopDetail>): String? =
    newestBoard(places.flatMap { place -> place.routes.map { it.eta?.dataTimestamp } })

@Serializable
enum class FeedTrouble {
    @SerialName("none") NONE,
    @SerialName("unreachable") UNREACHABLE,
}

@Serializable
enum class FeedNoticeKind {
    @SerialName("none") NONE,
    @SerialName("lastUpdated") LAST_UPDATED,
    @SerialName("offline") OFFLINE,
    @SerialName("unreachable") UNREACHABLE,
}

/** [at] is the board's Hong Kong clock time, or empty when there is no board. */
@Serializable
data class FeedNotice(val kind: FeedNoticeKind, val at: String)

/** The one sentence a screen says about how old its times are. Say it once, never per row. */
fun feedNotice(
    lastUpdatedIso: String?,
    now: Long,
    online: Boolean,
    trouble: FeedTrouble,
    staleAfterMs: Long = CLIENT_POLICY_DEFAULTS.staleAfterMs,
): FeedNotice {
    val at = lastUpdatedIso?.let(::formatClock).orEmpty()
    val updated = lastUpdatedIso?.let(::epochMs)
    return when {
        !online -> FeedNotice(FeedNoticeKind.OFFLINE, at)
        trouble == FeedTrouble.UNREACHABLE -> FeedNotice(FeedNoticeKind.UNREACHABLE, at)
        updated != null && now - updated > staleAfterMs ->
            FeedNotice(FeedNoticeKind.LAST_UPDATED, at)
        else -> FeedNotice(FeedNoticeKind.NONE, at)
    }
}

/** Hong Kong wall-clock time, whatever zone the phone is in. */
fun formatClock(arrivalIso: String): String {
    val ms = epochMs(arrivalIso) ?: return ""
    val minuteOfDay = (ms.floorDiv(60_000L) + HK_UTC_OFFSET_MIN).mod(24 * 60)
    return "${twoDigits(minuteOfDay / 60)}:${twoDigits(minuteOfDay % 60)}"
}

private fun twoDigits(n: Int): String = n.toString().padStart(2, '0')

/**
 * What a list shows as one row. A minibus number does not name a route (52 to Stanley and 52 to Aberdeen
 * are both "outbound" at one pole), so a minibus is its number and destination.
 */
fun etaLineKey(
    operator: OperatorId,
    routeNo: String,
    bound: Bound,
    routeId: String,
    destination: I18nText?,
): String =
    if (operator == OperatorId.GMB) {
        "GMB|$routeNo|${destination?.get(Locale.ZH_HANT)?.ifEmpty { null } ?: routeId}"
    } else {
        "$operator|$routeNo|$bound"
    }

fun etaLineKey(eta: Eta): String =
    etaLineKey(eta.operator, eta.routeNo, eta.bound, eta.routeId, eta.destination)

fun etaLineKey(route: RouteSummary): String =
    etaLineKey(route.operator, route.routeNo, route.bound, route.id, route.destination)

/** The identity of a reading: a bus line at one pole, or a minibus route at one pole. */
fun etaBoardingKey(
    operator: OperatorId,
    routeNo: String,
    bound: Bound,
    routeId: String,
    stopId: String,
): String =
    if (operator == OperatorId.GMB) "$routeId|$stopId"
    else "${etaLineKey(operator, routeNo, bound, routeId, null)}|$stopId"

fun etaBoardingKey(eta: Eta): String =
    etaBoardingKey(eta.operator, eta.routeNo, eta.bound, eta.routeId, eta.stopId)

/** One reading per [etaBoardingKey], keeping whichever variant arrives sooner. */
fun dedupeEtas(etas: List<Eta>): List<Eta> {
    val byLine = LinkedHashMap<String, Eta>()
    for (eta in etas) {
        val key = etaBoardingKey(eta)
        val existing = byLine[key]
        val held = existing?.arrivals?.firstOrNull().orEmpty()
        val offered = eta.arrivals.firstOrNull().orEmpty()
        val sooner = offered.isNotEmpty() && (held.isEmpty() || offered < held)
        if (existing == null || sooner) byLine[key] = eta
    }
    return byLine.values.toList()
}

/** One call a Citybus route makes at a pole. A [loop]'s first and last stop are one pole. */
@Serializable
data class CitybusCall(val bound: Bound, val seq: Int, val loop: Boolean)

/**
 * The direction our stop lists file a Citybus reading under.
 *
 * Citybus turns a loop from "O" to "I" halfway round while counting its stops straight on; the stop
 * list has it as one direction. The same number often has a real inbound route at the same pole, so the
 * count decides, and a tie goes to the direction Citybus gave.
 */
fun citybusBound(calls: List<CitybusCall>, bound: Bound, seq: Int): Bound =
    calls.filter { it.loop || it.bound == bound }
        .minWithOrNull(compareBy({ abs(it.seq - seq) }, { it.bound != bound }))
        ?.bound ?: bound

fun formatFare(fare: String): String = "$$fare"

@Serializable
data class FareRange(val min: String, val max: String)

fun fareRange(fares: List<String?>): FareRange? {
    val usable = fares.filterNotNull().filter { isFare(it) }
    // A $0 is what KMB lists where riders change buses.
    val priced = usable.filter { jsNumber(it) != 0.0 }.ifEmpty { usable }
    if (priced.isEmpty()) return null
    return FareRange(min = priced.minBy { jsNumber(it)!! }, max = priced.maxBy { jsNumber(it)!! })
}

private fun isFare(fare: String): Boolean = fare.isNotEmpty() && jsNumber(fare) != null

fun formatFareRange(range: FareRange): String =
    if (range.min == range.max) formatFare(range.max)
    else "${formatFare(range.min)} – ${formatFare(range.max)}"

@Serializable
data class FareStage(val fare: String, val fromSeq: Int, val toSeq: Int)

/** Runs of neighbouring stops that share a fare, counted from 1. */
fun fareStages(fares: List<String?>): List<FareStage> {
    val stages = mutableListOf<FareStage>()
    fares.forEachIndexed { index, fare ->
        if (fare == null || !isFare(fare)) return@forEachIndexed
        val seq = index + 1
        val last = stages.lastOrNull()
        if (last != null && last.fare == fare && last.toSeq == seq - 1) {
            stages[stages.lastIndex] = last.copy(toSeq = seq)
        } else {
            stages += FareStage(fare, seq, seq)
        }
    }
    return stages
}

private fun parseFareOrNull(fare: String): Double? =
    if (fare.jsTrim().isEmpty()) null else jsNumber(fare)?.takeIf { it.isFinite() }

private fun toTenCents(fare: Double): String = toFixed1(jsRound(fare * 10) / 10)

fun estimateChildFare(adultFare: String): String? =
    parseFareOrNull(adultFare)?.let { toTenCents(it / 2) }

private val AIRPORT_ROUTE = Regex("^[Nn]?[Aa][0-9]")

/** The $2 scheme does not cover the airport A and NA routes. */
fun joyYouEligible(routeNo: String?): Boolean =
    routeNo == null || !AIRPORT_ROUTE.containsMatchIn(routeNo.jsTrim())

fun estimateElderlyFare(adultFare: String): String? =
    parseFareOrNull(adultFare)?.let { toTenCents(min(it, max(2.0, it * 0.2))) }

fun formatJourney(min: Double, locale: Locale): String {
    val minutes = "${jsString(min)} ${MIN_LABEL[locale]}"
    return if (locale == Locale.EN) "~$minutes" else "${ABOUT_LABEL[locale]} $minutes"
}

fun formatHeadway(headway: HeadwayRange, locale: Locale): String =
    "${EVERY_LABEL[locale]} ${formatInterval(headway, locale)}"

/** The headway without its "every", for where there is only room for the figure. */
fun formatInterval(headway: HeadwayRange, locale: Locale): String {
    val span = if (headway.min == headway.max) "${headway.min}" else "${headway.min} – ${headway.max}"
    return "$span ${MIN_LABEL[locale]}"
}

private val FIXED_TIMES_LABEL = I18nText("Fixed times", "定時班次", "定时班次")

/** Hours without a headway means the route only makes single timetabled departures. */
fun formatFrequency(headway: HeadwayRange?, hours: ServiceHours?, locale: Locale): String? = when {
    headway != null -> formatHeadway(headway, locale)
    hours != null -> FIXED_TIMES_LABEL[locale]
    else -> null
}

private val SERVICE_TIME = Regex("([0-9]{1,3}):([0-9]{2})")

internal fun formatServiceTime(hhmm: String): String {
    val (hours, minutes) = SERVICE_TIME.matchEntire(hhmm)?.destructured ?: return hhmm
    val h = hours.toInt()
    return if (h < 24) hhmm else "${twoDigits(h % 24)}:$minutes"
}

fun formatServiceHours(hours: ServiceHours): String =
    "${formatServiceTime(hours.start)} – ${formatServiceTime(hours.end)}"

private val SCHEDULED_ZH = listOf("原定", "預定", "预定", "未開出", "未开出")
private val LAST_BUS_ZH = listOf("尾班", "最後班", "最後一班", "最后班", "最后一班")

fun classifyRemark(remark: I18nText): RemarkKind {
    val en = remark.en.lowercase()
    val zh = remark.zhHant + remark.zhHans
    return when {
        "schedul" in en || SCHEDULED_ZH.any { it in zh } -> RemarkKind.SCHEDULED
        "last bus" in en || "final bus" in en || LAST_BUS_ZH.any { it in zh } -> RemarkKind.LAST_BUS
        else -> RemarkKind.INFO
    }
}
