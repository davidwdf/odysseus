// The Route detail screen: header, facts, the stop schematic, and the sheet behind each fact.
package hk.nextbus.kernel

import java.time.LocalDate
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** A bus due at the first stop is only drawn this close to leaving; before that it is a timetable. */
const val ORIGIN_BUS_DEPARTS_WITHIN_SEC = 120

private const val DAY_SEPARATOR = " · "

/** The arrivals still to come. */
fun upcoming(
    arrivals: List<String>?,
    now: Long,
    maxArrivals: Int = CLIENT_POLICY_DEFAULTS.maxArrivals,
): List<String> = arrivals.orEmpty().filterNot { etaView(it, now).hasDeparted }.take(maxArrivals)

fun visibleBusMarkers(
    markers: List<BusMarker>,
    soonest: List<String?>,
    now: Long,
): List<BusMarker> = markers.filter { marker ->
    val first = soonest.firstOrNull()
    marker.toIndex != 0 ||
        (!first.isNullOrEmpty() && etaView(first, now).seconds <= ORIGIN_BUS_DEPARTS_WITHIN_SEC)
}

@Serializable
data class RouteEnds(val origin: I18nText, val destination: I18nText)

@Serializable
sealed interface RouteTerminus {
    @Serializable
    @SerialName("terminus")
    data class Terminus(val name: String) : RouteTerminus

    @Serializable
    @SerialName("circular")
    data class Circular(val via: String) : RouteTerminus
}

@Serializable
data class RouteHeaderNames(val origin: String, val destination: RouteTerminus)

private fun cleanStopName(name: String): String = titleCaseName(splitStopCode(name).label)

/** The route's own names for its ends, or the first and last stops' where the operator left one blank. */
fun routeTerminusNames(
    stopNames: List<I18nText>,
    route: RouteEnds?,
    locale: Locale,
): RouteHeaderNames {
    fun named(own: I18nText?, stop: I18nText?) =
        own?.get(locale)?.ifEmpty { null }?.let(::titleCaseName) ?: stop?.let { cleanStopName(it[locale]) }.orEmpty()
    return RouteHeaderNames(
        named(route?.origin, stopNames.firstOrNull()),
        route?.let { loopVia(it.destination, locale) }?.let(RouteTerminus::Circular)
            ?: RouteTerminus.Terminus(named(route?.destination, stopNames.lastOrNull())),
    )
}

/** Which fact, and which sheet it opens. */
@Serializable
enum class RouteFactKey {
    @SerialName("fare") FARE,
    @SerialName("times") TIMES,
    @SerialName("stops") STOPS,
}

@Serializable
data class RouteFact(
    val key: RouteFactKey,
    val value: String,
    /** [value] in full, for a screen reader, where it is shortened. */
    val spoken: String? = null,
    val note: String? = null,
)

@Serializable
data class RouteStopArrival(
    val iso: String,
    val label: EtaLabelParts,
    val urgency: EtaUrgency,
    val stale: Boolean,
)

@Serializable
data class RouteStopRowView(
    val seq: Int,
    val stopId: String,
    val name: StopCodeSplit,
    val arrivals: List<RouteStopArrival>,
    val fare: String? = null,
    val fareLabel: String? = null,
    /** Where the rider came from. */
    val here: Boolean,
    val first: Boolean,
    val last: Boolean,
    val saved: Boolean,
    /** True when this pole did not answer; absent otherwise. */
    val incomplete: Boolean? = null,
)

@Serializable
sealed interface RailBus {
    val label: String

    @Serializable
    @SerialName("node")
    data class Node(val index: Int, override val label: String) : RailBus

    @Serializable
    @SerialName("segment")
    data class Segment(val from: Int, val to: Int, override val label: String) : RailBus
}

@Serializable
data class RouteJourneyHeader(
    val operator: OperatorId,
    val routeNo: String,
    val origin: String,
    val destination: String,
    val circular: Boolean,
    val label: String,
    /** The numbers of the two ends. A loop has [viaSeq], where it turns, in place of its last stop. */
    val originSeq: Int? = null,
    val destinationSeq: Int? = null,
    val viaSeq: Int? = null,
    val reverseId: String? = null,
)

private fun arrivalsFrom(
    eta: Eta?,
    now: Long,
    locale: Locale,
    policy: ResolvedClientPolicy,
): List<RouteStopArrival> {
    val stale = eta != null && isStale(eta, now, policy.staleAfterMs)
    return upcoming(eta?.arrivals, now, policy.maxArrivals).map {
        RouteStopArrival(
            iso = it,
            label = etaLabelParts(it, now, locale, policy.dueUnderSec),
            urgency = etaUrgency(it, now, policy),
            stale = stale,
        )
    }
}

@Serializable
data class RouteStopBoard(val arrivals: List<RouteStopArrival>, val incomplete: Boolean)

/** One route at one pole. A null [report] is one that has not arrived yet. */
fun routeStopBoard(
    report: EtaReport?,
    poleId: String,
    routeId: String,
    now: Long,
    locale: Locale,
    policy: ResolvedClientPolicy = CLIENT_POLICY_DEFAULTS,
): RouteStopBoard = RouteStopBoard(
    arrivals = arrivalsFrom(routeStopEta(report, poleId, routeId), now, locale, policy),
    incomplete = report?.failed.orEmpty().any { it.stopId == poleId },
)

/** The reading at this pole, or the route's only reading when the pole goes by another id. */
fun routeStopEta(report: EtaReport?, poleId: String, routeId: String): Eta? {
    val forRoute = report?.etas.orEmpty().filter { it.routeId == routeId }
    return forRoute.find { it.stopId == poleId } ?: forRoute.singleOrNull()
}

@Serializable
enum class RouteVehicle {
    @SerialName("bus") BUS,
    @SerialName("minibus") MINIBUS,
}

fun routeVehicle(operator: OperatorId): RouteVehicle =
    if (operator == OperatorId.GMB) RouteVehicle.MINIBUS else RouteVehicle.BUS

@Serializable
data class RouteDetailView(
    val header: RouteJourneyHeader,
    val facts: List<RouteFact>,
    val stops: List<RouteStopRowView>,
    val buses: List<RailBus>,
    val lastUpdatedIso: String? = null,
    val vehicle: RouteVehicle,
    /** -1 when no row is the rider's. */
    val hereIndex: Int,
    val distanceM: Double,
    /** [LiveArrivals.ANSWERED] unless the detail says otherwise. */
    val liveArrivals: LiveArrivals,
)

class RouteDetailLabels(
    val stopCount: (Int) -> String,
    val holiday: String,
    /** Where a loop goes, beside an icon that says it is one. */
    val via: (place: String) -> String,
    /** The same for a screen reader, which has no icon. */
    val circularVia: (place: String) -> String,
    val busApproaching: (stop: String) -> String,
    val busAtStop: (stop: String) -> String,
)

data class RouteDetailOptions(
    val locale: Locale,
    val now: Long,
    val labels: RouteDetailLabels,
    val policy: ResolvedClientPolicy = CLIENT_POLICY_DEFAULTS,
    val arrivedFromStop: String? = null,
    /** After a change of direction the stop they came from is on the other side of the road. */
    val flipped: Boolean = false,
    val savedRouteKeys: Collection<String> = emptyList(),
)

fun routeDetailView(detail: RouteDetail, opts: RouteDetailOptions): RouteDetailView {
    val (locale, now, labels, policy) = opts
    val (route, stops) = detail
    val ends = routeTerminusNames(
        stops.map { it.stop.name },
        RouteEnds(route.origin, route.destination),
        locale,
    )
    val (destination, label) = when (val far = ends.destination) {
        is RouteTerminus.Circular -> labels.via(far.via) to labels.circularVia(far.via)
        is RouteTerminus.Terminus -> far.name to "${ends.origin} – ${far.name}"
    }
    val hereIndex = if (opts.flipped) -1 else stops.indexOfFirst { it.stop.id == opts.arrivedFromStop }
    val saved = opts.savedRouteKeys.toSet()
    // When the whole feed is missing the screen says so once, so no row does.
    val refused =
        if (detail.liveArrivals == null) detail.failed.orEmpty().map { it.stopId }.toSet()
        else emptySet()
    val rows = stops.mapIndexed { i, s ->
        RouteStopRowView(
            seq = s.seq,
            stopId = s.stop.id,
            name = displayName(s.stop.name[locale]),
            arrivals = arrivalsFrom(s.eta, now, locale, policy),
            fare = s.fare,
            fareLabel = s.fare?.let(::formatFare),
            here = i == hereIndex,
            first = i == 0,
            last = i == stops.lastIndex,
            saved = formatFavoriteRouteKey(s.stop.id, route.id) in saved,
            incomplete = if (s.stop.id in refused) true else null,
        )
    }
    val viaSeq = (ends.destination as? RouteTerminus.Circular)?.let { loopViaSeq(rows, it.via) }
    val arrivals = stops.map { upcoming(it.eta?.arrivals, now, policy.maxArrivals) }
    val buses = visibleBusMarkers(inferBusMarkers(arrivals, now), arrivals.map { it.firstOrNull() }, now)
        .map { railBus(it, rows[it.toIndex].name.label, labels) }
    return RouteDetailView(
        header = RouteJourneyHeader(
            operator = route.operator,
            routeNo = route.routeNo,
            origin = ends.origin,
            destination = destination,
            circular = ends.destination is RouteTerminus.Circular,
            label = label,
            originSeq = rows.firstOrNull()?.seq,
            destinationSeq = if (viaSeq == null) rows.lastOrNull()?.seq else null,
            viaSeq = viaSeq,
            reverseId = detail.reverse?.id,
        ),
        facts = routeFacts(route.service, stops, locale, labels),
        stops = rows,
        buses = buses,
        lastUpdatedIso = newestBoard(stops.map { it.eta?.dataTimestamp }),
        vehicle = routeVehicle(route.operator),
        hereIndex = hereIndex,
        distanceM = routeDistanceM(stops.map { it.stop.location }),
        liveArrivals = detail.liveArrivals ?: LiveArrivals.ANSWERED,
    )
}

/** The stop a loop is named after. A name not in Latin letters matches nothing. */
private fun loopViaSeq(rows: List<RouteStopRowView>, via: String): Int? {
    val wanted = comparableName(via)
    return if (wanted.isEmpty()) null else rows.find { comparableName(it.name.label) == wanted }?.seq
}

private fun comparableName(name: String): String = name.lowercase().replace(Regex("[^a-z0-9]+"), "")

private fun railBus(marker: BusMarker, name: String, labels: RouteDetailLabels): RailBus =
    if (marker.atStop || marker.toIndex == 0) RailBus.Node(marker.toIndex, labels.busAtStop(name))
    else RailBus.Segment(marker.toIndex - 1, marker.toIndex, labels.busApproaching(name))

private fun routeFacts(
    service: RouteServiceInfo?,
    stops: List<RouteDetailStop>,
    locale: Locale,
    labels: RouteDetailLabels,
): List<RouteFact> {
    if (service == null) return emptyList()
    val fare = fareRange(stops.map { it.fare })?.let(::formatFareRange)
        ?: service.fareFull?.takeIf { it.isNotEmpty() }?.let(::formatFare)
    val span = service.hours?.let {
        if (service.headway == null && it.start == it.end) formatServiceTime(it.start) else formatServiceHours(it)
    }
    fun times(often: String) = listOfNotNull(often, span).joinToString(DAY_SEPARATOR)
    return listOfNotNull(
        fare?.let { value ->
            val holiday = service.fareFullHoliday?.let { "${formatFare(it)} ${labels.holiday}" }
            RouteFact(RouteFactKey.FARE, value, note = holiday)
        },
        // One pill, because they open one sheet.
        formatFrequency(service.headway, service.hours, locale)?.let { often ->
            val full = times(often)
            service.headway?.let { RouteFact(RouteFactKey.TIMES, times(formatInterval(it, locale)), spoken = full) }
                ?: RouteFact(RouteFactKey.TIMES, full)
        },
        if (stops.isEmpty()) null
        else RouteFact(RouteFactKey.STOPS, labels.stopCount(stops.size)),
    )
}

@Serializable
enum class ConcessionClass {
    @SerialName("child") CHILD,
    @SerialName("elderly") ELDERLY,
}

/** An estimate, and [fare] says so with a `~`. */
@Serializable
enum class ConcessionRule {
    @SerialName("half") HALF,
    @SerialName("aboutHalf") ABOUT_HALF,
    @SerialName("atMostTwo") AT_MOST_TWO,
    @SerialName("fifth") FIFTH,

    /** The $2 Scheme leaves airport routes out, and [ConcessionFigure.fare] is a dash. */
    @SerialName("notCovered") NOT_COVERED,
}

/** [fare] has a `~` where the operator's own rule is not known to us. */
@Serializable
data class ConcessionFigure(@SerialName("class") val klass: ConcessionClass, val fare: String, val rule: ConcessionRule)

@Serializable
data class FareStageRow(
    val fromSeq: Int,
    val toSeq: Int,
    val fare: String,
    val boardingStop: String,
    /** The stops it covers, in words. */
    val span: String,
    val concessions: List<ConcessionFigure>,
    /** True where the rider boards, absent elsewhere. */
    val here: Boolean? = null,
)

@Serializable
enum class RouteStatKind {
    @SerialName("stops") STOPS,
    @SerialName("journey") JOURNEY,
    @SerialName("distance") DISTANCE,
}

@Serializable
data class RouteStatRow(val stat: RouteStatKind, val value: String, val estimate: Boolean)

/** Departures that keep to no interval have no [headway], and [hours] is their times. [now] is true or absent. */
@Serializable
data class TimesBandRow(val hours: String, val headway: String? = null, val now: Boolean? = null)

/** [last] is absent where the first bus is the only one. [today] is true or absent. */
@Serializable
data class TimesDayRow(
    val day: String,
    val first: String,
    val last: String? = null,
    val bands: List<TimesBandRow>,
    val today: Boolean? = null,
)

/** The exact interval now, and the last bus of the day it belongs to. */
@Serializable
data class TimesNow(val headway: String, val last: String)

/** Where the rider boards, and the index of the stage that prices it. */
@Serializable
data class FareRider(val seq: Int, val stop: String, val stage: Int)

@Serializable
data class FareLast(val seq: Int, val stop: String)

@Serializable
sealed interface RouteFactSheetView {
    @Serializable
    @SerialName("fare")
    data class Fare(
        val stages: List<FareStageRow>,
        val concessions: List<ConcessionClass>,
        /** At the first stage's stop where the rider's own has no fare. */
        val rider: FareRider? = null,
        /** The last stop, where nobody boards. Absent where a stage already reaches it. */
        val last: FareLast? = null,
        /** True where a stage is listed at $0, which is what an operator publishes for changing buses. */
        val free: Boolean? = null,
        /** True where a figure has a `~`. */
        val estimates: Boolean? = null,
        val notCovered: Boolean? = null,
    ) : RouteFactSheetView

    /** [span] is today's hours when nothing is running [now]. Without a table it is the route's, and so is [headway]. */
    @Serializable
    @SerialName("times")
    data class Times(
        val days: List<TimesDayRow>,
        val now: TimesNow? = null,
        /** "from 06:00", "Mon 07:00": when it next sets off, where the timetable says it is not running. */
        val next: String? = null,
        val span: String? = null,
        val headway: String? = null,
    ) : RouteFactSheetView

    @Serializable
    @SerialName("stops")
    data class Stops(val stats: List<RouteStatRow>) : RouteFactSheetView
}

class RouteFactLabels(
    /** "Stops 2 – 6", or "Stop 1" where the two are the same. */
    val stopSpan: (from: Int, to: Int) -> String,
    val service: ServiceLabels,
    val daily: String,
    /** For a pattern that says no days at all. */
    val otherDays: String,
)

/** Without [now], epoch milliseconds, no day or band is marked. */
data class RouteFactSheetOptions(
    val locale: Locale,
    val labels: RouteFactLabels,
    val now: Long? = null,
    /** A public holiday runs to the Sunday timetable. */
    val holidays: List<String> = emptyList(),
)

fun routeFactSheet(
    kind: RouteFactKey,
    view: RouteDetailView,
    service: RouteServiceInfo?,
    opts: RouteFactSheetOptions,
): RouteFactSheetView = when (kind) {
    RouteFactKey.FARE -> fareSheet(view, service, opts.labels)
    RouteFactKey.TIMES -> timesSheet(service, opts)
    RouteFactKey.STOPS -> RouteFactSheetView.Stops(routeStats(view, service, opts.locale))
}

private fun fareSheet(
    view: RouteDetailView,
    service: RouteServiceInfo?,
    labels: RouteFactLabels,
): RouteFactSheetView {
    val sectional = fareStages(view.stops.map { it.fare })
    val fullFare = service?.fareFull?.takeIf { it.isNotEmpty() }
    val stages = when {
        sectional.isNotEmpty() -> sectional
        fullFare != null && view.stops.isNotEmpty() ->
            listOf(FareStage(fullFare, fromSeq = 1, toSeq = view.stops.size))
        else -> emptyList()
    }.map {
        FareStageRow(
            fromSeq = it.fromSeq,
            toSeq = it.toSeq,
            fare = formatFare(it.fare),
            boardingStop = view.stops[it.fromSeq - 1].name.label,
            span = labels.stopSpan(it.fromSeq, it.toSeq),
            concessions = concessionFigures(it.fare, view.header.operator, view.header.routeNo),
            here = if (view.hereIndex + 1 in it.fromSeq..it.toSeq) true else null,
        )
    }
    val figures = stages.flatMap { it.concessions }
    val own = stages.indexOfFirst { it.here == true }
    return RouteFactSheetView.Fare(
        stages,
        ConcessionClass.entries.filter { klass -> figures.any { it.klass == klass } },
        rider = when {
            own >= 0 -> FareRider(view.hereIndex + 1, view.stops[view.hereIndex].name.label, own)
            else -> stages.firstOrNull()?.let { FareRider(it.fromSeq, it.boardingStop, 0) }
        },
        last = view.stops.lastOrNull()
            ?.takeIf { stages.isNotEmpty() && stages.all { it.toSeq < view.stops.size } }
            ?.let { FareLast(view.stops.size, it.name.label) },
        free = if (view.stops.any { isFree(it.fare) }) true else null,
        estimates = if (figures.any { it.rule == ConcessionRule.ABOUT_HALF }) true else null,
        notCovered = if (figures.any { it.rule == ConcessionRule.NOT_COVERED }) true else null,
    )
}

@Serializable
data class StopFares(val adult: String, val concessions: List<ConcessionFigure>)

fun stopFares(fare: String?, operator: OperatorId? = null, routeNo: String? = null): StopFares? {
    if (fare == null || fare.jsTrim().isEmpty()) return null
    return StopFares(formatFare(fare), concessionFigures(fare, operator, routeNo))
}

private fun isFree(fare: String?) = fare != null && fare.jsTrim().isNotEmpty() && jsNumber(fare) == 0.0

/** KMB publishes half fare for children, and Citybus is taken to do the same. Each minibus route sets its own. */
private fun concessionFigures(adultFare: String, operator: OperatorId?, routeNo: String?): List<ConcessionFigure> {
    val child = estimateChildFare(adultFare)
    val elderly = estimateElderlyFare(adultFare)
    if (child == null || elderly == null || isFree(adultFare)) return emptyList()
    fun plain(fare: String) = formatFare(fare.removeSuffix(".0"))
    return listOfNotNull(
        when (operator) {
            OperatorId.GMB -> null
            OperatorId.KMB -> ConcessionFigure(ConcessionClass.CHILD, plain(child), ConcessionRule.HALF)
            else -> ConcessionFigure(ConcessionClass.CHILD, "~${plain(child)}", ConcessionRule.ABOUT_HALF)
        },
        // Said on the card, or a holder would board an airport bus and expect to pay $2.
        if (!joyYouEligible(routeNo)) ConcessionFigure(ConcessionClass.ELDERLY, "–", ConcessionRule.NOT_COVERED)
        else ConcessionFigure(
            ConcessionClass.ELDERLY, plain(elderly),
            if (jsNumber(adultFare)!! > 10) ConcessionRule.FIFTH else ConcessionRule.AT_MOST_TWO,
        ),
    )
}

/** Headways this close are one band to a rider. 89X has fifteen bands a day, some a minute apart. */
private const val SAME_BAND_MIN = 5

/** Neighbouring bands joined while their headways stay close, and departures with no interval listed together. */
private fun timesBands(pattern: FreqPattern, locale: Locale, clock: HongKongClock?): List<TimesBandRow> {
    class Joined(val hours: ServiceHours, val headway: HeadwayRange, val now: Boolean)

    val joined = mutableListOf<Any>()
    val ends = listOf(pattern.first, pattern.last).map(::formatServiceTime)
    for (band in pattern.bands) {
        val before = joined.lastOrNull()
        if (band.start == band.end) {
            val time = formatServiceTime(band.start)
            // The first and last bus have rows of their own.
            if (time in ends) continue
            if (before is String) joined[joined.lastIndex] = "$before · $time" else joined += time
            continue
        }
        val now = clock?.isIn(pattern, band) == true
        if (before is Joined && before.hours.end == band.start) {
            val low = minOf(before.headway.min, band.headwayMin)
            val high = maxOf(before.headway.max, band.headwayMin)
            if (high - low <= SAME_BAND_MIN && high <= 2 * low) {
                joined[joined.lastIndex] =
                    Joined(ServiceHours(before.hours.start, band.end), HeadwayRange(low, high), before.now || now)
                continue
            }
        }
        joined += Joined(ServiceHours(band.start, band.end), HeadwayRange(band.headwayMin, band.headwayMin), now)
    }
    return joined.map {
        if (it is Joined) TimesBandRow(formatServiceHours(it.hours), formatHeadway(it.headway, locale), if (it.now) true else null)
        else TimesBandRow(it as String)
    }
}

private fun timesSheet(
    service: RouteServiceInfo?,
    opts: RouteFactSheetOptions,
): RouteFactSheetView {
    val locale = opts.locale
    val clock = opts.now?.let { hongKongClock(it, opts.holidays) }
    val next = opts.now?.let { now ->
        nextServiceStart(service?.runs, service?.journeyMin, now, opts.holidays)
            ?.let { serviceStartText(it, now, opts.labels.service) }
    }
    // The week starts on a Monday: some feeds list the Sunday timetable first.
    val patterns = service?.patterns.orEmpty().sortedBy(::firstDay)
    val running = patterns.firstNotNullOfOrNull { pattern ->
        pattern.bands.find { clock?.isIn(pattern, it) == true }?.let {
            TimesNow(formatHeadway(HeadwayRange(it.headwayMin, it.headwayMin), locale), formatServiceTime(pattern.last))
        }
    }
    val hours =
        if (patterns.isEmpty()) service?.hours
        else patterns.find { clock?.isToday(it) == true }?.let { ServiceHours(it.first, it.last) }
    return RouteFactSheetView.Times(
        days = patterns.map {
            TimesDayRow(
                day = dayLabel(it, opts.labels),
                first = formatServiceTime(it.first),
                last = if (it.first == it.last) null else formatServiceTime(it.last),
                bands = timesBands(it, locale, clock),
                today = clock?.isToday(it),
            )
        },
        now = running,
        next = next?.let { "${it.day} ${it.time}" },
        span = hours?.takeIf { running == null }
            ?.let { if (it.start == it.end) formatServiceTime(it.start) else formatServiceHours(it) },
        headway = if (patterns.isEmpty()) formatFrequency(service?.headway, service?.hours, locale) else null,
    )
}

private const val DAY_MIN = 24 * 60

/** Whose timetables today and yesterday run to, Sunday being 0, and the minutes past midnight in Hong Kong. */
private class HongKongClock(val today: Int, val yesterday: Int, val minutes: Int) {
    fun isToday(pattern: FreqPattern): Boolean? = if (runs(pattern, today)) true else null

    /** A band that ends before it starts, or starts before the first bus, runs past midnight and belongs to the day before. */
    fun isIn(pattern: FreqPattern, band: FreqBand): Boolean {
        val first = minutesOf(pattern.first) ?: return false
        val start = minutesOf(band.start)?.let { if (it < first) it + DAY_MIN else it } ?: return false
        val end = minutesOf(band.end)?.let { if (it < start) it + DAY_MIN else it } ?: return false
        return (runs(pattern, today) && minutes in start until end) ||
            (runs(pattern, yesterday) && minutes + DAY_MIN in start until end)
    }

    private fun runs(pattern: FreqPattern, day: Int) = pattern.days.getOrElse(day) { false }
}

private fun hongKongClock(now: Long, holidays: List<String>): HongKongClock {
    val local = now.floorDiv(60_000L) + 8 * 60
    val days = local.floorDiv(DAY_MIN.toLong())
    val day = LocalDate.ofEpochDay(days)
    return HongKongClock(timetableDay(day, holidays), timetableDay(day.minusDays(1), holidays), (local - days * DAY_MIN).toInt())
}

private fun minutesOf(time: String): Int? =
    Regex("(\\d{1,3}):(\\d{2})").matchEntire(time)?.destructured
        ?.let { (hours, minutes) -> hours.toInt() * 60 + minutes.toInt() }

private fun routeStats(
    view: RouteDetailView,
    service: RouteServiceInfo?,
    locale: Locale,
): List<RouteStatRow> = listOfNotNull(
    RouteStatRow(RouteStatKind.STOPS, view.stops.size.toString(), estimate = false),
    service?.journeyMin?.takeIf { it > 0 }
        ?.let { RouteStatRow(RouteStatKind.JOURNEY, formatJourney(it, locale), estimate = true) },
    view.distanceM.takeIf { it > 0 }
        ?.let { RouteStatRow(RouteStatKind.DISTANCE, "~${formatDistance(it)}", estimate = true) },
)

private fun dayLabel(pattern: FreqPattern, labels: RouteFactLabels): String {
    val running = (0..6).filter { pattern.days.getOrElse(it) { false } }
    if (running.size == 7) return labels.daily
    val mask = (0..6).joinToString("") { if (it in running) "1" else "0" }
    return ServiceDays.entries.find { it.mask == mask }?.let(labels.service.days)
        ?: running.joinToString(DAY_SEPARATOR) { labels.service.dayNames[it] }.ifEmpty { labels.otherDays }
}

/** The first day it runs, Monday being 0. */
private fun firstDay(pattern: FreqPattern) = listOf(1, 2, 3, 4, 5, 6, 0).indexOfFirst { pattern.days.getOrElse(it) { false } }
