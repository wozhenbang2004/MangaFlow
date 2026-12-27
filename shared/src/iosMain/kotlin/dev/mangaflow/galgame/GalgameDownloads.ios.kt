package dev.mangaflow.galgame

import dev.mangaflow.platform.PlatformContext

internal actual suspend fun downloadGalPackage(
    context: PlatformContext,
    item: GalDirectDownload,
    onPublished: (GalDownloadedFile) -> Unit,
    onProgress: suspend (received: Long, total: Long?) -> Unit,
): GalDownloadedFile = throw UnsupportedOperationException("当前平台不支持 Galgame 安装包下载。")

internal actual suspend fun inspectGalDownloadedFile(
    context: PlatformContext, file: GalDownloadedFile, verifyContent: Boolean,
): GalPackageInfo? = null

internal actual fun openGalDownloadedFile(context: PlatformContext, file: GalDownloadedFile): Boolean = false

internal actual suspend fun prepareGalDownloadedArchive(
    context: PlatformContext,
    file: GalDownloadedFile,
    password: String?,
    destinationUri: String?,
    onVerified: suspend () -> Unit,
    onProgress: (Long) -> Unit,
): GalPreparedPackage = error("当前平台不支持解压 Galgame 游戏包。")

internal actual suspend fun discardGalPreparedArchive(context: PlatformContext, installedRoot: String, destinationUri: String?) = Unit
