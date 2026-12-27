package dev.mangaflow.galgame

import dev.mangaflow.json.JSONObject
import dev.mangaflow.platform.randomUuid
import dev.mangaflow.platform.wallTimeMillis
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.security.MessageDigest
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** Backups are published only after the complete payload and its metadata are on disk. */
internal class GalSaveSnapshots(dataDirectory: Path, gameId: String) {
    private val directory = dataDirectory.resolve("galgame-saves-v1").resolve(galBackupDirectoryName(gameId))

    suspend fun list(): GalSaveInventory {
        val job = currentCoroutineContext()
        if (Files.notExists(directory, NOFOLLOW_LINKS)) return GalSaveInventory(emptyList(), 0)
        check(Files.isDirectory(directory, NOFOLLOW_LINKS) && directory.toRealPath() == directory) { "存档备份目录不可用。" }
        val visible = mutableListOf<GalSaveBackup>()
        var unreadable = 0
        Files.newDirectoryStream(directory).use { entries ->
            for (path in entries) {
                job.ensureActive()
                // Unpublished .pending-* directories never represent a recoverable snapshot.
                if (!galBackupId.matches(path.fileName.toString())) continue
                val backup = read(path)
                if (backup == null) unreadable++ else visible += backup
            }
        }
        return GalSaveInventory(visible.sortedWith(compareByDescending<GalSaveBackup> { it.addedAt }
            .thenByDescending { it.createdAt }.thenBy { it.id }), unreadable)
    }

    fun payload(backupId: String): Pair<GalSaveBackup, Path> {
        require(galBackupId.matches(backupId)) { "无法识别存档备份。" }
        val snapshot = directory.resolve(backupId)
        val backup = checkNotNull(read(snapshot)) { "无法读取这份存档备份。" }
        return backup to snapshot.resolve("files")
    }

    suspend fun create(
        preRestore: Boolean,
        sourceTitle: String? = null,
        sourceCreatedAt: Long? = null,
        cloudVersionKey: String? = null,
        copy: suspend (Path) -> GalSaveCopyLimit,
    ): GalSaveBackup {
        Files.createDirectories(directory)
        check(directory.toRealPath() == directory) { "应用存档备份目录不可用。" }
        val id = randomUuid()
        val pending = Files.createTempDirectory(directory, ".pending-")
        try {
            val payload = Files.createDirectory(pending.resolve("files"))
            val copied = copy(payload)
            check(copied.files > 0 || preRestore) { "该存档目录还没有文件。" }
            val now = wallTimeMillis()
            val backup = GalSaveBackup(id, sourceCreatedAt ?: now, copied.files, preRestore, sourceTitle, copied.bytes, now,
                cloudVersionKey)
            val metadata = JSONObject().put("createdAt", backup.createdAt).put("fileCount", copied.files)
                .put("preRestore", preRestore).put("sourceTitle", sourceTitle)
                .put("payloadBytes", copied.bytes).put("addedAt", now)
            if (cloudVersionKey != null) metadata.put("cloudVersion", cloudVersionKey)
            Files.write(pending.resolve("version-1"), metadata.toString().encodeToByteArray())
            Files.move(pending, directory.resolve(id), ATOMIC_MOVE)
            return backup
        } finally {
            discardGalSaveTemporary(pending)
        }
    }

    private fun read(snapshot: Path): GalSaveBackup? {
        val id = snapshot.fileName.toString()
        if (!galBackupId.matches(id) || !Files.isDirectory(snapshot.resolve("files"), NOFOLLOW_LINKS) ||
            !Files.isDirectory(snapshot, NOFOLLOW_LINKS)
        ) return null
        return runCatching {
            check(snapshot.toRealPath() == snapshot && snapshot.resolve("files").toRealPath() == snapshot.resolve("files"))
            val metadata = snapshot.resolve("version-1")
            check(Files.isRegularFile(metadata, NOFOLLOW_LINKS) && Files.size(metadata) < 4096)
            val stored = JSONObject(Files.readAllBytes(metadata).decodeToString())
            val createdAt = stored.optLong("createdAt")
            val fileCount = stored.optInt("fileCount", -1)
            val preRestore = stored.optBoolean("preRestore")
            val bytes = if (!stored.has("payloadBytes")) null else stored.optLong("payloadBytes", -1L)
            val addedAt = stored.optLong("addedAt", createdAt)
            check(createdAt > 0 && addedAt > 0 && fileCount in 0..20_000 && (fileCount > 0 || preRestore))
            check(bytes == null || bytes in 0L..(2L * 1024 * 1024 * 1024) && (fileCount > 0 || bytes == 0L))
            GalSaveBackup(id, createdAt, fileCount, preRestore, stored.optString("sourceTitle", null), bytes, addedAt,
                stored.optString("cloudVersion", null)?.takeIf(galCloudVersionKey::matches))
        }.getOrNull()
    }
}

internal fun galBackupDirectoryName(gameId: String): String =
    MessageDigest.getInstance("SHA-256").digest(gameId.encodeToByteArray()).galCloudHex()

private val galBackupId = Regex("[0-9a-fA-F]{8}-(?:[0-9a-fA-F]{4}-){3}[0-9a-fA-F]{12}")
private val galCloudVersionKey = Regex("[0-9a-f]{64}")

internal class GalSaveCopyLimit {
    var files: Int = 0
        private set
    private var entries = 0
    var bytes = 0L
        private set

    fun matches(backup: GalSaveBackup) =
        files == backup.fileCount && (backup.payloadBytes == null || bytes == backup.payloadBytes)

    fun visit() {
        check(++entries <= 20_000) { "存档目录内容过多，请选择该游戏的专用存档目录。" }
    }

    fun addFile() {
        files++
    }

    fun addBytes(count: Long) {
        bytes += count
        check(bytes <= 2L * 1024 * 1024 * 1024) { "存档目录超过 2 GB，请选择更具体的目录。" }
    }
}

internal fun discardGalSaveTemporary(directory: Path) {
    if (!Files.isDirectory(directory, NOFOLLOW_LINKS)) return
    runCatching {
        Files.walk(directory).use { entries ->
            entries.sorted(Comparator.reverseOrder()).forEach { Files.deleteIfExists(it) }
        }
    }
}
