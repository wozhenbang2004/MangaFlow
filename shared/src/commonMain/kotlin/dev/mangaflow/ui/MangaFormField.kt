package dev.mangaflow.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.TextFieldColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import dev.mangaflow.ui.motion.LocalPlatformAccessibilityPreferences

/** The same value, editor and IME contract survive a resize. Match the source account
 * form and catalogue search on desktop, including their persistent label and focus line. */
@Composable
internal fun MangaFormField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    label: @Composable () -> Unit,
    placeholder: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
    supportingText: (@Composable () -> Unit)? = null,
    isError: Boolean = false,
    singleLine: Boolean = false,
    minLines: Int = 1,
    maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE,
    textStyle: TextStyle? = null,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    shape: Shape? = null,
    colors: TextFieldColors? = null,
) {
    if (platformKind != PlatformKind.DESKTOP) {
        OutlinedTextField(value, onValueChange, modifier, enabled = enabled, label = label,
            placeholder = placeholder, trailingIcon = trailingIcon, supportingText = supportingText,
            isError = isError, singleLine = singleLine, minLines = minLines, maxLines = maxLines,
            textStyle = textStyle ?: LocalTextStyle.current, keyboardOptions = keyboardOptions,
            keyboardActions = keyboardActions, visualTransformation = visualTransformation,
            shape = shape ?: OutlinedTextFieldDefaults.shape, colors = colors ?: OutlinedTextFieldDefaults.colors())
        return
    }
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val hovered by interaction.collectIsHoveredAsState()
    val scheme = MaterialTheme.colorScheme
    val access = LocalPlatformAccessibilityPreferences.current
    val ink = if (enabled) scheme.onSurface else scheme.onSurface.copy(alpha = if (access.increaseContrast) .72f else .48f)
    val accent = if (isError) scheme.error else scheme.primary
    val labelInk = if (!enabled) ink else if (isError || focused) accent else scheme.onSurfaceVariant
    val fill = when {
        !enabled -> scheme.onSurface.copy(alpha = .032f)
        isError || focused -> accent.copy(alpha = .09f)
        hovered -> scheme.onSurface.copy(alpha = .078f)
        else -> scheme.onSurface.copy(alpha = .05f)
    }
    val fieldShape = RoundedCornerShape(10.dp)
    val outline = if (access.increaseContrast) Modifier.border(1.dp, labelInk, fieldShape) else Modifier
    val type = textStyle ?: MaterialTheme.typography.bodyMedium
    BasicTextField(value, onValueChange, modifier = modifier.then(
        if (isError) Modifier.semantics { error("请检查输入内容") } else Modifier),
        enabled = enabled, interactionSource = interaction, textStyle = type.copy(color = ink),
        singleLine = singleLine, minLines = minLines, maxLines = maxLines,
        keyboardOptions = keyboardOptions, keyboardActions = keyboardActions,
        visualTransformation = visualTransformation, cursorBrush = SolidColor(accent),
        decorationBox = { editor ->
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                CompositionLocalProvider(LocalContentColor provides labelInk) {
                    ProvideTextStyle(MaterialTheme.typography.labelMedium, label)
                }
                Row(Modifier.fillMaxWidth().heightIn(min = if (access.touchExploration) 48.dp else 38.dp)
                    .background(fill, fieldShape).then(outline)
                    .desktopFieldFocusLine(enabled && (focused || isError), accent)
                    .padding(start = 11.dp, end = if (trailingIcon == null) 11.dp else 3.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f).padding(vertical = 8.dp), contentAlignment = Alignment.CenterStart) {
                        if (value.isEmpty() && placeholder != null) {
                            CompositionLocalProvider(LocalContentColor provides scheme.onSurfaceVariant) {
                                ProvideTextStyle(type, placeholder)
                            }
                        }
                        editor()
                    }
                    trailingIcon?.invoke()
                }
                if (supportingText != null) {
                    CompositionLocalProvider(LocalContentColor provides if (isError) scheme.error else scheme.onSurfaceVariant) {
                        ProvideTextStyle(MaterialTheme.typography.bodySmall, supportingText)
                    }
                }
            }
        })
}
