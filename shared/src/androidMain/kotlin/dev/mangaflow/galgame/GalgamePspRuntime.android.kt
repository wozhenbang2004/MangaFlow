package dev.mangaflow.galgame

import android.content.ClipData
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.system.Os
import android.system.OsConstants
import dev.mangaflow.platform.PlatformContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val ppssppPackages = listOf("org.ppsspp.ppsspp", "org.ppsspp.ppssppgold", "org.ppsspp.ppsspplegacy")
private const val PPSSPP_ACTIVITY = "org.ppsspp.ppsspp.PpssppActivity"
private val pspFileExtensions = setOf("iso", "cso", "chd", "pbp")

internal actual suspend fun readGalPspShortcut(context: PlatformContext, uri: String): GalPspShortcut =
    withContext(Dispatchers.IO) {
        val document = requireNotNull(pspDocumentUri(context, uri)) { "请从系统文件选择器选择 PSP 游戏文件。" }
        val name = requireNotNull(pspDocumentName(context, document)) { "请选择能读取的 ISO、CSO、CHD 或 PBP 文件。" }
        check(pspDocumentReadable(context, document)) { "请选择本机存储上的 PSP 游戏文件。" }
        val resolver = context.contentResolver
        try {
            resolver.takePersistableUriPermission(document, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (_: SecurityException) {
            check(resolver.persistedUriPermissions.any { it.uri == document && it.isReadPermission }) {
                "此位置无法保留读取授权，请重新选择文件。"
            }
        }
        GalPspShortcut(document.toString(), name.substringBeforeLast('.').trim().take(200).ifBlank { "PSP 游戏" })
    }

internal suspend fun launchGalPspGame(context: PlatformContext, game: GalGame): GalLaunchResult =
    withContext(Dispatchers.IO) {
        val document = pspDocumentUri(context, game.pspDocumentUri)
        if (document == null || pspDocumentName(context, document) == null || !pspDocumentReadable(context, document)) {
            return@withContext GalLaunchResult(GalLaunchStatus.INVALID_ENTRY, "游戏文件已移动或授权失效，请重新选择 PSP 游戏文件。")
        }
        // PPSSPP receives the SAF URI in the intent data on both first launch and onNewIntent.
        val intent = ppssppPackages.firstNotNullOfOrNull { name ->
            Intent(Intent.ACTION_VIEW, document).setClassName(name, PPSSPP_ACTIVITY).apply {
                clipData = ClipData.newRawUri("PSP 游戏", document)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }.takeIf { canDispatch(context, it) }
        } ?: return@withContext GalLaunchResult(GalLaunchStatus.RUNNER_MISSING, "请安装或更新可打开此游戏的 PPSSPP。")
        withContext(Dispatchers.Main.immediate) {
            if (startRunner(context, intent)) GalLaunchResult(GalLaunchStatus.HANDED_OFF, "已将游戏文件交给 PPSSPP。")
            else GalLaunchResult(GalLaunchStatus.FAILED, "PPSSPP 无法取得游戏文件，请重新选择文件后重试。")
        }
    }

internal fun galPspRunnerIntent(context: PlatformContext): Intent? =
    ppssppPackages.firstNotNullOfOrNull { name -> findGalAppIntent(context, name) }

private fun pspDocumentUri(context: PlatformContext, raw: String?): Uri? =
    galPspDocumentUri(raw)?.let(Uri::parse)?.takeIf { DocumentsContract.isDocumentUri(context, it) }

private fun pspDocumentName(context: PlatformContext, uri: Uri): String? = runCatching {
    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
        if (!it.moveToFirst()) null else it.getString(0)
    }?.takeIf { it.length in 1..512 && it.substringAfterLast('.', "").lowercase() in pspFileExtensions }
}.getOrNull()

private fun pspDocumentReadable(context: PlatformContext, uri: Uri): Boolean = runCatching {
    context.contentResolver.openFileDescriptor(uri, "r")?.use { file ->
        // PPSSPP seeks within disc images. A provider returning a pipe cannot serve as a runtime file.
        file.statSize != 0L && Os.lseek(file.fileDescriptor, 0L, OsConstants.SEEK_CUR) >= 0L
    } == true
}.getOrDefault(false)
