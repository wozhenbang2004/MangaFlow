package dev.mangaflow.ui

import dev.mangaflow.typography.MangaFontScene

import dev.mangaflow.ui.platform.*

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.gestures.stopScroll
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.VisibilityOff
import dev.mangaflow.ui.motion.MotionBusyIndicator as CircularProgressIndicator
import androidx.compose.material3.Icon
import dev.mangaflow.ui.motion.MotionIconButton as IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import dev.mangaflow.ui.motion.MotionTextButton as TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import dev.mangaflow.platform.LocalMangaContext as LocalContext
import dev.mangaflow.platform.*
import dev.mangaflow.platform.storage.applicationContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalLayoutDirection
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.mangaflow.data.MangaReview
import dev.mangaflow.data.ReviewKind
import dev.mangaflow.data.ReviewPage
import dev.mangaflow.data.ReviewSource
import dev.mangaflow.data.ReviewStatus
import dev.mangaflow.ui.motion.LocalMotionEnabled
import dev.mangaflow.ui.motion.MangaMotion
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.MotionSwap
import dev.mangaflow.ui.motion.motionInputGate
import dev.mangaflow.ui.motion.motionPress
import dev.mangaflow.ui.motion.rememberDelayedBusy
import dev.chrisbanes.haze.HazeState
import dev.mangaflow.ui.glass.mangaHazeSource
import dev.chrisbanes.haze.rememberHazeState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

private val CommunityWhite: Color @Composable get() = MaterialTheme.colorScheme.onSurface
private val CommunityMuted: Color @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant
private val CommunityProviders = dev.mangaflow.data.ReviewProviders.displayOrder

/** Capture the button on click, before the reader can hide its controls. Both
 * windows and the floating dock expose screen coordinates, including split view. */
@Composable
internal fun Modifier.commentEntrance(anchor: Rect?, fromBottom: Boolean, visible: Boolean = true): Modifier {
    val motion = LocalMotionEnabled.current
    val progress = remember { Animatable(if (motion && anchor != null) 0f else 1f) }
    val pivot = remember { mutableFloatStateOf(if (fromBottom) .5f else .3f) }
    LaunchedEffect(visible, motion) {
        val end = if (visible) 1f else 0f
        if (motion && anchor != null) progress.animateTo(end,
            tween(if (visible) MangaMotion.Content else MangaMotion.Exit,
                easing = if (visible) MangaMotion.EnterEasing else MangaMotion.ExitEasing))
        else progress.snapTo(end)
    }
    if (!motion || anchor == null) return this
    return onGloballyPositioned { coordinates ->
        val topLeft = coordinates.localToScreen(Offset.Zero)
        if (topLeft.isSpecified && topLeft.x.isFinite() && coordinates.size.width > 0) {
            pivot.floatValue = ((anchor.center.x - topLeft.x) / coordinates.size.width).coerceIn(0f, 1f)
        }
    }.graphicsLayer {
        val rest = 1f - progress.value
        transformOrigin = TransformOrigin(pivot.floatValue, if (fromBottom) 1f else 0f)
        scaleX = 1f - rest * if (fromBottom) .14f else .065f
        scaleY = 1f - rest * if (fromBottom) .11f else .035f
        translationY = rest * (if (fromBottom) 22.dp else (-12).dp).toPx()
        alpha = 1f - rest * .38f
    }
}

/** A single short cascade belongs to the first real rows, never to a recycled cell. */
@Composable
internal fun rememberCommentArrival(owner: Any, ready: Boolean): State<Float> {
    val motion = LocalMotionEnabled.current
    val arrival = remember(owner) { Animatable(if (motion) 0f else 1f) }
    LaunchedEffect(arrival, ready, motion) {
        if (!motion) arrival.snapTo(1f)
        else if (ready && arrival.value < 1f) arrival.animateTo(1f,
            tween(MangaMotion.Content, easing = androidx.compose.animation.core.LinearEasing))
    }
    return arrival.asState()
}

internal fun Modifier.commentEntry(index: Int, arrival: State<Float>): Modifier {
    if (index !in 0..3) return this
    return graphicsLayer {
        val fraction = ((arrival.value - index * .085f) / .745f).coerceIn(0f, 1f)
        val rest = 1f - MangaMotion.EnterEasing.transform(fraction)
        translationY = rest * 6.dp.toPx()
        alpha = 1f - rest * .24f
    }
}

/** Mix only confirmed reviews, keeping each source's native ID and pagination. */
private data class ReviewRows(val sourceId: String, val subjectId: String, val reviews: List<MangaReview>)
private data class MixedReview(val sourceId: String, val subjectId: String, val review: MangaReview, val order: Int) {
    val dateKey = reviewDateKey(review.date)
    val sourceOrder = CommunityProviders.indexOf(sourceId).let { if (it < 0) 99 else it }
}

private fun reviewDateKey(date: String): String {
    val value = date.trim().replace('T', ' ')
    return if (value.length >= 10 && value[4] == '-' && value[7] == '-' &&
        value.take(4).all(Char::isDigit)) value.take(19) else ""
}

private fun MixedReview.stableKey(): String =
    sourceId + ":" + subjectId + ":" + review.kind + ":" + review.id

private data class ReviewCluster(val key: String, val rows: List<MixedReview>, val promotion: Boolean)

/** Normalize and group actual review text away from input/scroll composition. */
private suspend fun prepareReviewClusters(
    inputs: List<ReviewRows>,
    selectedSource: String?,
    longOnly: Boolean,
): List<ReviewCluster> {
    val context = currentCoroutineContext()
    val ordered = inputs.asSequence().filter { selectedSource == null || it.sourceId == selectedSource }
        .flatMap { source ->
            source.reviews.asSequence().withIndex()
                .filter { !longOnly || it.value.kind == ReviewKind.REVIEW }
                .map { item ->
                    context.ensureActive()
                    MixedReview(source.sourceId, source.subjectId, item.value, item.index)
                }
        }.distinctBy { it.stableKey() }
        .sortedWith(compareByDescending<MixedReview> { it.dateKey }
            .thenBy { it.sourceOrder }.thenBy(MixedReview::order))
    val grouped = linkedMapOf<String, MutableList<MixedReview>>()
    ordered.forEach { row ->
        context.ensureActive()
        val content = reviewDuplicateText(row.review)
        val key = if (content.length >= 12) "text:${row.review.kind}:${row.review.spoiler}:$content"
            else "id:" + row.stableKey()
        grouped.getOrPut(key) { mutableListOf() }.add(row)
    }
    return grouped.map { (key, rows) ->
        context.ensureActive()
        ReviewCluster(key, rows, rows.any { isLikelyReviewPromotion(it.review) })
    }
}

@Composable
internal fun CommunityPanel(
    mangaId: String,
    sources: List<ReviewSource>,
    loading: Boolean,
    onMore: (String) -> Unit,
    onRetry: (String) -> Unit,
    onMatch: (String, String) -> Unit,
    onRelink: (String) -> Unit,
    loadReplies: suspend (ReviewSource, MangaReview, Int) -> ReviewPage,
    modifier: Modifier = Modifier,
    onScrollTarget: (LazyListState) -> Unit = {},
    backdrop: HazeState = rememberHazeState(),
    captureBackdrop: Boolean = true,
    active: Boolean = true,
    openRevision: Int = 0,
    bottomPadding: Dp = 12.dp,
    filterOpen: Boolean = false,
    onFilterDismiss: () -> Unit = {},
    onFilterChanged: (Boolean) -> Unit = {},
    inputBlocked: Boolean = false,
    inlineReplies: ((ReviewSource, MangaReview) -> List<MangaReview>?)? = null,
) {
    var selectedSource by rememberSaveable(mangaId) { mutableStateOf<String?>(null) }
    var longOnly by rememberSaveable(mangaId) { mutableStateOf(false) }
    var hidePromotions by rememberSaveable(mangaId) { mutableStateOf(true) }
    var filterPresent by remember(mangaId) { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val acceptsInput = active && !inputBlocked
    SideEffect { if (active) { onScrollTarget(listState); onFilterChanged(selectedSource != null || longOnly || !hidePromotions) } }
    // A fresh visit starts at the newest item, including a restored tab. Requesting
    // the next layout also prevents its old item key from restoring the prior offset.
    LaunchedEffect(mangaId, active, openRevision) {
        if (active) {
            // A fresh Comments tab tap always starts at the first newest entry.
            // No animated traversal through previously viewed older comments.
            listState.requestScrollToItem(0)
        } else {
            onFilterDismiss()
            listState.stopScroll()
        }
    }
    // A sibling drawer is not a new comments visit. Stop a fling without abandoning the feed or resetting its anchor.
    LaunchedEffect(inputBlocked) {
        if (inputBlocked) {
            onFilterDismiss()
            listState.stopScroll()
        }
    }
    // Paging/busy/metric-only publications must not normalize and sort every comment again.
    val reviewRows = remember(sources) {
        sources.filter { it.status == ReviewStatus.READY && it.hasWorkReviews }
            .map { ReviewRows(it.id, it.subjectId, it.reviews) }
    }
    val sourcesById = remember(sources) { sources.associateBy { it.id } }
    var clusters by remember(mangaId, selectedSource, longOnly) { mutableStateOf(emptyList<ReviewCluster>()) }
    var preparedRows by remember(mangaId, selectedSource, longOnly) { mutableStateOf<List<ReviewRows>?>(null) }
    val preparing = preparedRows != reviewRows
    LaunchedEffect(mangaId, reviewRows, selectedSource, longOnly, active) {
        if (!active || !preparing) return@LaunchedEffect
        val prepared = withContext(Dispatchers.Default) {
            prepareReviewClusters(reviewRows, selectedSource, longOnly)
        }
        // Keep new arrivals at the top only while the reader is still parked there.
        // Once they scroll into older comments, retain the existing item key and offset.
        val keepNewestVisible = !listState.isScrollInProgress &&
            listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset == 0
        // Cancelled inputs cannot replace the current filter. Existing rows remain during an append.
        clusters = prepared
        preparedRows = reviewRows
        if (prepared.isNotEmpty() && keepNewestVisible) listState.requestScrollToItem(0)
    }
    val nearEnd by remember(listState) {
        derivedStateOf {
            val info = listState.layoutInfo
            info.totalItemsCount > 0 &&
                (info.visibleItemsInfo.lastOrNull()?.index ?: -1) >= info.totalItemsCount - 4
        }
    }
    val relevantSources = remember(sources, selectedSource) {
        sources.filter { it.hasWorkReviews && (selectedSource == null || it.id == selectedSource) }
    }
    val nextSources = remember(relevantSources) {
        relevantSources.filter { it.status == ReviewStatus.READY && it.nextPage != null &&
            !it.loadingMore && it.reviewsError == null }
            .sortedBy { it.reviews.size }
    }
    val relevantBusy = preparing || relevantSources.any { it.loadingMore } ||
        (loading && (selectedSource == null || relevantSources.isEmpty()))
    // Request one next page per ready source. Ignore unrelated slow sources and pause
    // while the filter obscures the feed or its new rows haven't been grouped yet.
    val canPage = acceptsInput && !filterOpen && !filterPresent && !preparing && nearEnd &&
        (clusters.isNotEmpty() || (!longOnly && selectedSource == null))
    LaunchedEffect(mangaId, canPage, nextSources) {
        if (canPage) nextSources.forEach { onMore(it.id) }
    }
    val unavailableSources = remember(relevantSources) { relevantSources.filter {
        it.status == ReviewStatus.UNAVAILABLE || it.reviewsError != null
    } }
    val allUnavailable = relevantSources.isNotEmpty() && unavailableSources.size == relevantSources.size
    val arrival = rememberCommentArrival(Triple(mangaId, openRevision, selectedSource), clusters.isNotEmpty())
    val loadingVisible = rememberDelayedBusy(relevantBusy && active)
    val resetPosition = { scope.launch { listState.scrollToItem(0) }; Unit }
    Box(modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().then(if (captureBackdrop && (filterOpen || filterPresent) && acceptsInput)
            Modifier.mangaHazeSource(backdrop) else Modifier)) {
            DetailCommentFilter(backdrop, sources, selectedSource, longOnly, hidePromotions,
                visible = filterOpen && acceptsInput, onPresenceChange = { filterPresent = it },
                onSelect = { selectedSource = it; resetPosition() },
                onLongOnly = { longOnly = it; resetPosition() },
                onHidePromotions = { hidePromotions = it; resetPosition() },
                onRetry = onRetry, onMatch = onMatch, onDismiss = onFilterDismiss)
            val desktop = platformKind == PlatformKind.DESKTOP
            Box(Modifier.weight(1f).fillMaxWidth()) {
                LazyColumn(state = listState, userScrollEnabled = acceptsInput,
                    modifier = Modifier.align(Alignment.TopCenter).widthIn(max = 756.dp).fillMaxSize().motionInputGate(acceptsInput),
                    contentPadding = PaddingValues(start = 16.dp, end = if (desktop) 28.dp else 16.dp, bottom = bottomPadding)) {
                    itemsIndexed(clusters, key = { _, cluster -> cluster.key }) { index, cluster ->
                        Box(Modifier.commentEntry(index, arrival)) {
                            CuratedReviewCluster(mangaId, cluster, sourcesById, hidePromotions, loadReplies, inlineReplies)
                        }
                    }
                    item("mixed-footer") {
                        Column(Modifier.fillMaxWidth()) {
                            when {
                                relevantBusy && clusters.isEmpty() -> CommentListSkeleton()
                                relevantBusy -> if (loadingVisible) SmallLoading() else Spacer(Modifier.height(44.dp))
                                clusters.isEmpty() && unavailableSources.isNotEmpty() ->
                                    CommentUnavailableNotice(unavailableSources, allUnavailable, onRetry)
                                clusters.isEmpty() -> Text(if (selectedSource != null || longOnly) "暂没有符合筛选的评论" else "还没有可显示的评论",
                                    color = CommunityMuted, fontSize = 12.sp, modifier = Modifier.padding(vertical = 18.dp))
                                unavailableSources.isNotEmpty() -> CommentUnavailableNotice(unavailableSources, allUnavailable, onRetry)
                            }
                            if (clusters.isEmpty() && nextSources.isNotEmpty() && !relevantBusy && !canPage) {
                                TextButton(onClick = { nextSources.forEach { onMore(it.id) } }) { Text("继续查找评论", color = CommunityMuted) }
                            }
                        }
                    }
                }
                if (desktop && active) DesktopVerticalScrollbar(listState, Modifier.align(Alignment.CenterEnd).fillMaxHeight()
                    .motionInputGate(acceptsInput))
            }
        }
    }
}

/** A quiet first frame; subsequent pages keep their existing anchors and only a small footer. */
@Composable
internal fun CommentListSkeleton(tone: Color = CommunityMuted) {
    Column(Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = "正在读取评论" }) {
        repeat(3) { index ->
            Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MediaCoverLoading(Modifier.size(30.dp).clip(CircleShape))
                Column(Modifier.weight(1f).padding(top = 3.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Spacer(Modifier.fillMaxWidth(.30f).height(10.dp).background(tone.copy(alpha = .13f), CircleShape))
                    Spacer(Modifier.fillMaxWidth(if (index == 1) .64f else .90f).height(10.dp)
                        .background(tone.copy(alpha = .08f), CircleShape))
                }
            }
        }
    }
}

@Composable
private fun CuratedReviewCluster(
    mangaId: String,
    cluster: ReviewCluster,
    sources: Map<String, ReviewSource>,
    hidePromotions: Boolean,
    loadReplies: suspend (ReviewSource, MangaReview, Int) -> ReviewPage,
    inlineReplies: ((ReviewSource, MangaReview) -> List<MangaReview>?)?,
) {
    var revealPromotion by rememberSaveable(mangaId, cluster.key) { mutableStateOf(false) }
    var showSimilar by rememberSaveable(mangaId, cluster.key) { mutableStateOf(false) }
    val concealed = hidePromotions && cluster.promotion && !revealPromotion
    val motion = LocalMotionEnabled.current
    val resize = if (cluster.rows.size > 1 || cluster.promotion) Modifier.animateContentSize(
        animationSpec = if (motion) tween(MangaMotion.Enter, easing = MangaMotion.EnterEasing) else snap()) else Modifier
    Column(Modifier.fillMaxWidth().then(resize)) {
        if (concealed) {
            Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).clickable(role = Role.Button,
                onClickLabel = "展开疑似推广原文") { revealPromotion = true }.padding(horizontal = 4.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Outlined.VisibilityOff, null, tint = CommunityMuted.copy(alpha = .6f), modifier = Modifier.size(15.dp))
                Text("疑似推广" + if (cluster.rows.size > 1) " · 相似内容 ${cluster.rows.size} 条" else " · 点击查看原文",
                    color = CommunityMuted, fontSize = 12.sp, modifier = Modifier.weight(1f))
                CommentSourceBadge(cluster.rows.first().sourceId)
                Icon(Icons.Outlined.ChevronRight, null, tint = CommunityMuted, modifier = Modifier.size(15.dp))
            }
        } else {
            val shown = if (showSimilar) cluster.rows else cluster.rows.take(1)
            shown.forEach { row -> key(row.stableKey()) {
                sources[row.sourceId]?.takeIf { it.subjectId == row.subjectId }?.let { source ->
                    CommunityDiscussionComment(source, row.review, loadReplies, comfortable = true,
                        previewCopyWorkReplies = source.id == "copy" && row.review.kind == ReviewKind.COMMENT,
                        inlineReplySnapshot = inlineReplies?.invoke(source, row.review))
                }
            } }
            if (cluster.rows.size > 1 || hidePromotions && cluster.promotion) Row(
                Modifier.padding(start = ComfortableCommentInset), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (cluster.rows.size > 1) TextButton(onClick = { showSimilar = !showSimilar },
                    modifier = Modifier.weight(1f, fill = false), contentPadding = PaddingValues(0.dp)) {
                    Text(if (showSimilar) "收起相似内容" else "相似内容 ${cluster.rows.size} 条",
                        color = CommunityMuted, fontSize = 12.sp, lineHeight = 16.sp)
                }
                if (hidePromotions && cluster.promotion) TextButton(onClick = { revealPromotion = false },
                    contentPadding = PaddingValues(0.dp)) {
                    Text("折叠推广", color = CommunityMuted, fontSize = 12.sp, lineHeight = 16.sp)
                }
            }
        }
    }
}

/** Failed retrieval stays distinct from an empty discussion, with details disclosed on demand. */
@Composable
private fun CommentUnavailableNotice(sources: List<ReviewSource>, allUnavailable: Boolean,
    onRetry: (String) -> Unit) {
    var expanded by rememberSaveable(sources.map { it.id }) { mutableStateOf(false) }
    val motion = LocalMotionEnabled.current
    val busy = sources.any { it.loadingMore }
    val interaction = remember { MutableInteractionSource() }
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).clip(RoundedCornerShape(8.dp))
                .clickable(interactionSource = interaction, indication = null, role = Role.Button,
                    onClickLabel = if (expanded) "收起失败原因" else "查看失败原因",
                    onClick = { expanded = !expanded })
                .motionPress(interaction, pressedScale = .99f)
                .padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                Icon(Icons.Outlined.ErrorOutline, null, Modifier.size(15.dp), tint = CommunityMuted)
                Text(if (allUnavailable) "评论暂时无法读取" else "部分评论来源暂不可用",
                    color = CommunityMuted, fontSize = 12.sp, modifier = Modifier.weight(1f))
                Icon(if (expanded) Icons.Outlined.KeyboardArrowUp else Icons.Outlined.KeyboardArrowDown,
                    null, Modifier.size(15.dp), tint = CommunityMuted)
            }
            MotionIconButton(onClick = { sources.forEach { onRetry(it.id) } }, enabled = !busy) {
                Icon(Icons.Outlined.Refresh, "重试${sources.size}个不可用评论来源",
                    Modifier.size(18.dp), tint = CommunityMuted)
            }
        }
        AnimatedVisibility(expanded,
            enter = expandVertically(tween(if (motion) MangaMotion.Content else 0)) +
                fadeIn(tween(if (motion) MangaMotion.Quick else 0)),
            exit = shrinkVertically(tween(if (motion) MangaMotion.Content else 0)) +
                fadeOut(tween(if (motion) MangaMotion.Quick else 0))) {
            Column(Modifier.fillMaxWidth().motionInputGate(expanded)) {
                sources.forEach { source -> key(source.id) { CommentLoadNotice(source, onRetry) } }
            }
        }
    }
}

/** Source-specific recovery is disclosed inside the existing comment filter. */
@Composable
internal fun CommentLoadNotice(source: ReviewSource, onRetry: (String) -> Unit) {
    val content = if (source.hasWorkReviews) "评论" else "条目资料"
    val message = source.reviewsError?.takeIf(String::isNotBlank)
        ?: source.message.takeIf { source.status == ReviewStatus.UNAVAILABLE && it.isNotBlank() }
        ?: "${content}暂时无法读取，请稍后重试。"
    var expanded by rememberSaveable(source.id, message) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().animateContentSize(
        animationSpec = if (LocalMotionEnabled.current) tween(MangaMotion.Quick) else snap(),
    )) {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CommentSourceBadge(source.id)
            Row(Modifier.weight(1f).clip(RoundedCornerShape(8.dp))
                .clickable(role = Role.Button,
                    onClickLabel = if (expanded) "收起失败原因" else "查看失败原因") { expanded = !expanded }
                .padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(if (source.loadingMore) "正在重新读取$content" else "${content}暂时无法读取",
                    color = CommunityMuted, fontSize = 12.sp, modifier = Modifier.weight(1f))
                MotionSwap(expanded, Modifier.size(16.dp)) { open ->
                    Icon(if (open) Icons.Outlined.KeyboardArrowUp else Icons.Outlined.KeyboardArrowDown,
                        null, tint = CommunityMuted, modifier = Modifier.size(16.dp))
                }
            }
            MotionIconButton(onClick = { onRetry(source.id) }, enabled = !source.loadingMore) {
                Icon(Icons.Outlined.Refresh, "重新读取$content", tint = CommunityMuted,
                    modifier = Modifier.size(18.dp))
            }
        }
        if (expanded) Text(message, color = CommunityMuted, fontSize = 12.sp, lineHeight = 18.sp,
            modifier = Modifier.padding(bottom = 10.dp))
    }
}

/** Only an explicit choice can add reviews for an uncertain title match. */
@Composable
internal fun CommentMatchChoice(source: ReviewSource, onMatch: (String, String) -> Unit) {
    val content = if (source.hasWorkReviews) "评论" else "条目资料"
    var expanded by rememberSaveable(source.id, source.candidates) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().animateContentSize(
        animationSpec = if (LocalMotionEnabled.current) tween(MangaMotion.Quick) else snap(),
    )) {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(8.dp))
            .clickable(enabled = !source.loadingMore, role = Role.Button,
                onClickLabel = if (expanded) "收起漫画选择" else "选择对应漫画以查看$content") { expanded = !expanded },
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CommentSourceBadge(source.id)
            Text(if (source.loadingMore) "正在读取$content" else "选择对应漫画以查看$content",
                color = CommunityMuted, fontSize = 12.sp, modifier = Modifier.weight(1f))
            MotionSwap(expanded, Modifier.size(32.dp)) { open ->
                Icon(if (open) Icons.Outlined.KeyboardArrowUp else Icons.Outlined.KeyboardArrowDown,
                    null, tint = CommunityMuted, modifier = Modifier.size(16.dp))
            }
        }
        if (expanded) {
            source.candidates.forEach { candidate ->
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(9.dp))
                    .clickable(enabled = !source.loadingMore, role = Role.Button,
                        onClickLabel = "选择${candidate.title}") {
                        expanded = false
                        onMatch(source.id, candidate.id)
                    }.padding(horizontal = 8.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(candidate.title, fontFamily = mangaFontFamily(MangaFontScene.WORK_TITLE), color = CommunityWhite, fontSize = 12.sp,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                        if (candidate.subtitle.isNotBlank()) Text(candidate.subtitle,
                            color = CommunityMuted, fontSize = 10.sp, lineHeight = 15.sp,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    Icon(Icons.Outlined.ChevronRight, null, tint = CommunityMuted,
                        modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}

@Composable
internal fun CommentSourceBadge(sourceId: String) {
    val onLight = MaterialTheme.colorScheme.background.luminance() > .5f
    val accent = reviewSourceAccent(sourceId, !onLight)
    val name = when (sourceId) {
        "copy" -> "拷贝"; "bangumi" -> "bgm"; "anilist" -> "AniList"
        else -> dev.mangaflow.data.ReviewProviders.find(sourceId)?.mark ?: providerName(sourceId)
    }
    Text(name, modifier = Modifier.widthIn(max = 72.dp)
        .semantics { contentDescription = "评论来自" + providerName(sourceId) },
        color = accent, fontSize = 10.sp, lineHeight = 13.sp,
        fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun CommentFailure(message: String, busy: Boolean, retry: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(message, color = CommunityMuted, fontSize = 12.sp, lineHeight = 19.sp, modifier = Modifier.weight(1f))
        IconButton(onClick = retry, enabled = !busy) {
            Icon(Icons.Outlined.Refresh, "重新读取评论", tint = CommunityMuted, modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
private fun SmallLoading() {
    Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
        CircularProgressIndicator(Modifier.size(14.dp), color = CommunityMuted, strokeWidth = 1.5.dp)
        Text("正在读取评论", color = CommunityMuted, style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
fun CommunityComment(
    review: MangaReview,
    modifier: Modifier = Modifier,
    foreground: Color = MaterialTheme.colorScheme.onSurface,
    muted: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    sourceId: String? = null,
) {
    CommentContent(review, modifier, foreground, muted, showReplyCount = true,
        sourceId = sourceId)
}

private enum class CommentPresentation { HIDDEN, PREVIEW, EXPANDED }

private val ComfortableCommentInset = 42.dp

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CommentContent(
    review: MangaReview,
    modifier: Modifier,
    foreground: Color,
    muted: Color,
    showReplyCount: Boolean,
    sourceId: String? = null,
    comfortable: Boolean = false,
    compactReply: Boolean = false,
    replyControl: (@Composable () -> Unit)? = null,
) {
    val desktop = platformKind == PlatformKind.DESKTOP
    val text = review.body.ifBlank { review.summary }.trim()
    val reviewHeading = review.summary.trim().takeIf {
        review.kind == ReviewKind.REVIEW && review.body.isNotBlank() && it.isNotBlank() && it != text
    }
    val translationText = remember(reviewHeading, text) {
        reviewHeading?.let { "$it\n\n$text" } ?: text
    }
    val conceal = review.spoiler || (!comfortable && review.kind == ReviewKind.REVIEW)
    // A long review has one visibility owner: revealing it also expands the full body.
    var presentation by rememberSaveable(sourceId, review.id, review.url, conceal) {
        mutableStateOf(if (conceal) CommentPresentation.HIDDEN else CommentPresentation.PREVIEW)
    }
    val revealed = presentation != CommentPresentation.HIDDEN
    val expanded = presentation == CommentPresentation.EXPANDED
    var overflows by remember(text) { mutableStateOf(false) }
    var headingOverflows by remember(reviewHeading) { mutableStateOf(false) }
    val expandable = revealed && (conceal || overflows || headingOverflows || expanded)
    val toggleContent = {
        presentation = when (presentation) {
            CommentPresentation.HIDDEN, CommentPresentation.PREVIEW -> CommentPresentation.EXPANDED
            CommentPresentation.EXPANDED -> if (conceal) CommentPresentation.HIDDEN else CommentPresentation.PREVIEW
        }
    }
    val hasForeignText = remember(translationText) { hasForeignCommentText(translationText) }
    val canTranslate = revealed && hasForeignText
    val contentInteraction = remember(review.id, sourceId) { MutableInteractionSource() }
    val context = LocalContext.current
    var clipboardResult by remember(sourceId, review.id, translationText) { mutableStateOf<Boolean?>(null) }
    var clipboardRequest by remember(sourceId, review.id, translationText) { mutableIntStateOf(0) }
    if (desktop && clipboardResult != null) {
        val accessibility = LocalAccessibilityManager.current
        LaunchedEffect(clipboardRequest, accessibility) {
            delay(accessibility?.calculateRecommendedTimeoutMillis(2800L, containsText = true) ?: 2800L)
            clipboardResult = null
        }
    }
    val actions = if (desktop && revealed && translationText.isNotBlank()) listOf(
        DesktopMenuAction("复制评论原文") {
            clipboardResult = copyText(context, "评论原文", translationText)
            clipboardRequest++
        },
    ) else emptyList()
    val motion = LocalMotionEnabled.current
    Row(modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(if (comfortable) 10.dp else 8.dp)) {
        CommentAvatar(review, foreground, size = if (compactReply) 24.dp else if (comfortable) 32.dp else 28.dp)
        Column(Modifier.weight(1f)) {
            if (desktop) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                FlowRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(review.author.ifBlank { "未署名" }, Modifier.align(Alignment.CenterVertically),
                        color = foreground, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (sourceId != null) Box(Modifier.align(Alignment.CenterVertically)) { CommentSourceBadge(sourceId) }
                    if (review.date.isNotBlank() || clipboardResult != null) {
                        val result = clipboardResult
                        val announcement = when (result) {
                            true -> "已复制评论原文"
                            false -> "暂时无法复制评论"
                            null -> review.date
                        }
                        Box(Modifier.align(Alignment.CenterVertically).clearAndSetSemantics {
                            contentDescription = announcement
                            if (result != null) liveRegion = LiveRegionMode.Polite
                        }) {
                            MotionSwap(result, scaleContent = false) { shown ->
                                val label = when (shown) {
                                    true -> "已复制原文"
                                    false -> "复制失败"
                                    null -> compactCommentDate(review.date)
                                }
                                Text(label, color = when (shown) {
                                    true -> mangaStatusColors().success
                                    false -> MaterialTheme.colorScheme.error
                                    null -> muted
                                }, style = mangaMetricValueStyle(12.sp, 18.sp))
                            }
                        }
                    }
                }
                if (actions.isNotEmpty()) DesktopMoreButton(actions, "评论操作")
            } else Row(Modifier.fillMaxWidth().heightIn(min = 18.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(review.author.ifBlank { "未署名" }, color = foreground, fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f))
                if (sourceId != null) CommentSourceBadge(sourceId)
                if (review.date.isNotBlank()) Text(compactCommentDate(review.date), color = muted,
                    style = mangaMetricValueStyle(12.sp, 16.sp), fontWeight = FontWeight.Normal,
                    modifier = Modifier.widthIn(max = 90.dp).semantics { contentDescription = review.date },
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.height(if (compactReply) 2.dp else 4.dp))
            if (review.replyTo.isNotBlank()) {
                Text("回复 ${review.replyTo}", color = muted, fontSize = 11.sp, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(bottom = 3.dp))
            }
            Column(Modifier.fillMaxWidth().animateContentSize(
                animationSpec = if (motion) tween(MangaMotion.Enter, easing = MangaMotion.EnterEasing) else snap())
                .then(if (expandable && !desktop) Modifier.clickable(interactionSource = contentInteraction, indication = null,
                    role = Role.Button, onClickLabel = if (expanded) "收起评论" else "展开评论", onClick = toggleContent)
                    .motionPress(contentInteraction, pressedScale = .99f) else Modifier)) {
                if (!revealed) {
                    Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).clip(RoundedCornerShape(9.dp))
                        .background(foreground.copy(alpha = .045f)).clickable(role = Role.Button,
                            onClickLabel = "展开完整评论", onClick = toggleContent)
                        .padding(horizontal = 10.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.VisibilityOff, null, tint = muted, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(if (review.kind == ReviewKind.REVIEW) "展开长评 · 可能涉及后续剧情" else "含剧透，点按查看",
                            color = muted, fontSize = 12.sp, lineHeight = 19.sp, modifier = Modifier.weight(1f))
                        Icon(Icons.Outlined.ChevronRight, null, tint = muted, modifier = Modifier.size(15.dp))
                    }
                } else {
                    val body: @Composable () -> Unit = {
                        Column {
                            if (reviewHeading != null) {
                                Text(reviewHeading, fontFamily = mangaFontFamily(MangaFontScene.READING), color = foreground,
                                    fontSize = if (comfortable) 18.sp else 15.sp, lineHeight = if (comfortable) 25.sp else 22.sp,
                                    fontWeight = FontWeight.SemiBold, maxLines = if (expanded) Int.MAX_VALUE else 2,
                                    overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(bottom = 5.dp),
                                    onTextLayout = { if (!expanded) headingOverflows = it.hasVisualOverflow })
                            }
                            Text(text, fontFamily = mangaFontFamily(MangaFontScene.READING), color = foreground.copy(alpha = .95f),
                                fontSize = if (comfortable) 15.sp else 14.sp, lineHeight = if (comfortable) 24.sp else 21.sp,
                                maxLines = if (expanded) Int.MAX_VALUE else if (comfortable) {
                                    if (review.kind == ReviewKind.REVIEW) 5 else 4
                                } else 3, overflow = TextOverflow.Ellipsis,
                                onTextLayout = { if (!expanded) overflows = it.hasVisualOverflow })
                        }
                    }
                    if (desktop) SelectionContainer { body() } else body()
                }
            }
            val hasFeedback = (review.upVotes ?: 0) > 0 || (review.downVotes ?: 0) > 0 ||
                expandable || replyControl != null || canTranslate || (showReplyCount && (review.replyCount ?: 0) > 0)
            if (hasFeedback) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                FlowRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (replyControl != null) Box(Modifier.align(Alignment.CenterVertically)) { replyControl() }
                    if (expandable) {
                        val unfold = animateFloatAsState(if (expanded) 1f else 0f,
                            if (motion) spring(MangaMotion.PressDamping, MangaMotion.GestureStiffness) else snap(),
                            label = "comment-body-unfold")
                        val label = when {
                            !expanded -> "展开全文"
                            review.spoiler -> "隐藏剧透"
                            review.kind == ReviewKind.REVIEW -> "收起长评"
                            else -> "收起全文"
                        }
                        TextButton(onClick = toggleContent, contentPadding = PaddingValues(0.dp),
                            modifier = Modifier.align(Alignment.CenterVertically).heightIn(min = 44.dp)) {
                            Text(label, color = muted, fontSize = 12.sp)
                            Icon(Icons.Outlined.KeyboardArrowDown, null, Modifier.size(15.dp).graphicsLayer {
                                rotationZ = 180f * unfold.value
                            }, tint = muted)
                        }
                    }
                    review.upVotes?.takeIf { it > 0 }?.let {
                        Text(mangaNumberText("${review.positiveVoteLabel} $it"), color = muted, fontSize = 11.sp,
                            modifier = Modifier.align(Alignment.CenterVertically).padding(vertical = 3.dp))
                    }
                    review.downVotes?.takeIf { it > 0 }?.let {
                        Text(mangaNumberText("踩 $it"), color = muted, fontSize = 11.sp,
                            modifier = Modifier.align(Alignment.CenterVertically).padding(vertical = 3.dp))
                    }
                    if (showReplyCount && (review.replyCount ?: 0) > 0) {
                        Text(mangaNumberText("${review.replyCount} 条回复"), color = muted, fontSize = 11.sp,
                            modifier = Modifier.align(Alignment.CenterVertically).padding(vertical = 3.dp))
                    }
                }
                if (canTranslate) CommentTranslationAction(translationText, muted)
            }
        }
    }
}

/** A quiet circle stays visible while loading and behind transparent portraits. */
@Composable
internal fun CommentAvatar(review: MangaReview, foreground: Color, size: Dp = 28.dp) {
    val context = LocalContext.current
    var failed by remember(review.avatarUrl) { mutableStateOf(false) }
    val desktop = platformKind == PlatformKind.DESKTOP
    val colors = MaterialTheme.colorScheme
    val tone = if (desktop) lerp(foreground, when (review.author.hashCode().ushr(1) % 4) {
        0 -> colors.primary
        1 -> colors.tertiary
        2 -> colors.secondary
        else -> foreground
    }, .44f) else foreground
    Box(Modifier.size(size).clip(CircleShape).background(tone.copy(alpha = if (desktop) .12f else .075f))
        .clearAndSetSemantics {}, contentAlignment = Alignment.Center) {
        if (review.avatarUrl.isNotBlank() && !failed) {
            val motion = LocalMotionEnabled.current
            val request = remember(review.avatarUrl, context, motion) {
                ImageRequest.Builder(imagePlatformContext(context)).data(review.avatarUrl).size(88)
                    .crossfade(if (motion) MangaMotion.Quick else 0).build()
            }
            AsyncImage(request, contentDescription = null, contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(), onError = { failed = true })
        }
    }
}

@Composable
internal fun CommunityDiscussionComment(
    source: ReviewSource,
    review: MangaReview,
    loadReplies: suspend (ReviewSource, MangaReview, Int) -> ReviewPage,
    foreground: Color = CommunityWhite,
    muted: Color = CommunityMuted,
    comfortable: Boolean = false,
    modifier: Modifier = Modifier,
    previewCopyWorkReplies: Boolean = false,
    copyReplyIdIsValid: (String) -> Boolean = { (it.toLongOrNull() ?: 0L) > 0L },
    inlineReplySnapshot: List<MangaReview>? = null,
) {
    // Complete inline snapshots come from the same episode response as the root comment.
    // Keep the disclosure count aligned even while its asynchronous feed ordering catches up.
    val presentedReview = inlineReplySnapshot?.let {
        review.copy(replyCount = it.size.takeIf { size -> size > 0 })
    } ?: review
    val hasReplies = ((source.id == "copy" && review.kind == ReviewKind.COMMENT) || source.supportsReplies) &&
        source.subjectId.isNotBlank() && (presentedReview.replyCount ?: if (presentedReview.canLoadReplies) 1 else 0) > 0
    Column(modifier.widthIn(max = if (comfortable) 684.dp else Dp.Infinity)
        .fillMaxWidth().padding(top = if (comfortable) 10.dp else 8.dp, bottom = if (hasReplies) 1.dp else 7.dp)) {
        val parent: @Composable ((@Composable () -> Unit)?) -> Unit = { control ->
            CommentContent(presentedReview, Modifier, foreground, muted,
                showReplyCount = !hasReplies, sourceId = source.id, comfortable = comfortable, replyControl = control)
        }
        if (hasReplies) {
            key(source.id, source.subjectId, review.id, review.url, source.externalIds) {
                CommentReplies(source, presentedReview, loadReplies, foreground, muted,
                    leadingInset = if (comfortable) ComfortableCommentInset else 36.dp, parent = parent,
                    previewCopyWorkReplies = previewCopyWorkReplies, copyReplyIdIsValid = copyReplyIdIsValid,
                    inlineReplySnapshot = inlineReplySnapshot)
            }
        } else parent(null)
    }
}

@Composable
private fun CommentReplies(
    source: ReviewSource,
    review: MangaReview,
    loadReplies: suspend (ReviewSource, MangaReview, Int) -> ReviewPage,
    foreground: Color,
    muted: Color,
    leadingInset: Dp,
    parent: @Composable ((@Composable () -> Unit)?) -> Unit,
    previewCopyWorkReplies: Boolean,
    copyReplyIdIsValid: (String) -> Boolean,
    inlineReplySnapshot: List<MangaReview>?,
) {
    var expanded by remember { mutableStateOf(false) }
    var rows by remember { mutableStateOf<List<MangaReview>>(emptyList()) }
    var arriving by remember { mutableStateOf(emptySet<String>()) }
    var nextPage by remember { mutableStateOf<Int?>(null) }
    var loaded by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var failedPage by remember { mutableIntStateOf(0) }
    var requestVersion by remember { mutableIntStateOf(0) }
    var request by remember { mutableStateOf<Job?>(null) }
    val scope = rememberCoroutineScope()
    val fetchReplies by rememberUpdatedState(loadReplies)
    val acceptsCopyReplyId by rememberUpdatedState(copyReplyIdIsValid)
    val previews = if (previewCopyWorkReplies) remember(source.subjectId, review.id) {
        CopyWorkReplyPreviews(source, review.id, scope, { rows }, { expanded }, { acceptsCopyReplyId(it) }) { subject, row, page ->
            fetchReplies(subject, row, page)
        }
    } else null
    val motion = LocalMotionEnabled.current
    val animateReplies by rememberUpdatedState(motion)
    val direction = if (LocalLayoutDirection.current == LayoutDirection.Ltr) -1f else 1f

    fun load(page: Int) {
        if (busy) return
        // The first expansion activates inline replies; later episode publications
        // supply the displayed rows without restarting the request or disclosure.
        if (inlineReplySnapshot != null) {
            if (animateReplies && inlineReplySnapshot.isNotEmpty()) {
                arriving = inlineReplySnapshot.mapTo(linkedSetOf()) { it.id }
            }
            loaded = true
            return
        }
        val version = ++requestVersion
        busy = true
        error = null
        request = scope.launch {
            try {
                val result = fetchReplies(source, review, page)
                currentCoroutineContext().ensureActive()
                if (version == requestVersion) {
                    if (animateReplies && result.items.isNotEmpty()) {
                        val existing = rows.mapTo(hashSetOf()) { it.id }
                        arriving = result.items.mapTo(linkedSetOf()) { it.id } - existing
                    }
                    rows = (if (page == 0 && result.error == null) result.items else rows + result.items).distinctBy { it.id }
                    previews?.rootRowsChanged()
                    nextPage = result.nextPage
                    error = result.error
                    if (result.error != null) failedPage = page
                    loaded = true
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (failure: Exception) {
                if (version == requestVersion) {
                    error = failure.message ?: "暂时无法读取回复"
                    failedPage = page
                }
            } finally {
                if (version == requestVersion) busy = false
            }
        }
    }

    val arrival = if (arriving.isNotEmpty() && motion) remember(arriving) { Animatable(0f) } else null
    if (arriving.isNotEmpty()) LaunchedEffect(arrival, motion) {
        arrival?.animateTo(1f, tween(MangaMotion.Enter + MangaMotion.Content,
            easing = androidx.compose.animation.core.LinearEasing))
        arriving = emptySet()
    }
    val reveal = animateFloatAsState(if (expanded) 1f else 0f,
        if (motion) spring(MangaMotion.PressDamping, MangaMotion.GestureStiffness) else snap(),
        label = "comment-replies-hinge")
    val interaction = remember { MutableInteractionSource() }
    val accent = MaterialTheme.colorScheme.primary
    val disclosure = remember { BringIntoViewRequester() }
    fun toggle() {
        expanded = !expanded
        if (expanded && !loaded) load(0)
        else if (!expanded) {
            requestVersion++
            request?.cancel()
            busy = false
            arriving = emptySet()
            previews?.close()
        }
    }
    parent {
        val label = if (expanded) "收起回复" else review.replyCount?.let { "$it 条回复" } ?: "查看回复"
        Row(Modifier.bringIntoViewRequester(disclosure)
            .semantics { stateDescription = if (expanded) "回复已展开" else "回复已收起" }
            .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = ::toggle)
            .motionPress(interaction, pressedScale = .96f)
            .heightIn(min = 44.dp).drawBehind {
                val amount = reveal.value.coerceIn(0f, 1f)
                val sign = if (layoutDirection == LayoutDirection.Ltr) 1f else -1f
                val start = if (sign > 0) 0f else size.width
                val x = start - sign * leadingInset.toPx() * .5f
                val ink = accent.copy(alpha = .20f + .48f * amount)
                drawLine(ink, Offset(x, center.y), Offset(start - sign * 6.dp.toPx(), center.y),
                    1.5.dp.toPx(), cap = StrokeCap.Round)
                if (amount > 0f) drawLine(ink, Offset(x, center.y), Offset(x, center.y * (1f + amount)),
                    1.5.dp.toPx(), cap = StrokeCap.Round)
                drawCircle(accent.copy(alpha = .48f + .52f * amount), (1.5f + amount * 1.5f).dp.toPx(), Offset(x, center.y))
            }, verticalAlignment = Alignment.CenterVertically) {
            Text(mangaNumberText(label), color = if (expanded) accent else muted, fontSize = 12.sp,
                lineHeight = 17.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.width(3.dp))
            Icon(Icons.Outlined.KeyboardArrowDown, null, tint = if (expanded) accent else muted,
                modifier = Modifier.size(17.dp).graphicsLayer {
                    rotationZ = 180f * reveal.value
                    translationY = 4.dp.toPx() * kotlin.math.sin(reveal.value * kotlin.math.PI.toFloat())
                })
        }
    }
    AnimatedVisibility(expanded,
        enter = expandVertically(tween(if (motion) MangaMotion.Enter else 0,
            easing = MangaMotion.EnterEasing), expandFrom = Alignment.Top) + fadeIn(tween(if (motion) MangaMotion.Content else 0)),
        exit = shrinkVertically(tween(if (motion) MangaMotion.Exit else 0), shrinkTowards = Alignment.Top) +
            fadeOut(tween(if (motion) MangaMotion.Quick else 0))) {
        Column(Modifier.fillMaxWidth().motionInputGate(expanded)) {
            val visibleRows = if (loaded && inlineReplySnapshot != null) inlineReplySnapshot else rows
            val hasTail = error != null || busy || nextPage != null || visibleRows.isEmpty()
            val incoming = remember(arriving) { arriving.withIndex().associate { it.value to it.index } }
            val replyRow: @Composable (MangaReview, Int, Int?, CopyReplyOccurrence?) -> Unit = { reply, indent, rootIndex, occurrence ->
                key(source.subjectId, review.id, reply.id) {
                    val order = incoming[reply.id]
                    val entrance = if (arrival != null && order != null) Modifier.graphicsLayer {
                        val local = ((arrival.value - order.coerceAtMost(3) * .085f) / .745f).coerceIn(0f, 1f)
                        val rest = 1f - MangaMotion.EnterEasing.transform(local)
                        alpha = 1f - .72f * rest
                        translationX = direction * rest * 13.dp.toPx()
                        translationY = -rest * 6.dp.toPx()
                    } else Modifier
                    Box(Modifier.fillMaxWidth().padding(start = (indent * 12).dp)
                        .replyBranch(leadingInset, accent, rootIndex == visibleRows.lastIndex && !hasTail)
                        .padding(start = leadingInset, top = 6.dp, bottom = 8.dp)) {
                        val control: (@Composable () -> Unit)? = if (previews != null && occurrence != null && previews.supports(reply)) {
                            // A pressed action cannot follow a duplicate row to another branch.
                            { key(occurrence) { CopyWorkReplyControl(reply, occurrence, previews, muted, accent) } }
                        } else null
                        CommentContent(reply, entrance, foreground, muted, showReplyCount = control == null,
                            compactReply = true, replyControl = control)
                    }
                }
            }
            if (previews == null) visibleRows.forEachIndexed { index, reply -> replyRow(reply, 0, index, null) }
            else for (item in previews.items(rows)) when (item) {
                is CopyReplyItem.Row -> replyRow(item.review, item.indent, item.rootIndex, item.occurrence)
                is CopyReplyItem.Status -> key(source.subjectId, review.id, item.owner.occurrence, "copy-reply-status") {
                    CopyWorkReplyStatus(item, previews, leadingInset, muted, accent)
                }
            }
            if (hasTail) Box(Modifier.fillMaxWidth().replyBranch(leadingInset, accent, true)
                .padding(start = leadingInset).heightIn(min = 44.dp), contentAlignment = Alignment.CenterStart) {
                when {
                    busy -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CircularProgressIndicator(Modifier.size(14.dp), color = muted, strokeWidth = 1.5.dp)
                        Text("正在读取回复", color = muted, fontSize = 12.sp)
                    }
                    error != null -> CommentFailure(error.orEmpty(), false) { load(failedPage) }
                    nextPage != null -> TextButton(onClick = { nextPage?.let(::load) }, contentPadding = PaddingValues(0.dp)) {
                        Text("更多回复", color = accent, fontSize = 12.sp)
                    }
                    loaded -> Text("暂无回复", color = muted, fontSize = 12.sp)
                    else -> CommentFailure("未能读取回复", false) { load(0) }
                }
            }
            if (visibleRows.size >= 4) TextButton(onClick = {
                toggle()
                if (motion) scope.launch { disclosure.bringIntoView() }
            }, modifier = Modifier.padding(start = leadingInset),
                contentPadding = PaddingValues(0.dp)) {
                Icon(Icons.Outlined.KeyboardArrowUp, null, Modifier.size(16.dp))
                Text("收起回复", fontSize = 12.sp)
            }
        }
    }
}

@Composable
private fun CopyWorkReplyControl(review: MangaReview, occurrence: CopyReplyOccurrence,
    previews: CopyWorkReplyPreviews, muted: Color, accent: Color) {
    val open = previews.entry(occurrence)?.expanded == true
    val interaction = remember(occurrence) { MutableInteractionSource() }
    val count = "${review.replyCount} 条回复"
    val label = if (open) "收起 · $count" else count
    Row(Modifier.heightIn(min = 44.dp)
        .semantics { stateDescription = if (open) "该条回复已展开" else "该条回复已收起" }
        .clickable(interactionSource = interaction, indication = null, role = Role.Button,
            onClickLabel = if (open) "收起该条回复" else "查看该条回复", onClick = { previews.toggle(review, occurrence) })
        .motionPress(interaction, pressedScale = .97f), verticalAlignment = Alignment.CenterVertically) {
        Text(mangaNumberText(label), color = if (open) accent else muted, fontSize = 12.sp,
            lineHeight = 17.sp, fontWeight = FontWeight.Medium)
        Spacer(Modifier.width(3.dp))
        Icon(if (open) Icons.Outlined.KeyboardArrowUp else Icons.Outlined.KeyboardArrowDown, null,
            Modifier.size(16.dp), tint = if (open) accent else muted)
    }
}

@Composable
private fun CopyWorkReplyStatus(item: CopyReplyItem.Status, previews: CopyWorkReplyPreviews,
    leadingInset: Dp, muted: Color, accent: Color) {
    val preview = previews.entry(item.owner.occurrence) ?: return
    val notice = preview.request != null || preview.error != null || preview.nextPage != null || preview.rows.isEmpty()
    if (item.duplicates == 0 && !notice) return
    Column(Modifier.fillMaxWidth().padding(start = leadingInset + (item.indent * 12).dp)) {
        if (item.duplicates > 0) Text(mangaNumberText("${item.duplicates} 条已在本串显示"),
            color = muted, fontSize = 12.sp, modifier = Modifier.padding(vertical = 4.dp))
        when {
            preview.request != null -> Row(Modifier.heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CircularProgressIndicator(Modifier.size(14.dp), color = muted, strokeWidth = 1.5.dp)
                Text("正在读取该条回复", color = muted, fontSize = 12.sp)
            }
            preview.error != null -> CommentFailure(preview.error, false) { previews.retry(item.owner) }
            preview.nextPage != null -> TextButton(onClick = { previews.more(item.owner) },
                modifier = Modifier.heightIn(min = 44.dp), contentPadding = PaddingValues(0.dp)) {
                Text("更多回复", color = accent, fontSize = 12.sp)
            }
            preview.rows.isEmpty() && preview.loaded -> Text("来源没有返回该条回复", color = muted, fontSize = 12.sp,
                modifier = Modifier.padding(vertical = 4.dp))
            !preview.loaded -> CommentFailure("未能读取该条回复", false) { previews.retry(item.owner) }
        }
    }
}

private fun Modifier.replyBranch(inset: Dp, accent: Color, last: Boolean): Modifier = drawBehind {
    val sign = if (layoutDirection == LayoutDirection.Ltr) 1f else -1f
    val start = if (sign > 0) 0f else size.width
    val x = start + sign * inset.toPx() * .5f
    val y = minOf(size.height * .5f, 18.dp.toPx())
    val color = accent.copy(alpha = .32f)
    val width = 1.5.dp.toPx()
    drawLine(color, Offset(x, 0f), Offset(x, if (last) y else size.height), width, cap = StrokeCap.Round)
    drawLine(color, Offset(x, y), Offset(start + sign * (inset.toPx() - 5.dp.toPx()), y), width, cap = StrokeCap.Round)
    drawCircle(accent.copy(alpha = .62f), 2.dp.toPx(), Offset(x, y))
}

private fun providerName(id: String): String = when (id) {
    "copy" -> "拷贝"
    "bangumi" -> "Bangumi"
    "anilist" -> "AniList"
    "dantotsu" -> "Dantotsu"
    "jmcomic" -> "禁漫"
    "picacg" -> "哔咔"
    "mangaflow-webdav" -> "私有讨论"
    else -> dev.mangaflow.data.ReviewProviders.find(id)?.name ?: id
}

private fun compactCommentDate(date: String): String {
    val value = date.trim()
    return if (value.length >= 10 && value[4] == '-' && value[7] == '-' && value.take(4).all(Char::isDigit)) {
        if (value.take(4) == localToday().year.toString()) value.substring(5, 10) else value.take(10)
    } else value
}
