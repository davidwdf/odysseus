// The pieces more than one screen draws.
package hk.nextbus.app.ui

import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme.colorScheme
import androidx.compose.material3.MaterialTheme.typography
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation3.ui.LocalNavAnimatedContentScope
import hk.nextbus.app.R
import hk.nextbus.app.Silence
import hk.nextbus.kernel.CatchBand
import hk.nextbus.kernel.EtaLabelParts
import hk.nextbus.kernel.FeedNotice
import hk.nextbus.kernel.FeedNoticeKind
import hk.nextbus.kernel.HomeCard
import hk.nextbus.kernel.OperatorId
import hk.nextbus.kernel.PlaceRowReadout
import hk.nextbus.kernel.RemarkView
import hk.nextbus.kernel.ServiceMark
import hk.nextbus.kernel.StopCardRow
import hk.nextbus.kernel.StopCodeSplit
import hk.nextbus.kernel.bearingOctantDeg
import hk.nextbus.kernel.splitStopName
import hk.nextbus.tokens.NextBusTokens.Motion
import hk.nextbus.tokens.NextBusTokens.Radius
import kotlin.math.floor
import kotlinx.serialization.Serializable

val Gutter = 16.dp

@Composable
fun Glyph(@DrawableRes id: Int, tint: Color, size: Dp = 20.dp, modifier: Modifier = Modifier, says: String? = null) =
    Icon(painterResource(id), contentDescription = says, modifier = modifier.size(size), tint = tint)

@Composable
fun RouteChip(
    operator: OperatorId,
    routeNo: String,
    modifier: Modifier = Modifier,
    style: TextStyle = typography.labelLarge,
    /** For a line that is not running now: the livery as a border, at full contrast. */
    outline: Boolean = false,
    small: Boolean = false,
) {
    val livery = livery(operator)
    val shape = RoundedCornerShape(if (small) Radius.sm else Radius.md)
    Text(
        routeNo,
        modifier
            .clip(shape)
            .then(if (outline) Modifier.border(2.dp, livery.fill, shape) else Modifier.background(livery.fill))
            .widthIn(min = if (small) 36.dp else 48.dp)
            .padding(horizontal = if (small) 7.dp else 8.dp, vertical = if (small) 3.dp else 4.dp),
        color = if (outline) colorScheme.onSurface else livery.text,
        style = style.copy(fontWeight = FontWeight.Bold),
        textAlign = TextAlign.Center,
        maxLines = 1,
    )
}

/**
 * What a tapped row already knows, so the route screen's header can start with its chip. [poleId] is null
 * when the row was not at a stop.
 */
@Serializable
data class RouteTap(val routeId: String, val poleId: String?, val operator: OperatorId, val routeNo: String)

/** The tapped row, so its chip and the route screen's are one object. */
data class ChipKey(val poleId: String?, val routeId: String)

@OptIn(ExperimentalSharedTransitionApi::class)
val LocalChipTravel = staticCompositionLocalOf<SharedTransitionScope?> { null }

/** Carries a route's chip from the tapped row into the route screen's header, and back. */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun Modifier.travels(key: ChipKey?): Modifier {
    if (key == null) return this
    val travel = LocalChipTravel.current ?: return this
    return with(travel) {
        sharedBounds(
            rememberSharedContentState(key),
            LocalNavAnimatedContentScope.current,
            boundsTransform = { _, _ -> spring(0.75f, Spring.StiffnessMediumLow) },
            resizeMode = SharedTransitionScope.ResizeMode.scaleToBounds(),
        )
    }
}

/** Home's search bar becomes the field on the search page. */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun Modifier.searchBar(): Modifier {
    val travel = LocalChipTravel.current ?: return this
    return with(travel) {
        sharedBounds(
            rememberSharedContentState("search"),
            LocalNavAnimatedContentScope.current,
            boundsTransform = { _, _ -> spring(0.85f, Spring.StiffnessMediumLow) },
            resizeMode = SharedTransitionScope.ResizeMode.RemeasureToBounds,
        )
    }
}

private val THERE_AND_BACK by lazy {
    listOf("M4 7H20M8 3 4 7l4 4", "M4 17H20M16 21l4-4-4-4").map { PathParser().parsePathString(it).toPath() }
}

/** Two arrows, one for each way. With every change of [turns] they drive past each other, off one side and in at the other. */
@Composable
fun SwapArrows(turns: Int, tint: Color) {
    val run by animateFloatAsState(turns.toFloat(), spring(0.8f, 110f))
    Spacer(
        Modifier.size(22.dp).clipToBounds().drawBehind {
            val stroke = Stroke(2f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            // Past the last turn, the spring has gone a little too far and is on its way back.
            val t = if (run >= turns) 1 + run - turns else run - floor(run)
            val along = if (t < 0.5f) t * 2 * 26 else (t - 1) * 2 * 26
            scale(size.width / 24, Offset.Zero) {
                translate(-along) { drawPath(THERE_AND_BACK[0], tint, style = stroke) }
                translate(along) { drawPath(THERE_AND_BACK[1], tint, style = stroke) }
            }
        },
    )
}

/** When a line runs, if not all day and every day. */
@Composable
private fun ServiceNote(service: ServiceMark) = Row(
    Modifier.padding(top = 1.dp),
    Arrangement.spacedBy(5.dp),
    Alignment.CenterVertically,
) {
    Glyph(if (service.night) R.drawable.ic_moon else R.drawable.ic_calendar, colorScheme.onSurfaceVariant, 13.dp)
    Text(service.text, color = colorScheme.onSurfaceVariant, style = typography.bodySmall)
}

/** When a line that is not running next sets off. Not in the size of a time a rider can catch. */
@Composable
fun StartsText(starts: PlaceRowReadout.Starts) =
    Column(Modifier.semantics(mergeDescendants = true) {}, horizontalAlignment = Alignment.End) {
        Text(starts.day, color = colorScheme.onSurfaceVariant, style = typography.bodySmall)
        Text(starts.time, style = typography.titleSmall)
    }

/** The timetable, where there is no reading: small and quiet, so it never passes for a bus seen. */
@Composable
fun HeadwayText(text: String) = Text(
    text,
    Modifier.widthIn(max = 140.dp),
    color = colorScheme.onSurfaceVariant,
    style = typography.bodySmall,
    textAlign = TextAlign.End,
)

@Composable
fun NoTime() {
    val meaning = stringResource(R.string.nothingDue)
    Text(
        "—",
        Modifier.clearAndSetSemantics { contentDescription = meaning },
        color = colorScheme.onSurfaceVariant,
        style = typography.titleMedium,
    )
}

/** Stands where a time will be. Still, so a list of them does not flicker. */
@Composable
fun TimeOnItsWay(width: Dp = 44.dp) {
    val meaning = stringResource(R.string.loadingTimes)
    val height = with(LocalDensity.current) { 16.sp.toDp() }
    Spacer(
        Modifier
            .size(width, height)
            .clip(RoundedCornerShape(Radius.sm))
            .background(colorScheme.surfaceContainerHigh)
            .semantics { contentDescription = meaning },
    )
}

@Composable
fun Remark(remark: RemarkView) =
    Text(remark.text, color = colorScheme.onSurfaceVariant, style = typography.bodySmall)

/** The screen's one sentence about its times, when there is something to say. */
@Composable
fun Notice(notice: FeedNotice) {
    val text = when (notice.kind) {
        FeedNoticeKind.NONE -> null
        FeedNoticeKind.LAST_UPDATED -> stringResource(R.string.feedLastUpdated, notice.at)
        FeedNoticeKind.OFFLINE -> stringResource(R.string.feedOffline)
        FeedNoticeKind.UNREACHABLE -> stringResource(R.string.feedOperatorsUnreachable)
    }
    val last = remember { mutableStateOf("") }
    if (text != null) last.value = text
    AnimatedVisibility(
        text != null,
        enter = expandVertically(tween(Motion.base)) + fadeIn(tween(Motion.base)),
        exit = shrinkVertically(tween(Motion.base)) + fadeOut(tween(Motion.base)),
    ) {
        QuietLine(last.value, Modifier.semantics { liveRegion = LiveRegionMode.Polite })
    }
}

/** Room for the last item to clear the navigation bar, and [below] of whatever floats over it. */
@Composable
fun listPadding(below: Dp = 16.dp) =
    PaddingValues(bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + below)

@Composable
fun QuietLine(text: String, modifier: Modifier = Modifier) = Text(
    text,
    modifier.padding(horizontal = Gutter, vertical = 6.dp),
    color = colorScheme.onSurfaceVariant,
    style = typography.bodyMedium,
)

/**
 * A stop's name, with what stood in brackets after it said more quietly: the code on the pole's flag, or
 * "outside Zung Fu", which can be all that tells three stops on King's Road apart.
 */
@Composable
fun StopName(name: StopCodeSplit, style: TextStyle, modifier: Modifier = Modifier) {
    val quiet = SpanStyle(colorScheme.onSurfaceVariant, typography.bodySmall.fontSize, FontWeight.Normal)
    Text(
        buildAnnotatedString {
            append(name.label)
            name.code?.let { withStyle(quiet) { append("  $it") } }
        },
        modifier,
        style = style,
    )
}

/** A stop's name as a header: a line for the place, and a quieter one for where in it. Either slides if it is long. */
@Composable
fun StopTitle(name: StopCodeSplit, modifier: Modifier = Modifier) {
    val (title, detail) = splitStopName(name.label)
    val more = listOfNotNull(detail, name.code).joinToString("  ")
    val spoken = listOfNotNull(name.label, name.code).joinToString()
    var asked by remember(name) { mutableIntStateOf(0) }
    Column(
        modifier.fillMaxWidth().pointerInput(Unit) { detectTapGestures { asked++ } }.clearAndSetSemantics {
            heading()
            contentDescription = spoken
        },
    ) {
        Marquee(title, typography.titleMedium, asked)
        if (more.isNotEmpty()) Marquee(more, typography.bodySmall, asked, colorScheme.onSurfaceVariant)
    }
}

private val STAR = PathParser().parsePathString(
    "M11.525 2.295a.53.53 0 0 1 .95 0l2.31 4.679a2.123 2.123 0 0 0 1.595 1.16l5.166.756a.53.53 0 0 1 .294.904l-3.736 " +
        "3.638a2.123 2.123 0 0 0-.611 1.878l.882 5.14a.53.53 0 0 1-.771.56l-4.618-2.428a2.122 2.122 0 0 0-1.973 0L6.396 " +
        "21.01a.53.53 0 0 1-.77-.56l.881-5.139a2.122 2.122 0 0 0-.611-1.879L2.16 9.795a.53.53 0 0 1 .294-.906l5.165-.755" +
        "a2.122 2.122 0 0 0 1.597-1.16z",
).toPath()

/** How wide the mark of a favourite is, on a stop's number or a route's. */
val StarSize = 13.dp

/** The mark of a favourite, cut clear of what is under it by a rim of [rim]. */
fun DrawScope.star(centre: Offset, scale: Float, color: Color, rim: Color) {
    if (scale <= 0f) return
    val unit = StarSize.toPx() * scale / 22
    translate(centre.x - 12 * unit, centre.y - 12 * unit) {
        scale(unit, Offset.Zero) {
            drawPath(STAR, rim, style = Stroke(8f, join = StrokeJoin.Round))
            drawPath(STAR, color, style = Stroke(2f, join = StrokeJoin.Round))
            drawPath(STAR, color)
        }
    }
}

/** 1 for a favourite, 0 otherwise. It pops when the rider saves it, and is simply there on arrival. */
@Composable
fun starScale(saved: Boolean): State<Float> {
    val size = remember { Animatable(if (saved) 1f else 0f) }
    LaunchedEffect(saved) {
        if (saved) size.animateTo(1f, spring(0.4f, Spring.StiffnessMediumLow))
        else size.animateTo(0f, tween(Motion.fast))
    }
    return size.asState()
}

/** One piece of a rounded group: round where the group ends, nearly square where it goes on. */
@Composable
fun Modifier.grouped(first: Boolean, last: Boolean, inset: Dp = Gutter, ground: Color = colorScheme.surfaceContainer): Modifier {
    val top = if (first) 20.dp else 4.dp
    val bottom = if (last) 20.dp else 4.dp
    return padding(horizontal = inset, vertical = 1.dp)
        .clip(RoundedCornerShape(top, top, bottom, bottom))
        .background(ground)
}

/** One route: chip, destination, time. A piece of a [grouped] list. */
@Composable
fun RouteLine(
    operator: OperatorId,
    routeNo: String,
    destination: String?,
    remark: RemarkView?,
    /** Null where the same row is on the screen twice: only one of them can carry its chip away. */
    chip: ChipKey?,
    onClick: () -> Unit,
    first: Boolean,
    last: Boolean,
    service: ServiceMark? = null,
    outline: Boolean = false,
    saved: Boolean = false,
    /** What holding it down does, said for screen readers. */
    held: Pair<String, () -> Unit>? = null,
    note: @Composable () -> Unit = {},
    time: @Composable () -> Unit,
) = Row(
    Modifier
        .grouped(first, last)
        .fillMaxWidth()
        .combinedClickable(role = Role.Button, onLongClickLabel = held?.first, onLongClick = held?.second, onClick = onClick)
        .heightIn(min = 54.dp)
        .padding(horizontal = 12.dp, vertical = 6.dp),
    horizontalArrangement = Arrangement.spacedBy(12.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    StarredChip(operator, routeNo, saved, Modifier.travels(chip), outline)
    Column(Modifier.weight(1f)) {
        if (destination != null) {
            Text(destination, style = typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (remark != null) Remark(remark)
        if (service != null) ServiceNote(service)
        note()
    }
    time()
}

/** A route's chip, with the star on its corner once it is a favourite. */
@Composable
fun StarredChip(
    operator: OperatorId,
    routeNo: String,
    saved: Boolean,
    chip: Modifier = Modifier,
    outline: Boolean = false,
    small: Boolean = false,
) {
    val star by starScale(saved)
    val (gold, rim) = colorScheme.primary to colorScheme.surfaceContainer
    val favourite = stringResource(R.string.saved)
    Box(
        Modifier
            .drawWithContent {
                drawContent()
                star(Offset(size.width - 1.dp.toPx(), 1.dp.toPx()), star, gold, rim)
            }
            .then(if (saved) Modifier.semantics { contentDescription = favourite } else Modifier),
    ) {
        RouteChip(operator, routeNo, chip, outline = outline, small = small)
    }
}

@Composable
fun Bearing(deg: Double?) {
    if (deg == null) Glyph(R.drawable.ic_pin, colorScheme.onSurfaceVariant, 13.dp)
    else Glyph(R.drawable.ic_heading, colorScheme.onSurfaceVariant, 13.dp, Modifier.rotate(bearingOctantDeg(deg).toFloat()))
}

/** A piece of what floats over the map. */
@Composable
fun Modifier.floating(shape: Shape, ground: Color = colorScheme.surface): Modifier = shadow(3.dp, shape).background(ground, shape)

val HeaderRow = Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 8.dp, vertical = 6.dp)

/** A screen's header over the map: a way back, what this is, and what else can be done. */
@Composable
fun FloatingHeader(
    onBack: (() -> Unit)?,
    action: Triple<Int, String, () -> Unit>?,
    title: @Composable RowScope.() -> Unit,
) = Box {
    ClockShade()
    Row(HeaderRow.statusBarsPadding(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        if (onBack != null) Box(Modifier.floating(CircleShape)) { BackButton(onBack) }
        Row(
            Modifier.weight(1f).floating(RoundedCornerShape(24.dp)).heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 5.dp),
            Arrangement.spacedBy(10.dp),
            Alignment.CenterVertically,
            title,
        )
        if (action != null) {
            val (glyph, label, onClick) = action
            Box(Modifier.floating(CircleShape)) {
                IconButton(onClick, Modifier.semantics { contentDescription = label }) { Glyph(glyph, colorScheme.onSurface, 22.dp) }
            }
        }
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) = Text(
    text,
    modifier.semantics { heading() }.padding(horizontal = Gutter).padding(top = 16.dp, bottom = 4.dp),
    color = colorScheme.onSurfaceVariant,
    style = typography.labelLarge,
)

/** A place on Home: the rider's own routes there with times, and at the nearest place the next to leave. The rest are badges. */
@Composable
fun PlaceCard(
    card: HomeCard,
    silence: Silence,
    covered: Boolean,
    onStop: () -> Unit,
    onRoute: (RouteTap) -> Unit,
    onHold: (StopCardRow) -> Unit,
) = Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onStop)
            .semantics(mergeDescendants = true) { heading() }
            .heightIn(min = 48.dp)
            .padding(horizontal = Gutter, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            StopName(card.name, typography.titleMedium)
            if (card.caption.isNotEmpty()) {
                Row(
                    Modifier.padding(top = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Bearing(card.bearingDeg)
                    Text(card.caption, color = colorScheme.onSurfaceVariant, style = typography.bodySmall)
                }
            }
        }
        Glyph(R.drawable.ic_chevron, colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 8.dp))
    }
    card.rows.forEachIndexed { i, row ->
        // A bus keeps its own time as the rows change places, so only its own countdown rolls.
        key(row.stopId, row.routeId) {
            SavedLine(row, null, silence, i == 0, i == card.rows.lastIndex, onRoute, { onHold(row) })
        }
    }
    if (card.incomplete && !covered) QuietLine(stringResource(R.string.etasUnavailable))
    Badges(card, onStop, onRoute)
}

/** A route with its next bus, the rider's own or not. [stop] says where, on a list that is not kept by place. */
@Composable
fun SavedLine(
    row: StopCardRow,
    stop: StopCodeSplit?,
    silence: Silence,
    first: Boolean,
    last: Boolean,
    onRoute: (RouteTap) -> Unit,
    onHold: () -> Unit,
) = RouteLine(
    row.operator, row.routeNo, row.headline, row.remark, ChipKey(row.stopId, row.routeId),
    { onRoute(RouteTap(row.routeId, row.stopId, row.operator, row.routeNo)) },
    first, last,
    saved = row.saved == true,
    held = if (row.favourite == null) null else stringResource(R.string.tagEdit) to onHold,
    note = {
        val leave = stringResource(R.string.homeLeaveNow).takeIf { row.catch == CatchBand.TIGHT }
        if (leave != null) {
            Text(
                leave.replaceFirstChar(Char::uppercase),
                color = colorScheme.primary,
                style = typography.bodySmall.copy(fontWeight = FontWeight.Bold),
            )
        }
        val more = (listOfNotNull(stop?.label) + row.tags.orEmpty().map { "#$it" }).joinToString("  ")
        if (more.isNotEmpty()) Text(more, color = colorScheme.onSurfaceVariant, style = typography.bodySmall)
    },
) {
    val unasked = row.label is EtaLabelParts.None || row.label is EtaLabelParts.Headway
    if (unasked && silence == Silence.WAITING) TimeOnItsWay()
    else EtaText(row.label, row.urgency, typography.headlineMedium)
}

/** Routes by number alone, a few of them until the rider asks for the rest. */
@Composable
private fun Badges(card: HomeCard, onStop: () -> Unit, onRoute: (RouteTap) -> Unit) {
    if (card.chips.isEmpty()) return
    var open by rememberSaveable(card.stopId) { mutableStateOf(false) }
    FlowRow(Modifier.fillMaxWidth().padding(horizontal = Gutter), Arrangement.spacedBy(6.dp)) {
        (if (open) card.chips + card.moreChips else card.chips).forEach { chip ->
            key(chip.operator, chip.routeNo) {
                val route = chip.routeId
                Badge({ if (route == null) onStop() else onRoute(RouteTap(route, chip.stopId, chip.operator, chip.routeNo)) }) {
                    val travels = if (route == null) Modifier else Modifier.travels(ChipKey(chip.stopId, route))
                    RouteChip(chip.operator, chip.routeNo, travels, typography.labelMedium, small = true)
                }
            }
        }
        if (card.moreChips.isNotEmpty()) {
            val fewer = stringResource(R.string.homeFewerLines)
            val more = pluralStringResource(R.plurals.moreRoutes, card.chipsMore, card.chipsMore)
            Badge({ open = !open }, Modifier.semantics { contentDescription = if (open) fewer else more }) {
                Text(
                    if (open) "–" else stringResource(R.string.homeMoreLines, "${card.chipsMore}"),
                    Modifier
                        .clip(RoundedCornerShape(Radius.sm))
                        .background(colorScheme.surfaceContainerHighest)
                        .widthIn(min = 36.dp)
                        .padding(horizontal = 7.dp, vertical = 3.dp),
                    color = colorScheme.onSurfaceVariant,
                    style = typography.labelMedium,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

/** Taller to a finger than it looks. */
@Composable
private fun Badge(onClick: () -> Unit, modifier: Modifier = Modifier, content: @Composable () -> Unit) =
    Box(modifier.clickable(role = Role.Button, onClick = onClick).heightIn(min = 38.dp), Alignment.Center) { content() }

/** Stands between a route's number and where it goes: an arrow, or a turning one for a loop. */
@Composable
fun Towards(circular: Boolean, modifier: Modifier = Modifier) = Glyph(
    if (circular) R.drawable.ic_loop else R.drawable.ic_to,
    colorScheme.onSurfaceVariant, 15.dp, modifier,
    if (circular) stringResource(R.string.circular) else null,
)

/** One of several: each on or off for itself, or one at a time as a [Role.RadioButton]. */
@Composable
fun Pill(
    label: String,
    on: Boolean,
    role: Role = Role.Checkbox,
    @DrawableRes glyph: Int? = null,
    ground: Color = colorScheme.surfaceContainerHigh,
    ink: Color = colorScheme.onSurfaceVariant,
    /** For a screen reader, where a colour says more than the label. */
    spoken: String? = null,
    onToggle: () -> Unit,
) = PillFace(label, glyph, if (on) colorScheme.onPrimary else ink, if (on) colorScheme.primary else ground) {
    toggleable(on, role = role) { onToggle() }
        .then(if (spoken == null) Modifier else Modifier.semantics { contentDescription = spoken })
}

/** The same shape for something to do. */
@Composable
fun PillButton(
    label: String,
    @DrawableRes glyph: Int? = null,
    ground: Color = colorScheme.surfaceContainerHigh,
    /** What a tap does, for a screen reader, where the label does not say. */
    spoken: String? = null,
    onClick: () -> Unit,
) = PillFace(label, glyph, colorScheme.onSurfaceVariant, ground) { clickable(onClickLabel = spoken, role = Role.Button, onClick = onClick) }

@Composable
private fun PillFace(label: String, glyph: Int?, ink: Color, ground: Color, action: Modifier.() -> Modifier) = Row(
    Modifier
        .minimumInteractiveComponentSize()
        .clip(RoundedCornerShape(Radius.full))
        .background(ground)
        .action()
        .padding(start = if (glyph == null) 14.dp else 11.dp, end = 14.dp)
        .padding(vertical = 7.dp),
    Arrangement.spacedBy(6.dp),
    Alignment.CenterVertically,
) {
    if (glyph != null) Glyph(glyph, ink, 16.dp)
    Text(label, color = ink, style = typography.labelLarge, maxLines = 1)
}

/** One of two or three views. With [bare] they go by their [glyphs] alone. */
@Composable
fun Switch(
    labels: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    glyphs: List<Int> = emptyList(),
    bare: Boolean = false,
) {
    val at by animateFloatAsState(selected.toFloat(), spring(0.75f, Spring.StiffnessMediumLow))
    val thumb = colorScheme.primary
    Row(
        modifier
            .clip(RoundedCornerShape(Radius.full))
            .background(colorScheme.surfaceContainerHigh)
            .drawBehind {
                val half = Size(size.width / labels.size, size.height)
                drawRoundRect(thumb, Offset(at * half.width, 0f), half, CornerRadius(size.height / 2))
            }
            .selectableGroup(),
    ) {
        labels.forEachIndexed { i, label ->
            val on = i == selected
            val ink by animateColorAsState(
                if (on) colorScheme.onPrimary else colorScheme.onSurfaceVariant,
                tween(Motion.base),
            )
            Row(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(Radius.full))
                    .selectable(on, role = Role.Tab) { onSelect(i) }
                    .then(if (bare) Modifier.semantics { contentDescription = label } else Modifier)
                    .heightIn(min = 48.dp)
                    .padding(horizontal = 8.dp),
                Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                Alignment.CenterVertically,
            ) {
                glyphs.getOrNull(i)?.let { Glyph(it, ink, 20.dp) }
                if (!bare) Text(
                    label,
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
fun Hairline(modifier: Modifier = Modifier) = HorizontalDivider(modifier, 1.dp, colorScheme.outlineVariant)

/** A whole-screen message, with what the rider can do about it. */
@Composable
fun Message(title: String, body: String? = null, action: @Composable () -> Unit = {}) = Column(
    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 32.dp, vertical = 48.dp),
    Arrangement.Center,
    Alignment.CenterHorizontally,
) {
    Text(title, style = typography.titleLarge, textAlign = TextAlign.Center)
    if (body != null) {
        Text(
            body,
            Modifier.padding(top = 8.dp, bottom = 20.dp),
            color = colorScheme.onSurfaceVariant,
            style = typography.bodyLarge,
            textAlign = TextAlign.Center,
        )
    }
    action()
}
