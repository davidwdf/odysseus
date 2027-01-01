// What a tap on the route screen opens: a stop's actions, or the detail behind a fact.
package hk.nextbus.app.ui

import android.Manifest
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme.colorScheme
import androidx.compose.material3.MaterialTheme.typography
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import hk.nextbus.app.R
import hk.nextbus.app.Silence
import hk.nextbus.kernel.ConcessionClass
import hk.nextbus.kernel.ConcessionFigure
import hk.nextbus.kernel.RouteDetailView
import hk.nextbus.kernel.RouteFactKey
import hk.nextbus.kernel.RouteFactSheetOptions
import hk.nextbus.kernel.RouteFactSheetView
import hk.nextbus.kernel.RouteJourneyHeader
import hk.nextbus.kernel.RouteServiceInfo
import hk.nextbus.kernel.RouteStatKind
import hk.nextbus.kernel.RouteStopRowView
import hk.nextbus.kernel.joyYouEligible
import hk.nextbus.kernel.routeFactSheet
import hk.nextbus.kernel.stopFares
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

@Composable
fun StopSheet(
    row: RouteStopRowView,
    header: RouteJourneyHeader,
    silence: Silence,
    /** The rider's hashtags, and which saved line these are for. */
    tags: List<String>,
    favourite: String,
    onTag: (String) -> Unit,
    watching: Boolean,
    onWatch: () -> Unit,
    onFavourite: () -> Unit,
    onStop: () -> Unit,
    onClose: () -> Unit,
) = Sheet(onClose) { close ->
    Column(Modifier.padding(horizontal = 24.dp)) {
        StopName(row.name, typography.titleMedium, Modifier.semantics { heading() })
        Row(
            Modifier.padding(top = 6.dp, bottom = 12.dp),
            Arrangement.spacedBy(8.dp),
            Alignment.CenterVertically,
        ) {
            Text(
                header.routeNo,
                Modifier
                    .clip(RoundedCornerShape(Radius.sm))
                    .background(colorScheme.surfaceContainerHigh)
                    .padding(horizontal = 6.dp, vertical = 2.dp),
                color = colorScheme.onSurfaceVariant,
                style = typography.bodySmall,
                fontWeight = FontWeight.Bold,
            )
            Text(header.destination, color = colorScheme.onSurfaceVariant, style = typography.bodySmall)
        }
        val fares = stopFares(row.fare, header.routeNo)
        Row(
            Modifier.fillMaxWidth().heightIn(min = 32.dp),
            Arrangement.spacedBy(12.dp),
            Alignment.CenterVertically,
        ) {
            Box(Modifier.weight(1f)) {
                when {
                    row.arrivals.isNotEmpty() -> Arrivals(row.arrivals)
                    silence == Silence.WAITING -> TimeOnItsWay()
                    silence == Silence.COULD_NOT_ASK -> Quiet(stringResource(R.string.etasUnavailable))
                    else -> Quiet(stringResource(R.string.nothingDue))
                }
            }
            if (fares != null) {
                val label = "${stringResource(R.string.fareAdult)} ${fares.adult}"
                Text(
                    fares.adult,
                    Modifier.semantics { contentDescription = label },
                    style = typography.titleMedium,
                )
            }
        }
        if (fares != null) {
            FlowRow(
                Modifier.fillMaxWidth().padding(top = 2.dp),
                Arrangement.spacedBy(16.dp, Alignment.End),
            ) { fares.concessions.forEach { Concession(it) } }
            if (!joyYouEligible(header.routeNo)) Quiet(stringResource(R.string.fareNoJoyYou))
        }
    }
    Hairline(Modifier.padding(horizontal = 24.dp).padding(top = 12.dp, bottom = 4.dp))
    if (row.saved) Action(R.drawable.ic_star_filled, R.string.removeFavorite) { close(onFavourite) }
    else Action(R.drawable.ic_star, R.string.addFavorite, onFavourite)
    if (row.saved) TagPicker(tags, favourite, Modifier.padding(horizontal = 24.dp).padding(bottom = 8.dp), onTag)
    WatchAction(watching) { close(onWatch) }
    Action(R.drawable.ic_pin, R.string.viewStop) { close(onStop) }
}

/** A watch is a notification, so it first asks to show them, and says so if it may not. */
@Composable
private fun WatchAction(watching: Boolean, onToggle: () -> Unit) {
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
    when {
        watching -> Action(R.drawable.ic_watch, R.string.stopWatching, onToggle)
        refused -> Action(R.drawable.ic_watch, R.string.watchNeedsNotifications) {
            context.startActivity(
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
            )
        }
        else -> Action(R.drawable.ic_watch, R.string.watchStop) {
            when {
                allowed() -> onToggle()
                Build.VERSION.SDK_INT >= 33 -> ask.launch(Manifest.permission.POST_NOTIFICATIONS)
                else -> refused = true
            }
        }
    }
}

@Composable
private fun Action(@DrawableRes glyph: Int, label: Int, onClick: () -> Unit) = Row(
    Modifier
        .fillMaxWidth()
        .clickable(role = Role.Button, onClick = onClick)
        .heightIn(min = 52.dp)
        .padding(horizontal = 24.dp),
    Arrangement.spacedBy(16.dp),
    Alignment.CenterVertically,
) {
    Glyph(glyph, colorScheme.onSurface)
    Text(stringResource(label), style = typography.bodyLarge)
}

@Composable
private fun Quiet(text: String) =
    Text(text, color = colorScheme.onSurfaceVariant, style = typography.bodyMedium)

@Composable
private fun Note(text: String) =
    Text(text, color = colorScheme.onSurfaceVariant, style = typography.bodySmall)

private val ConcessionClass.glyph
    get() = if (this == ConcessionClass.CHILD) R.drawable.ic_child else R.drawable.ic_joyyou
private val ConcessionClass.label
    get() = if (this == ConcessionClass.CHILD) R.string.fareChild else R.string.fareElderly
private val ConcessionClass.note
    get() = if (this == ConcessionClass.CHILD) R.string.fareChildNote else R.string.fareElderlyNote

@Composable
private fun Concession(figure: ConcessionFigure) {
    val label = "${stringResource(figure.klass.label)} ${figure.fare}"
    Row(
        Modifier.semantics(mergeDescendants = true) { contentDescription = label },
        Arrangement.spacedBy(5.dp),
        Alignment.CenterVertically,
    ) {
        Glyph(figure.klass.glyph, colorScheme.onSurfaceVariant, 15.dp)
        Quiet(figure.fare)
    }
}

@Composable
fun FactSheet(
    fact: RouteFactKey,
    view: RouteDetailView,
    service: RouteServiceInfo?,
    now: Long,
    onClose: () -> Unit,
) {
    val locale = appLocale()
    val resources = LocalResources.current
    val sheet = remember(fact, view, now, locale) {
        routeFactSheet(fact, view, service, RouteFactSheetOptions(locale, resources.factLabels(), now))
    }
    Sheet(onClose) {
        Column(Modifier.padding(horizontal = 24.dp), Arrangement.spacedBy(14.dp)) {
            val title = when (fact) {
                RouteFactKey.FARE -> R.string.fareTitle
                RouteFactKey.FREQ -> R.string.freqTitle
                RouteFactKey.HOURS -> R.string.hoursTitle
                RouteFactKey.STOPS -> R.string.overviewTitle
            }
            Text(stringResource(title), Modifier.semantics { heading() }, style = typography.titleMedium)
            when (sheet) {
                is RouteFactSheetView.Fare -> Fares(sheet)
                is RouteFactSheetView.Freq -> Frequencies(sheet)
                is RouteFactSheetView.Hours -> Hours(sheet)
                is RouteFactSheetView.Stops -> Overview(sheet)
            }
        }
    }
}

@Composable
private fun Pair(start: @Composable () -> Unit, marked: Boolean = false, end: @Composable () -> Unit) = Row(
    Modifier
        .fillMaxWidth()
        .semantics(mergeDescendants = true) {}
        .then(if (marked) Modifier.beside(12.dp).background(colorScheme.surfaceContainerHighest, RoundedCornerShape(Radius.md)).padding(horizontal = 12.dp, vertical = 8.dp) else Modifier),
    Arrangement.spacedBy(16.dp),
    Alignment.CenterVertically,
) {
    Box(Modifier.weight(1f)) { start() }
    end()
}

/** Wider than its place by [by] on each side, so what is in it still lines up with the rows around it. */
private fun Modifier.beside(by: Dp) = layout { measurable, limits ->
    val out = by.roundToPx()
    val placed = measurable.measure(limits.offset(horizontal = 2 * out))
    layout(placed.width - 2 * out, placed.height) { placed.place(-out, 0) }
}

/** [content], and the word for it where it is the day or the hour the rider is in. */
@Composable
private fun Current(word: Int?, content: @Composable () -> Unit) = FlowRow(
    horizontalArrangement = Arrangement.spacedBy(8.dp),
    verticalArrangement = Arrangement.spacedBy(4.dp),
    itemVerticalAlignment = Alignment.CenterVertically,
) {
    content()
    if (word != null) {
        Text(
            stringResource(word),
            Modifier.background(colorScheme.primary, CircleShape).padding(horizontal = 8.dp, vertical = 2.dp),
            color = colorScheme.onPrimary,
            style = typography.bodySmall.copy(fontWeight = FontWeight.Bold),
            maxLines = 1,
        )
    }
}

@Composable
private fun Body(text: String) = Text(text, style = typography.bodyLarge)

@Composable
private fun Fares(sheet: RouteFactSheetView.Fare) {
    Note(stringResource(R.string.fareSectionalNote))
    sheet.stages.forEach { stage ->
        Column(Modifier.fillMaxWidth()) {
            Row(Modifier, Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
                Text(stage.fare, style = typography.titleMedium)
                stage.concessions.forEach { Concession(it) }
            }
            Pair({ Quiet(stage.boardingStop) }) { Note(stage.covers) }
        }
    }
    if (sheet.concessions.isEmpty()) return
    Hairline()
    Text(stringResource(R.string.concessionsTitle), style = typography.labelLarge)
    sheet.concessions.forEach { klass ->
        Row(Modifier, Arrangement.spacedBy(12.dp)) {
            Glyph(klass.glyph, colorScheme.onSurface, modifier = Modifier.padding(top = 2.dp))
            Column {
                Body(stringResource(klass.label))
                Note(stringResource(klass.note))
            }
        }
    }
    Note(stringResource(R.string.concessionsNote))
}

@Composable
private fun Frequencies(sheet: RouteFactSheetView.Freq) {
    Note(stringResource(R.string.freqNote))
    sheet.days.forEach { day ->
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Current(R.string.today.takeIf { day.today == true }) { Text(day.day, style = typography.labelLarge) }
            day.bands.forEach { band ->
                val now = band.now == true
                Pair(
                    { Current(R.string.now.takeIf { now }) { if (now) Body(band.hours) else Quiet(band.hours) } },
                    marked = now,
                ) { band.headway?.let { if (now) Body(it) else Quiet(it) } }
            }
        }
    }
    sheet.headway?.let { Body(it) }
}

@Composable
private fun Hours(sheet: RouteFactSheetView.Hours) {
    sheet.days.forEach { day ->
        Pair({ Current(R.string.today.takeIf { day.today == true }) { Body(day.day) } }, marked = day.today == true) {
            Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                LabelledTime(R.string.firstBus, day.first)
                LabelledTime(R.string.lastBus, day.last)
            }
        }
    }
    sheet.span?.let { Body(it) }
}

@Composable
private fun LabelledTime(label: Int, time: String) = Column(horizontalAlignment = Alignment.End) {
    Note(stringResource(label))
    Body(time)
}

@Composable
private fun Overview(sheet: RouteFactSheetView.Stops) = sheet.stats.forEach { stat ->
    val (label, note) = when (stat.stat) {
        RouteStatKind.STOPS -> R.string.stopsOnRoute to null
        RouteStatKind.JOURNEY -> R.string.overviewJourney to R.string.overviewJourneyNote
        RouteStatKind.DISTANCE -> R.string.overviewDistance to R.string.overviewDistanceNote
    }
    Column {
        Pair({ Body(stringResource(label)) }) { Body(stat.value) }
        if (note != null) Note(stringResource(note))
    }
}
