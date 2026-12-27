package dev.mangaflow.novel

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.mangaflow.net.DownloadRouteMode
import dev.mangaflow.net.DownloadRoutingStore
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.platform.formatInstantMillis
import dev.mangaflow.platform.openPlatformUrl
import dev.mangaflow.platform.wallTimeMillis
import dev.mangaflow.ui.CatalogueKeywordField
import dev.mangaflow.ui.LocalMangaWindow
import dev.mangaflow.ui.QuietLoading
import dev.mangaflow.ui.readingTerms
import dev.mangaflow.ui.rememberReadingMatches
import dev.mangaflow.ui.motion.LocalMotionSheetAcceptsCallbacks
import dev.mangaflow.ui.motion.MotionBottomSheet
import dev.mangaflow.ui.motion.MotionBusyIndicator
import dev.mangaflow.ui.motion.MotionButton
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.platform.NativeSourceWebsiteLogin
import dev.mangaflow.ui.platform.ReviewedSourceWebsite
import dev.mangaflow.ui.platform.wenkuWebsiteLoginSupported
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

// A route string is not a browser identity. Even a retry on the same route
// must retire every callback and the one-use confirmation from the old view.
private class WenkuLogin(val owner: WenkuOwner) {
    var ready by mutableStateOf(false)
    var waiting by mutableStateOf(true)
    var requested by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    var review by mutableStateOf<WenkuReview?>(null)
}

@Composable
private fun WenkuLoginPanel(
    attempt: WenkuLogin, previous: NovelWebsiteProfile?, busy: Boolean, saving: Boolean,
    current: () -> Boolean, onCredentials: (List<String>) -> Unit, onConfirm: (WenkuReview) -> Unit,
    onRetry: () -> Unit, onClose: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    MotionBottomSheet(onDismissRequest = onClose, desktopWidth = 820.dp,
        containerColor = colors.surface.copy(alpha = 1f)) { dismiss ->
        val accepts = LocalMotionSheetAcceptsCallbacks.current
        val review = attempt.review
        val error = attempt.error
        val height = LocalMangaWindow.current.panelHeight.coerceAtMost(680.dp)
        Column(Modifier.fillMaxWidth().heightIn(max = height).imePadding().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            NovelPanelHeading(if (review == null) "登录轻小说文库" else "确认文库账号", onClose = dismiss)
            when {
                review != null -> Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    val switching = previous != null && previous.userId != review.profile.userId
                    Text(review.profile.displayName, style = MaterialTheme.typography.titleMedium)
                    Text("文库账号 ID · " + review.profile.userId, style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant)
                    if (switching && previous != null) Text("将替换本机的 ${previous.displayName}（ID ${previous.userId}）。",
                        style = MaterialTheme.typography.bodyMedium)
                    Text("确认后在本机安全存储登录信息，仅用于文库官网请求。原站收藏、本机书架和阅读记录保持独立。",
                        color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                    MotionButton({ if (accepts() && current()) onConfirm(review) },
                        enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                        Text(when { saving -> "正在保存…"; switching -> "确认切换账号"; else -> "确认连接" })
                    }
                    MotionTextButton(dismiss, enabled = !busy, modifier = Modifier.fillMaxWidth()) { Text("取消") }
                }
                error != null -> Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                    Text(error, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        style = MaterialTheme.typography.bodyMedium, color = colors.error)
                    if (previous != null) Text("原登录和本机书架未更改。", style = MaterialTheme.typography.bodySmall)
                    MotionTextButton({ if (accepts() && current()) onRetry() }, enabled = !busy) { Text("重新打开官网") }
                }
                busy -> QuietLoading("正在验证文库账号")
                else -> {
                    Text(when {
                        attempt.requested -> "正在关闭临时登录页…"
                        attempt.waiting -> "正在打开文库官网…"
                        else -> "在官网完成登录后，点击验证账号。确认身份后才会保存。"
                    }, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        key(attempt) {
                            NativeSourceWebsiteLogin(
                                ReviewedSourceWebsite.WENKU8, NovelWebsiteAccounts.WENKU_LOGIN_URL,
                                if (attempt.requested) 1 else 0,
                                onReady = { if (current()) attempt.ready = it },
                                onLoading = { if (current()) attempt.waiting = it },
                                onCredential = { values ->
                                    if (current() && attempt.requested && attempt.error == null &&
                                        attempt.review == null) {
                                        attempt.ready = false
                                        if (accepts()) onCredentials(values)
                                        else attempt.error = "验证已中断，请重新打开官网。"
                                    }
                                },
                                onError = { message ->
                                    if (current() && attempt.review == null && !busy) {
                                        attempt.error = message
                                        attempt.ready = false
                                    }
                                },
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }
                    MotionButton({
                        if (accepts() && current() && attempt.ready && !attempt.waiting) attempt.requested = true
                    }, enabled = attempt.ready && !attempt.waiting && !attempt.requested, modifier = Modifier.fillMaxWidth()) {
                        Text("验证账号")
                    }
                }
            }
        }
    }
}

internal class NovelWenkuShelfVisit {
    val viewport = NovelCloudViewport()
    val result = mutableStateOf(emptyList<NovelBook>())
    val refreshed = mutableStateOf(0L)
    val error = mutableStateOf<WenkuIssue?>(null)
    val deadline = mutableStateOf<Long?>(null)
}

@Composable
internal fun NovelWenkuShelfSheet(
    accounts: NovelWebsiteAccounts, owner: WenkuOwner?, visit: NovelWenkuShelfVisit, active: Boolean,
    onOpen: (NovelBook) -> Unit, onDismiss: () -> Unit,
) {
    val state by accounts.wenku8State.collectAsState()
    val routes by DownloadRoutingStore.get(LocalMangaContext.current).state.collectAsState()
    val matches = remember(owner, routes, state) { owner != null && state.canUse && accounts.current(owner) }
    var retired by remember(owner) { mutableStateOf(false) }
    val valid = matches && !retired
    var books by visit.result
    var fetched by visit.refreshed
    var failure by visit.error
    var retryAt by visit.deadline
    var retry by remember(owner, visit) { mutableIntStateOf(0) }
    var completed by remember(owner, visit) { mutableIntStateOf(if (fetched > 0L || failure != null) 0 else -1) }
    var busy by remember(owner, visit) { mutableStateOf(completed < 0) }
    val waiting = rememberNovelRetryTime(retryAt)
    val viewport = visit.viewport
    val query = viewport.query
    LaunchedEffect(owner, valid, retry, active, visit) {
        if (!valid || owner == null) {
            retired = true
            books = emptyList()
            viewport.query = ""
            busy = false
            return@LaunchedEffect
        }
        if (!active || completed == retry) return@LaunchedEffect
        val request = retry
        busy = true
        failure = null
        retryAt = null
        val response = novelReadResult { accounts.wenku8Shelf(owner) }
        ensureActive()
        if (request != retry) return@LaunchedEffect
        if (!accounts.current(owner)) {
            retired = true
            return@LaunchedEffect
        }
        completed = request
        response.onSuccess {
            books = it
            fetched = wallTimeMillis()
        }.onFailure {
            failure = it.wenkuIssue()
            retryAt = (it as? WenkuFailure)?.retryAt
        }
        busy = false
    }
    val term = query.trim()
    val filtered = rememberReadingMatches(books, remember(term) { readingTerms(term) }, keepPrevious = false) {
        it.searchFields("")
    }
    val results = rememberCloudList(viewport)
    MotionBottomSheet(onDismissRequest = onDismiss, desktopWidth = 680.dp) { dismiss ->
        val accepts = LocalMotionSheetAcceptsCallbacks.current
        val focus = rememberNovelReturnFocus(viewport.focus, active && valid, filtered != null) { target ->
            if (filtered != null && results.layoutInfo.visibleItemsInfo.none { it.key == target }) {
                val index = filtered.indexOfFirst { it.collectionRowKey() == target }
                if (index >= 0) results.scrollToItem(index)
            }
        }
        fun owns() = active && accepts() && valid && owner != null && accounts.current(owner)
        val refresh: () -> Unit = { if (!busy && waiting == null && owns()) { busy = true; retry++ } }
        val summary = when {
            !valid -> ""
            waiting != null -> "$waiting 后可重试"
            fetched == 0L -> state.profile?.displayName.orEmpty()
            else -> "${books.size} 本 · 上次读取 " + formatInstantMillis(fetched, "MM-dd HH:mm")
        }
        Column(Modifier.fillMaxWidth().heightIn(max = LocalMangaWindow.current.panelHeight).imePadding()
            .padding(horizontal = 18.dp, vertical = 10.dp)) {
            NovelPanelHeading("轻小说文库书架", summary, busy, if (valid && waiting == null) refresh else null, dismiss)
            when {
                !valid -> NovelCollectionEmpty(if (state.status == WenkuStatus.EXPIRED) "需要重新登录" else "账号或线路已变化",
                    "请返回来源账号重新打开书架。本机阅读记录未更改。", "返回来源账号", dismiss)
                fetched == 0L && busy -> QuietLoading("正在读取文库书架")
                failure != null && books.isEmpty() -> NovelCollectionEmpty("未能读取文库书架", failure!!.message,
                    "重试".takeIf { waiting == null }, refresh)
                books.isEmpty() -> NovelCollectionEmpty("源站书架为空", "可在文库官网添加收藏。")
                else -> {
                    failure?.let { issue ->
                        Text(issue.message + " 下方保留上次读取的书架。", Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                            color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                    if (books.size > 5 || query.isNotEmpty()) CatalogueKeywordField(query,
                        { if (owns()) viewport.query = it }, "查找已加载的书名或作者", active)
                    if (filtered == null) QuietLoading("正在查找书架")
                    else LazyColumn(Modifier.weight(1f, fill = false).fillMaxWidth(), state = results) {
                        if (filtered.isEmpty()) item {
                            MotionTextButton({ viewport.query = "" }) { Text("没有匹配作品，清除查找") }
                        }
                        items(filtered, key = { it.collectionRowKey() }) { book ->
                            val key = book.collectionRowKey()
                            NovelCloudBookRow(book, "", term, focus.modifier(key), active && visibleNovelRow(results, key)) {
                                if (owns() && books.any { it === book }) {
                                    focus.launch(key)
                                    onOpen(book)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun NovelSourceAccountsSheet(
    accounts: NovelWebsiteAccounts, onOpenWenkuShelf: ((WenkuOwner) -> Unit)?, onDismiss: () -> Unit,
) {
    val context = LocalMangaContext.current
    val scope = rememberCoroutineScope()
    val state by accounts.wenku8State.collectAsState()
    val routes by DownloadRoutingStore.get(context).state.collectAsState()
    val owner = remember(accounts, routes, state.generation) {
        WenkuOwner(state.generation, DownloadRoutingStore.sourceRevision(NovelWebsiteAccounts.WENKU_ROUTE_ID))
    }
    val system = remember(routes) {
        runCatching {
            DownloadRoutingStore.activeSourceSnapshot(NovelWebsiteAccounts.WENKU_ROUTE_ID).mode == DownloadRouteMode.SYSTEM
        }.getOrDefault(false)
    }
    val supported = wenkuWebsiteLoginSupported()
    var browser by remember(accounts) { mutableStateOf<WenkuLogin?>(null) }
    var notice by remember(accounts, state.generation, state.attention) { mutableStateOf<String?>(null) }
    var pending by remember(accounts) { mutableStateOf<Job?>(null) }
    var saving by remember(accounts) { mutableStateOf(false) }
    val attempt = browser
    fun closeBrowser() {
        if (browser !== attempt) return
        pending?.cancel()
        pending = null
        browser = null
        saving = false
    }
    LaunchedEffect(owner, attempt, saving) {
        if (attempt != null && !saving && attempt.owner != owner) {
            closeBrowser()
            notice = "登录或线路已变化，请重新打开官网。"
        }
    }
    if (attempt != null) {
        WenkuLoginPanel(attempt, state.profile, pending != null, saving,
            current = { browser === attempt && accounts.current(attempt.owner) },
            onCredentials = { credentials ->
                if (browser === attempt && pending == null && accounts.current(attempt.owner)) {
                    pending = scope.launch {
                        val reviewed = novelReadResult { accounts.reviewWenku8(credentials, attempt.owner) }
                        if (browser !== attempt) return@launch
                        pending = null
                        reviewed.onSuccess { attempt.review = it }.onFailure { attempt.error = it.wenkuIssue().message }
                    }
                }
            },
            onConfirm = { review ->
                if (browser === attempt && pending == null && attempt.review === review && accounts.current(attempt.owner)) {
                    saving = true
                    pending = scope.launch {
                        val result = novelResult { review.save() }
                        if (browser !== attempt) return@launch
                        pending = null
                        saving = false
                        attempt.review = null
                        if (result.isSuccess) {
                            browser = null
                            notice = "文库登录已保存在本机。"
                        } else attempt.error = result.exceptionOrNull()?.wenkuIssue()?.message
                    }
                }
            },
            onRetry = {
                if (browser === attempt && pending == null && accounts.current(attempt.owner)) browser = WenkuLogin(owner)
            }, onClose = ::closeBrowser)
        return
    }
    var confirm by remember(owner) { mutableStateOf(false) }
    val busy = pending != null
    val snapshot = state
    MotionBottomSheet(onDismissRequest = onDismiss, desktopWidth = 540.dp) { dismiss ->
        val accepts = LocalMotionSheetAcceptsCallbacks.current
        val colors = MaterialTheme.colorScheme
        val profile = snapshot.profile
        val unreadable = snapshot.status == WenkuStatus.STORAGE
        val loginHere = supported && system
        fun runAction(operation: suspend () -> String) {
            if (!accepts() || browser != null || pending != null || !accounts.current(owner)) return
            notice = null
            pending = scope.launch {
                val result = novelResult { operation() }
                pending = null
                confirm = false
                if (accepts()) notice = result.getOrElse { it.wenkuIssue().message }
            }
        }
        val login: () -> Unit = {
            if (accepts() && pending == null && browser == null && accounts.current(owner)) {
                notice = null
                if (loginHere) browser = WenkuLogin(owner)
                else openPlatformUrl(context, NovelWebsiteAccounts.WENKU_LOGIN_URL)
            }
        }
        Column(Modifier.fillMaxWidth().heightIn(max = LocalMangaWindow.current.panelHeight)
            .padding(horizontal = 18.dp, vertical = 10.dp)) {
            NovelPanelHeading("轻小说站点", onClose = dismiss)
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Column(Modifier.fillMaxWidth().background(colors.surfaceContainerLow, RoundedCornerShape(18.dp))
                    .padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(Icons.Outlined.AccountCircle, null, Modifier.size(28.dp), tint = colors.primary)
                        Column(Modifier.weight(1f)) {
                            Text("轻小说文库", style = MaterialTheme.typography.titleMedium)
                            if (profile != null) Text(profile.displayName, maxLines = 2, overflow = TextOverflow.Ellipsis,
                                color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                        }
                        if (busy) MotionBusyIndicator(Modifier.size(18.dp))
                        else Text(snapshot.statusLabel, style = MaterialTheme.typography.labelLarge,
                            color = if (snapshot.attention) colors.error else colors.primary)
                    }
                    Text(snapshot.detail, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                    if (snapshot.verifiedAt > 0 && snapshot.canUse) {
                        Text("上次验证 · " + formatInstantMillis(snapshot.verifiedAt, "MM-dd HH:mm"),
                            color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
                    }
                    if (!system) Text("文库登录和账号书架仅使用系统线路。切换线路后可在应用中连接。",
                        style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    else if (!supported) Text("当前设备仅可打开官网，浏览器登录不会连接到应用。",
                        style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    notice?.takeIf { it !in snapshot.detail }?.let { message ->
                        Text(message, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                            color = colors.onSurface, style = MaterialTheme.typography.bodySmall)
                    }
                    if (confirm) {
                        Text("仅移除本机文库登录信息。源站收藏、本机书架、下载与阅读记录都会保留。",
                            style = MaterialTheme.typography.bodyMedium)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            MotionTextButton({ confirm = false }, enabled = !busy) { Text("取消") }
                            MotionTextButton({ runAction {
                                accounts.disconnectWenku8(snapshot.generation)
                                "已解除本机连接。"
                            } }, enabled = !busy) { Text("确认解除", color = colors.error) }
                        }
                    } else {
                        val shelf = onOpenWenkuShelf?.takeIf { snapshot.canUse && system }
                        val verify: () -> Unit = { runAction {
                            accounts.verifyWenku8(owner)
                            "已核对原账号。"
                        } }
                        val primary: () -> Unit = when {
                            unreadable -> ({ runAction { accounts.rereadWenku8(snapshot.generation); "已重新读取本机登录。" } })
                            shelf != null -> ({ if (accepts() && pending == null && accounts.current(owner)) shelf(owner) })
                            snapshot.canUse && system -> verify
                            else -> login
                        }
                        MotionButton(primary, Modifier.fillMaxWidth().heightIn(min = 46.dp), enabled = !busy) {
                            Text(when {
                                unreadable -> "重新读取本机登录"
                                shelf != null -> "查看源站书架"
                                snapshot.canUse && system -> "验证当前登录"
                                !loginHere -> "在浏览器打开官网"
                                snapshot.status == WenkuStatus.EXPIRED -> "重新登录"
                                else -> "前往官网登录"
                            })
                        }
                        if (profile != null || unreadable) Row(Modifier.fillMaxWidth()) {
                            if (shelf != null) MotionTextButton(verify, Modifier.weight(1f), enabled = !busy) { Text("验证登录") }
                            if (snapshot.canUse && system) MotionTextButton(login, Modifier.weight(1f), enabled = !busy) {
                                Text(if (supported) "更换账号" else "打开官网")
                            }
                            MotionTextButton({ if (accepts()) confirm = true }, Modifier.weight(1f), enabled = !busy) {
                                Text("解除连接")
                            }
                        }
                    }
                }
                NovelToolRow(Icons.Outlined.OpenInNew, "轻之文库", "在浏览器中查看官网订阅", external = true) {
                    if (accepts()) openPlatformUrl(context, NovelWebsiteAccounts.LINOVEL_LOGIN_URL)
                }
                NovelToolRow(Icons.Outlined.OpenInNew, "SF 轻小说", "在浏览器中查看已购章节", external = true) {
                    if (accepts()) openPlatformUrl(context, NovelWebsiteAccounts.SF_LOGIN_URL)
                }
            }
        }
    }
}
