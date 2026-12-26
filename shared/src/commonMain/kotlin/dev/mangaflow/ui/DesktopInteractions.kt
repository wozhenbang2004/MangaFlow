package dev.mangaflow.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.outlined.BookmarkRemove
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import dev.chrisbanes.haze.HazeState
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.monotonicTimeMillis
import dev.mangaflow.platform.platformKind
import dev.mangaflow.ui.motion.LocalMotionEnabled
import dev.mangaflow.ui.motion.MangaMotion
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.motionFocusVisible
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

internal typealias DesktopMenuAction = ActionMenuEntry

internal fun desktopShelfAction(favorite: Boolean, addLabel: String = "加入书架", removeLabel: String = "移出书架",
    onClick: () -> Unit) = DesktopMenuAction(if (favorite) removeLabel else addLabel,
    icon = if (favorite) Icons.Outlined.BookmarkRemove else Icons.Outlined.BookmarkAdd,
    destructive = favorite, onClick = onClick)

/** Touch keeps its original gesture tree. A secondary mouse press never becomes an open action. */
@Composable
internal fun DesktopContextMenuArea(
    actions: List<DesktopMenuAction>,
    backdrop: HazeState? = null,
    onMenuOpened: (() -> Unit)? = null,
    onMenuPresenceChange: ((Boolean) -> Unit)? = null,
    enabled: Boolean = true,
    content: @Composable () -> Unit,
) {
    if (platformKind != PlatformKind.DESKTOP || actions.isEmpty()) {
        content()
        return
    }
    var visible by remember { mutableStateOf(false) }
    var anchor by remember { mutableStateOf<IntOffset?>(null) }
    // A child popover can briefly own input. Keep the same content slot and its focus
    // and image requests while disabling the secondary pointer and keyboard menu.
    val latestActions by rememberUpdatedState(if (enabled) actions else emptyList())
    if (!enabled && visible) androidx.compose.runtime.SideEffect { visible = false }
    val latestOnMenuOpened by rememberUpdatedState(onMenuOpened)
    Box(Modifier
        .onPreviewKeyEvent { event ->
            if (event.type == KeyEventType.KeyDown && latestActions.isNotEmpty() &&
                (event.key == Key.Menu || event.key == Key.F10 && event.isShiftPressed)) {
                if (!visible) latestOnMenuOpened?.invoke()
                anchor = null
                visible = true
                true
            } else false
        }
        .pointerInput(Unit) {
            awaitPointerEventScope {
                var secondaryStroke = false
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    if (event.type == PointerEventType.Press && event.buttons.isSecondaryPressed &&
                        latestActions.isNotEmpty()) {
                        if (!visible) latestOnMenuOpened?.invoke()
                        val point = event.changes.firstOrNull()?.position
                        anchor = point?.let { IntOffset(it.x.roundToInt(), it.y.roundToInt()) }
                        visible = true
                        secondaryStroke = true
                        event.changes.forEach { it.consume() }
                    } else if (secondaryStroke) {
                        // Opening a Popup can deliver the right-button UP to its window.
                        // A later primary DOWN must never be swallowed by that stale stroke.
                        if (event.buttons.isSecondaryPressed || event.type == PointerEventType.Release)
                            event.changes.forEach { it.consume() }
                        if (!event.buttons.isSecondaryPressed) secondaryStroke = false
                    }
                }
            }
        }) {
        content()
        AnchoredActionMenu(enabled && visible, actions, { visible = false }, backdrop, pointerAnchor = anchor,
            onPresenceChange = onMenuPresenceChange ?: {})
    }
}

/** Always reachable with pointer and keyboard, without adding a permanent row of object commands. */
@Composable
internal fun DesktopMoreButton(
    actions: List<DesktopMenuAction>,
    label: String = "更多操作",
    backdrop: HazeState? = null,
    triggerTint: Color? = null,
    onExpandedChange: (Boolean) -> Unit = {},
) {
    if (platformKind != PlatformKind.DESKTOP || actions.isEmpty()) return
    var visible by remember { mutableStateOf(false) }
    val trigger = remember { FocusRequester() }
    var restoreFocus by remember { mutableStateOf(false) }
    // A chosen command may open a new panel. Only explicit keyboard cancellation returns here.
    if (restoreFocus && !visible) LaunchedEffect(Unit) {
        trigger.requestFocus()
        restoreFocus = false
    }
    Box {
        DesktopMoreTrigger(visible, label, Modifier.focusRequester(trigger), tint = triggerTint) {
            restoreFocus = false
            visible = !visible
        }
        AnchoredActionMenu(visible, actions, { visible = false }, backdrop, onPresenceChange = onExpandedChange,
            onKeyboardDismiss = { visible = false; restoreFocus = true })
    }
}

/** A menu with its own status header has the same trigger as a list of commands. */
@Composable
internal fun DesktopMoreTrigger(
    visible: Boolean, label: String, modifier: Modifier = Modifier, enabled: Boolean = true,
    tint: Color? = null, onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val reveal = animateFloatAsState(if (visible) 1f else 0f,
        if (LocalMotionEnabled.current) tween(MangaMotion.Quick, easing = MangaMotion.EnterEasing) else snap(),
        label = "more-trigger")
    MotionIconButton(onClick = onClick, enabled = enabled,
        modifier = modifier.size(32.dp).drawBehind {
            val amount = reveal.value
            if (amount > 0f) drawRoundRect(colors.primary.copy(alpha = .12f * amount),
                cornerRadius = CornerRadius(9.dp.toPx()))
        }.semantics { stateDescription = if (visible) "已展开" else "已收起" },
        tooltip = label.takeUnless { visible }) {
        Icon(Icons.Outlined.MoreHoriz, label, Modifier.size(19.dp).graphicsLayer {
            rotationZ = 90f * reveal.value
        }, tint = tint ?: (if (visible) colors.primary else colors.onSurfaceVariant))
    }
}

@Composable
internal fun DesktopActionPopup(
    visible: Boolean,
    actions: List<DesktopMenuAction>,
    onDismiss: () -> Unit,
    anchor: IntOffset? = null,
    onPresenceChange: (Boolean) -> Unit = {},
    alignToStart: Boolean = false,
) = AnchoredActionMenu(visible, actions, onDismiss, pointerAnchor = anchor,
    onPresenceChange = onPresenceChange, alignToStart = alignToStart, maximumWidth = 320.dp)

/** Only a host with dark media chrome opts into this variant. */
internal val LocalDesktopTooltipOverMedia = staticCompositionLocalOf { false }

/** Nearby targets share one tooltip and a brief grace period when the pointer crosses a gap. */
internal class DesktopTooltipSession {
    var visibleOwner by mutableStateOf<Any?>(null)
        private set
    private var candidate: Any? = null
    private var lastHiddenAt: Long? = null

    fun arm(owner: Any): Long {
        val now = monotonicTimeMillis()
        val warm = visibleOwner != null || lastHiddenAt?.let { now - it in 0L..450L } == true
        visibleOwner?.let { end(it) }
        candidate = owner
        return if (warm) 95L else 480L
    }

    fun show(owner: Any): Boolean {
        if (candidate !== owner) return false
        visibleOwner = owner
        return true
    }

    fun end(owner: Any) {
        if (candidate === owner) candidate = null
        if (visibleOwner === owner) {
            visibleOwner = null
            lastHiddenAt = monotonicTimeMillis()
        }
    }
}

internal val LocalDesktopTooltipSession = staticCompositionLocalOf<DesktopTooltipSession?> { null }

/** A non-focusable label lives inside its actual icon's Box, preserving the caller's layout slot. */
@Composable
internal fun DesktopIconTooltip(label: String?, interaction: MutableInteractionSource, enabled: Boolean,
    showOnFocus: Boolean = true, iconEngaged: Boolean? = null) {
    if (platformKind != PlatformKind.DESKTOP || label.isNullOrBlank()) return
    val interested = iconEngaged ?: run {
        val hovered by interaction.collectIsHoveredAsState()
        val focused by interaction.collectIsFocusedAsState()
        hovered || (showOnFocus && motionFocusVisible(focused))
    }
    val pressed by interaction.collectIsPressedAsState()
    val windowFocused = LocalWindowInfo.current.isWindowFocused
    val session = LocalDesktopTooltipSession.current ?: remember { DesktopTooltipSession() }
    val owner = remember(interaction) { Any() }
    var ready by remember(owner) { mutableStateOf(false) }
    if (enabled && windowFocused && !pressed && interested) LaunchedEffect(session, owner, label) {
        try {
            delay(session.arm(owner))
            ready = session.show(owner)
            if (ready) awaitCancellation()
        } finally {
            ready = false
            session.end(owner)
        }
    }
    if (!ready || session.visibleOwner !== owner) return
    val density = LocalDensity.current
    val position = remember(density) {
        val gap = with(density) { 8.dp.roundToPx() }
        object : PopupPositionProvider {
            override fun calculatePosition(
                anchorBounds: IntRect,
                windowSize: IntSize,
                layoutDirection: LayoutDirection,
                popupContentSize: IntSize,
            ): IntOffset {
                val x = anchorBounds.center.x - popupContentSize.width / 2
                val below = anchorBounds.bottom + gap
                val y = if (below + popupContentSize.height > windowSize.height - gap)
                    anchorBounds.top - popupContentSize.height - gap else below
                return IntOffset(
                    x.coerceIn(gap, (windowSize.width - popupContentSize.width - gap).coerceAtLeast(gap)),
                    y.coerceIn(gap, (windowSize.height - popupContentSize.height - gap).coerceAtLeast(gap)),
                )
            }
        }
    }
    val overMedia = LocalDesktopTooltipOverMedia.current
    val colors = if (overMedia) MangaDarkColorScheme else MaterialTheme.colorScheme
    Popup(popupPositionProvider = position, properties = PopupProperties(focusable = false)) {
        val motion = LocalMotionEnabled.current
        val reveal = remember(owner, motion) { Animatable(if (motion) 0f else 1f) }
        if (motion) LaunchedEffect(reveal) {
            reveal.animateTo(1f, tween(MangaMotion.Quick, easing = MangaMotion.EnterEasing))
        }
        val maxWidth = (LocalMangaWindow.current.width - 16.dp).coerceIn(1.dp, 300.dp)
        DesktopFloatingSurface(Modifier.widthIn(max = maxWidth).graphicsLayer { alpha = reveal.value },
            DesktopFloatKind.Tooltip, surfaceColor = if (overMedia) colors.surfaceContainerHigh else colors.surface) {
            Text(label, Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                color = colors.onSurface, fontSize = 12.sp, lineHeight = 17.sp,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}
