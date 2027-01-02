// What a rider can do at a stop on a route, and the sheets that open behind its facts.
package hk.nextbus.app.ui

import android.Manifest
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme.colorScheme
import androidx.compose.material3.MaterialTheme.typography
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import hk.nextbus.app.R
import hk.nextbus.kernel.ConcessionClass
import hk.nextbus.kernel.ConcessionRule
import hk.nextbus.kernel.FareRider
import hk.nextbus.kernel.RouteDetailView
import hk.nextbus.kernel.RouteFactKey
import hk.nextbus.kernel.RouteFactSheetOptions
import hk.nextbus.kernel.RouteFactSheetView
import hk.nextbus.kernel.RouteJourneyHeader
import hk.nextbus.kernel.RouteServiceInfo
import hk.nextbus.kernel.RouteStatKind
import hk.nextbus.kernel.RouteStopRowView
import hk.nextbus.kernel.routeFactSheet
import hk.nextbus.kernel.stopFares
import hk.nextbus.tokens.NextBusTokens.Motion
import hk.nextbus.tokens.NextBusTokens.Radius
import kotlinx.coroutines.launch

/** [content] gets a `close` that slides the sheet away before doing what was asked. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Sheet(onClose: () -> Unit, content: @Composable ColumnScope.(close: (() -> Unit) -> Unit) -> Unit) {
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    ModalBottomSheet(
        onDismissRequest = onClose,
        sheetState = state,
        shape = RoundedCornerShape(topStart = Radius.sheet, topEnd = Radius.sheet),
    ) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 12.dp)) {
            content { then ->
                scope.launch { state.hide() }.invokeOnCompletion {
                    onClose()
                    then()
                }
            }
        }
    }
}

/** What a rider can do at a stop on this route. */
class StopActions(
    /** The hashtags on it, if it is saved. */
    val tags: List<String>,
    val watching: Boolean,
    val onFavourite: () -> Unit,
    val onTags: () -> Unit,
    val onWatch: () -> Unit,
    /** Everything about the stop, in a sheet. */
    val onMore: () -> Unit,
)

/** A watch is a notification, so a rider who has said no to those is asked again in the phone's settings. */
class WatchAsk(val refused: Boolean, val toggle: () -> Unit, val openSettings: () -> Unit)

@Composable
fun rememberWatchAsk(watching: Boolean, onToggle: () -> Unit): WatchAsk {
    val context = LocalContext.current
    var refused by rememberSaveable { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) onToggle() else refused = true
    }
    val allowed = { NotificationManagerCompat.from(context).areNotificationsEnabled() }
    LifecycleResumeEffect(Unit) {
        if (allowed()) refused = false
        onPauseOrDispose {}
    }
    return WatchAsk(
        refused && !watching,
        toggle = {
            when {
                watching || allowed() -> onToggle()
                Build.VERSION.SDK_INT >= 33 -> ask.launch(Manifest.permission.POST_NOTIFICATIONS)
                else -> refused = true
            }
        },
        openSettings = {
            context.startActivity(
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
            )
        },
    )
}

/** Beside the times: a star, which opens the hashtags when it is held, and a bell. */
@Composable
fun StopTools(saved: Boolean, actions: StopActions, ask: WatchAsk) = Row {
    Tool(
        if (saved) R.drawable.ic_star_filled else R.drawable.ic_star, saved,
        stringResource(if (saved) R.string.saved else R.string.save), actions.onFavourite,
        onHold = {
            if (!saved) actions.onFavourite()
            actions.onTags()
        },
    )
    Tool(R.drawable.ic_watch, actions.watching, stringResource(if (actions.watching) R.string.watching else R.string.watch), ask.toggle)
}

@Composable
private fun Tool(@DrawableRes glyph: Int, on: Boolean, label: String, onClick: () -> Unit, onHold: (() -> Unit)? = null) = Box(
    Modifier
        .minimumInteractiveComponentSize()
        .size(40.dp)
        .clip(CircleShape)
        .background(if (on) colorScheme.primary else colorScheme.surface)
        .combinedClickable(
            role = Role.Checkbox,
            onLongClickLabel = onHold?.let { stringResource(R.string.tagEdit) },
            onLongClick = onHold,
            onClick = onClick,
        )
        .semantics {
            contentDescription = label
            toggleableState = ToggleableState(on)
        },
    Alignment.Center,
) { Glyph(glyph, if (on) colorScheme.onPrimary else colorScheme.onSurfaceVariant) }

/** Everything about one stop on this route, and everything to do there. */
@Composable
fun StopSheet(
    row: RouteStopRowView,
    header: RouteJourneyHeader,
    actions: StopActions,
    /** The rider's hashtags, and the saved route these would be for. */
    tags: List<String>,
    favourite: String,
    onTag: (String) -> Unit,
    onStop: () -> Unit,
    onClose: () -> Unit,
    times: @Composable () -> Unit,
) = Sheet(onClose) { close ->
    Column(Modifier.padding(horizontal = 20.dp), Arrangement.spacedBy(8.dp)) {
        Column(Modifier.padding(start = 4.dp, bottom = 8.dp), Arrangement.spacedBy(8.dp)) {
            StopName(row.name, typography.titleLarge, Modifier.semantics { heading() })
            Row(Modifier, Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                RouteChip(header.operator, header.routeNo, small = true)
                Towards(header.circular)
                Text(header.destination, color = colorScheme.onSurfaceVariant, style = typography.bodyLarge)
            }
        }
        Box(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(TileRadius))
                .background(if (row.arrivals.isEmpty()) colorScheme.surfaceContainerHigh else colorScheme.primaryContainer)
                .padding(horizontal = 20.dp, vertical = 14.dp),
        ) { times() }
        stopFares(row.fare, header.operator, header.routeNo)?.let { fares ->
            Tiles {
                FareTile(fares.adult, R.string.fareAdult, R.drawable.ic_fare)
                fares.concessions.forEach { FareTile(it.fare, it.klass.label, it.klass.glyph) }
            }
            if (fares.concessions.any { it.rule == ConcessionRule.NOT_COVERED }) Notes(R.string.fareNoJoyYou)
        }
        // Over the buttons, so that saving does not move them from under the finger.
        AnimatedVisibility(row.saved) {
            Column(Modifier.padding(start = 4.dp, top = 8.dp)) {
                Text(stringResource(R.string.tagTitle), color = colorScheme.onSurfaceVariant, style = typography.labelLarge)
                TagPicker(tags, favourite, onTag = onTag)
            }
        }
        val ask = rememberWatchAsk(actions.watching, actions.onWatch)
        if (ask.refused) PillButton(stringResource(R.string.watchNeedsNotifications), R.drawable.ic_watch, colorScheme.surfaceContainerHigh, onClick = ask.openSettings)
        Tiles {
            BigButton(
                if (row.saved) R.drawable.ic_star_filled else R.drawable.ic_star,
                stringResource(if (row.saved) R.string.saved else R.string.save), row.saved, actions.onFavourite,
            )
            BigButton(
                R.drawable.ic_watch,
                stringResource(if (actions.watching) R.string.watching else R.string.watch), actions.watching, ask.toggle,
            )
            BigButton(R.drawable.ic_stop, stringResource(R.string.viewStop)) { close(onStop) }
        }
    }
}

@Composable
private fun RowScope.FareTile(figure: String, words: Int, @DrawableRes glyph: Int) = Column(
    Modifier
        .weight(1f)
        .fillMaxHeight()
        .clip(RoundedCornerShape(TileRadius))
        .background(colorScheme.surfaceContainerHigh)
        .semantics(mergeDescendants = true) {}
        .padding(horizontal = 14.dp, vertical = 12.dp),
) {
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Text(figure, style = typography.titleLarge)
        Glyph(glyph, colorScheme.primary, 20.dp)
    }
    Note(stringResource(words))
}

/** A tile to press. With [on] it is a switch, and filled in when that is so. */
@Composable
private fun RowScope.BigButton(@DrawableRes glyph: Int, label: String, on: Boolean? = null, onClick: () -> Unit) {
    val lit = on == true
    val ground by animateColorAsState(if (lit) colorScheme.primary else colorScheme.secondaryContainer, tween(Motion.base))
    val ink by animateColorAsState(if (lit) colorScheme.onPrimary else colorScheme.onSecondaryContainer, tween(Motion.base))
    val size by animateFloatAsState(if (lit) 1.12f else 1f, spring(0.35f, Spring.StiffnessMediumLow))
    Column(
        Modifier
            .weight(1f)
            .fillMaxHeight()
            .heightIn(min = 76.dp)
            .clip(RoundedCornerShape(TileRadius))
            .background(ground)
            .then(
                if (on == null) Modifier.clickable(role = Role.Button, onClick = onClick)
                else Modifier.toggleable(on, role = Role.Checkbox) { onClick() },
            )
            .padding(horizontal = 8.dp, vertical = 12.dp),
        Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
        Alignment.CenterHorizontally,
    ) {
        Glyph(glyph, ink, 26.dp, Modifier.scale(size))
        Text(label, color = ink, style = typography.labelLarge, textAlign = TextAlign.Center)
    }
}

@Composable
private fun Note(text: String) =
    Text(text, color = colorScheme.onSurfaceVariant, style = typography.bodySmall)

private val ConcessionClass.glyph
    get() = if (this == ConcessionClass.CHILD) R.drawable.ic_child else R.drawable.ic_joyyou
private val ConcessionClass.label
    get() = if (this == ConcessionClass.CHILD) R.string.fareChild else R.string.fareElderly
private val ConcessionRule.words
    get() = when (this) {
        ConcessionRule.HALF -> R.string.fareChildNote
        ConcessionRule.ABOUT_HALF -> R.string.fareChildAbout
        ConcessionRule.AT_MOST_TWO -> R.string.fareAtMostTwo
        ConcessionRule.FIFTH -> R.string.fareFifth
        ConcessionRule.NOT_COVERED -> R.string.fareNoJoyYou
    }

@Composable
fun FactSheet(
    fact: RouteFactKey,
    view: RouteDetailView,
    service: RouteServiceInfo?,
    holidays: List<String>,
    now: Long,
    onClose: () -> Unit,
) {
    val locale = appLocale()
    val resources = LocalResources.current
    val sheet = remember(fact, view, now, locale) {
        routeFactSheet(fact, view, service, RouteFactSheetOptions(locale, resources.factLabels(), now, holidays))
    }
    Sheet(onClose) {
        Column(Modifier.padding(horizontal = 20.dp), Arrangement.spacedBy(8.dp)) {
            val title = when (fact) {
                RouteFactKey.FARE -> R.string.fareTitle
                RouteFactKey.TIMES -> R.string.timetableTitle
                RouteFactKey.STOPS -> R.string.overviewTitle
            }
            Text(
                stringResource(title),
                Modifier.semantics { heading() }.padding(start = 4.dp, bottom = 4.dp),
                style = typography.titleLarge,
            )
            when (sheet) {
                is RouteFactSheetView.Fare -> Fares(sheet)
                is RouteFactSheetView.Times -> Timetable(sheet)
                is RouteFactSheetView.Stops -> Overview(sheet)
            }
        }
    }
}

/** The figure the sheet was opened for, and what it is the figure of. Not [live], it is of another time. */
@Composable
private fun Headline(figure: String, words: String?, stop: FareRider? = null, live: Boolean = true, note: String? = null) = Column(
    Modifier
        .fillMaxWidth()
        .clip(RoundedCornerShape(TileRadius))
        .background(if (live) colorScheme.primaryContainer else colorScheme.surfaceContainerHigh)
        .semantics(mergeDescendants = true) {}
        .padding(horizontal = 20.dp, vertical = 16.dp),
) {
    val ink = if (live) colorScheme.onPrimaryContainer else colorScheme.onSurface
    Text(figure, color = ink, style = typography.headlineMedium.copy(fontSize = 40.sp, lineHeight = 46.sp, letterSpacing = (-0.8).sp))
    if (words == null) return@Column
    if (stop == null) {
        Text(words, color = ink, style = typography.bodyLarge)
        if (note != null) Text(note, Modifier.padding(top = 6.dp), ink, style = typography.bodySmall)
        return@Column
    }
    val number = InlineTextContent(Placeholder(28.sp, 22.sp, PlaceholderVerticalAlign.TextCenter)) {
        Box(Modifier.padding(end = 5.dp).fillMaxSize().background(ink, CircleShape), Alignment.Center) {
            Number(stop.seq, colorScheme.primaryContainer)
        }
    }
    // The number stands before the name, wherever this language puts the name.
    val (before, after) = words.split(stop.stop, limit = 2).let { it[0] to it.getOrElse(1) { "" } }
    Text(
        buildAnnotatedString {
            append(before)
            appendInlineContent("number", "${stop.seq} ")
            append(stop.stop + after)
        },
        color = ink,
        inlineContent = mapOf("number" to number),
        style = typography.bodyLarge,
    )
}

/** A stop's number, as on the line beside the list. */
@Composable
private fun Number(seq: Int, ink: Color) = Text(
    "$seq",
    color = ink,
    style = typography.bodySmall.copy(fontSize = 12.sp, lineHeight = 12.sp, fontWeight = FontWeight.Bold),
    maxLines = 1,
    softWrap = false,
)

private val TileRadius = 20.dp

/** Figures side by side, all of one size. */
@Composable
private fun Tiles(content: @Composable RowScope.() -> Unit) =
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), Arrangement.spacedBy(8.dp), content = content)

/** [note] is about this figure alone. */
@Composable
private fun RowScope.Tile(figure: String, words: String, @DrawableRes glyph: Int, note: String? = null, quiet: Boolean = false) = Column(
    Modifier
        .weight(1f)
        .fillMaxHeight()
        .clip(RoundedCornerShape(TileRadius))
        .background(colorScheme.surfaceContainerHigh)
        .semantics(mergeDescendants = true) {}
        .padding(start = 20.dp, top = 14.dp, end = 16.dp, bottom = 16.dp),
) {
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Text(figure, Modifier.weight(1f), color = if (quiet) colorScheme.onSurfaceVariant else Color.Unspecified, style = typography.headlineMedium)
        Glyph(glyph, if (quiet) colorScheme.onSurfaceVariant else colorScheme.primary, 28.dp)
    }
    Text(words, style = typography.bodyMedium)
    if (note != null) {
        Spacer(Modifier.height(6.dp))
        Note(note)
    }
}

@Composable
private fun Body(text: String, strong: Boolean = false) =
    Text(text, style = if (strong) typography.titleMedium else typography.bodyLarge)

@Composable
private fun Aside(text: String) =
    Text(text, color = colorScheme.onSurfaceVariant, style = typography.bodyLarge)

private val LineX = 30.dp
private val LineWidth = 10.dp
private val NodeSize = 26.dp

/** One row of a [Line]: what stands on it, and how the line is coloured above and below that. */
private class Station(
    /** A stop's number. Null with [end] is an unnumbered end of the line. */
    val seq: Int? = null,
    val end: Boolean = false,
    val lit: Boolean = false,
    /** Filled in, as the stop that is picked out is. */
    val picked: Boolean = false,
    /** The line above its node belongs to the row before. */
    val litAbove: Boolean = lit,
    val content: @Composable RowScope.() -> Unit,
)

/** Rows strung on the route's line, which the rows before the first node and after the last do not have. */
@Composable
private fun Line(rows: List<Station>, pad: Dp) = Column(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(TileRadius)).background(colorScheme.surfaceContainerHigh),
) {
    val plain = colorScheme.outlineVariant
    val bright = colorScheme.primary
    val lineHeight = with(LocalDensity.current) { typography.bodyLarge.lineHeight.toDp() }
    val middle = pad + lineHeight / 2
    rows.forEachIndexed { i, row ->
        Row(
            Modifier
                .fillMaxWidth()
                .background(if (row.lit) colorScheme.secondaryContainer else Color.Transparent)
                .semantics(mergeDescendants = true) {}
                .drawBehind {
                    if (rows.size == 1) return@drawBehind
                    val x = (LineX - LineWidth / 2).toPx()
                    val y = middle.toPx()
                    if (i > 0) drawRect(if (row.litAbove) bright else plain, Offset(x, 0f), Size(LineWidth.toPx(), y))
                    if (i < rows.lastIndex) drawRect(if (row.lit) bright else plain, Offset(x, y), Size(LineWidth.toPx(), size.height - y))
                },
        ) {
            Box(Modifier.width(58.dp).height(middle * 2), Alignment.TopStart) {
                if (row.seq != null || row.end) {
                    val size = if (row.seq == null) 18.dp else NodeSize
                    Box(
                        Modifier
                            .offset(LineX - size / 2, middle - size / 2)
                            .size(size)
                            .background(if (row.picked) colorScheme.onSurface else colorScheme.surface, CircleShape)
                            .then(if (row.picked) Modifier else Modifier.border(2.dp, if (row.lit) bright else colorScheme.outline, CircleShape)),
                        Alignment.Center,
                    ) { row.seq?.let { Number(it, if (row.picked) colorScheme.surface else colorScheme.onSurface) } }
                }
            }
            Row(
                Modifier.weight(1f).padding(top = pad, bottom = pad, end = 20.dp),
                Arrangement.spacedBy(12.dp),
                content = row.content,
            )
        }
    }
}

@Composable
private fun Fares(sheet: RouteFactSheetView.Fare) {
    val rider = sheet.rider ?: return
    val mine = sheet.stages[rider.stage]
    Headline(mine.fare, stringResource(R.string.fareFrom, rider.stop), rider)
    if (mine.concessions.isNotEmpty()) {
        Tiles { mine.concessions.forEach { Tile(it.fare, stringResource(it.klass.label), it.klass.glyph, stringResource(it.rule.words), quiet = it.rule == ConcessionRule.NOT_COVERED) } }
    }
    if (sheet.stages.size > 1) {
        Text(
            stringResource(R.string.fareSectionalNote),
            Modifier.semantics { heading() }.padding(start = 4.dp, top = 12.dp),
            style = typography.titleMedium,
        )
        Line(
            sheet.stages.flatMapIndexed { i, stage ->
                val lit = i == rider.stage
                listOfNotNull(
                    Station(stage.fromSeq, lit = lit, picked = lit && rider.seq == stage.fromSeq, litAbove = false) {
                        Column(Modifier.weight(1f)) {
                            Body(stage.boardingStop)
                            Note(stage.span)
                        }
                        Body(stage.fare, strong = true)
                    },
                    Station(rider.seq, lit = true, picked = true) { Body(rider.stop) }
                        .takeIf { lit && rider.seq != stage.fromSeq },
                )
            } + listOfNotNull(
                sheet.last?.let { last ->
                    Station(last.seq, litAbove = rider.stage == sheet.stages.lastIndex) {
                        Column {
                            Body(last.stop)
                            Note(stringResource(R.string.routeStopTerminus))
                        }
                    }
                },
            ),
            pad = 11.dp,
        )
    }
    if (sheet.free == true) Notes(R.string.fareFree)
}

@Composable
private fun Notes(vararg notes: Int?) = Column(Modifier.padding(horizontal = 4.dp, vertical = 4.dp), Arrangement.spacedBy(6.dp)) {
    notes.forEach { if (it != null) Note(stringResource(it)) }
}

@Composable
private fun Timetable(sheet: RouteFactSheetView.Times) {
    val now = sheet.now
    val coarse = sheet.headway
    val next = sheet.next
    when {
        now != null -> Headline(now.headway, "${stringResource(R.string.now)} · ${stringResource(R.string.lastBusAt, now.last)}")
        next != null -> Headline(next, stringResource(R.string.notRunningNow), live = false)
        coarse != null -> Headline(coarse, sheet.span, live = false)
        else -> sheet.span?.let { Headline(it, if (sheet.days.isEmpty()) null else stringResource(R.string.today), live = false) }
    }
    var shown by rememberSaveable { mutableIntStateOf(sheet.days.indexOfFirst { it.today == true }.coerceAtLeast(0)) }
    if (sheet.days.size > 1) {
        FlowRow(Modifier.selectableGroup(), Arrangement.spacedBy(8.dp)) {
            sheet.days.forEachIndexed { i, day ->
                // Today keeps the colour of the hours under way, whichever day is being read.
                if (day.today == true) {
                    Pill(
                        day.day, i == shown, Role.RadioButton,
                        ground = colorScheme.secondaryContainer,
                        ink = colorScheme.onSecondaryContainer,
                        spoken = "${day.day}, ${stringResource(R.string.today)}",
                    ) { shown = i }
                } else {
                    Pill(day.day, i == shown, Role.RadioButton) { shown = i }
                }
            }
        }
    }
    sheet.days.getOrNull(shown)?.let { day ->
        val last = day.last
        Line(
            listOf(
                Station(end = true) {
                    Body(day.first)
                    Spacer(Modifier.weight(1f))
                    Aside(stringResource(if (last == null) R.string.onlyBus else R.string.firstBus))
                },
            ) + day.bands.map { band ->
                Station(lit = band.now == true) {
                    Box(Modifier.weight(1f)) { Body(band.hours) }
                    band.headway?.let { Body(it, strong = true) }
                }
            } + listOfNotNull(
                last?.let {
                    Station(end = true) {
                        Body(it)
                        Spacer(Modifier.weight(1f))
                        Aside(stringResource(R.string.lastBus))
                    }
                },
            ),
            pad = 11.dp,
        )
    }
    Notes(R.string.timetableNote)
}

@Composable
private fun Overview(sheet: RouteFactSheetView.Stops) {
    val stats = sheet.stats.associate { it.stat to it.value }
    stats[RouteStatKind.JOURNEY]?.let {
        Headline(it, stringResource(R.string.overviewJourney), note = stringResource(R.string.overviewJourneyNote))
    }
    Tiles {
        stats[RouteStatKind.STOPS]?.let { Tile(it, stringResource(R.string.stopsOnRoute), R.drawable.ic_stop) }
        stats[RouteStatKind.DISTANCE]?.let { Tile(it, stringResource(R.string.overviewDistance), R.drawable.ic_distance, stringResource(R.string.overviewDistanceNote)) }
    }
}
