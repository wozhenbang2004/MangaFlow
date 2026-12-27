package dev.mangaflow.novel

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CloudSync
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import dev.mangaflow.ui.motion.LocalMotionSheetAcceptsCallbacks
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.mangaflow.net.DownloadRouteMode
import dev.mangaflow.net.DownloadRoutingStore
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.platform.openPlatformUrl
import dev.mangaflow.ui.CatalogueKeywordField
import dev.mangaflow.ui.CollectionTabs
import dev.mangaflow.ui.EmptyMessage
import dev.mangaflow.ui.LocalMangaWindow
import dev.mangaflow.ui.ManagementProgressTrack
import dev.mangaflow.ui.QuietLoading
import dev.mangaflow.ui.motion.MotionBottomSheet
import dev.mangaflow.ui.motion.MotionBusyIndicator
import dev.mangaflow.ui.motion.MotionButton
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.motion.motionPress
import dev.mangaflow.ui.platform.NativeSourceWebsiteLogin
import dev.mangaflow.ui.platform.localToday
import dev.mangaflow.ui.platform.minusDays
import dev.mangaflow.ui.platform.ReviewedSourceWebsite
import dev.mangaflow.ui.platform.wenkuWebsiteLoginSupported
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

@Composable
internal fun NovelLibraryTools(
    onSync: () -> Unit,
    onSources: () -> Unit,
    onCopyCloud: () -> Unit,
    onStats: () -> Unit,
    onDismiss: () -> Unit,
) {
    MotionBottomSheet(onDismissRequest = onDismiss, desktopWidth = 500.dp) { dismiss ->
        Column(Modifier.fillMaxWidth().heightIn(max = LocalMangaWindow.current.panelHeight)
            .padding(horizontal = 18.dp, vertical = 10.dp)) {
            NovelPanelHeading("书架工具", onClose = dismiss)
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                NovelToolRow(Icons.Outlined.BarChart, "阅读统计", "本机阅读时长与作品分布", onClick = onStats)
                NovelToolRow(Icons.Outlined.Sync, "局域网同步", "在已配对设备间同步书架、记录和书签", onClick = onSync)
                NovelToolRow(Icons.Outlined.AccountCircle, "来源账号", "轻小说文库、轻之文库与 SF 轻小说", onClick = onSources)
                NovelToolRow(Icons.Outlined.CloudSync, "拷贝云书架", "查看云收藏与云历史", onClick = onCopyCloud)
            }
        }
    }
}

@Composable
internal fun NovelSourceAccountsSheet(
    accounts: NovelWebsiteAccounts,
    onOpenWenkuShelf: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    val context = LocalMangaContext.current
    val scope = rememberCoroutineScope()
    val profile by accounts.wenku8Profile.collectAsState()
    val routes by DownloadRoutingStore.get(context).state.collectAsState()
    val routeId = NovelWebsiteAccounts.WENKU_ROUTE_ID
    val revision = remember(routes) { DownloadRoutingStore.sourceRevision(routeId) }
    val systemRoute = remember(routes) {
        DownloadRoutingStore.activeSourceSnapshot(routeId).mode == DownloadRouteMode.SYSTEM
    }
    val nativeLogin = wenkuWebsiteLoginSupported()
    var browserRevision by remember { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    var verification by remember { mutableStateOf<Job?>(null) }

    fun closeBrowser() {
        verification?.cancel()
        verification = null
        browserRevision = null
    }

    LaunchedEffect(revision) {
        if (browserRevision != null && browserRevision != revision) {
            closeBrowser()
            notice = "来源线路已变化，请重新打开官网。"
        }
    }

    val browser = browserRevision
    if (browser == null) {
        var confirm by remember(profile?.userId, revision) { mutableStateOf(false) }
        var disconnecting by remember { mutableStateOf(false) }
        MotionBottomSheet(onDismissRequest = onDismiss, desktopWidth = 550.dp) { dismiss ->
            val colors = MaterialTheme.colorScheme
            Column(Modifier.fillMaxWidth().heightIn(max = LocalMangaWindow.current.panelHeight)
                .padding(horizontal = 18.dp, vertical = 10.dp)) {
                NovelPanelHeading("来源账号", onClose = dismiss)
                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    notice?.let { Text(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant) }
                    Column(Modifier.fillMaxWidth().background(colors.primary.copy(alpha = .07f), RoundedCornerShape(18.dp))
                        .padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("轻小说文库", style = MaterialTheme.typography.titleMedium)
                        Text(profile?.displayName?.let { "已连接 · $it" } ?: "尚未连接",
                            style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                        if (!systemRoute) Text("请切换到系统线路后再登录或查看源站书架。",
                            style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                        if (profile != null && onOpenWenkuShelf != null) {
                            MotionButton(onOpenWenkuShelf, Modifier.fillMaxWidth(), enabled = systemRoute && !disconnecting) {
                                Text("查看源站书架")
                            }
                        }
                        if (confirm) {
                            Text("解除后将移除本机的登录信息。", style = MaterialTheme.typography.bodySmall)
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                MotionTextButton({ confirm = false }, enabled = !disconnecting) { Text("取消") }
                                MotionTextButton(onClick = {
                                    if (verification?.isActive != true && !disconnecting) {
                                        disconnecting = true
                                        verification = scope.launch {
                                            try {
                                                notice = if (novelResult { accounts.disconnectWenku8() }.isSuccess)
                                                    "已解除本机连接。" else "无法解除本机连接，请重试。"
                                            } finally {
                                                disconnecting = false
                                                confirm = false
                                            }
                                        }
                                    }
                                }, enabled = !disconnecting) {
                                    Text(if (disconnecting) "解除中…" else "确认解除", color = colors.error)
                                }
                            }
                        } else {
                            val login: () -> Unit = {
                                if (nativeLogin && systemRoute) {
                                    notice = null
                                    browserRevision = revision
                                } else openPlatformUrl(context, NovelWebsiteAccounts.WENKU_LOGIN_URL)
                            }
                            if (profile == null) MotionButton(login, Modifier.fillMaxWidth(), enabled = !disconnecting) {
                                Text(if (nativeLogin && systemRoute) "登录并验证" else "打开官网")
                            } else Row(Modifier.fillMaxWidth()) {
                                MotionTextButton(login, Modifier.weight(1f), enabled = !disconnecting) {
                                    Text(if (nativeLogin && systemRoute) "更换账号" else "打开官网")
                                }
                                MotionTextButton({ confirm = true }, Modifier.weight(1f), enabled = !disconnecting) {
                                    Text("解除连接")
                                }
                            }
                        }
                    }
                    NovelToolRow(Icons.Outlined.OpenInNew, "轻之文库", "前往官网查看订阅", external = true) {
                        openPlatformUrl(context, NovelWebsiteAccounts.LINOVEL_LOGIN_URL)
                    }
                    NovelToolRow(Icons.Outlined.OpenInNew, "SF 轻小说", "前往官网查看已购章节", external = true) {
                        openPlatformUrl(context, NovelWebsiteAccounts.SF_LOGIN_URL)
                    }
                }
            }
        }
    } else {
        var ready by remember(browser) { mutableStateOf(false) }
        var waiting by remember(browser) { mutableStateOf(true) }
        var error by remember(browser) { mutableStateOf<String?>(null) }
        var connectRequest by remember(browser) { mutableIntStateOf(0) }
        var retry by remember(browser) { mutableIntStateOf(0) }
        val verifying = verification?.isActive == true
        MotionBottomSheet(onDismissRequest = ::closeBrowser, desktopWidth = 860.dp,
            containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 1f)) { _ ->
            val height = (LocalMangaWindow.current.height * .8f).coerceIn(240.dp, 680.dp)
            Column(Modifier.fillMaxWidth().height(height).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                NovelPanelHeading("登录轻小说文库", onClose = ::closeBrowser)
                Text(error ?: when {
                    verifying -> "正在核验源站账号…"
                    waiting -> "正在打开官网…"
                    else -> "在官网完成登录后，点击验证并连接。"
                }, style = MaterialTheme.typography.bodySmall,
                    color = if (error == null) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error)
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    if (!verifying && error == null) androidx.compose.runtime.key(retry) {
                        NativeSourceWebsiteLogin(
                            ReviewedSourceWebsite.WENKU8, NovelWebsiteAccounts.WENKU_LOGIN_URL, connectRequest,
                            onReady = { if (browserRevision == browser) ready = it },
                            onLoading = { if (browserRevision == browser) waiting = it },
                            onCredential = { values ->
                                if (browserRevision == browser && verification?.isActive != true) {
                                    ready = false
                                    verification = scope.launch {
                                        val verified = novelResult { accounts.connectWenku8(values, browser) }
                                        if (browserRevision != browser) return@launch
                                        verification = null
                                        verified.onSuccess {
                                            notice = "已连接 ${it.displayName}。"
                                            browserRevision = null
                                        }.onFailure {
                                            error = "源站未确认登录，请重新打开官网。"
                                        }
                                    }
                                }
                            },
                            onError = { if (browserRevision == browser) { error = it; ready = false; waiting = false } },
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else if (verifying) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        QuietLoading("正在核验源站登录")
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    if (error != null && !verifying) MotionButton(onClick = {
                        error = null; ready = false; waiting = true; connectRequest = 0; retry++
                    }) { Text("重新打开") }
                    else MotionButton(onClick = { connectRequest++ }, enabled = ready && !verifying) { Text("验证并连接") }
                }
            }
        }
    }
}

@Composable
internal fun NovelWenkuShelfSheet(
    accounts: NovelWebsiteAccounts,
    onOpen: (NovelBook) -> Unit,
    onDismiss: () -> Unit,
) {
    val profile by accounts.wenku8Profile.collectAsState()
    var retry by remember { mutableIntStateOf(0) }
    var outcome by remember(profile?.userId, retry) { mutableStateOf<Result<List<NovelBook>>?>(null) }
    LaunchedEffect(profile?.userId, retry) {
        if (profile != null) outcome = novelResult { accounts.wenku8Shelf() }
    }
    var query by remember(profile?.userId) { mutableStateOf("") }
    val books = remember(outcome) { outcome?.getOrNull().orEmpty().distinctBy(NovelBook::key) }
    val filtered = remember(books, query) {
        val term = query.trim()
        if (term.isEmpty()) books else books.filter { it.title.contains(term, true) || it.author.contains(term, true) }
    }
    val shelfOwner = profile?.userId
    val list = androidx.compose.runtime.key(shelfOwner) { rememberLazyListState() }
    val results = if (query.isBlank()) list else androidx.compose.runtime.key(shelfOwner, query.trim()) {
        rememberLazyListState()
    }
    MotionBottomSheet(onDismissRequest = onDismiss, desktopWidth = 680.dp) { dismiss ->
        Column(Modifier.fillMaxWidth().heightIn(max = LocalMangaWindow.current.panelHeight).imePadding()
            .padding(horizontal = 18.dp, vertical = 10.dp)) {
            NovelPanelHeading("轻小说文库书架", profile?.displayName.orEmpty(), profile != null && outcome == null,
                if (profile == null) null else ({ retry++ }), dismiss)
            when {
                profile == null -> EmptyMessage("账号连接已结束", "在来源账号重新连接后查看书架。")
                outcome == null -> QuietLoading("正在读取源站书架")
                outcome?.isFailure == true -> EmptyMessage("源站书架读取失败", "可重试，或在来源账号重新连接。", "重试") { retry++ }
                books.isEmpty() -> EmptyMessage("源站书架为空", "可在官网添加收藏。")
                else -> {
                    if (books.size > 5 || query.isNotEmpty()) CatalogueKeywordField(query, { query = it }, "查找书名或作者", true)
                    LazyColumn(Modifier.weight(1f, fill = false).fillMaxWidth(), state = results) {
                        if (filtered.isEmpty()) item {
                            MotionTextButton({ query = "" }) { Text("没有匹配作品，清除查找") }
                        }
                        items(filtered, key = { it.key.homeResumeKey() }) { book ->
                            NovelCloudBookRow(book, "", query.trim()) {
                                if (shelfOwner != null && accounts.wenku8Profile.value?.userId == shelfOwner) onOpen(book)
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun novelDurationLabel(millis: Long): String {
    val minutes = millis / 60_000
    return when {
        millis in 1L..59999L -> "不足 1 分钟"
        minutes < 60 -> "$minutes 分钟"
        minutes % 60 == 0L -> "${minutes / 60} 小时"
        else -> "${minutes / 60} 小时 ${minutes % 60} 分钟"
    }
}

@Composable
internal fun NovelStatsSheet(
    library: NovelLibraryState, activity: NovelReadingActivity, readable: Map<NovelBookKey, NovelCheckpoint>,
    sourceLabel: (String) -> String, onOpen: (NovelBook) -> Unit, onDismiss: () -> Unit,
) {
    val duration by activity.duration.collectAsState()
    val days by activity.days.collectAsState()
    val today = localToday()
    var mode by rememberSaveable { mutableIntStateOf(0) }
    val ranking = remember(library.chapterProgress, library.bookmarks, library.downloads, mode,
        days.takeIf { mode == 3 }, today, readable.takeIf { mode == 3 }) {
        if (mode == 3) {
            val window = List(7) { today.minusDays(it.toLong()).toString() }
            return@remember readable.values.mapNotNull { point ->
                val history = days[point.book.key.homeResumeKey()] ?: return@mapNotNull null
                val amount = window.sumOf { history[it] ?: 0L }
                if (amount > 0) point.book to amount else null
            }.sortedByDescending { it.second }
        }
        val records = when (mode) {
            0 -> library.chapterProgress.asSequence().map { it.book }
            1 -> library.bookmarks.asSequence().map { it.book }
            else -> library.downloads.asSequence().map { it.book }
        }
        val counts = linkedMapOf<NovelBookKey, Pair<NovelBook, Long>>()
        for (book in records) {
            val key = book.key
            val previous = counts[key]
            counts[key] = (previous?.first ?: book) to ((previous?.second ?: 0L) + 1)
        }
        counts.values.sortedByDescending { it.second }
    }
    val total = remember(ranking) { ranking.sumOf { it.second } }
    val labels = listOf("章节", "书签", "离线", "近 7 天")
    val colors = MaterialTheme.colorScheme
    MotionBottomSheet(onDismissRequest = onDismiss, desktopWidth = 566.dp) { dismiss ->
        val accepts = LocalMotionSheetAcceptsCallbacks.current
        Column(Modifier.fillMaxWidth().heightIn(max = LocalMangaWindow.current.panelHeight)
            .padding(horizontal = 20.dp, vertical = 8.dp)) {
            NovelPanelHeading("阅读统计", "本机轻小说", onClose = dismiss)
            if (library.readUnavailable) {
                EmptyMessage("本机记录暂不可读", "恢复读取后会显示真实的统计数据。")
            } else LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item("duration") {
                    Column(Modifier.fillMaxWidth().background(colors.primary.copy(alpha = .07f), RoundedCornerShape(16.dp))
                        .padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Outlined.Schedule, null, Modifier.size(16.dp), tint = colors.primary)
                            Text("阅读器前台时长", color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
                        }
                        Text(novelDurationLabel(duration),
                            color = colors.onSurface, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("书架" to library.saved.size, "追更" to library.following.size,
                                "有记录" to library.progress.size).forEach { (label, value) ->
                                Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}) {
                                    Text(label, color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
                                    Text("$value 本", style = MaterialTheme.typography.titleMedium)
                                }
                            }
                        }
                    }
                }
                item("categories") {
                    CollectionTabs(labels, mode, { mode = it }, Modifier.fillMaxWidth(), enabled = accepts())
                    val metric = when (mode) {
                        0 -> "有记录的章节"
                        1 -> "段落书签"
                        2 -> "离线章节"
                        else -> "近 7 天"
                    }
                    val value = if (mode == 3) novelDurationLabel(total) else total.toString()
                    Text("$metric · $value", Modifier.padding(top = 12.dp)
                        .semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.titleSmall)
                    if (mode == 3) Text("按本机日期统计可续读作品，早期累计时长单独保留。",
                        Modifier.padding(top = 4.dp), color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                    if (ranking.isEmpty()) Text("暂无记录", Modifier.padding(vertical = 12.dp),
                        color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                }
                items(ranking, key = { it.first.key.homeResumeKey() }) { (book, count) ->
                    val label = when (mode) {
                        1 -> "$count 枚"
                        3 -> novelDurationLabel(count)
                        else -> "$count 章"
                    }
                    Row(Modifier.fillMaxWidth().novelAction("查看${book.title}目录") {
                        if (accepts()) onOpen(book)
                    }.padding(vertical = 4.dp).semantics(mergeDescendants = true) {},
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        NovelCover(book, Modifier.size(36.dp, 54.dp).clip(RoundedCornerShape(6.dp)), miniature = true)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(book.title, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(sourceLabel(book.sourceId), color = colors.onSurfaceVariant,
                                style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            ManagementProgressTrack(count.toFloat() / total.coerceAtLeast(1L), label, colors.primary,
                                Modifier.fillMaxWidth().height(4.dp), interpolateSteps = false)
                        }
                        Text(label, style = MaterialTheme.typography.labelLarge, color = colors.primary)
                        Icon(Icons.Outlined.ChevronRight, null, Modifier.size(16.dp), tint = colors.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
internal fun NovelPanelHeading(
    title: String, subtitle: String = "", busy: Boolean = false, onRefresh: (() -> Unit)? = null, onClose: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().heightIn(min = 54.dp).padding(bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, Modifier.semantics { heading() }, color = colors.onSurface, style = MaterialTheme.typography.titleLarge,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (subtitle.isNotBlank()) Text(subtitle, color = colors.onSurfaceVariant,
                style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (onRefresh != null) MotionIconButton(onRefresh, enabled = !busy, modifier = Modifier.size(44.dp), tooltip = "刷新") {
            if (busy) MotionBusyIndicator(Modifier.size(17.dp))
            else Icon(Icons.Outlined.Refresh, "刷新", Modifier.size(20.dp), tint = colors.onSurfaceVariant)
        }
        MotionIconButton(onClose, modifier = Modifier.size(44.dp), tooltip = "关闭$title") {
            Icon(Icons.Outlined.Close, "关闭$title", Modifier.size(20.dp), tint = colors.onSurfaceVariant)
        }
    }
}

@Composable
private fun NovelToolRow(icon: ImageVector, title: String, detail: String, external: Boolean = false, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).clip(RoundedCornerShape(14.dp))
        .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick)
        .motionPress(interaction, pressedScale = .986f).padding(horizontal = 6.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(36.dp).background(colors.primary.copy(alpha = .08f), RoundedCornerShape(12.dp)),
            contentAlignment = Alignment.Center) { Icon(icon, null, Modifier.size(20.dp), tint = colors.primary) }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = colors.onSurface)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
        if (!external) Icon(Icons.Outlined.ChevronRight, null, Modifier.size(18.dp), tint = colors.onSurfaceVariant)
    }
}
