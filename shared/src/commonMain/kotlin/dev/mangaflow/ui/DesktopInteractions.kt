package dev.mangaflow.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.outlined.BookmarkRemove
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
    content: @Composable () -> Unit,
) {
    if (platformKind != PlatformKind.DESKTOP || actions.isEmpty()) {
        content()
        return
    }
    var visible by remember { mutableStateOf(false) }
    var anchor by remember { mutableStateOf<IntOffset?>(null) }
    val latestActions by rememberUpdatedState(actions)
    Box(Modifier
        .onPreviewKeyEvent { event ->
            if (event.type == KeyEventType.KeyDown && latestActions.isNotEmpty() &&
                (event.key == Key.Menu || event.key == Key.F10 && event.isShiftPressed)) {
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
        AnchoredActionMenu(visible, actions, { visible = false }, backdrop, pointerAnchor = anchor)
    }
}

/** Always reachable with pointer and keyboard, without adding a permanent row of object commands. */
@Composable
internal fun DesktopMoreButton(
    actions: List<DesktopMenuAction>,
    label: String = "更多操作",
    backdrop: HazeState? = null,
    onExpandedChange: (Boolean) -> Unit = {},
) {
    if (platformKind != PlatformKind.DESKTOP || actions.isEmpty()) return
    var visible by remember { mutableStateOf(false) }
    Box {
        val colors = MaterialTheme.colorScheme
        val selected = if (visible) Modifier.background(colors.primary.copy(alpha = .10f), RoundedCornerShape(9.dp)) else Modifier
        MotionIconButton(onClick = { visible = !visible }, modifier = Modifier.size(32.dp).then(selected)
            .semantics { stateDescription = if (visible) "已展开" else "已收起" }, tooltip = label.takeUnless { visible }) {
            Icon(Icons.Outlined.MoreHoriz, label, Modifier.size(19.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        AnchoredActionMenu(visible, actions, { visible = false }, backdrop, onPresenceChange = onExpandedChange)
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
    showOnFocus: Boolean = true) {
    if (platformKind != PlatformKind.DESKTOP || label.isNullOrBlank()) return
    val hovered by interaction.collectIsHoveredAsState()
    val focused by interaction.collectIsFocusedAsState()
    val pressed by interaction.collectIsPressedAsState()
    val windowFocused = LocalWindowInfo.current.isWindowFocused
    val session = LocalDesktopTooltipSession.current ?: remember { DesktopTooltipSession() }
    val owner = remember(interaction) { Any() }
    var ready by remember(owner) { mutableStateOf(false) }
    val interested = hovered || (showOnFocus && motionFocusVisible(focused))
    LaunchedEffect(session, owner, label, enabled, interested, pressed, windowFocused) {
        if (!enabled || !windowFocused || pressed || !interested) return@LaunchedEffect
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
        Surface(shape = RoundedCornerShape(9.dp), color = if (overMedia) colors.surfaceContainerHigh else colors.surface,
            tonalElevation = 0.dp, shadowElevation = if (overMedia) 1.dp else 3.dp) {
            Text(label, Modifier.widthIn(max = 300.dp).padding(horizontal = 11.dp, vertical = 6.dp),
                color = colors.onSurface, fontSize = 12.sp, lineHeight = 17.sp,
                maxLines = 2)
        }
    }
}
