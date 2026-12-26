package dev.mangaflow.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.mangaflow.data.Manga
import dev.mangaflow.data.MangaRepository
import dev.mangaflow.storage.ReadingProgress
import dev.mangaflow.ui.motion.LocalMotionEnabled
import dev.mangaflow.ui.motion.LocalPlatformAccessibilityPreferences
import dev.mangaflow.ui.motion.MangaMotion
import dev.mangaflow.ui.motion.sceneArrival
import dev.mangaflow.ui.motion.MotionButton
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.motionPress
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs

/** A page is one work. The rail and the full-size image always address the same saved selection. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun PhoneMangaHighlights(
    works: List<Manga>, selected: Manga?, repository: MangaRepository,
    window: MangaWindowSize, inset: Dp, chromeClearance: Dp,
    active: Boolean, visible: Boolean, history: Map<Pair<String, String>, ReadingProgress>,
    onSelect: (String) -> Unit, onOpen: (Manga) -> Unit, onRatings: (Manga) -> Unit,
    onContinue: ((ReadingProgress) -> Unit)?, scene: State<Float>?,
) = PhoneDiscoveryPages(works, selected, repository, window, inset, chromeClearance, active, visible,
    history, onSelect, onOpen, onRatings, onContinue, scene)

/** The private catalogue has its own source identity and no ordinary history or rating controls. */
@Composable
internal fun PhoneProfileHighlights(
    works: List<Manga>, selected: Manga?, repository: MangaRepository, window: MangaWindowSize, inset: Dp,
    active: Boolean, visible: Boolean, onSelect: (String) -> Unit, onOpen: (Manga) -> Unit,
    scene: State<Float>?,
) = PhoneDiscoveryPages(works, selected, repository, window, inset, 0.dp, active, visible,
    emptyMap(), onSelect, onOpen, null, null, scene)

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PhoneDiscoveryPages(
    works: List<Manga>, selected: Manga?, repository: MangaRepository,
    window: MangaWindowSize, inset: Dp, chromeClearance: Dp,
    active: Boolean, visible: Boolean, history: Map<Pair<String, String>, ReadingProgress>,
    onSelect: (String) -> Unit, onOpen: (Manga) -> Unit, onRatings: ((Manga) -> Unit)?,
    onContinue: ((ReadingProgress) -> Unit)?, scene: State<Float>?,
) {
    val colors = MaterialTheme.colorScheme
    val motion = LocalMotionEnabled.current
    val access = LocalPlatformAccessibilityPreferences.current
    val transition = LocalMangaCoverTransition.current
    val width = (window.width - inset * 2).coerceAtLeast(1.dp)
    val short = window.height - chromeClearance < 456.dp
    val scale = window.fontScale.coerceAtLeast(1f)
    val railHeight = when {
        short -> 57.dp
        width < 340.dp -> 68.dp
        else -> 76.dp
    }
    val gutter = if (width < 340.dp) 14.dp else 20.dp
    val stack = width < 100.dp + 125.dp * scale
    val feature = !short && !stack && onRatings != null && width >= 290.dp * scale
    val posterWidth = if (stack) minOf(126.dp, width) else {
        val limit = if (short) 103.dp else ((window.height - chromeClearance) * .235f).coerceIn(108.dp, 179.dp)
        minOf(limit, width * .435f, width - gutter - 134.dp * scale).coerceAtLeast(82.dp)
    }
    val posterHeight = posterWidth * 1.5f
    val captionWidth = if (stack) width else width - posterWidth - gutter
    val compactCaption = captionWidth < 168.dp * scale
    val titleSize = when {
        short -> 19.sp
        feature && !compactCaption -> 27.sp
        compactCaption -> 21.sp
        else -> 25.sp
    }
    // Reserve a stable title, source, credit, locator and action even across sparse records.
    val captionHeight = if (feature) 154.dp * scale else 67.dp + (if (short) 86.dp else if (compactCaption) 102.dp else 112.dp) * scale
    val bodyHeight = if (stack) posterHeight + 10.dp + captionHeight else maxOf(posterHeight, captionHeight)
    val ids = remember(works) { works.map(Manga::id) }
    val count = ids.size.coerceAtLeast(1)
    val slot = (railHeight * (2f / 3f)).coerceAtLeast(48.dp)
    val gap = ((width - slot * count) / (count - 1).coerceAtLeast(1)).coerceIn(6.dp, 18.dp)
    val top = chromeClearance + if (short) 0.dp else 8.dp
    if (selected == null || works.isEmpty()) {
        val quiet = colors.onSurface.copy(alpha = .07f)
        Column(Modifier.fillMaxWidth().padding(top = top)
            .clearAndSetSemantics { contentDescription = "正在加载推荐" }) {
            val jacket: @Composable () -> Unit = {
                Spacer(Modifier.size(posterWidth, posterHeight).background(quiet, RoundedCornerShape(10.dp)))
            }
            val caption: @Composable () -> Unit = {
                Column(Modifier.width(captionWidth).height(captionHeight),
                    verticalArrangement = Arrangement.spacedBy(11.dp, Alignment.CenterVertically)) {
                    for (length in listOf(.32f, .88f, .62f)) {
                        Spacer(Modifier.fillMaxWidth(length).height(12.dp).background(quiet, RoundedCornerShape(5.dp)))
                    }
                    Spacer(Modifier.width(80.dp).height(34.dp).background(quiet, RoundedCornerShape(20.dp)))
                }
            }
            if (stack) {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { jacket() }
                Spacer(Modifier.height(10.dp))
                caption()
            } else Row(Modifier.fillMaxWidth().height(bodyHeight), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(gutter)) { jacket(); caption() }
            if (feature) Spacer(Modifier.fillMaxWidth().padding(top = 10.dp).height(60.dp)
                .background(quiet, RoundedCornerShape(16.dp)))
            val capacity = ((width + 6.dp) / (slot + 6.dp)).toInt().coerceIn(1, 6)
            val spacing = ((width - slot * capacity) / (capacity - 1).coerceAtLeast(1)).coerceIn(6.dp, 18.dp)
            Row(Modifier.fillMaxWidth().padding(top = 12.dp).height(railHeight + 3.dp),
                horizontalArrangement = Arrangement.spacedBy(spacing, Alignment.CenterHorizontally)) {
                repeat(capacity) {
                    Spacer(Modifier.width(slot).height(railHeight - 6.dp).background(quiet, RoundedCornerShape(5.dp)))
                }
            }
        }
        return
    }
    val pager = key(ids) {
        rememberPagerState(initialPage = ids.indexOf(selected.id).coerceAtLeast(0)) { works.size }
    }
    val scope = rememberCoroutineScope()
    var selecting by remember(pager) { mutableStateOf<Job?>(null) }
    DisposableEffect(pager, active) { onDispose { selecting?.cancel() } }
    val settled = works.getOrNull(pager.settledPage) ?: selected
    val entryId = remember(scene) { settled.id }
    val eligible = active && visible
    val canAct = eligible && !pager.isScrollInProgress
    LaunchedEffect(settled.id, active) {
        if (active && settled.id != selected.id) onSelect(settled.id)
    }
    val request = allowSelectedArtwork(settled.id, visible)
    val pigments = remember(ids) { mutableStateMapOf<String, Color>() }
    val tint = animateColorAsState(pigments[settled.coverUrl] ?: FeaturedCoverColors.get(settled.coverUrl)
        ?: colors.surfaceVariant, if (motion) tween(MangaMotion.Enter) else snap(), label = "phone-highlight-ink")
    val tintAmount = if (access.increaseContrast || access.reduceTransparency) 0f else .24f
    val noteInk = if (access.increaseContrast) colors.onSurface else colors.onSurfaceVariant
    val placement = "discovery-featured"
    val open: (Manga) -> Unit = { work ->
        if (canAct) {
            transition?.select?.invoke(if (work.id == settled.id) MangaCoverKey(work.id, placement) else null)
            onOpen(work)
        }
    }
    Box(Modifier.fillMaxWidth()) {
        // Only paper reaches the screen edges. A portrait cover never becomes a cropped backdrop.
        Box(Modifier.matchParentSize().layout { measurable, bounds ->
            val extra = inset.roundToPx()
            val child = measurable.measure(Constraints.fixed(bounds.maxWidth + extra * 2, bounds.maxHeight))
            layout(bounds.maxWidth, bounds.maxHeight) { child.place(-extra, 0) }
        }.drawWithCache {
            val field = lerp(colors.surface, tint.value, tintAmount)
            val x = if (stack) size.width / 2f else (inset + posterWidth / 2f).toPx()
            val center = Offset(if (layoutDirection == LayoutDirection.Rtl) size.width - x else x,
                (top + bodyHeight / 2f).toPx())
            val wash = Brush.radialGradient(listOf(field, colors.surface), center,
                radius = (posterWidth * 1.85f).toPx().coerceAtLeast(1f))
            val gradient = if (feature) Brush.verticalGradient(
                0f to colors.surface, .22f to field, .62f to field, .95f to colors.surface) else null
            onDrawBehind { drawRect(gradient ?: wash) }
        })
        Column(Modifier.fillMaxWidth().padding(top = top)) {
            HorizontalPager(pager, Modifier.fillMaxWidth().heightIn(min = bodyHeight),
                key = { ids[it] }, userScrollEnabled = eligible && works.size > 1, pageSpacing = 16.dp) { index ->
                val work = works[index]
                val current = work.id == settled.id
                val pageClock = scene?.takeIf { work.id == entryId && current && !pager.isScrollInProgress }
                val record = history[work.sourceId to work.id]?.takeIf { onContinue != null }
                val interaction = remember(work.sourceId, work.id) { MutableInteractionSource() }
                // Consume pager offsets in drawing only. The poster and text settle before a shared flight starts.
                val trackDrag = motion && eligible && onRatings != null && !stack && !short &&
                    transition?.selected?.mangaId != work.id
                val posterMotion = if (trackDrag) Modifier.graphicsLayer {
                    val distance = abs((pager.currentPage - index) + pager.currentPageOffsetFraction).coerceAtMost(1f)
                    scaleX = 1f - .065f * distance
                    scaleY = scaleX
                    translationY = 8.dp.toPx() * distance
                } else Modifier
                val captionMotion = if (trackDrag) Modifier.graphicsLayer {
                    val distance = abs((pager.currentPage - index) + pager.currentPageOffsetFraction).coerceAtMost(1f)
                    translationY = -6.dp.toPx() * distance
                    alpha = 1f - distance * .28f
                } else Modifier
                val poster: @Composable () -> Unit = {
                    val size = LocalDensity.current.coverDecodeSize(posterWidth, 2f / 3f)
                    val picture = rememberFeaturedArtwork(work, repository, size.width, size.height,
                        onColor = { pigments[work.coverUrl] = it }, onReady = {}, animateDecode = false,
                        requestEnabled = current && request)
                    val arrival = rememberArtworkArrival(picture, current && visible)
                    val intrinsic = picture.painter.intrinsicSize
                    val ratio = if (intrinsic.isSpecified && intrinsic.width.isFinite() && intrinsic.height.isFinite() &&
                        intrinsic.width > 0f && intrinsic.height > 0f) intrinsic.width / intrinsic.height else 2f / 3f
                    Box(Modifier.size(posterWidth, posterHeight).then(posterMotion).sceneArrival(pageClock, 0, 8.dp),
                        contentAlignment = Alignment.Center) {
                        Box(Modifier.size(minOf(posterWidth, posterHeight * ratio), minOf(posterHeight, posterWidth / ratio))
                            .mangaSharedCover(work.id, placement).mangaCoverCard(10.dp, shadowRadius = 8.dp)
                            .background(colors.surfaceVariant), contentAlignment = Alignment.Center) {
                            if (picture.ready || picture.hasPreview) Image(picture.painter, null,
                                Modifier.fillMaxSize().graphicsLayer { alpha = arrival.value }, contentScale = ContentScale.Fit)
                            else Icon(Icons.AutoMirrored.Outlined.MenuBook, null, Modifier.size(24.dp), tint = colors.onSurfaceVariant)
                        }
                    }
                }
                val credit = remember(work) {
                    work.authors.filter(String::isNotBlank).distinct().take(2).joinToString(" · ")
                }
                val tags = remember(work) { work.tags.filter(String::isNotBlank).distinct().take(3).joinToString("   ") }
                val actions: @Composable (Modifier) -> Unit = { bounds ->
                    Row(bounds.sceneArrival(pageClock, 2).padding(top = if (short || feature) 0.dp else 3.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        val label = if (record != null) {
                            if (compactCaption || feature) "续读" else "继续阅读"
                        } else if (compactCaption || feature) "详情" else "查看详情"
                        if (feature) {
                            Text(label, Modifier.weight(1f, fill = false).clearAndSetSemantics {}
                                .background(colors.primary, RoundedCornerShape(24.dp))
                                .padding(horizontal = 12.dp, vertical = 9.dp),
                                style = MaterialTheme.typography.labelLarge, color = colors.onPrimary, maxLines = 1)
                        } else key(work.sourceId, work.id, record) {
                        MotionButton(onClick = {
                            if (!canAct || !current) return@MotionButton
                            if (record != null && onContinue != null) {
                                transition?.select?.invoke(null)
                                onContinue(record)
                            } else open(work)
                        }, enabled = eligible && current, modifier = Modifier.weight(1f, fill = false).heightIn(min = 48.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = colors.primary, contentColor = colors.onPrimary),
                            contentPadding = PaddingValues(horizontal = if (compactCaption) 9.dp else 13.dp, vertical = 7.dp)) {
                            Text(label, Modifier.weight(1f, fill = false), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (!feature && captionWidth >= 150.dp * scale) Icon(if (record != null) Icons.Outlined.PlayArrow
                                else Icons.AutoMirrored.Outlined.ArrowForward, null, Modifier.padding(start = 4.dp).size(16.dp))
                        }
                        }
                        if (onRatings != null) MotionIconButton(onClick = { if (canAct && current) onRatings(work) },
                            enabled = eligible && current,
                            modifier = Modifier.size(48.dp), tooltip = "各站评分") {
                            Icon(Icons.Outlined.StarOutline, "各站评分", Modifier.size(21.dp), tint = noteInk)
                        }
                    }
                }
                val caption: @Composable () -> Unit = {
                    Column(Modifier.width(captionWidth).heightIn(min = captionHeight).then(captionMotion),
                        verticalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterVertically)) {
                        Row(Modifier.fillMaxWidth().sceneArrival(pageClock, 0, 6.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            MangaBrowseSource(work, Modifier.weight(1f), foreground = noteInk)
                            if (works.size > 1) Text(mangaNumberText("${index + 1} / ${works.size}"),
                                style = mangaMetricValueStyle(12.sp, 16.sp), color = noteInk, maxLines = 1,
                                modifier = Modifier.clearAndSetSemantics {
                                    contentDescription = "推荐第 ${index + 1} 部，共 ${works.size} 部"
                                })
                        }
                        Text(work.title, Modifier.sceneArrival(pageClock, 1).semantics { heading() }, style = browseTitleStyle(titleSize,
                            (titleSize.value * 1.23f).sp, FontWeight.Bold), color = colors.onSurface,
                            maxLines = if (feature) 3 else 2, overflow = TextOverflow.Ellipsis)
                        if (feature) {
                            if (credit.isNotBlank()) Text(credit, Modifier.sceneArrival(pageClock, 1), color = noteInk,
                                style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            if (tags.isNotBlank()) Text(tags, Modifier.sceneArrival(pageClock, 1).padding(top = 4.dp),
                                style = MaterialTheme.typography.labelMedium, color = if (access.increaseContrast) noteInk else colors.primary,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        if (!feature) {
                            val author = work.authors.firstOrNull(String::isNotBlank)
                            val note = record?.phoneResumeLocation() ?: work.latestChapter.ifBlank {
                                work.tags.filter(String::isNotBlank).take(2).joinToString(" · ")
                            }
                            if (author != null && (!short || note.isEmpty())) Text(author, Modifier.sceneArrival(pageClock, 1), color = noteInk,
                                style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (note.isNotBlank()) Text(mangaNumberText(note), Modifier.sceneArrival(pageClock, 1),
                                color = if (record == null || access.increaseContrast) noteInk else colors.primary,
                                style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            detailReadingFraction(record)?.let { fraction ->
                                Box(Modifier.fillMaxWidth().sceneArrival(pageClock, 1).height(3.dp).clip(RoundedCornerShape(2.dp))
                                    .background(colors.onSurface.copy(alpha = if (access.increaseContrast) .24f else .09f))) {
                                    Box(Modifier.fillMaxWidth(fraction).fillMaxHeight().background(colors.primary))
                                }
                            }
                            actions(Modifier.fillMaxWidth())
                        }
                    }
                }
                val action = Modifier.fillMaxWidth().heightIn(min = bodyHeight)
                    .browseIntentWarmup(work, repository, interaction, canAct && current)
                    .clickable(interactionSource = interaction, indication = null, role = Role.Button,
                        enabled = eligible && current, onClickLabel = "查看${work.title}详情") { open(work) }
                    .motionPress(interaction, enabled = eligible && current, pressedScale = .989f)
                if (feature) Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(action, verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(gutter)) { poster(); caption() }
                    val location = record?.phoneResumeLocation() ?: work.latestChapter.trim()
                    val footer = Modifier.drawWithCache {
                        val shade = if (access.increaseContrast || access.reduceTransparency) colors.surfaceContainerLow
                            else lerp(colors.surfaceContainerLow, tint.value, .10f)
                        onDrawBehind { drawRect(shade) }
                    }
                    val footerTap = remember(work.id, work.sourceId, record) { MutableInteractionSource() }
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).then(footer)
                        .clickable(interactionSource = footerTap, indication = null, enabled = eligible && current,
                            role = Role.Button, onClickLabel = if (record == null) "查看章节" else "从上次阅读位置继续") {
                            if (canAct && current) {
                                if (record != null && onContinue != null) {
                                    transition?.select?.invoke(null)
                                    onContinue(record)
                                } else open(work)
                            }
                        }.motionPress(footerTap, enabled = eligible && current, pressedScale = .985f)
                        .padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Column(Modifier.weight(1f).sceneArrival(pageClock, 2), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(when {
                                record != null -> "上次读到"
                                location.isNotBlank() -> "最新章节"
                                else -> "作品详情"
                            }, style = MaterialTheme.typography.labelSmall, color = noteInk, maxLines = 1)
                            Text(mangaNumberText(location.ifBlank { work.status.ifBlank { work.title } }),
                                style = MaterialTheme.typography.titleSmall, color = colors.onSurface,
                                maxLines = 2, overflow = TextOverflow.Ellipsis)
                            detailReadingFraction(record)?.let { fraction ->
                                Box(Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp))
                                    .background(colors.onSurface.copy(alpha = if (access.increaseContrast) .28f else .10f))) {
                                    Box(Modifier.fillMaxWidth(fraction).fillMaxHeight().background(colors.primary))
                                }
                            }
                        }
                        actions(Modifier.width(118.dp * scale))
                    }
                } else if (stack) Column(action, horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)) { poster(); caption() }
                else Row(action, verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(gutter)) { poster(); caption() }
            }
            if (works.size > 1) {
                Spacer(Modifier.height(12.dp))
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    DiscoverArtworkStrip(works, settled.id, repository, railHeight, eligible,
                        onSelect = { id ->
                            val next = ids.indexOf(id)
                            if (next < 0 || !eligible) return@DiscoverArtworkStrip
                            selecting?.cancel()
                            selecting = scope.launch {
                                if (motion && abs(next - pager.settledPage) == 1) pager.animateScrollToPage(next,
                                    animationSpec = tween(MangaMotion.Content, easing = MangaMotion.EnterEasing))
                                else pager.scrollToPage(next)
                            }
                        }, onOpen = open, desktopActions = { emptyList() }, onArtwork = false, gap = gap, scene = scene)
                }
            }
        }
    }
}
