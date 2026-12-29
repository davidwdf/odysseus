package hk.nextbus.kernel.corpus

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test

/** The harness can fail. Without this, a comparator that accepts everything looks like a good port. */
class HarnessTest {
    private fun problems(expect: String, actual: String, matching: Matching = Matching()): Int =
        differences(SpecJson.parseToJsonElement(expect), SpecJson.parseToJsonElement(actual), matching).size

    @Test
    fun `a difference on either side is reported`() {
        assertEquals(0, problems("""{"a":1,"b":[1,2]}""", """{"b":[1,2],"a":1}"""))
        assertEquals(1, problems("""{"a":1}""", """{"a":2}"""))
        assertEquals(1, problems("""{"a":1}""", """{}"""))
        assertEquals(1, problems("""{}""", """{"a":1}"""))
        assertEquals(1, problems("""[1,2]""", """[1]"""))
        assertEquals(1, problems(""""1"""", "1"))
        assertEquals(1, problems("null", """"""""))
    }

    @Test
    fun `null and absent are the same, and 60 equals 60 point 0`() {
        assertEquals(0, problems("""{"a":null}""", """{}"""))
        assertEquals(0, problems("""{}""", """{"a":null}"""))
        assertEquals(0, problems("60", "60.0"))
    }

    @Test
    fun `a tolerance covers doubles, never integers`() {
        assertEquals(0, problems("""{"m":5.0,"tolerance":0.5}""", """{"m":5.4}"""))
        assertEquals(1, problems("""{"m":5.0,"tolerance":0.5}""", """{"m":5.6}"""))
        assertEquals(1, problems("""{"n":5,"tolerance":2}""", """{"n":6}"""))
        assertEquals(1, problems("""{"m":5.0,"tolerance":0.5}""", """{"m":NaN}"""))
        val tight = Matching(tolerances = mapOf("m" to 0.1))
        assertEquals(1, problems("""{"m":5.0,"tolerance":0.5}""", """{"m":5.4}""", tight))
    }

    @Test
    fun `a missing group is an error`() {
        assertThrows(IllegalStateException::class.java) { Corpus.cases("geo", "noSuchGroup") }
        assertThrows(IllegalStateException::class.java) { Corpus.cases("no-such-module", "x") }
    }
}
