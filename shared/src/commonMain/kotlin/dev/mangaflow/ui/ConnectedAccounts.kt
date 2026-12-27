package dev.mangaflow.ui

import androidx.compose.foundation.background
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.mangaflow.MangaViewModel
import dev.mangaflow.anime.AnimeController
import dev.mangaflow.anime.cloud.CloudShareWebsite
import dev.mangaflow.anime.cloud.QuarkLoginStatus
import dev.mangaflow.anime.cloud.QuarkWebShares
import dev.mangaflow.anime.ui.QuarkSignIn
import dev.mangaflow.anime.ui.QuarkSignInPane
import dev.mangaflow.anime.ui.driveConnectionSummary
import dev.mangaflow.galgame.GalTouchGalSettings
import dev.mangaflow.galgame.LocalGalWebsiteOpener
import dev.mangaflow.galgame.galPlatformAvailable
import dev.mangaflow.galgame.hasGalTouchGalToken
import dev.mangaflow.novel.NovelSourceAccountsSheet
import dev.mangaflow.novel.NovelWebsiteAccounts
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.openPlatformUrl
import dev.mangaflow.platform.platformKind
import dev.mangaflow.storage.WebDavBackupConfig
import dev.mangaflow.tracking.MangaTrackingProvider
import dev.mangaflow.ui.motion.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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
    val tracker by model.services.mangaTracking.state.collectAsStateWithLifecycle()
    val media = anime?.cloud
    val drives = if (media != null) media.accounts.accounts.collectAsStateWithLifecycle().value else emptyList()
    val profiles = if (anime == null) emptyList() else remember(anime) {
        anime.state.map { it.accounts }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = anime.state.value.accounts).value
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
    LaunchedEffect(quark) { quark?.auth?.restoreLoginStatus() }
    val wenku = novel?.wenku8Profile?.collectAsStateWithLifecycle()?.value
    var page by remember { mutableStateOf(AccountPage.HOME) }
    var target by remember { mutableStateOf<(() -> Unit)?>(null) }
    val currentActive by rememberUpdatedState(active)
    val scroller = rememberScrollState()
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
            } else if (page == AccountPage.GAME) {
                GameAccountControls()
            } else Box(Modifier.weight(1f, fill = false)) {
                Column(Modifier.fillMaxWidth().verticalScroll(scroller).padding(bottom = 20.dp)) {
                    Text("这里显示本机的连接记录。只有使用对应服务时才会核验授权。",
                        color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                    AccountGroup("收藏与进度")
                    if (openTracker != null) {
                        val queues = remember(tracker.accounts, tracker.pending) {
                            MangaTrackingProvider.entries.map { TrackingQueue(tracker, it) }
                        }
                        val status = when {
                            !tracker.ready && tracker.error != null -> "读取失败，请查看同步设置"
                            !tracker.ready -> "正在读取连接"
                            else -> buildList {
                                if (tracker.error != null) add("上次操作遇到问题，请查看同步设置")
                                queues.sortedByDescending { it.attention }.forEach { queue ->
                                    val label = queue.provider.label
                                    if (queue.current.isNotEmpty()) add("$label · ${queue.summary}")
                                    else if (queue.owner != null) add("$label · 本机已连接")
                                    if (queue.retained > 0) add("$label · ${queue.retained} 项已保留，需连接原账号")
                                }
                                if (tracker.accounts.isEmpty() && tracker.pending.isEmpty()) add("连接 Bangumi 或 AniList")
                            }.joinToString("\n")
                        }
                        val sharing = if (galPlatformAvailable) "游戏收藏共用这里的 Bangumi 授权" else "两区共用追踪账号"
                        Connection(Icons.Outlined.BookmarkBorder, "漫画与轻小说", status,
                            if (tracker.pending.isEmpty()) sharing else "$sharing。下方仅统计漫画进度。",
                            attention = tracker.error != null || queues.any { it.attention }) { leave(openTracker) }
                    }
                    if (openAnime != null && anime != null) {
                        val names = profiles.mapNotNull { when (it.providerId) {
                            "anime-bangumi" -> "Bangumi"
                            "anime-anilist" -> "AniList"
                            else -> null
                        } }.distinct()
                        Connection(Icons.Outlined.PlayCircleOutline, "番剧追踪",
                            names.joinToString("、").ifBlank { "连接 Bangumi 或 AniList" },
                            "独立授权，单独管理番剧进度") { leave(openAnime) }
                    }
                    AccountGroup("内容站点")
                    if (openCopy != null) {
                        val status = when {
                            copy.canRetryConnection -> "等待重新连接"
                            copy.canRetrySync -> "有记录待重试"
                            copy.busy -> "正在处理"
                            copy.profile != null -> "已登录"
                            copy.error != null -> "上次连接失败"
                            copy.savedCredentialPresent -> "本机已保存登录信息"
                            else -> "登录"
                        }
                        Connection(Icons.Outlined.PersonOutline, "拷贝漫画", status, "云端书架与阅读历史",
                            attention = copy.canRetryConnection || copy.canRetrySync || copy.error != null) { leave(openCopy) }
                    }
                    if (platformKind != PlatformKind.IOS) {
                        Connection(Icons.Outlined.MenuBook, "轻小说文库", when {
                            loadFailed -> "读取失败，点击重试"
                            sourceAccount == null -> "正在读取"
                            wenku != null -> "本机已连接"
                            else -> "登录"
                        }, "站点账号与官网入口", attention = loadFailed, enabled = loadFailed || sourceAccount != null) {
                            if (loadFailed) reload++ else page = AccountPage.NOVEL
                        }
                    }
                    if (galPlatformAvailable) Connection(Icons.Outlined.SportsEsports, "TouchGal", "管理",
                        "为游戏搜索与资料页配置授权") { page = AccountPage.GAME }
                    if (openSources != null) Connection(Icons.Outlined.Language, "漫画来源", "管理",
                        "查看来源支持的账号和登录方式") { leave(openSources) }
                    AccountGroup("网盘与备份")
                    if (media != null) Connection(Icons.Outlined.CloudQueue, "媒体网盘", driveConnectionSummary(drives),
                        "WebDAV、OpenList 与其他网盘") { leave(openDrive) }
                    if (quark != null) Connection(Icons.Outlined.FolderOpen, "夸克分享", when (auth) {
                        is QuarkLoginStatus.Verified -> "已核验"
                        QuarkLoginStatus.Expired -> "需要重新登录"
                        QuarkLoginStatus.Restored -> "已保存，待核验"
                        QuarkLoginStatus.Checking -> "正在读取"
                        QuarkLoginStatus.SignedOut -> "登录"
                        else -> "查看授权"
                    }, "分享视频转存与播放", attention = auth == QuarkLoginStatus.Expired) { page = AccountPage.QUARK }
                    Connection(Icons.Outlined.CloudSync, "WebDAV 备份", when {
                        !backupAvailable -> "任务进行中"
                        webDav.configured -> "已配置"
                        else -> "设置"
                    }, "阅读备份使用单独的连接", enabled = backupAvailable) { leave(openBackup) }
                }
                DesktopVerticalScrollbar(scroller, Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(6.dp))
            }
        }
    }
}

@Composable
private fun AccountGroup(title: String) {
    Text(title, Modifier.padding(top = 20.dp, bottom = 4.dp).semantics { heading() },
        style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
        fontWeight = FontWeight.SemiBold)
}

@Composable
private fun Connection(icon: ImageVector, title: String, status: String, note: String,
    attention: Boolean = false, enabled: Boolean = true, open: () -> Unit) {
    val ink = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val accepts = LocalMotionSheetAcceptsCallbacks.current
    val color = if (attention) ink.error else ink.primary
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).preferencePointerSurface(interaction)
        .clickable(interaction, null, enabled = enabled, role = Role.Button) { if (accepts()) open() }
        .motionPress(interaction, enabled, pressedScale = .99f)
        .heightIn(min = 66.dp).padding(vertical = 8.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(38.dp).background(color.copy(alpha = .09f), RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
            Icon(icon, null, Modifier.size(20.dp), tint = color)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = ink.onSurface)
            Text(note, style = MaterialTheme.typography.bodySmall, color = ink.onSurfaceVariant)
            Text(status, style = MaterialTheme.typography.labelMedium,
                color = if (enabled) color else ink.onSurfaceVariant, fontWeight = FontWeight.Medium)
        }
        Icon(Icons.Outlined.KeyboardArrowRight, null, Modifier.size(18.dp), tint = ink.onSurfaceVariant)
    }
}

@Composable
private fun ColumnScope.GameAccountControls() {
    val context = LocalMangaContext.current
    var configured by remember { mutableStateOf(false) }
    var loaded by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var retry by remember { mutableIntStateOf(0) }
    LaunchedEffect(context, retry) {
        failed = false
        try {
            configured = hasGalTouchGalToken(context)
            loaded = true
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { failed = true }
    }
    val opener: (String, String) -> Boolean = { link, _ -> openPlatformUrl(context, link) }
    CompositionLocalProvider(LocalGalWebsiteOpener provides opener) {
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            GalTouchGalSettings(configured, loaded, failed, { retry++ }, { configured = it })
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
    var confirm by remember(owner) { mutableStateOf(false) }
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
                    if (!pending && accepts() && active) {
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
            if (status !is QuarkLoginStatus.Verified) MotionButton(onClick = {
                if (active && accepts()) { error = null; mode = QuarkSignIn.QR }
            }, enabled = !pending && status != QuarkLoginStatus.Checking) { Text("扫码登录") }
            if (owner != null) MotionTextButton(onClick = { confirm = true }, enabled = !pending) { Text("退出本机登录") }
        }
    }
}
