package dev.mangaflow.anime.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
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
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeState
import dev.mangaflow.anime.AnimeController
import dev.mangaflow.anime.AnimeLibraryEntry
import dev.mangaflow.anime.AnimeDiscoveryFormat
import dev.mangaflow.anime.AnimeDiscoveryItem
import dev.mangaflow.anime.AnimeSearchGroup
import dev.mangaflow.anime.AnimeSourceTitle
import dev.mangaflow.anime.AnimeSubject
import dev.mangaflow.anime.AnimeUnifiedSearchState
import dev.mangaflow.anime.canLoadMoreSearch
import dev.mangaflow.anime.cloud.IndexState
import dev.mangaflow.anime.cloud.ShareHint
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.openPlatformUrl
import dev.mangaflow.platform.platformKind
import dev.mangaflow.platform.windowsPlatform
import dev.mangaflow.ui.platform.copyText
import dev.mangaflow.ui.DesktopContextMenuArea
import dev.mangaflow.ui.CompactSearchWorkLayout
import dev.mangaflow.ui.MediaSearchDraft
import dev.mangaflow.ui.SearchProviderLine
import dev.mangaflow.ui.catalogueRowFeedback
import dev.mangaflow.ui.searchMatchText
import dev.mangaflow.ui.rememberSearchReceipt
import dev.mangaflow.ui.searchReceipt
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
private fun SearchShareResults(result: IndexState, active: Boolean, backdrop: HazeState, retry: () -> Unit) {
    val rows = remember(result.rows) { result.rows.filter { it.website != null } }
    var showing by remember { mutableStateOf(false) }
    val status = remember(result) { result.cloudStatus() }
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                AnimePaneChoice("网盘资源", false, { if (active) showing = true }, Icons.Outlined.Cloud,
                    count = if (rows.size > 1) "查看全部" else null, detail = status, enabled = active)
            }
            if (result.busy) Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
                MotionBusyIndicator(Modifier.size(16.dp), strokeWidth = 1.5.dp)
            } else MotionIconButton(retry, enabled = active, modifier = Modifier.size(44.dp), tooltip = "重新查找网盘资源") {
                Icon(Icons.Outlined.Refresh, "重新查找网盘资源", Modifier.size(18.dp))
            }
        }
        // The top lead is actionable without a second tap, even if the catalogue found no work.
        rows.firstOrNull()?.let { lead ->
            key(lead.website?.identity) { SearchShareRow(lead, active) }
        }
        if (rows.size <= 1) result.error?.let { CloudSearchIssue(it, retry, enabled = false) }
    }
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

internal fun LazyListScope.animeSearchResults(
    search: AnimeUnifiedSearchState, controller: AnimeController, matchingReference: Boolean, active: Boolean,
    onOpenGroup: (AnimeSearchGroup) -> Unit, workActions: AnimeWorkActions,
    onShowSources: () -> Unit, pull: BottomPullLoadState, twoColumns: Boolean = false,
    shares: IndexState?, onRetryShares: () -> Unit, backdrop: HazeState,
    history: Map<String, AnimeLibraryEntry>, onResume: (AnimeLibraryEntry) -> Unit,
    onBrowseVersions: ((AnimeSearchGroup) -> Unit)? = null,
    focusTarget: Pair<String, FocusRequester>? = null,
) {
    val groups = search.groups
    val providerNames = search.sources.associate { it.providerId to it.name }
    val splitVersionFacts = !matchingReference && !search.indexOnly &&
        (platformKind == PlatformKind.ANDROID || windowsPlatform)
    // Results can already be opened while other providers are queued, checking or retrying.
    // Count finished requests separately from matched works and failed requests.
    val total = search.sources.size + 1
    val pending = search.sources.count { it.queued || it.loading || it.loadingMore } + if (search.index.loading) 1 else 0
    val failureCount = search.sources.count { it.error != null && !it.queued && !it.loading && !it.loadingMore } +
        if (search.index.error != null && !search.index.loading) 1 else 0
    val returned = search.sources.count { !it.queued && !it.loading && !it.loadingMore && (it.page > 0 || it.error != null) } +
        if (!search.index.loading && (search.index.page > 0 || search.index.error != null)) 1 else 0
    val loading = pending > 0 || search.grouping
    val waiting = returned < total
    val distinguishQueries = splitVersionFacts
    item(key = "search-overview", contentType = "anime-search-overview") {
        val colors = MaterialTheme.colorScheme
        val owner = Triple(search.query, search.catalogProvider, search.indexOnly)
        val motion = active && LocalMotionEnabled.current && !LocalTouchExplorationEnabled.current
        val showSpinner = key(owner) { rememberDelayedBusy(active && loading) }
        val receipt = rememberSearchReceipt(owner,
            if (!loading && !waiting) groups.size to failureCount else null, active)
        val label = when {
            groups.isNotEmpty() && (loading || waiting || failureCount > 0) -> "已显示 ${groups.size} 部"
            groups.isNotEmpty() -> "找到 ${groups.size} 部"
            search.grouping && pending == 0 -> "正在整理结果"
            loading -> "正在找番"
            failureCount > 0 || waiting -> "搜索未完成"
            else -> "搜索结果"
        }
        val queryCount = if (distinguishQueries) "查询 $returned/$total" else "来源 $returned/$total"
        val progress = when {
            pending > 0 && search.searchLoadingMore -> "加载更多"
            pending > 0 -> queryCount
            failureCount > 0 -> if (distinguishQueries) "$failureCount 项查询可重试" else "$failureCount 个来源需重试"
            waiting -> queryCount
            else -> if (distinguishQueries) "$total 项查询" else "$total 个来源"
        }
        BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
            val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
            // Late responses must not add a line and move the first result under a finger.
            val compact = maxWidth < 32.dp + 276.dp * scale
            val headline = when {
                !compact -> label
                groups.isNotEmpty() -> "${groups.size} 部"
                search.grouping && pending == 0 -> "整理中"
                loading -> "查找中"
                failureCount > 0 || waiting -> "未完成"
                else -> "搜索结果"
            }
            val action = when {
                !compact -> progress
                pending > 0 || waiting && failureCount == 0 -> "$returned/$total"
                failureCount > 0 -> "$failureCount 项失败"
                distinguishQueries -> "$total 项查询"
                else -> "$total 个来源"
            }
            Column(Modifier.fillMaxWidth()) {
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    // Keep the title anchored when the last source finishes or grouping takes over.
                    Box(Modifier.size(16.dp).searchReceipt(receipt), contentAlignment = Alignment.Center) {
                        when {
                            showSpinner -> MotionBusyIndicator(Modifier.size(14.dp), colors.onSurfaceVariant, 1.5.dp)
                            loading || waiting -> Icon(Icons.Outlined.Search, null, Modifier.size(16.dp), colors.onSurfaceVariant)
                            failureCount > 0 -> Icon(Icons.Outlined.ErrorOutline, null, Modifier.size(16.dp), colors.error)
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
                                contentDescription = "查看搜索来源，已结束 $returned 项查询，共 $total 项，$failureCount 项需重试"
                            },
                            colors = ButtonDefaults.textButtonColors(contentColor = when {
                                failureCount > 0 && !loading -> colors.error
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
        key(search.query) { SearchShareResults(shares, active, backdrop, onRetryShares) }
    }
    val noShares = shares?.busy != true && shares?.rows.isNullOrEmpty() && shares?.error == null
    if (groups.isEmpty() && !loading && (failureCount > 0 || waiting || noShares)) item(key = "search-status") {
        when {
            failureCount > 0 -> AnimeMessage(if (failureCount == total) "番剧查询未完成" else "部分查询未完成",
                "在搜索来源中查看详情，或重试未完成的查询。", action = "重试",
                icon = Icons.Outlined.ErrorOutline, onAction = { if (active) controller.retrySearch() })
            waiting -> AnimeMessage("暂未取得匹配结果", "还有来源没有返回。", icon = Icons.Outlined.Search)
            search.canPageSearch -> AnimeMessage("当前结果没有匹配", icon = Icons.Outlined.Search)
            else -> AnimeMessage(if (matchingReference) "未找到对应番剧" else "没有匹配的番剧",
                if (matchingReference) "已保留所选来源。试试原名或别名。" else "试试原名、别名或更短的关键词。",
                icon = Icons.Outlined.Search)
        }
    }
    val result: @Composable (AnimeSearchGroup) -> Unit = work@{ group ->
        val canonical = group.subject
        val subject = animeSearchDisplaySubject(group, controller) ?: return@work
        val managed = canonical?.takeIf { active && !matchingReference }
        val ratings: (@Composable () -> Unit)? = if (matchingReference || canonical == null) null else
            ({ AnimeSubjectRatings(canonical, enabled = active) })
        val original = remember(canonical, subject.title, search.query) {
            val matched = canonical?.aliases?.firstOrNull { alias ->
                alias.contains(search.query, ignoreCase = true) && !alias.equals(subject.title, ignoreCase = true)
            }?.takeUnless { subject.title.contains(search.query, ignoreCase = true) }
            matched?.let { "别名 · $it" }
                ?: canonical?.originalTitle?.takeIf { it.isNotBlank() && !it.equals(subject.title, ignoreCase = true) }
        }
        // A grouped source or a cover fallback is not proof of the stored version's identity.
        val entry = canonical?.let { history[it.id] }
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
        val versions = if (onBrowseVersions == null) group.sources else controller.currentVideoCandidates(group.sources)
        val sources = remember(versions, providerNames) {
            versions.mapNotNull { hit -> providerNames[hit.sourceId]?.let { hit.sourceId to it } }.distinctBy { it.first }
        }
        DesktopContextMenuArea(managed?.let { workActions.desktopMenu(it) }.orEmpty(), backdrop) {
            AnimeSearchWorkRow(subject, facts, original, sources, active, { onOpenGroup(group) },
                if (matchingReference) "选择这部番剧" else "查看番剧详情",
                managed?.let { { workActions.showSheet(it) } }, ratings, showSourceNames = twoColumns,
                versionCount = versions.size, catalogueResult = true,
                resumeLabel = entry?.let {
                    val action = animeContinuationLabel(it, controller)
                    if (it.resume?.completed == true) action else action + " · " + animeWatchLocation(it)
                },
                onResume = entry?.let { saved -> { onResume(saved) } },
                splitVersionFacts = splitVersionFacts, matchedQuery = search.query,
                modifier = if (focusTarget != null && focusTarget.first == group.key)
                    Modifier.focusRequester(focusTarget.second) else Modifier,
                onVersions = if (onBrowseVersions == null || versions.isEmpty()) null else ({ onBrowseVersions(group) }))
        }
    }
    if (twoColumns) {
        items((groups.size + 1) / 2, key = { row -> groups[row * 2].key }, contentType = { "anime-result-pair" }) { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                for (index in row * 2..row * 2 + 1) {
                    val group = groups.getOrNull(index)
                    if (group == null) Spacer(Modifier.weight(1f)) else key(group.key) {
                        Box(Modifier.weight(1f)) { result(group) }
                    }
                }
            }
        }
    } else items(groups, key = { it.key }, contentType = { "anime-search-result" }) { result(it) }
    if (search.canPageSearch || search.searchLoadingMore) item(key = "search-more") {
        Box(Modifier.fillMaxWidth().heightIn(min = 44.dp), contentAlignment = Alignment.Center) {
            if (search.searchLoadingMore) Row(verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                MotionBusyIndicator(Modifier.size(14.dp), MaterialTheme.colorScheme.onSurfaceVariant, 1.5.dp)
                AnimeQuietLabel("正在加载更多")
            } else MotionTextButton(onClick = controller::loadMoreCatalog, enabled = active && search.canPageSearch,
                modifier = Modifier.heightIn(min = 44.dp),
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface)) {
                Text(if (groups.isEmpty()) "继续查找" else "更多结果")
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
    splitVersionFacts: Boolean = false,
    matchedQuery: String = "",
    modifier: Modifier = Modifier,
    onVersions: (() -> Unit)? = null,
) {
    val interaction = remember(subject.id) { MutableInteractionSource() }
    val colors = MaterialTheme.colorScheme
    val muted = colors.onSurfaceVariant
    val target = modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).catalogueRowFeedback(interaction)
        .motionPress(interaction, enabled = active, pressedScale = .985f)
        .combinedClickable(enabled = active, interactionSource = interaction, indication = null, role = Role.Button,
            onClickLabel = openLabel, onClick = onOpen, onLongClick = onLongClick,
            onLongClickLabel = if (onLongClick == null) null else "番剧操作")
        .padding(horizontal = 4.dp, vertical = 8.dp)
    val identity: @Composable () -> Unit = {
        Text(searchMatchText(subject.title, matchedQuery, colors.primary), style = animeWorkTitleStyle(),
            maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (!original.isNullOrBlank()) Text(searchMatchText(original, matchedQuery, colors.primary),
            style = MaterialTheme.typography.bodySmall, color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (facts.isNotBlank()) Text(facts, style = MaterialTheme.typography.labelSmall,
            color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    val details: @Composable () -> Unit = {
        ratings?.invoke()
        if (onResume != null && resumeLabel != null) {
            val play = remember(subject.id) { MutableInteractionSource() }
            Box(Modifier.heightIn(min = 48.dp).clickable(enabled = active, interactionSource = play,
                indication = null, role = Role.Button, onClickLabel = "播放${subject.title}", onClick = onResume)
                .motionPress(play, active, pressedScale = .97f), contentAlignment = Alignment.CenterStart) {
                Row(Modifier.background(colors.primary.copy(alpha = .09f), RoundedCornerShape(9.dp))
                    .padding(horizontal = 9.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Icon(Icons.Filled.PlayArrow, null, Modifier.size(16.dp), tint = colors.primary)
                    Text(resumeLabel, Modifier.weight(1f, fill = false), maxLines = 2, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                        color = colors.primary)
                }
            }
        }
    }
    val versions: @Composable () -> Unit = {
        if (onVersions != null && splitVersionFacts) {
            AnimeSearchVersionTrigger(sources, versionCount, active, onVersions)
        } else if (onVersions != null) {
            val label = when {
                sources.size == 1 && versionCount == 1 -> sources.single().second + " · 查看版本"
                sources.size > 1 && sources.size != versionCount -> "${sources.size} 个来源 · $versionCount 个版本"
                else -> "查看 $versionCount 个版本"
            }
            Row(Modifier.clip(RoundedCornerShape(10.dp)).clickable(enabled = active,
                role = Role.Button, onClickLabel = "选择番剧版本", onClick = onVersions)
                .heightIn(min = 48.dp).semantics(mergeDescendants = true) {
                    contentDescription = label + "，" + sources.joinToString("、") { it.second }
                }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                sources.take(if (LocalDensity.current.fontScale > 1.3f) 1 else 2).forEach { (id, name) ->
                    AnimeSourceMark(id, name, size = 16.dp)
                }
                Text(label, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Icon(Icons.Outlined.ChevronRight, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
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
    if (catalogueResult) {
        CompactSearchWorkLayout(target, cover = {
            AnimePoster(subject, if (LocalDensity.current.fontScale <= 1.4f) Modifier.size(72.dp, 108.dp)
                else Modifier.size(54.dp, 81.dp))
        }, identity = identity, details = details, actions = versions,
            hasContinuation = onResume != null && resumeLabel != null, manyActions = sources.size > 2)
    } else {
        // The in-player rail and native version picker only need a small fixed poster.
        Row(target, verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            AnimePoster(subject, Modifier.size(54.dp, 81.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                identity()
                details()
                versions()
            }
        }
    }
}

/** The source is evidence about the result; the independent count describes the same existing action. */
@OptIn(ExperimentalLayoutApi::class)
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
    FlowRow(
        Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(enabled = active, interactionSource = interaction, indication = null, role = Role.Button,
                onClickLabel = "选择番剧版本", onClick = onVersions)
            .motionPress(interaction, enabled = active, pressedScale = .985f)
            .semantics(mergeDescendants = true) { contentDescription = description }
            .padding(horizontal = 4.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        if (first != null) Row(Modifier.clearAndSetSemantics { },
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AnimeSourceMark(first.first, first.second, size = 16.dp)
            // Long names can wrap within the source group: never replace them with a different source.
            val source = first.second + if (known.size > 1) " · +${known.size - 1}" else ""
            Text(source, Modifier.weight(1f, fill = false),
                style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
        }
        Row(Modifier.clearAndSetSemantics { }, verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(action, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.labelMedium,
                color = colors.primary)
            Icon(Icons.Outlined.ChevronRight, null, Modifier.size(16.dp), tint = colors.primary)
        }
    }
}

/** Keep whichever artwork the visible work actually owns, including the native request context. */
private fun animeSearchDisplaySubject(group: AnimeSearchGroup, controller: AnimeController): AnimeSubject? {
    val subject = group.subject
    if (subject != null && subject.coverUrl.isNotBlank()) return subject
    val cover = group.sources.firstOrNull { it.coverUrl.isNotBlank() }
    if (subject != null) return if (cover == null) subject else subject.copy(
        coverUrl = cover.coverUrl, externalIds = subject.externalIds + ("native-source" to cover.sourceId))
    val primary = group.sources.firstOrNull() ?: return null
    return controller.sourceSubject(primary).copy(
        coverUrl = cover?.coverUrl.orEmpty(),
        episodeCount = group.sources.mapNotNull { it.episodeCount?.takeIf { count -> count > 0 } }.distinct().singleOrNull(),
        externalIds = primary.externalIds + ("native-source" to (cover?.sourceId ?: primary.sourceId)),
    )
}

@Composable
internal fun AnimeSearchProgressSheet(
    search: AnimeUnifiedSearchState, controller: AnimeController, backdrop: HazeState, onDismiss: () -> Unit,
) {
    fun currentSearch(): AnimeUnifiedSearchState? = controller.searchState.value.takeIf { current ->
        current.query == search.query && current.indexOnly == search.indexOnly && current.catalogProvider == search.catalogProvider
    }
    var filter by remember(search.query, search.indexOnly, search.catalogProvider) { mutableIntStateOf(0) }
    val positions = remember(search.query, search.indexOnly, search.catalogProvider) { List(3) { LazyListState() } }
    val index = search.index
    val pending = search.sources.count { it.loading || it.loadingMore || it.queued } + if (index.loading) 1 else 0
    val failed = search.sources.count { it.error != null && !it.loading && !it.loadingMore && !it.queued } +
        if (index.error != null && !index.loading) 1 else 0
    MotionBottomSheet(onDismissRequest = onDismiss, backdrop = backdrop, desktopWidth = 780.dp) { dismiss ->
        AnimeSearchSheetHeading("搜索来源", "「${search.query}」", dismiss)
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
            fun matches(working: Boolean, error: String?): Boolean = when (category) {
                1 -> working
                2 -> error != null && !working
                else -> true
            }
            val showCatalogue = matches(index.loading, index.error)
            val sources = search.sources.filter { matches(it.loading || it.loadingMore || it.queued, it.error) }
            key(category) {
                AnimeScrollableList(Modifier.fillMaxWidth().weight(1f, fill = search.sources.size >= 4), state = positions[category],
                    contentPadding = PaddingValues(start = if (wide) 4.dp else 16.dp, end = 16.dp, bottom = 14.dp)) {
                    if (showCatalogue) {
                        item(key = "catalogue-heading") { AnimeQuietLabel("番剧资料", Modifier.padding(top = 5.dp)) }
                        item(key = "catalogue-progress") {
                            AnimeSearchSourceProgress(animeDiscoverySourceId(search.catalogProvider), animeDiscoveryProviderLabel(search.catalogProvider),
                                index.displayedItems.size, index.page, index.loading, queued = false, error = index.error,
                                retry = {
                                    if (currentSearch()?.index == index && index.error != null && !index.loading)
                                        controller.retrySearchIndex()
                                })
                        }
                    }
                    if (sources.isNotEmpty()) item(key = "source-heading") {
                        AnimeQuietLabel("播放片源", Modifier.padding(top = 9.dp))
                    }
                    items(sources, key = { "source-progress:${it.providerId}" }) { source ->
                        AnimeSearchSourceProgress(source.providerId, source.name, source.items.size, source.page,
                            source.loading || source.loadingMore, source.queued, source.error,
                            retry = {
                                if (source.error != null && !source.queued && !source.loading && !source.loadingMore &&
                                    currentSearch()?.sources?.any { it == source } == true)
                                    controller.retrySearchProvider(source.providerId)
                            })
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
    id: String, name: String, count: Int, page: Int, loading: Boolean, queued: Boolean, error: String?, retry: () -> Unit,
) {
    val state = when {
        queued -> "等待查询"
        loading -> "查询中"
        error != null -> "需重试"
        page == 0 -> "尚未返回"
        count == 0 -> "暂无匹配"
        else -> "已返回"
    }
    val status = state + if (count > 0) " · $count 条" else ""
    SearchProviderLine(name, status, error.takeUnless { loading || queued }, onRetry = retry) {
        AnimeSourceMark(id, name, size = 17.dp)
    }
}

@Composable
private fun AnimeSearchSheetHeading(title: String, subtitle: String?, dismiss: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        MotionIconButton(onClick = dismiss, modifier = Modifier.size(44.dp), tooltip = "关闭$title") {
            Icon(Icons.Outlined.Close, "关闭$title", Modifier.size(18.dp))
        }
    }
}

@Composable
internal fun AnimeSearchVersionSheet(
    versions: List<AnimeSourceTitle>, controller: AnimeController, sourceName: (String) -> String,
    backdrop: HazeState, onDismiss: () -> Unit, onChoose: (AnimeSourceTitle) -> Unit,
) {
    var selected by remember { mutableStateOf<AnimeSourceTitle?>(null) }
    var currentSource by remember { mutableStateOf<String?>(null) }
    val groups = remember(versions) { versions.groupBy { it.sourceId } }
    val activeSource = currentSource?.takeIf(groups::containsKey)
    val versionsScroll = remember { mutableMapOf<String?, LazyListState>() }
    val browseByProvider = groups.size > 1
    MotionBottomSheet(onDismissRequest = {
        val chosen = selected
        selected = null
        onDismiss()
        chosen?.let(onChoose)
    }, containerColor = MaterialTheme.colorScheme.background, backdrop = backdrop, desktopWidth = 824.dp) { dismiss ->
        AnimeSearchSheetHeading("选择要打开的版本", if (browseByProvider) "${groups.size} 个来源 · ${versions.size} 个版本" else null, dismiss)
        AnimePaneLayout(Modifier.fillMaxWidth().heightIn(max = 460.dp), showSidebar = groups.size > 1,
            selectionKey = activeSource, compactHeader = {
                if (browseByProvider) LazyRow(Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    val providers = listOf<String?>(null) + groups.keys
                    items(providers, key = { it?.let { provider -> "provider:$provider" } ?: "all-versions" }) { id ->
                        val name = id?.let(sourceName) ?: "全部"
                        val current = activeSource == id
                        val count = if (id == null) versions.size else groups[id].orEmpty().size
                        val colors = MaterialTheme.colorScheme
                        val interaction = remember { MutableInteractionSource() }
                        Box(Modifier.heightIn(min = 48.dp).semantics { this.selected = current }
                            .clickable(enabled = selected == null, role = Role.Tab, interactionSource = interaction,
                                indication = null, onClick = { currentSource = id })
                            .motionPress(interaction, selected == null, pressedScale = .97f),
                            contentAlignment = Alignment.Center) {
                            val ink = if (current) colors.primary else colors.onSurfaceVariant
                            Row(Modifier.background(ink.copy(alpha = if (current) .11f else .045f), RoundedCornerShape(9.dp))
                                .padding(horizontal = 10.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                // Reserve the check for every provider. Changing tabs keeps their hit areas fixed.
                                Box(Modifier.size(14.dp)) {
                                    if (current) Icon(Icons.Outlined.Check, null, Modifier.fillMaxSize(), tint = ink)
                                }
                                Text(name, style = MaterialTheme.typography.labelLarge, color = ink)
                                Text(count.toString(), style = MaterialTheme.typography.labelMedium.copy(
                                    fontFeatureSettings = "tnum"), color = ink)
                            }
                        }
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
                AnimeScrollableList(Modifier.fillMaxWidth().weight(1f, fill = browseByProvider && versions.size >= 4),
                    state = versionsScroll.getOrPut(scope) { LazyListState() },
                    contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 10.dp)) {
                    if (versions.isEmpty()) item(key = "empty") { AnimeMessage("可用版本已更新，返回搜索重试") }
                    items(if (scope == null) versions else groups[scope].orEmpty(), key = { controller.sourceSubject(it).id }) { version ->
                        val subtitle = listOfNotNull(version.year?.toString(),
                            version.episodeCount?.takeIf { it > 0 }?.let { "$it 集" },
                            version.updateText.takeIf(String::isNotBlank)).joinToString(" · ")
                        AnimeSearchWorkRow(controller.sourceSubject(version), subtitle, null,
                            listOf(version.sourceId to sourceName(version.sourceId)), selected == null, showSourceNames = wide,
                            onOpen = { if (selected == null) { selected = version; dismiss() } }, openLabel = "打开此版本")
                    }
                }
            }
        }
    }
}
