// The Stop detail screen: one place, its poles, and the routes at each.
package hk.nextbus.kernel

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

private const val POLE_SIDE_MIN_SEPARATION_M = 10.0

/** The member a pole is drawn under: itself, or the member it is an alias of. */
fun boardingPoleId(poleId: String, members: List<StopMember>): String =
    members.firstOrNull { it.id == poleId || it.aliasIds.orEmpty().contains(poleId) }?.id ?: poleId

/**
 * A route row, and every route it stands for, first seen first. [row] is the one whose bus comes
 * soonest; a star saved under any of [routeIds] is this row's.
 */
data class StopDetailLine(
    val row: StopDetailRoute,
    val routeIds: List<String>,
    /** The timetable of each of them. */
    val services: List<RouteServiceSummary?> = emptyList(),
)

/**
 * One row per [etaLineKey] at each pole, showing whichever variant comes soonest. The times are not
 * joined: the minibus operator often publishes one bus under two routes.
 */
fun dedupeRoutes(
    routes: List<StopDetailRoute>,
    members: List<StopMember> = emptyList(),
): List<StopDetailLine> =
    routes.groupBy { etaLineKey(it.route) to boardingPoleId(it.stopId, members) }.values.map { rows ->
        StopDetailLine(
            row = rows.reduce { held, row -> if (row.isSoonerThan(held)) row else held },
            routeIds = rows.map { it.route.id }.distinct(),
            services = rows.map { it.route.service },
        )
    }

private fun StopDetailRoute.isSoonerThan(held: StopDetailRoute): Boolean {
    val offered = eta ?: return false
    val next = offered.arrivals.firstOrNull().orEmpty()
    val heldNext = held.eta?.arrivals?.firstOrNull().orEmpty()
    return held.eta == null || (next.isNotEmpty() && (heldNext.isEmpty() || next < heldNext))
}

fun operatorsOf(routes: List<StopDetailRoute>): List<OperatorId> =
    routes.map { it.route.operator }.distinct()

/** The pole the rider came from first, then nearest first. Without distances the order is kept. */
fun orderPoles(
    poles: List<StopMember>,
    arrivedFrom: String?,
    distanceM: Map<String, Double>,
): List<StopMember> = poles.sortedWith { a, b ->
    val da = distanceM[a.id]
    val db = distanceM[b.id]
    when {
        (a.id == arrivedFrom) != (b.id == arrivedFrom) -> if (a.id == arrivedFrom) -1 else 1
        da != null && db != null -> da.compareTo(db)
        else -> 0
    }
}

/** Which side of its same-named group each pole stands on, where the sides are clear. */
fun poleSideOctants(poles: List<PoleDistinctionInput>): Map<String, Int> =
    poles.groupBy { it.heading }.values
        .filter { it.size > 1 }
        .flatMap { group ->
            val octants = sidedOctants(group.map { it.location }).orEmpty()
            octants.mapIndexed { i, octant -> group[i].id to octant }
        }
        .toMap()

private fun centroid(points: List<LatLng>): LatLng =
    LatLng(points.sumOf { it.lat } / points.size, points.sumOf { it.lng } / points.size)

/** Null unless every point is clear of the centre and no two share a direction. */
private fun sidedOctants(points: List<LatLng>): List<Int>? {
    val centre = centroid(points)
    if (points.any { haversineMeters(centre, it) < POLE_SIDE_MIN_SEPARATION_M / 2 }) return null
    val octants = points.map { bearingOctant(initialBearingDeg(centre, it)) }
    return octants.takeIf { it.distinct().size == it.size }
}

/** Groups poles that are all within [maxM] of each other. */
private fun poleUnits(poles: List<PoleDistinctionInput>, maxM: Double): List<List<PoleDistinctionInput>> {
    val units = poles.map { listOf(it) }.toMutableList()
    var i = 0
    while (i < units.size) {
        var j = i + 1
        while (j < units.size) {
            val together = units[i].all { p ->
                units[j].all { q -> haversineMeters(p.location, q.location) <= maxM }
            }
            if (together) units[i] = units[i] + units.removeAt(j) else j++
        }
        i++
    }
    return units
}

@Serializable
data class PoleDistinctionInput(
    val id: String,
    val location: LatLng,
    val heading: String,
    val name: String = "",
)

/** What tells a pole from its neighbours of the same heading. */
@Serializable
data class PoleDistinction(
    val name: String? = null,
    val octant: Int? = null,
    /** Too close together to tell apart: ask the rider to check the sign. */
    val crowded: Boolean? = null,
)

/** By side first, then by the pole's own name, then only that they are crowded. */
fun poleDistinctions(poles: List<PoleDistinctionInput>): Map<String, PoleDistinction> {
    val out = LinkedHashMap<String, PoleDistinction>()
    for (group in poles.groupBy { it.heading }.values) {
        if (group.size < 2) continue
        val octants = sidedOctants(group.map { it.location })
        if (octants != null) {
            group.forEachIndexed { i, pole -> out[pole.id] = PoleDistinction(octant = octants[i]) }
            continue
        }
        if (group.distinctBy { poleNameKey(it.name) }.size == group.size) {
            group.forEach { out[it.id] = PoleDistinction(name = it.name) }
            continue
        }
        val units = poleUnits(group, POLE_SIDE_MIN_SEPARATION_M)
        val unitOctants =
            if (units.size > 1) sidedOctants(units.map { unit -> centroid(unit.map { it.location }) })
            else null
        units.forEachIndexed { i, unit ->
            val octant = unitOctants?.get(i)
            val crowded = unit.size > 1
            if (octant != null || crowded) {
                unit.forEach {
                    out[it.id] = PoleDistinction(octant = octant, crowded = crowded.takeIf { c -> c })
                }
            }
        }
    }
    return out
}

/**
 * Draw [groups] when [grouped], otherwise [rows]. Then [notRunning] under one heading: the lines the
 * timetable says are not running now, from every pole, the next to start first. They are in neither.
 */
@Serializable
data class PlaceDetailView(
    val name: StopCodeSplit,
    val summary: String,
    val bearingDeg: Double? = null,
    val grouped: Boolean,
    val groups: List<PlaceGroup>,
    val rows: List<PlaceRouteRow>,
    val notRunning: List<PlaceRouteRow>,
    /** What is leaving soon from any pole. Absent when there is too little to draw. */
    val axis: DepartureAxis? = null,
    /** The rider's own lines here, soonest first. They are in the lists below too. */
    val saved: List<PlaceRouteRow>,
    val pins: List<MapPin>,
    val incomplete: Boolean,
)

@Serializable
data class PlaceGroup(
    val poleId: String,
    val heading: String,
    /** The mark on its pin: see [MapPin.mark]. */
    val mark: Int? = null,
    val distinctName: String? = null,
    val crowded: Boolean,
    val walk: String? = null,
    val rows: List<PlaceRouteRow>,
)

@Serializable
data class PlaceRouteRow(
    /** The route to open: the one whose bus the row is showing. */
    val routeId: String,
    /** Every route this row stands for. It is starred if any of them is saved at this pole. */
    val routeIds: List<String>,
    val stopId: String,
    val operator: OperatorId,
    val routeNo: String,
    val destination: String,
    val remark: RemarkView? = null,
    val service: ServiceMark? = null,
    /** Absent when the caller did not say what is saved. */
    val saved: Boolean? = null,
    /** The code on its pole: only in [PlaceDetailView.saved], which has no headings to say it. */
    val kerb: String? = null,
    val readout: PlaceRowReadout,
)

/** When a line runs, if not all day and every day. [night] picks the icon. */
@Serializable
data class ServiceMark(val night: Boolean, val text: String)

@Serializable
sealed interface PlaceRowReadout {
    @Serializable
    @SerialName("eta")
    data class Reading(val label: EtaLabelParts, val urgency: EtaUrgency, val stale: Boolean) :
        PlaceRowReadout

    /** Not running: when it next sets off, as "from" or a day, and a time. */
    @Serializable
    @SerialName("starts")
    data class Starts(val day: String, val time: String) : PlaceRowReadout

    @Serializable
    @SerialName("headway")
    data class Headway(val text: String) : PlaceRowReadout

    @Serializable
    @SerialName("none")
    data object None : PlaceRowReadout
}

/** The words this screen joins together; the kernel owns the order, the app owns the language. */
class PlaceDetailLabels(
    val operator: (OperatorId) -> String,
    /** "Served by". */
    val servedBy: String,
    val routeCount: (Int) -> String,
    /** "north side", for an octant counted clockwise from 0 at north. */
    val side: (octant: Int) -> String,
    val service: ServiceLabels,
)

/** [now] is epoch milliseconds, [here] the rider, [arrivedFromPole] the pole they tapped. */
data class PlaceDetailOptions(
    val locale: Locale,
    val now: Long,
    val labels: PlaceDetailLabels,
    val policy: ResolvedClientPolicy = CLIENT_POLICY_DEFAULTS,
    val here: LatLng? = null,
    val arrivedFromPole: String? = null,
    /** Favourite keys. Null means not known yet, not that there are none. */
    val saved: Collection<String>? = null,
)

fun placeDetailView(detail: StopDetail, opts: PlaceDetailOptions): PlaceDetailView {
    val (locale, _, labels) = opts
    val members = detail.members
    val routes = dedupeRoutes(detail.routes, members)
    val poleDistance = opts.here
        ?.let { here -> members.associate { it.id to haversineMeters(here, it.location) } }
        .orEmpty()
    val grouped = members.size > 1
    val lines = routes.map { placeLine(it, detail, opts) }
    val (running, idle) = lines.partition { it.starts == null }
    val byPole = running.groupBy({ it.poleId }, { it.view })
    val shown = orderPoles(
        members,
        opts.arrivedFromPole?.let { boardingPoleId(it, members) },
        poleDistance,
    ).filter { it.id in byPole }
    val cues = poleDistinctions(
        shown.map {
            PoleDistinctionInput(
                id = it.id,
                location = it.location,
                heading = poleHeading(it, locale, labels),
                name = displayName(it.name[locale]).label,
            )
        },
    )
    val codes = if (!grouped) emptyMap() else members.associate { it.id to poleFlagCode(it.name, locale) }
    val pins = placePins(detail, locale)
    return PlaceDetailView(
        name = displayName(detail.stop.name[locale]),
        summary = placeSummary(detail.stop, routes.map { it.row }, poleDistance.values, opts),
        bearingDeg = detail.stop.bearingDeg,
        grouped = grouped,
        groups = if (!grouped) emptyList() else shown.map { member ->
            val cue = cues[member.id]
            val side = cue?.octant?.let { " · ${labels.side(it)}" }.orEmpty()
            PlaceGroup(
                poleId = member.id,
                heading = poleHeading(member, locale, labels) + side,
                mark = pins.find { member.id in it.ids }?.mark,
                distinctName = cue?.name,
                crowded = cue?.crowded == true,
                walk = poleDistance[member.id]?.let { formatWalk(it, locale) },
                rows = byPole.getValue(member.id),
            )
        },
        rows = if (grouped) emptyList() else running.map { it.view },
        notRunning = idle.sortedBy { it.starts }.map { it.view },
        axis = departureAxis(running.map { it.departure(codes[it.poleId]) }, opts.now, locale),
        saved = lines.filter { it.view.saved == true }.sortedWith(SOONEST).map { it.view.copy(kerb = codes[it.poleId]) },
        pins = pins,
        incomplete = !detail.failed.isNullOrEmpty(),
    )
}

private fun poleHeading(member: StopMember, locale: Locale, labels: PlaceDetailLabels): String {
    val code = poleFlagCode(member.name, locale)
    return labels.operator(member.operator) + if (code.isNullOrEmpty()) "" else " · $code"
}

/** A lone stop is one unlabelled pin. */
private fun placePins(detail: StopDetail, locale: Locale): List<MapPin> {
    val members = detail.members
    if (members.size < 2) {
        val pin = MapPoint(detail.stop.id, detail.stop.location, members.firstOrNull()?.operator)
        return mergeCoincidentPins(listOf(pin))
    }
    return markPins(
        mergeCoincidentPins(members.map { MapPoint(it.id, it.location, it.operator, poleFlagCode(it.name, locale)) }),
    )
}

private fun placeSummary(
    stop: Stop,
    routes: List<StopDetailRoute>,
    distances: Collection<Double>,
    opts: PlaceDetailOptions,
): String {
    val (locale, _, labels) = opts
    val operators = operatorsOf(routes)
    val placeDistance = opts.here?.let { haversineMeters(it, stop.location) }
    val nearest = distances.minOrNull() ?: placeDistance
    val walk =
        if (distances.size > 1) formatWalkRange(distances.min(), distances.max(), locale)
        else placeDistance?.let { formatWalk(it, locale) }
    return listOfNotNull(
        stop.bearingDeg?.let { formatBearing(it, locale) },
        if (operators.isEmpty()) null
        else "${labels.servedBy} ${operators.joinToString(", ") { labels.operator(it) }}",
        labels.routeCount(routes.size),
        if (nearest == null || walk == null) null else "${formatDistance(nearest)} · $walk",
    ).joinToString("  ·  ")
}

/** A row, and what orders it: [starts] is when a line that is not running next sets off. */
private class PlaceLine(
    val poleId: String,
    val arrivalIso: String?,
    val starts: Long?,
    val view: PlaceRouteRow,
) {
    val rank: Int = when {
        arrivalIso != null -> 0
        view.readout is PlaceRowReadout.Headway -> 1
        starts != null -> 2
        else -> 3
    }

    fun departure(kerb: String?) = DepartureInput(
        routeId = view.routeId,
        stopId = view.stopId,
        operator = view.operator,
        routeNo = view.routeNo,
        destination = view.destination,
        kerb = kerb,
        arrivalIso = arrivalIso,
        saved = view.saved,
    )
}

private val SOONEST = compareBy<PlaceLine>({ it.rank }, { it.arrivalIso.orEmpty() }, { it.starts ?: 0 })

/** A bus on its way always wins over the timetable. */
private fun placeLine(line: StopDetailLine, detail: StopDetail, opts: PlaceDetailOptions): PlaceLine {
    val arrivalIso = nextArrival(line.row.eta, opts.now, opts.policy.dueUnderSec)
    val starts =
        if (arrivalIso != null) null
        else nextServiceStart(line.services, opts.now, detail.holidays.orEmpty())
    val poleId = boardingPoleId(line.row.stopId, detail.members)
    return PlaceLine(poleId, arrivalIso, starts, placeRouteRow(line, starts, opts))
}

private fun placeRouteRow(line: StopDetailLine, starts: Long?, opts: PlaceDetailOptions): PlaceRouteRow {
    val row = line.row
    val route = row.route
    val frequency = formatFrequency(route.service?.headway, route.service?.hours, opts.locale)
    return PlaceRouteRow(
        routeId = route.id,
        routeIds = line.routeIds,
        stopId = row.stopId,
        operator = route.operator,
        routeNo = route.routeNo,
        destination = displayName(route.destination[opts.locale]).label,
        remark = remarkView(row.eta?.remark, opts.locale, row.eta?.remarkKind),
        service = servicePattern(route.routeNo, line.services)
            ?.let { ServiceMark(it.night, serviceNote(it, opts.labels.service)) },
        saved = opts.saved?.let { saved ->
            line.routeIds.any { formatFavoriteRouteKey(row.stopId, it) in saved }
        },
        readout = when {
            starts != null -> serviceStartText(starts, opts.now, opts.labels.service)
                .let { PlaceRowReadout.Starts(it.day, it.time) }
            row.eta != null -> etaReadout(row.eta, opts.locale, opts.now, opts.policy)
                .let { PlaceRowReadout.Reading(it.label, it.urgency, it.stale) }
            frequency != null -> PlaceRowReadout.Headway(frequency)
            else -> PlaceRowReadout.None
        },
    )
}

@Serializable
data class MapPoint(
    val id: String,
    val location: LatLng,
    val operator: OperatorId? = null,
    val label: String? = null,
)

/** [operator] is absent when the poles under this pin do not share one. */
@Serializable
data class MapPin(
    val ids: List<String>,
    val location: LatLng,
    val operator: OperatorId? = null,
    val label: String? = null,
    /** Which of its company's pins this is, from 1 by code. Absent where the livery alone tells it apart. */
    val mark: Int? = null,
)

/** Numbers each company's pins where it has more than one. The order never depends on the rider. */
private fun markPins(pins: List<MapPin>): List<MapPin> {
    val order = compareBy<MapPin>({ it.label.orEmpty() }, { it.ids.first() })
    return pins.map { pin ->
        val alike = pins.filter { it.operator == pin.operator }.sortedWith(order)
        if (alike.size < 2) pin else pin.copy(mark = alike.indexOf(pin) + 1)
    }
}

/** Poles published at one coordinate share a pin. */
fun mergeCoincidentPins(points: List<MapPoint>): List<MapPin> =
    points.groupBy { it.location }.map { (location, here) ->
        MapPin(
            ids = here.map { it.id },
            location = location,
            operator = here.first().operator.takeIf { first -> here.all { it.operator == first } },
            label = here.mapNotNull { it.label }.distinct().joinToString(" · ").ifEmpty { null },
        )
    }
