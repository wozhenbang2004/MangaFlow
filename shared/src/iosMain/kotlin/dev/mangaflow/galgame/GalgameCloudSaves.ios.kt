package dev.mangaflow.galgame

import dev.mangaflow.platform.PlatformContext

internal actual suspend fun listGalCloudSaves(context: PlatformContext, pairing: String): GalCloudSaveListing =
    error("此平台暂不支持 Galgame 云存档。")

internal actual suspend fun uploadGalCloudSave(context: PlatformContext, game: GalGame, backupId: String, pairing: String) {
    error("此平台暂不支持 Galgame 云存档。")
}

internal actual suspend fun importGalCloudSave(
    context: PlatformContext, game: GalGame, listing: GalCloudSaveListing, version: GalCloudSaveVersion, pairing: String,
): GalSaveBackup = error("此平台暂不支持 Galgame 云存档。")
