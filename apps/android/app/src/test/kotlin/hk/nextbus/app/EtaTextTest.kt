package hk.nextbus.app

import hk.nextbus.app.ui.ValueChange
import hk.nextbus.app.ui.splitChange
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class EtaTextTest {
    @Test
    fun `only the digits that changed roll`() {
        assertEquals(ValueChange("5", "", "2", "1"), splitChange("52", "51"))
        assertEquals(ValueChange("", "", "10", "9"), splitChange("10", "9"))
        assertEquals(ValueChange("1", "", "1", ""), splitChange("11", "1"))
        assertEquals(ValueChange("", "2", "4", "3"), splitChange("42", "32"))
        assertEquals(ValueChange("7", "", "", ""), splitChange("7", "7"))
    }
}
