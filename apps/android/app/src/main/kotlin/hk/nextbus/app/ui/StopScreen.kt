package hk.nextbus.app.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme.colorScheme
import androidx.compose.material3.MaterialTheme.typography
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import hk.nextbus.kernel.OperatorId
import hk.nextbus.kernel.PlaceDetailOptions
import hk.nextbus.kernel.PlaceGroup
import hk.nextbus.kernel.PlaceRouteRow
import hk.nextbus.kernel.PlaceRowReadout
import hk.nextbus.kernel.focusZoom
import hk.nextbus.kernel.formatFavoriteRouteKey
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
    val view = remember(state.detail, board.now, state.here, locale, resources) {
        state.detail?.let {
            placeDetailView(
                it,
                PlaceDetailOptions(
                    locale, board.now, resources.placeLabels(),
                    here = state.here, arrivedFromPole = from,
                ),
            )
        }
    }
    val sheet = rememberSheet()
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val camera = LocalStage.current.camera
    // The pole picked on the map or in the list, larger on the one and named in the other.
    var focus by rememberSaveable { mutableStateOf(from) }
    val context = LocalContext.current
    UnderHeader({
        val open = stringResource(R.string.openInMaps)
        val place = state.found?.stop
        FloatingHeader(
            onBack,
            if (place == null || view == null) null
            else Triple(R.drawable.ic_map, open) {
                val at = "${place.location.lat},${place.location.lng}"
                val geo = "geo:$at?q=$at(${Uri.encode(view.name.label)})".toUri()
                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, geo)) }
            },
        ) {
            if (view != null) StopName(view.name, typography.titleMedium, Modifier.semantics { heading() })
        }
    }) { head ->
        val pins = view?.pins.orEmpty()
        val low = sheet.detent == Detent.LOW
        fun below() = camera.size.height - sheet.at(if (low) Detent.LOW else Detent.HALF)
        AimMap(
            key = "${pins.isNotEmpty()} $low",
            onTap = { tap ->
                val pin = camera.poleAt(pins, tap, density) ?: return@AimMap
                val group = view?.groups?.indexOfFirst { it.poleId in pin.ids } ?: -1
                focus = pin.ids.first()
                if (group >= 0) {
                    scope.launch {
                        if (low) sheet.go(Detent.HALF, density.density)
                        // The heading, past the rows of every group before it.
                        list.animateScrollToItem(SUMMARY + view!!.groups.take(group).sumOf { it.rows.size + 1 })
                    }
                }
            },
        ) { with(density) { it.framing(pins.map { pin -> pin.location }, 64.dp.toPx(), head.toPx(), below(), closest = 18.5) } }
        val notice = state.times.notice(connected)
        val row = @Composable { it: PlaceRouteRow, rows: List<PlaceRouteRow> ->
            PlaceRow(
                it,
                first = it === rows.first(),
                last = it === rows.last(),
                board.silence(listOf(it.stopId)),
                it.routeIds.any { id -> formatFavoriteRouteKey(it.stopId, id) in state.saved },
            ) { onRoute(RouteTap(it.routeId, it.stopId, it.operator, it.routeNo)) }
        }
        Box(Modifier.fillMaxSize()) {
            PolePins(pins, focus)
            MapSheet(sheet, head) {
                if (view == null) {
                    if (state.gone) QuietLine(stringResource(R.string.noLongerListed))
                    return@MapSheet
                }
                Notice(notice)
                LazyColumn(Modifier.fillMaxSize(), list, sheetPadding(sheet)) {
                    item("summary") {
                        Row(
                            Modifier.padding(horizontal = Gutter).padding(bottom = 4.dp),
                            Arrangement.spacedBy(5.dp),
                        ) {
                            if (view.bearingDeg != null) {
                                Column(Modifier.padding(top = 2.dp)) { Bearing(view.bearingDeg) }
                            }
                            Text(view.summary, color = colorScheme.onSurfaceVariant, style = typography.bodySmall)
                        }
                    }
                    if (view.grouped) {
                        view.groups.forEach { group ->
                            item(group.poleId) {
                                // The rows' own poles: a folded one has a board of its own.
                                val silence = board.silence(group.rows.map { it.stopId } + group.poleId)
                                val pin = pins.find { group.poleId in it.ids }
                                GroupHeading(
                                    group,
                                    group.rows.first().operator,
                                    chosen = focus != null && pin != null && focus in pin.ids,
                                    silence == Silence.COULD_NOT_ASK && !notice.coversRows,
                                ) {
                                    focus = group.poleId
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
                        item("notRunning") { SectionTitle(stringResource(R.string.notRunningNow)) }
                        items(view.notRunning, { "${it.stopId}|${it.routeId}" }) { row(it, view.notRunning) }
                    }
                }
            }
            MapFoot(sheet) { with(density) { head.toPx() } }
        }
    }
}

/** How many items come before the first pole's heading. */
private const val SUMMARY = 1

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
            .clickable(role = Role.Button, onClickLabel = stringResource(R.string.sheetShowMap), onClick = onClick)
            .semantics(mergeDescendants = true) { heading() }
            .heightIn(min = 48.dp)
            .padding(horizontal = Gutter)
            .padding(top = 12.dp, bottom = 4.dp),
        Arrangement.spacedBy(10.dp),
        Alignment.CenterVertically,
    ) {
        PoleMark(operator, group.mark)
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
    silence: Silence,
    saved: Boolean,
    onClick: () -> Unit,
) =
    RouteLine(
        row.operator, row.routeNo, row.destination, row.remark, ChipKey(row.stopId, row.routeId), onClick, first, last,
        service = row.service,
        outline = row.readout is PlaceRowReadout.Starts,
        saved = saved,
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
