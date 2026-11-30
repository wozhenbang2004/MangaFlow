package dev.mangaflow.ui.motion

import android.app.UiModeManager
import android.database.ContentObserver
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.View
import android.view.ViewTreeObserver
import android.view.Window
import android.view.WindowManager
import android.view.accessibility.AccessibilityManager
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.content.ContextCompat
import androidx.core.view.HapticFeedbackConstantsCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.platform.monotonicTimeMillis
import dev.mangaflow.ui.platform.androidLandscapeImmersiveBars
import dev.mangaflow.ui.platform.hideAndroidLandscapeSystemBars
import java.util.WeakHashMap

@Composable
internal actual fun rememberWindowHistoryBack(): (() -> Unit)? {
    val dispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher ?: return null
    return remember(dispatcher) { dispatcher::onBackPressed }
}

@Composable
internal actual fun rememberDesktopKeyboardFocus(): State<Boolean>? = null

@Composable
internal actual fun rememberPlatformAccessibilityPreferences(): PlatformAccessibilityPreferences {
    val context = LocalMangaContext.current
    val resolver = context.contentResolver
    val accessibility = remember(context) { context.getSystemService(AccessibilityManager::class.java) }
    var touchExploration by remember(accessibility) { mutableStateOf(accessibility?.isTouchExplorationEnabled == true) }
    var contrast by remember { mutableStateOf(false) }
    fun enabled() = Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f
    var motionEnabled by remember(resolver) { mutableStateOf(enabled()) }
    DisposableEffect(accessibility) {
        val listener = AccessibilityManager.TouchExplorationStateChangeListener { touchExploration = it }
        accessibility?.addTouchExplorationStateChangeListener(listener)
        touchExploration = accessibility?.isTouchExplorationEnabled == true
        onDispose { accessibility?.removeTouchExplorationStateChangeListener(listener) }
    }
    DisposableEffect(resolver) {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) { motionEnabled = enabled() }
        }
        resolver.registerContentObserver(Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE), false, observer)
        motionEnabled = enabled()
        onDispose { resolver.unregisterContentObserver(observer) }
    }
    DisposableEffect(context) {
        if (Build.VERSION.SDK_INT >= 34) {
            val manager = context.getSystemService(UiModeManager::class.java)
            contrast = (manager?.contrast ?: 0f) > 0f
            val listener = UiModeManager.ContrastChangeListener { contrast = it > 0f }
            manager?.addContrastChangeListener(ContextCompat.getMainExecutor(context), listener)
            onDispose { manager?.removeContrastChangeListener(listener) }
        } else onDispose { }
    }
    return PlatformAccessibilityPreferences(motionEnabled, touchExploration, increaseContrast = contrast)
}

// Weak window keys replace the former application R.id tag without retaining disposed windows.
private val windowFeedbackTimes = WeakHashMap<View, Long>()

@Composable
internal actual fun rememberNativeFeelFeedback(): (FeelEvent) -> Boolean {
    val view = LocalView.current
    return remember(view) {
        feedback@{ event ->
            val owner = view.rootView
            val now = monotonicTimeMillis()
            val previous = windowFeedbackTimes[owner]
            if (previous != null && now - previous < MangaMotion.HapticInterval) return@feedback false
            val constant = when (event) {
                FeelEvent.Selection -> HapticFeedbackConstantsCompat.SEGMENT_TICK
                FeelEvent.Threshold -> HapticFeedbackConstantsCompat.GESTURE_THRESHOLD_ACTIVATE
                FeelEvent.Confirm -> HapticFeedbackConstantsCompat.CONFIRM
                FeelEvent.Reject -> HapticFeedbackConstantsCompat.REJECT
                FeelEvent.Undo -> HapticFeedbackConstantsCompat.GESTURE_END
            }
            // Native fallback honors hardware and system/view haptic settings.
            ViewCompat.performHapticFeedback(view, constant).also { accepted ->
                if (accepted) windowFeedbackTimes[owner] = now
            }
        }
    }
}

@Composable
internal fun AndroidDialogLandscapeSystemBars(window: Window?, visible: Boolean) {
    val immersive = androidLandscapeImmersiveBars()
    val controller = remember(window) { window?.let { WindowCompat.getInsetsController(it, it.decorView) } }
    val originalBehavior = remember(controller) { controller?.systemBarsBehavior }
    var appliedImmersion by remember(window) { mutableStateOf(false) }
    DisposableEffect(window, controller, visible, immersive) {
        if (window != null && controller != null && visible && immersive) {
            val decor = window.decorView
            val observer = decor.viewTreeObserver
            val focusListener = ViewTreeObserver.OnWindowFocusChangeListener { focused ->
                if (focused) controller.hideAndroidLandscapeSystemBars()
            }
            observer.addOnWindowFocusChangeListener(focusListener)
            controller.hideAndroidLandscapeSystemBars()
            appliedImmersion = true
            onDispose {
                val currentObserver = if (observer.isAlive) observer else decor.viewTreeObserver
                if (currentObserver.isAlive) currentObserver.removeOnWindowFocusChangeListener(focusListener)
            }
        } else {
            // A closing dialog gives visibility back to its owner. Restore only if
            // this same dialog stays open as the Activity leaves immersive mode.
            if (controller != null && visible && !immersive && appliedImmersion) {
                originalBehavior?.let { controller.systemBarsBehavior = it }
                controller.show(WindowInsetsCompat.Type.statusBars() or WindowInsetsCompat.Type.navigationBars())
                appliedImmersion = false
            }
            onDispose { }
        }
    }
}

@Composable
internal actual fun MotionDialogWindowPolicy(visible: Boolean, backgroundDim: Float) {
    val window = (LocalView.current.parent as? DialogWindowProvider)?.window
    AndroidDialogLandscapeSystemBars(window, visible)
    SideEffect {
        window?.let { target ->
            val attributes = target.attributes
            if (attributes.windowAnimations != 0) target.setWindowAnimations(0)
            if (attributes.dimAmount != backgroundDim) target.setDimAmount(backgroundDim)
            // A wrap-content window feeds the panel's measured height back into its
            // percentage viewport limit. Keep the host stable; its child still wraps
            // naturally, and DialogLayout retains its centering/outside-hit bounds.
            if (attributes.height != WindowManager.LayoutParams.MATCH_PARENT) {
                target.setLayout(attributes.width, WindowManager.LayoutParams.MATCH_PARENT)
            }
            val mask = WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
            val flags = target.attributes.flags and mask
            if (visible && flags != 0) target.clearFlags(mask)
            else if (!visible && flags != mask) target.addFlags(mask)
        }
    }
}
