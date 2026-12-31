// Paints the bundled map's shapes in the app's own colours.
package hk.nextbus.app.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme.colorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import hk.nextbus.data.MapKind
import hk.nextbus.data.MapShape
import hk.nextbus.data.MapStore
import hk.nextbus.data.TileId
import kotlin.math.log2

/** The side of a painted square, in pixels. */
const val TILE_PIXELS = 512

/** The map's colours, all from the app's scheme, and the pixels to a dp it is painted for. */
data class MapStyle(
    val land: Int,
    val water: Int,
    val green: Int,
    val building: Int,
    val minor: Int,
    val major: Int,
    val edge: Int,
    val rail: Int,
    val walk: Int,
    val words: Int,
    val waterWords: Int,
    val density: Float,
)

@Composable
fun mapStyle(): MapStyle {
    val scheme = colorScheme
    val density = LocalDensity.current.density
    return remember(scheme, density) { scheme.mapStyle(density) }
}

private fun ColorScheme.mapStyle(density: Float): MapStyle {
    val dark = surface.luminance() < 0.5f
    val land = if (dark) surfaceContainer else surfaceContainerHigh
    val water = if (dark) lerp(surface, primaryContainer, 0.28f) else lerp(surface, primary, 0.24f)
    return MapStyle(
        land = land.toArgb(),
        water = water.toArgb(),
        green = lerp(land, tertiaryContainer, if (dark) 0.15f else 0.32f).toArgb(),
        building = if (dark) lerp(land, surfaceContainerHighest, 0.55f).toArgb() else lerp(land, outlineVariant, 0.4f).toArgb(),
        minor = if (dark) surfaceContainerHighest.toArgb() else surface.toArgb(),
        major = if (dark) lerp(surfaceContainer, outline, 0.42f).toArgb() else surfaceContainerLowest.toArgb(),
        edge = if (dark) surfaceContainerLowest.toArgb() else lerp(outlineVariant, outline, 0.35f).toArgb(),
        rail = lerp(land, outline, 0.8f).toArgb(),
        walk = lerp(land, tertiary, if (dark) 0.6f else 0.55f).toArgb(),
        words = onSurfaceVariant.toArgb(),
        waterWords = lerp(water, if (dark) primary else onPrimaryContainer, 0.6f).toArgb(),
        density = density,
    )
}

/** The zoom at which a painted square's pixels are the screen's own. */
fun nativeZoom(z: Int, density: Float) = z - log2(density / 2)

/** Which of the kept levels has the right detail for a square at [z]. */
fun levelFor(z: Int, density: Float): Int {
    val zoom = nativeZoom(z, density)
    val wanted = when {
        zoom >= 14.6f -> 15
        zoom >= 13.2f -> 14
        zoom >= 11.2f -> 12
        else -> 10
    }
    return MapStore.LEVELS.last { it <= minOf(wanted, z) }
}

/** One kept tile's shapes, each kind as one path. */
class Ground(val id: TileId, shapes: List<MapShape>) {
    val paths: Map<MapKind, Path> = shapes.groupBy { it.kind }.mapValues { (kind, all) ->
        Path().apply {
            for (part in all.flatMap { it.parts }) {
                moveTo(part[0].toFloat(), part[1].toFloat())
                for (i in 2 until part.size step 2) lineTo(part[i].toFloat(), part[i + 1].toFloat())
                if (kind in AREAS) close()
            }
        }
    }
}

private val AREAS = setOf(MapKind.GREEN, MapKind.WATER, MapKind.PIER, MapKind.BUILDING)

/** How wide a line is, in dp, at zooms 10, 12, 14, 16 and 18. Nothing at 0. */
private fun width(kind: MapKind): FloatArray? = when (kind) {
    MapKind.HIGHWAY, MapKind.HIGHWAY_BRIDGE -> floatArrayOf(1.2f, 2f, 3.6f, 8f, 18f)
    MapKind.MAJOR, MapKind.MAJOR_BRIDGE, MapKind.ROAD_TUNNEL -> floatArrayOf(0.6f, 1.2f, 2.8f, 7f, 16f)
    MapKind.MINOR, MapKind.MINOR_BRIDGE -> floatArrayOf(0f, 0.4f, 1.3f, 5f, 12f)
    MapKind.PATH -> floatArrayOf(0f, 0f, 0.5f, 1.2f, 3f)
    MapKind.STREAM -> floatArrayOf(0f, 0f, 0.8f, 1.6f, 4f)
    MapKind.RUNWAY -> floatArrayOf(1.5f, 4f, 10f, 34f, 120f)
    MapKind.RAIL, MapKind.RAIL_TUNNEL, MapKind.RAIL_BRIDGE -> floatArrayOf(0.4f, 0.7f, 1f, 1.6f, 2.4f)
    MapKind.FOOTBRIDGE, MapKind.SUBWAY_WALK -> floatArrayOf(0f, 0f, 0.8f, 2.4f, 5.5f)
    else -> null
}

private fun FloatArray.at(zoom: Float): Float {
    val step = ((zoom - 10) / 2).coerceIn(0f, size - 1.001f)
    val i = step.toInt()
    return this[i] + (this[i + 1] - this[i]) * (step - i)
}

fun paintTile(id: TileId, ground: Ground?, style: MapStyle): ImageBitmap {
    val image = Bitmap.createBitmap(TILE_PIXELS, TILE_PIXELS, Bitmap.Config.ARGB_8888)
    image.eraseColor(style.land)
    if (ground != null) {
        val up = id.z - ground.id.z
        val scale = TILE_PIXELS.toFloat() / MapStore.GRID * (1 shl up)
        val canvas = Canvas(image)
        val mask = (1 shl up) - 1
        canvas.translate(-(id.x and mask) * TILE_PIXELS.toFloat(), -(id.y and mask) * TILE_PIXELS.toFloat())
        canvas.scale(scale, scale)
        // Neighbouring squares share these paths, and a path is not safe to draw from two threads.
        synchronized(ground) { canvas.paint(ground, style, nativeZoom(id.z, style.density), style.density / scale) }
    }
    return image.asImageBitmap().also { it.prepareToDraw() }
}

/** [dp] is one dp in the ground's own units. */
private fun Canvas.paint(ground: Ground, style: MapStyle, zoom: Float, dp: Float) {
    val brush = Paint(Paint.ANTI_ALIAS_FLAG)
    fun line(path: Path, color: Int, width: Float, cap: Paint.Cap = Paint.Cap.ROUND, dash: Float? = null) {
        brush.style = Paint.Style.STROKE
        brush.strokeJoin = Paint.Join.ROUND
        brush.strokeCap = cap
        brush.color = color
        brush.strokeWidth = width
        brush.pathEffect = dash?.let { DashPathEffect(floatArrayOf(it, it), 0f) }
        drawPath(path, brush)
    }
    for (kind in MapKind.entries) {
        val path = ground.paths[kind] ?: continue
        val color = when (kind) {
            MapKind.GREEN -> style.green
            MapKind.WATER, MapKind.STREAM -> style.water
            MapKind.PIER -> style.land
            MapKind.BUILDING -> style.building
            MapKind.ROAD_TUNNEL, MapKind.MINOR, MapKind.MINOR_BRIDGE, MapKind.RUNWAY, MapKind.PATH -> style.minor
            MapKind.MAJOR, MapKind.HIGHWAY, MapKind.MAJOR_BRIDGE, MapKind.HIGHWAY_BRIDGE -> style.major
            MapKind.RAIL, MapKind.RAIL_TUNNEL, MapKind.RAIL_BRIDGE -> style.rail
            MapKind.FOOTBRIDGE, MapKind.SUBWAY_WALK -> style.walk
        }
        val widths = width(kind)
        if (widths == null) {
            brush.style = Paint.Style.FILL
            brush.pathEffect = null
            brush.color = color
            drawPath(path, brush)
            continue
        }
        val width = widths.at(zoom) * dp
        if (width == 0f) continue
        when (kind) {
            MapKind.SUBWAY_WALK, MapKind.ROAD_TUNNEL -> line(path, color, width * 0.8f, Paint.Cap.BUTT, width.coerceAtLeast(3 * dp))
            MapKind.RAIL_TUNNEL -> line(path, color, width * 0.7f, Paint.Cap.BUTT, 3 * dp)
            MapKind.MINOR_BRIDGE, MapKind.MAJOR_BRIDGE, MapKind.HIGHWAY_BRIDGE, MapKind.RAIL_BRIDGE, MapKind.FOOTBRIDGE -> {
                // The edge is what says it passes over.
                if (zoom >= 13) line(path, style.edge, width + 1.6f * dp, Paint.Cap.BUTT)
                line(path, color, width)
            }
            else -> line(path, color, width)
        }
    }
}
