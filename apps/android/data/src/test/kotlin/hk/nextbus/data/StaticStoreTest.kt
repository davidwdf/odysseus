package hk.nextbus.data

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import hk.nextbus.kernel.LatLng
import hk.nextbus.kernel.Locale
import hk.nextbus.kernel.OperatorId
import hk.nextbus.kernel.haversineMeters
import hk.nextbus.kernel.searchStops
import java.io.File
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class StaticStoreTest {
    @TempDir lateinit var dir: File

    @Test
    fun `any pole of a place resolves to it, folded ones included`() = runBlocking<Unit> {
        val store = TestDataset.store(dir)
        val details = TestDataset.run { listOf(CTB, GMB, KMB, KMB_ALIAS) }.map { store.stop(it)!! }
        assertEquals(1, details.toSet().size)
        val place = details.first()
        assertEquals(TestDataset.CTB, place.stop.id)
        assertEquals(TestDataset.run { listOf(CTB, GMB, KMB, KMB_ALIAS) }, place.stop.poleIds)
        assertEquals(3, place.members.size)
        assertEquals(listOf(TestDataset.KMB_ALIAS), place.members.last().aliasIds)
        assertEquals(3, place.stop.sources.size)
        assertNull(store.stop("KMB:NOPE"))
    }

    @Test
    fun `a route calling twice is one row, at its first call's fare`() = runBlocking<Unit> {
        val rows = TestDataset.store(dir).stop(TestDataset.GMB)!!.routes
        assertEquals(1, rows.count { it.route.id == "r4" })
        // The route stays on the pole upstream lists it at, not the one it is folded onto.
        assertEquals(TestDataset.KMB_ALIAS, rows.single { it.route.id == "r2" }.stopId)
        assertEquals("6.7", rows.first().route.service?.fareFull)
        assertTrue(rows.all { it.eta == null })
    }

    @Test
    fun `stops are distinct and in the order asked`() = runBlocking<Unit> {
        val ids = listOf("KMB:FAR", TestDataset.KMB, "KMB:NOPE", TestDataset.CTB)
        assertEquals(listOf("KMB:FAR", TestDataset.CTB), TestDataset.store(dir).stops(ids).map { it.stop.id })
    }

    @Test
    fun `a route keeps both calls at one pole`() = runBlocking<Unit> {
        val store = TestDataset.store(dir)
        val route = store.route("r4")!!
        assertEquals(listOf(1, 9, 17), route.stops.map { it.seq })
        assertEquals("2001276", route.route.operatorRouteId)
        assertEquals("r6", store.route("r5")!!.reverse?.id)
        assertNull(store.route("nope"))
    }

    @Test
    fun `refuses a missing file and a schema it does not know`() {
        val missing = File(dir, "none.db")
        assertThrows(IllegalStateException::class.java) {
            runBlocking { StaticStore(BundledSQLiteDriver(), missing.path).info() }
        }
        assertFalse(missing.exists())
        val empty = File(dir, "old.db").apply { createNewFile() }
        assertThrows(IllegalStateException::class.java) {
            runBlocking { StaticStore(BundledSQLiteDriver(), empty.path).info() }
        }
    }

    @Test
    fun `installing replaces the old dataset whole`() = runBlocking<Unit> {
        val first = installDataset(dir, "nextbus", "1") { "one".byteInputStream() }
        assertEquals(first, installDataset(dir, "nextbus", "1") { error("already installed") })
        val second = installDataset(dir, "nextbus", "2") { "two".byteInputStream() }
        assertEquals(listOf(second.name), dir.list()!!.toList())
        assertEquals("two", second.readText())
    }

    // The shipped dataset

    private val mongKok = LatLng(22.3193, 114.1694)

    @Test
    fun `nearby agrees with measuring every pole`() = runBlocking<Unit> {
        val store = TestDataset.shipped()
        val all = store.stops(store.searchIndex().stops.map { it.id })
        for (at in listOf(mongKok, LatLng(22.2819, 114.1580), LatLng(22.4445, 114.0222))) {
            val expected = all.map { place ->
                place.stop.id to place.members.minOf { haversineMeters(at, it.location) }
            }.filter { it.second <= 500 }
                .map { it.first to Math.round(it.second).toDouble() }
                .sortedWith(compareBy({ it.second }, { it.first }))
            assertTrue(expected.size > 10)
            assertEquals(expected.take(10), store.nearby(at, limit = 10).map { it.stop.id to it.distanceM })
            assertEquals(expected, store.nearby(at, limit = 1000).map { it.stop.id to it.distanceM })
            assertTrue(store.nearby(at, limit = 1000).all { it.lines!!.isNotEmpty() })
        }
    }

    @Test
    fun `every place and route loads`() = runBlocking<Unit> {
        val store = TestDataset.shipped()
        val index = store.searchIndex()
        assertEquals(store.info().buildHash, index.version)
        assertTrue(index.stops.size > 9_000 && index.routes.size > 2_500)
        val places = store.stops(index.stops.map { it.id })
        assertEquals(index.stops.map { it.id }, places.map { it.stop.id })
        val operators = index.stops.associate { it.id to it.operators }
        for (place in places) {
            assertEquals(place.stop.poleIds.min(), place.stop.id)
            assertEquals(place.stop.poleIds.toSet(), place.members.flatMap { it.aliasIds.orEmpty() + it.id }.toSet())
            assertEquals(place.members.map { it.operator }.toSet(), operators.getValue(place.stop.id).toSet())
            assertTrue(place.routes.isNotEmpty() && place.routes.all { it.stopId in place.stop.poleIds })
        }
        for (route in index.routes) {
            val detail = store.route(route.id)!!
            assertTrue(detail.stops.isNotEmpty() && detail.stops.zipWithNext().all { (a, b) -> a.seq < b.seq })
            assertEquals(route.operator == OperatorId.GMB, detail.route.operatorRouteId != null)
        }
        assertEquals(index.stops.size, store.poles(index.stops.map { it.id }).size)
    }

    @Test
    fun `a minibus stand filed under a bus stop is still found by its road`() = runBlocking<Unit> {
        val found = searchStops(TestDataset.shipped().searchIndex().stops, "Tai Chung Kiu Road, outside Belair", Locale.EN)
        assertTrue(found.isNotEmpty() && found.all { "belair" in it.name.en.lowercase() })
        assertTrue(found.any { OperatorId.GMB in it.operators && it.operators.size > 1 })
    }

    @Test
    fun `concurrent callers each get their own answer`() = runBlocking<Unit> {
        val store = TestDataset.shipped()
        val ids = store.nearby(mongKok, 2000.0, 100).map { it.stop.id }
        val answers = (1..20).flatMap { ids }.map { id -> async { id to store.stop(id)!!.stop.id } }.awaitAll()
        assertTrue(answers.all { it.first == it.second })
    }

    @Test
    fun `queries are quick`() = runBlocking<Unit> {
        val store = TestDataset.shipped()
        store.nearby(mongKok)
        suspend fun time(what: String, block: suspend () -> Unit) {
            val ms = (1..20).map { kotlin.time.measureTime { block() }.inWholeMicroseconds / 1000.0 }.sorted()
            println("$what: median ${ms[10]} ms, worst ${ms.last()} ms")
        }
        val near = store.nearby(mongKok, limit = 20)
        time("nearby, 20 places") { store.nearby(mongKok, limit = 20) }
        time("stop") { store.stop(near.first().stop.id) }
        time("boards for 20 places") { store.boards(near.flatMap { it.stop.poleIds }) }
        time("search index") { store.searchIndex() }
    }
}
