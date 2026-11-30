package dev.mangaflow.anime.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Tv
import androidx.compose.material.icons.outlined.ViewModule
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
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
import dev.mangaflow.ui.isCompactLandscapeViewport
import dev.mangaflow.ui.mangaCoverCard
import dev.mangaflow.ui.rememberPagerItems
import dev.mangaflow.ui.screenFitContentInsets
import dev.mangaflow.ui.motion.FeelEvent
import dev.mangaflow.ui.motion.LocalDesktopKeyboardFocus
import dev.mangaflow.ui.motion.rememberFeelFeedback
import dev.mangaflow.ui.motion.LocalMotionEnabled
import dev.mangaflow.ui.motion.LocalTouchExplorationEnabled
import dev.mangaflow.ui.motion.MangaMotion
import dev.mangaflow.ui.motion.MotionButton
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.motion.motionPress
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

internal val AnimeStageGround = Color(0xFF151920)
internal val AnimeStageInk = Color(0xFFFDFBF8)
private val AnimeStageSecondary = Color(0xFFD2CED4)

private const val DESKTOP_ANIME_FEATURED_INTERVAL_MILLIS = 6_000L

/** Keep the selected work prominent while its neighbors prepare. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun AnimeFeaturedCarousel(
    entries: List<AnimeFeaturedEntry>,
    active: Boolean,
    visible: Boolean,
    selectedKey: String?,
    onSelected: (String) -> Unit,
    onOpenScores: (AnimeFeaturedEntry) -> Unit,
    onOpen: (AnimeFeaturedEntry) -> Unit,
    wide: Boolean,
    navigationInset: Dp,
    viewportHeight: Dp,
    stageBottomInset: Dp = 0.dp,
    onOpenCatalogue: (() -> Unit)? = null,
    watchShelf: (@Composable () -> Unit)? = null,
) {
    if (entries.isEmpty()) return
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val density = LocalDensity.current
        val motion = LocalMotionEnabled.current
        val window = LocalMangaWindow.current
        val desktop = platformKind == PlatformKind.DESKTOP
        val catalogueStage = onOpenCatalogue != null
        val fontScale = density.fontScale.coerceAtLeast(1f)
        val bodyHeight = (viewportHeight - navigationInset - stageBottomInset).coerceAtLeast(1.dp)
        val compactLandscape = platformKind == PlatformKind.ANDROID && wide &&
            isCompactLandscapeViewport(maxWidth, bodyHeight)
        // Keep a visible return to the catalogue below the artwork on a phone-sized fold.
        val captionReserve = if (compactLandscape) 80.dp + 24.dp * (fontScale - 1f) else 88.dp * fontScale
        val compactNavigationReserve = if (entries.size > 1) 48.dp else 0.dp
        val foldReveal = if (compactLandscape && !catalogueStage) (viewportHeight * .13f).coerceIn(34.dp, 46.dp)
            .coerceAtMost((bodyHeight - captionReserve - compactNavigationReserve - 4.dp).coerceAtLeast(0.dp)) else 0.dp
        val showcaseBody = (bodyHeight - foldReveal).coerceAtLeast(1.dp)
        val compactStrip = showcaseBody < 365.dp * fontScale
        val tileWidth = if (compactStrip) 48.dp else 56.dp
        val tileHeight = if (compactStrip) 48.dp else 75.dp
        val stripHeight = tileHeight + if (compactLandscape) 10.dp else 16.dp
        val stripWidth = tileWidth * entries.size + 7.dp * entries.lastIndex +
            if (desktop && motion) 51.dp else 0.dp
        val stageSelectorOnTop = catalogueStage && showcaseBody >= stripHeight + captionReserve + 8.dp
        val historyHeight = maxOf(52.dp, 12.dp + 37.dp * fontScale)
        val showHistory = stageSelectorOnTop && watchShelf != null &&
            showcaseBody >= stripHeight + captionReserve + historyHeight + 20.dp
        val upperStrip = stageSelectorOnTop || !catalogueStage && wide && entries.size > 1 &&
            maxWidth >= stripWidth + 44.dp && showcaseBody >= stripHeight + captionReserve
        val stageControls = if (entries.size > 1 && !upperStrip) 48.dp else 0.dp
        val fullStage = if (wide) bodyHeight >= 242.dp * fontScale + stageControls
            else maxWidth >= 300.dp * fontScale && bodyHeight >= 418.dp * fontScale + stageControls
        val shortWideStage = wide && !fullStage
        val stage = wide || fullStage
        val edgeToEdge = stage
        val galleryInset = if (edgeToEdge) 0.dp else ((maxWidth - 700.dp) / 2f).coerceAtLeast(0.dp)
        val peek = if (!edgeToEdge && !desktop && entries.size > 1) 18.dp else 0.dp
        val preferredWidth = (maxWidth - galleryInset * 2 - peek).coerceAtLeast(1.dp)
        val compactLayout = !wide && (preferredWidth < 272.dp * fontScale || fontScale > 1.35f)
        val footerHeight = when {
            stageSelectorOnTop -> stageBottomInset + if (showHistory) historyHeight + 8.dp else 4.dp
            catalogueStage -> stripHeight + stageBottomInset
            entries.size == 1 || upperStrip -> 0.dp
            edgeToEdge || desktop -> 48.dp
            else -> 10.dp
        }
        val itemHeight = when {
            catalogueStage -> viewportHeight
            compactLandscape -> navigationInset + (showcaseBody - footerHeight - 4.dp).coerceAtLeast(1.dp)
            shortWideStage -> navigationInset + (bodyHeight - footerHeight - 6.dp).coerceAtLeast(1.dp)
            stage -> navigationInset + minOf(bodyHeight - footerHeight - 22.dp, preferredWidth * 1.65f)
            compactLayout -> 110.dp + 82.dp * fontScale
            window.shortHeight -> (window.height * .42f).coerceIn(136.dp, 192.dp)
            else -> (preferredWidth * .63f).coerceIn(174.dp, 270.dp)
        }
        val galleryHeight = if (catalogueStage) itemHeight else itemHeight + footerHeight + if (edgeToEdge) 0.dp else 8.dp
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
            val directKeyboardInput = if (desktop) desktopKeyboard?.value == true else inputMode.inputMode == InputMode.Keyboard
            if (directKeyboardInput) selectPage(index)
        }
        var hasFocus by remember { mutableStateOf(false) }
        val keyboardFocus = hasFocus && inputMode.inputMode == InputMode.Keyboard
        val resumed = LocalLifecycleOwner.current.lifecycle.currentStateAsState().value.isAtLeast(Lifecycle.State.RESUMED)
        val allowRotation = desktop && motion && entries.size > 1 && !LocalTouchExplorationEnabled.current
        var rotationRequested by rememberSaveable { mutableStateOf(!catalogueStage) }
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
        val imageWidthPx = decodePixels(preferredWidth).let { if (desktop || stage) it.coerceAtMost(2048) else it }
        val imageHeightPx = decodePixels(itemHeight).let { if (stage) it.coerceAtMost(2048) else it }
        var stripHasFocus by remember(upperStrip, catalogueStage) { mutableStateOf(false) }
        var historyHasFocus by remember(showHistory) { mutableStateOf(false) }
        val stripScroll = rememberScrollState()
        var stripViewport by remember { mutableIntStateOf(0) }
        val requestedIndex = requestedKey?.let(pageKeys::indexOf)?.takeIf { it >= 0 } ?: settledPage
        LaunchedEffect(catalogueStage, requestedIndex, stripViewport, tileWidth, density, stripScroll.maxValue, visible, active, motion) {
            if (!catalogueStage || !visible || !active || stripViewport <= 0) return@LaunchedEffect
            val tile = with(density) { tileWidth.roundToPx() }
            val start = requestedIndex * (tile + with(density) { 7.dp.roundToPx() })
            val target = when {
                start < stripScroll.value -> start
                start + tile > stripScroll.value + stripViewport -> start + tile - stripViewport
                else -> stripScroll.value
            }.coerceIn(0, stripScroll.maxValue)
            if (target != stripScroll.value) {
                if (motion) stripScroll.animateScrollTo(target, tween(MangaMotion.Content, easing = MangaMotion.EnterEasing))
                else stripScroll.scrollTo(target)
            }
        }
        val controlsInset = if (compactLandscape) 14.dp else 24.dp
        val catalogueShowsLabel = maxWidth >= 720.dp * fontScale
        val rotationButton: @Composable () -> Unit = {
            if (allowRotation) {
                val rotationAction = if (rotationRequested) "暂停自动轮换" else "继续自动轮换"
                MotionIconButton(onClick = { rotationRequested = !rotationRequested },
                    modifier = Modifier.size(44.dp), enabled = active, tooltip = rotationAction) {
                    Icon(if (rotationRequested) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                        rotationAction, Modifier.size(17.dp),
                        tint = if (catalogueStage) AnimeStageInk else MaterialTheme.colorScheme.onSurface)
                }
            }
        }
        Box(Modifier.fillMaxWidth().height(galleryHeight)
            .then(if (desktop) Modifier.hoverable(carouselInteraction, enabled = active)
                .onFocusChanged { hasFocus = it.hasFocus } else Modifier)
            .onPreviewKeyEvent { event ->
                if (!active || entries.size <= 1 || event.type != KeyEventType.KeyDown ||
                    event.isAltPressed || event.isCtrlPressed || event.isMetaPressed) false
                // The poster controls own their directional focus and preview; the work action owns entry.
                else if (stripHasFocus || historyHasFocus) false
                else when (event.key) {
                    Key.DirectionLeft -> selectPage(navigationIndex() + if (rtl) 1 else -1)
                    Key.DirectionRight -> selectPage(navigationIndex() + if (rtl) -1 else 1)
                    else -> false
                }
            }.focusGroup()) {
            if (upperStrip && !catalogueStage) AnimeFeaturedPosterStrip(entries, settledPage, requestedKey, active, visible,
                tileWidth = tileWidth, tileHeight = tileHeight,
                onSelect = { selectPage(it) }, onPreviewFocus = ::previewFocusedPage, rotationButton = rotationButton,
                modifier = Modifier.align(Alignment.TopStart).zIndex(1f)
                    .padding(start = if (compactLandscape) 14.dp else 24.dp,
                        top = navigationInset + if (compactLandscape) 4.dp else 8.dp)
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
                val key = artworkKeys[index]
                AnimeFeaturedCard(item, compactLayout, wide, stage, shortWideStage, compactLandscape,
                    navigationInset, if (upperStrip) stripHeight else 0.dp, if (catalogueStage) footerHeight else null,
                    imageWidthPx, imageHeightPx, readyCovers[key],
                    onReady = { readyCovers[key] = it }, onTint = { coverTints[key] = it },
                    modifier = Modifier.fillMaxWidth().height(itemHeight).graphicsLayer {
                        val scale = if (motion && !edgeToEdge) .978f + .022f * emphasis() else 1f
                        scaleX = scale
                        scaleY = scale
                    }.then(when {
                        stage -> Modifier.clipToBounds()
                        else -> Modifier.mangaCoverCard(if (desktop) 17.dp else 20.dp, shadowRadius = if (desktop) 4.dp else 11.dp)
                    }),
                    offset = { if (motion) (index - position.value).coerceIn(-1f, 1f) *
                        (if (rtl) -1f else 1f) else 0f },
                    enabled = acceptTap && (!wide || settled), scoresEnabled = acceptTap && settled,
                    actionLabel = if (settled) "查看详情" else "选中这部推荐番剧",
                    onOpenScores = onOpenScores, onOpen = { entry ->
                        if (active && !state.isScrollInProgress) {
                            if (state.settledPage == index) onOpen(entry) else selectPage(index)
                        }
                    })
            }
            if (onOpenCatalogue != null) {
                val selector = if (stageSelectorOnTop) Modifier.align(Alignment.TopStart)
                    .padding(top = navigationInset).height(stripHeight)
                else Modifier.align(Alignment.BottomStart).padding(bottom = stageBottomInset).height(stripHeight)
                Row(selector.fillMaxWidth().windowInsetsPadding(screenFitContentInsets().only(WindowInsetsSides.Horizontal))
                    .padding(horizontal = controlsInset).onFocusChanged { stripHasFocus = it.hasFocus }.focusGroup(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    AnimeFeaturedPosterStrip(entries, settledPage, requestedKey, active, visible,
                        tileWidth = tileWidth, tileHeight = tileHeight,
                        onSelect = { selectPage(it) }, onPreviewFocus = ::previewFocusedPage, rotationButton = rotationButton,
                        modifier = Modifier.weight(1f).onSizeChanged { stripViewport = it.width }
                            .horizontalScroll(stripScroll).focusGroup(), overArtwork = true)
                    if (catalogueShowsLabel) MotionTextButton(onClick = onOpenCatalogue, enabled = active,
                        modifier = Modifier.heightIn(min = 44.dp), contentPadding = PaddingValues(horizontal = 10.dp)) {
                        Icon(Icons.Outlined.ViewModule, null, Modifier.size(19.dp), tint = AnimeStageSecondary)
                        Spacer(Modifier.width(6.dp))
                        Text("浏览目录", color = AnimeStageSecondary, style = MaterialTheme.typography.labelLarge, maxLines = 1)
                    } else MotionIconButton(onClick = onOpenCatalogue, enabled = active, modifier = Modifier.size(44.dp),
                        tooltip = "浏览目录") {
                        Icon(Icons.Outlined.ViewModule, "浏览目录", Modifier.size(20.dp), tint = AnimeStageSecondary)
                    }
                }
                if (showHistory && watchShelf != null) Box(Modifier.align(Alignment.BottomStart).fillMaxWidth()
                    .windowInsetsPadding(screenFitContentInsets().only(WindowInsetsSides.Horizontal))
                    .padding(start = controlsInset, end = controlsInset, bottom = stageBottomInset + 4.dp)
                    .height(historyHeight).onFocusChanged { historyHasFocus = it.hasFocus }.focusGroup(),
                    contentAlignment = Alignment.CenterStart) { watchShelf() }
            } else if (entries.size > 1 && !upperStrip) Row(Modifier.align(Alignment.BottomStart)
                .fillMaxWidth().padding(end = peek).height(footerHeight),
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
                                val half = if (desktop) minOf(slot * .25f, 7.dp.toPx()) else size.height / 2f
                                val alpha = if (desktop) { if (contrast) .65f else .34f }
                                    else if (contrast) .56f else .28f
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
                                    Box(selection.semantics {
                                        contentDescription = entry.title
                                        if (requestedKey == entry.key && index != state.settledPage) stateDescription = "切换中"
                                    })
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
    requestedKey: String?,
    active: Boolean,
    visible: Boolean,
    tileWidth: Dp,
    tileHeight: Dp,
    onSelect: (Int) -> Unit,
    onPreviewFocus: (Int) -> Unit,
    rotationButton: @Composable () -> Unit,
    modifier: Modifier,
    overArtwork: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    val frameInk = if (overArtwork) AnimeStageInk else colors.onSurface
    val context = LocalMangaContext.current
    val accessibility = LocalGlassAccessibilitySettings.current
    val outline = RoundedCornerShape(9.dp)
    val tileShape = RoundedCornerShape(7.dp)
    Row(modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(7.dp),
        verticalAlignment = Alignment.CenterVertically) {
        entries.forEachIndexed { index, entry ->
            key(entry.key) {
                val interaction = remember { MutableInteractionSource() }
                var focused by remember { mutableStateOf(false) }
                val settled = index == selected
                val pending = requestedKey == entry.key && !settled
                val highlighted = requestedKey?.let { it == entry.key } ?: settled
                val ring = when {
                    focused -> if (overArtwork) AnimeStageInk else colors.primary
                    accessibility.increaseContrast || highlighted -> frameInk
                    else -> frameInk.copy(alpha = if (overArtwork) .14f else .22f)
                }
                val scale by animateFloatAsState(if (overArtwork && !focused && !highlighted) .86f else 1f,
                    if (LocalMotionEnabled.current && !accessibility.increaseContrast)
                        tween(MangaMotion.Quick, easing = MangaMotion.EnterEasing) else snap(),
                    label = "anime-featured-selection")
                Box(Modifier.size(tileWidth, tileHeight).onFocusChanged {
                    focused = it.isFocused
                    if (focused) onPreviewFocus(index)
                }
                    .selectable(selected = settled, interactionSource = interaction, indication = null,
                        enabled = active, role = Role.Tab, onClick = { onSelect(index) })
                    .semantics {
                        contentDescription = entry.title
                        if (pending) stateDescription = "切换中"
                    }
                    .motionPress(interaction, enabled = active, pressedScale = .97f)
                    .graphicsLayer { scaleX = scale; scaleY = scale }
                    .border(if (focused || highlighted) 2.dp else 1.dp, ring, outline)
                    .padding(2.dp).clip(tileShape).background(if (overArtwork) AnimeStageGround else colors.surfaceVariant),
                    contentAlignment = Alignment.Center) {
                    var photoReady by remember(entry.sourceId, entry.coverUrl) { mutableStateOf(false) }
                    if (!photoReady) Icon(Icons.Outlined.Tv, null, Modifier.size(20.dp),
                        tint = if (overArtwork) AnimeStageSecondary else colors.onSurfaceVariant)
                    if (visible && entry.coverUrl.isNotBlank()) {
                        // Decode a thumbnail independently of the full-resolution work image.
                        val preview = remember(context, entry.sourceId, entry.coverUrl) {
                            ImageRequest.Builder(imagePlatformContext(context)).animeArtwork(entry.coverUrl, entry.sourceId)
                                .size(144, 216).crossfade(false).build()
                        }
                        AsyncImage(preview, null, Modifier.matchParentSize(),
                            contentScale = if (overArtwork) ContentScale.Crop else ContentScale.Fit,
                            alignment = if (overArtwork) BiasAlignment(0f, -.36f) else Alignment.Center,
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
    compactLandscape: Boolean,
    navigationInset: Dp,
    stripInset: Dp,
    bottomRailInset: Dp?,
    imageWidthPx: Int,
    imageHeightPx: Int,
    previousPoster: FeaturedPosterInfo?,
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
    val decodeScale = if (desktopSpread && !solidCaption && !stage) ContentScale.Crop else ContentScale.Fit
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
    val singleScene = bottomRailInset != null
    val railClearance = bottomRailInset ?: 0.dp
    val sceneGround = if (singleScene) AnimeStageGround else colors.surface
    val sceneInk = if (singleScene) AnimeStageInk else colors.onSurface
    val secondaryInk = if (singleScene) AnimeStageSecondary else colors.onSurfaceVariant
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
        lerp(sceneGround, it, if (singleScene) .32f else if (stage) .12f else if (wide) .27f else if (lightPaper) .085f else .12f)
    }
        ?: sceneGround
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
    val cardAction = if (wide) Modifier else Modifier.clickable(interactionSource = interaction,
        indication = null, role = Role.Button, enabled = enabled, onClickLabel = actionLabel, onClick = { onOpen(entry) })
        .semantics(mergeDescendants = true) {
            contentDescription = listOf(entry.title, entry.caption).filter(String::isNotBlank).joinToString("，")
        }.motionPress(interaction, enabled = enabled, pressedScale = .985f)
    BoxWithConstraints(modifier.drawBehind { drawRect(paper.value) }.then(cardAction)) {
        val textScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        if (stage) {
            val sideBySide = wide
            val frameAspect = maxWidth.value / maxHeight.value.coerceAtLeast(1f)
            val fullArtwork = sideBySide && aspect >= 1.40f && !solidCaption &&
                frameAspect in (aspect * .77f)..(aspect * 1.30f)
            val scenicCrop = singleScene && !fullArtwork && !solidCaption &&
                (deliveredPainter != null || previousPoster != null && imageState.painter != null)
            val spacious = maxWidth >= 840.dp * textScale
            val bodyHeight = (maxHeight - navigationInset - stripInset - railClearance).coerceAtLeast(1.dp)
            val roomy = bodyHeight >= 335.dp * textScale
            val condensed = sideBySide && bodyHeight < 138.dp * textScale
            val gutter = if (compactLandscape) 14.dp else if (spacious && !shortWideStage) 32.dp else 20.dp
            val stageMargin = if (compactLandscape) 5.dp else if (shortWideStage) 8.dp else if (sideBySide && !roomy) 12.dp else 20.dp
            val titleWidth = minOf(maxWidth * (if (condensed) .55f else .48f), 530.dp * textScale)
            val artworkSlot: @Composable (Modifier) -> Unit = { area ->
                Box(area.clipToBounds(), contentAlignment = Alignment.Center) {
                    if (showPlaceholder) Icon(Icons.Outlined.Tv, null, Modifier.size(28.dp), tint = secondaryInk)
                    Image(artwork, null, Modifier.matchParentSize().graphicsLayer {
                        alpha = artworkAlpha.value
                        if (fullArtwork && motion) {
                            val distance = offset()
                            val scale = 1f + .035f * abs(distance)
                            scaleX = scale
                            scaleY = scale
                            translationX = -distance * minOf(size.width * .013f, 9.dp.toPx())
                        }
                    }, alignment = when {
                        fullArtwork -> BiasAlignment(0f, -.24f)
                        scenicCrop -> BiasAlignment(0f, -.30f)
                        else -> Alignment.Center
                    }, contentScale = if (fullArtwork || scenicCrop) ContentScale.Crop else ContentScale.Fit)
                }
            }
            val facts: @Composable (Modifier) -> Unit = { area ->
                Row(area, verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(if (compactLandscape) 6.dp else 10.dp)) {
                    if (entry.caption.isNotBlank()) Text(entry.caption,
                        Modifier.weight(1f, fill = false)
                            .then(if (wide) Modifier else Modifier.clearAndSetSemantics { }),
                        style = (if (compactLandscape) MaterialTheme.typography.labelSmall else MaterialTheme.typography.labelMedium)
                            .copy(fontFeatureSettings = "tnum"),
                        color = if (compactLandscape || singleScene) secondaryInk else colors.onSurface,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (primaryScore != null) AnimeDiscoveryPrimaryScore(primaryScore, foreground = sceneInk,
                        onScores = ({ onOpenScores(entry.copy(discoveryItem = item.copy(sourceScores = scores))) }).takeIf { scoresEnabled })
                }
            }
            val openAction: @Composable () -> Unit = {
                MotionButton(onClick = { onOpen(entry) }, enabled = enabled,
                    modifier = Modifier.semantics { onClick(label = "查看${entry.title}的详情", action = null) },
                    colors = ButtonDefaults.buttonColors(containerColor = if (singleScene) AnimeStageInk else colors.inverseSurface,
                        contentColor = if (singleScene) AnimeStageGround else colors.inverseOnSurface,
                        disabledContainerColor = if (singleScene) AnimeStageInk.copy(alpha = .18f) else colors.onSurface.copy(alpha = .12f),
                        disabledContentColor = if (singleScene) AnimeStageSecondary else colors.onSurface.copy(alpha = .38f)),
                    contentPadding = PaddingValues(horizontal = if (condensed || compactLandscape) 12.dp else 16.dp,
                        vertical = if (compactLandscape) 4.dp else 6.dp)) {
                    Text("查看详情", maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = if (compactLandscape) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelLarge)
                    if (!compactLandscape) {
                        Spacer(Modifier.width(6.dp))
                        Icon(Icons.AutoMirrored.Outlined.ArrowForward, null, Modifier.size(15.dp))
                    }
                }
            }
            val stageCaption: @Composable (Modifier) -> Unit = { area ->
                Column(area.padding(start = gutter, top = if (compactLandscape) 2.dp else if (shortWideStage) 8.dp else 12.dp,
                    end = if (fullArtwork && !compactLandscape) 44.dp else gutter,
                    bottom = stageMargin),
                    verticalArrangement = Arrangement.spacedBy(if (compactLandscape) 2.dp else if (roomy) 9.dp else 5.dp)) {
                    val titleSize = when {
                        compactLandscape && bodyHeight < 113.dp * textScale -> 19.sp
                        compactLandscape && bodyHeight < 151.dp * textScale -> 23.sp
                        compactLandscape -> 27.sp
                        roomy && spacious -> 52.sp
                        roomy -> 39.sp
                        condensed -> 22.sp
                        shortWideStage -> 28.sp
                        else -> 29.sp
                    }
                    val titleSemantics = if (wide) Modifier.semantics { heading() } else Modifier.clearAndSetSemantics { }
                    Text(entry.title, titleSemantics, color = sceneInk,
                        style = animeWorkTitleStyle(large = true).copy(fontSize = titleSize, lineHeight = titleSize * 1.15f),
                        maxLines = if (!sideBySide || bodyHeight >= (if (compactLandscape) 112.dp else 150.dp) * textScale) 2 else 1,
                        overflow = TextOverflow.Ellipsis)
                    val hasFacts = entry.caption.isNotBlank() || primaryScore != null
                    if (compactLandscape) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            openAction()
                            if (hasFacts) facts(Modifier.weight(1f))
                        }
                    } else {
                        if ((!condensed || bodyHeight >= 102.dp * textScale) && hasFacts) facts(Modifier)
                        if (wide) openAction() else {
                            // The page itself owns this action and its focus target.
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
            }
            if (singleScene) {
                val stageArea = Modifier.matchParentSize().padding(top = navigationInset + stripInset, bottom = railClearance)
                if (scenicCrop) Spacer(Modifier.matchParentSize().drawWithCache {
                    val glow = Brush.radialGradient(listOf(imageGround.value, paper.value),
                        center = Offset(size.width * if (rtl) .23f else .77f, size.height * .53f),
                        radius = size.width.coerceAtLeast(1f) * .70f)
                    onDrawBehind { drawRect(glow) }
                })
                if (fullArtwork) artworkSlot(Modifier.matchParentSize())
                else if (scenicCrop) artworkSlot(Modifier.align(Alignment.CenterEnd).fillMaxWidth(.73f).fillMaxHeight())

                if (fullArtwork || scenicCrop) Spacer(Modifier.matchParentSize().drawWithCache {
                    val width = size.width.coerceAtLeast(1f)
                    val height = size.height.coerceAtLeast(1f)
                    val topEnd = (navigationInset + stripInset + 14.dp).toPx().coerceAtLeast(1f)
                    val railFadeStart = (height - (railClearance + 38.dp).toPx()).coerceIn(0f, height - 1f)
                    val leading = if (rtl) width else 0f
                    val trailing = if (rtl) 0f else width
                    // Keep the portrait crop's leading edge under the same color as the title field.
                    val copyShade = if (scenicCrop) {
                        val ground = paper.value
                        Brush.horizontalGradient(.30f to ground, .48f to ground.copy(alpha = .86f),
                            .68f to ground.copy(alpha = .12f), .86f to Color.Transparent,
                            startX = leading, endX = trailing)
                    } else Brush.horizontalGradient(0f to sceneGround.copy(alpha = .78f),
                        .55f to sceneGround.copy(alpha = .30f), .82f to Color.Transparent,
                        startX = leading, endX = trailing)
                    val chromeShade = Brush.verticalGradient(0f to paper.value.copy(alpha = .64f),
                        .46f to paper.value.copy(alpha = .40f), 1f to Color.Transparent, endY = topEnd)
                    val railShade = Brush.verticalGradient(listOf(Color.Transparent, paper.value.copy(alpha = .48f)),
                        startY = railFadeStart, endY = height)
                    onDrawBehind {
                        drawRect(copyShade)
                        drawRect(chromeShade)
                        drawRect(railShade)
                    }
                })

                if (!fullArtwork && !scenicCrop) Box(stageArea.padding(top = 4.dp, end = gutter, bottom = stageMargin),
                    contentAlignment = Alignment.CenterEnd) {
                    artworkSlot(Modifier.fillMaxWidth(.56f).fillMaxHeight())
                }
                Box(stageArea.windowInsetsPadding(screenFitContentInsets().only(WindowInsetsSides.Horizontal)),
                    contentAlignment = Alignment.BottomStart) {
                    stageCaption(Modifier.width(titleWidth).heightIn(max = bodyHeight))
                }
            } else if (sideBySide) {
                if (fullArtwork) {
                    artworkSlot(Modifier.matchParentSize())
                    Spacer(Modifier.matchParentSize().drawWithCache {
                        val tone = paper.value
                        val readingRadius = maxOf(titleWidth.toPx() * 1.23f, 235.dp.toPx())
                        val shade = Brush.radialGradient(0f to tone, .73f to tone.copy(alpha = .92f),
                            1f to tone.copy(alpha = 0f), center = Offset(if (rtl) size.width else 0f, size.height),
                            radius = readingRadius)
                        val chrome = Brush.verticalGradient(0f to tone.copy(alpha = .58f), 1f to tone.copy(alpha = 0f),
                            endY = (navigationInset + stripInset + 10.dp).toPx().coerceAtLeast(1f))
                        onDrawBehind {
                            drawRect(chrome)
                            drawRect(shade)
                        }
                    })
                } else {
                    if (!solidCaption && !showPlaceholder) Spacer(Modifier.matchParentSize().drawWithCache {
                        val tone = paper.value
                        val glow = Brush.radialGradient(listOf(imageGround.value, tone),
                            center = Offset(size.width * if (rtl) .22f else .78f, size.height * .53f),
                            radius = size.width.coerceAtLeast(1f) * .68f)
                        onDrawBehind { drawRect(glow) }
                    })
                    val artClearance = navigationInset + 6.dp + if (maxWidth < 620.dp) stripInset * .5f else 0.dp
                    artworkSlot(Modifier.align(Alignment.CenterEnd).width(maxWidth - titleWidth)
                        .fillMaxHeight().padding(top = artClearance, end = gutter, bottom = stageMargin))
                }
                stageCaption(Modifier.align(Alignment.BottomStart).width(titleWidth).heightIn(max = bodyHeight))
            } else Column(Modifier.fillMaxSize().padding(top = navigationInset)) {
                artworkSlot(Modifier.fillMaxWidth().weight(1f).padding(horizontal = gutter))
                stageCaption(Modifier.fillMaxWidth())
            }
            return@BoxWithConstraints
        }
        val spacious = desktopSpread && maxWidth >= 448.dp * textScale && maxHeight >= 220.dp * textScale
        val tallSpread = spacious && maxHeight >= 260.dp * textScale
        val art: @Composable (Modifier) -> Unit = { area ->
            Box(area.clipToBounds().drawBehind { drawRect(imageGround.value) }, contentAlignment = Alignment.Center) {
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
            Column(area.graphicsLayer {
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
