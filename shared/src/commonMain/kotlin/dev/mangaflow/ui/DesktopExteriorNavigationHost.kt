package dev.mangaflow.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.staticCompositionLocalOf

internal typealias DesktopExteriorNavigationContent =
    @Composable (open: Boolean, toggle: () -> Unit, dismiss: () -> Unit) -> Unit

internal typealias DesktopExteriorNavigationHost = @Composable (actionsEnabled: Boolean, DesktopExteriorNavigationContent) -> Unit

internal val LocalDesktopExteriorNavigationHost = compositionLocalOf<DesktopExteriorNavigationHost?> { null }
internal val LocalDesktopExteriorNavigationActive = compositionLocalOf { false }

internal val LocalDesktopExteriorNavigationAbove = staticCompositionLocalOf { false }
internal val LocalCoreOrbit = compositionLocalOf { false }
