package hk.nextbus.data

import hk.nextbus.kernel.LatLng
import hk.nextbus.kernel.Locale
import hk.nextbus.kernel.OperatorId
import java.io.File
import java.security.KeyStore
import java.security.cert.CertificateFactory
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource
import kotlin.time.measureTimedValue
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test

/** Real operators, small sample. Excluded from `test`; run with `./gradlew :data:liveSmoke`. */
@Tag("live")
class LiveSmoke {
    companion object {
        /** KMB's host chains to Hongkong Post Root CA 3, which JDK 17 does not carry. macOS does. */
        @JvmStatic
        @BeforeAll
        fun trustTheSystemRoots() {
            val roots = File("/etc/ssl/cert.pem").takeIf { it.isFile } ?: return
            val store = KeyStore.getInstance("PKCS12").apply { load(null, null) }
            roots.inputStream().use { CertificateFactory.getInstance("X.509").generateCertificates(it) }
                .forEachIndexed { i, root -> store.setCertificateEntry("root$i", root) }
            val file = File.createTempFile("roots", ".p12").apply { deleteOnExit() }
            file.outputStream().use { store.store(it, "changeit".toCharArray()) }
            System.setProperty("javax.net.ssl.trustStore", file.path)
            System.setProperty("javax.net.ssl.trustStorePassword", "changeit")
        }
    }

    private val store = TestDataset.shipped()

    @Test
    fun `stops of all three operators`() = runBlocking<Unit> {
        val repository = EtaRepository(store) { Locale.EN }
        val seen = mutableSetOf<OperatorId>()
        for (at in listOf(LatLng(22.3193, 114.1694), LatLng(22.2819, 114.1580), LatLng(22.4445, 114.0222))) {
            val places = store.nearby(at, limit = 6)
            val poles = places.flatMap { it.stop.poleIds }
            val (report, took) = measureTimedValue { repository.etas(poles) }
            println("$at: ${poles.size} poles, ${report.etas.size} readings, failed ${report.failed} in $took")
            report.etas.groupBy { it.operator }.forEach { (operator, etas) ->
                seen += operator
                etas.take(3).forEach { println("  $operator ${it.routeNo} → ${it.destination?.en} ${it.arrivals.map { t -> t.substring(11, 16) }} ${it.remark?.en ?: ""}") }
            }
        }
        assertTrue(seen.containsAll(listOf(OperatorId.KMB, OperatorId.CTB, OperatorId.GMB)))
        repository.close()
    }

    @Test
    fun `long routes`() = runBlocking<Unit> {
        // The longest Citybus route (a loop), a two-way one, a long minibus and a KMB.
        val picks = listOf("CTB:85:outbound:1", "CTB:182:outbound:1", "GMB:87:outbound:2008520", "KMB:1A:outbound:1")
            .map { store.route(it)!! }
        for (detail in picks) {
            val repository = EtaRepository(store, { Locale.EN }, Endpoints(), EtaTimings(freshFor = Duration.ZERO))
            var started = TimeSource.Monotonic.markNow()
            println("${detail.route.id}, ${detail.stops.size} stops")
            val live = repository.watchRoute(detail.route.id, 2.seconds).onEach {
                println("  ${started.elapsedNow()}: ${it.etas.size} times, ${it.pending.size} pending, ${it.failed.size} failed")
                if (it.isComplete) started = TimeSource.Monotonic.markNow() + 2.seconds
            }.filter { it.isComplete }.take(2).toList().last()
            assertTrue(live.etas.size > detail.stops.size / 2)
            repository.close()
            delay(500)
        }
    }
}
