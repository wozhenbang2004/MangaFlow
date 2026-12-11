package dev.mangaflow.anime.cloud

import dev.mangaflow.anime.sources.animeHash
import dev.mangaflow.background.ApplicationOperations
import dev.mangaflow.json.JSONObject
import dev.mangaflow.net.HttpUrl.Companion.toHttpUrlOrNull
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.platform.storage.preferences
import dev.mangaflow.platform.storage.deleteSecret
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

internal enum class ShareRoute { QUARK, ONEDRIVE, VIDEO }

private val pastedUrl = Regex("""https://[^\s<>“”【】。；，]+""", RegexOption.IGNORE_CASE)
private val pastedCode = Regex("""(?:提取码|访问码|密碼|密码)\s*[:：]?\s*([a-zA-Z0-9]{1,32})(?![a-zA-Z0-9])""")

internal fun manualShare(title: String, input: String, code: String): ShareHint {
    val text = input.trim()
    val link = pastedUrl.findAll(text).take(2).toList().singleOrNull()?.value
    val address = link ?: text
    val password = code.trim().ifEmpty {
        if (link != null && link != text) pastedCode.find(text.replace(link, ""))?.groupValues?.get(1).orEmpty()
        else ""
    }
    return ShareHint("手动", title, address, password)
}

internal fun ShareHint.route(): ShareRoute? {
    if (url.length > 16384 || url.any { it.isISOControl() || it.isWhitespace() }) return null
    val uri = url.toHttpUrlOrNull() ?: return null
    if (!uri.isHttps || uri.port != 443 || uri.username.isNotEmpty() || uri.password.isNotEmpty()) return null
    return when (uri.host) {
        "pan.quark.cn" -> if (isQuarkShare(this)) ShareRoute.QUARK else null
        "1drv.ms", "onedrive.live.com" -> ShareRoute.ONEDRIVE
        else -> if (code.isBlank() && CloudFile("", uri.encodedPath).isVideo) ShareRoute.VIDEO else null
    }
}

internal class RemoteImportRejected(message: String) : IllegalStateException(message)
internal sealed interface TransferState {
    data class Running(val percent: Double? = null) : TransferState
    data class Ready(val files: List<CloudFile>, val directory: String, val reused: Boolean,
        val notice: String? = null) : TransferState
    data class Interrupted(val message: String, val submitted: Boolean) : TransferState
}

private fun RemoteImportTask.store() = JSONObject().put("account", accountId).put("task", id)
    .put("directory", directory).put("name", fileName).put("size", size).put("target", directoryId)
    .put("proof", proof).toString()

private fun restore(value: String) = JSONObject(value).run {
    RemoteImportTask(getString("account"), getString("task"), getString("directory"), getString("name"),
        getLong("size"), getString("target"), optString("proof"))
}

/** Share addresses are read only for a user-initiated submission. Restart only reconciles receipts. */
internal class ShareTransfers(private val context: PlatformContext, private val accounts: DriveAccounts) {
    private val scope = ApplicationOperations.get(context).scope
    private val journal by lazy { preferences(context, "anime_share_tasks") }
    private val davReceipts by lazy { preferences(context, "anime_dav_imports") }
    private val state = MutableStateFlow<Map<String, TransferState>>(emptyMap())
    val states = state.asStateFlow()
    private val gate = Mutex()
    private val slots = Semaphore(3)

    init {
        scope.launch(Dispatchers.IO) {
            for (entry in journal.all.keys.filter { it.startsWith("pending.") }) {
                val saved = journal.getString(entry) ?: continue
                val task = runCatching { restore(saved) }.getOrNull() ?: continue
                val owner = accounts.accounts.value.singleOrNull { it.enabled && it.id == task.accountId } ?: continue
                if (owner.importDir == task.directory) submit(entry.removePrefix("pending."), owner)
            }
        }
    }

    fun key(owner: CloudAccount, hint: ShareHint, destination: String, target: QuarkShareTarget? = null): String =
        animeHash(listOf(owner.id, owner.ownerId, destination, hint.quarkLink()?.url ?: hint.url,
            target?.mount.orEmpty(), target?.owner.orEmpty(), target?.fid.orEmpty()).joinToString("\u0000"))

    // Only an explicit tap may use this approval. Never follow search results in the background.
    // A different authority, account, mount, directory or Quark identity always asks again.
    private fun approvalKey(owner: CloudAccount, host: String, directory: String, target: QuarkShareTarget?) =
        animeHash(listOf(owner.id, owner.ownerId, host, owner.root, directory, target?.mount.orEmpty(),
            target?.owner.orEmpty(), target?.fid.orEmpty()).joinToString("\u0000"))

    fun approved(owner: CloudAccount, hint: ShareHint, target: QuarkShareTarget? = null): Boolean =
        journal.getString("approval." + owner.id) ==
            approvalKey(owner, hint.host, target?.destination ?: owner.importDir, target)

    fun approvedForAnyLink(owner: CloudAccount) = journal.getString("approval." + owner.id) != null

    fun revoke(owner: CloudAccount) { journal.edit().remove("approval." + owner.id).apply() }

    private fun clearReceipt(owner: CloudAccount, task: RemoteImportTask) {
        if (owner.kind == CloudKind.ONEDRIVE) deleteSecret(context, oneDriveReceiptKey(task))
        if (!owner.kind.nativeApi) davReceipts.edit().remove(task.id).apply()
    }

    suspend fun forget(owner: CloudAccount) = withContext(Dispatchers.IO) {
        val edit = journal.edit().remove("approval." + owner.id)
        for (entry in journal.all.keys) {
            val data = journal.getString(entry) ?: continue
            if (entry.startsWith("pending.")) {
                val task = runCatching { restore(data) }.getOrNull() ?: continue
                if (task.accountId != owner.id) continue
                clearReceipt(owner, task)
                edit.remove(entry)
            } else if (entry.startsWith("sending.") && data == owner.id) edit.remove(entry)
        }
        edit.apply()
    }

    fun approve(owner: CloudAccount, hint: ShareHint, target: QuarkShareTarget?) {
        val key = approvalKey(owner, hint.host, target?.destination ?: owner.importDir, target)
        journal.edit().putString("approval." + owner.id, key).apply()
    }

    private fun current(owner: CloudAccount): CloudDriveProvider {
        check(accounts.accounts.value.any { it == owner && it.enabled }) { "网盘账号已变化，请重新确认" }
        return accounts.provider(owner.id)
    }

    private fun remote(owner: CloudAccount): CloudRemoteImportProvider {
        val driver = current(owner)
        check(CloudCapability.REMOTE_IMPORT in driver.capabilities && driver is CloudRemoteImportProvider) {
            "此账号不支持分享转存"
        }
        return driver
    }

    suspend fun inspect(owner: CloudAccount, hint: ShareHint): RemoteMedia = withContext(Dispatchers.IO) {
        require(owner.importDir.isNotEmpty()) { "请先在网盘账号中设置转存目录" }
        require(when (hint.route()) {
            ShareRoute.ONEDRIVE -> owner.kind == CloudKind.ONEDRIVE
            ShareRoute.VIDEO -> owner.kind == CloudKind.PAN123 || !owner.kind.nativeApi
            else -> false
        }) { "链接与网盘账号不匹配" }
        remote(owner).inspectRemote(hint.url)
    }

    fun start(owner: CloudAccount, hint: ShareHint, media: RemoteMedia) {
        require(owner.id == media.accountId && owner.importDir == media.directory)
        submit(key(owner, hint, media.directory), owner, media)
    }

    fun start(owner: CloudAccount, hint: ShareHint, target: QuarkShareTarget, readOnly: Boolean = false) {
        launchTransfer(key(owner, hint, target.destination, target)) {
            current(owner)
            val result = if (readOnly) recheckQuarkShare(context, owner, target, hint)
                else importQuarkShare(context, owner, target, hint)
            TransferState.Ready(result.files, result.directory, result.reused, result.notice)
        }
    }

    fun uncertain(key: String) = journal.contains("sending.$key")

    // A user who checked the actual destination can clear a lost acknowledgement.
    // This never submits anything. The next submission still has to be confirmed.
    fun checkedDestination(owner: CloudAccount, key: String) {
        if (journal.getString("sending.$key") != owner.id) return
        revoke(owner)
        journal.edit().remove("sending.$key").apply()
        state.update { it - key }
    }

    fun resume(owner: CloudAccount, key: String) = submit(key, owner)

    private fun launchTransfer(key: String, action: suspend () -> TransferState.Ready) {
        scope.launch(Dispatchers.IO) {
            gate.withLock {
                if (state.value[key] is TransferState.Running) return@launch
                state.update { rows ->
                    val retained = rows.filterValues { it is TransferState.Running } +
                        rows.filterValues { it !is TransferState.Running }.entries.toList().takeLast(32).associate { it.toPair() }
                    retained + (key to TransferState.Running())
                }
            }
            val result = try {
                slots.withPermit { action() }
            } catch (failure: Exception) {
                currentCoroutineContext().ensureActive()
                if (failure is RemoteImportRejected) journal.edit().remove("pending.$key").remove("sending.$key").apply()
                TransferState.Interrupted(failure.driveMessage(), journal.getString("pending.$key") != null)
            }
            state.update { it + (key to result) }
        }
    }

    private fun submit(key: String, owner: CloudAccount, media: RemoteMedia? = null) = launchTransfer(key) {
        val pending = "pending.$key"
        val done = "done.$key"
        val sending = "sending.$key"
        val directory = owner.importDir
        journal.getString(done)?.let { digest ->
            val file = current(owner).list(directory).files.singleOrNull { it.key == digest }
            if (file != null) return@launchTransfer TransferState.Ready(listOf(file), directory, true)
            journal.edit().remove(done).apply()
            error("上次转存的文件已变化，请先核对目录，再重新转存")
        }
        val task = journal.getString(pending)?.let(::restore) ?: run {
            checkNotNull(media) { "未找到任务回执，请重新核对目录" }
            val driver = remote(owner)
            check(!uncertain(key)) { "上次转存未收到回执，请先核对目标目录" }
            val submitted = driver.startRemote(media) {
                current(owner)
                check(journal.edit().putString(sending, owner.id).commit()) { "未能保存转存意图" }
            }
            if (accounts.accounts.value.none { it.id == owner.id }) {
                clearReceipt(owner, submitted)
                journal.edit().remove(sending).apply()
                throw DriveAuthRequired()
            }
            check(journal.edit().putString(pending, submitted.store()).remove(sending).commit()) {
                "网盘已接收任务，但未能保存回执，请先核对目标目录"
            }
            if (driver is CloudStreamImportProvider) {
                driver.uploadRemote(submitted, media) { percent ->
                    state.update { it + (key to TransferState.Running(percent)) }
                }
            }
            submitted
        }
        check(task.accountId == owner.id && task.directory == directory) { "请恢复提交时的账号和目录" }
        repeat(60) { attempt ->
            if (attempt > 0) delay(minOf(15_000L, attempt * 2_000L))
            val progress = remote(owner).pollRemote(task)
            val file = progress.file
            if (file != null) {
                current(owner)
                check(file.accountId == owner.id && file.path == directory.trimEnd('/') + "/" + task.fileName &&
                    (file.directory && task.size < 0 || file.isVideo && file.size == task.size)) { "目标文件与回执不一致" }
                check(journal.edit().putString(done, file.key).remove(pending).commit()) { "转存完成，保存记录失败" }
                clearReceipt(owner, task)
                return@launchTransfer TransferState.Ready(listOf(file), directory, false)
            }
            state.update { it + (key to TransferState.Running(progress.percent)) }
        }
        error("网盘还未确认转存结果，可稍后查询原任务")
    }
}
