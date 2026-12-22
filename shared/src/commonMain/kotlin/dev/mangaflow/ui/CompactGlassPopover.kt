package dev.mangaflow.ui

import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.rememberTransition
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import dev.chrisbanes.haze.HazeState
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import dev.mangaflow.ui.motion.LocalMotionEnabled
import dev.mangaflow.ui.motion.LocalPlatformAccessibilityPreferences
import dev.mangaflow.ui.motion.MotionSwap
import dev.mangaflow.ui.motion.anchoredMenuReveal
import dev.mangaflow.ui.motion.surfaceReveal
import dev.mangaflow.ui.motion.motionInputGate
import dev.mangaflow.ui.motion.motionPress
import dev.mangaflow.ui.motion.desktopGlyphMotion

private val DesktopMenuRowHeight = 34.dp
private val DesktopMenuInset = 5.dp

/** Reuse DetailCommentFilter's retained glass presence for compact contextual action menus. */
@Composable
internal fun CompactGlassPopover(
    visible: Boolean,
    backdrop: HazeState?,
    onDismiss: () -> Unit,
    onPresenceChange: (Boolean) -> Unit = {},
    aboveAnchor: Boolean = false,
    maximumWidth: Dp = 264.dp,
    alignToStart: Boolean = false,
    maximumHeight: Dp = Dp.Infinity,
    scrollContent: Boolean = true,
    pointerAnchor: IntOffset? = null,
    sizeToContent: Boolean = false,
    onPopupShortcut: ((KeyEvent) -> Boolean)? = null,
    focusable: Boolean = true,
    panelModifier: Modifier = Modifier,
    glassRole: GlassSurfaceRole = GlassSurfaceRole.POPOVER,
    actionNavigation: Boolean = false,
    initialRevealWidth: Dp? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val motion = LocalMotionEnabled.current
    val desktop = platformKind == PlatformKind.DESKTOP
    val compact = desktop && !LocalPlatformAccessibilityPreferences.current.touchExploration
    val density = LocalDensity.current
    val direction = LocalLayoutDirection.current
    val presence = remember { MutableTransitionState(false) }
    presence.targetState = visible
    val transition = rememberTransition(presence, label = "anchored-popover")
    val reveal = transition.surfaceReveal(motion, compact = true)
    val present = presence.currentState || presence.targetState || !presence.isIdle
    val reportPresence by rememberUpdatedState(onPresenceChange)
    var origin by remember(direction, aboveAnchor, alignToStart, pointerAnchor) {
        mutableStateOf(TransformOrigin(
            if ((direction == LayoutDirection.Ltr) == alignToStart) 0f else 1f,
            if (aboveAnchor) 1f else 0f))
    }
    SideEffect { reportPresence(present) }
    DisposableEffect(Unit) { onDispose { reportPresence(false) } }
    if (!present) return
    var anchorRoom by remember { mutableIntStateOf(Int.MAX_VALUE) }
    val position = remember(density, aboveAnchor, alignToStart, pointerAnchor, compact) {
        val gap = with(density) {
            when {
                !compact -> 8.dp
                pointerAnchor != null -> 2.dp
                else -> 4.dp
            }.roundToPx()
        }
        val margin = with(density) { (if (compact) 8.dp else 12.dp).roundToPx() }
        val minimumListHeight = with(density) {
            (if (compact) (DesktopMenuRowHeight + DesktopMenuInset) * 2 else 96.dp).roundToPx()
        }
        object : PopupPositionProvider {
            override fun calculatePosition(
                anchorBounds: IntRect,
                windowSize: IntSize,
                layoutDirection: LayoutDirection,
                popupContentSize: IntSize,
            ): IntOffset {
                val ltr = layoutDirection == LayoutDirection.Ltr
                val cursorX = pointerAnchor?.let { anchorBounds.left + it.x }
                val cursorY = pointerAnchor?.let { anchorBounds.top + it.y }
                val x = if (cursorX != null) {
                    val right = windowSize.width - margin - cursorX
                    val left = cursorX - margin
                    val growRight = when {
                        ltr && right >= popupContentSize.width -> true
                        !ltr && left >= popupContentSize.width -> false
                        else -> right >= left
                    }
                    if (growRight) cursorX else cursorX - popupContentSize.width
                } else if (ltr == alignToStart) anchorBounds.left else anchorBounds.right - popupContentSize.width
                val below = (cursorY ?: anchorBounds.bottom) + gap
                val above = (cursorY ?: anchorBounds.top) - gap
                val spaceAbove = (above - margin).coerceAtLeast(0)
                val spaceBelow = (windowSize.height - below - margin).coerceAtLeast(0)
                val largerSpace = maxOf(spaceAbove, spaceBelow)
                // A roomy window can keep a scrolling menu clear of its trigger.
                // In a short window both sides may be too small even for two actions.
                anchorRoom = if (largerSpace >= minimumListHeight) largerSpace
                    else (windowSize.height - 2 * margin).coerceAtLeast(1)
                val placeAbove = when {
                    aboveAnchor && popupContentSize.height <= spaceAbove -> true
                    !aboveAnchor && popupContentSize.height <= spaceBelow -> false
                    spaceAbove != spaceBelow -> spaceAbove > spaceBelow
                    else -> aboveAnchor
                }
                val desiredY = if (placeAbove) above - popupContentSize.height else below
                val placedX = x.coerceIn(margin, (windowSize.width - popupContentSize.width - margin).coerceAtLeast(margin))
                val placedY = desiredY.coerceIn(margin, (windowSize.height - popupContentSize.height - margin).coerceAtLeast(margin))
                origin = TransformOrigin(
                    (((cursorX ?: anchorBounds.center.x) - placedX).toFloat() / popupContentSize.width.coerceAtLeast(1)).coerceIn(0f, 1f),
                    (((cursorY ?: anchorBounds.center.y) - placedY).toFloat() / popupContentSize.height.coerceAtLeast(1)).coerceIn(0f, 1f),
                )
                return IntOffset(placedX, placedY)
            }
        }
    }
    Popup(popupPositionProvider = position, onDismissRequest = { if (visible) onDismiss() },
        properties = PopupProperties(focusable = visible && focusable)) {
        val shortcutFocus = remember { FocusRequester() }
        val handlesShortcuts = onPopupShortcut != null
        // Opt in only for vertical command lists, so embedded text fields,
        // sliders and radio groups retain their native arrow-key behavior.
        val listKeys = compact && actionNavigation && focusable
        val focus = LocalFocusManager.current
        LaunchedEffect(visible, handlesShortcuts, listKeys) {
            if (visible && (handlesShortcuts || listKeys)) {
                withFrameNanos { }
                shortcutFocus.requestFocus()
            }
        }
        val shortcutInput = if (handlesShortcuts || listKeys) {
            Modifier.onPreviewKeyEvent { event ->
                when {
                    !visible -> false
                    onPopupShortcut?.invoke(event) == true -> true
                    !listKeys || event.type != KeyEventType.KeyDown -> false
                    else -> when (event.key) {
                        Key.DirectionUp -> focus.moveFocus(FocusDirection.Previous)
                        Key.DirectionDown -> focus.moveFocus(FocusDirection.Next)
                        Key.Escape, Key.Tab -> { onDismiss(); true }
                        else -> false
                    }
                }
            }.focusRequester(shortcutFocus)
                .then(if (listKeys) Modifier.focusGroup() else Modifier.focusable(enabled = visible))
        } else Modifier
        val sideRoom = if (compact) 16.dp else if (sizeToContent) 24.dp else 48.dp
        val limit = (LocalMangaWindow.current.width - sideRoom).coerceAtLeast(1.dp).coerceAtMost(maximumWidth)
        val minWidth = if (compact) 124.dp else 164.dp
        val width = if (sizeToContent) Modifier.widthIn(min = minOf(minWidth, limit), max = limit).width(IntrinsicSize.Max)
            else Modifier.width(limit)
        // Navigation with a live source keeps its lens. Detached menus use the same
        // desktop surface even when no source was registered by their owning pane.
        val desktopMenu = desktop && (glassRole == GlassSurfaceRole.POPOVER || backdrop == null)
        val radius = if (desktopMenu) DesktopFloatKind.Menu.radius else 18.dp
        val surface = width.motionInputGate(visible).then(panelModifier)
            .anchoredMenuReveal(reveal, radius, initialRevealWidth) { origin }
        val body: @Composable () -> Unit = {
            val windowHeight = (LocalMangaWindow.current.height - (if (compact) 16.dp else 64.dp)).coerceAtLeast(1.dp)
            val height = if (scrollContent) minOf(windowHeight, maximumHeight, with(density) { anchorRoom.toDp() })
                else minOf(windowHeight, maximumHeight)
            val bounds = shortcutInput.heightIn(max = height.coerceAtLeast(1.dp))
            val padding = if (compact && sizeToContent) DesktopMenuInset else 7.dp
            if (desktop && scrollContent) {
                val scroll = rememberScrollState()
                Box(bounds) {
                    Column(Modifier.verticalScroll(scroll).padding(padding), content = content)
                    // Measure the rail against the viewport, never against the unbounded menu content.
                    Box(Modifier.matchParentSize().padding(vertical = padding)) {
                        DesktopVerticalScrollbar(scroll, Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(8.dp))
                    }
                }
            } else {
                val scroll = if (scrollContent) Modifier.verticalScroll(rememberScrollState()) else Modifier
                Column(bounds.then(scroll).padding(padding), content = content)
            }
        }
        if (desktopMenu) {
            DesktopFloatingSurface(surface, DesktopFloatKind.Menu, backdrop ?: LocalDesktopSceneBackdrop.current,
                content = body)
        } else if (backdrop != null) {
            LiquidGlassSurface(backdrop, surface, cornerRadius = 18.dp, role = glassRole,
                softCard = true, preferSource = true, materialExpansion = { reveal.value }) { body() }
        } else {
            Surface(modifier = surface, shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surfaceContainerLow,
                tonalElevation = 0.dp, shadowElevation = 4.dp, content = body)
        }
    }
}

@Composable
internal fun CompactMenuAction(icon: ImageVector, label: String, enabled: Boolean = true, destructive: Boolean = false, onClick: () -> Unit) {
    ActionMenuRow(ActionMenuEntry(label, enabled, icon, destructive, onClick = onClick))
}

@Composable
internal fun ActionMenuRow(action: ActionMenuEntry, modifier: Modifier = Modifier,
    reserveIcon: Boolean = action.icon != null, reserveCheck: Boolean = action.selected != null,
    showKeyboardFocus: Boolean = true, onActivate: () -> Unit = action.onClick) {
    val interaction = remember { MutableInteractionSource() }
    val colors = MaterialTheme.colorScheme
    val access = LocalPlatformAccessibilityPreferences.current
    val contrast = access.increaseContrast
    val desktop = platformKind == PlatformKind.DESKTOP
    val compact = desktop && !access.touchExploration
    val selectedRow = action.selected == true
    val multiple = action.keepOpen && action.selected != null
    val accented = desktop && !contrast && selectedRow && !action.destructive
    val ink = when {
        action.destructive -> colors.error
        accented -> colors.primary
        selectedRow -> colors.onSecondaryContainer
        else -> colors.onSurface
    }
    val iconInk = if (action.destructive || selectedRow || contrast) ink else colors.onSurfaceVariant
    val alpha = if (action.enabled) 1f else if (contrast) .62f else .40f
    val iconSize = if (compact) 17.dp else 18.dp
    val rowHeight = if (compact) DesktopMenuRowHeight else 48.dp
    val selectedFill = if (accented) colors.primary.copy(alpha = .11f) else colors.secondaryContainer
    val corner = if (compact) (DesktopFloatKind.Menu.radius - DesktopMenuInset).coerceAtLeast(0.dp)
        else 18.dp - 7.dp
    Row(modifier.fillMaxWidth().clip(RoundedCornerShape(corner))
        .then(if (selectedRow) Modifier.background(selectedFill) else Modifier)
        .then(action.selected?.let { choice -> Modifier.semantics {
            if (multiple) toggleableState = if (choice) ToggleableState.On else ToggleableState.Off
            else selected = choice
        } } ?: Modifier)
        .clickable(enabled = action.enabled, interactionSource = interaction, indication = null,
            role = if (multiple) Role.Checkbox else if (action.selected != null) Role.RadioButton else Role.Button,
            onClick = onActivate)
        .motionPress(interaction, action.enabled, pressedScale = if (compact) .987f else .98f,
            showKeyboardFocus = showKeyboardFocus, feedbackInk = if (desktop) ink else colors.onSurface)
        .heightIn(min = rowHeight)
        .padding(horizontal = if (compact) 10.dp else 12.dp, vertical = if (compact) 6.dp else 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (compact) 9.dp else 11.dp)) {
        if (reserveIcon) Box(Modifier.size(iconSize), contentAlignment = Alignment.Center) {
            action.icon?.let {
                val glyph = Modifier.size(iconSize)
                Icon(it, null, if (compact && action.enabled && !action.destructive)
                    glyph.desktopGlyphMotion(interaction, true) else glyph, tint = iconInk.copy(alpha = alpha))
            }
        }
        Text(action.label, Modifier.weight(1f), color = ink.copy(alpha = alpha),
            style = MaterialTheme.typography.bodyMedium)
        if (reserveCheck) Box(Modifier.size(16.dp), contentAlignment = Alignment.Center) {
            if (action.selected != null) MotionSwap(selectedRow) { marked ->
                if (marked) Icon(Icons.Outlined.Check, null, Modifier.size(16.dp), tint = ink.copy(alpha = alpha))
            }
        }
    }
}
