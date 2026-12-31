package hk.nextbus.app

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import hk.nextbus.app.ui.spread
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class PinsTest {
    private fun pill(x: Int, y: Int) = Rect(Offset(x.toFloat(), y.toFloat()), Size(50f, 22f))

    @Test
    fun `pins that do not touch stay where they are`() {
        val apart = listOf(pill(0, 0), pill(60, 0), pill(0, 30))
        assertEquals(apart, spread(apart))
    }

    @Test
    fun `pins on one spot end up clear of each other`() {
        val out = spread(listOf(pill(0, 0), pill(0, 0), pill(10, 5), pill(20, 3), pill(-8, 12)))
        for (i in out.indices) for (j in i + 1..out.lastIndex) {
            val shared = out[i].intersect(out[j])
            assertTrue(shared.width <= 1f || shared.height <= 1f, "$i and $j overlap by $shared")
        }
    }
}
