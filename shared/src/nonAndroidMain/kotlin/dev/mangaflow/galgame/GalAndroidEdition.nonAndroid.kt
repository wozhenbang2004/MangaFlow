package dev.mangaflow.galgame

import dev.mangaflow.platform.PlatformContext

internal actual suspend fun refreshGalAndroidFolder(context: PlatformContext, game: GalGame): GalFolder? = null
internal actual suspend fun protectGalCoreSwitch(context: PlatformContext, game: GalGame) = Unit
