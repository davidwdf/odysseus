package hk.nextbus.data

import java.io.File
import java.io.InputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Copies a bundled database out of the APK, because SQLite needs a real file.
 *
 * [name] says which one, and [version] which copy of it; the package's `lastUpdateTime` will do. A new version replaces the
 * old file whole. The rename is atomic, so a copy cut short is never opened.
 */
suspend fun installDataset(dir: File, name: String, version: String, open: () -> InputStream): File =
    withContext(Dispatchers.IO) {
        val target = File(dir, "$name-$version.db")
        if (!target.isFile) {
            dir.mkdirs()
            val partial = File.createTempFile("$name-", ".partial", dir)
            try {
                open().use { from -> partial.outputStream().use(from::copyTo) }
                check(partial.renameTo(target)) { "could not install $target" }
            } finally {
                partial.delete()
            }
        }
        dir.listFiles { file -> file != target && file.name.matches(Regex("$name-.*\\.db")) }
            ?.forEach { it.delete() }
        target
    }
