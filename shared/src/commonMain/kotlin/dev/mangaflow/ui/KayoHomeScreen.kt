@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)

package dev.mangaflow.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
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
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.interaction.collectIsHoveredAsState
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentHeight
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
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
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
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
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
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
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.compose.rememberAsyncImagePainter
import coil3.decode.DataSource
import coil3.request.ImageRequest
import coil3.request.crossfade
import coil3.Image as CoilImage
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.rememberHazeState
import dev.mangaflow.data.MangaRepository
import dev.mangaflow.galgame.GalControllerAction
import dev.mangaflow.galgame.ObserveGalController
import dev.mangaflow.platform.formatInstantMillis
import dev.mangaflow.platform.wallTimeMillis
import dev.mangaflow.ui.glass.MangaHazeRuntime
import dev.mangaflow.ui.glass.mangaHazeSource
import dev.mangaflow.ui.motion.FeelEvent
import dev.mangaflow.ui.motion.LocalDesktopKeyboardFocus
import dev.mangaflow.ui.motion.LocalMotionEnabled
import dev.mangaflow.ui.motion.LocalPlatformAccessibilityPreferences
import dev.mangaflow.ui.motion.MangaMotion
import dev.mangaflow.ui.motion.MotionButton
import dev.mangaflow.ui.motion.MotionBusyIndicator
import dev.mangaflow.ui.motion.rememberDelayedBusy
import dev.mangaflow.ui.motion.motionPress
import dev.mangaflow.ui.motion.rememberFeelFeedback
import dev.mangaflow.ui.platform.softwareBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs

/** Native hosts supply their own bundled portrait lazily, once an empty collection is confirmed. */
val LocalKayoHomePortrait = staticCompositionLocalOf<@Composable () -> Painter?> { { null } }

private val HomeNight = Color(0xFF151920)
private val HomePaper = Color(0xFFF5F6F1)
private val HomeTitle = Color(0xFFFDFBF8)
private val HomeSecondary = Color(0xFFD2CED4)
private val HomeFocusInk = Color(0xFFCEE7FF)
private const val HomeJacketShare = .48f
private const val HomeDefaultFocus = "module:MANGA"
internal const val KayoHomeToolsFocus = "tools"

private class KayoHomeFocusControl(val requester: FocusRequester, private val interaction: MutableInteractionSource?, val activate: () -> Unit) {
    var center = Offset.Zero

    fun beginContact(): Pair<MutableInteractionSource, PressInteraction.Press>? {
        val source = interaction ?: return null
        val press = PressInteraction.Press(center)
        return if (source.tryEmit(press)) source to press else null
    }
}

private class KayoHomeFocusMemory {
    val controls = mutableMapOf<String, KayoHomeFocusControl>()
    var focusedId by mutableStateOf<String?>(null)
    var controllerInput by mutableStateOf(false)
    var record: (String) -> Unit = {}
    var move: (String, Key) -> Boolean = { _, _ -> false }
    private var heldKey: Key? = null
    private var pressedControl: String? = null
    private var keyContact: Pair<MutableInteractionSource, PressInteraction.Press>? = null
    var confirmedCover: String? = null

    fun request(id: String?): Boolean = id?.let(controls::get)?.let {
        runCatching { it.requester.requestFocus() }.getOrDefault(false)
    } ?: false

    fun activate(id: String) {
        if (focusedId == id) controls[id]?.activate?.invoke()
    }

    fun confirmFromController(id: String) {
        val control = controls[id]?.takeIf { focusedId == id && heldKey == null } ?: return
        control.beginContact()?.let { (source, press) -> source.tryEmit(PressInteraction.Release(press)) }
        control.activate()
    }

    fun pressConfirmation(id: String, key: Key) {
        if (focusedId != id || heldKey != null) return
        heldKey = key
        pressedControl = id
        keyContact = controls[id]?.beginContact()
    }

    private fun finishContact(committed: Boolean) {
        val (source, press) = keyContact ?: return
        keyContact = null
        source.tryEmit(if (committed) PressInteraction.Release(press) else PressInteraction.Cancel(press))
    }

    fun cancelConfirmation(id: String) {
        if (pressedControl == id) {
            finishContact(false)
            pressedControl = null
        }
        if (confirmedCover == id) confirmedCover = null
    }

    fun releaseConfirmation(id: String?, key: Key) {
        if (heldKey != key) return
        val confirmed = pressedControl?.takeIf { it == id }
        finishContact(confirmed != null)
        clearConfirmation()
        confirmed?.let(::activate)
    }

    fun interruptConfirmation() {
        finishContact(false)
        confirmedCover = null
        pressedControl = null
    }

    fun clearConfirmation() {
        interruptConfirmation()
        heldKey = null
    }
}
private val LocalKayoHomeFocusMemory = compositionLocalOf<KayoHomeFocusMemory?> { null }

@Composable
internal fun rememberHomeModuleLauncher(onOpenModule: (KayoHomeModule) -> Unit): (KayoHomeModule) -> Unit {
    val focus = LocalKayoHomeFocusMemory.current
    val open by rememberUpdatedState(onOpenModule)
    val feedback = rememberFeelFeedback()
    return remember(focus, feedback) {
        { module ->
            focus?.record?.invoke("module:${module.name}")
            feedback.perform(FeelEvent.Confirm)
            open(module)
        }
    }
}

/** Associates existing clickable controls with one semantic identity; it adds no focus target. */
@Composable
internal fun kayoHomeFocusTarget(id: String, enabled: Boolean, onActivate: () -> Unit,
    onKeyboardFocus: (() -> Unit)? = null, interaction: MutableInteractionSource? = null): Modifier {
    val owner = LocalKayoHomeFocusMemory.current ?: return Modifier
    val input = LocalInputModeManager.current
    val desktopKeyboardFocus = LocalDesktopKeyboardFocus.current
    val requester = remember(owner, id) { FocusRequester() }
    val activate by rememberUpdatedState(if (enabled) onActivate else null)
    val control = remember(requester, interaction) { KayoHomeFocusControl(requester, interaction) { activate?.invoke() } }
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
    return Modifier.focusRequester(requester).onSizeChanged { control.center = Offset(it.width * .5f, it.height * .5f) }.onFocusChanged {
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
            Key.Enter, Key.NumPadEnter, Key.Spacebar, Key.DirectionCenter, Key.ButtonA -> {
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
    moduleBar: @Composable (KayoHomeModuleLayout) -> Unit,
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
    val access = LocalPlatformAccessibilityPreferences.current
    val keyboardMode = !access.touchExploration && (focusMemory.controllerInput ||
        inputMode.inputMode == InputMode.Keyboard && homeDesktopFocus.value)
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    var savedFocus by rememberSaveable { mutableStateOf<String?>(null) }
    var savedModuleFocus by rememberSaveable { mutableStateOf<String?>(null) }
    var restoredRequest by rememberSaveable { mutableIntStateOf(0) }
    var restoredLayout by remember { mutableStateOf<Triple<Boolean, KayoHomeModuleLayout, Boolean>?>(null) }
    androidx.compose.runtime.SideEffect {
        focusMemory.record = { id ->
            savedFocus = id
            if (id.startsWith("module:")) savedModuleFocus = id
        }
    }
    val scope = rememberCoroutineScope()
    val feedback by rememberUpdatedState(rememberFeelFeedback())
    val pages = rememberPagerItems(entries, KayoHomeItem::key)
    val pager = rememberPagerState(initialPage = initialPage, pageCount = pages.pageCount)
    val rail = rememberLazyListState()
    val currentKeys by rememberUpdatedState(keys)
    val currentEntries by rememberUpdatedState(entries)
    val latestOpen by rememberUpdatedState(onOpen)
    val windowFocused = LocalWindowInfo.current.isWindowFocused
    val homeActive by rememberUpdatedState(active && windowFocused)
    var manualSelectionRevision by remember { mutableIntStateOf(0) }
    var pendingButtonKey by remember { mutableStateOf<String?>(null) }
    var pendingButtonJob by remember { mutableStateOf<Job?>(null) }
    var focusJob by remember { mutableStateOf<Job?>(null) }
    fun settledKey() = pager.layoutInfo.visiblePagesInfo
        .firstOrNull { it.index == pager.settledPage }?.key as? String
    fun canOpenWork(key: String): Boolean =
        homeActive && pendingButtonKey == null && !pager.isScrollInProgress && settledKey() == key
    fun openWork(key: String, source: String = "work:$key") {
        if (!canOpenWork(key)) return
        val item = currentEntries.firstOrNull { it.key == key } ?: return
        savedFocus = source
        feedback.perform(FeelEvent.Confirm)
        latestOpen(item)
    }
    suspend fun revealCover(work: String, from: String?): Boolean {
        val index = currentKeys.indexOf(work)
        if (index < 0 || !homeActive || currentKeys.size < 2) return false
        val layout = rail.layoutInfo
        val last = layout.visibleItemsInfo.lastOrNull()
        // Enter just inside the trailing edge, so reaching an off-screen neighbour does not
        // jump an entire row of works past the user before keyboard focus can move.
        val viewport = layout.viewportEndOffset - layout.afterContentPadding - layout.viewportStartOffset - layout.beforeContentPadding
        val offset = if (last != null && index > last.index) (last.size - viewport).coerceAtMost(0) else 0
        rail.scrollToItem(index, offset)
        withFrameNanos { }
        val directional = focusMemory.controllerInput || inputMode.inputMode == InputMode.Keyboard && homeDesktopFocus.value
        return homeActive && directional && currentKeys.getOrNull(index) == work &&
            (focusMemory.focusedId == null || focusMemory.focusedId == from) && focusMemory.request("cover:$work")
    }
    LaunchedEffect(homeActive, keyboardMode) {
        if (!homeActive || !keyboardMode) {
            focusJob?.cancel()
            focusJob = null
        }
        if (!homeActive) focusMemory.controllerInput = false
    }
    LaunchedEffect(pager, keys, homeActive) {
        manualSelectionRevision++
        focusMemory.confirmedCover = null
        pendingButtonJob?.cancel()
        pendingButtonJob = null
        pendingButtonKey = null
        // Only an explicit user choice owns selection. Passive updates leave the
        // host's newest real record as the initial work, and never activate one.
        val index = keys.indexOf(manualKey).coerceAtLeast(0)
        if (homeActive && keys.isNotEmpty() && (pager.currentPage != index || pager.currentPageOffsetFraction != 0f)) {
            pager.scrollToPage(index)
        }
    }
    LaunchedEffect(pager) {
        var start: DragInteraction.Start? = null
        var startKey: String? = null
        var dragKeys = emptyList<String>()
        var dragRevision = 0
        pager.interactionSource.interactions.collectLatest { drag ->
            when (drag) {
                is DragInteraction.Start -> {
                    if (!homeActive) return@collectLatest
                    focusMemory.interruptConfirmation()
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
                        !homeActive || !pager.isScrollInProgress || manualSelectionRevision != dragRevision || dragKeys != currentKeys
                    }.first { it }
                    // A newer button action or catalogue change is not this drag's selection.
                    if (!homeActive || manualSelectionRevision != dragRevision || dragKeys != currentKeys) return@collectLatest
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
        focusMemory.confirmedCover = null
        pendingButtonJob?.cancel()
        pendingButtonKey = id
        pendingButtonJob = scope.launch {
            var openAfterArrival = false
            try {
                if (manualSelectionRevision != request) return@launch
                val target = currentKeys.indexOf(id)
                if (target < 0) return@launch
                // The previous Job has been canceled explicitly: the pager may
                // fast-return when a reversal happens before its first offset frame.
                if (motion) pager.animateScrollToPage(target,
                    animationSpec = tween(MangaMotion.Quick, easing = MangaMotion.EnterEasing))
                else pager.scrollToPage(target)
                if (homeActive && manualSelectionRevision == request && before == currentKeys && settledKey() == id) {
                    manualKey = id
                    openAfterArrival = focusMemory.confirmedCover == "cover:$id" && focusMemory.focusedId == "cover:$id"
                    if (!openAfterArrival && prior != null && prior != id) feedback.perform(FeelEvent.Selection)
                }
            } finally {
                if (manualSelectionRevision == request) {
                    pendingButtonKey = null
                    pendingButtonJob = null
                    focusMemory.confirmedCover = null
                }
            }
            if (openAfterArrival) openWork(id, "cover:$id")
        }
    }
    fun confirmCover(id: String) {
        if (!homeActive) return
        if (pendingButtonKey == id) {
            if (focusMemory.focusedId == "cover:$id") focusMemory.confirmedCover = "cover:$id"
        } else openWork(id, "cover:$id")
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
    fun focusInitialControl(): Boolean {
        val work = settledKey()?.takeIf { it in currentKeys } ?: currentKeys.getOrNull(pager.currentPage)
        return focusMemory.request(savedModuleFocus) || work?.let { focusMemory.request("work:$it") } == true ||
            focusMemory.request(HomeDefaultFocus)
    }
    LaunchedEffect(active, windowFocused) {
        if (!active || !windowFocused) focusMemory.clearConfirmation()
    }
    ObserveGalController(active && windowFocused) { action ->
        if (!homeActive || action == GalControllerAction.BACK) return@ObserveGalController
        focusMemory.controllerInput = true
        if (inputMode.inputMode != InputMode.Keyboard) inputMode.requestInputMode(InputMode.Keyboard)
        val from = focusMemory.focusedId
        if (from == null) {
            if (!focusMemory.request(savedFocus)) focusInitialControl()
            return@ObserveGalController
        }
        when (action) {
            GalControllerAction.LEFT -> focusMemory.move(from, Key.DirectionLeft)
            GalControllerAction.RIGHT -> focusMemory.move(from, Key.DirectionRight)
            GalControllerAction.UP -> focusMemory.move(from, Key.DirectionUp)
            GalControllerAction.DOWN -> focusMemory.move(from, Key.DirectionDown)
            GalControllerAction.CONFIRM -> focusMemory.confirmFromController(from)
            GalControllerAction.BACK -> Unit
        }
    }
    val pointerMode = Modifier.pointerInput(focusMemory) {
        awaitPointerEventScope {
            while (true) {
                if (awaitPointerEvent(PointerEventPass.Initial).type == PointerEventType.Press) {
                    focusMemory.interruptConfirmation()
                    focusMemory.controllerInput = false
                }
            }
        }
    }
    BoxWithConstraints(modifier.fillMaxSize().background(HomeNight).then(pointerMode)
        .onPreviewKeyEvent { event ->
            if (event.type == KeyEventType.KeyUp && (focusMemory.focusedId == null || event.isAltPressed ||
                    event.isCtrlPressed || event.isMetaPressed || event.isShiftPressed)) {
                focusMemory.releaseConfirmation(null, event.key)
            }
            false
        }) {
        val landscape = maxWidth > maxHeight * 1.10f
        val inset = screenFitContentInsets()
        val density = LocalDensity.current
        val direction = LocalLayoutDirection.current
        val safeWidth = (maxWidth - with(density) {
            (inset.getLeft(this, direction) + inset.getRight(this, direction)).toDp()
        }).coerceAtLeast(1.dp)
        val safeHeight = (maxHeight - with(density) {
            (inset.getTop(this) + inset.getBottom(this)).toDp()
        }).coerceAtLeast(1.dp)
        val compactLandscape = landscape && (safeHeight < 440.dp || safeWidth < 760.dp)
        val dockSize = rememberKayoHomeDockSize()
        val railWidthBudget = maxOf(48.dp, safeWidth * .22f)
        val railFits = dockSize.railWidth <= railWidthBudget &&
            dockSize.cellHeight * KayoHomeModuleOrder.size + 6.dp <= safeHeight - 8.dp
        val horizontalModules = compactLandscape && entries.isNotEmpty() && (safeWidth >= 336.dp || !railFits)
        val dockedModules = landscape && entries.isNotEmpty() && !horizontalModules
        val moduleLayout = when {
            entries.isEmpty() -> KayoHomeModuleLayout.LAUNCHER
            horizontalModules -> KayoHomeModuleLayout.STRIP
            dockedModules -> KayoHomeModuleLayout.RAIL
            else -> KayoHomeModuleLayout.INLINE
        }
        // A very shallow split window shares one row of controls so the title and action keep their height.
        val stripInHeader = horizontalModules && entries.size > 1 && safeWidth >= 490.dp &&
            safeHeight < 156.dp + 36.dp * (density.fontScale.coerceAtLeast(1f) - 1f)
        val stripBelow = landscape && !stripInHeader
        val layoutKey = Triple(landscape, moduleLayout, stripInHeader)
        LaunchedEffect(homeActive, keyboardMode, returnRequest, layoutKey, keys) {
            if (!homeActive || !keyboardMode) return@LaunchedEffect
            val wanted = savedFocus
            val removed = when {
                wanted == null -> false
                wanted.startsWith("cover:") -> keys.size < 2 || wanted.removePrefix("cover:") !in keys
                wanted.startsWith("work:") -> wanted.removePrefix("work:") !in keys
                else -> false
            }
            if (!removed && restoredLayout == layoutKey && (returnRequest == 0 || restoredRequest == returnRequest)) return@LaunchedEffect
            val returning = returnRequest != 0 && restoredRequest != returnRequest
            withFrameNanos { }
            withFrameNanos { }
            if (returning || focusMemory.focusedId == null) {
                val restored = focusMemory.request(wanted) || wanted?.takeIf { it.startsWith("cover:") }
                    ?.let { revealCover(it.removePrefix("cover:"), focusMemory.focusedId) } == true
                if (!restored && (returning || focusMemory.focusedId == null)) {
                    focusInitialControl()
                }
            }
            restoredLayout = layoutKey
            restoredRequest = returnRequest
        }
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
                val vertical = when (direction) {
                    Key.DirectionUp -> -1
                    Key.DirectionDown -> 1
                    else -> 0
                }
                fun focusModule(): Boolean {
                    return focusMemory.request(savedModuleFocus) || focusMemory.request(HomeDefaultFocus)
                }
                fun focusPreview() = stageKey?.let { focusCover(it, from) || focusAction(it, from) } == true
                fun focusPrimary() = stageKey?.let { focusAction(it, from) } == true
                when {
                    from.startsWith("module:") -> {
                        val nextStep = if (dockedModules) vertical else step
                        if (nextStep != 0) {
                            val next = KayoHomeModuleOrder.indexOfFirst { "module:${it.name}" == from } + nextStep
                            if (stripInHeader && next == KayoHomeModuleOrder.size) focusPreview()
                            else if (!dockedModules && next == KayoHomeModuleOrder.size) focusMemory.request(KayoHomeToolsFocus)
                            else KayoHomeModuleOrder.getOrNull(next)?.let { focusMemory.request("module:${it.name}") } == true
                        } else if ((dockedModules && step > 0) || (!dockedModules && vertical > 0)) {
                            if (landscape) focusPrimary() || focusPreview() else focusPreview()
                        } else if (landscape && entries.isEmpty() && vertical < 0) focusMemory.request(KayoHomeToolsFocus)
                        else false
                    }
                    from == KayoHomeToolsFocus -> when {
                        step < 0 && dockedModules -> focusModule()
                        step < 0 && stripInHeader -> focusPreview()
                        step < 0 -> focusMemory.request("module:${KayoHomeModuleOrder.last().name}")
                        vertical > 0 -> stageKey?.let { focusAction(it, from) } == true || focusModule()
                        else -> false
                    }
                    from.startsWith("cover:") -> {
                        val work = from.removePrefix("cover:")
                        when {
                            step != 0 -> {
                                val next = workKeys.getOrNull(workKeys.indexOf(work) + step)
                                if (next != null) focusCover(next, from)
                                else if (stripInHeader && step < 0)
                                    focusMemory.request("module:${KayoHomeModuleOrder.last().name}")
                                else if (dockedModules && step < 0) focusModule()
                                else (dockedModules || stripInHeader) && step > 0 && focusMemory.request(KayoHomeToolsFocus)
                            }
                            vertical < 0 && stripBelow -> focusAction(work, from) || focusModule()
                            vertical > 0 && !stripBelow -> focusAction(work, from)
                            vertical < 0 -> focusModule()
                            else -> false
                        }
                    }
                    from.startsWith("work:") -> when {
                        vertical < 0 && stripBelow -> focusModule()
                        vertical > 0 && stripBelow -> stageKey != null && focusCover(stageKey, from)
                        vertical < 0 -> (stageKey != null && focusCover(stageKey, from)) || focusModule()
                        dockedModules && step < 0 -> focusModule()
                        step != 0 -> workKeys.getOrNull(workKeys.indexOf(from.removePrefix("work:")) + step)
                            ?.let { focusCover(it, from) } ?: (dockedModules && focusMemory.request(KayoHomeToolsFocus))
                        else -> false
                    }
                    else -> false
                }
            }
        }
        val gutter = when {
            landscape -> (safeWidth * .024f).coerceIn(10.dp, 42.dp)
            safeWidth >= 600.dp -> 26.dp
            else -> 16.dp
        }
        val dockWidth = minOf(dockSize.railWidth, railWidthBudget)
        val showClock = landscape && safeWidth >= 520.dp && density.fontScale <= 1.6f
        val headerGap = if (compactLandscape) 8.dp else 12.dp
        val utilitiesWidth = (if (showClock) 24.dp + 40.dp * density.fontScale else 0.dp) +
            (if (navigation != null) 48.dp else 0.dp)
        val stripLimit = safeWidth - gutter * 2 - utilitiesWidth - (if (utilitiesWidth > 0.dp) headerGap else 0.dp) -
            (if (stripInHeader) 100.dp + headerGap else 0.dp)
        val moduleWidth = minOf(dockSize.stripWidth, stripLimit.coerceAtLeast(48.dp))
        val contentStart = if (dockedModules) gutter + dockWidth + (safeWidth * .024f).coerceIn(12.dp, 38.dp) else gutter
        val cardHeight = when {
            compactLandscape -> (safeHeight * .14f).coerceIn(38.dp, 54.dp)
            landscape -> (safeHeight * .12f).coerceIn(54.dp, 96.dp)
            else -> (safeHeight * .12f).coerceIn(62.dp, 96.dp)
        }
        val shelfInset = if (compactLandscape) 3.dp else 7.dp
        val topGap = if (landscape) (safeHeight * .035f).coerceIn(2.dp, 28.dp) else 0.dp
        val shelfHeight = maxOf(48.dp, cardHeight) + shelfInset * 2
        val headerControlsHeight = if (horizontalModules) dockSize.cellHeight else 48.dp
        val headerHeight = topGap + if (stripInHeader) maxOf(shelfHeight, headerControlsHeight) else headerControlsHeight
        val contentWidth = (safeWidth - contentStart - gutter).coerceAtLeast(1.dp)
        // The filmstrip shares the leading edge with the primary action, leaving the illustrated side clear.
        val stripWidth = (contentWidth * (1f - HomeJacketShare) - gutter * .35f)
            .coerceIn(minOf(96.dp, contentWidth), minOf(820.dp, contentWidth))
        val lowerGap = if (compactLandscape) 4.dp else 10.dp
        val stripBottom = (safeHeight * .019f).coerceIn(3.dp, 18.dp)
        val footerHeight = if (stripBelow && entries.size > 1) stripBottom + shelfHeight + lowerGap else 0.dp
        val selectedKey = settledKey()?.takeIf { it in keys } ?: keys.getOrNull(pager.settledPage)
        val previewKey = pendingButtonKey?.takeIf { it in keys } ?: keys.getOrNull(pager.currentPage) ?: selectedKey
        val headerClearsCover = horizontalModules && !stripInHeader &&
            moduleWidth + headerGap + utilitiesWidth <= contentWidth * (1f - HomeJacketShare)
        val sceneGlass = rememberHazeState()
        val solid = access.increaseContrast || access.reduceTransparency
        CompositionLocalProvider(LocalContentColor provides HomeTitle, LocalKayoHomeFocusMemory provides focusMemory,
            LocalDesktopKeyboardFocus provides homeDesktopFocus) {
            val stage: @Composable (Modifier) -> Unit = { area ->
                if (entries.isEmpty()) {
                    KayoHomeEmpty(loading, area, landscape, headerHeight, gutter, moduleBar)
                } else {
                    HorizontalPager(pager, key = pages.pageKey, modifier = area,
                        userScrollEnabled = homeActive && entries.size > 1,
                        flingBehavior = if (motion) PagerDefaults.flingBehavior(pager)
                            else PagerDefaults.flingBehavior(pager, snapAnimationSpec = snap()),
                    ) { index ->
                        val item = pages.itemAt(index, entries) ?: return@HorizontalPager
                        KayoHomeWork(item, mangaRepository, artworkRequest, landscape, compactLandscape,
                            contentStart, gutter, safeWidth, safeHeight, headerHeight, footerHeight, headerClearsCover, sceneGlass,
                            drawGlassSource = active && pager.currentPage == index, active = canOpenWork(item.key),
                            pageOffset = { (pager.currentPage - index + pager.currentPageOffsetFraction).coerceIn(-1f, 1f) },
                            onOpen = { openWork(item.key) })
                    }
                }
            }
            val covers: @Composable (Dp) -> Unit = { width ->
                if (entries.size > 1) KayoHomeCoverRail(entries, selectedKey, previewKey, homeActive, rail,
                    cardHeight, width, overArtwork = landscape, compactLandscape = compactLandscape,
                    verticalPadding = shelfInset, sidePadding = if (landscape) 2.dp else gutter,
                    repository = mangaRepository, artworkRequest = artworkRequest, onSelect = ::selectWork,
                    onActivate = ::confirmCover)
            }
            if (landscape) {
                stage(Modifier.fillMaxSize())
                Box(Modifier.matchParentSize().windowInsetsPadding(inset)) {
                    if (dockedModules) {
                        KayoHomeDockSurface(sceneGlass, solid,
                            Modifier.align(Alignment.CenterStart).padding(start = gutter).width(dockWidth)
                                .heightIn(max = (safeHeight - 8.dp).coerceAtLeast(1.dp))) {
                            moduleBar(moduleLayout)
                        }
                    }
                    Row(Modifier.align(if (horizontalModules) Alignment.TopStart else Alignment.TopEnd)
                        .then(if (stripInHeader) Modifier.fillMaxWidth() else Modifier)
                        .padding(start = gutter, end = gutter, top = topGap),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(headerGap)) {
                        if (horizontalModules) {
                            KayoHomeDockSurface(sceneGlass, solid, Modifier.width(moduleWidth)) {
                                moduleBar(moduleLayout)
                            }
                        }
                        if (stripInHeader) {
                            BoxWithConstraints(Modifier.weight(1f)) { covers(maxWidth) }
                        }
                        if (showClock || navigation != null) {
                            KayoHomeDockSurface(sceneGlass, solid || entries.isEmpty(), Modifier) {
                                Row(Modifier.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                                    if (showClock) KayoHomeClock(active && windowFocused)
                                    if (navigation != null) Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                                        navigation()
                                    }
                                }
                            }
                        }
                    }
                    if (entries.size > 1 && !stripInHeader) {
                        Box(Modifier.align(Alignment.BottomStart).padding(start = contentStart, bottom = stripBottom)
                            .width(stripWidth)) { covers(stripWidth) }
                    }
                }
            } else {
                Column(Modifier.fillMaxSize().windowInsetsPadding(inset)) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = gutter), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) { if (entries.isNotEmpty()) moduleBar(moduleLayout) }
                        navigation?.invoke()
                    }
                    covers(safeWidth)
                    stage(Modifier.fillMaxWidth().weight(1f))
                }
            }
        }
    }
}

@Composable
private fun KayoHomeDockSurface(backdrop: HazeState, solid: Boolean, modifier: Modifier,
    content: @Composable () -> Unit) {
    Box(modifier) {
        val radius = 20.dp
        if (solid) Box(Modifier.matchParentSize().background(HomePaper, RoundedCornerShape(radius)))
        else LiquidGlassSurface(backdrop, Modifier.matchParentSize(), cornerRadius = radius,
            role = GlassSurfaceRole.ARTWORK, surfaceColor = HomePaper, contentColor = HomeNight,
            elevation = 0.dp, preferSource = true) {}
        CompositionLocalProvider(LocalContentColor provides HomeNight) { KayoHomeFeedbackInk(HomeNight, content) }
    }
}

@Composable
private fun KayoHomeCoverRail(
    entries: List<KayoHomeItem>,
    selectedKey: String?,
    previewKey: String?,
    active: Boolean,
    state: LazyListState,
    cardHeight: Dp,
    railWidth: Dp,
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
    val revealKey = keyboardFocusKey?.takeIf { it in keys } ?: previewKey ?: selectedKey
    val jacketWidth = if (overArtwork) cardHeight * .78f else maxOf(48.dp, cardHeight * .72f)
    val expandedWidth = if (overArtwork) {
        minOf(cardHeight * 2.3f, (railWidth - sidePadding * 2) * .64f).coerceAtLeast(jacketWidth)
    } else jacketWidth
    val density = LocalDensity.current
    val revealWidth = with(density) {
        if (overArtwork && revealKey == previewKey) maxOf(expandedWidth, 48.dp).roundToPx() else 0
    }
    LaunchedEffect(keys, revealKey, revealWidth, cardHeight, active, motion) {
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
            // Reserve the opening frame's final width before it can grow past the viewport edge.
            val widthToReveal = maxOf(item.size, revealWidth).coerceAtMost((end - start).coerceAtLeast(1))
            val distance = when {
                item.offset < start -> item.offset - start
                item.offset + widthToReveal > end -> item.offset + widthToReveal - end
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
    // Request at one bounded size per viewport. Reshaping a tile never issues a new request.
    val decodeSize = with(density) {
        IntSize(expandedWidth.roundToPx().coerceIn(48, 360), cardHeight.roundToPx().coerceIn(48, 320))
    }
    val jacketDecode = with(density) {
        IntSize(decodeSize.width, maxOf(cardHeight, expandedWidth * 1.32f).roundToPx().coerceIn(48, 360))
    }
    LazyRow(
        modifier = Modifier.fillMaxWidth().then(if (overArtwork) Modifier else Modifier.background(HomeNight)).selectableGroup(),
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
            val previewed = item.key == previewKey
            val pending = previewed && !selected
            val focused = active && keyboardFocusKey == item.key
            val interaction = remember { MutableInteractionSource() }
            val hovered by interaction.collectIsHoveredAsState()
            val emphasis = previewed || focused
            val manga = item.manga?.takeIf { it.coverUrl.isNotBlank() }
            val routed = if (item.manga == null) artworkRequest(item) else null
            val plainJacket = overArtwork && manga == null && routed == null
            val targetWidth = if (previewed) expandedWidth else jacketWidth
            val cardWidth = if (overArtwork && motion) {
                animateDpAsState(targetWidth, tween(MangaMotion.Quick, easing = MangaMotion.EnterEasing),
                    label = "kayo-home-filmstrip-width").value
            } else targetWidth
            val targetScale = if (overArtwork && !access.increaseContrast && !emphasis && !hovered) .92f else 1f
            val displayScale = if (overArtwork && motion && !access.increaseContrast) {
                animateFloatAsState(targetScale, tween(MangaMotion.Quick, easing = MangaMotion.EnterEasing),
                    label = "kayo-home-cover-emphasis").value
            } else targetScale
            val outline = when {
                focused -> 1f
                pending -> if (access.increaseContrast) 1f else .84f
                previewed -> .95f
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
                        onKeyboardFocus = { onSelect(item.key) }, interaction = interaction))
                    .selectable(selected = selected, enabled = active, role = Role.Button,
                        interactionSource = interaction, indication = null, onClick = {
                            if (selected && previewed) onActivate(item.key) else onSelect(item.key)
                        })
                    .semantics {
                        contentDescription = if (selected && previewed) "${item.title}，${item.actionLabel}" else "预览${item.title}"
                        if (pending) stateDescription = "正在切换预览"
                    }.motionPress(interaction, enabled = active, pressedScale = .96f, showKeyboardFocus = false),
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.size(cardWidth, cardHeight)
                    .graphicsLayer { scaleX = displayScale; scaleY = displayScale }
                    .clip(shape).background(if (plainJacket) HomePaper else HomeTitle.copy(alpha = .08f)),
                    contentAlignment = Alignment.Center) {
                    if (plainJacket && previewed) {
                        Text(item.title, Modifier.padding(horizontal = 8.dp).clearAndSetSemantics {},
                            style = MaterialTheme.typography.labelMedium, color = HomeNight,
                            textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    } else Icon(item.module.icon, null, Modifier.size(if (compactLandscape) 14.dp else 18.dp),
                        tint = if (plainJacket) HomeNight else HomeSecondary)
                    if (manga != null) {
                        if (overArtwork) {
                            // As the window widens across a jacket, keep the crop in its upper third.
                            val frame = Modifier.fillMaxWidth()
                                .wrapContentHeight(align = BiasAlignment.Vertical(-.58f), unbounded = true)
                                .height(maxOf(cardHeight, cardWidth * 1.32f))
                            MangaCover(manga, repository, frame, decodeSize = jacketDecode)
                        } else MangaCover(manga, repository, Modifier.fillMaxSize(), scale = ContentScale.Crop)
                    } else if (routed != null) {
                        val request = remember(routed, decodeSize, motion) {
                            routed.newBuilder().size(decodeSize.width, decodeSize.height)
                                .crossfade(if (motion) MangaMotion.Quick else 0).build()
                        }
                        AsyncImage(request, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop,
                            alignment = if (overArtwork) BiasAlignment(0f, -.52f) else Alignment.Center)
                    }
                    if (emphasis && overArtwork) {
                        Box(Modifier.matchParentSize().border(4.dp, HomeNight.copy(alpha = .76f), shape))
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
                DesktopIconTooltip(item.title, interaction, active)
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
private fun KayoHomeClock(running: Boolean) {
    var time by remember { mutableStateOf(formatInstantMillis(wallTimeMillis(), "HH:mm")) }
    LaunchedEffect(running) {
        if (!running) return@LaunchedEffect
        while (true) {
            val now = wallTimeMillis()
            time = formatInstantMillis(now, "HH:mm")
            delay(60_000L - now % 60_000L)
        }
    }
    Text(time, Modifier.padding(horizontal = 10.dp), color = HomeNight, maxLines = 1,
        style = MaterialTheme.typography.labelMedium)
}

@Composable
private fun KayoHomeEmpty(loading: Boolean, modifier: Modifier, landscape: Boolean, headerHeight: Dp, gutter: Dp,
    moduleBar: @Composable (KayoHomeModuleLayout) -> Unit) {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val scheme = MaterialTheme.colorScheme
    val sky = lerp(HomePaper, scheme.primary, .16f)
    val paper = lerp(HomePaper, scheme.tertiary, .04f)
    val portrait = if (landscape && !loading) LocalKayoHomePortrait.current() else null
    val motion = LocalMotionEnabled.current
    val showBusy = rememberDelayedBusy(loading)
    val portraitAlpha by animateFloatAsState(if (portrait != null) 1f else 0f,
        if (motion) tween(MangaMotion.StateSwapEnter, easing = MangaMotion.EnterEasing) else snap(), label = "kayo-home-welcome-art")
    val density = LocalDensity.current
    val inset = screenFitContentInsets()
    BoxWithConstraints(modifier.fillMaxSize().drawWithCache {
        val wash = Brush.horizontalGradient(0f to sky, .44f to paper, .62f to Color.White,
            startX = if (rtl) size.width else 0f, endX = if (rtl) 0f else size.width.coerceAtLeast(1f))
        onDrawBehind { drawRect(wash) }
    }) {
        val compact = maxHeight < 400.dp
        val extent = portrait?.intrinsicSize?.takeIf { it.isSpecified && it.width.isFinite() && it.height.isFinite() }?.let {
            minOf(maxHeight * .89f, maxWidth * .42f, with(density) { minOf(it.width, it.height).toDp() } * 1.15f)
        } ?: 0.dp
        val copyWidth = (maxWidth - gutter * 2 - extent * .79f).coerceAtLeast(1.dp)
        if (portrait != null && extent > 0.dp) {
            Image(portrait, null, Modifier.align(Alignment.BottomEnd).size(extent).graphicsLayer {
                alpha = if (motion) portraitAlpha else 1f
            }.drawWithCache {
                val fade = Brush.horizontalGradient(listOf(Color.White, Color.White.copy(alpha = 0f)),
                    startX = if (rtl) size.width else 0f, endX = size.width * (if (rtl) .80f else .20f))
                onDrawWithContent { drawContent(); drawRect(fade) }
            }, contentScale = ContentScale.Fit)
        }
        val bottom = (maxHeight * .15f).coerceIn(8.dp, 88.dp)
        val safe = if (landscape) Modifier.windowInsetsPadding(inset).padding(top = headerHeight) else Modifier
        Box(Modifier.matchParentSize().then(safe).padding(horizontal = gutter, vertical = if (compact) 2.dp else 8.dp),
            contentAlignment = if (landscape) Alignment.BottomStart else Alignment.CenterStart) {
            Column(Modifier.widthIn(max = copyWidth).fillMaxWidth().padding(bottom = bottom),
                verticalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 15.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("选择专区", Modifier.semantics { heading() }, color = HomeNight,
                        style = browseTitleStyle(if (compact) 26.sp else 40.sp, if (compact) 32.sp else 46.sp))
                    if (showBusy) MotionBusyIndicator(Modifier.size(15.dp).semantics { contentDescription = "正在读取最近作品" },
                        color = HomeNight, strokeWidth = 1.5.dp)
                }
                KayoHomeFeedbackInk(HomeNight) { moduleBar(KayoHomeModuleLayout.LAUNCHER) }
            }
        }
    }
}

@Composable
private fun KayoHomeWork(
    item: KayoHomeItem,
    repository: MangaRepository,
    artworkRequest: @Composable (KayoHomeItem) -> ImageRequest?,
    landscape: Boolean,
    compactLandscape: Boolean,
    contentStart: Dp,
    gutter: Dp,
    safeWidth: Dp,
    safeHeight: Dp,
    headerHeight: Dp,
    footerHeight: Dp,
    leadingHeader: Boolean,
    backdrop: HazeState,
    drawGlassSource: Boolean,
    active: Boolean,
    pageOffset: () -> Float,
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
    val poster = artwork?.takeIf { it.ready || it.hasPreview }?.painter
    val intrinsic = poster?.intrinsicSize
    val ratio = if (intrinsic != null && intrinsic.isSpecified && intrinsic.width > 0f && intrinsic.height > 0f &&
        intrinsic.width.isFinite() && intrinsic.height.isFinite()) intrinsic.width / intrinsic.height else .72f
    val fadeArrival = motion && artwork?.ready == true && !artwork.immediateArrival
    val arrival by animateFloatAsState(
        if (poster != null) 1f else 0f,
        if (fadeArrival) tween(MangaMotion.Content, easing = MangaMotion.EnterEasing) else snap(),
        label = "kayo-home-artwork",
    )
    val swatch = pigment ?: Color(0xFF547581)
    val lightField = landscape && !opaqueControls && swatch.luminance() >= .32f
    val targetPaper = if (lightField) lerp(HomePaper, swatch, .24f) else lerp(HomeNight, swatch, .25f)
    val paper = animateColorAsState(targetPaper,
        if (motion && !opaqueControls) tween(MangaMotion.Content, easing = MangaMotion.EnterEasing) else snap(),
        label = "kayo-home-paper")
    val ink by remember(paper) { derivedStateOf { if (paper.value.luminance() >= .19f) HomeNight else HomeTitle } }
    val inset = screenFitContentInsets()
    BoxWithConstraints(Modifier.fillMaxSize().background(HomeNight)) {
        if (landscape) {
            val windowRatio = maxWidth / maxHeight.coerceAtLeast(1.dp)
            val panorama = ratio >= 1.35f && ratio / windowRatio in .65f..1.55f
            val available = (safeWidth - contentStart - gutter).coerceAtLeast(1.dp)
            val bottom = if (footerHeight > 0.dp) footerHeight else
                minOf((safeHeight * .095f).coerceIn(6.dp, 74.dp), (safeHeight - headerHeight - 48.dp).coerceAtLeast(0.dp))
            val room = (safeHeight - headerHeight - bottom).coerceAtLeast(0.dp)
            val minCopy = (146.dp + 52.dp * (density.fontScale.coerceAtLeast(1f) - 1f)).coerceAtMost(available)
            val jacketRegion = minOf(available * HomeJacketShare, (available - minCopy).coerceAtLeast(0.dp))
            val jacketTop = if (leadingHeader && safeWidth >= 600.dp) 6.dp else headerHeight + 3.dp
            val jacketBottom = if (compactLandscape) 6.dp else 15.dp
            val jacketHeight = minOf((safeHeight - jacketTop - jacketBottom).coerceAtLeast(1.dp),
                jacketRegion / ratio).coerceAtLeast(0.dp)
            val jacketWidth = jacketHeight * ratio
            // Start with the final text measure even while the cover's aspect is still loading.
            val expectsArtwork = sourceManga != null || item.manga == null && !item.artworkUrl.isNullOrBlank()
            val copyWidth = (if (expectsArtwork) (available - jacketRegion - gutter * .35f).coerceAtLeast(minCopy)
                else available * .85f).coerceIn(1.dp, minOf(760.dp, available))
            val safeStart = with(density) {
                (if (rtl) inset.getRight(this, LayoutDirection.Rtl) else inset.getLeft(this, LayoutDirection.Ltr)).toDp()
            }
            val copyEnd = ((safeStart + contentStart + copyWidth) / maxWidth.coerceAtLeast(1.dp)).coerceIn(0f, .95f)
            val scene = Modifier.matchParentSize().then(if (drawGlassSource && !opaqueControls)
                Modifier.mangaHazeSource(backdrop) else Modifier)
            Box(scene.drawBehind { drawRect(paper.value) }) {
                if (poster != null && panorama) {
                    Image(poster, null, Modifier.fillMaxSize().clipToBounds().graphicsLayer {
                        val offset = if (motion) pageOffset() else 0f
                        scaleX = 1f + .044f * abs(offset)
                        scaleY = scaleX
                        translationX = size.width * (if (rtl) -.020f else .020f) * offset
                        alpha = if (motion) arrival else 1f
                    }, contentScale = ContentScale.Crop, alignment = BiasAlignment(.32f, -.12f))
                    Box(Modifier.matchParentSize().drawWithCache {
                        val tone = paper.value
                        val knee = if (opaqueControls) copyEnd else .36f
                        val end = (knee + if (opaqueControls) .10f else .42f).coerceAtMost(1f)
                        val gradient = Brush.linearGradient(0f to tone.copy(alpha = if (opaqueControls) 1f else .95f),
                            knee to tone.copy(alpha = if (opaqueControls) 1f else .89f), end to tone.copy(alpha = 0f),
                            start = Offset(if (rtl) size.width else 0f, size.height * .85f),
                            end = Offset(if (rtl) 0f else size.width.coerceAtLeast(1f), size.height * .40f))
                        onDrawBehind { drawRect(gradient) }
                    })
                } else {
                    // Keep the artist's whole jacket, including lettering and faces near either edge.
                    // The surrounding light comes from the real cover palette and uses no second image.
                    if (!opaqueControls) Box(Modifier.matchParentSize().drawWithCache {
                        val tone = paper.value
                        val wash = Brush.radialGradient(listOf(lerp(tone, swatch, .48f), tone),
                            center = Offset(size.width * (if (rtl) .21f else .79f), size.height * .46f),
                            radius = (size.width * .65f).coerceAtLeast(1f))
                        onDrawBehind { drawRect(wash) }
                    })
                    if (poster != null && jacketWidth > 0.dp && jacketHeight > 0.dp) {
                        val outerMargin = gutter + (jacketRegion - jacketWidth).coerceAtLeast(0.dp) / 2
                        val jacketShape = RoundedCornerShape(if (compactLandscape) 2.dp else 4.dp)
                        Box(Modifier.matchParentSize().windowInsetsPadding(inset)
                            .padding(end = outerMargin, top = jacketTop, bottom = jacketBottom),
                            contentAlignment = Alignment.CenterEnd) {
                            Image(poster, null, Modifier.size(jacketWidth, jacketHeight).graphicsLayer {
                                alpha = if (motion) arrival else 1f
                                translationX = if (motion) size.width * (if (rtl) -.016f else .016f) * pageOffset() else 0f
                            }.shadow(if (opaqueControls) 0.dp else 7.dp, jacketShape, clip = false).clip(jacketShape),
                                contentScale = ContentScale.Fit)
                        }
                    }
                }
            }
            Box(Modifier.matchParentSize().windowInsetsPadding(inset)
                .padding(start = contentStart, end = gutter, top = headerHeight, bottom = bottom),
                contentAlignment = Alignment.BottomStart) {
                KayoHomeCaption(item, Modifier.widthIn(max = copyWidth), room, safeWidth, compactLandscape,
                    centered = false, ink = ink, paper = targetPaper, backdrop = backdrop, glass = !opaqueControls,
                    active = active, onOpen = onOpen)
            }
        } else {
            val short = maxHeight < 418.dp
            val mediaHeight = (maxHeight * .52f).coerceIn(1.dp, 460.dp)
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(Modifier.widthIn(max = 470.dp).fillMaxHeight().fillMaxWidth().padding(horizontal = gutter, vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(if (short) 6.dp else 12.dp, Alignment.CenterVertically)) {
                    if (poster != null) {
                        BoxWithConstraints(Modifier.weight(1f, fill = false).fillMaxWidth(), contentAlignment = Alignment.Center) {
                            val height = minOf(mediaHeight, maxHeight).coerceAtLeast(1.dp)
                            val width = minOf(maxWidth, height * ratio)
                            Image(poster, null, Modifier.size(width, minOf(height, width / ratio)).clip(RoundedCornerShape(8.dp))
                                .graphicsLayer { alpha = if (motion) arrival else 1f }, contentScale = ContentScale.Fit)
                        }
                    }
                    KayoHomeCaption(item, Modifier.fillMaxWidth(), mediaHeight, safeWidth, compact = short, centered = true,
                        ink = HomeTitle, paper = HomeNight, backdrop = backdrop, glass = false, active = active, onOpen = onOpen)
                }
            }
        }
    }
}

@Composable
private fun KayoHomeCaption(item: KayoHomeItem, modifier: Modifier, room: Dp, width: Dp, compact: Boolean,
    centered: Boolean, ink: Color, paper: Color, backdrop: HazeState, glass: Boolean, active: Boolean, onOpen: () -> Unit) {
    val density = LocalDensity.current
    val titleSize = when {
        centered -> if (compact) 23.sp else 30.sp
        compact -> if (room < 180.dp) 25.sp else 32.sp
        width >= 1080.dp -> 58.sp
        width >= 780.dp -> 46.sp
        else -> 36.sp
    }
    val leading = (titleSize.value * 1.12f).sp
    val gap = if (compact) 3.dp else 7.dp
    val line = with(density) { leading.toDp() }
    val noteLine = with(density) { 18.sp.toDp() }
    val actionHeight = maxOf(48.dp, noteLine + 20.dp)
    val twoLines = room >= actionHeight + line * 2 + noteLine * 2 + gap * 5
    val inline = !centered && room < actionHeight + line + gap
    val showContext = if (inline) room >= line + noteLine + gap else room >= actionHeight + line + noteLine + gap * 3
    val showDetail = showContext && room >= actionHeight + line + noteLine * 2 + gap * 4
    val localTime = remember(item.updatedAt) { item.updatedAt.takeIf { it > 0L }?.let(::kayoHomeActivityTime) }
    val detail = item.detail?.takeIf { localTime != null && it.isNotBlank() }
    val context = when {
        !centered && !showDetail && detail != null -> "${item.module.title}  ·  $detail"
        localTime != null -> "${item.module.title}  ·  $localTime"
        else -> item.detail ?: item.module.title
    }
    val alignment = if (centered) Alignment.CenterHorizontally else Alignment.Start
    val textAlign = if (centered) TextAlign.Center else TextAlign.Start
    val muted = lerp(ink, paper, .18f)
    val text: @Composable (Modifier) -> Unit = { area ->
        Column(area, horizontalAlignment = alignment, verticalArrangement = Arrangement.spacedBy(gap)) {
            if (showContext) Text(context, color = muted, style = MaterialTheme.typography.labelMedium,
                maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = textAlign)
            Text(item.title, Modifier.semantics { heading() }, color = ink,
                style = browseTitleStyle(titleSize, leading, FontWeight.Bold), maxLines = if (twoLines) 2 else 1,
                overflow = TextOverflow.Ellipsis, textAlign = textAlign)
            if (showDetail && detail != null) Text(detail, color = muted,
                style = if (compact) MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyMedium,
                maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = textAlign)
        }
    }
    val action: @Composable () -> Unit = {
        KayoHomeOpenAction(item, backdrop, glass, ink, compact, active, onOpen)
    }
    if (inline) {
        Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            text(Modifier.weight(1f, fill = false))
            action()
        }
    } else {
        Column(modifier, horizontalAlignment = alignment, verticalArrangement = Arrangement.spacedBy(if (compact) 5.dp else 13.dp)) {
            text(Modifier)
            action()
        }
    }
}

@Composable
private fun KayoHomeOpenAction(item: KayoHomeItem, backdrop: HazeState, glass: Boolean, ink: Color,
    compact: Boolean, active: Boolean, onOpen: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(24.dp)
    val buttonInk = if (ink == HomeNight) HomePaper else HomeNight
    Box {
        if (glass) LiquidGlassSurface(backdrop, Modifier.matchParentSize().padding(vertical = 4.dp),
            cornerRadius = 24.dp, role = GlassSurfaceRole.ARTWORK, interactionSource = interaction.takeIf { active }, elevation = 0.dp,
            surfaceColor = ink, contentColor = buttonInk, preferSource = true) {}
        KayoHomeFeedbackInk(buttonInk) {
            MotionButton(onClick = onOpen, modifier = kayoHomeFocusTarget("work:${item.key}", active, onOpen, interaction = interaction), enabled = active,
                shape = shape, interactionSource = interaction,
                colors = ButtonDefaults.buttonColors(containerColor = if (glass) Color.Transparent else ink,
                    contentColor = buttonInk, disabledContainerColor = if (glass) Color.Transparent else ink,
                    disabledContentColor = buttonInk.copy(alpha = .76f)),
                contentPadding = PaddingValues(horizontal = if (compact) 15.dp else 20.dp, vertical = if (compact) 6.dp else 10.dp)) {
                Text(item.actionLabel, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge)
                Icon(Icons.AutoMirrored.Outlined.ArrowForward, null, Modifier.padding(start = 8.dp).size(if (compact) 15.dp else 17.dp))
            }
        }
    }
}
