package dev.mangaflow.anime.ui

import dev.mangaflow.ui.discoveryPaper
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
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
import dev.mangaflow.ui.DiscoveryFrame
import dev.mangaflow.ui.MediaCoverFallback
import dev.mangaflow.ui.MediaCoverLoading
import dev.mangaflow.ui.MediaCoverRetry
import dev.mangaflow.ui.MediaCoverSection
import dev.mangaflow.ui.mediaCoverUsable
import dev.mangaflow.ui.DesktopContextMenuArea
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
    val posters: List<AnimeCover>,
    val sourceId: String,
    val caption: String,
    val discoveryItem: AnimeDiscoveryItem,
    val continuation: AnimeDiscoveryResume? = null,
    val reason: String? = null,
)

private data class FeaturedPosterInfo(val cover: AnimeCover, val cacheKey: MemoryCache.Key?)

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
    frame: DiscoveryFrame,
    workActions: AnimeWorkActions,
    restore: AnimeDiscoveryReturn?,
    onRestored: (AnimeDiscoveryReturn) -> Unit,
    onResume: ((AnimeFeaturedEntry) -> Unit)? = null,
    pendingCount: Int = 0,
) {
    val slotCount = if (entries.isEmpty()) pendingCount else entries.size
    if (slotCount <= 0) return
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val density = LocalDensity.current
        val motion = LocalMotionEnabled.current
        val desktop = platformKind == PlatformKind.DESKTOP
        val side = frame.sideIndex && slotCount > 1
        val footerHeight = if (slotCount > 1 && !side) 44.dp else 0.dp
        val galleryHeight = frame.height + footerHeight
        val cardWidth = if (side) maxWidth - frame.indexWidth - frame.gap else maxWidth
        val veryNarrow = cardWidth < 278.dp * density.fontScale.coerceAtLeast(1f)
        val jacketWidth = minOf(frame.jacketHeight * (2f / 3f),
            cardWidth * if (veryNarrow) .28f else .36f).coerceAtLeast(1.dp)
        val jacketHeight = minOf(frame.jacketHeight, jacketWidth * 1.5f)
        val shape = RoundedCornerShape(if (frame.compact) 17.dp else 22.dp)
        // Loading and loaded layouts share the exact same frame and paging allowance.
        if (entries.isEmpty()) {
            val colors = MaterialTheme.colorScheme
            val ink = colors.onSurface.copy(alpha = .10f)
            Box(Modifier.fillMaxWidth().height(galleryHeight).clearAndSetSemantics {
                contentDescription = "正在载入热门番剧"
            }) {
                Row(Modifier.width(cardWidth).height(frame.height).clip(shape).background(colors.surfaceContainerLow)
                    .padding(horizontal = frame.gap), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(frame.gap)) {
                    Spacer(Modifier.size(jacketWidth, jacketHeight).background(colors.surfaceContainerHigh, RoundedCornerShape(9.dp)))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Spacer(Modifier.fillMaxWidth(.72f).height(17.dp).background(ink, RoundedCornerShape(6.dp)))
                        Spacer(Modifier.fillMaxWidth(.40f).height(9.dp).background(ink, RoundedCornerShape(4.dp)))
                        Spacer(Modifier.size(91.dp, 36.dp).background(ink, RoundedCornerShape(18.dp)))
                    }
                }
                if (side) Column(Modifier.align(Alignment.CenterEnd).width(frame.indexWidth).height(frame.height),
                    verticalArrangement = Arrangement.SpaceEvenly) {
                    repeat(slotCount) { Spacer(Modifier.fillMaxWidth(.72f).height(11.dp).background(ink, RoundedCornerShape(6.dp))) }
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
        LaunchedEffect(state, active, visible, restore) {
            if (!active || !visible || restore != null) return@LaunchedEffect
            snapshotFlow { if (state.isScrollInProgress) null else settledKey() }.collect { key -> key?.let(latestOnSelected) }
        }
        val scope = rememberCoroutineScope()
        val feedback = rememberFeelFeedback()
        val pageKeys = remember(entries) { entries.map { it.key } }
        val personalized = entries.first().reason != null
        var rotationRequested by rememberSaveable { mutableStateOf(true) }
        var requestedKey by remember(state) { mutableStateOf<String?>(null) }
        var selectionJob by remember(state) { mutableStateOf<Job?>(null) }
        var commandGeneration by remember(state) { mutableIntStateOf(0) }
        fun navigationIndex(): Int = requestedKey?.let(pageKeys::indexOf)?.takeIf { it >= 0 } ?: state.currentPage
        fun selectPage(index: Int): Boolean {
            val target = pageKeys.getOrNull(index) ?: return false
            if (!active || !visible || requestedKey == target || requestedKey == null && !state.isScrollInProgress && settledKey() == target) return false
            val generation = ++commandGeneration
            rotationRequested = false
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
        LaunchedEffect(state, pageKeys, active, visible) {
            if (!active || !visible) return@LaunchedEffect
            var drag: DragInteraction.Start? = null
            var origin: String? = null
            var generation = commandGeneration
            try {
                state.interactionSource.interactions.collectLatest { event ->
                    when (event) {
                        is DragInteraction.Start -> {
                            rotationRequested = false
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
        val artworkKeys = remember(entries) { entries.map { it.posters } }
        val readyCovers = remember { mutableStateMapOf<List<AnimeCover>, FeaturedPosterInfo>() }
        val failedCovers = remember(artworkKeys) { mutableStateMapOf<List<AnimeCover>, Boolean>() }
        val coverTints = remember { mutableStateMapOf<List<AnimeCover>, Color>() }
        LaunchedEffect(artworkKeys) {
            val current = artworkKeys.toSet()
            readyCovers.keys.filterNot { it in current }.forEach { readyCovers.remove(it) }
            coverTints.keys.filterNot { it in current }.forEach { coverTints.remove(it) }
        }
        val currentCover = artworkKeys[state.currentPage.coerceIn(artworkKeys.indices)]
        val currentCoverReady = currentCover in readyCovers || currentCover in failedCovers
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
        val keyboardFocus = hasFocus && (if (desktop) desktopKeyboard?.value == true else inputMode.inputMode == InputMode.Keyboard)
        val resumed = LocalLifecycleOwner.current.lifecycle.currentStateAsState().value.isAtLeast(Lifecycle.State.RESUMED)
        val allowRotation = !personalized && desktop && motion && entries.size > 1 && !LocalTouchExplorationEnabled.current
        LaunchedEffect(keyboardFocus) { if (keyboardFocus) rotationRequested = false }
        val windowFocused = LocalWindowInfo.current.isWindowFocused
        val artworkActive = active && visible && resumed && windowFocused
        val autoAdvance = allowRotation && rotationRequested && artworkActive && restore == null &&
            !hovered && !dragged && !keyboardFocus
        val settledPage = state.settledPage.coerceIn(entries.indices)
        LaunchedEffect(autoAdvance, state, pageKeys, artworkKeys, settledPage, requestedKey) {
            if (!autoAdvance || requestedKey != null) return@LaunchedEffect
            snapshotFlow { !state.isScrollInProgress }.first { it }
            delay(DESKTOP_ANIME_FEATURED_INTERVAL_MILLIS)
            val next = (settledPage + 1) % pageKeys.size
            // A failed jacket is usable as a title page. Do not starve that work
            // just because the next recommendation already has a cached image.
            val nextCover = artworkKeys[next]
            if (nextCover !in readyCovers && nextCover !in failedCovers) withTimeoutOrNull(1_500L) {
                snapshotFlow { nextCover in readyCovers || nextCover in failedCovers }.first { it }
            }
            if (state.isScrollInProgress || requestedKey != null || state.settledPage != settledPage) return@LaunchedEffect
            if (next == settledPage + 1) state.animateScrollToPage(next, animationSpec =
                tween(MangaMotion.Enter, easing = MangaMotion.EnterEasing))
            else state.scrollToPage(next)
        }
        val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
        fun decodePixels(size: Dp): Int = with(density) {
            ((size.roundToPx().coerceAtLeast(1) + 63) / 64 * 64).coerceAtMost(1536)
        }
        val imageWidthPx = decodePixels(jacketWidth)
        val imageHeightPx = decodePixels(jacketHeight)
        val returnFocus = remember(restore) { FocusRequester() }
        val returnIndex = if (restore == null) -1 else entries.indexOfFirst { it.discoveryItem.key == restore.itemKey }
        val latestRestored by rememberUpdatedState(onRestored)
        LaunchedEffect(restore, active, visible, windowFocused, pageKeys) {
            if (!active || !visible || !windowFocused || restore == null || returnIndex < 0) return@LaunchedEffect
            if (!state.isScrollInProgress && state.currentPage != returnIndex) state.scrollToPage(returnIndex)
            withFrameNanos { }
            if (restore.keyboard && !state.isScrollInProgress && settledKey() == pageKeys[returnIndex] &&
                (if (desktop) desktopKeyboard?.value == true else inputMode.inputMode == InputMode.Keyboard)) {
                returnFocus.requestFocus()
            }
            latestRestored(restore)
        }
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
                if (!active || !visible || entries.size <= 1 || event.type != KeyEventType.KeyDown ||
                    event.isAltPressed || event.isCtrlPressed || event.isMetaPressed) false
                // In the title index, arrows move focus and Enter selects without opening.
                else if (stripHasFocus) false
                else when (event.key) {
                    Key.DirectionLeft -> selectPage(navigationIndex() + if (rtl) 1 else -1)
                    Key.DirectionRight -> selectPage(navigationIndex() + if (rtl) -1 else 1)
                    Key.MoveHome -> selectPage(0)
                    Key.MoveEnd -> selectPage(entries.lastIndex)
                    else -> false
                }
            }.focusGroup()) {
            HorizontalPager(state = state, beyondViewportPageCount = if (
                artworkActive && !personalized && currentCoverReady) 1 else 0,
                flingBehavior = fling, userScrollEnabled = active, key = pages.pageKey,
                modifier = Modifier.width(cardWidth).height(frame.height).clip(shape)
                    .semantics { stateDescription = "番剧 " + (settledPage + 1) + " / " + entries.size }) { index ->
                val item = pages.itemAt(index, entries) ?: return@HorizontalPager
                val enabled = active && visible && state.settledPage == index && !state.isScrollInProgress
                fun acceptsTap() = enabled && !state.isScrollInProgress && settledKey() == item.key
                val artworkKey = item.posters
                val subject = item.discoveryItem.subject
                val open: () -> Unit = { if (acceptsTap()) onOpen(item) }
                val actions = workActions.forCurrent { if (acceptsTap()) it else null }
                DesktopContextMenuArea(subject?.let { actions.desktopMenu(it, open) }.orEmpty(),
                    onMenuOpened = { rotationRequested = false }) {
                    AnimeFeaturedCard(item, frame, jacketWidth, jacketHeight, imageWidthPx, imageHeightPx,
                        readyCovers[artworkKey], arrival, enabled, artworkActive, veryNarrow,
                        modifier = Modifier.fillMaxSize().clip(shape).then(
                            if (index == returnIndex && restore?.keyboard == true) Modifier.focusRequester(returnFocus) else Modifier),
                        onReady = {
                            failedCovers.remove(artworkKey)
                            readyCovers[artworkKey] = it
                        }, onError = {
                            readyCovers.remove(artworkKey)
                            coverTints.remove(artworkKey)
                            failedCovers[artworkKey] = true
                        },
                        onTint = { coverTints[artworkKey] = it },
                        onOpenScores = { if (acceptsTap()) onOpenScores(it) },
                        onOpen = open, onManage = subject?.let { owner -> { actions.showSheet(owner) } },
                        onResume = onResume?.takeIf { item.continuation != null }?.let { resume ->
                            { if (acceptsTap()) resume(item) }
                        })
                }
            }
            if (side) {
                AnimeFeaturedIndex(entries, settledPage, active, onSelect = { selectPage(it) },
                    onPreviewFocus = ::previewFocusedPage, rotationButton = rotationButton,
                    modifier = Modifier.align(Alignment.CenterEnd).width(frame.indexWidth).height(frame.height)
                        .sceneArrival(arrival, 2, 8.dp).onFocusChanged { stripHasFocus = it.hasFocus }.focusGroup())
            } else if (entries.size > 1) Row(Modifier.align(Alignment.BottomStart)
                .fillMaxWidth().height(footerHeight).sceneArrival(arrival, 2, 8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                rotationButton()
                if (desktop) MotionIconButton(onClick = { selectPage(navigationIndex() - 1) },
                    enabled = active && navigationIndex() > 0, modifier = Modifier.size(44.dp),
                    tooltip = "上一部番剧") {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, "上一部番剧", Modifier.size(18.dp))
                }
                Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                    val color = MaterialTheme.colorScheme.onSurface
                    val contrast = LocalGlassAccessibilitySettings.current.increaseContrast
                    val slotWidth = 48.dp
                    Box(Modifier.width(slotWidth * entries.size).fillMaxHeight(), contentAlignment = Alignment.Center) {
                        Canvas(Modifier.fillMaxWidth().height(3.dp).clearAndSetSemantics { }) {
                            val slot = size.width / entries.size
                            fun x(index: Float) = (if (rtl) entries.lastIndex - index else index) * slot + slot / 2f
                            repeat(entries.size) { i ->
                                val center = x(i.toFloat())
                                val half = minOf(slot * .25f, 7.dp.toPx())
                                val alpha = if (desktop) { if (contrast) .65f else .34f }
                                    else if (contrast) .56f else .38f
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
                        Row(Modifier.fillMaxSize().selectableGroup()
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
                if (desktop) MotionIconButton(onClick = { selectPage(navigationIndex() + 1) },
                    enabled = active && navigationIndex() < entries.lastIndex, modifier = Modifier.size(44.dp),
                    tooltip = "下一部番剧") {
                    Icon(Icons.AutoMirrored.Outlined.ArrowForward, "下一部番剧", Modifier.size(18.dp))
                }
            }
        }
    }
}

/** Select the main card without starting another image pipeline or opening a work. */
@Composable
private fun AnimeFeaturedIndex(entries: List<AnimeFeaturedEntry>, selected: Int, active: Boolean,
    onSelect: (Int) -> Unit, onPreviewFocus: (Int) -> Unit,
    rotationButton: @Composable () -> Unit, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth().height(44.dp).padding(start = 12.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(if (entries.first().reason != null) "为你选" else "热门推荐", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall,
                color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            rotationButton()
        }
        Column(Modifier.weight(1f).selectableGroup(), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            entries.forEachIndexed { index, entry ->
                key(entry.key) {
                    val selectedRow = selected == index
                    val interaction = remember { MutableInteractionSource() }
                    var focused by remember { mutableStateOf(false) }
                    val hovered by interaction.collectIsHoveredAsState()
                    val background = when {
                        selectedRow -> colors.secondaryContainer
                        active && (hovered || focused) -> colors.surfaceContainerHigh
                        else -> Color.Transparent
                    }
                    Row(Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(12.dp)).background(background)
                        .onFocusChanged {
                            focused = it.isFocused
                            if (focused) onPreviewFocus(index)
                        }
                        .selectable(selected = selectedRow, interactionSource = interaction, indication = null, enabled = active, role = Role.Tab,
                            onClick = { onSelect(index) })
                        .motionPress(interaction, enabled = active, pressedScale = .985f)
                        .padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Spacer(Modifier.width(3.dp).height(if (selectedRow) 22.dp else 7.dp)
                            .background(if (selectedRow) colors.primary else colors.outlineVariant, RoundedCornerShape(50)))
                        Text(entry.title, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = if (selectedRow) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (selectedRow) colors.onSecondaryContainer else colors.onSurface)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AnimeFeaturedCard(entry: AnimeFeaturedEntry, frame: DiscoveryFrame, jacketWidth: Dp, jacketHeight: Dp,
    imageWidthPx: Int, imageHeightPx: Int, previousPoster: FeaturedPosterInfo?, arrival: State<Float>?, enabled: Boolean,
    artworkActive: Boolean, veryNarrow: Boolean,
    modifier: Modifier, onReady: (FeaturedPosterInfo) -> Unit, onError: () -> Unit, onTint: (Color) -> Unit,
    onOpenScores: (AnimeFeaturedEntry) -> Unit, onOpen: () -> Unit, onManage: (() -> Unit)?, onResume: (() -> Unit)?) {
    val context = LocalMangaContext.current
    val item = entry.discoveryItem
    val scores = observedAnimeRatingSnapshot(item.subject, item.sourceScores, enabled = false).scores
    val primaryScore = scores.firstOrNull { it.provider == item.discoveryProvider } ?: scores.firstOrNull()
    val motion = LocalMotionEnabled.current
    val accessibility = LocalGlassAccessibilitySettings.current
    val solidCaption = accessibility.reduceTransparency || accessibility.increaseContrast
    val interaction = remember(entry.key) { MutableInteractionSource() }
    val latestOnReady by rememberUpdatedState(onReady)
    val latestOnError by rememberUpdatedState(onError)
    val session = remember(entry.posters) { AnimeCoverSession(previousPoster?.cover) }
    val cover = session.current(entry.posters)
    val revision = session.revision
    val cached = previousPoster?.takeIf { revision == 0 && it.cover == cover }
    var decoded by remember(session) { mutableStateOf<CoilImage?>(null) }
    var deliveredPainter by remember(session) { mutableStateOf<Painter?>(null) }
    var fadeFirstDelivery by remember(session) { mutableStateOf(false) }
    // Keep the exact source and size with the request. A cached receipt for
    // another candidate must not show while the current one is being verified.
    val request = remember(context, cover, revision, imageWidthPx, imageHeightPx) {
        cover?.let {
            ImageRequest.Builder(imagePlatformContext(context)).animePosterRequest(it, revision)
                .softwareBitmap().size(imageWidthPx, imageHeightPx)
                .placeholderMemoryCacheKey(cached?.cacheKey).crossfade(false).build()
        }
    }
    val token = remember(session, request, artworkActive) { Any() }
    val currentToken by rememberUpdatedState(token)
    val painter = if (!artworkActive || cover == null || request == null) null else key(session, cover, revision) {
        fun failed() {
            // Resizing can start a second decode. A failure there never replaces
            // the already delivered version of the same jacket.
            if (token === currentToken && deliveredPainter == null) session.reject(cover, revision)
        }
        rememberAsyncImagePainter(request, contentScale = ContentScale.Fit,
            onError = { failed() }, onSuccess = { result ->
                val image = result.result.image
                if (!mediaCoverUsable(image.width, image.height)) failed()
                else if (token === currentToken && session.revision == revision && session.current(entry.posters) == cover) {
                    if (deliveredPainter == null)
                        fadeFirstDelivery = result.result.dataSource != DataSource.MEMORY_CACHE && cached == null
                    deliveredPainter = result.painter
                    decoded = image
                    latestOnReady(FeaturedPosterInfo(cover, result.result.memoryCacheKey))
                }
            })
    }
    LaunchedEffect(session, cover, artworkActive) { if (artworkActive && cover == null) latestOnError() }
    val artwork = deliveredPainter ?: painter
    val colors = MaterialTheme.colorScheme
    val artworkAlpha = key(session, cover) {
        animateFloatAsState(if (deliveredPainter != null || cached != null) 1f else 0f,
            if (fadeFirstDelivery && motion && !solidCaption) tween(MangaMotion.Content, easing = MangaMotion.EnterEasing) else snap(),
            label = "featured-art-arrival")
    }
    val hue = rememberAnimePosterTint(cover?.url.orEmpty(), cover?.sourceId, decoded.takeIf { artworkActive })
    val reportTint by rememberUpdatedState(onTint)
    LaunchedEffect(entry.key, cover, hue) { hue?.let(reportTint) }
    val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    val short = frame.height < 184.dp * scale
    val provider = item.discoveryProvider?.let(::animeDiscoveryProviderLabel) ?: animeProviderName(entry.sourceId)
    val continuation = entry.continuation?.entry?.takeIf { onResume != null }
    val location = remember(continuation) { continuation?.let { animeWatchLocation(it) } }
    val partial = continuation?.resume?.takeIf { !it.completed && it.positionMs > 0L }
    val genres = item.subject?.tags.orEmpty().filterNot { it == "动画" }.take(2).joinToString(" · ")
    val eyebrow = entry.reason ?: if (short || veryNarrow) null else genres.ifBlank { provider.takeUnless { frame.compact }.orEmpty() }
    val description = listOfNotNull(entry.title, entry.caption, provider, eyebrow?.takeUnless { it == provider }, location)
        .filter(String::isNotBlank).joinToString("，")
    val detail = location
        ?: listOfNotNull(
            primaryScore?.ratingCount?.takeIf { it > 0 }?.let { "${animeCompactCount(it.toLong())} 人评分" },
            item.popularity?.takeIf { it > 0L }?.let { "人气 ${animeCompactCount(it)}" },
        ).joinToString(" · ").takeIf(String::isNotEmpty)
        ?: item.subject?.description?.trim()?.takeIf(String::isNotEmpty)
    Box(modifier.discoveryPaper(hue).combinedClickable(interactionSource = interaction, indication = null, role = Role.Button,
        enabled = enabled, onClickLabel = "查看详情", onClick = onOpen,
        onLongClickLabel = "番剧操作".takeIf { onManage != null }, onLongClick = onManage)
        .semantics(mergeDescendants = true) { contentDescription = description }
        .motionPress(interaction, enabled = enabled, pressedScale = .994f)) {
        // Reuse the delivered poster, including its exact source and decode size. The edge
        // crop has no request of its own and never replaces the uncropped portrait.
        val edge = deliveredPainter
        if (!frame.compact && !solidCaption && edge != null) {
            val paper = colors.surfaceContainerLow
            Image(edge, null, Modifier.align(Alignment.CenterEnd).fillMaxHeight().fillMaxWidth(.38f)
                .graphicsLayer { alpha = .17f * artworkAlpha.value }
                .drawWithCache {
                    val fade = if (layoutDirection == LayoutDirection.Rtl) listOf(Color.Transparent, paper)
                        else listOf(paper, Color.Transparent)
                    val brush = Brush.horizontalGradient(fade)
                    onDrawWithContent {
                        drawContent()
                        drawRect(brush)
                    }
                }, alignment = Alignment.TopCenter, contentScale = ContentScale.Crop)
        }
        Row(Modifier.fillMaxSize().padding(horizontal = if (veryNarrow) 8.dp else frame.gap),
            horizontalArrangement = Arrangement.spacedBy(frame.gap),
            verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(jacketWidth, jacketHeight).sceneArrival(arrival, 0, 8.dp)
                .clip(RoundedCornerShape(if (frame.compact) 9.dp else 13.dp)), contentAlignment = Alignment.Center) {
                if (artwork == null) {
                    MediaCoverFallback(entry.title, MediaCoverSection.ANIME, credit = provider)
                    if (artworkActive && cover == null && entry.posters.isNotEmpty()) MediaCoverRetry(Modifier.align(Alignment.BottomEnd), entry.title,
                        enabled = enabled, onRetry = session::retry)
                } else {
                    if (deliveredPainter == null) MediaCoverLoading()
                    Image(artwork, null, Modifier.matchParentSize().graphicsLayer { alpha = artworkAlpha.value },
                        contentScale = ContentScale.Fit)
                }
            }
            Column(Modifier.weight(1f).sceneArrival(arrival, 1),
                verticalArrangement = Arrangement.spacedBy(if (short) 3.dp else if (frame.compact) 6.dp else 9.dp)) {
                if (!eyebrow.isNullOrBlank()) Text(eyebrow, style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold, color = colors.primary,
                    maxLines = if (veryNarrow && !short) 2 else 1, overflow = TextOverflow.Ellipsis)
                Text(entry.title, Modifier.clearAndSetSemantics { }, color = colors.onSurface,
                    style = animeWorkTitleStyle(large = true).copy(fontSize = frame.titleSize, lineHeight = frame.titleSize * 1.2f),
                    maxLines = if (short || veryNarrow && !eyebrow.isNullOrBlank()) 1 else 2, overflow = TextOverflow.Ellipsis)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (primaryScore != null) Box(Modifier.clip(RoundedCornerShape(10.dp))
                        .clickable(enabled = enabled, role = Role.Button, onClickLabel = "查看全部来源评分") {
                            onOpenScores(entry.copy(discoveryItem = item.copy(sourceScores = scores)))
                        }.sizeIn(minWidth = 44.dp, minHeight = 40.dp), contentAlignment = Alignment.CenterStart) {
                        AnimeDiscoveryPrimaryScore(primaryScore, foreground = colors.onSurface, onScores = null)
                    }
                    val caption = when {
                        partial != null && frame.height < 285.dp * scale -> "看至 ${animeTime(partial.positionMs)}"
                        primaryScore == null && (frame.compact || short) ->
                            listOf(provider, entry.caption).filter(String::isNotBlank).joinToString(" · ")
                        else -> entry.caption
                    }
                    if (caption.isNotEmpty()) Text(caption, Modifier.weight(1f, fill = false).clearAndSetSemantics { },
                        style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                        color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (!detail.isNullOrEmpty() && frame.height >= 285.dp * scale)
                    Text(detail, Modifier.widthIn(max = 510.dp), style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant, maxLines = if (frame.height >= 320.dp * scale) 2 else 1,
                        overflow = TextOverflow.Ellipsis)
                if (onResume != null) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        MotionButton(onClick = onResume, enabled = enabled,
                            contentPadding = PaddingValues(horizontal = if (frame.compact) 10.dp else 16.dp, vertical = 6.dp)) {
                            Icon(Icons.Outlined.PlayArrow, null, Modifier.size(17.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(entry.continuation?.action.orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        if (!frame.compact) Text("详情与选集", style = MaterialTheme.typography.labelLarge,
                            color = colors.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                } else {
                    // The entire work is one details target; this caption should not add a duplicate focus stop.
                    Row(Modifier.clearAndSetSemantics { }.background(colors.primary, RoundedCornerShape(50))
                        .heightIn(min = 40.dp).padding(horizontal = if (frame.compact) 10.dp else 16.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text(if (veryNarrow) "详情" else "查看详情", style = MaterialTheme.typography.labelLarge, color = colors.onPrimary,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Icon(Icons.AutoMirrored.Outlined.ArrowForward, null, Modifier.size(16.dp), tint = colors.onPrimary)
                    }
                }
            }
        }
    }
}
