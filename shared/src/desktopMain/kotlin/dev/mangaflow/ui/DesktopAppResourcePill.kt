package dev.mangaflow.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeveloperBoard
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.ComposeDialog
import androidx.compose.ui.awt.SwingDialog
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalDensity
import dev.mangaflow.experience.PlaybackDeviceReading
import dev.mangaflow.experience.playbackDeviceReadings
import dev.mangaflow.ui.glass.desktopGlassFinish
import dev.mangaflow.ui.glass.softSurfaceShadow
import dev.mangaflow.ui.motion.rememberPlatformAccessibilityPreferences
import java.awt.Dialog
import java.awt.Rectangle
import java.awt.Toolkit
import java.awt.Window
import java.awt.event.ComponentAdapter
import java.awt.event.ComponentEvent
import java.beans.PropertyChangeListener
import java.lang.management.ManagementFactory
import com.sun.management.OperatingSystemMXBean
import kotlin.math.roundToInt

/** An owned, modeless desktop window positioned in the gap below the workspace. */
@Composable
fun DesktopResourceSatellite(owner: Window) {
    val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    val width = (132 * fontScale).roundToInt()
    val height = (46 * fontScale).roundToInt()
    var bounds by remember(owner, width, height) { mutableStateOf<Rectangle?>(null) }
    DisposableEffect(owner, width, height) {
        fun position() {
            val screen = owner.graphicsConfiguration ?: run { bounds = null; return }
            val area = screen.bounds
            val insets = Toolkit.getDefaultToolkit().getScreenInsets(screen)
            val x = owner.x + (owner.width - width) / 2
            // The transparent window leaves space for the contact shadow around the visible pill.
            val y = owner.y + owner.height + 1
            bounds = Rectangle(x, y, width, height).takeIf {
                owner.isShowing && x >= area.x + insets.left && x + width <= area.x + area.width - insets.right &&
                    y >= area.y + insets.top && y + height <= area.y + area.height - insets.bottom
            }
        }
        val layout = object : ComponentAdapter() {
            override fun componentMoved(e: ComponentEvent) = position()
            override fun componentResized(e: ComponentEvent) = position()
            override fun componentShown(e: ComponentEvent) = position()
            override fun componentHidden(e: ComponentEvent) = position()
        }
        val screenChanged = PropertyChangeListener { position() }
        owner.addComponentListener(layout)
        owner.addPropertyChangeListener("graphicsConfiguration", screenChanged)
        position()
        onDispose {
            owner.removePropertyChangeListener("graphicsConfiguration", screenChanged)
            owner.removeComponentListener(layout)
        }
    }
    val position = bounds ?: return
    SwingDialog(
        create = {
            ComposeDialog(owner, Dialog.ModalityType.MODELESS).apply {
                isUndecorated = true
                isTransparent = true
                isResizable = false
                focusableWindowState = false
                setAutoRequestFocus(false)
                title = "Kayo · 资源占用"
                setBounds(position)
            }
        },
        dispose = ComposeDialog::dispose,
        update = { dialog -> if (dialog.bounds != position) dialog.setBounds(position) },
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            DesktopAppResourcePill()
        }
    }
}

@Composable
internal fun DesktopAppResourcePill(modifier: Modifier = Modifier) {
    val readings = remember { playbackDeviceReadings() }
    val usage by readings.collectAsState(PlaybackDeviceReading())
    val cpu = usage.cpuPercent?.let { "${it.roundToInt()}%" } ?: "—"
    val gpu = usage.gpu?.percent?.let { "${it.roundToInt()}%" } ?: "—"
    val ram = usage.processWorkingSetBytes?.let { "${it / (1024 * 1024)} MB" } ?: "—"
    val physicalMemory = remember {
        runCatching { (ManagementFactory.getOperatingSystemMXBean() as? OperatingSystemMXBean)?.totalMemorySize }
            .getOrNull()?.takeIf { it > 0L }
    }
    val ramShare = usage.processWorkingSetBytes?.let { bytes -> physicalMemory?.let { bytes.toDouble() / it } }
    val shape = RoundedCornerShape(50)
    val access = rememberPlatformAccessibilityPreferences()
    val solid = access.reduceTransparency || access.increaseContrast
    val glass = remember(solid) {
        if (solid) Brush.verticalGradient(listOf(Color(0xFF293244), Color(0xFF131923)))
        else Brush.verticalGradient(
            0f to Color(0xFF28364D).copy(alpha = .55f),
            .46f to Color(0xFF121B2B).copy(alpha = .43f),
            .83f to Color(0xFF1E2B43).copy(alpha = .44f),
            1f to Color(0xFF293B53).copy(alpha = .51f),
        )
    }
    val shadow = if (solid) Modifier else Modifier.softSurfaceShadow(shape, light = false, strength = .53f, radius = 7.dp)
    val finish = if (solid) Modifier else Modifier.desktopGlassFinish(shape, compact = true)
    Row(
        modifier.then(shadow).clip(shape).background(glass).then(finish)
            .padding(horizontal = 10.dp, vertical = 5.dp)
            .clearAndSetSemantics { contentDescription = "Kayo 占用，CPU $cpu，GPU $gpu，内存 $ram" },
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ResourcePillGauge(Icons.Outlined.DeveloperBoard, usage.cpuPercent?.div(100), Color(0xFF8DB8EF))
        ResourcePillGauge(Icons.Outlined.Videocam, usage.gpu?.percent?.div(100), Color(0xFFA6DC82))
        ResourcePillGauge(Icons.Outlined.Memory, ramShare, Color(0xFFC6AEF8), available = usage.processWorkingSetBytes != null)
    }
}

@Composable
private fun ResourcePillGauge(icon: ImageVector, fraction: Double?, accent: Color, available: Boolean = fraction != null) {
    Box(Modifier.size(23.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.matchParentSize()) {
            val stroke = Stroke(1.35.dp.toPx(), cap = StrokeCap.Round)
            val inset = 1.65.dp.toPx()
            val diameter = (size.minDimension - inset * 2).coerceAtLeast(0f)
            drawCircle(accent.copy(alpha = if (available) .22f else .085f), diameter / 2, style = stroke)
            val sweep = fraction?.takeIf { it.isFinite() }?.coerceIn(0.0, 1.0)?.times(360)?.toFloat()
            if (sweep != null && sweep > 0f) {
                drawArc(accent, -90f, sweep, useCenter = false,
                    topLeft = Offset(inset, inset), size = Size(diameter, diameter), style = stroke)
            }
        }
        Icon(icon, contentDescription = null, modifier = Modifier.size(12.dp),
            tint = if (available) accent else accent.copy(alpha = .36f))
    }
}
