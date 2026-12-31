// The Route detail screen: header, facts, the stop schematic, and the sheet behind each fact.
package hk.nextbus.kernel

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** A bus due at the first stop is only drawn this close to leaving; before that it is a timetable. */
const val ORIGIN_BUS_DEPARTS_WITHIN_SEC = 120

private const val JOURNEY_ARROW = "→"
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
        if (route != null && isCircular(route.destination.en)) {
            RouteTerminus.Circular(titleCaseName(stripCircular(route.destination[locale])))
        } else {
            RouteTerminus.Terminus(named(route?.destination, stopNames.lastOrNull()))
        },
    )
}

/** Which fact, and which sheet it opens. */
@Serializable
enum class RouteFactKey {
    @SerialName("fare") FARE,
    @SerialName("freq") FREQ,
    @SerialName("hours") HOURS,
    @SerialName("stops") STOPS,
}

@Serializable
data class RouteFact(val key: RouteFactKey, val value: String, val note: String? = null)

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
    val collapsedLabel: String,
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
    val circular = ends.destination is RouteTerminus.Circular
    val destination = when (val far = ends.destination) {
        is RouteTerminus.Circular -> labels.circularVia(far.via)
        is RouteTerminus.Terminus -> far.name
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
    val soonest = stops.map { upcoming(it.eta?.arrivals, now, policy.maxArrivals).firstOrNull() }
    val buses = visibleBusMarkers(inferBusMarkers(soonest, now), soonest, now)
        .map { railBus(it, rows[it.toIndex].name.label, labels) }
    return RouteDetailView(
        header = RouteJourneyHeader(
            operator = route.operator,
            routeNo = route.routeNo,
            origin = ends.origin,
            destination = destination,
            circular = circular,
            label = if (circular) destination else "${ends.origin} $JOURNEY_ARROW $destination",
            collapsedLabel = if (circular) destination else "$JOURNEY_ARROW $destination",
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
    return listOfNotNull(
        fare?.let { value ->
            val holiday = service.fareFullHoliday?.let { "${formatFare(it)} ${labels.holiday}" }
            RouteFact(RouteFactKey.FARE, value, holiday)
        },
        formatFrequency(service.headway, service.hours, locale)
            ?.let { RouteFact(RouteFactKey.FREQ, it) },
        service.hours?.let {
            val once = service.headway == null && it.start == it.end
            RouteFact(RouteFactKey.HOURS, if (once) formatServiceTime(it.start) else formatServiceHours(it))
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
data class ConcessionFigure(@SerialName("class") val klass: ConcessionClass, val fare: String)

@Serializable
data class FareStageRow(
    val fromSeq: Int,
    val toSeq: Int,
    val fare: String,
    val boardingStop: String,
    val covers: String,
    val concessions: List<ConcessionFigure>,
)

@Serializable
enum class RouteStatKind {
    @SerialName("stops") STOPS,
    @SerialName("journey") JOURNEY,
    @SerialName("distance") DISTANCE,
}

@Serializable
data class RouteStatRow(val stat: RouteStatKind, val value: String, val estimate: Boolean)

/** A single departure has no [headway], and [hours] is its time. [now] is true or absent. */
@Serializable
data class FreqBandRow(val hours: String, val headway: String? = null, val now: Boolean? = null)

/** [today] is true or absent. */
@Serializable
data class FreqDayRow(val day: String, val bands: List<FreqBandRow>, val today: Boolean? = null)

@Serializable
data class HoursDayRow(val day: String, val first: String, val last: String, val today: Boolean? = null)

@Serializable
sealed interface RouteFactSheetView {
    @Serializable
    @SerialName("fare")
    data class Fare(val stages: List<FareStageRow>, val concessions: List<ConcessionClass>) :
        RouteFactSheetView

    /** [headway] stands in only when there is no table. */
    @Serializable
    @SerialName("freq")
    data class Freq(val days: List<FreqDayRow>, val headway: String? = null) : RouteFactSheetView

    /** [span] stands in only when there is no table. */
    @Serializable
    @SerialName("hours")
    data class Hours(val days: List<HoursDayRow>, val span: String? = null) : RouteFactSheetView

    @Serializable
    @SerialName("stops")
    data class Stops(val stats: List<RouteStatRow>) : RouteFactSheetView
}

class RouteFactLabels(
    val stopCount: (Int) -> String,
    /** Seven short names, Sunday first. */
    val dayNames: List<String>,
    val day: (ServiceDayType) -> String,
)

/** Without [now], epoch milliseconds, no day or band is marked. */
data class RouteFactSheetOptions(val locale: Locale, val labels: RouteFactLabels, val now: Long? = null)

fun routeFactSheet(
    kind: RouteFactKey,
    view: RouteDetailView,
    service: RouteServiceInfo?,
    opts: RouteFactSheetOptions,
): RouteFactSheetView = when (kind) {
    RouteFactKey.FARE -> fareSheet(view, service, opts.labels)
    RouteFactKey.FREQ -> freqSheet(service, opts.locale, opts.labels, opts.now)
    RouteFactKey.HOURS -> hoursSheet(service, opts.labels, opts.now)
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
            covers = labels.stopCount(it.toSeq - it.fromSeq + 1),
            concessions = concessionFigures(it.fare, view.header.routeNo),
        )
    }
    val shown = stages.flatMap { stage -> stage.concessions.map { it.klass } }
    return RouteFactSheetView.Fare(stages, ConcessionClass.entries.filter { it in shown })
}

@Serializable
data class StopFares(val adult: String, val concessions: List<ConcessionFigure>)

fun stopFares(fare: String?, routeNo: String? = null): StopFares? {
    if (fare == null || fare.jsTrim().isEmpty()) return null
    return StopFares(formatFare(fare), concessionFigures(fare, routeNo))
}

private fun concessionFigures(adultFare: String, routeNo: String?): List<ConcessionFigure> {
    fun figure(klass: ConcessionClass, fare: String?) =
        fare?.let { ConcessionFigure(klass, "~${formatFare(it)}") }
    return listOfNotNull(
        figure(ConcessionClass.CHILD, estimateChildFare(adultFare)),
        figure(
            ConcessionClass.ELDERLY,
            if (joyYouEligible(routeNo)) estimateElderlyFare(adultFare) else null,
        ),
    )
}

private fun freqSheet(
    service: RouteServiceInfo?,
    locale: Locale,
    labels: RouteFactLabels,
    now: Long?,
): RouteFactSheetView {
    val clock = now?.let(::hongKongClock)
    val days = service?.patterns.orEmpty().map { pattern ->
        FreqDayRow(
            day = dayLabel(pattern, labels),
            bands = pattern.bands.map {
                val isNow = if (clock?.isIn(pattern, it) == true) true else null
                if (it.start == it.end) FreqBandRow(formatServiceTime(it.start), now = isNow)
                else FreqBandRow(
                    hours = formatServiceHours(ServiceHours(it.start, it.end)),
                    headway = formatHeadway(HeadwayRange(it.headwayMin, it.headwayMin), locale),
                    now = isNow,
                )
            },
            today = clock?.isToday(pattern),
        )
    }
    val frequency = formatFrequency(service?.headway, service?.hours, locale)
    return RouteFactSheetView.Freq(days, frequency.takeIf { days.isEmpty() })
}

private fun hoursSheet(service: RouteServiceInfo?, labels: RouteFactLabels, now: Long?): RouteFactSheetView {
    val clock = now?.let(::hongKongClock)
    val days = service?.patterns.orEmpty()
        .map { HoursDayRow(dayLabel(it, labels), it.first, it.last, clock?.isToday(it)) }
    return RouteFactSheetView.Hours(
        days,
        service?.hours?.takeIf { days.isEmpty() }?.let(::formatServiceHours),
    )
}

private const val DAY_MIN = 24 * 60

/** Hong Kong's weekday, Sunday first, and minutes past midnight. */
private class HongKongClock(val day: Int, val minutes: Int) {
    fun isToday(pattern: FreqPattern): Boolean? = if (runs(pattern, day)) true else null

    /** A band past midnight belongs to the day before. */
    fun isIn(pattern: FreqPattern, band: FreqBand): Boolean {
        val start = minutesOf(band.start) ?: return false
        val end = minutesOf(band.end) ?: return false
        return (runs(pattern, day) && minutes in start until end) ||
            (runs(pattern, (day + 6) % 7) && minutes + DAY_MIN in start until end)
    }

    private fun runs(pattern: FreqPattern, day: Int) = pattern.days.getOrElse(day) { false }
}

private fun hongKongClock(now: Long): HongKongClock {
    val local = now.floorDiv(60_000L) + 8 * 60
    val days = local.floorDiv(DAY_MIN.toLong())
    // 1 January 1970 was a Thursday.
    return HongKongClock((days + 4).mod(7), (local - days * DAY_MIN).toInt())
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
    if (pattern.dayType != ServiceDayType.OTHER) return labels.day(pattern.dayType)
    return labels.dayNames.filterIndexed { i, _ -> pattern.days.getOrElse(i) { false } }
        .joinToString(DAY_SEPARATOR)
        .ifEmpty { labels.day(ServiceDayType.OTHER) }
}
