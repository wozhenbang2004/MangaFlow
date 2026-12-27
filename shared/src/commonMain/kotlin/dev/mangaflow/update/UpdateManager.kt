package dev.mangaflow.update

import dev.mangaflow.APP_DISPLAY_NAME
import dev.mangaflow.net.httpDateMillis
import dev.mangaflow.net.retryAfterMillis
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.platform.monotonicTimeMillis
import dev.mangaflow.platform.wallTimeMillis
import kotlinx.coroutines.flow.StateFlow
import kotlin.concurrent.Volatile

enum class UpdatePhase { IDLE, CHECKING, CURRENT, AVAILABLE, DOWNLOADING, VERIFYING, READY, ERROR }

data class AppRelease(
    val versionCode: Long,
    val versionName: String,
    val notes: String,
    val url: String,
    val sha256: String,
    val bytes: Long,
    val minSdk: Int,
    val sourceCommit: String,
)

/** A queued or interrupted transfer can have zero bytes. Keep its reason separate
 * from byte counters and platform-localized messages. */
enum class UpdateInterruption { PAUSED, FAILED }

data class UpdateState(
    val phase: UpdatePhase = UpdatePhase.IDLE,
    val release: AppRelease? = null,
    val downloaded: Long = 0,
    val total: Long = 0,
    val message: String = "检查 $APP_DISPLAY_NAME 的新版本",
    val lastChecked: Long = 0,
    val interruption: UpdateInterruption? = null,
) {
    val busy: Boolean get() = phase in setOf(UpdatePhase.CHECKING, UpdatePhase.DOWNLOADING, UpdatePhase.VERIFYING)
    val progress: Float get() = if (total > 0) (downloaded.toDouble() / total).toFloat().coerceIn(0f, 1f) else 0f
}

// The platform scheduler owns background checks. Foreground admission runs only on a
// lifecycle transition and does not add a wakeup or a periodic task to a reading session.
internal const val UPDATE_FOREGROUND_INTERVAL = 30L * 60_000L

internal fun updateCheckDue(lastCheck: Long): Boolean =
    lastCheck <= 0L || wallTimeMillis() - lastCheck !in 0L until UPDATE_FOREGROUND_INTERVAL

internal class ForegroundUpdateCheck(savedRetryAt: Long, private val persist: (Long) -> Unit) {
    // Startup already performs recovery and a check. Suppress immediate retries after
    // network failures and repeated activity transitions, including clock changes.
    @Volatile private var lastAttempt = monotonicTimeMillis()
    // Only the wall-clock deadline survives process death. Use elapsed time while running.
    @Volatile private var retryAt = (savedRetryAt - wallTimeMillis()).takeIf { it in 1L..86_400_000L }
        ?.let { monotonicTimeMillis() + it }

    fun attempted() { lastAttempt = monotonicTimeMillis() }

    fun deferChecks(delayMillis: Long) {
        val delay = delayMillis.coerceIn(0L, 86_400_000L)
        val next = monotonicTimeMillis() + delay
        if (next <= (retryAt ?: Long.MIN_VALUE)) return
        retryAt = next
        persist(wallTimeMillis() + delay)
    }

    fun remainingMillis(): Long = retryAt?.let { (it - monotonicTimeMillis()).coerceAtLeast(0L) } ?: 0L

    fun succeeded() {
        if (retryAt != null) {
            retryAt = null
            persist(0L)
        }
    }

    fun due(state: UpdateState): Boolean =
        !state.busy && state.phase != UpdatePhase.READY && remainingMillis() == 0L && updateCheckDue(state.lastChecked) &&
            monotonicTimeMillis() - lastAttempt !in 0L until 5L * 60_000L
}

/** Only explicit server limits postpone discovery. A plain 403 can be a route error.
 * Never display a redirected asset URL, which can contain a temporary signature. */
internal fun updateServiceError(
    service: String, status: Int, retryAfter: String?, remaining: String?, reset: String?,
    check: ForegroundUpdateCheck? = null, serverDate: String? = null,
): String {
    val now = httpDateMillis(serverDate) ?: wallTimeMillis()
    val exhausted = remaining?.trim() == "0"
    val resetDelay = if (!exhausted || status !in setOf(403, 429)) null else reset?.trim()?.toLongOrNull()
        ?.takeIf { it in 1L..253_402_300_799L }?.let { (it * 1000L - now).coerceIn(0L, 86_400_000L) }
    val indicated = maxOf(retryAfterMillis(retryAfter, now) ?: 0L, resetDelay ?: 0L)
    val wait = when {
        indicated > 0L -> indicated
        status == 429 || status == 403 && exhausted -> 5L * 60_000L
        else -> 0L
    }
    if (wait > 0L) check?.deferChecks(wait)
    val advice = when {
        check != null && wait > 0L -> "本次未能取得新版本信息"
        wait >= 60_000L -> "约 ${(wait + 59_999L) / 60_000L} 分钟后重试"
        wait > 0L -> "${(wait + 999L) / 1000L} 秒后重试"
        else -> "请稍后重试"
    }
    return when {
        status == 429 || status == 403 && (exhausted || wait > 0L) -> "$service 请求过于频繁（$status），$advice"
        status == 403 -> "$service 拒绝访问（403），请检查更新下载线路或稍后重试"
        else -> "$service 暂不可用（HTTP $status），$advice"
    }
}

internal enum class UpdateSchedule(val label: String) {
    DISABLED("自动检查已关闭"),
    REGISTERED("系统已登记 · 约每 6 小时"),
    RESTRICTED("系统限制后台活动"),
    REJECTED("任务未登记 · 点按重试"),
    UNAVAILABLE("暂时无法读取 · 点按重试"),
}

/** Read the actual periodic job, independently of permission to post notifications. */
internal expect suspend fun UpdateManager.backgroundSchedule(): UpdateSchedule
internal expect fun UpdateManager.openBackgroundSettings(): Boolean

expect class UpdateManager {
    val state: StateFlow<UpdateState>
    val automatic: Boolean
    fun start()
    fun onForeground()
    fun setAutomatic(enabled: Boolean)
    fun check(manual: Boolean = true, onComplete: (() -> Unit)? = null)
    internal fun checkDelayMillis(forDownload: Boolean = false): Long
    fun download()
    fun cancelDownload()
    fun install(context: PlatformContext)
    companion object {
        val REPOSITORY: String
        val MANIFEST_URL: String
        fun get(context: PlatformContext): UpdateManager
    }
}
