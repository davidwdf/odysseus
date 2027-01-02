package hk.nextbus.app.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme.colorScheme
import androidx.compose.material3.MaterialTheme.typography
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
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
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import hk.nextbus.app.R
import hk.nextbus.app.SearchViewModel
import hk.nextbus.kernel.EMPTY_FILTER
import hk.nextbus.kernel.KeypadKey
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
import hk.nextbus.tokens.NextBusTokens.Motion
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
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
    val room = LocalRoom.current
    val beside = room.panel != null || room.short
    // It comes up once the page is there, as a keyboard would, and gives its room to results being read.
    var typing by rememberSaveable { mutableStateOf(false) }
    var begun by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (!begun) delay(Motion.base.toLong())
        if (!begun) typing = true
        begun = true
    }
    LaunchedEffect(list) {
        list.interactionSource.interactions.collect {
            if (it is DragInteraction.Start && (list.canScrollForward || list.canScrollBackward)) typing = false
        }
    }
    fun type(next: String) {
        query = next
        typing = true
    }

    val field = @Composable { modifier: Modifier ->
        when (mode) {
            SearchMode.ROUTES -> RouteNumber(query, typing || beside, modifier, { typing = true }) { type("") }
            SearchMode.STOPS -> StopField(query, modifier) { query = it }
        }
    }
    val switch = @Composable { modifier: Modifier ->
        Switch(
            listOf(stringResource(R.string.searchSegRoutes), stringResource(R.string.searchSegStops)),
            mode.ordinal,
            {
                mode = SearchMode.entries[it]
                typing = true
            },
            modifier,
            glyphs = listOf(R.drawable.ic_route, R.drawable.ic_stop),
            bare = room.short,
        )
    }
    val results = @Composable { modifier: Modifier ->
        view?.let { shown ->
            Column(modifier) {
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
            }
        }
    }
    val keypad = @Composable { modifier: Modifier ->
        view?.keypad?.let { Keypad(it, modifier, { key -> type(query + key) }, { type(query.dropLast(1)) }, { type("") }) }
    }

    if (beside) {
        // The keys are under the rider's right thumb, with what they have typed above them.
        val right = if (room.panel != null) Modifier.width(room.panel) else Modifier.fillMaxWidth(0.5f)
        Column(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
            Row(Modifier.padding(top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f).padding(start = 4.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    BackButton(onBack)
                    switch(Modifier.weight(1f))
                }
                Box(right) { field(Modifier.padding(start = 4.dp, end = 12.dp)) }
            }
            if (mode == SearchMode.ROUTES) {
                Row(Modifier.weight(1f)) {
                    results(Modifier.weight(1f).fillMaxHeight())
                    Box(right.fillMaxHeight(), Alignment.BottomCenter) { keypad(if (room.short) Modifier.fillMaxHeight() else Modifier) }
                }
            } else {
                results(Modifier.weight(1f))
            }
        }
        return
    }
    Column(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
        Row(
            Modifier.padding(start = 4.dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BackButton(onBack)
            field(Modifier.weight(1f))
        }
        switch(Modifier.fillMaxWidth().padding(horizontal = Gutter).padding(bottom = 4.dp))
        results(Modifier.weight(1f))
        AnimatedVisibility(
            typing && mode == SearchMode.ROUTES && view != null,
            enter = expandVertically(spring(0.85f, Spring.StiffnessMediumLow), Alignment.Top),
            exit = shrinkVertically(tween(Motion.base), Alignment.Top),
        ) { keypad(Modifier) }
    }
}

/** [lit] is while it is being typed into. */
@Composable
private fun FieldBox(
    empty: Boolean,
    lit: Boolean,
    modifier: Modifier,
    onClear: () -> Unit,
    content: @Composable (Modifier) -> Unit,
) {
    val edge by animateColorAsState(if (lit) colorScheme.primary else Color.Transparent, tween(Motion.base))
    val short = LocalRoom.current.short
    Row(
        modifier
            .searchBar()
            .clip(CircleShape)
            .background(colorScheme.surfaceContainerHigh)
            .border(2.dp, edge, CircleShape)
            .fillMaxWidth()
            .height(if (short) 48.dp else 56.dp)
            .padding(start = if (short) 12.dp else 20.dp, end = 4.dp),
        Arrangement.spacedBy(if (short) 8.dp else 14.dp),
        Alignment.CenterVertically,
    ) {
        Glyph(R.drawable.ic_search, if (lit) colorScheme.primary else colorScheme.onSurfaceVariant, 22.dp)
        content(Modifier.weight(1f))
        if (!empty) {
            val label = stringResource(R.string.searchClearRecent)
            IconButton(onClear, Modifier.semantics { contentDescription = label }) {
                Glyph(R.drawable.ic_close, colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** What the keypad has typed. A tap brings the keypad back. */
@Composable
private fun RouteNumber(query: String, lit: Boolean, modifier: Modifier, onTap: () -> Unit, onClear: () -> Unit) =
    FieldBox(query.isEmpty(), lit, modifier.clip(CircleShape).clickable(onClick = onTap), onClear) { inside ->
        Row(inside, verticalAlignment = Alignment.CenterVertically) {
            if (query.isNotEmpty()) {
                Text(query, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = typography.headlineSmall)
            }
            Cursor(lit)
            if (query.isEmpty()) Prompt(stringResource(R.string.searchRoutePrompt))
        }
    }

/** It blinks as the one in a text field does. */
@Composable
private fun Cursor(on: Boolean) {
    val blink = rememberInfiniteTransition()
    val seen by blink.animateFloat(
        1f, 0f,
        infiniteRepeatable(
            keyframes {
                durationMillis = 1000
                1f at 0
                1f at 499
                0f at 500
                0f at 999
            },
        ),
    )
    val ink = colorScheme.primary
    Spacer(Modifier.padding(horizontal = 2.dp).size(2.dp, 26.dp).drawBehind { if (on) drawRect(ink, alpha = seen) })
}

@Composable
private fun StopField(query: String, modifier: Modifier, onQuery: (String) -> Unit) {
    var lit by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val prompt = stringResource(R.string.searchStopPlaceholder)
    // Coming back to results, the rider wants the results and not the keyboard over them.
    LaunchedEffect(Unit) { if (query.isEmpty()) focus.requestFocus() }
    FieldBox(query.isEmpty(), lit, modifier, { onQuery("") }) { inside ->
        BasicTextField(
            query, onQuery,
            inside.onFocusChanged { lit = it.isFocused }.focusRequester(focus).semantics { contentDescription = prompt },
            textStyle = typography.titleMedium.copy(color = colorScheme.onSurface),
            singleLine = true,
            cursorBrush = SolidColor(colorScheme.primary),
            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions { focusManager.clearFocus() },
        ) { field ->
            Box(contentAlignment = Alignment.CenterStart) {
                if (query.isEmpty()) Prompt(prompt)
                field()
            }
        }
    }
}

@Composable
private fun Prompt(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier, colorScheme.onSurfaceVariant, style = typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)

@Composable
private fun Chips(chips: List<SearchChip>, onToggle: (key: String) -> Unit) = Row(
    Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = Gutter, vertical = 4.dp),
    Arrangement.spacedBy(8.dp),
) {
    chips.forEach { chip ->
        Pill(chip.label, chip.active) { onToggle(chip.key) }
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
    LazyColumn(modifier.fillMaxWidth(), state, listPadding(8.dp)) {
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
        val chip = @Composable { RouteChip(route.operator, route.routeNo, Modifier.travels(ChipKey(null, route.id))) }
        // The region belongs to the number: two minibuses can both be 1.
        val region = @Composable {
            route.region?.let { Text(it, color = colorScheme.onSurfaceVariant, style = typography.bodySmall, maxLines = 1) }
        }
        val name = @Composable { style: TextStyle ->
            Text(route.destination, style = style, maxLines = 2, overflow = TextOverflow.Ellipsis)
            route.origin?.let {
                Text(stringResource(R.string.searchFrom, it), color = colorScheme.onSurfaceVariant, style = typography.bodySmall)
            }
        }
        // Beside the keys on a small screen there is no room for a name beside its number.
        if (LocalRoom.current.short) {
            Column(Modifier.padding(vertical = 2.dp), Arrangement.spacedBy(3.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    chip()
                    if (route.circular == true) Towards(true)
                    region()
                }
                name(typography.bodyMedium)
            }
            return@ResultRow
        }
        Column(Modifier.widthIn(min = 56.dp), Arrangement.spacedBy(2.dp), Alignment.CenterHorizontally) {
            chip()
            region()
        }
        Towards(route.circular == true)
        Column(Modifier.weight(1f)) { name(typography.bodyLarge) }
    }

/** How many keys stand one above another. */
private const val ROWS = 4

/**
 * A dimmed key means no route number goes on that way. The digits stay in place, so the pad never shifts under the
 * rider's thumb. No number has more than twelve letters that can follow, so they all fit, and the fewer the larger.
 */
@Composable
private fun Keypad(
    keypad: SearchKeypad,
    modifier: Modifier,
    onType: (String) -> Unit,
    onBackspace: () -> Unit,
    onClear: () -> Unit,
) {
    val room = LocalRoom.current
    val gap = Arrangement.spacedBy(6.dp)
    val digits = @Composable { inside: Modifier ->
        Column(inside, gap) {
            (keypad.digits.dropLast(1).chunked(3) + listOf(listOf(null, keypad.digits.last(), null))).forEach { row ->
                Row(Modifier.fillMaxWidth().weight(1f), gap) {
                    row.forEachIndexed { i, key ->
                        val cell = Modifier.weight(1f).fillMaxHeight()
                        when {
                            key != null -> Key(key.enabled, { onType(key.char) }, cell) { KeyText(key.char) }
                            i == 0 -> Spacer(cell)
                            else -> {
                                val label = stringResource(R.string.keypadBackspace)
                                Key(
                                    keypad.backspace, onBackspace, cell.semantics { contentDescription = label },
                                    onHold = onClear,
                                ) { Glyph(R.drawable.ic_backspace, colorScheme.onSurface, 24.dp) }
                            }
                        }
                    }
                }
            }
        }
    }
    val letter = @Composable { key: KeypadKey, inside: Modifier ->
        Key(key.enabled, { onType(key.char) }, inside, ground = colorScheme.secondaryContainer) {
            KeyText(key.char, colorScheme.onSecondaryContainer)
        }
    }
    if (room.short) {
        // Across the top: there is no width for them beside the digits.
        Column(modifier.navigationBarsPadding().padding(start = 4.dp, end = 12.dp, bottom = 8.dp), gap) {
            Box(Modifier.fillMaxWidth().weight(1f)) {
                LazyRow(Modifier.fillMaxSize(), horizontalArrangement = gap) {
                    val fits = keypad.letters.size.coerceIn(1, 4)
                    items(keypad.letters, { it.char }) { letter(it, Modifier.fillParentMaxWidth(1f / fits).padding(end = 1.dp).fillMaxHeight()) }
                }
            }
            digits(Modifier.fillMaxWidth().weight(ROWS.toFloat()))
        }
        return
    }
    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
            .background(colorScheme.surfaceContainerLow)
            .navigationBarsPadding()
            .padding(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 10.dp)
            .height(if (room.panel != null) 290.dp else 244.dp),
        Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(0.38f).fillMaxHeight(), Arrangement.spacedBy(6.dp, Alignment.Bottom)) {
            val columns = (keypad.letters.size + ROWS - 1) / ROWS
            val rows = keypad.letters.chunked(columns.coerceAtLeast(1))
            // One letter does not need a key as tall as the pad.
            if (rows.size == 1) Spacer(Modifier.weight(1f))
            rows.forEach { row ->
                Row(Modifier.fillMaxWidth().weight(1f), gap) {
                    row.forEach { letter(it, Modifier.weight(1f).fillMaxHeight()) }
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
        digits(Modifier.weight(0.62f).fillMaxHeight())
    }
}

@Composable
private fun KeyText(char: String, ink: Color = colorScheme.onSurface) =
    Text(char, color = ink, style = typography.titleLarge, textAlign = TextAlign.Center)

/** One key. It rounds off under the finger and springs back. */
@Composable
private fun Key(
    enabled: Boolean,
    onPress: () -> Unit,
    modifier: Modifier = Modifier,
    onHold: (() -> Unit)? = null,
    ground: Color = colorScheme.surfaceContainerHighest,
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
            .background(ground)
            .combinedClickable(
                touch, ripple(), enabled, role = Role.Button, onLongClick = onHold,
            ) {
                haptics.performHapticFeedback(HapticFeedbackType.KeyboardTap)
                onPress()
            },
        Alignment.Center,
    ) { content() }
}
