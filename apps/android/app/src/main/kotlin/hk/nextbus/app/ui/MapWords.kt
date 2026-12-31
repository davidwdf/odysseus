// The names on the map: which of them fit, and where.
package hk.nextbus.app.ui

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import hk.nextbus.data.MapPlace
import hk.nextbus.data.MapStreet
import hk.nextbus.data.PlaceKind
import hk.nextbus.kernel.I18nText
import hk.nextbus.kernel.Locale
import hk.nextbus.kernel.worldScale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/** A part of the world, as fractions of the whole Mercator square. */
data class MapView(val west: Double, val north: Double, val east: Double, val south: Double)

enum class WordKind(val dp: Float, val bold: Boolean = false, val italic: Boolean = false) {
    TOWN(14f, bold = true), STATION(11.5f, bold = true), AREA(12f), WATER(11f, italic = true),
    TRUNK(10.5f), STREET(10.5f), VILLAGE(11f), HILL(10.5f, italic = true);

    /** How far below its place the name goes, in dp: a station has its dot there. */
    val drop get() = if (this == STATION) dp else 0f

    fun brush(density: Float) = Paint(Paint.ANTI_ALIAS_FLAG).also {
        it.textSize = dp * density
        it.textAlign = Paint.Align.CENTER
        it.typeface = Typeface.create(
            if (bold) "sans-serif-medium" else "sans-serif",
            if (italic) Typeface.ITALIC else Typeface.NORMAL,
        )
    }
}

/** Half a station's dot and its halo, in dp. */
private const val DOT = 3.4f

/** A name in its place. [x] and [y] are the middle of it, as fractions of the whole Mercator square. */
class Word(val text: String, val kind: WordKind, val x: Double, val y: Double, val degrees: Float)

class MapWords(private val places: List<MapPlace>, streets: List<MapStreet>) {
    private class Street(val street: MapStreet) {
        val name get() = street.name
        val line get() = street.line
        val xs = line.indices.step(2).map { line[it] }
        val ys = line.indices.step(2).map { line[it + 1] }
        val west = xs.min()
        val east = xs.max()
        val north = ys.min()
        val south = ys.max()
        val length = (1 until xs.size).sumOf { hypot(xs[it] - xs[it - 1], ys[it] - ys[it - 1]) }
    }

    /** The longest first: they are the ones a rider steers by. */
    private val streets = streets.map(::Street).sortedWith(compareBy({ !it.street.trunk }, { -it.length }))

    /** The names to show in [view] at [zoom], the most useful first, none on top of another. */
    fun lay(view: MapView, zoom: Double, density: Float, locale: Locale): List<Word> {
        val span = worldScale(zoom) * density
        val taken = ArrayList<RectF>()
        val said = HashMap<String, MutableList<Pair<Float, Float>>>()
        val out = ArrayList<Word>()
        val brushes = WordKind.entries.associateWith { it.brush(density) }

        /** Takes the room for a name, or says there is none. */
        fun place(text: String, kind: WordKind, x: Double, y: Double, angle: Double): Boolean {
            val at = Pair(((x - view.west) * span).toFloat(), ((y - view.north) * span).toFloat())
            val again = said[text].orEmpty()
            if (again.any { hypot(it.first - at.first, it.second - at.second) < REPEAT * density }) return false
            val half = brushes.getValue(kind).measureText(text) / 2
            val tall = kind.dp * density * 0.75f
            // A slanted name is a row of small boxes, so two that cross at a corner do not both go.
            val steps = if (angle == 0.0) 1 else (half / tall).toInt().coerceAtLeast(1)
            val boxes = List(steps) { i ->
                val along = if (steps == 1) 0.0 else (i * 2.0 / (steps - 1) - 1) * (half - tall)
                val cx = at.first + (along * cos(angle)).toFloat()
                val cy = at.second + (along * sin(angle)).toFloat()
                val wide = if (steps == 1) half else tall
                RectF(cx - wide, cy - (if (kind.drop > 0) DOT * density else tall), cx + wide, cy + kind.drop * density + tall)
            }
            if (boxes.any { box -> taken.any { RectF.intersects(it, box) } }) return false
            taken += boxes
            said.getOrPut(text) { mutableListOf() } += at
            out += Word(text, kind, x, y, (angle * 180 / PI).toFloat())
            return true
        }

        fun places(kind: PlaceKind, word: WordKind, until: Double = 99.0) {
            if (zoom > until) return
            for (it in places) {
                if (it.kind != kind || zoom < it.from) continue
                if (it.x < view.west || it.x > view.east || it.y < view.north || it.y > view.south) continue
                place(it.name[locale], word, it.x, it.y, 0.0)
            }
        }

        fun streets(trunk: Boolean) {
            val kind = if (trunk) WordKind.TRUNK else WordKind.STREET
            for (street in streets) {
                if (street.street.trunk != trunk) continue
                if (street.east < view.west || street.west > view.east || street.south < view.north || street.north > view.south) continue
                val text = street.name[locale]
                val room = street.length * span
                val need = brushes.getValue(kind).measureText(text)
                if (room < need) continue
                // Counted from the middle of the street, so a name does not wander as the map is dragged.
                val every = 2 * REPEAT * density
                val times = ((room / 2 - need / 2) / every).toInt()
                for (i in -times..times) {
                    val middle = room / 2 + i * every
                    for (shift in SHIFTS) {
                        val from = middle + shift * need - need / 2
                        if (from < 0 || from + need > room) continue
                        val (x, y, angle) = straight(street.line, from / span, (from + need) / span, 3 * density / span) ?: continue
                        if (place(text, kind, x, y, angle)) break
                    }
                }
            }
        }

        places(PlaceKind.TOWN, WordKind.TOWN, until = 14.5)
        if (zoom >= 13) places(PlaceKind.STATION, WordKind.STATION)
        places(PlaceKind.AREA, WordKind.AREA, until = 16.0)
        if (zoom >= 13) streets(trunk = true)
        places(PlaceKind.WATER, WordKind.WATER)
        if (zoom >= 14.5) streets(trunk = false)
        places(PlaceKind.VILLAGE, WordKind.VILLAGE)
        places(PlaceKind.HILL, WordKind.HILL)
        return out
    }

    private companion object {
        /** The least distance between two of the same name, in dp. */
        const val REPEAT = 150f
        val SHIFTS = listOf(0.0, 0.7, -0.7, 1.4, -1.4)
    }
}

/**
 * The middle and the slant of [line] between two distances along it, or null where it bends more than
 * [slack] and a straight name would leave the road.
 */
internal fun straight(line: DoubleArray, from: Double, to: Double, slack: Double): Triple<Double, Double, Double>? {
    var gone = 0.0
    val xs = ArrayList<Double>()
    val ys = ArrayList<Double>()
    for (i in 2 until line.size step 2) {
        val dx = line[i] - line[i - 2]
        val dy = line[i + 1] - line[i - 1]
        val step = hypot(dx, dy)
        fun cut(at: Double) {
            xs += line[i - 2] + dx * (at - gone) / step
            ys += line[i - 1] + dy * (at - gone) / step
        }
        if (step > 0) {
            if (from in gone..gone + step && xs.isEmpty()) cut(from)
            if (to in gone..gone + step && xs.isNotEmpty()) {
                cut(to)
                break
            }
            if (xs.isNotEmpty()) cut(gone + step)
        }
        gone += step
    }
    if (xs.size < 2) return null
    val dx = xs.last() - xs.first()
    val dy = ys.last() - ys.first()
    val chord = hypot(dx, dy)
    if (chord < (to - from) * 0.95) return null
    if (xs.indices.any { abs(dx * (ys[it] - ys.first()) - dy * (xs[it] - xs.first())) / chord > slack }) return null
    // Read from the left, whichever way the street was drawn.
    val angle = if (dx < 0 || (dx == 0.0 && dy > 0)) atan2(-dy, -dx) else atan2(dy, dx)
    return Triple((xs.first() + xs.last()) / 2, (ys.first() + ys.last()) / 2, angle)
}

private operator fun I18nText.get(locale: Locale) = when (locale) {
    Locale.ZH_HANT -> zhHant
    Locale.ZH_HANS -> zhHans
    else -> en
}

/** Draws names in one theme, each with a halo of the land around it. */
class WordBrush(private val theme: MapStyle) {
    private val fills = WordKind.entries.associateWith { kind ->
        kind.brush(theme.density).apply { color = if (kind == WordKind.WATER) theme.waterWords else theme.words }
    }
    private val halos = fills.mapValues { (kind, fill) ->
        Paint(fill).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2.6f * theme.density
            strokeJoin = Paint.Join.ROUND
            color = if (kind == WordKind.WATER) theme.water else theme.land
            alpha = 215
        }
    }

    fun draw(canvas: Canvas, word: Word, x: Float, y: Float) {
        val fill = fills.getValue(word.kind)
        val dp = theme.density
        val drop = word.kind.drop * dp
        val base = y + drop - (fill.ascent() + fill.descent()) / 2
        canvas.save()
        if (word.degrees != 0f) canvas.rotate(word.degrees, x, y)
        canvas.drawText(word.text, x, base, halos.getValue(word.kind))
        canvas.drawText(word.text, x, base, fill)
        if (drop > 0) {
            canvas.drawCircle(x, y, DOT * dp, halos.getValue(word.kind))
            canvas.drawCircle(x, y, 2.8f * dp, fill)
        }
        canvas.restore()
    }
}
