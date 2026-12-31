// The time axis on a stop's page: what is leaving soon, from any of its poles.
package hk.nextbus.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme.colorScheme
import androidx.compose.material3.MaterialTheme.typography
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import hk.nextbus.app.R
import hk.nextbus.kernel.DepartureAxis
import hk.nextbus.kernel.DepartureTick
import hk.nextbus.kernel.DepartureToken
import hk.nextbus.kernel.TickKind
import hk.nextbus.tokens.NextBusTokens.Radius

/** At a busy place dozens are leaving, and the rest of the page is under them. */
private const val FEW = 5

/** How many times its usual size the rider's text is: the axis has to hold it. */
private val Scale
    @Composable get() = LocalDensity.current.fontScale.coerceAtLeast(1f)
private val Ruler
    @Composable get() = 36.dp * Scale

/** The kernel says where on the axis each bus goes. Here that is only turned into a height. */
@Composable
fun LeavingSoon(axis: DepartureAxis, grouped: Boolean, onRoute: (DepartureToken) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    val slot = 48.dp * Scale
    val ruler = Ruler
    val whole = slot * axis.tokens.size
    // One or two more are shown rather than offered.
    val more = (axis.tokens.size - FEW).let { if (it > 2) it else 0 }
    val all = open || more == 0
    val shown = if (all) axis.tokens else axis.tokens.take(FEW)
    val end = if (all) 1000 else shown.last().at
    val rule = colorScheme.outlineVariant
    Column {
        SectionTitle(stringResource(R.string.placeLeavingSoon))
        val window = stringResource(if (grouped) R.string.placeAxisWindow else R.string.placeAxisWindowFlat, "${axis.windowMin}")
        val stretched = stringResource(R.string.placeAxisStretched)
        Text(
            window,
            Modifier
                .padding(horizontal = Gutter)
                .padding(bottom = 6.dp)
                .semantics { if (axis.stretched) contentDescription = "$window, $stretched" },
            color = colorScheme.onSurfaceVariant,
            style = typography.bodySmall,
        )
        Column(Modifier.grouped(first = true, last = true).fillMaxWidth()) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 8.dp)
                    .height(whole * (end / 1000f) + slot)
                    .clipToBounds()
                    .drawBehind {
                        val x = ruler.toPx()
                        drawLine(rule, Offset(x, 0f), Offset(x, size.height), 1.5.dp.toPx())
                    },
            ) {
                axis.ticks.filter { it.at <= end }.forEach { tick ->
                    Tick(tick, Modifier.offset(y = whole * (tick.at / 1000f)).height(slot))
                }
                shown.forEach { token ->
                    key(token.stopId, token.routeId) {
                        Bus(token, Modifier.offset(y = whole * (token.at / 1000f)).height(slot)) { onRoute(token) }
                    }
                }
            }
            if (more > 0) {
                Text(
                    if (open) stringResource(R.string.homeFewerLines) else pluralStringResource(R.plurals.moreRoutes, more, more),
                    Modifier
                        .fillMaxWidth()
                        .clickable(role = Role.Button) { open = !open }
                        .heightIn(min = 48.dp)
                        .padding(start = 8.dp + ruler + 14.dp, top = 14.dp, end = 12.dp, bottom = 14.dp),
                    color = colorScheme.primary,
                    style = typography.labelLarge,
                )
            }
        }
    }
}

/** A minute on the ruler. Dashed where the gap above it is drawn longer than the time it stands for. */
@Composable
private fun Tick(tick: DepartureTick, modifier: Modifier) {
    val ink = colorScheme.outline
    Row(
        modifier
            .width(Ruler)
            .clearAndSetSemantics {}
            .drawBehind {
                val dash = if (tick.stretched) PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 2.dp.toPx())) else null
                drawLine(ink, Offset(size.width - 7.dp.toPx(), center.y), Offset(size.width, center.y), 1.5.dp.toPx(), pathEffect = dash)
            },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            if (tick.kind == TickKind.DUE) stringResource(R.string.placeAxisDue) else "${tick.minute}",
            Modifier.weight(1f).padding(end = 10.dp),
            color = colorScheme.onSurfaceVariant,
            style = typography.bodySmall,
            textAlign = TextAlign.End,
            maxLines = 1,
            softWrap = false,
        )
    }
}

@Composable
private fun Bus(token: DepartureToken, modifier: Modifier, onClick: () -> Unit) {
    val (node, around) = colorScheme.onSurface to colorScheme.surfaceContainer
    Row(
        modifier
            .fillMaxWidth()
            .padding(start = Ruler - 6.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .drawBehind {
                val at = Offset(6.dp.toPx(), center.y)
                drawCircle(around, 6.dp.toPx(), at)
                drawCircle(node, 4.dp.toPx(), at)
            }
            .padding(start = 20.dp, end = 12.dp),
        Arrangement.spacedBy(8.dp),
        Alignment.CenterVertically,
    ) {
        StarredChip(token.operator, token.routeNo, token.saved == true, small = true)
        Text(
            token.destination,
            Modifier.weight(1f),
            style = typography.bodyMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        token.kerb?.let { Kerb(it) }
        EtaText(token.label, token.urgency, typography.titleMedium)
    }
}

/** The code on a pole, where a list is not under that pole's heading. */
@Composable
fun Kerb(code: String) = Text(
    code,
    Modifier
        .background(colorScheme.surfaceContainerHighest, RoundedCornerShape(Radius.sm))
        .padding(horizontal = 5.dp, vertical = 1.dp),
    color = colorScheme.onSurfaceVariant,
    style = typography.bodySmall,
    maxLines = 1,
)
