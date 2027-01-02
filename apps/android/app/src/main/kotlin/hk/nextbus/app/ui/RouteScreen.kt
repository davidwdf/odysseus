package hk.nextbus.app.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.material3.MaterialTheme.colorScheme
import androidx.compose.material3.MaterialTheme.typography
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.graphicsLayer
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
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import hk.nextbus.app.Board
import hk.nextbus.app.R
import hk.nextbus.app.RouteState
import hk.nextbus.app.RouteViewModel
import hk.nextbus.app.Silence
import hk.nextbus.app.coversRows
import hk.nextbus.app.nearestStop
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
import hk.nextbus.kernel.formatFavoriteRouteKey
import hk.nextbus.kernel.routeDetailView
import hk.nextbus.kernel.routeMarkers
import hk.nextbus.kernel.tagsOf
import hk.nextbus.tokens.NextBusTokens.Motion
import hk.nextbus.tokens.NextBusTokens.Radius
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

@Composable
fun RouteScreen(
    model: RouteViewModel,
    tap: RouteTap,
    hashtags: Flow<List<String>>,
    onTag: (favourite: String, tag: String) -> Unit,
    online: StateFlow<Boolean>,
    onBack: () -> Unit,
    onStop: (poleId: String) -> Unit,
) {
    val state by model.state.collectAsStateWithLifecycle()
    val tags by hashtags.collectAsStateWithLifecycle(emptyList())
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
    val sheet = rememberSheet()
    // Until the rider picks another, the stop they came from.
    var picked by rememberSaveable(found?.route?.id) { mutableStateOf<Int?>(null) }
    var opened by rememberSaveable { mutableStateOf(false) }
    var tagging by rememberSaveable { mutableStateOf(false) }
    var tappedFact by rememberSaveable { mutableStateOf<RouteFactKey?>(null) }

    if (view == null || found == null) {
        UnderHeader({ FloatingHeader(onBack, null) { HeaderChip(tap, tap.operator, tap.routeNo) } }) { head ->
            MapSheet(sheet, head) { if (state.gone) QuietLine(stringResource(R.string.noLongerListed)) }
        }
        return
    }
    LaunchedEffect(found.route.id) { model.trace() }
    val notice = board.notice(view.lastUpdatedIso, connected)
    val chosen = picked ?: view.hereIndex
    val actionsAt = { row: RouteStopRowView ->
        StopActions(
            tags = tagsOf(tags, formatFavoriteRouteKey(row.stopId, found.route.id)),
            watching = state.isWatching(row.stopId),
            onFavourite = { model.toggleFavourite(row.stopId) },
            onTags = { tagging = true },
            onWatch = { model.toggleWatch(row.stopId) },
            onMore = { opened = true },
        )
    }
    val beside = LocalRoom.current.panel != null
    UnderHeader({
        Header(
            view.header, tap, notice, !beside && sheet.detent != Detent.FULL, { if (beside) 0f else sheet.opened },
            onBack, model::reverse,
        )
    }) { head ->
        Stops(
            state, found, view, board, notice, sheet, head, chosen,
            onPick = { picked = it },
            onFact = { tappedFact = it },
            actions = actionsAt,
        )
    }
    val row = view.stops.getOrNull(chosen)
    if (tagging && row != null) {
        val favourite = formatFavoriteRouteKey(row.stopId, found.route.id)
        TagSheet(
            view.header.operator, view.header.routeNo, view.header.destination, row.name, tags, favourite,
            { onTag(favourite, it) },
        ) { tagging = false }
    }
    if (opened && row != null) {
        val favourite = formatFavoriteRouteKey(row.stopId, found.route.id)
        StopSheet(
            row, view.header,
            actionsAt(row),
            tags, favourite, { onTag(favourite, it) },
            onStop = { onStop(row.stopId) },
            onClose = { opened = false },
        ) {
            val silence = board.silence(listOf(row.stopId))
            if (row.arrivals.isEmpty() && (row.incomplete == true || silence == Silence.COULD_NOT_ASK)) Unavailable()
            else Times(row, silence, view.liveArrivals == LiveArrivals.ANSWERED, large = true, ink = colorScheme.onPrimaryContainer)
        }
    }
    tappedFact?.let { FactSheet(it, view.copy(hereIndex = chosen), found.route.service, found.holidays.orEmpty(), board.now) { tappedFact = null } }
}

/** How close the map comes to the stop that is picked out: near enough to see the bus come round the last corner. */
private val APPROACH = 15.0..17.0

/** The list of stops in its sheet, and the one line that is drawn over both it and the map. */
@Composable
private fun Stops(
    state: RouteState,
    found: RouteDetail,
    view: RouteDetailView,
    board: Board,
    notice: FeedNotice,
    sheet: SheetState,
    /** What the header covers. */
    head: Dp,
    /** The index of the stop that is picked out, or -1. */
    chosen: Int,
    onPick: (Int) -> Unit,
    onFact: (RouteFactKey) -> Unit,
    actions: (RouteStopRowView) -> StopActions,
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
    val stage = LocalStage.current
    val nearest by remember(found, stage) { derivedStateOf { nearestStop(found, stage.fix) } }
    val here = view.stops.getOrNull(chosen)
    val focus = if (here == null) nearest else chosen
    // Below the map, the list rests with that stop second from the top, and the one before it in sight.
    val rest = (focus - 1).coerceAtLeast(0)
    val list = rememberSaveable(route, saver = LazyListState.Saver) { LazyListState(firstVisibleItemIndex = rest) }
    val low = sheet.detent == Detent.LOW
    val listed = sheet.detent == Detent.FULL
    LaunchedEffect(sheet.detent, route) { if (sheet.detent == Detent.HALF && focus >= 0) list.animateScrollToItem(rest) }
    val buses = state.buses?.markers
    val tokens = rememberBuses(route, buses)
    val resources = LocalResources.current
    val labels = remember(resources) { resources.routeLabels() }

    val density = LocalDensity.current
    val camera = stage.camera
    val scope = rememberCoroutineScope()
    fun below() = camera.size.height - sheet.at(if (low) Detent.LOW else Detent.HALF)
    val above = with(density) { head.toPx() }
    // What is over the list in its sheet, so the line knows where the list starts.
    var over by remember { mutableIntStateOf(0) }
    val panel = LocalRoom.current.panel
    // The list has the header over it, whichever way up they are.
    val headed = if (panel == null) head + HandleHeight else LocalPanelHead.current
    val listTop = { over + if (panel == null) sheet.y + with(density) { HandleHeight.toPx() } else with(density) { headed.toPx() } }
    val bar = navigationBar()
    fun pick(i: Int, onMap: Boolean) {
        onPick(i)
        scope.launch {
            val view = camera.looking(places[i], focusZoom(camera.zoom, MAP_ZOOMS), above, below())
            if (listed) camera.cut(view) else camera.glide(view)
        }
        scope.launch {
            if (onMap) return@launch list.animateScrollToItem((i - 1).coerceAtLeast(0))
            // It opens where it is, and the list makes room if that is at the foot of the screen.
            delay(Motion.slow.toLong())
            val row = list.layoutInfo.visibleItemsInfo.find { it.index == i } ?: return@launch
            val beyond = listTop() + row.offset + row.size - (camera.size.height - with(density) { (bar + 12.dp).toPx() })
            if (beyond > 0) list.animateScrollBy(beyond)
        }
    }
    AimMap(
        key = "$route $low",
        covered = { sheet.opened <= 0f },
        onTap = { tap ->
            places.indices.minByOrNull { (camera.stopAt(shape, it, density) - tap).getDistance() }
                ?.takeIf { (camera.stopAt(shape, it, density) - tap).getDistance() < with(density) { 28.dp.toPx() } }
                ?.let { pick(it, onMap = true) }
        },
    ) {
        val margin = with(density) { 40.dp.toPx() }
        if (low || focus < 0) {
            it.framing(places, margin, above, below())
        } else {
            val near = places.subList((focus - 2).coerceAtLeast(0), (focus + 2).coerceAtMost(places.size))
            val zoom = it.framing(near, margin, above, below())?.zoom ?: APPROACH.start
            it.looking(places[focus], zoom.coerceIn(APPROACH), above, below())
        }
    }

    val carded = { ramp(0.25f, 0.9f, sheet.lowered) }
    Box(Modifier.fillMaxSize()) {
        MapSheet(sheet, head) {
            Box(Modifier.fillMaxSize()) {
                Column(
                    Modifier
                        .fillMaxSize()
                        .graphicsLayer { alpha = 1 - carded() }
                        .then(if (low) Modifier.clearAndSetSemantics {} else Modifier),
                ) {
                    Box(Modifier.onSizeChanged { over = it.height }) { Facts(view.facts, onFact) }
                    LazyColumn(Modifier.fillMaxSize(), list, sheetPadding(sheet, if (here == null) 16.dp else 144.dp)) {
                        itemsIndexed(view.stops, key = { _, row -> row.seq }) { i, row ->
                            val bus = buses?.find { it.toIndex == i }
                            StopRow(
                                row = row,
                                chosen = i == chosen,
                                nearest = i == nearest,
                                silence = board.silence(listOf(row.stopId)),
                                answered = view.liveArrivals == LiveArrivals.ANSWERED,
                                covered = notice.coversRows,
                                bus = bus?.let {
                                    if (it.isAtStop) labels.busAtStop(row.name.label)
                                    else labels.busApproaching(row.name.label)
                                },
                                actions = if (i == chosen) actions(row) else null,
                            ) { pick(i, onMap = false) }
                        }
                    }
                }
                val card by remember(sheet) { derivedStateOf { sheet.lowered > 0.25f } }
                if (card) {
                    Box(Modifier.fillMaxWidth().graphicsLayer { alpha = carded() }.background(colorScheme.background)) {
                        if (here == null) Facts(view.facts, onFact)
                        else Here(here, board, view, Modifier.fillMaxWidth().clickable(role = Role.Button) { scope.launch { sheet.go(Detent.HALF, density.density) } })
                    }
                }
            }
        }
        RouteLine(
            shape = shape,
            kinds = kinds,
            known = { known },
            guessed = surveyed == null,
            chosen = chosen,
            nearest = nearest,
            tokens = tokens,
            vehicle = view.vehicle,
            saved = view.stops.map { it.saved },
            list = list,
            firstStop = 0,
            listTop = listTop,
            sheet = sheet,
            camera = camera,
            mapped = { sheet.opened },
            carded = carded,
            words = remember(view.stops, chosen, nearest) {
                listOf(chosen, nearest, 0, view.stops.lastIndex).filter { it >= 0 }.distinct()
                    .map { StopWord(it, view.stops[it].name.label, above = it == chosen) }
            },
            modifier = Modifier.fillMaxSize(),
        )
        MapFoot(sheet) { above }
        if (state.path is RoutePathPresentation.Approximate) {
            Surface(
                Modifier.onMap().align(Alignment.TopCenter).padding(top = head + 8.dp).graphicsLayer { alpha = ramp(0.5f, 1f, sheet.opened) },
                shape = CircleShape,
                color = colorScheme.surface.copy(alpha = 0.9f),
            ) {
                Text(
                    stringResource(R.string.routePathApproximate),
                    Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    colorScheme.onSurfaceVariant,
                    style = typography.bodySmall,
                )
            }
        }
        val away by remember(chosen, bar) {
            derivedStateOf { list.wayTo(chosen, with(density) { bar.toPx() }) }
        }
        // In the list, and not on the way up to it, the stop that is picked out waits at the edge it went off.
        val arrived by remember(sheet) { derivedStateOf { sheet.opened < 0.02f } }
        for (edge in listOf(Way.UP, Way.DOWN)) {
            val side = if (edge == Way.UP) -1 else 1
            AnimatedVisibility(
                here != null && (panel != null || listed && arrived) && edge == away,
                Modifier
                    .align(if (edge == Way.UP) Alignment.TopEnd else Alignment.BottomEnd)
                    .then(if (panel == null) Modifier else Modifier.width(panel))
                    .padding(horizontal = 12.dp)
                    .padding(top = headed + with(density) { over.toDp() } + 4.dp, bottom = bar + 12.dp),
                enter = fadeIn(tween(Motion.slow)) + slideInVertically(tween(Motion.slow)) { side * it / 2 },
                exit = fadeOut(tween(Motion.base)) + slideOutVertically(tween(Motion.base)) { side * it / 2 },
            ) {
                if (here != null) {
                    Surface(
                        { scope.launch { list.animateScrollToItem(chosen) } },
                        Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(28.dp),
                        color = colorScheme.surfaceContainerHigh,
                        shadowElevation = 3.dp,
                    ) { Here(here, board, view) }
                }
            }
        }
    }
}

/** The stop that is picked out and its times, away from the list. */
@Composable
private fun Here(here: RouteStopRowView, board: Board, view: RouteDetailView, modifier: Modifier = Modifier) =
    Column(modifier.heightIn(min = 104.dp).padding(horizontal = 20.dp, vertical = 14.dp)) {
        StopName(here.name, typography.titleMedium)
        Times(here, board.silence(listOf(here.stopId)), view.liveArrivals == LiveArrivals.ANSWERED, large = true)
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

private val BusMarker.isAtStop get() = railPosition == toIndex.toFloat()

@Composable
private fun HeaderChip(tap: RouteTap, operator: OperatorId, routeNo: String, modifier: Modifier = Modifier) =
    RouteChip(operator, routeNo, modifier.travels(ChipKey(tap.poleId, tap.routeId)), typography.titleMedium)

/** A bar across the list. Over the map it comes apart into pieces that float, and the map shows between them. */
@Composable
private fun Header(
    header: RouteJourneyHeader,
    tap: RouteTap,
    notice: FeedNotice,
    mapped: Boolean,
    moved: () -> Float,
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
                Modifier.weight(1f).floats(moved, RoundedCornerShape(24.dp)).heightIn(min = 48.dp).padding(start = 8.dp, end = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                HeaderChip(tap, header.operator, header.routeNo)
                Towards(header.circular, Modifier.padding(start = 9.dp).clearAndSetSemantics {})
                var asked by remember { mutableIntStateOf(0) }
                AnimatedContent(
                    header.destination,
                    Modifier
                        .weight(1f)
                        .clipToBounds()
                        .padding(start = 7.dp)
                        .pointerInput(Unit) { detectTapGestures { asked++ } }
                        .clearAndSetSemantics {
                            heading()
                            contentDescription = header.label
                        },
                    // The way back drives in as the way there leaves, as the arrows do.
                    transitionSpec = {
                        val move = spring<IntOffset>(0.75f, Spring.StiffnessMediumLow)
                        slideInHorizontally(move) { it / 2 } + fadeIn(tween(Motion.base, Motion.fast)) togetherWith
                            slideOutHorizontally(move) { -it / 2 } + fadeOut(tween(Motion.fast)) using
                            SizeTransform(clip = false)
                    },
                    contentAlignment = Alignment.CenterStart,
                ) { Marquee(it, typography.titleMedium, asked) }
            }
            if (header.reverseId != null) {
                val label = stringResource(R.string.reverseDirection)
                var turns by remember { mutableIntStateOf(0) }
                Box(Modifier.floats(moved, CircleShape)) {
                    IconButton({ turns++; onReverse() }, Modifier.semantics { contentDescription = label }) {
                        SwapArrows(turns, colorScheme.onSurface)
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
                fact.spoken?.let { Modifier.semantics { contentDescription = it } } ?: Modifier,
                color = colorScheme.onSurfaceVariant,
                style = typography.bodySmall,
            )
        }
    }
}

private val RouteFactKey.glyph
    get() = when (this) {
        RouteFactKey.FARE -> R.drawable.ic_fare
        RouteFactKey.TIMES -> R.drawable.ic_clock
        RouteFactKey.STOPS -> R.drawable.ic_stop
    }

/** The stop that is picked out opens up, and a second tap shows everything about it. Every other is a line with the next buses. */
@Composable
private fun StopRow(
    row: RouteStopRowView,
    chosen: Boolean,
    /** To the rider. */
    nearest: Boolean,
    silence: Silence,
    answered: Boolean,
    covered: Boolean,
    bus: String?,
    /** Given to the stop that is picked out. */
    actions: StopActions?,
    onClick: () -> Unit,
) {
    val ground by animateColorAsState(if (chosen) colorScheme.surfaceContainerHigh else colorScheme.surfaceContainerHigh.copy(alpha = 0f), tween(Motion.base))
    Row(
        Modifier
            .fillMaxWidth()
            .padding(end = 10.dp)
            .clip(RowShape)
            .background(ground)
            .clickable(
                onClickLabel = if (actions != null) stringResource(R.string.routeStopActions, row.name.label) else null,
                role = Role.Button,
                onClick = actions?.onMore ?: onClick,
            )
            .semantics { if (chosen) selected = true }
            .animateContentSize(tween(Motion.slow))
            .heightIn(min = NodeCentreY * 2),
    ) {
        val favourite = if (row.saved) stringResource(R.string.saved) else null
        val closest = if (nearest) stringResource(R.string.nearestToYou) else null
        Spacer(
            Modifier.width(RailWidth).semantics {
                contentDescription = listOfNotNull("${row.seq}", closest, favourite, bus).joinToString()
            },
        )
        val name = if (chosen) typography.titleMedium else typography.bodyLarge
        // The number stands beside the first line of the name, whatever size the rider reads at.
        val above = NodeCentreY - with(LocalDensity.current) { name.lineHeight.toDp() } / 2
        Column(Modifier.weight(1f).padding(top = above.coerceAtLeast(0.dp), bottom = 8.dp, end = if (actions == null) Gutter else 10.dp)) {
            if (actions == null) {
                StopName(row.name, name)
                Times(row, silence, answered, large = false)
            } else {
                val ask = rememberWatchAsk(actions.watching, actions.onWatch)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    StopName(row.name, name, Modifier.weight(1f))
                    Glyph(R.drawable.ic_more, colorScheme.onSurfaceVariant, modifier = Modifier.padding(end = 4.dp))
                }
                val more = listOfNotNull(
                    row.fareLabel?.let { stringResource(R.string.fareHere, it) },
                    actions.tags.joinToString(" ") { "#$it" }.ifEmpty { null },
                )
                if (more.isNotEmpty()) Text(more.joinToString("  ·  "), color = colorScheme.onSurfaceVariant, style = typography.bodySmall)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) { Times(row, silence, answered, large = true) }
                    StopTools(row.saved, actions, ask)
                }
                if (ask.refused) {
                    PillButton(stringResource(R.string.watchNeedsNotifications), R.drawable.ic_watch, colorScheme.surface, onClick = ask.openSettings)
                }
            }
            if (row.incomplete == true && !covered) Unavailable()
        }
    }
}

private val RowRound = 28.dp
private val RowShape = RoundedCornerShape(topEnd = RowRound, bottomEnd = RowRound)

@Composable
private fun Unavailable() =
    Text(stringResource(R.string.etasUnavailable), color = colorScheme.onSurfaceVariant, style = typography.bodyMedium)

/**
 * The next bus, and smaller, the ones after it. [large] is for the stop that is picked out. [answered] is false
 * while the whole feed is missing.
 */
@Composable
private fun Times(row: RouteStopRowView, silence: Silence, answered: Boolean, large: Boolean, ink: Color? = null) {
    val waiting = silence == Silence.WAITING
    when {
        row.arrivals.isNotEmpty() -> Arrivals(row.arrivals, large, ink)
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
fun Arrivals(arrivals: List<RouteStopArrival>, large: Boolean = false, ink: Color? = null) =
    FlowRow(horizontalArrangement = Arrangement.spacedBy(if (large) 20.dp else 14.dp)) {
        arrivals.forEachIndexed { i, arrival ->
            Box(Modifier.alignByBaseline()) {
                val later = if (large) typography.titleLarge else typography.bodyLarge.copy(fontWeight = FontWeight.Medium)
                EtaText(arrival.label, arrival.urgency, if (i == 0) nextStyle(large) else later, ink = ink)
            }
        }
    }
