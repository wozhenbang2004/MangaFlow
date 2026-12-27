package dev.mangaflow.galgame

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import dev.mangaflow.ui.ActionMenuEntry
import dev.mangaflow.ui.AnchoredActionMenu
import dev.mangaflow.ui.DesktopVerticalScrollbar
import dev.mangaflow.ui.FloatingPanel
import dev.mangaflow.ui.motion.LocalMotionEnabled
import dev.mangaflow.ui.motion.MangaMotion
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.motion.rememberKeyboardNavigation

/** Build the current choices only while open. The shared menu owns dismissal, focus and exit. */
@Composable
internal fun GalChoiceMenu(
    label: String,
    enabled: Boolean = true,
    overflowGlyph: Dp? = null,
    modifier: Modifier = Modifier,
    restoreSelection: Boolean = false,
    items: MutableList<ActionMenuEntry>.() -> Unit,
) {
    var open by remember(enabled) { mutableStateOf(false) }
    val trigger = remember { FocusRequester() }
    var restore by remember(enabled) { mutableStateOf(false) }
    var present by remember { mutableStateOf(false) }
    val usingKeys = rememberKeyboardNavigation()
    if (restore && !open && !present && enabled) LaunchedEffect(Unit) {
        withFrameNanos { }
        if (usingKeys()) trigger.requestFocus()
        restore = false
    }
    val state = Modifier.focusRequester(trigger).semantics { stateDescription = if (open) "已展开" else "已收起" }
    Box {
        val angle = animateFloatAsState(if (open) 1f else 0f,
            if (LocalMotionEnabled.current) tween(MangaMotion.Quick, easing = MangaMotion.EnterEasing) else snap(),
            label = "gal-picker-open")
        if (overflowGlyph == null) {
            // Selecting a longer value in a FlowRow must not move an open multi-select under the pointer.
            val anchorLabel = if (open) remember { label } else label
            MotionTextButton(onClick = { open = true }, enabled = enabled, modifier = modifier.then(state),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)) {
                Text(anchorLabel, Modifier.weight(1f, fill = false), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Icon(Icons.Outlined.ExpandMore, null, Modifier.padding(start = 3.dp).size(16.dp)
                    .graphicsLayer { rotationZ = 180f * angle.value })
            }
        } else {
            val target = if (platformKind == PlatformKind.DESKTOP) 34.dp else 48.dp
            MotionIconButton(onClick = { open = true }, enabled = enabled, modifier = modifier.then(state).size(target),
                tooltip = label.takeUnless { open }) {
                Icon(Icons.Outlined.MoreHoriz, label, Modifier.size(overflowGlyph).graphicsLayer { rotationZ = 90f * angle.value })
            }
        }
        val actions = if (open) buildList(items) else emptyList()
        val choices = if (!restoreSelection) actions else actions.map { item ->
            if (item.keepOpen || item.selected == null) item else item.copy(onClick = {
                restore = true
                item.onClick()
            })
        }
        AnchoredActionMenu(visible = open, actions = choices,
            onDismiss = { open = false }, alignToStart = overflowGlyph == null,
            onPresenceChange = { present = it },
            onKeyboardDismiss = { open = false; restore = true })
    }
}

@Composable
internal fun GalPanelSurface(
    compact: Boolean,
    gallery: Boolean = false,
    content: @Composable () -> Unit,
) {
    val inset = if (compact) 8.dp else 12.dp
    val margin = if (gallery) inset - 2.dp else inset
    val bounds = Modifier.fillMaxWidth().padding(horizontal = margin, vertical = if (!gallery && compact) 4.dp else margin)
    val color = if (gallery) MaterialTheme.colorScheme.surfaceContainerLow else MaterialTheme.colorScheme.surface
    FloatingPanel(bounds, surfaceColor = color,
        cornerRadius = if (gallery) 20.dp else if (compact) 18.dp else 24.dp, content = content)
}

@Composable
internal fun GalPanelClose(onDismiss: () -> Unit, enabled: Boolean = true, label: String = "关闭") {
    val desktop = platformKind == PlatformKind.DESKTOP
    MotionIconButton(onClick = onDismiss, enabled = enabled, tooltip = label,
        modifier = if (desktop) Modifier.size(34.dp) else Modifier) {
        Icon(Icons.Outlined.Close, label, if (desktop) Modifier.size(18.dp) else Modifier)
    }
}

@Composable
internal fun GalPanelColumn(
    modifier: Modifier,
    state: ScrollState?,
    space: Dp = 0.dp,
    content: @Composable () -> Unit,
) {
    val withRail = state != null && platformKind == PlatformKind.DESKTOP
    Box(modifier) {
        val scroll = if (state == null) Modifier else Modifier.verticalScroll(state)
        Column(Modifier.fillMaxWidth().padding(end = if (withRail) 12.dp else 0.dp).then(scroll),
            verticalArrangement = Arrangement.spacedBy(space)) { content() }
        if (withRail && state != null) Box(Modifier.matchParentSize(), contentAlignment = Alignment.CenterEnd) {
            DesktopVerticalScrollbar(state)
        }
    }
}
