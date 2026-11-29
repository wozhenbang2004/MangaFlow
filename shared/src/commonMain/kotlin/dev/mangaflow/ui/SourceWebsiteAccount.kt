package dev.mangaflow.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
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
import dev.mangaflow.data.SourceException
import dev.mangaflow.data.UnifiedMangaRepository
import dev.mangaflow.data.sources.BodySourceInfo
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
import kotlinx.coroutines.Job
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

    fun close() {
        attempt = null
        verification?.cancel()
        verification = null
    }

    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) close()
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer); close() }
    }
    LaunchedEffect(active, systemRoute, routeRevision) {
        if (!active || !systemRoute || attempt?.let { it.routeRevision != routeRevision } == true) close()
    }

    fun begin(url: String, registering: Boolean) {
        if (!enabled || !active || !currentSystemRoute(source.id) || !website.allows(url) ||
            repository.reviewedProfileBrowserAccount(source) != account) return
        notice = null
        attempt = SourceWebsiteAttempt(url, DownloadRoutingStore.sourceRevision(source.id), registering)
    }

    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        MotionButton(onClick = { begin(account.loginUrl, false) }, enabled = enabled && systemRoute) {
            Text("应用内登录")
        }
        website.registrationUrl(account)?.let { url ->
            MotionTextButton(onClick = { begin(url, true) }, enabled = enabled && systemRoute) { Text("注册") }
        }
    }
    if (!systemRoute) Text("应用内官网使用系统网络。当前来源已选专用路由，可继续在下方验证账号凭据。",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    notice?.let { feedback ->
        Text(feedback.message, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.bodySmall,
            color = if (feedback.kind == PreferenceNoticeKind.ERROR) MaterialTheme.colorScheme.error
                else MaterialTheme.colorScheme.onSurfaceVariant)
    }
    val current = attempt ?: return
    key(current) {
        var connectRequest by remember { mutableIntStateOf(0) }
        var retry by remember { mutableIntStateOf(0) }
        var ready by remember { mutableStateOf(false) }
        var loading by remember { mutableStateOf(true) }
        var verifying by remember { mutableStateOf(false) }
        var browserOpen by remember { mutableStateOf(true) }
        var error by remember { mutableStateOf<String?>(null) }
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
                if (verifying) SourceAccountLoading("正在通过来源验证登录…")
                else if (loading) SourceAccountLoading("正在连接官网…")
                else if (error == null) Text(
                    if (current.registering && website == ReviewedSourceWebsite.EHENTAI)
                        "在官方论坛选择注册。登录完成后，点击下方的连接按钮。"
                    else "在官网完成登录后，点击下方的连接按钮。",
                    style = MaterialTheme.typography.bodySmall)
                error?.let { message ->
                    Text(message, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }

                Box(Modifier.fillMaxWidth().weight(1f)) {
                    if (browserOpen && !verifying) key(retry) {
                        NativeSourceWebsiteLogin(website, current.url, connectRequest,
                            onReady = { if (attempt === current) ready = it },
                            onLoading = { if (attempt === current) loading = it },
                            onCredential = { values ->
                                if (attempt === current && !verifying) {
                                    ready = false
                                    verifying = true
                                    browserOpen = false
                                    verification = scope.launch {
                                        try {
                                            val verified = repository.sourceWebsiteLogin(source, account, current.routeRevision, values)
                                            if (attempt === current) {
                                                attempt = null
                                                notice = PreferenceNotice("站点已验证登录。", PreferenceNoticeKind.DONE)
                                                onAccountChanged(verified)
                                            }
                                        } catch (cancel: CancellationException) { throw cancel }
                                        catch (failure: Exception) {
                                            if (attempt === current) {
                                                error = (failure as? SourceException)?.httpStatus?.let { status ->
                                                    "站点返回 HTTP $status，未确认登录。"
                                                } ?: "登录未通过来源验证，请重新登录后重试。"
                                                verifying = false
                                            }
                                        } finally {
                                            if (attempt === current) {
                                                if (verifying) error = "登录会话已变化，请重新打开官网。"
                                                verifying = false
                                                verification = null
                                            }
                                        }
                                    }
                                }
                            },
                            onError = { if (attempt === current) { ready = false; loading = false; error = it } },
                            modifier = Modifier.fillMaxSize())
                    }
                }

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    if (error != null && !verifying) MotionTextButton(onClick = {
                        error = null; ready = false; loading = true; browserOpen = true; connectRequest = 0; retry++
                    }) { Text("重新打开官网") }
                    MotionButton(onClick = { connectRequest++ }, enabled = ready && !verifying) { Text("验证并连接") }
                }
            }
        }
    }
}

private fun currentSystemRoute(sourceId: String): Boolean =
    runCatching { DownloadRoutingStore.activeSourceSnapshot(sourceId).mode == DownloadRouteMode.SYSTEM }.getOrDefault(false)
