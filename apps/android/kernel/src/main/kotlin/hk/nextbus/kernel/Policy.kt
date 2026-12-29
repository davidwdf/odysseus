package hk.nextbus.kernel

val CLIENT_POLICY_DEFAULTS = ResolvedClientPolicy(
    dueUnderSec = 60.0,
    warnUnderSec = 180.0,
    staleAfterMs = 120_000,
    refreshAfterMs = 30_000,
    maxArrivals = 3,
    maxRows = 6,
)

private fun usable(value: Double?, fallback: Number): Double =
    if (value != null && value.isFinite() && value > 0) value else fallback.toDouble()

/** Overlays what the server sent on the defaults. Zero and below are mistakes, not settings. */
fun resolveClientPolicy(served: ClientPolicy?): ResolvedClientPolicy {
    val defaults = CLIENT_POLICY_DEFAULTS
    return ResolvedClientPolicy(
        dueUnderSec = usable(served?.dueUnderSec, defaults.dueUnderSec),
        warnUnderSec = usable(served?.warnUnderSec, defaults.warnUnderSec),
        staleAfterMs = usable(served?.staleAfterMs, defaults.staleAfterMs).toLong(),
        refreshAfterMs = usable(served?.refreshAfterMs, defaults.refreshAfterMs).toLong(),
        maxArrivals = usable(served?.maxArrivals, defaults.maxArrivals).toInt(),
        maxRows = usable(served?.maxRows, defaults.maxRows).toInt(),
    )
}
