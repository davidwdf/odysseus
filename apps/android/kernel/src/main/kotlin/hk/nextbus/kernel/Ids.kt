// The id grammar. Ids are opaque everywhere else: read a field, never a piece of an id. These parsers
// are for the code that mints ids and for bringing old saved favourites forward.
package hk.nextbus.kernel

import kotlinx.serialization.Serializable

private const val PLACE_PREFIX = "P:"

/** Printable ASCII, less the grammar's own `+`, `:` and `|`. */
private val ID_CHARS = Regex("[\\x21-\\x2a\\x2c-\\x39\\x3b-\\x7b\\x7d-\\x7e]+")
private val OPERATOR = Regex("[A-Z][A-Z0-9]{1,7}")

@Serializable
data class StopIdParts(val operator: OperatorId, val rawId: String)

@Serializable
data class RouteIdParts(
    val operator: OperatorId,
    val routeNo: String,
    val bound: Bound,
    val variant: String,
)

@Serializable
data class FavoriteRouteKeyParts(val stopId: String, val routeId: String)

fun parseStopId(id: String): StopIdParts? {
    val fields = id.split(':')
    if (fields.size != 2) return null
    val (operator, rawId) = fields
    if (!OPERATOR.matches(operator) || !ID_CHARS.matches(rawId)) return null
    return StopIdParts(OperatorId(operator), rawId)
}

/** The poles inside an old `P:a+b` place id. */
private fun legacyPlacePoles(id: String): List<String>? {
    if (!id.startsWith(PLACE_PREFIX)) return null
    return id.removePrefix(PLACE_PREFIX).split('+')
        .takeIf { poles -> poles.all { parseStopId(it) != null } }
}

/** An old place id becomes its anchor pole; any other id is returned as it is. */
fun migrateStopId(id: String): String? =
    if (id.startsWith(PLACE_PREFIX)) legacyPlacePoles(id)?.min() else id

/** A favourite saved against an old place id, once per pole. Null when it is not one of those. */
fun expandLegacyFavoriteKey(key: String): List<String>? {
    val halves = splitFavoriteKey(key) ?: return null
    val poles = legacyPlacePoles(halves.stopId) ?: return null
    if (parseRouteId(halves.routeId) == null) return null
    return poles.map { formatFavoriteRouteKey(it, halves.routeId) }
}

fun parseRouteId(id: String): RouteIdParts? {
    val fields = id.split(':')
    if (fields.size != 4) return null
    val (operator, routeNo, bound, variant) = fields
    if (!OPERATOR.matches(operator)) return null
    if (!ID_CHARS.matches(routeNo) || !ID_CHARS.matches(variant)) return null
    if (Bound(bound) != Bound.INBOUND && Bound(bound) != Bound.OUTBOUND) return null
    return RouteIdParts(OperatorId(operator), routeNo, Bound(bound), variant)
}

fun parseFavoriteRouteKey(key: String): FavoriteRouteKeyParts? = splitFavoriteKey(key)
    ?.takeIf { parseStopId(it.stopId) != null && parseRouteId(it.routeId) != null }

private fun splitFavoriteKey(key: String): FavoriteRouteKeyParts? {
    val halves = key.split('|')
    return if (halves.size == 2) FavoriteRouteKeyParts(halves[0], halves[1]) else null
}

fun formatStopId(operator: OperatorId, rawId: String): String = "$operator:$rawId"

fun formatRouteId(operator: OperatorId, routeNo: String, bound: Bound, variant: String): String =
    "$operator:$routeNo:$bound:$variant"

fun formatFavoriteRouteKey(stopId: String, routeId: String): String = "$stopId|$routeId"
