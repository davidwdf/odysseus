package hk.nextbus.data

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test

class MapStoreTest {
    private fun deflated(vararg bytes: Int) = ByteArrayOutputStream().also { out ->
        DeflaterOutputStream(out, Deflater(9, true)).use { it.write(ByteArray(bytes.size) { i -> bytes[i].toByte() }) }
    }.toByteArray()

    @Test
    fun `steps run on from one part to the next, and start again with each shape`() {
        // Water: (0,0) (100,0), then a hole at (99,-1). A path: (-1,64).
        val (water, path) = MapStore.shapes(deflated(1, 2, 2, 0, 0, 200, 1, 0, 1, 1, 1, 9, 1, 1, 1, 128, 1))
        assertEquals(MapKind.WATER, water.kind)
        assertArrayEquals(intArrayOf(0, 0, 100, 0), water.parts[0])
        assertArrayEquals(intArrayOf(99, -1), water.parts[1])
        assertEquals(MapKind.PATH, path.kind)
        assertArrayEquals(intArrayOf(-1, 64), path.parts.single())
    }

    @Test
    fun `the kinds are the emitter's, in its order`() {
        val source = File(System.getProperty("nextbus.map.emitter")).readText()
        val kinds = source.substringAfter("const KINDS = [").substringBefore("]")
            .split(',').map { it.trim(' ', '\n', '\'') }.filter { it.isNotEmpty() }
        assertEquals(kinds, MapKind.entries.map { it.name.lowercase().replace(Regex("_(.)")) { m -> m.groupValues[1].uppercase() } })
    }

    @Test
    fun `the shipped map knows Tai Chung Kiu Road and its footbridge`() = runBlocking<Unit> {
        val file = File(System.getProperty("nextbus.map"))
        assumeTrue(file.isFile, "no $file: run `pnpm map:build`")
        val store = MapStore(BundledSQLiteDriver(), file.path)
        val street = store.streets().first { it.name.en == "Tai Chung Kiu Road" }
        assertEquals("大涌橋路", street.name.zhHant)
        val (x, y) = street.line
        val shapes = store.tile(TileId(15, (x * 32768).toInt(), (y * 32768).toInt()))!!
        assertTrue(shapes.any { it.kind == MapKind.FOOTBRIDGE })
        assertTrue(store.places().any { it.kind == PlaceKind.TOWN && it.name.en == "Sha Tin" })
        assertNull(store.tile(TileId(15, 0, 0)))
    }
}
