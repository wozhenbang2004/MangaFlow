package dev.mangaflow.anime.cloud

import dev.mangaflow.net.DownloadRouteException
import dev.mangaflow.net.DownloadRouteSnapshot
import dev.mangaflow.platform.storage.StorageFile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** Only a provider with a bounded, version-checked original-file transfer can offer books. */
internal interface DriveBookProvider : CloudDriveProvider {
    fun currentRegistration(): Boolean
    suspend fun readBook(file: CloudFile, route: DownloadRouteSnapshot, target: StorageFile)
}

internal class DriveBookFailure(val reason: String) : IllegalStateException(reason)

internal fun String.driveBookLimit(): Long = when (substringAfterLast('.', "").lowercase()) {
    "epub" -> 80L
    "txt" -> 16L
    "cbz", "zip", "pdf" -> 1500L
    else -> 0L
} * 1024L * 1024L

/** A short-lived selection, never serialized or converted to a file URI. The provider
 * is the same registration that supplied the directory, even if an id is reused. */
internal class DriveBook(
    private val media: CloudMedia,
    private val account: CloudAccount,
    private val provider: DriveBookProvider,
    private val route: DownloadRouteSnapshot,
    private val file: CloudFile,
) {
    val name = file.name
    val size = requireNotNull(file.size)

    init {
        require(file.accountId == account.id && !file.directory && file.version.isNotBlank())
        require(size in 1L..name.driveBookLimit())
    }

    fun isCurrent(): Boolean = try {
        provider.currentRegistration() && media.account(account.id) == account && media.route() == route
    } catch (_: Exception) { false }

    private fun checkCurrent() {
        if (!isCurrent()) throw DriveBookFailure("网盘账号或线路已变化，请重新选择文件。")
    }

    suspend fun copyTo(target: StorageFile, limit: Long): Long = withContext(Dispatchers.IO) {
        if (size > limit) throw DriveBookFailure("文件超过导入上限，请选择较小的文件。")
        checkCurrent()
        check(!target.exists()) { "导入目录已有文件，请重新选择。" }
        var complete = false
        try {
            provider.readBook(file, route, target)
            currentCoroutineContext().ensureActive()
            checkCurrent()
            if (!target.isFile || target.length() != size) throw DriveBookFailure("文件未完整传入，请重试。")
            complete = true
            size
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (failure: DriveBookFailure) {
            throw failure
        } catch (_: DriveAuthRequired) {
            throw DriveBookFailure("网盘授权已失效，请重新授权。")
        } catch (_: DownloadRouteException) {
            throw DriveBookFailure("网盘线路不可用，请检查下载线路。")
        } catch (_: Exception) {
            currentCoroutineContext().ensureActive()
            throw DriveBookFailure("无法取得网盘原件，请检查文件版本、连接和可用空间。")
        } finally {
            if (!complete) target.delete()
        }
    }
}
