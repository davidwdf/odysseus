// The sheet that every screen with a map behind it slides up and down.
package hk.nextbus.app.ui

import androidx.compose.animation.core.EaseInOutSine
import androidx.compose.animation.core.EaseOutCubic
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.MutatorMutex
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme.colorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.collapse
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.expand
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import hk.nextbus.app.R
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/** The sheet's three heights: a list, a list with the map above it, and the map with a card below it. */
enum class Detent { FULL, HALF, LOW }

/** Where a sheet's top edge is, in pixels down the screen. */
@Stable
class SheetState(initial: Detent = Detent.HALF) {
    private var resting by mutableStateOf(initial)

    /** Where it rests, or is on its way to. */
    val detent get() = if (beside) Detent.HALF else resting

    /** It is a panel beside the map, and goes nowhere. */
    var beside by mutableStateOf(false)
        private set
    var y by mutableFloatStateOf(0f)
        private set
    var moving by mutableStateOf(false)
        private set

    private var stops by mutableStateOf(listOf(0f, 0f, 0f))
    private val moves = MutatorMutex()

    fun at(detent: Detent) = stops[detent.ordinal]

    /** 0 with the list at its tallest, 1 from half way down. */
    val opened: Float get() = if (beside) 1f else part(Detent.FULL, Detent.HALF)

    /** 0 at half height, 1 with only the card left. */
    val lowered: Float get() = part(Detent.HALF, Detent.LOW)

    private fun part(from: Detent, to: Detent): Float {
        val (a, b) = at(from) to at(to)
        return if (b <= a) 0f else ((y - a) / (b - a)).coerceIn(0f, 1f)
    }

    /** The screen's own size, or its header's, has been measured. */
    internal fun place(full: Float, half: Float, low: Float) {
        beside = false
        stops = listOf(full, half, low)
        y = if (moving) y.coerceIn(full, low) else at(detent)
    }

    /** None of the map is under it: only what is [below] the screen's usable foot is. */
    internal fun place(foot: Float) {
        beside = true
        stops = listOf(foot, foot, foot)
        y = foot
    }

    /** Moves by a finger's travel, and says how much of it was used. */
    internal fun drag(by: Float, top: Detent = Detent.FULL): Float {
        val to = (y + by).coerceIn(at(top), at(Detent.LOW))
        return (to - y).also { y = to }
    }

    internal suspend fun hold() = moves.mutate { moving = true }

    /** Let go: on to wherever it was heading. */
    internal suspend fun settle(velocity: Float, density: Float) {
        val heading = y + (velocity * 0.12f).coerceIn(-140 * density, 140 * density)
        go(Detent.entries.minBy { abs(at(it) - heading) }, density, thrown = true)
    }

    suspend fun go(to: Detent, density: Float, thrown: Boolean = false) = moves.mutate {
        if (beside) return@mutate
        resting = to
        try {
            if (y == at(to)) return@mutate
            moving = true
            val far = (abs(at(to) - y) / (300 * density)).coerceAtMost(1f)
            // Slow enough, end to end, to watch a list bend into its road.
            val time = (if (thrown) 280 + 420 * far else 320 + 580 * far).toInt()
            animate(y, at(to), animationSpec = tween(time, easing = if (thrown) EaseOutCubic else EaseInOutSine)) { value, _ -> y = value }
            y = at(to)
        } finally {
            moving = false
        }
    }

    companion object {
        val Saver = Saver<SheetState, String>({ it.resting.name }, { SheetState(Detent.valueOf(it)) })
    }
}

@Composable
fun rememberSheet(vararg keys: Any?, initial: Detent = Detent.HALF) =
    rememberSaveable(*keys, saver = SheetState.Saver) { SheetState(initial) }

val HandleHeight = 22.dp

/** How much of the sheet is left at its lowest, above the navigation bar. */
val LowHeight = 148.dp

/**
 * [head] is what the header covers, and where the sheet stops on its way up. From half height the list scrolls, and
 * the map goes on showing what is in it. The handle, and what else is above the list, lifts the sheet.
 */
@Composable
fun MapSheet(state: SheetState, head: Dp, low: Dp = LowHeight, content: @Composable ColumnScope.() -> Unit) =
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val height = constraints.maxHeight
        val bar = navigationBar()
        LocalRoom.current.panel?.let { panel ->
            remember(height, bar, density) { state.place(height - with(density) { bar.toPx() }) }
            Column(
                Modifier
                    .align(Alignment.CenterEnd)
                    .fillMaxHeight()
                    .width(panel)
                    .shadow(6.dp)
                    .background(colorScheme.background)
                    .pointerInput(Unit) {}
                    .padding(top = LocalPanelHead.current),
                content = content,
            )
            return@BoxWithConstraints
        }
        val full = with(density) { head.toPx() }
        remember(height, full, low, bar, density) {
            with(density) {
                val half = (height * 0.53f).coerceAtLeast(full + 96.dp.toPx())
                state.place(full, half, (height - (low + bar).toPx()).coerceAtLeast(half))
            }
        }
        val scope = rememberCoroutineScope()
        val lists = remember(state, density) { Lists(state, density) }
        val ground = colorScheme.background
        Column(
            Modifier
                .offset { IntOffset(0, state.y.roundToInt()) }
                .fillMaxWidth()
                .height(with(density) { (height - full).toDp() })
                .graphicsLayer {
                    // Square and flat once it meets the header.
                    val up = (state.opened / 0.12f).coerceIn(0f, 1f)
                    shape = RoundedCornerShape(topStart = 26.dp * up, topEnd = 26.dp * up)
                    clip = true
                    shadowElevation = 6.dp.toPx() * up
                }
                .background(ground)
                // Nothing here reaches the map beneath.
                .pointerInput(Unit) {}
                .nestedScroll(lists)
                .draggable(
                    rememberDraggableState { state.drag(it) },
                    Orientation.Vertical,
                    startDragImmediately = state.moving,
                    onDragStarted = { state.hold() },
                    onDragStopped = { scope.launch { state.settle(it, density.density) } },
                ),
        ) {
            Handle(state)
            content()
        }
    }

@Composable
private fun Handle(state: SheetState) {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current.density
    val list = stringResource(R.string.sheetShowList)
    val map = stringResource(R.string.sheetShowMap)
    fun go(to: Detent) = true.also { scope.launch { state.go(to, density) } }
    Box(
        Modifier
            .fillMaxWidth()
            .height(HandleHeight)
            .pointerInput(state) { detectTapGestures { go(if (state.detent == Detent.HALF) Detent.FULL else Detent.HALF) } }
            .semantics {
                contentDescription = if (state.detent == Detent.FULL) map else list
                if (state.detent != Detent.FULL) expand(list) { go(if (state.detent == Detent.LOW) Detent.HALF else Detent.FULL) }
                if (state.detent != Detent.LOW) collapse(map) { go(if (state.detent == Detent.FULL) Detent.HALF else Detent.LOW) }
            },
        Alignment.Center,
    ) {
        Box(Modifier.size(32.dp, 4.dp).clip(CircleShape).background(colorScheme.outlineVariant))
    }
}

/** The list inside a sheet scrolls only while the sheet is at half height or higher. */
private class Lists(private val sheet: SheetState, private val density: Density) : NestedScrollConnection {
    private val up get() = sheet.y <= sheet.at(Detent.HALF)

    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset =
        // A screen reader's own scrolling has no finger to move the sheet with.
        if (source != NestedScrollSource.UserInput || up) Offset.Zero else Offset(0f, sheet.drag(available.y, Detent.HALF))

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset =
        if (source == NestedScrollSource.UserInput && available.y > 0) Offset(0f, sheet.drag(available.y)) else Offset.Zero

    override suspend fun onPreFling(available: Velocity): Velocity {
        val scrolling = up
        sheet.settle(if (scrolling) 0f else available.y, density.density)
        return if (scrolling) Velocity.Zero else available
    }
}

/** Room for a sheet's list to scroll clear of the navigation bar and what the sheet has below the screen. */
@Stable
class SheetPadding(private val sheet: SheetState, private val density: Density, private val below: Dp) : PaddingValues {
    override fun calculateLeftPadding(layoutDirection: LayoutDirection) = 0.dp
    override fun calculateRightPadding(layoutDirection: LayoutDirection) = 0.dp
    override fun calculateTopPadding() = 0.dp
    override fun calculateBottomPadding() =
        below + with(density) { (sheet.y - sheet.at(Detent.FULL)).coerceAtLeast(0f).toDp() }
}

@Composable
fun sheetPadding(sheet: SheetState, below: Dp = 16.dp): PaddingValues {
    val density = LocalDensity.current
    val bar = navigationBar()
    return remember(sheet, density, bar, below) { SheetPadding(sheet, density, bar + below) }
}

/** What stands on the map at the sheet's edge, and goes as the sheet covers the map. */
@Composable
fun BoxScope.OverSheet(sheet: SheetState, modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val here by remember(sheet) { androidx.compose.runtime.derivedStateOf { sheet.opened > 0.3f } }
    if (!here) return
    Box(
        modifier
            .align(Alignment.TopEnd)
            .onMap()
            .graphicsLayer {
                translationY = sheet.y - size.height
                alpha = ((sheet.opened - 0.4f) / 0.4f).coerceIn(0f, 1f)
            },
        content = content,
    )
}
