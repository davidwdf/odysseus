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
import androidx.compose.foundation.layout.navigationBarsPadding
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
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import hk.nextbus.app.Fix
import hk.nextbus.app.R
import hk.nextbus.data.MAP_ZOOMS
import hk.nextbus.kernel.LatLng
import hk.nextbus.kernel.MapPin
import hk.nextbus.kernel.MarkerStop
import hk.nextbus.kernel.PathPoint
import hk.nextbus.kernel.RouteDetail
import hk.nextbus.kernel.RoutePathPresentation
import hk.nextbus.kernel.accuracyRadiusM
import hk.nextbus.kernel.boundsOf
import hk.nextbus.kernel.centreOf
import hk.nextbus.kernel.fitZoom
import hk.nextbus.kernel.focusZoom
import hk.nextbus.kernel.metresPerPixel
import hk.nextbus.kernel.routeMarkers
import hk.nextbus.tokens.NextBusTokens.MapColor
import hk.nextbus.tokens.NextBusTokens.Radius
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

/** From this zoom a stop has room for its number. */
private const val NUMBERS_FROM = 14.5

private class Ink(val line: Color, val casing: Color)

@Composable
private fun ink() =
    if (colorScheme.background.luminance() < 0.5f) Ink(MapColor.routeInverted, MapColor.routeCasingInverted)
    else Ink(MapColor.route, MapColor.routeCasing)

/**
 * A route on the ground: the surveyed road, or a dashed guess that says it is one. [path] is null while it
 * is being found. Buses are not drawn: we know which stops one is between, not where on the road it is.
 */
@Composable
fun RouteMap(
    found: RouteDetail,
    path: RoutePathPresentation?,
    /** The index of the rider's stop, or -1. */
    here: Int,
    rider: Flow<Fix>,
    onStop: (index: Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current.density
    val camera = remember(found.route.id) { MapCamera(density) }
    val scope = rememberCoroutineScope()
    val fix by rider.collectAsStateWithLifecycle(null)
    val places = remember(found) { found.stops.map { it.stop.location } }
    val road: List<PathPoint> = when (path) {
        is RoutePathPresentation.Surveyed -> path.line
        is RoutePathPresentation.Approximate -> path.line
        RoutePathPresentation.None, null -> emptyList()
    }
    val guessed = path is RoutePathPresentation.Approximate
    val markers = remember(found, path) {
        routeMarkers(
            found.stops.map { MarkerStop(it.stop.location, it.stop.name.en) },
            (path as? RoutePathPresentation.Surveyed)?.line,
        )
    }
    val measurer = rememberTextMeasurer(cacheSize = 0)
    val figure = typography.bodySmall.copy(fontSize = 11.sp / LocalDensity.current.fontScale, fontWeight = FontWeight.SemiBold)
    val numbers = remember(found, figure) { found.stops.map { measurer.measure("${it.seq}", figure) } }
    val ink = ink()
    val description = stringResource(R.string.routePathLabel)

    LaunchedEffect(camera, camera.size == Size.Zero) {
        if (camera.size != Size.Zero && camera.x == 0.0) camera.frame(places, margin = 48 * density)
    }
    Box(modifier) {
        TileMap(
            camera,
            Modifier.fillMaxSize().semantics { contentDescription = description },
            onTap = { tap ->
                markers.minByOrNull { (camera.at(it.at) - tap).getDistance() }
                    ?.takeIf { (camera.at(it.at) - tap).getDistance() < 28 * density }
                    ?.let { onStop(it.index) }
            },
        ) {
            road(camera, road, guessed, ink)
            val numbered = camera.zoom >= NUMBERS_FROM
            for (marker in markers.sortedBy { it.index == here }) {
                val at = camera.at(marker.at)
                if (at.x < -40 || at.y < -40 || at.x > size.width + 40 || at.y > size.height + 40) continue
                val chosen = marker.index == here
                val radius = (if (numbered) 11.dp else 4.5.dp).toPx() * if (chosen) 1.25f else 1f
                val shape = nodeShape(marker.kind, at, radius)
                drawPath(shape, if (chosen) ink.line else ink.casing)
                drawPath(shape, if (chosen) ink.casing else ink.line, style = Stroke(2.dp.toPx(), join = StrokeJoin.Round))
                if (numbered) centred(numbers[marker.index], at, if (chosen) ink.casing else ink.line)
            }
            fix?.let { rider(camera, it) }
        }
        val notes = listOfNotNull(
            if (guessed) stringResource(R.string.routePathApproximate) else null,
            if (LocalTiles.current.failing) stringResource(R.string.mapBackgroundUnavailable) else null,
        )
        Column(Modifier.align(Alignment.TopCenter).padding(12.dp), Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally) {
            notes.forEach {
                Surface(shape = RoundedCornerShape(Radius.full), color = colorScheme.background.copy(alpha = 0.9f)) {
                    Text(
                        it,
                        Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        colorScheme.onSurfaceVariant,
                        style = typography.bodySmall,
                    )
                }
            }
        }
        fix?.let {
            val label = stringResource(R.string.mapShowMyLocation)
            Surface(
                { scope.launch { camera.glide(it.at, focusZoom(camera.zoom, MAP_ZOOMS)) } },
                Modifier
                    .align(Alignment.BottomEnd)
                    .navigationBarsPadding()
                    .padding(end = 12.dp, bottom = 36.dp)
                    .size(48.dp)
                    .semantics { contentDescription = label },
                shape = CircleShape,
                color = colorScheme.background,
                shadowElevation = 3.dp,
            ) {
                Box(Modifier.fillMaxSize(), Alignment.Center) { Glyph(R.drawable.ic_locate, colorScheme.onSurface, 22.dp) }
            }
        }
        MapCredit(Modifier.align(Alignment.BottomEnd).navigationBarsPadding())
    }
}

private fun DrawScope.road(camera: MapCamera, line: List<PathPoint>, guessed: Boolean, ink: Ink) {
    if (line.size < 2) return
    val drawn = Path()
    var last: Offset? = null
    line.forEachIndexed { i, point ->
        val at = camera.at(LatLng(point.lat, point.lng))
        val before = last
        when {
            before == null -> drawn.moveTo(at.x, at.y)
            // The survey is far finer than the screen.
            (at - before).getDistance() < 1.5f && i < line.lastIndex -> return@forEachIndexed
            else -> drawn.lineTo(at.x, at.y)
        }
        last = at
    }
    fun stroke(width: Float, dash: PathEffect? = null) =
        Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round, pathEffect = dash)
    drawPath(drawn, ink.casing, 0.9f, stroke(8.4.dp.toPx()))
    val dash = if (guessed) PathEffect.dashPathEffect(floatArrayOf(8.dp.toPx(), 9.dp.toPx())) else null
    drawPath(drawn, ink.line, style = stroke(5.dp.toPx(), dash))
    if (guessed) return
    // Which way the buses run.
    val measure = PathMeasure().apply { setPath(drawn, false) }
    val every = 64.dp.toPx()
    val arm = 1.9.dp.toPx()
    var along = every / 2
    while (along < measure.length) {
        val at = measure.getPosition(along)
        if (at.x in 0f..size.width && at.y in 0f..size.height) {
            val way = measure.getTangent(along)
            val side = Offset(-way.y, way.x)
            val tip = at + way * arm
            for (hand in listOf(side, -side)) {
                drawLine(ink.casing, tip, tip - way * (2 * arm) + hand * arm, 1.4.dp.toPx(), StrokeCap.Round)
            }
        }
        along += every
    }
}

private fun DrawScope.centred(text: TextLayoutResult, at: Offset, color: Color) =
    drawText(text, color, at - Offset(text.size.width / 2f, text.size.height / 2f))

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
            pins.forEachIndexed { i, pin ->
                val at = camera.at(pin.location)
                val radius = (if (pins.size > 1) 7.dp else 9.dp).toPx()
                drawCircle(MapColor.pinBorder, radius, at)
                drawCircle(fills[i], radius * 0.7f, at)
                val label = pin.label ?: return@forEachIndexed
                val text = measurer.measure(label, style)
                val corner = Offset(at.x - text.size.width / 2f, at.y + radius + 2.dp.toPx())
                val pad = 4.dp.toPx()
                drawRoundRect(
                    paper, corner - Offset(pad, 0f), Size(text.size.width + 2 * pad, text.size.height.toFloat()),
                    CornerRadius(4.dp.toPx()),
                )
                drawText(text, words, corner)
            }
        }
        MapCredit(Modifier.align(Alignment.BottomEnd))
    }
}
