package dev.mangaflow.galgame

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import dev.mangaflow.ui.RecoveryHint
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import dev.mangaflow.ui.ActionMenuEntry
import dev.mangaflow.ui.LocalMangaWindow
import dev.mangaflow.ui.ManagementResultFilter
import dev.mangaflow.ui.SearchProviderLine
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.platform.PlatformNotices

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GalSourceCenter(
    catalogue: GalCatalogControls,
    results: GalCatalogResults,
    queryText: String,
    account: TouchGalAccount,
    ownsPage: () -> Boolean,
    onToggle: (GalSource, Boolean) -> Unit,
    onDownloads: () -> Unit,
    onTool: (GalDiscoveryTool) -> Unit,
    onDismiss: () -> Unit,
) {
    val openWebsite = LocalGalWebsiteOpener.current
    val range = catalogue.range
    val source = range.provider
    val searching = catalogue.searching
    val drafting = searching && queryText.isEmpty()
    val enabledSources = range.enabled
    val sourceList = results.providers
    val feeds = results.feeds
    val pending = results.pending
    val failed = results.failed
    val failedCount = failed.size
    val retainedCount = results.retainedCount
    val retryCount = results.retryCount
    val unsupported = range.sources.size - sourceList.size
    val chooseScope = catalogue.onChoose
    fun retryDiscover(option: GalSource? = null, failuresOnly: Boolean = false) = results.retry(option, failuresOnly)
    var touchGalSettings by rememberSaveable { mutableStateOf(false) }
    @Composable
    fun Authorization() {
        GalTouchGalSettings(account = account, ownsPage = { touchGalSettings && ownsPage() })
    }
    GalPanel(if (searching) "本次搜索来源" else "目录来源", onDismiss,
        maximumWidth = if (platformKind == PlatformKind.DESKTOP) 590.dp else 620.dp) {
        var categoryName by rememberSaveable { mutableStateOf(range.kind?.name) }
        val category = GalSourceKind.entries.firstOrNull { it.name == categoryName }
        val issuesOnly = categoryName == "issues"
        // Keep a failed row in place during a retry, even if another provider finishes first.
        val issueRows = sourceList.filter { feeds[it]?.error != null }
        val issueWithAccount = account.needsAttention && GalSource.TOUCHGAL !in issueRows
        val issueCount = issueRows.size + if (issueWithAccount) 1 else 0
        val sections = remember { GalSource.entries.groupBy(GalSource::kind) }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            GalSourceChoice("全部来源", "已启用 ${enabledSources.size} / ${GalSource.entries.size}", range.all, enabled = true, modifier = Modifier.weight(1f)) {
                chooseScope("all")
                onDismiss()
            }
            MotionIconButton(onClick = onDownloads, tooltip = "下载记录") {
                Icon(Icons.Outlined.Download, contentDescription = "下载记录", modifier = Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            GalChoiceMenu("更多浏览工具", overflowGlyph = 18.dp) {
                if (!drafting && feeds.keys.any(results::bulkEligible)) add(ActionMenuEntry("刷新可用来源",
                    enabled = pending.isEmpty() && !results.offline, icon = Icons.Outlined.Refresh) { retryDiscover() })
                add(ActionMenuEntry("鲲站筛选", icon = Icons.Outlined.Tune) { onTool(GalDiscoveryTool.KUNGAL_BROWSER) })
                add(ActionMenuEntry("发行日历", icon = Icons.Outlined.CalendarMonth) { onTool(GalDiscoveryTool.CALENDAR) })
                add(ActionMenuEntry("NextMoe 榜单", icon = Icons.Outlined.Leaderboard) { onTool(GalDiscoveryTool.NEXTMOE_RANKINGS) })
            }
        }
        if (!drafting && range.sources.isNotEmpty()) {
            val summary = listOfNotNull(
                range.title,
                "已读取 ${sourceList.size - pending.size - failedCount} / ${sourceList.size}".takeIf { sourceList.isNotEmpty() },
                "${results.slow.size} 个响应较慢".takeIf { results.slow.isNotEmpty() },
                "${results.paused.size} 个暂缓请求".takeIf { results.paused.isNotEmpty() },
                "${results.deferredCount} 个待读取".takeIf { results.deferredCount > 0 },
                "${failedCount - results.deferredCount} 个异常".takeIf { failedCount > results.deferredCount },
                "$retainedCount 个保留上次结果".takeIf { retainedCount > 0 },
                (if (queryText.isEmpty()) "$unsupported 个仅供搜索" else "$unsupported 个需调整关键词")
                    .takeIf { unsupported > 0 },
            ).joinToString(" · ")
            RecoveryHint(active = results.connectionIssue)
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
                itemVerticalAlignment = Alignment.CenterVertically) {
                Text(summary, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (retryCount > 0 && !results.offline) MotionTextButton(onClick = { retryDiscover(failuresOnly = true) }) {
                    Text(if (results.deferredCount > 0) "重新读取 $retryCount 个来源" else "重试 $retryCount 个失败来源")
                }
                if (results.connectionIssue) MotionTextButton(onClick = {
                    if (ownsPage()) { catalogue.onLocalGames(); onDismiss() }
                }) {
                    Text("查看本机游戏")
                }
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            ManagementResultFilter("全部类型", categoryName == null, true) { categoryName = null }
            if (issuesOnly || issueCount > 0) {
                ManagementResultFilter(if (results.deferredCount > 0) "待处理 · $issueCount" else "异常 · $issueCount",
                    issuesOnly, true) { categoryName = "issues" }
            }
            GalSourceKind.entries.forEach { kind ->
                ManagementResultFilter(kind.title, category == kind, true) { categoryName = kind.name }
            }
        }
        if (issuesOnly) {
            if (issueCount == 0) {
                Text(if (pending.isEmpty()) "当前范围已无异常来源。" else "其余来源仍在读取。",
                    style = MaterialTheme.typography.bodySmall)
            }
            if (issueWithAccount) {
                SearchProviderLine("TouchGal", account.status, account.detail,
                    onRetry = { touchGalSettings = !touchGalSettings },
                    actionLabel = if (touchGalSettings) "收起" else if (account.rejected || !account.configured) "授权设置" else "详情") {
                    Icon(Icons.Outlined.Lock, null, Modifier.size(17.dp), tint = MaterialTheme.colorScheme.error)
                }
                if (touchGalSettings) Authorization()
            }
            for (provider in issueRows) key(provider) {
                val result = feeds.getValue(provider)
                val authorize = result.needsAuthorization && provider == GalSource.TOUCHGAL
                val status = when {
                    provider in pending -> "重试中…"
                    authorize -> account.status
                    provider in results.paused -> "等待重试"
                    result.accessDenied -> "访问受限"
                    result.games.isNotEmpty() -> "保留 ${result.games.size} 部"
                    result.deferred -> "待读取"
                    else -> "读取失败"
                }
                SearchProviderLine(provider.title, status, result.error,
                    onRetry = if (provider in pending || !authorize && (results.offline || provider in results.paused)) null else ({
                        if (authorize) touchGalSettings = !touchGalSettings else retryDiscover(provider)
                    }), actionLabel = if (authorize) (if (touchGalSettings) "收起" else "授权") else "重试") {
                    Icon(if (authorize) Icons.Outlined.Lock else Icons.Outlined.Language, null,
                        Modifier.size(17.dp), tint = MaterialTheme.colorScheme.error)
                }
                if (authorize && touchGalSettings) Authorization()
            }
            return@GalPanel
        }
        category?.let { kind ->
            val count = enabledSources.count { it.kind == kind }
            GalSourceChoice("仅看${kind.title}", "已启用 $count 个来源", range.kind == kind, count > 0, Modifier.fillMaxWidth()) {
                chooseScope(kind.name)
                onDismiss()
            }
        }
        for (kind in GalSourceKind.entries) {
            if (category != null && category != kind) continue
            val options = sections[kind].orEmpty()
            if (category == null) Text("${kind.title} · ${options.count { it in enabledSources }} / ${options.size}",
                Modifier.padding(start = 10.dp, top = 8.dp).semantics { heading() },
                color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelLarge)
            for (option in options) key(option) {
                val enabled = option in enabledSources
                val result = feeds[option]
                val status = when {
                    option == GalSource.TOUCHGAL && (!account.configured || account.rejected) -> account.status
                    !enabled -> "已停用"
                    option in results.slow -> if (result?.games.isNullOrEmpty()) "响应较慢，仍在读取" else "刷新较慢 · 保留上次结果"
                    option in pending -> if (result?.games.isNullOrEmpty()) "读取中" else "正在刷新 · 保留上次结果"
                    option in results.paused && result?.error == null -> results.paused[option]?.label
                    result?.deferred == true && result.games.isEmpty() -> "待读取"
                    result?.deferred == true -> "保留 ${result.games.size} 部 · 待更新"
                    result?.error != null -> if (result.games.isEmpty()) result.error
                        else "${result.error} 已保留 ${result.games.size} 部。"
                    result != null && result.games.isEmpty() -> if (queryText.isEmpty()) "目录暂无条目" else "未匹配"
                    result != null && option.localCatalogue(queryText) ->
                        "预置 · ${result.games.size} 部"
                    result != null && results.offline -> "缓存 · ${result.games.size} 部"
                    result != null -> "${result.games.size} 部"
                    option == GalSource.TOUCHGAL -> "${account.status} · 搜索 3 至 100 字"
                    !drafting && option in range.sources -> option.queryHint(queryText)
                    else -> null
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    GalSourceChoice(option.title, status, source == option && enabled, enabled = enabled, modifier = Modifier.weight(1f),
                        alignStatus = result?.error == null && status.orEmpty().length <= 10,
                        problem = option in failed && result?.deferred != true ||
                            option == GalSource.TOUCHGAL && account.needsAttention) {
                        chooseScope(option.name)
                        onDismiss()
                    }
                    if (option == GalSource.TOUCHGAL && (result?.needsAuthorization == true || !account.configured || account.rejected)) {
                        val action = if (touchGalSettings) "收起授权设置" else "TouchGal 授权设置"
                        MotionIconButton(onClick = { touchGalSettings = !touchGalSettings }, tooltip = action) {
                            Icon(Icons.Outlined.Lock, action, Modifier.size(18.dp))
                        }
                    } else if (option in failed && enabled && !results.offline && option !in results.paused) {
                        MotionIconButton(onClick = { retryDiscover(option) }, tooltip = "重试${option.title}") {
                            Icon(Icons.Outlined.Refresh, "重试${option.title}", Modifier.size(18.dp),
                                tint = MaterialTheme.colorScheme.error)
                        }
                    }
                    GalChoiceMenu("${option.title} 操作", overflowGlyph = 18.dp) {
                        if (result != null && result.error == null && !results.offline && results.bulkEligible(option) && option != GalSource.AUTHOR &&
                            !(option == GalSource.GALZY && queryText.isEmpty())) {
                            add(ActionMenuEntry("仅刷新此来源", icon = Icons.Outlined.Refresh) { retryDiscover(option) })
                        }
                        add(ActionMenuEntry("打开站点", icon = Icons.Outlined.Language) {
                            if (!openWebsite(option.home, option.title)) PlatformNotices.show("无法打开来源网站。")
                        })
                        if (option == GalSource.TOUCHGAL) {
                            add(ActionMenuEntry("授权设置", icon = Icons.Outlined.Lock) { touchGalSettings = !touchGalSettings })
                        }
                        if (option != GalSource.TOUCHGAL || account.configured && !account.rejected) {
                            add(ActionMenuEntry(if (enabled) "停用" else "启用",
                                icon = if (enabled) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility) {
                                onToggle(option, enabled)
                            })
                        }
                    }
                }
                if (option == GalSource.TOUCHGAL && touchGalSettings) Authorization()
            }
        }
    }
}

@Composable
internal fun GalSourceChoice(title: String, status: String?, checked: Boolean, enabled: Boolean, modifier: Modifier,
    alignStatus: Boolean = false, problem: Boolean = false, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val window = LocalMangaWindow.current
    val statusInk = if (problem) colors.error else colors.onSurfaceVariant
    val inline = alignStatus && platformKind == PlatformKind.DESKTOP && window.width >= 420.dp * window.fontScale.coerceAtLeast(1f)
    MotionTextButton(onClick = onClick, enabled = enabled, modifier = modifier.heightIn(min = 48.dp)
        .semantics { selected = checked }
        .then(if (checked) Modifier.background(colors.primary.copy(alpha = .09f), RoundedCornerShape(14.dp)) else Modifier),
        shape = RoundedCornerShape(14.dp),
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, color = when {
                !enabled -> colors.onSurfaceVariant
                checked -> colors.primary
                else -> colors.onSurface
            })
            if (!inline && status != null) Text(status, style = MaterialTheme.typography.bodySmall, color = statusInk)
        }
        if (inline && status != null) Text(status, textAlign = TextAlign.End,
            style = MaterialTheme.typography.bodySmall, color = statusInk)
        if (checked || inline) Box(Modifier.width(23.dp), contentAlignment = Alignment.CenterEnd) {
            if (checked) Icon(Icons.Outlined.Check, contentDescription = null, modifier = Modifier.size(17.dp), tint = colors.primary)
        }
    }
}
