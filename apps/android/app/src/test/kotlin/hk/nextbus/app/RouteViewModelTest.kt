package hk.nextbus.app

import androidx.lifecycle.SavedStateHandle
import hk.nextbus.data.LiveRoute
import hk.nextbus.kernel.BusMarker
import hk.nextbus.kernel.PathPoint
import hk.nextbus.kernel.RouteDetail
import hk.nextbus.kernel.RoutePathPresentation
import hk.nextbus.kernel.WatchRecord
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class RouteViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val out = route("out", listOf("a", "b", "c"), reverse = "back")
    private val back = route("back", listOf("z", "y", "x"), reverse = "out", east = 114.1702)
    private val routes = listOf(out, back).associateBy { it.route.id }
    private val online = MutableStateFlow(true)
    private var polls = 0
    private var polling = 0

    @BeforeEach
    fun main() = Dispatchers.setMain(dispatcher)

    @AfterEach
    fun reset() = Dispatchers.resetMain()

    private fun answer(route: RouteDetail): Flow<LiveRoute> = flow {
        polls++
        polling++
        emit(route.round(20, 2, 5))
        kotlinx.coroutines.awaitCancellation()
    }.onCompletion { polling-- }

    private val watched = MutableStateFlow<WatchRecord?>(null)

    private var line: suspend (RouteDetail) -> List<PathPoint>? = { null }

    private fun model(saved: SavedStateHandle = SavedStateHandle()) = RouteViewModel(
        routeId = "out",
        from = "b",
        route = { routes[it] },
        poleAt = { pole -> out.stops.find { it.stop.id == pole }?.stop?.location },
        watch = { answer(routes.getValue(it)) },
        line = { line(it) },
        favourites = MutableStateFlow(emptyList()),
        toggle = { _, _ -> },
        watched = watched,
        setWatch = { watched.value = it },
        online = online,
        saved = saved,
        clock = { NOW },
    )

    @Test
    fun `a line that could not be fetched is asked for again, and belongs to one direction`() = runTest(dispatcher) {
        val road = listOf(PathPoint(114.17, 22.30), PathPoint(114.17, 22.31))
        val model = model()
        backgroundScope.launch { model.state.collect() }
        runCurrent()
        assertNull(model.state.value.path)
        line = { throw IOException() }
        model.trace()
        runCurrent()
        assertEquals(RoutePathPresentation.None, model.state.value.path)
        line = { road }
        model.trace()
        runCurrent()
        assertEquals(RoutePathPresentation.Surveyed(road), model.state.value.path)
        model.reverse()
        runCurrent()
        assertNull(model.state.value.path)
    }

    @Test
    fun `a watch is on one stop of one direction, and a second tap ends it`() = runTest(dispatcher) {
        val model = model()
        backgroundScope.launch { model.state.collect() }
        runCurrent()
        model.toggleWatch("b")
        runCurrent()
        assertEquals("b" to "out", watched.value?.run { poleId to routeId })
        assertTrue(model.state.value.isWatching("b"))
        assertEquals(false, model.state.value.isWatching("a"))
        model.toggleWatch("b")
        runCurrent()
        assertNull(watched.value)
    }

    @Test
    fun `turning round lands across the road and turning back lands where they were`() = runTest(dispatcher) {
        val model = model()
        backgroundScope.launch { model.state.collect() }
        runCurrent()
        assertEquals("b", model.state.value.here)
        assertEquals(listOf(BusMarker(1, false)), model.state.value.buses?.markers)

        model.reverse()
        runCurrent()
        assertEquals("back", model.state.value.live?.routeId)
        assertEquals("y", model.state.value.here)

        model.reverse()
        runCurrent()
        assertEquals("b", model.state.value.here)
    }

    @Test
    fun `the direction survives process death`() = runTest(dispatcher) {
        val saved = SavedStateHandle()
        val first = model(saved)
        val watching = backgroundScope.launch { first.state.collect() }
        runCurrent()
        first.reverse()
        watching.cancel()

        val second = model(SavedStateHandle(saved.keys().associateWith { saved.get<Any>(it) }))
        backgroundScope.launch { second.state.collect() }
        runCurrent()
        assertEquals("back", second.state.value.found?.route?.id)
    }

    @Test
    fun `asks only while someone is looking`() = runTest(dispatcher) {
        val model = model()
        val watching = backgroundScope.launch { model.state.collect() }
        runCurrent()
        assertEquals(1, polling)
        watching.cancel()
        advanceTimeBy(3_000)
        assertEquals(0, polling)
        backgroundScope.launch { model.state.collect() }
        runCurrent()
        assertEquals(1, polling)
        assertEquals(2, polls)
    }

    @Test
    fun `asks again at once when the network returns, not when it goes`() = runTest(dispatcher) {
        val model = model()
        backgroundScope.launch { model.state.collect() }
        runCurrent()
        online.value = false
        runCurrent()
        assertEquals(1, polls)
        online.value = true
        runCurrent()
        assertEquals(2, polls)
        assertEquals(1, polling)
    }

    @Test
    fun `a route the dataset dropped says so`() = runTest(dispatcher) {
        val model = RouteViewModel(
            "missing", null, { null }, { null }, { answer(out) }, { null }, MutableStateFlow(emptyList()),
            { _, _ -> }, watched, {}, online, SavedStateHandle(),
        )
        backgroundScope.launch { model.state.collect() }
        runCurrent()
        assertTrue(model.state.value.gone)
        assertNull(model.state.value.detail)
    }
}
