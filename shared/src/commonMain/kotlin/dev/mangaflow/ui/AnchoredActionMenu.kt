package dev.mangaflow.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeState
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import dev.mangaflow.ui.motion.LocalPlatformAccessibilityPreferences
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.rememberKeyboardNavigation

internal data class ActionMenuEntry(
    val label: String,
    val enabled: Boolean = true,
    val icon: ImageVector? = null,
    val destructive: Boolean = false,
    val selected: Boolean? = null,
    val keepOpen: Boolean = false,
    val onClick: () -> Unit,
)

@Composable
internal fun ArtworkMoreButton(label: String, expanded: Boolean, enabled: Boolean, onClick: () -> Unit,
    modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val access = LocalPlatformAccessibilityPreferences.current
    MotionIconButton(onClick = onClick, enabled = enabled, modifier = modifier.size(48.dp)
        .semantics { stateDescription = if (expanded) "已展开" else "已收起" }, tooltip = label.takeUnless { expanded }) {
        Box(Modifier.size(26.dp).background(colors.surface.copy(alpha =
            if (access.increaseContrast || access.reduceTransparency) 1f else .92f), CircleShape),
            contentAlignment = Alignment.Center) {
            Icon(Icons.Outlined.MoreHoriz, label, Modifier.size(17.dp), tint = colors.onSurface)
        }
    }
}

/** The same actions can be opened by long press, an overflow button or a secondary pointer click. */
@Composable
internal fun AnchoredActionMenu(
    visible: Boolean, actions: List<ActionMenuEntry>, onDismiss: () -> Unit,
    backdrop: HazeState? = null, pointerAnchor: IntOffset? = null, alignToStart: Boolean = false,
    maximumWidth: Dp = 264.dp, onPresenceChange: (Boolean) -> Unit = {},
    takeFocus: Boolean = true, panelModifier: Modifier = Modifier,
    glassRole: GlassSurfaceRole = GlassSurfaceRole.POPOVER,
    onKeyboardDismiss: () -> Unit = onDismiss,
) {
    var mounted by remember { mutableStateOf(false) }
    val open = visible && actions.isNotEmpty()
    if (!open && !mounted) return
    var lastShown by remember { mutableStateOf(actions) }
    val shown = if (open) actions else lastShown
    SideEffect { if (open) lastShown = actions }
    val keyboard = rememberKeyboardNavigation()
    val access = LocalPlatformAccessibilityPreferences.current
    val desktop = platformKind == PlatformKind.DESKTOP
    val scale = LocalDensity.current.fontScale.coerceIn(1f, 1.5f)
    val zoneMenu = glassRole == GlassSurfaceRole.NAVIGATION
    CompactGlassPopover(open, backdrop, onDismiss, onPresenceChange = { present ->
        if (present != mounted) {
            mounted = present
            onPresenceChange(present)
        }
    }, alignToStart = alignToStart, maximumWidth = maximumWidth * scale,
        maximumHeight = if (desktop) 368.dp * scale else Dp.Infinity,
        pointerAnchor = pointerAnchor, sizeToContent = !zoneMenu, focusable = takeFocus, panelModifier = panelModifier,
        glassRole = glassRole) {
        val (destructive, ordinary) = shown.partition { it.destructive }
        val entries = if (destructive.isEmpty()) shown else ordinary + destructive
        val enabled = entries.indices.filter { entries[it].enabled }
        val requesters = remember(entries.size) { List(entries.size) { FocusRequester() } }
        var focused by remember { mutableIntStateOf(-1) }
        var showFocus by remember(open, takeFocus) { mutableStateOf(pointerAnchor == null && keyboard()) }
        var activated by remember(open) { mutableStateOf(false) }
        LaunchedEffect(open, takeFocus, enabled, requesters, access.touchExploration) {
            if (!open || !takeFocus || enabled.isEmpty() || access.touchExploration) return@LaunchedEffect
            withFrameNanos { }
            if (focused !in enabled) {
                val first = enabled.firstOrNull { entries[it].selected == true } ?: enabled.first()
                requesters[first].requestSearchFocus { !activated && (focused < 0 || focused == first) }
            }
        }
        fun activate(action: ActionMenuEntry) {
            if (!open || !action.enabled || activated) return
            if (!action.keepOpen) {
                activated = true
                onDismiss()
            }
            action.onClick()
        }
        Column(Modifier.semantics { paneTitle = if (zoneMenu) "切换专区" else "操作菜单" }
            .then(if (zoneMenu) Modifier.zoneShortcuts(open && takeFocus, entries.map { it.icon }) {
                activate(entries[it])
            } else Modifier)
            .pointerInput(open) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        if (event.type == PointerEventType.Press ||
                            event.type == PointerEventType.Move && event.changes.any { it.position != it.previousPosition }) {
                            showFocus = false
                        }
                    }
                }
            }
            .onPreviewKeyEvent { event ->
                if (!open || event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                showFocus = true
                when (event.key) {
                    Key.Escape, Key.Tab -> { onKeyboardDismiss(); true }
                    Key.DirectionUp, Key.DirectionDown, Key.MoveHome, Key.MoveEnd -> {
                        if (enabled.isNotEmpty()) {
                            val current = enabled.indexOf(focused)
                            val next = when (event.key) {
                                Key.MoveHome -> 0
                                Key.MoveEnd -> enabled.lastIndex
                                Key.DirectionUp -> if (current <= 0) enabled.lastIndex else current - 1
                                else -> if (current == enabled.lastIndex) 0 else current + 1
                            }
                            requesters[enabled[next]].tryAttachedFocus()
                        }
                        true
                    }
                    else -> false
                }
            }) {
            val reserveIcon = entries.any { it.icon != null }
            val reserveCheck = entries.any { it.selected != null }
            entries.forEachIndexed { index, action ->
                if (ordinary.isNotEmpty() && destructive.isNotEmpty() && index == ordinary.size) {
                    Spacer(Modifier.height(if (desktop) 6.dp else 8.dp))
                }
                val target = Modifier.focusRequester(requesters[index]).onFocusChanged {
                    if (it.isFocused) focused = index else if (focused == index) focused = -1
                }
                if (zoneMenu) ZoneMenuRow(action, target, showFocus, takeFocus && open && (desktop || showFocus)) { activate(action) }
                else ActionMenuRow(action, modifier = target, reserveIcon = reserveIcon, reserveCheck = reserveCheck,
                    showKeyboardFocus = showFocus) { activate(action) }
            }
        }
    }
}
