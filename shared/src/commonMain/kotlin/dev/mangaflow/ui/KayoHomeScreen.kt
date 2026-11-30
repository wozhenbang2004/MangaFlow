@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)

package dev.mangaflow.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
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
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import coil3.compose.AsyncImage
import coil3.compose.rememberAsyncImagePainter
import coil3.decode.DataSource
import coil3.request.ImageRequest
import coil3.request.crossfade
import coil3.Image as CoilImage
import dev.chrisbanes.haze.rememberHazeState
import dev.mangaflow.data.MangaRepository
import dev.mangaflow.galgame.GalControllerAction
import dev.mangaflow.galgame.ObserveGalController
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import dev.mangaflow.ui.glass.MangaHazeRuntime
import dev.mangaflow.ui.glass.mangaHazeSource
import dev.mangaflow.ui.motion.FeelEvent
import dev.mangaflow.ui.motion.LocalDesktopKeyboardFocus
import dev.mangaflow.ui.motion.LocalMotionEnabled
import dev.mangaflow.ui.motion.LocalPlatformAccessibilityPreferences
import dev.mangaflow.ui.motion.MangaMotion
import dev.mangaflow.ui.motion.MotionButton
import dev.mangaflow.ui.motion.motionPress
import dev.mangaflow.ui.motion.rememberFeelFeedback
import dev.mangaflow.ui.platform.softwareBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val HomeNight = Color(0xFF151920)
private val HomeTitle = Color(0xFFFDFBF8)
private val HomeSecondary = Color(0xFFD2CED4)
private val HomeFocusInk = Color(0xFFCEE7FF)
private const val HomeDefaultFocus = "module:MANGA"
internal const val KayoHomeToolsFocus = "tools"

private class KayoHomeFocusControl(val requester: FocusRequester, val activate: () -> Unit)

private class KayoHomeFocusMemory {
    val controls = mutableMapOf<String, KayoHomeFocusControl>()
    var focusedId by mutableStateOf<String?>(null)
    var controllerInput by mutableStateOf(false)
    var record: (String) -> Unit = {}
    var move: (String, Key) -> Boolean = { _, _ -> false }
    private var heldKey: Key? = null
    private var pressedControl: String? = null

    fun request(id: String?): Boolean = id?.let(controls::get)?.let {
        runCatching { it.requester.requestFocus() }.getOrDefault(false)
    } ?: false

    fun activate(id: String) {
        if (focusedId == id) controls[id]?.activate?.invoke()
    }

    fun pressConfirmation(id: String, key: Key) {
        if (focusedId != id || heldKey != null) return
        heldKey = key
        pressedControl = id
    }

    fun cancelConfirmation(id: String) {
        if (pressedControl == id) pressedControl = null
    }

    fun releaseConfirmation(id: String?, key: Key) {
        if (heldKey != key) return
        val confirmed = pressedControl?.takeIf { it == id }
        clearConfirmation()
        confirmed?.let(::activate)
    }

    fun clearConfirmation() {
        heldKey = null
        pressedControl = null
    }
}
private val LocalKayoHomeFocusMemory = compositionLocalOf<KayoHomeFocusMemory?> { null }

/** Associates existing clickable controls with one semantic identity; it adds no focus target. */
@Composable
internal fun kayoHomeFocusTarget(id: String, enabled: Boolean, onActivate: () -> Unit,
    onKeyboardFocus: (() -> Unit)? = null): Modifier {
    val owner = LocalKayoHomeFocusMemory.current ?: return Modifier
    val input = LocalInputModeManager.current
    val desktopKeyboardFocus = LocalDesktopKeyboardFocus.current
    val requester = remember(owner, id) { FocusRequester() }
    val activate by rememberUpdatedState(if (enabled) onActivate else null)
    val control = remember(requester) { KayoHomeFocusControl(requester) { activate?.invoke() } }
    DisposableEffect(owner, id, control) {
        owner.controls[id] = control
        onDispose {
            if (owner.controls[id] === control) {
                owner.controls.remove(id)
                owner.cancelConfirmation(id)
                if (owner.focusedId == id) owner.focusedId = null
            }
        }
    }
    return Modifier.focusRequester(requester).onFocusChanged {
        if (it.isFocused && enabled) {
            owner.focusedId = id
            if (owner.controllerInput || input.inputMode == InputMode.Keyboard && desktopKeyboardFocus?.value != false) {
                owner.record(id)
                onKeyboardFocus?.invoke()
            }
        } else {
            owner.cancelConfirmation(id)
            if (owner.focusedId == id) owner.focusedId = null
        }
    }.onPreviewKeyEvent { event ->
        if (!enabled || event.isAltPressed || event.isCtrlPressed || event.isMetaPressed || event.isShiftPressed) {
            owner.cancelConfirmation(id)
            return@onPreviewKeyEvent false
        }
        when (event.key) {
            Key.DirectionLeft, Key.DirectionRight, Key.DirectionUp, Key.DirectionDown -> {
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                owner.cancelConfirmation(id)
                owner.move(id, event.key)
            }
            Key.Enter, Key.NumPadEnter, Key.DirectionCenter, Key.ButtonA -> {
                // Repeated downs stay owned by the first press even as focus crosses the scene.
                if (event.type == KeyEventType.KeyDown) owner.pressConfirmation(id, event.key)
                if (event.type == KeyEventType.KeyUp) owner.releaseConfirmation(id, event.key)
                true
            }
            else -> false
        }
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
    moduleBar: @Composable (Boolean, KayoHomeModule?) -> Unit,
    navigation: (@Composable () -> Unit)? = null,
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
    val desktopKeyboardFocus = LocalDesktopKeyboardFocus.current
    val homeDesktopFocus = remember(focusMemory, desktopKeyboardFocus) {
        derivedStateOf { focusMemory.controllerInput || desktopKeyboardFocus?.value != false }
    }
    val keyboardMode = focusMemory.controllerInput ||
        inputMode.inputMode == InputMode.Keyboard && homeDesktopFocus.value
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    var savedFocus by rememberSaveable { mutableStateOf<String?>(null) }
    var savedModuleFocus by rememberSaveable { mutableStateOf<String?>(null) }
    var restoredRequest by rememberSaveable { mutableIntStateOf(0) }
    var initialFocusApplied by remember { mutableStateOf(false) }
    androidx.compose.runtime.SideEffect {
        focusMemory.record = { id ->
            savedFocus = id
            if (id.startsWith("module:")) savedModuleFocus = id
        }
    }
    val scope = rememberCoroutineScope()
    val feedback by rememberUpdatedState(rememberFeelFeedback())
    val pager = rememberPagerState(initialPage = initialPage) { entries.size }
    val rail = rememberLazyListState()
    val currentKeys by rememberUpdatedState(keys)
    val currentEntries by rememberUpdatedState(entries)
    val latestOpen by rememberUpdatedState(onOpen)
    val homeActive by rememberUpdatedState(active)
    var manualSelectionRevision by remember { mutableIntStateOf(0) }
    var pendingButtonKey by remember { mutableStateOf<String?>(null) }
    var pendingButtonJob by remember { mutableStateOf<Job?>(null) }
    var focusJob by remember { mutableStateOf<Job?>(null) }
    fun settledKey() = pager.layoutInfo.visiblePagesInfo
        .firstOrNull { it.index == pager.settledPage }?.key as? String
    fun canOpenWork(key: String): Boolean =
        homeActive && pendingButtonKey == null && !pager.isScrollInProgress && settledKey() == key
    suspend fun revealCover(work: String, from: String?): Boolean {
        val index = currentKeys.indexOf(work)
        if (index < 0 || !homeActive || currentKeys.size < 2) return false
        rail.scrollToItem(index)
        withFrameNanos { }
        val directional = focusMemory.controllerInput || inputMode.inputMode == InputMode.Keyboard && homeDesktopFocus.value
        return homeActive && directional && currentKeys.getOrNull(index) == work &&
            (focusMemory.focusedId == null || focusMemory.focusedId == from) && focusMemory.request("cover:$work")
    }
    LaunchedEffect(active, keyboardMode, returnRequest) {
        if (!active || !keyboardMode || initialFocusApplied && (returnRequest == 0 || restoredRequest == returnRequest))
            return@LaunchedEffect
        val wanted = savedFocus
        val returning = returnRequest != 0 && restoredRequest != returnRequest
        withFrameNanos { }
        withFrameNanos { }
        if (returning || focusMemory.focusedId == null) {
            val restored = focusMemory.request(wanted) || wanted?.takeIf { it.startsWith("cover:") }
                ?.let { revealCover(it.removePrefix("cover:"), focusMemory.focusedId) } == true
            if (!restored && (returning || focusMemory.focusedId == null)) {
                if (!focusMemory.request(savedModuleFocus)) focusMemory.request(HomeDefaultFocus)
            }
        }
        initialFocusApplied = true
        restoredRequest = returnRequest
    }
    LaunchedEffect(active, keyboardMode) {
        if (!active || !keyboardMode) {
            focusJob?.cancel()
            focusJob = null
        }
        if (!active) focusMemory.controllerInput = false
    }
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
                if (motion) pager.animateScrollToPage(target,
                    animationSpec = tween(MangaMotion.Quick, easing = MangaMotion.EnterEasing))
                else pager.scrollToPage(target)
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
    fun focusCover(work: String, from: String): Boolean {
        if (currentKeys.size < 2 || work !in currentKeys) return false
        if (focusMemory.request("cover:$work")) return true
        focusJob = scope.launch { revealCover(work, from) }
        return true
    }
    fun focusAction(work: String, from: String): Boolean {
        if (canOpenWork(work)) return focusMemory.request("work:$work")
        if (pendingButtonKey != work) return false
        focusJob = scope.launch {
            snapshotFlow {
                !homeActive || focusMemory.focusedId != from || pendingButtonKey != work || canOpenWork(work)
            }.first { it }
            withFrameNanos { }
            if (focusMemory.focusedId == from && canOpenWork(work)) focusMemory.request("work:$work")
        }
        return true
    }
    val windowFocused = LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(active, windowFocused) {
        if (!active || !windowFocused) focusMemory.clearConfirmation()
    }
    ObserveGalController(active && windowFocused) { action ->
        if (!homeActive || action == GalControllerAction.BACK) return@ObserveGalController
        focusMemory.controllerInput = true
        if (inputMode.inputMode != InputMode.Keyboard) inputMode.requestInputMode(InputMode.Keyboard)
        val from = focusMemory.focusedId
        if (from == null) {
            if (!focusMemory.request(savedFocus) && !focusMemory.request(savedModuleFocus)) focusMemory.request(HomeDefaultFocus)
            return@ObserveGalController
        }
        when (action) {
            GalControllerAction.LEFT -> focusMemory.move(from, Key.DirectionLeft)
            GalControllerAction.RIGHT -> focusMemory.move(from, Key.DirectionRight)
            GalControllerAction.UP -> focusMemory.move(from, Key.DirectionUp)
            GalControllerAction.DOWN -> focusMemory.move(from, Key.DirectionDown)
            GalControllerAction.CONFIRM -> focusMemory.activate(from)
            GalControllerAction.BACK -> Unit
        }
    }
    val pointerMode = if (platformKind == PlatformKind.DESKTOP) Modifier.pointerInput(focusMemory) {
        awaitPointerEventScope {
            while (true) {
                if (awaitPointerEvent(PointerEventPass.Initial).type == PointerEventType.Press) {
                    focusMemory.controllerInput = false
                }
            }
        }
    } else Modifier
    BoxWithConstraints(modifier.fillMaxSize().background(HomeNight).then(pointerMode)
        .onPreviewKeyEvent { event ->
            if (event.type == KeyEventType.KeyUp && (focusMemory.focusedId == null || event.isAltPressed ||
                    event.isCtrlPressed || event.isMetaPressed || event.isShiftPressed)) {
                focusMemory.releaseConfirmation(null, event.key)
            }
            false
        }) {
        val landscape = maxWidth > maxHeight * 1.10f
        androidx.compose.runtime.SideEffect {
            focusMemory.move = move@{ from, direction ->
                if (!homeActive) return@move false
                focusJob?.cancel()
                focusJob = null
                val workKeys = currentKeys
                val stageKey = pendingButtonKey ?: settledKey() ?: workKeys.getOrNull(pager.settledPage)
                val step = when (direction) {
                    Key.DirectionLeft -> if (rtl) 1 else -1
                    Key.DirectionRight -> if (rtl) -1 else 1
                    else -> 0
                }
                val towardAction = direction == Key.DirectionDown
                val towardModules = direction == Key.DirectionUp
                when {
                    from.startsWith("module:") -> {
                        if (step != 0) {
                            val next = KayoHomeModuleOrder.indexOfFirst { "module:${it.name}" == from } + step
                            val target = if (next == KayoHomeModuleOrder.size) KayoHomeToolsFocus
                                else KayoHomeModuleOrder.getOrNull(next)?.let { "module:${it.name}" }
                            focusMemory.request(target)
                        } else if (towardAction && stageKey != null) {
                            if (landscape) focusAction(stageKey, from) || focusCover(stageKey, from)
                            else focusCover(stageKey, from) || focusAction(stageKey, from)
                        } else false
                    }
                    from == KayoHomeToolsFocus -> when {
                        step < 0 -> focusMemory.request("module:${KayoHomeModuleOrder.last().name}")
                        towardAction && stageKey != null -> focusAction(stageKey, from) || focusCover(stageKey, from)
                        else -> false
                    }
                    from.startsWith("cover:") -> {
                        val work = from.removePrefix("cover:")
                        when {
                            step != 0 -> workKeys.getOrNull(workKeys.indexOf(work) + step)?.let { focusCover(it, from) } == true
                            landscape && towardModules -> focusAction(work, from) ||
                                focusMemory.request(savedModuleFocus) || focusMemory.request(HomeDefaultFocus)
                            !landscape && towardAction -> focusAction(work, from)
                            !landscape && towardModules -> focusMemory.request(savedModuleFocus) || focusMemory.request(HomeDefaultFocus)
                            else -> false
                        }
                    }
                    from.startsWith("work:") -> when {
                        step != 0 -> workKeys.getOrNull(workKeys.indexOf(from.removePrefix("work:")) + step)
                            ?.let { focusCover(it, from) } == true
                        landscape && towardAction -> stageKey?.let { focusCover(it, from) } == true
                        landscape && towardModules -> focusMemory.request(savedModuleFocus) || focusMemory.request(HomeDefaultFocus)
                        !landscape && towardModules -> stageKey?.let { focusCover(it, from) } == true ||
                            focusMemory.request(savedModuleFocus) || focusMemory.request(HomeDefaultFocus)
                        else -> false
                    }
                    else -> false
                }
            }
        }
        val inset = screenFitContentInsets()
        val density = LocalDensity.current
        val direction = LocalLayoutDirection.current
        val safeWidth = (maxWidth - with(density) {
            (inset.getLeft(this, direction) + inset.getRight(this, direction)).toDp()
        }).coerceAtLeast(1.dp)
        val safeHeight = (maxHeight - with(density) {
            (inset.getTop(this) + inset.getBottom(this)).toDp()
        }).coerceAtLeast(1.dp)
        val compactLandscape = landscape && (safeHeight <= 338.dp || safeWidth < 900.dp && safeHeight <= 405.dp)
        val coverHeight = when {
            compactLandscape && (safeHeight < 300.dp || safeWidth < 700.dp) -> 36.dp
            compactLandscape && (safeHeight < 375.dp || safeWidth < 810.dp) -> 40.dp
            compactLandscape -> 44.dp
            maxHeight < 280.dp -> 48.dp
            safeHeight < 460.dp -> 54.dp
            landscape -> (maxHeight * .16f).coerceIn(72.dp, 132.dp)
            else -> (maxHeight * .12f).coerceIn(62.dp, 96.dp)
        }
        val railVerticalPadding = if (compactLandscape) 1.dp else 6.dp
        val moduleLineHeight = if (compactLandscape) 16.sp else 22.sp
        val moduleHeight = maxOf(48.dp, with(density) { moduleLineHeight.toDp() } + 14.dp)
        val coverRailHeight = if (entries.size > 1) maxOf(48.dp, coverHeight) + railVerticalPadding * 2 else 0.dp
        val selectedKey = settledKey() ?: keys.getOrNull(pager.settledPage)
        val selectedModule = entries.firstOrNull { it.key == selectedKey }?.module
        val railInset = when {
            compactLandscape -> (safeWidth * .0275f).coerceIn(16.dp, 22.dp)
            maxWidth >= 880.dp -> 42.dp
            maxWidth >= 600.dp -> 26.dp
            else -> 18.dp
        }
        CompositionLocalProvider(LocalContentColor provides HomeTitle, LocalKayoHomeFocusMemory provides focusMemory,
            LocalDesktopKeyboardFocus provides homeDesktopFocus) {
            val stage: @Composable (Modifier) -> Unit = { area ->
                if (entries.isEmpty()) {
                    val emptyArea = if (landscape) area.windowInsetsPadding(inset).padding(top = moduleHeight)
                        else area
                    KayoHomeEmpty(loading, emptyArea)
                } else {
                    HorizontalPager(pager,
                        key = { index -> entries[index].key },
                        modifier = area,
                        userScrollEnabled = active && entries.size > 1,
                        flingBehavior = if (motion) PagerDefaults.flingBehavior(pager)
                            else PagerDefaults.flingBehavior(pager, snapAnimationSpec = snap()),
                    ) { index ->
                        val item = entries[index]
                        KayoHomeWork(item, mangaRepository, artworkRequest, landscape = landscape,
                            compactLandscape = compactLandscape, landscapeGutter = railInset, safeWidth = safeWidth,
                            safeHeight = safeHeight, headerHeight = moduleHeight, coverRailHeight = coverRailHeight,
                            active = canOpenWork(item.key),
                            onOpen = {
                                if (canOpenWork(item.key)) currentEntries.firstOrNull { it.key == item.key }?.let(latestOpen)
                            })
                    }
                }
            }
            val covers: @Composable (Modifier) -> Unit = { area ->
                if (entries.size > 1) KayoHomeCoverRail(
                    entries = entries, selectedKey = selectedKey, pendingKey = pendingButtonKey,
                    active = active, state = rail, cardHeight = coverHeight, modifier = area,
                    overArtwork = landscape, compactLandscape = compactLandscape, verticalPadding = railVerticalPadding,
                    sidePadding = if (landscape) railInset else 16.dp,
                    repository = mangaRepository, artworkRequest = artworkRequest, onSelect = ::selectWork,
                    onActivate = { id -> if (canOpenWork(id)) currentEntries.firstOrNull { it.key == id }?.let(latestOpen) },
                )
            }
            val header: @Composable (Modifier) -> Unit = { area ->
                KayoHomeFeedbackInk(HomeTitle) {
                    Column(area.fillMaxWidth()) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = railInset),
                            verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.weight(1f)) {
                                if (compactLandscape) {
                                    val typography = MaterialTheme.typography
                                    val label = typography.labelLarge.copy(fontSize = 12.sp, lineHeight = moduleLineHeight)
                                    MaterialTheme(typography = typography.copy(labelLarge = label)) {
                                        moduleBar(true, selectedModule)
                                    }
                                } else moduleBar(true, selectedModule)
                            }
                            if (navigation != null) {
                                if (useQuietLandscapeHeader()) QuietNavigationSlot(overArtwork = true, content = navigation)
                                else navigation()
                            }
                        }
                        if (!landscape) covers(Modifier)
                    }
                }
            }
            if (landscape) {
                header(Modifier.zIndex(1f).windowInsetsPadding(inset.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)))
                stage(Modifier.fillMaxSize())
                KayoHomeFeedbackInk(HomeTitle) {
                    covers(Modifier.align(Alignment.BottomCenter).zIndex(1f)
                        .windowInsetsPadding(inset.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)))
                }
            } else {
                Column(Modifier.fillMaxSize().windowInsetsPadding(inset)) {
                    header(Modifier)
                    stage(Modifier.fillMaxWidth().weight(1f))
                }
            }
        }
    }
}

@Composable
private fun KayoHomeCoverRail(
    entries: List<KayoHomeItem>,
    selectedKey: String?,
    pendingKey: String?,
    active: Boolean,
    state: LazyListState,
    cardHeight: Dp,
    modifier: Modifier,
    overArtwork: Boolean,
    compactLandscape: Boolean,
    verticalPadding: Dp,
    sidePadding: Dp,
    repository: MangaRepository,
    artworkRequest: @Composable (KayoHomeItem) -> ImageRequest?,
    onSelect: (String) -> Unit,
    onActivate: (String) -> Unit,
) {
    val keys = remember(entries) { entries.map(KayoHomeItem::key) }
    val motion = LocalMotionEnabled.current
    val access = LocalPlatformAccessibilityPreferences.current
    val owner = LocalKayoHomeFocusMemory.current
    val keyboardMode = owner?.controllerInput == true || LocalInputModeManager.current.inputMode == InputMode.Keyboard &&
        LocalDesktopKeyboardFocus.current?.value != false
    val keyboardFocusKey = if (keyboardMode) owner?.focusedId?.takeIf { it.startsWith("cover:") }
        ?.removePrefix("cover:") else null
    val revealKey = pendingKey ?: keyboardFocusKey?.takeIf { it in keys } ?: selectedKey
    LaunchedEffect(keys, revealKey, cardHeight, overArtwork, compactLandscape, active, motion) {
        val index = keys.indexOf(revealKey)
        if (!active || index < 0) return@LaunchedEffect
        snapshotFlow { state.layoutInfo.viewportSize.width }.collectLatest { width ->
            if (width <= 0) return@collectLatest
            // Let a changed catalogue or card size complete its first layout before measuring an offset.
            withFrameNanos { }
            val layout = state.layoutInfo
            val item = layout.visibleItemsInfo.firstOrNull { it.key == revealKey }
            if (item == null) {
                if (motion) state.animateScrollToItem(index) else state.scrollToItem(index)
                return@collectLatest
            }
            val start = layout.viewportStartOffset + layout.beforeContentPadding
            val end = layout.viewportEndOffset - layout.afterContentPadding
            val distance = when {
                item.offset < start || item.size >= end - start -> item.offset - start
                item.offset + item.size > end -> item.offset + item.size - end
                else -> 0
            }
            if (distance != 0) {
                if (motion) state.animateScrollBy(distance.toFloat(), tween(MangaMotion.Quick, easing = MangaMotion.EnterEasing))
                else state.scrollBy(distance.toFloat())
            }
        }
    }
    val shape = RoundedCornerShape(when {
        compactLandscape -> 7.dp
        overArtwork -> 10.dp
        else -> 5.dp
    })
    val cardWidth = (cardHeight * (if (overArtwork) 1.12f else .72f)).let {
        if (compactLandscape) it else maxOf(48.dp, it)
    }
    val decodeSize = with(LocalDensity.current) {
        cardWidth.roundToPx().coerceIn(48, 360) to cardHeight.roundToPx().coerceIn(48, 320)
    }
    LazyRow(
        modifier = modifier.fillMaxWidth().then(if (overArtwork) Modifier else Modifier.background(HomeNight)).selectableGroup(),
        state = state,
        contentPadding = PaddingValues(horizontal = sidePadding, vertical = verticalPadding),
        horizontalArrangement = Arrangement.spacedBy(when {
            compactLandscape -> 2.dp
            overArtwork -> 5.dp
            else -> 7.dp
        }),
    ) {
        items(entries, key = KayoHomeItem::key) { item ->
            val selected = item.key == selectedKey
            val pending = item.key == pendingKey && !selected
            val focused = active && keyboardFocusKey == item.key
            val interaction = remember { MutableInteractionSource() }
            val hovered by interaction.collectIsHoveredAsState()
            val emphasis = selected || pending || focused
            val displayScale by animateFloatAsState(
                if (overArtwork && !access.increaseContrast && !emphasis && !hovered) .93f else 1f,
                if (motion) tween(MangaMotion.Quick, easing = MangaMotion.EnterEasing) else snap(),
                label = "kayo-home-cover-emphasis",
            )
            val outline = when {
                focused -> 1f
                pending -> if (access.increaseContrast) 1f else .84f
                selected -> if (pendingKey == null || item.key == pendingKey) .95f else .54f
                hovered && active -> .53f
                access.increaseContrast -> .48f
                overArtwork -> 0f
                else -> .22f
            }
            val outlineInk = if (focused && !access.increaseContrast) HomeFocusInk else HomeTitle
            val outlineColor by animateColorAsState(outlineInk.copy(alpha = outline),
                if (motion && !pending && !focused) tween(MangaMotion.Quick, easing = MangaMotion.EnterEasing) else snap(),
                label = "kayo-home-cover-outline")
            Box(
                Modifier.size(width = maxOf(48.dp, cardWidth), height = maxOf(48.dp, cardHeight))
                    .then(kayoHomeFocusTarget("cover:${item.key}", active, onActivate = { onActivate(item.key) },
                        onKeyboardFocus = { onSelect(item.key) }))
                    .selectable(selected = selected, enabled = active, role = Role.Tab,
                        interactionSource = interaction, indication = null, onClick = { onSelect(item.key) })
                    .semantics {
                        contentDescription = item.title
                        if (pending) stateDescription = "切换中"
                    }.motionPress(interaction, enabled = active, pressedScale = .96f, showKeyboardFocus = false),
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.size(cardWidth, cardHeight)
                    .graphicsLayer { scaleX = displayScale; scaleY = displayScale }
                    .clip(shape).background(HomeTitle.copy(alpha = .08f)), contentAlignment = Alignment.Center) {
                    Icon(item.module.icon, null, Modifier.size(if (compactLandscape) 14.dp else 18.dp), tint = HomeSecondary)
                    val manga = item.manga?.takeIf { it.coverUrl.isNotBlank() }
                    if (manga != null) {
                        MangaCover(manga, repository, Modifier.fillMaxSize(), scale = ContentScale.Crop)
                    } else if (item.manga == null) {
                        val sourceRequest = artworkRequest(item)
                        val request = remember(sourceRequest, decodeSize) {
                            sourceRequest?.newBuilder()?.size(decodeSize.first, decodeSize.second)?.build()
                        }
                        if (request != null) AsyncImage(request, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    }
                    if (outlineColor.alpha > 0f) {
                        val stroke = when {
                            emphasis && (focused || access.increaseContrast || !compactLandscape) -> 2.dp
                            emphasis -> 1.5.dp
                            else -> 1.dp
                        }
                        Box(Modifier.matchParentSize().border(stroke, outlineColor, shape))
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
private fun KayoHomeEmpty(loading: Boolean, modifier: Modifier) {
    Box(modifier, contentAlignment = Alignment.Center) {
        Text(if (loading) "正在加载作品" else "选择一个专区开始", Modifier.padding(horizontal = 20.dp).semantics { heading() },
            color = HomeSecondary, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
    }
}

@Composable
private fun KayoHomeWork(
    item: KayoHomeItem,
    repository: MangaRepository,
    artworkRequest: @Composable (KayoHomeItem) -> ImageRequest?,
    landscape: Boolean,
    compactLandscape: Boolean,
    landscapeGutter: Dp,
    safeWidth: Dp,
    safeHeight: Dp,
    headerHeight: Dp,
    coverRailHeight: Dp,
    active: Boolean,
    onOpen: () -> Unit,
) {
    val motion = LocalMotionEnabled.current
    val access = LocalPlatformAccessibilityPreferences.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val sourceManga = item.manga?.takeIf { it.coverUrl.isNotBlank() }
    val window = LocalMangaWindow.current
    val density = LocalDensity.current
    val decodeWidth = with(density) { coverDecodeSize(window.width, 1f).width }
        .coerceAtMost(if (MangaHazeRuntime.isLowRamDevice) 1088 else 1600)
    val decodeHeight = with(density) { coverDecodeSize(window.height, 1f).height }
        .coerceAtMost(if (MangaHazeRuntime.isLowRamDevice) 896 else 1200)
    val opaqueControls = access.increaseContrast || access.reduceTransparency
    val sourceIdentity = sourceManga?.let { mangaCoverIdentity(it, repository) }
    val paletteKey = sourceIdentity?.cacheKey ?: "kayo-home:${item.key}:${item.artworkSource}:${item.artworkUrl}"
    var pigment by remember(paletteKey) { mutableStateOf(FeaturedCoverColors.get(paletteKey)) }
    val artwork = when {
        sourceManga != null && sourceIdentity != null -> {
            key(sourceManga.id, sourceIdentity) {
                rememberFeaturedArtwork(sourceManga, repository, decodeWidth, decodeHeight,
                    onColor = { pigment = it }, onReady = {}, sourceIdentity = sourceIdentity,
                    animateDecode = false, paletteKey = paletteKey)
            }
        }
        item.manga == null && !item.artworkUrl.isNullOrBlank() -> {
            val routed = artworkRequest(item)
            val request = remember(routed, decodeWidth, decodeHeight) {
                routed?.newBuilder()?.size(decodeWidth, decodeHeight)?.softwareBitmap()?.crossfade(0)?.build()
            }
            request?.let {
                key(item.key, routed) {
                    var decoded by remember { mutableStateOf<CoilImage?>(null) }
                    var delivered by remember { mutableStateOf<Painter?>(null) }
                    var cacheHit by remember { mutableStateOf(false) }
                    val painter = rememberAsyncImagePainter(it, contentScale = ContentScale.Fit,
                        onSuccess = { result ->
                            if (delivered == null) cacheHit = result.result.dataSource == DataSource.MEMORY_CACHE
                            delivered = result.painter
                            decoded = result.result.image
                        })
                    LaunchedEffect(paletteKey, decoded, opaqueControls) {
                        val pixels = decoded ?: return@LaunchedEffect
                        if (!opaqueControls) pigment = withContext(Dispatchers.Default) {
                            FeaturedCoverColors.extract(paletteKey, pixels)
                        }
                    }
                    FeaturedArtwork(delivered ?: painter, decoded != null, immediateArrival = cacheHit)
                }
            }
        }
        else -> null
    }
    val painter = artwork?.takeIf { it.ready || it.hasPreview }?.painter
    val intrinsic = painter?.intrinsicSize
    val ratio = if (intrinsic != null && intrinsic.isSpecified && intrinsic.width > 0f && intrinsic.height > 0f &&
        intrinsic.width.isFinite() && intrinsic.height.isFinite()) intrinsic.width / intrinsic.height else 0f
    val poster = painter?.takeIf { ratio > 0f }
    val fadeArrival = motion && artwork?.ready == true && !artwork.immediateArrival
    val arrival by animateFloatAsState(
        if (poster != null) 1f else 0f,
        if (fadeArrival) tween(MangaMotion.Content, easing = MangaMotion.EnterEasing) else snap(),
        label = "kayo-home-artwork",
    )
    val tint by animateColorAsState(
        if (opaqueControls) HomeNight else pigment?.let { lerp(HomeNight, it, .46f) } ?: HomeNight,
        if (motion) tween(MangaMotion.Enter, easing = MangaMotion.EnterEasing) else snap(), label = "kayo-home-field")
    val backdrop = rememberHazeState()

    BoxWithConstraints(Modifier.fillMaxSize().background(HomeNight)) {
        val scale = density.fontScale.coerceAtLeast(1f)
        val short = (if (landscape) safeHeight else maxHeight) < 418.dp
        val horizontal = when {
            landscape -> landscapeGutter
            maxWidth >= 880.dp -> 42.dp
            maxWidth >= 600.dp -> 26.dp
            else -> 18.dp
        }
        val inset = screenFitContentInsets()
        val top = with(density) { inset.getTop(this).toDp() }
        val bottom = with(density) { inset.getBottom(this).toDp() }
        val stageHeight = (safeHeight - headerHeight - coverRailHeight).coerceAtLeast(0.dp)
        val stageGap = if (compactLandscape) 4.dp else (stageHeight * .06f).coerceIn(8.dp, 26.dp)
        val captionRoom = stageHeight - stageGap * 2
        val phoneTitleSize = when {
            safeHeight < 300.dp || safeWidth < 700.dp -> 22.sp
            safeHeight < 375.dp || safeWidth < 810.dp -> 25.sp
            else -> 27.sp
        }
        val stackedCaptionHeight = if (compactLandscape) 56.dp + with(density) {
            (phoneTitleSize.value * 1.15f).sp.toDp() + 16.sp.toDp()
        } else (if (short) 156.dp else 176.dp) * scale
        val compact = landscape && captionRoom < stackedCaptionHeight
        val fullScene = landscape && ratio >= 1.40f && ratio / (maxWidth / maxHeight.coerceAtLeast(1.dp)) in .72f..1.35f
        val titleSize = when {
            compactLandscape -> phoneTitleSize
            compact -> 22.sp
            !landscape && short -> 23.sp
            landscape && short -> 32.sp
            maxWidth >= 1180.dp -> 54.sp
            maxWidth >= 940.dp -> 48.sp
            maxWidth >= 600.dp -> 36.sp
            else -> 30.sp
        }
        val detail = item.detail?.takeIf { item.updatedAt > 0L && it.isNotBlank() }
        val copyMaxWidth = minOf(620.dp, safeWidth * (if (fullScene || compactLandscape) .53f else .46f))
        val sideCaptionWidth = minOf(640.dp, safeWidth * .68f)
        val compactActionWidth = minOf(220.dp, safeWidth * .34f)
        val actionRadius = if (compactLandscape) 18.dp else 24.dp
        val actionShape = RoundedCornerShape(actionRadius)
        val actionSurfaceInset = when {
            !compactLandscape -> 0.dp
            scale > 1.35f -> 4.dp
            else -> 7.dp
        }
        val title: @Composable (Modifier, Boolean) -> Unit = { area, centered ->
            val textAlign = if (centered) TextAlign.Center else TextAlign.Start
            Column(area, horizontalAlignment = if (centered) Alignment.CenterHorizontally else Alignment.Start,
                verticalArrangement = Arrangement.spacedBy(if (compactLandscape) 2.dp else 4.dp)) {
                    Text(item.title, Modifier.semantics { heading() },
                        style = browseTitleStyle(titleSize, (titleSize.value * 1.15f).sp),
                        color = HomeTitle, maxLines = if (compactLandscape || compact) 1 else 2,
                        overflow = TextOverflow.Ellipsis, textAlign = textAlign)
                    if (detail != null && (!compact || captionRoom >= 58.dp * scale)) {
                        val detailStyle = MaterialTheme.typography.bodyMedium
                        Text(detail, color = HomeSecondary,
                            style = if (compactLandscape) detailStyle.copy(fontSize = 11.sp, lineHeight = 16.sp) else detailStyle,
                            maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = textAlign)
                    }
            }
        }
        val action: @Composable (Modifier) -> Unit = { area ->
            Box(area) {
                val interaction = remember { MutableInteractionSource() }
                val glassAction = landscape && active && !opaqueControls
                val actionSurface = Modifier.matchParentSize().padding(vertical = actionSurfaceInset)
                if (glassAction) {
                    LiquidGlassSurface(backdrop, actionSurface, cornerRadius = actionRadius,
                        role = GlassSurfaceRole.ARTWORK, interactionSource = interaction, elevation = 0.dp,
                        surfaceColor = HomeTitle, contentColor = HomeNight, preferSource = true) {}
                } else if (compactLandscape) {
                    Box(actionSurface.background(HomeTitle.copy(alpha = if (active) 1f else .16f), actionShape))
                }
                KayoHomeFeedbackInk(HomeNight) {
                    MotionButton(onClick = onOpen, modifier = kayoHomeFocusTarget("work:${item.key}", active, onOpen), enabled = active,
                        shape = actionShape, interactionSource = interaction,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (glassAction || compactLandscape) Color.Transparent else HomeTitle,
                            contentColor = HomeNight,
                            disabledContainerColor = if (compactLandscape) Color.Transparent else HomeTitle.copy(alpha = .16f),
                            disabledContentColor = HomeSecondary),
                        contentPadding = PaddingValues(horizontal = if (compactLandscape || compact) 13.dp else 18.dp,
                            vertical = if (compactLandscape) 6.dp else 9.dp)) {
                        val labelStyle = MaterialTheme.typography.labelLarge
                        Text(item.actionLabel, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                            style = if (compactLandscape) labelStyle.copy(fontSize = 12.sp, lineHeight = 16.sp) else labelStyle)
                    }
                }
            }
        }
        val caption: @Composable (Modifier, Boolean) -> Unit = { area, centered ->
            Column(area, horizontalAlignment = if (centered) Alignment.CenterHorizontally else Alignment.Start,
                verticalArrangement = Arrangement.spacedBy(if (compactLandscape) 4.dp else if (short) 7.dp else 11.dp)) {
                title(Modifier, centered)
                action(Modifier)
            }
        }

        if (landscape) {
            // Navigation and the shelf are separate siblings around this shared feature region.
            val stageArea = Modifier.matchParentSize().windowInsetsPadding(inset)
                .padding(start = horizontal, end = horizontal, top = headerHeight + stageGap,
                    bottom = coverRailHeight + stageGap)
            val scene = Modifier.matchParentSize()
                .then(if (active && !opaqueControls) Modifier.mangaHazeSource(backdrop) else Modifier)
                .drawWithCache {
                    val atmosphere = Brush.radialGradient(listOf(tint, HomeNight),
                        center = Offset(size.width * (if (rtl) .28f else .72f), size.height * .44f),
                        radius = (size.width * .76f).coerceAtLeast(1f))
                    onDrawBehind { drawRect(atmosphere) }
                }
            Box(scene) {
                if (poster != null) {
                    if (fullScene) {
                        Image(poster, null, Modifier.fillMaxSize().graphicsLayer { alpha = arrival },
                            contentScale = ContentScale.Crop, alignment = Alignment.CenterEnd)
                    } else {
                        // A single decode supplies both the background and the intact cover.
                        Image(poster, null, Modifier.fillMaxSize().graphicsLayer {
                            alpha = .26f * arrival
                            compositingStrategy = CompositingStrategy.ModulateAlpha
                        },
                            contentScale = ContentScale.Crop, alignment = Alignment.CenterEnd)
                        Box(stageArea, contentAlignment = Alignment.CenterEnd) {
                            Image(poster, null, Modifier.fillMaxWidth(.56f).fillMaxHeight()
                                .graphicsLayer { alpha = arrival }, contentScale = ContentScale.Fit,
                                alignment = BiasAlignment(.58f, 0f))
                        }
                    }
                    val contrast = if (access.increaseContrast) .98f else if (fullScene) .81f else .56f
                    Box(Modifier.matchParentSize().drawWithCache {
                        val height = size.height.coerceAtLeast(1f)
                        val topEnd = (top + headerHeight + (if (compactLandscape) 14.dp else 24.dp)).toPx().coerceAtLeast(1f)
                        val bottomStart = (height - (bottom + coverRailHeight + stageGap).toPx())
                            .coerceIn(0f, height - 1f)
                        val chromeShade = Brush.verticalGradient(0f to HomeNight.copy(alpha = contrast),
                            .55f to HomeNight.copy(alpha = contrast * .64f), 1f to Color.Transparent, endY = topEnd)
                        val shelfShade = Brush.verticalGradient(0f to Color.Transparent,
                            1f to HomeNight.copy(alpha = contrast), startY = bottomStart, endY = height)
                        val width = size.width.coerceAtLeast(1f)
                        val copyShade = Brush.horizontalGradient(0f to HomeNight.copy(alpha = if (fullScene) .66f else .58f),
                            .58f to HomeNight.copy(alpha = .36f), 1f to Color.Transparent,
                            startX = if (rtl) width else 0f, endX = width * (if (rtl) .27f else .73f))
                        onDrawBehind {
                            drawRect(chromeShade)
                            drawRect(shelfShade)
                            drawRect(copyShade)
                        }
                    })
                }
            }
            Box(stageArea, contentAlignment = Alignment.CenterStart) {
                if (compact) {
                    Row(Modifier.widthIn(max = sideCaptionWidth), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        title(Modifier.weight(1f, fill = false), false)
                        action(Modifier.widthIn(max = compactActionWidth))
                    }
                } else {
                    caption(Modifier.widthIn(max = copyMaxWidth), false)
                }
            }
        } else {
            val mediaHeight = (maxHeight * .52f).coerceIn(1.dp, 460.dp)
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(Modifier.widthIn(max = 470.dp).fillMaxHeight().fillMaxWidth()
                    .padding(horizontal = horizontal, vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(if (short) 6.dp else 12.dp, Alignment.CenterVertically)) {
                    if (poster != null) {
                        BoxWithConstraints(Modifier.weight(1f, fill = false).fillMaxWidth(), contentAlignment = Alignment.Center) {
                            val height = minOf(mediaHeight, maxHeight).coerceAtLeast(1.dp)
                            val width = minOf(maxWidth, height * ratio)
                            val frame = Modifier.size(width = width, height = minOf(height, width / ratio))
                                .clip(RoundedCornerShape(5.dp))
                            Image(poster, null, frame.graphicsLayer { alpha = arrival }, contentScale = ContentScale.Fit)
                        }
                    }
                    caption(Modifier.fillMaxWidth(), true)
                }
            }
        }
    }
}
