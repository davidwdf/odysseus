package hk.nextbus.kernel

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** How the rider is drawn: a dart only when a real heading is known. */
@Serializable
sealed interface LocationMark {
    @Serializable
    @SerialName("dart")
    data class Dart(val bearing: Double) : LocationMark

    @Serializable
    @SerialName("dot")
    data object Dot : LocationMark
}

@Serializable
data class HeadingSources(val compassDeg: Double? = null, val courseDeg: Double? = null)

const val ACCURACY_FLOOR_M = 8.0
const val ACCURACY_USELESS_M = 2_000.0

fun locationMark(sources: HeadingSources): LocationMark {
    val heading = usable(sources.compassDeg) ?: usable(sources.courseDeg)
    return if (heading == null) LocationMark.Dot else LocationMark.Dart(heading)
}

private fun usable(deg: Double?): Double? = when {
    deg == null || !deg.isFinite() -> null
    deg >= 0 && deg < 360 -> deg
    else -> normalizeDeg(deg)
}

/** The accuracy ring's radius, or null where a ring would say nothing useful. */
fun accuracyRadiusM(accuracyM: Double?): Double? =
    accuracyM?.takeIf { it in ACCURACY_FLOOR_M..ACCURACY_USELESS_M }
