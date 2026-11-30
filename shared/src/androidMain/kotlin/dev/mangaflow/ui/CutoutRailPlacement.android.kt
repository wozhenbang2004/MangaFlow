package dev.mangaflow.ui

import android.app.Activity
import android.content.res.Configuration
import android.os.Build
import android.view.RoundedCorner
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.WindowInsets
import android.view.WindowManager
import androidx.activity.compose.LocalActivity
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import dev.mangaflow.storage.ScreenFitMode
import dev.mangaflow.ui.platform.androidLandscapeImmersiveBars

@Composable
internal actual fun rememberCutoutRailPlacement(): CutoutRailPlacement? {
    val fit = LocalScreenFit.current
    if (Build.VERSION.SDK_INT < 28 || fit.mode != ScreenFitMode.FILL || fit.marginDp != 0f ||
        fit.cornerDp != 0f || LocalConfiguration.current.orientation != Configuration.ORIENTATION_LANDSCAPE ||
        !androidLandscapeImmersiveBars()
    ) return null

    val host = LocalView.current
    val activity = LocalActivity.current ?: return null
    if (host.rootView !== activity.window.decorView) return null
    val density = LocalDensity.current
    val target = with(density) { 48.dp.roundToPx() }
    val gap = with(density) { 6.dp.roundToPx() }
    var placement by remember(activity, host, target, gap) { mutableStateOf<CutoutRailPlacement?>(null) }
    DisposableEffect(activity, host, target, gap) {
        val content = activity.findViewById<ViewGroup>(android.R.id.content)
        val window = activity.window
        val defaultMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_DEFAULT
        val shortEdges = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        val requestShortEdges = Build.VERSION.SDK_INT < 35 && window.attributes.layoutInDisplayCutoutMode == defaultMode
        if (requestShortEdges) window.attributes = window.attributes.apply { layoutInDisplayCutoutMode = shortEdges }

        fun refresh() {
            placement = host.cutoutPlacement(activity, target, gap)
        }

        // Observe a separate zero-size sibling before Compose consumes insets on Android 9/10.
        // Returning the original insets preserves the host's own listener and its IME animation.
        val observer = View(host.context).apply {
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            setWillNotDraw(true)
        }
        ViewCompat.setOnApplyWindowInsetsListener(observer) { _, insets ->
            refresh()
            insets
        }
        content?.addView(observer, 0, ViewGroup.LayoutParams(0, 0))
        val tree = host.viewTreeObserver
        val layoutListener = ViewTreeObserver.OnGlobalLayoutListener { refresh() }
        tree.addOnGlobalLayoutListener(layoutListener)
        refresh()
        ViewCompat.requestApplyInsets(observer)
        onDispose {
            ViewCompat.setOnApplyWindowInsetsListener(observer, null)
            content?.removeView(observer)
            val currentTree = if (tree.isAlive) tree else host.viewTreeObserver
            if (currentTree.isAlive) currentTree.removeOnGlobalLayoutListener(layoutListener)
            if (requestShortEdges && window.attributes.layoutInDisplayCutoutMode == shortEdges) {
                window.attributes = window.attributes.apply { layoutInDisplayCutoutMode = defaultMode }
            }
        }
    }
    return placement
}

@RequiresApi(28)
private fun View.cutoutPlacement(activity: Activity, target: Int, gap: Int): CutoutRailPlacement? {
    if (!isAttachedToWindow || width <= height || width == 0 || height == 0 ||
        activity.isInMultiWindowMode || activity.isInPictureInPictureMode
    ) return null
    val insets = ViewCompat.getRootWindowInsets(this) ?: return null
    if (insets.isVisible(WindowInsetsCompat.Type.ime())) return null
    val cutout = insets.displayCutout ?: return null
    if (cutout.safeInsetLeft == 0 && cutout.safeInsetRight == 0) return null

    // RootWindowInsets uses the decor coordinate space. A letterboxed/offset Compose host
    // can have a different origin even when its bounds happen to be the same size.
    val decor = rootView
    val location = IntArray(2)
    getLocationInWindow(location)
    val hostX = location[0]
    val hostY = location[1]
    decor.getLocationInWindow(location)
    val dx = hostX - location[0]
    val dy = hostY - location[1]
    val hostBounds = IntRect(dx, dy, dx + width, dy + height)
    val nativeInsets = insets.toWindowInsets()
    val nativeCutout = nativeInsets?.displayCutout
    val leftHole = if (Build.VERSION.SDK_INT >= 29) nativeCutout?.boundingRectLeft else null
    val rightHole = if (Build.VERSION.SDK_INT >= 29) nativeCutout?.boundingRectRight else null
    val holes = cutout.boundingRects.mapNotNull { rect ->
        val visible = IntRect(rect.left, rect.top, rect.right, rect.bottom).intersect(hostBounds)
        if (visible.isEmpty) return@mapNotNull null
        val side = when {
            leftHole != null && rightHole != null -> when (rect) {
                leftHole -> true
                rightHole -> false
                else -> null
            }
            // Android 9 reports the edge's depth and all bounds, without a per-edge getter.
            // Punch holes still belong to this edge when there are lit pixels in front of them.
            cutout.safeInsetLeft > 0 && rect.right <= cutout.safeInsetLeft -> true
            cutout.safeInsetRight > 0 && rect.left >= decor.width - cutout.safeInsetRight -> false
            else -> null
        }
        RailCutout(visible.translate(-dx, -dy), side)
    }
    if (holes.isEmpty()) return null

    // A temporarily revealed immersive bar can stay "invisible" in the client's insets.
    // Keep these two buttons outside its real footprint without padding the whole scene.
    val transientBars = insets.getInsetsIgnoringVisibility(WindowInsetsCompat.Type.systemBars())
    // Ordinary back swipes keep their normal precedence, including beside a button.
    val reserved = insets.getInsets(
        WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.tappableElement() or
            WindowInsetsCompat.Type.mandatorySystemGestures(),
    )
    val waterfall = cutout.waterfallInsets
    val usable = IntRect(
        maxOf(reserved.left, waterfall.left, transientBars.left),
        maxOf(reserved.top, waterfall.top, transientBars.top),
        decor.width - maxOf(reserved.right, waterfall.right, transientBars.right),
        decor.height - maxOf(reserved.bottom, waterfall.bottom, transientBars.bottom),
    ).intersect(hostBounds).translate(-dx, -dy)
    return placeCutoutRail(
        IntSize(width, height), usable, holes,
        leftDepth = (cutout.safeInsetLeft - dx).coerceIn(0, width),
        rightDepth = (dx + width - (decor.width - cutout.safeInsetRight)).coerceIn(0, width),
        target = target, gap = gap,
    ) { rect ->
        Build.VERSION.SDK_INT < 31 || nativeInsets == null || nativeInsets.insideCorners(rect.translate(dx, dy))
    }
}

@RequiresApi(31)
private fun WindowInsets.insideCorners(rect: IntRect): Boolean {
    for (position in RoundedCorner.POSITION_TOP_LEFT..RoundedCorner.POSITION_BOTTOM_LEFT) {
        val corner = getRoundedCorner(position) ?: continue
        val center = corner.center
        val left = position == RoundedCorner.POSITION_TOP_LEFT || position == RoundedCorner.POSITION_BOTTOM_LEFT
        val top = position == RoundedCorner.POSITION_TOP_LEFT || position == RoundedCorner.POSITION_TOP_RIGHT
        val x = if (left) center.x - rect.left else rect.right - center.x
        val y = if (top) center.y - rect.top else rect.bottom - center.y
        if (x > 0 && y > 0 && x.toLong() * x + y.toLong() * y > corner.radius.toLong() * corner.radius) return false
    }
    return true
}
