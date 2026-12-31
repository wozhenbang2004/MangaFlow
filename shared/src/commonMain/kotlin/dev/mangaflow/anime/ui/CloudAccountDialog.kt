package dev.mangaflow.anime.ui

import dev.mangaflow.ui.MangaFormField
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.CloudSync
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.mangaflow.enhancement.ui.mediaSettingsPage
import io.github.alexzhirkevich.qrose.rememberQrCodePainter
import kotlinx.coroutines.Job
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import dev.mangaflow.anime.cloud.*
import dev.mangaflow.ui.FloatingPanel
import dev.mangaflow.ui.LocalMangaWindow
import dev.mangaflow.ui.PreferenceHeading
import dev.mangaflow.ui.SettingsToggle
import dev.mangaflow.ui.SettingsLinkRow
import dev.mangaflow.ui.motion.*
import dev.mangaflow.ui.settingsInputColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Saved connection configuration is not a receipt of a current online login. */
internal fun driveConnectionSummary(accounts: List<CloudAccount>): String {
    if (accounts.isEmpty()) return "尚未配置"
    val enabled = accounts.count { it.enabled }
    return "已配置 ${accounts.size} · 已启用 $enabled · 已停用 ${accounts.size - enabled}"
}

internal enum class DrivePage { HOME, ACCOUNT, INDEX, PREFERENCES }

internal class DriveSettingsNavigation {
    var page by mutableStateOf(DrivePage.HOME)
    var editing by mutableStateOf<CloudAccount?>(null)
    var pending by mutableStateOf(false)
    var scan by mutableStateOf<Job?>(null)
    var error by mutableStateOf<String?>(null)
    var note by mutableStateOf<String?>(null)
    var folder by mutableStateOf<DriveFolder?>(null)

    fun show(next: DrivePage, account: CloudAccount? = null) {
        error = null
        note = null
        editing = account
        folder = null
        page = next
    }
    fun back(): Boolean {
        if (pending) {
            scan?.cancel()
            return true
        }
        if (folder != null) {
            folder = folder?.back()
            return true
        }
        if (page == DrivePage.HOME) return false
        show(DrivePage.HOME)
        return true
    }
}

@Composable
internal fun CloudAccountDialog(media: CloudMedia, onDismiss: () -> Unit) {
    var visible by remember { mutableStateOf(true) }
    val navigation = remember { DriveSettingsNavigation() }
    fun back() { if (!navigation.back()) visible = false }
    MotionDialog(visible, ::back, properties = animePanelDialogProperties, maximumWidth = 540.dp, onClosed = onDismiss) {
        FloatingPanel(Modifier.padding(horizontal = 12.dp).imePadding().fillMaxWidth()) {
            Column(Modifier.heightIn(max = minOf(LocalMangaWindow.current.height * .88f, 730.dp))) {
                DriveSettingsPane(media, navigation, visible, embedded = false, back = ::back, close = { visible = false })
            }
        }
    }
}

/** Settings and the source picker share a single page. Do not stack a second dialog over the player. */
@Composable
internal fun ColumnScope.DriveSettingsPane(media: CloudMedia, navigation: DriveSettingsNavigation, visible: Boolean,
    embedded: Boolean, back: () -> Unit, close: () -> Unit, onAccountSaved: ((String) -> Unit)? = null,
    canUseAccount: (() -> Boolean)? = null) {
    val accounts by media.accounts.accounts.collectAsStateWithLifecycle()
    val preference by media.discovery.preference.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val page = navigation.page
    val editing = navigation.editing
    val defaultId = accounts.firstOrNull { it.enabled }?.id
    val enabled = visible && !navigation.pending
    val colors = MaterialTheme.colorScheme
    fun show(next: DrivePage, account: CloudAccount? = null) = navigation.show(next, account)
    // The embedded editor may receive the last click before the host's next composition.
    // Check ownership and input acceptance at the actual start of each operation.
    fun canStartAccountAction() = canUseAccount == null || (!navigation.pending && canUseAccount())
    fun perform(action: suspend () -> Unit) {
        if (!enabled || navigation.pending || !canStartAccountAction()) return
        navigation.pending = true
        navigation.error = null
        navigation.note = null
        scope.launch {
            try { action() }
            catch (cancel: CancellationException) { throw cancel }
            catch (failure: Exception) { navigation.error = failure.driveMessage() }
            finally { navigation.pending = false }
        }
    }
    val homeScroll = rememberScrollState()
    var advanced by remember { mutableStateOf(false) }
    var showDisabled by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().weight(1f, fill = embedded).padding(horizontal = 16.dp, vertical = 10.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (embedded || page != DrivePage.HOME) MotionIconButton(back, Modifier.size(44.dp), enabled, "返回上一级") {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, "返回", Modifier.size(20.dp))
            }
            PreferenceHeading(when (page) {
                DrivePage.HOME -> "网盘账号"
                DrivePage.ACCOUNT -> when {
                    navigation.folder != null -> "浏览网盘"
                    editing == null -> "添加网盘"
                    else -> "账号与授权"
                }
                DrivePage.INDEX -> "自定义网盘搜索"
                DrivePage.PREFERENCES -> "片源偏好"
            }, Modifier.weight(1f))
            if (navigation.pending) MotionBusyIndicator(Modifier.size(16.dp), strokeWidth = 1.5.dp)
            MotionIconButton({ navigation.scan?.cancel(); close() }, Modifier.size(44.dp),
                enabled || navigation.scan != null, "关闭") {
                Icon(Icons.Outlined.Close, "关闭", Modifier.size(20.dp))
            }
        }
        val message = navigation.error ?: navigation.note
        if (message != null) {
            val failed = navigation.error != null
            val ink = if (failed) colors.onErrorContainer else colors.onPrimaryContainer
            Row(Modifier.fillMaxWidth().background(if (failed) colors.errorContainer else colors.primaryContainer,
                RoundedCornerShape(14.dp)).padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(message, Modifier.weight(1f).heightIn(max = 88.dp).verticalScroll(rememberScrollState())
                    .semantics { liveRegion = LiveRegionMode.Polite }.padding(vertical = 8.dp),
                    color = ink, style = MaterialTheme.typography.bodySmall)
                MotionIconButton({
                    navigation.error = null
                    navigation.note = null
                }, Modifier.size(44.dp), enabled, "收起提示") {
                    Icon(Icons.Outlined.Close, "收起提示", Modifier.size(18.dp), tint = ink)
                }
            }
        }
        val bodyMotion = Modifier.mediaSettingsPage(page, true)
        key(page, editing?.id) {
            val scroll = if (page == DrivePage.HOME) homeScroll else rememberScrollState()
            val browsing = navigation.folder != null
            Column(Modifier.fillMaxWidth().weight(1f, fill = browsing).then(bodyMotion)
                .then(if (browsing) Modifier else Modifier.verticalScroll(scroll))
                .padding(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                when (page) {
                    DrivePage.HOME -> {
                        val (available, disabled) = remember(accounts) { accounts.partition { it.enabled } }
                        val summary = remember(accounts) { driveConnectionSummary(accounts) }
                        Column(Modifier.fillMaxWidth().background(colors.secondaryContainer, RoundedCornerShape(18.dp))
                            .padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(summary, color = colors.onSecondaryContainer, style = MaterialTheme.typography.titleSmall)
                            if (accounts.isEmpty()) Text("连接自有网盘后，可以在选择片源时查找网盘资源。",
                                color = colors.onSecondaryContainer, style = MaterialTheme.typography.bodySmall)
                            MotionButton({ show(DrivePage.ACCOUNT) }, Modifier.fillMaxWidth(), enabled) {
                                Icon(Icons.Outlined.CloudSync, null, Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(if (accounts.isEmpty()) "连接自有网盘" else "添加网盘账号")
                            }
                        }
                        val accountRow: @Composable (CloudAccount) -> Unit = { account ->
                            key(account.id) {
                                val status = if (!account.enabled) "已停用" else if (account.id == defaultId) "默认启用" else "已启用"
                                SettingsLinkRow(account.label, "${account.kind.label} · $status",
                                    Icons.Outlined.CloudSync, compact = true, enabled = enabled) {
                                    show(DrivePage.ACCOUNT, account)
                                }
                            }
                        }
                        available.forEach { accountRow(it) }
                        if (disabled.isNotEmpty() && available.isNotEmpty()) {
                            SettingsLinkRow("已停用 · ${disabled.size} 个账号", if (showDisabled) "收起" else "查看或重新启用",
                                if (showDisabled) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                                compact = true, enabled = enabled) { showDisabled = !showDisabled }
                        }
                        if (showDisabled || available.isEmpty()) disabled.forEach { accountRow(it) }
                        SettingsLinkRow(if (advanced) "收起高级设置" else "高级设置", "片源偏好 · 自定义搜索",
                            Icons.Outlined.Tune, compact = true, enabled = enabled) { advanced = !advanced }
                        if (advanced) {
                            SettingsLinkRow("片源偏好", if (preference.fast) "优先小文件" else "优先高清片源",
                                Icons.Outlined.Tune, compact = true, enabled = enabled) { show(DrivePage.PREFERENCES) }
                            SettingsLinkRow("自定义网盘搜索", if (media.index.endpoint.isBlank()) "正在使用内置搜索" else "正在使用自定义服务",
                                Icons.Outlined.Search, compact = true, enabled = enabled) { show(DrivePage.INDEX) }
                        }
                    }
                    DrivePage.ACCOUNT -> DriveForm(
                        media, editing, editing?.id == defaultId, enabled, ::perform,
                        navigation = navigation,
                        cancelScan = { navigation.scan?.cancel() }, registerScan = { navigation.scan = it },
                        onSaved = onAccountSaved ?: { show(DrivePage.HOME); navigation.note = it },
                        canStartAccountAction = ::canStartAccountAction, canUseAccount = canUseAccount ?: { true },
                        embeddedScan = canUseAccount?.let { { navigation.scan } },
                    )
                    DrivePage.INDEX -> IndexForm(media.index.endpoint, enabled) { address, token ->
                        perform {
                            media.index.configure(address, token)
                            show(DrivePage.HOME)
                            navigation.note = if (address.isBlank()) "已恢复内置搜索" else "已保存搜索设置"
                        }
                    }
                    DrivePage.PREFERENCES -> PreferenceForm(preference, accounts.filter { it.enabled }, enabled) { value ->
                        perform {
                            media.discovery.setPreference(value)
                            show(DrivePage.HOME)
                            navigation.note = "已保存片源偏好"
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ColumnScope.DriveForm(
    media: CloudMedia, account: CloudAccount?, isDefault: Boolean, active: Boolean,
    perform: (suspend () -> Unit) -> Unit, cancelScan: () -> Unit, registerScan: (Job?) -> Unit,
    onSaved: (String) -> Unit,
    canStartAccountAction: () -> Boolean, canUseAccount: () -> Boolean,
    embeddedScan: (() -> Job?)?, navigation: DriveSettingsNavigation,
) {
    val original = account ?: CloudAccount("", CloudKind.WEBDAV, "", "", "")
    var draft by remember { mutableStateOf(original) }
    var password by remember { mutableStateOf("") }
    var quota by remember { mutableStateOf<String?>(null) }
    var removing by remember { mutableStateOf(false) }
    var advanced by remember { mutableStateOf(original.root != "/" || original.importDir.isNotBlank()) }
    var scanning by remember { mutableStateOf(false) }
    var code by remember { mutableStateOf<String?>(null) }
    var userCode by remember { mutableStateOf("") }
    var picking by remember { mutableStateOf(account == null) }
    val native = draft.kind.nativeApi
    val microsoft = draft.kind == CloudKind.ONEDRIVE
    val remote = draft.kind == CloudKind.PAN123 || microsoft
    val allowCopy = !native || draft.kind == CloudKind.PAN115
    val deviceCode = microsoft || draft.kind == CloudKind.ALIPAN || draft.kind == CloudKind.BAIDU
    val scan = draft.kind == CloudKind.PAN115 || deviceCode
    val folder = navigation.folder
    if (folder != null && account != null) {
        fun current() = navigation.folder === folder && canStartAccountAction() &&
            media.account(account.id) == account && folder.account == account
        DriveBrowser(media, folder, active, ::current, navigate = { navigation.folder = it },
            onAccountSettings = {
                if (current() && navigation.page == DrivePage.ACCOUNT && navigation.editing == account) {
                    // Stay in the existing form so unsaved directory and credential edits survive.
                    navigation.folder = null
                    navigation.note = null
                    navigation.error = "网盘授权已失效，请重新授权。"
                }
            }) {
            val path = folder.path
            val rootAllowed = draft.importDir.isBlank() || draft.importDir.inDriveRoot(path)
            val importAllowed = path.inDriveRoot(draft.root) && (draft.kind != CloudKind.PAN123 || path != "/")
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                MotionTextButton({
                    if (current() && rootAllowed) {
                        draft = draft.copy(root = path)
                        advanced = true
                        navigation.note = "已填入搜索目录，验证并保存后生效"
                        navigation.folder = null
                    }
                }, enabled = active && rootAllowed) { Text("用作搜索目录") }
                if (allowCopy || remote) MotionTextButton({
                    if (current() && importAllowed) {
                        draft = draft.copy(importDir = path, autoImport = draft.autoImport && draft.importDir == path)
                        advanced = true
                        navigation.note = "已填入转存目录，验证并保存后生效"
                        navigation.folder = null
                    }
                }, enabled = active && importAllowed) { Text("用作转存目录") }
            }
            if (!rootAllowed) AnimeQuietLabel("当前转存目录在此目录外，请先修改或清空转存目录。")
            if ((allowCopy || remote) && !importAllowed) AnimeQuietLabel(
                if (draft.kind == CloudKind.PAN123 && path == "/") "请选择非根目录。"
                else "转存位置须在搜索目录内。")
        }
        return
    }
    fun startScan() {
        if (scanning || !active) return
        val requested = draft
        perform {
            scanning = true
            registerScan(kotlinx.coroutines.currentCoroutineContext()[Job])
            try {
                if (deviceCode) {
                    media.accounts.authorizeWithCode(requested, password) { url, pin ->
                        userCode = pin
                        code = url
                    }
                } else media.accounts.authorize115(requested) { code = it }
                password = ""
                onSaved(requested.kind.label + " 授权已保存")
            } finally {
                registerScan(null)
                code = null
                userCode = ""
                scanning = false
            }
        }
    }
    if (scanning) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            val data = code
            if (data == null) DriveHint("正在获取授权二维码")
            else {
                DriveHint(when {
                    userCode.isNotBlank() -> "扫码前往官方授权页，输入下方设备码并确认授权。"
                    deviceCode -> "扫码前往官方授权页，确认授权。"
                    else -> "请用 115 客户端扫码，在手机上确认授权。"
                })
                if (userCode.isNotBlank()) SelectionContainer {
                    Text(userCode, style = MaterialTheme.typography.titleLarge)
                }
                Image(rememberQrCodePainter(data), draft.kind.label + " 授权二维码", Modifier.size(224.dp)
                    .background(Color.White, RoundedCornerShape(12.dp)).padding(18.dp))
                if (deviceCode && data.startsWith("https://")) {
                    val opener = androidx.compose.ui.platform.LocalUriHandler.current
                    var unavailable by remember(data) { mutableStateOf(false) }
                    val renderedScan = embeddedScan?.invoke()
                    val renderedUserCode = userCode
                    MotionTextButton({
                        // A canceled or restarted authorization may reuse the provider URL.
                        // Only the still-running scan that displayed this code may open it.
                        if (canUseAccount() && (embeddedScan == null ||
                                renderedScan?.isActive == true && embeddedScan() === renderedScan &&
                                scanning && code == data && userCode == renderedUserCode)) {
                            unavailable = runCatching { opener.openUri(data) }.isFailure
                        }
                    }) { Text("在本机打开官方授权页") }
                    if (unavailable) DriveHint("无法打开授权页，请使用其他设备扫码。")
                }
            }
            MotionTextButton(cancelScan) { Text("取消扫码") }
        }
        return
    }
    if (removing && account != null) {
        DriveHint("从这台设备移除「${account.label}」并清除登录凭据？网盘文件和已下载的视频都会保留。")
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            MotionTextButton({ removing = false }, enabled = active) { Text("取消") }
            MotionButton({
                perform {
                    media.accounts.remove(account.id)
                    // The account is already removed. Report cleanup failures separately
                    // and clear only the removed account's preference, not a stale snapshot.
                    val unfinished = mutableListOf<String>()
                    try { media.transfers.forget(account) }
                    catch (cancel: CancellationException) { throw cancel }
                    catch (_: Exception) { unfinished += "转存记录" }
                    try { media.discovery.clearPreferenceForRemovedAccount(account.id) }
                    catch (cancel: CancellationException) { throw cancel }
                    catch (_: Exception) { unfinished += "片源偏好" }
                    onSaved(if (unfinished.isEmpty()) "已移除本机账号"
                        else "已移除本机账号；" + unfinished.joinToString("、") + "清理未完成")
                }
            }, enabled = active, colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)) {
                Text("确认移除")
            }
        }
        return
    }
    if (account == null) {
        if (picking) {
            DriveHint("选择网盘服务。每台设备单独授权。使用官方授权的网盘不会要求你把网盘账号密码或浏览器 Cookie 交给 Kayo。")
            CloudKind.entries.forEach { kind ->
                SettingsLinkRow(kind.label, when (kind) {
                    CloudKind.WEBDAV -> "已有的 HTTPS 文件目录"
                    CloudKind.OPENLIST -> "已有合法授权的网盘挂载"
                    CloudKind.ONEDRIVE -> "个人账号 · 设备码授权"
                    CloudKind.PAN123 -> "开放平台应用授权"
                    CloudKind.PAN115 -> "App ID · 扫码授权"
                    CloudKind.BAIDU -> "官方设备码/网页登录 · 需获批应用"
                    CloudKind.ALIPAN -> "官方扫码 · 需获批应用"
                }, Icons.Outlined.CloudSync, compact = true, enabled = active) {
                    if (draft.kind != kind) {
                        password = ""
                        draft = original.copy(kind = kind)
                        advanced = kind == CloudKind.ONEDRIVE || kind == CloudKind.PAN123
                    }
                    picking = false
                }
            }
            val official = androidx.compose.ui.platform.LocalUriHandler.current
            SettingsLinkRow("夸克网盘", "官方网页版 · 尚未获 Kayo 直接文件授权",
                Icons.Outlined.CloudSync, compact = true, enabled = active) {
                if (canStartAccountAction() && runCatching { official.openUri("https://pan.quark.cn/") }.isFailure)
                    navigation.error = "无法打开夸克官方页面，请稍后重试。"
            }
            DriveHint("夸克支持官方网页和官方网盘 Skill，但 Kayo 暂无获得授权的直接文件 API。打开官网不会把登录态转交 Kayo；已有符合服务条款的授权挂载仍可在 OpenList 中连接。")
            return
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(draft.kind.label, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            MotionTextButton({ picking = true }, enabled = active) { Text("切换服务") }
        }
        DriveHint(when (draft.kind) {
            CloudKind.PAN115 -> "填写获批应用的 App ID，随后用 115 客户端扫码。"
            CloudKind.ONEDRIVE -> "使用允许个人账号和设备码登录的 Microsoft 应用 ID。授权文件读写后，可将分享复制到指定目录。"
            CloudKind.PAN123 -> "使用本人 123 云盘开放平台应用的凭据授权。可将视频直链转存到非根目录。"
            CloudKind.BAIDU -> "通过百度官方设备码页面登录并确认网盘权限。首先需要本人在百度网盘开放平台注册并获批的应用 API Key 与 Secret Key；这里不是百度账号密码输入框。"
            CloudKind.ALIPAN -> "通过阿里云盘官方扫码确认网盘权限。首先需要本人获批的开放平台 Client ID 与 Client Secret；这里不是阿里云盘账号密码输入框。"
            CloudKind.OPENLIST -> "填写已有的 HTTPS OpenList 站点。仅连接本人已获合法授权、且服务允许的挂载目录；不是网盘官网登录入口。"
            else -> "填写公网可访问的 HTTPS 地址。匿名目录可留空用户名和密码。"
        })
        if (draft.kind == CloudKind.BAIDU || draft.kind == CloudKind.ALIPAN || draft.kind == CloudKind.OPENLIST) {
            val official = androidx.compose.ui.platform.LocalUriHandler.current
            val (label, url) = when (draft.kind) {
                CloudKind.BAIDU -> "打开百度网盘开放平台 · 申请应用" to "https://pan.baidu.com/union"
                CloudKind.ALIPAN -> "查看阿里云盘官方第三方应用信息" to "https://www.aliyundrive.com/download/externalApplications"
                else -> "查看夸克官方网页版与授权方式" to "https://pan.quark.cn/"
            }
            MotionTextButton(onClick = {
                if (canStartAccountAction() && runCatching { official.openUri(url) }.isFailure)
                    navigation.error = "无法打开官方页面，请稍后重试。"
            }, enabled = active) { Text(label) }
            if (draft.kind == CloudKind.BAIDU || draft.kind == CloudKind.ALIPAN)
                DriveHint("没有获批应用凭据时，Kayo 无法代发官方文件权限授权；请使用官方应用或申请后再回来。")
        }
        if (!native) AnimeTextField(draft.endpoint, { draft = draft.copy(endpoint = it) },
            if (draft.kind == CloudKind.OPENLIST) "OpenList 站点地址" else "WebDAV 地址",
            enabled = active, emptyHint = "https://")
        AnimeTextField(draft.username, { draft = draft.copy(username = it) },
            when (draft.kind) {
                CloudKind.PAN115 -> "已获批的应用 App ID"
                CloudKind.ONEDRIVE -> "应用程序（客户端）ID"
                CloudKind.PAN123 -> "Client ID"
                CloudKind.ALIPAN -> "应用 Client ID（不是网盘账号）"
                CloudKind.BAIDU -> "应用 API Key（不是手机号）"
                else -> "用户名"
            }, enabled = active)
    } else {
        val features = remember(account) { runCatching { media.accounts.provider(account.id).capabilities }.getOrDefault(emptySet()) }
        Text(account.label, style = MaterialTheme.typography.titleMedium)
        DriveHint(listOfNotNull(account.kind.label, account.ownerId.takeIf { it.isNotBlank() },
            account.endpoint.takeUnless { native }).joinToString(" · "))
        DriveHint(buildList {
            if (CloudCapability.LIST in features) add("目录")
            if (CloudCapability.ORIGINAL in features) add("原文件")
            if (CloudCapability.DOWNLOAD in features) add("下载")
            if (CloudCapability.SUBTITLE in features) add("外挂字幕")
            if (CloudCapability.TRANSCODE in features) add("网盘转码")
            if (CloudCapability.COPY in features) add("盘内复制")
            if (CloudCapability.REMOTE_IMPORT in features) add(when {
                microsoft -> "分享转存"
                native -> "直链云下载"
                else -> "直链上传"
            })
        }.joinToString(" · ").ifBlank { "当前账号不可用" })
        if (account.enabled) {
            if (CloudCapability.LIST in features) SettingsLinkRow(
                "浏览网盘文件", "选择目录 · 筛选文件 · 查看大小",
                Icons.Outlined.FolderOpen, compact = true, enabled = active && draft.enabled,
            ) {
                if (canStartAccountAction() && media.account(account.id) == account) {
                    navigation.note = null
                    navigation.error = null
                    navigation.folder = DriveFolder(account, account.root)
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                MotionTextButton({
                    quota = null
                    perform {
                        val info = media.accounts.provider(account.id).list(account.root)
                        quota = buildList {
                            add("当前目录可访问")
                            info.available?.let { add("可用 ${animeBytes(it)}") }
                            info.used?.let { add("已用 ${animeBytes(it)}") }
                            if (info.available == null && info.used == null) add("服务器未返回容量")
                        }.joinToString(" · ")
                    }
                }, enabled = active) { Text("检查授权和容量") }
                if (!isDefault) MotionTextButton({
                    perform { media.accounts.prefer(account.id); onSaved("已设为默认网盘") }
                }, enabled = active) { Text("设为默认") }
            }
            quota?.let { DriveHint(it) }
        }
        var approved by remember(account) { mutableStateOf(media.transfers.approvedForAnyLink(account)) }
        if (approved) MotionTextButton({
            if (canStartAccountAction()) {
                media.transfers.revoke(account)
                approved = false
            }
        }, enabled = active) { Text("取消分享自动转存授权") }
        SettingsToggle("启用此账号", draft.enabled, Icons.Outlined.CloudSync, active) { draft = draft.copy(enabled = it) }
    }
    if (draft.enabled) {
        if (!microsoft && draft.kind != CloudKind.PAN115 && (account == null || account.username.isNotBlank())) {
            val secretName = when {
                draft.kind == CloudKind.BAIDU -> "应用 Secret Key（非账号密码）"
                draft.kind == CloudKind.ALIPAN -> "应用 Client Secret（非账号密码）"
                native -> "Client Secret"
                else -> "密码或应用专用密码"
            }
            CloudSecretInput(password, if (account == null) secretName else if (deviceCode) "$secretName · 留空使用已保存凭据" else "$secretName · 留空保留原授权", active) {
                password = it
            }
        }
        if (account != null && scan) {
            MotionTextButton(::startScan, enabled = active) { Text(if (deviceCode) "重新官方授权" else "重新扫码授权") }
            if (deviceCode && !microsoft)
                DriveHint("重新授权可直接使用本机已保护的应用密钥，只在密钥失效时填写新值。只改目录无需重新授权。")
        }
        AnimeTextField(draft.label, { draft = draft.copy(label = it) }, "显示名称（可选）", enabled = active,
            emptyHint = if (native) draft.kind.label else "默认使用站点域名")
        MotionTextButton({ advanced = !advanced }, enabled = active) {
            Text(if (advanced) "收起目录设置" else if (allowCopy || remote) "搜索与转存目录" else "搜索目录 · /")
        }
        if (advanced) {
            AnimeTextField(draft.root, { draft = draft.copy(root = it) }, "自动搜索目录", enabled = active, emptyHint = "/")
            if (allowCopy || remote) {
                AnimeTextField(draft.importDir, {
                    draft = draft.copy(importDir = it, autoImport = draft.autoImport && it.isNotBlank())
                }, "转存到已有目录（可选）", enabled = active, emptyHint = "使用搜索目录下的完整路径")
                if (!native && draft.importDir.isNotBlank())
                    DriveHint("已登录且目录允许上传和移动时，可经本机流式转存视频直链。")
                if (allowCopy && draft.importDir.isNotBlank()) {
                    SettingsToggle("允许播放前自动转存", draft.autoImport, Icons.Outlined.FolderOpen, active) {
                        draft = draft.copy(autoImport = it)
                    }
                    DriveHint("仅在同一网盘内复制。保留原文件及已有同名文件。")
                }
            }
        }
    } else DriveHint("停用后不再搜索或读取该账号，保留本机授权，随时可以重新启用。")
    val needsScan = scan && draft.enabled && (account == null || deviceCode && password.isNotBlank())
    val ready = if (native) draft.username.isNotBlank() &&
        (microsoft || draft.kind == CloudKind.PAN115 || account != null || password.isNotBlank())
        else draft.endpoint.isNotBlank()
    MotionButton({
        if (needsScan) startScan() else perform {
            if (account != null && !draft.enabled) media.accounts.save(account.copy(enabled = false), "")
            else media.accounts.save(draft, password)
            password = ""
            onSaved(if (draft.enabled) "已连接并保存网盘" else "已停用网盘")
        }
    }, Modifier.fillMaxWidth(), active && ready) {
        Text(if (needsScan && deviceCode) "开始官方授权" else if (needsScan) "扫码授权并保存" else if (!draft.enabled) "保存停用设置" else if (account == null) "连接并保存" else "验证并保存")
    }
    if (account != null) MotionTextButton({ removing = true }, enabled = active) {
        Text("移除本机账号", color = MaterialTheme.colorScheme.error)
    }
}

@Composable
private fun IndexForm(current: String, enabled: Boolean, onSave: (String, String) -> Unit) {
    var address by remember { mutableStateOf(current) }
    var token by remember { mutableStateOf("") }
    DriveHint("使用已有的 PanSou 服务搜索番剧标题。")
    AnimeTextField(address, { address = it }, "PanSou 服务地址", enabled = enabled, emptyHint = "https://")
    CloudSecretInput(token, "索引专用令牌 · 可选", enabled) { token = it }
    DriveHint("令牌留空会清除已保存的令牌。")
    MotionButton({ onSave(address.trim(), token) }, Modifier.fillMaxWidth(), enabled && address.isNotBlank()) {
        Text("保存索引")
    }
    if (current.isNotBlank()) MotionTextButton({ onSave("", "") }, enabled = enabled) { Text("恢复内置搜索") }
}

@Composable
private fun PreferenceForm(current: CloudPreference, accounts: List<CloudAccount>, enabled: Boolean, onSave: (CloudPreference) -> Unit) {
    var value by remember(current) { mutableStateOf(current) }
    DriveHint("以下设置只影响排序。默认读取原文件，转码需要手动选择。")
    AnimeChoiceStrip(listOf("清晰度优先", "小文件优先"), if (value.fast) 1 else 0, {
        value = value.copy(fast = it == 1)
    }, active = enabled)
    PreferenceStrip("字幕语言", listOf("简中", "繁中", "日文", "英文"), value.subtitle, enabled) { value = value.copy(subtitle = it) }
    PreferenceStrip("视频编码", listOf("AVC", "HEVC", "AV1"), value.codec, enabled) { value = value.copy(codec = it) }
    PreferenceStrip("发行版本", listOf("BD", "WEB"), value.release, enabled) { value = value.copy(release = it) }
    if (accounts.size > 1) {
        AnimeQuietLabel("优先网盘")
        val ids = listOf("") + accounts.map { it.id }
        AnimeChoiceStrip(listOf("跟随默认") + accounts.map { it.label }, ids.indexOf(value.accountId).coerceAtLeast(0),
            { value = value.copy(accountId = ids[it]) }, active = enabled)
    }
    MotionButton({ onSave(value) }, Modifier.fillMaxWidth(), enabled = enabled) { Text("保存偏好") }
}

@Composable
private fun PreferenceStrip(label: String, options: List<String>, value: String, enabled: Boolean, select: (String) -> Unit) {
    AnimeQuietLabel(label)
    AnimeChoiceStrip(listOf("不限") + options, options.indexOf(value) + 1,
        { select(options.getOrNull(it - 1).orEmpty()) }, active = enabled)
}

@Composable
private fun DriveHint(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
internal fun CloudSecretInput(value: String, label: String, enabled: Boolean, change: (String) -> Unit) {
    MangaFormField(value, change, Modifier.fillMaxWidth(), enabled = enabled, singleLine = true,
        label = { Text(label) }, visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        shape = RoundedCornerShape(14.dp), colors = settingsInputColors())
}
