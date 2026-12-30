package hk.nextbus.data

import hk.nextbus.kernel.Bound
import hk.nextbus.kernel.Eta
import hk.nextbus.kernel.Locale
import hk.nextbus.kernel.OperatorId
import hk.nextbus.kernel.RemarkKind
import java.io.File
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.SerializationException
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

/** The adapters over recorded boards (2026-12-29). */
class BoardsTest {
    @TempDir lateinit var dir: File
    private lateinit var store: StaticStore

    @BeforeEach
    fun open() {
        store = TestDataset.store(dir)
    }

    private fun read(poleId: String, body: String): List<Eta> = runBlocking {
        store.boards(listOf(poleId)).single().let { it.readings(parseBoard(it.operator, body), "now") }
    }

    private fun times(eta: Eta) = eta.arrivals.map { it.substring(11, 16) }

    @Test
    fun `kmb readings are named by the dataset, and an empty route is dropped`() {
        val etas = read(TestDataset.KMB, recorded("kmb-stop"))
        assertEquals(listOf("265B", "265M"), etas.map { it.routeNo })
        val first = etas.first()
        assertEquals("r1", first.routeId)
        assertEquals(TestDataset.KMB, first.stopId)
        assertEquals(listOf("15:33", "15:50", "16:03"), times(first))
        assertEquals("8.1", first.fare)
        assertEquals("to 1", first.destination?.en)
        assertNull(first.remark)
        assertNull(first.remarkKind)
        assertEquals("2026-12-29T15:32:19+08:00", first.dataTimestamp)
        // Type 1 is running and only type 2 is listed: still shown, under the id the dataset would use.
        assertEquals("KMB:265M:outbound:1", etas.last().routeId)
        assertNull(etas.last().fare)
    }

    @Test
    fun `a service type may be a number or a string, and variants collapse to the sooner`() {
        fun row(type: String, eta: String) = """{"co":"KMB","route":"265B","dir":"O","service_type":$type,
            "seq":10,"eta":"$eta","rmk_en":"","rmk_tc":"","rmk_sc":"","data_timestamp":null}"""
        fun board(vararg rows: String) =
            """{"generated_timestamp":"g","data":[${rows.joinToString(",")}]}"""
        assertEquals(
            listOf("a", "b"),
            read(TestDataset.KMB, board(row("1", "b"), row("\"1\"", "a"))).single().arrivals,
        )
        val sooner = read(TestDataset.KMB, board(row("1", "b"), row("4", "a"))).single()
        assertEquals("KMB:265B:outbound:4", sooner.routeId)
        assertEquals("g", sooner.dataTimestamp)
    }

    @Test
    fun `citybus skips the slots its joint operator runs`() {
        val eta = read(TestDataset.CTB, recorded("citybus-stop")).first()
        assertEquals("r3", eta.routeId)
        assertEquals(Bound.INBOUND, eta.bound)
        assertEquals(listOf("15:37", "16:12"), times(eta))
        assertNull(eta.remark)
    }

    @Test
    fun `a citybus remark classifies in whichever language it was asked for`() {
        fun remark(text: String) = read(
            TestDataset.CTB,
            """{"generated_timestamp":"g","data":[{"route":"107","dir":"I","seq":30,"eta":"a","rmk":"$text"}]}""",
        ).single().remarkKind
        assertEquals(RemarkKind.SCHEDULED, remark("Scheduled Bus"))
        assertEquals(RemarkKind.LAST_BUS, remark("尾班車"))
        assertEquals(RemarkKind.INFO, remark("KMB Cycle"))
    }

    @Test
    fun `minibus readings join on route id and direction, never on the number`() {
        val etas = read(TestDataset.GMB, recorded("gmb-stop"))
        assertEquals(setOf("r4", "r7"), etas.map { it.routeId }.toSet())
        val terminus = etas.single { it.routeId == "r4" }
        // Two calls at one pole: the sooner wins, as at the edge.
        assertEquals(listOf("15:36", "15:48", "16:00"), times(terminus))
        assertEquals(RemarkKind.SCHEDULED, terminus.remarkKind)
        // r7 is listed only at the pole next door.
        assertEquals("9", etas.single { it.routeId == "r7" }.routeNo)
    }

    @Test
    fun `a disabled or unlisted minibus is dropped`() {
        fun row(id: Int, enabled: Boolean) = """{"route_id":$id,"route_seq":1,"stop_seq":1,
            "enabled":$enabled,"eta":[{"timestamp":"a","remarks_en":null}]}"""
        val body = """{"generated_timestamp":"g","data":[${row(2001276, false)},${row(1, true)}]}"""
        assertTrue(read(TestDataset.GMB, body).isEmpty())
    }

    @Test
    fun `one route's readings tell a circular's two calls apart`() = runBlocking<Unit> {
        val detail = store.route("r4")!!
        val etas = detail.readingsAt(TestDataset.GMB, parseBoard(OperatorId.GMB, recorded("gmb-stop")), "now")
        assertEquals(setOf(1, 17), etas.keys)
        assertEquals("15:36:00", etas.getValue(1).arrivals.first().substring(11, 19))
        assertEquals("15:36:36", etas.getValue(17).arrivals.first().substring(11, 19))
        assertNull(etas.getValue(17).remark)
    }

    @Test
    fun `citybus numbers another variant's stops, so its rows go to the nearest call`() = runBlocking<Unit> {
        val detail = store.route("r3")!!
        val body = recorded("citybus-stop").replace("\"seq\": 30", "\"seq\": 28")
        val etas = detail.readingsAt(TestDataset.CTB, parseBoard(OperatorId.CTB, body), "now")
        assertEquals("r3", etas.getValue(30).routeId)
    }

    @Test
    fun `citybus flips a loop's direction halfway, and only a loop's`() = runBlocking<Unit> {
        fun row(dir: String, seq: Int, eta: String) = """{"route":"85","dir":"$dir","seq":$seq,"eta":"$eta"}"""
        val rows = parseBoard(
            OperatorId.CTB,
            """{"generated_timestamp":"g","data":[${row("I", 3, "back")},${row("O", 1, "out")}]}""",
        )
        val loop = store.route("r9")!!
        assertEquals(mapOf(1 to "out", 3 to "back"), arrivals(loop.readingsAt(TestDataset.CTB, rows, "now")))
        val oneWay = loop.copy(stops = loop.stops.take(2))
        assertEquals(mapOf(1 to "out"), arrivals(oneWay.readingsAt(TestDataset.CTB, rows, "now")))
    }

    @Test
    fun `a stop board files a loop's far half under the loop`() {
        fun row(no: String, seq: Int, eta: String?, rmk: String = "") =
            """{"route":"$no","dir":"I","seq":$seq,"eta":${eta?.let { "\"$it\"" }},"rmk":"$rmk"}"""
        val etas = read(
            TestDataset.CTB,
            """{"generated_timestamp":"g","data":[${row("85", 3, "b")},${row("107", 30, null, "KMB Cycle")},
                ${row("107", 30, "a")}]}""",
        ).associateBy { it.routeNo }
        assertEquals("r9", etas.getValue("85").routeId)
        assertEquals(Bound.OUTBOUND, etas.getValue("85").bound)
        assertEquals("to 9", etas.getValue("85").destination?.en)
        // Not a loop, so its direction stands; and the empty slot's remark is not this bus's.
        assertEquals(Bound.INBOUND, etas.getValue("107").bound)
        assertNull(etas.getValue("107").remark)
    }

    private fun arrivals(etas: Map<Int, Eta>) = etas.mapValues { it.value.arrivals.single() }

    @Test
    fun `kmb's route feed matches on direction and seq`() = runBlocking<Unit> {
        val rows = parseBoard(OperatorId.KMB, recorded("kmb-route"))
        val out = store.route("r5")!!.readingsAlong(rows, "now")
        val back = store.route("r6")!!.readingsAlong(rows, "now")
        assertEquals("r5", out.getValue(1).routeId)
        assertEquals(TestDataset.KMB, out.getValue(1).stopId)
        assertTrue(out.getValue(1).arrivals != back.getValue(1).arrivals)
        assertEquals(setOf(1, 2), back.keys)
    }

    @Test
    fun `a body that is not a board throws`() {
        for (operator in listOf(OperatorId.KMB, OperatorId.CTB, OperatorId.GMB)) {
            for (body in listOf("", "<html>", "[]", "{}", """{"generated_timestamp":"g","data":[{}]}""")) {
                assertThrows(SerializationException::class.java) { parseBoard(operator, body) }
            }
        }
    }

    @Test
    fun `citybus is asked in the rider's language`() {
        fun url(locale: Locale) = Endpoints().stopBoard(OperatorId.CTB, "1", locale).substringAfter("lang=")
        assertEquals("zh-hant", url(Locale.ZH_HANT))
        assertEquals("zh-hans", url(Locale.ZH_HANS))
        assertEquals("en", url(Locale.EN))
    }
}
