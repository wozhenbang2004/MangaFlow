package dev.mangaflow.galgame

import dev.mangaflow.json.JSONObject
import dev.mangaflow.platform.randomUuid
import dev.mangaflow.platform.wallTimeMillis
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.security.MessageDigest

/** Backups are published only after the complete payload and its metadata are on disk. */
internal class GalSaveSnapshots(dataDirectory: Path, gameId: String) {
    private val directory = dataDirectory.resolve("galgame-saves-v1")
        .resolve(MessageDigest.getInstance("SHA-256").digest(gameId.encodeToByteArray())
            .joinToString("") { byte -> "%02x".format(byte.toInt() and 255) })

    fun list(): List<GalSaveBackup> {
        if (!Files.isDirectory(directory, NOFOLLOW_LINKS)) return emptyList()
        return Files.newDirectoryStream(directory).use { entries ->
            entries.mapNotNull { read(it) }.sortedByDescending { it.createdAt }
        }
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
        copy: suspend (Path) -> Int,
    ): GalSaveBackup {
        Files.createDirectories(directory)
        check(directory.toRealPath() == directory) { "应用存档备份目录不可用。" }
        val id = randomUuid()
        val pending = Files.createTempDirectory(directory, ".pending-")
        try {
            val payload = Files.createDirectory(pending.resolve("files"))
            val count = copy(payload)
            check(count > 0 || preRestore) { "该存档目录还没有文件。" }
            val backup = GalSaveBackup(id, sourceCreatedAt ?: wallTimeMillis(), count, preRestore, sourceTitle)
            val metadata = JSONObject().put("createdAt", backup.createdAt).put("fileCount", count)
                .put("preRestore", preRestore).put("sourceTitle", sourceTitle)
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
            check(createdAt > 0 && fileCount in 0..20_000)
            GalSaveBackup(id, createdAt, fileCount, stored.optBoolean("preRestore"), stored.optString("sourceTitle", null))
        }.getOrNull()
    }
}

private val galBackupId = Regex("[0-9a-fA-F]{8}-(?:[0-9a-fA-F]{4}-){3}[0-9a-fA-F]{12}")

internal class GalSaveCopyLimit {
    var files: Int = 0
        private set
    private var entries = 0
    private var bytes = 0L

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
