package hk.nextbus.data

import java.io.File
import java.io.InputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Copies the bundled dataset out of the APK, because SQLite needs a real file.
 *
 * [version] names the bundled copy; the package's `lastUpdateTime` will do. A new version replaces the
 * old file whole. The rename is atomic, so a copy cut short is never opened.
 */
suspend fun installDataset(dir: File, version: String, open: () -> InputStream): File =
    withContext(Dispatchers.IO) {
        val target = File(dir, "nextbus-$version.db")
        if (!target.isFile) {
            dir.mkdirs()
            val partial = File.createTempFile("nextbus-", ".partial", dir)
            try {
                open().use { from -> partial.outputStream().use(from::copyTo) }
                check(partial.renameTo(target)) { "could not install $target" }
            } finally {
                partial.delete()
            }
        }
        dir.listFiles { file -> file != target && file.name.matches(Regex("nextbus-.*\\.db")) }
            ?.forEach { it.delete() }
        target
    }
