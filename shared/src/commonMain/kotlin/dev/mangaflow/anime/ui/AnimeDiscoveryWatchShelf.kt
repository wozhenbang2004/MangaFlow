package dev.mangaflow.anime.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.ScrollableDefaults
import androidx.compose.foundation.gestures.snapping.SnapPosition
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.decode.DataSource
import coil3.request.ImageRequest
import coil3.request.crossfade
import dev.chrisbanes.haze.glass.LocalGlassAccessibilitySettings
import dev.mangaflow.anime.AnimeLibraryEntry
import dev.mangaflow.anime.canonicalBangumiId
import dev.mangaflow.anime.canonicalDoubanId
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.imagePlatformContext
import dev.mangaflow.platform.platformKind
import dev.mangaflow.ui.motion.LocalMotionEnabled
import dev.mangaflow.ui.motion.MangaMotion
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.motion.motionPress
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun AnimeDiscoveryWatchShelf(entries: List<AnimeLibraryEntry>, scroll: LazyListState, active: Boolean,
    onOpenHistory: () -> Unit, continuationLabel: (AnimeLibraryEntry) -> String,
    onEpisodeHistory: (AnimeLibraryEntry) -> Unit, onResume: (AnimeLibraryEntry) -> Unit) {
    if (entries.isEmpty()) return
    val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    val motion = LocalMotionEnabled.current
    val scope = rememberCoroutineScope()
    val keys = remember(entries) { entries.map { it.subject.id } }
    var pagingTarget by remember(scroll) { mutableStateOf<Int?>(null) }
    var pagingJob by remember(scroll) { mutableStateOf<Job?>(null) }
    var pageRevision by remember(scroll) { mutableIntStateOf(0) }
    DisposableEffect(scroll, keys, active, motion) {
        onDispose {
            pageRevision++
            pagingJob?.cancel()
            pagingTarget = null
        }
    }
    fun turn(direction: Int) {
        if (!active) return
        val layout = scroll.layoutInfo
        val visible = layout.visibleItemsInfo.count {
            it.offset >= layout.viewportStartOffset && it.offset + it.size <= layout.viewportEndOffset
        }.coerceAtLeast(1)
        val leading = pagingTarget ?: (scroll.firstVisibleItemIndex +
            if (direction < 0 && scroll.firstVisibleItemScrollOffset > 0) 1 else 0)
        val target = (leading + visible * direction).coerceIn(0, entries.lastIndex)
        if (pagingTarget == target) return
        val revision = ++pageRevision
        pagingJob?.cancel()
        pagingTarget = target
        pagingJob = scope.launch {
            try {
                if (motion) scroll.animateScrollToItem(target) else scroll.scrollToItem(target)
            } finally {
                if (pageRevision == revision) pagingTarget = null
            }
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val wide = maxWidth >= 600.dp * scale
        val phone = !wide && platformKind == PlatformKind.ANDROID
        val gap = if (wide) 14.dp else 10.dp
        val targetWidth = (if (wide) 200.dp else 264.dp) * scale
        val across = ((maxWidth + gap) / (targetWidth + gap)).toInt().coerceAtLeast(1)
        val cardWidth = when {
            (phone || wide) && entries.size == 1 -> maxWidth
            phone -> (maxWidth - 40.dp).coerceAtLeast(minOf(maxWidth, 236.dp * scale)).coerceAtMost(354.dp * scale)
            entries.size == 1 -> minOf(maxWidth, (if (wide) 260.dp else 344.dp) * scale)
            across > 1 -> (maxWidth - gap * (across - 1)) / across
            else -> (maxWidth - 64.dp).coerceAtLeast(targetWidth).coerceAtMost(344.dp * scale).coerceAtMost(maxWidth)
        }
        val paged = platformKind == PlatformKind.DESKTOP && entries.size > across
        val separateControls = paged && maxWidth < 200.dp * scale
        val useHistoryIcon = maxWidth < 160.dp * scale || paged && maxWidth < 250.dp * scale
        val pageControls: @Composable () -> Unit = {
            MotionIconButton({ turn(-1) }, Modifier.size(40.dp), enabled = active && scroll.canScrollBackward,
                tooltip = "较新的观看记录") {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, "较新的观看记录", Modifier.size(18.dp))
            }
            MotionIconButton({ turn(1) }, Modifier.size(40.dp), enabled = active && scroll.canScrollForward,
                tooltip = "较早的观看记录") {
                Icon(Icons.AutoMirrored.Outlined.ArrowForward, "较早的观看记录", Modifier.size(18.dp))
            }
        }
        Column {
            Row(Modifier.fillMaxWidth().heightIn(min = 46.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("继续观看", Modifier.weight(1f).semantics { heading() },
                    style = if (phone) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (paged && !separateControls) pageControls()
                if (useHistoryIcon) {
                    MotionIconButton(onOpenHistory, Modifier.size(44.dp), enabled = active, tooltip = "全部观看历史") {
                        Icon(Icons.Outlined.History, "全部观看历史", Modifier.size(20.dp))
                    }
                } else MotionTextButton(onOpenHistory, enabled = active, contentPadding = PaddingValues(horizontal = 8.dp)) {
                    Text("全部历史", style = MaterialTheme.typography.labelLarge)
                }
            }
            if (separateControls) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                pageControls()
            }
            LazyRow(state = scroll, modifier = Modifier.fillMaxWidth(), userScrollEnabled = active,
                flingBehavior = if (phone && motion && entries.size > 1)
                    rememberSnapFlingBehavior(scroll, SnapPosition.Start) else ScrollableDefaults.flingBehavior(),
                horizontalArrangement = Arrangement.spacedBy(gap), contentPadding = PaddingValues(bottom = 3.dp)) {
                items(entries, key = { it.subject.id }) { entry ->
                    Box(Modifier.width(cardWidth)) {
                        AnimeDiscoveryResumeCard(entry, continuationLabel(entry), active, wide, solo = wide && entries.size == 1,
                            reflow = cardWidth < 220.dp * scale, onEpisodeHistory = { onEpisodeHistory(entry) },
                            onResume = { onResume(entry) })
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AnimeDiscoveryResumeCard(entry: AnimeLibraryEntry, action: String, active: Boolean,
    wide: Boolean, solo: Boolean, reflow: Boolean, onEpisodeHistory: () -> Unit, onResume: () -> Unit) {
    val progress = entry.resume ?: return
    val colors = MaterialTheme.colorScheme
    val accessibility = LocalGlassAccessibilitySettings.current
    val opaque = accessibility.increaseContrast || accessibility.reduceTransparency
    val interaction = remember(entry.subject.id) { MutableInteractionSource() }
    val motion = LocalMotionEnabled.current
    val title = entry.subject.title.ifBlank { entry.subject.originalTitle.ifBlank { "未命名番剧" } }
    val click = Modifier.fillMaxWidth().clip(RoundedCornerShape(if (wide) 12.dp else 16.dp))
        .clickable(interactionSource = interaction, indication = null,
            enabled = active, role = Role.Button, onClickLabel = action, onClick = onResume)
        .motionPress(interaction, enabled = active, pressedScale = .985f)
    val historyButton: @Composable () -> Unit = {
        MotionIconButton(onClick = onEpisodeHistory, enabled = active, modifier = Modifier.size(44.dp),
            tooltip = "逐集观看记录") {
            Icon(Icons.Outlined.History, "《${title}》逐集观看记录", Modifier.size(20.dp), tint = colors.onSurfaceVariant)
        }
    }
    if (solo) {
        val position = animeWatchLocation(entry, progress)
        Row(click.background(colors.surfaceContainerLow).semantics(mergeDescendants = true) {
            stateDescription = position
        }.padding(start = 10.dp, end = 18.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            AnimeResumePoster(entry, title, Modifier.width(144.dp).aspectRatio(16f / 9f), wide = true)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(position, Modifier.clearAndSetSemantics { }, color = colors.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (!progress.completed) animeWatchFraction(progress)?.let { fraction ->
                    key(progress.episodeId) { AnimeWatchProgressLine(fraction, Modifier.widthIn(max = 340.dp)) }
                }
            }
            historyButton()
            Row(Modifier.widthIn(max = 168.dp * LocalDensity.current.fontScale.coerceAtLeast(1f))
                .background(colors.primaryContainer, RoundedCornerShape(50)).padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Filled.PlayArrow, null, Modifier.size(20.dp), tint = colors.onPrimaryContainer)
                Text(action, color = colors.onPrimaryContainer, style = MaterialTheme.typography.labelLarge,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        return
    }
    if (!wide && platformKind == PlatformKind.ANDROID) {
        val savedEpisode = animeWatchedEpisodeName(entry, progress)
        val position = animeWatchPosition(progress)
        Row(click.background(colors.surfaceContainerLow).semantics(mergeDescendants = true) {
            stateDescription = "$savedEpisode，$position"
        }.padding(10.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (!reflow) Box(Modifier.width(52.dp).aspectRatio(2f / 3f)) {
                AnimeResumePoster(entry, title, Modifier.fillMaxSize(), wide = false)
                Box(Modifier.align(Alignment.BottomEnd).padding(3.dp).size(20.dp)
                    .background(colors.primaryContainer, RoundedCornerShape(50)), contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.PlayArrow, null, Modifier.size(14.dp), tint = colors.onPrimaryContainer)
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(title, style = animeWorkTitleStyle(), maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(if (progress.completed) action else savedEpisode, Modifier.clearAndSetSemantics { },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (progress.completed) colors.primary else colors.onSurfaceVariant,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (!progress.completed) {
                    Text(position, Modifier.clearAndSetSemantics { }, color = colors.onSurfaceVariant,
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    animeWatchFraction(progress)?.let { fraction ->
                        key(progress.episodeId) { AnimeWatchProgressLine(fraction, Modifier.padding(top = 3.dp)) }
                    }
                } else if (!reflow) Text("$savedEpisode · $position", Modifier.clearAndSetSemantics { },
                    style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            historyButton()
        }
        return
    }
    if (wide) {
        val hovered by interaction.collectIsHoveredAsState()
        val focused by interaction.collectIsFocusedAsState()
        val pressed by interaction.collectIsPressedAsState()
        val keyboard = LocalInputModeManager.current.inputMode == InputMode.Keyboard
        val highlighted = active && (pressed || hovered || focused && keyboard)
        val highlight = animateFloatAsState(if (highlighted) 1f else 0f,
            if (!motion) snap() else if (highlighted) tween(MangaMotion.Content, easing = MangaMotion.EnterEasing)
            else tween(MangaMotion.Quick, easing = MangaMotion.ExitEasing), label = "resume-art-focus")
        val episode = animeWatchedEpisodeName(entry, progress)
        Column(click.semantics { stateDescription = episode + "，" + animeWatchPosition(progress) },
            verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Box(Modifier.fillMaxWidth().aspectRatio(2.04f).clip(RoundedCornerShape(11.dp))) {
                AnimeResumePoster(entry, title, Modifier.matchParentSize().graphicsLayer {
                    val scale = if (motion && !opaque) 1f + .025f * highlight.value else 1f
                    scaleX = scale
                    scaleY = scale
                }, wide = true)
                Box(Modifier.align(Alignment.TopStart).padding(8.dp).size(30.dp).graphicsLayer {
                    alpha = highlight.value
                    if (motion) translationY = (1f - highlight.value) * 3.dp.toPx()
                }.background(colors.surface, RoundedCornerShape(50)).clearAndSetSemantics { },
                    contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.PlayArrow, null, Modifier.size(18.dp), tint = colors.onSurface)
                }
                Text(if (progress.completed) "已看完" else "看到 " + animeTime(progress.positionMs),
                    Modifier.align(Alignment.BottomEnd).padding(7.dp).clearAndSetSemantics { }
                        .background(colors.surface.copy(alpha = if (opaque) 1f else .93f), RoundedCornerShape(6.dp))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                    color = colors.onSurface, style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (!progress.completed) animeWatchFraction(progress)?.let { fraction ->
                    key(progress.episodeId) {
                        AnimeWatchProgressLine(fraction, Modifier.align(Alignment.BottomStart).background(colors.surface))
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(start = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(title, style = animeWorkTitleStyle(), color = colors.onSurface,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(if (progress.completed) action else episode, Modifier.clearAndSetSemantics { },
                        style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                historyButton()
            }
        }
        return
    }
    val details: @Composable () -> Unit = {
        Text(animeWatchedEpisodeName(entry, progress), color = colors.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall, maxLines = if (reflow) 2 else 1, overflow = TextOverflow.Ellipsis)
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(9.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(Modifier.clearAndSetSemantics { }, verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                Icon(Icons.Filled.PlayArrow, null, Modifier.size(15.dp), tint = colors.primary)
                Text(action, color = colors.primary, style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold)
            }
            Text(animeWatchPosition(progress), color = colors.onSurfaceVariant,
                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"))
        }
        if (!progress.completed) animeWatchFraction(progress)?.let { fraction ->
            key(progress.episodeId) { AnimeWatchProgressLine(fraction, Modifier.padding(top = 2.dp)) }
        }
    }
    Column(click.background(colors.surfaceContainerLow.copy(alpha = if (opaque) 1f else .77f))
        .padding(horizontal = 10.dp, vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(11.dp)) {
            if (!reflow) AnimeResumePoster(entry, title, Modifier.width(55.dp).aspectRatio(2f / 3f), wide = false)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(title, style = animeWorkTitleStyle(), color = colors.onSurface,
                    maxLines = if (reflow) 3 else 2, overflow = TextOverflow.Ellipsis)
                if (!reflow) details()
            }
            historyButton()
        }
        if (reflow) details()
    }
}

@Composable
private fun AnimeResumePoster(entry: AnimeLibraryEntry, title: String, modifier: Modifier, wide: Boolean) {
    val subject = entry.subject
    val detail = entry.catalogDetail?.takeIf { it.subject.id == subject.id }
    val candidates = remember(subject, detail?.subject, entry.nativeMetadata, detail?.metadataSubject, entry.metadataAutoMatchDisabled) {
        val linked = if ("native-source" in subject.externalIds || subject.canonicalDoubanId() != null)
            entry.nativeMetadata ?: detail?.metadataSubject?.takeUnless { entry.metadataAutoMatchDisabled }
        else null
        listOfNotNull(subject, detail?.subject, linked?.takeIf { it.canonicalBangumiId() != null })
            .filter { it.coverUrl.isNotBlank() }.map { it.coverUrl to animePosterSourceId(it) }.distinct()
    }
    var selection by remember(candidates) { mutableIntStateOf(0) }
    var imageVisible by remember(candidates) { mutableStateOf(false) }
    var freshImage by remember(candidates) { mutableStateOf(false) }
    val access = LocalGlassAccessibilitySettings.current
    val fade = LocalMotionEnabled.current && !access.increaseContrast && !access.reduceTransparency
    val imageAlpha = key(candidates) {
        animateFloatAsState(if (imageVisible) 1f else 0f,
            if (fade && freshImage) tween(MangaMotion.Content, easing = MangaMotion.EnterEasing) else snap(),
            label = "resume-art-arrival")
    }
    val colors = MaterialTheme.colorScheme
    val initial = remember(title) { title.firstOrNull { it.isLetterOrDigit() }?.uppercaseChar()?.toString() }
    Box(modifier.clearAndSetSemantics { }
        .clip(RoundedCornerShape(if (wide) 11.dp else 9.dp)).background(colors.secondaryContainer), contentAlignment = Alignment.Center) {
        val placeholder by remember(imageAlpha) { derivedStateOf { imageAlpha.value < 1f } }
        if (placeholder) Box(Modifier.matchParentSize().graphicsLayer { alpha = 1f - imageAlpha.value },
            contentAlignment = Alignment.Center) {
            if (initial != null) Text(initial, style = animeWorkTitleStyle(large = true), color = colors.onSecondaryContainer,
                maxLines = 1)
            else Icon(Icons.Outlined.Movie, null, Modifier.size(22.dp), tint = colors.onSecondaryContainer)
        }
        val index = selection
        candidates.getOrNull(index)?.let { (url, source) ->
            val context = LocalMangaContext.current
            val request = remember(context, source, url) {
                ImageRequest.Builder(imagePlatformContext(context)).animeArtwork(url, source).crossfade(false).build()
            }
            key(request) {
                AsyncImage(request, null, Modifier.fillMaxSize().graphicsLayer { alpha = imageAlpha.value }, contentScale = ContentScale.Crop,
                    alignment = if (wide) BiasAlignment(0f, -.56f) else Alignment.Center,
                    onSuccess = {
                        if (selection == index) {
                            if (!imageVisible) freshImage = it.result.dataSource != DataSource.MEMORY_CACHE
                            imageVisible = true
                        }
                    },
                    onError = {
                        if (selection == index) {
                            imageVisible = false
                            selection = index + 1
                        }
                    })
            }
        }
    }
}
