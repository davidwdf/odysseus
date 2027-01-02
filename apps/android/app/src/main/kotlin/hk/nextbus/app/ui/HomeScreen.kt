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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme.colorScheme
import androidx.compose.material3.MaterialTheme.typography
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import hk.nextbus.app.HomeState
import hk.nextbus.app.HomeViewModel
import hk.nextbus.app.LocationAccess
import hk.nextbus.app.R
import hk.nextbus.app.coversRows
import hk.nextbus.kernel.HomeElsewhere
import hk.nextbus.kernel.HomeHero
import hk.nextbus.kernel.HomeInput
import hk.nextbus.kernel.LatLng
import hk.nextbus.kernel.StopCardOptions
import hk.nextbus.kernel.StopCardRow
import hk.nextbus.kernel.StopCodeSplit
import hk.nextbus.kernel.StopLite
import hk.nextbus.kernel.haversineMeters
import hk.nextbus.kernel.nearView
import hk.nextbus.kernel.snapFix
import hk.nextbus.kernel.tagView
import hk.nextbus.kernel.tagsInUse
import hk.nextbus.tokens.NextBusTokens.Radius
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/** What Home can show, besides one hashtag. No hashtag starts with a space. */
private const val NEAR = " near"
private const val SAVED = " saved"

/** Further than the list of stops around the rider reaches. */
private const val NEW_AREA_M = 800.0

@Composable
fun HomeScreen(
    model: HomeViewModel,
    hashtags: Flow<List<String>>,
    onTag: (favourite: String, tag: String) -> Unit,
    online: StateFlow<Boolean>,
    /** Every place in Hong Kong. */
    everywhere: suspend () -> List<StopLite>,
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
    val input = HomeInput(state.saved.orEmpty(), state.places, state.around.orEmpty(), at, tags, state.board)
    val view = remember(input, opts) { nearView(input, opts) }
    val everything = remember(input, opts) { tagView(input, null, opts) }
    val used = tagsInUse(tags)
    val lost = state.access == LocationAccess.NONE || !state.locationOn
    var picked by rememberSaveable { mutableStateOf<String?>(null) }
    val chosen = picked?.takeIf { it == NEAR || (everything.isNotEmpty() && (it == SAVED || it in used)) }
        // Until the rider picks: what is around them, if anything can say what that is.
        ?: if (lost && everything.isNotEmpty()) SAVED else NEAR
    val listed = remember(input, opts, chosen) {
        when (chosen) {
            NEAR -> null
            SAVED -> everything
            // Each row's own hashtags would only say again what the button does.
            else -> tagView(input, chosen, opts).map { it.copy(row = it.row.copy(tags = null)) }
        }
    }
    var held by remember { mutableStateOf<Pair<StopCardRow, StopCodeSplit>?>(null) }

    val sheet = rememberSheet()
    val list = rememberLazyListState()
    // At the top it stays at the top, whatever arrives there or moves away.
    SideEffect { if (list.firstVisibleItemIndex == 0 && list.firstVisibleItemScrollOffset == 0) list.requestScrollToItem(0) }
    LaunchedEffect(chosen) { list.scrollToItem(0) }
    val density = LocalDensity.current
    val stage = LocalStage.current
    val notice = state.times.notice(connected)
    UnderHeader({ SearchHeader(onSearch, onSettings) }) { head ->
        val pins = remember(view, everything, listed) {
            val shown = listed?.map { it.location }
            val starred = everything.map { it.location }.toSet()
            val near = view.places.map { it.location }.toSet()
            val all = view.places.map { Triple(it.stopId, it.location, it.name) } +
                everything.filter { it.location !in near }.distinctBy { it.location }.map { Triple(it.row.stopId, it.location, it.stop) }
            // Five places called the same are told apart by their codes.
            val named = all.groupingBy { it.third.label }.eachCount()
            all.map { (id, location, name) ->
                PlacePin(
                    id, location, name.code?.takeIf { named.getValue(name.label) > 1 } ?: name.label,
                    saved = location in starred, quiet = shown != null && location !in shown,
                )
            }
        }
        val stops by produceState(emptyList<StopLite>()) { value = everywhere() }
        val crowd = rememberCrowd(stops)
        val scope = rememberCoroutineScope()
        val low = sheet.detent == Detent.LOW
        // The map follows the rider to another part of town, but not at every step they walk.
        val here = state.around?.firstOrNull()?.stop?.location
        var area by remember { mutableStateOf(here) }
        LaunchedEffect(here) { if (here != null && area.let { it == null || haversineMeters(it, here) > NEW_AREA_M }) area = here }
        AimMap(
            key = "$chosen ${state.around.isNullOrEmpty()} ${pins.isNotEmpty()} $area $low",
            onTap = { tap ->
                val pin = stage.camera.placeAt(pins, tap, density)
                val bunch = if (pin == null) crowd.under(tap, stage.camera, density) else null
                when {
                    pin != null -> onStop(pin.id)
                    bunch == null -> {}
                    bunch.stops.size == 1 -> onStop(bunch.stops[0].id)
                    else -> scope.launch {
                        val camera = stage.camera
                        val view = with(density) {
                            val below = camera.size.height - sheet.at(if (low) Detent.LOW else Detent.HALF)
                            camera.framing(bunch.stops.map { LatLng(it.lat, it.lng) }, 48.dp.toPx(), head.toPx(), below)
                        }
                        if (view != null) camera.glide(view)
                    }
                }
            },
        ) { camera ->
            val places = listed?.map { it.location }?.ifEmpty { null }
                ?: state.around?.map { it.stop.location }?.ifEmpty { null }?.plus(listOfNotNull(at))
                ?: everything.map { it.location }
            with(density) {
                camera.framing(
                    places, 52.dp.toPx(), head.toPx(),
                    camera.size.height - sheet.at(if (low) Detent.LOW else Detent.HALF),
                )
            }
        }
        Box(Modifier.fillMaxSize()) {
            CrowdDots(crowd, remember(pins) { pins.mapTo(HashSet()) { it.at } })
            PlacePins(pins)
            MapSheet(sheet, head) {
                if (everything.isNotEmpty()) Views(used, chosen) { picked = it }
                Notice(notice)
                LazyColumn(Modifier.fillMaxSize(), list, sheetPadding(sheet)) {
                    if (listed != null) {
                        if (listed.isEmpty()) item("none") { QuietLine(stringResource(R.string.tagNone)) }
                        else item("top") { Spacer(Modifier.height(10.dp)) }
                        itemsIndexed(listed, { _, it -> "${it.row.favourite}" }) { i, it ->
                            Column(slides()) {
                                SavedLine(
                                    it.row, it.stop, state.times.board.silence(listOf(it.row.stopId)),
                                    i == 0, i == listed.lastIndex, onRoute, { held = it.row to it.stop },
                                )
                            }
                        }
                        if (tags.isEmpty()) item("hint") { QuietLine(stringResource(R.string.tagHint), Modifier.padding(top = 8.dp)) }
                        return@LazyColumn
                    }
                    if (lost) {
                        item("location") { Location(state, model::recheckAccess) }
                        return@LazyColumn
                    }
                    if (state.fix != null) {
                        if (approximate) item("precise") { UsePrecise(model::recheckAccess) }
                        else if (state.fix?.remembered == true) item("remembered") { QuietLine(stringResource(R.string.lastKnownLocation)) }
                    }
                    view.hero?.let { hero ->
                        item("hero") {
                            Column(slides()) { NextBus(hero, onRoute) { held = hero.row to hero.stop } }
                        }
                    }
                    itemsIndexed(view.places, { _, it -> it.stopId }) { i, card ->
                        Column(slides()) {
                            val poles = if (card.stopId == state.board?.stop?.id) state.board!!.stop.poleIds else card.rows.map { it.stopId }
                            PlaceCard(
                                card,
                                state.times.board.silence(poles),
                                notice.coversRows,
                                { onStop(card.stopId) },
                                onRoute,
                                { held = it to card.name },
                            )
                            val far = view.elsewhere
                            // Under the nearest place, where it is found without scrolling past all the others.
                            if (i == 0 && far != null) Elsewhere(far) { picked = SAVED }
                        }
                    }
                    item("location") { Location(state, model::recheckAccess) }
                    if (state.saved?.isEmpty() == true && view.places.isNotEmpty()) {
                        item("nothing saved") { QuietLine(stringResource(R.string.homeNothingSavedYet), Modifier.padding(top = 12.dp)) }
                    }
                }
            }
            MapFoot(sheet) { with(density) { head.toPx() } }
        }
    }
    held?.let { (row, stop) ->
        val favourite = row.favourite ?: return@let
        TagSheet(row.operator, row.routeNo, row.headline, stop, tags, favourite, { onTag(favourite, it) }) { held = null }
    }
}

/** It looks like the field it turns into, and the settings keep out of it. */
@Composable
private fun SearchHeader(onSearch: () -> Unit, onSettings: () -> Unit) = Box {
    ClockShade()
    Row(
        HeaderRow.statusBarsPadding().padding(horizontal = 4.dp),
        Arrangement.spacedBy(8.dp),
        Alignment.CenterVertically,
    ) {
        Row(
            Modifier
                .weight(1f)
                .searchBar()
                .floating(CircleShape, colorScheme.surfaceBright)
                .clip(CircleShape)
                .clickable(role = Role.Button, onClick = onSearch)
                .heightIn(min = 56.dp)
                .padding(horizontal = 20.dp),
            Arrangement.spacedBy(14.dp),
            Alignment.CenterVertically,
        ) {
            Glyph(R.drawable.ic_search, colorScheme.primary, 22.dp)
            Text(stringResource(R.string.searchBar), color = colorScheme.onSurfaceVariant, style = typography.bodyLarge, maxLines = 1)
        }
        val settings = stringResource(R.string.tabSettings)
        Box(Modifier.floating(CircleShape, colorScheme.surfaceBright)) {
            IconButton(onSettings, Modifier.size(56.dp).semantics { contentDescription = settings }) {
                Glyph(R.drawable.ic_settings, colorScheme.onSurface, 22.dp)
            }
        }
    }
}

/** Opaque, because one card slides past another as its times arrive. */
@Composable
private fun LazyItemScope.slides() =
    Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null).background(colorScheme.background)

/** Around the rider, everything they saved, or one hashtag of theirs. */
@Composable
private fun Views(tags: List<String>, chosen: String, onChoose: (String) -> Unit) = Row(
    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = Gutter).selectableGroup(),
    Arrangement.spacedBy(8.dp),
) {
    Pill(stringResource(R.string.homeNearYou), chosen == NEAR, Role.RadioButton) { onChoose(NEAR) }
    Pill(stringResource(R.string.homeSaved), chosen == SAVED, Role.RadioButton) { onChoose(SAVED) }
    tags.forEach { tag -> Pill("#$tag", tag == chosen, Role.RadioButton) { onChoose(tag) } }
}

/** The rider's next bus, large enough to read on the way out of the door. */
@Composable
private fun NextBus(hero: HomeHero, onRoute: (RouteTap) -> Unit, onHold: () -> Unit) {
    val row = hero.row
    val ink = colorScheme.onPrimaryContainer
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = Gutter)
            .padding(top = 12.dp, bottom = 6.dp)
            .clip(RoundedCornerShape(28.dp))
            .background(colorScheme.primaryContainer)
            .combinedClickable(
                role = Role.Button, onLongClickLabel = stringResource(R.string.tagEdit), onLongClick = onHold,
            ) { onRoute(RouteTap(row.routeId, row.stopId, row.operator, row.routeNo)) }
            .semantics(mergeDescendants = true) {}
            .padding(horizontal = 20.dp, vertical = 16.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            RouteChip(row.operator, row.routeNo, Modifier.travels(ChipKey(row.stopId, row.routeId)))
            row.headline?.let { Text(it, color = ink, style = typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis) }
        }
        FlowRow(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, itemVerticalAlignment = Alignment.CenterVertically) {
            EtaText(row.label, row.urgency, typography.headlineMedium.copy(fontSize = 60.sp, lineHeight = 66.sp), ink = ink)
            val now = hero.leaveInMin == null
            Text(
                hero.leaveInMin?.let { stringResource(R.string.homeLeaveIn, "$it") }
                    ?: stringResource(R.string.homeLeaveNow).replaceFirstChar(Char::uppercase),
                Modifier
                    .clip(RoundedCornerShape(Radius.full))
                    .background(if (now) colorScheme.primary else colorScheme.surface.copy(alpha = 0.6f))
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                color = if (now) colorScheme.onPrimary else colorScheme.onSurface,
                style = typography.labelLarge.copy(fontWeight = FontWeight.Bold),
            )
        }
        val where = listOfNotNull(hero.stop.label, hero.walk, row.remark?.text)
        Text(where.joinToString(" · "), color = ink, style = typography.bodyMedium)
        row.tags?.let { tags -> Text(tags.joinToString("  ") { "#$it" }, color = ink, style = typography.bodySmall) }
    }
}

/** What the rider saved in other parts of town. */
@Composable
private fun Elsewhere(far: HomeElsewhere, onClick: () -> Unit) = Row(
    Modifier
        .padding(top = 6.dp, bottom = 4.dp)
        .grouped(first = true, last = true)
        .fillMaxWidth()
        .clickable(role = Role.Button, onClick = onClick)
        .heightIn(min = 48.dp)
        .padding(horizontal = 16.dp),
    Arrangement.spacedBy(10.dp),
    Alignment.CenterVertically,
) {
    Text(
        pluralStringResource(R.plurals.homeElsewhere, far.count, far.count),
        Modifier.weight(1f), style = typography.labelLarge,
    )
    Text(far.caption, color = colorScheme.onSurfaceVariant, style = typography.bodySmall)
    Glyph(R.drawable.ic_chevron, colorScheme.onSurfaceVariant)
}

/** Android gives an approximate position until the rider says otherwise. */
@Composable
private fun UsePrecise(onAnswer: () -> Unit) {
    val ask = rememberLauncherForActivityResult(RequestMultiplePermissions()) { onAnswer() }
    Row(Modifier.fillMaxWidth().padding(start = Gutter, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            stringResource(R.string.approximateLocation), Modifier.weight(1f),
            color = colorScheme.onSurfaceVariant, style = typography.bodyMedium,
        )
        TextButton({ ask.launch(arrayOf(ACCESS_FINE_LOCATION, ACCESS_COARSE_LOCATION)) }) {
            Text(stringResource(R.string.usePreciseLocation))
        }
    }
}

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

        state.around.isEmpty() -> QuietLine(stringResource(R.string.nearbyNone))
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
