package dev.mangaflow.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.platform.storage.PreferenceChangeListener
import dev.mangaflow.platform.storage.preferences
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.staticCompositionLocalOf

internal typealias DesktopExteriorNavigationContent =
    @Composable (open: Boolean, toggle: () -> Unit, dismiss: () -> Unit) -> Unit

internal typealias DesktopExteriorNavigationHost = @Composable (actionsEnabled: Boolean, DesktopExteriorNavigationContent) -> Unit

internal val LocalDesktopExteriorNavigationHost = compositionLocalOf<DesktopExteriorNavigationHost?> { null }
internal val LocalDesktopExteriorNavigationActive = compositionLocalOf { false }

internal val LocalDesktopExteriorNavigationAbove = staticCompositionLocalOf { false }
internal val LocalDesktopExteriorNavigationPinned = compositionLocalOf { false }

/** The AWT peer uses logical pixels. Keep the left target stationary across open and close. */
internal fun exteriorTriggerWidth(fontScale: Float): Int =
    76 + (66 * fontScale.coerceIn(1f, 2f)).toInt()

private const val EXTERIOR_NAVIGATION = "exterior_navigation"

@Composable
internal fun rememberExteriorPreference(): State<Boolean> {
    val context = LocalMangaContext.current
    val store = remember(context) { preferences(context, "desktop-appearance") }
    val value = remember(store) { mutableStateOf(store.getBoolean(EXTERIOR_NAVIGATION, false)) }
    DisposableEffect(store) {
        val listener = PreferenceChangeListener { source, key ->
            if (key == EXTERIOR_NAVIGATION || key == null) value.value = source.getBoolean(EXTERIOR_NAVIGATION, false)
        }
        store.registerOnSharedPreferenceChangeListener(listener)
        value.value = store.getBoolean(EXTERIOR_NAVIGATION, false)
        onDispose { store.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    return value
}

internal fun setExteriorNavigation(context: dev.mangaflow.platform.PlatformContext, enabled: Boolean) {
    preferences(context, "desktop-appearance").edit().putBoolean(EXTERIOR_NAVIGATION, enabled).apply()
}
