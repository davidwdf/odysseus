package hk.nextbus.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme.colorScheme
import androidx.compose.material3.MaterialTheme.typography
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.toSize
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import hk.nextbus.app.Board
import hk.nextbus.app.Fix
import hk.nextbus.app.R
import hk.nextbus.app.RouteState
import hk.nextbus.app.RouteViewModel
import hk.nextbus.app.Silence
import hk.nextbus.app.coversRows
import hk.nextbus.kernel.BusMarker
import hk.nextbus.kernel.FeedNotice
import hk.nextbus.kernel.LiveArrivals
import hk.nextbus.kernel.MarkerStop
import hk.nextbus.kernel.OperatorId
import hk.nextbus.kernel.RouteDetail
import hk.nextbus.kernel.RouteDetailOptions
import hk.nextbus.kernel.RouteDetailView
import hk.nextbus.kernel.RouteFact
import hk.nextbus.kernel.RouteFactKey
import hk.nextbus.kernel.RouteJourneyHeader
import hk.nextbus.kernel.RoutePathPresentation
import hk.nextbus.kernel.RouteStopArrival
import hk.nextbus.kernel.RouteStopRowView
import hk.nextbus.kernel.focusZoom
import hk.nextbus.kernel.routeDetailView
import hk.nextbus.kernel.routeMarkers
import hk.nextbus.tokens.NextBusTokens.Motion
import hk.nextbus.tokens.NextBusTokens.Radius
import kotlin.math.abs
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** The facts sit above the stops in the list. */
private const val FIRST_STOP = 1

@Composable
fun RouteScreen(
    model: RouteViewModel,
    tap: RouteTap,
    rider: Flow<Fix>,
    online: StateFlow<Boolean>,
    onBack: () -> Unit,
    onStop: (poleId: String) -> Unit,
) {
    val state by model.state.collectAsStateWithLifecycle()
    val connected by online.collectAsStateWithLifecycle()
    val locale = appLocale()
    val resources = LocalResources.current
    val board = state.board
    val view = remember(state.detail, board.now, state.here, state.saved, locale, resources) {
        state.detail?.let {
            routeDetailView(
                it,
                RouteDetailOptions(
                    locale, board.now, resources.routeLabels(),
                    arrivedFromStop = state.here, savedRouteKeys = state.saved,
                ),
            )
        }
    }
    val found = state.found
    var tappedStop by rememberSaveable { mutableStateOf<Int?>(null) }
    var mapped by rememberSaveable { mutableStateOf(false) }
    var tappedFact by rememberSaveable { mutableStateOf<RouteFactKey?>(null) }

    // How far the route has gone from the list to the map.
    val moved = remember { Animatable(if (mapped) 1f else 0f) }
    LaunchedEffect(mapped) {
        val to = if (mapped) 1f else 0f
        moved.animateTo(to, tween((abs(to - moved.value) * UNROLL_MS).toInt(), easing = LinearEasing))
    }

    if (view == null || found == null) {
        Column(Modifier.statusBarsPadding()) {
            Row(HeaderRow, verticalAlignment = Alignment.CenterVertically) {
                BackButton(onBack)
                HeaderChip(tap, tap.operator, tap.routeNo, Modifier.padding(start = 10.dp))
            }
            if (state.gone) QuietLine(stringResource(R.string.noLongerListed))
        }
        return
    }
    BackHandler(mapped) { mapped = false }
    // Asked for before the rider opens the map, so the list has a road to bend into.
    LaunchedEffect(found.route.id) { model.trace() }
    val notice = board.notice(view.lastUpdatedIso, connected)
    Scaffold(
        topBar = {
            Header(view.header, tap, notice, mapped, { moved.value }, { mapped = !mapped }, onBack, model::reverse)
        },
        containerColor = Color.Transparent,
        contentWindowInsets = WindowInsets(0),
    ) { inner ->
        Stops(
            state, found, view, board, notice, rider, mapped, { moved.value }, inner.calculateTopPadding(),
        ) { fact, seq ->
            if (fact != null) tappedFact = fact
            if (seq != null) tappedStop = seq
        }

        view.stops.find { it.seq == tappedStop }?.let { row ->
            StopSheet(
                row = row,
                header = view.header,
                silence = board.silence(listOf(row.stopId)),
                watching = state.isWatching(row.stopId),
                onWatch = { model.toggleWatch(row.stopId) },
                onFavourite = { model.toggleFavourite(row.stopId) },
                onStop = { onStop(row.stopId) },
                onClose = { tappedStop = null },
            )
        }
        tappedFact?.let { FactSheet(it, view, found.route.service) { tappedFact = null } }
    }
}

/** The list of stops and the map, and the one line that is drawn over both. */
@Composable
private fun Stops(
    state: RouteState,
    found: RouteDetail,
    view: RouteDetailView,
    board: Board,
    notice: FeedNotice,
    rider: Flow<Fix>,
    mapped: Boolean,
    moved: () -> Float,
    /** What the header covers. */
    head: Dp,
    onTap: (fact: RouteFactKey?, seq: Int?) -> Unit,
) {
    val route = found.route.id
    val places = remember(found) { found.stops.map { it.stop.location } }
    val kinds = remember(found) {
        routeMarkers(found.stops.map { MarkerStop(it.stop.location, it.stop.name.en) }).map { it.kind }
    }
    val surveyed = (state.path as? RoutePathPresentation.Surveyed)?.line
    val shape = remember(places, surveyed) { routeShape(places, surveyed) }
    val known by animateFloatAsState(
        if (surveyed != null || state.path is RoutePathPresentation.Approximate) 1f else 0f,
        tween(Motion.slow),
        label = "known",
    )
    // Opens with the rider's stop second from the top, so the one before it is in sight.
    val list = rememberSaveable(route, saver = LazyListState.Saver) {
        LazyListState(firstVisibleItemIndex = view.hereIndex.coerceAtLeast(0))
    }
    val buses = state.buses?.markers
    val tokens = rememberBuses(route, buses)
    val resources = LocalResources.current
    val labels = remember(resources) { resources.routeLabels() }

    val density = LocalDensity.current
    val camera = rememberSaveable(route, saver = MapCamera.Keep(density.density)) { MapCamera(density.density) }
    val here = view.stops.getOrNull(view.hereIndex)
    val bar = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val foot = bar + if (here == null) 0.dp else 128.dp
    // The map opens on the whole route as the line reaches it, then closes in on the rider's stop.
    var closedIn by rememberSaveable(route) { mutableStateOf(false) }
    val close = remember(route) { MapCamera(density.density) }
    LaunchedEffect(camera, camera.size, mapped, head, foot) {
        if (camera.size == Size.Zero) return@LaunchedEffect
        val (above, below) = with(density) { head.toPx() to foot.toPx() }
        val stop = here?.let { places[view.hereIndex] }
        if (!mapped) {
            snapshotFlow(moved).first { it == 0f }
            closedIn = false
            camera.frame(places, with(density) { 44.dp.toPx() }, above, below)
            close.size = camera.size
            if (stop != null) close.look(stop, focusZoom(camera.zoom, MAP_ZOOMS), above, below)
        } else if (stop != null && !closedIn) {
            snapshotFlow(moved).first { it > 0.75f }
            closedIn = true
            camera.glide(stop, focusZoom(camera.zoom, MAP_ZOOMS), above, below)
        }
    }
    val scope = rememberCoroutineScope()

    Box(Modifier.fillMaxSize().onSizeChanged { camera.size = it.toSize() }) {
        LazyColumn(
            Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = 1 - (moved() / 0.3f).coerceIn(0f, 1f) }
                .then(if (mapped) Modifier.clearAndSetSemantics {} else Modifier),
            list,
            PaddingValues(top = head, bottom = foot + 16.dp),
            userScrollEnabled = !mapped,
        ) {
            item("facts") { Facts(view.facts) { onTap(it, null) } }
            itemsIndexed(view.stops, key = { _, row -> row.seq }) { i, row ->
                val bus = buses?.find { it.toIndex == i }
                StopRow(
                    row = row,
                    silence = board.silence(listOf(row.stopId)),
                    answered = view.liveArrivals == LiveArrivals.ANSWERED,
                    covered = notice.coversRows,
                    bus = bus?.let {
                        if (it.isAtStop) labels.busAtStop(row.name.label)
                        else labels.busApproaching(row.name.label)
                    },
                ) { onTap(null, row.seq) }
            }
        }
        // Not there at all in the list, where it would cost a rider who never opens it.
        val showing by remember { derivedStateOf { moved() > 0f } }
        if (!showing && !mapped) {
            PaintAhead(camera)
            PaintAhead(close)
        } else {
            RouteMap(
                camera,
                rider,
                note = if (state.path is RoutePathPresentation.Approximate) stringResource(R.string.routePathApproximate) else null,
                head = head,
                foot = foot,
                onTap = { tap ->
                    places.indices.minByOrNull { (camera.at(shape, it) - tap).getDistance() }
                        ?.takeIf { (camera.at(shape, it) - tap).getDistance() < with(density) { 28.dp.toPx() } }
                        ?.let {
                            // Clear of the sheet that comes up.
                            scope.launch { camera.glide(places[it], focusZoom(camera.zoom, MAP_ZOOMS), 0f, camera.size.height / 2) }
                            onTap(null, view.stops[it].seq)
                        }
                },
                modifier = Modifier.fillMaxSize().graphicsLayer {
                    val seen = ((moved() - 0.22f) / 0.58f).coerceIn(0f, 1f)
                    alpha = seen * seen * (3 - 2 * seen)
                },
            )
        }
        RouteLine(
            shape = shape,
            kinds = kinds,
            known = { known },
            guessed = surveyed == null,
            here = view.hereIndex,
            tokens = tokens,
            vehicle = view.vehicle,
            saved = view.stops.map { it.saved },
            list = list,
            firstStop = FIRST_STOP,
            camera = camera,
            mapped = moved,
            words = remember(view.stops, view.hereIndex) {
                listOf(view.hereIndex, 0, view.stops.lastIndex).filter { it >= 0 }.distinct()
                    .map { StopWord(it, view.stops[it].name.label, above = it == view.hereIndex) }
            },
            modifier = Modifier.fillMaxSize(),
        )
        val away by remember(view.hereIndex, bar) {
            derivedStateOf { list.wayTo(FIRST_STOP + view.hereIndex, with(density) { bar.toPx() }) }
        }
        // The rider's stop waits at the edge it went off, and at the foot of the map.
        for (edge in listOf(Way.UP, Way.DOWN)) {
            val side = if (edge == Way.UP) -1 else 1
            AnimatedVisibility(
                here != null && edge == if (mapped) Way.DOWN else away,
                Modifier
                    .align(if (edge == Way.UP) Alignment.TopCenter else Alignment.BottomCenter)
                    .padding(horizontal = 12.dp)
                    .padding(top = head + 8.dp, bottom = bar + 12.dp),
                enter = fadeIn(tween(Motion.slow)) + slideInVertically(tween(Motion.slow)) { side * it / 2 },
                exit = fadeOut(tween(Motion.base)) + slideOutVertically(tween(Motion.base)) { side * it / 2 },
            ) {
                if (here != null) {
                    HereCard(
                        here,
                        board.silence(listOf(here.stopId)),
                        view.liveArrivals == LiveArrivals.ANSWERED,
                        lerp(colorScheme.surfaceContainerHigh, colorScheme.surface, moved()),
                    ) {
                        if (mapped) onTap(null, here.seq)
                        else scope.launch { list.animateScrollToItem(view.hereIndex) }
                    }
                }
            }
        }
    }
}

@Composable
private fun HereCard(here: RouteStopRowView, silence: Silence, answered: Boolean, ground: Color, onClick: () -> Unit) =
    Surface(onClick, Modifier.fillMaxWidth(), shape = RoundedCornerShape(28.dp), color = ground, shadowElevation = 3.dp) {
        Column(Modifier.heightIn(min = 104.dp).padding(horizontal = 20.dp, vertical = 14.dp)) {
            StopName(here.name, typography.titleMedium)
            Times(here, silence, answered, large = true)
        }
    }

private enum class Way { UP, HERE, DOWN }

/** Which way to scroll for an item whose middle is under the header or in the last [foot] pixels. */
private fun LazyListState.wayTo(index: Int, foot: Float): Way {
    val info = layoutInfo
    val seen = info.visibleItemsInfo
    if (seen.isEmpty()) return Way.HERE
    val item = seen.find { it.index == index } ?: return if (index < seen.first().index) Way.UP else Way.DOWN
    val middle = item.offset + item.size / 2
    return when {
        middle < 0 -> Way.UP
        middle > info.viewportSize.height - info.beforeContentPadding - foot -> Way.DOWN
        else -> Way.HERE
    }
}

/** How long the line takes from the list to the map. */
private const val UNROLL_MS = 1000

private fun MapCamera.at(shape: RouteShape, stop: Int): Offset {
    val (x, y) = shape.point(stop.toFloat())
    return at(x, y)
}

private val BusMarker.isAtStop get() = railPosition == toIndex.toFloat()

@Composable
private fun HeaderChip(tap: RouteTap, operator: OperatorId, routeNo: String, modifier: Modifier = Modifier) =
    RouteChip(operator, routeNo, modifier.travels(ChipKey(tap.poleId, tap.routeId)), typography.titleMedium)

private val HeaderRow = Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 4.dp, vertical = 6.dp)

/** A bar across the list. Over the map it comes apart into pieces that float, and the map shows between them. */
@Composable
private fun Header(
    header: RouteJourneyHeader,
    tap: RouteTap,
    notice: FeedNotice,
    mapped: Boolean,
    moved: () -> Float,
    onMap: () -> Unit,
    onBack: () -> Unit,
    onReverse: () -> Unit,
) {
    val paper = colorScheme.background
    val edge = colorScheme.outlineVariant
    val clock = with(LocalDensity.current) { WindowInsets.statusBars.getTop(this) }
    Column(
        Modifier
            .fillMaxWidth()
            .drawBehind {
                val bar = 1 - (moved() / 0.4f).coerceIn(0f, 1f)
                drawRect(paper, alpha = bar)
                // Over the map, enough of a shade for the clock to be read.
                val shade = Brush.verticalGradient(listOf(paper.copy(alpha = 0.85f), paper.copy(alpha = 0f)), 0f, clock * 1.5f)
                drawRect(shade, size = Size(size.width, clock * 1.5f), alpha = 1 - bar)
                val line = 1.dp.toPx()
                drawRect(edge, Offset(0f, size.height - line), Size(size.width, line), bar)
            }
            // The rows pass beneath the bar, and must not be tapped through it.
            .then(if (mapped) Modifier else Modifier.pointerInput(Unit) { detectTapGestures {} })
            .statusBarsPadding(),
    ) {
        Row(HeaderRow, Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
            Box(Modifier.floats(moved, CircleShape)) { BackButton(onBack) }
            Row(
                Modifier.weight(1f).floats(moved, RoundedCornerShape(24.dp)).padding(start = 8.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                HeaderChip(tap, header.operator, header.routeNo)
                var asked by remember { mutableIntStateOf(0) }
                Column(
                    Modifier
                        .weight(1f)
                        .padding(start = 10.dp, top = 5.dp, bottom = 6.dp)
                        .pointerInput(Unit) { detectTapGestures { asked++ } }
                        .clearAndSetSemantics {
                            heading()
                            contentDescription = header.label
                        },
                ) {
                    Marquee(header.origin, typography.bodyMedium, asked, colorScheme.onSurfaceVariant)
                    Marquee(header.collapsedLabel, typography.titleMedium, asked)
                }
            }
            Row(Modifier.floats(moved, CircleShape)) {
                val map = stringResource(R.string.routePathLabel)
                IconToggleButton(
                    mapped,
                    { onMap() },
                    Modifier.semantics { contentDescription = map },
                    colors = IconButtonDefaults.iconToggleButtonColors(checkedContainerColor = colorScheme.primary),
                ) {
                    Glyph(R.drawable.ic_map, if (mapped) colorScheme.onPrimary else colorScheme.onSurface, 22.dp)
                }
                if (header.reverseId != null) {
                    val label = stringResource(R.string.reverseDirection)
                    IconButton(onReverse, Modifier.semantics { contentDescription = label }) {
                        Glyph(R.drawable.ic_swap, colorScheme.onSurface, 22.dp)
                    }
                }
            }
        }
        Box(Modifier.padding(horizontal = 8.dp).floats(moved, RoundedCornerShape(16.dp))) { Notice(notice) }
    }
}

/** Gives a piece of the header a ground of its own as the bar behind it goes. */
@Composable
private fun Modifier.floats(moved: () -> Float, shape: Shape): Modifier {
    val ground = colorScheme.surface
    fun lift() = ((moved() - 0.2f) / 0.5f).coerceIn(0f, 1f)
    return graphicsLayer {
        shadowElevation = 3.dp.toPx() * ((lift() - 0.7f) / 0.3f).coerceIn(0f, 1f)
        this.shape = shape
    }.drawBehind { drawOutline(shape.createOutline(size, layoutDirection, this), ground, lift()) }
}

@Composable
private fun Facts(facts: List<RouteFact>, onFact: (RouteFactKey) -> Unit) = Row(
    Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = Gutter, vertical = 4.dp),
    Arrangement.spacedBy(8.dp),
) {
    facts.forEach { fact ->
        Row(
            Modifier
                .minimumInteractiveComponentSize()
                .clip(RoundedCornerShape(Radius.full))
                .background(colorScheme.surfaceContainerHigh)
                .clickable(role = Role.Button) { onFact(fact.key) }
                .padding(horizontal = 12.dp, vertical = 7.dp),
            Arrangement.spacedBy(6.dp),
            Alignment.CenterVertically,
        ) {
            Glyph(fact.key.glyph, colorScheme.onSurfaceVariant, 14.dp)
            Text(
                listOfNotNull(fact.value, fact.note).joinToString(" · "),
                color = colorScheme.onSurfaceVariant,
                style = typography.bodySmall,
            )
        }
    }
}

private val RouteFactKey.glyph
    get() = when (this) {
        RouteFactKey.FARE -> R.drawable.ic_fare
        RouteFactKey.FREQ -> R.drawable.ic_frequency
        RouteFactKey.HOURS -> R.drawable.ic_clock
        RouteFactKey.STOPS -> R.drawable.ic_pin
    }

/** The rider's own stop opens up; every other is a line with the next bus where the eye runs down. */
@Composable
private fun StopRow(
    row: RouteStopRowView,
    silence: Silence,
    answered: Boolean,
    covered: Boolean,
    bus: String?,
    onClick: () -> Unit,
) = Row(
    Modifier
        .fillMaxWidth()
        .then(
            if (row.here) {
                Modifier
                    .padding(end = 10.dp)
                    .clip(RoundedCornerShape(topEnd = 28.dp, bottomEnd = 28.dp))
                    .background(colorScheme.surfaceContainerHigh)
            } else {
                Modifier
            },
        )
        .clickable(
            onClickLabel = stringResource(R.string.routeStopActions, row.name.label),
            role = Role.Button,
            onClick = onClick,
        )
        .semantics { if (row.here) selected = true }
        .heightIn(min = NodeCentreY * 2),
) {
    val favourite = if (row.saved) stringResource(R.string.saved) else null
    Spacer(
        Modifier.width(RailWidth).semantics {
            contentDescription = listOfNotNull("${row.seq}", favourite, bus).joinToString()
        },
    )
    val name = if (row.here) typography.titleMedium else typography.bodyLarge
    // The number stands beside the first line of the name, whatever size the rider reads at.
    val above = NodeCentreY - with(LocalDensity.current) { name.lineHeight.toDp() } / 2
    Column(
        Modifier.weight(1f).padding(top = above.coerceAtLeast(0.dp), bottom = if (row.here) 14.dp else 8.dp, end = Gutter),
    ) {
        StopName(row.name, name)
        Times(row, silence, answered, large = row.here)
        if (row.incomplete == true && !covered) Unavailable()
    }
}

@Composable
private fun Unavailable() =
    Text(stringResource(R.string.etasUnavailable), color = colorScheme.onSurfaceVariant, style = typography.bodyMedium)

/**
 * The next bus, and smaller, the ones after it. [large] is for the rider's own stop. [answered] is false
 * while the whole feed is missing.
 */
@Composable
private fun Times(row: RouteStopRowView, silence: Silence, answered: Boolean, large: Boolean) {
    val waiting = silence == Silence.WAITING
    when {
        row.arrivals.isNotEmpty() -> Arrivals(row.arrivals, large)
        // As tall as the times that will take its place.
        waiting || (silence == Silence.NO_BUSES && answered) -> Row(
            Modifier.height(with(LocalDensity.current) { nextStyle(large).lineHeight.toDp() }),
            Arrangement.spacedBy(16.dp),
            Alignment.CenterVertically,
        ) {
            if (waiting) TimeOnItsWay(if (large) 64.dp else 44.dp) else NoTime()
        }
    }
}

@Composable
private fun nextStyle(large: Boolean) =
    if (large) typography.headlineMedium.copy(fontSize = 40.sp, lineHeight = 46.sp, letterSpacing = (-0.8).sp)
    else typography.titleLarge

@Composable
fun Arrivals(arrivals: List<RouteStopArrival>, large: Boolean = false) =
    FlowRow(horizontalArrangement = Arrangement.spacedBy(if (large) 20.dp else 14.dp)) {
        arrivals.forEachIndexed { i, arrival ->
            Box(Modifier.alignByBaseline()) {
                val later = if (large) typography.titleLarge else typography.bodyLarge.copy(fontWeight = FontWeight.Medium)
                EtaText(arrival.label, arrival.urgency, if (i == 0) nextStyle(large) else later)
            }
        }
    }
