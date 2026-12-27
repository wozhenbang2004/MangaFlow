package dev.mangaflow.galgame

import dev.mangaflow.net.DownloadRouteException
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.platform.sha256
import dev.mangaflow.platform.storage.dataDirectory
import dev.mangaflow.storage.ReadingBackupFailure
import dev.mangaflow.storage.WebDavBackupConfig
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.channels.OverlappingFileLockException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Paths
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.nio.file.StandardOpenOption.CREATE
import java.nio.file.StandardOpenOption.WRITE
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

internal fun WebDavBackupConfig.galCollectionSegments(pairing: String): List<String> =
    remotePath.split('/').filter(String::isNotBlank).dropLast(1) + listOf("galgame-saves-v1", pairing)

// Exactly the namespace used for existing imported-version receipts. Rotating a
// password or changing route must not bypass an uncertain write to the same folder.
internal fun WebDavBackupConfig.galCollectionKey(pairing: String): String =
    sha256((listOf(endpoint, username) + galCollectionSegments(pairing))
        .joinToString("") { "${it.length}:$it" }.encodeToByteArray()).galCloudHex()

internal actual suspend fun pendingGalCloudUpload(
    context: PlatformContext, destination: WebDavBackupConfig, pairing: String,
): GalPendingUpload? = withContext(Dispatchers.IO) {
    GalCloudJournal(context, destination.galCollectionKey(pairing)).read()
}

private val receiptPattern = Regex("([a-f0-9]{64})\\|([1-9][0-9]{9,14})\\|([1-9][0-9]{0,11})")

/** An atomic, local write-ahead receipt for the one immutable PUT. The lock belongs
 * to this collection only and is released by the OS even after an abrupt exit. */
internal class GalCloudJournal(context: PlatformContext, collection: String) {
    private val folder = Paths.get(dataDirectory(context).path).toRealPath().resolve("galgame-cloud-pending-v1")
    private val marker = folder.resolve("$collection.pending")
    private val lock = folder.resolve("$collection.lock")

    fun read(): GalPendingUpload? = try {
        readMarker()
    } catch (_: Exception) {
        throw GalCloudRequestFailure("无法读取本机上传记录，已暂停上传。请检查存储权限与剩余空间。")
    }

    private fun readMarker(): GalPendingUpload? {
        if (Files.notExists(folder, NOFOLLOW_LINKS)) return null
        check(folder.toRealPath() == folder && Files.isDirectory(folder, NOFOLLOW_LINKS))
        if (Files.notExists(marker, NOFOLLOW_LINKS)) return null
        check(Files.isRegularFile(marker, NOFOLLOW_LINKS) && Files.size(marker) in 1L..128L)
        val fields = checkNotNull(receiptPattern.matchEntire(Files.readAllBytes(marker).decodeToString())).groupValues
        return GalPendingUpload(fields[1], fields[2].toLong(), fields[3].toLong())
    }

    fun requireCurrent(expected: GalPendingUpload?) {
        if (read() != expected) throw GalCloudRequestFailure("上传记录已变化，请先重新核对云端列表。")
    }

    private suspend fun exclusive(operation: suspend () -> Unit) {
        try {
            Files.createDirectories(folder)
            check(folder.toRealPath() == folder && Files.isDirectory(folder, NOFOLLOW_LINKS))
            FileChannel.open(lock, CREATE, WRITE, NOFOLLOW_LINKS).use { channel ->
                val acquired = try { channel.tryLock() } catch (_: OverlappingFileLockException) { null }
                if (acquired == null) throw GalCloudRequestFailure("同一配对组正在处理上传，请稍后再核对。")
                acquired.use {
                    currentCoroutineContext().ensureActive()
                    operation()
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: GalCloudRequestFailure) {
            throw failure
        } catch (failure: Exception) {
            if (failure is DownloadRouteException || failure is ReadingBackupFailure ||
                failure.message == "WebDAV 线路已更改，请刷新后重试。")
                throw failure
            throw GalCloudRequestFailure("无法核对或保存本机上传记录，请检查存储权限与剩余空间。")
        }
    }

    suspend fun confirm(expected: GalPendingUpload) = exclusive {
        requireCurrent(expected)
        Files.delete(marker)
    }

    suspend fun send(owner: GalCloudTransfer, pending: GalPendingUpload, put: suspend () -> Unit) = exclusive {
        // A previous result may be retired only after this exact record was
        // displayed, checked against the listing, then explicitly acknowledged.
        requireCurrent(owner.acknowledged)
        val temporary = Files.createTempFile(folder, ".staging-", ".tmp")
        try {
            val record = "${pending.versionKey}|${pending.startedAt}|${pending.bytes}"
            check(receiptPattern.matches(record))
            FileChannel.open(temporary, WRITE, NOFOLLOW_LINKS).use { out ->
                val buffer = ByteBuffer.wrap(record.encodeToByteArray())
                while (buffer.hasRemaining()) check(out.write(buffer) > 0)
                out.force(true)
            }
            currentCoroutineContext().ensureActive()
            Files.move(temporary, marker, ATOMIC_MOVE, REPLACE_EXISTING)
            requireCurrent(pending)
        } finally {
            runCatching { Files.deleteIfExists(temporary) }
        }
        try {
            currentCoroutineContext().ensureActive()
            put()
        } finally {
            // Preserve a server receipt even if cleanup fails. A leftover marker
            // only prompts another read and cannot cause another PUT.
            if (owner.publication.value != GalCloudPublication.UNCERTAIN) runCatching {
                requireCurrent(pending)
                Files.delete(marker)
            }
        }
    }
}
