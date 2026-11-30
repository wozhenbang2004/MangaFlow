@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package dev.mangaflow.reader

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.captionBar
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.layout.union
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import dev.mangaflow.ui.motion.AndroidDialogLandscapeSystemBars
import dev.mangaflow.ui.platform.androidLandscapeImmersiveBars
import dev.mangaflow.ui.platform.releaseAndroidReaderSystemBars
import dev.mangaflow.ui.platform.setAndroidReaderSystemBars

@Composable
internal actual fun ReaderWindow(keepScreenOn: Boolean, controlsVisible: Boolean, lightChrome: Boolean) {
    val context = LocalContext.current
    val view = LocalView.current
    val activity = remember(context) { context.activity() } ?: return
    val window = activity.window
    val owner = remember(activity, window, view) { Any() }
    DisposableEffect(activity, window, view, owner) {
        val originalKeepOn = (window.attributes.flags and WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) != 0
        val controller = WindowCompat.getInsetsController(window, view)
        val oldLightStatus = controller.isAppearanceLightStatusBars
        val oldLightNavigation = controller.isAppearanceLightNavigationBars
        onDispose {
            releaseAndroidReaderSystemBars(activity, owner)
            if (originalKeepOn) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            controller.isAppearanceLightStatusBars = oldLightStatus
            controller.isAppearanceLightNavigationBars = oldLightNavigation
        }
    }
    LaunchedEffect(activity, window, view, owner, keepScreenOn, controlsVisible, lightChrome) {
        if (keepScreenOn) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.getInsetsController(window, view).apply {
            isAppearanceLightStatusBars = lightChrome
            isAppearanceLightNavigationBars = lightChrome
        }
        setAndroidReaderSystemBars(activity, owner, controlsVisible)
    }
}

private tailrec fun Context.activity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.activity()
    else -> null
}

@Composable
internal actual fun ConfigureReaderDialogWindow(dimAmount: Float) {
    val window = (LocalView.current.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window
    AndroidDialogLandscapeSystemBars(window, visible = true)
    androidx.compose.runtime.SideEffect { window?.setDimAmount(dimAmount.coerceIn(0f, 1f)) }
}

@Composable
internal actual fun readerNavigationInsets(): WindowInsets = if (androidLandscapeImmersiveBars())
    WindowInsets.displayCutout.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)
else WindowInsets.navigationBarsIgnoringVisibility

@Composable
internal actual fun readerStatusInsets(): WindowInsets = if (androidLandscapeImmersiveBars())
    WindowInsets.displayCutout.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
else WindowInsets.statusBarsIgnoringVisibility.union(WindowInsets.captionBar)
