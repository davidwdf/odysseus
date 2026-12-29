package hk.nextbus.kernel

import kotlinx.serialization.encodeToString
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class TypesTest {
    private val eta = """
        {"routeId":"x","stopId":"NLB:1","operator":"NLB","routeNo":"11","bound":"sideways",
         "arrivals":[],"fare":null,"dataTimestamp":"2026-07-29T14:30:00+08:00",
         "observedAt":"2026-07-29T06:30:02.000Z","addedLater":{"a":1}}
    """

    @Test
    fun `unknown members and unknown fields decode and round-trip`() {
        val decoded = KernelJson.decodeFromString<Eta>(eta)
        assertEquals(OperatorId("NLB"), decoded.operator)
        assertEquals("sideways", decoded.bound.value)
        assertEquals(decoded, KernelJson.decodeFromString<Eta>(KernelJson.encodeToString(decoded)))
    }

    @Test
    fun `null and absent both read as null`() {
        val decoded = KernelJson.decodeFromString<Eta>(eta)
        assertNull(decoded.fare)
        assertNull(decoded.remark)
        assertNull(decoded.remarkKind)
    }

    @Test
    fun `a path point is lng then lat on the wire`() {
        val point = KernelJson.decodeFromString<PathPoint>("[114.17,22.3]")
        assertEquals(PathPoint(lng = 114.17, lat = 22.3), point)
        assertEquals("[114.17,22.3]", KernelJson.encodeToString(point))
    }
}
