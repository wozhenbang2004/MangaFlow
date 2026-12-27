package dev.mangaflow.ui

import dev.mangaflow.net.HttpUrl.Companion.toHttpUrlOrNull
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.chrisbanes.haze.HazeState
import dev.mangaflow.BrowseState
import dev.mangaflow.data.FederatedSearchSource
import dev.mangaflow.data.Manga
import dev.mangaflow.data.MangaRepository
import dev.mangaflow.typography.MangaFontScene
import dev.mangaflow.data.federatedMangaIdentity
import dev.mangaflow.data.sourceDisplayName
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import dev.mangaflow.ui.motion.MotionBottomSheet
import dev.mangaflow.ui.motion.MotionBusyIndicator
import dev.mangaflow.ui.motion.LocalMotionEnabled
import dev.mangaflow.ui.motion.LocalTouchExplorationEnabled
import dev.mangaflow.ui.motion.MangaMotion
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.MotionSwap
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.motion.motionPress
import dev.mangaflow.ui.motion.rememberDelayedBusy

/** The search hit's actual body sources, kept separate from rating-site marks. */
@Composable
internal fun SearchSourceMarks(
    matches: List<Manga>,
    modifier: Modifier = Modifier,
    onSource: ((List<Manga>) -> Unit)? = null,
    alignedSources: List<Manga> = emptyList(),
    tagSearch: Boolean = false,
    showNames: Boolean = false,
    labelEachSource: Boolean = false,
) {
    val grouped = remember(matches, alignedSources) {
        (matches + alignedSources).distinctBy(::federatedMangaIdentity).groupBy { it.sourceId }.values.toList()
    }
    val directSources = remember(matches) { matches.mapTo(mutableSetOf()) { it.sourceId } }
    val sources = remember(grouped) { grouped.map { it.first() } }
    if (sources.isEmpty()) return
    val minimum = if (platformKind == PlatformKind.DESKTOP && !LocalTouchExplorationEnabled.current) 32.dp else 48.dp
    if (showNames && onSource != null) {
        val first = sources.first()
        val name = first.sourceName.ifBlank { sourceDisplayName(first.sourceId) }
        val additional = sources.size - 1
        val interaction = remember(first.sourceId) { MutableInteractionSource() }
        val linked = first.sourceId !in directSources
        val hits = grouped.first().size
        Row(modifier.heightIn(min = minimum), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f, fill = false).heightIn(min = minimum).clip(RoundedCornerShape(6.dp))
                .clickable(interactionSource = interaction, indication = null, role = Role.Button,
                    onClickLabel = if (hits > 1) "选择正文条目" else "打开正文来源",
                    onClick = { onSource(grouped.first()) })
                .motionPress(interaction, pressedScale = .98f)
                .clearAndSetSemantics {
                    contentDescription = name + (if (linked) "，已核对同一作品" else "") +
                        if (hits > 1) "，$hits 个条目" else ""
                }.padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                ChapterSourceLogo(first.sourceId, name, Modifier.size(15.dp), muted = true)
                Text(name, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.bodySmall,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (linked) Icon(Icons.Outlined.Link, null, Modifier.size(12.dp))
                if (hits > 1) DesktopIndexNote(hits.toString())
            }
            if (additional > 0) {
                val more = remember { MutableInteractionSource() }
                Box(Modifier.sizeIn(minWidth = minimum, minHeight = minimum).clip(RoundedCornerShape(6.dp))
                    .clickable(interactionSource = more, indication = null, role = Role.Button,
                        onClickLabel = "选择正文来源", onClick = { onSource(grouped.flatten()) })
                    .motionPress(more, pressedScale = .97f)
                    .clearAndSetSemantics { contentDescription = "另有 $additional 个正文来源" },
                    contentAlignment = Alignment.Center) {
                    Text("+$additional", Modifier.padding(horizontal = 5.dp),
                        style = mangaMetricValueStyle(12.sp, 16.sp), color = MaterialTheme.colorScheme.primary)
                }
            }
        }
        return
    }
    if (onSource != null) {
        val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val labelWidth = 112.dp * scale
        BoxWithConstraints(modifier.heightIn(min = minimum)) {
            val gap = if (labelEachSource) 6.dp else 2.dp
            val slot = if (labelEachSource) labelWidth + 56.dp else maxOf(minimum, 40.dp + 16.dp * scale)
            val moreWidth = maxOf(minimum, 36.dp * scale)
            val shown = when {
                grouped.size == 1 || !constraints.hasBoundedWidth -> grouped.size
                slot * grouped.size + gap * (grouped.size - 1) <= maxWidth -> grouped.size
                else -> ((maxWidth - moreWidth) / (slot + gap)).toInt().coerceIn(0, grouped.size - 1)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(gap), verticalAlignment = Alignment.CenterVertically) {
                grouped.take(shown).forEach { sourceMatches ->
                    val source = sourceMatches.first()
                    key(source.sourceId) {
                        val name = source.sourceName.ifBlank { sourceDisplayName(source.sourceId) }
                        val interaction = remember { MutableInteractionSource() }
                        val linkedOnly = source.sourceId !in directSources
                        val description = when {
                            linkedOnly -> "$name，已核对同一作品"
                            sourceMatches.size > 1 -> "$name，${sourceMatches.size} 条搜索结果"
                            tagSearch -> "$name，标签命中"
                            else -> name
                        }
                        Row(Modifier.heightIn(min = minimum).widthIn(min = minimum, max = slot).clip(RoundedCornerShape(7.dp))
                            .clickable(interactionSource = interaction, indication = null, role = Role.Button,
                                onClickLabel = if (sourceMatches.size > 1) "选择正文条目" else "打开正文来源",
                                onClick = { onSource(sourceMatches) })
                            .motionPress(interaction, pressedScale = .96f)
                            .clearAndSetSemantics { contentDescription = description }
                            .padding(horizontal = 4.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
                            verticalAlignment = Alignment.CenterVertically) {
                            ChapterSourceLogo(source.sourceId, name, Modifier.size(15.dp), muted = true)
                            if (labelEachSource) Text(name, Modifier.weight(1f, fill = false).widthIn(max = labelWidth),
                                style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (linkedOnly) Icon(Icons.Outlined.Link, null, Modifier.size(12.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (sourceMatches.size > 1) Text(sourceMatches.size.toString(),
                                style = mangaMetricValueStyle(12.sp, 16.sp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                if (shown < grouped.size) {
                    val more = remember { MutableInteractionSource() }
                    val additional = grouped.size - shown
                    Box(Modifier.heightIn(min = minimum).widthIn(min = moreWidth)
                        .clip(RoundedCornerShape(7.dp))
                        .clickable(interactionSource = more, indication = null, role = Role.Button,
                            onClickLabel = "选择正文来源", onClick = { onSource(grouped.flatten()) })
                        .motionPress(more, pressedScale = .97f)
                        .clearAndSetSemantics { contentDescription = "查看全部 ${grouped.size} 个正文来源" },
                        contentAlignment = Alignment.Center) {
                        Text(if (shown == 0) "${grouped.size} 个来源" else "+$additional",
                            color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelMedium,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        return
    }
    BoxWithConstraints(modifier.height(18.dp).semantics {
        contentDescription = "正文来源：" + sources.joinToString("、") { it.sourceName.ifBlank { sourceDisplayName(it.sourceId) } }
    }) {
        val mark = 13.dp
        val flat = maxWidth >= mark * sources.size + 5.dp * (sources.size - 1)
        val step = if (flat) 18.dp else if (sources.size > 1)
            minOf(8.dp, ((maxWidth - mark) / (sources.size - 1)).coerceAtLeast(0.dp)) else 0.dp
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterStart) {
            sources.indices.reversed().forEach { index ->
                val source = sources[index]
                ChapterSourceLogo(source.sourceId, source.sourceName.ifBlank { sourceDisplayName(source.sourceId) },
                    Modifier.absoluteOffset(x = step * index).size(mark), muted = true)
            }
        }
    }
}

private enum class SearchSourcePhase { WAITING, READY, FAILED }

/** Source state stays on its own mark; diagnostics never become a second result list. */
@Composable
internal fun SearchSourceSummary(
    sources: Map<String, FederatedSearchSource>,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    showNames: Boolean = false,
) {
    if (sources.isEmpty()) return
    val colors = MaterialTheme.colorScheme
    val busy = sources.values.any { it.loading }
    val desktop = platformKind == PlatformKind.DESKTOP
    val meter = desktop && sources.size > 1
    FlowRow(modifier.heightIn(min = 28.dp), horizontalArrangement = Arrangement.spacedBy(5.dp),
        itemVerticalAlignment = Alignment.CenterVertically) {
        if (meter) {
            val returned = sources.values.count { !it.loading }
            val amount = animateFloatAsState(returned.toFloat() / sources.size,
                if (LocalMotionEnabled.current) tween(MangaMotion.Content, easing = MangaMotion.EnterEasing) else snap(),
                label = "search-source-returns")
            Row(Modifier.padding(end = 3.dp).clearAndSetSemantics {
                contentDescription = "${sources.size} 个来源里已有 $returned 个结束查询"
            }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                MotionBusyIndicator(progress = { amount.value }, modifier = Modifier.size(13.dp),
                    color = colors.primary, trackColor = colors.onSurface.copy(alpha = .12f), strokeWidth = 1.5.dp)
                Text("$returned/${sources.size}", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
            }
        }
        sources.values.forEach { source -> key(source.sourceId) {
            val phase = when {
                source.loading -> SearchSourcePhase.WAITING
                source.error != null -> SearchSourcePhase.FAILED
                else -> SearchSourcePhase.READY
            }
            val failed = phase == SearchSourcePhase.FAILED
            val interaction = remember(source.sourceId) { MutableInteractionSource() }
            Row(Modifier.then(if (showNames) Modifier.heightIn(min = 32.dp).padding(end = 8.dp) else Modifier.size(24.dp))
                .then(if (failed) Modifier.clickable(enabled = !busy,
                    interactionSource = interaction, indication = null, role = Role.Button,
                    onClickLabel = "重试搜索", onClick = onRetry)
                    .motionPress(interaction, enabled = !busy, pressedScale = .94f) else Modifier)
                .semantics(mergeDescendants = true) {
                    contentDescription = source.sourceName + when {
                        source.loading -> "，查询中"
                        failed -> "，查询失败，" + source.error + "，点按重试搜索"
                        else -> "，已完成"
                    }
                }, horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
                    ChapterSourceLogo(source.sourceId, source.sourceName, Modifier.size(15.dp), muted = source.loading)
                    val status: @Composable (SearchSourcePhase) -> Unit = { current ->
                        when (current) {
                            SearchSourcePhase.WAITING -> if (meter) Icon(Icons.Outlined.MoreHoriz, null,
                                Modifier.size(9.dp), tint = colors.onSurfaceVariant)
                            else MotionBusyIndicator(Modifier.size(7.dp), color = colors.onSurfaceVariant, strokeWidth = 1.dp)
                            SearchSourcePhase.READY -> Icon(Icons.Outlined.Check, null, Modifier.size(9.dp),
                                tint = colors.onSurfaceVariant)
                            SearchSourcePhase.FAILED -> Icon(Icons.Outlined.ErrorOutline, null, Modifier.size(9.dp),
                                tint = colors.error)
                        }
                    }
                    Box(Modifier.align(Alignment.BottomEnd).size(9.dp), contentAlignment = Alignment.Center) {
                        if (desktop) MotionSwap(phase, content = status) else status(phase)
                    }
                }
                // Keep each source at its measured position as its neighbours finish.
                // The mark carries the status; the semantic action still announces retry.
                if (showNames) Text(source.sourceName, color = if (failed) colors.error else colors.onSurfaceVariant,
                    style = MaterialTheme.typography.labelSmall, maxLines = 1)
            }
        } }
        if (showNames && sources.values.any { !it.loading && it.error != null }) {
            val retry = remember { MutableInteractionSource() }
            Box(Modifier.heightIn(min = 32.dp)
                .clickable(enabled = !busy, role = Role.Button, interactionSource = retry, indication = null,
                    onClickLabel = "重试搜索", onClick = onRetry)
                .motionPress(retry, enabled = !busy).padding(horizontal = 6.dp),
                contentAlignment = Alignment.Center) {
                Text("重试搜索", style = MaterialTheme.typography.labelSmall,
                    color = if (busy) colors.onSurfaceVariant else colors.primary)
            }
        }
    }
}

/** Search providers keep their own counts and retry policy. Only the presentation is shared. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SearchProviderLine(
    name: String, status: String, issue: String?, modifier: Modifier = Modifier,
    onRetry: (() -> Unit)? = null, actionLabel: String = "重试", mark: @Composable () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    var expanded by remember(name, issue) { mutableStateOf(false) }
    val canExpand = !issue.isNullOrBlank()
    val toggle = if (canExpand) {
        val interaction = remember { MutableInteractionSource() }
        Modifier.clip(RoundedCornerShape(9.dp))
            .clickable(interactionSource = interaction, indication = null, role = Role.Button,
                onClickLabel = if (expanded) "收起错误详情" else "查看错误详情", onClick = { expanded = !expanded })
            .motionPress(interaction, pressedScale = .985f)
            .semantics { stateDescription = if (expanded) "已展开" else "已收起" }
    } else Modifier
    Column(modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.weight(1f).heightIn(min = 48.dp).then(toggle)
                .semantics(mergeDescendants = true) { }.padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                Box(Modifier.size(18.dp).clearAndSetSemantics { }, contentAlignment = Alignment.Center) { mark() }
                FlowRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp),
                    itemVerticalAlignment = Alignment.CenterVertically) {
                    Text(name, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(status, style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                        color = if (issue != null) colors.error else colors.onSurfaceVariant)
                }
                if (canExpand) Icon(Icons.Outlined.Info, null, Modifier.size(16.dp), tint = colors.error)
            }
            if (issue != null && onRetry != null) MotionTextButton(onRetry, Modifier.heightIn(min = 48.dp)
                .semantics { contentDescription = "$actionLabel · $name" }, contentPadding = PaddingValues(horizontal = 6.dp)) {
                Text(actionLabel, style = MaterialTheme.typography.labelMedium)
            }
        }
        if (expanded && !issue.isNullOrBlank()) SelectionContainer {
            Text(issue, Modifier.padding(start = 27.dp, end = 6.dp, bottom = 8.dp),
                style = MaterialTheme.typography.bodySmall, color = colors.error)
        }
    }
}

/** Keep the status and recovery action reachable even when the sources outgrow the toolbar. */
@Composable
internal fun SearchSourceProgress(
    search: BrowseState, backdrop: HazeState?, active: Boolean,
    onRetrySource: (key: String, shown: List<FederatedSearchSource>) -> Unit, modifier: Modifier, wide: Boolean,
) {
    val sources = search.searchSources.values
    if (sources.isEmpty()) return
    val finished = sources.count { !it.loading }
    val failed = sources.count { !it.loading && it.error != null }
    val busy = search.loading || search.refreshing || search.loadingMore
    val retryable = sources.filter { !it.loading && it.error != null && (!busy || it.sourceId in search.liveFailures) }
    val retryCount = retryable.size
    val onRetry = { onRetrySource(search.cacheKey, retryable) }
    // The caller already scopes this control to the complete query key.
    val statusReceipt = rememberSearchReceipt(sources.size,
        if (busy || finished < sources.size || search.fromCache || search.error != null) null else finished to failed, active)
    val colors = MaterialTheme.colorScheme
    var expanded by remember(active) { mutableStateOf(false) }
    val interaction = remember { MutableInteractionSource() }
    val label = when {
        busy && finished == sources.size -> if (search.loadingMore) "加载更多" else "正在更新"
        busy -> "已查询 $finished/${sources.size}"
        failed == sources.size -> "来源暂不可用"
        failed > 0 -> "$failed 个来源需重试"
        finished < sources.size || search.error != null -> "查询未完成"
        else -> "${sources.size} 个来源"
    }
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f, fill = false)) {
            Row(Modifier.heightIn(min = 44.dp).clip(RoundedCornerShape(10.dp))
                .clickable(enabled = active, interactionSource = interaction, indication = null, role = Role.Button,
                    onClickLabel = "查看各来源查询结果", onClick = { expanded = !expanded })
                .motionPress(interaction, enabled = active, pressedScale = .98f)
                .semantics(mergeDescendants = true) {
                    stateDescription = if (expanded) "已展开" else "已收起"
                    contentDescription = "共 ${sources.size} 个来源，已结束 $finished 个，失败 $failed 个"
                }.padding(horizontal = 4.dp), horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(16.dp).searchReceipt(statusReceipt), contentAlignment = Alignment.Center) {
                    when {
                        busy && finished < sources.size -> key(sources.size) {
                            val motion = active && LocalMotionEnabled.current && !LocalTouchExplorationEnabled.current
                            val amount = animateFloatAsState(finished.toFloat() / sources.size,
                                if (motion && finished > 0) tween(MangaMotion.Quick, easing = MangaMotion.EnterEasing)
                                else snap(), label = "search-source-responses")
                            MotionBusyIndicator(progress = { amount.value },
                                modifier = Modifier.size(14.dp).clearAndSetSemantics {
                                    progressBarRangeInfo = ProgressBarRangeInfo(finished.toFloat(), 0f..sources.size.toFloat())
                                }, strokeWidth = 1.5.dp, trackColor = colors.onSurface.copy(alpha = .12f))
                        }
                        busy -> MotionBusyIndicator(Modifier.size(14.dp), strokeWidth = 1.5.dp)
                        failed > 0 || finished < sources.size || search.error != null ->
                            Icon(Icons.Outlined.ErrorOutline, null, Modifier.size(15.dp), tint = colors.error)
                        else -> Icon(Icons.Outlined.Check, null, Modifier.size(15.dp), tint = colors.onSurfaceVariant)
                    }
                }
                Text(label, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.labelMedium.copy(
                    fontFeatureSettings = "tnum"),
                    color = if (!busy && failed > 0) colors.error else colors.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Icon(Icons.Outlined.ExpandMore, null, Modifier.size(16.dp), tint = colors.onSurfaceVariant)
            }
            CompactGlassPopover(visible = expanded && active, backdrop = backdrop, onDismiss = { expanded = false },
                alignToStart = true, maximumWidth = 332.dp, maximumHeight = 408.dp) {
                if (retryCount > 0) CompactMenuAction(Icons.Outlined.Refresh, "重试 $retryCount 个失败来源", enabled = active) {
                    expanded = false
                    onRetry()
                }
                if (search.fromCache && search.items.isNotEmpty() && (busy || failed > 0))
                    Text("保留上次可用的结果。", Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                // Prioritize existing failures once. A late failure must not swap the row
                // under a press while the user is reading an expanded diagnostic.
                val openingOrder = remember {
                    sources.sortedByDescending { !it.loading && it.error != null }
                        .mapIndexed { index, source -> source.sourceId to index }.toMap()
                }
                val ordered = remember(search.searchSources, openingOrder) {
                    sources.sortedBy { openingOrder[it.sourceId] ?: Int.MAX_VALUE }
                }
                // Include versions hidden behind another representative cover, once per
                // work and site. Only materialize counts while the provider list is open.
                val counts = remember(search.items, search.sourceMatches) {
                    val bySite = mutableMapOf<String, Int>()
                    search.items.forEach { item ->
                        val matches = search.sourceMatches[item.id].orEmpty()
                        if (matches.isEmpty()) bySite[item.sourceId] = (bySite[item.sourceId] ?: 0) + 1
                        else matches.mapTo(mutableSetOf()) { it.sourceId }.forEach { id ->
                            bySite[id] = (bySite[id] ?: 0) + 1
                        }
                    }
                    bySite
                }
                ordered.forEach { lane ->
                    key(lane.sourceId) {
                        val name = lane.sourceName.ifBlank { sourceDisplayName(lane.sourceId) }
                        val count = counts[lane.sourceId] ?: 0
                        val status = when {
                            lane.loading -> if (count > 0) "$count 部 · 更新中" else "查询中"
                            lane.error != null && count == 0 -> "查询失败"
                            lane.error != null && (lane.failedPage ?: 0) > 0 && !lane.replayRange -> "$count 部 · 翻页失败"
                            lane.error != null -> "$count 部 · 更新失败"
                            lane.hasMore -> "$count 部 · 还有更多"
                            count == 0 -> "无匹配"
                            else -> "$count 部"
                        }
                        val retry: (() -> Unit)? = if (!active || lane.loading || lane.error == null ||
                            busy && lane.sourceId !in search.liveFailures) null
                            else ({ onRetrySource(search.cacheKey, listOf(lane)) })
                        SearchProviderLine(name, status, lane.error.takeUnless { lane.loading },
                            Modifier.padding(horizontal = 12.dp), onRetry = retry) {
                            ChapterSourceLogo(lane.sourceId, name, Modifier.size(17.dp), muted = lane.loading)
                        }
                    }
                }
            }
        }
        if (wide && retryCount > 0 && search.items.isNotEmpty())
            MotionTextButton(onClick = onRetry, enabled = active) {
                Text("重试 $retryCount 个来源", style = MaterialTheme.typography.labelMedium)
            }
    }
}

/** Choose an actual native result without implying that same-title records are versions. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun FederatedSearchChoices(
    matches: List<Manga>,
    repository: MangaRepository,
    backdrop: HazeState?,
    onDismiss: () -> Unit,
    onOpen: (Manga) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) { focus.clearFocus(); keyboard?.hide() }
    val frozen = remember(matches) { matches.distinctBy(::federatedMangaIdentity) }
    val entries = remember(frozen) { searchEntryPresentations(frozen) }
    val desktop = platformKind == PlatformKind.DESKTOP
    val title = frozen.firstOrNull()?.title.orEmpty()
    var query by remember(frozen) { mutableStateOf("") }
    val terms = remember(query) { readingTerms(query) }
    val searchable = entries.size >= 5
    val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    val maximumHeight = minOf(LocalMangaWindow.current.height * .72f,
        if (searchable) (136.dp + 74.dp * entries.size.coerceAtMost(8)) * scale else Dp.Infinity)
    val unfilteredList = key(frozen) { rememberLazyListState() }
    val list = if (terms.isEmpty()) unfilteredList else key(frozen, terms) { rememberLazyListState() }
    val sites = remember(frozen) { frozen.map { it.sourceId }.distinct().size }
    val filtered = rememberReadingMatches(entries, terms, keepPrevious = false) { entry ->
        entry.manga.readingSearchText(listOf(entry.manga.latestChapter, entry.manga.status).joinToString("\n"))
    }
    val shown = filtered.orEmpty()
    var pendingOpen by remember(frozen) { mutableStateOf<Manga?>(null) }
    MotionBottomSheet(onDismissRequest = {
        onDismiss()
        pendingOpen?.let(onOpen)
    }, backdrop = backdrop,
        containerColor = colors.surface.copy(alpha = .97f)) { dismiss ->
        // The sheet already applies system and IME insets. Keep the editor at the same Y
        // across indexing, empty results and new matches, even with a single visible row.
        BoxWithConstraints(Modifier.fillMaxWidth().heightIn(max = maximumHeight)) {
            val tight = searchable && maxHeight < 144.dp + 86.dp * scale
            Column(Modifier.fillMaxWidth()) {
                Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp).heightIn(min = 44.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
                        if (!tight) Text(title, Modifier.semantics { heading() }, style = browseTitleStyle(20.sp, 26.sp),
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                        val counts = when {
                            filtered == null -> "查找中…"
                            terms.isNotEmpty() -> "找到 " + shown.size + " 个条目"
                            else -> "$sites 个来源 · " + entries.size + " 个条目"
                        }
                        Text(counts, Modifier.semantics {
                            liveRegion = LiveRegionMode.Polite
                            if (tight) {
                                heading()
                                contentDescription = "$title，$counts"
                            }
                        }, style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                            color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    MotionIconButton(onClick = dismiss, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Outlined.Close, "关闭搜索结果选择", Modifier.size(20.dp))
                    }
                }
                if (searchable) {
                    ReadingQueryField(query, { query = it }, "查找来源、书名、作者或章节", remember { FocusRequester() },
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), active = pendingOpen == null)
                }
                Box(Modifier.weight(1f, fill = searchable).fillMaxWidth()) {
                    LazyColumn(Modifier.fillMaxWidth().dismissSearchKeyboardOnScroll(searchable && pendingOpen == null),
                        state = list,
                        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        if (filtered == null) item(key = "matching-sources") {
                            Box(Modifier.fillMaxWidth().height(56.dp), contentAlignment = Alignment.Center) {
                                if (rememberDelayedBusy(true))
                                    MotionBusyIndicator(Modifier.size(18.dp), strokeWidth = 1.5.dp)
                            }
                        } else if (shown.isEmpty()) item {
                            Text("没有符合关键词的来源条目", Modifier.padding(12.dp),
                                style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                        }
                        items(shown, key = { federatedMangaIdentity(it.manga) }, contentType = { "native-search-choice" }) { entry ->
                            val manga = entry.manga
                            var identityVisible by remember(federatedMangaIdentity(manga)) { mutableStateOf(false) }
                            val interaction = remember(manga.sourceId, manga.id) { MutableInteractionSource() }
                            Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(RoundedCornerShape(12.dp))
                                .catalogueRowFeedback(interaction)
                                .combinedClickable(enabled = pendingOpen == null, interactionSource = interaction, indication = null, role = Role.Button,
                                    onClickLabel = "打开${entry.sourceName}的${manga.title}",
                                    onLongClickLabel = if (identityVisible) "收起来源标识" else "查看来源标识",
                                    onLongClick = { identityVisible = !identityVisible },
                                    onClick = { if (pendingOpen == null) { pendingOpen = manga; dismiss() } })
                                .motionPress(interaction, enabled = pendingOpen == null, pressedScale = .99f)
                                .padding(horizontal = 8.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.width(36.dp), contentAlignment = Alignment.Center) {
                                    if (entry.sameSourceCount > 1) MangaCover(manga, repository,
                                        Modifier.size(36.dp, 52.dp).mangaCoverCard(5.dp, shadowRadius = 3.dp))
                                    else ChapterSourceLogo(manga.sourceId, entry.sourceName, Modifier.size(19.dp))
                                }
                                Column(Modifier.weight(1f).padding(start = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                        if (entry.sameSourceCount > 1)
                                            ChapterSourceLogo(manga.sourceId, entry.sourceName, Modifier.size(15.dp))
                                        Text(searchMatchText(entry.primary, query, colors.primary),
                                            fontFamily = if (entry.primaryIsTitle) mangaFontFamily(MangaFontScene.WORK_TITLE) else null,
                                            fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium,
                                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    }
                                    if (entry.secondary.isNotBlank()) Text(searchMatchText(entry.secondary, query, colors.primary),
                                        fontSize = 12.sp, lineHeight = 17.sp, color = colors.onSurfaceVariant,
                                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    // Only genuinely indistinguishable metadata needs a native identifier up front.
                                    if (entry.ambiguous || identityVisible) Text(entry.identity,
                                        style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant,
                                        maxLines = if (identityVisible) Int.MAX_VALUE else 1,
                                        overflow = if (identityVisible) TextOverflow.Ellipsis else TextOverflow.MiddleEllipsis)
                                }
                                if (desktop || entry.ambiguous || identityVisible) MotionIconButton(
                                    onClick = { identityVisible = !identityVisible }, enabled = pendingOpen == null,
                                    modifier = Modifier.size(if (desktop && !LocalTouchExplorationEnabled.current) 36.dp else 48.dp),
                                    tooltip = if (identityVisible) "收起来源标识" else "查看来源标识") {
                                    Icon(Icons.Outlined.Info, if (identityVisible) "收起来源标识" else "查看来源标识", Modifier.size(16.dp))
                                }
                            }
                        }
                    }
                    if (desktop) Box(Modifier.matchParentSize()) {
                        DesktopVerticalScrollbar(list, Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(5.dp))
                    }
                }
            }
        }
    }
}

private data class SearchEntryPresentation(
    val manga: Manga,
    val sourceName: String,
    val sameSourceCount: Int,
    val primary: String,
    val primaryIsTitle: Boolean,
    val secondary: String,
    val ambiguous: Boolean,
    val identity: String,
)

/** Disclose the fields that actually distinguish the supplied native entries, without another lookup. */
private fun searchEntryPresentations(matches: List<Manga>): List<SearchEntryPresentation> {
    val grouped = matches.groupBy { it.sourceId }
    fun authors(manga: Manga) = manga.authors.map(String::trim).filter(String::isNotBlank).joinToString(" · ")
    fun signature(manga: Manga) = listOf(manga.title.trim(), authors(manga),
        manga.latestChapter.trim(), manga.status.trim())
    val signatures = matches.associate { federatedMangaIdentity(it) to signature(it) }
    val fieldValues = grouped.mapValues { (_, peers) ->
        List(4) { index -> peers.map { signatures.getValue(federatedMangaIdentity(it))[index] }.toSet() }
    }
    val signatureCounts = grouped.mapValues { (_, peers) ->
        peers.groupingBy { signatures.getValue(federatedMangaIdentity(it)) }.eachCount()
    }
    return matches.map { manga ->
        val peers = grouped.getValue(manga.sourceId)
        val name = manga.sourceName.ifBlank { sourceDisplayName(manga.sourceId) }
        val fields = signatures.getValue(federatedMangaIdentity(manga))
        val differing = if (peers.size < 2) -1 else fields.indices.firstOrNull { index ->
            fields[index].isNotBlank() && fieldValues.getValue(manga.sourceId)[index].size > 1
        } ?: -1
        val primaryIsTitle = differing == 0 || peers.size > 1 && differing < 0 && manga.title.isNotBlank()
        val primary = if (peers.size == 1) name else
            fields.getOrNull(differing)?.takeIf(String::isNotBlank) ?: manga.title.ifBlank { name }
        val start = if (fields.first() != matches.first().title.trim()) 0 else 1
        val secondary = fields.drop(start).filter { it.isNotBlank() && it != primary }.distinct().joinToString(" · ")
        SearchEntryPresentation(manga, name, peers.size, primary, primaryIsTitle, secondary,
            ambiguous = (signatureCounts.getValue(manga.sourceId)[fields] ?: 0) > 1,
            identity = searchEntryPath(manga))
    }
}

/** Read only the supplied native identity; no detail request is needed to distinguish entries. */
private fun searchEntryPath(manga: Manga): String {
    val path = manga.sourceUrl.takeIf { it.isNotBlank() }?.let { url ->
        url.toHttpUrlOrNull()?.encodedPath?.takeIf { it.isNotBlank() && it != "/" }
    }
    return path ?: "条目 ID · ${federatedMangaIdentity(manga).second}"
}
