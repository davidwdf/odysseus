package hk.nextbus.app.ui

import android.Manifest.permission.ACCESS_COARSE_LOCATION
import android.Manifest.permission.ACCESS_FINE_LOCATION
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme.colorScheme
import androidx.compose.material3.MaterialTheme.typography
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import hk.nextbus.app.FavouritesViewModel
import hk.nextbus.app.LocationAccess
import hk.nextbus.app.NearbyState
import hk.nextbus.app.NearbyViewModel
import hk.nextbus.app.PoleTimes
import hk.nextbus.app.R
import hk.nextbus.app.coversRows
import hk.nextbus.kernel.FavouritesInput
import hk.nextbus.kernel.FeedNotice
import hk.nextbus.kernel.StopCardInput
import hk.nextbus.kernel.StopCardOptions
import hk.nextbus.kernel.StopCardRow
import hk.nextbus.kernel.StopCardView
import hk.nextbus.kernel.favouritesView
import hk.nextbus.kernel.nearbyView
import hk.nextbus.kernel.stopCardView
import hk.nextbus.tokens.NextBusTokens.Motion
import hk.nextbus.tokens.NextBusTokens.Radius
import kotlinx.coroutines.flow.StateFlow

private enum class Tab(val label: Int) {
    NEARBY(R.string.tabNearby),
    FAVOURITES(R.string.tabFavorites),
}

@Composable
fun HomeScreen(
    nearby: NearbyViewModel,
    favourites: FavouritesViewModel,
    online: StateFlow<Boolean>,
    onStop: (poleId: String) -> Unit,
    onRoute: (RouteTap) -> Unit,
) {
    var tab by rememberSaveable { mutableStateOf(Tab.NEARBY) }
    val nearbyList = rememberLazyListState()
    val favouritesList = rememberLazyListState()
    val connected by online.collectAsStateWithLifecycle()
    val openRoute = { row: StopCardRow -> onRoute(RouteTap(row.routeId, row.stopId, row.operator, row.routeNo)) }
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Switch(tab) { tab = it }
        when (tab) {
            Tab.NEARBY -> Nearby(nearby, nearbyList, connected, onStop, openRoute)
            Tab.FAVOURITES -> Favourites(favourites, favouritesList, connected, onStop, openRoute)
        }
    }
}

@Composable
private fun Switch(selected: Tab, onSelect: (Tab) -> Unit) {
    val at by animateFloatAsState(selected.ordinal.toFloat(), spring(0.75f, Spring.StiffnessMediumLow))
    val thumb = colorScheme.primary
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = Gutter, vertical = 8.dp)
            .clip(RoundedCornerShape(Radius.full))
            .background(palette.raised)
            .drawBehind {
                val half = Size(size.width / Tab.entries.size, size.height)
                drawRoundRect(thumb, Offset(at * half.width, 0f), half, CornerRadius(size.height / 2))
            }
            .selectableGroup(),
    ) {
        Tab.entries.forEach { tab ->
            val on = tab == selected
            val ink by animateColorAsState(
                if (on) colorScheme.onPrimary else colorScheme.onSurfaceVariant,
                tween(Motion.base),
            )
            Box(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(Radius.full))
                    .selectable(on, role = Role.Tab) { onSelect(tab) }
                    .heightIn(min = 48.dp)
                    .padding(horizontal = 8.dp),
                Alignment.Center,
            ) {
                Text(
                    stringResource(tab.label),
                    color = ink,
                    style = typography.labelLarge,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun Nearby(
    model: NearbyViewModel,
    list: LazyListState,
    online: Boolean,
    onStop: (String) -> Unit,
    onRoute: (StopCardRow) -> Unit,
) {
    val state by model.state.collectAsStateWithLifecycle()
    val activity = LocalActivity.current
    var refused by rememberSaveable { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(RequestMultiplePermissions()) { answers ->
        refused = answers.values.none { it }
        model.recheckAccess()
    }
    val request = { ask.launch(arrayOf(ACCESS_FINE_LOCATION, ACCESS_COARSE_LOCATION)) }
    LifecycleResumeEffect(Unit) {
        model.recheckAccess()
        onPauseOrDispose {}
    }
    when {
        state.access == LocationAccess.NONE && !refused -> Message(
            stringResource(R.string.nearbyPrimeTitle),
            stringResource(R.string.nearbyPrimeBody),
        ) { Button(request) { Text(stringResource(R.string.enableLocation)) } }

        state.access == LocationAccess.NONE -> Message(
            stringResource(R.string.locationDenied),
            stringResource(R.string.locationDeniedHelp),
        ) {
            // Android stops showing its dialog after a second refusal; only the settings are left.
            if (activity?.shouldShowRequestPermissionRationale(ACCESS_COARSE_LOCATION) == true) {
                Button(request) { Text(stringResource(R.string.enableLocation)) }
            } else {
                val app = Uri.fromParts("package", activity?.packageName, null)
                Button({ activity?.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, app)) }) {
                    Text(stringResource(R.string.openSettings))
                }
            }
        }

        !state.locationOn -> Message(
            stringResource(R.string.locationOff),
            stringResource(R.string.locationOffHelp),
        ) {
            Button({ activity?.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)) }) {
                Text(stringResource(R.string.openSettings))
            }
        }

        // An old position with nothing around it says nothing about where the rider is now.
        state.found == null || (state.found?.isEmpty() == true && state.fix?.remembered == true) -> Column {
            QuietLine(stringResource(R.string.locating))
            repeat(3) { CardOnItsWay() }
        }

        else -> NearbyList(state, list, online, request, onStop, onRoute)
    }
}

@Composable
private fun NearbyList(
    state: NearbyState,
    list: LazyListState,
    online: Boolean,
    onPrecise: () -> Unit,
    onStop: (String) -> Unit,
    onRoute: (StopCardRow) -> Unit,
) {
    val opts = StopCardOptions(appLocale(), state.times.board.now)
    val approximate = state.access == LocationAccess.APPROXIMATE
    val cards = if (approximate) {
        // Android blurs the position by a kilometre or two: a distance from it would be invented.
        state.stops.map { stopCardView(StopCardInput(it.stop, null, it.etas, it.routeCount, it.failed), opts) }
    } else {
        nearbyView(state.stops, opts)
    }
    val poles = state.stops.associate { it.stop.id to it.stop.poleIds }
    Cards(
        cards, state.times, poles, list, onStop, onRoute,
        notice = state.times.notice(online),
    ) {
        if (approximate) {
            item("approximate") {
                Row(Modifier.fillMaxWidth().padding(end = 4.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    QuietLine(stringResource(R.string.approximateLocation), Modifier.weight(1f))
                    TextButton(onPrecise, Modifier.weight(1f, fill = false)) {
                        Text(stringResource(R.string.usePreciseLocation))
                    }
                }
            }
        } else if (state.fix?.remembered == true) {
            item("remembered") { QuietLine(stringResource(R.string.lastKnownLocation)) }
        }
        if (cards.isEmpty()) item("none") { QuietLine(stringResource(R.string.nearbyNone)) }
    }
}

@Composable
private fun Favourites(
    model: FavouritesViewModel,
    list: LazyListState,
    online: Boolean,
    onStop: (String) -> Unit,
    onRoute: (StopCardRow) -> Unit,
) {
    val state by model.state.collectAsStateWithLifecycle()
    val saved = state.saved ?: return
    val cards = favouritesView(
        FavouritesInput(saved, state.places),
        StopCardOptions(appLocale(), state.times.board.now),
    )
    if (cards.isEmpty()) {
        Message(stringResource(R.string.favoritesEmpty), stringResource(R.string.favoritesEmptyHelp))
        return
    }
    Cards(
        cards, state.times,
        // Only the saved poles are asked, so only they can keep a card waiting.
        cards.associate { card -> card.stopId to card.rows.map { it.stopId } },
        list, onStop, onRoute,
        notice = state.times.notice(online),
    )
}

@Composable
private fun Cards(
    cards: List<StopCardView>,
    times: PoleTimes,
    poles: Map<String, List<String>>,
    list: LazyListState,
    onStop: (String) -> Unit,
    onRoute: (StopCardRow) -> Unit,
    notice: FeedNotice,
    above: LazyListScope.() -> Unit = {},
) = Column {
    Notice(notice)
    LazyColumn(Modifier.fillMaxSize(), list, listPadding()) {
        above()
        items(cards, key = { it.stopId }) { card ->
            // Opaque, because one card slides past another as its rows arrive.
            Column(
                Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null).background(colorScheme.background),
            ) {
                StopCard(
                    card,
                    times.board.silence(poles[card.stopId].orEmpty()),
                    notice.coversRows,
                    { onStop(card.stopId) },
                    onRoute,
                )
            }
        }
    }
}

@Composable
private fun CardOnItsWay() = Column(
    Modifier.fillMaxWidth().padding(horizontal = Gutter, vertical = 20.dp).clearAndSetSemantics {},
    Arrangement.spacedBy(12.dp),
) {
    TimeOnItsWay(200.dp)
    TimeOnItsWay(120.dp)
    TimeOnItsWay(280.dp)
}
