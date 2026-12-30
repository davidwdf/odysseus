package hk.nextbus.app

import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import hk.nextbus.data.MapSource
import hk.nextbus.data.TileId
import hk.nextbus.kernel.Locale
import java.io.IOException
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** [words] is the language of a label tile, or null for the map beneath it. */
data class TileKey(val id: TileId, val words: Locale?)

/** Tiles ready to draw, shared by every map in the app. Used from the main thread. */
class Tiles(private val source: MapSource) {
    private val held = object : LruCache<TileKey, ImageBitmap>(BYTES) {
        override fun sizeOf(key: TileKey, value: ImageBitmap) = value.width * value.height * 4
    }

    /** Changes as tiles arrive. Reading it is what makes a map draw again. */
    var arrivals by mutableIntStateOf(0)
        private set

    /** True while the last answer was a refusal, so the map can say why it is blank. */
    var failing by mutableStateOf(false)
        private set

    operator fun get(key: TileKey): ImageBitmap? = held[key]

    /** Fetches whatever is wanted, dropping what a moving map has already left behind. */
    suspend fun follow(wanted: Flow<List<TileKey>>) = coroutineScope {
        val asked = HashMap<TileKey, Job>()
        wanted.collect { keys ->
            val now = keys.toSet()
            asked.entries.removeAll { (key, job) -> (key !in now).also { if (it) job.cancel() } || job.isCompleted }
            keys.filter { it !in asked && held[it] == null }.forEach { asked[it] = load(it) }
        }
    }

    private fun CoroutineScope.load(key: TileKey) = launch {
        while (true) {
            val image = withContext(Dispatchers.Default) { read(key) }
            failing = image == null
            if (image != null) {
                held.put(key, image)
                arrivals++
                return@launch
            }
            delay(RETRY)
        }
    }

    private suspend fun read(key: TileKey): ImageBitmap? = try {
        val file = if (key.words == null) source.base(key.id) else source.labels(key.id, key.words)
        BitmapFactory.decodeByteArray(file, 0, file.size)?.asImageBitmap()
    } catch (e: CancellationException) {
        throw e
    } catch (_: IOException) {
        null
    }

    private companion object {
        const val BYTES = 64 * 1024 * 1024
        val RETRY = 20.seconds
    }
}
