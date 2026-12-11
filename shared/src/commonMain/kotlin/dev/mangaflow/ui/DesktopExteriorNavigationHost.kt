package dev.mangaflow.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf

internal typealias DesktopExteriorNavigationContent =
    @Composable (open: Boolean, toggle: () -> Unit, dismiss: () -> Unit) -> Unit

internal typealias DesktopExteriorNavigationHost = @Composable (actionsEnabled: Boolean, DesktopExteriorNavigationContent) -> Unit

internal val LocalDesktopExteriorNavigationHost = staticCompositionLocalOf<DesktopExteriorNavigationHost?> { null }
internal val LocalDesktopExteriorNavigationActive = staticCompositionLocalOf { false }

internal val LocalDesktopExteriorNavigationAbove = staticCompositionLocalOf { false }
