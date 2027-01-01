package hk.nextbus.app

import hk.nextbus.app.ui.matchBuses
import hk.nextbus.data.LiveEtas
import hk.nextbus.kernel.BusMarker
import hk.nextbus.kernel.FeedNoticeKind
import hk.nextbus.kernel.LatLng
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class LiveTest {
    private val minute = 60_000L

    @Test
    fun `loading, could not ask and no buses stay apart through a slow second round`() {
        val asked = PoleTimes().asking(listOf("a", "b", "c"), NOW)
        assertEquals(Silence.WAITING, asked.board.silence(listOf("a")))

        val first = asked.report(LiveEtas(listOf(eta("a", 5)), listOf(failure("b")), emptySet()), NOW)
        assertEquals(Silence.COULD_NOT_ASK, first.board.silence(listOf("b")))
        assertEquals(Silence.NO_BUSES, first.board.silence(listOf("c")))

        // The next round has reached only "a": what was known of the others must not turn into loading.
        val second = first.report(LiveEtas(listOf(eta("a", 4)), emptyList(), setOf("b", "c")), NOW + 1)
        assertEquals(Silence.COULD_NOT_ASK, second.board.silence(listOf("b")))
        assertEquals(Silence.NO_BUSES, second.board.silence(listOf("c")))
    }

    @Test
    fun `moving keeps the times of poles still in reach and loads the rest`() {
        val before = PoleTimes().asking(listOf("a", "b"), NOW)
            .report(LiveEtas(listOf(eta("a", 5), eta("b", 6)), emptyList(), emptySet()), NOW)
        val after = before.asking(listOf("b", "c"), NOW + minute)
        assertEquals(listOf("b"), after.etas.map { it.stopId })
        assertEquals(setOf("c"), after.board.waiting)
    }

    @Test
    fun `coming back after a while loads again rather than showing old times`() {
        val before = PoleTimes().asking(listOf("a"), NOW)
            .report(LiveEtas(listOf(eta("a", 50)), emptyList(), emptySet()), NOW)
        val after = before.asking(listOf("a"), NOW + 10 * minute)
        assertEquals(emptyList<Any>(), after.etas)
        assertEquals(Silence.WAITING, after.board.silence(listOf("a")))
        assertEquals(FeedNoticeKind.NONE, after.notice(online = true).kind)
    }

    @Test
    fun `a bus that has left does not hide the next one`() {
        val times = PoleTimes().asking(listOf("a"), NOW)
            .report(LiveEtas(listOf(eta("a", -3, 7)), emptyList(), emptySet()), NOW)
        assertEquals(listOf(iso(7)), times.upcoming.single().arrivals)
    }

    @Test
    fun `one pole failing is not the whole screen failing`() {
        val asked = PoleTimes().asking(listOf("a", "b"), NOW)
        val one = asked.report(LiveEtas(listOf(eta("a", 5)), listOf(failure("b")), emptySet()), NOW)
        assertEquals(FeedNoticeKind.NONE, one.notice(online = true).kind)
        val both = asked.report(LiveEtas(emptyList(), listOf(failure("a"), failure("b")), emptySet()), NOW)
        assertEquals(FeedNoticeKind.UNREACHABLE, both.notice(online = true).kind)
        assertEquals(FeedNoticeKind.OFFLINE, both.notice(online = false).kind)
    }

    @Test
    fun `a stop that did not answer does not conjure up a bus after it`() {
        val line = route("r", listOf("a", "b", "c", "d"))
        // One bus, on its way to b. Reading c's silence as "no bus" would put another before d.
        assertEquals(
            listOf(BusMarker(1, atStop = false)),
            busMarkers(line, line.round(20, 2, null, 6, failed = setOf("c")), NOW),
        )
        // The gap closes without renumbering the stops behind it.
        assertEquals(
            listOf(BusMarker(3, atStop = true)),
            busMarkers(line, line.round(20, 22, null, 0, failed = setOf("c")), NOW),
        )
    }

    @Test
    fun `buses move only when a round ends, and go when nothing answers for a while`() {
        val line = route("r", listOf("a", "b", "c"))
        val placed = null.after(line, line.round(20, 2, 5), NOW)
        val half = line.round(20, null, 1, pending = setOf("b"))
        assertEquals(placed, placed.after(line, half, NOW + 1000))
        assertNull(null.after(line, half, NOW))

        val silence = line.round(20, 2, 5, failed = setOf("a", "b", "c"))
        assertEquals(placed, placed.after(line, silence, NOW + minute))
        assertNull(placed.after(line, silence, NOW + 3 * minute))
    }

    @Test
    fun `the rider's stop is their own pole, else the nearest one across the road`() {
        val line = route("r", listOf("a", "b", "c"))
        val across = route("s", listOf("z", "y", "x"), east = 114.1702)
        assertEquals("b", boardingStop(line, "b", null))
        assertEquals("y", boardingStop(across, "b", line.stops[1].stop.location))
        assertNull(boardingStop(across, null, null))
    }

    @Test
    fun `the nearest stop is named only from a sure fix with a stop in reach`() {
        val line = route("r", listOf("a", "b", "c"))
        fun fix(at: LatLng, accuracyM: Float) = Fix(at, accuracyM, NOW, remembered = false)
        val at = line.stops[1].stop.location
        assertEquals(1, nearestStop(line, fix(at, 20f)))
        assertEquals(-1, nearestStop(line, fix(at, 2000f)))
        assertEquals(-1, nearestStop(line, fix(LatLng(at.lat + 0.1, at.lng), 20f)))
        assertEquals(-1, nearestStop(line, null))
    }

    @Test
    fun `a bus keeps its token as it moves and never runs backwards`() {
        assertEquals(listOf(0, 1), matchBuses(listOf(2f, 9f), listOf(3f, 10.5f)))
        // The one at the front has finished, and one has set out.
        assertEquals(listOf(null, 0), matchBuses(listOf(5f, 20f), listOf(0.5f, 6f)))
        // Two buses closed up behind one position: the nearer one is it.
        assertEquals(listOf(1), matchBuses(listOf(2f, 9f), listOf(10f)))
        assertEquals(listOf(null), matchBuses(listOf(9f), listOf(3f)))
        // Close together: standing still, both moving up, and the front one guessed half a stop back.
        assertEquals(listOf(0, 1), matchBuses(listOf(18f, 19f), listOf(18f, 19f)))
        assertEquals(listOf(0, 1), matchBuses(listOf(18.5f, 19f), listOf(19f, 19.5f)))
        assertEquals(listOf(0, 1), matchBuses(listOf(10f, 11f), listOf(10f, 10.5f)))
    }
}
