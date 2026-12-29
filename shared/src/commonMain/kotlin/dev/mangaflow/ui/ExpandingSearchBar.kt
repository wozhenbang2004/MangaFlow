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
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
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

// In a just-mounted overlay the input can already have dimensions before the host
// accepts focus. Retry only a failed handoff, for at most two frames, under the same owner.
internal suspend fun FocusRequester.requestSearchFocus(allowed: () -> Boolean): Boolean {
    repeat(3) { attempt ->
        if (attempt > 0) withFrameNanos { }
        if (!allowed()) return false
        try {
            if (requestFocus()) return true
        } catch (_: IllegalStateException) {
            // Placement and detachment can straddle a window resize.
        }
    }
    return false
}

/** Observe a real drag in the results, leaving pull-to-refresh, horizontal chips and flings alone. */
@Composable
internal fun Modifier.dismissSearchKeyboardOnScroll(enabled: Boolean): Modifier {
    if (!enabled || platformKind != PlatformKind.ANDROID) return this
    val keyboard = LocalSoftwareKeyboardController.current ?: return this
    val visible = searchKeyboardVisible()
    val slop = LocalViewConfiguration.current.touchSlop
    return nestedScroll(remember(keyboard, visible, slop) {
        object : NestedScrollConnection {
            var pending = visible
            var distance = 0f
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (!pending || source != NestedScrollSource.UserInput) return Offset.Zero
                distance = (distance - consumed.y).coerceAtLeast(0f)
                if (distance > slop) {
                    pending = false
                    keyboard.hide()
                }
                return Offset.Zero
            }
            override suspend fun onPreFling(available: Velocity): Velocity {
                distance = 0f
                return Velocity.Zero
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
    onSearch: (String) -> Unit,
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
    externalTrigger: Boolean = false,
    queryLimit: Int = Int.MAX_VALUE,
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
    val ownerQuery = if (expanded) query else retainedQuery
    val editor = remember(expanded, searchTarget, placeholder, queryLimit) {
        SearchEditBuffer(ownerQuery, queryLimit.coerceAtLeast(0))
    }
    val shown = editor.display(ownerQuery)
    val displayedQuery = shown.text
    val composing = shown.composition != null
    val escape = remember(editor, active, windowFocused) { mutableStateOf(false) }
    val transfer = remember(editor, active, windowFocused) { mutableStateOf<(() -> Boolean)?>(null) }
    SideEffect { editor.acknowledge(ownerQuery) }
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
    KeepSearchSceneStable(present)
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

    // A source chooser can temporarily take the desktop editor out of the focus tree. Capture
    // ownership before disabling the field. Result navigation and a dismissed IME stay untouched.
    val resumeEditor = expanded && !active && inputFocused && platformKind == PlatformKind.DESKTOP
    LaunchedEffect(expanded, active) {
        if (resumeEditor) focusPending = true
        if (!expanded || !active) {
            scopeExpanded = false
            editor.cancelComposition()
        }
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
        editor.cancelComposition()
        scopeExpanded = false
        keyboard?.hide()
        focus.clearFocus(force = true)
        onExpandedChange(false)
    }
    // The IME owns its first back. The next back previews this shell, not the route beneath it.
    val android = platformKind == PlatformKind.ANDROID
    val imeVisible = expanded && active && searchKeyboardVisible()
    BackHandler(android && imeVisible && !scopeExpanded) {
        if (keyboard != null) keyboard.hide() else dismiss()
    }
    BackHandler(active && expanded && !imeVisible && !scopeExpanded && composing) { editor.cancelComposition() }
    MotionBackHandler(active && expanded && !imeVisible && !scopeExpanded && !composing, state = back.takeIf { motion }, onBack = dismiss)
    MotionBackHandler(active && expanded && scopeExpanded, state = null, onBack = { scopeExpanded = false })

    // Only the overlay takes IME insets. The toolbar and browsing content keep their layout.
    val bounds = if (android) modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom))
        else modifier.imePadding()
    BoxWithConstraints(bounds.onKeyEvent { event ->
        if ((!android && platformKind != PlatformKind.DESKTOP) || !active || !expanded ||
            event.key != Key.Escape || event.isAltPressed || event.isMetaPressed || event.isCtrlPressed) {
            false
        } else if (event.type == KeyEventType.KeyDown) {
            escape.value = !editor.composing
            escape.value
        } else if (event.type == KeyEventType.KeyUp && escape.value) {
            escape.value = false
            if (!editor.composing) when {
                scopeExpanded -> scopeExpanded = false
                android && imeVisible && keyboard != null -> keyboard.hide()
                else -> dismiss()
            }
            true
        } else false
    }) {
        val endInset = 8.dp
        val availableWidth = (maxWidth - endInset).coerceAtLeast(44.dp)
        // Keep a 44dp cell per scope where a small split window can still fit the row.
        val scopeCells = when {
            !hasScope -> 0
            titleAndTagsOnly -> 2
            translationGroupAvailable -> 4
            else -> 3
        }
        val minPanelWidth = minOf(availableWidth, maxOf(inputEndInset + 16.dp + 64.dp, 52.dp + 44.dp * scopeCells))
        val desktopWorkspace = platformKind == PlatformKind.DESKTOP
        val panelLimit = when {
            desktopWorkspace -> 1100.dp
            android -> 632.dp
            else -> 448.dp
        }
        val panelWidth = if (android) minOf(availableWidth, panelLimit)
            else (maxWidth - 64.dp).coerceIn(minPanelWidth, minOf(availableWidth, panelLimit))
        // Keep the caret and scope in place while typing. The field reclaims the
        // clear slot in small windows and uses the IME's delete action there.
        val scale = density.fontScale.coerceAtLeast(1f)
        val textRoom = if (android) (54.dp * scale).coerceAtMost(92.dp) else 74.dp * scale
        val clearSlot = panelWidth >= inputEndInset + 60.dp + textRoom
        val lowerGap = if (android) ((maxHeight - 180.dp) * .08f).coerceIn(4.dp, 20.dp) else 20.dp
        val remaining = (maxHeight - inputHeight - lowerGap).coerceAtLeast(0.dp)
        val resultsRoom = when {
            desktopWorkspace -> minOf(remaining, maxHeight * .67f)
            android -> remaining
            else -> minOf(remaining, 360.dp)
        }
        // An empty title/author query is exactly the toolbar height, without an empty result gutter.
        val inputOnly = expanded && query.isBlank() && searchTarget != SearchTarget.TAG && !scopeCopyOnly && !showEmptyResults
        // The desktop trigger lives in another row. Showing a second growing button
        // made focus and hit testing follow a moving edge. Animate only this panel's ink.
        val fixedPanel = desktopWorkspace && externalTrigger && present
        val exposedWidth = remember(progress, panelWidth, fixedPanel) {
            derivedStateOf { if (fixedPanel) panelWidth else 44.dp + (panelWidth - 44.dp) * progress.value }
        }
        // The field is laid out at its final width from frame one. Even an empty field has its
        // caret at the far start, outside the reveal until only the start padding is clipped.
        LaunchedEffect(focusPending, focusRequest, expanded, active, inputPlaced, windowFocused,
            scopeExpanded, searchTarget, exposedWidth) {
            // TAG already opts out of automatic focus at creation and scope change.
            // Explicit clear/fill actions still return to that same field.
            if (focusPending && expanded && active && inputPlaced && windowFocused && !scopeExpanded) {
                snapshotFlow {
                    !back.gesturing && !back.completed && exposedWidth.value >= panelWidth - 12.dp
                }.first { it }
                val acquired = requester.requestSearchFocus {
                    focusPending && inputPlaced && !scopeExpanded && !back.gesturing && !back.completed
                }
                focusPending = false
                if (acquired) keyboard?.show()
            }
        }
        val closeScope = { scopeExpanded = false }
        if (expanded && active) Box(Modifier.fillMaxSize().padding(top = if (scopeExpanded || platformKind == PlatformKind.DESKTOP) 0.dp else 44.dp)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null,
                onClickLabel = if (scopeExpanded) "收起搜索范围" else "关闭搜索",
                onClick = if (scopeExpanded) closeScope else dismiss))

        val scopeInView by remember(exposedWidth, panelWidth, visibleForeground) {
            derivedStateOf {
                visibleForeground.value >= .8f && exposedWidth.value >= minOf(88.dp, panelWidth) && panelWidth > 44.dp
            }
        }
        val colors = MaterialTheme.colorScheme
        val editorActive = expanded && active && !scopeExpanded
        // Box measures the foreground first, then the glass at exactly that viewport size.
        // The IME and incoming results never feed last frame's height back into composition.
        Box(Modifier.align(Alignment.TopEnd).padding(end = endInset)) {
            LiquidGlassSurface(
                state = backdrop,
                modifier = Modifier.matchParentSize().graphicsLayer {
                    alpha = progress.value
                    compositingStrategy = CompositingStrategy.ModulateAlpha
                },
                surfaceShape = SearchShellShape,
                role = GlassSurfaceRole.SEARCH,
                // Caret placement, word selection and a press on the editor must not
                // refract or compress the results beneath the pointer.
                interactionSource = null,
                softCard = true,
                materialExpansion = { if (fixedPanel) 1f else progress.value },
            ) {}
            Box(Modifier.clip(SearchShellShape)
                .then(if (editorActive) Modifier.pointerInput(Unit) {} else Modifier)
                .layout { measurable, constraints ->
                    val fullWidth = panelWidth.roundToPx()
                    val rowHeight = inputHeight.roundToPx()
                    val content = measurable.measure(Constraints(
                        minWidth = fullWidth, maxWidth = fullWidth, maxHeight = rowHeight + resultsRoom.roundToPx()))
                    val liveWidth = exposedWidth.value.roundToPx().coerceIn(constraints.minWidth, constraints.maxWidth)
                    val fullHeight = if (inputOnly) rowHeight else content.height
                    val lowerEdge = if (fixedPanel) 1f else searchRevealWindow(progress.value, .24f, 1f)
                    val liveHeight = (44.dp + (fullHeight.toDp() - 44.dp) * lowerEdge).roundToPx()
                        .coerceIn(constraints.minHeight, constraints.maxHeight)
                    layout(liveWidth, liveHeight) {
                        // The optical shell may keep settling after the toolbar accepts taps again.
                        if (present && (expanded || visibleForeground.value > .02f))
                            content.placeRelative(liveWidth - content.width, 0)
                    }
                }
                .motionInputGate(expanded && active)
                .graphicsLayer { alpha = visibleForeground.value }) {
                Column(Modifier.width(panelWidth)
                    .semantics { paneTitle = placeholder }.pointerInput(Unit) {}
                    .dismissSearchKeyboardOnScroll(editorActive)
                    .drawWithCache {
                        val rowBottom = inputHeight.roundToPx().toFloat()
                        val top = rowBottom - 3.dp.toPx()
                        val edge = Brush.verticalGradient(listOf(colors.onSurface.copy(alpha = 0f),
                            colors.onSurface.copy(alpha = .055f)), startY = top, endY = rowBottom)
                        onDrawBehind {
                            if (!inputOnly && size.height > rowBottom) {
                                val gutter = minOf(16.dp.toPx(), size.width / 2f)
                                drawRect(edge, Offset(gutter, top), Size(size.width - 2f * gutter, rowBottom - top))
                            }
                        }
                    }) {
                    // Scope the persistent keyboard/accessibility focus cue to the input row,
                    // not the results. Other focus feedback still comes from the optical shell.
                    Row(Modifier.width(panelWidth).height(inputHeight)
                        .then(if (showInputOutline) Modifier.border(
                            if (access.increaseContrast) 2.dp else 1.5.dp,
                            colors.onSurface.copy(alpha = if (motion) .72f else 1f), SearchShellShape)
                            else Modifier)
                        .padding(start = 16.dp, end = inputEndInset),
                        verticalAlignment = Alignment.CenterVertically) {
                        BasicTextField(
                            value = shown,
                            onValueChange = { next ->
                                if (editorActive) editor.edit(next, onQuery)
                            },
                            enabled = editorActive,
                            interactionSource = searchInteraction,
                            singleLine = true,
                            textStyle = MaterialTheme.typography.titleMedium.copy(color = colors.onSurface, fontWeight = FontWeight.Medium),
                            cursorBrush = SolidColor(colors.primary),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = {
                                if (editorActive && (!editor.composing || android && imeVisible)) {
                                    // A soft keyboard can combine the final commit with its explicit Search action.
                                    // Desktop Enter still belongs to a pending candidate selection.
                                    if (editor.composing) editor.edit(editor.value.copy(composition = null), onQuery)
                                    val submitted = editor.value.text
                                    if (!desktopWorkspace) {
                                        keyboard?.hide()
                                        focus.clearFocus(force = true)
                                    }
                                    if (submitted.isNotBlank()) onSearch(submitted)
                                }
                            }),
                            modifier = Modifier.weight(1f).fillMaxHeight()
                                .focusRequester(requester)
                                .onPreviewKeyEvent { event ->
                                    if (!editorActive || imeVisible || editor.composing ||
                                        event.isCtrlPressed || event.isAltPressed || event.isMetaPressed) {
                                        transfer.value = null
                                        false
                                    } else if (event.key == Key.F6) {
                                        // Only a complete F6 gesture initiated in this editor may change panes.
                                        if (event.type == KeyEventType.KeyDown) {
                                            transfer.value = resultFocus.results
                                            transfer.value != null
                                        } else if (event.type == KeyEventType.KeyUp) {
                                            val target = transfer.value
                                            transfer.value = null
                                            target != null && target === resultFocus.results && target()
                                        } else false
                                    } else event.type == KeyEventType.KeyDown && event.key == Key.DirectionDown &&
                                        !event.isShiftPressed && resultFocus.results?.invoke() == true
                                }
                                .onFocusChanged {
                                    inputFocused = it.isFocused
                                    resultFocus.editing = it.isFocused
                                    if (it.isFocused) focusPending = false else transfer.value = null
                                }
                                .onPlaced { inputPlaced = it.size.width > 0 && it.size.height > 0 }
                                .semantics { contentDescription = placeholder },
                            decorationBox = { input ->
                                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterStart) {
                                    if (displayedQuery.isEmpty()) Text(placeholder,
                                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Medium),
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
                            val exposed by remember(amount, visibleForeground) {
                                derivedStateOf { amount.value >= .5f && visibleForeground.value >= .8f }
                            }
                            Box(Modifier.size(44.dp).graphicsLayer {
                                alpha = amount.value
                                scaleX = .88f + .12f * alpha
                                scaleY = scaleX
                            }.motionInputGate(visible && exposed),
                                contentAlignment = Alignment.Center) {
                                val showClear by remember(amount) { derivedStateOf { amount.value > 0f } }
                                if (visible || showClear) MotionIconButton({
                                    if (visible && exposed) {
                                        editor.replace("", onQuery)
                                        focusPending = true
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
                    val fill: (String) -> Unit = { value ->
                        if (editorActive) {
                            editor.replace(value, onQuery)
                            focusPending = true
                        }
                    }
                    CompositionLocalProvider(LocalDesktopSearchFocus provides resultFocus, LocalSearchFill provides fill) {
                        results(if (present) resultsRoom else 0.dp, editorActive)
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
                            editor.cancelComposition()
                            focusPending = inputFocused && (desktopWorkspace || imeVisible && (android || focusInputOnExpand))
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
            modifier = Modifier.align(Alignment.TopEnd).padding(end = endInset).size(44.dp)
                .then(if (externalTrigger) Modifier.graphicsLayer { alpha = visibleForeground.value } else Modifier)
                .semantics {
                    contentDescription = if (expanded) "关闭搜索" else collapsedLabel
                        ?: if (searchTarget == null) placeholder else "搜索漫画、作者"
                    stateDescription = if (expanded) "已展开" else "已收起"
                },
        ) {
            val ink = if (active && motion && triggerHovered) colors.primary else LocalContentColor.current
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

