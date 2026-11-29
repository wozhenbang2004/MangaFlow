package dev.mangaflow.galgame

import android.os.ParcelFileDescriptor
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.file.Path
import me.zhanghai.android.libarchive.Archive
import me.zhanghai.android.libarchive.ArchiveEntry
import me.zhanghai.android.libarchive.ArchiveException

private const val ANDROID_RAR_BUFFER_BYTES = 64 * 1024
private const val ANDROID_RAR_ENCRYPTED_MESSAGE = "Android 当前无法提取加密的 RAR 压缩包。"

// The pinned libarchive RAR readers recognize encryption and reject it instead of decrypting.
@Suppress("UNUSED_PARAMETER")
internal fun extractGalRar(input: Path, password: String?, target: GalExtractionTarget) {
    target.checkActive()
    try {
        ParcelFileDescriptor.open(input.toFile(), ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
            extractAndroidRar(fd.fd, target)
        }
    } catch (error: ArchiveException) {
        if (error.message.orEmpty().contains("encrypt", ignoreCase = true)) {
            throw IOException(ANDROID_RAR_ENCRYPTED_MESSAGE, error)
        }
        throw error
    }
}

private fun extractAndroidRar(fd: Int, target: GalExtractionTarget) {
    val archive = Archive.readNew()
    check(archive != 0L) { "无法打开 RAR 压缩包。" }
    var failure: Throwable? = null
    try {
        Archive.readSupportFilterNone(archive)
        Archive.readSupportFormatRar(archive)
        Archive.readSupportFormatRar5(archive)
        Archive.readOpenFd(archive, fd, ANDROID_RAR_BUFFER_BYTES.toLong())
        val buffer = ByteBuffer.allocateDirect(ANDROID_RAR_BUFFER_BYTES)
        val bytes = ByteArray(ANDROID_RAR_BUFFER_BYTES)
        while (true) {
            target.checkActive()
            val entry = Archive.readNextHeader(archive)
            if (entry == 0L) break
            if (ArchiveEntry.isEncrypted(entry)) throw IOException(ANDROID_RAR_ENCRYPTED_MESSAGE)
            if (ArchiveEntry.hardlinkIsSet(entry) || ArchiveEntry.symlink(entry) != null) {
                throw IOException("RAR 压缩包包含不支持的链接条目。")
            }
            val path = ArchiveEntry.pathnameUtf8(entry)
                ?: ArchiveEntry.pathname(entry)?.decodeToString(throwOnInvalidSequence = true)
                ?: throw IOException("RAR 条目缺少可读取的文件名。")
            val size = if (ArchiveEntry.sizeIsSet(entry)) {
                ArchiveEntry.size(entry).takeIf { it >= 0 } ?: throw IOException("RAR 条目的大小无效。")
            } else {
                null
            }
            when (ArchiveEntry.filetype(entry)) {
                ArchiveEntry.AE_IFDIR -> {
                    if (size != null && size != 0L) throw IOException("RAR 目录条目包含数据。")
                    target.directory(path)
                }
                ArchiveEntry.AE_IFREG -> {
                    if (ArchiveEntry.nlink(entry) > 1L) throw IOException("RAR 压缩包包含不支持的硬链接。")
                    target.file(path, size) { output ->
                        while (true) {
                            target.checkActive()
                            buffer.clear()
                            Archive.readData(archive, buffer)
                            val count = buffer.position()
                            if (count == 0) break
                            buffer.flip()
                            buffer.get(bytes, 0, count)
                            output.write(bytes, 0, count)
                        }
                    }
                }
                else -> throw IOException("RAR 压缩包包含不支持的特殊条目。")
            }
        }
        target.checkActive()
    } catch (error: Throwable) {
        failure = error
        throw error
    } finally {
        try {
            Archive.readFree(archive)
        } catch (closeError: Throwable) {
            val original = failure
            if (original == null) throw closeError
            original.addSuppressed(closeError)
        }
    }
}
