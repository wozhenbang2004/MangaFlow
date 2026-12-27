package dev.mangaflow.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Layout policy uses the app's measured window, never a device model or physical display. */
@Immutable
data class MangaWindowSize(val width: Dp, val height: Dp, val fontScale: Float) {
    val shortHeight: Boolean get() = height < 480.dp
    val panelHeight: Dp get() = (height - 48.dp).coerceAtLeast(1.dp)
}

internal fun isCompactLandscapeViewport(width: Dp, usableHeight: Dp): Boolean =
    usableHeight > 0.dp && usableHeight < 420.dp && width >= usableHeight * 1.25f

// Window resizing and the desktop sidebar spring update this value every layout frame.
// Track readers so those changes do not invalidate the entire application subtree.
val LocalMangaWindow = compositionLocalOf {
    MangaWindowSize(360.dp, 640.dp, 1f)
}

/** These bounds keep artwork and text readable without stretching phone-sized controls. */
object MangaLayout {
    val DesktopWorkspaceWidth = 1440.dp
    val BrowseWidth = 1120.dp
    val DetailWidth = 960.dp
    val ListWidth = 880.dp
    val SettingsWidth = 760.dp
    val AccountWidth = 840.dp
    val PanelWidth = 640.dp
    val ReaderPageWidth = 864.dp

    fun desktopBrowseWidth(windowWidth: Dp): Dp =
        (windowWidth - 48.dp).coerceAtLeast(1.dp).coerceAtMost(1560.dp)

    fun automaticDesktopColumns(width: Dp, fontScale: Float, gap: Dp, inset: Dp): Int =
        columns(width, 8, 156.dp * fontScale.coerceAtLeast(1f), gap, inset)

    fun sidePadding(width: Dp): Dp = if (width < 360.dp) 12.dp else 20.dp

    /** Keep both task regions usable before admitting a side-by-side layout. */
    internal fun landscapeLeadingWidth(width: Dp, leadingMin: Dp, mainMin: Dp,
        leadingMax: Dp, fraction: Float): Dp? {
        val available = minOf(leadingMax, width - mainMin)
        return if (available < leadingMin) null else (width * fraction).coerceIn(leadingMin, available)
    }

    fun columns(width: Dp, maximum: Int, minimum: Dp, gap: Dp, inset: Dp = 0.dp): Int {
        val available = (width - inset * 2).coerceAtLeast(0.dp)
        return ((available + gap) / (minimum + gap)).toInt().coerceIn(1, maximum.coerceAtLeast(1))
    }
}

/** The touch header and its content inset share the same constrained width.
 * Desktop and non-catalogue routes keep a plain box with no width observer. */
@Composable
internal fun CatalogueViewport(modifier: Modifier, ink: HeaderInkCells?, tools: Dp,
    content: @Composable BoxScope.(BrowseRail) -> Unit) {
    if (ink == null) {
        Box(modifier) { content(BrowseRail()) }
    } else {
        BoxWithConstraints(modifier) {
            val rail = rememberBrowseRail(maxWidth, ink, tools)
            content(rail)
        }
    }
}

/** Keep exact window changes in measurement, outside the catalogue and navigation composition. */
internal fun Modifier.desktopBrowseWidth(window: State<MangaWindowSize>): Modifier = layout { measurable, bounds ->
    val limit = if (bounds.hasBoundedWidth && bounds.maxWidth < 760.dp.roundToPx()) bounds.maxWidth
        else MangaLayout.desktopBrowseWidth(window.value.width).roundToPx().coerceIn(bounds.minWidth, bounds.maxWidth)
    val child = measurable.measure(bounds.copy(maxWidth = limit))
    layout(child.width, child.height) { child.placeRelative(0, 0) }
}

/** All targets supply their actual Compose window to the same layout policy. */
@Composable
fun MangaAdaptiveLayout(content: @Composable () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val window = MangaWindowSize(maxWidth, maxHeight, LocalDensity.current.fontScale.coerceAtLeast(1f))
        CompositionLocalProvider(LocalMangaWindow provides window, content = content)
    }
}
