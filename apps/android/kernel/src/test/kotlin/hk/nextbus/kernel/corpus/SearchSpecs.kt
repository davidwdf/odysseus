package hk.nextbus.kernel.corpus

import hk.nextbus.kernel.*
import kotlin.math.sign
import kotlinx.serialization.Serializable

@Serializable private data class RouteNoArgs(val routeNo: String)
@Serializable private data class RouteNosArgs(val routeNos: List<String>, val prefix: String = "")
@Serializable private data class FilterArgs(val route: RouteLite, val filter: RouteFilter)
@Serializable private data class CompareArgs(val a: String, val b: String)
@Serializable private data class QueryArgs(val q: String)
@Serializable private data class BumpArgs(val list: List<String>, val id: String)
@Serializable private data class ToggleArgs(val filter: RouteFilter, val key: String)

/** The corpus states only what the rule could be tempted to read. */
@Serializable private data class ServedBy(val operators: List<OperatorId>, val id: String = "")

@Serializable
private data class StopOperatorsArgs(val stop: ServedBy, val operators: List<OperatorId>)

@Serializable
private data class LettersArgs(val keys: List<String>, val letters: List<String>, val prefix: String)

@Serializable
private data class SearchRoutesArgs(
    val routes: List<RouteLite>,
    val query: String,
    val filter: RouteFilter,
    val limit: Int,
)

@Serializable
private data class SearchStopsArgs(
    val stops: List<StopLite>,
    val query: String,
    val locale: Locale,
    val operators: List<OperatorId> = emptyList(),
    val limit: Int,
)

/** The corpus leaves out the index's `version`, which no rule reads. */
@Serializable
private data class IndexRows(
    val routes: List<RouteLite>,
    val stops: List<StopLite>,
    val version: String = "",
)

@Serializable
private data class SearchViewArgs(
    val index: IndexRows,
    val mode: SearchMode,
    val query: String,
    val filter: RouteFilter,
    val recentRouteIds: List<String>,
    val recentStopIds: List<String>,
    val locale: Locale,
)

private val SEARCH_LABELS = SearchLabels(
    via = { "via $it" },
    operator = ::operatorLabel,
    category = {
        when (it) {
            RouteCategory.NIGHT -> "Night"
            RouteCategory.AIRPORT -> "Airport"
            RouteCategory.EXPRESS -> "Express"
        }
    },
    region = {
        when (it) {
            GmbRegion.HKI -> "HK Island"
            GmbRegion.KLN -> "Kowloon"
            else -> it.code
        }
    },
)

val searchSpec = spec("search") {
    group("routeCategories") { a: RouteNoArgs -> routeCategories(a.routeNo) }
    group("routeMatchesFilter") { a: FilterArgs -> routeMatchesFilter(a.route, a.filter) }
    group("stopMatchesOperators") { a: StopOperatorsArgs ->
        val stop = StopLite(a.stop.id, I18nText("", "", ""), 0.0, 0.0, a.stop.operators)
        stopMatchesOperators(stop, a.operators)
    }
    group("routeKeys") { a: RouteNosArgs -> routeKeys(a.routeNos) }
    group("nextValidChars") { a: RouteNosArgs ->
        nextValidChars(routeKeys(a.routeNos), a.prefix).sorted()
    }
    group("isCompleteRoute") { a: RouteNosArgs -> isCompleteRoute(routeKeys(a.routeNos), a.prefix) }
    group("indexAlphabet") { a: RouteNosArgs -> indexAlphabet(a.routeNos) }
    group("routeSortKey") { a: RouteNoArgs -> routeSortKey(a.routeNo) }
    group("compareRouteNo") { a: CompareArgs -> compareRouteNo(a.a, a.b).sign }
    group("normalizeRouteQuery") { a: QueryArgs -> normalizeRouteQuery(a.q) }
    group("searchRoutes") { a: SearchRoutesArgs ->
        searchRoutes(a.routes, a.query, a.filter, a.limit).map { it.id }
    }
    group("searchStops") { a: SearchStopsArgs ->
        searchStops(a.stops, a.query, a.locale, a.operators, a.limit).map { it.id }
    }
    group("searchView") { a: SearchViewArgs ->
        val index = SearchIndex(a.index.version, a.index.routes, a.index.stops)
        searchView(
            SearchViewInput(index, a.mode, a.query, a.filter, a.recentRouteIds, a.recentStopIds),
            SearchViewOptions(a.locale, SEARCH_LABELS),
        )
    }
    group("bumpRecent") { a: BumpArgs -> bumpRecent(a.list, a.id) }
    group("toggleSearchChip") { a: ToggleArgs -> toggleSearchChip(a.filter, a.key) }
    group("validNextLetters") { a: LettersArgs -> validNextLetters(a.keys, a.letters, a.prefix) }
}
