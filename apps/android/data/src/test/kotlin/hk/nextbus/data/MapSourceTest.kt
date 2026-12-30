package hk.nextbus.data

import hk.nextbus.kernel.Bound
import hk.nextbus.kernel.I18nText
import hk.nextbus.kernel.LatLng
import hk.nextbus.kernel.Locale
import hk.nextbus.kernel.OperatorId
import hk.nextbus.kernel.PathPoint
import hk.nextbus.kernel.Route
import hk.nextbus.kernel.RouteDetail
import hk.nextbus.kernel.RouteDetailStop
import hk.nextbus.kernel.Stop
import java.io.File
import java.io.IOException
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir

class MapSourceTest {
    @TempDir lateinit var dir: File
    private val server = MockWebServer()
    private val source by lazy { server.url("/xyz").toString().let { MapSource(dir, it, it) } }
    private val name = I18nText("a", "a", "a")

    /** Three stops going north along one road. */
    private val route = RouteDetail(
        Route("r", OperatorId.CTB, "1", Bound.OUTBOUND, "1", null, name, name),
        listOf(22.30, 22.31, 22.32).mapIndexed { i, lat ->
            RouteDetailStop(i + 1, Stop("$i", listOf("$i"), name, LatLng(lat, 114.1), emptyList()))
        },
    )

    @BeforeEach
    fun start() = server.start()

    @AfterEach
    fun stop() = server.close()

    private fun answer(body: String) = server.enqueue(MockResponse.Builder().body(body).build())

    private fun lines(vararg coordinates: String) = answer(
        coordinates.joinToString(",", """{"type":"FeatureCollection","features":[""", "]}") {
            """{"properties":{"ROUTE_ID":7,"ROUTE_SEQ":1},"geometry":{"type":"MultiLineString","coordinates":$it}}"""
        },
    )

    @Test
    fun `a line in pieces, drawn the other way, comes back whole and in the bus's order`() = runBlocking {
        lines("[[[114.1,22.32],[114.1,22.31]],[[114.1,22.31],[114.1,22.30]]]")
        val line = source.routeLine(route, "7")!!
        assertEquals(PathPoint(114.1, 22.30), line.first())
        assertEquals(PathPoint(114.1, 22.32), line.last())
        assertEquals("ROUTE_ID=7", server.takeRequest().url.queryParameter("where"))
    }

    @Test
    fun `without an id it asks by number, and a line somewhere else is not this route's`() = runBlocking {
        lines("[[[114.2,22.40],[114.2,22.50]]]")
        assertNull(source.routeLine(route, null))
        assertEquals("ROUTE_NAMEE='1'", server.takeRequest().url.queryParameter("where"))
    }

    @Test
    fun `a tile seen once is not asked for again, and survives the network going`() = runBlocking {
        answer("tile")
        val id = TileId(16, 1, 2)
        assertEquals("tile", source.labels(id, Locale.ZH_HANT).decodeToString())
        assertEquals("tile", source.labels(id, Locale.ZH_HANT).decodeToString())
        assertEquals(1, server.requestCount)
        assertEquals("/xyz/label/hk/tc/WGS84/16/1/2.png", server.takeRequest().url.encodedPath)
        server.close()
        assertEquals("tile", source.labels(id, Locale.ZH_HANT).decodeToString())
        assertTrue(assertThrows<IOException> { runBlocking { source.base(id) } }.message != null)
    }
}
