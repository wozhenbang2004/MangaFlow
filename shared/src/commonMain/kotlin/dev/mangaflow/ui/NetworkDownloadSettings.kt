package dev.mangaflow.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.SwapVert
import androidx.compose.material.icons.outlined.AutoMode
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.chrisbanes.haze.HazeState
import dev.mangaflow.net.DownloadCategory
import dev.mangaflow.net.DownloadNetworkEnvironment
import dev.mangaflow.net.DownloadProxyEndpoint
import dev.mangaflow.net.DownloadProxyProvider
import dev.mangaflow.net.DownloadProxyType
import dev.mangaflow.net.DownloadRouteException
import dev.mangaflow.net.DownloadRouteMode
import dev.mangaflow.net.DownloadRoutingSettings
import dev.mangaflow.net.DownloadRoutingStore
import dev.mangaflow.net.SourceNetworkSettings
import dev.mangaflow.net.RelayLinkController
import dev.mangaflow.net.currentRelayBinding
import dev.mangaflow.net.relayLinkAvailable
import dev.mangaflow.net.NetworkAutoCheckController
import dev.mangaflow.net.NetworkAutoCheckState
import dev.mangaflow.platform.formatInstantMillis
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.ui.motion.LocalTouchExplorationEnabled
import dev.mangaflow.ui.motion.MotionDialog
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.MotionTabTreatment
import dev.mangaflow.ui.motion.MotionTabs
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.motion.MotionButton
import dev.mangaflow.ui.motion.motionPress
import dev.mangaflow.ui.motion.motionInputGate

private val selectableDownloadRoutes = listOf(DownloadRouteMode.DIRECT, DownloadRouteMode.PROXY)

private data class ConnectionNotice(val message: String, val failed: Boolean = false)

/** The retained scenes share route storage; detected settings only fill an editable draft. */
@Composable
internal fun NetworkDownloadSettings(
    scene: NetworkDownloadScene,
    backdrop: HazeState? = null,
    active: Boolean = true,
    environment: DownloadNetworkEnvironment? = null,
    suggestedProxy: DownloadProxyEndpoint? = null,
    suggestionRevision: Int = 0,
    onSuggestionConsumed: () -> Unit = {},
    autoCheck: NetworkAutoCheckController,
    onStartCheck: () -> Unit,
    onCheckHistory: () -> Unit,
    onCheckEvidence: (String?) -> Unit,
    onCheckSettings: () -> Unit,
    onCheckReceipt: (String) -> Unit,
    proxyEditing: Boolean = false,
    onProxyEditing: (Boolean) -> Unit = {},
    connectionSummary: @Composable () -> Unit = {},
    relaySummary: @Composable () -> Unit = {},
    repository: dev.mangaflow.data.UnifiedMangaRepository? = null,
    registry: dev.mangaflow.storage.BodySourceRegistry? = null,
) {
    val context = LocalMangaContext.current
    val store = remember(context) { DownloadRoutingStore.get(context) }
    val checkState by autoCheck.state.collectAsStateWithLifecycle()
    when (scene) {
        NetworkDownloadScene.CONNECTION -> DownloadConnectionSettings(
            store, active, environment, suggestedProxy, suggestionRevision, onSuggestionConsumed,
            proxyEditing, onProxyEditing, connectionSummary, relaySummary, onStartCheck, onCheckHistory, checkState, autoCheck)
        NetworkDownloadScene.CATEGORIES -> NetworkRouteDirectory(repository, registry, autoCheck, active, backdrop)
        NetworkDownloadScene.CHECK -> NetworkAutoCheckWorkspace(autoCheck, active,
            onCheckEvidence, onCheckSettings, onCheckReceipt)
    }
}

@Composable
private fun DownloadConnectionSettings(
    store: DownloadRoutingStore, active: Boolean, environment: DownloadNetworkEnvironment?,
    suggestedProxy: DownloadProxyEndpoint?, suggestionRevision: Int, onSuggestionConsumed: () -> Unit,
    proxyEditing: Boolean, onProxyEditing: (Boolean) -> Unit, connectionSummary: @Composable () -> Unit,
    relaySummary: @Composable () -> Unit,
    onStartCheck: () -> Unit, onCheckHistory: () -> Unit, checkState: NetworkAutoCheckState, autoCheck: NetworkAutoCheckController,
) {
    val settings by store.state.collectAsStateWithLifecycle()
    val context = LocalMangaContext.current
    val relay = remember(context) { RelayLinkController.get(context) }
    val relayState by relay.state.collectAsStateWithLifecycle()
    val relayDirect = remember(relayState, settings.proxyProvider) {
        settings.proxyProvider == DownloadProxyProvider.RELAY && runCatching { currentRelayBinding(DownloadRouteMode.DIRECT) != null }.getOrDefault(false)
    }

    val schedule by autoCheck.schedule.collectAsStateWithLifecycle()
    val colors = MaterialTheme.colorScheme
    val supportsHttp = platformKind != PlatformKind.IOS
    val editableProxy = settings.proxy?.takeIf { supportsHttp || it.type == DownloadProxyType.SOCKS }
    var host by remember(editableProxy) { mutableStateOf(editableProxy?.host.orEmpty()) }
    var port by remember(editableProxy) { mutableStateOf(editableProxy?.port?.toString().orEmpty()) }
    var type by remember(editableProxy) { mutableStateOf(editableProxy?.type ?: DownloadProxyType.SOCKS) }
    var overviewNotice by remember { mutableStateOf<ConnectionNotice?>(null) }
    var expandedConnection by remember { mutableStateOf<String?>(null) }
    var editorNotice by remember { mutableStateOf<String?>(null) }
    var useAfterSave by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    fun resetDraft() {
        host = editableProxy?.host.orEmpty()
        port = editableProxy?.port?.toString().orEmpty()
        type = editableProxy?.type ?: DownloadProxyType.SOCKS
    }
    fun startEditing(use: Boolean) {
        resetDraft()
        useAfterSave = use
        editorNotice = null
        overviewNotice = null
        onProxyEditing(true)
    }
    fun finishEditing() {
        onProxyEditing(false)
        useAfterSave = false
        editorNotice = null
        focus.clearFocus(force = true)
        keyboard?.hide()
    }
    fun saveAddress() {
        try {
            if (host.isBlank()) throw DownloadRouteException("请填写代理地址")
            val number = port.toIntOrNull()
            if (number == null || number !in 1..65535) throw DownloadRouteException("端口需为 1–65535")
            if (!supportsHttp && type == DownloadProxyType.HTTP)
                throw DownloadRouteException("当前平台请使用 SOCKS5")
            val using = useAfterSave || (settings.proxyProvider == DownloadProxyProvider.CUSTOM &&
                settings.defaultMode == DownloadRouteMode.PROXY)
            store.setProxy(DownloadProxyEndpoint(host.trim(), number, type), useAsDefault = useAfterSave)
            overviewNotice = ConnectionNotice(if (using) "默认代理已保存 · 尚未验证" else "代理地址已保存 · 尚未验证")
            finishEditing()
        } catch (failure: DownloadRouteException) {
            editorNotice = failure.message ?: "请检查代理地址和端口"
        } catch (_: Exception) { editorNotice = "设置未能保存，请重试" }
    }
    fun cancelEditing() { resetDraft(); overviewNotice = null; finishEditing() }
    LaunchedEffect(proxyEditing) {
        if (!proxyEditing) {
            useAfterSave = false
            editorNotice = null
            focus.clearFocus(force = true)
            keyboard?.hide()
        }
    }
    LaunchedEffect(suggestionRevision, suggestedProxy, active) {
        if (active && suggestionRevision > 0 && suggestedProxy != null &&
            (supportsHttp || suggestedProxy.type == DownloadProxyType.SOCKS)) {
            host = suggestedProxy.host
            port = suggestedProxy.port.toString()
            type = suggestedProxy.type
            useAfterSave = false
            editorNotice = null
            overviewNotice = null
            onProxyEditing(true)
            onSuggestionConsumed()
        }
    }
    // Both real, compact scenes are measured together. Switching to the editor cannot
    // append its height to the overview or move the centered window's heading.
    NetworkSceneContent(proxyEditing, listOf(false, true), Modifier.fillMaxWidth().motionInputGate(active),
        stableSize = true) { editing ->
        val interactive = active && editing == proxyEditing
        if (!editing) Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            overviewNotice?.let { notice ->
                Row(Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
                    horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    val tint = if (notice.failed) colors.error else mangaStatusColors().success
                    Icon(if (notice.failed) Icons.Outlined.Info else Icons.Outlined.Check, null, Modifier.size(15.dp), tint = tint)
                    Text(notice.message, Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, color = tint)
                }
            }
            if (relayLinkAvailable) {
                Text("代理方式", style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                MotionTabs(if (settings.proxyProvider == DownloadProxyProvider.RELAY) 0 else 1,
                    listOf("Relay", "自定义地址"), onSelect = { index ->
                        val next = if (index == 0) DownloadProxyProvider.RELAY else DownloadProxyProvider.CUSTOM
                        if (interactive && next != settings.proxyProvider) try {
                            store.setProxyProvider(next)
                            overviewNotice = ConnectionNotice(if (next == DownloadProxyProvider.RELAY) "代理方式已保存 · Relay" else "代理方式已保存 · 自定义地址")
                        } catch (_: Exception) { overviewNotice = ConnectionNotice("切换未保存，请重试", failed = true) }
                    }, modifier = Modifier.fillMaxWidth(), role = Role.RadioButton,
                    treatment = MotionTabTreatment.Soft, fullWidthIndicator = true, controlHeight = 44.dp,
                    track = colors.onSurface.copy(alpha = .035f), indicator = colors.surface)
                if (settings.proxyProvider == DownloadProxyProvider.RELAY) relaySummary()
            } else if (settings.proxyProvider == DownloadProxyProvider.RELAY) {
                Text("此设备的 Relay 联动不可用，可以选用自定义地址。",
                    style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                MotionTextButton(onClick = {
                    try {
                        store.setProxyProvider(DownloadProxyProvider.CUSTOM)
                        overviewNotice = ConnectionNotice("已切换为自定义代理 · 尚未验证")
                    } catch (_: Exception) {
                        overviewNotice = ConnectionNotice("切换未保存，请重试", failed = true)
                    }
                }, enabled = interactive, colors = ButtonDefaults.textButtonColors(contentColor = colors.onSurface)) {
                    Text("改用自定义代理")
                }
            }
            if (settings.proxyProvider == DownloadProxyProvider.CUSTOM) MotionTextButton(onClick = { startEditing(false) }, enabled = interactive,
                modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
                colors = ButtonDefaults.textButtonColors(contentColor = colors.onSurface)) {
                Icon(Icons.Outlined.Edit, null, Modifier.size(16.dp), tint = colors.onSurfaceVariant)
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("代理地址", style = MaterialTheme.typography.bodyMedium)
                    Text(settings.proxy?.let(::proxyAddressLabel) ?: "点此设置",
                        style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            SettingsDisclosure("全局默认线路", downloadRouteLabel(settings.defaultMode), Icons.Outlined.Language,
                expanded = expandedConnection == "fallback", compact = true,
                onToggle = { if (interactive) expandedConnection = if (expandedConnection == "fallback") null else "fallback" }) {
            Text("未单独设置的项目使用此线路；分类和来源的单独设置优先。", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
            DownloadModeChoices(settings.defaultMode, enabled = interactive,
                onSelect = { chosen ->
                    if (interactive) {
                        overviewNotice = null
                        try {
                            store.setDefault(chosen)
                            overviewNotice = ConnectionNotice("默认线路已保存 · ${downloadRouteLabel(chosen)}")
                        }
                        catch (_: DownloadRouteException) {
                            if (settings.proxyProvider == DownloadProxyProvider.CUSTOM) startEditing(chosen == DownloadRouteMode.PROXY)
                            else overviewNotice = ConnectionNotice(
                                if (relayLinkAvailable) "请先授权并连接 Relay，再选择代理" else "请先改用自定义代理",
                                failed = true)
                        } catch (_: Exception) { overviewNotice = ConnectionNotice("线路未能保存，请重试", failed = true) }
                    }
                })
            if (settings.defaultMode == DownloadRouteMode.SYSTEM)
                Text("当前使用系统线路；点选后切换为所选模式。", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
            if (settings.defaultMode == DownloadRouteMode.DIRECT && !relayDirect && environment?.defaultNetworkUsesVpn == true)
                Text(if (settings.proxyProvider == DownloadProxyProvider.RELAY) "直连仍可能受系统 VPN 影响；联动未就绪会明确报错"
                    else "直连仍可能受系统 VPN 影响", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
            }
            val checkInProgress = checkState.running || checkState.restoring || checkState.applying
            MotionTextButton(onClick = { overviewNotice = null; onStartCheck() }, enabled = interactive,
                modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
                colors = ButtonDefaults.textButtonColors(contentColor = colors.onSurface)) {
                Icon(if (checkInProgress) Icons.Outlined.History else Icons.Outlined.Refresh,
                    null, Modifier.size(16.dp), tint = colors.onSurfaceVariant)
                Spacer(Modifier.width(8.dp))
                Text(when {
                    checkState.restoring -> "读取检测记录"
                    checkState.running -> "查看检测进度"
                    checkState.applying -> "查看优化进度"
                    else -> if (schedule.autoApply) "立即检测并优化" else "立即检测"
                }, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                if (checkState.running) Text("${checkState.completed}/${checkState.total}",
                    style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
            }
            if (checkState.rows.isNotEmpty() && !checkInProgress) MotionTextButton(onClick = onCheckHistory,
                enabled = interactive, modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
                colors = ButtonDefaults.textButtonColors(contentColor = colors.onSurface)) {
                Icon(Icons.Outlined.History, null, Modifier.size(16.dp), tint = colors.onSurfaceVariant)
                Spacer(Modifier.width(8.dp))
                Text("上次检测结果", Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
                (checkState.finishedAtMillis ?: checkState.startedAtMillis)?.let {
                    Text(formatInstantMillis(it, "MM-dd HH:mm"), style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant)
                }
                Icon(Icons.Outlined.ChevronRight, null, Modifier.size(16.dp))
            }
            SettingsDisclosure("自动检测", when {
                schedule.enabled && schedule.autoApply -> "定期检测并优化"
                schedule.enabled -> "定期检测 · 不改线路"
                schedule.autoApply -> "手动检测后优化"
                else -> "仅手动检测"
            }, Icons.Outlined.AutoMode, expanded = expandedConnection == "automatic", compact = true,
                onToggle = { if (interactive) expandedConnection = if (expandedConnection == "automatic") null else "automatic" }) {
                SettingsToggle("定期检测", schedule.enabled, Icons.Outlined.Schedule) {
                    if (interactive && !autoCheck.updateSchedule(schedule.copy(enabled = it)))
                        overviewNotice = ConnectionNotice("设置未保存，请重试", failed = true)
                }
                SettingsToggle("检测后自动优化", schedule.autoApply, Icons.Outlined.AutoMode) {
                    if (interactive && !autoCheck.updateSchedule(schedule.copy(autoApply = it)))
                        overviewNotice = ConnectionNotice("设置未保存，请重试", failed = true)
                }
                Text("只调整已验证且未锁定的项目；在“使用范围”中按来源锁定。",
                    style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
            }
            SettingsDisclosure("设备网络", "系统报告，不代表请求线路", Icons.Outlined.Info,
                expanded = expandedConnection == "environment", compact = true,
                onToggle = { if (interactive) expandedConnection = if (expandedConnection == "environment") null else "environment" }) {
                connectionSummary()
            }
        } else Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
                MotionIconButton(onClick = { resetDraft(); finishEditing() }, enabled = interactive,
                    modifier = Modifier.size(44.dp), tooltip = "返回连接设置") {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, "返回连接设置", Modifier.size(18.dp))
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("代理地址", style = MaterialTheme.typography.bodyMedium)
                    Text(if (useAfterSave) "保存后使用" else "默认线路不变",
                        style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                }
                if (settings.proxy != null) MotionIconButton(onClick = {
                    try {
                        store.setProxy(null)
                        resetDraft()
                        overviewNotice = ConnectionNotice("代理地址已移除")
                        finishEditing()
                    } catch (_: Exception) { editorNotice = "地址未能移除，请重试" }
                }, enabled = interactive, modifier = Modifier.size(44.dp), tooltip = "移除代理地址") {
                    Icon(Icons.Outlined.DeleteOutline, "移除代理地址", Modifier.size(18.dp), tint = colors.onSurfaceVariant)
                }
            }
            ProxyProtocolChoice(type, supportsHttp, interactive) {
                type = it
                editorNotice = null
            }
            if (!supportsHttp && settings.proxy?.type == DownloadProxyType.HTTP) Text(
                "原设置是 HTTP，请填写可用的 SOCKS5 地址。",
                style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                if (maxWidth < 280.dp * LocalMangaWindow.current.fontScale.coerceAtLeast(1f)) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        ProxyValueField(host, { host = it; editorNotice = null }, "地址", Modifier.fillMaxWidth(),
                            placeholder = "主机名或 IP")
                        ProxyValueField(port, { port = it.filter(Char::isDigit).take(5); editorNotice = null }, "端口",
                            Modifier.fillMaxWidth(), KeyboardType.Number, "1–65535")
                    }
                } else Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ProxyValueField(host, { host = it; editorNotice = null }, "地址", Modifier.weight(1f),
                        placeholder = "主机名或 IP")
                    ProxyValueField(port, { port = it.filter(Char::isDigit).take(5); editorNotice = null }, "端口",
                        Modifier.width(88.dp), KeyboardType.Number, "1–65535")
                }
            }
            // Validation has one bounded slot; a failed save cannot resize the centered panel.
            Text(editorNotice.orEmpty(), style = MaterialTheme.typography.labelSmall, color = colors.error,
                minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis)
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                if (maxWidth < 240.dp * LocalMangaWindow.current.fontScale.coerceAtLeast(1f)) {
                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        MotionButton(onClick = ::saveAddress, enabled = interactive, modifier = Modifier.fillMaxWidth()) {
                            Text(if (useAfterSave) "保存并使用" else "保存地址")
                        }
                        MotionTextButton(onClick = ::cancelEditing, enabled = interactive, modifier = Modifier.fillMaxWidth()) { Text("取消") }
                    }
                } else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically) {
                    MotionTextButton(onClick = ::cancelEditing, enabled = interactive) { Text("取消") }
                    MotionButton(onClick = ::saveAddress, enabled = interactive) {
                        Text(if (useAfterSave) "保存并使用" else "保存地址")
                    }
                }
            }
        }
    }
}

@Composable
private fun ProxyProtocolChoice(
    type: DownloadProxyType,
    supportsHttp: Boolean,
    enabled: Boolean,
    onSelect: (DownloadProxyType) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    if (!supportsHttp) {
        Text("代理协议 · SOCKS5", style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
        return
    }
    MotionTabs(if (type == DownloadProxyType.SOCKS) 0 else 1, listOf("SOCKS5", "HTTP"),
        onSelect = { if (enabled) onSelect(if (it == 0) DownloadProxyType.SOCKS else DownloadProxyType.HTTP) },
        modifier = Modifier.fillMaxWidth().motionInputGate(enabled), treatment = MotionTabTreatment.Soft,
        fullWidthIndicator = true, controlHeight = 44.dp, role = Role.RadioButton,
        track = colors.onSurface.copy(alpha = .045f), indicator = colors.surface)
}

/** Per-source drafts stay private until an explicit save; running tasks retain their route snapshot. */
@Composable
internal fun SourceNetworkSettingsControl(sourceId: String, enabled: Boolean = true,
    category: DownloadCategory? = null, title: String = "连接线路", showChapterDownload: Boolean = false) {
    val context = LocalMangaContext.current
    val store = remember(context) { DownloadRoutingStore.get(context) }
    val settings by store.state.collectAsStateWithLifecycle()
    val relay = remember(context) { RelayLinkController.get(context) }
    val relayState by relay.state.collectAsStateWithLifecycle()
    val relaySelected = settings.proxyProvider == DownloadProxyProvider.RELAY
    val relayProxy = remember(relayState, relaySelected) { relaySelected && runCatching { currentRelayBinding(DownloadRouteMode.PROXY) != null }.getOrDefault(false) }
    val relayDirect = remember(relayState, relaySelected) { relaySelected && runCatching { currentRelayBinding(DownloadRouteMode.DIRECT) != null }.getOrDefault(false) }
    val saved = settings.sourceOverrides[sourceId]
    val colors = MaterialTheme.colorScheme
    var expanded by remember(sourceId) { mutableStateOf(false) }
    fun initialMode() = (saved?.mode ?: category?.let { settings.categoryOverrides[it] } ?: settings.defaultMode).takeIf { it in selectableDownloadRoutes }
    val supportsHttp = !sourceId.startsWith("js_") && platformKind != PlatformKind.IOS
    val currentProxy = if (saved == null) settings.proxy else saved.proxy
    val editableProxy = currentProxy?.takeIf { supportsHttp || it.type == DownloadProxyType.SOCKS }
    var mode by remember(sourceId, saved) { mutableStateOf(initialMode()) }
    var useDefault by remember(sourceId, saved) { mutableStateOf(saved == null) }
    var host by remember(sourceId, saved) { mutableStateOf(editableProxy?.host.orEmpty()) }
    var port by remember(sourceId, saved) { mutableStateOf(editableProxy?.port?.toString().orEmpty()) }
    var type by remember(sourceId, saved) { mutableStateOf(editableProxy?.type ?: DownloadProxyType.SOCKS) }
    var useManualProxy by remember(sourceId, saved) { mutableStateOf(saved?.proxy != null) }
    var notice by remember(sourceId) { mutableStateOf<String?>(null) }
    var lastSave by remember(sourceId) { mutableStateOf<DownloadRoutingSettings?>(null) }
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    fun resetDraft() {
        mode = initialMode()
        useDefault = saved == null
        host = editableProxy?.host.orEmpty()
        port = editableProxy?.port?.toString().orEmpty()
        type = editableProxy?.type ?: DownloadProxyType.SOCKS
        useManualProxy = saved?.proxy != null
        notice = null
    }
    fun close() { expanded = false; focus.clearFocus(force = true); keyboard?.hide() }
    fun routeLabel(scope: DownloadCategory?): String = runCatching { store.sourceSnapshot(sourceId, scope) }
        .fold(onSuccess = { downloadRouteLabel(it.mode) }, onFailure = { "待配置" })
    val currentLabel = routeLabel(category)
    val downloadLabel = if (showChapterDownload && saved == null) routeLabel(DownloadCategory.CHAPTERS) else currentLabel
    val inheritsDifferentRoutes = showChapterDownload && saved == null && downloadLabel != currentLabel
    Column(Modifier.fillMaxWidth().motionInputGate(enabled), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        RouteDisclosure(title, if (saved == null) "使用默认" else "单独设置", expanded) {
            if (expanded) { resetDraft(); close() } else { resetDraft(); expanded = true }
        }
        val savedHere = lastSave === settings && !expanded
        val routeSummary = if (inheritsDifferentRoutes) "阅读 $currentLabel · 下载 $downloadLabel" else currentLabel
        Row(Modifier.padding(start = 12.dp, bottom = 4.dp)
            .semantics { if (savedHere) liveRegion = LiveRegionMode.Polite },
            horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
            if (savedHere) Icon(Icons.Outlined.Check, null, Modifier.size(13.dp), tint = mangaStatusColors().success)
            Text((if (savedHere) "已保存 · " else "当前 · ") + routeSummary, style = MaterialTheme.typography.labelSmall,
                color = if (savedHere) mangaStatusColors().success else colors.onSurfaceVariant)
        }
        // This lazy source-details row owns its single retained editor expansion.
        CopyShelfReveal(expanded) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                MotionTabs(if (useDefault) 0 else 1, listOf("使用默认", "单独设置"),
                    onSelect = { useDefault = it == 0; notice = null }, modifier = Modifier.fillMaxWidth(),
                    treatment = MotionTabTreatment.Soft, fullWidthIndicator = true, controlHeight = 44.dp)
                if (useDefault) Text(if (showChapterDownload)
                    "阅读使用全局默认，下载使用章节下载默认；默认线路改变时此源随之变化。"
                    else if (category != null) "使用${downloadCategoryLabel(category)}的默认线路；默认线路改变时此源随之变化。"
                    else "使用全局默认线路；默认线路改变时此源随之变化。",
                    style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                if (!useDefault) DownloadModeChoices(mode, enabled = enabled, onSelect = { mode = it; notice = null })
                if (!useDefault && mode == null) Text("选择直连或代理后保存", style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant)
                if (!useDefault && mode == DownloadRouteMode.PROXY && !relaySelected) {
                    MotionTabs(if (useManualProxy) 1 else 0, listOf("全局地址", "此源地址"),
                        onSelect = { useManualProxy = it == 1; notice = null }, modifier = Modifier.fillMaxWidth(),
                        treatment = MotionTabTreatment.Soft, fullWidthIndicator = true, controlHeight = 36.dp,
                        fontSize = 12.sp, track = colors.onSurface.copy(alpha = .045f), indicator = colors.surface)
                }
                if (!useDefault && mode == DownloadRouteMode.PROXY && !relaySelected && useManualProxy) {
                    ProxyProtocolChoice(type, supportsHttp, enabled) { type = it; notice = null }
                    if (!supportsHttp && currentProxy?.type == DownloadProxyType.HTTP) Text(
                        "原设置是 HTTP，请填写可用的 SOCKS5 地址。",
                        style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                    BoxWithConstraints(Modifier.fillMaxWidth()) {
                        if (maxWidth < 260.dp * LocalMangaWindow.current.fontScale.coerceAtLeast(1f)) Column(
                            verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            ProxyValueField(host, { host = it; notice = null }, "主机名或 IP", Modifier.fillMaxWidth())
                            ProxyValueField(port, { port = it.filter(Char::isDigit).take(5); notice = null },
                                "端口", Modifier.fillMaxWidth(), KeyboardType.Number)
                        } else Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ProxyValueField(host, { host = it; notice = null }, "主机名或 IP", Modifier.weight(1f))
                            ProxyValueField(port, { port = it.filter(Char::isDigit).take(5); notice = null },
                                "端口", Modifier.width(80.dp), KeyboardType.Number)
                        }
                    }
                }
                if (!useDefault && mode == DownloadRouteMode.DIRECT && !relayDirect) Text("直连跳过 HTTP / SOCKS，系统 VPN 仍可能接管。",
                    style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                if (!useDefault && ((mode == DownloadRouteMode.DIRECT && relayDirect) ||
                    (mode == DownloadRouteMode.PROXY && relaySelected)))
                    Text(when {
                        !relayLinkAvailable -> "请在网络设置中改用自定义代理。"
                        relayProxy || mode == DownloadRouteMode.DIRECT -> "使用全局 Relay · 无需端口"
                        else -> "全局 Relay 尚未就绪"
                    }, style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant)
                if (!useDefault) Text(if (showChapterDownload) "单独设置后，此源的浏览、阅读与新下载会使用同一线路。本次下载的指定线路优先。"
                    else "用于该源后续请求与新下载。网页认证仍遵循系统网络。",
                    style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                if (!useDefault && !relaySelected) saved?.proxy?.let { Text("已保存 · " + proxyAddressLabel(it), style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                notice?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = colors.error) }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    MotionTextButton(onClick = { resetDraft(); close() }, enabled = enabled) { Text("取消") }
                    MotionTextButton(onClick = {
                        try {
                            if (useDefault) {
                                store.setSource(sourceId, null)
                            } else {
                                val selectedMode = mode?.takeIf { it in selectableDownloadRoutes }
                                    ?: throw DownloadRouteException("请选择直连或代理。")
                                val manualProxy = !relaySelected && useManualProxy
                                if (selectedMode == DownloadRouteMode.PROXY && manualProxy && type == DownloadProxyType.HTTP &&
                                    !supportsHttp)
                                    throw DownloadRouteException("此来源暂不支持 HTTP 代理，请选择 SOCKS5。")
                                val endpoint = if (selectedMode == DownloadRouteMode.PROXY && manualProxy)
                                    DownloadProxyEndpoint(host.trim(), port.toIntOrNull() ?: 0, type)
                                    else if (relaySelected || selectedMode == DownloadRouteMode.DIRECT) saved?.proxy else null
                                store.setSource(sourceId, SourceNetworkSettings(selectedMode, endpoint))
                            }
                            notice = null
                            lastSave = store.state.value
                            close()
                        } catch (failure: DownloadRouteException) { notice = failure.message ?: "连接配置未能保存" }
                        catch (_: Exception) { notice = "连接配置未能保存，请重试" }
                    }, enabled = enabled) { Text("保存") }
                }
            }
        }
    }
}

/** This controls the category default for subsequent transfers; active jobs keep their snapshot. */
@Composable
internal fun DownloadRouteControl(
    category: DownloadCategory,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    backdrop: HazeState? = null,
    compact: Boolean = false,
) {
    val context = LocalMangaContext.current
    val store = remember(context) { DownloadRoutingStore.get(context) }
    val settings by store.state.collectAsStateWithLifecycle()
    val relay = remember(context) { RelayLinkController.get(context) }
    val relayState by relay.state.collectAsStateWithLifecycle()
    val relaySelected = settings.proxyProvider == DownloadProxyProvider.RELAY
    val relayProxy = remember(relayState, relaySelected) { relaySelected && runCatching { currentRelayBinding(DownloadRouteMode.PROXY) != null }.getOrDefault(false) }
    val relayDirect = remember(relayState, relaySelected) { relaySelected && runCatching { currentRelayBinding(DownloadRouteMode.DIRECT) != null }.getOrDefault(false) }
    DownloadRouteSelector(
        category = category, selected = settings.categoryOverrides[category],
        inherited = settings.defaultMode, hasProxy = if (relaySelected) relayProxy else settings.proxy != null,
        relayManaged = relayDirect || relayProxy,
        taskOnly = false, onSelect = { store.setCategory(category, it) }, compact = compact,
        modifier = modifier, enabled = enabled, backdrop = backdrop,
    )
}

/** One-off selection only. The caller freezes snapshot(category, selected) before preparation. */
@Composable
internal fun TaskDownloadRouteControl(
    category: DownloadCategory,
    selected: DownloadRouteMode?,
    onSelect: (DownloadRouteMode?) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    backdrop: HazeState? = null,
) {
    val context = LocalMangaContext.current
    val store = remember(context) { DownloadRoutingStore.get(context) }
    val settings by store.state.collectAsStateWithLifecycle()
    val relay = remember(context) { RelayLinkController.get(context) }
    val relayState by relay.state.collectAsStateWithLifecycle()
    val relaySelected = settings.proxyProvider == DownloadProxyProvider.RELAY
    val relayProxy = remember(relayState, relaySelected) { relaySelected && runCatching { currentRelayBinding(DownloadRouteMode.PROXY) != null }.getOrDefault(false) }
    val relayDirect = remember(relayState, relaySelected) { relaySelected && runCatching { currentRelayBinding(DownloadRouteMode.DIRECT) != null }.getOrDefault(false) }
    DownloadRouteSelector(
        category = category, selected = selected,
        inherited = settings.categoryOverrides[category] ?: settings.defaultMode,
        hasProxy = if (relaySelected) relayProxy else settings.proxy != null, relayManaged = relayDirect || relayProxy, taskOnly = true, onSelect = onSelect,
        modifier = modifier, enabled = enabled, backdrop = backdrop,
    )
}

@Composable
private fun DownloadRouteSelector(
    category: DownloadCategory,
    selected: DownloadRouteMode?,
    inherited: DownloadRouteMode,
    hasProxy: Boolean,
    relayManaged: Boolean,
    taskOnly: Boolean,
    onSelect: (DownloadRouteMode?) -> Unit,
    modifier: Modifier,
    enabled: Boolean,
    backdrop: HazeState?,
    compact: Boolean = false,
) {
    val desktop = platformKind == PlatformKind.DESKTOP
    val anchored = desktop || backdrop != null
    val inlineHelp = desktop || backdrop == null
    val effective = selected ?: inherited
    val followsSource = taskOnly && category == DownloadCategory.CHAPTERS && selected == null
    val inheritLabel = if (taskOnly && category == DownloadCategory.CHAPTERS) "使用漫画源设置"
        else if (taskOnly) "使用${downloadCategoryLabel(category)}设置" else "使用全局设置"
    val scopeLabel = when {
        selected != null -> if (taskOnly) "本次" else "单独"
        taskOnly -> "分类"
        else -> "全局"
    }
    var expanded by remember(category, taskOnly) { mutableStateOf(false) }
    var notice by remember(category, taskOnly) { mutableStateOf<String?>(null) }
    var showHelp by remember(category, taskOnly) { mutableStateOf(false) }
    var pendingHelp by remember(category, taskOnly) { mutableStateOf(false) }
    var popupPresent by remember(category, taskOnly) { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    LaunchedEffect(enabled) { if (!enabled) { expanded = false; pendingHelp = false; showHelp = false } }
    LaunchedEffect(enabled, pendingHelp, popupPresent, expanded) {
        if (enabled && pendingHelp && !popupPresent && !expanded) {
            pendingHelp = false
            showHelp = true
        }
    }
    val heading = if (taskOnly) "本次下载线路" else "此项线路"
    val scopeHelp = if (taskOnly && category == DownloadCategory.CHAPTERS) "按所选漫画源确定，单独选择只用于本次下载；创建任务时保存线路。"
        else if (taskOnly) "只用于本次下载；创建任务时保存线路，不更改分类或全局设置。"
        else "用于后续请求与新任务；来源或本次任务的单独设置优先。已有下载保留原线路，可选择“使用当前设置重试”。"
    val currentHelp = when {
        followsSource -> "当前使用所选漫画源的线路；来源未单独设置时，使用章节下载或全局设置。"
        selected == null -> "$inheritLabel：${downloadRouteLabel(inherited)}。" +
            if (taskOnly) "创建任务时确定本次线路。" else "修改全局线路时，此项会随之变化。"
        taskOnly -> "本次下载使用${downloadRouteLabel(effective)}。"
        else -> "此项单独使用${downloadRouteLabel(effective)}，不随全局线路变化。"
    }
    val directHelp = if (relayManaged) "直连与未指定地址的代理交给 Relay；联动中断时明确失败，不会自动换线。"
        else "直连只跳过 HTTP / SOCKS，系统 VPN 仍可能接管。"
    val panel: @Composable () -> Unit = {
        // Request focus in the popup's own window. Skip an unavailable saved proxy without changing it.
        val focus = LocalFocusManager.current
        val initialFocus = remember { FocusRequester() }
        val firstChoice = selected?.takeIf { it in selectableDownloadRoutes && (it != DownloadRouteMode.PROXY || hasProxy) }
        val pointerLayout = desktop && !LocalTouchExplorationEnabled.current
        if (pointerLayout && expanded && enabled) LaunchedEffect(Unit) {
            withFrameNanos { }
            initialFocus.requestFocus()
        }
        val keys = if (!pointerLayout) Modifier else Modifier.onPreviewKeyEvent { event ->
            if (!expanded || event.type != KeyEventType.KeyDown) false
            else when (event.key) {
                Key.DirectionUp -> focus.moveFocus(FocusDirection.Previous)
                Key.DirectionDown -> focus.moveFocus(FocusDirection.Next)
                Key.Escape -> {
                    if (showHelp) showHelp = false else expanded = false
                    true
                }
                else -> false
            }
        }
        Column(Modifier.fillMaxWidth().then(keys), verticalArrangement = Arrangement.spacedBy(if (desktop) 2.dp else 6.dp)) {
            Row(Modifier.fillMaxWidth().padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(downloadCategoryLabel(category), Modifier.weight(1f), style = MaterialTheme.typography.labelMedium,
                    color = colors.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                MotionIconButton(onClick = {
                    if (inlineHelp) showHelp = !showHelp
                    else { pendingHelp = true; expanded = false }
                }, enabled = enabled,
                    modifier = Modifier.size(if (pointerLayout) 32.dp else 44.dp), tooltip = if (showHelp) "收起线路说明" else "线路说明") {
                    Icon(Icons.Outlined.Info, "线路说明", Modifier.size(16.dp), tint = colors.onSurfaceVariant)
                }
                if (!anchored) MotionIconButton(onClick = { expanded = false }, modifier = Modifier.size(44.dp)) {
                    Icon(Icons.Outlined.Close, "关闭线路选择", Modifier.size(20.dp))
                }
            }
            RouteChoiceRow(
                mode = inherited, label = inheritLabel, selected = selected == null, enabled = enabled, inherits = true,
                modifier = if (desktop && firstChoice == null) Modifier.focusRequester(initialFocus) else Modifier,
                detail = if (taskOnly && category == DownloadCategory.CHAPTERS) "按所选漫画源确定"
                    else "当前${downloadRouteLabel(inherited)} · " + if (taskOnly) "创建任务时确定" else "随全局变化",
                onClick = {
                    notice = null
                    try { onSelect(null); expanded = false }
                    catch (failure: DownloadRouteException) { notice = failure.message }
                    catch (_: Exception) { notice = "线路未能保存，请重试。" }
                },
            )
            selectableDownloadRoutes.forEach { choice ->
                val needsProxy = choice == DownloadRouteMode.PROXY
                RouteChoiceRow(
                    mode = choice, label = (if (taskOnly) "本次" else "单独") + downloadRouteLabel(choice),
                    selected = selected == choice, enabled = enabled && (!needsProxy || hasProxy),
                    modifier = if (desktop && firstChoice == choice) Modifier.focusRequester(initialFocus) else Modifier,
                    detail = if (needsProxy && !hasProxy) "尚未配置" else null,
                    onClick = {
                        notice = null
                        try { onSelect(choice); expanded = false }
                        catch (failure: DownloadRouteException) { notice = failure.message }
                        catch (_: Exception) { notice = "线路未能保存，请重试。" }
                    },
                )
            }
            if (inlineHelp) CopyShelfReveal(showHelp) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(currentHelp, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    Text(scopeHelp, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    Text(directHelp, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                }
            }
            notice?.let { Text(it, modifier = Modifier.padding(horizontal = 10.dp),
                style = MaterialTheme.typography.bodySmall, color = colors.error) }
        }
    }
    Box(modifier) {
        MotionTextButton(onClick = {
            notice = null
            pendingHelp = false
            if (desktop && !expanded) showHelp = false
            expanded = !expanded
        }, enabled = enabled,
            contentPadding = PaddingValues(horizontal = if (compact) 6.dp else 10.dp, vertical = 6.dp),
            modifier = Modifier.heightIn(min = 44.dp).semantics {
                contentDescription = downloadCategoryLabel(category) + "的" + heading + "，" +
                    currentHelp
            }) {
            Icon(Icons.Outlined.SwapVert, null, Modifier.size(16.dp), tint = colors.onSurfaceVariant)
            Spacer(Modifier.width(5.dp))
            Text(if (followsSource) "漫画源设置" else "$scopeLabel · ${downloadRouteSummary(effective)}",
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (anchored) {
            CompactGlassPopover(visible = expanded && enabled, backdrop = backdrop,
                onDismiss = { expanded = false }, onPresenceChange = { popupPresent = it },
                maximumWidth = (if (desktop) 248.dp else 216.dp) * LocalMangaWindow.current.fontScale.coerceIn(1f, 1.35f)) { panel() }
        }
    }
    if (!desktop && backdrop != null) MotionDialog(visible = showHelp && enabled, onDismissRequest = { showHelp = false },
        maximumWidth = 360.dp) {
        LiquidGlassSurface(backdrop, Modifier.fillMaxWidth(), cornerRadius = 22.dp,
            role = GlassSurfaceRole.PANEL, softCard = true) {
            Column(Modifier.fillMaxWidth().heightIn(max = LocalMangaWindow.current.panelHeight)
                .verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(heading, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                    MotionIconButton(onClick = { showHelp = false }, modifier = Modifier.size(44.dp)) {
                        Icon(Icons.Outlined.Close, "关闭线路说明", Modifier.size(20.dp))
                    }
                }
                Text(currentHelp, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                Text(scopeHelp, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                Text(directHelp, Modifier.padding(bottom = 8.dp), style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant)
            }
        }
    }
    if (!anchored) {
        MotionDialog(visible = expanded && enabled, onDismissRequest = { expanded = false }, maximumWidth = 360.dp) {
            Surface(shape = RoundedCornerShape(22.dp), color = colors.surfaceContainerLow,
                tonalElevation = 0.dp) {
                Column(Modifier.fillMaxWidth()
                    .heightIn(max = LocalMangaWindow.current.height * .86f)
                    .verticalScroll(rememberScrollState()).padding(10.dp)) { panel() }
            }
        }
    }
}

@Composable
private fun DownloadModeChoices(
    selectedMode: DownloadRouteMode?, enabled: Boolean, onSelect: (DownloadRouteMode) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
        .background(colors.onSurface.copy(alpha = .035f)).padding(3.dp).selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        selectableDownloadRoutes.forEach { choice ->
            RouteChoiceRow(mode = choice, label = downloadRouteLabel(choice), selected = selectedMode == choice,
                enabled = enabled, detail = null, onClick = { onSelect(choice) }, modifier = Modifier.weight(1f))
        }
    }
}

@Composable
private fun RouteChoiceRow(
    mode: DownloadRouteMode,
    label: String,
    selected: Boolean,
    enabled: Boolean,
    detail: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    inherits: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val compact = platformKind == PlatformKind.DESKTOP && !LocalTouchExplorationEnabled.current
    val highlight = if (compact) colors.primary.copy(alpha = .09f) else colors.onSurface.copy(alpha = .065f)
    Row(modifier.fillMaxWidth().clip(RoundedCornerShape(11.dp))
        .then(if (selected) Modifier.background(highlight) else Modifier)
        .semantics(mergeDescendants = true) { this.selected = selected }
        .clickable(enabled = enabled, interactionSource = interaction, indication = null,
            role = Role.RadioButton, onClick = onClick).motionPress(interaction, enabled)
        .heightIn(min = if (compact) 36.dp else 44.dp)
        .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Icon(when {
            inherits -> Icons.Outlined.Link
            mode == DownloadRouteMode.DIRECT -> Icons.Outlined.Language
            else -> Icons.Outlined.SwapVert
        },
            null, Modifier.size(16.dp), tint = colors.onSurfaceVariant.copy(alpha = if (enabled) 1f else .5f))
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(label, style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurface.copy(alpha = if (enabled) 1f else .5f))
            detail?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant) }
        }
        if (selected) Icon(Icons.Outlined.Check, "已选", Modifier.size(18.dp),
            tint = if (compact) colors.primary else colors.onSurface)
        else Spacer(Modifier.size(18.dp))
    }
}

@Composable
internal fun RouteDisclosure(label: String, detail: String, expanded: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    MotionTextButton(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
            maxLines = 2, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.width(6.dp))
        Text(detail, style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
        Spacer(Modifier.width(6.dp))
        Icon(if (expanded) Icons.Outlined.Close else Icons.Outlined.ChevronRight,
            if (expanded) "收起" else "展开", Modifier.size(16.dp), tint = colors.onSurfaceVariant)
    }
}

@Composable
private fun ProxyValueField(
    value: String,
    onValue: (String) -> Unit,
    label: String,
    modifier: Modifier,
    keyboardType: KeyboardType = KeyboardType.Ascii,
    placeholder: String? = null,
) {
    val colors = MaterialTheme.colorScheme
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
        Box(Modifier.fillMaxWidth().heightIn(min = 44.dp).clip(RoundedCornerShape(12.dp))
            .background(colors.onSurface.copy(alpha = .045f)).padding(horizontal = 10.dp, vertical = 10.dp),
            contentAlignment = Alignment.CenterStart) {
            BasicTextField(value, onValueChange = onValue, singleLine = true,
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = "代理" + label },
                textStyle = MaterialTheme.typography.bodyMedium.copy(color = colors.onSurface),
                cursorBrush = SolidColor(colors.onSurface),
                decorationBox = { input ->
                    Box(Modifier.fillMaxWidth()) {
                        if (value.isEmpty() && placeholder != null) Text(placeholder,
                            style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant.copy(alpha = .55f),
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        input()
                    }
                },
                keyboardOptions = KeyboardOptions(keyboardType = keyboardType, autoCorrectEnabled = false,
                    imeAction = ImeAction.Done))
        }
    }
}

internal fun downloadRouteLabel(mode: DownloadRouteMode): String = when (mode) {
    DownloadRouteMode.SYSTEM -> "系统线路"
    DownloadRouteMode.DIRECT -> "直连"
    DownloadRouteMode.PROXY -> "代理"
}

internal fun networkRouteOverview(settings: DownloadRoutingSettings): String {
    val overrides = settings.categoryOverrides.size + settings.sourceOverrides.size
    return "默认${downloadRouteLabel(settings.defaultMode)}" +
        if (overrides > 0) "\n$overrides 项单独设置" else ""
}

/** Keep retained system routes explicit even in compact controls. */
internal fun downloadRouteSummary(mode: DownloadRouteMode): String = downloadRouteLabel(mode)

internal fun downloadCategoryLabel(category: DownloadCategory): String = when (category) {
    DownloadCategory.CHAPTERS -> "漫画章节下载"
    DownloadCategory.STEAM_WALLPAPERS -> "Steam 连接与壁纸"
    DownloadCategory.STEAM_COMPONENT -> "Steam 连接组件"
    DownloadCategory.FONTS -> "字体"
    DownloadCategory.AI_MODELS -> "AI 模型"
    DownloadCategory.COMPONENTS -> "运行组件"
    DownloadCategory.SOURCE_PACKAGES -> "扩展源安装"
    DownloadCategory.UPDATES -> "应用更新"
    DownloadCategory.WEBDAV -> "WebDAV 同步"
    DownloadCategory.ANIME -> "动漫源、播放与下载"
}

internal fun proxyAddressLabel(endpoint: DownloadProxyEndpoint): String =
    (if (endpoint.type == DownloadProxyType.HTTP) "HTTP " else "SOCKS5 ") +
        (if (':' in endpoint.host) "[" + endpoint.host + "]" else endpoint.host) + ":" + endpoint.port
