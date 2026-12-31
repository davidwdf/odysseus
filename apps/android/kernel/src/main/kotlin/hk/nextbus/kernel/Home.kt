// Home: the rider's own stops and the ones around them, as one board.
package hk.nextbus.kernel

import kotlinx.serialization.Serializable

/** How many badges a card shows before "+N". */
const val HOME_CHIPS_COLLAPSED = 6

/** With less than this to spare, in minutes, the rider has to leave now. */
const val CATCH_TIGHT_UNDER_MIN = 3

/** A line as a badge with no time. [stopId] is the pole it boards at, or the first of them. */
@Serializable
data class HomeChip(
    val routeId: String,
    val stopId: String,
    val operator: OperatorId,
    val routeNo: String,
)

/**
 * A place: [rows] are the lines the rider saved there, with times, and [chips] the rest of its lines.
 * [chipsMore] counts what is not drawn: [moreChips], and any the data does not name.
 */
@Serializable
data class HomeCard(
    val stopId: String,
    val location: LatLng,
    val name: StopCodeSplit,
    val caption: String,
    val bearingDeg: Double? = null,
    val rows: List<StopCardRow>,
    val remaining: Int = 0,
    val chips: List<HomeChip>,
    val moreChips: List<HomeChip>,
    val chipsMore: Int,
    val incomplete: Boolean,
)

/** In order. A place is in one section only. [anchor] is the nearest place, to say where the rider is. */
@Serializable
data class HomeSections(
    val anchor: StopCodeSplit? = null,
    /** Saved, and the rider can still walk there in time. */
    val catch: List<HomeCard>,
    val saved: List<HomeCard>,
    val nearby: List<HomeCard>,
)

/** [saved] are favourite keys and [places] the places they resolve to; [at] is the rider, if known. */
data class HomeInput(
    val saved: Collection<String>,
    val places: List<StopDetail>,
    val nearby: List<BoardPlace>,
    val at: LatLng? = null,
)

fun homeView(input: HomeInput, opts: StopCardOptions): HomeSections {
    val keys = input.saved.toSet()
    val places = input.places.distinctBy { it.stop.id }
    val (catchable, rest) = places
        .map { savedCard(it, keys, input.at, opts) }
        .sortedBy(::soonest)
        .partition { card -> card.rows.any { it.catch != null } }
    val mine = places.map { it.stop.id }.toSet()
    val nearby = input.nearby
        .sortedBy { it.distanceM }
        .filter { it.stop.id !in mine }
        .map { nearbyCard(it, opts) }
    return HomeSections(nearby.firstOrNull()?.name, catchable, rest, nearby)
}

private fun savedCard(
    detail: StopDetail,
    keys: Set<String>,
    at: LatLng?,
    opts: StopCardOptions,
): HomeCard {
    val rows = savedRows(detail.routes, keys, opts)
    val savedIds = rows.map { it.routeId }.toSet()
    val savedLines = detail.routes.map { it.route }.filter { it.id in savedIds }.map(::etaLineKey).toSet()
    val distanceM = at?.let { haversineMeters(it, detail.stop.location) }
    val walk = distanceM?.let(::walkMinutes)
    return homeCard(
        stop = detail.stop,
        distanceM = distanceM,
        rows = rows.map { it.copy(catch = catchBand(it, walk)) },
        chips = detail.routes
            .distinctBy { etaLineKey(it.route) }
            .filter { etaLineKey(it.route) !in savedLines }
            .map { HomeChip(it.route.id, it.stopId, it.route.operator, it.route.routeNo) },
        lines = null,
        failed = detail.failed,
        locale = opts.locale,
    )
}

private fun nearbyCard(place: BoardPlace, opts: StopCardOptions): HomeCard = homeCard(
    stop = place.stop,
    distanceM = place.distanceM,
    rows = emptyList(),
    chips = place.lines?.distinctBy { it.routeId }?.map { HomeChip(it.routeId, it.stopId, it.operator, it.routeNo) }
        ?: place.etas.distinctBy(::etaLineKey).map { HomeChip(it.routeId, it.stopId, it.operator, it.routeNo) },
    lines = place.routeCount,
    failed = place.failed,
    locale = opts.locale,
)

private fun homeCard(
    stop: Stop,
    distanceM: Double?,
    rows: List<StopCardRow>,
    chips: List<HomeChip>,
    lines: Int?,
    failed: List<EtaFailure>?,
    locale: Locale,
): HomeCard {
    val more = chips.drop(HOME_CHIPS_COLLAPSED)
    return HomeCard(
        stopId = stop.id,
        location = stop.location,
        name = displayName(stop.name[locale]),
        caption = stopCardCaption(distanceM, stop.bearingDeg, locale),
        bearingDeg = stop.bearingDeg,
        rows = rows,
        chips = chips.take(HOME_CHIPS_COLLAPSED),
        moreChips = more,
        chipsMore = more.size + ((lines ?: 0) - chips.size).coerceAtLeast(0),
        incomplete = !failed.isNullOrEmpty(),
    )
}

/** Only a bus with a figure can be caught: "Due" is already at the pole, and a timetable is not a bus. */
private fun catchBand(row: StopCardRow, walk: Int?): CatchBand? {
    val minutes = (row.label as? EtaLabelParts.Mins)?.value ?: return null
    val slack = minutes - (walk ?: return null)
    return when {
        slack < 0 -> null
        slack < CATCH_TIGHT_UNDER_MIN -> CatchBand.TIGHT
        else -> CatchBand.COMFORTABLE
    }
}

/** The first row is the soonest. After the live ones: a timetable, a dash, then nothing saved. */
private fun soonest(card: HomeCard): Long = when (val label = card.rows.firstOrNull()?.label) {
    null -> Long.MAX_VALUE
    is EtaLabelParts.Due -> 0
    is EtaLabelParts.Mins -> label.value.toLong()
    is EtaLabelParts.Headway -> Long.MAX_VALUE - 2
    else -> Long.MAX_VALUE - 1
}
