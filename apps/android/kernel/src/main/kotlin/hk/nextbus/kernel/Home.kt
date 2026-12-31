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

/** A saved line under a hashtag, which cuts across places, so each row says where it is. */
@Serializable
data class TaggedRow(val row: StopCardRow, val stop: StopCodeSplit, val caption: String, val location: LatLng)

/**
 * [saved] are favourite keys and [places] the places they resolve to. [at] is the rider, only where it was
 * measured: without it nothing says how far. [tags] are hashtags as [toggleTag] keeps them.
 */
data class HomeInput(
    val saved: Collection<String>,
    val places: List<StopDetail>,
    val nearby: List<BoardPlace>,
    val at: LatLng? = null,
    val tags: List<String> = emptyList(),
)

fun homeView(input: HomeInput, opts: StopCardOptions): HomeSections {
    val keys = input.saved.toSet()
    val places = input.places.distinctBy { it.stop.id }
    val (catchable, rest) = places
        .map { savedCard(it, keys, input.tags, input.at, opts) }
        .sortedBy(::soonest)
        .partition { card -> card.rows.any { it.catch != null } }
    val mine = places.map { it.stop.id }.toSet()
    val around = input.nearby.sortedBy { it.distanceM }
    val nearby = around.filter { it.stop.id !in mine }.map { nearbyCard(it, measured = input.at != null, opts) }
    // A saved place included: this is where the rider is, not what a section shows.
    val anchor = around.firstOrNull()?.takeIf { input.at != null }
    return HomeSections(anchor?.let { displayName(it.stop.name[opts.locale]) }, catchable, rest, nearby)
}

/** Everything the rider gave one hashtag, soonest first, whatever place it is at. */
fun tagView(input: HomeInput, tag: String, opts: StopCardOptions): List<TaggedRow> {
    val keys = input.saved.filter { tag in tagsOf(input.tags, it) }.toSet()
    return input.places.distinctBy { it.stop.id }
        .map { savedCard(it, keys, input.tags, input.at, opts) }
        .flatMap { card -> card.rows.map { TaggedRow(it, card.name, card.caption, card.location) } }
        .sortedBy { soonest(it.row) }
}

private fun savedCard(
    detail: StopDetail,
    keys: Set<String>,
    tags: List<String>,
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
        rows = rows.map { row ->
            row.copy(
                catch = catchBand(row, walk),
                tags = row.favourite?.let { tagsOf(tags, it) }.orEmpty().ifEmpty { null },
            )
        },
        chips = detail.routes
            .distinctBy { etaLineKey(it.route) }
            .filter { etaLineKey(it.route) !in savedLines }
            .map { HomeChip(it.route.id, it.stopId, it.route.operator, it.route.routeNo) },
        lines = null,
        failed = detail.failed,
        locale = opts.locale,
    )
}

private fun nearbyCard(place: BoardPlace, measured: Boolean, opts: StopCardOptions): HomeCard = homeCard(
    stop = place.stop,
    distanceM = place.distanceM.takeIf { measured },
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
private fun soonest(card: HomeCard): Long = card.rows.firstOrNull()?.let(::soonest) ?: Long.MAX_VALUE

private fun soonest(row: StopCardRow): Long = when (val label = row.label) {
    is EtaLabelParts.Due -> 0
    is EtaLabelParts.Mins -> label.value.toLong()
    is EtaLabelParts.Headway -> Long.MAX_VALUE - 2
    else -> Long.MAX_VALUE - 1
}
