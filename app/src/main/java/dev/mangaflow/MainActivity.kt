package dev.mangaflow

import android.Manifest
import android.animation.ValueAnimator
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Paint
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import dev.mangaflow.MangaFlowHost
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import coil3.compose.rememberAsyncImagePainter
import dev.mangaflow.ui.glass.LocalSkinPainter
import dev.mangaflow.ui.glass.LocalPersonaCue
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.ui.MangaFlowTheme
import dev.mangaflow.experience.ExperiencePolicyStore
import android.os.Handler
import android.os.Looper
import android.view.FrameMetrics
import android.view.Window
import android.view.accessibility.AccessibilityManager
import android.view.animation.LinearInterpolator
import androidx.annotation.RequiresApi
import androidx.core.animation.doOnEnd
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.collect

class MainActivity : ComponentActivity() {
    private var refreshRateBeforeResume: Float? = null
    private var displayPreferenceActive = false
    private var experience: ExperiencePolicyStore? = null
    private var frameObserverActive = false
    private val frameObserver = Window.OnFrameMetricsAvailableListener { _, metrics, _ ->
        experience?.recordFrame(metrics.getMetric(FrameMetrics.TOTAL_DURATION))
    }
    private var openUpdatesRequest by mutableIntStateOf(0)
    private var openDownloadsRequest by mutableIntStateOf(0)
    private var launchExitAllowed = false
    private var launchExit: ValueAnimator? = null
    private val notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        // The starting window owns the portrait. The Activity and its first Compose frame own the same plain background.
        setTheme(R.style.Theme_MangaFlow)
        super.onCreate(savedInstanceState)
        val firstMainWindow = !mainWindowCreated
        mainWindowCreated = true
        LaunchFailure.recoveryReport?.let { report ->
            setContent {
                CompositionLocalProvider(LocalMangaContext provides this@MainActivity) {
                  MangaFlowTheme {
                    dev.mangaflow.ui.LaunchFailureMessage(report) {
                        LaunchFailure.retry()
                        (application as MangaFlowApplication).initializeServices()
                        recreate()
                    }
                  }
                }
            }
            return
        }
        enableEdgeToEdge()
        // Keep the real app visible behind three-button navigation as well as gestures.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) window.isNavigationBarContrastEnforced = false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && firstMainWindow &&
            savedInstanceState == null && intent.isOrdinaryLauncherOpen()) {
            installLaunchExit()
        }
        consumeNavigationIntent(intent)
        (application as MangaFlowApplication).initializeServices()
        experience = ExperiencePolicyStore.get(this)
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                experience?.state?.collect { preferDisplayRefreshRate() }
            }
        }
        setContent {
            val view = LocalView.current
            CompositionLocalProvider(
                LocalSkinPainter provides { name -> rememberAsyncImagePainter("file:///android_asset/$name.png") },
                LocalPersonaCue provides { view.playSoundEffect(android.view.SoundEffectConstants.CLICK) },
            ) {
                MangaFlowHost(this@MainActivity, openUpdatesRequest, openDownloadsRequest,
                    ::requestNotificationPermission, animateLaunch = false,
                    launchIcon = { painterResource(R.drawable.kayoko_launcher_portrait) })
            }
        }
    }

    private fun Intent.isOrdinaryLauncherOpen(): Boolean {
        // Both download notifications use CLEAR_TOP. The anime one has no navigation extra.
        val returning = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY
        return action == Intent.ACTION_MAIN && hasCategory(Intent.CATEGORY_LAUNCHER) && data == null &&
            (flags and returning) == 0 && !getBooleanExtra("open_updates", false) && !getBooleanExtra("open_downloads", false)
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private fun installLaunchExit() {
        launchExitAllowed = true
        splashScreen.setOnExitAnimationListener { splash ->
            val portrait = splash.iconView
            val accessibility = getSystemService(AccessibilityManager::class.java)
            if (!launchExitAllowed || isFinishing || isDestroyed || portrait == null || portrait.width == 0 ||
                portrait.height == 0 || !ValueAnimator.areAnimatorsEnabled() || accessibility?.isTouchExplorationEnabled == true) {
                launchExitAllowed = false
                splash.remove()
                return@setOnExitAnimationListener
            }
            // Keep Android's own masked launcher. A second Compose portrait would
            // jump between different device masks and replay the opening twice.
            val echo = HeadphoneEcho(portrait)
            val location = IntArray(2)
            portrait.getLocationInWindow(location)
            val origin = IntArray(2)
            splash.getLocationInWindow(origin)
            val x = location[0] - origin[0]
            val y = location[1] - origin[1]
            echo.layout(x, y, x + portrait.width, y + portrait.height)
            splash.overlay.add(echo)
            val exit = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 400L
                interpolator = LinearInterpolator()
                addUpdateListener { animation ->
                    val fraction = animation.animatedFraction
                    echo.phase = fraction
                    echo.invalidate()
                    val fade = ((fraction - .34f) / .66f).coerceIn(0f, 1f)
                    splash.alpha = 1f - fade * fade * (3f - 2f * fade)
                }
                doOnEnd {
                    launchExitAllowed = false
                    launchExit = null
                    splash.overlay.remove(echo)
                    splash.remove()
                }
            }
            launchExit = exit
            exit.start()
        }
    }

    private fun finishLaunchExit() {
        launchExitAllowed = false
        launchExit?.end()
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (launchExitAllowed && event.actionMasked == MotionEvent.ACTION_DOWN) finishLaunchExit()
        return super.dispatchTouchEvent(event)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (launchExitAllowed && event.action == KeyEvent.ACTION_DOWN) finishLaunchExit()
        return super.dispatchKeyEvent(event)
    }

    override fun onResume() {
        super.onResume()
        displayPreferenceActive = true
        if (experience != null && !frameObserverActive) {
            window.addOnFrameMetricsAvailableListener(frameObserver, Handler(Looper.getMainLooper()))
            frameObserverActive = true
        }
        preferDisplayRefreshRate()
    }

    override fun onPause() {
        finishLaunchExit()
        displayPreferenceActive = false
        if (frameObserverActive) {
            window.removeOnFrameMetricsAvailableListener(frameObserver)
            frameObserverActive = false
        }
        refreshRateBeforeResume?.let { original ->
            val attributes = window.attributes
            if (attributes.preferredRefreshRate != original) {
                attributes.preferredRefreshRate = original
                window.attributes = attributes
            }
        }
        refreshRateBeforeResume = null
        super.onPause()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) preferDisplayRefreshRate()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        preferDisplayRefreshRate()
    }

    private fun preferDisplayRefreshRate() {
        if (!displayPreferenceActive) return
        val display = window.decorView.display ?: return
        val current = display.mode
        val budget = experience?.state?.value
        val supported = display.supportedModes.asSequence()
            .filter { it.physicalWidth == current.physicalWidth && it.physicalHeight == current.physicalHeight }
            .map { it.refreshRate }.filter { it.isFinite() && it > 0f }.toList()
        val refreshRate = if (budget?.preferHighRefresh == true) {
            val cap = budget.refreshHz
            (if (cap == null) supported else supported.filter { it <= cap + .5f }).maxOrNull() ?: 0f
        } else 0f
        val attributes = window.attributes
        if (refreshRateBeforeResume == null) refreshRateBeforeResume = attributes.preferredRefreshRate
        // Idle/eco/protection explicitly release the vote. Resolution stays system-owned.
        if (attributes.preferredRefreshRate != refreshRate) {
            attributes.preferredRefreshRate = refreshRate
            window.attributes = attributes
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        finishLaunchExit()
        setIntent(intent)
        consumeNavigationIntent(intent)
    }

    private fun consumeNavigationIntent(intent: Intent) {
        if (intent.getBooleanExtra("open_updates", false)) openUpdatesRequest++
        else if (intent.getBooleanExtra("open_downloads", false)) openDownloadsRequest++
        intent.removeExtra("open_updates")
        intent.removeExtra("open_downloads")
    }

    private fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    private companion object {
        var mainWindowCreated = false
    }
}

/** Two brief strokes just outside the safe circle of the adaptive icon. */
private class HeadphoneEcho(portrait: View) : View(portrait.context) {
    var phase = 0f
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF9889CC.toInt()
        strokeCap = Paint.Cap.ROUND
    }

    override fun onDraw(canvas: Canvas) {
        val side = minOf(width, height).toFloat()
        ink.strokeWidth = side * .024f
        val cx = width * .5f
        val cy = height * .5f
        fun beat(start: Float, x: Float, y: Float, dx: Float, dy: Float) {
            val t = ((phase - start) / .61f).coerceIn(0f, 1f)
            if (t <= 0f || t >= 1f) return
            val pulse = 4f * t * (1f - t)
            ink.alpha = (255f * pulse).toInt().coerceIn(0, 255)
            canvas.drawLine(cx + x * side, cy + y * side, cx + (x + dx * pulse) * side,
                cy + (y + dy * pulse) * side, ink)
        }
        beat(0f, .278f, -.246f, .058f, -.105f)
        beat(.16f, .347f, -.174f, .106f, -.043f)
    }
}
