package dev.mangaflow.update

import dev.mangaflow.APP_DISPLAY_NAME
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

internal class ForegroundUpdateCheck {
    // Startup already performs recovery and a check. Suppress immediate retries after
    // network failures and repeated activity transitions, including clock changes.
    @Volatile private var lastAttempt = monotonicTimeMillis()

    fun attempted() { lastAttempt = monotonicTimeMillis() }

    fun due(state: UpdateState): Boolean =
        !state.busy && state.phase != UpdatePhase.READY && updateCheckDue(state.lastChecked) &&
            monotonicTimeMillis() - lastAttempt !in 0L until 5L * 60_000L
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
    fun download()
    fun cancelDownload()
    fun install(context: PlatformContext)
    companion object {
        val REPOSITORY: String
        val MANIFEST_URL: String
        fun get(context: PlatformContext): UpdateManager
    }
}
