package hk.nextbus.kernel

import kotlinx.serialization.Serializable

/** A bus on its way to stop [toIndex], or standing at it. */
@Serializable
data class BusMarker(val toIndex: Int, val atStop: Boolean)

/** From each stop's arrivals, soonest first: a bus ahead of every stop that lists one the stop before has not got. */
fun inferBusMarkers(arrivals: List<List<String>>, now: Long): List<BusMarker> {
    // As a predecessor, a bus that has left would hide the one behind it.
    val live = arrivals.map { list -> list.filterNot { etaView(it, now).hasDeparted } }
    return live.mapIndexedNotNull { i, list ->
        val first = list.firstOrNull()
        if (first == null || (i > 0 && busesBetween(live[i - 1], list) == 0)) null
        else BusMarker(i, etaView(first, now).isDue)
    }
}

/**
 * How many of the buses due at a stop are already past the one before it: the smallest shift of one list against
 * the other at which no bus gets [here] sooner than it gets to [before].
 */
private fun busesBetween(before: List<String>, here: List<String>): Int =
    if (before.isEmpty()) here.size
    else (0..here.size).first { shift -> here.drop(shift).zip(before).all { (after, earlier) -> after >= earlier } }
