package hk.nextbus.app

import hk.nextbus.data.LiveEtas
import hk.nextbus.data.LiveRoute
import hk.nextbus.kernel.BusMarker
import hk.nextbus.kernel.CLIENT_POLICY_DEFAULTS
import hk.nextbus.kernel.Eta
import hk.nextbus.kernel.EtaFailure
import hk.nextbus.kernel.FeedNotice
import hk.nextbus.kernel.FeedNoticeKind
import hk.nextbus.kernel.FeedTrouble
import hk.nextbus.kernel.LatLng
import hk.nextbus.kernel.RouteDetail
import hk.nextbus.kernel.feedNotice
import hk.nextbus.kernel.inferBusMarkers
import hk.nextbus.kernel.nearestIndex
import hk.nextbus.kernel.newestBoard
import hk.nextbus.kernel.upcoming
import hk.nextbus.kernel.visibleBusMarkers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.scan
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

internal fun isOld(at: Long, now: Long) = now - at > CLIENT_POLICY_DEFAULTS.staleAfterMs

/** Why a stop has no time to show. The three must never look alike. */
enum class Silence { WAITING, COULD_NOT_ASK, NO_BUSES }

/**
 * What is known of the poles a screen asks, across rounds.
 *
 * [now] is when a round last reported. Times are read against it, so nothing counts down in between.
 */
data class Board(
    val poles: Set<String> = emptySet(),
    /** Never answered, so an empty row is still loading. */
    val waiting: Set<String> = emptySet(),
    val failed: List<EtaFailure> = emptyList(),
    val now: Long = 0,
    /** When a whole round last ended; null before the first. */
    val settledAt: Long? = null,
) {
    /** A slow round reports as it goes; a pole it has not reached yet keeps what was known of it. */
    fun report(failed: List<EtaFailure>, pending: Set<String>, now: Long) = copy(
        waiting = waiting intersect pending,
        failed = failed + this.failed.filter { it.stopId in pending },
        now = now,
        settledAt = if (pending.isEmpty()) now else settledAt,
    )

    /** Asking [poles] from here on. What was known of them is kept, unless it is too old to show. */
    fun asking(poles: Collection<String>, now: Long): Board {
        if (settledAt != null && isOld(settledAt, now)) return Board().asking(poles, now)
        return Board(
            poles = poles.toSet(),
            waiting = poles.filterTo(mutableSetOf()) { it !in this.poles || it in waiting },
            failed = failed.filter { it.stopId in poles },
            now = now,
            settledAt = settledAt,
        )
    }

    fun silence(poleIds: Collection<String>): Silence = when {
        poleIds.any { it in waiting } -> Silence.WAITING
        failed.any { it.stopId in poleIds } -> Silence.COULD_NOT_ASK
        else -> Silence.NO_BUSES
    }

    /** The screen's one sentence. A round in flight changes nothing until it ends. */
    fun notice(lastUpdated: String?, online: Boolean): FeedNotice {
        val refused = failed.mapTo(mutableSetOf()) { it.stopId }
        val nobody = poles.isNotEmpty() && refused.containsAll(poles)
        return feedNotice(
            lastUpdatedIso = lastUpdated.takeIf { settledAt != null },
            now = settledAt ?: now,
            online = online,
            trouble = if (nobody) FeedTrouble.UNREACHABLE else FeedTrouble.NONE,
        )
    }
}

/** The screen has already said that nothing answers, so no row repeats it. */
val FeedNotice.coversRows: Boolean
    get() = kind == FeedNoticeKind.OFFLINE || kind == FeedNoticeKind.UNREACHABLE

/** The times at a set of poles, with what is known of each pole. */
data class PoleTimes(val etas: List<Eta> = emptyList(), val board: Board = Board()) {
    /** Without the buses that have left: operators list those for a while, ahead of the next one. */
    val upcoming: List<Eta> = etas.mapNotNull { eta ->
        val left = upcoming(eta.arrivals, board.now, maxArrivals = Int.MAX_VALUE)
        if (left.isEmpty()) null else eta.copy(arrivals = left)
    }

    fun notice(online: Boolean): FeedNotice =
        board.notice(newestBoard(etas.map { it.dataTimestamp }), online)

    fun asking(poles: Collection<String>, now: Long): PoleTimes {
        val board = board.asking(poles, now)
        return PoleTimes(etas.filter { it.stopId in poles && it.stopId !in board.waiting }, board)
    }

    fun report(live: LiveEtas, now: Long) =
        PoleTimes(live.etas, board.report(live.failed, live.pending, now))
}

/**
 * Where the buses are on a route, from one finished round.
 *
 * A stop that did not answer is left out, not read as "no bus": a gap would put a bus after it.
 */
fun busMarkers(detail: RouteDetail, round: LiveRoute, now: Long): List<BusMarker> {
    val refused = round.failed.mapTo(mutableSetOf()) { it.stopId }
    val known = detail.stops.withIndex().filter { it.value.stop.id !in refused }
    val arrivals = known.map { (_, stop) -> upcoming(round.etas[stop.seq]?.arrivals, now) }
    return visibleBusMarkers(inferBusMarkers(arrivals, now), arrivals.map { it.firstOrNull() }, now)
        .map { it.copy(toIndex = known[it.toIndex].index) }
}

/** The buses on the line and when they were placed there. */
data class Buses(val markers: List<BusMarker>, val at: Long)

/** The next [Buses] after a report. Only a finished round moves them; silence removes them in time. */
fun Buses?.after(detail: RouteDetail, round: LiveRoute, now: Long): Buses? {
    val refused = round.failed.mapTo(mutableSetOf()) { it.stopId }
    val answered = detail.stops.any { it.stop.id !in refused }
    return when {
        round.isComplete && answered -> Buses(busMarkers(detail, round, now), now)
        this != null && isOld(at, now) -> null
        else -> this
    }
}

/**
 * The stop on this route where the rider stands: the pole they came from, or the nearest to it when the
 * route lists another, as it does after a change of direction.
 */
fun boardingStop(detail: RouteDetail, poleId: String?, at: LatLng?): String? {
    val stops = detail.stops.map { it.stop }
    if (stops.any { it.id == poleId }) return poleId
    return at?.let { stops.getOrNull(nearestIndex(stops.map { s -> s.location }, it))?.id }
}

/** A fix less sure than this cannot tell one stop from the next. */
private const val SURE_M = 120f

/** The index of the stop on this route closest to the rider, or -1 when none is near or the fix is unsure. */
fun nearestStop(detail: RouteDetail, fix: Fix?): Int =
    if (fix == null || fix.accuracyM > SURE_M) -1 else nearestIndex(detail.stops.map { it.stop.location }, fix.at)

/** [this] as a screen's state, with [work] running only while the screen is watching. */
fun <T> MutableStateFlow<T>.whileWatched(
    scope: CoroutineScope,
    work: suspend CoroutineScope.() -> Unit,
): StateFlow<T> = channelFlow {
    launch { work() }
    collect(::send)
}.stateIn(scope, SharingStarted.WhileSubscribed(2_000), value)

/** Runs [polling], and starts it again at once when the network comes back. */
@OptIn(ExperimentalCoroutinesApi::class)
fun <T> StateFlow<Boolean>.polling(polling: () -> Flow<T>): Flow<T> =
    scan(null as Int?) { returns, on -> (returns ?: 0) + if (on) 1 else 0 }
        .filterNotNull()
        .distinctUntilChanged()
        .flatMapLatest { polling() }
