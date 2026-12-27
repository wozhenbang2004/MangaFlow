package dev.mangaflow.galgame

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import dev.mangaflow.platform.PlatformContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// Provider/OS failures can include private document URIs, paths or signed addresses.
// Forward only short, single-line guidance from the launcher's own argument/state checks.
internal fun Exception.galRuntimeMessage(fallback: String): String {
    if (this !is IllegalArgumentException && this !is IllegalStateException) return fallback
    val detail = message ?: return fallback
    return detail.takeIf { text ->
        text.length <= 240 && text.any { it in '一'..'鿿' } &&
            text.none { it == '/' || it == '\\' || it.isISOControl() }
    } ?: fallback
}

/** One foreground launch. The library keeps application storage, never the caller's Activity.
 * A folder scan or a native core check can outlive the window that requested it. */
internal class GalLaunchRequest(
    val prepareEngineCore: Boolean,
    private val ownsWindow: () -> Boolean,
) {
    // Only accessed on Main. A dispatched activity can stop its caller before IO returns.
    var delivered: GalLaunchResult? = null
        private set

    private fun requireWindow() {
        if (delivered != null || !ownsWindow()) throw CancellationException("启动页面已变化")
    }

    suspend fun checkWindow() = withContext(Dispatchers.Main.immediate) { requireWindow() }

    suspend fun dispatch(open: () -> GalLaunchResult) = withContext(Dispatchers.Main.immediate) {
        requireWindow()
        val result = open()
        if (result.status == GalLaunchStatus.HANDED_OFF || result.status == GalLaunchStatus.OPENING) delivered = result
        result
    }
}

@Composable
internal expect fun GalRuntimeManagement(
    context: PlatformContext,
    game: GalGame?,
    runner: GalRunner?,
    library: GalGameLibrary,
    onNotice: (String) -> Unit,
    onPlayReady: ((prepareEngineCore: Boolean) -> Unit)? = null,
)

internal enum class GalControllerAction { LEFT, RIGHT, UP, DOWN, CONFIRM, BACK }

internal val LocalWorkspaceControllerKeys = staticCompositionLocalOf<((GalControllerAction) -> Unit)?> { null }

@Composable
internal expect fun ObserveGalController(active: Boolean, onAction: (GalControllerAction) -> Unit)

internal data class GalScanProgress(val name: String, val index: Int = 0, val total: Int = 0)

internal data class GalBatchScan(
    val root: String = "",
    val folders: List<GalFolder> = emptyList(),
    val known: Int = 0,
    val unreadable: Int = 0,
    val unsupported: Int = 0,
    val limited: Boolean = false,
)

internal expect suspend fun inspectGalBatch(
    context: PlatformContext, rootUri: String, registered: Set<String>,
    onProgress: suspend (GalScanProgress) -> Unit,
): GalBatchScan

internal expect suspend fun validGalWindowsEntry(folderUri: String, executable: String): Boolean
