package hk.nextbus.kernel

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

const val RECENTS_MAX = 8

private const val SEARCH_LIMIT = 60
private const val SORT_KEY_DIGITS = 4
private const val OPERATOR_CHIP_PREFIX = "operator:"
private const val CATEGORY_CHIP_PREFIX = "category:"
private const val KEYPAD_DIGITS = "1234567890"

@Serializable
enum class RouteCategory(val key: String) {
    @SerialName("night") NIGHT("night"),
    @SerialName("airport") AIRPORT("airport"),
    @SerialName("express") EXPRESS("express"),
}

private val AIRPORT = Regex("^(A|NA|E|S)[0-9]")

fun routeCategories(routeNo: String): List<RouteCategory> {
    val n = routeNo.uppercase()
    return RouteCategory.entries.filter {
        when (it) {
            RouteCategory.NIGHT -> n.startsWith("N")
            RouteCategory.AIRPORT -> AIRPORT.containsMatchIn(n)
            RouteCategory.EXPRESS -> "X" in n
        }
    }
}

/** An empty list means "any". */
@Serializable
data class RouteFilter(
    val operators: List<OperatorId> = emptyList(),
    val categories: List<RouteCategory> = emptyList(),
)

val EMPTY_FILTER = RouteFilter()

fun routeMatchesFilter(r: RouteLite, f: RouteFilter): Boolean {
    if (f.operators.isNotEmpty() && r.operator !in f.operators) return false
    return f.categories.isEmpty() || routeCategories(r.routeNo).any { it in f.categories }
}

fun stopMatchesOperators(stop: StopLite, operators: List<OperatorId>): Boolean =
    operators.isEmpty() || operators.any { it in stop.operators }

/** Every route number once, sorted, for the keypad to search in. */
fun routeKeys(routeNos: Iterable<String>): List<String> =
    routeNos.map { it.uppercase() }.filter { it.isNotEmpty() }.distinct().sorted()

private fun lowerBound(keys: List<String>, target: String): Int =
    keys.binarySearch { if (it < target) -1 else 1 }.inv()

/** What could be typed after [prefix] and still find something. */
fun nextValidChars(keys: List<String>, prefix: String): Set<String> {
    val p = prefix.uppercase()
    return keys.subList(lowerBound(keys, p), keys.size)
        .asSequence()
        .takeWhile { it.startsWith(p) }
        .filter { it.length > p.length }
        .mapTo(LinkedHashSet()) { it[p.length].toString() }
}

fun isCompleteRoute(keys: List<String>, prefix: String): Boolean {
    val p = prefix.uppercase()
    return keys.getOrNull(lowerBound(keys, p)) == p
}

@Serializable
data class IndexAlphabet(val digits: List<String>, val letters: List<String>)

fun indexAlphabet(routeNos: Iterable<String>): IndexAlphabet {
    val used = routeNos.flatMap { it.uppercase().toList() }.toSortedSet()
    return IndexAlphabet(
        digits = used.filter { it in '0'..'9' }.map { it.toString() },
        letters = used.filter { it in 'A'..'Z' }.map { it.toString() },
    )
}

private val DIGIT_RUN = Regex("[0-9]+")

/** Compares as plain text in the order a rider expects: 9, 10A, 11. */
fun routeSortKey(routeNo: String): String = DIGIT_RUN.replace(routeNo.uppercase()) {
    val run = it.value
    if (run.length > SORT_KEY_DIGITS) "~".repeat(run.length - SORT_KEY_DIGITS) + run
    else run.padStart(SORT_KEY_DIGITS, '0')
}

fun compareRouteNo(a: String, b: String): Int = routeSortKey(a).compareTo(routeSortKey(b))

fun normalizeRouteQuery(q: String): String = q.jsTrim().uppercase()

fun searchRoutes(
    routes: List<RouteLite>,
    query: String,
    filter: RouteFilter = EMPTY_FILTER,
    limit: Int = SEARCH_LIMIT,
): List<RouteLite> {
    val q = normalizeRouteQuery(query)
    if (q.isEmpty()) return emptyList()
    return routes
        .filter { it.routeNo.uppercase().startsWith(q) && routeMatchesFilter(it, filter) }
        .sortedWith(compareBy({ it.sortKey ?: routeSortKey(it.routeNo) }, { it.operator.code }))
        .take(limit)
}

private fun fold(s: String): String = s.jsTrim().lowercase()

private fun I18nText.all() = listOf(en, zhHant, zhHans)

/**
 * Matches a name in any language. Names that start with the query come first, and stops where only
 * another pole's name matches come last.
 */
fun searchStops(
    stops: List<StopLite>,
    query: String,
    locale: Locale,
    operators: List<OperatorId> = emptyList(),
    limit: Int = SEARCH_LIMIT,
): List<StopLite> {
    val q = fold(query)
    if (q.isEmpty()) return emptyList()
    return stops.filter { stopMatchesOperators(it, operators) }.mapNotNull { stop ->
        val at = stop.name.all().map { fold(it).indexOf(q) }.filter { it >= 0 }.minOrNull()
        val rank = when {
            at == 0 -> 0
            at != null -> 1
            stop.otherNames.orEmpty().any { name -> name.all().any { q in fold(it) } } -> 2
            else -> return@mapNotNull null
        }
        stop to rank
    }.sortedBy { (_, rank) -> rank }.take(limit).map { (stop, _) -> stop }
}

@Serializable
data class SearchChip(val key: String, val label: String, val active: Boolean)

@Serializable
data class SearchRouteRow(
    val id: String,
    val operator: OperatorId,
    val routeNo: String,
    /** For a loop, "via" where it turns back. */
    val destination: String,
    /** True for a loop, absent elsewhere. */
    val circular: Boolean? = null,
    /** Only where another route has the same number to the same place. */
    val origin: String? = null,
    val region: String? = null,
)

@Serializable
data class SearchStopRow(val id: String, val name: StopCodeSplit)

@Serializable
sealed interface SearchList {
    @Serializable
    @SerialName("routes")
    data class Routes(val routes: List<SearchRouteRow>) : SearchList

    @Serializable
    @SerialName("stops")
    data class Stops(val stops: List<SearchStopRow>) : SearchList
}

/** NONE is a search that found nothing; an empty RECENTS is no search at all. */
@Serializable
enum class SearchSource {
    @SerialName("results") RESULTS,
    @SerialName("recents") RECENTS,
    @SerialName("none") NONE,
}

@Serializable
enum class SearchMode {
    @SerialName("routes") ROUTES,
    @SerialName("stops") STOPS,
}

data class SearchViewInput(
    val index: SearchIndex,
    val mode: SearchMode,
    val query: String,
    val filter: RouteFilter,
    val recentRouteIds: List<String>,
    val recentStopIds: List<String>,
)

class SearchLabels(
    val operator: (OperatorId) -> String,
    val category: (RouteCategory) -> String,
    val region: (GmbRegion) -> String,
    val via: (place: String) -> String,
)

data class SearchViewOptions(val locale: Locale, val labels: SearchLabels)

@Serializable
data class KeypadKey(val char: String, val enabled: Boolean)

@Serializable
data class SearchKeypad(
    val digits: List<KeypadKey>,
    val letters: List<KeypadKey>,
    val backspace: Boolean,
)

@Serializable
data class SearchView(
    val chips: List<SearchChip>,
    val keypad: SearchKeypad,
    val list: SearchList,
    val source: SearchSource,
)

fun searchView(input: SearchViewInput, opts: SearchViewOptions): SearchView {
    val (index, mode, query, filter) = input
    val (locale, labels) = opts
    val searching = query.isNotEmpty()

    val operatorChips = index.routes.map { it.operator }.distinct().sortedBy { it.code }.map {
        SearchChip(OPERATOR_CHIP_PREFIX + it, labels.operator(it), it in filter.operators)
    }
    val categoryChips = RouteCategory.entries.map {
        SearchChip(CATEGORY_CHIP_PREFIX + it.key, labels.category(it), it in filter.categories)
    }

    // The keypad and the list work from one filtered set, so a live key always leads somewhere.
    val findable = index.routes.filter { routeMatchesFilter(it, filter) }.map { it.routeNo }
    val reachable = routeKeys(findable)
    val next = nextValidChars(reachable, query)

    val list = when (mode) {
        SearchMode.ROUTES -> SearchList.Routes(
            (if (searching) searchRoutes(index.routes, query, filter)
            else resolve(input.recentRouteIds, index.routes) { it.id })
                .map { routeRow(it, index.routes, locale, labels) },
        )
        SearchMode.STOPS -> SearchList.Stops(
            (if (searching) searchStops(index.stops, query, locale, filter.operators)
            else resolve(input.recentStopIds, index.stops) { it.id })
                .map { SearchStopRow(it.id, displayName(it.name[locale])) },
        )
    }
    val isEmpty = when (list) {
        is SearchList.Routes -> list.routes.isEmpty()
        is SearchList.Stops -> list.stops.isEmpty()
    }
    return SearchView(
        chips = if (mode == SearchMode.ROUTES) operatorChips + categoryChips else operatorChips,
        keypad = SearchKeypad(
            digits = KEYPAD_DIGITS.map { it.toString() }.map { KeypadKey(it, it in next) },
            letters = validNextLetters(reachable, indexAlphabet(findable).letters, query)
                .map { KeypadKey(it, enabled = true) },
            backspace = searching,
        ),
        list = list,
        source = when {
            !searching -> SearchSource.RECENTS
            isEmpty -> SearchSource.NONE
            else -> SearchSource.RESULTS
        },
    )
}

/** In the order of [ids], dropping any the index no longer has. */
private fun <T> resolve(ids: List<String>, records: List<T>, idOf: (T) -> String): List<T> {
    val byId = records.associateBy(idOf)
    return ids.mapNotNull { byId[it] }
}

private fun routeRow(route: RouteLite, routes: List<RouteLite>, locale: Locale, labels: SearchLabels): SearchRouteRow {
    val origin = titleCaseName(route.origin[locale])
    fun via(of: RouteLite) = loopVia(of.destination, locale)
    fun nameOf(of: RouteLite) = via(of)?.let(labels.via) ?: titleCaseName(of.destination[locale])
    val destination = nameOf(route)
    val ambiguous = routes.any {
        it.routeNo == route.routeNo && it.region == route.region &&
            nameOf(it) == destination && titleCaseName(it.origin[locale]) != origin
    }
    return SearchRouteRow(
        id = route.id,
        operator = route.operator,
        routeNo = route.routeNo,
        destination = destination,
        circular = if (via(route) == null) null else true,
        origin = origin.takeIf { ambiguous },
        region = route.region?.let(labels.region),
    )
}

fun bumpRecent(list: List<String>, id: String): List<String> =
    (listOf(id) + (list - id)).take(RECENTS_MAX)

/** [key] is a [SearchChip.key]; one this build does not know changes nothing. */
fun toggleSearchChip(filter: RouteFilter, key: String): RouteFilter {
    if (key.startsWith(OPERATOR_CHIP_PREFIX)) {
        val operator = OperatorId(key.removePrefix(OPERATOR_CHIP_PREFIX))
        return filter.copy(operators = toggled(filter.operators, operator))
    }
    val category = RouteCategory.entries.find { CATEGORY_CHIP_PREFIX + it.key == key }
        ?: return filter
    return filter.copy(categories = toggled(filter.categories, category))
}

private fun <T> toggled(values: List<T>, value: T): List<T> =
    if (value in values) values.filter { it != value } else values + value

fun validNextLetters(keys: List<String>, letters: List<String>, prefix: String): List<String> {
    val valid = nextValidChars(keys, prefix)
    return letters.filter { it in valid }
}
