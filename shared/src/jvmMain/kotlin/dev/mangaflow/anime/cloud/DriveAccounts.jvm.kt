package dev.mangaflow.anime.cloud

import dev.mangaflow.anime.sources.animeHash
import dev.mangaflow.anime.sources.animeMediaUrl
import dev.mangaflow.json.JSONArray
import dev.mangaflow.json.JSONObject
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.platform.applicationContext
import dev.mangaflow.platform.randomUuid
import dev.mangaflow.platform.storage.deleteSecret
import dev.mangaflow.platform.storage.preferences
import dev.mangaflow.platform.storage.readSecret
import dev.mangaflow.platform.storage.writeSecret
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Credentials
import okhttp3.HttpUrl.Companion.toHttpUrl

internal interface NativeMediaDrive : CloudDriveProvider {
    suspend fun connect(): String
}

private var instance: RegisteredDrives? = null

@Synchronized
internal actual fun driveAccounts(context: PlatformContext): DriveAccounts? =
    instance ?: RegisteredDrives(applicationContext(context)).also { instance = it }

// Bind the secure reference to its audience. Changing a saved endpoint cannot retarget a grant.
private val CloudAccount.secretKey: String
    get() = "anime.dav." + animeHash("$id\u0000$endpoint\u0000$username\u0000$kind")

private fun CloudAccount.normalized(): CloudAccount {
    if (kind.nativeApi) {
        val app = username.trim()
        require(app.isNotEmpty() && app.length <= 256 && app.none { it.isWhitespace() || it.isISOControl() }) {
            "请填写已获批的开放平台应用 ID"
        }
        val base = davPath(root)
        val canCopy = kind == CloudKind.PAN115
        val canImport = canCopy || kind == CloudKind.PAN123 || kind == CloudKind.ONEDRIVE
        val dest = if (canImport && importDir.isNotBlank()) davPath(importDir) else ""
        require(kind != CloudKind.PAN123 || dest != "/") { "123 云盘转存需选择已存在的非根目录" }
        require(dest.isEmpty() || dest.underRoot(base)) { "转存目录必须在授权目录内" }
        require(!canCopy || !autoImport || dest.isNotBlank()) { "请选择转存目录" }
        return copy(id = id.ifBlank { randomUuid() }, endpoint = requireNotNull(kind.api), username = app,
            label = label.trim().ifBlank { kind.label }, root = base, importDir = dest, autoImport = canCopy && autoImport)
    }
    val raw = endpoint.trim()
    require('?' !in raw && '#' !in raw) { "请填写不带查询参数或片段的网盘地址。" }
    val url = animeMediaUrl(raw).toString().toHttpUrl()
    require(url.isHttps) { "请使用 HTTPS 网盘地址。" }
    val base = url.toString().trimEnd('/')
    val dav = if (kind == CloudKind.OPENLIST && !base.endsWith("/dav")) "$base/dav" else base
    val user = username.trim()
    require(':' !in user && user.none(Char::isISOControl)) { "网盘用户名含有无效字符。" }
    val folder = davPath(root)
    val destination = if (importDir.isBlank()) "" else davPath(importDir)
    require(destination.isEmpty() || destination.underRoot(folder)) { "转存目录必须在授权目录下。" }
    require(!autoImport || destination.isNotEmpty()) { "请先选择转存目录。" }
    return copy(id = id.ifBlank { randomUuid() }, endpoint = dav, username = user, root = folder,
        importDir = destination, label = label.trim().ifBlank { url.host }, ownerId = "")
}

private data class Registration(val account: CloudAccount, val features: Set<CloudCapability>) {
    val native by lazy { OpenSession() }
    fun encode(): JSONObject = with(account) {
        JSONObject().put("id", id).put("kind", kind.name).put("label", label)
            .put("endpoint", endpoint).put("username", username).put("root", root).put("ownerId", ownerId)
            .put("enabled", enabled).put("importDir", importDir).put("autoImport", autoImport)
            .put("copy", CloudCapability.COPY in features).put("quota", CloudCapability.QUOTA in features)
            .put("remoteImport", CloudCapability.REMOTE_IMPORT in features)
    }
}

private class RegisteredDrives(private val context: PlatformContext) : DriveAccounts {
    private val disk = preferences(context, "anime_media_accounts")
    private val changes = Mutex()
    @Volatile private var records = restore()
    private val state = MutableStateFlow(records.map { it.account })
    override val accounts = state.asStateFlow()

    private fun restore(): List<Registration> {
        val data = disk.getString("mounts") ?: return emptyList()
        val rows = JSONArray(data)
        return List(rows.length()) { index ->
            val row = rows.getJSONObject(index)
            val account = CloudAccount(row.getString("id"), CloudKind.valueOf(row.getString("kind")),
                row.getString("label"), row.getString("endpoint"), row.getString("username"), row.getString("root"),
                row.optBoolean("enabled", true), row.optString("importDir"), row.optBoolean("autoImport"), row.optString("ownerId")).normalized()
            Registration(account, if (account.kind.nativeApi) nativeCapabilities(account)
                else davCapabilities(row.optBoolean("copy"), row.optBoolean("quota"),
                    account.username.isNotBlank() && account.importDir.isNotBlank() && row.optBoolean("remoteImport")))
        }
    }

    private fun publish(next: List<Registration>) {
        val value = JSONArray(next.map(Registration::encode)).toString()
        check(disk.edit().putString("mounts", value).commit()) { "网盘账号保存失败，请检查可用空间。" }
        records = next
        state.value = next.map { it.account }
    }

    private fun find(id: String) = records.firstOrNull { it.account.id == id }

    private fun authorization(account: CloudAccount): String? {
        if (account.username.isEmpty()) return null
        return try {
            readSecret(context, account.secretKey)
        } catch (_: Exception) { null } ?: throw DriveAuthRequired()
    }

    override fun provider(id: String): CloudDriveProvider {
        val registration = find(id) ?: throw DriveAuthRequired()
        if (registration.account.kind.nativeApi) return nativeProvider(registration, registration.account)
        fun checkActive() {
            if (find(id) !== registration || !registration.account.enabled) throw DriveAuthRequired()
        }
        return DavDrive(context, registration.account, registration.features, ::checkActive) {
            checkActive()
            authorization(registration.account)
        }
    }

    private fun createProvider(account: CloudAccount, session: OpenSession,
        token: suspend (dev.mangaflow.net.NetworkClient, String?) -> String): NativeMediaDrive = when (account.kind) {
        CloudKind.ONEDRIVE -> OneDrive(context, account, session, token)
        CloudKind.BAIDU -> BaiduDrive(context, account, session, token)
        CloudKind.ALIPAN -> AlipanDrive(context, account, session, token)
        CloudKind.PAN115, CloudKind.PAN123 -> OpenDrive(context, account, session, token)
        else -> error("该服务使用 WebDAV 授权")
    }

    private fun nativeProvider(record: Registration, account: CloudAccount, validating: Boolean = false): NativeMediaDrive {
        fun current() {
            if (find(account.id) !== record || !record.account.enabled && !validating) throw DriveAuthRequired()
        }
        return createProvider(account, record.native) { client, rejected ->
            current()
            val grant = record.native.access(account, client, rejected, {
                OpenGrant.decode(authorization(record.account) ?: throw DriveAuthRequired())
            }) { updated ->
                changes.withLock {
                    current()
                    writeSecret(context, record.account.secretKey, updated.encode())
                }
            }
            current()
            grant.token
        }
    }

    override suspend fun authorize115(account: CloudAccount, onCode: suspend (String) -> Unit): CloudAccount {
        require(account.kind == CloudKind.PAN115)
        return register(account, "") { url, _ -> onCode(url) }
    }

    override suspend fun authorizeWithCode(account: CloudAccount, password: String,
        onCode: suspend (String, String) -> Unit): CloudAccount {
        require(account.kind == CloudKind.BAIDU || account.kind == CloudKind.ALIPAN || account.kind == CloudKind.ONEDRIVE)
        if (account.kind == CloudKind.ONEDRIVE) require(password.isEmpty()) { "OneDrive 公共客户端无需密钥" }
        else require(password.isNotBlank() || account.id.isNotBlank()) { "请填写已获批应用的密钥" }
        return register(account, password.trim(), onCode)
    }

    override suspend fun save(account: CloudAccount, password: String): CloudAccount =
        register(account, password, null)

    private suspend fun register(account: CloudAccount, password: String, onCode: (suspend (String, String) -> Unit)?)
        : CloudAccount = withContext(Dispatchers.IO) {
        val previous = find(account.id)
        if (previous != null && onCode == null && password.isEmpty() && account == previous.account.copy(enabled = false)) {
            changes.withLock {
                check(find(account.id) === previous) { "账号已变更，请重新打开设置。" }
                publish(records.map { if (it === previous) previous.copy(account = account) else it })
            }
            return@withContext account
        }
        val draft = account.normalized()
        require(account.id.isBlank() || previous != null) { "账号已移除，请重新添加。" }
        require(previous == null || previous.account.secretKey == draft.secretKey) {
            "更换网盘服务或用户名时，请添加新账号。"
        }
        require(password.isEmpty() || draft.username.isNotEmpty()) { "请输入网盘用户名。" }
        val auth: String?
        val next: CloudAccount
        val features: Set<CloudCapability>
        // Network work stays outside the registration lock. A changed user cannot inherit a previous library.
        if (draft.kind.nativeApi) {
            val appSecret = if (onCode != null && draft.kind in setOf(CloudKind.BAIDU, CloudKind.ALIPAN) && password.isBlank()) {
                // The registration and account identity must still be the same. Read only
                // the already-protected developer credential, not a browser login or password.
                check(previous != null && previous.account.secretKey == draft.secretKey) { "请填写已获批应用的密钥。" }
                try {
                    OpenGrant.decode(authorization(previous.account) ?: throw DriveAuthRequired())
                        .applicationSecret(draft.kind)
                } catch (_: Exception) {
                    error("本机原应用密钥不可用，请重新填写已获批应用的密钥后授权。")
                }
            } else password
            val grant = when {
                draft.kind == CloudKind.ONEDRIVE && onCode != null ->
                    openExchange(context) { signInOneDrive(it, draft.username, onCode) }
                draft.kind == CloudKind.PAN115 && onCode != null ->
                    openExchange(context) { signIn115(it, draft.username) { url -> onCode(url, "") } }
                draft.kind == CloudKind.ALIPAN && onCode != null ->
                    openExchange(context) { signInAlipan(it, draft.username, appSecret, onCode) }
                draft.kind == CloudKind.BAIDU && onCode != null ->
                    openExchange(context) { signInBaidu(it, draft.username, appSecret, onCode) }
                draft.kind == CloudKind.PAN123 && password.isNotBlank() ->
                    openExchange(context) { exchange123(it, draft.username, password.trim()) }
                previous != null && password.isEmpty() -> null
                else -> error(if (draft.kind == CloudKind.PAN123) "请填写 123 云盘 Client Secret" else "请先扫码授权")
            }
            val instance = if (grant == null) nativeProvider(requireNotNull(previous), draft, validating = true)
                else createProvider(draft, OpenSession()) { _, rejected ->
                    if (rejected != null) throw DriveAuthRequired()
                    grant.token
                }
            val owner = instance.connect()
            require(previous == null || previous.account.ownerId == owner) { "授权的网盘账号已变化，请单独添加新账号" }
            next = draft.copy(ownerId = owner)
            features = instance.capabilities
            auth = grant?.encode()
        } else {
            next = draft
            auth = when {
                next.username.isEmpty() -> null
                password.isEmpty() && previous != null -> authorization(previous.account)
                else -> Credentials.basic(next.username, password, Charsets.UTF_8)
            }
            features = DavDrive(context, next, emptySet()) { auth }.connect()
        }
        val registration = Registration(next, features)
        changes.withLock {
            check(find(next.id) === previous) { "账号已变更，请重新打开设置。" }
            val updated = if (previous == null) records + registration
                else records.map { if (it === previous) registration else it }
            val replace = auth != null && (previous == null || password.isNotEmpty() || onCode != null)
            val old = if (replace && previous != null) runCatching { readSecret(context, next.secretKey) }.getOrNull() else null
            if (replace) writeSecret(context, next.secretKey, requireNotNull(auth))
            try {
                publish(updated)
            } catch (failure: Exception) {
                if (replace) {
                    if (old == null) deleteSecret(context, next.secretKey)
                    else writeSecret(context, next.secretKey, old)
                }
                throw failure
            }
        }
        next
    }

    override suspend fun remove(id: String) = withContext(Dispatchers.IO) {
        changes.withLock {
            val record = find(id) ?: return@withLock
            if (record.account.username.isNotEmpty()) deleteSecret(context, record.account.secretKey)
            publish(records - record)
        }
    }

    override suspend fun prefer(id: String) = withContext(Dispatchers.IO) {
        changes.withLock {
            val record = find(id) ?: throw DriveAuthRequired()
            publish(listOf(record) + (records - record))
        }
    }
}
