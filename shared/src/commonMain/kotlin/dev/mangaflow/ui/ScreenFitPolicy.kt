@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package dev.mangaflow.ui

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.add
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import dev.mangaflow.storage.ScreenFitMode
import dev.mangaflow.storage.ScreenFitState
import dev.mangaflow.storage.ScreenFitStore

internal val LocalCutoutRoutes = staticCompositionLocalOf<CutoutRailPlacement?> { null }

internal data class LandscapeDockPlacement(val axis: LandscapeDockAxis, val onLeft: Boolean, val extent: Dp) {
    val side: WindowInsetsSides
        get() = when {
            axis == LandscapeDockAxis.Top -> WindowInsetsSides.Top
            onLeft -> WindowInsetsSides.Left
            else -> WindowInsetsSides.Right
        }
}

internal val LocalLandscapeDock = compositionLocalOf<LandscapeDockPlacement?> { null }

internal val LocalScreenFit = staticCompositionLocalOf { ScreenFitState() }

/** Backgrounds remain outside this policy; only page foregrounds opt into its viewport. */
@Composable
internal fun ScreenFitProvider(content: @Composable () -> Unit) {
    val context = LocalMangaContext.current
    val store = remember(context) { ScreenFitStore.get(context) }
    val state by store.appliedState.collectAsStateWithLifecycle()
    CompositionLocalProvider(LocalScreenFit provides state, content = content)
}

// An overlay owns its IME. A SAFE root normally takes the full safeDrawing insets, which
// would otherwise also resize the scene behind the glass on each frame of keyboard motion.
internal val LocalSearchScenes = staticCompositionLocalOf<MutableIntState?> { null }

@Composable
internal fun KeepSearchSceneStable(present: Boolean) {
    if (!present || platformKind != PlatformKind.ANDROID) return
    val owners = LocalSearchScenes.current ?: return
    DisposableEffect(owners) {
        owners.intValue++
        onDispose { owners.intValue-- }
    }
}

@Composable
private fun sceneSafeArea(): WindowInsets = WindowInsets.systemBars.union(WindowInsets.displayCutout)

@Composable
private fun viewportInsets(safe: WindowInsets): WindowInsets = when (LocalScreenFit.current.mode) {
    ScreenFitMode.AUTO -> safe.only(WindowInsetsSides.Horizontal)
    ScreenFitMode.FILL -> WindowInsets(0, 0, 0, 0)
    ScreenFitMode.AVOID_CUTOUT -> WindowInsets.displayCutout
    ScreenFitMode.SAFE -> safe
}

@Composable
internal fun screenFitViewportInsets(): WindowInsets = viewportInsets(
    if (LocalScreenFit.current.mode == ScreenFitMode.SAFE && (LocalSearchScenes.current?.intValue ?: 0) > 0)
        sceneSafeArea() else WindowInsets.safeDrawing
)

/** Area already consumed by the root viewport before the keyboard opens. */
@Composable
internal fun screenFitSceneViewportInsets(): WindowInsets = viewportInsets(sceneSafeArea())

/** Dimensions for covers, columns and stage breakpoints. The scrolling pane still avoids the IME. */
@Composable
internal fun screenFitSceneInsets(): WindowInsets {
    if (platformKind != PlatformKind.ANDROID) return screenFitContentInsets()
    val safe = sceneSafeArea()
    return safe.withCutoutRoutes().exclude(viewportInsets(safe))
}

/** Residual protection belongs to headers, list content padding and floating controls. */
@Composable
internal fun screenFitContentInsets(): WindowInsets =
    WindowInsets.safeDrawing.withCutoutRoutes().exclude(screenFitViewportInsets())

private fun WindowInsets.withCameraLane(cutout: CutoutRailPlacement?): WindowInsets = when {
    cutout == null -> this
    cutout.onLeft -> union(WindowInsets(left = cutout.laneWidth))
    else -> union(WindowInsets(right = cutout.laneWidth))
}

/** The dock starts immediately inboard of system chrome and the two physical camera buttons. */
@Composable
internal fun landscapeDockSafeInsets(cutout: CutoutRailPlacement?): WindowInsets =
    WindowInsets.safeDrawing.withCameraLane(cutout)

/** Apply to the dock in the unpadded window Box; it uses the same safe boundary as page content. */
@Composable
internal fun BoxScope.landscapeDockBounds(placement: LandscapeDockPlacement, cutout: CutoutRailPlacement?): Modifier {
    val safe = landscapeDockSafeInsets(cutout)
    return if (placement.axis == LandscapeDockAxis.Top) {
        Modifier.align(Alignment.TopCenter)
            .windowInsetsPadding(safe.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
            .fillMaxWidth().height(placement.extent)
    } else {
        Modifier.align(if (placement.onLeft) AbsoluteAlignment.TopLeft else AbsoluteAlignment.TopRight)
            .windowInsetsPadding(safe.only(placement.side + WindowInsetsSides.Vertical))
            .width(placement.extent).fillMaxHeight()
    }
}

@Composable
internal fun WindowInsets.withCutoutRoutes(): WindowInsets {
    val cutout = LocalCutoutRoutes.current
    val base = withCameraLane(cutout)
    val dock = LocalLandscapeDock.current ?: return base
    val thickness = when {
        dock.axis == LandscapeDockAxis.Top -> WindowInsets(top = dock.extent)
        dock.onLeft -> WindowInsets(left = dock.extent)
        else -> WindowInsets(right = dock.extent)
    }
    return base.union(landscapeDockSafeInsets(cutout).only(dock.side).add(thickness))
}

@Composable
internal fun Modifier.screenFitViewport(): Modifier {
    val state = LocalScreenFit.current
    return windowInsetsPadding(screenFitViewportInsets())
        .padding(state.marginDp.dp)
        .then(if (state.cornerDp > 0f) Modifier.clip(RoundedCornerShape(state.cornerDp.dp)) else Modifier)
}
