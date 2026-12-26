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

data class UpdateState(
    val phase: UpdatePhase = UpdatePhase.IDLE,
    val release: AppRelease? = null,
    val downloaded: Long = 0,
    val total: Long = 0,
    val message: String = "检查 $APP_DISPLAY_NAME 的新版本",
    val lastChecked: Long = 0,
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
