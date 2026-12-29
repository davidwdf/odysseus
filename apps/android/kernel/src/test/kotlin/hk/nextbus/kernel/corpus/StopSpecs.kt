package hk.nextbus.kernel.corpus

import hk.nextbus.kernel.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.encodeToJsonElement

/** The corpus's own words for an operator. */
fun operatorLabel(operator: OperatorId): String = when (operator) {
    OperatorId.CTB -> "Citybus"
    OperatorId.GMB -> "Minibus"
    else -> operator.code
}

@Serializable private data class StopNameArgs(val name: String)

@Serializable
private data class CaptionArgs(
    val distanceM: Double? = null,
    val bearingDeg: Double? = null,
    val locale: Locale,
)

@Serializable
private data class CardArgs(
    val input: StopCardInput,
    val locale: Locale,
    val now: String,
    val policy: ClientPolicy? = null,
)

@Serializable
private data class NearbyViewArgs(val stops: List<NearbyStop>, val locale: Locale, val now: String)

val stopCardSpec = spec("stop-card") {
    group("displayName") { a: StopNameArgs -> displayName(a.name) }
    group("stopCardCaption") { a: CaptionArgs ->
        stopCardCaption(a.distanceM, a.bearingDeg, a.locale)
    }
    group("stopCardView") { a: CardArgs ->
        stopCardView(a.input, StopCardOptions(a.locale, at(a.now), a.policy.resolved()))
    }
    group("nearbyView") { a: NearbyViewArgs ->
        nearbyView(a.stops, StopCardOptions(a.locale, at(a.now)))
    }
}

@Serializable
private data class BoardingArgs(val poleId: String, val members: List<StopMember>)

@Serializable
private data class RoutesArgs(
    val routes: List<StopDetailRoute>,
    val members: List<StopMember> = emptyList(),
)

@Serializable
private data class OrderArgs(
    val poles: List<StopMember>,
    val arrivedFrom: String? = null,
    val distanceM: Map<String, Double>,
)

@Serializable
private data class DedupedRow(val routeId: String, val stopId: String, val routeIds: List<String>)

@Serializable private data class PolesArgs(val poles: List<PoleDistinctionInput>)
@Serializable private data class PinsArgs(val points: List<MapPoint>)

@Serializable
private data class PlaceArgs(
    val detail: StopDetail,
    val locale: Locale,
    val now: String,
    val here: LatLng? = null,
    val arrivedFromPole: String? = null,
    val policy: ClientPolicy? = null,
)

private val SIDES = listOf(
    "North", "Northeast", "East", "Southeast", "South", "Southwest", "West", "Northwest",
)

private val PLACE_LABELS = PlaceDetailLabels(
    operator = ::operatorLabel,
    servedBy = "Served by",
    routeCount = { "$it routes" },
    side = { "${SIDES[it]} side" },
)

val stopDetailSpec = spec("stop-detail") {
    group("boardingPoleId") { a: BoardingArgs -> boardingPoleId(a.poleId, a.members) }
    group("dedupeRoutes") { a: RoutesArgs ->
        dedupeRoutes(a.routes, a.members)
            .map { DedupedRow(it.row.route.id, it.row.stopId, it.routeIds) }
    }
    group("operatorsOf") { a: RoutesArgs -> operatorsOf(a.routes) }
    group("orderPoles") { a: OrderArgs ->
        orderPoles(a.poles, a.arrivedFrom, a.distanceM).map { it.id }
    }
    group("poleSideOctants") { a: PolesArgs -> poleSideOctants(a.poles) }
    group("poleDistinctions") { a: PolesArgs ->
        poleDistinctions(a.poles)
            .map { (id, cue) -> listOf(JsonPrimitive(id), SpecJson.encodeToJsonElement(cue)) }
    }
    group("placeDetailView") { a: PlaceArgs ->
        placeDetailView(
            a.detail,
            PlaceDetailOptions(
                locale = a.locale,
                now = at(a.now),
                labels = PLACE_LABELS,
                policy = a.policy.resolved(),
                here = a.here,
                arrivedFromPole = a.arrivedFromPole,
            ),
        )
    }
    group("mergeCoincidentPins") { a: PinsArgs -> mergeCoincidentPins(a.points) }
}

@Serializable
private data class MigrateArgs(val saved: List<JsonElement>, val fromVersion: Int? = null)

@Serializable
private data class RecentStopsArgs(val saved: List<String>, val fromVersion: Int? = null)

@Serializable private data class SavedArgs(val saved: List<String>)

@Serializable
private data class MergeKeysArgs(
    val base: List<String>,
    val mine: List<String>,
    val theirs: List<String>,
)

@Serializable
private data class MergePreferencesArgs(
    val base: StoredPreferences<String>? = null,
    val mine: StoredPreferences<String>,
    val theirs: StoredPreferences<String>? = null,
)

@Serializable
private data class FavouritesArgs(
    val saved: List<String>,
    val places: List<StopDetail>,
    val locale: Locale,
    val now: String,
)

val favouritesSpec = spec("favourites") {
    group("migrateFavouriteKeys") { a: MigrateArgs ->
        val saved = a.saved.map { if (it is JsonPrimitive && it.isString) it.content else it }
        migrateFavouriteKeys(saved, a.fromVersion)
            .map { if (it is String) JsonPrimitive(it) else it as JsonElement }
    }
    group("migrateRecentStops") { a: RecentStopsArgs -> migrateRecentStops(a.saved, a.fromVersion) }
    group("mergeSavedKeys") { a: MergeKeysArgs -> mergeSavedKeys(a.base, a.mine, a.theirs) }
    group("mergePreferences") { a: MergePreferencesArgs ->
        mergePreferences(a.base, a.mine, a.theirs)
    }
    group("favouritePoleIds") { a: SavedArgs -> favouritePoleIds(a.saved) }
    group("favouritesView") { a: FavouritesArgs ->
        favouritesView(FavouritesInput(a.saved, a.places), StopCardOptions(a.locale, at(a.now)))
    }
}
