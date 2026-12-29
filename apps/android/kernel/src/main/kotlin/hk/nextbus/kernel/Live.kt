// Folding a round of live readings into what a screen already holds. Only the half of live.ts a
// poller needs: the phone asks the operators itself, so there are no frames, shards or reconnects.
package hk.nextbus.kernel

private val BY_REF = compareBy<Eta>({ it.stopId }, { it.routeId })

private fun indexByRef(etas: List<Eta>): Map<String, Eta> =
    etas.associateBy { formatFavoriteRouteKey(it.stopId, it.routeId) }

/** Equal in everything a rider could see; when we fetched it does not count. */
fun sameReading(a: Eta, b: Eta): Boolean = a == b.copy(observedAt = a.observedAt)

/** The new round, plus the previous readings of every pole that did not answer it. */
fun retainFailedPoles(
    prev: List<Eta>,
    next: List<Eta>,
    failedStopIds: Collection<String>,
): List<Eta> {
    val failed = failedStopIds.toSet()
    val merged = indexByRef(next).toMutableMap()
    for (eta in prev) {
        if (eta.stopId in failed) merged.getOrPut(formatFavoriteRouteKey(eta.stopId, eta.routeId)) { eta }
    }
    return merged.values.sortedWith(BY_REF)
}

/** Null or empty [routeIds] means every route. */
fun narrowEtasToRoutes(etas: List<Eta>, routeIds: List<String>?): List<Eta> {
    if (routeIds.isNullOrEmpty()) return etas
    val wanted = routeIds.toSet()
    return etas.filter { it.routeId in wanted }
}

/** An error's wording does not count. */
fun sameFailures(a: List<EtaFailure>, b: List<EtaFailure>): Boolean {
    fun identity(failure: EtaFailure) =
        Triple(failure.stopId, failure.error.code, failure.error.retryable)
    return a.map(::identity) == b.map(::identity)
}

/** One failure per pole, the first list's winning. */
fun unionFailures(lists: List<List<EtaFailure>>): List<EtaFailure> =
    lists.flatten().distinctBy { it.stopId }.sortedBy { it.stopId }

private fun List<EtaFailure>?.sortedOrNull(): List<EtaFailure>? =
    this?.takeIf { it.isNotEmpty() }?.sortedBy { it.stopId }

/** [failed] replaces what the detail carried: leaving it out clears it. */
fun applyLiveEtasToStopDetail(
    detail: StopDetail,
    etas: List<Eta>,
    failed: List<EtaFailure>? = null,
): StopDetail {
    val exact = indexByRef(etas)
    val byBoardingLine = dedupeEtas(etas).associateBy { etaBoardingKey(it) }
    return detail.copy(
        failed = failed.sortedOrNull(),
        routes = detail.routes.map { row ->
            val route = row.route
            row.copy(
                eta = exact[formatFavoriteRouteKey(row.stopId, route.id)]
                    ?: byBoardingLine[
                        etaBoardingKey(route.operator, route.routeNo, route.bound, route.id, row.stopId),
                    ],
            )
        },
    )
}

/** [failed] replaces what the detail carried: leaving it out clears it. */
fun applyLiveEtasToRouteDetail(
    detail: RouteDetail,
    etas: List<Eta>,
    failed: List<EtaFailure>? = null,
): RouteDetail {
    val byPole = etas.filter { it.routeId == detail.route.id }
        .distinctBy { it.stopId }
        .associateBy { it.stopId }
    return detail.copy(
        failed = failed.sortedOrNull(),
        liveArrivals = if (byPole.isEmpty()) detail.liveArrivals else null,
        stops = detail.stops.map { it.copy(eta = byPole[it.stop.id]) },
    )
}

/** [failed] replaces what each stop carried: leaving it out clears it. */
fun applyLiveEtasToNearby(
    stops: List<NearbyStop>,
    etas: List<Eta>,
    failed: List<EtaFailure>? = null,
): List<NearbyStop> {
    val byPole = indexByRef(etas).values.groupBy { it.stopId }
    val failedByPole = failed.orEmpty().associateBy { it.stopId }
    val soonestFirst = compareBy<Eta> { eta ->
        eta.arrivals.firstOrNull()?.let(::epochMs) ?: Long.MAX_VALUE
    }.then(BY_REF)
    return stops.map { stop ->
        val poles = stop.stop.poleIds
        stop.copy(
            etas = poles.flatMap { byPole[it].orEmpty() }.sortedWith(soonestFirst),
            failed = poles.mapNotNull { failedByPole[it] }.sortedOrNull(),
        )
    }
}
