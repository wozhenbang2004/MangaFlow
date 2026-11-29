package dev.mangaflow.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.compose.rememberAsyncImagePainter
import coil3.request.ImageRequest
import dev.mangaflow.data.MangaRepository
import dev.mangaflow.ui.glass.MangaHazeRuntime
import dev.mangaflow.ui.motion.FeelEvent
import dev.mangaflow.ui.motion.LocalMotionEnabled
import dev.mangaflow.ui.motion.LocalPlatformAccessibilityPreferences
import dev.mangaflow.ui.motion.MangaMotion
import dev.mangaflow.ui.motion.MotionButton
import dev.mangaflow.ui.motion.motionPress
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
    val requester = remember(owner, id) { FocusRequester() }
    DisposableEffect(owner, id, requester) {
        owner.controls[id] = requester
        onDispose { if (owner.controls[id] === requester) owner.controls.remove(id) }
    }
    return Modifier.focusRequester(requester).onFocusChanged {
        if (it.isFocused && input.inputMode == InputMode.Keyboard) owner.record(id)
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
    loading: Boolean = false,
    moduleBar: @Composable () -> Unit,
    active: Boolean = true,
    returnRequest: Int = 0,
) {
    val entries = remember(items) { items.distinctBy(KayoHomeItem::key) }
    val keys = remember(entries) { entries.map(KayoHomeItem::key) }
    var manualKey by rememberSaveable { mutableStateOf<String?>(null) }
    val initialPage = keys.indexOf(manualKey).coerceAtLeast(0)
    val motion = LocalMotionEnabled.current
    val inputMode = LocalInputModeManager.current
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
        if (inputMode.inputMode != InputMode.Keyboard) return@LaunchedEffect
        val control = focusMemory.controls[id]
        val focused = control != null && runCatching { control.requestFocus() }.getOrDefault(false)
        if (!focused) focusMemory.controls["module:MANGA"]?.let { fallback ->
            runCatching { fallback.requestFocus() }
        }
    }
    val scope = rememberCoroutineScope()
    val feedback by rememberUpdatedState(rememberFeelFeedback())
    val pager = rememberPagerState(initialPage = initialPage) { entries.size }
    val currentKeys by rememberUpdatedState(keys)
    val currentEntries by rememberUpdatedState(entries)
    val latestOpen by rememberUpdatedState(onOpen)
    val homeActive by rememberUpdatedState(active)
    var manualSelectionRevision by remember { mutableIntStateOf(0) }
    var pendingButtonKey by remember { mutableStateOf<String?>(null) }
    var pendingButtonJob by remember { mutableStateOf<Job?>(null) }
    fun settledKey() = pager.layoutInfo.visiblePagesInfo
        .firstOrNull { it.index == pager.settledPage }?.key as? String
    fun canOpenWork(key: String): Boolean =
        homeActive && pendingButtonKey == null && !pager.isScrollInProgress && settledKey() == key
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
    fun selectWork(id: String) {
        if (!homeActive) return
        val before = currentKeys
        if (id !in before || id == pendingButtonKey) return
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
    BoxWithConstraints(modifier.fillMaxSize().background(HomeNight).windowInsetsPadding(screenFitContentInsets())) {
        val landscape = maxWidth > maxHeight * 1.10f
        // A finite viewport: reserve the navigation and cover rails before giving
        // the remaining height to the work. Nothing here scrolls vertically.
        val shortWindow = maxHeight < 460.dp
        val coverHeight = when {
            maxHeight < 280.dp -> 40.dp
            shortWindow -> 54.dp
            landscape -> (maxHeight * .16f).coerceIn(72.dp, 132.dp)
            else -> (maxHeight * .12f).coerceIn(62.dp, 96.dp)
        }
        val selectedKey = settledKey() ?: keys.getOrNull(pager.settledPage)
        CompositionLocalProvider(LocalContentColor provides HomeTitle, LocalKayoHomeFocusMemory provides focusMemory) {
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.fillMaxWidth().weight(1f)) {
                    if (entries.isEmpty()) {
                        KayoHomeEmpty(loading, showInstruction = true, modifier = Modifier.fillMaxSize())
                    } else {
                        HorizontalPager(pager,
                            key = { index -> entries[index].key },
                            modifier = Modifier.fillMaxSize(),
                            userScrollEnabled = active && entries.size > 1,
                            flingBehavior = if (motion) PagerDefaults.flingBehavior(pager)
                                else PagerDefaults.flingBehavior(pager, snapAnimationSpec = snap()),
                        ) { index ->
                            val item = entries[index]
                            KayoHomeWork(item, mangaRepository, artworkRequest, compact = !landscape, landscape = landscape,
                                active = canOpenWork(item.key),
                                onOpen = {
                                    if (canOpenWork(item.key)) currentEntries.firstOrNull { it.key == item.key }?.let(latestOpen)
                                })
                        }
                    }
                }
                KayoHomeFeedbackInk(HomeTitle) {
                    if (entries.size > 1) KayoHomeCoverRail(
                        entries = entries, selectedKey = selectedKey, active = active, cardHeight = coverHeight,
                        repository = mangaRepository, artworkRequest = artworkRequest, onSelect = ::selectWork,
                    )
                    moduleBar()
                }
            }
        }
    }
}

@Composable
private fun KayoHomeCoverRail(
    entries: List<KayoHomeItem>,
    selectedKey: String?,
    active: Boolean,
    cardHeight: Dp,
    repository: MangaRepository,
    artworkRequest: @Composable (KayoHomeItem) -> ImageRequest?,
    onSelect: (String) -> Unit,
) {
    val rail = rememberLazyListState()
    val keys = remember(entries) { entries.map(KayoHomeItem::key) }
    LaunchedEffect(keys, selectedKey) {
        val selectedIndex = keys.indexOf(selectedKey)
        if (selectedIndex >= 0 && rail.layoutInfo.visibleItemsInfo.none { it.key == selectedKey }) {
            rail.scrollToItem(selectedIndex)
        }
    }
    val shape = RoundedCornerShape(5.dp)
    LazyRow(
        modifier = Modifier.fillMaxWidth().background(HomeNight),
        state = rail,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        items(entries, key = KayoHomeItem::key) { item ->
            val selected = item.key == selectedKey
            val interaction = remember { MutableInteractionSource() }
            Box(
                Modifier.size(width = maxOf(48.dp, cardHeight * .72f), height = cardHeight)
                    .then(kayoHomeFocusTarget("cover:${item.key}"))
                    .selectable(selected = selected, enabled = active, role = Role.Tab,
                        interactionSource = interaction, indication = null, onClick = { onSelect(item.key) })
                    .semantics { contentDescription = item.title }
                    .motionPress(interaction, enabled = active, pressedScale = .96f)
                    .clip(shape).background(HomeTitle.copy(alpha = .08f))
                    .border(if (selected) 2.dp else 1.dp, HomeTitle.copy(alpha = if (selected) .95f else .20f), shape)
                    .padding(3.dp),
                contentAlignment = Alignment.Center,
            ) {
                Icon(item.module.icon, null, Modifier.size(18.dp), tint = HomeSecondary)
                val manga = item.manga?.takeIf { it.coverUrl.isNotBlank() }
                if (manga != null) {
                    MangaCover(manga, repository, Modifier.fillMaxSize().clip(shape), scale = ContentScale.Crop)
                } else if (item.manga == null) {
                    val sourceRequest = artworkRequest(item)
                    val size = with(LocalDensity.current) { cardHeight.roundToPx().coerceIn(48, 320) }
                    val request = remember(sourceRequest, size) { sourceRequest?.newBuilder()?.size(size, size)?.build() }
                    if (request != null) AsyncImage(request, null, Modifier.fillMaxSize().clip(shape),
                        contentScale = ContentScale.Crop)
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
        val fullScene = wide && maxHeight >= 210.dp * scale && ratio >= 1.35f && ratio / fillRatio in .70f..1.28f &&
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
            Image(externalPainter, null, Modifier.fillMaxSize(), alignment = Alignment.CenterEnd,
                contentScale = ContentScale.Crop)
            // Let the frame dissolve into the rail without dimming the entire scene.
            Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(28.dp)
                .background(Brush.verticalGradient(listOf(Color.Transparent, HomeNight))))
            val captionWidth = ((maxWidth - horizontal * 2) * .44f).coerceIn(1.dp, 450.dp)
            Box(Modifier.fillMaxSize()
                .padding(horizontal = horizontal, vertical = 16.dp), contentAlignment = Alignment.BottomStart) {
                caption(Modifier.width(captionWidth), false)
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
