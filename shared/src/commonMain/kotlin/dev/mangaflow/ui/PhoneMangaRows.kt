package dev.mangaflow.ui

import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.SkipNext
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import dev.mangaflow.data.Manga
import dev.mangaflow.data.MangaRepository
import dev.mangaflow.data.federatedMangaIdentity
import dev.mangaflow.data.sourceDisplayName
import dev.mangaflow.storage.ReadingProgress
import dev.mangaflow.ui.motion.LocalMotionEnabled
import dev.mangaflow.ui.motion.LocalPlatformAccessibilityPreferences
import dev.mangaflow.ui.motion.LocalTouchExplorationEnabled
import dev.mangaflow.ui.motion.MangaMotion
import dev.mangaflow.ui.motion.MotionSwap
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.motion.motionPress
import kotlin.math.abs
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withTimeoutOrNull

internal val PhoneSearchCoverHeight = 102.dp
internal val PhoneSearchCoverFrame = Modifier.size(70.dp, PhoneSearchCoverHeight)

@Composable
internal fun PhoneSearchWait(show: Boolean, modifier: Modifier) {
    val ink = MaterialTheme.colorScheme.onSurface.copy(alpha = .07f)
    Column(modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = "正在查找漫画" },
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        repeat(2) {
            Row(Modifier.fillMaxWidth().padding(6.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Spacer(PhoneSearchCoverFrame.then(if (show) Modifier.background(ink, RoundedCornerShape(8.dp)) else Modifier))
                if (show) Column(Modifier.weight(1f).padding(top = 7.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    for (length in listOf(.78f, .42f, .58f)) {
                        Spacer(Modifier.fillMaxWidth(length).height(12.dp).background(ink, RoundedCornerShape(4.dp)))
                    }
                }
            }
        }
    }
}

/** A direct source, a tag alignment and an exact local continuation are three different actions. */
@Composable
internal fun PhoneSearchActions(
    manga: Manga, direct: List<Manga>, aligned: List<Manga>, tagSearch: Boolean,
    onSource: ((List<Manga>) -> Unit)?, resume: (@Composable () -> Unit)?,
    namedSearchSources: Boolean = false,
) {
    val groups = remember(direct, aligned) {
        (direct + aligned).distinctBy(::federatedMangaIdentity).groupBy { it.sourceId }
    }
    val directSources = remember(direct) { direct.mapTo(mutableSetOf()) { it.sourceId } }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (groups.isEmpty() || onSource == null) {
            MangaBrowseSource(manga, Modifier.weight(1f))
        } else Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()),
            verticalAlignment = Alignment.CenterVertically) {
            for ((source, entries) in groups) key(source) {
                val name = entries.first().sourceName.ifBlank { sourceDisplayName(source) }
                val linked = source !in directSources
                val action = when {
                    linked -> "查看$name 的同作品来源"
                    entries.size > 1 -> "选择$name 的 ${entries.size} 个结果"
                    tagSearch -> "打开$name 的标签命中结果"
                    else -> "打开$name 的搜索结果"
                }
                val touch = remember { MutableInteractionSource() }
                Row(Modifier.heightIn(min = 48.dp).widthIn(min = 48.dp)
                    .clickable(interactionSource = touch, indication = null, role = Role.Button,
                        onClickLabel = action, onClick = { onSource(entries) })
                    .motionPress(touch, pressedScale = .96f)
                    .semantics(mergeDescendants = true) { contentDescription = action }
                    .padding(end = if (namedSearchSources) 8.dp else 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    ChapterSourceLogo(source, name, Modifier.size(if (namedSearchSources) 14.dp else 17.dp), muted = true)
                    if (namedSearchSources || groups.size <= 2) Text(name, Modifier.widthIn(max = 78.dp), maxLines = 1,
                        overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (linked) Icon(Icons.Outlined.Link, null, Modifier.size(12.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (entries.size > 1) Text(entries.size.toString(), style = mangaMetricValueStyle())
                }
            }
        }
        resume?.invoke()
    }
}

private fun ReadingProgress.phonePageNumber(): String =
    detailReadingPage(this)?.let { "$it/$pageCount" } ?: "第${pageIndex.coerceAtLeast(0).toLong() + 1}页"

internal fun ReadingProgress.phoneResumeLocation(caption: String = chapterTitle): String {
    val page = phonePageNumber() + if (pageCount > 0) " 页" else ""
    return if (caption.isBlank()) page else "$page · $caption"
}

@Composable
internal fun PhoneShelfProgress(progress: ReadingProgress, width: Dp, fontScale: Float) {
    val colors = MaterialTheme.colorScheme
    val page = progress.phonePageNumber()
    val stack = width < (44 + page.length * 7).dp * fontScale
    Column(Modifier.fillMaxWidth().padding(top = 3.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        val chapter: @Composable (Modifier) -> Unit = { placement ->
            Text(progress.chapterTitle.ifBlank { "续读" }, placement, style = MaterialTheme.typography.labelMedium,
                color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        val number: @Composable () -> Unit = {
            Text(mangaNumberText(page), color = colors.primary, style = mangaMetricValueStyle(),
                maxLines = if (stack) 2 else 1, overflow = TextOverflow.Ellipsis)
        }
        if (stack) {
            chapter(Modifier.fillMaxWidth())
            number()
        } else Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            chapter(Modifier.weight(1f))
            number()
        }
        detailReadingFraction(progress)?.let { fraction ->
            ManagementProgressTrack(fraction, "本章阅读进度", colors.primary,
                Modifier.fillMaxWidth().height(2.dp), interpolateSteps = false)
        }
    }
}

@Composable
internal fun PhoneHistoryDate(label: String, count: Int, unit: String = "部") {
    val ink = MaterialTheme.colorScheme.onSurfaceVariant
    Row(Modifier.fillMaxWidth().padding(top = 13.dp, bottom = 4.dp).semantics(mergeDescendants = true) { heading() },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(mangaNumberText(label), style = MaterialTheme.typography.titleSmall, maxLines = 1)
        Spacer(Modifier.weight(1f).height(1.dp).background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = .56f)))
        Text(mangaNumberText("$count $unit"), style = MaterialTheme.typography.labelMedium, color = ink)
    }
}

private const val PhoneResumeRotationMillis = 6_000L
private data class ResumeCarouselReceipt(val index: Int, val key: String, val contact: Long)

/** Opens on the latest record, then keeps the selected work across updates to the recent list. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun PhoneResumeShelf(
    recent: List<ReadingProgress>, repository: MangaRepository, active: Boolean, onAll: () -> Unit,
    onContinue: (ReadingProgress) -> Unit, onHistory: (Manga) -> Unit,
    rotationPaused: Boolean, onRotationPaused: (Boolean) -> Unit, rotationViewportReady: () -> Boolean,
) {
    if (recent.isEmpty()) return
    val records = remember(recent) { recent.map(ReadingProgress::historyBookKey) }
    // Keep the pager so its stable page keys can carry the visible work across list updates.
    val pager = rememberPagerState { recent.size }
    // Cancel pending next-page animations when their target index belongs to the old list.
    val scope = key(records) { rememberCoroutineScope() }
    val motion = LocalMotionEnabled.current
    val touchExploration = LocalTouchExplorationEnabled.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val lifecycleState by lifecycle.currentStateAsState()
    val window = LocalWindowInfo.current
    val input = LocalInputModeManager.current
    val showRotation = recent.size > 1 && motion && !touchExploration
    val rotationEnabled by rememberUpdatedState(active && showRotation && !rotationPaused)
    val latestViewport by rememberUpdatedState(rotationViewportReady)
    val latestRecords by rememberUpdatedState(records)
    var touched by remember { mutableStateOf(false) }
    var contact by remember { mutableLongStateOf(0L) }
    var automaticMove by remember(pager) { mutableStateOf<Job?>(null) }
    fun canRotate() = rotationEnabled && latestRecords == records && latestViewport() &&
        lifecycleState.isAtLeast(Lifecycle.State.RESUMED) && window.isWindowFocused &&
        input.inputMode != InputMode.Keyboard && !touched
    LaunchedEffect(pager, records, lifecycle, window, input) {
        if (records.size < 2) return@LaunchedEffect
        fun receipt(): ResumeCarouselReceipt? {
            if (!canRotate() || pager.isScrollInProgress) return null
            val index = pager.settledPage
            val key = records.getOrNull(index) ?: return null
            // A list refresh may preserve the work at a different index on the next measure.
            if (pager.layoutInfo.visiblePagesInfo.none { it.index == index && it.key == key }) return null
            return ResumeCarouselReceipt(index, key, contact)
        }
        val idle = snapshotFlow { receipt() }
        while (true) {
            val settled = idle.first { it != null } ?: continue
            val interrupted = withTimeoutOrNull(PhoneResumeRotationMillis) {
                idle.first { it != settled }
                true
            } == true
            if (interrupted || receipt() != settled) continue
            supervisorScope {
                // A user's Pager mutation may cancel this movement without cancelling future idle cycles.
                val move = launch(start = CoroutineStart.UNDISPATCHED) {
                    pager.animateScrollToPage((settled.index + 1) % records.size,
                        animationSpec = spring(MangaMotion.GestureDamping, MangaMotion.GestureStiffness))
                }
                automaticMove = move
                val guard = launch {
                    snapshotFlow { canRotate() && contact == settled.contact }.first { !it }
                    move.cancel()
                }
                try { move.join() } finally {
                    guard.cancel()
                    if (automaticMove === move) automaticMove = null
                }
            }
        }
    }
    val observeTouch = if (recent.size > 1) Modifier.pointerInput(pager) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            touched = true
            automaticMove?.cancel()
            try {
                do { val event = awaitPointerEvent(PointerEventPass.Final) }
                while (event.changes.any { it.pressed })
            } finally {
                // Also reset on a short press that starts and ends between flow snapshots.
                contact++
                touched = false
            }
        }
    } else Modifier
    val accent = MaterialTheme.colorScheme.primary
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Column(Modifier.fillMaxWidth().then(observeTouch)) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val compact = maxWidth < 286.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
            val separateControls = showRotation && maxWidth < 236.dp
            val controls: @Composable () -> Unit = {
                if (recent.size > 1) {
                    if (showRotation) {
                        val action = if (rotationPaused) "开启继续阅读自动轮换" else "暂停继续阅读自动轮换"
                        MotionIconButton(onClick = {
                            contact++
                            onRotationPaused(!rotationPaused)
                        }, enabled = active, modifier = Modifier.size(48.dp), tooltip = action) {
                            Icon(if (rotationPaused) Icons.Outlined.PlayArrow else Icons.Outlined.Pause,
                                action, Modifier.size(18.dp))
                        }
                    }
                    val index = pager.settledPage.coerceIn(recent.indices)
                    val next = (index + 1) % recent.size
                    val label = "第 ${index + 1} 部，共 ${recent.size} 部。切换到${recent[next].manga.title}"
                    MotionTextButton(onClick = {
                        val previousAutoMove = automaticMove
                        if (active && (!pager.isScrollInProgress || previousAutoMove != null)) {
                            contact++
                            previousAutoMove?.cancel()
                            scope.launch {
                                previousAutoMove?.join()
                                if (motion) pager.animateScrollToPage(next, animationSpec =
                                    spring(MangaMotion.GestureDamping, MangaMotion.GestureStiffness))
                                else pager.scrollToPage(next)
                            }
                        }
                    }, enabled = active, modifier = Modifier.heightIn(min = 48.dp).drawBehind {
                        // Both ends follow the actual swipe, including a reversal before the page settles.
                        val inset = 7.dp.toPx()
                        val track = (size.width - 2f * inset).coerceAtLeast(1f)
                        val slot = track / recent.size
                        val at = if (motion) (pager.currentPage + pager.currentPageOffsetFraction)
                            .coerceIn(0f, recent.lastIndex.toFloat()) else index.toFloat()
                        val position = if (rtl) recent.lastIndex - at else at
                        val stretch = .55f * slot * abs(position - kotlin.math.round(position))
                        val h = 3.dp.toPx()
                        val y = size.height - h - 3.dp.toPx()
                        val ends = CornerRadius(h / 2f)
                        drawRoundRect(accent.copy(alpha = .15f), Offset(inset, y), Size(track, h), ends)
                        drawRoundRect(accent, Offset(inset + slot * position - stretch, y), Size(slot + 2f * stretch, h), ends)
                    }.semantics(mergeDescendants = true) {
                        contentDescription = label
                    }, contentPadding = PaddingValues(horizontal = 6.dp)) {
                        if (!compact) MotionSwap(index, scaleContent = false) { shown ->
                            Text(mangaNumberText("${shown + 1}/${recent.size}"), style = mangaMetricValueStyle())
                        }
                        Icon(Icons.Outlined.SkipNext, null, Modifier.padding(start = 3.dp).size(18.dp))
                    }
                }
            }
            Column(Modifier.fillMaxWidth()) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("继续阅读", Modifier.weight(1f).semantics { heading() }, style = browseTitleStyle(20.sp, 26.sp),
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (!separateControls) controls()
                    if (compact) MotionIconButton(onClick = onAll, enabled = active, modifier = Modifier.size(48.dp),
                        tooltip = "全部阅读记录") {
                        Icon(Icons.Outlined.History, "全部阅读记录", Modifier.size(20.dp))
                    } else MotionTextButton(onClick = onAll, enabled = active, contentPadding = PaddingValues(horizontal = 3.dp)) {
                        Text("阅读记录", style = MaterialTheme.typography.labelLarge, maxLines = 1)
                        Icon(Icons.AutoMirrored.Outlined.ArrowForward, null, Modifier.padding(start = 5.dp).size(15.dp))
                    }
                }
                if (separateControls) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically) { controls() }
            }
        }
        HorizontalPager(state = pager, modifier = Modifier.fillMaxWidth(), pageSpacing = 14.dp,
            userScrollEnabled = active && recent.size > 1, key = { records[it] }) { index ->
            val progress = recent[index]
            Box(Modifier.fillMaxWidth().graphicsLayer {
                if (motion && active) {
                    val offset = (index - pager.currentPage - pager.currentPageOffsetFraction).coerceIn(-1f, 1f)
                    val distance = abs(offset)
                    cameraDistance = 18.dp.toPx()
                    rotationY = (if (rtl) -12f else 12f) * offset
                    scaleX = 1f - .065f * distance
                    scaleY = scaleX
                    alpha = 1f - .25f * distance
                }
            }) {
                PhoneReadingRow(progress, repository, prominent = true, active = active && !pager.isScrollInProgress,
                    onContinue = onContinue, onHistory = { onHistory(progress.manga) })
            }
        }
    }
}

/** Keep the page number separate so that a long chapter title cannot ellipsize it away. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun PhoneReadingRow(
    progress: ReadingProgress, repository: MangaRepository, onContinue: (ReadingProgress) -> Unit,
    onHistory: () -> Unit, onManage: (() -> Unit)? = null, prominent: Boolean = false, active: Boolean = true,
) {
    val colors = MaterialTheme.colorScheme
    val contrast = LocalPlatformAccessibilityPreferences.current.increaseContrast
    val note = if (contrast) colors.onSurface else colors.onSurfaceVariant
    val large = LocalDensity.current.fontScale > 1.35f
    val touch = remember(progress.manga.id) { MutableInteractionSource() }
    val caption = progress.continueChapterCaption()
    val width = if (prominent) if (large) 64.dp else 86.dp else if (large) 46.dp else 55.dp
    val historyButton: @Composable () -> Unit = {
        MotionIconButton(onClick = onHistory, enabled = active, modifier = Modifier.size(48.dp),
            tooltip = "${progress.manga.title}的章节记录") {
            Icon(Icons.Outlined.History, "${progress.manga.title}的章节记录", Modifier.size(20.dp), tint = note)
        }
    }
    val paper = if (prominent) {
        val pigment = remember(progress.manga.coverUrl) { FeaturedCoverColors.get(progress.manga.coverUrl) } ?: colors.primary
        val tones = listOf(lerp(colors.surface, pigment, .15f), colors.surfaceContainerLow)
        val ink = if (LocalLayoutDirection.current == LayoutDirection.Rtl) tones.reversed() else tones
        if (contrast) Modifier.background(colors.surfaceContainerLow, RoundedCornerShape(17.dp))
        else Modifier.background(Brush.horizontalGradient(ink), RoundedCornerShape(17.dp))
    } else Modifier
    Row(Modifier.fillMaxWidth()
        .combinedClickable(interactionSource = touch, indication = null, role = Role.Button, enabled = active,
            onClickLabel = "继续阅读", onClick = { onContinue(progress) },
            onLongClickLabel = if (onManage != null) "管理阅读记录" else null, onLongClick = onManage)
        .motionPress(touch, enabled = active, pressedScale = .986f)
        .then(paper).padding(start = if (prominent) 11.dp else 0.dp, end = if (prominent) 3.dp else 0.dp,
            top = if (prominent) 11.dp else 8.dp, bottom = if (prominent) 11.dp else 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        MangaCover(progress.manga, repository, Modifier.size(width, width * 1.45f)
            .mangaCoverCard(if (prominent) 10.dp else 7.dp, shadowRadius = 5.dp))
        Column(Modifier.weight(1f).padding(start = if (prominent) 14.dp else 12.dp),
            verticalArrangement = Arrangement.spacedBy(if (prominent) 5.dp else 3.dp)) {
            Text(progress.manga.title, Modifier.padding(end = if (prominent) 8.dp else 0.dp),
                style = if (prominent) browseTitleStyle(19.sp, 24.sp) else browseTitleStyle(16.sp, 21.sp),
                color = colors.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (caption.isNotBlank()) Text(caption, Modifier.padding(end = 6.dp), color = note,
                style = MaterialTheme.typography.bodySmall, maxLines = if (large) 2 else 1, overflow = TextOverflow.Ellipsis)
            // The history action shares the footer, leaving the full title and chapter width available.
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        if (prominent) {
                            Icon(Icons.Outlined.PlayArrow, null, Modifier.size(17.dp), tint = colors.primary)
                            if (!large) Text("续读", color = colors.primary, style = MaterialTheme.typography.labelLarge)
                        }
                        Text(mangaNumberText(progress.phonePageNumber()), Modifier.weight(1f, fill = false),
                            color = if (prominent) colors.primary else note, style = mangaMetricValueStyle(),
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    detailReadingFraction(progress)?.let { done ->
                        ManagementProgressTrack(done, "本章阅读进度", colors.primary,
                            Modifier.fillMaxWidth().height(if (prominent) 3.dp else 2.dp), interpolateSteps = false)
                    }
                }
                if (prominent) historyButton()
            }
        }
        if (!prominent) historyButton()
    }
}
