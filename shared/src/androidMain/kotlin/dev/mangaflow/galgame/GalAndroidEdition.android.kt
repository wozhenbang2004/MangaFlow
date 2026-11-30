package dev.mangaflow.galgame

import dev.mangaflow.platform.PlatformContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal suspend fun inspectAndroidGalEdition(context: PlatformContext, folder: GalFolder): GalFolder =
    withContext(Dispatchers.IO) {
        val engine = folder.engine
        val web = if (engine == GalEngine.TYRANO || engine == GalEngine.RPG_MAKER)
            inspectGalLocalHtml(context, folder) else null
        val native = if (engine == GalEngine.KIRIKIRI || engine == GalEngine.NSCRIPTER || engine == GalEngine.UNKNOWN)
            inspectGalNativeRunner(context, folder) else null
        val renpy = if (engine == GalEngine.RENPY) inspectGalRenpyEdition(context, folder) else null
        val executables = if (folder.executables.isEmpty()) emptyMap() else inspectGalWindowsExecutables(context, folder)
        val identified = if (engine == GalEngine.UNKNOWN && native == GalRunner.ONS_NATIVE) GalEngine.NSCRIPTER else engine
        val needsKiri16 = identified == GalEngine.KIRIKIRI && native == null && inspectGalKiri16Preparation(context, folder)
        val smallXp3 = identified == GalEngine.KIRIKIRI && androidKirikiriWebDataAvailable(context, folder.uri)
        val limitation = web?.limitation ?: when {
            identified == GalEngine.RENPY && renpy == null -> "没有与本发行版匹配的 Ren’Py 网页核心。可选择官方安卓版或手动选择运行器。"
            identified == GalEngine.KIRIKIRI && native == null -> GalNativeCore.KIRI.deviceIssue()
                ?: (if (needsKiri16) galKiri16PreparationIssue(context) else null)
                ?: (if (smallXp3) null else "未找到有效的主 XP3 或启动脚本。")
            identified == GalEngine.NSCRIPTER && native == null -> GalNativeCore.ONS.deviceIssue() ?: "未确认可读取的 ONS 启动脚本。"
            identified == GalEngine.RPG_MAKER && web?.entry == null -> "本地网页核心需要 MV 或 MZ 的完整网页发行版。2000/2003 和 RGSS 版本需另选兼容工具。"
            identified == GalEngine.UNKNOWN && executables.isEmpty() -> "尚未识别游戏入口，请核对是否选中了游戏的根目录。"
            identified in setOf(GalEngine.ARTEMIS, GalEngine.SIGLUS, GalEngine.BGI, GalEngine.FVP, GalEngine.CMVS,
                GalEngine.REALLIVE, GalEngine.SYSTEM35, GalEngine.SYSTEM4, GalEngine.SHIINARIO) -> "已识别文件特征，目前没有适配此发行版的 Kayo 内置核心。"
            else -> null
        }
        folder.copy(engine = identified, kirikiriWebCompatible = smallXp3,
            androidEdition = GalAndroidEdition(native, renpy, web?.entry, web?.identity, executables, limitation, needsKiri16))
    }

internal actual suspend fun refreshGalAndroidFolder(context: PlatformContext, game: GalGame): GalFolder? =
    game.folderUri?.let { inspectGalFolder(context, it) }

internal actual suspend fun protectGalCoreSwitch(context: PlatformContext, game: GalGame) {
    when (game.runner.takeIf { it.inKayo } ?: resolveGalRunner(game)) {
        GalRunner.KIRIKIRI_WEB -> prepareGalWebCoreSwitch(context, game)
        GalRunner.KIRIKIRI_NATIVE, GalRunner.ONS_NATIVE -> snapshotGalNativeSaves(context, game)
        GalRunner.RENPY -> prepareGalRenpySwitch(context, game)
        GalRunner.LOCAL_HTML -> prepareGalHtmlSwitch(context, game)
        else -> Unit
    }
}
