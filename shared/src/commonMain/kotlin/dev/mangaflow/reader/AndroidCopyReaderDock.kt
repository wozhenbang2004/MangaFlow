package dev.mangaflow.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.glass.LocalGlassAccessibilitySettings

/** The two status owners no longer change the ruler's measured width as their text changes. */
@Composable
internal fun AndroidCopyReaderDockStatus(quality: (@Composable () -> Unit)?, prefetch: (@Composable () -> Unit)?) {
    if (quality == null && prefetch == null) return
    Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.weight(1f)) { quality?.invoke() }
        prefetch?.invoke()
    }
}

/** Immediate local tint, with no second expanding ring after release or change of page. */
@Composable
internal fun Modifier.androidCopyDockPress(interactions: MutableInteractionSource, enabled: Boolean,
    fill: Color = Color.Transparent, ink: Color = MaterialTheme.colorScheme.onSurface): Modifier {
    val pressed by interactions.collectIsPressedAsState()
    val focused by interactions.collectIsFocusedAsState()
    val keyboard = LocalInputModeManager.current.inputMode == InputMode.Keyboard
    val contrast = LocalGlassAccessibilitySettings.current.increaseContrast
    val shape = RoundedCornerShape(10.dp)
    val background = if (enabled && pressed) ink.copy(alpha = if (contrast) .22f else .13f) else fill
    return clip(shape).background(background).then(if (enabled && focused && keyboard)
        Modifier.border(if (contrast) 2.dp else 1.dp, MaterialTheme.colorScheme.onSurface, shape) else Modifier)
}

@Composable
internal fun AndroidCopyReaderDockDivider() {
    HorizontalDivider(Modifier.padding(top = 4.dp), color = MaterialTheme.colorScheme.onSurface.copy(alpha = .10f))
}
