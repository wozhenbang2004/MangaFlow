package dev.mangaflow.novel

import dev.mangaflow.data.SourceException
import dev.mangaflow.experience.AdmissionWaitReason
import dev.mangaflow.experience.ExperienceAdmissionDeferred
import dev.mangaflow.experience.ExperiencePolicyStore
import dev.mangaflow.net.DownloadRouteException
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** Only these local reasons may cross the queue file boundary. Source errors
 * can contain a private address, a file path or part of an authenticated URL. */
internal enum class NovelTransferIssue(val label: String) {
    CONFLICT("同号章节的地址已变化，请移除任务后核对原件"),
    CHANGED("账号或线路已变化，请核对后重试"),
    LOGIN("请先在账号中心重新登录，再重试下载"),
    WEBSITE_LOGIN("来源要求登录，请先在原站核对账号"),
    DENIED("来源限制访问，请先核对阅读权限"),
    HELD("同一来源受限，本章未请求，核对后可手动重试"),
    IMAGE_DENIED("插图服务器拒绝访问，未替换已下载的副本"),
    BUSY("来源繁忙或限制请求，请稍后重试"),
    NETWORK("连接中断，请检查网络后重试"),
    SOURCE("未取得正文，请在目录核对章节"),
    IMAGE("插图未能保存，请检查网络和可用空间"),
    STORAGE("未能保存章节，请检查本机可用空间"),
    INTERRUPTED("下载已中断，请重试"),
    FAILED("章节下载失败，请重试"),
}

internal fun AdmissionWaitReason.novelWaitLabel() = when (this) {
    AdmissionWaitReason.NO_NETWORK -> "等待联网"
    AdmissionWaitReason.STORAGE_LOW -> "等待释放存储空间"
    AdmissionWaitReason.THERMAL -> "等待设备降温"
    AdmissionWaitReason.MEMORY_PRESSURE -> "等待可用内存"
    AdmissionWaitReason.BACKGROUND_RESTRICTED -> "后台下载受限，等待返回应用"
    AdmissionWaitReason.READING_PRIORITY -> "优先加载阅读内容"
    AdmissionWaitReason.SOURCE_BACKOFF -> "等待来源解除限流"
    AdmissionWaitReason.SOURCE_LIMIT -> "等待来源请求名额"
    else -> "等待下载名额"
}

private class NovelTransferChanged : Exception()

/** One chapter, one live account/route. Do not hold a network permit while
 * hashing, writing files, waiting for a different image, or committing the index. */
internal class NovelChapterTransfer(
    task: NovelDownloadJob,
    private val experience: ExperiencePolicyStore,
    private val currentVersion: (String) -> NovelSourceVersion,
) {
    private val sourceId = task.book.sourceId
    private val version = task.version ?: currentVersion(sourceId)
    private val stage = checkNotNull(task.stage)
    private var operation = NovelTransferIssue.STORAGE
    private var image = 0
    private var imageCount = 0

    fun checkVersion() {
        if (currentVersion(sourceId) != version) throw NovelTransferChanged()
    }

    fun issue(failure: Throwable): NovelTransferIssue = when {
        failure is NovelDownloadConflict -> NovelTransferIssue.CONFLICT
        failure is NovelTransferChanged || failure is DownloadRouteException -> NovelTransferIssue.CHANGED
        operation == NovelTransferIssue.IMAGE && failure is SourceException &&
            (failure.httpStatus == 401 || failure.httpStatus == 403) -> NovelTransferIssue.IMAGE_DENIED
        failure is NovelAccessException && failure.signInRequired || failure is SourceException && failure.httpStatus == 401 ->
            if (sourceId == "wenku8") NovelTransferIssue.LOGIN else NovelTransferIssue.WEBSITE_LOGIN
        failure is NovelAccessException -> NovelTransferIssue.DENIED
        failure is SourceException && failure.httpStatus == 403 -> NovelTransferIssue.DENIED
        failure is SourceException && (failure.httpStatus == 209 || failure.httpStatus == 210 ||
            failure.httpStatus == 429 || failure.httpStatus == 503 ||
            failure.retryAfterSeconds > 0L) -> NovelTransferIssue.BUSY
        failure.novelConnectionFailure() -> NovelTransferIssue.NETWORK
        failure is CancellationException -> NovelTransferIssue.INTERRUPTED
        else -> operation
    }

    /** Do not walk the entire provider after a sign-in wall. A locked chapter and
     * a public illustration host say nothing about permissions on other chapters.
     * HTTP 429/503 already defer the background lane through admission. */
    fun holdReason(failure: Throwable): NovelTransferIssue? = when {
        failure is NovelTransferChanged || failure is DownloadRouteException -> NovelTransferIssue.CHANGED
        operation == NovelTransferIssue.IMAGE -> null
        failure is NovelAccessException && failure.providerDenied -> NovelTransferIssue.HELD
        failure is SourceException && failure.httpStatus != 429 && failure.httpStatus != 503 &&
            (failure.httpStatus == 401 || failure.httpStatus == 403 || failure.httpStatus == 209 ||
                failure.httpStatus == 210 || failure.retryAfterSeconds > 0L) -> NovelTransferIssue.HELD
        else -> null
    }

    suspend fun body(read: suspend () -> NovelDocument): NovelDocument {
        operation = NovelTransferIssue.SOURCE
        val result = request("正在下载正文", read)
        imageCount = result.blocks.count { it is NovelBlock.Image }
        stage.value = "正在保存正文"
        operation = NovelTransferIssue.STORAGE
        return result
    }

    suspend fun image(block: NovelBlock.Image): ByteArray {
        operation = NovelTransferIssue.IMAGE
        image++
        val bytes = request("正在下载插图 $image / $imageCount") { novelImageBytes(block, sourceId) }
        operation = NovelTransferIssue.STORAGE
        stage.value = "正在保存插图 $image / $imageCount"
        return bytes
    }

    private suspend fun <T> request(label: String, read: suspend () -> T): T {
        var interrupted = false
        while (true) {
            currentCoroutineContext().ensureActive()
            checkVersion()
            try {
                return experience.withBackgroundPageAdmission(
                    novelRouteId(sourceId),
                    maxWaitMillis = if (platformKind == PlatformKind.ANDROID) 30_000L else null,
                    onWaiting = { stage.value = it?.reason?.novelWaitLabel() ?: label },
                ) {
                    checkVersion()
                    read().also {
                        currentCoroutineContext().ensureActive()
                        checkVersion()
                    }
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (deferred: ExperienceAdmissionDeferred) {
                throw deferred
            } catch (failure: Exception) {
                // NovelHttp reports body requests. Illustrations use a public-only transport.
                if (operation == NovelTransferIssue.IMAGE && failure is SourceException &&
                    (failure.httpStatus == 429 || failure.httpStatus == 503)) {
                    experience.recordTransfer(novelRouteId(sourceId), failure.httpStatus, bytes = 0L, elapsed = 0L,
                        retryAfter = failure.retryAfterSeconds.takeIf { it > 0L }?.toString(), failed = true)
                }
                // Only a confirmed system disconnect can return this exact read
                // to admission. Never replay denials, source errors or timeouts
                // while the device still reports a connection.
                if (interrupted || !failure.novelConnectionFailure() ||
                    experience.usage.value.resources.networkAvailable != false) throw failure
                interrupted = true
            }
        }
    }
}
