package dev.mangaflow.galgame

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
import java.util.UUID
import java.util.zip.ZipFile

private const val MAX_APK_BYTES = 4L * 1024 * 1024 * 1024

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
                val info = manager.galInstalledPackage(name) ?: continue
                val signingKey = info.galSigningKey() ?: continue
                val label = activity.loadLabel(manager).toString().trim().take(200).ifBlank { name }
                add(GalAppShortcut(name, label, signingKey, info.galVersionCode(), info.versionName))
            }
        }
    }

internal actual suspend fun readGalApkShortcut(context: PlatformContext, file: GalDownloadedFile): GalAppShortcut {
    require(file.fileName.endsWith(".apk", ignoreCase = true)) { "请选择 Android APK 游戏包。" }
    val uri = requireNotNull(withContext(Dispatchers.IO) { approvedDownloadedGalApkUri(context, file) }) {
        "游戏包的位置已失效。"
    }
    return inspectGalApk(context, uri, expectedHash = file.sha256)
}

internal actual suspend fun readGalApkShortcut(context: PlatformContext, uri: String): GalAppShortcut =
    inspectGalApk(context, readGalApkDocument(context, uri))

internal actual fun openGalApkInstaller(context: PlatformContext, uri: String): Boolean {
    val document = runCatching { readGalApkDocument(context, uri) }.getOrNull() ?: return false
    return startGalPackageInspection(context, document)
}

private fun readGalApkDocument(context: PlatformContext, raw: String): Uri {
    val uri = Uri.parse(raw)
    require(uri.scheme == "content" && DocumentsContract.isDocumentUri(context, uri)) {
        "请从系统文件选择器选择 Android APK 游戏包。"
    }
    return uri
}

@Suppress("DEPRECATION")
internal suspend fun inspectGalApk(context: PlatformContext, uri: Uri, expectedHash: String? = null): GalAppShortcut = withContext(Dispatchers.IO) {
    val directory = File(context.cacheDir, "gal_verified_apks")
    check(directory.isDirectory || directory.mkdirs()) { "无法准备安装包检查目录。" }
    val expired = System.currentTimeMillis() - 24L * 60 * 60 * 1000
    directory.listFiles()?.filter { it.isFile && it.lastModified() < expired }?.forEach { it.delete() }
    val ticket = UUID.randomUUID().toString()
    val staging = File(directory, "$ticket.apk")
    var retained = false
    try {
        val digest = expectedHash?.let { MessageDigest.getInstance("SHA-256") }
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
                    digest?.update(buffer, 0, count)
                    output.write(buffer, 0, count)
                }
            }
        }
        currentCoroutineContext().ensureActive()
        if (digest != null) {
            val hash = digest.digest().joinToString("") { (it.toInt() and 255).toString(16).padStart(2, '0') }
            if (!hash.equals(expectedHash, ignoreCase = true)) throw GalPackageChanged()
        }
        val app = inspectStagedGalApk(context, staging, ticket)
        // Already-current signed packages need no install handoff and occupy no staging space.
        retained = !isGalAppShortcutInstalled(context, app.packageName, app.signingKey, app.versionCode)
        if (retained) app else app.copy(stagedId = null)
    } finally {
        if (!retained) staging.delete()
    }
}

@Suppress("DEPRECATION")
internal suspend fun inspectStagedGalApk(context: PlatformContext, staging: File, ticket: String): GalAppShortcut {
    val manager = context.packageManager
    val archive = requireNotNull(manager.getPackageArchiveInfo(staging.absolutePath, galPackageSignatureFlags())) {
        "无法识别这个独立 APK，文件可能损坏或属于分包。"
    }
    val packageName = requireNotNull(galAndroidPackageName(archive.packageName)?.takeUnless { it == context.packageName }) {
        "游戏包的应用 ID 无效。"
    }
    val signingKey = requireNotNull(archive.galSigningKey()) { "无法核验游戏包签名。" }
    val info = requireNotNull(archive.applicationInfo) { "缺少应用信息。" }
    check(info.minSdkVersion <= Build.VERSION.SDK_INT) { "此 APK 需要 Android API ${info.minSdkVersion}，本机为 ${Build.VERSION.SDK_INT}。" }
    val job = currentCoroutineContext()
    val abis = ZipFile(staging).use { zip ->
        val found = mutableSetOf<String>()
        val names = zip.entries()
        while (names.hasMoreElements()) {
            job.ensureActive()
            val entry = names.nextElement()
            if (!entry.isDirectory && entry.name.startsWith("lib/") && entry.name.endsWith(".so")) {
                val parts = entry.name.split('/')
                if (parts.size == 3 && parts[1].isNotBlank()) found += parts[1]
            }
        }
        found.sorted()
    }
    check(abis.isEmpty() || abis.any { it in Build.SUPPORTED_ABIS }) {
        "APK 原生库为 ${abis.joinToString()}，本机支持 ${Build.SUPPORTED_ABIS.joinToString()}。"
    }
    val installed = manager.galInstalledPackage(packageName)
    check(installed == null || signingKey == installed.galSigningKey()) {
        "本机同名应用与此 APK 的签名不同，无法关联或覆盖。"
    }
    info.sourceDir = staging.absolutePath
    info.publicSourceDir = staging.absolutePath
    val title = info.loadLabel(manager).toString().trim().take(200).ifBlank { packageName }
    val signers = if (Build.VERSION.SDK_INT >= 28) archive.signingInfo?.apkContentsSigners else archive.signatures
    return GalAppShortcut(packageName, title, signingKey, archive.galVersionCode(), archive.versionName,
        signers.orEmpty().map { it.toByteArray().galSha256() }.distinct().sorted(), abis, ticket)
}

internal actual suspend fun isGalAppShortcutInstalled(
    context: PlatformContext,
    packageName: String?,
    signingKey: String?,
    minimumVersion: Long?,
): Boolean = withContext(Dispatchers.IO) {
    val name = galAndroidPackageName(packageName) ?: return@withContext false
    val installed = context.packageManager.galInstalledPackage(name) ?: return@withContext false
    galAndroidSigningKey(signingKey) != null && installed.galSigningKey() == signingKey &&
        (minimumVersion == null || installed.galVersionCode() >= minimumVersion) && findGalAppIntent(context, name) != null
}

internal suspend fun launchAndroidGalApp(
    context: PlatformContext, game: GalGame, request: GalLaunchRequest,
): GalLaunchResult =
    withContext(Dispatchers.IO) {
        val packageName = galAndroidPackageName(game.androidPackageName)
            ?: return@withContext GalLaunchResult(GalLaunchStatus.INVALID_ENTRY, "请先为这部作品选择已安装的 Android 应用。")
        val intent = findGalAppIntent(context, packageName)
            ?: return@withContext GalLaunchResult(GalLaunchStatus.INVALID_ENTRY, "这部作品的 Android 应用尚未安装，或已失效。")
        val installed = context.packageManager.galInstalledPackage(packageName)
        if (game.androidSigningKey == null || installed == null || installed.galSigningKey() != game.androidSigningKey) {
            return@withContext GalLaunchResult(GalLaunchStatus.INVALID_ENTRY, "当前应用签名无法与入库记录核对，请重新关联。")
        }
        if (game.androidVersionCode?.let { installed.galVersionCode() < it } == true) {
            return@withContext GalLaunchResult(GalLaunchStatus.SETUP_REQUIRED, "本机仍是较旧版本，请先完成所选游戏包的系统安装。")
        }
        request.dispatch {
            if (startRunner(context, intent)) GalLaunchResult(GalLaunchStatus.HANDED_OFF, "已打开 Android 游戏。")
            else GalLaunchResult(GalLaunchStatus.FAILED, "无法打开 Android 游戏，请检查应用是否启用。")
        }
    }

private fun galAppIntent(packageName: String? = null): Intent =
    Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(packageName)

internal fun findGalAppIntent(context: PlatformContext, packageName: String): Intent? {
    val intent = galAppIntent(packageName)
    val activities = try { context.packageManager.queryIntentActivities(intent, 0) }
    catch (_: SecurityException) { return null }
    val target = activities.firstOrNull { it.isLaunchable(context) && it.activityInfo.packageName == packageName }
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
internal fun PackageManager.galInstalledPackage(name: String): PackageInfo? = try {
    getPackageInfo(name, galPackageSignatureFlags())
} catch (_: PackageManager.NameNotFoundException) {
    null
} catch (_: SecurityException) {
    null
}

@Suppress("DEPRECATION")
internal fun PackageInfo.galSigningKey(): String? {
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

@Suppress("DEPRECATION")
internal fun PackageInfo.galVersionCode(): Long = if (Build.VERSION.SDK_INT >= 28) longVersionCode else versionCode.toLong()
