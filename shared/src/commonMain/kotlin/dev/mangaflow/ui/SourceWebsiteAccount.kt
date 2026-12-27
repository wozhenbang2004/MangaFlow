package dev.mangaflow.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.mangaflow.data.UnifiedMangaRepository
import dev.mangaflow.data.sources.BodySourceInfo
import dev.mangaflow.data.sources.SourceAccountCleanupException
import dev.mangaflow.data.sources.SourceAccountState
import dev.mangaflow.data.sources.SourceBrowserAccount
import dev.mangaflow.net.DownloadRouteMode
import dev.mangaflow.net.DownloadRoutingStore
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.ui.motion.MotionBottomSheet
import dev.mangaflow.ui.motion.MotionButton
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.platform.NativeSourceWebsiteLogin
import dev.mangaflow.ui.platform.ReviewedSourceWebsite
import dev.mangaflow.ui.platform.reviewedWebsite
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

private class SourceWebsiteAttempt(val url: String, val routeRevision: String, val registering: Boolean)

@Composable
internal fun SourceWebsiteAccount(
    source: BodySourceInfo,
    account: SourceBrowserAccount,
    repository: UnifiedMangaRepository,
    enabled: Boolean,
    active: Boolean = true,
    onAccountChanged: (SourceAccountState) -> Unit,
) {
    val website = account.reviewedWebsite() ?: return
    key(source.id, source.revision, account) {
        SourceWebsiteAccountContent(source, account, website, repository, enabled, active, onAccountChanged)
    }
}

@Composable
private fun SourceWebsiteAccountContent(
    source: BodySourceInfo,
    account: SourceBrowserAccount,
    website: ReviewedSourceWebsite,
    repository: UnifiedMangaRepository,
    enabled: Boolean,
    active: Boolean,
    onAccountChanged: (SourceAccountState) -> Unit,
) {
    val context = LocalMangaContext.current
    val routes by DownloadRoutingStore.get(context).state.collectAsState()
    val routeRevision = remember(routes, source.id) { DownloadRoutingStore.sourceRevision(source.id) }
    val systemRoute = remember(routes, source.id) { currentSystemRoute(source.id) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    var attempt by remember { mutableStateOf<SourceWebsiteAttempt?>(null) }
    var verification by remember { mutableStateOf<Job?>(null) }
    var notice by remember { mutableStateOf<PreferenceNotice?>(null) }

    val available by rememberUpdatedState(active && enabled)
    val publish by rememberUpdatedState(onAccountChanged)

    fun currentWebsite() = available && lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) &&
        currentSystemRoute(source.id) && repository.reviewedProfileBrowserAccount(source) == account

    fun close() {
        val previous = attempt ?: return
        attempt = null
        val pending = verification ?: return
        pending.cancel()
        // A storage commit can have won the race with cancellation. Re-read
        // the source's own receipt before offering another login.
        scope.launch {
            try {
                pending.join()
                if (!currentWebsite() || previous.routeRevision != DownloadRoutingStore.sourceRevision(source.id))
                    return@launch
                val observed = repository.sourceAccountState(source.id)
                if (verification === pending && currentWebsite()) {
                    publish(observed)
                    notice = PreferenceNotice(when {
                        observed.signedIn -> "操作已结束，当前账号显示已登录。"
                        observed.hasCredentials -> "操作已结束，本机凭据仍待验证。"
                        else -> "已取消登录。"
                    }, PreferenceNoticeKind.INFO)
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) {
                notice = PreferenceNotice("登录已结束，请在来源设置中核对账号状态。", PreferenceNoticeKind.INFO)
            } finally {
                if (verification === pending) verification = null
            }
        }
    }

    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP && attempt != null) {
                close()
                notice = PreferenceNotice("已关闭临时登录窗口，请重新登录。", PreferenceNoticeKind.INFO)
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            attempt = null
            verification?.cancel()
            verification = null
        }
    }
    LaunchedEffect(active, enabled, systemRoute, routeRevision) {
        val current = attempt ?: return@LaunchedEffect
        if (!active || !enabled || !systemRoute || current.routeRevision != routeRevision) {
            close()
            notice = PreferenceNotice("来源或线路已变化，请重新登录。", PreferenceNoticeKind.INFO)
        }
    }

    fun begin(url: String, registering: Boolean) {
        if (verification != null) return
        if (!currentWebsite() || !website.allows(url)) {
            close()
            notice = PreferenceNotice("当前登录入口已变化，请重新打开来源设置。", PreferenceNoticeKind.ERROR)
            return
        }
        notice = null
        attempt = SourceWebsiteAttempt(url, DownloadRoutingStore.sourceRevision(source.id), registering)
    }

    val canBegin = enabled && active && systemRoute && verification == null
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        MotionButton(onClick = { begin(account.loginUrl, false) }, enabled = canBegin) {
            Text("应用内登录")
        }
        website.registrationUrl(account)?.let { url ->
            MotionTextButton(onClick = { begin(url, true) }, enabled = canBegin) { Text("注册") }
        }
    }
    if (!systemRoute) Text("应用内官网使用系统网络。当前来源已选专用路由，可继续在下方验证账号凭据。",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (attempt == null && verification != null) SourceAccountLoading("正在核对当前账号状态…")
    else if (notice != null) SelectionContainer { PreferenceOperationFeedback(notice) }
    val current = attempt ?: return
    key(current) {
        var connectRequest by remember { mutableIntStateOf(0) }
        var ready by remember { mutableStateOf(false) }
        var loading by remember { mutableStateOf(true) }
        var verifying by remember { mutableStateOf(false) }
        var error by remember { mutableStateOf<String?>(null) }
        fun accepts() = attempt === current && currentWebsite() &&
            DownloadRoutingStore.sourceRevision(source.id) == current.routeRevision

        fun verify(values: List<String>) {
            if (attempt !== current || error != null || verifying || connectRequest == 0) return
            if (!accepts()) {
                error = "登录窗口或来源已变化，请重新打开官网。"
                return
            }
            ready = false
            verifying = true
            val operation = scope.launch(start = CoroutineStart.LAZY) {
                try {
                    val verified = repository.sourceWebsiteLogin(source, account, current.routeRevision, values)
                    if (accepts()) {
                        verification = null
                        attempt = null
                        notice = PreferenceNotice("站点已验证登录。", PreferenceNoticeKind.DONE)
                        publish(verified)
                    }
                } catch (failure: Exception) {
                    currentCoroutineContext().ensureActive()
                    if (accepts()) {
                        val message = sourceAuthorizationFailure(source.id, failure, credentials = true)
                        if (failure is SourceAccountCleanupException) {
                            val receipt = try { repository.sourceAccountState(source.id) }
                                catch (cancelled: CancellationException) { throw cancelled }
                                catch (_: Exception) { null }
                            if (accepts() && receipt != null) {
                                verification = null
                                attempt = null
                                notice = PreferenceNotice(message, PreferenceNoticeKind.INFO)
                                publish(receipt)
                            }
                        }
                        if (attempt === current) error = message
                    }
                } finally {
                    if (attempt === current) {
                        if (error == null) error = "登录会话已变化，请重新打开官网。"
                        verifying = false
                        verification = null
                    }
                }
            }
            verification = operation
            operation.start()
        }

        LaunchedEffect(connectRequest, verifying, error) {
            if (connectRequest > 0 && !verifying && error == null) {
                delay(30_000L)
                if (attempt === current && !verifying) error = "登录状态未能确认，请重新打开官网。"
            }
        }
        MotionBottomSheet(onDismissRequest = ::close, desktopWidth = 860.dp,
            containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 1f)) { _ ->
            Column(Modifier.fillMaxWidth().height(LocalMangaWindow.current.height.coerceAtMost(670.dp)).padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        PreferenceHeading(if (current.registering) "注册 " + source.name else "登录 " + source.name)
                        Text(website.host, style = MaterialTheme.typography.bodySmall)
                    }
                    MotionTextButton(onClick = ::close) { Text(if (verifying) "取消" else "关闭") }
                }
                val problem = error
                val connecting = connectRequest > 0
                when {
                    problem != null -> Unit
                    verifying -> SourceAccountLoading("正在通过来源验证登录…")
                    connecting -> SourceAccountLoading("正在关闭临时登录窗口…")
                    loading -> SourceAccountLoading("正在连接官网…")
                    else -> Text(when {
                        ready -> "官网已提供登录凭据。确认连接后，应用会交给此来源验证。"
                        current.registering && website == ReviewedSourceWebsite.EHENTAI ->
                            "请在官方论坛选择注册，完成登录后再连接。"
                        else -> "请先在官网完成登录，收到登录凭据后即可连接。"
                    }, style = MaterialTheme.typography.bodySmall)
                }
                Box(Modifier.fillMaxWidth().weight(1f)) {
                    if (problem != null) {
                        Column(Modifier.align(Alignment.Center).padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("本次连接已结束", style = MaterialTheme.typography.titleMedium)
                            SelectionContainer {
                                Text(problem, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                            }
                        }
                    } else if (!verifying) {
                        NativeSourceWebsiteLogin(website, current.url, connectRequest,
                            onReady = { if (attempt === current && connectRequest == 0) ready = it },
                            onLoading = { if (attempt === current) loading = it },
                            onCredential = ::verify,
                            onError = { if (attempt === current && !verifying) error = it },
                            modifier = Modifier.fillMaxSize())
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    if (problem != null) {
                        if (current.registering) MotionTextButton(onClick = { begin(account.loginUrl, false) },
                            enabled = canBegin) { Text("改为登录") }
                        MotionButton(onClick = { begin(current.url, current.registering) }, enabled = canBegin) {
                            Text("重新打开官网")
                        }
                    } else if (!verifying) {
                        MotionButton(onClick = {
                            if (!accepts()) error = "来源或登录线路已变化，请重新打开官网。"
                            else if (ready && !loading && connectRequest == 0) {
                                ready = false
                                connectRequest++
                            }
                        }, enabled = canBegin && ready && !loading && !connecting) { Text("验证并连接") }
                    }
                }
            }
        }
    }
}

private fun currentSystemRoute(sourceId: String): Boolean =
    runCatching { DownloadRoutingStore.activeSourceSnapshot(sourceId).mode == DownloadRouteMode.SYSTEM }.getOrDefault(false)
