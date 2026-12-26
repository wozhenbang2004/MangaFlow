package dev.mangaflow.ui

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.graphics.painter.ColorPainter
import coil3.SingletonImageLoader
import coil3.compose.asPainter
import coil3.memory.MemoryCache
import coil3.decode.DataSource
import dev.mangaflow.experience.sourceNetwork

import dev.mangaflow.typography.MangaFontScene

import dev.mangaflow.ui.platform.*

import coil3.Image
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.MotionTabContent
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PageSize
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.ScaleFactor
import androidx.compose.ui.layout.layout
import dev.mangaflow.platform.LocalMangaContext as LocalContext
import dev.mangaflow.platform.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.rememberAsyncImagePainter
import coil3.network.NetworkHeaders
import coil3.network.httpHeaders
import coil3.request.ImageRequest
import coil3.request.crossfade
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.hazeBlur
import dev.chrisbanes.haze.glass.LocalGlassAccessibilitySettings
import dev.mangaflow.data.Manga
import dev.mangaflow.data.MangaRepository
import dev.mangaflow.storage.ReadingProgress
import dev.mangaflow.ui.glass.MangaHazeRuntime
import dev.mangaflow.ui.motion.LocalMotionEnabled
import dev.mangaflow.ui.motion.LocalPlatformAccessibilityPreferences
import dev.mangaflow.ui.motion.LocalTouchExplorationEnabled
import dev.mangaflow.ui.motion.FeelEvent
import dev.mangaflow.ui.motion.MangaMotion
import dev.mangaflow.ui.motion.sceneArrival
import dev.mangaflow.ui.motion.MotionButton
import dev.mangaflow.ui.motion.GlyphMotion
import dev.mangaflow.ui.motion.desktopGlyphMotion
import dev.mangaflow.ui.motion.motionPress
import dev.mangaflow.ui.motion.rememberFeelFeedback
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt

/** Foundation Pager's equal edge padding keeps first, middle and last recommendations centered. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun FeaturedCarousel(manga: List<Manga>, repository: MangaRepository, visible: Boolean,
    onOpen: (Manga) -> Unit, onRatings: ((Manga) -> Unit)? = null, loading: Boolean = false,
    showSource: Boolean = false,
    desktopActions: ((Manga) -> List<DesktopMenuAction>)? = null,
    viewportStill: Boolean = true,
) {
    if (manga.isEmpty() && !loading) return
    if (platformKind == PlatformKind.DESKTOP) {
        DesktopFeaturedRecommendations(manga, repository, visible, viewportStill, onOpen, onRatings, loading,
            showSource, desktopActions)
        return
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val galleryWidth = maxWidth
        val density = LocalDensity.current
        val motion = LocalMotionEnabled.current
        val window = LocalMangaWindow.current
        val fontScale = density.fontScale.coerceAtLeast(1f)
        // This is the complete gallery budget: artwork, labels, shadow and dots.
        // Image decode and score arrivals never resize the surrounding list.
        val androidEditorial = platformKind == PlatformKind.ANDROID && !showSource
        val galleryHeight = when {
            window.shortHeight -> (window.height * .5f).coerceIn(164.dp, 220.dp)
            androidEditorial -> (window.height * .30f).coerceIn(192.dp, 232.dp)
            else -> (window.height / 3f).coerceIn(220.dp, 280.dp)
        }
        val preferredWidth = (galleryWidth * .85f).coerceAtMost(352.dp)
        val inlineInformation = preferredWidth >= 224.dp * fontScale
        val titleLines = if (window.shortHeight || fontScale > 1.3f) 1 else 2
        val itemHeight = galleryHeight - 22.dp
        val captionHeight = if (inlineInformation) 0.dp else featuredCaptionHeight(itemHeight, titleLines, fontScale)
        val artworkHeight = (itemHeight - captionHeight).coerceAtLeast(1.dp)
        val edgePadding = ((galleryWidth - preferredWidth) / 2f).coerceAtLeast(0.dp)
        if (manga.isEmpty()) {
            Box(Modifier.fillMaxWidth().height(galleryHeight), contentAlignment = Alignment.Center) {
                if (androidEditorial) {
                    val colors = MaterialTheme.colorScheme
                    Box(Modifier.align(Alignment.TopCenter).padding(top = 6.dp)
                        .size(width = preferredWidth, height = itemHeight)
                        .background(colors.onSurface.copy(alpha = .045f), RoundedCornerShape(22.dp))) {
                        val cover = if (inlineInformation) {
                            Modifier.align(Alignment.CenterStart).padding(8.dp)
                                .fillMaxWidth(.53f).fillMaxHeight()
                        } else {
                            Modifier.align(Alignment.TopCenter).padding(top = 8.dp)
                                .height((artworkHeight - 16.dp).coerceAtLeast(1.dp)).aspectRatio(2f / 3f)
                        }
                        Box(cover.background(colors.onSurface.copy(alpha = .07f), RoundedCornerShape(14.dp)))
                        Text("正在加载推荐",
                            modifier = if (inlineInformation) Modifier.align(Alignment.CenterEnd)
                                .fillMaxWidth(.44f).padding(horizontal = 8.dp)
                            else Modifier.align(Alignment.BottomCenter).padding(horizontal = 8.dp, vertical = 8.dp),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                } else QuietLoading("正在翻开书页…")
            }
            return@BoxWithConstraints
        }
        val pages = rememberPagerItems(manga) { it.id }
        val state = rememberPagerState(pageCount = pages.pageCount)
        val scope = rememberCoroutineScope()
        val feedback = rememberFeelFeedback()
        val dragged by state.interactionSource.collectIsDraggedAsState()
        LaunchedEffect(state, visible, manga) {
            if (!visible) return@LaunchedEffect
            var dragOrigin: Int? = null
            snapshotFlow { Triple(dragged, state.isScrollInProgress, state.settledPage) }
                .collect { (dragging, moving, page) ->
                    if (dragging && dragOrigin == null) dragOrigin = page
                    if (!dragging && !moving) {
                        if (dragOrigin != null && dragOrigin != page) feedback.perform(FeelEvent.Selection)
                        dragOrigin = null
                    }
                }
        }
        val fling = PagerDefaults.flingBehavior(state,
            snapAnimationSpec = if (motion) spring(dampingRatio = MangaMotion.GestureDamping,
                stiffness = MangaMotion.GestureStiffness) else snap())
        val position = remember(state, manga.size) {
            derivedStateOf { (state.currentPage + state.currentPageOffsetFraction)
                .coerceIn(0f, manga.lastIndex.toFloat()) }
        }
        val coverUrls = remember(manga) { manga.map { it.coverUrl } }
        val extracted = remember(coverUrls) { mutableStateMapOf<String, Color>() }
        val readyCovers = remember(coverUrls) { mutableStateMapOf<String, Boolean>() }
        val currentCoverReady = manga.getOrNull(state.currentPage)?.coverUrl?.let { readyCovers[it] } == true
        val fallback = MaterialTheme.colorScheme.surfaceVariant
        val colors = manga.map { entry ->
            key(entry.id, entry.coverUrl) {
                animateColorAsState(extracted[entry.coverUrl] ?: FeaturedCoverColors.get(entry.coverUrl) ?: fallback,
                    if (motion) tween(420, easing = MangaMotion.EnterEasing) else snap(), label = "featured-cover-color")
            }
        }
        val atmosphere = remember(position, colors) {
            derivedStateOf {
                val page = position.value
                val from = floor(page).toInt().coerceIn(colors.indices)
                val to = (from + 1).coerceAtMost(colors.lastIndex)
                lerp(colors[from].value, colors[to].value, page - from)
            }
        }
        val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
        val imageWidthPx = with(density) { preferredWidth.roundToPx() }.coerceAtLeast(1)
        val imageHeightPx = with(density) { artworkHeight.roundToPx() }.coerceAtLeast(1)
        Column(Modifier.height(galleryHeight).padding(bottom = 2.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)) {
            HorizontalPager(state = state, pageSize = PageSize.Fixed(preferredWidth),
                // The adopted cover shadow draws outside its mask. Give its vertical
                // falloff room without changing the pager's equal horizontal insets.
                contentPadding = PaddingValues(start = edgePadding, end = edgePadding, top = 6.dp, bottom = 8.dp),
                pageSpacing = 10.dp,
                // Visible peeks are always composed; extra offscreen bytes wait for the current cover.
                beyondViewportPageCount = if (visible && currentCoverReady) 1 else 0,
                flingBehavior = fling, userScrollEnabled = visible,
                key = pages.pageKey,
                modifier = Modifier.fillMaxWidth().height(itemHeight + 14.dp)
                    .semantics { stateDescription = "推荐 ${state.settledPage.coerceIn(manga.indices) + 1} / ${manga.size}" }) { index ->
                val item = pages.itemAt(index, manga) ?: return@HorizontalPager
                val emphasis = { (1f - abs(index - position.value)).coerceIn(0f, 1f) }
                val settled = state.settledPage == index
                FeaturedManga(item, repository, captionHeight, titleLines, inlineInformation, imageWidthPx, imageHeightPx,
                    color = colors[index], atmosphere = atmosphere,
                    onColor = { extracted[item.coverUrl] = it },
                    onReady = { readyCovers[item.coverUrl] = true },
                    modifier = Modifier.fillMaxWidth().height(itemHeight).graphicsLayer {
                        val scale = if (motion) .92f + .08f * emphasis() else 1f
                        scaleX = scale; scaleY = scale
                        alpha = .72f + .28f * emphasis()
                    }.mangaCoverCard(22.dp, shadowRadius = 16.dp),
                    emphasis = emphasis, settled = settled, scrolling = state.isScrollInProgress,
                    offset = { (index - position.value).coerceIn(-1f, 1f) },
                    onPreview = { scope.launch {
                        if (motion) state.animateScrollToPage(index,
                            animationSpec = spring(MangaMotion.GestureDamping, MangaMotion.GestureStiffness))
                        else state.scrollToPage(index)
                    } }, enabled = visible, onOpen = onOpen,
                    onRatings = onRatings, showSource = showSource)
            }
            Box(Modifier.fillMaxWidth().height(4.dp), contentAlignment = Alignment.Center) {
                val ink = MaterialTheme.colorScheme.onSurface
                val strongContrast = LocalGlassAccessibilitySettings.current.increaseContrast
                if (manga.size > 1) Canvas(Modifier.size(width = (manga.size * 14 + 4).dp, height = 4.dp).clearAndSetSemantics { }) {
                    val slot = size.width / manga.size
                    val page = position.value
                    val visualPage = if (rtl) manga.lastIndex - page else page
                    repeat(manga.size) { index ->
                        val distance = abs(index - visualPage).coerceAtMost(1f)
                        drawCircle(ink.copy(alpha = (if (strongContrast) .48f else .22f) * distance),
                            radius = if (strongContrast) size.height / 2f else 1.4.dp.toPx(),
                            center = Offset((index + .5f) * slot, size.height / 2f))
                    }
                    val base = floor(visualPage)
                    val fraction = visualPage - base
                    val origin = (base + .5f) * slot
                    val half = minOf(7.dp.toPx(), slot / 2f)
                    val left = origin + slot * (if (motion) fraction * fraction else fraction) - half
                    val right = origin + slot * (if (motion) fraction * (2f - fraction) else fraction) + half
                    val activeInk = if (strongContrast) ink else lerp(ink, atmosphere.value, .24f)
                    drawRoundRect(activeInk, topLeft = Offset(left, 0f),
                        size = Size(right - left, size.height), cornerRadius = CornerRadius(size.height / 2f))
                }
            }
        }
    }
}

/** The main work and adjacent book previews retain their own independently openable artwork. */
@Composable
private fun DesktopFeaturedRecommendations(
    manga: List<Manga>,
    repository: MangaRepository,
    visible: Boolean,
    viewportStill: Boolean,
    onOpen: (Manga) -> Unit,
    onRatings: ((Manga) -> Unit)?,
    loading: Boolean,
    showSource: Boolean,
    desktopActions: ((Manga) -> List<DesktopMenuAction>)?,
) {
    val window = LocalMangaWindow.current
    val density = LocalDensity.current
    val scale = density.fontScale.coerceAtLeast(1f)
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val motion = LocalMotionEnabled.current
    val touchExploration = LocalTouchExplorationEnabled.current
    val windowFocused = LocalWindowInfo.current.isWindowFocused
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val keyboard = LocalInputModeManager.current.inputMode == InputMode.Keyboard
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val feedback = rememberFeelFeedback()
    var focused by remember { mutableStateOf(false) }
    var dragging by remember { mutableStateOf(false) }
    var inViewport by remember { mutableStateOf(false) }
    var paused by rememberSaveable { mutableStateOf(false) }
    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
    val index = manga.indexOfFirst { it.id == selectedId }.coerceAtLeast(0)
    val lead = manga.getOrNull(index)
    val canPause = manga.size > 1 && motion && !touchExploration
    val mayRotate = visible && inViewport && canPause && !paused && windowFocused &&
        lifecycle.isAtLeast(Lifecycle.State.RESUMED)
    val rotating = mayRotate && viewportStill && !hovered && !dragging && !(focused && keyboard)
    val coverKeys = manga.map { entry -> key(entry.id) { mangaCoverIdentity(entry, repository).cacheKey } }
    // A retained preview will not replay onSuccess when another book changes.
    // Keep readiness only for the exact cover identities still in this repository.
    val readyCovers = remember(repository) { mutableStateMapOf<String, Boolean>() }
    val activeKeys = remember(coverKeys) { coverKeys.toSet() }
    val latestKeys by rememberUpdatedState(activeKeys)
    LaunchedEffect(repository, activeKeys) {
        readyCovers.keys.toList().forEach { if (it !in activeKeys) readyCovers.remove(it) }
    }
    fun markReady(cacheKey: String) {
        if (cacheKey in latestKeys) readyCovers[cacheKey] = true
    }
    var warmOffset by remember(index, coverKeys) { mutableStateOf(1) }
    val move: (Int) -> Boolean = { step ->
        if (manga.size < 2) false else {
            selectedId = manga[(index + step + manga.size) % manga.size].id
            feedback.perform(FeelEvent.Selection)
            true
        }
    }
    val latestMove by rememberUpdatedState(move)
    LaunchedEffect(rotating, index, coverKeys, repository, manga.map { it.id }) {
        if (!rotating) return@LaunchedEffect
        while (true) {
            delay(6_000L)
            val next = (index + warmOffset) % manga.size
            val ready = readyCovers[coverKeys[next]] == true || withTimeoutOrNull(1_500L) {
                snapshotFlow { readyCovers[coverKeys[next]] == true }.first { it }
            } == true
            val target = if (ready) next else (1..manga.lastIndex)
                .map { (index + it) % manga.size }
                .firstOrNull { readyCovers[coverKeys[it]] == true }
            if (target != null) {
                selectedId = manga[target].id
                break
            }
            // A missing or slow jacket must leave other recommendations eligible.
            warmOffset = warmOffset % manga.lastIndex + 1
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val short = window.shortHeight
        val split = manga.size > 1 && maxWidth >= 940.dp * scale
        val height = (if (short) 176.dp else (window.height * .40f).coerceIn(254.dp, 370.dp)) +
            66.dp * (scale - 1f).coerceAtMost(2f)
        val previewCount = when {
            split || maxWidth >= 590.dp * scale -> 2
            maxWidth >= 330.dp * scale -> 1
            else -> 0
        }.coerceAtMost((manga.size - 1).coerceAtLeast(0))
        val railWidth = minOf(maxWidth * .27f, (144.dp * scale + 12.dp) * previewCount)
        val previews = List(previewCount) { (index + it + 1) % manga.size }
        val decode = with(density) { (height.roundToPx().coerceAtLeast(1) + 127) / 128 * 128 }
        if (rotating) {
            val next = (index + warmOffset) % manga.size
            // A visible preview already owns the original download and signals
            // readiness. Its decoded thumbnail also bridges the full-size request.
            // Never race that transfer with an invisible second painter.
            if (readyCovers[coverKeys[next]] != true && previews.none { coverKeys[it] == coverKeys[next] })
                key(coverKeys[next]) {
                    rememberFeaturedArtwork(manga[next], repository, decode, decode, onColor = {},
                        onReady = { markReady(coverKeys[next]) })
                }
        }
        Column(Modifier.fillMaxWidth().semantics {
                paneTitle = "精选推荐"
                if (manga.isNotEmpty()) stateDescription = "推荐 ${index + 1} / ${manga.size}"
            }.onGloballyPositioned { coordinates ->
                inViewport = coordinates.size.height > 0 &&
                    coordinates.boundsInWindow().height >= coordinates.size.height * .5f
            }.hoverable(interaction, enabled = visible)
            .onFocusChanged { focused = it.hasFocus }
            .onPreviewKeyEvent { event ->
                if (!visible || event.type != KeyEventType.KeyDown || event.isAltPressed ||
                    event.isCtrlPressed || event.isMetaPressed) false
                else when (event.key) {
                    Key.DirectionLeft -> move(if (rtl) 1 else -1)
                    Key.DirectionRight -> move(if (rtl) -1 else 1)
                    else -> false
                }
            }.focusGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("精选推荐", modifier = Modifier.weight(1f).semantics { heading() },
                    style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (manga.size > 1) {
                    Text("${index + 1} / ${manga.size}", color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = mangaMetricValueStyle(12.sp, 16.sp), modifier = Modifier.padding(end = 6.dp))
                    if (canPause) {
                        val action = if (paused) "继续自动轮换" else "暂停自动轮换"
                        MotionIconButton(onClick = { paused = !paused }, enabled = visible,
                            modifier = Modifier.size(44.dp), tooltip = action) {
                            Icon(if (paused) Icons.Outlined.PlayArrow else Icons.Outlined.Pause, action, Modifier.size(17.dp))
                        }
                    }
                    MotionIconButton(onClick = { move(-1) }, enabled = visible,
                        modifier = Modifier.size(44.dp), tooltip = "上一部推荐") {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, "上一部推荐", Modifier.size(18.dp))
                    }
                    MotionIconButton(onClick = { move(1) }, enabled = visible,
                        modifier = Modifier.size(44.dp), tooltip = "下一部推荐") {
                        Icon(Icons.AutoMirrored.Outlined.ArrowForward, "下一部推荐", Modifier.size(18.dp))
                    }
                }
            }
            if (lead == null) {
                if (loading) Box(Modifier.fillMaxWidth().height(height), contentAlignment = Alignment.Center) {
                    QuietLoading("正在加载推荐")
                }
            } else {
                val spotlight: @Composable (Modifier) -> Unit = { bounds ->
                    val gesture = if (manga.size < 2 || touchExploration) Modifier else Modifier.pointerInput(visible, rtl) {
                        if (!visible) return@pointerInput
                        var distance = 0f
                        try {
                            detectHorizontalDragGestures(
                                onDragStart = { distance = 0f; dragging = true },
                                onDragCancel = { dragging = false },
                                onDragEnd = {
                                    dragging = false
                                    if (abs(distance) >= 32.dp.toPx())
                                        latestMove(if ((distance < 0f) != rtl) 1 else -1)
                                },
                            ) { change, amount -> change.consume(); distance += amount }
                        } finally { dragging = false }
                    }
                    MotionTabContent(lead, modifier = bounds.then(gesture), contentKey = Manga::id,
                        order = { item -> manga.indexOfFirst { it.id == item.id } }, soft = true) { entry ->
                        val enabled = visible && !dragging && entry.id == lead.id
                        val key = mangaCoverIdentity(entry, repository).cacheKey
                        DesktopBrowseActions(desktopActions?.invoke(entry).orEmpty(), enabled) {
                            DesktopFeaturedSpread(entry, repository, enabled, showSource, short, decode,
                                onReady = { markReady(key) }, onOpen = onOpen, onRatings = onRatings)
                        }
                    }
                }
                val preview: @Composable (Int, Boolean) -> Unit = { page, portrait ->
                    val entry = manga[page]
                    val cacheKey = coverKeys[page]
                    DesktopFeaturedPreview(entry, repository, visible, showSource, portrait, onOpen, desktopActions,
                        onReady = { markReady(cacheKey) })
                }
                if (split) Row(Modifier.fillMaxWidth().height(height),
                    horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    spotlight(Modifier.weight(1f).fillMaxHeight())
                    if (short) Column(Modifier.width(railWidth).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        previews.forEach { page -> key(manga[page].id) {
                            Box(Modifier.weight(1f).fillMaxWidth()) { preview(page, false) }
                        } }
                    } else Row(Modifier.width(railWidth).fillMaxHeight(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        previews.forEach { page -> key(manga[page].id) {
                            Box(Modifier.weight(1f).fillMaxHeight()) { preview(page, true) }
                        } }
                    }
                } else {
                    spotlight(Modifier.fillMaxWidth().height(height))
                    if (previews.isNotEmpty()) Row(Modifier.fillMaxWidth()
                        .height(64.dp + 26.dp * (scale - 1f)), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        previews.forEach { page -> key(manga[page].id) {
                            Box(Modifier.weight(1f).fillMaxHeight()) { preview(page, false) }
                        } }
                    }
                }
            }
        }
    }
}

@Composable
private fun DesktopFeaturedSpread(
    manga: Manga, repository: MangaRepository, enabled: Boolean, showSource: Boolean, short: Boolean,
    decode: Int, onReady: () -> Unit, onOpen: (Manga) -> Unit, onRatings: ((Manga) -> Unit)?,
) {
    val colors = MaterialTheme.colorScheme
    val density = LocalDensity.current
    val scale = density.fontScale.coerceAtLeast(1f)
    val motion = LocalMotionEnabled.current
    val access = LocalGlassAccessibilitySettings.current
    val solid = access.increaseContrast || access.reduceTransparency
    val host = LocalMangaCoverTransition.current
    val interaction = remember(manga.id) { MutableInteractionSource() }
    var swatch by remember(manga.coverUrl) { mutableStateOf(FeaturedCoverColors.get(manga.coverUrl)) }
    val paper = colors.surface
    val pigment by animateColorAsState(swatch ?: colors.primary,
        if (motion) tween(MangaMotion.Enter, easing = MangaMotion.EnterEasing) else snap(), label = "featured-paper")
    val field = lerp(paper, pigment, if (paper.luminance() > .5f) .19f else .24f)
    val artwork = rememberFeaturedArtwork(manga, repository, decode, decode, onColor = { swatch = it }, onReady = onReady)
    val blur = remember { HazeBlurStyle { blurRadius(32.dp); backgroundColor(Color.Transparent) } }
    val placement = "discovery-featured"
    BoxWithConstraints(Modifier.fillMaxSize().clip(RoundedCornerShape(16.dp))
        .background(if (solid) paper else field).browseIntentWarmup(manga, repository, interaction, enabled)
        .clickable(interactionSource = interaction, indication = null, role = Role.Button, enabled = enabled,
            onClickLabel = "查看作品详情") {
            host?.select?.invoke(MangaCoverKey(manga.id, placement))
            onOpen(manga)
        }.motionPress(interaction, enabled = enabled, pressedScale = .993f)) {
        val artWidth = minOf(maxWidth * .57f, (maxWidth - 124.dp * scale).coerceAtLeast(maxWidth * .34f))
        val copyWidth = maxWidth - artWidth
        val compact = copyWidth < 260.dp * scale || short
        val inset = if (copyWidth < 156.dp * scale) 10.dp else if (compact) 16.dp else 24.dp
        val titleSize = when {
            compact -> 22.sp
            copyWidth < 330.dp * scale -> 28.sp
            copyWidth < 465.dp * scale -> 34.sp
            else -> 38.sp
        }
        val byline = remember(manga.authors, manga.status) {
            (manga.authors.filter(String::isNotBlank).distinct().take(2) +
                listOf(manga.status).filter(String::isNotBlank)).joinToString(" · ")
        }
        val summary = manga.description.trim().takeUnless { it.equals(manga.title.trim(), ignoreCase = true) }.orEmpty()
        val cardHeight = maxHeight
        val padY = if (short) 8.dp else 16.dp
        val titleStyle = browseTitleStyle(titleSize, (titleSize.value * 1.19f).sp, FontWeight.Bold)
        val creditGap = if (compact) 4.dp else 8.dp
        val bylineHeight = if (byline.isEmpty()) 0.dp else 20.dp * scale + creditGap
        val sourceHeight = if (showSource) 18.dp * scale + 3.dp else 0.dp
        val copyHeight = cardHeight - padY * 2 - 28.dp * scale - bylineHeight - sourceHeight
        val leading = with(density) { titleStyle.lineHeight.toDp() }
        val titleLines = (copyHeight / leading).toInt().coerceIn(1, if (compact) 2 else 3)
        val descriptionLines = if (compact || summary.isBlank()) 0 else {
            val measurer = rememberTextMeasurer()
            val textWidth = with(density) { (copyWidth - inset * 2).roundToPx().coerceAtLeast(1) }
            val titleHeight = remember(manga.title, titleStyle, titleLines, textWidth, measurer) {
                measurer.measure(manga.title, titleStyle, maxLines = titleLines,
                    constraints = Constraints(maxWidth = textWidth)).size.height
            }
            ((copyHeight - with(density) { titleHeight.toDp() } - 9.dp) / (20.dp * scale)).toInt().coerceIn(0, 3)
        }

        if (!solid && artwork.ready) {
            // The background and full jacket use the same already decoded source painter.
            Image(artwork.painter, null,
                Modifier.align(Alignment.CenterEnd).width(minOf(maxWidth, artWidth * 1.4f)).fillMaxHeight()
                    .graphicsLayer { alpha = .72f }
                    .then(if (MangaHazeRuntime.isLowRamDevice) Modifier else Modifier.hazeBlur(input = HazeInput.Content, style = blur)),
                contentScale = ContentScale.Crop)
        }
        if (!solid) Box(Modifier.matchParentSize().drawWithCache {
            val stop = (copyWidth.toPx() / size.width.coerceAtLeast(1f)).coerceIn(0f, .85f)
            val right = Offset(size.width, 0f)
            val rtl = layoutDirection == LayoutDirection.Rtl
            val gradient = Brush.linearGradient(
                0f to paper, (stop * .72f) to paper, stop to paper.copy(alpha = .91f),
                .88f to field.copy(alpha = .20f), 1f to field.copy(alpha = .38f),
                start = if (rtl) right else Offset.Zero, end = if (rtl) Offset.Zero else right,
            )
            onDrawBehind { drawRect(gradient) }
        })
        Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).fillMaxHeight().padding(horizontal = inset, vertical = padY)) {
                Column(Modifier.fillMaxWidth().weight(1f), verticalArrangement = Arrangement.Center) {
                    Text(manga.title, Modifier.semantics { heading() }, style = titleStyle, color = colors.onSurface,
                        maxLines = titleLines, overflow = TextOverflow.Ellipsis)
                    if (byline.isNotBlank()) Text(byline, Modifier.padding(top = creditGap),
                        color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (showSource) MangaBrowseSource(manga, Modifier.padding(top = 3.dp), foreground = colors.onSurfaceVariant)
                    if (descriptionLines > 0)
                        Text(summary, Modifier.widthIn(max = 460.dp).padding(top = 9.dp),
                            style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant,
                            maxLines = descriptionLines, overflow = TextOverflow.Ellipsis)
                }
                Row(Modifier.fillMaxWidth().heightIn(min = 28.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("查看详情", style = MaterialTheme.typography.labelLarge, color = colors.primary,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Icon(Icons.AutoMirrored.Outlined.ArrowForward, null, Modifier.size(16.dp), tint = colors.primary)
                    if (!showSource && !compact) {
                        Spacer(Modifier.width(10.dp))
                        MangaMetricBadges(manga, Modifier.weight(1f), foreground = colors.onSurfaceVariant,
                            compact = true, maxScores = 1, plain = true,
                            onExpand = onRatings?.takeIf { enabled }?.let { { it(manga) } })
                    }
                }
            }
            Box(Modifier.width(artWidth).fillMaxHeight(), contentAlignment = Alignment.Center) {
                val intrinsic = artwork.painter.intrinsicSize
                val ratio = if (intrinsic.isSpecified && intrinsic.width.isFinite() && intrinsic.height.isFinite() &&
                    intrinsic.height > 0f) (intrinsic.width / intrinsic.height).coerceIn(.45f, 1.5f) else 2f / 3f
                val posterHeight = (cardHeight - if (short) 12.dp else 20.dp).coerceAtLeast(1.dp)
                val w = minOf((artWidth - if (compact) 12.dp else 28.dp).coerceAtLeast(1.dp), posterHeight * ratio)
                Box(Modifier.size(w, w / ratio).mangaSharedCover(manga.id, placement)
                    .mangaCoverCard(9.dp, shadowRadius = 12.dp).background(colors.surfaceVariant),
                    contentAlignment = Alignment.Center) {
                    if (!artwork.ready) Icon(Icons.AutoMirrored.Outlined.MenuBook, null, Modifier.size(26.dp),
                        tint = colors.onSurfaceVariant)
                    Image(artwork.painter, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                }
            }
        }
    }
}

@Composable
private fun DesktopFeaturedPreview(
    manga: Manga, repository: MangaRepository, enabled: Boolean, showSource: Boolean, portrait: Boolean,
    onOpen: (Manga) -> Unit,
    desktopActions: ((Manga) -> List<DesktopMenuAction>)?,
    onReady: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val host = LocalMangaCoverTransition.current
    val interaction = remember(manga.id) { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val focused by interaction.collectIsFocusedAsState()
    val note = if (showSource) manga.sourceName.ifBlank { dev.mangaflow.data.sourceDisplayName(manga.sourceId) }
        else manga.authors.firstOrNull { it.isNotBlank() } ?: manga.latestChapter.ifBlank { manga.status }
    val placement = "discovery-featured-preview"
    DesktopBrowseActions(desktopActions?.invoke(manga).orEmpty(), enabled) {
        val target = Modifier.fillMaxSize().clip(RoundedCornerShape(8.dp))
            .background(if (hovered || focused) colors.onSurface.copy(alpha = .045f) else Color.Transparent)
            .browseIntentWarmup(manga, repository, interaction, enabled)
            .clickable(interactionSource = interaction, indication = null, enabled = enabled, role = Role.Button,
                onClickLabel = "查看作品详情") {
                host?.select?.invoke(MangaCoverKey(manga.id, placement))
                onOpen(manga)
            }.motionPress(interaction, enabled = enabled, pressedScale = .986f)
        val cover: @Composable (Modifier) -> Unit = { bounds ->
            MangaCover(manga, repository, bounds.mangaSharedCover(manga.id, placement)
                .mangaCoverCard(6.dp, shadowRadius = 3.dp), scale = ContentScale.Fit, onReady = onReady)
        }
        val caption: @Composable () -> Unit = {
            Text(manga.title, color = colors.onSurface, style = browseTitleStyle(15.sp, 20.sp),
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (note.isNotBlank()) Text(note, style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (portrait) Column(target.padding(vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp)) {
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.BottomStart) {
                val width = minOf(maxWidth, maxHeight * (2f / 3f))
                cover(Modifier.size(width, width * 1.5f))
            }
            Column(Modifier.fillMaxWidth().heightIn(min = 58.dp * LocalDensity.current.fontScale),
                verticalArrangement = Arrangement.spacedBy(2.dp)) { caption() }
        } else Row(target.padding(start = 3.dp, end = 18.dp, top = 4.dp, bottom = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            cover(Modifier.heightIn(max = 76.dp).fillMaxHeight().aspectRatio(2f / 3f))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) { caption() }
        }
    }
}

internal data class FeaturedArtwork(
    val painter: Painter,
    val ready: Boolean,
    val hasPreview: Boolean = false,
    val immediateArrival: Boolean = false,
)

private val emptyArtwork = ColorPainter(Color.Transparent)

/** Text, selection ink and cached jackets update immediately. Only the larger decode waits
 * for a rapidly changing selection to settle. The first visible work starts immediately. */
@Composable
internal fun allowSelectedArtwork(workId: String, visible: Boolean): Boolean {
    var admitted by remember { mutableStateOf(workId.takeIf { visible }) }
    LaunchedEffect(workId, visible) {
        if (visible && admitted != workId) {
            if (admitted != null) delay(MangaMotion.Quick.toLong())
            admitted = workId
        }
    }
    return visible && admitted == workId
}

@Composable
internal fun rememberArtworkArrival(art: FeaturedArtwork?, visible: Boolean): State<Float> {
    val motion = LocalMotionEnabled.current
    val arrival = remember { Animatable(0f) }
    LaunchedEffect(art?.ready, art?.immediateArrival, visible, motion) {
        when {
            art?.ready != true -> arrival.snapTo(0f)
            !motion || !visible || art.immediateArrival -> arrival.snapTo(1f)
            else -> arrival.animateTo(1f, tween(MangaMotion.Content, easing = MangaMotion.EnterEasing))
        }
    }
    return if (art?.ready == true && motion && visible && !art.immediateArrival) arrival.asState()
        else rememberUpdatedState(1f)
}

@Composable
internal fun rememberFeaturedArtwork(
    manga: Manga, repository: MangaRepository, imageWidthPx: Int, imageHeightPx: Int,
    onColor: (Color) -> Unit, onReady: () -> Unit,
    sourceIdentity: MangaCoverIdentity? = null,
    animateDecode: Boolean = true,
    paletteKey: String = manga.coverUrl,
    requestEnabled: Boolean = true,
): FeaturedArtwork {
    val context = LocalContext.current
    val motion = LocalMotionEnabled.current && animateDecode
    val identity = sourceIdentity ?: mangaCoverIdentity(manga, repository)
    if (identity.url.isBlank()) return FeaturedArtwork(emptyArtwork, ready = false)
    var decoded by remember(manga.id, identity) { mutableStateOf<Image?>(null) }
    var deliveredPainter by remember(manga.id, identity) { mutableStateOf<Painter?>(null) }
    var previewShown by remember(manga.id, identity) { mutableStateOf(false) }
    var immediateArrival by remember(manga.id, identity) { mutableStateOf(false) }
    val latestOnColor by rememberUpdatedState(onColor)
    val latestOnReady by rememberUpdatedState(onReady)
    LaunchedEffect(paletteKey, decoded) {
        decoded?.let { bitmap ->
            FeaturedCoverColors.get(paletteKey)?.let { latestOnColor(it); return@LaunchedEffect }
            withContext(Dispatchers.Default) { FeaturedCoverColors.extract(paletteKey, bitmap) }
                ?.let { latestOnColor(it) }
        }
    }
    // Read the exact routed owner synchronously for the first composition of a new work.
    // Both entries are already-decoded images. A thumbnail is presentation only, and cannot
    // satisfy a higher resolution request or supply the title/action of the previous book.
    val cached = if (animateDecode || decoded != null) null else remember(context, identity) {
        val platformContext = imagePlatformContext(context)
        val cache = SingletonImageLoader.get(platformContext).memoryCache
        val value = cache?.get(MemoryCache.Key("featured-cover:" + identity.cacheKey))
            ?: cache?.get(MemoryCache.Key("manga-cover:" + identity.cacheKey))
        value?.image?.asPainter(platformContext)
    }
    if (!requestEnabled && !animateDecode && decoded == null)
        return FeaturedArtwork(cached ?: emptyArtwork, ready = false, hasPreview = cached != null)
    val request = remember(context, manga.id, manga.coverUrl, manga.sourceUrl, repository, identity, imageWidthPx, imageHeightPx, motion) {
        ImageRequest.Builder(imagePlatformContext(context)).data(identity.url)
            .sourceNetwork(dev.mangaflow.data.SourceKeys.decodeManga(manga.id).sourceId).softwareBitmap()
            .size(imageWidthPx, imageHeightPx)
            .memoryCacheKey("featured-cover:" + identity.cacheKey)
            .placeholderMemoryCacheKey("manga-cover:" + identity.cacheKey)
            .diskCacheKey(identity.cacheKey)
            .httpHeaders(NetworkHeaders.Builder().apply {
                identity.headers.forEach { (name, value) -> set(name, value) }
            }.build()).crossfade(if (motion) MangaMotion.Quick else 0).build()
    }
    // The peek and fitted poster share one bounded Coil decode and the original request headers.
    val painter = rememberAsyncImagePainter(request, contentScale = ContentScale.Fit, onSuccess = {
        if (!animateDecode) {
            if (deliveredPainter == null) immediateArrival = cached != null || previewShown || it.result.dataSource == DataSource.MEMORY_CACHE
            deliveredPainter = it.painter
        }
        decoded = it.result.image
        latestOnReady()
    })
    if (animateDecode) return FeaturedArtwork(painter, decoded != null)
    val imageState by painter.state.collectAsState()
    val preview = cached != null || imageState.painter != null
    SideEffect { if (!previewShown && decoded == null && preview) previewShown = true }
    // Keep the delivered jacket during same-identity resize. A cache placeholder can bridge
    // the first decode, but belongs to this exact routed artwork and never to the previous work.
    return FeaturedArtwork(deliveredPainter ?: imageState.painter ?: cached ?: painter, decoded != null,
        hasPreview = preview, immediateArrival = immediateArrival)
}

private fun featuredCaptionHeight(cardHeight: Dp, titleLines: Int, fontScale: Float): Dp =
    (10f + (23f * titleLines + 22f) * fontScale).dp.coerceAtMost((cardHeight - 36.dp).coerceAtLeast(0.dp))

/** The five compositions follow usable constraints, not a hardware model or orientation setting. */
private enum class DiscoverStageShape { PhonePortrait, PhoneLandscape, TabletPortrait, TabletLandscape, Desktop }

/** A bounded artwork header leaves the catalogue in the same vertical scroll. */
@Composable
internal fun DiscoverArtworkStage(
    works: List<Manga>,
    selected: Manga?,
    repository: MangaRepository,
    window: MangaWindowSize,
    gridInset: Dp,
    chromeClearance: Dp,
    active: Boolean,
    visible: Boolean,
    onSelect: (String) -> Unit,
    onOpen: (Manga) -> Unit,
    onRatings: ((Manga) -> Unit)?,
    desktopActions: (Manga) -> List<DesktopMenuAction>,
    embedded: Boolean = false,
    showSource: Boolean = false,
    scene: State<Float>? = null,
) = DiscoverReadingArtwork(works, selected, repository, window, gridInset, chromeClearance,
    active, visible, onSelect, onOpen, onRatings, desktopActions, null, null, embedded, showSource, scene)

/** Extension of the same presentation for an exact local chapter, never a title-based guess. */
@Composable
internal fun DiscoverReadingArtwork(
    works: List<Manga>, selected: Manga?, repository: MangaRepository,
    window: MangaWindowSize, gridInset: Dp, chromeClearance: Dp,
    active: Boolean, visible: Boolean, onSelect: (String) -> Unit, onOpen: (Manga) -> Unit,
    onRatings: ((Manga) -> Unit)?, desktopActions: (Manga) -> List<DesktopMenuAction>,
    progress: ReadingProgress?, onContinue: ((ReadingProgress) -> Unit)?,
    embedded: Boolean = false, showSource: Boolean = false, scene: State<Float>? = null,
) {
    val colors = MaterialTheme.colorScheme
    val motion = LocalMotionEnabled.current
    val access = LocalPlatformAccessibilityPreferences.current
    val desktop = platformKind == PlatformKind.DESKTOP
    val editorial = desktop
    val availableWidth = (window.width - gridInset * 2).coerceAtLeast(1.dp)
    val readingHeight = (window.height - chromeClearance).coerceAtLeast(1.dp)
    val editorialColumns = availableWidth >= 190.dp + 264.dp * window.fontScale.coerceAtLeast(1f)
    val editorialPosterHeight = if (editorialColumns) (readingHeight * if (embedded) .38f else .45f)
        .coerceIn(182.dp, if (embedded) 306.dp else 374.dp)
        else minOf(190.dp, availableWidth * .52f)
    val landscape = window.width > window.height * 1.12f
    val shape = when {
        desktop && window.width >= 1000.dp && window.height >= 480.dp -> DiscoverStageShape.Desktop
        landscape && window.width >= 650.dp && window.height >= 520.dp -> DiscoverStageShape.TabletLandscape
        landscape && window.width >= 470.dp -> DiscoverStageShape.PhoneLandscape
        window.width >= 600.dp -> DiscoverStageShape.TabletPortrait
        else -> DiscoverStageShape.PhonePortrait
    }
    val short = shape == DiscoverStageShape.PhoneLandscape
    val stacked = shape == DiscoverStageShape.PhonePortrait || shape == DiscoverStageShape.TabletPortrait ||
        window.width - gridInset * 2 < 390.dp * window.fontScale
    val desiredHeight = if (embedded) when {
        short -> (window.height * .64f).coerceIn(218.dp, 292.dp)
        stacked -> (window.height * .50f).coerceIn(290.dp, 404.dp)
        else -> (window.height * .50f).coerceIn(298.dp, 448.dp)
    } else when (shape) {
        DiscoverStageShape.PhonePortrait -> (window.height * .76f).coerceIn(390.dp, 630.dp)
        DiscoverStageShape.PhoneLandscape -> (window.height * .88f).coerceIn(244.dp, 408.dp)
        DiscoverStageShape.TabletPortrait -> (window.height * .67f).coerceIn(510.dp, 780.dp)
        DiscoverStageShape.TabletLandscape -> (window.height * .77f).coerceIn(410.dp, 650.dp)
        DiscoverStageShape.Desktop -> (window.height * .67f).coerceIn(400.dp, 610.dp)
    }
    val posterStripHeight = (when (shape) {
        DiscoverStageShape.PhoneLandscape -> 62.dp
        DiscoverStageShape.PhonePortrait -> 86.dp
        DiscoverStageShape.TabletPortrait, DiscoverStageShape.TabletLandscape -> 104.dp
        DiscoverStageShape.Desktop -> 97.dp
    }).let { if (embedded) it.coerceAtMost(80.dp) else it }
    // Height inside a lazy grid must be finite; reserve actual chrome and enough caption room
    // for enlarged type. A short viewport may scroll rather than clip the title and action.
    val captionRoom = when {
        stacked -> 185.dp
        short -> 132.dp
        else -> 108.dp
    }
    val sourceRoom = if (showSource) 25.dp else 0.dp
    val stageHeight = if (editorial) chromeClearance + editorialPosterHeight + 48.dp
        else maxOf(desiredHeight, chromeClearance + posterStripHeight + (captionRoom + sourceRoom) * window.fontScale)
    if (selected == null) {
        if (editorial && editorialColumns) {
            val loadingInk = colors.onSurface.copy(alpha = .09f)
            Row(Modifier.fillMaxWidth().height(stageHeight).padding(top = chromeClearance + 20.dp),
                horizontalArrangement = Arrangement.spacedBy(36.dp), verticalAlignment = Alignment.CenterVertically) {
                Spacer(Modifier.size(editorialPosterHeight * (2f / 3f), editorialPosterHeight)
                    .background(loadingInk, RoundedCornerShape(8.dp)).clearAndSetSemantics {})
                QuietLoading("正在加载推荐")
            }
        } else Box(Modifier.fillMaxWidth().height(stageHeight).padding(top = chromeClearance),
            contentAlignment = Alignment.Center) {
            QuietLoading("正在加载推荐")
        }
        return
    }

    val density = LocalDensity.current
    val artworkWidth = with(density) {
        coverDecodeSize(if (editorial) minOf(availableWidth, editorialPosterHeight) else window.width, 1f).width
    }
        .coerceAtMost(if (MangaHazeRuntime.isLowRamDevice) 1024 else 1600)
    val artworkHeight = with(density) { coverDecodeSize(stageHeight, 1f).height }
        .coerceAtMost(if (MangaHazeRuntime.isLowRamDevice) 896 else 1200)
    val coverTransition = LocalMangaCoverTransition.current
    val placement = "discovery-featured"
    val visibleAction = active && visible
    val openWork: (Manga) -> Unit = { work ->
        if (visibleAction && works.any { it.id == work.id && it.sourceId == work.sourceId }) {
            coverTransition?.select?.invoke(if (work.id == selected.id) MangaCoverKey(work.id, placement) else null)
            onOpen(work)
        }
    }
    val reading = progress?.takeIf { !embedded && onContinue != null && it.chapterId.isNotBlank() &&
        it.manga.id == selected.id && it.manga.sourceId == selected.sourceId }
    val primaryAction: () -> Unit = {
        if (visibleAction) {
            if (reading != null && onContinue != null) {
                coverTransition?.select?.invoke(null)
                onContinue(reading)
            } else openWork(selected)
        }
    }
    val artworkIdentity = mangaCoverIdentity(selected, repository)
    var color by remember(selected.id, artworkIdentity) {
        mutableStateOf(FeaturedCoverColors.get(selected.coverUrl))
    }
    val requestArtwork = allowSelectedArtwork(selected.id, visible)
    val (decoded, artworkArrival) = key(selected.id, artworkIdentity) {
        val current = rememberFeaturedArtwork(selected, repository, artworkWidth, artworkHeight,
            onColor = { color = it }, onReady = {}, sourceIdentity = artworkIdentity, animateDecode = false,
            requestEnabled = requestArtwork)
        current to rememberArtworkArrival(current, visible)
    }
    val pigment by animateColorAsState(
        color ?: colors.surfaceVariant,
        if (motion) tween(MangaMotion.Enter, easing = MangaMotion.EnterEasing) else snap(),
        label = "discover-scene-pigment",
    )
    val paper = colors.surface
    val sharedGlass = dev.mangaflow.ui.glass.LocalDesktopLiveGlass.current &&
        !access.increaseContrast && !access.reduceTransparency
    val field = lerp(paper, pigment, if (sharedGlass) .15f else if (paper.luminance() > .5f) .32f else .43f)
    val stageGround = if (editorial) null else if (sharedGlass) Brush.verticalGradient(
        0f to Color.Transparent, .34f to field.copy(alpha = .075f),
        .70f to field.copy(alpha = .045f), 1f to Color.Transparent,
    ) else Brush.verticalGradient(0f to paper, .22f to field, .78f to field, 1f to paper)
    val intrinsic = decoded.painter.intrinsicSize
    val ratio = if (decoded.ready && intrinsic.isSpecified &&
        intrinsic.width.isFinite() && intrinsic.height.isFinite() && intrinsic.height > 0f)
        intrinsic.width / intrinsic.height else 0f
    // Manga supplies only a cover, not an invented banner asset or crop focus. A genuine
    // similarly shaped image can fill the scene; unfamiliar artwork keeps its full bounds.
    val compositionRatio = window.width / stageHeight
    val fullScene = !editorial && !stacked && ratio >= 1.45f && ratio / compositionRatio in .85f..1.18f &&
        !access.increaseContrast && !access.reduceTransparency
    val sceneInk = Color(0xFFFDFBF7)
    // Composite a small, consistently dark surface only under ink. Even a white
    // patch of artwork behind it stays readable; the surrounding scene is untouched.
    val sceneShade = lerp(Color(0xFF12151B), pigment, .08f).copy(alpha = .88f)
    val showMeta = !short && window.fontScale <= 1.35f
    val titleSize = when (shape) {
        DiscoverStageShape.PhoneLandscape -> 24.sp
        DiscoverStageShape.PhonePortrait -> 30.sp
        DiscoverStageShape.TabletPortrait, DiscoverStageShape.TabletLandscape -> 38.sp
        DiscoverStageShape.Desktop -> 43.sp
    }
    val titleStyle = browseTitleStyle(titleSize, (titleSize.value * 1.15f).sp)
    val chapter = reading?.phoneResumeLocation() ?: selected.latestChapter.trim()
    val supporting = selected.authors.firstOrNull(String::isNotBlank).orEmpty()
    val titleBlock: @Composable (Modifier) -> Unit = { modifier ->
        Column(modifier, verticalArrangement = Arrangement.spacedBy(when {
            short -> 5.dp
            desktop -> 13.dp
            else -> 8.dp
        })) {
            Column(Modifier.sceneArrival(scene, 1).then(if (fullScene) Modifier
                .background(sceneShade, RoundedCornerShape(8.dp))
                .padding(horizontal = 10.dp, vertical = 6.dp) else Modifier),
                verticalArrangement = Arrangement.spacedBy(if (short || desktop) 5.dp else 8.dp)) {
                Text(selected.title, Modifier.semantics { heading() },
                    color = if (fullScene) sceneInk else colors.onSurface,
                    style = titleStyle, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (showSource) MangaBrowseSource(selected,
                    foreground = if (fullScene) sceneInk.copy(alpha = .84f) else colors.onSurfaceVariant)
                if (showMeta && (supporting.isNotEmpty() || chapter.isNotEmpty())) {
                    Text(listOf(supporting, chapter).filter(String::isNotBlank).joinToString(" · "),
                        color = if (fullScene) sceneInk.copy(alpha = .84f) else colors.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Row(Modifier.fillMaxWidth().sceneArrival(scene, 2), horizontalArrangement = Arrangement.spacedBy(3.dp),
                verticalAlignment = Alignment.CenterVertically) {
                MotionButton(onClick = primaryAction, enabled = visibleAction,
                    modifier = Modifier.weight(1f, fill = false),
                    colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                        containerColor = if (fullScene) sceneInk else colors.onSurface,
                        contentColor = if (fullScene) Color(0xFF181B21) else colors.surface),
                    contentPadding = PaddingValues(horizontal = 15.dp, vertical = 8.dp)) {
                    Text(if (reading == null) "查看详情" else "继续阅读", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (reading != null) dev.mangaflow.ui.motion.MotionTextButton(
                    onClick = { openWork(selected) }, enabled = visibleAction) { Text("详情") }
                if (onRatings != null) MotionIconButton(onClick = { onRatings(selected) },
                    enabled = visibleAction, modifier = Modifier.size(48.dp)) {
                    Box(if (fullScene) Modifier.size(30.dp).background(sceneShade, RoundedCornerShape(15.dp))
                        else Modifier, contentAlignment = Alignment.Center) {
                        Icon(Icons.Outlined.StarOutline, "各站评分",
                            tint = if (fullScene) sceneInk else colors.onSurfaceVariant)
                    }
                }
            }
        }
    }
    val artwork: @Composable (Modifier) -> Unit = { modifier ->
        if ((decoded.ready || decoded.hasPreview) && !fullScene) {
            Image(decoded.painter, null, modifier.mangaSharedCover(selected.id, placement)
                .graphicsLayer { alpha = if (motion) artworkArrival.value else 1f },
                contentScale = ContentScale.Fit)
        } else if (!fullScene) {
            Box(modifier, contentAlignment = Alignment.Center) {
                Icon(Icons.AutoMirrored.Outlined.MenuBook, null, Modifier.size(26.dp),
                    tint = colors.onSurfaceVariant.copy(alpha = .45f))
            }
        }
    }

    Box(Modifier.fillMaxWidth().then(if (editorial) Modifier.heightIn(min = stageHeight) else Modifier.height(stageHeight))) {
        // Outside the editorial layout, only the background bleeds into the grid gutters.
        if (stageGround != null) Box(Modifier.matchParentSize().layout { measurable, bounds ->
            val bleed = gridInset.roundToPx()
            val child = measurable.measure(Constraints.fixed(bounds.maxWidth + bleed * 2, bounds.maxHeight))
            layout(bounds.maxWidth, bounds.maxHeight) { child.place(-bleed, 0) }
        }.clipToBounds().background(stageGround)) {
            if (fullScene) {
                Image(decoded.painter, null, Modifier.fillMaxSize().mangaSharedCover(selected.id, placement)
                    .graphicsLayer { alpha = if (motion) artworkArrival.value else 1f },
                    contentScale = ContentScale.Crop)
            }
        }
        if (editorial) {
            DesktopEditorialSpread(
                works, selected, repository, decoded, artworkArrival, placement,
                ratio.takeIf { it > 0f } ?: (2f / 3f), editorialPosterHeight, chromeClearance,
                editorialColumns, visibleAction, onSelect, openWork, onRatings, desktopActions,
                reading, primaryAction, compactHeight = readingHeight < 570.dp, pigment = pigment, scene = scene,
            )
        } else Column(Modifier.fillMaxSize().padding(top = chromeClearance),
            verticalArrangement = Arrangement.spacedBy(if (short) 6.dp else 12.dp)) {
            if (stacked) {
                artwork(Modifier.weight(1f).fillMaxWidth())
                titleBlock(Modifier.fillMaxWidth())
            } else {
                Row(Modifier.weight(1f).fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(if (short) 12.dp else 22.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    titleBlock(Modifier.weight(if (fullScene) .42f else .41f).widthIn(max = 465.dp))
                    if (fullScene) Spacer(Modifier.weight(.58f))
                    else artwork(Modifier.weight(.59f).fillMaxHeight())
                }
            }
            DiscoverArtworkStrip(works, selected.id, repository, posterStripHeight, visibleAction,
                onSelect, openWork, desktopActions, onArtwork = fullScene, scene = scene)
        }
    }
}


@Composable
private fun DesktopEditorialSpread(
    works: List<Manga>,
    selected: Manga,
    repository: MangaRepository,
    artwork: FeaturedArtwork,
    artworkArrival: State<Float>,
    placement: String,
    coverRatio: Float,
    posterHeight: Dp,
    chromeClearance: Dp,
    sideBySide: Boolean,
    active: Boolean,
    onSelect: (String) -> Unit,
    onOpen: (Manga) -> Unit,
    onRatings: ((Manga) -> Unit)?,
    desktopActions: (Manga) -> List<DesktopMenuAction>,
    reading: ReadingProgress?, primaryAction: () -> Unit, compactHeight: Boolean, pigment: Color, scene: State<Float>?,
) {
    val colors = MaterialTheme.colorScheme
    val accessibility = LocalPlatformAccessibilityPreferences.current
    val contrast = accessibility.increaseContrast
    val accent = colors.primary
    val actionInk = colors.onPrimary
    val muted = if (contrast) colors.onSurface else colors.onSurfaceVariant
    val jacketRatio = coverRatio.coerceAtLeast(.15f)
    val titleReady = selected.title.trim()
    val synopsis = selected.description.trim().takeUnless { it.equals(titleReady, ignoreCase = true) }.orEmpty()
    val summary = synopsis.ifBlank { selected.tags.filter(String::isNotBlank).take(3).joinToString(" · ") }
    val authors = selected.authors.asSequence().map(String::trim).filter(String::isNotBlank).distinct().take(2).joinToString("、")
    val chapter = reading?.phoneResumeLocation() ?: selected.latestChapter.trim()
    val jacket: @Composable (Dp) -> Unit = { limit ->
        val interaction = remember(selected.id) { MutableInteractionSource() }
        val width = minOf(limit, posterHeight * jacketRatio)
        // The jacket remains fitted inside a stable frame. A wide cover arriving late
        // cannot move the title, action or index under the pointer.
        Box(Modifier.size(limit, posterHeight).sceneArrival(scene, 0, 8.dp).drawWithCache {
            val tint = lerp(colors.surface, pigment, .17f)
            val field = Brush.radialGradient(listOf(tint, tint.copy(alpha = 0f)),
                radius = size.maxDimension.coerceAtLeast(1f) * .7f)
            onDrawBehind { if (!contrast && !accessibility.reduceTransparency) drawRect(field) }
        }, contentAlignment = Alignment.Center) {
        Box(Modifier.size(width, width / jacketRatio)
            .mangaSharedCover(selected.id, placement).mangaCoverCard(10.dp, shadowRadius = 10.dp)
            .background(colors.surfaceVariant)
            .browseIntentWarmup(selected, repository, interaction, active)
            .clickable(interactionSource = interaction, indication = null, role = Role.Button, enabled = active,
                onClickLabel = "查看作品详情") { onOpen(selected) }
            .motionPress(interaction, enabled = active, pressedScale = .989f)
            .semantics { contentDescription = titleReady },
            contentAlignment = Alignment.Center) {
            if (artwork.ready || artwork.hasPreview)
                Image(artwork.painter, null, Modifier.fillMaxSize().graphicsLayer { alpha = artworkArrival.value },
                    contentScale = ContentScale.Fit)
            else Icon(Icons.AutoMirrored.Outlined.MenuBook, null, Modifier.size(26.dp), tint = muted)
        }
        }
    }
    val copy: @Composable (Modifier, Boolean, Boolean) -> Unit = { bounds, compact, showStrip ->
        val titleSize = when {
            compactHeight -> 27.sp
            compact -> 31.sp
            else -> 42.sp
        }
        Column(bounds, verticalArrangement = Arrangement.spacedBy(if (compactHeight) 6.dp else 10.dp)) {
            Row(Modifier.fillMaxWidth().sceneArrival(scene, 0, 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically) {
                MangaBrowseSource(selected, Modifier.weight(1f, fill = false), foreground = muted)
                if (works.size > 1) Text(mangaNumberText("${works.indexOfFirst { it.id == selected.id } + 1} / ${works.size}"),
                    style = mangaMetricValueStyle(12.sp, 16.sp), color = muted)
            }
            Text(titleReady, Modifier.fillMaxWidth().sceneArrival(scene, 1).semantics { heading() },
                style = browseTitleStyle(titleSize, (titleSize.value * 1.12f).sp, FontWeight.Bold)
                    .copy(letterSpacing = (-1f).sp),
                color = colors.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (authors.isNotBlank() || chapter.isNotBlank()) {
                val caption = (if (reading != null) listOf(chapter, authors) else listOf(authors, chapter))
                    .filter(String::isNotBlank).joinToString(" · ")
                Text(mangaNumberText(caption), Modifier.sceneArrival(scene, 1), style = MaterialTheme.typography.bodyMedium, color = muted,
                    maxLines = if (compactHeight) 1 else 2, overflow = TextOverflow.Ellipsis)
            }
            detailReadingFraction(reading)?.let { fraction ->
                Box(Modifier.widthIn(max = 260.dp).fillMaxWidth().sceneArrival(scene, 1).height(3.dp).clip(RoundedCornerShape(2.dp))
                    .background(colors.onSurface.copy(alpha = if (contrast) .26f else .10f))) {
                    Box(Modifier.fillMaxWidth(fraction).fillMaxHeight().background(colors.primary))
                }
            }
            if (!compactHeight && summary.isNotBlank())
                Text(summary, Modifier.widthIn(max = 440.dp).sceneArrival(scene, 1), style = MaterialTheme.typography.bodyMedium,
                    color = muted, maxLines = if (compact) 2 else 3, overflow = TextOverflow.Ellipsis)
            Row(Modifier.sceneArrival(scene, 2), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val primaryContact = remember { MutableInteractionSource() }
                key(selected.id, selected.sourceId, reading) {
                MotionButton(onClick = primaryAction, enabled = active,
                    interactionSource = primaryContact,
                    modifier = Modifier.weight(1f, fill = false).heightIn(min = 44.dp),
                    colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = accent, contentColor = actionInk),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)) {
                    Text(if (reading != null) "继续阅读" else "查看作品", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (!compact) Icon(Icons.AutoMirrored.Outlined.ArrowForward, null, Modifier.padding(start = 8.dp)
                        .size(15.dp).desktopGlyphMotion(primaryContact, active, GlyphMotion.Forward))
                }
                if (reading != null) dev.mangaflow.ui.motion.MotionTextButton(
                    onClick = { onOpen(selected) }, enabled = active) { Text("详情") }
                }
                if (onRatings != null) MotionIconButton(onClick = { onRatings(selected) }, enabled = active,
                    modifier = Modifier.size(44.dp), tooltip = "各站评分") {
                    Icon(Icons.Outlined.StarOutline, "各站评分", tint = muted)
                }
            }
            if (showStrip && works.size > 1)
                DiscoverArtworkStrip(works, selected.id, repository, if (compact) 65.dp else 70.dp,
                    active, onSelect, onOpen, desktopActions, onArtwork = false, scene = scene)
        }
    }

    BoxWithConstraints(Modifier.fillMaxWidth().padding(top = chromeClearance + if (compactHeight) 8.dp else 18.dp,
        bottom = if (compactHeight) 10.dp else 18.dp)) {
        val availableWidth = maxWidth
        val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val compact = availableWidth < 680.dp * fontScale || compactHeight
        val showIndex = sideBySide && !compactHeight && availableWidth >= 920.dp * fontScale && works.size > 1
        if (sideBySide) {
            val wash = if (contrast || accessibility.reduceTransparency) colors.surface
                else lerp(colors.surface, pigment, .12f)
            Row(Modifier.fillMaxWidth().background(
                Brush.horizontalGradient(listOf(wash, colors.surface, colors.surface)), RoundedCornerShape(24.dp))
                .padding(vertical = if (compact) 8.dp else 16.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(if (compact) 23.dp else 36.dp)) {
                jacket(minOf(286.dp, posterHeight * .79f, availableWidth * .34f))
                copy(Modifier.weight(1f).widthIn(max = 550.dp), compact, !showIndex)
                if (showIndex) EditorialWorkIndex(works, selected.id, repository, active, onSelect, onOpen,
                    Modifier.width((availableWidth * .245f).coerceIn(220.dp, 300.dp)).align(Alignment.CenterVertically)
                        .sceneArrival(scene, 3, 10.dp))
            }
        } else Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            jacket(minOf(200.dp, availableWidth * .72f))
            copy(Modifier.fillMaxWidth(), true, true)
        }
    }
}

@Composable
private fun EditorialWorkIndex(
    works: List<Manga>,
    selectedId: String,
    repository: MangaRepository,
    active: Boolean,
    onSelect: (String) -> Unit,
    onOpen: (Manga) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val input = LocalInputModeManager.current
    val feedback = rememberFeelFeedback()
    Column(modifier.focusGroup().padding(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text("精选作品", Modifier.padding(start = 10.dp, bottom = 7.dp).semantics { heading() },
            color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
        works.forEach { work ->
            key(work.id) {
                val chosen = work.id == selectedId
                val interaction = remember { MutableInteractionSource() }
                val hover = interaction.collectIsHoveredAsState()
                val lift = animateFloatAsState(if (active && hover.value && LocalMotionEnabled.current) 1f else 0f,
                    if (LocalMotionEnabled.current) tween(155, easing = MangaMotion.EnterEasing) else snap(),
                    label = "index-jacket")
                var armed by remember(active, chosen) { mutableStateOf<Key?>(null) }
                val choose = {
                    if (active && !chosen) {
                        feedback.perform(FeelEvent.Selection)
                        onSelect(work.id)
                    }
                }
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    .catalogueRowFeedback(interaction, chosen)
                    .onFocusChanged {
                        if (!it.isFocused) armed = null
                        else if (input.inputMode == InputMode.Keyboard) choose()
                    }
                    .onPreviewKeyEvent { event ->
                        val confirm = event.key == Key.Enter || event.key == Key.NumPadEnter ||
                            event.key == Key.DirectionCenter || event.key == Key.ButtonA
                        if (!active || !chosen || !confirm || event.isAltPressed || event.isCtrlPressed ||
                            event.isMetaPressed || event.isShiftPressed) {
                            armed = null
                            return@onPreviewKeyEvent false
                        }
                        if (event.type == KeyEventType.KeyDown) armed = event.key
                        else if (event.type == KeyEventType.KeyUp && armed == event.key) {
                            armed = null
                            onOpen(work)
                        }
                        true
                    }
                    .selectable(selected = chosen, enabled = active, role = Role.Tab,
                        interactionSource = interaction, indication = null, onClick = choose)
                    .motionPress(interaction, enabled = active, pressedScale = .99f)
                    .padding(horizontal = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    MangaCover(work, repository, Modifier.size(28.dp, 40.dp).graphicsLayer {
                        translationY = -2.dp.toPx() * lift.value
                        rotationZ = -3f * lift.value
                        scaleX = 1f + .055f * lift.value
                        scaleY = scaleX
                    }.clip(RoundedCornerShape(4.dp)),
                        scale = ContentScale.Fit)
                    Text(work.title, Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (chosen) colors.onSurface else colors.onSurfaceVariant,
                        fontWeight = if (chosen) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/** A bounded horizontal strip can live inside the vertical catalogue without a second vertical scroller. */
@Composable
internal fun DiscoverArtworkStrip(
    works: List<Manga>,
    selectedId: String,
    repository: MangaRepository,
    height: Dp,
    active: Boolean,
    onSelect: (String) -> Unit,
    onOpen: (Manga) -> Unit,
    desktopActions: (Manga) -> List<DesktopMenuAction>,
    onArtwork: Boolean,
    gap: Dp? = null,
    scene: State<Float>? = null,
) {
    val input = LocalInputModeManager.current
    val colors = MaterialTheme.colorScheme
    val desktop = platformKind == PlatformKind.DESKTOP
    val contrast = LocalPlatformAccessibilityPreferences.current.increaseContrast
    val state = rememberLazyListState()
    val motion = LocalMotionEnabled.current
    val feedback = rememberFeelFeedback()
    var heldConfirm by remember(active) { mutableStateOf<Key?>(null) }
    var focusedTileId by remember { mutableStateOf<String?>(null) }
    // A touch may also move focus before the parent publishes its selected ID.
    // Both paths share one immediate receipt; placement and resize emit nothing.
    var intendedSelection by remember(selectedId) { mutableStateOf(selectedId) }
    val selectWork: (String) -> Unit = { id ->
        if (active && id != intendedSelection) {
            intendedSelection = id
            onSelect(id)
            feedback.perform(FeelEvent.Selection)
        }
    }
    val keyOrder = remember(works) { works.map(Manga::id) }
    LaunchedEffect(selectedId, keyOrder, gap) {
        val index = keyOrder.indexOf(selectedId)
        val info = state.layoutInfo
        if (index >= 0 && info.visibleItemsInfo.none {
                it.key == selectedId && (gap == null ||
                    (it.offset >= info.viewportStartOffset && it.offset + it.size <= info.viewportEndOffset))
            }) {
            if (motion && info.visibleItemsInfo.isNotEmpty()) state.animateScrollToItem(index)
            else state.scrollToItem(index)
        }
    }
    LazyRow(
        modifier = Modifier.fillMaxWidth().height(height + 3.dp).sceneArrival(scene, 3, 10.dp)
            .onFocusChanged { if (!it.hasFocus) heldConfirm = null }
            .onPreviewKeyEvent { event ->
                // A release can reach a secondary tile action after focus has moved.
                if (event.type == KeyEventType.KeyUp && heldConfirm == event.key &&
                    (focusedTileId == null || event.isAltPressed || event.isCtrlPressed ||
                        event.isMetaPressed || event.isShiftPressed)) {
                    heldConfirm = null
                }
                false
            }.focusGroup(),
        state = state,
        userScrollEnabled = active,
        horizontalArrangement = if (gap != null) Arrangement.spacedBy(gap, Alignment.CenterHorizontally)
            else Arrangement.spacedBy(if (desktop) 11.dp else 9.dp),
        contentPadding = PaddingValues(bottom = 5.dp),
    ) {
        items(works, key = Manga::id) { work ->
            val chosen = selectedId == work.id
            val interaction = remember { MutableInteractionSource() }
            val hovered by interaction.collectIsHoveredAsState()
            val emphasis = animateFloatAsState(
                if (!contrast && !chosen && !hovered) .80f else 1f,
                if (motion) tween(MangaMotion.Quick, easing = MangaMotion.EnterEasing) else snap(),
                label = "cover-strip-emphasis",
            )
            Box(Modifier.width((height * (2f / 3f)).coerceAtLeast(48.dp))) {
                DesktopBrowseActions(if (active) desktopActions(work) else emptyList(), active) {
                    var focused by remember { mutableStateOf(false) }
                    var armed by remember(active) { mutableStateOf<Key?>(null) }
                    val keyboard = Modifier
                        .onFocusChanged {
                            focused = it.isFocused
                            if (focused) {
                                focusedTileId = work.id
                                if (input.inputMode == InputMode.Keyboard) selectWork(work.id)
                            } else {
                                if (focusedTileId == work.id) focusedTileId = null
                                armed = null
                            }
                        }
                        .onPreviewKeyEvent { event ->
                            if (!active || !focused || event.isAltPressed || event.isCtrlPressed ||
                                event.isMetaPressed || event.isShiftPressed) {
                                armed = null
                                return@onPreviewKeyEvent false
                            }
                            when (event.key) {
                                Key.Enter, Key.NumPadEnter, Key.DirectionCenter, Key.ButtonA -> {
                                    if (event.type == KeyEventType.KeyDown && heldConfirm == null) {
                                        heldConfirm = event.key
                                        armed = event.key
                                    } else if (event.type == KeyEventType.KeyUp && heldConfirm == event.key) {
                                        heldConfirm = null
                                        if (armed == event.key) onOpen(work)
                                        armed = null
                                    }
                                    true
                                }
                                else -> false
                            }
                        }
                    Box(Modifier.fillMaxWidth().height(height).then(keyboard)
                        .selectable(selected = chosen, enabled = active, interactionSource = interaction, indication = null,
                            role = Role.Button, onClick = { selectWork(work.id) })
                        .motionPress(interaction, enabled = active)
                        .semantics { contentDescription = work.title }) {
                        val artwork = Modifier.fillMaxSize().padding(bottom = 6.dp)
                            .clip(RoundedCornerShape(if (desktop) 7.dp else 5.dp))
                            .graphicsLayer { alpha = emphasis.value }
                        MangaCover(work, repository, artwork, scale = ContentScale.Fit)
                        if (chosen) Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth(.75f)
                            .height(if (onArtwork || contrast) 4.dp else 3.dp)
                            .background(if (onArtwork) Color(0xFF161923) else if (contrast) colors.onSurface
                                else colors.primary, RoundedCornerShape(2.dp)),
                            contentAlignment = Alignment.Center) {
                            if (onArtwork) Box(Modifier.width(20.dp).height(2.dp)
                                .background(Color.White, RoundedCornerShape(1.dp)))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FeaturedManga(
    manga: Manga,
    repository: MangaRepository,
    captionHeight: Dp,
    titleLines: Int,
    inlineInformation: Boolean,
    imageWidthPx: Int,
    imageHeightPx: Int,
    color: State<Color>,
    atmosphere: State<Color>,
    onColor: (Color) -> Unit,
    onReady: () -> Unit,
    modifier: Modifier,
    emphasis: () -> Float,
    settled: Boolean,
    scrolling: Boolean,
    offset: () -> Float,
    onPreview: () -> Unit,
    enabled: Boolean,
    onOpen: (Manga) -> Unit,
    onRatings: ((Manga) -> Unit)?,
    showSource: Boolean,
) {
    val motion = LocalMotionEnabled.current
    val pageDirection = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1f else 1f
    val interaction = remember(manga.id) { MutableInteractionSource() }
    val transition = LocalMangaCoverTransition.current
    val accessibility = LocalGlassAccessibilitySettings.current
    val solidCaption = accessibility.reduceTransparency || accessibility.increaseContrast
    val artwork = rememberFeaturedArtwork(manga, repository, imageWidthPx, imageHeightPx, onColor, onReady)
    val painter = artwork.painter
    val currentEmphasis by rememberUpdatedState(emphasis)
    val travelingPoster = remember {
        object : ContentScale {
            override fun computeScaleFactor(srcSize: Size, dstSize: Size): ScaleFactor {
                if (srcSize.width <= 0f || srcSize.height <= 0f) return ScaleFactor(1f, 1f)
                val crop = ContentScale.Crop.computeScaleFactor(srcSize, dstSize).scaleX
                val fit = ContentScale.Fit.computeScaleFactor(srcSize, dstSize).scaleX
                val fraction = ((currentEmphasis() - .45f) / .55f).coerceIn(0f, 1f)
                val eased = fraction * fraction * (3f - 2f * fraction)
                val scale = crop + (fit - crop) * eased
                return ScaleFactor(scale, scale)
            }
        }
    }
    val theme = MaterialTheme.colorScheme
    val paper = lerp(theme.background, theme.surface, .65f)
    val ink = theme.onSurface
    val secondaryInk = if (accessibility.increaseContrast) ink else lerp(ink, paper, .23f)
    val lightPaper = paper.luminance() > .5f
    val information = {
        val t = ((emphasis() - .16f) / .56f).coerceIn(0f, 1f)
        t * t * (3f - 2f * t)
    }
    val acceptsTap = enabled && !scrolling
    Box(modifier.browseIntentWarmup(manga, repository, interaction, acceptsTap && settled)
        .clickable(interactionSource = interaction, indication = null, role = Role.Button, enabled = acceptsTap,
        onClickLabel = if (settled) "查看详情" else "选中这部推荐") {
            if (!settled) onPreview() else {
                transition?.select?.invoke(MangaCoverKey(manga.id, "discovery-featured"))
                onOpen(manga)
            }
        }.semantics(mergeDescendants = true) { contentDescription = manga.title }
        .motionPress(interaction, enabled = acceptsTap, pressedScale = .985f)) {
        BoxWithConstraints(Modifier.matchParentSize()) {
            val density = LocalDensity.current
            val fontScale = density.fontScale.coerceAtLeast(1f)
            val intrinsic = painter.intrinsicSize
            val aspect = if (intrinsic != Size.Unspecified && intrinsic.width.isFinite() && intrinsic.height.isFinite() &&
                intrinsic.width > 0f && intrinsic.height > 0f)
                intrinsic.width / intrinsic.height else 2f / 3f
            val pictureHeight = (maxHeight - if (inlineInformation) 12.dp else captionHeight + 8.dp).coerceAtLeast(1.dp)
            val pictureRoom = if (inlineInformation)
                minOf(maxWidth * .53f, (maxWidth - 30.dp - 102.dp * fontScale).coerceAtLeast(1.dp))
                else (maxWidth - 12.dp).coerceAtLeast(1.dp)
            val posterWidth = minOf(pictureRoom, pictureHeight * aspect)
            val posterHeight = posterWidth / aspect
            val posterLeft = if (inlineInformation) 6.dp + (pictureRoom - posterWidth) / 2f
                else (maxWidth - posterWidth) / 2f
            val posterTop = 6.dp + (pictureHeight - posterHeight) / 2f
            // Keep the text column stationary while the real aspect becomes known.
            val infoLeft = if (inlineInformation) 6.dp + pictureRoom + 11.dp else 12.dp
            val infoTop = if (inlineInformation) 6.dp else maxHeight - captionHeight
            val infoWidth = (maxWidth - infoLeft - 12.dp).coerceAtLeast(1.dp)
            val infoHeight = if (inlineInformation) maxHeight - 12.dp else captionHeight
            Box(Modifier.matchParentSize().drawWithCache {
                val rtl = layoutDirection == LayoutDirection.Rtl
                val right = Offset(size.width, 0f)
                val start = if (inlineInformation && rtl) right else Offset.Zero
                val end = if (!inlineInformation) Offset(0f, size.height) else if (rtl) Offset.Zero else right
                val ground = Brush.linearGradient(listOf(paper.copy(alpha = .56f), paper.copy(alpha = .95f)), start, end)
                val pigment = lerp(color.value, atmosphere.value, .12f)
                val seam = (6.dp + pictureRoom).toPx().coerceIn(0f, size.width)
                val center = if (inlineInformation)
                    Offset(if (rtl) size.width - seam else seam, size.height * .54f)
                else Offset(size.width * .5f, infoTop.toPx())
                val radius = (size.width * if (inlineInformation) .52f else .72f).coerceAtLeast(1f)
                val reachY = size.height * if (inlineInformation) .94f else .34f
                val glow = Brush.radialGradient(0f to pigment.copy(alpha = if (lightPaper) .42f else .31f),
                    .48f to pigment.copy(alpha = if (lightPaper) .20f else .13f),
                    1f to pigment.copy(alpha = 0f), center = center, radius = radius)
                onDrawBehind {
                    if (solidCaption || size.width <= 0f || size.height <= 0f) drawRect(paper) else {
                        drawRect(ground)
                        scale(1f, reachY / radius, center) { drawCircle(glow, radius, center) }
                    }
                }
            })
            // A single artwork window grows from a cropped edge preview to the complete poster.
            // Only this child remeasures as the finger moves. The decode and the caption stay fixed.
            Box(Modifier.matchParentSize().layout { measurable, bounds ->
                val weight = emphasis()
                val fit = if (motion) weight * (2f - weight) else if (settled) 1f else 0f
                val width = (bounds.maxWidth + (posterWidth.toPx() - bounds.maxWidth) * fit)
                    .roundToInt().coerceIn(0, bounds.maxWidth)
                val height = (bounds.maxHeight + (posterHeight.toPx() - bounds.maxHeight) * fit)
                    .roundToInt().coerceIn(0, bounds.maxHeight)
                val frame = measurable.measure(Constraints.fixed(width, height))
                layout(bounds.maxWidth, bounds.maxHeight) {
                    val shift = if (motion) offset() * 4.dp.toPx() * fit else 0f
                    val x = (posterLeft.toPx() * fit + shift).roundToInt().coerceIn(0, bounds.maxWidth - width)
                    val y = (posterTop.toPx() * fit).roundToInt().coerceIn(0, bounds.maxHeight - height)
                    frame.placeRelative(x, y)
                }
            }.mangaSharedCover(manga.id, "discovery-featured").clip(RoundedCornerShape(16.dp)),
                contentAlignment = Alignment.Center) {
                if (!artwork.ready) Icon(Icons.AutoMirrored.Outlined.MenuBook, null,
                    tint = ink.copy(alpha = .22f), modifier = Modifier.size(28.dp))
                Image(painter, contentDescription = null, modifier = Modifier.matchParentSize(),
                    contentScale = if (motion) travelingPoster else if (settled) ContentScale.Fit else ContentScale.Crop)
            }
            val titleSize = when {
                !inlineInformation -> 18.sp
                infoWidth >= 148.dp * fontScale -> 25.sp
                infoWidth >= 108.dp * fontScale -> 22.sp
                else -> 19.sp
            }
            val lineHeight = if (inlineInformation) (titleSize.value * 1.25f).sp else 23.sp
            val captionInset = if (inlineInformation) 8.dp else 4.dp
            val author = remember(manga.authors) {
                manga.authors.filter(String::isNotBlank).distinct().joinToString("、")
            }
            val showAuthor = inlineInformation && !showSource && author.isNotEmpty() &&
                infoWidth >= 102.dp * fontScale && infoHeight >= 155.dp * fontScale
            val footerRoom = 22.dp * fontScale + 2.dp
            val authorRoom = if (showAuthor) 4.dp + 17.dp * fontScale else 0.dp
            val titleRoom = (infoHeight - captionInset * 2 - footerRoom - authorRoom).coerceAtLeast(0.dp)
            val lines = (titleRoom / with(density) { lineHeight.toDp() }).toInt()
                .coerceIn(1, if (inlineInformation) 3 else titleLines)
            Box(Modifier.matchParentSize().drawWithCache {
                // When the poster travels under the copy, feather the page under its ink.
                // The resting spread already has a clean text column.
                val edge = if (inlineInformation) infoLeft.toPx() else infoTop.toPx()
                val before = edge - 18.dp.toPx()
                val after = edge + 7.dp.toPx()
                fun point(distance: Float): Offset = when {
                    !inlineInformation -> Offset(0f, distance)
                    layoutDirection == LayoutDirection.Rtl -> Offset(size.width - distance, 0f)
                    else -> Offset(distance, 0f)
                }
                val protection = Brush.linearGradient(listOf(paper.copy(alpha = 0f), paper), point(before), point(after))
                onDrawBehind {
                    val overlap = ((1f - emphasis()) * 4f).coerceIn(0f, 1f)
                    val amount = overlap * information()
                    if (amount > 0f) drawRect(protection, alpha = amount)
                }
            }) {
                Column(Modifier.offset(infoLeft, infoTop).size(infoWidth, infoHeight).graphicsLayer {
                    alpha = information()
                    translationX = if (motion) pageDirection * offset() * 9.dp.toPx() else 0f
                    translationY = if (motion) (1f - information()) * 3.dp.toPx() else 0f
                }.padding(vertical = captionInset)) {
                    if (inlineInformation) Spacer(Modifier.weight(.38f))
                    Text(manga.title, fontFamily = mangaFontFamily(MangaFontScene.WORK_TITLE), modifier = Modifier.clearAndSetSemantics { }, color = ink,
                        style = MaterialTheme.typography.titleMedium.copy(lineBreak = LineBreak.Heading),
                        fontSize = titleSize, lineHeight = lineHeight,
                        letterSpacing = (-.20f).sp, fontWeight = FontWeight.SemiBold,
                        maxLines = lines, overflow = TextOverflow.Ellipsis)
                    if (showAuthor) {
                        Spacer(Modifier.height(4.dp))
                        Text(author, color = secondaryInk, style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Normal, lineHeight = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (inlineInformation) Spacer(Modifier.weight(.62f)) else Spacer(Modifier.height(2.dp))
                    if (showSource) MangaBrowseSource(manga, foreground = secondaryInk)
                    else MangaMetricBadges(manga, Modifier.fillMaxWidth(), foreground = secondaryInk, compact = true, plain = true,
                        onExpand = if (acceptsTap && settled && onRatings != null) ({ onRatings(manga) }) else null)
                }
            }
        }
    }
}

/** Color values only: no bitmap copies, full-size readback, per-frame sampling or disk records. */
internal object FeaturedCoverColors {
    private val cache = kotlinx.coroutines.flow.MutableStateFlow<Map<String, Color>>(emptyMap())
    fun get(url: String): Color? = cache.value[url]

    private class Swatch {
        var weight = 0f
            private set
        private var red = 0f
        private var green = 0f
        private var blue = 0f

        fun add(r: Float, g: Float, b: Float, amount: Float) {
            red += r * amount
            green += g * amount
            blue += b * amount
            weight += amount
        }

        fun color() = Color(red / weight, green / weight, blue / weight)
    }

    fun extract(url: String, bitmap: Image): Color? {
        get(url)?.let { return it }
        return runCatching {
            if (bitmap.width <= 0 || bitmap.height <= 0) return null
            val fullCover = Swatch()
            val hues = Array(12) { Swatch() }
            // Adjacent hue buckets share a sample so reds straddling the hue seam stay together.
            // A monochrome cover or a tiny coloured logo retains the overall paper tone.
            repeat(20) { row -> repeat(20) { column ->
                val x = ((column + .5f) * bitmap.width / 20f).toInt().coerceIn(0, bitmap.width - 1)
                val y = ((row + .5f) * bitmap.height / 20f).toInt().coerceIn(0, bitmap.height - 1)
                val pixel = imagePixelAt(bitmap, x, y) ?: return null
                val r = ((pixel shr 16) and 255) / 255f
                val g = ((pixel shr 8) and 255) / 255f
                val b = (pixel and 255) / 255f
                val alpha = (pixel ushr 24) / 255f
                fullCover.add(r, g, b, alpha)
                val peak = maxOf(r, g, b)
                val chroma = peak - minOf(r, g, b)
                if (chroma >= .10f) {
                    val sector = when (peak) {
                        r -> (g - b) / chroma
                        g -> (b - r) / chroma + 2f
                        else -> (r - g) / chroma + 4f
                    }
                    val position = ((sector + 6f) % 6f) * 2f
                    val index = position.toInt()
                    val fraction = position - index
                    val weight = alpha * (.35f + .65f * chroma)
                    hues[index].add(r, g, b, weight * (1f - fraction))
                    hues[(index + 1) % hues.size].add(r, g, b, weight * fraction)
                }
            } }
            if (fullCover.weight <= 0f) return null
            val strongest = hues.maxBy { it.weight }
            val swatch = if (strongest.weight >= fullCover.weight * .065f) strongest else fullCover
            swatch.color().also { color ->
                cache.update { old ->
                    (old + (url to color)).let { if (it.size <= 96) it else it.entries.drop(it.size - 96).associate { e -> e.toPair() } }
                }
            }
        }.getOrNull()
    }
}
