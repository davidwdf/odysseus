package hk.nextbus.app

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavEntryDecorator
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import hk.nextbus.app.ui.HomeScreen
import hk.nextbus.app.ui.LocalChipTravel
import hk.nextbus.app.ui.LocalTiles
import hk.nextbus.app.ui.NextBusTheme
import hk.nextbus.app.ui.RouteScreen
import hk.nextbus.app.ui.RouteTap
import hk.nextbus.app.ui.SearchScreen
import hk.nextbus.app.ui.SettingsScreen
import hk.nextbus.app.ui.StopScreen
import hk.nextbus.app.ui.isDark
import hk.nextbus.tokens.NextBusTokens.Motion
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val container = (application as NextBusApp).container
        // After a rotation the route is already on the stack.
        if (savedInstanceState == null) asked.value = intent.route()
        lifecycleScope.launch {
            // Android may have ended the watch's service; opening the app is when it can start again.
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                container.watch.record.first()?.let { container.watch.start(it) }
            }
        }
        setContent {
            val look = container.look.look.collectAsStateWithLifecycle().value ?: return@setContent
            val dark = look.appearance.isDark()
            LaunchedEffect(dark) {
                val bars = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark }
                enableEdgeToEdge(bars, bars)
            }
            NextBusTheme(look) { NextBus(container, asked) }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        asked.value = intent.route()
    }

    /** A route opened from outside the app, until it has been shown. */
    private val asked = mutableStateOf<RouteTap?>(null)

    private fun Intent.route() = getStringExtra(ROUTE)?.let { Json.decodeFromString<RouteTap>(it) }

    companion object {
        const val ROUTE = "route"
    }
}

@Serializable
private data object Home : NavKey

@Serializable
private data object Search : NavKey

@Serializable
private data object Preferences : NavKey

/** [from] is the pole the rider tapped, when they tapped one rather than the place. */
@Serializable
private data class Stop(val poleId: String, val from: String? = null) : NavKey

@Serializable
private data class Route(val tap: RouteTap) : NavKey

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun NextBus(container: Container, asked: MutableState<RouteTap?>) {
    val stack = rememberNavBackStack(Home)
    LaunchedEffect(asked.value) {
        val route = asked.value?.let(::Route) ?: return@LaunchedEffect
        if (stack.last() != route) stack.add(route)
        asked.value = null
    }
    val back: () -> Unit = { if (stack.size > 1) stack.removeAt(stack.lastIndex) }
    val sides = WindowInsets.displayCutout.union(WindowInsets.navigationBars)
        .only(WindowInsetsSides.Horizontal)
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        SharedTransitionLayout {
            CompositionLocalProvider(LocalChipTravel provides this, LocalTiles provides container.tiles) {
                NavDisplay(
                    backStack = stack,
                    modifier = Modifier.windowInsetsPadding(sides),
                    onBack = back,
                    entryDecorators = listOf(
                        rememberSaveableStateHolderNavEntryDecorator(),
                        rememberViewModelStoreNavEntryDecorator(),
                        opaque,
                    ),
                    transitionSpec = { slide(1) },
                    popTransitionSpec = { slide(-1) },
                    predictivePopTransitionSpec = { follow() },
                    entryProvider = entryProvider {
                        entry<Home> {
                            HomeScreen(
                                nearby = viewModel { container.nearbyModel() },
                                favourites = viewModel { container.favouritesModel() },
                                online = container.online,
                                onSearch = { stack.add(Search) },
                                onSettings = { stack.add(Preferences) },
                                onStop = { stack.add(Stop(it)) },
                                onRoute = { stack.add(Route(it)) },
                            )
                        }
                        entry<Search> {
                            SearchScreen(
                                model = viewModel { container.searchModel() },
                                onBack = back,
                                onStop = { stack.add(Stop(it)) },
                                onRoute = { stack.add(Route(it)) },
                            )
                        }
                        entry<Preferences> {
                            SettingsScreen(container.look, container.location, container::clearRider, back)
                        }
                        entry<Stop> { key ->
                            StopScreen(
                                model = viewModel { container.stopModel(key.poleId) },
                                from = key.from,
                                online = container.online,
                                onBack = back,
                                onRoute = { stack.add(Route(it)) },
                            )
                        }
                        entry<Route> { key ->
                            RouteScreen(
                                model = viewModel {
                                    container.routeModel(key.tap.routeId, key.tap.poleId, createSavedStateHandle())
                                },
                                tap = key.tap,
                                rider = container.location.current,
                                online = container.online,
                                onBack = back,
                                onStop = { stack.add(Stop(it, from = it)) },
                            )
                        }
                    },
                )
            }
        }
    }
}

/** One screen covers another while both show, so their words never mix. */
private val opaque = NavEntryDecorator<NavKey> { entry ->
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { entry.Content() }
}

/** The back gesture draws the screen off to the right, under the finger, baring the one below. */
private fun follow(): ContentTransform =
    slideInHorizontally(tween(Motion.slow)) { -it / 10 }
        .togetherWith(slideOutHorizontally(tween(Motion.slow)) { it })

/** A short slide and a fade. [direction] is 1 going in, -1 coming back. */
private fun slide(direction: Int): ContentTransform {
    fun offset(width: Int) = direction * width / 10
    return (slideInHorizontally(tween(Motion.slow)) { offset(it) } + fadeIn(tween(Motion.base)))
        .togetherWith(slideOutHorizontally(tween(Motion.slow)) { -offset(it) } + fadeOut(tween(Motion.base)))
}

private fun Container.watchPoles(): WatchPoles = { poles -> flow { emitAll(data.await().etas.watch(poles)) } }

private fun Container.nearbyModel() =
    NearbyViewModel(location, { data.await().store.nearby(it) }, watchPoles(), online)

private fun Container.favouritesModel() =
    FavouritesViewModel(favourites.keys, { data.await().store.stops(it) }, watchPoles(), online)

private fun Container.searchModel() = SearchViewModel(searchIndex::await, recentRoutes, recentStops)

private fun Container.stopModel(poleId: String) = StopViewModel(
    poleId = poleId,
    // Walks from a blurred position would be invented, as on Nearby.
    here = { if (location.access() == LocationAccess.PRECISE) location.lastKnown()?.at else null },
    stop = { data.await().store.stop(it) },
    watch = watchPoles(),
    saved = favourites.keys,
    online = online,
)

private fun Container.routeModel(routeId: String, from: String?, saved: androidx.lifecycle.SavedStateHandle) =
    RouteViewModel(
        routeId = routeId,
        from = from,
        route = { data.await().store.route(it) },
        poleAt = { data.await().store.poles(listOf(it))[it]?.location },
        watch = { route -> flow { emitAll(data.await().etas.watchRoute(route)) } },
        line = { lines.routeLine(it, data.await().store.surveyId(it.route.id)) },
        favourites = favourites.keys,
        toggle = favourites::toggle,
        watched = watch.record,
        setWatch = { if (it == null) watch.stop() else watch.start(it) },
        online = online,
        saved = saved,
    )
