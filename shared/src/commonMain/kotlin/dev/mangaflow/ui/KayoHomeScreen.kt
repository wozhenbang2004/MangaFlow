package dev.mangaflow.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.rememberAsyncImagePainter
import coil3.request.ImageRequest
import dev.mangaflow.data.MangaRepository
import dev.mangaflow.ui.glass.MangaHazeRuntime
import dev.mangaflow.ui.motion.FeelEvent
import dev.mangaflow.ui.motion.LocalDesktopKeyboardFocus
import dev.mangaflow.ui.motion.LocalMotionEnabled
import dev.mangaflow.ui.motion.LocalPlatformAccessibilityPreferences
import dev.mangaflow.ui.motion.MangaMotion
import dev.mangaflow.ui.motion.MotionButton
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.rememberFeelFeedback
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

private val HomeNight = Color(0xFF151920)
private val HomeTitle = Color(0xFFFDFBF8)
private val HomeSecondary = Color(0xFFD2CED4)
private val HomeSmallShade = Color(0xEA14171D)

private class KayoHomeFocusMemory {
    val controls = mutableMapOf<String, FocusRequester>()
    var record: (String) -> Unit = {}
}
private val LocalKayoHomeFocusMemory = compositionLocalOf<KayoHomeFocusMemory?> { null }

/** Associates existing clickable controls with one semantic identity; it adds no focus target. */
@Composable
internal fun kayoHomeFocusTarget(id: String): Modifier {
    val owner = LocalKayoHomeFocusMemory.current ?: return Modifier
    val input = LocalInputModeManager.current
    val desktopKeyboard = LocalDesktopKeyboardFocus.current
    val requester = remember(owner, id) { FocusRequester() }
    DisposableEffect(owner, id, requester) {
        owner.controls[id] = requester
        onDispose { if (owner.controls[id] === requester) owner.controls.remove(id) }
    }
    return Modifier.focusRequester(requester).onFocusChanged {
        if (it.isFocused && (desktopKeyboard?.value ?: (input.inputMode == InputMode.Keyboard))) owner.record(id)
    }
}

/**
 * Adapts the retained stage of GalgameStage and the bounded artwork layout of
 * AnimeFeaturedCarousel. The shell owns navigation; this shows one real work at a time.
 * Non-manga artwork must be a request from the owning module, not an unscoped URL.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun KayoHomeScreen(
    items: List<KayoHomeItem>,
    onOpen: (KayoHomeItem) -> Unit,
    modifier: Modifier = Modifier,
    mangaRepository: MangaRepository,
    artworkRequest: @Composable (KayoHomeItem) -> ImageRequest? = { null },
    moduleShortcuts: @Composable () -> Unit = {},
    loading: Boolean = false,
    moduleOverview: (@Composable () -> Unit)? = null,
    homeShelves: (@Composable () -> Unit)? = null,
    active: Boolean = true,
    returnRequest: Int = 0,
) {
    val entries = remember(items) { items.distinctBy(KayoHomeItem::key) }
    val keys = remember(entries) { entries.map(KayoHomeItem::key) }
    var manualKey by rememberSaveable { mutableStateOf<String?>(null) }
    val initialPage = keys.indexOf(manualKey).coerceAtLeast(0)
    val motion = LocalMotionEnabled.current
    val inputMode = LocalInputModeManager.current
    val desktopKeyboard = LocalDesktopKeyboardFocus.current
    val focusMemory = remember { KayoHomeFocusMemory() }
    var savedFocus by rememberSaveable { mutableStateOf<String?>(null) }
    var restoredRequest by rememberSaveable { mutableIntStateOf(0) }
    androidx.compose.runtime.SideEffect { focusMemory.record = { savedFocus = it } }
    LaunchedEffect(active, returnRequest) {
        if (!active || returnRequest == 0 || returnRequest == restoredRequest) return@LaunchedEffect
        withFrameNanos { }
        withFrameNanos { }
        // A canceled activation leaves this request eligible for the next active frame.
        restoredRequest = returnRequest
        val id = savedFocus ?: return@LaunchedEffect
        if (!(desktopKeyboard?.value ?: (inputMode.inputMode == InputMode.Keyboard))) return@LaunchedEffect
        val control = focusMemory.controls[id]
        val focused = control != null && runCatching { control.requestFocus() }.getOrDefault(false)
        if (!focused) focusMemory.controls["module:MANGA"]?.let { fallback ->
            runCatching { fallback.requestFocus() }
        }
    }
    val scope = rememberCoroutineScope()
    val feedback by rememberUpdatedState(rememberFeelFeedback())
    val pages = rememberPagerItems(entries, KayoHomeItem::key)
    val pager = rememberPagerState(initialPage = initialPage, pageCount = pages.pageCount)
    val currentKeys by rememberUpdatedState(keys)
    val currentEntries by rememberUpdatedState(entries)
    val latestOpen by rememberUpdatedState(onOpen)
    var manualSelectionRevision by remember { mutableIntStateOf(0) }
    var pendingButtonKey by remember { mutableStateOf<String?>(null) }
    var pendingButtonJob by remember { mutableStateOf<Job?>(null) }
    fun settledKey() = pager.layoutInfo.visiblePagesInfo
        .firstOrNull { it.index == pager.settledPage }?.key as? String
    LaunchedEffect(pager, keys) {
        manualSelectionRevision++
        pendingButtonJob?.cancel()
        pendingButtonJob = null
        pendingButtonKey = null
        // Only an explicit user choice owns selection. Passive updates leave the
        // host's newest real record as the initial work, and never activate one.
        val index = keys.indexOf(manualKey).coerceAtLeast(0)
        if (keys.isNotEmpty() && pager.currentPage != index) pager.scrollToPage(index)
    }
    LaunchedEffect(pager) {
        var start: DragInteraction.Start? = null
        var startKey: String? = null
        var dragKeys = emptyList<String>()
        var dragRevision = 0
        pager.interactionSource.interactions.collectLatest { drag ->
            when (drag) {
                is DragInteraction.Start -> {
                    start = drag
                    startKey = settledKey() ?: currentKeys.getOrNull(pager.settledPage)
                    dragKeys = currentKeys
                    dragRevision = ++manualSelectionRevision
                    pendingButtonJob?.cancel()
                    pendingButtonJob = null
                    pendingButtonKey = null
                }
                is DragInteraction.Cancel -> if (start === drag.start) start = null
                is DragInteraction.Stop -> {
                    if (start !== drag.start) return@collectLatest
                    start = null
                    withFrameNanos { }
                    snapshotFlow {
                        !pager.isScrollInProgress || manualSelectionRevision != dragRevision || dragKeys != currentKeys
                    }.first { it }
                    // A newer button action or catalogue change is not this drag's selection.
                    if (manualSelectionRevision != dragRevision || dragKeys != currentKeys) return@collectLatest
                    val landed = settledKey()?.takeIf { it in currentKeys } ?: return@collectLatest
                    manualKey = landed
                    if (startKey != null && landed != startKey) feedback.perform(FeelEvent.Selection)
                }
                else -> Unit
            }
        }
    }
    fun buttonAnchor(workKeys: List<String>): Int {
        val target = pendingButtonKey?.let(workKeys::indexOf)?.takeIf { it >= 0 }
        return target ?: pager.settledPage.coerceIn(0, workKeys.lastIndex.coerceAtLeast(0))
    }
    fun selectRelative(step: Int) {
        if (!active) return
        val before = currentKeys
        val id = before.getOrNull(buttonAnchor(before) + step) ?: return
        val prior = settledKey() ?: before.getOrNull(pager.settledPage)
        if (id == prior && pendingButtonKey == null && !pager.isScrollInProgress) return
        val request = ++manualSelectionRevision
        pendingButtonJob?.cancel()
        pendingButtonKey = id
        pendingButtonJob = scope.launch {
            try {
                if (manualSelectionRevision != request) return@launch
                val target = currentKeys.indexOf(id)
                if (target < 0) return@launch
                // The previous Job has been canceled explicitly: the pager may
                // fast-return when a reversal happens before its first offset frame.
                if (motion) pager.animateScrollToPage(target) else pager.scrollToPage(target)
                if (manualSelectionRevision == request && before == currentKeys && settledKey() == id) {
                    manualKey = id
                    if (prior != null && prior != id) feedback.perform(FeelEvent.Selection)
                }
            } finally {
                if (manualSelectionRevision == request) {
                    pendingButtonKey = null
                    pendingButtonJob = null
                }
            }
        }
    }
    val paging: (@Composable () -> Unit)? = if (entries.size > 1) ({
        val page = pager.settledPage.coerceIn(entries.indices)
        val buttonPage = buttonAnchor(keys)
        KayoHomeFeedbackInk(HomeTitle) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                MotionIconButton(onClick = { selectRelative(-1) }, modifier = kayoHomeFocusTarget("pager:previous"),
                    enabled = active && buttonPage > 0, tooltip = "上一部作品") {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, "上一部作品", tint = HomeTitle)
                }
                Text("${page + 1} / ${entries.size}", color = HomeSecondary, style = MaterialTheme.typography.labelMedium)
                MotionIconButton(onClick = { selectRelative(1) }, modifier = kayoHomeFocusTarget("pager:next"),
                    enabled = active && buttonPage < entries.lastIndex, tooltip = "下一部作品") {
                    Icon(Icons.AutoMirrored.Outlined.ArrowForward, "下一部作品", tint = HomeTitle)
                }
            }
        }
    }) else null
    BoxWithConstraints(modifier.fillMaxSize().background(HomeNight).windowInsetsPadding(screenFitContentInsets())) {
        val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val shortViewport = maxHeight < 420.dp
        val landscape = maxWidth > maxHeight * 1.10f
        val split = moduleOverview != null && maxWidth >= (if (shortViewport) 676.dp else 820.dp) * fontScale &&
            landscape
        val compact = moduleOverview != null
        val side = if (maxWidth >= 900.dp) 36.dp else if (maxWidth >= 600.dp) 24.dp else 16.dp
        val stageHeight = when {
            entries.isEmpty() && compact -> 112.dp * fontScale
            entries.isEmpty() -> (maxHeight * .70f).coerceAtLeast(140.dp * fontScale)
            // Pair short, wide windows without imposing a desktop stage height.
            split && shortViewport -> (maxHeight * .78f).coerceIn(196.dp, 318.dp)
            split -> (maxHeight * .58f).coerceIn(268.dp, 510.dp)
            compact && shortViewport -> maxOf((maxHeight * .62f).coerceIn(194.dp, 250.dp), 225.dp * fontScale)
            compact -> maxOf((maxHeight * .43f).coerceIn(254.dp, 370.dp), 228.dp * fontScale)
            else -> maxOf(maxHeight - 98.dp, 240.dp * fontScale)
        }
        val stage: @Composable (Modifier) -> Unit = { area ->
            Column(area, horizontalAlignment = Alignment.CenterHorizontally) {
                if (entries.isEmpty()) {
                    KayoHomeEmpty(loading, showInstruction = !compact, modifier = Modifier.fillMaxWidth().height(stageHeight))
                } else {
                    HorizontalPager(pager,
                        key = pages.pageKey,
                        modifier = Modifier.fillMaxWidth().height(stageHeight),
                        userScrollEnabled = active && entries.size > 1,
                        flingBehavior = if (motion) PagerDefaults.flingBehavior(pager)
                            else PagerDefaults.flingBehavior(pager, snapAnimationSpec = snap()),
                    ) { index ->
                        val item = pages.itemAt(index, entries) ?: return@HorizontalPager
                        KayoHomeWork(item, mangaRepository, artworkRequest, compact, landscape,
                            active = active && pendingButtonKey == null && pager.settledPage == index && !pager.isScrollInProgress,
                            onOpen = { currentEntries.firstOrNull { it.key == item.key }?.let(latestOpen) })
                    }
                }
                paging?.invoke()
            }
        }

        // Exactly one vertical scroll owner for stage, five modules and the two shelves.
        // The horizontal pager always has an explicit finite height under this Column.
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Column(Modifier.widthIn(max = 1340.dp).fillMaxWidth()) {
                CompositionLocalProvider(LocalContentColor provides HomeTitle, LocalKayoHomeFocusMemory provides focusMemory) {
                    if (split) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = side, vertical = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(if (shortViewport) 18.dp else 28.dp),
                            verticalAlignment = Alignment.Top) {
                            stage(Modifier.weight(1.55f))
                            Box(Modifier.weight(1f).padding(top = 4.dp)) {
                                KayoHomeFeedbackInk(HomeTitle) { moduleOverview?.invoke() }
                            }
                        }
                    } else {
                        stage(Modifier.fillMaxWidth())
                        Box(Modifier.fillMaxWidth().padding(horizontal = side, vertical = 8.dp)) {
                            KayoHomeFeedbackInk(HomeTitle) {
                                if (moduleOverview != null) moduleOverview() else moduleShortcuts()
                            }
                        }
                    }
                    if (homeShelves != null) Box(Modifier.fillMaxWidth().padding(horizontal = side, vertical = 14.dp)) {
                        KayoHomeFeedbackInk(HomeTitle, content = homeShelves)
                    }
                }
            }
        }
    }
}

/** Shared Motion draws contact and focus from onSurface, not the inherited label color. */
@Composable
private fun KayoHomeFeedbackInk(ink: Color, content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = MaterialTheme.colorScheme.copy(onSurface = ink), content = content)
}

@Composable
private fun KayoHomeEmpty(loading: Boolean, showInstruction: Boolean, modifier: Modifier) {
    Box(modifier, contentAlignment = Alignment.Center) {
        Column(Modifier.widthIn(max = 340.dp).padding(horizontal = 20.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (showInstruction) Icon(Icons.AutoMirrored.Outlined.MenuBook, null, Modifier.size(26.dp), tint = HomeSecondary)
            Text(if (loading) "正在读取最近进度" else "还没有可继续的作品", Modifier.semantics { heading() },
                color = HomeTitle, style = browseTitleStyle(24.sp, 29.sp), textAlign = TextAlign.Center)
            if (!loading && showInstruction) Text("从导航打开一个分区，开始看喜欢的作品。", color = HomeSecondary,
                textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun KayoHomeWork(
    item: KayoHomeItem,
    repository: MangaRepository,
    artworkRequest: @Composable (KayoHomeItem) -> ImageRequest?,
    compact: Boolean,
    landscape: Boolean,
    active: Boolean,
    onOpen: () -> Unit,
) {
    val motion = LocalMotionEnabled.current
    val access = LocalPlatformAccessibilityPreferences.current
    val sourceManga = item.manga?.takeIf { it.coverUrl.isNotBlank() }
    val routeRequest = if (item.manga == null && item.artworkUrl != null) artworkRequest(item) else null
    val window = LocalMangaWindow.current
    val density = LocalDensity.current
    val decodeWidth = with(density) { coverDecodeSize(window.width, 1f).width }
        .coerceAtMost(if (MangaHazeRuntime.isLowRamDevice) 1088 else 1600)
    val decodeHeight = with(density) { coverDecodeSize(window.height, 1f).height }
        .coerceAtMost(if (MangaHazeRuntime.isLowRamDevice) 896 else 1200)
    // Keep the caller's source route/headers/cache policy; only bound the home decode.
    val request = remember(routeRequest, decodeWidth, decodeHeight) {
        routeRequest?.newBuilder()?.size(decodeWidth, decodeHeight)?.build()
    }
    var ratio by remember(item.key, item.artworkUrl, request) { mutableStateOf(0f) }
    var failed by remember(item.key, item.artworkUrl, request) { mutableStateOf(false) }
    val externalPainter = if (request != null) key(item.key, item.artworkUrl, request) {
        rememberAsyncImagePainter(request, contentScale = ContentScale.Fit, onSuccess = { success ->
            val image = success.result.image
            ratio = if (image.width > 0 && image.height > 0) image.width.toFloat() / image.height else 0f
            failed = false
        }, onError = {
            ratio = 0f
            failed = true
        })
    } else null
    val showArtwork = sourceManga != null || externalPainter != null && !failed
    val coverTint = sourceManga?.coverUrl?.let(FeaturedCoverColors::get)
    val fieldColor = if (access.increaseContrast || access.reduceTransparency || coverTint == null) HomeNight
        else lerp(HomeNight, coverTint, .23f)
    val field by animateColorAsState(fieldColor,
        if (motion) tween(MangaMotion.Enter, easing = MangaMotion.EnterEasing) else snap(), label = "kayo-home-field")

    BoxWithConstraints(Modifier.fillMaxSize().background(field)) {
        val scale = density.fontScale.coerceAtLeast(1f)
        val short = maxHeight < 418.dp
        val wide = landscape && maxWidth >= (if (short) 350.dp else 510.dp) * scale
        val horizontal = if (maxWidth >= 880.dp) 42.dp else if (maxWidth >= 600.dp) 26.dp else 18.dp
        val mediaHeight = (maxHeight * (if (wide) .85f else .52f)).coerceIn(1.dp, if (wide) 540.dp else 460.dp)
        val fillRatio = maxWidth / maxHeight.coerceAtLeast(1.dp)
        val fullScene = wide && maxHeight >= 242.dp * scale && ratio >= 1.45f && ratio / fillRatio in .88f..1.14f &&
            !access.increaseContrast && !access.reduceTransparency
        val titleSize = when {
            compact && short -> 23.sp
            short -> 26.sp
            maxWidth >= 940.dp -> 42.sp
            maxWidth >= 600.dp -> 36.sp
            else -> 30.sp
        }
        val artwork: @Composable (Modifier, Dp) -> Unit = { area, preferredHeight ->
            val aspect = if (sourceManga != null || ratio == 0f) 2f / 3f else ratio
            BoxWithConstraints(area, contentAlignment = Alignment.Center) {
                val height = minOf(preferredHeight, maxHeight).coerceAtLeast(1.dp)
                val width = minOf(maxWidth, height * aspect)
                val frame = Modifier.size(width = width, height = minOf(height, width / aspect))
                    .clip(RoundedCornerShape(5.dp))
                when {
                    sourceManga != null -> MangaCover(sourceManga, repository, frame, scale = ContentScale.Fit)
                    externalPainter != null && !failed -> Image(externalPainter, null, frame, contentScale = ContentScale.Fit)
                }
            }
        }
        val caption: @Composable (Modifier, Boolean) -> Unit = { area, centered ->
            val textAlign = if (centered) TextAlign.Center else TextAlign.Start
            Column(area, horizontalAlignment = if (centered) Alignment.CenterHorizontally else Alignment.Start,
                verticalArrangement = Arrangement.spacedBy(if (short) 7.dp else 11.dp)) {
                Column(if (fullScene) Modifier.background(HomeSmallShade, RoundedCornerShape(8.dp))
                    .padding(horizontal = 10.dp, vertical = 6.dp) else Modifier,
                    horizontalAlignment = if (centered) Alignment.CenterHorizontally else Alignment.Start,
                    verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(item.title, Modifier.semantics { heading() }, style = browseTitleStyle(titleSize, (titleSize.value * 1.16f).sp),
                        color = HomeTitle, maxLines = if (compact) 2 else 3, overflow = TextOverflow.Ellipsis, textAlign = textAlign)
                    item.detail?.takeIf(String::isNotBlank)?.let { detail ->
                        Text(detail, color = HomeSecondary, style = MaterialTheme.typography.bodyMedium,
                            maxLines = if (compact) 1 else 2, overflow = TextOverflow.Ellipsis, textAlign = textAlign)
                    }
                }
                KayoHomeFeedbackInk(HomeNight) {
                    MotionButton(onClick = onOpen, modifier = kayoHomeFocusTarget("work:${item.key}"), enabled = active,
                        colors = ButtonDefaults.buttonColors(containerColor = HomeTitle, contentColor = HomeNight,
                            disabledContainerColor = HomeTitle.copy(alpha = .16f), disabledContentColor = HomeSecondary),
                        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 9.dp)) {
                        Text(item.actionLabel, maxLines = 2, overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center)
                    }
                }
            }
        }

        if (fullScene && externalPainter != null) {
            // No sheet or broad scrim: the real image paints the entire stage.
            Image(externalPainter, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            Box(Modifier.fillMaxSize()
                .padding(horizontal = horizontal, vertical = 16.dp), contentAlignment = Alignment.BottomStart) {
                caption(Modifier.fillMaxWidth(.44f).widthIn(max = 450.dp), false)
            }
        } else {
            // Let the media yield height to the actual title/CTA on compact windows.
            // This page never introduces a second vertical scroll owner.
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                if (wide && showArtwork) {
                    Row(Modifier.widthIn(max = 1090.dp).fillMaxSize().padding(horizontal = horizontal, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(horizontal)) {
                        artwork(Modifier.weight(1.28f).height(mediaHeight), mediaHeight)
                        caption(Modifier.weight(1f).widthIn(max = 410.dp), false)
                    }
                } else {
                    Column(Modifier.widthIn(max = 470.dp).fillMaxHeight().fillMaxWidth()
                        .padding(horizontal = horizontal, vertical = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(if (short) 6.dp else 12.dp, Alignment.CenterVertically)) {
                        if (showArtwork) artwork(Modifier.weight(1f, fill = false).fillMaxWidth(), mediaHeight)
                        caption(Modifier.fillMaxWidth(), true)
                    }
                }
            }
        }
    }
}
