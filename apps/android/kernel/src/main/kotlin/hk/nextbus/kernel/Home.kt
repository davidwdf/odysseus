// Home: what is around the rider with their own lines first, and everything they saved.
package hk.nextbus.kernel

import kotlinx.serialization.Serializable

/** How many badges a card shows before "+N". */
const val HOME_CHIPS_COLLAPSED = 6

/** How far a saved place can be and still be around the rider. */
const val HOME_NEAR_M = 500

/** How many buses the nearest place shows when the rider saved fewer there. */
const val HOME_NEXT_ROWS = 3

/** With less than this to spare, in minutes, the rider has to leave now. */
const val CATCH_TIGHT_UNDER_MIN = 3

/**
 * A number as a badge with no time. [stopId] is the pole it boards at, or the first of them. [routeId] is absent when
 * several lines here share the number: the badge opens the stop, which tells them apart.
 */
@Serializable
data class HomeChip(
    val routeId: String? = null,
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

/**
 * The rider's next bus: saved, close by and still catchable. [leaveInMin] is absent when the answer is to leave now.
 */
@Serializable
data class HomeHero(val row: StopCardRow, val stop: StopCodeSplit, val walk: String, val leaveInMin: Int? = null)

/** How many saved lines are too far off to be around the rider, and how far the first of them is. */
@Serializable
data class HomeElsewhere(val count: Int, val caption: String)

/**
 * [anchor] is the nearest place, to say where the rider is. [places] are nearest first, and the [hero]'s row is not
 * repeated on its card.
 */
@Serializable
data class NearView(
    val anchor: StopCodeSplit? = null,
    val hero: HomeHero? = null,
    val places: List<HomeCard>,
    val elsewhere: HomeElsewhere? = null,
)

/** A saved line under a hashtag, which cuts across places, so each row says where it is. */
@Serializable
data class TaggedRow(val row: StopCardRow, val stop: StopCodeSplit, val caption: String, val location: LatLng)

/**
 * [saved] are favourite keys and [places] the places they resolve to. [at] is the rider, only where it was
 * measured: without it nothing says how far. [tags] are hashtags as [toggleTag] keeps them. [board] is the nearest
 * place with its times, given only with [at].
 */
data class HomeInput(
    val saved: Collection<String>,
    val places: List<StopDetail>,
    val nearby: List<BoardPlace>,
    val at: LatLng? = null,
    val tags: List<String> = emptyList(),
    val board: StopDetail? = null,
)

/**
 * Places by distance, with the rider's own lines first at each. A place never moves because a bus came closer: only
 * the hero changes. Without a measured position the saved places lead, soonest first.
 */
fun nearView(input: HomeInput, opts: StopCardOptions): NearView {
    val (saved, places, nearby, at, tags, board) = input
    val keys = saved.toSet()
    val around = nearby.associateBy { it.stop.id }
    // The board knows the times of every line there, so it stands in for the same place among the saved.
    val details = (places + listOfNotNull(board)).associateBy { it.stop.id }
    val known = details.values.map { detail ->
        val card = savedCard(detail, keys, tags, at, opts, fill = if (detail === board) HOME_NEXT_ROWS else 0)
        if (at == null) return@map Placed(card, 0.0)
        // Its nearest pole's distance, where the list around the rider has measured it: what the others say too.
        val measured = around[detail.stop.id]?.distanceM
            ?: return@map Placed(card, haversineMeters(at, detail.stop.location))
        Placed(card.copy(caption = stopCardCaption(measured, detail.stop.bearingDeg, opts.locale)), measured)
    }
    val (close, far) = known.partition { at == null || it.metres <= HOME_NEAR_M }
    val others = around.values.filter { it.stop.id !in details }
        .map { Placed(nearbyCard(it, measured = at != null, opts), it.distanceM) }
    val near = (close.sortedBy { soonest(it.card) } + others)
        .let { all -> if (at == null) all else all.sortedBy { it.metres } }

    val next = near.flatMap { (card) -> card.rows.map { card to it } }
        .filter { (_, row) -> row.saved == true && row.catch != null }
        .minByOrNull { (_, row) -> soonest(row) }
    val unseen = far.filter { it.card.rows.isNotEmpty() }
    return NearView(
        anchor = near.firstOrNull()?.takeIf { at != null }?.card?.name,
        hero = if (at == null) null else next?.let { (card, row) -> heroOf(row, card, at, opts) },
        places = near.map { (card) ->
            if (card === next?.first) card.copy(rows = card.rows.filter { it !== next.second }) else card
        },
        elsewhere = unseen.minOfOrNull { it.metres }?.let { nearest ->
            HomeElsewhere(unseen.sumOf { it.card.rows.size }, formatDistance(nearest))
        },
    )
}

private data class Placed(val card: HomeCard, val metres: Double)

private fun heroOf(row: StopCardRow, card: HomeCard, at: LatLng, opts: StopCardOptions): HomeHero {
    // The same walk its band was worked out from, so the three figures add up.
    val metres = haversineMeters(at, card.location)
    val spare = soonest(row).toInt() - walkMinutes(metres)
    return HomeHero(row, card.name, formatWalk(metres, opts.locale), spare.takeIf { row.catch != CatchBand.TIGHT })
}

/** Everything saved, or what has one hashtag, soonest first, whatever place it is at. */
fun tagView(input: HomeInput, tag: String?, opts: StopCardOptions): List<TaggedRow> {
    val keys = input.saved.filter { tag == null || tag in tagsOf(input.tags, it) }.toSet()
    return input.places.distinctBy { it.stop.id }
        .map { savedCard(it, keys, input.tags, input.at, opts) }
        .flatMap { card -> card.rows.map { TaggedRow(it, card.name, card.caption, card.location) } }
        .sortedBy { soonest(it.row) }
}

/** Where the rider saved fewer than [fill] lines, the next buses to leave make up the rows. */
private fun savedCard(
    detail: StopDetail,
    keys: Set<String>,
    tags: List<String>,
    at: LatLng?,
    opts: StopCardOptions,
    fill: Int = 0,
): HomeCard {
    val mine = savedRows(detail.routes, keys, opts)
    val rows = mine + nextRows(detail, mine, fill - mine.size, opts)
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

/** The next [count] lines to leave besides [mine], and only those with a bus on its way. */
private fun nextRows(detail: StopDetail, mine: List<StopCardRow>, count: Int, opts: StopCardOptions): List<StopCardRow> {
    if (count <= 0) return emptyList()
    val every = detail.routes.map { formatFavoriteRouteKey(it.stopId, it.route.id) }.toSet()
    // One line can board at two kerbs, or have a second version: the soonest speaks for it.
    fun lineAt(row: StopCardRow) = Triple(row.operator, row.routeNo, row.headline)
    val seen = mine.map(::lineAt).toSet()
    return savedRows(detail.routes, every, opts)
        .filter { (it.label is EtaLabelParts.Due || it.label is EtaLabelParts.Mins) && lineAt(it) !in seen }
        .distinctBy(::lineAt)
        .take(count)
        .map { it.copy(favourite = null, saved = null) }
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
    val numbers = chips.groupBy { it.operator to it.routeNo }.values
        .map { alike -> alike.singleOrNull() ?: alike.first().copy(routeId = null) }
    val more = numbers.drop(HOME_CHIPS_COLLAPSED)
    return HomeCard(
        stopId = stop.id,
        location = stop.location,
        name = displayName(stop.name[locale]),
        caption = stopCardCaption(distanceM, stop.bearingDeg, locale),
        bearingDeg = stop.bearingDeg,
        rows = rows,
        chips = numbers.take(HOME_CHIPS_COLLAPSED),
        moreChips = more,
        chipsMore = more.size + ((lines ?: 0) - chips.size).coerceAtLeast(0),
        incomplete = !failed.isNullOrEmpty(),
    )
}

/** Only a bus with a figure can be caught: "Due" is already at the pole, and a timetable is not a bus. */
private fun catchBand(row: StopCardRow, walk: Int?): CatchBand? {
    if (row.saved != true) return null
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
