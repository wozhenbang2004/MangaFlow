package dev.mangaflow.galgame

import dev.mangaflow.platform.PlatformContext

internal actual suspend fun readGalAppShortcuts(context: PlatformContext): List<GalAppShortcut> = emptyList()

internal actual suspend fun readGalApkShortcut(context: PlatformContext, file: GalDownloadedFile): GalAppShortcut =
    error("请在 Android 上导入 APK 游戏。")

internal actual suspend fun readGalApkShortcut(context: PlatformContext, uri: String): GalAppShortcut =
    error("请在 Android 上导入 APK 游戏。")

internal actual suspend fun isGalAppShortcutInstalled(context: PlatformContext, packageName: String?, signingKey: String?, minimumVersion: Long?): Boolean = false

internal actual fun openGalApkInstaller(context: PlatformContext, uri: String): Boolean = false

internal actual suspend fun readGalPspShortcut(context: PlatformContext, uri: String): GalPspShortcut =
    error("请在 Android 上导入 PSP 游戏文件。")

internal actual fun openGalInspectedApk(context: PlatformContext, app: GalAppShortcut): Boolean = false
