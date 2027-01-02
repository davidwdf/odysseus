package hk.nextbus.app.ui

import android.content.Intent
import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.EaseInOutCubic
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.SaverScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.toSize
import androidx.core.net.toUri
import hk.nextbus.app.R
import hk.nextbus.app.TileKey
import hk.nextbus.app.Tiles
import hk.nextbus.data.TileId
import hk.nextbus.kernel.LatLng
import hk.nextbus.kernel.TILE_SIZE
import hk.nextbus.kernel.ZoomRange
import hk.nextbus.kernel.boundsOf
import hk.nextbus.kernel.clampZoom
import hk.nextbus.kernel.latToWorldY
import hk.nextbus.kernel.lngToWorldX
import hk.nextbus.kernel.worldScale
import hk.nextbus.tokens.NextBusTokens.Motion
import hk.nextbus.tokens.NextBusTokens.Radius
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.log2
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

val LocalTiles = staticCompositionLocalOf<Tiles> { error("no tiles") }

/** How far out and in the map goes. */
val MAP_ZOOMS = ZoomRange(minZoom = 10.0, maxZoom = 19.0)

/** There is no map to see beyond Hong Kong. */
private val WEST = lngToWorldX(113.82, 1.0)
private val EAST = lngToWorldX(114.45, 1.0)
private val NORTH = latToWorldY(22.57, 1.0)
private val SOUTH = latToWorldY(22.14, 1.0)

/**
 * Where a map is looking. [x] and [y] are its centre, as fractions of the whole Mercator square: all of
 * Hong Kong until something better is known.
 */
@Stable
class MapCamera(private val density: Float) {
    var x by mutableDoubleStateOf((WEST + EAST) / 2)
        private set
    var y by mutableDoubleStateOf((NORTH + SOUTH) / 2)
        private set
    var zoom by mutableDoubleStateOf(MAP_ZOOMS.minZoom)
        private set
    var size by mutableStateOf(Size.Zero)
        internal set

    private val moves = MutatorMutex()

    /** Keeps the view through a turn of the phone. */
    class Keep(private val density: Float) : Saver<MapCamera, DoubleArray> {
        override fun SaverScope.save(value: MapCamera) = value.view.toArray()
        override fun restore(value: DoubleArray) = MapCamera(density).apply { cut(View(value)) }
    }

    /** The width of the whole square in pixels. */
    internal fun span(zoom: Double = this.zoom) = worldScale(zoom) * density

    fun at(place: LatLng): Offset = at(lngToWorldX(place.lng, 1.0), latToWorldY(place.lat, 1.0))

    fun at(x: Double, y: Double) = Offset(
        ((x - this.x) * span() + size.width / 2).toFloat(),
        ((y - this.y) * span() + size.height / 2).toFloat(),
    )

    /** A place to look from. [x] and [y] are its centre. */
    class View(val x: Double, val y: Double, val zoom: Double) {
        constructor(kept: DoubleArray) : this(kept[0], kept[1], kept[2])

        fun toArray() = doubleArrayOf(x, y, zoom)
    }

    val view get() = View(x, y, zoom)

    /** [place] in the middle of what [above] and [below] leave uncovered. */
    fun looking(place: LatLng, zoom: Double, above: Float, below: Float): View {
        val near = clampZoom(zoom, MAP_ZOOMS)
        return View(lngToWorldX(place.lng, 1.0), latToWorldY(place.lat, 1.0) + (below - above) / 2 / span(near), near)
    }

    /**
     * Everything in [places] at once, with [margin] pixels to spare on each side, clear of the [above] and
     * [below] that are covered. Null for no places.
     */
    fun framing(places: List<LatLng>, margin: Float, above: Float, below: Float, closest: Double = 17.0): View? {
        val bounds = boundsOf(places) ?: return null
        val west = lngToWorldX(bounds.west, 1.0)
        val east = lngToWorldX(bounds.east, 1.0)
        val north = latToWorldY(bounds.north, 1.0)
        val south = latToWorldY(bounds.south, 1.0)
        // A strip of map, on a small screen, cannot spare that much.
        val high = (size.height - above - below).coerceAtLeast(1f)
        val zoom = minOf(
            log2((size.width - 2 * margin) / ((east - west) * TILE_SIZE * density)),
            log2((high - 2 * margin.coerceAtMost(high / 4)) / ((south - north) * TILE_SIZE * density)),
            closest,
        )
        val near = clampZoom(zoom, MAP_ZOOMS)
        return View((west + east) / 2, (north + south) / 2 + (below - above) / 2 / span(near), near)
    }

    fun cut(to: View) {
        x = to.x
        y = to.y
        zoom = to.zoom
    }

    internal fun move(about: Offset, pan: Offset, scale: Double) {
        val next = clampZoom(zoom + log2(scale), MAP_ZOOMS)
        // What was under the fingers stays under them.
        val dx = (about.x - size.width / 2).toDouble()
        val dy = (about.y - size.height / 2).toDouble()
        x = (x + dx / span() - (dx + pan.x) / span(next)).coerceIn(WEST, EAST)
        y = (y + dy / span() - (dy + pan.y) / span(next)).coerceIn(NORTH, SOUTH)
        zoom = next
    }

    /** To another view, its middle crossing the screen steadily while the map grows around it. */
    suspend fun glide(to: View) = moves.mutate {
        val from = at(to.x, to.y) - Offset(size.width / 2, size.height / 2)
        val z0 = zoom
        // Too far to be followed by eye, and it would all have to be painted on the way.
        if (from.getDistance() / Math.pow(2.0, (z0 - to.zoom).coerceAtLeast(0.0)) > 4 * size.height) return@mutate cut(to)
        val time = Motion.slow * 2 + (abs(to.zoom - z0) * 150).toInt()
        animate(0f, 1f, animationSpec = tween(time, easing = EaseInOutCubic)) { at, _ ->
            zoom = z0 + (to.zoom - z0) * at
            val now = from * (1 - at)
            x = to.x - now.x / span()
            y = to.y - now.y / span()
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

/** The zoom of the painted squares nearest the screen's own size. */
private fun MapCamera.squares(density: Float) = (zoom + log2(density / 2)).roundToInt().coerceIn(10, 20)

/** The squares over the camera's view at zoom [z], nearest the middle first. */
private fun MapCamera.tiles(z: Int, style: MapStyle): List<TileKey> {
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
    return across.flatMap { x -> down.map { y -> TileKey(TileId(z, x, y), style) } }
        .sortedBy { abs(it.id.x - middleX) + abs(it.id.y - middleY) }
}

/** Has the squares under [camera] painted. For a map not on show yet, so that it opens whole. */
@Composable
fun PaintAhead(camera: MapCamera) {
    val tiles = LocalTiles.current
    val density = LocalDensity.current.density
    val style = mapStyle()
    LaunchedEffect(tiles, camera, style) {
        tiles.follow(snapshotFlow { camera.tiles(camera.squares(density), style) })
    }
}

/** What names are laid out for: a quarter zoom, and a third of a screen, at a time. */
private data class Reading(val zoom: Int, val column: Int, val row: Int, val size: Size)

private fun MapCamera.reading(): Reading? {
    if (size == Size.Zero) return null
    val step = (zoom * 4).roundToInt()
    val span = span(step / 4.0)
    return Reading(step, (x * span / (size.width / 3)).roundToInt(), (y * span / (size.height / 3)).roundToInt(), size)
}

/** Hong Kong, in the app's colours. */
@Composable
fun TileMap(
    camera: MapCamera,
    modifier: Modifier = Modifier,
    onTap: (Offset) -> Unit,
    /** Nothing of it can be seen, so nothing is drawn. */
    hidden: () -> Boolean = { false },
) {
    val tiles = LocalTiles.current
    val locale = appLocale()
    val density = LocalDensity.current.density
    val style = mapStyle()
    val scope = rememberCoroutineScope()
    val brush = remember(style) { WordBrush(style) }
    var words by remember { mutableStateOf(emptyList<Word>()) }
    PaintAhead(camera)
    LaunchedEffect(tiles, camera, locale, density) {
        snapshotFlow { camera.reading() }.collectLatest { reading ->
            if (reading == null) return@collectLatest
            val zoom = reading.zoom / 4.0
            val span = worldScale(zoom) * density
            val (width, height) = reading.size
            val x = reading.column * (width / 3) / span
            val y = reading.row * (height / 3) / span
            val view = MapView(x - width / span, y - height / span, x + width / span, y + height / span)
            val all = tiles.words()
            words = withContext(Dispatchers.Default) { all.lay(view, zoom, density, locale) }
        }
    }
    val tap by rememberUpdatedState(onTap)
    val gestures = Modifier
        .pointerInput(camera) {
            detectTapGestures(
                onDoubleTap = { scope.launch { camera.zoomIn(it) } },
                onTap = { tap(it) },
            )
        }
        .pointerInput(camera) { panAndZoom(camera, scope) }
    Spacer(
        modifier
            .background(Color(style.land))
            .clipToBounds()
            .onSizeChanged { camera.size = it.toSize() }
            .then(gestures)
            .drawBehind {
                if (hidden()) return@drawBehind
                tiles.arrivals
                camera.tiles(camera.squares(density), style).forEach { tile(camera, tiles, it) }
                drawIntoCanvas { canvas ->
                    for (word in words) {
                        val at = camera.at(word.x, word.y)
                        if (at.x < -200 || at.y < -200 || at.x > size.width + 200 || at.y > size.height + 200) continue
                        brush.draw(canvas.nativeCanvas, word, at.x, at.y)
                    }
                }
            },
    )
}

/** One square; until it is painted, whatever we hold of the same ground, larger or smaller. */
private fun DrawScope.tile(camera: MapCamera, tiles: Tiles, key: TileKey) {
    val (z, x, y) = key.id
    val count = (1 shl z).toDouble()
    // Whole pixels, taken from both edges, so neighbours meet with no seam.
    fun corner(x: Int, y: Int, count: Double) =
        camera.at(x / count, y / count).let { IntOffset(it.x.roundToInt(), it.y.roundToInt()) }
    fun put(image: ImageBitmap, from: IntOffset, side: Int, a: IntOffset, b: IntOffset) =
        drawImage(
            image, from, IntSize(side, side), a, IntSize(b.x - a.x, b.y - a.y),
            filterQuality = FilterQuality.Medium,
        )
    val a = corner(x, y, count)
    val b = corner(x + 1, y + 1, count)
    tiles[key]?.let { return put(it, IntOffset.Zero, it.width, a, b) }
    val finer = (0..3).mapNotNull { i ->
        val id = TileId(z + 1, x * 2 + i % 2, y * 2 + i / 2)
        tiles[TileKey(id, key.style)]?.let { id to it }
    }
    if (finer.size < 4) {
        for (up in 1..4) {
            val image = tiles[TileKey(TileId(z - up, x shr up, y shr up), key.style)] ?: continue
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

/** The licences ask for this line on the face of every map, linked to OpenStreetMap's own. */
@Composable
fun MapCredit(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    Text(
        stringResource(R.string.mapCredit),
        modifier
            .clip(RoundedCornerShape(Radius.sm))
            .background(Color(mapStyle().land).copy(alpha = 0.75f))
            .clickable(role = Role.Button) {
                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, OPENSTREETMAP.toUri())) }
            }
            .padding(horizontal = 6.dp, vertical = 2.dp),
        color = colorScheme.onSurfaceVariant,
        style = typography.bodySmall.copy(fontSize = 10.sp),
    )
}

const val OPENSTREETMAP = "https://www.openstreetmap.org/copyright"
