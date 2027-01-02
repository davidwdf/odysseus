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
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import hk.nextbus.app.ui.Backdrop
import hk.nextbus.app.ui.HelpScreen
import hk.nextbus.app.ui.HomeScreen
import hk.nextbus.app.ui.LocalChipTravel
import hk.nextbus.app.ui.LocalOnTop
import hk.nextbus.app.ui.LocalRoom
import hk.nextbus.app.ui.LocalStage
import hk.nextbus.app.ui.LocalTiles
import hk.nextbus.app.ui.NextBusTheme
import hk.nextbus.app.ui.RouteScreen
import hk.nextbus.app.ui.RouteTap
import hk.nextbus.app.ui.SearchScreen
import hk.nextbus.app.ui.SettingsScreen
import hk.nextbus.app.ui.StopScreen
import hk.nextbus.app.ui.isDark
import hk.nextbus.app.ui.rememberRoom
import hk.nextbus.app.ui.rememberStage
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

@Serializable
private data object Help : NavKey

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
    val stage = rememberStage()
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        SharedTransitionLayout(Modifier.windowInsetsPadding(sides)) {
            CompositionLocalProvider(
                LocalChipTravel provides this, LocalTiles provides container.tiles, LocalStage provides stage,
                LocalRoom provides rememberRoom(),
            ) {
                Backdrop(stage, container.location.current)
                NavDisplay(
                    backStack = stack,
                    onBack = back,
                    entryDecorators = listOf(
                        rememberSaveableStateHolderNavEntryDecorator(),
                        rememberViewModelStoreNavEntryDecorator(),
                    ),
                    transitionSpec = { push() },
                    popTransitionSpec = { pop() },
                    predictivePopTransitionSpec = { follow() },
                    entryProvider = entryProvider {
                        entry<Home> {
                            OnTop(stack.last() == Home) {
                                HomeScreen(
                                    model = viewModel { container.homeModel() },
                                    hashtags = container.favourites.tags,
                                    onTag = container::toggleTag,
                                    online = container.online,
                                    everywhere = { container.searchIndex.await().stops },
                                    onSearch = { stack.add(Search) },
                                    onSettings = { stack.add(Preferences) },
                                    onStop = { stack.add(Stop(it)) },
                                    onRoute = { stack.add(Route(it)) },
                                )
                            }
                        }
                        entry<Search> {
                            Opaque {
                                SearchScreen(
                                    model = viewModel { container.searchModel() },
                                    onBack = back,
                                    onStop = { stack.add(Stop(it)) },
                                    onRoute = { stack.add(Route(it)) },
                                )
                            }
                        }
                        entry<Preferences> {
                            Page { SettingsScreen(container.look, container.location, container::clearRider, { stack.add(Help) }, back) }
                        }
                        entry<Help> { Page { HelpScreen(back) } }
                        entry<Stop> { key ->
                            OnTop(stack.last() == key) {
                                StopScreen(
                                    model = viewModel { container.stopModel(key.poleId) },
                                    from = key.from,
                                    online = container.online,
                                    onBack = back,
                                    onRoute = { stack.add(Route(it)) },
                                )
                            }
                        }
                        entry<Route> { key ->
                            OnTop(stack.last() == key) {
                                RouteScreen(
                                    model = viewModel {
                                        container.routeModel(key.tap.routeId, key.tap.poleId, createSavedStateHandle())
                                    },
                                    tap = key.tap,
                                    hashtags = container.favourites.tags,
                                    onTag = container::toggleTag,
                                    online = container.online,
                                    onBack = back,
                                    onStop = { stack.add(Stop(it, from = it)) },
                                )
                            }
                        }
                    },
                )
            }
        }
    }
}

/** A screen with the map behind it: only the one on top moves the map. */
@Composable
private fun OnTop(top: Boolean, content: @Composable () -> Unit) = CompositionLocalProvider(LocalOnTop provides top, content)

/** A screen with no map. */
@Composable
private fun Opaque(content: @Composable () -> Unit) =
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { content() }

/** A screen of text, no wider than it can be read across. */
@Composable
private fun Page(content: @Composable () -> Unit) =
    Opaque { Box(Modifier.fillMaxSize(), Alignment.TopCenter) { Box(Modifier.widthIn(max = 600.dp)) { content() } } }

/** The back gesture draws the screen off to the right, under the finger, baring the one below. */
private fun follow(): ContentTransform =
    slideInHorizontally(tween(Motion.slow)) { -it / 10 }
        .togetherWith(slideOutHorizontally(tween(Motion.slow)) { it })

/** The map stays, and the new screen's sheet covers the old one's before that goes, so the map never shows between. */
private fun push(): ContentTransform =
    (fadeIn(tween(Motion.fast)) + slideInVertically(tween(Motion.slow)) { it / 24 })
        .togetherWith(fadeOut(tween(Motion.fast, Motion.fast)))

/** The screen below is there at once, and the one leaving goes off it. */
private fun pop(): ContentTransform =
    fadeIn(tween(1)).togetherWith(fadeOut(tween(Motion.base)) + slideOutVertically(tween(Motion.base)) { it / 24 })

private fun Container.watchPoles(): WatchPoles = { poles -> flow { emitAll(data.await().etas.watch(poles)) } }

private fun Container.homeModel() = HomeViewModel(
    location = location,
    nearby = { data.await().store.nearby(it) },
    saved = favourites.keys,
    stops = { data.await().store.stops(it) },
    watch = watchPoles(),
    online = online,
)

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
