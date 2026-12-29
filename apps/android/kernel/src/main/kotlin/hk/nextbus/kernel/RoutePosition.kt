package hk.nextbus.kernel

import kotlinx.serialization.Serializable

/** A bus on its way to stop [toIndex], or standing at it. */
@Serializable
data class BusMarker(val toIndex: Int, val atStop: Boolean)

/** A bus is ahead of a stop whenever that stop's next arrival is sooner than the one before it. */
fun inferBusMarkers(soonest: List<String?>, now: Long): List<BusMarker> {
    val live = soonest.map { arrival -> arrival?.takeUnless { etaView(it, now).hasDeparted } }
    return live.mapIndexedNotNull { i, arrival ->
        val previous = live.getOrNull(i - 1)
        if (arrival == null || (previous != null && previous <= arrival)) null
        else BusMarker(i, etaView(arrival, now).isDue)
    }
}
