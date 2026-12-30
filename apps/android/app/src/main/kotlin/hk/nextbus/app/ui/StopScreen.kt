package hk.nextbus.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme.colorScheme
import androidx.compose.material3.MaterialTheme.typography
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import hk.nextbus.app.R
import hk.nextbus.app.Silence
import hk.nextbus.app.StopViewModel
import hk.nextbus.app.coversRows
import hk.nextbus.kernel.PlaceDetailOptions
import hk.nextbus.kernel.PlaceGroup
import hk.nextbus.kernel.PlaceRouteRow
import hk.nextbus.kernel.PlaceRowReadout
import hk.nextbus.kernel.formatFavoriteRouteKey
import hk.nextbus.kernel.placeDetailView
import kotlinx.coroutines.flow.StateFlow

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
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 4.dp, end = Gutter),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BackButton(onBack)
            if (view != null) {
                StopName(
                    view.name,
                    typography.titleLarge,
                    Modifier.weight(1f).padding(vertical = 8.dp).semantics { heading() },
                )
            }
        }
        if (view == null) {
            if (state.gone) QuietLine(stringResource(R.string.noLongerListed))
            return@Column
        }
        val notice = state.times.notice(connected)
        Notice(notice)
        val row = @Composable { it: PlaceRouteRow, rows: List<PlaceRouteRow> ->
            PlaceRow(
                it,
                first = it === rows.first(),
                last = it === rows.last(),
                board.silence(listOf(it.stopId)),
                it.routeIds.any { id -> formatFavoriteRouteKey(it.stopId, id) in state.saved },
            ) { onRoute(RouteTap(it.routeId, it.stopId, it.operator, it.routeNo)) }
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = listPadding()) {
            item("summary") {
                Row(
                    Modifier.padding(horizontal = Gutter).padding(bottom = 12.dp),
                    Arrangement.spacedBy(5.dp),
                ) {
                    if (view.bearingDeg != null) {
                        Column(Modifier.padding(top = 2.dp)) { Bearing(view.bearingDeg) }
                    }
                    Text(view.summary, color = colorScheme.onSurfaceVariant, style = typography.bodySmall)
                }
            }
            item("map") {
                StopMap(view.pins, view.name.label, Modifier.padding(horizontal = Gutter).padding(bottom = 8.dp))
            }
            if (view.grouped) {
                view.groups.forEach { group ->
                    item(group.poleId) {
                        // The rows' own poles: a folded one has a board of its own.
                        val silence = board.silence(group.rows.map { it.stopId } + group.poleId)
                        GroupHeading(group, silence == Silence.COULD_NOT_ASK && !notice.coversRows)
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
                item("notRunning") {
                    Text(
                        stringResource(R.string.notRunningNow),
                        Modifier
                            .semantics { heading() }
                            .padding(horizontal = Gutter)
                            .padding(top = 20.dp, bottom = 6.dp),
                        color = colorScheme.onSurfaceVariant,
                        style = typography.labelLarge,
                    )
                }
                items(view.notRunning, { "${it.stopId}|${it.routeId}" }) { row(it, view.notRunning) }
            }
        }
    }
}

@Composable
fun BackButton(onBack: () -> Unit) {
    val label = stringResource(R.string.back)
    IconButton(onBack, Modifier.semantics { contentDescription = label }) {
        Glyph(R.drawable.ic_back, colorScheme.onSurface, 24.dp)
    }
}

@Composable
private fun GroupHeading(group: PlaceGroup, unavailable: Boolean) = Column {
    Row(
        Modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) { heading() }
            .padding(horizontal = Gutter)
            .padding(top = 14.dp, bottom = 4.dp),
        Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(group.heading, color = colorScheme.onSurfaceVariant, style = typography.labelLarge)
            val more = listOfNotNull(
                group.distinctName,
                if (group.crowded) stringResource(R.string.poleTooCloseToTell) else null,
                if (unavailable) stringResource(R.string.etasUnavailable) else null,
            )
            more.forEach {
                Text(it, color = colorScheme.onSurfaceVariant, style = typography.bodyMedium)
            }
        }
        group.walk?.let { Text(it, color = palette.subtle, style = typography.bodySmall) }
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
        trailing = {
            SavedStar(saved)
        },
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
