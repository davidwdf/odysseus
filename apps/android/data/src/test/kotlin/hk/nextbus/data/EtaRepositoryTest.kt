package hk.nextbus.data

import hk.nextbus.kernel.ErrorCode
import hk.nextbus.kernel.LiveArrivals
import hk.nextbus.kernel.Locale
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class EtaRepositoryTest {
    @TempDir lateinit var dir: File
    private val store by lazy { TestDataset.store(dir) }
    private val server = MockWebServer()
    private val requests = ConcurrentLinkedQueue<RecordedRequest>()

    private val kmb = "/stop-eta/3ECEF3B735084236"
    private val ctb = "/CTB/002294"
    private val gmb = "/eta/stop/20001207"

    /** Path fragment → answer. Anything unlisted is a healthy, empty board. */
    private val answers = ConcurrentHashMap<String, MockResponse>()

    @BeforeEach
    fun start() {
        answers[kmb] = board("kmb-stop")
        answers[ctb] = board("citybus-stop")
        answers[gmb] = board("gmb-stop")
        answers["/route-eta/6/1"] = board("kmb-route")
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                requests += request
                return answers.entries.firstOrNull { it.key in request.target }?.value ?: EMPTY
            }
        }
        server.start()
    }

    @AfterEach
    fun stop() = server.close()

    private fun board(name: String, delay: Duration = Duration.ZERO) = MockResponse.Builder()
        .body(recorded(name)).headersDelay(delay.inWholeMilliseconds, TimeUnit.MILLISECONDS).build()

    private fun status(code: Int) = MockResponse.Builder().code(code).build()
    private fun asked(path: String) = requests.count { path in it.target }

    private fun repository(timings: EtaTimings = EtaTimings(), locale: Locale = Locale.EN): EtaRepository {
        val base = server.url("/").toString().removeSuffix("/")
        return EtaRepository(store, { locale }, Endpoints(base, base, base), timings)
    }

    private val everyPoll = EtaTimings(freshFor = Duration.ZERO)

    private fun test(block: suspend CoroutineScope.() -> Unit) =
        runBlocking(Dispatchers.Default) { withTimeout(20.seconds) { block() } }

    @Test
    fun `asks each pole once, folded ones included, and always says who is asking`() = test {
        val report = repository().etas(TestDataset.run { listOf(KMB, KMB, KMB_ALIAS, CTB, GMB) })
        assertNull(report.failed)
        assertEquals(4, requests.size)
        assertTrue(requests.all { !it.headers["User-Agent"].isNullOrBlank() })
        assertEquals(setOf("r1", "KMB:265M:outbound:1", "r3", "CTB:77:outbound:1", "r4", "r7"),
            report.etas.map { it.routeId }.toSet())
        assertEquals(report.etas.sortedWith(compareBy({ it.stopId }, { it.routeId })), report.etas)
    }

    @Test
    fun `a failure of any kind names the pole and spares the others`() = test {
        answers[ctb] = status(503)
        answers[gmb] = MockResponse.Builder().body("<html>busy</html>").build()
        val report = repository().etas(listOf(TestDataset.KMB, TestDataset.CTB, TestDataset.GMB, "KMB:GONE"))
        assertEquals(2, report.etas.size)
        assertEquals(
            mapOf(
                TestDataset.CTB to ErrorCode.UPSTREAM_UNAVAILABLE,
                TestDataset.GMB to ErrorCode.UPSTREAM_UNAVAILABLE,
                "KMB:GONE" to ErrorCode.NOT_FOUND,
            ),
            report.failed!!.associate { it.stopId to it.error.code },
        )
        assertFalse(report.failed!!.single { it.stopId == "KMB:GONE" }.error.retryable)
    }

    @Test
    fun `a hung pole times out`() = test {
        answers[ctb] = board("citybus-stop", 5.seconds)
        val report = repository(EtaTimings(callTimeout = 300.milliseconds)).etas(listOf(TestDataset.CTB))
        assertEquals(ErrorCode.UPSTREAM_TIMEOUT, report.failed!!.single().error.code)
    }

    @Test
    fun `a pole that stops answering keeps its last reading, even for a new watcher`() = test {
        val repository = repository(everyPoll)
        val good = repository.etas(listOf(TestDataset.KMB))
        answers[kmb] = status(500)
        val held = repository.watch(listOf(TestDataset.KMB)).first()
        assertEquals(good.etas, held.etas)
        assertEquals(listOf(TestDataset.KMB), held.failed.map { it.stopId })
        // An answer with nothing in it is different: those buses have gone.
        answers[kmb] = EMPTY
        assertTrue(repository.etas(listOf(TestDataset.KMB)).etas.isEmpty())
    }

    @Test
    fun `callers at the same moment share one request, and so does a later one while it is fresh`() = test {
        answers[kmb] = board("kmb-stop", 200.milliseconds)
        val repository = repository()
        val reports = List(10) { async { repository.etas(listOf(TestDataset.KMB)) } }.map { it.await() }
        assertEquals(1, reports.toSet().size)
        repository.etas(listOf(TestDataset.KMB))
        assertEquals(1, asked(kmb))
    }

    @Test
    fun `a failure is not remembered as an answer`() = test {
        answers[kmb] = status(500)
        val repository = repository()
        repository.etas(listOf(TestDataset.KMB))
        answers[kmb] = board("kmb-stop")
        assertNull(repository.etas(listOf(TestDataset.KMB)).failed)
    }

    @Test
    fun `one caller leaving does not cancel another's request`() = test {
        answers[kmb] = board("kmb-stop", 400.milliseconds)
        val repository = repository()
        val leaver = launch { repository.etas(listOf(TestDataset.KMB)) }
        val stayer = async { repository.etas(listOf(TestDataset.KMB)) }
        delay(150)
        leaver.cancel()
        assertNull(stayer.await().failed)
        assertEquals(1, asked(kmb))
    }

    @Test
    fun `a watch is cold, polls while collected, and stops with its collector`() = test {
        val watch = repository(everyPoll).watch(listOf(TestDataset.KMB), 100.milliseconds)
        delay(200)
        assertEquals(0, requests.size)
        assertEquals(3, watch.take(3).toList().size)
        val soFar = requests.size
        delay(400)
        assertEquals(soFar, requests.size)
    }

    @Test
    fun `cancelling mid-request returns at once, and the next watch starts clean`() = test {
        answers[kmb] = board("kmb-stop", 3.seconds)
        val repository = repository()
        val job = launch { repository.watch(listOf(TestDataset.KMB)).collect {} }
        while (asked(kmb) == 0) delay(10)
        val started = TimeSource.Monotonic.markNow()
        job.cancel()
        job.join()
        assertTrue(started.elapsedNow() < 1.seconds)
        answers[kmb] = board("kmb-stop")
        assertTrue(repository.watch(listOf(TestDataset.KMB)).first().isComplete)
        assertEquals(2, asked(kmb))
    }

    @Test
    fun `a slow pole does not hold up the rest`() = test {
        answers[ctb] = board("citybus-stop", 600.milliseconds)
        val (partial, whole) = repository(EtaTimings(stopPartials = 200.milliseconds))
            .watch(listOf(TestDataset.KMB, TestDataset.CTB)).take(2).toList()
        assertEquals(setOf(TestDataset.CTB), partial.pending)
        assertEquals(setOf(TestDataset.KMB), partial.etas.map { it.stopId }.toSet())
        assertTrue(whole.isComplete && whole.etas.size > partial.etas.size)
    }

    @Test
    fun `a kmb route is one request, shared by both directions`() = test {
        val repository = repository()
        val out = repository.watchRoute("r5").first()
        val back = repository.watchRoute("r6").first()
        assertTrue(out.isComplete && out.failed.isEmpty())
        assertEquals(setOf(1, 2, 3), out.etas.keys)
        assertEquals("r6", back.etas.getValue(1).routeId)
        assertEquals(1, requests.size)
    }

    @Test
    fun `a kmb route that fails says so for every pole and keeps its times`() = test {
        val repository = repository(everyPoll)
        val good = repository.watchRoute("r5").first()
        answers["/route-eta/6/1"] = status(502)
        val held = repository.watchRoute("r5").first()
        assertEquals(good.etas, held.etas)
        assertEquals(3, held.failed.size)

        val detail = store.route("r5")!!
        assertNull(detail.withLive(held).liveArrivals)
        val never = detail.withLive(held.copy(etas = emptyMap()))
        assertEquals(LiveArrivals.UNAVAILABLE, never.liveArrivals)
        assertNull(detail.withLive(good).failed)
    }

    @Test
    fun `other routes are asked pole by pole, once each, sharing a stop's board`() = test {
        val repository = repository()
        repository.etas(listOf(TestDataset.GMB))
        val live = repository.watchRoute("r4").first { it.isComplete }
        assertEquals(1, asked(gmb))
        assertEquals(setOf(1, 17), live.etas.keys)
        assertTrue(live.etas.values.all { it.routeId == "r4" })
        val detail = store.route("r4")!!.withLive(live)
        assertEquals(listOf(true, false, true), detail.stops.map { it.eta != null })
    }

    @Test
    fun `a route round slower than its cadence fills in and never overlaps the next`() = test {
        val inFlight = AtomicInteger()
        val worst = AtomicInteger()
        val healthy = server.dispatcher
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                worst.accumulateAndGet(inFlight.incrementAndGet(), ::maxOf)
                Thread.sleep(if (gmb in request.target) 500 else 20)
                inFlight.decrementAndGet()
                return healthy.dispatch(request)
            }
        }
        val seen = CopyOnWriteArrayList<LiveRoute>()
        val timings = EtaTimings(freshFor = Duration.ZERO, routePartials = 50.milliseconds)
        repository(timings).watchRoute("r4", 100.milliseconds).take(4).collect { seen += it }

        // Two poles, so two in flight; a third would be the next round starting early.
        assertEquals(2, worst.get())
        assertEquals(listOf(false, true, false, true), seen.map { it.isComplete })
        assertEquals(setOf(TestDataset.GMB), seen[0].pending)
        // The second round starts from the first one's times rather than from nothing.
        assertTrue(seen[0].etas.isEmpty())
        assertEquals(seen[1].etas, seen[2].etas)
    }

    @Test
    fun `an unknown route completes without a word`() = test {
        assertTrue(repository().watchRoute("nope").toList().isEmpty())
    }

    @Test
    fun `closing cancels what is in flight`() = test {
        answers[kmb] = board("kmb-stop", 5.seconds)
        val repository = repository()
        val job = launch { repository.watch(listOf(TestDataset.KMB)).collect {} }
        while (asked(kmb) == 0) delay(10)
        repository.close()
        withTimeout(1.seconds) { job.join() }
    }

    private companion object {
        val EMPTY = MockResponse.Builder().body("""{"generated_timestamp":"g","data":[]}""").build()
    }
}
