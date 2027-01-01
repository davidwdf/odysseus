package hk.nextbus.app

import hk.nextbus.app.ui.routeShape
import hk.nextbus.kernel.LatLng
import hk.nextbus.kernel.PathPoint
import hk.nextbus.kernel.latToWorldY
import hk.nextbus.kernel.lngToWorldX
import kotlin.math.hypot
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class RouteShapeTest {
    private fun metres(point: Pair<Double, Double>, lat: Double, lng: Double) =
        hypot(point.first - lngToWorldX(lng, 1.0), point.second - latToWorldY(lat, 1.0)) * 37_100_000

    @Test
    fun `stops are joined straight when the road is not known`() {
        val shape = routeShape(listOf(LatLng(22.30, 114.10), LatLng(22.30, 114.12), LatLng(22.32, 114.12)), null)
        assertEquals(2, shape.last)
        assertTrue(metres(shape.point(0.5f), 22.30, 114.11) < 2)
        assertTrue(metres(shape.point(2f), 22.32, 114.12) < 2)
    }

    @Test
    fun `the road is cut where each stop stands beside it`() {
        val road = listOf(PathPoint(114.10, 22.30), PathPoint(114.12, 22.30), PathPoint(114.12, 22.32))
        val shape = routeShape(listOf(LatLng(22.3001, 114.105), LatLng(22.31, 114.1201)), road)
        assertTrue(metres(shape.point(0f), 22.30, 114.105) < 2)
        assertTrue(metres(shape.point(1f), 22.31, 114.12) < 2)
        // Round the corner, not across it.
        assertEquals(3, shape.legs.single().xs.size)
    }

    @Test
    fun `a road that goes out and back passes the same place twice, in order`() {
        val road = listOf(PathPoint(114.10, 22.30), PathPoint(114.12, 22.30), PathPoint(114.10, 22.30))
        val shape = routeShape(
            listOf(LatLng(22.30, 114.10), LatLng(22.3001, 114.11), LatLng(22.30, 114.12), LatLng(22.2999, 114.11), LatLng(22.30, 114.10)),
            road,
        )
        shape.legs.forEach { assertEquals(shape.legs[0].length, it.length, it.length * 0.01) }
    }

    @Test
    fun `a stop is on the left of the road, each way along it`() {
        val road = listOf(PathPoint(114.10, 22.30), PathPoint(114.12, 22.30), PathPoint(114.10, 22.30))
        val kerbs = routeShape(
            listOf(LatLng(22.30, 114.10), LatLng(22.3001, 114.11), LatLng(22.30, 114.12), LatLng(22.2999, 114.11), LatLng(22.30, 114.10)),
            road,
        ).kerbs
        // Up the screen is less than 0: going east the kerb is to the north, and coming back to the south.
        assertEquals(listOf(-1f, -1f, -1f, 1f, 1f), kerbs.map { it.y })
    }
}
