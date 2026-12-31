package hk.nextbus.app

import android.util.LruCache
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import hk.nextbus.app.ui.Ground
import hk.nextbus.app.ui.MapStyle
import hk.nextbus.app.ui.MapWords
import hk.nextbus.app.ui.levelFor
import hk.nextbus.app.ui.paintTile
import hk.nextbus.data.MapStore
import hk.nextbus.data.TileId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** One square of the map, painted in one theme for one kind of screen. */
data class TileKey(val id: TileId, val style: MapStyle)

/** The map painted and ready to draw, shared by every map in the app. Used from the main thread. */
class Tiles(private val map: Deferred<MapStore>) {
    private val held = object : LruCache<TileKey, ImageBitmap>(BYTES) {
        override fun sizeOf(key: TileKey, value: ImageBitmap) = value.width * value.height * 4
    }

    /** The shapes under the last few squares. Up to a few hundred kilobytes each. */
    private val grounds = LruCache<TileId, Ground>(16)
    private val reading = Mutex()
    private var words: MapWords? = null

    /** Changes as squares are painted. Reading it is what makes a map draw again. */
    var arrivals by mutableIntStateOf(0)
        private set

    operator fun get(key: TileKey): ImageBitmap? = held[key]

    suspend fun words(): MapWords = words ?: map.await().let { store ->
        val places = store.places()
        val streets = store.streets()
        withContext(Dispatchers.Default) { MapWords(places, streets) }.also { words = it }
    }

    /** Paints whatever is wanted, dropping what a moving map has already left behind. */
    suspend fun follow(wanted: Flow<List<TileKey>>) = coroutineScope {
        val asked = HashMap<TileKey, Job>()
        wanted.collect { keys ->
            val now = keys.toSet()
            asked.entries.removeAll { (key, job) -> (key !in now).also { if (it) job.cancel() } || job.isCompleted }
            keys.filter { it !in asked && held[it] == null }.forEach { asked[it] = paint(it) }
        }
    }

    private fun CoroutineScope.paint(key: TileKey) = launch {
        val image = withContext(painters) {
            val ground = ground(key.id, levelFor(key.id.z, key.style.density))
            paintTile(key.id, ground, key.style)
        }
        held.put(key, image)
        arrivals++
    }

    /** The shapes under [id], from the finest level kept there up to [level]. Null outside Hong Kong. */
    private suspend fun ground(id: TileId, level: Int): Ground? = reading.withLock {
        MapStore.LEVELS.filter { it <= level }.asReversed().firstNotNullOfOrNull { z ->
            val up = id.z - z
            val from = TileId(z, id.x shr up, id.y shr up)
            grounds[from] ?: map.await().tile(from)?.let { Ground(from, it).also { ground -> grounds.put(from, ground) } }
        }
    }

    private companion object {
        const val BYTES = 64 * 1024 * 1024
        val painters = Dispatchers.Default.limitedParallelism(3)
    }
}
