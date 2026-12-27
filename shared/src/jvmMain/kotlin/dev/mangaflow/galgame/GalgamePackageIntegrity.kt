package dev.mangaflow.galgame

import java.io.InputStream
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.security.MessageDigest
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.CancellationException

/** For Android the procfs descriptor refers to the same opened file that the archive
 * reader receives. Never verify the result of a separate content-provider request. */
internal suspend fun GalDownloadedFile.verifyArchive(path: Path, descriptor: Boolean = false) {
    val info = try {
        val size = Files.size(path).takeIf { it > 0L } ?: throw GalPackageUnavailable()
        if (sha256 == null || bytes != null && bytes != size) GalPackageInfo(size)
        else (if (descriptor) Files.newInputStream(path) else Files.newInputStream(path, NOFOLLOW_LINKS))
            .use { it.galPackageInfo(bytes) }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        throw GalPackageUnavailable()
    }
    if (info == null) throw GalPackageUnavailable()
    if (issue(info, verified = true) != null) throw GalPackageChanged()
}

/** Used only after an explicit check, launch or extraction. A restart scans metadata,
 * never the contents of a potentially multi-gigabyte game library. */
internal suspend fun InputStream.galPackageInfo(expectedBytes: Long?): GalPackageInfo? {
    val job = currentCoroutineContext()
    val digest = MessageDigest.getInstance("SHA-256")
    val buffer = ByteArray(128 * 1024)
    var length = 0L
    while (true) {
        job.ensureActive()
        val count = read(buffer)
        if (count < 0) break
        length += count
        if (length > (expectedBytes ?: GAL_PACKAGE_LIMIT)) return GalPackageInfo(length)
        digest.update(buffer, 0, count)
    }
    if (length == 0L) return null
    return GalPackageInfo(length, digest.digest().galCloudHex())
}
