package hk.nextbus.data

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteDriver
import hk.nextbus.kernel.I18nText
import java.io.ByteArrayOutputStream
import java.util.zip.Inflater
import java.util.zip.InflaterOutputStream
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class TileId(val z: Int, val x: Int, val y: Int)

/** What a shape on the map is, in the order they are painted. The same list as `KINDS` in build-map.mts. */
enum class MapKind {
    GREEN, WATER, PIER, STREAM, RUNWAY, BUILDING, SUBWAY_WALK, ROAD_TUNNEL, RAIL_TUNNEL, PATH, MINOR, MAJOR,
    HIGHWAY, RAIL, MINOR_BRIDGE, MAJOR_BRIDGE, HIGHWAY_BRIDGE, RAIL_BRIDGE, FOOTBRIDGE,
}

/** One area with its holes, or one line. [parts] are x, y, x, y… on a grid of [MapStore.GRID] across the tile. */
class MapShape(val kind: MapKind, val parts: List<IntArray>)

enum class PlaceKind { TOWN, STATION, AREA, VILLAGE, HILL, WATER }

/** [x] and [y] are fractions of the whole Mercator square. [from] is the zoom a place appears at. */
class MapPlace(val name: I18nText, val kind: PlaceKind, val from: Double, val x: Double, val y: Double)

/** One unbroken run of a street: x, y, x, y… as fractions of the whole Mercator square. */
class MapStreet(val name: I18nText, val trunk: Boolean, val line: DoubleArray)

/** The bundled map, `map.db`. Shapes without colours, and the words that go over them. */
class MapStore(
    private val driver: SQLiteDriver,
    private val path: String,
    io: CoroutineDispatcher = Dispatchers.IO,
) {
    private val confined = io.limitedParallelism(1)
    private var connection: SQLiteConnection? = null

    /** Null outside Hong Kong. */
    suspend fun tile(id: TileId): List<MapShape>? {
        val bytes = read {
            rows("SELECT shapes FROM tile WHERE z = ? AND x = ? AND y = ?", listOf(id.z, id.x, id.y).map(Int::toLong)) {
                it.bytes()
            }.firstOrNull()
        } ?: return null
        return withContext(Dispatchers.Default) { shapes(bytes) }
    }

    suspend fun places(): List<MapPlace> = read {
        rows("SELECT kind, from_zoom, x, y, name_en, name_tc FROM place ORDER BY pk") {
            val kind = PlaceKind.valueOf(it.text().uppercase())
            val from = it.real()
            val x = it.real()
            val y = it.real()
            MapPlace(it.name(), kind, from, x, y)
        }
    }

    suspend fun streets(): List<MapStreet> = read {
        rows("SELECT trunk, name_en, name_tc, line FROM street JOIN street_line ON street_pk = pk") {
            val trunk = it.int() == 1
            MapStreet(it.name(), trunk, line(it.bytes()))
        }
    }

    private suspend fun <T> read(block: SQLiteConnection.() -> T): T = withContext(confined) {
        (connection ?: open().also { connection = it }).block()
    }

    private fun open(): SQLiteConnection {
        val db = driver.open(path)
        val version = db.rows("PRAGMA user_version") { it.int() }.first()
        if (version != SCHEMA_VERSION) {
            db.close()
            error("map schema $version, expected $SCHEMA_VERSION")
        }
        return db
    }

    companion object {
        /** `SCHEMA_VERSION` in apps/edge/scripts/build-map.mts. */
        private const val SCHEMA_VERSION = 1

        /** The zooms a tile is kept at. */
        val LEVELS = listOf(10, 12, 14, 15)

        /** Units along a tile's side. */
        const val GRID = 4096

        /** The Government gives its names in Traditional Chinese only, as the stops' feed does. */
        private fun Row.name(): I18nText {
            val english = text()
            val chinese = text().ifEmpty { english }
            return I18nText(english, chinese, chinese)
        }

        internal fun shapes(deflated: ByteArray): List<MapShape> {
            val inflated = ByteArrayOutputStream(deflated.size * 4)
            InflaterOutputStream(inflated, Inflater(true)).use { it.write(deflated) }
            val from = Varints(inflated.toByteArray())
            return buildList {
                while (from.more) {
                    val kind = MapKind.entries[from.byte()]
                    var x = 0
                    var y = 0
                    add(
                        MapShape(
                            kind,
                            List(from.count()) {
                                IntArray(from.count() * 2).also { part ->
                                    for (i in part.indices step 2) {
                                        x += from.step()
                                        y += from.step()
                                        part[i] = x
                                        part[i + 1] = y
                                    }
                                }
                            },
                        ),
                    )
                }
            }
        }

        internal fun line(packed: ByteArray): DoubleArray {
            val from = Varints(packed)
            val points = ArrayList<Double>()
            var x = 0L
            var y = 0L
            while (from.more) {
                x += from.long()
                y += from.long()
                points += x / WORLD
                points += y / WORLD
            }
            return points.toDoubleArray()
        }

        private const val WORLD = (1 shl 30).toDouble()
    }
}

private class Varints(private val bytes: ByteArray) {
    private var at = 0
    val more get() = at < bytes.size

    fun byte() = bytes[at++].toInt()

    private fun raw(): Long {
        var value = 0L
        var shift = 0
        while (true) {
            val next = bytes[at++].toLong()
            value = value or ((next and 127) shl shift)
            if (next >= 0) return value
            shift += 7
        }
    }

    fun count() = raw().toInt()

    /** Zigzag: 0, -1, 1, -2, 2… */
    fun long() = raw().let { (it ushr 1) xor -(it and 1) }

    fun step() = long().toInt()
}
