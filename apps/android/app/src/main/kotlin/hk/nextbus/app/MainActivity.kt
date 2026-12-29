package hk.nextbus.app

import android.os.Bundle
import androidx.activity.ComponentActivity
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
import androidx.compose.ui.Modifier
import androidx.lifecycle.createSavedStateHandle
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
import hk.nextbus.app.ui.NextBusTheme
import hk.nextbus.app.ui.RouteScreen
import hk.nextbus.app.ui.RouteTap
import hk.nextbus.app.ui.StopScreen
import hk.nextbus.tokens.NextBusTokens.Motion
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.serialization.Serializable

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as NextBusApp).container
        setContent { NextBusTheme { NextBus(container) } }
    }
}

@Serializable
private data object Home : NavKey

/** [from] is the pole the rider tapped, when they tapped one rather than the place. */
@Serializable
private data class Stop(val poleId: String, val from: String? = null) : NavKey

@Serializable
private data class Route(val tap: RouteTap) : NavKey

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun NextBus(container: Container) {
    val stack = rememberNavBackStack(Home)
    val back: () -> Unit = { if (stack.size > 1) stack.removeAt(stack.lastIndex) }
    val sides = WindowInsets.displayCutout.union(WindowInsets.navigationBars)
        .only(WindowInsetsSides.Horizontal)
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        SharedTransitionLayout {
            CompositionLocalProvider(LocalChipTravel provides this) {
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
                                onStop = { stack.add(Stop(it)) },
                                onRoute = { stack.add(Route(it)) },
                            )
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
        favourites = favourites.keys,
        toggle = favourites::toggle,
        online = online,
        saved = saved,
    )
