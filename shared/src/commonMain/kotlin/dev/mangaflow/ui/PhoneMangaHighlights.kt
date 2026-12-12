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
import androidx.compose.ui.draw.drawWithCache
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.mangaflow.data.Manga
import dev.mangaflow.data.MangaRepository
import dev.mangaflow.storage.ReadingProgress
import dev.mangaflow.ui.motion.LocalMotionEnabled
import dev.mangaflow.ui.motion.LocalPlatformAccessibilityPreferences
import dev.mangaflow.ui.motion.MangaMotion
import dev.mangaflow.ui.motion.MotionButton
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.motionPress
import kotlinx.coroutines.launch
import kotlin.math.abs

/** A page is one work. The rail and the full-size image always address the same saved selection. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun PhoneMangaHighlights(
    works: List<Manga>, selected: Manga?, repository: MangaRepository,
    window: MangaWindowSize, inset: Dp, chromeClearance: Dp,
    active: Boolean, visible: Boolean, history: List<ReadingProgress>,
    onSelect: (String) -> Unit, onOpen: (Manga) -> Unit, onRatings: (Manga) -> Unit,
    onContinue: ((ReadingProgress) -> Unit)?,
) {
    val colors = MaterialTheme.colorScheme
    val motion = LocalMotionEnabled.current
    val access = LocalPlatformAccessibilityPreferences.current
    val transition = LocalMangaCoverTransition.current
    val width = (window.width - inset * 2).coerceAtLeast(1.dp)
    val short = window.height < 480.dp
    val scale = window.fontScale.coerceAtLeast(1f)
    val railHeight = if (short) 56.dp else 72.dp
    val gutter = if (width < 314.dp) 12.dp else 18.dp
    val stack = width < 210.dp * scale
    val posterWidth = if (stack) minOf(108.dp, width) else {
        val limit = if (short) 104.dp else (window.height * .19f).coerceIn(114.dp, 164.dp)
        minOf(limit, width * if (scale > 1.15f) .37f else .42f)
    }
    val posterHeight = posterWidth * 1.5f
    val captionWidth = if (stack) width else width - posterWidth - gutter
    val compactCaption = captionWidth < 160.dp * scale
    val titleSize = if (compactCaption || short) 20.sp else 23.sp
    // Reserve space for two lines and the two actions even when the first title is short.
    val captionHeight = 60.dp + (if (compactCaption || short) 86.dp else 100.dp) * scale
    val bodyHeight = if (stack) posterHeight + 10.dp + captionHeight else maxOf(posterHeight, captionHeight)
    val ids = remember(works) { works.map(Manga::id) }
    val count = ids.size.coerceAtLeast(1)
    val gap = ((width - 48.dp * count) / (count - 1).coerceAtLeast(1)).coerceIn(5.dp, 12.dp)
    val top = chromeClearance + if (short) 0.dp else 6.dp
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
            Row(Modifier.fillMaxWidth().padding(top = 12.dp).height(railHeight + 3.dp),
                horizontalArrangement = Arrangement.spacedBy(((width - 288.dp) / 5).coerceIn(5.dp, 12.dp))) {
                repeat(6) {
                    Spacer(Modifier.width(48.dp).height(railHeight - 6.dp).background(quiet, RoundedCornerShape(5.dp)))
                }
            }
        }
        return
    }
    val pager = key(ids) {
        rememberPagerState(initialPage = ids.indexOf(selected.id).coerceAtLeast(0)) { works.size }
    }
    val scope = rememberCoroutineScope()
    val settled = works.getOrNull(pager.settledPage) ?: selected
    val eligible = active && visible
    val canAct = eligible && !pager.isScrollInProgress
    LaunchedEffect(settled.id, active) {
        if (active && settled.id != selected.id) onSelect(settled.id)
    }
    val request = allowSelectedArtwork(settled.id, visible)
    val pigments = remember(ids) { mutableStateMapOf<String, Color>() }
    val tint = animateColorAsState(pigments[settled.coverUrl] ?: FeaturedCoverColors.get(settled.coverUrl)
        ?: colors.surfaceVariant, if (motion) tween(MangaMotion.Enter) else snap(), label = "phone-highlight-ink")
    val tintAmount = if (access.increaseContrast || access.reduceTransparency) 0f else .18f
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
            val wash = Brush.verticalGradient(0f to colors.surface, .42f to field, 1f to colors.surface)
            onDrawBehind { drawRect(wash) }
        })
        Column(Modifier.fillMaxWidth().padding(top = top)) {
            HorizontalPager(pager, Modifier.fillMaxWidth().heightIn(min = bodyHeight),
                key = { ids[it] }, userScrollEnabled = eligible && works.size > 1, pageSpacing = 16.dp) { index ->
                val work = works[index]
                val current = work.id == settled.id
                val record = remember(history, work.id, work.sourceId) {
                    history.firstOrNull { it.manga.id == work.id && it.manga.sourceId == work.sourceId && it.chapterId.isNotBlank() }
                }?.takeIf { onContinue != null }
                val interaction = remember(work.id) { MutableInteractionSource() }
                val poster: @Composable () -> Unit = {
                    val size = LocalDensity.current.coverDecodeSize(posterWidth, 2f / 3f)
                    val picture = rememberFeaturedArtwork(work, repository, size.width, size.height,
                        onColor = { pigments[work.coverUrl] = it }, onReady = {}, animateDecode = false,
                        requestEnabled = current && request)
                    val arrival = rememberArtworkArrival(picture, current && visible)
                    val intrinsic = picture.painter.intrinsicSize
                    val ratio = if (intrinsic.isSpecified && intrinsic.width.isFinite() && intrinsic.height.isFinite() &&
                        intrinsic.width > 0f && intrinsic.height > 0f) intrinsic.width / intrinsic.height else 2f / 3f
                    Box(Modifier.size(posterWidth, posterHeight), contentAlignment = Alignment.Center) {
                        Box(Modifier.size(minOf(posterWidth, posterHeight * ratio), minOf(posterHeight, posterWidth / ratio))
                            .mangaSharedCover(work.id, placement).mangaCoverCard(10.dp, shadowRadius = 8.dp)
                            .background(colors.surfaceVariant), contentAlignment = Alignment.Center) {
                            if (picture.ready || picture.hasPreview) Image(picture.painter, null,
                                Modifier.fillMaxSize().graphicsLayer { alpha = arrival.value }, contentScale = ContentScale.Fit)
                            else Icon(Icons.AutoMirrored.Outlined.MenuBook, null, Modifier.size(24.dp), tint = colors.onSurfaceVariant)
                        }
                    }
                }
                val caption: @Composable () -> Unit = {
                    Column(Modifier.width(captionWidth).heightIn(min = captionHeight),
                        verticalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterVertically)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(mangaNumberText("${index + 1} / ${works.size}"), style = mangaMetricValueStyle(12.sp, 16.sp),
                                color = noteInk, maxLines = 1)
                            val author = work.authors.firstOrNull(String::isNotBlank)
                            if (author != null) Text(author, Modifier.weight(1f), color = noteInk,
                                style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Text(work.title, Modifier.semantics { heading() }, style = browseTitleStyle(titleSize,
                            (titleSize.value * 1.23f).sp, FontWeight.Bold), color = colors.onSurface,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                        val note = if (record != null) record.phoneResumeLocation() else work.latestChapter.ifBlank {
                            work.tags.filter(String::isNotBlank).take(2).joinToString(" · ")
                        }
                        if (note.isNotBlank()) Text(mangaNumberText(note), color = noteInk,
                            style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            val label = if (record != null) {
                                if (compactCaption) "续读" else "继续阅读"
                            } else if (compactCaption) "详情" else "查看详情"
                            MotionButton(onClick = {
                                if (!canAct || !current) return@MotionButton
                                if (record != null && onContinue != null) {
                                    transition?.select?.invoke(null)
                                    onContinue(record)
                                } else open(work)
                            }, enabled = eligible && current, modifier = Modifier.weight(1f, fill = false).heightIn(min = 48.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = colors.onSurface, contentColor = colors.surface),
                                contentPadding = PaddingValues(horizontal = if (compactCaption) 9.dp else 13.dp, vertical = 7.dp)) {
                                Text(label, Modifier.weight(1f, fill = false), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (captionWidth >= 150.dp * scale) Icon(if (record != null) Icons.Outlined.PlayArrow
                                    else Icons.AutoMirrored.Outlined.ArrowForward, null, Modifier.padding(start = 4.dp).size(16.dp))
                            }
                            MotionIconButton(onClick = { if (canAct && current) onRatings(work) }, enabled = eligible && current,
                                modifier = Modifier.size(48.dp), tooltip = "各站评分") {
                                Icon(Icons.Outlined.StarOutline, "各站评分", Modifier.size(21.dp), tint = noteInk)
                            }
                        }
                    }
                }
                val action = Modifier.fillMaxWidth().heightIn(min = bodyHeight)
                    .browseIntentWarmup(work, repository, interaction, canAct && current)
                    .clickable(interactionSource = interaction, indication = null, role = Role.Button,
                        enabled = eligible && current, onClickLabel = "查看${work.title}详情") { open(work) }
                    .motionPress(interaction, enabled = eligible && current, pressedScale = .989f)
                if (stack) Column(action, horizontalAlignment = Alignment.CenterHorizontally,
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
                            if (next >= 0) scope.launch {
                                if (motion && abs(next - pager.settledPage) == 1) pager.animateScrollToPage(next,
                                    animationSpec = tween(MangaMotion.Content, easing = MangaMotion.EnterEasing))
                                else pager.scrollToPage(next)
                            }
                        }, onOpen = open, desktopActions = { emptyList() }, onArtwork = false, gap = gap)
                }
            }
        }
    }
}
