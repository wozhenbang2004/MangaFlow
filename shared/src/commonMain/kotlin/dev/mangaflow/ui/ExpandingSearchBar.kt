package dev.mangaflow.ui

import dev.mangaflow.ui.platform.*

import dev.mangaflow.platform.*

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.runtime.derivedStateOf
import androidx.compose.ui.platform.LocalWindowInfo
import dev.mangaflow.ui.motion.BackHandler
import dev.mangaflow.ui.motion.MotionBackHandler
import dev.mangaflow.ui.motion.MotionBackState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.rememberTransition
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ClearAll
import androidx.compose.material3.Icon
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.glass.LocalGlassAccessibilitySettings
import dev.mangaflow.data.SearchTarget
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import dev.mangaflow.ui.glass.GlassFinish
import dev.mangaflow.ui.glass.LocalGlassFinish
import dev.mangaflow.ui.motion.LocalMotionEnabled
import dev.mangaflow.ui.motion.LocalTouchExplorationEnabled
import dev.mangaflow.ui.motion.MangaMotion
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.motionFocusVisible
import dev.mangaflow.ui.motion.motionInputGate
import dev.mangaflow.ui.motion.rememberKeyboardNavigation
import kotlinx.coroutines.flow.first

// Keep IME animation pixels in layout. Search and the landscape dock need only the two edges.
@Composable
internal fun searchKeyboardVisible(): Boolean {
    val ime = WindowInsets.ime
    val density = LocalDensity.current
    return remember(ime, density) { derivedStateOf { ime.getBottom(density) > 0 } }.value
}

// Keep the active find layer in charge of Back while the IME animates out.
@Composable
internal fun SearchLayerBackHandler(enabled: Boolean, onBack: () -> Unit) {
    val keyboard = LocalSoftwareKeyboardController.current
    val ime = enabled && platformKind == PlatformKind.ANDROID && searchKeyboardVisible()
    BackHandler(enabled) {
        if (ime && keyboard != null) keyboard.hide() else onBack()
    }
}

// A restored field keeps its query, but only an explicit opening should summon Android's IME.
@Composable
internal fun rememberSearchInputRequest(open: Boolean, request: Int, autofocus: Boolean): MutableState<Boolean> =
    if (platformKind == PlatformKind.ANDROID) {
        rememberSaveable(open, request, autofocus) { mutableStateOf(open && autofocus) }
    } else remember(open, request, autofocus) { mutableStateOf(open && autofocus) }

/** Observe a real drag in the results, leaving pull-to-refresh, horizontal chips and flings alone. */
@Composable
internal fun Modifier.dismissSearchKeyboardOnScroll(enabled: Boolean): Modifier {
    if (!enabled || platformKind != PlatformKind.ANDROID) return this
    val keyboard = LocalSoftwareKeyboardController.current ?: return this
    val visible = searchKeyboardVisible()
    return nestedScroll(remember(keyboard, visible) {
        object : NestedScrollConnection {
            var pending = visible
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (pending && source == NestedScrollSource.UserInput && consumed.y < 0f) {
                    pending = false
                    keyboard.hide()
                }
                return Offset.Zero
            }
        }
    })
}

private val SearchShellShape = RoundedCornerShape(24.dp)

private fun searchRevealWindow(progress: Float, from: Float, to: Float): Float {
    val t = ((progress - from) / (to - from)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

/**
 * beUI Morphing Search: one root-level shell, with a separately revealed, full-size foreground.
 * The fixed right anchor and inset reveal also follow its Morph Popover. See THIRD_PARTY_NOTICES.
 */
@Composable
internal fun ExpandingSearchBar(
    expanded: Boolean,
    query: String,
    active: Boolean,
    backdrop: HazeState,
    onExpandedChange: (Boolean) -> Unit,
    onPresenceChange: (Boolean) -> Unit,
    onForegroundState: (State<Float>) -> Unit,
    onQuery: (String) -> Unit,
    onSearch: () -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "搜索",
    searchTarget: SearchTarget? = null,
    scopeCopyOnly: Boolean = false,
    onSearchTarget: (SearchTarget) -> Unit = {},
    translationGroupAvailable: Boolean = true,
    showEmptyResults: Boolean = false,
    focusInputOnExpand: Boolean = true,
    titleAndTagsOnly: Boolean = false,
    collapsedLabel: String? = null,
    // Kept for existing callers; the search material is now shared across compact and full input.
    @Suppress("UNUSED_PARAMETER") subtleCompactInputGlass: Boolean = false,
    focusRequest: Int = 0,
    results: @Composable (maxHeight: Dp, active: Boolean) -> Unit,
) {
    val access = LocalGlassAccessibilitySettings.current
    val finish = LocalGlassFinish.current
    val motion = LocalMotionEnabled.current && !LocalTouchExplorationEnabled.current &&
        !access.reduceTransparency && !access.increaseContrast && finish != GlassFinish.SOLID
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    val density = LocalDensity.current
    val requester = remember { FocusRequester() }
    val resultFocus = remember { DesktopSearchFocus() }
    DisposableEffect(resultFocus, expanded, active) {
        if (expanded && active) resultFocus.field = requester
        onDispose { if (resultFocus.field === requester) resultFocus.field = null }
    }
    val back = remember { MotionBackState() }
    val windowFocused = LocalWindowInfo.current.isWindowFocused
    val searchInteraction = remember { MutableInteractionSource() }
    val triggerInteraction = remember { MutableInteractionSource() }
    val triggerHovered by triggerInteraction.collectIsHoveredAsState()
    var retainedQuery by remember { mutableStateOf(query) }
    var inputFocused by remember { mutableStateOf(false) }
    var inputPlaced by remember { mutableStateOf(false) }
    // Keep the trigger fixed while allowing room for larger text below it.
    val inputHeight = with(density) { maxOf(44.dp, 24.sp.toDp() + 12.dp) }
    var foregroundHeight by remember { mutableStateOf(inputHeight) }
    var scopeExpanded by remember { mutableStateOf(false) }
    val keyboardNavigation = rememberKeyboardNavigation()
    val keyboardFocusVisible = if (platformKind == PlatformKind.DESKTOP) motionFocusVisible(inputFocused)
        else keyboardNavigation()
    val showInputOutline = inputFocused && expanded && active && !scopeExpanded &&
        (!motion || keyboardFocusVisible)
    // A window resize or a return from another app must not reopen a dismissed keyboard.
    var focusPending by rememberSearchInputRequest(expanded, focusRequest,
        focusInputOnExpand && searchTarget != SearchTarget.TAG)
    val hasScope = searchTarget != null
    val inputEndInset = if (hasScope) 88.dp else 44.dp
    val displayedQuery = if (expanded) query else retainedQuery
    // Desktop triggers live outside the overlay. Start a newly mounted search at its trigger too.
    val visibility = remember { MutableTransitionState(false) }
    visibility.targetState = expanded
    val shell = rememberTransition(visibility, label = "search-shell")
    val reveal = shell.animateFloat(
        transitionSpec = {
            if (motion) spring(maxOf(1f, MangaMotion.SearchDamping), MangaMotion.SearchStiffness) else snap()
        }, label = "search-morph",
    ) { if (it) 1f else 0f }
    val present = expanded || shell.currentState || shell.targetState || shell.isRunning
    val backRemaining = remember(back, motion) {
        derivedStateOf { if (motion) 1f - back.progress.value.coerceIn(0f, 1f) else 1f }
    }
    val progress = remember(reveal, backRemaining) {
        derivedStateOf { (reveal.value * backRemaining.value).coerceIn(0f, 1f) }
    }
    val visibleForeground = remember(progress) {
        derivedStateOf { searchRevealWindow(progress.value, .10f, .82f) }
    }
    val obscuredToolbar = remember(progress) {
        derivedStateOf { searchRevealWindow(progress.value, 0f, .50f) }
    }
    SideEffect {
        if (expanded) retainedQuery = query
        onPresenceChange(present)
        // The stationary toolbar can return as soon as the last visible ink clears the trigger.
        onForegroundState(obscuredToolbar)
    }

    LaunchedEffect(expanded, active) {
        if (!expanded || !active) scopeExpanded = false
        if ((!expanded || !active) && inputFocused) {
            keyboard?.hide()
            focus.clearFocus(force = true)
        }
    }
    LaunchedEffect(present) {
        if (!present) {
            back.settling?.cancel()
            back.completed = false
            back.progress.snapTo(0f)
        }
    }
    val dismiss = {
        scopeExpanded = false
        keyboard?.hide()
        focus.clearFocus(force = true)
        onExpandedChange(false)
    }
    // The IME owns its first back. The next back previews this shell, not the route beneath it.
    val android = platformKind == PlatformKind.ANDROID
    val imeVisible = expanded && active && searchKeyboardVisible()
    MotionBackHandler(active && expanded && !imeVisible && !scopeExpanded, state = back.takeIf { motion }, onBack = dismiss)
    MotionBackHandler(active && expanded && scopeExpanded, state = null, onBack = { scopeExpanded = false })

    // Only the overlay takes IME insets. The toolbar and browsing content keep their layout.
    val bounds = if (android) modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom))
        else modifier.imePadding()
    BoxWithConstraints(bounds.onKeyEvent { event ->
        if ((!android && platformKind != PlatformKind.DESKTOP) || !active || !expanded ||
            event.key != Key.Escape || event.isAltPressed || event.isMetaPressed || event.isCtrlPressed) {
            false
        } else {
            if (event.type == KeyEventType.KeyUp) {
                when {
                    scopeExpanded -> scopeExpanded = false
                    android && imeVisible -> keyboard?.hide()
                    else -> dismiss()
                }
            }
            true
        }
    }) {
        val endInset = 8.dp
        val availableWidth = (maxWidth - endInset).coerceAtLeast(44.dp)
        val minPanelWidth = minOf(availableWidth, inputEndInset + 16.dp + 64.dp)
        val desktopWorkspace = platformKind == PlatformKind.DESKTOP
        val panelLimit = when {
            desktopWorkspace -> 1100.dp
            android -> 632.dp
            else -> 448.dp
        }
        val panelWidth = (maxWidth - 64.dp).coerceIn(minPanelWidth, minOf(availableWidth, panelLimit))
        // Keep the caret and scope in place while typing. The field reclaims the
        // clear slot in small windows and uses the IME's delete action there.
        val scale = density.fontScale.coerceAtLeast(1f)
        val textRoom = if (android) (54.dp * scale).coerceAtMost(92.dp) else 74.dp * scale
        val clearSlot = panelWidth >= inputEndInset + 60.dp + textRoom
        val lowerGap = if (android) ((maxHeight - 180.dp) * .08f).coerceIn(4.dp, 20.dp) else 20.dp
        val remaining = (maxHeight - inputHeight - lowerGap).coerceAtLeast(0.dp)
        val resultsRoom = when {
            desktopWorkspace -> minOf(remaining, maxHeight * .67f)
            android -> minOf(remaining, (maxHeight * .68f).coerceIn(360.dp, 620.dp))
            else -> minOf(remaining, 360.dp)
        }
        // An empty title/author query is exactly the toolbar height, without an empty result gutter.
        val inputOnly = expanded && query.isBlank() && searchTarget != SearchTarget.TAG && !scopeCopyOnly && !showEmptyResults
        val panelHeight = if (inputOnly) inputHeight else foregroundHeight.coerceIn(inputHeight, inputHeight + resultsRoom)
        // Only incoming results change the fully open height. A single reversible extension
        // owns the trigger, horizontal opening, lower edge and real pointer clipping.
        val contentHeight = animateDpAsState(panelHeight,
            if (motion) tween(MangaMotion.Content, easing = MangaMotion.EnterEasing) else snap(),
            label = "search-results-height")
        val exposedWidth = remember(progress, panelWidth) {
            derivedStateOf { 44.dp + (panelWidth - 44.dp) * progress.value }
        }
        // Measure the glass and its clipped foreground from the same live dimensions.
        val shellBounds = Modifier.layout { measurable, constraints ->
            val w = exposedWidth.value.roundToPx().coerceIn(constraints.minWidth, constraints.maxWidth)
            // Only the lower edge grows. The field and the close target never bounce with the results.
            val lowerEdge = searchRevealWindow(progress.value, .24f, 1f)
            val h = (44.dp + (contentHeight.value - 44.dp) * lowerEdge).roundToPx()
                .coerceIn(constraints.minHeight, constraints.maxHeight)
            val child = measurable.measure(Constraints.fixed(w, h))
            layout(w, h) { child.place(0, 0) }
        }
        val requiredTextWidth = minOf(96.dp, (panelWidth - inputEndInset -
            if (clearSlot) 60.dp else 16.dp).coerceAtLeast(0.dp))
        LaunchedEffect(focusPending, focusRequest, active, inputPlaced, windowFocused, scopeExpanded, searchTarget, exposedWidth,
            inputEndInset, requiredTextWidth) {
            if (focusPending && active && inputPlaced && windowFocused && !scopeExpanded &&
                searchTarget != SearchTarget.TAG && requiredTextWidth > 0.dp) {
                snapshotFlow {
                    !back.gesturing && !back.completed && exposedWidth.value - inputEndInset >= requiredTextWidth
                }.first { it }
                if (requester.requestFocus()) {
                    focusPending = false
                    keyboard?.show()
                }
            }
        }
        val closeScope = { scopeExpanded = false }
        if (expanded && active) Box(Modifier.fillMaxSize().padding(top = if (scopeExpanded || platformKind == PlatformKind.DESKTOP) 0.dp else 44.dp)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null,
                onClickLabel = if (scopeExpanded) "收起搜索范围" else "关闭搜索",
                onClick = if (scopeExpanded) closeScope else dismiss))

        // This shell never belongs to the toolbar's measurement or to its own Haze source.
        LiquidGlassSurface(
            state = backdrop,
            modifier = Modifier.align(Alignment.TopEnd).padding(end = endInset).then(shellBounds)
                .graphicsLayer {
                    alpha = progress.value
                    compositingStrategy = CompositingStrategy.ModulateAlpha
                },
            surfaceShape = SearchShellShape,
            role = GlassSurfaceRole.SEARCH,
            interactionSource = if (expanded && active) searchInteraction else null,
            softCard = true,
            materialExpansion = { progress.value },
        ) {}

        val scopeInView by remember(exposedWidth, panelWidth) {
            derivedStateOf { exposedWidth.value >= minOf(88.dp, panelWidth) && panelWidth > 44.dp }
        }
        val scheme = MaterialTheme.colorScheme
        Box(Modifier.align(Alignment.TopEnd).padding(end = endInset).then(shellBounds).clip(SearchShellShape)
            .then(if (expanded && active && !scopeExpanded) Modifier.pointerInput(Unit) {} else Modifier)) {
            // Keep the full results measured at their final width. A real end-aligned viewport
            // reveals the text, rows and scope together and clips their pointer bounds in RTL too.
            Box(Modifier.align(Alignment.TopEnd).clipToBounds()
                .layout { measurable, constraints ->
                    val fullWidth = panelWidth.roundToPx()
                    val content = measurable.measure(Constraints(
                        minWidth = fullWidth, maxWidth = fullWidth, maxHeight = (inputHeight + resultsRoom).roundToPx()))
                    val liveWidth = exposedWidth.value.roundToPx().coerceAtMost(constraints.maxWidth)
                    layout(liveWidth, constraints.maxHeight) {
                        // The optical shell may keep settling after the toolbar accepts taps again.
                        if (present && (expanded || visibleForeground.value > .02f))
                            content.placeRelative(liveWidth - content.width, 0)
                    }
                }
                .motionInputGate(expanded && active)
                .graphicsLayer { alpha = visibleForeground.value }) {
                Column(Modifier.width(panelWidth).heightIn(max = inputHeight + resultsRoom)
                    .onSizeChanged { foregroundHeight = with(density) { it.height.toDp() } }
                    .semantics { paneTitle = placeholder }.pointerInput(Unit) {}
                    .dismissSearchKeyboardOnScroll(expanded && active && !scopeExpanded)) {
                    val colors = MaterialTheme.colorScheme
                    val hasResults = !inputOnly && foregroundHeight > inputHeight
                    // Scope the persistent keyboard/accessibility focus cue to the input row,
                    // not the results. Other focus feedback still comes from the optical shell.
                    Row(Modifier.width(panelWidth).height(inputHeight)
                        .then(if (showInputOutline) Modifier.border(
                            if (access.increaseContrast) 2.dp else 1.5.dp,
                            colors.onSurface.copy(alpha = if (motion) .72f else 1f), SearchShellShape)
                            else Modifier)
                        .drawWithCache {
                        val edge = Brush.verticalGradient(listOf(colors.onSurface.copy(alpha = 0f),
                            colors.onSurface.copy(alpha = .055f)), startY = size.height - 3.dp.toPx(), endY = size.height)
                        onDrawBehind {
                            if (hasResults) {
                                val gutter = minOf(16.dp.toPx(), size.width / 2f)
                                drawRect(edge, Offset(gutter, size.height - 3.dp.toPx()),
                                    Size(size.width - 2f * gutter, 3.dp.toPx()))
                            }
                        }
                    }.padding(start = 16.dp, end = inputEndInset),
                        verticalAlignment = Alignment.CenterVertically) {
                        BasicTextField(
                            value = displayedQuery,
                            onValueChange = { if (expanded && active) onQuery(it) },
                            enabled = expanded && active && !scopeExpanded,
                            interactionSource = searchInteraction,
                            singleLine = true,
                            textStyle = MaterialTheme.typography.titleMedium.copy(color = colors.onSurface, fontWeight = FontWeight.Medium),
                            cursorBrush = SolidColor(colors.primary),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = {
                                if (platformKind != PlatformKind.DESKTOP) {
                                    keyboard?.hide()
                                    focus.clearFocus(force = true)
                                }
                                if (expanded && active && query.isNotBlank()) onSearch()
                            }),
                            modifier = Modifier.weight(1f).fillMaxHeight().desktopSearchPaneKey(if (android && imeVisible) null else resultFocus.results)
                                .focusRequester(requester)
                                .onPreviewKeyEvent { event ->
                                    !imeVisible && expanded && active && !scopeExpanded &&
                                        event.type == KeyEventType.KeyDown && event.key == Key.DirectionDown &&
                                        !event.isCtrlPressed && !event.isAltPressed && !event.isMetaPressed &&
                                        !event.isShiftPressed && resultFocus.results?.invoke() == true
                                }
                                .onFocusChanged {
                                    inputFocused = it.isFocused
                                    if (it.isFocused) focusPending = false
                                }
                                .onPlaced { inputPlaced = true }
                                .semantics { contentDescription = placeholder },
                            decorationBox = { input ->
                                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterStart) {
                                    if (displayedQuery.isEmpty()) Text(placeholder,
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = colors.onSurfaceVariant,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    input()
                                }
                            },
                        )
                        if (clearSlot) {
                            val canClear = displayedQuery.isNotEmpty() && !scopeExpanded
                            val visible = expanded && active && canClear
                            val amount = animateFloatAsState(
                                if (canClear) 1f else 0f,
                                if (motion) tween(MangaMotion.Quick) else snap(),
                                label = "query-clear")
                            Box(Modifier.size(44.dp).graphicsLayer {
                                alpha = amount.value
                                scaleX = .88f + .12f * alpha
                                scaleY = scaleX
                            }.then(if (visible) Modifier else Modifier.clearAndSetSemantics { }),
                                contentAlignment = Alignment.Center) {
                                val showClear by remember(amount) { derivedStateOf { amount.value > 0f } }
                                if (visible || showClear) MotionIconButton({
                                    if (visible) {
                                        onQuery("")
                                        if (requester.requestFocus()) keyboard?.show()
                                    }
                                }, Modifier.size(44.dp), enabled = visible, tooltip = "清除关键词") {
                                    if (density.fontScale <= 1.45f) {
                                        Text("清空", style = MaterialTheme.typography.labelMedium,
                                            modifier = Modifier.clearAndSetSemantics { contentDescription = "清除关键词" },
                                            color = colors.primary, maxLines = 1)
                                    } else Icon(Icons.Outlined.ClearAll, "清除关键词", Modifier.size(18.dp),
                                        tint = colors.onSurfaceVariant)
                                }
                            }
                        }
                    }
                    CompositionLocalProvider(LocalDesktopSearchFocus provides resultFocus) {
                        results(if (present) resultsRoom else 0.dp, expanded && active && !scopeExpanded)
                    }
                }
                if (scopeExpanded && expanded && active) Box(Modifier.matchParentSize()
                    .pointerInput(Unit) { detectTapGestures { closeScope() } })
                if (searchTarget != null && present) SearchScopeControl(
                    target = searchTarget, expanded = scopeExpanded,
                    enabled = expanded && active && scopeInView, copyOnly = scopeCopyOnly,
                    translationGroupAvailable = translationGroupAvailable,
                    titleAndTagsOnly = titleAndTagsOnly,
                    backdrop = backdrop, maxWidth = (panelWidth - 52.dp).coerceAtLeast(36.dp),
                    onExpandedChange = {
                        if (it) {
                            if (inputFocused && imeVisible && (android || focusInputOnExpand)) focusPending = true
                            keyboard?.hide()
                            focus.clearFocus(force = true)
                        }
                        scopeExpanded = it
                    },
                    onTarget = { target ->
                        if (target != searchTarget) focusPending = (android || focusInputOnExpand) && target != SearchTarget.TAG
                        onSearchTarget(target)
                    },
                    modifier = Modifier.align(Alignment.TopEnd).padding(end = 44.dp)
                        .motionInputGate(expanded && active && scopeInView),
                )
            }
        }
        MotionIconButton(
            onClick = { if (expanded) dismiss() else onExpandedChange(true) },
            enabled = active,
            interactionSource = triggerInteraction,
            modifier = Modifier.align(Alignment.TopEnd).padding(end = 8.dp).size(44.dp)
                .semantics {
                    contentDescription = if (expanded) "关闭搜索" else collapsedLabel
                        ?: if (searchTarget == null) placeholder else "搜索漫画、作者"
                    stateDescription = if (expanded) "已展开" else "已收起"
                },
        ) {
            val ink = if (active && motion && triggerHovered) scheme.primary else LocalContentColor.current
            CompositionLocalProvider(LocalContentColor provides ink) { SearchTriggerGlyph(progress) }
        }
    }
}

/** The magnifier's ring folds into one arm of the close mark, including during a back swipe. */
@Composable
private fun SearchTriggerGlyph(progress: State<Float>) {
    val ink = LocalContentColor.current
    Canvas(Modifier.size(22.dp)) {
        val t = searchRevealWindow(progress.value, 0f, .83f)
        val c = 9.5f + 2.5f * t
        val radius = 6.45f + 2.15f * t
        val thickness = 6.45f * (1f - t)
        val stroke = 2f
        scale(size.width / 24f, size.height / 24f, Offset.Zero) {
            rotate(45f, Offset(c, c)) {
                if (thickness > .12f) drawOval(ink, Offset(c - radius, c - thickness),
                    Size(2f * radius, 2f * thickness), style = Stroke(stroke))
                else drawLine(ink, Offset(c - radius, c), Offset(c + radius, c), stroke, StrokeCap.Round)
                val tip = radius + 6.4f * (1f - t)
                if (tip > radius) drawLine(ink, Offset(c + radius, c), Offset(c + tip, c), stroke, StrokeCap.Round)
                val cross = 8.6f * searchRevealWindow(t, .32f, 1f)
                if (cross > 0f) drawLine(ink, Offset(c, c - cross), Offset(c, c + cross), stroke, StrokeCap.Round)
            }
        }
    }
}

