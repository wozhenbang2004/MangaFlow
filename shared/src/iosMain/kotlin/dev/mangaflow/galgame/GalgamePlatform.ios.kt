package dev.mangaflow.galgame

import dev.mangaflow.platform.PlatformContext

internal actual val galPlatformAvailable: Boolean = false

internal actual suspend fun galEntryProblem(context: PlatformContext, game: GalGame, runner: GalRunner): String? =
    "当前平台暂不支持 Galgame"

internal actual suspend fun inspectGalFolder(context: PlatformContext, uri: String): GalFolder =
    throw UnsupportedOperationException("当前平台暂不支持 Galgame")

internal actual suspend fun launchGalGame(
    context: PlatformContext,
    game: GalGame,
    runner: GalRunner,
    request: GalLaunchRequest,
): GalLaunchResult = GalLaunchResult(GalLaunchStatus.FAILED, "当前平台暂不支持 Galgame")


internal actual fun retainGalArtwork(context: PlatformContext, uri: String) = Unit
