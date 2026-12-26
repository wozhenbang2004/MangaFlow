package dev.mangaflow.galgame

import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

// Count logical file lengths without reading payloads. Never walk a game URI, a SAF tree,
// a custom install destination or a public download. Do not report a partial walk as a total.
internal suspend fun readGalManagedFiles(
    visibleGameIds: List<String>,
    roots: () -> Pair<Path, Path?>,
): GalManagedFiles? = withContext(Dispatchers.IO) {
    val job = currentCoroutineContext()
    try {
        val (data, privateData) = roots()
        val folders = mutableMapOf<String, Long>()
        var total = 0L
        fun size(parent: Path, name: String, byGame: Boolean = false): Long {
            job.ensureActive()
            if (Files.notExists(parent, NOFOLLOW_LINKS)) {
                // A new profile may not have an app directory yet. A missing drive is not empty.
                check(Files.isDirectory(checkNotNull(parent.toAbsolutePath().root), NOFOLLOW_LINKS))
                return 0L
            }
            val root = parent.toRealPath().resolve(name)
            if (Files.notExists(root, NOFOLLOW_LINKS)) return 0L
            check(Files.isDirectory(root, NOFOLLOW_LINKS) && root.toRealPath() == root)
            val before = total
            Files.walkFileTree(root, object : SimpleFileVisitor<Path>() {
                override fun preVisitDirectory(dir: Path, attrs: BasicFileAttributes): FileVisitResult {
                    job.ensureActive()
                    // In particular, do not descend through a Windows junction.
                    return if (!attrs.isSymbolicLink && !attrs.isOther && dir.toRealPath() == dir)
                        FileVisitResult.CONTINUE else FileVisitResult.SKIP_SUBTREE
                }

                override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                    job.ensureActive()
                    if (attrs.isRegularFile && !attrs.isSymbolicLink && !attrs.isOther) {
                        val length = attrs.size()
                        check(length in 0L..(Long.MAX_VALUE - total))
                        total += length
                        if (byGame && visibleGameIds.isNotEmpty() && file.nameCount > root.nameCount + 1) {
                            val key = file.getName(root.nameCount).toString()
                            folders[key] = (folders[key] ?: 0L) + length
                        }
                    }
                    return FileVisitResult.CONTINUE
                }
            })
            return total - before
        }
        val backups = size(data, "galgame-saves-v1", byGame = true)
        val linked = buildMap<String, Long> {
            for (gameId in visibleGameIds) {
                if (folders.isEmpty()) break
                job.ensureActive()
                folders.remove(galBackupDirectoryName(gameId))?.let { put(gameId, it) }
            }
        }
        if (privateData == null) {
            val installs = size(data, "galgame-library")
            val downloads = size(data, "galgame-downloads")
            GalManagedFiles(total, backups, linked, installs = installs, downloads = downloads)
        } else {
            // Android's default extraction root is on external media, outside this scope.
            val saves = size(data, "gal-html-snapshots") + size(data, "gal-renpy-snapshots") +
                size(data, "gal-web-snapshots") + size(privateData, "gal-native-saves")
            val engines = size(data, "galgame-runtime") + size(privateData, "galgame-web-cores") +
                size(privateData, "galgame-core-archives")
            GalManagedFiles(total, backups, linked, engineSaves = saves, engines = engines)
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        job.ensureActive()
        null
    }
}
