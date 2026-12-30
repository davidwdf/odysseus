package hk.nextbus.app

import hk.nextbus.data.LiveEtas
import hk.nextbus.kernel.Bound
import hk.nextbus.kernel.Eta
import hk.nextbus.kernel.EtaFailure
import hk.nextbus.kernel.OperatorId
import hk.nextbus.kernel.RouteSummary
import hk.nextbus.kernel.StopDetail
import hk.nextbus.kernel.StopDetailRoute
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class WatchTest {
    private val route = route("KMB:1:outbound:1", listOf("a", "b"))
    private val place = StopDetail(
        route.stops[1].stop,
        listOf(
            StopDetailRoute(
                stopId = "b",
                route = RouteSummary(
                    "KMB:1:outbound:1", OperatorId.KMB, "1", Bound.OUTBOUND, "1", null, text("A"), text("B"),
                ),
            ),
        ),
        members = emptyList(),
    )
    private val pole = WatchedPole(watchRecord(route, "b", iso(0))!!, place)

    private fun live(vararg etas: Eta, failed: List<EtaFailure> = emptyList()) =
        LiveEtas(etas.toList(), failed, emptySet())

    @Test
    fun `another variant of the line is still the bus`() {
        val variant = eta("b", 4, routeId = "KMB:1:outbound:9")
        val seen = pole.report(live(variant), NOW).etas.single()
        assertEquals("KMB:1:outbound:1", seen.routeId)
        assertEquals(variant.arrivals, seen.arrivals)
        assertEquals(emptyList<Eta>(), pole.report(live(eta("a", 2)), NOW).etas)
    }

    @Test
    fun `one missed round keeps the times, and a longer silence is said`() {
        val kept = eta("b", 4)
        assertNull(pole.report(live(kept), NOW).failed)
        assertNull(pole.report(live(kept, failed = listOf(failure("b"))), NOW + 30_000).failed)
        assertEquals("b", pole.report(live(kept, failed = listOf(failure("b"))), NOW + 200_000).failed?.single()?.stopId)
        assertNull(pole.report(live(kept), NOW + 230_000).failed)
    }

    @Test
    fun `a pole that never answered could not be asked`() {
        assertEquals("b", pole.report(live(failed = listOf(failure("b"))), NOW).failed?.single()?.stopId)
        assertNull(watchRecord(route, "elsewhere", iso(0)))
    }
}
