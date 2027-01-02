package hk.nextbus.app

import hk.nextbus.app.ui.gather
import hk.nextbus.kernel.I18nText
import hk.nextbus.kernel.StopLite
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class CrowdTest {
    private fun stop(id: Int, lng: Double) = StopLite("$id", I18nText("", "", ""), 22.3, lng, emptyList())

    /** Three within 100 m, and one 5 km away. */
    private val stops = listOf(stop(1, 114.1700), stop(2, 114.1705), stop(3, 114.1710), stop(4, 114.2200))

    @Test
    fun `stops that would touch are one number, and no stop is lost or counted twice`() {
        val bunches = gather(stops, 13)
        assertEquals(listOf(3, 1), bunches.map { it.stops.size })
        for (zoom in 10..17) assertEquals(listOf("1", "2", "3", "4"), gather(stops, zoom).flatMap { it.stops }.map { it.id }.sorted())
    }

    @Test
    fun `close in, each stop has its own dot`() {
        assertEquals(4, gather(stops, 16).size)
    }
}
