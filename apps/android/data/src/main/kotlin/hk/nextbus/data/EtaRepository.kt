package hk.nextbus.data

import hk.nextbus.kernel.ErrorCode
import hk.nextbus.kernel.EtaFailure
import hk.nextbus.kernel.EtaReport
import hk.nextbus.kernel.Locale
import hk.nextbus.kernel.OperatorId
import hk.nextbus.kernel.RouteDetail
import hk.nextbus.kernel.WireError
import hk.nextbus.kernel.retainFailedPoles
import java.io.IOException
import java.io.InterruptedIOException
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import kotlin.time.toJavaDuration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.SerializationException
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

internal data class EtaTimings(
    /** Healthy boards answer in well under a second; this catches a hung connection. */
    val callTimeout: Duration = 10.seconds,
    /** How often an unfinished round may show what it has. Most stop rounds finish inside the first. */
    val stopPartials: Duration = 1500.milliseconds,
    val routePartials: Duration = 300.milliseconds,
    /** Two screens on one pole share an answer this old. Below the poll period, so a poll always asks. */
    val freshFor: Duration = 20.seconds,
)

/**
 * Live times straight from the operators: one request per pole, or one per KMB route. Make one per
 * process.
 */
class EtaRepository internal constructor(
    private val store: StaticStore,
    /** Read per request. Citybus answers in one language; everything else is trilingual regardless. */
    private val locale: () -> Locale,
    private val endpoints: Endpoints,
    private val timings: EtaTimings,
) : AutoCloseable {
    constructor(store: StaticStore, locale: () -> Locale) :
        this(store, locale, Endpoints(), EtaTimings())

    private sealed interface Answer {
        class Rows(val rows: List<BoardRow>, val observedAt: String) : Answer
        class Refused(val error: WireError) : Answer
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val calls = Coalescer<String, Answer>(scope, timings.freshFor) { it is Answer.Rows }

    /** Each board's last good answer, so a failure keeps it even when a screen has just reopened. */
    private val lastGood = ConcurrentHashMap<String, Answer.Rows>()

    private val http by lazy {
        OkHttpClient.Builder()
            .callTimeout(timings.callTimeout.toJavaDuration())
            // A route is up to 69 poles on one host. They all speak HTTP/2, so these share a connection.
            .dispatcher(Dispatcher().apply { maxRequestsPerHost = 16 })
            .build()
    }

    /**
     * One reading of these poles. Pass a place's `Stop.poleIds`, folded ones included: each has a board
     * of its own. Never throws for a pole that did not answer: it is in `failed`, and its last readings
     * are kept.
     */
    suspend fun etas(poleIds: Collection<String>): EtaReport =
        stopRound(poleIds.distinct()) {}.let { EtaReport(it.etas, it.failed.ifEmpty { null }) }

    /**
     * [etas] at once, then again [period] after each round ends, for as long as it is collected. Collect
     * only while the screen is visible.
     *
     * Nothing is emitted before the first pole answers. A slow round emits what it has, with the rest
     * in `pending`, and then emits again when complete.
     */
    fun watch(poleIds: Collection<String>, period: Duration = 30.seconds): Flow<LiveEtas> {
        val ids = poleIds.distinct()
        return rounds(period) { emit(stopRound(ids) { emit(it) }) }
    }

    /**
     * One route's times at every stop, on the same terms as [watch]; a long route fills in as its poles
     * answer. Completes without emitting if the route is unknown.
     */
    fun watchRoute(routeId: String, period: Duration = 30.seconds): Flow<LiveRoute> = flow {
        val detail = store.route(routeId) ?: return@flow
        emitAll(rounds(period) { emit(routeRound(detail) { emit(it) }) })
    }

    /** Cancels everything in flight. The repository is not usable afterwards. */
    override fun close() = scope.cancel()

    private fun <T> rounds(period: Duration, round: suspend FlowCollector<T>.() -> Unit): Flow<T> = flow {
        while (true) {
            round()
            delay(period)
        }
    }

    private suspend fun stopRound(poleIds: List<String>, onPartial: suspend (LiveEtas) -> Unit): LiveEtas {
        val boards = store.boards(poleIds).associateBy { it.poleId }
        val gone = (poleIds - boards.keys)
            .map { EtaFailure(it, WireError(ErrorCode.NOT_FOUND, "unknown pole: $it", false)) }

        fun live(answers: Map<String, Answer>): LiveEtas {
            val failed = gone + failures(answers)
            val pending = boards.keys - answers.keys
            val silent = pending + failed.map { it.stopId }
            fun readings(id: String, from: Answer?) =
                (from as? Answer.Rows)?.let { boards[id]?.readings(it.rows, it.observedAt) }.orEmpty()
            return LiveEtas(
                etas = retainFailedPoles(
                    prev = silent.flatMap { readings(it, lastGood[it]) },
                    next = answers.flatMap { (id, answer) -> readings(id, answer) },
                    failedStopIds = silent.toList(),
                ),
                failed = failed.sortedBy { it.stopId },
                pending = pending,
            )
        }
        val answers = gather(boards.keys, timings.stopPartials, { onPartial(live(it)) }) { id ->
            boards.getValue(id).let { askPole(id, it.operator, it.operatorStopId) }
        }
        return live(answers)
    }

    private suspend fun routeRound(detail: RouteDetail, onPartial: suspend (LiveRoute) -> Unit): LiveRoute {
        val route = detail.route
        val stopIds = detail.stops.associate { it.stop.id to it.stop.sources.first().operatorStopId }

        if (route.operator == OperatorId.KMB || route.operator == OperatorId.LWB) {
            val url = endpoints.kmbRouteBoard(route.routeNo, route.serviceType)
            val answer = ask(url, route.operator, url)
            val rows = answer as? Answer.Rows ?: lastGood[url]
            return LiveRoute(
                routeId = route.id,
                etas = rows?.let { detail.readingsAlong(it.rows, it.observedAt) }.orEmpty(),
                failed = failures(stopIds.mapValues { answer }).sortedBy { it.stopId },
                pending = emptySet(),
            )
        }

        fun live(answers: Map<String, Answer>) = LiveRoute(
            routeId = route.id,
            // A pole is one request, so it fails whole: keeping its last board is `retainFailedPoles`.
            etas = stopIds.keys.flatMap { id ->
                val rows = answers[id] as? Answer.Rows ?: lastGood[id]
                rows?.let { detail.readingsAt(id, it.rows, it.observedAt) }.orEmpty().toList()
            }.toMap(),
            failed = failures(answers).sortedBy { it.stopId },
            pending = stopIds.keys - answers.keys,
        )
        val answers = gather(stopIds.keys, timings.routePartials, { onPartial(live(it)) }) { id ->
            askPole(id, route.operator, stopIds.getValue(id))
        }
        return live(answers)
    }

    /** Asks every pole at once, showing progress at most once [every], and only when there is some. */
    private suspend fun gather(
        poleIds: Set<String>,
        every: Duration,
        onProgress: suspend (Map<String, Answer>) -> Unit,
        ask: suspend (String) -> Answer,
    ): Map<String, Answer> = coroutineScope {
        val asks = poleIds.associateWith { async { ask(it) } }
        var shown = 0
        while (withTimeoutOrNull(every) { asks.values.joinAll() } == null) {
            val answered = asks.filterValues { it.isCompleted }.mapValues { it.value.await() }
            if (answered.size > shown && answered.size < asks.size) onProgress(answered)
            shown = answered.size
        }
        asks.mapValues { it.value.await() }
    }

    private fun failures(answers: Map<String, Answer>): List<EtaFailure> =
        answers.mapNotNull { (id, answer) -> (answer as? Answer.Refused)?.let { EtaFailure(id, it.error) } }

    private suspend fun askPole(poleId: String, operator: OperatorId, stopId: String): Answer =
        ask(poleId, operator, endpoints.stopBoard(operator, stopId, locale()))

    private suspend fun ask(board: String, operator: OperatorId, url: String): Answer =
        calls.get(url) { fetch(board, operator, url) }

    private suspend fun fetch(board: String, operator: OperatorId, url: String): Answer = try {
        // The minibus host answers 403 to a request with no User-Agent.
        val request = Request.Builder().url(url).header("User-Agent", "okhttp").build()
        val rows = parseBoard(operator, http.newCall(request).body())
        val observedAt = Instant.fromEpochMilliseconds(Clock.System.now().toEpochMilliseconds())
        Answer.Rows(rows, observedAt.toString()).also { lastGood[board] = it }
    } catch (e: InterruptedIOException) {
        refused(ErrorCode.UPSTREAM_TIMEOUT, e.message)
    } catch (e: IOException) {
        refused(ErrorCode.UPSTREAM_UNAVAILABLE, e.message)
    } catch (e: SerializationException) {
        refused(ErrorCode.UPSTREAM_UNAVAILABLE, "unreadable board: ${e.message}")
    }

    private fun refused(code: ErrorCode, message: String?) =
        Answer.Refused(WireError(code, message.orEmpty().take(200), retryable = true))
}

/** The body of a 2xx answer. Cancelling the coroutine cancels the call. */
private suspend fun Call.body(): String = suspendCancellableCoroutine { continuation ->
    continuation.invokeOnCancellation { cancel() }
    enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) = continuation.resumeWithException(e)

        override fun onResponse(call: Call, response: Response) {
            val text = try {
                response.use {
                    if (!it.isSuccessful) throw IOException("HTTP ${it.code}")
                    it.body.string()
                }
            } catch (e: IOException) {
                return continuation.resumeWithException(e)
            }
            continuation.resume(text)
        }
    })
}
