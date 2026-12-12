package dev.mangaflow.ui

import androidx.compose.runtime.compositionLocalOf

// Only the few navigation rows sharing space with the caption buttons need to remeasure.
internal val LocalDesktopWindowControlsPresent = compositionLocalOf { false }
