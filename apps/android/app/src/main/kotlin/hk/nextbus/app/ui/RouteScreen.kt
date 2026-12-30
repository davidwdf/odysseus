package hk.nextbus.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme.colorScheme
import androidx.compose.material3.MaterialTheme.typography
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import hk.nextbus.app.Fix
import hk.nextbus.app.R
import hk.nextbus.app.RouteViewModel
import hk.nextbus.app.Silence
import hk.nextbus.app.coversRows
import hk.nextbus.kernel.BusMarker
import hk.nextbus.kernel.LiveArrivals
import hk.nextbus.kernel.MarkerStop
import hk.nextbus.kernel.OperatorId
import hk.nextbus.kernel.RouteDetailOptions
import hk.nextbus.kernel.RouteFact
import hk.nextbus.kernel.RouteFactKey
import hk.nextbus.kernel.RouteJourneyHeader
import hk.nextbus.kernel.RouteStopArrival
import hk.nextbus.kernel.RouteStopRowView
import hk.nextbus.kernel.StopMarkerKind
import hk.nextbus.kernel.routeDetailView
import hk.nextbus.kernel.routeMarkers
import hk.nextbus.tokens.NextBusTokens.Radius
import kotlin.math.sqrt
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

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

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        if (view == null || found == null) {
            Row(HeaderRow, verticalAlignment = Alignment.CenterVertically) {
                BackButton(onBack)
                HeaderChip(tap, tap.operator, tap.routeNo)
            }
            if (state.gone) QuietLine(stringResource(R.string.noLongerListed))
            return@Column
        }
        Header(view.header, tap, mapped, { mapped = !mapped }, onBack, model::reverse)
        BackHandler(mapped) { mapped = false }
        LaunchedEffect(found.route.id, mapped) { if (mapped) model.trace() }
        val notice = board.notice(view.lastUpdatedIso, connected)
        Notice(notice)
        Hairline()
        val kinds = remember(found) {
            routeMarkers(found.stops.map { MarkerStop(it.stop.location, it.stop.name.en) }).map { it.kind }
        }
        // Opens with the rider's stop second from the top, so the one before it is in sight.
        val list = rememberSaveable(found.route.id, saver = LazyListState.Saver) {
            LazyListState(firstVisibleItemIndex = view.hereIndex.coerceAtLeast(0))
        }
        val buses = state.buses?.markers
        val tokens = rememberBuses(found.route.id, buses)
        val labels = remember(resources) { resources.routeLabels() }
        if (mapped) RouteMap(found, state.path, view.hereIndex, rider, { tappedStop = view.stops[it].seq }, Modifier.fillMaxSize())
        else Box(Modifier.fillMaxSize()) {
            LazyColumn(Modifier.fillMaxSize(), list, listPadding()) {
                item("facts") { Facts(view.facts) { tappedFact = it } }
                itemsIndexed(view.stops, key = { _, row -> row.seq }) { i, row ->
                    val bus = buses?.find { it.toIndex == i }
                    StopRow(
                        row = row,
                        kind = kinds[i],
                        silence = board.silence(listOf(row.stopId)),
                        answered = view.liveArrivals == LiveArrivals.ANSWERED,
                        covered = notice.coversRows,
                        bus = bus?.let {
                            if (it.isAtStop) labels.busAtStop(row.name.label)
                            else labels.busApproaching(row.name.label)
                        },
                        swell = { swell(tokens, list, FIRST_STOP, FIRST_STOP + i, it) },
                    ) { tappedStop = row.seq }
                }
            }
            BusLayer(tokens, view.vehicle, list, FIRST_STOP)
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

private val BusMarker.isAtStop get() = railPosition == toIndex.toFloat()

@Composable
private fun HeaderChip(tap: RouteTap, operator: OperatorId, routeNo: String) =
    RouteChip(operator, routeNo, Modifier.travels(ChipKey(tap.poleId, tap.routeId)), typography.titleMedium)

private val HeaderRow = Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 4.dp)

@Composable
private fun Header(
    header: RouteJourneyHeader,
    tap: RouteTap,
    mapped: Boolean,
    onMap: () -> Unit,
    onBack: () -> Unit,
    onReverse: () -> Unit,
) = Row(
    HeaderRow,
    verticalAlignment = Alignment.CenterVertically,
) {
    BackButton(onBack)
    HeaderChip(tap, header.operator, header.routeNo)
    Column(
        Modifier
            .weight(1f)
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .semantics(mergeDescendants = true) {
                heading()
                contentDescription = header.label
            },
    ) {
        Text(
            header.origin,
            color = colorScheme.onSurfaceVariant,
            style = typography.bodyMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            header.collapsedLabel,
            style = typography.titleMedium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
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
                .background(palette.raised)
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

/** [answered] is false while the whole feed is missing, which the screen says once. */
@Composable
private fun StopRow(
    row: RouteStopRowView,
    kind: StopMarkerKind,
    silence: Silence,
    answered: Boolean,
    covered: Boolean,
    bus: String?,
    swell: DrawScope.(Color) -> Unit,
    onClick: () -> Unit,
) {
    val background = if (row.here) palette.raised else colorScheme.background
    val route = palette.route
    val soft = palette.routeSoft
    val node = colorScheme.background
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(
                onClickLabel = stringResource(R.string.routeStopActions, row.name.label),
                role = Role.Button,
                onClick = onClick,
            )
            .semantics { if (row.here) selected = true }
            .background(background)
            .drawBehind { rail(kind, row.first, row.last, soft, route, node, background, swell) }
            .heightIn(min = 64.dp),
    ) {
        Box(Modifier.width(RailWidth).semantics { if (bus != null) contentDescription = bus }) {
            Box(
                Modifier.padding(top = NodeCentreY - NodeSize / 2).height(NodeSize).width(RailWidth),
                Alignment.Center,
            ) {
                // The node does not grow, so neither does its number.
                val size = with(LocalDensity.current) { 12.dp.toSp() }
                Text("${row.seq}", color = route, style = typography.bodySmall.copy(fontSize = size, lineHeight = size))
            }
        }
        Column(Modifier.weight(1f).padding(top = 13.dp, bottom = 14.dp, end = Gutter)) {
            StopName(
                row.name,
                typography.bodyLarge.copy(fontWeight = if (row.here) FontWeight.SemiBold else FontWeight.Normal),
            )
            Box(Modifier.padding(top = 4.dp)) {
                when {
                    row.arrivals.isNotEmpty() -> Arrivals(row.arrivals)
                    silence == Silence.WAITING -> Row(
                        Modifier.padding(vertical = 4.dp),
                        Arrangement.spacedBy(12.dp),
                    ) { TimeOnItsWay() }
                    silence == Silence.NO_BUSES && answered -> NoTime()
                }
            }
            if (row.incomplete == true && !covered) {
                Text(
                    stringResource(R.string.etasUnavailable),
                    color = colorScheme.onSurfaceVariant,
                    style = typography.bodyMedium,
                )
            }
        }
        SavedStar(row.saved, Modifier.padding(top = NodeCentreY - 8.dp, end = Gutter))
    }
}

/** The next bus, then the ones after it, more quietly. */
@Composable
fun Arrivals(arrivals: List<RouteStopArrival>) = FlowRow(
    horizontalArrangement = Arrangement.spacedBy(14.dp),
) {
    arrivals.forEachIndexed { i, arrival ->
        Box(Modifier.alignByBaseline()) {
            if (i == 0) EtaText(arrival.label, arrival.urgency, typography.titleLarge, flush = true)
            else EtaText(arrival.label, arrival.urgency, typography.bodyMedium, quiet = true)
        }
    }
}

private fun DrawScope.rail(
    kind: StopMarkerKind,
    first: Boolean,
    last: Boolean,
    line: Color,
    outline: Color,
    fill: Color,
    background: Color,
    swell: DrawScope.(Color) -> Unit,
) {
    val centre = Offset(RailCentreX.toPx(), NodeCentreY.toPx())
    val width = RailLine.toPx()
    if (!first) drawLine(line, Offset(centre.x, 0f), centre, width)
    if (!last) {
        drawLine(line, centre, Offset(centre.x, size.height), width)
        // Which way the buses run, notched into the line halfway to the next stop.
        val arm = 2.8.dp.toPx()
        val y = centre.y + size.height / 2
        val chevrons = Path().apply {
            for (top in listOf(y - 1.6f * arm, y + 0.3f * arm)) {
                moveTo(centre.x - arm, top)
                lineTo(centre.x, top + arm)
                lineTo(centre.x + arm, top)
            }
        }
        drawPath(chevrons, background, style = Stroke(1.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
    swell(line)
    val shape = nodeShape(kind, centre, NodeSize.toPx() / 2 - 1.dp.toPx())
    drawPath(shape, fill, style = Fill)
    drawPath(shape, outline, style = Stroke(2.dp.toPx(), join = StrokeJoin.Round))
}

internal fun nodeShape(kind: StopMarkerKind, centre: Offset, radius: Float) = Path().apply {
    val box = androidx.compose.ui.geometry.Rect(centre - Offset(radius, radius), Size(2 * radius, 2 * radius))
    when (kind) {
        StopMarkerKind.TERMINUS -> addRect(box)
        StopMarkerKind.STOP -> addOval(box)
        StopMarkerKind.INTERCHANGE -> {
            val side = 2 * radius / sqrt(3f)
            moveTo(centre.x + side, centre.y)
            lineTo(centre.x + side / 2, centre.y + radius)
            lineTo(centre.x - side / 2, centre.y + radius)
            lineTo(centre.x - side, centre.y)
            lineTo(centre.x - side / 2, centre.y - radius)
            lineTo(centre.x + side / 2, centre.y - radius)
            close()
        }
    }
}
