// The two maps: a route's, and a stop's.
package hk.nextbus.app.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme.colorScheme
import androidx.compose.material3.MaterialTheme.typography
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import hk.nextbus.app.Fix
import hk.nextbus.app.R
import hk.nextbus.kernel.MapPin
import hk.nextbus.kernel.accuracyRadiusM
import hk.nextbus.kernel.boundsOf
import hk.nextbus.kernel.centreOf
import hk.nextbus.kernel.fitZoom
import hk.nextbus.kernel.focusZoom
import hk.nextbus.kernel.metresPerPixel
import hk.nextbus.tokens.NextBusTokens.MapColor
import hk.nextbus.tokens.NextBusTokens.Radius
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

/**
 * The ground under a route, with the rider on it. [RouteLine] draws the route itself over this, and moves
 * it here from the list. [head] and [foot] are what is covered at the top and the bottom.
 */
@Composable
fun RouteMap(
    camera: MapCamera,
    rider: Flow<Fix>,
    note: String?,
    head: Dp,
    foot: Dp,
    onTap: (Offset) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    val fix by rider.collectAsStateWithLifecycle(null)
    val description = stringResource(R.string.routePathLabel)
    Box(modifier) {
        TileMap(camera, Modifier.fillMaxSize().semantics { contentDescription = description }, onTap) {
            fix?.let { rider(camera, it) }
        }
        if (note != null) {
            Surface(
                Modifier.align(Alignment.TopCenter).padding(top = head + 8.dp),
                shape = CircleShape,
                color = colorScheme.surface.copy(alpha = 0.9f),
            ) {
                Text(
                    note,
                    Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    colorScheme.onSurfaceVariant,
                    style = typography.bodySmall,
                )
            }
        }
        Column(
            Modifier.align(Alignment.BottomEnd).padding(end = 12.dp, bottom = foot + 6.dp),
            Arrangement.spacedBy(10.dp),
            Alignment.End,
        ) {
            fix?.let {
                val label = stringResource(R.string.mapShowMyLocation)
                Surface(
                    { scope.launch { camera.glide(it.at, focusZoom(camera.zoom, MAP_ZOOMS)) } },
                    Modifier.size(48.dp).semantics { contentDescription = label },
                    shape = RoundedCornerShape(16.dp),
                    color = colorScheme.primaryContainer,
                    shadowElevation = 3.dp,
                ) {
                    Box(Modifier.fillMaxSize(), Alignment.Center) {
                        Glyph(R.drawable.ic_locate, colorScheme.onPrimaryContainer, 22.dp)
                    }
                }
            }
            MapCredit()
        }
    }
}

private fun DrawScope.rider(camera: MapCamera, fix: Fix) {
    val at = camera.at(fix.at)
    accuracyRadiusM(fix.accuracyM.toDouble())?.let {
        val radius = it / metresPerPixel(fix.at.lat, camera.zoom) * density
        drawCircle(MapColor.riderAccuracy, radius.toFloat(), at, alpha = 0.15f)
    }
    drawCircle(MapColor.riderHalo, 9.dp.toPx(), at)
    drawCircle(MapColor.rider, 6.5.dp.toPx(), at)
}

/** Where a stop's poles are. It stays still; a tap opens the phone's own maps app there. */
@Composable
fun StopMap(pins: List<MapPin>, name: String, modifier: Modifier = Modifier) {
    val density = LocalDensity.current.density
    val context = LocalContext.current
    val camera = remember(pins) { MapCamera(density) }
    val places = pins.map { it.location }
    val middle = centreOf(boundsOf(places) ?: return)
    val measurer = rememberTextMeasurer()
    val style = typography.bodySmall
    val fills = pins.map { pin -> pin.operator?.let { livery(it).fill } ?: MapColor.pin }
    val paper = colorScheme.background.copy(alpha = 0.85f)
    val words = colorScheme.onSurface
    val open = stringResource(R.string.openInMaps)
    LaunchedEffect(camera, camera.size) {
        val (width, height) = camera.size
        if (width > 0) camera.look(middle, fitZoom(places, width / density.toDouble(), height / density.toDouble(), MAP_ZOOMS))
    }
    Box(modifier.fillMaxWidth().height(150.dp).clip(RoundedCornerShape(Radius.lg))) {
        TileMap(
            camera,
            Modifier
                .fillMaxSize()
                .clickable(role = Role.Button) {
                    val at = "${middle.lat},${middle.lng}"
                    val place = "geo:$at?q=$at(${Uri.encode(name)})".toUri()
                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, place)) }
                }
                .semantics { contentDescription = open },
        ) {
            val radius = (if (pins.size > 1) 7.dp else 9.dp).toPx()
            val spots = pins.map { camera.at(it.location) }
            spots.forEachIndexed { i, at ->
                drawCircle(MapColor.pinBorder, radius, at)
                drawCircle(fills[i], radius * 0.7f, at)
            }
            val taken = spots.map { Rect(it, radius) }.toMutableList()
            pins.forEachIndexed { i, pin ->
                val text = measurer.measure(pin.label ?: return@forEachIndexed, style)
                val label = Size(text.size.width + 8.dp.toPx(), text.size.height.toFloat())
                val away = radius + 2.dp.toPx()
                val (x, y) = spots[i]
                // Poles can stand a few metres apart. A code with no room is still in its heading below.
                val room = listOf(
                    Offset(x - label.width / 2, y + away),
                    Offset(x - label.width / 2, y - away - label.height),
                    Offset(x + away, y - label.height / 2),
                    Offset(x - away - label.width, y - label.height / 2),
                ).map { Rect(it, label) }.firstOrNull { spot -> taken.none(spot::overlaps) } ?: return@forEachIndexed
                taken += room
                drawRoundRect(paper, room.topLeft, label, CornerRadius(4.dp.toPx()))
                drawText(text, words, room.topLeft + Offset(4.dp.toPx(), 0f))
            }
        }
        MapCredit(Modifier.align(Alignment.BottomEnd).padding(4.dp))
    }
}
