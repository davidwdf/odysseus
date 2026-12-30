package hk.nextbus.app.ui

import android.content.Intent
import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.MutatePriority
import androidx.compose.foundation.MutatorMutex
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculateCentroidSize
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme.colorScheme
import androidx.compose.material3.MaterialTheme.typography
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import androidx.core.net.toUri
import hk.nextbus.app.R
import hk.nextbus.app.TileKey
import hk.nextbus.app.Tiles
import hk.nextbus.data.MAP_ZOOMS
import hk.nextbus.data.TileId
import hk.nextbus.kernel.LatLng
import hk.nextbus.kernel.Locale
import hk.nextbus.kernel.TILE_SIZE
import hk.nextbus.kernel.boundsOf
import hk.nextbus.kernel.centreOf
import hk.nextbus.kernel.clampZoom
import hk.nextbus.kernel.latToWorldY
import hk.nextbus.kernel.lngToWorldX
import hk.nextbus.kernel.tileZoomPlan
import hk.nextbus.kernel.worldScale
import hk.nextbus.tokens.NextBusTokens.Motion
import hk.nextbus.tokens.NextBusTokens.Radius
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.log2
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

val LocalTiles = staticCompositionLocalOf<Tiles> { error("no tiles") }

/** Where a map is looking. [x] and [y] are its centre, as fractions of the whole Mercator square. */
@Stable
class MapCamera(private val density: Float) {
    var x by mutableDoubleStateOf(0.0)
        private set
    var y by mutableDoubleStateOf(0.0)
        private set
    var zoom by mutableDoubleStateOf(MAP_ZOOMS.minZoom)
        private set
    var size by mutableStateOf(Size.Zero)
        internal set

    private val moves = MutatorMutex()

    /** The width of the whole square in pixels. */
    internal fun span(zoom: Double = this.zoom) = worldScale(zoom) * density

    fun at(place: LatLng): Offset = at(lngToWorldX(place.lng, 1.0), latToWorldY(place.lat, 1.0))

    fun at(x: Double, y: Double) = Offset(
        ((x - this.x) * span() + size.width / 2).toFloat(),
        ((y - this.y) * span() + size.height / 2).toFloat(),
    )

    fun look(place: LatLng, zoom: Double) {
        x = lngToWorldX(place.lng, 1.0)
        y = latToWorldY(place.lat, 1.0)
        this.zoom = clampZoom(zoom, MAP_ZOOMS)
    }

    /** Everything in [places] at once, with [margin] pixels to spare on each side. */
    fun frame(places: List<LatLng>, margin: Float) {
        val bounds = boundsOf(places) ?: return
        val across = lngToWorldX(bounds.east, 1.0) - lngToWorldX(bounds.west, 1.0)
        val down = latToWorldY(bounds.south, 1.0) - latToWorldY(bounds.north, 1.0)
        val zoom = min(
            log2((size.width - 2 * margin) / (across * TILE_SIZE * density)),
            log2((size.height - 2 * margin) / (down * TILE_SIZE * density)),
        )
        look(centreOf(bounds), min(zoom, 17.0))
        // The middle of the latitudes is not quite the middle of the map.
        y = (latToWorldY(bounds.south, 1.0) + latToWorldY(bounds.north, 1.0)) / 2
    }

    internal fun move(about: Offset, pan: Offset, scale: Double) {
        val next = clampZoom(zoom + log2(scale), MAP_ZOOMS)
        // What was under the fingers stays under them.
        val dx = (about.x - size.width / 2).toDouble()
        val dy = (about.y - size.height / 2).toDouble()
        x = (x + dx / span() - (dx + pan.x) / span(next)).coerceIn(0.0, 1.0)
        y = (y + dy / span() - (dy + pan.y) / span(next)).coerceIn(0.0, 1.0)
        zoom = next
    }

    suspend fun glide(place: LatLng, zoom: Double) = moves.mutate {
        val (x0, y0, z0) = Triple(x, y, this.zoom)
        val x1 = lngToWorldX(place.lng, 1.0)
        val y1 = latToWorldY(place.lat, 1.0)
        val z1 = clampZoom(zoom, MAP_ZOOMS)
        animate(0f, 1f, animationSpec = tween(Motion.slow * 2)) { at, _ ->
            x = x0 + (x1 - x0) * at
            y = y0 + (y1 - y0) * at
            this.zoom = z0 + (z1 - z0) * at
        }
    }

    suspend fun zoomIn(about: Offset) = moves.mutate {
        var before = 0f
        animate(0f, 1f, animationSpec = tween(Motion.slow)) { at, _ ->
            move(about, Offset.Zero, Math.pow(2.0, (at - before).toDouble()))
            before = at
        }
    }

    internal suspend fun fling(velocity: Offset) = moves.mutate {
        val speed = velocity.getDistance()
        var before = 0f
        AnimationState(0f, speed).animateDecay(exponentialDecay(frictionMultiplier = 1.6f)) {
            move(Offset.Zero, velocity / speed * (value - before), 1.0)
            before = value
        }
    }

    /** A finger down takes over from whatever the map was doing. */
    internal suspend fun hold() = moves.mutate(MutatePriority.UserInput) {}
}

/** The tiles over [camera]'s view at zoom [z], nearest the middle first. */
private fun MapCamera.tiles(z: Int, words: Locale?): List<TileKey> {
    if (size == Size.Zero) return emptyList()
    val count = 1 shl z
    val side = span() / count
    fun over(middle: Double, length: Float): IntRange {
        fun tile(pixels: Float) = floor(middle * count + pixels / side).toInt().coerceIn(0, count - 1)
        return tile(-length / 2)..tile(length / 2)
    }
    val across = over(x, size.width)
    val down = over(y, size.height)
    val middleX = (across.first + across.last) / 2f
    val middleY = (down.first + down.last) / 2f
    return across.flatMap { x -> down.map { y -> TileKey(TileId(z, x, y), words) } }
        .sortedBy { abs(it.id.x - middleX) + abs(it.id.y - middleY) }
}

/**
 * The Lands Department's map with [over] drawn on it. Where tiles have not come, or cannot, [over] still
 * draws. Without [onTap] the map does not move and takes no touches.
 */
@Composable
fun TileMap(
    camera: MapCamera,
    modifier: Modifier = Modifier,
    onTap: ((Offset) -> Unit)? = null,
    over: DrawScope.() -> Unit,
) {
    val tiles = LocalTiles.current
    val words = appLocale()
    val density = LocalDensity.current.density.toDouble()
    val dark = colorScheme.background.luminance() < 0.5f
    val scope = rememberCoroutineScope()
    LaunchedEffect(tiles, camera, words) {
        tiles.follow(
            snapshotFlow {
                val plan = tileZoomPlan(camera.zoom, density, MAP_ZOOMS)
                camera.tiles(plan.base.toInt(), null) + camera.tiles(plan.label.toInt(), words)
            },
        )
    }
    val gestures = if (onTap == null) Modifier else Modifier
        .pointerInput(camera) {
            detectTapGestures(
                onDoubleTap = { scope.launch { camera.zoomIn(it) } },
                onTap = onTap,
            )
        }
        .pointerInput(camera) { panAndZoom(camera, scope) }
    Spacer(
        modifier
            .background(colorScheme.surfaceContainerHighest)
            .clipToBounds()
            .onSizeChanged { camera.size = it.toSize() }
            .then(gestures)
            .drawBehind {
                tiles.arrivals
                val filter = if (dark) NIGHT else null
                val plan = tileZoomPlan(camera.zoom, density, MAP_ZOOMS)
                camera.tiles(plan.base.toInt(), null).forEach { tile(camera, tiles, it, filter) }
                camera.tiles(plan.label.toInt(), words).forEach { tile(camera, tiles, it, filter) }
                over()
            },
    )
}

/** One tile; until it comes, whatever we hold of the same ground, larger or smaller. */
private fun DrawScope.tile(camera: MapCamera, tiles: Tiles, key: TileKey, filter: ColorFilter?) {
    val (z, x, y) = key.id
    val count = (1 shl z).toDouble()
    // Whole pixels, taken from both edges, so neighbours meet with no seam.
    fun corner(x: Int, y: Int, count: Double) =
        camera.at(x / count, y / count).let { IntOffset(it.x.roundToInt(), it.y.roundToInt()) }
    fun put(image: ImageBitmap, from: IntOffset, side: Int, a: IntOffset, b: IntOffset) =
        drawImage(
            image, from, IntSize(side, side), a, IntSize(b.x - a.x, b.y - a.y),
            colorFilter = filter, filterQuality = FilterQuality.Medium,
        )
    val a = corner(x, y, count)
    val b = corner(x + 1, y + 1, count)
    tiles[key]?.let { return put(it, IntOffset.Zero, it.width, a, b) }
    // Words at another size would collide with the right ones next door.
    if (key.words != null) return
    val finer = (0..3).mapNotNull { i ->
        val id = TileId(z + 1, x * 2 + i % 2, y * 2 + i / 2)
        tiles[TileKey(id, null)]?.let { id to it }
    }
    if (finer.size < 4) {
        for (up in 1..4) {
            val image = tiles[TileKey(TileId(z - up, x shr up, y shr up), null)] ?: continue
            val side = image.width shr up
            val mask = (1 shl up) - 1
            put(image, IntOffset((x and mask) * side, (y and mask) * side), side, a, b)
            break
        }
    }
    finer.forEach { (id, image) ->
        put(image, IntOffset.Zero, image.width, corner(id.x, id.y, count * 2), corner(id.x + 1, id.y + 1, count * 2))
    }
}

/** Drag, pinch and fling. A drag starts only past the touch slop, so a tap stays a tap. */
private suspend fun PointerInputScope.panAndZoom(camera: MapCamera, scope: CoroutineScope) = awaitEachGesture {
    val down = awaitFirstDown(requireUnconsumed = false)
    scope.launch { camera.hold() }
    val speed = VelocityTracker()
    speed.addPosition(down.uptimeMillis, down.position)
    var travelled = Offset.Zero
    var stretched = 1f
    var moving = false
    var fingers = 1
    while (true) {
        val event = awaitPointerEvent()
        val pressed = event.changes.filter { it.pressed }
        if (pressed.isEmpty()) break
        val pan = event.calculatePan()
        val zoom = event.calculateZoom()
        if (!moving) {
            travelled += pan
            stretched *= zoom
            val stretch = abs(1 - stretched) * event.calculateCentroidSize(useCurrent = false)
            moving = travelled.getDistance() > viewConfiguration.touchSlop || stretch > viewConfiguration.touchSlop
        }
        if (pressed.size != fingers) {
            // The middle of the fingers has jumped; what came before says nothing about their speed.
            fingers = pressed.size
            speed.resetTracking()
        }
        if (moving) {
            val about = event.calculateCentroid(useCurrent = false)
            if (about != Offset.Unspecified) camera.move(about, pan, zoom.toDouble())
            event.changes.forEach { if (it.positionChanged()) it.consume() }
        }
        if (fingers == 1) speed.addPosition(pressed[0].uptimeMillis, pressed[0].position)
    }
    if (!moving) return@awaitEachGesture
    val velocity = speed.calculateVelocity().let { Offset(it.x, it.y) }
    if (velocity.getDistance() > 200.dp.toPx()) scope.launch { camera.fling(velocity) }
}

/** The recipe of apps/web's `.map-tiles-invert`: inverted, its hues turned back, a little brighter. */
private val NIGHT = ColorFilter.colorMatrix(
    ColorMatrix(
        floatArrayOf(
            0.689f, -1.716f, -0.173f, 0f, 306f,
            -0.511f, -0.516f, -0.173f, 0f, 306f,
            -0.511f, -1.716f, 1.027f, 0f, 306f,
            0f, 0f, 0f, 1f, 0f,
        ),
    ),
)

/** The licence asks for the logo and this line on the face of every map, linked to its terms. */
@Composable
fun MapCredit(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val action = stringResource(R.string.mapAttributionAction)
    Row(
        modifier
            .clip(RoundedCornerShape(topStart = Radius.sm))
            .background(colorScheme.background.copy(alpha = 0.85f))
            .clickable(role = Role.Button) {
                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, DISCLAIMER.toUri())) }
            }
            .semantics(mergeDescendants = true) { contentDescription = action }
            .padding(horizontal = 6.dp, vertical = 3.dp),
        Arrangement.spacedBy(4.dp),
        Alignment.CenterVertically,
    ) {
        Image(painterResource(R.drawable.landsd_logo), null, Modifier.size(16.dp))
        Text(stringResource(R.string.mapAttribution), color = colorScheme.onSurfaceVariant, style = typography.bodySmall)
    }
}

private const val DISCLAIMER = "https://api.portal.hkmapservice.gov.hk/disclaimer"
