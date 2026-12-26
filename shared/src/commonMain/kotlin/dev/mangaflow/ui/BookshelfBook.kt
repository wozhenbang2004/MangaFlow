package dev.mangaflow.ui

import dev.mangaflow.ui.platform.*

import dev.mangaflow.platform.*

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import dev.mangaflow.ui.motion.MotionBusyIndicator as CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import dev.mangaflow.data.Manga
import dev.mangaflow.data.MangaRepository
import dev.mangaflow.storage.ReadingProgress
import dev.mangaflow.storage.SavedResumeTarget
import dev.mangaflow.ui.motion.LocalMotionEnabled
import dev.mangaflow.ui.motion.LocalPlatformAccessibilityPreferences
import dev.mangaflow.ui.motion.motionFocusVisible
import dev.mangaflow.ui.motion.motionPress
import dev.mangaflow.ui.motion.MangaMotion
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The app's ordinary MangaCover with existing flat press, swipe and drag ownership. */
@Composable
internal fun BookshelfBook(
    manga: Manga,
    repository: MangaRepository,
    progress: ReadingProgress?,
    opening: Boolean,
    onOpen: () -> Unit,
    dragging: Boolean,
    deleteArmed: Boolean,
    onDragStart: (Offset) -> Unit,
    onDragMove: (Offset) -> Unit,
    onDragEnd: (Offset) -> Boolean,
    onDragCancel: () -> Unit,
    modifier: Modifier = Modifier,
    resumeTarget: SavedResumeTarget? = null,
    dragEnabled: Boolean = true,
    decodeSize: IntSize? = null,
    coverPlacement: String? = null,
    cloudChapterCaption: String? = null,
    cachedCopyProgressUnknown: Boolean = false,
    managing: Boolean = false,
) {
    val interaction = remember(manga.id) { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val focused = motionFocusVisible(interaction.collectIsFocusedAsState().value)
    val motion = LocalMotionEnabled.current
    val gesture = Modifier.shelfBookGesture(manga.id, interaction, dragging, deleteArmed, dragEnabled,
        onDragStart, onDragMove, onDragEnd, onDragCancel)
    val colors = MaterialTheme.colorScheme
    val readingState = resumeTarget?.let {
        "已采用拷贝进度，继续至 ${it.chapterTitle.ifBlank { "已保存章节" }}"
    } ?: progress?.let {
        "读至 ${it.chapterTitle.ifBlank { "已保存章节" }}，" +
            (detailReadingPage(it)?.let { page -> "第 $page 页，共 ${it.pageCount} 页" }
                ?: "第 ${it.pageIndex.coerceAtLeast(0).toLong() + 1} 页")
    } ?: cloudChapterCaption?.let { "拷贝进度：$it" }
        ?: if (cachedCopyProgressUnknown) "缓存收藏，阅读进度待确认" else "尚未阅读"

    Box(modifier.widthIn(min = 48.dp).heightIn(min = 64.dp)
        .then(gesture)
        .zIndex(if (dragging) 8f else if (pressed) 1f else 0f)
        .semantics(mergeDescendants = true) {
            contentDescription = manga.title
            stateDescription = if (opening) "正在打开，$readingState" else readingState
        }
        .clickable(interactionSource = interaction, indication = null, enabled = !dragging,
            role = Role.Button, onClickLabel = if (managing) "管理收藏"
                else if (resumeTarget != null || progress != null) "继续阅读" else "开始阅读",
            onClick = onOpen)) {
        val coverBounds = if (coverPlacement == null) Modifier.fillMaxSize()
            else Modifier.fillMaxSize().mangaSharedCover(manga.id, coverPlacement)
        // Use the shared single-layer thumbnail shadow for repeated grid covers.
        MangaCover(manga, repository, coverBounds.mangaCoverCard(12.dp, shadowRadius = 5.dp),
            decodeSize = decodeSize, scale = ContentScale.Crop)
        if (focused && !dragging) Box(Modifier.fillMaxSize()
            .border(2.dp, colors.primary, RoundedCornerShape(12.dp)).padding(2.dp)
            .border(1.dp, colors.surface, RoundedCornerShape(10.dp)))
        // A stationary warning also remains visible on the book when movement is disabled.
        if (dragging && deleteArmed) Canvas(Modifier.fillMaxSize()) {
            val edge = 3.dp.toPx()
            if (size.minDimension > edge) drawRoundRect(colors.error, Offset(edge / 2f, edge / 2f),
                Size(size.width - edge, size.height - edge), CornerRadius(11.dp.toPx()), style = Stroke(edge))
        }
        if (opening) Box(Modifier.align(Alignment.BottomEnd).padding(7.dp).size(22.dp)
            .background(colors.surface.copy(alpha = .94f), RoundedCornerShape(11.dp)),
            contentAlignment = Alignment.Center) {
            if (motion) CircularProgressIndicator(Modifier.size(13.dp), color = colors.onSurface, strokeWidth = 1.5.dp)
            else Canvas(Modifier.size(13.dp)) {
                val stroke = Stroke(1.5.dp.toPx(), cap = StrokeCap.Round)
                drawCircle(colors.onSurface.copy(alpha = .18f),
                    radius = (size.minDimension - stroke.width) / 2f, style = stroke)
                drawArc(colors.onSurface, startAngle = -90f, sweepAngle = 240f, useCenter = false,
                    topLeft = Offset(stroke.width / 2f, stroke.width / 2f),
                    size = Size(size.width - stroke.width, size.height - stroke.width), style = stroke)
            }
        }
    }
}

internal fun ReadingProgress.remainingChapterPages(): Int? =
    if (chapterId.isNotBlank() && pageIndex in 0 until pageCount) pageCount - pageIndex - 1 else null

/** Only a local page cursor with a known total can fill the chapter scale. */
@Composable
internal fun ShelfBookLocation(progress: ReadingProgress, width: Dp, fontScale: Float, showRemaining: Boolean = false) {
    val page = detailReadingPage(progress)
    if (page == null) {
        PhoneShelfProgress(progress, width, fontScale)
        return
    }
    val colors = MaterialTheme.colorScheme
    val remaining = if (showRemaining) progress.remainingChapterPages() else null
    val location = when (remaining) {
        null -> "$page/${progress.pageCount}"
        0 -> "本章末页"
        else -> "余 $remaining 页"
    }
    Column(Modifier.fillMaxWidth().padding(top = 4.dp)) {
        // Measure real digits before allocating the title. Long chapter names yield first.
        Layout(content = {
            Text(mangaNumberText(location), color = colors.primary,
                style = mangaMetricValueStyle(), maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(progress.chapterTitle.ifBlank { "续读" }, style = MaterialTheme.typography.labelMedium,
                color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }, modifier = Modifier.fillMaxWidth()) { children, constraints ->
            val loose = constraints.copy(minWidth = 0, minHeight = 0)
            val digits = children[0].measure(loose)
            val available = constraints.maxWidth - digits.width - 6.dp.roundToPx()
            val stacked = available < (60.dp * fontScale).roundToPx()
            val chapter = children[1].measure(if (stacked) loose else loose.copy(maxWidth = available))
            val height = if (stacked) chapter.height + digits.height else maxOf(chapter.height, digits.height)
            layout(constraints.maxWidth, height) {
                chapter.placeRelative(0, if (stacked) 0 else (height - chapter.height) / 2)
                digits.placeRelative(if (stacked) 0 else constraints.maxWidth - digits.width,
                    if (stacked) chapter.height else (height - digits.height) / 2)
            }
        }
        androidx.compose.runtime.key(progress.chapterId) {
            ShelfChapterScale(page.toFloat() / progress.pageCount, Modifier.fillMaxWidth().height(9.dp))
        }
    }
}

/** A non-interactive chapter ruler. Its marks stay outside the measured length of the fill. */
@Composable
internal fun ShelfChapterScale(fraction: Float, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val contrast = LocalPlatformAccessibilityPreferences.current.increaseContrast
    val position = animateFloatAsState(fraction,
        if (LocalMotionEnabled.current) androidx.compose.animation.core.tween(MangaMotion.Content) else snap(),
        label = "chapter-ruler")
    val track = if (contrast) colors.outline else colors.onSurface.copy(alpha = .15f)
    val ink = if (contrast) colors.onSurface else colors.primary
    Box(modifier.semantics {
        contentDescription = "本章阅读进度"
        progressBarRangeInfo = androidx.compose.ui.semantics.ProgressBarRangeInfo(fraction, 0f..1f)
    }.drawBehind {
        val stroke = if (contrast) 3.dp.toPx() else 2.dp.toPx()
        if (size.width <= stroke) return@drawBehind
        val inset = stroke / 2f
        val run = size.width - stroke
        val rtl = layoutDirection == LayoutDirection.Rtl
        fun point(value: Float) = Offset(inset + run * (if (rtl) 1f - value else value), center.y)
        drawLine(track, point(0f), point(1f), stroke, StrokeCap.Round)
        val shown = position.value.coerceIn(0f, 1f)
        drawLine(ink, point(0f), point(shown), stroke, StrokeCap.Round)
        if (run >= 72.dp.toPx()) for (index in 1..3) {
            val value = index * .25f
            val mark = point(value)
            val end = mark.copy(y = mark.y + 3.dp.toPx())
            drawLine(if (value <= shown) ink else track, mark, end, 1.dp.toPx())
        }
    })
}

@Composable
private fun Modifier.shelfBookGesture(
    mangaId: String,
    interaction: MutableInteractionSource,
    dragging: Boolean,
    deleteArmed: Boolean,
    dragEnabled: Boolean,
    onDragStart: (Offset) -> Unit,
    onDragMove: (Offset) -> Unit,
    onDragEnd: (Offset) -> Boolean,
    onDragCancel: () -> Unit,
): Modifier {
    // Desktop uses the context menu for book management. Its cells only need press feedback.
    if (platformKind == PlatformKind.DESKTOP) return motionPress(interaction)
    val motion = LocalMotionEnabled.current
    var rootOrigin by remember(mangaId) { mutableStateOf(Offset.Zero) }
    var dragOffset by remember(mangaId) { mutableStateOf(Offset.Zero) }
    var dragPoint by remember(mangaId) { mutableStateOf(Offset.Zero) }
    var grip by remember(mangaId) { mutableStateOf(TransformOrigin.Center) }
    val returnPosition = remember(mangaId) { Animatable(Offset.Zero, Offset.VectorConverter) }
    val velocityTracker = remember(mangaId) { VelocityTracker() }
    val scope = rememberCoroutineScope()
    var returning by remember(mangaId) { mutableStateOf(false) }
    var releasedAtTarget by remember(mangaId) { mutableStateOf(false) }
    var settleJob by remember(mangaId) { mutableStateOf<Job?>(null) }
    val latestMotion by rememberUpdatedState(motion)
    val latestDragStart by rememberUpdatedState(onDragStart)
    val latestDragMove by rememberUpdatedState(onDragMove)
    val latestDragEnd by rememberUpdatedState(onDragEnd)
    val latestDragCancel by rememberUpdatedState(onDragCancel)
    fun returnToSlot(velocity: Offset = Offset.Zero) {
        settleJob?.cancel()
        if (!latestMotion) { returning = false; dragOffset = Offset.Zero; return }
        val start = dragOffset
        settleJob = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            returnPosition.snapTo(start)
            returning = true
            returnPosition.animateTo(Offset.Zero, spring(MangaMotion.GestureDamping, MangaMotion.GestureStiffness),
                initialVelocity = Offset(velocity.x.coerceIn(-2_000f, 2_000f), velocity.y.coerceIn(-2_000f, 2_000f)))
            dragOffset = Offset.Zero
            returning = false
        }
    }
    LaunchedEffect(motion) {
        if (!motion && (returning || releasedAtTarget)) {
            settleJob?.cancel()
            returning = false
            releasedAtTarget = false
            dragOffset = Offset.Zero
        }
    }
    val lift = animateFloatAsState(if ((dragging || releasedAtTarget) && motion) 1f else 0f,
        if (motion) spring(MangaMotion.PressDamping, MangaMotion.PressStiffness) else snap(), label = "shelf-lift")
    val drop = animateFloatAsState(if ((dragging && deleteArmed || releasedAtTarget) && motion) 1f else 0f,
        if (motion) spring(MangaMotion.NavigationDamping, MangaMotion.NavigationStiffness) else snap(), label = "shelf-drop-target")
    val artworkShape = remember { RoundedCornerShape(12.dp) }
    return this
        .onGloballyPositioned { rootOrigin = it.positionInRoot() }
        .pointerInput(mangaId, dragEnabled) {
            if (dragEnabled) detectDragGesturesAfterLongPress(
                onDragStart = { local ->
                    val caught = if (returning) returnPosition.value else dragOffset
                    settleJob?.cancel()
                    returning = false
                    releasedAtTarget = false
                    dragOffset = caught
                    velocityTracker.resetTracking()
                    grip = TransformOrigin((local.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f),
                        (local.y / size.height.coerceAtLeast(1)).coerceIn(0f, 1f))
                    dragPoint = rootOrigin + local
                    latestDragStart(dragPoint)
                },
                onDrag = { change, amount ->
                    velocityTracker.addPosition(change.uptimeMillis, change.position)
                    change.consume()
                    dragOffset += amount
                    dragPoint += amount
                    latestDragMove(dragPoint)
                },
                onDragEnd = {
                    if (latestDragEnd(dragPoint)) {
                        // The lazy item's removal fade owns this frame at the bin. A retained
                        // cloud copy or a missed target instead returns with the release velocity.
                        settleJob?.cancel()
                        releasedAtTarget = true
                        settleJob = scope.launch {
                            if (latestMotion) delay(MangaMotion.Quick.toLong())
                            releasedAtTarget = false
                            dragOffset = Offset.Zero
                        }
                    } else {
                        val velocity = velocityTracker.calculateVelocity()
                        returnToSlot(Offset(velocity.x, velocity.y))
                    }
                },
                onDragCancel = {
                    latestDragCancel()
                    returnToSlot()
                },
            )
        }
        .graphicsLayer {
            compositingStrategy = CompositingStrategy.ModulateAlpha
            val offset = if (returning) returnPosition.value else dragOffset
            translationX = offset.x
            translationY = offset.y
            transformOrigin = grip
            val raised = lift.value.coerceIn(0f, 1f)
            val overTarget = drop.value.coerceIn(0f, 1f)
            scaleX = 1f + .072f * raised - .16f * overTarget
            scaleY = scaleX
            rotationZ = (offset.x / size.width.coerceAtLeast(1f)).coerceIn(-1f, 1f) * 4.8f * raised
            shape = artworkShape
            shadowElevation = 12.dp.toPx() * raised
            alpha = 1f - .14f * overTarget
        }
        .motionPress(interaction, enabled = !dragging && !returning && !releasedAtTarget)
}
