package hk.nextbus.app.ui

import android.Manifest.permission.ACCESS_COARSE_LOCATION
import android.Manifest.permission.ACCESS_FINE_LOCATION
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.MaterialTheme.colorScheme
import androidx.compose.material3.MaterialTheme.typography
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import hk.nextbus.app.HomeState
import hk.nextbus.app.HomeViewModel
import hk.nextbus.app.LocationAccess
import hk.nextbus.app.R
import hk.nextbus.app.coversRows
import hk.nextbus.kernel.HomeCard
import hk.nextbus.kernel.HomeInput
import hk.nextbus.kernel.StopCardOptions
import hk.nextbus.kernel.StopCardRow
import hk.nextbus.kernel.StopCodeSplit
import hk.nextbus.kernel.haversineMeters
import hk.nextbus.kernel.homeView
import hk.nextbus.kernel.snapFix
import hk.nextbus.kernel.tagView
import hk.nextbus.kernel.tagsInUse
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/** What the search button covers at the end of the list. */
private val SearchRoom = 88.dp

/** With this many saved and no hashtag yet, there is something to sort. */
private const val WORTH_TAGGING = 3

/** Further than the list of stops around the rider reaches. */
private const val NEW_AREA_M = 800.0

@Composable
fun HomeScreen(
    model: HomeViewModel,
    hashtags: Flow<List<String>>,
    onTag: (favourite: String, tag: String) -> Unit,
    online: StateFlow<Boolean>,
    onSearch: () -> Unit,
    onSettings: () -> Unit,
    onStop: (poleId: String) -> Unit,
    onRoute: (RouteTap) -> Unit,
) {
    val state by model.state.collectAsStateWithLifecycle()
    val tags by hashtags.collectAsStateWithLifecycle(emptyList())
    val connected by online.collectAsStateWithLifecycle()
    LifecycleResumeEffect(Unit) {
        model.recheckAccess()
        onPauseOrDispose {}
    }
    val approximate = state.access == LocationAccess.APPROXIMATE
    // Android blurs an approximate position by a kilometre or two: a distance from it would be invented.
    val at = state.fix?.takeUnless { approximate }?.let { snapFix(it.at) }
    val opts = StopCardOptions(appLocale(), state.times.board.now)
    val input = HomeInput(state.saved.orEmpty(), state.places, state.around.orEmpty(), at, tags)
    val view = remember(input, opts) { homeView(input, opts) }
    val used = tagsInUse(tags)
    var picked by rememberSaveable { mutableStateOf<String?>(null) }
    val tag = picked?.takeIf { it in used }
    val tagged = remember(input, opts, tag) { tag?.let { tagView(input, it, opts) } }
    var held by remember { mutableStateOf<Pair<StopCardRow, StopCodeSplit>?>(null) }

    val sheet = rememberSheet()
    val list = rememberLazyListState()
    // At the top it stays at the top, whatever arrives there or moves away.
    SideEffect { if (list.firstVisibleItemIndex == 0 && list.firstVisibleItemScrollOffset == 0) list.requestScrollToItem(0) }
    LaunchedEffect(tag) { list.scrollToItem(0) }
    val density = LocalDensity.current
    val stage = LocalStage.current
    val notice = state.times.notice(connected)
    UnderHeader({
        val label = stringResource(R.string.tabSettings)
        FloatingHeader(null, Triple(R.drawable.ic_settings, label, onSettings)) {
            Glyph(R.drawable.ic_pin, colorScheme.primary, 20.dp)
            Column(Modifier.semantics(mergeDescendants = true) { heading() }) {
                Text(
                    view.anchor?.let { stringResource(R.string.homeNear, it.label) } ?: stringResource(R.string.homeTitle),
                    style = typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                val doubt = when {
                    state.fix == null -> null
                    approximate -> R.string.approximateLocation
                    state.fix?.remembered == true -> R.string.lastKnownLocation
                    else -> null
                }
                if (doubt != null) Text(stringResource(doubt), color = colorScheme.onSurfaceVariant, style = typography.bodySmall)
            }
        }
    }) { head ->
        val mine = view.catch + view.saved
        val pins = remember(view, tagged) {
            val chosen = tagged?.map { it.location }
            val all = mine.map { it to true } + view.nearby.map { it to false }
            // Five places called the same are told apart by their codes.
            val named = all.groupingBy { it.first.name.label }.eachCount()
            all.map { (card, saved) ->
                val name = card.name.code?.takeIf { named.getValue(card.name.label) > 1 } ?: card.name.label
                PlacePin(card.stopId, card.location, name, saved, chosen != null && card.location !in chosen)
            }
        }
        val low = sheet.detent == Detent.LOW
        // The map follows the rider to another part of town, but not at every step they walk.
        val here = state.around?.firstOrNull()?.stop?.location
        var area by remember { mutableStateOf(here) }
        LaunchedEffect(here) { if (here != null && area.let { it == null || haversineMeters(it, here) > NEW_AREA_M }) area = here }
        AimMap(
            key = "$tag ${view.nearby.isNotEmpty()} ${pins.isNotEmpty()} $area $low",
            onTap = { tap -> stage.camera.placeAt(pins, tap, density)?.let { onStop(it.id) } },
        ) { camera ->
            val places = tagged?.map { it.location }?.ifEmpty { null }
                ?: (view.nearby.map { it.location } + listOfNotNull(at)).takeIf { view.nearby.isNotEmpty() }
                ?: mine.map { it.location }
            with(density) {
                camera.framing(
                    places, 52.dp.toPx(), head.toPx(),
                    camera.size.height - sheet.at(if (low) Detent.LOW else Detent.HALF),
                )
            }
        }
        Box(Modifier.fillMaxSize()) {
            PlacePins(pins)
            MapSheet(sheet, head) {
                if (used.isNotEmpty()) TagFilter(used, tag) { picked = it }
                Notice(notice)
                LazyColumn(Modifier.fillMaxSize(), list, sheetPadding(sheet, SearchRoom)) {
                    if (tagged != null) {
                        if (tagged.isEmpty()) item("none") { QuietLine(stringResource(R.string.tagNone)) }
                        else item("top") { Spacer(Modifier.height(8.dp)) }
                        itemsIndexed(tagged, { _, it -> "${it.row.favourite}" }) { i, it ->
                            Column(slides()) {
                                SavedLine(
                                    it.row, it.stop, state.times.board.silence(listOf(it.row.stopId)),
                                    i == 0, i == tagged.lastIndex, onRoute, { held = it.row to it.stop },
                                )
                            }
                        }
                        return@LazyColumn
                    }
                    fun section(title: Int, cards: List<HomeCard>) {
                        if (cards.isEmpty()) return
                        item(title) { SectionTitle(stringResource(title)) }
                        items(cards, { it.stopId }) { card ->
                            Column(slides()) {
                                PlaceCard(
                                    card,
                                    // Only the saved poles are asked, so only they can keep a card waiting.
                                    state.times.board.silence(card.rows.map { it.stopId }),
                                    notice.coversRows,
                                    { onStop(card.stopId) },
                                    onRoute,
                                    { held = it to card.name },
                                )
                            }
                        }
                    }
                    section(R.string.homeCatchIt, view.catch)
                    section(R.string.homeSaved, view.saved)
                    if (tags.isEmpty() && mine.sumOf { it.rows.size } >= WORTH_TAGGING) {
                        item("hint") { QuietLine(stringResource(R.string.tagHint)) }
                    }
                    item("location") { Location(state, model::recheckAccess) }
                    section(R.string.homeAround, view.nearby)
                    if (state.saved?.isEmpty() == true && view.nearby.isNotEmpty()) {
                        item("nothing saved") { QuietLine(stringResource(R.string.homeNothingSavedYet), Modifier.padding(top = 12.dp)) }
                    }
                }
            }
            MapFoot(sheet) { with(density) { head.toPx() } }
            val search = stringResource(R.string.tabSearch)
            FloatingActionButton(
                onSearch,
                Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(Gutter).semantics { contentDescription = search },
            ) { Glyph(R.drawable.ic_search, colorScheme.onPrimaryContainer, 24.dp) }
        }
    }
    held?.let { (row, stop) ->
        val favourite = row.favourite ?: return@let
        TagSheet(row, stop, tags, favourite, { onTag(favourite, it) }) { held = null }
    }
}

/** Opaque, because one card slides past another as its times arrive. */
@Composable
private fun LazyItemScope.slides() =
    Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null).background(colorScheme.background)

/** What stands between the rider and the stops around them, if anything does. */
@Composable
private fun Location(state: HomeState, onAnswer: () -> Unit) {
    val activity = LocalActivity.current
    var refused by rememberSaveable { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(RequestMultiplePermissions()) { answers ->
        refused = answers.values.none { it }
        onAnswer()
    }
    val request = { ask.launch(arrayOf(ACCESS_FINE_LOCATION, ACCESS_COARSE_LOCATION)) }
    when {
        state.access == LocationAccess.NONE && !refused -> Ask(R.string.nearbyPrimeTitle, R.string.nearbyPrimeBody) {
            Button(request) { Text(stringResource(R.string.enableLocation)) }
        }

        state.access == LocationAccess.NONE -> Ask(R.string.locationDenied, R.string.locationDeniedHelp) {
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

        !state.locationOn -> Ask(R.string.locationOff, R.string.locationOffHelp) {
            Button({ activity?.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)) }) {
                Text(stringResource(R.string.openSettings))
            }
        }

        // An old position with nothing around it says nothing about where the rider is now.
        state.around == null || (state.around.isEmpty() && state.fix?.remembered == true) -> Column {
            QuietLine(stringResource(R.string.locating), Modifier.padding(top = 12.dp))
            repeat(3) { CardOnItsWay() }
        }

        else -> Column {
            if (state.access == LocationAccess.APPROXIMATE) {
                TextButton(request, Modifier.padding(horizontal = 4.dp)) { Text(stringResource(R.string.usePreciseLocation)) }
            }
            if (state.around.isEmpty()) QuietLine(stringResource(R.string.nearbyNone))
        }
    }
}

@Composable
private fun Ask(title: Int, body: Int, action: @Composable () -> Unit) = Column(
    Modifier.padding(horizontal = Gutter).padding(top = 16.dp, bottom = 8.dp).grouped(first = true, last = true, inset = 0.dp)
        .fillMaxWidth().padding(20.dp),
) {
    Text(stringResource(title), style = typography.titleMedium)
    Text(
        stringResource(body),
        Modifier.padding(top = 4.dp, bottom = 14.dp),
        color = colorScheme.onSurfaceVariant,
        style = typography.bodyMedium,
    )
    action()
}

@Composable
private fun CardOnItsWay() = Column(
    Modifier.fillMaxWidth().padding(horizontal = Gutter, vertical = 16.dp).clearAndSetSemantics {},
    Arrangement.spacedBy(12.dp),
) {
    TimeOnItsWay(200.dp)
    TimeOnItsWay(280.dp)
}
