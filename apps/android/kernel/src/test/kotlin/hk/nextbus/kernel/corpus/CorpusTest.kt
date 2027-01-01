package hk.nextbus.kernel.corpus

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestFactory

private val SPECS = listOf(
    geoSpec,
    geoSnapSpec,
    mercatorSpec,
    locationMarkSpec,
    policySpec,
    settingsSpec,
    stopNameSpec,
    routeMarkersSpec,
    routePositionSpec,
    routePathSpec,
    idsSpec,
    etaSpec,
    liveSpec,
    stopCardSpec,
    serviceHoursSpec,
    stopDetailSpec,
    favouritesSpec,
    searchSpec,
    routeDetailSpec,
    watchSpec,
    homeSpec,
    departuresSpec,
    mapIntentSpec,
)

/** Rules with no Kotlin port yet. A new corpus group fails the build until it is ported or named here. */
private val PENDING = emptyList<String>()

/** Rules this app has no use for, and why. */
private val NOT_ON_ANDROID = listOf(
    "The phone polls the operators, so it holds no socket: no frames, shards, reconnects or targets." to
        "live#applyLiveFrame live#diffEtas live#acceptTargets live#liveTargetsKey live#liveReconnectDelayMs " +
        "live#liveShardFor live#liveSocketUrl live#routeWatchName",
    "The poll is a flat 30 s, so nothing schedules a server's rounds." to
        "live#nextLiveCadenceMs live#nextRouteRoundMs",
    "Its Home goes by distance (home#nearView), on trial before the web app takes it up." to "home#homeView",
).flatMap { (_, groups) -> groups.split(" ") }

class CorpusTest {
    @TestFactory
    fun corpus(): List<DynamicTest> = SPECS.flatMap { it.tests() }

    @Test
    fun `every corpus group is ported, pending or not for Android`() {
        val inCorpus = Corpus.files.values.flatMap { file ->
            check(file.groups.isNotEmpty()) { "${file.module}.spec.json has no groups" }
            file.groups.keys.map { "${file.module}#$it" }
        }
        val accountedFor = SPECS.flatMap { it.groupIds } + PENDING + NOT_ON_ANDROID
        assertEquals(inCorpus.sorted(), accountedFor.sorted())
    }
}
