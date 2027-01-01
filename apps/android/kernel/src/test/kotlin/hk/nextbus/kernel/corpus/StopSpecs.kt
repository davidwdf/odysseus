package hk.nextbus.kernel.corpus

import hk.nextbus.kernel.*
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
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
    val saved: List<String>? = null,
    val policy: ClientPolicy? = null,
)

private val SIDES = listOf(
    "North", "Northeast", "East", "Southeast", "South", "Southwest", "West", "Northwest",
)

internal val SERVICE_LABELS = ServiceLabels(
    nights = "Nights only",
    days = {
        when (it) {
            ServiceDays.WEEKDAY -> "Mon – Fri"
            ServiceDays.MON_SAT -> "Mon – Sat"
            ServiceDays.WEEKEND -> "Sat, Sun and holidays"
            ServiceDays.SATURDAY -> "Saturday"
            ServiceDays.SUNDAY -> "Sun and holidays"
        }
    },
    dayNames = listOf("Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat"),
    from = "from",
)

@Serializable
private data class NextStartArgs(
    val services: List<RouteServiceSummary?>,
    val now: String,
    val holidays: List<String>,
)

@Serializable
private data class PatternArgs(val routeNo: String, val services: List<RouteServiceSummary?>)

@Serializable private data class NoteArgs(val pattern: ServicePattern)

@Serializable private data class StartArgs(val start: String, val now: String)

val serviceHoursSpec = spec("service-hours") {
    group("nextServiceStart") { a: NextStartArgs ->
        nextServiceStart(a.services, at(a.now), a.holidays)
            ?.let { Instant.ofEpochMilli(it).atOffset(ZoneOffset.ofHours(8)).format(ISO_SECONDS) }
    }
    group("servicePattern") { a: PatternArgs -> servicePattern(a.routeNo, a.services) }
    group("serviceNote") { a: NoteArgs -> serviceNote(a.pattern, SERVICE_LABELS) }
    group("serviceStartText") { a: StartArgs -> serviceStartText(at(a.start), at(a.now), SERVICE_LABELS) }
}

private val ISO_SECONDS = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ssXXX")

private val PLACE_LABELS = PlaceDetailLabels(
    operator = ::operatorLabel,
    servedBy = "Served by",
    routeCount = { "$it routes" },
    side = { "${SIDES[it]} side" },
    service = SERVICE_LABELS,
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
                saved = a.saved,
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

@Serializable
private data class SavedRowsArgs(
    val routes: List<StopDetailRoute>,
    val saved: List<String>,
    val locale: Locale,
    val now: String,
)

@Serializable private data class TagArgs(val tags: List<String> = emptyList(), val key: String = "", val typed: String = "")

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
    group("cleanTag") { a: TagArgs -> cleanTag(a.typed) }
    group("tagsInUse") { a: TagArgs -> tagsInUse(a.tags) }
    group("toggleTag") { a: TagArgs -> toggleTag(a.tags, a.key, a.typed) }
    group("untag") { a: TagArgs -> untag(a.tags, a.key) }
    group("favouritePoleIds") { a: SavedArgs -> favouritePoleIds(a.saved) }
    group("savedRows") { a: SavedRowsArgs ->
        savedRows(a.routes, a.saved.toSet(), StopCardOptions(a.locale, at(a.now)))
    }
    group("favouritesView") { a: FavouritesArgs ->
        favouritesView(FavouritesInput(a.saved, a.places), StopCardOptions(a.locale, at(a.now)))
    }
}
