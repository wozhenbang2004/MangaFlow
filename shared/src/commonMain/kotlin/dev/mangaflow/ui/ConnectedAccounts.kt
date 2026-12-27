package dev.mangaflow.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.mangaflow.MangaViewModel
import dev.mangaflow.anime.AnimeController
import dev.mangaflow.anime.trackingConnectionSummary
import dev.mangaflow.anime.cloud.CloudShareWebsite
import dev.mangaflow.anime.cloud.QuarkLoginStatus
import dev.mangaflow.anime.cloud.QuarkWebShares
import dev.mangaflow.anime.ui.QuarkSignIn
import dev.mangaflow.anime.ui.QuarkSignInPane
import dev.mangaflow.anime.ui.driveConnectionSummary
import dev.mangaflow.galgame.GalTouchGalSettings
import dev.mangaflow.galgame.TouchGalAccount
import dev.mangaflow.galgame.LocalGalWebsiteOpener
import dev.mangaflow.galgame.galPlatformAvailable
import dev.mangaflow.galgame.rememberTouchGalAccount
import dev.mangaflow.galgame.rememberTouchGalNotice
import dev.mangaflow.data.SourceFailureKind
import dev.mangaflow.novel.NovelSourceAccountsSheet
import dev.mangaflow.novel.NovelWebsiteAccounts
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.openPlatformUrl
import dev.mangaflow.platform.platformKind
import dev.mangaflow.storage.WebDavBackupConfig
import dev.mangaflow.tracking.MangaTrackingProvider
import dev.mangaflow.tracking.TrackingAccess
import dev.mangaflow.ui.motion.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Only current, enabled, ordinary sources. Never surface the name of a hidden
 * catalogue, its activity, or a provider's raw error text in the settings index. */
@Composable
private fun sourceAlerts(model: MangaViewModel): List<String> {
    val profiles by model.services.bodySources.entries.collectAsStateWithLifecycle()
    val health by model.repository.sourceHealth.collectAsStateWithLifecycle()
    return remember(profiles, health) {
        profiles.mapNotNull { entry ->
            val source = entry.source
            if (!entry.enabled || entry.removed || !entry.isInstalled || entry.adult ||
                source.adult || source.id == "copy") return@mapNotNull null
            val issue = health[source.id] ?: return@mapNotNull null
            if (issue.checking || issue.failure != SourceFailureKind.LOGIN &&
                issue.failure != SourceFailureKind.CLEANUP) null else source.name
        }.distinct()
    }
}

@Composable
private fun animeConnectionStatus(controller: AnimeController?) =
    if (controller == null) null else remember(controller) {
        controller.state.map { it.trackingConnectionSummary() }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = controller.state.value.trackingConnectionSummary()).value

/** Show a passive reminder without constructing other sections or opening any vault. */
@Composable
internal fun AccountCenterLink(
    model: MangaViewModel, anime: AnimeController?, showCopy: Boolean, showTracker: Boolean,
    showAnime: Boolean, showSources: Boolean, open: () -> Unit,
) {
    val copyProblem = if (showCopy) {
        val copy by model.account.collectAsStateWithLifecycle()
        val access by model.services.accountRepository.access.collectAsStateWithLifecycle()
        copy.canRetrySync || copy.canRetryConnection || copy.error != null ||
            copy.profile != null && access.needsAttention
    } else false
    val trackingProblem = if (showTracker) {
        val state by model.services.mangaTracking.state.collectAsStateWithLifecycle()
        val observed by model.services.mangaTracking.repository.access.collectAsStateWithLifecycle()
        state.error != null || observed.values.any { it.needsAttention } ||
            state.pending.any { it.blocked || !it.automatic && !it.submitted ||
                it.expected.ownerId != state.accounts[it.expected.provider]?.ownerId }
    } else false
    val sources = if (showSources) sourceAlerts(model) else emptyList()
    val episodes = if (showAnime) animeConnectionStatus(anime) else null
    val media = anime?.cloud?.quarkShares?.auth?.loginStatus?.collectAsStateWithLifecycle()?.value
    val text = if (platformKind != PlatformKind.IOS)
        NovelWebsiteAccounts.initialized()?.wenku8State?.collectAsStateWithLifecycle()?.value else null
    val games = if (galPlatformAvailable) rememberTouchGalNotice() else false
    val notice = copyProblem || trackingProblem || sources.isNotEmpty() || episodes?.attention == true ||
        text?.attention == true || games || media == QuarkLoginStatus.Expired
    SettingsLinkRow("账号中心", if (notice) "有连接或同步记录待核对" else "站点授权、追踪与网盘",
        if (notice) Icons.Outlined.Info else Icons.Outlined.ManageAccounts, inlineDetail = true, onClick = open)
}

private enum class AccountPage(val title: String) {
    HOME("账号中心"), NOVEL("轻小说站点"), GAME("TouchGal"), QUARK("夸克网盘"),
}

/** This surface reads local state only. The owning service handles each login and revocation. */
@Composable
internal fun ConnectedAccounts(
    model: MangaViewModel, anime: AnimeController?, webDav: WebDavBackupConfig,
    active: Boolean, backupAvailable: Boolean, onClose: () -> Unit,
    openCopy: (() -> Unit)?, openTracker: (() -> Unit)?, openAnime: (() -> Unit)?,
    openSources: (() -> Unit)?, openDrive: () -> Unit, openBackup: () -> Unit,
) {
    val context = LocalMangaContext.current
    val copy by model.account.collectAsStateWithLifecycle()
    val copyAccess by model.services.accountRepository.access.collectAsStateWithLifecycle()
    val tracker by model.services.mangaTracking.state.collectAsStateWithLifecycle()
    val trackerAccess by model.services.mangaTracking.repository.access.collectAsStateWithLifecycle()
    val game = if (galPlatformAvailable) rememberTouchGalAccount() else null
    val media = anime?.cloud
    val drives = if (media != null) media.accounts.accounts.collectAsStateWithLifecycle().value else emptyList()
    val animeConnection = animeConnectionStatus(anime)
    val affectedSources = if (openSources != null) sourceAlerts(model) else emptyList()
    val quark = media?.quarkShares
    val auth = quark?.auth?.loginStatus?.collectAsStateWithLifecycle()?.value
    var novel by remember(context) { mutableStateOf<NovelWebsiteAccounts?>(null) }
    var loadFailed by remember(context) { mutableStateOf(false) }
    var reload by remember { mutableIntStateOf(0) }
    LaunchedEffect(context, reload) {
        if (platformKind == PlatformKind.IOS) return@LaunchedEffect
        loadFailed = false
        try {
            novel = withContext(Dispatchers.IO) { NovelWebsiteAccounts.get(context) }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { loadFailed = true }
    }
    var checkingQuark by remember(quark) { mutableStateOf(quark != null) }
    LaunchedEffect(quark) {
        quark?.auth?.restoreLoginStatus()
        checkingQuark = false
    }
    val wenku = novel?.wenku8State?.collectAsStateWithLifecycle()?.value
    var page by remember { mutableStateOf(AccountPage.HOME) }
    var target by remember { mutableStateOf<(() -> Unit)?>(null) }
    val currentActive by rememberUpdatedState(active)
    var issuesOnly by remember { mutableStateOf(false) }
    val scroller = rememberScrollState()
    val issueScroll = rememberScrollState()
    val sourceAccount = novel
    if (page == AccountPage.NOVEL && sourceAccount != null) {
        NovelSourceAccountsSheet(sourceAccount, onOpenWenkuShelf = null, onDismiss = { page = AccountPage.HOME })
        return
    }
    MotionBottomSheet(onDismissRequest = {
        val action = target
        target = null
        onClose()
        if (currentActive) action?.invoke()
    }, desktopWidth = 558.dp) { dismiss ->
        val colors = MaterialTheme.colorScheme
        val accepts = LocalMotionSheetAcceptsCallbacks.current
        fun leave(action: () -> Unit) {
            if (target != null || !currentActive || !accepts()) return
            target = action
            dismiss()
        }
        SearchLayerBackHandler(page != AccountPage.HOME) { page = AccountPage.HOME }
        val limit = LocalMangaWindow.current.panelHeight.coerceAtMost(740.dp)
        Column(Modifier.fillMaxWidth().heightIn(max = limit).imePadding().padding(horizontal = 18.dp)) {
            Row(Modifier.fillMaxWidth().heightIn(min = 54.dp), verticalAlignment = Alignment.CenterVertically) {
                if (page != AccountPage.HOME) MotionIconButton(onClick = { page = AccountPage.HOME }, tooltip = "返回账号中心") {
                    Icon(Icons.Outlined.KeyboardArrowLeft, "返回账号中心")
                }
                Text(page.title, Modifier.weight(1f).semantics { heading() },
                    style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                MotionIconButton(onClick = dismiss, tooltip = "关闭") { Icon(Icons.Outlined.Close, "关闭") }
            }
            if (page == AccountPage.QUARK && quark != null) {
                QuarkAccountControls(quark, active && target == null) { page == AccountPage.QUARK }
            } else if (page == AccountPage.GAME && game != null) {
                GameAccountControls(game, active && target == null) { page == AccountPage.GAME }
            } else {
                val queues = remember(tracker.accounts, tracker.pending) {
                    MangaTrackingProvider.entries.map { TrackingQueue(tracker, it) }
                }
                val services = buildList<ConnectionItem> {
                    if (openTracker != null) {
                        val requiresReview = queues.any { it.attention || it.retained > 0 ||
                            trackerAccess[it.provider]?.needsAttention == true }
                        val status = when {
                            !tracker.ready && tracker.error != null -> "本机资料读取失败"
                            !tracker.ready -> "正在读取"
                            else -> buildList {
                                queues.sortedByDescending { trackerAccess[it.provider]?.needsAttention == true }.forEach { queue ->
                                    val label = queue.provider.label
                                    if (queue.owner != null) {
                                        val access = trackerAccess[queue.provider] ?: TrackingAccess.SAVED
                                        add("$label · ${access.label}" + if (queue.current.isEmpty()) "" else " · ${queue.summary}")
                                    }
                                    if (queue.retained > 0) add("$label · ${queue.retained} 项需连接原账号")
                                }
                                if (isEmpty()) add("连接 Bangumi 或 AniList")
                            }.joinToString("\n")
                        }
                        val detail = when {
                            tracker.error != null -> "上次操作未完成，请查看进度同步"
                            tracker.pending.isNotEmpty() -> "仅统计漫画的待同步进度"
                            galPlatformAvailable -> "游戏收藏共用 Bangumi 授权"
                            else -> "漫画和轻小说共用追踪账号"
                        }
                        add(ConnectionItem("收藏与进度", Icons.Outlined.BookmarkBorder, "漫画与轻小说",
                            status, detail, requiresReview || tracker.error != null) { leave(openTracker) })
                    }
                    if (openAnime != null && animeConnection != null) {
                        add(ConnectionItem("收藏与进度", Icons.Outlined.PlayCircleOutline, "番剧追踪",
                            animeConnection.status, animeConnection.detail, animeConnection.attention) { leave(openAnime) })
                    }
                    if (openCopy != null) {
                        val status = when {
                            copy.busy -> "正在处理"
                            copy.profile != null && copyAccess.needsAttention -> copyAccess.label
                            copy.canRetryConnection -> "等待重新连接"
                            copy.canRetrySync -> "有记录待重试"
                            copy.error != null -> "上次操作未完成"
                            copy.profile != null -> copyAccess.label
                            copy.savedCredentialPresent -> "已保存，待核验"
                            else -> "登录"
                        }
                        add(ConnectionItem("内容站点", Icons.Outlined.PersonOutline, "拷贝漫画", status,
                            if (copy.profile != null) copyAccess.detail else "云端书架与阅读历史",
                            copy.canRetryConnection || copy.canRetrySync || copy.error != null ||
                                (copy.profile != null && copyAccess.needsAttention)) { leave(openCopy) })
                    }
                    if (platformKind != PlatformKind.IOS) {
                        add(ConnectionItem("内容站点", Icons.Outlined.MenuBook, "轻小说文库",
                            if (loadFailed) "读取失败，点击重试" else wenku?.statusLabel ?: "正在读取",
                            wenku?.detail ?: "站点账号与官网入口", loadFailed || wenku?.attention == true,
                            enabled = loadFailed || sourceAccount != null) {
                            if (loadFailed) reload++ else page = AccountPage.NOVEL
                        })
                    }
                    if (game != null) add(ConnectionItem("内容站点", Icons.Outlined.SportsEsports, "TouchGal",
                        game.status, game.detail, game.needsAttention) { page = AccountPage.GAME })
                    if (openSources != null) add(ConnectionItem("内容站点", Icons.Outlined.Language, "漫画来源",
                        if (affectedSources.isEmpty()) "管理" else "${affectedSources.size} 个来源需核对",
                        if (affectedSources.isEmpty()) "查看各来源支持的登录方式"
                        else affectedSources.joinToString("、", limit = 3, truncated = "等"),
                        affectedSources.isNotEmpty()) { leave(openSources) })
                    if (media != null) add(ConnectionItem("网盘与备份", Icons.Outlined.CloudQueue, "媒体网盘",
                        driveConnectionSummary(drives), "WebDAV、OpenList 与其他网盘") { leave(openDrive) })
                    if (quark != null) add(ConnectionItem("网盘与备份", Icons.Outlined.FolderOpen, "夸克分享", when (auth) {
                        is QuarkLoginStatus.Verified -> "已核验"
                        QuarkLoginStatus.Expired -> "需要重新登录"
                        QuarkLoginStatus.Restored -> "已保存，待核验"
                        QuarkLoginStatus.Checking -> "正在读取"
                        QuarkLoginStatus.SignedOut -> "登录"
                        else -> if (checkingQuark) "正在读取" else "登录记录未确认"
                    }, "分享视频转存与播放",
                        auth == QuarkLoginStatus.Expired || !checkingQuark && auth == QuarkLoginStatus.Unknown) { page = AccountPage.QUARK })
                    add(ConnectionItem("网盘与备份", Icons.Outlined.CloudSync, "WebDAV 备份", when {
                        !backupAvailable -> "任务进行中"
                        webDav.configured -> "已配置"
                        else -> "设置"
                    }, "阅读备份使用单独的连接", enabled = backupAvailable) { leave(openBackup) })
                }
                val issues = services.filter { it.attention }
                val visible = if (issuesOnly) issues else services
                val scroll = if (issuesOnly) issueScroll else scroller
                Box(Modifier.weight(1f, fill = false)) {
                    Column(Modifier.fillMaxWidth().verticalScroll(scroll).padding(end = 6.dp, bottom = 20.dp)) {
                        Text("显示本机记录和最近的核验结果。打开此页不会向站点提交登录信息。",
                            color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                        if (issues.isNotEmpty() || issuesOnly) {
                            Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(if (issues.isEmpty()) "暂无待处理项" else "${issues.size} 项待处理",
                                    Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
                                    color = if (issues.isEmpty()) colors.onSurfaceVariant else colors.error,
                                    style = MaterialTheme.typography.titleMedium)
                                MotionTextButton(onClick = { issuesOnly = !issuesOnly }, enabled = active) {
                                    Text(if (issuesOnly) "显示全部" else "只看待处理")
                                }
                            }
                        }
                        for ((group, rows) in visible.groupBy { it.group }) {
                            AccountGroup(group)
                            for (row in rows) key(row.title) { Connection(row) }
                        }
                    }
                    DesktopVerticalScrollbar(scroll, Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(6.dp))
                }
            }
        }
    }
}

private data class ConnectionItem(
    val group: String, val icon: ImageVector, val title: String, val status: String, val note: String,
    val attention: Boolean = false, val enabled: Boolean = true, val open: () -> Unit,
)

@Composable
private fun AccountGroup(title: String) {
    Text(title, Modifier.padding(top = 20.dp, bottom = 4.dp).semantics { heading() },
        style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
        fontWeight = FontWeight.SemiBold)
}

@Composable
private fun Connection(row: ConnectionItem) {
    val ink = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val accepts = LocalMotionSheetAcceptsCallbacks.current
    val color = when {
        row.attention -> ink.error
        row.enabled -> ink.primary
        else -> ink.onSurfaceVariant
    }
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).preferencePointerSurface(interaction)
        .clickable(interaction, null, enabled = row.enabled, role = Role.Button) { if (accepts()) row.open() }
        .motionPress(interaction, row.enabled, pressedScale = 1f)
        .heightIn(min = 64.dp).padding(vertical = 10.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(row.icon, null, Modifier.size(21.dp), tint = if (row.attention) color else ink.onSurfaceVariant)
        BoxWithConstraints(Modifier.weight(1f)) {
            val inline = row.status.length <= 9 && '\n' !in row.status &&
                maxWidth >= 244.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(row.title, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, color = ink.onSurface)
                    if (inline) Text(row.status, style = MaterialTheme.typography.labelLarge, color = color)
                }
                if (!inline) Text(row.status, style = MaterialTheme.typography.labelLarge, color = color)
                Text(row.note, style = MaterialTheme.typography.bodySmall, color = ink.onSurfaceVariant)
            }
        }
        if (row.enabled) Icon(Icons.Outlined.KeyboardArrowRight, null, Modifier.size(18.dp), tint = ink.onSurfaceVariant)
        else Spacer(Modifier.width(18.dp))
    }
}

@Composable
private fun ColumnScope.GameAccountControls(game: TouchGalAccount, active: Boolean, ownsPage: () -> Boolean) {
    val context = LocalMangaContext.current
    val opener: (String, String) -> Boolean = { link, _ -> openPlatformUrl(context, link) }
    CompositionLocalProvider(LocalGalWebsiteOpener provides opener) {
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            GalTouchGalSettings(enabled = active, ownsPage = ownsPage, account = game)
        }
    }
}

@Composable
private fun ColumnScope.QuarkAccountControls(shares: QuarkWebShares, active: Boolean, ownsPage: () -> Boolean) {
    val status by shares.auth.loginStatus.collectAsStateWithLifecycle()
    val account by shares.auth.account.collectAsStateWithLifecycle()
    val owner = account
    val accepts = LocalMotionSheetAcceptsCallbacks.current
    val scope = rememberCoroutineScope()
    var pending by remember { mutableStateOf(false) }
    var confirm by remember(owner, active) { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var mode by remember { mutableStateOf<QuarkSignIn?>(null) }
    val current = mode
    if (current != null) {
        val site = remember { CloudShareWebsite("夸克网盘", "https://pan.quark.cn/", "", "quark-account") }
        Column(Modifier.fillMaxWidth().heightIn(min = 200.dp).weight(1f)) {
            QuarkSignInPane(shares, site, { mode }, { mode = it }, current, true, ownsPage,
                hostAcceptsCallbacks = { active && accepts() }, onSuccess = { mode = null })
        }
        return
    }
    Column(Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(when {
            status == QuarkLoginStatus.Expired -> "上次授权已过期，重新登录后可继续转存和播放。"
            status == QuarkLoginStatus.Checking -> "正在读取登录记录…"
            status == QuarkLoginStatus.Restored -> "本机已有登录记录，使用分享视频时将核验账号。"
            status is QuarkLoginStatus.Verified -> "当前连接已核验。"
            status == QuarkLoginStatus.Unknown -> "未能确认本机登录状态。"
            else -> "登录后可在番剧详情中转存和播放夸克分享。"
        }, style = MaterialTheme.typography.bodyMedium)
        error?.let { Text(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
        if (confirm && owner != null) {
            Text("退出后，本机下次转存或播放需要重新登录。网盘文件保留。")
            Row {
                MotionTextButton(onClick = { confirm = false }, enabled = !pending) { Text("取消") }
                MotionTextButton(onClick = {
                    if (!pending && accepts() && active && ownsPage()) {
                        pending = true
                        scope.launch {
                            try {
                                shares.auth.signOut(owner)
                                error = null
                            } catch (cancelled: CancellationException) { throw cancelled }
                            catch (_: Exception) { error = "未能退出，请重新核对当前连接。" }
                            finally { pending = false; confirm = false }
                        }
                    }
                }, enabled = !pending) { Text(if (pending) "正在退出…" else "确认退出") }
            }
        } else {
            if (status == QuarkLoginStatus.Unknown) MotionTextButton(onClick = {
                if (!pending && active && accepts() && ownsPage()) {
                    pending = true
                    scope.launch {
                        try { shares.auth.restoreLoginStatus() }
                        finally { pending = false }
                    }
                }
            }, enabled = active && !pending) { Text(if (pending) "正在读取…" else "重新读取本机记录") }
            if (status !is QuarkLoginStatus.Verified) MotionButton(onClick = {
                if (active && accepts()) { error = null; mode = QuarkSignIn.QR }
            }, enabled = !pending && status != QuarkLoginStatus.Checking) { Text("扫码登录") }
            if (owner != null) MotionTextButton(onClick = { confirm = true }, enabled = !pending) { Text("退出本机登录") }
        }
    }
}
