package dev.mangaflow.galgame

import android.content.Intent
import android.webkit.WebView
import dev.mangaflow.platform.PlatformContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal const val GAL_WEB_TITLE = "吉里吉里网页核心"
internal const val GAL_WEB_TREE = "authorizedTree"
internal const val GAL_WEB_GAME = "libraryId"
internal const val GAL_WEB_NAME = "gameTitle"
internal const val GAL_WEB_MAX_MIB = 128

internal suspend fun launchGalgameWeb(context: PlatformContext, game: GalGame): GalLaunchResult {
    if (WebView.getCurrentWebViewPackage() == null) {
        return GalLaunchResult(GalLaunchStatus.FAILED, "系统 WebView 不可用，请启用 Android System WebView 后重试。")
    }
    val tree = game.folderUri
        ?: return GalLaunchResult(GalLaunchStatus.INVALID_ENTRY, "请先选择包含独立 data.xp3 的游戏目录。")
    try {
        checkGalWebGameData(context, tree)
    } catch (cancelled: kotlinx.coroutines.CancellationException) {
        throw cancelled
    } catch (failure: Exception) {
        return GalLaunchResult(GalLaunchStatus.INVALID_ENTRY, failure.message ?: "无法读取该游戏的 data.xp3。")
    }
    val intent = Intent(context, GalgameWebActivity::class.java)
        .putExtra(GAL_WEB_TREE, tree).putExtra(GAL_WEB_GAME, game.id).putExtra(GAL_WEB_NAME, game.title)
    return withContext(Dispatchers.Main.immediate) {
        if (startRunner(context, intent)) GalLaunchResult(GalLaunchStatus.OPENING, "正在 Kayo 内加载游戏。")
        else GalLaunchResult(GalLaunchStatus.FAILED, "无法打开漫流内置播放器。")
    }
}

internal fun openGalgameWebSetup(context: PlatformContext): Boolean =
    startRunner(context, Intent(context, GalgameWebActivity::class.java))
