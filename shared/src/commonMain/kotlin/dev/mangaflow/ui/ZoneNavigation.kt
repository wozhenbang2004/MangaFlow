package dev.mangaflow.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Article
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.SportsEsports
import androidx.compose.material.icons.outlined.Tv
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.*
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeState
import dev.mangaflow.ui.motion.MangaMotion
import dev.mangaflow.ui.motion.LocalMotionEnabled
import dev.mangaflow.ui.motion.LocalPlatformAccessibilityPreferences
import dev.mangaflow.ui.motion.ZoneGlyph
import dev.mangaflow.ui.motion.motionPress

/** The normal tap keeps the complete navigation drawer. Holding the same K
 * offers the existing zones directly, without moving or replacing the trigger.
 * The popup owns selection, so releasing the opening press never changes zones. */
@Composable
internal fun KayoZoneTrigger(
    description: String, choices: List<GlassTabChoice>, selected: Int, enabled: Boolean,
    trigger: FocusRequester, drawerFold: State<Float>, backdrop: HazeState,
    openDrawer: () -> Unit, selectZone: (Int) -> Unit,
) {
    val access = LocalPlatformAccessibilityPreferences.current
    val motion = LocalMotionEnabled.current && !access.touchExploration && !access.increaseContrast
    val interaction = remember { MutableInteractionSource() }
    val current = choices.getOrNull(selected)
    val available = enabled && current != null && choices.size > 1
    var open by remember(available, choices, selected) { mutableStateOf(false) }
    var present by remember { mutableStateOf(false) }
    var restore by remember(available, selected) { mutableStateOf(false) }
    val canSelect by rememberUpdatedState(available)
    val choose by rememberUpdatedState(selectZone)
    val progress = animateFloatAsState(if (open) 1f else 0f,
        if (motion) tween(MangaMotion.Quick) else snap(), label = "zone-shortcut")
    val fold = remember(progress, drawerFold) { derivedStateOf { maxOf(progress.value, drawerFold.value) } }
    LaunchedEffect(open, present, restore) {
        if (!open && !present && restore) {
            withFrameNanos { }
            trigger.requestSearchFocus { !open && canSelect && restore }
            restore = false
        }
    }
    Box {
        val reveal: () -> Unit = {
            if (canSelect && !present) {
                restore = false
                open = true
            }
        }
        Box(Modifier.size(44.dp).focusRequester(trigger)
            .onPreviewKeyEvent { event ->
                if (available && event.key == Key.DirectionDown && event.isAltPressed && !event.isCtrlPressed &&
                    !event.isShiftPressed && !event.isMetaPressed) {
                    if (event.type == KeyEventType.KeyDown) reveal()
                    true
                } else false
            }
            .semantics {
                contentDescription = if (current == null) description else "Kayo，当前${current.label}，$description"
                stateDescription = if (open) "专区菜单已展开" else "专区菜单已收起"
            }
            .combinedClickable(interactionSource = interaction, indication = null, role = Role.Button,
                onLongClickLabel = if (available) "切换专区" else null,
                onLongClick = if (available) reveal else null,
                onClickLabel = "打开导航",
                onClick = { if (!open && !present) openDrawer() })
            .motionPress(interaction, pressedScale = MangaMotion.IconPressScale),
            contentAlignment = Alignment.Center) {
            KayoMark(access.increaseContrast, fold)
        }
        if (open || present) {
            val rows = remember(choices, selected) {
                choices.mapIndexed { index, item ->
                    ActionMenuEntry(item.label, icon = item.icon, selected = index == selected) {
                        if (canSelect && index != selected) choose(index)
                    }
                }
            }
            AnchoredActionMenu(open, rows, { open = false }, backdrop = backdrop, alignToStart = true,
                maximumWidth = 220.dp, glassRole = GlassSurfaceRole.NAVIGATION,
                onPresenceChange = { present = it },
                onKeyboardDismiss = { open = false; restore = true })
        }
    }
}

// These numbers follow the existing switcher order. Neither hiding an unavailable
// module nor adding a private destination can reassign an ordinary shortcut.
internal fun zoneNumber(icon: ImageVector?): Int? = when (icon) {
    Icons.AutoMirrored.Outlined.MenuBook -> 1
    Icons.Outlined.Tv -> 2
    Icons.Outlined.SportsEsports -> 3
    Icons.AutoMirrored.Outlined.Article -> 4
    else -> null
}

/** The pinned switcher owns the keystroke. Hover previews never intercept typing. */
@Composable
internal fun Modifier.zoneShortcuts(
    enabled: Boolean, icons: List<ImageVector?>, choose: (Int) -> Unit,
): Modifier {
    if (!enabled) return this
    val armed = remember(icons) { mutableStateOf<Key?>(null) }
    return onPreviewKeyEvent { event ->
        // AWT may insert a typed event with an unknown key between down and up.
        if (event.type != KeyEventType.KeyDown && event.type != KeyEventType.KeyUp)
            return@onPreviewKeyEvent armed.value != null
        val number = when (event.key) {
            Key.One -> 1
            Key.Two -> 2
            Key.Three -> 3
            Key.Four -> 4
            else -> null
        }
        if (number == null || event.isCtrlPressed || event.isShiftPressed || event.isMetaPressed || event.isAltPressed) {
            armed.value = null
            return@onPreviewKeyEvent false
        }
        val row = icons.indexOfFirst { zoneNumber(it) == number }
        if (row < 0) return@onPreviewKeyEvent false
        when (event.type) {
            KeyEventType.KeyDown -> { armed.value = event.key; true }
            KeyEventType.KeyUp -> {
                val accept = armed.value == event.key
                armed.value = null
                if (accept) choose(row)
                accept
            }
            else -> false
        }
    }
}

@Composable
internal fun ZoneMenuRow(entry: ActionMenuEntry, modifier: Modifier, showFocus: Boolean, shortcuts: Boolean, onActivate: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val access = LocalPlatformAccessibilityPreferences.current
    val motion = LocalMotionEnabled.current && !access.increaseContrast && !access.touchExploration
    val interaction = remember(entry.icon) { MutableInteractionSource() }
    val hover by interaction.collectIsHoveredAsState()
    val focus by interaction.collectIsFocusedAsState()
    val chosen = entry.selected == true
    val number = zoneNumber(entry.icon).takeIf { shortcuts && entry.enabled }
    val ink = if (chosen && !access.increaseContrast) colors.primary else colors.onSurface
    val shape = RoundedCornerShape(11.dp)
    Row(modifier.fillMaxWidth().clip(shape)
        .then(if (chosen) Modifier.background(ink.copy(alpha = if (access.increaseContrast) .16f else .10f)) else Modifier)
        .semantics {
            selected = chosen
            if (number != null) stateDescription = "快捷键 $number"
        }
        .clickable(interactionSource = interaction, indication = null, role = Role.RadioButton,
            enabled = entry.enabled, onClick = onActivate)
        .motionPress(interaction, enabled = entry.enabled, showKeyboardFocus = showFocus, feedbackInk = ink)
        .heightIn(min = if (access.touchExploration) 50.dp else 44.dp)
        .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(11.dp)) {
        entry.icon?.let { ZoneGlyph(it, chosen || hover || focus && showFocus, motion, ink) }
        Text(entry.label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = ink,
            fontWeight = if (chosen) FontWeight.Bold else FontWeight.Medium,
            maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (chosen) Icon(Icons.Outlined.Check, null, Modifier.size(16.dp), tint = ink)
        if (number != null) DesktopShortcutHint(number.toString(),
            Modifier.background(ink.copy(alpha = .085f), RoundedCornerShape(5.dp)))
    }
}
