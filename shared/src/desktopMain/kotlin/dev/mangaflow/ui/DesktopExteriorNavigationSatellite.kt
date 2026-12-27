package dev.mangaflow.ui

import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.focusable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.ComposeDialog
import androidx.compose.ui.awt.SwingDialog
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalDensity
import dev.mangaflow.ui.motion.LocalMotionEnabled
import dev.mangaflow.ui.motion.LocalPlatformAccessibilityPreferences
import dev.mangaflow.ui.motion.motionInputGate
import java.awt.Component
import java.awt.Dialog
import java.awt.Frame
import java.awt.GraphicsDevice
import java.awt.KeyEventDispatcher
import java.awt.KeyboardFocusManager
import java.awt.MouseInfo
import java.awt.Rectangle
import java.awt.Toolkit
import java.awt.Window
import java.awt.event.ComponentAdapter
import java.awt.event.ComponentEvent
import java.awt.event.InputEvent
import java.awt.event.KeyEvent
import java.awt.event.WindowAdapter
import java.awt.event.WindowEvent
import java.beans.PropertyChangeListener
import javax.swing.SwingUtilities
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/**
 * An owned tool window outside the app's frame. It never reserves room inside the workspace
 * and it only receives keyboard focus after a deliberate activation.
 */
@Composable
fun ProvideDesktopExteriorNavigation(owner: Window, enabled: Boolean, content: @Composable () -> Unit) {
    val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    val external by rememberExteriorPreference()
    val controller = remember(owner, fontScale) { ExteriorNavigationController(owner, fontScale) }
    val host: DesktopExteriorNavigationHost = remember(controller) {
        @Composable { actionsEnabled, body -> DesktopExteriorNavigationSatellite(controller, actionsEnabled, body) }
    }
    val available by remember(controller) { derivedStateOf { controller.placement != null } }
    if (enabled && external) DisposableEffect(controller) {
        val detach = controller.attach()
        onDispose(detach)
    }
    CompositionLocalProvider(
        LocalDesktopExteriorNavigationHost provides host.takeIf { enabled && external && available },
        content = content,
    )
}

@Composable
private fun DesktopExteriorNavigationSatellite(
    controller: ExteriorNavigationController,
    actionsEnabled: Boolean,
    content: DesktopExteriorNavigationContent,
) {
    val placement = controller.placement ?: return
    SideEffect { controller.updateActionsEnabled(actionsEnabled) }
    val bounds = placement.bounds(controller.expandedBounds)
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val focus = remember { FocusRequester() }
    LaunchedEffect(hovered, controller.canHover, controller.open, controller.hoverSuppressed) {
        if (!hovered) controller.releaseHoverSuppression()
        if (hovered && controller.canHover && !controller.open && !controller.hoverSuppressed) {
            delay(140L)
            controller.openOnHover()
        }
    }
    val access = LocalPlatformAccessibilityPreferences.current
    val animateClose = LocalMotionEnabled.current && !access.touchExploration && !access.increaseContrast
    LaunchedEffect(controller.open, controller.expandedBounds, animateClose) {
        if (!controller.open && controller.expandedBounds) {
            if (animateClose) delay(185L)
            controller.finishClose()
        }
    }
    // A stationary pointer used to wake the UI thread every 45 ms. Hover events own
    // the dwell interval. Only a peer resize with a missed enter needs an AWT recheck.
    LaunchedEffect(hovered, controller.open, controller.pinned) {
        if (hovered || !controller.open || controller.pinned) return@LaunchedEffect
        while (controller.open && !controller.pinned) {
            delay(210L)
            if (!controller.pointerInBounds()) {
                controller.dismiss()
                break
            }
        }
    }
    SwingDialog(
        visible = controller.visible,
        create = {
            ComposeDialog(controller.owner, Dialog.ModalityType.MODELESS).apply {
                isUndecorated = true
                isTransparent = true
                isResizable = false
                focusableWindowState = controller.pinned
                setAutoRequestFocus(false)
                title = "Kayo · 导航"
                setBounds(bounds)
                controller.satellite = this
            }
        },
        dispose = { dialog ->
            controller.onSatelliteDisposed(dialog)
            dialog.dispose()
        },
        update = { dialog ->
            dialog.focusableWindowState = controller.pinned
            // Window movement is also applied immediately by the owner listener.
            controller.updateSatelliteBounds(dialog)
        },
    ) {
        LaunchedEffect(controller.pinned, controller.visible) {
            if (controller.pinned && controller.visible) {
                withFrameNanos { }
                focus.requestFocus()
            }
        }
        val manager = LocalFocusManager.current
        Box(
            Modifier.fillMaxSize().motionInputGate(controller.canActivate)
                .hoverable(interaction, enabled = controller.canHover)
                .desktopWindowDragAnywhere(controller.owner, controller.canActivate, maximized = false, onRestore = {})
                .onPreviewKeyEvent { event ->
                    if (!controller.open || !controller.pinned) return@onPreviewKeyEvent false
                    val direction = when (event.key) {
                        Key.DirectionLeft, Key.DirectionUp -> FocusDirection.Previous
                        Key.DirectionRight, Key.DirectionDown -> FocusDirection.Next
                        else -> return@onPreviewKeyEvent false
                    }
                    if (event.type == KeyEventType.KeyDown) manager.moveFocus(direction)
                    true
                }
                .focusRequester(focus).focusable(controller.pinned),
            contentAlignment = AbsoluteAlignment.CenterLeft,
        ) {
            CompositionLocalProvider(
                LocalDesktopExteriorNavigationAbove provides placement.above,
                LocalDesktopExteriorNavigationPinned provides controller.pinned,
            ) {
                content(controller.open, controller::toggle, controller::dismiss)
            }
        }
    }
}

private class ExteriorNavigationController(val owner: Window, private val fontScale: Float) {
    private val keyboard = KeyboardFocusManager.getCurrentKeyboardFocusManager()
    var placement by mutableStateOf<ExteriorNavigationPlacement?>(null)
        private set
    var open by mutableStateOf(false)
        private set
    var pinned by mutableStateOf(false)
        private set
    var expandedBounds by mutableStateOf(false)
        private set
    var hoverSuppressed by mutableStateOf(false)
        private set
    var visible by mutableStateOf(false)
        private set
    private var actionsEnabled by mutableStateOf(false)
    private var ownerAcceptsActions by mutableStateOf(false)
    private var focusWithinOwner by mutableStateOf(false)
    val canActivate: Boolean get() = visible && actionsEnabled && ownerAcceptsActions
    val canHover: Boolean get() = canActivate && focusWithinOwner
    var satellite: ComposeDialog? = null
    private var restoreFocus: Component? = null
    private var satelliteHadFocus = false
    private var navigationKeyDown = false

    fun attach(): () -> Unit {
        var attached = true
        fun readSettledFocus() {
            SwingUtilities.invokeLater {
                if (attached) refresh()
            }
        }
        val component = object : ComponentAdapter() {
            override fun componentMoved(event: ComponentEvent) = refresh()
            override fun componentResized(event: ComponentEvent) = refresh()
            override fun componentShown(event: ComponentEvent) = refresh()
            override fun componentHidden(event: ComponentEvent) = refresh()
        }
        val window = object : WindowAdapter() {
            override fun windowStateChanged(event: WindowEvent) = refresh()
        }
        val monitor = PropertyChangeListener { refresh() }
        val focus = PropertyChangeListener { readSettledFocus() }
        val shortcuts = KeyEventDispatcher(::handleShortcut)
        owner.addComponentListener(component)
        owner.addWindowStateListener(window)
        owner.addPropertyChangeListener("graphicsConfiguration", monitor)
        keyboard.addPropertyChangeListener("focusedWindow", focus)
        keyboard.addKeyEventDispatcher(shortcuts)
        refresh()
        return {
            attached = false
            keyboard.removeKeyEventDispatcher(shortcuts)
            keyboard.removePropertyChangeListener("focusedWindow", focus)
            owner.removePropertyChangeListener("graphicsConfiguration", monitor)
            owner.removeWindowStateListener(window)
            owner.removeComponentListener(component)
            visible = false
            placement = null
            closeAndClearFocusTarget(immediately = true)
            satellite?.isVisible = false
        }
    }

    private fun refresh() {
        val next = findExteriorNavigationPlacement(owner, fontScale)
        val focus = keyboard.focusedWindow
        val satelliteFocused = focus === satellite && focus != null
        val focusInFamily = focus.isOwnedBy(owner)
        val lostFocus = focusWithinOwner && !focusInFamily
        val changedEdge = next?.above != placement?.above
        placement = next
        visible = next != null
        focusWithinOwner = focusInFamily
        ownerAcceptsActions = owner.isEnabled && !owner.hasShowingModal()
        if (!canActivate || focus !== owner) navigationKeyDown = false
        if (!visible || changedEdge) {
            closeAndClearFocusTarget(immediately = true)
            hoverSuppressed = false
        } else if (!canActivate || lostFocus) {
            closeIfOpen()
        } else if (pinned && satelliteHadFocus && !satelliteFocused) {
            hoverSuppressed = pointerInRestingBounds()
            closeAndClearFocusTarget()
        }
        satelliteHadFocus = pinned && satelliteFocused
        // An AWT move can precede the next Compose frame. Move or hide this peer now.
        satellite?.let { dialog ->
            if (visible) updateSatelliteBounds(dialog)
            else if (dialog.isVisible) dialog.isVisible = false
        }
    }

    fun updateActionsEnabled(enabled: Boolean) {
        if (actionsEnabled == enabled) return
        actionsEnabled = enabled
        if (!enabled) {
            navigationKeyDown = false
            closeIfOpen()
        }
    }

    private fun closeIfOpen() {
        if (open || expandedBounds) {
            hoverSuppressed = pointerInRestingBounds()
            closeAndClearFocusTarget(immediately = true)
        }
    }

    fun updateSatelliteBounds(dialog: ComposeDialog) {
        val bounds = placement?.bounds(expandedBounds) ?: return
        if (dialog.bounds != bounds) dialog.bounds = bounds
    }

    private fun handleShortcut(event: KeyEvent): Boolean {
        val window = satellite ?: return false
        val focused = keyboard.focusedWindow
        if (!acceptActionsNow() || !window.isShowing) return false
        if (navigationKeyDown && focused === owner) {
            if (event.id == KeyEvent.KEY_TYPED && event.keyChar.equals('n', ignoreCase = true)) return true
            if (event.keyCode == KeyEvent.VK_N) {
                if (event.id == KeyEvent.KEY_RELEASED) {
                    navigationKeyDown = false
                    pin()
                }
                return true
            }
        }
        if (event.keyCode == KeyEvent.VK_ESCAPE && event.modifiersEx == 0 &&
            open && (focused === owner || focused === window)) {
            if (event.id == KeyEvent.KEY_RELEASED) dismiss()
            return event.id == KeyEvent.KEY_PRESSED || event.id == KeyEvent.KEY_RELEASED
        }
        if (event.keyCode == KeyEvent.VK_N && event.modifiersEx == InputEvent.ALT_DOWN_MASK &&
            focused === owner && owner.isActive && event.id == KeyEvent.KEY_PRESSED) {
            // Keep the original editor focused until its whole key sequence has been consumed.
            navigationKeyDown = true
            return true
        }
        return false
    }

    fun openOnHover() {
        if (canHover && acceptActionsNow() && !open && !hoverSuppressed && pointerInRestingBounds()) changeOpen(true)
    }

    fun releaseHoverSuppression() {
        if (hoverSuppressed && !pointerInRestingBounds()) hoverSuppressed = false
    }

    fun finishClose() {
        if (!open && expandedBounds) {
            expandedBounds = false
            satellite?.let(::updateSatelliteBounds)
        }
    }

    fun toggle() {
        if (pinned) dismiss()
        else if (acceptActionsNow()) pin()
    }

    private fun acceptActionsNow(): Boolean = canActivate && owner.isEnabled && !owner.hasShowingModal()

    private fun pin() {
        val dialog = satellite ?: return
        if (!acceptActionsNow() || !dialog.isShowing) return
        if (keyboard.focusedWindow === owner) restoreFocus = keyboard.focusOwner
        pinned = true
        changeOpen(true)
        dialog.focusableWindowState = true
        dialog.requestFocus()
    }

    fun dismiss() {
        val previous = restoreFocus
        val returnToOwner = pinned && keyboard.focusedWindow.isOwnedBy(owner) && owner.isEnabled
        hoverSuppressed = pointerInRestingBounds()
        closeAndClearFocusTarget()
        if (returnToOwner && owner.isShowing && !owner.hasShowingModal()) {
            owner.requestFocus()
            previous?.requestFocusInWindow()
        }
    }

    fun pointerInBounds(): Boolean {
        val window = satellite?.takeIf { it.isShowing } ?: return false
        return pointerIn(window.bounds)
    }

    private fun pointerInRestingBounds(): Boolean = placement?.collapsed?.let(::pointerIn) == true

    private fun pointerIn(bounds: Rectangle): Boolean {
        val pointer = runCatching { MouseInfo.getPointerInfo()?.location }.getOrNull() ?: return false
        return bounds.contains(pointer)
    }

    fun onSatelliteDisposed(dialog: ComposeDialog) {
        if (satellite === dialog) {
            satellite = null
            closeAndClearFocusTarget(immediately = true)
        }
    }

    private fun changeOpen(next: Boolean) {
        if (next) expandedBounds = true
        open = next
        satellite?.let(::updateSatelliteBounds)
    }

    private fun closeAndClearFocusTarget(immediately: Boolean = false) {
        pinned = false
        satelliteHadFocus = false
        restoreFocus = null
        if (immediately) expandedBounds = false
        changeOpen(false)
    }
}

private data class ExteriorNavigationPlacement(
    val collapsed: Rectangle,
    val expanded: Rectangle,
    val above: Boolean,
) {
    fun bounds(open: Boolean): Rectangle = if (open) expanded else collapsed
}

private fun findExteriorNavigationPlacement(owner: Window, fontScale: Float): ExteriorNavigationPlacement? {
    if (!owner.isShowing || owner is Frame && (owner.extendedState and Frame.ICONIFIED) != 0) return null
    val configuration = owner.graphicsConfiguration ?: return null
    if (!configuration.device.isWindowTranslucencySupported(GraphicsDevice.WindowTranslucency.PERPIXEL_TRANSLUCENT))
        return null
    val screen = configuration.bounds
    val insets = Toolkit.getDefaultToolkit().getScreenInsets(configuration)
    val work = Rectangle(screen.x + insets.left, screen.y + insets.top,
        screen.width - insets.left - insets.right, screen.height - insets.top - insets.bottom)
    val main = owner.bounds
    val leftOffset = 47
    val x = if (main.x - leftOffset >= work.x) main.x - leftOffset else maxOf(main.x, work.x)
    val right = minOf(main.x + main.width, work.x + work.width)
    val collapsedWidth = exteriorTriggerWidth(fontScale)
    val preferredWidth = collapsedWidth + 68 + (535 * fontScale).roundToInt()
    val availableWidth = minOf(preferredWidth, right - x)
    // Keep room for a scrollable section and a dedicated settings target.
    val minimumExpandedWidth = collapsedWidth + 174
    val height = 56
    val gap = 2
    if (availableWidth < minimumExpandedWidth) return null
    fun place(edge: Int, room: Int, width: Int, above: Boolean): ExteriorNavigationPlacement? {
        if (room < height || width < minimumExpandedWidth) return null
        val y = if (above) edge - height else edge
        val closed = Rectangle(x, y, collapsedWidth, height)
        if (!work.contains(closed) || main.intersects(closed)) return null
        // Both states must fit outside the workspace, even when the window is below it.
        val open = Rectangle(x, y, width, height)
        return ExteriorNavigationPlacement(closed, open, above).takeIf {
            work.contains(open) && !main.intersects(open)
        }
    }

    val top = main.y - gap
    val bottom = main.y + main.height + gap
    val below = work.y + work.height
    // The resource pill is centred below the frame. Stay to its left or below it.
    val pillWidth = (132 * fontScale).roundToInt()
    val pillHeight = (46 * fontScale).roundToInt()
    val pillLeft = main.x + (main.width - pillWidth) / 2
    val leftWidth = minOf(availableWidth, pillLeft - gap - x)
    val belowPill = main.y + main.height + 1 + pillHeight + gap
    return place(top, top - work.y, availableWidth, above = true)
        ?: place(bottom, below - bottom, leftWidth, above = false)
        ?: place(belowPill, below - belowPill, availableWidth, above = false)
}

private fun Window?.isOwnedBy(owner: Window): Boolean {
    var window = this
    while (window != null) {
        if (window === owner) return true
        window = window.owner
    }
    return false
}

private fun Window.hasShowingModal(): Boolean = ownedWindows.any { child ->
    child is Dialog && child.isModal && child.isShowing || child.hasShowingModal()
}
