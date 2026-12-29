package dev.mangaflow.anime.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.chrisbanes.haze.HazeState
import dev.mangaflow.anime.AnimeController
import dev.mangaflow.anime.AnimeController.CatalogueCheckpoint
import dev.mangaflow.anime.AnimeScreenState
import dev.mangaflow.anime.AnimeDiscoveryFormat
import dev.mangaflow.anime.AnimeDiscoveryItem
import dev.mangaflow.anime.AnimeDiscoveryProvider
import dev.mangaflow.anime.AnimeSearchGroup
import dev.mangaflow.anime.AnimeSourceTitle
import dev.mangaflow.anime.AnimeSourceResult
import dev.mangaflow.anime.AnimeSubject
import dev.mangaflow.anime.AnimeWatchProgress
import dev.mangaflow.anime.AnimeUnifiedSearchState
import dev.mangaflow.anime.canLoadMoreSearch
import dev.mangaflow.anime.cloud.IndexState
import dev.mangaflow.anime.cloud.ShareHint
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.openPlatformUrl
import dev.mangaflow.platform.platformKind
import dev.mangaflow.ui.platform.copyText
import dev.mangaflow.ui.DesktopContextMenuArea
import dev.mangaflow.ui.DesktopMenuAction
import dev.mangaflow.ui.CompactGlobalSearchRow
import dev.mangaflow.ui.CompactSearchWorkLayout
import dev.mangaflow.ui.CollectionTabs
import dev.mangaflow.ui.MediaSearchDraft
import dev.mangaflow.ui.SearchProviderLine
import dev.mangaflow.ui.catalogueRowFeedback
import dev.mangaflow.ui.searchMatchText
import dev.mangaflow.ui.rememberSearchReceipt
import dev.mangaflow.ui.searchReceipt
import dev.mangaflow.ui.RecoveryHint
import dev.mangaflow.ui.motion.LocalMotionEnabled
import dev.mangaflow.ui.motion.LocalTouchExplorationEnabled
import dev.mangaflow.ui.motion.MangaMotion
import dev.mangaflow.ui.motion.rememberDelayedBusy
import dev.mangaflow.ui.motion.BottomPullLoadIndicator
import dev.mangaflow.ui.motion.BottomPullLoadState
import dev.mangaflow.ui.motion.MotionBottomSheet
import dev.mangaflow.ui.motion.MotionBusyIndicator
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.motion.MotionTabs
import dev.mangaflow.ui.motion.MotionTabTreatment
import dev.mangaflow.ui.motion.motionPress
import dev.mangaflow.ui.motion.rememberSceneArrival
import dev.mangaflow.ui.motion.sceneArrival

private val AnimeSourceResult.searchPending: Boolean
    get() = queued || loading || loadingMore || page == 0 && error == null

private val AnimeUnifiedSearchState.pendingCount: Int
    get() = sources.count { it.searchPending } + if (index.loading || index.page == 0 && index.error == null) 1 else 0

private val AnimeUnifiedSearchState.failureCount: Int
    get() = sources.count { !it.searchPending && it.error != null } + if (!index.loading && index.error != null) 1 else 0

internal val AnimeUnifiedSearchState.canPageSearch: Boolean
    get() = index.canLoadMore || sources.any { it.canLoadMoreSearch }

internal val AnimeUnifiedSearchState.searchLoadingFirst: Boolean
    get() = index.loading && index.page == 0 || sources.any { it.loading }

internal val AnimeUnifiedSearchState.searchLoadingMore: Boolean
    get() = index.loading && index.page > 0 || sources.any { it.loadingMore }

/** Local hints are submitted as plain queries. No source is queried or selected by typing a hint. */
@Composable
internal fun AnimeSearchDraft(
    term: String, recents: List<String>, discovery: List<AnimeDiscoveryItem>, matchingReference: Boolean,
    active: Boolean, onSubmit: (String) -> Unit, onClear: () -> Unit,
    onRemove: ((String) -> Unit)? = null,
) {
    val suggestions = remember(term, recents, discovery, matchingReference) {
        if (matchingReference) emptyList() else {
            val seen = if (term.isEmpty()) recents.mapTo(mutableSetOf()) { it.lowercase() } else emptySet()
            val recent = if (term.isEmpty()) emptySequence() else recents.asSequence().filter { it.contains(term, true) }
            val visible = discovery.asSequence().take(80).filter { item ->
                term.isEmpty() || item.title.contains(term, true) || item.aliases.any { it.contains(term, true) }
            }.map { it.title }
            (recent + visible).filter { it.isNotBlank() && !it.equals(term, true) && it.lowercase() !in seen }
                .distinctBy { it.lowercase() }.take(if (term.isEmpty()) 5 else 4).toList()
        }
    }
    MediaSearchDraft(
        term = term, recents = if (matchingReference) emptyList() else recents,
        suggestions = suggestions,
        hint = if (matchingReference) "输入作品名，在资料目录中核对。" else "输入番剧名或别名。",
        discoverLabel = "从发现页找番", clearLabel = "清除番剧搜索记录",
        active = active, onSubmit = onSubmit, onClear = onClear,
        onRemove = if (matchingReference) null else onRemove,
    )
}

/** Shares can be opened even if no catalogue has matched. No automatic episode binding here. */
@Composable
private fun SearchShareResults(result: IndexState, active: Boolean, backdrop: HazeState, retry: () -> Unit,
    quickActions: Boolean, showLead: Boolean) {
    val rows = remember(result.rows) { result.rows.filter { it.website != null } }
    var showing by remember { mutableStateOf(false) }
    val status = remember(result) { result.cloudStatus() }
    // Always two text lines. Late links, errors, and copy receipts must never
    // push the first catalogue card away from a pending click.
    val context = LocalMangaContext.current
    val colors = MaterialTheme.colorScheme
    val lead = rows.firstOrNull()
    val site = lead?.website
    var receipt by remember(site?.identity, site?.code, result.busy) { mutableStateOf<String?>(null) }
    LaunchedEffect(receipt) {
        if (receipt != null) {
            kotlinx.coroutines.delay(2_500L)
            receipt = null
        }
    }
    val input = remember { MutableInteractionSource() }
    val delayed = rememberDelayedBusy(active && result.busy)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).heightIn(min = 52.dp).clip(RoundedCornerShape(10.dp))
            .clickable(interactionSource = input, indication = null, role = Role.Button, enabled = active,
                onClickLabel = "查看网盘资源和查找详情") { showing = true }
            .motionPress(input, active, pressedScale = .985f).padding(horizontal = 8.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(Icons.Outlined.Cloud, null, Modifier.size(17.dp), tint = colors.onSurfaceVariant)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(if (site == null) "网盘资源" else "网盘资源 · ${site.provider}",
                    style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(receipt ?: status, Modifier.semantics { if (receipt != null) liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    color = if (result.error != null && receipt == null) colors.error else colors.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Icon(Icons.Outlined.ChevronRight, null, Modifier.size(16.dp), tint = colors.onSurfaceVariant)
        }
        // A partial match needs its title visible before leaving for an external website.
        if (quickActions && !showLead && site != null && lead?.partialTitle == false) key(site.identity, site.code) {
            if (site.code.isNotEmpty()) MotionIconButton(onClick = {
                receipt = if (copyText(context, "网盘提取码", site.code)) "提取码已复制" else "未能复制提取码"
            }, enabled = active, modifier = Modifier.size(48.dp), tooltip = "复制首条分享的提取码") {
                Icon(Icons.Outlined.ContentCopy, "复制首条分享的提取码", Modifier.size(17.dp))
            }
            val open = "在${site.provider}打开首条分享"
            MotionIconButton(onClick = {
                receipt = if (openPlatformUrl(context, site.url)) null else "无法打开官方网盘"
            }, enabled = active, modifier = Modifier.size(48.dp), tooltip = open) {
                Icon(Icons.Outlined.OpenInNew, open, Modifier.size(17.dp))
            }
        }
        if (result.busy) Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
            if (delayed) MotionBusyIndicator(Modifier.size(16.dp), strokeWidth = 1.5.dp)
        } else MotionIconButton(retry, enabled = active, modifier = Modifier.size(48.dp), tooltip = "重新查找网盘资源") {
            Icon(Icons.Outlined.Refresh, "重新查找网盘资源", Modifier.size(18.dp))
        }
    }
    if (showLead && lead != null) key(site?.identity) { SearchShareRow(lead, active) }
    if (!showing) return
    MotionBottomSheet(onDismissRequest = { showing = false }, backdrop = backdrop, desktopWidth = 800.dp) { dismiss ->
        val clock = rememberSceneArrival(Unit, active)
        val resultsClock = rememberSceneArrival(Unit, active && rows.isNotEmpty())
        val list = androidx.compose.foundation.lazy.rememberLazyListState()
        val providers = remember(rows) { rows.mapNotNull { it.website?.provider }.distinct().sorted() }
        var filter by remember { mutableStateOf<String?>(null) }
        val provider = filter?.takeIf { it in providers }
        val visible = remember(rows, provider) {
            if (provider == null) rows else rows.filter { it.website?.provider == provider }
        }
        CloudResultHeading("网盘资源", status, clock, dismiss, refresh = retry, busy = result.busy, active = active)
        if (providers.size > 1) AnimeChoiceStrip(listOf("全部") + providers,
            provider?.let { providers.indexOf(it) + 1 } ?: 0, { index ->
                filter = providers.getOrNull(index - 1)
                list.requestScrollToItem(0)
            }, Modifier.sceneArrival(resultsClock, 1).padding(horizontal = 12.dp, vertical = 4.dp), active = active)
        AnimeScrollableList(Modifier.fillMaxWidth().heightIn(max = 540.dp), state = list,
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 16.dp)) {
            result.error?.let { issue ->
                item(key = "lookup-error") { CloudSearchIssue(issue, retry, enabled = active && !result.busy) }
            }
            if (visible.isEmpty() && result.error == null) item(key = "empty") {
                AnimeQuietLabel(if (result.busy) "找到资源后会陆续显示" else "试试用原名或别名搜索",
                    Modifier.padding(horizontal = 8.dp, vertical = 12.dp))
            }
            items(visible.size, key = { i ->
                "share-" + dev.mangaflow.anime.sources.animeHash(visible[i].website?.identity ?: "share-$i")
            }) { index ->
                SearchShareRow(visible[index], active, Modifier.sceneArrival(resultsClock, 2 + index.coerceAtMost(3)),
                    single = visible.size == 1)
            }
        }
    }
}

@Composable
private fun SearchShareRow(hint: ShareHint, active: Boolean, modifier: Modifier = Modifier, single: Boolean = false) {
    val site = hint.website ?: return
    val context = LocalMangaContext.current
    var message by remember(site.identity, site.code) { mutableStateOf<String?>(null) }
    Column(modifier.fillMaxWidth()) {
        CloudShareRow(hint, site, fallback = "查看分享", action = "在官方网盘打开", active = active, external = true,
            single = single, trailing = if (site.code.isNotEmpty()) ({
                MotionTextButton({
                    message = if (copyText(context, "网盘提取码", site.code)) "提取码已复制" else "未能复制提取码"
                }, enabled = active, contentPadding = PaddingValues(horizontal = 8.dp)) { Text("复制提取码") }
            }) else null) {
            message = if (openPlatformUrl(context, site.url)) null else "无法打开官方网盘"
        }
        message?.let {
            AnimeQuietLabel(it, Modifier.padding(horizontal = 8.dp).semantics { liveRegion = LiveRegionMode.Polite })
        }
    }
}

/** Keep the slot measured. While fading, draw the last reply count without stale semantics. */
@Composable
private fun AnimeSearchReceiptTrack(
    returned: Int, total: Int, failed: Int, tracking: Boolean, motion: Boolean, distinguishQueries: Boolean,
) {
    val range = if (tracking) Modifier.semantics {
        contentDescription = if (distinguishQueries) {
            val scope = if (total > 1) "番剧资料和播放片源" else "番剧资料"
            "已结束 $returned 项查询，共 $total 项，含$scope，其中 $failed 项需重试"
        } else "已完成 $returned 个来源，共 $total 个，其中 $failed 个需重试"
        progressBarRangeInfo = ProgressBarRangeInfo(returned.toFloat(), 0f..total.toFloat())
    } else Modifier
    val fraction = returned.toFloat() / total
    Box(Modifier.fillMaxWidth().height(3.dp)) {
        if (motion) {
            AnimatedVisibility(visible = tracking, enter = fadeIn(tween(MangaMotion.Quick)),
                exit = fadeOut(tween(MangaMotion.Enter, easing = MangaMotion.ExitEasing))) {
                AnimeProgressTrack(fraction, range)
            }
        } else if (tracking) AnimeProgressTrack(fraction, range)
    }
}

/** Invalidate visible checkpoints together. Do not scan the library per result or
 * subscribe every poster to byte-by-byte updates from the download queue. */
internal class AnimeSearchHistory(private val controller: AnimeController, private val epoch: Long) {
    fun checkpoint(id: String, version: AnimeSourceTitle?) = controller.catalogueCheckpoint(id, epoch, version)
}

@Composable
internal fun rememberAnimeSearchHistory(
    controller: AnimeController, state: AnimeScreenState, enabled: Boolean,
): AnimeSearchHistory? {
    if (!enabled || state.libraryReadUnavailable || state.library.isEmpty()) return null
    val hasOffline = remember(state.library) { state.library.any { it.resume?.localDownloadId != null } }
    val files = if (hasOffline) controller.downloads.playable.collectAsStateWithLifecycle().value else null
    return remember(controller, state.libraryRestoreEpoch, state.library, state.dismissedResume,
        state.episodeProgress, state.sourceExtensions, files) {
        AnimeSearchHistory(controller, state.libraryRestoreEpoch)
    }
}

private fun CatalogueCheckpoint.caption(): String {
    val local = row.localDownloadId != null
    val episode = animeWatchedEpisodeName(entry, row)
    if (issue != null) return "$issue · $episode" +
        if (row.completed || row.positionMs <= 0L) "" else " · ${animeTime(row.positionMs)}"
    if (next != null) return (if (local) "离线下一集" else "下一集") + " · " + animeEpisodeLabel(next)
    val action = when {
        row.completed -> if (local) "离线重看" else "重看"
        local -> "离线续看"
        else -> "续看"
    }
    return "$action · $episode" + if (row.completed) "" else " · ${animeTime(row.positionMs)}"
}

internal fun LazyListScope.animeSearchResults(
    search: AnimeUnifiedSearchState, controller: AnimeController, matchingReference: Boolean, active: Boolean,
    artwork: AnimeArtworkViewport,
    onOpenGroup: (AnimeSearchGroup) -> Unit, workActions: AnimeWorkActions,
    onShowSources: () -> Unit, pull: BottomPullLoadState, twoColumns: Boolean = false,
    shares: IndexState?, onRetryShares: () -> Unit, backdrop: HazeState,
    history: AnimeSearchHistory?, onResume: (AnimeSearchGroup, CatalogueCheckpoint, AnimeSourceTitle?) -> Unit,
    onBrowseVersions: ((AnimeSearchGroup) -> Unit)? = null,
    focusTarget: Pair<State<String?>, FocusRequester>? = null,
) {
    val groups = search.groups
    val providerNames = search.sources.associate { it.providerId to it.name }
    // Results can already be opened while other providers are queued, checking or retrying.
    // Count finished requests separately from matched works and failed requests.
    val total = search.sources.size + 1
    val pending = search.pendingCount
    val failureCount = search.failureCount
    val returned = total - pending
    val cached = search.index.fromCache || search.sources.any { it.fromSearchCache }
    val loading = pending > 0 || search.grouping
    val distinguishQueries = !matchingReference && !search.indexOnly
    item(key = "search-overview", contentType = "anime-search-overview") {
        val colors = MaterialTheme.colorScheme
        val owner = Triple(search.query, search.catalogProvider, search.indexOnly)
        val motion = active && LocalMotionEnabled.current && !LocalTouchExplorationEnabled.current
        val showSpinner = key(owner) { rememberDelayedBusy(active && loading) }
        val receipt = rememberSearchReceipt(owner,
            if (!loading) groups.size to failureCount else null, active)
        val label = when {
            groups.isNotEmpty() && (loading || failureCount > 0) -> "已显示 ${groups.size} 部"
            groups.isNotEmpty() -> "找到 ${groups.size} 部"
            search.grouping && pending == 0 -> "正在整理结果"
            loading -> "正在找番"
            failureCount > 0 -> "搜索未完成"
            else -> "搜索结果"
        }
        val queryCount = if (distinguishQueries) "查询 $returned/$total" else "来源 $returned/$total"
        val progress = when {
            pending > 0 && failureCount > 0 -> "$returned/$total · $failureCount 项失败"
            pending > 0 && search.searchLoadingMore -> "加载更多"
            pending > 0 -> queryCount
            failureCount > 0 -> if (distinguishQueries) "$failureCount 项查询可重试" else "$failureCount 个来源需重试"
            cached -> "来源 · 含缓存"
            else -> if (distinguishQueries) "$total 项查询" else "$total 个来源"
        }
        BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
            val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
            // Late responses must not add a line and move the first result under a finger.
            val compact = maxWidth < 60.dp + 276.dp * scale
            val headline = when {
                !compact -> label
                groups.isNotEmpty() -> "${groups.size} 部"
                search.grouping && pending == 0 -> "整理中"
                loading -> "查找中"
                failureCount > 0 -> "未完成"
                else -> "搜索结果"
            }
            val action = when {
                !compact -> progress
                failureCount > 0 -> "$failureCount 项失败"
                pending > 0 -> "$returned/$total"
                cached -> "含缓存"
                distinguishQueries -> "$total 项查询"
                else -> "$total 个来源"
            }
            Column(Modifier.fillMaxWidth()) {
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    // Keep the title anchored when the last source finishes or grouping takes over.
                    Box(Modifier.size(44.dp).searchReceipt(receipt), contentAlignment = Alignment.Center) {
                        when {
                            failureCount > 0 -> {
                                val retryLabel = "重试 $failureCount 项失败查询"
                                MotionIconButton(onClick = { if (active) controller.retrySearch(search) },
                                    enabled = active, modifier = Modifier.size(44.dp), tooltip = retryLabel) {
                                    Icon(Icons.Outlined.Refresh, retryLabel, Modifier.size(20.dp), colors.error)
                                }
                            }
                            showSpinner -> MotionBusyIndicator(Modifier.size(14.dp), colors.onSurfaceVariant, 1.5.dp)
                            loading -> Icon(Icons.Outlined.Search, null, Modifier.size(16.dp), colors.onSurfaceVariant)
                            else -> Icon(Icons.Outlined.Check, null, Modifier.size(16.dp), colors.primary)
                        }
                    }
                    Text(headline, Modifier.weight(1f).wrapContentWidth(Alignment.Start).searchReceipt(receipt).semantics {
                        heading()
                        if (compact) contentDescription = label
                        if (!loading) liveRegion = LiveRegionMode.Polite
                    }, style = (if (compact) MaterialTheme.typography.titleSmall else MaterialTheme.typography.titleMedium)
                        .copy(fontFeatureSettings = "tnum"), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                        MotionTextButton(onClick = onShowSources, enabled = active,
                            modifier = Modifier.widthIn(max = 164.dp * scale).fillMaxWidth().heightIn(min = 48.dp).semantics {
                                contentDescription = "查看搜索来源，已结束 $returned 项查询，共 $total 项，$failureCount 项需重试" +
                                    if (cached) "，含缓存" else ""
                            },
                            colors = ButtonDefaults.textButtonColors(contentColor = when {
                                failureCount > 0 -> colors.error
                                pending > 0 -> colors.primary
                                else -> colors.onSurfaceVariant
                            }),
                            contentPadding = PaddingValues(horizontal = 4.dp)) {
                            Text(action, Modifier.weight(1f, fill = false),
                                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Icon(Icons.Outlined.ChevronRight, null, Modifier.size(16.dp))
                        }
                    }
                }
                key(owner) {
                    AnimeSearchReceiptTrack(returned, total, failureCount, pending > 0 && !search.searchLoadingMore, motion,
                        distinguishQueries)
                }
            }
        }
    }
    if (shares != null) item(key = "cloud-search") {
        key(search.query) {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val room = maxWidth >= 144.dp + 156.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
                Column(Modifier.fillMaxWidth()) {
                    SearchShareResults(shares, active, backdrop, onRetryShares, quickActions = room,
                        showLead = groups.isEmpty() && !loading && failureCount == 0 && !search.canPageSearch)
                }
            }
        }
    }
    val noShares = shares?.busy != true && shares?.rows.isNullOrEmpty() && shares?.error == null
    if (groups.isEmpty() && !loading && (failureCount > 0 || noShares)) item(key = "search-status") {
        when {
            failureCount > 0 -> AnimeMessage(if (failureCount == total) "番剧查询未完成" else "部分查询未完成",
                if (total == 1) search.index.error else "可在搜索来源中查看原因。重试只会请求失败项。",
                action = if (search.index.restartRequired && total == 1) "从首页查找" else "重试",
                icon = Icons.Outlined.ErrorOutline, onAction = { if (active) controller.retrySearch(search) })
            search.canPageSearch -> AnimeMessage("当前结果没有匹配", icon = Icons.Outlined.Search)
            search.index.fromCache -> AnimeMessage("缓存中未找到匹配的番剧", "可重新查询最新目录。", action = "重新查询",
                icon = Icons.Outlined.Search, onAction = {
                    if (active) controller.retrySearchIndex(search)
                })
            else -> AnimeMessage(if (matchingReference) "未找到对应番剧" else "没有匹配的番剧",
                if (matchingReference) "已保留所选来源。试试原名或别名。" else "试试原名、别名或更短的关键词。",
                icon = Icons.Outlined.Search)
        }
    }
    val result: @Composable (AnimeSearchGroup, Boolean) -> Unit = work@{ group, loadArtwork ->
        val canonical = group.subject
        val subject = remember(group, controller) { animeSearchDisplaySubject(group, controller) } ?: return@work
        val managed = canonical?.takeIf { active && !matchingReference }
        val ratings: (@Composable () -> Unit)? = if (matchingReference || canonical == null) null else
            ({ AnimeSubjectRatings(canonical, enabled = active && loadArtwork) })
        val original = remember(canonical, subject.title, search.query) {
            val matched = canonical?.aliases?.firstOrNull { alias ->
                alias.contains(search.query, ignoreCase = true) && !alias.equals(subject.title, ignoreCase = true)
            }?.takeUnless { subject.title.contains(search.query, ignoreCase = true) }
            matched?.let { "别名 · $it" }
                ?: canonical?.originalTitle?.takeIf { it.isNotBlank() && !it.equals(subject.title, ignoreCase = true) }
        }
        val facts = remember(subject.year, subject.format, subject.episodeCount, canonical?.tags) {
            (listOfNotNull(subject.year?.toString(), when (subject.format) {
                AnimeDiscoveryFormat.MOVIE -> "电影"
                AnimeDiscoveryFormat.SPECIAL -> "特别篇"
                AnimeDiscoveryFormat.SHORT -> "短片"
                else -> null
            }, subject.episodeCount?.takeIf { it > 0 && subject.format != AnimeDiscoveryFormat.MOVIE }?.let { "$it 集" }) +
                canonical?.tags.orEmpty().asSequence().map(String::trim).filter(String::isNotBlank).distinct().take(2).toList())
                .joinToString(" · ")
        }
        val versions = controller.currentVideoCandidates(group.sources)
        // A grouped native card with multiple editions has no single history owner.
        // Each exact native version will show its own checkpoint in the picker.
        val native = if (canonical == null) versions.singleOrNull() else null
        val checkpoint = remember(history, subject.id, native) {
            if (canonical == null && native == null) null else history?.checkpoint(subject.id, native)
        }
        val label = remember(checkpoint) { checkpoint?.caption() }
        val play: (() -> Unit)? = if (checkpoint != null && checkpoint.issue == null)
            ({ onResume(group, checkpoint, native) }) else null
        // Borrow artwork, never a source's subject ID or playback identity. An extension
        // may have changed or disappeared since the search result was first published.
        val posters = remember(canonical, versions) {
            buildList<AnimeCover> {
                addCover(canonical)
                for (hit in versions) {
                    if (size >= 3) break
                    addCover(hit.coverUrl, hit.sourceId)
                }
            }
        }
        val sources = remember(versions, providerNames) {
            versions.mapNotNull { hit -> providerNames[hit.sourceId]?.let { hit.sourceId to it } }.distinctBy { it.first }
        }
        val choose: (() -> Unit)? = if (onBrowseVersions == null || versions.isEmpty()) null else ({ onBrowseVersions(group) })
        val target = if (focusTarget == null) Modifier else {
            val preferred by remember(focusTarget.first, group.key) {
                derivedStateOf(structuralEqualityPolicy<Boolean>()) { focusTarget.first.value == group.key }
            }
            if (preferred) Modifier.focusRequester(focusTarget.second) else Modifier
        }
        val commands: List<DesktopMenuAction> = if (!active || platformKind != PlatformKind.DESKTOP) emptyList() else buildList {
            if (play != null && label != null) add(DesktopMenuAction(label, icon = Icons.Filled.PlayArrow, onClick = play))
            if (managed != null) addAll(workActions.desktopMenu(managed))
            if (choose != null) add(DesktopMenuAction("查看 ${versions.size} 个版本", icon = Icons.Outlined.Public, onClick = choose))
        }
        DesktopContextMenuArea(commands, backdrop) {
            AnimeSearchWorkRow(subject, facts, original, sources, active, { onOpenGroup(group) },
                if (matchingReference) "选择这部番剧" else if (canonical == null && versions.size > 1) "选择番剧版本" else "查看番剧详情",
                if (managed != null) ({ workActions.showSheet(managed) }) else choose, ratings, showSourceNames = twoColumns,
                longClickLabel = if (managed != null) "番剧操作" else "选择番剧版本",
                posters = posters, loadArtwork = loadArtwork, resumeProgress = checkpoint?.row,
                versionCount = versions.size, catalogueResult = true,
                resumeLabel = label, onResume = play,
                versionStatus = when {
                    choose != null || onBrowseVersions == null || !distinguishQueries || search.sources.isEmpty() -> null
                    loading -> "正在匹配播放版本"
                    failureCount > 0 -> "部分来源未响应"
                    else -> "当前来源未匹配到版本"
                }, matchedQuery = search.query,
                modifier = target,
                onVersions = choose)
        }
    }
    if (twoColumns) {
        items((groups.size + 1) / 2, key = { row -> groups[row * 2].key }, contentType = { "anime-result-pair" }) { row ->
            // The lazy list exposes a single key for the pair, even on an odd last row.
            val loadArtwork = artwork.shows(groups[row * 2].key)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                for (index in row * 2..row * 2 + 1) {
                    val group = groups.getOrNull(index)
                    if (group == null) Spacer(Modifier.weight(1f)) else key(group.key) {
                        Box(Modifier.weight(1f)) { result(group, loadArtwork) }
                    }
                }
            }
        }
    } else items(groups, key = { it.key }, contentType = { "anime-search-result" }) { result(it, artwork.shows(it.key)) }
    if (search.canPageSearch || search.searchLoadingMore || groups.isNotEmpty() && failureCount > 0) item(key = "search-more") {
        Box(Modifier.fillMaxWidth().heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (failureCount > 0 && groups.isNotEmpty()) MotionTextButton(
                    onClick = { if (active) controller.retrySearch(search) }, enabled = active,
                    modifier = Modifier.heightIn(min = 48.dp), contentPadding = PaddingValues(horizontal = 6.dp)) {
                    Text("重试 $failureCount 项", style = MaterialTheme.typography.labelMedium, maxLines = 1,
                        overflow = TextOverflow.Ellipsis)
                }
                if (search.searchLoadingMore) {
                    MotionBusyIndicator(Modifier.size(14.dp), MaterialTheme.colorScheme.onSurfaceVariant, 1.5.dp)
                    if (!search.canPageSearch) AnimeQuietLabel("正在加载更多")
                }
                if (search.canPageSearch) MotionTextButton(
                    onClick = { if (active) controller.loadMoreCatalog(search) },
                    enabled = active, modifier = Modifier.heightIn(min = 48.dp),
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface)) {
                    Text(if (groups.isEmpty()) "继续查找" else "更多结果", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (pull.progress > 0f && !search.searchLoadingMore) BottomPullLoadIndicator(pull,
                Modifier.align(Alignment.CenterEnd).padding(end = 10.dp).size(26.dp))
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun AnimeSearchWorkRow(
    subject: AnimeSubject, facts: String, original: String?, sources: List<Pair<String, String>>,
    active: Boolean, onOpen: () -> Unit, openLabel: String, onLongClick: (() -> Unit)? = null,
    ratings: (@Composable () -> Unit)? = null,
    showSourceNames: Boolean = false,
    versionCount: Int = 0,
    catalogueResult: Boolean = false,
    resumeLabel: String? = null,
    onResume: (() -> Unit)? = null,
    versionStatus: String? = null,
    matchedQuery: String = "",
    posters: List<AnimeCover>? = null,
    loadArtwork: Boolean = true,
    resumeProgress: AnimeWatchProgress? = null,
    longClickLabel: String = "番剧操作",
    modifier: Modifier = Modifier,
    onVersions: (() -> Unit)? = null,
) {
    val interaction = remember(subject.id) { MutableInteractionSource() }
    val colors = MaterialTheme.colorScheme
    val muted = colors.onSurfaceVariant
    val phone = catalogueResult && platformKind == PlatformKind.ANDROID
    val target = modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).catalogueRowFeedback(interaction)
        .motionPress(interaction, enabled = active, pressedScale = if (catalogueResult) 1f else .985f,
            releaseAccent = !catalogueResult)
        .combinedClickable(enabled = active, interactionSource = interaction, indication = null, role = Role.Button,
            onClickLabel = openLabel, onClick = onOpen, onLongClick = onLongClick,
            onLongClickLabel = longClickLabel.takeIf { onLongClick != null })
        .padding(horizontal = 4.dp, vertical = if (phone) 4.dp else 8.dp)
    val identity: @Composable () -> Unit = {
        Text(searchMatchText(subject.title.ifBlank { subject.originalTitle }, matchedQuery, colors.primary), style = animeWorkTitleStyle(),
            maxLines = 2, overflow = TextOverflow.Ellipsis)
        val showOriginal = !original.isNullOrBlank() && (!phone || facts.isBlank() ||
            matchedQuery.isNotBlank() && original.contains(matchedQuery, ignoreCase = true))
        if (showOriginal && original != null) Text(searchMatchText(original, matchedQuery, colors.primary),
            style = MaterialTheme.typography.bodySmall, color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (facts.isNotBlank() && !(phone && showOriginal)) Text(facts, style = MaterialTheme.typography.labelSmall,
            color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    val details: @Composable () -> Unit = {
        if (!phone || resumeLabel == null) ratings?.invoke()
        if (onResume != null && resumeLabel != null) {
            val play = remember(subject.id) { MutableInteractionSource() }
            Box(Modifier.heightIn(min = 48.dp).clickable(enabled = active, interactionSource = play,
                indication = null, role = Role.Button, onClickLabel = "$resumeLabel · ${subject.title}", onClick = onResume)
                .motionPress(play, active, pressedScale = 1f, releaseAccent = false), contentAlignment = Alignment.CenterStart) {
                Row(Modifier.background(colors.primary.copy(alpha = .09f), RoundedCornerShape(8.dp))
                    .padding(8.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (resumeProgress != null && !resumeProgress.completed && animeWatchFraction(resumeProgress) != null)
                        AnimeWatchProgressMark(resumeProgress, completed = false, modifier = Modifier.clearAndSetSemantics { }, size = 16.dp)
                    else Icon(Icons.Filled.PlayArrow, null, Modifier.size(16.dp), tint = colors.primary)
                    Text(resumeLabel, Modifier.weight(1f, fill = false), maxLines = 2, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                        color = colors.primary)
                }
            }
        } else if (resumeLabel != null) {
            Box(Modifier.heightIn(min = 48.dp), contentAlignment = Alignment.CenterStart) {
                Text(resumeLabel, color = muted, style = MaterialTheme.typography.labelMedium,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
    val versions: @Composable () -> Unit = {
        if (onVersions != null) {
            AnimeSearchVersionTrigger(sources, versionCount, active, onVersions)
        } else if (versionStatus != null) {
            Box(Modifier.heightIn(min = 48.dp).padding(horizontal = 4.dp), contentAlignment = Alignment.CenterStart) {
                Text(versionStatus, style = MaterialTheme.typography.labelMedium, color = muted,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        } else if (sources.isNotEmpty()) Row(Modifier.semantics { contentDescription = "收录来源：" + sources.joinToString("、") { it.second } },
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (showSourceNames) {
                AnimeSourceMark(sources.first().first, sources.first().second, size = 13.dp)
                Text(sources.take(2).joinToString(" · ") { it.second } +
                    if (sources.size > 2) " 等 ${sources.size} 个来源" else "",
                    style = MaterialTheme.typography.labelSmall, color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            } else {
                sources.take(3).forEach { (id, name) -> AnimeSourceMark(id, name, size = 13.dp) }
                if (sources.size == 1) AnimeQuietLabel(sources.single().second)
                else if (sources.size > 3) AnimeQuietLabel("+${sources.size - 3}")
            }
        }
    }
    if (phone) {
        CompactGlobalSearchRow(target, cover = {
            val slot = Modifier.size(54.dp, 81.dp)
            if (posters == null) AnimePoster(subject, slot, loadArtwork = loadArtwork)
            else AnimePoster(posters, subject.title.ifBlank { subject.originalTitle }, slot, loadArtwork = loadArtwork)
        }, identity = identity, sources = versions, continuation = resumeLabel != null,
            trailing = if (ratings != null || resumeLabel != null) details else null)
    } else if (catalogueResult) {
        CompactSearchWorkLayout(target, cover = {
            val slot = if (LocalDensity.current.fontScale <= 1.4f) Modifier.size(72.dp, 108.dp) else Modifier.size(54.dp, 81.dp)
            if (posters == null) AnimePoster(subject, slot, loadArtwork = loadArtwork)
            else AnimePoster(posters, subject.title.ifBlank { subject.originalTitle }, slot, loadArtwork = loadArtwork)
        }, identity = identity, details = details, actions = versions,
            hasContinuation = resumeLabel != null)
    } else {
        // The in-player rail and native version picker only need a small fixed poster.
        Row(target, verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            AnimePoster(subject, Modifier.size(54.dp, 81.dp), loadArtwork = loadArtwork)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                identity()
                details()
                versions()
            }
        }
    }
}

/** A new provider changes the facts within one action. It must not move the next result under a finger. */
@Composable
private fun AnimeSearchVersionTrigger(
    sources: List<Pair<String, String>>, versionCount: Int, active: Boolean, onVersions: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val known = remember(sources) { sources.filter { it.second.isNotBlank() } }
    val first = known.firstOrNull()
    val action = "查看 $versionCount 个版本"
    val description = if (first == null) action else "$action。已识别来源：${known.joinToString("、") { it.second }}"
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val showSource = first != null && maxWidth >= 64.dp + 140.dp * scale
        val narrow = maxWidth < 32.dp + 96.dp * scale
        Row(Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable(enabled = active, interactionSource = interaction, indication = null, role = Role.Button,
                onClickLabel = "选择番剧版本", onClick = onVersions)
            .motionPress(interaction, enabled = active, pressedScale = 1f, releaseAccent = false)
            .semantics(mergeDescendants = true) { contentDescription = description }
            .padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (showSource && first != null) {
                AnimeSourceMark(first.first, first.second, Modifier.clearAndSetSemantics { }, size = 16.dp)
                Text(first.second, Modifier.weight(1f, fill = false).clearAndSetSemantics { },
                    style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (known.size > 1) Text("+${known.size - 1}", Modifier.clearAndSetSemantics { },
                    style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant, maxLines = 1)
            }
            Text(if (narrow) "$versionCount 版" else action,
                (if (showSource) Modifier else Modifier.weight(1f, fill = false)).clearAndSetSemantics { },
                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                color = colors.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Icon(Icons.Outlined.ChevronRight, null, Modifier.size(16.dp), tint = colors.primary)
        }
    }
}

/** Keep whichever artwork the visible work actually owns, including the native request context. */
private fun animeSearchDisplaySubject(group: AnimeSearchGroup, controller: AnimeController): AnimeSubject? {
    group.subject?.let { return it }
    val primary = group.sources.firstOrNull() ?: return null
    return controller.sourceSubject(primary).copy(
        episodeCount = group.sources.mapNotNull { it.episodeCount?.takeIf { count -> count > 0 } }.distinct().singleOrNull(),
    )
}

@Composable
internal fun AnimeSearchProgressSheet(
    search: AnimeUnifiedSearchState, controller: AnimeController, backdrop: HazeState, onDismiss: () -> Unit,
) {
    fun currentSearch(): AnimeUnifiedSearchState? = controller.searchStateFor(
        search.indexOnly && search.catalogProvider == AnimeDiscoveryProvider.BANGUMI
    ).value.takeIf { current ->
        current.query == search.query && current.indexOnly == search.indexOnly && current.catalogProvider == search.catalogProvider
    }
    var filter by remember(search.query, search.indexOnly, search.catalogProvider) { mutableIntStateOf(0) }
    val positions = remember(search.query, search.indexOnly, search.catalogProvider) { List(3) { LazyListState() } }
    val index = search.index
    val pending = search.pendingCount
    val failed = search.failureCount
    val catalogueId = animeDiscoverySourceId(search.catalogProvider)
    // Surface failures at opening, then keep every row in the same order during retries.
    val openingOrder = remember(search.query, search.indexOnly, search.catalogProvider) {
        search.sources.sortedByDescending { !it.searchPending && it.error != null }
            .mapIndexed { position, source -> source.providerId to position }.toMap()
    }
    // A tap in the failures view keeps its row, even after a fast success.
    // Leaving that tab restores a live filter on the next visit.
    var retried by remember(search.query, search.indexOnly, search.catalogProvider, filter) {
        mutableStateOf(emptySet<String>())
    }
    MotionBottomSheet(onDismissRequest = onDismiss, backdrop = backdrop, desktopWidth = 780.dp) { dismiss ->
        AnimeSearchSheetHeading("搜索来源", "「${search.query}」", dismiss) {
            if (failed > 1 && filter != 1) MotionTextButton(onClick = {
                if (currentSearch() != null) {
                    retried = retried + search.sources.filter { it.error != null }.map { it.providerId }
                    if (index.error != null) retried = retried + catalogueId
                    controller.retrySearch(search)
                }
            }, modifier = Modifier.heightIn(min = 48.dp), contentPadding = PaddingValues(horizontal = 6.dp)) {
                Text("重试 $failed 项", style = MaterialTheme.typography.labelMedium, maxLines = 1)
            }
        }
        RecoveryHint(active = failed > 0 && filter != 1)
        AnimePaneLayout(Modifier.fillMaxWidth().heightIn(max = 460.dp), minimumWidth = 600.dp, selectionKey = filter,
            showSidebar = search.sources.isNotEmpty(), compactHeader = {
                if (search.sources.isNotEmpty()) {
                    val showCounts = LocalDensity.current.fontScale <= 1.2f
                    MotionTabs(filter, if (showCounts) listOf("全部", "查找中 $pending", "需重试 $failed")
                        else listOf("全部", "查找中", "需重试"), onSelect = { filter = it },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp), compact = true,
                        controlHeight = 48.dp, treatment = MotionTabTreatment.Soft,
                        foreground = MaterialTheme.colorScheme.primary,
                        indicator = MaterialTheme.colorScheme.primary.copy(alpha = .11f))
                }
            }, sidebar = {
                AnimePaneChoice("全部来源", filter == 0, { filter = 0 }, Icons.Outlined.Public, (search.sources.size + 1).toString())
                AnimePaneChoice("查询中", filter == 1, { filter = 1 }, Icons.Outlined.Schedule, pending.toString())
                AnimePaneChoice("需重试", filter == 2, { filter = 2 }, Icons.Outlined.Refresh, failed.toString())
            }) { wide ->
            val category = if (search.sources.isNotEmpty()) filter else 0
            fun matches(id: String, working: Boolean, error: String?): Boolean = when (category) {
                1 -> working
                2 -> id in retried || error != null && !working
                else -> true
            }
            val showCatalogue = matches(catalogueId, index.loading || index.page == 0 && index.error == null, index.error)
            val sources = search.sources.filter { matches(it.providerId, it.searchPending, it.error) }
                .sortedBy { openingOrder[it.providerId] ?: Int.MAX_VALUE }
            key(category) {
                AnimeScrollableList(Modifier.fillMaxWidth().weight(1f, fill = search.sources.size >= 4), state = positions[category],
                    contentPadding = PaddingValues(start = if (wide) 4.dp else 16.dp, end = 16.dp, bottom = 14.dp)) {
                    if (showCatalogue) {
                        item(key = "catalogue-heading") { AnimeQuietLabel("番剧资料", Modifier.padding(top = 5.dp)) }
                        item(key = "catalogue-progress") {
                            AnimeSearchSourceProgress(catalogueId, animeDiscoveryProviderLabel(search.catalogProvider),
                                index.displayedItems.size, index.page, index.loading, queued = false, error = index.error,
                                cached = index.fromCache, hasMore = index.hasMore, retried = catalogueId in retried,
                                restart = index.restartRequired, failedPage = index.failedPage) {
                                if (currentSearch()?.index === index && index.error != null && !index.loading) {
                                    retried = retried + catalogueId
                                    controller.retrySearchIndex(search)
                                }
                            }
                        }
                    }
                    if (sources.isNotEmpty()) item(key = "source-heading") {
                        AnimeQuietLabel("播放片源", Modifier.padding(top = 9.dp))
                    }
                    items(sources, key = { "source-progress:${it.providerId}" }) { source ->
                        AnimeSearchSourceProgress(source.providerId, source.name, source.items.size, source.page,
                            source.loading || source.loadingMore, source.queued, source.error,
                            cached = source.fromSearchCache, hasMore = source.hasMore,
                            retried = source.providerId in retried, alias = source.retryingAlias) {
                            if (source.error != null && !source.searchPending &&
                                currentSearch()?.sources?.any { it === source } == true) {
                                retried = retried + source.providerId
                                controller.retrySearchProvider(source.providerId)
                            }
                        }
                    }
                    if (!showCatalogue && sources.isEmpty()) item {
                        AnimeMessage(if (category == 1) "当前没有进行中的查询" else "当前没有需要重试的来源",
                            icon = if (category == 1) Icons.Outlined.Schedule else Icons.Outlined.Refresh)
                    }
                }
            }
        }
    }
}

@Composable
private fun AnimeSearchSourceProgress(
    id: String, name: String, count: Int, page: Int, loading: Boolean, queued: Boolean, error: String?,
    cached: Boolean, hasMore: Boolean, retried: Boolean, restart: Boolean = false,
    failedPage: Int? = null, alias: Boolean = false, retry: () -> Unit,
) {
    val next = failedPage?.toLong() ?: (page + 1L)
    val state = when {
        queued -> "等待查询"
        loading && alias -> "查找别名"
        loading && restart -> "从首页查找"
        loading && page > 0 -> "加载第 ${page + 1L} 页"
        loading && cached -> "更新缓存"
        loading && retried -> "重试中"
        loading -> "查询中"
        error != null && restart -> "分页已过期"
        error != null && alias -> "别名查询失败"
        error != null && next > 1L -> "第 $next 页失败"
        error != null && count > 0 -> "未完整返回"
        error != null -> "需重试"
        page == 0 -> "尚未返回"
        count == 0 && hasMore -> "本页无匹配"
        count == 0 -> "暂无匹配"
        retried -> "已恢复"
        hasMore -> "还有更多"
        else -> "已完成"
    }
    val status = buildList {
        add(state)
        if (count > 0) add("$count 条")
        if (cached && !loading) add(if (count == 0) "缓存" else "含缓存")
    }.joinToString(" · ")
    val action = when {
        restart -> "从首页查找"
        alias -> "重查别名"
        else -> "重试"
    }
    val announce = if (retried && !loading) Modifier.semantics { liveRegion = LiveRegionMode.Polite } else Modifier
    val busy = rememberDelayedBusy(loading)
    SearchProviderLine(name, status, error.takeUnless { loading || queued }, modifier = announce,
        onRetry = retry, actionLabel = action) {
        if (busy) MotionBusyIndicator(Modifier.size(15.dp), strokeWidth = 1.5.dp)
        else AnimeSourceMark(id, name, size = 17.dp)
    }
}

@Composable
private fun AnimeSearchSheetHeading(title: String, subtitle: String?, dismiss: () -> Unit,
    action: (@Composable () -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        action?.invoke()
        MotionIconButton(onClick = dismiss, modifier = Modifier.size(48.dp), tooltip = "关闭$title") {
            Icon(Icons.Outlined.Close, "关闭$title", Modifier.size(18.dp))
        }
    }
}

// Lazy lists ask for keys repeatedly during layout. Compute the native identity once
// per encountered version in this sheet, never across new source revisions.
private class AnimeVersionRow(val version: AnimeSourceTitle, controller: AnimeController) {
    val subject by lazy { controller.sourceSubject(version) }
}

@Composable
internal fun AnimeSearchVersionSheet(
    versions: List<AnimeSourceTitle>, controller: AnimeController, sourceName: (String) -> String,
    backdrop: HazeState, onDismiss: () -> Unit, onChoose: (AnimeSourceTitle) -> Unit,
    history: AnimeSearchHistory? = null, onResume: ((AnimeSourceTitle, CatalogueCheckpoint) -> Unit)? = null,
) {
    var selected by remember { mutableStateOf<AnimeSourceTitle?>(null) }
    var continuation by remember { mutableStateOf<CatalogueCheckpoint?>(null) }
    var currentSource by remember { mutableStateOf<String?>(null) }
    val rows = remember(versions, controller) { versions.map { AnimeVersionRow(it, controller) } }
    val groups = remember(rows) { rows.groupBy { it.version.sourceId } }
    val ordinal = remember(groups) {
        buildMap<AnimeVersionRow, String> {
            groups.values.filter { it.size > 1 }.forEach { group ->
                group.forEachIndexed { index, row -> put(row, "目录 ${index + 1}/${group.size}") }
            }
        }
    }
    val activeSource = currentSource?.takeIf(groups::containsKey)
    val versionsScroll = remember { mutableMapOf<String?, LazyListState>() }
    val browseByProvider = groups.size > 1
    MotionBottomSheet(onDismissRequest = {
        val chosen = selected
        val checkpoint = continuation
        selected = null
        continuation = null
        onDismiss()
        if (chosen != null && checkpoint != null) onResume?.invoke(chosen, checkpoint)
        else chosen?.let(onChoose)
    }, containerColor = MaterialTheme.colorScheme.background, backdrop = backdrop, desktopWidth = 824.dp) { dismiss ->
        AnimeSearchSheetHeading("选择版本", "${groups.size} 个来源 · ${versions.size} 个目录", dismiss)
        AnimePaneLayout(Modifier.fillMaxWidth().heightIn(max = 460.dp), showSidebar = groups.size > 1,
            selectionKey = activeSource, compactHeader = {
                if (browseByProvider) {
                    val providers = remember(groups) { listOf<String?>(null) + groups.keys }
                    val labels = providers.map { it?.let(sourceName) ?: "全部" }
                    val counts = remember(groups, versions.size) {
                        providers.map { id -> if (id == null) versions.size else groups[id].orEmpty().size }
                    }
                    key(providers) {
                        CollectionTabs(labels, providers.indexOf(activeSource),
                            { index -> if (selected == null) currentSource = providers[index] },
                            Modifier.fillMaxWidth().padding(horizontal = 12.dp), enabled = selected == null,
                            counts = counts, unit = "个版本")
                    }
                }
            }, sidebar = {
                AnimeScrollableList(Modifier.fillMaxWidth()) {
                    item { AnimePaneChoice("全部版本", activeSource == null, { currentSource = null }, count = versions.size.toString()) }
                    groups.forEach { (id, choices) ->
                        item(key = id) { AnimePaneChoice(sourceName(id), currentSource == id, { currentSource = id }, count = choices.size.toString()) }
                    }
                }
            }) { wide ->
            val scope = activeSource.takeIf { wide || browseByProvider }
            key(scope) {
                val scroll = versionsScroll.getOrPut(scope) { LazyListState() }
                val artwork = rememberDiscoveryArtwork(selected == null, scroll)
                AnimeScrollableList(Modifier.fillMaxWidth().weight(1f, fill = browseByProvider && versions.size >= 4),
                    state = scroll,
                    contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 10.dp)) {
                    if (versions.isEmpty()) item(key = "empty") { AnimeMessage("可用版本已更新，返回搜索重试") }
                    items(if (scope == null) rows else groups[scope].orEmpty(), key = { it.subject.id }) { row ->
                        val version = row.version
                        val subtitle = listOfNotNull(ordinal[row], version.year?.toString(),
                            version.episodeCount?.takeIf { it > 0 }?.let { "$it 集" },
                            version.updateText.takeIf(String::isNotBlank)).joinToString(" · ")
                        val checkpoint = remember(history, row) { history?.checkpoint(row.subject.id, version) }
                        val label = remember(checkpoint) { checkpoint?.caption() }
                        val play: (() -> Unit)? = if (checkpoint != null && checkpoint.issue == null && onResume != null) ({
                            if (selected == null) {
                                selected = version
                                continuation = checkpoint
                                dismiss()
                            }
                        }) else null
                        val open: () -> Unit = { if (selected == null) { selected = version; dismiss() } }
                        val name = sourceName(version.sourceId)
                        val commands: List<DesktopMenuAction> = if (selected != null || platformKind != PlatformKind.DESKTOP) emptyList() else buildList {
                            if (play != null && label != null) add(DesktopMenuAction(label, icon = Icons.Filled.PlayArrow, onClick = play))
                            add(DesktopMenuAction("打开此版本", icon = Icons.Outlined.Public, onClick = open))
                        }
                        DesktopContextMenuArea(commands, backdrop) {
                            AnimeSearchWorkRow(row.subject, subtitle, null,
                                listOf(version.sourceId to name), selected == null, showSourceNames = wide,
                                loadArtwork = artwork.shows(row.subject.id),
                                resumeLabel = label, resumeProgress = checkpoint?.row, onResume = play,
                                onOpen = open, openLabel = "打开$name 的目录")
                        }
                    }
                }
            }
        }
    }
}
