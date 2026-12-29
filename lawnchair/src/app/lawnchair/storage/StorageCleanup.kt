package app.lawnchair.storage

import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal fun lowStorage(available: Long, total: Long): Boolean = total > 0 && available >= 0 && available < minOf(total / 20, 5_000_000_000L)

internal data class CleanupResult(val bytes: Long, val failed: Boolean = false)

// The terminal also uses cacheDir. Never walk that tree or delete the cache root.
// The updater names downloads by version and only offers versions above the installed one.
internal class StorageCleanup(
    cacheDir: File,
    private val installed: Long,
    private val imageBytes: () -> Long,
    private val clearImages: () -> Unit,
) {
    private val updates = File(cacheDir, "updates").toPath()
    private val installer = Regex("""openclaw-launcher-([1-9][0-9]*)\.apk(?:\.part)?""")

    suspend fun inspect(): CleanupResult = run(clear = false)

    suspend fun clear(): CleanupResult = run(clear = true)

    private suspend fun run(clear: Boolean) = lock.withLock {
        var failed = false
        var bytes = 0L
        runCatching {
            val size = imageBytes()
            if (clear && size > 0) clearImages()
            bytes += if (clear) (size - imageBytes()).coerceAtLeast(0) else size
        }.onFailure { failed = true }

        runCatching {
            if (!Files.isDirectory(updates, NOFOLLOW_LINKS)) return@runCatching
            Files.newDirectoryStream(updates).use { files ->
                for (file in files) {
                    val match = installer.matchEntire(file.fileName.toString()) ?: continue
                    val version = match.groupValues[1].toLongOrNull() ?: continue
                    if (version > installed || !Files.isRegularFile(file, NOFOLLOW_LINKS)) continue
                    runCatching {
                        val length = Files.size(file)
                        if (!clear || Files.deleteIfExists(file)) bytes += length
                    }.onFailure { failed = true }
                }
            }
        }.onFailure { failed = true }
        CleanupResult(bytes, failed)
    }

    private companion object {
        val lock = Mutex()
    }
}
