package dev.mangaflow.galgame

import dev.mangaflow.net.DownloadRouteSnapshot
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.platform.secureRandomBytes
import dev.mangaflow.platform.sha256
import dev.mangaflow.platform.storage.PreferencesEditor
import dev.mangaflow.platform.storage.preferences
import dev.mangaflow.storage.WebDavBackupConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext

internal data class GalCloudSaveVersion(
    val name: String, val uploadedAt: Long, val size: Long?, val localKey: String,
)

// A one-way version identifier and two numbers. Never persist the authenticated
// connection fingerprint, the ZIP name, a pairing code, server address or user name.
internal data class GalPendingUpload(val versionKey: String, val startedAt: Long, val bytes: Long)

internal data class GalCloudSaveListing(
    val versions: List<GalCloudSaveVersion>, val connection: String,
    val checkedUpload: GalPendingUpload? = null, val matchedUpload: Boolean = false,
    val partialAccess: Boolean = false,
)

internal enum class GalCloudPublication { NONE, UNCERTAIN, ACCEPTED }

/** One user action owns a route and configuration revision across dispatcher changes. A
 * terminal receipt survives cancellation between the IO return and the UI continuation. */
internal class GalCloudTransfer(
    val revision: Long, val route: DownloadRouteSnapshot,
    val acknowledged: GalPendingUpload? = null, val review: GalUploadReview? = null,
) :
    AbstractCoroutineContextElement(Key) {
    companion object Key : CoroutineContext.Key<GalCloudTransfer>
    val publication = MutableStateFlow(GalCloudPublication.NONE)
}

/** Only application-authored transport messages may pass through to the UI.
 * Filesystem, server and client failures can contain paths or credentials. */
internal class GalCloudRequestFailure(
    message: String, val accessDenied: Boolean = false, val connectionIssue: Boolean = false,
    val retryWindow: GalRetryWindow? = null,
) : IllegalStateException(message)

// The WebDAV profile revision is shared by this profile's saves only. A previous
// credential's failure must not turn into an error for the newly selected account.
internal val galCloudLimits = GalReadLimits<Long>()

internal fun galCloudFailure(error: Exception): String {
    if (error is GalPairingChanged) return "配对已在别处更改，请重新读取配对。"
    if (error is GalCloudRequestFailure) return error.message ?: "云存档传输失败。"
    return when (error.message) {
        "游戏正在启动或运行，请先退出游戏并等待存档写回。" -> "请先退出游戏并等待结算，再传送存档。"
        "WebDAV 连接已更改，请重新读取。", "WebDAV 线路已更改，请刷新后重试。",
        "WebDAV 连接或配对码已更改，请重新读取云端版本。" -> "连接或配对已更改，请重新读取云端版本。"
        "云端存档校验失败，请换一个版本。", "这份云端存档属于另一组配对，已停止导入。" ->
            "文件校验或配对未通过。请刷新列表或选择其他版本。"
        "该存档目录还没有文件。" -> "存档目录为空，请先在游戏中保存并退出。"
        "存档目录超过 2 GB，请选择更具体的目录。" -> "存档超过 2 GB，请选择更具体的目录。"
        "无法保存配对码，请检查本机存储空间。" -> "配对保存失败，请检查本机存储空间。"
        "版本、运行状态或关联存档已变化，请重新核对。" -> "版本、运行状态或关联存档已变化，请重新核对。"
        "游戏版本或存档目录已变化，请重新确认恢复位置。" -> "版本或存档目录已变化，请重新打开作品。"
        "备份内容校验失败，未导入。", "备份内容校验失败，无法导出。" -> "存档校验未通过，已停止传输。"
        "另一个版本正在使用相同或嵌套的存档目录。请等它退出并完成存档。" -> "其他版本正在使用此存档目录，请等它退出并完成存档。"
        else -> "云存档操作失败，请检查 WebDAV 配置、存档目录权限及本机剩余空间后重试。"
    }
}

private val galCloudPairingPattern = Regex("[a-f0-9]{64}")

internal fun normalizedGalCloudPairing(value: String?): String? =
    value?.trim()?.lowercase()?.takeIf(galCloudPairingPattern::matches)

internal fun defaultGalCloudPairing(game: GalGame): String {
    val work = normalizedGalVndbId(game.vndbId)?.let { "vndb:$it" }
        ?: game.bangumiId?.takeIf { it > 0 }?.let { "bangumi:$it" }
        ?: "entry:${game.id}"
    return sha256("kayo-galgame-saves-v1:$work".encodeToByteArray()).galCloudHex()
}

internal fun newGalCloudPairing(): String = secureRandomBytes(32).galCloudHex()

internal fun galCloudGroupKey(code: String) = sha256(code.encodeToByteArray()).galCloudHex()
internal fun galCloudGroup(code: String) = galCloudGroupKey(code).take(8).uppercase()

// Display only. Equality, duplicate detection and imports always use the full receipt.
internal fun galCloudVersionLabel(key: String) = "#" + key.take(8).uppercase()

internal class GalPairingChanged : IllegalStateException()
internal data class GalPairingCodes(val current: String?, val previous: String?, val claimed: Boolean = true) {
    val needsPin get() = current == null || !claimed
    override fun toString() = "GalPairingCodes(redacted)"
}

/** The storage panel and details can both hold the same pairing. A late read must never
 * pin its old default over a newer explicit choice, or replace that choice's undo slot. */
internal class GalCloudPairings(context: PlatformContext, game: GalGame) {
    private val prefs = preferences(context, "galgame_cloud_saves_v1")
    private val legacy = sha256(game.id.encodeToByteArray()).galCloudHex()
    private val addedAt = game.addedAt
    private val owner = "owner/$legacy"
    private val key: String get() = if (prefs.getLong(owner, addedAt) == addedAt) legacy else "$legacy/$addedAt"

    private fun readAt(id: String) = GalPairingCodes(
        normalizedGalCloudPairing(prefs.getString(id)), normalizedGalCloudPairing(prefs.getString("previous/$id")),
        claimed = id != legacy || prefs.contains(owner),
    )

    suspend fun read(): GalPairingCodes = withContext(Dispatchers.IO) { lock.withLock { readAt(key) } }

    suspend fun change(expected: GalPairingCodes, next: GalPairingCodes): Unit = withContext(Dispatchers.IO) {
        lock.withLock {
            val id = key
            if (readAt(id) != expected) throw GalPairingChanged()
            val claim = id == legacy && !prefs.contains(owner)
            if (expected == next && !claim) return@withLock
            fun PreferencesEditor.code(name: String, value: String?) =
                if (value == null) remove(name) else putString(name, value)
            fun write(codes: GalPairingCodes, rollback: Boolean): Boolean {
                val edit = prefs.edit().code(id, codes.current).code("previous/$id", codes.previous)
                // Keep old installations' pairing, but never bind a recreated id to a claimed group.
                if (claim) {
                    if (rollback) edit.remove(owner) else edit.putLong(owner, addedAt)
                }
                return edit.commit()
            }
            currentCoroutineContext().ensureActive()
            if (!runCatching { write(next, rollback = false) }.getOrDefault(false)) {
                // Both preference adapters can update memory before reporting a failed commit.
                runCatching { write(expected, rollback = true) }
                error("无法保存配对码，请检查本机存储空间。")
            }
        }
    }

    private companion object { val lock = Mutex() }
}

internal fun ByteArray.galCloudHex(): String = joinToString("") { it.toUByte().toString(16).padStart(2, '0') }

internal expect suspend fun pendingGalCloudUpload(
    context: PlatformContext, destination: WebDavBackupConfig, pairing: String,
): GalPendingUpload?

internal expect suspend fun listGalCloudSaves(context: PlatformContext, pairing: String): GalCloudSaveListing

internal expect suspend fun uploadGalCloudSave(
    context: PlatformContext, game: GalGame, destination: WebDavBackupConfig, pairing: String,
)

internal expect suspend fun importGalCloudSave(
    context: PlatformContext, game: GalGame, listing: GalCloudSaveListing, version: GalCloudSaveVersion, pairing: String,
): GalSaveBackup
