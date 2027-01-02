// The one map, behind every screen that has a map.
package hk.nextbus.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme.colorScheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import hk.nextbus.app.Fix
import hk.nextbus.app.R
import hk.nextbus.app.compass
import hk.nextbus.kernel.HeadingSources
import hk.nextbus.kernel.focusZoom
import hk.nextbus.kernel.locationMark
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/** The map behind the screens. The one on top says where it looks and what a tap on it does. */
@Stable
class MapStage(val camera: MapCamera) {
    var fix by mutableStateOf<Fix?>(null)
        internal set
    internal var compassDeg by mutableStateOf<Double?>(null)
    internal var onTap by mutableStateOf<((Offset) -> Unit)?>(null)

    /** A list is all the way up, so there is no map to draw. */
    internal var covered by mutableStateOf<() -> Boolean>({ false })
}

val LocalStage = staticCompositionLocalOf<MapStage> { error("no map") }

/** Whether this screen is the one on top, and not one on its way out. */
val LocalOnTop = compositionLocalOf { true }

@Composable
fun rememberStage(): MapStage {
    val density = LocalDensity.current.density
    val camera = rememberSaveable(saver = MapCamera.Keep(density)) { MapCamera(density) }
    return remember(camera) { MapStage(camera) }
}

@Composable
fun Backdrop(stage: MapStage, rider: Flow<Fix>) {
    // Asked again after a permission dialog, which pauses the app without stopping it.
    var looks by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        looks++
        onPauseOrDispose {}
    }
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(looks, rider) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { rider.collect { stage.fix = it } }
    }
    val context = LocalContext.current
    LaunchedEffect(stage) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            // Only while there is a rider on a map that can be seen.
            snapshotFlow { stage.fix != null && !stage.covered() }
                .collectLatest { seen -> if (seen) compass(context, stage.fix!!.at).collect { stage.compassDeg = it } }
        }
    }
    val label = stringResource(R.string.mapLabel)
    TileMap(
        stage.camera,
        Modifier.onMap().fillMaxSize().semantics { contentDescription = label },
        onTap = { stage.onTap?.invoke(it) },
        hidden = { stage.covered() },
    )
}

/**
 * Aims the map for this screen, whenever [key] changes and on the way in. Coming back to a screen brings back
 * the view the rider left there. [view] is null while there is nothing to look at.
 */
@Composable
fun AimMap(key: Any?, covered: () -> Boolean = { false }, onTap: (Offset) -> Unit, view: (MapCamera) -> MapCamera.View?) {
    val stage = LocalStage.current
    val camera = stage.camera
    val top = LocalOnTop.current
    // A phone that has been unfolded has another map to fill.
    val key = "$key ${LocalRoom.current.panel != null}"
    val tap by rememberUpdatedState(onTap)
    val hidden by rememberUpdatedState(covered)
    var left by rememberSaveable { mutableStateOf<DoubleArray?>(null) }
    var aimed by rememberSaveable { mutableStateOf("") }
    if (top) {
        SideEffect {
            stage.onTap = { tap(it) }
            stage.covered = { hidden() }
        }
    }
    DisposableEffect(top) {
        onDispose { if (top) left = camera.view.toArray() }
    }
    LaunchedEffect(top, key, camera.size) {
        if (!top || camera.size == Size.Zero) return@LaunchedEffect
        val back = left?.takeIf { aimed == key }
        left = null
        if (back == null && aimed == key) return@LaunchedEffect
        val to = back?.let(MapCamera::View) ?: view(camera) ?: return@LaunchedEffect
        aimed = key
        if (hidden()) camera.cut(to) else camera.glide(to)
    }
}

/**
 * The rider, over whatever else is on the map, and at the sheet's edge the way back to them and what the map
 * says about itself.
 */
@Composable
fun BoxScope.MapFoot(sheet: SheetState, above: () -> Float) {
    val stage = LocalStage.current
    Spacer(
        Modifier.onMap().fillMaxSize().clipToBounds().drawBehind {
            val fix = stage.fix
            if (fix == null || sheet.opened == 0f) return@drawBehind
            clipRect(bottom = sheet.y) { rider(stage.camera, fix, locationMark(HeadingSources(stage.compassDeg, fix.courseDeg))) }
        },
    )
    val scope = rememberCoroutineScope()
    OverSheet(sheet) {
        Column(Modifier.padding(end = 12.dp, bottom = 8.dp), Arrangement.spacedBy(8.dp), Alignment.End) {
            stage.fix?.let { fix ->
                val label = stringResource(R.string.mapShowMyLocation)
                Surface(
                    {
                        scope.launch {
                            val camera = stage.camera
                            camera.glide(camera.looking(fix.at, focusZoom(camera.zoom, MAP_ZOOMS), above(), camera.size.height - sheet.y))
                        }
                    },
                    Modifier.size(48.dp).semantics { contentDescription = label },
                    shape = RoundedCornerShape(16.dp),
                    color = colorScheme.surface,
                    shadowElevation = 3.dp,
                ) {
                    Box(Modifier.fillMaxSize(), Alignment.Center) {
                        Glyph(R.drawable.ic_locate, colorScheme.onSurface, 22.dp)
                    }
                }
            }
            MapCredit()
        }
    }
}

/**
 * Lays [header] over [content], which is told how much of the map the header covers: none of it where the list has
 * a panel of its own, and the header with it.
 */
@Composable
fun UnderHeader(header: @Composable () -> Unit, content: @Composable (head: Dp) -> Unit) {
    val panel = LocalRoom.current.panel
    val clock = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    SubcomposeLayout(Modifier.fillMaxSize()) { constraints ->
        val width = panel?.roundToPx() ?: constraints.maxWidth
        val top = subcompose(0, header).map { it.measure(constraints.copy(minWidth = 0, maxWidth = width, minHeight = 0)) }
        val height = (top.maxOfOrNull { it.height } ?: 0).toDp()
        val body = subcompose(1) {
            if (panel == null) content(height)
            else CompositionLocalProvider(LocalPanelHead provides height) { content(clock) }
        }.map { it.measure(constraints) }
        layout(constraints.maxWidth, constraints.maxHeight) {
            body.forEach { it.place(0, 0) }
            top.forEach { it.place(constraints.maxWidth - width, 0) }
        }
    }
}

/** Enough of a shade over the map for the clock to be read. */
@Composable
fun ClockShade() {
    val paper = colorScheme.background
    val clock = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    Box(
        Modifier.fillMaxWidth().height(clock * 1.5f)
            .background(Brush.verticalGradient(listOf(paper.copy(alpha = 0.85f), paper.copy(alpha = 0f)))),
    )
}

@Composable
fun navigationBar(): Dp = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
