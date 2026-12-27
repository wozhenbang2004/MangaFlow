package dev.mangaflow.galgame

import dev.mangaflow.json.JSONObject
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.StandardOpenOption.CREATE_NEW
import java.nio.file.StandardOpenOption.WRITE
import java.nio.file.attribute.BasicFileAttributes
import java.nio.file.attribute.FileTime
import java.text.Normalizer
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlin.coroutines.CoroutineContext

private const val SaveManifest = "kayo-galgame-save.json"
private const val SaveComplete = "kayo-galgame-save.complete"
private const val SaveFormat = "kayo-galgame-save-v1"
private const val SaveFiles = "files/"
private const val MaxManifestBytes = 4096

internal suspend fun writeGalSaveArchive(
    target: OutputStream,
    backups: GalSaveSnapshots,
    backupId: String,
    gameTitle: String,
    cloudPairing: String? = null,
) {
    val (backup, source) = backups.payload(backupId)
    val manifest = JSONObject().put("format", SaveFormat).put("title", backup.sourceTitle ?: gameTitle)
        .put("createdAt", backup.createdAt).put("fileCount", backup.fileCount).put("preRestore", backup.preRestore)
        .putSaveInfo(backup)
    if (cloudPairing != null) manifest.put("cloudPairing", cloudPairing)
    val job = currentCoroutineContext()
    val limit = GalSaveCopyLimit()
    val names = hashSetOf<String>()
    ZipOutputStream(target.buffered()).use { zip ->
        zip.putNextEntry(ZipEntry(SaveManifest))
        zip.write(manifest.toString().encodeToByteArray())
        zip.closeEntry()
        Files.walkFileTree(source, object : SimpleFileVisitor<Path>() {
            override fun preVisitDirectory(directory: Path, attrs: BasicFileAttributes): FileVisitResult {
                job.ensureActive()
                if (directory == source) return FileVisitResult.CONTINUE
                check(directory.toRealPath() == directory) { "备份含有不能导出的目录。" }
                limit.visit()
                val name = archiveSaveName(source, directory, names)
                zip.putNextEntry(ZipEntry("${SaveFiles}$name/"))
                zip.closeEntry()
                return FileVisitResult.CONTINUE
            }

            override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                job.ensureActive()
                check(attrs.isRegularFile && file.toRealPath() == file) { "备份含有不能导出的文件。" }
                limit.visit()
                val name = archiveSaveName(source, file, names)
                zip.putNextEntry(ZipEntry("${SaveFiles}$name").apply { time = attrs.lastModifiedTime().toMillis() })
                Files.newInputStream(file, NOFOLLOW_LINKS).use { input -> transferGalSaveArchiveBytes(input, zip, limit, job) }
                zip.closeEntry()
                limit.addFile(name)
                return FileVisitResult.CONTINUE
            }
        })
        check(limit.matches(backup)) { "备份内容校验失败，无法导出。" }
        zip.putNextEntry(ZipEntry(SaveComplete))
        zip.closeEntry()
    }
}

internal suspend fun readGalSaveArchive(
    source: InputStream, backups: GalSaveSnapshots, expectedCloudPairing: String? = null,
    cloudVersionKey: String? = null,
    beforePublish: () -> Unit = {},
): GalSaveBackup {
    val job = currentCoroutineContext()
    return ZipInputStream(source.buffered()).use { zip ->
        val manifest = readSaveManifest(zip, job)
        check(expectedCloudPairing == null || manifest.optString("cloudPairing") == expectedCloudPairing) {
            "这份云端存档属于另一组配对，已停止导入。"
        }
        val title = manifest.optString("title").trim().takeIf { it.length in 1..200 }
            ?: throw IllegalArgumentException("备份缺少作品名称。")
        val createdAt = manifest.optLong("createdAt")
        val expectedFiles = manifest.optInt("fileCount", -1)
        val protection = manifest.optBoolean("preRestore")
        val fingerprint = manifest.saveFingerprint()
        check(createdAt > 0 && expectedFiles in 0..20_000) { "备份时间或文件数量无效。" }
        backups.create(protection, title, createdAt, cloudVersionKey, edition = manifest.saveEdition(),
            beforePublish = beforePublish) { destination ->
            val limit = GalSaveCopyLimit()
            val names = hashSetOf<String>()
            while (true) {
                job.ensureActive()
                val entry = checkNotNull(zip.nextEntry) { "存档 ZIP 尚未写完或已损坏。" }
                if (entry.name == SaveComplete) {
                    check(!entry.isDirectory && zip.read() == -1) { "存档 ZIP 的完成标识无效。" }
                    zip.closeEntry()
                    check(zip.nextEntry == null) { "存档 ZIP 包含额外内容。" }
                    break
                }
                limit.visit()
                check(entry.name.startsWith(SaveFiles)) { "备份包含无法识别的文件。" }
                val rawName = entry.name.removePrefix(SaveFiles).let { if (entry.isDirectory) it.removeSuffix("/") else it }
                val parts = validatePortablePath(rawName, names)
                val target = parts.fold(destination) { parent, name -> parent.resolve(name) }
                check(Files.isDirectory(target.parent, NOFOLLOW_LINKS) && target.startsWith(destination)) {
                    "备份的目录结构无效。"
                }
                if (entry.isDirectory) {
                    check(zip.read() == -1) { "备份的目录结构无效。" }
                    Files.createDirectory(target)
                } else {
                    Files.newOutputStream(target, CREATE_NEW, WRITE).use { output ->
                        transferGalSaveArchiveBytes(zip, output, limit, job)
                    }
                    if (entry.time >= 0) Files.setLastModifiedTime(target, FileTime.fromMillis(entry.time))
                    limit.addFile(rawName)
                }
                zip.closeEntry()
            }
            check(limit.files == expectedFiles) { "备份中的文件数量不符。" }
            check(fingerprint == null || fingerprint == limit.fingerprint()) { "备份内容校验失败，未导入。" }
            limit
        }
    }
}

private fun readSaveManifest(zip: ZipInputStream, job: CoroutineContext): JSONObject {
    val entry = checkNotNull(zip.nextEntry) { "请选择漫流导出的 Galgame 存档 ZIP。" }
    check(entry.name == SaveManifest && !entry.isDirectory) { "请选择漫流导出的 Galgame 存档 ZIP。" }
    val bytes = ByteArrayOutputStream()
    val buffer = ByteArray(512)
    while (true) {
        job.ensureActive()
        val count = zip.read(buffer)
        if (count == -1) break
        check(bytes.size() + count <= MaxManifestBytes) { "存档备份的清单无效。" }
        bytes.write(buffer, 0, count)
    }
    zip.closeEntry()
    val manifest = JSONObject(bytes.toByteArray().decodeToString(throwOnInvalidSequence = true))
    check(manifest.optString("format") == SaveFormat) { "此版本不支持这个存档备份格式。" }
    return manifest
}

private fun archiveSaveName(root: Path, file: Path, names: MutableSet<String>): String {
    val name = root.relativize(file).joinToString("/") { it.toString() }
    validatePortablePath(name, names)
    return name
}

private val forbiddenSaveNames = Regex("(?i)(CON|PRN|AUX|NUL|COM[1-9¹²³]|LPT[1-9¹²³]|CONIN\\$|CONOUT\\$)")
private val forbiddenSaveCharacters = setOf('<', '>', ':', '"', '|', '?', '*', '\\')

private fun validatePortablePath(name: String, names: MutableSet<String>): List<String> {
    val parts = name.split('/')
    check(name.length in 1..1024 && parts.size <= 40 && parts.all { part ->
        part.length in 1..255 && !part.endsWith('.') && !part.endsWith(' ') &&
            !forbiddenSaveNames.matches(part.substringBefore('.')) &&
            part.none { it in forbiddenSaveCharacters || it.isISOControl() }
    }) { "备份包含不能在设备间迁移的文件名。" }
    val key = Normalizer.normalize(name, Normalizer.Form.NFC).lowercase()
    check(names.add(key)) { "备份包含重名文件。" }
    return parts
}

private fun transferGalSaveArchiveBytes(
    input: InputStream,
    output: OutputStream,
    limit: GalSaveCopyLimit,
    job: CoroutineContext,
) {
    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
    while (true) {
        job.ensureActive()
        val count = input.read(buffer)
        if (count == -1) break
        limit.addBytes(buffer, count)
        output.write(buffer, 0, count)
    }
}
