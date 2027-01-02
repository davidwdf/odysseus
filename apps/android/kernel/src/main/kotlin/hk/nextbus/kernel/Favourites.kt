package hk.nextbus.kernel

import kotlin.math.max
import kotlinx.serialization.Serializable

/** The version of the keys this build saves; stamp it beside them. */
const val FAVOURITE_KEY_VERSION = 2

/** Brings saved keys up to date. Entries it cannot read are kept as they are, never dropped. */
fun migrateFavouriteKeys(saved: List<Any?>, fromVersion: Int?): List<Any?> {
    if ((fromVersion ?: 0) >= FAVOURITE_KEY_VERSION) return saved
    return saved
        .flatMap { entry -> (entry as? String)?.let(::expandLegacyFavoriteKey) ?: listOf(entry) }
        .distinct()
}

fun migrateRecentStops(saved: List<String>, fromVersion: Int?): List<String> =
    if ((fromVersion ?: 0) >= FAVOURITE_KEY_VERSION) saved
    else saved.mapNotNull(::migrateStopId).distinct()

@Serializable
data class StoredPreferences<A>(
    val appearance: A,
    val localeOverride: Locale? = null,
    val favoriteRoutes: List<String>,
    val recentRoutes: List<String>,
    val recentStops: List<String>,
)

/** A three-way merge: a key either writer deleted since [base] stays deleted. */
fun mergeSavedKeys(base: List<String>, mine: List<String>, theirs: List<String>): List<String> {
    val deleted = base.toSet() - mine.intersect(theirs.toSet())
    return (theirs + mine).distinct().filter { it !in deleted }
}

fun <A> mergePreferences(
    base: StoredPreferences<A>?,
    mine: StoredPreferences<A>,
    theirs: StoredPreferences<A>?,
): StoredPreferences<A> {
    if (theirs == null) return mine
    val ancestor = base ?: mine
    fun recents(list: (StoredPreferences<A>) -> List<String>): List<String> =
        if (list(mine) == base?.let(list).orEmpty()) list(theirs) else list(mine)
    return StoredPreferences(
        appearance =
            if (mine.appearance == ancestor.appearance) theirs.appearance else mine.appearance,
        localeOverride =
            if (mine.localeOverride == ancestor.localeOverride) theirs.localeOverride
            else mine.localeOverride,
        favoriteRoutes = mergeSavedKeys(
            base?.favoriteRoutes.orEmpty(),
            mine.favoriteRoutes,
            theirs.favoriteRoutes,
        ),
        recentRoutes = recents { it.recentRoutes },
        recentStops = recents { it.recentStops },
    )
}

/** The poles to load for a set of saved keys. */
fun favouritePoleIds(saved: List<String>): List<String> =
    saved.mapNotNull { parseFavoriteRouteKey(it)?.stopId }.distinct()

/** [places] are the loaded places for [favouritePoleIds]; two poles may bring back the same one. */
data class FavouritesInput(val saved: List<String>, val places: List<StopDetail>)

/** One card per place, holding only the saved routes. */
fun favouritesView(input: FavouritesInput, opts: StopCardOptions): List<StopCardView> =
    input.places.distinctBy { it.stop.id }.map { detail ->
        val rows = savedRows(detail.routes, input.saved.toSet(), opts)
        val shown = rows.take(opts.policy.maxRows)
        StopCardView(
            stopId = detail.stop.id,
            name = displayName(detail.stop.name[opts.locale]),
            caption = stopCardCaption(null, detail.stop.bearingDeg, opts.locale),
            bearingDeg = detail.stop.bearingDeg,
            rows = shown,
            remaining = max(0, rows.size - shown.size),
            incomplete = !detail.failed.isNullOrEmpty(),
        )
    }

/** The saved routes at one place: live first and soonest, then timetabled, then silent. */
fun savedRows(
    routes: List<StopDetailRoute>,
    saved: Set<String>,
    opts: StopCardOptions,
): List<StopCardRow> {
    fun savedAs(row: StopDetailRoute, ids: List<String>) =
        ids.map { formatFavoriteRouteKey(row.stopId, it) }.find { it in saved }?.let { row to it }
    // A minibus favourite is the line, so it covers every route that shares its row on the stop screen.
    val (minibuses, buses) = routes.partition { it.route.operator == OperatorId.GMB }
    return (buses.mapNotNull { savedAs(it, listOf(it.route.id)) } +
        dedupeRoutes(minibuses).mapNotNull { savedAs(it.row, it.routeIds) })
        .map { (row, key) -> nextArrival(row.eta, opts).orEmpty() to favouriteRow(row, opts).copy(favourite = key) }
        .sortedWith(compareBy({ (_, row) -> readoutRank(row) }, { (due, _) -> due }))
        .map { (_, row) -> row.copy(saved = true) }
}

private fun nextArrival(eta: Eta?, opts: StopCardOptions): String? =
    nextArrival(eta, opts.now, opts.policy.dueUnderSec)

private fun readoutRank(row: StopCardRow): Int = when (row.label) {
    is EtaLabelParts.Due, is EtaLabelParts.Mins -> 0
    is EtaLabelParts.Headway -> 1
    else -> 2
}

private fun favouriteRow(row: StopDetailRoute, opts: StopCardOptions): StopCardRow {
    val route = row.route
    val timetable = formatFrequency(route.service?.headway, route.service?.hours, opts.locale)
        ?.let(EtaLabelParts::Headway)
        ?: EtaLabelParts.None
    return cardRow(
        routeId = route.id,
        stopId = row.stopId,
        operator = route.operator,
        routeNo = route.routeNo,
        destination = headsign(route.destination, opts.locale),
        remark = remarkView(row.eta?.remark, opts.locale, row.eta?.remarkKind),
        readout = row.eta?.let { etaReadout(it, opts.locale, opts.now, opts.policy) }
            ?: EtaReadout(timetable, EtaUrgency.NONE, stale = false),
    )
}

// Hashtags: labels on saved lines, each kept as `<saved key>#<tag>` in the order they were added.

/** In characters as a reader counts them. */
private const val TAG_MAX = 20

/** What the rider typed, as a tag. Null when nothing is left of it. */
fun cleanTag(typed: String): String? {
    val words = typed.replace(HASH, " ").trim().split(SPACES).joinToString(" ")
    val end = if (words.codePointCount(0, words.length) > TAG_MAX) words.offsetByCodePoints(0, TAG_MAX) else words.length
    return words.substring(0, end).trim().ifEmpty { null }
}

private val HASH = Regex("[#＃]")
private val SPACES = Regex("\\s+")

/** Every tag, in the order they were first used. */
fun tagsInUse(tags: List<String>): List<String> = tags.map { it.substringAfterLast('#') }.distinct()

/** One saved line's tags. */
fun tagsOf(tags: List<String>, key: String): List<String> =
    tags.filter { it.substringBeforeLast('#') == key }.map { it.substringAfterLast('#') }

/** Puts a tag on a saved line, or takes it off. "School" is the same tag as a "school" already in use. */
fun toggleTag(tags: List<String>, key: String, typed: String): List<String> {
    val clean = cleanTag(typed) ?: return tags
    val entry = "$key#${tagsInUse(tags).find { it.equals(clean, ignoreCase = true) } ?: clean}"
    return if (entry in tags) tags - entry else tags + entry
}

/** Without the tags of a line that is no longer saved. */
fun untag(tags: List<String>, key: String): List<String> = tags.filter { it.substringBeforeLast('#') != key }
