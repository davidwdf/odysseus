package hk.nextbus.app.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme.colorScheme
import androidx.compose.material3.MaterialTheme.typography
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import hk.nextbus.kernel.EtaLabelParts
import hk.nextbus.kernel.EtaUrgency
import hk.nextbus.tokens.NextBusTokens.Motion
import hk.nextbus.tokens.NextBusTokens.Radius

private const val ROLL_MS = 260
private const val DUE_MS = 420
private val RollEasing = CubicBezierEasing(0.45f, 0f, 0.55f, 1f)

/** What two readouts share at either end, and the part between that changed. As apps/web's odometer.ts. */
data class ValueChange(val prefix: String, val suffix: String, val old: String, val new: String)

fun splitChange(old: String, new: String): ValueChange {
    val prefix = new.commonPrefixWith(old)
    val a = old.drop(prefix.length)
    val b = new.drop(prefix.length)
    val suffix = b.commonSuffixWith(a)
    return ValueChange(prefix, suffix, a.dropLast(suffix.length), b.dropLast(suffix.length))
}

/** One value giving way to another. A smaller number pushes the old one up; a larger one comes from above. */
@Stable
private class Roll(first: EtaLabelParts) {
    var to by mutableStateOf(first)
    var from by mutableStateOf(first)
    var progress by mutableFloatStateOf(1f)
    val up get() = to is EtaLabelParts.Due || minutes(to) < minutes(from)
    val duration get() = if (to is EtaLabelParts.Due || from is EtaLabelParts.Due) DUE_MS else ROLL_MS

    fun start(next: EtaLabelParts) {
        from = to
        to = next
        progress = 0f
    }

    private fun minutes(label: EtaLabelParts) = (label as? EtaLabelParts.Mins)?.value?.toInt() ?: 0
}

/**
 * A time as the kernel worded it. A new reading rolls in over the old one, and only the digits that
 * changed move. [quiet] is for the buses after the next: no colour, no pill. [flush] lines a plain time up
 * with the text above it; without it, a plain time lines up with those in pills.
 */
@Composable
fun EtaText(
    label: EtaLabelParts,
    urgency: EtaUrgency,
    figure: TextStyle,
    quiet: Boolean = false,
    flush: Boolean = false,
) {
    when (label) {
        is EtaLabelParts.Mins, is EtaLabelParts.Due -> {
            val roll = remember { Roll(label) }
            // Here and not in an effect, so the new value is never drawn in place before it rolls in.
            if (roll.to != label) roll.start(label)
            LaunchedEffect(label) {
                animate(roll.progress, 1f, animationSpec = tween(roll.duration, easing = RollEasing)) { at, _ ->
                    roll.progress = at
                }
            }
            if (quiet) Box(Modifier.spoken(label)) {
                Rolling(roll, colorScheme.onSurfaceVariant, colorScheme.onSurfaceVariant, figure)
            }
            else Pill(urgency, flush, Modifier.spoken(label)) { color, unit -> Rolling(roll, color, unit, figure) }
        }
        is EtaLabelParts.Headway -> HeadwayText(label.text)
        EtaLabelParts.Departed, EtaLabelParts.None -> NoTime()
    }
}

/** Both values are on screen while one rolls; only the new one is read out. */
private fun Modifier.spoken(label: EtaLabelParts) = clearAndSetSemantics {
    text = AnnotatedString(
        when (label) {
            is EtaLabelParts.Mins -> "${label.value} ${label.unit}"
            is EtaLabelParts.Due -> label.label
            else -> ""
        },
    )
}

/** Tinted when the bus is nearly due. When it is due, the colour rises to fill it and it gives a small bounce. */
@Composable
private fun Pill(
    urgency: EtaUrgency,
    flush: Boolean,
    modifier: Modifier,
    content: @Composable (color: Color, unit: Color) -> Unit,
) {
    val due = urgency == EtaUrgency.DUE
    val filled = due || urgency == EtaUrgency.SOON
    val rise by animateFloatAsState(if (due) 1f else 0f, tween(DUE_MS, easing = RollEasing), label = "rise")
    val tint by animateFloatAsState(if (filled) 1f else 0f, tween(Motion.slow), label = "tint")
    val corner by animateDpAsState(if (due) 20.dp else Radius.md, tween(DUE_MS), label = "corner")
    val inset by animateDpAsState(if (filled || !flush) 10.dp else 0.dp, tween(Motion.slow), label = "inset")
    val color by animateColorAsState(
        when {
            due -> palette.dueContrast
            filled -> palette.soonContrast
            else -> colorScheme.onSurface
        },
        tween(Motion.slow),
        label = "text",
    )
    val scale = remember { Animatable(1f) }
    val seen = remember { booleanArrayOf(due) }
    LaunchedEffect(due) {
        if (due && !seen[0]) {
            scale.animateTo(
                1f,
                keyframes {
                    durationMillis = 620
                    1f at 120
                    1.12f at 380
                    0.98f at 520
                },
            )
        } else {
            scale.snapTo(1f)
        }
        seen[0] = due
    }
    val soonFill = palette.soon
    val dueFill = palette.due
    Box(
        modifier
            .graphicsLayer {
                scaleX = scale.value
                scaleY = scale.value
            }
            .clip(RoundedCornerShape(corner))
            .drawBehind {
                drawRect(soonFill, alpha = tint)
                drawRect(dueFill, Offset(0f, size.height * (1 - rise)))
            }
            .animateContentSize(tween(ROLL_MS, easing = RollEasing), Alignment.CenterEnd)
            .padding(horizontal = inset, vertical = 1.dp),
    ) {
        content(color, if (filled) color else colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun Rolling(roll: Roll, color: Color, unit: Color, figure: TextStyle) {
    val to = roll.to
    val from = roll.from
    if (roll.progress == 1f) return Whole(to, color, unit, figure)
    if (to is EtaLabelParts.Mins && from is EtaLabelParts.Mins) {
        val change = splitChange("${from.value}", "${to.value}")
        Row {
            if (change.prefix.isNotEmpty()) Figure(change.prefix, color, figure, Modifier.alignByBaseline())
            Slot(
                roll,
                Modifier.alignByBaseline(),
                { Figure(change.old, color, figure) },
                { Figure(change.new, color, figure) },
            )
            if (change.suffix.isNotEmpty()) Figure(change.suffix, color, figure, Modifier.alignByBaseline())
            UnitText(to.unit, unit, Modifier.alignByBaseline())
        }
    } else {
        Slot(roll, Modifier, { Whole(from, color, unit, figure) }, { Whole(to, color, unit, figure) })
    }
}

/** The window the old value leaves by and the new one enters by. */
@Composable
private fun Slot(roll: Roll, modifier: Modifier, old: @Composable () -> Unit, new: @Composable () -> Unit) {
    val way = if (roll.up) -1 else 1
    Box(modifier.clipToBounds(), Alignment.BottomEnd) {
        Box(
            Modifier.graphicsLayer {
                translationY = way * roll.progress * size.height
                alpha = 1 - roll.progress
            },
        ) { old() }
        Box(
            Modifier.graphicsLayer {
                translationY = -way * (1 - roll.progress) * size.height
                alpha = roll.progress
            },
        ) { new() }
    }
}

@Composable
private fun Whole(label: EtaLabelParts, color: Color, unit: Color, figure: TextStyle) = Row {
    when (label) {
        is EtaLabelParts.Mins -> {
            Figure("${label.value}", color, figure, Modifier.alignByBaseline())
            UnitText(label.unit, unit, Modifier.alignByBaseline())
        }
        is EtaLabelParts.Due -> Figure(label.label, color, figure, Modifier.alignByBaseline())
        else -> Unit
    }
}

@Composable
private fun Figure(text: String, color: Color, style: TextStyle, modifier: Modifier = Modifier) =
    Text(text, modifier, color, style = style, maxLines = 1)

@Composable
private fun UnitText(text: String, color: Color, modifier: Modifier) =
    Text(text, modifier.padding(start = 3.dp), color, style = typography.bodySmall, maxLines = 1)
