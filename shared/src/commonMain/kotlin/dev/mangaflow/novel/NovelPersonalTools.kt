package dev.mangaflow.novel

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.mangaflow.net.DownloadRouteMode
import dev.mangaflow.net.DownloadRoutingStore
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.platform.openPlatformUrl
import dev.mangaflow.ui.EmptyMessage
import dev.mangaflow.ui.LocalMangaWindow
import dev.mangaflow.ui.QuietLoading
import dev.mangaflow.ui.motion.MotionBottomSheet
import dev.mangaflow.ui.motion.MotionButton
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.platform.NativeSourceWebsiteLogin
import dev.mangaflow.ui.platform.ReviewedSourceWebsite
import dev.mangaflow.ui.platform.wenkuWebsiteLoginSupported
import kotlinx.coroutines.CancellationException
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
    MotionBottomSheet(onDismissRequest = onDismiss, desktopWidth = 520.dp, desktopCloseButton = true) { dismiss ->
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp)) {
            NovelToolsTitle("轻小说书架", dismiss)
            NovelToolRow("局域网同步", "已配对的设备可同步书架、阅读记录和书签。", onSync)
            NovelToolRow("来源账号", "连接轻小说文库或打开其他来源官网。", onSources)
            NovelToolRow("拷贝云书架", "查看账号收藏和在线阅读历史。", onCopyCloud)
            NovelToolRow("阅读统计", "查看本机书架、阅读记录、书签和离线章节。", onStats)
        }
    }
}

@Composable
internal fun NovelSourceAccountsSheet(
    accounts: NovelWebsiteAccounts,
    onOpenWenkuShelf: () -> Unit,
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
        MotionBottomSheet(onDismissRequest = onDismiss, desktopWidth = 600.dp, desktopCloseButton = true) { dismiss ->
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp)) {
                NovelToolsTitle("来源账号", dismiss)
                notice?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                Text("轻小说文库", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 12.dp))
                Text(
                    profile?.displayName?.let { "已连接 · $it" }
                        ?: if (systemRoute) "在官网登录后核验会话。" else "内置网页登录需要使用当前系统线路。",
                    style = MaterialTheme.typography.bodySmall,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (nativeLogin && systemRoute) MotionTextButton(onClick = {
                        notice = null
                        browserRevision = revision
                    }) { Text(if (profile == null) "登录轻小说文库" else "更换账号") }
                    else MotionTextButton(onClick = { openPlatformUrl(context, NovelWebsiteAccounts.WENKU_LOGIN_URL) }) {
                        Text("打开轻小说文库官网")
                    }
                    if (profile != null) {
                        MotionTextButton(onClick = onOpenWenkuShelf) { Text("源站书架") }
                        MotionTextButton(onClick = {
                            if (verification?.isActive != true) verification = scope.launch {
                                novelResult { accounts.disconnectWenku8() }.exceptionOrNull()?.let {
                                    notice = "无法解除本机连接，请重试。"
                                }
                            }
                        }) { Text("解除连接") }
                    }
                }
                NovelToolRow("轻之文库官网", "前往原站使用订阅内容。") {
                    openPlatformUrl(context, NovelWebsiteAccounts.LINOVEL_LOGIN_URL)
                }
                NovelToolRow("SF 轻小说官网", "前往原站使用账号和已购买章节。") {
                    openPlatformUrl(context, NovelWebsiteAccounts.SF_LOGIN_URL)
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
                NovelToolsTitle("登录轻小说文库", ::closeBrowser)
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
                    if (error != null && !verifying) MotionTextButton(onClick = {
                        error = null; ready = false; waiting = true; connectRequest = 0; retry++
                    }) { Text("重新打开") }
                    MotionButton(onClick = { connectRequest++ }, enabled = ready && !verifying) { Text("验证并连接") }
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
    MotionBottomSheet(onDismissRequest = onDismiss, desktopWidth = 680.dp, desktopCloseButton = true) { dismiss ->
        Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp)) {
            NovelToolsTitle("轻小说文库书架", dismiss)
            val books = outcome?.getOrNull().orEmpty()
            when {
                profile == null -> EmptyMessage("账号连接已结束", "在来源账号重新连接后查看书架。")
                outcome == null -> QuietLoading("正在读取源站书架")
                outcome?.isFailure == true -> EmptyMessage("源站书架读取失败", "可重试，或在来源账号重新连接。", "重试") { retry++ }
                books.isEmpty() -> EmptyMessage("源站书架为空", "可在官网添加收藏。")
                else -> LazyColumn(Modifier.height((LocalMangaWindow.current.height * .6f).coerceIn(180.dp, 520.dp))) {
                    items(books.distinctBy(NovelBook::key), key = { it.id }) { book ->
                        NovelToolRow(book.title, book.author) { onOpen(book) }
                    }
                }
            }
        }
    }
}

@Composable
internal fun NovelStatsSheet(library: NovelLibraryState, activity: NovelReadingActivity, onDismiss: () -> Unit) {
    val duration by activity.duration.collectAsState()
    val minutes = duration / 60_000
    val readingTime = if (minutes >= 60) "${minutes / 60} 小时 ${minutes % 60} 分钟" else "${minutes} 分钟"
    val entries = listOf(
        "书架作品" to library.saved.size,
        "正在追更" to library.following.size,
        "有记录的作品" to library.progress.size,
        "有记录的章节" to library.chapterProgress.size,
        "段落书签" to library.bookmarks.size,
        "离线章节" to library.downloads.size,
    )
    MotionBottomSheet(onDismissRequest = onDismiss, desktopWidth = 520.dp, desktopCloseButton = true) { dismiss ->
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp)) {
            NovelToolsTitle("轻小说统计", dismiss)
            if (library.readUnavailable) {
                EmptyMessage("本机记录暂不可读", "恢复读取后会显示真实的统计数据。")
            } else {
                Row(Modifier.fillMaxWidth().padding(vertical = 9.dp)) {
                    Text("阅读器前台时长", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    Text(readingTime, style = MaterialTheme.typography.titleMedium)
                }
                entries.forEach { (label, count) ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 9.dp)) {
                        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                        Text(count.toString(), style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
        }
    }
}

@Composable
private fun NovelToolsTitle(title: String, onClose: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
        MotionTextButton(onClick = onClose) { Text("关闭") }
    }
}

@Composable
private fun NovelToolRow(title: String, detail: String, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (detail.isNotBlank()) Text(detail, style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
