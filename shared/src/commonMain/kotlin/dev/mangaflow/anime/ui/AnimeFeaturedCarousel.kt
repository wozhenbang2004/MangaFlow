package dev.mangaflow.anime.ui

import dev.mangaflow.ui.discoveryPaper
import dev.mangaflow.ui.mangaCoverCard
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
import androidx.compose.ui.geometry.Offset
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
import androidx.compose.ui.unit.sp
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
import dev.mangaflow.anime.AnimeDiscoveryReturn
import dev.mangaflow.anime.AnimeSourceScore
import dev.mangaflow.anime.discoveryProvider
import dev.mangaflow.platform.*
import dev.mangaflow.ui.DiscoveryFrame
import dev.mangaflow.ui.MediaCoverLoading
import dev.mangaflow.ui.MediaCoverRetry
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

/** One geometry for every page, including loading. A long title, a missing rating or a
 * local checkpoint must not move the poster or the primary action between swipes. */
private data class AnimeFeatureLayout(
    val height: Dp, val padding: Dp, val gap: Dp, val vertical: Dp,
    val jacketWidth: Dp, val jacketHeight: Dp, val copyWidth: Dp, val copyHeight: Dp,
    val titleLines: Int, val actionHeight: Dp, val stacked: Boolean, val actionOnly: Boolean, val showLabel: Boolean,
    val detailLines: Int,
)

@Composable
private fun animeFeatureLayout(frame: DiscoveryFrame, width: Dp, personal: Boolean): AnimeFeatureLayout {
    val density = LocalDensity.current
    val scale = density.fontScale.coerceAtLeast(1f)
    val tight = width < 350.dp * scale
    val padding = if (tight) 10.dp else frame.gap
    val gap = if (tight) 12.dp else frame.gap
    val vertical = if (frame.compact) 12.dp else 16.dp
    val inner = (width - padding * 2).coerceAtLeast(1.dp)
    val portrait = minOf(frame.jacketHeight * (2f / 3f), width * .36f)
    val stacked = inner - portrait - gap < 132.dp * scale
    val action = maxOf(48.dp, with(density) { 20.sp.toDp() } + 18.dp)
    val line = with(density) { (frame.titleSize * 1.22f).toDp() }
    val meta = maxOf(44.dp, with(density) { 22.sp.toDp() } + 6.dp)
    val label = with(density) { 18.sp.toDp() } + 6.dp
    val detail = with(density) { 20.sp.toDp() }
    val room = frame.height - vertical * 2
    // In a narrow column, the controls sit across the full bottom edge. That gives both
    // the continuation and the score their complete hit areas at accessibility sizes.
    val titleLines = if (stacked || room >= line * 2 + meta + action + 6.dp) 2 else 1
    val actionOnly = stacked && inner < 80.dp + 78.dp * scale
    val bottom = if (stacked) action + 8.dp else 0.dp
    val minimum = line * titleLines + when {
        actionOnly -> meta + 4.dp
        stacked -> 4.dp
        else -> meta + action + 6.dp
    }
    val showLabel = personal || room >= minimum + label + bottom
    val base = minimum + if (showLabel) label else 0.dp
    val detailLines = when {
        stacked || frame.compact -> 0
        room >= base + 16.dp + detail * 2 -> 2
        room >= base + 12.dp + detail -> 1
        else -> 0
    }
    val copyHeight = base + if (detailLines == 0) 0.dp else detail * detailLines + 10.dp
    val height = maxOf(frame.height, copyHeight + bottom + vertical * 2)
    val imageHeight = minOf(frame.jacketHeight, height - vertical * 2 - bottom)
    val jacketWidth = minOf(imageHeight * (2f / 3f), if (stacked) inner * .33f else portrait).coerceAtLeast(1.dp)
    return AnimeFeatureLayout(height, padding, gap, vertical, jacketWidth, jacketWidth * 1.5f,
        (inner - jacketWidth - gap).coerceAtLeast(1.dp), copyHeight, titleLines, action, stacked, actionOnly, showLabel, detailLines)
}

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
        val cardWidth = if (side) maxWidth - frame.indexWidth - frame.gap else maxWidth
        val personalized = entries.firstOrNull()?.reason != null
        val layout = animeFeatureLayout(frame, cardWidth, personalized)
        val galleryHeight = layout.height + footerHeight
        val shape = RoundedCornerShape(if (frame.compact) 17.dp else 22.dp)
        // Loading and loaded layouts share the exact same frame and paging allowance.
        if (entries.isEmpty()) {
            val colors = MaterialTheme.colorScheme
            val ink = colors.onSurface.copy(alpha = .10f)
            Box(Modifier.fillMaxWidth().height(galleryHeight).clearAndSetSemantics {
                contentDescription = "正在载入热门番剧"
            }) {
                Row(Modifier.width(cardWidth).height(layout.height).clip(shape).background(colors.surfaceContainerLow)
                    .padding(horizontal = layout.padding)
                    .padding(bottom = if (layout.stacked) layout.actionHeight + 8.dp else 0.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(layout.gap)) {
                    Spacer(Modifier.size(layout.jacketWidth, layout.jacketHeight)
                        .background(colors.surfaceContainerHigh, RoundedCornerShape(9.dp)))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Spacer(Modifier.fillMaxWidth(.72f).height(17.dp).background(ink, RoundedCornerShape(6.dp)))
                        Spacer(Modifier.fillMaxWidth(.40f).height(9.dp).background(ink, RoundedCornerShape(4.dp)))
                        if (!layout.stacked) Spacer(Modifier.size(91.dp, 36.dp).background(ink, RoundedCornerShape(18.dp)))
                    }
                }
                if (side) Column(Modifier.align(Alignment.CenterEnd).width(frame.indexWidth).height(layout.height),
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
        var rotationRequested by rememberSaveable { mutableStateOf(true) }
        var requestedKey by remember(state) { mutableStateOf<String?>(null) }
        var selectionJob by remember(state) { mutableStateOf<Job?>(null) }
        var commandGeneration by remember(state) { mutableIntStateOf(0) }
        fun navigationIndex(): Int = requestedKey?.let(pageKeys::indexOf)?.takeIf { it >= 0 } ?: state.currentPage
        fun selectPage(index: Int): Boolean {
            val target = pageKeys.getOrNull(index) ?: return false
            if (!active || !visible) return false
            rotationRequested = false
            if (requestedKey == target || requestedKey == null && !state.isScrollInProgress && settledKey() == target) return false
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
            // The title and actions remain available beside a failed jacket.
            // Keep that recommendation in rotation even when another cover is cached.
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
        val imageWidthPx = decodePixels(layout.jacketWidth)
        val imageHeightPx = decodePixels(layout.jacketHeight)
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
        val arrowSpace = if (!desktop) 0.dp else if (allowRotation) 132.dp else 88.dp
        val countOnly = maxWidth - arrowSpace < 44.dp * entries.size
        val arrows = desktop || countOnly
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
                modifier = Modifier.width(cardWidth).height(layout.height).clip(shape)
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
                    AnimeFeaturedCard(item, frame, layout, imageWidthPx, imageHeightPx,
                        readyCovers[artworkKey], arrival, enabled, artworkActive,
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
                    modifier = Modifier.align(Alignment.CenterEnd).width(frame.indexWidth).height(layout.height)
                        .sceneArrival(arrival, 2, 8.dp).onFocusChanged { stripHasFocus = it.hasFocus }.focusGroup())
            } else if (entries.size > 1) Row(Modifier.align(Alignment.BottomStart)
                .fillMaxWidth().height(footerHeight).sceneArrival(arrival, 2, 8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                rotationButton()
                if (arrows) MotionIconButton(onClick = { selectPage(navigationIndex() - 1) },
                    enabled = active && navigationIndex() > 0, modifier = Modifier.size(44.dp),
                    tooltip = "上一部番剧") {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, "上一部番剧", Modifier.size(18.dp))
                }
                if (countOnly) BoxWithConstraints(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    val page = if (maxWidth < 32.dp * density.fontScale) (settledPage + 1).toString()
                        else "${settledPage + 1}/${entries.size}"
                    Text(page, style = MaterialTheme.typography.labelMedium.copy(
                        fontFeatureSettings = "tnum"), color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                } else Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                    val color = MaterialTheme.colorScheme.onSurface
                    val contrast = LocalGlassAccessibilitySettings.current.increaseContrast
                    val slotWidth = 48.dp
                    Box(Modifier.width(slotWidth * entries.size).fillMaxHeight(), contentAlignment = Alignment.Center) {
                        Canvas(Modifier.fillMaxWidth().height(12.dp).clearAndSetSemantics { }) {
                            val slot = size.width / entries.size
                            fun x(index: Float) = (if (rtl) entries.lastIndex - index else index) * slot + slot / 2f
                            repeat(entries.size) { i ->
                                val center = x(i.toFloat())
                                val alpha = if (desktop) { if (contrast) .65f else .34f }
                                    else if (contrast) .56f else .38f
                                drawCircle(color.copy(alpha = alpha), 2.5.dp.toPx(), Offset(center, size.height / 2f))
                            }
                            // A discrete page marker, with no track below the selection targets.
                            val page = if (motion) position.value else state.currentPage.toFloat().coerceIn(0f, entries.lastIndex.toFloat())
                            val start = page.toInt()
                            val next = (start + 1).coerceAtMost(entries.lastIndex)
                            val t = page - start
                            val firstColor = coverTints[artworkKeys[start]] ?: color
                            val nextColor = coverTints[artworkKeys[next]] ?: color
                            val marker = if (contrast) color else lerp(color, lerp(firstColor, nextColor, t), .24f)
                            drawCircle(marker, 4.5.dp.toPx(), Offset(x(page), size.height / 2f))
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
                if (arrows) MotionIconButton(onClick = { selectPage(navigationIndex() + 1) },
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
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically)) {
        Row(Modifier.fillMaxWidth().height(44.dp).padding(start = 12.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text("${selected + 1} / ${entries.size}", Modifier.weight(1f).clearAndSetSemantics { },
                style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                color = colors.onSurfaceVariant, maxLines = 1)
            rotationButton()
        }
        Column(Modifier.weight(1f, fill = false).heightIn(max = 66.dp * entries.size).selectableGroup(),
            verticalArrangement = Arrangement.spacedBy(3.dp)) {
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
                        Text((index + 1).toString().padStart(2, '0'), Modifier.clearAndSetSemantics { },
                            color = if (selectedRow) colors.onSecondaryContainer else colors.onSurfaceVariant,
                            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"))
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
private fun AnimeFeaturedCard(entry: AnimeFeaturedEntry, frame: DiscoveryFrame, layout: AnimeFeatureLayout,
    imageWidthPx: Int, imageHeightPx: Int, previousPoster: FeaturedPosterInfo?, arrival: State<Float>?, enabled: Boolean,
    artworkActive: Boolean,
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
    val session = remember(entry.posters) {
        AnimeCoverSession(previousPoster?.cover ?: rememberedAnimeCover(entry.posters))
    }
    val cover = session.current(entry.posters)
    val revision = session.revision
    val cached = if (session.cacheRevision == 0 && cover != null) {
        previousPoster?.takeIf { it.cover == cover }?.cacheKey ?: animeCoverMemoryKey(cover)
    } else null
    val retrying = if (artworkActive && cover == null) session.autoRetry(entry.posters) else false
    var decoded by remember(session) { mutableStateOf<CoilImage?>(null) }
    var deliveredPainter by remember(session) { mutableStateOf<Painter?>(null) }
    var fadeFirstDelivery by remember(session) { mutableStateOf(false) }
    // Keep the exact source and size with the request. A cached receipt for
    // another candidate must not show while the current one is being verified.
    val request = remember(context, session, cover, revision, imageWidthPx, imageHeightPx) {
        cover?.let {
            ImageRequest.Builder(imagePlatformContext(context)).animePosterRequest(it, session.cacheRevision)
                .softwareBitmap().size(imageWidthPx, imageHeightPx)
                .placeholderMemoryCacheKey(cached).crossfade(false).build()
        }
    }
    val token = remember(session, request, artworkActive) { Any() }
    val currentToken by rememberUpdatedState(token)
    val painter = if (!artworkActive || cover == null || request == null) null else key(session, cover, revision) {
        fun failed(failure: Throwable? = null) {
            // Resizing can start a second decode. A failure there never replaces
            // the already delivered version of the same jacket.
            if (token === currentToken && deliveredPainter == null) session.reject(cover, revision, failure)
        }
        rememberAsyncImagePainter(request, contentScale = ContentScale.Fit,
            onError = { failed(it.result.throwable) }, onSuccess = { result ->
                val image = result.result.image
                if (!mediaCoverUsable(image.width, image.height)) failed()
                else if (token === currentToken && session.revision == revision && session.current(entry.posters) == cover) {
                    if (deliveredPainter == null)
                        fadeFirstDelivery = result.result.dataSource != DataSource.MEMORY_CACHE && cached == null
                    session.accept(cover, revision)
                    rememberAnimeCoverHit(cover, result.result.memoryCacheKey)
                    deliveredPainter = result.painter
                    decoded = image
                    latestOnReady(FeaturedPosterInfo(cover, result.result.memoryCacheKey))
                }
            })
    }
    LaunchedEffect(session, cover, artworkActive, retrying) {
        if (artworkActive && cover == null && !retrying) latestOnError()
    }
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
    val provider = item.discoveryProvider?.let(::animeDiscoveryProviderLabel) ?: animeProviderName(entry.sourceId)
    val continuation = entry.continuation?.entry?.takeIf { onResume != null }
    val location = remember(continuation) { continuation?.let { animeWatchLocation(it) } }
    val partial = continuation?.resume?.takeIf { !it.completed && it.positionMs > 0L }
    val genres = remember(item.subject?.tags) {
        item.subject?.tags.orEmpty().asSequence().map(String::trim).filter { it.isNotEmpty() && it != "动画" }
            .distinct().take(2).joinToString(" · ")
    }
    val eyebrow = entry.reason ?: genres.ifBlank { provider }
    val description = listOfNotNull(entry.title, entry.caption, provider, eyebrow?.takeUnless { it == provider }, location)
        .filter(String::isNotBlank).distinct().joinToString("，")
    val detail = location
        ?: listOfNotNull(
            primaryScore?.ratingCount?.takeIf { it > 0 }?.let { "${animeCompactCount(it.toLong())} 人评分" },
            item.popularity?.takeIf { it > 0L }?.let { "人气 ${animeCompactCount(it)}" },
        ).joinToString(" · ").takeIf(String::isNotEmpty)
        ?: item.subject?.description?.trim()?.takeIf(String::isNotEmpty)
    val tight = layout.stacked || layout.copyWidth < 174.dp * scale
    val compactLocation = if (layout.detailLines > 0 || continuation == null) null else {
        entry.continuation?.next?.let(::animeEpisodeLabel) ?: partial?.let { "看至 " + animeTime(it.positionMs) }
    }
    val facts = when {
        compactLocation != null -> compactLocation
        tight && primaryScore != null -> item.episodeCount?.takeIf { it > 1 }?.let { "$it 集" }
            ?: item.year?.takeIf { it > 0 }?.toString().orEmpty()
        layout.copyWidth < 232.dp * scale && primaryScore != null && entry.caption.count { it == '·' } > 1 ->
            entry.caption.substringAfter(" · ")
        entry.caption.isNotBlank() -> entry.caption
        primaryScore == null && (!layout.showLabel || eyebrow != provider) -> provider
        else -> ""
    }
    val tinted = if (solidCaption || hue == null) Modifier else Modifier.drawWithCache {
        // Use the delivered jacket exactly once. Its hue spreads from the spine and fades
        // into the shared discovery paper before the type, including on a mirrored layout.
        val center = layout.padding.toPx() + layout.jacketWidth.toPx() * .54f
        val wash = Brush.radialGradient(listOf(hue.copy(alpha = .24f), hue.copy(alpha = 0f)),
            center = Offset(if (layoutDirection == LayoutDirection.Rtl) size.width - center else center, size.height * .40f),
            radius = maxOf(size.height * .76f, layout.jacketWidth.toPx() * 1.35f))
        onDrawBehind { drawRect(wash, alpha = artworkAlpha.value) }
    }
    val showScores = {
        onOpenScores(entry.copy(discoveryItem = item.copy(sourceScores = scores)))
    }
    val action: @Composable () -> Unit = {
        AnimeFeatureAction(entry, tight, enabled, layout.actionHeight,
            showDetails = !layout.stacked && layout.copyWidth >= 246.dp * scale, onResume = onResume)
    }
    Box(modifier.discoveryPaper(hue).then(tinted)
        .combinedClickable(interactionSource = interaction, indication = null, role = Role.Button,
            enabled = enabled, onClickLabel = "查看详情", onClick = onOpen,
            onLongClickLabel = "番剧操作".takeIf { onManage != null }, onLongClick = onManage)
        .semantics(mergeDescendants = true) { contentDescription = description }
        .motionPress(interaction, enabled = enabled, pressedScale = .994f)) {
        Column(Modifier.fillMaxSize().padding(horizontal = layout.padding, vertical = layout.vertical)) {
            Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(layout.gap),
                verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(layout.jacketWidth, layout.jacketHeight).sceneArrival(arrival, 0, 8.dp)
                    .mangaCoverCard(if (frame.compact) 9.dp else 13.dp, if (solidCaption) 0.dp else 10.dp),
                    contentAlignment = Alignment.Center) {
                    if (artwork == null) {
                        CachedAnimeCover(entry.posters, Modifier.matchParentSize(), ContentScale.Fit)
                        if (artworkActive && cover == null && !retrying && entry.posters.isNotEmpty())
                            MediaCoverRetry(Modifier.align(Alignment.BottomEnd), entry.title,
                                enabled = enabled, onRetry = session::retry)
                    } else {
                        if (deliveredPainter == null) MediaCoverLoading()
                        Image(artwork, null, Modifier.matchParentSize().graphicsLayer { alpha = artworkAlpha.value },
                            contentScale = ContentScale.Fit)
                    }
                }
                Column(Modifier.weight(1f).height(layout.copyHeight).sceneArrival(arrival, 1)) {
                    if (layout.showLabel) Text(eyebrow, Modifier.padding(bottom = 4.dp).clearAndSetSemantics { },
                        style = MaterialTheme.typography.labelMedium.copy(lineHeight = 18.sp),
                        fontWeight = FontWeight.SemiBold, color = colors.primary,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(entry.title, Modifier.clearAndSetSemantics { }, color = colors.onSurface,
                        style = animeWorkTitleStyle(large = true).copy(fontSize = frame.titleSize, lineHeight = frame.titleSize * 1.22f),
                        maxLines = layout.titleLines, overflow = TextOverflow.Ellipsis)
                    if (!layout.stacked || layout.actionOnly)
                        AnimeFeatureFacts(primaryScore, facts, enabled, Modifier.fillMaxWidth(), showScores)
                    if (!layout.stacked) {
                        if (layout.detailLines > 0 && !detail.isNullOrBlank()) {
                            Text(detail, Modifier.widthIn(max = 488.dp), color = colors.onSurfaceVariant,
                                style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 20.sp),
                                maxLines = layout.detailLines, overflow = TextOverflow.Ellipsis)
                        }
                        Spacer(Modifier.weight(1f))
                        action()
                    }
                }
            }
            if (layout.stacked) {
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth().height(layout.actionHeight).sceneArrival(arrival, 1),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!layout.actionOnly) AnimeFeatureFacts(primaryScore, facts, enabled, Modifier.weight(1f), showScores)
                    action()
                }
            }
        }
    }
}

@Composable
private fun AnimeFeatureFacts(score: AnimeSourceScore?, caption: String, enabled: Boolean,
    modifier: Modifier, onScores: () -> Unit) {
    Row(modifier.heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (score != null) Box(Modifier.clip(RoundedCornerShape(10.dp))
            .clickable(enabled = enabled, role = Role.Button, onClickLabel = "查看全部来源评分", onClick = onScores)
            .sizeIn(minWidth = 44.dp, minHeight = 44.dp), contentAlignment = Alignment.CenterStart) {
            AnimeDiscoveryPrimaryScore(score, foreground = MaterialTheme.colorScheme.onSurface, onScores = null)
        }
        if (caption.isNotEmpty()) Text(caption, Modifier.weight(1f, fill = false).clearAndSetSemantics { },
            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum", lineHeight = 18.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun AnimeFeatureAction(entry: AnimeFeaturedEntry, tight: Boolean, enabled: Boolean,
    height: Dp, showDetails: Boolean, onResume: (() -> Unit)?) {
    val colors = MaterialTheme.colorScheme
    val continuation = entry.continuation
    val inset = if (tight) 10.dp else 16.dp
    if (onResume != null && continuation != null) {
        val label = when {
            continuation.next != null -> "下一集"
            tight -> "续看"
            else -> "继续观看"
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            MotionButton(onClick = onResume, enabled = enabled, modifier = Modifier.height(height)
                .semantics { contentDescription = continuation.action },
                contentPadding = PaddingValues(horizontal = inset, vertical = 4.dp)) {
                Icon(Icons.Outlined.PlayArrow, null, Modifier.size(17.dp))
                Spacer(Modifier.width(4.dp))
                Text(label, Modifier.clearAndSetSemantics { }, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (showDetails) Text("详情与选集", Modifier.clearAndSetSemantics { },
                style = MaterialTheme.typography.labelLarge, color = colors.primary, maxLines = 1)
        }
    } else {
        // Opening the card and opening the jacket have one focus stop.
        Box(Modifier.height(height).clearAndSetSemantics { }, contentAlignment = Alignment.CenterStart) {
            Row(Modifier.background(colors.primary, RoundedCornerShape(50)).heightIn(min = height - 6.dp)
                .padding(horizontal = inset, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(if (tight) "详情" else "查看详情", style = MaterialTheme.typography.labelLarge,
                    color = colors.onPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Icon(Icons.AutoMirrored.Outlined.ArrowForward, null, Modifier.size(16.dp), tint = colors.onPrimary)
            }
        }
    }
}
