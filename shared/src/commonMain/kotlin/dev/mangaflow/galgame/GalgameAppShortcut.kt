package dev.mangaflow.galgame

import dev.mangaflow.platform.PlatformContext

internal data class GalAppShortcut(
    val packageName: String, val title: String, val signingKey: String, val versionCode: Long? = null,
    val versionName: String? = null, val currentSigners: List<String> = emptyList(), val nativeAbis: List<String> = emptyList(),
    val stagedId: String? = null,
)
internal data class GalPspShortcut(val documentUri: String, val title: String)

private val galAndroidPackagePattern = Regex("[a-zA-Z][a-zA-Z0-9_]*(?:\\.[a-zA-Z][a-zA-Z0-9_]*)+")
private val galAndroidSignerPattern = Regex("[a-f0-9]{64}")

internal fun galAndroidPackageName(value: String?): String? =
    value?.takeIf { it.length <= 255 && galAndroidPackagePattern.matches(it) }

internal fun galAndroidSigningKey(value: String?): String? = value?.takeIf(galAndroidSignerPattern::matches)

internal fun galPspDocumentUri(value: String?): String? = value?.takeIf {
    it.length <= 8_192 && it.startsWith("content://") && it.none(Char::isISOControl)
}

internal expect suspend fun readGalAppShortcuts(context: PlatformContext): List<GalAppShortcut>
internal expect suspend fun readGalApkShortcut(context: PlatformContext, file: GalDownloadedFile): GalAppShortcut
internal expect suspend fun readGalApkShortcut(context: PlatformContext, uri: String): GalAppShortcut
internal expect suspend fun isGalAppShortcutInstalled(context: PlatformContext, packageName: String?, signingKey: String? = null, minimumVersion: Long? = null): Boolean
internal expect fun openGalApkInstaller(context: PlatformContext, uri: String): Boolean
internal expect suspend fun readGalPspShortcut(context: PlatformContext, uri: String): GalPspShortcut

internal expect fun openGalInspectedApk(context: PlatformContext, app: GalAppShortcut): Boolean
