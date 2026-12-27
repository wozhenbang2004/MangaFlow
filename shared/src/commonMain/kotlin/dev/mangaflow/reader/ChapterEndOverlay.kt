package dev.mangaflow.reader

import dev.mangaflow.typography.MangaFontScene
import dev.mangaflow.ui.mangaFontFamily

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.SkipNext
import androidx.compose.material.icons.outlined.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import dev.chrisbanes.haze.HazeState
import dev.mangaflow.data.Chapter
import dev.mangaflow.data.ReaderNextChapterPreparation
import dev.mangaflow.data.ReaderNextChapterPreparationPhase
import dev.mangaflow.data.MangaReview
import dev.mangaflow.ui.CommentAvatar
import dev.mangaflow.ui.CommentSourceBadge
import dev.mangaflow.ui.GlassSurfaceRole
import dev.mangaflow.ui.LiquidGlassSurface
import dev.mangaflow.ui.motion.BottomPullLoadIndicator
import dev.mangaflow.ui.motion.BottomPullLoadState
import dev.mangaflow.ui.motion.LocalMotionEnabled
import dev.mangaflow.ui.motion.MangaMotion
import dev.mangaflow.ui.motion.MotionButton
import dev.mangaflow.ui.motion.MotionIconButton
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.sin

/** Ready originals elsewhere in the window do not imply that the first spread is usable. */
private fun ReaderNextChapterPreparation.openingCaption(hint: String): String {
    if (requestedPages > 0 && openingLayout == null)
        return "原图已备 $originalReadyPages/$requestedPages · $hint"
    if (requestedPages > 0) {
        val place = if (landingPageIndex > 0) "续读$openingLabel" else openingLabel
        return when {
            openingReady -> "$place · 原图已备"
            phase == ReaderNextChapterPreparationPhase.FAILED -> "$place · 打开时重试"
            phase == ReaderNextChapterPreparationPhase.DEFERRED -> "$place · 打开时读取"
            openingSize > requestedPages -> "$place · 预读上限 $requestedPages 页"
            openingSize == 2 -> "$place · 已备 $openingReadyPages/2"
            else -> "$place · 正在准备"
        }
    }
    return when (phase) {
        ReaderNextChapterPreparationPhase.FAILED -> "预读未完成 · 打开时重试"
        ReaderNextChapterPreparationPhase.DEFERRED -> "预读暂缓 · 仍可打开"
        ReaderNextChapterPreparationPhase.MANIFEST -> "正在准备目录 · $hint"
        else -> hint
    }
}

/** A compact next-chapter action floats over the existing last image. */
@Composable
internal fun ChapterEndFooter(
    pull: BottomPullLoadState,
    actionChapter: Chapter,
    unavailableMessage: String,
    foreground: Color,
    onNext: (() -> Unit)?,
    onRetry: (() -> Unit)?,
    backdrop: HazeState,
    previous: Boolean = false,
    preparing: ReaderNextChapterPreparation? = null,
) {
    val motion = LocalMotionEnabled.current
    val armed by remember(pull) { derivedStateOf { pull.progress >= 1f } }
    val pulling by remember(pull) { derivedStateOf { pull.progress > 0f } }
    val chapter = if (previous) "上一话" else "下一话"
    val action = onNext ?: onRetry
    val title = actionChapter.title.trim().takeIf { it.isNotEmpty() && onNext != null }
    val hint = when {
        onNext == null -> unavailableMessage
        pull.loading -> "正在打开$chapter"
        armed -> "松手打开$chapter"
        !pull.loadActionAvailable -> "点按打开$chapter"
        pull.horizontal && pull.towardStart -> "右滑打开$chapter"
        pull.horizontal -> "左滑打开$chapter"
        previous -> "下拉返回上一话"
        else -> "上拉进入下一话"
    }
    val accent = MaterialTheme.colorScheme.primary
    val type = MaterialTheme.typography
    val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    // Keep the gesture indicator and action stationary across the release threshold.
    // On narrow canvases abbreviate the action to keep the destination legible.
    BoxWithConstraints(Modifier.widthIn(max = 560.dp).fillMaxWidth()) {
        val iconOnly = maxWidth < 76.dp + 146.dp * fontScale
        val showIcon = iconOnly || maxWidth >= 132.dp + 182.dp * fontScale
        val shortLine = maxWidth < 112.dp + 88.dp * fontScale
        val emphasizeHint = armed || pull.loading || title == null || (shortLine && pulling)
        val heading = if (emphasizeHint) hint else title.orEmpty()
        val caption = when {
            emphasizeHint -> title
            pulling || preparing == null -> hint
            else -> preparing.openingCaption(hint)
        }
        // Reserve a fixed baseline, including when the manifest is still pending.
        val progress = animateFloatAsState(if (preparing != null && preparing.requestedPages > 0)
            (preparing.originalReadyPages.toFloat() / preparing.requestedPages).coerceIn(0f, 1f) else 0f,
            if (motion) tween(MangaMotion.Quick) else snap(), label = "next-originals")
        LiquidGlassSurface(backdrop, Modifier.fillMaxWidth(), role = GlassSurfaceRole.READING_DOCK,
            preferSource = true, cornerRadius = 22.dp, trackPointer = action != null,
            materialExpansion = { if (motion && onNext != null) pull.progress.coerceIn(0f, 1f) else 0f }) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 56.dp)
                    .padding(start = if (onNext == null) 16.dp else 8.dp, end = if (action == null) 16.dp else 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(if (shortLine) 4.dp else 8.dp),
            ) {
                if (onNext != null) Box(Modifier.size(32.dp), contentAlignment = Alignment.Center) {
                    BottomPullLoadIndicator(pull, Modifier.size(32.dp),
                        color = if (armed) accent else foreground.copy(alpha = .72f))
                }
                Column(
                    Modifier.weight(1f).drawBehind {
                        if (!pulling && !pull.loading && preparing != null && preparing.requestedPages > 0) {
                            val thickness = 2.dp.toPx().coerceAtMost(size.height)
                            val radius = CornerRadius(thickness / 2f)
                            val anchor = androidx.compose.ui.geometry.Offset(0f, size.height - thickness)
                            drawRoundRect(foreground.copy(alpha = .12f), anchor, Size(size.width, thickness), radius)
                            drawRoundRect(accent, anchor, Size(size.width * progress.value, thickness), radius)
                        }
                    }.graphicsLayer {
                        val distance = if (motion && onNext != null) 3.dp.toPx() * pull.progress.coerceIn(0f, 1f) else 0f
                        val shift = if (pull.towardStart) distance else -distance
                        translationX = if (pull.horizontal) shift else 0f
                        translationY = if (pull.horizontal) 0f else shift
                    }.padding(vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(heading, color = foreground, style = type.titleSmall, fontWeight = FontWeight.SemiBold,
                        maxLines = if (caption == null || shortLine) 2 else 1, overflow = TextOverflow.Ellipsis)
                    if (caption != null && !shortLine) {
                        Text(caption, color = foreground.copy(alpha = .78f),
                            style = type.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                // Cancel a press if a directory refresh replaces retry or changes the
                // destination. Changes to a title or pull progress retain button focus.
                if (action != null) key(previous, onNext != null, actionChapter.logicalId,
                    actionChapter.id, actionChapter.sourceId, actionChapter.sourceMangaId) {
                    val label = if (onNext == null) "重试目录" else chapter
                    val description = buildString {
                        append(label)
                        if (title != null) append("，$title")
                        if (preparing != null && preparing.requestedPages > 0) {
                            append("，").append(preparing.openingCaption(hint))
                            append("，共已备 ${preparing.originalReadyPages} 张原图，计划 ${preparing.requestedPages} 张")
                        }
                    }
                    MotionButton(
                        onClick = action, enabled = !pull.loading,
                        modifier = (if (iconOnly) Modifier.size(48.dp) else Modifier.heightIn(min = 48.dp))
                            .semantics { contentDescription = description },
                        shape = RoundedCornerShape(18.dp),
                        contentPadding = PaddingValues(horizontal = if (iconOnly) 6.dp else 14.dp, vertical = 6.dp),
                    ) {
                        if (showIcon) {
                            Icon(when {
                                onNext == null -> Icons.Outlined.Refresh
                                previous -> Icons.Outlined.SkipPrevious
                                else -> Icons.Outlined.SkipNext
                            }, null, Modifier.size(if (iconOnly) 22.dp else 18.dp))
                        }
                        if (!iconOnly) Text(if (onNext == null) "重试" else chapter,
                            modifier = Modifier.padding(start = if (showIcon) 4.dp else 0.dp).clearAndSetSemantics {},
                            style = type.labelLarge, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    }
                }
            }
        }
    }
}

/** Reserve the dock's final clearance once; travel with it without remeasuring the comment field each frame. */
@Composable
internal fun Modifier.readerChapterEndClearance(clearance: Dp): Modifier {
    val motion = LocalMotionEnabled.current
    val animated = animateDpAsState(clearance,
        animationSpec = if (motion) tween(MangaMotion.Chrome, easing = MangaMotion.EnterEasing) else snap(),
        label = "chapter-comments-anchor")
    return padding(bottom = clearance).graphicsLayer { translationY = (clearance - animated.value).toPx() }
}

/**
 * Keep bounded, keyed presence while individual previews drift through a shallow bubble field.
 * These are real chapter rows. Leaving this composition cancels all decorative work.
 */
@Composable
internal fun ChapterEndComments(
    chapterId: String,
    state: ChapterDiscussionState,
    backdrop: HazeState,
    bottomClearance: Dp,
    touchExploration: Boolean,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
    buttonModifier: Modifier = Modifier,
) {
    val motion = LocalMotionEnabled.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val colors = MaterialTheme.colorScheme
    val largeText = LocalDensity.current.fontScale > 1.3f
    val count = state.totalCount
    val candidates = remember(state.sources, chapterId) {
        mixedDiscussionRows(state.sources, chapterId).mapIndexedNotNull { index, row ->
            floatingPreviewText(row.review)?.let { text ->
                FloatingComment(row.key, row.source.source.id, row.review, text,
                    bubbleFlight(row.key, index, text.length))
            }
        }
    }
    var bubbles by remember(chapterId, state) { mutableStateOf<List<FloatingComment>>(emptyList()) }
    val latestCandidates by rememberUpdatedState(candidates)
    LaunchedEffect(state) { state.ensureLoaded() }
    BoxWithConstraints(modifier.fillMaxWidth().readerChapterEndClearance(bottomClearance).heightIn(max = 380.dp).height(360.dp)) {
        val fieldWidth = maxWidth
        val fieldHeight = maxHeight
        // Reserve two scaled title lines plus padding. In short windows the discussion
        // entry remains available even when there is no room for a legible preview.
        val launchBottom = maxOf(64.dp, with(LocalDensity.current) { 20.sp.toDp() * 2 } + 18.dp)
        val flightHeight = (fieldHeight - launchBottom).coerceAtLeast(0.dp)
        val hasRoom = flightHeight >= with(LocalDensity.current) { 22.sp.toDp() * 3 + 13.sp.toDp() } + 12.dp
        val singlePreview = largeText || flightHeight < 216.dp || fieldWidth < 300.dp
        val animate = motion && !touchExploration && hasRoom && candidates.isNotEmpty()
        LaunchedEffect(chapterId, state, animate, singlePreview, lifecycle) {
            bubbles = emptyList()
            if (animate) {
                lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                    try {
                        val initial = latestCandidates.take(if (singlePreview) 1 else 3)
                        bubbles = initial.mapIndexed { index, row ->
                            row.copy(initialProgress = if (singlePreview) 0f else (initial.lastIndex - index) * .27f)
                        }
                        var cursor = initial.size
                        while (true) {
                            delay(if (singlePreview) SinglePreviewLifetimeMillis + 100L else 1_200L)
                            val available = latestCandidates
                            if (available.isNotEmpty()) {
                                val row = available[cursor++ % available.size]
                                if (bubbles.none { it.key == row.key } && (singlePreview || bubbles.size < 3)) {
                                    bubbles = (bubbles + row).takeLast(if (singlePreview) 1 else 3)
                                }
                                if (!singlePreview) delay(row.flight.intervalMillis - 1_200L)
                            }
                        }
                    } finally {
                        bubbles = emptyList()
                    }
                }
            }
        }
        // A static preview follows the current eligible rows even when the list changes
        // directly from one non-empty result to another.
        val previews = when {
            !hasRoom -> emptyList()
            animate -> bubbles
            else -> candidates.take(1)
        }
        previews.forEach { bubble ->
            key(bubble.key) {
                val width = if (singlePreview) minOf(fieldWidth, 320.dp)
                else (fieldWidth * bubble.flight.widthFraction).coerceIn(
                    minOf(fieldWidth, 152.dp), minOf(fieldWidth, 248.dp))
                FloatingCommentBubble(bubble,
                    modifier = Modifier.align(Alignment.BottomStart).padding(bottom = launchBottom).width(width),
                    fieldWidth = fieldWidth, flightHeight = flightHeight,
                    singlePreview = singlePreview || !animate,
                    animate = animate,
                    onFinished = { bubbles = bubbles.filterNot { it.key == bubble.key } })
            }
        }
        LiquidGlassSurface(
            state = backdrop,
            trackPointer = true,
            modifier = Modifier.align(Alignment.BottomStart).size(48.dp),
            cornerRadius = 24.dp,
        ) {
            MotionIconButton(onClick = onOpen, modifier = buttonModifier.size(48.dp), tooltip = "本章评论") {
                Icon(Icons.Outlined.Forum, count?.let { "评论，$it 条" } ?: "评论",
                    Modifier.size(22.dp), tint = colors.onSurface)
            }
        }
    }
}

private data class FloatingComment(
    val key: String,
    val sourceId: String,
    val review: MangaReview,
    val text: String,
    val flight: BubbleFlight,
    val initialProgress: Float = 0f,
)

private data class BubbleFlight(
    val anchor: Float,
    val widthFraction: Float,
    val sway: Float,
    val phase: Float,
    val lifetimeMillis: Int,
    val intervalMillis: Long,
)

private const val SinglePreviewLifetimeMillis = 4_600

/** Stable variations do not jump when source statuses or unrelated reader state changes. */
private fun bubbleFlight(key: String, index: Int, textLength: Int): BubbleFlight {
    val seed = key.hashCode().toLong() and 0x7fffffffL
    val anchor = when (index % 6) { 0 -> 0f; 1 -> 1f; 2 -> .08f; 3 -> .94f; 4 -> .22f; else -> .82f }
    return BubbleFlight(
        anchor = anchor,
        widthFraction = .46f + textLength.coerceAtMost(72) / 72f * .24f,
        sway = 5f + (seed % 5).toFloat(),
        phase = ((seed shr 4) % 100).toFloat() / 100f * (2 * PI).toFloat(),
        lifetimeMillis = 3_600 + ((seed shr 8) % 801).toInt(),
        intervalMillis = 1_200L + ((seed shr 12) % 401),
    )
}

@Composable
private fun FloatingCommentBubble(
    comment: FloatingComment,
    modifier: Modifier,
    fieldWidth: Dp,
    flightHeight: Dp,
    singlePreview: Boolean,
    animate: Boolean,
    onFinished: () -> Unit,
) {
    val travel = remember(comment.key) { Animatable(0f) }
    val finished by rememberUpdatedState(onFinished)
    val foreground = MaterialTheme.colorScheme.onSurface
    val flight = comment.flight
    LaunchedEffect(comment.key, singlePreview, animate) {
        if (!animate) { travel.snapTo(0f); return@LaunchedEffect }
        travel.snapTo(comment.initialProgress)
        val lifetime = if (singlePreview) SinglePreviewLifetimeMillis else flight.lifetimeMillis
        travel.animateTo(1f, tween((lifetime * (1f - comment.initialProgress)).toInt(),
            easing = LinearEasing))
        finished()
    }
    Box(
        modifier = modifier.clearAndSetSemantics {}.graphicsLayer {
            val progress = if (animate) travel.value else .10f
            val enter = (progress / .055f).coerceIn(0f, 1f)
            val leave = ((1f - progress) / .20f).coerceIn(0f, 1f)
            val room = (fieldWidth.toPx() - size.width).coerceAtLeast(0f)
            val rise = (flightHeight.toPx() - size.height - 12.dp.toPx()).coerceAtLeast(0f)
            val drift = (sin(flight.phase + progress * (PI * 1.6f).toFloat()) - sin(flight.phase)) * flight.sway.dp.toPx()
            alpha = minOf(enter, leave) * .96f
            translationX = if (singlePreview) room * .5f else (room * flight.anchor + drift).coerceIn(0f, room)
            // A gentle acceleration and independent drift avoid synchronized, elevator-like rows.
            translationY = -rise * (.84f * progress + .16f * progress * progress)
            scaleX = .94f + .06f * enter
            scaleY = scaleX
        }.clip(RoundedCornerShape(13.dp))
                            .background(MaterialTheme.colorScheme.surface.copy(alpha = .94f)),
    ) {
        // The preview has no pointer handler; scrolling the artwork passes straight through it.
        Row(Modifier.padding(horizontal = 7.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            CommentAvatar(comment.review, foreground, size = 18.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(comment.review.author, color = foreground.copy(alpha = .90f),
                        fontSize = 10.sp, lineHeight = 13.sp, fontWeight = FontWeight.Medium,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    CommentSourceBadge(comment.sourceId)
                }
                Text(comment.text, fontFamily = mangaFontFamily(MangaFontScene.READING), color = foreground.copy(alpha = .9f),
                    fontSize = 14.sp, lineHeight = 22.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** Conservative eligibility applies only to unsolicited previews; the sheet retains original text. */
private fun floatingPreviewText(review: MangaReview): String? {
    if (review.spoiler) return null
    val text = review.body.ifBlank { review.summary }.replace(PreviewWhitespace, " ").trim()
    if (text.isEmpty() || PreviewLink.containsMatchIn(text) || PreviewSolicitation.containsMatchIn(text)) return null
    return text
}

private val PreviewWhitespace = Regex("""\s+""")
private val PreviewLink = Regex(
    """https?://|www\.|[a-z0-9][a-z0-9-]*\.(?:com|net|org|top|xyz|vip|app|link|cc|me|site|cn|club|live|tv|ink|fun|shop|online|video)(?![a-z])""",
    RegexOption.IGNORE_CASE,
)
private val PreviewSolicitation = Regex(
    """加[微vＶ群]|[微薇]信|vx|群[号號]|掃碼|扫码|網址|网址|免费[看观]|免費[看觀]|搜妹|找哥|互相解决|互相解決|约炮|約炮|裸聊|成人视频|成人視頻|赌[博場]|賭[博場]""",
    RegexOption.IGNORE_CASE,
)
