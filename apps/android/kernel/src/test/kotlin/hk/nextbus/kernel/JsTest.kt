package hk.nextbus.kernel

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** Expected values were read off Node, not reasoned out. */
class JsTest {
    @Test
    fun `jsRound sends halves up`() {
        val cases = mapOf(
            0.5 to 1.0, 1.5 to 2.0, 2.5 to 3.0, -0.5 to 0.0, -1.5 to -1.0, -2.5 to -2.0,
            0.49999999999999994 to 0.0, -0.2 to 0.0, 4503599627370497.0 to 4503599627370497.0,
        )
        cases.forEach { (input, expected) -> assertEquals(expected, jsRound(input), "$input") }
    }

    @Test
    fun `toFixed1 rounds the stored value`() {
        val cases = mapOf(
            0.0 to "0.0", -0.0 to "0.0", 1.05 to "1.1", 1.15 to "1.1", 1.25 to "1.3", 1.35 to "1.4",
            1.45 to "1.4", 0.05 to "0.1", 0.049 to "0.0", 9.95 to "9.9", 9.96 to "10.0",
            1e-30 to "0.0", 123456789.25 to "123456789.3", -1.25 to "-1.3",
        )
        cases.forEach { (input, expected) -> assertEquals(expected, toFixed1(input), "$input") }
    }

    @Test
    fun `numbers and dates convert as JavaScript's do`() {
        val numbers = listOf("6.70", " 5 ", "", ".5", "5.", "1e2", "5f", "abc", "1,000").map(::jsNumber)
        assertEquals(listOf(6.7, 5.0, 0.0, 0.5, 5.0, 100.0, null, null, null), numbers)
        assertEquals(listOf("62", "62.5", "0"), listOf(62.0, 62.5, 0.0).map(::jsString))
        assertEquals("2026-08-12T06:19:00.000Z", toIsoString(1_786_515_540_000))
        assertEquals("2026-08-12T06:19:00.050Z", toIsoString(1_786_515_540_050))
        assertEquals("1969-12-31T23:59:59.999Z", toIsoString(-1))
    }

    @Test
    fun `names use JavaScript's idea of a space, a word and a letter`() {
        assertEquals("Foo", stripCircular("\uFEFF\u3000Foo\u00A0(CIRCULAR)\u3000"))
        assertEquals(StopCodeSplit("Foo", "AB12"), splitStopCode("Foo\u00A0(AB12)\u3000"))
        assertEquals(false, isCircular("c\u0131rcular"))
        val names = listOf("起點", "轉車站BBI", "BBI2", "終點")
        val stops = names.map { MarkerStop(LatLng(22.3, 114.1), it) }
        assertEquals(
            listOf(StopMarkerKind.INTERCHANGE, StopMarkerKind.STOP),
            routeMarkers(stops).slice(1..2).map { it.kind },
        )
    }
}
