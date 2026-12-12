package dev.mangaflow.ui.motion

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckBoxOutlineBlank
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import dev.mangaflow.ui.DownloadCheckMark

/** Scoped to floating desktop tools. Explicit sizes and shapes still belong to each caller. */
internal val LocalCompactCommands = staticCompositionLocalOf { false }
private val compactShape = RoundedCornerShape(10.dp)
private val compactText = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
private val compactAction = PaddingValues(horizontal = 14.dp, vertical = 6.dp)

@Composable
internal fun MotionTextButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = if (LocalCompactCommands.current) compactShape else ButtonDefaults.textShape,
    colors: ButtonColors = ButtonDefaults.textButtonColors(),
    contentPadding: PaddingValues = if (LocalCompactCommands.current) compactText else ButtonDefaults.TextButtonContentPadding,
    interactionSource: MutableInteractionSource? = null,
    content: @Composable RowScope.() -> Unit,
) = MotionButton(onClick, modifier, enabled, shape, colors, contentPadding = contentPadding,
    interactionSource = interactionSource, content = content)

@Composable
internal fun MotionOutlinedButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = if (LocalCompactCommands.current) compactShape else ButtonDefaults.outlinedShape,
    colors: ButtonColors = ButtonDefaults.filledTonalButtonColors(
        containerColor = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer),
    border: BorderStroke? = if (LocalPlatformAccessibilityPreferences.current.increaseContrast)
        ButtonDefaults.outlinedButtonBorder(enabled) else null,
    contentPadding: PaddingValues = if (LocalCompactCommands.current) compactAction else ButtonDefaults.ContentPadding,
    interactionSource: MutableInteractionSource? = null,
    content: @Composable RowScope.() -> Unit,
) = MotionButton(onClick, modifier, enabled, shape, colors, border = border, contentPadding = contentPadding,
    interactionSource = interactionSource, content = content)

@Composable
internal fun MotionButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = if (LocalCompactCommands.current) compactShape else ButtonDefaults.shape,
    colors: ButtonColors = ButtonDefaults.buttonColors(),
    border: BorderStroke? = null,
    contentPadding: PaddingValues = if (LocalCompactCommands.current) compactAction else ButtonDefaults.ContentPadding,
    interactionSource: MutableInteractionSource? = null,
    content: @Composable RowScope.() -> Unit,
) {
    val interaction = interactionSource ?: remember { MutableInteractionSource() }
    val compact = LocalCompactCommands.current
    val bounds = if (compact) modifier else modifier.minimumInteractiveComponentSize()
    Surface(bounds
        .clickable(enabled = enabled, role = Role.Button, interactionSource = interaction,
            indication = null, onClick = onClick)
        .motionPress(interaction, enabled, pressedScale = .955f, feedbackInk = colors.contentColor, command = true), shape = shape,
        color = if (enabled) colors.containerColor else colors.disabledContainerColor,
        contentColor = if (enabled) colors.contentColor else colors.disabledContentColor,
        border = border) {
        ProvideTextStyle(MaterialTheme.typography.labelLarge) {
            Row(Modifier.defaultMinSize(minWidth = if (compact) 44.dp else ButtonDefaults.MinWidth,
                minHeight = if (compact) 34.dp else ButtonDefaults.MinHeight)
                .padding(contentPadding), horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically, content = content)
        }
    }
}

@Composable
internal fun MotionCheckOption(label: String, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val desktop = platformKind == PlatformKind.DESKTOP && !LocalPlatformAccessibilityPreferences.current.touchExploration
    val tint = if (enabled) colors.onSurface else colors.onSurface.copy(alpha = .48f)
    val fill = animateColorAsState(colors.primary.copy(alpha = if (checked) .10f else 0f),
        if (LocalMotionEnabled.current) tween(MangaMotion.Quick) else snap(), label = "gal-filter")
    Row(Modifier.heightIn(min = if (desktop) 36.dp else 48.dp).clip(RoundedCornerShape(9.dp))
        .drawBehind { drawRect(fill.value) }
        .toggleable(checked, interactionSource = interaction, indication = null, enabled = enabled,
            role = Role.Checkbox, onValueChange = onChange)
        .motionPress(interaction, enabled, pressedScale = .98f).padding(horizontal = 8.dp, vertical = 5.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        val reveal = animateFloatAsState(if (checked) 1f else 0f,
            if (LocalMotionEnabled.current) tween(MangaMotion.Content, easing = MangaMotion.EnterEasing) else snap(),
            label = "check-stroke")
        Box(Modifier.size(16.dp), contentAlignment = Alignment.Center) {
            if (!checked) Icon(Icons.Outlined.CheckBoxOutlineBlank, null, Modifier.size(16.dp), tint = tint)
            DownloadCheckMark({ reveal.value }, if (enabled) colors.primary else tint, Modifier.size(16.dp))
        }
        Text(label, style = MaterialTheme.typography.labelLarge, color = tint)
    }
}
