package hk.nextbus.app

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import hk.nextbus.data.LiveEtas
import hk.nextbus.data.LiveRoute
import hk.nextbus.data.withLive
import hk.nextbus.kernel.BoardPlace
import hk.nextbus.kernel.LatLng
import hk.nextbus.kernel.PathPoint
import hk.nextbus.kernel.RouteDetail
import hk.nextbus.kernel.RoutePathPresentation
import hk.nextbus.kernel.SearchIndex
import hk.nextbus.kernel.SearchMode
import hk.nextbus.kernel.StopDetail
import hk.nextbus.kernel.WatchRecord
import hk.nextbus.kernel.applyLiveEtasToStopDetail
import hk.nextbus.kernel.favouritePoleIds
import hk.nextbus.kernel.routePathView
import hk.nextbus.kernel.snapFix
import java.io.IOException
import kotlin.time.Instant
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

typealias WatchPoles = (Collection<String>) -> Flow<LiveEtas>

/** Null is what has not been read yet, which is not the same as empty. */
data class HomeState(
    val access: LocationAccess = LocationAccess.NONE,
    val locationOn: Boolean = true,
    val fix: Fix? = null,
    val around: List<BoardPlace>? = null,
    val saved: List<String>? = null,
    val found: List<StopDetail>? = null,
    /** The nearest place, where the rider's position is precise enough to say which that is. */
    val nearest: StopDetail? = null,
    /** Of the saved poles and the nearest place's. The other places are shown as badges, without times. */
    val times: PoleTimes = PoleTimes(),
) {
    val places: List<StopDetail> = found.orEmpty().map(::timed)

    val board: StopDetail? = nearest?.let(::timed)

    private fun timed(place: StopDetail): StopDetail {
        val poles = place.stop.poleIds
        return applyLiveEtasToStopDetail(place, times.upcoming, times.board.failed.filter { it.stopId in poles })
    }
}

class HomeViewModel(
    private val location: LocationSource,
    private val nearby: suspend (LatLng) -> List<BoardPlace>,
    private val saved: Flow<List<String>>,
    private val stops: suspend (Collection<String>) -> List<StopDetail>,
    private val watch: WatchPoles,
    private val online: StateFlow<Boolean>,
    private val clock: () -> Long = System::currentTimeMillis,
) : ViewModel() {
    private val access = MutableStateFlow(location.access())
    private val current = MutableStateFlow(HomeState(access.value))

    val state = current.whileWatched(viewModelScope) {
        launch {
            combine(access, location.switchedOn, ::Pair).collectLatest { (access, on) ->
                current.update { it.copy(access = access, locationOn = on) }
                if (access != LocationAccess.NONE && on) follow(access)
            }
        }
        combine(saved, current.map { it.nearest }.distinctUntilChanged(), ::Pair)
            .collectLatest { (keys, nearest) -> times(keys, nearest) }
    }

    /** The rider may have answered the permission dialog, or been to the settings and back. */
    fun recheckAccess() {
        access.value = location.access()
    }

    private suspend fun follow(access: LocationAccess) {
        location.fixes(access)
            .onEach { fix -> current.update { it.copy(fix = fix) } }
            .map { snapFix(it.at) }
            .distinctUntilChanged()
            .collectLatest { at ->
                val around = nearby(at)
                val nearest = around.firstOrNull()?.stop?.id?.takeIf { access == LocationAccess.PRECISE }
                current.update { it.copy(around = around, nearest = it.nearest?.takeIf { place -> place.stop.id == nearest }) }
                if (nearest != null && current.value.nearest == null) {
                    val place = stops(listOf(nearest)).firstOrNull()
                    current.update { it.copy(nearest = place) }
                }
            }
    }

    private suspend fun times(keys: List<String>, nearest: StopDetail?) {
        // A row's time comes off its own pole's board and no other.
        val saved = favouritePoleIds(keys)
        val poles = (saved + nearest?.stop?.poleIds.orEmpty()).distinct()
        val found = stops(saved)
        current.update { it.copy(saved = keys, found = found, times = it.times.asking(poles, clock())) }
        if (poles.isEmpty()) return
        online.polling { watch(poles) }.collect { live ->
            current.update { it.copy(times = it.times.report(live, clock())) }
        }
    }
}

data class StopState(
    val found: StopDetail? = null,
    /** The dataset no longer has this pole. */
    val gone: Boolean = false,
    val here: LatLng? = null,
    val saved: Set<String> = emptySet(),
    val times: PoleTimes = PoleTimes(),
) {
    val detail: StopDetail? =
        found?.let { applyLiveEtasToStopDetail(it, times.upcoming, times.board.failed) }
}

class StopViewModel(
    poleId: String,
    here: () -> LatLng?,
    stop: suspend (String) -> StopDetail?,
    watch: WatchPoles,
    saved: Flow<List<String>>,
    online: StateFlow<Boolean>,
    clock: () -> Long = System::currentTimeMillis,
) : ViewModel() {
    private val current = MutableStateFlow(StopState())

    val state = current.whileWatched(viewModelScope) {
        launch { saved.collect { keys -> current.update { it.copy(saved = keys.toSet()) } } }
        val found = current.value.found ?: stop(poleId)
        if (found == null) {
            current.update { it.copy(gone = true) }
            return@whileWatched
        }
        val poles = found.stop.poleIds
        current.update {
            it.copy(found = found, here = here(), times = it.times.asking(poles, clock()))
        }
        online.polling { watch(poles) }.collect { live ->
            current.update { it.copy(times = it.times.report(live, clock())) }
        }
    }
}

data class RouteState(
    val found: RouteDetail? = null,
    val gone: Boolean = false,
    /** The rider's stop on this route, highlighted and scrolled to. */
    val here: String? = null,
    val live: LiveRoute? = null,
    val board: Board = Board(),
    /** Null until a round has finished. */
    val buses: Buses? = null,
    /** What the map draws. Null until it has been looked for. */
    val path: RoutePathPresentation? = null,
    val saved: List<String> = emptyList(),
    val watched: WatchRecord? = null,
) {
    val detail: RouteDetail? =
        found?.let { route -> live?.let { route.withLive(it.copy(failed = board.failed)) } ?: route }

    fun isWatching(poleId: String) = watched?.poleId == poleId && watched.routeId == found?.route?.id
}

class RouteViewModel(
    routeId: String,
    /** The pole the rider came from. */
    private val from: String?,
    private val route: suspend (String) -> RouteDetail?,
    private val poleAt: suspend (String) -> LatLng?,
    private val watch: (String) -> Flow<LiveRoute>,
    /** The road the route follows, or null where the survey has none. */
    private val line: suspend (RouteDetail) -> List<PathPoint>?,
    private val favourites: Flow<List<String>>,
    private val toggle: suspend (poleId: String, routeId: String) -> Unit,
    private val watched: Flow<WatchRecord?>,
    /** Null ends the watch. */
    private val setWatch: suspend (WatchRecord?) -> Unit,
    private val online: StateFlow<Boolean>,
    private val saved: SavedStateHandle,
    private val clock: () -> Long = System::currentTimeMillis,
) : ViewModel() {
    private val current = MutableStateFlow(RouteState())

    /** Starts as the route that was opened; the direction toggle changes it. */
    private val shown = saved.getStateFlow(SHOWN, routeId)

    val state = current.whileWatched(viewModelScope) {
        launch { favourites.collect { keys -> current.update { it.copy(saved = keys) } } }
        launch { watched.collect { record -> current.update { it.copy(watched = record) } } }
        shown.collectLatest { follow(it) }
    }

    fun reverse() {
        current.value.found?.reverse?.let { saved[SHOWN] = it.id }
    }

    fun toggleFavourite(poleId: String) {
        val route = current.value.found?.route?.id ?: return
        viewModelScope.launch { toggle(poleId, route) }
    }

    fun toggleWatch(poleId: String) {
        val state = current.value
        val detail = state.found ?: return
        val record = if (state.isWatching(poleId)) null
        else watchRecord(detail, poleId, Instant.fromEpochMilliseconds(clock()).toString()) ?: return
        viewModelScope.launch { setWatch(record) }
    }

    /** Finds the line to draw. A failure draws what the stops alone can show, and the next call asks again. */
    suspend fun trace() {
        val detail = current.value.found ?: return
        if (current.value.path is RoutePathPresentation.Surveyed) return
        val found = try {
            line(detail)
        } catch (_: IOException) {
            null
        }
        val path = routePathView(found != null, found.orEmpty(), detail.stops.map { it.stop.location })
        current.update { if (it.found?.route?.id == detail.route.id) it.copy(path = path) else it }
    }

    private suspend fun follow(routeId: String) {
        if (current.value.found?.route?.id != routeId) {
            val found = route(routeId)
            if (found == null) {
                current.update { it.copy(gone = true) }
                return
            }
            // One update, so one direction's stops are never shown with the other's times.
            val here = boardingStop(found, from, from?.let { poleAt(it) })
            current.update { RouteState(found, here = here, saved = it.saved, watched = it.watched) }
        }
        val detail = current.value.found ?: return
        val poles = detail.stops.map { it.stop.id }
        current.update {
            val board = it.board.asking(poles, clock())
            // Nothing settled means nothing worth keeping: the first look, or back after a while.
            if (board.settledAt == null) it.copy(board = board, live = null, buses = null)
            else it.copy(board = board)
        }
        online.polling { watch(routeId) }.collect { live ->
            val now = clock()
            current.update {
                it.copy(
                    live = live,
                    board = it.board.report(live.failed, live.pending, now),
                    buses = it.buses.after(detail, live, now),
                )
            }
        }
    }

    private companion object {
        const val SHOWN = "shownRoute"
    }
}

data class SearchState(
    /** Null until it has been read. */
    val index: SearchIndex? = null,
    val recentRoutes: List<String> = emptyList(),
    val recentStops: List<String> = emptyList(),
)

class SearchViewModel(
    index: suspend () -> SearchIndex,
    private val routes: RecentStore,
    private val stops: RecentStore,
) : ViewModel() {
    private val current = MutableStateFlow(SearchState())

    val state = current.whileWatched(viewModelScope) {
        val found = current.value.index ?: index()
        combine(routes.ids, stops.ids) { routes, stops -> SearchState(found, routes, stops) }
            .collect { current.value = it }
    }

    fun opened(mode: SearchMode, id: String) {
        viewModelScope.launch { recents(mode).add(id) }
    }

    fun clearRecents(mode: SearchMode) {
        viewModelScope.launch { recents(mode).clear() }
    }

    private fun recents(mode: SearchMode) = when (mode) {
        SearchMode.ROUTES -> routes
        SearchMode.STOPS -> stops
    }
}
