package hk.nextbus.app.ui

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme.colorScheme
import androidx.compose.material3.MaterialTheme.typography
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import hk.nextbus.app.R
import hk.nextbus.app.SearchViewModel
import hk.nextbus.kernel.EMPTY_FILTER
import hk.nextbus.kernel.RouteFilter
import hk.nextbus.kernel.SearchChip
import hk.nextbus.kernel.SearchKeypad
import hk.nextbus.kernel.SearchList
import hk.nextbus.kernel.SearchMode
import hk.nextbus.kernel.SearchRouteRow
import hk.nextbus.kernel.SearchSource
import hk.nextbus.kernel.SearchStopRow
import hk.nextbus.kernel.SearchView
import hk.nextbus.kernel.SearchViewInput
import hk.nextbus.kernel.SearchViewOptions
import hk.nextbus.kernel.searchView
import hk.nextbus.kernel.toggleSearchChip
import hk.nextbus.tokens.NextBusTokens.Radius
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

private val FilterSaver = Saver<RouteFilter, String>({ Json.encodeToString(it) }, { Json.decodeFromString(it) })

@Composable
fun SearchScreen(
    model: SearchViewModel,
    onBack: () -> Unit,
    onStop: (poleId: String) -> Unit,
    onRoute: (RouteTap) -> Unit,
) {
    val state by model.state.collectAsStateWithLifecycle()
    var mode by rememberSaveable { mutableStateOf(SearchMode.ROUTES) }
    // One query for both modes: a rider who switches is asking the same thing another way.
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable(stateSaver = FilterSaver) { mutableStateOf(EMPTY_FILTER) }

    val locale = appLocale()
    val resources = LocalResources.current
    val index = state.index
    // Off the main thread: a stop search reads about 40,000 names.
    val view by produceState<SearchView?>(null, state, mode, query, filter, locale, resources) {
        if (index == null) return@produceState
        val input = SearchViewInput(index, mode, query, filter, state.recentRoutes, state.recentStops)
        value = withContext(Dispatchers.Default) {
            searchView(input, SearchViewOptions(locale, resources.searchLabels()))
        }
    }
    val list = rememberSaveable(mode, query, filter, saver = LazyListState.Saver) { LazyListState() }

    Column(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 4.dp, end = Gutter, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BackButton(onBack)
            Switch(
                listOf(stringResource(R.string.searchSegRoutes), stringResource(R.string.searchSegStops)),
                mode.ordinal,
                { mode = SearchMode.entries[it] },
                Modifier.weight(1f),
            )
        }
        when (mode) {
            SearchMode.ROUTES -> RouteNumber(query) { query = "" }
            SearchMode.STOPS -> StopField(query) { query = it }
        }
        val shown = view ?: return@Column
        Chips(shown.chips) { filter = toggleSearchChip(filter, it) }
        Results(
            shown, list, Modifier.weight(1f),
            onClearRecents = { model.clearRecents(mode) },
            onRoute = {
                model.opened(SearchMode.ROUTES, it.id)
                onRoute(RouteTap(it.id, null, it.operator, it.routeNo))
            },
            onStop = {
                model.opened(SearchMode.STOPS, it.id)
                onStop(it.id)
            },
        )
        if (mode == SearchMode.ROUTES) {
            Keypad(shown.keypad, { query += it }, { query = query.dropLast(1) }, { query = "" })
        }
    }
}

private val Field = Modifier.fillMaxWidth().padding(horizontal = Gutter)

@Composable
private fun FieldBox(empty: Boolean, onClear: () -> Unit, content: @Composable (Modifier) -> Unit) = Row(
    Field
        .clip(RoundedCornerShape(Radius.xl))
        .background(colorScheme.surfaceContainer)
        .heightIn(min = 56.dp)
        .padding(start = 16.dp, end = 4.dp),
    Arrangement.spacedBy(12.dp),
    Alignment.CenterVertically,
) {
    Glyph(R.drawable.ic_search, colorScheme.onSurfaceVariant)
    content(Modifier.weight(1f))
    if (!empty) {
        val label = stringResource(R.string.searchClearRecent)
        IconButton(onClear, Modifier.semantics { contentDescription = label }) {
            Glyph(R.drawable.ic_close, colorScheme.onSurfaceVariant)
        }
    }
}

/** What the keypad has typed. */
@Composable
private fun RouteNumber(query: String, onClear: () -> Unit) = FieldBox(query.isEmpty(), onClear) { modifier ->
    if (query.isEmpty()) Prompt(stringResource(R.string.searchRoutePrompt), modifier)
    else Text(query, modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = typography.headlineMedium)
}

@Composable
private fun StopField(query: String, onQuery: (String) -> Unit) = FieldBox(query.isEmpty(), { onQuery("") }) { modifier ->
    val focus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val prompt = stringResource(R.string.searchStopPlaceholder)
    // Coming back to results, the rider wants the results and not the keyboard over them.
    LaunchedEffect(Unit) { if (query.isEmpty()) focus.requestFocus() }
    BasicTextField(
        query, onQuery,
        modifier.focusRequester(focus).semantics { contentDescription = prompt },
        textStyle = typography.titleMedium.copy(color = colorScheme.onSurface),
        singleLine = true,
        cursorBrush = SolidColor(colorScheme.onSurface),
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions { focusManager.clearFocus() },
    ) { field ->
        Box(contentAlignment = Alignment.CenterStart) {
            if (query.isEmpty()) Prompt(prompt)
            field()
        }
    }
}

@Composable
private fun Prompt(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier, colorScheme.onSurfaceVariant, style = typography.bodyLarge, maxLines = 1)

@Composable
private fun Chips(chips: List<SearchChip>, onToggle: (key: String) -> Unit) = Row(
    Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = Gutter, vertical = 4.dp),
    Arrangement.spacedBy(8.dp),
) {
    chips.forEach { chip ->
        Text(
            chip.label,
            Modifier
                .minimumInteractiveComponentSize()
                .clip(RoundedCornerShape(Radius.full))
                .background(if (chip.active) colorScheme.primary else colorScheme.surfaceContainerHigh)
                .toggleable(chip.active, role = Role.Checkbox) { onToggle(chip.key) }
                .padding(horizontal = 14.dp, vertical = 7.dp),
            color = if (chip.active) colorScheme.onPrimary else colorScheme.onSurfaceVariant,
            style = typography.labelLarge,
        )
    }
}

@Composable
private fun Results(
    view: SearchView,
    state: LazyListState,
    modifier: Modifier,
    onClearRecents: () -> Unit,
    onRoute: (SearchRouteRow) -> Unit,
    onStop: (SearchStopRow) -> Unit,
) {
    if (view.source == SearchSource.NONE) {
        QuietLine(
            stringResource(R.string.searchNoResults),
            modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
        )
        return
    }
    val found = view.list
    // The keypad stands on the navigation bar; with none, the list has to clear it.
    val padding = if (found is SearchList.Routes) PaddingValues(bottom = 8.dp) else listPadding()
    LazyColumn(modifier.fillMaxWidth(), state, padding) {
        val any = when (found) {
            is SearchList.Routes -> found.routes.isNotEmpty()
            is SearchList.Stops -> found.stops.isNotEmpty()
        }
        if (view.source == SearchSource.RECENTS && any) item("recents") { RecentsHeading(onClearRecents) }
        when (found) {
            is SearchList.Routes -> itemsIndexed(found.routes, { _, route -> route.id }) { i, route ->
                RouteResult(route, i == 0, i == found.routes.lastIndex) { onRoute(route) }
            }
            is SearchList.Stops -> itemsIndexed(found.stops, { _, stop -> stop.id }) { i, stop ->
                ResultRow(i == 0, i == found.stops.lastIndex, { onStop(stop) }) {
                    StopName(stop.name, typography.bodyLarge, Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun RecentsHeading(onClear: () -> Unit) = Row(
    Modifier.fillMaxWidth().padding(start = Gutter, end = 4.dp),
    Arrangement.SpaceBetween,
    Alignment.CenterVertically,
) {
    Text(
        stringResource(R.string.searchRecent),
        Modifier.semantics { heading() },
        colorScheme.onSurfaceVariant,
        style = typography.labelLarge,
    )
    TextButton(onClear) { Text(stringResource(R.string.searchClearRecent)) }
}

@Composable
private fun ResultRow(
    first: Boolean,
    last: Boolean,
    onClick: () -> Unit,
    content: @Composable RowScope.() -> Unit,
) = Row(
    Modifier
        .grouped(first, last)
        .fillMaxWidth()
        .clickable(role = Role.Button, onClick = onClick)
        .heightIn(min = 54.dp)
        .padding(horizontal = 12.dp, vertical = 6.dp),
    Arrangement.spacedBy(12.dp),
    Alignment.CenterVertically,
    content,
)

@Composable
private fun RouteResult(route: SearchRouteRow, first: Boolean, last: Boolean, onClick: () -> Unit) =
    ResultRow(first, last, onClick) {
        // The region belongs to the number: two minibuses can both be 1.
        Column(Modifier.widthIn(min = 56.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            RouteChip(route.operator, route.routeNo, Modifier.travels(ChipKey(null, route.id)))
            route.region?.let {
                Text(it, Modifier.padding(top = 2.dp), colorScheme.onSurfaceVariant, style = typography.bodySmall)
            }
        }
        Column(Modifier.weight(1f)) {
            Text(
                route.origin,
                color = colorScheme.onSurfaceVariant,
                style = typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text("→ ${route.destination}", style = typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }

/**
 * A dimmed key means no route number goes on that way. It stays in place, so the pad never shifts under
 * the rider's thumb.
 */
@Composable
private fun Keypad(
    keypad: SearchKeypad,
    onType: (String) -> Unit,
    onBackspace: () -> Unit,
    onClear: () -> Unit,
) = Column(
    Modifier.fillMaxWidth().navigationBarsPadding().padding(top = 8.dp, bottom = 12.dp),
    Arrangement.spacedBy(6.dp),
) {
    if (keypad.letters.isNotEmpty()) {
        Row(
            Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = Gutter),
            Arrangement.spacedBy(6.dp),
        ) {
            keypad.letters.forEach { key ->
                Key(key.enabled, { onType(key.char) }, Modifier.widthIn(min = 48.dp)) { KeyText(key.char) }
            }
        }
    }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = Gutter).height(IntrinsicSize.Min),
        Arrangement.spacedBy(6.dp),
    ) {
        Column(Modifier.weight(5f), Arrangement.spacedBy(6.dp)) {
            keypad.digits.chunked(5).forEach { row ->
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp)) {
                    row.forEach { key ->
                        Key(key.enabled, { onType(key.char) }, Modifier.weight(1f)) { KeyText(key.char) }
                    }
                }
            }
        }
        val label = stringResource(R.string.keypadBackspace)
        Key(
            keypad.backspace, onBackspace,
            Modifier.weight(1f).fillMaxHeight().semantics { contentDescription = label },
            onHold = onClear,
        ) { Glyph(R.drawable.ic_backspace, colorScheme.onSurface, 24.dp) }
    }
}

@Composable
private fun KeyText(char: String) = Text(char, style = typography.titleLarge, textAlign = TextAlign.Center)

/** One key. It rounds off under the finger and springs back. */
@Composable
private fun Key(
    enabled: Boolean,
    onPress: () -> Unit,
    modifier: Modifier = Modifier,
    onHold: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val touch = remember { MutableInteractionSource() }
    val pressed by touch.collectIsPressedAsState()
    val corner by animateDpAsState(if (pressed) 26.dp else 14.dp, spring(0.5f, Spring.StiffnessMedium))
    val haptics = LocalHapticFeedback.current
    Box(
        modifier
            .alpha(if (enabled) 1f else 0.35f)
            .clip(RoundedCornerShape(corner.coerceAtLeast(0.dp)))
            .background(colorScheme.surfaceContainerHigh)
            .combinedClickable(
                touch, ripple(), enabled, role = Role.Button, onLongClick = onHold,
            ) {
                haptics.performHapticFeedback(HapticFeedbackType.KeyboardTap)
                onPress()
            }
            .heightIn(min = 52.dp)
            .padding(horizontal = 12.dp),
        Alignment.Center,
    ) { content() }
}
