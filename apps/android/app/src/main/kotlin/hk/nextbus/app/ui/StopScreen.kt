package hk.nextbus.app.ui

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme.colorScheme
import androidx.compose.material3.MaterialTheme.typography
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import hk.nextbus.app.R
import hk.nextbus.app.Silence
import hk.nextbus.app.StopViewModel
import hk.nextbus.app.coversRows
import hk.nextbus.kernel.LatLng
import hk.nextbus.kernel.OperatorId
import hk.nextbus.kernel.PlaceDetailOptions
import hk.nextbus.kernel.PlaceDetailView
import hk.nextbus.kernel.PlaceGroup
import hk.nextbus.kernel.PlaceRouteRow
import hk.nextbus.kernel.PlaceRowReadout
import hk.nextbus.kernel.focusZoom
import hk.nextbus.kernel.placeDetailView
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

@Composable
fun StopScreen(
    model: StopViewModel,
    /** The pole the rider tapped, or null when they opened the whole place. */
    from: String?,
    online: StateFlow<Boolean>,
    onBack: () -> Unit,
    onRoute: (RouteTap) -> Unit,
) {
    val state by model.state.collectAsStateWithLifecycle()
    val connected by online.collectAsStateWithLifecycle()
    val locale = appLocale()
    val resources = LocalResources.current
    val board = state.times.board
    val view = remember(state.detail, board.now, state.here, state.saved, locale, resources) {
        state.detail?.let {
            placeDetailView(
                it,
                PlaceDetailOptions(
                    locale, board.now, resources.placeLabels(),
                    here = state.here, arrivedFromPole = from, saved = state.saved,
                ),
            )
        }
    }
    val sheet = rememberSheet()
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val camera = LocalStage.current.camera
    // The pole the rider came from or tapped, until they scroll: then the one whose buses they are looking at.
    var picked by rememberSaveable { mutableStateOf(from) }
    LaunchedEffect(list) { list.interactionSource.interactions.collect { if (it is DragInteraction.Start) picked = null } }
    val read by remember(view) { derivedStateOf { view?.readAt(list) } }
    val lit = picked ?: read
    val context = LocalContext.current
    UnderHeader({
        FloatingHeader(onBack, null) {
            Glyph(R.drawable.ic_stop, colorScheme.primary, 24.dp)
            // Above several poles, the code of one would be wrong for the rest.
            if (view != null) StopTitle(if (view.grouped) view.name.copy(code = null) else view.name)
        }
    }) { head ->
        val pins = rememberPins(view?.pins.orEmpty())
        val low = sheet.detent == Detent.LOW
        fun below() = camera.size.height - sheet.at(if (low) Detent.LOW else Detent.HALF)
        AimMap(
            key = "${pins.all.isNotEmpty()} $low",
            onTap = { tap ->
                val pin = pins.under(tap, camera) ?: return@AimMap
                val group = view?.groups?.indexOfFirst { it.poleId in pin.ids } ?: -1
                picked = pin.ids.first()
                if (group >= 0) {
                    scope.launch {
                        if (low) sheet.go(Detent.HALF, density.density)
                        // The heading, past the rows of every group before it.
                        list.animateScrollToItem(view!!.headingAt(group))
                    }
                }
            },
        ) { with(density) { it.framing(pins.all.map { pin -> pin.location }, 64.dp.toPx(), head.toPx(), below(), closest = 18.5) } }
        val notice = state.times.notice(connected)
        val row = @Composable { it: PlaceRouteRow, rows: List<PlaceRouteRow> ->
            val mine = rows === view?.saved
            PlaceRow(
                it,
                first = it === rows.first(),
                last = it === rows.last(),
                // The rider's own rows are here and under their pole, and one chip can only leave from one.
                travels = mine || it.saved != true,
                silence = board.silence(listOf(it.stopId)),
            ) { onRoute(RouteTap(it.routeId, it.stopId, it.operator, it.routeNo)) }
        }
        Box(Modifier.fillMaxSize()) {
            PolePins(pins, lit)
            MapSheet(sheet, head) {
                if (view == null) {
                    if (state.gone) QuietLine(stringResource(R.string.noLongerListed))
                    return@MapSheet
                }
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = Gutter),
                    Arrangement.spacedBy(5.dp),
                    Alignment.CenterVertically,
                ) {
                    if (view.bearingDeg != null) Bearing(view.bearingDeg)
                    Text(view.summary, Modifier.weight(1f), colorScheme.onSurfaceVariant, style = typography.bodySmall)
                    state.found?.stop?.let { place ->
                        PillButton(stringResource(R.string.directions), R.drawable.ic_walk) { context.walkTo(place.location) }
                    }
                }
                Notice(notice)
                LazyColumn(Modifier.fillMaxSize(), list, sheetPadding(sheet)) {
                    if (view.saved.isNotEmpty()) {
                        item("saved") { SectionTitle(stringResource(R.string.placeYourRoutes)) }
                        items(view.saved, { "saved|${it.stopId}|${it.routeId}" }) { row(it, view.saved) }
                    }
                    view.axis?.let { axis ->
                        item("axis") {
                            LeavingSoon(axis, view.grouped) { onRoute(RouteTap(it.routeId, it.stopId, it.operator, it.routeNo)) }
                        }
                    }
                    if (view.grouped) {
                        view.groups.forEach { group ->
                            stickyHeader(group.poleId) {
                                // The rows' own poles: a folded one has a board of its own.
                                val silence = board.silence(group.rows.map { it.stopId } + group.poleId)
                                val pin = pins.all.find { group.poleId in it.ids }
                                GroupHeading(
                                    group,
                                    group.rows.first().operator,
                                    chosen = pin != null && lit in pin.ids,
                                    silence == Silence.COULD_NOT_ASK && !notice.coversRows,
                                ) {
                                    picked = group.poleId
                                    if (pin != null) {
                                        scope.launch {
                                            camera.glide(camera.looking(pin.location, focusZoom(camera.zoom, MAP_ZOOMS), with(density) { head.toPx() }, below()))
                                        }
                                    }
                                }
                            }
                            items(group.rows, { "${it.stopId}|${it.routeId}" }) { row(it, group.rows) }
                        }
                    } else {
                        if (view.incomplete && !notice.coversRows) {
                            item("unavailable") { QuietLine(stringResource(R.string.etasUnavailable)) }
                        }
                        items(view.rows, { "${it.stopId}|${it.routeId}" }) { row(it, view.rows) }
                    }
                    if (view.notRunning.isNotEmpty()) {
                        // It takes the last pole's heading away: these lines are from all of them.
                        stickyHeader("notRunning") {
                            SectionTitle(stringResource(R.string.notRunningNow), Modifier.fillMaxWidth().background(colorScheme.background))
                        }
                        items(view.notRunning, { "${it.stopId}|${it.routeId}" }) { row(it, view.notRunning) }
                    }
                }
            }
            MapFoot(sheet) { with(density) { head.toPx() } }
        }
    }
}

/** The way there on foot, from Google Maps, or the spot alone in whatever maps app there is. */
private fun Context.walkTo(to: LatLng) {
    val at = "${to.lat},${to.lng}"
    val uris = listOf("https://www.google.com/maps/dir/?api=1&destination=$at&travelmode=walking", "geo:$at?q=$at")
    uris.any { runCatching { startActivity(Intent(Intent.ACTION_VIEW, it.toUri())) }.isSuccess }
}

/** Where a pole's heading is in the list, after the rider's routes under theirs, the axis and the poles before it. */
private fun PlaceDetailView.headingAt(group: Int) =
    (if (saved.isEmpty()) 0 else saved.size + 1) + (if (axis == null) 0 else 1) + groups.take(group).sumOf { it.rows.size + 1 }

/** The pole whose buses are at the top of the list, or the last one once there is no more to scroll. */
private fun PlaceDetailView.readAt(list: LazyListState): String? = when {
    !list.canScrollBackward || list.firstVisibleItemIndex >= headingAt(groups.size) -> null
    !list.canScrollForward -> groups.lastOrNull()
    else -> groups.withIndex().lastOrNull { headingAt(it.index) <= list.firstVisibleItemIndex }?.value
}?.poleId

@Composable
fun BackButton(onBack: () -> Unit) {
    val label = stringResource(R.string.back)
    IconButton(onBack, Modifier.semantics { contentDescription = label }) {
        Glyph(R.drawable.ic_back, colorScheme.onSurface, 24.dp)
    }
}

@Composable
private fun GroupHeading(group: PlaceGroup, operator: OperatorId, chosen: Boolean, unavailable: Boolean, onClick: () -> Unit) = Column {
    Row(
        Modifier
            .fillMaxWidth()
            .background(colorScheme.background)
            .clickable(role = Role.Button, onClickLabel = stringResource(R.string.sheetShowMap), onClick = onClick)
            .semantics(mergeDescendants = true) { heading() }
            .heightIn(min = 48.dp)
            .padding(horizontal = Gutter)
            .padding(top = 12.dp, bottom = 4.dp),
        Arrangement.spacedBy(10.dp),
        Alignment.CenterVertically,
    ) {
        PoleMark(operator)
        Column(Modifier.weight(1f)) {
            Text(
                group.heading,
                color = if (chosen) colorScheme.onSurface else colorScheme.onSurfaceVariant,
                style = typography.labelLarge,
            )
            val more = listOfNotNull(
                group.distinctName,
                if (group.crowded) stringResource(R.string.poleTooCloseToTell) else null,
                if (unavailable) stringResource(R.string.etasUnavailable) else null,
            )
            more.forEach {
                Text(it, color = colorScheme.onSurfaceVariant, style = typography.bodyMedium)
            }
        }
        group.walk?.let { Text(it, color = colorScheme.onSurfaceVariant, style = typography.bodySmall) }
    }
}

@Composable
private fun PlaceRow(
    row: PlaceRouteRow,
    first: Boolean,
    last: Boolean,
    travels: Boolean,
    silence: Silence,
    onClick: () -> Unit,
) =
    RouteLine(
        row.operator, row.routeNo, row.destination, row.remark, ChipKey(row.stopId, row.routeId).takeIf { travels }, onClick, first, last,
        service = row.service,
        outline = row.readout is PlaceRowReadout.Starts,
        saved = row.saved == true,
        note = { row.kerb?.let { Kerb(it) } },
    ) {
        val readout = row.readout
        when {
            readout is PlaceRowReadout.Reading ->
                EtaText(readout.label, readout.urgency, typography.headlineMedium)
            readout is PlaceRowReadout.Starts -> StartsText(readout)
            silence == Silence.WAITING -> TimeOnItsWay()
            readout is PlaceRowReadout.Headway -> HeadwayText(readout.text)
            // The heading has said it could not ask; a dash would say there is no bus.
            silence == Silence.NO_BUSES -> NoTime()
        }
    }
