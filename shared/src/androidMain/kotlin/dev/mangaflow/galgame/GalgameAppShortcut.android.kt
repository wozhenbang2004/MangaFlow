package dev.mangaflow.galgame

import android.content.ClipData
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import dev.mangaflow.platform.PlatformContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest

private const val MAX_APK_BYTES = 4L * 1024 * 1024 * 1024
private const val APK_MIME = "application/vnd.android.package-archive"

@Suppress("DEPRECATION")
internal actual suspend fun readGalAppShortcuts(context: PlatformContext): List<GalAppShortcut> =
    withContext(Dispatchers.IO) {
        val manager = context.packageManager
        val activities = manager.queryIntentActivities(galAppIntent(), 0)
            .filter { it.isLaunchable(context) }
            .distinctBy { it.activityInfo.packageName }
            .sortedWith(compareByDescending<ResolveInfo> { it.activityInfo.applicationInfo.category == ApplicationInfo.CATEGORY_GAME }
                .thenBy { it.activityInfo.packageName })
        buildList {
            for (activity in activities) {
                currentCoroutineContext().ensureActive()
                val name = activity.activityInfo.packageName
                val signingKey = manager.installedGalSigningKey(name) ?: continue
                val label = activity.loadLabel(manager).toString().trim().take(200).ifBlank { name }
                add(GalAppShortcut(name, label, signingKey))
            }
        }
    }

internal actual suspend fun readGalApkShortcut(context: PlatformContext, file: GalDownloadedFile): GalAppShortcut {
    require(file.fileName.endsWith(".apk", ignoreCase = true)) { "请选择 Android APK 游戏包。" }
    val uri = requireNotNull(storedGameUri(context, file)) { "游戏包的位置已失效。" }
    return inspectGalApk(context, uri)
}

internal actual suspend fun readGalApkShortcut(context: PlatformContext, uri: String): GalAppShortcut =
    inspectGalApk(context, readGalApkDocument(context, uri))

internal actual fun openGalApkInstaller(context: PlatformContext, uri: String): Boolean {
    val document = runCatching { readGalApkDocument(context, uri) }.getOrNull() ?: return false
    val intent = Intent(Intent.ACTION_VIEW).setDataAndType(document, APK_MIME).apply {
        clipData = ClipData.newRawUri("APK", document)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    return startRunner(context, intent)
}

private fun readGalApkDocument(context: PlatformContext, raw: String): Uri {
    val uri = Uri.parse(raw)
    require(uri.scheme == "content" && DocumentsContract.isDocumentUri(context, uri)) {
        "请从系统文件选择器选择 Android APK 游戏包。"
    }
    return uri
}

@Suppress("DEPRECATION")
private suspend fun inspectGalApk(context: PlatformContext, uri: Uri): GalAppShortcut = withContext(Dispatchers.IO) {
    // PackageManager needs a filesystem path for archive inspection. Keep the copy private and temporary.
    val staging = File.createTempFile("galgame-app-", ".apk", context.cacheDir)
    try {
        val source = requireNotNull(context.contentResolver.openInputStream(uri)) { "无法读取 Android 游戏包。" }
        source.use { input ->
            staging.outputStream().buffered().use { output ->
                val buffer = ByteArray(128 * 1024)
                var length = 0L
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val count = input.read(buffer)
                    if (count < 0) break
                    length += count
                    check(length <= MAX_APK_BYTES) { "单个 APK 游戏包不能超过 4 GiB。" }
                    output.write(buffer, 0, count)
                }
            }
        }
        currentCoroutineContext().ensureActive()
        val manager = context.packageManager
        val archive = requireNotNull(manager.getPackageArchiveInfo(staging.absolutePath, galPackageSignatureFlags())) {
            "无法识别 Android 游戏包，可能是文件损坏或分包。"
        }
        val packageName = requireNotNull(galAndroidPackageName(archive.packageName)?.takeUnless { it == context.packageName }) {
            "游戏包的应用 ID 无效。"
        }
        val signingKey = requireNotNull(archive.galSigningKey()) { "无法读取游戏包的签名。" }
        val title = archive.applicationInfo?.let { info ->
            info.sourceDir = staging.absolutePath
            info.publicSourceDir = staging.absolutePath
            info.loadLabel(manager).toString().trim().take(200).ifBlank { packageName }
        } ?: packageName
        GalAppShortcut(packageName, title, signingKey)
    } finally {
        staging.delete()
    }
}

internal actual suspend fun isGalAppShortcutInstalled(
    context: PlatformContext,
    packageName: String?,
    signingKey: String?,
): Boolean = withContext(Dispatchers.IO) {
    val name = galAndroidPackageName(packageName) ?: return@withContext false
    findGalAppIntent(context, name) != null &&
        (signingKey == null || context.packageManager.installedGalSigningKey(name) == signingKey)
}

internal suspend fun launchAndroidGalApp(context: PlatformContext, game: GalGame): GalLaunchResult =
    withContext(Dispatchers.IO) {
        val packageName = galAndroidPackageName(game.androidPackageName)
            ?: return@withContext GalLaunchResult(GalLaunchStatus.INVALID_ENTRY, "请先为这部作品选择已安装的 Android 应用。")
        val intent = findGalAppIntent(context, packageName)
            ?: return@withContext GalLaunchResult(GalLaunchStatus.INVALID_ENTRY, "这部作品的 Android 应用尚未安装，或已失效。")
        if (game.androidSigningKey != null && context.packageManager.installedGalSigningKey(packageName) != game.androidSigningKey) {
            return@withContext GalLaunchResult(GalLaunchStatus.INVALID_ENTRY, "当前应用与入库时的游戏签名不一致，请重新关联。")
        }
        withContext(Dispatchers.Main.immediate) {
            if (startRunner(context, intent)) GalLaunchResult(GalLaunchStatus.HANDED_OFF, "已打开 Android 游戏。")
            else GalLaunchResult(GalLaunchStatus.FAILED, "无法打开 Android 游戏，请检查应用是否启用。")
        }
    }

private fun galAppIntent(packageName: String? = null): Intent =
    Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(packageName)

internal fun findGalAppIntent(context: PlatformContext, packageName: String): Intent? {
    val intent = galAppIntent(packageName)
    val target = context.packageManager.queryIntentActivities(intent, 0)
        .firstOrNull { it.isLaunchable(context) && it.activityInfo.packageName == packageName }
        ?.activityInfo ?: return null
    return intent.setClassName(packageName, target.name).addFlags(Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
}

private fun ResolveInfo.isLaunchable(context: PlatformContext): Boolean = activityInfo?.let { activity ->
    activity.packageName != context.packageName && galAndroidPackageName(activity.packageName) != null &&
        activity.exported && activity.enabled && activity.applicationInfo.enabled &&
        (activity.permission.isNullOrBlank() || context.checkSelfPermission(activity.permission) == PackageManager.PERMISSION_GRANTED)
} == true

@Suppress("DEPRECATION")
private fun galPackageSignatureFlags(): Int = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES

@Suppress("DEPRECATION")
private fun PackageManager.installedGalSigningKey(name: String): String? = try {
    getPackageInfo(name, galPackageSignatureFlags()).galSigningKey()
} catch (_: PackageManager.NameNotFoundException) {
    null
}

@Suppress("DEPRECATION")
private fun PackageInfo.galSigningKey(): String? {
    val signatures = if (Build.VERSION.SDK_INT >= 28) {
        val signing = signingInfo ?: return null
        if (signing.hasMultipleSigners()) signing.apkContentsSigners
        else signing.signingCertificateHistory?.firstOrNull()?.let { arrayOf(it) }
    } else this.signatures
    if (signatures.isNullOrEmpty()) return null
    val keys = signatures.map { it.toByteArray().galSha256() }.distinct().sorted()
    return keys.singleOrNull() ?: keys.joinToString(":").toByteArray(Charsets.US_ASCII).galSha256()
}

private fun ByteArray.galSha256(): String = MessageDigest.getInstance("SHA-256").digest(this)
    .joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }
