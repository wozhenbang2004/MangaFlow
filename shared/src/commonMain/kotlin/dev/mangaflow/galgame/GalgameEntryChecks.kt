package dev.mangaflow.galgame

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.ui.motion.MotionTextButton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** Read-only preflight. A successful check never substitutes for the launcher's own checks. */
internal expect suspend fun galEntryProblem(context: PlatformContext, game: GalGame, runner: GalRunner): String?

private suspend fun checkEntry(context: PlatformContext, game: GalGame): String? = try {
    val route = resolveGalRunner(game)
    when {
        game.needsRunnerSetup(route) -> "请重新配置「${game.runner.displayTitle()}」"
        route == GalRunner.AUTO -> "尚未确认启动入口，请编辑此版本"
        else -> galEntryProblem(context, game, route)
            ?: if (game.saveFolderUri != null && galSaveRecoveryWarning(context, game) != null)
                "上次恢复未完成，请在「管理存档」中核对" else null
    }
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (_: Exception) {
    "无法核对本机入口，请检查访问权限并重试"
}

internal class GalEntryChecks {
    var request by mutableStateOf<Any?>(null)
    val running get() = request != null
    var current by mutableStateOf<String?>(null)
    val problems = mutableStateMapOf<String, String?>()
}

/** One explicit request covers only this page. A replaced page or hidden app drops its private results. */
@Composable
internal fun GalEntryCheckButton(library: GalGameLibrary, games: List<GalGame>, enabled: Boolean, page: Boolean = false): GalEntryChecks {
    val context = LocalMangaContext.current
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val ready = enabled && lifecycle == Lifecycle.State.RESUMED && games.isNotEmpty()
    val checks = remember(context, library, games, ready) { GalEntryChecks() }
    val request = checks.request
    LaunchedEffect(checks, request) {
        if (request == null || !ready) return@LaunchedEffect
        for (game in games) {
            currentCoroutineContext().ensureActive()
            val id = game.id
            checks.current = id
            fun inUse() = library.isStarting(id) || id in library.activeSessions ||
                library.activeSaveGame == id || hasLiveGalHost(id)
            val issue = if (inUse()) "正在运行或处理存档，已跳过" else checkEntry(context, game)
            currentCoroutineContext().ensureActive()
            if (checks.request !== request) return@LaunchedEffect
            checks.problems[id] = if (inUse()) "正在运行或处理存档，已跳过" else issue
        }
        checks.current = null
        checks.request = null
    }
    if (games.isNotEmpty()) MotionTextButton(onClick = {
        if (!checks.running) checks.problems.clear()
        checks.current = null
        checks.request = if (checks.running) null else Any()
    }, enabled = ready) {
        Text(when {
            checks.running -> "停止检查 · ${checks.problems.size}/${games.size}"
            checks.problems.isNotEmpty() -> "重新检查"
            page -> "检查本页入口 · ${games.size}"
            else -> "检查启动环境"
        })
    }
    return checks
}

@Composable
internal fun GalEntryCheckResult(checks: GalEntryChecks, game: GalGame) {
    val problem = checks.problems[game.id]
    val text = when {
        checks.current == game.id -> "正在核对入口与运行环境…"
        game.id !in checks.problems -> return
        problem != null -> problem
        else -> "已核对入口 · 启动时会再次检查"
    }
    Text(text, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        style = MaterialTheme.typography.bodySmall,
        color = if (problem != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
}
