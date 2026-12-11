package dev.mangaflow.ui

import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.rememberTransition
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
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
import dev.mangaflow.ui.motion.LocalMotionEnabled
import dev.mangaflow.ui.motion.LocalPlatformAccessibilityPreferences
import dev.mangaflow.ui.motion.anchoredMenuReveal
import dev.mangaflow.ui.motion.surfaceReveal
import dev.mangaflow.ui.motion.motionInputGate
import dev.mangaflow.ui.motion.motionPress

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
    content: @Composable ColumnScope.() -> Unit,
) {
    val motion = LocalMotionEnabled.current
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
    val position = remember(density, aboveAnchor, alignToStart, pointerAnchor) {
        val gap = with(density) { 8.dp.roundToPx() }
        val margin = with(density) { 12.dp.roundToPx() }
        val minimumListHeight = with(density) { 96.dp.roundToPx() }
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
        LaunchedEffect(visible, handlesShortcuts) {
            if (visible && handlesShortcuts) {
                withFrameNanos { }
                shortcutFocus.requestFocus()
            }
        }
        val shortcutInput = if (handlesShortcuts) {
            Modifier.onPreviewKeyEvent { visible && onPopupShortcut?.invoke(it) == true }
                .focusRequester(shortcutFocus).focusable(enabled = visible)
        } else Modifier
        val sideRoom = if (sizeToContent) 24.dp else 48.dp
        val limit = (LocalMangaWindow.current.width - sideRoom).coerceAtLeast(1.dp).coerceAtMost(maximumWidth)
        val width = if (sizeToContent) Modifier.widthIn(min = minOf(164.dp, limit), max = limit).width(IntrinsicSize.Max)
            else Modifier.width(limit)
        val surface = width.motionInputGate(visible).then(panelModifier).anchoredMenuReveal(reveal, 18.dp) { origin }
        val body: @Composable () -> Unit = {
            val windowHeight = (LocalMangaWindow.current.height - 64.dp).coerceAtLeast(1.dp)
            val height = if (scrollContent) minOf(windowHeight, maximumHeight, with(density) { anchorRoom.toDp() })
                else minOf(windowHeight, maximumHeight)
            val scroll = if (scrollContent) Modifier.verticalScroll(rememberScrollState()) else Modifier
            Column(shortcutInput.heightIn(max = height.coerceAtLeast(1.dp)).then(scroll).padding(7.dp),
                content = content)
        }
        if (backdrop != null) {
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
    val contrast = LocalPlatformAccessibilityPreferences.current.increaseContrast
    val ink = when {
        action.destructive -> colors.error
        action.selected == true -> colors.onSecondaryContainer
        else -> colors.onSurface
    }
    val iconInk = if (action.destructive || action.selected == true || contrast) ink else colors.onSurfaceVariant
    val alpha = if (action.enabled) 1f else if (contrast) .62f else .40f
    Row(modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
        .then(if (action.selected == true) Modifier.background(colors.secondaryContainer) else Modifier)
        .then(action.selected?.let { choice -> Modifier.semantics { selected = choice } } ?: Modifier)
        .clickable(enabled = action.enabled, interactionSource = interaction, indication = null,
            role = if (action.selected != null) Role.RadioButton else Role.Button, onClick = onActivate)
        .motionPress(interaction, action.enabled, pressedScale = .98f, showKeyboardFocus = showKeyboardFocus)
        .heightIn(min = 48.dp).padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(11.dp)) {
        if (reserveIcon) Box(Modifier.size(18.dp), contentAlignment = Alignment.Center) {
            action.icon?.let { Icon(it, null, Modifier.size(18.dp), tint = iconInk.copy(alpha = alpha)) }
        }
        Text(action.label, Modifier.weight(1f), color = ink.copy(alpha = alpha),
            style = MaterialTheme.typography.bodyMedium)
        if (reserveCheck) Box(Modifier.size(16.dp), contentAlignment = Alignment.Center) {
            if (action.selected == true) Icon(Icons.Outlined.Check, null, Modifier.size(16.dp), tint = ink.copy(alpha = alpha))
        }
    }
}
