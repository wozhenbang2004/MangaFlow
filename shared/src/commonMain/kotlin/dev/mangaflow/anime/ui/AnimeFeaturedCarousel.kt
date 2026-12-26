package dev.mangaflow.anime.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PageSize
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Tv
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import coil3.compose.AsyncImagePainter
import coil3.compose.AsyncImage
import coil3.compose.rememberAsyncImagePainter
import coil3.Image as CoilImage
import coil3.memory.MemoryCache
import coil3.request.ImageRequest
import coil3.decode.DataSource
import coil3.request.crossfade
import dev.chrisbanes.haze.glass.LocalGlassAccessibilitySettings
import dev.mangaflow.anime.AnimeDiscoveryItem
import dev.mangaflow.anime.discoveryProvider
import dev.mangaflow.platform.*
import dev.mangaflow.ui.LocalMangaWindow
import dev.mangaflow.ui.mangaCoverCard
import dev.mangaflow.ui.rememberPagerItems
import dev.mangaflow.ui.motion.FeelEvent
import dev.mangaflow.ui.motion.LocalDesktopKeyboardFocus
import dev.mangaflow.ui.motion.rememberFeelFeedback
import dev.mangaflow.ui.motion.LocalMotionEnabled
import dev.mangaflow.ui.motion.LocalTouchExplorationEnabled
import dev.mangaflow.ui.motion.MangaMotion
import dev.mangaflow.ui.motion.MotionButton
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.motionPress
import dev.mangaflow.ui.motion.sceneArrival
import dev.mangaflow.ui.platform.*
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs

internal data class AnimeFeaturedEntry(
    val key: String,
    val title: String,
    val coverUrl: String,
    val sourceId: String,
    val caption: String,
    val discoveryItem: AnimeDiscoveryItem,
)

private data class FeaturedPosterInfo(val aspect: Float, val cacheKey: MemoryCache.Key?)

private const val DESKTOP_ANIME_FEATURED_INTERVAL_MILLIS = 6_000L

/** Keep the selected work prominent while its neighbors prepare. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun AnimeFeaturedCarousel(
    entries: List<AnimeFeaturedEntry>,
    active: Boolean,
    visible: Boolean,
    arrival: State<Float>?,
    selectedKey: String?,
    onSelected: (String) -> Unit,
    onOpenScores: (AnimeFeaturedEntry) -> Unit,
    onOpen: (AnimeFeaturedEntry) -> Unit,
    wide: Boolean,
    navigationInset: Dp,
    viewportHeight: Dp,
    pendingCount: Int = 0,
) {
    val slotCount = if (entries.isEmpty()) pendingCount else entries.size
    if (slotCount <= 0) return
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val density = LocalDensity.current
        val motion = LocalMotionEnabled.current
        val window = LocalMangaWindow.current
        val desktop = platformKind == PlatformKind.DESKTOP
        val phone = platformKind == PlatformKind.ANDROID && !wide
        val fontScale = density.fontScale.coerceAtLeast(1f)
        val bodyHeight = (viewportHeight - navigationInset).coerceAtLeast(1.dp)
        val stageControls = if (slotCount > 1) 48.dp else 0.dp
        val fullStage = if (wide) bodyHeight >= 242.dp * fontScale + stageControls
            else !phone && maxWidth >= 300.dp * fontScale && bodyHeight >= 418.dp * fontScale + stageControls
        // A short landscape has space for a complete work and its controls side by side.
        // Budget the controls before picking the stage, rather than making it as tall as a portrait poster.
        val shortWideStage = wide && !fullStage && bodyHeight >= 156.dp * fontScale + stageControls
        val stage = fullStage || shortWideStage
        val edgeToEdge = wide || stage || phone
        val accessibility = LocalGlassAccessibilitySettings.current
        val upperStripHeight = 106.dp
        val upperStrip = wide && fullStage && slotCount in 2..6 &&
            !accessibility.increaseContrast && !accessibility.reduceTransparency &&
            maxWidth >= 700.dp * fontScale && bodyHeight >= 390.dp * fontScale + upperStripHeight &&
            maxWidth >= (navigationInset + minOf(bodyHeight - 22.dp, maxWidth * 1.65f)) * .95f
        val galleryInset = if (edgeToEdge) 0.dp else ((maxWidth - 700.dp) / 2f).coerceAtLeast(0.dp)
        val peek = if (!edgeToEdge && !desktop && slotCount > 1) 18.dp else 0.dp
        val preferredWidth = (maxWidth - galleryInset * 2 - peek).coerceAtLeast(1.dp)
        val compactLayout = !wide && (preferredWidth < 272.dp * fontScale || fontScale > 1.35f)
        val footerHeight = when {
            slotCount == 1 || upperStrip -> 0.dp
            edgeToEdge || desktop -> 48.dp
            else -> 10.dp
        }
        val itemHeight = when {
            // Budget the recommendation, pager targets and the next viewing action together.
            // The image can crop. The title and the score still need room at large font scales.
            phone -> maxOf(86.dp + 100.dp * fontScale, minOf(bodyHeight * .35f, preferredWidth * .72f, 286.dp))
            shortWideStage -> navigationInset + bodyHeight - footerHeight - 8.dp
            stage -> navigationInset + minOf(bodyHeight - footerHeight - 22.dp, preferredWidth * 1.65f)
            wide && desktop -> {
                val preferred = (bodyHeight * .40f).coerceIn(154.dp * fontScale, 312.dp * fontScale)
                navigationInset + minOf(preferred, (bodyHeight - footerHeight).coerceAtLeast(1.dp))
            }
            wide -> navigationInset + (bodyHeight * .45f)
                .coerceIn(156.dp * fontScale, 360.dp * fontScale)
            compactLayout -> 110.dp + 82.dp * fontScale
            window.shortHeight -> (window.height * .42f).coerceIn(136.dp, 192.dp)
            else -> (preferredWidth * .63f).coerceIn(174.dp, 270.dp)
        }
        val galleryHeight = itemHeight + footerHeight + if (edgeToEdge) 0.dp else 8.dp
        // Keep the shelf and shortcuts stationary on a cold start. No pager, image
        // requests, timers or focusable controls exist until the catalogue arrives.
        if (entries.isEmpty()) {
            val colors = MaterialTheme.colorScheme
            val ink = colors.onSurface.copy(alpha = .10f)
            val shape = if (stage) RoundedCornerShape(0.dp) else RoundedCornerShape(20.dp)
            Box(Modifier.fillMaxWidth().height(galleryHeight).clearAndSetSemantics {
                contentDescription = "正在载入热门番剧"
            }) {
                Box(Modifier.fillMaxWidth().height(itemHeight).padding(horizontal = galleryInset)
                    .clip(shape).background(colors.surfaceContainerLow).padding(top = navigationInset)) {
                    if (wide) Spacer(Modifier.align(Alignment.CenterEnd).fillMaxWidth(.45f).fillMaxHeight()
                        .background(colors.surfaceContainerHigh, RoundedCornerShape(12.dp)))
                    Column(Modifier.align(if (wide) Alignment.CenterStart else Alignment.BottomStart)
                        .fillMaxWidth(if (wide) .55f else 1f).padding(if (wide) 28.dp else 16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Spacer(Modifier.fillMaxWidth(.72f).height(17.dp).background(ink, RoundedCornerShape(6.dp)))
                        Spacer(Modifier.fillMaxWidth(.40f).height(9.dp).background(ink, RoundedCornerShape(4.dp)))
                    }
                }
            }
            return@BoxWithConstraints
        }
        val pages = rememberPagerItems(entries) { it.key }
        val state = rememberPagerState(
            initialPage = entries.indexOfFirst { it.key == selectedKey }.coerceAtLeast(0),
            pageCount = pages.pageCount,
        )
        val latestOnSelected by rememberUpdatedState(onSelected)
        fun settledKey() = state.layoutInfo.visiblePagesInfo.firstOrNull { it.index == state.settledPage }?.key as? String
        LaunchedEffect(state) {
            snapshotFlow { if (state.isScrollInProgress) null else settledKey() }.collect { key -> key?.let(latestOnSelected) }
        }
        val scope = rememberCoroutineScope()
        val feedback = rememberFeelFeedback()
        val pageKeys = remember(entries) { entries.map { it.key } }
        var requestedKey by remember(state) { mutableStateOf<String?>(null) }
        var selectionJob by remember(state) { mutableStateOf<Job?>(null) }
        var commandGeneration by remember(state) { mutableIntStateOf(0) }
        fun navigationIndex(): Int = requestedKey?.let(pageKeys::indexOf)?.takeIf { it >= 0 } ?: state.currentPage
        fun selectPage(index: Int): Boolean {
            val target = pageKeys.getOrNull(index) ?: return false
            if (!active || requestedKey == target || requestedKey == null && !state.isScrollInProgress && settledKey() == target) return false
            val generation = ++commandGeneration
            selectionJob?.cancel()
            requestedKey = target
            feedback.perform(FeelEvent.Selection)
            selectionJob = scope.launch {
                try {
                    val distance = abs(index - state.currentPage)
                    if (motion) state.animateScrollToPage(index, animationSpec = tween(
                        durationMillis = if (distance <= 1) MangaMotion.Content else MangaMotion.Enter,
                        easing = MangaMotion.EnterEasing))
                    else state.scrollToPage(index)
                } finally {
                    if (generation == commandGeneration) requestedKey = null
                }
            }
            return true
        }
        LaunchedEffect(state, pageKeys, active) {
            if (!active) return@LaunchedEffect
            var drag: DragInteraction.Start? = null
            var origin: String? = null
            var generation = commandGeneration
            try {
                state.interactionSource.interactions.collectLatest { event ->
                    when (event) {
                        is DragInteraction.Start -> {
                            selectionJob?.cancel()
                            requestedKey = null
                            drag = event
                            origin = settledKey()
                            generation = commandGeneration
                        }
                        is DragInteraction.Cancel -> {
                            if (event.start !== drag) return@collectLatest
                            drag = null
                        }
                        is DragInteraction.Stop -> {
                            if (event.start !== drag) return@collectLatest
                            drag = null
                            val from = origin
                            // The fling starts after the pointer release, and a later gesture can cancel this wait.
                            withFrameNanos { }
                            val landed = snapshotFlow { if (state.isScrollInProgress) null else settledKey() }.first { it != null }
                            if (generation == commandGeneration && from != null && from != landed) feedback.perform(FeelEvent.Selection)
                        }
                        else -> Unit
                    }
                }
            } finally {
                selectionJob?.cancel()
                requestedKey = null
            }
        }
        val fling = PagerDefaults.flingBehavior(state,
            snapAnimationSpec = if (motion) spring(dampingRatio = MangaMotion.GestureDamping,
                stiffness = MangaMotion.GestureStiffness) else snap())
        val position = remember(state, entries.size) {
            derivedStateOf { (state.currentPage + state.currentPageOffsetFraction)
                .coerceIn(0f, entries.lastIndex.toFloat()) }
        }
        val artworkKeys = remember(entries) { entries.map { it.sourceId to it.coverUrl } }
        val readyCovers = remember { mutableStateMapOf<Pair<String, String>, FeaturedPosterInfo>() }
        val coverTints = remember { mutableStateMapOf<Pair<String, String>, Color>() }
        LaunchedEffect(artworkKeys) {
            val current = artworkKeys.toSet()
            readyCovers.keys.filterNot { it in current }.forEach { readyCovers.remove(it) }
            coverTints.keys.filterNot { it in current }.forEach { coverTints.remove(it) }
        }
        val currentCoverReady = artworkKeys[state.currentPage.coerceIn(artworkKeys.indices)] in readyCovers
        val carouselInteraction = remember { MutableInteractionSource() }
        val hovered by carouselInteraction.collectIsHoveredAsState()
        val dragged by state.interactionSource.collectIsDraggedAsState()
        val inputMode = LocalInputModeManager.current
        val desktopKeyboard = LocalDesktopKeyboardFocus.current
        fun previewFocusedPage(index: Int) {
            val keyboardInput = if (desktop) desktopKeyboard?.value == true else inputMode.inputMode == InputMode.Keyboard
            if (keyboardInput) selectPage(index)
        }
        var hasFocus by remember { mutableStateOf(false) }
        val keyboardFocus = hasFocus && inputMode.inputMode == InputMode.Keyboard
        val resumed = LocalLifecycleOwner.current.lifecycle.currentStateAsState().value.isAtLeast(Lifecycle.State.RESUMED)
        val allowRotation = desktop && motion && entries.size > 1 && !LocalTouchExplorationEnabled.current
        var rotationRequested by rememberSaveable { mutableStateOf(true) }
        LaunchedEffect(keyboardFocus) { if (keyboardFocus) rotationRequested = false }
        val autoAdvance = allowRotation && rotationRequested && active && visible && resumed &&
            LocalWindowInfo.current.isWindowFocused && !hovered && !dragged && !keyboardFocus
        val settledPage = state.settledPage.coerceIn(entries.indices)
        LaunchedEffect(autoAdvance, state, pageKeys, artworkKeys, settledPage, requestedKey) {
            if (!autoAdvance || requestedKey != null) return@LaunchedEffect
            snapshotFlow { !state.isScrollInProgress }.first { it }
            delay(DESKTOP_ANIME_FEATURED_INTERVAL_MILLIS)
            val next = (settledPage + 1) % pageKeys.size
            // Let the adjacent decode finish briefly, then continue even on a failed image.
            if (artworkKeys[next] !in readyCovers) withTimeoutOrNull(1_500L) {
                snapshotFlow { artworkKeys[next] in readyCovers }.first { it }
            }
            if (state.isScrollInProgress || requestedKey != null || state.settledPage != settledPage) return@LaunchedEffect
            val target = if (artworkKeys[next] in readyCovers) next else
                (2 until pageKeys.size).asSequence().map { (settledPage + it) % pageKeys.size }
                    .firstOrNull { artworkKeys[it] in readyCovers } ?: next
            if (target == settledPage + 1) state.animateScrollToPage(target, animationSpec =
                tween(MangaMotion.Enter, easing = MangaMotion.EnterEasing))
            else state.scrollToPage(target)
        }
        val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
        fun decodePixels(size: Dp): Int = with(density) {
            val step = if (edgeToEdge) 128 else 64
            ((size.roundToPx().coerceAtLeast(1) + step - 1) / step) * step
        }
        val imageWidthPx = decodePixels(preferredWidth).coerceAtMost(if (phone) 1280 else 2048)
        val imageHeightPx = decodePixels(if (wide && !stage) itemHeight * 1.7f else itemHeight)
            .let { if (stage) it.coerceAtMost(2048) else it }
        var stripHasFocus by remember { mutableStateOf(false) }
        val rotationButton: @Composable () -> Unit = {
            if (allowRotation) {
                val rotationAction = if (rotationRequested) "暂停自动轮换" else "继续自动轮换"
                MotionIconButton(onClick = { rotationRequested = !rotationRequested },
                    modifier = Modifier.size(44.dp), enabled = active, tooltip = rotationAction) {
                    Icon(if (rotationRequested) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                        rotationAction, Modifier.size(17.dp))
                }
            }
        }
        Box(Modifier.fillMaxWidth().height(galleryHeight)
            .then(if (desktop) Modifier.hoverable(carouselInteraction, enabled = active)
                .onFocusChanged { hasFocus = it.hasFocus } else Modifier)
            .onPreviewKeyEvent { event ->
                if (!active || entries.size <= 1 || event.type != KeyEventType.KeyDown ||
                    event.isAltPressed || event.isCtrlPressed || event.isMetaPressed) false
                // Within the poster strip, arrows can move focus and Enter selects without opening.
                else if (stripHasFocus) false
                else when (event.key) {
                    Key.DirectionLeft -> selectPage(navigationIndex() + if (rtl) 1 else -1)
                    Key.DirectionRight -> selectPage(navigationIndex() + if (rtl) -1 else 1)
                    else -> false
                }
            }.focusGroup()) {
            if (upperStrip) AnimeFeaturedPosterStrip(entries, settledPage, active, visible,
                onSelect = { selectPage(it) }, onPreviewFocus = ::previewFocusedPage, rotationButton = rotationButton,
                modifier = Modifier.align(Alignment.TopStart).zIndex(1f).sceneArrival(arrival, 2, 8.dp)
                    .padding(start = 24.dp, top = navigationInset + 8.dp)
                    .onFocusChanged { stripHasFocus = it.hasFocus }.focusGroup())
            HorizontalPager(state = state, pageSize = PageSize.Fixed(preferredWidth),
                contentPadding = PaddingValues(start = galleryInset, end = galleryInset + peek,
                    top = if (edgeToEdge) 0.dp else 2.dp, bottom = if (edgeToEdge) 0.dp else 6.dp),
                pageSpacing = if (edgeToEdge) 0.dp else 6.dp,
                beyondViewportPageCount = if (visible && (desktop || currentCoverReady)) 1 else 0,
                flingBehavior = fling, userScrollEnabled = active,
                key = pages.pageKey,
                modifier = Modifier.fillMaxWidth().height(itemHeight + if (edgeToEdge) 0.dp else 8.dp)
                    .semantics { stateDescription = "番剧 " + (state.settledPage.coerceIn(entries.indices) + 1) + " / " + entries.size }) { index ->
                val item = pages.itemAt(index, entries) ?: return@HorizontalPager
                val emphasis = { (1f - abs(index - position.value)).coerceIn(0f, 1f) }
                val settled = state.settledPage == index
                val acceptTap = active && !state.isScrollInProgress
                val key = item.sourceId to item.coverUrl
                AnimeFeaturedCard(item, compactLayout, wide, stage, shortWideStage, upperStrip,
                    navigationInset + if (upperStrip) upperStripHeight else 0.dp,
                    imageWidthPx, imageHeightPx, readyCovers[key], arrival = arrival,
                    onReady = { readyCovers[key] = it }, onTint = { coverTints[key] = it },
                    modifier = Modifier.fillMaxWidth().height(itemHeight).graphicsLayer {
                        val scale = if (motion && !edgeToEdge) .978f + .022f * emphasis() else 1f
                        scaleX = scale
                        scaleY = scale
                    }.then(when {
                        phone -> Modifier.clip(RoundedCornerShape(20.dp))
                        stage -> Modifier.clipToBounds()
                        wide -> Modifier.clip(RoundedCornerShape(bottomStart = 14.dp, bottomEnd = 14.dp))
                        else -> Modifier.mangaCoverCard(if (desktop) 17.dp else 20.dp, shadowRadius = if (desktop) 4.dp else 11.dp)
                    }),
                    offset = { if (motion) (index - position.value).coerceIn(-1f, 1f) *
                        (if (rtl) -1f else 1f) else 0f },
                    enabled = acceptTap && (!upperStrip || settled), scoresEnabled = acceptTap && settled,
                    actionLabel = if (settled) "查看详情" else "选中这部推荐番剧",
                    onOpenScores = onOpenScores, onOpen = { entry ->
                        if (active && !state.isScrollInProgress) {
                            if (state.settledPage == index) onOpen(entry) else selectPage(index)
                        }
                    })
            }
            if (entries.size > 1 && !upperStrip) Row(Modifier.align(Alignment.BottomStart)
                .fillMaxWidth().padding(end = peek).height(footerHeight).sceneArrival(arrival, 2, 8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                rotationButton()
                if (desktop && !wide) MotionIconButton(onClick = { selectPage(navigationIndex() - 1) },
                    enabled = active && navigationIndex() > 0, modifier = Modifier.size(44.dp),
                    tooltip = "上一部番剧") {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, "上一部番剧", Modifier.size(18.dp))
                }
                Box(Modifier.weight(1f).fillMaxHeight(),
                    contentAlignment = if (wide) Alignment.CenterStart else Alignment.Center) {
                    val color = MaterialTheme.colorScheme.onSurface
                    val contrast = LocalGlassAccessibilitySettings.current.increaseContrast
                    val slotWidth = when {
                        desktop -> 44.dp
                        edgeToEdge -> 48.dp
                        else -> 14.dp
                    }
                    Box(Modifier.width(slotWidth * entries.size).fillMaxHeight(), contentAlignment = Alignment.Center) {
                        Canvas(Modifier.fillMaxWidth().height(3.dp).clearAndSetSemantics { }) {
                            val slot = size.width / entries.size
                            fun x(index: Float) = (if (rtl) entries.lastIndex - index else index) * slot + slot / 2f
                            repeat(entries.size) { i ->
                                val center = x(i.toFloat())
                                val half = if (desktop || phone) minOf(slot * .25f, 7.dp.toPx()) else size.height / 2f
                                val alpha = if (desktop) { if (contrast) .65f else .34f }
                                    else if (contrast) .56f else if (phone) .38f else .28f
                                drawRoundRect(color.copy(alpha = alpha),
                                    Offset(center - half, 0f), Size(half * 2f, size.height),
                                    CornerRadius(size.height / 2f))
                            }
                            // Both ends are driven by this drag's exact distance. Reversing the drag
                            // retracts the leading end before extending back toward the previous stop.
                            val page = if (motion) position.value else state.currentPage.toFloat().coerceIn(0f, entries.lastIndex.toFloat())
                            val start = page.toInt()
                            val next = (start + 1).coerceAtMost(entries.lastIndex)
                            val t = page - start
                            val rear = x(start + t * t)
                            val front = x(start + t * (2f - t))
                            val half = minOf(slot * .32f, (if (desktop) 11.dp else 8.dp).toPx())
                            val firstColor = coverTints[artworkKeys[start]] ?: color
                            val nextColor = coverTints[artworkKeys[next]] ?: color
                            val marker = if (contrast) color else lerp(color, lerp(firstColor, nextColor, t), .24f)
                            drawRoundRect(marker, Offset(minOf(rear, front) - half, 0f),
                                Size(abs(front - rear) + 2f * half, size.height), CornerRadius(size.height / 2f))
                        }
                        if (edgeToEdge || desktop) Row(Modifier.fillMaxSize().selectableGroup()
                            .onFocusChanged { stripHasFocus = it.hasFocus }.focusGroup()) {
                            entries.forEachIndexed { index, entry ->
                                key(entry.key) {
                                    val markerInteraction = remember { MutableInteractionSource() }
                                    val marker = Modifier.weight(1f).fillMaxHeight().onFocusChanged {
                                        if (it.isFocused) previewFocusedPage(index)
                                    }
                                    val selection = if (desktop) marker.selectable(selected = index == state.settledPage,
                                        interactionSource = markerInteraction, indication = null,
                                        enabled = active, role = Role.Tab, onClick = { selectPage(index) })
                                        .motionPress(markerInteraction, enabled = active, pressedScale = .97f)
                                    else marker.selectable(selected = index == state.settledPage,
                                        enabled = active, role = Role.Tab, onClick = { selectPage(index) })
                                    Box(selection.semantics { contentDescription = entry.title })
                                }
                            }
                        }
                    }
                }
                if (desktop && wide) MotionIconButton(onClick = { selectPage(navigationIndex() - 1) },
                    enabled = active && navigationIndex() > 0, modifier = Modifier.size(44.dp), tooltip = "上一部番剧") {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, "上一部番剧", Modifier.size(18.dp))
                }
                if (desktop) MotionIconButton(onClick = { selectPage(navigationIndex() + 1) },
                    enabled = active && navigationIndex() < entries.lastIndex, modifier = Modifier.size(44.dp),
                    tooltip = "下一部番剧") {
                    Icon(Icons.AutoMirrored.Outlined.ArrowForward, "下一部番剧", Modifier.size(18.dp))
                }
            }
        }
    }
}

/** Selection is separate from entering a work. The hero pager remains the only selection owner. */
@Composable
private fun AnimeFeaturedPosterStrip(
    entries: List<AnimeFeaturedEntry>,
    selected: Int,
    active: Boolean,
    visible: Boolean,
    onSelect: (Int) -> Unit,
    onPreviewFocus: (Int) -> Unit,
    rotationButton: @Composable () -> Unit,
    modifier: Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val context = LocalMangaContext.current
    val motion = LocalMotionEnabled.current
    val contrast = LocalGlassAccessibilitySettings.current.increaseContrast
    val tileShape = RoundedCornerShape(7.dp)
    Row(modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        entries.forEachIndexed { index, entry ->
            key(entry.key) {
                val interaction = remember { MutableInteractionSource() }
                var focused by remember { mutableStateOf(false) }
                val highlighted = index == selected
                val hovered = interaction.collectIsHoveredAsState()
                // Atlas shelf: the hit box and neighbouring covers never move.
                val raised = active && (hovered.value || focused)
                val lift = animateFloatAsState(if (raised) 1f else 0f,
                    if (motion) tween(165, easing = MangaMotion.EnterEasing) else snap(), label = "poster-pick")
                Box(Modifier.size(58.dp, 87.dp).onFocusChanged {
                    focused = it.isFocused
                    if (focused) onPreviewFocus(index)
                }
                    .selectable(selected = highlighted, interactionSource = interaction, indication = null,
                        enabled = active, role = Role.Tab, onClick = { onSelect(index) })
                    .semantics { contentDescription = entry.title }
                    .motionPress(interaction, enabled = active, pressedScale = .97f)
                    .drawBehind {
                        if (highlighted) drawCircle(colors.primary, 2.dp.toPx(),
                            Offset(size.width / 2f, size.height - 2.dp.toPx()))
                        if (focused && !highlighted) drawCircle(colors.onSurface, 1.6.dp.toPx(),
                            Offset(size.width / 2f, size.height - 2.dp.toPx()))
                    }.padding(start = 3.dp, end = 3.dp, top = 4.dp, bottom = 7.dp)
                    .graphicsLayer {
                        if (motion) translationY = -4.dp.toPx() * lift.value
                        alpha = if (highlighted || contrast) 1f else .73f + .27f * lift.value
                    }.clip(tileShape).background(colors.surfaceVariant),
                    contentAlignment = Alignment.Center) {
                    var photoReady by remember(entry.sourceId, entry.coverUrl) { mutableStateOf(false) }
                    if (!photoReady) Icon(Icons.Outlined.Tv, null, Modifier.size(20.dp), tint = colors.onSurfaceVariant)
                    // The search overlay pauses navigation and prefetch. Keep decoded
                    // thumbnails mounted beneath its glass until the shelf leaves composition.
                    if ((visible || photoReady) && entry.coverUrl.isNotBlank()) {
                        // This is a thumbnail, never a second hero bitmap. Keep the original artwork
                        // proportion, even when a source supplied a wide image rather than a poster.
                        val preview = remember(context, entry.sourceId, entry.coverUrl) {
                            ImageRequest.Builder(imagePlatformContext(context)).animeArtwork(entry.coverUrl, entry.sourceId)
                                .size(144, 216).crossfade(false).build()
                        }
                        AsyncImage(preview, null, Modifier.matchParentSize(), contentScale = ContentScale.Fit,
                            onSuccess = { photoReady = true }, onError = { photoReady = false })
                    }
                }
            }
        }
        rotationButton()
    }
}

@Composable
private fun AnimeFeaturedCard(
    entry: AnimeFeaturedEntry,
    stacked: Boolean,
    wide: Boolean,
    stage: Boolean,
    shortWideStage: Boolean,
    explicitOpen: Boolean,
    navigationInset: Dp,
    imageWidthPx: Int,
    imageHeightPx: Int,
    previousPoster: FeaturedPosterInfo?,
    arrival: State<Float>?,
    onReady: (FeaturedPosterInfo) -> Unit,
    onTint: (Color) -> Unit,
    modifier: Modifier,
    offset: () -> Float,
    enabled: Boolean,
    scoresEnabled: Boolean,
    actionLabel: String,
    onOpenScores: (AnimeFeaturedEntry) -> Unit,
    onOpen: (AnimeFeaturedEntry) -> Unit,
) {
    val context = LocalMangaContext.current
    val item = entry.discoveryItem
    val scores = observedAnimeRatingSnapshot(item.subject, item.sourceScores, enabled = false).scores
    val primaryScore = scores.firstOrNull { it.provider == item.discoveryProvider } ?: scores.firstOrNull()
    val motion = LocalMotionEnabled.current
    val accessibility = LocalGlassAccessibilitySettings.current
    val solidCaption = accessibility.reduceTransparency || accessibility.increaseContrast
    val desktopSpread = platformKind == PlatformKind.DESKTOP && !stacked
    val phone = platformKind == PlatformKind.ANDROID && !wide
    val decodeScale = if (phone || desktopSpread && !solidCaption && !stage) ContentScale.Crop else ContentScale.Fit
    val interaction = remember(entry.key) { MutableInteractionSource() }
    val latestOnReady by rememberUpdatedState(onReady)
    var decoded by remember(entry.sourceId, entry.coverUrl) { mutableStateOf<CoilImage?>(null) }
    var deliveredPainter by remember(entry.sourceId, entry.coverUrl) { mutableStateOf<Painter?>(null) }
    var fadeFirstDelivery by remember(entry.sourceId, entry.coverUrl) { mutableStateOf(false) }
    // Only a new request needs a placeholder. Receiving its own cache key must not restart it.
    val request = remember(context, entry.coverUrl, entry.sourceId, imageWidthPx, imageHeightPx) {
        ImageRequest.Builder(imagePlatformContext(context)).animeArtwork(entry.coverUrl, entry.sourceId)
            .softwareBitmap().size(imageWidthPx, imageHeightPx)
            .placeholderMemoryCacheKey(previousPoster?.cacheKey).crossfade(false).build()
    }
    val painter = key(entry.sourceId, entry.coverUrl) {
        rememberAsyncImagePainter(request, contentScale = decodeScale, onSuccess = {
            val image = it.result.image
            if (deliveredPainter == null) fadeFirstDelivery = it.result.dataSource != DataSource.MEMORY_CACHE && previousPoster == null
            deliveredPainter = it.painter
            decoded = image
            val ratio = if (image.height > 0 && image.width > 0) image.width.toFloat() / image.height else 2f / 3f
            latestOnReady(FeaturedPosterInfo(ratio, it.result.memoryCacheKey))
        })
    }
    val imageState by painter.state.collectAsState()
    val artwork = deliveredPainter ?: painter
    val showPlaceholder = deliveredPainter == null && imageState.painter == null &&
        (previousPoster == null || imageState != AsyncImagePainter.State.Empty)
    val colors = MaterialTheme.colorScheme
    val artworkAlpha = key(entry.sourceId, entry.coverUrl) {
        animateFloatAsState(if (deliveredPainter != null || previousPoster != null) 1f else 0f,
            if (fadeFirstDelivery && motion && !solidCaption) tween(MangaMotion.Content, easing = MangaMotion.EnterEasing) else snap(),
            label = "featured-art-arrival")
    }
    val hue = rememberAnimePosterTint(entry.coverUrl, entry.sourceId, decoded)
    val reportTint by rememberUpdatedState(onTint)
    LaunchedEffect(entry.key, hue) { hue?.let(reportTint) }
    val lightPaper = colors.surface.luminance() > .5f
    val paperTarget = hue?.takeUnless { solidCaption }?.let {
        lerp(colors.surface, it, if (stage) .12f else if (wide) .27f else if (lightPaper) .085f else .12f)
    }
        ?: colors.surface
    val paletteMotion = motion && !solidCaption
    val paper = animateColorAsState(paperTarget, if (paletteMotion) tween(MangaMotion.Enter, easing = MangaMotion.EnterEasing)
        else snap(), label = "featured-paper")
    val imageGround = animateColorAsState(hue?.let { lerp(paperTarget, it, if (desktopSpread) .15f else .32f) } ?: paperTarget,
        if (paletteMotion) tween(MangaMotion.Enter, easing = MangaMotion.EnterEasing) else snap(), label = "featured-ground")
    val aspect = previousPoster?.aspect ?: 2f / 3f
    val landscape = aspect >= 1.18f
    val captionInk = if (!stacked && !desktopSpread && !solidCaption)
        lerp(colors.onSurface, colors.onSurfaceVariant, .50f) else colors.onSurfaceVariant
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val cardAction = if (explicitOpen) Modifier else Modifier.clickable(interactionSource = interaction,
        indication = null, role = Role.Button, enabled = enabled, onClickLabel = actionLabel, onClick = { onOpen(entry) })
        .semantics(mergeDescendants = true) {
            contentDescription = listOf(entry.title, entry.caption).filter(String::isNotBlank).joinToString("，")
        }.motionPress(interaction, enabled = enabled, pressedScale = .985f)
    val sharedGlass = dev.mangaflow.ui.glass.LocalDesktopLiveGlass.current
    BoxWithConstraints(modifier.drawBehind {
        drawRect(paper.value, alpha = if (sharedGlass) .10f else 1f)
    }.then(cardAction)) {
        val textScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        if (phone) {
            // Keep one painter and one click target as the user drags. A local scrim follows
            // the measured caption, so a two-line title gets the same contrast as a short one.
            val ink = if (solidCaption) colors.onSurface else Color.White
            val media: @Composable (Modifier) -> Unit = { area ->
                Box(area.sceneArrival(arrival, 0, 8.dp).clipToBounds().drawBehind { drawRect(imageGround.value) },
                    contentAlignment = Alignment.Center) {
                    if (showPlaceholder) Icon(Icons.Outlined.Tv, null, Modifier.size(28.dp), tint = colors.onSurfaceVariant)
                    Image(artwork, null, Modifier.matchParentSize().graphicsLayer {
                        alpha = artworkAlpha.value
                        if (motion && !solidCaption) {
                            val distance = offset()
                            scaleX = 1f + .045f * abs(distance)
                            scaleY = scaleX
                            translationX = -distance * size.width * .02f
                        }
                    }, alignment = BiasAlignment(0f, if (landscape) -.1f else -.46f), contentScale = ContentScale.Crop)
                }
            }
            if (!solidCaption) media(Modifier.matchParentSize())
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Bottom) {
                if (solidCaption) media(Modifier.weight(1f).fillMaxWidth())
                val caption = if (solidCaption) Modifier.background(colors.surface).padding(top = 8.dp)
                    else Modifier.drawWithCache {
                        val base = lerp(Color.Black, paper.value, .065f)
                        val shade = Brush.verticalGradient(0f to Color.Transparent,
                            .35f to base.copy(alpha = .66f), 1f to base.copy(alpha = .94f))
                        onDrawBehind { drawRect(shade) }
                    }.padding(top = 54.dp * textScale)
                Column(caption.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
                    Text(entry.title, Modifier.sceneArrival(arrival, 1).clearAndSetSemantics { }, color = ink,
                        style = animeWorkTitleStyle(large = true).copy(fontSize = 24.sp, lineHeight = 29.sp),
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).sceneArrival(arrival, 2),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(entry.caption.ifBlank { actionLabel }, Modifier.weight(1f).clearAndSetSemantics { },
                            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                            color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (primaryScore != null) Box(Modifier.clip(RoundedCornerShape(10.dp))
                            .clickable(enabled = scoresEnabled, role = Role.Button, onClickLabel = "查看全部来源评分") {
                                onOpenScores(entry.copy(discoveryItem = item.copy(sourceScores = scores)))
                            }.sizeIn(minWidth = 48.dp, minHeight = 48.dp), contentAlignment = Alignment.Center) {
                            AnimeDiscoveryPrimaryScore(primaryScore, foreground = ink, onScores = null)
                        }
                        Icon(Icons.AutoMirrored.Outlined.ArrowForward, null, Modifier.size(18.dp), tint = ink)
                    }
                }
            }
            return@BoxWithConstraints
        }
        if (stage) {
            val sideBySide = shortWideStage || wide && maxWidth >= maxHeight * .95f
            val frameAspect = maxWidth.value / maxHeight.value
            val fullArtwork = sideBySide && landscape && !solidCaption &&
                frameAspect in (aspect * .76f)..(aspect * 1.32f)
            val spacious = maxWidth >= 840.dp * textScale
            val bodyHeight = maxHeight - navigationInset
            val roomy = bodyHeight >= 380.dp * textScale
            val gutter = if (spacious && !shortWideStage) 32.dp else 20.dp
            val stageMargin = if (shortWideStage) 8.dp else if (sideBySide && !roomy) 12.dp else 20.dp
            val titleWidth = minOf(maxWidth * .47f, 500.dp * textScale)
            val artworkSlot: @Composable (Modifier) -> Unit = { area ->
                Box(area.sceneArrival(arrival, 0, 8.dp).clipToBounds(), contentAlignment = Alignment.Center) {
                    if (showPlaceholder) Icon(Icons.Outlined.Tv, null, Modifier.size(28.dp), tint = colors.onSurfaceVariant)
                    Image(artwork, null, Modifier.matchParentSize().graphicsLayer {
                        alpha = artworkAlpha.value
                        if (fullArtwork && motion) {
                            val distance = offset()
                            val scale = 1f + .035f * abs(distance)
                            scaleX = scale
                            scaleY = scale
                            translationX = -distance * minOf(size.width * .013f, 9.dp.toPx())
                        }
                    }, alignment = if (fullArtwork) BiasAlignment(0f, -.24f) else Alignment.Center,
                        contentScale = if (fullArtwork) ContentScale.Crop else ContentScale.Fit)
                }
            }
            val stageCaption: @Composable (Modifier) -> Unit = { area ->
                Column(area.sceneArrival(arrival, 1).padding(start = gutter, top = if (shortWideStage) 8.dp else 12.dp,
                    end = if (fullArtwork) 44.dp else gutter,
                    bottom = stageMargin),
                    verticalArrangement = Arrangement.spacedBy(if (roomy) 9.dp else 5.dp)) {
                    val titleSize = when {
                        roomy && spacious -> 52.sp
                        roomy -> 39.sp
                        shortWideStage -> 28.sp
                        else -> 29.sp
                    }
                    Text(entry.title, if (explicitOpen) Modifier else Modifier.clearAndSetSemantics { }, color = colors.onSurface,
                        style = animeWorkTitleStyle(large = true).copy(fontSize = titleSize, lineHeight = titleSize * 1.15f),
                        maxLines = if (roomy || !sideBySide || shortWideStage && bodyHeight >= 176.dp * textScale) 2 else 1,
                        overflow = TextOverflow.Ellipsis)
                    if (entry.caption.isNotBlank() || primaryScore != null) Row(
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (entry.caption.isNotBlank()) Text(entry.caption,
                            Modifier.weight(1f, fill = false)
                                .then(if (explicitOpen) Modifier else Modifier.clearAndSetSemantics { }),
                            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                            color = colors.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (primaryScore != null) AnimeDiscoveryPrimaryScore(primaryScore, foreground = colors.onSurface,
                            onScores = ({ onOpenScores(entry.copy(discoveryItem = item.copy(sourceScores = scores))) }).takeIf { scoresEnabled })
                    }
                    if (explicitOpen) {
                        MotionButton(onClick = { onOpen(entry) }, enabled = enabled,
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp)) {
                            Text("查看详情", maxLines = 1)
                            Spacer(Modifier.width(6.dp))
                            Icon(Icons.AutoMirrored.Outlined.ArrowForward, null, Modifier.size(15.dp))
                        }
                    } else {
                        // The compact page already exposes this action: avoid a second focus stop.
                        Row(Modifier.clearAndSetSemantics { }.background(colors.primary, RoundedCornerShape(50))
                            .defaultMinSize(minHeight = 38.dp).padding(horizontal = 13.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(actionLabel, style = MaterialTheme.typography.labelLarge, color = colors.onPrimary,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Icon(Icons.AutoMirrored.Outlined.ArrowForward, null, Modifier.size(15.dp), tint = colors.onPrimary)
                        }
                    }
                }
            }
            if (sideBySide) {
                if (fullArtwork) {
                    artworkSlot(Modifier.matchParentSize())
                    // Only the lower reading corner needs a ground; leave the upper and far sides of the scene intact.
                    Spacer(Modifier.matchParentSize().drawWithCache {
                        val tone = paper.value
                        val readingRadius = maxOf(titleWidth.toPx() * 1.27f, 255.dp.toPx())
                        val shade = Brush.radialGradient(0f to tone, .79f to tone.copy(alpha = .95f),
                            1f to tone.copy(alpha = 0f), center = Offset(if (rtl) size.width else 0f, size.height),
                            radius = readingRadius)
                        onDrawBehind { drawRect(shade) }
                    })
                } else artworkSlot(Modifier.align(Alignment.CenterEnd).width(maxWidth - titleWidth)
                    .fillMaxHeight().padding(top = navigationInset + 8.dp, end = gutter, bottom = stageMargin))
                stageCaption(Modifier.align(Alignment.BottomStart).width(titleWidth))
            } else Column(Modifier.fillMaxSize().padding(top = navigationInset)) {
                artworkSlot(Modifier.fillMaxWidth().weight(1f).padding(horizontal = gutter))
                stageCaption(Modifier.fillMaxWidth())
            }
            return@BoxWithConstraints
        }
        if (wide) {
            val bodyHeight = maxHeight - navigationInset
            val roomy = bodyHeight >= 200.dp * textScale
            val largeTitle = roomy && maxWidth >= 840.dp * textScale
            val titleWidth = minOf(maxWidth * (if (desktopSpread) .45f else .49f), 520.dp * textScale)
            val artWidth = when {
                solidCaption -> maxWidth - titleWidth
                landscape -> maxWidth
                else -> maxWidth - titleWidth
            }
            Box(Modifier.align(Alignment.CenterEnd).width(artWidth).fillMaxHeight().sceneArrival(arrival, 0, 8.dp).clipToBounds(),
                contentAlignment = Alignment.Center) {
                if (showPlaceholder) Icon(Icons.Outlined.Tv, null, Modifier.size(28.dp), tint = colors.onSurfaceVariant)
                Image(artwork, null, Modifier.matchParentSize().graphicsLayer {
                    alpha = artworkAlpha.value
                    if (motion && !solidCaption && landscape) {
                        val distance = offset()
                        val scale = 1f + .035f * abs(distance)
                        scaleX = scale
                        scaleY = scale
                        translationX = -distance * minOf(size.width * .013f, (if (landscape) 9.dp else 5.dp).toPx())
                    }
                }, alignment = BiasAlignment(0f, if (landscape) -.28f else -.58f),
                    contentScale = if (landscape) ContentScale.Crop else ContentScale.Fit)
            }
            if (!solidCaption && landscape) {
                if (desktopSpread) Spacer(Modifier.matchParentSize().drawWithCache {
                    val edge = (titleWidth.toPx() / size.width.coerceAtLeast(1f)).coerceIn(.18f, .48f)
                    val tone = paper.value
                    val veil = Brush.horizontalGradient(
                        0f to tone.copy(alpha = .98f),
                        edge * .62f to tone.copy(alpha = .94f),
                        edge to tone.copy(alpha = .84f),
                        (edge + .15f) to tone.copy(alpha = .29f),
                        (edge + .29f) to tone.copy(alpha = 0f),
                        startX = if (rtl) size.width else 0f, endX = if (rtl) 0f else size.width,
                    )
                    onDrawBehind { drawRect(veil) }
                })
                else Spacer(Modifier.align(Alignment.CenterStart)
                    .width(minOf(maxWidth, titleWidth * 1.42f)).fillMaxHeight().featuredTitleFade(paper))
            }
            Box(Modifier.fillMaxSize().padding(top = navigationInset)) {
                Column(Modifier.align(Alignment.BottomStart).width(titleWidth).sceneArrival(arrival, 1).graphicsLayer {
                    if (motion) {
                        val distance = offset()
                        translationX = distance * (if (roomy) 16.dp else 9.dp).toPx()
                        alpha = if (solidCaption) 1f else 1f - .12f * abs(distance)
                    }
                }.padding(start = if (largeTitle) 34.dp else 20.dp, end = 10.dp,
                        top = 8.dp, bottom = if (roomy) 24.dp else 12.dp),
                    verticalArrangement = Arrangement.spacedBy(if (roomy) 8.dp else 4.dp)) {
                    Text(entry.title, Modifier.clearAndSetSemantics { }, color = colors.onSurface,
                        style = animeWorkTitleStyle(large = true).copy(
                            fontSize = if (largeTitle) 41.sp else 30.sp,
                            lineHeight = if (largeTitle) 48.sp else 36.sp),
                        maxLines = if (roomy) 2 else 1, overflow = TextOverflow.Ellipsis)
                    if (entry.caption.isNotBlank() || primaryScore != null) Row(verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (entry.caption.isNotBlank()) Text(entry.caption,
                            Modifier.weight(1f, fill = false).clearAndSetSemantics { },
                            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                            color = colors.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (primaryScore != null) AnimeDiscoveryPrimaryScore(primaryScore, foreground = colors.onSurface,
                            onScores = ({ onOpenScores(entry.copy(discoveryItem = item.copy(sourceScores = scores))) }).takeIf { scoresEnabled })
                    }
                    Row(Modifier.clearAndSetSemantics { }
                        .background(colors.primary, RoundedCornerShape(50))
                        .padding(horizontal = 13.dp, vertical = if (roomy) 7.dp else 4.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("查看详情", style = MaterialTheme.typography.labelLarge, color = colors.onPrimary, maxLines = 1)
                        Icon(Icons.AutoMirrored.Outlined.ArrowForward, null, Modifier.size(15.dp), tint = colors.onPrimary)
                    }
                }
            }
            return@BoxWithConstraints
        }
        val spacious = desktopSpread && maxWidth >= 448.dp * textScale && maxHeight >= 220.dp * textScale
        val tallSpread = spacious && maxHeight >= 260.dp * textScale
        val art: @Composable (Modifier) -> Unit = { area ->
            Box(area.sceneArrival(arrival, 0, 8.dp).clipToBounds().drawBehind { drawRect(imageGround.value) },
                contentAlignment = Alignment.Center) {
                if (showPlaceholder) Icon(Icons.Outlined.Tv, null,
                    Modifier.size(26.dp), tint = colors.onSurfaceVariant)
                val fillArtwork = landscape && !solidCaption
                Image(artwork, contentDescription = null, contentScale = if (fillArtwork) ContentScale.Crop else ContentScale.Fit,
                    alignment = if (fillArtwork) BiasAlignment(0f, if (landscape) -.35f else -.58f) else Alignment.Center,
                    modifier = (if (desktopSpread && !fillArtwork) Modifier.fillMaxHeight(.86f)
                        .aspectRatio(2f / 3f).mangaCoverCard(6.dp, shadowRadius = 4.dp) else Modifier.matchParentSize())
                        .graphicsLayer {
                            alpha = artworkAlpha.value
                            if (motion && landscape) {
                                val distance = offset()
                                val travel = minOf(size.width * .026f, 12.dp.toPx())
                                val scale = 1f + .055f * abs(distance)
                                scaleX = scale
                                scaleY = scale
                                translationX = -distance * travel
                            }
                        })
                if (stacked && !solidCaption) {
                    Spacer(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(24.dp).drawWithCache {
                        val tone = paper.value
                        val fade = Brush.verticalGradient(listOf(tone.copy(alpha = 0f), tone))
                        onDrawBehind { drawRect(fade) }
                    })
                }
            }
        }
        val information: @Composable (Modifier) -> Unit = { area ->
            Column(area.sceneArrival(arrival, 1).graphicsLayer {
                if (motion) {
                    val distance = offset()
                    translationX = distance * (if (stacked) 6.dp else 10.dp).toPx()
                    alpha = if (accessibility.increaseContrast) 1f else 1f - .16f * abs(distance)
                }
            }.padding(horizontal = if (spacious) 24.dp else if (stacked) 14.dp else 17.dp,
                vertical = if (stacked) 8.dp else 14.dp),
                verticalArrangement = if (stacked) Arrangement.spacedBy(3.dp) else Arrangement.Center) {
                if (!stacked && entry.caption.isNotBlank()) {
                    Text(entry.caption, Modifier.clearAndSetSemantics { }, color = captionInk,
                        style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(7.dp))
                }
                Text(entry.title, Modifier.fillMaxWidth().clearAndSetSemantics { }, color = colors.onSurface,
                    style = animeWorkTitleStyle(large = true).copy(fontSize = if (spacious) 34.sp else if (stacked) 21.sp else 24.sp,
                        lineHeight = if (spacious) 41.sp else if (stacked) 26.sp else 30.sp),
                    maxLines = if (stacked || spacious && !tallSpread) 2 else 3,
                    overflow = TextOverflow.Ellipsis)
                if (primaryScore != null || stacked && entry.caption.isNotBlank()) {
                    if (!stacked) Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (stacked && entry.caption.isNotBlank()) Text(entry.caption,
                            Modifier.weight(1f, fill = false).clearAndSetSemantics { },
                            color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (primaryScore != null) AnimeDiscoveryPrimaryScore(primaryScore, foreground = captionInk,
                            onScores = ({ onOpenScores(entry.copy(discoveryItem = item.copy(sourceScores = scores))) }).takeIf { scoresEnabled })
                    }
                }
                if (tallSpread) {
                    Spacer(Modifier.height(14.dp))
                    Row(Modifier.clearAndSetSemantics { }, verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(actionLabel, style = MaterialTheme.typography.labelLarge, color = colors.onSurface)
                        Icon(Icons.AutoMirrored.Outlined.ArrowForward, null, Modifier.size(15.dp), tint = colors.onSurface)
                    }
                }
            }
        }
        if (stacked) Column(Modifier.fillMaxSize()) {
            art(Modifier.fillMaxWidth().weight(1f))
            information(Modifier.fillMaxWidth())
        } else if (desktopSpread) {
            Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                art(Modifier.weight(if (landscape) 1.19f else .96f).fillMaxHeight())
                information(Modifier.weight(1f).fillMaxHeight())
            }
        } else if (solidCaption) {
            Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                information(Modifier.weight(1f).fillMaxHeight())
                art(Modifier.weight(1f).fillMaxHeight())
            }
        } else {
            if (landscape) art(Modifier.matchParentSize())
            else art(Modifier.align(Alignment.CenterEnd).width(minOf(maxWidth, maxHeight * aspect)).fillMaxHeight())
            Spacer(Modifier.matchParentSize().drawWithCache {
                val edge = if (landscape) .5f else 1f - size.height * aspect / size.width.coerceAtLeast(1f)
                val clearAt = (edge + .14f).coerceIn(.64f, .96f)
                val shoulder = .49f + (clearAt - .49f) * .55f
                val tone = paper.value
                val veil = Brush.horizontalGradient(0f to tone.copy(alpha = .77f), .39f to tone.copy(alpha = .75f),
                    .49f to tone.copy(alpha = .74f), shoulder to tone.copy(alpha = .23f), clearAt to tone.copy(alpha = 0f),
                    startX = if (rtl) size.width else 0f, endX = if (rtl) 0f else size.width)
                onDrawBehind { drawRect(veil) }
            })
            Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                information(Modifier.weight(1f).fillMaxHeight())
                Spacer(Modifier.weight(1f))
            }
        }
    }
}

/** The far edge stays clear. Only the reading side of the artwork carries the title's ground. */
private fun Modifier.featuredTitleFade(paper: State<Color>): Modifier = drawWithCache {
    val color = paper.value
    val rtl = layoutDirection == LayoutDirection.Rtl
    val brush = Brush.horizontalGradient(0f to color, .46f to color.copy(alpha = .97f),
        .72f to color.copy(alpha = .83f), 1f to color.copy(alpha = 0f),
        startX = if (rtl) size.width else 0f, endX = if (rtl) 0f else size.width)
    onDrawBehind { drawRect(brush) }
}
