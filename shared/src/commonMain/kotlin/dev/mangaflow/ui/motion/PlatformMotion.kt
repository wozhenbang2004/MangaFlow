package dev.mangaflow.ui.motion

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.State
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalWindowInfo
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind

@Immutable
internal data class PlatformAccessibilityPreferences(
    val motionEnabled: Boolean = true,
    val touchExploration: Boolean = false,
    val reduceTransparency: Boolean = false,
    val increaseContrast: Boolean = false,
)

internal val LocalPlatformAccessibilityPreferences = staticCompositionLocalOf { PlatformAccessibilityPreferences() }

internal val LocalDesktopKeyboardFocus = staticCompositionLocalOf<State<Boolean>?> { null }

@Composable
internal expect fun rememberDesktopKeyboardFocus(): State<Boolean>?

/** Route the focus cue without changing the focused control or keyboard navigation. */
@Composable
internal fun motionFocusVisible(focused: Boolean): Boolean {
    if (!focused || platformKind != PlatformKind.DESKTOP) return focused
    val accessibility = LocalPlatformAccessibilityPreferences.current
    return LocalWindowInfo.current.isWindowFocused &&
        (accessibility.increaseContrast || accessibility.touchExploration ||
            LocalDesktopKeyboardFocus.current?.value != false)
}

@Composable
internal expect fun rememberPlatformAccessibilityPreferences(): PlatformAccessibilityPreferences

@Composable
internal expect fun rememberNativeFeelFeedback(): (FeelEvent) -> Boolean

/** Android disables its separate native window animation; other hosts animate the same Compose layer. */
@Composable
internal expect fun MotionDialogWindowPolicy(visible: Boolean, backgroundDim: Float)
